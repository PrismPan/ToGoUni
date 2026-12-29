package com.togouni.app.hub

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.togouni.app.card.CampusCardSheetContent
import com.togouni.app.chaoxing.ChaoxingHubSheetContent
import com.togouni.app.chaoxing.ChaoxingSubPageHeader
import com.togouni.app.parcel.ParcelHubContent
import com.togouni.app.parcel.ParcelIdentityLauncher
import com.togouni.app.parcel.ParcelIdentitySlot
import com.togouni.app.parcel.ParcelSilentSyncDiagDialog
import com.togouni.app.parcel.ParcelSilentSyncWebHost
import com.togouni.app.parcel.rememberParcelSilentSyncController
import com.togouni.app.system.TguParcelNotificationListener
import com.togouni.app.timetable.JwxsSecondaryContent
import com.togouni.app.ujing.UJING_HUB_TAB_ORDER
import com.togouni.app.ujing.UjingHubSheetContent
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSecondaryScaffold
import com.togouni.core.designsystem.components.TguNavIds
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.motion.tguMochiSymbolEffect
import com.togouni.core.model.CampusConnectorId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupDropdownItem
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiBarIconDropdown
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.symbol.MochiSymbolEffect
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

/**
 * Route content renderer for secondary campus services pushed onto the root [ui.feice.mochi.navigation.MochiNavHost].
 * System predictive back and full-screen swipe-back are owned by [ui.feice.mochi.navigation.MochiNavHost];
 * legacy [TguSecondaryScaffold] instances therefore keep `backEnabled = false` to avoid competing back handlers.
 */
@Composable
internal fun TguSecondaryRouteContent(
  activeService: CampusConnectorId,
  state: TguHubUiState,
  onNavigateBack: () -> Unit,
  navActions: TguNavAndPrefsActions,
  jwxsActions: TguJwxsActions,
  cardActions: TguCardAndPayActions,
  ujingActions: TguUjingActions,
  chaoxingActions: TguChaoxingActions,
  parcelActions: TguParcelActions,
  onJumpToTimetable: () -> Unit,
) {
  when (activeService) {
    CampusConnectorId.WXYKT -> WxyktSecondaryScreen(
      state = state,
      backEnabled = false,
      isDismissing = false,
      statusBanner = null,
      onDismissBanner = navActions.onDismissBanner,
      onNavigateBack = onNavigateBack,
      cardActions = cardActions,
    )
    CampusConnectorId.UJING -> UjingSecondaryScreen(
      state = state,
      backEnabled = false,
      isDismissing = false,
      statusBanner = null,
      onDismissBanner = navActions.onDismissBanner,
      onNavigateBack = onNavigateBack,
      ujingActions = ujingActions,
    )
    CampusConnectorId.CHAOXING -> ChaoxingSecondaryScreen(
      state = state,
      backEnabled = false,
      isDismissing = false,
      statusBanner = null,
      onDismissBanner = navActions.onDismissBanner,
      onNavigateBack = onNavigateBack,
      chaoxingActions = chaoxingActions,
    )
    CampusConnectorId.JWXS -> JwxsSecondaryScreen(
      state = state,
      backEnabled = false,
      isDismissing = false,
      statusBanner = null,
      onDismissBanner = navActions.onDismissBanner,
      onNavigateBack = onNavigateBack,
      jwxsActions = jwxsActions,
      onJumpToTimetable = onJumpToTimetable,
      onOpenChaoxingUrl = chaoxingActions.onOpenOfficialChaoxing,
    )
    CampusConnectorId.PARCEL -> ParcelSecondaryScreen(
      state = state,
      backEnabled = false,
      isDismissing = false,
      statusBanner = null,
      onDismissBanner = navActions.onDismissBanner,
      onNavigateBack = onNavigateBack,
      onShowBanner = navActions.onShowBanner,
      parcelActions = parcelActions,
    )
  }
}

/**
 * Single-flight pager tab controller shared by all pager-backed secondary workbenches.
 * Eliminates MochiTabBar indicator bounce on tap jumps while smoothly animating across both
 * adjacent and non-adjacent tabs using [TguMochiMotion.page] (honoring [rememberTguMotionPolicy]).
 */
