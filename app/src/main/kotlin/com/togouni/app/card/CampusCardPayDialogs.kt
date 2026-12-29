package com.togouni.app.card

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.CancellationSignal
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ElectricityPayFlowState
import com.togouni.app.hub.ElectricityPayStage
import com.togouni.connector.wxykt.WxyktClient
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.WalletSnapshot
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiKeypad
import ui.feice.mochi.basic.MochiLogView
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DirectCardElectricityDialog(
  savedElectricity: SavedElectricityState?,
  wallet: WalletSnapshot?,
  rechargeAmountDraft: String,
  onAmountDraftChange: (String) -> Unit,
  isBiometricCardPinEnabled: Boolean,
  biometricSupported: Boolean,
  isRechargePreparing: Boolean,
  onDismiss: () -> Unit,
  onStartDirectCardPay: (String) -> Unit,
  onRechargeElectricity: (String) -> Unit,
) {
  val presetAmounts = listOf("20", "30", "50", "100", "200")
  val validAmt = WxyktClient.parseValidatedAmountYuan(rechargeAmountDraft) != null
  val spendableFen = wallet?.totalAssets?.fen

  TguMochiPayloadSheet(
    value = savedElectricity,
    title = { "校园卡余额直扣电费" },
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Medium,
  ) { activeElectricity ->
    val savedElectricity = activeElectricity
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      TguMochiListSection(header = "缴费账户") {
        TguMochiListRow(
          title = "宿舍房间",
          value = cleanCampusPrefix(savedElectricity.roomLabel),
        )
        if (spendableFen != null) {
          TguMochiListRow(
            title = "可用余额（含过渡）",
            value = MoneyFen(spendableFen).formatYuan(),
          )
        }
      }
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        presetAmounts.forEach { amt ->
          MochiChip(
            label = "¥$amt",
            selected = rechargeAmountDraft == amt,
            onClick = { onAmountDraftChange(amt) },
          )
        }
      }
      MochiTextField(
        value = rechargeAmountDraft,
        onValueChange = { raw ->
          val normalized = raw
            .replace('。', '.')
            .replace(',', '.')
            .filter { it.isDigit() || it == '.' }
            .let { if (it.startsWith(".")) "0$it" else it }
          if (normalized.isEmpty() || Regex("""^\d{0,4}(\.\d{0,2})?$""").matches(normalized)) {
            onAmountDraftChange(normalized)
          }
        },
        placeholder = "扣款金额（元，支持 0.01 ~ 2000）",
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
      )
      MochiButton(
        onClick = {
          val amt = rechargeAmountDraft.trim()
          onDismiss()
          onStartDirectCardPay(amt)
        },
        enabled = validAmt && !isRechargePreparing,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(if (isBiometricCardPinEnabled && biometricSupported) "指纹 / 密码直扣" else "原生密码直扣")
      }
      MochiButton(
        onClick = {
          val amt = rechargeAmountDraft.trim()
          onDismiss()
          onRechargeElectricity(amt)
        },
        enabled = validAmt && !isRechargePreparing,
        style = MochiButtonStyle.Text,
        modifier = Modifier.align(Alignment.End),
      ) {
        Text("改用官方网页收银台")
      }
    }
  }
}

