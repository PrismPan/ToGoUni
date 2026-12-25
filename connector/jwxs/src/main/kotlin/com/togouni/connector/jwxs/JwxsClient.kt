package com.togouni.connector.jwxs

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.GpaSummary
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.TermSchedule
import com.togouni.core.model.protocol.JwxsAcademicParser
import com.togouni.core.model.protocol.JwxsScheduleParser
import com.togouni.core.model.protocol.UrpPasswordHasher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

data class JwxsLoginChallenge(
  val tokenValue: String,
  val captchaBytes: ByteArray,
)

data class JwxsSyncBundle(
  val schedule: TermSchedule,
  val gpa: GpaSummary?,
  val exams: List<JwxsExamItem> = emptyList(),
  val examsFetched: Boolean = true,
)

class JwxsSessionExpiredException(message: String = "教务登录态已过期，请重新登录") : IOException(message)

class JwxsAuthException(message: String) : IOException(message)

/**
 * Real-network protocol client for Tiangong University New URP (https://jwxs.tiangong.edu.cn).
 * Expects an OkHttpClient configured with JwxsHttpsRedirectInterceptor to protect Secure cookies.
 */
class JwxsClient(
  private val httpClient: OkHttpClient,
  private val cookieStore: PersistentCookieStore,
  private val vault: SecureVault? = null,
  private val baseUrl: String = DEFAULT_BASE_URL,
) {
  private val normalizedBase = baseUrl.trimEnd('/')
  @Volatile
  private var stashedSessionCookies: List<okhttp3.Cookie>? = null
  private val academicClient = JwxsAcademicClient(
    httpClient = httpClient,
    vault = vault,
    normalizedBase = normalizedBase,
    ensureSessionLoaded = { ensureSessionCookiesLoaded() },
    persistCookies = { vault?.let { cookieStore.saveToVault(it, VaultKeys.JWXS_COOKIE_STORE) } },
    isLoginRedirectOrForm = { url, body -> isLoginRedirectOrForm(url, body) },
  )

  suspend fun saveRememberedCredentials(studentId: String, password: String) =
    academicClient.saveRememberedCredentials(studentId, password)

  suspend fun loadRememberedCredentials(): JwxsSavedCredentials? =
    academicClient.loadRememberedCredentials()

  suspend fun clearRememberedCredentials() =
    academicClient.clearRememberedCredentials()

  suspend fun fetchAllGrades() = academicClient.fetchAllGrades()

  suspend fun fetchPlanModules() = academicClient.fetchPlanModules()

  suspend fun queryFreeClassrooms(
    week: Int,
    dayOfWeek: Int,
    startPeriod: Int,
    endPeriod: Int,
    campusKeyword: String = "",
    buildingKeyword: String = "",
    forceRefresh: Boolean = false,
  ) = academicClient.queryFreeClassrooms(week, dayOfWeek, startPeriod, endPeriod, campusKeyword, buildingKeyword, forceRefresh)

  suspend fun prewarmFreeClassroomCatalog() = academicClient.prewarmFreeClassroomCatalog()

  fun getCachedFreeClassroomCatalog() = academicClient.getCachedFreeClassroomCatalog()

  fun getLastFreeClassroomNotice() = academicClient.getLastFreeClassroomNotice()

  fun getLatestTodayFreeClassroomRooms(
    campusKeyword: String,
    buildingKeyword: String,
  ) = academicClient.getLatestTodayFreeClassroomRooms(campusKeyword, buildingKeyword)

  suspend fun fetchSelectionAndEvaluationReadOnly() = academicClient.fetchSelectionAndEvaluationReadOnly()

  suspend fun diagnoseAcademicEndpoints(): Result<String> = academicClient.diagnoseAcademicEndpoints()

  suspend fun hasSavedSession(): Boolean {
    if (!cookieStore.isEmpty()) return true
    val raw = vault?.getString(VaultKeys.JWXS_COOKIE_STORE)?.trim().orEmpty()
    return raw.isNotBlank() && raw != "[]"
  }

  private suspend fun ensureSessionCookiesLoaded() {
    if (cookieStore.isEmpty()) {
      vault?.let { cookieStore.loadFromVault(it, VaultKeys.JWXS_COOKIE_STORE) }
    }
  }

  /** Exports the currently saved / auto-captured URP Cookie header (`name=value; ...`). */
  suspend fun exportSavedCookieHeader(): String = withContext(Dispatchers.IO) {
    ensureSessionCookiesLoaded()
    val baseHttpUrl = "$normalizedBase/index".toHttpUrlOrNull() ?: return@withContext ""
    val active = cookieStore.exportCookieHeader(baseHttpUrl)
    if (active.isNotBlank()) return@withContext active
    stashedSessionCookies.orEmpty()
      .filter { it.matches(baseHttpUrl) }
      .sortedBy { it.name.lowercase() }
      .joinToString("; ") { "${it.name}=${it.value}" }
  }

  /** Restores previously valid session cookies if the user cancels the login dialog. */
  fun restoreStashedSessionIfAborted() {
    val stashed = stashedSessionCookies ?: return
    if (stashed.isNotEmpty()) {
      cookieStore.restore(stashed)
    }
    stashedSessionCookies = null
  }

  suspend fun prepareLogin(): Result<JwxsLoginChallenge> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionCookiesLoaded()
      if (stashedSessionCookies == null && !cookieStore.isEmpty()) {
        stashedSessionCookies = cookieStore.snapshot()
      }
      cookieStore.clear()
      // Order verified on jwxs.tiangong.edu.cn: fetch captcha FIRST to establish session binding,
      // then GET /login to read the matching CSRF tokenValue (reversing causes false badCaptcha).
      val captchaReq = Request.Builder()
        .url("$normalizedBase/img/captcha.jpg?t=${System.currentTimeMillis()}")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .header("Referer", "$normalizedBase/login")
        .get()
        .build()

      val captchaBytes = httpClient.newCall(captchaReq).awaitResponse().use { resp ->
        if (!resp.isSuccessful) throw IOException("验证码拉取失败 (HTTP ${resp.code})")
        resp.body?.bytes() ?: throw IOException("验证码内容为空")
      }

      val loginPageReq = Request.Builder()
        .url("$normalizedBase/login")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .get()
        .build()

      val html = httpClient.newCall(loginPageReq).awaitResponse().use { resp ->
        if (!resp.isSuccessful) throw IOException("无法打开教务登录页 (HTTP ${resp.code})")
        resp.body?.string().orEmpty()
      }

      val tokenValue = extractTokenValue(html)
        ?: throw IOException("未能解析教务登录令牌 (tokenValue)，页面结构可能已变更")

      JwxsLoginChallenge(tokenValue = tokenValue, captchaBytes = captchaBytes)
    }
  }

  suspend fun login(
    studentId: String,
    plainPassword: String,
    captcha: String,
    tokenValue: String,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      require(studentId.isNotBlank()) { "请输入学号" }
      require(plainPassword.isNotBlank()) { "请输入密码" }
      require(captcha.isNotBlank()) { "请输入验证码" }

      val hashedPwd = UrpPasswordHasher.hash(plainPassword)
      val form = FormBody.Builder()
        .add("lang", "zh")
        .add("tokenValue", tokenValue)
        .add("j_username", studentId.trim())
        .add("j_password", hashedPwd)
        .add("j_captcha", captcha.trim())
        .build()

      val postReq = Request.Builder()
        .url("$normalizedBase/j_spring_security_check")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .header("Referer", "$normalizedBase/login")
        .post(form)
        .build()

      httpClient.newCall(postReq).awaitResponse().use { resp ->
        val finalUrl = resp.request.url.toString()
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw JwxsAuthException("教务系统返回异常状态 (HTTP ${resp.code})")
        }
        if (finalUrl.contains("/login", ignoreCase = true) || body.contains("j_spring_security_check")) {
          throw JwxsAuthException(mapLoginErrorMessage(finalUrl, body))
        }
      }

      stashedSessionCookies = null
      academicClient.clearDiscoveryCache()
      vault?.let { cookieStore.saveToVault(it, VaultKeys.JWXS_COOKIE_STORE) }
      Unit
    }
  }

  /**
   * Imports a user-provided URP Cookie header (e.g. `JSESSIONID=...; route=...`), persists it into
   * the encrypted vault, and validates it immediately against the timetable callback endpoint.
   */
  suspend fun loginWithCookieHeader(rawCookieHeader: String): Result<Unit> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val cleaned = rawCookieHeader.trim()
        .removePrefix("Cookie:")
        .removePrefix("cookie:")
        .trim()
      require(cleaned.contains('=')) { "请粘贴有效的教务 Cookie（如 JSESSIONID=...）" }
      val host = normalizedBase.toHttpUrlOrNull()?.host ?: "jwxs.tiangong.edu.cn"
      val isHttps = normalizedBase.startsWith("https://", ignoreCase = true)
      cookieStore.clear()
      val count = cookieStore.importRawCookieHeader(
        domain = host,
        rawCookieHeader = cleaned,
        secure = isHttps,
      )
      if (count == 0) {
        throw JwxsAuthException("未能解析出有效的 Cookie 键值对")
      }
      val verifyReq = Request.Builder()
        .url("$normalizedBase/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/callback")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Referer", "$normalizedBase/student/courseSelect/thisSemesterCurriculum/index")
        .get()
        .build()
      httpClient.newCall(verifyReq).awaitResponse().use { resp ->
        val finalUrl = resp.request.url.toString()
        val body = resp.body?.string().orEmpty()
        if (resp.code == 401 || isLoginRedirectOrForm(finalUrl, body)) {
          cookieStore.clear()
          throw JwxsSessionExpiredException("该 Cookie 已失效或未登录教务系统")
        }
        if (!resp.isSuccessful || !body.trimStart().startsWith("{")) {
          cookieStore.clear()
          throw JwxsAuthException("教务 Cookie 校验失败 (HTTP ${resp.code})")
        }
      }
      stashedSessionCookies = null
      academicClient.clearDiscoveryCache()
      vault?.let { cookieStore.saveToVault(it, VaultKeys.JWXS_COOKIE_STORE) }
      Unit
    }
  }

  suspend fun fetchCurrentTermBundle(): Result<JwxsSyncBundle> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionCookiesLoaded()

      val scheduleReq = Request.Builder()
        .url("$normalizedBase/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/callback")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Referer", "$normalizedBase/student/courseSelect/thisSemesterCurriculum/index")
        .get()
        .build()

      val scheduleJson = httpClient.newCall(scheduleReq).awaitResponse().use { resp ->
        val finalUrl = resp.request.url.toString()
        val body = resp.body?.string().orEmpty()
        if (resp.code == 401 || isLoginRedirectOrForm(finalUrl, body)) {
          throw JwxsSessionExpiredException()
        }
        if (!resp.isSuccessful) throw IOException("拉取本学期课表失败 (HTTP ${resp.code})")
        if (!body.trimStart().startsWith("{")) {
          throw IOException("教务系统暂时繁忙，请稍后重试")
        }
        body
      }

      val parsedSchedule = JwxsScheduleParser.parseScheduleCallback(scheduleJson)

      // Best-effort automatic Week-1 Monday derivation via /main/queryMyProctorFull (flag=refresh matches main.js)
      val proctorWeekOne = runSuspendCatching {
        val proctorReq = Request.Builder()
          .url("$normalizedBase/main/queryMyProctorFull")
          .header("User-Agent", DEFAULT_USER_AGENT)
          .header("X-Requested-With", "XMLHttpRequest")
          .header("Referer", "$normalizedBase/index")
          .post(FormBody.Builder().add("flag", "refresh").build())
          .build()
        httpClient.newCall(proctorReq).awaitResponse().use { resp ->
          if (!resp.isSuccessful) return@runSuspendCatching null
          val body = resp.body?.string().orEmpty()
          if (body.trimStart().startsWith("{")) {
            JwxsScheduleParser.deriveWeekOneMondayIso(body, parsedSchedule)
          } else {
            null
          }
        }
      }.getOrNull()

      // Fallback: inspect /index HTML header ("第X周") if queryMyProctorFull returned empty dataList
      val weekOneMondayIso = proctorWeekOne ?: runSuspendCatching {
        val indexReq = Request.Builder()
          .url("$normalizedBase/index")
          .header("User-Agent", DEFAULT_USER_AGENT)
          .get()
          .build()
        httpClient.newCall(indexReq).awaitResponse().use { resp ->
          if (!resp.isSuccessful || resp.request.url.toString().contains("/login", ignoreCase = true)) {
            return@runSuspendCatching null
          }
          val week = JwxsScheduleParser.extractCurrentWeekFromHtml(resp.body?.string().orEmpty())
            ?: return@runSuspendCatching null
          JwxsScheduleParser.weekOneMondayFromCurrentWeek(week)
        }
      }.getOrNull()

      // Best-effort GPA overview via /main/academicInfo
      val gpaSummary = runSuspendCatching {
        val gpaReq = Request.Builder()
          .url("$normalizedBase/main/academicInfo")
          .header("User-Agent", DEFAULT_USER_AGENT)
          .header("X-Requested-With", "XMLHttpRequest")
          .post(FormBody.Builder().add("flag", "").build())
          .build()
        httpClient.newCall(gpaReq).awaitResponse().use { resp ->
          if (!resp.isSuccessful) return@runSuspendCatching null
          val body = resp.body?.string().orEmpty()
          if (body.trimStart().startsWith("[")) {
            JwxsScheduleParser.parseAcademicInfo(body)
          } else {
            null
          }
        }
      }.getOrNull()

      // Best-effort exam schedule via /student/examinationManagement/examPlan/index
      val fetchedExams = runSuspendCatching { fetchExamPlanInternal() }.getOrNull()

      // Persist any server-rotated session / route cookies so subsequent probes stay authenticated.
      vault?.let { cookieStore.saveToVault(it, VaultKeys.JWXS_COOKIE_STORE) }

      JwxsSyncBundle(
        schedule = parsedSchedule.copy(weekOneMondayIso = weekOneMondayIso),
        gpa = gpaSummary,
        exams = fetchedExams.orEmpty(),
        examsFetched = fetchedExams != null,
      )
    }
  }

  /**
   * Lightweight URP session keep-alive + exam refresh. Touches the small JSON callback endpoint
   * to reset Spring Security's idle timeout without re-downloading full timetable metadata.
   */
  suspend fun keepAliveAndFetchExams(): Result<List<JwxsExamItem>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionCookiesLoaded()
      if (cookieStore.isEmpty()) throw JwxsSessionExpiredException()

      val pingReq = Request.Builder()
        .url("$normalizedBase/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/callback")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Referer", "$normalizedBase/student/courseSelect/thisSemesterCurriculum/index")
        .get()
        .build()

      httpClient.newCall(pingReq).awaitResponse().use { resp ->
        val finalUrl = resp.request.url.toString()
        val body = resp.body?.string().orEmpty()
        if (resp.code == 401 || isLoginRedirectOrForm(finalUrl, body)) {
          throw JwxsSessionExpiredException()
        }
        if (!resp.isSuccessful || !body.trimStart().startsWith("{")) {
          throw IOException("教务保活请求失败 (HTTP ${resp.code})")
        }
      }

      val exams = runSuspendCatching { fetchExamPlanInternal() }.getOrNull().orEmpty()
      vault?.let { cookieStore.saveToVault(it, VaultKeys.JWXS_COOKIE_STORE) }
      exams
    }
  }

  private suspend fun fetchExamPlanInternal(): List<JwxsExamItem>? {
    val primaryPath = "/student/examinationManagement/examPlan/index"
    val (primaryCode, primaryExams) = fetchExamPageAndCallbacks(primaryPath)
    if (primaryExams != null && primaryExams.isNotEmpty()) return primaryExams

    if (primaryCode == 404) {
      val discoveredPaths = runSuspendCatching { academicClient.discoverExamPlanRoutes() }
        .getOrDefault(emptyList())
        .filterNot { it.equals(primaryPath, ignoreCase = true) }
        .take(3)
      val merged = LinkedHashMap<String, JwxsExamItem>()
      var anyConfirmed200 = false
      for (altPath in discoveredPaths) {
        val (_, altExams) = fetchExamPageAndCallbacks(altPath)
        if (altExams != null) {
          anyConfirmed200 = true
          altExams.forEach { merged.putIfAbsent(it.id, it) }
        }
      }
      if (merged.isNotEmpty()) return merged.values.sortedBy { it.startEpochMs ?: Long.MAX_VALUE }
      return if (anyConfirmed200) emptyList() else null
    }

    return primaryExams
  }

  private suspend fun fetchExamPageAndCallbacks(pagePath: String): Pair<Int, List<JwxsExamItem>?> {
    val examReq = Request.Builder()
      .url("$normalizedBase$pagePath")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$normalizedBase/index")
      .get()
      .build()
    val (statusCode, finalUrl, body) = httpClient.newCall(examReq).awaitResponse().use { resp ->
      Triple(resp.code, resp.request.url.toString(), resp.body?.string().orEmpty())
    }
    if (statusCode !in 200..299 || isLoginRedirectOrForm(finalUrl, body)) {
      return statusCode to null
    }
    val direct = JwxsScheduleParser.parseExamSchedulePayload(body)
    if (direct.isNotEmpty()) {
      return statusCode to direct
    }

    // Fallback: if the timeline/calendar page loads exams asynchronously via AJAX callback (e.g. /examPlan/detail),
    // probe discovered in-page endpoints before concluding the exam list is empty.
    val callbacks = JwxsAcademicParser.extractDynamicEndpointUrls(
      html = body,
      pathKeywords = listOf("detail", "callback", "data", "list", "examPlan", "query", "search"),
      basePagePath = pagePath,
    ).filter { candidate ->
      val leaf = candidate.substringAfterLast('/').substringBefore('?')
      !candidate.equals(pagePath, ignoreCase = true) &&
        !candidate.endsWith("/index", ignoreCase = true) &&
        !leaf.equals("search", ignoreCase = true) &&
        !candidate.contains("notexists", ignoreCase = true) &&
        !candidate.contains("forcereset", ignoreCase = true) &&
        !candidate.contains("menu-recommend", ignoreCase = true)
    }.take(3)

    if (callbacks.isNotEmpty()) {
      val hiddenParams = JwxsAcademicParser.extractHiddenInputValues(body)
      val merged = LinkedHashMap<String, JwxsExamItem>()
      var anyCallbackSucceeded = false
      val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
      val rangeStart = today.minusDays(90).toString()
      val rangeEnd = today.plusDays(180).toString()
      for (cb in callbacks) {
        val isDetail = cb.substringBefore('?').endsWith("/detail", ignoreCase = true)
        val cbUrls = buildList {
          if (isDetail && !cb.contains("start=")) {
            val sep = if (cb.contains('?')) '&' else '?'
            add("$cb${sep}start=$rangeStart&end=$rangeEnd")
          }
          add(cb)
        }
        var foundFromCallback = false
        for (urlPath in cbUrls) {
          val cbReq = Request.Builder()
            .url("$normalizedBase$urlPath")
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$normalizedBase$pagePath")
            .get()
            .build()
          val parsed = runSuspendCatching {
            httpClient.newCall(cbReq).awaitResponse().use { resp ->
              val cbFinalUrl = resp.request.url.toString()
              val cbBody = resp.body?.string().orEmpty()
              if (!resp.isSuccessful || isLoginRedirectOrForm(cbFinalUrl, cbBody)) {
                null
              } else {
                JwxsScheduleParser.parseExamSchedulePayload(cbBody)
              }
            }
          }.getOrNull()
          if (parsed != null) {
            anyCallbackSucceeded = true
            if (parsed.isNotEmpty()) {
              parsed.forEach { merged.putIfAbsent(it.id, it) }
              foundFromCallback = true
              break
            }
          }
        }
        if (!foundFromCallback) {
          val form = FormBody.Builder().apply {
            hiddenParams.forEach { (k, v) -> if (v.isNotBlank()) add(k, v) }
            if (isDetail) {
              if ("start" !in hiddenParams) add("start", rangeStart)
              if ("end" !in hiddenParams) add("end", rangeEnd)
            }
          }.build()
          val postReq = Request.Builder()
            .url("$normalizedBase$cb")
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$normalizedBase$pagePath")
            .post(form)
            .build()
          val parsedPost = runSuspendCatching {
            httpClient.newCall(postReq).awaitResponse().use { resp ->
              val cbFinalUrl = resp.request.url.toString()
              val cbBody = resp.body?.string().orEmpty()
              if (!resp.isSuccessful || isLoginRedirectOrForm(cbFinalUrl, cbBody)) {
                null
              } else {
                JwxsScheduleParser.parseExamSchedulePayload(cbBody)
              }
            }
          }.getOrNull()
          if (parsedPost != null) {
            anyCallbackSucceeded = true
            parsedPost.forEach { merged.putIfAbsent(it.id, it) }
          }
        }
      }
      if (merged.isNotEmpty()) {
        return statusCode to merged.values.sortedBy { it.startEpochMs ?: Long.MAX_VALUE }
      }
      // Preserve cached exams if the page relies on AJAX callbacks and every callback request failed.
      if (!anyCallbackSucceeded) {
        return statusCode to null
      }
    }

    return statusCode to emptyList()
  }

  private fun isLoginRedirectOrForm(finalUrl: String, body: String): Boolean =
    finalUrl.contains("/login", ignoreCase = true) ||
      body.contains("j_spring_security_check", ignoreCase = true) ||
      (body.contains("j_username", ignoreCase = true) && body.contains("j_password", ignoreCase = true))

  companion object {
    const val DEFAULT_BASE_URL = "https://jwxs.tiangong.edu.cn"
    private const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 16; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val TOKEN_REGEX_1 = Regex(
      """name\s*=\s*["']tokenValue["'][^>]*value\s*=\s*["']([0-9a-fA-F]{16,64})["']""",
      RegexOption.IGNORE_CASE,
    )
    private val TOKEN_REGEX_2 = Regex(
      """value\s*=\s*["']([0-9a-fA-F]{16,64})["'][^>]*name\s*=\s*["']tokenValue["']""",
      RegexOption.IGNORE_CASE,
    )

    fun maskCookieHeader(raw: String): String {
      if (raw.isBlank()) return ""
      return raw.split(';').mapNotNull { seg ->
        val idx = seg.indexOf('=')
        if (idx <= 0) return@mapNotNull null
        val k = seg.substring(0, idx).trim()
        val v = seg.substring(idx + 1).trim()
        if (k.isBlank() || v.isBlank()) return@mapNotNull null
        val masked = if (v.length <= 8) "****" else "${v.take(4)}****${v.takeLast(4)}"
        "$k=$masked"
      }.joinToString("; ")
    }

    internal fun extractTokenValue(html: String): String? =
      TOKEN_REGEX_1.find(html)?.groupValues?.getOrNull(1)
        ?: TOKEN_REGEX_2.find(html)?.groupValues?.getOrNull(1)

    internal fun mapLoginErrorMessage(finalUrl: String, html: String): String = when {
      finalUrl.contains("badCaptcha", ignoreCase = true) || html.contains("验证码错误") ->
        "验证码错误，请点击图片刷新后重试"
      finalUrl.contains("badCredentials", ignoreCase = true) || html.contains("用户名或密码") ->
        "学号或密码不正确"
      finalUrl.contains("tokenError", ignoreCase = true) ->
        "登录令牌已失效，请刷新验证码重试"
      else -> "教务登录未通过，请核对学号、密码与验证码"
    }
  }
}
