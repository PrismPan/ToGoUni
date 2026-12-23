package com.togouni.app.hub

import androidx.compose.runtime.Immutable
import com.togouni.connector.parcel.ParcelCoordinator
import com.togouni.connector.parcel.ParcelTrackingFetchStatus
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelPlatform
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class WaybillTrackFeedback(
  val needsPhoneLast4: Boolean = false,
  val webVerificationRequired: Boolean = false,
  val sourceLabel: String = "",
  val hintMessage: String = "",
)

@Immutable
data class WaybillWebTrackRequest(
  val requestId: Long,
  val waybillNumber: String,
  val carrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
  val phoneLast4: String = "",
  val silent: Boolean = false,
)

@Immutable
data class ParcelHubState(
  val selectedSection: Int = 0,
  val selectedZoneFilter: String = "",
  val showPickedUpHistory: Boolean = false,
  val pddEmbedMode: Boolean = false,
  val isBusy: Boolean = false,
  val refreshingWaybills: Set<String> = emptySet(),
  val isRefreshingAllWaybills: Boolean = false,
  val waybillFeedback: Map<String, WaybillTrackFeedback> = emptyMap(),
  val pendingWebTrackQueue: List<WaybillWebTrackRequest> = emptyList(),
)

/**
 * ViewModel sub-domain delegate for ParcelHub (V2.0):
 * manages pickup-code ingestion, swipe-to-verify, manual entry, waybill CRUD, and UI filters
 * while keeping [TguHubViewModel] lean and single-responsibility.
 */
