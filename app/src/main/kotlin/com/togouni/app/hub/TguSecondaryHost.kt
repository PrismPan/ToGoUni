package com.togouni.app.hub

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AssignmentTurnedIn
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.togouni.app.card.CampusCardSheetContent
import com.togouni.app.chaoxing.ChaoxingHubSheetContent
import com.togouni.app.chaoxing.ChaoxingSubPageHeader
import com.togouni.app.parcel.ParcelHubContent
import com.togouni.app.parcel.ParcelIdentityLauncher
import com.togouni.app.parcel.ParcelIdentitySlot
import com.togouni.app.parcel.ParcelSilentSyncDiagDialog
import com.togouni.app.timetable.JwxsSecondaryContent
import com.togouni.app.ujing.UJING_HUB_TAB_ORDER
import com.togouni.app.ujing.UjingHubSheetContent
import com.togouni.core.designsystem.components.GlassSubTab
import com.togouni.core.designsystem.components.TguSecondaryScaffold
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.model.CampusConnectorId
import kotlinx.coroutines.launch

/**
 * In-window full-screen secondary page host launched from [CampusHubTab].
 * Keeps [TguAppShell] lean while providing unified PredictiveBack, [FloatingSubTabBar],
 * top-bar overflow menus, and non-occluded bottom clearance across all campus services.
 */
@Composable
internal fun TguSecondaryHost(
  state: TguHubUiState,
  hasOpenModalSheet: Boolean,
  navActions: TguNavAndPrefsActions,
  jwxsActions: TguJwxsActions,
  cardActions: TguCardAndPayActions,
  ujingActions: TguUjingActions,
  chaoxingActions: TguChaoxingActions,
  parcelActions: TguParcelActions,
  onJumpToTimetable: () -> Unit,
) {
  val tier = LocalTguPerformanceTier.current
  var lastRenderedService by remember { mutableStateOf(state.activeSecondaryService) }
  LaunchedEffect(state.activeSecondaryService) {
    if (state.activeSecondaryService != null) {
      lastRenderedService = state.activeSecondaryService
    }
  }

  AnimatedVisibility(
    visible = state.activeSecondaryService != null,
    enter = TguMotion.secondaryEnter(tier),
    exit = TguMotion.secondaryExit(tier),
  ) {
    val activeService = state.activeSecondaryService ?: lastRenderedService ?: return@AnimatedVisibility
    val bannerMessage = if (hasOpenModalSheet) null else state.statusBanner
    val backEnabled = !state.isPayCodeOpen
    val isDismissing = state.activeSecondaryService == null

    when (activeService) {
      CampusConnectorId.WXYKT -> WxyktSecondaryScreen(
        state = state,
        backEnabled = backEnabled,
        isDismissing = isDismissing,
        statusBanner = bannerMessage,
        onDismissBanner = navActions.onDismissBanner,
        onNavigateBack = navActions.onDismissSecondaryService,
        cardActions = cardActions,
      )
      CampusConnectorId.UJING -> UjingSecondaryScreen(
        state = state,
        backEnabled = backEnabled,
        isDismissing = isDismissing,
        statusBanner = bannerMessage,
        onDismissBanner = navActions.onDismissBanner,
        onNavigateBack = navActions.onDismissSecondaryService,
        ujingActions = ujingActions,
      )
      CampusConnectorId.CHAOXING -> ChaoxingSecondaryScreen(
        state = state,
        backEnabled = backEnabled,
        isDismissing = isDismissing,
        statusBanner = bannerMessage,
        onDismissBanner = navActions.onDismissBanner,
        onNavigateBack = navActions.onDismissSecondaryService,
        chaoxingActions = chaoxingActions,
      )
      CampusConnectorId.JWXS -> JwxsSecondaryScreen(
        state = state,
        backEnabled = backEnabled,
        isDismissing = isDismissing,
        statusBanner = bannerMessage,
        onDismissBanner = navActions.onDismissBanner,
        onNavigateBack = navActions.onDismissSecondaryService,
        jwxsActions = jwxsActions,
        onJumpToTimetable = onJumpToTimetable,
        onOpenChaoxingUrl = chaoxingActions.onOpenOfficialChaoxing,
      )
      CampusConnectorId.PARCEL -> ParcelSecondaryScreen(
        state = state,
        backEnabled = backEnabled,
        isDismissing = isDismissing,
        statusBanner = bannerMessage,
        onDismissBanner = navActions.onDismissBanner,
        onNavigateBack = navActions.onDismissSecondaryService,
        onShowBanner = navActions.onShowBanner,
        parcelActions = parcelActions,
      )
    }
  }
}

