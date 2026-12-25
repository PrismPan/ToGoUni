package com.togouni.core.model

import java.time.LocalTime
import kotlin.math.roundToInt

/**
 * Pure JVM academic analytics, client-side GPA simulator, local timetable override merger,
 * and Tiangong 10-period free-classroom slot window resolver.
 */
object JwxsAcademicAnalyzer {
  fun scoreToStandardGpa(score: Double): Double = when {
    score >= 90.0 -> 4.0
    score >= 85.0 -> 3.7
    score >= 82.0 -> 3.3
    score >= 78.0 -> 3.0
    score >= 75.0 -> 2.7
    score >= 72.0 -> 2.3
    score >= 68.0 -> 2.0
    score >= 64.0 -> 1.5
    score >= 60.0 -> 1.0
    else -> 0.0
  }

  fun parseTextScoreToNumeric(raw: String): Double? {
    val clean = raw.trim()
    clean.toDoubleOrNull()?.let { return it }
    return when {
      clean.contains("优秀") || clean.equals("A", ignoreCase = true) -> 95.0
      clean.contains("良好") || clean.equals("B", ignoreCase = true) -> 85.0
      clean.contains("中等") || clean.equals("C", ignoreCase = true) -> 75.0
      clean.contains("及格") || clean.contains("通过") || clean.equals("D", ignoreCase = true) -> 65.0
      clean.contains("不及格") || clean.contains("未通过") || clean.equals("F", ignoreCase = true) -> 50.0
      else -> null
    }
  }

  fun effectiveGpa(item: JwxsGradeItem): Double? {
    if (!item.hasPublishedScore) return null
    item.gpa?.takeIf { it.isFinite() && it >= 0.0 }?.let { return it }
    val score = item.scoreNumeric ?: parseTextScoreToNumeric(item.scoreText) ?: return null
    return scoreToStandardGpa(score)
  }

  fun effectiveScore(item: JwxsGradeItem): Double? {
    if (!item.hasPublishedScore) return null
    return item.scoreNumeric?.takeIf { it.isFinite() && it >= 0.0 } ?: parseTextScoreToNumeric(item.scoreText)
  }

  private val FULL_TERM_CODE_REGEX = Regex("""(\d{4})-(\d{4})-([12])(?:-(\d+))?""")
  private val YEAR_ONLY_REGEX = Regex("""(\d{4})-(\d{4})""")
  private val SUB_COURSE_SUFFIX_REGEX = Regex("""^[A-Za-z]\d{1,3}$""")

  /**
   * Normalizes URP term codes across `allPassingScores` (`termCode="1"` + `zxjxjhh="2026-2027-1-1"`)
   * and `thisTermScores` (`termCode="2026-2027"` + `termName="秋"` + `id.executiveEducationPlanNumber`).
   */
  fun canonicalizeTermCode(rawTermCode: String, rawTermName: String = ""): String {
    val code = rawTermCode.trim()
    val name = rawTermName.trim()
    FULL_TERM_CODE_REGEX.find(code)?.let { m ->
      val y1 = m.groupValues[1]
      val y2 = m.groupValues[2]
      val sem = m.groupValues[3]
      val tail = m.groupValues[4].ifBlank { "1" }
      return "$y1-$y2-$sem-$tail"
    }
    val yearFromCode = YEAR_ONLY_REGEX.find(code)?.value
    val yearFromName = YEAR_ONLY_REGEX.find(name)?.value
    val yearSpan = yearFromCode ?: yearFromName
    val semDigit = inferSemesterDigit(code, name)
    if (!yearSpan.isNullOrBlank() && !semDigit.isNullOrBlank()) {
      return "$yearSpan-$semDigit-1"
    }
    return code
  }

