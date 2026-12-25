package com.togouni.connector.ujing

import com.togouni.core.data.security.SecureVault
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import java.io.IOException

open class UjingApiException(
  val code: Int,
  message: String,
) : IOException(message)

class UjingSessionExpiredException(
  message: String = "U 净登录态已失效，请重新登录",
) : UjingApiException(401, message)

class UjingRiskControlException(
  code: Int,
  message: String = "触发安全校验，请稍后重试或切换语音验证码",
) : UjingApiException(code, message)

data class UjingLoginResult(
  val token: String,
  val subjectId: Int,
  val maskedPhone: String,
  val college: String,
)

data class UjingUserProfile(
  val subjectId: Int = 0,
  val maskedPhone: String = "",
  val college: String = "",
)

data class UjingRechargeItem(
  val itemId: String,
  val title: String,
  val amountFen: Long,
  val giftAmountFen: Long = 0L,
  val tag: String = "",
)

data class UjingRechargeCreateResult(
  val orderInfo: String,
  val payUrl: String = "",
  val orderNo: String = "",
)

data class UjingRechargeStatusResult(
  val paid: Boolean,
  val status: Int,
)

data class UjingWasherProgramDetail(
  val deviceId: String,
  val deviceNo: String = "",
  val deviceTypeId: Int = 0,
  val deviceTypeName: String = "",
  val storeId: String = "",
  val storeName: String = "",
  val macAddress: String = "",
  val moduleType: UjingModuleType = UjingModuleType.UNKNOWN,
  val washerType: Int = 1,
  val serviceSubjectId: Int = 0,
  val modes: List<UjingWashMode> = emptyList(),
)

data class UjingPayChannel(
  val channel: String,
  val name: String = "",
  val branchType: Int = 0,
  val signed: Boolean = false,
  val needUpgrade: Boolean = false,
)

data class UjingWaterQrParseResult(
  val cd: String = "",
  val moduleId: String = "7",
  val errorMessage: String? = null,
) {
  val isValid: Boolean get() = errorMessage == null && cd.isNotBlank()
}

data class UjingPaymentArgs(
  val orderInfo: String,
  val payUrl: String = "",
  val skipPay: Boolean = false,
  val jumpToQuery: Boolean = false,
  val channel: String = "alipay",
)

data class UjingPayStatusResult(
  val paid: Boolean,
  val status: String,
  val message: String = "",
)

data class UjingNordicReportResult(
  val accepted: Boolean,
  val commandHex: String? = null,
  val rawEmpty: Boolean = false,
  val message: String = "",
)

data class UjingCypressBleResult(
  val commandHex: String? = null,
  val ackHex: String? = null,
  val finished: Boolean = false,
  val rawData: JsonElement? = null,
)

data class UjingWaterSubjectResult(
  val subjectId: Int,
  val balanceFen: Long,
  val deviceId: String = "",
  val deviceName: String = "",
)

data class UjingShowerActivationResult(
  val activeCode8: String,
  val ttlSeconds: Int,
  val storeId: String,
)

data class UjingDryerReportFrame(
  val packagePayload: String,
  val packagePayloadLen: Int = packagePayload.length / 2,
  val packageSerialNum: Int = 0,
)

data class UjingDryerFrameResponse(
  val frames: List<String> = emptyList(),
  val ackFrames: List<String> = emptyList(),
  val finished: Boolean = false,
  val rawData: JsonElement? = null,
)

/**
 * Clean-room HTTP client facade for U净 (`https://phoenix.ujing.online/api/v1/`).
 * Delegates across domain sub-clients ([UjingAuthClient], [UjingStoreRadarClient],
 * [UjingOrderPayClient], [UjingBleProtocolClient]) while keeping public API and tests intact.
 */
