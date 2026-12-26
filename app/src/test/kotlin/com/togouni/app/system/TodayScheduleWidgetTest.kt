package com.togouni.app.system

import com.togouni.core.model.CourseSession
import com.togouni.core.model.TianGongDefaultBells
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TodayScheduleWidgetTest {

  private val bells = TianGongDefaultBells.slots.associateBy { it.period }

  private fun course(
    id: String,
    name: String,
    startPeriod: Int,
    dayOfWeek: Int = 3,
  ): CourseSession = CourseSession(
    id = id,
    courseCode = "T$id",
    sequenceNumber = "01",
    courseName = name,
    teacherName = "李老师",
    campusName = "西校区",
    buildingName = "博学楼",
    classroomName = "10$id",
    dayOfWeek = dayOfWeek,
    startPeriod = startPeriod,
    periodSpan = 2,
    weekMask = "1".repeat(24),
    weekDescription = "1-19周",
    credit = 3.0,
    propertyName = "必修",
  )

  @Test
  fun skipsEndedMorningClassesAndHighlightsNextAfternoonClass() {
    val morning = course("1", "高等数学", startPeriod = 1)     // 08:00-09:40
    val afternoon1 = course("2", "线性代数", startPeriod = 5)  // 14:00-15:40
    val afternoon2 = course("3", "大学英语", startPeriod = 7)  // 16:00-17:40
    val now = LocalDateTime.of(2026, 5, 13, 13, 15)            // Wednesday 13:15

    val snapshot = resolveTodayWidgetSnapshot(
      allCourses = listOf(morning, afternoon1, afternoon2),
      bells = bells,
      week = 12,
      now = now,
    )

    assertEquals(3, snapshot.totalTodayCount)
    assertEquals(2, snapshot.entries.size)
    assertEquals("线性代数", snapshot.entries[0].courseName)
    assertEquals(TodayWidgetCourseStatus.NEXT, snapshot.entries[0].status)
    assertEquals("博学楼 102", snapshot.entries[0].location)
    assertEquals("大学英语", snapshot.entries[1].courseName)
    assertEquals(TodayWidgetCourseStatus.UPCOMING, snapshot.entries[1].status)
  }

  @Test
  fun marksOngoingClassAndKeepsFingerprintStableWithinSameWindow() {
    val afternoon1 = course("2", "线性代数", startPeriod = 5)  // 14:00-15:40
    val afternoon2 = course("3", "大学英语", startPeriod = 7)  // 16:00-17:40

    val snapAt1410 = resolveTodayWidgetSnapshot(
      allCourses = listOf(afternoon1, afternoon2),
      bells = bells,
      week = 12,
      now = LocalDateTime.of(2026, 5, 13, 14, 10),
    )
    val snapAt1450 = resolveTodayWidgetSnapshot(
      allCourses = listOf(afternoon1, afternoon2),
      bells = bells,
      week = 12,
      now = LocalDateTime.of(2026, 5, 13, 14, 50),
    )
    val snapAt1550 = resolveTodayWidgetSnapshot(
      allCourses = listOf(afternoon1, afternoon2),
      bells = bells,
      week = 12,
      now = LocalDateTime.of(2026, 5, 13, 15, 50),
    )

    assertEquals(TodayWidgetCourseStatus.ONGOING, snapAt1410.entries.first().status)
    assertEquals(
      computeTodayWidgetFingerprint("2026-05-13", snapAt1410),
      computeTodayWidgetFingerprint("2026-05-13", snapAt1450),
    )
    assertNotEquals(
      computeTodayWidgetFingerprint("2026-05-13", snapAt1450),
      computeTodayWidgetFingerprint("2026-05-13", snapAt1550),
    )
    assertEquals(1, snapAt1550.entries.size)
    assertEquals(TodayWidgetCourseStatus.NEXT, snapAt1550.entries.first().status)
  }

  @Test
  fun distinguishesAllClassesFinishedFromNoClassesToday() {
    val morning = course("1", "高等数学", startPeriod = 1)
    val evening = LocalDateTime.of(2026, 5, 13, 21, 0)

    val doneSnap = resolveTodayWidgetSnapshot(listOf(morning), bells, week = 12, now = evening)
    assertEquals(1, doneSnap.totalTodayCount)
    assertTrue(doneSnap.entries.isEmpty())

    val emptySnap = resolveTodayWidgetSnapshot(emptyList(), bells, week = 12, now = evening)
    assertEquals(0, emptySnap.totalTodayCount)
    assertTrue(emptySnap.entries.isEmpty())
  }
}
