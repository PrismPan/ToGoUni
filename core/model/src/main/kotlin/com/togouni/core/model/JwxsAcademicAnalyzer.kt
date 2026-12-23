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
    item.gpa?.takeIf { it.isFinite() && it >= 0.0 }?.let { return it }
    val score = item.scoreNumeric ?: parseTextScoreToNumeric(item.scoreText) ?: return null
    return scoreToStandardGpa(score)
  }

  fun effectiveScore(item: JwxsGradeItem): Double? =
    item.scoreNumeric?.takeIf { it.isFinite() && it >= 0.0 } ?: parseTextScoreToNumeric(item.scoreText)

  fun computeTermGpaTrends(grades: List<JwxsGradeItem>): List<TermGpaPoint> {
    if (grades.isEmpty()) return emptyList()
    return grades
      .groupBy { it.termCode.ifBlank { it.termName.ifBlank { "未知学期" } } }
      .entries
      .sortedBy { it.key }
      .mapNotNull { (termCode, items) ->
        var gpaCreditSum = 0.0
        var gpaWeightedSum = 0.0
        var scoreCreditSum = 0.0
        var scoreWeightedSum = 0.0
        var totalCredits = 0.0

        items.forEach { g ->
          val cr = g.credit.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
          totalCredits += cr
          val gpaVal = effectiveGpa(g)
          if (cr > 0.0 && gpaVal != null) {
            gpaCreditSum += cr
            gpaWeightedSum += cr * gpaVal
          }
          val scoreVal = effectiveScore(g)
          if (cr > 0.0 && scoreVal != null) {
            scoreCreditSum += cr
            scoreWeightedSum += cr * scoreVal
          }
        }
        if (gpaCreditSum <= 0.0 && scoreCreditSum <= 0.0) return@mapNotNull null
        val firstLabel = items.firstOrNull()?.termName?.ifBlank { shortTermLabel(termCode) } ?: shortTermLabel(termCode)
        TermGpaPoint(
          termCode = termCode,
          termLabel = shortTermLabel(firstLabel),
          weightedGpa = if (gpaCreditSum > 0.0) gpaWeightedSum / gpaCreditSum else 0.0,
          weightedAvgScore = if (scoreCreditSum > 0.0) scoreWeightedSum / scoreCreditSum else 0.0,
          totalCredits = totalCredits,
          courseCount = items.size,
        )
      }
  }

  fun computeScoreDistribution(grades: List<JwxsGradeItem>): List<ScoreBucketCount> {
    var below60 = 0
    var s60 = 0
    var s70 = 0
    var s80 = 0
    var s90 = 0
    grades.forEach { g ->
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
    val baseline = aggregateWeighted(grades)
    val active = grades
      .filterNot { it.id in excludedIds }
      .map { item ->
        val ov = scoreOverrides[item.id]
        if (ov != null) {
          item.copy(scoreNumeric = ov, scoreText = "%.1f".format(ov), gpa = scoreToStandardGpa(ov))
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

  private data class WeightedAgg(val gpa: Double, val avgScore: Double, val credits: Double, val count: Int)

  private fun aggregateWeighted(items: List<JwxsGradeItem>): WeightedAgg {
    var gpaCredits = 0.0
    var gpaSum = 0.0
    var scoreCredits = 0.0
    var scoreSum = 0.0
    var count = 0
    items.forEach { g ->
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
