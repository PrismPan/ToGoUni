package com.togouni.core.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TimetableDao {
  @Query("SELECT * FROM courses ORDER BY dayOfWeek ASC, startPeriod ASC")
  fun observeCourses(): Flow<List<CourseSessionEntity>>

  @Query("SELECT * FROM courses ORDER BY dayOfWeek ASC, startPeriod ASC")
  suspend fun getCoursesOnce(): List<CourseSessionEntity>

  @Query("SELECT * FROM bell_slots ORDER BY period ASC")
  fun observeBellSlots(): Flow<List<BellSlotEntity>>

  @Query("SELECT * FROM bell_slots ORDER BY period ASC")
  suspend fun getBellSlotsOnce(): List<BellSlotEntity>

  @Query("DELETE FROM courses")
  suspend fun clearCourses()

  @Query("DELETE FROM bell_slots")
  suspend fun clearBellSlots()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertCourses(courses: List<CourseSessionEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertBellSlots(slots: List<BellSlotEntity>)

  @Transaction
  suspend fun replaceSchedule(
    courses: List<CourseSessionEntity>,
    slots: List<BellSlotEntity>,
  ) {
    clearCourses()
    clearBellSlots()
    if (slots.isNotEmpty()) insertBellSlots(slots)
    if (courses.isNotEmpty()) insertCourses(courses)
  }
}

@Dao
interface WalletDao {
  @Query("SELECT * FROM wallet_snapshots ORDER BY updatedAtEpochMs DESC LIMIT 1")
  fun observeLatestWallet(): Flow<WalletSnapshotEntity?>

  @Query("DELETE FROM wallet_snapshots")
  suspend fun clearWallets()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertWallet(snapshot: WalletSnapshotEntity)

  @Query(
    "SELECT * FROM card_transactions " +
      "ORDER BY REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(occurredAt, '-', ''), ' ', ''), ':', ''), '/', ''), 'T', '') DESC " +
      "LIMIT :limit",
  )
  fun observeTransactions(limit: Int = 50): Flow<List<CardTransactionEntity>>

  @Query("DELETE FROM card_transactions")
  suspend fun clearTransactions()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertTransactions(items: List<CardTransactionEntity>)

  @Transaction
  suspend fun replaceTransactions(items: List<CardTransactionEntity>) {
    clearTransactions()
    if (items.isNotEmpty()) insertTransactions(items)
  }

  @Query("SELECT * FROM electricity_daily_snapshots WHERE roomKey = :roomKey ORDER BY dayKey ASC")
  fun observeElectricitySnapshots(roomKey: String): Flow<List<ElectricityDailySnapshotEntity>>

  @Query("SELECT * FROM electricity_daily_snapshots ORDER BY dayKey ASC")
  fun observeAllElectricitySnapshots(): Flow<List<ElectricityDailySnapshotEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertElectricitySnapshot(snapshot: ElectricityDailySnapshotEntity)
}

@Dao
interface ConnectorHealthDao {
  @Query("SELECT * FROM connector_health")
  fun observeAllHealth(): Flow<List<ConnectorHealthEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertHealth(item: ConnectorHealthEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAll(items: List<ConnectorHealthEntity>)
}

@Dao
interface UjingDao {
  @Query("SELECT * FROM ujing_devices ORDER BY pinned DESC, updatedAtEpochMs DESC")
  fun observeDevices(): Flow<List<UjingDeviceEntity>>

  @Query("SELECT * FROM ujing_devices ORDER BY pinned DESC, updatedAtEpochMs DESC")
  suspend fun getDevicesOnce(): List<UjingDeviceEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertDevice(device: UjingDeviceEntity)

  @Query("DELETE FROM ujing_devices WHERE deviceId = :deviceId")
  suspend fun deleteDevice(deviceId: String)

  @Query("DELETE FROM ujing_devices")
  suspend fun clearDevices()

  @Query("SELECT * FROM ujing_tracked_machines WHERE active = 1 ORDER BY expectedEndEpochMs ASC")
  fun observeActiveTrackedMachines(): Flow<List<UjingTrackedMachineEntity>>

  @Query("SELECT * FROM ujing_tracked_machines WHERE active = 1 AND trackMode = 'IDLE_WATCH'")
  suspend fun getActiveIdleWatchMachinesOnce(): List<UjingTrackedMachineEntity>

  @Query("SELECT * FROM ujing_tracked_machines WHERE active = 1")
  suspend fun getActiveTrackedMachinesOnce(): List<UjingTrackedMachineEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertTrackedMachine(machine: UjingTrackedMachineEntity)

  @Query("DELETE FROM ujing_tracked_machines WHERE deviceId = :deviceId")
  suspend fun deleteTrackedMachine(deviceId: String)

  @Query("SELECT * FROM ujing_bill_history ORDER BY occurredAtEpochMs DESC LIMIT :limit")
  fun observeBillHistory(limit: Int = 500): Flow<List<UjingBillHistoryEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBillHistory(items: List<UjingBillHistoryEntity>)
}

@Dao
interface JwxsAcademicDao {
  @Query("SELECT * FROM jwxs_grades ORDER BY termCode DESC, courseCode ASC")
  fun observeGrades(): Flow<List<JwxsGradeEntity>>

  @Query("DELETE FROM jwxs_grades")
  suspend fun clearGrades()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertGrades(items: List<JwxsGradeEntity>)

  @Transaction
  suspend fun replaceGrades(items: List<JwxsGradeEntity>) {
    clearGrades()
    if (items.isNotEmpty()) insertGrades(items)
  }

  @Query("SELECT * FROM jwxs_plan_modules ORDER BY sortOrder ASC")
  fun observePlanModules(): Flow<List<JwxsPlanModuleEntity>>

  @Query("DELETE FROM jwxs_plan_modules")
  suspend fun clearPlanModules()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertPlanModules(items: List<JwxsPlanModuleEntity>)

  @Transaction
  suspend fun replacePlanModules(items: List<JwxsPlanModuleEntity>) {
    clearPlanModules()
    if (items.isNotEmpty()) insertPlanModules(items)
  }

  @Query("SELECT * FROM jwxs_custom_course_overrides ORDER BY updatedAtEpochMs ASC")
  fun observeCourseOverrides(): Flow<List<JwxsCourseOverrideEntity>>

  @Query("SELECT * FROM jwxs_custom_course_overrides ORDER BY updatedAtEpochMs ASC")
  suspend fun getCourseOverridesOnce(): List<JwxsCourseOverrideEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCourseOverride(item: JwxsCourseOverrideEntity)

  @Query("DELETE FROM jwxs_custom_course_overrides WHERE id = :id")
  suspend fun deleteCourseOverride(id: String)

  @Query("DELETE FROM jwxs_custom_course_overrides WHERE targetCourseId = :targetCourseId")
  suspend fun deleteOverridesForCourse(targetCourseId: String)
}

@Dao
interface ChaoxingDao {
  @Query("SELECT * FROM chaoxing_courses ORDER BY courseName ASC")
  fun observeCourses(): Flow<List<ChaoxingCourseEntity>>

  @Query("SELECT * FROM chaoxing_courses ORDER BY courseName ASC")
  suspend fun getCoursesOnce(): List<ChaoxingCourseEntity>

  @Query("DELETE FROM chaoxing_courses")
  suspend fun clearCourses()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertCourses(items: List<ChaoxingCourseEntity>)

  @Transaction
  suspend fun replaceCourses(items: List<ChaoxingCourseEntity>) {
    clearCourses()
    if (items.isNotEmpty()) insertCourses(items)
  }

  @Query("SELECT * FROM chaoxing_todos ORDER BY isCompleted ASC, isOverdue ASC, CASE WHEN deadlineEpochMs IS NULL THEN 9223372036854775807 ELSE deadlineEpochMs END ASC")
  fun observeTodos(): Flow<List<ChaoxingTodoEntity>>

  @Query("SELECT * FROM chaoxing_todos")
  suspend fun getTodosOnce(): List<ChaoxingTodoEntity>

  @Query("DELETE FROM chaoxing_todos")
  suspend fun clearTodos()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertTodos(items: List<ChaoxingTodoEntity>)

  @Transaction
  suspend fun replaceTodos(items: List<ChaoxingTodoEntity>) {
    clearTodos()
    if (items.isNotEmpty()) insertTodos(items)
  }

  @Query("SELECT * FROM chaoxing_notices ORDER BY isSignInRelated DESC, updatedAtEpochMs DESC")
  fun observeNotices(): Flow<List<ChaoxingNoticeEntity>>

  @Query("DELETE FROM chaoxing_notices")
  suspend fun clearNotices()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertNotices(items: List<ChaoxingNoticeEntity>)

  @Transaction
  suspend fun replaceNotices(items: List<ChaoxingNoticeEntity>) {
    clearNotices()
    if (items.isNotEmpty()) insertNotices(items)
  }

  // V1.6 Library Favorites
  @Query("SELECT * FROM chaoxing_library_favorites ORDER BY pinnedAtEpochMs DESC")
  fun observeLibraryFavorites(): Flow<List<ChaoxingLibraryFavoriteEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertLibraryFavorite(item: ChaoxingLibraryFavoriteEntity)

  @Query("DELETE FROM chaoxing_library_favorites WHERE id = :id")
  suspend fun deleteLibraryFavorite(id: String)

  // V1.6 Library Reservations
  @Query("SELECT * FROM chaoxing_library_reservations ORDER BY isActive DESC, updatedAtEpochMs DESC")
  fun observeLibraryReservations(): Flow<List<ChaoxingLibraryReservationEntity>>

  @Query("DELETE FROM chaoxing_library_reservations")
  suspend fun clearLibraryReservations()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertLibraryReservations(items: List<ChaoxingLibraryReservationEntity>)

  @Transaction
  suspend fun replaceLibraryReservations(items: List<ChaoxingLibraryReservationEntity>) {
    clearLibraryReservations()
    if (items.isNotEmpty()) insertLibraryReservations(items)
  }

  // V1.6 Offline Work Drafts
  @Query("SELECT * FROM chaoxing_work_drafts ORDER BY updatedAtEpochMs DESC")
  fun observeWorkDrafts(): Flow<List<ChaoxingWorkDraftEntity>>

  @Query("SELECT * FROM chaoxing_work_drafts WHERE workId = :workId LIMIT 1")
  suspend fun getWorkDraftOnce(workId: String): ChaoxingWorkDraftEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertWorkDraft(draft: ChaoxingWorkDraftEntity)

  @Query("DELETE FROM chaoxing_work_drafts WHERE workId = :workId")
  suspend fun deleteWorkDraft(workId: String)
}

@Dao
interface ParcelDao {
  @Query(
    "SELECT * FROM parcel_pickup_items " +
      "ORDER BY CASE WHEN status = 'PENDING' THEN 0 ELSE 1 END ASC, pinned DESC, updatedAtEpochMs DESC",
  )
  fun observePickupItems(): Flow<List<ParcelPickupItemEntity>>

  @Query("SELECT * FROM parcel_pickup_items")
  suspend fun getPickupItemsOnce(): List<ParcelPickupItemEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertPickupItem(item: ParcelPickupItemEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertPickupItems(items: List<ParcelPickupItemEntity>)

  @Query(
    "UPDATE parcel_pickup_items SET status = :status, pickedUpAtEpochMs = :pickedUpAtEpochMs, " +
      "updatedAtEpochMs = :updatedAtEpochMs WHERE id = :id",
  )
  suspend fun updatePickupStatus(
    id: String,
    status: String,
    pickedUpAtEpochMs: Long?,
    updatedAtEpochMs: Long,
  )

  @Query("UPDATE parcel_pickup_items SET pinned = :pinned, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :id")
  suspend fun updatePickupPinned(
    id: String,
    pinned: Boolean,
    updatedAtEpochMs: Long,
  )

  @Query("DELETE FROM parcel_pickup_items WHERE id = :id")
  suspend fun deletePickupItem(id: String)

  @Query("SELECT * FROM parcel_waybills ORDER BY isArchived ASC, updatedAtEpochMs DESC")
  fun observeWaybills(): Flow<List<ParcelWaybillEntity>>

  @Query("SELECT * FROM parcel_waybills")
  suspend fun getWaybillsOnce(): List<ParcelWaybillEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertWaybill(item: ParcelWaybillEntity)

  @Query("DELETE FROM parcel_waybills WHERE waybillNumber = :waybillNumber")
  suspend fun deleteWaybill(waybillNumber: String)
}
