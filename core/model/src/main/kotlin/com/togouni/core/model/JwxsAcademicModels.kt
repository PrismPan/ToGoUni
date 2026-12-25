package com.togouni.core.model

import kotlinx.serialization.Serializable

@Serializable
data class JwxsGradeItem(
  val id: String,
  val termCode: String,
  val termName: String = "",
  val courseCode: String = "",
  val courseName: String,
  val credit: Double = 0.0,
  val scoreText: String = "",
  val scoreNumeric: Double? = null,
  val gpa: Double? = null,
  val courseProperty: String = "",
  val examType: String = "",
  val isRetake: Boolean = false,
  val regularScoreText: String = "",
  val finalScoreText: String = "",
  val examTime: String = "",
) {
  val hasPublishedScore: Boolean
    get() {
      if (scoreNumeric != null && scoreNumeric.isFinite()) return true
      val clean = scoreText.trim()
      if (clean.isBlank() || clean == "--" || clean == "-" || clean.equals("null", ignoreCase = true)) {
        return false
      }
      if (clean.contains("未录入") || clean.contains("尚未") || clean.contains("待出分") || clean.contains("暂无")) {
        return false
      }
      return true
    }

  val isPassed: Boolean
    get() = when {
      !hasPublishedScore -> false
      scoreNumeric != null -> scoreNumeric >= 60.0
      scoreText.contains("不及格") || scoreText.contains("未通过") || scoreText.equals("F", ignoreCase = true) -> false
      else -> true
    }

  val displayTermLabel: String
    get() = JwxsAcademicAnalyzer.formatDisplayTermLabel(termCode, termName)
}

@Serializable
data class JwxsPlanCreditSummary(
  val rootModules: List<JwxsPlanModule> = emptyList(),
  val totalRequiredCredits: Double = 0.0,
  val totalEarnedCredits: Double = 0.0,
  val totalInProgressCredits: Double = 0.0,
) {
  val totalDeficitCredits: Double
    get() = (totalRequiredCredits - totalEarnedCredits).coerceAtLeast(0.0)
}

@Serializable
data class JwxsPlanModule(
  val id: String,
  val parentId: String = "",
  val moduleName: String,
  val categoryTag: String = "",
  val requiredCredits: Double = 0.0,
  val earnedCredits: Double = 0.0,
  val inProgressCredits: Double = 0.0,
  val passedCourses: Int = 0,
  val totalCourses: Int = 0,
  val sortOrder: Int = 0,
) {
  val deficitCredits: Double
    get() = (requiredCredits - earnedCredits).coerceAtLeast(0.0)

  val completionRatio: Float
    get() = if (requiredCredits <= 0.0) {
      if (earnedCredits > 0.0) 1f else 0f
    } else {
      (earnedCredits / requiredCredits).toFloat().coerceIn(0f, 1f)
    }
}

@Serializable
data class JwxsFreeClassroom(
  val campusName: String = "",
  val buildingName: String = "",
  val classroomName: String,
  val seatCount: Int = 0,
  val roomType: String = "",
  val freePeriodsMask: String = "",
) {
  val displayName: String
    get() = listOf(buildingName, classroomName)
      .filter { it.isNotBlank() }
      .joinToString(" ")
      .ifBlank { classroomName }
}

/**
 * Persistent full-day free-classroom snapshot for a single student-facing zone
 * (`FIRST_PUBLIC` / `SECOND_PUBLIC` / `NORTH_CORE` / `OTHER`), used as an automatic fallback
 * when the URP session expires or live query is temporarily unavailable.
 */
@Serializable
data class JwxsFreeClassroomCacheSnapshot(
  val zoneKey: String,
  val dateIso: String,
  val dayOfWeek: Int,
  val week: Int = 0,
  val fetchedAtEpochMs: Long,
  val rooms: List<JwxsFreeClassroom> = emptyList(),
)

/**
 * Pure cache lookup, period filtering, and bounded upsert logic for [JwxsFreeClassroomCacheSnapshot].
 * Prefers same-day snapshots and only falls back to same day-of-week snapshots within 14 days so
 * classrooms from a different weekday are never shown misleadingly.
 */
object JwxsFreeClassroomCacheResolver {
  const val DEFAULT_MAX_ENTRIES = 12
  const val DEFAULT_MAX_WEEKDAY_AGE_DAYS = 14L

  data class CacheHit(
    val snapshot: JwxsFreeClassroomCacheSnapshot,
    val isSameDay: Boolean,
    val filteredRooms: List<JwxsFreeClassroom>,
    val availablePeriods: Set<Int>,
  )

