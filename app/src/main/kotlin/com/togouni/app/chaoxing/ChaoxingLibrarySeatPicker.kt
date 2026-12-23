package com.togouni.app.chaoxing

import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.connector.chaoxing.ChaoxingLibraryTimeSlot
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingLibraryRoom


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryQuickReserveDialog(
  expansion: ChaoxingExpansionState,
  actions: TguChaoxingActions,
  onDismiss: () -> Unit,
  onOpenManualPicker: (ChaoxingLibraryRoom, String) -> Unit,
) {
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
    orderedRooms.firstOrNull { it.roomId == selectedRoomId } ?: orderedRooms.first()
  }

  var selectedDayOffset by rememberSaveable(activeRoom.roomId) { mutableStateOf(0) }
  var autoSwitchedTomorrow by rememberSaveable(activeRoom.roomId) { mutableStateOf(false) }
  var targetSlotCount by rememberSaveable(activeRoom.roomId) { mutableStateOf(4) }
  var seatSkipIndex by remember(activeRoom.roomId, selectedDayOffset, targetSlotCount) { mutableStateOf(0) }

  val targetDate = if (selectedDayOffset == 0) today else tomorrow
  val targetDayIso = targetDate.toString()
  val dayShortLabel = if (selectedDayOffset == 0) "今天" else "明天"

  LaunchedEffect(activeRoom.roomId, targetDayIso) {
    actions.onLoadLibraryRoomDetail(activeRoom.roomId, targetDayIso, activeRoom.capacity)
  }

  val detail = expansion.libraryRoomDetail?.takeIf {
    it.roomId == activeRoom.roomId && it.dayIso == targetDayIso
  }
  val loading = expansion.selectedLibraryRoomId == activeRoom.roomId && expansion.libraryRoomDetailLoading
  val slots = detail?.slots.orEmpty()

  LaunchedEffect(detail?.roomId, detail?.dayIso, slots.size) {
    if (detail != null && selectedDayOffset == 0 && !autoSwitchedTomorrow && slots.none { !it.isUnavailable }) {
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

  LaunchedEffect(activeRoom.roomId, targetDayIso, startSlot?.startTime, endSlot?.endTime) {
    val s = startSlot?.startTime ?: return@LaunchedEffect
    val e = endSlot?.endTime ?: return@LaunchedEffect
    actions.onRefreshLibraryUsedSeats(activeRoom.roomId, targetDayIso, s, e)
  }

  val favSeatNums = remember(expansion.libraryFavorites, activeRoom.roomId) {
    expansion.libraryFavorites
      .filter { it.roomId == activeRoom.roomId && it.seatNum.isNotBlank() }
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
  val readyToSubmit = !loading && !expansion.libraryActionBusy && startSlot != null && endSlot != null && recommendedSeat != null

  ModalBottomSheet(
    onDismissRequest = { if (!expansion.libraryActionBusy) onDismiss() },
    sheetState = sheetState,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 18.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      // 1. Expressive Header + Manual Seat Picker Shortcut
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "一键智能选座",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "优先匹配常用座 · 自动避开暂停时段",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        FilledTonalButton(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onOpenManualPicker(activeRoom, recommendedSeat?.seatNum.orEmpty())
          },
          enabled = !expansion.libraryActionBusy,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
          Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(modifier = Modifier.width(5.dp))
          Text("自选座位", style = MaterialTheme.typography.labelMedium, softWrap = false)
        }
      }

      // 2. Live Recommended Seat Preview Ticket Card
      TguBentoCard(
        containerColor = if (recommendedSeat != null) {
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
          MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentPadding = 16.dp,
        modifier = Modifier
          .fillMaxWidth()
          .animateContentSize(tween(200, easing = FastOutSlowInEasing)),
      ) {
        if (loading) {
          LinearProgressIndicator(
            modifier = Modifier
              .fillMaxWidth()
              .height(2.dp)
              .clip(RoundedCornerShape(1.dp)),
          )
          Spacer(modifier = Modifier.height(10.dp))
        }
        if (loading) {
          Text(
            text = "正在匹配「${activeRoom.roomName}」实时空座…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else if (startSlot != null && endSlot != null && recommendedSeat != null) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              AnimatedContent(
                targetState = recommendedSeat.seatNum,
                transitionSpec = {
                  fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                },
                label = "quick_seat_num",
              ) { seatNum ->
                Text(
                  text = "${seatNum}号座",
                  style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }
              if (isRecommendedFav) {
                TguStatusPill(
                  label = "★ 常用座",
                  dotColor = semantic.success,
                  containerColor = semantic.successContainer,
                  contentColor = semantic.onSuccessContainer,
                )
              }
            }
            if (availableSeats.size > 1) {
              FilledTonalButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  seatSkipIndex++
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
              ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("换个空座", style = MaterialTheme.typography.labelMedium, softWrap = false)
              }
            }
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "${activeRoom.roomName} · $dayShortLabel ${startSlot.startTime}–${endSlot.endTime}",
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Spacer(modifier = Modifier.height(2.dp))
          Text(
            text = "该时段余 ${availableSeats.size} 座" +
              (detail?.pauseTimeSummary?.takeIf(String::isNotBlank)?.let { " · 已避开暂停 $it" }.orEmpty()),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
          )
        } else {
          Text(
            text = "「${activeRoom.roomName}」$dayShortLabel 暂无可用连续时段或空座，可切换日期/阅览室或点右上角自选座位。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // 3. Scrollable Room Selector (all rooms accessible, favorites pinned first)
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "阅览室 (${orderedRooms.size})",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(orderedRooms, key = { "qr_room_${it.roomId}" }) { r ->
            val selected = r.roomId == activeRoom.roomId
            val isFav = r.roomId in favRoomIds
            Surface(
              color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .clickable {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  selectedRoomId = r.roomId
                },
            ) {
              Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
              ) {
                Text(
                  text = if (isFav) "★ ${r.roomName}" else r.roomName,
                  style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  maxLines = 1,
                  softWrap = false,
                )
                val sub = listOfNotNull(
                  r.campusName.takeIf(String::isNotBlank),
                  r.capacity.takeIf { it > 0 }?.let { "${it}座" },
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                  Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                      MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false,
                  )
                }
              }
            }
          }
        }
      }

      // 4. Date + Duration Segmented Pill Rows
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "日期与时长",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf(
            0 to "今天 ${today.monthValue}/${today.dayOfMonth}",
            1 to "明天 ${tomorrow.monthValue}/${tomorrow.dayOfMonth}",
          ).forEach { (offset, label) ->
            val selected = selectedDayOffset == offset
            Surface(
              color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  selectedDayOffset = offset
                },
            ) {
              Box(
                modifier = Modifier.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  softWrap = false,
                )
              }
            }
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf(2 to "1小时", 4 to "2小时", 8 to "4小时", 99 to "至暂停/闭馆").forEach { (count, label) ->
            val selected = targetSlotCount == count
            Surface(
              color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  targetSlotCount = count
                },
            ) {
              Box(
                modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  softWrap = false,
                )
              }
            }
          }
        }
      }

      // 5. Full-Width Expressive Confirm CTA
      Button(
        onClick = {
          val s = startSlot?.startTime ?: return@Button
          val e = endSlot?.endTime ?: return@Button
          val seat = recommendedSeat?.seatNum ?: return@Button
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          actions.onSubmitLibraryReservation(activeRoom, targetDayIso, s, e, seat) {
            onDismiss()
          }
        },
        enabled = readyToSubmit,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(52.dp),
      ) {
        if (expansion.libraryActionBusy) {
          CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary,
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text("正在提交预约…", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
        } else {
          Icon(Icons.Rounded.EventSeat, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = if (recommendedSeat != null && startSlot != null && endSlot != null) {
              "立即预约 ${recommendedSeat.seatNum}号座 (${startSlot.startTime}–${endSlot.endTime})"
            } else {
              "确认预约"
            },
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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
  onSubPageHeaderChange: (ChaoxingSubPageHeader?) -> Unit,
  onBack: () -> Unit,
) {
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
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

  LaunchedEffect(room.roomId, targetDayIso) {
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

  val headerSubtitle = remember(room, detail) {
    val openRange = detail?.let {
      if (it.openStartTime.isNotBlank() && it.openEndTime.isNotBlank()) "${it.openStartTime}-${it.openEndTime}" else null
    } ?: room.openTimeText.takeIf(String::isNotBlank)
    val cap = detail?.capacity?.takeIf { it > 0 } ?: room.capacity
    listOfNotNull(
      room.campusName.takeIf(String::isNotBlank),
      cap.takeIf { it > 0 }?.let { "总座 $it" },
      openRange,
    ).joinToString(" · ")
  }
  LaunchedEffect(room.roomId, headerSubtitle, isRoomFav, detailLoading, targetDayIso) {
    onSubPageHeaderChange(
      ChaoxingSubPageHeader(
        title = room.roomName,
        subtitle = headerSubtitle,
        onBack = onBack,
        isFavorite = isRoomFav,
        onToggleFavorite = {
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          actions.onToggleLibraryFavorite(room, "")
        },
        onRefresh = {
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          actions.onLoadLibraryRoomDetail(room.roomId, targetDayIso, room.capacity)
        },
        refreshBusy = detailLoading,
      ),
    )
  }
  DisposableEffect(Unit) {
    onDispose { onSubPageHeaderChange(null) }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
        top = 2.dp,
        bottom = bottomContentPadding + if (showStickyBar) 120.dp else 16.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      // 1. Date & Native 30-Min Time Slot Grid Bento Card (unified top bar handles title/back/fav/refresh)
      item(key = "seat_picker_slot_card") {
        TguBentoCard(
          contentPadding = 14.dp,
          modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(tween(200, easing = FastOutSlowInEasing)),
        ) {
          if (detailLoading || expansion.librarySeatsLoading) {
            LinearProgressIndicator(
              modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp)),
            )
            Spacer(modifier = Modifier.height(8.dp))
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "预约日期与时段",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
              text = if (activeStartSlot != null && activeEndSlot != null) {
                "${activeStartSlot.startTime}–${activeEndSlot.endTime} · 瓶颈余 $rangeBottleneckFree"
              } else {
                "22:00 开放次日预约"
              },
              style = MaterialTheme.typography.labelSmall,
              color = if (activeStartSlot != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.height(8.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = selectedDayOffset == 0,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectedDayOffset = 0
              },
              label = { Text("今天 ${today.monthValue}/${today.dayOfMonth}", softWrap = false) },
            )
            FilterChip(
              selected = selectedDayOffset == 1,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectedDayOffset = 1
              },
              label = { Text("明天 ${tomorrow.monthValue}/${tomorrow.dayOfMonth}", softWrap = false) },
            )
          }

          if (slots.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            val pauseHint = detail?.pauseTimeSummary.orEmpty()
            Text(
              text = if (pauseHint.isNotBlank()) {
                "当前及可用时段（暂停 $pauseHint 已禁用，不可跨灰格）"
              } else {
                "当前及可用时段（点选起止，不可跨越灰格）"
              },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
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
                      inRange -> MaterialTheme.colorScheme.primary
                      isDisabled -> MaterialTheme.colorScheme.surfaceContainerHigh
                      else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    }
                    val contentColor = when {
                      inRange -> MaterialTheme.colorScheme.onPrimary
                      isDisabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                      else -> MaterialTheme.colorScheme.onPrimaryContainer
                    }
                    Surface(
                      color = containerColor,
                      contentColor = contentColor,
                      shape = RoundedCornerShape(10.dp),
                      modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !isDisabled) {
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
                        },
                    ) {
                      Column(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                      ) {
                        Text(
                          text = "${slot.startTime}-${slot.endTime}",
                          style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (inRange) FontWeight.Bold else FontWeight.Medium,
                          ),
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
                          style = MaterialTheme.typography.labelSmall,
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
              Spacer(modifier = Modifier.height(4.dp))
              TextButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  slotsExpanded = !slotsExpanded
                },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 2.dp),
              ) {
                Icon(
                  imageVector = if (slotsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = if (slotsExpanded) "仅看当前及后续时段" else "展开全部 ${slots.size} 个时段",
                  style = MaterialTheme.typography.labelMedium,
                )
              }
            }
          }
        }
      }

      // 3. Filter, Search & Legend + Native 6-Column Seat Grid
      if (allSeats.isNotEmpty()) {
        item(key = "seat_picker_filter_bar") {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = seatQuery,
                onValueChange = { seatQuery = it },
                singleLine = true,
                placeholder = { Text("搜座位号，如 021", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
              )
              FilterChip(
                selected = onlyAvailable,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onlyAvailable = !onlyAvailable
                },
                label = { Text("仅空闲 ($freeCount)", style = MaterialTheme.typography.labelSmall, softWrap = false) },
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "空闲 $freeCount / ${allSeats.size} 座 · 点选座位即刻预约",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SeatLegendDot(color = MaterialTheme.colorScheme.primaryContainer, label = "空闲")
                SeatLegendDot(color = MaterialTheme.colorScheme.primary, label = "已选")
                SeatLegendDot(color = MaterialTheme.colorScheme.surfaceContainerHigh, label = "占用")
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
                isSelected -> MaterialTheme.colorScheme.primary
                seat.isAvailable -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
              }
              val contentColor = when {
                isSelected -> MaterialTheme.colorScheme.onPrimary
                seat.isAvailable -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
              }
              Surface(
                color = containerColor,
                contentColor = contentColor,
                shape = RoundedCornerShape(9.dp),
                modifier = Modifier
                  .weight(1f)
                  .height(38.dp)
                  .clip(RoundedCornerShape(9.dp))
                  .clickable(enabled = seat.isAvailable) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    selectedSeatNum = if (isSelected) "" else seat.seatNum
                  },
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(
                    text = if (isFavSeat) "★${seat.seatNum}" else seat.seatNum,
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontWeight = if (isSelected || seat.isAvailable) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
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
          TguBentoCard(contentPadding = 16.dp, modifier = Modifier.fillMaxWidth()) {
            Text(
              text = if (slots.isNotEmpty()) {
                "当日已无可选时段（可能已闭馆或暂未开放次日 22:00 预约）。"
              } else {
                "暂未获取到该阅览室的实时座位表（可能当前闭馆或网络波动，可点击右上角刷新）。"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onOpenLibraryRoomSeatVerify(
                  room,
                  targetDayIso,
                  "$dayShortLabel ($targetDayIso)",
                )
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("打开官方平面图查看", softWrap = false)
            }
          }
        }
      }
    }

    // Sticky Bottom Confirmation Bar (zero scroll-back needed when picking high-numbered seats)
    AnimatedVisibility(
      visible = showStickyBar,
      enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
      exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .padding(bottom = bottomContentPadding + 8.dp),
    ) {
      if (selectedSeat != null && activeStartSlot != null && activeEndSlot != null) {
        val isSeatFav = selectedSeat.seatNum in favSeatNums
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          tonalElevation = 6.dp,
          shadowElevation = 6.dp,
          shape = RoundedCornerShape(20.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = "已选 ${selectedSeat.seatNum} 号座",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "$dayShortLabel ($targetDayIso) · ${activeStartSlot.startTime}–${activeEndSlot.endTime}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              TguStatusPill(
                label = "可预约",
                dotColor = semantic.success,
                containerColor = semantic.successContainer,
                contentColor = semantic.onSuccessContainer,
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  confirmSubmitSeat = selectedSeat.seatNum
                },
                enabled = !expansion.libraryActionBusy,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              ) {
                if (expansion.libraryActionBusy) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                  )
                } else {
                  Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = if (expansion.libraryActionBusy) "正在提交..." else "立即预约",
                  style = MaterialTheme.typography.labelLarge,
                  softWrap = false,
                )
              }
              FilledTonalButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onToggleLibraryFavorite(room, selectedSeat.seatNum)
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              ) {
                Text(if (isSeatFav) "已收藏" else "收藏", style = MaterialTheme.typography.labelLarge, softWrap = false)
              }
            }
          }
        }
      }
    }
  }

  val pendingSeat = confirmSubmitSeat
  if (pendingSeat != null && activeStartSlot != null && activeEndSlot != null) {
    AlertDialog(
      onDismissRequest = { if (!expansion.libraryActionBusy) confirmSubmitSeat = null },
      title = { Text("确认预约座位") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = "${room.roomName} · ${pendingSeat}号座",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
          )
          Text(
            text = "$dayShortLabel ($targetDayIso)  ${activeStartSlot.startTime}–${activeEndSlot.endTime}",
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            text = "预约成功后请于 20 分钟内到馆签到；如超星触发滑块风控将自动打开官方页面完成验证。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val s = activeStartSlot.startTime
            val e = activeEndSlot.endTime
            confirmSubmitSeat = null
            actions.onSubmitLibraryReservation(room, targetDayIso, s, e, pendingSeat) {
              onBack()
            }
          },
          enabled = !expansion.libraryActionBusy,
        ) {
          Text("确认预约")
        }
      },
      dismissButton = {
        TextButton(
          onClick = { confirmSubmitSeat = null },
          enabled = !expansion.libraryActionBusy,
        ) {
          Text("取消")
        }
      },
    )
  }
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
        .clip(RoundedCornerShape(4.dp))
        .background(color),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

