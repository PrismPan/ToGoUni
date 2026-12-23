package com.togouni.connector.chaoxing

import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.isTruncatedCourseName
import com.togouni.core.model.sortChaoxingNoticesByTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ChaoxingNoticePage(
  val notices: List<ChaoxingNotice>,
  val lastGetId: String,
  val isLastPage: Boolean,
)

/** Clean-room parsers for Chaoxing courses JSON, assignment HTML lists, and notice JSON feeds. */
object ChaoxingParser {
  private const val DEFAULT_MOOC_BASE = "https://mooc1.chaoxing.com"
  private const val MAX_PREVIEW_LENGTH = 8000

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  private val CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
  private val DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

  private val WHITESPACE_REGEX = Regex("""\s+""")
  private val ONCLICK_URL_REGEX = Regex("""['"]((?:https?:)?/[^'"]+|https?://[^'"]+)['"]""")
  private val RELATIVE_DAYS_REGEX = Regex("""(\d+)\s*[天日]""")
  private val RELATIVE_HOURS_REGEX = Regex("""(\d+)\s*(?:小时|时)""")
  private val RELATIVE_MINUTES_REGEX = Regex("""(\d+)\s*分(?:钟)?""")
  private val RELATIVE_STANDALONE_REGEX = Regex("""^(?:\d+\s*(?:天|日|小时|时|分钟|分)\s*)+$""")
  private val ABSOLUTE_FULL_DATE_REGEX = Regex("""(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?:\s+(\d{1,2}):(\d{2})(?::(\d{2}))?)?""")
  private val ABSOLUTE_CN_FULL_DATE_REGEX = Regex("""(\d{4})\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]?(?:\s*(\d{1,2})\s*(?:[:：]\s*(\d{2})(?:[:：]\s*(\d{2}))?|时(?:\s*(\d{1,2})\s*分?(?:\s*(\d{1,2})\s*秒?)?)?))?""")
  private val ABSOLUTE_MONTH_DAY_REGEX = Regex("""(?<!\d)(\d{1,2})[-/.](\d{1,2})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?""")
  private val ABSOLUTE_CN_MONTH_DAY_REGEX = Regex("""(?<!\d)(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]?\s*(\d{1,2})\s*(?:[:：]\s*(\d{2})(?:[:：]\s*(\d{2}))?|时(?:\s*(\d{1,2})\s*分?(?:\s*(\d{1,2})\s*秒?)?)?)""")
  private val TITLE_COURSE_BRACKET_REGEX = Regex("""^[【\[]([^】\]]{2,30})[】\]]""")
  private val GUILLEMET_COURSE_REGEX = Regex("""《([^》]+)》""")
  private val ARIA_COURSE_REGEX = Regex("""所属课程[：:]\s*([^\r\n，,。]+?)(?=\s+(?:作业状态|截止|剩余|提交|状态|未提交|未交|已完成|已提交|待批阅|待做)|$)""")
  private val ARIA_STATUS_REGEX = Regex("""作业状态[：:]\s*([^\s，,。]{1,8})""")
  private val STATUS_EXTRACT_REGEX = Regex("""(未提交|未交|待提交|待做|待完成|未完成|未开始|已完成|已提交|已批阅|已批复|已批改|已批|已通过|已评分|已打分|已交|待批阅|待评分|已过期|已截止|已结束|逾期)""")
  private val RELATIVE_INLINE_REGEX = Regex("""(剩余[^\n]{0,18}|已截止|已过期|已结束|逾期|\d{1,3}\s*(?:天|日|小时|分钟)(?:\s*\d{1,2}\s*(?:小时|分钟|分))?)""")
  private val SCORE_ONLY_REGEX = Regex("""^\d+(?:\.\d+)?\s*分$""")

  private val COMPLETED_STATUS_KEYWORDS = listOf(
    "已完成", "已提交", "已批阅", "已批复", "已批改", "已批", "已通过", "已评分", "已打分", "已交", "待批阅", "待评分",
  )
  private val OVERDUE_STATUS_KEYWORDS = listOf("已过期", "已截止", "已结束", "已超时", "逾期")
  private val ALL_KNOWN_STATUS_KEYWORDS = COMPLETED_STATUS_KEYWORDS + OVERDUE_STATUS_KEYWORDS + listOf(
    "未提交", "未交", "待提交", "待做", "待完成", "未完成", "进行中", "重做", "打回", "未开始",
  )
  private val ACTION_LINK_LABELS = setOf("查看", "做作业", "进入", "重做", "去完成", "详情", "提交")

