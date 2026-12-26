package com.togouni.app.ujing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.UjingHubTab
import com.togouni.connector.ujing.UjingRechargeItem
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingOrderRecord
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore
import com.togouni.core.model.UjingShowerUserStatus
import com.togouni.core.model.UjingStoreDeviceSlot
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingWashMode
import com.togouni.core.model.UjingWaterFixCode
import com.togouni.core.model.UjingWaterOrder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

internal const val UNPAID_WASHER_ORDER_AUTO_CANCEL_MS = 5 * 60 * 1000L

@Immutable
data class UjingUnpaidWasherOrder(
  val orderId: String,
  val deviceId: String,
  val deviceLabel: String,
  val workModelId: String,
  val modeName: String,
  val amountFen: Long,
  val durationMinutes: Int,
  val orderInfo: String = "",
  val payUrl: String = "",
  val channel: String = "alipay",
  val createdAtEpochMs: Long = System.currentTimeMillis(),
  val autoCancelAtEpochMs: Long = createdAtEpochMs + UNPAID_WASHER_ORDER_AUTO_CANCEL_MS,
)

@Immutable
data class UjingHubState(
  val isAuthenticated: Boolean = false,
  val maskedPhone: String = "",
  val activeCategory: UjingServiceCategory = UjingServiceCategory.WASHER,
  val activeTab: UjingHubTab = UjingHubTab.WASHER,
  val loading: Boolean = false,
  val errorMessage: String? = null,
  val bleProgressMessage: String? = null,
  // Washer
  val nearStores: List<UjingStoreSummary> = emptyList(),
  val storesLoading: Boolean = false,
  val selectedStoreId: String = "",
  val selectedStoreName: String = "",
  val storeDevices: List<UjingStoreDeviceSlot> = emptyList(),
  val scannedWasher: UjingDevice? = null,
  val washModes: List<UjingWashMode> = emptyList(),
  val pendingOrderId: String? = null,
  val unpaidWasherOrder: UjingUnpaidWasherOrder? = null,
  // Water
  val waterFixCode: UjingWaterFixCode? = null,
  val waterOrders: List<UjingWaterOrder> = emptyList(),
  val scannedWaterCd: String = "",
  val scannedWaterModuleId: String = "",
  val scannedWaterLabel: String = "",
  // Shower
  val showerStores: List<UjingShowerStore> = emptyList(),
  val selectedShowerStoreId: String = "",
  val showerRealtime: UjingShowerStore? = null,
  val showerStatus: UjingShowerUserStatus? = null,
  val showerCode8: String = "",
  // Dryer
  val scannedDryer: UjingDryerScanInfo? = null,
  val pendingDryerOrderId: String? = null,
  val dryerDiagLoading: Boolean = false,
  val dryerDiagReport: String? = null,
  // Unified recent bills across all 4 sub-menus
  val recentOrdersByCategory: Map<UjingServiceCategory, List<UjingOrderRecord>> = emptyMap(),
  val ordersLoadingCategory: UjingServiceCategory? = null,
  // Recharge
  val rechargeDialogOpen: Boolean = false,
  val rechargeLoading: Boolean = false,
  val rechargeItems: List<UjingRechargeItem> = emptyList(),
  val rechargeError: String? = null,
  // Manual QR trigger from portrait scanner
  val manualQrRequestedNonce: Int = 0,
)

internal val UJING_CATEGORY_ORDER: List<UjingServiceCategory> = listOf(
  UjingServiceCategory.WASHER,
  UjingServiceCategory.WATER,
  UjingServiceCategory.SHOWER,
  UjingServiceCategory.DRYER,
)

internal val UJING_HUB_TAB_ORDER: List<UjingHubTab> = listOf(
  UjingHubTab.WASHER,
  UjingHubTab.WATER,
  UjingHubTab.SHOWER,
  UjingHubTab.DRYER,
  UjingHubTab.STATS,
)

