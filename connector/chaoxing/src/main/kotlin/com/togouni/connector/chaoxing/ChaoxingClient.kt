package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import kotlinx.coroutines.CancellationException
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class ChaoxingSessionExpiredException(
  message: String = "学习通登录态已过期，请重新登录",
) : IOException(message)

class ChaoxingSecurityChallengeException(
  message: String = "学习通触发安全验证，请使用网页登录方式",
) : IOException(message)

class ChaoxingAuthException(message: String) : IOException(message)

/**
 * Pure read-only protocol client for Chaoxing (courses, assignment DDLs, and course notices).
 * Never logs credentials or cookies, and never automates sign-ins, exams, or video playback.
 */
class ChaoxingClient(
  private val httpClient: OkHttpClient,
  private val cookieStore: PersistentCookieStore,
  private val vault: SecureVault,
  passportBase: String = DEFAULT_PASSPORT_BASE,
  moocApiBase: String = DEFAULT_MOOC_API_BASE,
  moocBase: String = DEFAULT_MOOC_BASE,
  noticeBase: String = DEFAULT_NOTICE_BASE,
  mooc2Base: String = DEFAULT_MOOC2_BASE,
  mooc1FallbackBase: String = DEFAULT_MOOC1_FALLBACK_BASE,
) {
  private val passportRoot = passportBase.trimEnd('/')
  private val moocApiRoot = moocApiBase.trimEnd('/')
  private val moocRoot = moocBase.trimEnd('/')
  private val noticeRoot = noticeBase.trimEnd('/')
  private val mooc2Root = mooc2Base.trimEnd('/')
  private val mooc1FallbackRoot = mooc1FallbackBase.trimEnd('/')

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  suspend fun loginWithPassword(account: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val trimmedAccount = account.trim()
      require(trimmedAccount.isNotBlank()) { "请输入学习通账号或手机号" }
      require(password.isNotBlank()) { "请输入学习通密码" }

      cookieStore.clear()
      val form = FormBody.Builder()
        .add("fid", "-1")
        .add("uname", ChaoxingCrypto.encryptLoginField(trimmedAccount))
        .add("password", ChaoxingCrypto.encryptLoginField(password))
        .add("t", "true")
        .add("refer", "https%3A%2F%2Fi.chaoxing.com")
        .add("forbidotherlogin", "0")
        .add("validate", "")
        .add("doubleFactorLogin", "0")
        .add("independentId", "0")
        .build()

      val request = Request.Builder()
        .url("$passportRoot/fanyalogin")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .header("Referer", "$passportRoot/login")
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .post(form)
        .build()

      httpClient.newCall(request).awaitResponse().use { resp ->
        val body = resp.body?.string().orEmpty()
        val contentType = resp.header("Content-Type").orEmpty()
        if (isHtmlPayload(body, contentType)) {
          throw ChaoxingSecurityChallengeException()
        }
        if (!resp.isSuccessful) {
          throw ChaoxingAuthException("学习通登录服务异常 (HTTP ${resp.code})")
        }
        val payload = parseJsonObject(body) ?: throw ChaoxingSecurityChallengeException()
        val ok = payload.booleanField("status") == true
        if (!ok) {
          val msg = payload.stringField("msg2", "mes", "msg", "errorMsg")
          if (containsSecurityChallengeMarker(msg) || containsSecurityChallengeMarker(body)) {
            throw ChaoxingSecurityChallengeException()
          }
          throw ChaoxingAuthException(msg.ifBlank { "学习通账号或密码错误" })
        }
      }

      mirrorPassportCookiesToParentDomain()
      cookieStore.saveToVault(vault, VaultKeys.CHAOXING_COOKIE_STORE)
    }
  }

  suspend fun importWebLoginCookies(rawCookieHeader: String): Boolean {
    if (rawCookieHeader.isBlank()) return false
    val hasAuthCookie = rawCookieHeader.split(';').any { part ->
      val idx = part.indexOf('=')
      if (idx <= 0) return@any false
      val name = part.substring(0, idx).trim()
      val value = part.substring(idx + 1).trim()
      value.isNotBlank() && (
        name.equals("UID", ignoreCase = true) ||
          name.equals("_uid", ignoreCase = true) ||
          name.equals("vc3", ignoreCase = true)
        )
    }
    if (!hasAuthCookie) return false

    cookieStore.clear()
    cookieStore.importRawCookieHeader(CHAOXING_COOKIE_DOMAIN, rawCookieHeader)
    val valid = hasInMemoryAuthCookie()
    if (valid) {
      cookieStore.saveToVault(vault, VaultKeys.CHAOXING_COOKIE_STORE)
    } else {
      cookieStore.clear()
    }
    return valid
  }

  suspend fun restoreSession(): Boolean {
    cookieStore.loadFromVault(vault, VaultKeys.CHAOXING_COOKIE_STORE)
    return hasInMemoryAuthCookie()
  }

  suspend fun hasSavedSession(): Boolean =
    hasInMemoryAuthCookie() || restoreSession()

  suspend fun logout() {
    cookieStore.clear()
    vault.remove(VaultKeys.CHAOXING_COOKIE_STORE)
  }

  internal fun createDiagnosticClient(): ChaoxingDiagnosticClient = ChaoxingDiagnosticClient(
    httpClient = httpClient,
    cookieStore = cookieStore,
    vault = vault,
    passportBase = passportRoot,
    moocApiBase = moocApiRoot,
    mooc2Base = mooc2Root,
  )

  internal fun createLibraryClient(): ChaoxingLibraryClient = ChaoxingLibraryClient(
    httpClient = httpClient,
    cookieStore = cookieStore,
    vault = vault,
  )

  internal fun createSignInEngine(): ChaoxingSignInEngine = ChaoxingSignInEngine(
    httpClient = httpClient,
    cookieStore = cookieStore,
    vault = vault,
  )

  internal fun createCourseReader(): ChaoxingCourseReader = ChaoxingCourseReader(
    httpClient = httpClient,
    cookieStore = cookieStore,
    vault = vault,
    moocApiBase = moocApiRoot,
    mooc2Base = mooc2Root,
  )

  internal fun createWorkEngine(): ChaoxingWorkEngine = ChaoxingWorkEngine(
    httpClient = httpClient,
    cookieStore = cookieStore,
    vault = vault,
    moocApiBase = moocApiRoot,
  )

  suspend fun fetchCourses(includeEnded: Boolean = false): List<ChaoxingCourse> = withContext(Dispatchers.IO) {
    ensureSessionLoaded()
    val request = Request.Builder()
      .url("$moocApiRoot/mycourse/backclazzdata?view=json&getTchClazzType=1&mcode=")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$moocRoot/")
      .header("Accept", "application/json, text/plain, */*")
      .header("Accept-Language", ACCEPT_LANGUAGE)
      .get()
      .build()

    val primary = runSuspendCatching {
      val body = httpClient.newCall(request).awaitResponse().use { resp ->
        val text = resp.body?.string().orEmpty()
        assertJsonResponseAuthenticated(resp, text, "课程列表")
        text
      }
      ChaoxingParser.parseCoursesJson(body, includeEnded = includeEnded)
    }.getOrElse { err ->
      if (err is CancellationException ||
        err is ChaoxingSessionExpiredException ||
        err is ChaoxingSecurityChallengeException
      ) {
        throw err
      }
      emptyList()
    }
    if (primary.isNotEmpty()) return@withContext primary

    // Secondary fallback: real mooc2 POST courselistdata HTML when mobile backclazzdata is rate-limited/empty.
    val mooc2Form = FormBody.Builder()
      .add("courseType", "1")
      .add("courseFolderId", "0")
      .add("query", "")
      .add("superstarClass", "")
      .add("pageHeader", "0")
      .build()
    val mooc2Req = Request.Builder()
      .url("$mooc2Root/mooc2-ans/visit/courselistdata")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$mooc2Root/mooc2-ans/visit/interaction")
      .header("X-Requested-With", "XMLHttpRequest")
      .header("Accept", "text/html, */*; q=0.01")
      .header("Accept-Language", ACCEPT_LANGUAGE)
      .post(mooc2Form)
      .build()
    val mooc2Courses = runSuspendCatching {
      httpClient.newCall(mooc2Req).awaitResponse().use { resp ->
        val html = resp.body?.string().orEmpty()
        if (resp.isSuccessful && !html.contains("passport2.chaoxing.com", ignoreCase = true)) {
          ChaoxingParser.parseCoursesHtml(html)
        } else {
          emptyList()
        }
      }
    }.getOrDefault(emptyList())
    if (mooc2Courses.isNotEmpty()) return@withContext mooc2Courses

    // Tertiary fallback: classic mooc1 visit/courses page.
    val fallbackReq = Request.Builder()
      .url("$mooc1FallbackRoot/visit/courses")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "https://i.chaoxing.com/")
      .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
      .header("Accept-Language", ACCEPT_LANGUAGE)
      .get()
      .build()
    runSuspendCatching {
      httpClient.newCall(fallbackReq).awaitResponse().use { resp ->
        val html = resp.body?.string().orEmpty()
        if (resp.isSuccessful && !html.contains("passport2.chaoxing.com", ignoreCase = true)) {
          ChaoxingParser.parseCoursesHtml(html)
        } else {
          emptyList()
        }
      }
    }.getOrDefault(emptyList())
  }

  /**
   * Lightweight single-course full title lookup when `stu-work` server-truncates a course name
   * and both `backclazzdata` and `courselistdata` didn't contain that `courseId`.
   */
  suspend fun fetchCourseFullNameById(courseId: String): String? = withContext(Dispatchers.IO) {
    val cleanId = courseId.trim()
    if (cleanId.isBlank() || !cleanId.all { it.isDigit() }) return@withContext null
    ensureSessionLoaded()

    // 1. Lightweight gas/course JSON endpoint
    val gasReq = Request.Builder()
      .url("$moocApiRoot/gas/course?id=$cleanId")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$moocRoot/")
      .header("Accept", "application/json, text/plain, */*")
      .get()
      .build()
    val fromGas = runSuspendCatching {
      httpClient.newCall(gasReq).awaitResponse().use { resp ->
        if (!resp.isSuccessful) return@use null
        val obj = parseJsonObject(resp.body?.string().orEmpty()) ?: return@use null
        val dataArr = obj["data"] as? JsonArray ?: return@use null
        val firstObj = dataArr.firstOrNull() as? JsonObject ?: return@use null
        firstObj.stringField("name", "courseName").takeIf { it.isNotBlank() }
      }
    }.getOrNull()
    if (!fromGas.isNullOrBlank()) return@withContext fromGas

    // 2. Fallback: public course landing HTML title
    val pageReq = Request.Builder()
      .url("$moocRoot/course/$cleanId.html")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
      .get()
      .build()
    runSuspendCatching {
      httpClient.newCall(pageReq).awaitResponse().use { resp ->
        if (!resp.isSuccessful) return@use null
        val html = resp.body?.string().orEmpty()
        if (isLoginHtml(html)) return@use null
        ChaoxingParser.parseCoursePageTitle(html)
      }
    }.getOrNull()
  }

  /**
   * Fetches active courses' homework via Chaoxing's unified student homework page
   * (`mooc1-api.chaoxing.com/mooc-ans/work/stu-work`), matching the official mini-program feed.
   */
  suspend fun fetchUnifiedTodos(): List<ChaoxingTodoItem> = withContext(Dispatchers.IO) {
    ensureSessionLoaded()
    val request = Request.Builder()
      .url("$moocApiRoot/mooc-ans/work/stu-work")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", MOBILE_LEARN_REFERER_URL)
      .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
      .header("Accept-Language", ACCEPT_LANGUAGE)
      .get()
      .build()

    val html = httpClient.newCall(request).awaitResponse().use { resp ->
      val text = resp.body?.string().orEmpty()
      assertHtmlResponseAuthenticated(resp, text, "全部作业")
      text
    }
    ChaoxingParser.sortTodosByUrgency(ChaoxingParser.parseWorkListHtml(html))
  }

  suspend fun fetchWorkForCourse(course: ChaoxingCourse): List<ChaoxingTodoItem> = withContext(Dispatchers.IO) {
    ensureSessionLoaded()
    val url = "$moocRoot/mooc2/work/list".toHttpUrl().newBuilder()
      .addQueryParameter("courseId", course.courseId)
      .addQueryParameter("classId", course.clazzId)
      .addQueryParameter("cpi", course.cpi)
      .addQueryParameter("ut", "s")
      .build()

    val request = Request.Builder()
      .url(url)
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$moocRoot/")
      .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
      .get()
      .build()

    val html = httpClient.newCall(request).awaitResponse().use { resp ->
      val text = resp.body?.string().orEmpty()
      assertHtmlResponseAuthenticated(resp, text, "作业列表")
      text
    }
    ChaoxingParser.parseWorkListHtml(html, course = course)
  }

  suspend fun fetchAllTodos(courses: List<ChaoxingCourse>): List<ChaoxingTodoItem> = coroutineScope {
    var unifiedError: Throwable? = null
    val unified = runSuspendCatching { fetchUnifiedTodos() }.getOrElse { err ->
      unifiedError = err
      emptyList()
    }
    if (unified.isNotEmpty()) return@coroutineScope unified

    val activeCourses = courses.take(MAX_COURSES_PER_SYNC)
    if (activeCourses.isEmpty()) {
      unifiedError?.let { throw it }
      return@coroutineScope emptyList()
    }

    val semaphore = Semaphore(MAX_CONCURRENT_WORK_REQUESTS)
    val deferred = activeCourses.map { course ->
      async(Dispatchers.IO) {
        semaphore.withPermit {
          try {
            fetchWorkForCourse(course)
          } catch (e: ChaoxingSessionExpiredException) {
            throw e
          } catch (e: CancellationException) {
            throw e
          } catch (_: Exception) {
            emptyList()
          }
        }
      }
    }
    val combined = deferred.awaitAll().flatten().distinctBy { it.id }
    ChaoxingParser.sortTodosByUrgency(combined)
  }

  suspend fun fetchNotices(maxPages: Int = 2): List<ChaoxingNotice> = withContext(Dispatchers.IO) {
    ensureSessionLoaded()
    val pageLimit = maxPages.coerceIn(1, MAX_NOTICE_PAGES)
    val collected = LinkedHashMap<String, ChaoxingNotice>()
    var cursor = ""

    for (page in 1..pageLimit) {
      val form = FormBody.Builder()
        .add("type", "0")
        .add("notice_type", "0")
        .add("lastValue", cursor)
        .add("sort", "0")
        .add("folderUUID", "")
        .add("kw", "")
        .add("startTime", "")
        .add("endTime", "")
        .add("gKw", "")
        .add("gName", "")
        .add("year", "")
        .add("tag", "")
        .add("fidsCode", "")
        .add("filterSenderPuids", "")
        .add("filterTags", "")
        .build()

      val request = Request.Builder()
        .url("$noticeRoot/pc/notice/getNoticeList")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .header("Referer", NOTICE_REFERER_URL)
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .header("Accept-Language", ACCEPT_LANGUAGE)
        .post(form)
        .build()

      val body = httpClient.newCall(request).awaitResponse().use { resp ->
        val text = resp.body?.string().orEmpty()
        assertJsonResponseAuthenticated(resp, text, "课程通知")
        text
      }

      val pageResult = ChaoxingParser.parseNoticePage(body)
      for (notice in pageResult.notices) {
        collected.putIfAbsent(notice.id, notice)
      }
      if (pageResult.isLastPage || pageResult.notices.isEmpty() || pageResult.lastGetId.isBlank() || pageResult.lastGetId == cursor) {
        break
      }
      cursor = pageResult.lastGetId
    }
    collected.values.toList()
  }

  private fun hasInMemoryAuthCookie(): Boolean =
    cookieStore.hasCookie("UID") || cookieStore.hasCookie("_uid") || cookieStore.hasCookie("vc3")

  private suspend fun ensureSessionLoaded() {
    if (!hasInMemoryAuthCookie()) {
      cookieStore.loadFromVault(vault, VaultKeys.CHAOXING_COOKIE_STORE)
    }
  }

  private fun mirrorPassportCookiesToParentDomain() {
    val passportUrl = runCatching { "$passportRoot/fanyalogin".toHttpUrl() }.getOrNull() ?: return
    val moocUrl = runCatching { "$moocApiRoot/mycourse/backclazzdata".toHttpUrl() }.getOrNull() ?: return
    val host = passportUrl.host
    if (!host.endsWith(CHAOXING_COOKIE_DOMAIN, ignoreCase = true)) return
    val passportCookies = cookieStore.loadForRequest(passportUrl)
    val moocCookieNames = cookieStore.loadForRequest(moocUrl).map { it.name.lowercase() }.toSet()
    val missing = passportCookies.filter { it.name.lowercase() !in moocCookieNames }
    if (missing.isNotEmpty()) {
      val header = missing.joinToString("; ") { "${it.name}=${it.value}" }
      cookieStore.importRawCookieHeader(CHAOXING_COOKIE_DOMAIN, header, secure = passportUrl.isHttps)
    }
  }

  private fun assertJsonResponseAuthenticated(resp: Response, body: String, endpointLabel: String) {
    checkRedirectOrHttpAuth(resp)
    val contentType = resp.header("Content-Type").orEmpty()
    if (isLoginHtml(body)) {
      throw ChaoxingSessionExpiredException()
    }
    if (!resp.isSuccessful) {
      throw IOException("获取学习通${endpointLabel}失败 (HTTP ${resp.code})")
    }
    if (isHtmlPayload(body, contentType)) {
      throw ChaoxingSessionExpiredException()
    }
    val obj = parseJsonObject(body) ?: throw IOException("学习通${endpointLabel}返回非预期格式")
    val lockedIp = obj.stringField("locked_ip")
    if (lockedIp.isNotBlank()) {
      throw ChaoxingSecurityChallengeException("学习通${endpointLabel}触发安全校验，请稍后重试或通过网页登录刷新")
    }
    val statusFalse = obj.booleanField("status") == false
    val resultField = obj.intField("result")
    val codeField = obj.intField("code")
    val msg = obj.stringField("msg", "msg2", "mes", "message", "error")
    val isExpiredByCode = resultField == 401 || resultField == 403 || codeField == 401 || codeField == 403
    val isExpiredByMsg = containsSessionExpiredKeyword(msg)
    // Never treat `code == 0` or `result == 0` with empty msg as session expired (can be IP rate-limit/transient).
    if (isExpiredByCode || (resultField == 0 && isExpiredByMsg) || (statusFalse && isExpiredByMsg)) {
      throw ChaoxingSessionExpiredException(msg.ifBlank { "学习通登录态已过期，请重新登录" })
    }
    if (resultField == 0) {
      throw IOException(msg.ifBlank { "获取学习通${endpointLabel}受限，请稍后重试" })
    }
    if (statusFalse) {
      throw IOException(msg.ifBlank { "获取学习通${endpointLabel}失败" })
    }
  }

  private fun assertHtmlResponseAuthenticated(resp: Response, body: String, endpointLabel: String) {
    checkRedirectOrHttpAuth(resp)
    if (isLoginHtml(body)) {
      throw ChaoxingSessionExpiredException()
    }
    if (!resp.isSuccessful) {
      throw IOException("获取学习通${endpointLabel}失败 (HTTP ${resp.code})")
    }
  }

  private fun checkRedirectOrHttpAuth(resp: Response) {
    if (resp.code == 401 || resp.code == 403) {
      throw ChaoxingSessionExpiredException()
    }
    val location = resp.header("Location").orEmpty()
    if (location.isNotBlank() && isPassportOrLoginUrl(location)) {
      throw ChaoxingSessionExpiredException()
    }
    val finalUrl = resp.request.url
    if (finalUrl.host.contains("passport", ignoreCase = true) || isPassportOrLoginPath(finalUrl.encodedPath)) {
      throw ChaoxingSessionExpiredException()
    }
  }

  private fun isPassportOrLoginUrl(url: String): Boolean {
    val lower = url.lowercase()
    return lower.contains("passport") || lower.contains("/login") || lower.contains("/fanyalogin")
  }

  private fun isPassportOrLoginPath(path: String): Boolean {
    val lower = path.lowercase()
    return lower.contains("/passport") || lower.contains("/login") || lower.contains("/fanyalogin")
  }

  private fun isHtmlPayload(body: String, contentType: String): Boolean {
    if (contentType.contains("text/html", ignoreCase = true)) return true
    val trimmed = body.trimStart()
    return trimmed.startsWith("<")
  }

  private fun isLoginHtml(body: String): Boolean {
    if (body.isBlank()) return false
    val lower = body.lowercase()
    return LOGIN_HTML_MARKERS.any { lower.contains(it) }
  }

  private fun containsSecurityChallengeMarker(text: String): Boolean {
    if (text.isBlank()) return false
    val lower = text.lowercase()
    return SECURITY_CHALLENGE_MARKERS.any { lower.contains(it) }
  }

  private fun containsSessionExpiredKeyword(msg: String): Boolean {
    if (msg.isBlank()) return false
    val lower = msg.lowercase()
    return SESSION_EXPIRED_KEYWORDS.any { lower.contains(it) }
  }

  private fun parseJsonObject(raw: String): JsonObject? =
    runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

  private fun JsonObject.stringField(vararg keys: String): String {
    for (key in keys) {
      val prim = this[key] as? JsonPrimitive ?: continue
      val value = prim.contentOrNull?.trim().orEmpty()
      if (value.isNotBlank() && !value.equals("null", ignoreCase = true)) return value
    }
    return ""
  }

  private fun JsonObject.intField(vararg keys: String): Int? {
    for (key in keys) {
      val prim = this[key] as? JsonPrimitive ?: continue
      prim.intOrNull?.let { return it }
      prim.contentOrNull?.trim()?.toIntOrNull()?.let { return it }
    }
    return null
  }

  private fun JsonObject.booleanField(vararg keys: String): Boolean? {
    for (key in keys) {
      val prim = this[key] as? JsonPrimitive ?: continue
      prim.booleanOrNull?.let { return it }
      when (prim.contentOrNull?.trim()?.lowercase()) {
        "true" -> return true
        "false" -> return false
      }
    }
    return null
  }

  companion object {
    const val DEFAULT_PASSPORT_BASE = "https://passport2.chaoxing.com"
    const val DEFAULT_MOOC_API_BASE = "https://mooc1-api.chaoxing.com"
    const val DEFAULT_MOOC_BASE = "https://mooc1.chaoxing.com"
    const val DEFAULT_MOOC2_BASE = "https://mooc2-ans.chaoxing.com"
    const val DEFAULT_MOOC1_FALLBACK_BASE = "https://mooc1-2.chaoxing.com"
    const val DEFAULT_NOTICE_BASE = "https://notice.chaoxing.com"
    const val DEFAULT_REFER_URL = "https://i.chaoxing.com"
    const val DEFAULT_WEB_LOGIN_URL = "https://passport2.chaoxing.com/login?refer=https%3A%2F%2Fi.chaoxing.com"

    private const val CHAOXING_COOKIE_DOMAIN = "chaoxing.com"
    private const val NOTICE_REFERER_URL = "https://notice.chaoxing.com/pc/notice/myNotice"
    private const val MOBILE_LEARN_REFERER_URL = "https://mobilelearn.chaoxing.com/"
    private const val MAX_COURSES_PER_SYNC = 16
    private const val MAX_CONCURRENT_WORK_REQUESTS = 3
    private const val MAX_NOTICE_PAGES = 5

    private const val ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9"
    private const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val LOGIN_HTML_MARKERS = listOf(
      "fanyalogin",
      "passport2.chaoxing.com/login",
      "用户登录",
      "账号登录",
      "请先登录",
      "登录超时",
      "name=\"uname\"",
    )

    private val SECURITY_CHALLENGE_MARKERS = listOf(
      "安全验证",
      "滑动验证",
      "人机验证",
      "图形验证码",
      "验证码",
      "风控",
      "cx_captcha",
      "captcha",
      "validate",
    )

    private val SESSION_EXPIRED_KEYWORDS = listOf(
      "登录",
      "过期",
      "失效",
      "超时",
      "unauthorized",
      "session",
      "cookie",
      "token",
    )
  }
}
