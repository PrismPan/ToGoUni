package com.togouni.app.hub

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.togouni.app.card.CampusCardSheetContent
import com.togouni.app.chaoxing.ChaoxingHubSheetContent
import com.togouni.app.parcel.ParcelHubContent
import com.togouni.app.ujing.UjingHubSheetContent
import com.togouni.app.ujing.UjingHubState
import com.togouni.core.designsystem.components.LocalTguOverlayBackdrop
import com.togouni.core.designsystem.components.LocalTguOverlayBackdropDemand
import com.togouni.core.designsystem.components.TguDemandBackdropBox
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.components.TguOverlayBackdropDemand
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguMochiRoot
import com.togouni.core.designsystem.theme.TguThemeMode
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.CourseSession
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.ParcelWaybillStatus
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.WalletSnapshot
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.theme.MochiDefaults

/**
 * Core-screen Compose layout & rendering smoke suite (zero PII, pure synthetic fixtures).
 * Catches Compose measure/layout contract crashes (e.g. SubcomposeLayout intrinsics inside
 * Mochi buttons/dropdowns/list rows), Mochi upgrade regressions, and 360dp / 1.3x fontScale
 * clipping before APK signing.
 */
class TguCoreScreensRenderSmokeTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  private fun syntheticBellSlots(): List<BellSlot> = listOf(
    BellSlot(1, "08:20", "09:05"),
    BellSlot(2, "09:15", "10:00"),
    BellSlot(3, "10:20", "11:05"),
    BellSlot(4, "11:15", "12:00"),
    BellSlot(5, "14:00", "14:45"),
    BellSlot(6, "14:55", "15:40"),
    BellSlot(7, "16:00", "16:45"),
    BellSlot(8, "16:55", "17:40"),
    BellSlot(9, "18:30", "19:15"),
    BellSlot(10, "19:25", "20:10"),
  )

  private fun syntheticCourses(activeDow: Int): List<CourseSession> = listOf(
    CourseSession(
      id = "demo_math",
      courseCode = "DEMO101",
      sequenceNumber = "01",
      courseName = "高等数学C(示例班)",
      teacherName = "王示例",
      campusName = "西青校区",
      buildingName = "第二公共教学楼",
      classroomName = "A305",
      dayOfWeek = activeDow,
      startPeriod = 1,
      periodSpan = 2,
      weekMask = "1".repeat(24),
      weekDescription = "1-18周",
      credit = 4.0,
      propertyName = "必修",
    ),
    CourseSession(
      id = "demo_ai",
      courseCode = "DEMO202",
      sequenceNumber = "02",
      courseName = "人工智能与计算思维导论",
      teacherName = "李示例",
      campusName = "西青校区",
      buildingName = "图书馆",
      classroomName = "工程实训机房1",
      dayOfWeek = activeDow,
      startPeriod = 3,
      periodSpan = 2,
      weekMask = "1".repeat(24),
      weekDescription = "1-18周",
      credit = 3.0,
      propertyName = "必修",
    ),
  )

  private fun syntheticUiState(gridView: Boolean = true): TguHubUiState {
    val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
    val weekOneMonday = today.with(DayOfWeek.MONDAY).minusWeeks(17)
    return TguHubUiState(
      currentWeek = 18,
      selectedWeek = 18,
      totalWeeks = 19,
      effectiveWeekOneMondayIso = weekOneMonday.toString(),
      timetableGridView = gridView,
      bellSlots = syntheticBellSlots(),
      courses = syntheticCourses(today.dayOfWeek.value),
      wallet = WalletSnapshot(
        accountId = "000000",
        cardName = "示范校园卡",
        cardBalance = MoneyFen(12840),
        unsettleAmount = MoneyFen(0),
        eAccountBalance = MoneyFen(5000),
        isLost = false,
        isFrozen = false,
        voucherOfflineSupported = true,
        updatedAtEpochMs = 1_767_200_000_000L,
      ),
      transactions = listOf(
        CardTransaction(
          id = "tx_1",
          orderId = "ORD0001",
          amount = MoneyFen(1350),
          isIncome = false,
          typeName = "消费",
          merchantName = "东苑示范食堂",
          locationName = "东苑",
          balanceAfter = MoneyFen(12840),
          occurredAt = "2027-01-02 12:10:00",
        ),
      ),
      ujingBalance = UjingBalance(rechargeBalanceFen = 2650),
      chaoxingTodos = listOf(
        ChaoxingTodoItem(
          id = "todo_1",
          courseId = "cx_1",
          courseName = "高等数学C",
          title = "第 18 周课后练习",
          statusLabel = "待提交",
          deadlineText = "2027-01-05 23:59",
        ),
      ),
      chaoxingNotices = listOf(
        ChaoxingNotice(
          id = "notice_1",
          courseName = "高等数学C",
          title = "期末答疑通知",
          senderName = "王示例",
          publishedAt = "01-02 09:00",
          preview = "周三下午答疑安排在第二公共教学楼。",
        ),
      ),
      parcelPickupItems = listOf(
        ParcelPickupItem(
          id = "pk_1",
          pickupCode = "101-2-3045",
          stationName = "体育场西侧菜鸟驿站",
          campusZone = "西苑",
          platform = ParcelPlatform.MANUAL,
        ),
      ),
      parcelWaybills = listOf(
        ParcelWaybill(
          waybillNumber = "SF0000000000001",
          carrier = ParcelCarrier.SF,
          label = "示范教材",
          status = ParcelWaybillStatus.IN_TRANSIT,
          latestSummary = "快件已到达天津示范转运中心",
        ),
      ),
      classReminderEnabled = true,
      examReminderEnabled = true,
      electricityAlertEnabled = true,
      ujingBalanceAlertEnabled = true,
      chaoxingAlertEnabled = true,
      backgroundSyncEnabled = true,
    )
  }

  @Test
  fun fourRootTabs_renderAndSwitchCleanlyWithoutCrash() {
    val baseState = syntheticUiState(gridView = true)
    var selectTabFn: ((Int) -> Unit)? = null
    var toggleGridFn: ((Boolean) -> Unit)? = null

    composeRule.setContent {
      TguMochiRoot(
        themeMode = TguThemeMode.LIGHT,
        performanceTier = VisualPerformanceTier.HIGH,
      ) {
        var activeTab by remember { mutableIntStateOf(0) }
        var isGrid by remember { mutableStateOf(true) }
        selectTabFn = { activeTab = it }
        toggleGridFn = { isGrid = it }
        val backdrop = rememberMochiBackdrop(MochiDefaults.groupedBackground())
        val demand = remember { TguOverlayBackdropDemand() }
        val pad = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
        CompositionLocalProvider(
          LocalTguOverlayBackdrop provides backdrop,
          LocalTguOverlayBackdropDemand provides demand,
        ) {
          TguDemandBackdropBox(
            backdrop = backdrop,
            demand = demand,
            modifier = Modifier.fillMaxSize(),
          ) {
            when (activeTab) {
              0 -> TodayTab(
                state = baseState,
                columns = 2,
                contentPadding = pad,
                onOpenPayCode = {},
                onOpenAuthCode = {},
                onOpenCampusCard = {},
                onCycleCampusCardMode = {},
                onOpenWidgetCustomizer = {},
                onOpenUjing = {},
                onQuickScanUjing = {},
                onOpenChaoxing = {},
                onOpenTimetable = {},
              )
              1 -> TimetableTab(
                state = baseState.copy(timetableGridView = isGrid),
                layoutMode = TguLayoutMode.AUTO,
                contentPadding = pad,
                onSelectWeek = {},
                onCalibrateCurrentWeek = {},
                onSelectViewMode = { isGrid = it },
                onRequestImport = {},
              )
              2 -> CampusHubTab(
                state = baseState,
                columns = 2,
                contentPadding = pad,
                onConnectorClick = {},
              )
              else -> SettingsTab(
                state = baseState,
                currentColumns = 2,
                contentPadding = pad,
                onOpenPersonalization = {},
                onOpenNotificationSettings = {},
                onToggleChaoxingShowOverdue = {},
                onTogglePayCodeAntiScreenshot = {},
              )
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onAllNodesWithText("校园一卡通", substring = true).onFirst().fetchSemanticsNode()

    // Timetable Week Grid -> Day Timeline
    composeRule.runOnIdle { selectTabFn?.invoke(1) }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("第 18 周").fetchSemanticsNode()
    composeRule.runOnIdle { toggleGridFn?.invoke(false) }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("08:20-10:00").fetchSemanticsNode()
    composeRule.onNodeWithText("1-2").fetchSemanticsNode()

    // Campus Hub
    composeRule.runOnIdle { selectTabFn?.invoke(2) }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("服务健康与诊断").fetchSemanticsNode()

    // Settings
    composeRule.runOnIdle { selectTabFn?.invoke(3) }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("外观与性能").fetchSemanticsNode()
  }

  @Test
  fun highFrequencySettingsSheets_withAllPickerRowsExpanded_renderWithoutCrash() {
    val state = syntheticUiState()
    var openNotifFn: (() -> Unit)? = null

    composeRule.setContent {
      TguMochiRoot(
        themeMode = TguThemeMode.LIGHT,
        performanceTier = VisualPerformanceTier.HIGH,
      ) {
        var showNotif by remember { mutableStateOf(false) }
        openNotifFn = { showNotif = true }
        val backdrop = rememberMochiBackdrop(MochiDefaults.groupedBackground())
        val demand = remember { TguOverlayBackdropDemand() }
        CompositionLocalProvider(
          LocalTguOverlayBackdrop provides backdrop,
          LocalTguOverlayBackdropDemand provides demand,
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            TguMochiSheet(
              visible = showNotif,
              title = "通知与后台同步",
              onDismiss = { showNotif = false },
              detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
              initialDetent = MochiSheetDetent.Large,
            ) {
              NotificationSettingsSheetContent(
                state = state,
                onToggleReminder = { _, _ -> },
                onToggleExamReminder = { _, _ -> },
                onToggleElectricityAlert = { _, _ -> },
                onToggleUjingBalanceAlert = { _, _ -> },
                onToggleChaoxingAlert = {},
                onToggleBackgroundSync = { _, _ -> },
              )
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.runOnIdle { openNotifFn?.invoke() }
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        composeRule.onNodeWithText("课前提醒时机").fetchSemanticsNode().boundsInRoot.height > 10f
      }.getOrDefault(false)
    }
    composeRule.onNodeWithText("考前提醒时机").fetchSemanticsNode()
    composeRule.onNodeWithText("电费预警阈值").fetchSemanticsNode()
  }

  @Test
  fun secondaryWorkbenches_cardUjingChaoxingParcel_renderCleanlyWithoutCrash() {
    val state = syntheticUiState()
    var activeServiceFn: ((Int) -> Unit)? = null

    composeRule.setContent {
      TguMochiRoot(
        themeMode = TguThemeMode.LIGHT,
        performanceTier = VisualPerformanceTier.HIGH,
      ) {
        var activeService by remember { mutableIntStateOf(0) }
        activeServiceFn = { activeService = it }
        val backdrop = rememberMochiBackdrop(MochiDefaults.groupedBackground())
        val demand = remember { TguOverlayBackdropDemand() }
        CompositionLocalProvider(
          LocalTguOverlayBackdrop provides backdrop,
          LocalTguOverlayBackdropDemand provides demand,
        ) {
          TguDemandBackdropBox(
            backdrop = backdrop,
            demand = demand,
            enabled = activeService != 3,
            modifier = Modifier.fillMaxSize(),
          ) {
            when (activeService) {
              0 -> CampusCardSheetContent(
                initialAccount = "2027000001",
                isSecondaryHost = true,
                selectedSection = 0,
                isAuthenticated = true,
                wallet = state.wallet,
                transactions = state.transactions,
                monthlyStats = null,
                savedElectricity = null,
                electricityPicker = ElectricityPickerState(),
                isLoading = false,
                errorMessage = null,
                onLogin = { _, _ -> },
                onRefresh = {},
                onOpenPayCode = {},
                onOpenAuthCode = {},
                onStartElectricityPicker = {},
                onCancelElectricityPicker = {},
                onSelectElectricityOption = { _, _ -> },
                onSubmitElectricityManualInput = { _, _ -> },
                onRewindElectricityLevel = {},
                onRefreshElectricity = {},
                onRechargeElectricity = {},
                onOpenWeChatElectricity = {},
                onOpenWebPortal = { _, _ -> },
              )
              1 -> UjingHubSheetContent(
                uiState = UjingHubState(isAuthenticated = true),
                balance = state.ujingBalance,
                activeSession = null,
                savedDevices = emptyList(),
                onSelectCategory = {},
                onSendCaptcha = {},
                onLogin = { _, _ -> },
                onRequestCameraScan = {},
                onManualQrSubmit = {},
                onReconnectSavedWasher = {},
                onRefreshCategoryOrders = {},
                onSearchStores = {},
                onSelectWasherStore = {},
                onStartWasherPay = { _, _, _ -> },
                onStartWasherBle = { _, _ -> },
                onStartWasherCloud = {},
                onScheduleLaundryAlert = {},
                onClearActiveSession = {},
                onCreateWaterOrder = { _, _ -> },
                onSaveWaterFixCode = {},
                onToggleWaterFixCode = {},
                onSelectShowerStore = {},
                onSaveShowerCode = { _, _ -> },
                onActivateShower = { _, _, _ -> },
                onCancelShower = { _, _ -> },
                onSelectDryerSubDevice = {},
                onStartDryerPay = { _, _, _ -> },
                onStartDryerBle = { _, _ -> },
                onTogglePinDevice = {},
                onRenameDevice = { _, _ -> },
                onDeleteDevice = {},
                onOpenRecharge = {},
                onDismissRecharge = {},
                onSubmitRecharge = {},
                onOpenOfficialUjing = {},
              )
              2 -> ChaoxingHubSheetContent(
                isSecondaryHost = true,
                selectedSection = 0,
                isAuthenticated = true,
                accountHint = "demo_user",
                todos = state.chaoxingTodos,
                notices = state.chaoxingNotices,
                showOverdueUnsubmitted = true,
                isLoading = false,
                errorMessage = null,
                onSubmitPasswordLogin = { _, _ -> },
                onOpenWebLogin = {},
                onRefresh = {},
                onLogout = {},
                onOpenOfficialApp = {},
              )
              else -> ParcelHubContent(
                hubState = ParcelHubState(selectedSection = 0),
                pickupItems = state.parcelPickupItems,
                waybills = state.parcelWaybills,
                selectedSection = 0,
                bottomContentPadding = 24.dp,
                autoSyncEnabled = false,
                actions = TguParcelActions(),
                onShowBanner = {},
                onOpenIdentityContainer = { _, _ -> },
                onOpenOfficialApp = {},
              )
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onAllNodesWithText("128.40", substring = true).onFirst().fetchSemanticsNode()

    composeRule.runOnIdle { activeServiceFn?.invoke(1) }
    composeRule.waitForIdle()
    composeRule.onAllNodesWithText("洗衣房", substring = true).onFirst().fetchSemanticsNode()

    composeRule.runOnIdle { activeServiceFn?.invoke(2) }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("第 18 周课后练习").fetchSemanticsNode()

    composeRule.runOnIdle { activeServiceFn?.invoke(3) }
    composeRule.waitForIdle()
    composeRule.onAllNodesWithText("101-2-3045", substring = true).onFirst().fetchSemanticsNode()
  }

  /**
   * 360dp narrow viewport + 1.3x large fontScale checkup covering Timetable Week Grid / Day Timeline,
   * Hero Stage auto-size fallback, constrained numeric list rows, and Personalization pickers.
   */
  @Test
  fun narrow360dp_large130FontScale_rendersTimetableHeroAndPickersCleanly() {
    val state = syntheticUiState(gridView = true)
    var switchToTimelineFn: (() -> Unit)? = null
    var showHeroAndPickersFn: (() -> Unit)? = null

    composeRule.setContent {
      val baseDensity = LocalDensity.current
      val scaledDensity = remember(baseDensity) {
        Density(density = baseDensity.density, fontScale = 1.3f)
      }
      CompositionLocalProvider(LocalDensity provides scaledDensity) {
        TguMochiRoot(
          themeMode = TguThemeMode.LIGHT,
          performanceTier = VisualPerformanceTier.HIGH,
        ) {
          var stage by remember { mutableIntStateOf(0) }
          switchToTimelineFn = { stage = 1 }
          showHeroAndPickersFn = { stage = 2 }
          val backdrop = rememberMochiBackdrop(MochiDefaults.groupedBackground())
          val demand = remember { TguOverlayBackdropDemand() }
          CompositionLocalProvider(
            LocalTguOverlayBackdrop provides backdrop,
            LocalTguOverlayBackdropDemand provides demand,
          ) {
            Box(
              modifier = Modifier
                .width(360.dp)
                .fillMaxHeight(),
            ) {
              when (stage) {
                0, 1 -> TimetableTab(
                  state = state.copy(timetableGridView = stage == 0),
                  layoutMode = TguLayoutMode.AUTO,
                  contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                  onSelectWeek = {},
                  onCalibrateCurrentWeek = {},
                  onSelectViewMode = { stage = if (it) 0 else 1 },
                  onRequestImport = {},
                )
                else -> Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                ) {
                  TguMochiHeroStage(
                    eyebrow = "剩余余额 · 实时同步",
                    eyebrowTone = TguMochiTone.PRIMARY,
                    headline = "¥12,345.67",
                    subtitle = "第二公共教学楼 A305 · 示范账单",
                  )
                  TguMochiListSection(header = "窄屏大字号列表体检") {
                    TguMochiListRow(
                      title = "人工智能与计算思维导论",
                      subtitle = "图书馆 工程实训机房1 · 李示例",
                      value = "10:20-12:00",
                    )
                    TguMochiListRow(
                      title = "累计消费总额统计",
                      value = "¥12,345.67",
                      status = { TguMochiStatusChip(text = "较上月 +12%", tone = TguMochiTone.WARNING) },
                    )
                  }
                  PersonalizationSheetContent(
                    state = state,
                    currentColumns = 1,
                    onSelectTheme = {},
                    onTogglePureBlackDark = {},
                    onSelectFontFamily = {},
                    onSelectLayoutMode = {},
                    onSelectPerformanceTier = {},
                  )
                }
              }
            }
          }
        }
      }
    }

    // 1. Week Grid at 360dp + 1.3x fontScale: period axis startTime ("08:20") stays single-line
    composeRule.waitForIdle()
    val axisTimeBounds = composeRule.onNodeWithText("08:20").getUnclippedBoundsInRoot()
    assertTrue(
      "Period axis startTime '08:20' wrapped vertically at 1.3x fontScale (height=${axisTimeBounds.height})",
      axisTimeBounds.height < 22.dp,
    )

    // 2. Day Timeline at 360dp + 1.3x fontScale
    composeRule.runOnIdle { switchToTimelineFn?.invoke() }
    composeRule.waitForIdle()
    val timeRangeBounds = composeRule.onNodeWithText("08:20-10:00").getUnclippedBoundsInRoot()
    assertTrue("Day timeline time range should have positive bounds", timeRangeBounds.height > 8.dp)

    // 3. Hero Stage + constrained numeric list rows + Personalization pickers at 360dp + 1.3x
    composeRule.runOnIdle { showHeroAndPickersFn?.invoke() }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("窄屏大字号列表体检").fetchSemanticsNode()
    composeRule.onNodeWithText("应用字体").fetchSemanticsNode()
    composeRule.onNodeWithText("Google Sans").performClick()
    composeRule.waitForIdle()
  }
}
