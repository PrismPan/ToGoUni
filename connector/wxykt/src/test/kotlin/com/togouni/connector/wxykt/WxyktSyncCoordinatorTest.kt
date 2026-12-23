package com.togouni.connector.wxykt

import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.data.TguPreferencesGateway
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.CourseSession
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.GpaSummary
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.JwxsExamItem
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WxyktSyncCoordinatorTest {

  private class FakeVault(initial: Map<String, String> = emptyMap()) : SecureVault {
    val map = LinkedHashMap<String, String>(initial)
    override suspend fun putString(key: String, value: String) { map[key] = value }
    override suspend fun getString(key: String): String? = map[key]
    override suspend fun remove(key: String) { map.remove(key) }
    override suspend fun clearAll() { map.clear() }
  }

  private class FakeStore : CampusHubStore {
    val wallet = MutableStateFlow<WalletSnapshot?>(null)
    val transactions = mutableListOf<CardTransaction>()
    val healthUpdates = mutableListOf<ConnectorHealth>()
    val electricitySnapshots = mutableListOf<ElectricityDailySnapshot>()
    override fun observeCourses(): Flow<List<CourseSession>> = MutableStateFlow(emptyList())
    override fun observeWallet(): Flow<WalletSnapshot?> = wallet
    override fun observeUjingDevices(): Flow<List<UjingDevice>> = MutableStateFlow(emptyList())
    override suspend fun getUjingDevicesOnce(): List<UjingDevice> = emptyList()
    override suspend fun saveUjingDevice(device: UjingDevice) = Unit
    override suspend fun deleteUjingDevice(deviceId: String) = Unit
    override fun observeChaoxingCourses(): Flow<List<ChaoxingCourse>> = MutableStateFlow(emptyList())
    override fun observeChaoxingTodos(): Flow<List<ChaoxingTodoItem>> = MutableStateFlow(emptyList())
    override fun observeChaoxingNotices(): Flow<List<ChaoxingNotice>> = MutableStateFlow(emptyList())
    override suspend fun saveChaoxingData(courses: List<ChaoxingCourse>, todos: List<ChaoxingTodoItem>, notices: List<ChaoxingNotice>) = Unit
    override suspend fun saveSchedule(courses: List<CourseSession>, bells: List<BellSlot>) = Unit
    override suspend fun saveWallet(snapshot: WalletSnapshot, transactions: List<CardTransaction>) {
      wallet.value = snapshot
      this.transactions.clear()
      this.transactions.addAll(transactions)
    }
    override suspend fun updateHealth(health: ConnectorHealth) { healthUpdates += health }
    override suspend fun recordElectricityDailySnapshot(snapshot: ElectricityDailySnapshot) {
      electricitySnapshots += snapshot
    }
  }

  private class FakePrefs : TguPreferencesGateway {
    var prefs = TguAppPreferences()
    override suspend fun getCurrent(): TguAppPreferences = prefs
    override suspend fun saveTermMetadata(termCode: String, weekOneMondayIso: String?, totalWeeks: Int, studentId: String?, gpaSummary: GpaSummary?) = Unit
    override suspend fun saveJwxsExams(exams: List<JwxsExamItem>) = Unit
    override suspend fun setWxyktAccountId(accountId: String?) { prefs = prefs.copy(wxyktAccountId = accountId) }
    override suspend fun saveMonthlyStats(stats: TurnoverStats?) { prefs = prefs.copy(monthlyStats = stats) }
    override suspend fun saveElectricityState(state: SavedElectricityState?) { prefs = prefs.copy(savedElectricity = state) }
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

  @Test
  fun cashier401OnElectricityCardPay_neverClears70DayToken() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("/charge/feeitem/singleFeeitem") -> MockResponse().setResponseCode(401).setBody("""{"code":401}""")
          path.contains("/charge/feeitem/getThirdData") -> MockResponse().setBody("""{"code":200,"map":{"showData":{"剩余电量":"32.5"},"data":{"room":"2515"}}}""")
          path.contains("/charge/order/thirdOrder") -> MockResponse().setResponseCode(302).addHeader("Location", "/payment/?orderid=ORD_401")
          path.contains("/charge/pay/getpayinfo") -> MockResponse().setBody("""{"code":200,"payList":[{"payid":"65","code":"CARDTSM","name":"卡账户"}]}""")
          path.contains("/blade-pay/pay") -> MockResponse().setResponseCode(401).setBody("""{"code":4030,"msg":"服务大厅未授权"}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault(mapOf(VaultKeys.WXYKT_ACCESS_TOKEN to "jwt_70day_secret"))
      val store = FakeStore()
      val prefs = FakePrefs().apply {
        prefs = prefs.copy(
          savedElectricity = SavedElectricityState(
            roomLabel = "东苑5号楼 2515",
            totalLevels = 2,
            selectedParams = mapOf("room" to "2515"),
            summaryValue = "32.5 度",
          ),
        )
      }
      val client = WxyktClient(OkHttpClient(), vault, server.url("/").toString())
      val coordinator = WxyktSyncCoordinator(client, store, prefs)

      val res = coordinator.payElectricityByCardAccount("10", "123456")
      assertTrue(res.isFailure)
      assertEquals("jwt_70day_secret", vault.getString(VaultKeys.WXYKT_ACCESS_TOKEN))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun probeHealth_distinguishesNotConfiguredExpiredHealthyAndDegraded() = runTest {
    var cardsCode = 200
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("queryCard") || path.contains("getCampusCards") ->
            if (cardsCode == 200) {
              MockResponse().setBody("""{"code":200,"success":true,"data":{"retcode":"0","card":[{"account":"1001","cardname":"学生卡","db_balance":2500,"unsettle_amount":500,"elec_accamt":0,"lostflag":0,"freezeflag":0}]}}""")
            } else {
              MockResponse().setResponseCode(cardsCode).setBody("""{"code":$cardsCode}""")
            }
          path.contains("personal/turnover") ->
            MockResponse().setBody("""{"code":200,"data":{"records":[]}}""")
          path.contains("statistics/turnover/count") ->
            MockResponse().setBody("""{"code":200,"data":{"income":1000,"expenses":500}}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = WxyktClient(OkHttpClient(), vault, server.url("/").toString())
      val coordinator = WxyktSyncCoordinator(client, store, prefs)

      assertEquals(CampusConnectorId.WXYKT, coordinator.descriptor.id)
      // Never logged in -> NOT_CONFIGURED
      assertEquals(ConnectorStatus.NOT_CONFIGURED, coordinator.probeHealth().status)

      // Account recorded but token absent -> SESSION_EXPIRED (never downgraded to NOT_CONFIGURED)
      prefs.prefs = prefs.prefs.copy(wxyktAccountId = "20230001")
      assertEquals(ConnectorStatus.SESSION_EXPIRED, coordinator.probeHealth().status)

      // Valid token -> HEALTHY and persists wallet in single health write
      vault.putString(VaultKeys.WXYKT_ACCESS_TOKEN, "jwt_live")
      val beforeWrites = store.healthUpdates.size
      val healthy = coordinator.probeHealth()
      assertEquals(ConnectorStatus.HEALTHY, healthy.status)
      assertNotNull(store.wallet.value)
      assertEquals(beforeWrites + 1, store.healthUpdates.size)

      // Transient 503 with cached wallet -> DEGRADED
      cardsCode = 503
      assertEquals(ConnectorStatus.DEGRADED, coordinator.probeHealth().status)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun electricityQueryRecordsDailySnapshot_andMonthlyHistoryNeverOverwritesLiveStats() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("/charge/feeitem/getThirdData") ->
            MockResponse().setBody("""{"code":200,"map":{"showData":{"剩余电量":"48.50"},"data":{"room":"2515"}}}""")
          path.contains("statistics/turnover/count") ->
            MockResponse().setBody("""{"code":200,"data":{"income":5000,"expenses":2200}}""")
          path.contains("personal/turnover") ->
            MockResponse().setBody("""{"code":200,"data":{"total":1,"pages":1,"current":1,"records":[{"pid":"p1","orderId":"o1","tranamt":1200,"cardBalance":3000,"typeFrom":"2","toMerchant":"东苑食堂","jndatetimeStr":"2026-11-12 12:10:00"}]}}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault(mapOf(VaultKeys.WXYKT_ACCESS_TOKEN to "jwt_live"))
      val store = FakeStore()
      val originalMonthly = TurnoverStats("2026-12-01", "2026-12-16", MoneyFen(9999), MoneyFen(1111))
      val prefs = FakePrefs().apply { prefs = prefs.copy(monthlyStats = originalMonthly) }
      val client = WxyktClient(OkHttpClient(), vault, server.url("/").toString())
      val coordinator = WxyktSyncCoordinator(client, store, prefs)

      val elec = coordinator.queryAndSaveElectricity("天津工业大学 东苑5号楼 2515", 2, mapOf("room" to "2515"))
      assertTrue(elec.isSuccess)
      assertEquals(1, store.electricitySnapshots.size)
      assertEquals(48.5, store.electricitySnapshots.first().remainingKwh, 0.001)
      assertEquals("东苑5号楼 2515", store.electricitySnapshots.first().roomLabel)

      val hist = coordinator.fetchMonthlyHistory(java.time.YearMonth.of(2026, 11)).getOrThrow()
      assertEquals("2026-11", hist.yearMonth)
      assertEquals(1, hist.transactions.size)
      assertEquals(2200L, hist.stats?.expenses?.fen)
      // Must NEVER overwrite live monthlyStats (Alipay bridge baseline) or Room transactions
      assertEquals(originalMonthly, prefs.prefs.monthlyStats)
      assertTrue(store.transactions.isEmpty())
    } finally {
      server.shutdown()
    }
  }
}