  /**
   * Formats a clean student-facing term label that always preserves academic year whenever known
   * (e.g. `2026-2027秋`, `2025秋`) and strips noisy URP suffixes such as `(两学期)`.
   */
  fun formatDisplayTermLabel(termCode: String, termName: String): String {
    val cleanCode = termCode.trim()
    val cleanName = termName.trim()
      .replace(Regex("""[（(]两学期[）)]"""), "")
      .replace(Regex("""[（(]三学期[）)]"""), "")
      .trim()
    if (cleanName.contains(Regex("""\d{4}"""))) {
      return cleanName
        .replace("学年第一学期", "秋")
        .replace("学年第二学期", "春")
        .replace("学年秋", "秋")
        .replace("学年春", "春")
        .replace("第一学期", "秋")
        .replace("第二学期", "春")
        .trim()
    }
    FULL_TERM_CODE_REGEX.find(cleanCode)?.let { m ->
      val y1 = m.groupValues[1]
      val y2 = m.groupValues[2]
      val sem = if (m.groupValues[3] == "1") "秋" else "春"
      return "$y1-$y2$sem"
    }
    YEAR_ONLY_REGEX.find(cleanCode)?.let { m ->
      if (cleanName.isNotBlank()) return "${m.value}$cleanName"
      return m.value
    }
    return cleanName.ifBlank { cleanCode.ifBlank { "未知学期" } }
  }

  /**
   * Deterministic, idempotent normalizer and deduplicator for JWXS grades across
   * `allPassingScores`, `thisTermScores`, `unpassedScores`, and offline Room cache:
   * - Unifies `termCode` / `termName` and normalizes score formatting (`"90.0"` -> `"90"`).
   * - Strips fabricated `0.0` GPAs from unpublished courses (`!hasPublishedScore`) while keeping
   *   the course visible so no course metadata is lost.
   * - Merges duplicates across endpoints with field-union enrichment (including base vs sub-course
   *   codes such as `12200011` vs `12200011S02` within the same term & course name).
   * - Preserves distinct terms and retake attempts without ever over-merging.
   */
  fun deduplicateAndNormalizeGrades(grades: List<JwxsGradeItem>): List<JwxsGradeItem> {
    if (grades.isEmpty()) return emptyList()
    val normalized = grades.map(::normalizeSingleGrade)
    val merged = mutableListOf<JwxsGradeItem>()
    for (candidate in normalized) {
      val existingIdx = merged.indexOfFirst { existing -> areSameGradeRecord(existing, candidate) }
      if (existingIdx < 0) {
        merged += candidate
      } else {
        merged[existingIdx] = mergeGradePair(merged[existingIdx], candidate)
      }
    }
    return merged
  }

  /**
   * Resolves true top-level curriculum plan modules without falsely treating child nodes whose
   * `parentId == "0"` as roots when a real module with `id == "0"` exists (Tiangong URP zNodes
   * assigns `id = "0", pId = "-1"` to the first root module and `pId = "0"` to its children).
   */
  fun isPlanRootModule(module: JwxsPlanModule, modulesById: Map<String, JwxsPlanModule>): Boolean {
    val pid = module.parentId.trim()
    return pid.isBlank() || pid == "-1" || pid == module.id || pid !in modulesById
  }

  fun resolvePlanRootModules(modules: List<JwxsPlanModule>): List<JwxsPlanModule> {
    if (modules.isEmpty()) return emptyList()
    val unique = modules.distinctBy { it.id }
    val byId = unique.associateBy { it.id }
    return unique.filter { isPlanRootModule(it, byId) }.ifEmpty { unique }
  }

  fun summarizePlanCredits(modules: List<JwxsPlanModule>): JwxsPlanCreditSummary {
    val roots = resolvePlanRootModules(modules)
    return JwxsPlanCreditSummary(
      rootModules = roots,
      totalRequiredCredits = roots.sumOf { it.requiredCredits.coerceAtLeast(0.0) },
      totalEarnedCredits = roots.sumOf { it.earnedCredits.coerceAtLeast(0.0) },
      totalInProgressCredits = roots.sumOf { it.inProgressCredits.coerceAtLeast(0.0) },
    )
  }

