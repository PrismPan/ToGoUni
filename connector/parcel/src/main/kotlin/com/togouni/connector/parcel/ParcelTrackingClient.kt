package com.togouni.connector.parcel

import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelTrackingEvent
import com.togouni.core.model.ParcelWaybillStatus
import com.togouni.core.model.protocol.ParcelTrackingOutcomeKind
import com.togouni.core.model.protocol.ParcelTrackingParseOutcome
import com.togouni.core.model.protocol.ParcelTrackingParser
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class ParcelTrackingFetchStatus {
  SUCCESS,
  NEEDS_PHONE_LAST4,
  WEB_VERIFICATION_REQUIRED,
  NO_DATA,
  NETWORK_ERROR,
}

data class ParcelTrackingResult(
  val fetchStatus: ParcelTrackingFetchStatus,
  val resolvedCarrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
  val waybillStatus: ParcelWaybillStatus = ParcelWaybillStatus.UNKNOWN,
  val events: List<ParcelTrackingEvent> = emptyList(),
  val latestSummary: String = "",
  val sourceLabel: String = "",
  val userHint: String = "",
)

/**
 * Zero-key courier tracking client backed by Baidu Express (`baidu.com/s` session ->
 * `alayn.baidu.com/express/appdetail/pc_express`) with process-scoped in-memory cookie jar
 * (preserves `BAIDUID` across redirect hops and consecutive queries without persisting to disk)
 * and one automatic session refresh on expired tokens.
 *
 * NOTE: `m.kuaidi100.com/query` is intentionally NOT used as an HTTP fallback because Kuaidi100
 * returns fake honeypot demo traces (`小周 000-0000-0001`) to direct HTTP requests; Kuaidi100 is
 * only used for `autonumber/auto` carrier detection and interactive in-app WebView fallback.
 *
 * Strictly cancellation-safe via [awaitResponse], rate-limited via [Mutex],
 * and never logs or persists waybill numbers, phone tail digits, or cookies.
 */
