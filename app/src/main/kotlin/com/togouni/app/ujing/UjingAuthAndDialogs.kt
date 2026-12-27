package com.togouni.app.ujing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.connector.ujing.UjingRechargeItem
import com.togouni.core.designsystem.components.TguMochiIconDropdown
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingOrderRecord
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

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
    modifier = modifier.verticalScroll(
      state = rememberScrollState(),
      flingBehavior = MochiScrollDefaults.flingBehavior(),
    ),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    TguMochiHeroStage(
      eyebrow = "U 净校园生活",
      headline = "登录账号",
      subtitle = "绑定手机号后可管理全校洗烘、饮水、洗浴与吹风设备",
    )

    TguMochiListCard(showDividers = false) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        MochiTextField(
          value = mobile,
          onValueChange = { onMobileChange(it.filter(Char::isDigit).take(11)) },
          placeholder = "手机号",
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          MochiTextField(
            value = captcha,
            onValueChange = { onCaptchaChange(it.filter(Char::isDigit).take(6)) },
            placeholder = "短信验证码",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
          )
          MochiButton(
            onClick = onSendCaptcha,
            enabled = !loading && mobile.length == 11 && cooldownSec == 0,
            style = MochiButtonStyle.Tonal,
          ) {
            Text(if (cooldownSec > 0) "${cooldownSec}s" else "获取验证码", maxLines = 1, softWrap = false)
          }
        }
        MochiButton(
          onClick = onLogin,
          enabled = !loading && mobile.length == 11 && captcha.length >= 4,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("登录 U 净")
        }
      }
    }

    MochiButton(
      onClick = onOpenOfficialUjing,
      style = MochiButtonStyle.Tonal,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("直接打开官方 U 净 App / 小程序", maxLines = 1, softWrap = false)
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
  val activeConfirm = pendingConfirmAction
  TguMochiConfirmDialog(
    visible = activeConfirm != null,
    title = activeConfirm?.first.orEmpty(),
    message = activeConfirm?.second,
    confirmLabel = "确认",
    onConfirm = {
      val action = activeConfirm?.third
      onDismissConfirm()
      action?.invoke()
    },
    onDismissRequest = onDismissConfirm,
  )

  TguMochiPayloadSheet(
    value = renamingDevice,
    title = { "设置设备备注" },
    onDismiss = onDismissRename,
    detents = listOf(MochiSheetDetent.Medium),
    initialDetent = MochiSheetDetent.Medium,
  ) { (devId, _) ->
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      MochiTextField(
        value = renameDraft,
        onValueChange = { onRenameDraftChange(it.take(30)) },
        placeholder = "自定义名称（如：东苑5号楼3层1号机）",
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      MochiButton(
        onClick = { onConfirmRename(devId, renameDraft.trim()) },
        enabled = renameDraft.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("保存备注")
      }
    }
  }

  val selectedItem = uiState.rechargeItems.firstOrNull { it.itemId == selectedRechargeItemId }
    ?: uiState.rechargeItems.firstOrNull()
  TguMochiSheet(
    visible = uiState.rechargeDialogOpen,
    title = "小票余额充值",
    onDismiss = { if (!uiState.rechargeLoading) onDismissRecharge() },
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Medium,
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
      TguMochiSheetHeroStage(
        eyebrow = "当前余额",
        headline = balance?.totalBalance?.formatYuan() ?: "--",
        subtitle = "全校洗烘 · 饮水 · 洗浴通用",
      )
      if (!uiState.rechargeError.isNullOrBlank()) {
        MochiSurface(
          shape = MochiRoundedRectangle(14.dp),
          color = MochiTheme.colorScheme.errorContainer,
          contentColor = MochiTheme.colorScheme.onErrorContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = uiState.rechargeError,
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onErrorContainer,
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
          )
        }
      }
      if (uiState.rechargeLoading && uiState.rechargeItems.isEmpty()) {
        TguMochiListSection(header = "官方充值档位") {
          TguMochiListRow(
            title = "正在拉取官方充值档位…",
            loading = true,
          )
        }
      } else if (uiState.rechargeItems.isNotEmpty()) {
        TguMochiListSection(header = "选择充值档位") {
          uiState.rechargeItems.forEach { item ->
            val picked = selectedItem?.itemId == item.itemId
            TguMochiListRow(
              title = MoneyFen(item.amountFen).formatYuan(),
              subtitle = item.tag.takeIf { it.isNotBlank() },
              checked = picked,
              enabled = !uiState.rechargeLoading,
              onClick = { onSelectRechargeItem(item.itemId) },
            )
          }
        }
        MochiButton(
          onClick = { selectedItem?.let(onSubmitRecharge) },
          enabled = selectedItem != null && !uiState.rechargeLoading,
          modifier = Modifier.fillMaxWidth(),
        ) {
          if (uiState.rechargeLoading) {
            MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(6.dp))
          }
          Text(selectedItem?.let { "支付宝充 ${MoneyFen(it.amountFen).formatYuan()}" } ?: "支付宝充值")
        }
      } else {
        MochiButton(
          onClick = onOpenRecharge,
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("重试加载充值档位")
        }
      }
    }
  }
}

