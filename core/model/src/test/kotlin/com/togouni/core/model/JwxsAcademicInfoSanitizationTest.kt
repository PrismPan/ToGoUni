package com.togouni.core.model

import com.togouni.core.model.protocol.JwxsScheduleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class JwxsAcademicInfoSanitizationTest {

  @Test
  fun sanitizesGarbledQuestionMarkGpaNamesFromUrpServer() {
    assertEquals("4分制平均学分绩点", JwxsScheduleParser.sanitizeGpaName("4????????"))
    assertEquals("5分制平均学分绩点", JwxsScheduleParser.sanitizeGpaName("5????????"))
    assertEquals("平均学分绩点", JwxsScheduleParser.sanitizeGpaName("????"))
    assertEquals("平均学分绩点", JwxsScheduleParser.sanitizeGpaName("  "))
    assertEquals("4分制平均学分绩点", JwxsScheduleParser.sanitizeGpaName("4分制平均学分绩点"))

    val parsed = JwxsScheduleParser.parseAcademicInfo(
      """[{"gpaName":"4????????","gpa":3.79,"courseNum":3,"coursePas":0,"zxjxjhh":"2026-2027-1-1"}]""",
    )
    assertNotNull(parsed)
    assertEquals("4分制平均学分绩点", parsed!!.gpaName)
  }
}
