package com.togouni.core.model.protocol

import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsCampusOption
import com.togouni.core.model.JwxsCourseSelectionItem
import com.togouni.core.model.JwxsEvaluationStatus
import com.togouni.core.model.JwxsFreeClassroom
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.JwxsPlanModule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Pure Kotlin defensive JSON/HTML parser for Tiangong University New URP academic extensions:
 * passing & current-term grades, curriculum plan completion, free classrooms, and read-only
 * course selection / teaching evaluation status. Zero Android or Jsoup dependencies.
 */
object JwxsAcademicParser {
  data class UrpMenuRoute(
    val title: String,
    val path: String,
  )

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  private val TABLE_REGEX = Regex("""<table\b[^>]*>(.*?)</table>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val ROW_REGEX = Regex("""<tr\b[^>]*>(.*?)</tr>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val CELL_REGEX = Regex("""<t[hd]\b[^>]*>(.*?)</t[hd]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val TAG_REGEX = Regex("""<[^>]+>""")
  private val ANCHOR_ROUTE_REGEX = Regex(
    """<a\b[^>]*href\s*=\s*["']([^"']*?/student/[^"'\s#]+)["'][^>]*>(.*?)</a>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
  )
  private val SCRIPT_BLOCK_REGEX = Regex("""<script\b[^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val SCRIPT_SRC_REGEX = Regex("""<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
  private val SCRIPT_PATH_REGEX = Regex(
    """["']((?:https?://[^/"'\s]+)?/(?:student|ajax)/[A-Za-z0-9_./?&=%-]+)["']""",
    RegexOption.IGNORE_CASE,
  )
  private val JS_AJAX_URL_REGEX = Regex(
    """(?:\burl\s*[:=]\s*|\$\.(?:ajax|post|get|getJSON)\s*\(\s*|\.load\s*\(\s*|location\.href\s*=\s*)["']([^"'\s#+${'$'}]+)["']""",
    RegexOption.IGNORE_CASE,
  )
  private val ATTR_URL_REGEX = Regex(
    """(?:<(?:form|iframe)\b[^>]*\b(?:action|src)\s*=\s*|\bdata-url\s*=\s*)["']([^"'\s#]+)["']""",
    RegexOption.IGNORE_CASE,
  )
  private val FORM_FIELD_NAME_REGEX = Regex(
    """<(?:input|select)\b[^>]*\b(?:name|id)\s*=\s*["']([A-Za-z0-9_.-]+)["']""",
    RegexOption.IGNORE_CASE,
  )
  private val HIDDEN_INPUT_TAG_REGEX = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
  private val ATTR_NAME_REGEX = Regex("""\bname\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
  private val ATTR_VALUE_REGEX = Regex("""\bvalue\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
  private val ATTR_TYPE_REGEX = Regex("""\btype\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
  private val DATA_ATTR_PAIR_REGEX = Regex("""\b(data-[a-zA-Z0-9_-]+)\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
  private val TAG_WITH_CLASS_REGEX = Regex(
    """<(div|li|tr|td|span|a|section|article|button|ul)\b[^>]*\bclass\s*=\s*["']([^"']+)["']""",
    RegexOption.IGNORE_CASE,
  )
  private val SCRIPT_VAR_ASSIGN_REGEX = Regex(
    """(?:var|let|const)?\s*([A-Za-z_$][A-Za-z0-9_$]*)\s*=\s*([\[{])""",
  )
  private val SCRIPT_PUSH_OBJ_REGEX = Regex("""\.push\s*\(\s*\{""")
  private val SCRIPT_INDEX_OBJ_REGEX = Regex("""\]\s*=\s*\{""")
  private val SCRIPT_QUOTED_JSON_REGEX = Regex("""=\s*(['"])\s*([\[{])""")
  private val URP_TODAY_SEC_REGEX = Regex("""var\s+sec\s*=\s*parseInt\s*\(\s*['"](\d{1,2})['"]\s*\)""")
  private val URP_TODAY_ESEC_REGEX = Regex("""var\s+esec\s*=\s*parseInt\s*\(\s*['"](\d{1,2})['"]\s*\)""")
  private val URP_TODAY_JSM_REGEX = Regex("""var\s+jsm\s*=\s*["']([^"'\s]{2,28})["']""")
  private val URP_TODAY_TBODY_RESET_REGEX = Regex("""\btbody\s*=\s*["']{2}""")
  private val URP_TODAY_PERIOD_ID_REGEX = Regex("""\$\(\s*['"]#(\d{1,2})['"]\s*\)|第\s*(\d{1,2})\s*节""")
  private val URP_TODAY_XQLIST_REGEX = Regex("""var\s+xqList\s*=\s*(['"])(.*?)\1""", RegexOption.DOT_MATCHES_ALL)
  private val URP_TODAY_BUILDINGS_REGEX = Regex("""var\s+buildings\s*=\s*(['"])(.*?)\1""", RegexOption.DOT_MATCHES_ALL)
  private val URP_TODAY_DEFAULT_XQH_REGEX = Regex("""var\s+xqh\s*=\s*['"]([^'"]+)['"]""")
  private val SCRIPT_JSON_PARSE_REGEX = Regex(
    """JSON\.parse\s*\(\s*(['"])(.*?)\1\s*\)""",
    setOf(RegexOption.DOT_MATCHES_ALL),
  )
  private val ONCLICK_PATH_REGEX = Regex(
    """onclick\s*=\s*["'][^"']*?((?:/student/|/ajax/)[A-Za-z0-9_./?&=%-]+)""",
    RegexOption.IGNORE_CASE,
  )
  private val OPTION_REGEX = Regex(
    """<option\b[^>]*value\s*=\s*["']([^"']*)["'][^>]*>(.*?)</option>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
  )
  private val ZNODES_DECL_REGEX = Regex("""(?:var\s+|let\s+|const\s+)?zNodes\s*=\s*\[""", RegexOption.IGNORE_CASE)
  private val ZNODES_PUSH_REGEX = Regex("""zNodes\.push\s*\(\s*(\{.*?\})\s*\)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val STATIC_ASSET_REGEX = Regex("""\.(?:js|css|png|jpe?g|gif|ico|svg|woff2?|ttf|map|html?)(?:\?.*)?$""", RegexOption.IGNORE_CASE)
  private val NAVBAR_NOISE_SEGMENTS = listOf(
    "viewingTheListOfTransferStudentsAnnouncement",
    "personalInfoUpdate",
    "/forcereset",
    "/menu-recommend",
    "/login",
    "/logout",
    "captcha",
  )
  private val SAFE_HIDDEN_PARAM_NAMES = setOf(
    "param",
    "zxjxjhh",
    "schoolCode",
    "schoolName",
    "showScoreDetail",
    "xqh",
    "jxlh",
    "xqm",
  )
  private val SAFE_DIAG_SCALAR_KEYS = setOf(
    "state",
    "code",
    "status",
    "flag",
    "success",
    "total",
    "count",
    "pageNum",
    "pageSize",
    "zxjxjhh",
  )

  /**
   * Extracts `/student/...` navigation links and titles from logged-in URP `/index` HTML.
   */
  fun extractMenuRoutes(html: String): List<UrpMenuRoute> {
    if (html.isBlank()) return emptyList()
    val byPath = LinkedHashMap<String, UrpMenuRoute>()
    for (match in ANCHOR_ROUTE_REGEX.findAll(html)) {
      val path = normalizeEndpointPath(match.groupValues[1], basePagePath = "", requireStudentOrAjax = true) ?: continue
      val title = cleanHtmlCell(match.groupValues[2])
      val existing = byPath[path]
      if (existing == null || (existing.title.isBlank() && title.isNotBlank())) {
        byPath[path] = UrpMenuRoute(title = title, path = path)
      }
    }
    return byPath.values.toList()
  }

  /**
   * Extracts dynamic AJAX/form endpoints (including tokenized `/student/...`, `/ajax/...`,
   * and relative paths like `search`/`query`/`jasInfo` resolved against [basePagePath]),
   * automatically filtering out static assets and URP global navbar announcement links.
   */
  fun extractDynamicEndpointUrls(
    html: String,
    pathKeywords: List<String> = emptyList(),
    basePagePath: String = "",
  ): List<String> {
    if (html.isBlank()) return emptyList()
    val found = LinkedHashSet<String>()
    val scriptBodies = SCRIPT_BLOCK_REGEX.findAll(html).map { it.groupValues[1] }.toList()
    val scriptText = if (scriptBodies.isNotEmpty()) scriptBodies.joinToString("\n") else html

    for (m in JS_AJAX_URL_REGEX.findAll(scriptText)) {
      normalizeEndpointPath(m.groupValues[1], basePagePath = basePagePath, requireStudentOrAjax = false)?.let { found += it }
    }
    for (m in ATTR_URL_REGEX.findAll(html)) {
      normalizeEndpointPath(m.groupValues[1], basePagePath = basePagePath, requireStudentOrAjax = false)?.let { found += it }
    }
    // Scan quoted `/student/...` & `/ajax/...` literals ONLY inside <script> blocks (never sidebar <a href>)
    for (body in scriptBodies) {
      for (m in SCRIPT_PATH_REGEX.findAll(body)) {
        normalizeEndpointPath(m.groupValues[1], basePagePath = basePagePath, requireStudentOrAjax = true)?.let { found += it }
      }
    }
    val candidates = found.filterNot { isNavbarNoisePath(it) }
    if (pathKeywords.isEmpty()) return candidates
    return candidates.filter { path ->
      pathKeywords.any { kw -> path.contains(kw, ignoreCase = true) }
    }
  }

  /** Extracts non-vendor `<script src>` filenames for read-only diagnostics. */
  fun extractCustomScriptSrcs(html: String): List<String> {
    if (html.isBlank()) return emptyList()
    val vendorTokens = listOf("jquery", "bootstrap", "ace", "layer", "ztree", "layui", "vue", "echarts", "moment", "select2", "chosen", "datepicker")
    return SCRIPT_SRC_REGEX.findAll(html)
      .map { it.groupValues[1].trim() }
      .filter { src ->
        src.isNotBlank() && vendorTokens.none { v -> src.contains(v, ignoreCase = true) }
      }
      .distinct()
      .take(8)
      .toList()
  }

  /** Extracts unique `<input>` / `<select>` `name` attributes from an URP HTML filter form. */
  fun extractFormFieldNames(html: String): List<String> {
    if (html.isBlank()) return emptyList()
    return FORM_FIELD_NAME_REGEX.findAll(html)
      .map { it.groupValues[1].trim() }
      .filter { it.isNotBlank() && !it.equals("tokenValue", ignoreCase = true) }
      .distinct()
      .take(20)
      .toList()
  }

  /**
   * Extracts same-module `<a href>` and `onclick` sub-routes matching [pathPrefix]
   * (e.g. `/student/teachingResources/freeClassroom/`), excluding `/index` and navbar noise.
   */
  fun extractModuleSubRoutes(html: String, pathPrefix: String): List<String> {
    if (html.isBlank() || pathPrefix.isBlank()) return emptyList()
    val found = LinkedHashSet<String>()
    val cleanPrefix = pathPrefix.trimEnd('/') + "/"
    for (m in ANCHOR_ROUTE_REGEX.findAll(html)) {
      val path = normalizeEndpointPath(m.groupValues[1], basePagePath = "", requireStudentOrAjax = true) ?: continue
      if (path.startsWith(cleanPrefix, ignoreCase = true) && !path.endsWith("/index", ignoreCase = true) && !isNavbarNoisePath(path)) {
        found += path
      }
    }
    for (m in ONCLICK_PATH_REGEX.findAll(html)) {
      val path = normalizeEndpointPath(m.groupValues[1], basePagePath = "", requireStudentOrAjax = true) ?: continue
      if (path.startsWith(cleanPrefix, ignoreCase = true) && !path.endsWith("/index", ignoreCase = true) && !isNavbarNoisePath(path)) {
        found += path
      }
    }
    return found.toList()
  }

  /**
   * Extracts non-sensitive hidden `<input>` defaults (e.g., `param`, `zxjxjhh`, `xqh`) from URP HTML.
   * Never extracts passwords, tokens, or user IDs.
   */
  fun extractHiddenInputValues(html: String): Map<String, String> {
    if (html.isBlank()) return emptyMap()
    val out = LinkedHashMap<String, String>()
    for (m in HIDDEN_INPUT_TAG_REGEX.findAll(html)) {
      val tag = m.value
      val type = ATTR_TYPE_REGEX.find(tag)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      if (type.isNotBlank() && !type.equals("hidden", ignoreCase = true)) continue
      val name = ATTR_NAME_REGEX.find(tag)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      if (name !in SAFE_HIDDEN_PARAM_NAMES) continue
      val value = ATTR_VALUE_REGEX.find(tag)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      if (value.isNotBlank()) {
        out.putIfAbsent(name, value)
      }
    }
    return out
  }

  fun extractFreeClassroomCatalog(html: String): List<JwxsCampusOption> =
    JwxsFreeClassroomParser.extractFreeClassroomCatalog(html)

  fun extractFreeClassroomIndexCatalog(html: String): Map<String, String> =
    JwxsFreeClassroomParser.extractFreeClassroomIndexCatalog(html)

  fun extractDefaultCampusName(html: String): String =
    JwxsFreeClassroomParser.extractDefaultCampusName(html)

  fun inspectUrpTodayPage(html: String): JwxsFreeClassroomParser.UrpTodayPageMeta =
    JwxsFreeClassroomParser.inspectUrpTodayPage(html)

  fun parseCodeDictionaryPayload(raw: String): Map<String, String> =
    JwxsFreeClassroomParser.parseCodeDictionaryPayload(raw)

  /**
   * Extracts `<option value="code">label</option>` pairs from URP filter pages (campus/building codes).
   */
  fun extractSelectOptions(html: String): Map<String, String> {
    if (html.isBlank()) return emptyMap()
    val out = LinkedHashMap<String, String>()
    for (m in OPTION_REGEX.findAll(html)) {
      val code = m.groupValues[1].trim()
      val label = cleanHtmlCell(m.groupValues[2])
      if (code.isNotBlank() && label.isNotBlank() && !label.contains("请选择") && !label.equals("全部")) {
        out.putIfAbsent(label, code)
      }
    }
    return out
  }

  private fun isNavbarNoisePath(path: String): Boolean =
    NAVBAR_NOISE_SEGMENTS.any { path.contains(it, ignoreCase = true) }

  private fun normalizeEndpointPath(
    raw: String,
    basePagePath: String,
    requireStudentOrAjax: Boolean,
  ): String? {
    var clean = raw.trim().replace("&amp;", "&").substringBefore('#').trim()
    if (clean.isBlank() || clean.startsWith("javascript:", ignoreCase = true) || clean.startsWith("mailto:", ignoreCase = true)) {
      return null
    }
    if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
      val slashIdx = clean.indexOf('/', startIndex = clean.indexOf("://") + 3)
      if (slashIdx < 0) return null
      clean = clean.substring(slashIdx)
    }
    if (!clean.startsWith("/")) {
      if (requireStudentOrAjax) return null
      val parentDir = basePagePath.substringBeforeLast('/', "")
      if (parentDir.isBlank()) return null
      val rel = clean.removePrefix("./")
      clean = "$parentDir/$rel"
    }
    if (clean.length <= 2 || STATIC_ASSET_REGEX.containsMatchIn(clean)) return null
    if (clean.endsWith("/") || clean.endsWith("=") || clean.endsWith("?")) return null
    if (requireStudentOrAjax && !clean.contains("/student/") && !clean.contains("/ajax/")) return null
    return clean
  }

  /**
   * Parses URP passing/all grades JSON (supports `lnList[].cjList[]`, `list[]`, `data[]`, or bare array).
   */
  fun parseGradesPayload(raw: String): List<JwxsGradeItem> {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return emptyList()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
      val items = LinkedHashMap<String, JwxsGradeItem>()
      collectGradeObjects(root, inheritedTermCode = "", inheritedTermName = "", out = items)
      if (items.isNotEmpty()) return JwxsAcademicAnalyzer.deduplicateAndNormalizeGrades(items.values.toList())
    }
    return JwxsAcademicAnalyzer.deduplicateAndNormalizeGrades(parseGradesHtmlTable(trimmed))
  }

  private fun collectGradeObjects(
    element: JsonElement,
    inheritedTermCode: String,
    inheritedTermName: String,
    out: MutableMap<String, JwxsGradeItem>,
  ) {
    when (element) {
      is JsonArray -> element.forEach { collectGradeObjects(it, inheritedTermCode, inheritedTermName, out) }
      is JsonObject -> {
        val idObj = element["id"] as? JsonObject
        val fullTermCandidate = idObj?.firstString("executiveEducationPlanNumber", "zxjxjhh").orEmpty()
          .ifBlank { element.firstString("zxjxjhh", "executiveEducationPlanNumber") }
          .ifBlank { inheritedTermCode }
        val academicYearCode = element.firstString("academicYearCode")
        val rawTermCode = element.firstString("termCode")
        val ownTermName = element.firstString("cjlx", "cjxqm", "zxjxjhm", "academicYearName", "termName", "xqm")
        val resolvedTermNameRaw = when {
          ownTermName.contains(Regex("""\d{4}""")) -> ownTermName
          inheritedTermName.contains(Regex("""\d{4}""")) -> inheritedTermName
          academicYearCode.isNotBlank() && ownTermName.isNotBlank() -> "$academicYearCode$ownTermName"
          else -> ownTermName.ifBlank { inheritedTermName }
        }
        val rawFallbackTermCode = when {
          fullTermCandidate.isNotBlank() -> fullTermCandidate
          academicYearCode.isNotBlank() && (rawTermCode == "1" || rawTermCode == "2") -> "$academicYearCode-$rawTermCode-1"
          rawTermCode.isNotBlank() -> rawTermCode
          else -> academicYearCode
        }
        val termCode = JwxsAcademicAnalyzer.canonicalizeTermCode(rawFallbackTermCode, resolvedTermNameRaw)
        val termName = JwxsAcademicAnalyzer.formatDisplayTermLabel(termCode, resolvedTermNameRaw)

        val nestedKeys = listOf("lnList", "cjList", "list", "data", "records", "rows", "pageData", "cjbList", "scoreList", "cjxxList", "passList", "lnCjList", "schemeList", "kccjList")
        var hadNestedArray = false
        for (key in nestedKeys) {
          val child = element[key]
          if (child is JsonArray || child is JsonObject) {
            hadNestedArray = true
            collectGradeObjects(child, termCode, termName, out)
          }
        }

        val courseName = element.firstString("courseName", "kcm", "coureName", "kcmc", "courseTitle")
        val scoreRaw = element.firstString("courseScore", "cj", "kccj", "score", "levelName", "gradeName", "cjlr", "xscj", "bfzcj", "zpcj", "cjxs")
        if (courseName.isNotBlank() && (scoreRaw.isNotBlank() || !hadNestedArray)) {
          val courseCode = idObj?.firstString("kch_zj", "courseNumber", "coureNumber", "kch").orEmpty()
            .ifBlank { element.firstString("kch_zj", "courseNumber", "kch", "coureNumber") }
          val credit = element.firstDouble("credit", "xf", "unit", "kcxf") ?: 0.0
          val scoreNumeric = scoreRaw.toDoubleOrNull()
            ?: element.firstDouble("cj", "kccj", "courseScore", "score", "xscj", "bfzcj", "zpcj")
            ?: JwxsAcademicAnalyzer.parseTextScoreToNumeric(scoreRaw)
          val inputStatusCode = element.firstString("inputStatusCode", "entryStatusCode")
          val inputStatusExplain = element.firstString("inputStatusExplain")
          val isUnpublished = scoreNumeric == null && (
            scoreRaw.isBlank() ||
              inputStatusCode == "01" ||
              inputStatusExplain.contains("未录入") ||
              inputStatusExplain.contains("尚未")
            )
          val gpa = if (isUnpublished) {
            null
          } else {
            element.firstDouble("gradePointScore", "gradePoint", "cjjd", "xfjd", "gp", "jd", "gpa")
              ?: scoreNumeric?.let(JwxsAcademicAnalyzer::scoreToStandardGpa)
          }
          val property = element.firstString("courseAttributeName", "coursePropertyName", "kcsxmc", "coursePropertiesName", "kcxz")
          val examType = element.firstString("examTypeName", "kslxmc", "examType")
          val retakeMarker = element.firstString("studyModeName", "xkfs", "notByReasonName", "retakeCourseMark", "retakeCourseModeExplain", "remark", "bz")
          val isRetake = retakeMarker.contains("重修") || retakeMarker.contains("补考") ||
            element.firstString("sfcb", "isRetake").equals("1")
          val regularScore = element.firstString("usualScore", "pscj", "regularScore")
          val finalScore = element.firstString("finalScore", "qmcj", "endScore")
          val examTime = element.firstString("examTime", "examtime", "kssj", "inputDate")
            .ifBlank { idObj?.firstString("examtime", "examTime", "startTime").orEmpty() }

          val effectiveScoreText = if (isUnpublished) {
            ""
          } else {
            scoreRaw.ifBlank { scoreNumeric?.let { "%.1f".format(it) }.orEmpty() }
          }
          val key = "${termCode}_${courseCode.ifBlank { courseName }}_${if (isRetake) "R" else "N"}_${examTime}"
          out[key] = JwxsGradeItem(
            id = key.hashCode().toUInt().toString(16),
            termCode = termCode,
            termName = termName.ifBlank { termCode },
            courseCode = courseCode,
            courseName = courseName,
            credit = credit,
            scoreText = effectiveScoreText,
            scoreNumeric = if (isUnpublished) null else scoreNumeric,
            gpa = gpa,
            courseProperty = property,
            examType = examType,
            isRetake = isRetake,
            regularScoreText = regularScore,
            finalScoreText = finalScore,
            examTime = examTime,
          )
        } else {
          // Walk arbitrary nested map/array containers (e.g. map-shaped lnList or custom URP keys)
          element.entries.forEach { (k, v) ->
            if (k !in nestedKeys && !k.equals("id", ignoreCase = true) && (v is JsonArray || v is JsonObject)) {
              val nextTerm = if (termCode.isBlank() && Regex("""^\d{4}-\d{4}-\d""").containsMatchIn(k)) k else termCode
              collectGradeObjects(v, nextTerm, termName, out)
            }
          }
        }
      }
      else -> Unit
    }
  }

  private fun parseGradesHtmlTable(html: String): List<JwxsGradeItem> {
    val rows = extractBestTableRows(html, listOf("课程名", "课程名称"), listOf("成绩", "总评", "分数")) ?: return emptyList()
    val header = rows.first()
    val nameCol = findHeaderCol(header, listOf("课程名称", "课程名"))
    val codeCol = findHeaderCol(header, listOf("课程号", "课程代码"))
    val creditCol = findHeaderCol(header, listOf("学分"))
    val scoreCol = findHeaderCol(header, listOf("成绩", "总评", "分数"))
    val gpaCol = findHeaderCol(header, listOf("绩点", "GPA"))
    val propCol = findHeaderCol(header, listOf("课程属性", "属性", "性质"))
    val termCol = findHeaderCol(header, listOf("学期", "学年"))

    return rows.drop(1).mapIndexedNotNull { idx, row ->
      val courseName = row.getOrNull(nameCol).orEmpty().trim()
      if (courseName.isBlank() || courseName.contains("暂无")) return@mapIndexedNotNull null
      val scoreText = row.getOrNull(scoreCol).orEmpty().trim()
      val scoreNum = scoreText.toDoubleOrNull() ?: JwxsAcademicAnalyzer.parseTextScoreToNumeric(scoreText)
      val gpa = row.getOrNull(gpaCol)?.trim()?.toDoubleOrNull() ?: scoreNum?.let(JwxsAcademicAnalyzer::scoreToStandardGpa)
      val term = row.getOrNull(termCol).orEmpty().trim()
      val code = row.getOrNull(codeCol).orEmpty().trim()
      JwxsGradeItem(
        id = "html_${term}_${code}_${courseName}_$idx".hashCode().toUInt().toString(16),
        termCode = term,
        termName = term,
        courseCode = code,
        courseName = courseName,
        credit = row.getOrNull(creditCol)?.trim()?.toDoubleOrNull() ?: 0.0,
        scoreText = scoreText,
        scoreNumeric = scoreNum,
        gpa = gpa,
        courseProperty = row.getOrNull(propCol).orEmpty().trim(),
      )
    }
  }

  /**
   * Parses URP curriculum plan completion JSON tree (`children[]` / `nodes[]` / `data[]`),
   * embedded jQuery zTree `var zNodes = [...]` / `zNodes.push(...)`, `schemeScores` grouped JSON,
   * or HTML table.
   */
  fun parsePlanModulesPayload(raw: String): List<JwxsPlanModule> {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return emptyList()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
      val out = mutableListOf<JwxsPlanModule>()
      collectPlanNodes(root, parentId = "", out = out)
      if (out.isNotEmpty()) return out.distinctBy { it.id }
      val fromScheme = derivePlanModulesFromSchemeScores(root)
      if (fromScheme.isNotEmpty()) return fromScheme.distinctBy { it.id }
    }
    val fromZNodes = parseZNodesFromHtml(trimmed)
    if (fromZNodes.isNotEmpty()) return fromZNodes.distinctBy { it.id }

    val rows = extractBestTableRows(
      trimmed,
      listOf("模块", "课程类别", "方案", "属性", "学期学年", "学期", "学年"),
      listOf("要求学分", "最低学分", "应修", "已修读学分", "学分"),
    ) ?: return emptyList()
    val header = rows.first()
    val nameCol = findHeaderCol(header, listOf("模块", "课程类别", "课程性质", "属性", "方案", "学期学年", "学期", "学年"))
    val reqCol = findHeaderCol(header, listOf("学期要求最低学分", "要求最低学分", "要求学分", "最低学分", "应修学分", "计划学分", "总学分"))
    val earnedCol = findHeaderCol(header, listOf("已修读学分", "已修学分", "已获学分", "获得学分", "通过学分"))
    val progCol = findHeaderCol(header, listOf("在修学分", "正修学分"))
    val passedCol = findHeaderCol(header, listOf("已及格门数", "及格门数", "通过门数"))
    val failedCol = findHeaderCol(header, listOf("未及格门数", "不及格门数"))

    return rows.drop(1).mapIndexedNotNull { idx, row ->
      val name = row.getOrNull(nameCol).orEmpty().trim()
      if (name.isBlank() || name.contains("暂无") || name.contains("合计") || name.contains("总计")) {
        return@mapIndexedNotNull null
      }
      val passed = row.getOrNull(passedCol)?.filter(Char::isDigit)?.toIntOrNull() ?: 0
      val failed = row.getOrNull(failedCol)?.filter(Char::isDigit)?.toIntOrNull() ?: 0
      val req = row.getOrNull(reqCol)?.trim()?.toDoubleOrNull() ?: 0.0
      val earned = row.getOrNull(earnedCol)?.trim()?.toDoubleOrNull() ?: 0.0
      if (req <= 0.0 && earned <= 0.0 && passed == 0) return@mapIndexedNotNull null
      JwxsPlanModule(
        id = "plan_html_${name}_$idx".hashCode().toUInt().toString(16),
        moduleName = name,
        categoryTag = inferPlanCategoryTag(name),
        requiredCredits = req,
        earnedCredits = earned,
        inProgressCredits = row.getOrNull(progCol)?.trim()?.toDoubleOrNull() ?: 0.0,
        passedCourses = passed,
        totalCourses = passed + failed,
        sortOrder = idx,
      )
    }
  }

  private fun parseZNodesFromHtml(html: String): List<JwxsPlanModule> {
    val out = mutableListOf<JwxsPlanModule>()
    val declMatch = ZNODES_DECL_REGEX.find(html)
    if (declMatch != null) {
      val arrayStart = declMatch.range.last
      val arrayJson = extractBalancedBracketSlice(html, arrayStart, '[', ']')
      if (!arrayJson.isNullOrBlank()) {
        val normalized = normalizeJsObjectArrayToJson(arrayJson)
        val el = runCatching { json.parseToJsonElement(normalized) }.getOrNull()
        if (el != null) {
          collectZTreeNodes(el, out)
          if (out.isNotEmpty()) return out
        }
      }
    }
    val pushMatches = ZNODES_PUSH_REGEX.findAll(html).toList()
    if (pushMatches.isNotEmpty()) {
      val joined = "[" + pushMatches.joinToString(",") { it.groupValues[1] } + "]"
      val normalized = normalizeJsObjectArrayToJson(joined)
      val el = runCatching { json.parseToJsonElement(normalized) }.getOrNull()
      if (el != null) {
        collectZTreeNodes(el, out)
      }
    }
    return out
  }

  private fun collectZTreeNodes(element: JsonElement, out: MutableList<JwxsPlanModule>) {
    when (element) {
      is JsonArray -> element.forEach { collectZTreeNodes(it, out) }
      is JsonObject -> {
        val flagType = element.firstString("flagType")
        if (!flagType.equals("kch", ignoreCase = true)) {
          val rawName = cleanHtmlCell(element.firstString("name", "title", "moduleName"))
          val id = element.firstString("id", "code").ifBlank { "zn_${rawName}_${out.size}".hashCode().toUInt().toString(16) }
          val parentId = element.firstString("pId", "pid", "parentId")
          // Tiangong URP zNodes carry `"yxxf": "0.0"` alongside real minimum credits in `"zsxf"` and
          // `name` (`最低修读学分:69.5,通过学分:3.0,...`). Always prefer labeled text & `zsxf` over `yxxf`.
          val req = extractLabeledDouble(rawName, listOf("最低修读学分", "要求最低学分", "要求学分", "最低学分", "应修学分", "计划学分", "应修"))
            ?: element.firstDouble("zsxf", "yqxf", "requiredCredit", "minCredit", "planCredit", "needCredit")
            ?: element.firstDouble("yxxf")
          val earned = extractLabeledDouble(rawName, listOf("通过学分", "已修读学分", "已修学分", "已获学分", "获得学分", "已修"))
            ?: element.firstDouble("yxxf_tg", "tgxf", "earnedCredit", "passCredit", "yhdxf", "hasCredit")
          val inProg = extractLabeledDouble(rawName, listOf("在修学分", "正修学分", "在修"))
            ?: element.firstDouble("zxxf", "inProgressCredit", "studyingCredit")
            ?: 0.0
          val passedCourses = element.firstInt("tgms", "passedCourses", "passCount")
            ?: extractLabeledInt(rawName, listOf("已及格课程门数", "已及格门数", "及格门数", "通过门数"))
            ?: 0
          val totalCourses = element.firstInt("zms", "totalCourses", "courseCount")
            ?: extractLabeledInt(rawName, listOf("已修课程门数", "已修门数", "总门数"))
            ?: 0
          val cleanName = rawName
            .replace(Regex("""[（(\[].*?[）)\]]"""), "")
            .trim()
            .ifBlank { rawName.trim() }
          if (cleanName.isNotBlank() && (req != null || earned != null)) {
            out += JwxsPlanModule(
              id = id,
              parentId = parentId,
              moduleName = cleanName,
              categoryTag = inferPlanCategoryTag(cleanName),
              requiredCredits = req ?: 0.0,
              earnedCredits = earned ?: 0.0,
              inProgressCredits = inProg,
              passedCourses = passedCourses,
              totalCourses = totalCourses,
              sortOrder = out.size,
            )
          }
        }
        val children = element["children"]
        if (children is JsonArray || children is JsonObject) {
          collectZTreeNodes(children, out)
        }
      }
      else -> Unit
    }
  }

  private fun derivePlanModulesFromSchemeScores(root: JsonElement): List<JwxsPlanModule> {
    val out = mutableListOf<JwxsPlanModule>()
    fun walk(el: JsonElement) {
      when (el) {
        is JsonArray -> el.forEach(::walk)
        is JsonObject -> {
          val cjList = (el["cjList"] ?: el["list"] ?: el["courses"]) as? JsonArray
          val groupName = el.firstString("cjlx", "kcsxmc", "courseAttributeName", "famc", "schemeName", "name")
          if (cjList != null && groupName.isNotBlank()) {
            var earned = 0.0
            var passed = 0
            cjList.forEach { item ->
              val obj = item as? JsonObject ?: return@forEach
              val credit = obj.firstDouble("credit", "xf", "unit") ?: 0.0
              val scoreRaw = obj.firstString("courseScore", "cj", "score", "levelName")
              val scoreNum = scoreRaw.toDoubleOrNull() ?: JwxsAcademicAnalyzer.parseTextScoreToNumeric(scoreRaw)
              val isPass = (scoreNum != null && scoreNum >= 60.0) ||
                (scoreRaw.isNotBlank() && !scoreRaw.contains("不及格") && !scoreRaw.contains("未通过"))
              if (isPass) {
                earned += credit
                passed++
              }
            }
            val req = el.firstDouble("yxxf", "yqxf", "zxf", "requiredCredit", "minCredit") ?: earned
            if (req > 0.0 || earned > 0.0) {
              out += JwxsPlanModule(
                id = "scheme_${groupName}_${out.size}".hashCode().toUInt().toString(16),
                moduleName = groupName,
                categoryTag = inferPlanCategoryTag(groupName),
                requiredCredits = req,
                earnedCredits = earned,
                passedCourses = passed,
                totalCourses = cjList.size,
                sortOrder = out.size,
              )
            }
          }
          for (key in listOf("lnList", "schemeList", "data", "records", "rows", "list")) {
            val child = el[key]
            if (child is JsonArray || child is JsonObject) walk(child)
          }
        }
        else -> Unit
      }
    }
    walk(root)
    return out
  }

  private fun extractLabeledDouble(text: String, labels: List<String>): Double? {
    for (label in labels) {
      val m = Regex("""$label\s*[:：=]?\s*(\d+(?:\.\d+)?)""").find(text)
      val num = m?.groupValues?.getOrNull(1)?.toDoubleOrNull()
      if (num != null) return num
    }
    return null
  }

  private fun extractLabeledInt(text: String, labels: List<String>): Int? {
    for (label in labels) {
      val m = Regex("""$label\s*[:：=]?\s*(\d+)""").find(text)
      val num = m?.groupValues?.getOrNull(1)?.toIntOrNull()
      if (num != null) return num
    }
    return null
  }

  internal fun extractBalancedBracketSliceInternal(src: String, startIdx: Int, open: Char, close: Char): String? =
    extractBalancedBracketSlice(src, startIdx, open, close)

  internal fun normalizeJsObjectArrayToJsonInternal(rawJs: String): String =
    normalizeJsObjectArrayToJson(rawJs)

  private fun extractBalancedBracketSlice(src: String, startIdx: Int, open: Char, close: Char): String? {
    if (startIdx !in src.indices || src[startIdx] != open) return null
    var depth = 0
    var inSingle = false
    var inDouble = false
    var escaped = false
    for (i in startIdx until src.length) {
      val ch = src[i]
      if (escaped) {
        escaped = false
        continue
      }
      if (ch == '\\') {
        escaped = true
        continue
      }
      if (!inDouble && ch == '\'') {
        inSingle = !inSingle
      } else if (!inSingle && ch == '"') {
        inDouble = !inDouble
      } else if (!inSingle && !inDouble) {
        if (ch == open) depth++
        else if (ch == close) {
          depth--
          if (depth == 0) return src.substring(startIdx, i + 1)
        }
      }
    }
    return null
  }

  private fun normalizeJsObjectArrayToJson(rawJs: String): String {
    val sb = StringBuilder(rawJs.length + 32)
    var i = 0
    var inSingle = false
    var inDouble = false
    var escaped = false
    while (i < rawJs.length) {
      val ch = rawJs[i]
      if (escaped) {
        if (inSingle && ch == '\'') {
          sb.append('\'')
        } else {
          sb.append('\\').append(ch)
        }
        escaped = false
        i++
        continue
      }
      if (ch == '\\' && (inSingle || inDouble)) {
        escaped = true
        i++
        continue
      }
      when {
        inSingle -> {
          when (ch) {
            '\'' -> {
              inSingle = false
              sb.append('"')
            }
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> Unit
            else -> sb.append(ch)
          }
        }
        inDouble -> {
          when (ch) {
            '"' -> {
              inDouble = false
              sb.append('"')
            }
            '\n' -> sb.append("\\n")
            '\r' -> Unit
            else -> sb.append(ch)
          }
        }
        else -> {
          when (ch) {
            '\'' -> {
              inSingle = true
              sb.append('"')
            }
            '"' -> {
              inDouble = true
              sb.append('"')
            }
            else -> sb.append(ch)
          }
        }
      }
      i++
    }
    val quotedKeys = Regex("""([{,]\s*)([A-Za-z_][A-Za-z0-9_]*)(\s*:)""").replace(sb.toString()) { m ->
      "${m.groupValues[1]}\"${m.groupValues[2]}\"${m.groupValues[3]}"
    }
    return quotedKeys.replace(Regex(""",\s*([}\]])"""), "$1")
  }

  private fun collectPlanNodes(
    element: JsonElement,
    parentId: String,
    out: MutableList<JwxsPlanModule>,
  ) {
    when (element) {
      is JsonArray -> element.forEach { collectPlanNodes(it, parentId, out) }
      is JsonObject -> {
        val flagType = element.firstString("flagType")
        val rawName = cleanHtmlCell(element.firstString("name", "courseAttributeName", "moduleName", "title", "kcsxmc", "planName"))
        val req = extractLabeledDouble(rawName, listOf("最低修读学分", "要求最低学分", "要求学分", "最低学分", "应修学分", "计划学分", "应修"))
          ?: element.firstDouble("zsxf", "yqxf", "requiredCredit", "minCredit", "planCredit", "needCredit", "yxxf")
        val earned = extractLabeledDouble(rawName, listOf("通过学分", "已修读学分", "已修学分", "已获学分", "获得学分", "已修"))
          ?: element.firstDouble("yxxf_tg", "tgxf", "earnedCredit", "passCredit", "yhdxf", "hasCredit")
        val inProg = extractLabeledDouble(rawName, listOf("在修学分", "正修学分", "在修"))
          ?: element.firstDouble("zxxf", "inProgressCredit", "studyingCredit")
          ?: 0.0
        val passed = element.firstInt("tgms", "passedCourses", "passCount")
          ?: extractLabeledInt(rawName, listOf("已及格课程门数", "已及格门数", "及格门数", "通过门数"))
          ?: 0
        val total = element.firstInt("zms", "totalCourses", "courseCount")
          ?: extractLabeledInt(rawName, listOf("已修课程门数", "已修门数", "总门数"))
          ?: 0
        val nodeId = element.firstString("id", "code", "moduleId")
          .ifBlank { "plan_${parentId}_${rawName}_${out.size}".hashCode().toUInt().toString(16) }
        val resolvedParentId = parentId.ifBlank { element.firstString("pId", "pid", "parentId") }
        val name = rawName.replace(Regex("""[（(\[].*?[）)\]]"""), "").trim().ifBlank { rawName }

        if (!flagType.equals("kch", ignoreCase = true) && name.isNotBlank() && (req != null || earned != null)) {
          out += JwxsPlanModule(
            id = nodeId,
            parentId = resolvedParentId,
            moduleName = name,
            categoryTag = inferPlanCategoryTag(name),
            requiredCredits = req ?: 0.0,
            earnedCredits = earned ?: 0.0,
            inProgressCredits = inProg,
            passedCourses = passed,
            totalCourses = total,
            sortOrder = out.size,
          )
        }
        val childKeys = listOf("children", "nodes", "list", "data", "records", "subModules")
        for (key in childKeys) {
          val child = element[key]
          if (child is JsonArray || child is JsonObject) {
            collectPlanNodes(child, parentId = if (name.isNotBlank()) nodeId else parentId, out = out)
          }
        }
      }
      else -> Unit
    }
  }

  private fun inferPlanCategoryTag(name: String): String = when {
    name.contains("通识") && name.contains("必") -> "通识必修"
    name.contains("通识") || name.contains("任选") || name.contains("公共选修") -> "通识选修"
    name.contains("专业") && name.contains("必") -> "专业必修"
    name.contains("专业") && name.contains("选") -> "专业选修"
    name.contains("实践") || name.contains("实验") || name.contains("实习") || name.contains("毕业设计") -> "实践环节"
    name.contains("必修") -> "必修模块"
    name.contains("选修") -> "选修模块"
    else -> "培养模块"
  }

  /**
   * Delegates free classroom parsing to [JwxsFreeClassroomParser] while keeping all existing
   * call sites source-compatible.
   */
  fun parseFreeClassroomsPayload(
    raw: String,
    requestedPeriodsMask: String = "",
    startPeriod: Int = 0,
    endPeriod: Int = 0,
    knownBuildingNames: Collection<String> = emptyList(),
    defaultCampusName: String = "",
    selectedCampusName: String = "",
    selectedBuildingName: String = "",
    buildingCodeToName: Map<String, String> = emptyMap(),
  ): List<JwxsFreeClassroom> = JwxsFreeClassroomParser.parseFreeClassroomsPayload(
    raw = raw,
    requestedPeriodsMask = requestedPeriodsMask,
    startPeriod = startPeriod,
    endPeriod = endPeriod,
    knownBuildingNames = knownBuildingNames,
    defaultCampusName = defaultCampusName,
    selectedCampusName = selectedCampusName,
    selectedBuildingName = selectedBuildingName,
    buildingCodeToName = buildingCodeToName,
  )

  /** P2 read-only course selection & teaching evaluation parser. */
  fun parseCourseSelectionsPayload(raw: String): List<JwxsCourseSelectionItem> {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return emptyList()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
      val out = mutableListOf<JwxsCourseSelectionItem>()
      collectSelectionObjects(root, out)
      if (out.isNotEmpty()) return out
    }
    val rows = extractBestTableRows(trimmed, listOf("课程名", "课程名称"), listOf("学分", "教师", "属性")) ?: return emptyList()
    val header = rows.first()
    val nameCol = findHeaderCol(header, listOf("课程名称", "课程名"))
    val codeCol = findHeaderCol(header, listOf("课程号", "课程代码"))
    val seqCol = findHeaderCol(header, listOf("课序号", "序号"))
    val teacherCol = findHeaderCol(header, listOf("教师", "任课教师"))
    val creditCol = findHeaderCol(header, listOf("学分"))
    val propCol = findHeaderCol(header, listOf("属性", "课程属性"))
    return rows.drop(1).mapNotNull { row ->
      val name = row.getOrNull(nameCol).orEmpty().trim()
      if (name.isBlank() || name.contains("暂无")) return@mapNotNull null
      JwxsCourseSelectionItem(
        courseCode = row.getOrNull(codeCol).orEmpty().trim(),
        sequenceNumber = row.getOrNull(seqCol).orEmpty().trim(),
        courseName = name,
        teacherName = row.getOrNull(teacherCol).orEmpty().trim(),
        credit = row.getOrNull(creditCol)?.trim()?.toDoubleOrNull() ?: 0.0,
        propertyName = row.getOrNull(propCol).orEmpty().trim(),
      )
    }
  }

  private fun collectSelectionObjects(element: JsonElement, out: MutableList<JwxsCourseSelectionItem>) {
    when (element) {
      is JsonArray -> element.forEach { collectSelectionObjects(it, out) }
      is JsonObject -> {
        for (key in listOf("data", "list", "records", "rows", "selectCourseList", "xkxx", "dateList")) {
          val child = element[key]
          if (child is JsonArray || child is JsonObject) collectSelectionObjects(child, out)
        }
        val name = element.firstString("courseName", "kcm", "coureName")
        if (name.isNotBlank()) {
          val idObj = element["id"] as? JsonObject
          out += JwxsCourseSelectionItem(
            courseCode = element.firstString("courseNumber", "kch", "coureNumber")
              .ifBlank { idObj?.firstString("coureNumber", "courseNumber", "kch").orEmpty() },
            sequenceNumber = element.firstString("coureSequenceNumber", "kxh")
              .ifBlank { idObj?.firstString("coureSequenceNumber", "kxh").orEmpty() },
            courseName = name,
            teacherName = element.firstString("attendClassTeacher", "teacherName", "jsm"),
            credit = element.firstDouble("unit", "credit", "xf") ?: 0.0,
            propertyName = element.firstString("coursePropertiesName", "kcsxmc"),
            statusText = element.firstString("selectResult", "statusName").ifBlank { "已选" },
          )
        } else {
          // Tiangong URP `xkxx` maps `"courseCode_seq" -> { courseName, ... }`
          element.entries.forEach { (k, v) ->
            if (v is JsonObject && k.contains('_') && !k.equals("id", ignoreCase = true)) {
              collectSelectionObjects(v, out)
            }
          }
        }
      }
      else -> Unit
    }
  }

  fun parseEvaluationStatusPayload(raw: String): JwxsEvaluationStatus {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return JwxsEvaluationStatus()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
      if (root != null) {
        val pendingNames = mutableListOf<String>()
        var total = 0
        fun walk(el: JsonElement) {
          when (el) {
            is JsonArray -> el.forEach(::walk)
            is JsonObject -> {
              for (k in listOf("data", "list", "records", "rows")) {
                el[k]?.let { if (it is JsonArray || it is JsonObject) walk(it) }
              }
              val name = el.firstString("courseName", "kcm", "evaluatedPeople")
              val flag = el.firstString("isEvaluated", "sfyp", "status", "evaluateStatus")
              if (name.isNotBlank() && flag.isNotBlank()) {
                total++
                if (flag == "否" || flag == "0" || flag.contains("未评")) {
                  pendingNames += name
                }
              }
            }
            else -> Unit
          }
        }
        walk(root)
        if (total > 0) {
          val summary = if (pendingNames.isNotEmpty()) {
            "还有 ${pendingNames.size} 门课程待评教，请前往官方教务系统完成"
          } else {
            "本学期 $total 门课程已全部完成评教"
          }
          return JwxsEvaluationStatus(
            pendingCount = pendingNames.size,
            totalCount = total,
            pendingCourseNames = pendingNames.distinct(),
            summaryText = summary,
          )
        }
      }
    }
    val rows = extractBestTableRows(trimmed, listOf("课程", "评估", "教师"), listOf("是否已评", "状态", "评估"))
      ?: return JwxsEvaluationStatus()
    val header = rows.first()
    val nameCol = findHeaderCol(header, listOf("课程名称", "课程", "被评人", "教师"))
    val statusCol = findHeaderCol(header, listOf("是否已评", "状态", "评估状态"))
    val pending = mutableListOf<String>()
    var total = 0
    rows.drop(1).forEach { row ->
      val status = row.getOrNull(statusCol).orEmpty().trim()
      val name = row.getOrNull(nameCol).orEmpty().trim()
      if (status.isBlank() && name.isBlank()) return@forEach
      total++
      if (status.contains("否") || status.contains("未评") || status.contains("去评估")) {
        if (name.isNotBlank()) pending += name
      }
    }
    val summary = when {
      pending.isNotEmpty() -> "有 ${pending.size} 门课程尚未评教，请登录教务网页完成"
      total > 0 -> "本学期 $total 门课程均已完成评教"
      else -> ""
    }
    return JwxsEvaluationStatus(
      pendingCount = pending.size,
      totalCount = total,
      pendingCourseNames = pending.distinct(),
      summaryText = summary,
    )
  }

  /** Summarizes JSON top-level & leaf keys or HTML table/form/ajax clues for read-only diagnostics. */
  fun summarizePayloadStructure(raw: String, basePagePath: String = ""): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return "空响应"
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return "JSON 解析失败 (${trimmed.length} chars)"
      return when (root) {
        is JsonObject -> {
          val keys = root.entries.take(12).joinToString(",") { (k, v) ->
            when {
              v is JsonArray -> "$k[${v.size}]"
              v is JsonObject -> "$k{${v.size}}"
              v is JsonPrimitive && k in SAFE_DIAG_SCALAR_KEYS -> "$k=${v.contentOrNull?.take(24).orEmpty()}"
              else -> k
            }
          }
          val firstArrObj = root.values.filterIsInstance<JsonArray>().firstOrNull()?.firstOrNull() as? JsonObject
            ?: root.values.filterIsInstance<JsonObject>().firstOrNull()
          val childKeys = firstArrObj?.keys?.take(10)?.joinToString(",").orEmpty()
          val leafKeys = firstArrObj?.values?.filterIsInstance<JsonArray>()?.firstOrNull()
            ?.firstOrNull()?.let { it as? JsonObject }?.keys?.take(12)?.joinToString(",").orEmpty()
          buildString {
            append("JSON Object keys=[$keys]")
            if (childKeys.isNotBlank()) append("; itemKeys=[$childKeys]")
            if (leafKeys.isNotBlank()) append("; leafKeys=[$leafKeys]")
          }
        }
        is JsonArray -> {
          val firstObj = root.firstOrNull() as? JsonObject
          val firstKeys = firstObj?.entries?.take(12)?.joinToString(",") { (k, v) ->
            when {
              v is JsonArray -> "$k[${v.size}]"
              v is JsonObject -> "$k{${v.size}}"
              v is JsonPrimitive && k in SAFE_DIAG_SCALAR_KEYS -> "$k=${v.contentOrNull?.take(24).orEmpty()}"
              else -> k
            }
          }.orEmpty()
          val leafKeys = firstObj?.values?.filterIsInstance<JsonArray>()?.firstOrNull()
            ?.firstOrNull()?.let { it as? JsonObject }?.keys?.take(12)?.joinToString(",").orEmpty()
          buildString {
            append("JSON Array size=${root.size}; itemKeys=[$firstKeys]")
            if (leafKeys.isNotBlank()) append("; leafKeys=[$leafKeys]")
          }
        }
        else -> "JSON Primitive (${trimmed.length} chars)"
      }
    }
    val scriptBlocks = SCRIPT_BLOCK_REGEX.findAll(trimmed).map { it.groupValues[1] }.toList()
    val scriptChars = scriptBlocks.sumOf { it.length }
    val htmlWithoutScripts = SCRIPT_BLOCK_REGEX.replace(trimmed, "")
    val headers = TABLE_REGEX.findAll(htmlWithoutScripts).mapNotNull { tbl ->
      ROW_REGEX.find(tbl.groupValues[1])?.let { tr ->
        CELL_REGEX.findAll(tr.groupValues[1]).map { cleanHtmlCell(it.groupValues[1]) }.filter { it.isNotBlank() }.toList()
      }?.takeIf { it.isNotEmpty() }
    }.take(3).map { it.joinToString("|") }.toList()
    val dynamicUrls = extractDynamicEndpointUrls(trimmed, basePagePath = basePagePath)
      .filterNot { it == basePagePath }
      .take(10)
    val formFields = extractFormFieldNames(htmlWithoutScripts).take(12)
    val optionsCount = extractSelectOptions(htmlWithoutScripts).size
    val hasZNodes = ZNODES_DECL_REGEX.containsMatchIn(trimmed) || ZNODES_PUSH_REGEX.containsMatchIn(trimmed)
    val extra = buildList {
      if (dynamicUrls.isNotEmpty()) add("ajax=${dynamicUrls.joinToString(",")}")
      if (formFields.isNotEmpty()) add("fields=${formFields.joinToString(",")}")
      if (optionsCount > 0) add("options=$optionsCount")
      if (basePagePath.contains("freeClassroom", ignoreCase = true)) {
        val subLinks = extractModuleSubRoutes(trimmed, "/student/teachingResources/freeClassroom/")
          .filterNot { it == basePagePath }
          .take(6)
        if (subLinks.isNotEmpty()) add("subLinks=${subLinks.joinToString(",")}")
        add("scriptChars=$scriptChars; bodyChars=${htmlWithoutScripts.length}")
        val scriptVarHints = summarizeLargeScriptVars(scriptBlocks)
        if (scriptVarHints.isNotEmpty()) add("scriptVars=${scriptVarHints.joinToString(",")}")
        val bigScriptHint = summarizeLargestScriptBlock(scriptBlocks)
        if (bigScriptHint.isNotBlank()) add(bigScriptHint)
        val domHints = summarizeDenseHtmlDom(htmlWithoutScripts)
        if (domHints.isNotBlank()) add(domHints)
        val customScripts = extractCustomScriptSrcs(trimmed)
        if (customScripts.isNotEmpty()) add("scripts=${customScripts.joinToString(",")}")
      }
      if (basePagePath.contains("scoreQuery", ignoreCase = true) && basePagePath.endsWith("/index", ignoreCase = true)) {
        val cbHint = summarizeCallbackUsageInScripts(scriptBlocks)
        if (cbHint.isNotBlank()) add(cbHint)
      }
      if (hasZNodes) add("zNodes=true")
    }.joinToString("; ")
    return if (headers.isNotEmpty()) {
      "HTML tables=${headers.size}; headers=${headers.joinToString(" ; ")}" + if (extra.isNotBlank()) "; $extra" else ""
    } else {
      "HTML (${trimmed.length} chars, no table" + if (extra.isNotBlank()) "; $extra)" else ")"
    }
  }