@Composable
private fun WxyktSecondaryScreen(
  state: TguHubUiState,
  backEnabled: Boolean,
  isDismissing: Boolean,
  statusBanner: String?,
  onDismissBanner: () -> Unit,
  onNavigateBack: () -> Unit,
  cardActions: TguCardAndPayActions,
) {
  val pagerState = rememberPagerState(
    initialPage = state.campusCardLastSection.coerceIn(0, 2),
    pageCount = { 3 },
  )
  val scope = rememberCoroutineScope()
  var forceShowLogin by remember { mutableStateOf(false) }
  var showOverflowMenu by remember { mutableStateOf(false) }

  val subTabs = remember(state.transactions.size) {
    listOf(
      GlassSubTab("electricity", "宿舍电费", Icons.Rounded.Bolt),
      GlassSubTab("turnover", "消费流水", Icons.AutoMirrored.Rounded.ReceiptLong, badgeCount = state.transactions.size),
      GlassSubTab("more", "更多业务", Icons.Rounded.CreditCard),
    )
  }

  TguSecondaryScaffold(
    title = "校园一卡通",
    subtitle = if (state.isWxyktAuthenticated) {
      state.wallet?.totalAssets?.formatYuan()?.let { "总余额 $it" } ?: "电费 · 消费流水 · 离线校园码"
    } else {
      "绑定天工大一卡通"
    },
    onNavigateBack = onNavigateBack,
    backEnabled = backEnabled,
    isDismissing = isDismissing,
    subTabs = subTabs,
    selectedSubTabIndex = pagerState.targetPage.coerceIn(0, 2),
    onSelectSubTab = { idx ->
      cardActions.onSelectCampusCardSection(idx)
      scope.launch {
        pagerState.animateScrollToPage(idx, animationSpec = tween(200, easing = FastOutSlowInEasing))
      }
    },
    showSubTabBar = state.isWxyktAuthenticated && !forceShowLogin,
    statusBanner = statusBanner,
    onDismissBanner = onDismissBanner,
    trailingActions = {
      if (state.isWxyktAuthenticated) {
        IconButton(onClick = cardActions.onRefreshWxykt, enabled = !state.wxyktLoading) {
          if (state.wxyktLoading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Rounded.Refresh, contentDescription = "刷新一卡通")
          }
        }
        Box {
          IconButton(onClick = { showOverflowMenu = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "更多一卡通操作")
          }
          DropdownMenu(
            expanded = showOverflowMenu,
            onDismissRequest = { showOverflowMenu = false },
          ) {
            DropdownMenuItem(
              text = { Text("极速付款码") },
              leadingIcon = { Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp)) },
              onClick = {
                showOverflowMenu = false
                cardActions.onOpenPayCode()
              },
            )
            DropdownMenuItem(
              text = { Text("校园身份码") },
              leadingIcon = { Icon(Icons.Rounded.Badge, contentDescription = null, modifier = Modifier.size(18.dp)) },
              onClick = {
                showOverflowMenu = false
                cardActions.onOpenAuthCode()
              },
            )
            DropdownMenuItem(
              text = { Text(if (forceShowLogin) "返回一卡通主页" else "切换一卡通账号") },
              leadingIcon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp)) },
              onClick = {
                showOverflowMenu = false
                forceShowLogin = !forceShowLogin
              },
            )
          }
        }
      }
    },
  ) { bottomClearance ->
    CampusCardSheetContent(
      initialAccount = state.savedWxyktAccountId.ifBlank { state.savedJwxsStudentId },
      initialSection = state.campusCardLastSection,
      onSectionChanged = cardActions.onSelectCampusCardSection,
      isSecondaryHost = true,
      externalPagerState = pagerState,
      forceShowLoginOverride = forceShowLogin,
      onForceShowLoginChange = { forceShowLogin = it },
      bottomContentPadding = bottomClearance,
      isAuthenticated = state.isWxyktAuthenticated,
      wallet = state.wallet,
      transactions = state.transactions,
      monthlyStats = state.monthlyStats,
      monthlyHistory = state.wxyktMonthlyHistory,
      savedElectricity = state.savedElectricity,
      electricitySnapshots = state.electricitySnapshots,
      electricityPicker = state.electricityPicker,
      electricityPayFlow = state.electricityPayFlow,
      isBiometricCardPinEnabled = state.isBiometricCardPinEnabled,
      isLoading = state.wxyktLoading,
      errorMessage = state.wxyktError,
      onLogin = cardActions.onSubmitWxyktLogin,
      onRefresh = cardActions.onRefreshWxykt,
      onLoadMonthlyHistory = cardActions.onLoadWxyktMonthlyHistory,
      onClearMonthlyHistory = cardActions.onClearWxyktMonthlyHistory,
      // In-window PayCodeOverlay renders above TguSecondaryScaffold; do NOT dismiss secondary screen.
      onOpenPayCode = cardActions.onOpenPayCode,
      onOpenAuthCode = cardActions.onOpenAuthCode,
      onStartElectricityPicker = cardActions.onStartElectricityPicker,
      onCancelElectricityPicker = cardActions.onCancelElectricityPicker,
      onSelectElectricityOption = cardActions.onSelectElectricityOption,
      onSubmitElectricityManualInput = cardActions.onSubmitElectricityManualInput,
      onRewindElectricityLevel = cardActions.onRewindElectricityLevel,
      onRefreshElectricity = cardActions.onRefreshElectricity,
      onRechargeElectricity = cardActions.onRechargeElectricity,
      onStartQuickAlipayBridge = cardActions.onStartQuickAlipayBridge,
      onStartDirectCardElectricityPay = cardActions.onStartDirectCardElectricityPay,
      onCheckAlipayBridgeArrival = cardActions.onCheckAlipayBridgeArrival,
      onUpdateReadyPayAmount = cardActions.onUpdateReadyPayAmount,
      onConsumeBiometricPromptPending = cardActions.onConsumeBiometricPromptPending,
      onSubmitBiometricElectricityPay = cardActions.onSubmitBiometricElectricityPay,
      onReportBiometricElectricityPayError = cardActions.onReportBiometricElectricityPayError,
      onDisableBiometricCardPin = cardActions.onDisableBiometricCardPin,
      onSubmitNativeElectricityPin = cardActions.onSubmitNativeElectricityPin,
      onCancelElectricityPayFlow = cardActions.onCancelElectricityPayFlow,
      onOpenAlipayCardRecharge = cardActions.onOpenAlipayCardRecharge,
      isElectricityRechargePreparing = state.isElectricityRechargePreparing,
      isElectricityDiagRunning = state.isElectricityDiagRunning,
      electricityDiagReport = state.electricityDiagReport,
      developerModeEnabled = state.developerModeEnabled,
      onDiagnoseElectricityCardPay = cardActions.onDiagnoseElectricityCardPay,
      onDismissElectricityDiagReport = cardActions.onDismissElectricityDiagReport,
      onOpenWeChatElectricity = cardActions.onOpenWeChatElectricity,
      onOpenWebPortal = cardActions.onOpenWebPortal,
    )
  }
}

