package com.togouni.connector.ujing

import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.TguPreferencesGateway
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.CampusConnectorContract
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingModuleType
import com.togouni.core.model.UjingOrderRecord
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore
import com.togouni.core.model.UjingShowerUserStatus
import com.togouni.core.model.UjingStoreDeviceSlot
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingWashMode
import com.togouni.core.model.UjingWaterFixCode
import com.togouni.core.model.UjingWaterOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class UjingPreparedOrder(
  val orderId: String,
  val paymentArgs: UjingPaymentArgs,
  val modeName: String,
  val durationMinutes: Int,
  val amountFen: Long,
)

sealed interface UjingQrResolutionResult {
  data class Washer(
    val device: UjingDevice,
    val modes: List<UjingWashMode>,
  ) : UjingQrResolutionResult

  data class Water(
    val deviceId: String,
    val moduleId: String,
    val label: String,
  ) : UjingQrResolutionResult

  data class Dryer(
    val info: UjingDryerScanInfo,
  ) : UjingQrResolutionResult

  data class Shower(
    val message: String,
  ) : UjingQrResolutionResult

  data class Failed(
    val categoryHint: UjingServiceCategory?,
    val error: Throwable,
  ) : UjingQrResolutionResult
}

/**
 * Coordinates U净 authentication, balance & device persistence (Room SSOT + DataStore + Tink Vault),
 * washer/water/shower/dryer flows, and ConnectorHealth updates.
 */
