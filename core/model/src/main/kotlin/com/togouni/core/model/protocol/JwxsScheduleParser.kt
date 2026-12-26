package com.togouni.core.model.protocol

import com.togouni.core.model.BellSlot
import com.togouni.core.model.CourseSession
import com.togouni.core.model.GpaSummary
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.TermSchedule
import com.togouni.core.model.TianGongDefaultBells
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

object JwxsScheduleParser {
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  fun parseScheduleCallback(rawJson: String, weekOneMondayIso: String? = null): TermSchedule {
    val dto = json.decodeFromString<UrpScheduleCallbackDto>(rawJson)
    val bells = dto.jcsjbs.mapNotNull { slot ->
      val period = slot.jc.toIntOrNull() ?: return@mapNotNull null
      BellSlot(
        period = period,
        startTime = formatHhmm(slot.kssj),
        endTime = formatHhmm(slot.jssj),
      )
    }.sortedBy { it.period }.ifEmpty { TianGongDefaultBells.slots }

    val courses = dto.dateList.firstOrNull()?.selectCourseList
      ?: dto.xkxx.firstOrNull()?.values?.toList()
      ?: emptyList()

    var detectedTermCode = ""
    var maxWeek = 19
    val sessions = mutableListOf<CourseSession>()

    for (course in courses) {
      val term = course.id?.executiveEducationPlanNumber.orEmpty()
      if (detectedTermCode.isEmpty() && term.isNotBlank()) detectedTermCode = term

      val courseCode = course.id?.coureNumber.orEmpty()
      val seqNo = course.id?.coureSequenceNumber.orEmpty()

      course.timeAndPlaceList.forEachIndexed { idx, tp ->
        val lastActiveWeek = tp.classWeek.lastIndexOf('1') + 1
        if (lastActiveWeek > maxWeek) maxWeek = lastActiveWeek

        sessions += CourseSession(
          id = "${courseCode}_${seqNo}_${tp.classDay}_${tp.classSessions}_$idx",
          courseCode = courseCode,
          sequenceNumber = seqNo,
          courseName = course.courseName.ifBlank { tp.coureName },
          teacherName = course.attendClassTeacher.trim(),
          campusName = tp.campusName.trim(),
          buildingName = tp.teachingBuildingName.trim(),
          classroomName = tp.classroomName.trim(),
          dayOfWeek = tp.classDay,
          startPeriod = tp.classSessions,
          periodSpan = tp.continuingSession.coerceAtLeast(1),
          weekMask = tp.classWeek,
          weekDescription = tp.weekDescription,
          credit = course.unit,
          propertyName = course.coursePropertiesName.ifBlank { tp.coursePropertiesName },
        )
      }
    }

    return TermSchedule(
      termCode = detectedTermCode,
      totalWeeks = maxWeek,
      weekOneMondayIso = weekOneMondayIso,
      bellSlots = bells,
      sessions = sessions.sortedWith(compareBy<CourseSession> { it.dayOfWeek }.thenBy { it.startPeriod }),
    )
  }