@Composable
private fun rememberSecondaryPagerSelection(
  pagerState: PagerState,
  lastIndex: Int,
): Pair<Int, (Int) -> Unit> {
  val scope = rememberCoroutineScope()
  val motionPolicy = rememberTguMotionPolicy()
  var pendingTapTarget by remember { mutableStateOf<Int?>(null) }
  var scrollJob by remember { mutableStateOf<Job?>(null) }

  LaunchedEffect(pagerState) {
    snapshotFlow { pagerState.isScrollInProgress }
      .distinctUntilChanged()
      .collect { scrolling ->
        if (!scrolling && scrollJob?.isActive != true) {
          pendingTapTarget = null
        }
      }
  }

  val selectedIndex = (pendingTapTarget ?: pagerState.currentPage).coerceIn(0, lastIndex)
  val selectTab: (Int) -> Unit = { rawIdx ->
    val idx = rawIdx.coerceIn(0, lastIndex)
    pendingTapTarget = idx
    scrollJob?.cancel()
    scrollJob = scope.launch {
      try {
        if (motionPolicy.enablePageMotion) {
          pagerState.animateScrollToPage(idx, animationSpec = TguMochiMotion.page)
        } else {
          pagerState.scrollToPage(idx)
        }
      } finally {
        if (pendingTapTarget == idx) pendingTapTarget = null
      }
    }
  }
  return selectedIndex to selectTab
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
  val (selectedSubTab, selectPagerTab) = rememberSecondaryPagerSelection(pagerState, lastIndex = 2)
  var forceShowLogin by remember { mutableStateOf(false) }
  var showOverflowMenu by remember { mutableStateOf(false) }

  val subTabs = remember(state.transactions.size) {
    persistentListOf(
      MochiTabItem(
        label = "宿舍电费",
        selectedIcon = { tint -> TguIcon(TguIconNames.ELECTRICITY, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.ELECTRICITY, null, tint = tint) },
      MochiTabItem(
        label = "消费流水",
        badge = if (state.transactions.isNotEmpty()) "" else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.RECEIPT, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.RECEIPT, null, tint = tint) },
      MochiTabItem(
        label = "更多业务",
        selectedIcon = { tint -> TguIcon(TguIconNames.CAMPUS_CARD, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.CAMPUS_CARD, null, tint = tint) },
    )
  }

  val overflowItems = remember(forceShowLogin, state.isBiometricCardPinEnabled) {
    buildList {
      add(
        MochiItem(
          label = "极速付款码",
          icon = { tint -> TguIcon(TguIconNames.PAY_CODE, null, size = 18.dp, tint = tint) },
          onClick = cardActions.onOpenPayCode,
        ),
      )
      add(
        MochiItem(
          label = "校园身份码",
          icon = { tint -> TguIcon(TguIconNames.AUTH_CODE, null, size = 18.dp, tint = tint) },
          onClick = cardActions.onOpenAuthCode,
        ),
      )
      if (state.isBiometricCardPinEnabled) {
        add(
          MochiItem(
            label = "关闭指纹/面容快捷支付",
            destructive = true,
            divider = true,
            icon = { tint -> TguIcon(TguIconNames.BIOMETRIC, null, size = 18.dp, tint = tint) },
            onClick = cardActions.onDisableBiometricCardPin,
          ),
        )
      }
      add(
        MochiItem(
          label = if (forceShowLogin) "返回一卡通主页" else "切换一卡通账号",
          divider = !state.isBiometricCardPinEnabled,
          icon = { tint -> TguIcon(TguIconNames.SWAP, null, size = 18.dp, tint = tint) },
          onClick = { forceShowLogin = !forceShowLogin },
        ),
      )
    }.toImmutableList()
  }

  TguMochiSecondaryScaffold(
    title = "校园一卡通",
    subtitle = if (state.isWxyktAuthenticated) {
      state.wallet?.totalAssets?.formatYuan()?.let { "余额 $it" } ?: "电费、流水与校园码"
    } else {
      "绑定校园一卡通"
    },
    onNavigateBack = onNavigateBack,
    subTabs = subTabs,
    selectedSubTabIndex = selectedSubTab,
    onSelectSubTab = { idx ->
      cardActions.onSelectCampusCardSection(idx)
      selectPagerTab(idx)
    },
    showSubTabBar = state.isWxyktAuthenticated && !forceShowLogin,
    trailingActions = {
      if (state.isWxyktAuthenticated) {
        MochiBarGroup(navId = TguNavIds.TRAILING_GROUP) {
          MochiBarGroupItem(
            onClick = cardActions.onRefreshWxykt,
            enabled = !state.wxyktLoading,
            navId = TguNavIds.ACTION_PRIMARY,
            contentKey = "wxykt.refresh",
          ) {
            if (state.wxyktLoading) {
              MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
            } else {
              TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新一卡通")
            }
          }
          MochiBarGroupDropdownItem(
            expanded = showOverflowMenu,
            onExpandedChange = { showOverflowMenu = it },
            items = overflowItems,
            onItemClick = { idx ->
              showOverflowMenu = false
              overflowItems.getOrNull(idx)?.onClick?.invoke()
            },
            navId = TguNavIds.ACTION_SECONDARY,
            contentKey = "wxykt.more",
          ) {
            TguIcon(name = TguIconNames.MORE, contentDescription = "更多一卡通操作")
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
  val (selectedSubTab, selectPagerTab) = rememberSecondaryPagerSelection(pagerState, lastIndex = 3)
  var showOverflowMenu by remember { mutableStateOf(false) }

  val hasJwxsData = state.courses.isNotEmpty() ||
    state.jwxsAcademic.grades.isNotEmpty() ||
    state.savedJwxsExams.isNotEmpty() ||
    state.jwxsSavedCookieHeader.isNotBlank()

  val upcomingJwxsExamCount = remember(state.savedJwxsExams) {
    com.togouni.app.timetable.buildJwxsExamPartitions(state.savedJwxsExams).upcoming.size
  }

  val subTabs = remember(state.jwxsAcademic.grades.size, upcomingJwxsExamCount) {
    persistentListOf(
      MochiTabItem(
        label = "概览",
        badge = if (upcomingJwxsExamCount > 0) "" else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.CAMPUS, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.CAMPUS, null, tint = tint) },
      MochiTabItem(
        label = "成绩",
        badge = if (state.jwxsAcademic.grades.isNotEmpty()) "" else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.TREND, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.TREND, null, tint = tint) },
      MochiTabItem(
        label = "方案",
        selectedIcon = { tint -> TguIcon(TguIconNames.JWXS, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.JWXS, null, tint = tint) },
      MochiTabItem(
        label = "教室",
        selectedIcon = { tint -> TguIcon(TguIconNames.FREE_CLASSROOM, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.FREE_CLASSROOM, null, tint = tint) },
    )
  }

  val overflowItems = remember(
    state.jwxsKeepAliveEnabled,
    state.jwxsRememberCredentials,
    state.developerModeEnabled,
    state.jwxsAcademic.diagLoading,
  ) {
    buildList {
      add(
        MochiItem(
          label = "登录状态自动保持",
          checked = state.jwxsKeepAliveEnabled,
          icon = { tint -> TguIcon(TguIconNames.SHIELD_OK, null, size = 18.dp, tint = tint) },
          onClick = { jwxsActions.onToggleJwxsKeepAlive(!state.jwxsKeepAliveEnabled) },
        ),
      )
      if (state.jwxsRememberCredentials) {
        add(
          MochiItem(
            label = "清除本机记住的教务密码",
            destructive = true,
            divider = true,
            icon = { tint -> TguIcon(TguIconNames.KEY, null, size = 18.dp, tint = tint) },
            onClick = { jwxsActions.onToggleJwxsRememberCredentials(false) },
          ),
        )
      }
      if (state.developerModeEnabled) {
        add(
          MochiItem(
            label = if (state.jwxsAcademic.diagLoading) "正在检测教务连接…" else "教务数据连接检测",
            divider = !state.jwxsRememberCredentials,
            icon = { tint -> TguIcon(TguIconNames.BUG, null, size = 18.dp, tint = tint) },
            onClick = { if (!state.jwxsAcademic.diagLoading) jwxsActions.onDiagnoseJwxsAcademic() },
          ),
        )
      }
    }.toImmutableList()
  }

  TguMochiSecondaryScaffold(
    title = "教务系统",
    subtitle = state.termCode.ifBlank { "天工大教务" },
    onNavigateBack = onNavigateBack,
    subTabs = subTabs,
    selectedSubTabIndex = selectedSubTab,
    onSelectSubTab = { idx ->
      jwxsActions.onSelectJwxsSection(idx)
      selectPagerTab(idx)
    },
    showSubTabBar = hasJwxsData,
    trailingActions = {
      MochiBarGroup(navId = TguNavIds.TRAILING_GROUP) {
        MochiBarGroupItem(
          onClick = jwxsActions.onTriggerJwxsSync,
          enabled = !state.jwxsLoading && !state.jwxsAcademic.expansionLoading,
          navId = TguNavIds.ACTION_PRIMARY,
          contentKey = "jwxs.refresh",
        ) {
          if (state.jwxsLoading || state.jwxsAcademic.expansionLoading) {
            MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
          } else {
            TguIcon(name = TguIconNames.REFRESH, contentDescription = "同步教务")
          }
        }
        MochiBarGroupDropdownItem(
          expanded = showOverflowMenu,
          onExpandedChange = { showOverflowMenu = it },
          items = overflowItems,
          onItemClick = { idx ->
            showOverflowMenu = false
            overflowItems.getOrNull(idx)?.onClick?.invoke()
          },
          navId = TguNavIds.ACTION_SECONDARY,
          contentKey = "jwxs.more",
        ) {
          TguIcon(name = TguIconNames.MORE, contentDescription = "更多教务操作")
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
  @Suppress("UNUSED_PARAMETER") backEnabled: Boolean,
  @Suppress("UNUSED_PARAMETER") isDismissing: Boolean,
  @Suppress("UNUSED_PARAMETER") statusBanner: String?,
  @Suppress("UNUSED_PARAMETER") onDismissBanner: () -> Unit,
  onNavigateBack: () -> Unit,
  ujingActions: TguUjingActions,
) {
  val initialIdx = UJING_HUB_TAB_ORDER.indexOf(state.ujingHub.activeTab).coerceAtLeast(0)
  val pagerState = rememberPagerState(
    initialPage = initialIdx,
    pageCount = { UJING_HUB_TAB_ORDER.size },
  )
  val (selectedSubTab, selectPagerTab) = rememberSecondaryPagerSelection(
    pagerState,
    lastIndex = UJING_HUB_TAB_ORDER.lastIndex,
  )
  var showOverflowMenu by remember { mutableStateOf(false) }
  var showLogoutConfirm by remember { mutableStateOf(false) }

  val activeTrackingCount = remember(state.ujingTrackedMachines, state.activeUjingSession) {
    val tracked = state.ujingTrackedMachines.count { it.active }
    if (tracked > 0) tracked else if (state.activeUjingSession != null) 1 else 0
  }
  val subTabs = remember(activeTrackingCount) {
    persistentListOf(
      MochiTabItem(
        label = "洗烘",
        selectedIcon = { tint -> TguIcon(TguIconNames.UJING_WASHER, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.UJING_WASHER, null, tint = tint) },
      MochiTabItem(
        label = "饮水",
        selectedIcon = { tint -> TguIcon(TguIconNames.UJING_WATER, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.UJING_WATER, null, tint = tint) },
      MochiTabItem(
        label = "洗浴",
        selectedIcon = { tint -> TguIcon(TguIconNames.UJING_SHOWER, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.UJING_SHOWER, null, tint = tint) },
      MochiTabItem(
        label = "吹风",
        selectedIcon = { tint -> TguIcon(TguIconNames.UJING_DRYER, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.UJING_DRYER, null, tint = tint) },
      MochiTabItem(
        label = "统计",
        badge = if (activeTrackingCount > 0) activeTrackingCount.toString() else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.STATS, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.STATS, null, tint = tint) },
    )
  }

  val overflowItems = remember(state.ujingHub.isAuthenticated, state.ujingHub.scannedWasher?.qrCode) {
    buildList {
      add(
        MochiItem(
          label = "打开官方 U 净 App / 小程序",
          icon = { tint -> TguIcon(TguIconNames.EXTERNAL_LINK, null, size = 18.dp, tint = tint) },
          onClick = { ujingActions.onOpenOfficialUjing(state.ujingHub.scannedWasher?.qrCode) },
        ),
      )
      if (state.ujingHub.isAuthenticated) {
        add(
          MochiItem(
            label = "退出 U 净账号",
            destructive = true,
            icon = { tint -> TguIcon(TguIconNames.LOGOUT, null, size = 18.dp, tint = tint) },
            onClick = { showLogoutConfirm = true },
          ),
        )
      }
    }.toImmutableList()
  }

  TguMochiSecondaryScaffold(
    title = "U 净校园生活",
    subtitle = if (state.ujingHub.isAuthenticated) {
      state.ujingHub.maskedPhone.ifBlank { "洗烘与生活服务" }
    } else {
      "洗烘、饮水、洗浴与吹风"
    },
    onNavigateBack = onNavigateBack,
    subTabs = subTabs,
    selectedSubTabIndex = selectedSubTab,
    onSelectSubTab = { idx ->
      val targetTab = UJING_HUB_TAB_ORDER.getOrNull(idx) ?: return@TguMochiSecondaryScaffold
      ujingActions.onSelectUjingTab(targetTab)
      selectPagerTab(idx)
    },
    showSubTabBar = state.ujingHub.isAuthenticated,
    trailingActions = {
      if (state.ujingHub.isAuthenticated) {
        MochiBarGroup(navId = TguNavIds.TRAILING_GROUP) {
          MochiBarGroupItem(
            onClick = ujingActions.onRefreshUjing,
            enabled = !state.ujingHub.loading,
            navId = TguNavIds.ACTION_PRIMARY,
            contentKey = "ujing.refresh",
          ) {
            if (state.ujingHub.loading) {
              MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
            } else {
              TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新 U 净")
            }
          }
          MochiBarGroupDropdownItem(
            expanded = showOverflowMenu,
            onExpandedChange = { showOverflowMenu = it },
            items = overflowItems,
            onItemClick = { idx ->
              showOverflowMenu = false
              overflowItems.getOrNull(idx)?.onClick?.invoke()
            },
            navId = TguNavIds.ACTION_SECONDARY,
            contentKey = "ujing.more",
          ) {
            TguIcon(name = TguIconNames.MORE, contentDescription = "更多 U 净操作")
          }
        }
      } else {
        MochiBarIconDropdown(
          expanded = showOverflowMenu,
          onExpandedChange = { showOverflowMenu = it },
          items = overflowItems,
          onItemClick = { idx ->
            showOverflowMenu = false
            overflowItems.getOrNull(idx)?.onClick?.invoke()
          },
          navId = TguNavIds.ACTION_SECONDARY,
          contentKey = "ujing.more",
        ) {
          TguIcon(name = TguIconNames.MORE, contentDescription = "更多 U 净操作")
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

    TguMochiConfirmDialog(
      visible = showLogoutConfirm,
      onDismissRequest = { showLogoutConfirm = false },
      title = "确认退出 U 净",
      message = "退出后将清除本机 U 净登录状态，下次使用需重新验证手机号，确定退出吗？",
      confirmLabel = "确认退出",
      destructive = true,
      onConfirm = {
        showLogoutConfirm = false
        ujingActions.onLogoutUjing()
      },
    )
  }
}

@Composable
private fun ChaoxingSecondaryScreen(
  state: TguHubUiState,
  @Suppress("UNUSED_PARAMETER") backEnabled: Boolean,
  @Suppress("UNUSED_PARAMETER") isDismissing: Boolean,
  @Suppress("UNUSED_PARAMETER") statusBanner: String?,
  @Suppress("UNUSED_PARAMETER") onDismissBanner: () -> Unit,
  onNavigateBack: () -> Unit,
  chaoxingActions: TguChaoxingActions,
) {
  val pagerState = rememberPagerState(
    initialPage = state.chaoxingLastSection.coerceIn(0, 3),
    pageCount = { 4 },
  )
  val (selectedSubTab, selectPagerTab) = rememberSecondaryPagerSelection(pagerState, lastIndex = 3)
  var showOverflowMenu by remember { mutableStateOf(false) }
  var showLogoutConfirm by remember { mutableStateOf(false) }
  var activeSubPage by remember { mutableStateOf<ChaoxingSubPageHeader?>(null) }
  var todoSubTab by rememberSaveable { mutableIntStateOf(0) }

  val pendingCount = remember(state.chaoxingTodos) { state.chaoxingTodos.count { it.isPending } }
  val activeReserveCount = remember(state.chaoxingExpansion.libraryReservations) {
    state.chaoxingExpansion.libraryReservations.count { it.isActive }
  }
  val signInBadgeCount = remember(state.chaoxingExpansion.signInActivities, state.chaoxingNotices) {
    val ongoing = state.chaoxingExpansion.signInActivities.count { it.isOngoing && !it.isSigned }
    if (ongoing > 0) ongoing else state.chaoxingNotices.count { it.isSignInRelated }
  }
  val subTabs = remember(pendingCount, activeReserveCount, state.chaoxingCourses.size, signInBadgeCount) {
    persistentListOf(
      MochiTabItem(
        label = "待办",
        badge = if (pendingCount > 0) pendingCount.toString() else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.CHAOXING_TODO, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.CHAOXING_TODO, null, tint = tint) },
      MochiTabItem(
        label = "选座",
        badge = if (activeReserveCount > 0) activeReserveCount.toString() else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.SEAT, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.SEAT, null, tint = tint) },
      MochiTabItem(
        label = "课程",
        selectedIcon = { tint -> TguIcon(TguIconNames.CHAOXING_COURSE, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.CHAOXING_COURSE, null, tint = tint) },
      MochiTabItem(
        label = "签到",
        badge = if (signInBadgeCount > 0) signInBadgeCount.toString() else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.CHAOXING_SIGNIN, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.CHAOXING_SIGNIN, null, tint = tint) },
    )
  }
  val overflowItems = remember(
    state.developerModeEnabled,
    state.isChaoxingAuthenticated,
    state.chaoxingExpansion.diagLoading,
  ) {
    buildList {
      add(
        MochiItem(
          label = "打开官方学习通 App",
          icon = { tint -> TguIcon(TguIconNames.EXTERNAL_LINK, null, size = 18.dp, tint = tint) },
          onClick = { chaoxingActions.onOpenOfficialChaoxing(null) },
        ),
      )
      if (state.developerModeEnabled && state.isChaoxingAuthenticated) {
        add(
          MochiItem(
            label = if (state.chaoxingExpansion.diagLoading) "正在检测学习通连接…" else "学习通连接检测",
            icon = { tint -> TguIcon(TguIconNames.BUG, null, size = 18.dp, tint = tint) },
            onClick = {
              if (!state.chaoxingExpansion.diagLoading) {
                chaoxingActions.onDiagnoseChaoxingV16()
              }
            },
          ),
        )
      }
      if (state.isChaoxingAuthenticated) {
        add(
          MochiItem(
            label = "退出学习通账号",
            destructive = true,
            icon = { tint -> TguIcon(TguIconNames.LOGOUT, null, size = 18.dp, tint = tint) },
            onClick = { showLogoutConfirm = true },
          ),
        )
      }
    }.toImmutableList()
  }
  val defaultSubtitle = when {
    state.isChaoxingAuthenticated && selectedSubTab == 0 && todoSubTab == 1 ->
      "课程通知 · ${state.chaoxingNotices.size} 条"
    state.isChaoxingAuthenticated ->
      state.chaoxingAccountHint.ifBlank { "待办、选座、课程与签到" }
    else ->
      "待办、选座、章节与签到"
  }

  TguMochiSecondaryScaffold(
    title = activeSubPage?.title ?: "超星学习通",
    subtitle = activeSubPage?.subtitle?.takeIf(String::isNotBlank) ?: defaultSubtitle,
    onNavigateBack = {
      val sub = activeSubPage
      when {
        sub != null -> sub.onBack()
        selectedSubTab == 0 && todoSubTab == 1 -> todoSubTab = 0
        else -> onNavigateBack()
      }
    },
    subTabs = subTabs,
    selectedSubTabIndex = selectedSubTab,
    onSelectSubTab = { idx ->
      activeSubPage = null
      chaoxingActions.onSelectChaoxingSection(idx)
      selectPagerTab(idx)
    },
    showSubTabBar = state.isChaoxingAuthenticated && activeSubPage == null,
    trailingActions = {
      val sub = activeSubPage
      if (sub != null) {
        val subActionCount = listOfNotNull(sub.onToggleFavorite, sub.onOpenWeb, sub.onRefresh).size
        if (subActionCount >= 2) {
          MochiBarGroup {
            sub.onToggleFavorite?.let { toggleFav ->
              val isFav = sub.isFavorite == true
              MochiBarGroupItem(onClick = toggleFav, contentKey = "cx.sub.fav") {
                TguIcon(
                  name = TguIconNames.BOOKMARK,
                  contentDescription = if (isFav) "取消收藏" else "收藏",
                  tint = if (isFav) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
                  style = if (isFav) MochiIconStyle.Filled else MochiIconStyle.Outline,
                )
              }
            }
            sub.onOpenWeb?.let { openWeb ->
              MochiBarGroupItem(onClick = openWeb, contentKey = "cx.sub.web") {
                TguIcon(name = TguIconNames.EXTERNAL_LINK, contentDescription = "打开课程主页")
              }
            }
            sub.onRefresh?.let { refreshSub ->
              MochiBarGroupItem(
                onClick = refreshSub,
                enabled = !sub.refreshBusy,
                contentKey = "cx.sub.refresh",
              ) {
                if (sub.refreshBusy) {
                  MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
                } else {
                  TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新")
                }
              }
            }
          }
        } else {
          sub.onToggleFavorite?.let { toggleFav ->
            val isFav = sub.isFavorite == true
            MochiBarIconButton(onClick = toggleFav) {
              TguIcon(
                name = TguIconNames.BOOKMARK,
                contentDescription = if (isFav) "取消收藏" else "收藏",
                tint = if (isFav) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
                style = if (isFav) MochiIconStyle.Filled else MochiIconStyle.Outline,
              )
            }
          }
          sub.onOpenWeb?.let { openWeb ->
            MochiBarIconButton(onClick = openWeb) {
              TguIcon(name = TguIconNames.EXTERNAL_LINK, contentDescription = "打开课程主页")
            }
          }
          sub.onRefresh?.let { refreshSub ->
            MochiBarIconButton(onClick = refreshSub, enabled = !sub.refreshBusy) {
              if (sub.refreshBusy) {
                MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
              } else {
                TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新")
              }
            }
          }
        }
      } else {
        if (state.isChaoxingAuthenticated) {
          MochiBarGroup(navId = TguNavIds.TRAILING_GROUP) {
            MochiBarGroupItem(
              onClick = chaoxingActions.onRefreshChaoxing,
              enabled = !state.chaoxingLoading,
              navId = TguNavIds.ACTION_PRIMARY,
              contentKey = "cx.refresh",
            ) {
              if (state.chaoxingLoading) {
                MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
              } else {
                TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新学习通")
              }
            }
            MochiBarGroupDropdownItem(
              expanded = showOverflowMenu,
              onExpandedChange = { showOverflowMenu = it },
              items = overflowItems,
              onItemClick = { idx ->
                showOverflowMenu = false
                overflowItems.getOrNull(idx)?.onClick?.invoke()
              },
              navId = TguNavIds.ACTION_SECONDARY,
              contentKey = "cx.more",
            ) {
              TguIcon(name = TguIconNames.MORE, contentDescription = "更多学习通操作")
            }
          }
        } else {
          MochiBarIconDropdown(
            expanded = showOverflowMenu,
            onExpandedChange = { showOverflowMenu = it },
            items = overflowItems,
            onItemClick = { idx ->
              showOverflowMenu = false
              overflowItems.getOrNull(idx)?.onClick?.invoke()
            },
            navId = TguNavIds.ACTION_SECONDARY,
            contentKey = "cx.more",
          ) {
            TguIcon(name = TguIconNames.MORE, contentDescription = "更多学习通操作")
          }
        }
      }
    },
  ) { bottomClearance ->
    BackHandler(enabled = activeSubPage != null || (selectedSubTab == 0 && todoSubTab == 1)) {
      val sub = activeSubPage
      if (sub != null) sub.onBack() else todoSubTab = 0
    }
    ChaoxingHubSheetContent(
      initialSection = state.chaoxingLastSection,
      onSectionChanged = chaoxingActions.onSelectChaoxingSection,
      isSecondaryHost = true,
      externalPagerState = pagerState,
      externalTodoSubTab = todoSubTab,
      onExternalTodoSubTabChange = { todoSubTab = it },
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

    TguMochiConfirmDialog(
      visible = showLogoutConfirm,
      onDismissRequest = { showLogoutConfirm = false },
      title = "确认退出学习通",
      message = "退出后将清除本机学习通登录状态与缓存数据，确认退出吗？",
      confirmLabel = "确认退出",
      destructive = true,
      onConfirm = {
        showLogoutConfirm = false
        chaoxingActions.onLogoutChaoxing()
      },
    )
  }
}

@Composable
private fun ParcelSecondaryScreen(
  state: TguHubUiState,
  @Suppress("UNUSED_PARAMETER") backEnabled: Boolean,
  @Suppress("UNUSED_PARAMETER") isDismissing: Boolean,
  @Suppress("UNUSED_PARAMETER") statusBanner: String?,
  @Suppress("UNUSED_PARAMETER") onDismissBanner: () -> Unit,
  onNavigateBack: () -> Unit,
  onShowBanner: (String) -> Unit,
  parcelActions: TguParcelActions,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val selectedSection = state.parcelHub.selectedSection.coerceIn(0, 2)
  var showOverflowMenu by remember { mutableStateOf(false) }
  var showSyncDiagDialog by remember { mutableStateOf(false) }
  var showListenerRationaleDialog by remember { mutableStateOf(false) }
  var editingSlot by remember { mutableStateOf<ParcelIdentitySlot?>(null) }

  var autoSyncEnabled by remember {
    mutableStateOf(
      ParcelIdentityLauncher.isAutoSyncEnabled(context) ||
        ParcelIdentityLauncher.isWaybillAutoSyncEnabled(context),
    )
  }
  var listenerEnabled by remember {
    mutableStateOf(
      TguParcelNotificationListener.isSystemAccessGranted(context) &&
        TguParcelNotificationListener.isInAppAutoCaptureEnabled(context),
    )
  }
  var pddEmbedMode by remember {
    mutableStateOf(ParcelIdentityLauncher.isPddEmbedModeEnabled(context))
  }

  LaunchedEffect(Unit) {
    if (pddEmbedMode != state.parcelHub.pddEmbedMode) {
      parcelActions.onSetPddEmbedMode(pddEmbedMode)
    }
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        listenerEnabled = TguParcelNotificationListener.isSystemAccessGranted(context) &&
          TguParcelNotificationListener.isInAppAutoCaptureEnabled(context)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val pendingCount = remember(state.parcelPickupItems) {
    state.parcelPickupItems.count { it.status == com.togouni.core.model.ParcelPickupStatus.PENDING }
  }
  val activeWaybills = remember(state.parcelWaybills) {
    state.parcelWaybills.count { !it.isArchived }
  }
  val subTabs = remember(pendingCount, activeWaybills) {
    persistentListOf(
      MochiTabItem(
        label = "取件",
        badge = if (pendingCount > 0) pendingCount.toString() else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.PARCEL, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.PARCEL, null, tint = tint) },
      MochiTabItem(
        label = "身份码",
        selectedIcon = { tint -> TguIcon(TguIconNames.PAY_CODE, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.PAY_CODE, null, tint = tint) },
      MochiTabItem(
        label = "物流",
        badge = if (activeWaybills > 0) activeWaybills.toString() else null,
        selectedIcon = { tint -> TguIcon(TguIconNames.PARCEL_WAYBILL, null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.PARCEL_WAYBILL, null, tint = tint) },
    )
  }

  val overflowItems = remember(
    state.payCodeAntiScreenshot,
    autoSyncEnabled,
    listenerEnabled,
    pddEmbedMode,
  ) {
    buildList {
      add(
        MochiItem(
          label = "进页自动同步",
          checked = autoSyncEnabled,
          icon = { tint -> TguIcon(TguIconNames.AUTO_SYNC, null, size = 18.dp, tint = tint) },
          onClick = {
            val next = !autoSyncEnabled
            autoSyncEnabled = next
            ParcelIdentityLauncher.setAutoSyncEnabled(context, next)
            ParcelIdentityLauncher.setWaybillAutoSyncEnabled(context, next)
            onShowBanner(if (next) "已开启进页自动同步" else "已切为仅手动同步")
          },
        ),
      )
      add(
        MochiItem(
          label = "本机取件通知捕捉",
          checked = listenerEnabled,
          icon = { tint -> TguIcon(TguIconNames.BELL, null, size = 18.dp, tint = tint) },
          onClick = {
            if (listenerEnabled) {
              TguParcelNotificationListener.setInAppAutoCaptureEnabled(context, false)
              listenerEnabled = false
              onShowBanner("已关闭本机取件通知自动识别")
            } else if (TguParcelNotificationListener.isSystemAccessGranted(context)) {
              TguParcelNotificationListener.setInAppAutoCaptureEnabled(context, true)
              listenerEnabled = true
              onShowBanner("已开启本机取件通知自动识别")
            } else {
              showListenerRationaleDialog = true
            }
          },
        ),
      )
      add(
        MochiItem(
          label = "拼多多内嵌活码",
          checked = pddEmbedMode,
          icon = { tint -> TguIcon(TguIconNames.PAY_CODE, null, size = 18.dp, tint = tint) },
          onClick = {
            val next = !pddEmbedMode
            pddEmbedMode = next
            ParcelIdentityLauncher.setPddEmbedModeEnabled(context, next)
            parcelActions.onSetPddEmbedMode(next)
            onShowBanner(if (next) "已启用拼多多内嵌活码卡片" else "已切回拼多多 App 直达模式")
          },
        ),
      )
      add(
        MochiItem(
          label = "打开淘宝校园待取（原页）",
          divider = true,
          icon = { tint -> TguIcon(TguIconNames.PARCEL_WAYBILL, null, size = 18.dp, tint = tint) },
          onClick = {
            ParcelIdentityLauncher.launchIdentityContainer(
              context = context,
              slot = ParcelIdentitySlot.CAINIAO_SECONDARY,
              antiScreenshot = state.payCodeAntiScreenshot,
            )
          },
        ),
      )
      add(
        MochiItem(
          label = "同步状态诊断（脱敏）",
          icon = { tint -> TguIcon(TguIconNames.BUG, null, size = 18.dp, tint = tint) },
          onClick = { showSyncDiagDialog = true },
        ),
      )
      ParcelIdentitySlot.entries.forEach { slot ->
        add(
          MochiItem(
            label = "配置${slot.title}入口",
            icon = { tint -> TguIcon(TguIconNames.LINK, null, size = 18.dp, tint = tint) },
            onClick = { editingSlot = slot },
          ),
        )
      }
    }.toImmutableList()
  }

  val syncController = rememberParcelSilentSyncController()
  val isHeaderSyncBusy = if (selectedSection == 2) {
    state.parcelHub.isRefreshingAllWaybills
  } else {
    syncController.activeTarget != null
  }

  Box(modifier = Modifier.fillMaxSize()) {
    // Hoist the silent background WebView host OUTSIDE TguMochiSecondaryScaffold's mochiBackdropSource
    // so Tab 0 (取件) and Tab 2 (物流) enjoy full live Liquid Glass parity with zero WebView sampling.
    MochiMaterialsScope(MochiMaterials()) {
      CompositionLocalProvider(LocalMochiBackdrop provides null) {
        ParcelSilentSyncWebHost(
          controller = syncController,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }

    TguMochiSecondaryScaffold(
      title = "校园快递",
      subtitle = if (pendingCount > 0) "$pendingCount 件待取" else "取件、身份码与物流",
      onNavigateBack = onNavigateBack,
      subTabs = subTabs,
      selectedSubTabIndex = selectedSection,
      onSelectSubTab = { idx -> parcelActions.onSelectSection(idx) },
      showSubTabBar = true,
      // Only Tab 1 (身份码) embeds an inline WebView; disable backdrop sampling solely on Tab 1
      // while keeping identical Liquid Glass chrome on MochiTitleBar & MochiTabBar across all tabs.
      enableBackdropSampling = selectedSection != 1,
      trailingActions = {
        MochiBarGroup(navId = TguNavIds.TRAILING_GROUP) {
          MochiBarGroupItem(
            onClick = {
              if (selectedSection == 2) {
                if (state.parcelHub.isRefreshingAllWaybills) {
                  parcelActions.onCancelRefreshAllWaybills()
                } else if (activeWaybills == 0) {
                  onShowBanner("暂无在途运单可同步")
                } else {
                  ParcelIdentityLauncher.markWaybillSyncedNow(context)
                  parcelActions.onRefreshAllWaybills(false)
                }
              } else {
                if (syncController.activeTarget != null) {
                  syncController.requestCancel()
                } else {
                  if (selectedSection != 0) {
                    parcelActions.onSelectSection(0)
                  }
                  syncController.requestManualSync()
                }
              }
            },
            navId = TguNavIds.ACTION_PRIMARY,
            contentKey = "parcel.refresh",
          ) {
            if (isHeaderSyncBusy) {
              MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
            } else {
              TguIcon(name = TguIconNames.REFRESH, contentDescription = "同步快递")
            }
          }
          MochiBarGroupDropdownItem(
            expanded = showOverflowMenu,
            onExpandedChange = { showOverflowMenu = it },
            items = overflowItems,
            onItemClick = { idx ->
              showOverflowMenu = false
              overflowItems.getOrNull(idx)?.onClick?.invoke()
            },
            navId = TguNavIds.ACTION_SECONDARY,
            contentKey = "parcel.more",
          ) {
            TguIcon(name = TguIconNames.MORE, contentDescription = "更多快递操作")
          }
        }
      },
    ) { bottomClearance ->
      ParcelHubContent(
        hubState = state.parcelHub,
        pickupItems = state.parcelPickupItems,
        waybills = state.parcelWaybills,
        selectedSection = selectedSection,
        bottomContentPadding = bottomClearance,
        externalSyncController = syncController,
        autoSyncEnabled = autoSyncEnabled,
        listenerEnabled = listenerEnabled,
        pddEmbedMode = pddEmbedMode,
        onTogglePddEmbedMode = { next ->
          pddEmbedMode = next
          ParcelIdentityLauncher.setPddEmbedModeEnabled(context, next)
          parcelActions.onSetPddEmbedMode(next)
        },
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

      TguMochiConfirmDialog(
        visible = showListenerRationaleDialog,
        title = "开启本机取件通知自动识别",
        message = "授权「通知使用权」后，ToGoUni 仅在手机本地筛选含取件码关键词的快递/短信通知并自动收入看板，绝不读取聊天记录、绝不上传任何文本或取件码至云端。你可以随时在右上角「⋯」关闭开关或撤销系统权限。",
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
            listenerEnabled = true
            onShowBanner("本机取件通知自动识别已开启")
          }
        },
        onDismissRequest = { showListenerRationaleDialog = false },
      )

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

      TguMochiPayloadSheet(
        value = editingSlot,
        title = { slot -> "配置${slot.title}" },
        onDismiss = { editingSlot = null },
        detents = listOf(MochiSheetDetent.Medium),
      ) { slot ->
        var urlInput by remember(slot) { mutableStateOf(ParcelIdentityLauncher.getSavedUrl(context, slot)) }
        val savedRule = remember(slot) { ParcelIdentityLauncher.getSameOriginRule(context, slot) }
        var sameOriginFrom by remember(slot) { mutableStateOf(savedRule.first) }
        var sameOriginTo by remember(slot) { mutableStateOf(savedRule.second) }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          MochiText(
            text = "${slot.subtitle}。请粘贴以 https:// 开头的官方页面链接，配置仅保存在本机。",
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
          MochiTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            placeholder = "官方 H5 链接 (https://...)",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (slot == ParcelIdentitySlot.PINDUODUO) {
            MochiTextField(
              value = sameOriginFrom,
              onValueChange = { sameOriginFrom = it },
              placeholder = "可选：跨域接口前缀",
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            MochiTextField(
              value = sameOriginTo,
              onValueChange = { sameOriginTo = it },
              placeholder = "可选：同源代理前缀",
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            MochiButton(
              onClick = { editingSlot = null },
              style = MochiButtonStyle.Tonal,
              modifier = Modifier.weight(1f),
            ) {
              MochiText("取消")
            }
            MochiButton(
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
              modifier = Modifier.weight(1f),
            ) {
              MochiText("保存并打开")
            }
          }
        }
      }
    }
  }
}