@Composable
private fun JwxsSecondaryScreen(
  state: TguHubUiState,
  backEnabled: Boolean,
  isDismissing: Boolean,
  statusBanner: String?,
  onDismissBanner: () -> Unit,
  onNavigateBack: () -> Unit,
  jwxsActions: TguJwxsActions,
  onJumpToTimetable: () -> Unit,
  onOpenChaoxingUrl: (String?) -> Unit,
) {
  val pagerState = rememberPagerState(
    initialPage = state.jwxsLastSection.coerceIn(0, 3),
    pageCount = { 4 },
  )
  val scope = rememberCoroutineScope()
  var showOverflowMenu by remember { mutableStateOf(false) }

  val hasJwxsData = state.courses.isNotEmpty() ||
    state.jwxsAcademic.grades.isNotEmpty() ||
    state.savedJwxsExams.isNotEmpty() ||
    state.jwxsSavedCookieHeader.isNotBlank()

  val upcomingJwxsExamCount = remember(state.savedJwxsExams) {
    com.togouni.app.timetable.buildJwxsExamPartitions(state.savedJwxsExams).upcoming.size
  }

  val subTabs = remember(state.jwxsAcademic.grades.size, upcomingJwxsExamCount) {
    listOf(
      GlassSubTab("overview", "概览", Icons.Rounded.Dashboard, badgeCount = upcomingJwxsExamCount),
      GlassSubTab("grades", "成绩", Icons.Rounded.AutoGraph, badgeCount = state.jwxsAcademic.grades.size),
      GlassSubTab("plan", "方案", Icons.Rounded.School),
      GlassSubTab("rooms", "教室", Icons.Rounded.MeetingRoom),
    )
  }

  TguSecondaryScaffold(
    title = "教务系统",
    subtitle = state.termCode.ifBlank { "天津工业大学教务系统" },
    onNavigateBack = onNavigateBack,
    backEnabled = backEnabled,
    isDismissing = isDismissing,
    subTabs = subTabs,
    selectedSubTabIndex = pagerState.targetPage.coerceIn(0, 3),
    onSelectSubTab = { idx ->
      jwxsActions.onSelectJwxsSection(idx)
      scope.launch {
        pagerState.animateScrollToPage(idx, animationSpec = tween(200, easing = FastOutSlowInEasing))
      }
    },
    showSubTabBar = hasJwxsData,
    statusBanner = statusBanner,
    onDismissBanner = onDismissBanner,
    trailingActions = {
      IconButton(
        onClick = jwxsActions.onTriggerJwxsSync,
        enabled = !state.jwxsLoading && !state.jwxsAcademic.expansionLoading,
      ) {
        if (state.jwxsLoading || state.jwxsAcademic.expansionLoading) {
          CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
          Icon(Icons.Rounded.Refresh, contentDescription = "同步教务")
        }
      }
      Box {
        IconButton(onClick = { showOverflowMenu = true }) {
          Icon(Icons.Rounded.MoreVert, contentDescription = "更多教务操作")
        }
        DropdownMenu(
          expanded = showOverflowMenu,
          onDismissRequest = { showOverflowMenu = false },
        ) {
          DropdownMenuItem(
            text = { Text("同步成绩与培养方案") },
            leadingIcon = { Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp)) },
            enabled = !state.jwxsAcademic.expansionLoading,
            onClick = {
              showOverflowMenu = false
              jwxsActions.onSyncJwxsAcademicExpansion()
            },
          )
          if (state.jwxsRememberCredentials) {
            DropdownMenuItem(
              text = { Text("清除本机记住的教务密码") },
              leadingIcon = { Icon(Icons.Rounded.KeyOff, contentDescription = null, modifier = Modifier.size(18.dp)) },
              onClick = {
                showOverflowMenu = false
                jwxsActions.onToggleJwxsRememberCredentials(false)
              },
            )
          }
          if (state.developerModeEnabled) {
            DropdownMenuItem(
              text = { Text(if (state.jwxsAcademic.diagLoading) "正在检测教务连接…" else "教务数据连接检测") },
              leadingIcon = { Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp)) },
              enabled = !state.jwxsAcademic.diagLoading,
              onClick = {
                showOverflowMenu = false
                jwxsActions.onDiagnoseJwxsAcademic()
              },
            )
          }
        }
      }
    },
  ) { bottomClearance ->
    JwxsSecondaryContent(
      state = state,
      pagerState = pagerState,
      bottomContentPadding = bottomClearance,
      jwxsActions = jwxsActions,
      onJumpToTimetable = onJumpToTimetable,
      onOpenChaoxingUrl = onOpenChaoxingUrl,
    )
  }
}

