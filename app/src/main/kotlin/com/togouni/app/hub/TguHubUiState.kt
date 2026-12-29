package com.togouni.app.hub

import androidx.compose.runtime.Immutable
import com.togouni.app.ujing.UjingHubState
import com.togouni.connector.jwxs.JwxsLoginChallenge
import com.togouni.connector.wxykt.ElectricityLevelDef
import com.togouni.connector.wxykt.ElectricityOption
import com.togouni.core.data.CampusHubRepository
import com.togouni.core.designsystem.components.ShieldHealthState
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguFontFamily
import com.togouni.core.designsystem.theme.TguThemeMode
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusCodeMode
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CampusCardWidgetMode
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.CourseSession
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.GpaSummary
import com.togouni.core.model.JwxsCampusOption
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.JwxsCourseSelectionItem
import com.togouni.core.model.JwxsEvaluationStatus
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.JwxsFreeClassroom
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.JwxsPlanModule
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.PayCodeBatch
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TianGongDefaultBells
import com.togouni.core.model.TiangongUrpClassroomCatalog
import com.togouni.core.model.TodayQuickAction
import com.togouni.core.model.TodayQuickActionDefaults
import com.togouni.core.model.TodayWidgetConfig
import com.togouni.core.model.TodayWidgetDefaults
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.WalletSnapshot

enum class TguTab(val id: String, val label: String, val topBarTitle: String) {
  TODAY("today", "今日", "今日"),
  TIMETABLE("timetable", "课表", "课表"),
  CAMPUS("campus", "服务", "校园服务"),
  SETTINGS("settings", "设置", "设置"),
}

/**
 * UI-only 5-tab navigation enum for Ujing secondary screen & bottom sheet.
 * Keeps domain [UjingServiceCategory] strictly 4-appliance protocol-clean.
 */
enum class UjingHubTab(
  val label: String,
  val serviceCategory: UjingServiceCategory?,
) {
  WASHER("洗烘", UjingServiceCategory.WASHER),
  WATER("饮水", UjingServiceCategory.WATER),
  SHOWER("洗浴", UjingServiceCategory.SHOWER),
  DRYER("吹风", UjingServiceCategory.DRYER),
  STATS("统计", null);

  companion object {
    fun fromKey(raw: String?): UjingHubTab =
      entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: WASHER

    fun fromServiceCategory(category: UjingServiceCategory): UjingHubTab = when (category) {
      UjingServiceCategory.WASHER -> WASHER
      UjingServiceCategory.WATER -> WATER
      UjingServiceCategory.SHOWER -> SHOWER
      UjingServiceCategory.DRYER -> DRYER
      UjingServiceCategory.UNKNOWN -> WASHER
    }
  }
}

@Immutable
data class ElectricityPickerState(
  val isEditing: Boolean = false,
  val isLoading: Boolean = false,
  val isFinalQuerying: Boolean = false,
  val levels: List<ElectricityLevelDef> = emptyList(),
  val hiddenLevels: Set<Int> = emptySet(),
  val moreImpl: Boolean = false,
  val optionsByLevel: Map<Int, List<ElectricityOption>> = emptyMap(),
  val selectedValues: Map<String, String> = emptyMap(),
  val selectedLabels: Map<String, String> = emptyMap(),
  val tipInfo: String? = null,
  val errorMessage: String? = null,
)

enum class ElectricityPayStage {
  IDLE,
  PREPARING_BRIDGE,
  WAITING_ALIPAY_RETURN,
  CHECKING_ARRIVAL,
  READY_FOR_PIN,
  SUBMITTING_PIN,
}

@Immutable
data class ElectricityPayFlowState(
  val stage: ElectricityPayStage = ElectricityPayStage.IDLE,
  val isAlipayBridge: Boolean = false,
  val amountYuan: String = "",
  val amountFen: Long = 0L,
  val roomLabel: String = "",
  val baselineSpendableFen: Long = 0L,
  val latestSpendableFen: Long = 0L,
  val baselineIncomeFen: Long? = null,
  val isPrewarming: Boolean = false,
  val isOrderPrewarmed: Boolean = false,
  val isBiometricPromptPending: Boolean = false,
  val statusHint: String? = null,
  val errorMessage: String? = null,
  val lastSuccessTitle: String? = null,
  val lastSuccessDetail: String? = null,
  val lastSuccessAtMs: Long = 0L,
)

/** Isolated historical monthly spending state (never mutates live `monthlyStats` or Room `card_transactions`). */
@Immutable
data class WxyktMonthlyHistoryState(
  val selectedYearMonth: String = "",
  val loading: Boolean = false,
  val errorMessage: String? = null,
  val stats: TurnoverStats? = null,
  val previousMonthStats: TurnoverStats? = null,
  val transactions: List<CardTransaction> = emptyList(),
)

