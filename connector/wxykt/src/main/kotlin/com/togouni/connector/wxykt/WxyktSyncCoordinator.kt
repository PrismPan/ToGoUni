package com.togouni.connector.wxykt

import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.TguPreferencesGateway
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.CampusConnectorContract
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.PayCodeBatch
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.buildElectricityRoomKey
import com.togouni.core.model.extractElectricityNumericKwh
import com.togouni.core.model.stripCampusName
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * Coordinates WXYKT login, wallet/turnover persistence into Room SSOT, offline 10-barcode cache,
 * feeitemid=468 probe, and ConnectorHealth updates.
 */
class WxyktSyncCoordinator(
  private val client: WxyktClient,
  private val repository: CampusHubStore,
  private val preferencesStore: TguPreferencesGateway,
) : CampusConnectorContract {

  override val descriptor: CampusConnectorDescriptor = CampusConnectorDescriptor(
    id = CampusConnectorId.WXYKT,
    title = "校园一卡通",
    subtitle = "离线10码付款码 · 余额流水 · 电费查缴分流",
    supportsOfflineCache = true,
    requiresCleartextHttp = true,
    phaseTag = "V0.5",
  )

  override suspend fun probeHealth(): ConnectorHealth {
    val token = client.getSavedToken()
    if (token.isNullOrBlank()) {
      val hasAccount = !preferencesStore.getCurrent().wxyktAccountId.isNullOrBlank()
      val hasCachedWallet = runSuspendCatching { repository.observeWallet().first() != null }.getOrDefault(false)
      return if (hasAccount || hasCachedWallet) {
        val health = ConnectorHealth(
          id = CampusConnectorId.WXYKT,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.SESSION_EXPIRED,
          summary = "登录态已过期，请重新登录一卡通",
          lastSyncedEpochMs = System.currentTimeMillis(),
        )
        repository.updateHealth(health)
        health
      } else {
        ConnectorHealth(
          id = CampusConnectorId.WXYKT,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.NOT_CONFIGURED,
          summary = "未绑定账号，点击校园一卡通登录",
          lastSyncedEpochMs = null,
        )
      }
    }
    return syncWithTokenDetailed(token, isInteractiveLogin = false).second
  }
  suspend fun hasToken(): Boolean = !client.getSavedToken().isNullOrBlank()

  suspend fun getSavedToken(): String? = client.getSavedToken()

  fun buildPortalWebUrl(routePath: String, token: String): String =
    client.buildPortalWebUrl(routePath, token)

  suspend fun loginAndSync(studentId: String, password: String): Result<WxyktSyncBundle> {
    val loginRes = client.login(studentId, password)
    if (loginRes.isFailure) {
      val err = loginRes.exceptionOrNull()!!
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.WXYKT,
          displayName = "校园一卡通 (wxykt)",
          status = ConnectorStatus.ERROR,
          summary = err.message ?: "一卡通登录失败",
          lastSyncedEpochMs = System.currentTimeMillis(),
        ),
      )
      return Result.failure(err)
    }
    preferencesStore.setWxyktAccountId(studentId.trim())
    preferencesStore.saveMonthlyStats(null)
    val token = loginRes.getOrThrow().accessToken
    // Clear stale batches & biometric PIN from any previous account before pre-fetching.
    client.clearCachedPayCodeBatch()
    client.clearCachedAuthCodeBatch()
    client.clearBiometricCardPin()
    client.fetchPayCodeBatch(token)
    runSuspendCatching { client.fetchAuthCodeBatch(token) }
    return syncWithToken(token, isInteractiveLogin = true)
  }

  suspend fun refreshWallet(): Result<WxyktSyncBundle> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktSessionExpiredException("尚未绑定校园一卡通"))
    return syncWithToken(token, isInteractiveLogin = false)
  }

  /**
   * Fetches isolated historical month stats & transactions without modifying live `monthlyStats`
   * (Alipay bridge baseline) or Room `card_transactions`.
   */
  suspend fun fetchMonthlyHistory(yearMonth: YearMonth): Result<WxyktMonthlyHistoryBundle> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktSessionExpiredException("请先登录校园一卡通"))
    return client.fetchMonthlyHistory(token, yearMonth).onFailure { err ->
      if (err is WxyktSessionExpiredException) markSessionExpired()
    }
  }

  suspend fun loadOrFetchPayCodeBatch(forceRefresh: Boolean = false): Result<PayCodeBatch> {
    if (!forceRefresh) {
      val cached = client.loadCachedPayCodeBatch()
      if (cached != null && cached.activeCodeAt(System.currentTimeMillis(), 0) != null) {
        return Result.success(cached)
      }
    }
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktSessionExpiredException("请先登录校园一卡通"))
    return client.fetchPayCodeBatch(token).onFailure { err ->
      if (err is WxyktSessionExpiredException) markSessionExpired()
    }
  }

  suspend fun loadOrFetchAuthCodeBatch(forceRefresh: Boolean = false): Result<PayCodeBatch> {
    if (!forceRefresh) {
      val cached = client.loadCachedAuthCodeBatch()
      if (cached != null && cached.activeCodeAt(System.currentTimeMillis(), 0) != null) {
        return Result.success(cached)
      }
    }
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktSessionExpiredException("请先登录校园一卡通"))
    return client.fetchAuthCodeBatch(token).onFailure { err ->
      if (err is WxyktSessionExpiredException) markSessionExpired()
    }
  }

  suspend fun probeElectricityFee468(): Result<ElectricityProbeResult> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktSessionExpiredException("请先登录校园一卡通再运行电费探针"))
    return client.probeElectricityFee468(token).onFailure { err ->
      if (err is WxyktSessionExpiredException) markSessionExpired()
    }
  }

  suspend fun loadElectricityStep(
    level: Int = 0,
    selectedParams: Map<String, String> = emptyMap(),
    isFinalIec: Boolean = false,
  ): Result<ElectricityStepResult> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktSessionExpiredException("请先登录校园一卡通再查电费"))
    return client.queryElectricityStep(
      token = token,
      level = level,
      selectedParams = selectedParams,
      isFinalIec = isFinalIec,
    ).onFailure { err ->
      if (err is WxyktSessionExpiredException) markSessionExpired()
    }
  }

  suspend fun queryAndSaveElectricity(
    roomLabel: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
  ): Result<SavedElectricityState> {
    return loadElectricityStep(
      level = totalLevels,
      selectedParams = selectedParams,
      isFinalIec = true,
    ).map { step ->
      val nowMs = System.currentTimeMillis()
      val saved = SavedElectricityState(
        roomLabel = roomLabel,
        totalLevels = totalLevels,
        selectedParams = selectedParams,
        summaryValue = step.summaryValue,
        details = step.details,
        tipInfo = step.tipInfo,
        updatedAtEpochMs = nowMs,
      )
      preferencesStore.saveElectricityState(saved)
      val numericKwh = extractElectricityNumericKwh(step.summaryValue)
      if (numericKwh != null && numericKwh >= 0.0) {
        val dayKey = Instant.ofEpochMilli(nowMs).atZone(CHINA_ZONE).toLocalDate().toString()
        val roomKey = buildElectricityRoomKey(selectedParams, roomLabel)
        runSuspendCatching {
          repository.recordElectricityDailySnapshot(
            ElectricityDailySnapshot(
              roomKey = roomKey,
              dayKey = dayKey,
              roomLabel = stripCampusName(roomLabel),
              remainingKwh = numericKwh,
              rawSummary = step.summaryValue,
              recordedAtEpochMs = nowMs,
            ),
          )
        }
      }
      saved
    }
  }

  suspend fun refreshSavedElectricity(): Result<SavedElectricityState> {
    val saved = preferencesStore.getCurrent().savedElectricity
      ?: return Result.failure(WxyktElectricityException("尚未绑定宿舍房间，请先选择房间查询"))
    if (saved.totalLevels > 0 && saved.selectedParams.isEmpty()) {
      return Result.failure(WxyktElectricityException("已保存的房间参数不完整，请重新选择房间"))
    }
    return queryAndSaveElectricity(
      roomLabel = saved.roomLabel,
      totalLevels = saved.totalLevels,
      selectedParams = saved.selectedParams,
    )
  }

  suspend fun prepareElectricityRecharge(amountYuan: String): Result<ElectricityRechargeCheckout> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktSessionExpiredException("请先登录校园一卡通再充值电费"))
    val saved = preferencesStore.getCurrent().savedElectricity
      ?: return Result.failure(WxyktElectricityException("请先选定宿舍房间后再充值电费"))
    if (saved.totalLevels > 0 && saved.selectedParams.isEmpty()) {
      return Result.failure(WxyktElectricityException("房间参数不完整，请先重选宿舍房间"))
    }
    return client.prepareElectricityRechargeCheckout(
      token = token,
      totalLevels = saved.totalLevels,
      selectedParams = saved.selectedParams,
      roomLabel = saved.roomLabel,
      amountYuan = amountYuan,
    ).onFailure { err ->
      if (err is WxyktSessionExpiredException) markSessionExpired()
    }
  }

  suspend fun hasBiometricCardPin(): Boolean = client.hasBiometricCardPin()

  suspend fun saveBiometricCardPin(cardPin: String) = client.saveBiometricCardPin(cardPin)

  suspend fun loadBiometricCardPin(): String? = client.loadBiometricCardPin()

  suspend fun clearBiometricCardPin() = client.clearBiometricCardPin()

  suspend fun prepareNativeElectricityCardPay(amountYuan: String): Result<PreparedElectricityCardPay> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktElectricityException("请先登录校园一卡通再缴电费"))
    val saved = preferencesStore.getCurrent().savedElectricity
      ?: return Result.failure(WxyktElectricityException("请先选定宿舍房间后再缴电费"))
    if (saved.totalLevels > 0 && saved.selectedParams.isEmpty()) {
      return Result.failure(WxyktElectricityException("房间参数不完整，请先重选宿舍房间"))
    }
    return client.prepareNativeElectricityCardPay(
      token = token,
      totalLevels = saved.totalLevels,
      selectedParams = saved.selectedParams,
      roomLabel = saved.roomLabel,
      amountYuan = amountYuan,
    )
  }

  suspend fun refreshPreparedElectricityKeyboard(
    prepared: PreparedElectricityCardPay,
  ): Result<PreparedElectricityCardPay> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktElectricityException("请先登录校园一卡通再缴电费"))
    return client.refreshPreparedElectricityKeyboard(token, prepared)
  }

  suspend fun commitPreparedElectricityCardPay(
    prepared: PreparedElectricityCardPay,
    cardPin: String,
  ): Result<ElectricityNativePayResult> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktElectricityException("请先登录校园一卡通再缴电费"))
    return client.commitPreparedElectricityCardPay(
      token = token,
      prepared = prepared,
      cardPin = cardPin,
    )
  }

  suspend fun payElectricityByCardAccount(
    amountYuan: String,
    cardPin: String,
  ): Result<ElectricityNativePayResult> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktElectricityException("请先登录校园一卡通再缴电费"))
    val saved = preferencesStore.getCurrent().savedElectricity
      ?: return Result.failure(WxyktElectricityException("请先选定宿舍房间后再缴电费"))
    if (saved.totalLevels > 0 && saved.selectedParams.isEmpty()) {
      return Result.failure(WxyktElectricityException("房间参数不完整，请先重选宿舍房间"))
    }
    // Deliberately NEVER calls markSessionExpired() on cashier rejections so 70-day login stays intact.
    return client.payElectricityByCardAccount(
      token = token,
      totalLevels = saved.totalLevels,
      selectedParams = saved.selectedParams,
      roomLabel = saved.roomLabel,
      amountYuan = amountYuan,
      cardPin = cardPin,
    )
  }

  suspend fun diagnoseElectricityCardPay(): Result<String> {
    val token = client.getSavedToken()
      ?: return Result.failure(WxyktElectricityException("请先登录校园一卡通再运行卡账户诊断"))
    val saved = preferencesStore.getCurrent().savedElectricity
      ?: return Result.failure(WxyktElectricityException("请先选定宿舍房间后再运行诊断"))
    if (saved.totalLevels > 0 && saved.selectedParams.isEmpty()) {
      return Result.failure(WxyktElectricityException("房间参数不完整，请先重选宿舍房间"))
    }
    // Deliberately NEVER calls markSessionExpired() on cashier 401 so 70-day login is preserved.
    return client.diagnoseElectricityCardPay(
      token = token,
      totalLevels = saved.totalLevels,
      selectedParams = saved.selectedParams,
      roomLabel = saved.roomLabel,
    )
  }

  suspend fun clearSavedElectricity() {
    preferencesStore.saveElectricityState(null)
  }

  private suspend fun syncWithToken(token: String, isInteractiveLogin: Boolean = false): Result<WxyktSyncBundle> =
    syncWithTokenDetailed(token, isInteractiveLogin).first

  private suspend fun syncWithTokenDetailed(
    token: String,
    isInteractiveLogin: Boolean = false,
  ): Pair<Result<WxyktSyncBundle>, ConnectorHealth> {
    val now = System.currentTimeMillis()
    return client.fetchWalletAndTurnover(token).fold(
      onSuccess = { bundle ->
        repository.saveWallet(bundle.wallet, bundle.transactions)
        if (bundle.monthlyStats != null) {
          preferencesStore.saveMonthlyStats(bundle.monthlyStats)
        }
        val health = ConnectorHealth(
          id = CampusConnectorId.WXYKT,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.HEALTHY,
          summary = "余额 ${bundle.wallet.totalAssets.formatYuan()} · 近 ${bundle.transactions.size} 条流水",
          lastSyncedEpochMs = now,
        )
        repository.updateHealth(health)
        Result.success(bundle) to health
      },
      onFailure = { err ->
        val hasCachedWallet = !isInteractiveLogin &&
          runSuspendCatching { repository.observeWallet().first() != null }.getOrDefault(false)
        val status = when {
          err is WxyktSessionExpiredException -> ConnectorStatus.SESSION_EXPIRED
          hasCachedWallet -> ConnectorStatus.DEGRADED
          else -> ConnectorStatus.ERROR
        }
        val summary = if (status == ConnectorStatus.DEGRADED) {
          "离线余额可用 · ${err.message ?: "网络连接受限"}"
        } else {
          err.message ?: "一卡通同步失败"
        }
        val health = ConnectorHealth(
          id = CampusConnectorId.WXYKT,
          displayName = DISPLAY_NAME,
          status = status,
          summary = summary,
          lastSyncedEpochMs = now,
        )
        repository.updateHealth(health)
        Result.failure<WxyktSyncBundle>(err) to health
      },
    )
  }

  private suspend fun markSessionExpired() {
    client.clearSession()
    repository.updateHealth(
      ConnectorHealth(
        id = CampusConnectorId.WXYKT,
        displayName = DISPLAY_NAME,
        status = ConnectorStatus.SESSION_EXPIRED,
        summary = "登录态已过期，请重新登录一卡通",
        lastSyncedEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  companion object {
    const val DISPLAY_NAME = "校园一卡通 (wxykt)"
    private val CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
  }
}
