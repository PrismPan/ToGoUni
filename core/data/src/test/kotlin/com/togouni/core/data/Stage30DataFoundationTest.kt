package com.togouni.core.data

import com.togouni.core.data.local.TguDatabase
import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.TguNetworkFactory
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Stage30DataFoundationTest {

  @Test
  fun migration1To2DefinesAllFourNewTablesNonDestructively() {
    val joined = TguDatabase.MIGRATION_1_2_STATEMENTS.joinToString("\n")
    assertEquals(4, TguDatabase.MIGRATION_1_2_STATEMENTS.size)
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `ujing_devices`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `chaoxing_courses`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `chaoxing_todos`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `chaoxing_notices`"))
    assertTrue(!joined.contains("DROP TABLE"))
  }

  @Test
  fun parentDomainCookieImportAppliesAcrossChaoxingSubdomains() {
    val store = PersistentCookieStore(clockMs = { 1_000_000L })
    val count = store.importRawCookieHeader(
      domain = "chaoxing.com",
      rawCookieHeader = "UID=12345; _d=999999; vc3=token_abc",
    )
    assertEquals(3, count)
    assertTrue(store.hasCookie("UID"))
    assertTrue(store.hasCookie("vc3"))

    val moocCookies = store.loadForRequest("https://mooc1-api.chaoxing.com/mycourse/backclazzdata".toHttpUrl())
    val noticeCookies = store.loadForRequest("https://notice.chaoxing.com/pc/notice/getNoticeList".toHttpUrl())
    assertEquals(3, moocCookies.size)
    assertEquals(3, noticeCookies.size)
  }

  @Test
  fun migration2To3DefinesAllFiveIndicesNonDestructively() {
    val joined = TguDatabase.MIGRATION_2_3_STATEMENTS.joinToString("\n")
    assertEquals(5, TguDatabase.MIGRATION_2_3_STATEMENTS.size)
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_courses_dayOfWeek_startPeriod` ON `courses`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_card_transactions_occurredAt` ON `card_transactions`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_ujing_devices_pinned_updatedAtEpochMs` ON `ujing_devices`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_chaoxing_todos_isCompleted_isOverdue_deadlineEpochMs` ON `chaoxing_todos`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_chaoxing_notices_isSignInRelated_updatedAtEpochMs` ON `chaoxing_notices`"))
    assertFalse(joined.contains("DROP TABLE"))
    assertFalse(joined.contains("DROP INDEX"))
  }

  @Test
  fun migration3To4DefinesAllSixTablesAndIndicesNonDestructively() {
    val joined = TguDatabase.MIGRATION_3_4_STATEMENTS.joinToString("\n")
    assertEquals(12, TguDatabase.MIGRATION_3_4_STATEMENTS.size)
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `jwxs_grades`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_jwxs_grades_termCode_courseCode` ON `jwxs_grades`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `jwxs_plan_modules`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_jwxs_plan_modules_parentId_sortOrder` ON `jwxs_plan_modules`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `jwxs_custom_course_overrides`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_jwxs_custom_course_overrides_type_target` ON `jwxs_custom_course_overrides`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `ujing_tracked_machines`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_ujing_tracked_machines_active_mode_end` ON `ujing_tracked_machines`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `ujing_bill_history`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_ujing_bill_history_category_occurredAt` ON `ujing_bill_history`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `electricity_daily_snapshots`"))
    assertTrue(joined.contains("PRIMARY KEY(`roomKey`, `dayKey`)"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_electricity_daily_snapshots_roomKey_recordedAt` ON `electricity_daily_snapshots`"))
    assertFalse(joined.contains("DROP TABLE"))
    assertFalse(joined.contains("DROP INDEX"))
  }

  @Test
  fun migration4To5DefinesAllThreeChaoxingV16TablesAndIndicesNonDestructively() {
    val joined = TguDatabase.MIGRATION_4_5_STATEMENTS.joinToString("\n")
    assertEquals(6, TguDatabase.MIGRATION_4_5_STATEMENTS.size)
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `chaoxing_library_favorites`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_chaoxing_library_favorites_roomId_pinnedAt` ON `chaoxing_library_favorites`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `chaoxing_library_reservations`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_chaoxing_library_reservations_active_updatedAt` ON `chaoxing_library_reservations`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `chaoxing_work_drafts`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_chaoxing_work_drafts_courseId_updatedAt` ON `chaoxing_work_drafts`"))
    assertFalse(joined.contains("DROP TABLE"))
    assertFalse(joined.contains("DROP INDEX"))
  }

  @Test
  fun migration5To6DefinesBothParcelTablesAndIndicesNonDestructively() {
    val joined = TguDatabase.MIGRATION_5_6_STATEMENTS.joinToString("\n")
    assertEquals(4, TguDatabase.MIGRATION_5_6_STATEMENTS.size)
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `parcel_pickup_items`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_parcel_pickup_items_status_pinned_updatedAt` ON `parcel_pickup_items`"))
    assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `parcel_waybills`"))
    assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_parcel_waybills_archived_updatedAt` ON `parcel_waybills`"))
    assertFalse(joined.contains("DROP TABLE"))
    assertFalse(joined.contains("DROP INDEX"))
  }

  @Test
  fun networkFactorySharesConnectionPoolAndDispatcherAcrossClients() {
    val jwxsCookies = PersistentCookieStore()
    val wxyktCookies = PersistentCookieStore()
    val chaoxingCookies = PersistentCookieStore()

    val jwxs = TguNetworkFactory.createJwxsClient(jwxsCookies)
    val wxykt = TguNetworkFactory.createWxyktClient(wxyktCookies)
    val ujing = TguNetworkFactory.createUjingClient()
    val chaoxing = TguNetworkFactory.createChaoxingClient(chaoxingCookies)
    val generic = TguNetworkFactory.createGenericClient()

    listOf(wxykt, ujing, chaoxing, generic).forEach { client ->
      assertSame(jwxs.connectionPool, client.connectionPool)
      assertSame(jwxs.dispatcher, client.dispatcher)
    }
    assertNotSame(jwxs.cookieJar, wxykt.cookieJar)
    assertNotSame(jwxs.cookieJar, chaoxing.cookieJar)
  }

  @Test
  fun runSuspendCatchingRethrowsCancellationExceptionAndCatchesNormalErrors() {
    val errRes = runSuspendCatching { throw IllegalStateException("boom") }
    assertTrue(errRes.isFailure)
    assertEquals("boom", errRes.exceptionOrNull()?.message)

    try {
      runSuspendCatching { throw CancellationException("cancelled") }
      fail("Expected CancellationException to be rethrown")
    } catch (ce: CancellationException) {
      assertEquals("cancelled", ce.message)
    }
  }

  @Test
  fun callAwaitResponseCancelsInFlightOkHttpCall() = runBlocking {
    val server = MockWebServer()
    server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
    server.start()
    try {
      val client = OkHttpClient()
      val call = client.newCall(Request.Builder().url(server.url("/hang")).get().build())
      val job = launch(Dispatchers.IO) {
        call.awaitResponse().use { /* never reached */ }
      }
      delay(150)
      job.cancel()
      job.join()
      assertTrue(call.isCanceled())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun persistentCookieStore_preservesHttpsSecureFlagAndSurvivesMalformedEntries() = runBlocking {
    var nowMs = 1_000_000L
    val store = PersistentCookieStore(clockMs = { nowMs })
    val httpsUrl = "https://jwxs.tiangong.edu.cn/index".toHttpUrl()
    val httpUrl = "http://jwxs.tiangong.edu.cn/index".toHttpUrl()

    // WebView strips Secure attribute; importWebViewCookieHeader restores Secure for HTTPS URLs.
    store.importWebViewCookieHeader(httpsUrl, "JSESSIONID=abc123; route=node1")
    assertEquals(2, store.loadForRequest(httpsUrl).size)
    assertTrue("Secure cookies must not leak over cleartext HTTP", store.loadForRequest(httpUrl).isEmpty())

    // snapshot/restore preserves active session on aborted login
    val snap = store.snapshot()
    store.clear()
    assertTrue(store.isEmpty())
    store.restore(snap)
    assertEquals(2, store.loadForRequest(httpsUrl).size)

    // importRawCookieHeader skips malformed/blank segments without aborting valid cookies
    val imported = store.importRawCookieHeader(
      domain = "chaoxing.com",
      rawCookieHeader = "malformed_no_equals; =empty_name; empty_val=; UID=42; vc3=tok_ok",
      secure = true,
    )
    assertEquals(2, imported)
    assertTrue(store.hasCookie("UID"))
    assertTrue(store.hasCookie("vc3"))

    // loadFromVault skips corrupted entries (e.g. non-leading-slash path or untrimmed name that throws IAE in Cookie.Builder)
    val vault = object : SecureVault {
      val map = LinkedHashMap<String, String>()
      override suspend fun putString(key: String, value: String) { map[key] = value }
      override suspend fun getString(key: String): String? = map[key]
      override suspend fun remove(key: String) { map.remove(key) }
      override suspend fun clearAll() { map.clear() }
    }
    vault.putString(
      "test_cookies",
      """[{"name":" padded ","value":"x","expiresAt":999999999999,"domain":"chaoxing.com","path":"bad_path","secure":true,"httpOnly":false,"hostOnly":false},{"name":"UID","value":"777","expiresAt":999999999999,"domain":"chaoxing.com","path":"/","secure":true,"httpOnly":true,"hostOnly":false}]""",
    )
    val fresh = PersistentCookieStore(clockMs = { nowMs })
    fresh.loadFromVault(vault, "test_cookies")
    assertTrue(fresh.hasCookie("UID"))
    assertEquals(1, fresh.loadForRequest("https://mooc1.chaoxing.com/home".toHttpUrl()).size)
  }
}
