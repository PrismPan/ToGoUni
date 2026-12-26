package com.togouni.app.timetable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.TguHubUiState
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.rememberTguChevronRotation
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsFreeClassroom
import com.togouni.core.model.TiangongFreeClassroomZone
import com.togouni.core.model.TiangongUrpClassroomCatalog
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Pure Mochi JWXS Free Classroom Lookup — student-centric 4-zone classification on Tiangong URP `/freeClassroom/today`:
 * - Level 1: MochiSegmentedControl 4-Zone selector (`第一公教 | 第二公教 | 北区 | 其他`) + pin-as-default
 * - Level 2: Floor pills for 第一公教/第二公教; `全部 / 教学B / 教学C` for 北区; Top-4 + 2-column directory for 其他
 * - Stale-While-Revalidate loading keeping rolling KPI & settled list mounted without flashes
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JwxsFreeClassroomSection(
  state: TguHubUiState,
  bottomContentPadding: Dp,
  onQueryNow: (zoneKey: String, building: String) -> Unit,
  onQueryFiltered: (week: Int, dayOfWeek: Int, startPeriod: Int, endPeriod: Int, zoneKey: String, building: String) -> Unit,
  onForceRefresh: (zoneKey: String, building: String) -> Unit = onQueryNow,
  onSetDefaultZone: (String) -> Unit = {},
  onTriggerSync: () -> Unit = {},
) {
  val tier = LocalTguPerformanceTier.current
  val academic = state.jwxsAcademic
  val safeCurrentWeek = state.currentWeek.coerceIn(1, state.totalWeeks.coerceAtLeast(1))
  val chinaZone = remember { ZoneId.of("Asia/Shanghai") }
  val currentSlotWindow = remember(state.bellSlots) {
    JwxsAcademicAnalyzer.resolveCurrentFreeSlotWindow(LocalTime.now(chinaZone), state.bellSlots)
  }
  val defaultBlockIdx = remember(currentSlotWindow) {
    periodBlockIndexForPeriod(currentSlotWindow.currentPeriod)
  }

  val defaultZone = remember(state.jwxsDefaultFreeZone) {
    TiangongFreeClassroomZone.fromKeyOrDefault(state.jwxsDefaultFreeZone)
  }
  val catalog = remember(academic.freeClassroomCatalog) {
    academic.freeClassroomCatalog.ifEmpty { TiangongUrpClassroomCatalog.defaultCampuses }
  }

  var selectedZone by remember {
    mutableStateOf(
      if (academic.freeClassroomsQueried) {
        TiangongFreeClassroomZone.fromKeyOrDefault(academic.selectedFreeZone)
      } else {
        defaultZone
      },
    )
  }
  var selectedBuilding by remember { mutableStateOf(academic.selectedFreeBuilding) }
  var startBlockIdx by remember {
    mutableIntStateOf(
      if (!academic.freeClassroomsIsNowMode && academic.freeClassroomsStartPeriod in 1..10) {
        periodBlockIndexForPeriod(academic.freeClassroomsStartPeriod)
      } else {
        defaultBlockIdx
      },
    )
  }
  var endBlockIdx by remember {
    mutableIntStateOf(
      if (!academic.freeClassroomsIsNowMode && academic.freeClassroomsEndPeriod in 1..10) {
        periodBlockIndexForPeriod(academic.freeClassroomsEndPeriod).coerceAtLeast(startBlockIdx)
      } else {
        startBlockIdx
      },
    )
  }
  var isNowMode by remember { mutableStateOf(academic.freeClassroomsIsNowMode) }
  var sortByLongestFree by remember { mutableStateOf(true) }
  var timePickerExpanded by remember { mutableStateOf(false) }
  var directoryExpanded by remember { mutableStateOf(false) }
  var searchKeyword by remember { mutableStateOf("") }
  var selectedFloor by remember { mutableStateOf<Int?>(null) }
  var inspectedRoom by remember { mutableStateOf<JwxsFreeClassroom?>(null) }
  val expandedBuildings = remember { mutableStateMapOf<String, Boolean>() }
  val showAllInBuilding = remember { mutableStateMapOf<String, Boolean>() }

  LaunchedEffect(academic.selectedFreeZone) {
    if (academic.selectedFreeZone.isNotBlank()) {
      val vmZone = TiangongFreeClassroomZone.fromKeyOrDefault(academic.selectedFreeZone)
      if (selectedZone != vmZone) selectedZone = vmZone
    }
  }
  LaunchedEffect(academic.freeClassroomsIsNowMode) {
    isNowMode = academic.freeClassroomsIsNowMode
  }

  LaunchedEffect(Unit) {
    if (!academic.freeClassroomsQueried && !academic.freeClassroomsLoading && academic.freeClassroomsError == null) {
      selectedZone = defaultZone
      onQueryNow(defaultZone.key, "")
    }
  }

  LaunchedEffect(academic.freeClassroomsQueryRevision) {
    if (academic.freeClassroomsQueryRevision > 0) {
      timePickerExpanded = false
      expandedBuildings.clear()
      showAllInBuilding.clear()
    }
  }

  val bellStartByPeriod = remember(state.bellSlots) {
    state.bellSlots.associate { it.period to it.startTime }
  }

  val zoneScopedRooms = remember(academic.freeClassrooms, academic.freeClassroomsLoadedZone, selectedZone) {
    if (academic.freeClassroomsLoadedZone.isNotBlank() &&
      !academic.freeClassroomsLoadedZone.equals(selectedZone.key, ignoreCase = true)
    ) {
      emptyList()
    } else {
      academic.freeClassrooms.filter { TiangongFreeClassroomZone.classify(it) == selectedZone }
    }
  }

  val liveCountsByBuilding = remember(zoneScopedRooms) {
    zoneScopedRooms
      .groupBy { TiangongFreeClassroomZone.normalizedBuildingName(it) }
      .mapValues { it.value.size }
  }

  val otherBuildingCounts = remember(catalog, liveCountsByBuilding, selectedZone) {
    if (selectedZone != TiangongFreeClassroomZone.OTHER) {
      emptyList()
    } else {
      val merged = LinkedHashMap<String, Int>()
      catalog.forEach { campus ->
        campus.buildings.forEach { bld ->
          if (TiangongFreeClassroomZone.classifyBuilding(bld.name, campus.name) == TiangongFreeClassroomZone.OTHER) {
            merged[bld.name] = liveCountsByBuilding[bld.name] ?: 0
          }
        }
      }
      liveCountsByBuilding.forEach { (name, count) ->
        if (name !in merged) merged[name] = count
      }
      merged.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value > 0 }.thenByDescending { it.value })
        .map { it.key to it.value }
    }
  }

  val roomsInSelectedBuilding = remember(zoneScopedRooms, selectedBuilding) {
    if (selectedBuilding.isBlank()) {
      zoneScopedRooms
    } else {
      zoneScopedRooms.filter { room ->
        TiangongFreeClassroomZone.normalizedBuildingName(room) == selectedBuilding
      }
    }
  }

  val showDirectFloors = selectedZone == TiangongFreeClassroomZone.FIRST_PUBLIC ||
    selectedZone == TiangongFreeClassroomZone.SECOND_PUBLIC ||
    selectedBuilding.isNotBlank()

  val floorCounts = remember(roomsInSelectedBuilding, showDirectFloors) {
    if (!showDirectFloors) {
      emptyList()
    } else {
      roomsInSelectedBuilding
        .mapNotNull { room -> inferClassroomFloor(room.classroomName)?.let { it to room } }
        .groupBy({ it.first }, { it.second })
        .entries
        .sortedBy { it.key }
        .map { it.key to it.value.size }
    }
  }
  val availableFloors = remember(floorCounts) { floorCounts.map { it.first } }

  LaunchedEffect(availableFloors) {
    if (selectedFloor != null && selectedFloor !in availableFloors) {
      selectedFloor = null
    }
  }

  val filteredRooms = remember(roomsInSelectedBuilding, searchKeyword, selectedFloor) {
    val q = searchKeyword.trim()
    val searchedFloor = parseFloorSearchQuery(q)
    roomsInSelectedBuilding.filter { room ->
      val roomFloor = inferClassroomFloor(room.classroomName)
      val matchFloor = selectedFloor == null || roomFloor == selectedFloor
      val matchQuery = q.isBlank() ||
        (searchedFloor != null && roomFloor == searchedFloor) ||
        room.classroomName.contains(q, ignoreCase = true) ||
        room.buildingName.contains(q, ignoreCase = true) ||
        room.campusName.contains(q, ignoreCase = true) ||
        room.roomType.contains(q, ignoreCase = true)
      matchFloor && matchQuery
    }
  }

  val groupedRooms = remember(filteredRooms, sortByLongestFree, selectedZone) {
    filteredRooms
      .groupBy { TiangongFreeClassroomZone.normalizedBuildingName(it) }
      .entries
      .sortedWith(
        if (selectedZone == TiangongFreeClassroomZone.NORTH_CORE) {
          compareBy<Map.Entry<String, List<JwxsFreeClassroom>>> { it.key }
        } else {
          compareByDescending<Map.Entry<String, List<JwxsFreeClassroom>>> { it.value.size }
            .thenBy { it.key }
        },
      )
      .map { (building, rooms) ->
        val sorted = if (sortByLongestFree) {
          rooms.sortedWith(
            compareByDescending<JwxsFreeClassroom> { resolveRoomVisualMeta(it).continuousFreeCount }
              .thenByDescending { it.seatCount }
              .thenBy { it.classroomName },
          )
        } else {
          rooms.sortedBy { it.classroomName }
        }
        building to sorted
      }
  }

  val isAwaitingZoneResult = academic.freeClassroomsLoading ||
    (academic.freeClassroomsQueried &&
      academic.freeClassroomsLoadedZone.isNotBlank() &&
      !academic.freeClassroomsLoadedZone.equals(selectedZone.key, ignoreCase = true) &&
      academic.freeClassroomsError.isNullOrBlank())

  // Stale-While-Revalidate state retention
  var displayedKpiCount by remember { mutableIntStateOf(filteredRooms.size) }
  var settledGroupedRooms by remember { mutableStateOf(groupedRooms) }
  var settledFloorCounts by remember { mutableStateOf(floorCounts) }
  if (!isAwaitingZoneResult) {
    if (displayedKpiCount != filteredRooms.size) displayedKpiCount = filteredRooms.size
    if (settledGroupedRooms !== groupedRooms) settledGroupedRooms = groupedRooms
    if (settledFloorCounts !== floorCounts) settledFloorCounts = floorCounts
  }
  val showInitialSkeleton = isAwaitingZoneResult && settledGroupedRooms.isEmpty()
  val activeGroupedRooms = if (isAwaitingZoneResult && settledGroupedRooms.isNotEmpty()) {
    settledGroupedRooms
  } else {
    groupedRooms
  }
  val activeFloorCounts = if (isAwaitingZoneResult && showDirectFloors && settledFloorCounts.isNotEmpty()) {
    settledFloorCounts
  } else {
    floorCounts
  }
  val motionPolicy = rememberTguMotionPolicy()
  val contentLoadingAlpha by animateFloatAsState(
    targetValue = if (isAwaitingZoneResult) 0.48f else 1f,
    animationSpec = if (!motionPolicy.enableTagMotion) androidx.compose.animation.core.snap() else TguMochiMotion.fadeIn,
    label = "free_room_loading_alpha",
  )

  val rangeStartPeriod = PERIOD_BLOCKS[startBlockIdx.coerceIn(0, PERIOD_BLOCKS.lastIndex)].startPeriod
  val rangeEndPeriod = PERIOD_BLOCKS[endBlockIdx.coerceIn(0, PERIOD_BLOCKS.lastIndex)].endPeriod
  val isFloorFocusedZone = selectedZone == TiangongFreeClassroomZone.FIRST_PUBLIC ||
    selectedZone == TiangongFreeClassroomZone.SECOND_PUBLIC ||
    selectedZone == TiangongFreeClassroomZone.NORTH_CORE
  val isSingleBuildingFocus = isFloorFocusedZone || selectedBuilding.isNotBlank() || searchKeyword.isNotBlank() || activeGroupedRooms.size == 1
  val precomputedFloorSections = remember(activeGroupedRooms, isSingleBuildingFocus) {
    if (!isSingleBuildingFocus) {
      emptyMap()
    } else {
      activeGroupedRooms.associate { (bld, rooms) ->
        val sections = rooms
          .groupBy { inferClassroomFloor(it.classroomName) }
          .entries
          .sortedBy { it.key ?: Int.MAX_VALUE }
          .map { (floor, floorRooms) -> Triple(floor, floorRooms.size, floorRooms.chunked(3)) }
        bld to sections
      }
    }
  }

  fun requeryCurrentMode(zone: TiangongFreeClassroomZone, building: String = "", forceRefresh: Boolean = false) {
    if (forceRefresh) {
      onForceRefresh(zone.key, building)
      return
    }
    if (isNowMode) {
      onQueryNow(zone.key, building)
    } else {
      val todayDay = LocalDate.now(chinaZone).dayOfWeek.value
      onQueryFiltered(safeCurrentWeek, todayDay, rangeStartPeriod, rangeEndPeriod, zone.key, building)
    }
  }

  fun selectBuildingLocal(buildingName: String) {
    selectedBuilding = buildingName
    selectedFloor = null
    directoryExpanded = false
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    // 1. Unboxed Mochi Spatial Hero + 4-Zone Selector + Action Strip
    item(key = "hero_console") {
      val heroEyebrow = if (academic.freeClassroomsFromCache) {
        "${academic.freeClassroomsSlotLabel.ifBlank { "自习空间" }} · 离线缓存"
      } else {
        academic.freeClassroomsSlotLabel.ifBlank { "自习空间 · URP 实时" }
      }
      val heroHeadline = if (academic.freeClassroomsQueried || displayedKpiCount > 0) {
        "$displayedKpiCount 间空闲"
      } else {
        "空教室查询"
      }
      val heroSubtitle = if (academic.freeClassroomsQueried || displayedKpiCount > 0) {
        buildList {
          add(selectedZone.label)
          when {
            selectedBuilding.isNotBlank() -> add(selectedBuilding)
            selectedZone == TiangongFreeClassroomZone.FIRST_PUBLIC -> add("第一公共教学楼")
            selectedZone == TiangongFreeClassroomZone.SECOND_PUBLIC -> add("第二公共教学楼")
            selectedZone == TiangongFreeClassroomZone.NORTH_CORE -> add("教学B / 教学C")
            else -> add("${activeGroupedRooms.size} 栋可用")
          }
        }.joinToString(" · ")
      } else {
        "${selectedZone.label} · 按今日节次实时检索"
      }

      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        TguMochiHeroStage(
          eyebrow = heroEyebrow,
          eyebrowTone = if (academic.freeClassroomsFromCache) TguMochiTone.WARNING else TguMochiTone.NEUTRAL,
          headline = heroHeadline,
          subtitle = heroSubtitle,
          actions = {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              val showButtonSpinner = academic.freeClassroomsLoading && !academic.freeClassroomsQueried
              MochiButton(
                onClick = {
                  if (academic.freeClassroomsQueried) {
                    requeryCurrentMode(selectedZone, "", forceRefresh = true)
                  } else {
                    isNowMode = true
                    onQueryNow(selectedZone.key, "")
                  }
                },
                enabled = !academic.freeClassroomsLoading,
              ) {
                if (showButtonSpinner) {
                  MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("刷新", maxLines = 1, softWrap = false)
                } else if (academic.freeClassroomsQueried) {
                  Text("刷新实时", maxLines = 1, softWrap = false)
                } else {
                  Text("此刻有空", maxLines = 1, softWrap = false)
                }
              }
              DefaultZoneBadgePill(
                isDefault = selectedZone == defaultZone,
                enabled = !academic.freeClassroomsLoading,
                onClick = { onSetDefaultZone(selectedZone.key) },
              )
            }
          },
        )

        AnimatedZoneSegmentedBar(
          selectedZone = selectedZone,
          defaultZone = defaultZone,
          enabled = true,
          onSelectZone = { zone ->
            if (zone == selectedZone) return@AnimatedZoneSegmentedBar
            selectedZone = zone
            selectedBuilding = ""
            selectedFloor = null
            directoryExpanded = false
            expandedBuildings.clear()
            showAllInBuilding.clear()
            requeryCurrentMode(zone, "")
          },
        )

        if (isAwaitingZoneResult && settledGroupedRooms.isNotEmpty()) {
          MochiWavyProgressBar(
            progress = null,
            active = true,
            strokeWidth = 2.5.dp,
            amplitude = 0.dp,
            modifier = Modifier.fillMaxWidth(),
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          HeroActionPill(
            iconName = TguIconNames.SLIDERS,
            label = if (isNowMode) {
              "此刻有空 第${currentSlotWindow.currentPeriod}–${currentSlotWindow.nextPeriod}节"
            } else {
              "今日第 $rangeStartPeriod–$rangeEndPeriod 节"
            },
            active = timePickerExpanded || !isNowMode,
            trailingExpanded = timePickerExpanded,
            enabled = !academic.freeClassroomsLoading,
            onClick = {
              timePickerExpanded = !timePickerExpanded
              if (timePickerExpanded) directoryExpanded = false
            },
            modifier = Modifier.weight(1.45f),
          )
          HeroActionPill(
            iconName = TguIconNames.SORT,
            label = if (sortByLongestFree) "连空优先" else "按教室号",
            active = sortByLongestFree,
            trailingExpanded = null,
            onClick = { sortByLongestFree = !sortByLongestFree },
            modifier = Modifier.weight(0.95f),
          )
        }

        TguMochiExpandable(
          visible = timePickerExpanded,
          label = "free_room_time_picker",
        ) {
          TguMochiListCard(showDividers = false) {
            Box(modifier = Modifier.padding(14.dp)) {
              TodayPeriodQuickStrip(
                startBlockIdx = startBlockIdx,
                endBlockIdx = endBlockIdx,
                currentPeriod = currentSlotWindow.currentPeriod,
                bellStartByPeriod = bellStartByPeriod,
                loading = academic.freeClassroomsLoading,
                onSelectBlock = { tapped ->
                  if (startBlockIdx == endBlockIdx && tapped != startBlockIdx) {
                    val lo = minOf(startBlockIdx, tapped)
                    val hi = maxOf(startBlockIdx, tapped)
                    startBlockIdx = lo
                    endBlockIdx = hi
                  } else {
                    startBlockIdx = tapped
                    endBlockIdx = tapped
                  }
                },
                onResetToNow = {
                  isNowMode = true
                  startBlockIdx = defaultBlockIdx
                  endBlockIdx = defaultBlockIdx
                  timePickerExpanded = false
                  onQueryNow(selectedZone.key, "")
                },
                onQueryRange = {
                  isNowMode = false
                  val todayDay = LocalDate.now(chinaZone).dayOfWeek.value
                  onQueryFiltered(
                    safeCurrentWeek,
                    todayDay,
                    rangeStartPeriod,
                    rangeEndPeriod,
                    selectedZone.key,
                    "",
                  )
                },
              )
            }
          }
        }
      }
    }

    // 1b. Persistent Cache Indicator Banner
    val cacheHint = academic.freeClassroomsCacheHint?.takeIf { academic.freeClassroomsFromCache && it.isNotBlank() }
    if (cacheHint != null) {
      item(key = "cache_notice_card") {
        val needsRelogin = cacheHint.contains("过期") || cacheHint.contains("重登")
        TguMochiListCard(showDividers = false) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              TguMochiStatusChip(text = "缓存数据", tone = TguMochiTone.WARNING)
              if (needsRelogin) {
                MochiButton(
                  onClick = onTriggerSync,
                  style = MochiButtonStyle.Tonal,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                  Text("重新登录刷新", style = MochiTheme.textStyles.labelMedium, maxLines = 1, softWrap = false)
                }
              } else {
                MochiButton(
                  onClick = { requeryCurrentMode(selectedZone, "", forceRefresh = true) },
                  enabled = !academic.freeClassroomsLoading,
                  style = MochiButtonStyle.Tonal,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                  Text("重试实时", style = MochiTheme.textStyles.labelMedium, maxLines = 1, softWrap = false)
                }
              }
            }
            Text(
              text = cacheHint,
              style = MochiTheme.textStyles.bodySmall,
              color = MochiTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    // 2. Actionable Error Card
    academic.freeClassroomsError?.takeIf { it.isNotBlank() }?.let { err ->
      item(key = "error_card") {
        val isExpired = err.contains("过期") || err.contains("登录")
        MochiSurface(
          shape = MochiRoundedRectangle(16.dp),
          color = MochiTheme.colorScheme.errorContainer,
          contentColor = MochiTheme.colorScheme.onErrorContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = err,
              style = MochiTheme.textStyles.bodySmall,
              color = MochiTheme.colorScheme.onErrorContainer,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.End,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (isExpired) {
                MochiButton(onClick = onTriggerSync, style = MochiButtonStyle.Tonal) {
                  Text("重新登录教务")
                }
              } else {
                MochiButton(
                  onClick = { requeryCurrentMode(selectedZone, "", forceRefresh = true) },
                  enabled = !academic.freeClassroomsLoading,
                  style = MochiButtonStyle.Tonal,
                ) {
                  Text("重试查询", maxLines = 1, softWrap = false)
                }
              }
            }
          }
        }
      }
    }

    // 3. Search + Sub-zone / Building Pills + Floor Strip + Directory
    val hasFilterControls = academic.freeClassroomsQueried ||
      zoneScopedRooms.isNotEmpty() ||
      selectedZone == TiangongFreeClassroomZone.NORTH_CORE ||
      otherBuildingCounts.isNotEmpty()
    if (hasFilterControls) {
      item(key = "filter_strip") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (academic.freeClassroomsQueried || zoneScopedRooms.isNotEmpty()) {
            val searchHint = when (selectedZone) {
              TiangongFreeClassroomZone.FIRST_PUBLIC -> "搜房号或楼层（如 A201、C419 或 3）"
              TiangongFreeClassroomZone.SECOND_PUBLIC -> "搜房号或楼层（如 D105、C419 或 3）"
              TiangongFreeClassroomZone.NORTH_CORE -> "搜房号或楼层（如 305A、108 或 2）"
              TiangongFreeClassroomZone.OTHER -> "搜教室号或教学楼（如 机械学院楼 / 201）"
            }
            CompactRoomSearchBar(
              value = searchKeyword,
              onValueChange = { searchKeyword = it },
              placeholder = searchHint,
            )
          }

          when (selectedZone) {
            TiangongFreeClassroomZone.NORTH_CORE -> {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                QuickFilterPill(
                  label = "全部",
                  count = zoneScopedRooms.size.takeIf { it > 0 },
                  selected = selectedBuilding.isBlank(),
                  enabled = !academic.freeClassroomsLoading,
                  onClick = { selectBuildingLocal("") },
                )
                selectedZone.coreBuildings.forEach { bld ->
                  QuickFilterPill(
                    label = bld,
                    count = (liveCountsByBuilding[bld] ?: 0).takeIf { it > 0 },
                    selected = selectedBuilding == bld,
                    enabled = !academic.freeClassroomsLoading,
                    onClick = {
                      selectBuildingLocal(if (selectedBuilding == bld) "" else bld)
                    },
                  )
                }
              }
            }

            TiangongFreeClassroomZone.OTHER -> {
              if (otherBuildingCounts.isNotEmpty()) {
                val topBuildings = remember(otherBuildingCounts, selectedBuilding) {
                  val top = otherBuildingCounts.take(4).toMutableList()
                  if (selectedBuilding.isNotBlank() && top.none { it.first == selectedBuilding }) {
                    otherBuildingCounts.firstOrNull { it.first == selectedBuilding }?.let { chosen ->
                      if (top.size >= 4) top[top.lastIndex] = chosen else top.add(chosen)
                    }
                  }
                  top
                }
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  QuickFilterPill(
                    label = "全部",
                    count = zoneScopedRooms.size.takeIf { it > 0 },
                    selected = selectedBuilding.isBlank(),
                    enabled = !academic.freeClassroomsLoading,
                    onClick = { selectBuildingLocal("") },
                  )
                  topBuildings.forEach { (building, count) ->
                    QuickFilterPill(
                      label = shortBuildingLabel(building),
                      count = count.takeIf { it > 0 },
                      selected = selectedBuilding == building,
                      enabled = !academic.freeClassroomsLoading,
                      onClick = {
                        selectBuildingLocal(if (selectedBuilding == building) "" else building)
                      },
                    )
                  }
                  if (otherBuildingCounts.size > 4) {
                    QuickFilterPill(
                      label = if (directoryExpanded) "收起楼栋" else "更多(${otherBuildingCounts.size - 4}栋)",
                      count = null,
                      selected = directoryExpanded,
                      enabled = !academic.freeClassroomsLoading,
                      onClick = {
                        directoryExpanded = !directoryExpanded
                        if (directoryExpanded) timePickerExpanded = false
                      },
                    )
                  }
                }
              }

              TguMochiExpandable(
                visible = directoryExpanded && otherBuildingCounts.isNotEmpty(),
                label = "free_room_other_buildings",
              ) {
                BuildingDirectoryCard(
                  campusName = selectedZone.label,
                  buildingCounts = otherBuildingCounts,
                  totalCount = zoneScopedRooms.size,
                  hasQueried = academic.freeClassroomsQueried &&
                    academic.freeClassroomsLoadedZone.equals(selectedZone.key, ignoreCase = true),
                  selectedBuilding = selectedBuilding,
                  enabled = !academic.freeClassroomsLoading,
                  onSelect = { bld -> selectBuildingLocal(bld) },
                  onClose = { directoryExpanded = false },
                )
              }
            }

            TiangongFreeClassroomZone.FIRST_PUBLIC,
            TiangongFreeClassroomZone.SECOND_PUBLIC,
            -> Unit
          }

          TguMochiExpandable(
            visible = activeFloorCounts.size >= 2,
            label = "free_room_floor_filter",
          ) {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.graphicsLayer { alpha = contentLoadingAlpha },
            ) {
              FloorPill(
                label = "全部楼层",
                selected = selectedFloor == null,
                onClick = { selectedFloor = null },
              )
              activeFloorCounts.forEach { (floor, count) ->
                FloorPill(
                  label = "${floor}层 ($count)",
                  selected = selectedFloor == floor,
                  onClick = { selectedFloor = if (selectedFloor == floor) null else floor },
                )
              }
            }
          }
        }
      }
    }

    // 4. Shimmer Skeleton / Empty State / Building Headers & Lazy 3-Col Room Rows
    if (showInitialSkeleton) {
      item(key = "loading_skeleton") {
        FreeClassroomLoadingSkeleton(campusName = selectedZone.label)
      }
    } else if (!isAwaitingZoneResult && filteredRooms.isEmpty()) {
      item(key = "empty_state") {
        EmptyClassroomCard(
          loading = academic.freeClassroomsLoading,
          hasQueried = academic.freeClassroomsQueried,
          hasAnyLoaded = zoneScopedRooms.isNotEmpty(),
          totalLoaded = zoneScopedRooms.size,
          selectedCampus = selectedZone.label,
          selectedBuilding = selectedBuilding,
          noticeMessage = academic.freeClassroomsNotice,
          onRetryCurrent = { requeryCurrentMode(selectedZone, "", forceRefresh = true) },
          onExpandTimePicker = { timePickerExpanded = true },
          onClearFilters = {
            searchKeyword = ""
            selectedFloor = null
            if (selectedBuilding.isNotBlank()) selectBuildingLocal("")
          },
        )
      }
    } else {
      activeGroupedRooms.forEachIndexed { idx, (buildingName, rooms) ->
        val isExpanded = isSingleBuildingFocus || (expandedBuildings[buildingName] ?: (idx == 0))
        val isShowingAll = isSingleBuildingFocus || (showAllInBuilding[buildingName] == true)
        val bldKey = "b$idx"
        item(key = "hdr_$bldKey", contentType = "building_header") {
          BuildingHeaderCard(
            buildingName = buildingName,
            rooms = rooms,
            expanded = isExpanded,
            canCollapse = !isSingleBuildingFocus,
            onToggleExpand = { expandedBuildings[buildingName] = !isExpanded },
            modifier = Modifier.graphicsLayer { alpha = contentLoadingAlpha },
          )
        }
        if (isExpanded) {
          if (isSingleBuildingFocus) {
            val floorSections = precomputedFloorSections[buildingName].orEmpty()
            val hasNamedFloors = floorSections.count { it.first != null } >= 2
            floorSections.forEach { (floor, floorCount, rowChunks) ->
              val floorTag = floor?.toString() ?: "other"
              if (hasNamedFloors) {
                item(key = "flr_${idx}_$floorTag", contentType = "floor_header") {
                  FloorSectionHeader(floor = floor, count = floorCount)
                }
              }
              itemsIndexed(
                items = rowChunks,
                key = { rIdx, _ -> "row_${idx}_${floorTag}_$rIdx" },
                contentType = { _, _ -> "room_row" },
              ) { _, rowRooms ->
                ClassroomThreeColRow(
                  rooms = rowRooms,
                  onRoomClick = { inspectedRoom = it },
                  modifier = Modifier.graphicsLayer { alpha = contentLoadingAlpha },
                )
              }
            }
          } else {
            val previewLimit = 9
            val visibleRooms = if (isShowingAll || rooms.size <= previewLimit) rooms else rooms.take(previewLimit)
            val rowChunks = visibleRooms.chunked(3)
            itemsIndexed(
              items = rowChunks,
              key = { rIdx, _ -> "row_${idx}_$rIdx" },
              contentType = { _, _ -> "room_row" },
            ) { _, rowRooms ->
              ClassroomThreeColRow(
                rooms = rowRooms,
                onRoomClick = { inspectedRoom = it },
                modifier = Modifier.graphicsLayer { alpha = contentLoadingAlpha },
              )
            }
            if (!isShowingAll && rooms.size > previewLimit) {
              item(key = "more_$bldKey", contentType = "expand_footer") {
                BuildingExpandFooterRow(
                  remainingCount = rooms.size - previewLimit,
                  onExpandAllRooms = { showAllInBuilding[buildingName] = true },
                  onFocusBuilding = {
                    selectedBuilding = buildingName
                    selectedFloor = null
                  },
                )
              }
            }
          }
        }
      }
    }
  }

  inspectedRoom?.let { room ->
    ClassroomDetailDialog(
      room = room,
      slotLabel = academic.freeClassroomsSlotLabel,
      bellSlots = state.bellSlots,
      currentPeriod = currentSlotWindow.currentPeriod,
      onDismiss = { inspectedRoom = null },
    )
  }
}

