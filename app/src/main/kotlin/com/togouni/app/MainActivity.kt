package com.togouni.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.togouni.app.card.WxyktWebViewActivity
import com.togouni.app.chaoxing.ChaoxingLibraryWebActivity
import com.togouni.app.chaoxing.ChaoxingWebLoginActivity
import com.togouni.app.hub.TguAppShell
import com.togouni.app.hub.TguCardAndPayActions
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.app.hub.TguHubViewModel
import com.togouni.app.hub.TguJwxsActions
import com.togouni.app.hub.TguNavAndPrefsActions
import com.togouni.app.hub.TguParcelActions
import com.togouni.app.hub.TguUjingActions
import com.togouni.app.hub.withoutRootSheetModalFlags
import com.togouni.app.ujing.TguQrScannerActivity
import com.togouni.app.system.ClassReminderScheduler
import com.togouni.app.system.LaundryTimerScheduler
import com.togouni.app.system.PermissionRationaleDialog
import com.togouni.app.system.TguBackgroundSyncScheduler
import com.togouni.app.system.TguNotificationCenter
import com.togouni.app.system.TguPermissionRequest
import com.togouni.app.system.TodayScheduleWidget
import com.togouni.connector.chaoxing.ChaoxingAppLauncher
import com.togouni.connector.ujing.UjingOfficialLauncher
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguFontFamily
import com.togouni.core.designsystem.theme.TguMochiRoot
import com.togouni.core.designsystem.theme.TguThemeMode
import com.togouni.core.model.CampusConnectorId
import ui.feice.mochi.utils.mochiEnableEdgeToEdge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class MainActivity : ComponentActivity() {

  private val viewModel: TguHubViewModel by viewModels {
    TguHubViewModel.factory((application as ToGoUniApplication).container)
  }

  private data class PendingPermissionFlow(
    val request: TguPermissionRequest,
    val onGranted: () -> Unit,
    val onDenied: () -> Unit = {},
  )

  private data class MainThemeSlice(
    val themeMode: TguThemeMode,
    val pureBlackDark: Boolean,
    val performanceTier: VisualPerformanceTier,
    val fontFamily: TguFontFamily,
  )

  private var pendingRationale by mutableStateOf<PendingPermissionFlow?>(null)
  private var activePermissionFlow: PendingPermissionFlow? = null

  private val multiPermissionLauncher = registerForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions(),
  ) { results ->
    val flow = activePermissionFlow
    activePermissionFlow = null
    if (flow == null) return@registerForActivityResult
    val allGranted = results.isNotEmpty() && results.values.all { it }
    if (allGranted) {
      flow.onGranted()
    } else {
      flow.onDenied()
    }
  }

  private val qrScanLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) { result ->
    if (result.resultCode == Activity.RESULT_OK) {
      val data = result.data
      if (data?.getBooleanExtra(TguQrScannerActivity.EXTRA_REQUEST_MANUAL_INPUT, false) == true) {
        viewModel.openUjingManualQrInput()
      } else {
        val content = data?.getStringExtra(TguQrScannerActivity.EXTRA_QR_CONTENT)?.trim()
        if (!content.isNullOrBlank()) {
          viewModel.handleScannedUjingQr(content)
        }
      }
    }
  }

  private val chaoxingWebLoginLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) { result ->
    if (result.resultCode == Activity.RESULT_OK) {
      val cookies = result.data?.getStringExtra(ChaoxingWebLoginActivity.EXTRA_COOKIE_HEADER)
      if (!cookies.isNullOrBlank()) {
        viewModel.importChaoxingWebCookies(cookies)
      }
    }
  }

  private var pendingSignInWebReturnRefresh: Boolean = false
  private var locationSignInJob: Job? = null

  private val chaoxingLibraryWebLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) {
    viewModel.chaoxingExpansionDelegate.refreshLibraryOverview()
    if (pendingSignInWebReturnRefresh) {
      pendingSignInWebReturnRefresh = false
      viewModel.chaoxingExpansionDelegate.refreshSignInActivities()
    }
  }

  private var pendingLibraryCheckInSeatHint: String = ""

  private val chaoxingLibraryQrLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) { result ->
    if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
    val data = result.data ?: return@registerForActivityResult
    val exp = viewModel.chaoxingExpansionDelegate
    if (data.getBooleanExtra(TguQrScannerActivity.EXTRA_REQUEST_MANUAL_INPUT, false)) {
      val url = exp.buildLibraryPortalUrl()
      lifecycleScope.launch {
        exp.prepareLibraryWebSession()
        chaoxingLibraryWebLauncher.launch(
          ChaoxingLibraryWebActivity.createIntent(this@MainActivity, "天工大图书馆签到", url),
        )
      }
      return@registerForActivityResult
    }
    val rawContent = data.getStringExtra(TguQrScannerActivity.EXTRA_QR_CONTENT)?.trim().orEmpty()
    val isWebUrl = rawContent.startsWith("https://", ignoreCase = true) ||
      rawContent.startsWith("http://", ignoreCase = true)
    if (!isWebUrl) {
      viewModel.showBanner("未识别到有效的座位签到二维码，请对准图书馆桌上的超星座位码")
      return@registerForActivityResult
    }
    val seatHint = pendingLibraryCheckInSeatHint.ifBlank { "已识别座位二维码 · 请确认完成签到" }
    runWithPermissionRationale(
      request = TguPermissionRequest.LOCATION_SIGN_IN,
      onGranted = {
        lifecycleScope.launch {
          exp.prepareLibraryWebSession()
          chaoxingLibraryWebLauncher.launch(
            ChaoxingLibraryWebActivity.createIntent(
              context = this@MainActivity,
              title = "座位扫码签到",
              url = rawContent,
              hint = seatHint,
            ),
          )
        }
      },
      onDenied = {
        // Still open the check-in page so user can see official prompt if location was skipped
        lifecycleScope.launch {
          exp.prepareLibraryWebSession()
          chaoxingLibraryWebLauncher.launch(
            ChaoxingLibraryWebActivity.createIntent(
              context = this@MainActivity,
              title = "座位扫码签到",
              url = rawContent,
              hint = "未授予位置权限可能无法通过图书馆范围校验",
            ),
          )
        }
      },
    )
  }

  private var pendingClassSignInActiveId: String = ""

  private val chaoxingClassQrSignInLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) { result ->
    if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
    val data = result.data ?: return@registerForActivityResult
    if (data.getBooleanExtra(TguQrScannerActivity.EXTRA_REQUEST_MANUAL_INPUT, false)) {
      if (!ChaoxingAppLauncher.openOfficialAppOrWeb(this@MainActivity, null)) {
        viewModel.showBanner("未检测到学习通客户端或可用浏览器")
      }
      return@registerForActivityResult
    }
    val rawContent = data.getStringExtra(TguQrScannerActivity.EXTRA_QR_CONTENT)?.trim().orEmpty()
    if (rawContent.isNotBlank()) {
      viewModel.chaoxingExpansionDelegate.submitScannedQrSignIn(rawContent, pendingClassSignInActiveId)
    }
  }

  private val parcelWaybillScanLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) { result ->
    if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
    val rawContent = result.data?.getStringExtra(TguQrScannerActivity.EXTRA_QR_CONTENT)?.trim().orEmpty()
    if (rawContent.isNotBlank()) {
      viewModel.parcelDelegate.addWaybill(rawContent, "")
    }
  }

  private val wxyktRechargeLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) {
    // Refresh saved dorm electricity & wallet balance automatically upon returning from cashier.
    viewModel.refreshSavedElectricity()
    viewModel.refreshWxykt()
  }

  /**
   * Enforces the user-approved privacy rule: ALWAYS show an intent-explaining rationale dialog
   * BEFORE triggering any Android runtime permission prompt.
   */
  private fun runWithPermissionRationale(
    request: TguPermissionRequest,
    onGranted: () -> Unit,
    onDenied: () -> Unit = {},
  ) {
    if (request.isGranted(this)) {
      onGranted()
      return
    }
    pendingRationale = PendingPermissionFlow(
      request = request,
      onGranted = onGranted,
      onDenied = onDenied,
    )
  }

  private fun launchQrScanner() {
    qrScanLauncher.launch(
      TguQrScannerActivity.createIntent(
        context = this,
        hint = "将取景框对准 U 净洗衣机 / 饮水机 / 吹风机二维码",
      ),
    )
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    mochiEnableEdgeToEdge()
    super.onCreate(savedInstanceState)

    val container = (application as ToGoUniApplication).container
    handleLaunchIntent(intent)

    setContent {
      val themeSliceFlow = remember(viewModel) {
        viewModel.uiState
          .map { MainThemeSlice(it.themeMode, it.pureBlackDark, it.visualPerformanceTier, it.fontFamily) }
          .distinctUntilChanged()
      }
      val initialThemeSlice = remember(viewModel) {
        viewModel.uiState.value.let {
          MainThemeSlice(it.themeMode, it.pureBlackDark, it.visualPerformanceTier, it.fontFamily)
        }
      }
      val themeSlice by themeSliceFlow.collectAsStateWithLifecycle(initialValue = initialThemeSlice)

      val triggerQuickScanUjing = remember(viewModel) {
        {
          if (viewModel.uiState.value.ujingHub.isAuthenticated) {
            runWithPermissionRationale(
              request = TguPermissionRequest.CAMERA_SCAN,
              onGranted = { launchQrScanner() },
              onDenied = { viewModel.showBanner("未授予相机权限，您可在 U 净页面手动输入设备码") },
            )
          } else {
            viewModel.showBanner("请先登录 U 净账号后再扫码")
            viewModel.openSecondaryService(CampusConnectorId.UJING)
          }
        }
      }

      val navActions = remember(viewModel) {
        TguNavAndPrefsActions(
          onSelectTab = viewModel::selectTab,
          onSelectWeek = viewModel::selectWeek,
          onCalibrateCurrentWeek = viewModel::calibrateCurrentWeek,
          onSelectTimetableView = viewModel::setTimetableGridView,
          onSelectTheme = viewModel::selectThemeMode,
          onTogglePureBlackDark = viewModel::setPureBlackDark,
          onSelectFontFamily = viewModel::selectFontFamily,
          onSelectLayoutMode = viewModel::selectLayoutMode,
          onSelectPerformanceTier = viewModel::selectVisualPerformanceTier,
          onOpenSecondaryService = viewModel::openSecondaryService,
          onDismissSecondaryService = viewModel::dismissSecondaryService,
          onTogglePersonalization = viewModel::setPersonalizationOpen,
          onToggleNotificationSettings = viewModel::setNotificationSettingsOpen,
          onToggleReminder = { enabled, minutes ->
            if (enabled) {
              runWithPermissionRationale(
                request = TguPermissionRequest.NOTIFICATIONS,
                onGranted = { viewModel.setClassReminder(true, minutes) },
                onDenied = {
                  viewModel.showBanner("未授予通知权限，请在系统设置允许通知后再开启课程通知")
                },
              )
            } else {
              viewModel.setClassReminder(false, minutes)
            }
          },
          onToggleExamReminder = { enabled, minutes ->
            if (enabled) {
              runWithPermissionRationale(
                request = TguPermissionRequest.NOTIFICATIONS,
                onGranted = { viewModel.setExamReminder(true, minutes) },
                onDenied = {
                  viewModel.showBanner("未授予通知权限，请在系统设置允许通知后再开启考试通知")
                },
              )
            } else {
              viewModel.setExamReminder(false, minutes)
            }
          },
          onToggleElectricityAlert = { enabled, threshold ->
            if (enabled) {
              runWithPermissionRationale(
                request = TguPermissionRequest.NOTIFICATIONS,
                onGranted = { viewModel.setElectricityAlert(true, threshold) },
                onDenied = {
                  viewModel.showBanner("未授予通知权限，请在系统设置允许通知后再开启电费通知")
                },
              )
            } else {
              viewModel.setElectricityAlert(false, threshold)
            }
          },
          onToggleUjingBalanceAlert = { enabled, thresholdYuan ->
            if (enabled) {
              runWithPermissionRationale(
                request = TguPermissionRequest.NOTIFICATIONS,
                onGranted = { viewModel.setUjingBalanceAlert(true, thresholdYuan) },
                onDenied = {
                  viewModel.showBanner("未授予通知权限，请在系统设置允许通知后再开启 U 净通知")
                },
              )
            } else {
              viewModel.setUjingBalanceAlert(false, thresholdYuan)
            }
          },
          onToggleChaoxingAlert = { enabled ->
            if (enabled) {
              runWithPermissionRationale(
                request = TguPermissionRequest.NOTIFICATIONS,
                onGranted = { viewModel.setChaoxingAlert(true) },
                onDenied = {
                  viewModel.showBanner("未授予通知权限，请在系统设置允许通知后再开启学习通通知")
                },
              )
            } else {
              viewModel.setChaoxingAlert(false)
            }
          },
          onToggleBackgroundSync = { enabled, intervalMinutes ->
            if (enabled) {
              runWithPermissionRationale(
                request = TguPermissionRequest.NOTIFICATIONS,
                onGranted = { viewModel.setBackgroundSync(true, intervalMinutes) },
                onDenied = {
                  viewModel.setBackgroundSync(
                    enabled = true,
                    intervalMinutes = intervalMinutes,
                    bannerOverride = "已开启后台定时拉取（未授予通知权限，仅静默刷新数据）",
                  )
                },
              )
            } else {
              viewModel.setBackgroundSync(false, intervalMinutes)
            }
          },
          onToggleChaoxingShowOverdue = viewModel::setChaoxingShowOverdueUnsubmitted,
          onTogglePayCodeAntiScreenshot = viewModel::setPayCodeAntiScreenshot,
          onToggleDeveloperMode = viewModel::setDeveloperModeEnabled,
          onShowBanner = viewModel::showBanner,
          onToggleDiagnostics = viewModel::setDiagnosticsOpen,
          onRunLiveDiagnostics = viewModel::runLiveDiagnostics,
          onToggleWidgetCustomizer = { open -> viewModel.setWidgetCustomizerOpen(open, initialTab = 0) },
          onOpenWidgetCustomizerTab = { tab -> viewModel.setWidgetCustomizerOpen(open = true, initialTab = tab) },
          onToggleWidgetEnabled = viewModel::toggleWidgetEnabled,
          onToggleWidgetSize = viewModel::toggleWidgetSize,
          onMoveWidget = viewModel::moveWidget,
          onResetWidgets = viewModel::resetWidgetsToDefault,
          onAddTodayQuickAction = viewModel::addTodayQuickAction,
          onRemoveTodayQuickAction = viewModel::removeTodayQuickAction,
          onMoveTodayQuickAction = viewModel::moveTodayQuickAction,
          onTriggerTodayQuickAction = { action ->
            viewModel.triggerTodayQuickAction(action = action, onQuickScanUjing = triggerQuickScanUjing)
          },
          onSetWidgetStyle = viewModel::setWidgetStyle,
          onToggleWidgetPeekSection = viewModel::toggleWidgetPeekSection,
          onApplyWidgetPreset = viewModel::applyWidgetPreset,
          onCycleCampusCardMode = viewModel::cycleCampusCardWidgetMode,
          onOpenHelp = viewModel::openHelpFor,
          onDismissHelp = viewModel::dismissHelp,
          onQuickAction = viewModel::onQuickActionTriggered,
          onDismissBanner = viewModel::dismissBanner,
        )
      }
      val jwxsActions = remember(viewModel) {
        TguJwxsActions(
          onToggleJwxsKeepAlive = viewModel::setJwxsKeepAliveEnabled,
          onToggleJwxsRememberCredentials = viewModel::setJwxsRememberCredentials,
          onSelectJwxsSection = viewModel::setJwxsLastSection,
          onSubmitJwxsCookieLogin = viewModel::submitJwxsCookieLogin,
          onTriggerJwxsSync = viewModel::triggerTimetableSync,
          onSyncJwxsAcademicExpansion = viewModel::syncJwxsAcademicExpansion,
          onQueryFreeClassrooms = viewModel::queryFreeClassrooms,
          onQueryFreeClassroomsNow = viewModel::queryFreeClassroomsNow,
          onForceRefreshFreeClassrooms = viewModel::forceRefreshFreeClassrooms,
          onPrewarmFreeClassrooms = viewModel::prewarmFreeClassrooms,
          onSetDefaultFreeZone = viewModel::setJwxsDefaultFreeZone,
          onDiagnoseJwxsAcademic = viewModel::diagnoseJwxsAcademic,
          onDismissJwxsDiagReport = viewModel::dismissJwxsDiagReport,
          onSaveCourseOverride = viewModel::saveCourseOverride,
          onDeleteCourseOverride = viewModel::deleteCourseOverride,
          onRestoreOfficialCourse = viewModel::restoreOfficialCourse,
          onRefreshJwxsCaptcha = { viewModel.refreshJwxsCaptcha(preserveError = false) },
          onSubmitJwxsLogin = viewModel::submitJwxsLogin,
          onDismissJwxsLogin = viewModel::dismissJwxsLogin,
        )
      }
      val cardActions = remember(viewModel) {
        TguCardAndPayActions(
          onOpenCampusCard = viewModel::openCampusCard,
          onDismissCampusCard = viewModel::dismissCampusCard,
          onSelectCampusCardSection = viewModel::setCampusCardLastSection,
          onLoadWxyktMonthlyHistory = viewModel::loadWxyktMonthlyHistory,
          onClearWxyktMonthlyHistory = viewModel::clearWxyktMonthlyHistory,
          onSubmitWxyktLogin = viewModel::submitWxyktLogin,
          onRefreshWxykt = viewModel::refreshWxykt,
          onStartElectricityPicker = viewModel::startElectricityPicker,
          onCancelElectricityPicker = viewModel::cancelElectricityPicker,
          onSelectElectricityOption = viewModel::selectElectricityOption,
          onSubmitElectricityManualInput = viewModel::submitElectricityManualInput,
          onRewindElectricityLevel = viewModel::rewindElectricityLevel,
          onRefreshElectricity = viewModel::refreshSavedElectricity,
          onRechargeElectricity = { amountYuan ->
            lifecycleScope.launch {
              viewModel.prepareElectricityRecharge(amountYuan).onSuccess { checkout ->
                wxyktRechargeLauncher.launch(
                  WxyktWebViewActivity.createPostHtmlIntent(
                    context = this@MainActivity,
                    title = "宿舍电费充值 · ¥${checkout.amountYuan}",
                    baseUrl = checkout.baseUrl,
                    postHtml = checkout.autoSubmitHtml,
                  ),
                )
              }
            }
          },
          onStartQuickAlipayBridge = {
            viewModel.startQuickAlipayElectricityBridge {
              WxyktWebViewActivity.launchAlipayCardRecharge(this@MainActivity)
            }
          },
          onStartDirectCardElectricityPay = viewModel::startDirectCardElectricityPay,
          onCheckAlipayBridgeArrival = { viewModel.checkAlipayBridgeArrival(maxAttempts = 3) },
          onUpdateReadyPayAmount = viewModel::updateReadyElectricityPayAmount,
          onConsumeBiometricPromptPending = viewModel::consumeBiometricPromptPending,
          onSubmitBiometricElectricityPay = viewModel::submitBiometricElectricityPay,
          onReportBiometricElectricityPayError = viewModel::reportBiometricElectricityPayError,
          onDisableBiometricCardPin = viewModel::disableBiometricCardPin,
          onSubmitNativeElectricityPin = viewModel::submitNativeElectricityPin,
          onCancelElectricityPayFlow = viewModel::cancelElectricityPayFlow,
          onOpenAlipayCardRecharge = {
            val opened = WxyktWebViewActivity.launchAlipayCardRecharge(this@MainActivity)
            if (!opened) {
              viewModel.showBanner("未检测到支付宝客户端，请先安装支付宝")
            }
          },
          onDiagnoseElectricityCardPay = viewModel::diagnoseElectricityCardPay,
          onDismissElectricityDiagReport = viewModel::dismissElectricityDiagReport,
          onOpenWeChatElectricity = {
            val opened = WxyktWebViewActivity.launchWeChatApp(this@MainActivity)
            if (!opened) {
              viewModel.showBanner("未检测到微信客户端，请打开微信进入天工大一卡通缴电费")
            }
          },
          onOpenWebPortal = { title, routePath ->
            lifecycleScope.launch {
              val url = viewModel.buildAuthenticatedWxyktUrl(routePath)
              if (url != null) {
                WxyktWebViewActivity.launch(this@MainActivity, title, url)
              } else {
                viewModel.showBanner("请先登录校园一卡通")
              }
            }
          },
          onOpenPayCode = { viewModel.openPayCode() },
          onOpenAuthCode = viewModel::openAuthCode,
          onSelectCampusCodeMode = viewModel::selectCampusCodeMode,
          onDismissPayCode = viewModel::dismissPayCode,
          onForceRefreshPayCode = viewModel::forceRefreshPayCodeBatch,
        )
      }
      val ujingActions = remember(viewModel) {
        TguUjingActions(
          onOpenUjing = { viewModel.openSecondaryService(CampusConnectorId.UJING) },
          onQuickScanUjing = triggerQuickScanUjing,
          onSelectUjingCategory = viewModel::selectUjingCategory,
          onSelectUjingTab = viewModel::selectUjingTab,
          onToggleUjingIdleWatch = { dev ->
            runWithPermissionRationale(
              request = TguPermissionRequest.NOTIFICATIONS,
              onGranted = { viewModel.toggleUjingIdleWatch(dev) },
              onDenied = { viewModel.toggleUjingIdleWatch(dev) },
            )
          },
          onStopUjingTracking = viewModel::stopUjingTracking,
          onSyncUjingBillArchive = viewModel::syncUjingBillArchive,
          onProbeUjingWatchesNow = viewModel::probeUjingWatchesNow,
          onSendUjingCaptcha = viewModel::sendUjingCaptcha,
          onLoginUjing = viewModel::loginUjing,
          onLogoutUjing = viewModel::logoutUjing,
          onRefreshUjing = viewModel::refreshUjingCurrentTab,
          onRequestUjingCameraScan = {
            runWithPermissionRationale(
              request = TguPermissionRequest.CAMERA_SCAN,
              onGranted = { launchQrScanner() },
              onDenied = { viewModel.showBanner("未授予相机权限，您可直接粘贴二维码或设备码") },
            )
          },
          onManualUjingQrSubmit = viewModel::handleScannedUjingQr,
          onReconnectSavedWasher = viewModel::reconnectSavedWasher,
          onRefreshUjingCategoryOrders = viewModel::refreshUjingCategoryOrders,
          onSearchUjingStores = viewModel::searchUjingStores,
          onOpenUjingStorePicker = viewModel::ensureUjingCampusRadarLoaded,
          onSelectUjingStore = viewModel::selectUjingWasherStore,
          onStartUjingWasherPay = { device, mode, channel ->
            viewModel.payAndPrepareWasher(
              activity = this@MainActivity,
              device = device,
              mode = mode,
              channel = channel,
            ) { paidDevice, orderId ->
              runWithPermissionRationale(
                request = TguPermissionRequest.BLE_CONTROL,
                onGranted = { viewModel.executeWasherBleStart(this@MainActivity, paidDevice, orderId) },
                onDenied = { viewModel.showBanner("未授予蓝牙权限，可在面板点击官方 U 净 App 启动") },
              )
            }
          },
          onStartUjingWasherBle = { device, orderId ->
            runWithPermissionRationale(
              request = TguPermissionRequest.BLE_CONTROL,
              onGranted = { viewModel.executeWasherBleStart(this@MainActivity, device, orderId) },
              onDenied = { viewModel.showBanner("未授予蓝牙权限，请授权后重试或使用官方 U 净 App") },
            )
          },
          onStartUjingWasherCloud = viewModel::controlWasherCloudStart,
          onScheduleLaundryAlert = { session ->
            runWithPermissionRationale(
              request = TguPermissionRequest.NOTIFICATIONS,
              onGranted = {
                LaundryTimerScheduler.schedule(this@MainActivity, session)
                viewModel.trackActiveUjingSession(session)
                viewModel.showBanner("已开启实时进度与完成提醒（预计 ${session.remainingMinutesAt(System.currentTimeMillis())} 分钟后）")
              },
              onDenied = { viewModel.showBanner("未授予通知权限，无法弹出洗完提醒") },
            )
          },
          onClearActiveUjingSession = {
            LaundryTimerScheduler.cancel(this@MainActivity)
            viewModel.clearActiveUjingSession()
          },
          onCreateWaterOrder = viewModel::createWaterOrder,
          onSaveWaterFixCode = viewModel::saveWaterFixCode,
          onToggleWaterFixCode = viewModel::toggleWaterFixCode,
          onSelectShowerStore = viewModel::selectShowerStore,
          onSaveShowerCode = viewModel::saveShowerCode,
          onActivateShower = viewModel::activateShowerCode,
          onCancelShower = viewModel::cancelShowerCode,
          onSelectDryerSubDevice = viewModel::selectDryerSubDevice,
          onDiagnoseDryerCabinet = viewModel::diagnoseDryerCabinet,
          onDismissDryerDiagReport = viewModel::dismissDryerDiagReport,
          onStartUjingDryerPay = { scanInfo, model, channel ->
            viewModel.payAndPrepareDryer(
              activity = this@MainActivity,
              scanInfo = scanInfo,
              model = model,
              channel = channel,
            ) { paidDryer, orderId ->
              runWithPermissionRationale(
                request = TguPermissionRequest.BLE_CONTROL,
                onGranted = { viewModel.executeDryerBleStart(this@MainActivity, paidDryer, orderId) },
                onDenied = { viewModel.showBanner("未授予蓝牙权限，无法直连吹风机控制盒") },
              )
            }
          },
          onStartUjingDryerBle = { scanInfo, orderId ->
            runWithPermissionRationale(
              request = TguPermissionRequest.BLE_CONTROL,
              onGranted = { viewModel.executeDryerBleStart(this@MainActivity, scanInfo, orderId) },
              onDenied = { viewModel.showBanner("未授予蓝牙权限，请授权后重试或使用官方 U 净 App") },
            )
          },
          onClearPendingUjingOrder = viewModel::clearPendingUjingOrder,
          onTogglePinUjingDevice = viewModel::togglePinUjingDevice,
          onRenameUjingDevice = viewModel::renameUjingDevice,
          onDeleteUjingDevice = viewModel::deleteUjingDevice,
          onOpenUjingRecharge = viewModel::openUjingRecharge,
          onDismissUjingRecharge = viewModel::dismissUjingRecharge,
          onSubmitUjingRecharge = { item -> viewModel.submitUjingRecharge(this@MainActivity, item) },
          onOpenOfficialUjing = { qrCode ->
            val outcome = UjingOfficialLauncher.openOfficialAppOrFallback(this@MainActivity, qrCode)
            viewModel.showBanner(outcome.message)
          },
        )
      }
      val chaoxingActions = remember(viewModel) {
        val exp = viewModel.chaoxingExpansionDelegate
        TguChaoxingActions(
          onOpenChaoxing = viewModel::openChaoxingHub,
          onDismissChaoxing = viewModel::dismissChaoxingHub,
          onSelectChaoxingSection = viewModel::setChaoxingLastSection,
          onSubmitChaoxingPasswordLogin = viewModel::submitChaoxingPasswordLogin,
          onOpenChaoxingWebLogin = {
            chaoxingWebLoginLauncher.launch(ChaoxingWebLoginActivity.createIntent(this@MainActivity))
          },
          onRefreshChaoxing = viewModel::refreshChaoxing,
          onLogoutChaoxing = {
            ChaoxingWebLoginActivity.clearChaoxingWebCookies()
            viewModel.logoutChaoxing()
          },
          onOpenOfficialChaoxing = { detailUrl ->
            val opened = ChaoxingAppLauncher.openOfficialAppOrWeb(this@MainActivity, detailUrl)
            if (!opened) {
              viewModel.showBanner("未检测到学习通客户端或可用浏览器")
            }
          },
          onDiagnoseChaoxingV16 = viewModel::diagnoseChaoxingV16,
          onDismissChaoxingDiagReport = viewModel::dismissChaoxingDiagReport,
          onRefreshLibrary = exp::refreshLibraryOverview,
          onSaveLibraryDeptIdEnc = exp::saveLibraryDeptIdEnc,
          onClearLibraryDeptIdEnc = exp::clearLibraryDeptIdEnc,
          onLoadLibraryRoomDetail = exp::loadLibraryRoomDetail,
          onRefreshLibraryUsedSeats = exp::refreshLibraryUsedSeats,
          onLoadLibrarySeatGrid = { roomId -> exp.loadLibrarySeatGrid(roomId) },
          onLoadLibrarySeatGridForSlot = exp::loadLibrarySeatGrid,
          onSubmitLibraryReservation = { room, dayIso, startTime, endTime, seatNum, onSuccessDone ->
            exp.submitLibraryReservation(
              room = room,
              dayIso = dayIso,
              startTime = startTime,
              endTime = endTime,
              seatNum = seatNum,
              onSuccessDone = onSuccessDone,
              onCaptchaFallback = {
                val url = exp.buildLibraryRoomSelectUrl(room.roomId, dayIso)
                val title = listOf(room.campusName, room.roomName).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "天工大图书馆选座" }
                lifecycleScope.launch {
                  exp.prepareLibraryWebSession()
                  chaoxingLibraryWebLauncher.launch(
                    ChaoxingLibraryWebActivity.createIntent(
                      this@MainActivity,
                      title,
                      url,
                      "已选 ${seatNum}号座 · $startTime-$endTime · 请完成官方滑块验证",
                    ),
                  )
                }
              },
            )
          },
          onCancelLibraryReservation = exp::cancelLibraryReservation,
          onPerformLibraryReservationAction = exp::performLibraryReservationAction,
          onToggleLibraryFavorite = exp::toggleLibraryFavorite,
          onDeleteLibraryFavorite = exp::deleteLibraryFavorite,
          onOpenLibraryPortal = {
            val url = exp.buildLibraryPortalUrl()
            lifecycleScope.launch {
              exp.prepareLibraryWebSession()
              chaoxingLibraryWebLauncher.launch(
                ChaoxingLibraryWebActivity.createIntent(this@MainActivity, "天工大图书馆选座", url),
              )
            }
          },
          onOpenLibraryRoomSeatPicker = { room ->
            val url = exp.buildLibraryRoomSelectUrl(room.roomId)
            val title = listOf(room.campusName, room.roomName).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "天工大图书馆选座" }
            lifecycleScope.launch {
              exp.prepareLibraryWebSession()
              chaoxingLibraryWebLauncher.launch(
                ChaoxingLibraryWebActivity.createIntent(this@MainActivity, title, url),
              )
            }
          },
          onOpenLibraryRoomSeatVerify = { room, dayIso, hint ->
            val url = exp.buildLibraryRoomSelectUrl(room.roomId, dayIso)
            val title = listOf(room.campusName, room.roomName).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "天工大图书馆选座" }
            lifecycleScope.launch {
              exp.prepareLibraryWebSession()
              chaoxingLibraryWebLauncher.launch(
                ChaoxingLibraryWebActivity.createIntent(this@MainActivity, title, url, hint),
              )
            }
          },
          onScanLibrarySeatCheckIn = { res ->
            val seatLabel = res.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" } ?: "当前座位"
            pendingLibraryCheckInSeatHint = "已识别 ${res.roomName} $seatLabel 二维码 · 请确认完成签到"
            runWithPermissionRationale(
              request = TguPermissionRequest.CAMERA_SCAN,
              onGranted = {
                chaoxingLibraryQrLauncher.launch(
                  TguQrScannerActivity.createIntent(
                    context = this@MainActivity,
                    title = "扫描座位二维码",
                    hint = "将取景框对准「${res.roomName} $seatLabel」桌上二维码",
                    manualInputLabel = "改用官方预约页",
                  ),
                )
              },
            )
          },
          onLoadWorkDetail = { todo -> exp.loadWorkDetail(todo) },
          onRedoWorkDetail = { todo, redoUrl -> exp.loadWorkDetail(todo, forceRedo = true, explicitRedoUrl = redoUrl) },
          onClearWorkDetail = exp::clearWorkDetail,
          onSubmitWork = exp::submitWork,
          onUploadWorkAttachment = exp::uploadWorkAttachment,
          onOpenAuthenticatedWeb = { url, title, hint ->
            if (url.isNotBlank()) {
              lifecycleScope.launch {
                exp.prepareLibraryWebSession()
                chaoxingLibraryWebLauncher.launch(
                  ChaoxingLibraryWebActivity.createIntent(
                    context = this@MainActivity,
                    title = title.ifBlank { "学习通官方页面" },
                    url = url,
                    hint = hint,
                  ),
                )
              }
            }
          },
          onSaveWorkDraft = exp::saveWorkDraft,
          onDeleteWorkDraft = exp::deleteWorkDraft,
          onRefreshSignIns = exp::refreshSignInActivities,
          onLoadSignInDetail = exp::loadSignInDetail,
          onClearSignInDetail = exp::clearSignInDetail,
          onOpenOfficialSignIn = { act ->
            val url = exp.buildOfficialSignInUrl(act)
            if (url.isBlank()) {
              viewModel.showBanner("暂无法生成该签到的官方链接，请刷新后重试")
            } else {
              lifecycleScope.launch {
                exp.prepareLibraryWebSession()
                pendingSignInWebReturnRefresh = true
                chaoxingLibraryWebLauncher.launch(
                  ChaoxingLibraryWebActivity.createIntent(
                    context = this@MainActivity,
                    title = act.courseName.ifBlank { act.title }.ifBlank { "课堂签到" },
                    url = url,
                    hint = "已复用学习通登录态 · 官方签到页",
                    enableSignInBridge = true,
                  ),
                )
              }
            }
          },
          onDismissSignInFallback = exp::dismissSignInFallbackPrompt,
          onSubmitNormalSignIn = { activeId -> exp.submitNormalSignIn(activeId) },
          onSubmitCodeSignIn = { activeId, code -> exp.submitCodeSignIn(activeId, code) },
          onRequestLocationSignIn = { activeId, addressHint ->
            runWithPermissionRationale(
              request = TguPermissionRequest.LOCATION_SIGN_IN,
              onGranted = {
                if (!exp.tryBeginSignInBusy(activeId)) return@runWithPermissionRationale
                locationSignInJob?.cancel()
                locationSignInJob = lifecycleScope.launch {
                  var submitted = false
                  try {
                    val loc = fetchBestCurrentLocation(this@MainActivity)
                    if (loc == null) {
                      viewModel.showBanner("暂未获取到实时系统定位，请打开手机位置服务或移至窗边重试，也可点卡片改用官方页签到")
                    } else {
                      submitted = true
                      val effectiveAddress = loc.resolvedAddress.ifBlank { addressHint }
                      exp.submitLocationSignIn(activeId, loc.latitude, loc.longitude, effectiveAddress)
                    }
                  } catch (e: CancellationException) {
                    throw e
                  } finally {
                    if (!submitted) exp.clearSignInBusyIfMatches(activeId)
                  }
                }
              },
              onDenied = {
                viewModel.showBanner("未授予位置权限，无法进行课堂位置签到")
              },
            )
          },
          onRequestQrSignIn = { activeId ->
            pendingClassSignInActiveId = activeId.orEmpty()
            runWithPermissionRationale(
              request = TguPermissionRequest.CAMERA_SCAN,
              onGranted = {
                chaoxingClassQrSignInLauncher.launch(
                  TguQrScannerActivity.createIntent(
                    context = this@MainActivity,
                    title = "扫描课堂签到码",
                    hint = "将取景框对准大屏或老师出示的学习通签到二维码",
                    manualInputLabel = "改用官方学习通",
                  ),
                )
              },
            )
          },
          onLoadCourseChapters = exp::loadCourseChapters,
          onOpenCourseHome = { course ->
            val url = exp.buildStudentCourseUrl(course)
            lifecycleScope.launch {
              exp.prepareLibraryWebSession()
              chaoxingLibraryWebLauncher.launch(
                ChaoxingLibraryWebActivity.createIntent(
                  context = this@MainActivity,
                  title = course.courseName.ifBlank { "课程主页" },
                  url = url,
                  hint = "已复用学习通登录态 · 课件资料与公告",
                ),
              )
            }
          },
          onOpenChapterWeb = { course, chapterId ->
            val url = exp.buildChapterWebUrl(course, chapterId)
            lifecycleScope.launch {
              exp.prepareLibraryWebSession()
              chaoxingLibraryWebLauncher.launch(
                ChaoxingLibraryWebActivity.createIntent(
                  context = this@MainActivity,
                  title = course.courseName.ifBlank { "课程章节" },
                  url = url,
                  hint = "已复用学习通登录态 · 原生内嵌阅读",
                ),
              )
            }
          },
        )
      }
      val parcelActions = remember(viewModel) {
        val parcel = viewModel.parcelDelegate
        TguParcelActions(
          onSelectSection = parcel::selectSection,
          onSelectZoneFilter = parcel::selectZoneFilter,
          onTogglePickedUpHistory = parcel::togglePickedUpHistory,
          onSetPddEmbedMode = parcel::setPddEmbedMode,
          onIngestText = parcel::ingestClipboardOrSms,
          onIngestSilentText = parcel::ingestSilentSyncText,
          onAddManualPickup = parcel::addManualPickup,
          onMarkPickedUp = parcel::markPickedUp,
          onRestoreToPending = parcel::restoreToPending,
          onTogglePinned = parcel::togglePinned,
          onDeletePickup = parcel::deletePickup,
          onAddWaybill = parcel::addWaybill,
          onRefreshWaybill = parcel::refreshWaybill,
          onRefreshAllWaybills = parcel::refreshAllWaybills,
          onCancelRefreshAllWaybills = parcel::cancelRefreshAllWaybills,
          onCompleteWebTrackCapture = parcel::completeWebTrackCapture,
          onUpdateWaybillCarrier = parcel::updateWaybillCarrier,
          onImportWaybillToPickup = parcel::importWaybillToPickupBoard,
          onSetWaybillArchived = parcel::setWaybillArchived,
          onDeleteWaybill = parcel::deleteWaybill,
          onRequestScanWaybill = {
            runWithPermissionRationale(
              request = TguPermissionRequest.CAMERA_SCAN,
              onGranted = {
                parcelWaybillScanLauncher.launch(
                  TguQrScannerActivity.createIntent(
                    context = this@MainActivity,
                    title = "扫描快递运单码",
                    hint = "将取景框对准快递面单条形码或二维码",
                    manualInputLabel = "返回手动输入",
                  ),
                )
              },
              onDenied = { viewModel.showBanner("未授予相机权限，可在物流页手动输入运单号") },
            )
          },
        )
      }

      val payCodeSocketClientProvider = remember(container) { { container.payCodeSocketClient } }
      TguMochiRoot(
        themeMode = themeSlice.themeMode,
        pureBlackDark = themeSlice.pureBlackDark,
        performanceTier = themeSlice.performanceTier,
        fontFamily = themeSlice.fontFamily,
      ) {
        val contentStateFlow = remember(viewModel) {
          viewModel.uiState
            .map { it.withoutRootSheetModalFlags() }
            .distinctUntilChanged()
        }
        val initialContentState = remember(viewModel) {
          viewModel.uiState.value.withoutRootSheetModalFlags()
        }
        val uiState by contentStateFlow.collectAsStateWithLifecycle(initialValue = initialContentState)

        // Keep Glance Home Widget & AlarmManager class reminder in sync (fingerprinted & off Main thread)
        LaunchedEffect(
          uiState.courses,
          uiState.bellSlots,
          uiState.currentWeek,
          uiState.totalWeeks,
          uiState.classReminderEnabled,
          uiState.classReminderMinutesBefore,
        ) {
          delay(600L)
          withContext(Dispatchers.IO) {
            runCatching { TodayScheduleWidget.updateIfChanged(this@MainActivity) }
            if (uiState.classReminderEnabled && uiState.courses.isNotEmpty()) {
              ClassReminderScheduler.scheduleNextReminder(
                context = this@MainActivity,
                courses = uiState.courses,
                bellSlots = uiState.bellSlots,
                currentWeek = uiState.currentWeek,
                minutesBefore = uiState.classReminderMinutesBefore,
                totalWeeks = uiState.totalWeeks,
              )
            } else {
              ClassReminderScheduler.cancel(this@MainActivity)
            }
          }
        }

        // Sync optional user-controlled background periodic refresh via native JobScheduler (off Main thread)
        LaunchedEffect(uiState.backgroundSyncEnabled, uiState.backgroundSyncIntervalMinutes) {
          delay(500L)
          withContext(Dispatchers.IO) {
            TguBackgroundSyncScheduler.syncSchedule(
              context = this@MainActivity,
              enabled = uiState.backgroundSyncEnabled,
              intervalMinutes = uiState.backgroundSyncIntervalMinutes,
            )
          }
        }

        // Sync independent Ujing IDLE_WATCH JobScheduler & live progress notification (off Main thread)
        LaunchedEffect(uiState.ujingTrackedMachines, uiState.activeUjingSession) {
          delay(500L)
          withContext(Dispatchers.IO) {
            val hasIdleWatch = uiState.ujingTrackedMachines.any {
              it.active && it.trackMode == com.togouni.core.model.UjingTrackMode.IDLE_WATCH
            }
            TguBackgroundSyncScheduler.syncIdleWatchSchedule(this@MainActivity, hasIdleWatch)
            val activeSession = uiState.activeUjingSession
            if (activeSession != null && activeSession.expectedEndEpochMs > System.currentTimeMillis()) {
              com.togouni.app.system.UjingLiveTrackingNotifier.showOrUpdateFromSession(this@MainActivity, activeSession)
            }
          }
        }

        // Evaluate categorized local alerts (debounced off Main thread so cold-start emissions coalesce)
        LaunchedEffect(
          uiState.examReminderEnabled,
          uiState.examReminderMinutesBefore,
          uiState.electricityAlertEnabled,
          uiState.electricityAlertThreshold,
          uiState.ujingBalanceAlertEnabled,
          uiState.ujingBalanceAlertThresholdYuan,
          uiState.chaoxingAlertEnabled,
          uiState.savedElectricity,
          uiState.ujingBalance,
          uiState.savedJwxsExams,
          uiState.chaoxingTodos,
          uiState.chaoxingNotices,
          uiState.chaoxingExpansion.libraryReservations,
        ) {
          delay(800L)
          withContext(Dispatchers.IO) {
            val currentPrefs = container.preferencesStore.getCurrent()
            TguNotificationCenter.evaluateAndDispatchAlerts(
              context = this@MainActivity,
              prefs = currentPrefs,
              savedElectricity = uiState.savedElectricity,
              ujingBalance = uiState.ujingBalance,
              jwxsExams = uiState.savedJwxsExams,
              chaoxingTodos = uiState.chaoxingTodos,
              chaoxingNotices = uiState.chaoxingNotices,
              libraryReservations = uiState.chaoxingExpansion.libraryReservations,
            )
          }
        }

        TguAppShell(
          state = uiState,
          payCodeSocketClientProvider = payCodeSocketClientProvider,
          navActions = navActions,
          jwxsActions = jwxsActions,
          cardActions = cardActions,
          ujingActions = ujingActions,
          chaoxingActions = chaoxingActions,
          parcelActions = parcelActions,
          overlayStateFlow = viewModel.uiState,
        )

        // Pre-permission rationale dialog shown BEFORE every runtime permission prompt
        PermissionRationaleDialog(
          request = pendingRationale?.request,
          onConfirm = {
            val flow = pendingRationale ?: return@PermissionRationaleDialog
            pendingRationale = null
            val perms = flow.request.requiredPermissions()
            if (perms.isEmpty()) {
              flow.onGranted()
            } else {
              activePermissionFlow = flow
              multiPermissionLauncher.launch(perms)
            }
          },
          onDismiss = {
            val flow = pendingRationale ?: return@PermissionRationaleDialog
            pendingRationale = null
            flow.onDenied()
          },
        )
      }
    }
  }

  override fun onResume() {
    super.onResume()
    viewModel.onAppForegroundResumed()
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    handleLaunchIntent(intent)
  }

  private fun handleLaunchIntent(intent: Intent?) {
    if (intent?.getBooleanExtra(EXTRA_OPEN_PAYCODE, false) == true) {
      viewModel.openPayCode()
      intent.removeExtra(EXTRA_OPEN_PAYCODE)
    }
  }

  private data class DeviceLocationFix(
    val latitude: Double,
    val longitude: Double,
    val resolvedAddress: String = "",
  )

  @SuppressLint("MissingPermission")
  private suspend fun fetchBestCurrentLocation(context: Context): DeviceLocationFix? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val cached = readBestLastKnownLocationObj(lm)
    val now = System.currentTimeMillis()
    var picked: Location? = if (
      cached != null &&
      now - cached.time in 0L..120_000L &&
      cached.accuracy in 0.1f..100f
    ) {
      cached
    } else {
      null
    }

    if (picked == null) {
      val preferredProviders = listOf(
        LocationManager.FUSED_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.GPS_PROVIDER,
      ).filter { provider ->
        runCatching { lm.allProviders.contains(provider) && lm.isProviderEnabled(provider) }.getOrDefault(false)
      }

      for (provider in preferredProviders) {
        val fresh = withTimeoutOrNull(4_500L) {
          suspendCancellableCoroutine<Location?> { cont ->
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            runCatching {
              lm.getCurrentLocation(provider, signal, context.mainExecutor) { location ->
                if (cont.isActive) cont.resume(location)
              }
            }.onFailure {
              if (cont.isActive) cont.resume(null)
            }
          }
        }
        if (fresh != null) {
          picked = fresh
          break
        }
      }
    }

    // Never silently submit stale cached fixes older than 5 minutes.
    if (picked == null && cached != null && now - cached.time in 0L..300_000L) {
      picked = cached
    }
    val finalLoc = picked ?: return null
    val resolvedAddress = reverseGeocodeBestEffort(context, finalLoc.latitude, finalLoc.longitude)
    return DeviceLocationFix(
      latitude = finalLoc.latitude,
      longitude = finalLoc.longitude,
      resolvedAddress = resolvedAddress,
    )
  }

  private suspend fun reverseGeocodeBestEffort(
    context: Context,
    latitude: Double,
    longitude: Double,
  ): String = withContext(Dispatchers.IO) {
    if (!Geocoder.isPresent()) return@withContext ""
    val geocoder = runCatching { Geocoder(context, Locale.CHINA) }.getOrNull() ?: return@withContext ""
    val address: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      withTimeoutOrNull(2_000L) {
        suspendCancellableCoroutine { cont ->
          runCatching {
            geocoder.getFromLocation(latitude, longitude, 1) { list ->
              if (cont.isActive) cont.resume(list.firstOrNull())
            }
          }.onFailure {
            if (cont.isActive) cont.resume(null)
          }
        }
      }
    } else {
      withTimeoutOrNull(2_000L) {
        @Suppress("DEPRECATION")
        runCatching { geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull() }.getOrNull()
      }
    }
    formatGeocoderAddress(address)
  }

  private fun formatGeocoderAddress(address: Address?): String {
    if (address == null) return ""
    val line = runCatching { address.getAddressLine(0)?.trim().orEmpty() }.getOrDefault("")
    if (line.isNotBlank()) return line.take(80)
    return listOfNotNull(
      address.adminArea?.takeIf(String::isNotBlank),
      address.locality?.takeIf(String::isNotBlank),
      address.subLocality?.takeIf(String::isNotBlank),
      address.thoroughfare?.takeIf(String::isNotBlank),
      address.featureName?.takeIf(String::isNotBlank),
    ).distinct().joinToString("").take(80)
  }

  @SuppressLint("MissingPermission")
  private fun readBestLastKnownLocationObj(lm: LocationManager): Location? {
    val providers = listOf(
      LocationManager.FUSED_PROVIDER,
      LocationManager.NETWORK_PROVIDER,
      LocationManager.GPS_PROVIDER,
      LocationManager.PASSIVE_PROVIDER,
    )
    return providers.mapNotNull { provider ->
      runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
    }.maxByOrNull { it.time }
  }

  companion object {
    const val EXTRA_OPEN_PAYCODE = "extra_open_paycode"
  }
}
