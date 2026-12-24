package com.togouni.core.model

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Serializable
data class ChaoxingCourse(
  val courseId: String,
  val clazzId: String,
  val cpi: String,
  val courseName: String,
  val teacherName: String = "",
)

@Serializable
data class ChaoxingTodoItem(
  val id: String,
  val courseId: String,
  val courseName: String,
  val title: String,
  val statusLabel: String,
  val isCompleted: Boolean = false,
  val isOverdue: Boolean = false,
  val deadlineEpochMs: Long? = null,
  val deadlineText: String = "",
  val detailUrl: String = "",
  val updatedAtEpochMs: Long = 0L,
) {
  val isPending: Boolean
    get() = !isCompleted && !isOverdue

  val isOverdueUnsubmitted: Boolean
    get() = !isCompleted && isOverdue

  val displayStatusLabel: String
    get() = if (isOverdueUnsubmitted) "已截止 · 未提交" else statusLabel

  val isExam: Boolean
    get() = detailUrl.contains("exam", ignoreCase = true) ||
      isChaoxingExamTodo(title = title, statusLabel = statusLabel)

  fun urgencyRank(): Int = when {
    isCompleted -> 3
    isOverdue -> 2
    else -> 0
  }
}

@Serializable
data class ChaoxingNotice(
  val id: String,
  val title: String,
  val courseName: String = "",
  val senderName: String = "",
  val publishedAt: String = "",
  val preview: String = "",
  val isSignInRelated: Boolean = false,
  val isUnread: Boolean = false,
  val detailUrl: String = "",
  val updatedAtEpochMs: Long = 0L,
) {
  val isExamRelated: Boolean
    get() = isChaoxingExamNotice(
      title = title,
      preview = preview,
      isSignInRelated = isSignInRelated,
    )

  fun publishedEpochMs(nowEpochMs: Long = System.currentTimeMillis()): Long? =
    parseChaoxingNoticeEpochMs(publishedAt, nowEpochMs)
}

@Serializable
data class ChaoxingExamNoticeHint(
  val examTimeText: String = "",
  val examPlaceText: String = "",
  val examDateIso: String = "",
)

private val CHAOXING_EXAM_STRONG_ANCHORS = listOf(
  "考试安排", "考场安排", "考试时间", "考试地点", "考试通知",
  "期末考试", "期中考试", "结课考试", "结课考",
  "随堂测验", "随堂测试", "随堂测", "线上考试", "在线考试", "在线测验",
  "单元测试", "章节测试", "模拟考", "补考", "缓考", "重修考", "重修考试",
  "机考", "闭卷考", "开卷考", "准考证", "考场", "监考", "开考",
)

private val CHAOXING_EXAM_MEDIUM_KEYWORDS = listOf("考试", "测验")

private val CHAOXING_EXAM_TODO_KEYWORDS = listOf(
  "考试", "测验", "随堂测", "模拟考", "补考", "机考",
  "期中测试", "期末测试", "在线测试", "单元测试", "章节测试",
)

private val CHAOXING_EXAM_NEGATIVE_WORDS = listOf(
  "评教", "教学评价", "教学评估", "选课", "退课", "放假", "调课", "停课",
  "大作业", "提交作业", "交作业", "作业截止", "作业提醒", "实验报告", "课程设计", "论文",
  "答疑", "复习资料", "复习提纲", "课件", "讲义",
  "成绩公布", "公布成绩", "成绩查询", "查分", "成绩复核", "核分",
  "问卷", "调查", "不考", "免考", "无需考试", "无考试",
)

private val CHAOXING_EXAM_HARD_TITLE_EXCLUSIONS = listOf(
  "评教", "教学评价", "教学评估", "查分", "成绩公布", "成绩查询", "成绩复核",
  "不考", "免考", "无需考试", "无考试", "问卷", "调查",
)

/**
 * Classifies whether a Chaoxing todo item is a genuine online exam/quiz rather than
 * a regular assignment (e.g. "期末大作业" / "期中实验报告").
 */
fun isChaoxingExamTodo(title: String, statusLabel: String = ""): Boolean {
  val combined = "$title $statusLabel"
  if (CHAOXING_EXAM_TODO_KEYWORDS.any { combined.contains(it, ignoreCase = true) }) {
    return true
  }
  return false
}

/**
 * High-precision classifier for Chaoxing exam schedule notices.
 * Avoids false positives on bare "期末"/"期中" mentions (e.g. 期末评教/期末作业/复习资料/查分/普通签到)
 * while preserving genuine exam notices that mention incidental terms like "考场签到" or "开卷可带复习资料".
 */
