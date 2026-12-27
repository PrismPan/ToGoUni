package com.togouni.app.chaoxing

import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiSubPageTransition
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingLibraryRoom
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.MochiTheme

// ============================================================================
// Tab 1: 天工大图书馆选座 (Unboxed Hero Stage + Floor Accordion + Seat Picker)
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
  var pickerTargetDayIso by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
  var collapsedFloors by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }

  val closeSeatPicker: () -> Unit = {
    activePickerRoom = null
    initialSeatNum = ""
    onSubPageHeaderChange(null)
  }

  BackHandler(enabled = activePickerRoom != null) {
    closeSeatPicker()
  }

  val pickerDetail = activePickerRoom?.let { room ->
    expansion.libraryRoomDetail?.takeIf { it.roomId == room.roomId && it.dayIso == pickerTargetDayIso }
  }
  val isPickerRoomFav = activePickerRoom?.let { room ->
    expansion.libraryFavorites.any { it.id == "room_${room.roomId}" }
  } == true
  val pickerDetailLoading = activePickerRoom != null &&
    expansion.selectedLibraryRoomId == activePickerRoom?.roomId &&
    expansion.libraryRoomDetailLoading
  val pickerHeaderSubtitle = remember(activePickerRoom, pickerDetail) {
    val room = activePickerRoom ?: return@remember ""
    val openRange = pickerDetail?.let {
      if (it.openStartTime.isNotBlank() && it.openEndTime.isNotBlank()) "${it.openStartTime}–${it.openEndTime}" else null
    } ?: room.openTimeText.takeIf(String::isNotBlank)
    val cap = pickerDetail?.capacity?.takeIf { it > 0 } ?: room.capacity
    listOfNotNull(
      room.campusName.takeIf(String::isNotBlank),
      openRange ?: cap.takeIf { it > 0 }?.let { "$it 座" },
    ).joinToString(" · ")
  }

  LaunchedEffect(activePickerRoom, pickerHeaderSubtitle, isPickerRoomFav, pickerDetailLoading, pickerTargetDayIso) {
    val room = activePickerRoom
    if (room != null) {
      onSubPageHeaderChange(
        ChaoxingSubPageHeader(
          title = room.roomName,
          subtitle = pickerHeaderSubtitle,
          onBack = closeSeatPicker,
          isFavorite = isPickerRoomFav,
          onToggleFavorite = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            actions.onToggleLibraryFavorite(room, "")
          },
          onRefresh = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            actions.onLoadLibraryRoomDetail(room.roomId, pickerTargetDayIso, room.capacity)
          },
          refreshBusy = pickerDetailLoading,
        ),
      )
    } else {
      onSubPageHeaderChange(null)
    }
  }
  DisposableEffect(Unit) {
    onDispose { onSubPageHeaderChange(null) }
  }

  LaunchedEffect(Unit) {
    if (expansion.libraryRooms.isEmpty() && !expansion.libraryRoomsLoading) {
      actions.onRefreshLibrary()
    }
  }

  val totalSeats = remember(expansion.libraryRooms) {
    expansion.libraryRooms.sumOf { it.capacity.coerceAtLeast(0) }
  }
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

  TguMochiSubPageTransition(
    targetState = activePickerRoom,
    isForward = { _, target -> target != null },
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
        onTargetDayIsoChange = { pickerTargetDayIso = it },
        onBack = closeSeatPicker,
      )
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomContentPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        flingBehavior = MochiScrollDefaults.flingBehavior(),
      ) {
        if (expansion.libraryRoomsLoading || expansion.libraryActionBusy) {
          item(key = "lib_loading_bar") {
            MochiWavyProgressBar(
              progress = null,
              active = true,
              strokeWidth = 2.dp,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }

        // 1. Unboxed Hero Stage (Active Pass Priority, else Library Capacity Overview)
        item(key = "lib_hero_stage") {
          val primaryPass = activeReserves.firstOrNull()
          if (primaryPass != null) {
            val isUsing = primaryPass.statusText.contains("使用中")
            val isLeaving = primaryPass.statusText.contains("暂离")
            val isPendingCheckIn = !isUsing && !isLeaving
            val passSubtitle = listOfNotNull(
              primaryPass.roomName.takeIf(String::isNotBlank),
              primaryPass.dayText.takeIf(String::isNotBlank),
              primaryPass.timeSlotText.takeIf(String::isNotBlank),
            ).joinToString(" · ")
            val passMeta = when {
              isPendingCheckIn -> "请于预约开始前后 20 分钟内到馆扫码签到"
              isUsing -> "座位使用中 · 临时离开请先登记暂离"
              else -> "当前暂离 · 请按时回座签到或提前退座"
            }
            TguMochiHeroStage(
              eyebrow = primaryPass.statusText,
              eyebrowTone = if (isLeaving) TguMochiTone.WARNING else TguMochiTone.PRIMARY,
              headline = primaryPass.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" } ?: "已预约",
              subtitle = passSubtitle,
              meta = passMeta,
              actions = {
                MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
                  if (isPendingCheckIn || isLeaving) {
                    MochiButton(
                      onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        actions.onScanLibrarySeatCheckIn(primaryPass)
                      },
                      enabled = !expansion.libraryActionBusy,
                      modifier = Modifier.weight(1.25f),
                    ) {
                      Text(if (isLeaving) "扫码回座" else "扫码签到", maxLines = 1, softWrap = false)
                    }
                  } else {
                    MochiButton(
                      onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        actions.onPerformLibraryReservationAction(primaryPass.reservationId, "leave")
                      },
                      enabled = !expansion.libraryActionBusy,
                      modifier = Modifier.weight(1.25f),
                    ) {
                      Text("登记暂离", maxLines = 1, softWrap = false)
                    }
                  }
                  MochiButton(
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      showQuickReserve = true
                    },
                    enabled = expansion.libraryRooms.isNotEmpty() && !expansion.libraryActionBusy,
                    style = MochiButtonStyle.Tonal,
                    modifier = Modifier.weight(1f),
                  ) {
                    Text("一键预约", maxLines = 1, softWrap = false)
                  }
                  MochiButton(
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      actions.onRefreshLibrary()
                    },
                    enabled = !expansion.libraryRoomsLoading,
                    style = MochiButtonStyle.Tonal,
                    modifier = Modifier.weight(0.75f),
                  ) {
                    Text("刷新", maxLines = 1, softWrap = false)
                  }
                }
              },
            )
          } else {
            TguMochiHeroStage(
              eyebrow = "天津工业大学图书馆",
              headline = if (totalSeats > 0) "$totalSeats 座" else "${expansion.libraryRooms.size} 个阅览区",
              subtitle = "${expansion.libraryRooms.size} 个开放阅览区 · 原生选座",
              actions = {
                MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
                  MochiButton(
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      showQuickReserve = true
                    },
                    enabled = expansion.libraryRooms.isNotEmpty() && !expansion.libraryActionBusy,
                    modifier = Modifier.weight(1.3f),
                  ) {
                    Text("一键预约", maxLines = 1, softWrap = false)
                  }
                  MochiButton(
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      actions.onRefreshLibrary()
                    },
                    enabled = !expansion.libraryRoomsLoading,
                    style = MochiButtonStyle.Tonal,
                    modifier = Modifier.weight(1f),
                  ) {
                    Text("刷新", maxLines = 1, softWrap = false)
                  }
                }
              },
            )
          }
        }

        // 2. Active Electronic Seat Passes Management Section
        if (activeReserves.isNotEmpty()) {
          item(key = "active_reserves_section") {
            TguMochiListSection(header = "电子座位凭证 · ${activeReserves.size}") {
              activeReserves.forEach { res ->
                val isUsing = res.statusText.contains("使用中")
                val isLeaving = res.statusText.contains("暂离")
                val isPendingCheckIn = !isUsing && !isLeaving
                val matchedRoom = remember(expansion.libraryRooms, res.roomId, res.roomName) {
                  expansion.libraryRooms.firstOrNull { it.roomId == res.roomId }
                    ?: expansion.libraryRooms.firstOrNull { res.roomName.contains(it.roomName) }
                }
                val timeLine = listOf(res.dayText, res.timeSlotText).filter { it.isNotBlank() }.joinToString(" · ")
                Column(modifier = Modifier.fillMaxWidth()) {
                  TguMochiListRow(
                    title = listOfNotNull(
                      res.roomName.takeIf(String::isNotBlank),
                      res.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" },
                    ).joinToString(" · "),
                    subtitle = timeLine.takeIf { it.isNotBlank() },
                    leading = {
                      TguIcon(
                        name = TguIconNames.SEAT,
                        contentDescription = null,
                        tint = MochiTheme.colorScheme.onSurfaceVariant,
                        size = 20.dp,
                      )
                    },
                    leadingStyle = MochiListLeadingStyle.Symbol,
                    status = {
                      TguMochiStatusChip(
                        text = res.statusText,
                        tone = if (isLeaving) TguMochiTone.WARNING else TguMochiTone.PRIMARY,
                      )
                    },
                  )
                  FlowRow(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    if (isPendingCheckIn) {
                      MochiButton(
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          actions.onScanLibrarySeatCheckIn(res)
                        },
                        enabled = !expansion.libraryActionBusy,
                      ) {
                        Text("扫码签到", style = MochiTheme.textStyles.labelMedium, softWrap = false)
                      }
                      if (matchedRoom != null) {
                        MochiButton(
                          onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            initialSeatNum = ""
                            activePickerRoom = matchedRoom
                          },
                          enabled = !expansion.libraryActionBusy,
                          style = MochiButtonStyle.Tonal,
                        ) {
                          Text("查看阅览室", style = MochiTheme.textStyles.labelMedium, softWrap = false)
                        }
                      }
                      MochiButton(
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          pendingCancelReserve = res
                        },
                        enabled = !expansion.libraryActionBusy,
                        style = MochiButtonStyle.Outlined,
                      ) {
                        Text("取消预约", style = MochiTheme.textStyles.labelMedium, softWrap = false)
                      }
                    }
                    if (isUsing) {
                      MochiButton(
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          actions.onPerformLibraryReservationAction(res.reservationId, "leave")
                        },
                        enabled = !expansion.libraryActionBusy,
                      ) {
                        Text("登记暂离", style = MochiTheme.textStyles.labelMedium, softWrap = false)
                      }
                    }
                    if (isLeaving) {
                      MochiButton(
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          actions.onScanLibrarySeatCheckIn(res)
                        },
                        enabled = !expansion.libraryActionBusy,
                      ) {
                        Text("扫码回座", style = MochiTheme.textStyles.labelMedium, softWrap = false)
                      }
                    }
                    if (isUsing || isLeaving) {
                      MochiButton(
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          pendingSignOutReserve = res
                        },
                        enabled = !expansion.libraryActionBusy,
                        style = MochiButtonStyle.Outlined,
                      ) {
                        Text("提前退座", style = MochiTheme.textStyles.labelMedium, softWrap = false)
                      }
                    }
                  }
                }
              }
            }
          }
        }

        // 3. Pinned Favorites
        if (expansion.libraryFavorites.isNotEmpty()) {
          item(key = "lib_favs_section") {
            TguMochiListSection(header = "常用收藏 · ${expansion.libraryFavorites.size}") {
              expansion.libraryFavorites.forEach { fav ->
                val matchedRoom = remember(expansion.libraryRooms, fav.roomId) {
                  expansion.libraryRooms.firstOrNull { it.roomId == fav.roomId }
                }
                TguMochiListRow(
                  title = listOfNotNull(
                    fav.roomName,
                    fav.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" },
                  ).joinToString(" · "),
                  subtitle = fav.campusName.takeIf(String::isNotBlank)?.let { "$it · 点击直达选座" },
                  leading = {
                    TguIcon(
                      name = TguIconNames.SEAT,
                      contentDescription = null,
                      tint = MochiTheme.colorScheme.onSurfaceVariant,
                      size = 18.dp,
                    )
                  },
                  leadingStyle = MochiListLeadingStyle.Symbol,
                  trailing = {
                    MochiIconButton(
                      onClick = { actions.onDeleteLibraryFavorite(fav.id) },
                      size = MochiButtonDefaults.IconSizeSmall,
                      style = MochiButtonStyle.Text,
                    ) {
                      TguIcon(
                        name = TguIconNames.DELETE,
                        contentDescription = "移除收藏",
                        tint = MochiTheme.colorScheme.onSurfaceVariant,
                        size = 18.dp,
                      )
                    }
                  },
                  chevron = true,
                  onClick = {
                    if (matchedRoom != null) {
                      initialSeatNum = fav.seatNum
                      activePickerRoom = matchedRoom
                    } else {
                      actions.onOpenLibraryPortal()
                    }
                  },
                )
              }
            }
          }
        }

        // 4. Floor-Grouped Accordion Rooms List
        if (expansion.libraryRooms.isEmpty() && !expansion.libraryRoomsLoading) {
          item(key = "lib_rooms_empty") {
            TguMochiEmptyState(
              title = "暂未获取到开放阅览室",
              message = "请点击上方「刷新」重试获取图书馆阅览区。",
              iconName = TguIconNames.CHAOXING_LIBRARY,
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            )
          }
        } else {
          roomsByFloor.forEach { (floorName, floorRooms) ->
            val isCollapsed = floorName in collapsedFloors
            val floorSeats = floorRooms.sumOf { it.capacity.coerceAtLeast(0) }
            item(key = "floor_section_$floorName") {
              TguMochiListSection {
                TguMochiListRow(
                  title = floorName,
                  value = "${floorRooms.size} 区 · $floorSeats 座",
                  trailing = {
                    TguIcon(
                      name = if (isCollapsed) TguIconNames.CHEVRON_DOWN else TguIconNames.CHEVRON_UP,
                      contentDescription = if (isCollapsed) "展开楼层" else "收起楼层",
                      tint = MochiTheme.colorScheme.onSurfaceVariant,
                      size = 18.dp,
                    )
                  },
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    collapsedFloors = if (isCollapsed) collapsedFloors - floorName else collapsedFloors + floorName
                  },
                )
                if (!isCollapsed) {
                  floorRooms.forEach { room ->
                    val isFav = expansion.libraryFavorites.any { it.id == "room_${room.roomId}" }
                    val sub = listOfNotNull(
                      room.capacity.takeIf { it > 0 }?.let { "总座 $it" },
                      room.openTimeText.takeIf(String::isNotBlank),
                    ).joinToString(" · ")
                    val free = room.availableCount
                    TguMochiListRow(
                      title = room.roomName,
                      subtitle = sub.takeIf { it.isNotBlank() },
                      value = free?.takeIf { it > 0 }?.let { "余 $it" },
                      status = if (free != null && free <= 0) {
                        { TguMochiStatusChip(text = "已满", tone = TguMochiTone.WARNING) }
                      } else {
                        null
                      },
                      trailing = {
                        MochiIconButton(
                          onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            actions.onToggleLibraryFavorite(room, "")
                          },
                          size = MochiButtonDefaults.IconSizeSmall,
                          style = MochiButtonStyle.Text,
                        ) {
                          TguIcon(
                            name = TguIconNames.BOOKMARK,
                            contentDescription = "收藏阅览室",
                            tint = if (isFav) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
                            style = if (isFav) MochiIconStyle.Filled else MochiIconStyle.Outline,
                            size = 18.dp,
                          )
                        }
                      },
                      chevron = true,
                      onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        initialSeatNum = ""
                        activePickerRoom = room
                      },
                    )
                  }
                }
              }
            }
          }
        }

        // 5. Collapsible Historical Reservations
        if (allHistoryReserves.isNotEmpty()) {
          item(key = "lib_history_section") {
            TguMochiListSection(header = "历史预约") {
              TguMochiListRow(
                title = if (historyExpanded) "收起历史预约记录" else "展开历史预约记录",
                value = "${visibleHistoryReserves.size} 条",
                trailing = {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    if (historyExpanded && visibleHistoryReserves.isNotEmpty()) {
                      MochiButton(
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          showClearHistoryConfirm = true
                        },
                        style = MochiButtonStyle.Text,
                      ) {
                        Text("清空", style = MochiTheme.textStyles.labelMedium)
                      }
                    }
                    TguIcon(
                      name = if (historyExpanded) TguIconNames.CHEVRON_UP else TguIconNames.CHEVRON_DOWN,
                      contentDescription = if (historyExpanded) "收起历史预约" else "展开历史预约",
                      tint = MochiTheme.colorScheme.onSurfaceVariant,
                      size = 18.dp,
                    )
                  }
                },
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  historyExpanded = !historyExpanded
                },
              )
              if (historyExpanded) {
                visibleHistoryReserves.forEach { res ->
                  val isViolation = res.statusText.contains("违约")
                  val matchedRoom = remember(expansion.libraryRooms, res.roomId, res.roomName) {
                    expansion.libraryRooms.firstOrNull { it.roomId == res.roomId }
                      ?: expansion.libraryRooms.firstOrNull { res.roomName.contains(it.roomName) }
                  }
                  val timeLine = listOf(res.dayText, res.timeSlotText).filter { it.isNotBlank() }.joinToString(" · ")
                  TguMochiListRow(
                    title = listOfNotNull(
                      res.roomName,
                      res.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" },
                    ).joinToString(" · "),
                    subtitle = timeLine.takeIf { it.isNotBlank() },
                    value = if (!isViolation) res.statusText else null,
                    status = if (isViolation) {
                      { TguMochiStatusChip(text = res.statusText, tone = TguMochiTone.ERROR) }
                    } else {
                      null
                    },
                    trailing = {
                      Row(verticalAlignment = Alignment.CenterVertically) {
                        if (matchedRoom != null) {
                          MochiButton(
                            onClick = {
                              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                              initialSeatNum = res.seatNum
                              activePickerRoom = matchedRoom
                            },
                            style = MochiButtonStyle.Text,
                          ) {
                            Text("再约", style = MochiTheme.textStyles.labelMedium, softWrap = false)
                          }
                        }
                        MochiIconButton(
                          onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            updateHiddenHistoryIds(hiddenHistoryIds + res.reservationId)
                          },
                          size = MochiButtonDefaults.IconSizeSmall,
                          style = MochiButtonStyle.Text,
                        ) {
                          TguIcon(
                            name = TguIconNames.DELETE,
                            contentDescription = "删除此条历史记录",
                            tint = MochiTheme.colorScheme.onSurfaceVariant,
                            size = 18.dp,
                          )
                        }
                      }
                    },
                  )
                }
                if (hiddenHistoryCount > 0) {
                  TguMochiListRow(
                    title = "恢复已清理的 $hiddenHistoryCount 条记录",
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      updateHiddenHistoryIds(emptySet())
                    },
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  LibraryQuickReserveDialog(
    visible = showQuickReserve && expansion.libraryRooms.isNotEmpty(),
    expansion = expansion,
    actions = actions,
    onDismiss = { showQuickReserve = false },
    onOpenManualPicker = { room, seat ->
      showQuickReserve = false
      initialSeatNum = seat
      activePickerRoom = room
    },
  )

  val cancelTarget = pendingCancelReserve
  TguMochiConfirmDialog(
    visible = cancelTarget != null,
    onDismissRequest = { pendingCancelReserve = null },
    title = "确认取消座位预约",
    message = cancelTarget?.let { "确定要取消「${it.roomName} ${it.seatNum}号座」的当前预约吗？" },
    confirmLabel = "确认取消",
    cancelLabel = "保留",
    destructive = true,
    onConfirm = {
      val target = cancelTarget ?: return@TguMochiConfirmDialog
      pendingCancelReserve = null
      actions.onCancelLibraryReservation(target.reservationId)
    },
  )

  val signOutTarget = pendingSignOutReserve
  TguMochiConfirmDialog(
    visible = signOutTarget != null,
    onDismissRequest = { pendingSignOutReserve = null },
    title = "确认提前退座",
    message = signOutTarget?.let { "退座后「${it.roomName} ${it.seatNum}号座」将立即释放给其他同学，确认退座吗？" },
    confirmLabel = "确认退座",
    destructive = true,
    onConfirm = {
      val target = signOutTarget ?: return@TguMochiConfirmDialog
      pendingSignOutReserve = null
      actions.onPerformLibraryReservationAction(target.reservationId, "signlongout")
    },
  )

  TguMochiConfirmDialog(
    visible = showClearHistoryConfirm,
    onDismissRequest = { showClearHistoryConfirm = false },
    title = "清空历史预约记录",
    message = "将清空本机显示的全部 ${visibleHistoryReserves.size} 条历史预约（不影响超星服务器端记录，后续可随时恢复）。",
    confirmLabel = "确认清空",
    destructive = true,
    onConfirm = {
      showClearHistoryConfirm = false
      updateHiddenHistoryIds(hiddenHistoryIds + visibleHistoryReserves.map { it.reservationId })
    },
  )
}
