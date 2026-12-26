package com.togouni.app.hub

import com.togouni.app.system.ClassReminderScheduler
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.CourseSession
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.TianGongDefaultBells
import com.togouni.core.model.TodayWidgetType
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingServiceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TodayTabModelTest {

  private val allWidgets = TodayWidgetType.entries.toSet()
  private val bells = TianGongDefaultBells.slots
  private val bellByPeriod = bells.associateBy { it.period }

  private fun sampleCourse(
    id: String,
    name: String,
    dayOfWeek: Int,
    startPeriod: Int,
    span: Int = 2,
    room: String = "302",
  ): CourseSession = CourseSession(
    id = id,
    courseCode = "CS$id",
    sequenceNumber = "01",
    courseName = name,
    teacherName = "张老师",
    campusName = "西校区",
    buildingName = "博学楼",
    classroomName = room,
    dayOfWeek = dayOfWeek,
    startPeriod = startPeriod,
    periodSpan = span,
    weekMask = "1".repeat(24),
    weekDescription = "1-19周",
    credit = 3.0,
    propertyName = "必修",
  )

  @Test
  fun heroPrioritizesOngoingClassOverRunningLaundryAndNextClass() {
    val wedMorning = LocalDateTime.of(2026, 5, 13, 8, 30) // Wednesday during period 1-2 (08:00-09:40)
    val nowMs = wedMorning.atZone(TODAY_CHINA_ZONE).toInstant().toEpochMilli()
    val math = sampleCourse("1", "高等数学", dayOfWeek = 3, startPeriod = 1)
    val english = sampleCourse("2", "大学英语", dayOfWeek = 3, startPeriod = 3)
    val laundry = UjingActiveSession(
      orderId = "ord-1",
      deviceLabel = "1号滚筒",
      serviceCategory = UjingServiceCategory.WASHER,
      modeName = "标准洗",
      startedAtEpochMs = nowMs - 10 * 60_000L,
      expectedEndEpochMs = nowMs + 25 * 60_000L,
    )
    val state = TguHubUiState(
      currentWeek = 12,
      courses = listOf(math, english),
      bellSlots = bells,
      activeUjingSession = laundry,
    )
    val ongoing = resolveOngoingClassInfo(listOf(math, english), bellByPeriod, wedMorning)
    assertNotNull(ongoing)

    val hero = resolveTodayHeroModel(
      state = state,
      liveNow = wedMorning,
      upcoming = ClassReminderScheduler.findNextUpcomingSession(state.courses, bells, 12, wedMorning, 19),
      ongoingClass = ongoing,
      remainingTodayCount = 2,
      enabledWidgets = allWidgets,
    )

    assertEquals(TodayHeroTarget.PEEK_NEXT_CLASS, hero.target)
    assertEquals(TguMochiTone.PRIMARY, hero.eyebrowTone)
    assertTrue(hero.headline.contains("上课中"))
    assertNotNull(hero.progress)

    // Actionable list should still surface the running laundry and the later English class without duplicating Math
    val actions = resolveTodayActionableItems(
      state = state,
      liveNow = wedMorning,
      upcoming = ClassReminderScheduler.findNextUpcomingSession(state.courses, bells, 12, wedMorning, 19),
      ongoingClass = ongoing,
      remainingTodaySessions = listOf(math, english),
      enabledWidgets = allWidgets,
      heroTarget = hero.target,
    )
    assertTrue(actions.any { it.key == "action_ujing_running" })
    val remainRow = actions.firstOrNull { it.key == "action_remaining_classes" } as? TodayActionableItem.StatusRow
    assertNotNull(remainRow)
    assertEquals("大学英语", remainRow!!.subtitle)
    assertEquals("剩 1 节", remainRow.valueText)
  }

  @Test
  fun heroSpotlightsRunningLaundryWhenNotInClassAndAvoidsActionableDuplication() {
    val wedNoon = LocalDateTime.of(2026, 5, 13, 12, 30)
    val nowMs = wedNoon.atZone(TODAY_CHINA_ZONE).toInstant().toEpochMilli()
    val laundry = UjingActiveSession(
      orderId = "ord-2",
      deviceLabel = "东苑示范洗衣机 2号",
      serviceCategory = UjingServiceCategory.WASHER,
      modeName = "快洗",
      startedAtEpochMs = nowMs - 15 * 60_000L,
      expectedEndEpochMs = nowMs + 15 * 60_000L,
    )
    val afternoonClass = sampleCourse("3", "线性代数", dayOfWeek = 3, startPeriod = 5)
    val state = TguHubUiState(
      currentWeek = 12,
      courses = listOf(afternoonClass),
      bellSlots = bells,
      activeUjingSession = laundry,
    )
    val upcoming = ClassReminderScheduler.findNextUpcomingSession(state.courses, bells, 12, wedNoon, 19)

    val hero = resolveTodayHeroModel(
      state = state,
      liveNow = wedNoon,
      upcoming = upcoming,
      ongoingClass = null,
      remainingTodayCount = 1,
      enabledWidgets = allWidgets,
    )

    assertEquals(TodayHeroTarget.PEEK_LAUNDRY, hero.target)
    assertTrue(hero.headline.contains("洗衣剩 15 分"))
    assertEquals(0.5f, hero.progress!!, 0.02f)

    val actions = resolveTodayActionableItems(
      state = state,
      liveNow = wedNoon,
      upcoming = upcoming,
      ongoingClass = null,
      remainingTodaySessions = listOf(afternoonClass),
      enabledWidgets = allWidgets,
      heroTarget = hero.target,
    )
    assertFalse(actions.any { it.key == "action_ujing_running" })
    assertTrue(actions.any { it.key == "action_remaining_classes" })
  }

  @Test
  fun heroSurfacesUrgent24hDeadlineWhenTodayClassesEndedAndRespectsWidgetToggles() {
    val wedEvening = LocalDateTime.of(2026, 5, 13, 20, 0)
    val nowMs = wedEvening.atZone(TODAY_CHINA_ZONE).toInstant().toEpochMilli()
    val urgentTodo = ChaoxingTodoItem(
      id = "todo-1",
      courseId = "c1",
      courseName = "大学物理",
      title = "第五章力学实验报告",
      statusLabel = "未交",
      deadlineEpochMs = nowMs + 3 * 60 * 60_000L,
    )
    val parcel = ParcelPickupItem(
      id = "p1",
      pickupCode = "101-2-3045",
      stationName = "东苑示范驿站",
      status = ParcelPickupStatus.PENDING,
    )
    val exam = JwxsExamItem(
      id = "ex1",
      courseName = "高等数学期末",
      timeText = "明日 09:00-11:00",
      place = "博学楼 201",
      startEpochMs = nowMs + 13 * 60 * 60_000L,
    )
    val state = TguHubUiState(
      currentWeek = 12,
      courses = listOf(sampleCourse("4", "数据结构", dayOfWeek = 4, startPeriod = 1)),
      bellSlots = bells,
      chaoxingTodos = listOf(urgentTodo),
      parcelPickupItems = listOf(parcel),
      savedJwxsExams = listOf(exam),
    )
    val upcoming = ClassReminderScheduler.findNextUpcomingSession(state.courses, bells, 12, wedEvening, 19)

    val hero = resolveTodayHeroModel(
      state = state,
      liveNow = wedEvening,
      upcoming = upcoming,
      ongoingClass = null,
      remainingTodayCount = 0,
      enabledWidgets = allWidgets,
    )
    assertEquals(TodayHeroTarget.PEEK_CHAOXING, hero.target)
    assertEquals(TguMochiTone.WARNING, hero.eyebrowTone)
    assertEquals("第五章力学实验报告", hero.subtitle)

    val actions = resolveTodayActionableItems(
      state = state,
      liveNow = wedEvening,
      upcoming = upcoming,
      ongoingClass = null,
      remainingTodaySessions = emptyList(),
      enabledWidgets = allWidgets,
      heroTarget = hero.target,
    )
    val parcelAction = actions.firstOrNull { it.key == "action_parcel_pending" } as? TodayActionableItem.ParcelCopyRow
    assertNotNull(parcelAction)
    assertEquals("101-2-3045", parcelAction!!.pickupCode)
    assertTrue(actions.any { it.key == "action_exam_urgent" })
    assertFalse(actions.any { it.key == "action_chaoxing_urgent" })

    // Disabling PARCEL_PICKUP must hide parcels from Actionable Now too
    val withoutParcel = resolveTodayActionableItems(
      state = state,
      liveNow = wedEvening,
      upcoming = upcoming,
      ongoingClass = null,
      remainingTodaySessions = emptyList(),
      enabledWidgets = allWidgets - TodayWidgetType.PARCEL_PICKUP,
      heroTarget = hero.target,
    )
    assertFalse(withoutParcel.any { it.key == "action_parcel_pending" })
  }
}
