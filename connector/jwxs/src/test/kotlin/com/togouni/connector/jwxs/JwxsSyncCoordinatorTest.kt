package com.togouni.connector.jwxs

import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.data.TguPreferencesGateway
import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.security.SecureVault
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.CourseSession
import com.togouni.core.model.GpaSummary
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.JwxsPlanModule
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.WalletSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JwxsSyncCoordinatorTest {

  private class FakeVault : SecureVault {
    val map = LinkedHashMap<String, String>()
    override suspend fun putString(key: String, value: String) { map[key] = value }
    override suspend fun getString(key: String): String? = map[key]
    override suspend fun remove(key: String) { map.remove(key) }
    override suspend fun clearAll() { map.clear() }
  }

  private class FakeStore : CampusHubStore {
    val courses = MutableStateFlow<List<CourseSession>>(emptyList())
    val healthUpdates = mutableListOf<ConnectorHealth>()
    val savedGrades = mutableListOf<JwxsGradeItem>()
    val savedPlans = mutableListOf<JwxsPlanModule>()
    override fun observeCourses(): Flow<List<CourseSession>> = courses
    override fun observeWallet(): Flow<WalletSnapshot?> = MutableStateFlow(null)
    override fun observeUjingDevices(): Flow<List<UjingDevice>> = MutableStateFlow(emptyList())
    override suspend fun getUjingDevicesOnce(): List<UjingDevice> = emptyList()
    override suspend fun saveUjingDevice(device: UjingDevice) = Unit
    override suspend fun deleteUjingDevice(deviceId: String) = Unit
    override fun observeChaoxingCourses(): Flow<List<ChaoxingCourse>> = MutableStateFlow(emptyList())
    override fun observeChaoxingTodos(): Flow<List<ChaoxingTodoItem>> = MutableStateFlow(emptyList())
    override fun observeChaoxingNotices(): Flow<List<ChaoxingNotice>> = MutableStateFlow(emptyList())
    override suspend fun saveChaoxingData(courses: List<ChaoxingCourse>, todos: List<ChaoxingTodoItem>, notices: List<ChaoxingNotice>) = Unit
    override suspend fun saveSchedule(courses: List<CourseSession>, bells: List<BellSlot>) {
      this.courses.value = courses
    }
    override suspend fun saveWallet(snapshot: WalletSnapshot, transactions: List<CardTransaction>) = Unit
    override suspend fun updateHealth(health: ConnectorHealth) { healthUpdates += health }
    override suspend fun saveJwxsGrades(grades: List<JwxsGradeItem>) {
      savedGrades.clear()
      savedGrades.addAll(grades)
    }
    override suspend fun saveJwxsPlanModules(modules: List<JwxsPlanModule>) {
      savedPlans.clear()
      savedPlans.addAll(modules)
    }
  }

  private class FakePrefs : TguPreferencesGateway {
    var prefs = TguAppPreferences()
    var freeClassroomCache: List<com.togouni.core.model.JwxsFreeClassroomCacheSnapshot> = emptyList()
    override suspend fun getCurrent(): TguAppPreferences = prefs
    override suspend fun saveTermMetadata(termCode: String, weekOneMondayIso: String?, totalWeeks: Int, studentId: String?, gpaSummary: GpaSummary?) {
      prefs = prefs.copy(
        termCode = termCode.ifBlank { prefs.termCode },
        weekOneMondayIso = weekOneMondayIso ?: prefs.weekOneMondayIso,
        totalWeeks = totalWeeks,
        jwxsStudentId = studentId ?: prefs.jwxsStudentId,
        gpaSummary = gpaSummary ?: prefs.gpaSummary,
      )
    }
    override suspend fun saveJwxsExams(exams: List<JwxsExamItem>) { prefs = prefs.copy(savedJwxsExams = exams) }
    override suspend fun readJwxsFreeClassroomCache() = freeClassroomCache
    override suspend fun saveJwxsFreeClassroomCache(snapshots: List<com.togouni.core.model.JwxsFreeClassroomCacheSnapshot>) {
      freeClassroomCache = snapshots
    }
    override suspend fun setWxyktAccountId(accountId: String?) = Unit
    override suspend fun saveMonthlyStats(stats: TurnoverStats?) = Unit
    override suspend fun saveElectricityState(state: SavedElectricityState?) = Unit
    override suspend fun setUjingSubjectId(subjectId: Int) = Unit
    override suspend fun setUjingShowerSubjectId(subjectId: Int) = Unit
    override suspend fun saveUjingPreferredStore(storeId: String?, storeName: String?) = Unit
    override suspend fun saveUjingPreferredShowerStore(storeId: String?) = Unit
    override suspend fun saveUjingCachedStores(stores: List<UjingStoreSummary>, fetchedAtMs: Long) = Unit
    override suspend fun saveUjingBalance(balance: UjingBalance?) = Unit
    override suspend fun saveActiveUjingSession(session: UjingActiveSession?) = Unit
    override suspend fun setUjingDeviceAlias(deviceId: String, alias: String?) = Unit
    override suspend fun setChaoxingAccountHint(accountHint: String?) = Unit
  }

  private val sampleScheduleJson = """
    {
      "jcsjbs": [{"jc":"1","kssj":"0820","jssj":"0905"}],
      "dateList": [{
        "selectCourseList": [{
          "id": {"coureNumber":"CS101","coureSequenceNumber":"01","executiveEducationPlanNumber":"2026-2027-2-1"},
          "courseName": "操作系统",
          "attendClassTeacher": "王教授",
          "unit": 3.5,
          "coursePropertiesName": "必修",
          "timeAndPlaceList": [{
            "campusName":"主校区","teachingBuildingName":"二教","classroomName":"B102",
            "classDay":1,"classSessions":1,"continuingSession":2,
            "classWeek":"111111111111111100000000","weekDescription":"1-16周"
          }]
        }]
      }]
    }
  """.trimIndent()

  @Test
  fun examSync_clearsOldExamsOnConfirmedEmptyPage_butPreservesOldExamsOnHttp500() = runTest {
    var examStatus = 500
    var examBody = "server error"
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("ajaxStudentSchedule/callback") -> MockResponse().setResponseCode(200).setBody(sampleScheduleJson)
          path.contains("queryMyProctorFull") -> MockResponse().setResponseCode(200).setBody("""{"status":200,"data":{"dataList":"[]"}}""")
          path.contains("/index") && !path.contains("examPlan") -> MockResponse().setResponseCode(200).setBody("<html>第3周</html>")
          path.contains("academicInfo") -> MockResponse().setResponseCode(200).setBody("[]")
          path.contains("examPlan/index") -> MockResponse().setResponseCode(examStatus).setBody(examBody)
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=valid_sid", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs().apply {
        prefs = prefs.copy(
          savedJwxsExams = listOf(
            JwxsExamItem(
              id = "old_1",
              courseName = "数据结构",
              examName = "上学期期末",
              timeText = "2026-01-10 08:30-10:30",
              place = "一教A101",
            ),
          ),
        )
      }
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      // 1. Exam page 500 -> examsFetched == false -> preserve existing saved exams
      val res500 = coordinator.refreshWithSavedSession().getOrThrow()
      assertEquals(false, res500.examsFetched)
      assertEquals(1, prefs.prefs.savedJwxsExams.size)

      // 2. Exam page 200 with empty table -> examsFetched == true -> clear stale exams from prior semester
      examStatus = 200
      examBody = "<table><tr><th>考试名称</th></tr></table>"
      val resEmpty = coordinator.refreshWithSavedSession().getOrThrow()
      assertEquals(true, resEmpty.examsFetched)
      assertTrue(prefs.prefs.savedJwxsExams.isEmpty())
      assertEquals(1, store.courses.value.size)
      assertEquals(ConnectorStatus.HEALTHY, store.healthUpdates.last().status)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun probeHealth_distinguishesNotConfiguredExpiredDegradedAndHealthy() = runTest {
    var callbackCode = 200
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("ajaxStudentSchedule/callback") ->
            if (callbackCode == 200) MockResponse().setResponseCode(200).setBody("{}")
            else MockResponse().setResponseCode(callbackCode).setBody("err")
          path.contains("examPlan/index") -> MockResponse().setResponseCode(200).setBody("<table></table>")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      assertEquals(CampusConnectorId.JWXS, coordinator.descriptor.id)
      // No session and no studentId/cache -> NOT_CONFIGURED
      assertEquals(ConnectorStatus.NOT_CONFIGURED, coordinator.probeHealth().status)

      // Has saved studentId but no active session -> SESSION_EXPIRED
      prefs.prefs = prefs.prefs.copy(jwxsStudentId = "20230001")
      assertEquals(ConnectorStatus.SESSION_EXPIRED, coordinator.probeHealth().status)

      // Valid session with 0 courses -> still HEALTHY
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=ok_sid", secure = false)
      assertEquals(ConnectorStatus.HEALTHY, coordinator.probeHealth().status)

      // Network 503 with cached courses -> DEGRADED
      store.courses.value = listOf(
        CourseSession("c1", "CS1", "01", "OS", "Prof", "主校区", "二教", "101", 1, 1, 2, "111", "1-3周", 3.0, "必修"),
      )
      callbackCode = 503
      assertEquals(ConnectorStatus.DEGRADED, coordinator.probeHealth().status)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun academicExpansion_syncsGradesPlanFreeClassrooms_andDiagnosticsSanitize() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("allPassingScores/callback") ->
            MockResponse().setBody("""{"lnList":[{"zxjxjhh":"2025-2026-1-1","cjList":[{"courseNumber":"CS101","courseName":"数据结构","credit":"4.0","courseScore":"91","gradePointScore":"4.0","courseAttributeName":"专业必修"}]}]}""")
          path.contains("thisTermScores/data") ->
            MockResponse().setBody("""{"list":[]}""")
          path.contains("planCompletion/index") ->
            MockResponse().setBody("""{"children":[{"id":"m1","name":"专业必修","yxxf":"60","yxxf_tg":"42"}]}""")
          path.contains("freeClassroomQuery/search") ->
            MockResponse().setBody("""{"records":[{"campusName":"主校区","teachingBuildingName":"第一公共教学楼","classroomName":"A201","seatNum":80}]}""")
          else -> MockResponse().setResponseCode(200).setBody("<table><tr><th>课程</th><th>是否已评</th></tr><tr><td>离散数学</td><td>否</td></tr></table>")
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=super_secret_sid_12345", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      // 1. Academic expansion persists grades & plan into store
      val exp = coordinator.syncAcademicExpansion().getOrThrow()
      assertEquals(1, exp.grades.size)
      assertEquals(1, store.savedGrades.size)
      assertEquals(1, store.savedPlans.size)

      // 2. Free classroom lookup
      val rooms = coordinator.queryFreeClassrooms(week = 10, dayOfWeek = 2, startPeriod = 1, endPeriod = 2).getOrThrow()
      assertEquals(1, rooms.size)
      assertEquals("A201", rooms[0].classroomName)

      // 3. Developer diagnostic is strictly sanitized (never leaks JSESSIONID)
      val diag = coordinator.diagnoseAcademicEndpoints().getOrThrow()
      assertTrue(diag.contains("只读脱敏诊断"))
      assertTrue(!diag.contains("super_secret_sid"))

      // 4. Encrypted credential memory save/load/clear
      coordinator.saveRememberedCredentials("20230001", "pass_secret")
      assertEquals("20230001", coordinator.loadRememberedCredentials()?.studentId)
      coordinator.clearRememberedCredentials()
      assertEquals(null, coordinator.loadRememberedCredentials())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun academicExpansion_discoversTokenizedCallbacksZNodesAndFreeClassroom_whenDirectPathsReturn404() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/index" -> MockResponse().setBody(
            """
            <a href="/student/integratedQuery/scoreQuery/allPassingScores/index">全部及格成绩</a>
            <a href="/student/integratedQuery/planCompletion/index">培养方案完成情况</a>
            <a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a>
            """.trimIndent(),
          )
          // Direct un-tokenized callback & legacy search paths return HTTP 404 (real New URP behavior)
          path == "/student/integratedQuery/scoreQuery/allPassingScores/callback" ||
            path == "/student/integratedQuery/scoreQuery/thisTermScores/data" ||
            path == "/student/teachingResources/freeClassroomQuery/search" ->
            MockResponse().setResponseCode(404).setBody("Not Found")
          // Index page reveals dynamic tokenized callback URL
          path == "/student/integratedQuery/scoreQuery/allPassingScores/index" ->
            MockResponse().setBody(
              """<script>var url = "/student/integratedQuery/scoreQuery/p9a7x2m8k1/allPassingScores/callback";</script>""",
            )
          path == "/student/integratedQuery/scoreQuery/p9a7x2m8k1/allPassingScores/callback" ->
            MockResponse().setBody(
              """{"lnList":[{"zxjxjhh":"2025-2026-2-1","cjList":[{"courseNumber":"CS201","courseName":"计算机网络","credit":"3.0","courseScore":"93","gradePointScore":"4.0","courseAttributeName":"专业必修"}]}]}""",
            )
          // Plan completion redirects via getPyfaIndex/<id> and embeds jQuery zTree zNodes
          path == "/student/integratedQuery/planCompletion/index" ->
            MockResponse().setBody("""<script>location.href="/student/integratedQuery/planCompletion/getPyfaIndex/2023CS";</script>""")
          path == "/student/integratedQuery/planCompletion/getPyfaIndex/2023CS" ->
            MockResponse().setBody("""<script>var zNodes = [{id:'p1', pId:'0', name:'专业必修(要求学分:60,已修学分:48)'}];</script>""")
          // Free classroom index exposes <option> mapping, navbar noise & relative JS endpoint
          path == "/student/teachingResources/freeClassroom/index" ->
            MockResponse().setBody(
              """
              <a href="/student/personalManagement/viewingTheListOfTransferStudentsAnnouncement/index">转专业</a>
              <select name="jxlh"><option value="JXL2">第二公共教学楼</option></select>
              <script>$.ajax({ url: "jasInfo", type: "POST" });</script>
              """.trimIndent(),
            )
          path == "/student/teachingResources/freeClassroom/jasInfo" ->
            MockResponse().setBody(
              """{"records":[{"campusName":"西青校区","teachingBuildingName":"第二公共教学楼","classroomName":"B305","seatNum":100,"classroomTypeName":"多媒体"}]}""",
            )
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=tokenized_sid_998877", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      val exp = coordinator.syncAcademicExpansion().getOrThrow()
      assertEquals(1, exp.grades.size)
      assertEquals("计算机网络", exp.grades[0].courseName)
      assertEquals(1, exp.planModules.size)
      assertEquals("专业必修", exp.planModules[0].moduleName)
      assertEquals(48.0, exp.planModules[0].earnedCredits, 0.001)

      val rooms = coordinator.queryFreeClassrooms(
        week = 12,
        dayOfWeek = 3,
        startPeriod = 1,
        endPeriod = 2,
        buildingKeyword = "第二公共教学楼",
      ).getOrThrow()
      assertEquals(1, rooms.size)
      assertEquals("B305", rooms[0].classroomName)

      val diag = coordinator.diagnoseAcademicEndpoints().getOrThrow()
      assertTrue(diag.contains("/student/teachingResources/freeClassroom/index"))
      assertTrue(diag.contains("p9a7x2m8k1/allPassingScores/callback"))
      assertTrue(!diag.contains("tokenized_sid_998877"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun academicExpansion_ignoresAuthenticatedTokenValueAndSubitemNoise_andFreeClassroomFollowsTodaySubview() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/index" -> MockResponse().setBody(
            """
            <a href="/student/integratedQuery/scoreQuery/schemeScores/index">方案成绩</a>
            <a href="/student/integratedQuery/scoreQuery/allPassingScores/index">全部及格成绩</a>
            <a href="/student/integratedQuery/planCompletion/index">方案完成情况</a>
            <a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a>
            """.trimIndent(),
          )
          // Authenticated form containing hidden tokenValue + subitemScore noise must NOT false-expire
          path == "/student/integratedQuery/scoreQuery/allPassingScores/index" ->
            MockResponse().setBody(
              """
              <input type="hidden" name="tokenValue" value="auth_csrf_1234567890abcdef"/>
              <script>
                var s1 = "/student/integratedQuery/scoreQuery/coursePropertyScores/useScoreExtension";
                var s2 = "/student/integratedQuery/scoreQuery/subitemScore/fxcjIndex/";
                $.ajax({ url: "/student/integratedQuery/scoreQuery/6C9zEW221f/allPassingScores/callback" });
              </script>
              """.trimIndent(),
            )
          // Tokenized callback requires POST (returns 405 on GET)
          path == "/student/integratedQuery/scoreQuery/6C9zEW221f/allPassingScores/callback" ->
            if (request.method == "GET") {
              MockResponse().setResponseCode(405)
            } else {
              MockResponse().setBody(
                """{"lnList":[{"zxjxjhh":"2025-2026-1-1","cjList":[{"courseNumber":"EE101","courseName":"电路原理","credit":"4.0","kccj":"90","cjjd":"4.0"}]}]}""",
              )
            }
          // planCompletion MUST run before schemeScores (even though schemeScores appeared earlier in /index)
          path == "/student/integratedQuery/planCompletion/index" ->
            MockResponse().setBody(
              """
              <table>
                <tr><th>序号</th><th>学期学年</th><th>学期要求最低学分</th><th>已修读学分</th><th>已及格门数</th><th>未及格门数</th></tr>
                <tr><td>1</td><td>2025-2026学年第一学期</td><td>26.0</td><td>24.0</td><td>8</td><td>0</td></tr>
              </table>
              <script>var bad = "/student/integratedQuery/planCompletion/notexists";</script>
              """.trimIndent(),
            )
          // Free classroom index points to /today; clean GET /today reveals real form endpoint searchFree
          path == "/student/teachingResources/freeClassroom/index" ->
            MockResponse().setBody("""<script>$.ajax({ url: "/student/teachingResources/freeClassroom/today" });</script>""")
          path == "/student/teachingResources/freeClassroom/today" ->
            if (request.method == "GET") {
              MockResponse().setBody("""<form action="searchFree"><select name="jxlh"><option value="2A">二教</option></select></form>""")
            } else {
              MockResponse().setResponseCode(400)
            }
          path == "/student/teachingResources/freeClassroom/searchFree" -> {
            val bodyStr = request.body.readUtf8()
            // Must omit blank fields like xqh= or zwFrom=
            assertTrue(!bodyStr.contains("xqh=&") && !bodyStr.contains("zwFrom="))
            MockResponse().setBody("""{"records":[{"campusName":"西青","jxlm":"二教","jasm":"A108","skzws":90}]}""")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=valid_sid_4455", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      val exp = coordinator.syncAcademicExpansion().getOrThrow()
      assertEquals(1, exp.grades.size)
      assertEquals("电路原理", exp.grades[0].courseName)
      assertEquals(1, exp.planModules.size)
      assertEquals(26.0, exp.planModules[0].requiredCredits, 0.001)
      assertEquals(24.0, exp.planModules[0].earnedCredits, 0.001)

      val rooms = coordinator.queryFreeClassrooms(week = 8, dayOfWeek = 2, startPeriod = 1, endPeriod = 2, buildingKeyword = "二教").getOrThrow()
      assertEquals(1, rooms.size)
      assertEquals("A108", rooms[0].classroomName)

      val diag = coordinator.diagnoseAcademicEndpoints().getOrThrow()
      assertTrue(diag.contains("6C9zEW221f/allPassingScores/callback"))
      assertTrue(diag.contains("parsedGrades=1"))
      assertTrue(diag.contains("/student/teachingResources/freeClassroom/today"))
      assertTrue(!diag.contains("valid_sid_4455"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun freeClassroom_ignoresDictionaryEndpointsAndFallsBackToPostToday_andGradesFallbackFromEmptyGetToPost() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/index" -> MockResponse().setBody(
            """
            <a href="/student/integratedQuery/scoreQuery/allPassingScores/index">全部及格成绩</a>
            <a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a>
            """.trimIndent(),
          )
          path == "/student/integratedQuery/scoreQuery/allPassingScores/index" ->
            MockResponse().setBody(
              """
              <input type="hidden" name="param" value="p_token"/>
              <script>$.ajax({ url: "/student/integratedQuery/scoreQuery/tok9988/allPassingScores/callback" });</script>
              """.trimIndent(),
            )
          // GET returns HTTP 200 with empty lnList; POST with hidden `param` returns actual grades
          path == "/student/integratedQuery/scoreQuery/tok9988/allPassingScores/callback" ->
            if (request.method == "GET") {
              MockResponse().setBody("""{"lnList":[],"state":"0","zxjxjhh":"2025-2026-2-1"}""")
            } else {
              val body = request.body.readUtf8()
              if (body.contains("param=p_token")) {
                MockResponse().setBody("""{"lnList":[{"zxjxjhh":"2025-2026-1-1","cjList":[{"courseNumber":"CS301","courseName":"软件工程","credit":"3.0","courseScore":"94","gradePointScore":"4.0"}]}],"state":"1"}""")
              } else {
                MockResponse().setBody("""{"lnList":[],"state":"0"}""")
              }
            }
          path == "/student/teachingResources/freeClassroom/index" ->
            MockResponse().setBody("""<script>location.href="/student/teachingResources/freeClassroom/today";</script>""")
          // GET `/today` exposes only campus/building dictionary APIs (must NOT pollute room results or block POST `/today`)
          path == "/student/teachingResources/freeClassroom/today" ->
            if (request.method == "GET") {
              MockResponse().setBody(
                """
                <select name="xqh"></select><select name="jxlh"></select>
                <script>
                  $.get("/student/teachingResources/freeClassroom/queryCodeCampusList");
                  $.get("/student/teachingResources/freeClassroom/queryCodeTeaBuildingList");
                </script>
                """.trimIndent(),
              )
            } else {
              MockResponse().setBody("""{"data":[{"xqm":"西青校区","jxlm":"艺文楼","jasm":"A302","skzws":110}]}""")
            }
          path == "/student/teachingResources/freeClassroom/queryCodeCampusList" ->
            MockResponse().setBody("""[{"xqh":"01","xqm":"西青校区"}]""")
          path == "/student/teachingResources/freeClassroom/queryCodeTeaBuildingList" ->
            MockResponse().setBody("""[{"jxlh":"YW","jxlm":"艺文楼"}]""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=sid_post_fallback", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      val exp = coordinator.syncAcademicExpansion().getOrThrow()
      assertEquals(1, exp.grades.size)
      assertEquals("软件工程", exp.grades[0].courseName)

      val rooms = coordinator.queryFreeClassrooms(week = 10, dayOfWeek = 3, startPeriod = 1, endPeriod = 2, buildingKeyword = "艺文楼").getOrThrow()
      assertEquals(1, rooms.size)
      assertEquals("A302", rooms[0].classroomName)

      val diag = coordinator.diagnoseAcademicEndpoints().getOrThrow()
      assertTrue(diag.contains("lnList[0]"))
      assertTrue(diag.contains("复测 POST HTTP 200"))
      assertTrue(diag.contains("parsedGrades=1"))
      assertTrue(!diag.contains("sid_post_fallback"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun freeClassroom_queriesExactUrpCampusAndBuildingCodes_andHydratesOfficialCatalog() = runTest {
    val server = MockWebServer()
    var lastTodayPath = ""
    var lastTodayBody = ""
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/index" -> MockResponse().setBody(
            """<a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a>""",
          )
          path == "/student/teachingResources/freeClassroom/index" -> MockResponse().setBody(
            """
            <script>
              var xqh = '02';
              var xqList = '[{"campusName":"东区","campusNumber":"02"},{"campusName":"西区","campusNumber":"01"}]';
              var buildings = '[{"01":[{"id":{"campusNumber":"01","teachingBuildingNumber":"51"},"teachingBuildingName":"第一公共教学楼"}]}]';
              location.href = "/student/teachingResources/freeClassroom/today";
            </script>
            """.trimIndent(),
          )
          path.startsWith("/student/teachingResources/freeClassroom/today") -> {
            lastTodayPath = path
            lastTodayBody = request.body.readUtf8()
            MockResponse().setBody(
              """<script>var sec = parseInt('8'); var esec = parseInt('10'); var jsm = "1A204";</script>""",
            )
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=sid_urp_catalog", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      val rooms = coordinator.queryFreeClassrooms(
        week = 16,
        dayOfWeek = 3,
        startPeriod = 8,
        endPeriod = 10,
        campusKeyword = "西区",
        buildingKeyword = "第一公共教学楼",
      ).getOrThrow()

      val todayPayload = "$lastTodayPath?$lastTodayBody"
      assertTrue(todayPayload.contains("xqh=01"))
      assertTrue(todayPayload.contains("jxlh=51"))
      assertTrue(todayPayload.contains("position=01_51"))
      assertEquals(1, rooms.size)
      assertEquals("西区", rooms[0].campusName)
      assertEquals("第一公共教学楼", rooms[0].buildingName)
      assertEquals("1A204", rooms[0].classroomName)
      val catalog = coordinator.getCachedFreeClassroomCatalog()
      assertEquals(2, catalog.size)
      assertEquals("51", catalog.first { it.name == "西区" }.buildings.first().code)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun freeClassroom_afterHoursSecZero_returnsEmptyWithNoticeAndSkipsFallbackProbes() = runTest {
    val server = MockWebServer()
    val requestedPaths = mutableListOf<String>()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        requestedPaths += "${request.method} $path"
        return when {
          path == "/index" -> MockResponse().setBody(
            """<a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a>""",
          )
          path == "/student/teachingResources/freeClassroom/index" -> MockResponse().setBody(
            """
            <script>
              var xqh = '02';
              var xqList = '[{"campusName":"东区","campusNumber":"02"},{"campusName":"西区","campusNumber":"01"}]';
              location.href = "/student/teachingResources/freeClassroom/today";
            </script>
            """.trimIndent(),
          )
          path.startsWith("/student/teachingResources/freeClassroom/today") -> MockResponse().setBody(
            """
            <html><body>
              <input type="hidden" name="xqh" value="02"/>
              <input type="hidden" name="xqm" value="东区"/>
              <script>
                var sec = parseInt('0');
                var esec = parseInt('10');
                $.get("/student/teachingResources/freeClassroom/queryCodeTeaBuildingList");
              </script>
            </body></html>
            """.trimIndent(),
          )
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=sid_after_hours", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      val rooms = coordinator.queryFreeClassrooms(
        week = 16,
        dayOfWeek = 3,
        startPeriod = 9,
        endPeriod = 10,
        campusKeyword = "东区",
      ).getOrThrow()

      assertTrue(rooms.isEmpty())
      assertTrue(coordinator.getLastFreeClassroomNotice().contains("已结束"))
      assertEquals(1, requestedPaths.count { it.contains("/today") })
      assertTrue(requestedPaths.none { it.contains("/search") || it.contains("/query") })
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun freeClassroom_daytimeEmptyBuildingAndEchoedXqhMismatchFallbackToCleanPost() = runTest {
    val server = MockWebServer()
    var postBodies = mutableListOf<String>()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/index" -> MockResponse().setBody(
            """<a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a>""",
          )
          path == "/student/teachingResources/freeClassroom/index" -> MockResponse().setBody(
            """
            <script>
              var xqh = '02';
              var xqList = '[{"campusName":"东区","campusNumber":"02"},{"campusName":"西区","campusNumber":"01"}]';
              var buildings = '[{"01":[{"id":{"campusNumber":"01","teachingBuildingNumber":"51"},"teachingBuildingName":"第一公共教学楼"}],"02":[{"id":{"campusNumber":"02","teachingBuildingNumber":"88"},"teachingBuildingName":"游泳馆"}]}]';
              location.href = "/student/teachingResources/freeClassroom/today";
            </script>
            """.trimIndent(),
          )
          path.startsWith("/student/teachingResources/freeClassroom/today") -> {
            if (request.method == "GET") {
              if (path.contains("jxlh=88")) {
                // Legitimately empty daytime building
                MockResponse().setBody(
                  """
                  <input type="hidden" name="xqh" value="02"/>
                  <input type="hidden" name="jxlh" value="88"/>
                  <script>var sec = parseInt('8'); var esec = parseInt('10');</script>
                  """.trimIndent(),
                )
              } else {
                // Simulates URP ignoring GET xqh=01 and echoing default xqh=02
                MockResponse().setBody(
                  """
                  <input type="hidden" name="xqh" value="02"/>
                  <script>var sec = parseInt('8'); var esec = parseInt('10'); var jsm = "6D325";</script>
                  """.trimIndent(),
                )
              }
            } else {
              val body = request.body.readUtf8()
              postBodies += body
              if (body.contains("xqh=01")) {
                MockResponse().setBody(
                  """
                  <input type="hidden" name="xqh" value="01"/>
                  <script>var sec = parseInt('8'); var esec = parseInt('10'); tbody += "第一公共教学楼"; var jsm = "1B201";</script>
                  """.trimIndent(),
                )
              } else {
                MockResponse().setBody(
                  """
                  <input type="hidden" name="xqh" value="02"/>
                  <input type="hidden" name="jxlh" value="88"/>
                  <script>var sec = parseInt('8'); var esec = parseInt('10');</script>
                  """.trimIndent(),
                )
              }
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=sid_echo_check", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      // 1. Mismatched GET echo (asked for 西区 01, GET echoed 东区 02) triggers clean POST fallback and gets 西区 rooms
      val westRooms = coordinator.queryFreeClassrooms(
        week = 16,
        dayOfWeek = 3,
        startPeriod = 8,
        endPeriod = 10,
        campusKeyword = "西区",
      ).getOrThrow()
      assertEquals(1, westRooms.size)
      assertEquals("西区", westRooms[0].campusName)
      assertEquals("1B201", westRooms[0].classroomName)
      assertTrue(postBodies.any { it.contains("xqh=01") && !it.contains("wSection") })

      // 2. Daytime empty building returns empty list cleanly with friendly notice (no IOException)
      val emptyRooms = coordinator.queryFreeClassrooms(
        week = 16,
        dayOfWeek = 3,
        startPeriod = 8,
        endPeriod = 10,
        campusKeyword = "东区",
        buildingKeyword = "游泳馆",
      ).getOrThrow()
      assertTrue(emptyRooms.isEmpty())
      assertTrue(coordinator.getLastFreeClassroomNotice().contains("游泳馆"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun freeClassroom_campusSnapshotCacheReusesAcrossPeriodsAndBuildingsAndForceRefreshBypasses() = runTest {
    val server = MockWebServer()
    var todayHitCount = 0
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/index" -> MockResponse().setBody(
            """<a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a>""",
          )
          path == "/student/teachingResources/freeClassroom/index" -> MockResponse().setBody(
            """
            <script>
              var xqh = '02';
              var xqList = '[{"campusName":"东区","campusNumber":"02"}]';
              var buildings = '[{"02":[{"id":{"campusNumber":"02","teachingBuildingNumber":"62"},"teachingBuildingName":"第二公共教学楼"},{"id":{"campusNumber":"02","teachingBuildingNumber":"63"},"teachingBuildingName":"教学楼A"}]}]';
              location.href = "/student/teachingResources/freeClassroom/today";
            </script>
            """.trimIndent(),
          )
          path.startsWith("/student/teachingResources/freeClassroom/today") -> {
            todayHitCount++
            MockResponse().setBody(
              """
              <input type="hidden" name="xqh" value="02"/>
              <script>
                var sec = parseInt('5');
                var esec = parseInt('8');
                var tbody = "";
                tbody += "<td>第二公共教学楼</td>";
                var jsm = "6D325"; var skzws = parseInt('120');
                tbody = "";
                tbody += "<td>第二公共教学楼</td>";
                var jsm = "6D325";
                tbody = "";
                tbody += "<td>第二公共教学楼</td>";
                var jsm = "6D325";
                tbody += "<td>教学楼A</td>";
                var jsm = "A101"; var zws = "60";
                tbody = "";
                tbody += "<td>第二公共教学楼</td>";
                var jsm = "6D325";
                tbody += "<td>教学楼A</td>";
                var jsm = "A101";
              </script>
              """.trimIndent(),
            )
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=sid_cache_test", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      // 1st query populates campus snapshot cache (1 hit to /today)
      val p56 = coordinator.queryFreeClassrooms(16, 4, 5, 6, campusKeyword = "东区").getOrThrow()
      assertEquals(1, todayHitCount)
      assertEquals(1, p56.size)
      assertEquals("6D325", p56[0].classroomName)
      assertEquals(120, p56[0].seatCount)

      // 2nd query for different period range (7-8) hits memory snapshot with 0 new /today requests
      val p78 = coordinator.queryFreeClassrooms(16, 4, 7, 8, campusKeyword = "东区").getOrThrow()
      assertEquals(1, todayHitCount)
      assertEquals(2, p78.size)

      // 3rd query for specific building in same campus also hits memory snapshot with 0 new requests
      val bldOnly = coordinator.queryFreeClassrooms(16, 4, 7, 8, campusKeyword = "东区", buildingKeyword = "教学楼A").getOrThrow()
      assertEquals(1, todayHitCount)
      assertEquals(1, bldOnly.size)
      assertEquals("A101", bldOnly[0].classroomName)
      assertEquals(60, bldOnly[0].seatCount)

      // 4th query with forceRefresh = true bypasses cache and hits /today again
      coordinator.queryFreeClassrooms(16, 4, 5, 6, campusKeyword = "东区", forceRefresh = true).getOrThrow()
      assertEquals(2, todayHitCount)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun freeClassroom_rateLimitedStatus203_retriesAndSucceedsWithoutReturningFalseEmpty() = runTest {
    val server = MockWebServer()
    var todayAttempts = 0
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/index" -> MockResponse().setBody(
            """<a href="/student/teachingResources/freeClassroom/index">空闲教室查询</a>""",
          )
          path == "/student/teachingResources/freeClassroom/index" -> MockResponse().setBody(
            """
            <script>
              var xqh = '02';
              var xqList = '[{"campusName":"北区","campusNumber":"03"}]';
              var buildings = '[{"03":[{"id":{"campusNumber":"03","teachingBuildingNumber":"71"},"teachingBuildingName":"教学B"}]}]';
              location.href = "/student/teachingResources/freeClassroom/today";
            </script>
            """.trimIndent(),
          )
          path.startsWith("/student/teachingResources/freeClassroom/today") -> {
            todayAttempts++
            if (todayAttempts == 1) {
              MockResponse().setBody("""{"status":203,"msg":"请勿频繁操作","data":null}""")
            } else {
              MockResponse().setBody(
                """
                <input type="hidden" name="xqh" value="03"/>
                <input type="hidden" name="jxlh" value="71"/>
                <script>
                  var sec = parseInt('8');
                  var esec = parseInt('10');
                  var jsm = "305B";
                  tbody += "305B <font color='#ADADAD' size='2'>"; if (55 != null ) { tbody += "(55)"; }
                </script>
                """.trimIndent(),
              )
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=sid_203_retry", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      val rooms = coordinator.queryFreeClassrooms(
        week = 16,
        dayOfWeek = 4,
        startPeriod = 8,
        endPeriod = 8,
        campusKeyword = "北区",
        buildingKeyword = "教学B",
      ).getOrThrow()

      assertEquals(2, todayAttempts)
      assertEquals(1, rooms.size)
      assertEquals("305B", rooms[0].classroomName)
      assertEquals(55, rooms[0].seatCount)

      // Full-day rooms snapshot can be read from coordinator and persisted into preferences gateway
      val fullDayRooms = coordinator.getLatestTodayFreeClassroomRooms("北区", "教学B")
      assertEquals(1, fullDayRooms.size)
      assertEquals("305B", fullDayRooms[0].classroomName)
      coordinator.upsertFreeClassroomCache(
        com.togouni.core.model.JwxsFreeClassroomCacheSnapshot(
          zoneKey = com.togouni.core.model.TiangongFreeClassroomZone.NORTH_CORE.key,
          dateIso = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString(),
          dayOfWeek = 4,
          week = 16,
          fetchedAtEpochMs = 123_456L,
          rooms = fullDayRooms,
        ),
      )
      val persisted = coordinator.readFreeClassroomCache()
      assertEquals(1, persisted.size)
      assertEquals("305B", persisted[0].rooms[0].classroomName)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun academicExpansion_deduplicatesPassingAndThisTermGrades_andPreservesExactPlanHierarchyCredits() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/index" -> MockResponse().setBody(
            """
            <a href="/student/integratedQuery/scoreQuery/thisTermScores/index">本学期成绩</a>
            <a href="/student/integratedQuery/scoreQuery/allPassingScores/index">全部及格成绩</a>
            <a href="/student/integratedQuery/planCompletion/index">方案完成情况</a>
            """.trimIndent(),
          )
          path == "/student/integratedQuery/scoreQuery/thisTermScores/index" ->
            MockResponse().setBody("""<script>var url = "/student/integratedQuery/scoreQuery/tokT1/thisTermScores/data";</script>""")
          path == "/student/integratedQuery/scoreQuery/allPassingScores/index" ->
            MockResponse().setBody("""<script>var url = "/student/integratedQuery/scoreQuery/tokP1/allPassingScores/callback";</script>""")
          path == "/student/integratedQuery/scoreQuery/tokT1/thisTermScores/data" ->
            MockResponse().setBody(
              """
              [{"state":"1","list":[
                {"id":{"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"10810001","examtime":"20270110"},"courseName":"高等数学示例","coursePropertyName":"必修","courseScore":"","credit":6.0,"gradePoint":0.0,"inputStatusCode":"01","inputStatusExplain":"尚未录入","termCode":"2026-2027","termName":"秋"},
                {"id":{"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"12200001S02","examtime":"20270110"},"courseName":"体育示例（一）","coursePropertyName":"任选","courseScore":"79","credit":1.0,"gradePoint":3.25,"inputStatusCode":"05","inputStatusExplain":"确定","termCode":"2026-2027","termName":"秋"},
                {"id":{"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"14500001","examtime":"20270110"},"courseName":"理论示例","coursePropertyName":"必修","courseScore":"90","credit":2.0,"gradePoint":3.85,"examTypeName":"考试","inputStatusCode":"05","inputStatusExplain":"确定","termCode":"2026-2027","termName":"秋"}
              ]}]
              """.trimIndent(),
            )
          path == "/student/integratedQuery/scoreQuery/tokP1/allPassingScores/callback" ->
            MockResponse().setBody(
              """
              {"lnList":[{"zxjxjhh":"2026-2027-1-1","cjlx":"2026-2027学年秋(两学期)","cjList":[
                {"id":{"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"14500001","kch_zj":"14500001"},"courseName":"理论示例","courseAttributeName":"必修","credit":"2","courseScore":90.0,"cj":"90.0","gradePointScore":3.85,"examTime":"20270110","academicYearCode":"2026-2027","termCode":"1","termName":"秋"},
                {"id":{"executiveEducationPlanNumber":"2026-2027-1-1","courseNumber":"12200001","kch_zj":"12200001S02"},"courseName":"体育示例（一）","courseAttributeName":"任选","credit":"1","courseScore":79.0,"cj":"79.0","gradePointScore":3.25,"examTime":"20270110","academicYearCode":"2026-2027","termCode":"1","termName":"秋"}
              ]}],"state":"0"}
              """.trimIndent(),
            )
          path == "/student/integratedQuery/planCompletion/index" ->
            MockResponse().setBody(
              """
              <script>
                var zNodes = [
                  {"flagType":"001","id":"0","pId":"-1","yxxf":"0.0","zsxf":"69.5","name":"通识必修课(最低修读学分:69.5,通过学分:3.0,已修课程门数:2,已及格课程门数:2,未及格课程门数:0)"},
                  {"flagType":"002","id":"1","pId":"0","yxxf":"0.0","zsxf":"19","name":"思想政治理论课(最低修读学分:19,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0)"},
                  {"flagType":"002","id":"2","pId":"0","yxxf":"0.0","zsxf":"50.5","name":"公共必修课(最低修读学分:50.5,通过学分:3.0,已修课程门数:2,已及格课程门数:2,未及格课程门数:0)"},
                  {"flagType":"kch","id":"53","pId":"2","yxxf":"","zsxf":"","name":"[14500001]理论示例[2学分,2026-2027学年秋](必修,90.0(20270110))"},
                  {"flagType":"002","id":"3","pId":"-1","yxxf":"0.0","zsxf":"14.5","name":"学科基础课(最低修读学分:14.5,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0)"}
                ];
              </script>
              """.trimIndent(),
            )
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      cookies.importRawCookieHeader(server.hostName, "JSESSIONID=sid_dedup_test", secure = false)
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = JwxsClient(OkHttpClient.Builder().cookieJar(cookies).build(), cookies, vault, server.url("/").toString())
      val coordinator = JwxsSyncCoordinator(client, store, prefs)

      val bundle = coordinator.syncAcademicExpansion().getOrThrow()
      assertEquals(3, bundle.grades.size)
      assertEquals(3, store.savedGrades.size)
      assertEquals(1, store.savedGrades.map { it.termCode }.distinct().size)
      assertEquals("2026-2027-1-1", store.savedGrades.first().termCode)
      assertEquals(2, store.savedGrades.count { it.hasPublishedScore })
      assertEquals(1, store.savedGrades.count { !it.hasPublishedScore && it.gpa == null })

      val planSummary = com.togouni.core.model.JwxsAcademicAnalyzer.summarizePlanCredits(store.savedPlans)
      assertEquals(4, store.savedPlans.size)
      assertEquals(2, planSummary.rootModules.size)
      assertEquals(84.0, planSummary.totalRequiredCredits, 0.001)
      assertEquals(3.0, planSummary.totalEarnedCredits, 0.001)
    } finally {
      server.shutdown()
    }
  }
}
