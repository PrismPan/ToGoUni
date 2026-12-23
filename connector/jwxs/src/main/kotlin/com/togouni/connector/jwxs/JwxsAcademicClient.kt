package com.togouni.connector.jwxs

import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.JwxsCampusOption
import com.togouni.core.model.JwxsCourseSelectionItem
import com.togouni.core.model.JwxsEvaluationStatus
import com.togouni.core.model.JwxsFreeClassroom
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.JwxsPlanModule
import com.togouni.core.model.protocol.JwxsAcademicParser
import com.togouni.core.model.protocol.JwxsScheduleParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
data class JwxsSavedCredentials(
  val studentId: String,
  val password: String,
)

data class JwxsAcademicExpansionBundle(
  val grades: List<JwxsGradeItem> = emptyList(),
  val planModules: List<JwxsPlanModule> = emptyList(),
  val gradesFetched: Boolean = false,
  val planFetched: Boolean = false,
)

data class JwxsSelectionAndEvalBundle(
  val selections: List<JwxsCourseSelectionItem> = emptyList(),
  val evaluationStatus: JwxsEvaluationStatus = JwxsEvaluationStatus(),
)

internal class UrpHttpStatusException(val code: Int, val path: String, message: String) : IOException(message)

/**
 * Clean-room New URP academic extension client (`jwxs.tiangong.edu.cn`):
 * - Session-scoped `/index` sidebar route discovery
 * - Index-first dynamic `{token}` AJAX callback extraction with strict leaf-path filtering
 * - Isolated grades & curriculum plan completion (`planCompletion` prioritized over `schemeScores`)
 * - Free classroom queries with `/today` GET + sub-view discovery & non-blank param hygiene
 * - Read-only course selection/evaluation checks, Tink credential memory & deep sanitized diagnostics
 */
