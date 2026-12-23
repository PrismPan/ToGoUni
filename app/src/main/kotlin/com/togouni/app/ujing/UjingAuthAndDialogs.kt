package com.togouni.app.ujing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.connector.ujing.UjingRechargeItem
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingOrderRecord

@Composable
internal fun UjingAuthLoginForm(
  mobile: String,
  onMobileChange: (String) -> Unit,
  captcha: String,
  onCaptchaChange: (String) -> Unit,
  cooldownSec: Int,
  loading: Boolean,
  bottomContentPadding: Dp,
  onSendCaptcha: () -> Unit,
  onLogin: () -> Unit,
  onOpenOfficialUjing: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(16.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = "U 净手机号验证码登录",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
        OutlinedTextField(
          value = mobile,
          onValueChange = { onMobileChange(it.filter(Char::isDigit).take(11)) },
          label = { Text("手机号") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = captcha,
            onValueChange = { onCaptchaChange(it.filter(Char::isDigit).take(6)) },
            label = { Text("短信验证码") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
          )
          FilledTonalButton(
            onClick = onSendCaptcha,
            enabled = !loading && mobile.length == 11 && cooldownSec == 0,
          ) {
            Text(if (cooldownSec > 0) "${cooldownSec}s" else "获取验证码")
          }
        }
        Button(
          onClick = onLogin,
          enabled = !loading && mobile.length == 11 && captcha.length >= 4,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("登录 U 净")
        }
      }
    }

    OutlinedButton(
      onClick = onOpenOfficialUjing,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(modifier = Modifier.width(6.dp))
      Text("直接打开官方 U 净 App / 小程序")
    }

    if (bottomContentPadding > 0.dp) {
      Spacer(modifier = Modifier.height(bottomContentPadding))
    }
  }
}