@Composable
fun UjingHubSheetContent(
  uiState: UjingHubState,
  balance: UjingBalance?,
  activeSession: UjingActiveSession?,
  savedDevices: List<UjingDevice>,
  trackedMachines: List<TrackedUjingMachine> = emptyList(),
  billHistory: List<UjingBillHistoryItem> = emptyList(),
  externalPagerState: PagerState? = null,
  bottomContentPadding: Dp = 0.dp,
  onSelectCategory: (UjingServiceCategory) -> Unit,
  onSelectTab: ((UjingHubTab) -> Unit)? = null,
  onToggleIdleWatch: (UjingDevice) -> Unit = {},
  onStopTracking: (String) -> Unit = {},
  onSyncBillArchive: () -> Unit = {},
  onProbeWatchesNow: () -> Unit = {},
  onSendCaptcha: (mobile: String) -> Unit,
  onLogin: (mobile: String, captcha: String) -> Unit,
  onRequestCameraScan: () -> Unit,
  onManualQrSubmit: (String) -> Unit,
  onReconnectSavedWasher: (UjingDevice) -> Unit,
  onRefreshCategoryOrders: (UjingServiceCategory) -> Unit,
  onSearchStores: (keyword: String) -> Unit,
  onOpenStorePicker: () -> Unit = {},
  onSelectWasherStore: (UjingStoreSummary) -> Unit,
  onStartWasherPay: (UjingDevice, UjingWashMode, channel: String) -> Unit,
  onStartWasherBle: (UjingDevice, orderId: String) -> Unit,
  onStartWasherCloud: (orderId: String) -> Unit,
  onScheduleLaundryAlert: (UjingActiveSession) -> Unit,
  onClearActiveSession: () -> Unit,
  onCreateWaterOrder: (cd: String, moduleId: String) -> Unit,
  onSaveWaterFixCode: (String) -> Unit,
  onToggleWaterFixCode: (Boolean) -> Unit,
  onSelectShowerStore: (UjingShowerStore) -> Unit,
  onSaveShowerCode: (code6: String, isUpdate: Boolean) -> Unit,
  onActivateShower: (storeId: String, code8: String, hours: Int) -> Unit,
  onCancelShower: (storeId: String, code8: String) -> Unit,
  onSelectDryerSubDevice: (UjingDryerSubDevice) -> Unit,
  developerModeEnabled: Boolean = false,
  onDiagnoseDryerCabinet: (String) -> Unit = {},
  onDismissDryerDiagReport: () -> Unit = {},
  onStartDryerPay: (UjingDryerScanInfo, UjingDryerModel, channel: String) -> Unit,
  onStartDryerBle: (UjingDryerScanInfo, orderId: String) -> Unit,
  onClearPendingOrder: (UjingServiceCategory) -> Unit = {},
  onTogglePinDevice: (String) -> Unit,
  onRenameDevice: (deviceId: String, alias: String) -> Unit,
  onDeleteDevice: (deviceId: String) -> Unit,
  onOpenRecharge: () -> Unit,
  onDismissRecharge: () -> Unit,
  onSubmitRecharge: (UjingRechargeItem) -> Unit,
  onOpenOfficialUjing: (qrCode: String?) -> Unit,
) {
  var mobile by rememberSaveable { mutableStateOf("") }
  var captcha by rememberSaveable { mutableStateOf("") }
  var cooldownSec by rememberSaveable { mutableIntStateOf(0) }
  var manualQr by rememberSaveable { mutableStateOf("") }
  var showManualQrInput by rememberSaveable { mutableStateOf(false) }
  var renamingDevice by remember { mutableStateOf<Pair<String, String>?>(null) }
  var renameDraft by remember { mutableStateOf("") }
  var pendingConfirmAction by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
  var selectedRechargeItemId by remember(uiState.rechargeItems) {
    mutableStateOf(uiState.rechargeItems.firstOrNull()?.itemId.orEmpty())
  }
  var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

  LaunchedEffect(activeSession != null) {
    if (activeSession == null) return@LaunchedEffect
    while (true) {
      nowEpochMs = System.currentTimeMillis()
      delay(15_000L)
    }
  }

  LaunchedEffect(uiState.manualQrRequestedNonce) {
    if (uiState.manualQrRequestedNonce > 0) {
      showManualQrInput = true
    }
  }

  LaunchedEffect(cooldownSec) {
    if (cooldownSec > 0) {
      delay(1_000L)
      cooldownSec--
    }
  }

  val view = LocalView.current
  Column(
    modifier = Modifier.fillMaxSize(),
  ) {
    if (!uiState.isAuthenticated) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        UjingStatusBanners(
          errorMessage = uiState.errorMessage,
          bleProgressMessage = uiState.bleProgressMessage,
        )
        UjingAuthLoginForm(
          mobile = mobile,
          onMobileChange = { mobile = it },
          captcha = captcha,
          onCaptchaChange = { captcha = it },
          cooldownSec = cooldownSec,
          loading = uiState.loading,
          bottomContentPadding = bottomContentPadding,
          onSendCaptcha = {
            cooldownSec = 60
            onSendCaptcha(mobile)
          },
          onLogin = { onLogin(mobile, captcha) },
          onOpenOfficialUjing = { onOpenOfficialUjing(null) },
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        )
      }
    } else {
      val activeTabIndex = UJING_HUB_TAB_ORDER.indexOf(uiState.activeTab).coerceAtLeast(0)
      val internalPagerState = rememberPagerState(
        initialPage = activeTabIndex,
        pageCount = { UJING_HUB_TAB_ORDER.size },
      )
      val categoryPagerState = externalPagerState ?: internalPagerState
      val pagerScope = rememberCoroutineScope()
      var catScrollJob by remember { mutableStateOf<Job?>(null) }
      var lastSyncedTab by remember { mutableStateOf(uiState.activeTab) }

      fun dispatchTabSelected(tab: UjingHubTab) {
        if (onSelectTab != null) {
          onSelectTab(tab)
        } else {
          tab.serviceCategory?.let(onSelectCategory)
        }
      }

      fun navigateToTab(tab: UjingHubTab) {
        val target = UJING_HUB_TAB_ORDER.indexOf(tab)
        if (target < 0) return
        lastSyncedTab = tab
        if (uiState.activeTab != tab) dispatchTabSelected(tab)
        catScrollJob?.cancel()
        catScrollJob = pagerScope.launch {
          categoryPagerState.animateScrollToPage(target, animationSpec = TguMochiMotion.page)
        }
      }

      LaunchedEffect(categoryPagerState) {
        snapshotFlow { categoryPagerState.isScrollInProgress to categoryPagerState.currentPage }
          .distinctUntilChanged()
          .collect { (scrolling, page) ->
            if (!scrolling) {
              val settled = UJING_HUB_TAB_ORDER.getOrNull(page) ?: return@collect
              if (settled != lastSyncedTab) {
                lastSyncedTab = settled
                if (uiState.activeTab != settled) dispatchTabSelected(settled)
              }
            }
          }
      }

      LaunchedEffect(uiState.activeTab) {
        val target = UJING_HUB_TAB_ORDER.indexOf(uiState.activeTab).coerceAtLeast(0)
        if (uiState.activeTab != lastSyncedTab) {
          lastSyncedTab = uiState.activeTab
          if (categoryPagerState.currentPage != target && !categoryPagerState.isScrollInProgress) {
            navigateToTab(uiState.activeTab)
          }
        }
      }

      HorizontalPager(
        state = categoryPagerState,
        beyondViewportPageCount = 0,
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f),
      ) { page ->
        val animatedTab = UJING_HUB_TAB_ORDER[page]
        val supportsScan = animatedTab != UjingHubTab.SHOWER && animatedTab != UjingHubTab.STATS
        Column(
          modifier = Modifier
            .fillMaxSize()
            .verticalScroll(
              state = rememberScrollState(),
              flingBehavior = MochiScrollDefaults.flingBehavior(),
            )
            .padding(horizontal = 16.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Spacer(modifier = Modifier.height(2.dp))
          UjingHeroStage(
            tab = animatedTab,
            balance = balance,
            activeSession = activeSession,
            nowEpochMs = nowEpochMs,
            loading = uiState.loading,
            rechargeLoading = uiState.rechargeLoading,
            showManualQrInput = showManualQrInput,
            onRequestCameraScan = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onRequestCameraScan()
            },
            onToggleManualQr = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              showManualQrInput = !showManualQrInput
            },
            onOpenRecharge = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onOpenRecharge()
            },
            onSyncBillArchive = onSyncBillArchive,
          )

          UjingStatusBanners(
            errorMessage = uiState.errorMessage,
            bleProgressMessage = uiState.bleProgressMessage,
          )

          TguMochiExpandable(
            visible = supportsScan && showManualQrInput,
            label = "ujing_manual_qr_input",
          ) {
            TguMochiListCard(showDividers = false) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                MochiTextField(
                  value = manualQr,
                  onValueChange = { manualQr = it },
                  placeholder = "粘贴 U 净二维码链接或设备码",
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
                MochiButton(
                  onClick = {
                    if (manualQr.isNotBlank()) {
                      onManualQrSubmit(manualQr.trim())
                      manualQr = ""
                      showManualQrInput = false
                    }
                  },
                  enabled = manualQr.isNotBlank() && !uiState.loading,
                  style = MochiButtonStyle.Tonal,
                ) {
                  Text("识别", maxLines = 1, softWrap = false)
                }
              }
            }
          }

          if (activeSession != null && animatedTab != UjingHubTab.STATS) {
            val remain = activeSession.remainingMinutesAt(nowEpochMs)
            TguMochiListSection(header = "运行中进程") {
              TguMochiListRow(
                title = "${activeSession.deviceLabel} · ${activeSession.modeName}",
                subtitle = if (remain > 0) "预计还剩 $remain 分钟完成" else "已到预计完成时间，请及时取走",
                leading = {
                  TguIcon(
                    name = TguIconNames.TIMER,
                    contentDescription = null,
                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                    size = 20.dp,
                  )
                },
                leadingStyle = MochiListLeadingStyle.Symbol,
                status = {
                  TguMochiStatusChip(
                    text = if (remain > 0) "剩 $remain 分" else "待取走",
                    tone = if (remain > 0) TguMochiTone.PRIMARY else TguMochiTone.WARNING,
                  )
                },
                trailing = {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    MochiIconButton(
                      onClick = { onScheduleLaundryAlert(activeSession) },
                      size = MochiButtonDefaults.IconSizeSmall,
                      style = MochiButtonStyle.Text,
                    ) {
                      TguIcon(name = TguIconNames.BELL, contentDescription = "开启完成提醒", size = 18.dp)
                    }
                    MochiButton(
                      onClick = onClearActiveSession,
                      style = MochiButtonStyle.Text,
                    ) {
                      Text("结束", maxLines = 1, softWrap = false)
                    }
                  }
                },
              )
            }
          }

          when (animatedTab) {
            UjingHubTab.WASHER -> UjingWasherPageContent(
              uiState = uiState,
              savedDevices = savedDevices,
              trackedMachines = trackedMachines,
              onToggleIdleWatch = onToggleIdleWatch,
              onReconnectSavedWasher = onReconnectSavedWasher,
              onRefreshCategoryOrders = onRefreshCategoryOrders,
              onSearchStores = onSearchStores,
              onOpenStorePicker = onOpenStorePicker,
              onSelectWasherStore = onSelectWasherStore,
              onStartWasherPay = onStartWasherPay,
              onStartWasherBle = onStartWasherBle,
              onStartWasherCloud = onStartWasherCloud,
              onClearPendingOrder = onClearPendingOrder,
              onTogglePinDevice = onTogglePinDevice,
              onRequestRename = { id, label ->
                renameDraft = label
                renamingDevice = id to label
              },
              onRequestConfirm = { title, message, action ->
                pendingConfirmAction = Triple(title, message, action)
              },
              onDeleteDevice = onDeleteDevice,
            )
            UjingHubTab.WATER -> UjingWaterPageContent(
              uiState = uiState,
              savedDevices = savedDevices,
              onManualQrSubmit = onManualQrSubmit,
              onRefreshCategoryOrders = onRefreshCategoryOrders,
              onCreateWaterOrder = onCreateWaterOrder,
              onSaveWaterFixCode = onSaveWaterFixCode,
              onToggleWaterFixCode = onToggleWaterFixCode,
              onTogglePinDevice = onTogglePinDevice,
              onRequestRename = { id, label ->
                renameDraft = label
                renamingDevice = id to label
              },
              onRequestConfirm = { title, message, action ->
                pendingConfirmAction = Triple(title, message, action)
              },
              onDeleteDevice = onDeleteDevice,
            )
            UjingHubTab.SHOWER -> UjingShowerPageContent(
              uiState = uiState,
              onSelectShowerStore = onSelectShowerStore,
              onSaveShowerCode = onSaveShowerCode,
              onActivateShower = onActivateShower,
              onCancelShower = onCancelShower,
              onRefreshCategoryOrders = onRefreshCategoryOrders,
              onRequestConfirm = { title, message, action ->
                pendingConfirmAction = Triple(title, message, action)
              },
            )
            UjingHubTab.DRYER -> UjingDryerPageContent(
              uiState = uiState,
              savedDevices = savedDevices,
              developerModeEnabled = developerModeEnabled,
              onManualQrSubmit = onManualQrSubmit,
              onSelectDryerSubDevice = onSelectDryerSubDevice,
              onDiagnoseDryerCabinet = onDiagnoseDryerCabinet,
              onDismissDryerDiagReport = onDismissDryerDiagReport,
              onStartDryerPay = onStartDryerPay,
              onStartDryerBle = onStartDryerBle,
              onClearPendingOrder = onClearPendingOrder,
              onRefreshCategoryOrders = onRefreshCategoryOrders,
              onTogglePinDevice = onTogglePinDevice,
              onRequestRename = { id, label ->
                renameDraft = label
                renamingDevice = id to label
              },
              onRequestConfirm = { title, message, action ->
                pendingConfirmAction = Triple(title, message, action)
              },
              onDeleteDevice = onDeleteDevice,
            )
            UjingHubTab.STATS -> UjingStatsAndTrackingPageContent(
              activeSession = activeSession,
              trackedMachines = trackedMachines,
              billHistory = billHistory,
              loading = uiState.loading,
              onStopTracking = onStopTracking,
              onClearActiveSession = onClearActiveSession,
              onScheduleLaundryAlert = onScheduleLaundryAlert,
              onProbeWatchesNow = onProbeWatchesNow,
              onSyncBillArchive = onSyncBillArchive,
            )
          }

          if (bottomContentPadding > 0.dp) {
            Spacer(modifier = Modifier.height(bottomContentPadding))
          }
        }
      }
    }
  }

  UjingDialogsHost(
    uiState = uiState,
    balance = balance,
    pendingConfirmAction = pendingConfirmAction,
    onDismissConfirm = { pendingConfirmAction = null },
    renamingDevice = renamingDevice,
    renameDraft = renameDraft,
    onRenameDraftChange = { renameDraft = it },
    onDismissRename = { renamingDevice = null },
    onConfirmRename = { devId, trimmed ->
      onRenameDevice(devId, trimmed)
      renamingDevice = null
    },
    selectedRechargeItemId = selectedRechargeItemId,
    onSelectRechargeItem = { selectedRechargeItemId = it },
    onOpenRecharge = onOpenRecharge,
    onDismissRecharge = onDismissRecharge,
    onSubmitRecharge = onSubmitRecharge,
  )
}

