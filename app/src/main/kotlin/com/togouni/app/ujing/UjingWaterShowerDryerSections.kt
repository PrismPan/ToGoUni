package com.togouni.app.ujing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingOrderRecord
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore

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
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
      contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.padding(14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = uiState.scannedWaterLabel.ifBlank { "已扫码饮水机" },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "已就绪 · 按实际出水量自动结算",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
          )
        }
        IconButton(
          onClick = {
            val currentLabel = uiState.scannedWaterLabel.ifBlank { "饮水机" }
            onRequestRename(uiState.scannedWaterCd, currentLabel)
          },
        ) {
          Icon(
            imageVector = Icons.Rounded.Edit,
            contentDescription = "备注饮水机",
            modifier = Modifier.size(18.dp),
          )
        }
        Button(
          onClick = {
            val waterLabel = uiState.scannedWaterLabel.ifBlank { "饮水机" }
            onRequestConfirm(
              "确认开始打水",
              "将为「$waterLabel」创建饮水订单并开启出水计费，是否继续？",
            ) { onCreateWaterOrder(uiState.scannedWaterCd, uiState.scannedWaterModuleId) }
          },
          enabled = !uiState.loading,
        ) {
          Text("开始打水")
        }
      }
    }
  }

  val savedWaterCode = uiState.waterFixCode?.code.orEmpty()
  TguBentoCard {
    Column(
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(34.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.WaterDrop,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            }
          }
          Column(modifier = Modifier.weight(1f)) {
            Text("固定取水码", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
            Text(
              text = if (uiState.waterFixCode?.enabled == true) "已启用 · 可在饮水机按键直接打水" else "未启用 · 开启后支持免扫码打水",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Switch(
          checked = uiState.waterFixCode?.enabled == true,
          onCheckedChange = onToggleWaterFixCode,
        )
      }
      if (savedWaterCode.isNotBlank()) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = savedWaterCode,
              style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
              ),
            )
            TextButton(onClick = { editWaterCodeExpanded = !editWaterCodeExpanded }) {
              Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text(if (editWaterCodeExpanded) "收起" else "改密码")
            }
          }
        }
      }
      if (savedWaterCode.isBlank() || editWaterCodeExpanded) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = fixCodeInput,
            onValueChange = { fixCodeInput = it.filter(Char::isDigit).take(6) },
            label = { Text("4–6 位取水密码") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
          )
          FilledTonalButton(
            onClick = {
              onSaveWaterFixCode(fixCodeInput)
              editWaterCodeExpanded = false
            },
            enabled = fixCodeInput.length >= 4 && !uiState.loading,
          ) {
            Text("保存")
          }
        }
      }
    }
  }

  val savedWaters = savedDevices
    .filter { it.serviceCategory == UjingServiceCategory.WATER }
    .sortedWith(compareByDescending<UjingDevice> { it.pinned }.thenByDescending { it.updatedAtEpochMs })
  if (savedWaters.isNotEmpty()) {
    Text("常用饮水机", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
  val semantic = MaterialTheme.tguSemanticColors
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

  TguBentoCard(
    containerColor = if (status?.isActivated == true) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
      MaterialTheme.colorScheme.surfaceContainerHigh
    },
  ) {
    Column(
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(34.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.Shower,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            }
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "洗浴用水码",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
              text = "目标浴室：$displayStoreName",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        Spacer(modifier = Modifier.width(8.dp))
        TguStatusPill(
          label = when {
            status?.isActivated == true -> "已激活 · 剩 ${(status.ttlSeconds / 60).coerceAtLeast(1)} 分"
            effectiveCode8.isNotBlank() -> "待激活"
            else -> "未设置"
          },
          dotColor = when {
            status?.isActivated == true -> semantic.success
            effectiveCode8.isNotBlank() -> semantic.warning
            else -> MaterialTheme.colorScheme.outline
          },
        )
      }

      if (effectiveCode8.isNotBlank()) {
        val formattedCode = if (effectiveCode8.length == 8) {
          "${effectiveCode8.substring(0, 4)} ${effectiveCode8.substring(4)}"
        } else {
          effectiveCode8
        }
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = formattedCode,
              style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
              ),
              color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(
              onClick = { editShowerCodeExpanded = !editShowerCodeExpanded },
              enabled = !uiState.loading,
            ) {
              Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text(if (editShowerCodeExpanded) "收起" else "改密码")
            }
          }
        }
      }

      if (status?.isActivated == true) {
        OutlinedButton(
          onClick = {
            onRequestConfirm(
              "确认取消洗浴码激活",
              "取消后当前 2 小时洗浴用水码将立即失效，确认取消？",
            ) { onCancelShower(effectiveStoreId, effectiveCode8) }
          },
          enabled = !uiState.loading && effectiveStoreId.isNotBlank() && effectiveCode8.isNotBlank(),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("取消当前洗浴码激活")
        }
      } else if (effectiveCode8.isNotBlank() && effectiveStoreId.isNotBlank()) {
        Button(
          onClick = { onActivateShower(effectiveStoreId, effectiveCode8, 2) },
          enabled = !uiState.loading,
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(vertical = 12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("一键激活用水码（2 小时）", fontWeight = FontWeight.SemiBold)
        }
        Text(
          text = "天工大洗浴终端统一按 2 小时一档激活，使用完毕可随时取消激活",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (effectiveCode8.isBlank() || editShowerCodeExpanded) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        Text(
          text = if (effectiveCode8.isBlank()) "首次使用请先设置 6 位洗浴密码（服务端自动补齐为 8 位）" else "修改 6 位洗浴密码",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = showerCodeInput,
            onValueChange = { showerCodeInput = it.filter(Char::isDigit).take(6) },
            label = { Text("6 位洗浴密码") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
          )
          FilledTonalButton(
            onClick = {
              onSaveShowerCode(showerCodeInput, effectiveCode8.isNotBlank())
              editShowerCodeExpanded = false
            },
            enabled = showerCodeInput.length == 6 && !uiState.loading,
          ) {
            Text(if (effectiveCode8.isNotBlank()) "保存" else "创建")
          }
        }
      }
    }
  }

  TguBentoCard {
    Column(
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = displayStoreName,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = if (uiState.showerStores.size > 1) "共 ${uiState.showerStores.size} 处校内浴室可选" else "实时浴位状态",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (uiState.showerStores.size > 1) {
          FilledTonalButton(
            onClick = {
              showerStoreSearch = ""
              showShowerStorePicker = true
            },
            enabled = !uiState.loading,
          ) {
            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("切换浴室")
          }
        }
      }

      val rt = uiState.showerRealtime ?: selectedStore
      if (rt != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ShowerStatChip("空闲", rt.freeCount, semantic.success, Modifier.weight(1f))
          ShowerStatChip("使用中", rt.busyCount, semantic.warning, Modifier.weight(1f))
          ShowerStatChip("故障", rt.faultCount, MaterialTheme.colorScheme.error, Modifier.weight(1f))
        }
      }
    }
  }

  if (showShowerStorePicker && uiState.showerStores.isNotEmpty()) {
    val filteredStores = remember(uiState.showerStores, showerStoreSearch) {
      val kw = showerStoreSearch.trim()
      if (kw.isBlank()) uiState.showerStores
      else uiState.showerStores.filter { it.storeName.contains(kw, ignoreCase = true) }
    }
    AlertDialog(
      onDismissRequest = { showShowerStorePicker = false },
      title = { Text("选择洗浴门店") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (uiState.showerStores.size > 6) {
            OutlinedTextField(
              value = showerStoreSearch,
              onValueChange = { showerStoreSearch = it },
              label = { Text("筛选楼栋 / 浴室名") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            items(filteredStores, key = { it.storeId }) { store ->
              val isPicked = store.storeId == effectiveStoreId
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isPicked) {
                  MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                } else {
                  MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (isPicked) {
                  MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                  MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable {
                    showShowerStorePicker = false
                    onSelectShowerStore(store)
                  },
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = store.storeName,
                      style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isPicked) FontWeight.SemiBold else FontWeight.Normal,
                      ),
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    val total = store.freeCount + store.busyCount + store.faultCount
                    if (total > 0) {
                      Text(
                        text = "空闲 ${store.freeCount} · 使用中 ${store.busyCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                  if (isPicked) {
                    Icon(
                      imageVector = Icons.Rounded.Check,
                      contentDescription = "已选中",
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showShowerStorePicker = false }) { Text("关闭") }
      },
    )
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
    TguBentoCard(
      containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(48.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Air, contentDescription = null, modifier = Modifier.size(24.dp))
          }
        }
        Text(
          text = "点击上方「扫吹风机码」识别机器，选档付款后蓝牙自动启动机柜。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  } else {
    TguBentoCard {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(Icons.Rounded.Air, contentDescription = null, modifier = Modifier.size(18.dp))
            }
          }
          Text(
            text = dryer.deviceName.ifBlank { "U 净吹风机" },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.weight(1f),
          )
          if (dryer.qrCode.isNotBlank()) {
            IconButton(
              onClick = { onManualQrSubmit(dryer.qrCode) },
              enabled = !uiState.loading,
              modifier = Modifier.size(32.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "刷新吹风机状态",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
        if (dryer.subDevices.size > 1) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dryer.subDevices.forEach { sub ->
              val isSelected = sub.subDeviceId == dryer.subDeviceId
              FilterChip(
                selected = isSelected,
                onClick = { if (!isSelected) onSelectDryerSubDevice(sub) },
                label = { Text("${sub.displayName} · ${if (sub.isIdle) "空闲" else "使用中"}") },
              )
            }
          }
        }
        if (!dryer.createOrderEnabled && dryer.reason.isNotBlank()) {
          Text(dryer.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        dryer.models.forEach { model ->
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${model.name} (${model.durationMinutes} 分钟)", style = MaterialTheme.typography.bodyMedium)
                Text(
                  text = model.displayPrice.formatYuan(),
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Spacer(modifier = Modifier.width(6.dp))
              val hasPendingDryerOrder = uiState.pendingDryerOrderId != null
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                  onClick = {
                    onRequestConfirm(
                      "确认使用 U 净小票支付",
                      "${dryer.deviceName} · ${model.name}（${model.displayPrice.formatYuan()}）\n确认后将直接从小票余额扣款。",
                    ) { onStartDryerPay(dryer, model, "ticketPay") }
                  },
                  enabled = !uiState.loading && dryer.createOrderEnabled && !hasPendingDryerOrder,
                ) {
                  Text("小票", maxLines = 1, softWrap = false)
                }
                FilledTonalButton(
                  onClick = { onStartDryerPay(dryer, model, "alipay") },
                  enabled = !uiState.loading && dryer.createOrderEnabled && !hasPendingDryerOrder,
                ) {
                  Text("支付宝", maxLines = 1, softWrap = false)
                }
              }
            }
          }
        }
        if (uiState.pendingDryerOrderId != null) {
          Text(
            text = "已有待启动吹风订单，可直接蓝牙启动；如需改选档位请先放弃当前待启动订单。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Button(
            onClick = { onStartDryerBle(dryer, uiState.pendingDryerOrderId) },
            enabled = !uiState.loading,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("蓝牙直连启动吹风机")
          }
          TextButton(
            onClick = { onClearPendingOrder(UjingServiceCategory.DRYER) },
            enabled = !uiState.loading,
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
    OutlinedButton(
      onClick = { onDiagnoseDryerCabinet(diagTargetQr) },
      enabled = !uiState.dryerDiagLoading && !uiState.loading,
      modifier = Modifier.fillMaxWidth(),
    ) {
      if (uiState.dryerDiagLoading) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(6.dp))
        Text("正在采集吹风接口（只读脱敏）…")
      } else {
        Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("诊断已存吹风机接口（只读脱敏）")
      }
    }
  }
  val dryerDiagReport = uiState.dryerDiagReport
  if (dryerDiagReport != null) {
    val clipboardManager = LocalClipboardManager.current
    var copied by remember(dryerDiagReport) { mutableStateOf(false) }
    AlertDialog(
      onDismissRequest = onDismissDryerDiagReport,
      title = { Text("吹风协议诊断报告（已脱敏）", style = MaterialTheme.typography.titleMedium) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "仅执行只读查询（未下单），已自动隐藏手机号与令牌。点下方「一键复制」发给开发者即可精准修复。",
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
                text = dryerDiagReport,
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
            clipboardManager.setText(AnnotatedString(dryerDiagReport))
            copied = true
          },
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(if (copied) "已复制" else "一键复制")
        }
      },
      dismissButton = {
        TextButton(onClick = onDismissDryerDiagReport) { Text("关闭") }
      },
    )
  }
  if (sortedDryers.isNotEmpty()) {
    Text("常用吹风机", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = count.toString(),
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = accent,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
