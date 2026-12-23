package com.togouni.app.ujing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.UjingHubTab
import com.togouni.connector.ujing.UjingRechargeItem
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingOrderRecord
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore
import com.togouni.core.model.UjingShowerUserStatus
import com.togouni.core.model.UjingStoreDeviceSlot
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingWashMode
import com.togouni.core.model.UjingWaterFixCode
import com.togouni.core.model.UjingWaterOrder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Immutable
data class UjingHubState(
  val isOpen: Boolean = false,
  val isAuthenticated: Boolean = false,
  val maskedPhone: String = "",
  val activeCategory: UjingServiceCategory = UjingServiceCategory.WASHER,
  val activeTab: UjingHubTab = UjingHubTab.WASHER,
  val loading: Boolean = false,
  val errorMessage: String? = null,
  val bleProgressMessage: String? = null,
  // Washer
  val nearStores: List<UjingStoreSummary> = emptyList(),
  val storesLoading: Boolean = false,
  val selectedStoreId: String = "",
  val selectedStoreName: String = "",
  val storeDevices: List<UjingStoreDeviceSlot> = emptyList(),
  val scannedWasher: UjingDevice? = null,
  val washModes: List<UjingWashMode> = emptyList(),
  val pendingOrderId: String? = null,
  // Water
  val waterFixCode: UjingWaterFixCode? = null,
  val waterOrders: List<UjingWaterOrder> = emptyList(),
  val scannedWaterCd: String = "",
  val scannedWaterModuleId: String = "",
  val scannedWaterLabel: String = "",
  // Shower
  val showerStores: List<UjingShowerStore> = emptyList(),
  val selectedShowerStoreId: String = "",
  val showerRealtime: UjingShowerStore? = null,
  val showerStatus: UjingShowerUserStatus? = null,
  val showerCode8: String = "",
  // Dryer
  val scannedDryer: UjingDryerScanInfo? = null,
  val pendingDryerOrderId: String? = null,
  val dryerDiagLoading: Boolean = false,
  val dryerDiagReport: String? = null,
  // Unified recent bills across all 4 sub-menus
  val recentOrdersByCategory: Map<UjingServiceCategory, List<UjingOrderRecord>> = emptyMap(),
  val ordersLoadingCategory: UjingServiceCategory? = null,
  // Recharge
  val rechargeDialogOpen: Boolean = false,
  val rechargeLoading: Boolean = false,
  val rechargeItems: List<UjingRechargeItem> = emptyList(),
  val rechargeError: String? = null,
  // Manual QR trigger from portrait scanner
  val manualQrRequestedNonce: Int = 0,
)

internal val UJING_CATEGORY_ORDER: List<UjingServiceCategory> = listOf(
  UjingServiceCategory.WASHER,
  UjingServiceCategory.WATER,
  UjingServiceCategory.SHOWER,
  UjingServiceCategory.DRYER,
)