@Composable
internal fun UjingRecentOrdersCard(
  title: String,
  orders: List<UjingOrderRecord>,
  loading: Boolean,
  onRefresh: () -> Unit,
) {
  TguMochiListSection(header = title) {
    if (orders.isEmpty()) {
      TguMochiListRow(
        title = if (loading) "正在拉取最近账单…" else "暂无最近账单记录",
        loading = loading,
      )
    } else {
      orders.take(8).forEach { order ->
        val primaryTitle = listOfNotNull(
          order.storeName.takeIf { it.isNotBlank() },
          order.deviceNo.takeIf { it.isNotBlank() }?.let { "${it}号机" },
        ).joinToString(" ").ifBlank { order.statusText.ifBlank { title.removePrefix("最近") } }
        val meta = listOfNotNull(
          order.statusText.takeIf { it.isNotBlank() && it != primaryTitle },
          order.extraMeta.takeIf { it.isNotBlank() },
          order.timeText.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        TguMochiListRow(
          title = primaryTitle,
          subtitle = meta.takeIf { it.isNotBlank() },
          value = order.amountText.takeIf { it.isNotBlank() },
        )
      }
    }
    TguMochiListRow(
      title = if (loading) "正在同步账单…" else "刷新$title",
      leading = {
        TguIcon(
          name = TguIconNames.REFRESH,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 18.dp,
        )
      },
      leadingStyle = MochiListLeadingStyle.Symbol,
      loading = loading,
      enabled = !loading,
      onClick = onRefresh,
    )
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
  var menuExpanded by remember(device.deviceId) { mutableStateOf(false) }
  val menuItems = remember(device.pinned) {
    listOf(
      MochiItem(
        label = "编辑备注",
        icon = { tint -> TguIcon(TguIconNames.EDIT, null, size = 18.dp, tint = tint) },
      ),
      MochiItem(
        label = if (device.pinned) "取消置顶" else "置顶常用",
        icon = { tint -> TguIcon(TguIconNames.PIN, null, size = 18.dp, tint = tint) },
      ),
      MochiItem(
        label = "删除设备",
        destructive = true,
        divider = true,
        icon = { tint -> TguIcon(TguIconNames.DELETE, null, size = 18.dp, tint = tint) },
      ),
    ).toImmutableList()
  }
  val subtitleText = buildString {
    append(actionHint)
    if (device.pinned) append(" · 已置顶")
  }

  TguMochiListRow(
    title = device.label,
    subtitle = subtitleText,
    onClick = onReconnect,
    status = if (isIdleWatched) {
      { TguMochiStatusChip(text = "盯梢中", tone = TguMochiTone.PRIMARY) }
    } else {
      null
    },
    trailing = {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        if (onToggleIdleWatch != null) {
          MochiIconButton(
            onClick = onToggleIdleWatch,
            size = MochiButtonDefaults.IconSizeSmall,
            style = MochiButtonStyle.Text,
          ) {
            TguIcon(
              name = if (isIdleWatched) TguIconNames.BELL else TguIconNames.BELL_OFF,
              contentDescription = if (isIdleWatched) "取消空闲盯梢" else "空闲盯梢（蹲空机）",
              tint = if (isIdleWatched) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
              size = 18.dp,
            )
          }
        }
        TguMochiIconDropdown(
          expanded = menuExpanded,
          onExpandedChange = { menuExpanded = it },
          items = menuItems,
          size = MochiButtonDefaults.IconSizeSmall,
          onItemClick = { idx ->
            menuExpanded = false
            when (idx) {
              0 -> onRename()
              1 -> onTogglePin()
              2 -> onDelete()
            }
          },
        ) {
          TguIcon(
            name = TguIconNames.MORE,
            contentDescription = "设备操作",
            tint = MochiTheme.colorScheme.onSurfaceVariant,
            size = 18.dp,
          )
        }
      }
    },
  )
}
