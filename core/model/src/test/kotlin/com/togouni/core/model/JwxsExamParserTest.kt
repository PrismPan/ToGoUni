package com.togouni.core.model

import com.togouni.core.model.protocol.JwxsScheduleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class JwxsExamParserTest {

  private val chinaZone: ZoneId = ZoneId.of("Asia/Shanghai")

  @Test
  fun parseExamScheduleHtml_parsesNewUrpTimelineCardsFromTiangongScreenshot() {
    val timelineHtml = """
      <html>
      <head><title>考试安排</title></head>
      <body>
        <div class="breadcrumbs">首页 > 考务管理 > 考务管理 > 考试安排</div>
        <div class="page-content">
          <div class="timeline-container">
            <div class="timeline-label"><span class="label label-primary">2026-2027学年秋</span></div>
            <div class="timeline-items">
              <div class="timeline-item clearfix">
                <div class="timeline-info">
                  <i class="timeline-indicator ace-icon fa fa-calendar"></i>
                  <span>20270112</span>
                </div>
                <div class="widget-box transparent">
                  <div class="widget-header widget-header-small">
                    <h5 class="widget-title smaller">(10721813-38) 大学英语一级 (A)</h5>
                    <span class="widget-toolbar"><a href="#"><i class="ace-icon fa fa-chevron-up"></i></a></span>
                  </div>
                  <div class="widget-body">
                    <div class="widget-main">
                      考试名称：期末集中考试<br/>
                      考试时间：20周 2027-01-12 星期二 10:30-12:10<br/>
                      地点：东区 第二公共教学楼 A307<br/>
                      座位号：<br/>
                      准考证号：<br/>
                      <span style="color:red">考试提示信息：无</span>
                    </div>
                  </div>
                </div>
              </div>
              <div class="timeline-item clearfix">
                <div class="timeline-info">
                  <i class="timeline-indicator ace-icon fa fa-calendar"></i>
                  <span>20270111</span>
                </div>
                <div class="widget-box transparent">
                  <div class="widget-header widget-header-small">
                    <h5 class="widget-title smaller">(10811156-02) 高等数学C(理三1)</h5>
                  </div>
                  <div class="widget-body">
                    <div class="widget-main">
                      <p>考试名称：期末集中考试</p>
                      <p>考试时间：20周 2027-01-11 星期一 10:30-12:10</p>
                      <p>地点：东区 第二公共教学楼 A717</p>
                      <p>座位号：18</p>
                      <p>准考证号：</p>
                      <p>考试提示信息：无</p>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </body>
      </html>
    """.trimIndent()

    val exams = JwxsScheduleParser.parseExamScheduleHtml(timelineHtml)
    assertEquals(2, exams.size)

    // Sorted ascending by startEpochMs
    val first = exams[0]
    assertEquals("高等数学C(理三1)", first.courseName)
    assertEquals("10811156-02", first.courseCode)
    assertEquals("期末集中考试", first.examName)
    assertEquals("20周 2027-01-11 星期一 10:30-12:10", first.timeText)
    assertEquals("东区 第二公共教学楼 A717", first.place)
    assertEquals("18", first.seat)
    assertEquals("", first.examNotice)
    assertEquals("", first.admissionTicket)
    val expectedFirstMs = LocalDateTime.of(2027, 1, 11, 10, 30).atZone(chinaZone).toInstant().toEpochMilli()
    assertEquals(expectedFirstMs, first.startEpochMs)
    // Stripped course code prefix matches timetable course matching key
    assertEquals(normalizeCourseMatchKey("高等数学C(理三1)"), normalizeCourseMatchKey(first.courseName))

    val second = exams[1]
    assertEquals("大学英语一级 (A)", second.courseName)
    assertEquals("期末集中考试", second.examName)
    assertEquals("20周 2027-01-12 星期二 10:30-12:10", second.timeText)
    assertEquals("东区 第二公共教学楼 A307", second.place)
    assertEquals("", second.seat)
    val expectedSecondMs = LocalDateTime.of(2027, 1, 12, 10, 30).atZone(chinaZone).toInstant().toEpochMilli()
    assertEquals(expectedSecondMs, second.startEpochMs)
  }

  @Test
  fun parseExamScheduleHtml_parsesGenericLabeledBlocksWithoutTimelineClasses() {
    val html = """
      <div class="exam-list">
        <div class="card">
          <div>(10990001-01) 线性代数</div>
          <div>考试名称：期末考试</div>
          <div>考试时间：19周 2027-01-08 星期五 14:30-16:30</div>
          <div>地点：西区 第一公共教学楼 B205 座位号：22</div>
        </div>
      </div>
    """.trimIndent()

    val exams = JwxsScheduleParser.parseExamScheduleHtml(html)
    assertEquals(1, exams.size)
    assertEquals("线性代数", exams[0].courseName)
    assertEquals("期末考试", exams[0].examName)
    assertEquals("西区 第一公共教学楼 B205", exams[0].place)
    assertEquals("22", exams[0].seat)
    assertNotNull(exams[0].startEpochMs)
  }

  @Test
  fun parseExamSchedulePayload_parsesFullCalendarDetailJsonAndUrpJson() {
    val fullCalendarJson = """
      [
        {
          "title": "(10811156-02) 高等数学C(理三1)",
          "start": "2027-01-11T10:30:00",
          "end": "2027-01-11T12:10:00",
          "description": "考试名称：期末集中考试<br/>地点：东区 第二公共教学楼 A717<br/>座位号：09"
        }
      ]
    """.trimIndent()

    val calExams = JwxsScheduleParser.parseExamSchedulePayload(fullCalendarJson)
    assertEquals(1, calExams.size)
    assertEquals("高等数学C(理三1)", calExams[0].courseName)
    assertEquals("期末集中考试", calExams[0].examName)
    assertEquals("东区 第二公共教学楼 A717", calExams[0].place)
    assertEquals("09", calExams[0].seat)
    assertTrue(calExams[0].timeText.contains("2027-01-11 10:30-12:10"))
    assertNotNull(calExams[0].startEpochMs)

    // Nested extendedProps must NOT produce a duplicate ghost exam entry
    val nestedPropsJson = """
      [
        {
          "title": "(10811156-02) 高等数学C(理三1)",
          "start": "2027-01-11T10:30:00",
          "end": "2027-01-11T12:10:00",
          "extendedProps": {
            "courseName": "高等数学C(理三1)",
            "examName": "期末集中考试",
            "place": "东区 第二公共教学楼 A717"
          }
        }
      ]
    """.trimIndent()
    val nestedExams = JwxsScheduleParser.parseExamSchedulePayload(nestedPropsJson)
    assertEquals(1, nestedExams.size)
    assertEquals("东区 第二公共教学楼 A717", nestedExams[0].place)
    assertTrue(nestedExams[0].timeText.contains("10:30-12:10"))

    val urpJson = """
      {
        "data": [
          {
            "kcm": "(10721813-38) 大学英语一级 (A)",
            "ksmc": "期末集中考试",
            "kszc": "20",
            "ksrq": "2027-01-12",
            "kssj": "10:30-12:10",
            "xqm": "东区",
            "jxlm": "第二公共教学楼",
            "jsm": "A307",
            "zwh": "15"
          }
        ]
      }
    """.trimIndent()

    val urpExams = JwxsScheduleParser.parseExamSchedulePayload(urpJson)
    assertEquals(1, urpExams.size)
    assertEquals("大学英语一级 (A)", urpExams[0].courseName)
    assertEquals("东区 第二公共教学楼 A307", urpExams[0].place)
    assertEquals("15", urpExams[0].seat)
    assertNotNull(urpExams[0].startEpochMs)
  }

  @Test
  fun parseExamScheduleHtml_ignoresFakeScriptTemplateTablesAndParsesInlineScriptEvents() {
    val fakeTableOnly = """
      <html><body>
        <script>
          var tpl = "<table><tr><th>课程名称</th><th>考试时间</th></tr><tr><td>模板课程</td><td>2027-01-01 08:00</td></tr></table>";
        </script>
        <div class="empty">暂无考试安排</div>
      </body></html>
    """.trimIndent()
    assertTrue(JwxsScheduleParser.parseExamScheduleHtml(fakeTableOnly).isEmpty())

    val inlineEventsHtml = """
      <html><body>
        <div id="calendar"></div>
        <script>
          var events = [
            { title: '(10811156-02) 概率论与数理统计', start: '2027-01-14 08:30', end: '2027-01-14 10:30', examName: '期末考试', place: '二教A401' }
          ];
        </script>
      </body></html>
    """.trimIndent()
    val parsed = JwxsScheduleParser.parseExamScheduleHtml(inlineEventsHtml)
    assertEquals(1, parsed.size)
    assertEquals("概率论与数理统计", parsed[0].courseName)
    assertEquals("二教A401", parsed[0].place)
    assertTrue(parsed[0].timeText.contains("08:30-10:30"))
    assertNotNull(parsed[0].startEpochMs)
  }

  @Test
  fun parseExamScheduleHtml_handlesWidgetBoxWrappingTableSplitDtDdAndInterveningWeekClock() {
    // 1. Ace Admin .widget-box wrapping a <table> must NOT short-circuit table parsing
    val wrappedTable = """
      <div class="widget-box">
        <div class="widget-header"><h5>考试安排列表</h5></div>
        <div class="widget-body">
          <table>
            <tr><th>课程名称</th><th>考试时间</th><th>地点</th><th>座位号</th></tr>
            <tr><td>(10811156-02) 高等数学C(理三1)</td><td>2027-01-11 第20周 10:30-12:10</td><td>二教A717</td><td>05</td></tr>
            <tr><td>(10721813-38) 大学英语一级 (A)</td><td>2027-01-12 第20周 14:30-16:10</td><td>二教A307</td><td>12</td></tr>
          </table>
        </div>
      </div>
    """.trimIndent()
    val tableExams = JwxsScheduleParser.parseExamScheduleHtml(wrappedTable)
    assertEquals(2, tableExams.size)
    assertEquals("高等数学C(理三1)", tableExams[0].courseName)
    val expectedMathStart = LocalDateTime.of(2027, 1, 11, 10, 30).atZone(chinaZone).toInstant().toEpochMilli()
    assertEquals(expectedMathStart, tableExams[0].startEpochMs)
    val expectedEngStart = LocalDateTime.of(2027, 1, 12, 14, 30).atZone(chinaZone).toInstant().toEpochMilli()
    assertEquals(expectedEngStart, tableExams[1].startEpochMs)

    // 2. <dt>/<dd> split label/value pairs and reversed 考试时间 before 考试名称
    val dtDdHtml = """
      <div class="card">
        <h4>(10990002-01) 大学物理</h4>
        <dl>
          <dt>考试时间：</dt><dd>2027-01-15 10:30-12:10</dd>
          <dt>考试名称：</dt><dd>期末集中考试</dd>
          <dt>地点：</dt><dd>西区 一教 C102</dd>
          <dt>座位号：</dt><dd>07</dd>
        </dl>
      </div>
    """.trimIndent()
    val dtDdExams = JwxsScheduleParser.parseExamScheduleHtml(dtDdHtml)
    assertEquals(1, dtDdExams.size)
    assertEquals("大学物理", dtDdExams[0].courseName)
    assertEquals("10990002-01", dtDdExams[0].courseCode)
    assertEquals("期末集中考试", dtDdExams[0].examName)
    assertEquals("西区 一教 C102", dtDdExams[0].place)
    assertEquals("07", dtDdExams[0].seat)

    // 3. Multi-line split exam time & non-empty exam notice + admission ticket + FullCalendar bare-date start enriched by description
    val splitTimeHtml = """
      <div class="timeline-item">
        <div class="timeline-info">20270116</div>
        <div class="widget-box">
          <div class="widget-header"><h5>(10990003-04) 概率论</h5></div>
          <div class="widget-body">
            <div>考试名称：期末集中考试</div>
            <div>考试时间：</div>
            <div>20周</div>
            <div>2027-01-16 星期六 14:30-16:10</div>
            <div>地点：东区 二教 B302</div>
            <div>准考证号：2026000101</div>
            <div>考试提示信息：允许携带无编程计算器</div>
          </div>
        </div>
      </div>
    """.trimIndent()
    val splitExams = JwxsScheduleParser.parseExamScheduleHtml(splitTimeHtml)
    assertEquals(1, splitExams.size)
    assertEquals("10990003-04", splitExams[0].courseCode)
    assertTrue(splitExams[0].timeText.contains("14:30-16:10"))
    assertEquals("2026000101", splitExams[0].admissionTicket)
    assertEquals("允许携带无编程计算器", splitExams[0].examNotice)

    val bareStartCalJson = """
      [
        {
          "title": "(10811156-02) 高等数学C(理三1)",
          "start": "2027-01-11",
          "description": "考试名称：期末集中考试<br/>考试时间：20周 2027-01-11 星期一 10:30-12:10<br/>地点：东区 第二公共教学楼 A717"
        }
      ]
    """.trimIndent()
    val enrichedCal = JwxsScheduleParser.parseExamSchedulePayload(bareStartCalJson)
    assertEquals(1, enrichedCal.size)
    assertTrue(enrichedCal[0].timeText.contains("10:30-12:10"))
  }
}