  private val SIGN_IN_KEYWORDS = listOf(
    "签到",
    "发起签到",
    "手势签到",
    "定位签到",
    "二维码签到",
    "签到码",
    "考勤",
    "点名",
  )

  fun parseCoursesJson(rawJson: String, includeEnded: Boolean = false): List<ChaoxingCourse> {
    val root = parseJsonObject(rawJson) ?: return emptyList()
    val channels = root["channelList"] as? JsonArray ?: return emptyList()
    val result = LinkedHashMap<String, ChaoxingCourse>()

    for (channelElem in channels) {
      val channel = channelElem as? JsonObject ?: continue
      val content = channel["content"] as? JsonObject ?: continue
      if (!includeEnded && (isEndedOrHidden(channel) || isEndedOrHidden(content))) continue

      val courseWrapper = content["course"] as? JsonObject ?: continue
      val courseList = courseWrapper["data"] as? JsonArray ?: continue
      val clazzId = content.stringField("id", "clazzId", "classId")
        .ifBlank { channel.stringField("key") }
      val channelCpi = channel.stringField("cpi").ifBlank { content.stringField("cpi") }

      for (courseElem in courseList) {
        val courseObj = courseElem as? JsonObject ?: continue
        if (!includeEnded && isEndedOrHidden(courseObj)) continue

        val courseId = courseObj.stringField("id", "courseId")
        val rawName = courseObj.stringField("name", "courseName")
        val courseName = decodePlainText(rawName)
        if (courseId.isBlank() || courseName.isBlank()) continue

        val teacherName = decodePlainText(courseObj.stringField("teacherfactor", "teacherName"))
        val cpi = channelCpi.ifBlank { courseObj.stringField("cpi") }
        result.putIfAbsent(
          courseId,
          ChaoxingCourse(
            courseId = courseId,
            clazzId = clazzId,
            cpi = cpi,
            courseName = courseName,
            teacherName = teacherName,
          ),
        )
      }
    }
    return result.values.toList()
  }

  /** Parses Chaoxing `mooc2-ans/visit/courselistdata` or classic `visit/courses` HTML. */
  fun parseCoursesHtml(html: String): List<ChaoxingCourse> {
    if (html.isBlank()) return emptyList()
    val doc = Jsoup.parse(html, DEFAULT_MOOC_BASE)
    val result = LinkedHashMap<String, ChaoxingCourse>()
    val cards = doc.select("li.course, div.course, li[courseid], div[courseid], li.courseItem, div.course-info")
    for (el in cards) {
      val href = el.selectFirst("a[href*=courseid], a[href*=courseId]")?.attr("href").orEmpty()
      val params = extractQueryParams(href)
      val courseId = el.attr("courseid").ifBlank {
        el.selectFirst("input.courseId, input[name=courseId]")?.attr("value").orEmpty()
      }.ifBlank { params["courseid"].orEmpty() }
      val clazzId = el.attr("clazzid").ifBlank {
        el.selectFirst("input.clazzId, input[name=clazzId], input.clazzid")?.attr("value").orEmpty()
      }.ifBlank { params["clazzid"].orEmpty() }
      val cpi = params["cpi"].orEmpty()
      val nameNode = el.selectFirst(
        "span.course-name[title], .course-name[title], a.color1[title], .courseName[title], span.course-name, .course-name, .courseName, a[title], h3",
      )
      val rawName = nameNode?.attr("title")?.takeIf { it.isNotBlank() }
        ?: nameNode?.text().orEmpty()
      val courseName = decodePlainText(rawName)
      if (courseId.isNotBlank() && courseName.isNotBlank()) {
        result.putIfAbsent(
          courseId,
          ChaoxingCourse(
            courseId = courseId,
            clazzId = clazzId,
            cpi = cpi,
            courseName = courseName,
          ),
        )
      }
    }
    return result.values.toList()
  }

  /** Extracts the full course title from a Chaoxing course landing page HTML. */
  fun parseCoursePageTitle(html: String): String? {
    if (html.isBlank()) return null
    val doc = Jsoup.parse(html)
    val selectors = listOf("h1.courseTitle", ".courseTitle", ".course-name", ".courseName", "h1", "title")
    for (sel in selectors) {
      val raw = decodePlainText(doc.selectFirst(sel)?.text().orEmpty())
      val cleaned = raw
        .replace(Regex("""[-—|｜_]\s*(?:超星|学习通|尔雅|泛雅).*$"""), "")
        .trim()
      if (cleaned.length >= 2 && !cleaned.contains("登录") && !cleaned.contains("404")) {
        return cleaned
      }
    }
    return null
  }