  private fun summarizeLargeScriptVars(scriptBlocks: List<String>): List<String> {
    val found = mutableListOf<Pair<Int, String>>()
    for (body in scriptBlocks) {
      if (body.length < 60) continue
      for (m in SCRIPT_VAR_ASSIGN_REGEX.findAll(body)) {
        val name = m.groupValues[1]
        val openIdx = m.range.last
        val openCh = body[openIdx]
        val closeCh = if (openCh == '[') ']' else '}'
        val slice = extractBalancedBracketSlice(body, openIdx, openCh, closeCh) ?: continue
        if (slice.length < 40) continue
        val keysHint = runCatching {
          val firstObjStart = slice.indexOf('{')
          val firstObjSlice = if (firstObjStart >= 0) extractBalancedBracketSlice(slice, firstObjStart, '{', '}') else null
          val candidate = firstObjSlice ?: slice.take(2048)
          val el = runCatching { json.parseToJsonElement(candidate) }.getOrNull()
            ?: runCatching { json.parseToJsonElement(normalizeJsObjectArrayToJson(candidate)) }.getOrNull()
          when (el) {
            is JsonArray -> (el.firstOrNull() as? JsonObject)?.keys?.take(6)?.joinToString(",").orEmpty()
            is JsonObject -> el.keys.take(6).joinToString(",")
            else -> ""
          }
        }.getOrDefault("")
        val sizeLabel = if (slice.length >= 1024) "${slice.length / 1024}KB" else "${slice.length}B"
        val label = if (keysHint.isNotBlank()) "$name:$sizeLabel($keysHint)" else "$name:$sizeLabel"
        found += slice.length to label
      }
    }
    return found.sortedByDescending { it.first }.map { it.second }.distinct().take(5)
  }

