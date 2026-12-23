package com.togouni.core.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.JwxsCourseOverrideType
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.JwxsPlanModule
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingTrackMode

@Entity(
  tableName = "jwxs_grades",
  indices = [
    Index(value = ["termCode", "courseCode"], name = "index_jwxs_grades_termCode_courseCode"),
  ],
)
data class JwxsGradeEntity(
  @PrimaryKey val id: String,
  val termCode: String,
  val termName: String,
  val courseCode: String,
  val courseName: String,
  val credit: Double,
  val scoreText: String,
  val scoreNumeric: Double?,
  val gpa: Double?,
  val courseProperty: String,
  val examType: String,
  val isRetake: Boolean,
  val regularScoreText: String,
  val finalScoreText: String,
  val examTime: String,
) {
  fun toDomain(): JwxsGradeItem = JwxsGradeItem(
    id = id,
    termCode = termCode,
    termName = termName,
    courseCode = courseCode,
    courseName = courseName,
    credit = credit,
    scoreText = scoreText,
    scoreNumeric = scoreNumeric,
    gpa = gpa,
    courseProperty = courseProperty,
    examType = examType,
    isRetake = isRetake,
    regularScoreText = regularScoreText,
    finalScoreText = finalScoreText,
    examTime = examTime,
  )
}

fun JwxsGradeItem.toEntity(): JwxsGradeEntity = JwxsGradeEntity(
  id = id,
  termCode = termCode,
  termName = termName,
  courseCode = courseCode,
  courseName = courseName,
  credit = credit,
  scoreText = scoreText,
  scoreNumeric = scoreNumeric,
  gpa = gpa,
  courseProperty = courseProperty,
  examType = examType,
  isRetake = isRetake,
  regularScoreText = regularScoreText,
  finalScoreText = finalScoreText,
  examTime = examTime,
)

@Entity(
  tableName = "jwxs_plan_modules",
  indices = [
    Index(value = ["parentId", "sortOrder"], name = "index_jwxs_plan_modules_parentId_sortOrder"),
  ],
)
data class JwxsPlanModuleEntity(
  @PrimaryKey val id: String,
  val parentId: String,
  val moduleName: String,
  val categoryTag: String,
  val requiredCredits: Double,
  val earnedCredits: Double,
  val inProgressCredits: Double,
  val passedCourses: Int,
  val totalCourses: Int,
  val sortOrder: Int,
) {
  fun toDomain(): JwxsPlanModule = JwxsPlanModule(
    id = id,
    parentId = parentId,
    moduleName = moduleName,
    categoryTag = categoryTag,
    requiredCredits = requiredCredits,
    earnedCredits = earnedCredits,
    inProgressCredits = inProgressCredits,
    passedCourses = passedCourses,
    totalCourses = totalCourses,
    sortOrder = sortOrder,
  )
}

fun JwxsPlanModule.toEntity(): JwxsPlanModuleEntity = JwxsPlanModuleEntity(
  id = id,
  parentId = parentId,
  moduleName = moduleName,
  categoryTag = categoryTag,
  requiredCredits = requiredCredits,
  earnedCredits = earnedCredits,
  inProgressCredits = inProgressCredits,
  passedCourses = passedCourses,
  totalCourses = totalCourses,
  sortOrder = sortOrder,
)