  fun parseWorkListHtml(
    html: String,
    course: ChaoxingCourse? = null,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): List<ChaoxingTodoItem> {
    if (html.isBlank()) return emptyList()
    val doc = Jsoup.parse(html, DEFAULT_MOOC_BASE)
    val rawCandidates = sequenceOf(
      doc.select("li[onclick*=goTask]"),
      doc.select("li:has([onclick*=goTask])"),
      doc.select(".bottomList li"),
      doc.select(".workList li"),
      doc.select("li[data]"),
      doc.select("li[aria-label]"),
      doc.select(".ulDiv li"),
    ).firstOrNull { it.isNotEmpty() } ?: return emptyList()

    // Exclude nested <li> elements if a list item wraps sub-items.
    val candidateSet = rawCandidates.toSet()
    val itemElements = rawCandidates.filter { el -> el.parents().none { it in candidateSet } }
    val pageCourseName = course?.courseName.orEmpty().ifBlank {
      doc.selectFirst(".courseName, .course-name, .courseTitle")?.text().orEmpty().trim()
    }

    val dedup = LinkedHashMap<String, ChaoxingTodoItem>()
    for (el in itemElements) {
      val item = parseSingleWorkItem(el, course, pageCourseName, nowEpochMs) ?: continue
      val prev = dedup[item.id]
      if (prev == null || (prev.detailUrl.isBlank() && item.detailUrl.isNotBlank())) {
        dedup[item.id] = item
      }
    }
    return dedup.values.toList()
  }

  fun parseNoticeListJson(
    rawJson: String,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): List<ChaoxingNotice> = sortChaoxingNoticesByTime(parseNoticePage(rawJson, nowEpochMs).notices, nowEpochMs)

  internal fun parseNoticePage(
    rawJson: String,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): ChaoxingNoticePage {
    val root = parseJsonObject(rawJson) ?: return ChaoxingNoticePage(emptyList(), "", isLastPage = true)
    val noticesObj = (root["notices"] as? JsonObject) ?: (root["data"] as? JsonObject) ?: root
    val list = (noticesObj["list"] as? JsonArray) ?: (root["list"] as? JsonArray)
      ?: return ChaoxingNoticePage(emptyList(), "", isLastPage = true)

    val parsed = LinkedHashMap<String, ChaoxingNotice>()
    var fallbackLastId = ""

    for (elem in list) {
      val obj = elem as? JsonObject ?: continue
      val rawId = obj.stringField("idCode", "uuid", "id")
      val rawTitle = obj.stringField("title")
      val rawContent = obj.stringField("content", "noticeContent", "summary")
      val plainTitle = stripHtml(rawTitle)
      val plainContent = stripHtmlPreservingBreaks(rawContent)
      if (plainTitle.isBlank() && plainContent.isBlank()) continue

      val title = plainTitle.ifBlank { plainContent.take(32) }
      val senderName = decodePlainText(obj.stringField("createrName", "senderName", "creater"))
      val publishedAt = formatNoticeTimestamp(obj.stringField("completeTime", "sendTime", "createTime", "time"))
      val courseName = decodePlainText(
        obj.stringField("courseName", "groupName", "fromName", "sourceName", "redTitle"),
      ).ifBlank {
        TITLE_COURSE_BRACKET_REGEX.find(title)?.groupValues?.get(1)?.trim().orEmpty()
      }
      val attachmentRaw = obj["attachment"]?.toString().orEmpty()
      val detailUrl = extractAttachmentUrl(obj, rawContent)
      val isUnread = parseNoticeUnreadFlag(obj)
      val signInHaystack = "$title $plainContent $attachmentRaw"
      val isSignInRelated = SIGN_IN_KEYWORDS.any { signInHaystack.contains(it, ignoreCase = true) }

      val stableId = rawId.ifBlank {
        "cx_notice_${sha256Hex("$title|$senderName|$publishedAt|$plainContent").take(16)}"
      }
      val numericOrCodeId = obj.stringField("id", "idCode", "uuid")
      if (numericOrCodeId.isNotBlank()) fallbackLastId = numericOrCodeId

      parsed.putIfAbsent(
        stableId,
        ChaoxingNotice(
          id = stableId,
          title = title,
          courseName = courseName,
          senderName = senderName,
          publishedAt = publishedAt,
          preview = plainContent.take(MAX_PREVIEW_LENGTH),
          isSignInRelated = isSignInRelated,
          isUnread = isUnread,
          detailUrl = detailUrl,
          updatedAtEpochMs = nowEpochMs,
        ),
      )
    }

    val lastGetId = noticesObj.stringField("lastGetId", "lastValue").ifBlank { fallbackLastId }
    val explicitLastPage = noticesObj.booleanField("lastPage")
    val explicitHasMore = noticesObj.booleanField("hasMore")
    val isLastPage = when {
      explicitLastPage != null -> explicitLastPage
      explicitHasMore != null -> !explicitHasMore
      else -> parsed.isEmpty() || lastGetId.isBlank()
    }
    return ChaoxingNoticePage(
      notices = parsed.values.toList(),
      lastGetId = lastGetId,
      isLastPage = isLastPage,
    )
  }