  /**
   * Derives exact Week-1 Monday automatically from /main/queryMyProctorFull dated calendar items
   * combined with the parsed course schedule. Uses defensive JsonObject parsing and takes the
   * consensus (mode) Week-1 Monday across matched courses so one-off makeup/exam events don't skew it.
   */
  fun deriveWeekOneMondayIso(proctorFullJson: String, schedule: TermSchedule): String? {
    val root = runCatching { json.parseToJsonElement(proctorFullJson) as? JsonObject }.getOrNull() ?: return null
    val dataObj = root["data"] as? JsonObject ?: return null
    val dataListElem = dataObj["dataList"] ?: return null
    val arr: JsonArray = when (dataListElem) {
      is JsonArray -> dataListElem
      is JsonPrimitive -> {
        val raw = dataListElem.takeIf { it !is JsonNull }?.contentOrNull?.trim().orEmpty()
        if (raw.isBlank()) return null
        runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return null
      }
      else -> return null
    }
    if (arr.isEmpty()) return null

    data class ProctorItem(val id: String, val date: LocalDate)
    val items = arr.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
      val startStr = (obj["start"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
      val date = parseFlexibleIsoDate(startStr) ?: return@mapNotNull null
      ProctorItem(id = id, date = date)
    }
    if (items.isEmpty()) return null

    // Match earliest occurrence of each (courseId, dayOfWeek) against that session's first active week index.
    val sessionsByCourseKey = schedule.sessions.groupBy { "${it.courseCode}_${it.sequenceNumber}" }
    val earliestByCourseDay = items
      .filter { it.id.isNotBlank() }
      .groupBy { it.id to it.date.dayOfWeek.value }
      .mapValues { (_, list) -> list.minBy { it.date }.date }

    val candidateVotes = mutableMapOf<LocalDate, Int>()
    for ((key, earliestEventDate) in earliestByCourseDay) {
      val (courseId, dow) = key
      val firstWeekIdx = sessionsByCourseKey[courseId]
        ?.filter { it.dayOfWeek == dow }
        ?.map { it.weekMask.indexOf('1') }
        ?.filter { it >= 0 }
        ?.minOrNull()
        ?: continue
      val eventMonday = earliestEventDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
      val derivedWeekOne = eventMonday.minusWeeks(firstWeekIdx.toLong())
      candidateVotes[derivedWeekOne] = (candidateVotes[derivedWeekOne] ?: 0) + 1
    }

    val consensus = candidateVotes.entries
      .sortedWith(compareByDescending<Map.Entry<LocalDate, Int>> { it.value }.thenBy { it.key })
      .firstOrNull()
      ?.key
    return consensus?.toString()
  }

  private val ANCHORED_INDEX_WEEK_REGEX = Regex("""(?:学年|学期)[^<]{0,36}第\s*(\d{1,2})\s*周""")

  fun extractCurrentWeekFromHtml(html: String): Int? {
    val week = ANCHORED_INDEX_WEEK_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
    return week.takeIf { it in 1..25 }
  }

  fun weekOneMondayFromCurrentWeek(currentWeek: Int, today: LocalDate = LocalDate.now(CHINA_ZONE)): String {
    val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return thisMonday.minusWeeks((currentWeek.coerceAtLeast(1) - 1).toLong()).toString()
  }

  private fun parseFlexibleIsoDate(raw: String): LocalDate? {
    val datePart = raw.substringBefore(' ').substringBefore('T').trim()
    val parts = datePart.split('-')
    if (parts.size != 3) return null
    val y = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    val d = parts[2].toIntOrNull() ?: return null
    return runCatching { LocalDate.of(y, m, d) }.getOrNull()
  }

  fun sanitizeGpaName(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return "平均学分绩点"
    if (trimmed.contains("??") || trimmed.contains('\uFFFD')) {
      return when {
        trimmed.startsWith("4") -> "4分制平均学分绩点"
        trimmed.startsWith("5") -> "5分制平均学分绩点"
        else -> "平均学分绩点"
      }
    }
    return trimmed
  }

  fun parseAcademicInfo(rawJson: String): GpaSummary? {
    val list = json.decodeFromString<List<UrpAcademicInfoDto>>(rawJson)
    val first = list.firstOrNull() ?: return null
    return GpaSummary(
      gpaName = sanitizeGpaName(first.gpaName),
      gpa = first.gpa,
      totalCourses = first.courseNum,
      passedCourses = first.coursePas,
      termCode = first.zxjxjhh,
      isHoliday = first.zxjxjhh == "0",
    )
  }

  private val CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
  private val SCRIPT_STYLE_REGEX = Regex("""<(script|style)\b[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val SCRIPT_BODY_REGEX = Regex("""<script\b[^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val TABLE_REGEX = Regex("""<table\b[^>]*>(.*?)</table>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val ROW_REGEX = Regex("""<tr\b[^>]*>(.*?)</tr>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val CELL_REGEX = Regex("""<t[hd]\b[^>]*>(.*?)</t[hd]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val TAG_REGEX = Regex("""<[^>]+>""")
  private val BLOCK_BREAK_REGEX = Regex("""(?i)<br\s*/?>|</(?:p|div|li|tr|h[1-6]|dt|dd|section|article)>""")
  private val TIMELINE_ITEM_START_REGEX = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\btimeline-item\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
  private val WIDGET_BOX_START_REGEX = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\bwidget-box\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
  private val WIDGET_HEADER_REGEX = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\bwidget-header\b[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val WIDGET_BODY_START_REGEX = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\bwidget-(?:body|main)\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
  private val HEADING_REGEX = Regex("""<h[1-6]\b[^>]*>(.*?)</h[1-6]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val LEADING_COURSE_CODE_REGEX = Regex("""^\s*[(（\[]\s*([A-Za-z0-9]{4,18}(?:[-_][A-Za-z0-9]{1,8})?)\s*[)）\]]\s*""")
  private val EXAM_DATETIME_REGEX = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?(?:[^\d]{0,20}(\d{1,2}):(\d{2}))?""")
  private val EXAM_COMPACT_DATE_REGEX = Regex("""(?<!\d)(20\d{2})(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])(?!\d)""")
  private val EXAM_TIME_HHMM_REGEX = Regex("""(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?!\d)""")
  private val EXAM_TIME_RANGE_REGEX = Regex("""(?<!\d)([01]?\d|2[0-3]):([0-5]\d)\s*[-–—~～至]\s*([01]?\d|2[0-3]):([0-5]\d)(?!\d)""")
  private val TRAILING_ZERO_SECONDS_REGEX = Regex("""((?:[01]?\d|2[0-3]):[0-5]\d):00\b""")
  private val EXAM_LABELED_FIELD_REGEX = Regex(
    """(课程编号|课程序号|课程号|课程名称|考试科目|课程名|考试名称|考试批次|考试时间|考试日期|考试时段|时间|考试地点|考场地点|考试教室|地点|考场|教室|座位号|座号|座位|准考证号|考试提示信息|考试提示|提示信息|备注|考试方式)\s*[:：]""",
  )
  private val EXAM_COURSE_HEADERS = listOf("课程名称", "考试科目", "课程", "科目")
  private val EXAM_TIME_HEADERS = listOf("考试时间", "考试日期", "时间", "日期")
  private val EXAM_PLACE_HEADERS = listOf("考试地点", "考场", "地点", "教室")
  private val EXAM_SEAT_HEADERS = listOf("座位号", "座位", "座号")
  private val EXAM_NAME_HEADERS = listOf("考试名称", "考试批次", "场次", "批次", "类型")
  private val EXAM_NAV_NOISE_TITLES = listOf("考试时间轴", "选择显示风格", "时间轴模式", "日历模式", "考务管理", "考试安排", "考试成绩", "首页")

  /**
   * Parses Tiangong New URP exam payloads into structured [JwxsExamItem]s.
   * Supports:
   * 1. New URP Ace Admin timeline/widget cards (`/student/examinationManagement/examPlan/index`)
   * 2. Generic labeled key-value HTML/text blocks
   * 3. Standard HTML `<table>` schedules (script-stripped)
   * 4. JSON / FullCalendar `/examPlan/detail` / inline `<script>` payloads
   */
  fun parseExamScheduleHtml(html: String): List<JwxsExamItem> = parseExamSchedulePayload(html)

  fun parseExamSchedulePayload(raw: String): List<JwxsExamItem> {
    if (raw.isBlank()) return emptyList()
    val trimmed = raw.trimStart()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      return parseExamScheduleJson(trimmed)
    }

    val htmlWithoutScripts = SCRIPT_STYLE_REGEX.replace(raw, " ")
    val timelineExams = parseExamTimelineCardsHtml(htmlWithoutScripts, timelineOnly = true)
    if (timelineExams.isNotEmpty()) return timelineExams

    val tableExams = parseExamHtmlTables(htmlWithoutScripts)
    if (tableExams.isNotEmpty()) return tableExams

    val widgetBoxExams = parseExamTimelineCardsHtml(htmlWithoutScripts, timelineOnly = false)
    if (widgetBoxExams.isNotEmpty()) return widgetBoxExams

    val labeledBlockExams = parseExamLabeledBlocksHtml(htmlWithoutScripts)
    if (labeledBlockExams.isNotEmpty()) return labeledBlockExams

    val scriptExams = parseExamFromInlineScripts(raw)
    if (scriptExams.isNotEmpty()) return scriptExams

    return emptyList()
  }

  private fun parseExamTimelineCardsHtml(
    htmlWithoutScripts: String,
    timelineOnly: Boolean,
  ): List<JwxsExamItem> {
    val startMatches = if (timelineOnly) {
      TIMELINE_ITEM_START_REGEX.findAll(htmlWithoutScripts).toList()
    } else {
      WIDGET_BOX_START_REGEX.findAll(htmlWithoutScripts).toList()
    }
    if (startMatches.isEmpty()) return emptyList()

    val parsed = LinkedHashMap<String, JwxsExamItem>()
    startMatches.forEachIndexed { idx, match ->
      val start = match.range.first
      val end = if (idx + 1 < startMatches.size) {
        startMatches[idx + 1].range.first
      } else {
        (start + 5_000).coerceAtMost(htmlWithoutScripts.length)
      }
      val block = htmlWithoutScripts.substring(start, end)
      if (!timelineOnly && block.contains("<table", ignoreCase = true)) return@forEachIndexed
      val compactDate = EXAM_COMPACT_DATE_REGEX.find(block)?.value
      val bodyStartMatch = WIDGET_BODY_START_REGEX.find(block)
      val headerChunk = if (bodyStartMatch != null) {
        block.substring(0, bodyStartMatch.range.first)
      } else {
        WIDGET_HEADER_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty()
      }
      val bodyChunk = if (bodyStartMatch != null) {
        block.substring(bodyStartMatch.range.last + 1)
      } else {
        block
      }

      val rawHeaderTitle = HEADING_REGEX.find(headerChunk)?.groupValues?.getOrNull(1)?.let(::cleanHtmlCell)
        ?.takeIf { it.isNotBlank() }
        ?: WIDGET_HEADER_REGEX.find(headerChunk)?.groupValues?.getOrNull(1)?.let(::cleanHtmlCell)
          ?.takeIf { it.isNotBlank() }
        ?: htmlToCleanLines(headerChunk).lastOrNull { isPlausibleExamTitle(it) }.orEmpty()

      val bodyLines = htmlToCleanLines(bodyChunk)
      val fields = extractLabeledExamFields(bodyLines)
      val rawCourse = fields.courseName.ifBlank { rawHeaderTitle }
      val courseCode = fields.courseCode.ifBlank { extractLeadingCourseCode(rawCourse) }
      val courseName = normalizeExamCourseName(rawCourse)
      val examName = fields.examName
      val timeText = enrichExamTimeText(
        candidateTime = fields.timeText,
        fallbackLines = bodyLines,
        compactDate = compactDate,
      )
      val place = fields.place
      val seat = fields.seat

      if (courseName.isBlank() && timeText.isBlank()) return@forEachIndexed
      if (isNoExamPlaceholder(courseName) || isNoExamPlaceholder(timeText)) return@forEachIndexed
      if (timeText.isBlank() && place.isBlank() && examName.isBlank()) return@forEachIndexed

      putExamItem(
        out = parsed,
        courseName = courseName,
        examName = examName,
        timeText = timeText,
        place = place,
        seat = seat,
        fallbackCompactDate = compactDate,
        courseCode = courseCode,
        examNotice = fields.examNotice,
        admissionTicket = fields.admissionTicket,
      )
    }
    return parsed.values.sortedBy { it.startEpochMs ?: Long.MAX_VALUE }
  }

  private fun parseExamLabeledBlocksHtml(htmlWithoutScripts: String): List<JwxsExamItem> {
    val lines = htmlToCleanLines(htmlWithoutScripts)
    if (lines.isEmpty()) return emptyList()

    val anchorIndices = lines.indices.filter { i ->
      val line = lines[i]
      line.contains("考试名称：") || line.contains("考试名称:") ||
        line.contains("考试时间：") || line.contains("考试时间:")
    }
    if (anchorIndices.isEmpty()) return emptyList()

    // Group consecutive exam-field anchors belonging to the same card, regardless of whether
    // 考试名称 or 考试时间 appears first, and split when the same anchor kind repeats.
    val cardStarts = mutableListOf<Int>()
    var sawNameInCard = false
    var sawTimeInCard = false
    for (idx in anchorIndices) {
      val line = lines[idx]
      val hasName = line.contains("考试名称：") || line.contains("考试名称:")
      val hasTime = line.contains("考试时间：") || line.contains("考试时间:")
      val prev = cardStarts.lastOrNull()
      val isNewCard = prev == null ||
        idx - prev > 5 ||
        (hasName && sawNameInCard) ||
        (hasTime && sawTimeInCard)
      if (isNewCard) {
        cardStarts += idx
        sawNameInCard = hasName
        sawTimeInCard = hasTime
      } else {
        if (hasName) sawNameInCard = true
        if (hasTime) sawTimeInCard = true
      }
    }

    val parsed = LinkedHashMap<String, JwxsExamItem>()
    cardStarts.forEachIndexed { pos, anchorIdx ->
      val nextAnchor = if (pos + 1 < cardStarts.size) cardStarts[pos + 1] else (anchorIdx + 10).coerceAtMost(lines.size)
      // Look back up to 3 lines before this card's first anchor for the course title and optional compact date.
      val lookbackStart = (anchorIdx - 3).coerceAtLeast(if (pos > 0) cardStarts[pos - 1] + 2 else 0)
      var candidateTitle = ""
      var compactDate: String? = null
      for (j in (anchorIdx - 1) downTo lookbackStart) {
        val line = lines[j]
        if (compactDate == null) {
          compactDate = EXAM_COMPACT_DATE_REGEX.find(line)?.value
        }
        if (candidateTitle.isBlank() && !EXAM_LABELED_FIELD_REGEX.containsMatchIn(line) && isPlausibleExamTitle(line)) {
          candidateTitle = line
        }
      }
      val sliceEnd = nextAnchor.coerceAtMost(anchorIdx + 10)
      val bodyLines = lines.subList(anchorIdx, sliceEnd)
      val fields = extractLabeledExamFields(bodyLines)
      val rawCourse = fields.courseName.ifBlank { candidateTitle }
      val courseCode = fields.courseCode.ifBlank { extractLeadingCourseCode(rawCourse) }
      val courseName = normalizeExamCourseName(rawCourse)
      val timeText = enrichExamTimeText(
        candidateTime = fields.timeText,
        fallbackLines = bodyLines,
        compactDate = compactDate,
      )
      if (courseName.isBlank() && timeText.isBlank()) return@forEachIndexed
      if (isNoExamPlaceholder(courseName) || isNoExamPlaceholder(timeText)) return@forEachIndexed
      if (timeText.isBlank() && fields.place.isBlank() && fields.examName.isBlank()) return@forEachIndexed

      putExamItem(
        out = parsed,
        courseName = courseName,
        examName = fields.examName,
        timeText = timeText,
        place = fields.place,
        seat = fields.seat,
        fallbackCompactDate = compactDate,
        courseCode = courseCode,
        examNotice = fields.examNotice,
        admissionTicket = fields.admissionTicket,
      )
    }
    return parsed.values.sortedBy { it.startEpochMs ?: Long.MAX_VALUE }
  }

  private fun parseExamHtmlTables(htmlWithoutScripts: String): List<JwxsExamItem> {
    var best = emptyList<JwxsExamItem>()
    for (tableMatch in TABLE_REGEX.findAll(htmlWithoutScripts)) {
      val rows = ROW_REGEX.findAll(tableMatch.groupValues[1]).map { tr ->
        CELL_REGEX.findAll(tr.groupValues[1]).map { cell -> cleanHtmlCell(cell.groupValues[1]) }.toList()
      }.filter { it.isNotEmpty() }.toList()
      if (rows.size < 2) continue

      var headerIdx = -1
      var courseCol = -1
      var timeCol = -1
      var placeCol = -1
      var seatCol = -1
      var nameCol = -1

      for (rIdx in rows.indices.take(3)) {
        val header = rows[rIdx]
        val c = findHeaderCol(header, EXAM_COURSE_HEADERS)
        val t = findHeaderCol(header, EXAM_TIME_HEADERS)
        if (c >= 0 && t >= 0) {
          headerIdx = rIdx
          courseCol = c
          timeCol = t
          placeCol = findHeaderCol(header, EXAM_PLACE_HEADERS)
          seatCol = findHeaderCol(header, EXAM_SEAT_HEADERS)
          nameCol = findHeaderCol(header, EXAM_NAME_HEADERS)
          break
        }
      }
      if (headerIdx < 0) continue

      val parsed = LinkedHashMap<String, JwxsExamItem>()
      for (rIdx in (headerIdx + 1) until rows.size) {
        val row = rows[rIdx]
        val rawCourse = row.getOrNull(courseCol).orEmpty().trim()
        val courseCode = extractLeadingCourseCode(rawCourse)
        val course = normalizeExamCourseName(rawCourse)
        val timeText = row.getOrNull(timeCol).orEmpty().trim()
        if (course.isBlank() && timeText.isBlank()) continue
        if (isNoExamPlaceholder(course) || isNoExamPlaceholder(timeText)) continue
        val place = row.getOrNull(placeCol).orEmpty().trim()
        val seat = row.getOrNull(seatCol).orEmpty().trim()
        val examName = row.getOrNull(nameCol).orEmpty().trim()
        putExamItem(
          out = parsed,
          courseName = course,
          examName = examName,
          timeText = timeText,
          place = place,
          seat = seat,
          courseCode = courseCode,
        )
      }
      if (parsed.size > best.size) {
        best = parsed.values.toList()
      }
    }
    return best.sortedBy { it.startEpochMs ?: Long.MAX_VALUE }
  }

  private fun parseExamFromInlineScripts(rawHtml: String): List<JwxsExamItem> {
    val parsed = LinkedHashMap<String, JwxsExamItem>()
    for (scriptMatch in SCRIPT_BODY_REGEX.findAll(rawHtml)) {
      val script = scriptMatch.groupValues[1]
      if (script.length < 20) continue
      val hasExamSignal = script.contains("考试时间") ||
        script.contains("考试名称") ||
        script.contains("examPlan", ignoreCase = true) ||
        script.contains("ksmc", ignoreCase = true) ||
        script.contains("ksrq", ignoreCase = true) ||
        script.contains("events", ignoreCase = true)
      if (!hasExamSignal) continue

      // Try embedded JSON arrays (e.g. FullCalendar `events: [...]` or `var examList = [...]`).
      var idx = 0
      while (idx < script.length) {
        val bracketIdx = script.indexOf('[', idx)
        if (bracketIdx < 0) break
        val slice = JwxsAcademicParser.extractBalancedBracketSliceInternal(script, bracketIdx, '[', ']')
        if (slice != null && slice.length in 10..200_000 && slice.contains('{')) {
          val normalizedJson = JwxsAcademicParser.normalizeJsObjectArrayToJsonInternal(slice)
          val items = parseExamScheduleJson(normalizedJson)
          items.forEach { parsed.putIfAbsent(it.id, it) }
          idx = bracketIdx + slice.length
        } else {
          idx = bracketIdx + 1
        }
      }
    }
    return parsed.values.sortedBy { it.startEpochMs ?: Long.MAX_VALUE }
  }

  private fun parseExamScheduleJson(rawJson: String): List<JwxsExamItem> {
    val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
    val parsed = LinkedHashMap<String, JwxsExamItem>()

    fun JsonObject.str(vararg keys: String): String {
      for (k in keys) {
        val v = this[k] as? JsonPrimitive ?: continue
        if (v is JsonNull) continue
        val s = v.contentOrNull?.trim().orEmpty()
        if (s.isNotBlank() && !s.equals("null", ignoreCase = true)) return s
      }
      return ""
    }

    fun walk(el: kotlinx.serialization.json.JsonElement) {
      when (el) {
        is JsonArray -> el.forEach(::walk)
        is JsonObject -> {
          val ext = el["extendedProps"] as? JsonObject
          val rawTitle = el.str("courseName", "coureName", "kcm", "kcmc", "course", "subject", "title")
            .ifBlank { ext?.str("courseName", "kcm", "kcmc", "title").orEmpty() }
          val examName = el.str("examName", "ksmc", "ksbatch", "batchName", "examType", "typeName")
            .ifBlank { ext?.str("examName", "ksmc").orEmpty() }
          val dateStr = el.str("examDate", "ksrq", "date")
          val rawTime = el.str("examTime", "kssj", "timeText", "time", "ksqzsj", "sjd", "timePeriod", "ksTime", "startTime", "start")
            .ifBlank { ext?.str("examTime", "kssj", "timeText", "sjd", "startTime").orEmpty() }
          val clockStartStr = el.str("kskssj", "examStartTime", "beginTime")
            .ifBlank { ext?.str("kskssj", "examStartTime", "beginTime").orEmpty() }
          val endStr = el.str("ksjssj", "examEndTime", "endTime", "jssj", "end")
            .ifBlank { ext?.str("ksjssj", "examEndTime", "endTime", "jssj").orEmpty() }
          val weekStr = el.str("kszc", "zc", "weekName", "week").let { w ->
            if (w.isNotBlank() && w.all { it.isDigit() }) "${w}周" else w
          }
          val campus = el.str("xqm", "campusName")
          val building = el.str("jxlm", "teachingBuildingName")
          val room = el.str("examPlace", "place", "ksdd", "dd", "ksjs", "classroomName", "classroom", "jsm", "ksm", "location", "address")
            .ifBlank { ext?.str("examPlace", "place", "location", "classroomName", "jsm").orEmpty() }
          val seat = el.str("seat", "seatNo", "seatNum", "zwh", "kszh")
            .ifBlank { ext?.str("seat", "seatNo", "zwh").orEmpty() }
          val ticket = el.str("admissionTicket", "ticketNo", "zkzh")
            .ifBlank { ext?.str("admissionTicket", "ticketNo", "zkzh").orEmpty() }
          val notice = el.str("examNotice", "examTips", "kstsxx", "ksbz", "tips", "notice")
            .ifBlank { ext?.str("examNotice", "examTips", "kstsxx", "tips").orEmpty() }
          val jsonCourseCode = buildList {
            el.str("courseCode", "courseNumber", "kch").takeIf { it.isNotBlank() }?.let(::add)
            el.str("sequenceNumber", "seqNo", "kxh").takeIf { it.isNotBlank() }?.let(::add)
          }.joinToString("-")
          val description = el.str("description", "content", "remark", "bz")

          val descFields = if (description.isNotBlank() && EXAM_LABELED_FIELD_REGEX.containsMatchIn(description)) {
            extractLabeledExamFields(htmlToCleanLines(description))
          } else {
            null
          }

          val combinedPlace = buildList {
            if (campus.isNotBlank() && !room.contains(campus)) add(campus)
            if (building.isNotBlank() && !room.contains(building)) add(building)
            if (room.isNotBlank()) add(room)
          }.joinToString(" ").ifBlank { descFields?.place.orEmpty() }

          val formattedStart = TRAILING_ZERO_SECONDS_REGEX.replace(rawTime.replace('T', ' ').trim(), "$1")
          val startClockHint = TRAILING_ZERO_SECONDS_REGEX.replace(clockStartStr.trim(), "$1")
          val endClock = EXAM_TIME_HHMM_REGEX.find(endStr)?.value.orEmpty()
          var mergedTime = buildString {
            if (weekStr.isNotBlank() && !formattedStart.contains(weekStr)) {
              append(weekStr).append(' ')
            }
            if (dateStr.isNotBlank() && !formattedStart.contains(dateStr)) {
              append(dateStr)
              if (formattedStart.isNotBlank()) append(' ')
            }
            append(formattedStart)
            if (startClockHint.isNotBlank() && !EXAM_TIME_HHMM_REGEX.containsMatchIn(this)) {
              if (isNotEmpty()) append(' ')
              append(startClockHint)
            }
            if (endClock.isNotBlank() && EXAM_TIME_HHMM_REGEX.containsMatchIn(this) && !EXAM_TIME_RANGE_REGEX.containsMatchIn(this)) {
              append('-').append(endClock)
            }
          }.trim()

          // If JSON only carried a bare date (e.g. FullCalendar all-day `start: "2027-01-11"`),
          // prefer richer labeled time from description (`考试时间：20周 2027-01-11 星期一 10:30-12:10`).
          val descTime = descFields?.timeText.orEmpty()
          if (mergedTime.isBlank() || (!EXAM_TIME_HHMM_REGEX.containsMatchIn(mergedTime) && EXAM_TIME_HHMM_REGEX.containsMatchIn(descTime))) {
            mergedTime = descTime.ifBlank { mergedTime }
          }

          val rawCourseWithCode = rawTitle.ifBlank { descFields?.courseName.orEmpty() }
          val resolvedCourseCode = jsonCourseCode.ifBlank { descFields?.courseCode.orEmpty() }
            .ifBlank { extractLeadingCourseCode(rawCourseWithCode) }
          val resolvedCourse = normalizeExamCourseName(rawCourseWithCode)
          val resolvedExamName = examName.ifBlank { descFields?.examName.orEmpty() }
          val resolvedSeat = seat.ifBlank { descFields?.seat.orEmpty() }
          val resolvedNotice = notice.takeUnless { it == "无" || it == "--" || it == "-" }.orEmpty()
            .ifBlank { descFields?.examNotice.orEmpty() }
          val resolvedTicket = ticket.takeUnless { it == "无" || it == "--" || it == "-" }.orEmpty()
            .ifBlank { descFields?.admissionTicket.orEmpty() }

          val looksLikeExam = resolvedCourse.isNotBlank() &&
            !isNoExamPlaceholder(resolvedCourse) &&
            (mergedTime.isNotBlank() || combinedPlace.isNotBlank() || resolvedExamName.isNotBlank()) &&
            (parseExamStartEpochMs(mergedTime) != null || resolvedExamName.isNotBlank() || combinedPlace.isNotBlank())

          if (looksLikeExam) {
            putExamItem(
              out = parsed,
              courseName = resolvedCourse,
              examName = resolvedExamName,
              timeText = mergedTime,
              place = combinedPlace,
              seat = resolvedSeat,
              courseCode = resolvedCourseCode,
              examNotice = resolvedNotice,
              admissionTicket = resolvedTicket,
            )
          } else {
            el.values.forEach { child ->
              if (child is JsonArray || child is JsonObject) walk(child)
            }
          }
        }
        else -> Unit
      }
    }

    walk(root)
    return parsed.values.sortedBy { it.startEpochMs ?: Long.MAX_VALUE }
  }

  private data class LabeledExamFields(
    val courseName: String = "",
    val courseCode: String = "",
    val examName: String = "",
    val timeText: String = "",
    val place: String = "",
    val seat: String = "",
    val examNotice: String = "",
    val admissionTicket: String = "",
  )

  private fun extractLabeledExamFields(lines: List<String>): LabeledExamFields {
    var courseName = ""
    var courseCode = ""
    var examName = ""
    var timeText = ""
    var place = ""
    var seat = ""
    var examNotice = ""
    var admissionTicket = ""

    fun assignField(label: String, rawValue: String) {
      val value = rawValue.trim().trimEnd('；', ';', '，', ',')
      if (value.isBlank() || value == "无" || value == "--" || value == "-") return
      when (label) {
        "课程编号", "课程序号", "课程号" -> if (courseCode.isBlank()) courseCode = value
        "课程名称", "考试科目", "课程名" -> if (courseName.isBlank()) courseName = value
        "考试名称", "考试批次" -> if (examName.isBlank()) examName = value
        "考试时间", "考试日期", "考试时段", "时间" -> {
          if (timeText.isBlank()) {
            timeText = value
          } else if (!EXAM_TIME_HHMM_REGEX.containsMatchIn(timeText) && EXAM_TIME_HHMM_REGEX.containsMatchIn(value)) {
            timeText = "$timeText $value".trim()
          }
        }
        "考试地点", "考场地点", "考试教室", "地点", "考场", "教室" -> if (place.isBlank()) place = value
        "座位号", "座号", "座位" -> if (seat.isBlank()) seat = value
        "准考证号" -> if (admissionTicket.isBlank()) admissionTicket = value
        "考试提示信息", "考试提示", "提示信息", "备注" -> if (examNotice.isBlank()) examNotice = value
      }
    }

    for (i in lines.indices) {
      val line = lines[i]
      val matches = EXAM_LABELED_FIELD_REGEX.findAll(line).toList()
      if (matches.isEmpty()) continue
      matches.forEachIndexed { idx, m ->
        val label = m.groupValues[1]
        val valueStart = m.range.last + 1
        val valueEnd = if (idx + 1 < matches.size) matches[idx + 1].range.first else line.length
        var rawVal = line.substring(valueStart, valueEnd).trim()
        if (idx == matches.lastIndex) {
          val continuations = mutableListOf<String>()
          var look = i + 1
          while (look < lines.size && continuations.size < 3) {
            val nextLine = lines[look]
            if (nextLine.isBlank() || EXAM_LABELED_FIELD_REGEX.containsMatchIn(nextLine)) break
            // For empty-value labels (like <dt>考试时间：</dt><dd>20周</dd><dd>2027-01-11 10:30-12:10</dd>),
            // or time labels split across lines, join consecutive non-label fragments.
            if (rawVal.isBlank() || (label in setOf("考试时间", "考试日期", "考试时段", "时间") && !EXAM_TIME_HHMM_REGEX.containsMatchIn(rawVal))) {
              continuations += nextLine
              look++
            } else {
              break
            }
          }
          if (continuations.isNotEmpty()) {
            rawVal = (listOf(rawVal) + continuations).filter { it.isNotBlank() }.joinToString(" ")
          }
        }
        assignField(label, rawVal)
      }
    }
    return LabeledExamFields(
      courseName = courseName,
      courseCode = courseCode,
      examName = examName,
      timeText = timeText,
      place = place,
      seat = seat,
      examNotice = examNotice,
      admissionTicket = admissionTicket,
    )
  }

  private fun enrichExamTimeText(
    candidateTime: String,
    fallbackLines: List<String>,
    compactDate: String?,
  ): String {
    var result = candidateTime.trim()
    if (result.isBlank()) {
      // Fallback: find any line in the card containing a full date+clock or clock range
      val lineWithClock = fallbackLines.firstOrNull { l ->
        EXAM_TIME_RANGE_REGEX.containsMatchIn(l) || (EXAM_DATETIME_REGEX.containsMatchIn(l) && EXAM_TIME_HHMM_REGEX.containsMatchIn(l))
      }
      if (lineWithClock != null) {
        result = EXAM_LABELED_FIELD_REGEX.replaceFirst(lineWithClock, "").trim()
      }
    } else if (!EXAM_TIME_HHMM_REGEX.containsMatchIn(result)) {
      val clockRange = fallbackLines.firstNotNullOfOrNull { EXAM_TIME_RANGE_REGEX.find(it)?.value }
        ?: fallbackLines.firstNotNullOfOrNull { EXAM_TIME_HHMM_REGEX.find(it)?.value }
      if (!clockRange.isNullOrBlank()) {
        result = "$result $clockRange".trim()
      }
    }
    if (result.isBlank() && !compactDate.isNullOrBlank() && compactDate.length == 8) {
      result = "${compactDate.substring(0, 4)}-${compactDate.substring(4, 6)}-${compactDate.substring(6, 8)}"
    }
    return result
  }

  private fun putExamItem(
    out: LinkedHashMap<String, JwxsExamItem>,
    courseName: String,
    examName: String,
    timeText: String,
    place: String,
    seat: String,
    fallbackCompactDate: String? = null,
    courseCode: String = "",
    examNotice: String = "",
    admissionTicket: String = "",
  ) {
    val cleanCourse = courseName.trim().ifBlank { examName.trim().ifBlank { "期末考试" } }
    val cleanTime = timeText.trim()
    val cleanPlace = place.trim()
    val cleanSeat = seat.trim()
    val cleanExamName = examName.trim()
    val startEpochMs = parseExamStartEpochMs(cleanTime, fallbackCompactDate)
    val id = "jwxs_exam_${cleanCourse}_${cleanTime}_${cleanPlace}".hashCode().toUInt().toString(16)
    out.putIfAbsent(
      id,
      JwxsExamItem(
        id = id,
        courseName = cleanCourse,
        examName = cleanExamName,
        timeText = cleanTime,
        place = cleanPlace,
        seat = cleanSeat,
        startEpochMs = startEpochMs,
        courseCode = courseCode.trim(),
        examNotice = examNotice.trim(),
        admissionTicket = admissionTicket.trim(),
      ),
    )
  }

  internal fun extractLeadingCourseCode(raw: String): String =
    LEADING_COURSE_CODE_REGEX.find(raw.trim())?.groupValues?.getOrNull(1)?.trim().orEmpty()

  internal fun normalizeExamCourseName(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return ""
    val stripped = LEADING_COURSE_CODE_REGEX.replaceFirst(trimmed, "").trim()
    return stripped.ifBlank { trimmed }
  }

  private fun isPlausibleExamTitle(line: String): Boolean {
    val clean = line.trim()
    if (clean.length !in 2..80) return false
    if (EXAM_COMPACT_DATE_REGEX.matches(clean)) return false
    if (EXAM_NAV_NOISE_TITLES.any { clean.equals(it, ignoreCase = true) || clean.startsWith("$it ") }) return false
    if (clean.contains("学年") && (clean.endsWith("秋") || clean.endsWith("春") || clean.endsWith("学期"))) return false
    return true
  }

  private fun isNoExamPlaceholder(text: String): Boolean =
    text.contains("暂无") || text.contains("没有考试") || text.contains("无考试安排") || text.equals("没有", ignoreCase = true)

  private fun htmlToCleanLines(rawHtml: String): List<String> =
    BLOCK_BREAK_REGEX.replace(rawHtml, "\n")
      .let { TAG_REGEX.replace(it, " ") }
      .replace("&nbsp;", " ")
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")
      .split('\n')
      .map { it.replace(Regex("""[ \t\r]+"""), " ").trim() }
      .filter { it.isNotBlank() }

  internal fun parseExamStartEpochMs(timeText: String, fallbackCompactDate: String? = null): Long? {
    EXAM_DATETIME_REGEX.find(timeText)?.let { m ->
      val year = m.groupValues[1].toIntOrNull() ?: return@let
      val month = m.groupValues[2].toIntOrNull() ?: return@let
      val day = m.groupValues[3].toIntOrNull() ?: return@let
      val inlineHour = m.groupValues[4].toIntOrNull()
      val inlineMinute = m.groupValues[5].toIntOrNull()
      val fallbackClock = if (inlineHour == null) EXAM_TIME_HHMM_REGEX.find(timeText) else null
      val hour = inlineHour ?: fallbackClock?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 8
      val minute = inlineMinute ?: fallbackClock?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 30
      return runCatching {
        LocalDateTime.of(year, month, day, hour, minute)
          .atZone(CHINA_ZONE)
          .toInstant()
          .toEpochMilli()
      }.getOrNull()
    }
    val compactMatch = EXAM_COMPACT_DATE_REGEX.find(timeText)
      ?: fallbackCompactDate?.let { EXAM_COMPACT_DATE_REGEX.find(it) }
      ?: return null
    val year = compactMatch.groupValues[1].toIntOrNull() ?: return null
    val month = compactMatch.groupValues[2].toIntOrNull() ?: return null
    val day = compactMatch.groupValues[3].toIntOrNull() ?: return null
    val clock = EXAM_TIME_HHMM_REGEX.find(timeText)
    val hour = clock?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 8
    val minute = clock?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 30
    return runCatching {
      LocalDateTime.of(year, month, day, hour, minute)
        .atZone(CHINA_ZONE)
        .toInstant()
        .toEpochMilli()
    }.getOrNull()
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
      .replace("&#39;", "'")
      .replace(Regex("""\s+"""), " ")
      .trim()

  private fun formatHhmm(hhmm: String): String {
    val clean = hhmm.trim()
    return if (clean.length == 4 && clean.all { it.isDigit() }) {
      "${clean.substring(0, 2)}:${clean.substring(2, 4)}"
    } else {
      clean
    }
  }
}

@Serializable
private data class UrpScheduleCallbackDto(
  val xkxx: List<Map<String, UrpCourseDto>> = emptyList(),
  val jcsjbs: List<UrpBellDto> = emptyList(),
  val dateList: List<UrpDateListDto> = emptyList(),
)

@Serializable
private data class UrpBellDto(
  val jc: String = "",
  val kssj: String = "",
  val jssj: String = "",
)

@Serializable
private data class UrpDateListDto(
  val selectCourseList: List<UrpCourseDto> = emptyList(),
)

@Serializable
private data class UrpCourseDto(
  val id: UrpCourseIdDto? = null,
  val courseName: String = "",
  val attendClassTeacher: String = "",
  val unit: Double = 0.0,
  val coursePropertiesName: String = "",
  val timeAndPlaceList: List<UrpTimePlaceDto> = emptyList(),
)

@Serializable
private data class UrpCourseIdDto(
  val coureNumber: String = "",
  val coureSequenceNumber: String = "",
  val executiveEducationPlanNumber: String = "",
)

@Serializable
private data class UrpTimePlaceDto(
  val campusName: String = "",
  val teachingBuildingName: String = "",
  val classroomName: String = "",
  val classDay: Int = 1,
  val classSessions: Int = 1,
  val continuingSession: Int = 1,
  val classWeek: String = "",
  val weekDescription: String = "",
  val coureName: String = "",
  val coursePropertiesName: String = "",
)

@Serializable
private data class UrpAcademicInfoDto(
  val gpaName: String = "",
  val gpa: Double = 0.0,
  val courseNum: Int = 0,
  val coursePas: Int = 0,
  val zxjxjhh: String = "",
)
