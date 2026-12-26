package com.togouni.app.ujing

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.charts.TguMochiBarChart
import com.togouni.core.designsystem.charts.TguMochiLineChart
import com.togouni.core.designsystem.charts.TguMochiSectorChart
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingSpendingAnalyzer
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.UjingWashPhase
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.chart.MochiChartPoint
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiTheme
import kotlin.math.roundToInt

private val STATS_CHART_TABS = persistentListOf("月度趋势", "设备占比", "常用时段")

/**
 * Pure Mochi Ujing 5th Tab ("统计"):
 * - Live wash cycle tracking with [MochiWavyProgressBar] and idle-watch management
 * - Spending KPI section & category breakdown
 * - Interactive 3-segment chart card using [TguMochiLineChart], [TguMochiSectorChart], [TguMochiBarChart]
 * - Top machines ranking section
 */
@Composable
internal fun UjingStatsAndTrackingPageContent(
  activeSession: UjingActiveSession?,
  trackedMachines: List<TrackedUjingMachine>,
  billHistory: List<UjingBillHistoryItem>,
  loading: Boolean,
  onStopTracking: (deviceId: String) -> Unit,
  onClearActiveSession: () -> Unit,
  onScheduleLaundryAlert: (UjingActiveSession) -> Unit,
  onProbeWatchesNow: () -> Unit,
  onSyncBillArchive: () -> Unit,
) {
  val semantic = MochiTheme.tguSemanticColors
  val activeRuns = remember(trackedMachines) {
    trackedMachines.filter { it.active && it.trackMode == UjingTrackMode.MY_ORDER }
  }
  val idleWatches = remember(trackedMachines) {
    trackedMachines.filter { it.active && it.trackMode == UjingTrackMode.IDLE_WATCH }
  }
  val hasLiveTimer = activeRuns.isNotEmpty() || activeSession != null

  var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(hasLiveTimer) {
    if (!hasLiveTimer) return@LaunchedEffect
    while (true) {
      nowMs = System.currentTimeMillis()
      delay(1_000L)
    }
  }

  val analytics = remember(billHistory) { UjingSpendingAnalyzer.analyze(billHistory) }
  var selectedChartTab by remember { mutableIntStateOf(0) }
  val view = LocalView.current

  // 1. Adaptive Tracking Status Section
  if (!hasLiveTimer && idleWatches.isEmpty()) {
    TguMochiListSection(
      header = "实时追踪",
      footer = "启动洗衣或吹风将自动追踪进度；在「洗烘」页点铃铛可开启空闲盯梢。",
    ) {
      TguMochiListRow(
        title = "洗烘进程",
        value = "当前空闲",
        leading = {
          TguIcon(
            name = TguIconNames.TIMER,
            contentDescription = null,
            tint = MochiTheme.colorScheme.onSurfaceVariant,
            size = 20.dp,
          )
        },
        leadingStyle = MochiListLeadingStyle.Symbol,
      )
      TguMochiListRow(
        title = "空闲盯梢",
        value = "0 台监控",
        leading = {
          TguIcon(
            name = TguIconNames.RADAR,
            contentDescription = null,
            tint = MochiTheme.colorScheme.onSurfaceVariant,
            size = 20.dp,
          )
        },
        leadingStyle = MochiListLeadingStyle.Symbol,
      )
    }
  } else {
    if (hasLiveTimer) {
      val displayRuns = activeRuns.ifEmpty {
        listOfNotNull(activeSession).map { s ->
          TrackedUjingMachine(
            deviceId = s.orderId.ifBlank { s.deviceLabel },
            label = s.deviceLabel,
            serviceCategory = s.serviceCategory,
            trackMode = UjingTrackMode.MY_ORDER,
            orderId = s.orderId,
            modeName = s.modeName,
            startedAtEpochMs = s.startedAtEpochMs,
            expectedEndEpochMs = s.expectedEndEpochMs,
            active = true,
          )
        }
      }
      TguMochiListSection(header = "洗烘实时进程") {
        displayRuns.forEach { run ->
          val progress = run.resolvePhaseAndProgress(nowMs)
          val min = progress.remainingSeconds / 60L
          val sec = progress.remainingSeconds % 60L
          val countdown = if (progress.remainingSeconds > 0L) "%02d:%02d".format(min, sec) else "00:00"
          val isCompleted = progress.phase == UjingWashPhase.COMPLETED

          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = run.label,
                  style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = MochiTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "${run.modeName.ifBlank { run.serviceCategory.label }} · ${progress.phase.label} ${(progress.progressFraction * 100f).roundToInt()}%",
                  style = MochiTheme.textStyles.labelSmall,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
                )
              }
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                TguMochiStatusChip(
                  text = if (isCompleted) "已完成" else "追踪中",
                  tone = if (isCompleted) TguMochiTone.SUCCESS else TguMochiTone.PRIMARY,
                )
                Text(
                  text = countdown,
                  style = MochiTheme.textStyles.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                  ),
                  color = if (isCompleted) semantic.success else MochiTheme.colorScheme.primary,
                )
              }
            }
            MochiWavyProgressBar(
              progress = progress.progressFraction.coerceIn(0f, 1f),
              active = !isCompleted,
              color = if (isCompleted) semantic.success else MochiTheme.colorScheme.primary,
              modifier = Modifier.fillMaxWidth(),
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.End,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (activeSession != null && (activeSession.orderId == run.orderId || activeSession.deviceLabel == run.label)) {
                MochiButton(
                  onClick = { onScheduleLaundryAlert(activeSession) },
                  style = MochiButtonStyle.Text,
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                  Text("重设提醒", maxLines = 1, softWrap = false)
                }
              }
              MochiButton(
                onClick = {
                  if (activeRuns.any { it.deviceId == run.deviceId }) {
                    onStopTracking(run.deviceId)
                  } else {
                    onClearActiveSession()
                  }
                },
                style = MochiButtonStyle.Text,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
              ) {
                Text("结束追踪", maxLines = 1, softWrap = false)
              }
            }
          }
        }
      }
    }

    if (idleWatches.isNotEmpty()) {
      TguMochiListSection(
        header = "空闲盯梢（${idleWatches.size} 台）",
        footer = "后台约 15 分钟轮询一次，切回应用或点「立即检测」即时刷新。",
      ) {
        idleWatches.forEach { watch ->
          TguMochiListRow(
            title = watch.label,
            subtitle = watch.lastStatusText.ifBlank { "等待空闲通知" },
            trailing = {
              MochiButton(
                onClick = { onStopTracking(watch.deviceId) },
                style = MochiButtonStyle.Text,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
              ) {
                Text("取消", maxLines = 1, softWrap = false)
              }
            },
          )
        }
        TguMochiListRow(
          title = "立即检测盯梢状态",
          leading = {
            TguIcon(
              name = TguIconNames.RADAR,
              contentDescription = null,
              tint = MochiTheme.colorScheme.onSurfaceVariant,
              size = 18.dp,
            )
          },
          leadingStyle = MochiListLeadingStyle.Symbol,
          enabled = !loading,
          loading = loading,
          onClick = onProbeWatchesNow,
        )
      }
    }
  }

  // 2. Spending KPI Overview Section
  TguMochiListSection(header = "消费总览") {
    if (!analytics.hasData) {
      TguMochiListRow(
        title = "暂无本地账单存档",
        subtitle = "点击上方「同步账单」汇总洗烘、饮水、洗浴与吹风消费",
        onClick = onSyncBillArchive,
        enabled = !loading,
        loading = loading,
      )
    } else {
      val avgSpendFen = if (analytics.totalOrders > 0) analytics.totalSpendFen / analytics.totalOrders else 0L
      TguMochiListRow(
        title = "累计支出",
        subtitle = "共 ${analytics.totalOrders} 笔 · 笔均 ${MoneyFen(avgSpendFen).formatYuan()} · 覆盖 ${analytics.categorySlices.size} 类设备",
        value = MoneyFen(analytics.totalSpendFen).formatYuan(),
        leading = {
          TguIcon(
            name = TguIconNames.STATS,
            contentDescription = null,
            tint = MochiTheme.colorScheme.onSurfaceVariant,
            size = 20.dp,
          )
        },
        leadingStyle = MochiListLeadingStyle.Symbol,
      )
      analytics.categorySlices.take(4).forEach { slice ->
        val iconName = when (slice.category) {
          UjingServiceCategory.WASHER -> TguIconNames.UJING_WASHER
          UjingServiceCategory.WATER -> TguIconNames.UJING_WATER
          UjingServiceCategory.SHOWER -> TguIconNames.UJING_SHOWER
          else -> TguIconNames.UJING_DRYER
        }
        TguMochiListRow(
          title = slice.category.label,
          subtitle = "${slice.orderCount} 次",
          value = if (slice.amountFen > 0L) MoneyFen(slice.amountFen).formatYuan() else "${slice.orderCount} 次",
          leading = {
            TguIcon(
              name = iconName,
              contentDescription = null,
              tint = MochiTheme.colorScheme.onSurfaceVariant,
              size = 18.dp,
            )
          },
          leadingStyle = MochiListLeadingStyle.Symbol,
        )
      }
    }
  }

  // 3. Interactive Chart Section (3-Segment Switcher)
  if (analytics.hasData) {
    TguMochiListSection(header = "消费分析") {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        MochiSegmentedControl(
          selectedIndex = selectedChartTab,
          onSelect = { idx ->
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectedChartTab = idx
          },
          items = STATS_CHART_TABS,
          modifier = Modifier.fillMaxWidth(),
        )

        TguMochiSegmentContent(
          targetState = selectedChartTab,
          directionProvider = { from, to -> to.compareTo(from) },
          label = "ujing_stats_chart_tab",
        ) { activeChartTab ->
          when (activeChartTab) {
          0 -> {
            if (analytics.monthlyTrend.isNotEmpty()) {
              val points = remember(analytics.monthlyTrend) {
                analytics.monthlyTrend.map { m ->
                  MochiChartPoint(label = m.monthLabel, value = m.amountFen / 100f)
                }.toImmutableList()
              }
              TguMochiLineChart(
                points = points,
                color = MochiTheme.colorScheme.primary,
                valueFormatter = { "¥%.2f".format(it) },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(180.dp),
              )
            } else {
              EmptyChartPlaceholder("暂无足够月份数据，同步更多历史订单后将显示月度走势")
            }
          }
          1 -> {
            if (analytics.categorySlices.isNotEmpty()) {
              val points = remember(analytics.categorySlices, analytics.totalSpendFen) {
                analytics.categorySlices.map { s ->
                  MochiChartPoint(
                    label = s.category.label,
                    value = if (analytics.totalSpendFen > 0L) s.amountFen / 100f else s.orderCount.toFloat(),
                  )
                }.toImmutableList()
              }
              TguMochiSectorChart(
                points = points,
                valueFormatter = { v -> if (analytics.totalSpendFen > 0L) "¥%.2f".format(v) else "${v.roundToInt()} 次" },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(190.dp),
              ) { selectedIdx ->
                val title = selectedIdx?.let { points.getOrNull(it)?.label } ?: "累计订单"
                val value = selectedIdx?.let { points.getOrNull(it)?.value }?.let {
                  if (analytics.totalSpendFen > 0L) "¥%.2f".format(it) else "${it.roundToInt()} 次"
                } ?: "${analytics.totalOrders} 笔"
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Text(
                    text = title,
                    style = MochiTheme.textStyles.labelSmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                  )
                  Text(
                    text = value,
                    style = MochiTheme.textStyles.titleSmall.copy(
                      fontWeight = FontWeight.Bold,
                      fontFeatureSettings = "tnum",
                    ),
                    color = MochiTheme.colorScheme.onSurface,
                  )
                }
              }
            } else {
              EmptyChartPlaceholder("暂无设备占比数据")
            }
          }
          else -> {
            if (analytics.timeBuckets.any { it.count > 0 }) {
              val points = remember(analytics.timeBuckets) {
                analytics.timeBuckets.map { b ->
                  MochiChartPoint(label = b.label, value = b.count.toFloat())
                }.toImmutableList()
              }
              TguMochiBarChart(
                points = points,
                color = MochiTheme.colorScheme.tertiary,
                valueFormatter = { "${it.roundToInt()} 次" },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(180.dp),
              )
            } else {
              EmptyChartPlaceholder("暂无时段分布数据")
            }
          }
        }
        }
      }
    }
  }

  // 4. Top Machines Ranking Section
  if (analytics.topMachines.isNotEmpty()) {
    val maxCount = analytics.topMachines.maxOf { it.count }.coerceAtLeast(1)
    TguMochiListSection(header = "常用设备排行 · Top ${analytics.topMachines.size}") {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        analytics.topMachines.forEachIndexed { idx, rank ->
          val rankBg = when (idx) {
            0 -> MochiTheme.colorScheme.primary
            1 -> MochiTheme.colorScheme.tertiary
            else -> MochiTheme.colorScheme.surfaceContainerHighest
          }
          val rankFg = when (idx) {
            0 -> MochiTheme.colorScheme.onPrimary
            1 -> MochiTheme.colorScheme.onTertiary
            else -> MochiTheme.colorScheme.onSurfaceVariant
          }
          val fraction = (rank.count.toFloat() / maxCount.toFloat()).coerceIn(0.08f, 1f)
          Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(22.dp)
                  .clip(CircleShape)
                  .background(rankBg),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = "${idx + 1}",
                  style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.Bold),
                  color = rankFg,
                )
              }
              Text(
                text = rank.machineLabel,
                style = MochiTheme.textStyles.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MochiTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
              Text(
                text = "${rank.count} 次 · ${MoneyFen(rank.amountFen).formatYuan()}",
                style = MochiTheme.textStyles.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MochiTheme.colorScheme.onSurfaceVariant,
              )
            }
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(MochiCapsule)
                .background(MochiTheme.colorScheme.surfaceContainerHighest),
            ) {
              Box(
                modifier = Modifier
                  .fillMaxWidth(fraction)
                  .fillMaxHeight()
                  .clip(MochiCapsule)
                  .background(if (idx == 0) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.tertiary),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun EmptyChartPlaceholder(message: String) {
  Text(
    text = message,
    style = MochiTheme.textStyles.bodySmall,
    color = MochiTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(vertical = 12.dp),
  )
}