  fun computeTermGpaTrends(grades: List<JwxsGradeItem>): List<TermGpaPoint> {
    val cleanGrades = deduplicateAndNormalizeGrades(grades)
    if (cleanGrades.isEmpty()) return emptyList()
    return cleanGrades
      .groupBy { it.termCode.ifBlank { it.termName.ifBlank { "未知学期" } } }
      .entries
      .sortedBy { it.key }
      .mapNotNull { (termCode, items) ->
        var gpaCreditSum = 0.0
        var gpaWeightedSum = 0.0
        var scoreCreditSum = 0.0
        var scoreWeightedSum = 0.0
        var totalCredits = 0.0
        var publishedCount = 0

        items.forEach { g ->
          if (!g.hasPublishedScore) return@forEach
          val cr = g.credit.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
          val gpaVal = effectiveGpa(g)
          val scoreVal = effectiveScore(g)
          if (gpaVal != null || scoreVal != null) {
            totalCredits += cr
            publishedCount++
          }
          if (cr > 0.0 && gpaVal != null) {
            gpaCreditSum += cr
            gpaWeightedSum += cr * gpaVal
          }
          if (cr > 0.0 && scoreVal != null) {
            scoreCreditSum += cr
            scoreWeightedSum += cr * scoreVal
          }
        }
        if (gpaCreditSum <= 0.0 && scoreCreditSum <= 0.0) return@mapNotNull null
        val firstLabel = items.firstOrNull()?.displayTermLabel?.ifBlank { shortTermLabel(termCode) } ?: shortTermLabel(termCode)
        TermGpaPoint(
          termCode = termCode,
          termLabel = shortTermLabel(termCode).ifBlank { firstLabel },
          weightedGpa = if (gpaCreditSum > 0.0) gpaWeightedSum / gpaCreditSum else 0.0,
          weightedAvgScore = if (scoreCreditSum > 0.0) scoreWeightedSum / scoreCreditSum else 0.0,
          totalCredits = totalCredits,
          courseCount = publishedCount,
        )
      }
  }

  fun computeScoreDistribution(grades: List<JwxsGradeItem>): List<ScoreBucketCount> {
    val cleanGrades = deduplicateAndNormalizeGrades(grades)
    var below60 = 0
    var s60 = 0
    var s70 = 0
    var s80 = 0
    var s90 = 0
    cleanGrades.forEach { g ->
      val score = effectiveScore(g) ?: return@forEach
      when {
        score < 60.0 -> below60++
        score < 70.0 -> s60++
        score < 80.0 -> s70++
        score < 90.0 -> s80++
        else -> s90++
      }
    }
    return listOf(
      ScoreBucketCount("<60", below60),
      ScoreBucketCount("60-69", s60),
      ScoreBucketCount("70-79", s70),
      ScoreBucketCount("80-89", s80),
      ScoreBucketCount("90+", s90),
    )
  }

  fun simulateGpa(
    grades: List<JwxsGradeItem>,
    excludedIds: Set<String> = emptySet(),
    scoreOverrides: Map<String, Double> = emptyMap(),
    hypotheticalItems: List<JwxsGradeItem> = emptyList(),
  ): GpaSimulationResult {
    val cleanGrades = deduplicateAndNormalizeGrades(grades)
    val baseline = aggregateWeighted(cleanGrades)
    val active = cleanGrades
      .filterNot { it.id in excludedIds }
      .map { item ->
        val ov = scoreOverrides[item.id]
        if (ov != null) {
          item.copy(scoreNumeric = ov, scoreText = formatScoreText(ov), gpa = scoreToStandardGpa(ov))
        } else {
          item
        }
      } + hypotheticalItems
    val simulated = aggregateWeighted(active)
    return GpaSimulationResult(
      weightedGpa = simulated.gpa,
      weightedAvgScore = simulated.avgScore,
      totalCredits = simulated.credits,
      includedCourses = simulated.count,
      baselineGpa = baseline.gpa,
      deltaGpa = simulated.gpa - baseline.gpa,
    )
  }