@Composable
private fun BuildingHeaderCard(
  buildingName: String,
  rooms: List<JwxsFreeClassroom>,
  expanded: Boolean,
  canCollapse: Boolean,
  onToggleExpand: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tier = LocalTguPerformanceTier.current
  val semantic = MochiTheme.tguSemanticColors
  val campusLabel = remember(rooms) { rooms.firstOrNull { it.campusName.isNotBlank() }?.campusName.orEmpty() }
  val floorRangeLabel = remember(rooms) {
    val floors = rooms.mapNotNull { inferClassroomFloor(it.classroomName) }.distinct().sorted()
    when {
      floors.isEmpty() -> ""
      floors.size == 1 -> "${floors.first()}F"
      else -> "${floors.first()}–${floors.last()}F"
    }
  }
  val longFreeCount = remember(rooms) { rooms.count { resolveRoomVisualMeta(it).isLongFree } }
  val monogram = remember(buildingName) { resolveBuildingMonogram(buildingName) }
  val chevronRotation = rememberTguChevronRotation(expanded)

  MochiSurface(
    shape = MochiRoundedRectangle(20.dp),
    color = MochiDefaults.groupedContainer(),
    contentColor = MochiTheme.colorScheme.onSurface,
    enabled = canCollapse,
    onClick = if (canCollapse) onToggleExpand else null,
    modifier = modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 14.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        TguIcon(
          name = TguIconNames.HOME_BUILDING,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 20.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = buildingName,
            style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
            color = MochiTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          val metaParts = buildList {
            if (campusLabel.isNotBlank() && campusLabel != buildingName) add(campusLabel)
            if (floorRangeLabel.isNotBlank()) add(floorRangeLabel)
            if (longFreeCount > 0) add("含 ${longFreeCount} 间连空")
          }
          if (metaParts.isNotEmpty()) {
            Text(
              text = metaParts.joinToString(" · "),
              style = MochiTheme.textStyles.footnote,
              color = MochiTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = "${rooms.size} 间",
          style = MochiTheme.textStyles.body.copy(fontFeatureSettings = "tnum"),
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        if (canCollapse) {
          TguIcon(
            name = TguIconNames.CHEVRON_DOWN,
            contentDescription = if (expanded) "收起" else "展开",
            tint = MochiTheme.colorScheme.onSurfaceVariant,
            size = 18.dp,
            modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
          )
        }
      }
    }
  }
}

@Composable
private fun FloorSectionHeader(floor: Int?, count: Int) {
  Row(
    modifier = Modifier.padding(top = 4.dp, start = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    TguIcon(
      name = TguIconNames.LAYERS,
      contentDescription = null,
      tint = MochiTheme.colorScheme.onSurfaceVariant,
      size = 14.dp,
    )
    Text(
      text = if (floor != null) "${floor} 层 · ${count} 间" else "未分楼层 · ${count} 间",
      style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
      color = MochiTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun BuildingExpandFooterRow(
  remainingCount: Int,
  onExpandAllRooms: () -> Unit,
  onFocusBuilding: () -> Unit,
) {
  MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
    MochiButton(
      onClick = onExpandAllRooms,
      style = MochiButtonStyle.Tonal,
      modifier = Modifier.weight(1f),
    ) {
      Text("展开剩余 $remainingCount 间", maxLines = 1, softWrap = false)
    }
    MochiButton(
      onClick = onFocusBuilding,
      style = MochiButtonStyle.Tonal,
    ) {
      Text("按楼层看", maxLines = 1, softWrap = false)
    }
  }
}

@Composable
private fun ClassroomThreeColRow(
  rooms: List<JwxsFreeClassroom>,
  onRoomClick: (JwxsFreeClassroom) -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantic = MochiTheme.tguSemanticColors
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    rooms.forEach { room ->
      val meta = remember(room) { resolveRoomVisualMeta(room) }
      val dotColor = if (meta.isLongFree) semantic.success else MochiTheme.colorScheme.primary
      MochiSurface(
        shape = MochiRoundedRectangle(13.dp),
        color = MochiTheme.colorScheme.surfaceContainerLowest,
        contentColor = MochiTheme.colorScheme.onSurface,
        onClick = { onRoomClick(room) },
        modifier = Modifier.weight(1f),
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
          verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
              modifier = Modifier.weight(1f),
            ) {
              Box(
                modifier = Modifier
                  .size(6.dp)
                  .clip(CircleShape)
                  .background(dotColor),
              )
              Text(
                text = room.classroomName,
                style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MochiTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            meta.seatBadgeLabel?.let { seats ->
              Text(
                text = seats,
                style = MochiTheme.textStyles.labelSmall,
                color = MochiTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
              )
            }
          }
          Text(
            text = meta.compactSubLabel,
            style = MochiTheme.textStyles.labelSmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
    repeat(3 - rooms.size) {
      Spacer(modifier = Modifier.weight(1f))
    }
  }
}
