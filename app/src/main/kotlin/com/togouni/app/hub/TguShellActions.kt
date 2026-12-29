package com.togouni.app.hub

import androidx.compose.runtime.Immutable
import com.togouni.connector.ujing.UjingRechargeItem
import com.togouni.connector.wxykt.ElectricityLevelDef
import com.togouni.connector.wxykt.ElectricityOption
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguFontFamily
import com.togouni.core.designsystem.theme.TguThemeMode
import com.togouni.core.model.CampusCodeMode
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingLibraryRoom
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkAttachment
import com.togouni.core.model.ChaoxingWorkDetail
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.TodayQuickAction
import com.togouni.core.model.TodayWidgetType
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingWashMode
import java.time.YearMonth

@Immutable
data class TguNavAndPrefsActions(
  val onSelectTab: (String) -> Unit,
  val onSelectWeek: (Int) -> Unit,
  val onCalibrateCurrentWeek: (Int) -> Unit,
  val onSelectTimetableView: (Boolean) -> Unit,
  val onSelectTheme: (TguThemeMode) -> Unit,
  val onTogglePureBlackDark: (Boolean) -> Unit = {},
  val onSelectFontFamily: (TguFontFamily) -> Unit = {},
  val onSelectLayoutMode: (TguLayoutMode) -> Unit,
  val onSelectPerformanceTier: (VisualPerformanceTier) -> Unit = {},
  val onOpenSecondaryService: (CampusConnectorId) -> Unit = {},
  val onDismissSecondaryService: () -> Unit = {},
  val onTogglePersonalization: (Boolean) -> Unit,
  val onToggleNotificationSettings: (Boolean) -> Unit = {},
  val onToggleReminder: (Boolean, Int) -> Unit,
  val onToggleExamReminder: (Boolean, Int) -> Unit,
  val onToggleElectricityAlert: (Boolean, Int) -> Unit,
  val onToggleUjingBalanceAlert: (Boolean, Int) -> Unit,
  val onToggleChaoxingAlert: (Boolean) -> Unit,
  val onToggleBackgroundSync: (Boolean, Int) -> Unit,
  val onToggleChaoxingShowOverdue: (Boolean) -> Unit,
  val onTogglePayCodeAntiScreenshot: (Boolean) -> Unit,
  val onToggleDeveloperMode: (Boolean) -> Unit = {},
  val onShowBanner: (String) -> Unit = {},
  val onToggleDiagnostics: (Boolean) -> Unit,
  val onRunLiveDiagnostics: () -> Unit,
  val onToggleWidgetCustomizer: (Boolean) -> Unit,
  val onOpenWidgetCustomizerTab: (Int) -> Unit = { onToggleWidgetCustomizer(true) },
  val onToggleWidgetEnabled: (TodayWidgetType, Boolean) -> Unit,
  val onToggleWidgetSize: (TodayWidgetType) -> Unit,
  val onMoveWidget: (TodayWidgetType, Int) -> Unit,
  val onResetWidgets: () -> Unit,
  val onAddTodayQuickAction: (TodayQuickAction) -> Unit = {},
  val onRemoveTodayQuickAction: (TodayQuickAction) -> Unit = {},
  val onMoveTodayQuickAction: (TodayQuickAction, Int) -> Unit = { _, _ -> },
  val onTriggerTodayQuickAction: (TodayQuickAction) -> Unit = {},
  val onSetWidgetStyle: (TodayWidgetType, String) -> Unit = { _, _ -> },
  val onToggleWidgetPeekSection: (TodayWidgetType, String) -> Unit = { _, _ -> },
  val onApplyWidgetPreset: (String) -> Unit = {},
  val onCycleCampusCardMode: () -> Unit,
  val onOpenHelp: (TguTab) -> Unit,
  val onDismissHelp: () -> Unit,
  val onQuickAction: (String) -> Unit,
  val onDismissBanner: () -> Unit,
)

