package com.togouni.core.model

import com.togouni.core.model.protocol.JwxsAcademicParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class JwxsAcademicAnalyzerTest {

  @Test
  fun termGpaTrends_distribution_and_simulator_workDeterministically() {
    val grades = listOf(
      JwxsGradeItem("g1", "2025-2026-1-1", "2025秋", "C1", "高等数学", 4.0, "92", 92.0, 4.0, "必修"),
      JwxsGradeItem("g2", "2025-2026-1-1", "2025秋", "C2", "大学英语", 2.0, "80", 80.0, 3.0, "必修"),
      JwxsGradeItem("g3", "2025-2026-2-1", "2026春", "C3", "数据结构", 3.0, "86", 86.0, 3.7, "专业必修"),
      JwxsGradeItem("g4", "2025-2026-2-1", "2026春", "C4", "影视鉴赏", 1.0, "74", 74.0, 2.3, "任选"),
    )

    val trends = JwxsAcademicAnalyzer.computeTermGpaTrends(grades)
    assertEquals(2, trends.size)
    assertEquals("2025-2026-1-1", trends[0].termCode)
    assertEquals((4.0 * 4.0 + 2.0 * 3.0) / 6.0, trends[0].weightedGpa, 0.001)

    val dist = JwxsAcademicAnalyzer.computeScoreDistribution(grades)
    assertEquals(5, dist.size)
    assertEquals(1, dist.first { it.label == "90+" }.count)
    assertEquals(2, dist.first { it.label == "80-89" }.count)
    assertEquals(1, dist.first { it.label == "70-79" }.count)

    // Excluding 1-credit elective (2.3 GPA) increases overall GPA
    val sim = JwxsAcademicAnalyzer.simulateGpa(grades, excludedIds = setOf("g4"))
    assertEquals(9.0, sim.totalCredits, 0.001)
    assertTrue(sim.deltaGpa > 0.0)
  }

  @Test
  fun mergeCoursesWithOverrides_appliesHideRescheduleNoteAndCustomWithoutMutatingOfficial() {
    val official = listOf(
      CourseSession("c1", "001", "01", "算法", "张老师", "西青", "一教", "101", 1, 1, 2, "1111111111", "1-10周", 3.0, "必修"),
      CourseSession("c2", "002", "01", "体育", "李老师", "西青", "操场", "01", 2, 3, 2, "1111111111", "1-10周", 1.0, "必修"),
    )
    val overrides = listOf(
      JwxsCourseOverride("ov1", "c2", JwxsCourseOverrideType.HIDE),
      JwxsCourseOverride("ov2", "c1", JwxsCourseOverrideType.RESCHEDULE, dayOfWeek = 3, startPeriod = 5, periodSpan = 2, location = "实验楼 302", noteText = "调到周三"),
      JwxsCourseOverride("ov3", "c1", JwxsCourseOverrideType.NOTE, noteText = "带电脑"),
      JwxsCourseOverride("ov4", "", JwxsCourseOverrideType.CUSTOM_COURSE, courseName = "实验室组会", location = "软件楼 501", dayOfWeek = 5, startPeriod = 9, periodSpan = 2),
    )

    val merged = JwxsAcademicAnalyzer.mergeCoursesWithOverrides(official, overrides)
    assertEquals(2, merged.size)
    assertFalse(merged.any { it.id == "c2" })
    val c1 = merged.first { it.id == "c1" }
    assertEquals(3, c1.dayOfWeek)
    assertEquals(5, c1.startPeriod)
    assertEquals("实验楼 302", c1.buildingName)
    assertTrue(c1.weekDescription.contains("带电脑"))
    assertTrue(merged.any { it.id == "custom_ov4" && it.courseName == "实验室组会" })
  }

  @Test
  fun resolveCurrentFreeSlotWindow_mapsTiangongTenPeriods() {
    val morning = JwxsAcademicAnalyzer.resolveCurrentFreeSlotWindow(LocalTime.of(8, 30))
    assertEquals(1, morning.currentPeriod)
    assertEquals(2, morning.nextPeriod)
    assertFalse(morning.isAfterLastClass)

    val night = JwxsAcademicAnalyzer.resolveCurrentFreeSlotWindow(LocalTime.of(21, 0))
    assertTrue(night.isAfterLastClass)
    assertEquals(10, night.currentPeriod)
  }

  @Test
  fun jwxsAcademicParser_parsesGradesPlanClassroomsAndEvaluationDefensively() {
    val gradesJson = """
      {"lnList":[{"zxjxjhh":"2025-2026-1-1","cjlx":"2025秋","cjList":[
        {"courseNumber":"CS101","courseName":"编译原理","credit":"3.5","courseScore":"88","gradePointScore":"3.7","courseAttributeName":"专业必修","usualScore":"90","finalScore":"86"}
      ]}]}
    """.trimIndent()
    val grades = JwxsAcademicParser.parseGradesPayload(gradesJson)
    assertEquals(1, grades.size)
    assertEquals("编译原理", grades[0].courseName)
    assertEquals(3.7, grades[0].gpa ?: 0.0, 0.001)

    val planJson = """
      {"children":[{"id":"p1","name":"通识必修课","yxxf":"32","yxxf_tg":"28","zxxf":"4","tgms":10,"zms":12}]}
    """.trimIndent()
    val plan = JwxsAcademicParser.parsePlanModulesPayload(planJson)
    assertEquals(1, plan.size)
    assertEquals("通识必修", plan[0].categoryTag)
    assertEquals(4.0, plan[0].deficitCredits, 0.001)

    val roomsJson = """
      {"records":[{"campusName":"主校区","teachingBuildingName":"第一公共教学楼","classroomName":"A203","seatNum":120,"classroomTypeName":"多媒体"}]}
    """.trimIndent()
    val rooms = JwxsAcademicParser.parseFreeClassroomsPayload(roomsJson, "1100000000")
    assertEquals(1, rooms.size)
    assertEquals("第一公共教学楼 A203", rooms[0].displayName)
    assertEquals(120, rooms[0].seatCount)

    val evalJson = """{"data":[{"courseName":"离散数学","isEvaluated":"否"},{"courseName":"操作系统","isEvaluated":"是"}]}"""
    val evalStatus = JwxsAcademicParser.parseEvaluationStatusPayload(evalJson)
    assertEquals(1, evalStatus.pendingCount)
    assertEquals(2, evalStatus.totalCount)
    assertTrue(evalStatus.hasPending)

    assertTrue(JwxsAcademicParser.parseGradesPayload("malformed <<<").isEmpty())
  }

  @Test
  fun jwxsAcademicParser_extractsMenuRoutesTokenizedCallbacksZNodesAndSelectOptions() {
    val indexHtml = """
      <ul class="nav">
        <li><a href="/student/integratedQuery/scoreQuery/allPassingScores/index"><span>全部及格成绩</span></a></li>
        <li><a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a></li>
      </ul>
    """.trimIndent()
    val routes = JwxsAcademicParser.extractMenuRoutes(indexHtml)
    assertEquals(2, routes.size)
    assertEquals("全部及格成绩", routes[0].title)
    assertEquals("/student/teachingResources/freeClassroom/index", routes[1].path)

    val scoreIndexHtml = """
      <script>
        $.ajax({ url: "/student/integratedQuery/scoreQuery/tok88ab99/allPassingScores/callback", type: "GET" });
      </script>
    """.trimIndent()
    val callbacks = JwxsAcademicParser.extractDynamicEndpointUrls(scoreIndexHtml, listOf("callback", "data"))
    assertEquals(listOf("/student/integratedQuery/scoreQuery/tok88ab99/allPassingScores/callback"), callbacks)

    val zTreeHtml = """
      <script>
        var zNodes = [
          {id: 'm1', pId: '0', name: '通识必修课(最低修读学分:32,已修读学分:28,在修学分:2)'},
          {id: 'm2', pId: '0', name: '专业必修(要求学分:60,已修学分:45)'}
        ];
      </script>
    """.trimIndent()
    val planModules = JwxsAcademicParser.parsePlanModulesPayload(zTreeHtml)
    assertEquals(2, planModules.size)
    assertEquals("通识必修课", planModules[0].moduleName)
    assertEquals(32.0, planModules[0].requiredCredits, 0.001)
    assertEquals(28.0, planModules[0].earnedCredits, 0.001)
    assertEquals(2.0, planModules[0].inProgressCredits, 0.001)
    assertEquals(45.0, planModules[1].earnedCredits, 0.001)

    val roomFilterHtml = """
      <select name="xqh"><option value="">请选择</option><option value="01">西青校区</option></select>
      <select name="jxlh"><option value="2A">第二公共教学楼</option></select>
    """.trimIndent()
    val options = JwxsAcademicParser.extractSelectOptions(roomFilterHtml)
    assertEquals("01", options["西青校区"])
    assertEquals("2A", options["第二公共教学楼"])
  }

  @Test
  fun jwxsAcademicParser_handlesTiangongLiveDiagQuirks_relativeAjaxMixedQuoteZNodesPlanTableAndXkxxMap() {
    // 1. Relative AJAX URL resolution + filtering navbar announcement noise
    val freeRoomHtml = """
      <a href="/student/personalManagement/viewingTheListOfTransferStudentsAnnouncement/index">转专业</a>
      <form><select name="xqh"></select><input name="searchDate"/></form>
      <script>
        $.ajax({ url: "jasInfo", type: "POST" });
        $.post("/ajax/student/freeClassroom/query", {});
      </script>
    """.trimIndent()
    val urls = JwxsAcademicParser.extractDynamicEndpointUrls(
      html = freeRoomHtml,
      basePagePath = "/student/teachingResources/freeClassroom/index",
    )
    assertTrue(urls.contains("/student/teachingResources/freeClassroom/jasInfo"))
    assertTrue(urls.contains("/ajax/student/freeClassroom/query"))
    assertFalse(urls.any { it.contains("viewingTheListOfTransferStudentsAnnouncement") })
    assertEquals(listOf("xqh", "searchDate"), JwxsAcademicParser.extractFormFieldNames(freeRoomHtml))

    // 2. Mixed single/double quotes with HTML tags inside zNodes
    val mixedZNodesHtml = """
      <script>
        var zNodes = [{id: '1', pId: '0', name: '<font color="red">专业必修</font>(要求最低学分:60,已修读学分:42)'}];
      </script>
    """.trimIndent()
    val zModules = JwxsAcademicParser.parsePlanModulesPayload(mixedZNodesHtml)
    assertEquals(1, zModules.size)
    assertEquals("专业必修", zModules[0].moduleName)
    assertEquals(60.0, zModules[0].requiredCredits, 0.001)
    assertEquals(42.0, zModules[0].earnedCredits, 0.001)

    // 3. Tiangong live planCompletion HTML table headers + skip summary row
    val livePlanTableHtml = """
      <table>
        <tr><th>序号</th><th>学期学年</th><th>学期要求最低学分</th><th>已修读学分</th><th>已修读学时</th><th>已及格门数</th><th>未及格门数</th><th>学分完成率</th></tr>
        <tr><td>1</td><td>2024-2025学年第一学期</td><td>24.0</td><td>24.0</td><td>384</td><td>9</td><td>0</td><td>100%</td></tr>
        <tr><td>2</td><td>合计</td><td>160.0</td><td>72.0</td><td>1100</td><td>28</td><td>0</td><td>45%</td></tr>
      </table>
    """.trimIndent()
    val tablePlans = JwxsAcademicParser.parsePlanModulesPayload(livePlanTableHtml)
    assertEquals(1, tablePlans.size)
    assertEquals("2024-2025学年第一学期", tablePlans[0].moduleName)
    assertEquals(9, tablePlans[0].passedCourses)

    // 4. Tiangong live course selection `xkxx` key-value map
    val xkxxJson = """
      {"allUnits":18,"xkxx":[{"10191252_01":{"id":{"coureNumber":"10191252","coureSequenceNumber":"01"},"courseName":"操作系统","unit":3.5,"coursePropertiesName":"必修"}}],"dateList":[]}
    """.trimIndent()
    val sels = JwxsAcademicParser.parseCourseSelectionsPayload(xkxxJson)
    assertEquals(1, sels.size)
    assertEquals("操作系统", sels[0].courseName)
    assertEquals("10191252", sels[0].courseCode)

    // 5. Reject sidebar <a href>, trailing '/', '=', '?' prefixes, and <script> template fake tables
    val noisyHtml = """
      <nav><a href="/student/rollManagement/rollInfo/index">学籍</a></nav>
      <script>
        var fakeHtml = "<table><tr><th>课程名</th><th>成绩</th></tr><tr><td>" + event.data.kcm + "</td><td>90</td></tr></table>";
        var a = "/student/integratedQuery/scoreQuery/subitemScore/fxcjIndex/";
        var b = "/student/courseSelect/calendarSemesterCurriculum/canlendar_show?zxjxjhh=";
        $.ajax({ url: "/student/integratedQuery/scoreQuery/6C9zEW221f/allPassingScores/callback" });
      </script>
    """.trimIndent()
    val extracted = JwxsAcademicParser.extractDynamicEndpointUrls(noisyHtml)
    assertEquals(listOf("/student/integratedQuery/scoreQuery/6C9zEW221f/allPassingScores/callback"), extracted)
    assertTrue(JwxsAcademicParser.parseGradesPayload(noisyHtml).isEmpty())

    // 6. New URP aliases (kccj, cjjd, jasm)
    val aliasGrades = JwxsAcademicParser.parseGradesPayload("""[{"kcm":"信号与系统","xf":"3.0","kccj":"86","cjjd":"3.7","zxjxjhm":"2025秋"}]""")
    assertEquals(1, aliasGrades.size)
    assertEquals(3.7, aliasGrades[0].gpa ?: 0.0, 0.001)
    val aliasRooms = JwxsAcademicParser.parseFreeClassroomsPayload("""{"data":[{"jxlm":"艺文楼","jasm":"B204","skzws":60}]}""")
    assertEquals(1, aliasRooms.size)
    assertEquals("B204", aliasRooms[0].classroomName)
  }

  @Test
  fun jwxsAcademicParser_parsesEmbeddedScriptRoomsHtmlDataRoomsMapGradesAndXrayDiag() {
    // 1. Embedded <script> JS array inside non-table `/freeClassroom/today` HTML + period filtering
    val todayScriptHtml = """
      <html><body>
        <div class="room-box">loading</div>
        <script>
          var roomData = [
            {xqm:'西青校区', jxlm:'第一公共教学楼', jasm:'1A101', skzws:120, kxjc:'1,2,3,4'},
            {xqm:'西青校区', jxlm:'第一公共教学楼', jasm:'1A102', skzws:80, kxjc:'5,6'}
          ];
        </script>
      </body></html>
    """.trimIndent()
    val roomsPeriod12 = JwxsAcademicParser.parseFreeClassroomsPayload(todayScriptHtml, "1100000000", startPeriod = 1, endPeriod = 2)
    assertEquals(1, roomsPeriod12.size)
    assertEquals("1A101", roomsPeriod12[0].classroomName)
    assertEquals(120, roomsPeriod12[0].seatCount)

    // 2. Non-table HTML `data-*` classroom elements
    val dataAttrHtml = """
      <div class="room-card" data-xqm="西青校区" data-jxlm="第二公共教学楼" data-jasm="2B305" data-skzws="90" data-kxjc="1111000000">2B305</div>
      <div class="room-card" data-xqm="西青校区" data-jxlm="第二公共教学楼" data-jasm="2B306" data-skzws="90" data-kxjc="0000110000">2B306</div>
    """.trimIndent()
    val dataRooms = JwxsAcademicParser.parseFreeClassroomsPayload(dataAttrHtml, "1100000000", startPeriod = 1, endPeriod = 2)
    assertEquals(1, dataRooms.size)
    assertEquals("2B305", dataRooms[0].classroomName)

    // 3. Map-shaped grades JSON + hidden input extraction + code dictionary parsing
    val mapGradesJson = """{"lnList":{"2025-2026-1-1":[{"kcm":"概率论","xf":3.0,"kccj":"89","cjjd":3.7}]}}"""
    val mapGrades = JwxsAcademicParser.parseGradesPayload(mapGradesJson)
    assertEquals(1, mapGrades.size)
    assertEquals("2025-2026-1-1", mapGrades[0].termCode)
    assertEquals("概率论", mapGrades[0].courseName)

    val hiddenHtml = """
      <input type="hidden" name="param" value="abc123"/>
      <input type="hidden" name="tokenValue" value="secret_should_ignore"/>
      <input type="hidden" name="userId" value="20230001"/>
    """.trimIndent()
    val hidden = JwxsAcademicParser.extractHiddenInputValues(hiddenHtml)
    assertEquals(mapOf("param" to "abc123"), hidden)

    val dict = JwxsAcademicParser.parseCodeDictionaryPayload("""[{"xqh":"01","xqm":"西青校区"},{"jxlh":"2A","jxlm":"第二公共教学楼"}]""")
    assertEquals("01", dict["西青校区"])
    assertEquals("2A", dict["第二公共教学楼"])

    // 4. Enhanced X-Ray diagnostic summary reports JSON array sizes/state & freeClassroom scriptVars/bodyChars
    val jsonSummary = JwxsAcademicParser.summarizePayloadStructure("""{"lnList":[],"state":"1","zxjxjhh":"2025-2026-2-1"}""")
    assertTrue(jsonSummary.contains("lnList[0]"))
    assertTrue(jsonSummary.contains("state=1"))

    val htmlSummary = JwxsAcademicParser.summarizePayloadStructure(
      todayScriptHtml,
      basePagePath = "/student/teachingResources/freeClassroom/today",
    )
    assertTrue(htmlSummary.contains("scriptChars="))
    assertTrue(htmlSummary.contains("scriptVars=roomData"))
  }

  @Test
  fun urpFreeClassroomCatalog_andTodaySectionTracking_andChaoxingExamNoticeClassifier() {
    // 1. Parse official URP `xqList` + `buildings` (with escaped quotes & campusNumber)
    val indexHtml = """
      <script>
        var xqh = '02';
        var xqList = '[{"campusName":"东区","campusNumber":"02"},{"campusName":"西区","campusNumber":"01"}]';
        var buildings = '[{"01":[{"id":{"campusNumber":"01","teachingBuildingNumber":"51"},"teachingBuildingName":"第一公共教学楼"}],"02":[{"id":{"campusNumber":"02","teachingBuildingNumber":"62"},"teachingBuildingName":"第二公共教学楼"}]}]';
      </script>
    """.trimIndent()
    val catalog = JwxsAcademicParser.extractFreeClassroomCatalog(indexHtml)
    assertEquals(2, catalog.size)
    assertEquals("东区", catalog[0].name)
    assertEquals("第二公共教学楼", catalog[0].buildings[0].name)
    assertEquals("62", catalog[0].buildings[0].code)
    assertEquals("西区", catalog[1].name)
    assertEquals("第一公共教学楼", catalog[1].buildings[0].name)
    assertEquals("51", catalog[1].buildings[0].code)
    assertEquals("东区", JwxsAcademicParser.extractDefaultCampusName(indexHtml))

    // 2. Track official URP building section across multiple `var jsm` items without synthetic `6D 教学楼` splits
    val todayHtml = """
      <script>
        var sec = parseInt('8');
        var esec = parseInt('9');
        var tbody = "";
        tbody += "<tr><td>第二公共教学楼</td><td>120座</td></tr>";
        var jsm = "6D325";
        // Farther down the same building section (>600 chars away) without repeating building name
        ${"/* padding */ ".repeat(60)}
        var jsm = "6D326";
      </script>
    """.trimIndent()
    val todayRooms = JwxsAcademicParser.parseFreeClassroomsPayload(
      raw = todayHtml,
      startPeriod = 8,
      endPeriod = 9,
      knownBuildingNames = listOf("第二公共教学楼"),
      selectedCampusName = "东区",
    )
    assertEquals(2, todayRooms.size)
    assertTrue(todayRooms.all { it.buildingName == "第二公共教学楼" && it.campusName == "东区" })

    // 3. Chaoxing exam notice & todo classifier precision (eliminate false positives on 期末评教/大作业/复习资料/签到)
    assertTrue(ChaoxingNotice("1", "高等数学期末考试安排", "高数", preview = "1月15日 14:00-16:00 考场：第二公共教学楼2A101").isExamRelated)
    assertTrue(ChaoxingNotice("2", "期末考试提前15分钟考场签到", "英语", isSignInRelated = true).isExamRelated)
    assertTrue(ChaoxingNotice("3", "概率论闭卷考试可带复习资料", "概率论").isExamRelated)
    assertFalse(ChaoxingNotice("4", "关于2026秋期末评教的通知", preview = "请同学们尽快完成期末教学评价").isExamRelated)
    assertFalse(ChaoxingNotice("5", "期末大作业提交提醒", preview = "请在期末前提交实验报告和课程设计").isExamRelated)
    assertFalse(ChaoxingNotice("6", "期末复习资料已上传", preview = "课件和复习提纲已在章节中发布").isExamRelated)
    assertFalse(ChaoxingNotice("7", "课堂签到提醒", preview = "距离期末还有两周请按时签到", isSignInRelated = true).isExamRelated)
    assertFalse(ChaoxingNotice("8", "期末成绩已公布", preview = "请及时查分").isExamRelated)

    assertTrue(ChaoxingTodoItem("t1", "c1", "高数", "期末在线测验", "未交").isExam)
    assertFalse(ChaoxingTodoItem("t2", "c1", "软件工程", "期末大作业", "未交").isExam)
    assertFalse(ChaoxingTodoItem("t3", "c1", "物理实验", "期中实验报告", "未交").isExam)

    // 4. Yearless date extraction with Dec -> Jan rollover & exam room extraction
    val hint = extractChaoxingExamNoticeHint(
      title = "数据结构期末考试安排",
      preview = "考试时间：1月12日 09:00-11:00，考场：第一公共教学楼1B203。",
      publishedAt = "2026-12-16 10:00",
    )
    assertEquals("2027-01-12", hint.examDateIso)
    assertTrue(hint.examTimeText.contains("1月12日"))
    assertEquals("第一公共教学楼1B203", hint.examPlaceText)
  }

  @Test
  fun inspectUrpTodayPage_detectsAfterHoursSecZeroAndDaytimeRecognizedHtml() {
    val afterHoursHtml = """
      <html><body>
      <input type="hidden" name="xqh" value="02"/>
      <script>
        var sec = parseInt('0');
        var esec = parseInt('10');
        function formatDate(date) { return date; }
      </script>
      </body></html>
    """.trimIndent()
    val afterHours = JwxsAcademicParser.inspectUrpTodayPage(afterHoursHtml)
    assertTrue(afterHours.recognized)
    assertEquals(0, afterHours.startPeriod)
    assertEquals(10, afterHours.endPeriod)
    assertTrue(afterHours.isAfterHours)

    val daytimeEmptyHtml = """
      <html><body>
      <input type="hidden" name="xqh" value="02"/>
      <input type="hidden" name="jxlh" value="99"/>
      <script>
        var sec = parseInt('8');
        var esec = parseInt('10');
      </script>
      </body></html>
    """.trimIndent()
    val daytime = JwxsAcademicParser.inspectUrpTodayPage(daytimeEmptyHtml)
    assertTrue(daytime.recognized)
    assertEquals(8, daytime.startPeriod)
    assertFalse(daytime.isAfterHours)

    val brokenHtml = "<html><body><h1>502 Bad Gateway</h1></body></html>"
    val broken = JwxsAcademicParser.inspectUrpTodayPage(brokenHtml)
    assertFalse(broken.recognized)
    assertFalse(broken.isAfterHours)
  }

  @Test
  fun parseFreeClassroomsFromUrpTodayScript_extractsSeatsAcrossFormatsAndIsolatesBlocks() {
    val todayHtml = """
      <html><body><script>
        var sec = parseInt('5');
        var esec = parseInt('6');
        var tbody = "";
        tbody += "<tr><td>第二公共教学楼</td></tr>";
        var jsm = "6D325";
        var skzws = parseInt('120');
        tbody += "<td>" + jsm + "</td>";
        var jsm = "6D326";
        var kszws = "84";
        tbody += "<td>" + jsm + "</td>";
        var jsm = "6D327";
        tbody += "<td>" + jsm + "(60人)</td>";
        var jsm = "6D328";
        tbody += "<td>" + jsm + "</td>";
      </script></body></html>
    """.trimIndent()
    val rooms = JwxsAcademicParser.parseFreeClassroomsPayload(
      raw = todayHtml,
      startPeriod = 5,
      endPeriod = 6,
      knownBuildingNames = listOf("第二公共教学楼"),
      selectedCampusName = "东区",
    )
    assertEquals(4, rooms.size)
    assertEquals(120, rooms.first { it.classroomName == "6D325" }.seatCount)
    assertEquals(84, rooms.first { it.classroomName == "6D326" }.seatCount)
    assertEquals(60, rooms.first { it.classroomName == "6D327" }.seatCount)
    // Lexical block isolation ensures 6D328 does NOT steal 6D327's 60-seat count
    assertEquals(0, rooms.first { it.classroomName == "6D328" }.seatCount)
  }

  @Test
  fun tiangongFreeClassroomZone_classifiesCoreZonesAndRoutesEverythingElseToOther() {
    assertEquals(
      TiangongFreeClassroomZone.FIRST_PUBLIC,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "A201", buildingName = "第一公共教学楼", campusName = "西区")),
    )
    assertEquals(
      TiangongFreeClassroomZone.SECOND_PUBLIC,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "C419", buildingName = "第二公共教学楼", campusName = "东区")),
    )
    assertEquals(
      TiangongFreeClassroomZone.NORTH_CORE,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "305A", buildingName = "教学B", campusName = "北区")),
    )
    assertEquals(
      TiangongFreeClassroomZone.NORTH_CORE,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "108", buildingName = "教学C", campusName = "北区")),
    )
    // Everything outside 第一公共教学楼 / 第二公共教学楼 / 北区(教学B, 教学C) goes to OTHER
    assertEquals(
      TiangongFreeClassroomZone.OTHER,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "201", buildingName = "教学A", campusName = "北区")),
    )
    assertEquals(
      TiangongFreeClassroomZone.OTHER,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "301", buildingName = "实训B", campusName = "北区")),
    )
    assertEquals(
      TiangongFreeClassroomZone.OTHER,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "405", buildingName = "机械学院楼", campusName = "东区")),
    )
    assertEquals(
      TiangongFreeClassroomZone.OTHER,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "102", buildingName = "图书馆", campusName = "西区")),
    )
    assertEquals(
      TiangongFreeClassroomZone.OTHER,
      TiangongFreeClassroomZone.classify(JwxsFreeClassroom(classroomName = "X101", buildingName = "", campusName = "师范大学校区")),
    )
    assertEquals(TiangongFreeClassroomZone.SECOND_PUBLIC, TiangongFreeClassroomZone.fromKeyOrDefault("second_public"))
    assertEquals(TiangongFreeClassroomZone.NORTH_CORE, TiangongFreeClassroomZone.fromKeyOrDefault("北区"))
    assertEquals(TiangongFreeClassroomZone.FIRST_PUBLIC, TiangongFreeClassroomZone.fromKeyOrDefault("unknown_zone"))

    // Core room-name whitelist keeps labs/venues out of 一公教 / 二公教 / 北区
    assertTrue(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.SECOND_PUBLIC, "D105"))
    assertTrue(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.SECOND_PUBLIC, "C419"))
    assertTrue(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.FIRST_PUBLIC, "A107"))
    assertTrue(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.NORTH_CORE, "305A"))
    assertTrue(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.NORTH_CORE, "108"))
    assertFalse(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.SECOND_PUBLIC, "纺机实验室"))
    assertFalse(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.FIRST_PUBLIC, "环境监测实验室"))
    assertFalse(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.NORTH_CORE, "羽毛球馆"))
    assertFalse(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.SECOND_PUBLIC, "虚拟200号"))
    assertTrue(TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.OTHER, "纺机实验室"))
  }

  @Test
  fun parseFreeClassroomsFromUrpTodayScript_extractsLiveTiangongIfSeatAndHPeriodId() {
    val liveUrpHtml = """
      <html><body><script>
        var sec = parseInt('6');
        var esec = parseInt('10');
        var tbody = "";
        tbody += "</td><td id='h6' style='min-height:50px;word-break:break-all;'>";
        lc = "2";
        if (lc == "" || lc == null) {
          var jsm = "纺机实验室";
        }
        tbody += "纺机实验室 <font color='#ADADAD' size='2'>";
        if (30 != null ) { tbody += "(30)"; }
        tbody += "</font>";
        tbody += "</td><td id='h7' style='min-height:50px;'>";
        var jsm = "A201";
        tbody += "A201 <font color='#ADADAD' size='2'>";
        if (120 != null ) { tbody += "(120)"; }
        tbody += "</font>";
      </script></body></html>
    """.trimIndent()
    val rooms = JwxsAcademicParser.parseFreeClassroomsPayload(
      raw = liveUrpHtml,
      startPeriod = 0,
      endPeriod = 0,
      selectedCampusName = "西区",
      selectedBuildingName = "第一公共教学楼",
    )
    assertEquals(2, rooms.size)
    val lab = rooms.first { it.classroomName == "纺机实验室" }
    assertEquals(30, lab.seatCount)
    assertEquals('1', lab.freePeriodsMask[5]) // period 6 (0-indexed 5)
    val a201 = rooms.first { it.classroomName == "A201" }
    assertEquals(120, a201.seatCount)
    assertEquals('1', a201.freePeriodsMask[6]) // period 7 (0-indexed 6)

    // Wide JSP-indented block (>400 chars between var jsm and tbody += " (251)") & inline D103 (251)
    val jspPadding = " ".repeat(480)
    val wideBlockHtml = """
      <html><body><script>
        var sec = parseInt('6');
        var esec = parseInt('8');
        var tbody = "";
        tbody += "</td><td id='h6'>";
        var jsm = "D105";
        $jspPadding
        if (251 != null ) { tbody += " (251),"; }
        var jsm = "C419";
        tbody += "C419 (77),";
        var jsm = "D101 (251)";
        tbody += jsm;
      </script></body></html>
    """.trimIndent()
    val wideRooms = JwxsAcademicParser.parseFreeClassroomsPayload(
      raw = wideBlockHtml,
      startPeriod = 6,
      endPeriod = 6,
      selectedCampusName = "东区",
      selectedBuildingName = "第二公共教学楼",
    )
    assertEquals(3, wideRooms.size)
    assertEquals(251, wideRooms.first { it.classroomName == "D105" }.seatCount)
    assertEquals(77, wideRooms.first { it.classroomName == "C419" }.seatCount)
    assertEquals(251, wideRooms.first { it.classroomName == "D101" }.seatCount)

    // Concatenated JS parentheses & pre-declared seat variable & global `<roomName> (seat)` backfill
    val variantHtml = """
      <html><body><script>
        var sec = parseInt('6');
        var esec = parseInt('8');
        var tbody = "";
        tbody += "</td><td id='h6'>";
        var jsm = "B220";
        tbody += " (" + 180 + "),";
        var zw = "130";
        var jsm = "A107";
        tbody += jsm;
        var jsm = "A417";
        var other = "placeholder";
        var note = "A417 <font color='#ADADAD'>(122)</font>";
      </script></body></html>
    """.trimIndent()
    val variantRooms = JwxsAcademicParser.parseFreeClassroomsPayload(
      raw = variantHtml,
      startPeriod = 6,
      endPeriod = 6,
      selectedCampusName = "东区",
      selectedBuildingName = "第二公共教学楼",
    )
    assertEquals(180, variantRooms.first { it.classroomName == "B220" }.seatCount)
    assertEquals(130, variantRooms.first { it.classroomName == "A107" }.seatCount)
    assertEquals(122, variantRooms.first { it.classroomName == "A417" }.seatCount)
  }

  @Test
  fun jwxsFreeClassroomCacheResolver_prefersSameDay_fallsBackToSameWeekdayWithin14Days_andFiltersPeriods() {
    val a101 = JwxsFreeClassroom(
      campusName = "西区",
      buildingName = "第一公共教学楼",
      classroomName = "A101",
      seatCount = 90,
      freePeriodsMask = "1100110000", // periods 1-2, 5-6
    )
    val b202 = JwxsFreeClassroom(
      campusName = "西区",
      buildingName = "第一公共教学楼",
      classroomName = "B202",
      seatCount = 120,
      freePeriodsMask = "0011110000", // periods 3-6
    )
    val sameDaySnap = JwxsFreeClassroomCacheSnapshot(
      zoneKey = TiangongFreeClassroomZone.FIRST_PUBLIC.key,
      dateIso = "2026-12-25",
      dayOfWeek = 5,
      week = 17,
      fetchedAtEpochMs = 2_000L,
      rooms = listOf(a101, b202),
    )
    val lastWeekSameDaySnap = JwxsFreeClassroomCacheSnapshot(
      zoneKey = TiangongFreeClassroomZone.FIRST_PUBLIC.key,
      dateIso = "2026-12-18",
      dayOfWeek = 5,
      week = 16,
      fetchedAtEpochMs = 1_500L,
      rooms = listOf(a101),
    )
    val otherWeekdaySnap = JwxsFreeClassroomCacheSnapshot(
      zoneKey = TiangongFreeClassroomZone.SECOND_PUBLIC.key,
      dateIso = "2026-12-24",
      dayOfWeek = 4,
      week = 17,
      fetchedAtEpochMs = 1_800L,
      rooms = listOf(b202.copy(campusName = "东区", buildingName = "第二公共教学楼")),
    )
    val staleSameWeekdaySnap = JwxsFreeClassroomCacheSnapshot(
      zoneKey = TiangongFreeClassroomZone.NORTH_CORE.key,
      dateIso = "2026-12-04", // 21 days old (>14 days)
      dayOfWeek = 5,
      week = 14,
      fetchedAtEpochMs = 1_000L,
      rooms = listOf(a101.copy(campusName = "北区", buildingName = "教学B", classroomName = "305B")),
    )

    // 1. Same-day snapshot takes priority and filters accurately by requested periods
    val hitSameDay = JwxsFreeClassroomCacheResolver.resolveForPeriod(
      snapshots = listOf(lastWeekSameDaySnap, sameDaySnap, otherWeekdaySnap),
      zoneKey = TiangongFreeClassroomZone.FIRST_PUBLIC.key,
      todayIso = "2026-12-25",
      todayDayOfWeek = 5,
      startPeriod = 5,
      endPeriod = 6,
    )
    assertNotNull(hitSameDay)
    assertTrue(hitSameDay!!.isSameDay)
    assertEquals(listOf("A101", "B202"), hitSameDay.filteredRooms.map { it.classroomName })

    val hitP34 = JwxsFreeClassroomCacheResolver.resolveForPeriod(
      snapshots = listOf(sameDaySnap),
      zoneKey = TiangongFreeClassroomZone.FIRST_PUBLIC.key,
      todayIso = "2026-12-25",
      todayDayOfWeek = 5,
      startPeriod = 3,
      endPeriod = 4,
    )
    assertNotNull(hitP34)
    assertEquals(listOf("B202"), hitP34!!.filteredRooms.map { it.classroomName })

    // 2. When no same-day snapshot exists, falls back to same weekday within 14 days
    val hitLastWeek = JwxsFreeClassroomCacheResolver.resolveForPeriod(
      snapshots = listOf(lastWeekSameDaySnap, otherWeekdaySnap),
      zoneKey = TiangongFreeClassroomZone.FIRST_PUBLIC.key,
      todayIso = "2026-12-25",
      todayDayOfWeek = 5,
      startPeriod = 1,
      endPeriod = 2,
    )
    assertNotNull(hitLastWeek)
    assertFalse(hitLastWeek!!.isSameDay)
    assertEquals(listOf("A101"), hitLastWeek.filteredRooms.map { it.classroomName })

    // 3. Different weekday or >14-day stale snapshot must NOT be returned
    assertNull(
      JwxsFreeClassroomCacheResolver.resolveForPeriod(
        snapshots = listOf(otherWeekdaySnap),
        zoneKey = TiangongFreeClassroomZone.SECOND_PUBLIC.key,
        todayIso = "2026-12-25",
        todayDayOfWeek = 5,
        startPeriod = 3,
        endPeriod = 4,
      ),
    )
    assertNull(
      JwxsFreeClassroomCacheResolver.resolveForPeriod(
        snapshots = listOf(staleSameWeekdaySnap),
        zoneKey = TiangongFreeClassroomZone.NORTH_CORE.key,
        todayIso = "2026-12-25",
        todayDayOfWeek = 5,
        startPeriod = 1,
        endPeriod = 2,
      ),
    )

    // 4. Upsert replaces same (zoneKey, dayOfWeek) and enforces bounded size
    val merged = JwxsFreeClassroomCacheResolver.upsertBounded(
      existing = listOf(lastWeekSameDaySnap, otherWeekdaySnap),
      incoming = sameDaySnap,
      maxEntries = 2,
    )
    assertEquals(2, merged.size)
    assertEquals("2026-12-25", merged.first().dateIso)
  }

  @Test
  fun gradesDeduplication_mergesPassingAndThisTerm_handlesSubCourseCode_andExcludesUnpublishedFromGpa() {
    // Strictly synthetic fixtures mirroring Tiangong New URP real schemas
    val allPassingJson = """
      {
        "lnList": [{
          "zxjxjhh": "2026-2027-1-1",
          "cjlx": "2026-2027学年秋(两学期)",
          "cjList": [
            {
              "id": {"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"14500099","kch_zj":"14500099","startTime":"20270110"},
              "courseName": "示范必修课A",
              "courseAttributeName": "必修",
              "credit": "2",
              "courseScore": 90.0,
              "cj": "90.0",
              "gradePointScore": 3.85,
              "examTime": "20270110",
              "academicYearCode": "2026-2027",
              "termCode": "1",
              "termName": "秋"
            },
            {
              "id": {"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"12200099","kch_zj":"12200099S02","startTime":"20270110"},
              "courseName": "示范体育课（一）",
              "courseAttributeName": "任选",
              "credit": "1",
              "courseScore": 79.0,
              "cj": "79.0",
              "gradePointScore": 3.25,
              "examTime": "20270110",
              "academicYearCode": "2026-2027",
              "termCode": "1",
              "termName": "秋"
            }
          ]
        }],
        "state": "0"
      }
    """.trimIndent()

    val thisTermJson = """
      [{
        "state": "1",
        "list": [
          {
            "id": {"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"10810099","examtime":"20270110"},
            "courseName": "示范高等数学",
            "coursePropertyName": "必修",
            "courseScore": "",
            "credit": 6.0,
            "gradePoint": 0.0,
            "inputStatusCode": "01",
            "inputStatusExplain": "尚未录入",
            "termCode": "2026-2027",
            "termName": "秋"
          },
          {
            "id": {"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"12200099S02","examtime":"20270110"},
            "courseName": "示范体育课（一）",
            "coursePropertyName": "任选",
            "courseScore": "79",
            "credit": 1.0,
            "gradePoint": 3.25,
            "inputStatusCode": "05",
            "inputStatusExplain": "确定",
            "termCode": "2026-2027",
            "termName": "秋"
          },
          {
            "id": {"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"14500099","examtime":"20270110"},
            "courseName": "示范必修课A",
            "coursePropertyName": "必修",
            "courseScore": "90",
            "credit": 2.0,
            "gradePoint": 3.85,
            "examTypeName": "考试",
            "inputStatusCode": "05",
            "inputStatusExplain": "确定",
            "termCode": "2026-2027",
            "termName": "秋"
          }
        ]
      }]
    """.trimIndent()

    val fromPassing = JwxsAcademicParser.parseGradesPayload(allPassingJson)
    val fromThisTerm = JwxsAcademicParser.parseGradesPayload(thisTermJson)
    val merged = JwxsAcademicAnalyzer.deduplicateAndNormalizeGrades(fromThisTerm + fromPassing)

    // 3 unique courses (2 published + 1 unpublished); zero duplication
    assertEquals(3, merged.size)
    assertEquals(setOf("2026-2027-1-1"), merged.map { it.termCode }.toSet())
    assertEquals(setOf("2026-2027秋"), merged.map { it.displayTermLabel }.toSet())

    val math = merged.first { it.courseName == "示范高等数学" }
    assertFalse(math.hasPublishedScore)
    assertNull(math.gpa)
    assertNull(JwxsAcademicAnalyzer.effectiveGpa(math))
    assertEquals("必修", math.courseProperty)

    val courseA = merged.first { it.courseName == "示范必修课A" }
    assertTrue(courseA.hasPublishedScore)
    assertEquals("90", courseA.scoreText)
    assertEquals("必修", courseA.courseProperty)
    assertEquals("考试", courseA.examType)
    assertEquals("20270110", courseA.examTime)

    val sport = merged.first { it.courseName == "示范体育课（一）" }
    assertEquals("12200099S02", sport.courseCode)
    assertEquals("任选", sport.courseProperty)

    // GPA simulation & trends must ONLY count the 2 published courses (3.0 credits), never unpublished 6.0-credit course
    val sim = JwxsAcademicAnalyzer.simulateGpa(merged)
    assertEquals(2, sim.includedCourses)
    assertEquals(3.0, sim.totalCredits, 0.001)
    assertEquals((2.0 * 3.85 + 1.0 * 3.25) / 3.0, sim.weightedGpa, 0.002)

    val trends = JwxsAcademicAnalyzer.computeTermGpaTrends(merged)
    assertEquals(1, trends.size)
    assertEquals(2, trends[0].courseCount)
    assertEquals(3.0, trends[0].totalCredits, 0.001)

    // Distinct-term retake of the same courseCode must NOT be merged away
    val retakeNextTerm = courseA.copy(id = "retake_2", termCode = "2026-2027-2-1", termName = "2026-2027春", scoreText = "95", scoreNumeric = 95.0, gpa = 4.0)
    val withRetake = JwxsAcademicAnalyzer.deduplicateAndNormalizeGrades(merged + retakeNextTerm)
    assertEquals(4, withRetake.size)

    // Offline self-healing: legacy duplicate rows where one saved termCode="1" and the other saved termCode="2026-2027"
    val legacyCache = listOf(
      JwxsGradeItem("old1", "2026-2027", "秋", "12200099S02", "示范体育课（一）", 1.0, "79", 79.0, 3.25, ""),
      JwxsGradeItem("old2", "1", "秋", "12200099", "示范体育课（一）", 1.0, "79.0", 79.0, 3.25, "任选"),
      JwxsGradeItem("old3", "2026-2027", "秋", "10810099", "示范高等数学", 6.0, "", null, 0.0, ""),
    )
    val healed = JwxsAcademicAnalyzer.deduplicateAndNormalizeGrades(legacyCache)
    assertEquals(2, healed.size)
    val healedSport = healed.first { it.courseName == "示范体育课（一）" }
    assertEquals("2026-2027-1-1", healedSport.termCode)
    assertEquals("任选", healedSport.courseProperty)
    assertNull(healed.first { it.courseName == "示范高等数学" }.gpa)
  }

  @Test
  fun planCompletionZNodes_handlesZeroIdRoot_prefersZsxfAndLabeledCredits_andFiltersKchLeaves() {
    val html = """
      <script>
        var zNodes = [
          {"flagId":"f0","flagType":"001","id":"0","pId":"-1","yxxf":"0.0","zsxf":"69.5","name":"<i class='ace-icon'></i> &nbsp;通识必修课(最低修读学分:69.5,通过学分:3.0,已修课程门数:2,已及格课程门数:2,未及格课程门数:0,必修课未修读:14)"},
          {"flagId":"f1","flagType":"002","id":"1","pId":"0","yxxf":"0.0","zsxf":"19","name":"<i class='ace-icon'></i> &nbsp;思想政治理论课(最低修读学分:19,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0,必修课未修读:14)"},
          {"flagId":"f2","flagType":"002","id":"2","pId":"0","yxxf":"0.0","zsxf":"50.5","name":"<i class='ace-icon'></i> &nbsp;公共必修课(最低修读学分:50.5,通过学分:3.0,已修课程门数:2,已及格课程门数:2,未及格课程门数:0,必修课未修读:23)"},
          {"flagId":"14500099","flagType":"kch","id":"53","pId":"2","yxxf":"","zsxf":"","name":"[14500099]示范必修课A[2学分,2026-2027学年秋](必修,90.0(20270110))"},
          {"flagId":"f3","flagType":"002","id":"3","pId":"-1","yxxf":"0.0","zsxf":"14.5","name":"学科基础课(最低修读学分:14.5,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0)"},
          {"flagId":"f8","flagType":"001","id":"8","pId":"-1","yxxf":"0.0","zsxf":"10","name":"通识选修课(最低修读学分:10,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0)"},
          {"flagId":"f9","flagType":"002","id":"9","pId":"8","yxxf":"0.0","zsxf":"0","name":"文化与哲学(最低修读学分:0,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0)"}
        ];
      </script>
    """.trimIndent()

    val modules = JwxsAcademicParser.parsePlanModulesPayload(html)
    // kch course leaf is excluded; 6 real plan modules remain
    assertEquals(6, modules.size)
    assertFalse(modules.any { it.moduleName.contains("示范必修课A") })

    val generalReq = modules.first { it.id == "0" }
    assertEquals(69.5, generalReq.requiredCredits, 0.001)
    assertEquals(3.0, generalReq.earnedCredits, 0.001)
    assertEquals(2, generalReq.passedCourses)
    assertEquals(2, generalReq.totalCourses)

    // Root resolution must NOT treat pId="0" children as roots when id="0" exists!
    val summary = JwxsAcademicAnalyzer.summarizePlanCredits(modules)
    assertEquals(3, summary.rootModules.size)
    assertEquals(listOf("0", "3", "8"), summary.rootModules.map { it.id })
    assertEquals(94.0, summary.totalRequiredCredits, 0.001) // 69.5 + 14.5 + 10.0
    assertEquals(3.0, summary.totalEarnedCredits, 0.001) // 3.0 only (NOT 6.0!)
    assertEquals(91.0, summary.totalDeficitCredits, 0.001)
  }
}