@Composable
internal fun UjingDialogsHost(
  uiState: UjingHubState,
  balance: UjingBalance?,
  pendingConfirmAction: Triple<String, String, () -> Unit>?,
  onDismissConfirm: () -> Unit,
  renamingDevice: Pair<String, String>?,
  renameDraft: String,
  onRenameDraftChange: (String) -> Unit,
  onDismissRename: () -> Unit,
  onConfirmRename: (deviceId: String, trimmed: String) -> Unit,
  selectedRechargeItemId: String,
  onSelectRechargeItem: (String) -> Unit,
  onOpenRecharge: () -> Unit,
  onDismissRecharge: () -> Unit,
  onSubmitRecharge: (UjingRechargeItem) -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors

  pendingConfirmAction?.let { (confirmTitle, confirmMessage, onConfirm) ->
    AlertDialog(
      onDismissRequest = onDismissConfirm,
      title = { Text(confirmTitle) },
      text = {
        Text(
          text = confirmMessage,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onDismissConfirm()
            onConfirm()
          },
        ) {
          Text("确认")
        }
      },
      dismissButton = {
        TextButton(onClick = onDismissConfirm) {
          Text("取消")
        }
      },
    )
  }

  renamingDevice?.let { (devId, _) ->
    AlertDialog(
      onDismissRequest = onDismissRename,
      title = { Text("设置设备备注") },
      text = {
        OutlinedTextField(
          value = renameDraft,
          onValueChange = { onRenameDraftChange(it.take(30)) },
          label = { Text("自定义名称（如：东苑5号楼3层1号机）") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        Button(
          onClick = { onConfirmRename(devId, renameDraft.trim()) },
          enabled = renameDraft.isNotBlank(),
        ) {
          Text("保存")
        }
      },
      dismissButton = {
        TextButton(onClick = onDismissRename) { Text("取消") }
      },
    )
  }

  if (uiState.rechargeDialogOpen) {
    val selectedItem = uiState.rechargeItems.firstOrNull { it.itemId == selectedRechargeItemId }
      ?: uiState.rechargeItems.firstOrNull()
    AlertDialog(
      onDismissRequest = { if (!uiState.rechargeLoading) onDismissRecharge() },
      title = { Text("U 净小票余额充值") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "当前余额：${balance?.totalBalance?.formatYuan() ?: "--"}（全校洗烘、饮水、洗浴通用）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (!uiState.rechargeError.isNullOrBlank()) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.errorContainer,
              contentColor = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = uiState.rechargeError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              )
            }
          }
          if (uiState.rechargeLoading && uiState.rechargeItems.isEmpty()) {
            Row(
              modifier = Modifier.padding(vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              Text("正在拉取官方充值档位…", style = MaterialTheme.typography.bodySmall)
            }
          } else if (uiState.rechargeItems.isNotEmpty()) {
            uiState.rechargeItems.chunked(2).forEach { pair ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                pair.forEach { item ->
                  val picked = selectedItem?.itemId == item.itemId
                  Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (picked) {
                      MaterialTheme.colorScheme.primaryContainer
                    } else {
                      MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = if (picked) {
                      MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                      MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier
                      .weight(1f)
                      .clip(RoundedCornerShape(14.dp))
                      .clickable(enabled = !uiState.rechargeLoading) { onSelectRechargeItem(item.itemId) },
                  ) {
                    Column(
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                      horizontalAlignment = Alignment.CenterHorizontally,
                      verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                      Text(
                        text = MoneyFen(item.amountFen).formatYuan(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (picked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                      )
                      if (item.tag.isNotBlank()) {
                        Text(
                          text = item.tag,
                          style = MaterialTheme.typography.labelSmall,
                          color = if (picked) MaterialTheme.colorScheme.primary else semantic.success,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                      }
                    }
                  }
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
              }
            }
          } else {
            OutlinedButton(
              onClick = onOpenRecharge,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("重试加载充值档位")
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = { selectedItem?.let(onSubmitRecharge) },
          enabled = selectedItem != null && !uiState.rechargeLoading,
        ) {
          if (uiState.rechargeLoading) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(6.dp))
          }
          Text(selectedItem?.let { "支付宝充 ${MoneyFen(it.amountFen).formatYuan()}" } ?: "支付宝充值")
        }
      },
      dismissButton = {
        TextButton(onClick = onDismissRecharge, enabled = !uiState.rechargeLoading) { Text("取消") }
      },
    )
  }
}

@Composable
internal fun UjingRecentOrdersCard(
  title: String,
  orders: List<UjingOrderRecord>,
  loading: Boolean,
  onRefresh: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
        TextButton(
          onClick = onRefresh,
          enabled = !loading,
        ) {
          if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(6.dp))
          } else {
            Icon(Icons.Rounded.Refresh, contentDescription = "刷新账单", modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
          }
          Text(if (loading) "同步中…" else "刷新")
        }
      }
      if (orders.isEmpty()) {
        Text(
          text = if (loading) "正在拉取最近账单…" else "暂无最近账单记录",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        orders.take(8).forEach { order ->
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                val primaryTitle = listOfNotNull(
                  order.storeName.takeIf { it.isNotBlank() },
                  order.deviceNo.takeIf { it.isNotBlank() }?.let { "${it}号机" },
                ).joinToString(" · ").ifBlank { order.statusText.ifBlank { title.removePrefix("最近") } }
                Text(
                  text = primaryTitle,
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                  order.statusText.takeIf { it.isNotBlank() && it != primaryTitle },
                  order.extraMeta.takeIf { it.isNotBlank() },
                  order.timeText.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                  Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
              if (order.amountText.isNotBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = order.amountText,
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun SavedDeviceManageRow(
  device: UjingDevice,
  actionHint: String,
  isIdleWatched: Boolean = false,
  onToggleIdleWatch: (() -> Unit)? = null,
  onReconnect: () -> Unit,
  onTogglePin: () -> Unit,
  onRename: () -> Unit,
  onDelete: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onReconnect),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = device.label,
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = if (isIdleWatched) "$actionHint · 空闲盯梢中" else actionHint,
          style = MaterialTheme.typography.labelSmall,
          color = if (isIdleWatched) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (onToggleIdleWatch != null) {
        IconButton(onClick = onToggleIdleWatch, modifier = Modifier.size(40.dp)) {
          Icon(
            imageVector = if (isIdleWatched) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
            contentDescription = if (isIdleWatched) "取消空闲盯梢" else "空闲盯梢（蹲空机）",
            tint = if (isIdleWatched) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
        }
      }
      IconButton(onClick = onRename, modifier = Modifier.size(40.dp)) {
        Icon(
          imageVector = Icons.Rounded.Edit,
          contentDescription = "编辑备注",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
      IconButton(onClick = onTogglePin, modifier = Modifier.size(40.dp)) {
        Icon(
          imageVector = Icons.Rounded.PushPin,
          contentDescription = if (device.pinned) "取消置顶" else "置顶常用",
          tint = if (device.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
      IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
        Icon(
          imageVector = Icons.Rounded.DeleteOutline,
          contentDescription = "删除设备",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}
