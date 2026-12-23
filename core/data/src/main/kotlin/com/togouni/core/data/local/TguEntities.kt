package com.togouni.core.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.CourseSession
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingModuleType
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.WalletSnapshot

@Entity(
  tableName = "courses",
  indices = [
    Index(value = ["dayOfWeek", "startPeriod"], name = "index_courses_dayOfWeek_startPeriod"),
  ],
)
data class CourseSessionEntity(
  @PrimaryKey val id: String,
  val courseCode: String,
  val sequenceNumber: String,
  val courseName: String,
  val teacherName: String,
  val campusName: String,
  val buildingName: String,
  val classroomName: String,
  val dayOfWeek: Int,
  val startPeriod: Int,
  val periodSpan: Int,
  val weekMask: String,
  val weekDescription: String,
  val credit: Double,
  val propertyName: String,
) {
  fun toDomain(): CourseSession = CourseSession(
    id = id,
    courseCode = courseCode,
    sequenceNumber = sequenceNumber,
    courseName = courseName,
    teacherName = teacherName,
    campusName = campusName,
    buildingName = buildingName,
    classroomName = classroomName,
    dayOfWeek = dayOfWeek,
    startPeriod = startPeriod,
    periodSpan = periodSpan,
    weekMask = weekMask,
    weekDescription = weekDescription,
    credit = credit,
    propertyName = propertyName,
  )
}

fun CourseSession.toEntity(): CourseSessionEntity = CourseSessionEntity(
  id = id,
  courseCode = courseCode,
  sequenceNumber = sequenceNumber,
  courseName = courseName,
  teacherName = teacherName,
  campusName = campusName,
  buildingName = buildingName,
  classroomName = classroomName,
  dayOfWeek = dayOfWeek,
  startPeriod = startPeriod,
  periodSpan = periodSpan,
  weekMask = weekMask,
  weekDescription = weekDescription,
  credit = credit,
  propertyName = propertyName,
)

@Entity(tableName = "bell_slots")
data class BellSlotEntity(
  @PrimaryKey val period: Int,
  val startTime: String,
  val endTime: String,
  val label: String,
) {
  fun toDomain(): BellSlot = BellSlot(period, startTime, endTime, label)
}

fun BellSlot.toEntity(): BellSlotEntity = BellSlotEntity(period, startTime, endTime, label)

