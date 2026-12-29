package com.togouni.app.hub

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.togouni.app.card.CampusCardSheetContent
import com.togouni.app.card.PayCodeOverlay
import com.togouni.app.timetable.JwxsLoginSheetContent
import com.togouni.connector.wxykt.PayCodeSocketClient
import com.togouni.core.designsystem.components.DynamicHealthShieldIcon
import com.togouni.core.designsystem.components.LocalTguOverlayBackdrop
import com.togouni.core.designsystem.components.LocalTguOverlayBackdropDemand
import com.togouni.core.designsystem.components.LocalTguSurfaceVisualStyle
import com.togouni.core.designsystem.components.ShieldHealthState
import com.togouni.core.designsystem.components.TguDemandBackdropBox
import com.togouni.core.designsystem.components.TguOverlayBackdropDemand
import com.togouni.core.designsystem.components.TguMochiDialog
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTabScaffold
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.components.TguNavIds
import com.togouni.core.designsystem.components.TguSurfaceVisualStyle
import com.togouni.core.designsystem.components.TguTopBar
import com.togouni.core.designsystem.components.resolveAdaptiveColumns
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.resolveTguNavPageTransition
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.TodayWidgetType
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * Strips shell-owned root sheet/dialog visibility flags so [MainActivity] and [TguAppShell]'s
 * navigation/tab tree never recompose on frame 0 when opening/closing root overlays (such as
 * Diagnostics "服务连接状态", Personalization, Notification Settings, Widget Customizer, Help,
 * JWXS Login, Campus Card, or Chaoxing quick sheets). Keeps `isPayCodeOpen` because
 * [MochiNavHost] binds `predictiveBack = !state.isPayCodeOpen`.
 */
internal fun TguHubUiState.withoutRootSheetModalFlags(): TguHubUiState =
  if (
    !isPersonalizationOpen &&
    !isNotificationSettingsOpen &&
    !isWidgetCustomizerOpen &&
    widgetCustomizerInitialTab == 0 &&
    widgetCustomizerRequestSeq == 0 &&
    !isDiagnosticsOpen &&
    activeHelpTab == null &&
    !isJwxsLoginOpen &&
    !isCampusCardOpen &&
    !isChaoxingOpen
  ) {
    this
  } else {
    copy(
      isPersonalizationOpen = false,
      isNotificationSettingsOpen = false,
      isWidgetCustomizerOpen = false,
      widgetCustomizerInitialTab = 0,
      widgetCustomizerRequestSeq = 0,
      isDiagnosticsOpen = false,
      activeHelpTab = null,
      isJwxsLoginOpen = false,
      isCampusCardOpen = false,
      isChaoxingOpen = false,
    )
  }