  /**
   * Summarizes the largest `<script>` block on a `freeClassroom` page (size + head & mid syntax snippets)
   * so read-only diagnostics immediately reveal non-standard JS data/template formats.
   */
  private fun summarizeLargestScriptBlock(scriptBlocks: List<String>): String {
    val largest = scriptBlocks.maxByOrNull { it.length }?.trim().orEmpty()
    if (largest.length < 1500) return ""
    val sizeKb = largest.length / 1024
    val head = largest.take(360).replace(Regex("""\s+"""), " ").trim()
    val midStart = (largest.length / 2).coerceAtLeast(360)
    val alignedMidStart = largest.indexOf('\n', startIndex = (midStart - 80).coerceAtLeast(0))
      .takeIf { it in 0 until (largest.length - 40) }
      ?.plus(1)
      ?: midStart
    val mid = largest.substring(alignedMidStart, (alignedMidStart + 280).coerceAtMost(largest.length))
      .replace(Regex("""\s+"""), " ")
      .trim()
    val tailExtra = if (largest.length <= 20_000) {
      val tailStart = (largest.length - 320).coerceAtLeast(alignedMidStart + 1)
      if (tailStart < largest.length) {
        val tail = largest.substring(tailStart).replace(Regex("""\s+"""), " ").trim()
        "; tail=[$tail]"
      } else {
        ""
      }
    } else {
      ""
    }
    val jsmMatches = URP_TODAY_JSM_REGEX.findAll(largest).toList()
    val jsmExtra = if (jsmMatches.isNotEmpty()) {
      val firstPos = jsmMatches.first().range.first
      val nextPos = jsmMatches.getOrNull(1)?.range?.first ?: largest.length
      val ctxStart = (firstPos - 260).coerceAtLeast(0)
      val ctxEnd = nextPos.coerceAtMost((firstPos + 460).coerceAtMost(largest.length))
      val ctx = largest.substring(ctxStart, ctxEnd).replace(Regex("""\s+"""), " ").trim()
      "; jsmCount=${jsmMatches.size}; jsmCtx=[$ctx]"
    } else {
      ""
    }
    return "bigScript=${sizeKb}KB; head=[$head]; mid=[$mid]$tailExtra$jsmExtra"
  }

