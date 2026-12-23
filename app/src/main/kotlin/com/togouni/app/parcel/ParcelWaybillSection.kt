package com.togouni.app.parcel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ParcelHubState
import com.togouni.app.hub.TguParcelActions
import com.togouni.app.hub.WaybillTrackFeedback
import com.togouni.core.designsystem.components.LocalTguSheetDismiss
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguModalBottomSheet
import com.togouni.core.designsystem.components.TguSheetHeightMode
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelTrackingEvent
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.ParcelWaybillStatus
import com.togouni.core.model.protocol.ParcelPickupParser
import com.togouni.core.model.protocol.ParcelTrackingParser

private const val WAYBILL_AUTO_SYNC_COOLDOWN_MS = 3 * 60 * 1000L

private val SELECTABLE_CARRIERS = listOf(
  ParcelCarrier.SF,
  ParcelCarrier.ZTO,
  ParcelCarrier.YTO,
  ParcelCarrier.STO,
  ParcelCarrier.YUNDA,
  ParcelCarrier.JD,
  ParcelCarrier.JT,
  ParcelCarrier.EMS,
  ParcelCarrier.POST,
  ParcelCarrier.DEPPON,
  ParcelCarrier.CAINIAO,
)

@Composable
internal fun ParcelWaybillTab(
  hubState: ParcelHubState,
  waybills: List<ParcelWaybill>,
  bottomContentPadding: Dp,
  actions: TguParcelActions,
  onShowBanner: (String) -> Unit,
  onOpenAddWaybillDialog: () -> Unit,
) {
  val context = LocalContext.current
  val view = LocalView.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val activeWaybills = remember(waybills) { waybills.filter { !it.isArchived } }
  val archivedWaybills = remember(waybills) { waybills.filter { it.isArchived } }
  var showArchived by remember { mutableStateOf(false) }
  var selectedWaybillNumber by remember { mutableStateOf<String?>(null) }
  var autoSyncEnabled by remember { mutableStateOf(ParcelIdentityLauncher.isWaybillAutoSyncEnabled(context)) }
  var resumeNonce by remember { mutableIntStateOf(0) }
  var hasCheckedInitialAutoSync by remember { mutableStateOf(false) }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) resumeNonce++
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  // Mirror Pickup tab's smart automatic sync:
  // 1) Initial entry after 650ms transition settle (3-min cooldown, or immediate if any waybill was never checked)
  // 2) Returning via ON_RESUME triggers silent refresh once cooldown has elapsed
  LaunchedEffect(resumeNonce, autoSyncEnabled, activeWaybills.size) {
    if (!autoSyncEnabled || activeWaybills.isEmpty() || hubState.isRefreshingAllWaybills) {
      hasCheckedInitialAutoSync = true
      return@LaunchedEffect
    }
    val elapsed = System.currentTimeMillis() - ParcelIdentityLauncher.getWaybillLastSyncTimestampMs(context)
    val hasUnchecked = activeWaybills.any { it.lastCheckedAtEpochMs == 0L }
    if (!hasCheckedInitialAutoSync) {
      hasCheckedInitialAutoSync = true
      if (elapsed >= WAYBILL_AUTO_SYNC_COOLDOWN_MS || hasUnchecked) {
        delay(650L)
        if (!hubState.isRefreshingAllWaybills) {
          ParcelIdentityLauncher.markWaybillSyncedNow(context)
          actions.onRefreshAllWaybills(true)
        }
      }
    } else if (elapsed >= WAYBILL_AUTO_SYNC_COOLDOWN_MS) {
      delay(450L)
      if (!hubState.isRefreshingAllWaybills) {
        ParcelIdentityLauncher.markWaybillSyncedNow(context)
        actions.onRefreshAllWaybills(true)
      }
    }
  }

  val animatedActiveCount by animateIntAsState(
    targetValue = activeWaybills.size,
    animationSpec = tween(durationMillis = 360),
    label = "waybillActiveCount",
  )

  val autoBg by animateColorAsState(
    targetValue = if (autoSyncEnabled) {
      MaterialTheme.colorScheme.secondaryContainer
    } else {
      MaterialTheme.colorScheme.surfaceContainerHigh
    },
    label = "waybill_auto_sync_bg",
  )
  val autoFg by animateColorAsState(
    targetValue = if (autoSyncEnabled) {
      MaterialTheme.colorScheme.onSecondaryContainer
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    },
    label = "waybill_auto_sync_fg",
  )

  val selectedWaybill = remember(waybills, selectedWaybillNumber) {
    selectedWaybillNumber?.let { no -> waybills.firstOrNull { it.waybillNumber == no } }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(
      start = 16.dp,
      end = 16.dp,
      top = 12.dp,
      bottom = bottomContentPadding + 20.dp,
    ),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Expressive Waybill Hero & Action Card
    item(key = "waybill_action_bar") {
      TguBentoCard(contentPadding = 18.dp) {
        if (hubState.isRefreshingAllWaybills) {
          LinearProgressIndicator(
            modifier = Modifier
              .fillMaxWidth()
              .padding(bottom = 12.dp)
              .height(2.dp)
              .clip(CircleShape),
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "在途运单",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Surface(
                shape = CircleShape,
                color = autoBg,
                contentColor = autoFg,
                modifier = Modifier
                  .clip(CircleShape)
                  .clickable {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    val next = !autoSyncEnabled
                    autoSyncEnabled = next
                    ParcelIdentityLauncher.setWaybillAutoSyncEnabled(context, next)
                    onShowBanner(if (next) "已开启物流自动同步" else "已切为仅手动同步")
                  },
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    imageVector = if (autoSyncEnabled) Icons.Rounded.AutoMode else Icons.Rounded.SyncDisabled,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                  )
                  Text(
                    text = if (autoSyncEnabled) "自动" else "手动",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                  )
                }
              }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Bottom) {
              Text(
                text = "$animatedActiveCount",
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.primary,
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "件追踪中",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 5.dp),
              )
            }
            Text(
              text = when {
                hubState.isRefreshingAllWaybills -> "正在同步在途运单最新轨迹…"
                autoSyncEnabled -> "进页自动同步 · 可随时手动刷新"
                else -> "当前仅手动同步"
              },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.outline,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (activeWaybills.isNotEmpty()) {
              FilledTonalButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  if (hubState.isRefreshingAllWaybills) {
                    actions.onCancelRefreshAllWaybills()
                  } else {
                    ParcelIdentityLauncher.markWaybillSyncedNow(context)
                    actions.onRefreshAllWaybills(false)
                  }
                },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              ) {
                if (hubState.isRefreshingAllWaybills) {
                  Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = "停止同步",
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("停止", style = MaterialTheme.typography.labelLarge)
                } else {
                  Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = "立即同步",
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("立即同步", style = MaterialTheme.typography.labelLarge)
                }
              }
            }
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(44.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.LocalShipping,
                  contentDescription = null,
                  modifier = Modifier.size(22.dp),
                )
              }
            }
          }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              actions.onRequestScanWaybill()
            },
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
          ) {
            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("扫码录入")
          }
          FilledTonalButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onOpenAddWaybillDialog()
            },
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("输入单号")
          }
        }
      }
    }

    if (activeWaybills.isEmpty()) {
      item(key = "waybill_empty") {
        TguBentoCard(contentPadding = 28.dp) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Text(
              text = "暂无在途运单",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = "自动识别顺丰/中通/圆通/申通/韵达/京东/极兔/邮政单号，录入后自动查询并缓存最新轨迹",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
          }
        }
      }
    } else {
      items(activeWaybills, key = { it.waybillNumber }) { wb ->
        val isRefreshing = wb.waybillNumber in hubState.refreshingWaybills
        val displayStatus = remember(wb.status, wb.eventsJson, wb.isArchived) {
          resolveDisplayStatus(wb)
        }
        val displaySummary = remember(wb.latestSummary, wb.eventsJson) {
          resolveDisplaySummary(wb)
        }
        val statusColor = waybillStatusDotColor(displayStatus)
        TguBentoCard(
          contentPadding = 16.dp,
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectedWaybillNumber = wb.waybillNumber
            if (wb.lastCheckedAtEpochMs == 0L && !isRefreshing) {
              actions.onRefreshWaybill(wb.waybillNumber, null, "")
            }
          },
        ) {
          if (isRefreshing) {
            LinearProgressIndicator(
              modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .height(2.dp)
                .clip(CircleShape),
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = MaterialTheme.colorScheme.primaryContainer,
                  contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                  Text(
                    text = wb.carrier.displayName,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                  )
                }
                TguStatusPill(
                  label = displayStatus.displayName,
                  dotColor = statusColor,
                  containerColor = statusColor.copy(alpha = 0.14f),
                  contentColor = MaterialTheme.colorScheme.onSurface,
                )
              }
              Spacer(modifier = Modifier.height(8.dp))
              Text(
                text = wb.waybillNumber,
                style = MaterialTheme.typography.titleMedium.copy(
                  fontFamily = FontFamily.Monospace,
                  fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (wb.label.isNotBlank() && wb.label != wb.carrier.displayName) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                  text = wb.label,
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = displaySummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              if (wb.lastCheckedAtEpochMs > 0L) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                  text = formatRelativeCheckTime(wb.lastCheckedAtEpochMs),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.outline,
                )
              }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onRefreshWaybill(wb.waybillNumber, null, "")
                },
                enabled = !isRefreshing,
              ) {
                if (isRefreshing) {
                  CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                  )
                } else {
                  Icon(Icons.Rounded.Refresh, contentDescription = "刷新轨迹")
                }
              }
              IconButton(
                onClick = {
                  copyWaybillToClipboard(context, wb.waybillNumber)
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onShowBanner("已复制运单号")
                },
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "复制单号")
              }
            }
          }
        }
      }
    }

    if (archivedWaybills.isNotEmpty()) {
      item(key = "waybill_archived_header") {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier
            .fillMaxWidth()
            .clickable { showArchived = !showArchived },
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "已归档运单 (${archivedWaybills.size})",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
              imageVector = if (showArchived) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
      if (showArchived) {
        items(archivedWaybills.take(20), key = { "arch_${it.waybillNumber}" }) { wb ->
          TguBentoCard(
            contentPadding = 14.dp,
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              selectedWaybillNumber = wb.waybillNumber
            },
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "${wb.carrier.displayName} · ${wb.waybillNumber}",
                  style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                if (wb.latestSummary.isNotBlank()) {
                  Spacer(modifier = Modifier.height(2.dp))
                  Text(
                    text = wb.latestSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
              Row {
                IconButton(onClick = { actions.onSetWaybillArchived(wb.waybillNumber, false) }) {
                  Icon(Icons.Rounded.Restore, contentDescription = "恢复")
                }
                IconButton(onClick = { actions.onDeleteWaybill(wb.waybillNumber) }) {
                  Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除")
                }
              }
            }
          }
        }
      }
    }
  }

  if (selectedWaybill != null) {
    ParcelWaybillDetailSheet(
      waybill = selectedWaybill,
      isRefreshing = selectedWaybill.waybillNumber in hubState.refreshingWaybills,
      feedback = hubState.waybillFeedback[selectedWaybill.waybillNumber],
      actions = actions,
      onShowBanner = onShowBanner,
      onDismiss = { selectedWaybillNumber = null },
    )
  }

  // Serial 1dp silent WebView extractor: mounted ONLY while a waybill awaits real-browser Baidu capture
  ParcelWaybillSilentExtractor(
    activeRequest = hubState.pendingWebTrackQueue.firstOrNull(),
    onComplete = actions.onCompleteWebTrackCapture,
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParcelWaybillDetailSheet(
  waybill: ParcelWaybill,
  isRefreshing: Boolean,
  feedback: WaybillTrackFeedback?,
  actions: TguParcelActions,
  onShowBanner: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  TguModalBottomSheet(
    onDismissRequest = onDismiss,
    heightMode = TguSheetHeightMode.STANDARD_HUB,
  ) {
    val context = LocalContext.current
    val view = LocalView.current
    val animatedDismiss = LocalTguSheetDismiss.current ?: onDismiss

    val events = remember(waybill.eventsJson) {
      ParcelTrackingParser.decodeEvents(waybill.eventsJson)
        .filterNot { ParcelTrackingParser.isNoResultPlaceholder(it.description) }
    }
    val displayStatus = remember(waybill.status, waybill.eventsJson, waybill.isArchived) {
      resolveDisplayStatus(waybill)
    }
    val arrivalCandidate = remember(waybill, events) {
      ParcelTrackingParser.extractArrivalPickupCandidate(waybill, events)
    }
    val webFallbacks = remember(waybill.waybillNumber, waybill.carrier) {
      ParcelTrackingParser.buildWebFallbackUrls(waybill.waybillNumber, waybill.carrier)
    }

    var showCarrierPicker by remember(waybill.waybillNumber) { mutableStateOf(false) }
    var phoneLast4Input by remember(waybill.waybillNumber) { mutableStateOf("") }
    var showPhoneInput by remember(waybill.waybillNumber) {
      mutableStateOf(
        feedback?.needsPhoneLast4 == true ||
          (ParcelTrackingParser.commonlyRequiresPhoneLast4(waybill.carrier) && events.isEmpty()),
      )
    }
    var showDeleteConfirm by remember(waybill.waybillNumber) { mutableStateOf(false) }

    LaunchedEffect(feedback?.needsPhoneLast4) {
      if (feedback?.needsPhoneLast4 == true) {
        showPhoneInput = true
      }
    }

    val openTrackingWeb: (label: String, url: String) -> Unit = { label, url ->
      val intent = ParcelWebIdentityActivity.createIntent(
        context = context,
        title = "${waybill.carrier.displayName} · $label",
        url = url,
        antiScreenshot = false,
        boostBrightness = false,
      )
      val launched = runCatching {
        context.startActivity(intent)
        true
      }.getOrDefault(false)
      if (!launched) {
        onShowBanner("无法打开内置查件页，请重试")
      }
    }

    Column(
      modifier = Modifier
        .fillMaxSize()
        .navigationBarsPadding(),
    ) {
      // Top Sheet Header
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
              .clip(RoundedCornerShape(10.dp))
              .clickable { showCarrierPicker = !showCarrierPicker },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(
                text = waybill.carrier.displayName,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              )
              Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "切换承运商",
                modifier = Modifier.size(16.dp),
              )
            }
          }
          val dotColor = waybillStatusDotColor(displayStatus)
          TguStatusPill(
            label = displayStatus.displayName,
            dotColor = dotColor,
            containerColor = dotColor.copy(alpha = 0.14f),
            contentColor = MaterialTheme.colorScheme.onSurface,
          )
        }
        IconButton(onClick = { animatedDismiss() }) {
          Icon(Icons.Rounded.Close, contentDescription = "关闭")
        }
      }

      if (isRefreshing) {
        LinearProgressIndicator(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(2.dp)
            .clip(CircleShape),
        )
      }

      LazyColumn(
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Optional Carrier Override Picker
        if (showCarrierPicker) {
          item(key = "carrier_picker") {
            TguBentoCard(contentPadding = 14.dp) {
              Text(
                text = "手动纠正承运商（切换后立即重新查询）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.height(8.dp))
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                SELECTABLE_CARRIERS.forEach { carrier ->
                  FilterChip(
                    selected = waybill.carrier == carrier,
                    onClick = {
                      showCarrierPicker = false
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      actions.onUpdateWaybillCarrier(waybill.waybillNumber, carrier)
                    },
                    label = { Text(carrier.displayName) },
                  )
                }
              }
            }
          }
        }

        // Waybill Identity & Actions Card
        item(key = "waybill_summary_card") {
          TguBentoCard(contentPadding = 16.dp) {
            Text(
              text = waybill.waybillNumber,
              style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
              ),
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (waybill.label.isNotBlank() && waybill.label != waybill.carrier.displayName) {
              Spacer(modifier = Modifier.height(2.dp))
              Text(
                text = "备注：${waybill.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Spacer(modifier = Modifier.height(4.dp))
            val metaLine = buildString {
              if (waybill.lastCheckedAtEpochMs > 0L) {
                append(formatRelativeCheckTime(waybill.lastCheckedAtEpochMs))
              } else {
                append("尚未查询")
              }
              val sourceLabel = feedback?.sourceLabel.orEmpty()
              if (sourceLabel.isNotBlank()) {
                append(" · 来源：$sourceLabel")
              } else if (events.isNotEmpty()) {
                append(" · 本地已缓存 ${events.size} 条轨迹")
              }
            }
            Text(
              text = metaLine,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.outline,
            )

            Spacer(modifier = Modifier.height(14.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Button(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onRefreshWaybill(waybill.waybillNumber, null, phoneLast4Input)
                },
                enabled = !isRefreshing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
              ) {
                if (isRefreshing) {
                  CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                  )
                } else {
                  Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isRefreshing) "查询中…" else "刷新轨迹")
              }
              val primaryFallback = webFallbacks.firstOrNull()
              if (primaryFallback != null) {
                FilledTonalButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    openTrackingWeb(primaryFallback.label.removePrefix("内置"), primaryFallback.url)
                  },
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(14.dp),
                  contentPadding = PaddingValues(vertical = 10.dp),
                ) {
                  Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("内置网页查件")
                }
              }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              TextButton(
                onClick = { showPhoneInput = !showPhoneInput },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
              ) {
                Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (showPhoneInput) "收起手机尾号" else "手机尾号验证")
              }
              Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                  onClick = {
                    copyWaybillToClipboard(context, waybill.waybillNumber)
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onShowBanner("已复制运单号")
                  },
                ) {
                  Icon(Icons.Rounded.ContentCopy, contentDescription = "复制单号")
                }
                IconButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    actions.onSetWaybillArchived(waybill.waybillNumber, !waybill.isArchived)
                  },
                ) {
                  Icon(
                    imageVector = if (waybill.isArchived) Icons.Rounded.Restore else Icons.Rounded.Archive,
                    contentDescription = if (waybill.isArchived) "恢复在途" else "归档签收",
                  )
                }
                IconButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    showDeleteConfirm = true
                  },
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除运单",
                    tint = MaterialTheme.colorScheme.error,
                  )
                }
              }
            }

            // Optional 4-digit phone verification panel (memory-only, never persisted)
            AnimatedVisibility(visible = showPhoneInput) {
              Column(modifier = Modifier.padding(top = 8.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                  text = "顺丰/中通/京东等部分运单需验证收/寄件人手机号后 4 位（仅本次查询临时使用，不存日志与备份）",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  OutlinedTextField(
                    value = phoneLast4Input,
                    onValueChange = { raw ->
                      phoneLast4Input = raw.filter { it.isDigit() }.take(4)
                    },
                    label = { Text("手机号后 4 位") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                  )
                  Button(
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      actions.onRefreshWaybill(waybill.waybillNumber, null, phoneLast4Input)
                    },
                    enabled = phoneLast4Input.length == 4 && !isRefreshing,
                    shape = RoundedCornerShape(14.dp),
                  ) {
                    Text("验证查询")
                  }
                }
              }
            }
          }
        }

        // Arrival Pickup-Code Linkage Banner
        val detectedCode = arrivalCandidate?.pickupCode ?: waybill.pickupCode
        val detectedStation = arrivalCandidate?.stationName?.ifBlank { waybill.stationName } ?: waybill.stationName
        if (detectedCode.isNotBlank()) {
          item(key = "arrival_pickup_banner") {
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Inventory2,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                    Text(
                      text = "检测到已到站 · 取件码 $detectedCode",
                      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    )
                  }
                  if (detectedStation.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                      text = detectedStation,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                  }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Button(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    actions.onImportWaybillToPickup(waybill.waybillNumber)
                  },
                  shape = RoundedCornerShape(14.dp),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                  Text("收入看板")
                }
              }
            }
          }
        }

        // Web Fallback Notice when native query hit verification or returned empty
        val showFallbackCard = !isRefreshing && (
          feedback?.webVerificationRequired == true ||
            (events.isEmpty() && waybill.lastCheckedAtEpochMs > 0L)
          )
        if (showFallbackCard && webFallbacks.isNotEmpty()) {
          item(key = "web_fallback_card") {
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.secondaryContainer,
              contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp)) {
                Text(
                  text = feedback?.hintMessage?.ifBlank { "暂未获取到公开 JSON 轨迹" }
                    ?: "暂未获取到公开 JSON 轨迹",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                  text = "可直接打开应用内置查件网页完成验证并查看完整实时轨迹，无需跳转外部 App。",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  webFallbacks.forEach { fb ->
                    OutlinedButton(
                      onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        openTrackingWeb(fb.label.removePrefix("内置"), fb.url)
                      },
                      modifier = Modifier.weight(1f),
                      shape = RoundedCornerShape(12.dp),
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                      Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(
                        text = fb.label.removePrefix("内置"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                      )
                    }
                  }
                }
              }
            }
          }
        }

        // Native Vertical Tracking Timeline
        if (events.isNotEmpty()) {
          item(key = "timeline_header") {
            Text(
              text = "物流轨迹（共 ${events.size} 条）",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
          }
          item(key = "timeline_card") {
            TguBentoCard(contentPadding = 16.dp) {
              Column(modifier = Modifier.fillMaxWidth()) {
                events.forEachIndexed { index, event ->
                  WaybillTimelineRow(
                    event = event,
                    isFirst = index == 0,
                    isLast = index == events.lastIndex,
                  )
                }
              }
            }
          }
        } else if (isRefreshing) {
          item(key = "timeline_loading") {
            TguBentoCard(contentPadding = 24.dp) {
              Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                Text(
                  text = "正在查询最新物流轨迹…",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        } else if (waybill.lastCheckedAtEpochMs == 0L) {
          item(key = "timeline_idle") {
            TguBentoCard(contentPadding = 24.dp) {
              Text(
                text = "点击上方「刷新轨迹」立即查询最新物流动态，或直接点击「内置网页查件」查看实时详情。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
      }
    }

    if (showDeleteConfirm) {
      AlertDialog(
        onDismissRequest = { showDeleteConfirm = false },
        title = { Text("删除该运单记录？") },
        text = { Text("将从本地列表中移除该运单及其缓存轨迹（不影响取件码看板中已添加的取件码）。") },
        confirmButton = {
          Button(
            onClick = {
              showDeleteConfirm = false
              actions.onDeleteWaybill(waybill.waybillNumber)
              animatedDismiss()
            },
          ) {
            Text("确认删除")
          }
        },
        dismissButton = {
          TextButton(onClick = { showDeleteConfirm = false }) {
            Text("取消")
          }
        },
      )
    }
  }
}

@Composable
private fun WaybillTimelineRow(
  event: ParcelTrackingEvent,
  isFirst: Boolean,
  isLast: Boolean,
) {
  val dotColor = if (isFirst) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
  val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .height(IntrinsicSize.Min),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Timeline rail + node dot
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier
        .width(20.dp)
        .fillMaxHeight(),
    ) {
      Box(
        modifier = Modifier
          .width(2.dp)
          .height(6.dp)
          .background(if (isFirst) Color.Transparent else lineColor),
      )
      Box(
        modifier = Modifier
          .size(if (isFirst) 12.dp else 8.dp)
          .clip(CircleShape)
          .background(dotColor),
      )
      if (!isLast) {
        Box(
          modifier = Modifier
            .width(2.dp)
            .weight(1f)
            .background(lineColor),
        )
      }
    }

    Column(
      modifier = Modifier
        .weight(1f)
        .padding(bottom = if (isLast) 2.dp else 16.dp),
    ) {
      Text(
        text = event.description,
        style = if (isFirst) {
          MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
        } else {
          MaterialTheme.typography.bodySmall
        },
        color = if (isFirst) {
          MaterialTheme.colorScheme.onSurface
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
      )
      if (event.timeText.isNotBlank() || event.location.isNotBlank()) {
        Spacer(modifier = Modifier.height(3.dp))
        val sub = buildString {
          if (event.timeText.isNotBlank()) append(event.timeText)
          if (event.location.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(event.location)
          }
        }
        Text(
          text = sub,
          style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
          color = MaterialTheme.colorScheme.outline,
        )
      }
    }
  }
}

@Composable
internal fun AddWaybillDialog(
  onDismiss: () -> Unit,
  onSubmit: (rawInput: String, label: String) -> Unit,
) {
  var rawInput by remember { mutableStateOf("") }
  var label by remember { mutableStateOf("") }

  val previewCarrier = remember(rawInput, label) {
    val no = ParcelPickupParser.extractWaybillNumber(rawInput)
    if (no != null) ParcelPickupParser.inferCarrier(no, "$rawInput $label") else null
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("添加运单号") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = rawInput,
          onValueChange = { rawInput = it },
          label = { Text("粘贴运单号或物流短信") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        if (previewCarrier != null) {
          Text(
            text = "已识别承运商：${previewCarrier.displayName}（添加后将自动查询最新轨迹）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        OutlinedTextField(
          value = label,
          onValueChange = { label = it },
          label = { Text("包裹备注（可选）") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(rawInput, label) },
        enabled = rawInput.trim().length >= 8,
      ) {
        Text("添加并查询")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("取消") }
    },
  )
}

@Composable
private fun waybillStatusDotColor(status: ParcelWaybillStatus): Color {
  val semantic = MaterialTheme.tguSemanticColors
  return when (status) {
    ParcelWaybillStatus.AT_STATION -> semantic.warning
    ParcelWaybillStatus.OUT_FOR_DELIVERY -> MaterialTheme.colorScheme.tertiary
    ParcelWaybillStatus.SIGNED -> semantic.success
    ParcelWaybillStatus.EXCEPTION -> MaterialTheme.colorScheme.error
    ParcelWaybillStatus.IN_TRANSIT -> MaterialTheme.colorScheme.primary
    ParcelWaybillStatus.UNKNOWN -> MaterialTheme.colorScheme.outline
  }
}

private fun formatRelativeCheckTime(epochMs: Long): String {
  if (epochMs <= 0L) return "尚未查询"
  val diffSec = ((System.currentTimeMillis() - epochMs) / 1000L).coerceAtLeast(0L)
  return when {
    diffSec < 60L -> "刚刚更新"
    diffSec < 3600L -> "${diffSec / 60L} 分钟前更新"
    diffSec < 86400L -> "${diffSec / 3600L} 小时前更新"
    else -> "${diffSec / 86400L} 天前更新"
  }
}

private fun resolveDisplayStatus(waybill: ParcelWaybill): ParcelWaybillStatus {
  if (waybill.isArchived) return waybill.status
  if (waybill.status == ParcelWaybillStatus.SIGNED) {
    val validEvents = ParcelTrackingParser.decodeEvents(waybill.eventsJson)
      .filterNot { ParcelTrackingParser.isNoResultPlaceholder(it.description) }
    if (validEvents.isEmpty()) return ParcelWaybillStatus.UNKNOWN
  }
  return waybill.status
}

private fun resolveDisplaySummary(waybill: ParcelWaybill): String {
  val raw = waybill.latestSummary.trim()
  if (raw.isEmpty()) return "点击查看最新物流轨迹"
  if (ParcelTrackingParser.isNoResultPlaceholder(raw)) {
    return "暂无物流信息（可能刚发货尚未揽收）"
  }
  return raw
}

private fun copyWaybillToClipboard(context: Context, value: String) {
  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
  cm.setPrimaryClip(ClipData.newPlainText("运单号", value))
}
