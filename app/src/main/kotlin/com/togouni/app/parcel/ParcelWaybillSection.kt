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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.togouni.app.hub.ParcelHubState
import com.togouni.app.hub.TguParcelActions
import com.togouni.app.hub.WaybillTrackFeedback
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiEmptyState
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
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.rememberTguChevronRotation
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelTrackingEvent
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.ParcelWaybillStatus
import com.togouni.core.model.protocol.ParcelPickupParser
import com.togouni.core.model.protocol.ParcelTrackingParser
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.MochiTheme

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
      MochiTheme.colorScheme.secondaryContainer
    } else {
      MochiTheme.colorScheme.surfaceContainerHigh
    },
    label = "waybill_auto_sync_bg",
  )
  val autoFg by animateColorAsState(
    targetValue = if (autoSyncEnabled) {
      MochiTheme.colorScheme.onSecondaryContainer
    } else {
      MochiTheme.colorScheme.onSurfaceVariant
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
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    // 1. Unboxed Hero Stage
    item(key = "waybill_action_bar") {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hubState.isRefreshingAllWaybills) {
          MochiWavyProgressBar(
            progress = null,
            active = true,
            strokeWidth = 2.5.dp,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        TguMochiHeroStage(
          eyebrow = when {
            hubState.isRefreshingAllWaybills -> "正在同步轨迹"
            autoSyncEnabled -> "自动同步已开"
            else -> "仅手动同步"
          },
          eyebrowTone = if (hubState.isRefreshingAllWaybills) TguMochiTone.PRIMARY else TguMochiTone.NEUTRAL,
          headline = if (activeWaybills.isNotEmpty()) "$animatedActiveCount 件在途" else "暂无在途",
          subtitle = when {
            hubState.isRefreshingAllWaybills -> "正在同步在途运单最新轨迹…"
            autoSyncEnabled -> "进页自动同步 · 自动识别主流快递承运商"
            else -> "当前仅手动同步 · 点击刷新查询最新轨迹"
          },
          actions = {
            MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onRequestScanWaybill()
                },
                modifier = Modifier.weight(1f),
              ) {
                Text("扫码录入", maxLines = 1, softWrap = false)
              }
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onOpenAddWaybillDialog()
                },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(1f),
              ) {
                Text("输入单号", maxLines = 1, softWrap = false)
              }
              if (activeWaybills.isNotEmpty()) {
                MochiButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    if (hubState.isRefreshingAllWaybills) {
                      actions.onCancelRefreshAllWaybills()
                    } else {
                      ParcelIdentityLauncher.markWaybillSyncedNow(context)
                      actions.onRefreshAllWaybills(false)
                    }
                  },
                  style = MochiButtonStyle.Tonal,
                  modifier = Modifier.weight(0.85f),
                ) {
                  Text(if (hubState.isRefreshingAllWaybills) "停止" else "同步", maxLines = 1, softWrap = false)
                }
              }
            }
          },
        )
      }
    }

    item(key = "waybill_auto_sync_toggle") {
      TguMochiListCard(showDividers = false) {
        TguMochiListRow(
          title = "进页自动同步在途轨迹",
          subtitle = if (autoSyncEnabled) "已开启 · 3 分钟冷却防频繁请求" else "已关闭 · 仅手动刷新",
          leading = {
            TguIcon(
              name = if (autoSyncEnabled) TguIconNames.AUTO_SYNC else TguIconNames.SYNC_OFF,
              contentDescription = null,
              tint = MochiTheme.colorScheme.onSurfaceVariant,
              size = 18.dp,
            )
          },
          leadingStyle = MochiListLeadingStyle.Symbol,
          trailing = {
            MochiSwitch(
              checked = autoSyncEnabled,
              onCheckedChange = { next ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                autoSyncEnabled = next
                ParcelIdentityLauncher.setWaybillAutoSyncEnabled(context, next)
                onShowBanner(if (next) "已开启物流自动同步" else "已切为仅手动同步")
              },
            )
          },
        )
      }
    }

    if (activeWaybills.isEmpty()) {
      item(key = "waybill_empty") {
        TguMochiEmptyState(
          title = "暂无在途运单",
          message = "自动识别顺丰/中通/圆通/申通/韵达/京东/极兔/邮政单号，录入后自动查询并缓存最新轨迹。",
          iconName = TguIconNames.PARCEL_WAYBILL,
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        )
      }
    } else {
      item(key = "waybill_active_section") {
        TguMochiListSection(header = "在途运单 · ${activeWaybills.size}") {
          activeWaybills.forEach { wb ->
            val isRefreshing = wb.waybillNumber in hubState.refreshingWaybills
            val displayStatus = remember(wb.status, wb.eventsJson, wb.isArchived) {
              resolveDisplayStatus(wb)
            }
            val displaySummary = remember(wb.latestSummary, wb.eventsJson) {
              resolveDisplaySummary(wb)
            }
            val titleText = "${wb.carrier.displayName} · ${wb.waybillNumber}"
            val subtitleText = listOfNotNull(
              wb.label.takeIf { it.isNotBlank() && it != wb.carrier.displayName },
              displaySummary.takeIf(String::isNotBlank),
              if (wb.lastCheckedAtEpochMs > 0L) formatRelativeCheckTime(wb.lastCheckedAtEpochMs) else null,
            ).joinToString(" · ")

            TguMochiListRow(
              title = titleText,
              subtitle = subtitleText,
              leading = {
                TguIcon(
                  name = TguIconNames.PARCEL_WAYBILL,
                  contentDescription = null,
                  tint = MochiTheme.colorScheme.onSurfaceVariant,
                  size = 20.dp,
                )
              },
              leadingStyle = MochiListLeadingStyle.Symbol,
              status = {
                TguMochiStatusChip(
                  text = displayStatus.displayName,
                  tone = waybillStatusTone(displayStatus),
                )
              },
              loading = isRefreshing,
              trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  MochiIconButton(
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      actions.onRefreshWaybill(wb.waybillNumber, null, "")
                    },
                    enabled = !isRefreshing,
                    size = MochiButtonDefaults.IconSizeSmall,
                    style = MochiButtonStyle.Text,
                  ) {
                    TguIcon(
                      name = TguIconNames.REFRESH,
                      contentDescription = "刷新轨迹",
                      tint = MochiTheme.colorScheme.onSurfaceVariant,
                      size = 18.dp,
                    )
                  }
                  MochiIconButton(
                    onClick = {
                      copyWaybillToClipboard(context, wb.waybillNumber)
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      onShowBanner("已复制运单号")
                    },
                    size = MochiButtonDefaults.IconSizeSmall,
                    style = MochiButtonStyle.Text,
                  ) {
                    TguIcon(
                      name = TguIconNames.COPY,
                      contentDescription = "复制单号",
                      tint = MochiTheme.colorScheme.onSurfaceVariant,
                      size = 18.dp,
                    )
                  }
                }
              },
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectedWaybillNumber = wb.waybillNumber
                if (wb.lastCheckedAtEpochMs == 0L && !isRefreshing) {
                  actions.onRefreshWaybill(wb.waybillNumber, null, "")
                }
              },
            )
          }
        }
      }
    }

    if (archivedWaybills.isNotEmpty()) {
      item(key = "waybill_archived_section") {
        val archivedChevron = rememberTguChevronRotation(showArchived)
        TguMochiListSection(header = "已归档运单") {
          TguMochiListRow(
            title = if (showArchived) "收起已归档运单" else "展开已归档运单",
            value = "${archivedWaybills.size} 条",
            trailing = {
              TguIcon(
                name = TguIconNames.CHEVRON_DOWN,
                contentDescription = null,
                tint = MochiTheme.colorScheme.onSurfaceVariant,
                size = 18.dp,
                modifier = Modifier.rotate(archivedChevron),
              )
            },
            onClick = { showArchived = !showArchived },
          )
          TguMochiExpandable(
            visible = showArchived,
            label = "waybill_archived_list",
          ) {
            Column(modifier = Modifier.fillMaxWidth()) {
              archivedWaybills.take(20).forEach { wb ->
                TguMochiListRow(
                  title = "${wb.carrier.displayName} · ${wb.waybillNumber}",
                  subtitle = wb.latestSummary.takeIf(String::isNotBlank),
                  trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                      MochiIconButton(
                        onClick = { actions.onSetWaybillArchived(wb.waybillNumber, false) },
                        size = MochiButtonDefaults.IconSizeSmall,
                        style = MochiButtonStyle.Text,
                      ) {
                        TguIcon(
                          name = TguIconNames.RESTORE,
                          contentDescription = "恢复",
                          tint = MochiTheme.colorScheme.onSurfaceVariant,
                          size = 18.dp,
                        )
                      }
                      MochiIconButton(
                        onClick = { actions.onDeleteWaybill(wb.waybillNumber) },
                        size = MochiButtonDefaults.IconSizeSmall,
                        style = MochiButtonStyle.Text,
                      ) {
                        TguIcon(
                          name = TguIconNames.DELETE,
                          contentDescription = "删除",
                          tint = MochiTheme.colorScheme.onSurfaceVariant,
                          size = 18.dp,
                        )
                      }
                    }
                  },
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    selectedWaybillNumber = wb.waybillNumber
                  },
                )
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
  val context = LocalContext.current
  val view = LocalView.current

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
      title = "${waybill.carrier.displayName} $label",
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

  TguMochiSheet(
    visible = true,
    title = waybill.carrier.displayName,
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Large,
    actions = {
      MochiBarButton(
        text = if (showCarrierPicker) "收起" else "换承运商",
        onClick = { showCarrierPicker = !showCarrierPicker },
      )
    },
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (isRefreshing) {
        MochiWavyProgressBar(
          progress = null,
          active = true,
          strokeWidth = 2.5.dp,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      if (showCarrierPicker) {
        TguMochiListSection(header = "手动纠正承运商（切换后立即重查）") {
          FlowRow(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            SELECTABLE_CARRIERS.forEach { carrier ->
              MochiChip(
                label = carrier.displayName,
                selected = waybill.carrier == carrier,
                onClick = {
                  showCarrierPicker = false
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onUpdateWaybillCarrier(waybill.waybillNumber, carrier)
                },
              )
            }
          }
        }
      }

      val metaLine = buildString {
        if (waybill.label.isNotBlank() && waybill.label != waybill.carrier.displayName) {
          append("备注：${waybill.label} · ")
        }
        if (waybill.lastCheckedAtEpochMs > 0L) {
          append(formatRelativeCheckTime(waybill.lastCheckedAtEpochMs))
        } else {
          append("尚未查询")
        }
        val sourceLabel = feedback?.sourceLabel.orEmpty()
        if (sourceLabel.isNotBlank()) {
          append(" · $sourceLabel")
        } else if (events.isNotEmpty()) {
          append(" · 已缓存 ${events.size} 条轨迹")
        }
      }

      TguMochiSheetHeroStage(
        eyebrow = displayStatus.displayName,
        eyebrowTone = waybillStatusTone(displayStatus),
        headline = waybill.waybillNumber,
        subtitle = metaLine,
      )

      // Summary & Actions Section
      TguMochiListCard(showDividers = false) {
        Column(modifier = Modifier.padding(16.dp)) {
          MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
            MochiButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onRefreshWaybill(waybill.waybillNumber, null, phoneLast4Input)
              },
              enabled = !isRefreshing,
              modifier = Modifier.weight(1f),
            ) {
              if (isRefreshing) {
                MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(6.dp))
              }
              Text(if (isRefreshing) "查询中…" else "刷新轨迹", maxLines = 1, softWrap = false)
            }
            val primaryFallback = webFallbacks.firstOrNull()
            if (primaryFallback != null) {
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  openTrackingWeb(primaryFallback.label.removePrefix("内置"), primaryFallback.url)
                },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(1f),
              ) {
                Text("内置网页查件", maxLines = 1, softWrap = false)
              }
            }
          }

          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            MochiButton(
              onClick = { showPhoneInput = !showPhoneInput },
              style = MochiButtonStyle.Text,
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
              Text(if (showPhoneInput) "收起手机尾号" else "手机尾号验证", maxLines = 1, softWrap = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
              MochiIconButton(
                onClick = {
                  copyWaybillToClipboard(context, waybill.waybillNumber)
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onShowBanner("已复制运单号")
                },
                size = MochiButtonDefaults.IconSizeSmall,
                style = MochiButtonStyle.Text,
              ) {
                TguIcon(name = TguIconNames.COPY, contentDescription = "复制单号", size = 18.dp)
              }
              MochiIconButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onSetWaybillArchived(waybill.waybillNumber, !waybill.isArchived)
                },
                size = MochiButtonDefaults.IconSizeSmall,
                style = MochiButtonStyle.Text,
              ) {
                TguIcon(
                  name = if (waybill.isArchived) TguIconNames.RESTORE else TguIconNames.ARCHIVE,
                  contentDescription = if (waybill.isArchived) "恢复在途" else "归档签收",
                  size = 18.dp,
                )
              }
              MochiIconButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  showDeleteConfirm = true
                },
                size = MochiButtonDefaults.IconSizeSmall,
                style = MochiButtonStyle.Text,
              ) {
                TguIcon(
                  name = TguIconNames.DELETE,
                  contentDescription = "删除运单",
                  tint = MochiTheme.colorScheme.error,
                  size = 18.dp,
                )
              }
            }
          }

          TguMochiExpandable(
            visible = showPhoneInput,
            label = "waybill_phone_input",
          ) {
            Column(modifier = Modifier.padding(top = 8.dp)) {
              MochiHorizontalDivider()
              Spacer(modifier = Modifier.height(10.dp))
              Text(
                text = "顺丰/中通/京东等部分运单需验证收/寄件人手机号后 4 位（仅本次查询临时使用，不存日志与备份）",
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.height(8.dp))
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                MochiTextField(
                  value = phoneLast4Input,
                  onValueChange = { raw ->
                    phoneLast4Input = raw.filter { it.isDigit() }.take(4)
                  },
                  placeholder = "手机号后 4 位",
                  singleLine = true,
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  modifier = Modifier.weight(1f),
                )
                MochiButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    actions.onRefreshWaybill(waybill.waybillNumber, null, phoneLast4Input)
                  },
                  enabled = phoneLast4Input.length == 4 && !isRefreshing,
                ) {
                  Text("验证查询")
                }
              }
            }
          }
        }
      }

      // Arrival Pickup-Code Linkage Section
      val detectedCode = arrivalCandidate?.pickupCode ?: waybill.pickupCode
      val detectedStation = arrivalCandidate?.stationName?.ifBlank { waybill.stationName } ?: waybill.stationName
      if (detectedCode.isNotBlank()) {
        TguMochiListSection(header = "检测到已到站") {
          TguMochiListRow(
            title = "取件码 $detectedCode",
            subtitle = detectedStation.takeIf(String::isNotBlank),
            leading = {
              TguIcon(
                name = TguIconNames.PARCEL,
                contentDescription = null,
                tint = MochiTheme.colorScheme.onSurfaceVariant,
                size = 20.dp,
              )
            },
            leadingStyle = MochiListLeadingStyle.Symbol,
            trailing = {
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onImportWaybillToPickup(waybill.waybillNumber)
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Text("收入看板", maxLines = 1, softWrap = false)
              }
            },
          )
        }
      }

      // Web Fallback Notice
      val showFallbackCard = !isRefreshing && (
        feedback?.webVerificationRequired == true ||
          (events.isEmpty() && waybill.lastCheckedAtEpochMs > 0L)
        )
      if (showFallbackCard && webFallbacks.isNotEmpty()) {
        TguMochiListSection(
          header = feedback?.hintMessage?.ifBlank { "内置网页查件" } ?: "内置网页查件",
          footer = "可直接打开应用内置查件网页完成验证并查看完整实时轨迹，无需跳转外部 App。",
        ) {
          webFallbacks.forEach { fb ->
            TguMochiListRow(
              title = fb.label.removePrefix("内置"),
              leading = {
                TguIcon(
                  name = TguIconNames.GLOBE,
                  contentDescription = null,
                  tint = MochiTheme.colorScheme.onSurfaceVariant,
                  size = 18.dp,
                )
              },
              leadingStyle = MochiListLeadingStyle.Symbol,
              chevron = true,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                openTrackingWeb(fb.label.removePrefix("内置"), fb.url)
              },
            )
          }
        }
      }

      // Vertical Tracking Timeline
      if (events.isNotEmpty()) {
        TguMochiListSection(header = "物流轨迹 · ${events.size} 条") {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
          ) {
            events.forEachIndexed { index, event ->
              WaybillTimelineRow(
                event = event,
                isFirst = index == 0,
                isLast = index == events.lastIndex,
              )
            }
          }
        }
      } else if (isRefreshing) {
        TguMochiListCard(showDividers = false) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            MochiProgressRing(progress = null, size = 28.dp, strokeWidth = 2.5.dp)
            Text(
              text = "正在查询最新物流轨迹…",
              style = MochiTheme.textStyles.bodyMedium,
              color = MochiTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      } else if (waybill.lastCheckedAtEpochMs == 0L) {
        TguMochiListCard(showDividers = false) {
          Text(
            text = "点击上方「刷新轨迹」立即查询最新物流动态，或直接点击「内置网页查件」查看实时详情。",
            style = MochiTheme.textStyles.bodyMedium.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
              .fillMaxWidth()
              .padding(20.dp),
          )
        }
      }
    }
  }

  TguMochiConfirmDialog(
    visible = showDeleteConfirm,
    title = "删除该运单记录？",
    message = "将从本地列表中移除该运单及其缓存轨迹（不影响取件码看板中已添加的取件码）。",
    confirmLabel = "确认删除",
    destructive = true,
    onConfirm = {
      showDeleteConfirm = false
      actions.onDeleteWaybill(waybill.waybillNumber)
      onDismiss()
    },
    onDismissRequest = { showDeleteConfirm = false },
  )
}