fun isChaoxingExamNotice(
  title: String,
  preview: String,
  isSignInRelated: Boolean = false,
): Boolean {
  val cleanTitle = title.trim()
  val cleanPreview = preview.trim()
  if (cleanTitle.isBlank() && cleanPreview.isBlank()) return false

  val titleHasHardExclusion = CHAOXING_EXAM_HARD_TITLE_EXCLUSIONS.any { cleanTitle.contains(it, ignoreCase = true) }
  if (titleHasHardExclusion) return false

  val titleHasStrongAnchor = CHAOXING_EXAM_STRONG_ANCHORS.any { cleanTitle.contains(it, ignoreCase = true) }
  if (titleHasStrongAnchor) return true

  val titleHasMedium = CHAOXING_EXAM_MEDIUM_KEYWORDS.any { cleanTitle.contains(it, ignoreCase = true) }
  if (titleHasMedium) {
    val titleHasNegative = CHAOXING_EXAM_NEGATIVE_WORDS.any { cleanTitle.contains(it, ignoreCase = true) }
    if (!titleHasNegative) return true
  }

  // Regular classroom sign-in notices without exam anchors in title are not exam schedules.
  if (isSignInRelated) return false

  val previewHasStrongAnchor = CHAOXING_EXAM_STRONG_ANCHORS.any { cleanPreview.contains(it, ignoreCase = true) }
  if (previewHasStrongAnchor) {
    val titleIsNonExam = CHAOXING_EXAM_NEGATIVE_WORDS.any { cleanTitle.contains(it, ignoreCase = true) }
    if (!titleIsNonExam) {
      val previewNegated = listOf("不考", "免考", "无需考试", "无考试", "评教", "教学评价", "查分", "成绩查询")
        .any { cleanPreview.contains(it, ignoreCase = true) }
      val previewHasScheduleAnchor = listOf("考试安排", "考场", "考试时间", "考试地点", "准考证", "期末考试", "期中考试", "补考", "机考")
        .any { cleanPreview.contains(it, ignoreCase = true) }
      if (!previewNegated || previewHasScheduleAnchor) return true
    }
  }

  return false
}

private val EXAM_HINT_FULL_DATE_REGEX = Regex(
  """(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?(?:\s*(?:周[一二三四五六日天]|星期[一二三四五六日天])?\s*(\d{1,2}:\d{2}(?:\s*[-–—~至]\s*\d{1,2}:\d{2})?))?""",
)
private val EXAM_HINT_MONTH_DAY_REGEX = Regex(
  """(?<!\d)(\d{1,2})[月/-](\d{1,2})日?(?:\s*(?:周[一二三四五六日天]|星期[一二三四五六日天])?\s*(\d{1,2}:\d{2}(?:\s*[-–—~至]\s*\d{1,2}:\d{2})?))?""",
)
private val EXAM_HINT_PLACE_REGEX = Regex(
  """(?:考场地点|考试地点|考场号|考场|考试教室|地点|教室)\s*[:：是为在]?\s*([^\n，。,;；（）()]{2,26})""",
)

/**
 * Extracts structured exam time, normalized ISO date (`yyyy-MM-dd`), and exam room/location
 * from Chaoxing exam notice text (supports both full `yyyy-M-d` and yearless `M月d日` dates).
 */
