package com.togouni.core.model.protocol

import com.togouni.core.model.JwxsBuildingOption
import com.togouni.core.model.JwxsCampusOption
import com.togouni.core.model.JwxsFreeClassroom
import com.togouni.core.model.TiangongUrpClassroomCatalog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Pure Kotlin parser for Tiangong University New URP free classroom discovery & payloads:
 * - Parses `/freeClassroom/index` official `xqList` & `buildings` into 2-level [JwxsCampusOption] catalog
 * - Parses `/freeClassroom/today` JSP-unrolled script (`var jsm = "6D325"`) with continuous official
 *   building section tracking (no synthetic room-prefix building splits)
 * - Parses JSON / embedded `<script>` arrays / HTML tables / `data-*` attributes defensively
 */
object JwxsFreeClassroomParser {
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  private val SCRIPT_BLOCK_REGEX = Regex("""<script\b[^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val SCRIPT_VAR_ASSIGN_REGEX = Regex("""(?:var|let|const)?\s*([A-Za-z_$][A-Za-z0-9_$]*)\s*=\s*([\[{])""")
  private val SCRIPT_PUSH_OBJ_REGEX = Regex("""\.push\s*\(\s*\{""")
  private val SCRIPT_INDEX_OBJ_REGEX = Regex("""\]\s*=\s*\{""")
  private val SCRIPT_QUOTED_JSON_REGEX = Regex("""=\s*(['"])\s*([\[{])""")
  private val SCRIPT_JSON_PARSE_REGEX = Regex("""JSON\.parse\s*\(\s*(['"])(.*?)\1\s*\)""", setOf(RegexOption.DOT_MATCHES_ALL))
  private val DATA_ATTR_PAIR_REGEX = Regex("""\b(data-[a-zA-Z0-9_-]+)\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
  private val URP_TODAY_SEC_REGEX = Regex("""var\s+sec\s*=\s*parseInt\s*\(\s*['"](\d{1,2})['"]\s*\)""")
  private val URP_TODAY_ESEC_REGEX = Regex("""var\s+esec\s*=\s*parseInt\s*\(\s*['"](\d{1,2})['"]\s*\)""")
  private val URP_TODAY_JSM_REGEX = Regex("""var\s+jsm\s*=\s*["']([^"'\r\n]{2,28})["']""")
  private val URP_TODAY_TBODY_RESET_REGEX = Regex("""\btbody\s*=\s*["']{2}""")
  private val URP_TODAY_PERIOD_ID_REGEX = Regex("""\$\(\s*['"]#(\d{1,2})['"]\s*\)|id\s*=\s*['"]h(\d{1,2})['"]|第\s*(\d{1,2})\s*节""")
  private val URP_TODAY_DEFAULT_XQH_REGEX = Regex("""var\s+xqh\s*=\s*['"]([^'"]+)['"]""")
  private val URP_JXLH_CODE_REGEX = Regex("""(?:jxlh|teachingBuildingNumber)\s*[:=]\s*["']?([A-Za-z0-9_-]{1,12})["']?""")

  /**
   * Structural summary of a Tiangong New URP `/freeClassroom/today` HTML page.
   * After period 10 (~20:30–21:00), URP returns `var sec = parseInt('0'); var esec = parseInt('10');`
   * with zero `var jsm` rows because today's teaching periods have ended.
   */
  data class UrpTodayPageMeta(
    val recognized: Boolean = false,
    val startPeriod: Int? = null,
    val endPeriod: Int? = null,
    val isAfterHours: Boolean = false,
  )

  fun inspectUrpTodayPage(html: String): UrpTodayPageMeta {
    if (html.isBlank()) return UrpTodayPageMeta()
    val startPeriod = URP_TODAY_SEC_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val endPeriod = URP_TODAY_ESEC_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val hasSecPair = startPeriod != null && endPeriod != null
    val hasTodayStructure = (html.contains("queryCodeTeaBuildingList", ignoreCase = true) ||
      html.contains("queryCodeCampusList", ignoreCase = true)) &&
      (html.contains("name=\"xqh\"", ignoreCase = true) ||
        html.contains("name='xqh'", ignoreCase = true) ||
        html.contains("id=\"xqh\"", ignoreCase = true) ||
        html.contains("id='xqh'", ignoreCase = true))
    val recognized = hasSecPair || hasTodayStructure || html.contains("var jsm", ignoreCase = true)
    val isAfterHours = startPeriod != null && endPeriod != null && (startPeriod <= 0 || (endPeriod > 0 && startPeriod > endPeriod))
    return UrpTodayPageMeta(
      recognized = recognized,
      startPeriod = startPeriod,
      endPeriod = endPeriod,
      isAfterHours = isAfterHours,
    )
  }

  /**
   * Parses Tiangong URP `/freeClassroom/index` embedded `var xqList` & `var buildings` into
   * structured 2-level campus → official teaching buildings catalog.
   * Uses balanced quote/bracket scanning so escaped `\"` never truncates JSON.
   */
  fun extractFreeClassroomCatalog(html: String): List<JwxsCampusOption> {
    if (html.isBlank()) return emptyList()

    val campusNamesByCode = LinkedHashMap<String, String>()
    extractAssignedJsPayload(html, "xqList")?.let { raw ->
      val el = parseJsonLenient(raw)
      if (el != null) {
        fun walkCampus(node: JsonElement) {
          when (node) {
            is JsonArray -> node.forEach(::walkCampus)
            is JsonObject -> {
              val idObj = node["id"] as? JsonObject
              val code = node.firstString("campusNumber", "xqh", "campusCode", "code", "id")
                .ifBlank { idObj?.firstString("campusNumber", "xqh", "code").orEmpty() }
              val name = node.firstString("campusName", "xqm", "xqmc", "name", "label")
              if (code.isNotBlank() && name.isNotBlank() && !name.contains("请选择")) {
                campusNamesByCode.putIfAbsent(code, name)
              }
              node.entries.forEach { (k, v) ->
                if (k != "id" && (v is JsonArray || v is JsonObject)) walkCampus(v)
              }
            }
            else -> Unit
          }
        }
        walkCampus(el)
      }
    }

    val buildingsByCampusCode = LinkedHashMap<String, LinkedHashMap<String, JwxsBuildingOption>>()
    extractAssignedJsPayload(html, "buildings")?.let { raw ->
      val el = parseJsonLenient(raw)
      if (el != null) {
        fun recordBuilding(campusCode: String, bldCode: String, bldName: String) {
          val cleanCampus = campusCode.trim()
          val cleanName = bldName.trim()
          if (cleanCampus.isBlank() || cleanName.isBlank() || cleanName.contains("请选择")) return
          val bucket = buildingsByCampusCode.getOrPut(cleanCampus) { LinkedHashMap() }
          bucket.putIfAbsent(cleanName, JwxsBuildingOption(code = bldCode.trim(), name = cleanName))
        }

        fun walkBuildings(node: JsonElement, inheritedCampusCode: String) {
          when (node) {
            is JsonArray -> node.forEach { walkBuildings(it, inheritedCampusCode) }
            is JsonObject -> {
              val idObj = node["id"] as? JsonObject
              val bldName = node.firstString("teachingBuildingName", "jxlm", "jxlmc", "buildingName", "name")
              val bldCode = node.firstString("teachingBuildingNumber", "jxlh", "buildingCode", "code")
                .ifBlank { idObj?.firstString("teachingBuildingNumber", "jxlh", "code").orEmpty() }
              val campusCode = node.firstString("campusNumber", "xqh", "campusCode")
                .ifBlank { idObj?.firstString("campusNumber", "xqh").orEmpty() }
                .ifBlank { inheritedCampusCode }
              if (bldName.isNotBlank() && bldCode.isNotBlank() && campusCode.isNotBlank()) {
                recordBuilding(campusCode, bldCode, bldName)
              } else {
                node.entries.forEach { (k, v) ->
                  if (k != "id" && (v is JsonArray || v is JsonObject)) {
                    val nextCampus = if (k.matches(Regex("""\d{1,4}"""))) k else campusCode
                    walkBuildings(v, nextCampus)
                  }
                }
              }
            }
            else -> Unit
          }
        }
        walkBuildings(el, inheritedCampusCode = "")
      }
    }

    if (campusNamesByCode.isEmpty() && buildingsByCampusCode.isEmpty()) return emptyList()

    // Ensure any campus key appearing only in `buildings` still resolves a name from defaults
    val defaultNameByCode = TiangongUrpClassroomCatalog.defaultCampuses.associate { it.code to it.name }
    val orderedCodes = LinkedHashSet<String>().apply {
      addAll(campusNamesByCode.keys)
      addAll(buildingsByCampusCode.keys)
    }

    return orderedCodes.mapNotNull { code ->
      val name = campusNamesByCode[code] ?: defaultNameByCode[code] ?: return@mapNotNull null
      val blds = buildingsByCampusCode[code]?.values?.toList().orEmpty()
      JwxsCampusOption(code = code, name = name, buildings = blds)
    }
  }

  /** Flattens `/freeClassroom/index` `xqList` & `buildings` into `label -> code` for backward compatibility. */
  fun extractFreeClassroomIndexCatalog(html: String): Map<String, String> {
    val structured = extractFreeClassroomCatalog(html)
    if (structured.isEmpty()) return emptyMap()
    val out = LinkedHashMap<String, String>()
    structured.forEach { campus ->
      if (campus.code.isNotBlank()) out.putIfAbsent(campus.name, campus.code)
      campus.buildings.forEach { b ->
        if (b.code.isNotBlank()) out.putIfAbsent(b.name, b.code)
      }
    }
    return out
  }

  /** Extracts default campus name from `/freeClassroom/index` (`var xqh` + `xqList`). */
  fun extractDefaultCampusName(html: String): String {
    val defaultCode = URP_TODAY_DEFAULT_XQH_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (defaultCode.isBlank()) return ""
    val structured = extractFreeClassroomCatalog(html)
    structured.firstOrNull { it.code == defaultCode }?.let { return it.name }
    return TiangongUrpClassroomCatalog.defaultCampuses.firstOrNull { it.code == defaultCode }?.name.orEmpty()
  }

  /**
   * Parses URP dictionary JSON arrays (such as `queryCodeCampusList` or `queryCodeTeaBuildingList`)
   * into `label -> code` maps for campus (`xqh`/`campusNumber`) and building (`jxlh`/`teachingBuildingNumber`).
   */
  fun parseCodeDictionaryPayload(raw: String): Map<String, String> {
    val root = parseJsonLenient(raw) ?: return emptyMap()
    val out = LinkedHashMap<String, String>()
    fun walk(el: JsonElement) {
      when (el) {
        is JsonArray -> el.forEach(::walk)
        is JsonObject -> {
          val idObj = el["id"] as? JsonObject
          val code = el.firstString("xqh", "campusNumber", "jxlh", "teachingBuildingNumber", "code", "id", "value", "dm", "campusCode", "buildingCode")
            .ifBlank { idObj?.firstString("teachingBuildingNumber", "jxlh", "campusNumber", "xqh", "code").orEmpty() }
          val label = el.firstString("xqm", "xqmc", "campusName", "jxlm", "jxlmc", "teachingBuildingName", "name", "text", "label", "mc")
          if (code.isNotBlank() && label.isNotBlank() && !label.contains("请选择")) {
            out.putIfAbsent(label, code)
          }
          el.entries.forEach { (k, v) ->
            if (k != "id" && (v is JsonArray || v is JsonObject)) walk(v)
          }
        }
        else -> Unit
      }
    }
    walk(root)
    return out
  }

  /**
   * Parses URP free classroom JSON, `/freeClassroom/today` JSP-unrolled script, embedded `<script>`
   * JS/JSON arrays, HTML `<table>`, or `data-*` elements.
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
  ): List<JwxsFreeClassroom> {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return emptyList()
    val effectiveCampus = selectedCampusName.ifBlank { defaultCampusName }

    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      val root = parseJsonLenient(trimmed) ?: return emptyList()
      val out = LinkedHashMap<String, JwxsFreeClassroom>()
      collectClassroomObjects(
        element = root,
        mask = requestedPeriodsMask,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        inheritedCampus = effectiveCampus,
        inheritedBuilding = selectedBuildingName,
        out = out,
      )
      if (out.isNotEmpty()) return out.values.toList()
    }

    // 1. Tiangong URP `/freeClassroom/today` JSP-unrolled procedural JS (`var jsm = "6D325";`)
    val fromTodayUnrolled = parseFreeClassroomsFromUrpTodayScript(
      html = trimmed,
      requestedPeriodsMask = requestedPeriodsMask,
      startPeriod = startPeriod,
      endPeriod = endPeriod,
      knownBuildingNames = knownBuildingNames,
      effectiveCampusName = effectiveCampus,
      selectedBuildingName = selectedBuildingName,
      buildingCodeToName = buildingCodeToName,
    )
    if (fromTodayUnrolled.isNotEmpty()) return fromTodayUnrolled

    // 2. Embedded <script> JS/JSON classroom payloads (`var x = [...]`, `.push({...})`, quoted JSON)
    val fromScripts = parseFreeClassroomsFromScripts(
      html = trimmed,
      mask = requestedPeriodsMask,
      startPeriod = startPeriod,
      endPeriod = endPeriod,
      inheritedCampus = effectiveCampus,
      inheritedBuilding = selectedBuildingName,
    )
    if (fromScripts.isNotEmpty()) return fromScripts

    // 3. HTML <table> fallback
    val rows = JwxsAcademicParser.extractBestTableRowsInternal(trimmed, listOf("教室", "教室名称"), listOf("教学楼", "校区", "座位", "类型"))
    if (rows != null) {
      val header = rows.first()
      val roomCol = JwxsAcademicParser.findHeaderColInternal(header, listOf("教室名称", "教室", "教室号"))
      val bldCol = JwxsAcademicParser.findHeaderColInternal(header, listOf("教学楼", "楼宇"))
      val campusCol = JwxsAcademicParser.findHeaderColInternal(header, listOf("校区"))
      val seatCol = JwxsAcademicParser.findHeaderColInternal(header, listOf("座位数", "座位", "容量"))
      val typeCol = JwxsAcademicParser.findHeaderColInternal(header, listOf("教室类型", "类型"))

      val tableRooms = rows.drop(1).mapNotNull { row ->
        val room = row.getOrNull(roomCol).orEmpty().trim()
        if (room.isBlank() || room.contains("暂无")) return@mapNotNull null
        JwxsFreeClassroom(
          campusName = row.getOrNull(campusCol).orEmpty().trim().ifBlank { effectiveCampus },
          buildingName = row.getOrNull(bldCol).orEmpty().trim().ifBlank { selectedBuildingName },
          classroomName = room,
          seatCount = row.getOrNull(seatCol)?.filter(Char::isDigit)?.toIntOrNull() ?: 0,
          roomType = row.getOrNull(typeCol).orEmpty().trim(),
          freePeriodsMask = requestedPeriodsMask,
        )
      }
      if (tableRooms.isNotEmpty()) return tableRooms
    }

    // 4. Non-table HTML `data-*` classroom elements fallback
    return parseFreeClassroomsFromHtmlDataAttrs(
      html = trimmed,
      mask = requestedPeriodsMask,
      startPeriod = startPeriod,
      endPeriod = endPeriod,
      inheritedCampus = effectiveCampus,
      inheritedBuilding = selectedBuildingName,
    )
  }

  private val URP_TODAY_IF_SEAT_REGEX = Regex(
    """if\s*\(\s*['"]?(\d{1,4})['"]?\s*!=\s*(?:null|['"]["'])\s*\)\s*\{[^}]{0,200}?[（(]\s*(?:['"]\s*\+\s*)?\1(?:\s*\+\s*['"])?\s*[座人]?\s*[）)]""",
    RegexOption.IGNORE_CASE,
  )
  private val URP_TODAY_IF_COND_SEAT_REGEX = Regex(
    """if\s*\(\s*['"]?(\d{2,4})['"]?\s*!=\s*(?:null|['"]['"]|['"]null['"])""",
    RegexOption.IGNORE_CASE,
  )
  private val URP_TODAY_TBODY_PAREN_SEAT_REGEX = Regex(
    """tbody\s*\+=\s*['"][^'"]{0,80}?[（(]\s*(\d{1,4})\s*[座人]?\s*[）)][^'"]*['"]""",
    RegexOption.IGNORE_CASE,
  )
  private val SEAT_CONCAT_BRACKET_REGEX = Regex(
    """[（(]\s*['"]?\s*\+\s*['"]?(\d{1,4})['"]?\s*\+\s*['"]?\s*[座人]?\s*[）)]""",
  )
  private val ROOM_NAME_TRAILING_SEAT_REGEX = Regex(
    """^(.+?)\s*[（(]\s*(\d{1,4})\s*[座人]?\s*[）)]$""",
  )
  private val ROOM_FOLLOWED_BY_PAREN_SEAT_REGEX = Regex(
    """([A-Za-z0-9\u4e00-\u9fa5_-]{2,20})(?:\s|&nbsp;|<[^>]{1,80}>|['"\s+]){0,40}[（(]\s*(?:['"\s+]{0,6})?(\d{2,4})(?:['"\s+]{0,6})?\s*[座人]?\s*[）)]""",
    RegexOption.IGNORE_CASE,
  )
  private val SEAT_EXPLICIT_REGEX = Regex(
    """(?:座位数?|容量|容纳人数|skzws|kszws|bkzws|zws|zw|rnrs|jsrl|rl|rs|seatNum|seatCount|classCapacity|capacity|人数)\s*[:=：]?\s*(?:parseInt\s*\(\s*)?['"]?\s*(\d{2,4})""",
    RegexOption.IGNORE_CASE,
  )
  private val SEAT_SUFFIX_REGEX = Regex("""(\d{2,4})\s*(?:个?座位|座|人)""")
  private val SEAT_BRACKET_REGEX = Regex("""[(（\[]\s*(\d{2,4})\s*[座人]?\s*[)）\]]""")
  private val SEAT_TD_NUMBER_REGEX = Regex(
    """<td[^>]*>\s*(?:[^<]{0,24}?['"]\s*\+\s*)?(\d{2,4})(?:\s*[座人])?(?:\s*\+\s*['"][^<]{0,24}?)?\s*</td>""",
    RegexOption.IGNORE_CASE,
  )
  private val URP_CAMPUS_NAME_REGEX = Regex("""(?:东区|西区|北区|师范大学校区)""")
  private val ROOM_TYPE_KEYWORDS = listOf("多媒体教室", "多媒体", "智慧教室", "语音室", "实验室", "阶梯教室", "机房", "微机室", "绘图室", "普通教室")

  /**
   * Parses Tiangong New URP `/student/teachingResources/freeClassroom/today` JSP-unrolled script.
   * Tracks official URP building section headers & `jxlh` codes continuously across `var jsm` loops
   * (resets active building on period `tbody = ""` boundaries to prevent cross-period bleed),
   * and isolates each room's capacity/type extraction to its own `[prevJsmEnd, nextJsmStart)` lexical block.
   */
  private fun extractLargestScriptBlock(html: String): String? {
    var bestStart = -1
    var bestEnd = -1
    var cursor = 0
    while (cursor < html.length) {
      val openIdx = html.indexOf("<script", startIndex = cursor, ignoreCase = true)
      if (openIdx < 0) break
      val tagEnd = html.indexOf('>', startIndex = openIdx + 7)
      if (tagEnd < 0) break
      val closeIdx = html.indexOf("</script>", startIndex = tagEnd + 1, ignoreCase = true)
      if (closeIdx < 0) break
      val bodyStart = tagEnd + 1
      if ((closeIdx - bodyStart) > (bestEnd - bestStart)) {
        bestStart = bodyStart
        bestEnd = closeIdx
      }
      cursor = closeIdx + 9
    }
    return if (bestStart >= 0 && bestEnd > bestStart) html.substring(bestStart, bestEnd) else null
  }

  private fun parseFreeClassroomsFromUrpTodayScript(
    html: String,
    requestedPeriodsMask: String,
    startPeriod: Int,
    endPeriod: Int,
    knownBuildingNames: Collection<String>,
    effectiveCampusName: String,
    selectedBuildingName: String,
    buildingCodeToName: Map<String, String>,
  ): List<JwxsFreeClassroom> {
    if (!html.contains("var jsm", ignoreCase = true)) return emptyList()
    val largestScript = extractLargestScriptBlock(html) ?: return emptyList()
    val jsmStarts = ArrayList<Int>(512)
    val jsmEnds = ArrayList<Int>(512)
    val jsmNames = ArrayList<String>(512)
    URP_TODAY_JSM_REGEX.findAll(largestScript).forEach { m ->
      jsmStarts.add(m.range.first)
      jsmEnds.add(m.range.last + 1)
      jsmNames.add(m.groupValues[1].trim())
    }
    if (jsmStarts.isEmpty()) return emptyList()

    val headerSlice = largestScript.substring(0, largestScript.length.coerceAtMost(2048))
    val secStart = URP_TODAY_SEC_REGEX.find(headerSlice)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val secEnd = URP_TODAY_ESEC_REGEX.find(headerSlice)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val resetPositions = URP_TODAY_TBODY_RESET_REGEX.findAll(largestScript).map { it.range.first }.toList()

    val officialBuildings = (knownBuildingNames + TiangongUrpClassroomCatalog.allOfficialBuildingNames)
      .map { it.trim() }
      .filter { it.length >= 2 }
      .distinct()
      .sortedByDescending { it.length }

    // Pre-filter official building names that actually appear in this script so per-gap scan only checks present ones
    val presentBuildings = if (selectedBuildingName.isNotBlank()) {
      emptyList()
    } else {
      officialBuildings.filter { largestScript.contains(it) }
    }
    val maxGapWindow = if (selectedBuildingName.isNotBlank() || presentBuildings.isEmpty()) 420 else 2000

    data class AccRoom(
      val roomName: String,
      var campus: String,
      var building: String,
      var seats: Int,
      var roomType: String,
      val periods: MutableSet<Int> = LinkedHashSet(),
    )

    fun findLatestOfficialBuilding(segment: String): String? {
      if (presentBuildings.isNotEmpty()) {
        var bestPos = -1
        var bestName: String? = null
        for (name in presentBuildings) {
          val idx = segment.lastIndexOf(name)
          if (idx > bestPos) {
            bestPos = idx
            bestName = name
          }
        }
        if (bestName != null) return bestName
      }
      if (buildingCodeToName.isNotEmpty()) {
        URP_JXLH_CODE_REGEX.findAll(segment).lastOrNull()?.groupValues?.getOrNull(1)?.let { code ->
          buildingCodeToName[code]?.let { return it }
        }
      }
      return null
    }

    fun extractSeatCount(block: String, roomName: String): Int {
      val roomDigits = roomName.filter(Char::isDigit).toIntOrNull()
      fun isPlausibleSeat(v: Int): Boolean =
        v in 10..1500 && v != roomDigits && v !in 2020..2035

      val hasIf = block.contains("if")
      val hasParen = block.indexOf('(') >= 0 || block.indexOf('（') >= 0
      if (hasIf && hasParen) {
        URP_TODAY_IF_SEAT_REGEX.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
          ?.takeIf { it in 1..2000 }
          ?.let { return it }
      }
      if (hasParen && block.contains("tbody")) {
        URP_TODAY_TBODY_PAREN_SEAT_REGEX.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
          ?.takeIf { it in 1..2000 }
          ?.let { return it }
      }
      if (hasParen && block.indexOf('+') >= 0) {
        SEAT_CONCAT_BRACKET_REGEX.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
          ?.takeIf { it in 1..2000 }
          ?.let { return it }
      }
      if (hasIf) {
        URP_TODAY_IF_COND_SEAT_REGEX.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
          ?.takeIf(::isPlausibleSeat)
          ?.let { return it }
      }
      SEAT_EXPLICIT_REGEX.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.takeIf(::isPlausibleSeat)
        ?.let { return it }
      if (block.indexOf('座') >= 0 || block.indexOf('人') >= 0) {
        SEAT_SUFFIX_REGEX.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
          ?.takeIf(::isPlausibleSeat)
          ?.let { return it }
      }
      if (hasParen || block.indexOf('[') >= 0) {
        SEAT_BRACKET_REGEX.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
          ?.takeIf(::isPlausibleSeat)
          ?.let { return it }
      }
      if (block.contains("<td", ignoreCase = true)) {
        SEAT_TD_NUMBER_REGEX.findAll(block)
          .mapNotNull { it.groupValues[1].toIntOrNull() }
          .firstOrNull(::isPlausibleSeat)
          ?.let { return it }
      }
      return 0
    }

    val byKey = LinkedHashMap<String, AccRoom>(jsmStarts.size.coerceAtMost(256))
    var periodIdx = 0
    var currentPeriod = secStart ?: 1
    var lastPos = 0
    var activeBuilding = selectedBuildingName

    for (idx in jsmStarts.indices) {
      val pos = jsmStarts[idx]
      val rawRoomName = jsmNames[idx]
      if (rawRoomName.isBlank()) continue
      val inlineSeatMatch = ROOM_NAME_TRAILING_SEAT_REGEX.matchEntire(rawRoomName)
      val roomName = inlineSeatMatch?.groupValues?.getOrNull(1)?.trim()?.ifBlank { rawRoomName } ?: rawRoomName
      val inlineSeats = inlineSeatMatch?.groupValues?.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..2000 } ?: 0

      var periodAdvanced = false
      while (periodIdx < resetPositions.size && resetPositions[periodIdx] < pos) {
        if (resetPositions[periodIdx] > lastPos && lastPos > 0) {
          currentPeriod++
          periodAdvanced = true
        }
        periodIdx++
      }
      if (periodAdvanced && selectedBuildingName.isBlank()) {
        activeBuilding = ""
      }

      // Scan tight non-overlapping gap since previous room for period hint & building header
      val gapStart = lastPos.coerceAtLeast((pos - maxGapWindow).coerceAtLeast(0))
      val gap = largestScript.substring(gapStart, pos)
      if (gap.contains("id='h") || gap.contains("id=\"h") || gap.contains("$(") || gap.contains('第')) {
        URP_TODAY_PERIOD_ID_REGEX.findAll(gap).lastOrNull()?.let { pm ->
          val pNum = pm.groupValues[1].ifBlank { pm.groupValues[2].ifBlank { pm.groupValues[3] } }.toIntOrNull()
          if (pNum != null && pNum in 1..12 && (secStart == null || secEnd == null || pNum in secStart..secEnd)) {
            if (pNum != currentPeriod && selectedBuildingName.isBlank()) {
              activeBuilding = ""
            }
            currentPeriod = pNum
          }
        }
      }

      // Isolate this room's full forward lexical block `[pos, min(nextStart, nextReset))` (up to 1600 chars for JSP indentation)
      val prevEnd = if (idx > 0) jsmEnds[idx - 1] else 0
      val nextStart = if (idx + 1 < jsmStarts.size) jsmStarts[idx + 1] else largestScript.length
      val nextReset = if (periodIdx < resetPositions.size) resetPositions[periodIdx] else largestScript.length
      val preStart = prevEnd.coerceAtLeast((pos - 360).coerceAtLeast(0))
      val forwardEnd = minOf(nextStart, nextReset, (pos + 1600).coerceAtMost(largestScript.length)).coerceAtLeast(pos)
      val forwardBlock = largestScript.substring(pos, forwardEnd)
      val preBlock = if (preStart < pos) largestScript.substring(preStart, pos) else ""
      // For idx > 0, only inspect preBlock AFTER the previous room's last `tbody` write so we never steal its trailing seat count
      val isolatedPreBlock = if (idx == 0) {
        preBlock
      } else {
        val lastTbody = preBlock.lastIndexOf("tbody")
        if (lastTbody >= 0) {
          val semiAfterTbody = preBlock.indexOf(';', startIndex = lastTbody)
          if (semiAfterTbody in 0 until preBlock.lastIndex) preBlock.substring(semiAfterTbody + 1) else ""
        } else {
          ""
        }
      }
      lastPos = pos

      val detectedBuilding = if (selectedBuildingName.isNotBlank()) {
        selectedBuildingName
      } else {
        findLatestOfficialBuilding(gap)
          ?: findLatestOfficialBuilding(forwardBlock)
          ?: activeBuilding
      }
      if (detectedBuilding.isNotBlank()) {
        activeBuilding = detectedBuilding
      }
      val resolvedBuilding = detectedBuilding.ifBlank { "其他教室" }

      val campus = if (effectiveCampusName.isNotBlank()) {
        effectiveCampusName
      } else {
        URP_CAMPUS_NAME_REGEX.find(forwardBlock)?.value ?: URP_CAMPUS_NAME_REGEX.find(gap)?.value.orEmpty()
      }
      val seats = inlineSeats.takeIf { it > 0 }
        ?: extractSeatCount(forwardBlock, roomName).takeIf { it > 0 }
        ?: if (isolatedPreBlock.isNotEmpty()) extractSeatCount(isolatedPreBlock, roomName) else 0
      val rType = ROOM_TYPE_KEYWORDS.firstOrNull { forwardBlock.contains(it) }
        ?: if (isolatedPreBlock.isNotEmpty()) ROOM_TYPE_KEYWORDS.firstOrNull { isolatedPreBlock.contains(it) }.orEmpty() else ""

      val key = "${resolvedBuilding}_$roomName"
      val acc = byKey.getOrPut(key) {
        AccRoom(
          roomName = roomName,
          campus = campus,
          building = resolvedBuilding,
          seats = seats,
          roomType = rType,
        )
      }
      if (acc.campus.isBlank() && campus.isNotBlank()) acc.campus = campus
      if (acc.seats == 0 && seats > 0) acc.seats = seats
      if (acc.roomType.isBlank() && rType.isNotBlank()) acc.roomType = rType
      if (currentPeriod in 1..12) acc.periods += currentPeriod
    }

    if (byKey.isEmpty()) return emptyList()

    // Global fallback pass: if any room still has seatCount == 0, match `<roomName> (251)` anywhere in the script
    if (byKey.values.any { it.seats == 0 }) {
      val missingNames = byKey.values.filter { it.seats == 0 }.mapTo(HashSet()) { it.roomName }
      val seatByName = HashMap<String, Int>(missingNames.size)
      ROOM_FOLLOWED_BY_PAREN_SEAT_REGEX.findAll(largestScript).forEach { m ->
        val rName = m.groupValues[1].trim()
        if (rName in missingNames && rName !in seatByName) {
          val v = m.groupValues[2].toIntOrNull() ?: return@forEach
          val roomDigits = rName.filter(Char::isDigit).toIntOrNull()
          if (v in 10..1500 && v != roomDigits && v !in 2020..2035) {
            seatByName[rName] = v
          }
        }
      }
      if (seatByName.isNotEmpty()) {
        byKey.values.forEach { acc ->
          if (acc.seats == 0) seatByName[acc.roomName]?.let { acc.seats = it }
        }
      }
    }
    val allDetectedPeriods = byKey.values.flatMapTo(HashSet()) { it.periods }
    val requestedSet = if (startPeriod in 1..12 && endPeriod in startPeriod..12) (startPeriod..endPeriod).toSet() else emptySet()
    val overlapping = requestedSet.intersect(allDetectedPeriods)

    val filtered = if (allDetectedPeriods.size >= 2 && overlapping.isNotEmpty()) {
      byKey.values.filter { acc -> overlapping.all { it in acc.periods } }
        .ifEmpty { byKey.values.toList() }
    } else {
      byKey.values.toList()
    }

    return filtered.map { acc ->
      val sortedP = acc.periods.sorted()
      val periodBadge = if (sortedP.isNotEmpty() && secStart != null && secEnd != null) {
        if (sortedP.size == 1) "第${sortedP.first()}节空" else "${sortedP.first()}-${sortedP.last()}节空"
      } else {
        ""
      }
      val combinedType = listOf(acc.roomType, periodBadge).filter { it.isNotBlank() }.joinToString("·")
      val mask = if (acc.periods.isNotEmpty()) {
        buildString(10) { for (p in 1..10) append(if (p in acc.periods) '1' else '0') }
      } else {
        requestedPeriodsMask
      }
      JwxsFreeClassroom(
        campusName = acc.campus,
        buildingName = acc.building,
        classroomName = acc.roomName,
        seatCount = acc.seats,
        roomType = combinedType,
        freePeriodsMask = mask,
      )
    }
  }

  private fun parseFreeClassroomsFromScripts(
    html: String,
    mask: String,
    startPeriod: Int,
    endPeriod: Int,
    inheritedCampus: String,
    inheritedBuilding: String,
  ): List<JwxsFreeClassroom> {
    val out = LinkedHashMap<String, JwxsFreeClassroom>()
    val roomHints = listOf(
      "jasm", "jash", "classroomName", "classroomNumber", "jasName", "jasNumber",
      "jsmc", "jsm", "roomName", "jxlm", "jxlh", "teachingBuildingName", "skzws", "seatNum",
    )
    for (scriptMatch in SCRIPT_BLOCK_REGEX.findAll(html)) {
      val body = scriptMatch.groupValues[1]
      if (body.length < 30 || roomHints.none { body.contains(it, ignoreCase = true) }) continue

      for (assign in SCRIPT_VAR_ASSIGN_REGEX.findAll(body)) {
        val openIdx = assign.range.last
        val openCh = body[openIdx]
        val closeCh = if (openCh == '[') ']' else '}'
        val slice = JwxsAcademicParser.extractBalancedBracketSliceInternal(body, openIdx, openCh, closeCh) ?: continue
        if (slice.length < 25 || roomHints.none { slice.contains(it, ignoreCase = true) }) continue
        val el = parseJsonLenient(slice) ?: continue
        collectClassroomObjects(el, mask, startPeriod, endPeriod, inheritedCampus, inheritedBuilding, out)
        if (out.isNotEmpty()) return out.values.toList()
      }

      val pushSlices = extractRepeatedObjectLiterals(body, SCRIPT_PUSH_OBJ_REGEX)
        .ifEmpty { extractRepeatedObjectLiterals(body, SCRIPT_INDEX_OBJ_REGEX) }
      if (pushSlices.isNotEmpty()) {
        val joined = "[" + pushSlices.joinToString(",") + "]"
        val el = parseJsonLenient(joined)
        if (el != null) {
          collectClassroomObjects(el, mask, startPeriod, endPeriod, inheritedCampus, inheritedBuilding, out)
          if (out.isNotEmpty()) return out.values.toList()
        }
      }

      for (qm in SCRIPT_QUOTED_JSON_REGEX.findAll(body)) {
        val quoteCh = qm.groupValues[1][0]
        val quoteStart = body.indexOf(quoteCh, startIndex = qm.range.first)
        if (quoteStart < 0) continue
        val rawStr = extractQuotedJsString(body, quoteStart, quoteCh) ?: continue
        if (rawStr.length < 25 || roomHints.none { rawStr.contains(it, ignoreCase = true) }) continue
        val unescaped = rawStr.replace("\\\"", "\"").replace("\\'", "'").replace("\\\\", "\\")
        val el = parseJsonLenient(unescaped) ?: continue
        collectClassroomObjects(el, mask, startPeriod, endPeriod, inheritedCampus, inheritedBuilding, out)
        if (out.isNotEmpty()) return out.values.toList()
      }

      for (jp in SCRIPT_JSON_PARSE_REGEX.findAll(body)) {
        val unescaped = jp.groupValues[2].replace("\\\"", "\"").replace("\\'", "'").replace("\\\\", "\\")
        if (roomHints.none { unescaped.contains(it, ignoreCase = true) }) continue
        val el = parseJsonLenient(unescaped) ?: continue
        collectClassroomObjects(el, mask, startPeriod, endPeriod, inheritedCampus, inheritedBuilding, out)
        if (out.isNotEmpty()) return out.values.toList()
      }
    }
    return out.values.toList()
  }

  private fun parseFreeClassroomsFromHtmlDataAttrs(
    html: String,
    mask: String,
    startPeriod: Int,
    endPeriod: Int,
    inheritedCampus: String,
    inheritedBuilding: String,
  ): List<JwxsFreeClassroom> {
    val cleanHtml = SCRIPT_BLOCK_REGEX.replace(html, "")
    val out = LinkedHashMap<String, JwxsFreeClassroom>()
    val tagRegex = Regex("""<(?:div|li|tr|a|span|button)\b[^>]*\bdata-[^>]*>""", RegexOption.IGNORE_CASE)
    for (m in tagRegex.findAll(cleanHtml)) {
      val tag = m.value
      val attrs = LinkedHashMap<String, String>()
      for (a in DATA_ATTR_PAIR_REGEX.findAll(tag)) {
        attrs[a.groupValues[1].lowercase()] = JwxsAcademicParser.cleanHtmlCellInternal(a.groupValues[2])
      }
      if (attrs.isEmpty()) continue
      val room = listOf("data-jasm", "data-classroomname", "data-classroom", "data-room", "data-jsmc", "data-jsh", "data-jash", "data-jasname")
        .firstNotNullOfOrNull { attrs[it]?.takeIf(String::isNotBlank) }
        .orEmpty()
      if (room.isBlank()) continue
      val bld = listOf("data-jxlm", "data-jxlmc", "data-building", "data-buildingname", "data-teachingbuildingname")
        .firstNotNullOfOrNull { attrs[it]?.takeIf(String::isNotBlank) }
        .orEmpty()
        .ifBlank { inheritedBuilding }
      val campus = listOf("data-xqm", "data-xqmc", "data-campus", "data-campusname")
        .firstNotNullOfOrNull { attrs[it]?.takeIf(String::isNotBlank) }
        .orEmpty()
        .ifBlank { inheritedCampus }
      val seats = listOf("data-skzws", "data-zws", "data-seats", "data-seatnum", "data-capacity")
        .firstNotNullOfOrNull { attrs[it]?.filter(Char::isDigit)?.toIntOrNull() }
        ?: 0
      val type = listOf("data-jslxmc", "data-roomtype", "data-type", "data-lxmc")
        .firstNotNullOfOrNull { attrs[it]?.takeIf(String::isNotBlank) }
        .orEmpty()
      val freeAttr = listOf("data-kxjc", "data-freeperiods", "data-free").firstNotNullOfOrNull { attrs[it] }
      val busyAttr = listOf("data-zyjc", "data-busyperiods", "data-occupied").firstNotNullOfOrNull { attrs[it] }
      if (!matchesRequestedPeriodWindow(freeAttr, busyAttr, startPeriod, endPeriod)) continue
      val key = "${campus}_${bld}_$room"
      out.putIfAbsent(
        key,
        JwxsFreeClassroom(
          campusName = campus,
          buildingName = bld,
          classroomName = room,
          seatCount = seats,
          roomType = type,
          freePeriodsMask = mask,
        ),
      )
    }
    return out.values.toList()
  }

  private fun collectClassroomObjects(
    element: JsonElement,
    mask: String,
    startPeriod: Int,
    endPeriod: Int,
    inheritedCampus: String,
    inheritedBuilding: String,
    out: MutableMap<String, JwxsFreeClassroom>,
  ) {
    when (element) {
      is JsonArray -> element.forEach {
        collectClassroomObjects(it, mask, startPeriod, endPeriod, inheritedCampus, inheritedBuilding, out)
      }
      is JsonObject -> {
        val currentCampus = element.firstString("campusName", "xqm", "xqmc", "campus").ifBlank { inheritedCampus }
        val currentBld = element.firstString("teachingBuildingName", "jxlm", "jxlmc", "buildingName", "teachingBuilding").ifBlank { inheritedBuilding }
        val containerKeys = listOf("records", "data", "list", "rows", "pageData", "pageContext", "freeClassroomList", "classroomList", "classrooms", "rooms", "result", "children")
        for (key in containerKeys) {
          val child = element[key]
          if (child is JsonArray || child is JsonObject) {
            collectClassroomObjects(child, mask, startPeriod, endPeriod, currentCampus, currentBld, out)
          }
        }
        val idObj = element["id"] as? JsonObject
        val room = element.firstString("classroomName", "jasm", "jasName", "jsm", "jsmc", "roomName", "jsh", "jash", "jasNumber", "classroomNumber")
          .ifBlank { idObj?.firstString("classroomName", "jasm", "classroomNumber", "jsh", "jash").orEmpty() }
        if (room.isNotBlank()) {
          if (!isClassroomFreeForWindow(element, startPeriod, endPeriod)) return
          val bld = currentBld.ifBlank { idObj?.firstString("teachingBuildingName", "jxlm").orEmpty() }
          val seats = element.firstInt("seatNum", "skzws", "zws", "seatCount", "capacity", "classCapacity", "kszws") ?: 0
          val type = element.firstString("classroomTypeName", "jslxmc", "roomType", "lxmc", "typeName")
          val key = "${currentCampus}_${bld}_$room"
          out.putIfAbsent(
            key,
            JwxsFreeClassroom(
              campusName = currentCampus,
              buildingName = bld,
              classroomName = room,
              seatCount = seats,
              roomType = type,
              freePeriodsMask = mask,
            ),
          )
        } else {
          element.entries.forEach { (k, v) ->
            if (k !in containerKeys && !k.equals("id", ignoreCase = true) && (v is JsonArray || v is JsonObject)) {
              collectClassroomObjects(v, mask, startPeriod, endPeriod, currentCampus, currentBld, out)
            }
          }
        }
      }
      else -> Unit
    }
  }

  private fun isClassroomFreeForWindow(obj: JsonObject, startPeriod: Int, endPeriod: Int): Boolean {
    if (startPeriod !in 1..12 || endPeriod !in startPeriod..12) return true
    val freeText = obj.firstString("kxjc", "freePeriods", "freeJc", "freePeriodsMask")
    val busyText = obj.firstString("zyjc", "usedPeriods", "busyJc", "occupyPeriods")
    if (!matchesRequestedPeriodWindow(freeText, busyText, startPeriod, endPeriod)) return false
    val prefixes = listOf("jc", "s", "p", "section")
    for (prefix in prefixes) {
      val present = (1..10).count { obj.containsKey("$prefix$it") }
      if (present >= 4) {
        for (p in startPeriod..endPeriod) {
          val v = obj.firstString("$prefix$p").lowercase()
          if (v.contains("占") || v.contains("满") || v.contains("有课") || v == "busy" || v == "used") {
            return false
          }
        }
        return true
      }
    }
    return true
  }

  private fun matchesRequestedPeriodWindow(
    freeText: String?,
    busyText: String?,
    startPeriod: Int,
    endPeriod: Int,
  ): Boolean {
    if (startPeriod !in 1..12 || endPeriod !in startPeriod..12) return true
    if (!freeText.isNullOrBlank()) {
      val clean = freeText.trim()
      if (clean.length >= endPeriod && clean.all { it == '0' || it == '1' }) {
        return (startPeriod..endPeriod).all { p -> clean[p - 1] == '1' }
      }
      val freeNums = Regex("""\d+""").findAll(clean).mapNotNull { it.value.toIntOrNull() }.toSet()
      if (freeNums.isNotEmpty()) {
        return (startPeriod..endPeriod).all { it in freeNums }
      }
    }
    if (!busyText.isNullOrBlank()) {
      val clean = busyText.trim()
      if (clean.length >= endPeriod && clean.all { it == '0' || it == '1' }) {
        return (startPeriod..endPeriod).none { p -> clean[p - 1] == '1' }
      }
      val busyNums = Regex("""\d+""").findAll(clean).mapNotNull { it.value.toIntOrNull() }.toSet()
      if (busyNums.isNotEmpty()) {
        return (startPeriod..endPeriod).none { it in busyNums }
      }
    }
    return true
  }

  /**
   * Safely extracts a JS variable's assigned JSON string (`var xqList = '...'` / `"..."`)
   * OR bare array/object literal (`var xqList = [...]`) without truncating on escaped quotes.
   */
  private fun extractAssignedJsPayload(src: String, varName: String): String? {
    val declRegex = Regex("""(?:var|let|const)?\s*\b$varName\b\s*=\s*""")
    for (m in declRegex.findAll(src)) {
      var idx = m.range.last + 1
      while (idx < src.length && src[idx].isWhitespace()) idx++
      if (idx >= src.length) continue
      when (val ch = src[idx]) {
        '\'', '"' -> {
          val rawStr = extractQuotedJsString(src, idx, ch) ?: continue
          return rawStr
            .replace("\\\"", "\"")
            .replace("\\'", "'")
            .replace("\\\\", "\\")
        }
        '[', '{' -> {
          val close = if (ch == '[') ']' else '}'
          return JwxsAcademicParser.extractBalancedBracketSliceInternal(src, idx, ch, close)
        }
      }
    }
    return null
  }

  private fun parseJsonLenient(raw: String): JsonElement? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    return runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
      ?: runCatching { json.parseToJsonElement(JwxsAcademicParser.normalizeJsObjectArrayToJsonInternal(trimmed)) }.getOrNull()
  }

  private fun extractRepeatedObjectLiterals(body: String, triggerRegex: Regex): List<String> {
    val slices = mutableListOf<String>()
    for (m in triggerRegex.findAll(body)) {
      val openIdx = m.range.last
      val slice = JwxsAcademicParser.extractBalancedBracketSliceInternal(body, openIdx, '{', '}') ?: continue
      if (slice.length >= 16) slices += slice
      if (slices.size >= 4000) break
    }
    return slices
  }

  private fun extractQuotedJsString(src: String, quoteIdx: Int, quoteCh: Char): String? {
    if (quoteIdx !in src.indices || src[quoteIdx] != quoteCh) return null
    var escaped = false
    for (i in (quoteIdx + 1) until src.length) {
      val ch = src[i]
      if (escaped) {
        escaped = false
        continue
      }
      if (ch == '\\') {
        escaped = true
        continue
      }
      if (ch == quoteCh) {
        return src.substring(quoteIdx + 1, i)
      }
    }
    return null
  }

  private fun JsonObject.firstString(vararg keys: String): String {
    for (k in keys) {
      val p = this[k] as? JsonPrimitive ?: continue
      val v = p.contentOrNull?.trim().orEmpty()
      if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
    }
    return ""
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