@Immutable
data class TguJwxsActions(
  val onToggleJwxsKeepAlive: (Boolean) -> Unit,
  val onToggleJwxsRememberCredentials: (Boolean) -> Unit = {},
  val onSelectJwxsSection: (Int) -> Unit = {},
  val onSubmitJwxsCookieLogin: (String) -> Unit,
  val onTriggerJwxsSync: () -> Unit,
  val onSyncJwxsAcademicExpansion: () -> Unit = {},
  val onQueryFreeClassrooms: (week: Int, dayOfWeek: Int, startPeriod: Int, endPeriod: Int, campus: String, building: String) -> Unit = { _, _, _, _, _, _ -> },
  val onQueryFreeClassroomsNow: (campus: String, building: String) -> Unit = { _, _ -> },
  val onForceRefreshFreeClassrooms: (campus: String, building: String) -> Unit = { _, _ -> },
  val onPrewarmFreeClassrooms: () -> Unit = {},
  val onSetDefaultFreeZone: (String) -> Unit = {},
  val onDiagnoseJwxsAcademic: () -> Unit = {},
  val onDismissJwxsDiagReport: () -> Unit = {},
  val onSaveCourseOverride: (JwxsCourseOverride) -> Unit = {},
  val onDeleteCourseOverride: (String) -> Unit = {},
  val onRestoreOfficialCourse: (String) -> Unit = {},
  val onRefreshJwxsCaptcha: () -> Unit,
  val onSubmitJwxsLogin: (String, String, String) -> Unit,
  val onDismissJwxsLogin: () -> Unit,
)

@Immutable
data class TguCardAndPayActions(
  val onOpenCampusCard: () -> Unit,
  val onDismissCampusCard: () -> Unit,
  val onSelectCampusCardSection: (Int) -> Unit = {},
  val onLoadWxyktMonthlyHistory: (YearMonth) -> Unit = {},
  val onClearWxyktMonthlyHistory: () -> Unit = {},
  val onSubmitWxyktLogin: (String, String) -> Unit,
  val onRefreshWxykt: () -> Unit,
  val onStartElectricityPicker: () -> Unit,
  val onCancelElectricityPicker: () -> Unit,
  val onSelectElectricityOption: (ElectricityLevelDef, ElectricityOption) -> Unit,
  val onSubmitElectricityManualInput: (ElectricityLevelDef, String) -> Unit,
  val onRewindElectricityLevel: (Int) -> Unit,
  val onRefreshElectricity: () -> Unit,
  val onRechargeElectricity: (amountYuan: String) -> Unit,
  val onStartQuickAlipayBridge: () -> Unit = {},
  val onStartDirectCardElectricityPay: (amountYuan: String) -> Unit = {},
  val onCheckAlipayBridgeArrival: () -> Unit = {},
  val onUpdateReadyPayAmount: (amountYuan: String) -> Unit = {},
  val onConsumeBiometricPromptPending: () -> Unit = {},
  val onSubmitBiometricElectricityPay: () -> Unit = {},
  val onReportBiometricElectricityPayError: (String) -> Unit = {},
  val onDisableBiometricCardPin: () -> Unit = {},
  val onSubmitNativeElectricityPin: (cardPin: String, enableBiometricOnSuccess: Boolean) -> Unit = { _, _ -> },
  val onCancelElectricityPayFlow: () -> Unit = {},
  val onOpenAlipayCardRecharge: () -> Unit = {},
  val onDiagnoseElectricityCardPay: () -> Unit = {},
  val onDismissElectricityDiagReport: () -> Unit = {},
  val onOpenWeChatElectricity: () -> Unit,
  val onOpenWebPortal: (title: String, routePath: String) -> Unit,
  val onOpenPayCode: () -> Unit,
  val onOpenAuthCode: () -> Unit,
  val onSelectCampusCodeMode: (CampusCodeMode) -> Unit,
  val onDismissPayCode: () -> Unit,
  val onForceRefreshPayCode: () -> Unit,
)