  fun extractPeriodsFromMask(mask: String): Set<Int> = buildSet {
    mask.forEachIndexed { idx, ch -> if (ch == '1' && idx < 10) add(idx + 1) }
  }

  fun filterRoomsByPeriodRange(
    rooms: List<JwxsFreeClassroom>,
    startPeriod: Int,
    endPeriod: Int,
  ): List<JwxsFreeClassroom> {
    if (rooms.isEmpty() || startPeriod !in 1..10 || endPeriod !in startPeriod..10) return rooms
    val allDetected = rooms.flatMapTo(HashSet()) { extractPeriodsFromMask(it.freePeriodsMask) }
    if (allDetected.size < 2) return rooms
    val requested = (startPeriod..endPeriod).toSet()
    val overlapping = requested.intersect(allDetected)
    if (overlapping.isEmpty()) return emptyList()
    return rooms.filter { room ->
      val pSet = extractPeriodsFromMask(room.freePeriodsMask)
      overlapping.all { it in pSet }
    }
  }

  fun selectBestSnapshot(
    snapshots: List<JwxsFreeClassroomCacheSnapshot>,
    zoneKey: String,
    todayIso: String,
    todayDayOfWeek: Int,
    maxWeekdayAgeDays: Long = DEFAULT_MAX_WEEKDAY_AGE_DAYS,
  ): Pair<JwxsFreeClassroomCacheSnapshot, Boolean>? {
    val cleanZone = zoneKey.trim()
    if (cleanZone.isBlank() || snapshots.isEmpty()) return null
    val zoneEntries = snapshots.filter {
      it.zoneKey.equals(cleanZone, ignoreCase = true) && it.rooms.isNotEmpty()
    }
    if (zoneEntries.isEmpty()) return null

    val sameDay = zoneEntries
      .filter { it.dateIso == todayIso }
      .maxByOrNull { it.fetchedAtEpochMs }
    if (sameDay != null) return sameDay to true

    val todayDate = runCatching { java.time.LocalDate.parse(todayIso) }.getOrNull()
    val sameWeekday = zoneEntries
      .filter { entry ->
        if (entry.dayOfWeek != todayDayOfWeek) return@filter false
        if (todayDate == null) return@filter true
        val entryDate = runCatching { java.time.LocalDate.parse(entry.dateIso) }.getOrNull()
          ?: return@filter false
        val ageDays = java.time.temporal.ChronoUnit.DAYS.between(entryDate, todayDate)
        ageDays in 0L..maxWeekdayAgeDays
      }
      .maxByOrNull { it.fetchedAtEpochMs }
    return sameWeekday?.let { it to false }
  }

  fun resolveForPeriod(
    snapshots: List<JwxsFreeClassroomCacheSnapshot>,
    zoneKey: String,
    todayIso: String,
    todayDayOfWeek: Int,
    startPeriod: Int,
    endPeriod: Int,
    maxWeekdayAgeDays: Long = DEFAULT_MAX_WEEKDAY_AGE_DAYS,
  ): CacheHit? {
    val (snapshot, isSameDay) = selectBestSnapshot(
      snapshots = snapshots,
      zoneKey = zoneKey,
      todayIso = todayIso,
      todayDayOfWeek = todayDayOfWeek,
      maxWeekdayAgeDays = maxWeekdayAgeDays,
    ) ?: return null
    val availablePeriods = snapshot.rooms.flatMapTo(HashSet()) { extractPeriodsFromMask(it.freePeriodsMask) }
    val filtered = filterRoomsByPeriodRange(snapshot.rooms, startPeriod, endPeriod)
    return CacheHit(
      snapshot = snapshot,
      isSameDay = isSameDay,
      filteredRooms = filtered,
      availablePeriods = availablePeriods,
    )
  }

  fun upsertBounded(
    existing: List<JwxsFreeClassroomCacheSnapshot>,
    incoming: JwxsFreeClassroomCacheSnapshot,
    maxEntries: Int = DEFAULT_MAX_ENTRIES,
  ): List<JwxsFreeClassroomCacheSnapshot> {
    if (incoming.zoneKey.isBlank() || incoming.rooms.isEmpty()) return existing
    val normalizedZone = incoming.zoneKey.trim().uppercase()
    val cleaned = existing.filterNot {
      it.zoneKey.trim().equals(normalizedZone, ignoreCase = true) && it.dayOfWeek == incoming.dayOfWeek
    }
    return (cleaned + incoming.copy(zoneKey = normalizedZone))
      .sortedByDescending { it.fetchedAtEpochMs }
      .take(maxEntries.coerceAtLeast(1))
  }
}

