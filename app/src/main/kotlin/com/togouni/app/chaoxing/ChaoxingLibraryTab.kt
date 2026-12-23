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

// ============================================================================
// Tab 1: 天工大图书馆选座 (Seat Pass Hero + Sticky Bottom Picker Bar)
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChaoxingLibrarySeatTab(
  expansion: ChaoxingExpansionState,
  bottomContentPadding: Dp,
  actions: TguChaoxingActions,
  onSubPageHeaderChange: (ChaoxingSubPageHeader?) -> Unit = {},
) {
  val context = LocalContext.current
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
  val historyPrefs = remember(context) { context.getSharedPreferences("tgu_chaoxing_ui_prefs", Context.MODE_PRIVATE) }
  var hiddenHistoryIds by remember(historyPrefs) {
    mutableStateOf(historyPrefs.getStringSet("hidden_library_history_ids", emptySet())?.toSet().orEmpty())
  }
  fun updateHiddenHistoryIds(next: Set<String>) {
    hiddenHistoryIds = next
    historyPrefs.edit().putStringSet("hidden_library_history_ids", next).apply()
  }
  var pendingCancelReserve by remember { mutableStateOf<ChaoxingLibraryReservation?>(null) }
  var pendingSignOutReserve by remember { mutableStateOf<ChaoxingLibraryReservation?>(null) }
  var showClearHistoryConfirm by remember { mutableStateOf(false) }
  var showQuickReserve by remember { mutableStateOf(false) }
  var historyExpanded by rememberSaveable { mutableStateOf(false) }
  var activePickerRoom by remember { mutableStateOf<ChaoxingLibraryRoom?>(null) }
  var initialSeatNum by remember { mutableStateOf("") }
  var collapsedFloors by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }

  LaunchedEffect(Unit) {
    if (expansion.libraryRooms.isEmpty() && !expansion.libraryRoomsLoading) {
      actions.onRefreshLibrary()
    }
  }

  val totalSeats = remember(expansion.libraryRooms) {
    expansion.libraryRooms.sumOf { it.capacity.coerceAtLeast(0) }
  }
  val animatedRooms by animateIntAsState(
    targetValue = expansion.libraryRooms.size,
    animationSpec = tween(360),
    label = "lib_rooms_kpi",
  )
  val animatedTotalSeats by animateIntAsState(
    targetValue = totalSeats,
    animationSpec = tween(360),
    label = "lib_seats_kpi",
  )
  val activeReserves = remember(expansion.libraryReservations) {
    expansion.libraryReservations.filter { it.isActive }
  }
  val allHistoryReserves = remember(expansion.libraryReservations) {
    expansion.libraryReservations.filterNot { it.isActive }
  }
  val visibleHistoryReserves = remember(allHistoryReserves, hiddenHistoryIds) {
    allHistoryReserves.filterNot { it.reservationId in hiddenHistoryIds }
  }
  val hiddenHistoryCount = (allHistoryReserves.size - visibleHistoryReserves.size).coerceAtLeast(0)
  val roomsByFloor = remember(expansion.libraryRooms) {
    expansion.libraryRooms.groupBy { it.campusName.ifBlank { "阅览区" } }.toList()
  }

  AnimatedContent(
    targetState = activePickerRoom,
    transitionSpec = {
      val enteringPicker = targetState != null
      val dir = if (enteringPicker) 1 else -1
      (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { dir * it / 5 } +
        fadeIn(tween(200, easing = FastOutSlowInEasing)))
        .togetherWith(
          slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -dir * it / 6 } +
            fadeOut(tween(150, easing = FastOutSlowInEasing)),
        )
    },
    label = "library_level_transition",
    modifier = Modifier.fillMaxSize(),
  ) { pickerRoom ->
    if (pickerRoom != null) {
      LibraryNativeSeatPickerView(
        room = pickerRoom,
        initialSeatNum = initialSeatNum,
        expansion = expansion,
        bottomContentPadding = bottomContentPadding,
        actions = actions,
        onSubPageHeaderChange = onSubPageHeaderChange,
        onBack = {
          activePickerRoom = null
          initialSeatNum = ""
        },
      )
    } else {
      LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(top = 2.dp, bottom = bottomContentPadding + 16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // 1. Electronic Seat Pass Hero Card(s)
    if (activeReserves.isNotEmpty()) {
      items(activeReserves, key = { "active_res_${it.reservationId}" }) { res ->
        val isUsing = res.statusText.contains("使用中")
        val isLeaving = res.statusText.contains("暂离")
        val isPendingCheckIn = !isUsing && !isLeaving
        val matchedRoom = remember(expansion.libraryRooms, res.roomId, res.roomName) {
          expansion.libraryRooms.firstOrNull { it.roomId == res.roomId }
            ?: expansion.libraryRooms.firstOrNull { res.roomName.contains(it.roomName) }
        }
        TguBentoCard(
          containerColor = MaterialTheme.colorScheme.secondaryContainer,
          contentPadding = 16.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          if (expansion.libraryActionBusy) {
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Icon(
                imageVector = Icons.Rounded.EventSeat,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text = "电子座位凭证",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
              )
            }
            TguStatusPill(
              label = res.statusText,
              dotColor = semantic.success,
              containerColor = semantic.successContainer,
              contentColor = semantic.onSuccessContainer,
            )
          }
          Spacer(modifier = Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = res.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" } ?: "已预约",
              style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
              text = res.roomName,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier
                .weight(1f)
                .padding(bottom = 3.dp),
            )
          }
          val timeLine = listOf(res.dayText, res.timeSlotText).filter { it.isNotBlank() }.joinToString("  ")
          if (timeLine.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = timeLine,
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
            )
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = when {
              isPendingCheckIn -> "请于预约开始前后 20 分钟内到馆扫码签到，超时将记违约。"
              isUsing -> "座位使用中，临时离开请先登记暂离，离开请及时退座。"
              else -> "当前处于暂离状态，请按时回座签到或提前退座。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f),
          )
          Spacer(modifier = Modifier.height(12.dp))
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (isPendingCheckIn) {
              Button(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onScanLibrarySeatCheckIn(res)
                },
                enabled = !expansion.libraryActionBusy,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("扫码签到", style = MaterialTheme.typography.labelMedium, softWrap = false)
              }
              if (matchedRoom != null) {
                FilledTonalButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    initialSeatNum = ""
                    activePickerRoom = matchedRoom
                  },
                  enabled = !expansion.libraryActionBusy,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                  Text("查看阅览室", style = MaterialTheme.typography.labelMedium, softWrap = false)
                }
              }
              OutlinedButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  pendingCancelReserve = res
                },
                enabled = !expansion.libraryActionBusy,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Text("取消预约", style = MaterialTheme.typography.labelMedium, softWrap = false)
              }
            }
            if (isUsing) {
              Button(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onPerformLibraryReservationAction(res.reservationId, "leave")
                },
                enabled = !expansion.libraryActionBusy,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Text("登记暂离", style = MaterialTheme.typography.labelMedium, softWrap = false)
              }
            }
            if (isLeaving) {
              Button(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onScanLibrarySeatCheckIn(res)
                },
                enabled = !expansion.libraryActionBusy,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("扫码回座", style = MaterialTheme.typography.labelMedium, softWrap = false)
              }
            }
            if (isUsing || isLeaving) {
              OutlinedButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  pendingSignOutReserve = res
                },
                enabled = !expansion.libraryActionBusy,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Text("提前退座", style = MaterialTheme.typography.labelMedium, softWrap = false)
              }
            }
          }
        }
      }
    }

    // 2. Hero KPI Bento Card (One-Tap Quick Reserve + Refresh)
    item(key = "lib_hero_kpi") {
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
        contentPadding = 16.dp,
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 112.dp),
      ) {
        if (expansion.libraryRoomsLoading) {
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
            text = "天津工业大学图书馆",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
          TguStatusPill(
            label = if (activeReserves.isNotEmpty()) "预约中 ${activeReserves.size}" else "原生选座",
            dotColor = if (activeReserves.isNotEmpty()) semantic.success else MaterialTheme.colorScheme.primary,
            containerColor = if (activeReserves.isNotEmpty()) semantic.successContainer else MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
            contentColor = if (activeReserves.isNotEmpty()) semantic.onSuccessContainer else MaterialTheme.colorScheme.onSurface,
          )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          verticalAlignment = Alignment.Bottom,
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "$animatedRooms",
              style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
              text = "个阅览区",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
              modifier = Modifier.padding(bottom = 4.dp),
            )
          }
          if (totalSeats > 0) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text = "$animatedTotalSeats",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
              Text(
                text = "总座位",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                modifier = Modifier.padding(bottom = 4.dp),
              )
            }
          }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              showQuickReserve = true
            },
            enabled = expansion.libraryRooms.isNotEmpty() && !expansion.libraryActionBusy,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          ) {
            Icon(Icons.Rounded.EventSeat, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("一键预约", style = MaterialTheme.typography.labelLarge, softWrap = false)
          }
          FilledTonalButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              actions.onRefreshLibrary()
            },
            enabled = !expansion.libraryRoomsLoading,
            modifier = Modifier.widthIn(min = 88.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("刷新", style = MaterialTheme.typography.labelLarge, softWrap = false)
          }
        }
      }
    }

    // 3. Pinned Favorites
    if (expansion.libraryFavorites.isNotEmpty()) {
      item(key = "lib_favs_header") {
        ChaoxingSectionLabel(title = "常用收藏", count = expansion.libraryFavorites.size)
      }
      items(expansion.libraryFavorites, key = { "fav_${it.id}" }) { fav ->
        val matchedRoom = remember(expansion.libraryRooms, fav.roomId) {
          expansion.libraryRooms.firstOrNull { it.roomId == fav.roomId }
        }
        TguBentoCard(
          contentPadding = 12.dp,
          onClick = {
            if (matchedRoom != null) {
              initialSeatNum = fav.seatNum
              activePickerRoom = matchedRoom
            } else {
              actions.onOpenLibraryPortal()
            }
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.EventSeat,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = listOfNotNull(
                  fav.roomName,
                  fav.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (fav.campusName.isNotBlank()) {
                Text(
                  text = "${fav.campusName} · 点击直达选座",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            IconButton(onClick = { actions.onDeleteLibraryFavorite(fav.id) }) {
              Icon(Icons.Rounded.DeleteOutline, contentDescription = "移除收藏", modifier = Modifier.size(18.dp))
            }
          }
        }
      }
    }

    // 4. Floor-Grouped Accordion Rooms List
    if (expansion.libraryRooms.isEmpty() && !expansion.libraryRoomsLoading) {
      item(key = "lib_rooms_empty") {
        TguBentoCard(contentPadding = 16.dp, modifier = Modifier.fillMaxWidth()) {
          Text(
            text = "暂未获取到开放阅览室，请点击上方「刷新」重试。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      roomsByFloor.forEach { (floorName, floorRooms) ->
        val isCollapsed = floorName in collapsedFloors
        val floorSeats = floorRooms.sumOf { it.capacity.coerceAtLeast(0) }
        item(key = "floor_hdr_$floorName") {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                collapsedFloors = if (isCollapsed) collapsedFloors - floorName else collapsedFloors + floorName
              }
              .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = floorName,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground,
              )
              Text(
                text = "${floorRooms.size} 区 · $floorSeats 座",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Icon(
              imageVector = if (isCollapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
              contentDescription = if (isCollapsed) "展开楼层" else "收起楼层",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp),
            )
          }
        }
        if (!isCollapsed) {
          items(floorRooms, key = { "room_${it.roomId}" }) { room ->
            val isFav = expansion.libraryFavorites.any { it.id == "room_${room.roomId}" }
            LibraryRoomBentoRow(
              room = room,
              isFavorite = isFav,
              onInspect = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                initialSeatNum = ""
                activePickerRoom = room
              },
              onOpenSeatPicker = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                initialSeatNum = ""
                activePickerRoom = room
              },
              onToggleFavorite = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onToggleLibraryFavorite(room, "")
              },
            )
          }
        }
      }
    }

    // 5. Collapsible Historical Reservations with Local Delete / Clear / Restore Management
    if (allHistoryReserves.isNotEmpty()) {
      item(key = "lib_history_header") {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              historyExpanded = !historyExpanded
            }
            .padding(horizontal = 4.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "历史预约记录 (${visibleHistoryReserves.size})",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (historyExpanded && visibleHistoryReserves.isNotEmpty()) {
              TextButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  showClearHistoryConfirm = true
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
              ) {
                Text("清空", style = MaterialTheme.typography.labelMedium)
              }
            }
            Icon(
              imageVector = if (historyExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = if (historyExpanded) "收起历史预约" else "展开历史预约",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
      if (historyExpanded) {
        items(visibleHistoryReserves, key = { "hist_res_${it.reservationId}" }) { res ->
          val isViolation = res.statusText.contains("违约")
          val matchedRoom = remember(expansion.libraryRooms, res.roomId, res.roomName) {
            expansion.libraryRooms.firstOrNull { it.roomId == res.roomId }
              ?: expansion.libraryRooms.firstOrNull { res.roomName.contains(it.roomName) }
          }
          TguBentoCard(
            contentPadding = 12.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text(
                    text = listOfNotNull(
                      res.roomName,
                      res.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                  )
                  TguStatusPill(
                    label = res.statusText,
                    dotColor = if (isViolation) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                    containerColor = if (isViolation) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (isViolation) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                val timeLine = listOf(res.dayText, res.timeSlotText).filter { it.isNotBlank() }.joinToString(" ")
                if (timeLine.isNotBlank()) {
                  Text(
                    text = timeLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              if (matchedRoom != null) {
                TextButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    initialSeatNum = res.seatNum
                    activePickerRoom = matchedRoom
                  },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                  Text("再约", style = MaterialTheme.typography.labelMedium, softWrap = false)
                }
              }
              IconButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  updateHiddenHistoryIds(hiddenHistoryIds + res.reservationId)
                },
                modifier = Modifier.size(34.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.DeleteOutline,
                  contentDescription = "删除此条历史记录",
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
        if (hiddenHistoryCount > 0) {
          item(key = "lib_history_restore") {
            TextButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                updateHiddenHistoryIds(emptySet())
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "已清理 $hiddenHistoryCount 条历史记录 · 点击恢复",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
      }
    }
  }

  if (showQuickReserve && expansion.libraryRooms.isNotEmpty()) {
    LibraryQuickReserveDialog(
      expansion = expansion,
      actions = actions,
      onDismiss = { showQuickReserve = false },
      onOpenManualPicker = { room, seat ->
        showQuickReserve = false
        initialSeatNum = seat
        activePickerRoom = room
      },
    )
  }

  pendingCancelReserve?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingCancelReserve = null },
      title = { Text("确认取消座位预约") },
      text = { Text("确定要取消「${target.roomName} ${target.seatNum}号座」的当前预约吗？") },
      confirmButton = {
        Button(
          onClick = {
            pendingCancelReserve = null
            actions.onCancelLibraryReservation(target.reservationId)
          },
        ) {
          Text("确认取消")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingCancelReserve = null }) { Text("保留") }
      },
    )
  }

  pendingSignOutReserve?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingSignOutReserve = null },
      title = { Text("确认提前退座") },
      text = { Text("退座后「${target.roomName} ${target.seatNum}号座」将立即释放给其他同学，确认退座吗？") },
      confirmButton = {
        Button(
          onClick = {
            pendingSignOutReserve = null
            actions.onPerformLibraryReservationAction(target.reservationId, "signlongout")
          },
        ) {
          Text("确认退座")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingSignOutReserve = null }) { Text("取消") }
      },
    )
  }

  if (showClearHistoryConfirm) {
    AlertDialog(
      onDismissRequest = { showClearHistoryConfirm = false },
      title = { Text("清空历史预约记录") },
      text = { Text("将清空本机显示的全部 ${visibleHistoryReserves.size} 条历史预约（不影响超星服务器端记录，后续可随时恢复）。") },
      confirmButton = {
        Button(
          onClick = {
            showClearHistoryConfirm = false
            updateHiddenHistoryIds(hiddenHistoryIds + visibleHistoryReserves.map { it.reservationId })
          },
        ) {
          Text("确认清空")
        }
      },
      dismissButton = {
        TextButton(onClick = { showClearHistoryConfirm = false }) { Text("取消") }
      },
    )
  }
}