  fun sortTodosByUrgency(items: List<ChaoxingTodoItem>): List<ChaoxingTodoItem> =
    items.sortedWith(
      compareBy<ChaoxingTodoItem>(
        { it.urgencyRank() },
        { it.deadlineEpochMs ?: Long.MAX_VALUE },
        { it.courseName },
        { it.title },
      ),
    )

  internal fun parseDeadlineEpochMs(deadlineText: String, nowEpochMs: Long): Long? {
    val clean = normalizeWhitespace(deadlineText)
    if (clean.isBlank() || SCORE_ONLY_REGEX.matches(clean)) return null
    if (OVERDUE_STATUS_KEYWORDS.any { clean.contains(it) }) return null

    // Always match absolute date formats BEFORE relative time regexes so strings like
    // "2026年5月12日 14时30分" are never hijacked by (\d+)[天日] / (\d+)时.
    ABSOLUTE_FULL_DATE_REGEX.find(clean)?.let { m ->
      val year = m.groupValues[1].toIntOrNull() ?: return@let
      val month = m.groupValues[2].toIntOrNull() ?: return@let
      val day = m.groupValues[3].toIntOrNull() ?: return@let
      val hour = m.groupValues[4].toIntOrNull() ?: 23
      val minute = m.groupValues[5].toIntOrNull() ?: 59
      val second = m.groupValues[6].toIntOrNull() ?: 0
      return runCatching {
        LocalDateTime.of(year, month, day, hour, minute, second)
          .atZone(CHINA_ZONE)
          .toInstant()
          .toEpochMilli()
      }.getOrNull()
    }

    ABSOLUTE_CN_FULL_DATE_REGEX.find(clean)?.let { m ->
      val year = m.groupValues[1].toIntOrNull() ?: return@let
      val month = m.groupValues[2].toIntOrNull() ?: return@let
      val day = m.groupValues[3].toIntOrNull() ?: return@let
      val hasTime = m.groupValues[4].isNotBlank()
      val hour = m.groupValues[4].toIntOrNull() ?: 23
      val minute = when {
        m.groupValues[5].isNotBlank() -> m.groupValues[5].toIntOrNull() ?: 0
        m.groupValues[7].isNotBlank() -> m.groupValues[7].toIntOrNull() ?: 0
        hasTime -> 0
        else -> 59
      }
      val second = m.groupValues[6].toIntOrNull() ?: m.groupValues[8].toIntOrNull() ?: 0
      return runCatching {
        LocalDateTime.of(year, month, day, hour, minute, second)
          .atZone(CHINA_ZONE)
          .toInstant()
          .toEpochMilli()
      }.getOrNull()
    }

    ABSOLUTE_MONTH_DAY_REGEX.find(clean)?.let { m ->
      val month = m.groupValues[1].toIntOrNull() ?: return@let
      val day = m.groupValues[2].toIntOrNull() ?: return@let
      val hour = m.groupValues[3].toIntOrNull() ?: return@let
      val minute = m.groupValues[4].toIntOrNull() ?: return@let
      val second = m.groupValues[5].toIntOrNull() ?: 0
      return resolveNearestYearEpochMs(month, day, hour, minute, second, nowEpochMs)
    }

    ABSOLUTE_CN_MONTH_DAY_REGEX.find(clean)?.let { m ->
      val month = m.groupValues[1].toIntOrNull() ?: return@let
      val day = m.groupValues[2].toIntOrNull() ?: return@let
      val hour = m.groupValues[3].toIntOrNull() ?: return@let
      val minute = m.groupValues[4].toIntOrNull() ?: m.groupValues[6].toIntOrNull() ?: 0
      val second = m.groupValues[5].toIntOrNull() ?: m.groupValues[7].toIntOrNull() ?: 0
      return resolveNearestYearEpochMs(month, day, hour, minute, second, nowEpochMs)
    }

    val hasRelativeCue = clean.contains("剩余") || clean.contains("还有") || clean.contains("分钟")
    if (hasRelativeCue || RELATIVE_DAYS_REGEX.containsMatchIn(clean) || RELATIVE_HOURS_REGEX.containsMatchIn(clean)) {
      val days = RELATIVE_DAYS_REGEX.find(clean)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
      val hours = RELATIVE_HOURS_REGEX.find(clean)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
      val minutes = if (hasRelativeCue || days > 0L || hours > 0L) {
        RELATIVE_MINUTES_REGEX.find(clean)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
      } else {
        0L
      }
      if (days > 0L || hours > 0L || minutes > 0L) {
        return nowEpochMs + days * 86_400_000L + hours * 3_600_000L + minutes * 60_000L
      }
    }

    return null
  }