fun extractChaoxingExamNoticeHint(
  title: String,
  preview: String,
  publishedAt: String = "",
  nowEpochMs: Long = System.currentTimeMillis(),
): ChaoxingExamNoticeHint {
  val text = listOf(title.trim(), preview.trim()).filter { it.isNotBlank() }.joinToString("\n")
  if (text.isBlank()) return ChaoxingExamNoticeHint()

  val refEpochMs = parseChaoxingNoticeEpochMs(publishedAt, nowEpochMs) ?: nowEpochMs
  val refDate = Instant.ofEpochMilli(refEpochMs).atZone(CHAOXING_CHINA_ZONE).toLocalDate()

  var examTimeText = ""
  var examDateIso = ""

  EXAM_HINT_FULL_DATE_REGEX.find(text)?.let { m ->
    val y = m.groupValues[1].toIntOrNull()
    val mo = m.groupValues[2].toIntOrNull()
    val d = m.groupValues[3].toIntOrNull()
    val timeRange = m.groupValues[4].trim()
    val parsed = if (y != null && mo != null && d != null) runCatching { LocalDate.of(y, mo, d) }.getOrNull() else null
    if (parsed != null) {
      examDateIso = parsed.toString()
      examTimeText = if (timeRange.isNotBlank()) "${parsed.monthValue}月${parsed.dayOfMonth}日 $timeRange" else parsed.toString()
    }
  }

  if (examDateIso.isBlank()) {
    EXAM_HINT_MONTH_DAY_REGEX.find(text)?.let { m ->
      val mo = m.groupValues[1].toIntOrNull()
      val d = m.groupValues[2].toIntOrNull()
      val timeRange = m.groupValues[3].trim()
      if (mo != null && mo in 1..12 && d != null && d in 1..31) {
        val resolvedYear = when {
          refDate.monthValue >= 11 && mo <= 2 -> refDate.year + 1
          refDate.monthValue <= 2 && mo >= 11 -> refDate.year - 1
          else -> refDate.year
        }
        val parsed = runCatching { LocalDate.of(resolvedYear, mo, d) }.getOrNull()
        if (parsed != null) {
          examDateIso = parsed.toString()
          examTimeText = if (timeRange.isNotBlank()) "${mo}月${d}日 $timeRange" else "${mo}月${d}日"
        }
      }
    }
  }

  val place = EXAM_HINT_PLACE_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    .trimEnd('。', '，', ',', ';', '；', '、')

  return ChaoxingExamNoticeHint(
    examTimeText = examTimeText,
    examPlaceText = place,
    examDateIso = examDateIso,
  )
}
private val CHAOXING_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val NOTICE_FULL_DATE_REGEX = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?(?:[T\s]+(\d{1,2}):(\d{2})(?::(\d{2}))?)?""")
private val NOTICE_MONTH_DAY_REGEX = Regex("""(?<!\d)(\d{1,2})[-/.月](\d{1,2})日?(?:\s+(\d{1,2}):(\d{2})(?::(\d{2}))?)?""")
private val NOTICE_TIME_ONLY_REGEX = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""")
private val NOTICE_MINUTES_AGO_REGEX = Regex("""(\d+)\s*分钟前""")
private val NOTICE_HOURS_AGO_REGEX = Regex("""(\d+)\s*小时前""")
private val NOTICE_DAYS_AGO_REGEX = Regex("""(\d+)\s*天前""")

/**
 * Parses Chaoxing notice publish timestamps into epoch milliseconds (Asia/Shanghai)
 * for accurate descending sort and recent-3-days partitioning.
 */
fun parseChaoxingNoticeEpochMs(
  publishedAt: String,
  nowEpochMs: Long = System.currentTimeMillis(),
): Long? {
  val trimmed = publishedAt.trim()
  if (trimmed.isBlank()) return null

  val numeric = trimmed.toLongOrNull()
  if (numeric != null) {
    return when {
      numeric > 1_000_000_000_000L -> numeric
      numeric > 1_000_000_000L -> numeric * 1_000L
      else -> null
    }
  }

  val nowZoned = Instant.ofEpochMilli(nowEpochMs).atZone(CHAOXING_CHINA_ZONE)
  val today = nowZoned.toLocalDate()

  if (trimmed == "刚刚" || trimmed.contains("刚刚")) {
    return nowEpochMs
  }
  NOTICE_MINUTES_AGO_REGEX.find(trimmed)?.groupValues?.get(1)?.toLongOrNull()?.let { mins ->
    return nowEpochMs - mins * 60_000L
  }
  NOTICE_HOURS_AGO_REGEX.find(trimmed)?.groupValues?.get(1)?.toLongOrNull()?.let { hrs ->
    return nowEpochMs - hrs * 3_600_000L
  }
  NOTICE_DAYS_AGO_REGEX.find(trimmed)?.groupValues?.get(1)?.toLongOrNull()?.let { days ->
    return nowEpochMs - days * 86_400_000L
  }

  if (trimmed.contains("今天") || trimmed.contains("昨天") || trimmed.contains("前天")) {
    val offsetDays = when {
      trimmed.contains("前天") -> 2L
      trimmed.contains("昨天") -> 1L
      else -> 0L
    }
    val timeMatch = NOTICE_TIME_ONLY_REGEX.find(trimmed)
    val hour = timeMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val minute = timeMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
    val second = timeMatch?.groupValues?.get(3)?.toIntOrNull() ?: 0
    return runCatching {
      today.minusDays(offsetDays)
        .atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59), second.coerceIn(0, 59))
        .atZone(CHAOXING_CHINA_ZONE)
        .toInstant()
        .toEpochMilli()
    }.getOrNull()
  }

  NOTICE_FULL_DATE_REGEX.find(trimmed)?.let { m ->
    val year = m.groupValues[1].toIntOrNull() ?: return@let
    val month = m.groupValues[2].toIntOrNull() ?: return@let
    val day = m.groupValues[3].toIntOrNull() ?: return@let
    val hour = m.groupValues[4].toIntOrNull() ?: 0
    val minute = m.groupValues[5].toIntOrNull() ?: 0
    val second = m.groupValues[6].toIntOrNull() ?: 0
    return runCatching {
      LocalDateTime.of(year, month, day, hour, minute, second)
        .atZone(CHAOXING_CHINA_ZONE)
        .toInstant()
        .toEpochMilli()
    }.getOrNull()
  }

  NOTICE_MONTH_DAY_REGEX.find(trimmed)?.let { m ->
    val month = m.groupValues[1].toIntOrNull() ?: return@let
    val day = m.groupValues[2].toIntOrNull() ?: return@let
    val hour = m.groupValues[3].toIntOrNull() ?: 0
    val minute = m.groupValues[4].toIntOrNull() ?: 0
    val second = m.groupValues[5].toIntOrNull() ?: 0
    val candidateThisYear = runCatching {
      LocalDateTime.of(today.year, month, day, hour, minute, second)
        .atZone(CHAOXING_CHINA_ZONE)
        .toInstant()
        .toEpochMilli()
    }.getOrNull() ?: return@let
    // If month-day is more than 3 days in the future, it belongs to the previous year.
    return if (candidateThisYear > nowEpochMs + 3L * 86_400_000L) {
      runCatching {
        LocalDateTime.of(today.year - 1, month, day, hour, minute, second)
          .atZone(CHAOXING_CHINA_ZONE)
          .toInstant()
          .toEpochMilli()
      }.getOrDefault(candidateThisYear)
    } else {
      candidateThisYear
    }
  }

  // Fallback for "HH:mm" only (today's notice)
  if (Regex("""^\d{1,2}:\d{2}(:\d{2})?$""").matches(trimmed)) {
    val m = NOTICE_TIME_ONLY_REGEX.find(trimmed)
    val hour = m?.groupValues?.get(1)?.toIntOrNull() ?: return null
    val minute = m.groupValues[2].toIntOrNull() ?: return null
    val second = m.groupValues[3].toIntOrNull() ?: 0
    return runCatching {
      LocalDate.from(today)
        .atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59), second.coerceIn(0, 59))
        .atZone(CHAOXING_CHINA_ZONE)
        .toInstant()
        .toEpochMilli()
    }.getOrNull()
  }

  return null
}

