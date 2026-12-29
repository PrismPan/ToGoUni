package com.togouni.app.hub

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.togouni.app.AppContainer
import com.togouni.app.ujing.UjingHubState
import com.togouni.connector.chaoxing.ChaoxingSyncCoordinator
import com.togouni.connector.jwxs.JwxsLoginChallenge
import com.togouni.connector.jwxs.JwxsSyncCoordinator
import com.togouni.connector.parcel.ParcelCoordinator
import com.togouni.connector.ujing.UjingBleController
import com.togouni.connector.ujing.UjingRechargeItem
import com.togouni.connector.ujing.UjingSyncCoordinator
import com.togouni.connector.wxykt.ElectricityLevelDef
import com.togouni.connector.wxykt.ElectricityOption
import com.togouni.connector.wxykt.ElectricityRechargeCheckout
import com.togouni.connector.wxykt.WxyktSessionExpiredException
import com.togouni.connector.wxykt.WxyktSyncCoordinator
import com.togouni.core.data.CampusHubRepository
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.data.TguPreferencesStore
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.designsystem.components.ShieldHealthState
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguFontFamily
import com.togouni.core.designsystem.theme.TguThemeMode
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusCardWidgetMode
import com.togouni.core.model.CampusCodeMode
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.CourseSession
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.JwxsPlanModule
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.PendingAlipayElectricityBridge
import com.togouni.core.model.TodayQuickAction
import com.togouni.core.model.TodayQuickActionDefaults
import com.togouni.core.model.TodayWidgetConfig
import com.togouni.core.model.TodayWidgetDefaults
import com.togouni.core.model.TodayWidgetSize
import com.togouni.core.model.TodayWidgetType
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore
import com.togouni.core.model.UjingStoreDeviceSlot
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingWashMode
import com.togouni.core.model.WalletSnapshot
import com.togouni.core.model.protocol.JwxsScheduleParser
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TguHubViewModel(
  coursesFlow: Flow<List<CourseSession>>,
  bellSlotsFlow: Flow<List<BellSlot>>,
  walletFlow: Flow<WalletSnapshot?>,
  transactionsFlow: Flow<List<CardTransaction>> = flowOf(emptyList()),
  healthFlow: Flow<List<ConnectorHealth>>,
  ujingDevicesFlow: Flow<List<UjingDevice>> = flowOf(emptyList()),
  chaoxingCoursesFlow: Flow<List<ChaoxingCourse>> = flowOf(emptyList()),
  chaoxingTodosFlow: Flow<List<ChaoxingTodoItem>> = flowOf(emptyList()),
  chaoxingNoticesFlow: Flow<List<ChaoxingNotice>> = flowOf(emptyList()),
  jwxsGradesFlow: Flow<List<JwxsGradeItem>> = flowOf(emptyList()),
  jwxsPlanModulesFlow: Flow<List<JwxsPlanModule>> = flowOf(emptyList()),
  jwxsCourseOverridesFlow: Flow<List<JwxsCourseOverride>> = flowOf(emptyList()),
  ujingTrackedMachinesFlow: Flow<List<TrackedUjingMachine>> = flowOf(emptyList()),
  ujingBillHistoryFlow: Flow<List<UjingBillHistoryItem>> = flowOf(emptyList()),
  electricitySnapshotsFlow: Flow<List<ElectricityDailySnapshot>> = flowOf(emptyList()),
  parcelPickupItemsFlow: Flow<List<ParcelPickupItem>> = flowOf(emptyList()),
  parcelWaybillsFlow: Flow<List<ParcelWaybill>> = flowOf(emptyList()),
  preferencesFlow: Flow<TguAppPreferences> = flowOf(TguAppPreferences()),
  private val persistThemeMode: suspend (String) -> Unit = {},
  private val persistPureBlackDark: suspend (Boolean) -> Unit = {},
  private val persistFontFamily: suspend (String) -> Unit = {},
  private val persistLayoutMode: suspend (String) -> Unit = {},
  private val persistVisualPerformanceTier: suspend (String) -> Unit = {},
  private val persistJwxsKeepAlive: suspend (Boolean) -> Unit = {},
  private val persistJwxsRememberCredentials: suspend (Boolean) -> Unit = {},
  private val persistJwxsLastSection: suspend (Int) -> Unit = {},
  private val persistJwxsDefaultFreeZone: suspend (String) -> Unit = {},
  private val persistTimetableGridView: suspend (Boolean) -> Unit = {},
  private val persistClassReminder: suspend (Boolean, Int) -> Unit = { _, _ -> },
  private val persistExamReminder: suspend (Boolean, Int) -> Unit = { _, _ -> },
  private val persistElectricityAlert: suspend (Boolean, Int) -> Unit = { _, _ -> },
  private val persistUjingBalanceAlert: suspend (Boolean, Int) -> Unit = { _, _ -> },
  private val persistChaoxingAlert: suspend (Boolean) -> Unit = {},
  private val persistBackgroundSync: suspend (Boolean, Int) -> Unit = { _, _ -> },
  private val persistChaoxingShowOverdue: suspend (Boolean) -> Unit = {},
  private val persistPayCodeAntiScreenshot: suspend (Boolean) -> Unit = {},
  private val persistDeveloperMode: suspend (Boolean) -> Unit = {},
  private val persistWeekOneMondayIso: suspend (String) -> Unit = {},
  private val persistTodayWidgets: suspend (List<TodayWidgetConfig>) -> Unit = {},
  private val persistTodayQuickActions: suspend (List<TodayQuickAction>) -> Unit = {},
  private val persistCampusCardWidgetMode: suspend (CampusCardWidgetMode) -> Unit = {},
  private val persistCampusCardLastSection: suspend (Int) -> Unit = {},
  private val persistUjingLastCategory: suspend (String) -> Unit = {},
  private val persistChaoxingLastSection: suspend (Int) -> Unit = {},
  private val persistPendingAlipayBridge: suspend (PendingAlipayElectricityBridge?) -> Unit = {},
  private val saveCourseOverrideAction: suspend (JwxsCourseOverride) -> Unit = {},
  private val deleteCourseOverrideAction: suspend (String) -> Unit = {},
  private val deleteOverridesForCourseAction: suspend (String) -> Unit = {},
  private val saveTrackedUjingMachineAction: suspend (TrackedUjingMachine) -> Unit = {},
  private val deleteTrackedUjingMachineAction: suspend (String) -> Unit = {},
  private val jwxsCoordinator: JwxsSyncCoordinator? = null,
  private val wxyktCoordinator: WxyktSyncCoordinator? = null,
  private val ujingCoordinator: UjingSyncCoordinator? = null,
  private val ujingBleController: UjingBleController? = null,
  private val chaoxingCoordinator: ChaoxingSyncCoordinator? = null,
  private val parcelCoordinator: ParcelCoordinator? = null,
  private val jwxsCoordinatorProvider: () -> JwxsSyncCoordinator? = { jwxsCoordinator },
  private val wxyktCoordinatorProvider: () -> WxyktSyncCoordinator? = { wxyktCoordinator },
  private val ujingCoordinatorProvider: () -> UjingSyncCoordinator? = { ujingCoordinator },
  private val ujingBleControllerProvider: () -> UjingBleController? = { ujingBleController },
  private val chaoxingCoordinatorProvider: () -> ChaoxingSyncCoordinator? = { chaoxingCoordinator },
  private val parcelCoordinatorProvider: () -> ParcelCoordinator? = { parcelCoordinator },
  private val repository: CampusHubRepository? = null,
  private val computeDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
  private val coldStartDelayMs: Long = 0L,
  private val seedDefaults: suspend () -> Unit = {},
) : ViewModel() {

  private val resolvedJwxsCoordinator: JwxsSyncCoordinator?
    get() = jwxsCoordinatorProvider()
  private val resolvedWxyktCoordinator: WxyktSyncCoordinator?
    get() = wxyktCoordinatorProvider()
  private val resolvedUjingCoordinator: UjingSyncCoordinator?
    get() = ujingCoordinatorProvider()
  private val resolvedChaoxingCoordinator: ChaoxingSyncCoordinator?
    get() = chaoxingCoordinatorProvider()

  private val selectedTab = MutableStateFlow(TguTab.TODAY)
  private val userSelectedWeek = MutableStateFlow<Int?>(null)
  private val localOverrides = MutableStateFlow(LocalPrefsOverride())
  private val shellModal = MutableStateFlow(ShellModalState())
  private val activeHelpTab = MutableStateFlow<TguTab?>(null)
  private val statusBanner = MutableStateFlow<String?>(null)

  private val cardModal = MutableStateFlow(CardModalState())
  private val widgetPersistMutex = Mutex()
  private val quickActionPersistMutex = Mutex()
  private val cardModePersistMutex = Mutex()
  private var lastAutoRefreshMs: Long = 0L
  private var autoRefreshJob: Job? = null

  private val payCodeDelegate = WxyktPayCodeDelegate(
    scope = viewModelScope,
    coordinatorProvider = wxyktCoordinatorProvider,
    onSessionExpired = { cardModal.update { it.copy(authenticated = false) } },
    onShowBanner = { statusBanner.value = it },
  )

  private val jwxsDelegate = JwxsHubDelegate(
    scope = viewModelScope,
    coordinatorProvider = jwxsCoordinatorProvider,
    saveCourseOverrideAction = saveCourseOverrideAction,
    deleteCourseOverrideAction = deleteCourseOverrideAction,
    deleteOverridesForCourseAction = deleteOverridesForCourseAction,
    rememberCredentialsEnabledProvider = { uiState.value.jwxsRememberCredentials },
    onPersistRememberCredentials = { enabled ->
      localOverrides.update { it.copy(jwxsRememberCredentials = enabled) }
      viewModelScope.launch(ioDispatcher) { runCatching { persistJwxsRememberCredentials(enabled) } }
    },
    onShowBanner = { statusBanner.value = it },
    onResetSelectedWeek = { userSelectedWeek.value = null },
  )

  private val electricityDelegate: ElectricityPayDelegate = ElectricityPayDelegate(
    scope = viewModelScope,
    cardModal = cardModal,
    coordinatorProvider = wxyktCoordinatorProvider,
    persistPendingAlipayBridge = persistPendingAlipayBridge,
    savedElectricityProvider = { uiState.value.savedElectricity },
    walletProvider = { uiState.value.wallet },
    monthlyStatsProvider = { uiState.value.monthlyStats },
    onShowBanner = { statusBanner.value = it },
    onRefreshWxykt = { refreshWxykt() },
  )

  private val wxyktDelegate: WxyktHubDelegate = WxyktHubDelegate(
    scope = viewModelScope,
    cardModal = cardModal,
    coordinatorProvider = wxyktCoordinatorProvider,
    persistPendingAlipayBridge = persistPendingAlipayBridge,
    onCancelPayCodeAndResetBridge = {
      payCodeDelegate.cancelPendingLoad()
      electricityDelegate.resetForAccountSwitch()
    },
    onClearCachedPayCodeBatches = { payCodeDelegate.clearCachedBatches() },
    onCancelElectricityPicker = { electricityDelegate.cancelPickerJob() },
    onShowBanner = { statusBanner.value = it },
  )

  private val ujingDelegate: UjingHubDelegate = UjingHubDelegate(
    scope = viewModelScope,
    coordinatorProvider = ujingCoordinatorProvider,
    bleControllerProvider = ujingBleControllerProvider,
    hasBalanceProvider = { uiState.value.ujingBalance != null },
    persistedTabProvider = { uiState.value.ujingLastTab },
    isSecondaryActiveProvider = { shellModal.value.activeSecondaryService == CampusConnectorId.UJING },
    onEnsureSecondaryHost = { activateUjingSecondaryHost() },
    onPersistTab = { tab -> setUjingLastTab(tab) },
    onStatsTabOpened = {
      ujingTrackingDelegate.syncAllBillArchive(silent = true)
      ujingTrackingDelegate.probeActiveWatchesIfDue(force = false)
    },
    onShowBanner = { statusBanner.value = it },
  )

  private val ujingTrackingDelegate: UjingTrackingAndStatsDelegate = UjingTrackingAndStatsDelegate(
    scope = viewModelScope,
    modal = ujingDelegate.modal,
    coordinatorProvider = ujingCoordinatorProvider,
    saveTrackedMachine = saveTrackedUjingMachineAction,
    deleteTrackedMachine = deleteTrackedUjingMachineAction,
    trackedMachinesProvider = { uiState.value.ujingTrackedMachines },
    onShowBanner = { statusBanner.value = it },
  )

  private val chaoxingDelegate = ChaoxingHubDelegate(
    scope = viewModelScope,
    coordinatorProvider = chaoxingCoordinatorProvider,
    hasTodosProvider = { uiState.value.chaoxingTodos.isNotEmpty() },
    isSecondaryActiveProvider = { shellModal.value.activeSecondaryService == CampusConnectorId.CHAOXING },
    onShowBanner = { statusBanner.value = it },
  )

  internal val chaoxingExpansionDelegate = ChaoxingExpansionDelegate(
    scope = viewModelScope,
    repository = repository,
    coordinatorProvider = chaoxingCoordinatorProvider,
    onShowBanner = { statusBanner.value = it },
  )

  internal val parcelDelegate = ParcelHubDelegate(
    scope = viewModelScope,
    ioDispatcher = ioDispatcher,
    parcelCoordinatorProvider = parcelCoordinatorProvider,
    showBanner = { statusBanner.value = it },
  )

  private val navFlow = combine(
    selectedTab,
    userSelectedWeek,
    localOverrides,
  ) { tab, week, overrides ->
    NavState(tab, week, overrides)
  }

  private val overlayFlow = combine(
    shellModal,
    activeHelpTab,
    statusBanner,
    jwxsDelegate.modal,
    cardModal,
  ) { shell, help, banner, jwxs, card ->
    OverlayState(shell, help, banner, jwxs, card)
  }

  private val chaoxingCombinedFlow = combine(
    chaoxingDelegate.modal,
    chaoxingExpansionDelegate.state,
  ) { modal, expansion -> modal to expansion }

  private val v1ModalFlow = combine(
    payCodeDelegate.modal,
    ujingDelegate.modal,
    chaoxingCombinedFlow,
    jwxsDelegate.academic,
    wxyktDelegate.monthlyHistory,
  ) { payCode, ujing, (chaoxing, chaoxingExpansion), jwxsAcademic, wxyktMonthlyHistory ->
    V1ModalState(payCode, ujing, chaoxing, chaoxingExpansion, jwxsAcademic, wxyktMonthlyHistory)
  }

  private val v05DataFlow = combine(
    coursesFlow,
    bellSlotsFlow,
    walletFlow,
    transactionsFlow,
    healthFlow,
  ) { courses, bells, wallet, tx, health ->
    CampusDataState(courses, bells, wallet, tx, health)
  }

  private val v1DataFlow = combine(
    ujingDevicesFlow,
    chaoxingCoursesFlow,
    chaoxingTodosFlow,
    chaoxingNoticesFlow,
  ) { devices, cxCourses, cxTodos, cxNotices ->
    V1DataState(devices, cxCourses, cxTodos, cxNotices)
  }

  private val v15AcademicDataFlow = combine(
    jwxsGradesFlow,
    jwxsPlanModulesFlow,
    jwxsCourseOverridesFlow,
  ) { grades, planModules, overrides ->
    Triple(grades, planModules, overrides)
  }

  private val v15LifeDataFlow = combine(
    ujingTrackedMachinesFlow,
    ujingBillHistoryFlow,
    electricitySnapshotsFlow,
  ) { tracked, bills, elecSnaps ->
    Triple(tracked, bills, elecSnaps)
  }

  private val v15DataFlow = combine(v15AcademicDataFlow, v15LifeDataFlow) { acad, life ->
    V15DataState(
      grades = acad.first,
      planModules = acad.second,
      courseOverrides = acad.third,
      trackedMachines = life.first,
      billHistory = life.second,
      electricitySnapshots = life.third,
    )
  }

  private val v20ParcelDataFlow = combine(
    parcelPickupItemsFlow,
    parcelWaybillsFlow,
    parcelDelegate.state,
  ) { pickups, waybills, hub ->
    V20ParcelDataState(pickups, waybills, hub)
  }

  private val dataFlow = combine(v05DataFlow, v1DataFlow, v15DataFlow, v20ParcelDataFlow) { base, v1, v15, v20 ->
    CombinedDataState(base, v1, v15, v20)
  }

  val uiState: StateFlow<TguHubUiState> = combine(
    navFlow,
    overlayFlow,
    v1ModalFlow,
    dataFlow,
    preferencesFlow,
  ) { nav, overlay, modals, combinedData, prefs ->
    val data = combinedData.base
    val v1Data = combinedData.v1
    val v15Data = combinedData.v15
    val v20Data = combinedData.v20
    val resolvedTheme = nav.overrides.theme
      ?: TguThemeMode.fromKey(prefs.themeModeKey)
    val resolvedLayout = (nav.overrides.layout
      ?: runCatching { TguLayoutMode.valueOf(prefs.layoutModeKey) }.getOrDefault(TguLayoutMode.AUTO))
      .let { if (it == TguLayoutMode.RELAXED_LIST) TguLayoutMode.COMPACT_GRID else it }
    val resolvedPerformanceTier = nav.overrides.visualPerformanceTier
      ?: VisualPerformanceTier.fromKey(prefs.visualPerformanceTierKey)
    val resolvedTimetableGrid = nav.overrides.timetableGridView ?: prefs.timetableGridView
    val effectiveTotalWeeks = prefs.totalWeeks.coerceIn(19, 24)
    val effectiveWeekOneIso = prefs.effectiveWeekOneMondayIso()
    val currentWeek = prefs.computeCurrentWeek()
    val effectiveWeek = (nav.weekOverride ?: currentWeek).coerceIn(1, effectiveTotalWeeks)

    val resolvedUjingLastTab = nav.overrides.ujingLastTab
      ?: UjingHubTab.fromKey(prefs.ujingLastCategory)
    val resolvedUjingLastCategory = resolvedUjingLastTab.serviceCategory ?: UjingServiceCategory.WASHER
    val resolvedCardLastSection = (nav.overrides.campusCardLastSection ?: prefs.campusCardLastSection).coerceIn(0, 2)
    val resolvedChaoxingLastSection = (nav.overrides.chaoxingLastSection ?: prefs.chaoxingLastSection).coerceIn(0, 3)
    val resolvedJwxsLastSection = (nav.overrides.jwxsLastSection ?: prefs.jwxsLastSection).coerceIn(0, 3)
    val resolvedJwxsDefaultFreeZone = com.togouni.core.model.TiangongFreeClassroomZone.fromKeyOrDefault(nav.overrides.jwxsDefaultFreeZone ?: prefs.jwxsDefaultFreeZone).key
    val resolvedUjingStoreId = modals.ujing.selectedStoreId.ifBlank { prefs.ujingPreferredStoreId.orEmpty() }
    val resolvedUjingStoreDevices = if (modals.ujing.storeDevices.isNotEmpty()) {
      modals.ujing.storeDevices
    } else if (resolvedUjingStoreId.isNotBlank()) {
      val persistedSlots = prefs.ujingPreferredStoreDevices.takeIf {
        it.isNotEmpty() && prefs.ujingPreferredStoreDevicesStoreId == resolvedUjingStoreId
      }
      persistedSlots ?: prefs.ujingCachedStores
        .firstOrNull { it.storeId == resolvedUjingStoreId }
        ?.deviceTags
        ?.mapIndexed { idx, tag ->
          UjingStoreDeviceSlot(
            deviceId = "summary_${resolvedUjingStoreId}_${tag.deviceTypeId}_$idx",
            deviceNo = "${tag.idleCount}/${tag.totalCount}",
            deviceName = tag.deviceTypeName,
            deviceTypeId = tag.deviceTypeId,
            deviceTypeName = tag.deviceTypeName,
            isIdle = tag.idleCount > 0,
            isOnline = tag.totalCount > 0,
            remainMinutes = tag.waitMinutes,
            idleCount = tag.idleCount,
            totalCount = tag.totalCount,
          )
        }
        .orEmpty()
    } else {
      emptyList()
    }

    TguHubUiState(
      selectedTab = nav.tab,
      activeSecondaryService = overlay.shell.activeSecondaryService,
      termCode = prefs.termCode,
      selectedWeek = effectiveWeek,
      currentWeek = currentWeek,
      totalWeeks = effectiveTotalWeeks,
      effectiveWeekOneMondayIso = effectiveWeekOneIso,
      themeMode = resolvedTheme,
      pureBlackDark = nav.overrides.pureBlackDark ?: prefs.pureBlackDark,
      fontFamily = nav.overrides.fontFamily ?: TguFontFamily.fromKey(prefs.fontFamilyKey),
      layoutMode = resolvedLayout,
      visualPerformanceTier = resolvedPerformanceTier,
      isPersonalizationOpen = overlay.shell.personalizationOpen,
      isNotificationSettingsOpen = overlay.shell.notificationSettingsOpen,
      jwxsKeepAliveEnabled = nav.overrides.jwxsKeepAliveEnabled ?: prefs.jwxsKeepAliveEnabled,
      jwxsRememberCredentials = nav.overrides.jwxsRememberCredentials ?: prefs.jwxsRememberCredentials,
      jwxsLastSection = resolvedJwxsLastSection,
      jwxsDefaultFreeZone = resolvedJwxsDefaultFreeZone,
      timetableGridView = resolvedTimetableGrid,
      todayWidgets = nav.overrides.todayWidgets ?: prefs.todayWidgets,
      todayQuickActions = nav.overrides.todayQuickActions ?: prefs.todayQuickActions,
      campusCardWidgetMode = nav.overrides.campusCardWidgetMode ?: prefs.campusCardWidgetMode,
      isWidgetCustomizerOpen = overlay.shell.widgetCustomizerOpen,
      widgetCustomizerInitialTab = overlay.shell.widgetCustomizerInitialTab,
      widgetCustomizerRequestSeq = overlay.shell.widgetCustomizerRequestSeq,
      classReminderEnabled = prefs.classReminderEnabled,
      classReminderMinutesBefore = prefs.classReminderMinutesBefore,
      examReminderEnabled = prefs.examReminderEnabled,
      examReminderMinutesBefore = prefs.examReminderMinutesBefore,
      electricityAlertEnabled = prefs.electricityAlertEnabled,
      electricityAlertThreshold = prefs.electricityAlertThreshold,
      ujingBalanceAlertEnabled = prefs.ujingBalanceAlertEnabled,
      ujingBalanceAlertThresholdYuan = prefs.ujingBalanceAlertThresholdYuan,
      chaoxingAlertEnabled = prefs.chaoxingAlertEnabled,
      backgroundSyncEnabled = prefs.backgroundSyncEnabled,
      backgroundSyncIntervalMinutes = prefs.backgroundSyncIntervalMinutes,
      chaoxingShowOverdueUnsubmitted = prefs.chaoxingShowOverdueUnsubmitted,
      savedJwxsExams = prefs.savedJwxsExams,
      payCodeAntiScreenshot = prefs.payCodeAntiScreenshot,
      developerModeEnabled = nav.overrides.developerModeEnabled ?: prefs.developerModeEnabled,
      isDiagnosticsOpen = overlay.shell.diagnosticsOpen,
      isDiagnosticsRefreshing = overlay.shell.diagnosticsRefreshing,
      activeHelpTab = overlay.help,
      courses = data.courses,
      bellSlots = data.bells,
      gpaSummary = prefs.gpaSummary,
      savedJwxsStudentId = prefs.jwxsStudentId.orEmpty(),
      savedWxyktAccountId = prefs.wxyktAccountId.orEmpty(),
      wallet = data.wallet,
      transactions = data.transactions,
      monthlyStats = overlay.card.monthlyStats ?: prefs.monthlyStats,
      wxyktMonthlyHistory = modals.wxyktMonthlyHistory,
      savedElectricity = prefs.savedElectricity,
      electricitySnapshots = v15Data.electricitySnapshots,
      connectorHealth = data.health,
      statusBanner = overlay.banner,
      isJwxsLoginOpen = overlay.jwxs.isOpen,
      jwxsChallenge = overlay.jwxs.challenge,
      jwxsLoading = overlay.jwxs.loading,
      jwxsError = overlay.jwxs.error,
      jwxsSavedCookieHeader = overlay.jwxs.savedCookieHeader,
      jwxsAcademic = modals.jwxsAcademic.copy(
        grades = JwxsAcademicAnalyzer.deduplicateAndNormalizeGrades(v15Data.grades),
        planModules = v15Data.planModules,
        courseOverrides = v15Data.courseOverrides,
      ),
      isCampusCardOpen = overlay.card.isOpen,
      campusCardLastSection = resolvedCardLastSection,
      isWxyktAuthenticated = overlay.card.authenticated,
      wxyktLoading = overlay.card.loading,
      wxyktError = overlay.card.error,
      electricityPicker = overlay.card.electricityPicker,
      electricityPayFlow = overlay.card.electricityPayFlow,
      isBiometricCardPinEnabled = overlay.card.biometricCardPinEnabled,
      isElectricityRechargePreparing = overlay.card.rechargePreparing,
      isElectricityDiagRunning = overlay.card.diagRunning,
      electricityDiagReport = overlay.card.diagReport,
      isPayCodeOpen = modals.payCode.isOpen,
      payCodeMode = modals.payCode.mode,
      payCodeBatch = if (modals.payCode.mode == CampusCodeMode.PAY_CODE) modals.payCode.payBatch else modals.payCode.authBatch,
      payCodeLoading = modals.payCode.loading,
      payCodeError = modals.payCode.error,
      ujingDevices = v1Data.ujingDevices,
      ujingBalance = prefs.ujingBalance,
      activeUjingSession = prefs.activeUjingSession,
      ujingPreferredStoreName = prefs.ujingPreferredStoreName.orEmpty(),
      ujingLastCategory = resolvedUjingLastCategory,
      ujingLastTab = resolvedUjingLastTab,
      ujingTrackedMachines = v15Data.trackedMachines,
      ujingBillHistory = v15Data.billHistory,
      ujingHub = modals.ujing.copy(
        selectedStoreId = resolvedUjingStoreId,
        selectedStoreName = modals.ujing.selectedStoreName.ifBlank { prefs.ujingPreferredStoreName.orEmpty() },
        storeDevices = resolvedUjingStoreDevices,
      ),
      chaoxingCourses = v1Data.chaoxingCourses,
      chaoxingTodos = v1Data.chaoxingTodos,
      chaoxingNotices = v1Data.chaoxingNotices,
      chaoxingAccountHint = prefs.chaoxingAccountHint.orEmpty(),
      isChaoxingOpen = modals.chaoxing.isOpen,
      chaoxingLastSection = resolvedChaoxingLastSection,
      isChaoxingAuthenticated = modals.chaoxing.authenticated,
      chaoxingLoading = modals.chaoxing.loading,
      chaoxingError = modals.chaoxing.error,
      chaoxingExpansion = modals.chaoxingExpansion,
      parcelPickupItems = v20Data.pickups,
      parcelWaybills = v20Data.waybills,
      parcelHub = v20Data.hub,
    )
  }
    .flowOn(computeDispatcher)
    .distinctUntilChanged()
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = TguHubUiState(),
    )

  init {
    viewModelScope.launch(ioDispatcher) {
      // Yield first-frame rendering & initial touch gestures before running Tink Keystore / Room writes.
      if (coldStartDelayMs > 0L) delay(350L)
      runSuspendCatching { seedDefaults() }
      val hasCardToken = runSuspendCatching { resolvedWxyktCoordinator?.hasToken() ?: false }.getOrDefault(false)
      if (hasCardToken) {
        val hasBiometricPin = runSuspendCatching { resolvedWxyktCoordinator?.hasBiometricCardPin() ?: false }.getOrDefault(false)
        cardModal.update {
          it.copy(
            authenticated = true,
            biometricCardPinEnabled = hasBiometricPin,
          )
        }
        electricityDelegate.restorePendingBridgeIfNeeded(preferencesFlow)
      }
      ujingDelegate.restoreAuthOnColdStart()
      chaoxingDelegate.restoreAuthOnColdStart()
      // Defer background network sync until initial startup animations & first swipes settle.
      if (coldStartDelayMs > 0L) delay(coldStartDelayMs)
      refreshAllConnectedModules(force = true)
    }
  }

  fun selectTab(tabId: String) {
    selectedTab.value = TguTab.entries.firstOrNull { it.id == tabId } ?: TguTab.TODAY
  }

  fun selectWeek(week: Int) {
    val maxW = uiState.value.totalWeeks.coerceIn(19, 24)
    userSelectedWeek.value = week.coerceIn(1, maxW)
  }

  fun selectThemeMode(mode: TguThemeMode) {
    localOverrides.value = localOverrides.value.copy(theme = mode)
    viewModelScope.launch { runCatching { persistThemeMode(mode.name) } }
  }

  fun selectLayoutMode(mode: TguLayoutMode) {
    localOverrides.value = localOverrides.value.copy(layout = mode)
    viewModelScope.launch { runCatching { persistLayoutMode(mode.name) } }
  }

  fun selectVisualPerformanceTier(tier: VisualPerformanceTier) {
    localOverrides.update { it.copy(visualPerformanceTier = tier) }
    viewModelScope.launch(ioDispatcher) { runCatching { persistVisualPerformanceTier(tier.name) } }
  }

  private fun activateUjingSecondaryHost() {
    shellModal.update {
      it.copy(
        activeSecondaryService = CampusConnectorId.UJING,
        diagnosticsOpen = false,
        widgetCustomizerOpen = false,
        personalizationOpen = false,
        notificationSettingsOpen = false,
      )
    }
    activeHelpTab.value = null
    jwxsDelegate.closeModal()
    cardModal.update { it.copy(isOpen = false) }
    chaoxingDelegate.closeModal()
  }

  fun openSecondaryService(connectorId: CampusConnectorId) {
    // Dismiss any popup modal sheets so the immersive in-window secondary scaffold owns focus cleanly.
    shellModal.update {
      it.copy(
        activeSecondaryService = connectorId,
        diagnosticsOpen = false,
        widgetCustomizerOpen = false,
        personalizationOpen = false,
        notificationSettingsOpen = false,
      )
    }
    activeHelpTab.value = null
    jwxsDelegate.closeModal()
    cardModal.update { it.copy(isOpen = false) }
    chaoxingDelegate.closeModal()
    when (connectorId) {
      CampusConnectorId.WXYKT -> openCampusCard(asSecondary = true)
      CampusConnectorId.UJING -> ujingDelegate.openHub()
      CampusConnectorId.CHAOXING -> openChaoxingHub(asSecondary = true)
      CampusConnectorId.JWXS -> Unit
      CampusConnectorId.PARCEL -> Unit
    }
  }

  fun dismissSecondaryService() {
    val active = shellModal.value.activeSecondaryService ?: return
    when (active) {
      CampusConnectorId.WXYKT -> {
        electricityDelegate.cancelPickerJob()
        cardModal.update {
          it.copy(
            isOpen = false,
            electricityPicker = ElectricityPickerState(isEditing = false),
            rechargePreparing = false,
            diagRunning = false,
            diagReport = null,
          )
        }
      }
      CampusConnectorId.UJING -> ujingDelegate.clearTransientState()
      CampusConnectorId.CHAOXING -> {
        chaoxingDelegate.closeModal()
        chaoxingExpansionDelegate.clearTransientState()
      }
      CampusConnectorId.JWXS -> jwxsDelegate.clearTransientAcademicState()
      CampusConnectorId.PARCEL -> Unit
    }
    shellModal.update { it.copy(activeSecondaryService = null) }
  }

  fun setTimetableGridView(isGrid: Boolean) {
    localOverrides.value = localOverrides.value.copy(timetableGridView = isGrid)
    viewModelScope.launch { runCatching { persistTimetableGridView(isGrid) } }
  }

  fun setPersonalizationOpen(open: Boolean) {
    shellModal.value = shellModal.value.copy(personalizationOpen = open)
  }

  fun setNotificationSettingsOpen(open: Boolean) {
    shellModal.value = shellModal.value.copy(notificationSettingsOpen = open)
  }

  fun setCampusCardLastSection(section: Int) {
    val clamped = section.coerceIn(0, 2)
    if (localOverrides.value.campusCardLastSection == clamped && uiState.value.campusCardLastSection == clamped) return
    localOverrides.update { it.copy(campusCardLastSection = clamped) }
    viewModelScope.launch(ioDispatcher) { runCatching { persistCampusCardLastSection(clamped) } }
  }

  fun setUjingLastTab(tab: UjingHubTab) {
    if (localOverrides.value.ujingLastTab == tab && uiState.value.ujingLastTab == tab) return
    localOverrides.update { it.copy(ujingLastTab = tab) }
    viewModelScope.launch(ioDispatcher) { runCatching { persistUjingLastCategory(tab.name) } }
  }

  fun setUjingLastCategory(category: UjingServiceCategory) {
    if (category == UjingServiceCategory.UNKNOWN) return
    setUjingLastTab(UjingHubTab.fromServiceCategory(category))
  }

  fun setJwxsLastSection(section: Int) {
    val clamped = section.coerceIn(0, 3)
    if (localOverrides.value.jwxsLastSection == clamped && uiState.value.jwxsLastSection == clamped) return
    localOverrides.update { it.copy(jwxsLastSection = clamped) }
    viewModelScope.launch(ioDispatcher) { runCatching { persistJwxsLastSection(clamped) } }
  }

  fun setJwxsDefaultFreeZone(zoneKey: String) {
    val zone = com.togouni.core.model.TiangongFreeClassroomZone.fromKeyOrDefault(zoneKey)
    localOverrides.update { it.copy(jwxsDefaultFreeZone = zone.key) }
    viewModelScope.launch(ioDispatcher) { runCatching { persistJwxsDefaultFreeZone(zone.key) } }
    statusBanner.value = "已将「${zone.label}」设为默认空教室区域"
  }

  fun setChaoxingLastSection(section: Int) {
    val clamped = section.coerceIn(0, 3)
    if (localOverrides.value.chaoxingLastSection == clamped && uiState.value.chaoxingLastSection == clamped) return
    localOverrides.update { it.copy(chaoxingLastSection = clamped) }
    viewModelScope.launch(ioDispatcher) { runCatching { persistChaoxingLastSection(clamped) } }
  }

  fun setPureBlackDark(enabled: Boolean) {
    localOverrides.update { it.copy(pureBlackDark = enabled) }
    viewModelScope.launch {
      runCatching { persistPureBlackDark(enabled) }
      statusBanner.value = if (enabled) "已启用纯黑深色画布" else "已切回标准深色层次"
    }
  }

  fun selectFontFamily(fontFamily: TguFontFamily) {
    localOverrides.update { it.copy(fontFamily = fontFamily) }
    viewModelScope.launch {
      runCatching { persistFontFamily(fontFamily.name) }
      statusBanner.value = "应用字体已切换为 ${fontFamily.label}"
    }
  }

  fun setJwxsKeepAliveEnabled(enabled: Boolean) {
    localOverrides.value = localOverrides.value.copy(jwxsKeepAliveEnabled = enabled)
    viewModelScope.launch {
      runCatching { persistJwxsKeepAlive(enabled) }
      statusBanner.value = if (enabled) "已开启教务登录状态自动保持" else "已关闭教务登录状态自动保持"
    }
  }

  /**
   * Concurrently refreshes every authenticated campus connector (WXYKT wallet + saved electricity,
   * Chaoxing DDLs/notices, Ujing balance + preferred laundry store idle slots, and JWXS keep-alive).
   * Throttled to at most once every 3 minutes on foreground resume unless [force] is true.
   */
  fun refreshAllConnectedModules(force: Boolean = false) {
    val now = System.currentTimeMillis()
    if (!force && now - lastAutoRefreshMs < AUTO_REFRESH_COOLDOWN_MS) return
    if (autoRefreshJob?.isActive == true) return
    lastAutoRefreshMs = now

    autoRefreshJob = viewModelScope.launch(ioDispatcher) {
      resolvedWxyktCoordinator?.let { wxykt ->
        launch {
          if (runSuspendCatching { wxykt.hasToken() }.getOrDefault(false)) {
            cardModal.update { it.copy(authenticated = true) }
            launch { runSuspendCatching { wxykt.refreshWallet() } }
            launch { runSuspendCatching { wxykt.refreshSavedElectricity() } }
          }
        }
      }

      if (coldStartDelayMs > 0L) delay(250L)
      chaoxingDelegate.refreshIfConnected()
      if (coldStartDelayMs > 0L) delay(250L)
      ujingDelegate.refreshIfConnected()
      if (coldStartDelayMs > 0L) delay(250L)
      jwxsDelegate.keepAliveIfNeeded(
        force = force,
        keepAliveEnabled = uiState.value.jwxsKeepAliveEnabled,
        nowMs = now,
      )
    }
  }

  /** Throttled foreground resume refresh across all connected modules (3-min cooldown). */
  fun onAppForegroundResumed() {
    // Skip redundant immediate refresh on cold start before init's staggered refresh has completed.
    if (lastAutoRefreshMs > 0L) {
      refreshAllConnectedModules(force = false)
    }
    electricityDelegate.onForegroundResumed()
  }

  fun setClassReminder(enabled: Boolean, minutesBefore: Int) {
    viewModelScope.launch {
      runCatching { persistClassReminder(enabled, minutesBefore) }
      statusBanner.value = if (enabled) "已开启课前 $minutesBefore 分钟课程通知" else "已关闭课程通知"
    }
  }

  fun setExamReminder(enabled: Boolean, minutesBefore: Int) {
    viewModelScope.launch {
      runCatching { persistExamReminder(enabled, minutesBefore) }
      val leadLabel = if (minutesBefore >= 1440) "提前 1 天" else "提前 ${minutesBefore / 60} 小时"
      statusBanner.value = if (enabled) "已开启教务考试通知（$leadLabel）" else "已关闭教务考试通知"
    }
  }

  fun setElectricityAlert(enabled: Boolean, threshold: Int) {
    viewModelScope.launch {
      runCatching { persistElectricityAlert(enabled, threshold) }
      statusBanner.value = if (enabled) "已开启电费不足通知（低于 $threshold 度时预警）" else "已关闭电费不足通知"
    }
  }

  fun setUjingBalanceAlert(enabled: Boolean, thresholdYuan: Int) {
    viewModelScope.launch {
      runCatching { persistUjingBalanceAlert(enabled, thresholdYuan) }
      statusBanner.value = if (enabled) "已开启 U 净低余额通知（低于 ¥$thresholdYuan 时预警）" else "已关闭 U 净低余额通知"
    }
  }

  fun setChaoxingAlert(enabled: Boolean) {
    viewModelScope.launch {
      runCatching { persistChaoxingAlert(enabled) }
      statusBanner.value = if (enabled) "已开启学习通签到、作业与考试通知" else "已关闭学习通通知"
    }
  }

  fun setBackgroundSync(enabled: Boolean, intervalMinutes: Int, bannerOverride: String? = null) {
    viewModelScope.launch {
      runCatching { persistBackgroundSync(enabled, intervalMinutes) }
      val label = if (intervalMinutes >= 60) "${intervalMinutes / 60} 小时" else "$intervalMinutes 分钟"
      statusBanner.value = bannerOverride
        ?: if (enabled) "已开启后台定时拉取（每 $label）" else "已关闭后台定时拉取"
    }
  }

  fun setChaoxingShowOverdueUnsubmitted(show: Boolean) {
    viewModelScope.launch {
      runCatching { persistChaoxingShowOverdue(show) }
      statusBanner.value = if (show) "学习通列表将显示已截止未提交作业" else "已隐藏学习通已截止未提交作业"
    }
  }

  fun setPayCodeAntiScreenshot(enabled: Boolean) {
    viewModelScope.launch {
      runCatching { persistPayCodeAntiScreenshot(enabled) }
      statusBanner.value = if (enabled) {
        "已开启付款码防截屏（投屏镜像将自动隐藏）"
      } else {
        "已关闭付款码防截屏"
      }
    }
  }

  fun setDeveloperModeEnabled(enabled: Boolean) {
    localOverrides.value = localOverrides.value.copy(developerModeEnabled = enabled)
    viewModelScope.launch {
      runCatching { persistDeveloperMode(enabled) }
      statusBanner.value = if (enabled) {
        "已开启开发者调试模式"
      } else {
        "已关闭开发者调试模式"
      }
    }
  }

  fun setDiagnosticsOpen(open: Boolean) {
    shellModal.value = shellModal.value.copy(diagnosticsOpen = open)
  }

  fun setWidgetCustomizerOpen(open: Boolean, initialTab: Int = 0) {
    shellModal.update { current ->
      if (open) {
        current.copy(
          widgetCustomizerOpen = true,
          widgetCustomizerInitialTab = initialTab.coerceIn(0, 1),
          widgetCustomizerRequestSeq = current.widgetCustomizerRequestSeq + 1,
        )
      } else {
        current.copy(widgetCustomizerOpen = false)
      }
    }
  }

  private fun updateTodayWidgets(transform: (List<TodayWidgetConfig>) -> List<TodayWidgetConfig>) {
    val base = localOverrides.value.todayWidgets ?: uiState.value.todayWidgets
    val updated = TodayWidgetDefaults.normalize(transform(base))
    localOverrides.value = localOverrides.value.copy(todayWidgets = updated)
    viewModelScope.launch {
      widgetPersistMutex.withLock {
        val latest = localOverrides.value.todayWidgets ?: updated
        runCatching { persistTodayWidgets(latest) }
      }
    }
  }

  private fun updateTodayQuickActions(transform: (List<TodayQuickAction>) -> List<TodayQuickAction>) {
    val base = localOverrides.value.todayQuickActions ?: uiState.value.todayQuickActions
    val updated = TodayQuickActionDefaults.normalize(transform(base))
    localOverrides.value = localOverrides.value.copy(todayQuickActions = updated)
    viewModelScope.launch {
      quickActionPersistMutex.withLock {
        val latest = localOverrides.value.todayQuickActions ?: updated
        runCatching { persistTodayQuickActions(latest) }
      }
    }
  }

  fun addTodayQuickAction(action: TodayQuickAction) {
    val current = localOverrides.value.todayQuickActions ?: uiState.value.todayQuickActions
    if (action in current) return
    if (current.size >= TodayQuickActionDefaults.MAX_COUNT) {
      statusBanner.value = "最多保留 ${TodayQuickActionDefaults.MAX_COUNT} 枚快捷按钮，请先移除 1 项"
      return
    }
    updateTodayQuickActions { it + action }
  }

  fun removeTodayQuickAction(action: TodayQuickAction) {
    val current = localOverrides.value.todayQuickActions ?: uiState.value.todayQuickActions
    if (action !in current) return
    if (current.size <= TodayQuickActionDefaults.MIN_COUNT) {
      statusBanner.value = "快捷操作至少保留 ${TodayQuickActionDefaults.MIN_COUNT} 项"
      return
    }
    updateTodayQuickActions { it.filterNot { item -> item == action } }
  }

  fun moveTodayQuickAction(action: TodayQuickAction, delta: Int) {
    updateTodayQuickActions { list ->
      val mutable = list.toMutableList()
      val idx = mutable.indexOf(action)
      if (idx < 0) return@updateTodayQuickActions list
      val target = (idx + delta).coerceIn(0, mutable.lastIndex)
      if (target == idx) return@updateTodayQuickActions list
      val item = mutable.removeAt(idx)
      mutable.add(target, item)
      mutable
    }
  }

  fun triggerTodayQuickAction(
    action: TodayQuickAction,
    onQuickScanUjing: () -> Unit = {},
  ) {
    when (action) {
      TodayQuickAction.PAY_CODE -> openPayCode()
      TodayQuickAction.AUTH_CODE -> openAuthCode()
      TodayQuickAction.CARD_ELECTRICITY -> {
        setCampusCardLastSection(0)
        openSecondaryService(CampusConnectorId.WXYKT)
      }
      TodayQuickAction.CARD_TURNOVER -> {
        setCampusCardLastSection(1)
        openSecondaryService(CampusConnectorId.WXYKT)
      }
      TodayQuickAction.CARD_MORE -> {
        setCampusCardLastSection(2)
        openSecondaryService(CampusConnectorId.WXYKT)
      }
      TodayQuickAction.TIMETABLE -> selectTab(TguTab.TIMETABLE.id)
      TodayQuickAction.JWXS_OVERVIEW -> {
        setJwxsLastSection(0)
        openSecondaryService(CampusConnectorId.JWXS)
      }
      TodayQuickAction.JWXS_GRADES -> {
        setJwxsLastSection(1)
        openSecondaryService(CampusConnectorId.JWXS)
      }
      TodayQuickAction.JWXS_PLAN -> {
        setJwxsLastSection(2)
        openSecondaryService(CampusConnectorId.JWXS)
      }
      TodayQuickAction.JWXS_CLASSROOM -> {
        setJwxsLastSection(3)
        openSecondaryService(CampusConnectorId.JWXS)
      }
      TodayQuickAction.UJING_SCAN -> onQuickScanUjing()
      TodayQuickAction.UJING_WASHER -> {
        setUjingLastTab(UjingHubTab.WASHER)
        openSecondaryService(CampusConnectorId.UJING)
        selectUjingTab(UjingHubTab.WASHER)
      }
      TodayQuickAction.UJING_WATER -> {
        setUjingLastTab(UjingHubTab.WATER)
        openSecondaryService(CampusConnectorId.UJING)
        selectUjingTab(UjingHubTab.WATER)
      }
      TodayQuickAction.UJING_SHOWER -> {
        setUjingLastTab(UjingHubTab.SHOWER)
        openSecondaryService(CampusConnectorId.UJING)
        selectUjingTab(UjingHubTab.SHOWER)
      }
      TodayQuickAction.UJING_DRYER -> {
        setUjingLastTab(UjingHubTab.DRYER)
        openSecondaryService(CampusConnectorId.UJING)
        selectUjingTab(UjingHubTab.DRYER)
      }
      TodayQuickAction.UJING_STATS -> {
        setUjingLastTab(UjingHubTab.STATS)
        openSecondaryService(CampusConnectorId.UJING)
        selectUjingTab(UjingHubTab.STATS)
      }
      TodayQuickAction.CHAOXING_TODO -> {
        setChaoxingLastSection(0)
        openSecondaryService(CampusConnectorId.CHAOXING)
      }
      TodayQuickAction.CHAOXING_LIBRARY -> {
        setChaoxingLastSection(1)
        openSecondaryService(CampusConnectorId.CHAOXING)
      }
      TodayQuickAction.CHAOXING_COURSE -> {
        setChaoxingLastSection(2)
        openSecondaryService(CampusConnectorId.CHAOXING)
      }
      TodayQuickAction.CHAOXING_SIGNIN -> {
        setChaoxingLastSection(3)
        openSecondaryService(CampusConnectorId.CHAOXING)
      }
      TodayQuickAction.PARCEL_PICKUP -> {
        parcelDelegate.selectSection(0)
        openSecondaryService(CampusConnectorId.PARCEL)
      }
      TodayQuickAction.PARCEL_IDENTITY -> {
        parcelDelegate.selectSection(1)
        openSecondaryService(CampusConnectorId.PARCEL)
      }
      TodayQuickAction.PARCEL_WAYBILL -> {
        parcelDelegate.selectSection(2)
        openSecondaryService(CampusConnectorId.PARCEL)
      }
    }
  }

  fun toggleWidgetEnabled(type: TodayWidgetType, enabled: Boolean) {
    if (type in TodayWidgetDefaults.FIXED_WIDGET_TYPES) return
    updateTodayWidgets { list ->
      list.map { cfg -> if (cfg.type == type) cfg.copy(enabled = enabled) else cfg }
    }
  }

  fun toggleWidgetSize(type: TodayWidgetType) {
    if (!type.supportsCompact) return
    updateTodayWidgets { list ->
      list.map { cfg ->
        if (cfg.type == type) {
          val nextSize = if (cfg.size == TodayWidgetSize.WIDE) TodayWidgetSize.COMPACT else TodayWidgetSize.WIDE
          cfg.copy(size = nextSize)
        } else {
          cfg
        }
      }
    }
  }

  fun moveWidget(type: TodayWidgetType, delta: Int) {
    if (type in TodayWidgetDefaults.FIXED_WIDGET_TYPES) return
    updateTodayWidgets { list ->
      val fixed = list.filter { it.type in TodayWidgetDefaults.FIXED_WIDGET_TYPES }
      val overview = list.filterNot { it.type in TodayWidgetDefaults.FIXED_WIDGET_TYPES }.toMutableList()
      val idx = overview.indexOfFirst { it.type == type }
      if (idx < 0) return@updateTodayWidgets list
      val target = (idx + delta).coerceIn(0, overview.lastIndex)
      if (target == idx) return@updateTodayWidgets list
      val item = overview.removeAt(idx)
      overview.add(target, item)
      fixed + overview
    }
  }

  fun resetWidgetsToDefault() {
    updateTodayWidgets { TodayWidgetDefaults.defaultWidgets() }
    updateTodayQuickActions { TodayQuickActionDefaults.defaultActions() }
    statusBanner.value = "已恢复默认主页布局与快捷操作"
  }

  fun setWidgetStyle(type: TodayWidgetType, styleKey: String) {
    updateTodayWidgets { list ->
      list.map { cfg -> if (cfg.type == type) cfg.copy(styleKey = styleKey) else cfg }
    }
  }

  fun toggleWidgetPeekSection(type: TodayWidgetType, sectionKey: String) {
    updateTodayWidgets { list ->
      list.map { cfg ->
        if (cfg.type == type) {
          val nextHidden = if (sectionKey in cfg.hiddenPeekSections) {
            cfg.hiddenPeekSections - sectionKey
          } else {
            cfg.hiddenPeekSections + sectionKey
          }
          cfg.copy(hiddenPeekSections = nextHidden)
        } else {
          cfg
        }
      }
    }
  }

  fun applyWidgetPreset(presetKey: String) {
    val preset = when (presetKey) {
      "MINIMAL" -> TodayWidgetDefaults.minimalPreset()
      "COMMAND" -> TodayWidgetDefaults.commandCenterPreset()
      else -> TodayWidgetDefaults.defaultWidgets()
    }
    updateTodayWidgets { preset }
    statusBanner.value = when (presetKey) {
      "MINIMAL" -> "已切换为「极简壁纸」主页预设"
      "COMMAND" -> "已切换为「信息流全览」主页预设"
      else -> "已切换为「均衡默认」主页预设"
    }
  }

  fun cycleCampusCardWidgetMode() {
    val current = localOverrides.value.campusCardWidgetMode ?: uiState.value.campusCardWidgetMode
    val nextMode = current.next()
    localOverrides.value = localOverrides.value.copy(campusCardWidgetMode = nextMode)
    viewModelScope.launch {
      cardModePersistMutex.withLock {
        val latest = localOverrides.value.campusCardWidgetMode ?: nextMode
        runCatching { persistCampusCardWidgetMode(latest) }
      }
    }
  }

  fun calibrateCurrentWeek(targetWeek: Int) {
    val clamped = targetWeek.coerceIn(1, uiState.value.totalWeeks.coerceIn(19, 24))
    val weekOneIso = JwxsScheduleParser.weekOneMondayFromCurrentWeek(clamped)
    userSelectedWeek.value = null
    viewModelScope.launch {
      runCatching { persistWeekOneMondayIso(weekOneIso) }
      statusBanner.value = "已将本周校准为第 $clamped 周"
    }
  }

  fun runLiveDiagnostics() {
    if (shellModal.value.diagnosticsRefreshing) return
    viewModelScope.launch {
      shellModal.value = shellModal.value.copy(diagnosticsRefreshing = true)
      try {
        runCatching { seedDefaults() }
        val snap = uiState.value
        coroutineScope {
          val probes = listOf(
            async {
              val jwxs = resolvedJwxsCoordinator
              if (jwxs != null && (snap.courses.isNotEmpty() || snap.savedJwxsStudentId.isNotBlank())) {
                runCatching { jwxs.refreshWithSavedSession() }
                  .onFailure { if (it is CancellationException) throw it }
              }
            },
            async {
              val wxykt = resolvedWxyktCoordinator
              if (wxykt != null && runCatching { wxykt.hasToken() }.getOrDefault(false)) {
                runCatching {
                  wxykt.refreshWallet().onSuccess { bundle ->
                    cardModal.value = cardModal.value.copy(
                      authenticated = true,
                      monthlyStats = bundle.monthlyStats,
                    )
                  }
                  if (snap.savedElectricity != null) {
                    runCatching { wxykt.refreshSavedElectricity() }
                  }
                }.onFailure { if (it is CancellationException) throw it }
              }
            },
            async {
              val ujing = resolvedUjingCoordinator
              if (ujing != null && runCatching { ujing.isLoggedIn() }.getOrDefault(false)) {
                runCatching { ujing.probeHealth() }
                  .onFailure { if (it is CancellationException) throw it }
              }
            },
            async {
              val cx = resolvedChaoxingCoordinator
              if (cx != null && runCatching { cx.hasSavedSession() }.getOrDefault(false)) {
                runCatching { cx.probeHealth() }
                  .onFailure { if (it is CancellationException) throw it }
              }
            },
          )
          probes.awaitAll()
        }
        statusBanner.value = "服务状态已刷新"
      } finally {
        shellModal.value = shellModal.value.copy(diagnosticsRefreshing = false)
      }
    }
  }

  fun openHelpFor(tab: TguTab) {
    activeHelpTab.value = tab
  }

  fun dismissHelp() {
    activeHelpTab.value = null
  }

  fun showBanner(message: String) {
    statusBanner.value = message
  }

  fun onQuickActionTriggered(actionLabel: String) {
    statusBanner.value = "「$actionLabel」即将上线，敬请期待"
  }

  fun dismissBanner() {
    statusBanner.value = null
  }

  // --- JWXS Timetable & V1.5 Academic Actions (delegated) ---
  fun triggerTimetableSync() = jwxsDelegate.triggerTimetableSync()

  fun syncJwxsAcademicExpansion() = jwxsDelegate.syncAcademicExpansion(silent = false)

  fun queryFreeClassrooms(
    week: Int,
    dayOfWeek: Int,
    startPeriod: Int,
    endPeriod: Int,
    campus: String = "",
    building: String = "",
  ) = jwxsDelegate.queryFreeClassrooms(week, dayOfWeek, startPeriod, endPeriod, campus, building)

  fun queryFreeClassroomsNow(campus: String = "", building: String = "") =
    jwxsDelegate.queryFreeClassroomsNow(uiState.value.currentWeek, uiState.value.bellSlots, campus, building)

  fun forceRefreshFreeClassrooms(campus: String = "", building: String = "") =
    jwxsDelegate.forceRefreshFreeClassrooms(uiState.value.currentWeek, uiState.value.bellSlots, campus, building)

  fun prewarmFreeClassrooms() = jwxsDelegate.prewarmFreeClassroomCatalog()

  fun diagnoseJwxsAcademic() = jwxsDelegate.diagnoseAcademicEndpoints()

  fun dismissJwxsDiagReport() = jwxsDelegate.dismissAcademicDiagReport()

  fun setJwxsRememberCredentials(enabled: Boolean) = jwxsDelegate.setRememberCredentialsEnabled(enabled)

  fun saveCourseOverride(override: JwxsCourseOverride) = jwxsDelegate.saveCourseOverride(override)

  fun deleteCourseOverride(overrideId: String) = jwxsDelegate.deleteCourseOverride(overrideId)

  fun restoreOfficialCourse(targetCourseId: String) = jwxsDelegate.restoreOfficialCourse(targetCourseId)

  fun refreshJwxsCaptcha(preserveError: Boolean = false) = jwxsDelegate.refreshCaptcha(preserveError)

  fun submitJwxsLogin(studentId: String, password: String, captcha: String) =
    jwxsDelegate.submitLogin(studentId, password, captcha)

  fun submitJwxsCookieLogin(rawCookie: String) = jwxsDelegate.submitCookieLogin(rawCookie)

  fun dismissJwxsLogin() = jwxsDelegate.dismissLogin()

  // --- WXYKT Campus Card Actions (delegated) ---
  fun openCampusCard(asSecondary: Boolean = false) = wxyktDelegate.openCampusCard(asSecondary)

  fun dismissCampusCard() = wxyktDelegate.dismissCampusCard()

  fun submitWxyktLogin(studentId: String, password: String) = wxyktDelegate.submitLogin(studentId, password)

  fun refreshWxykt() = wxyktDelegate.refreshWxykt()

  fun loadWxyktMonthlyHistory(yearMonth: YearMonth) = wxyktDelegate.loadMonthlyHistory(yearMonth)

  fun clearWxyktMonthlyHistory() = wxyktDelegate.clearMonthlyHistory()

  // --- Electricity Picker, Bridge & Native CARDTSM Pay (delegated) ---
  fun startElectricityPicker() = electricityDelegate.startElectricityPicker()

  fun rewindElectricityLevel(targetLevel: Int) = electricityDelegate.rewindElectricityLevel(targetLevel)

  fun cancelElectricityPicker() = electricityDelegate.cancelElectricityPicker()

  fun selectElectricityOption(levelDef: ElectricityLevelDef, option: ElectricityOption) =
    electricityDelegate.selectElectricityOption(levelDef, option)

  fun submitElectricityManualInput(levelDef: ElectricityLevelDef, rawInput: String) =
    electricityDelegate.submitElectricityManualInput(levelDef, rawInput)

  fun refreshSavedElectricity() = electricityDelegate.refreshSavedElectricity()

  suspend fun buildAuthenticatedWxyktUrl(routePath: String): String? {
    val coord = resolvedWxyktCoordinator ?: return null
    val token = coord.getSavedToken() ?: return null
    return coord.buildPortalWebUrl(routePath, token)
  }

  suspend fun prepareElectricityRecharge(amountYuan: String): Result<ElectricityRechargeCheckout> =
    electricityDelegate.prepareElectricityRecharge(amountYuan)

  fun diagnoseElectricityCardPay() = electricityDelegate.diagnoseElectricityCardPay()

  fun dismissElectricityDiagReport() = electricityDelegate.dismissElectricityDiagReport()

  fun startQuickAlipayElectricityBridge(onLaunchAlipay: () -> Boolean) =
    electricityDelegate.startQuickAlipayElectricityBridge(onLaunchAlipay)

  fun startDirectCardElectricityPay(amountYuan: String) =
    electricityDelegate.startDirectCardElectricityPay(amountYuan)

  fun checkAlipayBridgeArrival(maxAttempts: Int = 3) =
    electricityDelegate.checkAlipayBridgeArrival(maxAttempts)

  fun updateReadyElectricityPayAmount(newAmountYuan: String) =
    electricityDelegate.updateReadyElectricityPayAmount(newAmountYuan)

  fun consumeBiometricPromptPending() = electricityDelegate.consumeBiometricPromptPending()

  fun reportBiometricElectricityPayError(message: String) =
    electricityDelegate.reportBiometricElectricityPayError(message)

  fun submitBiometricElectricityPay() = electricityDelegate.submitBiometricElectricityPay()

  fun disableBiometricCardPin() = electricityDelegate.disableBiometricCardPin()

  fun submitNativeElectricityPin(cardPin: String, enableBiometricOnSuccess: Boolean = false) =
    electricityDelegate.submitNativeElectricityPin(cardPin, enableBiometricOnSuccess)

  fun cancelElectricityPayFlow() = electricityDelegate.cancelElectricityPayFlow()

  fun clearPendingUjingOrder(category: UjingServiceCategory) =
    ujingDelegate.clearPendingOrder(category)

  // --- PayCode / AuthCode Overlay Actions (delegated) ---
  fun openPayCode(initialMode: CampusCodeMode = CampusCodeMode.PAY_CODE) {
    // Dismiss popup-window ModalBottomSheets so in-window PayCodeOverlay stays on top,
    // while preserving any active in-window secondary scaffold underneath PayCodeOverlay.
    shellModal.update {
      it.copy(
        diagnosticsOpen = false,
        widgetCustomizerOpen = false,
        personalizationOpen = false,
        notificationSettingsOpen = false,
      )
    }
    activeHelpTab.value = null
    jwxsDelegate.closeModal()
    cardModal.update { it.copy(isOpen = false) }
    chaoxingDelegate.closeModal()
    payCodeDelegate.open(initialMode)
  }

  fun openAuthCode() = openPayCode(CampusCodeMode.AUTH_CODE)

  fun selectCampusCodeMode(mode: CampusCodeMode) = payCodeDelegate.selectMode(mode)

  fun forceRefreshPayCodeBatch() = payCodeDelegate.forceRefresh()

  fun dismissPayCode() = payCodeDelegate.dismiss()

  // --- Ujing V1.0 Actions (delegated; unified on immersive Secondary Workbench) ---
  fun openUjingHub(initialCategory: UjingServiceCategory? = null) {
    activateUjingSecondaryHost()
    ujingDelegate.openHub(initialCategory)
  }

  fun selectUjingCategory(category: UjingServiceCategory) =
    ujingDelegate.selectCategory(category)

  fun selectUjingTab(tab: UjingHubTab) = ujingDelegate.selectTab(tab)

  fun trackActiveUjingSession(session: UjingActiveSession) = ujingTrackingDelegate.trackActiveSession(session)

  fun toggleUjingIdleWatch(device: UjingDevice) = ujingTrackingDelegate.toggleIdleWatch(device)

  fun stopUjingTracking(deviceId: String) = ujingTrackingDelegate.stopTracking(deviceId)

  fun syncUjingBillArchive() = ujingTrackingDelegate.syncAllBillArchive(silent = false)

  fun probeUjingWatchesNow() = ujingTrackingDelegate.probeActiveWatchesIfDue(force = true)

  fun refreshUjingCurrentTab() = ujingDelegate.refreshCurrentTab()

  fun ensureUjingCampusRadarLoaded() =
    ujingDelegate.ensureCampusRadarLoaded()

  fun refreshUjingCategoryOrders(category: UjingServiceCategory) =
    ujingDelegate.refreshCategoryOrders(category)

  fun reconnectSavedWasher(device: UjingDevice) = ujingDelegate.reconnectSavedWasher(device)

  fun sendUjingCaptcha(mobile: String) = ujingDelegate.sendCaptcha(mobile)

  fun loginUjing(mobile: String, captcha: String) = ujingDelegate.login(mobile, captcha)

  fun logoutUjing() = ujingDelegate.logout()

  fun searchUjingStores(keyword: String) = ujingDelegate.searchStores(keyword)

  fun selectUjingWasherStore(store: UjingStoreSummary) = ujingDelegate.selectWasherStore(store)

  fun handleScannedUjingQr(rawQr: String) = ujingDelegate.handleScannedQr(rawQr)

  fun payAndPrepareWasher(
    activity: Activity,
    device: UjingDevice,
    mode: UjingWashMode,
    channel: String = "alipay",
    onPaidNeedsBle: (UjingDevice, String) -> Unit,
  ) = ujingDelegate.payAndPrepareWasher(activity, device, mode, channel, onPaidNeedsBle)

  fun executeWasherBleStart(context: Context, device: UjingDevice, orderId: String) =
    ujingDelegate.executeWasherBleStart(context, device, orderId)

  fun clearActiveUjingSession() = ujingDelegate.clearActiveSession()

  fun createWaterOrder(cd: String, moduleId: String) = ujingDelegate.createWaterOrder(cd, moduleId)

  fun saveWaterFixCode(code: String) = ujingDelegate.saveWaterFixCode(code)

  fun toggleWaterFixCode(enabled: Boolean) = ujingDelegate.toggleWaterFixCode(enabled)

  fun selectShowerStore(store: UjingShowerStore) = ujingDelegate.selectShowerStore(store)

  fun saveShowerCode(code6: String, isUpdate: Boolean) = ujingDelegate.saveShowerCode(code6, isUpdate)

  fun activateShowerCode(storeId: String, code8: String, hours: Int) =
    ujingDelegate.activateShowerCode(storeId, code8, hours)

  fun cancelShowerCode(storeId: String, code8: String) =
    ujingDelegate.cancelShowerCode(storeId, code8)

  fun payAndPrepareDryer(
    activity: Activity,
    scanInfo: UjingDryerScanInfo,
    model: UjingDryerModel,
    channel: String = "alipay",
    onPaidNeedsBle: (UjingDryerScanInfo, String) -> Unit,
  ) = ujingDelegate.payAndPrepareDryer(activity, scanInfo, model, channel, onPaidNeedsBle)

  fun executeDryerBleStart(context: Context, scanInfo: UjingDryerScanInfo, orderId: String) =
    ujingDelegate.executeDryerBleStart(context, scanInfo, orderId)

  fun controlWasherCloudStart(orderId: String) = ujingDelegate.controlWasherCloudStart(orderId)

  fun selectDryerSubDevice(subDevice: UjingDryerSubDevice) = ujingDelegate.selectDryerSubDevice(subDevice)

  fun diagnoseDryerCabinet(qrCode: String) = ujingDelegate.diagnoseDryerCabinet(qrCode)

  fun dismissDryerDiagReport() = ujingDelegate.dismissDryerDiagReport()

  fun openUjingRecharge() = ujingTrackingDelegate.openRecharge()

  fun dismissUjingRecharge() = ujingTrackingDelegate.dismissRecharge()

  fun submitUjingRecharge(activity: Activity, item: UjingRechargeItem) =
    ujingTrackingDelegate.submitRecharge(activity, item)

  fun togglePinUjingDevice(deviceId: String) = ujingDelegate.togglePinDevice(deviceId)

  fun renameUjingDevice(deviceId: String, alias: String) = ujingDelegate.renameDevice(deviceId, alias)

  fun deleteUjingDevice(deviceId: String) = ujingDelegate.deleteDevice(deviceId)

  fun openUjingManualQrInput() = ujingDelegate.openManualQrInput()

  // --- Chaoxing V1.0 Actions (delegated) ---
  fun openChaoxingHub(asSecondary: Boolean = false) =
    chaoxingDelegate.openHub(openAsModal = !asSecondary)

  fun dismissChaoxingHub() = chaoxingDelegate.dismissHub()

  fun submitChaoxingPasswordLogin(account: String, password: String) =
    chaoxingDelegate.submitPasswordLogin(account, password)

  fun importChaoxingWebCookies(rawCookieHeader: String) =
    chaoxingDelegate.importWebCookies(rawCookieHeader)

  fun refreshChaoxing() = chaoxingDelegate.refresh()

  fun logoutChaoxing() {
    chaoxingExpansionDelegate.clearTransientState()
    chaoxingDelegate.logout()
  }

  fun diagnoseChaoxingV16() = chaoxingExpansionDelegate.runReadOnlyDiagnostics()

  fun dismissChaoxingDiagReport() = chaoxingExpansionDelegate.dismissDiagReport()

  private data class LocalPrefsOverride(
    val theme: TguThemeMode? = null,
    val pureBlackDark: Boolean? = null,
    val fontFamily: TguFontFamily? = null,
    val layout: TguLayoutMode? = null,
    val visualPerformanceTier: VisualPerformanceTier? = null,
    val jwxsKeepAliveEnabled: Boolean? = null,
    val jwxsRememberCredentials: Boolean? = null,
    val jwxsLastSection: Int? = null,
    val jwxsDefaultFreeZone: String? = null,
    val timetableGridView: Boolean? = null,
    val todayWidgets: List<TodayWidgetConfig>? = null,
    val todayQuickActions: List<TodayQuickAction>? = null,
    val campusCardWidgetMode: CampusCardWidgetMode? = null,
    val campusCardLastSection: Int? = null,
    val ujingLastTab: UjingHubTab? = null,
    val chaoxingLastSection: Int? = null,
    val developerModeEnabled: Boolean? = null,
  )

  private data class NavState(
    val tab: TguTab,
    val weekOverride: Int?,
    val overrides: LocalPrefsOverride,
  )

  private data class V1ModalState(
    val payCode: PayCodeModalState,
    val ujing: UjingHubState,
    val chaoxing: ChaoxingModalState,
    val chaoxingExpansion: ChaoxingExpansionState,
    val jwxsAcademic: JwxsAcademicState,
    val wxyktMonthlyHistory: WxyktMonthlyHistoryState,
  )

  private data class V1DataState(
    val ujingDevices: List<UjingDevice>,
    val chaoxingCourses: List<ChaoxingCourse>,
    val chaoxingTodos: List<ChaoxingTodoItem>,
    val chaoxingNotices: List<ChaoxingNotice>,
  )

  private data class V15DataState(
    val grades: List<JwxsGradeItem>,
    val planModules: List<JwxsPlanModule>,
    val courseOverrides: List<JwxsCourseOverride>,
    val trackedMachines: List<TrackedUjingMachine>,
    val billHistory: List<UjingBillHistoryItem>,
    val electricitySnapshots: List<ElectricityDailySnapshot>,
  )

  private data class V20ParcelDataState(
    val pickups: List<ParcelPickupItem>,
    val waybills: List<ParcelWaybill>,
    val hub: ParcelHubState,
  )

  private data class CombinedDataState(
    val base: CampusDataState,
    val v1: V1DataState,
    val v15: V15DataState,
    val v20: V20ParcelDataState,
  )

  private data class ShellModalState(
    val activeSecondaryService: CampusConnectorId? = null,
    val diagnosticsOpen: Boolean = false,
    val diagnosticsRefreshing: Boolean = false,
    val widgetCustomizerOpen: Boolean = false,
    val widgetCustomizerInitialTab: Int = 0,
    val widgetCustomizerRequestSeq: Int = 0,
    val personalizationOpen: Boolean = false,
    val notificationSettingsOpen: Boolean = false,
  )

  private data class OverlayState(
    val shell: ShellModalState,
    val help: TguTab?,
    val banner: String?,
    val jwxs: JwxsModalState,
    val card: CardModalState,
  )

  private data class CampusDataState(
    val courses: List<CourseSession>,
    val bells: List<BellSlot>,
    val wallet: WalletSnapshot?,
    val transactions: List<CardTransaction>,
    val health: List<ConnectorHealth>,
  )

  companion object {
    private const val AUTO_REFRESH_COOLDOWN_MS = 3L * 60_000L

    fun factory(container: AppContainer): ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return TguHubViewModel(
            coursesFlow = container.repository.observeEffectiveCourses(),
            bellSlotsFlow = container.repository.observeBellSlots(),
            walletFlow = container.repository.observeWallet(),
            transactionsFlow = container.repository.observeTransactions(),
            healthFlow = container.repository.observeConnectorHealth(),
            ujingDevicesFlow = container.repository.observeUjingDevices(),
            chaoxingCoursesFlow = container.repository.observeChaoxingCourses(),
            chaoxingTodosFlow = container.repository.observeChaoxingTodos(),
            chaoxingNoticesFlow = container.repository.observeChaoxingNotices(),
            jwxsGradesFlow = container.repository.observeJwxsGrades(),
            jwxsPlanModulesFlow = container.repository.observeJwxsPlanModules(),
            jwxsCourseOverridesFlow = container.repository.observeCourseOverrides(),
            ujingTrackedMachinesFlow = container.repository.observeTrackedUjingMachines(),
            ujingBillHistoryFlow = container.repository.observeUjingBillHistory(),
            electricitySnapshotsFlow = container.repository.observeAllElectricitySnapshots(),
            parcelPickupItemsFlow = container.repository.observeParcelPickupItems(),
            parcelWaybillsFlow = container.repository.observeParcelWaybills(),
            preferencesFlow = container.preferencesStore.preferences,
            persistThemeMode = { container.preferencesStore.setThemeModeKey(it) },
            persistPureBlackDark = { container.preferencesStore.setPureBlackDark(it) },
            persistFontFamily = { container.preferencesStore.setFontFamilyKey(it) },
            persistLayoutMode = { container.preferencesStore.setLayoutModeKey(it) },
            persistVisualPerformanceTier = { container.preferencesStore.setVisualPerformanceTierKey(it) },
            persistJwxsKeepAlive = { container.preferencesStore.setJwxsKeepAliveEnabled(it) },
            persistJwxsRememberCredentials = { container.preferencesStore.setJwxsRememberCredentials(it) },
            persistJwxsLastSection = { container.preferencesStore.setJwxsLastSection(it) },
            persistJwxsDefaultFreeZone = { container.preferencesStore.setJwxsDefaultFreeZone(it) },
            persistTimetableGridView = { container.preferencesStore.setTimetableGridView(it) },
            persistClassReminder = { e, m -> container.preferencesStore.setClassReminder(e, m) },
            persistExamReminder = { e, m -> container.preferencesStore.setExamReminder(e, m) },
            persistElectricityAlert = { e, t -> container.preferencesStore.setElectricityAlert(e, t) },
            persistUjingBalanceAlert = { e, y -> container.preferencesStore.setUjingBalanceAlert(e, y) },
            persistChaoxingAlert = { e -> container.preferencesStore.setChaoxingAlert(e) },
            persistBackgroundSync = { e, m -> container.preferencesStore.setBackgroundSync(e, m) },
            persistChaoxingShowOverdue = { s -> container.preferencesStore.setChaoxingShowOverdueUnsubmitted(s) },
            persistPayCodeAntiScreenshot = { container.preferencesStore.setPayCodeAntiScreenshot(it) },
            persistDeveloperMode = { container.preferencesStore.setDeveloperModeEnabled(it) },
            persistWeekOneMondayIso = { container.preferencesStore.setWeekOneMondayIso(it) },
            persistTodayWidgets = { container.preferencesStore.saveTodayWidgets(it) },
            persistTodayQuickActions = { container.preferencesStore.saveTodayQuickActions(it) },
            persistCampusCardWidgetMode = { container.preferencesStore.setCampusCardWidgetMode(it) },
            persistCampusCardLastSection = { container.preferencesStore.setCampusCardLastSection(it) },
            persistUjingLastCategory = { container.preferencesStore.setUjingLastCategory(it) },
            persistChaoxingLastSection = { container.preferencesStore.setChaoxingLastSection(it) },
            persistPendingAlipayBridge = { container.preferencesStore.savePendingAlipayBridge(it) },
            saveCourseOverrideAction = { container.repository.saveCourseOverride(it) },
            deleteCourseOverrideAction = { container.repository.deleteCourseOverride(it) },
            deleteOverridesForCourseAction = { container.repository.deleteOverridesForCourse(it) },
            saveTrackedUjingMachineAction = { container.repository.upsertTrackedUjingMachine(it) },
            deleteTrackedUjingMachineAction = { container.repository.deleteTrackedUjingMachine(it) },
            jwxsCoordinatorProvider = { container.jwxsCoordinator },
            wxyktCoordinatorProvider = { container.wxyktCoordinator },
            ujingCoordinatorProvider = { container.ujingCoordinator },
            ujingBleControllerProvider = { container.ujingBleController },
            chaoxingCoordinatorProvider = { container.chaoxingCoordinator },
            parcelCoordinatorProvider = { container.parcelCoordinator },
            repository = container.repository,
            computeDispatcher = Dispatchers.Default,
            ioDispatcher = Dispatchers.IO,
            coldStartDelayMs = 1_200L,
            seedDefaults = { container.repository.seedDefaultsIfEmpty() },
          ) as T
        }
      }
  }
}
