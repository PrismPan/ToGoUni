package com.togouni.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [
    CourseSessionEntity::class,
    BellSlotEntity::class,
    WalletSnapshotEntity::class,
    CardTransactionEntity::class,
    ConnectorHealthEntity::class,
    UjingDeviceEntity::class,
    ChaoxingCourseEntity::class,
    ChaoxingTodoEntity::class,
    ChaoxingNoticeEntity::class,
    JwxsGradeEntity::class,
    JwxsPlanModuleEntity::class,
    JwxsCourseOverrideEntity::class,
    UjingTrackedMachineEntity::class,
    UjingBillHistoryEntity::class,
    ElectricityDailySnapshotEntity::class,
    ChaoxingLibraryFavoriteEntity::class,
    ChaoxingLibraryReservationEntity::class,
    ChaoxingWorkDraftEntity::class,
    ParcelPickupItemEntity::class,
    ParcelWaybillEntity::class,
  ],
  version = 6,
  exportSchema = false,
)
abstract class TguDatabase : RoomDatabase() {
  abstract fun timetableDao(): TimetableDao
  abstract fun walletDao(): WalletDao
  abstract fun connectorHealthDao(): ConnectorHealthDao
  abstract fun ujingDao(): UjingDao
  abstract fun chaoxingDao(): ChaoxingDao
  abstract fun jwxsAcademicDao(): JwxsAcademicDao
  abstract fun parcelDao(): ParcelDao

