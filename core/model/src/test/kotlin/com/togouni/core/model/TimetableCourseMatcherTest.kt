package com.togouni.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TimetableCourseMatcherTest {

  private fun sampleCourse(
    id: String,
    courseCode: String,
    courseName: String,
    teacherName: String = "示范教师",
  ) = CourseSession(
    id = id,
    courseCode = courseCode,
    sequenceNumber = "01",
    courseName = courseName,
    teacherName = teacherName,
    campusName = "东区",
    buildingName = "第二公共教学楼",
    classroomName = "A101",
    dayOfWeek = 1,
    startPeriod = 1,
    periodSpan = 2,
    weekMask = "111111111111111111110000",
    weekDescription = "1-20周",
    credit = 4.0,
    propertyName = "必修",
  )

  @Test
  fun matchesAbbreviatedAndTruncatedChaoxingCourseNamesToTimetable() {
    val mathCourse = sampleCourse(
      id = "c_math",
      courseCode = "10811156",
      courseName = "高等数学C(理三1)",
      teacherName = "王建华*",
    )
    val englishCourse = sampleCourse(
      id = "c_eng",
      courseCode = "10900012",
      courseName = "大学英语（一）",
      teacherName = "李明",
    )
    val todo1 = ChaoxingTodoItem(
      id = "t1",
      courseId = "cx_1001",
      courseName = "高数纺织26...",
      title = "定积分在几何上的应用1",
      statusLabel = "未提交",
    )
    val todo2 = ChaoxingTodoItem(
      id = "t2",
      courseId = "cx_1002",
      courseName = "大英2601班",
      title = "Unit 4 Writing",
      statusLabel = "未提交",
    )

    val index = TimetableCourseLinkIndex.build(
      courses = listOf(mathCourse, englishCourse),
      chaoxingTodos = listOf(todo1, todo2),
    )

    val mathLinks = index.linksFor(mathCourse)
    assertEquals(1, mathLinks.pendingHomeworkCount)
    assertEquals("t1", mathLinks.pendingHomeworks.single().id)

    val engLinks = index.linksFor(englishCourse)
    assertEquals(1, engLinks.pendingHomeworkCount)
    assertEquals("t2", engLinks.pendingHomeworks.single().id)
  }

  @Test
  fun matchesByTeacherNameWhenChaoxingCourseHasCustomNicknameAndIsolatesLabCourses() {
    val physicsLecture = sampleCourse(
      id = "c_phy",
      courseCode = "2010001",
      courseName = "大学物理A(1)",
      teacherName = "赵老师*",
    )
    val physicsLab = sampleCourse(
      id = "c_phy_lab",
      courseCode = "2010002",
      courseName = "大学物理实验(1)",
      teacherName = "钱老师",
    )
    val customCourse = sampleCourse(
      id = "c_custom",
      courseCode = "3010001",
      courseName = "程序设计基础",
      teacherName = "孙老师*",
    )

    val cxCourses = listOf(
      ChaoxingCourse("cx_p1", "cl1", "1", "大物26级", "赵老师"),
      ChaoxingCourse("cx_p2", "cl2", "1", "大物实验26级", "钱老师"),
      ChaoxingCourse("cx_c1", "cl3", "1", "26级新生编程作业班", "孙老师"),
    )
    val todos = listOf(
      ChaoxingTodoItem("tp1", "cx_p1", "大物26级", "力学作业1", "未提交"),
      ChaoxingTodoItem("tp2", "cx_p2", "大物实验26级", "分光计实验报告", "未提交"),
      ChaoxingTodoItem("tc1", "cx_c1", "26级新生编程作业班", "数组练习", "未提交"),
    )

    val index = TimetableCourseLinkIndex.build(
      courses = listOf(physicsLecture, physicsLab, customCourse),
      chaoxingCourses = cxCourses,
      chaoxingTodos = todos,
    )

    assertEquals(listOf("tp1"), index.linksFor(physicsLecture).pendingHomeworks.map { it.id })
    assertEquals(listOf("tp2"), index.linksFor(physicsLab).pendingHomeworks.map { it.id })
    assertEquals(listOf("tc1"), index.linksFor(customCourse).pendingHomeworks.map { it.id })
  }

  @Test
  fun linksJwxsExamsByCourseCodeAndSeparatesChaoxingExamsAndExamNotices() {
    val mathCourse = sampleCourse(
      id = "c_math",
      courseCode = "10811156",
      courseName = "高等数学C(理三1)",
      teacherName = "王建华*",
    )
    val nowMs = LocalDate.of(2026, 12, 24)
      .atTime(12, 0)
      .atZone(ZoneId.of("Asia/Shanghai"))
      .toInstant()
      .toEpochMilli()

    val jwxsExam = JwxsExamItem(
      id = "ex_1",
      courseName = "高等数学期末统考",
      courseCode = "10811156-02",
      timeText = "2027-01-11 10:30-12:10",
      place = "第二公共教学楼 A217",
    )
    val cxOnlineExam = ChaoxingTodoItem(
      id = "cx_ex_1",
      courseId = "cx_m",
      courseName = "高数纺织26...",
      title = "第五章随堂测验",
      statusLabel = "未开始",
      deadlineText = "12-26 23:59",
    )
    val cxNoticeExam = ChaoxingNotice(
      id = "cx_n_1",
      title = "期中考试安排通知",
      courseName = "高数纺织2601",
      senderName = "王建华",
      publishedAt = "12-24 09:00",
      preview = "考试时间：12月28日 10:00-11:30，考试地点：第二公共教学楼A305",
    )
    val cxHomework = ChaoxingTodoItem(
      id = "cx_hw_1",
      courseId = "cx_m",
      courseName = "高数纺织26...",
      title = "定积分测试题",
      statusLabel = "未提交",
    )

    val index = TimetableCourseLinkIndex.build(
      courses = listOf(mathCourse),
      chaoxingTodos = listOf(cxOnlineExam, cxHomework),
      chaoxingNotices = listOf(cxNoticeExam),
      jwxsExams = listOf(jwxsExam),
      nowEpochMs = nowMs,
    )

    val links = index.linksFor(mathCourse)
    assertTrue(links.hasAnyExam)
    assertEquals(1, links.jwxsExams.size)
    assertEquals("ex_1", links.jwxsExams.single().id)
    assertEquals(2, links.chaoxingExams.size)
    assertEquals(setOf("学习通考试", "学习通通知"), links.chaoxingExams.map { it.sourceLabel }.toSet())
    assertEquals(1, links.pendingHomeworkCount)
    assertEquals("cx_hw_1", links.pendingHomeworks.single().id)
  }

  @Test
  fun normalizeCourseMatchKeyDoesNotDropWordsBeforeParentheses() {
    assertEquals("collegeenglish", normalizeCourseMatchKey("College English (1)"))
    assertEquals(normalizeCourseMatchKey("高等数学A（一）"), normalizeCourseMatchKey("高等数学A (一)"))
    assertFalse(TimetableCourseLinkIndex.isLabCourse("高等数学C(理三1)"))
    assertTrue(TimetableCourseLinkIndex.isLabCourse("大学物理实验"))
  }
}