/** Sorts Chaoxing notices strictly by publish time descending (newest first). */
fun sortChaoxingNoticesByTime(
  notices: List<ChaoxingNotice>,
  nowEpochMs: Long = System.currentTimeMillis(),
): List<ChaoxingNotice> =
  notices.sortedWith(
    compareByDescending<ChaoxingNotice> { it.publishedEpochMs(nowEpochMs) ?: Long.MIN_VALUE }
      .thenByDescending { it.updatedAtEpochMs }
      .thenBy { it.id },
  )

fun isTruncatedCourseName(name: String): Boolean {
  val t = name.trim()
  if (t.endsWith("...") || t.endsWith("…") || t.endsWith("..")) return true
  if (t.endsWith("（") || t.endsWith("(") || t.endsWith("【") || t.endsWith("[") || t.endsWith("—") || t.endsWith("-")) return true
  val openParens = t.count { it == '（' || it == '(' }
  val closeParens = t.count { it == '）' || it == ')' }
  return openParens > closeParens
}

/**
 * Expands a truncated or shortened course name (e.g. "高等数学..." or server hard-cut "高等数学A（")
 * against full Chaoxing / JWXS / notice course titles.
 */
fun resolveFullCourseName(candidate: String, knownFullNames: Collection<String>): String {
  val trimmed = candidate.trim()
  if (trimmed.isBlank()) return trimmed
  val explicitEllipsis = isTruncatedCourseName(trimmed)
  val prefix = trimmed.trimEnd('.', '…', '·', ' ', '（', '(', '【', '[').trim()
  if (prefix.length < 2) return trimmed
  // Without an explicit ellipsis, require at least 4 chars to avoid accidental prefix collisions.
  if (!explicitEllipsis && prefix.length < 4) return trimmed
  val cleanKnown = knownFullNames
    .map { it.trim() }
    .filter { it.length > prefix.length && !isTruncatedCourseName(it) }
    .distinct()
  val directMatch = cleanKnown
    .filter { it.startsWith(prefix, ignoreCase = true) }
    .minByOrNull { it.length }
  if (directMatch != null) return directMatch
  val normalizedPrefix = normalizeCourseMatchKey(prefix)
  if (normalizedPrefix.length < if (explicitEllipsis) 2 else 4) return trimmed
  return cleanKnown
    .filter {
      val norm = normalizeCourseMatchKey(it)
      norm.startsWith(normalizedPrefix) && norm.length > normalizedPrefix.length
    }
    .minByOrNull { it.length }
    ?: trimmed
}

/** Normalizes course titles for fuzzy matching between JWXS timetable and Chaoxing courses. */
fun normalizeCourseMatchKey(raw: String): String =
  raw.trim()
    .replace(Regex("""[（(【\[][^\)）\]】]*[\)）\]】]"""), "")
    .replace(Regex("""[^\p{L}\p{N}]"""), "")
    .lowercase()