  /**
   * Pure deterministic merger combining official JWXS courses with local overrides
   * (CUSTOM_COURSE, RESCHEDULE, NOTE, HIDE). Official courses remain untouched in Room.
   */
  fun mergeCoursesWithOverrides(
    officialCourses: List<CourseSession>,
    overrides: List<JwxsCourseOverride>,
  ): List<CourseSession> {
    if (overrides.isEmpty()) return officialCourses
    val byTarget = overrides.filter { it.targetCourseId.isNotBlank() }.groupBy { it.targetCourseId }
    val hiddenIds = overrides
      .filter { it.overrideType == JwxsCourseOverrideType.HIDE && it.targetCourseId.isNotBlank() }
      .mapTo(HashSet()) { it.targetCourseId }

    val result = mutableListOf<CourseSession>()
    officialCourses.forEach { course ->
      if (course.id in hiddenIds) return@forEach
      val applied = byTarget[course.id].orEmpty().sortedBy { it.updatedAtEpochMs }
      var current = course
      applied.forEach { ov ->
        when (ov.overrideType) {
          JwxsCourseOverrideType.RESCHEDULE -> {
            current = current.copy(
              dayOfWeek = ov.dayOfWeek.coerceIn(1, 7),
              startPeriod = ov.startPeriod.coerceIn(1, 10),
              periodSpan = ov.periodSpan.coerceIn(1, 10 - ov.startPeriod.coerceIn(1, 10) + 1),
              weekMask = ov.weekMask.ifBlank { current.weekMask },
              buildingName = if (ov.location.isNotBlank()) ov.location else current.buildingName,
              classroomName = if (ov.location.isNotBlank()) "" else current.classroomName,
              weekDescription = if (ov.noteText.isNotBlank()) "已调课 · ${ov.noteText}" else "已调课 · ${current.weekDescription}",
            )
          }
          JwxsCourseOverrideType.NOTE -> {
            if (ov.noteText.isNotBlank()) {
              val suffix = "备注: ${ov.noteText.trim()}"
              val mergedDesc = if (current.weekDescription.contains(suffix)) {
                current.weekDescription
              } else {
                listOf(current.weekDescription, suffix).filter { it.isNotBlank() }.joinToString(" · ")
              }
              current = current.copy(weekDescription = mergedDesc)
            }
          }
          JwxsCourseOverrideType.HIDE, JwxsCourseOverrideType.CUSTOM_COURSE -> Unit
        }
      }
      result += current
    }

    overrides
      .filter { it.overrideType == JwxsCourseOverrideType.CUSTOM_COURSE && it.courseName.isNotBlank() }
      .forEach { custom ->
        val safeStart = custom.startPeriod.coerceIn(1, 10)
        val safeSpan = custom.periodSpan.coerceIn(1, 10 - safeStart + 1)
        result += CourseSession(
          id = "custom_${custom.id}",
          courseCode = "LOCAL",
          sequenceNumber = "00",
          courseName = custom.courseName.trim(),
          teacherName = custom.teacherName.trim().ifBlank { "自定义" },
          campusName = "",
          buildingName = custom.location.trim(),
          classroomName = "",
          dayOfWeek = custom.dayOfWeek.coerceIn(1, 7),
          startPeriod = safeStart,
          periodSpan = safeSpan,
          weekMask = custom.weekMask.ifBlank { "1".repeat(20) },
          weekDescription = custom.noteText.trim().ifBlank { "本地自定义课程" },
          credit = 0.0,
          propertyName = "自定义",
        )
      }

    return result.sortedWith(compareBy<CourseSession> { it.dayOfWeek }.thenBy { it.startPeriod }.thenBy { it.id })
  }

