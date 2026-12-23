package com.togouni.app.hub

import android.app.Activity
import android.content.Intent
import android.net.Uri
import com.togouni.app.ujing.UjingHubState
import com.togouni.connector.ujing.UjingAlipayBridge
import com.togouni.connector.ujing.UjingRechargeItem
import com.togouni.connector.ujing.UjingSyncCoordinator
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingTrackMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Domain delegate owning V1.5 Ujing live machine tracking (active runs + idle-watch alerts),
 * throttled foreground status probing, long-term 4-category bill archive synchronization,
 * and ticket-balance recharge dialogs (keeping [UjingHubDelegate] well under 1,200 lines).
 */
internal class UjingTrackingAndStatsDelegate(
  private val scope: CoroutineScope,
  private val modal: MutableStateFlow<UjingHubState>,
  private val coordinatorProvider: () -> UjingSyncCoordinator?,
  private val saveTrackedMachine: suspend (TrackedUjingMachine) -> Unit,
  private val deleteTrackedMachine: suspend (String) -> Unit,
  private val trackedMachinesProvider: () -> List<TrackedUjingMachine>,
  private val onShowBanner: (String) -> Unit,
  private val onMachineBecameIdle: (TrackedUjingMachine, String) -> Unit = { _, _ -> },
) {
  private val coordinator: UjingSyncCoordinator?
    get() = coordinatorProvider()

  private var archiveJob: Job? = null
  private var probeJob: Job? = null
  private var lastProbeMs: Long = 0L

  fun trackActiveSession(session: UjingActiveSession) {
    val now = System.currentTimeMillis()
    val machine = TrackedUjingMachine(
      deviceId = session.orderId.ifBlank { "active_${session.deviceLabel}" },
      label = session.deviceLabel,
      serviceCategory = session.serviceCategory,
      trackMode = UjingTrackMode.MY_ORDER,
      orderId = session.orderId,
      modeName = session.modeName,
      startedAtEpochMs = session.startedAtEpochMs,
      expectedEndEpochMs = session.expectedEndEpochMs,
      lastStatusText = "运行追踪中",
      lastCheckedAtEpochMs = now,
      active = true,
    )
    scope.launch {
      runSuspendCatching { saveTrackedMachine(machine) }
    }
  }

  fun toggleIdleWatch(device: UjingDevice) {
    val existing = trackedMachinesProvider().firstOrNull {
      it.deviceId == device.deviceId && it.trackMode == UjingTrackMode.IDLE_WATCH && it.active
    }
    scope.launch {
      if (existing != null) {
        runSuspendCatching { deleteTrackedMachine(device.deviceId) }
        onShowBanner("已取消对「${device.label}」的空闲盯梢")
      } else {
        val now = System.currentTimeMillis()
        val watched = TrackedUjingMachine(
          deviceId = device.deviceId,
          qrCode = device.qrCode,
          label = device.label,
          storeId = device.storeId,
          serviceCategory = device.serviceCategory,
          trackMode = UjingTrackMode.IDLE_WATCH,
          lastStatusText = "盯梢中 · 检测到空闲将立即提醒（系统后台周期 ≥ 15 分钟）",
          lastCheckedAtEpochMs = now,
          active = true,
        )
        runSuspendCatching { saveTrackedMachine(watched) }
        onShowBanner("已开启「${device.label}」空闲盯梢，变空闲时将推送提醒")
      }
    }
  }

  fun stopTracking(deviceId: String) {
    scope.launch {
      runSuspendCatching { deleteTrackedMachine(deviceId) }
      onShowBanner("已移除该设备的追踪任务")
    }
  }

  fun syncAllBillArchive(silent: Boolean = false) {
    val coord = coordinator ?: return
    if (archiveJob?.isActive == true) return
    archiveJob = scope.launch {
      coord.syncAllBillArchive().fold(
        onSuccess = { count ->
          if (!silent) onShowBanner("已归档同步 $count 条 U 净账单")
        },
        onFailure = { err ->
          if (!silent) onShowBanner(err.message ?: "U 净账单归档同步失败")
        },
      )
    }
  }

  fun probeActiveWatchesIfDue(force: Boolean = false) {
    val coord = coordinator ?: return
    val watches = trackedMachinesProvider().filter { it.active && it.trackMode == UjingTrackMode.IDLE_WATCH }
    if (watches.isEmpty()) return
    val now = System.currentTimeMillis()
    if (!force && now - lastProbeMs < FOREGROUND_PROBE_COOLDOWN_MS) return
    if (probeJob?.isActive == true) return
    lastProbeMs = now
    probeJob = scope.launch {
      for (machine in watches) {
        val probe = runSuspendCatching { coord.probeTrackedMachine(machine).getOrNull() }.getOrNull() ?: continue
        val checkedAt = System.currentTimeMillis()
        if (probe.isIdleNow) {
          runSuspendCatching {
            saveTrackedMachine(
              machine.copy(
                active = false,
                lastStatusText = probe.statusText,
                lastCheckedAtEpochMs = checkedAt,
                notifiedDone = true,
              ),
            )
          }
          onMachineBecameIdle(machine, probe.statusText)
          onShowBanner("蹲守设备「${machine.label}」已空闲！")
        } else {
          runSuspendCatching {
            saveTrackedMachine(
              machine.copy(
                lastStatusText = probe.statusText,
                lastCheckedAtEpochMs = checkedAt,
              ),
            )
          }
        }
      }
    }
  }

  private companion object {
    const val FOREGROUND_PROBE_COOLDOWN_MS = 60_000L
  }

  fun openRecharge() {
    val coord = coordinator ?: return
    modal.update {
      it.copy(
        rechargeDialogOpen = true,
        rechargeLoading = true,
        rechargeError = null,
      )
    }
    scope.launch {
      coord.fetchRechargeItems().fold(
        onSuccess = { items ->
          modal.update {
            it.copy(
              rechargeLoading = false,
              rechargeItems = items,
              rechargeError = if (items.isEmpty()) "暂未获取到充值档位，请稍后重试" else null,
            )
          }
        },
        onFailure = { err ->
          modal.update {
            it.copy(
              rechargeLoading = false,
              rechargeError = err.message ?: "获取充值档位失败",
            )
          }
        },
      )
    }
  }

  fun dismissRecharge() {
    modal.update {
      it.copy(
        rechargeDialogOpen = false,
        rechargeLoading = false,
        rechargeError = null,
      )
    }
  }

  fun submitRecharge(activity: Activity, item: UjingRechargeItem) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(rechargeLoading = true, rechargeError = null) }
      coord.createRechargeOrder(totalFeeFen = item.amountFen, channel = "alipay").fold(
        onSuccess = { created ->
          if (created.orderInfo.isBlank()) {
            if (created.payUrl.isNotBlank()) {
              val launched = runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(created.payUrl)))
              }.isSuccess
              modal.update {
                it.copy(
                  rechargeLoading = false,
                  rechargeDialogOpen = !launched,
                  rechargeError = if (launched) null else "未能拉起支付链接，请改用官方 U 净 App 充值",
                )
              }
              if (launched) onShowBanner("已跳转支付，到账后可轻触右上角刷新余额")
              return@fold
            }
            modal.update {
              it.copy(
                rechargeLoading = false,
                rechargeError = "服务端未返回支付宝签名参数，请改用官方 U 净 App 充值",
              )
            }
            return@fold
          }
          val payRes = UjingAlipayBridge.pay(activity, created.orderInfo)
          if (!payRes.shouldQueryServer) {
            modal.update { it.copy(rechargeLoading = false, rechargeError = payRes.memo) }
            return@fold
          }
          val status = coord.confirmRechargePaid().getOrNull()
          if (status?.paid != true) {
            runSuspendCatching { coord.refreshBalance() }
          }
          modal.update {
            it.copy(
              rechargeLoading = false,
              rechargeDialogOpen = false,
              rechargeError = null,
            )
          }
          onShowBanner(
            if (status?.paid == true) {
              "小票充值成功，余额已同步更新"
            } else {
              "支付已提交，余额到账后将自动刷新"
            },
          )
        },
        onFailure = { err ->
          modal.update {
            it.copy(
              rechargeLoading = false,
              rechargeError = err.message ?: "创建充值订单失败",
            )
          }
        },
      )
    }
  }
}