@Entity(tableName = "wallet_snapshots")
data class WalletSnapshotEntity(
  @PrimaryKey val accountId: String,
  val cardName: String,
  val cardBalanceFen: Long,
  val unsettleAmountFen: Long,
  val eAccountBalanceFen: Long,
  val isLost: Boolean,
  val isFrozen: Boolean,
  val voucherOfflineSupported: Boolean,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): WalletSnapshot = WalletSnapshot(
    accountId = accountId,
    cardName = cardName,
    cardBalance = MoneyFen(cardBalanceFen),
    unsettleAmount = MoneyFen(unsettleAmountFen),
    eAccountBalance = MoneyFen(eAccountBalanceFen),
    isLost = isLost,
    isFrozen = isFrozen,
    voucherOfflineSupported = voucherOfflineSupported,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun WalletSnapshot.toEntity(): WalletSnapshotEntity = WalletSnapshotEntity(
  accountId = accountId,
  cardName = cardName,
  cardBalanceFen = cardBalance.fen,
  unsettleAmountFen = unsettleAmount.fen,
  eAccountBalanceFen = eAccountBalance.fen,
  isLost = isLost,
  isFrozen = isFrozen,
  voucherOfflineSupported = voucherOfflineSupported,
  updatedAtEpochMs = updatedAtEpochMs,
)

@Entity(
  tableName = "card_transactions",
  indices = [
    Index(value = ["occurredAt"], name = "index_card_transactions_occurredAt"),
  ],
)
data class CardTransactionEntity(
  @PrimaryKey val id: String,
  val orderId: String,
  val amountFen: Long,
  val isIncome: Boolean,
  val typeName: String,
  val merchantName: String,
  val locationName: String,
  val balanceAfterFen: Long,
  val occurredAt: String,
) {
  fun toDomain(): CardTransaction = CardTransaction(
    id = id,
    orderId = orderId,
    amount = MoneyFen(amountFen),
    isIncome = isIncome,
    typeName = typeName,
    merchantName = merchantName,
    locationName = locationName,
    balanceAfter = MoneyFen(balanceAfterFen),
    occurredAt = occurredAt,
  )
}

fun CardTransaction.toEntity(): CardTransactionEntity = CardTransactionEntity(
  id = id,
  orderId = orderId,
  amountFen = amount.fen,
  isIncome = isIncome,
  typeName = typeName,
  merchantName = merchantName,
  locationName = locationName,
  balanceAfterFen = balanceAfter.fen,
  occurredAt = occurredAt,
)

@Entity(tableName = "connector_health")
data class ConnectorHealthEntity(
  @PrimaryKey val connectorId: String,
  val displayName: String,
  val status: String,
  val summary: String,
  val lastSyncedEpochMs: Long?,
) {
  fun toDomain(): ConnectorHealth = ConnectorHealth(
    id = CampusConnectorId.valueOf(connectorId),
    displayName = displayName,
    status = ConnectorStatus.valueOf(status),
    summary = summary,
    lastSyncedEpochMs = lastSyncedEpochMs,
  )
}

fun ConnectorHealth.toEntity(): ConnectorHealthEntity = ConnectorHealthEntity(
  connectorId = id.name,
  displayName = displayName,
  status = status.name,
  summary = summary,
  lastSyncedEpochMs = lastSyncedEpochMs,
)

@Entity(
  tableName = "ujing_devices",
  indices = [
    Index(value = ["pinned", "updatedAtEpochMs"], name = "index_ujing_devices_pinned_updatedAtEpochMs"),
  ],
)
data class UjingDeviceEntity(
  @PrimaryKey val deviceId: String,
  val qrCode: String,
  val label: String,
  val serviceCategory: String,
  val storeId: String,
  val macAddress: String,
  val moduleTypeCode: Int,
  val deviceTypeId: Int,
  val createOrderEnabled: Boolean,
  val statusText: String,
  val pinned: Boolean,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): UjingDevice = UjingDevice(
    deviceId = deviceId,
    qrCode = qrCode,
    label = label,
    serviceCategory = UjingServiceCategory.fromNameOrDefault(serviceCategory),
    storeId = storeId,
    macAddress = macAddress,
    moduleType = UjingModuleType.fromCode(moduleTypeCode),
    deviceTypeId = deviceTypeId,
    createOrderEnabled = createOrderEnabled,
    statusText = statusText,
    pinned = pinned,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun UjingDevice.toEntity(): UjingDeviceEntity = UjingDeviceEntity(
  deviceId = deviceId,
  qrCode = qrCode,
  label = label,
  serviceCategory = serviceCategory.name,
  storeId = storeId,
  macAddress = macAddress,
  moduleTypeCode = moduleType.code,
  deviceTypeId = deviceTypeId,
  createOrderEnabled = createOrderEnabled,
  statusText = statusText,
  pinned = pinned,
  updatedAtEpochMs = updatedAtEpochMs,
)

@Entity(tableName = "chaoxing_courses")
data class ChaoxingCourseEntity(
  @PrimaryKey val courseId: String,
  val clazzId: String,
  val cpi: String,
  val courseName: String,
  val teacherName: String,
) {
  fun toDomain(): ChaoxingCourse = ChaoxingCourse(
    courseId = courseId,
    clazzId = clazzId,
    cpi = cpi,
    courseName = courseName,
    teacherName = teacherName,
  )
}

fun ChaoxingCourse.toEntity(): ChaoxingCourseEntity = ChaoxingCourseEntity(
  courseId = courseId,
  clazzId = clazzId,
  cpi = cpi,
  courseName = courseName,
  teacherName = teacherName,
)

@Entity(
  tableName = "chaoxing_todos",
  indices = [
    Index(
      value = ["isCompleted", "isOverdue", "deadlineEpochMs"],
      name = "index_chaoxing_todos_isCompleted_isOverdue_deadlineEpochMs",
    ),
  ],
)
data class ChaoxingTodoEntity(
  @PrimaryKey val id: String,
  val courseId: String,
  val courseName: String,
  val title: String,
  val statusLabel: String,
  val isCompleted: Boolean,
  val isOverdue: Boolean,
  val deadlineEpochMs: Long?,
  val deadlineText: String,
  val detailUrl: String,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): ChaoxingTodoItem = ChaoxingTodoItem(
    id = id,
    courseId = courseId,
    courseName = courseName,
    title = title,
    statusLabel = statusLabel,
    isCompleted = isCompleted,
    isOverdue = isOverdue,
    deadlineEpochMs = deadlineEpochMs,
    deadlineText = deadlineText,
    detailUrl = detailUrl,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun ChaoxingTodoItem.toEntity(): ChaoxingTodoEntity = ChaoxingTodoEntity(
  id = id,
  courseId = courseId,
  courseName = courseName,
  title = title,
  statusLabel = statusLabel,
  isCompleted = isCompleted,
  isOverdue = isOverdue,
  deadlineEpochMs = deadlineEpochMs,
  deadlineText = deadlineText,
  detailUrl = detailUrl,
  updatedAtEpochMs = updatedAtEpochMs,
)

@Entity(
  tableName = "chaoxing_notices",
  indices = [
    Index(
      value = ["isSignInRelated", "updatedAtEpochMs"],
      name = "index_chaoxing_notices_isSignInRelated_updatedAtEpochMs",
    ),
  ],
)
data class ChaoxingNoticeEntity(
  @PrimaryKey val id: String,
  val title: String,
  val courseName: String,
  val senderName: String,
  val publishedAt: String,
  val preview: String,
  val isSignInRelated: Boolean,
  val isUnread: Boolean,
  val detailUrl: String,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): ChaoxingNotice = ChaoxingNotice(
    id = id,
    title = title,
    courseName = courseName,
    senderName = senderName,
    publishedAt = publishedAt,
    preview = preview,
    isSignInRelated = isSignInRelated,
    isUnread = isUnread,
    detailUrl = detailUrl,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun ChaoxingNotice.toEntity(): ChaoxingNoticeEntity = ChaoxingNoticeEntity(
  id = id,
  title = title,
  courseName = courseName,
  senderName = senderName,
  publishedAt = publishedAt,
  preview = preview,
  isSignInRelated = isSignInRelated,
  isUnread = isUnread,
  detailUrl = detailUrl,
  updatedAtEpochMs = updatedAtEpochMs,
)
