package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingTodoItem
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class ChaoxingClientTest {

  private class InMemorySecureVault : SecureVault {
    private val map = ConcurrentHashMap<String, String>()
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

  private fun decryptLoginField(cipherBase64: String): String {
    val keyBytes = "u2oh6Vu^HWe4_AES".toByteArray(StandardCharsets.UTF_8)
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(keyBytes))
    return String(cipher.doFinal(Base64.getDecoder().decode(cipherBase64)), StandardCharsets.UTF_8)
  }

  @Test
  fun crypto_encryptLoginField_isDeterministicStandardAesCbc() {
    val first = ChaoxingCrypto.encryptLoginField("13800138000")
    val second = ChaoxingCrypto.encryptLoginField("13800138000")
    assertEquals(first, second)
    assertNotEquals("13800138000", first)
    assertEquals("13800138000", decryptLoginField(first))

    val complexPwd = "Tgu@2026#学习通!"
    val encryptedPwd = ChaoxingCrypto.encryptLoginField(complexPwd)
    assertEquals(complexPwd, decryptLoginField(encryptedPwd))
    assertEquals(24, ChaoxingCrypto.encryptLoginField("").length)
  }

  @Test
  fun loginWithPassword_successPersistsCookiesAndSubmitsEncryptedForm() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json;charset=UTF-8")
        .addHeader("Set-Cookie", "UID=20268888; Path=/")
        .addHeader("Set-Cookie", "vc3=mock_vc3_token_xyz; Path=/")
        .setBody("""{"status":true,"url":"https://i.chaoxing.com"}"""),
    )
    server.start()
    try {
      val vault = InMemorySecureVault()
      val cookieStore = PersistentCookieStore()
      val http = OkHttpClient.Builder().cookieJar(cookieStore).build()
      val base = server.url("").toString()
      val client = ChaoxingClient(http, cookieStore, vault, passportBase = base)

      val result = client.loginWithPassword("13800138000", "SecretPass!2026")
      assertTrue(result.isSuccess)
      assertTrue(client.hasSavedSession())
      assertNotNull(vault.getString(VaultKeys.CHAOXING_COOKIE_STORE))

      // Verify form body contains AES-encrypted credentials and never plaintext.
      val recorded = server.takeRequest()
      assertEquals("/fanyalogin", recorded.path)
      val decodedBody = URLDecoder.decode(recorded.body.readUtf8(), StandardCharsets.UTF_8.name())
      assertTrue(decodedBody.contains("fid=-1"))
      assertTrue(decodedBody.contains("t=true"))
      assertTrue(decodedBody.contains("forbidotherlogin=0"))
      assertTrue(decodedBody.contains("uname=${ChaoxingCrypto.encryptLoginField("13800138000")}"))
      assertTrue(decodedBody.contains("password=${ChaoxingCrypto.encryptLoginField("SecretPass!2026")}"))
      assertFalse(decodedBody.contains("13800138000"))
      assertFalse(decodedBody.contains("SecretPass!2026"))

      // Verify session restores cleanly into a fresh cookie store and clears on logout.
      val freshStore = PersistentCookieStore()
      val restoredClient = ChaoxingClient(http, freshStore, vault, passportBase = base)
      assertTrue(restoredClient.restoreSession())
      assertTrue(freshStore.hasCookie("UID"))
      assertTrue(freshStore.hasCookie("vc3"))

      restoredClient.logout()
      assertFalse(restoredClient.hasSavedSession())
      assertNull(vault.getString(VaultKeys.CHAOXING_COOKIE_STORE))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun loginWithPassword_htmlSecurityChallengeThrowsClearException() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "text/html;charset=UTF-8")
        .setBody("<!DOCTYPE html><html><body><div>请完成滑动安全验证</div></body></html>"),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody("""{"status":false,"msg2":"触发风控安全验证，请使用网页验证"}"""),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody("""{"status":false,"msg2":"用户名或密码错误"}"""),
    )
    server.start()
    try {
      val vault = InMemorySecureVault()
      val cookieStore = PersistentCookieStore()
      val http = OkHttpClient.Builder().cookieJar(cookieStore).build()
      val client = ChaoxingClient(http, cookieStore, vault, passportBase = server.url("").toString())

      val htmlRes = client.loginWithPassword("13800138000", "pwd")
      assertTrue(htmlRes.isFailure)
      val htmlErr = htmlRes.exceptionOrNull()
      assertTrue(htmlErr is ChaoxingSecurityChallengeException)
      assertEquals("学习通触发安全验证，请使用网页登录方式", htmlErr?.message)

      val jsonChallengeRes = client.loginWithPassword("13800138000", "pwd")
      assertTrue(jsonChallengeRes.exceptionOrNull() is ChaoxingSecurityChallengeException)

      val badPwdRes = client.loginWithPassword("13800138000", "wrong")
      assertTrue(badPwdRes.exceptionOrNull() is ChaoxingAuthException)
      assertEquals("用户名或密码错误", badPwdRes.exceptionOrNull()?.message)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun importWebLoginCookies_sharesAcrossChaoxingSubdomainsAndFetchesCourses() = runTest {
    val vault = InMemorySecureVault()
    val cookieStore = PersistentCookieStore()
    val http = OkHttpClient.Builder().cookieJar(cookieStore).build()
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody(
          """
          {
            "result": 1,
            "channelList": [
              {
                "cpi": 900100,
                "key": 55001,
                "cataName": "课程",
                "content": {
                  "id": 55001,
                  "state": 0,
                  "course": {
                    "data": [
                      {
                        "id": 230001,
                        "name": "操作系统原理",
                        "teacherfactor": "王教授",
                        "state": 0
                      }
                    ]
                  }
                }
              },
              {
                "cpi": 900100,
                "key": 55002,
                "content": {
                  "id": 55002,
                  "state": 1,
                  "course": {
                    "data": [{"id": 230002, "name": "已结课课程", "teacherfactor": "李老师"}]
                  }
                }
              },
              {
                "cpi": 900100,
                "content": {
                  "id": 55003,
                  "isHidden": true,
                  "course": {
                    "data": [{"id": 230003, "name": "隐藏课程", "teacherfactor": "赵老师"}]
                  }
                }
              },
              {
                "cpi": 900100,
                "cataName": "文件夹",
                "content": {"id": 55004}
              },
              {
                "cpi": 900100,
                "content": {
                  "id": 55005,
                  "course": {
                    "data": [
                      {"courseId": 230005, "name": "  ", "teacherfactor": "空名"},
                      {"courseId": 230006, "name": "计算机网络 &amp; 安全", "teacherfactor": "陈老师"}
                    ]
                  }
                }
              }
            ]
          }
          """.trimIndent(),
        ),
    )
    server.start()
    try {
      val client = ChaoxingClient(http, cookieStore, vault, moocApiBase = server.url("").toString())

      // Rejects missing auth cookies.
      assertFalse(client.importWebLoginCookies("foo=bar; path=/"))
      assertFalse(client.hasSavedSession())

      // Accepts valid WebView cookie header and shares across HTTPS Chaoxing subdomains only.
      assertTrue(client.importWebLoginCookies("UID=123456; vc3=web_vc3_val; fid=1024"))
      assertTrue(client.hasSavedSession())
      assertNotNull(vault.getString(VaultKeys.CHAOXING_COOKIE_STORE))

      val moocApiCookies = cookieStore.loadForRequest("https://mooc1-api.chaoxing.com/mycourse/backclazzdata".toHttpUrl())
      val moocCookies = cookieStore.loadForRequest("https://mooc1.chaoxing.com/mooc2/work/list".toHttpUrl())
      val noticeCookies = cookieStore.loadForRequest("https://notice.chaoxing.com/pc/notice/getNoticeList".toHttpUrl())
      val insecureCookies = cookieStore.loadForRequest("http://mooc1.chaoxing.com/mooc2/work/list".toHttpUrl())

      assertTrue(moocApiCookies.any { it.name == "UID" && it.value == "123456" })
      assertTrue(moocCookies.any { it.name == "vc3" && it.value == "web_vc3_val" })
      assertTrue(noticeCookies.any { it.name == "UID" })
      assertTrue(insecureCookies.isEmpty())

      val courses = client.fetchCourses()
      assertEquals(2, courses.size)
      assertEquals(
        ChaoxingCourse("230001", "55001", "900100", "操作系统原理", "王教授"),
        courses[0],
      )
      assertEquals(
        ChaoxingCourse("230006", "55005", "900100", "计算机网络 & 安全", "陈老师"),
        courses[1],
      )
      assertEquals(
        "/mycourse/backclazzdata?view=json&getTchClazzType=1&mcode=",
        server.takeRequest().path,
      )
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun parseWorkListHtml_supportsBothLayoutsDeadlinesAndUrgencySort() {
    val zone = ZoneId.of("Asia/Shanghai")
    val nowMs = LocalDateTime.of(2026, 12, 9, 10, 0, 0).atZone(zone).toInstant().toEpochMilli()
    val course = ChaoxingCourse("c100", "cl200", "cpi300", "高等数学A", "张老师")

    val perCourseHtml = """
      <div class="bottomList">
        <ul>
          <li data="https://mooc1.chaoxing.com/mooc2/work/dowork?courseId=c100&classId=cl200&workId=w_done">
            <p class="overHidden2 fl">第一章 函数与极限</p>
            <p class="status fl">待批阅</p>
            <div class="time">2026-12-01 23:59</div>
          </li>
          <li data="https://mooc1.chaoxing.com/mooc2/work/dowork?courseId=c100&classId=cl200&workId=w_overdue">
            <p class="overHidden2 fl">第二章 导数练习</p>
            <p class="status fl">已过期</p>
            <div class="time">已截止</div>
          </li>
          <li data="/mooc2/work/dowork?courseId=c100&classId=cl200&workId=w_noddl">
            <p class="overHidden2 fl">课堂思考题（无截止时间）</p>
            <p class="status fl">未交</p>
          </li>
          <li data="/mooc2/work/dowork?courseId=c100&classId=cl200&workId=w_abs">
            <p class="overHidden2 fl">第四章 定积分书面作业</p>
            <p class="status fl">待做</p>
            <div class="time notOver">2026-12-12 23:59</div>
          </li>
          <li data="https://mooc1.chaoxing.com/mooc2/work/dowork?courseId=c100&classId=cl200&workId=w_rel">
            <p class="overHidden2 fl">第三章 微分中值定理</p>
            <p class="status fl">未交</p>
            <div class="time notOver"><span><i class="icon-time"></i>剩余 2 天 3 小时 15 分钟</span></div>
          </li>
        </ul>
      </div>
    """.trimIndent()

    val parsed = ChaoxingParser.parseWorkListHtml(perCourseHtml, course = course, nowEpochMs = nowMs)
    assertEquals(5, parsed.size)

    val byId = parsed.associateBy { it.id }
    val rel = byId.getValue("w_rel")
    val expectedRelMs = nowMs + 2L * 86_400_000L + 3L * 3_600_000L + 15L * 60_000L
    assertEquals(expectedRelMs, rel.deadlineEpochMs)
    assertTrue(rel.isPending)
    assertFalse(rel.isCompleted)
    assertFalse(rel.isOverdue)
    assertEquals("高等数学A", rel.courseName)

    val abs = byId.getValue("w_abs")
    val expectedAbsMs = LocalDateTime.of(2026, 12, 12, 23, 59, 0).atZone(zone).toInstant().toEpochMilli()
    assertEquals(expectedAbsMs, abs.deadlineEpochMs)
    assertTrue(abs.isPending)
    assertEquals("https://mooc1.chaoxing.com/mooc2/work/dowork?courseId=c100&classId=cl200&workId=w_abs", abs.detailUrl)

    val noddl = byId.getValue("w_noddl")
    assertNull(noddl.deadlineEpochMs)
    assertTrue(noddl.isPending)

    val overdue = byId.getValue("w_overdue")
    assertTrue(overdue.isOverdue)
    assertFalse(overdue.isCompleted)

    val done = byId.getValue("w_done")
    assertTrue(done.isCompleted)
    assertFalse(done.isOverdue)

    // Urgency sort: nearest relative (Dec 11 13:15) -> absolute (Dec 12 23:59) -> no DDL -> overdue -> completed.
    val sorted = ChaoxingParser.sortTodosByUrgency(parsed)
    assertEquals(listOf("w_rel", "w_abs", "w_noddl", "w_overdue", "w_done"), sorted.map { it.id })

    // Unified mobile/all-work list layout (stu-work) without explicit course param + hash ID fallback.
    val unifiedHtml = """
      <ul class="workList">
        <li data="/mooc2/work/dowork?courseId=c200&taskrefId=tr_901">
          <a class="title" href="/mooc2/work/dowork?courseId=c200&taskrefId=tr_901">实验二：Socket 编程</a>
          <span class="courseName">所属课程：计算机网络</span>
          <span class="status">未交</span>
          <span class="time">剩余 5 小时</span>
        </li>
        <li>
          <span class="workName">无链接随堂小测</span>
          <span class="course-name">离散数学</span>
          <span class="status">已完成</span>
        </li>
      </ul>
    """.trimIndent()

    val unified = ChaoxingParser.parseWorkListHtml(unifiedHtml, course = null, nowEpochMs = nowMs)
    assertEquals(2, unified.size)
    assertEquals("tr_901", unified[0].id)
    assertEquals("c200", unified[0].courseId)
    assertEquals("计算机网络", unified[0].courseName)
    assertEquals(nowMs + 5L * 3_600_000L, unified[0].deadlineEpochMs)
    assertTrue(unified[1].id.startsWith("cx_work_"))
    assertTrue(unified[1].isCompleted)
    assertEquals("离散数学", unified[1].courseName)
  }

  @Test
  fun fetchAllTodos_toleratesSingleCourseErrorAndPropagatesSessionExpiry() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val courseId = request.requestUrl?.queryParameter("courseId")
        return when (courseId) {
          "ok1" -> MockResponse().setResponseCode(200).setBody(
            """<div class="bottomList"><ul><li data="/mooc2/work/dowork?workId=w1"><p class="overHidden2">作业1</p><p class="status">未交</p><div class="time">剩余 3 小时</div></li></ul></div>""",
          )
          "fail500" -> MockResponse().setResponseCode(500).setBody("internal error")
          "expired" -> MockResponse().setResponseCode(200).setBody("<html><form action='/fanyalogin'>用户登录</form></html>")
          else -> MockResponse().setResponseCode(200).setBody("<div class='bottomList'><ul></ul></div>")
        }
      }
    }
    server.start()
    try {
      val vault = InMemorySecureVault()
      val store = PersistentCookieStore()
      val http = OkHttpClient.Builder().cookieJar(store).build()
      val client = ChaoxingClient(http, store, vault, moocBase = server.url("").toString())

      val coursesOkAndFail = listOf(
        ChaoxingCourse("ok1", "cl1", "cpi1", "课程一"),
        ChaoxingCourse("fail500", "cl2", "cpi2", "课程二"),
      )
      val items = client.fetchAllTodos(coursesOkAndFail)
      assertEquals(1, items.size)
      assertEquals("w1", items.first().id)

      val coursesWithExpired = listOf(
        ChaoxingCourse("ok1", "cl1", "cpi1", "课程一"),
        ChaoxingCourse("expired", "cl3", "cpi3", "课程三"),
      )
      val expiredResult = runCatching { client.fetchAllTodos(coursesWithExpired) }
      assertTrue(expiredResult.exceptionOrNull() is ChaoxingSessionExpiredException)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun fetchNotices_paginatesStripsHtmlClassifiesSignInAndDetectsExpiry() = runTest {
    val server = MockWebServer()
    // Page 1: has more (lastPage = false)
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody(
          """
          {
            "result": 1,
            "notices": {
              "lastGetId": "cursor_1001",
              "lastPage": false,
              "list": [
                {
                  "idCode": "n_signin_1",
                  "title": "【操作系统原理】老师发起了定位签到",
                  "content": "<p>请在 <b>3分钟</b> 内打开学习通完成签到！</p>",
                  "createrName": "王教授",
                  "completeTime": "2026-12-09 08:20",
                  "readStatus": 0,
                  "attachment": "[{\"attachmentType\":19,\"att_web\":{\"url\":\"https://mobilelearn.chaoxing.com/widget/sign/123\"}}]"
                },
                {
                  "uuid": "n_regular_1",
                  "title": "实验报告格式说明",
                  "content": "<div>请使用 <a href=\"https://mooc1.chaoxing.com/doc/tpl\">标准模板</a> 提交 PDF。</div>",
                  "courseName": "计算机网络",
                  "createrName": "陈老师",
                  "completeTime": "2026-12-08 19:00",
                  "readStatus": 1
                }
              ]
            }
          }
          """.trimIndent(),
        ),
    )
    // Page 2: last page (lastPage = true)
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody(
          """
          {
            "result": 1,
            "notices": {
              "lastGetId": "cursor_1002",
              "lastPage": true,
              "list": [
                {
                  "id": 88002,
                  "title": "课堂通知",
                  "content": "<p>本节课使用手势签到，签到码见黑板</p>",
                  "createrName": "张老师",
                  "completeTime": "2026-12-07 14:00",
                  "isRead": false
                }
              ]
            }
          }
          """.trimIndent(),
        ),
    )
    // Call 3: expired JSON status=false
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody("""{"status":false,"msg":"登录已过期，请重新登录"}"""),
    )
    // Call 4: redirect to passport login
    server.enqueue(
      MockResponse()
        .setResponseCode(302)
        .addHeader("Location", "https://passport2.chaoxing.com/login?refer=https%3A%2F%2Fnotice.chaoxing.com"),
    )
    server.start()
    try {
      val vault = InMemorySecureVault()
      val store = PersistentCookieStore()
      val http = OkHttpClient.Builder()
        .cookieJar(store)
        .followRedirects(false)
        .build()
      val client = ChaoxingClient(http, store, vault, noticeBase = server.url("").toString())

      val notices = client.fetchNotices(maxPages = 2)
      assertEquals(3, notices.size)

      val signIn1 = notices[0]
      assertEquals("n_signin_1", signIn1.id)
      assertEquals("操作系统原理", signIn1.courseName)
      assertEquals("王教授", signIn1.senderName)
      assertEquals("2026-12-09 08:20", signIn1.publishedAt)
      assertEquals("请在 3分钟 内打开学习通完成签到！", signIn1.preview)
      assertTrue(signIn1.isSignInRelated)
      assertTrue(signIn1.isUnread)
      assertEquals("https://mobilelearn.chaoxing.com/widget/sign/123", signIn1.detailUrl)

      val regular = notices[1]
      assertEquals("n_regular_1", regular.id)
      assertEquals("计算机网络", regular.courseName)
      assertFalse(regular.isSignInRelated)
      assertFalse(regular.isUnread)
      assertEquals("请使用 标准模板 提交 PDF。", regular.preview)
      assertEquals("https://mooc1.chaoxing.com/doc/tpl", regular.detailUrl)

      val signIn2 = notices[2]
      assertEquals("88002", signIn2.id)
      assertTrue(signIn2.isSignInRelated)
      assertTrue(signIn2.isUnread)

      val req1 = server.takeRequest()
      assertEquals("/pc/notice/getNoticeList", req1.path)
      assertEquals("https://notice.chaoxing.com/pc/notice/myNotice", req1.getHeader("Referer"))
      val req1Body = URLDecoder.decode(req1.body.readUtf8(), StandardCharsets.UTF_8.name())
      assertTrue(req1Body.contains("type=0"))
      assertTrue(req1Body.contains("notice_type=0"))
      assertTrue(req1Body.contains("sort=0"))

      val req2 = server.takeRequest()
      val req2Body = URLDecoder.decode(req2.body.readUtf8(), StandardCharsets.UTF_8.name())
      assertTrue(req2Body.contains("lastValue=cursor_1001"))

      // Verify JSON status=false expired detection.
      val expiredJson = runCatching { client.fetchNotices(maxPages = 1) }
      assertTrue(expiredJson.exceptionOrNull() is ChaoxingSessionExpiredException)

      // Verify redirect to passport2.chaoxing.com expired detection.
      val expiredRedirect = runCatching { client.fetchNotices(maxPages = 1) }
      assertTrue(expiredRedirect.exceptionOrNull() is ChaoxingSessionExpiredException)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun codeZeroJsonIsNotTreatedAsExpiredAndUnifiedStuWorkParses() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody("""{"code":0,"result":1,"channelList":[]}"""),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(
          """
          <html><body>
            <ul class="bottomList">
              <li onclick="goTask('https://mooc1.chaoxing.com/mooc2/work/doHomeWorkNew?workId=9981')" data="https://mooc1.chaoxing.com/mooc2/work/doHomeWorkNew?workId=9981">
                <p class="overHidden2">实验四报告</p>
                <span class="courseName">编译原理</span>
                <span class="status">未交</span>
                <span class="time">剩余 1 天 2 小时</span>
              </li>
            </ul>
          </body></html>
          """.trimIndent(),
        ),
    )
    server.start()
    try {
      val vault = InMemorySecureVault()
      val store = PersistentCookieStore()
      val http = OkHttpClient.Builder().cookieJar(store).build()
      val client = ChaoxingClient(http, store, vault, moocApiBase = server.url("").toString())

      val courses = client.fetchCourses()
      assertTrue(courses.isEmpty())

      val todos = client.fetchAllTodos(emptyList())
      assertEquals(1, todos.size)
      assertEquals("9981", todos[0].id)
      assertEquals("实验四报告", todos[0].title)
      assertTrue(todos[0].isPending)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun realStuWorkPlainParagraphAndLockedIpAreHandledAccurately() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json")
        .setBody("""{"result":0,"locked_ip":"1.2.3.4"}"""),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(
          """
          <html><body>
            <ul class="navTabs"><li>全部</li><li>未交</li></ul>
            <ul>
              <li onclick="goTask(this)" data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?courseId=901&clazzId=801&taskrefId=5501" aria-label="作业状态：未提交 所属课程：大学物理">
                <p>第七章 电磁感应习题</p>
                <span>《大学物理》</span>
                <span>未提交</span>
                <span>剩余 2 天 4 小时</span>
              </li>
              <li onclick="goTask(this)" data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?courseId=902&clazzId=802&taskrefId=5502">
                <img src="/static/icon-gray.png"/>
                <p>旧实训任务</p>
                <span>《工程训练》</span>
                <span>未提交</span>
              </li>
            </ul>
          </body></html>
          """.trimIndent(),
        ),
    )
    server.start()
    try {
      val vault = InMemorySecureVault()
      val store = PersistentCookieStore()
      val http = OkHttpClient.Builder().cookieJar(store).build()
      val client = ChaoxingClient(http, store, vault, moocApiBase = server.url("").toString())

      // locked_ip must NOT throw ChaoxingSessionExpiredException
      val courseErr = runCatching { client.fetchCourses() }.exceptionOrNull()
      assertTrue(courseErr is ChaoxingSecurityChallengeException)

      val todos = client.fetchUnifiedTodos()
      assertEquals(2, todos.size)
      assertEquals("5501", todos[0].id)
      assertEquals("第七章 电磁感应习题", todos[0].title)
      assertEquals("大学物理", todos[0].courseName)
      assertTrue(todos[0].isPending)
      assertNotNull(todos[0].deadlineEpochMs)

      // Gray icon without remaining time is treated as closed/overdue, not polluting pending count
      assertEquals("5502", todos[1].id)
      assertTrue(todos[1].isOverdue)
      assertTrue(todos[1].isOverdueUnsubmitted)
      assertEquals("已截止 · 未提交", todos[1].statusLabel)
      assertEquals("已截止 · 未提交", todos[1].displayStatusLabel)
      assertFalse(todos[1].isPending)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun parseWorkListHtml_prefersFullAriaCourseNameAndDetectsExams() {
    val html = """
      <ul>
        <li onclick="goTask(this)" data="https://mooc1.chaoxing.com/exam-ans/exam/test?courseId=901&taskrefId=ex_1" aria-label="作业状态：未提交 所属课程：计算机组成原理（双语）">
          <p>期末在线测验</p>
          <span>《计算机组成...》</span>
          <span>未提交</span>
          <span>剩余 1 天 2 小时</span>
        </li>
      </ul>
    """.trimIndent()
    val parsed = ChaoxingParser.parseWorkListHtml(html)
    assertEquals(1, parsed.size)
    assertEquals("计算机组成原理（双语）", parsed[0].courseName)
    assertTrue(parsed[0].isExam)
    assertEquals(
      "计算机网络原理与技术",
      com.togouni.core.model.resolveFullCourseName("计算机网络原...", listOf("计算机网络原理与技术", "大学物理")),
    )
  }

  @Test
  fun launcherAndCoordinatorHelpers_formatSummaryAndMaskPhone() {
    assertEquals("https://i.chaoxing.com", ChaoxingAppLauncher.resolveFallbackUrl(null))
    assertEquals("https://i.chaoxing.com", ChaoxingAppLauncher.resolveFallbackUrl("javascript:alert(1)"))
    assertEquals("https://mooc1.chaoxing.com/work/1", ChaoxingAppLauncher.resolveFallbackUrl("//mooc1.chaoxing.com/work/1"))
    assertEquals("138****8000", ChaoxingSyncCoordinator.maskAccountHint("13800138000"))
    assertEquals(
      "3 项待交 DDL · 2 条签到提醒",
      ChaoxingSyncCoordinator.buildHealthSummary(courseCount = 5, pendingTodoCount = 3, signInNoticeCount = 2),
    )

    // Verify ChaoxingTodoItem urgencyRank alignment.
    val items = listOf(
      ChaoxingTodoItem("c", "1", "A", "Done", "已完成", isCompleted = true),
      ChaoxingTodoItem("o", "1", "A", "Late", "已过期", isOverdue = true),
      ChaoxingTodoItem("p2", "1", "A", "NoDdl", "未交", deadlineEpochMs = null),
      ChaoxingTodoItem("p1", "1", "A", "Soon", "未交", deadlineEpochMs = 1000L),
    )
    assertEquals(listOf("p1", "p2", "o", "c"), ChaoxingParser.sortTodosByUrgency(items).map { it.id })
  }

  @Test
  fun noticeList_preservesFullBodyAndSortsDescendingByPublishTime() {
    val longBody = "第一段详细说明：".repeat(40) + "<br/>第二段补充要求：请按时提交实验报告。"
    val rawJson = """
      {
        "notices": {
          "list": [
            {"idCode":"n_old","title":"旧通知","content":"旧内容","createrName":"王老师","completeTime":"2026-12-01 09:00"},
            {"idCode":"n_new","title":"最新通知","content":"$longBody","createrName":"李老师","completeTime":"2026-12-09 18:30"},
            {"idCode":"n_mid","title":"中期通知","content":"中间内容","createrName":"张老师","completeTime":"2026-12-08 14:15"}
          ],
          "lastPage": true
        }
      }
    """.trimIndent()
    val notices = ChaoxingParser.parseNoticeListJson(rawJson)
    assertEquals(listOf("n_new", "n_mid", "n_old"), notices.map { it.id })
    assertTrue(notices[0].preview.length > 280)
    assertTrue(notices[0].preview.contains("\n第二段补充要求"))
  }

  @Test
  fun p0_fetchAllTodosPropagatesUnifiedFailureWhenCoursesEmpty() = runTest {
    val server = MockWebServer()
    server.enqueue(MockResponse().setResponseCode(500).setBody("upstream error"))
    server.enqueue(MockResponse().setResponseCode(200).setBody("<html><form action='/fanyalogin'>用户登录</form></html>"))
    server.start()
    try {
      val vault = InMemorySecureVault()
      val store = PersistentCookieStore()
      val http = OkHttpClient.Builder().cookieJar(store).build()
      val client = ChaoxingClient(http, store, vault, moocApiBase = server.url("").toString())

      val http500Err = runCatching { client.fetchAllTodos(emptyList()) }.exceptionOrNull()
      assertNotNull(http500Err)

      val expiredErr = runCatching { client.fetchAllTodos(emptyList()) }.exceptionOrNull()
      assertTrue(expiredErr is ChaoxingSessionExpiredException)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun p1_chineseAbsoluteDeadlineAndCrossYearRolloverParseAccurately() {
    val chinaZone = ZoneId.of("Asia/Shanghai")
    val decNowMs = LocalDateTime.of(2026, 12, 28, 10, 0).atZone(chinaZone).toInstant().toEpochMilli()

    // Chinese absolute date must never be hijacked by relative (\d+)[天日] / (\d+)时 regexes.
    val cnFullMs = ChaoxingParser.parseDeadlineEpochMs("2026年5月12日 14时30分", decNowMs)
    val expectedCnFullMs = LocalDateTime.of(2026, 5, 12, 14, 30).atZone(chinaZone).toInstant().toEpochMilli()
    assertEquals(expectedCnFullMs, cnFullMs)

    val cnNoSpaceHourOnlyMs = ChaoxingParser.parseDeadlineEpochMs("2026年5月12日14时", decNowMs)
    val expectedCnHourOnlyMs = LocalDateTime.of(2026, 5, 12, 14, 0).atZone(chinaZone).toInstant().toEpochMilli()
    assertEquals(expectedCnHourOnlyMs, cnNoSpaceHourOnlyMs)

    // HTML extraction without .time class must preserve full Chinese absolute date (not truncate to "12日").
    val html = """
      <ul class="bottomList">
        <li data-workid="wk_cn_1">
          <p class="overHidden2">实验报告一</p>
          <span>2026年5月12日 14时30分</span>
          <span class="status">未交</span>
        </li>
      </ul>
    """.trimIndent()
    val parsed = ChaoxingParser.parseWorkListHtml(html, nowEpochMs = decNowMs)
    assertEquals(1, parsed.size)
    assertEquals(expectedCnFullMs, parsed[0].deadlineEpochMs)

    // Yearless month-day in late December must roll over to January of the next year.
    val crossYearMs = ChaoxingParser.parseDeadlineEpochMs("01-05 23:59", decNowMs)
    val expectedJan2027Ms = LocalDateTime.of(2027, 1, 5, 23, 59).atZone(chinaZone).toInstant().toEpochMilli()
    assertEquals(expectedJan2027Ms, crossYearMs)

    // Leap-day yearless date (02-29) near Dec 2027 must safely resolve to 2028-02-29 instead of returning null.
    val dec2027Ms = LocalDateTime.of(2027, 12, 20, 10, 0).atZone(chinaZone).toInstant().toEpochMilli()
    val leapDayMs = ChaoxingParser.parseDeadlineEpochMs("2月29日23:59", dec2027Ms)
    val expectedLeapMs = LocalDateTime.of(2028, 2, 29, 23, 59).atZone(chinaZone).toInstant().toEpochMilli()
    assertEquals(expectedLeapMs, leapDayMs)

    // Relative deadlines continue to work unchanged.
    val relMs = ChaoxingParser.parseDeadlineEpochMs("剩余 2天 3小时", decNowMs)
    assertEquals(decNowMs + 2L * 86_400_000L + 3L * 3_600_000L, relMs)
  }
}
