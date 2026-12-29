package com.togouni.app.hub

import com.togouni.core.data.CampusHubRepository
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.designsystem.components.ShieldHealthState
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguFontFamily
import com.togouni.core.designsystem.theme.TguThemeMode
import com.togouni.core.model.CampusCardWidgetMode
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.TianGongDefaultBells
import com.togouni.core.model.TodayQuickAction
import com.togouni.core.model.TodayQuickActionDefaults
import com.togouni.core.model.TodayWidgetConfig
import com.togouni.core.model.TodayWidgetSize
import com.togouni.core.model.TodayWidgetType
import com.togouni.core.model.UjingServiceCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TguHubViewModelTest {
  private val dispatcher = StandardTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(dispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun hubViewModel_persistsPreferencesAndHandlesAllModals() = runTest(dispatcher) {
    val prefsFlow = MutableStateFlow(TguAppPreferences())
    var persistedTheme: String? = null
    var persistedLayout: String? = null
    var persistedTimetableGrid: Boolean? = null
    var persistedReminder: Pair<Boolean, Int>? = null
    var persistedExamReminder: Pair<Boolean, Int>? = null
    var persistedElecAlert: Pair<Boolean, Int>? = null
    var persistedUjingAlert: Pair<Boolean, Int>? = null
    var persistedChaoxingAlert: Boolean? = null
    var persistedBgSync: Pair<Boolean, Int>? = null
    var persistedShowOverdue: Boolean? = null
    var persistedAntiScreenshot: Boolean? = null
    var persistedWeekOneIso: String? = null
    var persistedWidgets: List<TodayWidgetConfig>? = null
    var persistedCardMode: CampusCardWidgetMode? = null

    val vm = TguHubViewModel(
      coursesFlow = flowOf(emptyList()),
      bellSlotsFlow = flowOf(TianGongDefaultBells.slots),
      walletFlow = flowOf(null),
      healthFlow = flowOf(CampusHubRepository.defaultConnectorHealth()),
      preferencesFlow = prefsFlow,
      persistThemeMode = {
        persistedTheme = it
        prefsFlow.value = prefsFlow.value.copy(themeModeKey = it)
      },
      persistLayoutMode = {
        persistedLayout = it
        prefsFlow.value = prefsFlow.value.copy(layoutModeKey = it)
      },
      persistTimetableGridView = {
        persistedTimetableGrid = it
        prefsFlow.value = prefsFlow.value.copy(timetableGridView = it)
      },
      persistClassReminder = { e, m ->
        persistedReminder = e to m
        prefsFlow.value = prefsFlow.value.copy(classReminderEnabled = e, classReminderMinutesBefore = m)
      },
      persistExamReminder = { e, m ->
        persistedExamReminder = e to m
        prefsFlow.value = prefsFlow.value.copy(examReminderEnabled = e, examReminderMinutesBefore = m)
      },
      persistElectricityAlert = { e, t ->
        persistedElecAlert = e to t
        prefsFlow.value = prefsFlow.value.copy(electricityAlertEnabled = e, electricityAlertThreshold = t)
      },
      persistUjingBalanceAlert = { e, y ->
        persistedUjingAlert = e to y
        prefsFlow.value = prefsFlow.value.copy(ujingBalanceAlertEnabled = e, ujingBalanceAlertThresholdYuan = y)
      },
      persistChaoxingAlert = { e ->
        persistedChaoxingAlert = e
        prefsFlow.value = prefsFlow.value.copy(chaoxingAlertEnabled = e)
      },
      persistBackgroundSync = { e, m ->
        persistedBgSync = e to m
        prefsFlow.value = prefsFlow.value.copy(backgroundSyncEnabled = e, backgroundSyncIntervalMinutes = m)
      },
      persistChaoxingShowOverdue = { s ->
        persistedShowOverdue = s
        prefsFlow.value = prefsFlow.value.copy(chaoxingShowOverdueUnsubmitted = s)
      },
      persistPayCodeAntiScreenshot = { enabled ->
        persistedAntiScreenshot = enabled
        prefsFlow.value = prefsFlow.value.copy(payCodeAntiScreenshot = enabled)
      },
      persistWeekOneMondayIso = { iso ->
        persistedWeekOneIso = iso
        prefsFlow.value = prefsFlow.value.copy(weekOneMondayIso = iso)
      },
      persistTodayWidgets = { list ->
        persistedWidgets = list
        prefsFlow.value = prefsFlow.value.copy(todayWidgets = list)
      },
      persistCampusCardWidgetMode = { mode ->
        persistedCardMode = mode
        prefsFlow.value = prefsFlow.value.copy(campusCardWidgetMode = mode)
      },
    )
    val job = backgroundScope.launch { vm.uiState.collect {} }
    advanceUntilIdle()

    assertEquals(TguTab.TODAY, vm.uiState.value.selectedTab)
    assertEquals(ShieldHealthState.OK, vm.uiState.value.shieldState)
    assertTrue(vm.uiState.value.payCodeAntiScreenshot)

    vm.selectTab("settings")
    vm.selectThemeMode(TguThemeMode.DARK)
    vm.selectLayoutMode(TguLayoutMode.COMPACT_GRID)
    vm.setTimetableGridView(false)
    vm.setClassReminder(true, 20)
    vm.setExamReminder(true, 1440)
    vm.setElectricityAlert(true, 30)
    vm.setUjingBalanceAlert(true, 10)
    vm.setChaoxingAlert(true)
    vm.setBackgroundSync(true, 30)
    vm.setChaoxingShowOverdueUnsubmitted(false)
    vm.setPayCodeAntiScreenshot(false)
    vm.selectWeek(25)
    vm.setDiagnosticsOpen(true)
    vm.openHelpFor(TguTab.CAMPUS)
    vm.openCampusCard()
    advanceUntilIdle()

    val prePayCode = vm.uiState.value
    assertEquals(TguTab.SETTINGS, prePayCode.selectedTab)
    assertEquals("DARK", persistedTheme)
    assertEquals("COMPACT_GRID", persistedLayout)
    assertEquals(false, persistedTimetableGrid)
    assertFalse(prePayCode.timetableGridView)
    assertEquals(TguThemeMode.DARK, TguThemeMode.fromKey("AMOLED_BLACK"))
    assertEquals(TguThemeMode.SYSTEM, TguThemeMode.fromKey("DYNAMIC_MONET"))
    assertEquals(true to 20, persistedReminder)
    assertEquals(true to 1440, persistedExamReminder)
    assertEquals(true to 30, persistedElecAlert)
    assertEquals(true to 10, persistedUjingAlert)
    assertEquals(true, persistedChaoxingAlert)
    assertEquals(true to 30, persistedBgSync)
    assertEquals(false, persistedShowOverdue)
    assertTrue(prePayCode.examReminderEnabled)
    assertEquals(1440, prePayCode.examReminderMinutesBefore)
    assertTrue(prePayCode.electricityAlertEnabled)
    assertEquals(30, prePayCode.electricityAlertThreshold)
    assertTrue(prePayCode.ujingBalanceAlertEnabled)
    assertEquals(10, prePayCode.ujingBalanceAlertThresholdYuan)
    assertTrue(prePayCode.chaoxingAlertEnabled)
    assertTrue(prePayCode.backgroundSyncEnabled)
    assertEquals(30, prePayCode.backgroundSyncIntervalMinutes)
    assertFalse(prePayCode.chaoxingShowOverdueUnsubmitted)
    assertEquals(false, persistedAntiScreenshot)
    assertFalse(prePayCode.payCodeAntiScreenshot)
    assertEquals(19, prePayCode.selectedWeek) // clamped to totalWeeks=19
    assertTrue(prePayCode.classReminderEnabled)
    assertEquals(20, prePayCode.classReminderMinutesBefore)
    assertTrue(prePayCode.isDiagnosticsOpen)
    assertTrue(prePayCode.isCampusCardOpen)
    assertEquals(TguTab.CAMPUS, prePayCode.activeHelpTab)

    // Opening PayCode (e.g. from Quick Settings Tile) must dismiss open popup modals so it stays on top.
    vm.openPayCode()
    advanceUntilIdle()
    val state = vm.uiState.value
    assertTrue(state.isPayCodeOpen)
    assertFalse(state.isDiagnosticsOpen)
    assertFalse(state.isCampusCardOpen)
    assertNull(state.activeHelpTab)

    vm.dismissBanner()
    vm.dismissPayCode()
    // Rapid back-to-back mutations (without intermediate advanceUntilIdle) must never drop updates.
    vm.cycleCampusCardWidgetMode()
    vm.cycleCampusCardWidgetMode()
    vm.toggleWidgetSize(TodayWidgetType.CAMPUS_CARD)
    vm.toggleWidgetEnabled(TodayWidgetType.LAUNDRY, false)
    vm.toggleWidgetEnabled(TodayWidgetType.NEXT_CLASS, false)
    vm.toggleWidgetEnabled(TodayWidgetType.QUICK_ACTIONS, false)
    vm.moveWidget(TodayWidgetType.CAMPUS_CARD, -1)
    vm.moveWidget(TodayWidgetType.GPA, -1)
    vm.calibrateCurrentWeek(15)
    advanceUntilIdle()

    assertEquals(CampusCardWidgetMode.TURNOVER, persistedCardMode)
    assertEquals(CampusCardWidgetMode.TURNOVER, vm.uiState.value.campusCardWidgetMode)
    val savedWidgets = requireNotNull(persistedWidgets)
    assertEquals(TodayWidgetSize.WIDE, savedWidgets.first { it.type == TodayWidgetType.CAMPUS_CARD }.size)
    assertFalse(savedWidgets.first { it.type == TodayWidgetType.LAUNDRY }.enabled)
    assertTrue(savedWidgets.first { it.type == TodayWidgetType.NEXT_CLASS }.enabled)
    assertTrue(savedWidgets.first { it.type == TodayWidgetType.QUICK_ACTIONS }.enabled)
    // Fixed top items stay pinned at 0..1; GPA moved ahead of CAMPUS_CARD into slot 2.
    assertEquals(0, savedWidgets.indexOfFirst { it.type == TodayWidgetType.NEXT_CLASS })
    assertEquals(1, savedWidgets.indexOfFirst { it.type == TodayWidgetType.QUICK_ACTIONS })
    assertEquals(2, savedWidgets.indexOfFirst { it.type == TodayWidgetType.GPA })
    assertEquals(3, savedWidgets.indexOfFirst { it.type == TodayWidgetType.CAMPUS_CARD })
    assertEquals(15, vm.uiState.value.currentWeek)
    assertTrue(!persistedWeekOneIso.isNullOrBlank())

    vm.dismissBanner()
    advanceUntilIdle()
    assertNull(vm.uiState.value.statusBanner)
    assertFalse(vm.uiState.value.isPayCodeOpen)

    job.cancel()
  }

  @Test
  fun shieldState_aggregatesOkWarningAndErrorCorrectly() {
    val okList = listOf(
      ConnectorHealth(CampusConnectorId.JWXS, "jwxs", ConnectorStatus.HEALTHY, "ok"),
      ConnectorHealth(CampusConnectorId.WXYKT, "wxykt", ConnectorStatus.NOT_CONFIGURED, "init"),
    )
    assertEquals(ShieldHealthState.OK, TguHubUiState.computeShieldState(okList))

    val warnList = okList + ConnectorHealth(
      CampusConnectorId.CHAOXING,
      "cx",
      ConnectorStatus.SESSION_EXPIRED,
      "expired",
    )
    assertEquals(ShieldHealthState.WARNING, TguHubUiState.computeShieldState(warnList))

    val errList = warnList + ConnectorHealth(
      CampusConnectorId.UJING,
      "uj",
      ConnectorStatus.ERROR,
      "timeout",
    )
    assertEquals(ShieldHealthState.ERROR, TguHubUiState.computeShieldState(errList))
  }

  @Test
  fun personalizationAndJwxsKeepAlive_persistAndUpdateState() = runTest(dispatcher) {
    val prefsFlow = MutableStateFlow(TguAppPreferences())
    var savedPureBlack: Boolean? = null
    var savedKeepAlive: Boolean? = null

    val vm = TguHubViewModel(
      coursesFlow = flowOf(emptyList()),
      bellSlotsFlow = flowOf(TianGongDefaultBells.slots),
      walletFlow = flowOf(null),
      healthFlow = flowOf(CampusHubRepository.defaultConnectorHealth()),
      preferencesFlow = prefsFlow,
      persistPureBlackDark = {
        savedPureBlack = it
        prefsFlow.value = prefsFlow.value.copy(pureBlackDark = it)
      },
      persistJwxsKeepAlive = {
        savedKeepAlive = it
        prefsFlow.value = prefsFlow.value.copy(jwxsKeepAliveEnabled = it)
      },
    )
    val job = launch { vm.uiState.collect {} }
    advanceUntilIdle()

    vm.setPersonalizationOpen(true)
    vm.setPureBlackDark(true)
    vm.setJwxsKeepAliveEnabled(false)
    advanceUntilIdle()

    assertTrue(vm.uiState.value.isPersonalizationOpen)
    assertEquals(true, savedPureBlack)
    assertTrue(vm.uiState.value.pureBlackDark)
    assertEquals(false, savedKeepAlive)
    assertFalse(vm.uiState.value.jwxsKeepAliveEnabled)

    vm.setPureBlackDark(false)
    advanceUntilIdle()
    assertFalse(vm.uiState.value.pureBlackDark)

    job.cancel()
  }

  @Test
  fun widgetSubmenusAndNotificationSheet_persistAcrossColdRestarts() = runTest(dispatcher) {
    val prefsFlow = MutableStateFlow(
      TguAppPreferences(
        campusCardLastSection = 2,
        ujingLastCategory = "SHOWER",
        chaoxingLastSection = 1,
      ),
    )
    var savedCardSection: Int? = null
    var savedUjingCategory: String? = null
    var savedChaoxingSection: Int? = null

    val vm = TguHubViewModel(
      coursesFlow = flowOf(emptyList()),
      bellSlotsFlow = flowOf(TianGongDefaultBells.slots),
      walletFlow = flowOf(null),
      healthFlow = flowOf(CampusHubRepository.defaultConnectorHealth()),
      preferencesFlow = prefsFlow,
      persistCampusCardLastSection = {
        savedCardSection = it
        prefsFlow.value = prefsFlow.value.copy(campusCardLastSection = it)
      },
      persistUjingLastCategory = {
        savedUjingCategory = it
        prefsFlow.value = prefsFlow.value.copy(ujingLastCategory = it)
      },
      persistChaoxingLastSection = {
        savedChaoxingSection = it
        prefsFlow.value = prefsFlow.value.copy(chaoxingLastSection = it)
      },
    )
    val job = backgroundScope.launch { vm.uiState.collect {} }
    advanceUntilIdle()

    // Cold-start restores all 3 persisted secondary tabs from DataStore
    assertEquals(2, vm.uiState.value.campusCardLastSection)
    assertEquals(UjingServiceCategory.SHOWER, vm.uiState.value.ujingLastCategory)
    assertEquals(1, vm.uiState.value.chaoxingLastSection)

    // Opening Ujing hub without explicit category restores persisted SHOWER tab
    vm.openUjingHub()
    advanceUntilIdle()
    assertEquals(UjingServiceCategory.SHOWER, vm.uiState.value.ujingHub.activeCategory)

    // Switching secondary menus persists immediately (including Chaoxing V1.6 4-tab range 0..3)
    vm.setCampusCardLastSection(1)
    vm.selectUjingCategory(UjingServiceCategory.DRYER)
    vm.setChaoxingLastSection(3)
    vm.setNotificationSettingsOpen(true)
    advanceUntilIdle()

    assertEquals(1, savedCardSection)
    assertEquals("DRYER", savedUjingCategory)
    assertEquals(3, savedChaoxingSection)
    assertEquals(3, vm.uiState.value.chaoxingLastSection)
    assertTrue(vm.uiState.value.isNotificationSettingsOpen)

    // PayCode overlay dismisses open Notification Settings sheet cleanly
    vm.openPayCode()
    advanceUntilIdle()
    assertFalse(vm.uiState.value.isNotificationSettingsOpen)

    job.cancel()
  }

  @Test
  fun secondaryHostAndPerformanceTier_persistAndAvoidDuplicateModals() = runTest(dispatcher) {
    val prefsFlow = MutableStateFlow(TguAppPreferences(visualPerformanceTierKey = "BALANCED", termCode = "2026-2027-1-1"))
    var savedTier: String? = null

    val vm = TguHubViewModel(
      coursesFlow = flowOf(emptyList()),
      bellSlotsFlow = flowOf(TianGongDefaultBells.slots),
      walletFlow = flowOf(null),
      healthFlow = flowOf(CampusHubRepository.defaultConnectorHealth()),
      preferencesFlow = prefsFlow,
      persistVisualPerformanceTier = {
        savedTier = it
        prefsFlow.value = prefsFlow.value.copy(visualPerformanceTierKey = it)
      },
    )
    val job = backgroundScope.launch { vm.uiState.collect {} }
    advanceUntilIdle()

    // Cold-start restores persisted tier and termCode
    assertEquals(VisualPerformanceTier.BALANCED, vm.uiState.value.visualPerformanceTier)
    assertEquals("2026-2027-1-1", vm.uiState.value.termCode)

    // Selecting performance tier persists immediately
    vm.selectVisualPerformanceTier(VisualPerformanceTier.LITE)
    advanceUntilIdle()
    assertEquals("LITE", savedTier)
    assertEquals(VisualPerformanceTier.LITE, vm.uiState.value.visualPerformanceTier)

    // Opening secondary service closes open popup modals and does NOT spawn duplicate service modal
    vm.setDiagnosticsOpen(true)
    advanceUntilIdle()
    assertTrue(vm.uiState.value.isDiagnosticsOpen)

    vm.openSecondaryService(CampusConnectorId.WXYKT)
    advanceUntilIdle()
    assertEquals(CampusConnectorId.WXYKT, vm.uiState.value.activeSecondaryService)
    assertFalse(vm.uiState.value.isDiagnosticsOpen)
    assertFalse(vm.uiState.value.isCampusCardOpen)

    // Opening PayCode from secondary screen preserves activeSecondaryService underneath PayCodeOverlay
    vm.openPayCode()
    advanceUntilIdle()
    assertTrue(vm.uiState.value.isPayCodeOpen)
    assertEquals(CampusConnectorId.WXYKT, vm.uiState.value.activeSecondaryService)
    vm.dismissPayCode()

    // Opening Ujing secondary screen and triggering manual QR always stays on unified secondary host
    vm.openSecondaryService(CampusConnectorId.UJING)
    advanceUntilIdle()
    assertEquals(CampusConnectorId.UJING, vm.uiState.value.activeSecondaryService)

    vm.dismissSecondaryService()
    advanceUntilIdle()
    assertNull(vm.uiState.value.activeSecondaryService)

    // Triggering manual QR from outside Ujing secondary screen routes straight into Ujing secondary host
    vm.openUjingManualQrInput()
    advanceUntilIdle()
    assertEquals(CampusConnectorId.UJING, vm.uiState.value.activeSecondaryService)
    assertEquals(1, vm.uiState.value.ujingHub.manualQrRequestedNonce)

    // Dismissing secondary screen clears transient nonce and activeSecondaryService
    vm.dismissSecondaryService()
    advanceUntilIdle()
    assertNull(vm.uiState.value.activeSecondaryService)
    assertEquals(0, vm.uiState.value.ujingHub.manualQrRequestedNonce)

    // ParcelHub V2.0 now opens immersive secondary screen cleanly and dismisses cleanly
    vm.openSecondaryService(CampusConnectorId.PARCEL)
    advanceUntilIdle()
    assertEquals(CampusConnectorId.PARCEL, vm.uiState.value.activeSecondaryService)
    vm.dismissSecondaryService()
    advanceUntilIdle()
    assertNull(vm.uiState.value.activeSecondaryService)

    job.cancel()
  }

  @Test
  fun v15JwxsSectionsUjingFiveTabAndCourseOverrides_persistAndIsolateState() = runTest(dispatcher) {
    val prefsFlow = MutableStateFlow(
      TguAppPreferences(
        jwxsLastSection = 2,
        jwxsRememberCredentials = true,
        ujingLastCategory = "STATS",
      ),
    )
    var savedJwxsSection: Int? = null
    var savedUjingKey: String? = null
    var savedOverrideId: String? = null
    var deletedOverrideId: String? = null
    var restoredCourseId: String? = null

    val vm = TguHubViewModel(
      coursesFlow = flowOf(emptyList()),
      bellSlotsFlow = flowOf(TianGongDefaultBells.slots),
      walletFlow = flowOf(null),
      healthFlow = flowOf(CampusHubRepository.defaultConnectorHealth()),
      preferencesFlow = prefsFlow,
      persistJwxsLastSection = {
        savedJwxsSection = it
        prefsFlow.value = prefsFlow.value.copy(jwxsLastSection = it)
      },
      persistUjingLastCategory = {
        savedUjingKey = it
        prefsFlow.value = prefsFlow.value.copy(ujingLastCategory = it)
      },
      saveCourseOverrideAction = { savedOverrideId = it.id },
      deleteCourseOverrideAction = { deletedOverrideId = it },
      deleteOverridesForCourseAction = { restoredCourseId = it },
    )
    val job = backgroundScope.launch { vm.uiState.collect {} }
    advanceUntilIdle()

    // Cold-start restores V1.5 JWXS section, remember-credentials flag, and Ujing 5th STATS tab
    assertEquals(2, vm.uiState.value.jwxsLastSection)
    assertTrue(vm.uiState.value.jwxsRememberCredentials)
    assertEquals(UjingHubTab.STATS, vm.uiState.value.ujingLastTab)

    // Clamps out-of-range section and persists valid section
    vm.setJwxsLastSection(9)
    advanceUntilIdle()
    assertEquals(3, savedJwxsSection)
    assertEquals(3, vm.uiState.value.jwxsLastSection)

    // Selecting 5th Ujing tab persists STATS; legacy category API stays backward-compatible
    vm.selectUjingTab(UjingHubTab.STATS)
    advanceUntilIdle()
    assertEquals("STATS", savedUjingKey)
    assertEquals(UjingHubTab.STATS, vm.uiState.value.ujingHub.activeTab)

    vm.selectUjingCategory(UjingServiceCategory.WATER)
    advanceUntilIdle()
    assertEquals("WATER", savedUjingKey)
    assertEquals(UjingHubTab.WATER, vm.uiState.value.ujingHub.activeTab)
    assertEquals(UjingServiceCategory.WATER, vm.uiState.value.ujingHub.activeCategory)

    // Course override CRUD callbacks dispatch cleanly
    vm.saveCourseOverride(
      com.togouni.core.model.JwxsCourseOverride(
        id = "ov_test_1",
        overrideType = com.togouni.core.model.JwxsCourseOverrideType.CUSTOM_COURSE,
        courseName = "算法竞赛讨论",
      ),
    )
    vm.deleteCourseOverride("ov_test_1")
    vm.restoreOfficialCourse("course_101")
    advanceUntilIdle()
    assertEquals("ov_test_1", savedOverrideId)
    assertEquals("ov_test_1", deletedOverrideId)
    assertEquals("course_101", restoredCourseId)

    // Clearing historical WXYKT view leaves live monthlyStats untouched
    vm.clearWxyktMonthlyHistory()
    advanceUntilIdle()
    assertEquals("", vm.uiState.value.wxyktMonthlyHistory.selectedYearMonth)

    job.cancel()
  }

  @Test
  fun coldStartHydratesUjingPreferredStoreDevicesImmediatelyFromPersistedSlotsOrCachedStores() = runTest(dispatcher) {
    val persistedSlot = com.togouni.core.model.UjingStoreDeviceSlot(
      deviceId = "slot_1",
      deviceNo = "0/1",
      deviceName = "波轮机",
      deviceTypeId = 1,
      deviceTypeName = "波轮机",
      isIdle = false,
      idleCount = 0,
      totalCount = 1,
    )
    val prefsFlow = MutableStateFlow(
      TguAppPreferences(
        ujingPreferredStoreId = "st_east_5",
        ujingPreferredStoreName = "东苑5号楼2区-5楼",
        ujingPreferredStoreDevicesStoreId = "st_east_5",
        ujingPreferredStoreDevices = listOf(persistedSlot),
      ),
    )
    val vm = TguHubViewModel(
      coursesFlow = flowOf(emptyList()),
      bellSlotsFlow = flowOf(TianGongDefaultBells.slots),
      walletFlow = flowOf(null),
      healthFlow = flowOf(CampusHubRepository.defaultConnectorHealth()),
      preferencesFlow = prefsFlow,
    )
    val job = backgroundScope.launch { vm.uiState.collect {} }
    advanceUntilIdle()

    // Persisted preferred store slots appear immediately on frame 1 without waiting for network refresh
    assertEquals("st_east_5", vm.uiState.value.ujingHub.selectedStoreId)
    assertEquals(1, vm.uiState.value.ujingHub.storeDevices.size)
    assertEquals("波轮机", vm.uiState.value.ujingHub.storeDevices[0].deviceName)

    // When preferred store changes before persisted slots are saved, falls back cleanly to ujingCachedStores deviceTags
    prefsFlow.value = TguAppPreferences(
      ujingPreferredStoreId = "st_east_114",
      ujingPreferredStoreName = "东苑1-1-4",
      ujingPreferredStoreDevicesStoreId = "st_east_5",
      ujingPreferredStoreDevices = listOf(persistedSlot),
      ujingCachedStores = listOf(
        com.togouni.core.model.UjingStoreSummary(
          storeId = "st_east_114",
          storeName = "东苑1-1-4",
          subjectName = "工大-工大",
          deviceTags = listOf(
            com.togouni.core.model.UjingStoreDeviceTag(
              deviceTypeId = 2,
              deviceTypeName = "滚筒机",
              idleCount = 2,
              totalCount = 4,
            ),
          ),
        ),
      ),
    )
    advanceUntilIdle()
    assertEquals(1, vm.uiState.value.ujingHub.storeDevices.size)
    assertEquals("滚筒机", vm.uiState.value.ujingHub.storeDevices[0].deviceName)
    assertEquals(2, vm.uiState.value.ujingHub.storeDevices[0].idleCount)

    job.cancel()
  }

  @Test
  fun withoutRootSheetModalFlags_isolatesRootSheetTogglesWhilePreservingPayCodeAndData() {
    val base = TguHubUiState(selectedWeek = 6, isPayCodeOpen = true)
    assertTrue(base.withoutRootSheetModalFlags() === base)

    val withSheets = base.copy(
      isDiagnosticsOpen = true,
      isPersonalizationOpen = true,
      isNotificationSettingsOpen = true,
      isWidgetCustomizerOpen = true,
      widgetCustomizerInitialTab = 1,
      widgetCustomizerRequestSeq = 3,
      activeHelpTab = TguTab.TODAY,
      isJwxsLoginOpen = true,
      isCampusCardOpen = true,
      isChaoxingOpen = true,
    )
    val stripped = withSheets.withoutRootSheetModalFlags()
    assertEquals(base, stripped)
    assertTrue(stripped.isPayCodeOpen)
    assertFalse(stripped.isDiagnosticsOpen)
    assertFalse(stripped.isPersonalizationOpen)
    assertFalse(stripped.isNotificationSettingsOpen)
    assertFalse(stripped.isWidgetCustomizerOpen)
    assertEquals(0, stripped.widgetCustomizerInitialTab)
    assertEquals(0, stripped.widgetCustomizerRequestSeq)
    assertNull(stripped.activeHelpTab)
    assertFalse(stripped.isJwxsLoginOpen)
    assertFalse(stripped.isCampusCardOpen)
    assertFalse(stripped.isChaoxingOpen)
  }

  @Test
  fun quickActions_crudRespectsBoundsPersistsAndDeepLinksEveryServiceTag() = runTest {
    val prefsFlow = MutableStateFlow(TguAppPreferences())
    var persistedActions: List<TodayQuickAction>? = null
    val vm = TguHubViewModel(
      coursesFlow = MutableStateFlow(emptyList()),
      bellSlotsFlow = MutableStateFlow(emptyList()),
      walletFlow = MutableStateFlow(null),
      healthFlow = MutableStateFlow(emptyList()),
      preferencesFlow = prefsFlow,
      persistTodayQuickActions = { actions ->
        persistedActions = actions
        prefsFlow.value = prefsFlow.value.copy(todayQuickActions = actions)
      },
      computeDispatcher = StandardTestDispatcher(testScheduler),
      ioDispatcher = StandardTestDispatcher(testScheduler),
    )
    val job = backgroundScope.launch { vm.uiState.collect {} }
    advanceUntilIdle()

    assertEquals(TodayQuickActionDefaults.defaultActions(), vm.uiState.value.todayQuickActions)

    // Add 4th action, then verify 5th is rejected by MAX_COUNT guard.
    vm.addTodayQuickAction(TodayQuickAction.JWXS_CLASSROOM)
    vm.addTodayQuickAction(TodayQuickAction.CHAOXING_LIBRARY)
    advanceUntilIdle()
    assertEquals(4, vm.uiState.value.todayQuickActions.size)
    assertEquals(TodayQuickAction.JWXS_CLASSROOM, vm.uiState.value.todayQuickActions.last())
    assertTrue(vm.uiState.value.statusBanner.orEmpty().contains("最多保留"))

    // Reorder action upward and verify persistence.
    vm.moveTodayQuickAction(TodayQuickAction.JWXS_CLASSROOM, -1)
    advanceUntilIdle()
    assertEquals(2, vm.uiState.value.todayQuickActions.indexOf(TodayQuickAction.JWXS_CLASSROOM))
    assertEquals(vm.uiState.value.todayQuickActions, persistedActions)

    // Remove down to MIN_COUNT (2), then verify further removal is blocked.
    vm.removeTodayQuickAction(TodayQuickAction.CHAOXING_TODO)
    vm.removeTodayQuickAction(TodayQuickAction.UJING_SCAN)
    vm.removeTodayQuickAction(TodayQuickAction.PAY_CODE)
    advanceUntilIdle()
    assertEquals(2, vm.uiState.value.todayQuickActions.size)
    assertTrue(vm.uiState.value.statusBanner.orEmpty().contains("至少保留"))

    // Reset restores both widgets and quick actions.
    vm.resetWidgetsToDefault()
    advanceUntilIdle()
    assertEquals(TodayQuickActionDefaults.defaultActions(), vm.uiState.value.todayQuickActions)

    // Deep-link verification across every service component.
    var scanned = false
    vm.triggerTodayQuickAction(TodayQuickAction.UJING_SCAN) { scanned = true }
    assertTrue(scanned)

    vm.triggerTodayQuickAction(TodayQuickAction.CHAOXING_LIBRARY)
    advanceUntilIdle()
    assertEquals(CampusConnectorId.CHAOXING, vm.uiState.value.activeSecondaryService)
    assertEquals(1, vm.uiState.value.chaoxingLastSection)

    vm.triggerTodayQuickAction(TodayQuickAction.JWXS_CLASSROOM)
    advanceUntilIdle()
    assertEquals(CampusConnectorId.JWXS, vm.uiState.value.activeSecondaryService)
    assertEquals(3, vm.uiState.value.jwxsLastSection)

    vm.triggerTodayQuickAction(TodayQuickAction.CARD_TURNOVER)
    advanceUntilIdle()
    assertEquals(CampusConnectorId.WXYKT, vm.uiState.value.activeSecondaryService)
    assertEquals(1, vm.uiState.value.campusCardLastSection)

    vm.triggerTodayQuickAction(TodayQuickAction.PARCEL_WAYBILL)
    advanceUntilIdle()
    assertEquals(CampusConnectorId.PARCEL, vm.uiState.value.activeSecondaryService)
    assertEquals(2, vm.uiState.value.parcelHub.selectedSection)

    vm.triggerTodayQuickAction(TodayQuickAction.UJING_SHOWER)
    advanceUntilIdle()
    assertEquals(CampusConnectorId.UJING, vm.uiState.value.activeSecondaryService)
    assertEquals(UjingHubTab.SHOWER, vm.uiState.value.ujingLastTab)

    vm.triggerTodayQuickAction(TodayQuickAction.TIMETABLE)
    advanceUntilIdle()
    assertEquals(TguTab.TIMETABLE, vm.uiState.value.selectedTab)

    // Opening customizer with explicit initialTab = 1 updates state & increments requestSeq.
    vm.setWidgetCustomizerOpen(open = true, initialTab = 1)
    advanceUntilIdle()
    assertTrue(vm.uiState.value.isWidgetCustomizerOpen)
    assertEquals(1, vm.uiState.value.widgetCustomizerInitialTab)
    assertEquals(1, vm.uiState.value.widgetCustomizerRequestSeq)

    // Font family defaults to GOOGLE_SANS and switches cleanly to SYSTEM.
    assertEquals(TguFontFamily.GOOGLE_SANS, vm.uiState.value.fontFamily)
    vm.selectFontFamily(TguFontFamily.SYSTEM)
    advanceUntilIdle()
    assertEquals(TguFontFamily.SYSTEM, vm.uiState.value.fontFamily)
    assertTrue(vm.uiState.value.statusBanner.orEmpty().contains("跟随系统"))

    job.cancel()
  }
}
