package com.togouni.app.ujing

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingOrderRecord
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiLogView
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun UjingWaterPageContent(
  uiState: UjingHubState,
  savedDevices: List<UjingDevice>,
  onManualQrSubmit: (String) -> Unit,
  onRefreshCategoryOrders: (UjingServiceCategory) -> Unit,
  onCreateWaterOrder: (String, String) -> Unit,
  onSaveWaterFixCode: (String) -> Unit,
  onToggleWaterFixCode: (Boolean) -> Unit,
  onTogglePinDevice: (String) -> Unit,
  onRequestRename: (String, String) -> Unit,
  onRequestConfirm: (String, String, () -> Unit) -> Unit,
  onDeleteDevice: (String) -> Unit,
) {
  var fixCodeInput by rememberSaveable(uiState.waterFixCode?.code) {
    mutableStateOf(uiState.waterFixCode?.code.orEmpty())
  }
  var editWaterCodeExpanded by rememberSaveable { mutableStateOf(false) }

  if (uiState.scannedWaterCd.isNotBlank()) {
    val waterLabel = uiState.scannedWaterLabel.ifBlank { "已扫码饮水机" }
    TguMochiListSection(header = "已扫码饮水机") {
      TguMochiListRow(
        title = waterLabel,
        subtitle = "已就绪 · 按实际出水量自动结算",
        status = { TguMochiStatusChip(text = "可打水", tone = TguMochiTone.PRIMARY) },
        trailing = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            MochiIconButton(
              onClick = { onRequestRename(uiState.scannedWaterCd, waterLabel) },
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Text,
            ) {
              TguIcon(
                name = TguIconNames.EDIT,
                contentDescription = "备注饮水机",
                tint = MochiTheme.colorScheme.onSurfaceVariant,
                size = 18.dp,
              )
            }
            MochiButton(
              onClick = {
                onRequestConfirm(
                  "确认开始打水",
                  "将为「$waterLabel」创建饮水订单并开启出水计费，是否继续？",
                ) { onCreateWaterOrder(uiState.scannedWaterCd, uiState.scannedWaterModuleId) }
              },
              enabled = !uiState.loading,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
              Text("开始打水", maxLines = 1, softWrap = false)
            }
          }
        },
      )
    }
  }

  val savedWaterCode = uiState.waterFixCode?.code.orEmpty()
  TguMochiListSection(header = "固定取水码") {
    TguMochiListRow(
      title = "免扫码按键打水",
      subtitle = if (uiState.waterFixCode?.enabled == true) "已启用，可在饮水机按键直接打水" else "未启用，开启后支持免扫码打水",
      leading = {
        TguIcon(
          name = TguIconNames.UJING_WATER,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 20.dp,
        )
      },
      leadingStyle = MochiListLeadingStyle.Symbol,
      trailing = {
        MochiSwitch(
          checked = uiState.waterFixCode?.enabled == true,
          onCheckedChange = onToggleWaterFixCode,
        )
      },
    )
    if (savedWaterCode.isNotBlank()) {
      TguMochiListRow(
        title = "当前取水密码",
        value = savedWaterCode,
        trailing = {
          MochiButton(
            onClick = { editWaterCodeExpanded = !editWaterCodeExpanded },
            style = MochiButtonStyle.Text,
          ) {
            Text(if (editWaterCodeExpanded) "收起" else "改密码", maxLines = 1, softWrap = false)
          }
        },
      )
    }
    if (savedWaterCode.isBlank() || editWaterCodeExpanded) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        MochiTextField(
          value = fixCodeInput,
          onValueChange = { fixCodeInput = it.filter(Char::isDigit).take(6) },
          placeholder = "4–6 位取水密码",
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.weight(1f),
        )
        MochiButton(
          onClick = {
            onSaveWaterFixCode(fixCodeInput)
            editWaterCodeExpanded = false
          },
          enabled = fixCodeInput.length >= 4 && !uiState.loading,
          style = MochiButtonStyle.Tonal,
        ) {
          Text("保存", maxLines = 1, softWrap = false)
        }
      }
    }
  }

  val savedWaters = savedDevices
    .filter { it.serviceCategory == UjingServiceCategory.WATER }
    .sortedWith(compareByDescending<UjingDevice> { it.pinned }.thenByDescending { it.updatedAtEpochMs })
  if (savedWaters.isNotEmpty()) {
    TguMochiListSection(header = "常用饮水机") {
      savedWaters.forEach { dev ->
        SavedDeviceManageRow(
          device = dev,
          actionHint = "点击重连",
          onReconnect = { if (dev.qrCode.isNotBlank()) onManualQrSubmit(dev.qrCode) },
          onTogglePin = { onTogglePinDevice(dev.deviceId) },
          onRename = { onRequestRename(dev.deviceId, dev.label) },
          onDelete = {
            onRequestConfirm(
              "删除常用设备",
              "确定从常用列表移除「${dev.label}」吗？后续仍可重新扫码添加。",
            ) { onDeleteDevice(dev.deviceId) }
          },
        )
      }
    }
  }

  val waterOrdersUnified = uiState.recentOrdersByCategory[UjingServiceCategory.WATER]
    ?.takeIf { it.isNotEmpty() }
    ?: uiState.waterOrders.map { o ->
      UjingOrderRecord(
        category = UjingServiceCategory.WATER,
        orderId = o.orderId,
        storeName = o.storeName,
        deviceNo = o.deviceNo,
        timeText = o.createdAt,
        amountText = if (o.amountFen > 0L) MoneyFen(o.amountFen).formatYuan() else "",
        statusText = o.statusText,
        extraMeta = o.volumeLabel,
      )
    }
  UjingRecentOrdersCard(
    title = "最近饮水账单",
    orders = waterOrdersUnified,
    loading = uiState.ordersLoadingCategory == UjingServiceCategory.WATER,
    onRefresh = { onRefreshCategoryOrders(UjingServiceCategory.WATER) },
  )
}