  private fun resolveNearestYearEpochMs(
    month: Int,
    day: Int,
    hour: Int,
    minute: Int,
    second: Int,
    nowEpochMs: Long,
  ): Long? {
    val currentYear = Instant.ofEpochMilli(nowEpochMs).atZone(CHINA_ZONE).year
    val candidates = listOf(currentYear - 1, currentYear, currentYear + 1).mapNotNull { year ->
      runCatching {
        LocalDateTime.of(year, month, day, hour, minute, second)
          .atZone(CHINA_ZONE)
          .toInstant()
          .toEpochMilli()
      }.getOrNull()
    }
    return candidates.minByOrNull { kotlin.math.abs(it - nowEpochMs) }
  }

  private fun parseSingleWorkItem(
    el: Element,
    course: ChaoxingCourse?,
    pageCourseName: String,
    nowEpochMs: Long,
  ): ChaoxingTodoItem? {
    val title = extractWorkTitle(el)
    if (title.isBlank()) return null

    val detailUrl = extractWorkDetailUrl(el)
    val queryParams = extractQueryParams(detailUrl.ifBlank { el.attr("data") })

    val onclickRaw = el.attr("onclick").ifBlank { el.selectFirst("[onclick]")?.attr("onclick").orEmpty() }
    val courseIdFromOnclick = Regex("""(?i)courseid=(\d+)""").find(onclickRaw)?.groupValues?.get(1)
      ?: Regex("""goTask\s*\(\s*['"]?(\d{5,})['"]?""").find(onclickRaw)?.groupValues?.get(1)
      ?: ""

    val courseId = course?.courseId?.takeIf { it.isNotBlank() }
      ?: el.attr("data-courseid").takeIf { it.isNotBlank() }
      ?: el.attr("courseid").takeIf { it.isNotBlank() }
      ?: queryParams["courseid"]?.takeIf { it.isNotBlank() }
      ?: courseIdFromOnclick

    val extractedCourseName = extractWorkCourseName(el)
    val courseName = course?.courseName?.takeIf { it.isNotBlank() }
      ?: extractedCourseName.ifBlank { pageCourseName }

    val rawStatus = extractWorkStatus(el)
    val deadlineText = extractWorkDeadlineText(el)
    val deadlineEpochMs = parseDeadlineEpochMs(deadlineText, nowEpochMs)

    val hasGrayIcon = el.select("img[src]").any { it.attr("src").contains("-gray.", ignoreCase = true) }
    val isCompleted = COMPLETED_STATUS_KEYWORDS.any { rawStatus.contains(it) }
    val isOverdue = !isCompleted && (
      OVERDUE_STATUS_KEYWORDS.any { rawStatus.contains(it) || deadlineText.contains(it) } ||
        (deadlineEpochMs != null && deadlineEpochMs < nowEpochMs) ||
        (deadlineEpochMs == null && deadlineText.isBlank() && hasGrayIcon)
      )
    val statusLabel = when {
      !isCompleted && isOverdue -> "已截止 · 未提交"
      rawStatus.isNotBlank() -> rawStatus
      isCompleted -> "已完成"
      else -> "待做"
    }

    val stableId = extractWorkId(el, queryParams).ifBlank {
      "cx_work_${sha256Hex("$courseId|$courseName|$title|$detailUrl").take(16)}"
    }

    return ChaoxingTodoItem(
      id = stableId,
      courseId = courseId,
      courseName = courseName,
      title = title,
      statusLabel = statusLabel,
      isCompleted = isCompleted,
      isOverdue = isOverdue,
      deadlineEpochMs = deadlineEpochMs,
      deadlineText = deadlineText,
      detailUrl = detailUrl,
      updatedAtEpochMs = nowEpochMs,
    )
  }