  /**
   * Maps current wall-clock time against Tiangong's 10-period bell table for "此刻有空" free classroom lookup.
   */
  fun resolveCurrentFreeSlotWindow(
    now: LocalTime,
    bellSlots: List<BellSlot> = TianGongDefaultBells.slots,
  ): FreeSlotWindow {
    val ordered = bellSlots.ifEmpty { TianGongDefaultBells.slots }.sortedBy { it.period }
    val parsed = ordered.mapNotNull { slot ->
      val start = parseHhmm(slot.startTime) ?: return@mapNotNull null
      val end = parseHhmm(slot.endTime) ?: return@mapNotNull null
      Triple(slot.period, start, end)
    }
    if (parsed.isEmpty()) {
      return FreeSlotWindow(currentPeriod = 1, nextPeriod = 2, label = "第 1–2 节")
    }
    val matched = parsed.firstOrNull { (_, _, end) -> !now.isAfter(end) }
    if (matched == null) {
      val last = parsed.last().first
      return FreeSlotWindow(
        currentPeriod = last,
        nextPeriod = last,
        label = "今日课程已结束（第 $last 节后）",
        isAfterLastClass = true,
      )
    }
    val cur = matched.first
    val next = parsed.firstOrNull { it.first > cur }?.first ?: cur
    val label = if (next > cur) "此刻及下节（第 $cur–$next 节）" else "此刻（第 $cur 节）"
    return FreeSlotWindow(currentPeriod = cur, nextPeriod = next, label = label)
  }

  private fun normalizeSingleGrade(item: JwxsGradeItem): JwxsGradeItem {
    val canonicalTerm = canonicalizeTermCode(item.termCode, item.termName)
    val normalizedTermName = formatDisplayTermLabel(canonicalTerm, item.termName)
    val published = item.hasPublishedScore
    val normalizedScoreText = if (!published) {
      ""
    } else {
      val trimmed = item.scoreText.trim()
      val parsedNum = trimmed.toDoubleOrNull()
      when {
        parsedNum != null -> formatScoreText(parsedNum)
        trimmed.isNotBlank() -> trimmed
        item.scoreNumeric != null -> formatScoreText(item.scoreNumeric)
        else -> ""
      }
    }
    val normalizedScoreNumeric = if (published) {
      item.scoreNumeric ?: parseTextScoreToNumeric(normalizedScoreText)
    } else {
      null
    }
    val normalizedGpa = if (published) {
      item.gpa?.takeIf { it.isFinite() && it >= 0.0 }
        ?: normalizedScoreNumeric?.let(::scoreToStandardGpa)
    } else {
      null
    }
    return item.copy(
      termCode = canonicalTerm,
      termName = normalizedTermName,
      courseCode = item.courseCode.trim(),
      courseName = item.courseName.trim(),
      scoreText = normalizedScoreText,
      scoreNumeric = normalizedScoreNumeric,
      gpa = normalizedGpa,
      courseProperty = item.courseProperty.trim(),
      examType = item.examType.trim(),
      regularScoreText = item.regularScoreText.trim(),
      finalScoreText = item.finalScoreText.trim(),
      examTime = item.examTime.trim(),
    )
  }

  private fun areSameGradeRecord(a: JwxsGradeItem, b: JwxsGradeItem): Boolean {
    if (a.isRetake != b.isRetake) return false
    if (!areCoursesSame(a, b)) return false
    if (!areTermsCompatible(a, b)) return false
    if (a.examTime.isNotBlank() && b.examTime.isNotBlank() && a.examTime != b.examTime) {
      val scoreA = effectiveScore(a)
      val scoreB = effectiveScore(b)
      if (scoreA != null && scoreB != null && kotlin.math.abs(scoreA - scoreB) > 0.01) {
        return false
      }
    }
    return true
  }