@Composable
private fun UjingSecondaryScreen(
  state: TguHubUiState,
  backEnabled: Boolean,
  isDismissing: Boolean,
  statusBanner: String?,
  onDismissBanner: () -> Unit,
  onNavigateBack: () -> Unit,
  ujingActions: TguUjingActions,
) {
  val initialIdx = UJING_HUB_TAB_ORDER.indexOf(state.ujingHub.activeTab).coerceAtLeast(0)
  val pagerState = rememberPagerState(
    initialPage = initialIdx,
    pageCount = { UJING_HUB_TAB_ORDER.size },
  )
  val scope = rememberCoroutineScope()
  var showOverflowMenu by remember { mutableStateOf(false) }
  var showLogoutConfirm by remember { mutableStateOf(false) }

  val activeTrackingCount = remember(state.ujingTrackedMachines, state.activeUjingSession) {
    val tracked = state.ujingTrackedMachines.count { it.active }
    if (tracked > 0) tracked else if (state.activeUjingSession != null) 1 else 0
  }
  val subTabs = remember(activeTrackingCount) {
    listOf(
      GlassSubTab("washer", "洗烘", Icons.Rounded.LocalLaundryService),
      GlassSubTab("water", "饮水", Icons.Rounded.WaterDrop),
      GlassSubTab("shower", "洗浴", Icons.Rounded.Shower),
      GlassSubTab("dryer", "吹风", Icons.Rounded.Air),
      GlassSubTab("stats", "统计", Icons.Rounded.BarChart, badgeCount = activeTrackingCount),
    )
  }

  TguSecondaryScaffold(
    title = "U 净校园生活",
    subtitle = if (state.ujingHub.isAuthenticated) {
      state.ujingHub.maskedPhone.ifBlank { "洗烘 · 饮水 · 洗浴 · 吹风 · 统计" }
    } else {
      "洗衣房雷达 · 饮水 · 洗浴 · 吹风"
    },
    onNavigateBack = onNavigateBack,
    backEnabled = backEnabled,
    isDismissing = isDismissing,
    subTabs = subTabs,
    selectedSubTabIndex = pagerState.targetPage.coerceIn(0, UJING_HUB_TAB_ORDER.lastIndex),
    onSelectSubTab = { idx ->
      val targetTab = UJING_HUB_TAB_ORDER.getOrNull(idx) ?: return@TguSecondaryScaffold
      ujingActions.onSelectUjingTab(targetTab)
      scope.launch {
        pagerState.animateScrollToPage(idx, animationSpec = tween(200, easing = FastOutSlowInEasing))
      }
    },
    showSubTabBar = state.ujingHub.isAuthenticated,
    statusBanner = statusBanner,
    onDismissBanner = onDismissBanner,
    trailingActions = {
      if (state.ujingHub.isAuthenticated) {
        IconButton(onClick = ujingActions.onRefreshUjing, enabled = !state.ujingHub.loading) {
          if (state.ujingHub.loading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Rounded.Refresh, contentDescription = "刷新 U 净")
          }
        }
      }
      Box {
        IconButton(onClick = { showOverflowMenu = true }) {
          Icon(Icons.Rounded.MoreVert, contentDescription = "更多 U 净操作")
        }
        DropdownMenu(
          expanded = showOverflowMenu,
          onDismissRequest = { showOverflowMenu = false },
        ) {
          DropdownMenuItem(
            text = { Text("打开官方 U 净 App / 小程序") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
              showOverflowMenu = false
              ujingActions.onOpenOfficialUjing(state.ujingHub.scannedWasher?.qrCode)
            },
          )
          if (state.ujingHub.isAuthenticated) {
            DropdownMenuItem(
              text = { Text("退出 U 净账号") },
              leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp)) },
              onClick = {
                showOverflowMenu = false
                showLogoutConfirm = true
              },
            )
          }
        }
      }
    },
  ) { bottomClearance ->
    UjingHubSheetContent(
      uiState = state.ujingHub,
      balance = state.ujingBalance,
      activeSession = state.activeUjingSession,
      savedDevices = state.ujingDevices,
      trackedMachines = state.ujingTrackedMachines,
      billHistory = state.ujingBillHistory,
      isSecondaryHost = true,
      externalPagerState = pagerState,
      bottomContentPadding = bottomClearance,
      onSelectCategory = ujingActions.onSelectUjingCategory,
      onSelectTab = ujingActions.onSelectUjingTab,
      onToggleIdleWatch = ujingActions.onToggleUjingIdleWatch,
      onStopTracking = ujingActions.onStopUjingTracking,
      onSyncBillArchive = ujingActions.onSyncUjingBillArchive,
      onProbeWatchesNow = ujingActions.onProbeUjingWatchesNow,
      onSendCaptcha = ujingActions.onSendUjingCaptcha,
      onLogin = ujingActions.onLoginUjing,
      onLogout = ujingActions.onLogoutUjing,
      onRefreshCurrentTab = ujingActions.onRefreshUjing,
      onRequestCameraScan = ujingActions.onRequestUjingCameraScan,
      onManualQrSubmit = ujingActions.onManualUjingQrSubmit,
      onReconnectSavedWasher = ujingActions.onReconnectSavedWasher,
      onRefreshCategoryOrders = ujingActions.onRefreshUjingCategoryOrders,
      onSearchStores = ujingActions.onSearchUjingStores,
      onOpenStorePicker = ujingActions.onOpenUjingStorePicker,
      onSelectWasherStore = ujingActions.onSelectUjingStore,
      onStartWasherPay = ujingActions.onStartUjingWasherPay,
      onStartWasherBle = ujingActions.onStartUjingWasherBle,
      onStartWasherCloud = ujingActions.onStartUjingWasherCloud,
      onScheduleLaundryAlert = ujingActions.onScheduleLaundryAlert,
      onClearActiveSession = ujingActions.onClearActiveUjingSession,
      onCreateWaterOrder = ujingActions.onCreateWaterOrder,
      onSaveWaterFixCode = ujingActions.onSaveWaterFixCode,
      onToggleWaterFixCode = ujingActions.onToggleWaterFixCode,
      onSelectShowerStore = ujingActions.onSelectShowerStore,
      onSaveShowerCode = ujingActions.onSaveShowerCode,
      onActivateShower = ujingActions.onActivateShower,
      onCancelShower = ujingActions.onCancelShower,
      onSelectDryerSubDevice = ujingActions.onSelectDryerSubDevice,
      developerModeEnabled = state.developerModeEnabled,
      onDiagnoseDryerCabinet = ujingActions.onDiagnoseDryerCabinet,
      onDismissDryerDiagReport = ujingActions.onDismissDryerDiagReport,
      onStartDryerPay = ujingActions.onStartUjingDryerPay,
      onStartDryerBle = ujingActions.onStartUjingDryerBle,
      onClearPendingOrder = ujingActions.onClearPendingUjingOrder,
      onTogglePinDevice = ujingActions.onTogglePinUjingDevice,
      onRenameDevice = ujingActions.onRenameUjingDevice,
      onDeleteDevice = ujingActions.onDeleteUjingDevice,
      onOpenRecharge = ujingActions.onOpenUjingRecharge,
      onDismissRecharge = ujingActions.onDismissUjingRecharge,
      onSubmitRecharge = ujingActions.onSubmitUjingRecharge,
      onOpenOfficialUjing = ujingActions.onOpenOfficialUjing,
    )
  }

  if (showLogoutConfirm) {
    AlertDialog(
      onDismissRequest = { showLogoutConfirm = false },
      title = { Text("确认退出 U 净") },
      text = { Text("退出后将清除本机 U 净登录状态，下次使用需重新验证手机号，确定退出吗？") },
      confirmButton = {
        Button(
          onClick = {
            showLogoutConfirm = false
            ujingActions.onLogoutUjing()
          },
        ) {
          Text("确认退出")
        }
      },
      dismissButton = {
        TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
      },
    )
  }
}