@Composable
private fun UjingHeroStage(
  tab: UjingHubTab,
  balance: UjingBalance?,
  activeSession: UjingActiveSession?,
  nowEpochMs: Long,
  loading: Boolean,
  rechargeLoading: Boolean,
  showManualQrInput: Boolean,
  onRequestCameraScan: () -> Unit,
  onToggleManualQr: () -> Unit,
  onOpenRecharge: () -> Unit,
  onSyncBillArchive: () -> Unit,
) {
  val balanceText = when {
    balance != null -> balance.totalBalance.formatYuan()
    loading -> "同步中…"
    else -> "¥ --.--"
  }
  val balanceMeta = if (balance != null && balance.giftBalanceFen > 0L) {
    "充值 ${MoneyFen(balance.rechargeBalanceFen).formatYuan()} · 赠送 ${MoneyFen(balance.giftBalanceFen).formatYuan()}"
  } else {
    "洗烘 · 饮水 · 洗浴通用"
  }

  val remainMin = activeSession?.remainingMinutesAt(nowEpochMs) ?: 0
  val sessionProgress = activeSession?.let { s ->
    val totalMs = (s.expectedEndEpochMs - s.startedAtEpochMs).coerceAtLeast(60_000L)
    val elapsedMs = (nowEpochMs - s.startedAtEpochMs).coerceIn(0L, totalMs)
    (elapsedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
  }

  val eyebrow: String
  val eyebrowTone: TguMochiTone
  val headline: String
  val subtitle: String
  val meta: String?
  val progress: Float?

  if (activeSession != null) {
    eyebrow = if (remainMin > 0) "运行中" else "待取走"
    eyebrowTone = if (remainMin > 0) TguMochiTone.PRIMARY else TguMochiTone.WARNING
    headline = if (remainMin > 0) "剩 $remainMin 分钟" else "已到时间"
    subtitle = "${activeSession.deviceLabel} · ${activeSession.modeName}"
    meta = "小票余额 $balanceText"
    progress = sessionProgress
  } else {
    eyebrow = "小票余额"
    eyebrowTone = TguMochiTone.NEUTRAL
    headline = balanceText
    subtitle = balanceMeta
    meta = null
    progress = null
  }

  TguMochiHeroStage(
    eyebrow = eyebrow,
    eyebrowTone = eyebrowTone,
    headline = headline,
    subtitle = subtitle,
    meta = meta,
    progress = progress,
    actions = {
      when (tab) {
        UjingHubTab.WASHER, UjingHubTab.WATER, UjingHubTab.DRYER -> {
          MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
            MochiButton(
              onClick = onRequestCameraScan,
              modifier = Modifier.weight(1.25f),
            ) {
              Text(
                text = when (tab) {
                  UjingHubTab.WATER -> "扫饮水码"
                  UjingHubTab.DRYER -> "扫吹风码"
                  else -> "扫洗衣码"
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
              )
            }
            MochiButton(
              onClick = onToggleManualQr,
              style = MochiButtonStyle.Tonal,
              modifier = Modifier.weight(0.95f),
            ) {
              Text(
                text = if (showManualQrInput) "收起" else "输设备码",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
              )
            }
            MochiButton(
              onClick = onOpenRecharge,
              enabled = !loading && !rechargeLoading,
              style = MochiButtonStyle.Tonal,
              modifier = Modifier.weight(0.8f),
            ) {
              Text(
                text = "充值",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
        UjingHubTab.SHOWER -> {
          MochiButton(
            onClick = onOpenRecharge,
            enabled = !loading && !rechargeLoading,
            style = MochiButtonStyle.Tonal,
          ) {
            Text("小票余额充值", maxLines = 1, softWrap = false)
          }
        }
        UjingHubTab.STATS -> {
          MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
            MochiButton(
              onClick = onSyncBillArchive,
              enabled = !loading,
              modifier = Modifier.weight(1f),
            ) {
              Text(if (loading) "同步中…" else "同步账单", maxLines = 1, softWrap = false)
            }
            MochiButton(
              onClick = onOpenRecharge,
              enabled = !loading && !rechargeLoading,
              style = MochiButtonStyle.Tonal,
              modifier = Modifier.weight(1f),
            ) {
              Text("小票充值", maxLines = 1, softWrap = false)
            }
          }
        }
      }
    },
  )
}

@Composable
private fun UjingStatusBanners(
  errorMessage: String?,
  bleProgressMessage: String?,
) {
  if (!errorMessage.isNullOrBlank()) {
    MochiSurface(
      shape = MochiRoundedRectangle(14.dp),
      color = MochiTheme.colorScheme.errorContainer,
      contentColor = MochiTheme.colorScheme.onErrorContainer,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text(
        text = errorMessage,
        style = MochiTheme.textStyles.bodySmall,
        color = MochiTheme.colorScheme.onErrorContainer,
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 10.dp),
      )
    }
  }

  if (!bleProgressMessage.isNullOrBlank()) {
    MochiSurface(
      shape = MochiRoundedRectangle(14.dp),
      color = MochiTheme.colorScheme.primaryContainer,
      contentColor = MochiTheme.colorScheme.onPrimaryContainer,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TguIcon(
          name = TguIconNames.BLUETOOTH,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onPrimaryContainer,
          size = 18.dp,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = bleProgressMessage,
          style = MochiTheme.textStyles.bodySmall,
          color = MochiTheme.colorScheme.onPrimaryContainer,
        )
      }
    }
  }
}