  private fun summarizeCallbackUsageInScripts(scriptBlocks: List<String>): String {
    for (body in scriptBlocks) {
      val idx = body.indexOf("allPassingScores/callback", ignoreCase = true)
        .takeIf { it >= 0 }
        ?: body.indexOf("schemeScores/callback", ignoreCase = true).takeIf { it >= 0 }
        ?: continue
      val start = (idx - 80).coerceAtLeast(0)
      val end = (idx + 320).coerceAtMost(body.length)
      val snippet = body.substring(start, end).replace(Regex("""\s+"""), " ").trim()
      return "cbJs=[$snippet]"
    }
    return ""
  }

  /**
   * Detects whether an URP async grade callback response is still computing on the server
   * (`state == "0"` or empty `lnList` on a `/callback` route without a completed `state`).
   */
  fun isAsyncGradeCallbackPending(path: String, raw: String): Boolean {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return false
    val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return false
    val obj = when (root) {
      is JsonObject -> root
      is JsonArray -> root.firstOrNull() as? JsonObject
      else -> null
    } ?: return false
    val state = obj.firstString("state").lowercase()
    if (state == "0" || state == "loading" || state == "running" || state == "pending") return true
    if (state == "1" || state == "2" || state == "done" || state == "success") return false
    if (path.contains("/callback", ignoreCase = true)) {
      val lnList = obj["lnList"] as? JsonArray
      if (lnList != null && lnList.isEmpty()) return true
    }
    return false
  }

