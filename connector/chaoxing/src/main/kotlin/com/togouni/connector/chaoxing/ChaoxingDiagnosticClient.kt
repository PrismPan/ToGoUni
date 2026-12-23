package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingTodoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Pure read-only, strictly sanitized V1.6 protocol diagnostic client for Chaoxing.
 * Probes school fid/app entry, library seat entry, homework detail DOM/sub-routes,
 * classroom sign-in active lists, and course chapter/material endpoints using ONLY HTTP GET.
 * Never mutates server state and never leaks cookies, tokens, phone numbers, or personal info.
 */
class ChaoxingDiagnosticClient(
  private val httpClient: OkHttpClient,
  private val cookieStore: PersistentCookieStore,
  private val vault: SecureVault,
  iBase: String = DEFAULT_I_BASE,
  passportBase: String = ChaoxingClient.DEFAULT_PASSPORT_BASE,
  moocApiBase: String = ChaoxingClient.DEFAULT_MOOC_API_BASE,
  mooc2Base: String = ChaoxingClient.DEFAULT_MOOC2_BASE,
  officeBase: String = DEFAULT_OFFICE_BASE,
  mobileLearnBase: String = DEFAULT_MOBILE_LEARN_BASE,
) {
  private val iRoot = iBase.trimEnd('/')
  private val passportRoot = passportBase.trimEnd('/')
  private val moocApiRoot = moocApiBase.trimEnd('/')
  private val mooc2Root = mooc2Base.trimEnd('/')
  private val officeRoot = officeBase.trimEnd('/')
  private val mobileLearnRoot = mobileLearnBase.trimEnd('/')

  // Non-redirecting shallow client so HTTP->HTTP cleartext redirects (UnknownServiceException)
  // can be safely upgraded to HTTPS without loosening network_security_config.
  private val noRedirectClient: OkHttpClient = httpClient.newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  private data class CourseTarget(
    val courseId: String,
    val clazzId: String,
    val cpi: String,
    val source: String,
  )

  suspend fun diagnoseV16Endpoints(
    courses: List<ChaoxingCourse>,
    todos: List<ChaoxingTodoItem>,
  ): Result<String> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionLoaded()
      val hasAuth = hasInMemoryAuthCookie()
      val targets = resolveCourseTargets(courses, todos)
      val sb = StringBuilder()
      sb.appendLine("=== ToGoUni 学习通 V1.6 只读脱敏协议诊断 (R7) ===")
      sb.appendLine(
        "sessionCookies=${if (hasAuth) "present" else "missing"} | " +
          "cachedCourses=${courses.size} (withClazz=${courses.count { it.clazzId.isNotBlank() }}) | " +
          "cachedTodos=${todos.size} | resolvedTargets=${targets.size}",
      )
      if (!hasAuth) {
        sb.appendLine("提示：当前未检测到学习通登录凭证，请先登录后再执行只读诊断。")
        return@runSuspendCatching sanitizeDiagnostic(sb.toString().trim())
      }

      // 1. Account Fid & School App List (using real /base/cacheUserOrg & /base/app discovered in R2)
      sb.appendLine("-- 1. 机构信息与应用入口（图书馆 deptIdEnc 线索） --")
      var discoveredFid = ""
      var discoveredFidEnc = ""
      var discoveredDeptIdEnc = ""

      val baseProbe = probeGetSafeHttps("$iRoot/base", referer = "$iRoot/")
      sb.appendLine(formatProbeLine("空间首页 /base", baseProbe) { body ->
        discoveredFid = extractFid(body).ifBlank { discoveredFid }
        discoveredFidEnc = extractJsOrParamToken(body, "fidEnc").ifBlank { discoveredFidEnc }
        discoveredDeptIdEnc = extractJsOrParamToken(body, "deptIdEnc").ifBlank { discoveredDeptIdEnc }
        "fid=${discoveredFid.ifBlank { "?" }} | hasFidEnc=${discoveredFidEnc.isNotBlank()} | hasDeptIdEnc=${discoveredDeptIdEnc.isNotBlank()}"
      })

      val orgProbe = probeGetSafeHttps("$iRoot/base/cacheUserOrg", referer = "$iRoot/base")
      sb.appendLine(formatProbeLine("机构缓存 /base/cacheUserOrg", orgProbe) { body ->
        if (discoveredFid.isBlank()) discoveredFid = extractFid(body)
        if (discoveredFidEnc.isBlank()) discoveredFidEnc = extractJsOrParamToken(body, "fidEnc")
        if (discoveredDeptIdEnc.isBlank()) discoveredDeptIdEnc = extractJsOrParamToken(body, "deptIdEnc")
        val encHints = extractEncKeyNames(body)
        summarizeGenericJson(body, listKeys = listOf("orgList", "list", "data", "schools")) +
          " | hasFidEnc=${discoveredFidEnc.isNotBlank()} | hasDeptIdEnc=${discoveredDeptIdEnc.isNotBlank()}" +
          if (encHints.isNotEmpty()) " | encKeys=[${encHints.joinToString(",")}]" else ""
      })

      val appProbe = probeGetSafeHttps("$iRoot/base/app", referer = "$iRoot/base")
      sb.appendLine(formatProbeLine("空间应用 /base/app", appProbe) { body ->
        if (discoveredDeptIdEnc.isBlank()) discoveredDeptIdEnc = extractJsOrParamToken(body, "deptIdEnc")
        if (discoveredFidEnc.isBlank()) discoveredFidEnc = extractJsOrParamToken(body, "fidEnc")
        val seatHints = extractSeatUrlHints(body)
        val appNames = extractSeatLikeAppTitles(body)
        "title=[${extractHtmlTitle(body)}] | hasFidEnc=${discoveredFidEnc.isNotBlank()} | hasDeptIdEnc=${discoveredDeptIdEnc.isNotBlank()} | seatHints=${seatHints.size}" +
          (if (seatHints.isNotEmpty()) " [${seatHints.take(4).joinToString(", ")}]" else "") +
          (if (appNames.isNotEmpty()) " | apps=[${appNames.take(6).joinToString(",")}]" else "")
      })

      // 2. Chaoxing Library Seatengine Read-Only Probes (Tiangong Library fidEnc + seatId)
      sb.appendLine("-- 2. 超星图书馆选座 seatengine（纯只读） --")
      val effectiveDeptIdEnc = discoveredDeptIdEnc.ifBlank { discoveredFidEnc }
        .ifBlank { ChaoxingLibraryClient.DEFAULT_TIANGONG_FID_ENC }
      val seatId = ChaoxingLibraryClient.DEFAULT_TIANGONG_SEAT_ID
      val seatIndexUrl = "$officeRoot/front/third/apps/seatengine/index?fidEnc=$effectiveDeptIdEnc&seatId=$seatId"
      val seatIndexProbe = probeGetSafeHttps(seatIndexUrl, referer = "$iRoot/")
      sb.appendLine(formatProbeLine("选座主页 /seatengine/index", seatIndexProbe) { body ->
        val apiHints = extractSeatApiPaths(body)
        val errMsg = extractSafeErrorMsg(seatIndexProbe.finalUrl, body)
        "title=[${extractHtmlTitle(body)}] | apiHints=${apiHints.size}" +
          (if (errMsg.isNotBlank()) " | msg=[$errMsg]" else "") +
          (if (apiHints.isNotEmpty()) " [${apiHints.take(6).joinToString(", ")}]" else "")
      })

      val roomListUrl = "$officeRoot/data/apps/seatengine/room/list?cpage=1&pageSize=20&deptIdEnc=$effectiveDeptIdEnc&seatId=$seatId"
      var firstRoomId = ""
      val roomListProbe = probeGetSafeHttps(roomListUrl, referer = seatIndexUrl)
      sb.appendLine(formatProbeLine("阅览室列表 /seatengine/room/list", roomListProbe) { body ->
        firstRoomId = extractFirstSeatRoomId(body)
        summarizeSeatRoomListJson(body)
      })

      val todayStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
      if (firstRoomId.isNotBlank()) {
        val selectUrl = "$officeRoot/front/third/apps/seatengine/select?id=$firstRoomId&day=$todayStr&backLevel=2&seatId=$seatId&fidEnc=$effectiveDeptIdEnc"
        var mainJsUrl = ""
        val selectProbe = probeGetSafeHttps(selectUrl, referer = seatIndexUrl)
        sb.appendLine(formatProbeLine("选座详情页 /seatengine/select", selectProbe) { body ->
          mainJsUrl = extractSeatMainScriptUrl(body, selectProbe.finalUrl)
          summarizeSeatSelectHtml(body)
        })

        if (mainJsUrl.isNotBlank() && isSafeChaoxingUrl(mainJsUrl)) {
          val mainJsProbe = probeGetSafeHttps(mainJsUrl, referer = selectUrl)
          sb.appendLine(formatProbeLine("选座脚本 main.js", mainJsProbe) { body ->
            summarizeSeatScriptJs(body)
          })
        }

        val engineGridProbe = probeGetSafeHttps(
          "$officeRoot/data/apps/seatengine/seatgrid/roomid?roomId=$firstRoomId&day=$todayStr&deptIdEnc=$effectiveDeptIdEnc&seatId=$seatId",
          referer = selectUrl,
        )
        sb.appendLine(formatProbeLine("座位布局 /seatengine/seatgrid(day)", engineGridProbe) { body ->
          summarizeGenericJson(body, listKeys = listOf("seatDatas", "seats", "list", "data"))
        })

        val usedSeatsProbe = probeGetSafeHttps(
          "$officeRoot/data/apps/seatengine/getusedseatnums?roomId=$firstRoomId&day=$todayStr&seatId=$seatId",
          referer = selectUrl,
        )
        sb.appendLine(formatProbeLine("已占座位 /seatengine/getusedseatnums", usedSeatsProbe) { body ->
          summarizeGenericJson(body, listKeys = listOf("seatDatas", "seatNums", "list", "data"))
        })

        val usedTimesProbe = probeGetSafeHttps(
          "$officeRoot/data/apps/seatengine/getusedtimes?roomId=$firstRoomId&day=$todayStr&seatId=$seatId",
          referer = selectUrl,
        )
        sb.appendLine(formatProbeLine("已占时段 /seatengine/getusedtimes", usedTimesProbe) { body ->
          summarizeGenericJson(body, listKeys = listOf("seatDatas", "usedTimes", "list", "data"))
        })
      }

      val reserveListProbe = probeGetSafeHttps(
        "$officeRoot/data/apps/seatengine/reservelist?cpage=1&pageSize=5&type=2&deptIdEnc=$effectiveDeptIdEnc&seatId=$seatId",
        referer = seatIndexUrl,
      )
      sb.appendLine(formatProbeLine("我的预约 /seatengine/reservelist", reserveListProbe) { body ->
        summarizeGenericJson(body, listKeys = listOf("reserveList", "list", "rows", "data"))
      })

      // 3. Homework Detail DOM & Form Contract Probe (pending + completed sample, strictly read-only)
      sb.appendLine("-- 3. 作业详情与提交表单探测（纯只读） --")
      val pendingTodo = todos.firstOrNull { it.isPending && isSafeChaoxingUrl(it.detailUrl) }
      val completedTodo = todos.firstOrNull { it.isCompleted && isSafeChaoxingUrl(it.detailUrl) }
      val probeList = listOfNotNull(
        pendingTodo?.let { "待交作业" to it },
        completedTodo?.takeIf { it.id != pendingTodo?.id }?.let { "已完成作业" to it },
      ).ifEmpty {
        listOfNotNull(todos.firstOrNull { isSafeChaoxingUrl(it.detailUrl) }?.let { "样本作业" to it })
      }
      if (probeList.isEmpty()) {
        sb.appendLine("• 暂无含 detailUrl 的已缓存作业，跳过作业详情探测")
      } else {
        probeList.forEach { (label, todo) ->
          val workProbe = probeGetSafeHttps(todo.detailUrl, referer = "$moocApiRoot/mooc-ans/work/stu-work")
          var discoveredWorkChildUrl = ""
          sb.appendLine(formatProbeLine("$label detailUrl", workProbe) { body ->
            discoveredWorkChildUrl = extractWorkSubUrl(body, workProbe.finalUrl, preferView = todo.isCompleted)
            summarizeWorkDetailHtml(body)
          })
          if (discoveredWorkChildUrl.isNotBlank() && isSafeChaoxingUrl(discoveredWorkChildUrl)) {
            val subWorkProbe = probeGetSafeHttps(discoveredWorkChildUrl, referer = workProbe.finalUrl)
            sb.appendLine(formatProbeLine("$label subWork", subWorkProbe) { body ->
              summarizeWorkDetailHtml(body)
            })
          }
        }
        // Also probe mooc2-ans work list for direct dowork/view URLs with enc & workAnswerId
        val workTarget = pendingTodo ?: completedTodo
        val targetCourse = targets.firstOrNull { it.courseId == workTarget?.courseId } ?: targets.firstOrNull()
        if (targetCourse != null) {
          val mooc2WorkListUrl = buildString {
            append("$mooc2Root/mooc2-ans/work/list?courseId=${targetCourse.courseId}&classId=${targetCourse.clazzId}&ut=s")
            if (targetCourse.cpi.isNotBlank()) append("&cpi=${targetCourse.cpi}")
          }
          val listProbe = probeGetSafeHttps(mooc2WorkListUrl, referer = "$mooc2Root/")
          var firstMooc2WorkUrl = ""
          sb.appendLine(formatProbeLine("mooc2作业列表 /work/list", listProbe) { body ->
            firstMooc2WorkUrl = extractWorkSubUrl(body, listProbe.finalUrl)
            summarizeWorkDetailHtml(body)
          })
          if (firstMooc2WorkUrl.isNotBlank() && isSafeChaoxingUrl(firstMooc2WorkUrl)) {
            val doWorkProbe = probeGetSafeHttps(firstMooc2WorkUrl, referer = listProbe.finalUrl)
            sb.appendLine(formatProbeLine("mooc2作业页 dowork/view", doWorkProbe) { body ->
              summarizeWorkDetailHtml(body)
            })
          }
        }
      }

      // 4. Sign-in / Classroom Activities Probe (strictly read-only; scan up to 6 courses + getPPTActiveInfo)
      sb.appendLine("-- 4. 课堂签到活动列表（纯只读） --")
      val primaryTarget = targets.firstOrNull()
      if (primaryTarget == null) {
        sb.appendLine("• 暂无含 courseId/classId 的课程或待办链接，跳过活动探测")
      } else {
        val fidParam = discoveredFid.ifBlank { "0" }
        val scanTargets = targets.take(6)
        var ongoingSampleActiveId = ""
        var fallbackSampleActiveId = ""
        scanTargets.forEachIndexed { idx, target ->
          val activeUrl = "$mobileLearnRoot/v2/apis/active/student/activelist?fid=$fidParam&courseId=${target.courseId}&classId=${target.clazzId}&showNotStartedActive=0"
          val activeProbe = probeGetSafeHttps(activeUrl, referer = "$mobileLearnRoot/")
          val inspected = inspectActiveListForDiag(activeProbe.body)
          if (ongoingSampleActiveId.isBlank() && inspected.ongoingSignActiveId.isNotBlank()) {
            ongoingSampleActiveId = inspected.ongoingSignActiveId
          }
          if (fallbackSampleActiveId.isBlank() && inspected.firstSignActiveId.isNotBlank()) {
            fallbackSampleActiveId = inspected.firstSignActiveId
          }
          if (idx == 0 || inspected.signCount > 0 || activeProbe.code != 200) {
            sb.appendLine(formatProbeLine("课程#${idx + 1}(${target.source}) activelist", activeProbe) { body ->
              summarizeActiveListJson(body)
            })
          }
        }
        val detailActiveId = ongoingSampleActiveId.ifBlank { fallbackSampleActiveId }
        if (detailActiveId.isNotBlank()) {
          val infoUrl = "$mobileLearnRoot/v2/apis/active/getPPTActiveInfo?activeId=$detailActiveId"
          val infoProbe = probeGetSafeHttps(infoUrl, referer = "$mobileLearnRoot/")
          sb.appendLine(formatProbeLine("签到配置 /getPPTActiveInfo", infoProbe) { body ->
            summarizeSignInDetailJson(body)
          })
        }
      }

      // 5. Course Chapters & Materials Probe (studentcourse web + enc-authenticated coursedata + mobile-UA gas/clazz)
      sb.appendLine("-- 5. 课程章节与资料（纯只读） --")
      if (primaryTarget == null) {
        sb.appendLine("• 暂无可用课程目标，跳过章节与资料探测")
      } else {
        var discoveredCourseEnc = ""
        val stuCourseUrl = buildString {
          append("$mooc2Root/mooc2-ans/mycourse/studentcourse?courseid=${primaryTarget.courseId}&clazzid=${primaryTarget.clazzId}&ut=s")
          if (primaryTarget.cpi.isNotBlank()) append("&cpi=${primaryTarget.cpi}")
        }
        val stuCourseProbe = probeGetSafeHttps(stuCourseUrl, referer = "$mooc2Root/")
        sb.appendLine(formatProbeLine("课程主页 /studentcourse", stuCourseProbe) { body ->
          discoveredCourseEnc = extractJsOrParamToken(body, "enc")
          summarizeStudentCourseHtml(body, hasEnc = discoveredCourseEnc.isNotBlank())
        })

        val clazzUrl = "$moocApiRoot/gas/clazz?id=${primaryTarget.clazzId}&fields=id,name,state,course.fields(id,name,knowledge.fields(id,name,indexOrder,parentnodeid,layer,label))&view=json"
        val clazzProbe = probeGetSafeHttps(clazzUrl, referer = "$moocApiRoot/", userAgent = MOBILE_APP_USER_AGENT)
        sb.appendLine(formatProbeLine("章节树 /gas/clazz(AppUA)", clazzProbe) { body ->
          summarizeClazzChapterJson(body)
        })

        val dataUrl = buildString {
          append("$mooc2Root/mooc2-ans/coursedata?courseid=${primaryTarget.courseId}&clazzid=${primaryTarget.clazzId}&ut=s")
          if (primaryTarget.cpi.isNotBlank()) append("&cpi=${primaryTarget.cpi}")
          if (discoveredCourseEnc.isNotBlank()) append("&enc=$discoveredCourseEnc")
        }
        val dataProbe = probeGetSafeHttps(dataUrl, referer = stuCourseUrl)
        sb.appendLine(formatProbeLine("课程资料 /coursedata", dataProbe) { body ->
          summarizeCourseDataHtml(body)
        })
      }

      sanitizeDiagnostic(sb.toString().trim())
    }
  }

  private fun resolveCourseTargets(
    courses: List<ChaoxingCourse>,
    todos: List<ChaoxingTodoItem>,
  ): List<CourseTarget> {
    val out = LinkedHashMap<String, CourseTarget>()
    for (c in courses) {
      if (c.courseId.isNotBlank() && c.clazzId.isNotBlank()) {
        out.putIfAbsent(
          "${c.courseId}_${c.clazzId}",
          CourseTarget(c.courseId.trim(), c.clazzId.trim(), c.cpi.trim(), source = "course"),
        )
      }
    }
    if (out.size < 6) {
      for (t in todos) {
        val url = t.detailUrl.trim().toHttpUrlOrNull() ?: continue
        val courseId = url.queryParameter("courseId").orEmpty()
          .ifBlank { url.queryParameter("courseid").orEmpty() }
          .ifBlank { t.courseId }
          .trim()
        val clazzId = url.queryParameter("classId").orEmpty()
          .ifBlank { url.queryParameter("clazzId").orEmpty() }
          .ifBlank { url.queryParameter("clazzid").orEmpty() }
          .trim()
        val cpi = url.queryParameter("cpi").orEmpty().trim()
        if (courseId.isNotBlank() && clazzId.isNotBlank()) {
          out.putIfAbsent(
            "${courseId}_${clazzId}",
            CourseTarget(courseId, clazzId, cpi, source = "todoUrl"),
          )
        }
        if (out.size >= 6) break
      }
    }
    return out.values.toList()
  }

  private data class ProbeOutcome(
    val code: Int,
    val finalUrl: String,
    val contentType: String,
    val body: String,
    val error: String? = null,
  )

  /**
   * Follows up to 4 redirects manually, automatically upgrading cleartext chaoxing.com HTTP
   * redirects to HTTPS so Android cleartext policy never aborts HTTPS-capable probes.
   */
  private suspend fun probeGetSafeHttps(
    startUrl: String,
    referer: String,
    userAgent: String = DEFAULT_USER_AGENT,
  ): ProbeOutcome {
    return runSuspendCatching {
      var currentUrl = startUrl
      var currentReferer = referer
      repeat(5) { hop ->
        val req = Request.Builder()
          .url(currentUrl)
          .header("User-Agent", userAgent)
          .header("Referer", currentReferer)
          .header("Accept", "application/json, text/html, text/plain, */*")
          .header("Accept-Language", "zh-CN,zh;q=0.9")
          .get()
          .build()
        noRedirectClient.newCall(req).awaitResponse().use { resp ->
          val code = resp.code
          val location = resp.header("Location").orEmpty().trim()
          if (code in 300..399 && location.isNotBlank() && hop < 4) {
            val resolved = resp.request.url.resolve(location)
            if (resolved != null) {
              val upgraded = if (resolved.scheme == "http" && resolved.host.endsWith("chaoxing.com", ignoreCase = true)) {
                resolved.newBuilder().scheme("https").build().toString()
              } else {
                resolved.toString()
              }
              currentReferer = currentUrl
              currentUrl = upgraded
              return@use
            }
          }
          val raw = resp.body?.string().orEmpty()
          return@runSuspendCatching ProbeOutcome(
            code = code,
            finalUrl = resp.request.url.toString(),
            contentType = resp.header("Content-Type").orEmpty().substringBefore(';').trim(),
            body = raw.take(MAX_BODY_INSPECT_CHARS),
          )
        }
      }
      ProbeOutcome(code = 302, finalUrl = currentUrl, contentType = "", body = "", error = "TooManyRedirects")
    }.getOrElse { err ->
      ProbeOutcome(
        code = -1,
        finalUrl = startUrl,
        contentType = "",
        body = "",
        error = err.javaClass.simpleName,
      )
    }
  }

  private fun formatProbeLine(
    label: String,
    outcome: ProbeOutcome,
    extra: (String) -> String,
  ): String {
    if (outcome.error != null) {
      return "[$label] ERR ${outcome.error}"
    }
    val safeUrl = sanitizeUrlStructure(outcome.finalUrl)
    val isLogin = isLoginRedirectOrHtml(outcome.finalUrl, outcome.body)
    if (outcome.code == 401 || outcome.code == 403 || isLogin) {
      return "[$label] HTTP ${outcome.code} | LOGIN_OR_AUTH_REQUIRED | url=$safeUrl"
    }
    val detail = runCatching { extra(outcome.body) }.getOrElse { "parseErr=${it.javaClass.simpleName}" }
    return "[$label] HTTP ${outcome.code} (${outcome.contentType.ifBlank { "unknown" }}, ${outcome.body.length}c) | url=$safeUrl | $detail"
  }

  private fun summarizeSeatRoomListJson(raw: String): String {
    val root = parseJsonObject(raw) ?: return "nonJson(htmlTitle=${extractHtmlTitle(raw)})"
    val keys = root.keys.take(8).joinToString(",")
    val ok = root["success"]?.let { (it as? JsonPrimitive)?.booleanOrNull }
    val code = root["code"]?.let { (it as? JsonPrimitive)?.intOrNull }
    val dataObj = root["data"] as? JsonObject
    val roomArr = (dataObj?.get("seatRoomList") as? JsonArray)
      ?: (dataObj?.get("list") as? JsonArray)
      ?: (root["data"] as? JsonArray)
    val sampleObj = roomArr?.firstOrNull() as? JsonObject
    val sampleKeys = sampleObj?.keys?.take(12)?.joinToString(",").orEmpty()
    val sampleRoom = sampleObj?.let { obj ->
      val firstLevel = obj.str("firstLevelName", "deptName", "campusName")
      val secondLevel = obj.str("secondLevelName", "roomName", "name")
      val cap = obj.str("capacity", "seatNum", "totalCount")
      listOf(firstLevel, secondLevel, if (cap.isNotBlank()) "cap=$cap" else "").filter { it.isNotBlank() }.joinToString("/")
    }.orEmpty()
    return "keys=[$keys] | ok=$ok code=$code | rooms=${roomArr?.size ?: -1}" +
      (if (sampleKeys.isNotBlank()) " | itemKeys=[$sampleKeys]" else "") +
      (if (sampleRoom.isNotBlank()) " | sample=[$sampleRoom]" else "")
  }

  private fun summarizeSeatSelectHtml(html: String): String {
    val title = extractHtmlTitle(html)
    val apiHints = extractSeatApiPaths(html)
    val looseRoutes = LOOSE_SEAT_ROUTE_REGEX.findAll(html)
      .map { it.value.trim('"', '\'') }
      .distinct()
      .take(12)
      .toList()
    val scripts = SCRIPT_SRC_REGEX.findAll(html)
      .mapNotNull { it.groupValues.getOrNull(1)?.substringBefore('?')?.substringAfterLast('/')?.trim() }
      .filter { it.isNotBlank() }
      .distinct()
      .take(10)
      .toList()
    val kwHits = listOf("seatDatas", "seatgrid", "getusedtimes", "seatNum", "seatList", "planUrl", "canvas")
      .filter { html.contains(it, ignoreCase = true) }
    val hasToken = extractJsOrParamToken(html, "token").isNotBlank() ||
      html.contains("token", ignoreCase = true)
    val hasCaptcha = html.contains("captcha", ignoreCase = true) ||
      html.contains("yidun", ignoreCase = true) ||
      html.contains("NECaptcha", ignoreCase = true)
    val seatCtx = kwHits.firstOrNull()?.let { kw ->
      val idx = html.indexOf(kw, ignoreCase = true)
      if (idx >= 0) {
        val snippet = html.substring(idx, minOf(html.length, idx + 96))
          .replace(Regex("""\s+"""), " ")
          .replace(Regex("""\d{4,}"""), "<n>")
        " | ctx=[$snippet]"
      } else ""
    }.orEmpty()
    val requireDeps = REQUIRE_CALL_REGEX.findAll(html)
      .mapNotNull { it.groupValues.getOrNull(1)?.replace(Regex("""\s+"""), " ")?.trim()?.take(160) }
      .distinct()
      .take(4)
      .toList()
    val ajaxUrls = AJAX_URL_REGEX.findAll(html)
      .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.take(80) }
      .distinct()
      .take(8)
      .toList()
    return "title=[$title] | hasToken=$hasToken | hasCaptcha=$hasCaptcha | kw=[${kwHits.joinToString(",")}] | apiHints=${apiHints.size}" +
      (if (requireDeps.isNotEmpty()) " | req=[${requireDeps.joinToString(" ; ")}]" else "") +
      (if (ajaxUrls.isNotEmpty()) " | ajax=[${ajaxUrls.joinToString(", ")}]" else "") +
      (if (looseRoutes.isNotEmpty()) " | routes=[${looseRoutes.joinToString(", ")}]" else "") +
      (if (scripts.isNotEmpty()) " | js=[${scripts.joinToString(", ")}]" else "") +
      seatCtx
  }

  private fun extractSeatMainScriptUrl(html: String, baseUrl: String): String {
    val base = baseUrl.toHttpUrlOrNull() ?: return ""
    val dataMain = DATA_MAIN_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    val candidates = buildList {
      if (dataMain.isNotBlank()) add(if (dataMain.endsWith(".js", ignoreCase = true)) dataMain else "$dataMain.js")
      SCRIPT_SRC_REGEX.findAll(html).forEach { m ->
        val src = m.groupValues.getOrNull(1)?.trim().orEmpty()
        if (src.contains("main.js", ignoreCase = true) || src.contains("seat", ignoreCase = true)) add(src)
      }
    }
    for (raw in candidates) {
      val resolved = base.resolve(raw)?.toString().orEmpty()
      if (resolved.isNotBlank() && isSafeChaoxingUrl(resolved)) return resolved
    }
    return ""
  }

  private fun summarizeSeatScriptJs(js: String): String {
    val apiPaths = (extractSeatApiPaths(js) + LOOSE_SEAT_ROUTE_REGEX.findAll(js).map { it.value.trim('"', '\'') }.toList())
      .distinct()
      .take(24)
    val paramKeys = listOf("roomId", "roomid", "seatId", "day", "startTime", "endTime", "seatNum", "deptIdEnc", "fidEnc", "pageToken", "token", "cpage", "type", "indexId")
      .filter { js.contains(it) }
    return "routes=${apiPaths.size} [${apiPaths.joinToString(", ")}] | params=[${paramKeys.joinToString(",")}]"
  }

  private fun summarizeGenericJson(raw: String, listKeys: List<String>): String {
    val root = parseJsonObject(raw) ?: return "nonJson(htmlTitle=${extractHtmlTitle(raw)})"
    val keys = root.keys.take(8).joinToString(",")
    val ok = root["success"]?.let { (it as? JsonPrimitive)?.booleanOrNull }
    val result = root["result"]?.let { (it as? JsonPrimitive)?.intOrNull }
    val code = root["code"]?.let { (it as? JsonPrimitive)?.intOrNull }
    val msg = if (ok == false) root.str("msg", "message").take(32) else ""
    val dataObj = root["data"] as? JsonObject
    val dataKeys = dataObj?.keys?.take(10)?.joinToString(",").orEmpty()
    var arr: JsonArray? = null
    for (k in listKeys) {
      arr = (dataObj?.get(k) as? JsonArray) ?: (root[k] as? JsonArray)
      if (arr != null) break
    }
    val itemKeys = (arr?.firstOrNull() as? JsonObject)?.keys?.take(10)?.joinToString(",").orEmpty()
    return "keys=[$keys] | ok=$ok result=$result code=$code | count=${arr?.size ?: -1}" +
      (if (msg.isNotBlank()) " | msg=[$msg]" else "") +
      (if (dataKeys.isNotBlank()) " | dataKeys=[$dataKeys]" else "") +
      (if (itemKeys.isNotBlank()) " | itemKeys=[$itemKeys]" else "")
  }

  private fun summarizeWorkDetailHtml(html: String): String {
    val title = extractHtmlTitle(html)
    val formCount = FORM_TAG_REGEX.findAll(html).count()
    val formActions = FORM_ACTION_REGEX.findAll(html)
      .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf(String::isNotBlank) }
      .map { sanitizeUrlStructure(it) }
      .distinct()
      .take(4)
      .toList()
    val textareaCount = TEXTAREA_TAG_REGEX.findAll(html).count()
    val hiddenNames = (HIDDEN_INPUT_NAME_REGEX.findAll(html) + HIDDEN_INPUT_NAME_REV_REGEX.findAll(html))
      .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf(String::isNotBlank) }
      .map { it.replace(Regex("""\d{5,}"""), "<qid>") }
      .distinct()
      .take(32)
      .toList()
    val answerFields = ANY_INPUT_NAME_OR_ID_REGEX.findAll(html)
      .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf(String::isNotBlank) }
      .filter { n ->
        n.contains("answer", ignoreCase = true) ||
          n.contains("type", ignoreCase = true) ||
          n.contains("check", ignoreCase = true) ||
          n.contains("wqbid", ignoreCase = true) ||
          n.contains("enc", ignoreCase = true)
      }
      .map { it.replace(Regex("""\d{5,}"""), "<qid>") }
      .distinct()
      .take(20)
      .toList()
    val radioCount = Regex("""(?i)<input[^>]+type\s*=\s*["']radio["']""").findAll(html).count()
    val checkCount = Regex("""(?i)<input[^>]+type\s*=\s*["']checkbox["']""").findAll(html).count()
    val questionCount = QUESTION_LI_REGEX.findAll(html).count()
    val hasUeditor = html.contains("ueditor", ignoreCase = true) || html.contains("UE.getEditor", ignoreCase = true)
    val hasSubmitAction = html.contains("addStudentWorkNew", ignoreCase = true) ||
      html.contains("saveWork", ignoreCase = true) ||
      html.contains("submitWork", ignoreCase = true)
    val attachCount = WORK_ATTACH_REGEX.findAll(html).count()
    val subRoutes = WORK_API_PATH_REGEX.findAll(html)
      .map { it.value.trim('"', '\'') }
      .distinct()
      .take(12)
      .toList()
    val iframeHints = IFRAME_SRC_REGEX.findAll(html)
      .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf(String::isNotBlank) }
      .map { sanitizeUrlStructure(it) }
      .distinct()
      .take(3)
      .toList()
    val singleQuesCount = Regex("""(?i)class\s*=\s*["'][^"']*\bsingleQuesId\b[^"']*["']""").findAll(html).count()
    val distinctAnswerQids = Regex("""(?i)name\s*=\s*["']answer(\d{5,})["']""")
      .findAll(html)
      .map { it.groupValues[1] }
      .distinct()
      .count()
    val answerTypes = Regex("""(?i)name\s*=\s*["']answertype\d+["'][^>]*value\s*=\s*["']([^"']{1,12})["']|value\s*=\s*["']([^"']{1,12})["'][^>]*name\s*=\s*["']answertype\d+["']""")
      .findAll(html)
      .map { it.groupValues[1].ifBlank { it.groupValues[2] }.trim() }
      .filter(String::isNotBlank)
      .distinct()
      .take(10)
      .toList()
    val hasCaptcha = html.contains("captcha", ignoreCase = true) ||
      html.contains("NECaptcha", ignoreCase = true) ||
      html.contains("yidun", ignoreCase = true)
    val imgMatches = Regex("""(?i)<img[^>]+(?:data-original|ori-src|data-src|_src|src)\s*=\s*["']([^"']+)["']""").findAll(html).toList()
    val imgCount = imgMatches.size
    val imgHosts = imgMatches
      .mapNotNull { m ->
        val raw = m.groupValues[1].trim()
        if (raw.startsWith("data:", ignoreCase = true)) return@mapNotNull null
        val normalized = if (raw.startsWith("//")) "https:$raw" else raw
        normalized.toHttpUrlOrNull()?.host?.lowercase()
      }
      .distinct()
      .take(6)
      .toList()
    val optClassHints = Regex("""(?i)<(?:div|ul|li|dl)[^>]+class\s*=\s*["']([^"']*(?:answer|option|choice|choose|select|stem|timu|zy_ul|letter)[^"']*)["']""")
      .findAll(html)
      .flatMap { it.groupValues[1].split(Regex("""\s+""")).asSequence() }
      .map { it.trim().replace(Regex("""\d{5,}"""), "<id>") }
      .filter { it.matches(Regex("""^[A-Za-z0-9_<>-]{2,36}$""")) }
      .distinct()
      .take(12)
      .toList()
    val domSkeleton = runCatching {
      val parsedDoc = org.jsoup.Jsoup.parse(html)
      val root = parsedDoc.selectFirst(".singleQuesId, .workWrap, form#form1, form")
      root?.children()
        ?.filterNot { it.tagName().lowercase() in setOf("input", "script", "style") }
        ?.take(8)
        ?.map { el ->
          val cls = el.classNames()
            .map { it.trim().replace(Regex("""\d{5,}"""), "<id>") }
            .filter { it.matches(Regex("""^[A-Za-z0-9_<>-]{1,32}$""")) }
            .take(3)
            .joinToString(".")
          val childTag = el.children().firstOrNull()?.let { c ->
            val cCls = c.classNames().firstOrNull()?.replace(Regex("""\d{5,}"""), "<id>").orEmpty()
            if (cCls.isNotBlank()) ">${c.tagName()}.$cCls" else ">${c.tagName()}"
          }.orEmpty()
          "${el.tagName()}${if (cls.isNotBlank()) ".$cls" else ""}($childTag#${el.children().size})"
        }
        .orEmpty()
    }.getOrDefault(emptyList())
    return "title=[$title] | forms=$formCount | radio=$radioCount | check=$checkCount | textareas=$textareaCount | qBlocks=$questionCount | singleQues=$singleQuesCount | answerQids=$distinctAnswerQids | imgs=$imgCount | ueditor=$hasUeditor | submitMarker=$hasSubmitAction | captcha=$hasCaptcha | attachHints=$attachCount" +
      (if (imgHosts.isNotEmpty()) " | imgHosts=[${imgHosts.joinToString(",")}]" else "") +
      (if (optClassHints.isNotEmpty()) " | optClasses=[${optClassHints.joinToString(",")}]" else "") +
      (if (domSkeleton.isNotEmpty()) " | domSkel=[${domSkeleton.joinToString(", ")}]" else "") +
      (if (answerTypes.isNotEmpty()) " | answerTypes=[${answerTypes.joinToString(",")}]" else "") +
      (if (formActions.isNotEmpty()) " | formActions=[${formActions.joinToString(", ")}]" else "") +
      " | hiddenKeys=[${hiddenNames.joinToString(",")}]" +
      (if (answerFields.isNotEmpty()) " | answerFields=[${answerFields.joinToString(",")}]" else "") +
      (if (subRoutes.isNotEmpty()) " | workRoutes=[${subRoutes.joinToString(", ")}]" else "") +
      (if (iframeHints.isNotEmpty()) " | iframes=[${iframeHints.joinToString(", ")}]" else "")
  }

  private fun extractWorkSubUrl(html: String, baseUrl: String, preferView: Boolean = false): String {
    val base = baseUrl.toHttpUrlOrNull() ?: return ""
    val cpPrefix = Regex("""(?i)_CP_\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.getOrNull(1)?.trim()
      ?.takeIf { it.startsWith("/") }
      ?: base.encodedPath.substringBefore("/work/", "").takeIf { it.startsWith("/") }
      ?: "/mooc-ans"

    fun resolveWorkPath(rawPath: String): String {
      val cleaned = rawPath.replace("&amp;", "&").trim()
      if (cleaned.isBlank()) return ""
      val candidate = when {
        cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true) || cleaned.startsWith("//") -> cleaned
        cleaned.startsWith("/work/") -> cpPrefix.trimEnd('/') + cleaned
        else -> cleaned
      }
      return base.resolve(candidate)?.toString().orEmpty()
    }

    val viewPattern = Regex("""["']((?:/mooc-?ans)?/work/phone/selectWorkQuestionYiPiYue\?[^"'\s<>]+)["']""", RegexOption.IGNORE_CASE)
    val doPattern = Regex("""["']((?:/mooc-?ans)?/work/phone/doHomeWork\?[^"'\s<>]+)["']""", RegexOption.IGNORE_CASE)
    val orderedPatterns = if (preferView) listOf(viewPattern, doPattern) else listOf(doPattern, viewPattern)
    for (pat in orderedPatterns) {
      pat.find(html)?.groupValues?.getOrNull(1)?.let { found ->
        resolveWorkPath(found).takeIf(String::isNotBlank)?.let { return it }
      }
    }

    val m = WORK_SUB_LINK_REGEX.find(html)
    if (m != null) {
      resolveWorkPath(m.groupValues.getOrNull(1).orEmpty()).takeIf(String::isNotBlank)?.let { return it }
    }
    val attrMatch = Regex("""(?i)(?:href|data-url)\s*=\s*["']((?:https?:)?/[^"'\s<>]*(?:dowork|doHomeWork|selectWorkQuestion|work/phone/do|work/view)[^"'\s<>]*)["']""")
      .find(html)
    if (attrMatch != null) {
      resolveWorkPath(attrMatch.groupValues.getOrNull(1).orEmpty()).takeIf(String::isNotBlank)?.let { return it }
    }
    return ""
  }

  private data class ActiveListDiagScan(
    val signCount: Int,
    val ongoingSignActiveId: String,
    val firstSignActiveId: String,
  )

  private fun inspectActiveListForDiag(raw: String): ActiveListDiagScan {
    val root = parseJsonObject(raw) ?: return ActiveListDiagScan(0, "", "")
    val dataObj = root["data"] as? JsonObject
    val activeArr = (dataObj?.get("activeList") as? JsonArray)
      ?: (root["activeList"] as? JsonArray)
      ?: return ActiveListDiagScan(0, "", "")
    var signCount = 0
    var ongoingId = ""
    var firstId = ""
    activeArr.forEach { el ->
      val obj = el as? JsonObject ?: return@forEach
      val aType = obj.str("activeType", "type")
      if (aType != "2") return@forEach
      signCount++
      val id = obj.str("id", "activeId")
      if (id.isNotBlank()) {
        if (firstId.isBlank()) firstId = id
        if (ongoingId.isBlank() && obj.str("status") == "1") ongoingId = id
      }
    }
    return ActiveListDiagScan(signCount, ongoingId, firstId)
  }

  private fun summarizeActiveListJson(raw: String): String {
    val root = parseJsonObject(raw) ?: return "nonJson"
    val result = root["result"]?.let { (it as? JsonPrimitive)?.intOrNull }
    val dataObj = root["data"] as? JsonObject
    val activeArr = (dataObj?.get("activeList") as? JsonArray)
      ?: (root["activeList"] as? JsonArray)
    val typeDist = LinkedHashMap<String, Int>()
    val otherIdDist = LinkedHashMap<String, Int>()
    val statusDist = LinkedHashMap<String, Int>()
    val signUserStatusDist = LinkedHashMap<String, Int>()
    val signKeySet = LinkedHashSet<String>()
    var ongoingSample = ""
    var endedSample = ""

    fun formatSignSample(obj: JsonObject): String {
      val extraFlags = listOf(
        "attendStatus",
        "signStatus",
        "ifSigned",
        "isSign",
        "isSigned",
        "stuSignStatus",
        "activeStatus",
        "isLook",
        "source",
      ).mapNotNull { k ->
        val v = obj.str(k)
        if (v.isNotBlank() && v.length <= 12) "$k=$v" else null
      }
      val hasUrl = if (obj.str("url", "appUrl").isNotBlank()) "Y" else "N"
      return buildString {
        append("st=").append(obj.str("status").ifBlank { "?" })
        append("/us=").append(obj.str("userStatus").ifBlank { "?" })
        append("/oid=").append(obj.str("otherId").ifBlank { "?" })
        append("/att=").append(obj.str("attendNum").ifBlank { "?" })
        append("/rel=").append(obj.str("releaseNum").ifBlank { "?" })
        append("/url=").append(hasUrl)
        if (extraFlags.isNotEmpty()) append("/flags={").append(extraFlags.joinToString(",")).append("}")
      }
    }

    activeArr?.forEach { el ->
      val obj = el as? JsonObject ?: return@forEach
      val aType = obj.str("activeType", "type").ifBlank { "?" }
      val otherId = obj.str("otherId").ifBlank { "?" }
      val st = obj.str("status").ifBlank { "?" }
      typeDist[aType] = (typeDist[aType] ?: 0) + 1
      otherIdDist[otherId] = (otherIdDist[otherId] ?: 0) + 1
      statusDist[st] = (statusDist[st] ?: 0) + 1
      if (aType == "2") {
        val us = obj.str("userStatus").ifBlank { "?" }
        signUserStatusDist[us] = (signUserStatusDist[us] ?: 0) + 1
        signKeySet.addAll(obj.keys)
        if (st == "1" && ongoingSample.isBlank()) {
          ongoingSample = formatSignSample(obj)
        } else if (st != "1" && endedSample.isBlank()) {
          endedSample = formatSignSample(obj)
        }
      }
    }
    val samples = listOf(ongoingSample, endedSample).filter(String::isNotBlank)
    return buildString {
      append("result=$result | total=${activeArr?.size ?: -1} | activeType=$typeDist | otherId=$otherIdDist | status=$statusDist")
      if (signUserStatusDist.isNotEmpty()) append(" | userStatus=$signUserStatusDist")
      if (signKeySet.isNotEmpty()) append(" | signKeys=[${signKeySet.joinToString(",")}]")
      if (samples.isNotEmpty()) append(" | signSamples=[${samples.joinToString("; ")}]")
    }
  }

  private fun summarizeSignInDetailJson(raw: String): String {
    val root = parseJsonObject(raw) ?: return "nonJson"
    val result = root["result"]?.let { (it as? JsonPrimitive)?.intOrNull }
    val dataObj = (root["data"] as? JsonObject) ?: root
    val safeKeys = dataObj.keys.joinToString(",")
    val flagKeys = listOf(
      "otherId",
      "status",
      "userStatus",
      "attendStatus",
      "signStatus",
      "ifSigned",
      "isSign",
      "ifopenAddress",
      "ifOpenAddress",
      "ifphoto",
      "ifPhoto",
      "ifNeedVCode",
      "openCheckFaceFlag",
      "openPreventCheatFlag",
      "isface",
      "isEwm",
      "ifrefreshewm",
      "locationRange",
      "locationrange",
      "attendNum",
      "releaseNum",
    )
    val flags = flagKeys.mapNotNull { k ->
      val v = dataObj.str(k)
      if (v.isNotBlank() && v.length <= 16) "$k=$v" else null
    }.toMutableList()
    val hasLocLatLng = dataObj.str("locationLatitude", "locationlatitude").isNotBlank() &&
      dataObj.str("locationLongitude", "locationlongitude").isNotBlank()
    val hasLocGdLatLng = dataObj.str("locationLatitude_gd", "locationlatitude_gd").isNotBlank() &&
      dataObj.str("locationLongitude_gd", "locationlongitude_gd").isNotBlank()
    val hasLocText = dataObj.str("locationText", "locationtext", "address").isNotBlank()
    flags += "hasLocLatLng=${if (hasLocLatLng) "Y" else "N"}"
    flags += "hasLocGdLatLng=${if (hasLocGdLatLng) "Y" else "N"}"
    flags += "hasLocText=${if (hasLocText) "Y" else "N"}"
    return buildString {
      append("result=$result | dataKeys=[$safeKeys]")
      if (flags.isNotEmpty()) append(" | flags={${flags.joinToString(",")}}")
    }
  }

  private fun summarizeClazzChapterJson(raw: String): String {
    val root = parseJsonObject(raw) ?: return "nonJson"
    val dataArr = root["data"] as? JsonArray
    val firstClazz = dataArr?.firstOrNull() as? JsonObject
    val courseObj = (firstClazz?.get("course") as? JsonObject)
      ?.get("data")?.let { (it as? JsonArray)?.firstOrNull() as? JsonObject }
    val knowledgeArr = (courseObj?.get("knowledge") as? JsonObject)?.get("data") as? JsonArray
    val sampleKeys = (knowledgeArr?.firstOrNull() as? JsonObject)?.keys?.take(10)?.joinToString(",").orEmpty()
    return "clazzCount=${dataArr?.size ?: -1} | chapters=${knowledgeArr?.size ?: -1}" +
      if (sampleKeys.isNotBlank()) " | nodeKeys=[$sampleKeys]" else ""
  }

  private fun summarizeStudentCourseHtml(html: String, hasEnc: Boolean): String {
    val title = extractHtmlTitle(html)
    val chapterNodes = CHAPTER_NODE_REGEX.findAll(html).count()
    val hasDataTab = html.contains("coursedata", ignoreCase = true)
    val hasWorkTab = html.contains("work/stu-work", ignoreCase = true) || html.contains("mooc2/work", ignoreCase = true)
    return "title=[$title] | hasEnc=$hasEnc | chapterNodes=$chapterNodes | hasDataTab=$hasDataTab | hasWorkTab=$hasWorkTab"
  }

  private fun summarizeCourseDataHtml(html: String): String {
    val title = extractHtmlTitle(html)
    val objectIdCount = COURSE_DATA_OBJECT_ID_REGEX.findAll(html).count()
    val fileCount = if (objectIdCount > 0) objectIdCount else COURSE_DATA_NAME_REGEX.findAll(html).count()
    val hasDownloadApi = html.contains("download", ignoreCase = true) || html.contains("objectid", ignoreCase = true)
    return "title=[$title] | dataItems=$fileCount | hasDownloadMarker=$hasDownloadApi"
  }

  private fun extractFirstSeatRoomId(raw: String): String {
    val root = parseJsonObject(raw) ?: return ""
    val dataObj = root["data"] as? JsonObject
    val roomArr = (dataObj?.get("seatRoomList") as? JsonArray)
      ?: (dataObj?.get("list") as? JsonArray)
      ?: (root["data"] as? JsonArray)
    val first = roomArr?.firstOrNull() as? JsonObject ?: return ""
    return first.str("id", "roomId")
  }

  private fun extractEncKeyNames(body: String): List<String> =
    ENC_KEY_NAME_REGEX.findAll(body)
      .mapNotNull { it.groupValues.getOrNull(1)?.trim() }
      .distinct()
      .take(8)
      .toList()

  private fun extractSeatLikeAppTitles(body: String): List<String> =
    SEAT_APP_TITLE_REGEX.findAll(body)
      .mapNotNull { it.groupValues.getOrNull(1)?.trim() }
      .distinct()
      .take(6)
      .toList()

  private fun extractFid(body: String): String {
    val m = FID_VALUE_REGEX.find(body) ?: return ""
    val v = m.groupValues.getOrNull(1)?.trim().orEmpty()
    return if (v.length in 1..6) v else ""
  }

  private fun extractJsOrParamToken(body: String, key: String): String {
    val inputRegex = Regex("""(?i)<input[^>]+(?:id|name)\s*=\s*["']$key["'][^>]+value\s*=\s*["']([A-Za-z0-9_-]{6,64})["']""")
    inputRegex.find(body)?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    val regex = Regex("""(?i)(?:\b$key\b\s*[:=]\s*["']?([A-Za-z0-9_-]{6,64})["']?|[?&]$key=([A-Za-z0-9_%-]{6,64}))""")
    val match = regex.find(body) ?: return ""
    return (match.groupValues.getOrNull(1)?.takeIf(String::isNotBlank)
      ?: match.groupValues.getOrNull(2).orEmpty()).trim()
  }

  private fun extractSafeErrorMsg(finalUrl: String, body: String): String {
    val fromQuery = finalUrl.toHttpUrlOrNull()?.queryParameter("msg")?.trim().orEmpty()
    if (fromQuery.isNotBlank()) return fromQuery.take(40)
    val title = extractHtmlTitle(body)
    return if (title.contains("错误") || title.contains("提示")) title else ""
  }

  private fun extractSeatUrlHints(body: String): List<String> =
    SEAT_URL_HINT_REGEX.findAll(body)
      .map { sanitizeUrlStructure(it.value) }
      .distinct()
      .take(6)
      .toList()

  private fun extractSeatApiPaths(body: String): List<String> =
    SEAT_API_PATH_REGEX.findAll(body)
      .map { it.value.trim('"', '\'') }
      .distinct()
      .take(12)
      .toList()

  private fun extractHtmlTitle(html: String): String {
    val m = HTML_TITLE_REGEX.find(html) ?: return ""
    return m.groupValues.getOrNull(1)?.replace(Regex("""\s+"""), " ")?.trim()?.take(32).orEmpty()
  }

  private fun isSafeChaoxingUrl(url: String): Boolean {
    val parsed = url.trim().toHttpUrlOrNull() ?: return false
    val host = parsed.host.lowercase()
    return host.endsWith("chaoxing.com") || host == "localhost" || host == "127.0.0.1"
  }

  private fun isLoginRedirectOrHtml(finalUrl: String, body: String): Boolean {
    val lowerUrl = finalUrl.lowercase()
    if (lowerUrl.contains("passport") && !lowerUrl.contains("accountmanage")) {
      return lowerUrl.contains("/fanyalogin") || lowerUrl.contains("/login")
    }
    val head = body.take(4096).lowercase()
    return head.contains("fanyalogin") || head.contains("name=\"uname\"") || head.contains("passport2.chaoxing.com/login")
  }

  private fun sanitizeUrlStructure(rawUrl: String): String {
    val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return sanitizeDiagnostic(rawUrl.take(80))
    val paramNames = parsed.queryParameterNames.take(8)
    val qPart = if (paramNames.isEmpty()) "" else "?" + paramNames.joinToString("&") { "$it=*" }
    return "${parsed.host}${parsed.encodedPath}$qPart"
  }

  private fun hasInMemoryAuthCookie(): Boolean =
    cookieStore.hasCookie("UID") || cookieStore.hasCookie("_uid") || cookieStore.hasCookie("vc3")

  private suspend fun ensureSessionLoaded() {
    if (!hasInMemoryAuthCookie()) {
      cookieStore.loadFromVault(vault, VaultKeys.CHAOXING_COOKIE_STORE)
    }
  }

  private fun parseJsonObject(raw: String): JsonObject? =
    runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

  private fun JsonObject.str(vararg keys: String): String {
    for (k in keys) {
      val prim = this[k] as? JsonPrimitive ?: continue
      val v = prim.contentOrNull?.trim().orEmpty()
      if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
    }
    return ""
  }

  companion object {
    const val DEFAULT_I_BASE = "https://i.chaoxing.com"
    const val DEFAULT_RESERVE_BASE = "https://reserve.chaoxing.com"
    const val DEFAULT_OFFICE_BASE = "https://office.chaoxing.com"
    const val DEFAULT_MOBILE_LEARN_BASE = "https://mobilelearn.chaoxing.com"

    private const val MAX_BODY_INSPECT_CHARS = 180_000
    private const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    private const val MOBILE_APP_USER_AGENT =
      "Dalvik/2.1.0 (Linux; U; Android 14; Pixel Build/UP1A.231005.007) com.chaoxing.mobile/ChaoXingStudy_3_6.1.4_android_phone_10817_249"

    private val FID_VALUE_REGEX = Regex("""(?i)["']?fid["']?\s*[:=]\s*["']?(\d{1,6})["']?""")
    private val HTML_TITLE_REGEX = Regex("""(?is)<title[^>]*>(.*?)</title>""")
    private val FORM_TAG_REGEX = Regex("""(?i)<form\b""")
    private val FORM_ACTION_REGEX = Regex("""(?i)<form[^>]+action\s*=\s*["']([^"']+)["']""")
    private val TEXTAREA_TAG_REGEX = Regex("""(?i)<textarea\b""")
    private val HIDDEN_INPUT_NAME_REGEX = Regex("""(?i)<input[^>]+type\s*=\s*["']hidden["'][^>]+name\s*=\s*["']([^"']+)["']""")
    private val HIDDEN_INPUT_NAME_REV_REGEX = Regex("""(?i)<input[^>]+name\s*=\s*["']([^"']+)["'][^>]+type\s*=\s*["']hidden["']""")
    private val ANY_INPUT_NAME_OR_ID_REGEX = Regex("""(?i)<(?:input|textarea)[^>]+(?:name|id)\s*=\s*["']([A-Za-z0-9_.-]{2,40})["']""")
    private val IFRAME_SRC_REGEX = Regex("""(?i)<iframe[^>]+src\s*=\s*["']([^"']+)["']""")
    private val QUESTION_LI_REGEX = Regex("""(?i)(?:questionLi|mark_item|TiMu|padBom50|Py_answer|titTxt|Zy_TItle)""")
    private val CHAPTER_NODE_REGEX = Regex("""(?i)(?:chapter_item|catalog_title|data-chapterid|knowledgeid)""")
    private val WORK_ATTACH_REGEX = Regex("""(?i)(?:download|objectid|attachment|attach)""")
    private val WORK_API_PATH_REGEX = Regex("""(?i)["'](?:/mooc-ans|/mooc2-ans)?/(?:work|mooc2/work)/[^"'?\s]{2,80}["']""")
    private val WORK_SUB_LINK_REGEX = Regex("""(?i)(?:href|url|action)\s*[:=]\s*["']([^"'<>]*(?:doHomeWork|selectWorkQuestion|work/phone/do|mooc2/work/dowork)[^"'<>]*)["']""")
    private val COURSE_DATA_OBJECT_ID_REGEX = Regex("""(?i)(?:data-objectid|"objectId"\s*:)""")
    private val COURSE_DATA_NAME_REGEX = Regex("""(?i)(?:class\s*=\s*["'][^"']*\b(?:dataName|fileName)\b|"fileName"\s*:)""")
    private val SEAT_URL_HINT_REGEX = Regex("""(?i)https?://[^\s"'<>]*(?:seat|library|reserve)[^\s"'<>]*""")
    private val SEAT_APP_TITLE_REGEX = Regex("""([\u4e00-\u9fa5]{0,8}(?:图书|座位|选座|预约|自习)[\u4e00-\u9fa5]{0,8})""")
    private val ENC_KEY_NAME_REGEX = Regex("""(?i)["']([A-Za-z0-9_]*enc[A-Za-z0-9_]*)["']\s*:""")
    private val SEAT_API_PATH_REGEX = Regex("""(?i)["']/(?:data|front)/(?:third/)?apps/seat(?:engine)?/[^"'?\s]{2,80}["']""")
    private val LOOSE_SEAT_ROUTE_REGEX = Regex("""(?i)["']/?(?:data|front|apps|seatengine|seat)/[A-Za-z0-9_./-]{3,80}["']""")
    private val SCRIPT_SRC_REGEX = Regex("""(?i)<script[^>]+src\s*=\s*["']([^"']+)["']""")
    private val DATA_MAIN_REGEX = Regex("""(?i)data-main\s*=\s*["']([^"']+)["']""")
    private val REQUIRE_CALL_REGEX = Regex("""(?is)require\s*\(\s*\[([^\]]{2,300})\]""")
    private val AJAX_URL_REGEX = Regex("""(?i)url\s*:\s*([^,\n\r}]{3,90})""")

    private val SENSITIVE_COOKIE_REGEX = Regex("""(?i)\b(UID|_uid|vc3|uf|_d|JSESSIONID|cookie|authorization)\s*=\s*[^;\s&"']+""")
    private val SENSITIVE_QUERY_REGEX = Regex("""(?i)\b(enc|token|cpi|puid|uid|fidEnc|deptIdEnc|sign|ticket|password|uname)\s*[:=]\s*["']?[^&\s"',;}\]]+["']?""")
    private val PHONE_REGEX = Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""")
    private val LONG_DIGIT_ID_REGEX = Regex("""(?<!\d)\d{9,}(?!\d)""")
    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

    fun sanitizeDiagnostic(raw: String): String = raw
      .replace(SENSITIVE_COOKIE_REGEX, "$1=<redacted>")
      .replace(SENSITIVE_QUERY_REGEX, "$1=<redacted>")
      .replace(EMAIL_REGEX, "<email>")
      .replace(PHONE_REGEX, "<phone>")
      .replace(LONG_DIGIT_ID_REGEX, "<id>")
  }
}