class ParcelTrackingClient(
  okHttpClient: OkHttpClient,
  private val baiduSearchBaseUrl: String = "https://www.baidu.com",
  private val baiduExpressBaseUrl: String = "https://alayn.baidu.com",
  private val kuaidi100BaseUrl: String = "https://m.kuaidi100.com",
  private val minRequestIntervalMs: Long = 350L,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) {

  private class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
      val now = System.currentTimeMillis()
      for (cookie in cookies) {
        val key = "${cookie.domain}|${cookie.path}|${cookie.name}"
        if (cookie.expiresAt < now || cookie.value.isEmpty()) {
          store.remove(key)
        } else {
          store[key] = cookie
        }
      }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
      val now = System.currentTimeMillis()
      return store.values.filter { cookie ->
        cookie.expiresAt >= now && cookie.matches(url)
      }
    }

    fun clear() {
      store.clear()
    }
  }

  private val cookieJar = InMemoryCookieJar()
  private val sessionClient: OkHttpClient = okHttpClient.newBuilder()
    .cookieJar(cookieJar)
    .build()

  private val requestMutex = Mutex()
  private var lastRequestEpochMs: Long = 0L

  suspend fun queryTracking(
    waybillNumber: String,
    carrierHint: ParcelCarrier = ParcelCarrier.UNKNOWN,
    phoneLast4: String = "",
  ): ParcelTrackingResult {
    val cleanWaybill = waybillNumber.trim().uppercase(Locale.ROOT)
    if (cleanWaybill.length < 8) {
      return ParcelTrackingResult(
        fetchStatus = ParcelTrackingFetchStatus.NO_DATA,
        resolvedCarrier = carrierHint,
        userHint = "运单号格式无效",
      )
    }
    val cleanPhone = ParcelTrackingParser.normalizePhoneLast4(phoneLast4)

    return requestMutex.withLock {
      val now = clockMs()
      val waitMs = minRequestIntervalMs - (now - lastRequestEpochMs)
      if (waitMs > 0L) {
        delay(waitMs)
      }
      lastRequestEpochMs = clockMs()
      queryLocked(cleanWaybill, carrierHint, cleanPhone)
    }
  }

  private suspend fun queryLocked(
    waybillNumber: String,
    carrierHint: ParcelCarrier,
    cleanPhone: String,
  ): ParcelTrackingResult {
    val firstAttempt = executeBaiduTrackingPass(waybillNumber, carrierHint, cleanPhone)
    if (firstAttempt.fetchStatus == ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED &&
      firstAttempt.shouldRetryWithFreshSession
    ) {
      cookieJar.clear()
      delay(250L)
      return executeBaiduTrackingPass(waybillNumber, firstAttempt.resolvedCarrier, cleanPhone).result
    }
    return firstAttempt.result
  }

  private data class PassOutcome(
    val result: ParcelTrackingResult,
    val shouldRetryWithFreshSession: Boolean = false,
  ) {
    val fetchStatus: ParcelTrackingFetchStatus get() = result.fetchStatus
    val resolvedCarrier: ParcelCarrier get() = result.resolvedCarrier
  }

  private suspend fun executeBaiduTrackingPass(
    waybillNumber: String,
    carrierHint: ParcelCarrier,
    cleanPhone: String,
  ): PassOutcome {
    var effectiveCarrier = carrierHint
    val baiduSession = fetchBaiduSession(waybillNumber)

    if (baiduSession.networkError) {
      return PassOutcome(
        ParcelTrackingResult(
          fetchStatus = ParcelTrackingFetchStatus.NETWORK_ERROR,
          resolvedCarrier = effectiveCarrier,
          userHint = "网络请求失败，请检查网络或使用内置网页查件",
        ),
      )
    }

    if (effectiveCarrier == ParcelCarrier.UNKNOWN && baiduSession.detectedCarrier != ParcelCarrier.UNKNOWN) {
      effectiveCarrier = baiduSession.detectedCarrier
    }
    if (effectiveCarrier == ParcelCarrier.UNKNOWN) {
      effectiveCarrier = detectCarrierOnline(waybillNumber)
    }

    if (baiduSession.tokenV2.isBlank()) {
      return PassOutcome(
        result = ParcelTrackingResult(
          fetchStatus = ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED,
          resolvedCarrier = effectiveCarrier,
          userHint = "公开查询通道暂时需要校验，请点击「内置网页查件」查看实时轨迹",
        ),
        shouldRetryWithFreshSession = false,
      )
    }

    var sawNetworkError = false
    var needsPhoneOutcome: ParcelTrackingParseOutcome? = null
    var webVerifyOutcome: ParcelTrackingParseOutcome? = null
    var lastNoDataOutcome: ParcelTrackingParseOutcome? = null

    val baiduCodes = ParcelTrackingParser.toBaiduCodes(effectiveCarrier).ifEmpty { listOf("") }
    for (comCode in baiduCodes) {
      val res = queryBaiduExpress(
        waybillNumber = waybillNumber,
        comCode = comCode,
        phoneLast4 = cleanPhone,
        session = baiduSession,
        fallbackCarrier = effectiveCarrier,
      )
      if (res == null) {
        sawNetworkError = true
        break
      }
      if (res.resolvedCarrier != ParcelCarrier.UNKNOWN) {
        effectiveCarrier = res.resolvedCarrier
      }
      when (res.kind) {
        ParcelTrackingOutcomeKind.SUCCESS -> {
          return PassOutcome(
            ParcelTrackingResult(
              fetchStatus = ParcelTrackingFetchStatus.SUCCESS,
              resolvedCarrier = effectiveCarrier,
              waybillStatus = res.status,
              events = res.events,
              latestSummary = res.latestSummary,
              sourceLabel = "百度快递",
              userHint = "已更新最新物流轨迹",
            ),
          )
        }
        ParcelTrackingOutcomeKind.NEEDS_PHONE_LAST4 -> {
          needsPhoneOutcome = res
          break
        }
        ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED -> {
          webVerifyOutcome = res
          break
        }
        ParcelTrackingOutcomeKind.NO_DATA,
        ParcelTrackingOutcomeKind.PARSE_ERROR,
        -> {
          lastNoDataOutcome = res
        }
      }
    }

    if (needsPhoneOutcome != null) {
      return PassOutcome(
        ParcelTrackingResult(
          fetchStatus = ParcelTrackingFetchStatus.NEEDS_PHONE_LAST4,
          resolvedCarrier = effectiveCarrier,
          userHint = needsPhoneOutcome.hint.ifBlank { "该承运商需要验证收/寄件人手机号后 4 位" },
        ),
      )
    }

    if (webVerifyOutcome != null) {
      return PassOutcome(
        result = ParcelTrackingResult(
          fetchStatus = ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED,
          resolvedCarrier = effectiveCarrier,
          userHint = webVerifyOutcome.hint.ifBlank { "公开接口触发校验，可一键在内置网页查看轨迹" },
        ),
        shouldRetryWithFreshSession = true,
      )
    }

    if (sawNetworkError && lastNoDataOutcome == null) {
      return PassOutcome(
        ParcelTrackingResult(
          fetchStatus = ParcelTrackingFetchStatus.NETWORK_ERROR,
          resolvedCarrier = effectiveCarrier,
          userHint = "网络请求失败，请检查网络或使用内置网页查件",
        ),
      )
    }

    val defaultHint = lastNoDataOutcome?.hint.orEmpty().ifBlank {
      if (ParcelTrackingParser.commonlyRequiresPhoneLast4(effectiveCarrier) && cleanPhone.isEmpty()) {
        "${effectiveCarrier.displayName}常需验证手机尾号后 4 位或通过内置网页查看"
      } else {
        "暂无物流信息（可能刚发货尚未揽收，稍后将自动重试）"
      }
    }
    return PassOutcome(
      ParcelTrackingResult(
        fetchStatus = ParcelTrackingFetchStatus.NO_DATA,
        resolvedCarrier = effectiveCarrier,
        userHint = defaultHint,
      ),
    )
  }

  private data class BaiduSession(
    val qid: String = "",
    val tokenV2: String = "",
    val detectedCarrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
    val networkError: Boolean = false,
  )

  private suspend fun fetchBaiduSession(waybillNumber: String): BaiduSession {
    val base = baiduSearchBaseUrl.trimEnd('/').toHttpUrlOrNull() ?: return BaiduSession()
    val url = base.newBuilder()
      .addPathSegment("s")
      .addQueryParameter("wd", waybillNumber)
      .build()
    val req = Request.Builder()
      .url(url)
      .header("User-Agent", DESKTOP_BROWSER_UA)
      .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
      .header("Accept-Language", "zh-CN,zh;q=0.9")
      .build()

    return try {
      sessionClient.newCall(req).awaitResponse().use { resp ->
        val rawBdqid = resp.header("Bdqid").orEmpty().trim()
        val qid = rawBdqid.removePrefix("0x").removePrefix("0X")
        val body = resp.body?.string().orEmpty()
        val tokenV2 = ParcelTrackingParser.extractBaiduTokenV2(body)
        val detectedCarrier = ParcelTrackingParser.extractBaiduSearchCarrier(body)
        BaiduSession(
          qid = qid,
          tokenV2 = tokenV2,
          detectedCarrier = detectedCarrier,
        )
      }
    } catch (_: IOException) {
      BaiduSession(networkError = true)
    }
  }

  private suspend fun detectCarrierOnline(waybillNumber: String): ParcelCarrier {
    val kdBase = kuaidi100BaseUrl.trimEnd('/').toHttpUrlOrNull()
    if (kdBase != null) {
      val url = kdBase.newBuilder()
        .addPathSegments("autonumber/auto")
        .addQueryParameter("num", waybillNumber)
        .build()
      val req = Request.Builder()
        .url(url)
        .header("User-Agent", MOBILE_BROWSER_UA)
        .header("Referer", "$kuaidi100BaseUrl/")
        .build()
      val detected = runSuspendCatching {
        sessionClient.newCall(req).awaitResponse().use { resp ->
          if (!resp.isSuccessful) ParcelCarrier.UNKNOWN
          else ParcelTrackingParser.parseKuaidi100AutoCarrier(resp.body?.string().orEmpty())
        }
      }.getOrDefault(ParcelCarrier.UNKNOWN)
      if (detected != ParcelCarrier.UNKNOWN) return detected
    }

    val bdBase = baiduExpressBaseUrl.trimEnd('/').toHttpUrlOrNull()
    if (bdBase != null) {
      val url = bdBase.newBuilder()
        .addPathSegments("express/appdetail/get_com")
        .addQueryParameter("num", waybillNumber)
        .build()
      val req = Request.Builder()
        .url(url)
        .header("User-Agent", DESKTOP_BROWSER_UA)
        .header("Referer", "$baiduSearchBaseUrl/")
        .build()
      val detected = runSuspendCatching {
        sessionClient.newCall(req).awaitResponse().use { resp ->
          if (!resp.isSuccessful) ParcelCarrier.UNKNOWN
          else ParcelTrackingParser.parseBaiduAutoCarrier(resp.body?.string().orEmpty())
        }
      }.getOrDefault(ParcelCarrier.UNKNOWN)
      if (detected != ParcelCarrier.UNKNOWN) return detected
    }

    return ParcelCarrier.UNKNOWN
  }

  private suspend fun queryBaiduExpress(
    waybillNumber: String,
    comCode: String,
    phoneLast4: String,
    session: BaiduSession,
    fallbackCarrier: ParcelCarrier,
  ): ParcelTrackingParseOutcome? {
    val base = baiduExpressBaseUrl.trimEnd('/').toHttpUrlOrNull() ?: return null
    val urlBuilder = base.newBuilder()
      .addPathSegments("express/appdetail/pc_express")
      .addQueryParameter("query_from_srcid", "51150")
      .addQueryParameter("nu", waybillNumber)
      .addQueryParameter("com", comCode)
    if (session.qid.isNotBlank()) {
      urlBuilder.addQueryParameter("qid", session.qid)
    }
    if (session.tokenV2.isNotBlank()) {
      // Preserve percent-encoded Base64 tokens (%2B / %2F / %3D) from Baidu HTML without double-encoding!
      if (PERCENT_ENCODED_REGEX.containsMatchIn(session.tokenV2)) {
        urlBuilder.addEncodedQueryParameter("tokenV2", session.tokenV2)
      } else {
        urlBuilder.addQueryParameter("tokenV2", session.tokenV2)
      }
    }
    if (phoneLast4.isNotBlank()) {
      urlBuilder.addQueryParameter("phone", phoneLast4)
    }

    val req = Request.Builder()
      .url(urlBuilder.build())
      .header("User-Agent", DESKTOP_BROWSER_UA)
      .header("Referer", "$baiduSearchBaseUrl/")
      .header("Accept", "application/json, text/javascript, */*; q=0.01")
      .header("Accept-Language", "zh-CN,zh;q=0.9")
      .build()

    return try {
      sessionClient.newCall(req).awaitResponse().use { resp ->
        if (resp.code == 403 || resp.code == 429) {
          return ParcelTrackingParseOutcome(
            kind = ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED,
            resolvedCarrier = fallbackCarrier,
            hint = "公开接口触发频率限制，可在内置网页直接查看",
          )
        }
        val body = resp.body?.string().orEmpty()
        ParcelTrackingParser.parseBaiduExpressResponse(body, fallbackCarrier)
      }
    } catch (_: IOException) {
      null
    }
  }

  companion object {
    private val PERCENT_ENCODED_REGEX = Regex("%[0-9A-Fa-f]{2}")
    private const val DESKTOP_BROWSER_UA =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val MOBILE_BROWSER_UA =
      "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
  }
}
