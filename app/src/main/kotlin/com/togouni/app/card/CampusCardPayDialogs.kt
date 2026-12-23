package com.togouni.app.card

import android.os.CancellationSignal
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ElectricityPayFlowState
import com.togouni.app.hub.ElectricityPayStage
import com.togouni.connector.wxykt.WxyktClient
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.WalletSnapshot

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DirectCardElectricityDialog(
  savedElectricity: SavedElectricityState,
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

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("校园卡余额直扣电费", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = buildString {
            append("房间：").append(cleanCampusPrefix(savedElectricity.roomLabel))
            if (spendableFen != null) {
              append("\n当前可用余额（含过渡）：").append(MoneyFen(spendableFen).formatYuan())
            }
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          presetAmounts.forEach { amt ->
            FilterChip(
              selected = rechargeAmountDraft == amt,
              onClick = { onAmountDraftChange(amt) },
              label = { Text("¥$amt") },
            )
          }
        }
        OutlinedTextField(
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
          label = { Text("扣款金额（元，支持 0.01 ~ 2000）") },
          placeholder = { Text("例如 0.01 或 50.00") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          modifier = Modifier.fillMaxWidth(),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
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
          TextButton(
            onClick = {
              val amt = rechargeAmountDraft.trim()
              onDismiss()
              onRechargeElectricity(amt)
            },
            enabled = validAmt && !isRechargePreparing,
            modifier = Modifier.align(Alignment.End),
          ) {
            Text("改用官方网页收银台")
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("取消") }
    },
  )
}

@Composable
internal fun NativeElectricityPinDialog(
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
  var cardPinDraft by remember(payFlow.amountYuan, payFlow.roomLabel, payFlow.isAlipayBridge) {
    mutableStateOf("")
  }
  var optInBiometric by remember(payFlow.roomLabel, isBiometricCardPinEnabled) {
    mutableStateOf(false)
  }
  var editingAmount by remember(payFlow.amountYuan) { mutableStateOf(false) }
  var customAmountDraft by remember(payFlow.amountYuan) { mutableStateOf(payFlow.amountYuan) }
  var activeBiometricSignal by remember { mutableStateOf<CancellationSignal?>(null) }

  DisposableEffect(Unit) {
    onDispose {
      activeBiometricSignal?.cancel()
      activeBiometricSignal = null
    }
  }

  LaunchedEffect(payFlow.errorMessage) {
    if (!payFlow.errorMessage.isNullOrBlank()) {
      cardPinDraft = ""
    }
  }
  LaunchedEffect(payFlow.isBiometricPromptPending) {
    if (payFlow.isBiometricPromptPending) {
      onConsumeBiometricPromptPending()
    }
  }

  val isSubmitting = payFlow.stage == ElectricityPayStage.SUBMITTING_PIN
  val hasUnappliedAmountEdit = editingAmount && customAmountDraft.trim() != payFlow.amountYuan
  AlertDialog(
    onDismissRequest = {
      if (!isSubmitting) {
        cardPinDraft = ""
        onCancelPayFlow()
      }
    },
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "支付电费 · ¥${payFlow.amountYuan}",
          style = MaterialTheme.typography.titleLarge,
          modifier = Modifier.weight(1f),
        )
        if (!isSubmitting) {
          TextButton(
            onClick = { editingAmount = !editingAmount },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
          ) {
            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(3.dp))
            Text(if (editingAmount) "收起" else "改金额", style = MaterialTheme.typography.labelSmall)
          }
        }
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "房间：${cleanCampusPrefix(payFlow.roomLabel)}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (editingAmount && !isSubmitting) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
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
              label = { Text("调整金额 (元)") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              modifier = Modifier.weight(1f),
            )
            Button(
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
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
        payFlow.statusHint?.takeIf { it.isNotBlank() }?.let { hint ->
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = hint,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
          }
        }
        if (isBiometricCardPinEnabled && biometricSupported && !isSubmitting) {
          FilledTonalButton(
            onClick = {
              activeBiometricSignal?.cancel()
              activeBiometricSignal = TguBiometricAuth.authenticate(
                context = context,
                title = "验证支付宿舍电费 · ¥${payFlow.amountYuan}",
                subtitle = cleanCampusPrefix(payFlow.roomLabel),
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
            },
            enabled = !hasUnappliedAmountEdit,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("使用指纹 / 面容确认支付 ¥${payFlow.amountYuan}")
          }
        }
        if (!isBiometricCardPinEnabled && biometricSupported && !isSubmitting) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .clickable { optInBiometric = !optInBiometric }
              .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Checkbox(
              checked = optInBiometric,
              onCheckedChange = { optInBiometric = it },
            )
            Text(
              text = "成功后开启指纹/面容快捷支付（本机加密存储）",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
        OutlinedTextField(
          value = cardPinDraft,
          onValueChange = { raw ->
            cardPinDraft = raw.filter(Char::isDigit).take(6)
          },
          label = { Text("6 位校园卡支付密码") },
          placeholder = { Text("请输入 6 位数字密码") },
          singleLine = true,
          enabled = !isSubmitting,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          modifier = Modifier.fillMaxWidth(),
        )
        Button(
          onClick = {
            val pinToSubmit = cardPinDraft
            cardPinDraft = ""
            onSubmitNativePin(pinToSubmit, optInBiometric && biometricSupported)
          },
          enabled = cardPinDraft.length == 6 && !isSubmitting && !hasUnappliedAmountEdit,
          modifier = Modifier.fillMaxWidth(),
        ) {
          if (isSubmitting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("正在支付…")
          } else {
            Text("确认支付 ¥${payFlow.amountYuan}")
          }
        }
        val prewarmNote = when {
          isSubmitting -> "正在安全加密扣款，请稍候…"
          payFlow.isOrderPrewarmed -> "✓ 电费订单与安全键盘已预热就绪"
          payFlow.isPrewarming -> "正在后台预热电费订单与安全键盘…"
          else -> "密码仅通过校方安全键盘本地即时加密提交。"
        }
        Text(
          text = prewarmNote,
          style = MaterialTheme.typography.labelSmall,
          color = if (payFlow.isOrderPrewarmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        payFlow.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
          Text(
            text = err,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
        if (!isSubmitting) {
          TextButton(
            onClick = {
              val amt = payFlow.amountYuan
              cardPinDraft = ""
              onCancelPayFlow()
              onRechargeElectricity(amt)
            },
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            modifier = Modifier.align(Alignment.End),
          ) {
            Text("异常？改用官方网页收银台")
          }
        }
      }
    },
    confirmButton = {
      if (isSubmitting) {
        Button(onClick = {}, enabled = false) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary,
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("扣款中…")
        }
      }
    },
    dismissButton = {
      TextButton(
        onClick = {
          cardPinDraft = ""
          onCancelPayFlow()
        },
        enabled = !isSubmitting,
      ) {
        Text("取消")
      }
    },
  )
}

@Composable
internal fun ElectricityDiagReportDialog(
  diagReport: String,
  onDismiss: () -> Unit,
) {
  val clipboardManager = LocalClipboardManager.current
  var diagCopied by remember(diagReport) { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("卡账户协议诊断报告（已脱敏）", style = MaterialTheme.typography.titleMedium) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "已自动撤销全部 0.01 元测试单并隐藏令牌/卡号。点击下方「一键复制」发给开发者即可定位根因。",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp),
        ) {
          SelectionContainer {
            Text(
              text = diagReport,
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          clipboardManager.setText(AnnotatedString(diagReport))
          diagCopied = true
        },
      ) {
        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(if (diagCopied) "已复制" else "一键复制")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("关闭") }
    },
  )
}