class ParcelHubDelegate(
  private val scope: CoroutineScope,
  private val ioDispatcher: CoroutineDispatcher,
  private val parcelCoordinatorProvider: () -> ParcelCoordinator?,
  private val showBanner: (String) -> Unit,
) {
  private val _state = MutableStateFlow(ParcelHubState())
  val state: StateFlow<ParcelHubState> = _state.asStateFlow()
  private var batchRefreshJob: Job? = null
  private var webTrackNonce: Long = 0L

  fun selectSection(section: Int) {
    _state.update { it.copy(selectedSection = section.coerceIn(0, 2)) }
  }

  fun selectZoneFilter(zone: String) {
    _state.update { it.copy(selectedZoneFilter = zone) }
  }

  fun togglePickedUpHistory() {
    _state.update { it.copy(showPickedUpHistory = !it.showPickedUpHistory) }
  }

  fun setPddEmbedMode(embed: Boolean) {
    _state.update { it.copy(pddEmbedMode = embed) }
  }

  fun clearTransientState() {
    batchRefreshJob?.cancel()
    batchRefreshJob = null
    _state.update {
      it.copy(
        isBusy = false,
        refreshingWaybills = emptySet(),
        isRefreshingAllWaybills = false,
        waybillFeedback = emptyMap(),
        pendingWebTrackQueue = emptyList(),
      )
    }
  }

  fun ingestClipboardOrSms(rawText: String) {
    val trimmed = rawText.trim()
    if (trimmed.isBlank()) {
      showBanner("剪贴板为空，请先复制取件短信")
      return
    }
    val coordinator = parcelCoordinatorProvider() ?: return
    _state.update { it.copy(isBusy = true) }
    scope.launch(ioDispatcher) {
      runSuspendCatching {
        coordinator.ingestFromText(trimmed, sourcePlatform = ParcelPlatform.MANUAL)
      }.onSuccess { res ->
        _state.update { it.copy(isBusy = false) }
        val msg = when {
          res.addedCount > 0 && res.linkedWaybillCount > 0 ->
            "已识别 ${res.addedCount} 个取件码，并关联 ${res.linkedWaybillCount} 条运单"
          res.addedCount > 0 -> "已识别并添加 ${res.addedCount} 个待取件码"
          res.skippedArchivedCount > 0 -> "识别到的 ${res.skippedArchivedCount} 个取件码已核销，如需重新显示请在历史中放回"
          res.duplicatePendingCount > 0 -> "该取件码已在待取看板中"
          else -> "未识别到有效取件码，可尝试手动录入"
        }
        showBanner(msg)
      }.onFailure {
        _state.update { it.copy(isBusy = false) }
        showBanner("解析取件文本失败，请重试")
      }
    }
  }

  /**
   * Silent-sync ingestion path preserving the originating [sourcePlatform] (Taobao / PDD / JD)
   * without clobbering [ParcelSilentSyncBar]'s own consolidated summary banner.
   */
  fun ingestSilentSyncText(rawText: String, sourcePlatform: ParcelPlatform) {
    val trimmed = rawText.trim()
    if (trimmed.isBlank()) return
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching {
        coordinator.ingestFromText(trimmed, sourcePlatform = sourcePlatform)
      }
    }
  }

  fun addManualPickup(
    rawCode: String,
    stationName: String,
    campusZone: String,
    waybillNumber: String,
    note: String,
  ) {
    val coordinator = parcelCoordinatorProvider() ?: return
    _state.update { it.copy(isBusy = true) }
    scope.launch(ioDispatcher) {
      runSuspendCatching {
        coordinator.addManualPickup(
          rawCode = rawCode,
          stationName = stationName,
          campusZone = campusZone,
          waybillNumber = waybillNumber,
          note = note,
        )
      }.onSuccess { created ->
        _state.update { it.copy(isBusy = false) }
        if (created != null) {
          showBanner("已添加待取件（${created.stationName}）")
        } else {
          showBanner("取件码格式无效（支持如 12-3-4567、B-13016 或 4~9 位纯数字）")
        }
      }.onFailure {
        _state.update { it.copy(isBusy = false) }
        showBanner("保存取件码失败")
      }
    }
  }

  fun markPickedUp(id: String) {
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching { coordinator.markPickedUp(id) }
        .onSuccess { showBanner("已核销取件，归档至历史记录") }
    }
  }

  fun restoreToPending(id: String) {
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching { coordinator.restoreToPending(id) }
        .onSuccess { showBanner("已放回待取看板") }
    }
  }

  fun togglePinned(id: String, currentPinned: Boolean) {
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching { coordinator.setPinned(id, !currentPinned) }
    }
  }

  fun deletePickup(id: String) {
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching { coordinator.deletePickup(id) }
        .onSuccess { showBanner("已删除取件记录") }
    }
  }

  fun addWaybill(rawInput: String, label: String) {
    val coordinator = parcelCoordinatorProvider() ?: return
    _state.update { it.copy(isBusy = true) }
    scope.launch(ioDispatcher) {
      runSuspendCatching {
        coordinator.addWaybillFromInput(rawInput = rawInput, label = label)
      }.onSuccess { created ->
        _state.update { it.copy(isBusy = false) }
        if (created != null) {
          showBanner("已添加运单（${created.carrier.displayName}），正在查询轨迹…")
          refreshWaybill(created.waybillNumber)
        } else {
          showBanner("未识别到有效运单号（支持 SF/YT/JT/JD 等前缀或 12~16 位单号）")
        }
      }.onFailure {
        _state.update { it.copy(isBusy = false) }
        showBanner("保存运单失败")
      }
    }
  }

  fun refreshWaybill(
    waybillNumber: String,
    carrierOverride: ParcelCarrier? = null,
    phoneLast4: String = "",
  ) {
    val coordinator = parcelCoordinatorProvider() ?: return
    if (waybillNumber in _state.value.refreshingWaybills) return
    _state.update { it.copy(refreshingWaybills = it.refreshingWaybills + waybillNumber) }
    scope.launch(ioDispatcher) {
      runSuspendCatching {
        coordinator.refreshWaybillTracking(
          waybillNumber = waybillNumber,
          carrierOverride = carrierOverride,
          phoneLast4 = phoneLast4,
        )
      }.onSuccess { res ->
        if (res.fetchStatus == ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED) {
          // Seamlessly hand off to the 1dp silent Baidu Mobile WebView extractor (real Chrome TLS + cookies)
          enqueueWebTrackRequest(
            waybillNumber = waybillNumber,
            carrier = carrierOverride ?: res.resolvedCarrier,
            phoneLast4 = phoneLast4,
            silent = false,
          )
          return@onSuccess
        }
        val feedback = WaybillTrackFeedback(
          needsPhoneLast4 = res.fetchStatus == ParcelTrackingFetchStatus.NEEDS_PHONE_LAST4,
          webVerificationRequired = false,
          sourceLabel = res.sourceLabel,
          hintMessage = res.userHint,
        )
        _state.update {
          it.copy(
            refreshingWaybills = it.refreshingWaybills - waybillNumber,
            waybillFeedback = it.waybillFeedback + (waybillNumber to feedback),
          )
        }
        val banner = when (res.fetchStatus) {
          ParcelTrackingFetchStatus.SUCCESS ->
            if (res.sourceLabel.isNotBlank()) "已更新物流轨迹（${res.sourceLabel}）" else "已更新物流轨迹"
          ParcelTrackingFetchStatus.NEEDS_PHONE_LAST4 ->
            res.userHint.ifBlank { "该承运商需要验证收/寄件人手机号后 4 位" }
          ParcelTrackingFetchStatus.NO_DATA ->
            res.userHint.ifBlank { "暂无物流信息（可能刚发货尚未揽收）" }
          ParcelTrackingFetchStatus.NETWORK_ERROR ->
            res.userHint.ifBlank { "查询失败，请检查网络后重试" }
          ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED -> ""
        }
        if (banner.isNotBlank()) showBanner(banner)
      }.onFailure {
        _state.update { it.copy(refreshingWaybills = it.refreshingWaybills - waybillNumber) }
        showBanner("查询物流轨迹失败，请重试或使用内置网页查件")
      }
    }
  }

  private fun enqueueWebTrackRequest(
    waybillNumber: String,
    carrier: ParcelCarrier,
    phoneLast4: String,
    silent: Boolean,
  ) {
    _state.update { cur ->
      if (cur.pendingWebTrackQueue.any { it.waybillNumber == waybillNumber }) {
        cur.copy(refreshingWaybills = cur.refreshingWaybills + waybillNumber)
      } else {
        val nextId = ++webTrackNonce
        cur.copy(
          refreshingWaybills = cur.refreshingWaybills + waybillNumber,
          pendingWebTrackQueue = cur.pendingWebTrackQueue + WaybillWebTrackRequest(
            requestId = nextId,
            waybillNumber = waybillNumber,
            carrier = carrier,
            phoneLast4 = phoneLast4,
            silent = silent,
          ),
        )
      }
    }
  }

  fun completeWebTrackCapture(
    waybillNumber: String,
    payloadType: String,
    rawPayload: String,
    wasCaptcha: Boolean,
  ) {
    val activeReq = _state.value.pendingWebTrackQueue.firstOrNull { it.waybillNumber == waybillNumber }
    val silent = activeReq?.silent == true
    val carrierHint = activeReq?.carrier
    _state.update { cur ->
      cur.copy(
        pendingWebTrackQueue = cur.pendingWebTrackQueue.filterNot { it.waybillNumber == waybillNumber },
      )
    }

    if (wasCaptcha || rawPayload.isBlank()) {
      val hint = if (wasCaptcha) {
        "百度触发安全验证，请点击「内置网页查件」手动查看"
      } else {
        "暂未获取到物流轨迹，可点击「内置网页查件」实时查看"
      }
      _state.update { cur ->
        val stillBatching = cur.pendingWebTrackQueue.isNotEmpty()
        cur.copy(
          refreshingWaybills = cur.refreshingWaybills - waybillNumber,
          isRefreshingAllWaybills = cur.isRefreshingAllWaybills && stillBatching,
          waybillFeedback = cur.waybillFeedback + (
            waybillNumber to WaybillTrackFeedback(
              webVerificationRequired = true,
              hintMessage = hint,
            )
            ),
        )
      }
      if (!silent) showBanner(hint)
      return
    }

    val coordinator = parcelCoordinatorProvider() ?: run {
      _state.update { it.copy(refreshingWaybills = it.refreshingWaybills - waybillNumber) }
      return
    }
    scope.launch(ioDispatcher) {
      runSuspendCatching {
        coordinator.ingestWebCapturedTracking(
          waybillNumber = waybillNumber,
          payloadType = payloadType,
          rawPayload = rawPayload,
          carrierOverride = carrierHint,
        )
      }.onSuccess { res ->
        val feedback = WaybillTrackFeedback(
          needsPhoneLast4 = res.fetchStatus == ParcelTrackingFetchStatus.NEEDS_PHONE_LAST4,
          webVerificationRequired = res.fetchStatus == ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED,
          sourceLabel = res.sourceLabel,
          hintMessage = res.userHint,
        )
        _state.update { cur ->
          val stillBatching = cur.pendingWebTrackQueue.isNotEmpty()
          cur.copy(
            refreshingWaybills = cur.refreshingWaybills - waybillNumber,
            isRefreshingAllWaybills = cur.isRefreshingAllWaybills && stillBatching,
            waybillFeedback = cur.waybillFeedback + (waybillNumber to feedback),
          )
        }
        if (res.fetchStatus == ParcelTrackingFetchStatus.SUCCESS) {
          showBanner("已更新物流轨迹（百度快递）")
        } else if (!silent) {
          showBanner(res.userHint.ifBlank { "暂无物流信息（可能刚发货尚未揽收）" })
        }
      }.onFailure {
        _state.update { cur ->
          val stillBatching = cur.pendingWebTrackQueue.isNotEmpty()
          cur.copy(
            refreshingWaybills = cur.refreshingWaybills - waybillNumber,
            isRefreshingAllWaybills = cur.isRefreshingAllWaybills && stillBatching,
          )
        }
        if (!silent) showBanner("解析物流轨迹失败，可点击内置网页查看")
      }
    }
  }

  fun refreshAllWaybills(silent: Boolean = false) {
    val coordinator = parcelCoordinatorProvider() ?: return
    if (_state.value.isRefreshingAllWaybills) return
    _state.update { it.copy(isRefreshingAllWaybills = true) }
    batchRefreshJob?.cancel()
    batchRefreshJob = scope.launch(ioDispatcher) {
      var queuedForWeb = false
      try {
        runSuspendCatching {
          val active = coordinator.getActiveWaybillsSnapshot()
          var succeeded = 0
          var needsPhone = 0
          var failed = 0
          val toWebQueue = mutableListOf<com.togouni.core.model.ParcelWaybill>()
          for (wb in active) {
            val res = coordinator.refreshWaybillTracking(wb.waybillNumber)
            when (res.fetchStatus) {
              ParcelTrackingFetchStatus.SUCCESS -> succeeded++
              ParcelTrackingFetchStatus.NEEDS_PHONE_LAST4 -> needsPhone++
              ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED -> toWebQueue += wb.copy(
                carrier = res.resolvedCarrier.takeIf { it != ParcelCarrier.UNKNOWN } ?: wb.carrier,
              )
              ParcelTrackingFetchStatus.NO_DATA,
              ParcelTrackingFetchStatus.NETWORK_ERROR,
              -> failed++
            }
          }
          if (toWebQueue.isNotEmpty()) {
            queuedForWeb = true
            toWebQueue.forEach { wb ->
              enqueueWebTrackRequest(
                waybillNumber = wb.waybillNumber,
                carrier = wb.carrier,
                phoneLast4 = "",
                silent = silent,
              )
            }
          }
          Triple(active.size, succeeded, Pair(needsPhone, failed))
        }.onSuccess { (total, succeeded, rest) ->
          val (needsPhone, failed) = rest
          if (!queuedForWeb) {
            _state.update { it.copy(isRefreshingAllWaybills = false) }
            val msg = when {
              total == 0 -> if (silent) "" else "暂无在途运单可刷新"
              succeeded == total -> "已同步全部 $succeeded 条在途运单"
              silent && succeeded == 0 -> ""
              else -> buildString {
                append("已同步 $total 条：更新 $succeeded 条")
                if (needsPhone > 0) append("，$needsPhone 条需手机尾号")
                if (failed > 0) append("，$failed 条暂无新轨迹")
              }
            }
            if (msg.isNotBlank()) showBanner(msg)
          }
        }.onFailure {
          _state.update { it.copy(isRefreshingAllWaybills = false) }
          if (!silent) showBanner("批量同步运单失败，请稍后重试")
        }
      } finally {
        if (!queuedForWeb) {
          _state.update { it.copy(isRefreshingAllWaybills = false) }
        }
      }
    }
  }

  fun cancelRefreshAllWaybills() {
    batchRefreshJob?.cancel()
    batchRefreshJob = null
    val hadPending = _state.value.isRefreshingAllWaybills || _state.value.pendingWebTrackQueue.isNotEmpty()
    _state.update {
      it.copy(
        isRefreshingAllWaybills = false,
        pendingWebTrackQueue = emptyList(),
        refreshingWaybills = emptySet(),
      )
    }
    if (hadPending) {
      showBanner("已停止同步物流信息")
    }
  }

  fun updateWaybillCarrier(waybillNumber: String, carrier: ParcelCarrier) {
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching {
        coordinator.updateWaybillCarrier(waybillNumber, carrier)
      }.onSuccess { updated ->
        if (updated != null) {
          showBanner("已切换承运商为${carrier.displayName}，正在重新查询…")
          refreshWaybill(waybillNumber = waybillNumber, carrierOverride = carrier)
        }
      }
    }
  }

  fun importWaybillToPickupBoard(waybillNumber: String) {
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching {
        coordinator.importArrivalPickupFromWaybill(waybillNumber)
      }.onSuccess { res ->
        val msg = when {
          res.addedCount > 0 -> "已将到站取件码收入「取件码看板」"
          res.duplicatePendingCount > 0 -> "该取件码已在「取件码看板」中"
          res.skippedArchivedCount > 0 -> "该取件码已核销，如需重新显示请在历史中放回"
          else -> "当前轨迹暂未包含可识别的取件码"
        }
        showBanner(msg)
      }.onFailure {
        showBanner("收入取件码看板失败")
      }
    }
  }

  fun setWaybillArchived(waybillNumber: String, archived: Boolean) {
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching { coordinator.setWaybillArchived(waybillNumber, archived) }
        .onSuccess { showBanner(if (archived) "已归档运单" else "已恢复运单") }
    }
  }

  fun deleteWaybill(waybillNumber: String) {
    val coordinator = parcelCoordinatorProvider() ?: return
    scope.launch(ioDispatcher) {
      runSuspendCatching { coordinator.deleteWaybill(waybillNumber) }
        .onSuccess {
          _state.update { it.copy(waybillFeedback = it.waybillFeedback - waybillNumber) }
          showBanner("已删除运单记录")
        }
    }
  }
}
