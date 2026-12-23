package com.togouni.core.data

import com.togouni.core.model.BellSlot
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingLibraryFavorite
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkDraft
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.CourseSession
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.JwxsPlanModule
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.WalletSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Lightweight persistence contract consumed by upstream campus sync coordinators
 * so coordinators can be verified deterministically in pure-JVM unit tests.
 */
interface CampusHubStore {
  fun observeCourses(): Flow<List<CourseSession>>
  fun observeWallet(): Flow<WalletSnapshot?>
  fun observeUjingDevices(): Flow<List<UjingDevice>>
  suspend fun getUjingDevicesOnce(): List<UjingDevice>
  suspend fun saveUjingDevice(device: UjingDevice)
  suspend fun deleteUjingDevice(deviceId: String)
  fun observeChaoxingCourses(): Flow<List<ChaoxingCourse>>
  fun observeChaoxingTodos(): Flow<List<ChaoxingTodoItem>>
  fun observeChaoxingNotices(): Flow<List<ChaoxingNotice>>
  suspend fun saveChaoxingData(
    courses: List<ChaoxingCourse>,
    todos: List<ChaoxingTodoItem>,
    notices: List<ChaoxingNotice>,
  )
  suspend fun saveSchedule(courses: List<CourseSession>, bells: List<BellSlot>)
  suspend fun saveWallet(snapshot: WalletSnapshot, transactions: List<CardTransaction>)
  suspend fun updateHealth(health: ConnectorHealth)

  // V1.5 default-implemented persistence hooks (non-breaking for existing connector FakeStore tests)
  suspend fun saveJwxsGrades(grades: List<JwxsGradeItem>) {}
  suspend fun saveJwxsPlanModules(modules: List<JwxsPlanModule>) {}
  suspend fun upsertUjingBillHistory(items: List<UjingBillHistoryItem>) {}
  fun observeTrackedUjingMachines(): Flow<List<TrackedUjingMachine>> = emptyFlow()
  suspend fun getActiveIdleWatchMachinesOnce(): List<TrackedUjingMachine> = emptyList()
  suspend fun upsertTrackedUjingMachine(machine: TrackedUjingMachine) {}
  suspend fun deleteTrackedUjingMachine(deviceId: String) {}
  suspend fun recordElectricityDailySnapshot(snapshot: ElectricityDailySnapshot) {}

  // V1.6 default-implemented Chaoxing expansion persistence hooks
  fun observeChaoxingLibraryFavorites(): Flow<List<ChaoxingLibraryFavorite>> = emptyFlow()
  suspend fun upsertChaoxingLibraryFavorite(item: ChaoxingLibraryFavorite) {}
  suspend fun deleteChaoxingLibraryFavorite(id: String) {}
  fun observeChaoxingLibraryReservations(): Flow<List<ChaoxingLibraryReservation>> = emptyFlow()
  suspend fun replaceChaoxingLibraryReservations(items: List<ChaoxingLibraryReservation>) {}
  fun observeChaoxingWorkDrafts(): Flow<List<ChaoxingWorkDraft>> = emptyFlow()
  suspend fun getChaoxingWorkDraftOnce(workId: String): ChaoxingWorkDraft? = null
  suspend fun upsertChaoxingWorkDraft(draft: ChaoxingWorkDraft) {}
  suspend fun deleteChaoxingWorkDraft(workId: String) {}

  // V2.0 default-implemented Parcel Hub persistence hooks
  fun observeParcelPickupItems(): Flow<List<ParcelPickupItem>> = emptyFlow()
  suspend fun getParcelPickupItemsOnce(): List<ParcelPickupItem> = emptyList()
  suspend fun upsertParcelPickupItem(item: ParcelPickupItem) {}
  suspend fun upsertParcelPickupItems(items: List<ParcelPickupItem>) {}
  suspend fun updateParcelPickupStatus(
    id: String,
    status: ParcelPickupStatus,
    pickedUpAtEpochMs: Long?,
    updatedAtEpochMs: Long,
  ) {}
  suspend fun updateParcelPickupPinned(id: String, pinned: Boolean, updatedAtEpochMs: Long) {}
  suspend fun deleteParcelPickupItem(id: String) {}
  fun observeParcelWaybills(): Flow<List<ParcelWaybill>> = emptyFlow()
  suspend fun getParcelWaybillsOnce(): List<ParcelWaybill> = emptyList()
  suspend fun upsertParcelWaybill(item: ParcelWaybill) {}
  suspend fun deleteParcelWaybill(waybillNumber: String) {}
}