  private fun areCoursesSame(a: JwxsGradeItem, b: JwxsGradeItem): Boolean {
    val codeA = a.courseCode.trim().uppercase()
    val codeB = b.courseCode.trim().uppercase()
    val nameA = normalizeGradeCourseName(a.courseName)
    val nameB = normalizeGradeCourseName(b.courseName)
    if (codeA.isNotBlank() && codeB.isNotBlank()) {
      if (codeA == codeB) return true
      if (nameA.isNotBlank() && nameA == nameB) {
        val (shorter, longer) = if (codeA.length <= codeB.length) codeA to codeB else codeB to codeA
        if (longer.startsWith(shorter)) {
          val suffix = longer.removePrefix(shorter)
          if (SUB_COURSE_SUFFIX_REGEX.matches(suffix)) return true
        }
      }
      return false
    }
    return nameA.isNotBlank() && nameA == nameB
  }

  private fun areTermsCompatible(a: JwxsGradeItem, b: JwxsGradeItem): Boolean {
    val (yearA, semA) = extractYearAndSem(a.termCode, a.termName)
    val (yearB, semB) = extractYearAndSem(b.termCode, b.termName)
    if (yearA != null && yearB != null) {
      if (yearA != yearB) return false
      if (semA != null && semB != null) return semA == semB
      return true
    }
    if (yearA != null || yearB != null) {
      // Allow self-healing old cached records where one endpoint saved `"1"/"秋"` without academic year
      if (semA != null && semB != null && semA != semB) return false
      val scoreA = effectiveScore(a)
      val scoreB = effectiveScore(b)
      if (scoreA != null && scoreB != null && kotlin.math.abs(scoreA - scoreB) > 0.01) {
        return false
      }
      return true
    }
    if (semA != null && semB != null) return semA == semB
    return a.termCode == b.termCode && a.termName == b.termName
  }

  private fun mergeGradePair(a: JwxsGradeItem, b: JwxsGradeItem): JwxsGradeItem {
    val primary = pickRicherGrade(a, b)
    val secondary = if (primary === a) b else a

    val resolvedTermCode = pickMoreSpecificTermCode(primary.termCode, secondary.termCode)
    val resolvedTermName = formatDisplayTermLabel(
      resolvedTermCode,
      when {
        primary.termName.contains(Regex("""\d{4}""")) -> primary.termName
        secondary.termName.contains(Regex("""\d{4}""")) -> secondary.termName
        else -> primary.termName.ifBlank { secondary.termName }
      },
    )
    val resolvedCourseCode = when {
      primary.courseCode.isBlank() -> secondary.courseCode
      secondary.courseCode.isBlank() -> primary.courseCode
      secondary.courseCode.startsWith(primary.courseCode, ignoreCase = true) &&
        secondary.courseCode.length > primary.courseCode.length -> secondary.courseCode
      else -> primary.courseCode
    }
    val published = primary.hasPublishedScore || secondary.hasPublishedScore
    val scoreSource = if (primary.hasPublishedScore) primary else secondary
    return primary.copy(
      termCode = resolvedTermCode,
      termName = resolvedTermName,
      courseCode = resolvedCourseCode,
      courseName = primary.courseName.ifBlank { secondary.courseName },
      credit = if (primary.credit > 0.0) primary.credit else secondary.credit,
      scoreText = if (published) scoreSource.scoreText else "",
      scoreNumeric = if (published) scoreSource.scoreNumeric else null,
      gpa = if (published) (scoreSource.gpa ?: secondary.gpa) else null,
      courseProperty = primary.courseProperty.ifBlank { secondary.courseProperty },
      examType = primary.examType.ifBlank { secondary.examType },
      isRetake = primary.isRetake || secondary.isRetake,
      regularScoreText = primary.regularScoreText.ifBlank { secondary.regularScoreText },
      finalScoreText = primary.finalScoreText.ifBlank { secondary.finalScoreText },
      examTime = primary.examTime.ifBlank { secondary.examTime },
    )
  }

