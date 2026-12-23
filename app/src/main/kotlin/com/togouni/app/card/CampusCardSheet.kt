package com.togouni.app.card

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.app.hub.ElectricityPayFlowState
import com.togouni.app.hub.ElectricityPickerState
import com.togouni.app.hub.WxyktMonthlyHistoryState
import com.togouni.connector.wxykt.ElectricityLevelDef
import com.togouni.connector.wxykt.ElectricityOption
import com.togouni.connector.wxykt.WxyktClient
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.WalletSnapshot
import com.togouni.core.model.stripCampusName
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.YearMonth

@Composable
fun CampusCardSheetContent(
  initialAccount: String,
  initialSection: Int = 0,
  onSectionChanged: (Int) -> Unit = {},
  isSecondaryHost: Boolean = false,
  externalPagerState: PagerState? = null,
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
  val tier = LocalTguPerformanceTier.current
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
  ) // 0 = 宿舍电费, 1 = 消费流水, 2 = 更多业务
  val sectionPagerState = externalPagerState ?: internalPagerState
  val pagerScope = rememberCoroutineScope()
  var sectionScrollJob by remember { mutableStateOf<Job?>(null) }
  val latestOnSectionChanged by rememberUpdatedState(onSectionChanged)
  val activeCardSection = sectionPagerState.targetPage
  fun switchCardSection(idx: Int) {
    val target = idx.coerceIn(0, 2)
    latestOnSectionChanged(target)
    sectionScrollJob?.cancel()
    sectionScrollJob = pagerScope.launch {
      sectionPagerState.animateScrollToPage(target, animationSpec = tween(200, easing = FastOutSlowInEasing))
    }
  }
  LaunchedEffect(sectionPagerState) {
    snapshotFlow { sectionPagerState.isScrollInProgress to sectionPagerState.currentPage }
      .distinctUntilChanged()
      .collect { (scrolling, page) ->
        if (!scrolling) {
          latestOnSectionChanged(page)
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

  if (!isAuthenticated || forceShowLogin) {
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 16.dp),
      contentPadding = PaddingValues(top = if (isSecondaryHost) 8.dp else 0.dp, bottom = bottomContentPadding),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      if (!isSecondaryHost) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(text = "校园一卡通", style = MaterialTheme.typography.titleLarge)
            if (isAuthenticated) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onRefresh, enabled = !isLoading) {
                  Icon(Icons.Rounded.Refresh, contentDescription = "刷新一卡通")
                }
                OutlinedButton(onClick = { updateForceShowLogin(!forceShowLogin) }) {
                  Text(if (forceShowLogin) "返回" else "切换账号")
                }
              }
            }
          }
        }
      }

      item {
        TguBentoCard {
          Text(text = "绑定校园一卡通（免频繁重登）", style = MaterialTheme.typography.titleMedium)
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "安全提示：校园一卡通登录采用非加密校园网通道，建议避开陌生公共 Wi-Fi；若密码含 ()= 等特殊符号，可能无法通过官方校验。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(10.dp))
          OutlinedTextField(
            value = studentId,
            onValueChange = { studentId = it },
            label = { Text("学号") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
          )
          Spacer(modifier = Modifier.height(8.dp))
          OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("一卡通/统一认证密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
          )
          if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
          }
          Spacer(modifier = Modifier.height(12.dp))
          Button(
            onClick = {
              awaitingLoginResult = true
              onLogin(studentId, password)
            },
            enabled = !isLoading && studentId.isNotBlank() && password.isNotBlank(),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp),
          ) {
            if (isLoading) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
              Text("正在登录…")
            } else {
              Text("登录并同步余额与付款码")
            }
          }
        }
      }
    }
  } else {
    Column(modifier = Modifier.fillMaxSize()) {
      if (!isSecondaryHost) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(text = "校园一卡通", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(onClick = onRefresh, enabled = !isLoading) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新一卡通")
              }
              OutlinedButton(onClick = { updateForceShowLogin(!forceShowLogin) }) {
                Text("切换账号")
              }
            }
          }
          CampusCardSectionSegmentedBar(
            activeSection = activeCardSection,
            txCount = transactions.size,
            tier = tier,
            onSelectSection = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              switchCardSection(it)
            },
          )
        }
        Spacer(modifier = Modifier.height(8.dp))
      }

      // Top-level HorizontalPager with per-page independent LazyColumn prevents
      // height collapse and scroll-offset snap flashes when switching between tall and short tabs.
      HorizontalPager(
        state = sectionPagerState,
        beyondViewportPageCount = 0,
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f),
      ) { section ->
        LazyColumn(
          modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
          contentPadding = PaddingValues(
            top = if (isSecondaryHost) 8.dp else 4.dp,
            bottom = bottomContentPadding,
          ),
          verticalArrangement = Arrangement.spacedBy(14.dp),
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
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = errorMessage,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
  TguBentoCard(
    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.52f),
    contentPadding = 18.dp,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
          contentColor = MaterialTheme.colorScheme.secondary,
          modifier = Modifier.size(30.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.CreditCard,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          }
        }
        Text(
          text = wallet?.cardName ?: "学生卡",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.secondary,
        )
      }
      if (monthlyStats != null) {
        TguStatusPill(
          label = "本月支出 ${monthlyStats.expenses.formatYuan()}",
          dotColor = MaterialTheme.colorScheme.secondary,
        )
      }
    }
    Spacer(modifier = Modifier.height(10.dp))
    Text(
      text = wallet?.totalAssets?.formatYuan() ?: "¥ --.--",
      style = MaterialTheme.typography.displayMedium.copy(
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-1).sp,
      ),
      color = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    Spacer(modifier = Modifier.height(10.dp))
    if (wallet != null) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        WalletSubAccountChip("卡内", wallet.cardBalance.formatYuan(), Modifier.weight(1f))
        WalletSubAccountChip("过渡", wallet.unsettleAmount.formatYuan(), Modifier.weight(1f))
        WalletSubAccountChip("电子", wallet.eAccountBalance.formatYuan(), Modifier.weight(1f))
      }
    } else {
      Text(
        text = "点击右上角刷新同步余额",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
      )
    }
    Spacer(modifier = Modifier.height(14.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Button(
        onClick = onOpenPayCode,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        modifier = Modifier.weight(1f),
      ) {
        Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = "极速付款码",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          maxLines = 1,
          softWrap = false,
        )
      }
      FilledTonalButton(
        onClick = onOpenAuthCode,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        modifier = Modifier.weight(1f),
      ) {
        Icon(Icons.Rounded.Badge, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = "校园身份码",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          maxLines = 1,
          softWrap = false,
        )
      }
    }
  }
}

