package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.security.SecureVault
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingSignInType
import com.togouni.core.model.ChaoxingSignInUserState
import com.togouni.core.model.ChaoxingTodoItem
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChaoxingV16ExpansionTest {

  private lateinit var server: MockWebServer
  private lateinit var cookieStore: PersistentCookieStore
  private lateinit var vault: InMemoryV16Vault
  private lateinit var httpClient: OkHttpClient
  private lateinit var baseUrl: String

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
    cookieStore = PersistentCookieStore()
    vault = InMemoryV16Vault()
    httpClient = OkHttpClient.Builder().cookieJar(cookieStore).build()
    baseUrl = server.url("/").toString().trimEnd('/')
    cookieStore.importRawCookieHeader(server.hostName, "UID=2276001; vc3=test_vc3_tok")
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  @Test
  fun libraryClient_extractsDeptIdEncParsesRoomsSeatGridAndReservations() = runBlocking {
    val lib = ChaoxingLibraryClient(httpClient, cookieStore, vault, officeBase = baseUrl)
    // Built-in Tiangong University Library default works out-of-the-box with zero config
    assertEquals(ChaoxingLibraryClient.DEFAULT_TIANGONG_FID_ENC, lib.getSavedDeptIdEnc())

    val saved = lib.saveDeptIdEncFromInput("$baseUrl/front/third/apps/seatengine/index?seatId=1416&fidEnc=28268795befd8205")
    assertTrue(saved.isSuccess)
    assertEquals("28268795befd8205", saved.getOrThrow())
    assertEquals("28268795befd8205", lib.getSavedDeptIdEnc())

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/data/apps/seatengine/room/list") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              {"success":true,"data":{"seatRoomList":[
                {"id":301,"firstLevelName":"西校区图书馆","secondLevelName":"三层自然科学阅览室","capacity":160,"availableCount":42,"startTime":"07:30","endTime":"22:00","deptId":2276}
              ]}}
              """.trimIndent(),
            )
          path.startsWith("/data/apps/seatengine/seatgrid/roomid") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              {"success":true,"data":{"seatDatas":[
                {"id":11,"seatNum":"A01","status":0},
                {"id":12,"seatNum":"A02","status":1}
              ]}}
              """.trimIndent(),
            )
          path.startsWith("/data/apps/seatengine/reservelist") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              {"success":true,"data":{"reserveList":[
                {"id":9001,"roomId":301,"roomName":"三层自然科学阅览室","seatNum":"A01","day":"2026-12-18","startTime":"14:00","endTime":"18:00","status":0}
              ]}}
              """.trimIndent(),
            )
          path.startsWith("/data/apps/seatengine/cancel") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"success":true,"msg":"取消成功"}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val rooms = lib.fetchRooms().getOrThrow()
    assertEquals(1, rooms.size)
    assertEquals("301", rooms[0].roomId)
    assertEquals("西校区图书馆", rooms[0].campusName)
    assertEquals(42, rooms[0].availableCount)

    val seats = lib.fetchSeatGrid("301").getOrThrow()
    assertEquals(2, seats.size)
    assertTrue(seats[0].isAvailable)
    assertFalse(seats[1].isAvailable)

    val reserves = lib.fetchMyReservations().getOrThrow()
    assertEquals(1, reserves.size)
    assertTrue(reserves[0].isActive)
    assertEquals("待签到", reserves[0].statusText)

    val cancel = lib.cancelReservation("9001")
    assertTrue(cancel.isSuccess)
    assertEquals("取消成功", cancel.getOrThrow())
  }

  @Test
  fun libraryClient_parsesEmbeddedSelectHtmlSeatDatasAndAppliesUsedTimeConflicts() = runBlocking {
    val lib = ChaoxingLibraryClient(httpClient, cookieStore, vault, officeBase = baseUrl)
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/front/third/apps/seatengine/select") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .setBody(
              """
              <html><head><title>座位预约</title></head><body><script>
              var seatDatas = [{"id":1,"seatNum":"001","status":0},{"id":2,"seatNum":"002","status":0},{"id":3,"seatNum":"003","status":1}];
              </script></body></html>
              """.trimIndent(),
            )
          path.startsWith("/data/apps/seatengine/getusedtimes") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody("""{"success":true,"data":[{"seatNum":"002","startTime":"14:00","endTime":"18:00"}]}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val afternoon = lib.fetchSeatGrid("301", dayIso = "2026-12-18", startTime = "15:00", endTime = "17:00").getOrThrow()
    assertEquals(3, afternoon.size)
    assertTrue(afternoon[0].isAvailable)
    assertFalse(afternoon[1].isAvailable) // conflicts with 14:00-18:00
    assertFalse(afternoon[2].isAvailable) // already status=1

    val morning = lib.fetchSeatGrid("301", dayIso = "2026-12-18", startTime = "08:00", endTime = "12:00").getOrThrow()
    assertTrue(morning[1].isAvailable) // no overlap with 14:00-18:00
  }

  @Test
  fun libraryClient_parsesRoomInfoSlotsUsedSeatNumsAndSubmitsWithMd5Enc() = runBlocking {
    val lib = ChaoxingLibraryClient(httpClient, cookieStore, vault, officeBase = baseUrl)
    val sig = lib.computeSubmitEnc(mapOf("b" to "2", "a" to "1"), "salt123")
    assertEquals(32, sig.length)
    assertEquals(sig, lib.computeSubmitEnc(mapOf("a" to "1", "b" to "2"), "salt123"))

    var capturedSubmitBody = ""
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/data/apps/seatengine/room/info") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(
              """
              {
                "success": true,
                "data": {
                  "serverNow": 1797555600000,
                  "seatRoom": {
                    "id": 301,
                    "capacity": 4,
                    "seatEngineSpecialTime": {
                      "friStartTime": "08:00",
                      "friEndTime": "10:00",
                      "friPauseTimes": "09:00-09:30"
                    }
                  },
                  "seatConfig": { "timeUnit": 30, "allowReserveNow": 1 },
                  "seatAttributes": [
                    { "seatNum": "04", "isReserve": 0 }
                  ],
                  "groupedReservesMap": {
                    "02": [ { "startTime": "08:00", "endTime": "09:00" } ]
                  }
                }
              }
              """.trimIndent(),
            )
          path.startsWith("/data/apps/seatengine/getusedseatnums") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"success":true,"data":["03"]}""")
          path.startsWith("/data/apps/seat/captcha/type") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"success":true,"data":{"type":0}}""")
          path.startsWith("/data/apps/seat/risk/check/config") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"success":true}""")
          path.startsWith("/front/apps/seatengine/select") -> MockResponse()
            .setResponseCode(200)
            .setBody("""<html><input type="hidden" id="submit_enc" value="my_salt_xyz"/></html>""")
          path.startsWith("/data/apps/seatengine/submit") -> {
            capturedSubmitBody = request.body.readUtf8()
            MockResponse().setResponseCode(200).setBody("""{"success":true,"msg":"预约成功"}""")
          }
          path.startsWith("/data/apps/seatengine/leave") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"success":true,"msg":"已暂离"}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val detail = lib.fetchRoomDetail("301", dayIso = "2026-12-18").getOrThrow()
    assertEquals(4, detail.capacity)
    assertEquals(4, detail.slots.size)
    assertEquals(2, detail.slots[0].freeSeats)
    assertTrue(detail.slots[2].isPaused)
    assertEquals(0, detail.slots[2].freeSeats)
    assertEquals("09:00-09:30", detail.pauseTimeSummary)

    val arrayPauseDetail = lib.parseRoomInfoJson(
      roomId = "302",
      dayIso = "2026-12-18",
      raw = """
        {
          "success": true,
          "data": {
            "serverNow": 1797555600000,
            "seatRoom": {
              "id": 302,
              "capacity": 2,
              "fridayPauseTimes": [{"startTime": "12:00", "endTime": "13:30"}]
            },
            "seatConfig": { "timeUnit": 30, "commonTimeConfig": { "startTime": "11:00", "endTime": "14:30" } }
          }
        }
      """.trimIndent(),
    )
    assertEquals("12:00-13:30", arrayPauseDetail.pauseTimeSummary)
    assertTrue(arrayPauseDetail.slots.first { it.startTime == "12:00" }.isPaused)
    assertTrue(arrayPauseDetail.slots.first { it.startTime == "13:00" }.isPaused)
    assertFalse(arrayPauseDetail.slots.first { it.startTime == "13:30" }.isPaused)

    val extraUsed = lib.fetchUsedSeatNums("301", "2026-12-18", "08:00", "09:00").getOrThrow()
    assertTrue("03" in extraUsed)
    val seats = detail.seatsForRange(8 * 60, 9 * 60, extraUsed)
    assertTrue(seats.first { it.seatNum == "01" }.isAvailable)
    assertFalse(seats.first { it.seatNum == "02" }.isAvailable)
    assertFalse(seats.first { it.seatNum == "03" }.isAvailable)
    assertFalse(seats.first { it.seatNum == "04" }.isAvailable)

    val submit = lib.submitReservation("301", "2026-12-18", "08:00", "09:00", "01").getOrThrow()
    assertTrue(submit.success)
    assertTrue(capturedSubmitBody.contains("seatNum=01"))
    assertTrue(capturedSubmitBody.contains("enc="))

    val leave = lib.performReservationAction("9001", "leave").getOrThrow()
    assertEquals("已暂离", leave)
  }

  @Test
  fun signInEngine_parsesRealActiveListSchemaAndSubmitsManualSignIn() = runBlocking {
    val engine = ChaoxingSignInEngine(httpClient, cookieStore, vault, mobileLearnBase = baseUrl)
    val requestedPaths = mutableListOf<String>()
    val signPostBodies = mutableListOf<String>()
    var preSignStatus = 200

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        requestedPaths += path
        return when {
          path.startsWith("/v2/apis/active/student/activelist") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              {"result":1,"data":{"activeList":[
                {"id":5001,"activeType":2,"otherId":4,"status":1,"userStatus":1,"attendNum":18,"releaseNum":45,"nameOne":"位置签到","nameFour":"剩余:59分钟"},
                {"id":5002,"activeType":42,"otherId":0,"status":2,"userStatus":1,"nameOne":"随堂测验"},
                {"id":5003,"activeType":2,"otherId":0,"status":2,"userStatus":1,"attendNum":44,"releaseNum":45,"nameOne":"普通签到"},
                {"id":5004,"activeType":2,"otherId":0,"status":2,"userStatus":0,"attendNum":40,"releaseNum":45,"nameOne":"缺勤记录"},
                {"id":5005,"activeType":2,"otherId":0,"status":2,"userStatus":1,"attendStatus":1,"attendNum":45,"releaseNum":45,"nameOne":"明确已签"}
              ]}}
              """.trimIndent(),
            )
          path.startsWith("/v2/apis/active/getPPTActiveInfo") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              {"result":1,"data":{
                "otherId":4,"ifopenAddress":1,"locationText":"天津工业大学第一公教","locationRange":200,
                "ifphoto":0,"ifNeedVCode":1,"openCheckFaceFlag":0,"attendNum":19,"releaseNum":45
              }}
              """.trimIndent(),
            )
          path.startsWith("/newsign/preSign") -> MockResponse().setResponseCode(preSignStatus).setBody("ok")
          path.startsWith("/pptSign/stuSignajax") -> {
            assertEquals("POST", request.method)
            signPostBodies += request.body.readUtf8()
            MockResponse().setResponseCode(200).setBody("success")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val courses = listOf(ChaoxingCourse(courseId = "666", clazzId = "777", cpi = "888", courseName = "高等数学"))
    val activities = engine.fetchSignInActivities(courses).getOrThrow()
    // Non-sign-in activeType=42 must be filtered out
    assertEquals(4, activities.size)
    // Ongoing sign-in with activelist userStatus=1 must NEVER be falsely marked signed
    val ongoing = activities.first { it.activeId == "5001" }
    assertTrue(ongoing.isOngoing)
    assertFalse(ongoing.isSigned)
    assertTrue(ongoing.isStatusUnknown)
    assertEquals(ChaoxingSignInType.LOCATION, ongoing.signInType)

    // Ended sign-in with ambiguous userStatus=1 stays UNKNOWN (neither fake signed nor fake missed)
    val endedUnknown = activities.first { it.activeId == "5003" }
    assertFalse(endedUnknown.isSigned)
    assertFalse(endedUnknown.isMissed)
    assertTrue(endedUnknown.isStatusUnknown)

    // Ended sign-in with userStatus=0 is confirmed missed; explicit attendStatus=1 is confirmed signed
    val endedMissed = activities.first { it.activeId == "5004" }
    assertTrue(endedMissed.isMissed)
    val endedConfirmed = activities.first { it.activeId == "5005" }
    assertTrue(endedConfirmed.isSigned)

    // On-demand read-only detail probe for ongoing sign-in must NEVER call preSign
    val preSignCountBeforeOngoingDetail = requestedPaths.count { it.contains("/newsign/preSign") }
    val detail = engine.fetchSignInDetail(ongoing).getOrThrow()
    assertEquals(preSignCountBeforeOngoingDetail, requestedPaths.count { it.contains("/newsign/preSign") })
    assertTrue(detail.ifOpenAddress)
    assertEquals(200, detail.locationRangeMeters)
    assertEquals("天津工业大学第一公教", detail.locationText)
    assertTrue(detail.requiresVCode)
    assertFalse(detail.requiresPhoto)

    // Ended receipt HTML parsing (read-only for ended sign-ins only)
    assertEquals(
      ChaoxingSignInUserState.SIGNED,
      engine.parseEndedSignInReceiptHtml("<html><title>签到</title><body><div>签到成功</div><div>12-21 08:17</div></body></html>"),
    )
    assertEquals(
      ChaoxingSignInUserState.UNSIGNED,
      engine.parseEndedSignInReceiptHtml("<html><title>签到</title><body><script>var s='签到成功';</script><div>签到已结束</div><div>未签到</div></body></html>"),
    )

    // Official fallback URL preserves params & upgrades chaoxing http links (never localhost)
    val officialUrl = engine.buildOfficialSignInUrl(ongoing)
    assertTrue(officialUrl.contains("/newsign/preSign"))
    assertTrue(officialUrl.contains("activePrimaryId=5001"))
    assertTrue(officialUrl.contains("courseId=666"))
    assertTrue(officialUrl.contains("classId=777"))
    assertTrue(officialUrl.contains("uid=2276001"))

    // WGS-84 -> BD-09 conversion shifts Tiangong coords to Baidu datum & leaves overseas unchanged
    val (bdLat, bdLng) = engine.wgs84ToBd09(39.064, 117.110)
    assertTrue(bdLat > 39.064 && bdLat < 39.080)
    assertTrue(bdLng > 117.110 && bdLng < 117.130)
    assertEquals(37.7749 to -122.4194, engine.wgs84ToBd09(37.7749, -122.4194))

    val signRes = engine.submitLocationSignIn("5001", 39.064, 117.110, "天津工业大学", courseId = "666", clazzId = "777")
    assertTrue(signRes.isSuccess)
    assertEquals("签到成功", signRes.getOrThrow())
    assertTrue(
      requestedPaths.any {
        it.contains("/newsign/preSign") && it.contains("activePrimaryId=5001") &&
          it.contains("courseId=666") && it.contains("classId=777") && it.contains("uid=2276001")
      },
    )
    val expectedBdLat = String.format(java.util.Locale.US, "%.6f", bdLat)
    val expectedBdLng = String.format(java.util.Locale.US, "%.6f", bdLng)
    assertTrue(
      signPostBodies.any {
        it.contains("activeId=5001") && it.contains("courseId=666") &&
          it.contains("ifTiJiao=1") && it.contains("uid=2276001") &&
          it.contains("latitude=$expectedBdLat") && it.contains("longitude=$expectedBdLng") &&
          it.contains("vpProbability=-1") && it.contains("locationResult=")
      },
    )

    // Subsequent activelist refresh honors session-confirmed signed state even when userStatus remains 1
    val refreshedAfterSubmit = engine.fetchSignInActivities(courses).getOrThrow()
    assertEquals(ChaoxingSignInUserState.SIGNED, refreshedAfterSubmit.first { it.activeId == "5001" }.signState)
    engine.clearConfirmedSignIns()
    val refreshedAfterReset = engine.fetchSignInActivities(courses).getOrThrow()
    assertEquals(ChaoxingSignInUserState.UNKNOWN, refreshedAfterReset.first { it.activeId == "5001" }.signState)

    // Native classroom QR sign-in parsing & submission
    val parsedSignIn = engine.parseQrSignInPayload("SIGNIN:aid=5009&source=15&Code=5009&enc=ABCDEF1234567890")
    assertEquals("5009" to "ABCDEF1234567890", parsedSignIn)
    val parsedUrl = engine.parseQrSignInPayload("$baseUrl/widget/sign/e?id=5010&c=ZYXWVU9876543210")
    assertEquals("5010" to "ZYXWVU9876543210", parsedUrl)
    val qrRes = engine.submitScannedQrSignIn("SIGNIN:aid=5009&source=15&Code=5009&enc=ABCDEF1234567890", courseId = "666", clazzId = "777")
    assertTrue(qrRes.isSuccess)
    assertTrue(signPostBodies.any { it.contains("activeId=5009") && it.contains("enc=ABCDEF1234567890") })

    // Pre-sign 401 must propagate ChaoxingSessionExpiredException instead of being swallowed
    preSignStatus = 401
    val expiredRes = engine.submitNormalSignIn("5001", courseId = "666", clazzId = "777")
    assertTrue(expiredRes.isFailure)
    assertTrue(expiredRes.exceptionOrNull() is ChaoxingSessionExpiredException)
  }

  @Test
  fun signInEngine_endedDetailProbeResolvesRealAttendanceAndPersistsInSession() = runBlocking {
    val engine = ChaoxingSignInEngine(httpClient, cookieStore, vault, mobileLearnBase = baseUrl)
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/v2/apis/active/student/activelist") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              {"result":1,"data":{"activeList":[
                {"id":6001,"activeType":2,"otherId":4,"status":2,"userStatus":1,"nameOne":"位置签到"},
                {"id":6002,"activeType":2,"otherId":0,"status":2,"userStatus":1,"nameOne":"普通签到"}
              ]}}
              """.trimIndent(),
            )
          path.startsWith("/v2/apis/active/getPPTActiveInfo") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"result":1,"data":{"otherId":4,"ifopenAddress":1,"locationRange":300}}""")
          path.startsWith("/newsign/preSign") && path.contains("activePrimaryId=6001") -> MockResponse()
            .setResponseCode(200)
            .setBody("""<html><body><div>签到成功</div><div>12-21 08:17</div></body></html>""")
          path.startsWith("/newsign/preSign") && path.contains("activePrimaryId=6002") -> MockResponse()
            .setResponseCode(200)
            .setBody("""<html><body><div>签到已结束</div><div>您未参加本次签到</div></body></html>""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val courses = listOf(ChaoxingCourse(courseId = "666", clazzId = "777", cpi = "888", courseName = "高等数学"))
    val initial = engine.fetchSignInActivities(courses).getOrThrow()
    assertEquals(ChaoxingSignInUserState.UNKNOWN, initial.first { it.activeId == "6001" }.signState)
    assertEquals(ChaoxingSignInUserState.UNKNOWN, initial.first { it.activeId == "6002" }.signState)

    val signedDetail = engine.fetchSignInDetail(initial.first { it.activeId == "6001" }).getOrThrow()
    val missedDetail = engine.fetchSignInDetail(initial.first { it.activeId == "6002" }).getOrThrow()
    assertEquals(ChaoxingSignInUserState.SIGNED, signedDetail.serverSignState)
    assertEquals(ChaoxingSignInUserState.UNSIGNED, missedDetail.serverSignState)

    val refreshed = engine.fetchSignInActivities(courses).getOrThrow()
    assertTrue(refreshed.first { it.activeId == "6001" }.isSigned)
    assertTrue(refreshed.first { it.activeId == "6002" }.isMissed)
  }

  @Test
  fun signInEngine_locationPayloadHeadersPreSignShortCircuitAndAuthErrorFallback() = runBlocking {
    val engine = ChaoxingSignInEngine(httpClient, cookieStore, vault, mobileLearnBase = baseUrl)
    var lastSignMethod = ""
    var lastSignRequestUrl = ""
    var lastSignFormBody = ""
    var lastSignUa = ""
    var lastSignOrigin = ""
    var lastSignReferer = ""
    val capturedDeviceCodes = mutableListOf<String>()
    var stuSignCallCount = 0
    var activeInfoBody =
      """
      {"result":1,"data":{
        "otherId":4,"ifopenAddress":1,"locationText":"天津工业大学第一公教","locationRange":150,
        "locationLatitude":39.0705,"locationLongitude":117.1225,
        "locationLatitude_gd":39.0645,"locationLongitude_gd":117.1160,
        "ifphoto":0,"ifNeedVCode":0,"openCheckFaceFlag":0,"openPreventCheatFlag":1,"ifrefreshewm":0
      }}
      """.trimIndent()
    var preSignBody =
      """<html><body><script>$.ajax({url:'/pptSign/analysis?vs=1&DB_STRATEGY=RANDOM&aid=' + activeId});</script><form><input type="hidden" name="name" value="测试同学"/><button>立即签到</button></form></body></html>"""
    var stuSignBody = "success"
    val analysisOrder = mutableListOf<String>()
    var capturedAnalysisAid = ""
    var capturedAnalysis2Code = ""

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/v2/apis/active/getPPTActiveInfo") ->
            MockResponse().setResponseCode(200).setBody(activeInfoBody)
          path.startsWith("/newsign/preSign") -> {
            analysisOrder += "preSign"
            MockResponse().setResponseCode(200).setBody(preSignBody)
          }
          path.startsWith("/pptSign/analysis2") -> {
            analysisOrder += "analysis2"
            capturedAnalysis2Code = request.requestUrl?.queryParameter("code").orEmpty()
            MockResponse().setResponseCode(200).setBody("success")
          }
          path.startsWith("/pptSign/analysis") -> {
            analysisOrder += "analysis"
            capturedAnalysisAid = request.requestUrl?.queryParameter("aid").orEmpty()
            MockResponse().setResponseCode(200).setBody(
              """$.ajax({type:'get',url:'/pptSign/analysis2?DB_STRATEGY=RANDOM&code='+'935970b4086e7f43f0d1885795633b54',success:function(res){}});""",
            )
          }
          path.startsWith("/pptSign/stuSignajax") -> {
            analysisOrder += "stuSignajax"
            stuSignCallCount += 1
            lastSignMethod = request.method.orEmpty()
            lastSignRequestUrl = request.requestUrl?.toString().orEmpty()
            lastSignFormBody = request.body.readUtf8()
            lastSignUa = request.getHeader("User-Agent").orEmpty()
            lastSignOrigin = request.getHeader("Origin").orEmpty()
            lastSignReferer = request.getHeader("Referer").orEmpty()
            val formUrl = okhttp3.HttpUrl.Companion.run { "https://example.test/?$lastSignFormBody".toHttpUrl() }
            capturedDeviceCodes += formUrl.queryParameter("deviceCode").orEmpty()
            MockResponse().setResponseCode(200).setBody(stuSignBody)
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    // 1. Verify POST form locationResult + mockData, App UA with schild, Origin/Referer, and preSign -> analysis -> analysis2 -> stuSignajax handshake
    val okRes = engine.submitLocationSignIn(
      activeId = "7001",
      latitude = 39.064,
      longitude = 117.110,
      address = "",
      courseId = "666",
      clazzId = "777",
    )
    assertTrue(okRes.isSuccess)
    assertEquals(1, stuSignCallCount)
    assertEquals("POST", lastSignMethod)
    assertFalse(lastSignRequestUrl.contains("activeId="))
    assertEquals(listOf("preSign", "analysis", "analysis2", "stuSignajax"), analysisOrder)
    assertEquals("7001", capturedAnalysisAid)
    assertEquals("935970b4086e7f43f0d1885795633b54", capturedAnalysis2Code)
    assertEquals("chk_env_9981", engine.extractAnalysisCode("var code = 'chk_env_9981';"))
    assertEquals("inline_abc123", engine.extractAnalysisCode("url:'/pptSign/analysis2?DB_STRATEGY=RANDOM&code=inline_abc123'"))
    assertTrue(lastSignUa.contains("ChaoXingStudy"))
    assertTrue(lastSignUa.contains("(schild:"))
    assertTrue(lastSignUa.contains("Language/zh_CN"))
    assertTrue(lastSignOrigin.startsWith("http://"))
    assertTrue(lastSignReferer.contains("/newsign/preSign"))
    assertTrue(lastSignReferer.contains("activePrimaryId=7001"))
    val parsedForm = okhttp3.HttpUrl.Companion.run { "https://example.test/?$lastSignFormBody".toHttpUrl() }
    assertEquals("7001", parsedForm.queryParameter("activeId"))
    assertEquals("666", parsedForm.queryParameter("courseId"))
    assertEquals("1", parsedForm.queryParameter("ifTiJiao"))
    assertEquals("0", parsedForm.queryParameter("isTeacherViewOpen"))
    assertEquals("-1", parsedForm.queryParameter("vpProbability"))
    assertEquals("", parsedForm.queryParameter("vpStrategy"))
    assertEquals("", parsedForm.queryParameter("validate"))
    assertEquals("天津工业大学第一公教", parsedForm.queryParameter("address"))
    assertEquals("测试同学", parsedForm.queryParameter("name"))
    val firstDeviceCode = parsedForm.queryParameter("deviceCode").orEmpty()
    assertTrue(firstDeviceCode.length >= 24)
    val locJson = parsedForm.queryParameter("locationResult").orEmpty()
    assertTrue(locJson.contains("\"result\":1"))
    assertTrue(locJson.contains("\"address\":\"天津工业大学第一公教\""))
    assertTrue(locJson.contains("\"latitude\":"))
    assertTrue(locJson.contains("\"longitude\":"))
    assertTrue(locJson.contains("\"mockData\":{\"strategy\":0,\"probability\":-1}"))

    // 2. Verify locationAuthError_LCR007 maps to ChaoxingSignInWebFallbackException with distance hint & stable deviceCode
    stuSignBody = "locationAuthError_LCR007"
    val lcrRes = engine.submitLocationSignIn(
      activeId = "7002",
      latitude = 39.090,
      longitude = 117.140,
      address = "天津市西青区宾水西道399号",
      courseId = "666",
      clazzId = "777",
    )
    assertTrue(lcrRes.isFailure)
    assertEquals(2, capturedDeviceCodes.size)
    assertEquals(capturedDeviceCodes[0], capturedDeviceCodes[1])
    val lcrErr = lcrRes.exceptionOrNull()
    assertTrue(lcrErr is ChaoxingSignInWebFallbackException)
    assertEquals("LCR007", (lcrErr as ChaoxingSignInWebFallbackException).errorCode)
    assertTrue(lcrErr.message.orEmpty().contains("LCR007"))
    assertTrue(lcrErr.message.orEmpty().contains("距指定点"))
    assertTrue(lcrErr.message.orEmpty().contains("150m"))

    // 3. Verify preSign already-signed HTML short-circuits without hitting stuSignajax
    val callsBeforeShortCircuit = stuSignCallCount
    preSignBody = "<html><body><div>您已签到过了</div></body></html>"
    val shortRes = engine.submitLocationSignIn("7003", 39.064, 117.110, "天津工业大学", "666", "777")
    assertTrue(shortRes.isSuccess)
    assertEquals("你已完成过本次签到", shortRes.getOrThrow())
    assertEquals(callsBeforeShortCircuit, stuSignCallCount)

    // 4. Verify photo/face requirement in getPPTActiveInfo fast-falls back to official page
    preSignBody = "<html><body><button>立即签到</button></body></html>"
    activeInfoBody = """{"result":1,"data":{"otherId":4,"ifphoto":1,"openCheckFaceFlag":0}}"""
    val photoRes = engine.submitLocationSignIn("7004", 39.064, 117.110, "天津工业大学", "666", "777")
    assertTrue(photoRes.isFailure)
    assertTrue(photoRes.exceptionOrNull() is ChaoxingSignInWebFallbackException)
    assertEquals(callsBeforeShortCircuit, stuSignCallCount)

    // 5. Verify reply classifier covers PCR007, errorLocation, ENV_ABNORMAL, fail-need-qrcode, checkFace_, and bare fail
    val pcrErr = runCatching { engine.interpretSignInReply("photoAuthError_PCR007") }.exceptionOrNull()
    assertTrue(pcrErr is ChaoxingSignInWebFallbackException)
    assertEquals("PCR007", (pcrErr as ChaoxingSignInWebFallbackException).errorCode)
    val envErr = runCatching { engine.interpretSignInReply("签到环境异常，请重新进入签到页") }.exceptionOrNull()
    assertTrue(envErr is ChaoxingSignInWebFallbackException)
    assertEquals("ENV_ABNORMAL", (envErr as ChaoxingSignInWebFallbackException).errorCode)
    val rangeErr = runCatching { engine.interpretSignInReply("errorLocation") }.exceptionOrNull()
    assertTrue(rangeErr is ChaoxingSignInWebFallbackException)
    val failErr = runCatching { engine.interpretSignInReply("fail") }.exceptionOrNull()
    assertTrue(failErr is ChaoxingSignInWebFallbackException)
    val faceErr = runCatching { engine.interpretSignInReply("checkFace_abc123") }.exceptionOrNull()
    assertTrue(faceErr is ChaoxingSignInWebFallbackException)
    assertEquals("SECURITY_VERIFY", (faceErr as ChaoxingSignInWebFallbackException).errorCode)
    val qrRequiredErr = runCatching { engine.interpretSignInReply("fail-need-qrcode") }.exceptionOrNull()
    assertTrue(qrRequiredErr is IllegalStateException)
    assertTrue(qrRequiredErr?.message.orEmpty().contains("二维码"))
  }

  @Test
  fun courseReader_usesMobileAppUaAndBuildsOrderedChapterOutline() = runBlocking {
    val reader = ChaoxingCourseReader(httpClient, cookieStore, vault, moocApiBase = baseUrl, mooc2Base = baseUrl)
    var observedUa = ""

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        observedUa = request.getHeader("User-Agent").orEmpty()
        return MockResponse()
          .setResponseCode(200)
          .setBody(
            """
            {"data":[{"id":777,"course":{"data":[{"id":666,"knowledge":{"data":[
              {"id":20,"name":"1.2 函数的极限","indexorder":2,"parentnodeid":10,"layer":2,"label":"1.2"},
              {"id":10,"name":"第一章 函数与极限","indexorder":1,"parentnodeid":0,"layer":1,"label":"1"},
              {"id":11,"name":"1.1 映射与函数","indexorder":1,"parentnodeid":10,"layer":2,"label":"1.1"}
            ]}}]}}]}
            """.trimIndent(),
          )
      }
    }

    val course = ChaoxingCourse(courseId = "666", clazzId = "777", cpi = "888", courseName = "高等数学")
    val chapters = reader.fetchChapterTree(course).getOrThrow()
    assertTrue(observedUa.contains("com.chaoxing.mobile"))
    assertEquals(3, chapters.size)
    assertEquals(listOf("10", "11", "20"), chapters.map { it.id })
    assertEquals("1.1 映射与函数", chapters[1].name)
  }

  @Test
  fun workEngine_followsSubLinkAndParsesStructuredQuestionsScoreAttachmentsAndRedo() = runBlocking {
    val baseUrl = server.url("").toString().trimEnd('/')
    val engine = ChaoxingWorkEngine(
      httpClient = httpClient,
      cookieStore = cookieStore,
      vault = vault,
      moocApiBase = baseUrl,
    )
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/mooc-ans/work/phone/task-work") -> MockResponse()
            .setResponseCode(200)
            .setBody("""<html><body><a href="/mooc2/work/dowork?workId=901">进入作业</a></body></html>""")
          path.startsWith("/mooc2/work/dowork") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              <html><body>
                <h1 class="mark_title">高数期中试卷重做</h1>
                <div class="finalScore">92</div>
                <div class="py_txt">教师评语：步骤清晰，注意极限符号书写。</div>
                <a class="attach" href="/files/midterm_guide.pdf">期中复习提纲.pdf</a>
                <div class="questionLi">
                  <h3 class="mark_name"><span class="colorShallow">(单选题)</span> 1. 求 lim(x->0) sin(x)/x 的值（10分）</h3>
                  <div class="stem_answer">
                    <div class="answer_p">A. 0</div>
                    <div class="answer_p">B. 1</div>
                  </div>
                  <div class="mark_answer"><span class="stuAnswerContent">我的答案：B</span></div>
                </div>
                <div class="questionLi">
                  <h3 class="mark_name"><span class="colorShallow">(简答题)</span> 2. 证明罗尔中值定理（20分）</h3>
                  <textarea name="answer_2"></textarea>
                </div>
                <a href="/work/phone/redo?id=901">重新作答</a>
              </body></html>
              """.trimIndent(),
            )
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val todo = ChaoxingTodoItem(
      id = "work_901",
      courseId = "666",
      courseName = "高等数学",
      title = "高数期中试卷重做",
      statusLabel = "已完成",
      deadlineText = "剩余2天",
      detailUrl = "$baseUrl/mooc-ans/work/phone/task-work?workId=901",
    )
    val detail = engine.fetchWorkDetail(todo).getOrThrow()
    assertEquals("高数期中试卷重做", detail.title)
    assertEquals("92分", detail.scoreText)
    assertEquals("步骤清晰，注意极限符号书写。", detail.teacherComment)
    assertEquals(2, detail.questions.size)
    assertEquals("单选题", detail.questions[0].typeLabel)
    assertEquals("10分", detail.questions[0].scoreText)
    assertEquals(listOf("A. 0", "B. 1"), detail.questions[0].options)
    assertEquals("B", detail.questions[0].myAnswer)
    assertEquals(1, detail.attachments.size)
    assertEquals("PDF", detail.attachments[0].fileType)
    assertTrue(detail.isExamLike)
    assertFalse(detail.canNativeSubmit)
    assertTrue(detail.canRedo)
  }

  @Test
  fun workEngine_followsMobileDoHomeWorkAndSubmitsCloudDraftAndFinalWork() = runBlocking {
    val baseUrl = server.url("").toString().trimEnd('/')
    val engine = ChaoxingWorkEngine(
      httpClient = httpClient,
      cookieStore = cookieStore,
      vault = vault,
      moocApiBase = baseUrl,
    )
    val capturedSubmitBodies = mutableListOf<String>()
    val capturedSubmitPaths = mutableListOf<String>()
    var submitCallIndex = 0
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/mooc-ans/work/phone/task-work") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              <html><head><script>
                var _CP_ = '/mooc-ans';
                function gotodo() {
                  var url = location.origin + _CP_ + "/work/phone/doHomeWork?courseId=666&workId=902&cpi=888&workAnswerId=7001&classId=777&enc=abc";
                }
              </script></head><body><div class="startBtn">开始作答</div></body></html>
              """.trimIndent(),
            )
          path.startsWith("/mooc-ans/work/phone/doHomeWork") -> MockResponse()
            .setResponseCode(200)
            .setBody(
              """
              <html><body>
                <h1 class="workTitle">第三章课后作业</h1>
                <form id="form1" action="#">
                  <input type="hidden" name="courseId" value="666"/>
                  <input type="hidden" name="classId" value="777"/>
                  <input type="hidden" name="workRelationId" value="902"/>
                  <input type="hidden" name="workRelationAnswerId" value="7001"/>
                  <input type="hidden" name="encWork" value="enc_abc"/>
                  <input type="hidden" name="workTimesEnc" value="wt_xyz"/>
                  <input type="hidden" name="tempSave" value="false"/>
                  <div class="wid750 singleQuesId">
                    <input type="hidden" name="type50001" value="0"/>
                    <input type="hidden" name="score50001" value="10"/>
                    <input type="hidden" name="answer50001" value=""/>
                    <div class="timuStyle">1. 以下哪项是无理数？</div>
                    <div class="stem_answer">
                      <div class="answerBg" data="A">A. 2</div>
                      <div class="answerBg" data="B">B. π</div>
                    </div>
                  </div>
                  <div class="wid750 singleQuesId">
                    <input type="hidden" name="type50002" value="1"/>
                    <input type="hidden" name="score50002" value="10"/>
                    <input type="hidden" name="answer50002" value=""/>
                    <div class="timuStyle">2. 以下哪些函数连续？</div>
                    <div class="stem_answer">
                      <div class="answerBg" data="A">A. sin(x)</div>
                      <div class="answerBg" data="B">B. 1/x</div>
                      <div class="answerBg" data="C">C. cos(x)</div>
                    </div>
                  </div>
                  <div class="wid750 singleQuesId">
                    <input type="hidden" name="type50003" value="3"/>
                    <input type="hidden" name="score50003" value="5"/>
                    <input type="hidden" name="answer50003" value=""/>
                    <div class="timuStyle">3. 可导必连续。</div>
                  </div>
                  <div class="wid750 singleQuesId">
                    <input type="hidden" name="type50004" value="4"/>
                    <input type="hidden" name="score50004" value="20"/>
                    <input type="hidden" name="answer50004" value=""/>
                    <div class="timuStyle">4. 简述导数的几何意义。</div>
                    <textarea name="answer50004"></textarea>
                  </div>
                </form>
                <script>
                  function submitWork() { var u = _CP_ + '/work/addStudentWorkNew'; }
                </script>
              </body></html>
              """.trimIndent(),
            )
          path.startsWith("/mooc-ans/work/addStudentWorkNew") -> {
            capturedSubmitPaths += path
            capturedSubmitBodies += request.body.readUtf8()
            submitCallIndex++
            when (submitCallIndex) {
              1 -> MockResponse().setResponseCode(200).setBody("""{"status":true,"msg":"暂存成功"}""")
              2 -> MockResponse().setResponseCode(200).setBody("""{"status":true,"msg":"提交成功"}""")
              else -> MockResponse().setResponseCode(200).setBody("""{"status":false,"msg":"请先完成验证码安全验证"}""")
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val todo = ChaoxingTodoItem(
      id = "work_902",
      courseId = "666",
      courseName = "高等数学",
      title = "第三章课后作业",
      statusLabel = "未交",
      deadlineText = "剩余3天",
      detailUrl = "$baseUrl/mooc-ans/work/phone/task-work?taskrefId=902",
    )

    val detail = engine.fetchWorkDetail(todo).getOrThrow()
    assertTrue(detail.canNativeSubmit)
    assertFalse(detail.isExamLike)
    assertEquals(4, detail.questions.size)
    assertEquals("50001", detail.questions[0].questionId)
    assertEquals("50004", detail.questions[3].questionId)
    assertEquals(2, detail.questions[2].optionItems.size)

    val answers = mapOf(
      "50001" to "B",
      "50002" to "CA",
      "50003" to "true",
      "50004" to "曲线在该点切线的斜率",
    )

    val saveOutcome = engine.submitWork(detail, answers, tempSave = true).getOrThrow()
    assertTrue(saveOutcome.success)
    assertTrue(saveOutcome.isTempSave)
    assertTrue(capturedSubmitPaths[0].contains("_classId=777"))
    assertTrue(capturedSubmitPaths[0].contains("courseid=666"))
    assertTrue(capturedSubmitPaths[0].contains("token=enc_abc"))
    assertTrue(capturedSubmitPaths[0].contains("totalQuestionNum=4"))
    assertTrue(capturedSubmitPaths[0].contains("tempsave=1"))
    assertTrue(capturedSubmitPaths[0].contains("cpi=888"))
    assertTrue(capturedSubmitBodies[0].contains("tempSave=true"))
    assertTrue(capturedSubmitBodies[0].contains("pyFlag=1"))
    assertTrue(capturedSubmitBodies[0].contains("answer50001=B"))
    assertTrue(capturedSubmitBodies[0].contains("answer50002=AC"))
    assertTrue(capturedSubmitBodies[0].contains("answer50003=true"))
    assertTrue(capturedSubmitBodies[0].contains("encWork=enc_abc"))

    val submitOutcome = engine.submitWork(detail, answers, tempSave = false).getOrThrow()
    assertTrue(submitOutcome.success)
    assertFalse(submitOutcome.isTempSave)
    assertTrue(capturedSubmitPaths[1].contains("token=enc_abc"))
    assertFalse(capturedSubmitPaths[1].contains("tempsave=1"))
    assertTrue(capturedSubmitBodies[1].contains("tempSave=false"))
    assertTrue(capturedSubmitBodies[1].contains("pyFlag="))

    val captchaOutcome = engine.submitWork(detail, answers, tempSave = false).getOrThrow()
    assertFalse(captchaOutcome.success)
    assertTrue(captchaOutcome.requiresWebFallback)

    // Verify exam-titled normal homework is NOT hard-blocked (advisory warning + user self-confirmation)
    val examTitledTodo = todo.copy(title = "26-27-1期中试卷练习")
    val examTitledDetail = engine.fetchWorkDetail(examTitledTodo).getOrThrow()
    assertTrue(examTitledDetail.canNativeSubmit)
    assertTrue(examTitledDetail.isExamLike)
    assertTrue(examTitledDetail.nativeFallbackReason.contains("自行核对"))

    // Verify image-only math question stems are preserved (never dropped) and todo.title is not overwritten by <h2>
    val imageOnlyHtml = """
      <html><body>
        <h2>1. 简答题</h2>
        <form id="form1" action="#">
          <input type="hidden" name="courseId" value="666"/>
          <input type="hidden" name="workRelationId" value="903"/>
          <input type="hidden" name="workRelationAnswerId" value="7002"/>
          <div class="wid750 singleQuesId">
            <input type="hidden" name="type60001" value="4"/>
            <input type="hidden" name="answer60001" value=""/>
            <div class="timuStyle"><img src="/ananas/pic/q1.png"/></div>
            <textarea name="answer60001"></textarea>
          </div>
        </form>
      </body></html>
    """.trimIndent()
    val imgDetail = engine.parseWorkDetailHtml(
      html = imageOnlyHtml,
      finalUrl = "$baseUrl/mooc-ans/work/phone/doHomeWork?workId=903",
      todo = examTitledTodo,
    )
    assertEquals("26-27-1期中试卷练习", imgDetail.title)
    assertEquals(1, imgDetail.questions.size)
    assertEquals(1, imgDetail.questions[0].stemImages.size)
    assertTrue(imgDetail.canNativeSubmit)
  }

  @Test
  fun `work engine splits graded review zones filters checkmark icons sums total score and uploads short answer attachment`() = runBlocking {
    var uploadHit = false
    var submittedBody = ""
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/mooc-ans/upload/work-file") -> {
            uploadHit = true
            MockResponse()
              .setResponseCode(200)
              .setBody("""{"status":true,"url":"$baseUrl/ananas/pic/solution.jpg","objectId":"obj_99"}""")
          }
          path.startsWith("/mooc-ans/work/addStudentWorkNew") -> {
            submittedBody = request.body.readUtf8()
            MockResponse().setResponseCode(200).setBody("""{"status":true,"msg":"提交成功"}""")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val engine = ChaoxingWorkEngine(httpClient = httpClient, moocApiBase = baseUrl)
    val gradedHtml = """
      <html><body>
        <div class="Py_mian">
          <div class="timuStyle">
            (单选题，4 分) 面对AIGC带来的职业变革，个人应()。
            A.提升人机协作能力和AI素养
            B.拒绝使用AI工具
            C.仅固守单一技能
            D.等待行业自行变化
            教师批阅 我的答案：A :提升人机协作能力和AI素养； 得 4 分
            <img src="/images/work/right_check.png" alt="right" width="24" height="24"/>
          </div>
        </div>
        <div class="Py_mian">
          <div class="timuStyle">
            (单选题，4 分) 大模型与AIGC的关系本质上是()。
            A.并列无关
            B.大模型是AIGC的核心驱动底座
            C.互为替代
            D.完全等同
            教师批阅 我的答案：B :大模型是AIGC的核心驱动底座； 得 4 分
            <img src="/images/work/dui_icon.png"/>
          </div>
        </div>
      </body></html>
    """.trimIndent()

    val completedTodo = ChaoxingTodoItem(
      id = "work_graded_1",
      courseId = "666",
      courseName = "人工智能与计算思维导论",
      title = "第七章 AIGC应用与实践作业",
      statusLabel = "已完成",
      deadlineText = "剩余138小时",
      detailUrl = "$baseUrl/mooc-ans/work/phone/selectWorkQuestionYiPiYue?workId=1&isReport=false",
    )

    val gradedDetail = engine.parseWorkDetailHtml(
      html = gradedHtml,
      finalUrl = completedTodo.detailUrl,
      todo = completedTodo,
    )
    assertEquals("8 / 8分", gradedDetail.scoreText)
    assertEquals(2, gradedDetail.questions.size)
    val q1 = gradedDetail.questions[0]
    assertEquals("单选题", q1.typeLabel)
    assertEquals("4分", q1.scoreText)
    assertEquals("4分", q1.earnedScoreText)
    assertEquals(true, q1.isCorrect)
    assertEquals("面对AIGC带来的职业变革，个人应()。", q1.stemText)
    assertEquals(4, q1.optionItems.size)
    assertEquals("A", q1.optionItems[0].key)
    assertEquals("提升人机协作能力和AI素养", q1.optionItems[0].text)
    assertTrue(q1.myAnswer.startsWith("A"))
    assertFalse(q1.myAnswer.contains("得 4 分"))
    assertTrue(q1.stemImages.isEmpty())

    // Verify dynamic workExamUploadUrl upload + SHORT_ANSWER attachment submission HTML
    val pendingHtml = """
      <html><body>
        <form id="form1" action="#">
          <input type="hidden" name="courseId" value="666"/>
          <input type="hidden" name="workRelationId" value="910"/>
          <input type="hidden" name="workRelationAnswerId" value="7010"/>
          <input type="hidden" name="workExamUploadUrl" value="/mooc-ans/upload/work-file"/>
          <input type="hidden" name="currentUploadEnc" value="up_enc_1"/>
          <div class="wid750 singleQuesId">
            <input type="hidden" name="type80001" value="4"/>
            <div class="timuStyle">1. 请上传解题过程照片并简要说明思路。</div>
            <textarea name="answer80001"></textarea>
          </div>
        </form>
      </body></html>
    """.trimIndent()
    val pendingTodo = completedTodo.copy(id = "work_pending_1", statusLabel = "未交")
    val pendingDetail = engine.parseWorkDetailHtml(
      html = pendingHtml,
      finalUrl = "$baseUrl/mooc-ans/work/phone/doHomeWork?workId=910",
      todo = pendingTodo,
    )
    val uploaded = engine.uploadWorkAttachment(
      detail = pendingDetail,
      fileName = "solution.jpg",
      mimeType = "image/jpeg",
      bytes = byteArrayOf(1, 2, 3, 4),
    ).getOrThrow()
    assertTrue(uploadHit)
    assertEquals("solution.jpg", uploaded.name)
    assertEquals("$baseUrl/ananas/pic/solution.jpg", uploaded.url)

    val submitRes = engine.submitWork(
      detail = pendingDetail,
      answers = mapOf("80001" to "见附件\n[[ATTACH:${uploaded.name}|${uploaded.url}]]"),
      tempSave = false,
    ).getOrThrow()
    assertTrue(submitRes.success)
    assertTrue(submittedBody.contains("solution.jpg"))
    assertFalse(submittedBody.contains("workExamUploadUrl"))

    // Verify OCR popup noise removal + student answer images + teacher feedback not misclassified as reference answer
    val shortGradedHtml = """
      <html><body>
        <div class="Py_mian">
          <div class="newZy_TItle">1. 简答题</div>
          <div class="timuStyle">
            简答题 识别 识别中... 公式预览 识别结果 重新拍照 确定 提交
            <img src="/star3/origin/exam_page.jpg"/>
          </div>
          <div class="Py_answer">
            教师批阅
            <img src="/star3/origin/my_solution.jpg"/>
          </div>
          <div class="Py_tk">教师批语：你本次作答仅完成了2道不定积分的计算</div>
          <span class="getScore">10分</span>
        </div>
        <div class="Py_mian">
          <div class="timuStyle">
            (填空题，4 分) AIGC促使劳动者从重复性劳动向____性、创造性劳动转变。 知识
          </div>
          <span class="getScore">0分</span>
        </div>
      </body></html>
    """.trimIndent()
    val shortGraded = engine.parseWorkDetailHtml(
      html = shortGradedHtml,
      finalUrl = completedTodo.detailUrl,
      todo = completedTodo.copy(title = "4.4分部积分法"),
    )
    assertEquals(2, shortGraded.questions.size)
    val sq = shortGraded.questions[0]
    assertEquals("简答题", sq.typeLabel)
    assertEquals("（图片题干，见下方题目图片）", sq.stemText)
    assertEquals(1, sq.stemImages.size)
    assertEquals("", sq.myAnswer)
    assertEquals(1, sq.myAnswerImages.size)
    assertEquals("", sq.correctAnswer)
    assertTrue(sq.analysisText.startsWith("教师批语："))

    val fq = shortGraded.questions[1]
    assertEquals("AIGC促使劳动者从重复性劳动向____性、创造性劳动转变。", fq.stemText)
    assertEquals("知识", fq.myAnswer)
  }

  @Test
  fun `work engine extracts out-of-form upload url preserves hop redo partitions teacher formula images and ignores score deadlines`() = runBlocking {
    var uploadHit = false
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/mooc-ans/work/phone/task-work") -> MockResponse().setResponseCode(200).setBody(
            """
            <html><body>
              <div class="tmTimeNew">截止时间：2026-12-25 23:59</div>
              <script>
                function redo() { var u = _CP_ + '/work/phone/redo?workId=909&courseId=666'; }
                function look() { var url = location.origin + _CP_ + '/work/phone/selectWorkQuestionYiPiYue?workId=909&courseId=666'; }
              </script>
              <a href="javascript:redo()">重做作业</a>
            </body></html>
            """.trimIndent(),
          )
          path.startsWith("/mooc-ans/work/phone/selectWorkQuestionYiPiYue") && !path.contains("isReport=false") -> MockResponse().setResponseCode(200).setBody(
            """
            <html><head><title>作业报告</title></head><body>
              <div class="zwork_info">4.4分部积分法 · 作业已批阅，请查看逐题批阅详情与教师评语</div>
              <div class="finalScore">10</div>
              <script>var detail = '/work/phone/selectWorkQuestionYiPiYue?workId=909&courseId=666&isReport=false';</script>
            </body></html>
            """.trimIndent(),
          )
          path.startsWith("/mooc-ans/work/phone/selectWorkQuestionYiPiYue") -> MockResponse().setResponseCode(200).setBody(
            """
            <html><body>
              <div class="Py_mian">
                <div class="timuStyle">
                  (简答题，100分) 请完成课后分部积分练习。
                  <div class="unstructured_student">
                    我的答案：<img src="/star3/origin/student_handwriting.jpg"/>
                  </div>
                  <div class="unstructured_teacher">
                    教师批语：第一题结果为 <img src="/star3/origin/teacher_formula_xe.png"/> 推导合理。
                  </div>
                  <span class="getScore">10分</span>
                </div>
              </div>
            </body></html>
            """.trimIndent(),
          )
          path.startsWith("/upload/out-of-form") -> {
            uploadHit = true
            MockResponse().setResponseCode(200).setBody("""{"status":true,"url":"$baseUrl/star3/origin/uploaded_note.jpg"}""")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val engine = ChaoxingWorkEngine(httpClient = httpClient, moocApiBase = baseUrl)
    val completedTodo = ChaoxingTodoItem(
      id = "work_909",
      courseId = "666",
      courseName = "高数",
      title = "4.4分部积分法",
      statusLabel = "已完成",
      isCompleted = true,
      detailUrl = "$baseUrl/mooc-ans/work/phone/task-work?workId=909&courseId=666",
    )

    val detail = engine.fetchWorkDetail(completedTodo).getOrThrow()
    // Hop 0 redo capability & URL + live deadline preserved across Hop 2 isReport=false
    assertTrue(detail.canRedo)
    assertTrue(detail.hiddenFormFields["_redoUrl"].orEmpty().contains("/work/phone/redo"))
    assertEquals("2026-12-25 23:59", detail.deadlineText)

    // Student photo goes to Zone 2 (myAnswerImages); teacher formula image excluded from Zone 1 & Zone 2
    assertEquals(1, detail.questions.size)
    val q = detail.questions[0]
    assertTrue(q.stemImages.isEmpty())
    assertEquals(1, q.myAnswerImages.size)
    assertTrue(q.myAnswerImages[0].contains("student_handwriting.jpg"))
    assertFalse(q.myAnswerImages.any { it.contains("teacher_formula_xe.png") })

    // Out-of-form id-only hidden upload input + JS uploadEnc extraction
    val outOfFormHtml = """
      <html><body>
        <input type="hidden" id="workExamUploadUrl" value="$baseUrl/upload/out-of-form"/>
        <script>var currentUploadEnc = "enc_js_token";</script>
        <form id="form1" action="#">
          <input type="hidden" name="courseId" value="666"/>
          <input type="hidden" name="workRelationId" value="910"/>
          <input type="hidden" name="workRelationAnswerId" value="810"/>
          <div class="singleQuesId">
            <input type="hidden" name="type70001" value="4"/>
            <div class="timuStyle">简答题正文</div>
            <textarea name="answer70001"></textarea>
          </div>
        </form>
      </body></html>
    """.trimIndent()
    val pendingDetail = engine.parseWorkDetailHtml(
      html = outOfFormHtml,
      finalUrl = "$baseUrl/mooc-ans/work/phone/doHomeWork?workId=910",
      todo = completedTodo.copy(id = "work_910", isCompleted = false, statusLabel = "未交"),
    )
    assertEquals("$baseUrl/upload/out-of-form", pendingDetail.hiddenFormFields["workExamUploadUrl"])
    assertEquals("enc_js_token", pendingDetail.hiddenFormFields["currentUploadEnc"])
    val uploaded = engine.uploadWorkAttachment(
      detail = pendingDetail,
      fileName = "solution.jpg",
      mimeType = "image/jpeg",
      bytes = byteArrayOf(1, 2, 3, 4),
    ).getOrThrow()
    assertTrue(uploadHit)
    assertTrue(uploaded.url.contains("uploaded_note.jpg"))

    // Verify dynamic ServerHost.js external script resolution when workExamUploadUrl input value is empty
    var scriptUploadHit = false
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/mooc-ans/work/phone/doHomeWork") -> MockResponse().setResponseCode(200).setBody(
            """
            <html><head><script src="/mooc-ans/js/ServerHost.js"></script></head><body>
              <form id="form1" action="#">
                <input type="hidden" id="workExamUploadUrl" name="workExamUploadUrl" value=""/>
                <input type="hidden" name="courseId" value="666"/>
                <input type="hidden" name="workRelationId" value="911"/>
                <input type="hidden" name="workRelationAnswerId" value="811"/>
                <input type="hidden" name="currentUploadEnc" value="enc_srv_1"/>
                <div class="singleQuesId">
                  <input type="hidden" name="type70002" value="4"/>
                  <div class="timuStyle">简答题</div>
                  <textarea name="answer70002"></textarea>
                </div>
              </form>
              <script>function uploadFile() { var u = ServerHost.uploadDomain + "/edit/uploadBase64?uid=12345&enc2=abc999&t=1766000000&uploadtype=work"; }</script>
            </body></html>
            """.trimIndent(),
          )
          path.startsWith("/mooc-ans/js/ServerHost.js") -> MockResponse().setResponseCode(200).setBody(
            """window.ServerHost = { uploadDomain: location.protocol + "//${server.hostName}:${server.port}/upload-ans" };""",
          )
          path.startsWith("/upload-ans/edit/uploadBase64") -> {
            val reqBody = request.body.readUtf8()
            assertTrue(path.contains("enc2=abc999"))
            assertTrue(path.contains("uploadtype=work"))
            assertTrue(reqBody.contains("name=\"fileType\""))
            assertTrue(reqBody.contains("name=\"filePart\""))
            scriptUploadHit = true
            MockResponse().setResponseCode(200).setBody("""{"status":true,"url":"$baseUrl/star3/origin/from_serverhost.jpg","objectId":"obj_77"}""")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    val scriptDetail = engine.fetchWorkDetail(
      completedTodo.copy(
        id = "work_911",
        isCompleted = false,
        statusLabel = "未交",
        detailUrl = "$baseUrl/mooc-ans/work/phone/doHomeWork?workId=911",
      ),
    ).getOrThrow()
    assertTrue(scriptDetail.hiddenFormFields["workExamUploadUrl"].orEmpty().contains("/upload-ans/edit/uploadBase64"))
    val scriptUploaded = engine.uploadWorkAttachment(
      detail = scriptDetail,
      fileName = "handwriting.jpg",
      mimeType = "image/jpeg",
      bytes = byteArrayOf(5, 6, 7, 8),
    ).getOrThrow()
    assertTrue(scriptUploadHit)
    assertTrue(scriptUploaded.url.contains("from_serverhost.jpg"))

    // Verify mobile doNormalHomeWorkSubmit extraction and clean tempSave=true / false query construction
    val mobileSubmitPaths = mutableListOf<String>()
    val mobileSubmitBodies = mutableListOf<String>()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        if (path.startsWith("/mooc-ans/work/phone/doNormalHomeWorkSubmit")) {
          mobileSubmitPaths += path
          mobileSubmitBodies += request.body.readUtf8()
          return MockResponse().setResponseCode(200).setBody("""{"status":true,"msg":"保存成功"}""")
        }
        return MockResponse().setResponseCode(404)
      }
    }
    val mobileSubmitHtml = """
      <html><body>
        <form id="form1" action="#">
          <input type="hidden" name="courseId" value="666"/>
          <input type="hidden" name="classId" value="777"/>
          <input type="hidden" name="workRelationId" value="912"/>
          <input type="hidden" name="workRelationAnswerId" value="812"/>
          <input type="hidden" name="enc" value="enc_mobile_1"/>
          <div class="singleQuesId">
            <input type="hidden" name="type70003" value="4"/>
            <div class="timuStyle">移动端暂存与提交测试题</div>
            <textarea name="answer70003">&lt;p&gt;&lt;img src=&quot;$baseUrl/star3/origin/old_attach.jpg&quot; alt=&quot;old_attach.jpg&quot;/&gt;&lt;/p&gt;</textarea>
          </div>
        </form>
        <script>
          function submitWork(tempSave) {
            var ajax_url = _HOST_CP2_ + "/work/phone/doNormalHomeWorkSubmit?tempSave=" + tempSave;
          }
        </script>
      </body></html>
    """.trimIndent()
    val mobileDetail = engine.parseWorkDetailHtml(
      html = mobileSubmitHtml,
      finalUrl = "$baseUrl/mooc-ans/work/phone/doHomeWork?workId=912",
      todo = completedTodo.copy(id = "work_912", isCompleted = false, statusLabel = "未交"),
    )
    assertTrue(mobileDetail.submitUrl.contains("/mooc-ans/work/phone/doNormalHomeWorkSubmit"))
    // Clearing a previously saved short-answer attachment must send non-blank empty HTML (<p><br/></p>) so Chaoxing overwrites DB
    val clearTempRes = engine.submitWork(mobileDetail, mapOf("70003" to ""), tempSave = true).getOrThrow()
    assertTrue(clearTempRes.success)
    val finalRes = engine.submitWork(mobileDetail, mapOf("70003" to "正式内容"), tempSave = false).getOrThrow()
    assertTrue(finalRes.success)
    assertEquals("/mooc-ans/work/phone/doNormalHomeWorkSubmit?tempSave=true", mobileSubmitPaths[0])
    assertTrue(mobileSubmitBodies[0].contains("answer70003=%3Cp%3E%3Cbr%2F%3E%3C%2Fp%3E"))
    assertEquals("/mooc-ans/work/phone/doNormalHomeWorkSubmit?tempSave=false", mobileSubmitPaths[1])

    // Score-only text like "4分" or "100分" must never be parsed as a relative minute deadline
    val nowMs = 1_766_000_000_000L
    assertEquals(null, ChaoxingParser.parseDeadlineEpochMs("4分", nowMs))
    assertEquals(null, ChaoxingParser.parseDeadlineEpochMs("100分", nowMs))
    assertEquals(null, ChaoxingParser.parseDeadlineEpochMs("已截止", nowMs))
    assertTrue((ChaoxingParser.parseDeadlineEpochMs("剩余 10分钟", nowMs) ?: 0L) > nowMs)
  }

  @Test
  fun `work engine enforces visible redo only supports native redo mode and resolves video and ppt attachments`() = runBlocking {
    val baseUrl = server.url("").toString().trimEnd('/')
    val engine = ChaoxingWorkEngine(httpClient = httpClient, moocApiBase = baseUrl)

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/mooc-ans/work/phone/redo") -> MockResponse().setResponseCode(200).setBody(
            """
            <html><body>
              <form id="form1" action="#">
                <input type="hidden" name="courseId" value="666"/>
                <input type="hidden" name="classId" value="777"/>
                <input type="hidden" name="workRelationId" value="920"/>
                <input type="hidden" name="workRelationAnswerId" value="820"/>
                <input type="hidden" name="encWork" value="enc_redo_1"/>
                <div class="singleQuesId">
                  <input type="hidden" name="type90001" value="4"/>
                  <input type="hidden" name="answer90001" value="&lt;p&gt;上次作答&lt;/p&gt;&lt;p&gt;&lt;img src=&quot;$baseUrl/star3/origin/prev.jpg&quot; alt=&quot;prev.jpg&quot;/&gt;&lt;/p&gt;"/>
                  <div class="timuStyle">1. 请上传实验过程</div>
                  <textarea name="answer90001"></textarea>
                </div>
              </form>
            </body></html>
            """.trimIndent(),
          )
          path.startsWith("/mooc-ans/work/phone/selectWorkQuestionYiPiYue") -> MockResponse().setResponseCode(200).setBody(
            """
            <html><body>
              <script>function redo() { var u = _CP_ + '/work/phone/redo?workId=921'; }</script>
              <a href="javascript:redo()" style="display: none">重做作业</a>
              <div class="Py_mian">
                <div class="timuStyle">1. 请提交汇报视频与PPT</div>
                <div class="Py_answer">
                  <iframe class="ans-attach-online ans-insertvideo-online" data='{"objectid":"vid_obj_1","name":"实验演示.mp4","type":".mp4"}'></iframe>
                  <iframe class="ans-attach-online ans-insertdoc-online" data='{"objectid":"ppt_obj_2","name":"课程汇报.pptx","type":".pptx"}'></iframe>
                </div>
              </div>
            </body></html>
            """.trimIndent(),
          )
          path == "/ananas/status/vid_obj_1" -> MockResponse().setResponseCode(200).setBody(
            """{"filename":"实验演示.mp4","http":"$baseUrl/sv/vid_obj_1/demo.mp4"}""",
          )
          path == "/ananas/status/ppt_obj_2" -> MockResponse().setResponseCode(200).setBody(
            """{"filename":"课程汇报.pptx","pdf":"$baseUrl/sv/ppt_obj_2/slides.pdf","download":"$baseUrl/dl/slides.pptx"}""",
          )
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val completedLockedTodo = ChaoxingTodoItem(
      id = "work_921",
      courseId = "666",
      courseName = "高数",
      title = "课程汇报作业",
      statusLabel = "已完成",
      isCompleted = true,
      detailUrl = "$baseUrl/mooc-ans/work/phone/selectWorkQuestionYiPiYue?workId=921&isReport=false",
    )

    val lockedDetail = engine.fetchWorkDetail(completedLockedTodo).getOrThrow()
    // Dead <script> redo() + display:none button must NOT show canRedo=true
    assertFalse(lockedDetail.canRedo)
    assertFalse(lockedDetail.canNativeSubmit)

    // Embedded Chaoxing video & PPT attachments resolved via /ananas/status/<objectid>
    val atts = lockedDetail.questions.single().attachments
    assertEquals(2, atts.size)
    assertEquals("实验演示.mp4", atts[0].name)
    assertTrue(atts[0].url.endsWith("/demo.mp4"))
    assertEquals("MP4", atts[0].fileType)
    assertEquals("课程汇报.pptx", atts[1].name)
    assertTrue(atts[1].url.endsWith("/slides.pdf"))
    assertEquals("PPTX", atts[1].fileType)

    // Native redo mode enters editable form directly with canNativeSubmit=true and preserves prior attachment
    val redoDetail = engine.fetchWorkDetail(
      todo = completedLockedTodo.copy(id = "work_920"),
      forceRedo = true,
      explicitRedoUrl = "$baseUrl/mooc-ans/work/phone/redo?workId=920",
    ).getOrThrow()
    assertTrue(redoDetail.canNativeSubmit)
    assertEquals(1, redoDetail.questions.size)
    assertTrue(redoDetail.questions[0].myAnswer.contains("上次作答"))
    assertTrue(redoDetail.questions[0].myAnswer.contains("[[ATTACH:prev.jpg|"))
  }

  @Test
  fun `work engine fetches paginated single-question doHomeWork pages and submits each question cleanly`() = runBlocking {
    val baseUrl = server.url("").toString().trimEnd('/')
    val engine = ChaoxingWorkEngine(httpClient = httpClient, moocApiBase = baseUrl)

    val requestedIndices = mutableListOf<String>()
    val submitCalls = mutableListOf<Pair<String, String>>()
    fun paginatedPage(index: Int, qid: String, stem: String): String =
      """
      <html><body>
        <form id="form1" action="#">
          <input type="hidden" name="courseId" value="666"/>
          <input type="hidden" name="classId" value="777"/>
          <input type="hidden" name="workRelationId" value="930"/>
          <input type="hidden" name="workRelationAnswerId" value=""/>
          <input type="hidden" name="knowledgeid" value="1234"/>
          <input type="hidden" name="enc" value="enc_page_ok"/>
          <input type="hidden" name="source" value="0"/>
          <input type="hidden" name="vx" value="1"/>
          <input type="hidden" name="questionId" value="$qid"/>
          <input type="hidden" name="index" value="$index"/>
          <div class="singleQuesId">
            <input type="hidden" name="type$qid" value="4"/>
            <input type="hidden" name="score$qid" value="25"/>
            <div class="timuStyle">$stem</div>
            <textarea name="answer$qid"></textarea>
          </div>
        </form>
        <script>
          function getTheNextQuestion(n) {
            var s = parseInt(start) + n;
            var url = _HOST_CP2_ + "/work/phone/doHomeWork?courseId=" + courseId + "&index=" + s;
          }
          function submitWork(tempSave) {
            var ajax_url = _HOST_CP2_ + "/work/phone/doNormalHomeWorkSubmit?tempSave=" + tempSave;
          }
        </script>
      </body></html>
      """.trimIndent()

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/mooc-ans/work/phone/doHomeWork") -> {
            val idx = request.requestUrl?.queryParameter("index") ?: "0"
            requestedIndices += idx
            when (idx) {
              "0" -> MockResponse().setResponseCode(200).setBody(paginatedPage(0, "93001", "1. 简述第一题要点"))
              "1" -> MockResponse().setResponseCode(200).setBody(paginatedPage(1, "93002", "2. 简述第二题要点"))
              "2" -> MockResponse().setResponseCode(200).setBody(paginatedPage(2, "93003", "3. 简述第三题要点"))
              else -> MockResponse().setResponseCode(200).setBody(paginatedPage(0, "93001", "1. 简述第一题要点"))
            }
          }
          path.startsWith("/mooc-ans/work/phone/doNormalHomeWorkSubmit") -> {
            submitCalls += path to request.body.readUtf8()
            MockResponse().setResponseCode(200).setBody("""{"status":true,"data":"88930","msg":"保存成功"}""")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val todo = ChaoxingTodoItem(
      id = "work_930",
      courseId = "666",
      courseName = "高等数学",
      title = "多道简答题练习",
      statusLabel = "未交",
      detailUrl = "$baseUrl/mooc-ans/work/phone/doHomeWork?courseId=666&workId=930&classId=777&enc=enc_page_ok",
    )

    val detail = engine.fetchWorkDetail(todo).getOrThrow()
    assertEquals(3, detail.questions.size)
    assertEquals(listOf("93001", "93002", "93003"), detail.questions.map { it.questionId })
    assertEquals(listOf(1, 2, 3), detail.questions.map { it.index })
    assertEquals("true", detail.hiddenFormFields["_paginatedSingleMode"])
    assertEquals(listOf("0", "1", "2", "3"), requestedIndices)

    val answers = mapOf(
      "93001" to "第一题作答",
      "93002" to "第二题作答",
      "93003" to "第三题作答",
    )
    // Final submit should tempSave=true for Q1 & Q2, tempSave=false for Q3, and propagate workRelationAnswerId=88930
    val submitOutcome = engine.submitWork(detail, answers, tempSave = false).getOrThrow()
    assertTrue(submitOutcome.success)
    assertFalse(submitOutcome.isTempSave)
    assertEquals(3, submitCalls.size)
    assertEquals("/mooc-ans/work/phone/doNormalHomeWorkSubmit?tempSave=true", submitCalls[0].first)
    assertTrue(submitCalls[0].second.contains("questionId=93001"))
    assertTrue(submitCalls[0].second.contains("index=0"))
    assertEquals("/mooc-ans/work/phone/doNormalHomeWorkSubmit?tempSave=true", submitCalls[1].first)
    assertTrue(submitCalls[1].second.contains("questionId=93002"))
    assertTrue(submitCalls[1].second.contains("index=1"))
    assertTrue(submitCalls[1].second.contains("workRelationAnswerId=88930"))
    assertEquals("/mooc-ans/work/phone/doNormalHomeWorkSubmit?tempSave=false", submitCalls[2].first)
    assertTrue(submitCalls[2].second.contains("questionId=93003"))
    assertTrue(submitCalls[2].second.contains("index=2"))
    assertTrue(submitCalls[2].second.contains("workRelationAnswerId=88930"))

    // Simulate post-tempSave refresh where Chaoxing resumes directly at the last question (index=2)
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/mooc-ans/work/phone/doHomeWork") -> {
            val idx = request.requestUrl?.queryParameter("index") ?: "2"
            when (idx) {
              "0" -> MockResponse().setResponseCode(200).setBody(paginatedPage(0, "93001", "1. 简述第一题要点"))
              "1" -> MockResponse().setResponseCode(200).setBody(paginatedPage(1, "93002", "2. 简述第二题要点"))
              "2" -> MockResponse().setResponseCode(200).setBody(paginatedPage(2, "93003", "3. 简述第三题要点"))
              else -> MockResponse().setResponseCode(200).setBody(paginatedPage(2, "93003", "3. 简述第三题要点"))
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    val resumedDetail = engine.fetchWorkDetail(todo).getOrThrow()
    assertEquals(3, resumedDetail.questions.size)
    assertEquals(listOf("93001", "93002", "93003"), resumedDetail.questions.map { it.questionId })
    assertEquals(listOf(1, 2, 3), resumedDetail.questions.map { it.index })
    assertEquals("true", resumedDetail.hiddenFormFields["_paginatedSingleMode"])
  }

  private class InMemoryV16Vault : SecureVault {
    private val map = LinkedHashMap<String, String>()
    override suspend fun putString(key: String, value: String) { map[key] = value }
    override suspend fun getString(key: String): String? = map[key]
    override suspend fun remove(key: String) { map.remove(key) }
    override suspend fun clearAll() { map.clear() }
  }
}