@Composable
private fun ChaoxingSecondaryScreen(
  state: TguHubUiState,
  backEnabled: Boolean,
  isDismissing: Boolean,
  statusBanner: String?,
  onDismissBanner: () -> Unit,
  onNavigateBack: () -> Unit,
  chaoxingActions: TguChaoxingActions,
) {
  val pagerState = rememberPagerState(
    initialPage = state.chaoxingLastSection.coerceIn(0, 3),
    pageCount = { 4 },
  )
  val scope = rememberCoroutineScope()
  var showOverflowMenu by remember { mutableStateOf(false) }
  var showLogoutConfirm by remember { mutableStateOf(false) }
  var activeSubPage by remember { mutableStateOf<ChaoxingSubPageHeader?>(null) }

  val pendingCount = remember(state.chaoxingTodos) { state.chaoxingTodos.count { it.isPending } }
  val activeReserveCount = remember(state.chaoxingExpansion.libraryReservations) {
    state.chaoxingExpansion.libraryReservations.count { it.isActive }
  }
  val signInBadgeCount = remember(state.chaoxingExpansion.signInActivities, state.chaoxingNotices) {
    val ongoing = state.chaoxingExpansion.signInActivities.count { it.isOngoing && !it.isSigned }
    if (ongoing > 0) ongoing else state.chaoxingNotices.count { it.isSignInRelated }
  }
  val subTabs = remember(pendingCount, activeReserveCount, state.chaoxingCourses.size, signInBadgeCount) {
    listOf(
      GlassSubTab("todos", "待办", Icons.Rounded.AssignmentTurnedIn, badgeCount = pendingCount),
      GlassSubTab("seat", "选座", Icons.Rounded.EventSeat, badgeCount = activeReserveCount),
      GlassSubTab("courses", "课程", Icons.AutoMirrored.Rounded.MenuBook, badgeCount = state.chaoxingCourses.size),
      GlassSubTab("signin", "签到", Icons.Rounded.FactCheck, badgeCount = signInBadgeCount),
    )
  }
  val defaultSubtitle = if (state.isChaoxingAuthenticated) {
    state.chaoxingAccountHint.ifBlank { "待办草稿 · 选座 · 课程章节 · 手动签到" }
  } else {
    "作业草稿 · 选座 · 章节 · 手动签到"
  }

  TguSecondaryScaffold(
    title = activeSubPage?.title ?: "超星学习通",
    subtitle = activeSubPage?.subtitle?.takeIf(String::isNotBlank) ?: defaultSubtitle,
    onNavigateBack = {
      val sub = activeSubPage
      if (sub != null) sub.onBack() else onNavigateBack()
    },
    backEnabled = backEnabled && activeSubPage == null,
    isDismissing = isDismissing,
    subTabs = subTabs,
    selectedSubTabIndex = pagerState.targetPage.coerceIn(0, 3),
    onSelectSubTab = { idx ->
      activeSubPage = null
      chaoxingActions.onSelectChaoxingSection(idx)
      scope.launch {
        pagerState.animateScrollToPage(idx, animationSpec = tween(200, easing = FastOutSlowInEasing))
      }
    },
    showSubTabBar = state.isChaoxingAuthenticated && activeSubPage == null,
    statusBanner = statusBanner,
    onDismissBanner = onDismissBanner,
    trailingActions = {
      val sub = activeSubPage
      if (sub != null) {
        sub.onToggleFavorite?.let { toggleFav ->
          val isFav = sub.isFavorite == true
          IconButton(onClick = toggleFav) {
            Icon(
              imageVector = if (isFav) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
              contentDescription = if (isFav) "取消收藏" else "收藏",
              tint = if (isFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        sub.onOpenWeb?.let { openWeb ->
          IconButton(onClick = openWeb) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "打开课程主页")
          }
        }
        sub.onRefresh?.let { refreshSub ->
          IconButton(onClick = refreshSub, enabled = !sub.refreshBusy) {
            if (sub.refreshBusy) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
            }
          }
        }
      } else {
      if (state.isChaoxingAuthenticated) {
        IconButton(onClick = chaoxingActions.onRefreshChaoxing, enabled = !state.chaoxingLoading) {
          if (state.chaoxingLoading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Rounded.Refresh, contentDescription = "刷新学习通")
          }
        }
      }
      Box {
        IconButton(onClick = { showOverflowMenu = true }) {
          Icon(Icons.Rounded.MoreVert, contentDescription = "更多学习通操作")
        }
        DropdownMenu(
          expanded = showOverflowMenu,
          onDismissRequest = { showOverflowMenu = false },
        ) {
          DropdownMenuItem(
            text = { Text("打开官方学习通 App") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
              showOverflowMenu = false
              chaoxingActions.onOpenOfficialChaoxing(null)
            },
          )
          if (state.developerModeEnabled && state.isChaoxingAuthenticated) {
            DropdownMenuItem(
              text = { Text(if (state.chaoxingExpansion.diagLoading) "正在检测学习通连接…" else "学习通连接检测") },
              leadingIcon = { Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp)) },
              enabled = !state.chaoxingExpansion.diagLoading,
              onClick = {
                showOverflowMenu = false
                chaoxingActions.onDiagnoseChaoxingV16()
              },
            )
          }
          if (state.isChaoxingAuthenticated) {
            DropdownMenuItem(
              text = { Text("退出学习通账号") },
              leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp)) },
              onClick = {
                showOverflowMenu = false
                showLogoutConfirm = true
              },
            )
          }
        }
      }
      }
    },
  ) { bottomClearance ->
    BackHandler(enabled = activeSubPage != null) {
      activeSubPage?.onBack()
    }
    ChaoxingHubSheetContent(
      initialSection = state.chaoxingLastSection,
      onSectionChanged = chaoxingActions.onSelectChaoxingSection,
      isSecondaryHost = true,
      externalPagerState = pagerState,
      bottomContentPadding = bottomClearance,
      isAuthenticated = state.isChaoxingAuthenticated,
      accountHint = state.chaoxingAccountHint,
      courses = state.chaoxingCourses,
      todos = state.chaoxingTodos,
      notices = state.chaoxingNotices,
      expansion = state.chaoxingExpansion,
      v16Actions = chaoxingActions,
      showOverdueUnsubmitted = state.chaoxingShowOverdueUnsubmitted,
      isLoading = state.chaoxingLoading,
      errorMessage = state.chaoxingError,
      onSubmitPasswordLogin = chaoxingActions.onSubmitChaoxingPasswordLogin,
      onOpenWebLogin = chaoxingActions.onOpenChaoxingWebLogin,
      onRefresh = chaoxingActions.onRefreshChaoxing,
      onLogout = chaoxingActions.onLogoutChaoxing,
      onOpenOfficialApp = chaoxingActions.onOpenOfficialChaoxing,
      diagReport = state.chaoxingExpansion.diagReport,
      onDismissDiagReport = chaoxingActions.onDismissChaoxingDiagReport,
      hasActiveSubPage = activeSubPage != null,
      onSubPageHeaderChange = { activeSubPage = it },
    )
  }

  if (showLogoutConfirm) {
    AlertDialog(
      onDismissRequest = { showLogoutConfirm = false },
      title = { Text("确认退出学习通") },
      text = { Text("退出后将清除本机学习通登录状态与缓存数据，确认退出吗？") },
      confirmButton = {
        Button(
          onClick = {
            showLogoutConfirm = false
            chaoxingActions.onLogoutChaoxing()
          },
        ) {
          Text("确认退出")
        }
      },
      dismissButton = {
        TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
      },
    )
  }
}