class UjingSyncCoordinator(
  private val client: UjingClient,
  private val repository: CampusHubStore,
  private val preferencesStore: TguPreferencesGateway,
  private val vault: SecureVault,
  private val clockMs: () -> Long = System::currentTimeMillis,
) : CampusConnectorContract {

  @Volatile
  private var lastZeroBalanceDiscoveryMs: Long = 0L

  override val descriptor: CampusConnectorDescriptor = CampusConnectorDescriptor(
    id = CampusConnectorId.UJING,
    title = "U 净生活",
    subtitle = "全校洗衣房雷达 · 饮水 · 洗浴 · 吹风 · 小票余额",
    supportsOfflineCache = true,
    requiresCleartextHttp = false,
    phaseTag = "V1.0",
  )

  // region Session & Health

  suspend fun isLoggedIn(): Boolean = !vault.getString(VaultKeys.UJING_ACCESS_TOKEN).isNullOrBlank()

  suspend fun getMaskedPhone(): String? = vault.getString(VaultKeys.UJING_PHONE_MASKED)

  suspend fun getSubjectId(): Int =
    vault.getString(VaultKeys.UJING_SUBJECT_ID)?.toIntOrNull()?.takeIf { it > 0 }
      ?: preferencesStore.getCurrent().ujingSubjectId.takeIf { it > 0 }
      ?: UjingClient.DEFAULT_SUBJECT_ID

  suspend fun getShowerSubjectId(): Int =
    preferencesStore.getCurrent().ujingShowerSubjectId.takeIf { it > 0 }
      ?: UjingClient.DEFAULT_SUBJECT_ID

  suspend fun getPreferredStore(): Pair<String, String> {
    val prefs = preferencesStore.getCurrent()
    return prefs.ujingPreferredStoreId.orEmpty() to prefs.ujingPreferredStoreName.orEmpty()
  }

  suspend fun getCachedNearStores(): Pair<List<UjingStoreSummary>, Long> {
    val prefs = preferencesStore.getCurrent()
    return prefs.ujingCachedStores to prefs.ujingCachedStoresAtMs
  }

  /** Fast 1-request initial lookup when neither preferred dorm nor cached campus radar exists yet. */
  suspend fun fetchQuickNearbyStores(
    lat: Double = UjingClient.DEFAULT_LAT,
    lont: Double = UjingClient.DEFAULT_LONT,
  ): Result<List<UjingStoreSummary>> =
    client.fetchNearStores(lat = lat, lont = lont, keyword = "", page = 1, size = 20, scopeOverride = "5000")
      .onFailure { handleSessionFailure(it) }

  suspend fun getPreferredShowerStoreId(): String =
    preferencesStore.getCurrent().ujingPreferredShowerStoreId.orEmpty()

  suspend fun savePreferredShowerStore(storeId: String?) {
    preferencesStore.saveUjingPreferredShowerStore(storeId)
  }

  private suspend fun showerCandidateSubjectIds(): List<Int> =
    listOf(
      getShowerSubjectId(),
      UjingClient.DEFAULT_SUBJECT_ID,
      getSubjectId(),
    ).filter { it > 0 }.distinct()

  private suspend fun persistValidSubjectId(subjectId: Int) {
    if (subjectId <= 0) return
    vault.putString(VaultKeys.UJING_SUBJECT_ID, subjectId.toString())
    preferencesStore.setUjingSubjectId(subjectId)
  }

  private suspend fun persistShowerSubjectId(subjectId: Int) {
    if (subjectId <= 0) return
    preferencesStore.setUjingShowerSubjectId(subjectId)
  }

  fun classifyQrCode(qrCode: String): UjingServiceCategory = UjingClient.classifyQrCode(qrCode)

  suspend fun sendCaptcha(mobile: String, voice: Boolean = false): Result<Unit> =
    client.sendCaptcha(mobile = mobile, voice = voice)

  suspend fun login(mobile: String, captcha: String): Result<UjingLoginResult> {
    val loginRes = client.login(mobile = mobile, captcha = captcha)
    if (loginRes.isFailure) {
      val err = loginRes.exceptionOrNull()!!
      updateHealth(
        status = ConnectorStatus.ERROR,
        summary = err.message ?: "U 净登录失败",
      )
      return Result.failure(err)
    }

    val result = loginRes.getOrThrow()
    val effectiveSubject = result.subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
    persistValidSubjectId(effectiveSubject)
    lastZeroBalanceDiscoveryMs = 0L

    val balance = refreshBalance().getOrNull()
    val summary = buildHealthySummary(result.maskedPhone, balance)
    updateHealth(status = ConnectorStatus.HEALTHY, summary = summary)
    return Result.success(result.copy(subjectId = effectiveSubject))
  }

  suspend fun logout() {
    lastZeroBalanceDiscoveryMs = 0L
    client.clearSession()
    preferencesStore.saveUjingBalance(null)
    preferencesStore.saveActiveUjingSession(null)
    updateHealth(
      status = ConnectorStatus.NOT_CONFIGURED,
      summary = "未登录手机号，点击服务页绑定",
      syncedAt = null,
    )
  }

  override suspend fun probeHealth(): ConnectorHealth {
    if (!isLoggedIn()) {
      return updateHealth(
        status = ConnectorStatus.NOT_CONFIGURED,
        summary = "未登录手机号，点击服务页绑定",
        syncedAt = null,
      )
    }

    // Use the exact same read-only `refreshBalance()` endpoint (`GET bill/user/balance`) as opening
    // the U净 widget — zero SMS risk, and keeps Diagnostics 100% consistent with the widget status.
    return refreshBalance().fold(
      onSuccess = { balance ->
        if (getMaskedPhone().isNullOrBlank()) {
          runSuspendCatching { client.fetchUserProfile().getOrNull() }
            .getOrNull()
            ?.maskedPhone
            ?.takeIf { it.isNotBlank() }
            ?.let { vault.putString(VaultKeys.UJING_PHONE_MASKED, it) }
        }
        val maskedPhone = getMaskedPhone().orEmpty()
        updateHealth(
          status = ConnectorStatus.HEALTHY,
          summary = buildHealthySummary(maskedPhone, balance),
        )
      },
      onFailure = { err ->
        if (err is UjingSessionExpiredException) {
          markSessionExpired()
        } else {
          val cachedBalance = preferencesStore.getCurrent().ujingBalance
          val maskedPhone = getMaskedPhone().orEmpty()
          val prefix = if (cachedBalance != null) {
            "离线缓存 · ${buildHealthySummary(maskedPhone, cachedBalance)}"
          } else {
            err.message ?: "U 净网络探测异常"
          }
          updateHealth(
            status = ConnectorStatus.DEGRADED,
            summary = prefix,
          )
        }
      },
    )
  }

  // endregion

  // region Balance & Recharge

  suspend fun refreshBalance(profileSubjectHint: Int = 0): Result<UjingBalance> {
    val tried = LinkedHashSet<Int>()
    var bestZero: Pair<Int, UjingBalance>? = null
    var lastError: Throwable? = null

    suspend fun probeSubject(sid: Int): Result<UjingBalance>? {
      if (sid <= 0 || !tried.add(sid)) return null
      val res = client.fetchBalance(sid)
      if (res.isSuccess) {
        val bal = res.getOrThrow()
        if (bal.totalBalance.fen > 0L) {
          return commitBalance(sid, bal)
        }
        if (bestZero == null) bestZero = sid to bal
        return null
      }
      val err = res.exceptionOrNull()!!
      handleSessionFailure(err)
      if (err is UjingSessionExpiredException) return Result.failure(err)
      lastError = err
      return null
    }

    // Fast path: check currently persisted subject first (plus profile hint if provided).
    probeSubject(getSubjectId())?.let { return it }
    if (profileSubjectHint > 0) {
      probeSubject(profileSubjectHint)?.let { return it }
    }

    // If balance came back 0 (or failed), discover all Tiangong serviceSubjectIds from profile,
    // user order histories (washer/water/shower/dryer), and nearby campus stores so the true
    // ticket-holding subject is always found and persisted — throttled by a 10-minute cooldown
    // for genuinely zero-balance accounts so repeat refreshes don't fire 7+ extra requests every time.
    val nowMs = clockMs()
    val shouldDiscover = lastZeroBalanceDiscoveryMs == 0L ||
      nowMs - lastZeroBalanceDiscoveryMs >= ZERO_BALANCE_DISCOVERY_COOLDOWN_MS
    val discovered = mutableListOf<Int>()
    if (shouldDiscover) {
      discovered += client.discoverCandidateSubjectIds()
    }
    discovered += UjingClient.SECONDARY_CAMPUS_SUBJECT_ID
    discovered += UjingClient.DEFAULT_SUBJECT_ID

    var bestPositive: Pair<Int, UjingBalance>? = null
    for (sid in discovered.distinct().take(MAX_BALANCE_SUBJECT_PROBES)) {
      if (sid <= 0 || !tried.add(sid)) continue
      val res = client.fetchBalance(sid)
      if (res.isSuccess) {
        val bal = res.getOrThrow()
        if (bal.totalBalance.fen > 0L) {
          if (bestPositive == null || bal.totalBalance.fen > bestPositive.second.totalBalance.fen) {
            bestPositive = sid to bal
          }
        } else if (bestZero == null) {
          bestZero = sid to bal
        }
      } else {
        val err = res.exceptionOrNull()!!
        handleSessionFailure(err)
        if (err is UjingSessionExpiredException) return Result.failure(err)
        lastError = err
      }
    }

    bestPositive?.let { (sid, posBal) ->
      if (shouldDiscover) lastZeroBalanceDiscoveryMs = clockMs()
      return commitBalance(sid, posBal)
    }
    bestZero?.let { (sid, zeroBal) ->
      if (shouldDiscover) lastZeroBalanceDiscoveryMs = clockMs()
      return commitBalance(sid, zeroBal)
    }
    return Result.failure(lastError ?: UjingApiException(-1, "获取 U 净余额失败"))
  }

  private suspend fun commitBalance(subjectId: Int, balance: UjingBalance): Result<UjingBalance> {
    persistValidSubjectId(subjectId)
    preferencesStore.saveUjingBalance(balance)
    val masked = getMaskedPhone().orEmpty()
    updateHealth(
      status = ConnectorStatus.HEALTHY,
      summary = buildHealthySummary(masked, balance),
    )
    return Result.success(balance)
  }

  suspend fun fetchRechargeItems(): Result<List<UjingRechargeItem>> =
    client.fetchRechargeItems().onFailure { handleSessionFailure(it) }

  suspend fun createRechargeOrder(
    totalFeeFen: Long,
    channel: String = "alipay",
  ): Result<UjingRechargeCreateResult> =
    client.createRechargeOrder(
      totalFeeFen = totalFeeFen,
      subjectId = getSubjectId(),
      channel = channel,
    ).onFailure { handleSessionFailure(it) }

  suspend fun confirmRechargePaid(): Result<UjingRechargeStatusResult> =
    client.checkRechargeLastStatus()
      .onSuccess { status ->
        if (status.paid) {
          lastZeroBalanceDiscoveryMs = 0L
          runSuspendCatching { refreshBalance() }
        }
      }
      .onFailure { handleSessionFailure(it) }

  // endregion

  // region Washer (BA)

  suspend fun fetchNearStores(
    lat: Double = UjingClient.DEFAULT_LAT,
    lont: Double = UjingClient.DEFAULT_LONT,
    keyword: String = "",
    page: Int = 1,
    size: Int = 20,
  ): Result<List<UjingStoreSummary>> =
    if (keyword.isBlank() && page == 1) {
      client.fetchCampusRadarStores(lat, lont).onSuccess { stores ->
        if (stores.isNotEmpty()) {
          runSuspendCatching { preferencesStore.saveUjingCachedStores(stores, clockMs()) }
        }
      }
    } else if (page == 1) {
      client.fetchNearStoresAllPages(
        lat = lat,
        lont = lont,
        keyword = keyword,
        maxPages = 3,
        pageSize = maxOf(size, 50),
        scopeOverride = "20000",
      ).map { list ->
        val tguOnly = list.filter { UjingClient.isTiangongCampusStore(it) }
        if (tguOnly.isNotEmpty()) tguOnly else list
      }
    } else {
      client.fetchNearStores(lat, lont, keyword, page, maxOf(size, 50))
    }.onFailure { handleSessionFailure(it) }

  suspend fun fetchStoreDevices(storeId: String): Result<List<UjingStoreDeviceSlot>> =
    client.fetchStoreDevices(storeId).onFailure { handleSessionFailure(it) }

  suspend fun savePreferredStore(storeId: String?, storeName: String?) {
    preferencesStore.saveUjingPreferredStore(storeId, storeName)
  }

  suspend fun scanWasherWithModes(qrCode: String): Result<Pair<UjingDevice, List<UjingWashMode>>> =
    client.scanWasher(qrCode)
      .map { scanned ->
        val detail = client.fetchWasherProgramDetail(scanned.deviceId).getOrNull()
        val aliases = preferencesStore.getCurrent().ujingDeviceAliases
        val existing = repository.getUjingDevicesOnce().firstOrNull { it.deviceId == scanned.deviceId }
        val builtLabel = buildReadableWasherLabel(
          storeName = detail?.storeName.orEmpty(),
          deviceNo = detail?.deviceNo.orEmpty(),
          deviceTypeName = detail?.deviceTypeName.orEmpty(),
          fallbackLabel = scanned.label,
        )
        val finalLabel = aliases[scanned.deviceId]?.takeIf { it.isNotBlank() }
          ?: existing?.label?.takeIf { it.isNotBlank() && !isRawHexDeviceLabel(it) && it != "U 净洗衣机" }
          ?: builtLabel
        val merged = scanned.copy(
          label = finalLabel,
          storeId = detail?.storeId?.takeIf { it.isNotBlank() } ?: scanned.storeId,
          macAddress = detail?.macAddress?.takeIf { it.isNotBlank() } ?: scanned.macAddress,
          moduleType = detail?.moduleType?.takeIf { it != UjingModuleType.UNKNOWN } ?: scanned.moduleType,
          deviceTypeId = detail?.deviceTypeId?.takeIf { it > 0 } ?: scanned.deviceTypeId,
          washerType = detail?.washerType?.takeIf { it > 0 } ?: scanned.washerType,
          pinned = existing?.pinned ?: false,
        )
        repository.saveUjingDevice(merged)
        merged to detail?.modes.orEmpty()
      }
      .onFailure { handleSessionFailure(it) }

  suspend fun scanWasher(qrCode: String): Result<UjingDevice> =
    scanWasherWithModes(qrCode).map { it.first }

  /**
   * Reconnects a saved washer directly inside the 洗烘 tab without passing through generic
   * QR tab-routing. Falls back to `fetchWasherProgramDetail(device.deviceId)` if the QR scan
   * endpoint returns unavailable or QR is missing, preserving busy/occupied diagnostics cleanly.
   */
  suspend fun reconnectSavedWasher(device: UjingDevice): Result<Pair<UjingDevice, List<UjingWashMode>>> {
    if (device.qrCode.isNotBlank()) {
      val viaScan = scanWasherWithModes(device.qrCode)
      if (viaScan.isSuccess) return viaScan
      val scanErr = viaScan.exceptionOrNull()
      if (scanErr is UjingSessionExpiredException) return Result.failure(scanErr)
    }
    return client.fetchWasherProgramDetail(device.deviceId)
      .map { detail ->
        val aliases = preferencesStore.getCurrent().ujingDeviceAliases
        val finalLabel = aliases[device.deviceId]?.takeIf { it.isNotBlank() }
          ?: device.label.takeIf { it.isNotBlank() && !isRawHexDeviceLabel(it) }
          ?: buildReadableWasherLabel(
            storeName = detail.storeName,
            deviceNo = detail.deviceNo,
            deviceTypeName = detail.deviceTypeName,
            fallbackLabel = "U 净洗衣机",
          )
        val merged = device.copy(
          label = finalLabel,
          storeId = detail.storeId.ifBlank { device.storeId },
          macAddress = detail.macAddress.ifBlank { device.macAddress },
          moduleType = detail.moduleType.takeIf { it != UjingModuleType.UNKNOWN } ?: device.moduleType,
          deviceTypeId = detail.deviceTypeId.takeIf { it > 0 } ?: device.deviceTypeId,
          washerType = detail.washerType.takeIf { it > 0 } ?: device.washerType,
          createOrderEnabled = detail.modes.isNotEmpty(),
          statusText = if (detail.modes.isNotEmpty()) "可下单" else "当前设备可能被占用或离线，请现场确认",
          updatedAtEpochMs = System.currentTimeMillis(),
        )
        repository.saveUjingDevice(merged)
        merged to detail.modes
      }
      .onFailure { handleSessionFailure(it) }
  }

  /** Fetches recent orders for any of the 4 U净 sub-menus and archives them into Room history. */
  suspend fun fetchRecentOrders(category: UjingServiceCategory): Result<List<UjingOrderRecord>> =
    when (category) {
      UjingServiceCategory.WASHER -> client.fetchWasherOrders()
      UjingServiceCategory.WATER -> client.fetchWaterOrderEntries().map { list -> list.map { it.second } }
      UjingServiceCategory.SHOWER -> client.fetchShowerOrders()
      UjingServiceCategory.DRYER, UjingServiceCategory.UNKNOWN -> client.fetchDryerOrders()
    }
      .onSuccess { records -> UjingTrackingProbeHelper.archiveOrderRecords(repository, records) }
      .onFailure { handleSessionFailure(it) }

  suspend fun syncAllBillArchive(): Result<Int> =
    UjingTrackingProbeHelper.syncAllBillCategories(client, repository)

  suspend fun probeTrackedMachine(machine: com.togouni.core.model.TrackedUjingMachine): Result<UjingMachineProbeResult> =
    UjingTrackingProbeHelper.probeTrackedMachine(client, machine)
      .onFailure { handleSessionFailure(it) }

  suspend fun fetchWashModes(deviceId: String): Result<List<UjingWashMode>> =
    client.fetchWashModes(deviceId).onFailure { handleSessionFailure(it) }

  suspend fun createWasherOrder(
    device: UjingDevice,
    mode: UjingWashMode,
    channel: String = "alipay",
  ): Result<UjingPreparedOrder> {
    // Ensure storeId / deviceTypeId / washerType / subjectId are populated from program/info.
    var effectiveStoreId = device.storeId
    var effectiveTypeId = device.deviceTypeId
    var effectiveWasherType = device.washerType
    var effectiveSubjectId = getSubjectId()
    val detail = client.fetchWasherProgramDetail(device.deviceId).getOrNull()
    if (detail != null) {
      if (effectiveStoreId.isBlank()) effectiveStoreId = detail.storeId
      if (effectiveTypeId <= 0) effectiveTypeId = detail.deviceTypeId
      if (detail.washerType > 0) effectiveWasherType = detail.washerType
      if (detail.serviceSubjectId > 0) effectiveSubjectId = detail.serviceSubjectId
    }

    val orderIdRes = client.createWasherOrder(
      deviceId = device.deviceId,
      workModelId = mode.workModelId,
      deviceTypeId = effectiveTypeId,
      storeId = effectiveStoreId,
      washerType = effectiveWasherType,
    ).onFailure { handleSessionFailure(it) }
    if (orderIdRes.isFailure) return Result.failure(orderIdRes.exceptionOrNull()!!)

    val orderId = orderIdRes.getOrThrow()
    return try {
      var resolvedChannel = channel
      var branchType = 0
      var chooseSign = 0
      if (channel != "ticketPay") {
        val methods = client.fetchPayMethods(
          orderId = orderId,
          serviceSubjectId = effectiveSubjectId,
          deviceId = device.deviceId,
          appCode = UjingClient.APP_CODE_WASHER,
        ).getOrDefault(emptyList()).filterNot { it.needUpgrade }
        val preferred = listOf("alipay", "alipayF2F")
        val matched = preferred.firstNotNullOfOrNull { p ->
          methods.firstOrNull { it.channel.equals(p, ignoreCase = true) }
        }
        if (matched != null) {
          resolvedChannel = matched.channel
          branchType = matched.branchType
          chooseSign = if (matched.signed) 1 else 0
        }
      }

      val payArgsRes = client.fetchPaymentArguments(
        orderId = orderId,
        appCode = UjingClient.APP_CODE_WASHER,
        channel = resolvedChannel,
        branchType = branchType,
        chooseSign = chooseSign,
      )
      if (payArgsRes.isFailure) {
        val err = payArgsRes.exceptionOrNull()!!
        handleSessionFailure(err)
        if (err !is UjingSessionExpiredException) {
          withContext(NonCancellable) {
            runCatching { client.cancelWasherOrder(orderId) }
          }
        }
        Result.failure(err)
      } else {
        Result.success(
          UjingPreparedOrder(
            orderId = orderId,
            paymentArgs = payArgsRes.getOrThrow(),
            modeName = mode.name,
            durationMinutes = mode.durationMinutes,
            amountFen = mode.effectivePriceFen,
          ),
        )
      }
    } catch (ce: CancellationException) {
      withContext(NonCancellable) {
        runCatching { client.cancelWasherOrder(orderId) }
      }
      throw ce
    }
  }

  suspend fun controlWasherStart(orderId: String): Result<Unit> =
    client.controlWasherOrder(orderId, "start").onFailure { handleSessionFailure(it) }

  suspend fun confirmWasherPayment(
    orderId: String,
    deviceLabel: String,
    modeName: String,
    durationMinutes: Int,
    channel: String = "alipay",
  ): Result<UjingPayStatusResult> {
    val statusRes = confirmOrderPaid(
      orderId = orderId,
      channel = channel,
      appCode = UjingClient.APP_CODE_WASHER,
    )
    return statusRes.onSuccess { payStatus ->
      if (payStatus.paid) {
        recordActiveSession(
          orderId = orderId,
          deviceLabel = deviceLabel,
          category = UjingServiceCategory.WASHER,
          modeName = modeName,
          durationMinutes = durationMinutes,
        )
        runSuspendCatching { refreshBalance() }
      }
    }
  }

  suspend fun cancelWasherOrder(orderId: String): Result<Unit> =
    client.cancelWasherOrder(orderId).onFailure { handleSessionFailure(it) }

  suspend fun clearActiveSession() {
    preferencesStore.saveActiveUjingSession(null)
  }

  suspend fun togglePinDevice(deviceId: String) {
    val existing = repository.getUjingDevicesOnce().firstOrNull { it.deviceId == deviceId } ?: return
    repository.saveUjingDevice(existing.copy(pinned = !existing.pinned))
  }

  suspend fun renameSavedDevice(deviceId: String, alias: String?) {
    val trimmed = alias?.trim().orEmpty()
    preferencesStore.setUjingDeviceAlias(deviceId, trimmed.ifBlank { null })
    val existing = repository.getUjingDevicesOnce().firstOrNull { it.deviceId == deviceId } ?: return
    if (trimmed.isNotBlank()) {
      repository.saveUjingDevice(existing.copy(label = trimmed, updatedAtEpochMs = clockMs()))
    }
  }

  suspend fun deleteSavedDevice(deviceId: String) {
    preferencesStore.setUjingDeviceAlias(deviceId, null)
    repository.deleteUjingDevice(deviceId)
  }

  // endregion

  // region Water (CA)

  suspend fun scanWaterDevice(
    cd: String,
    moduleId: String,
    qrCode: String = "",
  ): Result<UjingWaterSubjectResult> =
    client.waterChangeSubject(cd = cd, moduleId = moduleId)
      .map { info ->
        if (info.subjectId > 0) {
          vault.putString(VaultKeys.UJING_SUBJECT_ID, info.subjectId.toString())
          preferencesStore.setUjingSubjectId(info.subjectId)
        }
        val devId = info.deviceId.ifBlank { cd.trim() }
        var resolvedLabel = info.deviceName
        if (devId.isNotBlank()) {
          val aliases = preferencesStore.getCurrent().ujingDeviceAliases
          val existing = repository.getUjingDevicesOnce().firstOrNull { it.deviceId == devId }
          resolvedLabel = aliases[devId]?.takeIf { it.isNotBlank() }
            ?: info.deviceName.takeIf { it.isNotBlank() }
            ?: existing?.label?.takeIf { it.isNotBlank() && !isRawHexDeviceLabel(it) }
            ?: "饮水机 #${devId.takeLast(4)}"
          repository.saveUjingDevice(
            UjingDevice(
              deviceId = devId,
              qrCode = qrCode.ifBlank { "?cd=${cd.trim()}&moduleId=${moduleId.ifBlank { "7" }}" },
              label = resolvedLabel,
              serviceCategory = UjingServiceCategory.WATER,
              pinned = existing?.pinned ?: false,
              updatedAtEpochMs = clockMs(),
            ),
          )
        }
        info.copy(deviceId = devId, deviceName = resolvedLabel)
      }
      .onFailure { handleSessionFailure(it) }

  suspend fun createWaterOrder(
    deviceId: String,
    moduleId: String,
    productNum: Int = 1,
  ): Result<String> {
    val subjectId = getSubjectId()
    return client.createWaterOrder(
      deviceId = deviceId,
      moduleId = moduleId,
      subjectId = subjectId,
      productNum = productNum,
    ).onFailure { handleSessionFailure(it) }
  }

  suspend fun fetchWaterOrders(page: Int = 1, limit: Int = 20): Result<List<UjingWaterOrder>> =
    client.fetchWaterOrders(page = page, limit = limit).onFailure { handleSessionFailure(it) }

  suspend fun getWaterFixCode(): Result<UjingWaterFixCode> =
    client.getWaterFixCode(getSubjectId()).onFailure { handleSessionFailure(it) }

  suspend fun setWaterFixCode(keyword: String): Result<Unit> =
    client.setWaterFixCode(getSubjectId(), keyword).onFailure { handleSessionFailure(it) }

  suspend fun setWaterFixCodeEnabled(enabled: Boolean): Result<Unit> =
    client.setWaterFixCodeEnabled(getSubjectId(), enabled).onFailure { handleSessionFailure(it) }

  // endregion

  // region Shower (DA)

  suspend fun fetchShowerStores(): Result<Pair<String, List<UjingShowerStore>>> {
    var lastError: Throwable? = null
    var emptySuccess: Pair<String, List<UjingShowerStore>>? = null
    for (sid in showerCandidateSubjectIds()) {
      val res = client.fetchShowerStores(sid)
      if (res.isSuccess) {
        val pair = res.getOrThrow()
        if (pair.second.isNotEmpty()) {
          persistShowerSubjectId(sid)
          return Result.success(pair)
        }
        if (emptySuccess == null) emptySuccess = pair
        continue
      }
      val err = res.exceptionOrNull()!!
      handleSessionFailure(err)
      if (err is UjingSessionExpiredException) return Result.failure(err)
      lastError = err
    }
    emptySuccess?.let { return Result.success(it) }
    return Result.failure(lastError ?: UjingApiException(-1, "获取洗浴门店失败"))
  }

  suspend fun fetchShowerRealtime(storeId: String): Result<UjingShowerStore> =
    client.fetchShowerRealtime(storeId).onFailure { handleSessionFailure(it) }

  suspend fun fetchShowerUserStatus(): Result<UjingShowerUserStatus> {
    var lastError: Throwable? = null
    for (sid in showerCandidateSubjectIds()) {
      val res = client.fetchShowerUserStatus(sid)
      if (res.isSuccess) {
        persistShowerSubjectId(sid)
        val status = res.getOrThrow()
        val showerBal = status.rechargeBalanceFen
        val currentBal = preferencesStore.getCurrent().ujingBalance
        if (showerBal != null && showerBal > 0L && (currentBal == null || currentBal.totalBalance.fen == 0L)) {
          preferencesStore.saveUjingBalance(
            UjingBalance(rechargeBalanceFen = showerBal, updatedAtEpochMs = clockMs()),
          )
        }
        return Result.success(status)
      }
      val err = res.exceptionOrNull()!!
      handleSessionFailure(err)
      if (err is UjingSessionExpiredException) return Result.failure(err)
      lastError = err
    }
    return Result.failure(lastError ?: UjingApiException(-1, "获取洗浴状态失败"))
  }

  suspend fun getShowerCode(): Result<String> {
    var lastError: Throwable? = null
    for (sid in showerCandidateSubjectIds()) {
      val res = client.getShowerCode(sid)
      if (res.isSuccess) {
        persistShowerSubjectId(sid)
        return res
      }
      val err = res.exceptionOrNull()!!
      handleSessionFailure(err)
      if (err is UjingSessionExpiredException) return Result.failure(err)
      lastError = err
    }
    return Result.failure(lastError ?: UjingApiException(-1, "获取洗浴用水码失败"))
  }

  suspend fun saveShowerCode(code6: String, isUpdate: Boolean): Result<Unit> =
    client.createOrUpdateShowerCode(getShowerSubjectId(), code6, isUpdate)
      .onFailure { handleSessionFailure(it) }

  suspend fun activateShowerCode(
    storeId: String,
    code8: String,
    hours: Int,
  ): Result<UjingShowerActivationResult> =
    client.activateShowerCode(getShowerSubjectId(), storeId, code8, hours)
      .onFailure { handleSessionFailure(it) }

  suspend fun cancelShowerCode(storeId: String, code8: String): Result<Unit> =
    client.cancelShowerCode(getShowerSubjectId(), storeId, code8)
      .onFailure { handleSessionFailure(it) }

  // endregion

  // region Dryer (FA)

  suspend fun scanDryer(qrCode: String): Result<UjingDryerScanInfo> =
    client.scanDryer(qrCode)
      .map { info ->
        val aliases = preferencesStore.getCurrent().ujingDeviceAliases
        val keyId = info.hubDeviceId.ifBlank { info.subDeviceId }
        val existing = repository.getUjingDevicesOnce().firstOrNull { it.deviceId == keyId || it.deviceId == info.subDeviceId }
        val richInfoName = info.deviceName.takeIf { it.isNotBlank() && !it.startsWith("吹风机机柜 (") && !isRawHexDeviceLabel(it) }
        val label = aliases[keyId]?.takeIf { it.isNotBlank() }
          ?: richInfoName
          ?: existing?.label?.takeIf { it.isNotBlank() && !isRawHexDeviceLabel(it) && !it.startsWith("吹风机机柜 (") }
          ?: info.deviceName.ifBlank { "吹风机 #${keyId.takeLast(4)}" }
        repository.saveUjingDevice(
          UjingDevice(
            deviceId = keyId,
            qrCode = qrCode.trim(),
            label = label,
            serviceCategory = UjingServiceCategory.DRYER,
            macAddress = info.macAddress,
            moduleType = UjingModuleType.CYPRESS_BLE,
            createOrderEnabled = info.createOrderEnabled,
            statusText = info.reason.ifBlank { if (info.createOrderEnabled) "可用" else "暂不可用" },
            pinned = existing?.pinned ?: false,
            updatedAtEpochMs = clockMs(),
          ),
        )
        info.copy(deviceName = label)
      }
      .onFailure { handleSessionFailure(it) }

  suspend fun selectDryerSubDevice(
    current: UjingDryerScanInfo,
    subDevice: UjingDryerSubDevice,
  ): Result<UjingDryerScanInfo> {
    val livePair = client.fetchDryerSubDeviceStatus(subDevice.subDeviceId).getOrNull()
    val refreshedSub = if (livePair != null) {
      val (liveStatus, liveReason) = livePair
      subDevice.copy(
        status = liveStatus,
        reason = if (liveStatus == 1) "" else liveReason.ifBlank { subDevice.reason },
      )
    } else {
      subDevice
    }
    val updatedSubs = current.subDevices.map { s ->
      if (s.subDeviceId == refreshedSub.subDeviceId) refreshedSub else s
    }
    return client.fetchDryerModels(refreshedSub.subDeviceId)
      .map { models ->
        current.copy(
          subDeviceId = refreshedSub.subDeviceId,
          deviceIndex = refreshedSub.index,
          createOrderEnabled = refreshedSub.isIdle,
          reason = if (refreshedSub.isIdle) "" else refreshedSub.reason.ifBlank { "${refreshedSub.displayName}使用中" },
          models = models,
          subDevices = updatedSubs,
        )
      }
      .onFailure { handleSessionFailure(it) }
  }

  suspend fun diagnoseDryerCabinet(qrCode: String): Result<String> =
    client.diagnoseDryerCabinet(qrCode).onFailure { handleSessionFailure(it) }

  suspend fun createDryerOrder(
    scanInfo: UjingDryerScanInfo,
    model: UjingDryerModel,
    channel: String = "alipay",
  ): Result<UjingPreparedOrder> {
    val orderIdRes = client.createDryerOrder(
      hubDeviceId = scanInfo.hubDeviceId,
      subDeviceId = scanInfo.subDeviceId,
      priceTagId = model.priceTagId,
      hubDeviceModelId = model.hubDeviceModelId,
    ).onFailure { handleSessionFailure(it) }
    if (orderIdRes.isFailure) return Result.failure(orderIdRes.exceptionOrNull()!!)

    val orderId = orderIdRes.getOrThrow()
    var resolvedChannel = channel
    var branchType = 0
    var chooseSign = 0
    if (channel != "ticketPay") {
      val methods = client.fetchPayMethods(
        orderId = orderId,
        serviceSubjectId = getSubjectId(),
        deviceId = scanInfo.subDeviceId,
        appCode = UjingClient.APP_CODE_DRYER,
      ).getOrDefault(emptyList()).filterNot { it.needUpgrade }
      val preferred = listOf("alipay", "alipayF2F")
      val matched = preferred.firstNotNullOfOrNull { p ->
        methods.firstOrNull { it.channel.equals(p, ignoreCase = true) }
      }
      if (matched != null) {
        resolvedChannel = matched.channel
        branchType = matched.branchType
        chooseSign = if (matched.signed) 1 else 0
      }
    }
    return client.fetchPaymentArguments(
      orderId = orderId,
      appCode = UjingClient.APP_CODE_DRYER,
      channel = resolvedChannel,
      branchType = branchType,
      chooseSign = chooseSign,
    ).onFailure { handleSessionFailure(it) }.map { args ->
      UjingPreparedOrder(
        orderId = orderId,
        paymentArgs = args,
        modeName = model.name,
        durationMinutes = model.durationMinutes,
        amountFen = model.priceFen,
      )
    }
  }

  suspend fun confirmDryerPayment(
    orderId: String,
    deviceLabel: String,
    model: UjingDryerModel,
    channel: String = "alipay",
  ): Result<UjingPayStatusResult> {
    val statusRes = confirmOrderPaid(
      orderId = orderId,
      channel = channel,
      appCode = UjingClient.APP_CODE_DRYER,
    )
    return statusRes.onSuccess { payStatus ->
      if (payStatus.paid) {
        recordActiveSession(
          orderId = orderId,
          deviceLabel = deviceLabel,
          category = UjingServiceCategory.DRYER,
          modeName = model.name,
          durationMinutes = model.durationMinutes,
        )
        runSuspendCatching { refreshBalance() }
      }
    }
  }

  // endregion

  // region Smart Multi-Category QR Resolution

  /**
   * Resolves any scanned U净 QR code (washer, water dispenser, dryer, shower, or opaque short link)
   * without blindly forcing unknown URLs into Washer.
   * 1) Follows U净 short-link redirects when initial classification is ambiguous.
   * 2) Probes the highest-confidence category first, falling back across other device APIs on
   *    non-auth failures so water dispensers and dryers with generic `q.ujing.com.cn` URLs work reliably.
   */
  suspend fun resolveScannedQr(
    rawQr: String,
    preferredCategory: UjingServiceCategory? = null,
  ): UjingQrResolutionResult {
    val trimmed = rawQr.trim()
    if (trimmed.isBlank()) {
      return UjingQrResolutionResult.Failed(preferredCategory, IllegalArgumentException("二维码内容为空"))
    }

    val initialCat = classifyQrCode(trimmed)
    val resolvedQr = if (
      initialCat == UjingServiceCategory.UNKNOWN &&
      (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true))
    ) {
      client.resolveQrRedirectUrl(trimmed)
    } else {
      trimmed
    }
    val resolvedCat = classifyQrCode(resolvedQr)
    val effectiveDetected = when {
      resolvedCat != UjingServiceCategory.UNKNOWN -> resolvedCat
      initialCat != UjingServiceCategory.UNKNOWN -> initialCat
      else -> UjingServiceCategory.UNKNOWN
    }

    if (effectiveDetected == UjingServiceCategory.SHOWER) {
      return UjingQrResolutionResult.Shower("已识别为洗浴设备二维码，请在洗浴页激活 8 位用水码后使用")
    }

    val qrCandidates = listOf(trimmed, resolvedQr).distinct()
    val parsedWater = qrCandidates
      .map { UjingClient.parseWaterQr(it) }
      .firstOrNull { it.isValid }

    val probeOrder = LinkedHashSet<UjingServiceCategory>()
    if (effectiveDetected != UjingServiceCategory.UNKNOWN) {
      probeOrder += effectiveDetected
    }
    if (preferredCategory != null &&
      preferredCategory != UjingServiceCategory.UNKNOWN &&
      preferredCategory != UjingServiceCategory.SHOWER
    ) {
      probeOrder += preferredCategory
    }
    if (parsedWater != null) {
      probeOrder += UjingServiceCategory.WATER
    }
    probeOrder += UjingServiceCategory.WASHER
    probeOrder += UjingServiceCategory.DRYER
    if (parsedWater == null) {
      probeOrder += UjingServiceCategory.WATER
    }

    var primaryError: Throwable? = null
    for (cat in probeOrder) {
      when (cat) {
        UjingServiceCategory.WATER -> {
          val waterParse = parsedWater ?: UjingClient.parseWaterQr(resolvedQr)
          if (!waterParse.isValid) {
            if (effectiveDetected == UjingServiceCategory.WATER && primaryError == null) {
              primaryError = UjingApiException(-1, waterParse.errorMessage ?: "无法识别该饮水机二维码")
            }
            continue
          }
          val waterRes = scanWaterDevice(
            cd = waterParse.cd,
            moduleId = waterParse.moduleId,
            qrCode = resolvedQr,
          )
          if (waterRes.isSuccess) {
            val info = waterRes.getOrThrow()
            val devId = info.deviceId.ifBlank { waterParse.cd }
            val label = info.deviceName.ifBlank { "饮水机 #${devId.takeLast(4)}" }
            return UjingQrResolutionResult.Water(
              deviceId = devId,
              moduleId = waterParse.moduleId,
              label = label,
            )
          }
          val err = waterRes.exceptionOrNull()!!
          if (err is UjingSessionExpiredException) {
            return UjingQrResolutionResult.Failed(UjingServiceCategory.WATER, err)
          }
          if (primaryError == null) primaryError = err
        }
        UjingServiceCategory.DRYER -> {
          for (candidate in qrCandidates) {
            val dryerRes = scanDryer(candidate)
            if (dryerRes.isSuccess) {
              return UjingQrResolutionResult.Dryer(dryerRes.getOrThrow())
            }
            val err = dryerRes.exceptionOrNull()!!
            if (err is UjingSessionExpiredException) {
              return UjingQrResolutionResult.Failed(UjingServiceCategory.DRYER, err)
            }
            if (primaryError == null) primaryError = err
          }
        }
        UjingServiceCategory.WASHER -> {
          for (candidate in qrCandidates) {
            val washerRes = scanWasherWithModes(candidate)
            if (washerRes.isSuccess) {
              val (device, initialModes) = washerRes.getOrThrow()
              val modes = initialModes.ifEmpty { fetchWashModes(device.deviceId).getOrDefault(emptyList()) }
              return UjingQrResolutionResult.Washer(device = device, modes = modes)
            }
            val err = washerRes.exceptionOrNull()!!
            if (err is UjingSessionExpiredException) {
              return UjingQrResolutionResult.Failed(UjingServiceCategory.WASHER, err)
            }
            if (primaryError == null) primaryError = err
          }
        }
        else -> Unit
      }
    }

    val hint = effectiveDetected.takeIf { it != UjingServiceCategory.UNKNOWN } ?: preferredCategory
    return UjingQrResolutionResult.Failed(
      categoryHint = hint,
      error = primaryError ?: UjingApiException(-1, "未能识别该 U 净设备二维码，请确认二维码清晰且设备在线"),
    )
  }

  // endregion

  // region Internal Helpers

  private suspend fun confirmOrderPaid(
    orderId: String,
    channel: String,
    appCode: String,
  ): Result<UjingPayStatusResult> {
    val primary = client.checkPayStatus(orderId = orderId, channel = channel, appCode = appCode)
    if (primary.isSuccess && primary.getOrThrow().paid) {
      return primary
    }
    primary.exceptionOrNull()?.let { err ->
      if (err is UjingSessionExpiredException) {
        markSessionExpired()
        return Result.failure(err)
      }
    }
    return client.checkLastPayStatus(orderId = orderId, appCode = appCode)
      .onFailure { handleSessionFailure(it) }
  }

  private suspend fun recordActiveSession(
    orderId: String,
    deviceLabel: String,
    category: UjingServiceCategory,
    modeName: String,
    durationMinutes: Int,
  ) {
    val now = clockMs()
    val durationMs = durationMinutes.coerceAtLeast(1) * 60_000L
    preferencesStore.saveActiveUjingSession(
      UjingActiveSession(
        orderId = orderId,
        deviceLabel = deviceLabel,
        serviceCategory = category,
        modeName = modeName,
        startedAtEpochMs = now,
        expectedEndEpochMs = now + durationMs,
      ),
    )
  }

  private suspend fun handleSessionFailure(err: Throwable) {
    if (err is UjingSessionExpiredException) {
      markSessionExpired()
    }
  }

  private suspend fun markSessionExpired(): ConnectorHealth {
    client.clearSession()
    return updateHealth(
      status = ConnectorStatus.SESSION_EXPIRED,
      summary = "U 净登录态已过期，请重新验证手机号",
    )
  }

  private suspend fun updateHealth(
    status: ConnectorStatus,
    summary: String,
    syncedAt: Long? = clockMs(),
  ): ConnectorHealth {
    val health = ConnectorHealth(
      id = CampusConnectorId.UJING,
      displayName = DISPLAY_NAME,
      status = status,
      summary = summary,
      lastSyncedEpochMs = syncedAt,
    )
    repository.updateHealth(health)
    return health
  }

  private fun buildHealthySummary(maskedPhone: String, balance: UjingBalance?): String {
    val phonePart = maskedPhone.takeIf { it.isNotBlank() }?.let { "已登录 $it" } ?: "已登录"
    return if (balance != null) {
      "$phonePart · 余额 ${balance.totalBalance.formatYuan()}"
    } else {
      "$phonePart · 服务就绪"
    }
  }

  companion object {
    const val DISPLAY_NAME = "U 净生活 (ujing)"
    private const val MAX_BALANCE_SUBJECT_PROBES = 12
    private const val ZERO_BALANCE_DISCOVERY_COOLDOWN_MS = 10L * 60_000L
    private val HEX_ID_REGEX = Regex("""[0-9a-fA-F]{16,}""")

    internal fun isRawHexDeviceLabel(label: String): Boolean =
      HEX_ID_REGEX.containsMatchIn(label)

    internal fun buildReadableWasherLabel(
      storeName: String,
      deviceNo: String,
      deviceTypeName: String,
      fallbackLabel: String,
    ): String {
      val cleanStore = storeName.trim()
      val cleanNo = deviceNo.trim()
      val cleanType = deviceTypeName.trim().ifBlank { "洗衣机" }
      val machinePart = when {
        cleanNo.isNotBlank() -> "${cleanNo}号$cleanType"
        deviceTypeName.isNotBlank() -> cleanType
        else -> ""
      }
      return when {
        cleanStore.isNotBlank() && machinePart.isNotBlank() -> "$cleanStore · $machinePart"
        machinePart.isNotBlank() -> machinePart
        cleanStore.isNotBlank() -> "$cleanStore 洗衣机"
        fallbackLabel.isNotBlank() && !isRawHexDeviceLabel(fallbackLabel) -> fallbackLabel
        else -> "U 净洗衣机"
      }
    }
  }
}