@Composable
private fun LibraryRoomBentoRow(
  room: ChaoxingLibraryRoom,
  isFavorite: Boolean,
  onInspect: () -> Unit,
  onOpenSeatPicker: () -> Unit,
  onToggleFavorite: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  TguBentoCard(
    contentPadding = 14.dp,
    onClick = onInspect,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = room.roomName,
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val sub = listOfNotNull(
          room.capacity.takeIf { it > 0 }?.let { "总座 $it" },
          room.openTimeText.takeIf(String::isNotBlank),
        ).joinToString(" · ")
        if (sub.isNotBlank()) {
          Text(
            text = sub,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      room.availableCount?.let { free ->
        TguStatusPill(
          label = "余 $free",
          dotColor = if (free > 0) semantic.success else MaterialTheme.colorScheme.error,
          containerColor = if (free > 0) semantic.successContainer else MaterialTheme.colorScheme.errorContainer,
          contentColor = if (free > 0) semantic.onSuccessContainer else MaterialTheme.colorScheme.onErrorContainer,
        )
      }
      FilledTonalButton(
        onClick = onOpenSeatPicker,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
      ) {
        Text("去选座", style = MaterialTheme.typography.labelMedium, softWrap = false)
      }
      IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
        Icon(
          imageVector = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
          contentDescription = "收藏阅览室",
          tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}