  private fun extractWorkTitle(el: Element): String {
    val selectors = listOf(
      "p.overHidden2",
      ".overHidden2",
      ".workName",
      ".work-title",
      ".tit",
      ".title",
      "h3",
      "h4",
    )
    for (sel in selectors) {
      val text = normalizeWhitespace(el.selectFirst(sel)?.text().orEmpty())
      if (text.isNotBlank()) return text
    }
    val linkTitle = el.select("a").firstNotNullOfOrNull { a ->
      val text = normalizeWhitespace(a.attr("title").ifBlank { a.text() })
      text.takeIf { it.isNotBlank() && it !in ACTION_LINK_LABELS }
    }
    if (!linkTitle.isNullOrBlank()) return linkTitle

    // Real Chaoxing stu-work items put the assignment title inside a plain <p> without a special class.
    for (p in el.select("p")) {
      val text = normalizeWhitespace(p.text())
      if (text.isBlank() || text.length >= 120) continue
      if (text.startsWith("《") || text.startsWith("所属课程") || text.startsWith("剩余")) continue
      if (text in ALL_KNOWN_STATUS_KEYWORDS || text in ACTION_LINK_LABELS) continue
      return text
    }

    val aria = normalizeWhitespace(el.attr("aria-label"))
    if (aria.isNotBlank()) {
      val cleaned = aria
        .replace(ARIA_STATUS_REGEX, "")
        .replace(ARIA_COURSE_REGEX, "")
        .trim()
      if (cleaned.isNotBlank()) return cleaned.take(60)
    }

    val fallbackPlain = normalizeWhitespace(el.text())
      .replace(GUILLEMET_COURSE_REGEX, "")
      .replace(STATUS_EXTRACT_REGEX, "")
      .replace(RELATIVE_INLINE_REGEX, "")
      .trim()
    return fallbackPlain.take(40)
  }

  private fun extractWorkCourseName(el: Element): String {
    val candidates = mutableListOf<String>()
    fun addCandidate(raw: String?) {
      val cleaned = normalizeWhitespace(raw.orEmpty())
        .removePrefix("所属课程：")
        .removePrefix("所属课程:")
        .removePrefix("课程：")
        .removePrefix("课程:")
        .trim('《', '》', ' ')
      if (cleaned.isNotBlank()) candidates += cleaned
    }

    val aria = normalizeWhitespace(el.attr("aria-label"))
    if (aria.isNotBlank()) {
      ARIA_COURSE_REGEX.find(aria)?.groupValues?.get(1)?.let(::addCandidate)
      GUILLEMET_COURSE_REGEX.find(aria)?.groupValues?.get(1)?.let(::addCandidate)
    }

    val selectors = listOf(".courseName", ".course-name", ".fromCourse", ".course", ".sub-title", ".subTitle")
    for (sel in selectors) {
      val node = el.selectFirst(sel) ?: continue
      addCandidate(node.attr("title"))
      addCandidate(node.text())
    }

    el.select("[title]").forEach { node ->
      val t = normalizeWhitespace(node.attr("title"))
      val nodeText = normalizeWhitespace(node.text())
      val looksLikeCourse = (t.startsWith("《") && t.endsWith("》")) ||
        nodeText.startsWith("《") ||
        nodeText.startsWith("所属课程") ||
        node.classNames().any { it.contains("course", ignoreCase = true) || it.contains("sub", ignoreCase = true) }
      if (looksLikeCourse && t.isNotBlank()) addCandidate(t)
    }

    val plain = normalizeWhitespace(el.text())
    GUILLEMET_COURSE_REGEX.find(plain)?.groupValues?.get(1)?.let(::addCandidate)
    if (candidates.isEmpty()) {
      ARIA_COURSE_REGEX.find(plain)?.groupValues?.get(1)?.let(::addCandidate)
    }

    if (candidates.isEmpty()) return ""
    // Prefer the most complete non-ellipsized course name over upstream-truncated 《课程名...》 text.
    return candidates
      .filter { !isTruncatedCourseName(it) }
      .maxByOrNull { it.length }
      ?: candidates.maxByOrNull { it.length }
      ?: ""
  }