@Entity(
  tableName = "jwxs_custom_course_overrides",
  indices = [
    Index(value = ["overrideType", "targetCourseId"], name = "index_jwxs_custom_course_overrides_type_target"),
  ],
)
data class JwxsCourseOverrideEntity(
  @PrimaryKey val id: String,
  val targetCourseId: String,
  val overrideType: String,
  val courseName: String,
  val teacherName: String,
  val location: String,
  val dayOfWeek: Int,
  val startPeriod: Int,
  val periodSpan: Int,
  val weekMask: String,
  val noteText: String,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): JwxsCourseOverride = JwxsCourseOverride(
    id = id,
    targetCourseId = targetCourseId,
    overrideType = JwxsCourseOverrideType.fromNameOrDefault(overrideType),
    courseName = courseName,
    teacherName = teacherName,
    location = location,
    dayOfWeek = dayOfWeek,
    startPeriod = startPeriod,
    periodSpan = periodSpan,
    weekMask = weekMask,
    noteText = noteText,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun JwxsCourseOverride.toEntity(): JwxsCourseOverrideEntity = JwxsCourseOverrideEntity(
  id = id,
  targetCourseId = targetCourseId,
  overrideType = overrideType.name,
  courseName = courseName,
  teacherName = teacherName,
  location = location,
  dayOfWeek = dayOfWeek,
  startPeriod = startPeriod,
  periodSpan = periodSpan,
  weekMask = weekMask,
  noteText = noteText,
  updatedAtEpochMs = updatedAtEpochMs,
)

@Entity(
  tableName = "ujing_tracked_machines",
  indices = [
    Index(value = ["active", "trackMode", "expectedEndEpochMs"], name = "index_ujing_tracked_machines_active_mode_end"),
  ],
)
data class UjingTrackedMachineEntity(
  @PrimaryKey val deviceId: String,
  val qrCode: String,
  val label: String,
  val storeId: String,
  val storeName: String,
  val serviceCategory: String,
  val trackMode: String,
  val orderId: String,
  val modeName: String,
  val startedAtEpochMs: Long,
  val expectedEndEpochMs: Long,
  val lastStatusText: String,
  val lastCheckedAtEpochMs: Long,
  val notifiedPreEnd: Boolean,
  val notifiedDone: Boolean,
  val active: Boolean,
) {
  fun toDomain(): TrackedUjingMachine = TrackedUjingMachine(
    deviceId = deviceId,
    qrCode = qrCode,
    label = label,
    storeId = storeId,
    storeName = storeName,
    serviceCategory = UjingServiceCategory.fromNameOrDefault(serviceCategory),
    trackMode = UjingTrackMode.fromNameOrDefault(trackMode),
    orderId = orderId,
    modeName = modeName,
    startedAtEpochMs = startedAtEpochMs,
    expectedEndEpochMs = expectedEndEpochMs,
    lastStatusText = lastStatusText,
    lastCheckedAtEpochMs = lastCheckedAtEpochMs,
    notifiedPreEnd = notifiedPreEnd,
    notifiedDone = notifiedDone,
    active = active,
  )
}

fun TrackedUjingMachine.toEntity(): UjingTrackedMachineEntity = UjingTrackedMachineEntity(
  deviceId = deviceId,
  qrCode = qrCode,
  label = label,
  storeId = storeId,
  storeName = storeName,
  serviceCategory = serviceCategory.name,
  trackMode = trackMode.name,
  orderId = orderId,
  modeName = modeName,
  startedAtEpochMs = startedAtEpochMs,
  expectedEndEpochMs = expectedEndEpochMs,
  lastStatusText = lastStatusText,
  lastCheckedAtEpochMs = lastCheckedAtEpochMs,
  notifiedPreEnd = notifiedPreEnd,
  notifiedDone = notifiedDone,
  active = active,
)

@Entity(
  tableName = "ujing_bill_history",
  indices = [
    Index(value = ["category", "occurredAtEpochMs"], name = "index_ujing_bill_history_category_occurredAt"),
  ],
)
data class UjingBillHistoryEntity(
  @PrimaryKey val orderId: String,
  val category: String,
  val storeName: String,
  val deviceNo: String,
  val amountFen: Long,
  val occurredAtEpochMs: Long,
  val occurredAtText: String,
  val statusText: String,
  val extraMeta: String,
) {
  fun toDomain(): UjingBillHistoryItem = UjingBillHistoryItem(
    orderId = orderId,
    category = UjingServiceCategory.fromNameOrDefault(category),
    storeName = storeName,
    deviceNo = deviceNo,
    amountFen = amountFen,
    occurredAtEpochMs = occurredAtEpochMs,
    occurredAtText = occurredAtText,
    statusText = statusText,
    extraMeta = extraMeta,
  )
}

fun UjingBillHistoryItem.toEntity(): UjingBillHistoryEntity = UjingBillHistoryEntity(
  orderId = orderId,
  category = category.name,
  storeName = storeName,
  deviceNo = deviceNo,
  amountFen = amountFen,
  occurredAtEpochMs = occurredAtEpochMs,
  occurredAtText = occurredAtText,
  statusText = statusText,
  extraMeta = extraMeta,
)

@Entity(
  tableName = "electricity_daily_snapshots",
  primaryKeys = ["roomKey", "dayKey"],
  indices = [
    Index(value = ["roomKey", "recordedAtEpochMs"], name = "index_electricity_daily_snapshots_roomKey_recordedAt"),
  ],
)
data class ElectricityDailySnapshotEntity(
  val roomKey: String,
  val dayKey: String,
  val roomLabel: String,
  val remainingKwh: Double,
  val rawSummary: String,
  val recordedAtEpochMs: Long,
) {
  fun toDomain(): ElectricityDailySnapshot = ElectricityDailySnapshot(
    roomKey = roomKey,
    dayKey = dayKey,
    roomLabel = roomLabel,
    remainingKwh = remainingKwh,
    rawSummary = rawSummary,
    recordedAtEpochMs = recordedAtEpochMs,
  )
}

fun ElectricityDailySnapshot.toEntity(): ElectricityDailySnapshotEntity = ElectricityDailySnapshotEntity(
  roomKey = roomKey,
  dayKey = dayKey,
  roomLabel = roomLabel,
  remainingKwh = remainingKwh,
  rawSummary = rawSummary,
  recordedAtEpochMs = recordedAtEpochMs,
)