@Serializable
data class JwxsBuildingOption(
  val code: String = "",
  val name: String,
)

@Serializable
data class JwxsCampusOption(
  val code: String,
  val name: String,
  val buildings: List<JwxsBuildingOption> = emptyList(),
)

/**
 * Verified Tiangong University URP official 4-campus & teaching-building classification.
 * Building `code` (`jxlh`) intentionally stays blank until live-hydrated from `/freeClassroom/index`
 * (`var buildings`) so unverified building codes are never guessed or sent to URP.
 */
object TiangongUrpClassroomCatalog {
  val defaultCampuses: List<JwxsCampusOption> = listOf(
    JwxsCampusOption(
      code = "02",
      name = "东区",
      buildings = listOf(
        "第二公共教学楼", "机械学院楼", "电气学院楼", "电信学院楼", "艺术学院楼",
        "工程训练中心", "环化学院楼", "纺织学院楼", "材料学院楼", "科研中心",
        "国际教育学院楼", "艺缘活动中心", "健身馆", "游泳馆", "副馆", "奔月运动场", "虚拟200号",
      ).map { JwxsBuildingOption(code = "", name = it) },
    ),
    JwxsCampusOption(
      code = "01",
      name = "西区",
      buildings = listOf(
        "第一公共教学楼", "人文学院楼", "管理学院楼", "经济学院楼", "工商学院楼",
        "文法学院楼", "理学院楼", "图书馆", "望星田径场周边", "望星运动场", "祥云运动场", "操场", "虚拟100号",
      ).map { JwxsBuildingOption(code = "", name = it) },
    ),
    JwxsCampusOption(
      code = "03",
      name = "北区",
      buildings = listOf(
        "大学软件园楼", "教学A", "教学B", "教学C", "教学D", "报告厅",
        "实训A", "实训B", "实训C", "实训D", "阶梯教室", "茶座", "体育部",
      ).map { JwxsBuildingOption(code = "", name = it) },
    ),
    JwxsCampusOption(
      code = "04",
      name = "师范大学校区",
      buildings = emptyList(),
    ),
  )

  val allOfficialBuildingNames: List<String> =
    defaultCampuses.flatMap { campus -> campus.buildings.map { it.name } }.distinct()
}

/**
 * Student-centric 4-zone classroom classification aligned with Tiangong University study habits:
 * - [FIRST_PUBLIC]: 第一公共教学楼 (West Campus `01`)
 * - [SECOND_PUBLIC]: 第二公共教学楼 (East Campus `02`)
 * - [NORTH_CORE]: 北区核心教学楼 — 教学B / 教学C (North Campus `03`)
 * - [OTHER]: All classrooms not in the 3 core zones above (colleges, labs, library, 北区 教学A/D/实训A-D/软件园, 师大校区, etc.)
 */