  private fun extractWorkStatus(el: Element): String {
    val selectors = listOf(".status", ".workStatus", ".state", ".statusTag", ".tag")
    for (sel in selectors) {
      val text = normalizeWhitespace(el.selectFirst(sel)?.text().orEmpty())
      if (text.isNotBlank()) return text
    }
    for (node in el.select("p, span, em, div")) {
      if (node.children().isNotEmpty()) continue
      if (node.hasClass("overHidden2") || node.hasClass("title") || node.hasClass("workName")) continue
      val text = normalizeWhitespace(node.ownText())
      if (text.length <= 12 && ALL_KNOWN_STATUS_KEYWORDS.any { text.contains(it) }) {
        return text
      }
    }
    val combined = normalizeWhitespace("${el.text()} ${el.attr("aria-label")}")
    STATUS_EXTRACT_REGEX.find(combined)?.groupValues?.get(1)?.let { return it }
    ARIA_STATUS_REGEX.find(combined)?.groupValues?.get(1)?.let { return it }
    return ""
  }

  private fun extractWorkDeadlineText(el: Element): String {
    val selectors = listOf(".time", ".deadline", ".endTime", ".date", ".notOver", ".overTime", ".limitTime")
    for (sel in selectors) {
      val text = normalizeWhitespace(el.selectFirst(sel)?.text().orEmpty())
      if (text.isNotBlank() && !SCORE_ONLY_REGEX.matches(text)) return text
    }
    for (node in el.select("p, span, div")) {
      if (node.children().size > 2) continue
      val text = normalizeWhitespace(node.text())
      if (text.length <= 48 && (
        text.contains("剩余") || text.contains("截止") ||
          ABSOLUTE_FULL_DATE_REGEX.containsMatchIn(text) ||
          ABSOLUTE_CN_FULL_DATE_REGEX.containsMatchIn(text) ||
          ABSOLUTE_MONTH_DAY_REGEX.containsMatchIn(text) ||
          ABSOLUTE_CN_MONTH_DAY_REGEX.containsMatchIn(text)
        )
      ) {
        return text
      }
    }
    val plain = normalizeWhitespace(el.text())
    ABSOLUTE_FULL_DATE_REGEX.find(plain)?.value?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    ABSOLUTE_CN_FULL_DATE_REGEX.find(plain)?.value?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    ABSOLUTE_MONTH_DAY_REGEX.find(plain)?.value?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    ABSOLUTE_CN_MONTH_DAY_REGEX.find(plain)?.value?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    RELATIVE_INLINE_REGEX.find(plain)?.value?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    return ""
  }

  private fun extractWorkDetailUrl(el: Element): String {
    val directAttrs = listOf("data", "data-url", "data-href")
    for (attr in directAttrs) {
      val raw = el.attr(attr).trim()
      if (raw.isNotBlank()) return resolveMoocUrl(raw)
    }
    val href = el.select("a[href]").firstNotNullOfOrNull { a ->
      val raw = a.attr("href").trim()
      raw.takeIf { it.isNotBlank() && !it.startsWith("javascript:", ignoreCase = true) && it != "#" }
    }
    if (!href.isNullOrBlank()) return resolveMoocUrl(href)

    val onclick = el.attr("onclick").ifBlank { el.selectFirst("[onclick]")?.attr("onclick").orEmpty() }
    val match = ONCLICK_URL_REGEX.find(onclick)?.groupValues?.get(1)
    return if (!match.isNullOrBlank()) resolveMoocUrl(match) else ""
  }