  private fun summarizeDenseHtmlDom(htmlWithoutScripts: String): String {
    if (htmlWithoutScripts.length < 200) return ""
    val freq = LinkedHashMap<String, Int>()
    for (m in TAG_WITH_CLASS_REGEX.findAll(htmlWithoutScripts)) {
      val tag = m.groupValues[1].lowercase()
      val cls = m.groupValues[2].trim().split(Regex("""\s+""")).take(2).joinToString(".")
      if (cls.isBlank()) continue
      val key = "$tag.$cls"
      freq[key] = (freq[key] ?: 0) + 1
    }
    val topTags = freq.entries
      .filter { it.value >= 5 }
      .sortedByDescending { it.value }
      .take(8)
      .map { "${it.key}:${it.value}" }
    val dataAttrs = DATA_ATTR_PAIR_REGEX.findAll(htmlWithoutScripts)
      .map { it.groupValues[1].lowercase() }
      .distinct()
      .take(12)
      .toList()
    // Extract one tiny sanitized structural sample of the densest non-table block
    val hottestKey = freq.entries.maxByOrNull { it.value }?.key
    val sampleSnippet = if (hottestKey != null) {
      val hotTag = hottestKey.substringBefore('.')
      val hotFirstClass = hottestKey.substringAfter('.').substringBefore('.')
      val idx = htmlWithoutScripts.indexOf(hotFirstClass)
      if (idx > 0) {
        val start = htmlWithoutScripts.lastIndexOf("<$hotTag", startIndex = idx, ignoreCase = true).coerceAtLeast(0)
        htmlWithoutScripts.substring(start, (start + 260).coerceAtMost(htmlWithoutScripts.length))
          .replace(Regex("""\s+"""), " ")
          .trim()
      } else {
        ""
      }
    } else {
      ""
    }
    return buildList {
      if (topTags.isNotEmpty()) add("topTags=[${topTags.joinToString(",")}]")
      if (dataAttrs.isNotEmpty()) add("dataAttrs=[${dataAttrs.joinToString(",")}]")
      if (sampleSnippet.isNotBlank()) add("sample=$sampleSnippet")
    }.joinToString("; ")
  }