@Immutable
data class TguUjingActions(
  val onOpenUjing: () -> Unit,
  val onQuickScanUjing: () -> Unit,
  val onSelectUjingCategory: (UjingServiceCategory) -> Unit,
  val onSelectUjingTab: (UjingHubTab) -> Unit = {},
  val onToggleUjingIdleWatch: (UjingDevice) -> Unit = {},
  val onStopUjingTracking: (String) -> Unit = {},
  val onSyncUjingBillArchive: () -> Unit = {},
  val onProbeUjingWatchesNow: () -> Unit = {},
  val onSendUjingCaptcha: (String) -> Unit,
  val onLoginUjing: (String, String) -> Unit,
  val onLogoutUjing: () -> Unit,
  val onRefreshUjing: () -> Unit,
  val onRequestUjingCameraScan: () -> Unit,
  val onManualUjingQrSubmit: (String) -> Unit,
  val onReconnectSavedWasher: (UjingDevice) -> Unit,
  val onRefreshUjingCategoryOrders: (UjingServiceCategory) -> Unit,
  val onSearchUjingStores: (String) -> Unit,
  val onOpenUjingStorePicker: () -> Unit = {},
  val onSelectUjingStore: (UjingStoreSummary) -> Unit,
  val onStartUjingWasherPay: (UjingDevice, UjingWashMode, String) -> Unit,
  val onStartUjingWasherBle: (UjingDevice, String) -> Unit,
  val onStartUjingWasherCloud: (String) -> Unit,
  val onScheduleLaundryAlert: (UjingActiveSession) -> Unit,
  val onClearActiveUjingSession: () -> Unit,
  val onCreateWaterOrder: (String, String) -> Unit,
  val onSaveWaterFixCode: (String) -> Unit,
  val onToggleWaterFixCode: (Boolean) -> Unit,
  val onSelectShowerStore: (UjingShowerStore) -> Unit,
  val onSaveShowerCode: (String, Boolean) -> Unit,
  val onActivateShower: (String, String, Int) -> Unit,
  val onCancelShower: (String, String) -> Unit,
  val onSelectDryerSubDevice: (UjingDryerSubDevice) -> Unit,
  val onDiagnoseDryerCabinet: (String) -> Unit = {},
  val onDismissDryerDiagReport: () -> Unit = {},
  val onStartUjingDryerPay: (UjingDryerScanInfo, UjingDryerModel, String) -> Unit,
  val onStartUjingDryerBle: (UjingDryerScanInfo, String) -> Unit,
  val onClearPendingUjingOrder: (UjingServiceCategory) -> Unit = {},
  val onTogglePinUjingDevice: (String) -> Unit,
  val onRenameUjingDevice: (String, String) -> Unit,
  val onDeleteUjingDevice: (String) -> Unit,
  val onOpenUjingRecharge: () -> Unit,
  val onDismissUjingRecharge: () -> Unit,
  val onSubmitUjingRecharge: (UjingRechargeItem) -> Unit,
  val onOpenOfficialUjing: (String?) -> Unit,
)