/** V1.5 JWXS academic workbench state (grades, plan completion, free classrooms, selection/eval, dev diag). */
@Immutable
data class JwxsAcademicState(
  val grades: List<JwxsGradeItem> = emptyList(),
  val planModules: List<JwxsPlanModule> = emptyList(),
  val courseOverrides: List<JwxsCourseOverride> = emptyList(),
  val freeClassrooms: List<JwxsFreeClassroom> = emptyList(),
  val freeClassroomCatalog: List<JwxsCampusOption> = TiangongUrpClassroomCatalog.defaultCampuses,
  val selectedFreeZone: String = com.togouni.core.model.TiangongFreeClassroomZone.DEFAULT_KEY,
  val freeClassroomsLoadedZone: String = "",
  val selectedFreeCampus: String = "西区",
  val selectedFreeBuilding: String = "",
  val freeClassroomsLoadedCampus: String = "",
  val freeClassroomsSlotLabel: String = "",
  val freeClassroomsStartPeriod: Int = 0,
  val freeClassroomsEndPeriod: Int = 0,
  val freeClassroomsIsNowMode: Boolean = true,
  val freeClassroomsQueryRevision: Int = 0,
  val freeClassroomsLoading: Boolean = false,
  val freeClassroomsQueried: Boolean = false,
  val freeClassroomsFromCache: Boolean = false,
  val freeClassroomsCacheHint: String? = null,
  val freeClassroomsNotice: String? = null,
  val freeClassroomsError: String? = null,
  val selections: List<JwxsCourseSelectionItem> = emptyList(),
  val evaluationStatus: JwxsEvaluationStatus = JwxsEvaluationStatus(),
  val expansionLoading: Boolean = false,
  val expansionError: String? = null,
  val diagLoading: Boolean = false,
  val diagReport: String? = null,
  val rememberedStudentId: String = "",
  val rememberedPassword: String = "",
)

