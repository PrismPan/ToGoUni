package com.togouni.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

/** Unified representation of a Chaoxing online exam or exam-related course notice linked to a timetable course. */
data class TimetableLinkedChaoxingExam(
  val id: String,
  val title: String,
  val timeText: String = "",
  val placeText: String = "",
  val sourceLabel: String = "学习通考试",
)

/** All Chaoxing assignments and JWXS/Chaoxing exams associated with a single timetable course. */
data class TimetableCourseLinks(
  val pendingHomeworks: List<ChaoxingTodoItem> = emptyList(),
  val jwxsExams: List<JwxsExamItem> = emptyList(),
  val chaoxingExams: List<TimetableLinkedChaoxingExam> = emptyList(),
) {
  val hasAnyExam: Boolean
    get() = jwxsExams.isNotEmpty() || chaoxingExams.isNotEmpty()

  val pendingHomeworkCount: Int
    get() = pendingHomeworks.size
}

/**
 * Multi-signal fuzzy linker matching JWXS timetable courses with Chaoxing homework,
 * Chaoxing online exams / exam notices, and JWXS official exams.
 *
 * Combines:
 * 1) Exact `courseCode` match (for JWXS exams);
 * 2) Normalized key & core-stem matching (stripping brackets, level letters, roman numerals, class/grade suffixes);
 * 3) Bidirectional Chinese university course abbreviation expansion (e.g. `高数` <-> `高等数学`);
 * 4) Teacher-name correlation via `ChaoxingCourse.teacherName` / `ChaoxingNotice.senderName`;
 * 5) Lab-vs-lecture (`实验`/`实训`/`课程设计`) separation and best-match assignment to avoid cross-pollution.
 */