  companion object {
    val MIGRATION_1_2_STATEMENTS: List<String> = listOf(
      """
      CREATE TABLE IF NOT EXISTS `ujing_devices` (
        `deviceId` TEXT NOT NULL,
        `qrCode` TEXT NOT NULL,
        `label` TEXT NOT NULL,
        `serviceCategory` TEXT NOT NULL,
        `storeId` TEXT NOT NULL,
        `macAddress` TEXT NOT NULL,
        `moduleTypeCode` INTEGER NOT NULL,
        `deviceTypeId` INTEGER NOT NULL,
        `createOrderEnabled` INTEGER NOT NULL,
        `statusText` TEXT NOT NULL,
        `pinned` INTEGER NOT NULL,
        `updatedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`deviceId`)
      )
      """.trimIndent(),
      """
      CREATE TABLE IF NOT EXISTS `chaoxing_courses` (
        `courseId` TEXT NOT NULL,
        `clazzId` TEXT NOT NULL,
        `cpi` TEXT NOT NULL,
        `courseName` TEXT NOT NULL,
        `teacherName` TEXT NOT NULL,
        PRIMARY KEY(`courseId`)
      )
      """.trimIndent(),
      """
      CREATE TABLE IF NOT EXISTS `chaoxing_todos` (
        `id` TEXT NOT NULL,
        `courseId` TEXT NOT NULL,
        `courseName` TEXT NOT NULL,
        `title` TEXT NOT NULL,
        `statusLabel` TEXT NOT NULL,
        `isCompleted` INTEGER NOT NULL,
        `isOverdue` INTEGER NOT NULL,
        `deadlineEpochMs` INTEGER,
        `deadlineText` TEXT NOT NULL,
        `detailUrl` TEXT NOT NULL,
        `updatedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent(),
      """
      CREATE TABLE IF NOT EXISTS `chaoxing_notices` (
        `id` TEXT NOT NULL,
        `title` TEXT NOT NULL,
        `courseName` TEXT NOT NULL,
        `senderName` TEXT NOT NULL,
        `publishedAt` TEXT NOT NULL,
        `preview` TEXT NOT NULL,
        `isSignInRelated` INTEGER NOT NULL,
        `isUnread` INTEGER NOT NULL,
        `detailUrl` TEXT NOT NULL,
        `updatedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent(),
    )

    /** Non-destructive v1 -> v2 migration preserving existing V0.5 timetable, wallet, and health tables. */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_1_2_STATEMENTS.forEach { sql -> db.execSQL(sql) }
      }
    }

    val MIGRATION_2_3_STATEMENTS: List<String> = listOf(
      "CREATE INDEX IF NOT EXISTS `index_courses_dayOfWeek_startPeriod` ON `courses` (`dayOfWeek`, `startPeriod`)",
      "CREATE INDEX IF NOT EXISTS `index_card_transactions_occurredAt` ON `card_transactions` (`occurredAt`)",
      "CREATE INDEX IF NOT EXISTS `index_ujing_devices_pinned_updatedAtEpochMs` ON `ujing_devices` (`pinned`, `updatedAtEpochMs`)",
      "CREATE INDEX IF NOT EXISTS `index_chaoxing_todos_isCompleted_isOverdue_deadlineEpochMs` ON `chaoxing_todos` (`isCompleted`, `isOverdue`, `deadlineEpochMs`)",
      "CREATE INDEX IF NOT EXISTS `index_chaoxing_notices_isSignInRelated_updatedAtEpochMs` ON `chaoxing_notices` (`isSignInRelated`, `updatedAtEpochMs`)",
    )

    /** Non-destructive v2 -> v3 migration adding composite query indices without touching stored rows. */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_2_3_STATEMENTS.forEach { sql -> db.execSQL(sql) }
      }
    }

    val MIGRATION_3_4_STATEMENTS: List<String> = listOf(
      """
      CREATE TABLE IF NOT EXISTS `jwxs_grades` (
        `id` TEXT NOT NULL,
        `termCode` TEXT NOT NULL,
        `termName` TEXT NOT NULL,
        `courseCode` TEXT NOT NULL,
        `courseName` TEXT NOT NULL,
        `credit` REAL NOT NULL,
        `scoreText` TEXT NOT NULL,
        `scoreNumeric` REAL,
        `gpa` REAL,
        `courseProperty` TEXT NOT NULL,
        `examType` TEXT NOT NULL,
        `isRetake` INTEGER NOT NULL,
        `regularScoreText` TEXT NOT NULL,
        `finalScoreText` TEXT NOT NULL,
        `examTime` TEXT NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_jwxs_grades_termCode_courseCode` ON `jwxs_grades` (`termCode`, `courseCode`)",
      """
      CREATE TABLE IF NOT EXISTS `jwxs_plan_modules` (
        `id` TEXT NOT NULL,
        `parentId` TEXT NOT NULL,
        `moduleName` TEXT NOT NULL,
        `categoryTag` TEXT NOT NULL,
        `requiredCredits` REAL NOT NULL,
        `earnedCredits` REAL NOT NULL,
        `inProgressCredits` REAL NOT NULL,
        `passedCourses` INTEGER NOT NULL,
        `totalCourses` INTEGER NOT NULL,
        `sortOrder` INTEGER NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_jwxs_plan_modules_parentId_sortOrder` ON `jwxs_plan_modules` (`parentId`, `sortOrder`)",
      """
      CREATE TABLE IF NOT EXISTS `jwxs_custom_course_overrides` (
        `id` TEXT NOT NULL,
        `targetCourseId` TEXT NOT NULL,
        `overrideType` TEXT NOT NULL,
        `courseName` TEXT NOT NULL,
        `teacherName` TEXT NOT NULL,
        `location` TEXT NOT NULL,
        `dayOfWeek` INTEGER NOT NULL,
        `startPeriod` INTEGER NOT NULL,
        `periodSpan` INTEGER NOT NULL,
        `weekMask` TEXT NOT NULL,
        `noteText` TEXT NOT NULL,
        `updatedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_jwxs_custom_course_overrides_type_target` ON `jwxs_custom_course_overrides` (`overrideType`, `targetCourseId`)",
      """
      CREATE TABLE IF NOT EXISTS `ujing_tracked_machines` (
        `deviceId` TEXT NOT NULL,
        `qrCode` TEXT NOT NULL,
        `label` TEXT NOT NULL,
        `storeId` TEXT NOT NULL,
        `storeName` TEXT NOT NULL,
        `serviceCategory` TEXT NOT NULL,
        `trackMode` TEXT NOT NULL,
        `orderId` TEXT NOT NULL,
        `modeName` TEXT NOT NULL,
        `startedAtEpochMs` INTEGER NOT NULL,
        `expectedEndEpochMs` INTEGER NOT NULL,
        `lastStatusText` TEXT NOT NULL,
        `lastCheckedAtEpochMs` INTEGER NOT NULL,
        `notifiedPreEnd` INTEGER NOT NULL,
        `notifiedDone` INTEGER NOT NULL,
        `active` INTEGER NOT NULL,
        PRIMARY KEY(`deviceId`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_ujing_tracked_machines_active_mode_end` ON `ujing_tracked_machines` (`active`, `trackMode`, `expectedEndEpochMs`)",
      """
      CREATE TABLE IF NOT EXISTS `ujing_bill_history` (
        `orderId` TEXT NOT NULL,
        `category` TEXT NOT NULL,
        `storeName` TEXT NOT NULL,
        `deviceNo` TEXT NOT NULL,
        `amountFen` INTEGER NOT NULL,
        `occurredAtEpochMs` INTEGER NOT NULL,
        `occurredAtText` TEXT NOT NULL,
        `statusText` TEXT NOT NULL,
        `extraMeta` TEXT NOT NULL,
        PRIMARY KEY(`orderId`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_ujing_bill_history_category_occurredAt` ON `ujing_bill_history` (`category`, `occurredAtEpochMs`)",
      """
      CREATE TABLE IF NOT EXISTS `electricity_daily_snapshots` (
        `roomKey` TEXT NOT NULL,
        `dayKey` TEXT NOT NULL,
        `roomLabel` TEXT NOT NULL,
        `remainingKwh` REAL NOT NULL,
        `rawSummary` TEXT NOT NULL,
        `recordedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`roomKey`, `dayKey`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_electricity_daily_snapshots_roomKey_recordedAt` ON `electricity_daily_snapshots` (`roomKey`, `recordedAtEpochMs`)",
    )

    /** Non-destructive v3 -> v4 migration adding V1.5 academic, Ujing tracking/archive, and electricity snapshot tables. */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
      override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_3_4_STATEMENTS.forEach { sql -> db.execSQL(sql) }
      }
    }

    val MIGRATION_4_5_STATEMENTS: List<String> = listOf(
      """
      CREATE TABLE IF NOT EXISTS `chaoxing_library_favorites` (
        `id` TEXT NOT NULL,
        `roomId` TEXT NOT NULL,
        `campusName` TEXT NOT NULL,
        `roomName` TEXT NOT NULL,
        `seatNum` TEXT NOT NULL,
        `note` TEXT NOT NULL,
        `pinnedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_chaoxing_library_favorites_roomId_pinnedAt` ON `chaoxing_library_favorites` (`roomId`, `pinnedAtEpochMs`)",
      """
      CREATE TABLE IF NOT EXISTS `chaoxing_library_reservations` (
        `reservationId` TEXT NOT NULL,
        `roomId` TEXT NOT NULL,
        `roomName` TEXT NOT NULL,
        `seatNum` TEXT NOT NULL,
        `dayText` TEXT NOT NULL,
        `timeSlotText` TEXT NOT NULL,
        `statusText` TEXT NOT NULL,
        `isActive` INTEGER NOT NULL,
        `startEpochMs` INTEGER,
        `endEpochMs` INTEGER,
        `updatedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`reservationId`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_chaoxing_library_reservations_active_updatedAt` ON `chaoxing_library_reservations` (`isActive`, `updatedAtEpochMs`)",
      """
      CREATE TABLE IF NOT EXISTS `chaoxing_work_drafts` (
        `workId` TEXT NOT NULL,
        `courseId` TEXT NOT NULL,
        `courseName` TEXT NOT NULL,
        `workTitle` TEXT NOT NULL,
        `answerText` TEXT NOT NULL,
        `attachmentUrisJson` TEXT NOT NULL,
        `detailUrl` TEXT NOT NULL,
        `updatedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`workId`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_chaoxing_work_drafts_courseId_updatedAt` ON `chaoxing_work_drafts` (`courseId`, `updatedAtEpochMs`)",
    )

    /** Non-destructive v4 -> v5 migration adding V1.6 Chaoxing library favorites, reservations, and work drafts tables. */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
      override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_4_5_STATEMENTS.forEach { sql -> db.execSQL(sql) }
      }
    }

    val MIGRATION_5_6_STATEMENTS: List<String> = listOf(
      """
      CREATE TABLE IF NOT EXISTS `parcel_pickup_items` (
        `id` TEXT NOT NULL,
        `pickupCode` TEXT NOT NULL,
        `stationName` TEXT NOT NULL,
        `campusZone` TEXT NOT NULL,
        `platform` TEXT NOT NULL,
        `waybillNumber` TEXT NOT NULL,
        `carrierCode` TEXT NOT NULL,
        `note` TEXT NOT NULL,
        `status` TEXT NOT NULL,
        `pinned` INTEGER NOT NULL,
        `receivedAtEpochMs` INTEGER NOT NULL,
        `pickedUpAtEpochMs` INTEGER,
        `updatedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_parcel_pickup_items_status_pinned_updatedAt` ON `parcel_pickup_items` (`status`, `pinned`, `updatedAtEpochMs`)",
      """
      CREATE TABLE IF NOT EXISTS `parcel_waybills` (
        `waybillNumber` TEXT NOT NULL,
        `carrierCode` TEXT NOT NULL,
        `platform` TEXT NOT NULL,
        `label` TEXT NOT NULL,
        `pickupCode` TEXT NOT NULL,
        `stationName` TEXT NOT NULL,
        `status` TEXT NOT NULL,
        `latestSummary` TEXT NOT NULL,
        `eventsJson` TEXT NOT NULL,
        `isArchived` INTEGER NOT NULL,
        `lastCheckedAtEpochMs` INTEGER NOT NULL,
        `updatedAtEpochMs` INTEGER NOT NULL,
        PRIMARY KEY(`waybillNumber`)
      )
      """.trimIndent(),
      "CREATE INDEX IF NOT EXISTS `index_parcel_waybills_archived_updatedAt` ON `parcel_waybills` (`isArchived`, `updatedAtEpochMs`)",
    )

    /** Non-destructive v5 -> v6 migration adding V2.0 parcel pickup and waybill tables. */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
      override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_5_6_STATEMENTS.forEach { sql -> db.execSQL(sql) }
      }
    }

    fun build(context: Context): TguDatabase =
      Room.databaseBuilder(
        context.applicationContext,
        TguDatabase::class.java,
        "togouni_campus.db",
      )
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        .build()
  }
}
