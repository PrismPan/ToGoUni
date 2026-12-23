package com.togouni.connector.parcel

import com.togouni.core.data.CampusHubStore
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.CourseSession
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.WalletSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParcelCoordinatorTest {

  private class FakeParcelStore : CampusHubStore {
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
        pickups[id] = it.copy(
          status = status,
          pickedUpAtEpochMs = pickedUpAtEpochMs,
          updatedAtEpochMs = updatedAtEpochMs,
        )
      }
    }
    override suspend fun updateParcelPickupPinned(id: String, pinned: Boolean, updatedAtEpochMs: Long) {
      pickups[id]?.let {
        pickups[id] = it.copy(pinned = pinned, updatedAtEpochMs = updatedAtEpochMs)
      }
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

  @Test
  fun ingestAndAntiBackflowPreventsResurrectingPickedUpCodes() = runTest {
    var now = 1_000_000L
    val store = FakeParcelStore()
    val coordinator = ParcelCoordinator(store, clockMs = { now })

    val sms = "【菜鸟驿站】圆通快递YT0000000000001已到天工大东苑菜鸟驿站，取件码：12-3-4567"
    val first = coordinator.ingestFromText(sms, ParcelPlatform.NOTIFICATION)
    assertEquals(1, first.addedCount)
    assertEquals(1, first.linkedWaybillCount)
    assertEquals(1, store.pickups.size)
    assertEquals(1, store.waybills.size)

    val item = store.pickups.values.first()
    assertEquals("12-3-4567", item.pickupCode)

    // Health summary must never leak raw pickup code or waybill number
    val health = store.latestHealth!!
    assertEquals(CampusConnectorId.PARCEL, health.id)
    assertEquals(ConnectorStatus.HEALTHY, health.status)
    assertFalse(health.summary.contains("12-3-4567"))
    assertFalse(health.summary.contains("YT0000000000001"))

    // Mark picked up, then re-ingest same SMS -> must be skipped, not resurrected
    now += 60_000L
    coordinator.markPickedUp(item.id)
    assertEquals(ParcelPickupStatus.PICKED_UP, store.pickups[item.id]?.status)

    val second = coordinator.ingestFromText(sms, ParcelPlatform.NOTIFICATION)
    assertEquals(0, second.addedCount)
    assertEquals(1, second.skippedArchivedCount)
    assertEquals(ParcelPickupStatus.PICKED_UP, store.pickups[item.id]?.status)

    // Explicit restore brings it back to PENDING
    coordinator.restoreToPending(item.id)
    assertEquals(ParcelPickupStatus.PENDING, store.pickups[item.id]?.status)
  }

  @Test
  fun manualPickupAndWaybillCreationInferCarrierCleanly() = runTest {
    val store = FakeParcelStore()
    val coordinator = ParcelCoordinator(store, clockMs = { 2_000_000L })

    val manual = coordinator.addManualPickup(rawCode = "72365", stationName = "天工大西苑驿站")
    assertNotNull(manual)
    assertEquals("72365", manual!!.pickupCode)
    assertEquals("西苑", manual.campusZone)

    val wb = coordinator.addWaybillFromInput("运单号：SF1234567890123", label = "高数教材")
    assertNotNull(wb)
    assertEquals("SF1234567890123", wb!!.waybillNumber)
    assertEquals(ParcelCarrier.SF, wb.carrier)
    assertEquals("高数教材", wb.label)
  }

  @Test
  fun webPolicyBlocksAppSchemesAndRewritesSameOriginProxy() {
    assertTrue(ParcelWebPolicy.shouldBlockExternalScheme("tbopen:open"))
    assertTrue(ParcelWebPolicy.shouldBlockExternalScheme("pinduoduo:open"))
    assertTrue(ParcelWebPolicy.shouldBlockExternalScheme("openapp.jdmobile:open"))
    assertTrue(ParcelWebPolicy.shouldBlockExternalScheme("intent:scan"))
    assertFalse(ParcelWebPolicy.shouldBlockExternalScheme("https:ok"))

    val rewritten = ParcelWebPolicy.rewriteSameOriginUrl(
      url = "/api/station/package?foo=1",
      crossOriginPrefix = "/api/",
      sameOriginProxyPrefix = "/proxy/api/api/",
    )
    assertEquals("/proxy/api/api/station/package?foo=1", rewritten)
    assertEquals(
      "/login.html",
      ParcelWebPolicy.rewriteSameOriginUrl("/login.html", "/api/", "/proxy/api/api/"),
    )
    assertTrue(ParcelWebPolicy.buildSameOriginShimJs("/api/", "/proxy/api/api/").contains("__tguSameOriginPatched"))
  }
}
