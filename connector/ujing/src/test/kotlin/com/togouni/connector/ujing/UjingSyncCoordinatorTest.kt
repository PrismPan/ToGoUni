package com.togouni.connector.ujing

import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.data.TguPreferencesGateway
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.CourseSession
import com.togouni.core.model.GpaSummary
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.UjingWashMode
import com.togouni.core.model.WalletSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class UjingSyncCoordinatorTest {

  private class FakeVault(initial: Map<String, String> = emptyMap()) : SecureVault {
    val map = LinkedHashMap<String, String>(initial)
    override suspend fun putString(key: String, value: String) { map[key] = value }
    override suspend fun getString(key: String): String? = map[key]
    override suspend fun remove(key: String) { map.remove(key) }
    override suspend fun clearAll() { map.clear() }
  }

  private class FakeStore : CampusHubStore {
    val devices = MutableStateFlow<List<UjingDevice>>(emptyList())
    val healthUpdates = mutableListOf<ConnectorHealth>()
    val archivedBills = mutableListOf<UjingBillHistoryItem>()
    override fun observeCourses(): Flow<List<CourseSession>> = MutableStateFlow(emptyList())
    override fun observeWallet(): Flow<WalletSnapshot?> = MutableStateFlow(null)
    override fun observeUjingDevices(): Flow<List<UjingDevice>> = devices
    override suspend fun getUjingDevicesOnce(): List<UjingDevice> = devices.value
    override suspend fun saveUjingDevice(device: UjingDevice) {
      devices.value = devices.value.filterNot { it.deviceId == device.deviceId } + device
    }
    override suspend fun deleteUjingDevice(deviceId: String) {
      devices.value = devices.value.filterNot { it.deviceId == deviceId }
    }
    override fun observeChaoxingCourses(): Flow<List<ChaoxingCourse>> = MutableStateFlow(emptyList())
    override fun observeChaoxingTodos(): Flow<List<ChaoxingTodoItem>> = MutableStateFlow(emptyList())
    override fun observeChaoxingNotices(): Flow<List<ChaoxingNotice>> = MutableStateFlow(emptyList())
    override suspend fun saveChaoxingData(courses: List<ChaoxingCourse>, todos: List<ChaoxingTodoItem>, notices: List<ChaoxingNotice>) = Unit
    override suspend fun saveSchedule(courses: List<CourseSession>, bells: List<BellSlot>) = Unit
    override suspend fun saveWallet(snapshot: WalletSnapshot, transactions: List<CardTransaction>) = Unit
    override suspend fun updateHealth(health: ConnectorHealth) { healthUpdates += health }
    override suspend fun upsertUjingBillHistory(items: List<UjingBillHistoryItem>) {
      archivedBills.addAll(items)
    }
  }

  private class FakePrefs : TguPreferencesGateway {
    var prefs = TguAppPreferences()
    override suspend fun getCurrent(): TguAppPreferences = prefs
    override suspend fun saveTermMetadata(termCode: String, weekOneMondayIso: String?, totalWeeks: Int, studentId: String?, gpaSummary: GpaSummary?) = Unit
    override suspend fun saveJwxsExams(exams: List<JwxsExamItem>) = Unit
    override suspend fun setWxyktAccountId(accountId: String?) = Unit
    override suspend fun saveMonthlyStats(stats: TurnoverStats?) = Unit
    override suspend fun saveElectricityState(state: SavedElectricityState?) = Unit
    override suspend fun setUjingSubjectId(subjectId: Int) { prefs = prefs.copy(ujingSubjectId = subjectId) }
    override suspend fun setUjingShowerSubjectId(subjectId: Int) { prefs = prefs.copy(ujingShowerSubjectId = subjectId) }
    override suspend fun saveUjingPreferredStore(storeId: String?, storeName: String?) {
      prefs = prefs.copy(ujingPreferredStoreId = storeId, ujingPreferredStoreName = storeName)
    }
    override suspend fun saveUjingPreferredShowerStore(storeId: String?) { prefs = prefs.copy(ujingPreferredShowerStoreId = storeId) }
    override suspend fun saveUjingCachedStores(stores: List<UjingStoreSummary>, fetchedAtMs: Long) {
      prefs = prefs.copy(ujingCachedStores = stores, ujingCachedStoresAtMs = fetchedAtMs)
    }
    override suspend fun saveUjingBalance(balance: UjingBalance?) { prefs = prefs.copy(ujingBalance = balance) }
    override suspend fun saveActiveUjingSession(session: UjingActiveSession?) { prefs = prefs.copy(activeUjingSession = session) }
    override suspend fun setUjingDeviceAlias(deviceId: String, alias: String?) = Unit
    override suspend fun setChaoxingAccountHint(accountHint: String?) = Unit
  }

  @Test
  fun zeroBalanceDiscovery_respectsTenMinuteCooldownAndResetsOnRechargeConfirm() = runTest {
    val profileHits = AtomicInteger(0)
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("bill/user/balance") -> MockResponse().setBody("""{"code":0,"data":{"rechargeBalance":0,"giveBalance":0}}""")
          path.contains("users/") -> {
            profileHits.incrementAndGet()
            MockResponse().setBody("""{"code":0,"data":{"mobile":"138****0001","serviceSubjectId":38057}}""")
          }
          path.contains("rechargeOrder/lastStatus") -> MockResponse().setBody("""{"code":0,"data":{"status":1}}""")
          else -> MockResponse().setBody("""{"code":0,"data":[]}""")
        }
      }
    }
    server.start()
    try {
      var nowMs = 1_000_000L
      val vault = FakeVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_zero"))
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())
      val coordinator = UjingSyncCoordinator(client, store, prefs, vault, clockMs = { nowMs })

      // 1st refresh runs discovery (hits users/info)
      coordinator.refreshBalance().getOrThrow()
      assertEquals(1, profileHits.get())

      // 2nd refresh 2 minutes later skips discovery due to 10-min cooldown
      nowMs += 2L * 60_000L
      coordinator.refreshBalance().getOrThrow()
      assertEquals(1, profileHits.get())

      // confirmRechargePaid resets cooldown immediately
      coordinator.confirmRechargePaid().getOrThrow()
      assertEquals(2, profileHits.get())

      // After 11 minutes, cooldown expires and discovery runs again
      nowMs += 11L * 60_000L
      coordinator.refreshBalance().getOrThrow()
      assertEquals(3, profileHits.get())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun createWasherOrder_cancelsOrphanOrderOnPaymentArgsFailureAndCancellation() = runBlocking {
    val cancelCount = AtomicInteger(0)
    val cancelLatch = CountDownLatch(2)
    val payArgsReachedLatch = CountDownLatch(1)
    var hangPayArgs = false
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("program/info") -> MockResponse().setBody("""{"code":0,"data":{"storeId":"st1","deviceTypeId":1,"washerType":1}}""")
          path.contains("orders") && path.contains("/cancel") -> {
            cancelCount.incrementAndGet()
            cancelLatch.countDown()
            MockResponse().setResponseCode(200).setBody("")
          }
          path.contains("orders/create") && request.method == "POST" ->
            MockResponse().setBody("""{"code":0,"data":{"orderId":"ORD_ORPHAN_1"}}""")
          path.contains("payment/arguments") ->
            if (hangPayArgs) {
              payArgsReachedLatch.countDown()
              MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
            } else {
              MockResponse().setResponseCode(500).setBody("""{"code":500,"message":"pay args unavailable"}""")
            }
          else -> MockResponse().setBody("""{"code":0,"data":[]}""")
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_washer"))
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())
      val coordinator = UjingSyncCoordinator(client, store, prefs, vault)
      val device = UjingDevice(
        deviceId = "dev1",
        qrCode = "qr",
        label = "1号洗衣机",
        serviceCategory = UjingServiceCategory.WASHER,
        storeId = "st1",
        deviceTypeId = 1,
        washerType = 1,
      )
      val mode = UjingWashMode(workModelId = "1", name = "标准洗", durationMinutes = 35, basePriceFen = 300)

      // 1. Non-401 error on fetchPaymentArguments -> best-effort cancel orphan order
      val failRes = coordinator.createWasherOrder(device, mode, channel = "ticketPay")
      assertTrue(failRes.isFailure)
      assertEquals(1, cancelCount.get())

      // 2. Coroutine cancellation while fetchPaymentArguments is in flight -> NonCancellable cancel fires
      hangPayArgs = true
      val job = launch(Dispatchers.IO) {
        coordinator.createWasherOrder(device, mode, channel = "ticketPay")
      }
      assertTrue("Expected payment/arguments request to start", payArgsReachedLatch.await(5, TimeUnit.SECONDS))
      job.cancel()
      job.join()
      assertTrue("Expected orphan order cancel after cancellation", cancelLatch.await(5, TimeUnit.SECONDS))
      assertEquals(2, cancelCount.get())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun probeHealth_degradesGracefullyWhenOfflineWithCachedBalance() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse =
        MockResponse().setResponseCode(503).setBody("""{"code":503,"message":"维护中"}""")
    }
    server.start()
    try {
      val vault = FakeVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_offline", VaultKeys.UJING_PHONE_MASKED to "138****8888"))
      val store = FakeStore()
      val prefs = FakePrefs().apply {
        prefs = prefs.copy(ujingBalance = UjingBalance(rechargeBalanceFen = 1250L))
      }
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())
      val coordinator = UjingSyncCoordinator(client, store, prefs, vault)

      val health = coordinator.probeHealth()
      assertEquals(ConnectorStatus.DEGRADED, health.status)
      assertTrue(health.summary.contains("离线缓存"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun fetchRecentOrders_archivesDryerAmountAndEpoch_andProbeDetectsIdleMachine() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("controlBox/orders/history") ->
            MockResponse().setBody("""{"code":0,"data":[{"orderId":"DRY_1","storeName":"东苑1楼","deviceNo":"02","createAt":"2026-12-10T10:30:00.000Z","payPrice":0.4,"workModel":"普通","statusRemark":"已完成"}]}""")
          path.contains("app/washer/store/info") ->
            MockResponse().setBody("""{"code":0,"data":{"deviceList":[{"deviceId":"dev_watch_1","deviceNo":"05","deviceName":"5号洗衣机","isOnline":true,"isIdle":true,"remainMinutes":0}]}}""")
          else -> MockResponse().setBody("""{"code":0,"data":[]}""")
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_live"))
      val store = FakeStore()
      val prefs = FakePrefs()
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())
      val coordinator = UjingSyncCoordinator(client, store, prefs, vault)

      val dryerOrders = coordinator.fetchRecentOrders(UjingServiceCategory.DRYER).getOrThrow()
      assertEquals(1, dryerOrders.size)
      assertEquals(40L, dryerOrders[0].amountFen)
      assertTrue(dryerOrders[0].occurredAtEpochMs > 0L)
      assertEquals(1, store.archivedBills.size)
      assertEquals(40L, store.archivedBills[0].amountFen)

      val watched = TrackedUjingMachine(
        deviceId = "dev_watch_1",
        label = "5号洗衣机",
        storeId = "st1",
        serviceCategory = UjingServiceCategory.WASHER,
        trackMode = UjingTrackMode.IDLE_WATCH,
      )
      val probe = coordinator.probeTrackedMachine(watched).getOrThrow()
      assertTrue(probe.isIdleNow)
    } finally {
      server.shutdown()
    }
  }
}
