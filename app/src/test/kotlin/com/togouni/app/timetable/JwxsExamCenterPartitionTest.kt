package com.togouni.app.timetable

import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.JwxsExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class JwxsExamCenterPartitionTest {

  private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

  @Test
  fun buildJwxsExamPartitions_separatesUpcomingAndEndedAndSortsCorrectly() {
    val today = LocalDate.of(2026, 12, 22)
    val nowMs = LocalDateTime.of(2026, 12, 22, 14, 0).atZone(zone).toInstant().toEpochMilli()

    val ended = JwxsExamItem(
      id = "e_old",
      courseName = "体育理论",
      examName = "期中考试",
      timeText = "15周 2026-12-08 星期二 10:00-11:30",
      place = "东区 二教 A101",
      startEpochMs = LocalDateTime.of(2026, 12, 8, 10, 0).atZone(zone).toInstant().toEpochMilli(),
    )
    val math = JwxsExamItem(
      id = "e_math",
      courseName = "高等数学C(理三1)",
      examName = "期末集中考试",
      timeText = "20周 2027-01-11 星期一 10:30-12:10",
      place = "东区 第二公共教学楼 A717",
      seat = "18",
      startEpochMs = LocalDateTime.of(2027, 1, 11, 10, 30).atZone(zone).toInstant().toEpochMilli(),
      courseCode = "10811156-02",
      examNotice = "请携带计算器",
      admissionTicket = "2026999901",
    )
    val english = JwxsExamItem(
      id = "e_eng",
      courseName = "大学英语一级 (A)",
      examName = "期末集中考试",
      timeText = "20周 2027-01-12 星期二 10:30-12:10",
      place = "东区 第二公共教学楼 A307",
      startEpochMs = LocalDateTime.of(2027, 1, 12, 10, 30).atZone(zone).toInstant().toEpochMilli(),
    )

    val partitions = buildJwxsExamPartitions(listOf(english, ended, math), today = today, nowEpochMs = nowMs)
    assertEquals(listOf("高等数学C(理三1)", "大学英语一级 (A)"), partitions.upcoming.map { it.title })
    assertEquals(listOf("体育理论"), partitions.ended.map { it.title })
    assertTrue(partitions.upcoming.all { !it.isChaoxing && !it.isEnded })
    assertEquals("期末集中考试", partitions.upcoming.first().batchLabel)
    assertEquals("1月11日 周一 10:30–12:10 · 第20周", partitions.upcoming.first().timeText)
    assertEquals("10811156-02", partitions.upcoming.first().courseCode)
    assertEquals("18", partitions.upcoming.first().seatText)
    assertEquals("请携带计算器", partitions.upcoming.first().examNotice)
    assertEquals("剩 20 天", partitions.upcoming.first().countdownText)
    assertEquals("已结束", partitions.ended.first().countdownText)

    // Copy summary must include course/time/place/seat/notice and NEVER leak admissionTicket
    val copyText = buildExamCopySummary(partitions.upcoming.first())
    assertTrue(copyText.contains("高等数学C(理三1)"))
    assertTrue(copyText.contains("10:30-12:10"))
    assertTrue(copyText.contains("座位 18"))
    assertTrue(copyText.contains("请携带计算器"))
    assertFalse(copyText.contains("2026999901"))

    // Same-day ended exam must show "已结束" (not "今天"), while an in-progress exam stays upcoming as "进行中"
    val sameDayMorningEnded = JwxsExamItem(
      id = "e_morning",
      courseName = "早间考试",
      timeText = "2026-12-22 08:30-10:10",
      startEpochMs = LocalDateTime.of(2026, 12, 22, 8, 30).atZone(zone).toInstant().toEpochMilli(),
    )
    val sameDayInProgress = JwxsExamItem(
      id = "e_ongoing",
      courseName = "进行中考试",
      timeText = "2026-12-22 13:30-15:10",
      startEpochMs = LocalDateTime.of(2026, 12, 22, 13, 30).atZone(zone).toInstant().toEpochMilli(),
    )
    val sameDayLater = JwxsExamItem(
      id = "e_later",
      courseName = "晚间考试",
      timeText = "2026-12-22 18:30-20:10",
      startEpochMs = LocalDateTime.of(2026, 12, 22, 18, 30).atZone(zone).toInstant().toEpochMilli(),
    )
    val sameDayParts = buildJwxsExamPartitions(
      listOf(sameDayMorningEnded, sameDayInProgress, sameDayLater),
      today = today,
      nowEpochMs = nowMs,
    )
    assertEquals(listOf("进行中考试", "晚间考试"), sameDayParts.upcoming.map { it.title })
    assertEquals("进行中", sameDayParts.upcoming[0].countdownText)
    assertEquals("今天 18:30", sameDayParts.upcoming[1].countdownText)
    assertEquals(listOf("早间考试"), sameDayParts.ended.map { it.title })
    assertEquals("已结束", sameDayParts.ended.first().countdownText)

    // Date-only exam text explicitly shows "时段待公布" instead of fabricating 08:30
    assertEquals("1月11日 周一 · 时段待公布", formatCardExamTimeText("2027-01-11", LocalDate.of(2027, 1, 11)))
  }

  @Test
  fun buildChaoxingExamPartitions_isolatesChaoxingExamsAndSinksEndedNotices() {
    val today = LocalDate.of(2026, 12, 22)
    val nowMs = LocalDateTime.of(2026, 12, 22, 14, 0).atZone(zone).toInstant().toEpochMilli()

    val upcomingTodo = ChaoxingTodoItem(
      id = "cx1",
      courseId = "c1",
      courseName = "计算机基础",
      title = "期末在线测验",
      statusLabel = "未交",
      deadlineEpochMs = LocalDateTime.of(2026, 12, 28, 22, 0).atZone(zone).toInstant().toEpochMilli(),
      deadlineText = "12-28 22:00",
    )
    val endedNotice = ChaoxingNotice(
      id = "n1",
      title = "高数期中考试安排",
      courseName = "纺织2605-06",
      publishedAt = "2026-12-01 09:00",
      preview = "考试时间：12月4日 10:00-12:00",
    )
    val upcomingNotice = ChaoxingNotice(
      id = "n2",
      title = "大学英语期末考试通知",
      courseName = "大学英语",
      publishedAt = "2026-12-20 12:00",
      preview = "考试时间：1月12日 10:30-12:10，地点：二教A307",
    )

    val partitions = buildChaoxingExamPartitions(
      todos = listOf(upcomingTodo),
      notices = listOf(endedNotice, upcomingNotice),
      today = today,
      nowEpochMs = nowMs,
    )
    assertEquals(2, partitions.upcoming.size)
    assertEquals("cx_todo_cx1", partitions.upcoming[0].id)
    assertEquals("线上考试", partitions.upcoming[0].sourceLabel)
    assertEquals("cx_notice_n2", partitions.upcoming[1].id)
    assertEquals("课程通知", partitions.upcoming[1].sourceLabel)
    assertEquals(listOf("cx_notice_n1"), partitions.ended.map { it.id })
    assertTrue(partitions.ended.first().isEnded)
    assertFalse(partitions.upcoming.any { it.isEnded })
  }
}