internal class JwxsAcademicClient(
  private val httpClient: OkHttpClient,
  private val vault: SecureVault?,
  private val normalizedBase: String,
  private val ensureSessionLoaded: suspend () -> Unit,
  private val persistCookies: suspend () -> Unit,
  private val isLoginRedirectOrForm: (String, String) -> Boolean,
) {
  private val json = Json { ignoreUnknownKeys = true; isLenient = true }

  @Volatile
  private var cachedMenuRoutes: List<JwxsAcademicParser.UrpMenuRoute>? = null

  private val freeClassroomClient = JwxsFreeClassroomClient(
    normalizedBase = normalizedBase,
    ensureSessionLoaded = ensureSessionLoaded,
    persistCookies = persistCookies,
    clearAllDiscoveryCaches = ::clearDiscoveryCache,
    discoverMenuRoutes = { discoverMenuRoutes(forceRefresh = false) },
    authedGet = ::authedGet,
    authedPost = ::authedPost,
    postOrGetQuery = ::postOrGetQuery,
    isExcludedAcademicSubpath = ::isExcludedAcademicSubpath,
  )

  fun clearDiscoveryCache() {
    cachedMenuRoutes = null
    freeClassroomClient.clearCache()
  }

  /** Discovers student exam-schedule routes from `/index` sidebar menu (e.g. `examPlan/index`). */
  suspend fun discoverExamPlanRoutes(): List<String> {
    val routes = discoverMenuRoutes(forceRefresh = false)
    return routes
      .filter { r ->
        val p = r.path
        val t = r.title
        p.contains("examPlan", ignoreCase = true) ||
          p.contains("examArrange", ignoreCase = true) ||
          t.contains("考试安排") ||
          t.contains("考试时间") ||
          (p.contains("examinationManagement", ignoreCase = true) &&
            !p.contains("cet", ignoreCase = true) &&
            !p.contains("score", ignoreCase = true) &&
            !p.contains("grade", ignoreCase = true))
      }
      .sortedByDescending { it.path.contains("examPlan", ignoreCase = true) }
      .map { it.path }
      .distinct()
  }

  fun getCachedFreeClassroomCatalog(): List<JwxsCampusOption> =
    freeClassroomClient.getCachedCatalog()

  fun getLastFreeClassroomNotice(): String = freeClassroomClient.getLastNotice()

  /** Silently prewarms `/freeClassroom/index` routes and official campus/building catalog. */
  suspend fun prewarmFreeClassroomCatalog(): Result<List<JwxsCampusOption>> =
    freeClassroomClient.prewarmCatalog()

  suspend fun saveRememberedCredentials(studentId: String, password: String) {
    val cleanId = studentId.trim()
    if (cleanId.isBlank() || password.isBlank()) return
    vault?.putString(VaultKeys.JWXS_SAVED_CREDENTIALS, json.encodeToString(JwxsSavedCredentials(cleanId, password)))
  }

  suspend fun loadRememberedCredentials(): JwxsSavedCredentials? {
    val raw = vault?.getString(VaultKeys.JWXS_SAVED_CREDENTIALS) ?: return null
    return runCatching { json.decodeFromString<JwxsSavedCredentials>(raw) }.getOrNull()
  }

  suspend fun clearRememberedCredentials() {
    vault?.remove(VaultKeys.JWXS_SAVED_CREDENTIALS)
  }

  /**
   * Fetches all passing + current-term (+ unpassed) course grades.
   * Discovers real tokenized callbacks from each module's `/index` HTML while excluding
   * non-list subitem/extension URLs so valid sessions never false-abort on secondary endpoints.
   */
  suspend fun fetchAllGrades(): Result<List<JwxsGradeItem>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionLoaded()
      val merged = LinkedHashMap<String, JwxsGradeItem>()
      var anyEndpointSucceeded = false
      var sawSessionExpired = false
      var lastErr: Throwable? = null

      val menuRoutes = discoverMenuRoutes()
      val sessionVerifiedByMenu = menuRoutes.isNotEmpty()
      val primaryIndexCandidates = LinkedHashSet<String>().apply {
        menuRoutes
          .map { it.path }
          .filter { p ->
            p.contains("allPassingScores", ignoreCase = true) ||
              p.contains("thisTermScores", ignoreCase = true) ||
              p.contains("unpassedScores", ignoreCase = true)
          }
          .forEach { add(it) }
        add("/student/integratedQuery/scoreQuery/allPassingScores/index")
        add("/student/integratedQuery/scoreQuery/thisTermScores/index")
      }

      val triedCallbacks = HashSet<String>()
      suspend fun fetchFromIndexPage(indexPath: String) {
        val pageRes = runSuspendCatching { authedGet(path = indexPath, referer = "/index", xhr = false) }
        val pageErr = pageRes.exceptionOrNull()
        if (pageErr is JwxsSessionExpiredException) {
          sawSessionExpired = true
          if (!sessionVerifiedByMenu && !anyEndpointSucceeded) {
            clearDiscoveryCache()
            throw pageErr
          }
          lastErr = pageErr
          return
        }
        val html = pageRes.getOrNull()
        if (html == null) {
          lastErr = pageErr
          return
        }

        val directParsed = JwxsAcademicParser.parseGradesPayload(html)
        if (directParsed.isNotEmpty()) {
          anyEndpointSucceeded = true
          directParsed.forEach { g -> putMergedGrade(merged, g) }
        }

        val indexHiddenParams = JwxsAcademicParser.extractHiddenInputValues(html)
        val dynamicUrls = JwxsAcademicParser.extractDynamicEndpointUrls(
          html = html,
          pathKeywords = listOf("callback", "data", "list", "search"),
          basePagePath = indexPath,
        ).filter { url -> isValidGradeCallbackUrl(url, indexPath) }

        for (cbUrl in dynamicUrls) {
          if (!triedCallbacks.add(cbUrl)) continue
          val cbRes = fetchGradeCallback(cbUrl, referer = indexPath, indexHiddenParams = indexHiddenParams)
          val cbErr = cbRes.exceptionOrNull()
          if (cbErr is JwxsSessionExpiredException) {
            sawSessionExpired = true
            lastErr = cbErr
            continue
          }
          val cbBody = cbRes.getOrNull()
          if (cbBody != null) {
            anyEndpointSucceeded = true
            JwxsAcademicParser.parseGradesPayload(cbBody).forEach { g ->
              putMergedGrade(merged, g)
            }
          } else {
            lastErr = cbErr
          }
        }
      }

      for (indexPath in primaryIndexCandidates) {
        fetchFromIndexPage(indexPath)
      }

      // Only fall back to schemeScores if primary passing/this-term sources yielded no grades
      if (merged.isEmpty()) {
        val schemePath = menuRoutes.firstOrNull { it.path.contains("schemeScores", ignoreCase = true) }?.path
          ?: "/student/integratedQuery/scoreQuery/schemeScores/index"
        fetchFromIndexPage(schemePath)
      }

      // Lowest-priority fallback for non-tokenized URP deployments & legacy mock tests
      if (merged.isEmpty()) {
        val legacyEndpoints = listOf(
          "/student/integratedQuery/scoreQuery/allPassingScores/callback" to "/student/integratedQuery/scoreQuery/allPassingScores/index",
          "/student/integratedQuery/scoreQuery/thisTermScores/data" to "/student/integratedQuery/scoreQuery/thisTermScores/index",
        )
        for ((ep, ref) in legacyEndpoints) {
          if (!triedCallbacks.add(ep)) continue
          val res = fetchGradeCallback(ep, referer = ref)
          val err = res.exceptionOrNull()
          if (err is JwxsSessionExpiredException) {
            sawSessionExpired = true
            lastErr = err
            continue
          }
          val body = res.getOrNull()
          if (body != null) {
            anyEndpointSucceeded = true
            JwxsAcademicParser.parseGradesPayload(body).forEach { g ->
              putMergedGrade(merged, g)
            }
          } else {
            lastErr = err
          }
        }
      }

      if (!anyEndpointSucceeded) {
        if (sawSessionExpired && !sessionVerifiedByMenu) {
          clearDiscoveryCache()
          throw JwxsSessionExpiredException()
        }
        val statusCode = (lastErr as? UrpHttpStatusException)?.code
        if (statusCode == 404) {
          throw IOException("未找到可用的教务成绩接口 (HTTP 404)，请在开发者模式下运行「URP 只读接口诊断」查看实际路由")
        }
        throw lastErr ?: IOException("成绩查询接口暂不可用")
      }
      persistCookies()
      merged.values.toList()
    }
  }

  /**
   * Fetches curriculum plan completion modules:
   * strictly prioritizes `planCompletion` routes (with real required/earned credits) before
   * falling back to `teachingPlan` or `schemeScores`, and ignores noise URLs like `notexists`.
   */
  suspend fun fetchPlanModules(): Result<List<JwxsPlanModule>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionLoaded()
      val menuRoutes = discoverMenuRoutes()
      val sessionVerifiedByMenu = menuRoutes.isNotEmpty()

      val candidates = LinkedHashSet<String>().apply {
        // Priority 1: true planCompletion pages
        menuRoutes
          .filter { it.path.contains("planCompletion", ignoreCase = true) || it.title.contains("方案完成") }
          .forEach { add(it.path) }
        add("/student/integratedQuery/planCompletion/index")
        // Priority 2: teachingPlan / programPlan / graduationAudit
        menuRoutes
          .filter {
            it.path.contains("teachingPlan", ignoreCase = true) ||
              it.path.contains("programPlan", ignoreCase = true) ||
              it.path.contains("graduation", ignoreCase = true)
          }
          .forEach { add(it.path) }
        add("/student/integratedQuery/teachingPlan/index")
        add("/student/rollManagement/programPlan/index")
        // Priority 3 (last resort): schemeScores
        menuRoutes
          .filter { it.path.contains("schemeScores", ignoreCase = true) || it.title.contains("方案成绩") }
          .forEach { add(it.path) }
        add("/student/integratedQuery/scoreQuery/schemeScores/index")
      }

      var anySucceeded = false
      var sawSessionExpired = false
      var lastErr: Throwable? = null
      val visitedSubUrls = HashSet<String>()

      for (path in candidates) {
        val res = runSuspendCatching { authedGet(path = path, referer = "/index", xhr = false) }
        val err = res.exceptionOrNull()
        if (err is JwxsSessionExpiredException) {
          sawSessionExpired = true
          if (!sessionVerifiedByMenu && !anySucceeded) {
            clearDiscoveryCache()
            throw err
          }
          lastErr = err
          continue
        }
        val body = res.getOrNull()
        if (body == null) {
          lastErr = err
          continue
        }
        anySucceeded = true
        val directParsed = JwxsAcademicParser.parsePlanModulesPayload(body)
        if (directParsed.isNotEmpty()) {
          persistCookies()
          return@runSuspendCatching directParsed
        }

        val subUrls = JwxsAcademicParser.extractDynamicEndpointUrls(
          html = body,
          pathKeywords = listOf("getPyfaIndex", "planCompletion", "schemeScores", "callback", "data", "tree", "list"),
          basePagePath = path,
        ).filter { sub ->
          sub != path &&
            !sub.endsWith("/index", ignoreCase = true) &&
            !isExcludedAcademicSubpath(sub)
        }.take(4)

        for (sub in subUrls) {
          if (!visitedSubUrls.add(sub)) continue
          val subRes = runSuspendCatching { authedGet(path = sub, referer = path, xhr = !sub.contains("Index", ignoreCase = true)) }
          val subErr = subRes.exceptionOrNull()
          if (subErr is JwxsSessionExpiredException) {
            sawSessionExpired = true
            lastErr = subErr
            continue
          }
          val subBody = subRes.getOrNull() ?: continue
          val subParsed = JwxsAcademicParser.parsePlanModulesPayload(subBody)
          if (subParsed.isNotEmpty()) {
            persistCookies()
            return@runSuspendCatching subParsed
          }
        }
      }

      if (!anySucceeded) {
        if (sawSessionExpired && !sessionVerifiedByMenu) {
          clearDiscoveryCache()
          throw JwxsSessionExpiredException()
        }
        val statusCode = (lastErr as? UrpHttpStatusException)?.code
        if (statusCode == 404) {
          throw IOException("当前教务系统未开放培养方案接口 (HTTP 404)")
        }
        if (lastErr != null) throw lastErr
      }
      if (anySucceeded) persistCookies()
      emptyList()
    }
  }

  /**
   * Queries free classrooms by week, dayOfWeek (1..7), periods, campus, and building filter.
   * Delegates to [JwxsFreeClassroomClient] for `/freeClassroom/index` discovery, serialized `/today`
   * rate-limit protection, and 12-minute bounded snapshot caching.
   */
  suspend fun queryFreeClassrooms(
    week: Int,
    dayOfWeek: Int,
    startPeriod: Int,
    endPeriod: Int,
    campusKeyword: String = "",
    buildingKeyword: String = "",
    forceRefresh: Boolean = false,
  ): Result<List<JwxsFreeClassroom>> = freeClassroomClient.queryFreeClassrooms(
    week = week,
    dayOfWeek = dayOfWeek,
    startPeriod = startPeriod,
    endPeriod = endPeriod,
    campusKeyword = campusKeyword,
    buildingKeyword = buildingKeyword,
    forceRefresh = forceRefresh,
  )

  /** P2 read-only course selection & pending teaching evaluation status check. */
  suspend fun fetchSelectionAndEvaluationReadOnly(): Result<JwxsSelectionAndEvalBundle> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionLoaded()
      val menuRoutes = discoverMenuRoutes()

      val selCandidates = LinkedHashSet<String>().apply {
        menuRoutes.filter { it.path.contains("courseSelectResult", ignoreCase = true) || it.title.contains("选课结果") }
          .forEach { add(it.path) }
        add("/student/courseSelect/courseSelectResult/index")
      }
      var selections = emptyList<JwxsCourseSelectionItem>()
      for (path in selCandidates) {
        val res = runSuspendCatching { authedGet(path, "/index", xhr = false) }
        if (res.exceptionOrNull() is JwxsSessionExpiredException) continue
        val body = res.getOrNull() ?: continue
        val ajax = JwxsAcademicParser.extractDynamicEndpointUrls(
          html = body,
          pathKeywords = listOf("callback", "data", "list", "selectResult"),
          basePagePath = path,
        ).firstOrNull { it != path && !it.endsWith("/index", ignoreCase = true) && !isExcludedAcademicSubpath(it) }
        if (ajax != null) {
          val ajaxBody = runSuspendCatching { authedGet(ajax, path, xhr = true) }.getOrNull()
          if (ajaxBody != null) selections = JwxsAcademicParser.parseCourseSelectionsPayload(ajaxBody)
        }
        if (selections.isEmpty()) {
          selections = JwxsAcademicParser.parseCourseSelectionsPayload(body)
        }
        if (selections.isNotEmpty()) break
      }

      val evalCandidates = menuRoutes
        .filter { it.path.contains("evaluation", ignoreCase = true) || it.title.contains("教学评估") || it.title.contains("评教") }
        .map { it.path }
      var evalStatus = JwxsEvaluationStatus()
      for (path in evalCandidates) {
        val res = runSuspendCatching { authedGet(path, "/index", xhr = false) }
        val body = res.getOrNull() ?: continue
        evalStatus = JwxsAcademicParser.parseEvaluationStatusPayload(body)
        if (evalStatus.totalCount == 0) {
          val ajax = JwxsAcademicParser.extractDynamicEndpointUrls(
            html = body,
            pathKeywords = listOf("callback", "data", "list", "evaluation"),
            basePagePath = path,
          ).firstOrNull { it != path && !it.endsWith("/index", ignoreCase = true) && !isExcludedAcademicSubpath(it) }
          if (ajax != null) {
            val ajaxBody = runSuspendCatching { authedGet(ajax, path, xhr = true) }.getOrNull()
            if (ajaxBody != null) evalStatus = JwxsAcademicParser.parseEvaluationStatusPayload(ajaxBody)
          }
        }
        if (evalStatus.totalCount > 0) break
      }

      persistCookies()
      JwxsSelectionAndEvalBundle(selections = selections, evaluationStatus = evalStatus)
    }
  }

  /**
   * Developer-mode strictly read-only, desensitized probe for Tiangong New URP V1.5 endpoints.
   * Discovers real `/index` student menu routes, probes tokenized grade callbacks + `freeClassroom/today`
   * (with parsed item counts & redirect/POST visibility), and strips all PII/cookies.
   */
  suspend fun diagnoseAcademicEndpoints(): Result<String> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionLoaded()
      val sb = StringBuilder()
      sb.appendLine("=== ToGoUni 天工大教务新 URP 只读脱敏诊断 ===")

      val menuRoutes = discoverMenuRoutes(forceRefresh = true)
      if (menuRoutes.isNotEmpty()) {
        sb.appendLine("-- /index 发现学生菜单路由 (${menuRoutes.size} 项) --")
        menuRoutes.forEach { r ->
          val title = r.title.ifBlank { "未命名" }
          sb.appendLine(sanitizeDiagnostic("• $title -> ${r.path}"))
        }
      } else {
        sb.appendLine("-- /index 未提取到 /student/ 菜单链接 --")
      }

      val endpoints = listOf(
        "考试安排页" to "/student/examinationManagement/examPlan/index",
        "全部及格成绩页" to "/student/integratedQuery/scoreQuery/allPassingScores/index",
        "本学期成绩页" to "/student/integratedQuery/scoreQuery/thisTermScores/index",
        "方案成绩页" to "/student/integratedQuery/scoreQuery/schemeScores/index",
        "培养方案完成页" to "/student/integratedQuery/planCompletion/index",
        "空教室查询页" to "/student/teachingResources/freeClassroom/index",
        "选课结果" to "/student/courseSelect/courseSelectResult/index",
      )
      sb.appendLine("-- 核心入口与动态回调探测 --")
      for ((label, path) in endpoints) {
        val req = Request.Builder()
          .url("$normalizedBase$path")
          .header("User-Agent", DEFAULT_USER_AGENT)
          .header("Referer", "$normalizedBase/index")
          .get()
          .build()
        val line = runSuspendCatching {
          httpClient.newCall(req).awaitResponse().use { resp ->
            val finalUrl = resp.request.url.toString()
            val body = resp.body?.string().orEmpty()
            val expired = resp.code == 401 || isLoginRedirectOrForm(finalUrl, body)
            if (expired) {
              "[$label] $path -> SESSION_EXPIRED (HTTP ${resp.code})"
            } else {
              val struct = JwxsAcademicParser.summarizePayloadStructure(body, basePagePath = path)
              val parsedHint = when {
                path.contains("examPlan") -> {
                  val exams = JwxsScheduleParser.parseExamSchedulePayload(body)
                  val sample = exams.take(2).joinToString("; ") { "${it.courseName} | time=${it.timeText} | place=${it.place}" }
                  " | parsedExams=${exams.size}${if (sample.isNotBlank()) " ($sample)" else ""}"
                }
                path.contains("planCompletion") -> {
                  val mods = JwxsAcademicParser.parsePlanModulesPayload(body)
                  val ids = mods.mapTo(HashSet()) { it.id }
                  val roots = mods.count { it.parentId.isBlank() || it.parentId == "0" || it.parentId == "-1" || it.parentId !in ids }
                  " | parsedPlan=${mods.size} (roots=$roots)"
                }
                path.contains("courseSelectResult") -> " | parsedSel=${JwxsAcademicParser.parseCourseSelectionsPayload(body).size}"
                path.contains("freeClassroom") -> {
                  val cat = JwxsAcademicParser.extractFreeClassroomCatalog(body)
                  val catStr = cat.joinToString("; ") { c ->
                    val blds = c.buildings.take(6).joinToString(",") { "${it.name}=${it.code}" }
                    "${c.code}:${c.name}[$blds]"
                  }
                  val allSuffix = freeClassroomClient.extractAllBuildingsPositionSuffix(body)
                  val northDict = freeClassroomClient.fetchCampusBuildingsFromDictionary("03", path)
                  val northDictStr = northDict.take(8).joinToString(",") { "${it.name}=${it.code}" }
                  val goIdx = body.indexOf("goDetail")
                  val goJs = if (goIdx >= 0) {
                    val start = (goIdx - 700).coerceAtLeast(0)
                    val end = (goIdx + 450).coerceAtMost(body.length)
                    body.substring(start, end).replace(Regex("""\s+"""), " ").trim()
                  } else {
                    ""
                  }
                  " | catalog=[$catStr] | allSuffix=[$allSuffix] | northDict=[$northDictStr] | goDetailJs=[$goJs]"
                }
                else -> ""
              }
              val baseLine = "[$label] $path -> HTTP ${resp.code} | $struct$parsedHint"
              if (resp.isSuccessful) {
                val cbKeywords = when {
                  path.contains("freeClassroom") -> listOf("today", "freeClassroom", "search", "query", "jasInfo", "data", "list", "callback")
                  path.contains("examPlan") -> listOf("detail", "callback", "data", "list", "examPlan", "query", "search")
                  else -> listOf("callback", "data", "list", "getPyfaIndex")
                }
                val cb = JwxsAcademicParser.extractDynamicEndpointUrls(
                  html = body,
                  pathKeywords = cbKeywords,
                  basePagePath = path,
                ).firstOrNull { candidate ->
                  val leaf = candidate.substringAfterLast('/')
                  candidate != path &&
                    !candidate.endsWith("/index", ignoreCase = true) &&
                    !isExcludedAcademicSubpath(candidate) &&
                    !leaf.equals("search", ignoreCase = true)
                }
                if (cb != null) {
                  val hiddenParams = if (path.contains("freeClassroom")) {
                    val cat = JwxsAcademicParser.extractFreeClassroomCatalog(body)
                    val north = cat.firstOrNull { it.name.contains("北区") } ?: cat.firstOrNull()
                    val northBlds = north?.buildings?.ifEmpty { freeClassroomClient.fetchCampusBuildingsFromDictionary(north.code, path) }.orEmpty()
                    val bld = northBlds.firstOrNull { it.name.contains("教学B") } ?: northBlds.firstOrNull()
                    linkedMapOf<String, String>().apply {
                      if (north != null && bld != null && bld.code.isNotBlank()) {
                        put("position", "${north.code}_${bld.code}")
                        put("xqm", north.name)
                      } else if (north != null) {
                        val suffix = freeClassroomClient.extractAllBuildingsPositionSuffix(body)
                        put("position", if (suffix.isNotBlank()) "${north.code}$suffix" else north.code)
                        put("xqm", north.name)
                      }
                    }
                  } else {
                    JwxsAcademicParser.extractHiddenInputValues(body)
                  }
                  val cbProbe = probeSingleCallback(
                    path = cb,
                    referer = path,
                    expectGrades = path.contains("scoreQuery"),
                    expectRooms = path.contains("freeClassroom"),
                    expectSelections = path.contains("courseSelectResult"),
                    expectExams = path.contains("examPlan"),
                    hiddenParams = hiddenParams,
                  )
                  "$baseLine\n   ↳ 动态回调 $cb -> $cbProbe"
                } else {
                  baseLine
                }
              } else {
                baseLine
              }
            }
          }
        }.getOrElse { err ->
          "[$label] $path -> ERR ${err.javaClass.simpleName}: ${err.message}"
        }
        sb.appendLine(sanitizeDiagnostic(line))
      }
      sb.toString().trim()
    }
  }

  private suspend fun discoverMenuRoutes(forceRefresh: Boolean = false): List<JwxsAcademicParser.UrpMenuRoute> {
    if (!forceRefresh) {
      cachedMenuRoutes?.let { return it }
    }
    val res = runSuspendCatching { authedGet(path = "/index", referer = "/index", xhr = false) }
    val err = res.exceptionOrNull()
    if (err is JwxsSessionExpiredException) {
      clearDiscoveryCache()
      throw err
    }
    val routes = res.getOrNull()?.let(JwxsAcademicParser::extractMenuRoutes).orEmpty()
    if (routes.isNotEmpty() || cachedMenuRoutes == null) {
      cachedMenuRoutes = routes
    }
    return routes
  }



  private suspend fun fetchGradeCallback(
    path: String,
    referer: String,
    indexHiddenParams: Map<String, String> = emptyMap(),
  ): Result<String> {
    var getRes = runSuspendCatching { authedGet(path = path, referer = referer, xhr = true) }
    var getErr = getRes.exceptionOrNull()
    var getBody = getRes.getOrNull()
    if (getBody != null && JwxsAcademicParser.parseGradesPayload(getBody).isNotEmpty()) {
      return Result.success(getBody)
    }

    // New URP `/allPassingScores/callback` & `/schemeScores/callback` compute asynchronously
    // after `/index` is loaded (`state=0`, `lnList=[]`). Poll GET briefly until ready.
    if (getBody != null && JwxsAcademicParser.isAsyncGradeCallbackPending(path, getBody)) {
      for (attempt in 1..MAX_ASYNC_GRADE_POLLS) {
        delay(ASYNC_GRADE_POLL_DELAY_MS)
        val pollRes = runSuspendCatching { authedGet(path = path, referer = referer, xhr = true) }
        val pollErr = pollRes.exceptionOrNull()
        if (pollErr is JwxsSessionExpiredException) return pollRes
        val pollBody = pollRes.getOrNull() ?: continue
        getRes = pollRes
        getErr = null
        getBody = pollBody
        if (JwxsAcademicParser.parseGradesPayload(pollBody).isNotEmpty()) {
          return Result.success(pollBody)
        }
        if (!JwxsAcademicParser.isAsyncGradeCallbackPending(path, pollBody)) {
          break
        }
      }
    }

    var fallbackStructured: Result<String>? = if (getBody != null && isStructuredPayload(getBody)) getRes else null
    if (getErr !is JwxsSessionExpiredException) {
      val postParamSets = buildList<Map<String, String>> {
        if (indexHiddenParams.isNotEmpty()) add(indexHiddenParams)
        add(emptyMap())
        add(indexHiddenParams + mapOf("pageNum" to "1", "pageSize" to "200"))
      }.distinct()
      for (params in postParamSets) {
        val postRes = runSuspendCatching { authedPost(path = path, referer = referer, params = params) }
        val postErr = postRes.exceptionOrNull()
        if ((postErr as? UrpHttpStatusException)?.code == 405) break
        val postBody = postRes.getOrNull() ?: continue
        if (JwxsAcademicParser.parseGradesPayload(postBody).isNotEmpty()) {
          return postRes
        }
        if (fallbackStructured == null && isStructuredPayload(postBody)) {
          fallbackStructured = postRes
        }
      }
    }
    return fallbackStructured ?: getRes
  }

  private suspend fun postOrGetQuery(
    path: String,
    referer: String,
    params: Map<String, String>,
  ): Result<String> {
    val postRes = runSuspendCatching { authedPost(path = path, referer = referer, params = params) }
    val postErr = postRes.exceptionOrNull()
    if (postRes.isSuccess || postErr is JwxsSessionExpiredException) return postRes
    val code = (postErr as? UrpHttpStatusException)?.code
    if (code == 400 || code == 405 || code == 500) {
      val urlBuilder = "$normalizedBase$path".toHttpUrlOrNull()?.newBuilder()
      if (urlBuilder != null) {
        params.forEach { (k, v) -> if (v.isNotBlank()) urlBuilder.addQueryParameter(k, v) }
        val fullPathWithQuery = urlBuilder.build().let { u ->
          u.encodedPath + (u.encodedQuery?.let { "?$it" }.orEmpty())
        }
        val getRes = runSuspendCatching { authedGet(path = fullPathWithQuery, referer = referer, xhr = true) }
        if (getRes.isSuccess || getRes.exceptionOrNull() is JwxsSessionExpiredException) return getRes
      }
    }
    return postRes
  }

  private suspend fun probeSingleCallback(
    path: String,
    referer: String,
    expectGrades: Boolean = false,
    expectRooms: Boolean = false,
    expectSelections: Boolean = false,
    expectExams: Boolean = false,
    hiddenParams: Map<String, String> = emptyMap(),
  ): String = runSuspendCatching {
    fun summarizeResponse(method: String, code: Int, finalUrl: String, body: String): String {
      if (code == 401 || isLoginRedirectOrForm(finalUrl, body)) {
        val redir = finalUrl.substringAfter(normalizedBase, finalUrl)
        return "$method SESSION_EXPIRED (HTTP $code, url=$redir)"
      }
      val parsed = when {
        expectGrades && code in 200..299 -> " | parsedGrades=${JwxsAcademicParser.parseGradesPayload(body).size}"
        expectRooms && code in 200..299 -> {
          val parsed = JwxsAcademicParser.parseFreeClassroomsPayload(body)
          val withSeats = parsed.count { it.seatCount > 0 }
          val sample = parsed.take(3).joinToString(",") { "${it.classroomName}:${it.seatCount}" }
          " | parsedRooms=${parsed.size} (withSeats=$withSeats; sample=$sample)"
        }
        expectSelections && code in 200..299 -> " | parsedSel=${JwxsAcademicParser.parseCourseSelectionsPayload(body).size}"
        expectExams && code in 200..299 -> " | parsedExams=${JwxsScheduleParser.parseExamSchedulePayload(body).size}"
        else -> ""
      }
      return "$method HTTP $code | ${JwxsAcademicParser.summarizePayloadStructure(body, basePagePath = path)}$parsed"
    }

    val effectivePath = if (expectExams && path.substringBefore('?').endsWith("/detail", ignoreCase = true) && !path.contains("start=")) {
      val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))
      val sep = if (path.contains('?')) '&' else '?'
      "$path${sep}start=${today.minusDays(90)}&end=${today.plusDays(180)}"
    } else {
      path
    }
    val getReq = Request.Builder()
      .url("$normalizedBase$effectivePath")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .apply { if (!expectRooms) header("X-Requested-With", "XMLHttpRequest") }
      .header("Referer", "$normalizedBase$referer")
      .get()
      .build()
    var (getCode, getFinalUrl, getBody) = httpClient.newCall(getReq).awaitResponse().use { resp ->
      Triple(resp.code, resp.request.url.toString(), resp.body?.string().orEmpty())
    }
    var methodLabel = "GET"
    var getParsedCount = when {
      expectGrades && getCode in 200..299 -> JwxsAcademicParser.parseGradesPayload(getBody).size
      expectRooms && getCode in 200..299 -> JwxsAcademicParser.parseFreeClassroomsPayload(getBody).size
      expectSelections && getCode in 200..299 -> JwxsAcademicParser.parseCourseSelectionsPayload(getBody).size
      expectExams && getCode in 200..299 -> JwxsScheduleParser.parseExamSchedulePayload(getBody).size
      else -> 1
    }
    if (expectGrades && getCode in 200..299 && getParsedCount == 0 && !isLoginRedirectOrForm(getFinalUrl, getBody) &&
      JwxsAcademicParser.isAsyncGradeCallbackPending(path, getBody)
    ) {
      for (attempt in 1..MAX_ASYNC_GRADE_POLLS) {
        delay(ASYNC_GRADE_POLL_DELAY_MS)
        val (pCode, pUrl, pBody) = httpClient.newCall(getReq).awaitResponse().use { resp ->
          Triple(resp.code, resp.request.url.toString(), resp.body?.string().orEmpty())
        }
        getCode = pCode
        getFinalUrl = pUrl
        getBody = pBody
        methodLabel = "GET(poll#$attempt)"
        if (pCode !in 200..299 || isLoginRedirectOrForm(pUrl, pBody)) break
        getParsedCount = JwxsAcademicParser.parseGradesPayload(pBody).size
        if (getParsedCount > 0 || !JwxsAcademicParser.isAsyncGradeCallbackPending(path, pBody)) break
      }
    }
    val getSummary = summarizeResponse(methodLabel, getCode, getFinalUrl, getBody)

    val shouldAlsoTryPost = getCode == 400 || getCode == 405 || getCode == 500 ||
      (getCode in 200..299 && (getBody.isBlank() || (expectGrades && getParsedCount == 0) || (expectRooms && getParsedCount == 0) || (expectExams && getParsedCount == 0)))
    if (shouldAlsoTryPost && !isLoginRedirectOrForm(getFinalUrl, getBody)) {
      if (expectRooms) delay(450L)
      val form = FormBody.Builder().apply {
        hiddenParams.forEach { (k, v) -> if (v.isNotBlank()) add(k, v) }
      }.build()
      val postReq = Request.Builder()
        .url("$normalizedBase$path")
        .header("User-Agent", DEFAULT_USER_AGENT)
        .apply { if (!expectRooms) header("X-Requested-With", "XMLHttpRequest") }
        .header("Referer", "$normalizedBase$referer")
        .post(form)
        .build()
      val (postCode, postFinalUrl, postBody) = httpClient.newCall(postReq).awaitResponse().use { resp ->
        Triple(resp.code, resp.request.url.toString(), resp.body?.string().orEmpty())
      }
      if (getCode !in 200..299 && postCode in 200..299 && !isLoginRedirectOrForm(postFinalUrl, postBody)) {
        return@runSuspendCatching summarizeResponse("POST", postCode, postFinalUrl, postBody)
      }
      val postSummary = if (expectRooms && postCode in 200..299 && !postBody.trimStart().startsWith("{") && !postBody.trimStart().startsWith("[")) {
        "POST HTTP $postCode (${postBody.length} chars) | parsedRooms=${JwxsAcademicParser.parseFreeClassroomsPayload(postBody).size}"
      } else {
        summarizeResponse("POST", postCode, postFinalUrl, postBody)
      }
      return@runSuspendCatching "$getSummary\n      ↳ 复测 $postSummary"
    }
    getSummary
  }.getOrElse { err -> "ERR ${err.javaClass.simpleName}" }

  private fun isStructuredPayload(body: String): Boolean {
    val trimmed = body.trimStart()
    return trimmed.startsWith("{") || trimmed.startsWith("[") || trimmed.contains("<table", ignoreCase = true)
  }

  private fun isValidGradeCallbackUrl(url: String, indexPath: String): Boolean {
    if (url == indexPath || url.endsWith("/index", ignoreCase = true)) return false
    if (isExcludedAcademicSubpath(url)) return false
    val leaf = url.substringAfterLast('/').substringBefore('?')
    return leaf.equals("callback", ignoreCase = true) ||
      leaf.equals("data", ignoreCase = true) ||
      leaf.equals("list", ignoreCase = true) ||
      leaf.equals("search", ignoreCase = true)
  }

  private fun isExcludedAcademicSubpath(path: String): Boolean =
    EXCLUDED_SUBPATH_TOKENS.any { path.contains(it, ignoreCase = true) }



  private fun putMergedGrade(merged: MutableMap<String, JwxsGradeItem>, item: JwxsGradeItem) {
    val primaryKey = "${item.termCode}_${item.courseCode.ifBlank { item.courseName }}"
    val existing = merged[primaryKey]
    if (existing == null) {
      merged[primaryKey] = item
    } else {
      merged[primaryKey] = existing.copy(
        termCode = existing.termCode.ifBlank { item.termCode },
        termName = existing.termName.ifBlank { item.termName },
        gpa = existing.gpa ?: item.gpa,
        regularScoreText = existing.regularScoreText.ifBlank { item.regularScoreText },
        finalScoreText = existing.finalScoreText.ifBlank { item.finalScoreText },
        courseProperty = existing.courseProperty.ifBlank { item.courseProperty },
      )
    }
  }



  private suspend fun authedGet(path: String, referer: String, xhr: Boolean = true): String {
    val builder = Request.Builder()
      .url("$normalizedBase$path")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$normalizedBase$referer")
      .get()
    if (xhr) {
      builder.header("X-Requested-With", "XMLHttpRequest")
    }
    return httpClient.newCall(builder.build()).awaitResponse().use { resp ->
      val finalUrl = resp.request.url.toString()
      val body = resp.body?.string().orEmpty()
      if (resp.code == 401 || isLoginRedirectOrForm(finalUrl, body)) throw JwxsSessionExpiredException()
      if (!resp.isSuccessful) {
        throw UrpHttpStatusException(resp.code, path, "教务接口请求失败 (HTTP ${resp.code})")
      }
      body
    }
  }



  private suspend fun authedPost(path: String, referer: String, params: Map<String, String>, xhr: Boolean = true): String {
    val form = FormBody.Builder().apply {
      params.forEach { (k, v) -> if (v.isNotBlank()) add(k, v) }
    }.build()
    val builder = Request.Builder()
      .url("$normalizedBase$path")
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", "$normalizedBase$referer")
      .post(form)
    if (xhr) {
      builder.header("X-Requested-With", "XMLHttpRequest")
    }
    return httpClient.newCall(builder.build()).awaitResponse().use { resp ->
      val finalUrl = resp.request.url.toString()
      val body = resp.body?.string().orEmpty()
      if (resp.code == 401 || isLoginRedirectOrForm(finalUrl, body)) throw JwxsSessionExpiredException()
      if (!resp.isSuccessful) {
        throw UrpHttpStatusException(resp.code, path, "教务接口请求失败 (HTTP ${resp.code})")
      }
      body
    }
  }



  private fun sanitizeDiagnostic(raw: String): String = raw
    .replace(Regex("""(?i)JSESSIONID=[^;\s]+"""), "JSESSIONID=<redacted>")
    .replace(Regex("""\b\d{9,}\b"""), "<id>")

  private companion object {
    const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 16; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val MAX_ASYNC_GRADE_POLLS = 5
    const val ASYNC_GRADE_POLL_DELAY_MS = 450L
    val EXCLUDED_SUBPATH_TOKENS = listOf(
      "subitemScore",
      "useScoreExtension",
      "ScoreDetail",
      "notexists",
      "fxcjIndex",
      "mxcjIndex",
      "warningInfo",
      "rollInfo",
      "rollChanges",
      "forcereset",
      "menu-recommend",
    )
  }
}