@Composable
fun TguAppShell(
  state: TguHubUiState,
  payCodeSocketClientProvider: () -> PayCodeSocketClient,
  navActions: TguNavAndPrefsActions,
  jwxsActions: TguJwxsActions,
  cardActions: TguCardAndPayActions,
  ujingActions: TguUjingActions,
  chaoxingActions: TguChaoxingActions,
  parcelActions: TguParcelActions = TguParcelActions(),
  overlayStateFlow: StateFlow<TguHubUiState>? = null,
) {
  val nav = rememberMochiNavigator(TguRoutes.ROOT)
  val tabEntries = remember { TguTab.entries }
  var selectedTabIndex by rememberSaveable { mutableIntStateOf(state.selectedTab.ordinal) }
  var lastSyncedVmTab by remember { mutableStateOf(state.selectedTab) }
  val toastState = rememberMochiToastState()

  val latestState by rememberUpdatedState(state)
  val latestOnSelectTab by rememberUpdatedState(navActions.onSelectTab)
  val latestOnDismissSecondary by rememberUpdatedState(navActions.onDismissSecondaryService)

  // Single-direction ViewModel -> tab index sync (ignores stale emissions from rapid taps)
  LaunchedEffect(state.selectedTab) {
    if (state.selectedTab != lastSyncedVmTab) {
      lastSyncedVmTab = state.selectedTab
      selectedTabIndex = state.selectedTab.ordinal
    }
  }

  // Single-direction ViewModel -> MochiNavigator push/pop sync
  LaunchedEffect(state.activeSecondaryService) {
    val target = state.activeSecondaryService
    val currentRoute = nav.current
    if (target != null) {
      val expected = TguRoutes.serviceRoute(target)
      if (currentRoute != expected) {
        if (currentRoute != TguRoutes.ROOT) {
          nav.popToRootImmediately()
        }
        nav.push(expected)
      }
    } else if (currentRoute != TguRoutes.ROOT) {
      nav.popToRootImmediately()
    }
  }

  // Single-direction MochiNavigator pop -> ViewModel cleanup sync (no bidirectional loop)
  var hadSecondaryRoute by remember { mutableStateOf(false) }
  LaunchedEffect(nav.current) {
    val atRoot = nav.current == TguRoutes.ROOT
    if (!atRoot) {
      hadSecondaryRoute = true
    } else if (hadSecondaryRoute) {
      hadSecondaryRoute = false
      if (latestState.activeSecondaryService != null) {
        latestOnDismissSecondary()
      }
    }
  }

  // Global cross-route MochiToastHost driven by ViewModel statusBanner
  LaunchedEffect(state.statusBanner) {
    val msg = state.statusBanner
    if (!msg.isNullOrBlank()) {
      toastState.show(msg)
      delay(2_800L)
      navActions.onDismissBanner()
    }
  }

  val mochiTabItems = remember {
    persistentListOf(
      MochiTabItem(
        label = TguTab.TODAY.label,
        selectedIcon = { tint -> TguIcon(TguIconNames.TODAY, contentDescription = null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.TODAY, contentDescription = null, tint = tint) },
      MochiTabItem(
        label = TguTab.TIMETABLE.label,
        selectedIcon = { tint -> TguIcon(TguIconNames.TIMETABLE, contentDescription = null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.TIMETABLE, contentDescription = null, tint = tint) },
      MochiTabItem(
        label = TguTab.CAMPUS.label,
        selectedIcon = { tint -> TguIcon(TguIconNames.CAMPUS, contentDescription = null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.CAMPUS, contentDescription = null, tint = tint) },
      MochiTabItem(
        label = TguTab.SETTINGS.label,
        selectedIcon = { tint -> TguIcon(TguIconNames.SETTINGS, contentDescription = null, tint = tint, style = MochiIconStyle.Filled) },
      ) { tint -> TguIcon(TguIconNames.SETTINGS, contentDescription = null, tint = tint) },
    )
  }

  val tabBarBehavior = remember { MochiTabBarDefaults.iconOnlyBehavior(selectedLabelOnly = true) }

  val surfaceVisualStyle = remember(state.visualPerformanceTier) {
    TguSurfaceVisualStyle(
      wallpaperActive = false,
      cardBlurDp = 0f,
      cardOpacity = 1f,
      performanceTier = state.visualPerformanceTier,
    )
  }

  val groupedBg = MochiDefaults.groupedBackground()
  val shellBackdropSafe = state.activeSecondaryService != CampusConnectorId.PARCEL
  val shellOverlayBackdrop = if (MochiTheme.materials.sheetGlass != null || MochiTheme.materials.alertGlass != null) {
    rememberMochiBackdrop(groupedBg)
  } else {
    null
  }
  val shellOverlayDemand = remember { TguOverlayBackdropDemand() }

  CompositionLocalProvider(
    LocalTguSurfaceVisualStyle provides surfaceVisualStyle,
    LocalTguOverlayBackdrop provides if (shellBackdropSafe) shellOverlayBackdrop else null,
    LocalTguOverlayBackdropDemand provides if (shellBackdropSafe && shellOverlayBackdrop != null) shellOverlayDemand else null,
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(groupedBg),
    ) {
      // windowGlass = false keeps WebView routes Vulkan-safe while non-Parcel routes capture
      // shellOverlayBackdrop strictly on demand (only when a root sheet/dialog is mounted),
      // avoiding permanent full-screen offscreen layers over root tabs & secondary workbenches.
      val reduceMotion = mochiReduceMotion()
      val navPageTransition = remember(state.visualPerformanceTier, reduceMotion) {
        resolveTguNavPageTransition(state.visualPerformanceTier, reduceMotion)
      }
      TguDemandBackdropBox(
        backdrop = shellOverlayBackdrop,
        demand = shellOverlayDemand,
        enabled = shellBackdropSafe,
        modifier = Modifier.fillMaxSize(),
      ) {
        CompositionLocalProvider(LocalMochiBackdrop provides null) {
          MochiNavHost(
            navigator = nav,
            defaultTransition = navPageTransition,
            windowGlass = false,
            predictiveBack = !state.isPayCodeOpen,
            modifier = Modifier.fillMaxSize(),
          ) { route ->
        val serviceId = TguRoutes.parseService(route)
        if (serviceId != null) {
          TguSecondaryRouteContent(
            activeService = serviceId,
            state = state,
            onNavigateBack = {
              if (nav.canPop) nav.pop() else navActions.onDismissSecondaryService()
            },
            navActions = navActions,
            jwxsActions = jwxsActions,
            cardActions = cardActions,
            ujingActions = ujingActions,
            chaoxingActions = chaoxingActions,
            parcelActions = parcelActions,
            onJumpToTimetable = {
              navActions.onDismissSecondaryService()
              selectedTabIndex = TguTab.TIMETABLE.ordinal
              lastSyncedVmTab = TguTab.TIMETABLE
              latestOnSelectTab(TguTab.TIMETABLE.id)
            },
          )
        } else {
          TguMochiTabScaffold(
            items = mochiTabItems,
            selectedIndex = selectedTabIndex,
            onSelect = { index ->
              val target = tabEntries.getOrNull(index) ?: return@TguMochiTabScaffold
              selectedTabIndex = index
              lastSyncedVmTab = target
              if (latestState.selectedTab != target) {
                latestOnSelectTab(target.id)
              }
            },
            behavior = tabBarBehavior,
            topBar = { tabIndex ->
              val currentTab = tabEntries[tabIndex.coerceIn(0, tabEntries.lastIndex)]
              TguMainTopBarHost(
                tab = currentTab,
                shieldState = state.shieldState,
                isJwxsLoading = state.jwxsLoading,
                onToggleDiagnostics = navActions.onToggleDiagnostics,
                onToggleWidgetCustomizer = navActions.onToggleWidgetCustomizer,
                onOpenHelp = navActions.onOpenHelp,
                onTriggerJwxsSync = jwxsActions.onTriggerJwxsSync,
              )
            },
          ) { tabIndex ->
            val currentTab = tabEntries[tabIndex.coerceIn(0, tabEntries.lastIndex)]
            val bottomPadding = MochiTabScaffoldDefaults.contentBottomPadding()
            val contentPadding = PaddingValues(
              start = 16.dp,
              end = 16.dp,
              top = 12.dp,
              bottom = bottomPadding,
            )
            BoxWithConstraints(
              modifier = Modifier
                .fillMaxSize()
                .background(MochiDefaults.groupedBackground()),
            ) {
                val adaptiveColumns = resolveAdaptiveColumns(maxWidth, state.layoutMode)
                when (currentTab) {
                  TguTab.TODAY -> TodayTab(
                    state = state,
                    columns = adaptiveColumns,
                    contentPadding = contentPadding,
                    onOpenPayCode = cardActions.onOpenPayCode,
                    onOpenAuthCode = cardActions.onOpenAuthCode,
                    onOpenCampusCard = cardActions.onOpenCampusCard,
                    onCycleCampusCardMode = navActions.onCycleCampusCardMode,
                    onOpenWidgetCustomizer = { navActions.onOpenWidgetCustomizerTab(0) },
                    onOpenQuickActionCustomizer = { navActions.onOpenWidgetCustomizerTab(1) },
                    onTriggerQuickAction = navActions.onTriggerTodayQuickAction,
                    onOpenUjing = ujingActions.onOpenUjing,
                    onQuickScanUjing = ujingActions.onQuickScanUjing,
                    onOpenChaoxing = {
                      chaoxingActions.onSelectChaoxingSection(0)
                      navActions.onOpenSecondaryService(CampusConnectorId.CHAOXING)
                    },
                    onOpenParcel = { navActions.onOpenSecondaryService(CampusConnectorId.PARCEL) },
                    onOpenTimetable = {
                      selectedTabIndex = TguTab.TIMETABLE.ordinal
                      lastSyncedVmTab = TguTab.TIMETABLE
                      latestOnSelectTab(TguTab.TIMETABLE.id)
                    },
                    onOpenSecondaryService = navActions.onOpenSecondaryService,
                    onShowBanner = navActions.onShowBanner,
                  )
                  TguTab.TIMETABLE -> TimetableTab(
                    state = state,
                    layoutMode = state.layoutMode,
                    contentPadding = contentPadding,
                    onSelectWeek = navActions.onSelectWeek,
                    onCalibrateCurrentWeek = navActions.onCalibrateCurrentWeek,
                    onSelectViewMode = navActions.onSelectTimetableView,
                    onRequestImport = jwxsActions.onTriggerJwxsSync,
                    onSaveCourseOverride = jwxsActions.onSaveCourseOverride,
                    onDeleteCourseOverride = jwxsActions.onDeleteCourseOverride,
                    onRestoreOfficialCourse = jwxsActions.onRestoreOfficialCourse,
                    onWeekPickerOpenChange = {},
                  )
                  TguTab.CAMPUS -> CampusHubTab(
                    state = state,
                    columns = adaptiveColumns,
                    contentPadding = contentPadding,
                    onConnectorClick = { desc -> navActions.onOpenSecondaryService(desc.id) },
                    onOpenPayCode = cardActions.onOpenPayCode,
                    onOpenAuthCode = cardActions.onOpenAuthCode,
                    onQuickScanUjing = ujingActions.onQuickScanUjing,
                    onTriggerJwxsSync = jwxsActions.onTriggerJwxsSync,
                    onOpenDiagnostics = { navActions.onToggleDiagnostics(true) },
                  )
                  TguTab.SETTINGS -> SettingsTab(
                    state = state,
                    currentColumns = adaptiveColumns,
                    contentPadding = contentPadding,
                    onOpenPersonalization = { navActions.onTogglePersonalization(true) },
                    onOpenNotificationSettings = { navActions.onToggleNotificationSettings(true) },
                    onToggleChaoxingShowOverdue = navActions.onToggleChaoxingShowOverdue,
                    onTogglePayCodeAntiScreenshot = navActions.onTogglePayCodeAntiScreenshot,
                    onToggleDeveloperMode = navActions.onToggleDeveloperMode,
                    onShowBanner = navActions.onShowBanner,
                  )
                }
            }
          }
        }
      }
        }
      }

      // Isolate all root modal overlays into a sibling composable collecting overlayStateFlow so
      // opening Diagnostics ("服务连接状态"), Personalization, Notification Settings, Widget
      // Customizer, Help, or quick sheets never recomposes MochiNavHost or the active tab body.
      val selectTimetableTab = remember(latestOnSelectTab) {
        {
          selectedTabIndex = TguTab.TIMETABLE.ordinal
          lastSyncedVmTab = TguTab.TIMETABLE
          latestOnSelectTab(TguTab.TIMETABLE.id)
        }
      }
      TguRootOverlaysHost(
        fallbackState = state,
        overlayStateFlow = overlayStateFlow,
        payCodeSocketClientProvider = payCodeSocketClientProvider,
        navActions = navActions,
        jwxsActions = jwxsActions,
        cardActions = cardActions,
        ujingActions = ujingActions,
        chaoxingActions = chaoxingActions,
        onSelectTimetableTab = selectTimetableTab,
      )

      // Root cross-route toast host (survives route pops & sheets)
      MochiToastHost(toastState)
    }
  }
}

@Composable
private fun TguRootOverlaysHost(
  fallbackState: TguHubUiState,
  overlayStateFlow: StateFlow<TguHubUiState>?,
  payCodeSocketClientProvider: () -> PayCodeSocketClient,
  navActions: TguNavAndPrefsActions,
  jwxsActions: TguJwxsActions,
  cardActions: TguCardAndPayActions,
  ujingActions: TguUjingActions,
  chaoxingActions: TguChaoxingActions,
  onSelectTimetableTab: () -> Unit,
) {
  val state = if (overlayStateFlow != null) {
    overlayStateFlow.collectAsStateWithLifecycle().value
  } else {
    fallbackState
  }

  // In-window full-screen PayCode / AuthCode overlay sits strictly ABOVE MochiNavHost.
  PayCodeOverlay(
    visible = state.isPayCodeOpen,
    mode = state.payCodeMode,
    batch = state.payCodeBatch,
    isLoading = state.payCodeLoading,
    errorMessage = state.payCodeError,
    antiScreenshotEnabled = state.payCodeAntiScreenshot,
    socketClientProvider = payCodeSocketClientProvider,
    onSelectMode = cardActions.onSelectCampusCodeMode,
    onForceRefreshBatch = cardActions.onForceRefreshPayCode,
    onOpenCardLogin = {
      cardActions.onDismissPayCode()
      if (state.activeSecondaryService != CampusConnectorId.WXYKT) {
        navActions.onOpenSecondaryService(CampusConnectorId.WXYKT)
      }
    },
    onPaymentSuccess = cardActions.onRefreshWxykt,
    onDismiss = cardActions.onDismissPayCode,
  )

  // Pure Mochi Appearance & Performance Sheet
  val adaptiveCols = resolveAdaptiveColumns(
    maxWidth = LocalConfiguration.current.screenWidthDp.dp,
    layoutMode = state.layoutMode,
  )
  TguMochiSheet(
    visible = state.isPersonalizationOpen,
    title = "外观与性能",
    onDismiss = { navActions.onTogglePersonalization(false) },
  ) {
    PersonalizationSheetContent(
      state = state,
      currentColumns = adaptiveCols,
      onSelectTheme = navActions.onSelectTheme,
      onTogglePureBlackDark = navActions.onTogglePureBlackDark,
      onSelectFontFamily = navActions.onSelectFontFamily,
      onSelectLayoutMode = navActions.onSelectLayoutMode,
      onSelectPerformanceTier = navActions.onSelectPerformanceTier,
    )
  }

  // Pure Mochi Service Diagnostics Sheet
  TguMochiSheet(
    visible = state.isDiagnosticsOpen,
    title = "服务连接状态",
    onDismiss = { navActions.onToggleDiagnostics(false) },
  ) {
    DiagnosticsSheetContent(
      state = state,
      onRefreshDiagnostics = navActions.onRunLiveDiagnostics,
      onConnectorClick = { connectorId ->
        navActions.onToggleDiagnostics(false)
        navActions.onOpenSecondaryService(connectorId)
      },
    )
  }

  // Contextual Help Dialog (Pure MochiDialog)
  TabHelpDialog(
    tab = state.activeHelpTab,
    onDismiss = navActions.onDismissHelp,
  )

  // Pure Mochi Notification & Background Sync Sheet
  TguMochiSheet(
    visible = state.isNotificationSettingsOpen,
    title = "通知与提醒",
    onDismiss = { navActions.onToggleNotificationSettings(false) },
  ) {
    NotificationSettingsSheetContent(
      state = state,
      onToggleReminder = navActions.onToggleReminder,
      onToggleExamReminder = navActions.onToggleExamReminder,
      onToggleElectricityAlert = navActions.onToggleElectricityAlert,
      onToggleUjingBalanceAlert = navActions.onToggleUjingBalanceAlert,
      onToggleChaoxingAlert = navActions.onToggleChaoxingAlert,
      onToggleBackgroundSync = navActions.onToggleBackgroundSync,
    )
  }

  // Pure Mochi Home Customizer Sheet ("自定义主页")
  TguMochiSheet(
    visible = state.isWidgetCustomizerOpen,
    title = "自定义主页",
    reopenKey = state.widgetCustomizerRequestSeq,
    onDismiss = { navActions.onToggleWidgetCustomizer(false) },
  ) {
    HomeWidgetCustomizerSheetContent(
      widgets = state.todayWidgets,
      quickActions = state.todayQuickActions,
      initialTab = state.widgetCustomizerInitialTab,
      requestSeq = state.widgetCustomizerRequestSeq,
      onToggleEnabled = navActions.onToggleWidgetEnabled,
      onToggleSize = navActions.onToggleWidgetSize,
      onMoveWidget = navActions.onMoveWidget,
      onAddQuickAction = navActions.onAddTodayQuickAction,
      onRemoveQuickAction = navActions.onRemoveTodayQuickAction,
      onMoveQuickAction = navActions.onMoveTodayQuickAction,
      onResetDefaults = navActions.onResetWidgets,
      onSetStyle = navActions.onSetWidgetStyle,
      onTogglePeekSection = navActions.onToggleWidgetPeekSection,
      onApplyPreset = navActions.onApplyWidgetPreset,
    )
  }

  // Pure Mochi JWXS Login Sheet
  TguMochiSheet(
    visible = state.isJwxsLoginOpen,
    title = "登录天工大教务",
    onDismiss = jwxsActions.onDismissJwxsLogin,
  ) {
    JwxsLoginSheetContent(
      initialStudentId = state.jwxsAcademic.rememberedStudentId.ifBlank { state.savedJwxsStudentId },
      challenge = state.jwxsChallenge,
      isLoading = state.jwxsLoading,
      errorMessage = state.jwxsError,
      keepAliveEnabled = state.jwxsKeepAliveEnabled,
      rememberCredentialsEnabled = state.jwxsRememberCredentials,
      rememberedPassword = state.jwxsAcademic.rememberedPassword,
      savedCookieHeader = state.jwxsSavedCookieHeader,
      developerModeEnabled = state.developerModeEnabled,
      onToggleKeepAlive = jwxsActions.onToggleJwxsKeepAlive,
      onToggleRememberCredentials = jwxsActions.onToggleJwxsRememberCredentials,
      onRefreshCaptcha = jwxsActions.onRefreshJwxsCaptcha,
      onSubmitLogin = jwxsActions.onSubmitJwxsLogin,
      onSubmitCookieLogin = jwxsActions.onSubmitJwxsCookieLogin,
    )
  }

  // Pure Mochi Campus Card Sheet (fallback quick-sheet when opened outside secondary route)
  TguMochiSheet(
    visible = state.isCampusCardOpen,
    title = "校园一卡通",
    onDismiss = cardActions.onDismissCampusCard,
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height((LocalConfiguration.current.screenHeightDp * 0.68f).dp),
    ) {
      CampusCardSheetContent(
        initialAccount = state.savedWxyktAccountId.ifBlank { state.savedJwxsStudentId },
        initialSection = state.campusCardLastSection,
        onSectionChanged = cardActions.onSelectCampusCardSection,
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
        onOpenPayCode = {
          cardActions.onDismissCampusCard()
          cardActions.onOpenPayCode()
        },
        onOpenAuthCode = {
          cardActions.onDismissCampusCard()
          cardActions.onOpenAuthCode()
        },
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

  // Pure Mochi Chaoxing Quick Sheet (non-nested fallback whenever opened outside secondary route)
  TguMochiSheet(
    visible = state.isChaoxingOpen,
    title = "超星学习通",
    onDismiss = chaoxingActions.onDismissChaoxing,
    actions = if (state.isChaoxingAuthenticated) {
      {
        MochiBarIconButton(
          onClick = chaoxingActions.onRefreshChaoxing,
          enabled = !state.chaoxingLoading,
        ) {
          if (state.chaoxingLoading) {
            MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
          } else {
            TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新学习通")
          }
        }
      }
    } else {
      null
    },
  ) {
    TodayWidgetPeekSheetContent(
      widgetType = TodayWidgetType.CHAOXING_TODO,
      state = state,
      upcoming = null,
      onDismiss = chaoxingActions.onDismissChaoxing,
      onOpenPayCode = cardActions.onOpenPayCode,
      onOpenAuthCode = cardActions.onOpenAuthCode,
      onQuickScanUjing = ujingActions.onQuickScanUjing,
      onOpenTimetable = {
        chaoxingActions.onDismissChaoxing()
        onSelectTimetableTab()
      },
      onOpenSecondaryService = { serviceId ->
        chaoxingActions.onDismissChaoxing()
        chaoxingActions.onSelectChaoxingSection(0)
        navActions.onOpenSecondaryService(serviceId)
      },
      onShowBanner = navActions.onShowBanner,
    )
  }
}

@Composable
private fun TguMainTopBarHost(
  tab: TguTab,
  shieldState: ShieldHealthState,
  isJwxsLoading: Boolean = false,
  onToggleDiagnostics: (Boolean) -> Unit,
  onToggleWidgetCustomizer: (Boolean) -> Unit,
  onOpenHelp: (TguTab) -> Unit,
  onTriggerJwxsSync: () -> Unit,
) {
  TguTopBar(
    title = tab.topBarTitle,
    trailingActions = {
      TguMochiSegmentContent(
        targetState = tab,
        direction = 0,
        allowScale = true,
        contentAlignment = androidx.compose.ui.Alignment.CenterEnd,
        label = "topbar_trailing_actions",
      ) { activeTab ->
        androidx.compose.foundation.layout.Row(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
          when (activeTab) {
            TguTab.TODAY -> {
              DynamicHealthShieldIcon(
                state = shieldState,
                onClick = { onToggleDiagnostics(true) },
              )
              MochiBarGroup(navId = TguNavIds.TRAILING_GROUP) {
                MochiBarGroupItem(
                  onClick = { onToggleWidgetCustomizer(true) },
                  navId = TguNavIds.ACTION_PRIMARY,
                  contentKey = "today.customize",
                ) {
                  TguIcon(
                    name = TguIconNames.SLIDERS,
                    contentDescription = "自定义主页摘要",
                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                  )
                }
                MochiBarGroupItem(
                  onClick = { onOpenHelp(TguTab.TODAY) },
                  navId = TguNavIds.ACTION_SECONDARY,
                  contentKey = "today.help",
                ) {
                  TguIcon(
                    name = TguIconNames.HELP,
                    contentDescription = "今日页帮助",
                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
            TguTab.TIMETABLE -> {
              MochiBarGroup(navId = TguNavIds.TRAILING_GROUP) {
                MochiBarGroupItem(
                  onClick = onTriggerJwxsSync,
                  enabled = !isJwxsLoading,
                  navId = TguNavIds.ACTION_PRIMARY,
                  contentKey = "timetable.sync",
                ) {
                  if (isJwxsLoading) {
                    MochiProgressRing(
                      progress = null,
                      size = 18.dp,
                      strokeWidth = 2.dp,
                    )
                  } else {
                    TguIcon(
                      name = TguIconNames.REFRESH,
                      contentDescription = "同步课表",
                      tint = MochiTheme.colorScheme.primary,
                    )
                  }
                }
                MochiBarGroupItem(
                  onClick = { onOpenHelp(TguTab.TIMETABLE) },
                  navId = TguNavIds.ACTION_SECONDARY,
                  contentKey = "timetable.help",
                ) {
                  TguIcon(
                    name = TguIconNames.HELP,
                    contentDescription = "课表页帮助",
                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
            TguTab.CAMPUS -> {
              MochiBarIconButton(
                onClick = { onOpenHelp(TguTab.CAMPUS) },
                navId = TguNavIds.ACTION_SECONDARY,
                contentKey = "campus.help",
              ) {
                TguIcon(
                  name = TguIconNames.HELP,
                  contentDescription = "校园服务帮助",
                  tint = MochiTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            TguTab.SETTINGS -> Unit
          }
        }
      }
    },
  )
}

@Composable
private fun DiagnosticsSheetContent(
  state: TguHubUiState,
  onRefreshDiagnostics: () -> Unit,
  onConnectorClick: (CampusConnectorId) -> Unit,
) {
  val colors = MochiTheme.colorScheme
  val totalCount = state.connectorHealth.size
  val healthyCount = remember(state.connectorHealth) {
    state.connectorHealth.count { it.status == ConnectorStatus.HEALTHY }
  }
  val attentionCount = remember(state.connectorHealth) {
    state.connectorHealth.count {
      it.status == ConnectorStatus.SESSION_EXPIRED ||
        it.status == ConnectorStatus.DEGRADED ||
        it.status == ConnectorStatus.ERROR
    }
  }
  val (eyebrow, eyebrowTone, subtitle) = when (state.shieldState) {
    ShieldHealthState.OK -> Triple("连接正常", TguMochiTone.SUCCESS, "已连接的校园服务均运行正常")
    ShieldHealthState.WARNING -> Triple("需重新登录", TguMochiTone.WARNING, "有 $attentionCount 项服务登录态过期或受限，点击即可处理")
    ShieldHealthState.ERROR -> Triple("存在异常", TguMochiTone.ERROR, "有 $attentionCount 项服务连接异常，请检查网络或重新登录")
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    TguMochiSheetHeroStage(
      eyebrow = eyebrow,
      eyebrowTone = eyebrowTone,
      headline = "$healthyCount / $totalCount 已连接",
      subtitle = subtitle,
    )

    TguMochiListSection(
      header = "各项校园服务",
      footer = "点击任意服务可直接进入对应工作台刷新或重新登录。",
    ) {
      state.connectorHealth.forEach { item ->
        val syncAge = formatSyncAge(item.lastSyncedEpochMs)
        val cleanSummary = item.summary.trim().replace('\n', ' ')
        val subtitleText = when {
          cleanSummary.isNotBlank() && syncAge != null -> "$cleanSummary · $syncAge"
          cleanSummary.isNotBlank() -> cleanSummary
          syncAge != null -> "上次同步 $syncAge"
          else -> null
        }
        val chipTone = when (item.status) {
          ConnectorStatus.HEALTHY, ConnectorStatus.NOT_CONFIGURED -> null
          ConnectorStatus.SESSION_EXPIRED, ConnectorStatus.DEGRADED -> TguMochiTone.WARNING
          ConnectorStatus.ERROR -> TguMochiTone.ERROR
        }
        val label = statusLabel(item.status)
        TguMochiListRow(
          title = item.displayName,
          subtitle = subtitleText,
          value = if (chipTone == null) label else null,
          status = chipTone?.let { tone ->
            { TguMochiStatusChip(text = label, tone = tone) }
          },
          leadingStyle = MochiListLeadingStyle.Symbol,
          leading = {
            TguIcon(
              name = campusConnectorIconName(item.id),
              contentDescription = null,
              size = 20.dp,
              tint = colors.onSurfaceVariant,
            )
          },
          chevron = true,
          onClick = { onConnectorClick(item.id) },
        )
      }
    }

    MochiButton(
      onClick = onRefreshDiagnostics,
      enabled = !state.isDiagnosticsRefreshing,
      style = MochiButtonStyle.Filled,
      modifier = Modifier.fillMaxWidth(),
    ) {
      if (state.isDiagnosticsRefreshing) {
        MochiProgressRing(
          progress = null,
          size = 16.dp,
          strokeWidth = 2.dp,
          color = colors.onPrimary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text("正在检测连接…", maxLines = 1, softWrap = false)
      } else {
        Text("重新检测全部服务", maxLines = 1, softWrap = false)
      }
    }
  }
}

private fun formatSyncAge(epochMs: Long?): String? {
  if (epochMs == null || epochMs <= 0L) return null
  val diffSec = ((System.currentTimeMillis() - epochMs).coerceAtLeast(0L)) / 1000L
  return when {
    diffSec < 60L -> "刚刚更新"
    diffSec < 3600L -> "${diffSec / 60L} 分钟前"
    diffSec < 86400L -> "${diffSec / 3600L} 小时前"
    else -> "${diffSec / 86400L} 天前"
  }
}

@Composable
private fun TabHelpDialog(tab: TguTab?, onDismiss: () -> Unit) {
  var retainedTab by remember { mutableStateOf<TguTab?>(null) }
  if (tab != null) retainedTab = tab
  val displayTab = retainedTab
  val (title, body) = when (displayTab) {
    TguTab.TODAY -> "今日页说明" to (
      "右上角可查看服务健康状态或自定义主页结构与快捷操作按钮（长按快捷区也可直达）。\n" +
        "顶部「智能建议」自动聚焦当下最紧急的课程、洗衣或截止任务；「此刻待办」仅在有实时待处理事项时出现。\n" +
        "轻点居中「每日一言」可切换下一句，点击下方校园摘要任意行可速览详情或进入完整工作台。"
      )
    TguTab.TIMETABLE -> "课表说明" to (
      "以天工大教务系统（jwxs.tiangong.edu.cn）为唯一课表源，自动导入本学期课程、作息时间、当前教学周与考试安排。\n" +
        "支持周视图与日视图切换，点击周次胶囊可快速跳周或校准本周。"
      )
    TguTab.CAMPUS -> "校园服务说明" to (
      "聚合教务工作台、超星学习通、校园一卡通、U 净校园生活与校园快递五大服务。\n" +
        "点击服务卡片可进入全屏工作台，支持全屏右滑返回。"
      )
    TguTab.SETTINGS -> "设置说明" to "管理应用深浅色、纯黑深色画布、渲染与动效档位、分类通知与本机加密换机备份。"
    null -> "" to ""
  }

  TguMochiDialog(
    visible = tab != null,
    title = title,
    message = body,
    dismissOnOutsideTap = true,
    onDismissRequest = onDismiss,
    actions = persistentListOf(
      MochiDialogAction(label = "知道了", role = MochiDialogActionRole.Primary, onClick = onDismiss),
    ),
  )
}
