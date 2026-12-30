package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingSignInDetail
import com.togouni.core.model.ChaoxingSignInType
import com.togouni.core.model.ChaoxingSignInUserState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Raised when Chaoxing server rejects direct native sign-in submission due to location/photo/face/
 * captcha verification rules and the user should finish sign-in in the authenticated official page.
 */
class ChaoxingSignInWebFallbackException(
  message: String,
  val errorCode: String = "",
) : IllegalStateException(message)

/**
 * Compliant, strictly user-triggered classroom sign-in engine grounded in R2/R3 verified
 * `mobilelearn.chaoxing.com/v2/apis/active/student/activelist` JSON schema (Tiangong fid=2276).
 * Never polls in the background for auto-sign-in and never fabricates GPS coordinates.
 */
class ChaoxingSignInEngine(
  private val httpClient: OkHttpClient,
  private val cookieStore: PersistentCookieStore,
  private val vault: SecureVault,
  mobileLearnBase: String = ChaoxingDiagnosticClient.DEFAULT_MOBILE_LEARN_BASE,
  private val schoolFid: String = TIANGONG_FID,
) {
  private val mobileLearnRoot = mobileLearnBase.trimEnd('/')
  private val confirmedSignedActiveIds = ConcurrentHashMap.newKeySet<String>()
  private val resolvedEndedSignStates = ConcurrentHashMap<String, ChaoxingSignInUserState>()
  @Volatile private var cachedInstallId: String? = null
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  /** Clears session-scoped confirmed sign-in markers on logout, re-login, or session expiry. */
  fun clearConfirmedSignIns() {
    confirmedSignedActiveIds.clear()
    resolvedEndedSignStates.clear()
  }

  /**
   * Fetches sign-in activities (`activeType == 2`) across courses with valid `courseId` & `clazzId`.
   * Bounded to concurrency=3 so we never trigger Chaoxing rate limits.
   */
  suspend fun fetchSignInActivities(courses: List<ChaoxingCourse>): Result<List<ChaoxingSignInActivity>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val eligible = courses
          .filter { it.courseId.isNotBlank() && it.clazzId.isNotBlank() }
          .distinctBy { "${it.courseId}_${it.clazzId}" }
          .take(MAX_COURSES_TO_SCAN)
        if (eligible.isEmpty()) return@runSuspendCatching emptyList()

        val sem = Semaphore(MAX_CONCURRENT_REQUESTS)
        val merged = coroutineScope {
          eligible.map { course ->
            async {
              sem.withPermit {
                runSuspendCatching { fetchCourseSignIns(course) }.getOrDefault(emptyList())
              }
            }
          }.awaitAll().flatten()
        }

        val nowMs = System.currentTimeMillis()
        merged
          .distinctBy { it.activeId }
          .sortedWith(
            compareByDescending<ChaoxingSignInActivity> { it.isOngoing }
              .thenByDescending { it.effectiveEpochMs(nowMs) ?: 0L }
              .thenByDescending { it.activeId.toLongOrNull() ?: 0L },
          )
      }
    }

  private suspend fun fetchCourseSignIns(course: ChaoxingCourse): List<ChaoxingSignInActivity> {
    val url = "$mobileLearnRoot/v2/apis/active/student/activelist" +
      "?fid=$schoolFid&courseId=${course.courseId}&classId=${course.clazzId}&showNotStartedActive=0"
    val req = Request.Builder()
      .url(url)
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$mobileLearnRoot/")
      .header("Accept", "application/json, text/plain, */*")
      .get()
      .build()
    httpClient.newCall(req).awaitResponse().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (resp.code == 401 || resp.code == 403 || body.contains("fanyalogin", ignoreCase = true)) {
        throw ChaoxingSessionExpiredException()
      }
      if (!resp.isSuccessful) return emptyList()
      return parseActiveListSignIns(body, course)
    }
  }

  /**
   * Read-only sign-in configuration probe (`getPPTActiveInfo`) invoked only when the user opens a
   * sign-in detail sheet. Never triggers `preSign` or any write side effect.
   */
  suspend fun fetchSignInDetail(activity: ChaoxingSignInActivity): Result<ChaoxingSignInDetail> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val cleanId = activity.activeId.trim()
        require(cleanId.isNotBlank()) { "签到活动 ID 为空" }
        val url = "$mobileLearnRoot/v2/apis/active/getPPTActiveInfo".toHttpUrl().newBuilder()
          .addQueryParameter("activeId", cleanId)
          .build()
        val req = Request.Builder()
          .url(url)
          .header("User-Agent", DEFAULT_USER_AGENT)
          .header("Referer", "$mobileLearnRoot/")
          .header("Accept", "application/json, text/plain, */*")
          .get()
          .build()
        val detail = httpClient.newCall(req).awaitResponse().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (resp.code == 401 || resp.code == 403 || body.contains("fanyalogin", ignoreCase = true)) {
            throw ChaoxingSessionExpiredException()
          }
          if (!resp.isSuccessful) {
            throw IllegalStateException("获取签到详情失败（HTTP ${resp.code}）")
          }
          parseSignInDetailJson(body, activity)
        }
        // Strictly for ALREADY-ENDED sign-ins (never ongoing!), read the official receipt page on demand
        // to determine real personal attendance status (signed vs missed) without any sign-in side effect.
        if (!activity.isOngoing && detail.serverSignState == ChaoxingSignInUserState.UNKNOWN) {
          val receiptState = runSuspendCatching { fetchEndedSignInReceiptState(activity) }.getOrNull()
          if (receiptState != null && receiptState != ChaoxingSignInUserState.UNKNOWN) {
            resolvedEndedSignStates[cleanId] = receiptState
            if (receiptState == ChaoxingSignInUserState.SIGNED) {
              confirmedSignedActiveIds.add(cleanId)
            }
            return@runSuspendCatching detail.copy(serverSignState = receiptState)
          }
        }
        detail
      }
    }

  private suspend fun fetchEndedSignInReceiptState(activity: ChaoxingSignInActivity): ChaoxingSignInUserState {
    if (activity.isOngoing) return ChaoxingSignInUserState.UNKNOWN
    val receiptUrl = buildOfficialSignInUrl(activity)
    if (receiptUrl.isBlank()) return ChaoxingSignInUserState.UNKNOWN
    val req = Request.Builder()
      .url(receiptUrl)
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$mobileLearnRoot/")
      .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
      .get()
      .build()
    return httpClient.newCall(req).awaitResponse().use { resp ->
      val html = resp.body?.string().orEmpty()
      if (resp.code == 401 || resp.code == 403 || html.contains("fanyalogin", ignoreCase = true)) {
        throw ChaoxingSessionExpiredException()
      }
      if (!resp.isSuccessful || html.isBlank()) return@use ChaoxingSignInUserState.UNKNOWN
      parseEndedSignInReceiptHtml(html)
    }
  }

  internal fun parseEndedSignInReceiptHtml(html: String): ChaoxingSignInUserState {
    val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return ChaoxingSignInUserState.UNKNOWN
    doc.select("script, style, noscript").remove()
    val visible = "${doc.title()} ${doc.body().text()}".trim()
    if (visible.isBlank()) return ChaoxingSignInUserState.UNKNOWN
    return when {
      visible.contains("签到成功") ||
        visible.contains("您已签到过了") ||
        visible.contains("已签到") -> ChaoxingSignInUserState.SIGNED
      visible.contains("未签到") ||
        visible.contains("缺勤") ||
        visible.contains("您未参加") ||
        visible.contains("未参与") ||
        visible.contains("签到已结束") ||
        visible.contains("活动已结束") ||
        visible.contains("本次签到已结束") ||
        UNSIGNED_SHORT_REGEX.containsMatchIn(visible) -> ChaoxingSignInUserState.UNSIGNED
      visible.contains("已签") ||
        visible.contains("迟到") ||
        visible.contains("请假") -> ChaoxingSignInUserState.SIGNED
      else -> ChaoxingSignInUserState.UNKNOWN
    }
  }

  /** Builds an authenticated official Chaoxing sign-in page URL for explicit user-triggered WebView fallback. */
  fun buildOfficialSignInUrl(activity: ChaoxingSignInActivity): String {
    val existing = resolveSafeSignInUrl(activity.detailUrl)
    if (existing.isNotBlank()) return existing
    val base = "$mobileLearnRoot/newsign/preSign".toHttpUrlOrNull() ?: return ""
    val builder = base.newBuilder()
      .addQueryParameter("activePrimaryId", activity.activeId.trim())
      .addQueryParameter("general", "1")
      .addQueryParameter("sys", "1")
      .addQueryParameter("ls", "1")
      .addQueryParameter("appType", "15")
      .addQueryParameter("ut", "s")
      .addQueryParameter("isTeacherViewOpen", "0")
    if (activity.courseId.isNotBlank()) builder.addQueryParameter("courseId", activity.courseId.trim())
    if (activity.clazzId.isNotBlank()) builder.addQueryParameter("classId", activity.clazzId.trim())
    currentUid().takeIf(String::isNotBlank)?.let { builder.addQueryParameter("uid", it) }
    return ChaoxingWorkRichContentParser.upgradeChaoxingHttps(builder.build().toString())
  }

  /** Single manual user-triggered normal sign-in (otherId=0). */
  suspend fun submitNormalSignIn(
    activeId: String,
    courseId: String = "",
    clazzId: String = "",
  ): Result<String> {
    val detail = fetchSignInDetailBestEffort(activeId, courseId, clazzId)
      .getOrElse { return Result.failure(it) }
    if (detail != null && (detail.requiresPhoto || detail.requiresFace)) {
      val reason = if (detail.requiresFace) {
        "该签到需要人脸核验，请在官方签到页完成"
      } else {
        "该签到需要现场拍照核验，请在官方签到页完成"
      }
      return Result.failure(
        ChaoxingSignInWebFallbackException(
          message = reason,
          errorCode = if (detail.requiresFace) "FACE_REQUIRED" else "PHOTO_REQUIRED",
        ),
      )
    }
    return submitSignInRequest(
      activeId = activeId,
      courseId = courseId,
      clazzId = clazzId,
      extraParams = mapOf(
        "latitude" to "-1",
        "longitude" to "-1",
        "ifTiJiao" to "1",
      ),
    )
  }

  /** Single manual user-triggered gesture or sign-code sign-in (otherId=3 / 5). */
  suspend fun submitCodeSignIn(
    activeId: String,
    signCode: String,
    courseId: String = "",
    clazzId: String = "",
  ): Result<String> {
    val cleanCode = signCode.trim()
    if (cleanCode.isBlank()) return Result.failure(IllegalArgumentException("请输入老师现场公布的签到码或手势数字"))
    return submitSignInRequest(
      activeId = activeId,
      courseId = courseId,
      clazzId = clazzId,
      extraParams = mapOf(
        "signCode" to cleanCode,
        "latitude" to "-1",
        "longitude" to "-1",
        "ifTiJiao" to "1",
      ),
    )
  }

  /**
   * Single manual user-triggered location sign-in (otherId=4).
   * Coordinates MUST come from real Android location services with explicit user consent, and are
   * converted from WGS-84 to Baidu BD-09 (expected by Chaoxing geofence validation) with the
   * structured `location` JSON payload required by updated mobilelearn location auth checks.
   */
  suspend fun submitLocationSignIn(
    activeId: String,
    latitude: Double,
    longitude: Double,
    address: String,
    courseId: String = "",
    clazzId: String = "",
  ): Result<String> {
    if (!latitude.isFinite() || !longitude.isFinite() || (latitude == 0.0 && longitude == 0.0)) {
      return Result.failure(IllegalArgumentException("未获取到有效定位坐标，请开启定位权限后重试"))
    }
    val detail = fetchSignInDetailBestEffort(activeId, courseId, clazzId)
      .getOrElse { return Result.failure(it) }
    if (detail != null && (detail.requiresPhoto || detail.requiresFace)) {
      val reason = if (detail.requiresFace) {
        "该位置签到需要人脸核验，请在官方签到页完成"
      } else {
        "该位置签到需要拍照核验，请在官方签到页完成"
      }
      return Result.failure(
        ChaoxingSignInWebFallbackException(
          message = reason,
          errorCode = if (detail.requiresFace) "FACE_REQUIRED" else "PHOTO_REQUIRED",
        ),
      )
    }

    val (bdLat, bdLng) = wgs84ToBd09(latitude, longitude)
    val (gcjLat, gcjLng) = wgs84ToGcj02(latitude, longitude)
    val bdLatStr = String.format(Locale.US, "%.6f", bdLat)
    val bdLngStr = String.format(Locale.US, "%.6f", bdLng)
    val effectiveAddress = address.trim()
      .ifBlank { detail?.locationText?.trim().orEmpty() }
      .ifBlank { "天津工业大学" }
    val locationJson = buildLocationResultJson(
      latitude = bdLatStr.toDouble(),
      longitude = bdLngStr.toDouble(),
      address = effectiveAddress,
    )
    val measuredDistanceMeters = computeTargetDistanceMeters(
      detail = detail,
      bdLat = bdLat,
      bdLng = bdLng,
      gcjLat = gcjLat,
      gcjLng = gcjLng,
    )
    val rangeMeters = detail?.locationRangeMeters

    val submitResult = submitSignInRequest(
      activeId = activeId,
      courseId = courseId,
      clazzId = clazzId,
      extraParams = linkedMapOf(
        "latitude" to bdLatStr,
        "longitude" to bdLngStr,
        "address" to effectiveAddress,
        "ifTiJiao" to "1",
        "vpProbability" to "-1",
        "vpStrategy" to "",
        "locationResult" to locationJson,
      ),
    )
    if (submitResult.isFailure && measuredDistanceMeters != null && rangeMeters != null && measuredDistanceMeters > rangeMeters) {
      val err = submitResult.exceptionOrNull()
      val distHint = "（当前距指定点约 ${measuredDistanceMeters}m，老师限定 ${rangeMeters}m 内）"
      if (err is ChaoxingSignInWebFallbackException && !err.message.orEmpty().contains("距指定点")) {
        return Result.failure(
          ChaoxingSignInWebFallbackException(
            message = "${err.message}$distHint",
            errorCode = err.errorCode,
          ),
        )
      }
    }
    return submitResult
  }

  /**
   * Single manual user-triggered QR-code classroom sign-in (otherId=2).
   * Parses `aid`/`id` and `enc`/`c` directly from a scanned Chaoxing classroom QR code.
   */
  suspend fun submitScannedQrSignIn(
    rawQr: String,
    fallbackActiveId: String = "",
    courseId: String = "",
    clazzId: String = "",
  ): Result<String> {
    val parsed = parseQrSignInPayload(rawQr, fallbackActiveId)
      ?: return Result.failure(IllegalArgumentException("未识别到有效的学习通课堂签到二维码，请对准大屏重新扫描"))
    return submitQrSignIn(
      activeId = parsed.first,
      enc = parsed.second,
      courseId = courseId,
      clazzId = clazzId,
    )
  }

  suspend fun submitQrSignIn(
    activeId: String,
    enc: String,
    courseId: String = "",
    clazzId: String = "",
  ): Result<String> {
    val cleanId = activeId.trim()
    val cleanEnc = enc.trim()
    if (cleanId.isBlank() || cleanEnc.isBlank()) {
      return Result.failure(IllegalArgumentException("签到二维码缺少活动 ID 或校验码 enc"))
    }
    return submitSignInRequest(
      activeId = cleanId,
      courseId = courseId,
      clazzId = clazzId,
      extraParams = mapOf(
        "enc" to cleanEnc,
        "latitude" to "-1",
        "longitude" to "-1",
        "ifTiJiao" to "1",
      ),
    )
  }

  internal fun parseQrSignInPayload(rawQr: String, fallbackActiveId: String = ""): Pair<String, String>? {
    val text = rawQr.trim()
    if (text.isBlank()) return null
    val enc = QR_ENC_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (enc.isBlank()) return null
    val activeId = QR_AID_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()
      ?.takeIf(String::isNotBlank)
      ?: fallbackActiveId.trim()
    if (activeId.isBlank()) return null
    return activeId to enc
  }

  private suspend fun fetchSignInDetailBestEffort(
    activeId: String,
    courseId: String,
    clazzId: String,
  ): Result<ChaoxingSignInDetail?> {
    val cleanId = activeId.trim()
    if (cleanId.isBlank()) return Result.success(null)
    val stub = ChaoxingSignInActivity(
      activeId = cleanId,
      courseId = courseId,
      clazzId = clazzId,
      courseName = "",
      title = "",
      otherId = -1,
      statusCode = 1,
    )
    val res = fetchSignInDetail(stub)
    val err = res.exceptionOrNull()
    if (err is ChaoxingSessionExpiredException) {
      return Result.failure(err)
    }
    return Result.success(res.getOrNull())
  }

  private suspend fun submitSignInRequest(
    activeId: String,
    courseId: String,
    clazzId: String,
    extraParams: Map<String, String>,
  ): Result<String> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionLoaded()
      val cleanId = activeId.trim()
      require(cleanId.isNotBlank()) { "签到活动 ID 为空" }
      val uid = currentUid()
      val installId = getOrCreateInstallId()
      val appUa = buildMobileAppUserAgent(installId)
      val deviceCode = encryptDeviceCode(installId)

      // Step 1: Pre-sign handshake required by Chaoxing mobilelearn
      val preUrlBuilder = "$mobileLearnRoot/newsign/preSign".toHttpUrl().newBuilder()
        .addQueryParameter("activePrimaryId", cleanId)
        .addQueryParameter("general", "1")
        .addQueryParameter("sys", "1")
        .addQueryParameter("ls", "1")
        .addQueryParameter("appType", "15")
        .addQueryParameter("ut", "s")
        .addQueryParameter("isTeacherViewOpen", "0")
      if (courseId.isNotBlank()) preUrlBuilder.addQueryParameter("courseId", courseId.trim())
      if (clazzId.isNotBlank()) preUrlBuilder.addQueryParameter("classId", clazzId.trim())
      if (uid.isNotBlank()) preUrlBuilder.addQueryParameter("uid", uid)
      val preUrl = preUrlBuilder.build()

      val preReq = Request.Builder()
        .url(preUrl)
        .header("User-Agent", appUa)
        .header("Referer", "$mobileLearnRoot/")
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .get()
        .build()
      val preSignInspection = httpClient.newCall(preReq).awaitResponse().use { preResp ->
        val preBody = preResp.body?.string().orEmpty()
        if (preResp.code == 401 || preResp.code == 403 || preBody.contains("fanyalogin", ignoreCase = true)) {
          throw ChaoxingSessionExpiredException()
        }
        inspectPreSignHtml(preBody)
      }
      if (preSignInspection.alreadySigned) {
        confirmedSignedActiveIds.add(cleanId)
        return@runSuspendCatching "你已完成过本次签到"
      }
      if (preSignInspection.alreadyEnded) {
        throw IllegalStateException("本次签到已结束")
      }

      // Step 1b: Execute Chaoxing sign-in environment handshake (analysis -> analysis2) before stuSignajax
      performPreSignAnalysisHandshake(
        activeId = cleanId,
        preSignUrl = preUrl.toString(),
        explicitAnalysisUrl = preSignInspection.analysisUrl,
        userAgent = appUa,
      )

      // Step 2: Manual POST form stuSignajax submission aligned with live Chaoxing mobile client
      val formParams = LinkedHashMap<String, String>()
      formParams["activeId"] = cleanId
      if (courseId.isNotBlank()) formParams["courseId"] = courseId.trim()
      if (uid.isNotBlank()) formParams["uid"] = uid
      formParams["fid"] = schoolFid
      formParams["clientip"] = ""
      formParams["appType"] = "15"
      formParams["isTeacherViewOpen"] = "0"
      formParams["validate"] = ""
      if (deviceCode.isNotBlank()) formParams["deviceCode"] = deviceCode
      formParams["vpProbability"] = "-1"
      formParams["vpStrategy"] = ""
      preSignInspection.hiddenParams.forEach { (k, v) ->
        if (k !in extraParams && v.isNotBlank()) {
          formParams[k] = v
        }
      }
      extraParams.forEach { (k, v) -> formParams[k] = v }

      val formBuilder = FormBody.Builder()
      formParams.forEach { (k, v) -> formBuilder.add(k, v) }
      val signUrl = "$mobileLearnRoot/pptSign/stuSignajax".toHttpUrl()
      val signOrigin = buildOriginHeader(signUrl)

      val signReq = Request.Builder()
        .url(signUrl)
        .header("User-Agent", appUa)
        .header("Origin", signOrigin)
        .header("Referer", preUrl.toString())
        .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Accept", "text/plain, application/json, */*")
        .post(formBuilder.build())
        .build()
      httpClient.newCall(signReq).awaitResponse().use { resp ->
        val raw = resp.body?.string().orEmpty().trim()
        if (resp.code == 401 || resp.code == 403 || raw.contains("fanyalogin", ignoreCase = true)) {
          throw ChaoxingSessionExpiredException()
        }
        val reply = interpretSignInReply(raw)
        confirmedSignedActiveIds.add(cleanId)
        reply
      }
    }
  }

  private suspend fun performPreSignAnalysisHandshake(
    activeId: String,
    preSignUrl: String,
    explicitAnalysisUrl: String,
    userAgent: String,
  ) {
    val analysisUrl = resolveAnalysisUrl(explicitAnalysisUrl, activeId)

    val analysisBody = runSuspendCatching {
      val req = Request.Builder()
        .url(analysisUrl)
        .header("User-Agent", userAgent)
        .header("Referer", preSignUrl)
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Accept", "*/*")
        .get()
        .build()
      httpClient.newCall(req).awaitResponse().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (resp.code == 401 || resp.code == 403 || body.contains("fanyalogin", ignoreCase = true)) {
          throw ChaoxingSessionExpiredException()
        }
        if (resp.isSuccessful) body else ""
      }
    }.getOrElse { err ->
      if (err is ChaoxingSessionExpiredException) throw err
      ""
    }
    if (analysisBody.isBlank()) return

    val code = extractAnalysisCode(analysisBody)
    if (code.isBlank()) return

    val analysis2Url = "$mobileLearnRoot/pptSign/analysis2".toHttpUrl().newBuilder()
      .addQueryParameter("DB_STRATEGY", "RANDOM")
      .addQueryParameter("code", code)
      .build()
    runSuspendCatching {
      val req2 = Request.Builder()
        .url(analysis2Url)
        .header("User-Agent", userAgent)
        .header("Referer", preSignUrl)
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Accept", "*/*")
        .get()
        .build()
      httpClient.newCall(req2).awaitResponse().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (resp.code == 401 || resp.code == 403 || body.contains("fanyalogin", ignoreCase = true)) {
          throw ChaoxingSessionExpiredException()
        }
      }
    }.onFailure { err ->
      if (err is ChaoxingSessionExpiredException) throw err
    }
  }

  internal fun resolveAnalysisUrl(explicitAnalysisUrl: String, activeId: String): String {
    val cleanId = activeId.trim()
    val parsed = explicitAnalysisUrl.trim().takeIf(String::isNotBlank)?.toHttpUrlOrNull()
    if (parsed != null && parsed.encodedPath.contains("/pptSign/analysis", ignoreCase = true)) {
      val currentAid = parsed.queryParameter("aid")?.trim().orEmpty()
      if (currentAid.isNotBlank() && currentAid.all(Char::isDigit)) {
        return parsed.toString()
      }
      if (cleanId.isNotBlank()) {
        return parsed.newBuilder()
          .setQueryParameter("aid", cleanId)
          .build()
          .toString()
      }
    }
    return "$mobileLearnRoot/pptSign/analysis".toHttpUrl().newBuilder()
      .addQueryParameter("vs", "1")
      .addQueryParameter("DB_STRATEGY", "RANDOM")
      .addQueryParameter("aid", cleanId)
      .build()
      .toString()
  }

  internal fun extractAnalysisCode(raw: String): String {
    if (raw.isBlank()) return ""
    val fromConcat = ANALYSIS2_CONCAT_CODE_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (fromConcat.isNotBlank()) return fromConcat
    val fromQuery = ANALYSIS2_CODE_QUERY_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (fromQuery.isNotBlank()) return fromQuery
    return ANALYSIS_CODE_ASSIGN_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
  }

  internal data class PreSignInspection(
    val alreadySigned: Boolean = false,
    val alreadyEnded: Boolean = false,
    val hiddenParams: Map<String, String> = emptyMap(),
    val analysisUrl: String = "",
  )

  internal fun inspectPreSignHtml(html: String): PreSignInspection {
    val trimmed = html.trim()
    if (trimmed.length < 16 || !trimmed.contains('<')) return PreSignInspection()
    val explicitAnalysisRaw = ANALYSIS_URL_IN_HTML_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    val analysisUrl = if (explicitAnalysisRaw.isNotBlank()) resolveSafeSignInUrl(explicitAnalysisRaw) else ""
    val doc = runCatching { Jsoup.parse(trimmed) }.getOrNull() ?: return PreSignInspection(analysisUrl = analysisUrl)
    val hiddenParams = LinkedHashMap<String, String>()
    doc.select("input[type=hidden]").forEach { input ->
      val key = input.attr("name").ifBlank { input.attr("id") }.trim()
      val value = input.attr("value").trim()
      if (key in SAFE_PRESIGN_HIDDEN_KEYS && value.isNotBlank() && value.length <= 160) {
        hiddenParams.putIfAbsent(key, value)
      }
    }
    doc.select("script, style, noscript").remove()
    val visible = "${doc.title()} ${doc.body().text()}".trim()
    if (visible.isBlank()) return PreSignInspection(hiddenParams = hiddenParams, analysisUrl = analysisUrl)
    val looksInteractiveSignForm = visible.contains("立即签到") ||
      visible.contains("确认签到") ||
      visible.contains("点击签到") ||
      visible.contains("获取位置") ||
      visible.contains("重新定位")
    val alreadySigned = !looksInteractiveSignForm &&
      !visible.contains("未签") &&
      (visible.contains("您已签到过了") || visible.contains("签到成功") || visible.contains("已签到"))
    val alreadyEnded = !looksInteractiveSignForm &&
      !alreadySigned &&
      (visible.contains("本次签到已结束") || visible.contains("签到已结束") || visible.contains("活动已结束"))
    return PreSignInspection(
      alreadySigned = alreadySigned,
      alreadyEnded = alreadyEnded,
      hiddenParams = hiddenParams,
      analysisUrl = analysisUrl,
    )
  }

  internal fun buildLocationResultJson(
    latitude: Double,
    longitude: Double,
    address: String,
  ): String = buildJsonObject {
    put("result", JsonPrimitive(1))
    put("latitude", JsonPrimitive(latitude))
    put("longitude", JsonPrimitive(longitude))
    put("address", JsonPrimitive(address))
    put(
      "mockData",
      buildJsonObject {
        put("strategy", JsonPrimitive(0))
        put("probability", JsonPrimitive(-1))
      },
    )
  }.toString()

  private suspend fun getOrCreateInstallId(): String {
    cachedInstallId?.let { return it }
    val stored = runCatching { vault.getString(VAULT_KEY_INSTALL_ID) }.getOrNull()?.trim().orEmpty()
    if (INSTALL_ID_REGEX.matches(stored)) {
      cachedInstallId = stored
      return stored
    }
    val generated = UUID.randomUUID().toString().replace("-", "").lowercase(Locale.ROOT)
    cachedInstallId = generated
    runCatching { vault.putString(VAULT_KEY_INSTALL_ID, generated) }
    return generated
  }

  private fun buildOriginHeader(url: okhttp3.HttpUrl): String {
    val defaultPort = (url.scheme == "https" && url.port == 443) || (url.scheme == "http" && url.port == 80)
    return if (defaultPort) "${url.scheme}://${url.host}" else "${url.scheme}://${url.host}:${url.port}"
  }

  private fun computeTargetDistanceMeters(
    detail: ChaoxingSignInDetail?,
    bdLat: Double,
    bdLng: Double,
    gcjLat: Double,
    gcjLng: Double,
  ): Int? {
    if (detail == null) return null
    val targetBdLat = detail.locationLatitudeBd09
    val targetBdLng = detail.locationLongitudeBd09
    if (targetBdLat != null && targetBdLng != null && (targetBdLat != 0.0 || targetBdLng != 0.0)) {
      return distanceMeters(bdLat, bdLng, targetBdLat, targetBdLng).roundToInt()
    }
    val targetGdLat = detail.locationLatitudeGcj02
    val targetGdLng = detail.locationLongitudeGcj02
    if (targetGdLat != null && targetGdLng != null && (targetGdLat != 0.0 || targetGdLng != 0.0)) {
      return distanceMeters(gcjLat, gcjLng, targetGdLat, targetGdLng).roundToInt()
    }
    return null
  }

  internal fun parseActiveListSignIns(raw: String, course: ChaoxingCourse): List<ChaoxingSignInActivity> {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
    val dataObj = root["data"] as? JsonObject
    val arr = (dataObj?.get("activeList") as? JsonArray)
      ?: (root["activeList"] as? JsonArray)
      ?: return emptyList()

    return arr.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val activeType = obj.int("activeType", "type") ?: -1
      if (activeType != ACTIVE_TYPE_SIGN_IN) return@mapNotNull null
      val activeId = obj.str("id", "activeId")
      if (activeId.isBlank()) return@mapNotNull null
      val otherId = obj.int("otherId") ?: -1
      val status = obj.int("status") ?: 2
      val rawUserStatus = obj.int("userStatus")
      val signState = resolveSignInUserState(activeId, obj, rawUserStatus)
      val title = obj.str("nameOne").ifBlank { ChaoxingSignInType.fromOtherId(otherId).label }
      val startEpochMs = obj.epochMs("startTime", "createTime", "endTime")
      val rawStartText = obj.str("nameFour", "startTime")
      val rawEndText = obj.str("nameTwo", "endTime")
      val detailUrl = resolveSafeSignInUrl(obj.str("url", "appUrl"))
      ChaoxingSignInActivity(
        activeId = activeId,
        courseId = course.courseId,
        clazzId = course.clazzId,
        courseName = course.courseName,
        title = title,
        otherId = otherId,
        signInType = ChaoxingSignInType.fromOtherId(otherId),
        statusCode = status,
        userStatus = rawUserStatus ?: -1,
        signState = signState,
        attendNum = obj.int("attendNum") ?: 0,
        releaseNum = obj.int("releaseNum") ?: 0,
        startTimeText = formatEpochIfRaw(rawStartText, startEpochMs),
        endTimeText = formatEpochIfRaw(rawEndText, obj.epochMs("endTime")),
        startTimeEpochMs = startEpochMs,
        detailUrl = detailUrl,
      )
    }
  }

  internal fun parseSignInDetailJson(raw: String, activity: ChaoxingSignInActivity): ChaoxingSignInDetail {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
      ?: return ChaoxingSignInDetail(activeId = activity.activeId, otherId = activity.otherId)
    val data = (root["data"] as? JsonObject) ?: root
    val otherId = data.int("otherId", "otherid") ?: activity.otherId
    val rawUserStatus = data.int("userStatus", "userstatus")
    val serverSignState = resolveSignInUserState(activity.activeId, data, rawUserStatus)
    if (serverSignState == ChaoxingSignInUserState.SIGNED) {
      confirmedSignedActiveIds.add(activity.activeId)
    }
    val rawTimeHint = data.str("nameFour", "timeLong")
    val endTimeFormatted = formatEpochIfRaw(data.str("endTime", "endtime"), data.epochMs("endTime", "endtime"))
    return ChaoxingSignInDetail(
      activeId = activity.activeId,
      otherId = otherId,
      ifOpenAddress = data.flag("ifopenAddress", "ifOpenAddress", "ifopenaddress"),
      locationText = data.str("locationText", "locationtext", "address"),
      locationRangeMeters = data.int("locationRange", "locationrange", "range")?.takeIf { it > 0 },
      locationLatitudeBd09 = data.double("locationLatitude", "locationlatitude")?.takeIf { it != 0.0 },
      locationLongitudeBd09 = data.double("locationLongitude", "locationlongitude")?.takeIf { it != 0.0 },
      locationLatitudeGcj02 = data.double("locationLatitude_gd", "locationlatitude_gd")?.takeIf { it != 0.0 },
      locationLongitudeGcj02 = data.double("locationLongitude_gd", "locationlongitude_gd")?.takeIf { it != 0.0 },
      requiresPhoto = data.flag("ifphoto", "ifPhoto", "isphoto"),
      requiresVCode = data.flag("ifNeedVCode", "ifneedvcode", "needVCode"),
      requiresFace = data.flag("openCheckFaceFlag", "isface", "ifFace", "ifface"),
      openPreventCheat = data.flag("openPreventCheatFlag", "openpreventcheatflag"),
      refreshQrEnabled = data.flag("ifrefreshewm", "ifRefreshEwm"),
      serverSignState = serverSignState,
      attendNum = data.int("attendNum", "attendnum"),
      releaseNum = data.int("releaseNum", "releasenum"),
      timeHint = rawTimeHint.ifBlank { endTimeFormatted },
    )
  }

  private fun resolveSignInUserState(
    activeId: String,
    obj: JsonObject,
    rawUserStatus: Int?,
  ): ChaoxingSignInUserState {
    if (activeId.isNotBlank()) {
      if (activeId in confirmedSignedActiveIds) {
        return ChaoxingSignInUserState.SIGNED
      }
      resolvedEndedSignStates[activeId]?.let { return it }
    }
    for (key in EXPLICIT_SIGN_STATUS_KEYS) {
      val prim = obj[key] as? JsonPrimitive ?: continue
      val raw = prim.contentOrNull?.trim().orEmpty()
      if (raw.isBlank() || raw.equals("null", ignoreCase = true)) continue
      when {
        raw == "1" || raw.equals("true", ignoreCase = true) ||
          (raw.contains("已签") && !raw.contains("未签")) || raw.contains("签到成功") ->
          return ChaoxingSignInUserState.SIGNED
        raw == "0" || raw.equals("false", ignoreCase = true) ||
          raw.contains("未签") || raw.contains("缺勤") ->
          return ChaoxingSignInUserState.UNSIGNED
      }
    }
    val labelHint = listOf(obj.str("nameThree"), obj.str("nameTwo")).joinToString(" ")
    if (labelHint.isNotBlank()) {
      if (labelHint.contains("未签") || labelHint.contains("缺勤")) {
        return ChaoxingSignInUserState.UNSIGNED
      }
      if (labelHint.contains("已签") || labelHint.contains("签到成功")) {
        return ChaoxingSignInUserState.SIGNED
      }
    }
    // Real-device evidence on fid=2276 proved activelist returns userStatus=1 even on unsigned ongoing sign-ins.
    // Treat userStatus=0 as UNSIGNED and keep userStatus=1 / missing / unverified values as UNKNOWN.
    return when (rawUserStatus) {
      0 -> ChaoxingSignInUserState.UNSIGNED
      else -> ChaoxingSignInUserState.UNKNOWN
    }
  }

  private fun resolveSafeSignInUrl(rawUrl: String): String {
    val clean = rawUrl.trim()
    if (clean.isBlank()) return ""
    val resolved = when {
      clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true) -> clean
      clean.startsWith("//") -> clean
      clean.startsWith("/") -> "$mobileLearnRoot$clean"
      else -> "$mobileLearnRoot/$clean"
    }
    return ChaoxingWorkRichContentParser.upgradeChaoxingHttps(resolved)
  }

  private fun currentUid(): String {
    val cookies = cookieStore.snapshot()
    return cookies.firstOrNull { it.name.equals("UID", ignoreCase = true) }?.value?.trim().orEmpty()
      .ifBlank { cookies.firstOrNull { it.name.equals("_uid", ignoreCase = true) }?.value?.trim().orEmpty() }
  }

  internal fun wgs84ToBd09(wgsLat: Double, wgsLng: Double): Pair<Double, Double> =
    Companion.wgs84ToBd09(wgsLat, wgsLng)

  internal fun wgs84ToGcj02(wgsLat: Double, wgsLng: Double): Pair<Double, Double> =
    Companion.wgs84ToGcj02(wgsLat, wgsLng)

  internal fun interpretSignInReply(raw: String): String {
    val clean = raw.trim()
    val lower = clean.lowercase(Locale.ROOT)
    return when {
      clean.equals("success", ignoreCase = true) ||
        clean.equals("success2", ignoreCase = true) ||
        clean.contains("签到成功") -> "签到成功"
      clean.contains("您已签到过了") || clean.contains("已签到") -> "你已完成过本次签到"
      lower.contains("locationautherror") || LOCATION_AUTH_CODE_REGEX.containsMatchIn(clean) -> {
        val code = LOCATION_AUTH_CODE_REGEX.find(clean)?.value?.uppercase(Locale.ROOT) ?: "LOCATION_AUTH"
        throw ChaoxingSignInWebFallbackException(
          message = "超星位置校验未通过（$code），请改用官方签到页完成定位提交",
          errorCode = code,
        )
      }
      lower.contains("photoautherror") || PHOTO_AUTH_CODE_REGEX.containsMatchIn(clean) -> {
        val code = PHOTO_AUTH_CODE_REGEX.find(clean)?.value?.uppercase(Locale.ROOT) ?: "PHOTO_AUTH"
        throw ChaoxingSignInWebFallbackException(
          message = "该签到需要官方拍照核验（$code），请改用官方签到页完成",
          errorCode = code,
        )
      }
      lower.contains("errorlocation") ||
        clean.contains("不在签到范围") ||
        clean.contains("不在指定范围") ||
        clean.contains("超出范围") ||
        clean.contains("距离过远") ->
        throw ChaoxingSignInWebFallbackException(
          message = "当前定位不在老师指定的签到范围内，可在官方签到页查看地图范围并重新定位",
          errorCode = "OUT_OF_RANGE",
        )
      clean.contains("已结束") || clean.contains("过期") || clean.contains("失效") ->
        throw IllegalStateException("本次签到已结束或二维码已失效，请刷新列表确认")
      clean.equals("fail-need-qrcode", ignoreCase = true) || clean.contains("二维码") ->
        throw IllegalStateException("该签到需要扫描现场二维码，请点击「扫一扫签到」完成")
      clean.contains("同一设备不允许重复签到") ->
        throw IllegalStateException("学习通提示同一设备不允许重复签到")
      clean.contains("手势") || clean.contains("签到码") || clean.contains("不正确") ->
        throw IllegalStateException("签到码或手势不正确，请核对后重试")
      clean.contains("环境异常") || clean.contains("重新进入签到页") ->
        throw ChaoxingSignInWebFallbackException(
          message = "超星提示签到环境异常，请改用内置官方签到页完成",
          errorCode = "ENV_ABNORMAL",
        )
      lower.contains("validate") || clean.contains("验证") || clean.contains("人脸") || lower.contains("face") ->
        throw ChaoxingSignInWebFallbackException(
          message = "触发超星安全/人脸校验，请改用官方签到页完成",
          errorCode = "SECURITY_VERIFY",
        )
      clean.equals("fail", ignoreCase = true) ->
        throw ChaoxingSignInWebFallbackException(
          message = "学习通服务端拒绝本次直连提交，请改用官方签到页完成",
          errorCode = "FAIL",
        )
      clean.isBlank() -> throw IllegalStateException("学习通未返回签到结果，请刷新确认状态")
      else -> throw IllegalStateException(clean.take(60))
    }
  }

  private suspend fun ensureSessionLoaded() {
    if (!cookieStore.hasCookie("UID") && !cookieStore.hasCookie("_uid") && !cookieStore.hasCookie("vc3")) {
      cookieStore.loadFromVault(vault, VaultKeys.CHAOXING_COOKIE_STORE)
    }
    if (!cookieStore.hasCookie("UID") && !cookieStore.hasCookie("_uid") && !cookieStore.hasCookie("vc3")) {
      throw ChaoxingSessionExpiredException()
    }
  }

  private fun JsonObject.str(vararg keys: String): String {
    for (k in keys) {
      val v = (this[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
      if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
    }
    return ""
  }

  private fun JsonObject.int(vararg keys: String): Int? {
    for (k in keys) {
      val v = (this[k] as? JsonPrimitive)?.intOrNull
      if (v != null) return v
    }
    return null
  }

  private fun JsonObject.double(vararg keys: String): Double? {
    for (k in keys) {
      val prim = this[k] as? JsonPrimitive ?: continue
      val v = prim.doubleOrNull ?: prim.contentOrNull?.trim()?.toDoubleOrNull()
      if (v != null && v.isFinite()) return v
    }
    return null
  }

  private fun JsonObject.flag(vararg keys: String): Boolean {
    for (k in keys) {
      val raw = (this[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
      if (raw == "1" || raw.equals("true", ignoreCase = true)) return true
      if (raw == "0" || raw.equals("false", ignoreCase = true)) return false
    }
    return false
  }

  private fun JsonObject.epochMs(vararg keys: String): Long? {
    for (k in keys) {
      val raw = (this[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
      val num = raw.toLongOrNull() ?: continue
      if (num in 1_000_000_000_000L..9_999_999_999_999L) return num
      if (num in 1_000_000_000L..9_999_999_999L) return num * 1000L
    }
    return null
  }

  private fun formatEpochIfRaw(rawText: String, fallbackEpochMs: Long?): String {
    val trimmed = rawText.trim()
    val numeric = trimmed.toLongOrNull()
    val epochMs = when {
      numeric != null && numeric in 1_000_000_000_000L..9_999_999_999_999L -> numeric
      numeric != null && numeric in 1_000_000_000L..9_999_999_999L -> numeric * 1000L
      trimmed.isBlank() -> fallbackEpochMs
      else -> null
    }
    if (epochMs == null) return trimmed
    return runCatching {
      val dt = java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault())
      java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm").format(dt)
    }.getOrDefault(trimmed)
  }

  companion object {
    const val TIANGONG_FID = "2276"
    const val MOBILE_APP_USER_AGENT =
      "Dalvik/2.1.0 (Linux; U; Android 14; Pixel Build/UP1A.231005.007) com.chaoxing.mobile/ChaoXingStudy_3_6.1.4_android_phone_10817_249"
    private const val VAULT_KEY_INSTALL_ID = "chaoxing_signin_install_id"
    private const val DEVICE_CODE_AES_KEY = "QrCbNY@MuK1X8HGw"
    private const val UA_SCHILD_SALT = "ipL\$TkeiEmfy1gTXb2XHrdLN0a@7c^vu"
    private const val DEFAULT_INSTALL_ID_FALLBACK = "9f1c2e4a7b8d4c3e8a1b2c3d4e5f6a7b"
    private const val ACTIVE_TYPE_SIGN_IN = 2
    private const val MAX_COURSES_TO_SCAN = 30
    private const val MAX_CONCURRENT_REQUESTS = 3
    private const val EARTH_A = 6378245.0
    private const val EARTH_MEAN_RADIUS_M = 6_371_000.0
    private const val EE = 0.006693421622965943
    private const val X_PI = PI * 3000.0 / 180.0
    private val INSTALL_ID_REGEX = Regex("""^[a-f0-9]{16,64}$""")
    private val SAFE_PRESIGN_HIDDEN_KEYS = setOf("name", "validate", "enc", "role")
    private val ANALYSIS_URL_IN_HTML_REGEX = Regex("""(?i)["']((?:https?://[^"'\s]+)?/pptSign/analysis\?[^"'\s]+)["']""")
    private val ANALYSIS2_CONCAT_CODE_REGEX = Regex("""analysis2\?[^'"\s]*\bcode=['"]\s*\+\s*['"]([A-Za-z0-9_%=+-]{4,256})['"]""")
    private val ANALYSIS2_CODE_QUERY_REGEX = Regex("""analysis2\?[^'"\s]*\bcode=([A-Za-z0-9_%=+-]{4,256})""")
    private val ANALYSIS_CODE_ASSIGN_REGEX = Regex("""\bcode\s*=\s*['"]([A-Za-z0-9_%=+-]{4,256})['"]""")
    private val LOCATION_AUTH_CODE_REGEX = Regex("""(?i)LCR\d{2,4}""")
    private val PHOTO_AUTH_CODE_REGEX = Regex("""(?i)PCR\d{2,4}""")
    private val EXPLICIT_SIGN_STATUS_KEYS = listOf(
      "attendStatus",
      "attendstatus",
      "signStatus",
      "signstatus",
      "ifSigned",
      "ifsigned",
      "isSign",
      "issign",
      "isSigned",
      "issigned",
      "stuSignStatus",
    )
    private val QR_AID_REGEX = Regex("""(?i)(?:^|[?&#:])(?:aid|activeId|id)=([0-9]{4,20})""")
    private val QR_ENC_REGEX = Regex("""(?i)(?:^|[?&#:])(?:enc|c)=([A-Za-z0-9_-]{8,128})""")
    private val UNSIGNED_SHORT_REGEX = Regex("""(?<!已)未签""")
    private const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    fun buildWebViewUserAgentSuffix(installId: String = DEFAULT_INSTALL_ID_FALLBACK): String {
      val cleanId = installId.trim().lowercase(Locale.ROOT)
        .takeIf { INSTALL_ID_REGEX.matches(it) }
        ?: DEFAULT_INSTALL_ID_FALLBACK
      val core =
        "(device:Pixel) Language/zh_CN com.chaoxing.mobile/ChaoXingStudy_3_6.5.2_android_phone_10851_255 (@Kalimdor)_$cleanId"
      val schild = md5Hex("(schild:$UA_SCHILD_SALT) $core")
      return "(schild:$schild) $core"
    }

    fun buildMobileAppUserAgent(installId: String = DEFAULT_INSTALL_ID_FALLBACK): String =
      "Dalvik/2.1.0 (Linux; U; Android 14; Pixel Build/UP1A.231005.007) ${buildWebViewUserAgentSuffix(installId)}"

    internal fun encryptDeviceCode(installId: String): String {
      val cleanId = installId.trim()
      if (cleanId.isBlank()) return ""
      return runCatching {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(
          Cipher.ENCRYPT_MODE,
          SecretKeySpec(DEVICE_CODE_AES_KEY.toByteArray(StandardCharsets.UTF_8), "AES"),
        )
        Base64.getEncoder().encodeToString(cipher.doFinal(cleanId.toByteArray(StandardCharsets.UTF_8)))
      }.getOrDefault("")
    }

    private fun md5Hex(input: String): String {
      val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(StandardCharsets.UTF_8))
      val sb = StringBuilder(digest.size * 2)
      for (b in digest) {
        sb.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF))
      }
      return sb.toString()
    }

    fun wgs84ToBd09(wgsLat: Double, wgsLng: Double): Pair<Double, Double> {
      if (wgsLng !in 72.004..137.8347 || wgsLat !in 0.8293..55.8271) {
        return wgsLat to wgsLng
      }
      val (gcjLat, gcjLng) = wgs84ToGcj02(wgsLat, wgsLng)
      val z = sqrt(gcjLng * gcjLng + gcjLat * gcjLat) + 0.00002 * sin(gcjLat * X_PI)
      val theta = atan2(gcjLat, gcjLng) + 0.000003 * cos(gcjLng * X_PI)
      val bdLng = z * cos(theta) + 0.0065
      val bdLat = z * sin(theta) + 0.006
      return bdLat to bdLng
    }

    fun wgs84ToGcj02(wgsLat: Double, wgsLng: Double): Pair<Double, Double> {
      if (wgsLng !in 72.004..137.8347 || wgsLat !in 0.8293..55.8271) {
        return wgsLat to wgsLng
      }
      val dLat = transformLat(wgsLng - 105.0, wgsLat - 35.0)
      val dLng = transformLng(wgsLng - 105.0, wgsLat - 35.0)
      val radLat = wgsLat / 180.0 * PI
      var magic = sin(radLat)
      magic = 1 - EE * magic * magic
      val sqrtMagic = sqrt(magic)
      val mgLat = wgsLat + (dLat * 180.0) / ((EARTH_A * (1 - EE)) / (magic * sqrtMagic) * PI)
      val mgLng = wgsLng + (dLng * 180.0) / (EARTH_A / sqrtMagic * cos(radLat) * PI)
      return mgLat to mgLng
    }

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
      val dLat = Math.toRadians(lat2 - lat1)
      val dLng = Math.toRadians(lng2 - lng1)
      val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
      return 2 * EARTH_MEAN_RADIUS_M * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
    }

    private fun transformLat(x: Double, y: Double): Double {
      var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(kotlin.math.abs(x))
      ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
      ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
      ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
      return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
      var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(kotlin.math.abs(x))
      ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
      ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
      ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
      return ret
    }
  }
}