  private fun resolveMoocUrl(raw: String): String {
    val trimmed = raw.trim()
    return when {
      trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true) -> trimmed
      trimmed.startsWith("//") -> "https:$trimmed"
      trimmed.startsWith("/") -> "$DEFAULT_MOOC_BASE$trimmed"
      else -> trimmed
    }
  }

  private fun extractWorkId(el: Element, queryParams: Map<String, String>): String {
    val attrKeys = listOf("data-workid", "workid", "data-taskrefid", "taskrefid", "data-id")
    for (key in attrKeys) {
      val value = el.attr(key).trim()
      if (value.isNotBlank()) return value
    }
    val paramKeys = listOf("taskrefid", "workid", "workrelationid", "workanswerid", "activeid", "id")
    for (key in paramKeys) {
      val value = queryParams[key].orEmpty().trim()
      if (value.isNotBlank()) return value
    }
    return ""
  }

  private fun extractQueryParams(urlOrQuery: String): Map<String, String> {
    if (urlOrQuery.isBlank()) return emptyMap()
    val query = urlOrQuery.substringAfter('?', missingDelimiterValue = "").substringBefore('#')
    if (query.isBlank()) return emptyMap()
    val map = LinkedHashMap<String, String>()
    for (pair in query.split('&')) {
      val idx = pair.indexOf('=')
      if (idx <= 0) continue
      val key = pair.substring(0, idx).trim().lowercase()
      val rawVal = pair.substring(idx + 1).trim()
      val decoded = runCatching { URLDecoder.decode(rawVal, StandardCharsets.UTF_8.name()) }.getOrDefault(rawVal)
      if (key.isNotBlank() && decoded.isNotBlank()) {
        map[key] = decoded
      }
    }
    return map
  }

  private fun isEndedOrHidden(obj: JsonObject): Boolean {
    if (obj.intField("state") == 1) return true
    if (obj.intField("isFiled") == 1) return true
    if (obj.intField("hidden") == 1 || obj.booleanField("hidden") == true) return true
    if (obj.intField("isHidden") == 1 || obj.booleanField("isHidden") == true) return true
    if (obj.intField("isEnd") == 1 || obj.booleanField("isEnd") == true) return true
    if (obj.intField("isCourseEnd") == 1 || obj.booleanField("isCourseEnd") == true) return true
    return false
  }

  private fun extractAttachmentUrl(item: JsonObject, rawContentHtml: String): String {
    val direct = item.stringField("detailUrl", "url", "href", "mobileUrl", "noticeUrl")
    if (isHttpUrl(direct)) return direct

    val attElem = item["attachment"] ?: item["attachments"]
    if (attElem != null && attElem !is JsonNull) {
      val parsedElem = if (attElem is JsonPrimitive && attElem.isString) {
        val raw = attElem.content.trim()
        if (isHttpUrl(raw)) return raw
        runCatching { json.parseToJsonElement(raw) }.getOrNull()
      } else {
        attElem
      }
      val fromAttachment = parsedElem?.let(::findFirstHttpUrl)
      if (!fromAttachment.isNullOrBlank()) return fromAttachment
    }

    if (rawContentHtml.contains("href", ignoreCase = true)) {
      val link = Jsoup.parse(rawContentHtml).selectFirst("a[href]")?.attr("href")?.trim().orEmpty()
      if (isHttpUrl(link)) return link
    }
    return ""
  }

  private fun findFirstHttpUrl(elem: JsonElement): String? = when (elem) {
    is JsonPrimitive -> elem.contentOrNull?.trim()?.takeIf(::isHttpUrl)
    is JsonArray -> elem.firstNotNullOfOrNull(::findFirstHttpUrl)
    is JsonObject -> {
      val preferred = elem.stringField("url", "href", "link", "downloadUrl", "objectUrl")
      if (isHttpUrl(preferred)) {
        preferred
      } else {
        elem.values.firstNotNullOfOrNull(::findFirstHttpUrl)
      }
    }
  }

  private fun parseNoticeUnreadFlag(obj: JsonObject): Boolean {
    obj.booleanField("isUnread", "unread")?.let { return it }
    obj.booleanField("isRead", "read")?.let { return !it }
    obj.intField("readStatus")?.let { return it == 0 }
    return false
  }

  private fun formatNoticeTimestamp(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return ""
    val epochMs = trimmed.toLongOrNull()
    if (epochMs != null && epochMs > 1_000_000_000_000L) {
      return Instant.ofEpochMilli(epochMs).atZone(CHINA_ZONE).format(DATE_TIME_FORMATTER)
    }
    return trimmed
  }

  private fun parseJsonObject(rawJson: String): JsonObject? {
    if (rawJson.isBlank()) return null
    return runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
  }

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

  private fun isHttpUrl(value: String): Boolean =
    value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)

  private fun decodePlainText(raw: String): String =
    normalizeWhitespace(Parser.unescapeEntities(raw, false))

  private fun stripHtml(raw: String): String =
    if (raw.isBlank()) "" else normalizeWhitespace(Jsoup.parse(raw).text())

  private fun stripHtmlPreservingBreaks(raw: String): String {
    if (raw.isBlank()) return ""
    val withBreaks = raw
      .replace(Regex("""(?i)<br\s*/?>"""), "\n")
      .replace(Regex("""(?i)</(p|div|li|tr|h[1-6])>"""), "\n")
    val doc = Jsoup.parse(withBreaks)
    return doc.wholeText()
      .replace("\r\n", "\n")
      .replace("\r", "\n")
      .lines()
      .map { normalizeWhitespace(it) }
      .filter { it.isNotBlank() }
      .joinToString("\n")
  }

  private fun normalizeWhitespace(raw: String): String =
    raw.trim().replace(WHITESPACE_REGEX, " ")

  private fun sha256Hex(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(StandardCharsets.UTF_8))
    return buildString(digest.size * 2) {
      for (b in digest) {
        val hex = (b.toInt() and 0xFF).toString(16)
        if (hex.length == 1) append('0')
        append(hex)
      }
    }
  }
}
