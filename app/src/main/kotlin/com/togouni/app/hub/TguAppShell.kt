package com.togouni.app.hub

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.togouni.app.card.CampusCardSheetContent
import com.togouni.app.card.PayCodeOverlay
import com.togouni.app.chaoxing.ChaoxingHubSheetContent
import com.togouni.app.timetable.JwxsLoginSheetContent
import com.togouni.app.ujing.UjingHubSheetContent
import com.togouni.connector.wxykt.PayCodeSocketClient
import com.togouni.core.designsystem.components.DynamicHealthShieldIcon
import com.togouni.core.designsystem.components.FloatingGlassNavBar
import com.togouni.core.designsystem.components.FloatingGlassSnackbar
import com.togouni.core.designsystem.components.GlassNavTab
import com.togouni.core.designsystem.components.LocalTguOverlayBanner
import com.togouni.core.designsystem.components.LocalTguSurfaceVisualStyle
import com.togouni.core.designsystem.components.ShieldHealthState
import com.togouni.core.designsystem.components.TguModalBottomSheet
import com.togouni.core.designsystem.components.TguOverlayBannerState
import com.togouni.core.designsystem.components.TguSheetHeightMode
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.components.TguSurfaceVisualStyle
import com.togouni.core.designsystem.components.TguTopBar
import com.togouni.core.designsystem.components.resolveAdaptiveColumns
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorStatus
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
) {
  val context = LocalContext.current
  val tier = state.visualPerformanceTier
  val hazeState = rememberHazeState()
  val wallpaperHazeState = rememberHazeState()
  val wallpaperBitmap by produceState<ImageBitmap?>(
    initialValue = null,
    key1 = state.customWallpaperPath,
    key2 = tier,
    key3 = if (tier.supportsPreBlurredWallpaper) state.wallpaperBlurDp.toInt() else -1,
  ) {
    value = if (tier.supportsPreBlurredWallpaper) {
      TguWallpaperStore.loadPreBlurredBitmap(context, state.customWallpaperPath, state.wallpaperBlurDp)
        ?: TguWallpaperStore.loadBitmap(state.customWallpaperPath)
    } else {
      TguWallpaperStore.loadBitmap(state.customWallpaperPath)
    }
  }
  val hasWallpaper = wallpaperBitmap != null
  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  var isWeekPickerOpen by remember { mutableStateOf(false) }

  // Auto-dismiss liquid-glass status banner cleanly after 2.8 seconds.
  LaunchedEffect(state.statusBanner) {
    if (state.statusBanner != null) {
      delay(2_800L)
      navActions.onDismissBanner()
    }
  }

  val navTabs = remember {
    listOf(
      GlassNavTab(
        id = TguTab.TODAY.id,
        label = TguTab.TODAY.label,
        selectedIcon = Icons.Rounded.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
      ),
      GlassNavTab(
        id = TguTab.TIMETABLE.id,
        label = TguTab.TIMETABLE.label,
        selectedIcon = Icons.Rounded.CalendarMonth,
        unselectedIcon = Icons.Outlined.CalendarMonth,
      ),
      GlassNavTab(
        id = TguTab.CAMPUS.id,
        label = TguTab.CAMPUS.label,
        selectedIcon = Icons.Rounded.GridView,
        unselectedIcon = Icons.Outlined.GridView,
      ),
      GlassNavTab(
        id = TguTab.SETTINGS.id,
        label = TguTab.SETTINGS.label,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
      ),
    )
  }

  val tabEntries = remember { TguTab.entries }
  val mainPagerState = rememberPagerState(
    initialPage = state.selectedTab.ordinal,
    pageCount = { tabEntries.size },
  )
  val pagerScope = rememberCoroutineScope()
  var pagerScrollJob by remember { mutableStateOf<Job?>(null) }
  var lastSyncedTab by remember { mutableStateOf(state.selectedTab) }
  var pendingTapTargetTab by remember { mutableStateOf<TguTab?>(null) }
  val latestSelectedTab by rememberUpdatedState(state.selectedTab)
  val latestOnSelectTab by rememberUpdatedState(navActions.onSelectTab)
  // Pure GPU-only directional entrance for non-adjacent jumps (e.g. 今日 <-> 设置):
  // keeps zero intermediate-tab composition while preserving continuous spatial motion.
  val crossJumpProgress = remember { Animatable(1f) }
  var crossJumpDirection by remember { mutableStateOf(1f) }
  val visualTabState = remember {
    derivedStateOf {
      pendingTapTargetTab ?: tabEntries[mainPagerState.targetPage.coerceIn(0, tabEntries.lastIndex)]
    }
  }

  fun navigateToTab(tab: TguTab) {
    val targetPage = tab.ordinal
    if (mainPagerState.currentPage == targetPage && pendingTapTargetTab == null) {
      lastSyncedTab = tab
      if (state.selectedTab != tab) navActions.onSelectTab(tab.id)
      return
    }
    pendingTapTargetTab = tab
    lastSyncedTab = tab
    pagerScrollJob?.cancel()
    pagerScrollJob = pagerScope.launch {
      try {
        val fromPage = mainPagerState.currentPage
        val distance = kotlin.math.abs(targetPage - fromPage)
        if (distance <= 1) {
          crossJumpProgress.snapTo(1f)
          mainPagerState.animateScrollToPage(
            page = targetPage,
            animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
          )
        } else {
          // Non-adjacent jump: skip composing heavy intermediate tabs, then play a crisp
          // GPU-only directional slide + fade so spatial continuity feels natural.
          crossJumpDirection = if (targetPage > fromPage) 1f else -1f
          crossJumpProgress.snapTo(0f)
          mainPagerState.scrollToPage(targetPage)
          crossJumpProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
          )
        }
      } finally {
        if (crossJumpProgress.value < 1f) crossJumpProgress.snapTo(1f)
        if (pendingTapTargetTab == tab) {
          pendingTapTargetTab = null
        }
        val settled = tabEntries.getOrNull(mainPagerState.currentPage) ?: tab
        lastSyncedTab = settled
        if (latestSelectedTab != settled) latestOnSelectTab(settled.id)
      }
    }
  }

  LaunchedEffect(mainPagerState) {
    snapshotFlow { mainPagerState.isScrollInProgress to mainPagerState.currentPage }
      .distinctUntilChanged()
      .collect { (scrolling, page) ->
        if (!scrolling) {
          pendingTapTargetTab = null
          val settled = tabEntries.getOrNull(page) ?: return@collect
          if (settled != lastSyncedTab) {
            lastSyncedTab = settled
            if (latestSelectedTab != settled) latestOnSelectTab(settled.id)
          }
        }
      }
  }

  LaunchedEffect(state.selectedTab) {
    if (state.selectedTab != lastSyncedTab) {
      navigateToTab(state.selectedTab)
    }
  }

  val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  val contentPadding = PaddingValues(
    start = 16.dp,
    end = 16.dp,
    top = 8.dp,
    bottom = 120.dp + navBarBottomPadding,
  )

  val surfaceVisualStyle = remember(hasWallpaper, state.cardBlurDp, state.cardOpacity, wallpaperHazeState, tier) {
    TguSurfaceVisualStyle(
      wallpaperActive = hasWallpaper,
      cardBlurDp = state.cardBlurDp,
      cardOpacity = state.cardOpacity,
      wallpaperHazeState = if (hasWallpaper && tier.supportsLiveCardGlass) wallpaperHazeState else null,
      performanceTier = tier,
    )
  }

  val hasOpenModalSheet = state.isPersonalizationOpen ||
    state.isNotificationSettingsOpen ||
    state.isDiagnosticsOpen ||
    state.isWidgetCustomizerOpen ||
    state.isJwxsLoginOpen ||
    state.isCampusCardOpen ||
    state.ujingHub.isOpen ||
    state.isChaoxingOpen ||
    isWeekPickerOpen

  CompositionLocalProvider(
    LocalTguPerformanceTier provides tier,
    LocalTguSurfaceVisualStyle provides surfaceVisualStyle,
  ) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background),
  ) {
    // Everything inside this Box feeds the floating liquid-glass nav bar & snackbar (skipped in LITE)
    Box(
      modifier = Modifier
        .fillMaxSize()
        .then(if (tier.supportsNavBarGlass) Modifier.hazeSource(hazeState) else Modifier),
    ) {
      if (wallpaperBitmap != null) {
        TguWallpaperBackdrop(
          bitmap = wallpaperBitmap!!,
          blurDp = state.wallpaperBlurDp,
          scrimAlpha = state.wallpaperScrimAlpha,
          isDark = isDark,
          tier = tier,
          wallpaperHazeState = wallpaperHazeState,
        )
      }

      Column(
        modifier = Modifier
          .fillMaxSize()
          .then(if (hasWallpaper) Modifier else Modifier.background(MaterialTheme.colorScheme.background)),
      ) {
      // Isolated TopBar wrapper so reading visualTabState never recomposes HorizontalPager or Wallpaper
      val topBarScrimModifier = if (hasWallpaper) {
        val scrimColor = MaterialTheme.colorScheme.background
        Modifier.background(
          Brush.verticalGradient(
            colors = listOf(
              scrimColor.copy(alpha = if (isDark) 0.68f else 0.78f),
              scrimColor.copy(alpha = if (isDark) 0.34f else 0.40f),
              Color.Transparent,
            ),
          ),
        )
      } else {
        Modifier
      }
      TguMainTopBarHost(
        visualTabState = visualTabState,
        shieldState = state.shieldState,
        isJwxsLoading = state.jwxsLoading,
        modifier = topBarScrimModifier,
        onToggleDiagnostics = navActions.onToggleDiagnostics,
        onToggleWidgetCustomizer = navActions.onToggleWidgetCustomizer,
        onOpenHelp = navActions.onOpenHelp,
        onTriggerJwxsSync = jwxsActions.onTriggerJwxsSync,
      )

      BoxWithConstraints(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
      ) {
        val adaptiveColumns = resolveAdaptiveColumns(maxWidth, state.layoutMode)

        HorizontalPager(
          state = mainPagerState,
          beyondViewportPageCount = 0,
          key = { tabEntries[it].id },
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
              val p = crossJumpProgress.value
              if (p < 0.999f) {
                translationX = crossJumpDirection * (1f - p) * 56.dp.toPx()
                alpha = 0.55f + 0.45f * p
              }
            },
        ) { page ->
          when (tabEntries[page]) {
            TguTab.TODAY -> TodayTab(
              state = state,
              columns = adaptiveColumns,
              contentPadding = contentPadding,
              onOpenPayCode = cardActions.onOpenPayCode,
              onOpenAuthCode = cardActions.onOpenAuthCode,
              onOpenCampusCard = cardActions.onOpenCampusCard,
              onCycleCampusCardMode = navActions.onCycleCampusCardMode,
              onOpenWidgetCustomizer = { navActions.onToggleWidgetCustomizer(true) },
              onOpenUjing = ujingActions.onOpenUjing,
              onQuickScanUjing = ujingActions.onQuickScanUjing,
              onOpenChaoxing = chaoxingActions.onOpenChaoxing,
              onOpenParcel = { navActions.onOpenSecondaryService(CampusConnectorId.PARCEL) },
              onOpenTimetable = { navigateToTab(TguTab.TIMETABLE) },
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
              onWeekPickerOpenChange = { isWeekPickerOpen = it },
            )
            TguTab.CAMPUS -> CampusHubTab(
              state = state,
              columns = adaptiveColumns,
              contentPadding = contentPadding,
              onConnectorClick = { desc -> navActions.onOpenSecondaryService(desc.id) },
              onOpenPayCode = cardActions.onOpenPayCode,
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

    // Isolated NavBar wrapper (gracefully hides while immersive secondary screen owns the dock)
    AnimatedVisibility(
      visible = state.activeSecondaryService == null,
      enter = if (tier == VisualPerformanceTier.LITE) {
        fadeIn(animationSpec = tween(150, easing = FastOutSlowInEasing))
      } else {
        fadeIn(animationSpec = TguMotion.effectsFast()) +
          slideInVertically(animationSpec = TguMotion.spatialSpec(tier)) { it / 2 }
      },
      exit = if (tier == VisualPerformanceTier.LITE) {
        fadeOut(animationSpec = tween(120, easing = FastOutSlowInEasing))
      } else {
        fadeOut(animationSpec = TguMotion.effectsFast()) +
          slideOutVertically(animationSpec = TguMotion.effectsFast()) { it / 2 }
      },
      modifier = Modifier.align(Alignment.BottomCenter),
    ) {
      TguMainNavBarHost(
        tabs = navTabs,
        visualTabState = visualTabState,
        hazeState = hazeState,
        onSelectTab = { id ->
          val target = tabEntries.firstOrNull { it.id == id } ?: return@TguMainNavBarHost
          navigateToTab(target)
        },
      )
    }

    // Immersive full-screen secondary service host (launched from CampusHubTab, sits below PayCodeOverlay)
    TguSecondaryHost(
      state = state,
      hasOpenModalSheet = hasOpenModalSheet,
      navActions = navActions,
      jwxsActions = jwxsActions,
      cardActions = cardActions,
      ujingActions = ujingActions,
      chaoxingActions = chaoxingActions,
      parcelActions = parcelActions,
      onJumpToTimetable = {
        navActions.onDismissSecondaryService()
        navigateToTab(TguTab.TIMETABLE)
      },
    )

    // In-window full-screen PayCode / AuthCode overlay (above both main shell and secondary host)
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
          cardActions.onOpenCampusCard()
        }
      },
      onPaymentSuccess = cardActions.onRefreshWxykt,
      onDismiss = cardActions.onDismissPayCode,
    )

    // Liquid-glass status pill floating cleanly above the floating liquid-glass nav bar
    // (delegated to active TguModalBottomSheet Dialog window or active TguSecondaryScaffold).
    FloatingGlassSnackbar(
      message = if (hasOpenModalSheet || state.activeSecondaryService != null) null else state.statusBanner,
      hazeState = if (tier.supportsNavBarGlass) hazeState else null,
      onDismiss = navActions.onDismissBanner,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .navigationBarsPadding()
        .padding(bottom = 94.dp, start = 20.dp, end = 20.dp),
    )
  }
  }

  val overlayBannerState = remember(state.statusBanner, navActions.onDismissBanner) {
    TguOverlayBannerState(message = state.statusBanner, onDismiss = navActions.onDismissBanner)
  }
  CompositionLocalProvider(LocalTguOverlayBanner provides overlayBannerState) {
  // Personalization Sheet (Unified Theme + Layout + Custom Wallpaper & Blur)
  if (state.isPersonalizationOpen) {
    TguModalBottomSheet(
      onDismissRequest = { navActions.onTogglePersonalization(false) },
      heightMode = TguSheetHeightMode.STANDARD_HUB,
    ) {
      val adaptiveCols = resolveAdaptiveColumns(
        maxWidth = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp,
        layoutMode = state.layoutMode,
      )
      PersonalizationSheetContent(
        state = state,
        currentColumns = adaptiveCols,
        sharedWallpaperBitmap = wallpaperBitmap,
        onSelectTheme = navActions.onSelectTheme,
        onSelectLayoutMode = navActions.onSelectLayoutMode,
        onSelectPerformanceTier = navActions.onSelectPerformanceTier,
        onPickWallpaper = navActions.onPickWallpaper,
        onClearWallpaper = navActions.onClearWallpaper,
        onUpdateWallpaperEffects = navActions.onUpdateWallpaperEffects,
      )
    }
  }

  // Notification & Background Sync Sheet (clean grouped modal matching PersonalizationSheet)
  if (state.isNotificationSettingsOpen) {
    TguModalBottomSheet(
      onDismissRequest = { navActions.onToggleNotificationSettings(false) },
      heightMode = TguSheetHeightMode.STANDARD_HUB,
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
  }

  // Pure Connector Health Diagnostics Sheet (with real-time live probe)
  if (state.isDiagnosticsOpen) {
    TguModalBottomSheet(
      onDismissRequest = { navActions.onToggleDiagnostics(false) },
      heightMode = TguSheetHeightMode.STANDARD_HUB,
    ) {
      DiagnosticsSheetContent(
        state = state,
        onRunLiveDiagnostics = navActions.onRunLiveDiagnostics,
        onConnectorClick = { connectorId ->
          when (connectorId) {
            CampusConnectorId.JWXS -> {
              navActions.onToggleDiagnostics(false)
              jwxsActions.onTriggerJwxsSync()
            }
            CampusConnectorId.WXYKT -> {
              navActions.onToggleDiagnostics(false)
              cardActions.onOpenCampusCard()
            }
            CampusConnectorId.UJING -> {
              navActions.onToggleDiagnostics(false)
              ujingActions.onOpenUjing()
            }
            CampusConnectorId.CHAOXING -> {
              navActions.onToggleDiagnostics(false)
              chaoxingActions.onOpenChaoxing()
            }
            CampusConnectorId.PARCEL -> {
              navActions.onToggleDiagnostics(false)
              navActions.onOpenSecondaryService(CampusConnectorId.PARCEL)
            }
          }
        },
      )
    }
  }

  // Customizable Today Home Widget Manager Sheet
  if (state.isWidgetCustomizerOpen) {
    TguModalBottomSheet(
      onDismissRequest = { navActions.onToggleWidgetCustomizer(false) },
      heightMode = TguSheetHeightMode.COMPACT_CONTENT,
    ) {
      HomeWidgetCustomizerSheetContent(
        widgets = state.todayWidgets,
        onToggleEnabled = navActions.onToggleWidgetEnabled,
        onToggleSize = navActions.onToggleWidgetSize,
        onMoveWidget = navActions.onMoveWidget,
        onResetDefaults = navActions.onResetWidgets,
        onSetStyle = navActions.onSetWidgetStyle,
        onTogglePeekSection = navActions.onToggleWidgetPeekSection,
        onApplyPreset = navActions.onApplyWidgetPreset,
      )
    }
  }

  // JWXS Login & Schedule Sync Sheet
  if (state.isJwxsLoginOpen) {
    TguModalBottomSheet(
      onDismissRequest = jwxsActions.onDismissJwxsLogin,
      heightMode = TguSheetHeightMode.COMPACT_CONTENT,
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
  }

  // WXYKT Campus Card Sheet
  if (state.isCampusCardOpen) {
    TguModalBottomSheet(
      onDismissRequest = cardActions.onDismissCampusCard,
      heightMode = TguSheetHeightMode.STANDARD_HUB,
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

  // Ujing V1.3 4-Appliance Campus Life Sheet (unified 84% height prevents Shower full-screen snap)
  if (state.ujingHub.isOpen) {
    TguModalBottomSheet(
      onDismissRequest = ujingActions.onDismissUjing,
      heightMode = TguSheetHeightMode.STANDARD_HUB,
    ) {
      UjingHubSheetContent(
        uiState = state.ujingHub,
        balance = state.ujingBalance,
        activeSession = state.activeUjingSession,
        savedDevices = state.ujingDevices,
        trackedMachines = state.ujingTrackedMachines,
        billHistory = state.ujingBillHistory,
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
  }

  // Pure-Compliant Chaoxing DDL & Notices Sheet
  if (state.isChaoxingOpen) {
    TguModalBottomSheet(
      onDismissRequest = chaoxingActions.onDismissChaoxing,
      heightMode = TguSheetHeightMode.STANDARD_HUB,
    ) {
      ChaoxingHubSheetContent(
        initialSection = state.chaoxingLastSection,
        onSectionChanged = chaoxingActions.onSelectChaoxingSection,
        isAuthenticated = state.isChaoxingAuthenticated,
        accountHint = state.chaoxingAccountHint,
        todos = state.chaoxingTodos,
        notices = state.chaoxingNotices,
        showOverdueUnsubmitted = state.chaoxingShowOverdueUnsubmitted,
        isLoading = state.chaoxingLoading,
        errorMessage = state.chaoxingError,
        onSubmitPasswordLogin = chaoxingActions.onSubmitChaoxingPasswordLogin,
        onOpenWebLogin = chaoxingActions.onOpenChaoxingWebLogin,
        onRefresh = chaoxingActions.onRefreshChaoxing,
        onLogout = chaoxingActions.onLogoutChaoxing,
        onOpenOfficialApp = chaoxingActions.onOpenOfficialChaoxing,
      )
    }
  }

  // Contextual "?" Help Dialog
  state.activeHelpTab?.let { helpTab ->
    TabHelpDialog(tab = helpTab, onDismiss = navActions.onDismissHelp)
  }
  }
}

@Composable
private fun TguWallpaperBackdrop(
  bitmap: ImageBitmap,
  blurDp: Float,
  scrimAlpha: Float,
  isDark: Boolean,
  tier: VisualPerformanceTier,
  wallpaperHazeState: dev.chrisbanes.haze.HazeState,
) {
  val blurMod = if (tier.supportsLiveWallpaperBlur && blurDp > 0.5f) {
    Modifier.blur(blurDp.dp)
  } else {
    Modifier
  }
  val effectiveScrim = if (tier == VisualPerformanceTier.LITE) {
    (scrimAlpha + 0.14f).coerceIn(0.24f, 0.72f)
  } else {
    scrimAlpha.coerceIn(0f, 0.65f)
  }
  val scrimColor = (if (isDark) Color.Black else Color.White)
    .copy(alpha = effectiveScrim)
  val hazeMod = if (tier.supportsLiveCardGlass) {
    Modifier.hazeSource(wallpaperHazeState)
  } else {
    Modifier
  }
  Box(
    modifier = Modifier
      .fillMaxSize()
      .then(hazeMod),
  ) {
    Image(
      bitmap = bitmap,
      contentDescription = null,
      contentScale = ContentScale.Crop,
      modifier = Modifier
        .fillMaxSize()
        .then(blurMod),
    )
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(scrimColor),
    )
  }
}

@Composable
private fun TguMainTopBarHost(
  visualTabState: androidx.compose.runtime.State<TguTab>,
  shieldState: ShieldHealthState,
  isJwxsLoading: Boolean = false,
  modifier: Modifier = Modifier,
  onToggleDiagnostics: (Boolean) -> Unit,
  onToggleWidgetCustomizer: (Boolean) -> Unit,
  onOpenHelp: (TguTab) -> Unit,
  onTriggerJwxsSync: () -> Unit,
) {
  val visualTab = visualTabState.value
  TguTopBar(
    title = visualTab.topBarTitle,
    modifier = modifier,
    trailingActions = {
      when (visualTab) {
        TguTab.TODAY -> {
          DynamicHealthShieldIcon(
            state = shieldState,
            onClick = { onToggleDiagnostics(true) },
          )
          IconButton(onClick = { onToggleWidgetCustomizer(true) }) {
            Icon(
              imageVector = Icons.Rounded.DashboardCustomize,
              contentDescription = "自定义主页小组件",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(onClick = { onOpenHelp(TguTab.TODAY) }) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
              contentDescription = "今日页帮助",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        TguTab.TIMETABLE -> {
          IconButton(onClick = onTriggerJwxsSync, enabled = !isJwxsLoading) {
            if (isJwxsLoading) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
              )
            } else {
              Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = "同步课表",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
          IconButton(onClick = { onOpenHelp(TguTab.TIMETABLE) }) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
              contentDescription = "课表页帮助",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        TguTab.CAMPUS -> {
          IconButton(onClick = { onOpenHelp(TguTab.CAMPUS) }) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
              contentDescription = "校园服务帮助",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        TguTab.SETTINGS -> Unit
      }
    },
  )
}

@Composable
private fun TguMainNavBarHost(
  tabs: List<GlassNavTab>,
  visualTabState: androidx.compose.runtime.State<TguTab>,
  hazeState: dev.chrisbanes.haze.HazeState,
  onSelectTab: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  FloatingGlassNavBar(
    tabs = tabs,
    selectedTabId = visualTabState.value.id,
    onSelectTab = onSelectTab,
    hazeState = hazeState,
    modifier = modifier,
  )
}

@Composable
private fun DiagnosticsSheetContent(
  state: TguHubUiState,
  onRunLiveDiagnostics: () -> Unit,
  onConnectorClick: (CampusConnectorId) -> Unit,
) {
  val overallSummary = when (state.shieldState) {
    ShieldHealthState.OK -> "所有校园服务连接正常"
    ShieldHealthState.WARNING -> "部分服务登录态过期或响应受限"
    ShieldHealthState.ERROR -> "部分校园服务连接异常，请检查网络或重新登录"
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 16.dp)
      .padding(bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    androidx.compose.material3.Surface(
      shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      contentColor = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          DynamicHealthShieldIcon(state = state.shieldState, onClick = {})
          Spacer(modifier = Modifier.width(10.dp))
          Column {
            Text(
              text = "服务连接状态",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
            Text(
              text = overallSummary,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Spacer(modifier = Modifier.width(8.dp))
        FilledTonalButton(
          onClick = onRunLiveDiagnostics,
          enabled = !state.isDiagnosticsRefreshing,
          shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
          if (state.isDiagnosticsRefreshing) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("刷新", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
          }
        }
      }
    }

    state.connectorHealth.forEach { item ->
      val syncAge = formatSyncAge(item.lastSyncedEpochMs)
      val actionable = item.id == CampusConnectorId.JWXS ||
        item.id == CampusConnectorId.WXYKT ||
        item.id == CampusConnectorId.UJING ||
        item.id == CampusConnectorId.CHAOXING ||
        item.id == CampusConnectorId.PARCEL
      androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
          .fillMaxWidth()
          .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
          .then(if (actionable) Modifier.clickable { onConnectorClick(item.id) } else Modifier),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = item.displayName,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
              text = if (syncAge != null) "${item.summary} · $syncAge" else item.summary,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.width(10.dp))
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TguStatusPill(
              label = statusLabel(item.status),
              dotColor = statusColor(item.status),
            )
            if (actionable) {
              Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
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
private fun TabHelpDialog(tab: TguTab, onDismiss: () -> Unit) {
  val (title, body) = when (tab) {
    TguTab.TODAY -> "今日页说明" to (
      "• 点击右上角「自定义主页」可自由开关小组件、调整顺序以及切换宽卡/小卡尺寸。\n" +
        "• 快捷操作栏支持一键呼出「校园码」（付款码/身份码）与「扫 U 净」直达扫码识别设备。\n" +
        "• 校园一卡通卡片右上角支持一键切换显示「余额 / 电费 / 本月收支」，点击卡片主体打开完整一卡通中心。\n" +
        "• 右上角盾牌实时指示校园服务连接状态（√ 正常 / ! 需注意 / × 异常），点击可查看详情并刷新。"
      )
    TguTab.TIMETABLE -> "课表说明" to (
      "• 严格以天工大教务系统（jwxs.tiangong.edu.cn）为唯一课表源，自动导入本学期课程、作息时间、当前教学周与考试安排。\n" +
        "• 支持「周视图」与「日视图」切换，点击周次胶囊可快速跳周或一键校准本周；课程与考试通知可在「设置 → 通知」中开启。"
      )
    TguTab.CAMPUS -> "校园服务说明" to (
      "• 聚合五大校园常用功能：教务系统、超星学习通、校园一卡通（离线校园码/电费直扣/消费统计）、U 净校园生活与快递聚合。\n" +
        "• 点击服务卡片可进入全屏功能页，支持左右滑动切换子页面与侧滑返回；今日页小组件点击后可快速预览关键信息。\n" +
        "• 快递聚合支持本机取件码看板、淘宝/菜鸟与拼多多官方身份码以及物流追踪。"
      )
    TguTab.SETTINGS -> "设置说明" to "管理应用深浅色、自定义壁纸与毛玻璃效果、分类通知与后台拉取、学习通作业显示以及隐私安全选项。"
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title, style = MaterialTheme.typography.titleLarge) },
    text = {
      Text(
        text = body,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("知道了") }
    },
    shape = MaterialTheme.shapes.large,
  )
}

@Composable
fun statusColor(status: ConnectorStatus): Color = when (status) {
  ConnectorStatus.HEALTHY -> MaterialTheme.tguSemanticColors.success
  ConnectorStatus.NOT_CONFIGURED -> MaterialTheme.colorScheme.primary
  ConnectorStatus.SESSION_EXPIRED -> MaterialTheme.tguSemanticColors.warning
  ConnectorStatus.DEGRADED -> MaterialTheme.tguSemanticColors.warning
  ConnectorStatus.ERROR -> MaterialTheme.colorScheme.error
}

fun statusLabel(status: ConnectorStatus): String = when (status) {
  ConnectorStatus.HEALTHY -> "正常"
  ConnectorStatus.NOT_CONFIGURED -> "待接入"
  ConnectorStatus.SESSION_EXPIRED -> "需重登"
  ConnectorStatus.DEGRADED -> "受限"
  ConnectorStatus.ERROR -> "异常"
}