enum class TiangongFreeClassroomZone(
  val key: String,
  val label: String,
  val urpCampuses: List<String>,
  val coreBuildings: List<String>,
) {
  FIRST_PUBLIC(
    key = "first_public",
    label = "第一公教",
    urpCampuses = listOf("西区"),
    coreBuildings = listOf("第一公共教学楼"),
  ),
  SECOND_PUBLIC(
    key = "second_public",
    label = "第二公教",
    urpCampuses = listOf("东区"),
    coreBuildings = listOf("第二公共教学楼"),
  ),
  NORTH_CORE(
    key = "north_core",
    label = "北区",
    urpCampuses = listOf("北区"),
    coreBuildings = listOf("教学B", "教学C"),
  ),
  OTHER(
    key = "other",
    label = "其他",
    urpCampuses = listOf("东区", "西区", "北区", "师范大学校区"),
    coreBuildings = emptyList(),
  );

  companion object {
    const val DEFAULT_KEY = "first_public"

    fun fromKeyOrDefault(raw: String?): TiangongFreeClassroomZone {
      val trimmed = raw?.trim().orEmpty()
      if (trimmed.isEmpty()) return FIRST_PUBLIC
      return entries.firstOrNull {
        it.key.equals(trimmed, ignoreCase = true) || it.label == trimmed
      } ?: FIRST_PUBLIC
    }

    /** Classifies any [JwxsFreeClassroom] into one of the 4 student-facing zones. */
    fun classify(room: JwxsFreeClassroom): TiangongFreeClassroomZone =
      classifyBuilding(buildingName = room.buildingName, campusName = room.campusName)

    fun classifyBuilding(buildingName: String, campusName: String = ""): TiangongFreeClassroomZone {
      val bld = buildingName.trim()
      val campus = campusName.trim()
      if (bld.contains("第一公共教学楼") || bld == "第一公教" || bld == "一公教") {
        return FIRST_PUBLIC
      }
      if (bld.contains("第二公共教学楼") || bld == "第二公教" || bld == "二公教") {
        return SECOND_PUBLIC
      }
      if (bld == "教学B" || bld == "教学C" || bld == "教学B楼" || bld == "教学C楼") {
        return NORTH_CORE
      }
      if (campus.contains("北区") && (bld.startsWith("教学B") || bld.startsWith("教学C"))) {
        return NORTH_CORE
      }
      return OTHER
    }

    private val PUBLIC_CORE_ROOM_REGEX = Regex("^[A-Da-d][1-4]\\d{2}$")
    private val NORTH_CORE_ROOM_REGEX = Regex("^[1-4]\\d{2}[A-Ba-b]?$")

    /**
     * Strict room-name whitelist for core teaching zones so labs, sports venues, or
     * virtual rooms never leak into 第一公教 / 第二公教 / 北区(教学B/教学C) if URP falls
     * back to an unfiltered campus snapshot.
     */
    fun matchesCoreRoomName(zone: TiangongFreeClassroomZone, roomName: String): Boolean {
      val clean = roomName.trim()
      if (clean.isEmpty()) return false
      return when (zone) {
        FIRST_PUBLIC, SECOND_PUBLIC -> PUBLIC_CORE_ROOM_REGEX.matches(clean)
        NORTH_CORE -> NORTH_CORE_ROOM_REGEX.matches(clean)
        OTHER -> true
      }
    }

    /** Normalized building name for consistent display and grouping within each zone. */
    fun normalizedBuildingName(room: JwxsFreeClassroom): String {
      val bld = room.buildingName.trim()
      return when {
        bld.contains("第一公共教学楼") || bld == "第一公教" || bld == "一公教" -> "第一公共教学楼"
        bld.contains("第二公共教学楼") || bld == "第二公教" || bld == "二公教" -> "第二公共教学楼"
        bld.startsWith("教学B") -> "教学B"
        bld.startsWith("教学C") -> "教学C"
        else -> bld.ifBlank { "其他教室" }
      }
    }
  }
}

@Serializable
enum class JwxsCourseOverrideType(val label: String) {
  CUSTOM_COURSE("自定义课程"),
  RESCHEDULE("本地调课"),
  NOTE("课程备注"),
  HIDE("隐藏课程");

  companion object {
    fun fromNameOrDefault(raw: String): JwxsCourseOverrideType =
      entries.firstOrNull { it.name == raw } ?: NOTE
  }
}

@Serializable
data class JwxsCourseOverride(
  val id: String,
  val targetCourseId: String = "",
  val overrideType: JwxsCourseOverrideType,
  val courseName: String = "",
  val teacherName: String = "",
  val location: String = "",
  val dayOfWeek: Int = 1,
  val startPeriod: Int = 1,
  val periodSpan: Int = 2,
  val weekMask: String = "1".repeat(20),
  val noteText: String = "",
  val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class JwxsCourseSelectionItem(
  val courseCode: String = "",
  val sequenceNumber: String = "",
  val courseName: String,
  val teacherName: String = "",
  val credit: Double = 0.0,
  val propertyName: String = "",
  val statusText: String = "已选",
)

@Serializable
data class JwxsEvaluationStatus(
  val pendingCount: Int = 0,
  val totalCount: Int = 0,
  val pendingCourseNames: List<String> = emptyList(),
  val summaryText: String = "",
) {
  val hasPending: Boolean get() = pendingCount > 0
}

@Serializable
data class TermGpaPoint(
  val termCode: String,
  val termLabel: String,
  val weightedGpa: Double,
  val weightedAvgScore: Double,
  val totalCredits: Double,
  val courseCount: Int,
)

@Serializable
data class ScoreBucketCount(
  val label: String,
  val count: Int,
)

@Serializable
data class GpaSimulationResult(
  val weightedGpa: Double,
  val weightedAvgScore: Double,
  val totalCredits: Double,
  val includedCourses: Int,
  val baselineGpa: Double,
  val deltaGpa: Double,
)

@Serializable
data class FreeSlotWindow(
  val currentPeriod: Int,
  val nextPeriod: Int,
  val label: String,
  val isAfterLastClass: Boolean = false,
)
