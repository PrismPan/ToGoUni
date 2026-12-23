package com.togouni.connector.parcel

import com.togouni.core.data.CampusHubStore
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.CourseSession
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.ParcelWaybillStatus
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.WalletSnapshot
import com.togouni.core.model.protocol.ParcelTrackingParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ParcelTrackingClientTest {

  private lateinit var server: MockWebServer
  private lateinit var okHttp: OkHttpClient

  private class InMemoryParcelStore : CampusHubStore {
    val pickups = LinkedHashMap<String, ParcelPickupItem>()
    val waybills = LinkedHashMap<String, ParcelWaybill>()
    var latestHealth: ConnectorHealth? = null

    override fun observeCourses(): Flow<List<CourseSession>> = emptyFlow()
    override fun observeWallet(): Flow<WalletSnapshot?> = emptyFlow()
    override fun observeUjingDevices(): Flow<List<UjingDevice>> = emptyFlow()
    override suspend fun getUjingDevicesOnce(): List<UjingDevice> = emptyList()
    override suspend fun saveUjingDevice(device: UjingDevice) {}
    override suspend fun deleteUjingDevice(deviceId: String) {}
    override fun observeChaoxingCourses(): Flow<List<ChaoxingCourse>> = emptyFlow()
    override fun observeChaoxingTodos(): Flow<List<ChaoxingTodoItem>> = emptyFlow()
    override fun observeChaoxingNotices(): Flow<List<ChaoxingNotice>> = emptyFlow()
    override suspend fun saveChaoxingData(
      courses: List<ChaoxingCourse>,
      todos: List<ChaoxingTodoItem>,
      notices: List<ChaoxingNotice>,
    ) {}
    override suspend fun saveSchedule(courses: List<CourseSession>, bells: List<BellSlot>) {}
    override suspend fun saveWallet(snapshot: WalletSnapshot, transactions: List<CardTransaction>) {}
    override suspend fun updateHealth(health: ConnectorHealth) {
      latestHealth = health
    }

    override suspend fun getParcelPickupItemsOnce(): List<ParcelPickupItem> = pickups.values.toList()
    override suspend fun upsertParcelPickupItem(item: ParcelPickupItem) {
      pickups[item.id] = item
    }
    override suspend fun upsertParcelPickupItems(items: List<ParcelPickupItem>) {
      items.forEach { pickups[it.id] = it }
    }
    override suspend fun updateParcelPickupStatus(
      id: String,
      status: ParcelPickupStatus,
      pickedUpAtEpochMs: Long?,
      updatedAtEpochMs: Long,
    ) {
      pickups[id]?.let {
        pickups[id] = it.copy(status = status, pickedUpAtEpochMs = pickedUpAtEpochMs, updatedAtEpochMs = updatedAtEpochMs)
      }
    }
    override suspend fun updateParcelPickupPinned(id: String, pinned: Boolean, updatedAtEpochMs: Long) {
      pickups[id]?.let { pickups[id] = it.copy(pinned = pinned, updatedAtEpochMs = updatedAtEpochMs) }
    }
    override suspend fun deleteParcelPickupItem(id: String) {
      pickups.remove(id)
    }

    override suspend fun getParcelWaybillsOnce(): List<ParcelWaybill> = waybills.values.toList()
    override suspend fun upsertParcelWaybill(item: ParcelWaybill) {
      waybills[item.waybillNumber] = item
    }
    override suspend fun deleteParcelWaybill(waybillNumber: String) {
      waybills.remove(waybillNumber)
    }
  }

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
    okHttp = OkHttpClient.Builder().build()
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  @Test
  fun baiduSessionAndExpressQueryPersistEventsAndSupportPickupBoardImport() = runTest {
    var capturedExpressReq: RecordedRequest? = null
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/s?") -> MockResponse()
            .setResponseCode(200)
            .addHeader("Bdqid", "0x9988776655")
            .addHeader("Set-Cookie", "BAIDUID=test_cookie_val; Path=/")
            .setBody("""<html><script>"https://alayn.baidu.com/express/appdetail/pc_express?query_from_srcid=51150&tokenV2=TokV2%2BABC%2F123456&com=yuantong"</script></html>""")

          path.startsWith("/express/appdetail/pc_express") -> {
            capturedExpressReq = request
            MockResponse()
              .setResponseCode(200)
              .setBody(
                """
                {
                  "status": 0,
                  "error_code": 0,
                  "msg": "",
                  "data": {
                    "state": "3",
                    "officalService": {"comCode": "yuantong", "comName": "圆通速递"},
                    "context": [
                      {
                        "ftime": "2026-12-20 14:20:00",
                        "desc": "【天津工业大学东苑菜鸟驿站】包裹已到站代收，取件码：18-2-3049",
                        "zone": "天津市"
                      },
                      {
                        "ftime": "2026-12-20 09:05:00",
                        "desc": "天津西青区派件员正在派送中",
                        "zone": "天津市"
                      }
                    ]
                  }
                }
                """.trimIndent(),
              )
          }

          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val base = server.url("/").toString().trimEnd('/')
    val client = ParcelTrackingClient(
      okHttpClient = okHttp,
      baiduSearchBaseUrl = base,
      baiduExpressBaseUrl = base,
      kuaidi100BaseUrl = base,
      minRequestIntervalMs = 0L,
    )
    val store = InMemoryParcelStore()
    val coordinator = ParcelCoordinator(store = store, trackingClient = client, clockMs = { 5_000_000L })

    val created = coordinator.addWaybillFromInput("YT0000000000001", label = "实验器材")
    assertNotNull(created)

    val result = coordinator.refreshWaybillTracking("YT0000000000001")
    assertEquals(ParcelTrackingFetchStatus.SUCCESS, result.fetchStatus)
    assertEquals("百度快递", result.sourceLabel)
    assertEquals(ParcelWaybillStatus.AT_STATION, result.waybillStatus)
    assertEquals(2, result.events.size)

    // Verify percent-encoded tokenV2 is preserved (NOT double-encoded to %252B) and cookie propagated
    val req = capturedExpressReq
    assertNotNull(req)
    val reqPath = req!!.path.orEmpty()
    assertTrue(reqPath.contains("qid=9988776655"))
    assertTrue(reqPath.contains("tokenV2=TokV2%2BABC%2F123456"))
    assertFalse(reqPath.contains("%252B"))
    assertTrue(req.getHeader("Cookie").orEmpty().contains("BAIDUID=test_cookie_val"))

    // Verify persisted Room snapshot & zero PII in health summary
    val saved = store.waybills["YT0000000000001"]!!
    assertEquals(ParcelWaybillStatus.AT_STATION, saved.status)
    assertEquals("18-2-3049", saved.pickupCode)
    assertEquals(2, ParcelTrackingParser.decodeEvents(saved.eventsJson).size)
    val healthSummary = store.latestHealth?.summary.orEmpty()
    assertFalse(healthSummary.contains("YT0000000000001"))
    assertFalse(healthSummary.contains("18-2-3049"))

    // One-tap import to Pickup Board & anti-backflow
    val importRes = coordinator.importArrivalPickupFromWaybill("YT0000000000001")
    assertEquals(1, importRes.addedCount)
    assertEquals(1, store.pickups.size)
    val pickup = store.pickups.values.first()
    assertEquals("18-2-3049", pickup.pickupCode)
    coordinator.markPickedUp(pickup.id)
    val reimportRes = coordinator.importArrivalPickupFromWaybill("YT0000000000001")
    assertEquals(0, reimportRes.addedCount)
    assertEquals(1, reimportRes.skippedArchivedCount)
  }

  @Test
  fun expiredBaiduSessionRetriesOnceWithFreshSessionAndNeverHitsKuaidi100Honeypot() = runTest {
    var searchCount = 0
    var kuaidiQueryHits = 0
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/s?") -> {
            searchCount++
            MockResponse()
              .setResponseCode(200)
              .addHeader("Bdqid", "0xaaa000$searchCount")
              .setBody("""<html>pc_express?query_from_srcid=51150&tokenV2=TokAttempt$searchCount&com=zhongtong</html>""")
          }
          path.startsWith("/express/appdetail/pc_express") -> {
            if (path.contains("TokAttempt1")) {
              MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":11005,"error_code":11005,"msg":"当前页面已过期，请刷新重试。","data":{"context":null}}""")
            } else {
              MockResponse()
                .setResponseCode(200)
                .setBody(
                  """{"status":0,"error_code":0,"data":{"state":"0","officalService":{"comCode":"zhongtong"},"context":[{"ftime":"2026-12-20 12:00:00","desc":"快件已发往天津转运中心","zone":"北京市"}]}}""",
                )
            }
          }
          path.startsWith("/query") -> {
            kuaidiQueryHits++
            MockResponse().setResponseCode(200).setBody("""{"status":"200","data":[{"context":"小周 000-0000-0001"}]}""")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val base = server.url("/").toString().trimEnd('/')
    val client = ParcelTrackingClient(
      okHttpClient = okHttp,
      baiduSearchBaseUrl = base,
      baiduExpressBaseUrl = base,
      kuaidi100BaseUrl = base,
      minRequestIntervalMs = 0L,
    )

    val result = client.queryTracking(waybillNumber = "1234567890123", carrierHint = ParcelCarrier.UNKNOWN)
    assertEquals(ParcelTrackingFetchStatus.SUCCESS, result.fetchStatus)
    assertEquals(ParcelCarrier.ZTO, result.resolvedCarrier)
    assertEquals("百度快递", result.sourceLabel)
    assertEquals(ParcelWaybillStatus.IN_TRANSIT, result.waybillStatus)
    assertEquals(2, searchCount)
    assertEquals(0, kuaidiQueryHits)
  }

  @Test
  fun sfPhoneLast4RequirementAndCachedEventsPreservedOnFailure() = runTest {
    var failMode = false
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        if (failMode) return MockResponse().setResponseCode(403)
        return when {
          path.startsWith("/s?") -> MockResponse()
            .setResponseCode(200)
            .setBody("""<html>pc_express?query_from_srcid=51150&tokenV2=SfValidToken1234&com=shunfeng</html>""")
          path.startsWith("/express/appdetail/pc_express") -> {
            if (path.contains("phone=6789")) {
              MockResponse().setResponseCode(200).setBody(
                """{"status":"0","data":{"info":{"com":"shunfeng","state":"5","context":[{"ftime":"2026-12-20 15:00:00","desc":"顺丰小哥正在派送中"}]}}}""",
              )
            } else {
              MockResponse().setResponseCode(200).setBody(
                """{"status":"-1","msg":"顺丰速运需要填写收件人手机号后四位"}""",
              )
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val base = server.url("/").toString().trimEnd('/')
    val client = ParcelTrackingClient(
      okHttpClient = okHttp,
      baiduSearchBaseUrl = base,
      baiduExpressBaseUrl = base,
      kuaidi100BaseUrl = base,
      minRequestIntervalMs = 0L,
    )
    val store = InMemoryParcelStore()
    val coordinator = ParcelCoordinator(store = store, trackingClient = client, clockMs = { 9_000_000L })
    coordinator.addWaybillFromInput("SF1098765432100")

    // 1. Without phone last-4 -> reports NEEDS_PHONE_LAST4
    val first = coordinator.refreshWaybillTracking("SF1098765432100")
    assertEquals(ParcelTrackingFetchStatus.NEEDS_PHONE_LAST4, first.fetchStatus)

    // 2. With phone last-4 -> succeeds and caches trace
    val second = coordinator.refreshWaybillTracking("SF1098765432100", phoneLast4 = "6789")
    assertEquals(ParcelTrackingFetchStatus.SUCCESS, second.fetchStatus)
    assertEquals(ParcelWaybillStatus.OUT_FOR_DELIVERY, store.waybills["SF1098765432100"]!!.status)

    // 3. Subsequent blocked refresh preserves previously cached events (SWR)
    failMode = true
    val third = coordinator.refreshWaybillTracking("SF1098765432100")
    assertEquals(ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED, third.fetchStatus)
    val persisted = store.waybills["SF1098765432100"]!!
    assertEquals(ParcelWaybillStatus.OUT_FOR_DELIVERY, persisted.status)
    assertEquals(1, ParcelTrackingParser.decodeEvents(persisted.eventsJson).size)
  }

  @Test
  fun webPolicyBlocksCourierAppLaunchSchemes() {
    assertTrue(ParcelWebPolicy.shouldBlockExternalScheme("kuaidi100://open"))
    assertTrue(ParcelWebPolicy.shouldBlockExternalScheme("baiduboxapp://search"))
    assertTrue(ParcelWebPolicy.shouldBlockExternalScheme("sfexpress://track"))
    assertFalse(ParcelWebPolicy.shouldBlockExternalScheme("https://m.kuaidi100.com/result.jsp?nu=123"))
  }

  @Test
  fun poisonedHoneypotRecordSelfHealsToUnknownOrRealTraceOnRefresh() = runTest {
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.startsWith("/s?") -> MockResponse()
            .setResponseCode(200)
            .setBody("""<html>pc_express?query_from_srcid=51150&tokenV2=HealToken123456&com=shentong</html>""")
          path.startsWith("/express/appdetail/pc_express") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"status":0,"data":{"state":"0","context":[{"desc":"查无结果"}]}}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val base = server.url("/").toString().trimEnd('/')
    val client = ParcelTrackingClient(
      okHttpClient = okHttp,
      baiduSearchBaseUrl = base,
      baiduExpressBaseUrl = base,
      kuaidi100BaseUrl = base,
      minRequestIntervalMs = 0L,
    )
    val store = InMemoryParcelStore()
    store.waybills["777000000000001"] = ParcelWaybill(
      waybillNumber = "777000000000001",
      carrier = ParcelCarrier.STO,
      status = ParcelWaybillStatus.SIGNED,
      latestSummary = "快件已由【鼓楼营业点】揽收，揽收员：小周 000-0000-0001",
      eventsJson = """[{"timeText":"2026-12-20 09:49:56","description":"快件已由【鼓楼营业点】揽收，揽收员：小周 000-0000-0001"}]""",
    )
    val coordinator = ParcelCoordinator(store = store, trackingClient = client, clockMs = { 9_500_000L })

    val res = coordinator.refreshWaybillTracking("777000000000001")
    assertEquals(ParcelTrackingFetchStatus.NO_DATA, res.fetchStatus)
    val healed = store.waybills["777000000000001"]!!
    assertEquals(ParcelWaybillStatus.UNKNOWN, healed.status)
    assertEquals("[]", healed.eventsJson)
    assertFalse(healed.latestSummary.contains("小周"))
  }
}