@Composable
internal fun UjingShowerPageContent(
  uiState: UjingHubState,
  onSelectShowerStore: (UjingShowerStore) -> Unit,
  onSaveShowerCode: (String, Boolean) -> Unit,
  onActivateShower: (String, String, Int) -> Unit,
  onCancelShower: (String, String) -> Unit,
  onRefreshCategoryOrders: (UjingServiceCategory) -> Unit,
  onRequestConfirm: (String, String, () -> Unit) -> Unit,
) {
  val semantic = MochiTheme.tguSemanticColors
  var showerCodeInput by rememberSaveable(uiState.showerCode8) {
    mutableStateOf(uiState.showerCode8.take(6))
  }
  var showShowerStorePicker by rememberSaveable { mutableStateOf(false) }
  var editShowerCodeExpanded by rememberSaveable { mutableStateOf(false) }
  var showerStoreSearch by rememberSaveable { mutableStateOf("") }

  val status = uiState.showerStatus
  val effectiveCode8 = uiState.showerCode8.ifBlank { status?.activeCode8.orEmpty() }
  val selectedStore = uiState.showerStores.firstOrNull { it.storeId == uiState.selectedShowerStoreId }
  val effectiveStoreId = uiState.selectedShowerStoreId
    .ifBlank { status?.latestStoreId.orEmpty() }
    .ifBlank { uiState.showerStores.firstOrNull()?.storeId.orEmpty() }
  val displayStoreName = uiState.showerRealtime?.storeName?.takeIf(String::isNotBlank)
    ?: selectedStore?.storeName?.takeIf(String::isNotBlank)
    ?: if (uiState.showerStores.isEmpty()) "未检测到洗浴门店" else "请选择浴室"

  TguMochiListSection(
    header = "洗浴用水码",
    footer = if (status?.isActivated != true && effectiveCode8.isNotBlank() && effectiveStoreId.isNotBlank()) {
      "天工大洗浴终端统一按 2 小时一档激活，使用完毕可随时取消激活。"
    } else {
      null
    },
  ) {
    TguMochiListRow(
      title = "用水码状态",
      subtitle = "目标浴室 · $displayStoreName",
      leading = {
        TguIcon(
          name = TguIconNames.UJING_SHOWER,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 20.dp,
        )
      },
      leadingStyle = MochiListLeadingStyle.Symbol,
      status = {
        when {
          status?.isActivated == true -> TguMochiStatusChip(
            text = "已激活 · 剩 ${(status.ttlSeconds / 60).coerceAtLeast(1)} 分",
            tone = TguMochiTone.PRIMARY,
          )
          effectiveCode8.isNotBlank() -> TguMochiStatusChip(
            text = "待激活",
            tone = TguMochiTone.WARNING,
          )
          else -> TguMochiStatusChip(
            text = "未设置",
            tone = TguMochiTone.NEUTRAL,
          )
        }
      },
    )

    if (effectiveCode8.isNotBlank()) {
      val formattedCode = if (effectiveCode8.length == 8) {
        "${effectiveCode8.substring(0, 4)} ${effectiveCode8.substring(4)}"
      } else {
        effectiveCode8
      }
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = formattedCode,
          style = MochiTheme.textStyles.headlineMedium.copy(
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
          ),
          color = MochiTheme.colorScheme.onSurface,
        )
        MochiButton(
          onClick = { editShowerCodeExpanded = !editShowerCodeExpanded },
          enabled = !uiState.loading,
          style = MochiButtonStyle.Text,
        ) {
          Text(if (editShowerCodeExpanded) "收起" else "改密码", maxLines = 1, softWrap = false)
        }
      }
    }

    if (status?.isActivated == true) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 12.dp),
      ) {
        MochiButton(
          onClick = {
            onRequestConfirm(
              "确认取消洗浴码激活",
              "取消后当前 2 小时洗浴用水码将立即失效，确认取消？",
            ) { onCancelShower(effectiveStoreId, effectiveCode8) }
          },
          enabled = !uiState.loading && effectiveStoreId.isNotBlank() && effectiveCode8.isNotBlank(),
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("取消当前洗浴码激活")
        }
      }
    } else if (effectiveCode8.isNotBlank() && effectiveStoreId.isNotBlank()) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 12.dp),
      ) {
        MochiButton(
          onClick = { onActivateShower(effectiveStoreId, effectiveCode8, 2) },
          enabled = !uiState.loading,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("一键激活用水码（2 小时）")
        }
      }
    }

    if (effectiveCode8.isBlank() || editShowerCodeExpanded) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = if (effectiveCode8.isBlank()) "首次使用请先设置 6 位洗浴密码（服务端自动补齐为 8 位）" else "修改 6 位洗浴密码",
          style = MochiTheme.textStyles.labelSmall,
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          MochiTextField(
            value = showerCodeInput,
            onValueChange = { showerCodeInput = it.filter(Char::isDigit).take(6) },
            placeholder = "6 位洗浴密码",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
          )
          MochiButton(
            onClick = {
              onSaveShowerCode(showerCodeInput, effectiveCode8.isNotBlank())
              editShowerCodeExpanded = false
            },
            enabled = showerCodeInput.length == 6 && !uiState.loading,
            style = MochiButtonStyle.Tonal,
          ) {
            Text(if (effectiveCode8.isNotBlank()) "保存" else "创建", maxLines = 1, softWrap = false)
          }
        }
      }
    }
  }

  TguMochiListSection(header = "实时浴位") {
    TguMochiListRow(
      title = displayStoreName,
      subtitle = if (uiState.showerStores.size > 1) "共 ${uiState.showerStores.size} 处校内浴室可选" else "实时浴位状态",
      value = if (uiState.showerStores.size > 1) "切换浴室" else null,
      chevron = uiState.showerStores.size > 1,
      enabled = !uiState.loading,
      onClick = if (uiState.showerStores.size > 1) {
        {
          showerStoreSearch = ""
          showShowerStorePicker = true
        }
      } else {
        null
      },
    )

    val rt = uiState.showerRealtime ?: selectedStore
    if (rt != null) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
      ) {
        ShowerStatChip("空闲", rt.freeCount, semantic.success, Modifier.weight(1f))
        ShowerStatChip("使用中", rt.busyCount, semantic.warning, Modifier.weight(1f))
        ShowerStatChip("故障", rt.faultCount, MochiTheme.colorScheme.error, Modifier.weight(1f))
      }
    }
  }

  if (showShowerStorePicker && uiState.showerStores.isNotEmpty()) {
    val filteredStores = remember(uiState.showerStores, showerStoreSearch) {
      val kw = showerStoreSearch.trim()
      if (kw.isBlank()) uiState.showerStores
      else uiState.showerStores.filter { it.storeName.contains(kw, ignoreCase = true) }
    }
    TguMochiSheet(
      visible = true,
      title = "选择洗浴门店",
      onDismiss = { showShowerStorePicker = false },
      detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
      initialDetent = MochiSheetDetent.Medium,
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (uiState.showerStores.size > 6) {
          MochiSearchBar(
            query = showerStoreSearch,
            onQueryChange = { showerStoreSearch = it },
            placeholder = "筛选楼栋 / 浴室名",
            modifier = Modifier.fillMaxWidth(),
          )
        }
        TguMochiListCard(showDividers = false) {
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 320.dp),
            flingBehavior = MochiScrollDefaults.flingBehavior(),
          ) {
            itemsIndexed(filteredStores, key = { _, it -> it.storeId }) { idx, store ->
              val isPicked = store.storeId == effectiveStoreId
              val total = store.freeCount + store.busyCount + store.faultCount
              TguMochiListRow(
                title = store.storeName,
                subtitle = if (total > 0) "空闲 ${store.freeCount} · 使用中 ${store.busyCount}" else null,
                checked = isPicked,
                onClick = {
                  showShowerStorePicker = false
                  onSelectShowerStore(store)
                },
              )
              if (idx < filteredStores.lastIndex) {
                MochiHorizontalDivider(modifier = Modifier.padding(start = 16.dp))
              }
            }
          }
        }
      }
    }
  }

  UjingRecentOrdersCard(
    title = "最近洗浴账单",
    orders = uiState.recentOrdersByCategory[UjingServiceCategory.SHOWER].orEmpty(),
    loading = uiState.ordersLoadingCategory == UjingServiceCategory.SHOWER,
    onRefresh = { onRefreshCategoryOrders(UjingServiceCategory.SHOWER) },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UjingDryerPageContent(
  uiState: UjingHubState,
  savedDevices: List<UjingDevice>,
  developerModeEnabled: Boolean = false,
  onManualQrSubmit: (String) -> Unit,
  onSelectDryerSubDevice: (UjingDryerSubDevice) -> Unit,
  onDiagnoseDryerCabinet: (String) -> Unit = {},
  onDismissDryerDiagReport: () -> Unit = {},
  onStartDryerPay: (UjingDryerScanInfo, UjingDryerModel, String) -> Unit,
  onStartDryerBle: (UjingDryerScanInfo, String) -> Unit,
  onClearPendingOrder: (UjingServiceCategory) -> Unit,
  onRefreshCategoryOrders: (UjingServiceCategory) -> Unit,
  onTogglePinDevice: (String) -> Unit,
  onRequestRename: (String, String) -> Unit,
  onRequestConfirm: (String, String, () -> Unit) -> Unit,
  onDeleteDevice: (String) -> Unit,
) {
  val dryer = uiState.scannedDryer
  val savedDryers = savedDevices.filter { it.serviceCategory == UjingServiceCategory.DRYER }
  if (dryer == null) {
    TguMochiEmptyState(
      title = "扫码识别吹风机",
      message = "点击上方「扫吹风码」识别机器，选档付款后蓝牙自动启动机柜。",
      iconName = TguIconNames.UJING_DRYER,
      modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 12.dp),
    )
  } else {
    val hasPendingDryerOrder = uiState.pendingDryerOrderId != null
    TguMochiListSection(
      header = "已识别吹风机",
      footer = "请先在现场确认吹风机空闲后再选择档位付款。",
    ) {
      TguMochiListRow(
        title = dryer.deviceName.ifBlank { "U 净吹风机" },
        leading = {
          TguIcon(
            name = TguIconNames.UJING_DRYER,
            contentDescription = null,
            tint = MochiTheme.colorScheme.onSurfaceVariant,
            size = 20.dp,
          )
        },
        leadingStyle = MochiListLeadingStyle.Symbol,
      )
      if (dryer.subDevices.size > 1) {
        FlowRow(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          dryer.subDevices.forEach { sub ->
            val isSelected = sub.subDeviceId == dryer.subDeviceId
            MochiChip(
              label = sub.displayName,
              selected = isSelected,
              onClick = { if (!isSelected) onSelectDryerSubDevice(sub) },
            )
          }
        }
      }
      dryer.models.forEach { model ->
        TguMochiListRow(
          title = model.name,
          subtitle = "${model.displayPrice.formatYuan()} · ${model.durationMinutes} 分钟",
          trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              MochiButton(
                onClick = {
                  onRequestConfirm(
                    "确认使用 U 净小票支付",
                    "${dryer.deviceName} ${model.name}（${model.displayPrice.formatYuan()}）\n确认后将直接从小票余额扣款。",
                  ) { onStartDryerPay(dryer, model, "ticketPay") }
                },
                enabled = !uiState.loading && !hasPendingDryerOrder,
                style = MochiButtonStyle.Tonal,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              ) {
                Text("小票", maxLines = 1, softWrap = false)
              }
              MochiButton(
                onClick = { onStartDryerPay(dryer, model, "alipay") },
                enabled = !uiState.loading && !hasPendingDryerOrder,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              ) {
                Text("支付宝", maxLines = 1, softWrap = false)
              }
            }
          },
        )
      }
    }

    if (uiState.pendingDryerOrderId != null) {
      TguMochiListSection(
        header = "待启动吹风订单",
        footer = "已有待启动吹风订单，可直接蓝牙启动；如需改选档位请先放弃当前待启动订单。",
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          MochiButton(
            onClick = { onStartDryerBle(dryer, uiState.pendingDryerOrderId) },
            enabled = !uiState.loading,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("蓝牙直连启动吹风机", maxLines = 1, softWrap = false)
          }
          MochiButton(
            onClick = { onClearPendingOrder(UjingServiceCategory.DRYER) },
            enabled = !uiState.loading,
            style = MochiButtonStyle.Text,
            modifier = Modifier.align(Alignment.End),
          ) {
            Text("放弃待启动订单 / 重新下单")
          }
        }
      }
    }
  }

  val sortedDryers = savedDryers.sortedWith(compareByDescending<UjingDevice> { it.pinned }.thenByDescending { it.updatedAtEpochMs })
  val diagTargetQr = dryer?.qrCode?.takeIf { it.isNotBlank() }
    ?: sortedDryers.firstOrNull { it.qrCode.isNotBlank() }?.qrCode.orEmpty()
  if (developerModeEnabled && diagTargetQr.isNotBlank()) {
    MochiButton(
      onClick = { onDiagnoseDryerCabinet(diagTargetQr) },
      enabled = !uiState.dryerDiagLoading && !uiState.loading,
      style = MochiButtonStyle.Tonal,
      modifier = Modifier.fillMaxWidth(),
    ) {
      if (uiState.dryerDiagLoading) {
        MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(6.dp))
        Text("正在采集吹风接口（只读脱敏）…")
      } else {
        TguIcon(name = TguIconNames.BUG, contentDescription = null, size = 16.dp)
        Spacer(modifier = Modifier.width(6.dp))
        Text("诊断已存吹风机接口（只读脱敏）")
      }
    }
  }

  val dryerDiagReport = uiState.dryerDiagReport
  if (dryerDiagReport != null) {
    val context = LocalContext.current
    var copied by remember(dryerDiagReport) { mutableStateOf(false) }
    val lines = remember(dryerDiagReport) { dryerDiagReport.lines().toImmutableList() }
    TguMochiSheet(
      visible = true,
      title = "吹风协议诊断报告",
      onDismiss = onDismissDryerDiagReport,
      detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
      initialDetent = MochiSheetDetent.Large,
      actions = {
        MochiBarButton(
          text = if (copied) "已复制" else "复制",
          onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("ToGoUni Dryer Diag", dryerDiagReport))
            copied = true
          },
        )
      },
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "仅执行只读查询（未下单），已自动隐藏手机号与令牌。",
          style = MochiTheme.textStyles.labelSmall,
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        MochiLogView(
          lines = lines,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp, max = 360.dp),
        )
      }
    }
  }

  if (sortedDryers.isNotEmpty()) {
    TguMochiListSection(header = "常用吹风机") {
      sortedDryers.forEach { dev ->
        SavedDeviceManageRow(
          device = dev,
          actionHint = "点击重连",
          onReconnect = { if (dev.qrCode.isNotBlank()) onManualQrSubmit(dev.qrCode) },
          onTogglePin = { onTogglePinDevice(dev.deviceId) },
          onRename = { onRequestRename(dev.deviceId, dev.label) },
          onDelete = {
            onRequestConfirm(
              "删除常用设备",
              "确定从常用列表移除「${dev.label}」吗？后续仍可重新扫码添加。",
            ) { onDeleteDevice(dev.deviceId) }
          },
        )
      }
    }
  }

  UjingRecentOrdersCard(
    title = "最近吹风账单",
    orders = uiState.recentOrdersByCategory[UjingServiceCategory.DRYER].orEmpty(),
    loading = uiState.ordersLoadingCategory == UjingServiceCategory.DRYER,
    onRefresh = { onRefreshCategoryOrders(UjingServiceCategory.DRYER) },
  )
}

@Composable
internal fun ShowerStatChip(
  label: String,
  count: Int,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(horizontal = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(
      text = "$count",
      style = MochiTheme.textStyles.titleLarge.copy(
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
      ),
      color = accent,
    )
    Text(
      text = label,
      style = MochiTheme.textStyles.labelSmall,
      color = MochiTheme.colorScheme.onSurfaceVariant,
    )
  }
}