@Composable
private fun WaybillTimelineRow(
  event: ParcelTrackingEvent,
  isFirst: Boolean,
  isLast: Boolean,
) {
  val dotColor = if (isFirst) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.outlineVariant
  val lineColor = MochiTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .height(IntrinsicSize.Min),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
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
          MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
        } else {
          MochiTheme.textStyles.bodySmall
        },
        color = if (isFirst) {
          MochiTheme.colorScheme.onSurface
        } else {
          MochiTheme.colorScheme.onSurfaceVariant
        },
      )
      if (event.timeText.isNotBlank() || event.location.isNotBlank()) {
        Spacer(modifier = Modifier.height(3.dp))
        val sub = buildString {
          if (event.timeText.isNotBlank()) append(event.timeText)
          if (event.location.isNotBlank()) {
            if (isNotEmpty()) append("  ")
            append(event.location)
          }
        }
        Text(
          text = sub,
          style = MochiTheme.textStyles.labelSmall.copy(fontFamily = FontFamily.Monospace),
          color = MochiTheme.colorScheme.outline,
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

  TguMochiSheet(
    visible = true,
    title = "添加运单号",
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium),
    initialDetent = MochiSheetDetent.Medium,
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      MochiTextField(
        value = rawInput,
        onValueChange = { rawInput = it },
        placeholder = "粘贴运单号或物流短信",
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      if (previewCarrier != null) {
        Text(
          text = "已识别承运商：${previewCarrier.displayName}（添加后将自动查询最新轨迹）",
          style = MochiTheme.textStyles.labelMedium,
          color = MochiTheme.colorScheme.primary,
        )
      }
      MochiTextField(
        value = label,
        onValueChange = { label = it },
        placeholder = "包裹备注（可选）",
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      MochiButton(
        onClick = { onSubmit(rawInput, label) },
        enabled = rawInput.trim().length >= 8,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("添加并查询")
      }
    }
  }
}

private fun waybillStatusTone(status: ParcelWaybillStatus): TguMochiTone = when (status) {
  ParcelWaybillStatus.AT_STATION -> TguMochiTone.WARNING
  ParcelWaybillStatus.OUT_FOR_DELIVERY -> TguMochiTone.PRIMARY
  ParcelWaybillStatus.SIGNED -> TguMochiTone.SUCCESS
  ParcelWaybillStatus.EXCEPTION -> TguMochiTone.ERROR
  ParcelWaybillStatus.IN_TRANSIT -> TguMochiTone.PRIMARY
  ParcelWaybillStatus.UNKNOWN -> TguMochiTone.NEUTRAL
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
