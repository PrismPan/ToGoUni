package com.togouni.app.ujing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.charts.TguBarChart
import com.togouni.core.designsystem.charts.TguBarEntry
import com.togouni.core.designsystem.charts.TguChartPoint
import com.togouni.core.designsystem.charts.TguDonutChart
import com.togouni.core.designsystem.charts.TguDonutSlice
import com.togouni.core.designsystem.charts.TguLineTrendChart
import com.togouni.core.designsystem.charts.TguLinearMetricBar
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingSpendingAnalyzer
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.UjingWashPhase
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val STATS_CHART_TABS = listOf("月度趋势", "设备占比", "常用时段")

/**
 * V1.5 Ujing 5th Tab ("统计") — clean Material You Bento layout:
 * - Adaptive top tracking bar (collapses idle states into a slim 2-column strip)
 * - Dedicated Hero Spending KPI card + 4-category breakdown chips
 * - Single interactive 3-segment chart card (zero horizontal swipe conflict with HorizontalPager)
 * - Dedicated visual Top-Machines ranking card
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
  val semantic = MaterialTheme.tguSemanticColors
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

  val categoryColors = listOf(
    MaterialTheme.colorScheme.primary,
    MaterialTheme.colorScheme.tertiary,
    semantic.success,
    semantic.warning,
  )

  val view = LocalView.current
  // 1. Adaptive Tracking Status Section
  if (!hasLiveTimer && idleWatches.isEmpty()) {
    TguBentoCard {
      Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CompactStatusTile(
            icon = Icons.Rounded.Timer,
            iconTint = MaterialTheme.colorScheme.primary,
            title = "洗烘进程",
            value = "当前空闲",
            modifier = Modifier.weight(1f),
          )
          CompactStatusTile(
            icon = Icons.Rounded.Radar,
            iconTint = MaterialTheme.colorScheme.tertiary,
            title = "空闲盯梢",
            value = "0 台监控",
            modifier = Modifier.weight(1f),
          )
        }
        Text(
          text = "启动洗衣/吹风自动追踪进度 · 在「洗烘」页点铃铛可开启空闲盯梢",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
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
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f),
      ) {
        Column(
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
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
                  Icon(Icons.Rounded.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
                }
              }
              Text("洗烘实时进程", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            }
            TguStatusPill(label = "实时追踪中", dotColor = semantic.success)
          }

          displayRuns.forEach { run ->
            val progress = run.resolvePhaseAndProgress(nowMs)
            val min = progress.remainingSeconds / 60L
            val sec = progress.remainingSeconds % 60L
            val countdown = if (progress.remainingSeconds > 0L) "%02d:%02d".format(min, sec) else "00:00"
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
              contentColor = MaterialTheme.colorScheme.onSurface,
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
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = run.label,
                      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "${run.modeName.ifBlank { run.serviceCategory.label }} · ${progress.phase.label}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Text(
                    text = countdown,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = if (progress.phase == UjingWashPhase.COMPLETED) semantic.success else MaterialTheme.colorScheme.primary,
                  )
                }
                TguLinearMetricBar(
                  leadingLabel = progress.phase.label,
                  trailingLabel = "${(progress.progressFraction * 100f).roundToInt()}%",
                  progress = progress.progressFraction,
                  fillColor = if (progress.phase == UjingWashPhase.COMPLETED) semantic.success else MaterialTheme.colorScheme.primary,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.End,
                ) {
                  if (activeSession != null && (activeSession.orderId == run.orderId || activeSession.deviceLabel == run.label)) {
                    TextButton(
                      onClick = { onScheduleLaundryAlert(activeSession) },
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                      Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(15.dp))
                      Spacer(modifier = Modifier.width(4.dp))
                      Text("重设提醒")
                    }
                  }
                  TextButton(
                    onClick = {
                      if (activeRuns.any { it.deviceId == run.deviceId }) {
                        onStopTracking(run.deviceId)
                      } else {
                        onClearActiveSession()
                      }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                  ) {
                    Text("结束追踪")
                  }
                }
              }
            }
          }
        }
      }
    }

    if (idleWatches.isNotEmpty()) {
      TguBentoCard {
        Column(
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                contentColor = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(32.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                }
              }
              Text("空闲盯梢（${idleWatches.size} 台）", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            }
            FilledTonalButton(
              onClick = onProbeWatchesNow,
              enabled = !loading,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
              Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("立即检测", maxLines = 1, softWrap = false)
            }
          }
          idleWatches.forEach { watch ->
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              contentColor = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = watch.label,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = watch.lastStatusText.ifBlank { "等待空闲通知" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                TextButton(
                  onClick = { onStopTracking(watch.deviceId) },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                  Text("取消")
                }
              }
            }
          }
          Text(
            text = "后台约 15 分钟轮询一次 · 切回应用或点「立即检测」即时刷新",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }

  // 2. Hero Spending KPI Overview Card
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
              Icon(Icons.Rounded.BarChart, contentDescription = null, modifier = Modifier.size(18.dp))
            }
          }
          Text("消费总览", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
        }
        FilledTonalButton(
          onClick = onSyncBillArchive,
          enabled = !loading,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
          if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text("同步中", maxLines = 1, softWrap = false)
          } else {
            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("同步账单", maxLines = 1, softWrap = false)
          }
        }
      }

      if (!analytics.hasData) {
        Text(
          text = "暂无本地账单存档。点击「同步账单」自动汇总洗烘、饮水、洗浴与吹风消费，生成月度趋势与常用设备排行。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        val avgSpendFen = if (analytics.totalOrders > 0) analytics.totalSpendFen / analytics.totalOrders else 0L
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(
                text = "累计支出",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = MoneyFen(analytics.totalSpendFen).formatYuan(),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "笔均 ${MoneyFen(avgSpendFen).formatYuan()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(
                text = "归档订单",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = "${analytics.totalOrders} 笔",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
              )
              Text(
                text = "覆盖 ${analytics.categorySlices.size} 类设备",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        if (analytics.categorySlices.isNotEmpty()) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            analytics.categorySlices.take(4).forEach { slice ->
              val dotColor = when (slice.category) {
                UjingServiceCategory.WASHER -> categoryColors[0]
                UjingServiceCategory.WATER -> categoryColors[1]
                UjingServiceCategory.SHOWER -> categoryColors[2]
                else -> categoryColors[3]
              }
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
              ) {
                Column(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                  verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Box(
                      modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                    )
                    Text(
                      text = slice.category.label,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                    )
                  }
                  Text(
                    text = if (slice.amountFen > 0L) MoneyFen(slice.amountFen).formatYuan() else "${slice.orderCount}次",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  // 3. Dedicated Interactive Chart Card (3-Segment Switcher — zero stacked wall-of-charts)
  if (analytics.hasData) {
    val indicatorPos = animateFloatAsState(
      targetValue = selectedChartTab.toFloat(),
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
      label = "ujingStatsChartTab",
    )
    val indicatorColor = MaterialTheme.colorScheme.primary
    TguBentoCard {
      Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Dimensionless drawBehind 3-segment pill switcher (zero HorizontalPager conflict)
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(3.dp)
              .drawBehind {
                val segW = size.width / STATS_CHART_TABS.size
                val left = indicatorPos.value * segW
                drawRoundRect(
                  color = indicatorColor,
                  topLeft = Offset(left, 0f),
                  size = Size(segW, size.height),
                  cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                )
              },
          ) {
            STATS_CHART_TABS.forEachIndexed { idx, label ->
              val selected = selectedChartTab == idx
              Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                  .weight(1f)
                  .clip(CircleShape)
                  .clickable {
                    if (selectedChartTab != idx) {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      selectedChartTab = idx
                    }
                  }
                  .padding(vertical = 8.dp),
              ) {
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                  ),
                  color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.Center,
                  maxLines = 1,
                )
              }
            }
          }
        }

        when (selectedChartTab) {
          0 -> {
            if (analytics.monthlyTrend.isNotEmpty()) {
              val points = analytics.monthlyTrend.map { m ->
                TguChartPoint(
                  label = m.monthLabel,
                  value = m.amountFen / 100f,
                  valueText = "${MoneyFen(m.amountFen).formatYuan()} (${m.orderCount}笔)",
                )
              }
              TguLineTrendChart(
                points = points,
                lineColor = MaterialTheme.colorScheme.primary,
                valueFormatter = { "¥%.2f".format(it) },
              )
            } else {
              EmptyChartPlaceholder("暂无足够月份数据，同步更多历史订单后将显示月度走势")
            }
          }
          1 -> {
            if (analytics.categorySlices.isNotEmpty()) {
              val slices = analytics.categorySlices.map { s ->
                val color = when (s.category) {
                  UjingServiceCategory.WASHER -> categoryColors[0]
                  UjingServiceCategory.WATER -> categoryColors[1]
                  UjingServiceCategory.SHOWER -> categoryColors[2]
                  else -> categoryColors[3]
                }
                TguDonutSlice(
                  label = s.category.label,
                  value = if (analytics.totalSpendFen > 0L) s.amountFen / 100f else s.orderCount.toFloat(),
                  valueText = if (s.amountFen > 0L) MoneyFen(s.amountFen).formatYuan() else "${s.orderCount} 次",
                  color = color,
                )
              }
              TguDonutChart(
                slices = slices,
                centerTitle = "累计订单",
                centerValue = "${analytics.totalOrders} 笔",
              )
            } else {
              EmptyChartPlaceholder("暂无设备占比数据")
            }
          }
          else -> {
            if (analytics.timeBuckets.any { it.count > 0 }) {
              val entries = analytics.timeBuckets.map { b ->
                TguBarEntry(label = b.label, value = b.count.toFloat(), valueText = "${b.count} 次")
              }
              TguBarChart(
                entries = entries,
                barColor = MaterialTheme.colorScheme.tertiary,
                valueFormatter = { "${it.roundToInt()} 次" },
              )
            } else {
              EmptyChartPlaceholder("暂无时段分布数据")
            }
          }
        }
      }
    }
  }

  // 4. Dedicated Top Machines Ranking Card
  if (analytics.topMachines.isNotEmpty()) {
    val maxCount = analytics.topMachines.maxOf { it.count }.coerceAtLeast(1)
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      contentColor = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("常用设备排行", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
          }
          TguStatusPill(label = "Top ${analytics.topMachines.size}", dotColor = MaterialTheme.colorScheme.tertiary)
        }

        analytics.topMachines.forEachIndexed { idx, rank ->
          val rankBg = when (idx) {
            0 -> MaterialTheme.colorScheme.primary
            1 -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
          }
          val rankFg = when (idx) {
            0 -> MaterialTheme.colorScheme.onPrimary
            1 -> MaterialTheme.colorScheme.onTertiary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
          }
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = rankBg,
                contentColor = rankFg,
                modifier = Modifier.size(22.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(
                    text = "${idx + 1}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                  )
                }
              }
              Text(
                text = rank.machineLabel,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
              Text(
                text = "${rank.count} 次 · ${MoneyFen(rank.amountFen).formatYuan()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            TguLinearMetricBar(
              leadingLabel = "",
              trailingLabel = "",
              progress = (rank.count.toFloat() / maxCount.toFloat()).coerceIn(0.08f, 1f),
              fillColor = if (idx == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.78f),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CompactStatusTile(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  iconTint: androidx.compose.ui.graphics.Color,
  title: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
      Column {
        Text(
          text = title,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
        Text(
          text = value,
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun EmptyChartPlaceholder(message: String) {
  Text(
    text = message,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(vertical = 12.dp),
  )
}