@Composable
private fun WalletSubAccountChip(
  label: String,
  amount: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
      Spacer(modifier = Modifier.height(1.dp))
      Text(
        text = amount,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun CampusCardSectionSegmentedBar(
  activeSection: Int,
  txCount: Int,
  tier: VisualPerformanceTier,
  onSelectSection: (Int) -> Unit,
) {
  val sliderPos = animateFloatAsState(
    targetValue = activeSection.coerceIn(0, 2).toFloat(),
    animationSpec = if (tier == VisualPerformanceTier.LITE) {
      tween(0)
    } else {
      tween(200, easing = FastOutSlowInEasing)
    },
    label = "card_section_slider",
  )
  val activeBg = MaterialTheme.colorScheme.primaryContainer
  val activeFg = MaterialTheme.colorScheme.onPrimaryContainer
  val inactiveFg = MaterialTheme.colorScheme.onSurfaceVariant
  val tabs = listOf(
    Triple(0, "宿舍电费", Icons.Rounded.Bolt),
    Triple(1, if (txCount > 0) "流水 $txCount" else "消费流水", Icons.AutoMirrored.Rounded.ReceiptLong),
    Triple(2, "更多业务", Icons.Rounded.CreditCard),
  )

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(4.dp)
        .drawBehind {
          val segW = size.width / 3f
          val left = segW * sliderPos.value
          val radius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
          drawRoundRect(
            color = activeBg,
            topLeft = Offset(left, 0f),
            size = Size(segW, size.height),
            cornerRadius = radius,
          )
        },
      verticalAlignment = Alignment.CenterVertically,
    ) {
      tabs.forEach { (idx, label, icon) ->
        val selected = activeSection == idx
        val fg = if (selected) activeFg else inactiveFg
        Row(
          modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(16.dp))
            .clickable {
              if (!selected) onSelectSection(idx)
            }
            .padding(vertical = 9.dp, horizontal = 4.dp),
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

internal fun cleanCampusPrefix(raw: String): String =
  stripCampusName(raw).ifBlank { raw.trim() }