  private fun pickRicherGrade(a: JwxsGradeItem, b: JwxsGradeItem): JwxsGradeItem {
    if (a.hasPublishedScore != b.hasPublishedScore) {
      return if (a.hasPublishedScore) a else b
    }
    fun richness(g: JwxsGradeItem): Int {
      var score = 0
      if (FULL_TERM_CODE_REGEX.containsMatchIn(g.termCode)) score += 4
      if (g.courseProperty.isNotBlank()) score += 3
      if (g.gpa != null) score += 2
      if (g.examTime.isNotBlank()) score += 2
      if (g.examType.isNotBlank()) score += 1
      if (g.regularScoreText.isNotBlank() || g.finalScoreText.isNotBlank()) score += 2
      if (g.courseCode.isNotBlank()) score += 1
      return score
    }
    return if (richness(b) > richness(a)) b else a
  }

  private fun pickMoreSpecificTermCode(a: String, b: String): String = when {
    FULL_TERM_CODE_REGEX.containsMatchIn(a) -> a
    FULL_TERM_CODE_REGEX.containsMatchIn(b) -> b
    a.length >= b.length -> a.ifBlank { b }
    else -> b
  }

  private fun extractYearAndSem(termCode: String, termName: String): Pair<String?, String?> {
    FULL_TERM_CODE_REGEX.find(termCode)?.let { m ->
      return "${m.groupValues[1]}-${m.groupValues[2]}" to m.groupValues[3]
    }
    val year = YEAR_ONLY_REGEX.find(termCode)?.value ?: YEAR_ONLY_REGEX.find(termName)?.value
    val sem = inferSemesterDigit(termCode, termName)
    return year to sem
  }

  private fun inferSemesterDigit(termCode: String, termName: String): String? = when {
    termCode == "1" || termCode.endsWith("-1") -> "1"
    termCode == "2" || termCode.endsWith("-2") -> "2"
    termName.contains("秋") || termName.contains("第一") -> "1"
    termName.contains("春") || termName.contains("第二") -> "2"
    else -> null
  }

  private fun normalizeGradeCourseName(raw: String): String = raw.trim()
    .replace('（', '(')
    .replace('）', ')')
    .replace(Regex("""\s+"""), "")
    .lowercase()

  private fun formatScoreText(score: Double): String {
    val rounded = score.roundToInt().toDouble()
    return if (kotlin.math.abs(score - rounded) < 0.001) {
      rounded.toInt().toString()
    } else {
      "%.1f".format(score)
    }
  }

  private data class WeightedAgg(val gpa: Double, val avgScore: Double, val credits: Double, val count: Int)

  private fun aggregateWeighted(items: List<JwxsGradeItem>): WeightedAgg {
    var gpaCredits = 0.0
    var gpaSum = 0.0
    var scoreCredits = 0.0
    var scoreSum = 0.0
    var count = 0
    items.forEach { g ->
      if (!g.hasPublishedScore) return@forEach
      val cr = g.credit.takeIf { it.isFinite() && it > 0.0 } ?: return@forEach
      val gpa = effectiveGpa(g)
      val score = effectiveScore(g)
      if (gpa != null) {
        gpaCredits += cr
        gpaSum += cr * gpa
        count++
      }
      if (score != null) {
        scoreCredits += cr
        scoreSum += cr * score
      }
    }
    return WeightedAgg(
      gpa = if (gpaCredits > 0.0) (gpaSum / gpaCredits * 1000.0).roundToInt() / 1000.0 else 0.0,
      avgScore = if (scoreCredits > 0.0) (scoreSum / scoreCredits * 100.0).roundToInt() / 100.0 else 0.0,
      credits = gpaCredits,
      count = count,
    )
  }

  internal fun shortTermLabel(raw: String): String {
    val clean = raw.trim()
    val m = Regex("""(\d{4})-(\d{4})-([12])""").find(clean)
    if (m != null) {
      val y1 = m.groupValues[1].takeLast(2)
      val y2 = m.groupValues[2].takeLast(2)
      val sem = if (m.groupValues[3] == "1") "秋" else "春"
      return "$y1-$y2$sem"
    }
    return clean.take(10)
  }

  private fun parseHhmm(raw: String): LocalTime? {
    val parts = raw.trim().split(':')
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return runCatching { LocalTime.of(h, m) }.getOrNull()
  }
}