class UjingClient(
  httpClient: OkHttpClient,
  vault: SecureVault,
  baseUrl: String = DEFAULT_BASE_URL,
  clockMs: () -> Long = System::currentTimeMillis,
) {
  private val transport = UjingTransport(
    httpClient = httpClient,
    vault = vault,
    normalizedBase = baseUrl.trimEnd('/') + "/",
    json = Json { ignoreUnknownKeys = true; isLenient = true },
    clockMs = clockMs,
  )
  private val storeRadar = UjingStoreRadarClient(transport)
  private val auth = UjingAuthClient(
    transport = transport,
    fetchNearStoresQuick = { storeRadar.fetchNearStores(page = 1, size = 20, scopeOverride = "5000").getOrDefault(emptyList()) },
  )
  private val orderPay = UjingOrderPayClient(transport)
  private val bleProtocol = UjingBleProtocolClient(transport)

  suspend fun getSavedToken(): String? = auth.getSavedToken()
  suspend fun getSavedSubjectId(): Int? = auth.getSavedSubjectId()
  suspend fun getSavedMaskedPhone(): String? = auth.getSavedMaskedPhone()
  suspend fun clearSession() = auth.clearSession()

  // Auth & Balance (ZA / BA)
  suspend fun sendCaptcha(mobile: String, voice: Boolean = false): Result<Unit> = auth.sendCaptcha(mobile, voice)
  suspend fun login(mobile: String, captcha: String): Result<UjingLoginResult> = auth.login(mobile, captcha)
  suspend fun fetchUserProfile(): Result<UjingUserProfile> = auth.fetchUserProfile()
  suspend fun discoverCandidateSubjectIds(): List<Int> = auth.discoverCandidateSubjectIds()
  suspend fun checkSession(): Result<Boolean> = auth.fetchUserProfile().map { true }
  suspend fun fetchBalance(subjectId: Int): Result<UjingBalance> = auth.fetchBalance(subjectId)
  suspend fun fetchRechargeItems(): Result<List<UjingRechargeItem>> = auth.fetchRechargeItems()
  suspend fun createRechargeOrder(
    totalFeeFen: Long,
    subjectId: Int,
    channel: String = "alipay",
    branchType: Int = 0,
  ): Result<UjingRechargeCreateResult> = auth.createRechargeOrder(totalFeeFen, subjectId, channel, branchType)
  suspend fun checkRechargeLastStatus(): Result<UjingRechargeStatusResult> = auth.checkRechargeLastStatus()

  // Store Radar, Washer Scan & Shower (BA / DA)
  suspend fun fetchNearStores(
    lat: Double = DEFAULT_LAT,
    lont: Double = DEFAULT_LONT,
    keyword: String = "",
    page: Int = 1,
    size: Int = 20,
    scopeOverride: String? = null,
  ): Result<List<UjingStoreSummary>> = storeRadar.fetchNearStores(lat, lont, keyword, page, size, scopeOverride)

  suspend fun fetchNearStoresAllPages(
    lat: Double = DEFAULT_LAT,
    lont: Double = DEFAULT_LONT,
    keyword: String = "",
    maxPages: Int = 4,
    pageSize: Int = 50,
    scopeOverride: String? = null,
  ): Result<List<UjingStoreSummary>> = storeRadar.fetchNearStoresAllPages(lat, lont, keyword, maxPages, pageSize, scopeOverride)

  suspend fun fetchCampusRadarStores(
    lat: Double = DEFAULT_LAT,
    lont: Double = DEFAULT_LONT,
  ): Result<List<UjingStoreSummary>> = storeRadar.fetchCampusRadarStores(lat, lont)

  suspend fun searchCampusStores(
    keyword: String,
    lat: Double = DEFAULT_LAT,
    lont: Double = DEFAULT_LONT,
    maxPages: Int = 3,
    pageSize: Int = 50,
  ): Result<List<UjingStoreSummary>> = storeRadar.searchCampusStores(keyword, lat, lont, maxPages, pageSize)

  suspend fun resolveQrRedirectUrl(
    qrCode: String,
    allowedRedirectHosts: Set<String> = ALLOWED_QR_REDIRECT_DOMAINS,
  ): String = storeRadar.resolveQrRedirectUrl(qrCode, allowedRedirectHosts)

  suspend fun fetchStoreDevices(storeId: String): Result<List<UjingStoreDeviceSlot>> = storeRadar.fetchStoreDevices(storeId)
  suspend fun scanWasher(qrCode: String): Result<UjingDevice> = storeRadar.scanWasher(qrCode)
  suspend fun fetchWasherProgramDetail(deviceId: String): Result<UjingWasherProgramDetail> = storeRadar.fetchWasherProgramDetail(deviceId)
  suspend fun fetchWashModes(deviceId: String): Result<List<UjingWashMode>> = storeRadar.fetchWasherProgramDetail(deviceId).map { it.modes }

  suspend fun fetchShowerStores(subjectId: Int): Result<Pair<String, List<UjingShowerStore>>> = storeRadar.fetchShowerStores(subjectId)
  suspend fun fetchShowerRealtime(storeId: String): Result<UjingShowerStore> = storeRadar.fetchShowerRealtime(storeId)
  suspend fun fetchShowerUserStatus(subjectId: Int): Result<UjingShowerUserStatus> = storeRadar.fetchShowerUserStatus(subjectId)
  suspend fun getShowerCode(subjectId: Int): Result<String> = storeRadar.getShowerCode(subjectId)
  suspend fun createOrUpdateShowerCode(subjectId: Int, code6: String, isUpdate: Boolean): Result<Unit> =
    storeRadar.createOrUpdateShowerCode(subjectId, code6, isUpdate)
  suspend fun activateShowerCode(subjectId: Int, storeId: String, code8: String, hours: Int): Result<UjingShowerActivationResult> =
    storeRadar.activateShowerCode(subjectId, storeId, code8, hours)
  suspend fun cancelShowerCode(subjectId: Int, storeId: String, code8: String): Result<Unit> =
    storeRadar.cancelShowerCode(subjectId, storeId, code8)

  // Order, Payment & 4-Category Bills (BA / CA / DA / FA)
  suspend fun createWasherOrder(
    deviceId: String,
    workModelId: String,
    deviceTypeId: Int,
    storeId: String,
    washerType: Int = 1,
  ): Result<String> = orderPay.createWasherOrder(deviceId, workModelId, deviceTypeId, storeId, washerType)

  suspend fun controlWasherOrder(orderId: String, action: String = "start"): Result<Unit> =
    orderPay.controlWasherOrder(orderId, action)

  suspend fun fetchPayMethods(
    orderId: String,
    serviceSubjectId: Int = 0,
    deviceId: String = "",
    appCode: String = APP_CODE_WASHER,
  ): Result<List<UjingPayChannel>> = orderPay.fetchPayMethods(orderId, serviceSubjectId, deviceId, appCode)

  suspend fun fetchPaymentArguments(
    orderId: String,
    appCode: String = APP_CODE_WASHER,
    channel: String = "alipay",
    branchType: Int = 0,
    chooseSign: Int = 0,
  ): Result<UjingPaymentArgs> = orderPay.fetchPaymentArguments(orderId, appCode, channel, branchType, chooseSign)

  suspend fun checkPayStatus(
    orderId: String,
    channel: String = "alipay",
    appCode: String = APP_CODE_WASHER,
  ): Result<UjingPayStatusResult> = orderPay.checkPayStatus(orderId, channel, appCode)

  suspend fun checkLastPayStatus(orderId: String, appCode: String = APP_CODE_WASHER): Result<UjingPayStatusResult> =
    orderPay.checkLastPayStatus(orderId, appCode)

  suspend fun cancelWasherOrder(orderId: String): Result<Unit> = orderPay.cancelWasherOrder(orderId)
  suspend fun waterChangeSubject(cd: String, moduleId: String): Result<UjingWaterSubjectResult> = orderPay.waterChangeSubject(cd, moduleId)
  suspend fun createWaterOrder(deviceId: String, moduleId: String, subjectId: Int, productNum: Int = 1): Result<String> =
    orderPay.createWaterOrder(deviceId, moduleId, subjectId, productNum)
  suspend fun fetchWaterOrders(page: Int = 1, limit: Int = 20): Result<List<UjingWaterOrder>> = orderPay.fetchWaterOrders(page, limit)
  suspend fun fetchWaterOrderEntries(page: Int = 1, limit: Int = 20): Result<List<Pair<UjingWaterOrder, UjingOrderRecord>>> =
    orderPay.fetchWaterOrderEntries(page, limit)
  suspend fun fetchWasherOrders(): Result<List<UjingOrderRecord>> = orderPay.fetchWasherOrders()
  suspend fun fetchShowerOrders(limit: Int = 20): Result<List<UjingOrderRecord>> = orderPay.fetchShowerOrders(limit)
  suspend fun fetchDryerOrders(): Result<List<UjingOrderRecord>> = orderPay.fetchDryerOrders()
  suspend fun getWaterFixCode(subjectId: Int): Result<UjingWaterFixCode> = orderPay.getWaterFixCode(subjectId)
  suspend fun setWaterFixCode(subjectId: Int, keyword: String): Result<Unit> = orderPay.setWaterFixCode(subjectId, keyword)
  suspend fun setWaterFixCodeEnabled(subjectId: Int, enabled: Boolean): Result<Unit> = orderPay.setWaterFixCodeEnabled(subjectId, enabled)

  // BLE & Dryer ControlBox (BA / FA)
  suspend fun reportNordicBle(
    deviceId: String,
    orderId: String,
    type: Int,
    payloadMap: Map<String, Any?>,
  ): Result<UjingNordicReportResult> = bleProtocol.reportNordicBle(deviceId, orderId, type, payloadMap)

  suspend fun reportCypressBle(macAddress: String, reportData: String): Result<UjingCypressBleResult> =
    bleProtocol.reportCypressBle(macAddress, reportData)

  suspend fun acquireCypressCommand(macAddress: String, command: String): Result<UjingCypressBleResult> =
    bleProtocol.acquireCypressCommand(macAddress, command)

  suspend fun fetchDryerHubInfo(hubDeviceId: String): Result<Pair<String, List<UjingDryerSubDevice>>> =
    bleProtocol.fetchDryerHubInfo(hubDeviceId)

  suspend fun scanDryer(qrCode: String): Result<UjingDryerScanInfo> = bleProtocol.scanDryer(qrCode)
  suspend fun fetchDryerModels(subDeviceId: String): Result<List<UjingDryerModel>> = bleProtocol.fetchDryerModels(subDeviceId)
  suspend fun diagnoseDryerCabinet(qrCode: String): Result<String> = bleProtocol.diagnoseDryerCabinet(qrCode)
  suspend fun createDryerOrder(hubDeviceId: String, subDeviceId: String, priceTagId: Int, hubDeviceModelId: Int = 1): Result<String> =
    bleProtocol.createDryerOrder(hubDeviceId, subDeviceId, priceTagId, hubDeviceModelId)
  suspend fun dryerDataReport(macAddress: String, frames: List<UjingDryerReportFrame>): Result<UjingDryerFrameResponse> =
    bleProtocol.dryerDataReport(macAddress, frames)
  suspend fun dryerCommandFrames(type: String, macAddress: String, deviceIndex: Int): Result<UjingDryerFrameResponse> =
    bleProtocol.dryerCommandFrames(type, macAddress, deviceIndex)
  suspend fun dryerStartWash(macAddress: String, deviceIndex: Int, orderId: String): Result<UjingDryerFrameResponse> =
    bleProtocol.dryerStartWash(macAddress, deviceIndex, orderId)

  companion object {
    const val DEFAULT_BASE_URL = "https://phoenix.ujing.online/api/v1/"
    const val DEFAULT_SUBJECT_ID = 38057
    const val SECONDARY_CAMPUS_SUBJECT_ID = 45269
    const val DEFAULT_LAT = 39.060886
    const val DEFAULT_LONT = 117.107388
    const val EAST_CAMPUS_LAT = 39.0628
    const val EAST_CAMPUS_LONT = 117.1165

    const val APP_CODE_AUTH = "ZA"
    const val APP_CODE_WASHER = "BA"
    const val APP_CODE_WATER = "CA"
    const val APP_CODE_SHOWER = "DA"
    const val APP_CODE_DRYER = "FA"

    internal val ALLOWED_QR_REDIRECT_DOMAINS = setOf(
      "ujing.com.cn",
      "ujing.online",
      "littleswan.com",
      "littleswan.com.cn",
    )

    fun isTiangongCampusStore(store: UjingStoreSummary): Boolean = UjingJsonParser.isTiangongCampusStore(store)

    internal fun isAllowedQrRedirectUrl(
      url: okhttp3.HttpUrl,
      allowedDomains: Set<String> = ALLOWED_QR_REDIRECT_DOMAINS,
    ): Boolean {
      if (url.scheme != "http" && url.scheme != "https") return false
      val host = url.host.lowercase()
      return allowedDomains.any { domain ->
        val d = domain.lowercase()
        host == d || host.endsWith(".$d")
      }
    }

    fun maskPhone(mobile: String): String = UjingJsonParser.maskPhone(mobile)
    fun classifyQrCode(qrCode: String): UjingServiceCategory = UjingJsonParser.classifyQrCode(qrCode)
    fun parseWaterQr(qrCode: String): UjingWaterQrParseResult = UjingJsonParser.parseWaterQr(qrCode)
    fun parseWaterQrParams(qrCode: String): Pair<String, String>? {
      val res = parseWaterQr(qrCode)
      return if (res.isValid) res.cd to res.moduleId else null
    }
  }
}