  internal fun extractBestTableRowsInternal(
    html: String,
    primaryHeaders: List<String>,
    secondaryHeaders: List<String>,
  ): List<List<String>>? = extractBestTableRows(html, primaryHeaders, secondaryHeaders)

  internal fun findHeaderColInternal(header: List<String>, aliases: List<String>): Int =
    findHeaderCol(header, aliases)

  internal fun cleanHtmlCellInternal(raw: String): String = cleanHtmlCell(raw)

  private fun extractBestTableRows(
    html: String,
    primaryHeaders: List<String>,
    secondaryHeaders: List<String>,
  ): List<List<String>>? {
    val cleanHtml = SCRIPT_BLOCK_REGEX.replace(html, "")
    var best: List<List<String>>? = null
    for (match in TABLE_REGEX.findAll(cleanHtml)) {
      val rows = ROW_REGEX.findAll(match.groupValues[1]).map { tr ->
        CELL_REGEX.findAll(tr.groupValues[1]).map { cleanHtmlCell(it.groupValues[1]) }.toList()
      }.filter { it.isNotEmpty() }.toList()
      if (rows.size < 2) continue
      val headerIdx = rows.indices.take(3).firstOrNull { idx ->
        findHeaderCol(rows[idx], primaryHeaders) >= 0 && findHeaderCol(rows[idx], secondaryHeaders) >= 0
      } ?: continue
      val slice = rows.drop(headerIdx)
      if (best == null || slice.size > best.size) best = slice
    }
    return best
  }

