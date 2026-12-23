package com.togouni.connector.chaoxing

import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.data.TguPreferencesGateway
import com.togouni.core.data.network.PersistentCookieStore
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoxingSyncCoordinatorTest {

  private class FakeVault(initial: Map<String, String> = emptyMap()) : SecureVault {
    val map = LinkedHashMap<String, String>(initial)
    override suspend fun putString(key: String, value: String) { map[key] = value }
    override suspend fun getString(key: String): String? = map[key]
    override suspend fun remove(key: String) { map.remove(key) }
    override suspend fun clearAll() { map.clear() }
  }

  private class FakeStore : CampusHubStore {
    val cxCourses = MutableStateFlow<List<ChaoxingCourse>>(emptyList())
    val cxTodos = MutableStateFlow<List<ChaoxingTodoItem>>(emptyList())
    val cxNotices = MutableStateFlow<List<ChaoxingNotice>>(emptyList())
    val healthUpdates = mutableListOf<ConnectorHealth>()
    override fun observeCourses(): Flow<List<CourseSession>> = MutableStateFlow(emptyList())
    override fun observeWallet(): Flow<WalletSnapshot?> = MutableStateFlow(null)
    override fun observeUjingDevices(): Flow<List<UjingDevice>> = MutableStateFlow(emptyList())
    override suspend fun getUjingDevicesOnce(): List<UjingDevice> = emptyList()
    override suspend fun saveUjingDevice(device: UjingDevice) = Unit
    override suspend fun deleteUjingDevice(deviceId: String) = Unit
    override fun observeChaoxingCourses(): Flow<List<ChaoxingCourse>> = cxCourses
    override fun observeChaoxingTodos(): Flow<List<ChaoxingTodoItem>> = cxTodos
    override fun observeChaoxingNotices(): Flow<List<ChaoxingNotice>> = cxNotices
    override suspend fun saveChaoxingData(courses: List<ChaoxingCourse>, todos: List<ChaoxingTodoItem>, notices: List<ChaoxingNotice>) {
      cxCourses.value = courses
      cxTodos.value = todos
      cxNotices.value = notices
    }
    override suspend fun saveSchedule(courses: List<CourseSession>, bells: List<BellSlot>) = Unit
    override suspend fun saveWallet(snapshot: WalletSnapshot, transactions: List<CardTransaction>) = Unit
    override suspend fun updateHealth(health: ConnectorHealth) { healthUpdates += health }
  }

  private class FakePrefs : TguPreferencesGateway {
    var prefs = TguAppPreferences()
    override suspend fun getCurrent(): TguAppPreferences = prefs
    override suspend fun saveTermMetadata(termCode: String, weekOneMondayIso: String?, totalWeeks: Int, studentId: String?, gpaSummary: GpaSummary?) = Unit
    override suspend fun saveJwxsExams(exams: List<JwxsExamItem>) = Unit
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
    override suspend fun setChaoxingAccountHint(accountHint: String?) { prefs = prefs.copy(chaoxingAccountHint = accountHint) }
  }

  @Test
  fun refreshAll_preservesOfflineCacheOnTransientErrorsAndWipesSessionOnlyOnDualExpiry() = runTest {
    var mode = "503"
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when (mode) {
          "503" -> MockResponse().setResponseCode(503).setBody("unavailable")
          "expired" -> MockResponse().setResponseCode(401).setBody("unauthorized")
          "mooc2_fallback" -> when {
            path.contains("backclazzdata") -> MockResponse().setResponseCode(500).setBody("rate limit")
            path.contains("courselistdata") -> MockResponse().setResponseCode(200).setBody(
              """<li class="course" courseid="202601" clazzid="8801"><a href="/mycourse/studentcourse?courseId=202601&amp;clazzid=8801" title="计算机网络"><span class="course-name">计算机网络</span></a></li>""",
            )
            path.contains("stu-work") -> MockResponse().setResponseCode(200).setBody("<html><body></body></html>")
            path.contains("getNoticeList") -> MockResponse().setResponseCode(200).setBody("""{"result":1,"notices":{"list":[]}}""")
            else -> MockResponse().setResponseCode(200).setBody("")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = FakeVault()
      val cookies = PersistentCookieStore()
      val base = server.url("").toString()
      val client = ChaoxingClient(
        httpClient = OkHttpClient.Builder().cookieJar(cookies).build(),
        cookieStore = cookies,
        vault = vault,
        passportBase = base,
        moocApiBase = base,
        moocBase = base,
        noticeBase = base,
        mooc2Base = base,
        mooc1FallbackBase = base,
      )
      assertTrue(client.importWebLoginCookies("UID=999; vc3=tok_cx"))

      val store = FakeStore().apply {
        cxCourses.value = listOf(ChaoxingCourse("c1", "cl1", "cpi1", "编译原理"))
        cxTodos.value = listOf(ChaoxingTodoItem("t1", "c1", "编译原理", "实验一", "待提交", false, false, null, "明天截止", ""))
        cxNotices.value = listOf(ChaoxingNotice("n1", "课堂签到", "编译原理", "张老师", "刚刚", "请签到", true, true, ""))
      }
      val prefs = FakePrefs()
      val coordinator = ChaoxingSyncCoordinator(client, store, prefs)

      // 1. Transient 503 -> Room cache preserved intact, session NOT wiped, status DEGRADED
      val degraded = coordinator.refreshAll().getOrThrow()
      assertEquals(1, degraded.courses.size)
      assertEquals(1, degraded.todos.size)
      assertEquals(1, degraded.notices.size)
      assertEquals(ConnectorStatus.DEGRADED, store.healthUpdates.last().status)
      assertNotNull(vault.getString(VaultKeys.CHAOXING_COOKIE_STORE))

      // 2. Fallback via injected mooc2Base (zero live internet!)
      mode = "mooc2_fallback"
      val fallbackCourses = client.fetchCourses()
      assertEquals(1, fallbackCourses.size)
      assertEquals("计算机网络", fallbackCourses.first().courseName)

      // 3. Dual 401 expiry -> clears session and reports SESSION_EXPIRED
      mode = "expired"
      val expiredRes = coordinator.refreshAll()
      assertTrue(expiredRes.isFailure)
      assertEquals(ConnectorStatus.SESSION_EXPIRED, store.healthUpdates.last().status)
      assertNull(vault.getString(VaultKeys.CHAOXING_COOKIE_STORE))
      assertFalse(client.hasSavedSession())
    } finally {
      server.shutdown()
    }
  }
}