class TimetableCourseLinkIndex private constructor(
  private val linksByCourseKey: Map<String, TimetableCourseLinks>,
) {
  fun linksFor(course: CourseSession): TimetableCourseLinks =
    linksByCourseKey[courseIdentityKey(course)] ?: EMPTY_LINKS

  companion object {
    private val CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    private val EMPTY_LINKS = TimetableCourseLinks()

    private const val MIN_MATCH_SCORE = 60
    private const val STALE_NOTICE_WINDOW_MS = 45L * 86_400_000L

    private val LEADING_COURSE_CODE_REGEX = Regex("""^[（(【\[]\s*[A-Za-z0-9_-]{4,20}\s*[\)）\]】]\s*""")
    private val BRACKETED_CONTENT_REGEX = Regex("""[（(【\[][^\)）\]】]*[\)）\]】]""")
    private val TRAILING_ELLIPSIS_REGEX = Regex("""[.…·\s（(【\[—-]+$""")
    private val TERM_OR_YEAR_TOKEN_REGEX = Regex("""(?:20\d{2}[-–—/]\d{2,4}[-–—/]?\d?|\d{2}-\d{2}-\d|20\d{2}[春夏秋冬上下]?|\d{2}级|\d{4,6})""")
    private val CLASS_SUFFIX_REGEX = Regex("""(?:[一二三四五六七八九十\d]{1,3}班|理[一二三四五六七八九十\d]{1,2}|文[一二三四五六七八九十\d]{1,2}|工[一二三四五六七八九十\d]{1,2})$""")
    private val TRAILING_LEVEL_REGEX = Regex("""(?:[ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ]+|[ivx]{1,3}|[a-d]\d{0,2}|\d{1,2}|[上下])$""")
    private val TEACHER_SPLIT_REGEX = Regex("""[,，、;；/\s]+""")
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]""")
    private val HANZI_REGEX = Regex("""[\u4e00-\u9fa5]""")

    /** Common Chinese university course abbreviations mapped to canonical full names (longest prefix first). */
    private val COURSE_ABBREVIATIONS: List<Pair<String, String>> = listOf(
      "习思想" to "习近平新时代中国特色社会主义思想概论",
      "近现代史" to "中国近现代史纲要",
      "近代史" to "中国近现代史纲要",
      "大计基" to "大学计算机基础",
      "概率论" to "概率论与数理统计",
      "高数" to "高等数学",
      "线代" to "线性代数",
      "概率" to "概率论与数理统计",
      "大物" to "大学物理",
      "大英" to "大学英语",
      "大语" to "大学语文",
      "大计" to "大学计算机",
      "计基" to "大学计算机基础",
      "马原" to "马克思主义基本原理",
      "毛概" to "毛泽东思想和中国特色社会主义理论体系概论",
      "习概" to "习近平新时代中国特色社会主义思想概论",
      "思修" to "思想道德与法治",
      "思法" to "思想道德与法治",
      "史纲" to "中国近现代史纲要",
      "形策" to "形势与政策",
      "军理" to "军事理论",
      "计网" to "计算机网络",
      "计组" to "计算机组成原理",
      "操统" to "操作系统",
      "数电" to "数字电子技术",
      "模电" to "模拟电子技术",
      "电工" to "电工电子技术",
      "工图" to "工程制图",
      "画法" to "画法几何",
      "数分" to "数学分析",
      "高代" to "高等代数",
      "复变" to "复变函数",
      "离散" to "离散数学",
      "程设" to "程序设计",
      "机原" to "机械原理",
      "机设" to "机械设计",
      "材力" to "材料力学",
      "理力" to "理论力学",
      "流力" to "流体力学",
      "纺材" to "纺织材料学",
      "数逻" to "数字逻辑",
      "体能" to "大学体育",
    )

    private val LAB_KEYWORDS = listOf("实验", "实训", "实习", "课程设计", "课设", "上机")

    private data class CourseCandidate(
      val identityKey: String,
      val baseCourseCode: String,
      val rawName: String,
      val normalizedKey: String,
      val coreStem: String,
      val expandedStem: String,
      val teachers: Set<String>,
      val isLab: Boolean,
    )

    internal fun courseIdentityKey(course: CourseSession): String {
      val code = normalizeCourseCode(course.courseCode)
      val nameKey = normalizeCourseMatchKey(course.courseName)
      return if (code.isNotBlank()) "$code|$nameKey" else nameKey
    }

    fun build(
      courses: List<CourseSession>,
      chaoxingCourses: List<ChaoxingCourse> = emptyList(),
      chaoxingTodos: List<ChaoxingTodoItem> = emptyList(),
      chaoxingNotices: List<ChaoxingNotice> = emptyList(),
      jwxsExams: List<JwxsExamItem> = emptyList(),
      nowEpochMs: Long = System.currentTimeMillis(),
    ): TimetableCourseLinkIndex {
      if (courses.isEmpty()) return TimetableCourseLinkIndex(emptyMap())

      // Deduplicate recurring weekly sessions of the same course into distinct course candidates.
      val candidates = courses
        .groupBy { courseIdentityKey(it) }
        .filterKeys { it.isNotBlank() }
        .map { (identityKey, group) ->
          val rep = group.first()
          val allTeachers = group
            .flatMap { parseTeachers(it.teacherName) }
            .toSet()
          val coreStem = extractCoreCourseStem(rep.courseName)
          CourseCandidate(
            identityKey = identityKey,
            baseCourseCode = normalizeCourseCode(rep.courseCode),
            rawName = rep.courseName,
            normalizedKey = normalizeCourseMatchKey(rep.courseName),
            coreStem = coreStem,
            expandedStem = expandAbbreviations(coreStem),
            teachers = allTeachers,
            isLab = isLabCourse(rep.courseName),
          )
        }

      val teacherCourseCount = mutableMapOf<String, Int>()
      candidates.forEach { c ->
        c.teachers.forEach { t ->
          teacherCourseCount[t] = (teacherCourseCount[t] ?: 0) + 1
        }
      }

      // Build Chaoxing course lookup tables for resolving teacher names & full names by courseId/courseName.
      val cxCourseById = HashMap<String, ChaoxingCourse>()
      val cxCourseByNormName = HashMap<String, ChaoxingCourse>()
      chaoxingCourses.forEach { cx ->
        if (cx.courseId.isNotBlank()) cxCourseById[cx.courseId] = cx
        val norm = normalizeCourseMatchKey(cx.courseName)
        if (norm.isNotBlank() && !cxCourseByNormName.containsKey(norm)) {
          cxCourseByNormName[norm] = cx
        }
      }

      val homeworksMap = LinkedHashMap<String, MutableList<ChaoxingTodoItem>>()
      val jwxsExamsMap = LinkedHashMap<String, MutableList<JwxsExamItem>>()
      val chaoxingExamsMap = LinkedHashMap<String, MutableList<TimetableLinkedChaoxingExam>>()

      // 1. Link JWXS official exams
      jwxsExams.forEach { exam ->
        val matchedKey = findBestCourseKey(
          rawCourseName = exam.courseName,
          courseCode = exam.courseCode,
          teachers = emptySet(),
          candidates = candidates,
          teacherCourseCount = teacherCourseCount,
        ) ?: return@forEach
        jwxsExamsMap.getOrPut(matchedKey) { mutableListOf() }.add(exam)
      }

      // 2. Link pending Chaoxing todos (split online exams vs regular homeworks)
      chaoxingTodos
        .filter { it.isPending }
        .forEach { todo ->
          val cxCourse = cxCourseById[todo.courseId]
            ?: cxCourseByNormName[normalizeCourseMatchKey(todo.courseName)]
          val effectiveCourseName = when {
            cxCourse != null && cxCourse.courseName.isNotBlank() &&
              (todo.courseName.isBlank() || isTruncatedCourseName(todo.courseName)) -> cxCourse.courseName
            else -> todo.courseName
          }
          val teachers = parseTeachers(cxCourse?.teacherName.orEmpty())
          val matchedKey = findBestCourseKey(
            rawCourseName = effectiveCourseName,
            courseCode = "",
            teachers = teachers,
            candidates = candidates,
            teacherCourseCount = teacherCourseCount,
          ) ?: return@forEach

          if (todo.isExam) {
            chaoxingExamsMap.getOrPut(matchedKey) { mutableListOf() }.add(
              TimetableLinkedChaoxingExam(
                id = "cx_todo_${todo.id}",
                title = todo.title,
                timeText = if (todo.deadlineText.isNotBlank()) "截止 ${todo.deadlineText}" else todo.displayStatusLabel,
                placeText = "学习通线上考试",
                sourceLabel = "学习通考试",
              ),
            )
          } else {
            homeworksMap.getOrPut(matchedKey) { mutableListOf() }.add(todo)
          }
        }

      // 3. Link upcoming Chaoxing exam-related notices
      val today = Instant.ofEpochMilli(nowEpochMs).atZone(CHINA_ZONE).toLocalDate()
      val staleCutoffMs = nowEpochMs - STALE_NOTICE_WINDOW_MS
      chaoxingNotices
        .filter { it.isExamRelated }
        .forEach { notice ->
          val hint = extractChaoxingExamNoticeHint(
            title = notice.title,
            preview = notice.preview,
            publishedAt = notice.publishedAt,
            nowEpochMs = nowEpochMs,
          )
          val extractedDate = hint.examDateIso.takeIf { it.isNotBlank() }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
          }
          if (extractedDate != null && extractedDate.isBefore(today)) return@forEach
          val pubMs = notice.publishedEpochMs(nowEpochMs)
          if (extractedDate == null && pubMs != null && pubMs < staleCutoffMs) return@forEach

          val cxCourse = cxCourseByNormName[normalizeCourseMatchKey(notice.courseName)]
          val teachers = (parseTeachers(notice.senderName) + parseTeachers(cxCourse?.teacherName.orEmpty())).toSet()
          val primaryCourseName = notice.courseName.ifBlank { notice.title }
          val matchedKey = findBestCourseKey(
            rawCourseName = primaryCourseName,
            courseCode = "",
            teachers = teachers,
            candidates = candidates,
            teacherCourseCount = teacherCourseCount,
            allowWeakTeacherOnly = notice.courseName.isNotBlank(),
          ) ?: return@forEach

          val timeDisplay = hint.examTimeText.ifBlank {
            if (notice.publishedAt.isNotBlank()) "发布于 ${notice.publishedAt}" else "详见学习通通知"
          }
          chaoxingExamsMap.getOrPut(matchedKey) { mutableListOf() }.add(
            TimetableLinkedChaoxingExam(
              id = "cx_notice_${notice.id}",
              title = notice.title,
              timeText = timeDisplay,
              placeText = hint.examPlaceText,
              sourceLabel = "学习通通知",
            ),
          )
        }

      val result = LinkedHashMap<String, TimetableCourseLinks>()
      candidates.forEach { c ->
        val hws = homeworksMap[c.identityKey].orEmpty()
        val jExams = jwxsExamsMap[c.identityKey].orEmpty()
        val cxExams = chaoxingExamsMap[c.identityKey].orEmpty()
        if (hws.isNotEmpty() || jExams.isNotEmpty() || cxExams.isNotEmpty()) {
          result[c.identityKey] = TimetableCourseLinks(
            pendingHomeworks = hws,
            jwxsExams = jExams,
            chaoxingExams = cxExams,
          )
        }
      }
      return TimetableCourseLinkIndex(result)
    }

    private fun findBestCourseKey(
      rawCourseName: String,
      courseCode: String,
      teachers: Set<String>,
      candidates: List<CourseCandidate>,
      teacherCourseCount: Map<String, Int>,
      allowWeakTeacherOnly: Boolean = true,
    ): String? {
      val cleanCode = normalizeCourseCode(courseCode)
      if (cleanCode.isNotBlank()) {
        val codeHit = candidates.firstOrNull {
          it.baseCourseCode.isNotBlank() && it.baseCourseCode.equals(cleanCode, ignoreCase = true)
        }
        if (codeHit != null) return codeHit.identityKey
      }

      val trimmedName = rawCourseName.trim()
      if (trimmedName.isBlank() && teachers.isEmpty()) return null

      val normKey = normalizeCourseMatchKey(trimmedName)
      val coreStem = extractCoreCourseStem(trimmedName)
      val expandedStem = expandAbbreviations(coreStem)
      val itemIsLab = isLabCourse(trimmedName)

      var bestKey: String? = null
      var bestScore = 0
      for (candidate in candidates) {
        val score = scoreCandidate(
          itemNormKey = normKey,
          itemCoreStem = coreStem,
          itemExpandedStem = expandedStem,
          itemIsLab = itemIsLab,
          itemTeachers = teachers,
          candidate = candidate,
          teacherCourseCount = teacherCourseCount,
          allowWeakTeacherOnly = allowWeakTeacherOnly,
        )
        if (score > bestScore) {
          bestScore = score
          bestKey = candidate.identityKey
        }
      }
      return if (bestScore >= MIN_MATCH_SCORE) bestKey else null
    }

    private fun scoreCandidate(
      itemNormKey: String,
      itemCoreStem: String,
      itemExpandedStem: String,
      itemIsLab: Boolean,
      itemTeachers: Set<String>,
      candidate: CourseCandidate,
      teacherCourseCount: Map<String, Int>,
      allowWeakTeacherOnly: Boolean,
    ): Int {
      val sharedTeachers = itemTeachers.intersect(candidate.teachers)
      val hasTeacherMatch = sharedTeachers.isNotEmpty()
      val isUniqueTeacherCourse = sharedTeachers.any { (teacherCourseCount[it] ?: 0) == 1 }
      val labPenalty = if (itemIsLab != candidate.isLab) -35 else 0

      // 1. Exact normalized key match
      if (itemNormKey.isNotBlank() && itemNormKey == candidate.normalizedKey) {
        return 96 + (if (hasTeacherMatch) 4 else 0)
      }

      var baseScore = 0

      // 2. Exact core stem or expanded abbreviation stem match
      if (itemCoreStem.isNotBlank() && candidate.coreStem.isNotBlank()) {
        when {
          itemCoreStem == candidate.coreStem -> baseScore = max(baseScore, 90)
          itemExpandedStem == candidate.expandedStem -> baseScore = max(baseScore, 88)
          itemExpandedStem == candidate.coreStem || itemCoreStem == candidate.expandedStem ->
            baseScore = max(baseScore, 86)
        }
      }

      // 3. Prefix / containment between expanded stems (e.g. "高等数学纺织" startsWith "高等数学")
      if (baseScore < 84 && itemExpandedStem.length >= 2 && candidate.expandedStem.length >= 2) {
        val a = itemExpandedStem
        val b = candidate.expandedStem
        val shorter = min(a.length, b.length)
        val longer = max(a.length, b.length)
        when {
          a.startsWith(b) || b.startsWith(a) -> {
            // Require >= 2 chars; boost when prefix covers >= 3 chars or is a clean subject stem
            val prefixScore = when {
              shorter >= 4 -> 82
              shorter == 3 -> 76
              shorter == 2 && longer <= 6 -> 68
              else -> 54
            }
            baseScore = max(baseScore, prefixScore)
          }
          shorter >= 3 && (a.contains(b) || b.contains(a)) -> {
            val containScore = if (shorter >= 4) 74 else 66
            baseScore = max(baseScore, containScore)
          }
        }
      }

      // 4. Bigram Dice + ordered Hanzi subsequence fallback
      if (baseScore < 72 && itemExpandedStem.length >= 2 && candidate.expandedStem.length >= 2) {
        val dice = bigramDice(itemExpandedStem, candidate.expandedStem)
        val sharedHanzi = countSharedHanzi(itemExpandedStem, candidate.expandedStem)
        if (sharedHanzi >= 2 && dice >= 0.55) {
          val simScore = (45 + (dice * 35).toInt()).coerceAtMost(76)
          baseScore = max(baseScore, simScore)
        } else if (sharedHanzi >= 2 && isOrderedSubsequence(itemExpandedStem, candidate.expandedStem)) {
          val ratio = min(itemExpandedStem.length, candidate.expandedStem.length).toDouble() /
            max(itemExpandedStem.length, candidate.expandedStem.length).toDouble()
          if (ratio >= 0.45) {
            baseScore = max(baseScore, 62 + (ratio * 14).toInt())
          }
        }
      }

      // 5. Teacher-name boost / unique-teacher fallback
      val total = when {
        hasTeacherMatch && baseScore >= 40 -> baseScore + 25 + labPenalty
        hasTeacherMatch && allowWeakTeacherOnly && isUniqueTeacherCourse && labPenalty == 0 -> 72
        else -> baseScore + labPenalty
      }
      return total.coerceAtLeast(0)
    }

    internal fun normalizeCourseCode(raw: String): String {
      val trimmed = raw.trim()
      if (trimmed.isBlank()) return ""
      // Strip sequence suffix like "10811156-02" -> "10811156"
      return trimmed.substringBefore('-').trim().lowercase()
    }

    internal fun extractCoreCourseStem(raw: String): String {
      var s = raw.trim()
      if (s.isBlank()) return ""
      s = s.replace(LEADING_COURSE_CODE_REGEX, "")
      s = s.replace(BRACKETED_CONTENT_REGEX, "")
      s = s.replace(TRAILING_ELLIPSIS_REGEX, "")
      s = s.replace(TERM_OR_YEAR_TOKEN_REGEX, "")
      s = s.replace(NON_ALNUM_REGEX, "").lowercase()
      // Strip trailing class/level/roman markers iteratively (keeping at least 2 chars)
      var prev: String
      do {
        prev = s
        val strippedClass = s.replace(CLASS_SUFFIX_REGEX, "")
        if (strippedClass.length >= 2) s = strippedClass
        val strippedLevel = s.replace(TRAILING_LEVEL_REGEX, "")
        if (strippedLevel.length >= 2) s = strippedLevel
      } while (s != prev)
      return s
    }

    internal fun expandAbbreviations(stem: String): String {
      if (stem.isBlank()) return ""
      for ((abbr, full) in COURSE_ABBREVIATIONS) {
        if (stem.startsWith(abbr) && !stem.startsWith(full)) {
          return full + stem.removePrefix(abbr)
        }
      }
      return stem
    }

    internal fun parseTeachers(raw: String): Set<String> {
      if (raw.isBlank()) return emptySet()
      return raw.split(TEACHER_SPLIT_REGEX)
        .map { it.trim().trimEnd('*', '＊') }
        .filter { it.length >= 2 }
        .toSet()
    }

    internal fun isLabCourse(raw: String): Boolean =
      LAB_KEYWORDS.any { raw.contains(it, ignoreCase = true) }

    private fun bigramDice(a: String, b: String): Double {
      if (a.length < 2 || b.length < 2) return 0.0
      val setA = HashSet<String>()
      for (i in 0 until a.length - 1) setA += a.substring(i, i + 2)
      val setB = HashSet<String>()
      for (i in 0 until b.length - 1) setB += b.substring(i, i + 2)
      val intersect = setA.count { it in setB }
      return (2.0 * intersect) / (setA.size + setB.size).toDouble()
    }

    private fun countSharedHanzi(a: String, b: String): Int {
      val setA = HANZI_REGEX.findAll(a).map { it.value }.toSet()
      val setB = HANZI_REGEX.findAll(b).map { it.value }.toSet()
      return setA.count { it in setB }
    }

    private fun isOrderedSubsequence(a: String, b: String): Boolean {
      val (short, long) = if (a.length <= b.length) a to b else b to a
      var i = 0
      for (ch in long) {
        if (i < short.length && ch == short[i]) i++
      }
      return i == short.length
    }
  }
}