  private fun findHeaderCol(header: List<String>, aliases: List<String>): Int {
    for (alias in aliases) {
      val exact = header.indexOfFirst { it.equals(alias, ignoreCase = true) }
      if (exact >= 0) return exact
    }
    for (alias in aliases) {
      val partial = header.indexOfFirst { it.contains(alias, ignoreCase = true) }
      if (partial >= 0) return partial
    }
    return -1
  }

  private fun cleanHtmlCell(raw: String): String =
    TAG_REGEX.replace(raw, " ")
      .replace("&nbsp;", " ")
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace(Regex("""\s+"""), " ")
      .trim()

  private fun JsonObject.firstString(vararg keys: String): String {
    for (k in keys) {
      val p = this[k] as? JsonPrimitive ?: continue
      val v = p.contentOrNull?.trim().orEmpty()
      if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
    }
    return ""
  }

  private fun JsonObject.firstDouble(vararg keys: String): Double? {
    for (k in keys) {
      val p = this[k] as? JsonPrimitive ?: continue
      p.doubleOrNull?.let { return it }
      p.contentOrNull?.trim()?.toDoubleOrNull()?.let { return it }
    }
    return null
  }

  private fun JsonObject.firstInt(vararg keys: String): Int? {
    for (k in keys) {
      val p = this[k] as? JsonPrimitive ?: continue
      p.intOrNull?.let { return it }
      p.contentOrNull?.trim()?.toIntOrNull()?.let { return it }
    }
    return null
  }
}
