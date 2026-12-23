package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.security.SecureVault
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingTodoItem
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChaoxingDiagnosticClientTest {

  private lateinit var server: MockWebServer
  private lateinit var cookieStore: PersistentCookieStore
  private lateinit var vault: InMemoryDiagVault
  private lateinit var httpClient: OkHttpClient
  private lateinit var diagClient: ChaoxingDiagnosticClient
  private lateinit var baseUrl: String

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
    cookieStore = PersistentCookieStore()
    vault = InMemoryDiagVault()
    httpClient = OkHttpClient.Builder()
      .cookieJar(cookieStore)
      .build()
    baseUrl = server.url("/").toString().trimEnd('/')
    diagClient = ChaoxingDiagnosticClient(
      httpClient = httpClient,
      cookieStore = cookieStore,
      vault = vault,
      iBase = baseUrl,
      passportBase = baseUrl,
      moocApiBase = baseUrl,
      mooc2Base = baseUrl,
      officeBase = baseUrl,
      mobileLearnBase = baseUrl,
    )
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  @Test
  fun diagnoseV16Endpoints_probesAllFiveDomainsWithTodoFallbackAndSanitizesSecrets() = runBlocking {
    val host = server.hostName
    cookieStore.importRawCookieHeader(host, "UID=1234567890; vc3=secret_vc3_token_xyz")
    val recordedMethods = mutableListOf<String>()

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        recordedMethods += request.method.orEmpty()
        val path = request.path.orEmpty()
        return when {
          path == "/base" -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .setBody(
              """
              <html><script>
              var fid = 1234;
              var fidEnc = "abc123456789fid";
              var deptIdEnc = "dept987654321enc";
              var libUrl = "$baseUrl/front/third/apps/seat/index?deptIdEnc=dept987654321enc&uid=2210123456";
              </script></html>
              """.trimIndent(),
            )
          path.startsWith("/base/cacheUserOrg") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody("""{"success":true,"data":[{"fid":1234,"fidEnc":"abc123456789fid","orgName":"测试大学"}]}""")
          path.startsWith("/base/app") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html")
            .setBody("""<html><title>我的应用</title><a href="$baseUrl/front/third/apps/seat/index?deptIdEnc=dept987654321enc">图书馆座位预约</a></html>""")
          path.startsWith("/front/third/apps/seatengine/index") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html")
            .setBody("""<html><title>座位预约</title><script>var api="/data/apps/seatengine/room/list"; var r="/data/apps/seatengine/submit";</script></html>""")
          path.startsWith("/data/apps/seatengine/room/list") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(
              """
              {"success":true,"data":{"seatRoomList":[
                {"id":101,"firstLevelName":"西校区图书馆","secondLevelName":"三层自习室","capacity":120,"deptId":88}
              ]}}
              """.trimIndent(),
            )
          path.startsWith("/data/apps/seatengine/seatgrid/roomid") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody("""{"success":true,"data":{"seatDatas":[{"id":1,"seatNum":"A01","status":0}]}}""")
          path.startsWith("/data/apps/seatengine/getusedseatnums") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody("""{"success":true,"data":["A01"]}""")
          path.startsWith("/front/third/apps/seatengine/select") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html")
            .setBody("""<html><title>选择座位</title><script src="/static/main.js"></script><script>var token="tok_secret_123"; var seatDatas=[]; var u="/data/apps/seatengine/submit"; var c="initNECaptcha";</script></html>""")
          path.startsWith("/static/main.js") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/javascript")
            .setBody("""var a="/data/apps/seatengine/room/seat"; var b="/data/apps/seatengine/getusedtimes"; var p={roomId:1,day:""};""")
          path.startsWith("/data/apps/seatengine/getusedtimes") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody("""{"success":true,"data":{"seatDatas":[{"seatNum":"A01","startTime":"08:00","endTime":"12:00"}]}}""")
          path.startsWith("/data/apps/seatengine/reservelist") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody("""{"success":true,"data":{"reserveList":[]}}""")
          path.startsWith("/mooc-ans/work/phone/task-work") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html")
            .setBody(
              """
              <html><title>作业</title>
              <a href="/mooc2/work/dowork?courseId=666&amp;classId=777&amp;enc=super_secret_enc_value">进入作答</a>
              <script>var u="/mooc-ans/work/phone/doHomeWork";</script>
              </html>
              """.trimIndent(),
            )
          path.startsWith("/mooc2/work/dowork") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html")
            .setBody(
              """
              <html><title>高等数学第一次作业</title>
              <form action="/work/addStudentWorkNew">
                <input type="hidden" name="workAnswerId" value="9988776655">
                <input type="hidden" name="enc" value="super_secret_enc_value">
                <div class="questionLi">Q1 手机 13812345678 邮箱 stu@example.edu.cn</div>
                <div class="questionLi">Q2</div>
              </form>
              <script>UE.getEditor('answer');</script>
              </html>
              """.trimIndent(),
            )
          path.startsWith("/v2/apis/active/student/activelist") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(
              """
              {"result":1,"data":{"activeList":[
                {"id":5001,"activeType":2,"otherId":4,"status":1,"userStatus":1,"attendNum":18,"releaseNum":45,"nameOne":"定位签到"},
                {"id":5002,"activeType":2,"otherId":3,"status":2,"userStatus":1,"attendNum":44,"releaseNum":45,"nameOne":"手势签到"}
              ]}}
              """.trimIndent(),
            )
          path.startsWith("/v2/apis/active/getPPTActiveInfo") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(
              """
              {"result":1,"data":{"otherId":4,"status":1,"userStatus":1,"ifopenAddress":1,"locationRange":150,"locationLatitude":39.0705,"locationLongitude":117.1225,"openPreventCheatFlag":1,"ifphoto":0,"ifNeedVCode":0,"locationText":"涉密楼栋13812345678"}}
              """.trimIndent(),
            )
          path.startsWith("/mooc2-ans/mycourse/studentcourse") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html")
            .setBody("""<html><title>高等数学</title><input type="hidden" id="enc" value="course_enc_secret_123"/><div class="chapter_item" data-chapterid="1">第一章</div><div class="chapter_item" data-chapterid="2">第二章</div><a href="/mooc2-ans/coursedata">资料</a></html>""")
          path.startsWith("/gas/clazz") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(
              """
              {"data":[{"id":777,"course":{"data":[{"id":666,"knowledge":{"data":[
                {"id":1,"name":"第一章 极限","layer":1,"label":"1"},
                {"id":2,"name":"1.1 数列极限","layer":2,"label":"1.1"}
              ]}}]}}]}
              """.trimIndent(),
            )
          path.startsWith("/mooc2-ans/coursedata") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html")
            .setBody("""<html><title>课程资料</title><div class="dataName" data-objectid="obj1">课件.pdf</div></html>""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    // Intentionally pass a course with empty clazzId to verify fallback extraction from todo detailUrl
    val workUrl = "${server.url("/mooc-ans/work/phone/task-work")}?taskrefId=111&courseId=666&classId=777&enc_task=super_secret_enc_value&cpi=999888777"
    val result = diagClient.diagnoseV16Endpoints(
      courses = listOf(ChaoxingCourse(courseId = "666", clazzId = "", cpi = "", courseName = "高等数学")),
      todos = listOf(
        ChaoxingTodoItem(
          id = "t1",
          courseId = "666",
          courseName = "高等数学",
          title = "第一次作业",
          statusLabel = "待做",
          isCompleted = false,
          isOverdue = false,
          detailUrl = workUrl,
        ),
      ),
    )

    assertTrue(result.isSuccess)
    val report = result.getOrThrow()
    // Strictly read-only: every single HTTP request must be GET
    assertTrue(recordedMethods.isNotEmpty())
    assertTrue(recordedMethods.all { it == "GET" })
    // Structural assertions for all 5 domains
    assertTrue(report, report.contains("(R7)"))
    assertTrue(report, report.contains("resolvedTargets=1"))
    assertTrue(report, report.contains("fid=1234"))
    assertTrue(report, report.contains("rooms=1"))
    assertTrue(report, report.contains("选座详情页 /seatengine/select"))
    assertTrue(report, report.contains("选座脚本 main.js"))
    assertTrue(report, report.contains("/data/apps/seatengine/room/seat"))
    assertTrue(report, report.contains("kw=[seatDatas]"))
    assertTrue(report, report.contains("hasCaptcha=true"))
    assertTrue(report, report.contains("座位布局 /seatengine/seatgrid(day)"))
    assertTrue(report, report.contains("已占座位 /seatengine/getusedseatnums"))
    assertTrue(report, report.contains("已占时段 /seatengine/getusedtimes"))
    assertTrue(report, report.contains("qBlocks=2"))
    assertTrue(report, report.contains("ueditor=true"))
    assertTrue(report, report.contains("total=2"))
    assertTrue(report, report.contains("userStatus={1=2}"))
    assertTrue(report, report.contains("signSamples=["))
    assertTrue(report, report.contains("签到配置 /getPPTActiveInfo"))
    assertTrue(report, report.contains("ifopenAddress=1"))
    assertTrue(report, report.contains("openPreventCheatFlag=1"))
    assertTrue(report, report.contains("hasLocLatLng=Y"))
    assertTrue(report, report.contains("hasLocText=Y"))
    assertFalse(report, report.contains("39.0705"))
    assertFalse(report, report.contains("117.1225"))
    assertTrue(report, report.contains("hasEnc=true"))
    assertTrue(report, report.contains("chapters=2"))
    assertTrue(report, report.contains("dataItems=1"))
    // Strict sanitization: no secrets/PII may appear in report
    assertFalse(report, report.contains("tok_secret_123"))
    assertFalse(report, report.contains("secret_vc3_token_xyz"))
    assertFalse(report, report.contains("super_secret_enc_value"))
    assertFalse(report, report.contains("dept987654321enc"))
    assertFalse(report, report.contains("course_enc_secret_123"))
    assertFalse(report, report.contains("13812345678"))
    assertFalse(report, report.contains("stu@example.edu.cn"))
    assertFalse(report, report.contains("2210123456"))
  }

  @Test
  fun diagnoseV16Endpoints_withoutSessionReturnsFriendlyHintAndDoesNotCrash() = runBlocking {
    val result = diagClient.diagnoseV16Endpoints(emptyList(), emptyList())
    assertTrue(result.isSuccess)
    val report = result.getOrThrow()
    assertTrue(report.contains("sessionCookies=missing"))
    assertTrue(server.requestCount == 0)
  }

  @Test
  fun sanitizeDiagnostic_redactsCookiesQueriesPhonesEmailsAndLongIds() {
    val raw = "UID=9988776655; vc3=tok_abc&enc=deadbeef123&phone=13900139000 mail=test.user@example.com id=2026123456"
    val clean = ChaoxingDiagnosticClient.sanitizeDiagnostic(raw)
    assertFalse(clean.contains("9988776655"))
    assertFalse(clean.contains("tok_abc"))
    assertFalse(clean.contains("deadbeef123"))
    assertFalse(clean.contains("13900139000"))
    assertFalse(clean.contains("test.user@example.com"))
    assertFalse(clean.contains("2026123456"))
    assertTrue(clean.contains("<redacted>"))
    assertTrue(clean.contains("<phone>"))
    assertTrue(clean.contains("<email>"))
    assertTrue(clean.contains("<id>"))
  }

  private class InMemoryDiagVault : SecureVault {
    private val map = LinkedHashMap<String, String>()
    override suspend fun putString(key: String, value: String) {
      map[key] = value
    }

    override suspend fun getString(key: String): String? = map[key]
    override suspend fun remove(key: String) {
      map.remove(key)
    }

    override suspend fun clearAll() {
      map.clear()
    }
  }
}
