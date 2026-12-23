package com.togouni.app.system

import com.togouni.core.model.CourseSession
import com.togouni.core.model.TianGongDefaultBells
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ClassReminderSchedulerTest {

  private fun sessionOn(
    id: String,
    name: String,
    dayOfWeek: Int,
    startPeriod: Int,
    activeWeeks: Set<Int>,
  ): CourseSession {
    val mask = buildString {
      for (w in 1..24) append(if (w in activeWeeks) '1' else '0')
    }
    return CourseSession(
      id = id,
      courseCode = id,
      sequenceNumber = "01",
      courseName = name,
      teacherName = "张老师",
      campusName = "西青",
      buildingName = "二教",
      classroomName = "201",
      dayOfWeek = dayOfWeek,
      startPeriod = startPeriod,
      periodSpan = 2,
      weekMask = mask,
      weekDescription = "测试",
      credit = 2.0,
      propertyName = "必修",
    )
  }

  @Test
  fun sundayNightCrossesIntoNextTeachingWeekCorrectly() {
    // 2026-12-13 is a Sunday (dayOfWeek = 7). Course is active ONLY in Week 16 Monday.
    val sundayNight = LocalDateTime.of(2026, 12, 13, 21, 0)
    val week15Only = sessionOn("c15", "仅第十五周课", dayOfWeek = 1, startPeriod = 1, activeWeeks = setOf(15))
    val week16Only = sessionOn("c16", "第十六周周一课", dayOfWeek = 1, startPeriod = 1, activeWeeks = setOf(16))

    val next = ClassReminderScheduler.findNextUpcomingSession(
      courses = listOf(week15Only, week16Only),
      bellSlots = TianGongDefaultBells.slots,
      currentWeek = 15,
      now = sundayNight,
      totalWeeks = 19,
    )

    assertNotNull(next)
    assertEquals("第十六周周一课", next!!.session.courseName)
    assertEquals(LocalDateTime.of(2026, 12, 14, 8, 20), next.startDateTime)
  }

  @Test
  fun sundayNightOfFinalWeekDoesNotWrapBeyondTotalWeeks() {
    val sundayNight = LocalDateTime.of(2026, 12, 13, 21, 0)
    val week20Only = sessionOn("c20", "超学期课", dayOfWeek = 1, startPeriod = 1, activeWeeks = setOf(20))

    val next = ClassReminderScheduler.findNextUpcomingSession(
      courses = listOf(week20Only),
      bellSlots = TianGongDefaultBells.slots,
      currentWeek = 19,
      now = sundayNight,
      totalWeeks = 19,
    )

    assertNull(next)
  }

  @Test
  fun allPermissionRequestsHaveNonEmptyRationaleCopy() {
    TguPermissionRequest.entries.forEach { req ->
      assertTrue(req.title.isNotBlank())
      assertTrue(req.rationale.length >= 20)
    }
  }

  @Test
  fun notificationCenterParsesElectricityAndFindsNextUpcomingExam() {
    assertEquals(18.5, TguNotificationCenter.parseElectricityNumericValue("18.50 度")!!, 0.001)
    assertEquals(
      12.3,
      TguNotificationCenter.parseElectricityNumericValue("", mapOf("剩余电量" to "12.3 kWh"))!!,
      0.001,
    )
    assertNull(TguNotificationCenter.parseElectricityNumericValue("无数据"))

    val now = 1_700_000_000_000L
    val exams = listOf(
      com.togouni.core.model.JwxsExamItem("past", "已考科目", startEpochMs = now - 3_600_000L),
      com.togouni.core.model.JwxsExamItem("later", "大学物理", startEpochMs = now + 72 * 3_600_000L),
      com.togouni.core.model.JwxsExamItem("next", "操作系统", startEpochMs = now + 12 * 3_600_000L),
    )
    val nextExam = TguNotificationCenter.findNextUpcomingJwxsExam(exams, now)
    assertNotNull(nextExam)
    assertEquals("操作系统", nextExam!!.courseName)

    // Excluding already-alerted exam advances to the next upcoming exam instead of re-firing.
    val excludedExamKey = TguNotificationCenter.examOccurrenceKey(nextExam)
    val secondExam = TguNotificationCenter.findNextUpcomingJwxsExam(exams, now, setOf(excludedExamKey))
    assertNotNull(secondExam)
    assertEquals("大学物理", secondExam!!.courseName)
  }

  @Test
  fun classReminderExcludedKeysAdvanceToNextSessionAndOrderedDedupPreservesNewest() {
    val mondayMorning = LocalDateTime.of(2026, 12, 14, 8, 10)
    val first = sessionOn("c1", "高等数学", dayOfWeek = 1, startPeriod = 1, activeWeeks = setOf(16))
    val second = sessionOn("c2", "大学英语", dayOfWeek = 1, startPeriod = 3, activeWeeks = setOf(16))

    val upcoming1 = ClassReminderScheduler.findNextUpcomingSession(
      courses = listOf(first, second),
      bellSlots = TianGongDefaultBells.slots,
      currentWeek = 16,
      now = mondayMorning,
      totalWeeks = 19,
    )
    assertNotNull(upcoming1)
    assertEquals("高等数学", upcoming1!!.session.courseName)

    val firstKey = ClassReminderScheduler.occurrenceKey(upcoming1.session, upcoming1.startDateTime)
    val upcoming2 = ClassReminderScheduler.findNextUpcomingSession(
      courses = listOf(first, second),
      bellSlots = TianGongDefaultBells.slots,
      currentWeek = 16,
      now = mondayMorning,
      totalWeeks = 19,
      excludedKeys = setOf(firstKey),
    )
    assertNotNull(upcoming2)
    assertEquals("大学英语", upcoming2!!.session.courseName)

    val existing = (1..200).map { "old_$it" }
    val merged = TguNotificationCenter.mergeOrderedAlertKeys(existing, listOf("new_1", "new_2"), maxSize = 200)
    assertEquals(200, merged.size)
    assertEquals("old_3", merged.first())
    assertEquals("new_2", merged.last())
  }

  @Test
  fun laundryTimerPreEndAlertGate_handlesShortAndLongSessions() {
    val now = 1_700_000_000_000L
    assertFalse(LaundryTimerScheduler.shouldSchedulePreEndAlert(expectedEndEpochMs = now + 3 * 60_000L, nowMs = now))
    assertFalse(LaundryTimerScheduler.shouldSchedulePreEndAlert(expectedEndEpochMs = now + 3 * 60_000L + 15_000L, nowMs = now))
    assertTrue(LaundryTimerScheduler.shouldSchedulePreEndAlert(expectedEndEpochMs = now + 4 * 60_000L, nowMs = now))
    assertTrue(LaundryTimerScheduler.shouldSchedulePreEndAlert(expectedEndEpochMs = now + 35 * 60_000L, nowMs = now))
  }
}
