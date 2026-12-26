package com.togouni.app.parcel

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.app.hub.ParcelHubState
import com.togouni.app.hub.TguParcelActions
import com.togouni.app.system.TguParcelNotificationListener
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.rememberTguChevronRotation
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.ParcelWaybill
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * Pure Mochi Parcel 3-tab workbench (`取件` | `身份码` | `物流`).
 * Uses bottom MochiTabBar tap switching (no outer HorizontalPager) so [MochiSwipeRow] left-swipe
 * mark-picked-up / delete gestures never conflict with outer horizontal paging.
 */
@Composable
internal fun ParcelHubContent(
  hubState: ParcelHubState,
  pickupItems: List<ParcelPickupItem>,
  waybills: List<ParcelWaybill>,
  selectedSection: Int,
  bottomContentPadding: Dp,
  externalSyncController: ParcelSilentSyncController? = null,
  actions: TguParcelActions,
  onShowBanner: (String) -> Unit,
  onOpenIdentityContainer: (platform: ParcelPlatform, useSecondary: Boolean) -> Unit,
  onOpenOfficialApp: (platform: ParcelPlatform) -> Unit,
) {
  val context = LocalContext.current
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

  // Central brightness controller: capture baseline once, boost ONLY when active on identity tab
  val activity = context as? Activity
  val originalBrightness = remember(activity) {
    activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
  }
  val shouldBoostBrightness = selectedSection == 1 &&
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

  val safeParcelSection = selectedSection.coerceIn(0, 2)

  TguMochiSegmentContent(
    targetState = safeParcelSection,
    directionProvider = { from, to -> to.compareTo(from) },
    allowScale = false,
    label = "parcel_section_transition",
    modifier = Modifier.fillMaxSize(),
  ) { page ->
    when (page) {
      0 -> ParcelPickupBoardTab(
        hubState = hubState,
        pickupItems = pickupItems,
        bottomContentPadding = bottomContentPadding,
        externalSyncController = externalSyncController,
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
          actions.onSelectSection(1)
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

  ManualPickupSheet(
    visible = showManualPickupDialog,
    onDismiss = { showManualPickupDialog = false },
    onSubmit = { code, station, zone, waybill, note ->
      showManualPickupDialog = false
      actions.onAddManualPickup(code, station, zone, waybill, note)
    },
  )

  PasteSmsSheet(
    visible = showPasteSmsDialog,
    onDismiss = { showPasteSmsDialog = false },
    onSubmit = { text ->
      showPasteSmsDialog = false
      actions.onIngestText(text)
    },
  )

  if (showAddWaybillDialog) {
    AddWaybillDialog(
      onDismiss = { showAddWaybillDialog = false },
      onSubmit = { rawInput, label ->
        showAddWaybillDialog = false
        actions.onAddWaybill(rawInput, label)
      },
    )
  }

  TguMochiConfirmDialog(
    visible = showListenerRationaleDialog,
    title = "开启本机取件通知自动识别",
    message = "授权「通知使用权」后，ToGoUni 仅在手机本地筛选含取件码关键词的快递/短信通知并自动收入看板，绝不读取聊天记录、绝不上传任何文本或取件码至云端。你可以随时关闭开关或撤销系统权限。",
    confirmLabel = "去授权并开启",
    cancelLabel = "暂不开启",
    onConfirm = {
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
    onDismissRequest = { showListenerRationaleDialog = false },
  )
}

@Composable
private fun ParcelPickupBoardTab(
  hubState: ParcelHubState,
  pickupItems: List<ParcelPickupItem>,
  bottomContentPadding: Dp,
  externalSyncController: ParcelSilentSyncController? = null,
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
  val semantic = MochiTheme.tguSemanticColors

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

  val syncController = externalSyncController ?: rememberParcelSilentSyncController()

  Box(modifier = Modifier.fillMaxSize()) {
    if (externalSyncController == null) {
      // Fallback host only when rendered standalone outside ParcelSecondaryScreen
      ParcelSilentSyncWebHost(
        controller = syncController,
        modifier = Modifier.fillMaxSize(),
      )
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = 8.dp,
        bottom = bottomContentPadding + 20.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      flingBehavior = MochiScrollDefaults.flingBehavior(),
    ) {
      // 1. Unboxed Hero Stage
      item(key = "parcel_hero_stage") {
        TguMochiHeroStage(
          eyebrow = if (pendingAll.isNotEmpty()) "东苑 $eastCount · 西苑 $westCount" else "全部清空",
          eyebrowTone = if (pendingAll.isNotEmpty()) TguMochiTone.WARNING else TguMochiTone.NEUTRAL,
          headline = if (pendingAll.isNotEmpty()) "待取 ${pendingAll.size} 件" else "暂无待取",
          subtitle = if (listenerEnabled) "通知自动捕捉已开启 · 点击取件码即可复制" else "支持粘贴取件短信或手动录入取件码",
          actions = {
            MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onQuickPasteClipboard()
                },
                modifier = Modifier.weight(1.25f),
              ) {
                Text("粘贴识别短信", maxLines = 1, softWrap = false)
              }
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onOpenManualDialog()
                },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(0.95f),
              ) {
                Text("手动录入", maxLines = 1, softWrap = false)
              }
            }
          },
        )
      }

      // 2. 3-Platform Silent Sync Section
      item(key = "parcel_silent_sync_bar") {
        ParcelSilentSyncBar(
          controller = syncController,
          onIngestPlatformText = actions.onIngestSilentText,
          onJumpToIdentityTab = onJumpToIdentityTab,
          onShowBanner = onShowBanner,
        )
      }

      // 3. Local Notification Auto-Capture Toggle
      item(key = "parcel_notification_capture") {
        TguMochiListCard(showDividers = false) {
          TguMochiListRow(
            title = "本机取件通知捕捉",
            subtitle = if (listenerEnabled) "已开启 · 仅本地识别取件短信与快递通知" else "未开启 · 开启后自动收入待取看板",
            leading = {
              TguIcon(
                name = if (listenerEnabled) TguIconNames.BELL else TguIconNames.BELL_OFF,
                contentDescription = null,
                tint = MochiTheme.colorScheme.onSurfaceVariant,
                size = 18.dp,
              )
            },
            leadingStyle = MochiListLeadingStyle.Symbol,
            trailing = {
              MochiSwitch(
                checked = listenerEnabled,
                onCheckedChange = { checked ->
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  if (!checked) {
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
              )
            },
          )
        }
      }

      // 4. Campus Zone Segmented Filter + Batch SMS
      item(key = "parcel_zone_filter") {
        val zoneKeys = remember { listOf("", "东苑", "西苑") }
        val zoneLabels = remember(pendingAll.size, eastCount, westCount) {
          persistentListOf("全部 ${pendingAll.size}", "东苑 $eastCount", "西苑 $westCount")
        }
        val selectedZoneIdx = zoneKeys.indexOf(hubState.selectedZoneFilter).coerceAtLeast(0)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          MochiSegmentedControl(
            selectedIndex = selectedZoneIdx,
            onSelect = { idx ->
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              actions.onSelectZoneFilter(zoneKeys.getOrElse(idx) { "" })
            },
            items = zoneLabels,
            modifier = Modifier.weight(1f),
          )
          MochiButton(
            onClick = onOpenPasteDialog,
            style = MochiButtonStyle.Text,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
          ) {
            Text("批量文本", style = MochiTheme.textStyles.labelMedium, softWrap = false)
          }
        }
      }

      // 5. Pending Ticket Cards with MochiSwipeRow
      if (filteredPending.isEmpty()) {
        item(key = "parcel_empty_state") {
          TguMochiEmptyState(
            title = if (pendingAll.isEmpty()) "暂无待取快递" else "当前校区暂无待取件",
            message = "复制取件短信后点「粘贴识别短信」，或左滑卡片快速核销已取包裹。",
            iconName = TguIconNames.PARCEL,
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 16.dp),
          )
        }
      } else {
        items(filteredPending, key = { it.id }) { item ->
          val swipeActions = listOf(
            MochiSwipeAction(
              label = "已取",
              color = semantic.success,
              removesRow = true,
              icon = { tint -> TguIcon(TguIconNames.CHECK, null, size = 18.dp, tint = tint) },
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onMarkPickedUp(item.id)
              },
            ),
            MochiSwipeAction(
              label = "删除",
              color = MochiTheme.colorScheme.error,
              removesRow = true,
              icon = { tint -> TguIcon(TguIconNames.DELETE, null, size = 18.dp, tint = tint) },
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onDeletePickup(item.id)
              },
            ),
          )
          Box(
            modifier = Modifier
              .animateItem()
              .clip(MochiRoundedRectangle(26.dp)),
          ) {
            MochiSwipeRow(
              actions = swipeActions,
              background = MochiDefaults.groupedContainer(),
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
      }

      // 6. Collapsible Picked-Up Archive
      if (historyAll.isNotEmpty()) {
        item(key = "parcel_history_section") {
          val historyChevron = rememberTguChevronRotation(hubState.showPickedUpHistory)
          TguMochiListSection(header = "已取归档") {
            TguMochiListRow(
              title = if (hubState.showPickedUpHistory) "收起已取归档记录" else "展开已取归档记录",
              value = "${historyAll.size} 条",
              trailing = {
                TguIcon(
                  name = TguIconNames.CHEVRON_DOWN,
                  contentDescription = null,
                  tint = MochiTheme.colorScheme.onSurfaceVariant,
                  size = 18.dp,
                  modifier = Modifier.rotate(historyChevron),
                )
              },
              onClick = { actions.onTogglePickedUpHistory() },
            )
            TguMochiExpandable(
              visible = hubState.showPickedUpHistory,
              label = "parcel_picked_up_history",
            ) {
              Column(modifier = Modifier.fillMaxWidth()) {
                historyAll.take(30).forEach { item ->
                  TguMochiListRow(
                    title = item.pickupCode,
                    subtitle = item.stationName,
                    trailing = {
                      Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        MochiIconButton(
                          onClick = { actions.onRestoreToPending(item.id) },
                          size = MochiButtonDefaults.IconSizeSmall,
                          style = MochiButtonStyle.Text,
                        ) {
                          TguIcon(
                            name = TguIconNames.RESTORE,
                            contentDescription = "放回待取",
                            tint = MochiTheme.colorScheme.onSurfaceVariant,
                            size = 18.dp,
                          )
                        }
                        MochiIconButton(
                          onClick = { actions.onDeletePickup(item.id) },
                          size = MochiButtonDefaults.IconSizeSmall,
                          style = MochiButtonStyle.Text,
                        ) {
                          TguIcon(
                            name = TguIconNames.DELETE,
                            contentDescription = "彻底删除",
                            tint = MochiTheme.colorScheme.onSurfaceVariant,
                            size = 18.dp,
                          )
                        }
                      }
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
}

@Composable
private fun ParcelTicketCard(
  item: ParcelPickupItem,
  onCopyCode: () -> Unit,
  onTogglePin: () -> Unit,
  onMarkPickedUp: () -> Unit,
) {
  val accentColor = when (item.campusZone) {
    "东苑" -> MochiTheme.colorScheme.primary
    "西苑" -> MochiTheme.colorScheme.tertiary
    else -> MochiTheme.colorScheme.outline
  }
  val stationMeta = listOfNotNull(
    item.campusZone.takeIf(String::isNotBlank),
    item.stationName.takeIf(String::isNotBlank),
  ).joinToString(" · ")

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(MochiDefaults.groupedContainer())
      .clickable(onClick = onCopyCode)
      .padding(horizontal = 16.dp, vertical = 14.dp)
      .height(IntrinsicSize.Min),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .width(3.5.dp)
        .fillMaxHeight()
        .clip(CircleShape)
        .background(accentColor),
    )
    Spacer(modifier = Modifier.width(12.dp))

    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = item.pickupCode,
          style = MochiTheme.textStyles.headlineMedium.copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.8.sp,
            fontFeatureSettings = "tnum",
          ),
          color = MochiTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (item.pinned) {
          TguIcon(
            name = TguIconNames.PIN,
            contentDescription = "已置顶",
            tint = MochiTheme.colorScheme.primary,
            size = 15.dp,
          )
        }
      }
      if (stationMeta.isNotBlank()) {
        Text(
          text = stationMeta,
          style = MochiTheme.textStyles.bodySmall.copy(fontWeight = FontWeight.Medium),
          color = MochiTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (item.waybillNumber.isNotBlank() || item.note.isNotBlank()) {
        Text(
          text = listOf(item.waybillNumber, item.note).filter { it.isNotBlank() }.joinToString(" · "),
          style = MochiTheme.textStyles.labelSmall,
          color = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    Spacer(modifier = Modifier.width(8.dp))

    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      MochiIconButton(
        onClick = onMarkPickedUp,
        size = MochiButtonDefaults.IconSizeSmall,
        style = MochiButtonStyle.Tonal,
      ) {
        TguIcon(
          name = TguIconNames.CHECK,
          contentDescription = "核销已取",
          size = 18.dp,
        )
      }
      MochiIconButton(
        onClick = onTogglePin,
        size = MochiButtonDefaults.IconSizeSmall,
        style = MochiButtonStyle.Text,
      ) {
        TguIcon(
          name = TguIconNames.PIN,
          contentDescription = if (item.pinned) "取消置顶" else "置顶",
          tint = if (item.pinned) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
          size = 16.dp,
        )
      }
    }
  }
}

@Composable
private fun ManualPickupSheet(
  visible: Boolean,
  onDismiss: () -> Unit,
  onSubmit: (code: String, station: String, zone: String, waybill: String, note: String) -> Unit,
) {
  var code by remember(visible) { mutableStateOf("") }
  var station by remember(visible) { mutableStateOf("") }
  var zone by remember(visible) { mutableStateOf("东苑") }
  var waybill by remember(visible) { mutableStateOf("") }
  var note by remember(visible) { mutableStateOf("") }

  TguMochiSheet(
    visible = visible,
    title = "手动录入取件码",
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Medium,
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      MochiTextField(
        value = code,
        onValueChange = { code = it },
        placeholder = "取件码（如 12-3-4567 / B-13016 / 72365）",
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      MochiTextField(
        value = station,
        onValueChange = { station = it },
        placeholder = "驿站 / 快递柜名称（可选）",
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("东苑", "西苑", "").forEach { z ->
          MochiChip(
            label = z.ifBlank { "其他" },
            selected = zone == z,
            onClick = { zone = z },
          )
        }
      }
      MochiTextField(
        value = waybill,
        onValueChange = { waybill = it },
        placeholder = "运单号（可选）",
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      MochiTextField(
        value = note,
        onValueChange = { note = it },
        placeholder = "备注（如：高数书、衣物）",
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      MochiButton(
        onClick = { onSubmit(code, station, zone, waybill, note) },
        enabled = code.trim().length >= 4,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("保存取件码")
      }
    }
  }
}

@Composable
private fun PasteSmsSheet(
  visible: Boolean,
  onDismiss: () -> Unit,
  onSubmit: (String) -> Unit,
) {
  var rawText by remember(visible) { mutableStateOf("") }
  TguMochiSheet(
    visible = visible,
    title = "粘贴取件短信",
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium),
    initialDetent = MochiSheetDetent.Medium,
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      MochiTextField(
        value = rawText,
        onValueChange = { rawText = it },
        placeholder = "粘贴一条或多条取件通知（支持批量识别）",
        singleLine = false,
        maxLines = 8,
        modifier = Modifier.fillMaxWidth(),
      )
      MochiButton(
        onClick = { onSubmit(rawText) },
        enabled = rawText.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("立即识别")
      }
    }
  }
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