@Immutable
data class TguHubUiState(
  val selectedTab: TguTab = TguTab.TODAY,
  val activeSecondaryService: CampusConnectorId? = null,
  val termCode: String = "",
  val selectedWeek: Int = 1,
  val currentWeek: Int = 1,
  val totalWeeks: Int = 19,
  val effectiveWeekOneMondayIso: String? = null,
  val themeMode: TguThemeMode = TguThemeMode.SYSTEM,
  val pureBlackDark: Boolean = false,
  val fontFamily: TguFontFamily = TguFontFamily.GOOGLE_SANS,
  val layoutMode: TguLayoutMode = TguLayoutMode.AUTO,
  val visualPerformanceTier: VisualPerformanceTier = VisualPerformanceTier.HIGH,
  val isPersonalizationOpen: Boolean = false,
  val isNotificationSettingsOpen: Boolean = false,
  val jwxsKeepAliveEnabled: Boolean = true,
  val jwxsRememberCredentials: Boolean = false,
  val jwxsLastSection: Int = 0,
  val jwxsDefaultFreeZone: String = com.togouni.core.model.TiangongFreeClassroomZone.DEFAULT_KEY,
  val timetableGridView: Boolean = true,
  val todayWidgets: List<TodayWidgetConfig> = TodayWidgetDefaults.defaultWidgets(),
  val todayQuickActions: List<TodayQuickAction> = TodayQuickActionDefaults.defaultActions(),
  val campusCardWidgetMode: CampusCardWidgetMode = CampusCardWidgetMode.BALANCE,
  val isWidgetCustomizerOpen: Boolean = false,
  val widgetCustomizerInitialTab: Int = 0,
  val widgetCustomizerRequestSeq: Int = 0,
  val classReminderEnabled: Boolean = false,
  val classReminderMinutesBefore: Int = 15,
  val examReminderEnabled: Boolean = false,
  val examReminderMinutesBefore: Int = 120,
  val electricityAlertEnabled: Boolean = false,
  val electricityAlertThreshold: Int = 20,
  val ujingBalanceAlertEnabled: Boolean = false,
  val ujingBalanceAlertThresholdYuan: Int = 5,
  val chaoxingAlertEnabled: Boolean = false,
  val backgroundSyncEnabled: Boolean = false,
  val backgroundSyncIntervalMinutes: Int = 60,
  val chaoxingShowOverdueUnsubmitted: Boolean = true,
  val savedJwxsExams: List<JwxsExamItem> = emptyList(),
  val payCodeAntiScreenshot: Boolean = true,
  val developerModeEnabled: Boolean = false,
  val isDiagnosticsOpen: Boolean = false,
  val isDiagnosticsRefreshing: Boolean = false,
  val activeHelpTab: TguTab? = null,
  val courses: List<CourseSession> = emptyList(),
  val bellSlots: List<BellSlot> = TianGongDefaultBells.slots,
  val gpaSummary: GpaSummary? = null,
  val savedJwxsStudentId: String = "",
  val savedWxyktAccountId: String = "",
  val wallet: WalletSnapshot? = null,
  val transactions: List<CardTransaction> = emptyList(),
  val monthlyStats: TurnoverStats? = null,
  val wxyktMonthlyHistory: WxyktMonthlyHistoryState = WxyktMonthlyHistoryState(),
  val savedElectricity: SavedElectricityState? = null,
  val electricitySnapshots: List<ElectricityDailySnapshot> = emptyList(),
  val connectorHealth: List<ConnectorHealth> = CampusHubRepository.defaultConnectorHealth(),
  val descriptors: List<CampusConnectorDescriptor> = CampusHubRepository.registeredConnectors,
  val statusBanner: String? = null,
  // JWXS login sheet & V1.5 academic state
  val isJwxsLoginOpen: Boolean = false,
  val jwxsChallenge: JwxsLoginChallenge? = null,
  val jwxsLoading: Boolean = false,
  val jwxsError: String? = null,
  val jwxsSavedCookieHeader: String = "",
  val jwxsAcademic: JwxsAcademicState = JwxsAcademicState(),
  // WXYKT campus card sheet state
  val isCampusCardOpen: Boolean = false,
  val campusCardLastSection: Int = 0,
  val isWxyktAuthenticated: Boolean = false,
  val wxyktLoading: Boolean = false,
  val wxyktError: String? = null,
  val electricityPicker: ElectricityPickerState = ElectricityPickerState(),
  val electricityPayFlow: ElectricityPayFlowState = ElectricityPayFlowState(),
  val isBiometricCardPinEnabled: Boolean = false,
  val isElectricityRechargePreparing: Boolean = false,
  val isElectricityDiagRunning: Boolean = false,
  val electricityDiagReport: String? = null,
  // PayCode / AuthCode overlay state
  val isPayCodeOpen: Boolean = false,
  val payCodeMode: CampusCodeMode = CampusCodeMode.PAY_CODE,
  val payCodeBatch: PayCodeBatch? = null,
  val payCodeLoading: Boolean = false,
  val payCodeError: String? = null,
  // Ujing state
  val ujingDevices: List<UjingDevice> = emptyList(),
  val ujingBalance: UjingBalance? = null,
  val activeUjingSession: UjingActiveSession? = null,
  val ujingPreferredStoreName: String = "",
  val ujingLastCategory: UjingServiceCategory = UjingServiceCategory.WASHER,
  val ujingLastTab: UjingHubTab = UjingHubTab.WASHER,
  val ujingTrackedMachines: List<TrackedUjingMachine> = emptyList(),
  val ujingBillHistory: List<UjingBillHistoryItem> = emptyList(),
  val ujingHub: UjingHubState = UjingHubState(),
  // Chaoxing state
  val chaoxingCourses: List<ChaoxingCourse> = emptyList(),
  val chaoxingTodos: List<ChaoxingTodoItem> = emptyList(),
  val chaoxingNotices: List<ChaoxingNotice> = emptyList(),
  val chaoxingAccountHint: String = "",
  val isChaoxingOpen: Boolean = false,
  val chaoxingLastSection: Int = 0,
  val isChaoxingAuthenticated: Boolean = false,
  val chaoxingLoading: Boolean = false,
  val chaoxingError: String? = null,
  val chaoxingExpansion: ChaoxingExpansionState = ChaoxingExpansionState(),
  // V2.0 Parcel Hub state
  val parcelPickupItems: List<ParcelPickupItem> = emptyList(),
  val parcelWaybills: List<ParcelWaybill> = emptyList(),
  val parcelHub: ParcelHubState = ParcelHubState(),
) {
  val shieldState: ShieldHealthState
    get() = computeShieldState(connectorHealth)

  companion object {
    fun computeShieldState(healthList: List<ConnectorHealth>): ShieldHealthState = when {
      healthList.any { it.status == ConnectorStatus.ERROR } -> ShieldHealthState.ERROR
      healthList.any {
        it.status == ConnectorStatus.SESSION_EXPIRED || it.status == ConnectorStatus.DEGRADED
      } -> ShieldHealthState.WARNING
      else -> ShieldHealthState.OK
    }
  }
}

internal data class JwxsModalState(
  val isOpen: Boolean = false,
  val challenge: JwxsLoginChallenge? = null,
  val loading: Boolean = false,
  val error: String? = null,
  val savedCookieHeader: String = "",
)

internal data class CardModalState(
  val isOpen: Boolean = false,
  val authenticated: Boolean = false,
  val loading: Boolean = false,
  val error: String? = null,
  val monthlyStats: TurnoverStats? = null,
  val electricityPicker: ElectricityPickerState = ElectricityPickerState(),
  val electricityPayFlow: ElectricityPayFlowState = ElectricityPayFlowState(),
  val biometricCardPinEnabled: Boolean = false,
  val rechargePreparing: Boolean = false,
  val diagRunning: Boolean = false,
  val diagReport: String? = null,
)

internal data class PayCodeModalState(
  val isOpen: Boolean = false,
  val mode: CampusCodeMode = CampusCodeMode.PAY_CODE,
  val payBatch: PayCodeBatch? = null,
  val authBatch: PayCodeBatch? = null,
  val loading: Boolean = false,
  val error: String? = null,
)

internal data class ChaoxingModalState(
  val isOpen: Boolean = false,
  val authenticated: Boolean = false,
  val loading: Boolean = false,
  val error: String? = null,
)
