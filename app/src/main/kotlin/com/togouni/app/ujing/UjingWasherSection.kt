package com.togouni.app.ujing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SwapHoriz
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.UjingWashMode
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
internal fun UjingWasherPageContent(
  uiState: UjingHubState,
  savedDevices: List<UjingDevice>,
  trackedMachines: List<TrackedUjingMachine> = emptyList(),
  onToggleIdleWatch: (UjingDevice) -> Unit = {},
  onReconnectSavedWasher: (UjingDevice) -> Unit,
  onRefreshCategoryOrders: (UjingServiceCategory) -> Unit,
  onSearchStores: (String) -> Unit,
  onOpenStorePicker: () -> Unit,
  onSelectWasherStore: (UjingStoreSummary) -> Unit,
  onStartWasherPay: (UjingDevice, UjingWashMode, String) -> Unit,
  onStartWasherBle: (UjingDevice, String) -> Unit,
  onStartWasherCloud: (String) -> Unit,
  onClearPendingOrder: (UjingServiceCategory) -> Unit,
  onTogglePinDevice: (String) -> Unit,
  onRequestRename: (deviceId: String, currentLabel: String) -> Unit,
  onRequestConfirm: (title: String, message: String, onConfirm: () -> Unit) -> Unit,
  onDeleteDevice: (String) -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  var showWasherStorePicker by rememberSaveable { mutableStateOf(false) }
  var storeKeyword by rememberSaveable { mutableStateOf("") }
  val watchedDeviceIds = remember(trackedMachines) {
    trackedMachines
      .filter { it.active && it.trackMode == UjingTrackMode.IDLE_WATCH }
      .mapTo(HashSet()) { it.deviceId }
  }

  uiState.scannedWasher?.let { washer ->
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
              text = washer.label,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${washer.moduleType.label} · ${washer.statusText.ifBlank { if (washer.createOrderEnabled) "可下单" else "占用中" }}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          val isWatched = washer.deviceId in watchedDeviceIds
          IconButton(onClick = { onToggleIdleWatch(washer) }) {
            Icon(
              imageVector = if (isWatched) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
              contentDescription = if (isWatched) "取消空闲盯梢" else "空闲盯梢（蹲空机）",
              tint = if (isWatched) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(19.dp),
            )
          }
          IconButton(onClick = { onRequestRename(washer.deviceId, washer.label) }) {
            Icon(
              imageVector = Icons.Rounded.Edit,
              contentDescription = "备注洗衣机",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp),
            )
          }
          IconButton(onClick = { onTogglePinDevice(washer.deviceId) }) {
            Icon(
              imageVector = Icons.Rounded.PushPin,
              contentDescription = "收藏设备",
              tint = if (washer.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        if (uiState.washModes.isEmpty()) {
          Text(
            text = if (uiState.loading) {
              "正在拉取洗涤档位与价格…"
            } else {
              "未获取到可用洗涤档位（设备可能正在运行、离线或非洗烘设备），可尝试重新扫码或刷新。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        uiState.washModes.forEach { mode ->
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
                Text(
                  text = "${mode.name} (${mode.durationMinutes} 分钟)",
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Text(
                    text = mode.displayPrice.formatYuan(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                  )
                  if (mode.hasPromotion) {
                    Text(
                      text = MoneyFen(mode.basePriceFen).formatYuan(),
                      style = MaterialTheme.typography.labelSmall.copy(textDecoration = TextDecoration.LineThrough),
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
              Spacer(modifier = Modifier.width(6.dp))
              val hasPendingWasherOrder = uiState.pendingOrderId != null || uiState.unpaidWasherOrder != null
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                  onClick = {
                    onRequestConfirm(
                      "确认使用 U 净小票支付",
                      "${washer.label} · ${mode.name}（${mode.displayPrice.formatYuan()}）\n确认后将直接从小票余额扣款。",
                    ) { onStartWasherPay(washer, mode, "ticketPay") }
                  },
                  enabled = !uiState.loading && washer.createOrderEnabled && !hasPendingWasherOrder,
                ) {
                  Text("小票", maxLines = 1, softWrap = false)
                }
                FilledTonalButton(
                  onClick = { onStartWasherPay(washer, mode, "alipay") },
                  enabled = !uiState.loading && washer.createOrderEnabled && !hasPendingWasherOrder,
                ) {
                  Text("支付宝", maxLines = 1, softWrap = false)
                }
              }
            }
          }
        }
        uiState.unpaidWasherOrder?.let { unpaid ->
          var remainingSec by remember(unpaid.orderId, unpaid.autoCancelAtEpochMs) {
            mutableLongStateOf(((unpaid.autoCancelAtEpochMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L))
          }
          LaunchedEffect(unpaid.orderId, unpaid.autoCancelAtEpochMs) {
            while (remainingSec > 0L) {
              delay(1_000L)
              remainingSec = ((unpaid.autoCancelAtEpochMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            }
          }
          val countdownLabel = String.format(Locale.US, "%02d:%02d", remainingSec / 60L, remainingSec % 60L)
          val resumeMode = uiState.washModes.firstOrNull { it.workModelId == unpaid.workModelId }
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = semantic.warningContainer.copy(alpha = 0.72f),
            contentColor = semantic.onWarningContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "未支付订单 · ${unpaid.modeName}（${MoneyFen(unpaid.amountFen).formatYuan()}）",
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                  modifier = Modifier.weight(1f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(6.dp))
                TguStatusPill(
                  label = if (remainingSec > 0L) "约 $countdownLabel 自动取消" else "预计已超时取消",
                  dotColor = semantic.warning,
                )
              }
              Text(
                text = if (remainingSec > 0L) {
                  "已在 U 净建单但未完成支付；U 净通常会在约 5 分钟内自动取消未支付订单，也可立即手动取消释放机器。"
                } else {
                  "已超过约 5 分钟，U 净服务端通常已自动取消该未支付订单，点击「取消/释放」即可重新下单。"
                },
                style = MaterialTheme.typography.bodySmall,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = {
                    if (remainingSec > 0L) {
                      onRequestConfirm(
                        "取消未支付订单",
                        "将立即通知 U 净撤销「${unpaid.modeName}」未支付订单并释放机器，确认取消？",
                      ) { onClearPendingOrder(UjingServiceCategory.WASHER) }
                    } else {
                      onClearPendingOrder(UjingServiceCategory.WASHER)
                    }
                  },
                  enabled = !uiState.loading,
                  modifier = Modifier.weight(1f),
                ) {
                  Text(if (remainingSec > 0L) "取消订单" else "释放并重选", maxLines = 1, softWrap = false)
                }
                if (remainingSec > 0L && unpaid.orderInfo.isNotBlank() && resumeMode != null) {
                  FilledTonalButton(
                    onClick = { onStartWasherPay(washer, resumeMode, "alipay") },
                    enabled = !uiState.loading,
                    modifier = Modifier.weight(1f),
                  ) {
                    Text("继续支付宝支付", maxLines = 1, softWrap = false)
                  }
                }
              }
            }
          }
        }
        if (uiState.pendingOrderId != null) {
          Text(
            text = "已有待启动订单，可直接启动机器；如需改选模式请先放弃当前待启动订单。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (washer.moduleType.supportsNativeBle) {
            Button(
              onClick = { onStartWasherBle(washer, uiState.pendingOrderId) },
              enabled = !uiState.loading,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("蓝牙直连启动洗衣机")
            }
          } else {
            Button(
              onClick = { onStartWasherCloud(uiState.pendingOrderId) },
              enabled = !uiState.loading,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("云端远程启动洗衣机")
            }
          }
          TextButton(
            onClick = { onClearPendingOrder(UjingServiceCategory.WASHER) },
            enabled = !uiState.loading,
            modifier = Modifier.align(Alignment.End),
          ) {
            Text("放弃待启动订单 / 重新下单")
          }
        }
      }
    }
  }

  val chosenStoreSummary = uiState.nearStores.firstOrNull { it.storeId == uiState.selectedStoreId }
  val effectiveStoreName = uiState.selectedStoreName
    .ifBlank { chosenStoreSummary?.storeName.orEmpty() }
    .ifBlank { if (uiState.nearStores.isEmpty()) "暂未加载到洗衣房" else "请选择常用洗衣房" }
  val hasCategorySlots = uiState.storeDevices.any { it.isCategorySummary }
  val totalIdle = when {
    hasCategorySlots -> uiState.storeDevices.sumOf { it.idleCount }
    uiState.storeDevices.isNotEmpty() -> uiState.storeDevices.count { it.isIdle && it.isOnline }
    chosenStoreSummary != null -> chosenStoreSummary.totalIdleDevices
    else -> 0
  }
  val totalDevices = when {
    hasCategorySlots -> uiState.storeDevices.sumOf { it.totalCount }
    uiState.storeDevices.isNotEmpty() -> uiState.storeDevices.size
    chosenStoreSummary != null -> chosenStoreSummary.totalDeviceCount
    else -> 0
  }

  TguBentoCard {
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
                imageVector = Icons.Rounded.LocalLaundryService,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            }
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = effectiveStoreName,
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            val meta = buildString {
              if (totalDevices > 0) append("实时空闲 $totalIdle / $totalDevices 台")
              else if (uiState.loading) append("正在同步实时空位…")
              else append("点击右侧选择校内洗衣房")
              chosenStoreSummary?.subjectName?.takeIf { it.isNotBlank() }?.let { subj ->
                append(" · $subj")
              }
              chosenStoreSummary?.distanceMeters?.takeIf { it > 0 }?.let { dist ->
                append(" · 约 ${dist} 米")
              }
            }
            Text(
              text = meta,
              style = MaterialTheme.typography.bodySmall,
              color = if (totalIdle > 0) semantic.success else MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        Spacer(modifier = Modifier.width(8.dp))
        FilledTonalButton(
          onClick = {
            onOpenStorePicker()
            showWasherStorePicker = true
          },
          enabled = !uiState.loading,
          shape = RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
          Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("切换楼栋", maxLines = 1, softWrap = false)
        }
      }

      when {
        uiState.storeDevices.isNotEmpty() && hasCategorySlots -> {
          uiState.storeDevices.chunked(2).forEach { pair ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              pair.forEach { slot ->
                val accent = when {
                  slot.idleCount > 0 -> semantic.success
                  slot.totalCount > 0 -> semantic.warning
                  else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val slotWatchId = slot.deviceId.ifBlank { "${uiState.selectedStoreId}_${slot.deviceTypeId}" }
                val isSlotWatched = slotWatchId in watchedDeviceIds
                val canWatchSlot = (slot.idleCount == 0 && slot.totalCount > 0) || isSlotWatched
                Surface(
                  shape = RoundedCornerShape(16.dp),
                  color = MaterialTheme.colorScheme.surfaceContainerLow,
                  contentColor = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.weight(1f),
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(IntrinsicSize.Min)
                      .padding(horizontal = 10.dp, vertical = 10.dp),
                  ) {
                    Box(
                      modifier = Modifier
                        .width(3.5.dp)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(accent),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(
                      modifier = Modifier.weight(1f),
                      verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        Text(
                          text = slot.deviceTypeName.ifBlank { slot.deviceName },
                          style = MaterialTheme.typography.labelMedium,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                          modifier = Modifier.weight(1f),
                        )
                        if (canWatchSlot) {
                          IconButton(
                            onClick = {
                              onToggleIdleWatch(
                                UjingDevice(
                                  deviceId = slotWatchId,
                                  qrCode = "",
                                  label = "$effectiveStoreName · ${slot.deviceTypeName.ifBlank { slot.deviceName }}",
                                  storeId = uiState.selectedStoreId,
                                  serviceCategory = UjingServiceCategory.WASHER,
                                ),
                              )
                            },
                            modifier = Modifier.size(26.dp),
                          ) {
                            Icon(
                              imageVector = if (isSlotWatched) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                              contentDescription = if (isSlotWatched) "取消空闲盯梢" else "满员盯梢",
                              tint = if (isSlotWatched) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                              modifier = Modifier.size(16.dp),
                            )
                          }
                        }
                      }
                      Text(
                        text = "空闲 ${slot.idleCount} / ${slot.totalCount}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = accent,
                      )
                      Text(
                        text = when {
                          isSlotWatched -> "已开启空闲盯梢"
                          slot.idleCount > 0 -> "可直接扫码使用"
                          slot.remainMinutes > 0 -> "预计等待约 ${slot.remainMinutes} 分钟"
                          else -> "当前暂满 · 点铃铛盯梢"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSlotWatched) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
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
        }
        uiState.storeDevices.isNotEmpty() -> {
          uiState.storeDevices.forEach { slot ->
            val isSlotWatched = slot.deviceId in watchedDeviceIds
            val showWatchBtn = (!slot.isIdle && slot.isOnline) || isSlotWatched
            val slotAccent = when {
              !slot.isOnline -> MaterialTheme.colorScheme.outline
              slot.isIdle -> semantic.success
              else -> semantic.warning
            }
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              contentColor = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(IntrinsicSize.Min)
                  .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  modifier = Modifier
                    .width(3.5.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(slotAccent),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = slot.deviceName.ifBlank { "${slot.deviceTypeName} #${slot.deviceNo}" },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  )
                  Text(
                    text = "${slot.deviceTypeName} · ${slot.moduleType.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  TguStatusPill(
                    label = when {
                      !slot.isOnline -> "离线"
                      slot.isIdle -> "空闲"
                      slot.remainMinutes > 0 -> "剩 ${slot.remainMinutes} 分"
                      else -> "使用中"
                    },
                    dotColor = if (slot.isIdle && slot.isOnline) semantic.success else semantic.warning,
                  )
                  if (showWatchBtn && slot.deviceId.isNotBlank()) {
                    IconButton(
                      onClick = {
                        onToggleIdleWatch(
                          UjingDevice(
                            deviceId = slot.deviceId,
                            qrCode = "",
                            label = slot.deviceName.ifBlank { "$effectiveStoreName #${slot.deviceNo}" },
                            storeId = uiState.selectedStoreId,
                            serviceCategory = UjingServiceCategory.WASHER,
                          ),
                        )
                      },
                      modifier = Modifier.size(34.dp),
                    ) {
                      Icon(
                        imageVector = if (isSlotWatched) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        contentDescription = if (isSlotWatched) "取消空闲盯梢" else "空闲盯梢",
                        tint = if (isSlotWatched) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                  }
                }
              }
            }
          }
        }
        uiState.loading -> {
          Row(
            modifier = Modifier.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(
              text = "正在拉取该洗衣房实时空位…",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        else -> {
          Text(
            text = "当前洗衣房暂无可展示机型，点击「切换楼栋」查看其他宿舍洗衣房或点击右上角刷新。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }

  val savedWashers = savedDevices
    .filter { it.serviceCategory == UjingServiceCategory.WASHER }
    .sortedWith(compareByDescending<UjingDevice> { it.pinned }.thenByDescending { it.updatedAtEpochMs })
  if (savedWashers.isNotEmpty()) {
    Text("常用洗衣机管理", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    savedWashers.forEach { dev ->
      SavedDeviceManageRow(
        device = dev,
        actionHint = "点击选档",
        isIdleWatched = dev.deviceId in watchedDeviceIds,
        onToggleIdleWatch = { onToggleIdleWatch(dev) },
        onReconnect = { onReconnectSavedWasher(dev) },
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
    title = "最近洗烘账单",
    orders = uiState.recentOrdersByCategory[UjingServiceCategory.WASHER].orEmpty(),
    loading = uiState.ordersLoadingCategory == UjingServiceCategory.WASHER,
    onRefresh = { onRefreshCategoryOrders(UjingServiceCategory.WASHER) },
  )

  if (showWasherStorePicker) {
    UjingWasherStorePickerDialog(
      uiState = uiState,
      storeKeyword = storeKeyword,
      onKeywordChange = { storeKeyword = it },
      onSearchStores = onSearchStores,
      onSelectStore = { store ->
        showWasherStorePicker = false
        onSelectWasherStore(store)
      },
      onDismiss = { showWasherStorePicker = false },
    )
  }
}

@Composable
private fun UjingWasherStorePickerDialog(
  uiState: UjingHubState,
  storeKeyword: String,
  onKeywordChange: (String) -> Unit,
  onSearchStores: (String) -> Unit,
  onSelectStore: (UjingStoreSummary) -> Unit,
  onDismiss: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  val trimmedQuery = storeKeyword.trim()
  val normalizedQuery = remember(trimmedQuery) {
    trimmedQuery
      .replace('－', '-')
      .replace('—', '-')
      .replace('–', '-')
      .filterNot(Char::isWhitespace)
  }
  val filteredStores = remember(uiState.nearStores, trimmedQuery, normalizedQuery) {
    if (trimmedQuery.isBlank()) {
      uiState.nearStores
    } else {
      uiState.nearStores.filter { store ->
        val normName = store.storeName
          .replace('－', '-')
          .replace('—', '-')
          .replace('–', '-')
          .filterNot(Char::isWhitespace)
        val normSubj = store.subjectName
          .replace('－', '-')
          .replace('—', '-')
          .replace('–', '-')
          .filterNot(Char::isWhitespace)
        store.storeName.contains(trimmedQuery, ignoreCase = true) ||
          store.subjectName.contains(trimmedQuery, ignoreCase = true) ||
          (normalizedQuery.isNotBlank() && (
            normName.contains(normalizedQuery, ignoreCase = true) ||
              normSubj.contains(normalizedQuery, ignoreCase = true)
            ))
      }
    }
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("选择常用洗衣房") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = storeKeyword,
            onValueChange = onKeywordChange,
            placeholder = { Text("搜楼栋（如 东苑1-1-3 / 西苑）") },
            singleLine = true,
            trailingIcon = if (storeKeyword.isNotEmpty()) {
              {
                IconButton(
                  onClick = {
                    onKeywordChange("")
                    onSearchStores("")
                  },
                ) {
                  Icon(Icons.Rounded.Close, contentDescription = "清空并恢复全校列表", modifier = Modifier.size(18.dp))
                }
              }
            } else {
              null
            },
            modifier = Modifier.weight(1f),
          )
          FilledTonalButton(
            onClick = { onSearchStores(storeKeyword.trim()) },
            enabled = !uiState.storesLoading,
          ) {
            if (uiState.storesLoading) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
              Text("搜索")
            }
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = when {
              uiState.storesLoading && uiState.nearStores.isEmpty() -> "正在按需拉取天工大全部楼栋…"
              uiState.storesLoading -> "正在后台更新全校楼栋（当前 ${filteredStores.size} 个）…"
              uiState.nearStores.isEmpty() -> "点击右侧「刷新全校」拉取全部楼栋"
              trimmedQuery.isBlank() -> "已聚合天工大全部主体 · 共 ${filteredStores.size} 个洗衣房"
              else -> "匹配 ${filteredStores.size} / ${uiState.nearStores.size} 个（点「搜索」联网深搜）"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
          )
          if (!uiState.storesLoading) {
            TextButton(onClick = {
              onKeywordChange("")
              onSearchStores("")
            }) {
              Text("刷新全校", style = MaterialTheme.typography.labelSmall)
            }
          }
        }
        if (filteredStores.isEmpty()) {
          Text(
            text = if (uiState.storesLoading) "正在搜索全校洗衣房…" else "未找到匹配洗衣房，请点击「搜索」联网查询或「刷新全校」",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            items(filteredStores, key = { it.storeId }) { store ->
              val isPicked = store.storeId == uiState.selectedStoreId
              val storeIdle = store.totalIdleDevices
              val storeTotal = store.totalDeviceCount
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
                  .clickable { onSelectStore(store) },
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
                    val detailMeta = buildString {
                      if (store.subjectName.isNotBlank()) {
                        append(store.subjectName.trim())
                      }
                      val tagPart = if (store.deviceTags.isNotEmpty()) {
                        store.deviceTags.take(2).joinToString(" · ") { "${it.deviceTypeName} ${it.idleCount}/${it.totalCount}" }
                      } else if (store.distanceMeters > 0) {
                        "约 ${store.distanceMeters} 米"
                      } else {
                        ""
                      }
                      if (tagPart.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(tagPart)
                      }
                    }
                    if (detailMeta.isNotBlank()) {
                      Text(
                        text = detailMeta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                  }
                  Spacer(modifier = Modifier.width(6.dp))
                  TguStatusPill(
                    label = if (storeTotal > 0) "空 $storeIdle/$storeTotal" else "查看",
                    dotColor = if (storeIdle > 0) semantic.success else semantic.warning,
                  )
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("关闭") }
    },
  )
}
