package com.togouni.connector.chaoxing

import com.togouni.core.model.isTruncatedCourseName
import com.togouni.core.model.resolveFullCourseName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoxingCourseResolutionTest {

  @Test
  fun parseCoursesHtml_extractsFullTitleFromMooc2Courselistdata() {
    val html = """
      <ul id="courseList">
        <li class="course clearfix" courseId="239912345" clazzId="887766">
          <div class="course-info">
            <a class="color1" href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=239912345&clazzid=887766&cpi=999">
              <span class="course-name overHidden2" title="马克思主义基本原理概论（2026秋）">马克思主义基本原理...</span>
            </a>
          </div>
        </li>
      </ul>
    """.trimIndent()
    val courses = ChaoxingParser.parseCoursesHtml(html)
    assertEquals(1, courses.size)
    assertEquals("239912345", courses[0].courseId)
    assertEquals("马克思主义基本原理概论（2026秋）", courses[0].courseName)
  }

  @Test
  fun parseCoursePageTitle_stripsChaoxingSuffix() {
    val html = """<html><head><title>计算机网络与通信技术-超星学习通</title></head><body></body></html>"""
    assertEquals("计算机网络与通信技术", ChaoxingParser.parseCoursePageTitle(html))
  }

  @Test
  fun isTruncatedCourseName_detectsEllipsisAndUnclosedParenthesis() {
    assertTrue(isTruncatedCourseName("高等数学A（"))
    assertTrue(isTruncatedCourseName("数据结构与算法..."))
    assertFalse(isTruncatedCourseName("高等数学A（上）"))
    assertEquals(
      "高等数学A（上）",
      resolveFullCourseName("高等数学A（", listOf("高等数学A（上）")),
    )
  }
}