@Composable
private fun ParcelSecondaryScreen(
  state: TguHubUiState,
  backEnabled: Boolean,
  isDismissing: Boolean,
  statusBanner: String?,
  onDismissBanner: () -> Unit,
  onNavigateBack: () -> Unit,
  onShowBanner: (String) -> Unit,
  parcelActions: TguParcelActions,
) {
  val context = LocalContext.current
  val pagerState = rememberPagerState(
    initialPage = state.parcelHub.selectedSection.coerceIn(0, 2),
    pageCount = { 3 },
  )
  val scope = rememberCoroutineScope()
  var showOverflowMenu by remember { mutableStateOf(false) }
  var showSyncDiagDialog by remember { mutableStateOf(false) }
  var editingSlot by remember { mutableStateOf<ParcelIdentitySlot?>(null) }

  val pendingCount = remember(state.parcelPickupItems) {
    state.parcelPickupItems.count { it.status == com.togouni.core.model.ParcelPickupStatus.PENDING }
  }
  val activeWaybills = remember(state.parcelWaybills) {
    state.parcelWaybills.count { !it.isArchived }
  }
  val subTabs = remember(pendingCount, activeWaybills) {
    listOf(
      GlassSubTab("pickup", "取件", Icons.Rounded.Inventory2, badgeCount = pendingCount),
      GlassSubTab("identity", "身份码", Icons.Rounded.QrCode2),
      GlassSubTab("waybill", "物流", Icons.Rounded.LocalShipping, badgeCount = activeWaybills),
    )
  }

  TguSecondaryScaffold(
    title = "快递聚合",
    subtitle = if (pendingCount > 0) "$pendingCount 件待取 · 身份码 · 运单追踪" else "本机取件码看板 · 官方身份码 · 物流",
    onNavigateBack = onNavigateBack,
    backEnabled = backEnabled,
    isDismissing = isDismissing,
    subTabs = subTabs,
    selectedSubTabIndex = pagerState.targetPage.coerceIn(0, 2),
    onSelectSubTab = { idx ->
      parcelActions.onSelectSection(idx)
      scope.launch {
        pagerState.animateScrollToPage(idx, animationSpec = tween(200, easing = FastOutSlowInEasing))
      }
    },
    showSubTabBar = true,
    statusBanner = statusBanner,
    onDismissBanner = onDismissBanner,
    trailingActions = {
      Box {
        IconButton(onClick = { showOverflowMenu = true }) {
          Icon(Icons.Rounded.MoreVert, contentDescription = "更多快递操作")
        }
        DropdownMenu(
          expanded = showOverflowMenu,
          onDismissRequest = { showOverflowMenu = false },
        ) {
          DropdownMenuItem(
            text = { Text("打开淘宝校园待取（原页）") },
            leadingIcon = { Icon(Icons.Rounded.LocalShipping, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
              showOverflowMenu = false
              ParcelIdentityLauncher.launchIdentityContainer(
                context = context,
                slot = ParcelIdentitySlot.CAINIAO_SECONDARY,
                antiScreenshot = state.payCodeAntiScreenshot,
              )
            },
          )
          DropdownMenuItem(
            text = { Text("同步状态诊断（脱敏）") },
            leadingIcon = { Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
              showOverflowMenu = false
              showSyncDiagDialog = true
            },
          )
          ParcelIdentitySlot.entries.forEach { slot ->
            DropdownMenuItem(
              text = { Text("配置${slot.title}入口") },
              leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp)) },
              onClick = {
                showOverflowMenu = false
                editingSlot = slot
              },
            )
          }
        }
      }
    },
  ) { bottomClearance ->
    ParcelHubContent(
      hubState = state.parcelHub,
      pickupItems = state.parcelPickupItems,
      waybills = state.parcelWaybills,
      pagerState = pagerState,
      bottomContentPadding = bottomClearance,
      actions = parcelActions,
      onShowBanner = onShowBanner,
      onOpenIdentityContainer = { platform, useSecondary ->
        val slot = ParcelIdentitySlot.resolve(platform, useSecondary)
        val opened = ParcelIdentityLauncher.launchIdentityContainer(
          context = context,
          slot = slot,
          antiScreenshot = state.payCodeAntiScreenshot,
        )
        if (!opened) {
          editingSlot = slot
        }
      },
      onOpenOfficialApp = { platform ->
        if (!ParcelIdentityLauncher.openOfficialApp(context, platform)) {
          onShowBanner("未检测到对应的官方 App，请先安装或配置官方 H5 入口")
        }
      },
    )
  }

  if (showSyncDiagDialog) {
    ParcelSilentSyncDiagDialog(
      onOpenTaobaoPendingPage = {
        ParcelIdentityLauncher.launchIdentityContainer(
          context = context,
          slot = ParcelIdentitySlot.CAINIAO_SECONDARY,
          antiScreenshot = state.payCodeAntiScreenshot,
        )
      },
      onShowBanner = onShowBanner,
      onDismiss = { showSyncDiagDialog = false },
    )
  }

  editingSlot?.let { slot ->
    var urlInput by remember(slot) { mutableStateOf(ParcelIdentityLauncher.getSavedUrl(context, slot)) }
    val savedRule = remember(slot) { ParcelIdentityLauncher.getSameOriginRule(context, slot) }
    var sameOriginFrom by remember(slot) { mutableStateOf(savedRule.first) }
    var sameOriginTo by remember(slot) { mutableStateOf(savedRule.second) }
    AlertDialog(
      onDismissRequest = { editingSlot = null },
      title = { Text("配置${slot.title}") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "${slot.subtitle}。请粘贴以 https:// 开头的官方页面链接，配置仅保存在本机。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            label = { Text("官方 H5 链接 (https://...)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (slot == ParcelIdentitySlot.PINDUODUO) {
            OutlinedTextField(
              value = sameOriginFrom,
              onValueChange = { sameOriginFrom = it },
              label = { Text("可选：跨域接口前缀") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = sameOriginTo,
              onValueChange = { sameOriginTo = it },
              label = { Text("可选：同源代理前缀") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      },
      confirmButton = {
        Button(
          enabled = ParcelIdentityLauncher.isValidHttpsUrl(urlInput),
          onClick = {
            ParcelIdentityLauncher.saveUrl(context, slot, urlInput)
            if (slot == ParcelIdentitySlot.PINDUODUO) {
              ParcelIdentityLauncher.saveSameOriginRule(context, slot, sameOriginFrom, sameOriginTo)
            }
            editingSlot = null
            ParcelIdentityLauncher.launchIdentityContainer(
              context = context,
              slot = slot,
              antiScreenshot = state.payCodeAntiScreenshot,
            )
          },
        ) {
          Text("保存并打开")
        }
      },
      dismissButton = {
        TextButton(onClick = { editingSlot = null }) {
          Text("取消")
        }
      },
    )
  }
}
