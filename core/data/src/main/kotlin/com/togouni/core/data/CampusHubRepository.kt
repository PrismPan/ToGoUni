package com.togouni.core.data

import androidx.room.withTransaction
import com.togouni.core.data.local.TguDatabase
import com.togouni.core.data.local.toEntity
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingLibraryFavorite
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkDraft
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.CourseSession
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.JwxsPlanModule
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.TianGongDefaultBells
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.WalletSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Local-First Single Source of Truth repository powering Today, Timetable, and Campus Hub.
 * UI screens always observe Room Flows so cold start is instant even offline.
 */
class CampusHubRepository(
  private val database: TguDatabase,
) : CampusHubStore {
  override fun observeCourses(): Flow<List<CourseSession>> =
    database.timetableDao().observeCourses().map { list -> list.map { it.toDomain() } }

  /** Unified course stream applying local custom courses, reschedules, notes, and hides. */
  fun observeEffectiveCourses(): Flow<List<CourseSession>> =
    combine(
      observeCourses(),
      observeCourseOverrides(),
    ) { official, overrides ->
      JwxsAcademicAnalyzer.mergeCoursesWithOverrides(official, overrides)
    }

  suspend fun getCoursesOnce(): List<CourseSession> =
    database.timetableDao().getCoursesOnce().map { it.toDomain() }

  suspend fun getEffectiveCoursesOnce(): List<CourseSession> {
    val official = getCoursesOnce()
    val overrides = database.jwxsAcademicDao().getCourseOverridesOnce().map { it.toDomain() }
    return JwxsAcademicAnalyzer.mergeCoursesWithOverrides(official, overrides)
  }

  fun observeJwxsGrades(): Flow<List<JwxsGradeItem>> =
    database.jwxsAcademicDao().observeGrades().map { list -> list.map { it.toDomain() } }

  override suspend fun saveJwxsGrades(grades: List<JwxsGradeItem>) {
    database.jwxsAcademicDao().replaceGrades(grades.map { it.toEntity() })
  }

  fun observeJwxsPlanModules(): Flow<List<JwxsPlanModule>> =
    database.jwxsAcademicDao().observePlanModules().map { list -> list.map { it.toDomain() } }

  override suspend fun saveJwxsPlanModules(modules: List<JwxsPlanModule>) {
    database.jwxsAcademicDao().replacePlanModules(modules.map { it.toEntity() })
  }

  fun observeCourseOverrides(): Flow<List<JwxsCourseOverride>> =
    database.jwxsAcademicDao().observeCourseOverrides().map { list -> list.map { it.toDomain() } }

  suspend fun saveCourseOverride(override: JwxsCourseOverride) {
    database.jwxsAcademicDao().upsertCourseOverride(override.toEntity())
  }

  suspend fun deleteCourseOverride(id: String) {
    database.jwxsAcademicDao().deleteCourseOverride(id)
  }

  suspend fun deleteOverridesForCourse(targetCourseId: String) {
    database.jwxsAcademicDao().deleteOverridesForCourse(targetCourseId)
  }

  fun observeUjingBillHistory(limit: Int = 500): Flow<List<UjingBillHistoryItem>> =
    database.ujingDao().observeBillHistory(limit).map { list -> list.map { it.toDomain() } }

  override suspend fun upsertUjingBillHistory(items: List<UjingBillHistoryItem>) {
    if (items.isNotEmpty()) {
      database.ujingDao().upsertBillHistory(items.map { it.toEntity() })
    }
  }

  override fun observeTrackedUjingMachines(): Flow<List<TrackedUjingMachine>> =
    database.ujingDao().observeActiveTrackedMachines().map { list -> list.map { it.toDomain() } }

  override suspend fun getActiveIdleWatchMachinesOnce(): List<TrackedUjingMachine> =
    database.ujingDao().getActiveIdleWatchMachinesOnce().map { it.toDomain() }

  suspend fun getActiveTrackedMachinesOnce(): List<TrackedUjingMachine> =
    database.ujingDao().getActiveTrackedMachinesOnce().map { it.toDomain() }

  override suspend fun upsertTrackedUjingMachine(machine: TrackedUjingMachine) {
    database.ujingDao().upsertTrackedMachine(machine.toEntity())
  }

  override suspend fun deleteTrackedUjingMachine(deviceId: String) {
    database.ujingDao().deleteTrackedMachine(deviceId)
  }

  fun observeElectricitySnapshots(roomKey: String): Flow<List<ElectricityDailySnapshot>> =
    database.walletDao().observeElectricitySnapshots(roomKey).map { list -> list.map { it.toDomain() } }

  fun observeAllElectricitySnapshots(): Flow<List<ElectricityDailySnapshot>> =
    database.walletDao().observeAllElectricitySnapshots().map { list -> list.map { it.toDomain() } }

  override suspend fun recordElectricityDailySnapshot(snapshot: ElectricityDailySnapshot) {
    database.walletDao().upsertElectricitySnapshot(snapshot.toEntity())
  }

  fun observeBellSlots(): Flow<List<BellSlot>> =
    database.timetableDao().observeBellSlots().map { list ->
      if (list.isEmpty()) TianGongDefaultBells.slots else list.map { it.toDomain() }
    }

  suspend fun getBellSlotsOnce(): List<BellSlot> {
    val saved = database.timetableDao().getBellSlotsOnce().map { it.toDomain() }
    return saved.ifEmpty { TianGongDefaultBells.slots }
  }

  override fun observeWallet(): Flow<WalletSnapshot?> =
    database.walletDao().observeLatestWallet().map { it?.toDomain() }

  fun observeTransactions(limit: Int = 30): Flow<List<CardTransaction>> =
    database.walletDao().observeTransactions(limit).map { list -> list.map { it.toDomain() } }

  override fun observeUjingDevices(): Flow<List<UjingDevice>> =
    database.ujingDao().observeDevices().map { list -> list.map { it.toDomain() } }

  override suspend fun getUjingDevicesOnce(): List<UjingDevice> =
    database.ujingDao().getDevicesOnce().map { it.toDomain() }

  override suspend fun saveUjingDevice(device: UjingDevice) {
    database.ujingDao().upsertDevice(device.toEntity())
  }

  override suspend fun deleteUjingDevice(deviceId: String) {
    database.ujingDao().deleteDevice(deviceId)
  }

  override fun observeChaoxingCourses(): Flow<List<ChaoxingCourse>> =
    database.chaoxingDao().observeCourses().map { list -> list.map { it.toDomain() } }

  override fun observeChaoxingTodos(): Flow<List<ChaoxingTodoItem>> =
    database.chaoxingDao().observeTodos().map { list -> list.map { it.toDomain() } }

  override fun observeChaoxingNotices(): Flow<List<ChaoxingNotice>> =
    database.chaoxingDao().observeNotices().map { list -> list.map { it.toDomain() } }

  override suspend fun saveChaoxingData(
    courses: List<ChaoxingCourse>,
    todos: List<ChaoxingTodoItem>,
    notices: List<ChaoxingNotice>,
  ) {
    database.withTransaction {
      database.chaoxingDao().replaceCourses(courses.map { it.toEntity() })
      database.chaoxingDao().replaceTodos(todos.map { it.toEntity() })
      database.chaoxingDao().replaceNotices(notices.map { it.toEntity() })
    }
  }

  override fun observeChaoxingLibraryFavorites(): Flow<List<ChaoxingLibraryFavorite>> =
    database.chaoxingDao().observeLibraryFavorites().map { list -> list.map { it.toDomain() } }

  override suspend fun upsertChaoxingLibraryFavorite(item: ChaoxingLibraryFavorite) {
    database.chaoxingDao().upsertLibraryFavorite(item.toEntity())
  }

  override suspend fun deleteChaoxingLibraryFavorite(id: String) {
    database.chaoxingDao().deleteLibraryFavorite(id)
  }

  override fun observeChaoxingLibraryReservations(): Flow<List<ChaoxingLibraryReservation>> =
    database.chaoxingDao().observeLibraryReservations().map { list -> list.map { it.toDomain() } }

  override suspend fun replaceChaoxingLibraryReservations(items: List<ChaoxingLibraryReservation>) {
    database.chaoxingDao().replaceLibraryReservations(items.map { it.toEntity() })
  }

  override fun observeChaoxingWorkDrafts(): Flow<List<ChaoxingWorkDraft>> =
    database.chaoxingDao().observeWorkDrafts().map { list -> list.map { it.toDomain() } }

  override suspend fun getChaoxingWorkDraftOnce(workId: String): ChaoxingWorkDraft? =
    database.chaoxingDao().getWorkDraftOnce(workId)?.toDomain()

  override suspend fun upsertChaoxingWorkDraft(draft: ChaoxingWorkDraft) {
    database.chaoxingDao().upsertWorkDraft(draft.toEntity())
  }

  override suspend fun deleteChaoxingWorkDraft(workId: String) {
    database.chaoxingDao().deleteWorkDraft(workId)
  }

  override fun observeParcelPickupItems(): Flow<List<ParcelPickupItem>> =
    database.parcelDao().observePickupItems().map { list -> list.map { it.toDomain() } }

  override suspend fun getParcelPickupItemsOnce(): List<ParcelPickupItem> =
    database.parcelDao().getPickupItemsOnce().map { it.toDomain() }

  override suspend fun upsertParcelPickupItem(item: ParcelPickupItem) {
    database.parcelDao().upsertPickupItem(item.toEntity())
  }

  override suspend fun upsertParcelPickupItems(items: List<ParcelPickupItem>) {
    if (items.isNotEmpty()) {
      database.parcelDao().upsertPickupItems(items.map { it.toEntity() })
    }
  }

  override suspend fun updateParcelPickupStatus(
    id: String,
    status: ParcelPickupStatus,
    pickedUpAtEpochMs: Long?,
    updatedAtEpochMs: Long,
  ) {
    database.parcelDao().updatePickupStatus(id, status.name, pickedUpAtEpochMs, updatedAtEpochMs)
  }

  override suspend fun updateParcelPickupPinned(id: String, pinned: Boolean, updatedAtEpochMs: Long) {
    database.parcelDao().updatePickupPinned(id, pinned, updatedAtEpochMs)
  }

  override suspend fun deleteParcelPickupItem(id: String) {
    database.parcelDao().deletePickupItem(id)
  }

  override fun observeParcelWaybills(): Flow<List<ParcelWaybill>> =
    database.parcelDao().observeWaybills().map { list -> list.map { it.toDomain() } }

  override suspend fun getParcelWaybillsOnce(): List<ParcelWaybill> =
    database.parcelDao().getWaybillsOnce().map { it.toDomain() }

  override suspend fun upsertParcelWaybill(item: ParcelWaybill) {
    database.parcelDao().upsertWaybill(item.toEntity())
  }

  override suspend fun deleteParcelWaybill(waybillNumber: String) {
    database.parcelDao().deleteWaybill(waybillNumber)
  }

  fun observeConnectorHealth(): Flow<List<ConnectorHealth>> =
    database.connectorHealthDao().observeAllHealth().map { list ->
      val byId = list.map { it.toDomain() }.associateBy { it.id }
      defaultConnectorHealth().map { def -> byId[def.id] ?: def }
    }

  suspend fun seedDefaultsIfEmpty() {
    val existing = database.connectorHealthDao().observeAllHealth().first().associateBy { it.connectorId }
    val toInsert = mutableListOf<ConnectorHealth>()
    defaultConnectorHealth().forEach { def ->
      val current = existing[def.id.name]
      if (current == null) {
        toInsert += def
      } else if (
        current.status == ConnectorStatus.NOT_CONFIGURED.name &&
        (current.summary.contains("排期 V1.0") || current.displayName != def.displayName)
      ) {
        toInsert += def
      }
    }
    if (toInsert.isNotEmpty()) {
      database.connectorHealthDao().upsertAll(toInsert.map { it.toEntity() })
    }

    // Self-heal connectors whose status was previously wiped to NOT_CONFIGURED despite cached Room data.
    val jwxsStatus = existing[CampusConnectorId.JWXS.name]?.status
    if (jwxsStatus == null || jwxsStatus == ConnectorStatus.NOT_CONFIGURED.name) {
      val courses = database.timetableDao().getCoursesOnce()
      if (courses.isNotEmpty()) {
        updateHealth(
          ConnectorHealth(
            id = CampusConnectorId.JWXS,
            displayName = "天工大教务 (jwxs)",
            status = ConnectorStatus.HEALTHY,
            summary = "已同步 ${courses.size} 条课表安排",
            lastSyncedEpochMs = System.currentTimeMillis(),
          ),
        )
      }
    }

    val wxyktStatus = existing[CampusConnectorId.WXYKT.name]?.status
    if (wxyktStatus == null || wxyktStatus == ConnectorStatus.NOT_CONFIGURED.name) {
      val wallet = database.walletDao().observeLatestWallet().first()?.toDomain()
      if (wallet != null) {
        updateHealth(
          ConnectorHealth(
            id = CampusConnectorId.WXYKT,
            displayName = "校园一卡通 (wxykt)",
            status = ConnectorStatus.HEALTHY,
            summary = "余额 ${wallet.totalAssets.formatYuan()} · 本地缓存就绪",
            lastSyncedEpochMs = wallet.updatedAtEpochMs,
          ),
        )
      }
    }
  }

  override suspend fun saveSchedule(courses: List<CourseSession>, bells: List<BellSlot>) {
    database.timetableDao().replaceSchedule(
      courses = courses.map { it.toEntity() },
      slots = bells.map { it.toEntity() },
    )
  }

  override suspend fun saveWallet(snapshot: WalletSnapshot, transactions: List<CardTransaction>) {
    database.withTransaction {
      database.walletDao().clearWallets()
      database.walletDao().upsertWallet(snapshot.toEntity())
      database.walletDao().replaceTransactions(transactions.map { it.toEntity() })
    }
  }

  override suspend fun updateHealth(health: ConnectorHealth) {
    database.connectorHealthDao().upsertHealth(health.toEntity())
  }

  companion object {
    val registeredConnectors: List<CampusConnectorDescriptor> = listOf(
      CampusConnectorDescriptor(
        id = CampusConnectorId.JWXS,
        title = "教务系统",
        subtitle = "课表自动导入 · 精准作息 · 校历推算",
        supportsOfflineCache = true,
        requiresCleartextHttp = false,
        phaseTag = "V0.5",
      ),
      CampusConnectorDescriptor(
        id = CampusConnectorId.WXYKT,
        title = "校园一卡通",
        subtitle = "离线10码付款码 · 余额流水 · 电费查缴分流",
        supportsOfflineCache = true,
        requiresCleartextHttp = true,
        phaseTag = "V0.5",
      ),
      CampusConnectorDescriptor(
        id = CampusConnectorId.UJING,
        title = "U 净生活",
        subtitle = "全校洗衣房雷达 · 饮水 · 洗浴 · 吹风 · 小票余额",
        supportsOfflineCache = true,
        requiresCleartextHttp = false,
        phaseTag = "V1.0",
      ),
      CampusConnectorDescriptor(
        id = CampusConnectorId.CHAOXING,
        title = "学习通",
        subtitle = "作业 DDL 聚合 · 课程通知与签到提醒（纯合规）",
        supportsOfflineCache = true,
        requiresCleartextHttp = false,
        phaseTag = "V1.0",
      ),
      CampusConnectorDescriptor(
        id = CampusConnectorId.PARCEL,
        title = "快递聚合",
        subtitle = "三平台官方身份码 · 端侧取件码看板 · 运单物流",
        supportsOfflineCache = true,
        requiresCleartextHttp = false,
        phaseTag = "V2.0",
      ),
    )

    fun defaultConnectorHealth(): List<ConnectorHealth> = listOf(
      ConnectorHealth(
        id = CampusConnectorId.JWXS,
        displayName = "天工大教务 (jwxs)",
        status = ConnectorStatus.NOT_CONFIGURED,
        summary = "未绑定学号，点击课表页同步",
      ),
      ConnectorHealth(
        id = CampusConnectorId.WXYKT,
        displayName = "校园一卡通 (wxykt)",
        status = ConnectorStatus.NOT_CONFIGURED,
        summary = "未绑定账号，点击校园一卡通登录",
      ),
      ConnectorHealth(
        id = CampusConnectorId.UJING,
        displayName = "U 净生活 (ujing)",
        status = ConnectorStatus.NOT_CONFIGURED,
        summary = "未登录手机号，点击服务页绑定",
      ),
      ConnectorHealth(
        id = CampusConnectorId.CHAOXING,
        displayName = "超星学习通",
        status = ConnectorStatus.NOT_CONFIGURED,
        summary = "未登录账号，点击服务页绑定",
      ),
      ConnectorHealth(
        id = CampusConnectorId.PARCEL,
        displayName = "快递聚合",
        status = ConnectorStatus.HEALTHY,
        summary = "端侧取件码看板就绪 · 无待取件",
      ),
    )
  }
}
