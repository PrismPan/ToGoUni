package com.togouni.app.system

import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.JwxsExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TguNotificationCenterTest {

  @Test
  fun mergeOrderedAlertKeys_preservesRecencyDeduplicatesSanitizesAndEvictsOldest() {
    val existing = listOf("k1", "k2", "k3")
    val merged = TguNotificationCenter.mergeOrderedAlertKeys(
      existing = existing,
      added = listOf("k2", "k4\nline", "  ", "k5"),
      maxSize = 3,
    )
    // k2 re-promoted ahead of k4/k5; k1 and k3 evicted when capping at 3.
    assertEquals(listOf("k2", "k4 line", "k5"), merged)
  }

  @Test
  fun parseElectricityNumericValue_handlesSummaryUnitsDetailsFallbackAndInvalidText() {
    assertEquals(42.5, TguNotificationCenter.parseElectricityNumericValue("42.50 度")!!, 0.001)
    assertEquals(-3.2, TguNotificationCenter.parseElectricityNumericValue("欠费 -3.20 元")!!, 0.001)
    assertEquals(
      18.75,
      TguNotificationCenter.parseElectricityNumericValue(
        summaryValue = "正常",
        details = mapOf("房间" to "东苑5-2515", "剩余电量" to "18.75 kWh"),
      )!!,
      0.001,
    )
    assertNull(TguNotificationCenter.parseElectricityNumericValue("暂无数据", mapOf("房间" to "2515")))
  }

  @Test
  fun findNextUpcomingJwxsExam_skipsPastAndExcludedOccurrencesAndPicksEarliest() {
    val now = 1_700_000_000_000L
    val past = JwxsExamItem(id = "e0", courseName = "高数", examName = "期中", timeText = "past", place = "A1", startEpochMs = now - 10_000L)
    val soon = JwxsExamItem(id = "e1", courseName = "OS", examName = "期末", timeText = "soon", place = "B1", startEpochMs = now + 60_000L)
    val later = JwxsExamItem(id = "e2", courseName = "网络", examName = "期末", timeText = "later", place = "C1", startEpochMs = now + 120_000L)

    assertEquals("e1", TguNotificationCenter.findNextUpcomingJwxsExam(listOf(later, past, soon), now)?.id)
    assertEquals(
      "e2",
      TguNotificationCenter.findNextUpcomingJwxsExam(
        exams = listOf(later, past, soon),
        nowEpochMs = now,
        excludedKeys = setOf(TguNotificationCenter.examOccurrenceKey(soon)),
      )?.id,
    )
  }

  @Test
  fun selectChaoxingAlertsForDispatch_routesChaoxingExamTodosAndNoticesUnderChaoxingAlerts() {
    val now = 1_700_000_000_000L
    val examTodo = ChaoxingTodoItem(
      id = "t_exam",
      courseId = "c1",
      courseName = "大学英语",
      title = "期末在线测验",
      statusLabel = "未交",
      deadlineEpochMs = now + 3_600_000L,
    )
    val regularTodo = ChaoxingTodoItem(
      id = "t_hw",
      courseId = "c1",
      courseName = "高数",
      title = "第12章作业",
      statusLabel = "未交",
      deadlineEpochMs = now + 3_600_000L,
    )
    val examNotice = ChaoxingNotice(
      id = "n_exam",
      title = "高数期中考试安排",
      courseName = "高数",
      preview = "考试时间：12月4日 10:00",
    )
    val signNotice = ChaoxingNotice(
      id = "n_sign",
      title = "课堂签到提醒",
      isSignInRelated = true,
    )

    val expiredExamTodo = ChaoxingTodoItem(
      id = "t_exam_old",
      courseId = "c1",
      courseName = "大学英语",
      title = "期中在线测验",
      statusLabel = "未交",
      deadlineEpochMs = now - 60_000L,
    )
    val endedExamNotice = ChaoxingNotice(
      id = "n_exam_old",
      title = "英语期中考试安排",
      courseName = "英语",
      publishedAt = "2023-10-25 09:00",
      preview = "考试时间：11月1日 10:00",
    )

    val batch = TguNotificationCenter.selectChaoxingAlertsForDispatch(
      chaoxingTodos = listOf(examTodo, expiredExamTodo, regularTodo),
      chaoxingNotices = listOf(examNotice, endedExamNotice, signNotice),
      libraryReservations = emptyList(),
      alertedIds = emptySet(),
      nowEpochMs = now,
    )
    assertEquals(listOf("t_exam"), batch.upcomingCxExams.map { it.id })
    assertEquals(listOf("n_exam"), batch.examNotices.map { it.id })
    assertEquals(listOf("n_sign"), batch.newSignIns.map { it.id })
    assertEquals(listOf("t_hw"), batch.urgentTodos.map { it.id })

    val deduped = TguNotificationCenter.selectChaoxingAlertsForDispatch(
      chaoxingTodos = listOf(examTodo, regularTodo),
      chaoxingNotices = listOf(examNotice, signNotice),
      libraryReservations = emptyList(),
      alertedIds = setOf("cx_exam_t_exam", "cx_exam_notice_n_exam"),
      nowEpochMs = now,
    )
    assertEquals(emptyList<String>(), deduped.upcomingCxExams.map { it.id })
    assertEquals(emptyList<String>(), deduped.examNotices.map { it.id })
    assertEquals(listOf("n_sign"), deduped.newSignIns.map { it.id })
  }
}
