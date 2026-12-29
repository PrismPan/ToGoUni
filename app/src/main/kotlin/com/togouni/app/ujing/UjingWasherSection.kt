package com.togouni.app.ujing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.UjingWashMode
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.theme.MochiTheme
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
  var showWasherStorePicker by rememberSaveable { mutableStateOf(false) }
  var storeKeyword by rememberSaveable { mutableStateOf("") }
  val watchedDeviceIds = remember(trackedMachines) {
    trackedMachines
      .filter { it.active && it.trackMode == UjingTrackMode.IDLE_WATCH }
      .mapTo(HashSet()) { it.deviceId }
  }

  uiState.scannedWasher?.let { washer ->
    val isWatched = washer.deviceId in watchedDeviceIds
    val hasPendingWasherOrder = uiState.pendingOrderId != null || uiState.unpaidWasherOrder != null

    TguMochiListSection(header = "已识别设备") {
      TguMochiListRow(
        title = washer.label,
        subtitle = "${washer.moduleType.label} · ${washer.statusText.ifBlank { if (washer.createOrderEnabled) "可下单" else "占用中" }}",
        status = if (!washer.createOrderEnabled) {
          { TguMochiStatusChip(text = "占用中", tone = TguMochiTone.WARNING) }
        } else {
          null
        },
        trailing = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            MochiIconButton(
              onClick = { onToggleIdleWatch(washer) },
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Text,
            ) {
              TguIcon(
                name = if (isWatched) TguIconNames.BELL else TguIconNames.BELL_OFF,
                contentDescription = if (isWatched) "取消空闲盯梢" else "空闲盯梢（蹲空机）",
                tint = if (isWatched) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
                size = 18.dp,
              )
            }
            MochiIconButton(
              onClick = { onRequestRename(washer.deviceId, washer.label) },
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Text,
            ) {
              TguIcon(
                name = TguIconNames.EDIT,
                contentDescription = "备注洗衣机",
                tint = MochiTheme.colorScheme.onSurfaceVariant,
                size = 18.dp,
              )
            }
            MochiIconButton(
              onClick = { onTogglePinDevice(washer.deviceId) },
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Text,
            ) {
              TguIcon(
                name = TguIconNames.PIN,
                contentDescription = "收藏设备",
                tint = if (washer.pinned) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
                size = 18.dp,
              )
            }
          }
        },
      )

      if (uiState.washModes.isEmpty()) {
        TguMochiListRow(
          title = if (uiState.loading) "正在拉取洗涤档位与价格…" else "暂无可用洗涤档位",
          subtitle = if (uiState.loading) null else "设备可能正在运行、离线或非洗烘设备，可尝试重新扫码或刷新",
          loading = uiState.loading,
        )
      } else {
        uiState.washModes.forEach { mode ->
          val priceSubtitle = if (mode.hasPromotion) {
            "${mode.displayPrice.formatYuan()}（原价 ${MoneyFen(mode.basePriceFen).formatYuan()}） · ${mode.durationMinutes} 分钟"
          } else {
            "${mode.displayPrice.formatYuan()} · ${mode.durationMinutes} 分钟"
          }
          TguMochiListRow(
            title = mode.name,
            subtitle = priceSubtitle,
            trailing = {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MochiButton(
                  onClick = {
                    onRequestConfirm(
                      "确认使用 U 净小票支付",
                      "${washer.label} ${mode.name}（${mode.displayPrice.formatYuan()}）\n确认后将直接从小票余额扣款。",
                    ) { onStartWasherPay(washer, mode, "ticketPay") }
                  },
                  enabled = !uiState.loading && washer.createOrderEnabled && !hasPendingWasherOrder,
                  style = MochiButtonStyle.Tonal,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                  Text("小票", maxLines = 1, softWrap = false)
                }
                MochiButton(
                  onClick = { onStartWasherPay(washer, mode, "alipay") },
                  enabled = !uiState.loading && washer.createOrderEnabled && !hasPendingWasherOrder,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                  Text("支付宝", maxLines = 1, softWrap = false)
                }
              }
            },
          )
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

      TguMochiListSection(
        header = "未支付订单",
        footer = if (remainingSec > 0L) {
          "已在 U 净建单但未完成支付；约 5 分钟内会自动取消，也可立即手动取消释放机器。"
        } else {
          "已超过约 5 分钟，U 净服务端通常已自动取消，点击「释放并重选」即可重新下单。"
        },
      ) {
        TguMochiListRow(
          title = unpaid.modeName,
          value = MoneyFen(unpaid.amountFen).formatYuan(),
          status = {
            TguMochiStatusChip(
              text = if (remainingSec > 0L) "约 $countdownLabel 取消" else "预计已超时",
              tone = TguMochiTone.WARNING,
            )
          },
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
            MochiButton(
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
              style = MochiButtonStyle.Tonal,
              modifier = Modifier.weight(1f),
            ) {
              Text(if (remainingSec > 0L) "取消订单" else "释放并重选", maxLines = 1, softWrap = false)
            }
            if (remainingSec > 0L && unpaid.orderInfo.isNotBlank() && resumeMode != null) {
              MochiButton(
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
      TguMochiListSection(
        header = "待启动订单",
        footer = "已有待启动订单，可直接启动机器；如需改选模式请先放弃当前待启动订单。",
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (washer.moduleType.supportsNativeBle) {
            MochiButton(
              onClick = { onStartWasherBle(washer, uiState.pendingOrderId) },
              enabled = !uiState.loading,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("蓝牙直连启动洗衣机", maxLines = 1, softWrap = false)
            }
          } else {
            MochiButton(
              onClick = { onStartWasherCloud(uiState.pendingOrderId) },
              enabled = !uiState.loading,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("云端远程启动洗衣机", maxLines = 1, softWrap = false)
            }
          }
          MochiButton(
            onClick = { onClearPendingOrder(UjingServiceCategory.WASHER) },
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
  val storeMeta = buildString {
    if (totalDevices > 0) append("实时空闲 $totalIdle / $totalDevices 台")
    else if (uiState.loading) append("正在同步实时空位…")
    else append("点击选择校内洗衣房")
    chosenStoreSummary?.subjectName?.takeIf { it.isNotBlank() }?.let { subj ->
      append(" · $subj")
    }
    chosenStoreSummary?.distanceMeters?.takeIf { it > 0 }?.let { dist ->
      append(" · 约 ${dist}m")
    }
  }

  TguMochiListSection(header = "洗衣房实时雷达") {
    TguMochiListRow(
      title = effectiveStoreName,
      subtitle = storeMeta,
      leading = {
        TguIcon(
          name = TguIconNames.UJING_WASHER,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 20.dp,
        )
      },
      leadingStyle = MochiListLeadingStyle.Symbol,
      value = "切换楼栋",
      chevron = true,
      enabled = !uiState.loading,
      onClick = {
        onOpenStorePicker()
        showWasherStorePicker = true
      },
    )

    when {
      uiState.storeDevices.isNotEmpty() && hasCategorySlots -> {
        uiState.storeDevices.forEach { slot ->
          val slotWatchId = slot.deviceId.ifBlank { "${uiState.selectedStoreId}_${slot.deviceTypeId}" }
          val isSlotWatched = slotWatchId in watchedDeviceIds
          val canWatchSlot = (slot.idleCount == 0 && slot.totalCount > 0) || isSlotWatched
          val slotName = slot.deviceTypeName.ifBlank { slot.deviceName }
          val slotHint = when {
            isSlotWatched -> "已开启空闲盯梢"
            slot.idleCount > 0 -> "可直接扫码使用"
            slot.remainMinutes > 0 -> "预计等待约 ${slot.remainMinutes} 分钟"
            else -> "当前暂满 · 点铃铛盯梢"
          }
          TguMochiListRow(
            title = slotName,
            subtitle = slotHint,
            value = "空 ${slot.idleCount}/${slot.totalCount}",
            status = when {
              isSlotWatched -> {
                { TguMochiStatusChip(text = "盯梢中", tone = TguMochiTone.PRIMARY) }
              }
              slot.idleCount == 0 && slot.totalCount > 0 -> {
                { TguMochiStatusChip(text = "暂满", tone = TguMochiTone.WARNING) }
              }
              else -> null
            },
            trailing = if (canWatchSlot) {
              {
                MochiIconButton(
                  onClick = {
                    onToggleIdleWatch(
                      UjingDevice(
                        deviceId = slotWatchId,
                        qrCode = "",
                        label = "$effectiveStoreName $slotName",
                        storeId = uiState.selectedStoreId,
                        serviceCategory = UjingServiceCategory.WASHER,
                      ),
                    )
                  },
                  size = MochiButtonDefaults.IconSizeSmall,
                  style = MochiButtonStyle.Text,
                ) {
                  TguIcon(
                    name = if (isSlotWatched) TguIconNames.BELL else TguIconNames.BELL_OFF,
                    contentDescription = if (isSlotWatched) "取消空闲盯梢" else "满员盯梢",
                    tint = if (isSlotWatched) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
                    size = 18.dp,
                  )
                }
              }
            } else {
              null
            },
          )
        }
      }
      uiState.storeDevices.isNotEmpty() -> {
        uiState.storeDevices.forEach { slot ->
          val isSlotWatched = slot.deviceId in watchedDeviceIds
          val showWatchBtn = (!slot.isIdle && slot.isOnline) || isSlotWatched
          val statusChip: (@Composable () -> Unit)? = when {
            !slot.isOnline -> {
              { TguMochiStatusChip(text = "离线", tone = TguMochiTone.ERROR) }
            }
            isSlotWatched -> {
              { TguMochiStatusChip(text = "盯梢中", tone = TguMochiTone.PRIMARY) }
            }
            !slot.isIdle -> {
              {
                TguMochiStatusChip(
                  text = if (slot.remainMinutes > 0) "剩 ${slot.remainMinutes} 分" else "使用中",
                  tone = TguMochiTone.WARNING,
                )
              }
            }
            else -> null
          }
          TguMochiListRow(
            title = slot.deviceName.ifBlank { "${slot.deviceTypeName} #${slot.deviceNo}" },
            subtitle = "${slot.deviceTypeName} · ${slot.moduleType.label}",
            value = if (slot.isOnline && slot.isIdle && !isSlotWatched) "空闲" else null,
            status = statusChip,
            trailing = if (showWatchBtn && slot.deviceId.isNotBlank()) {
              {
                MochiIconButton(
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
                  size = MochiButtonDefaults.IconSizeSmall,
                  style = MochiButtonStyle.Text,
                ) {
                  TguIcon(
                    name = if (isSlotWatched) TguIconNames.BELL else TguIconNames.BELL_OFF,
                    contentDescription = if (isSlotWatched) "取消空闲盯梢" else "空闲盯梢",
                    tint = if (isSlotWatched) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
                    size = 18.dp,
                  )
                }
              }
            } else {
              null
            },
          )
        }
      }
      uiState.loading -> {
        TguMochiListRow(
          title = "正在拉取该洗衣房实时空位…",
          loading = true,
        )
      }
      else -> {
        TguMochiListRow(
          title = "当前洗衣房暂无可展示机型",
          subtitle = "点击上方切换楼栋查看其他宿舍洗衣房，或点击右上角刷新",
        )
      }
    }
  }

  val savedWashers = savedDevices
    .filter { it.serviceCategory == UjingServiceCategory.WASHER }
    .sortedWith(compareByDescending<UjingDevice> { it.pinned }.thenByDescending { it.updatedAtEpochMs })
  if (savedWashers.isNotEmpty()) {
    TguMochiListSection(header = "常用洗衣机") {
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
  }

  UjingRecentOrdersCard(
    title = "最近洗烘账单",
    orders = uiState.recentOrdersByCategory[UjingServiceCategory.WASHER].orEmpty(),
    loading = uiState.ordersLoadingCategory == UjingServiceCategory.WASHER,
    onRefresh = { onRefreshCategoryOrders(UjingServiceCategory.WASHER) },
  )

  if (showWasherStorePicker) {
    UjingWasherStorePickerSheet(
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
private fun UjingWasherStorePickerSheet(
  uiState: UjingHubState,
  storeKeyword: String,
  onKeywordChange: (String) -> Unit,
  onSearchStores: (String) -> Unit,
  onSelectStore: (UjingStoreSummary) -> Unit,
  onDismiss: () -> Unit,
) {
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

  TguMochiSheet(
    visible = true,
    title = "选择常用洗衣房",
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Large,
    actions = {
      if (!uiState.storesLoading) {
        MochiBarButton(
          text = "刷新全校",
          onClick = {
            onKeywordChange("")
            onSearchStores("")
          },
        )
      }
    },
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        MochiSearchBar(
          query = storeKeyword,
          onQueryChange = onKeywordChange,
          placeholder = "搜楼栋（如 东苑1-1-3 / 西苑）",
          onSearch = { onSearchStores(storeKeyword.trim()) },
          onCancel = {
            onKeywordChange("")
            onSearchStores("")
          },
          modifier = Modifier.weight(1f),
        )
        MochiButton(
          onClick = { onSearchStores(storeKeyword.trim()) },
          enabled = !uiState.storesLoading,
          style = MochiButtonStyle.Tonal,
        ) {
          if (uiState.storesLoading) {
            MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
          } else {
            Text("搜索", maxLines = 1, softWrap = false)
          }
        }
      }

      Text(
        text = when {
          uiState.storesLoading && uiState.nearStores.isEmpty() -> "正在按需拉取天工大全部楼栋…"
          uiState.storesLoading -> "正在后台更新全校楼栋（当前 ${filteredStores.size} 个）…"
          uiState.nearStores.isEmpty() -> "点击右上角「刷新全校」拉取全部楼栋"
          trimmedQuery.isBlank() -> "已聚合天工大全部主体，共 ${filteredStores.size} 个洗衣房"
          else -> "匹配 ${filteredStores.size} / ${uiState.nearStores.size} 个（点「搜索」联网深搜）"
        },
        style = MochiTheme.textStyles.labelSmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )

      if (filteredStores.isEmpty()) {
        TguMochiListCard(showDividers = false) {
          TguMochiListRow(
            title = if (uiState.storesLoading) "正在搜索全校洗衣房…" else "未找到匹配洗衣房",
            subtitle = if (uiState.storesLoading) null else "请点击「搜索」联网查询或右上角「刷新全校」",
            loading = uiState.storesLoading,
          )
        }
      } else {
        TguMochiListCard(showDividers = false) {
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 380.dp),
            flingBehavior = MochiScrollDefaults.flingBehavior(),
          ) {
            itemsIndexed(filteredStores, key = { _, it -> it.storeId }) { idx, store ->
              val isPicked = store.storeId == uiState.selectedStoreId
              val storeIdle = store.totalIdleDevices
              val storeTotal = store.totalDeviceCount
              val detailMeta = buildString {
                if (store.subjectName.isNotBlank()) {
                  append(store.subjectName.trim())
                }
                val tagPart = if (store.deviceTags.isNotEmpty()) {
                  store.deviceTags.take(2).joinToString(" · ") { "${it.deviceTypeName} ${it.idleCount}/${it.totalCount}" }
                } else if (store.distanceMeters > 0) {
                  "约 ${store.distanceMeters}m"
                } else {
                  ""
                }
                if (tagPart.isNotBlank()) {
                  if (isNotEmpty()) append(" · ")
                  append(tagPart)
                }
              }
              TguMochiListRow(
                title = store.storeName,
                subtitle = detailMeta.takeIf { it.isNotBlank() },
                value = if (storeTotal > 0) "空 $storeIdle/$storeTotal" else "查看",
                status = if (storeTotal > 0 && storeIdle == 0) {
                  { TguMochiStatusChip(text = "暂满", tone = TguMochiTone.WARNING) }
                } else {
                  null
                },
                checked = isPicked,
                onClick = { onSelectStore(store) },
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
}