internal val UJING_HUB_TAB_ORDER: List<UjingHubTab> = listOf(
  UjingHubTab.WASHER,
  UjingHubTab.WATER,
  UjingHubTab.SHOWER,
  UjingHubTab.DRYER,
  UjingHubTab.STATS,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UjingHubSheetContent(
  uiState: UjingHubState,
  balance: UjingBalance?,
  activeSession: UjingActiveSession?,
  savedDevices: List<UjingDevice>,
  trackedMachines: List<TrackedUjingMachine> = emptyList(),
  billHistory: List<UjingBillHistoryItem> = emptyList(),
  isSecondaryHost: Boolean = false,
  externalPagerState: PagerState? = null,
  bottomContentPadding: Dp = 0.dp,
  onSelectCategory: (UjingServiceCategory) -> Unit,
  onSelectTab: ((UjingHubTab) -> Unit)? = null,
  onToggleIdleWatch: (UjingDevice) -> Unit = {},
  onStopTracking: (String) -> Unit = {},
  onSyncBillArchive: () -> Unit = {},
  onProbeWatchesNow: () -> Unit = {},
  onSendCaptcha: (mobile: String) -> Unit,
  onLogin: (mobile: String, captcha: String) -> Unit,
  onLogout: () -> Unit,
  onRefreshCurrentTab: () -> Unit,
  onRequestCameraScan: () -> Unit,
  onManualQrSubmit: (String) -> Unit,
  onReconnectSavedWasher: (UjingDevice) -> Unit,
  onRefreshCategoryOrders: (UjingServiceCategory) -> Unit,
  onSearchStores: (keyword: String) -> Unit,
  onOpenStorePicker: () -> Unit = {},
  onSelectWasherStore: (UjingStoreSummary) -> Unit,
  onStartWasherPay: (UjingDevice, UjingWashMode, channel: String) -> Unit,
  onStartWasherBle: (UjingDevice, orderId: String) -> Unit,
  onStartWasherCloud: (orderId: String) -> Unit,
  onScheduleLaundryAlert: (UjingActiveSession) -> Unit,
  onClearActiveSession: () -> Unit,
  onCreateWaterOrder: (cd: String, moduleId: String) -> Unit,
  onSaveWaterFixCode: (String) -> Unit,
  onToggleWaterFixCode: (Boolean) -> Unit,
  onSelectShowerStore: (UjingShowerStore) -> Unit,
  onSaveShowerCode: (code6: String, isUpdate: Boolean) -> Unit,
  onActivateShower: (storeId: String, code8: String, hours: Int) -> Unit,
  onCancelShower: (storeId: String, code8: String) -> Unit,
  onSelectDryerSubDevice: (UjingDryerSubDevice) -> Unit,
  developerModeEnabled: Boolean = false,
  onDiagnoseDryerCabinet: (String) -> Unit = {},
  onDismissDryerDiagReport: () -> Unit = {},
  onStartDryerPay: (UjingDryerScanInfo, UjingDryerModel, channel: String) -> Unit,
  onStartDryerBle: (UjingDryerScanInfo, orderId: String) -> Unit,
  onClearPendingOrder: (UjingServiceCategory) -> Unit = {},
  onTogglePinDevice: (String) -> Unit,
  onRenameDevice: (deviceId: String, alias: String) -> Unit,
  onDeleteDevice: (deviceId: String) -> Unit,
  onOpenRecharge: () -> Unit,
  onDismissRecharge: () -> Unit,
  onSubmitRecharge: (UjingRechargeItem) -> Unit,
  onOpenOfficialUjing: (qrCode: String?) -> Unit,
) {
  var mobile by rememberSaveable { mutableStateOf("") }
  var captcha by rememberSaveable { mutableStateOf("") }
  var cooldownSec by rememberSaveable { mutableIntStateOf(0) }
  var manualQr by rememberSaveable { mutableStateOf("") }
  var showManualQrInput by rememberSaveable { mutableStateOf(false) }
  var renamingDevice by remember { mutableStateOf<Pair<String, String>?>(null) }
  var renameDraft by remember { mutableStateOf("") }
  var pendingConfirmAction by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
  var selectedRechargeItemId by remember(uiState.rechargeItems) {
    mutableStateOf(uiState.rechargeItems.firstOrNull()?.itemId.orEmpty())
  }

  LaunchedEffect(uiState.manualQrRequestedNonce) {
    if (uiState.manualQrRequestedNonce > 0) {
      showManualQrInput = true
    }
  }

  LaunchedEffect(cooldownSec) {
    if (cooldownSec > 0) {
      delay(1_000L)
      cooldownSec--
    }
  }

  val view = LocalView.current
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp)
      .padding(bottom = if (isSecondaryHost) 0.dp else 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (!isSecondaryHost) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Rounded.LocalLaundryService,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
          Spacer(modifier = Modifier.width(10.dp))
          Column {
            Text("U 净校园生活", style = MaterialTheme.typography.titleLarge)
            Text(
              text = if (uiState.isAuthenticated) {
                uiState.maskedPhone.ifBlank { "已登录 · 洗烘 · 饮水 · 洗浴 · 吹风" }
              } else {
                "洗衣房雷达 · 饮水 · 洗浴 · 吹风"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        if (uiState.isAuthenticated) {
          IconButton(onClick = onRefreshCurrentTab, enabled = !uiState.loading) {
            if (uiState.loading) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Rounded.Refresh, contentDescription = "刷新 U 净")
            }
          }
          IconButton(
            onClick = {
              pendingConfirmAction = Triple(
                "确认退出 U 净",
                "退出后将清除本机 U 净登录状态，下次使用需重新验证手机号，确定退出吗？",
              ) { onLogout() }
            },
            enabled = !uiState.loading,
          ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "退出 U 净")
          }
        }
      }
    }

    if (!uiState.errorMessage.isNullOrBlank()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = uiState.errorMessage,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
      }
    }

    if (!uiState.bleProgressMessage.isNullOrBlank()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = uiState.bleProgressMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }
    }

    if (!uiState.isAuthenticated) {
      UjingAuthLoginForm(
        mobile = mobile,
        onMobileChange = { mobile = it },
        captcha = captcha,
        onCaptchaChange = { captcha = it },
        cooldownSec = cooldownSec,
        loading = uiState.loading,
        bottomContentPadding = bottomContentPadding,
        onSendCaptcha = {
          cooldownSec = 60
          onSendCaptcha(mobile)
        },
        onLogin = { onLogin(mobile, captcha) },
        onOpenOfficialUjing = { onOpenOfficialUjing(null) },
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f),
      )
    } else {
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Rounded.AccountBalanceWallet,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                }
              }
              Text(
                text = "小票余额 · 洗烘/饮水/洗浴通用",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = when {
                balance != null -> balance.totalBalance.formatYuan()
                uiState.loading -> "同步中…"
                else -> "--"
              },
              style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (balance != null && balance.giftBalanceFen > 0L) {
              Spacer(modifier = Modifier.height(2.dp))
              Text(
                text = "充值 ${MoneyFen(balance.rechargeBalanceFen).formatYuan()} · 赠送 ${MoneyFen(balance.giftBalanceFen).formatYuan()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(modifier = Modifier.width(10.dp))
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onOpenRecharge()
            },
            enabled = !uiState.loading && !uiState.rechargeLoading,
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
          ) {
            Text("充值", fontWeight = FontWeight.SemiBold)
          }
        }
      }

      if (activeSession != null) {
        val remain = activeSession.remainingMinutesAt(System.currentTimeMillis())
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f),
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .height(IntrinsicSize.Min)
              .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "${activeSession.deviceLabel} · ${activeSession.modeName}",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = if (remain > 0) "预计还剩 $remain 分钟完成" else "已到预计完成时间，请及时取走",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            IconButton(onClick = { onScheduleLaundryAlert(activeSession) }) {
              Icon(Icons.Rounded.NotificationsActive, contentDescription = "开启完成提醒")
            }
            TextButton(onClick = onClearActiveSession) {
              Text("结束")
            }
          }
        }
      }

      val activeTabIndex = UJING_HUB_TAB_ORDER.indexOf(uiState.activeTab).coerceAtLeast(0)
      val internalPagerState = rememberPagerState(
        initialPage = activeTabIndex,
        pageCount = { UJING_HUB_TAB_ORDER.size },
      )
      val categoryPagerState = externalPagerState ?: internalPagerState
      val pagerScope = rememberCoroutineScope()
      var catScrollJob by remember { mutableStateOf<Job?>(null) }
      var lastSyncedTab by remember { mutableStateOf(uiState.activeTab) }
      val visualTabIndex by remember(categoryPagerState) {
        derivedStateOf { categoryPagerState.targetPage.coerceIn(0, UJING_HUB_TAB_ORDER.lastIndex) }
      }

      fun dispatchTabSelected(tab: UjingHubTab) {
        if (onSelectTab != null) {
          onSelectTab(tab)
        } else {
          tab.serviceCategory?.let(onSelectCategory)
        }
      }

      fun navigateToTab(tab: UjingHubTab) {
        val target = UJING_HUB_TAB_ORDER.indexOf(tab)
        if (target < 0) return
        lastSyncedTab = tab
        if (uiState.activeTab != tab) dispatchTabSelected(tab)
        catScrollJob?.cancel()
        catScrollJob = pagerScope.launch {
          categoryPagerState.animateScrollToPage(target, animationSpec = tween(200, easing = FastOutSlowInEasing))
        }
      }

      LaunchedEffect(categoryPagerState) {
        snapshotFlow { categoryPagerState.isScrollInProgress to categoryPagerState.currentPage }
          .distinctUntilChanged()
          .collect { (scrolling, page) ->
            if (!scrolling) {
              val settled = UJING_HUB_TAB_ORDER.getOrNull(page) ?: return@collect
              if (settled != lastSyncedTab) {
                lastSyncedTab = settled
                if (uiState.activeTab != settled) dispatchTabSelected(settled)
              }
            }
          }
      }

      LaunchedEffect(uiState.activeTab) {
        if (uiState.activeTab != lastSyncedTab) {
          navigateToTab(uiState.activeTab)
        }
      }

      if (!isSecondaryHost) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          val tabs = listOf(
            UjingHubTab.WASHER to Icons.Rounded.LocalLaundryService,
            UjingHubTab.WATER to Icons.Rounded.WaterDrop,
            UjingHubTab.SHOWER to Icons.Rounded.Shower,
            UjingHubTab.DRYER to Icons.Rounded.Air,
            UjingHubTab.STATS to Icons.Rounded.BarChart,
          )
          tabs.forEachIndexed { idx, (tab, icon) ->
            FilterChip(
              selected = visualTabIndex == idx,
              onClick = { navigateToTab(tab) },
              label = { Text(tab.label) },
              leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
          }
        }
      }

      val visualTab = UJING_HUB_TAB_ORDER[visualTabIndex]
      AnimatedVisibility(
        visible = visualTab != UjingHubTab.SHOWER && visualTab != UjingHubTab.STATS,
        enter = TguMotion.expandableEnter(),
        exit = TguMotion.expandableExit(),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Button(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onRequestCameraScan()
              },
              shape = RoundedCornerShape(16.dp),
              contentPadding = PaddingValues(vertical = 12.dp),
              modifier = Modifier.weight(1.35f),
            ) {
              Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = when (visualTab) {
                  UjingHubTab.WATER -> "扫饮水机码"
                  UjingHubTab.DRYER -> "扫吹风机码"
                  else -> "扫洗衣机码"
                },
                fontWeight = FontWeight.SemiBold,
              )
            }
            FilledTonalButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                showManualQrInput = !showManualQrInput
              },
              shape = RoundedCornerShape(16.dp),
              contentPadding = PaddingValues(vertical = 12.dp),
              modifier = Modifier.weight(1f),
            ) {
              Text(if (showManualQrInput) "收起" else "输设备码", fontWeight = FontWeight.SemiBold)
            }
          }
          AnimatedVisibility(
            visible = showManualQrInput,
            enter = TguMotion.expandableEnter(),
            exit = TguMotion.expandableExit(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              OutlinedTextField(
                value = manualQr,
                onValueChange = { manualQr = it },
                placeholder = { Text("粘贴 U 净二维码链接或设备码") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
              )
              FilledTonalButton(
                onClick = {
                  if (manualQr.isNotBlank()) {
                    onManualQrSubmit(manualQr.trim())
                    manualQr = ""
                    showManualQrInput = false
                  }
                },
                enabled = manualQr.isNotBlank() && !uiState.loading,
                shape = RoundedCornerShape(14.dp),
              ) {
                Text("识别")
              }
            }
          }
        }
      }

      HorizontalPager(
        state = categoryPagerState,
        beyondViewportPageCount = 0,
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f),
      ) { page ->
        val animatedTab = UJING_HUB_TAB_ORDER[page]
        Column(
          modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          when (animatedTab) {
            UjingHubTab.WASHER -> UjingWasherPageContent(
              uiState = uiState,
              savedDevices = savedDevices,
              trackedMachines = trackedMachines,
              onToggleIdleWatch = onToggleIdleWatch,
              onReconnectSavedWasher = onReconnectSavedWasher,
              onRefreshCategoryOrders = onRefreshCategoryOrders,
              onSearchStores = onSearchStores,
              onOpenStorePicker = onOpenStorePicker,
              onSelectWasherStore = onSelectWasherStore,
              onStartWasherPay = onStartWasherPay,
              onStartWasherBle = onStartWasherBle,
              onStartWasherCloud = onStartWasherCloud,
              onClearPendingOrder = onClearPendingOrder,
              onTogglePinDevice = onTogglePinDevice,
              onRequestRename = { id, label ->
                renameDraft = label
                renamingDevice = id to label
              },
              onRequestConfirm = { title, message, action ->
                pendingConfirmAction = Triple(title, message, action)
              },
              onDeleteDevice = onDeleteDevice,
            )
            UjingHubTab.WATER -> UjingWaterPageContent(
              uiState = uiState,
              savedDevices = savedDevices,
              onManualQrSubmit = onManualQrSubmit,
              onRefreshCategoryOrders = onRefreshCategoryOrders,
              onCreateWaterOrder = onCreateWaterOrder,
              onSaveWaterFixCode = onSaveWaterFixCode,
              onToggleWaterFixCode = onToggleWaterFixCode,
              onTogglePinDevice = onTogglePinDevice,
              onRequestRename = { id, label ->
                renameDraft = label
                renamingDevice = id to label
              },
              onRequestConfirm = { title, message, action ->
                pendingConfirmAction = Triple(title, message, action)
              },
              onDeleteDevice = onDeleteDevice,
            )
            UjingHubTab.SHOWER -> UjingShowerPageContent(
              uiState = uiState,
              onSelectShowerStore = onSelectShowerStore,
              onSaveShowerCode = onSaveShowerCode,
              onActivateShower = onActivateShower,
              onCancelShower = onCancelShower,
              onRefreshCategoryOrders = onRefreshCategoryOrders,
              onRequestConfirm = { title, message, action ->
                pendingConfirmAction = Triple(title, message, action)
              },
            )
            UjingHubTab.DRYER -> UjingDryerPageContent(
              uiState = uiState,
              savedDevices = savedDevices,
              developerModeEnabled = developerModeEnabled,
              onManualQrSubmit = onManualQrSubmit,
              onSelectDryerSubDevice = onSelectDryerSubDevice,
              onDiagnoseDryerCabinet = onDiagnoseDryerCabinet,
              onDismissDryerDiagReport = onDismissDryerDiagReport,
              onStartDryerPay = onStartDryerPay,
              onStartDryerBle = onStartDryerBle,
              onClearPendingOrder = onClearPendingOrder,
              onRefreshCategoryOrders = onRefreshCategoryOrders,
              onTogglePinDevice = onTogglePinDevice,
              onRequestRename = { id, label ->
                renameDraft = label
                renamingDevice = id to label
              },
              onRequestConfirm = { title, message, action ->
                pendingConfirmAction = Triple(title, message, action)
              },
              onDeleteDevice = onDeleteDevice,
            )
            UjingHubTab.STATS -> UjingStatsAndTrackingPageContent(
              activeSession = activeSession,
              trackedMachines = trackedMachines,
              billHistory = billHistory,
              loading = uiState.loading,
              onStopTracking = onStopTracking,
              onClearActiveSession = onClearActiveSession,
              onScheduleLaundryAlert = onScheduleLaundryAlert,
              onProbeWatchesNow = onProbeWatchesNow,
              onSyncBillArchive = onSyncBillArchive,
            )
          }
          if (bottomContentPadding > 0.dp) {
            Spacer(modifier = Modifier.height(bottomContentPadding))
          }
        }
      }

      if (!isSecondaryHost) {
        OutlinedButton(
          onClick = { onOpenOfficialUjing(uiState.scannedWasher?.qrCode) },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("打开官方 U 净 App / 小程序")
        }
      }
    }
  }

  UjingDialogsHost(
    uiState = uiState,
    balance = balance,
    pendingConfirmAction = pendingConfirmAction,
    onDismissConfirm = { pendingConfirmAction = null },
    renamingDevice = renamingDevice,
    renameDraft = renameDraft,
    onRenameDraftChange = { renameDraft = it },
    onDismissRename = { renamingDevice = null },
    onConfirmRename = { devId, trimmed ->
      onRenameDevice(devId, trimmed)
      renamingDevice = null
    },
    selectedRechargeItemId = selectedRechargeItemId,
    onSelectRechargeItem = { selectedRechargeItemId = it },
    onOpenRecharge = onOpenRecharge,
    onDismissRecharge = onDismissRecharge,
    onSubmitRecharge = onSubmitRecharge,
  )
}