@Composable
internal fun NativeElectricityPinDialog(
  visible: Boolean,
  payFlow: ElectricityPayFlowState,
  isBiometricCardPinEnabled: Boolean,
  biometricSupported: Boolean,
  onUpdateReadyPayAmount: (String) -> Unit,
  onConsumeBiometricPromptPending: () -> Unit,
  onSubmitBiometricPay: () -> Unit,
  onReportBiometricError: (String) -> Unit,
  onSubmitNativePin: (cardPin: String, enableBiometricOnSuccess: Boolean) -> Unit,
  onCancelPayFlow: () -> Unit,
  onRechargeElectricity: (String) -> Unit,
) {
  val context = LocalContext.current
  var retainedPayFlow by remember { mutableStateOf(payFlow) }
  if (visible) {
    retainedPayFlow = payFlow
  }
  val activePayFlow = if (visible) payFlow else retainedPayFlow
  var cardPinDraft by remember(visible, activePayFlow.amountYuan, activePayFlow.roomLabel, activePayFlow.isAlipayBridge) {
    mutableStateOf("")
  }
  var optInBiometric by remember(visible, activePayFlow.roomLabel, isBiometricCardPinEnabled) {
    mutableStateOf(false)
  }
  var editingAmount by remember(visible, activePayFlow.amountYuan) { mutableStateOf(false) }
  var customAmountDraft by remember(visible, activePayFlow.amountYuan) { mutableStateOf(activePayFlow.amountYuan) }
  var activeBiometricSignal by remember { mutableStateOf<CancellationSignal?>(null) }

  DisposableEffect(Unit) {
    onDispose {
      activeBiometricSignal?.cancel()
      activeBiometricSignal = null
      cardPinDraft = ""
    }
  }

  LaunchedEffect(visible) {
    if (!visible) {
      activeBiometricSignal?.cancel()
      activeBiometricSignal = null
      cardPinDraft = ""
      editingAmount = false
    }
  }

  LaunchedEffect(visible, payFlow.errorMessage) {
    if (visible && !payFlow.errorMessage.isNullOrBlank()) {
      cardPinDraft = ""
    }
  }
  LaunchedEffect(visible, payFlow.isBiometricPromptPending) {
    if (visible && payFlow.isBiometricPromptPending) {
      onConsumeBiometricPromptPending()
    }
  }

  val isSubmitting = activePayFlow.stage == ElectricityPayStage.SUBMITTING_PIN
  val hasUnappliedAmountEdit = editingAmount && customAmountDraft.trim() != activePayFlow.amountYuan

  fun launchBiometricPrompt() {
    if (!visible) return
    activeBiometricSignal?.cancel()
    activeBiometricSignal = TguBiometricAuth.authenticate(
      context = context,
      title = "验证支付宿舍电费 ¥${activePayFlow.amountYuan}",
      subtitle = cleanCampusPrefix(activePayFlow.roomLabel),
      onSuccess = {
        activeBiometricSignal = null
        onSubmitBiometricPay()
      },
      onFallbackToPin = {
        activeBiometricSignal = null
      },
      onError = { errMsg ->
        activeBiometricSignal = null
        onReportBiometricError(errMsg)
      },
    )
  }

  TguMochiSheet(
    visible = visible,
    title = "支付电费 ¥${activePayFlow.amountYuan}",
    onDismiss = {
      if (!isSubmitting) {
        activeBiometricSignal?.cancel()
        activeBiometricSignal = null
        cardPinDraft = ""
        onCancelPayFlow()
      }
    },
    onHidden = {
      activeBiometricSignal?.cancel()
      activeBiometricSignal = null
      cardPinDraft = ""
    },
    detents = listOf(MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Large,
    actions = {
      if (!isSubmitting) {
        MochiBarButton(
          text = if (editingAmount) "收起" else "改金额",
          onClick = { editingAmount = !editingAmount },
        )
      }
    },
  ) {
    val payFlow = activePayFlow
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = "房间：${cleanCampusPrefix(payFlow.roomLabel)}",
        style = MochiTheme.textStyles.bodySmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
      )

      if (editingAmount && !isSubmitting) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          MochiTextField(
            value = customAmountDraft,
            onValueChange = { raw ->
              val normalized = raw
                .replace('。', '.')
                .replace(',', '.')
                .filter { it.isDigit() || it == '.' }
                .let { if (it.startsWith(".")) "0$it" else it }
              if (normalized.isEmpty() || Regex("""^\d{0,4}(\.\d{0,2})?$""").matches(normalized)) {
                customAmountDraft = normalized
              }
            },
            placeholder = "调整金额 (元)",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
          )
          MochiButton(
            onClick = {
              editingAmount = false
              onUpdateReadyPayAmount(customAmountDraft.trim())
            },
            enabled = WxyktClient.parseValidatedAmountYuan(customAmountDraft) != null,
          ) {
            Text("应用")
          }
        }
        if (hasUnappliedAmountEdit) {
          Text(
            text = "请先点击「应用」确认调整后的金额，再进行支付",
            style = MochiTheme.textStyles.labelSmall,
            color = MochiTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }

      payFlow.statusHint?.takeIf { it.isNotBlank() }?.let { hint ->
        MochiSurface(
          shape = MochiRoundedRectangle(12.dp),
          color = MochiTheme.colorScheme.secondaryContainer,
          contentColor = MochiTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = hint,
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 8.dp),
          )
        }
      }

      if (isBiometricCardPinEnabled && biometricSupported && !isSubmitting) {
        MochiButton(
          onClick = { launchBiometricPrompt() },
          enabled = !hasUnappliedAmountEdit,
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("使用指纹 / 面容确认支付 ¥${payFlow.amountYuan}", maxLines = 1, softWrap = false)
        }
      }

      // 6-digit masked PIN dots (never display plaintext digits)
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "请输入 6 位校园卡支付密码",
          style = MochiTheme.textStyles.labelMedium,
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          repeat(6) { idx ->
            val filled = idx < cardPinDraft.length
            MochiSurface(
              shape = MochiRoundedRectangle(12.dp),
              color = if (filled) {
                MochiTheme.colorScheme.primaryContainer
              } else {
                MochiTheme.colorScheme.surfaceContainerHigh
              },
              modifier = Modifier.size(40.dp),
            ) {
              Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
              ) {
                if (filled) {
                  Box(
                    modifier = Modifier
                      .size(10.dp)
                      .clip(CircleShape)
                      .background(MochiTheme.colorScheme.primary),
                  )
                }
              }
            }
          }
        }
      }

      if (!isBiometricCardPinEnabled && biometricSupported && !isSubmitting) {
        MochiSurface(
          shape = MochiRoundedRectangle(10.dp),
          color = androidx.compose.ui.graphics.Color.Transparent,
          onClick = { optInBiometric = !optInBiometric },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            MochiCheckbox(
              checked = optInBiometric,
              onCheckedChange = { optInBiometric = it },
            )
            Text(
              text = "成功后开启指纹/面容快捷支付（本机加密存储）",
              style = MochiTheme.textStyles.labelMedium,
              color = MochiTheme.colorScheme.onSurface,
            )
          }
        }
      }

      // Native Mochi numeric keypad (PIN never passes through third-party IME)
      MochiKeypad(
        onDigit = { digit ->
          if (!isSubmitting && cardPinDraft.length < 6) {
            cardPinDraft += digit.toString()
          }
        },
        enabled = !isSubmitting,
        showLetters = false,
        bottomStart = if (isBiometricCardPinEnabled && biometricSupported && !isSubmitting) {
          {
            MochiIconButton(
              onClick = { if (!hasUnappliedAmountEdit) launchBiometricPrompt() },
              enabled = !hasUnappliedAmountEdit,
              style = MochiButtonStyle.Tonal,
            ) {
              TguIcon(name = TguIconNames.BIOMETRIC, contentDescription = "生物识别支付", size = 22.dp)
            }
          }
        } else {
          null
        },
        bottomEnd = {
          MochiIconButton(
            onClick = {
              if (!isSubmitting && cardPinDraft.isNotEmpty()) {
                cardPinDraft = cardPinDraft.dropLast(1)
              }
            },
            enabled = !isSubmitting && cardPinDraft.isNotEmpty(),
            style = MochiButtonStyle.Tonal,
          ) {
            TguIcon(name = TguIconNames.BACKSPACE, contentDescription = "删除一位", size = 20.dp)
          }
        },
      )

      MochiButton(
        onClick = {
          val pinToSubmit = cardPinDraft
          cardPinDraft = ""
          onSubmitNativePin(pinToSubmit, optInBiometric && biometricSupported)
        },
        enabled = cardPinDraft.length == 6 && !isSubmitting && !hasUnappliedAmountEdit,
        modifier = Modifier.fillMaxWidth(),
      ) {
        if (isSubmitting) {
          MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
          Spacer(modifier = Modifier.width(8.dp))
          Text("正在安全加密扣款…")
        } else {
          Text("确认支付 ¥${payFlow.amountYuan}")
        }
      }

      val prewarmNote = when {
        isSubmitting -> "正在安全加密扣款，请稍候…"
        payFlow.isOrderPrewarmed -> "电费订单与安全键盘已预热就绪"
        payFlow.isPrewarming -> "正在后台预热电费订单与安全键盘…"
        else -> "密码仅通过校方安全键盘本地即时加密提交。"
      }
      Text(
        text = prewarmNote,
        style = MochiTheme.textStyles.labelSmall.copy(textAlign = TextAlign.Center),
        color = if (payFlow.isOrderPrewarmed) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
      )

      payFlow.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
        Text(
          text = err,
          style = MochiTheme.textStyles.bodySmall.copy(textAlign = TextAlign.Center),
          color = MochiTheme.colorScheme.error,
        )
      }

      if (!isSubmitting) {
        MochiButton(
          onClick = {
            val amt = payFlow.amountYuan
            cardPinDraft = ""
            onCancelPayFlow()
            onRechargeElectricity(amt)
          },
          style = MochiButtonStyle.Text,
          modifier = Modifier.align(Alignment.End),
        ) {
          Text("异常？改用官方网页收银台")
        }
      }
    }
  }
}

@Composable
internal fun ElectricityDiagReportDialog(
  diagReport: String?,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current

  TguMochiPayloadSheet(
    value = diagReport,
    title = { "卡账户协议诊断报告" },
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Large,
    actions = { report ->
      var diagCopied by remember(report) { mutableStateOf(false) }
      MochiBarButton(
        text = if (diagCopied) "已复制" else "复制",
        onClick = {
          val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          cm?.setPrimaryClip(ClipData.newPlainText("ToGoUni WXYKT Diag", report))
          diagCopied = true
        },
      )
    },
  ) { report ->
    val lines = remember(report) { report.lines().toImmutableList() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(
        text = "已自动撤销全部 0.01 元测试单并隐藏令牌与卡号。点击右上角「一键复制」发给开发者即可定位根因。",
        style = MochiTheme.textStyles.labelSmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
      MochiLogView(
        lines = lines,
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 180.dp, max = 380.dp),
      )
    }
  }
}
