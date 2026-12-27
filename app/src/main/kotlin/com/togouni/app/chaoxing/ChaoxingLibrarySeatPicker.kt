package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.connector.chaoxing.ChaoxingLibraryTimeSlot
import com.togouni.core.designsystem.components.LocalTguSheetDismiss
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiFilterDropdown
import com.togouni.core.designsystem.components.TguMochiFilterTabBar
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.model.ChaoxingLibraryRoom
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

private val QUICK_DURATION_OPTIONS = listOf(2 to "1小时", 4 to "2小时", 8 to "4小时", 99 to "至闭馆")
private val QUICK_DURATION_LABELS = persistentListOf("1小时", "2小时", "4小时", "至闭馆")

@Composable
internal fun LibraryQuickReserveDialog(
  visible: Boolean,
  expansion: ChaoxingExpansionState,
  actions: TguChaoxingActions,
  onDismiss: () -> Unit,
  onOpenManualPicker: (ChaoxingLibraryRoom, String) -> Unit,
) {
  val view = LocalView.current
  val today = remember { java.time.LocalDate.now() }
  val tomorrow = remember(today) { today.plusDays(1) }

  val favRoomIds = remember(expansion.libraryFavorites) {
    expansion.libraryFavorites.map { it.roomId }.toSet()
  }
  val orderedRooms = remember(expansion.libraryRooms, favRoomIds) {
    val favs = expansion.libraryRooms.filter { it.roomId in favRoomIds }
    val others = expansion.libraryRooms.filterNot { it.roomId in favRoomIds }
    (favs + others).distinctBy { it.roomId }
  }
  var selectedRoomId by rememberSaveable { mutableStateOf(orderedRooms.firstOrNull()?.roomId.orEmpty()) }
  val activeRoom = remember(orderedRooms, selectedRoomId) {
    orderedRooms.firstOrNull { it.roomId == selectedRoomId } ?: orderedRooms.firstOrNull()
  }

  var selectedDayOffset by rememberSaveable(activeRoom?.roomId) { mutableStateOf(0) }
  var autoSwitchedTomorrow by rememberSaveable(activeRoom?.roomId) { mutableStateOf(false) }
  var targetSlotCount by rememberSaveable(activeRoom?.roomId) { mutableStateOf(4) }
  var seatSkipIndex by remember(activeRoom?.roomId, selectedDayOffset, targetSlotCount) { mutableStateOf(0) }

  val targetDate = if (selectedDayOffset == 0) today else tomorrow
  val targetDayIso = targetDate.toString()
  val dayShortLabel = if (selectedDayOffset == 0) "今天" else "明天"

  LaunchedEffect(visible, activeRoom?.roomId, targetDayIso) {
    if (!visible) return@LaunchedEffect
    val room = activeRoom ?: return@LaunchedEffect
    actions.onLoadLibraryRoomDetail(room.roomId, targetDayIso, room.capacity)
  }

  val detail = if (activeRoom != null) {
    expansion.libraryRoomDetail?.takeIf {
      it.roomId == activeRoom.roomId && it.dayIso == targetDayIso
    }
  } else {
    null
  }
  val loading = activeRoom != null &&
    expansion.selectedLibraryRoomId == activeRoom.roomId &&
    expansion.libraryRoomDetailLoading
  val slots = detail?.slots.orEmpty()

  LaunchedEffect(visible, detail?.roomId, detail?.dayIso, slots.size) {
    if (visible && detail != null && selectedDayOffset == 0 && !autoSwitchedTomorrow && slots.none { !it.isUnavailable }) {
      autoSwitchedTomorrow = true
      selectedDayOffset = 1
    }
  }

  val rangePair = remember(slots, targetSlotCount) {
    val firstAvail = slots.indexOfFirst { !it.isUnavailable }
    if (firstAvail < 0) {
      null
    } else {
      val block = contiguousBlockOf(slots, firstAvail)
      val endIdx = minOf(block.last, firstAvail + targetSlotCount - 1)
      firstAvail to endIdx
    }
  }
  val startSlot = rangePair?.let { slots[it.first] }
  val endSlot = rangePair?.let { slots[it.second] }

  LaunchedEffect(visible, activeRoom?.roomId, targetDayIso, startSlot?.startTime, endSlot?.endTime) {
    if (!visible) return@LaunchedEffect
    val room = activeRoom ?: return@LaunchedEffect
    val s = startSlot?.startTime ?: return@LaunchedEffect
    val e = endSlot?.endTime ?: return@LaunchedEffect
    actions.onRefreshLibraryUsedSeats(room.roomId, targetDayIso, s, e)
  }

  val favSeatNums = remember(expansion.libraryFavorites, activeRoom?.roomId) {
    val roomId = activeRoom?.roomId ?: return@remember emptySet()
    expansion.libraryFavorites
      .filter { it.roomId == roomId && it.seatNum.isNotBlank() }
      .map { it.seatNum }
      .toSet()
  }
  val availableSeats = remember(detail, startSlot, endSlot, expansion.libraryExtraOccupiedSeats, favSeatNums) {
    if (detail != null && startSlot != null && endSlot != null) {
      val free = detail.seatsForRange(
        startMin = startSlot.startMinutes,
        endMin = endSlot.endMinutes,
        extraOccupied = expansion.libraryExtraOccupiedSeats,
      ).filter { it.isAvailable }
      val favFree = free.filter { it.seatNum in favSeatNums }
      val otherFree = free.filterNot { it.seatNum in favSeatNums }
      favFree + otherFree
    } else {
      emptyList()
    }
  }
  val recommendedSeat = if (availableSeats.isNotEmpty()) {
    availableSeats[seatSkipIndex % availableSeats.size]
  } else {
    null
  }
  val isRecommendedFav = recommendedSeat != null && recommendedSeat.seatNum in favSeatNums
  val readyToSubmit = !loading && !expansion.libraryActionBusy && activeRoom != null &&
    startSlot != null && endSlot != null && recommendedSeat != null
  val dayLabels = remember(today, tomorrow) {
    persistentListOf("今天 ${today.monthValue}/${today.dayOfMonth}", "明天 ${tomorrow.monthValue}/${tomorrow.dayOfMonth}")
  }
  val durationIndex = QUICK_DURATION_OPTIONS.indexOfFirst { it.first == targetSlotCount }.coerceAtLeast(1)

  TguMochiSheet(
    visible = visible && activeRoom != null,
    title = "一键智能选座",
    onDismiss = { if (!expansion.libraryActionBusy) onDismiss() },
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Medium,
    verticalArrangement = Arrangement.spacedBy(12.dp),
    actions = {
      val dismissSheet = LocalTguSheetDismiss.current
      MochiBarButton(
        text = "自选座位",
        onClick = {
          val room = activeRoom ?: return@MochiBarButton
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          dismissSheet?.invoke()
          onOpenManualPicker(room, recommendedSeat?.seatNum.orEmpty())
        },
        enabled = !expansion.libraryActionBusy && activeRoom != null,
      )
    },
  ) {
    val room = activeRoom ?: return@TguMochiSheet
    val dismissSheet = LocalTguSheetDismiss.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      if (loading) {
        MochiWavyProgressBar(
          progress = null,
          active = true,
          strokeWidth = 2.dp,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      TguMochiSheetHeroStage(
        eyebrow = when {
          loading -> "正在匹配空座"
          isRecommendedFav -> "常用座推荐"
          recommendedSeat != null -> "推荐空座"
          else -> "暂无可用时段"
        },
        eyebrowTone = when {
          isRecommendedFav -> TguMochiTone.SUCCESS
          recommendedSeat != null -> TguMochiTone.PRIMARY
          else -> TguMochiTone.NEUTRAL
        },
        headline = when {
          loading -> "匹配中…"
          recommendedSeat != null -> "${recommendedSeat.seatNum}号座"
          else -> "暂无空座"
        },
        subtitle = if (!loading && startSlot != null && endSlot != null && recommendedSeat != null) {
          "${room.roomName} · $dayShortLabel ${startSlot.startTime}–${endSlot.endTime} · 余 ${availableSeats.size} 座" +
            (detail?.pauseTimeSummary?.takeIf(String::isNotBlank)?.let { "（避开暂停 $it）" }.orEmpty())
        } else if (loading) {
          "正在查询「${room.roomName}」实时空位…"
        } else {
          "「${room.roomName}」$dayShortLabel 暂无可用连续时段，可切换日期/阅览室或右上角自选"
        },
      )

      if (!loading && availableSeats.size > 1) {
        MochiButton(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            seatSkipIndex++
          },
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
          TguIcon(name = TguIconNames.REFRESH, contentDescription = null, size = 14.dp)
          Spacer(modifier = Modifier.width(6.dp))
          Text("换个空座", style = MochiTheme.textStyles.labelMedium, softWrap = false)
        }
      }

      // Scrollable Room Selector
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = "阅览室 (${orderedRooms.size})",
          style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        val roomLabels = remember(orderedRooms, favRoomIds) {
          orderedRooms.map { r ->
            if (r.roomId in favRoomIds) "★ ${r.roomName}" else r.roomName
          }.toImmutableList()
        }
        val activeRoomIdx = orderedRooms.indexOfFirst { it.roomId == room.roomId }.coerceAtLeast(0)
        TguMochiFilterTabBar(
          items = roomLabels,
          selectedIndex = activeRoomIdx,
          onSelect = { idx ->
            orderedRooms.getOrNull(idx)?.let { selectedRoomId = it.roomId }
          },
        )
      }

      // Date + Duration Selector Controls
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "日期与时长",
          style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        MochiSegmentedControl(
          items = dayLabels,
          selectedIndex = selectedDayOffset.coerceIn(0, 1),
          onSelect = { offset ->
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectedDayOffset = offset
          },
          modifier = Modifier.fillMaxWidth(),
        )
        MochiSegmentedControl(
          items = QUICK_DURATION_LABELS,
          selectedIndex = durationIndex,
          onSelect = { idx ->
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            targetSlotCount = QUICK_DURATION_OPTIONS[idx].first
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }

      // Confirm CTA
      MochiButton(
        onClick = {
          val s = startSlot?.startTime ?: return@MochiButton
          val e = endSlot?.endTime ?: return@MochiButton
          val seat = recommendedSeat?.seatNum ?: return@MochiButton
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          actions.onSubmitLibraryReservation(room, targetDayIso, s, e, seat) {
            dismissSheet?.invoke() ?: onDismiss()
          }
        },
        enabled = readyToSubmit,
        modifier = Modifier.fillMaxWidth(),
      ) {
        if (expansion.libraryActionBusy) {
          MochiProgressRing(
            progress = null,
            size = 18.dp,
            strokeWidth = 2.dp,
            color = MochiTheme.colorScheme.onPrimary,
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text("正在提交预约…", style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.SemiBold))
        } else {
          TguIcon(name = TguIconNames.SEAT, contentDescription = null, size = 18.dp, tint = MochiTheme.colorScheme.onPrimary)
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = if (recommendedSeat != null && startSlot != null && endSlot != null) {
              "立即预约 ${recommendedSeat.seatNum}号座 (${startSlot.startTime}–${endSlot.endTime})"
            } else {
              "确认预约"
            },
            style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

private fun contiguousBlockOf(
  slots: List<ChaoxingLibraryTimeSlot>,
  index: Int,
): IntRange {
  if (index !in slots.indices || slots[index].isUnavailable) return IntRange.EMPTY
  var left = index
  while (left > 0 && !slots[left - 1].isUnavailable) left--
  var right = index
  while (right < slots.lastIndex && !slots[right + 1].isUnavailable) right++
  return left..right
}

@Composable
internal fun LibraryNativeSeatPickerView(
  room: ChaoxingLibraryRoom,
  initialSeatNum: String,
  expansion: ChaoxingExpansionState,
  bottomContentPadding: Dp,
  actions: TguChaoxingActions,
  onTargetDayIsoChange: (String) -> Unit = {},
  onBack: () -> Unit,
) {
  val view = LocalView.current
  val today = remember { java.time.LocalDate.now() }
  val tomorrow = remember(today) { today.plusDays(1) }

  var selectedDayOffset by rememberSaveable(room.roomId) { mutableStateOf(0) }
  var rangeStartIdx by rememberSaveable(room.roomId, selectedDayOffset) { mutableStateOf(-1) }
  var rangeEndIdx by rememberSaveable(room.roomId, selectedDayOffset) { mutableStateOf(-1) }
  var slotsExpanded by rememberSaveable(room.roomId, selectedDayOffset) { mutableStateOf(false) }
  var onlyAvailable by rememberSaveable(room.roomId) { mutableStateOf(false) }
  var seatQuery by rememberSaveable(room.roomId) { mutableStateOf("") }
  var selectedSeatNum by rememberSaveable(room.roomId) { mutableStateOf(initialSeatNum) }
  var confirmSubmitSeat by remember { mutableStateOf<String?>(null) }

  val targetDate = if (selectedDayOffset == 0) today else tomorrow
  val targetDayIso = targetDate.toString()
  val dayShortLabel = if (selectedDayOffset == 0) "今天" else "明天"
  val dayLabels = remember(today, tomorrow) {
    persistentListOf("今天 ${today.monthValue}/${today.dayOfMonth}", "明天 ${tomorrow.monthValue}/${tomorrow.dayOfMonth}")
  }

  LaunchedEffect(room.roomId, targetDayIso) {
    onTargetDayIsoChange(targetDayIso)
    actions.onLoadLibraryRoomDetail(room.roomId, targetDayIso, room.capacity)
  }

  val isCurrentDetail = expansion.libraryRoomDetail?.let {
    it.roomId == room.roomId && it.dayIso == targetDayIso
  } == true
  val detail = if (isCurrentDetail) expansion.libraryRoomDetail else null
  val detailLoading = expansion.selectedLibraryRoomId == room.roomId && expansion.libraryRoomDetailLoading
  val slots = detail?.slots.orEmpty()

  LaunchedEffect(detail?.roomId, detail?.dayIso, slots.size) {
    if (slots.isEmpty()) {
      rangeStartIdx = -1
      rangeEndIdx = -1
    } else {
      val currentValid = rangeStartIdx in slots.indices &&
        rangeEndIdx in slots.indices &&
        rangeStartIdx <= rangeEndIdx &&
        (rangeStartIdx..rangeEndIdx).all { !slots[it].isUnavailable }
      if (!currentValid) {
        val firstAvail = slots.indexOfFirst { !it.isUnavailable }
        if (firstAvail >= 0) {
          val block = contiguousBlockOf(slots, firstAvail)
          rangeStartIdx = firstAvail
          rangeEndIdx = minOf(block.last, firstAvail + 3)
        } else {
          rangeStartIdx = -1
          rangeEndIdx = -1
        }
      }
    }
  }

  val hasValidRange = rangeStartIdx in slots.indices &&
    rangeEndIdx in slots.indices &&
    rangeStartIdx <= rangeEndIdx &&
    (rangeStartIdx..rangeEndIdx).all { !slots[it].isUnavailable }
  val activeStartSlot = if (hasValidRange) slots[rangeStartIdx] else null
  val activeEndSlot = if (hasValidRange) slots[rangeEndIdx] else null
  val rangeBottleneckFree = if (hasValidRange) {
    (rangeStartIdx..rangeEndIdx).minOf { slots[it].freeSeats }
  } else {
    0
  }

  LaunchedEffect(room.roomId, targetDayIso, activeStartSlot?.startTime, activeEndSlot?.endTime) {
    val s = activeStartSlot?.startTime ?: return@LaunchedEffect
    val e = activeEndSlot?.endTime ?: return@LaunchedEffect
    actions.onRefreshLibraryUsedSeats(room.roomId, targetDayIso, s, e)
  }

  val isRoomFav = expansion.libraryFavorites.any { it.id == "room_${room.roomId}" }
  val favSeatNums = remember(expansion.libraryFavorites, room.roomId) {
    expansion.libraryFavorites
      .filter { it.roomId == room.roomId && it.seatNum.isNotBlank() }
      .map { it.seatNum }
      .toSet()
  }

  val allSeats = remember(detail, activeStartSlot, activeEndSlot, expansion.libraryExtraOccupiedSeats) {
    if (detail != null && activeStartSlot != null && activeEndSlot != null) {
      detail.seatsForRange(
        startMin = activeStartSlot.startMinutes,
        endMin = activeEndSlot.endMinutes,
        extraOccupied = expansion.libraryExtraOccupiedSeats,
      )
    } else {
      emptyList()
    }
  }

  val freeCount = remember(allSeats) { allSeats.count { it.isAvailable } }
  val filteredSeats = remember(allSeats, onlyAvailable, seatQuery) {
    val q = seatQuery.trim()
    allSeats.filter { seat ->
      (!onlyAvailable || seat.isAvailable) &&
        (q.isBlank() || seat.seatNum.contains(q, ignoreCase = true))
    }
  }
  val seatRows = remember(filteredSeats) { filteredSeats.chunked(6) }
  val selectedSeat = remember(allSeats, selectedSeatNum) {
    allSeats.firstOrNull { it.seatNum == selectedSeatNum && it.isAvailable }
  }

  val indexedSlots = remember(slots) { slots.mapIndexed { idx, slot -> idx to slot } }
  val visibleIndexedSlots = remember(indexedSlots, slotsExpanded) {
    if (slotsExpanded) {
      indexedSlots
    } else {
      val upcoming = indexedSlots.filter { !it.second.isPast }
      if (upcoming.isNotEmpty()) upcoming.take(9) else indexedSlots.takeLast(6)
    }
  }
  val hasHiddenSlots = visibleIndexedSlots.size < indexedSlots.size
  val slotRows = remember(visibleIndexedSlots) { visibleIndexedSlots.chunked(3) }
  val showStickyBar = selectedSeat != null && activeStartSlot != null && activeEndSlot != null

  Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = 12.dp,
        bottom = bottomContentPadding + if (showStickyBar) 128.dp else 16.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      flingBehavior = MochiScrollDefaults.flingBehavior(),
    ) {
      // 1. Date & Native 30-Min Time Slot Grid Section
      item(key = "seat_picker_slot_section") {
        TguMochiListSection(
          header = "预约日期与时段",
          footer = detail?.pauseTimeSummary?.takeIf(String::isNotBlank)?.let {
            "暂停时段 $it 已禁用，起止不可跨越灰格。"
          } ?: "点选起止时段，不可跨越灰格。",
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = if (activeStartSlot != null && activeEndSlot != null) {
                  "${activeStartSlot.startTime}–${activeEndSlot.endTime}"
                } else {
                  "22:00 开放次日预约"
                },
                style = MochiTheme.textStyles.subhead.copy(
                  fontWeight = FontWeight.SemiBold,
                  fontFeatureSettings = "tnum",
                ),
                color = MochiTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
              )
              if (activeStartSlot != null && activeEndSlot != null) {
                TguMochiStatusChip(
                  text = "余 $rangeBottleneckFree 座",
                  tone = if (rangeBottleneckFree > 0) TguMochiTone.PRIMARY else TguMochiTone.WARNING,
                )
              }
            }
            if (detailLoading || expansion.librarySeatsLoading) {
              MochiWavyProgressBar(
                progress = null,
                active = true,
                strokeWidth = 2.dp,
                modifier = Modifier.fillMaxWidth(),
              )
            }
            MochiSegmentedControl(
              items = dayLabels,
              selectedIndex = selectedDayOffset.coerceIn(0, 1),
              onSelect = { offset ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectedDayOffset = offset
              },
              modifier = Modifier.fillMaxWidth(),
            )

            if (slots.isNotEmpty()) {
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                slotRows.forEach { rowSlots ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    rowSlots.forEach { (globalIdx, slot) ->
                      val inRange = hasValidRange && globalIdx in rangeStartIdx..rangeEndIdx
                      val isDisabled = slot.isUnavailable
                      val containerColor = when {
                        inRange -> MochiTheme.colorScheme.primary
                        isDisabled -> MochiTheme.colorScheme.surfaceContainerHigh
                        else -> MochiTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                      }
                      val contentColor = when {
                        inRange -> MochiTheme.colorScheme.onPrimary
                        isDisabled -> MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        else -> MochiTheme.colorScheme.onPrimaryContainer
                      }
                      MochiSurface(
                        color = containerColor,
                        contentColor = contentColor,
                        shape = MochiRoundedRectangle(10.dp),
                        onClick = if (!isDisabled) {
                          {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            val tappedBlock = contiguousBlockOf(slots, globalIdx)
                            if (!hasValidRange || rangeStartIdx !in tappedBlock) {
                              rangeStartIdx = globalIdx
                              rangeEndIdx = globalIdx
                            } else if (rangeStartIdx == rangeEndIdx) {
                              rangeStartIdx = minOf(rangeStartIdx, globalIdx)
                              rangeEndIdx = maxOf(rangeStartIdx, globalIdx)
                            } else {
                              rangeStartIdx = globalIdx
                              rangeEndIdx = globalIdx
                            }
                          }
                        } else {
                          null
                        },
                        modifier = Modifier.weight(1f),
                      ) {
                        Column(
                          modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                          horizontalAlignment = Alignment.CenterHorizontally,
                          verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                          Text(
                            text = "${slot.startTime}-${slot.endTime}",
                            style = MochiTheme.textStyles.labelSmall.copy(
                              fontWeight = if (inRange) FontWeight.Bold else FontWeight.Medium,
                              fontFeatureSettings = "tnum",
                            ),
                            color = contentColor,
                            maxLines = 1,
                            softWrap = false,
                          )
                          Text(
                            text = when {
                              slot.isPaused -> "暂停"
                              slot.isPast -> "已过"
                              slot.freeSeats <= 0 -> "已满"
                              else -> "余${slot.freeSeats}"
                            },
                            style = MochiTheme.textStyles.labelSmall,
                            color = contentColor.copy(alpha = if (inRange) 0.9f else 0.75f),
                            maxLines = 1,
                          )
                        }
                      }
                    }
                    repeat(3 - rowSlots.size) {
                      Spacer(modifier = Modifier.weight(1f))
                    }
                  }
                }
              }
              if (hasHiddenSlots || slotsExpanded) {
                MochiButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    slotsExpanded = !slotsExpanded
                  },
                  style = MochiButtonStyle.Text,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  TguIcon(
                    name = if (slotsExpanded) TguIconNames.CHEVRON_UP else TguIconNames.CHEVRON_DOWN,
                    contentDescription = null,
                    size = 16.dp,
                  )
                  Spacer(modifier = Modifier.width(4.dp))
                  Text(
                    text = if (slotsExpanded) "仅看当前及后续时段" else "展开全部 ${slots.size} 个时段",
                    style = MochiTheme.textStyles.labelMedium,
                  )
                }
              }
            }
          }
        }
      }

      // 2. Filter, Search & Legend + Native 6-Column Seat Grid
      if (allSeats.isNotEmpty()) {
        item(key = "seat_picker_filter_bar") {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              MochiSearchBar(
                query = seatQuery,
                onQueryChange = { seatQuery = it },
                placeholder = "搜座位号",
                height = 40.dp,
                modifier = Modifier.weight(1.35f),
              )
              val seatFilterOptions = remember(allSeats.size, freeCount) {
                persistentListOf("全部 (${allSeats.size})", "仅空闲 ($freeCount)")
              }
              TguMochiFilterDropdown(
                options = seatFilterOptions,
                selectedIndex = if (onlyAvailable) 1 else 0,
                onSelect = { idx -> onlyAvailable = (idx == 1) },
                modifier = Modifier.weight(0.85f),
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "空闲 $freeCount / ${allSeats.size} 座 · 点选座位预约",
                style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = MochiTheme.colorScheme.onSurfaceVariant,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SeatLegendDot(color = MochiTheme.colorScheme.primaryContainer, label = "空闲")
                SeatLegendDot(color = MochiTheme.colorScheme.primary, label = "已选")
                SeatLegendDot(color = MochiTheme.colorScheme.surfaceContainerHigh, label = "占用")
              }
            }
          }
        }

        items(seatRows, key = { row -> "srow_${row.first().seatId}" }) { rowSeats ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            rowSeats.forEach { seat ->
              val isSelected = seat.seatNum == selectedSeat?.seatNum
              val isFavSeat = seat.seatNum in favSeatNums
              val containerColor = when {
                isSelected -> MochiTheme.colorScheme.primary
                seat.isAvailable -> MochiTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else -> MochiTheme.colorScheme.surfaceContainerHigh
              }
              val contentColor = when {
                isSelected -> MochiTheme.colorScheme.onPrimary
                seat.isAvailable -> MochiTheme.colorScheme.onPrimaryContainer
                else -> MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
              }
              MochiSurface(
                color = containerColor,
                contentColor = contentColor,
                shape = MochiRoundedRectangle(9.dp),
                onClick = if (seat.isAvailable) {
                  {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    selectedSeatNum = if (isSelected) "" else seat.seatNum
                  }
                } else {
                  null
                },
                modifier = Modifier
                  .weight(1f)
                  .height(38.dp),
              ) {
                Box(
                  modifier = Modifier.fillMaxSize(),
                  contentAlignment = Alignment.Center,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    if (isFavSeat) {
                      TguIcon(
                        name = TguIconNames.BOOKMARK,
                        contentDescription = null,
                        size = 10.dp,
                        tint = contentColor,
                      )
                    }
                    Text(
                      text = seat.seatNum,
                      style = MochiTheme.textStyles.labelSmall.copy(
                        fontWeight = if (isSelected || seat.isAvailable) FontWeight.SemiBold else FontWeight.Normal,
                        fontFeatureSettings = "tnum",
                      ),
                      color = contentColor,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }
            repeat(6 - rowSeats.size) {
              Spacer(modifier = Modifier.weight(1f))
            }
          }
        }
      } else if (!detailLoading) {
        item(key = "seat_picker_empty") {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TguMochiEmptyState(
              title = if (slots.isNotEmpty()) "当日已无可选时段" else "暂未获取到实时座位表",
              message = if (slots.isNotEmpty()) {
                "可能已闭馆或暂未开放次日 22:00 预约。"
              } else {
                "可能当前闭馆或网络波动，可点击右上角刷新或查看官方平面图。"
              },
              iconName = TguIconNames.SEAT,
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            )
            MochiButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onOpenLibraryRoomSeatVerify(
                  room,
                  targetDayIso,
                  "$dayShortLabel ($targetDayIso)",
                )
              },
              style = MochiButtonStyle.Outlined,
              modifier = Modifier.fillMaxWidth(),
            ) {
              TguIcon(name = TguIconNames.MAP, contentDescription = null, size = 16.dp)
              Spacer(modifier = Modifier.width(6.dp))
              Text("打开官方平面图查看", softWrap = false)
            }
          }
        }
      }
    }

    // Sticky Bottom Confirmation Bar
    val motionPolicy = rememberTguMotionPolicy()
    AnimatedVisibility(
      visible = showStickyBar,
      enter = if (motionPolicy.enableTagMotion) {
        slideInVertically(TguMochiMotion.controlOffset, initialOffsetY = { it / 2 }) + fadeIn(TguMochiMotion.fadeIn)
      } else {
        fadeIn(snap())
      },
      exit = if (motionPolicy.enableTagMotion) {
        slideOutVertically(TguMochiMotion.settleOffset, targetOffsetY = { it / 2 }) + fadeOut(TguMochiMotion.fadeOut)
      } else {
        fadeOut(snap())
      },
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .padding(bottom = bottomContentPadding + 8.dp),
    ) {
      if (selectedSeat != null && activeStartSlot != null && activeEndSlot != null) {
        val isSeatFav = selectedSeat.seatNum in favSeatNums
        TguMochiListCard(showDividers = false) {
          Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = "已选 ${selectedSeat.seatNum} 号座",
                  style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.Bold),
                  color = MochiTheme.colorScheme.onSurface,
                )
                Text(
                  text = "$dayShortLabel ($targetDayIso) · ${activeStartSlot.startTime}–${activeEndSlot.endTime}",
                  style = MochiTheme.textStyles.labelSmall,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
                )
              }
              TguMochiStatusChip(text = "可预约", tone = TguMochiTone.SUCCESS)
            }
            MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  confirmSubmitSeat = selectedSeat.seatNum
                },
                enabled = !expansion.libraryActionBusy,
                modifier = Modifier.weight(1.4f),
              ) {
                if (expansion.libraryActionBusy) {
                  MochiProgressRing(
                    progress = null,
                    size = 16.dp,
                    strokeWidth = 2.dp,
                    color = MochiTheme.colorScheme.onPrimary,
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                  text = if (expansion.libraryActionBusy) "正在提交…" else "立即预约",
                  style = MochiTheme.textStyles.labelLarge,
                  softWrap = false,
                )
              }
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onToggleLibraryFavorite(room, selectedSeat.seatNum)
                },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(0.75f),
              ) {
                Text(if (isSeatFav) "已收藏" else "收藏", style = MochiTheme.textStyles.labelLarge, softWrap = false)
              }
            }
          }
        }
      }
    }
  }

  val pendingSeat = confirmSubmitSeat
  TguMochiConfirmDialog(
    visible = pendingSeat != null && activeStartSlot != null && activeEndSlot != null,
    onDismissRequest = { if (!expansion.libraryActionBusy) confirmSubmitSeat = null },
    title = "确认预约座位",
    message = if (pendingSeat != null && activeStartSlot != null && activeEndSlot != null) {
      "${room.roomName} ${pendingSeat}号座\n$dayShortLabel ($targetDayIso)  ${activeStartSlot.startTime}–${activeEndSlot.endTime}\n\n预约成功后请于 20 分钟内到馆签到；如超星触发滑块风控将自动打开官方页面完成验证。"
    } else {
      null
    },
    confirmLabel = "确认预约",
    onConfirm = {
      val s = activeStartSlot?.startTime ?: return@TguMochiConfirmDialog
      val e = activeEndSlot?.endTime ?: return@TguMochiConfirmDialog
      val seat = pendingSeat ?: return@TguMochiConfirmDialog
      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
      confirmSubmitSeat = null
      actions.onSubmitLibraryReservation(room, targetDayIso, s, e, seat) {
        onBack()
      }
    },
  )
}

@Composable
private fun SeatLegendDot(
  color: Color,
  label: String,
) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Box(
      modifier = Modifier
        .size(8.dp)
        .clip(CircleShape)
        .background(color),
    )
    Text(
      text = label,
      style = MochiTheme.textStyles.labelSmall,
      color = MochiTheme.colorScheme.onSurfaceVariant,
    )
  }
}
