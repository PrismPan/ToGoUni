package com.togouni.connector.jwxs

import com.togouni.core.data.network.JwxsHttpsRedirectInterceptor
import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.security.SecureVault
import com.togouni.core.model.protocol.UrpPasswordHasher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JwxsClientTest {

  private class InMemoryVault : SecureVault {
    val map = LinkedHashMap<String, String>()
    override suspend fun putString(key: String, value: String) { map[key] = value }
    override suspend fun getString(key: String): String? = map[key]
    override suspend fun remove(key: String) { map.remove(key) }
    override suspend fun clearAll() { map.clear() }
  }

  @Test
  fun loginAndFetchSchedule_fullEndToEndFlowOverMockServer() = runTest {
    val server = MockWebServer()
    // 1. GET /img/captcha.jpg FIRST (establishes session cookie before reading CSRF token)
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Set-Cookie", "student.urpSoft.cn=session_urp_123; Path=/; HttpOnly")
        .setBody(Buffer().write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02))),
    )
    // 2. GET /login SECOND
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""<form><input type="hidden" name="tokenValue" value="0123456789abcdef0123456789abcdef"/></form>"""),
    )
    // 3. POST /j_spring_security_check -> 302 /index
    server.enqueue(
      MockResponse()
        .setResponseCode(302)
        .addHeader("Location", "/index"),
    )
    // 4. GET /index
    server.enqueue(MockResponse().setResponseCode(200).setBody("<title>URP高校教学管理与服务平台</title>"))
    // 5. GET ajaxStudentSchedule/callback (also rotates route cookie to verify vault persistence)
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Set-Cookie", "route=node_b; Path=/")
        .setBody(
          """
          {
            "jcsjbs": [{"jc":"1","kssj":"0820","jssj":"0905"}],
            "dateList": [{
              "selectCourseList": [{
                "id": {"coureNumber":"CS101","coureSequenceNumber":"01","executiveEducationPlanNumber":"2026-2027-1-1"},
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
          """.trimIndent(),
        ),
    )
    // 6. POST /main/queryMyProctorFull
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"status":200,"data":{"dataList":"[{\"id\":\"CS101_01\",\"start\":\"2026-08-31 08:20\",\"end\":\"2026-08-31 10:00\",\"title\":\"操作系统\"}]"}}""",
      ),
    )
    // 7. POST /main/academicInfo
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """[{"gpaName":"4分制平均学分绩点","gpa":3.82,"courseNum":20,"coursePas":20,"zxjxjhh":"2026-2027-1-1"}]""",
      ),
    )
    // 8. GET /student/examinationManagement/examPlan/index
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """
        <table>
          <tr><th>考试名称</th><th>课程名称</th><th>考试时间</th><th>考场</th><th>座位号</th></tr>
          <tr><td>期末考试</td><td>操作系统</td><td>2026-12-28 08:30-10:30</td><td>二教B102</td><td>18</td></tr>
        </table>
        """.trimIndent(),
      ),
    )

    server.start()
    try {
      val vault = InMemoryVault()
      val cookieStore = PersistentCookieStore()
      val http = OkHttpClient.Builder()
        .cookieJar(cookieStore)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(JwxsHttpsRedirectInterceptor(upgradeToHttps = false))
        .build()
      val client = JwxsClient(http, cookieStore, vault = vault, baseUrl = server.url("").toString())

      val challenge = client.prepareLogin().getOrThrow()
      assertEquals("0123456789abcdef0123456789abcdef", challenge.tokenValue)
      assertEquals(4, challenge.captchaBytes.size)

      client.login("20260001", "MySecret", "ab12", challenge.tokenValue).getOrThrow()

      val bundle = client.fetchCurrentTermBundle().getOrThrow()
      assertEquals("2026-2027-1-1", bundle.schedule.termCode)
      assertEquals("2026-08-31", bundle.schedule.weekOneMondayIso)
      assertEquals(1, bundle.schedule.sessions.size)
      assertEquals("操作系统", bundle.schedule.sessions.first().courseName)
      assertEquals(3.82, bundle.gpa!!.gpa, 0.001)
      assertEquals(1, bundle.exams.size)
      assertEquals("操作系统", bundle.exams.first().courseName)
      assertEquals("二教B102", bundle.exams.first().place)
      assertEquals("18", bundle.exams.first().seat)
      assertNotNull(bundle.exams.first().startEpochMs)

      // Rotated route cookie must be persisted back to vault after fetchCurrentTermBundle.
      assertTrue(vault.map.values.any { it.contains("node_b") })

      // Verify captcha-first login order, hashed j_password, and proctor refresh flag.
      val firstReq = server.takeRequest()
      assertTrue(firstReq.path!!.startsWith("/img/captcha.jpg"))
      val secondReq = server.takeRequest()
      assertEquals("/login", secondReq.path)
      val loginReq = server.takeRequest()
      val formBody = java.net.URLDecoder.decode(loginReq.body.readUtf8(), "UTF-8")
      assertTrue(formBody.contains("j_password=${UrpPasswordHasher.hash("MySecret")}"))
      assertTrue(!formBody.contains("MySecret"))
      server.takeRequest() // GET /index
      server.takeRequest() // GET callback
      val proctorReq = server.takeRequest()
      assertEquals("flag=refresh", proctorReq.body.readUtf8())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun fetchCurrentTermBundle_distinguishesGatewayHtmlFromSessionExpiry() = runTest {
    val server = MockWebServer()
    // 1. Transient 502 HTML from gateway must NOT falsely throw JwxsSessionExpiredException
    server.enqueue(MockResponse().setResponseCode(502).setBody("<html><body>502 Bad Gateway</body></html>"))
    // 2. Actual redirect to /login MUST throw JwxsSessionExpiredException
    server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
    server.enqueue(MockResponse().setResponseCode(200).setBody("<form action='/j_spring_security_check'></form>"))
    server.start()
    try {
      val store = PersistentCookieStore()
      val http = OkHttpClient.Builder()
        .cookieJar(store)
        .followRedirects(false)
        .addInterceptor(JwxsHttpsRedirectInterceptor(upgradeToHttps = false))
        .build()
      val client = JwxsClient(http, store, baseUrl = server.url("").toString())

      val transientErr = client.fetchCurrentTermBundle().exceptionOrNull()
      assertNotNull(transientErr)
      assertFalse(transientErr is JwxsSessionExpiredException)

      val expiredErr = client.fetchCurrentTermBundle().exceptionOrNull()
      assertTrue(expiredErr is JwxsSessionExpiredException)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun login_detectsBadCaptchaRedirect() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(302)
        .addHeader("Location", "/login?errorCode=badCaptcha"),
    )
    server.enqueue(MockResponse().setResponseCode(200).setBody("<form action='/j_spring_security_check'>验证码错误</form>"))
    server.start()
    try {
      val store = PersistentCookieStore()
      val http = OkHttpClient.Builder()
        .cookieJar(store)
        .followRedirects(false)
        .addInterceptor(JwxsHttpsRedirectInterceptor(upgradeToHttps = false))
        .build()
      val client = JwxsClient(http, store, baseUrl = server.url("").toString())

      val res = client.login("20260001", "pw", "0000", "tok")
      assertTrue(res.isFailure)
      assertTrue(res.exceptionOrNull()!!.message!!.contains("验证码错误"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun login_autoCapturesCookieHeaderAndPreservesStashedSessionOnAbort() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Set-Cookie", "JSESSIONID=new_auto_cookie_987654; Path=/; HttpOnly")
        .setBody(Buffer().write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""<form><input type="hidden" name="tokenValue" value="abcdef0123456789abcdef0123456789"/></form>"""),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(302)
        .addHeader("Location", "/index"),
    )
    server.enqueue(MockResponse().setResponseCode(200).setBody("<title>URP</title>"))
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Set-Cookie", "JSESSIONID=temp_aborted_0000; Path=/; HttpOnly")
        .setBody(Buffer().write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""<form><input type="hidden" name="tokenValue" value="11111111111111111111111111111111"/></form>"""),
    )
    server.start()
    try {
      val vault = InMemoryVault()
      val store = PersistentCookieStore()
      val http = OkHttpClient.Builder()
        .cookieJar(store)
        .followRedirects(false)
        .addInterceptor(JwxsHttpsRedirectInterceptor(upgradeToHttps = false))
        .build()
      val client = JwxsClient(http, store, vault = vault, baseUrl = server.url("").toString())

      val ch1 = client.prepareLogin().getOrThrow()
      client.login("20260001", "pw", "ab12", ch1.tokenValue).getOrThrow()

      val exported = client.exportSavedCookieHeader()
      assertTrue(exported.contains("JSESSIONID=new_auto_cookie_987654"))
      val masked = JwxsClient.maskCookieHeader(exported)
      assertTrue(masked.contains("JSESSIONID=new_****7654"))
      assertFalse(masked.contains("new_auto_cookie_987654"))

      client.prepareLogin().getOrThrow()
      client.restoreStashedSessionIfAborted()
      val restored = client.exportSavedCookieHeader()
      assertTrue(restored.contains("JSESSIONID=new_auto_cookie_987654"))
      assertFalse(restored.contains("temp_aborted_0000"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun fetchCurrentTermBundle_supportsTimelineHtmlDynamicDetailCallbackAnd404MenuDiscovery() = runTest {
    val scheduleJson = """{"jcsjbs":[{"jc":"1","kssj":"0820","jssj":"0905"}],"dateList":[{"selectCourseList":[]}]}"""

    // Case 1: New URP Ace Admin timeline HTML (no <table>)
    run {
      val server = MockWebServer()
      server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
        override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
          val p = request.path.orEmpty()
          return when {
            p.contains("ajaxStudentSchedule/callback") -> MockResponse().setBody(scheduleJson)
            p.contains("queryMyProctorFull") -> MockResponse().setBody("""{"status":200,"data":{"dataList":"[]"}}""")
            p.contains("academicInfo") -> MockResponse().setBody("[]")
            p.contains("examPlan/index") -> MockResponse().setBody(
              """
              <div class="timeline-item">
                <div class="timeline-info">20270111</div>
                <div class="widget-box">
                  <div class="widget-header"><h5>(10811156-02) 高等数学C(理三1)</h5></div>
                  <div class="widget-body"><div class="widget-main">
                    考试名称：期末集中考试<br/>
                    考试时间：20周 2027-01-11 星期一 10:30-12:10<br/>
                    地点：东区 第二公共教学楼 A717
                  </div></div>
                </div>
              </div>
              """.trimIndent(),
            )
            p == "/index" -> MockResponse().setBody("<html>第17周</html>")
            else -> MockResponse().setResponseCode(404)
          }
        }
      }
      server.start()
      try {
        val store = PersistentCookieStore()
        val http = OkHttpClient.Builder().cookieJar(store).build()
        val client = JwxsClient(http, store, baseUrl = server.url("").toString())
        val bundle = client.fetchCurrentTermBundle().getOrThrow()
        assertTrue(bundle.examsFetched)
        assertEquals(1, bundle.exams.size)
        assertEquals("高等数学C(理三1)", bundle.exams.first().courseName)
        assertEquals("东区 第二公共教学楼 A717", bundle.exams.first().place)
      } finally {
        server.shutdown()
      }
    }

    // Case 2: Empty shell page with dynamic /examPlan/detail AJAX JSON callback
    run {
      val server = MockWebServer()
      server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
        override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
          val p = request.path.orEmpty()
          return when {
            p.contains("ajaxStudentSchedule/callback") -> MockResponse().setBody(scheduleJson)
            p.contains("queryMyProctorFull") -> MockResponse().setBody("""{"status":200,"data":{"dataList":"[]"}}""")
            p.contains("academicInfo") -> MockResponse().setBody("[]")
            p.contains("examPlan/index") -> MockResponse().setBody(
              """<html><body><div id="cal"></div><script>$.ajax({url: "/student/examinationManagement/examPlan/detail"});</script></body></html>""",
            )
            p.startsWith("/student/examinationManagement/examPlan/detail") -> MockResponse().setBody(
              """[{"title":"(10721813-38) 大学英语一级 (A)","start":"2027-01-12 10:30","end":"2027-01-12 12:10","examName":"期末集中考试","place":"东区 第二公共教学楼 A307"}]""",
            )
            p == "/index" -> MockResponse().setBody("<html>第17周</html>")
            else -> MockResponse().setResponseCode(404)
          }
        }
      }
      server.start()
      try {
        val store = PersistentCookieStore()
        val http = OkHttpClient.Builder().cookieJar(store).build()
        val client = JwxsClient(http, store, baseUrl = server.url("").toString())
        val bundle = client.fetchCurrentTermBundle().getOrThrow()
        assertTrue(bundle.examsFetched)
        assertEquals(1, bundle.exams.size)
        assertEquals("大学英语一级 (A)", bundle.exams.first().courseName)
        assertEquals("东区 第二公共教学楼 A307", bundle.exams.first().place)
      } finally {
        server.shutdown()
      }
    }

    // Case 3: Default /examPlan/index returns 404 -> discovers real route from /index menu
    run {
      val server = MockWebServer()
      server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
        override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
          val p = request.path.orEmpty()
          return when {
            p.contains("ajaxStudentSchedule/callback") -> MockResponse().setBody(scheduleJson)
            p.contains("queryMyProctorFull") -> MockResponse().setBody("""{"status":200,"data":{"dataList":"[]"}}""")
            p.contains("academicInfo") -> MockResponse().setBody("[]")
            p.contains("examPlan/index") -> MockResponse().setResponseCode(404)
            p == "/index" -> MockResponse().setBody(
              """<html><body>第17周<a href="/student/examinationManagement/examArrange/index">考试安排</a></body></html>""",
            )
            p.contains("examArrange/index") -> MockResponse().setBody(
              """
              <div class="widget-box">
                <div class="widget-header"><h5>(10811156-02) 高等数学C(理三1)</h5></div>
                <div class="widget-body">考试时间：2027-01-11 10:30-12:10<br/>地点：二教A717</div>
              </div>
              """.trimIndent(),
            )
            else -> MockResponse().setResponseCode(404)
          }
        }
      }
      server.start()
      try {
        val store = PersistentCookieStore()
        val http = OkHttpClient.Builder().cookieJar(store).build()
        val client = JwxsClient(http, store, baseUrl = server.url("").toString())
        val bundle = client.fetchCurrentTermBundle().getOrThrow()
        assertTrue(bundle.examsFetched)
        assertEquals(1, bundle.exams.size)
        assertEquals("高等数学C(理三1)", bundle.exams.first().courseName)
      } finally {
        server.shutdown()
      }
    }

    // Case 4: 200 AJAX shell whose dynamic callbacks ALL fail (500) -> examsFetched == false (never wipes cache!)
    run {
      val server = MockWebServer()
      server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
        override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
          val p = request.path.orEmpty()
          return when {
            p.contains("ajaxStudentSchedule/callback") -> MockResponse().setBody(scheduleJson)
            p.contains("queryMyProctorFull") -> MockResponse().setBody("""{"status":200,"data":{"dataList":"[]"}}""")
            p.contains("academicInfo") -> MockResponse().setBody("[]")
            p.contains("examPlan/index") -> MockResponse().setBody(
              """<html><body><script>$.ajax({url: "/student/examinationManagement/examPlan/detail"});</script></body></html>""",
            )
            p.startsWith("/student/examinationManagement/examPlan/detail") -> MockResponse().setResponseCode(500)
            p == "/index" -> MockResponse().setBody("<html>第17周</html>")
            else -> MockResponse().setResponseCode(404)
          }
        }
      }
      server.start()
      try {
        val store = PersistentCookieStore()
        val http = OkHttpClient.Builder().cookieJar(store).build()
        val client = JwxsClient(http, store, baseUrl = server.url("").toString())
        val bundle = client.fetchCurrentTermBundle().getOrThrow()
        assertFalse(bundle.examsFetched)
        assertTrue(bundle.exams.isEmpty())
      } finally {
        server.shutdown()
      }
    }
  }
}
