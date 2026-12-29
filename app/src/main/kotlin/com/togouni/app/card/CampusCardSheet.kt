package com.togouni.app.card

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ElectricityPayFlowState
import com.togouni.app.hub.ElectricityPickerState
import com.togouni.app.hub.WxyktMonthlyHistoryState
import com.togouni.connector.wxykt.ElectricityLevelDef
import com.togouni.connector.wxykt.ElectricityOption
import com.togouni.connector.wxykt.WxyktClient
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiSecondaryTabHost
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.WalletSnapshot
import com.togouni.core.model.stripCampusName
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme
import java.time.YearMonth

@Composable
fun CampusCardSheetContent(
  initialAccount: String,
  initialSection: Int = 0,
  selectedSection: Int? = null,
  onSectionChanged: (Int) -> Unit = {},
  isSecondaryHost: Boolean = false,
  forceShowLoginOverride: Boolean? = null,
  onForceShowLoginChange: ((Boolean) -> Unit)? = null,
  bottomContentPadding: Dp = 24.dp,
  isAuthenticated: Boolean,
  wallet: WalletSnapshot?,
  transactions: List<CardTransaction>,
  monthlyStats: TurnoverStats?,
  monthlyHistory: WxyktMonthlyHistoryState = WxyktMonthlyHistoryState(),
  savedElectricity: SavedElectricityState?,
  electricitySnapshots: List<ElectricityDailySnapshot> = emptyList(),
  electricityPicker: ElectricityPickerState,
  electricityPayFlow: ElectricityPayFlowState = ElectricityPayFlowState(),
  isBiometricCardPinEnabled: Boolean = false,
  isLoading: Boolean,
  errorMessage: String?,
  onLogin: (studentId: String, password: String) -> Unit,
  onRefresh: () -> Unit,
  onLoadMonthlyHistory: (YearMonth) -> Unit = {},
  onClearMonthlyHistory: () -> Unit = {},
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onStartElectricityPicker: () -> Unit,
  onCancelElectricityPicker: () -> Unit,
  onSelectElectricityOption: (ElectricityLevelDef, ElectricityOption) -> Unit,
  onSubmitElectricityManualInput: (ElectricityLevelDef, String) -> Unit,
  onRewindElectricityLevel: (Int) -> Unit,
  onRefreshElectricity: () -> Unit,
  onRechargeElectricity: (amountYuan: String) -> Unit,
  onStartQuickAlipayBridge: () -> Unit = {},
  onStartDirectCardElectricityPay: (amountYuan: String) -> Unit = {},
  onCheckAlipayBridgeArrival: () -> Unit = {},
  onUpdateReadyPayAmount: (amountYuan: String) -> Unit = {},
  onConsumeBiometricPromptPending: () -> Unit = {},
  onSubmitBiometricElectricityPay: () -> Unit = {},
  onReportBiometricElectricityPayError: (String) -> Unit = {},
  onDisableBiometricCardPin: () -> Unit = {},
  onSubmitNativeElectricityPin: (cardPin: String, enableBiometricOnSuccess: Boolean) -> Unit = { _, _ -> },
  onCancelElectricityPayFlow: () -> Unit = {},
  onOpenAlipayCardRecharge: () -> Unit = {},
  isElectricityRechargePreparing: Boolean = false,
  isElectricityDiagRunning: Boolean = false,
  electricityDiagReport: String? = null,
  developerModeEnabled: Boolean = false,
  onDiagnoseElectricityCardPay: () -> Unit = {},
  onDismissElectricityDiagReport: () -> Unit = {},
  onOpenWeChatElectricity: () -> Unit,
  onOpenWebPortal: (title: String, routePath: String) -> Unit,
) {
  val view = LocalView.current
  var studentId by remember(initialAccount) { mutableStateOf(initialAccount) }
  var password by remember { mutableStateOf("") }
  var localForceShowLogin by remember { mutableStateOf(false) }
  val forceShowLogin = forceShowLoginOverride ?: localForceShowLogin
  fun updateForceShowLogin(next: Boolean) {
    if (onForceShowLoginChange != null) onForceShowLoginChange(next) else localForceShowLogin = next
  }
  var awaitingLoginResult by remember { mutableStateOf(false) }
  val internalPagerState = rememberPagerState(
    initialPage = initialSection.coerceIn(0, 2),
    pageCount = { 3 },
  )
  val pagerScope = rememberCoroutineScope()
  var sectionScrollJob by remember { mutableStateOf<Job?>(null) }
  val latestOnSectionChanged by rememberUpdatedState(onSectionChanged)
  val activeCardSection = if (isSecondaryHost) {
    (selectedSection ?: initialSection).coerceIn(0, 2)
  } else {
    internalPagerState.targetPage
  }

  fun switchCardSection(idx: Int) {
    val target = idx.coerceIn(0, 2)
    latestOnSectionChanged(target)
    if (!isSecondaryHost) {
      sectionScrollJob?.cancel()
      sectionScrollJob = pagerScope.launch {
        internalPagerState.animateScrollToPage(target, animationSpec = TguMochiMotion.pagerScroll)
      }
    }
  }

  if (!isSecondaryHost) {
    LaunchedEffect(internalPagerState) {
      snapshotFlow { internalPagerState.isScrollInProgress to internalPagerState.currentPage }
        .distinctUntilChanged()
        .collect { (scrolling, page) ->
          if (!scrolling) {
            latestOnSectionChanged(page)
          }
        }
    }
  }

  LaunchedEffect(isLoading, isAuthenticated, errorMessage) {
    if (awaitingLoginResult && !isLoading) {
      awaitingLoginResult = false
      if (isAuthenticated && errorMessage.isNullOrBlank()) {
        updateForceShowLogin(false)
        password = ""
      }
    }
  }

  val horizontalPad = if (isSecondaryHost) 16.dp else 0.dp
  if (!isAuthenticated || forceShowLogin) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
        start = horizontalPad,
        end = horizontalPad,
        top = if (isSecondaryHost) 12.dp else 0.dp,
        bottom = bottomContentPadding,
      ),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      flingBehavior = MochiScrollDefaults.flingBehavior(),
    ) {
      if (!isSecondaryHost && isAuthenticated) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            MochiIconButton(
              onClick = onRefresh,
              enabled = !isLoading,
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Tonal,
            ) {
              TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新一卡通", size = 18.dp)
            }
            Spacer(modifier = Modifier.width(6.dp))
            MochiButton(
              onClick = { updateForceShowLogin(!forceShowLogin) },
              style = MochiButtonStyle.Tonal,
            ) {
              Text(if (forceShowLogin) "返回" else "切换账号")
            }
          }
        }
      }

      item {
        TguMochiListCard(showDividers = false) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = "绑定校园一卡通（免频繁重登）",
              style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MochiTheme.colorScheme.onSurface,
            )
            Text(
              text = "安全提示：校园一卡通登录采用非加密校园网通道，建议避开陌生公共 Wi-Fi；若密码含 ()= 等特殊符号，可能无法通过官方校验。",
              style = MochiTheme.textStyles.bodySmall,
              color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            MochiTextField(
              value = studentId,
              onValueChange = { studentId = it },
              placeholder = "学号",
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.fillMaxWidth(),
            )
            MochiTextField(
              value = password,
              onValueChange = { password = it },
              placeholder = "一卡通 / 统一认证密码",
              singleLine = true,
              secure = true,
              modifier = Modifier.fillMaxWidth(),
            )
            if (!errorMessage.isNullOrBlank()) {
              Text(
                text = errorMessage,
                color = MochiTheme.colorScheme.error,
                style = MochiTheme.textStyles.bodySmall,
              )
            }
            Spacer(modifier = Modifier.height(2.dp))
            MochiButton(
              onClick = {
                awaitingLoginResult = true
                onLogin(studentId, password)
              },
              enabled = !isLoading && studentId.isNotBlank() && password.isNotBlank(),
              modifier = Modifier.fillMaxWidth(),
            ) {
              if (isLoading) {
                MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("正在登录…")
              } else {
                Text("登录并同步余额与付款码")
              }
            }
          }
        }
      }
    }
  } else {
    Column(modifier = Modifier.fillMaxSize()) {
      if (!isSecondaryHost) {
        val sectionLabels = remember(transactions.size) {
          persistentListOf(
            "宿舍电费",
            if (transactions.isNotEmpty()) "流水 ${transactions.size}" else "消费流水",
            "更多业务",
          )
        }
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isSecondaryHost) 16.dp else 0.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            MochiIconButton(
              onClick = onRefresh,
              enabled = !isLoading,
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Tonal,
            ) {
              TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新一卡通", size = 18.dp)
            }
            Spacer(modifier = Modifier.width(6.dp))
            MochiButton(
              onClick = { updateForceShowLogin(!forceShowLogin) },
              style = MochiButtonStyle.Tonal,
            ) {
              Text("切换账号")
            }
          }
          MochiSegmentedControl(
            selectedIndex = activeCardSection.coerceIn(0, 2),
            onSelect = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              switchCardSection(it)
            },
            items = sectionLabels,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        Spacer(modifier = Modifier.height(8.dp))
      }

      val sectionBody: @Composable (Int) -> Unit = { section ->
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(
            start = horizontalPad,
            end = horizontalPad,
            top = if (isSecondaryHost) 12.dp else 4.dp,
            bottom = bottomContentPadding,
          ),
          verticalArrangement = Arrangement.spacedBy(14.dp),
          flingBehavior = MochiScrollDefaults.flingBehavior(),
        ) {
          item(key = "campus_card_hero_wallet") {
            CampusCardHeroWalletCard(
              wallet = wallet,
              monthlyStats = monthlyStats,
              onOpenPayCode = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onOpenPayCode()
              },
              onOpenAuthCode = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onOpenAuthCode()
              },
            )
          }

          if (!errorMessage.isNullOrBlank()) {
            item(key = "campus_card_error") {
              MochiSurface(
                shape = MochiRoundedRectangle(14.dp),
                color = MochiTheme.colorScheme.errorContainer,
                contentColor = MochiTheme.colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = errorMessage,
                  color = MochiTheme.colorScheme.onErrorContainer,
                  style = MochiTheme.textStyles.bodySmall,
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                )
              }
            }
          }

          item(key = "campus_card_section_$section") {
            when (section) {
              0 -> DormElectricityCard(
                wallet = wallet,
                savedElectricity = savedElectricity,
                electricitySnapshots = electricitySnapshots,
                picker = electricityPicker,
                payFlow = electricityPayFlow,
                isBiometricCardPinEnabled = isBiometricCardPinEnabled,
                onStartPicker = onStartElectricityPicker,
                onCancelPicker = onCancelElectricityPicker,
                onSelectOption = onSelectElectricityOption,
                onSubmitManualInput = onSubmitElectricityManualInput,
                onRewindLevel = onRewindElectricityLevel,
                onRefreshSaved = onRefreshElectricity,
                onRechargeElectricity = onRechargeElectricity,
                onStartQuickAlipayBridge = onStartQuickAlipayBridge,
                onStartDirectCardPay = onStartDirectCardElectricityPay,
                onCheckAlipayBridgeArrival = onCheckAlipayBridgeArrival,
                onUpdateReadyPayAmount = onUpdateReadyPayAmount,
                onConsumeBiometricPromptPending = onConsumeBiometricPromptPending,
                onSubmitBiometricPay = onSubmitBiometricElectricityPay,
                onReportBiometricError = onReportBiometricElectricityPayError,
                onDisableBiometricCardPin = onDisableBiometricCardPin,
                onSubmitNativePin = onSubmitNativeElectricityPin,
                onCancelPayFlow = onCancelElectricityPayFlow,
                onOpenAlipayCardRecharge = onOpenAlipayCardRecharge,
                isRechargePreparing = isElectricityRechargePreparing,
                isDiagRunning = isElectricityDiagRunning,
                diagReport = electricityDiagReport,
                developerModeEnabled = developerModeEnabled,
                onDiagnoseCardPay = onDiagnoseElectricityCardPay,
                onDismissDiagReport = onDismissElectricityDiagReport,
                onOpenWebCharge = {
                  onOpenWebPortal("宿舍电费查缴", WxyktClient.DEFAULT_ELECTRICITY_PORTAL_PATH)
                },
                onOpenWeChat = onOpenWeChatElectricity,
              )
              1 -> CampusCardTurnoverAndStatsSection(
                transactions = transactions,
                monthlyStats = monthlyStats,
                monthlyHistory = monthlyHistory,
                onLoadMonthlyHistory = onLoadMonthlyHistory,
                onClearMonthlyHistory = onClearMonthlyHistory,
              )
              else -> CampusCardMoreServicesSection(
                onOpenAlipayCardRecharge = onOpenAlipayCardRecharge,
                onOpenWebPortal = onOpenWebPortal,
              )
            }
          }
        }
      }

      if (isSecondaryHost) {
        TguMochiSecondaryTabHost(
          selectedIndex = activeCardSection,
          pageCount = 3,
          onSelectPage = latestOnSectionChanged,
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          content = sectionBody,
        )
      } else {
        HorizontalPager(
          state = internalPagerState,
          beyondViewportPageCount = 1,
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          pageContent = { section -> sectionBody(section) },
        )
      }
    }
  }
}

