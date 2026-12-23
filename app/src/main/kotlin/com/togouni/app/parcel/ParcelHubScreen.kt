package com.togouni.app.parcel

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.app.hub.ParcelHubState
import com.togouni.app.hub.TguParcelActions
import com.togouni.app.system.TguParcelNotificationListener
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.ParcelWaybill
import kotlinx.coroutines.launch

@Composable
fun ParcelHubContent(
  hubState: ParcelHubState,
  pickupItems: List<ParcelPickupItem>,
  waybills: List<ParcelWaybill>,
  pagerState: PagerState,
  bottomContentPadding: Dp,
  actions: TguParcelActions,
  onShowBanner: (String) -> Unit,
  onOpenIdentityContainer: (platform: ParcelPlatform, useSecondary: Boolean) -> Unit,
  onOpenOfficialApp: (platform: ParcelPlatform) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var showManualPickupDialog by remember { mutableStateOf(false) }
  var showPasteSmsDialog by remember { mutableStateOf(false) }
  var showAddWaybillDialog by remember { mutableStateOf(false) }
  var showListenerRationaleDialog by remember { mutableStateOf(false) }
  var selectedIdentityTab by remember { mutableStateOf(InlineIdentityTab.TAOBAO) }
  var persistedPddEmbed by remember { mutableStateOf(ParcelIdentityLauncher.isPddEmbedModeEnabled(context)) }

  LaunchedEffect(Unit) {
    if (persistedPddEmbed != hubState.pddEmbedMode) {
      actions.onSetPddEmbedMode(persistedPddEmbed)
    }
  }

  // Central brightness controller: capture baseline once, boost ONLY when settled on identity tab
  val activity = context as? Activity
  val originalBrightness = remember(activity) {
    activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
  }
  val shouldBoostBrightness = pagerState.currentPage == 1 &&
    !pagerState.isScrollInProgress &&
    (selectedIdentityTab == InlineIdentityTab.TAOBAO ||
      selectedIdentityTab == InlineIdentityTab.JD ||
      (selectedIdentityTab == InlineIdentityTab.PDD && persistedPddEmbed))

  LaunchedEffect(shouldBoostBrightness) {
    val win = activity?.window ?: return@LaunchedEffect
    val lp = win.attributes
    lp.screenBrightness = if (shouldBoostBrightness) 0.88f else originalBrightness
    win.attributes = lp
  }
  DisposableEffect(activity) {
    onDispose {
      val win = activity?.window ?: return@onDispose
      val lp = win.attributes
      lp.screenBrightness = originalBrightness
      win.attributes = lp
    }
  }

  // Unidirectional Pager -> ViewModel sync after scroll settles
  LaunchedEffect(pagerState.isScrollInProgress, pagerState.currentPage) {
    if (!pagerState.isScrollInProgress && pagerState.currentPage != hubState.selectedSection) {
      actions.onSelectSection(pagerState.currentPage)
    }
  }

  HorizontalPager(
    state = pagerState,
    beyondViewportPageCount = 0,
    modifier = Modifier.fillMaxSize(),
  ) { page ->
    when (page) {
      0 -> ParcelPickupBoardTab(
        hubState = hubState,
        pickupItems = pickupItems,
        bottomContentPadding = bottomContentPadding,
        actions = actions,
        onShowBanner = onShowBanner,
        onQuickPasteClipboard = {
          val text = readClipboardText(context)
          if (text.isBlank()) {
            showPasteSmsDialog = true
          } else {
            actions.onIngestText(text)
          }
        },
        onOpenPasteDialog = { showPasteSmsDialog = true },
        onOpenManualDialog = { showManualPickupDialog = true },
        onRequestNotificationListener = { showListenerRationaleDialog = true },
        onJumpToIdentityTab = { tab ->
          selectedIdentityTab = tab
          scope.launch { pagerState.animateScrollToPage(1) }
        },
      )
      1 -> ParcelIdentityInlineStage(
        selectedTab = selectedIdentityTab,
        onSelectTab = { selectedIdentityTab = it },
        pddEmbedMode = persistedPddEmbed,
        bottomContentPadding = bottomContentPadding,
        onTogglePddEmbedMode = { enabled ->
          persistedPddEmbed = enabled
          ParcelIdentityLauncher.setPddEmbedModeEnabled(context, enabled)
          actions.onSetPddEmbedMode(enabled)
        },
        onOpenIdentityContainer = onOpenIdentityContainer,
        onOpenOfficialApp = onOpenOfficialApp,
        onShowBanner = onShowBanner,
      )
      else -> ParcelWaybillTab(
        hubState = hubState,
        waybills = waybills,
        bottomContentPadding = bottomContentPadding,
        actions = actions,
        onShowBanner = onShowBanner,
        onOpenAddWaybillDialog = { showAddWaybillDialog = true },
      )
    }
  }

  if (showManualPickupDialog) {
    ManualPickupDialog(
      onDismiss = { showManualPickupDialog = false },
      onSubmit = { code, station, zone, waybill, note ->
        showManualPickupDialog = false
        actions.onAddManualPickup(code, station, zone, waybill, note)
      },
    )
  }

  if (showPasteSmsDialog) {
    PasteSmsDialog(
      onDismiss = { showPasteSmsDialog = false },
      onSubmit = { text ->
        showPasteSmsDialog = false
        actions.onIngestText(text)
      },
    )
  }

  if (showAddWaybillDialog) {
    AddWaybillDialog(
      onDismiss = { showAddWaybillDialog = false },
      onSubmit = { rawInput, label ->
        showAddWaybillDialog = false
        actions.onAddWaybill(rawInput, label)
      },
    )
  }

  if (showListenerRationaleDialog) {
    AlertDialog(
      onDismissRequest = { showListenerRationaleDialog = false },
      icon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) },
      title = { Text("开启本机取件通知自动识别") },
      text = {
        Text(
          "授权「通知使用权」后，ToGoUni 仅在手机本地筛选含取件码关键词的快递/短信通知并自动收入看板，绝不读取聊天记录、绝不上传任何文本或取件码至云端。你可以随时关闭开关或撤销系统权限。",
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showListenerRationaleDialog = false
            TguParcelNotificationListener.setInAppAutoCaptureEnabled(context, true)
            if (!TguParcelNotificationListener.isSystemAccessGranted(context)) {
              runCatching {
                context.startActivity(TguParcelNotificationListener.createNotificationAccessSettingsIntent())
              }
            } else {
              onShowBanner("本机取件通知自动识别已开启")
            }
          },
        ) {
          Text("去授权并开启")
        }
      },
      dismissButton = {
        TextButton(onClick = { showListenerRationaleDialog = false }) {
          Text("暂不开启")
        }
      },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParcelPickupBoardTab(
  hubState: ParcelHubState,
  pickupItems: List<ParcelPickupItem>,
  bottomContentPadding: Dp,
  actions: TguParcelActions,
  onShowBanner: (String) -> Unit,
  onQuickPasteClipboard: () -> Unit,
  onOpenPasteDialog: () -> Unit,
  onOpenManualDialog: () -> Unit,
  onRequestNotificationListener: () -> Unit,
  onJumpToIdentityTab: (InlineIdentityTab) -> Unit,
) {
  val context = LocalContext.current
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors

  val pendingAll = remember(pickupItems) { pickupItems.filter { it.status == ParcelPickupStatus.PENDING } }
  val historyAll = remember(pickupItems) { pickupItems.filter { it.status != ParcelPickupStatus.PENDING } }
  val filteredPending = remember(pendingAll, hubState.selectedZoneFilter) {
    if (hubState.selectedZoneFilter.isBlank()) {
      pendingAll
    } else {
      pendingAll.filter { it.campusZone == hubState.selectedZoneFilter }
    }
  }
  val eastCount = remember(pendingAll) { pendingAll.count { it.campusZone == "东苑" } }
  val westCount = remember(pendingAll) { pendingAll.count { it.campusZone == "西苑" } }

  var listenerEnabled by remember {
    mutableStateOf(
      TguParcelNotificationListener.isSystemAccessGranted(context) &&
        TguParcelNotificationListener.isInAppAutoCaptureEnabled(context),
    )
  }

  val syncController = rememberParcelSilentSyncController()

  Box(modifier = Modifier.fillMaxSize()) {
    ParcelSilentSyncWebHost(
      controller = syncController,
      modifier = Modifier.fillMaxSize(),
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = 12.dp,
        bottom = bottomContentPadding + 20.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
    // Expressive Bento Hero KPI Card
    item(key = "parcel_hero_kpi") {
      TguBentoCard(contentPadding = 20.dp) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column {
            Text(
              text = "待取包裹",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            val animatedPendingCount by animateIntAsState(
              targetValue = pendingAll.size,
              label = "parcel_pending_kpi_count",
            )
            Row(verticalAlignment = Alignment.Bottom) {
              Text(
                text = "$animatedPendingCount",
                style = MaterialTheme.typography.displayMedium.copy(
                  fontWeight = FontWeight.ExtraBold,
                  letterSpacing = (-1).sp,
                ),
                color = if (pendingAll.isNotEmpty()) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.onSurface
                },
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = if (pendingAll.isEmpty()) "全部清空" else "件待核销",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
              )
            }
          }

          // Compact Campus Distribution Pills
          Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            TguStatusPill(
              label = "东苑 $eastCount · 西苑 $westCount",
              dotColor = if (pendingAll.isNotEmpty()) semantic.warning else semantic.success,
            )
            // Compact On-Device Auto-Capture Toggle Pill
            val listenerBg by animateColorAsState(
              targetValue = if (listenerEnabled) {
                MaterialTheme.colorScheme.secondaryContainer
              } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
              },
              label = "listener_pill_bg",
            )
            val listenerFg by animateColorAsState(
              targetValue = if (listenerEnabled) {
                MaterialTheme.colorScheme.onSecondaryContainer
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
              label = "listener_pill_fg",
            )
            Surface(
              shape = CircleShape,
              color = listenerBg,
              contentColor = listenerFg,
              modifier = Modifier
                .clip(CircleShape)
                .clickable {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  if (listenerEnabled) {
                    TguParcelNotificationListener.setInAppAutoCaptureEnabled(context, false)
                    listenerEnabled = false
                    onShowBanner("已关闭本机取件通知自动识别")
                  } else if (TguParcelNotificationListener.isSystemAccessGranted(context)) {
                    TguParcelNotificationListener.setInAppAutoCaptureEnabled(context, true)
                    listenerEnabled = true
                    onShowBanner("已开启本机取件通知自动识别")
                  } else {
                    onRequestNotificationListener()
                  }
                },
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Icon(
                  imageVector = if (listenerEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                  contentDescription = null,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = if (listenerEnabled) "通知捕捉已开" else "通知捕捉未开",
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Clean 2-button primary action row (paste clipboard + manual entry)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onQuickPasteClipboard()
            },
            modifier = Modifier.weight(1.25f),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
          ) {
            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("粘贴识别短信", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
          }
          FilledTonalButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onOpenManualDialog()
            },
            modifier = Modifier.weight(0.95f),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("手动录入")
          }
        }
      }
    }

    // Pure-native serial 3-platform pending pickup code sync bar (zero visible WebViews)
    item(key = "parcel_silent_sync_bar") {
      ParcelSilentSyncBar(
        controller = syncController,
        onIngestPlatformText = actions.onIngestSilentText,
        onJumpToIdentityTab = onJumpToIdentityTab,
        onShowBanner = onShowBanner,
      )
    }

    // Sleek Campus Zone Segmented Filter + Batch SMS Trigger
    item(key = "parcel_zone_filter") {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
          Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            listOf("" to "全部 ${pendingAll.size}", "东苑" to "东苑 $eastCount", "西苑" to "西苑 $westCount")
              .forEach { (zoneKey, label) ->
                val selected = hubState.selectedZoneFilter == zoneKey
                val bg by animateColorAsState(
                  targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                  label = "zone_bg_$zoneKey",
                )
                val fg by animateColorAsState(
                  targetValue = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                  label = "zone_fg_$zoneKey",
                )
                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(15.dp))
                    .background(bg)
                    .clickable {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      actions.onSelectZoneFilter(zoneKey)
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                  Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = fg,
                    maxLines = 1,
                  )
                }
              }
          }
        }

        TextButton(
          onClick = onOpenPasteDialog,
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        ) {
          Text("批量文本", style = MaterialTheme.typography.labelMedium)
        }
      }
    }

    // Pending Ticket Cards or Refined Empty State
    if (filteredPending.isEmpty()) {
      item(key = "parcel_empty_state") {
        TguBentoCard(contentPadding = 28.dp) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(52.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.Inventory2,
                  contentDescription = null,
                  modifier = Modifier.size(26.dp),
                )
              }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
              text = if (pendingAll.isEmpty()) "暂无待取快递" else "当前校区暂无待取件",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = "复制取件短信后点「粘贴识别短信」，或左滑卡片快速核销已取包裹",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
          }
        }
      }
    } else {
      items(filteredPending, key = { it.id }) { item ->
        val dismissState = rememberSwipeToDismissBoxState(
          confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              actions.onMarkPickedUp(item.id)
              true
            } else {
              false
            }
          },
        )
        SwipeToDismissBox(
          modifier = Modifier.animateItem(),
          state = dismissState,
          enableDismissFromStartToEnd = false,
          enableDismissFromEndToStart = true,
          backgroundContent = {
            if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
              val isTriggered = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
              val bg by animateColorAsState(
                targetValue = if (isTriggered) {
                  semantic.success
                } else {
                  MaterialTheme.colorScheme.surfaceContainerHigh
                },
                label = "parcel_swipe_bg",
              )
              val fg = if (isTriggered) {
                MaterialTheme.colorScheme.onPrimary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              }
              Box(
                modifier = Modifier
                  .fillMaxSize()
                  .clip(RoundedCornerShape(24.dp))
                  .background(bg)
                  .padding(horizontal = 22.dp),
                contentAlignment = Alignment.CenterEnd,
              ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "左滑核销",
                    tint = fg,
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = "核销已取",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = fg,
                  )
                }
              }
            }
          },
        ) {
          ParcelTicketCard(
            item = item,
            onCopyCode = {
              copyToClipboard(context, "取件码", item.pickupCode)
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onShowBanner("已复制取件码 ${item.pickupCode}")
            },
            onTogglePin = { actions.onTogglePinned(item.id, item.pinned) },
            onMarkPickedUp = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              actions.onMarkPickedUp(item.id)
            },
          )
        }
      }
    }

    // Collapsible Picked-Up Archive
    if (historyAll.isNotEmpty()) {
      item(key = "parcel_history_header") {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier
            .fillMaxWidth()
            .clickable { actions.onTogglePickedUpHistory() },
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "已取归档记录 (${historyAll.size})",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
              imageVector = if (hubState.showPickedUpHistory) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
      if (hubState.showPickedUpHistory) {
        items(historyAll.take(30), key = { "hist_${it.id}" }) { item ->
          TguBentoCard(contentPadding = 14.dp) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.pickupCode,
                  style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                  ),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = item.stationName,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Row {
                IconButton(onClick = { actions.onRestoreToPending(item.id) }) {
                  Icon(Icons.Rounded.Restore, contentDescription = "放回待取")
                }
                IconButton(onClick = { actions.onDeletePickup(item.id) }) {
                  Icon(Icons.Rounded.DeleteOutline, contentDescription = "彻底删除")
                }
              }
            }
          }
        }
      }
    }
    }
  }
}