@Immutable
data class TguChaoxingActions(
  val onOpenChaoxing: () -> Unit,
  val onDismissChaoxing: () -> Unit,
  val onSelectChaoxingSection: (Int) -> Unit = {},
  val onSubmitChaoxingPasswordLogin: (String, String) -> Unit,
  val onOpenChaoxingWebLogin: () -> Unit,
  val onRefreshChaoxing: () -> Unit,
  val onLogoutChaoxing: () -> Unit,
  val onOpenOfficialChaoxing: (String?) -> Unit,
  val onDiagnoseChaoxingV16: () -> Unit = {},
  val onDismissChaoxingDiagReport: () -> Unit = {},
  // V1.6 Library Seat
  val onRefreshLibrary: () -> Unit = {},
  val onSaveLibraryDeptIdEnc: (String) -> Unit = {},
  val onClearLibraryDeptIdEnc: () -> Unit = {},
  val onLoadLibraryRoomDetail: (roomId: String, dayIso: String, fallbackCapacity: Int) -> Unit = { _, _, _ -> },
  val onRefreshLibraryUsedSeats: (roomId: String, dayIso: String, startTime: String, endTime: String) -> Unit = { _, _, _, _ -> },
  val onLoadLibrarySeatGrid: (String) -> Unit = {},
  val onLoadLibrarySeatGridForSlot: (roomId: String, dayIso: String, startTime: String, endTime: String) -> Unit = { _, _, _, _ -> },
  val onSubmitLibraryReservation: (
    room: ChaoxingLibraryRoom,
    dayIso: String,
    startTime: String,
    endTime: String,
    seatNum: String,
    onSuccessDone: () -> Unit,
  ) -> Unit = { _, _, _, _, _, _ -> },
  val onCancelLibraryReservation: (String) -> Unit = {},
  val onPerformLibraryReservationAction: (reservationId: String, action: String) -> Unit = { _, _ -> },
  val onToggleLibraryFavorite: (ChaoxingLibraryRoom, String) -> Unit = { _, _ -> },
  val onDeleteLibraryFavorite: (String) -> Unit = {},
  val onOpenLibraryPortal: () -> Unit = {},
  val onOpenLibraryRoomSeatPicker: (ChaoxingLibraryRoom) -> Unit = {},
  val onOpenLibraryRoomSeatVerify: (room: ChaoxingLibraryRoom, dayIso: String, hint: String) -> Unit = { _, _, _ -> },
  val onScanLibrarySeatCheckIn: (ChaoxingLibraryReservation) -> Unit = {},
  // V1.6 Work Detail, Native Submit, Offline Drafts & In-App Authenticated WebView
  val onLoadWorkDetail: (ChaoxingTodoItem) -> Unit = {},
  val onRedoWorkDetail: (ChaoxingTodoItem, String) -> Unit = { _, _ -> },
  val onClearWorkDetail: () -> Unit = {},
  val onSubmitWork: (
    todo: ChaoxingTodoItem,
    detail: ChaoxingWorkDetail,
    answers: Map<String, String>,
    tempSave: Boolean,
    onWebFallback: (url: String, hint: String) -> Unit,
    onSubmitted: () -> Unit,
  ) -> Unit = { _, _, _, _, _, _ -> },
  val onUploadWorkAttachment: (
    detail: ChaoxingWorkDetail,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
    onUploaded: (ChaoxingWorkAttachment) -> Unit,
  ) -> Unit = { _, _, _, _, _ -> },
  val onOpenAuthenticatedWeb: (url: String, title: String, hint: String) -> Unit = { _, _, _ -> },
  val onSaveWorkDraft: (workId: String, courseId: String, courseName: String, workTitle: String, answerText: String, detailUrl: String) -> Unit = { _, _, _, _, _, _ -> },
  val onDeleteWorkDraft: (String) -> Unit = {},
  // V1.6 Compliant Manual Sign-In
  val onRefreshSignIns: () -> Unit = {},
  val onLoadSignInDetail: (ChaoxingSignInActivity) -> Unit = {},
  val onClearSignInDetail: () -> Unit = {},
  val onOpenOfficialSignIn: (ChaoxingSignInActivity) -> Unit = {},
  val onDismissSignInFallback: () -> Unit = {},
  val onSubmitNormalSignIn: (String) -> Unit = {},
  val onSubmitCodeSignIn: (String, String) -> Unit = { _, _ -> },
  val onRequestLocationSignIn: (activeId: String, addressHint: String) -> Unit = { _, _ -> },
  val onRequestQrSignIn: (activeId: String?) -> Unit = {},
  // V1.6 Course Chapter Tree Reader
  val onLoadCourseChapters: (ChaoxingCourse) -> Unit = {},
  val onOpenCourseHome: (ChaoxingCourse) -> Unit = {},
  val onOpenChapterWeb: (ChaoxingCourse, String) -> Unit = { _, _ -> },
)

@Immutable
data class TguParcelActions(
  val onSelectSection: (Int) -> Unit = {},
  val onSelectZoneFilter: (String) -> Unit = {},
  val onTogglePickedUpHistory: () -> Unit = {},
  val onSetPddEmbedMode: (Boolean) -> Unit = {},
  val onIngestText: (String) -> Unit = {},
  val onIngestSilentText: (String, ParcelPlatform) -> Unit = { _, _ -> },
  val onAddManualPickup: (
    pickupCode: String,
    stationName: String,
    campusZone: String,
    waybillNumber: String,
    note: String,
  ) -> Unit = { _, _, _, _, _ -> },
  val onMarkPickedUp: (String) -> Unit = {},
  val onRestoreToPending: (String) -> Unit = {},
  val onTogglePinned: (String, Boolean) -> Unit = { _, _ -> },
  val onDeletePickup: (String) -> Unit = {},
  val onAddWaybill: (rawInput: String, label: String) -> Unit = { _, _ -> },
  val onRefreshWaybill: (waybillNumber: String, carrierOverride: ParcelCarrier?, phoneLast4: String) -> Unit = { _, _, _ -> },
  val onRefreshAllWaybills: (silent: Boolean) -> Unit = {},
  val onCancelRefreshAllWaybills: () -> Unit = {},
  val onCompleteWebTrackCapture: (waybillNumber: String, payloadType: String, rawPayload: String, wasCaptcha: Boolean) -> Unit = { _, _, _, _ -> },
  val onUpdateWaybillCarrier: (waybillNumber: String, carrier: ParcelCarrier) -> Unit = { _, _ -> },
  val onImportWaybillToPickup: (waybillNumber: String) -> Unit = {},
  val onSetWaybillArchived: (String, Boolean) -> Unit = { _, _ -> },
  val onDeleteWaybill: (String) -> Unit = {},
  val onRequestScanWaybill: () -> Unit = {},
)