@Composable
private fun CampusCardHeroWalletCard(
  wallet: WalletSnapshot?,
  monthlyStats: TurnoverStats?,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
) {
  val subAccounts = wallet?.let {
    "卡内 ${it.cardBalance.formatYuan()} · 过渡 ${it.unsettleAmount.formatYuan()} · 电子 ${it.eAccountBalance.formatYuan()}"
  } ?: "点击右上角刷新同步余额"
  val monthlyMeta = monthlyStats?.let { "本月累计支出 ${it.expenses.formatYuan()}" }

  TguMochiHeroStage(
    eyebrow = wallet?.cardName ?: "学生卡",
    eyebrowTone = TguMochiTone.NEUTRAL,
    headline = wallet?.totalAssets?.formatYuan() ?: "¥ --.--",
    subtitle = subAccounts,
    meta = monthlyMeta,
    actions = {
      MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
        MochiButton(
          onClick = onOpenPayCode,
          modifier = Modifier.weight(1f),
        ) {
          Text(
            text = "极速付款码",
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
          )
        }
        MochiButton(
          onClick = onOpenAuthCode,
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.weight(1f),
        ) {
          Text(
            text = "校园身份码",
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    },
  )
}

internal fun cleanCampusPrefix(raw: String): String =
  stripCampusName(raw).ifBlank { raw.trim() }