/**
 * Ticket-inspired M3 Expressive pickup code card with left campus accent bar,
 * bold monospace hero code, and one-tap copy + verify actions.
 */
@Composable
private fun ParcelTicketCard(
  item: ParcelPickupItem,
  onCopyCode: () -> Unit,
  onTogglePin: () -> Unit,
  onMarkPickedUp: () -> Unit,
) {
  val accentColor = when (item.campusZone) {
    "东苑" -> MaterialTheme.colorScheme.primary
    "西苑" -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.outline
  }

  TguBentoCard(
    contentPadding = 16.dp,
    onClick = onCopyCode,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(IntrinsicSize.Min),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      // Left Campus Accent Bar
      Box(
        modifier = Modifier
          .width(4.dp)
          .fillMaxHeight()
          .clip(CircleShape)
          .background(accentColor),
      )
      Spacer(modifier = Modifier.width(12.dp))

      // Center Pickup Code + Station Metadata
      Column(modifier = Modifier.weight(1f)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = item.pickupCode,
            style = MaterialTheme.typography.headlineMedium.copy(
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = 0.8.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (item.pinned) {
            Icon(
              imageVector = Icons.Rounded.PushPin,
              contentDescription = "已置顶",
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(16.dp),
            )
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (item.campusZone.isNotBlank()) {
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = accentColor.copy(alpha = 0.14f),
              contentColor = accentColor,
            ) {
              Text(
                text = item.campusZone,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
          }
          Text(
            text = item.stationName,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (item.waybillNumber.isNotBlank() || item.note.isNotBlank()) {
          Spacer(modifier = Modifier.height(3.dp))
          Text(
            text = listOf(item.waybillNumber, item.note).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Spacer(modifier = Modifier.width(8.dp))

      // Right Actions: Subtle Pin + Expressive Verify Pill
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.secondaryContainer,
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onMarkPickedUp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Check,
              contentDescription = "核销已取",
              modifier = Modifier.size(20.dp),
            )
          }
        }
        IconButton(
          onClick = onTogglePin,
          modifier = Modifier.size(32.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.PushPin,
            contentDescription = if (item.pinned) "取消置顶" else "置顶",
            tint = if (item.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(16.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun ManualPickupDialog(
  onDismiss: () -> Unit,
  onSubmit: (code: String, station: String, zone: String, waybill: String, note: String) -> Unit,
) {
  var code by remember { mutableStateOf("") }
  var station by remember { mutableStateOf("") }
  var zone by remember { mutableStateOf("东苑") }
  var waybill by remember { mutableStateOf("") }
  var note by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("手动录入取件码") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = code,
          onValueChange = { code = it },
          label = { Text("取件码（如 12-3-4567 / B-13016 / 72365）") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = station,
          onValueChange = { station = it },
          label = { Text("驿站/快递柜名称（可选）") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("东苑", "西苑", "").forEach { z ->
            FilterChip(
              selected = zone == z,
              onClick = { zone = z },
              label = { Text(z.ifBlank { "其他" }) },
            )
          }
        }
        OutlinedTextField(
          value = waybill,
          onValueChange = { waybill = it },
          label = { Text("运单号（可选）") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = note,
          onValueChange = { note = it },
          label = { Text("备注（如：高数书、衣物）") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(code, station, zone, waybill, note) },
        enabled = code.trim().length >= 4,
      ) {
        Text("保存")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("取消") }
    },
  )
}

@Composable
private fun PasteSmsDialog(
  onDismiss: () -> Unit,
  onSubmit: (String) -> Unit,
) {
  var rawText by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("粘贴取件短信（支持多条批量）") },
    text = {
      OutlinedTextField(
        value = rawText,
        onValueChange = { rawText = it },
        label = { Text("粘贴一条或多条取件通知") },
        minLines = 4,
        maxLines = 8,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(rawText) },
        enabled = rawText.isNotBlank(),
      ) {
        Text("立即识别")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("取消") }
    },
  )
}

private fun readClipboardText(context: Context): String {
  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
  val clip = cm.primaryClip ?: return ""
  if (clip.itemCount <= 0) return ""
  return clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
}

private fun copyToClipboard(context: Context, label: String, value: String) {
  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
  cm.setPrimaryClip(ClipData.newPlainText(label, value))
}
