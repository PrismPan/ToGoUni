package com.togouni.app.card

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.WxyktMonthlyHistoryState
import com.togouni.core.designsystem.charts.TguMochiLineChart
import com.togouni.core.designsystem.charts.TguMochiSectorChart
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiNumericText
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CampusCardSpendingAnalyzer
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.TurnoverStats
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.chart.MochiChartPoint
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

private data class PortalAccessoryEntry(
  val label: String,
  val subtitle: String,
  val routePath: String,
  val iconName: String,
)

private val CARD_ANALYTICS_TABS = persistentListOf("消费趋势", "分类占比", "高频商户")
private val LEDGER_FILTER_TABS = persistentListOf("全部", "支出", "收入")

/**
 * Pure Mochi Campus Card Turnover & Analytics section:
 * - 6-month compact MochiSegmentedControl switcher (zero swipe conflict with HorizontalPager)
 * - Hero cashflow summary card with MoM badge & 3-stat strip
 * - 3-segment analytics card using MochiLineChart / MochiSectorChart / Top Merchants
 * - Date-grouped transaction ledger with inline All / Expense / Income filter
 */
@Composable
internal fun CampusCardTurnoverAndStatsSection(
  transactions: List<CardTransaction>,
  monthlyStats: TurnoverStats?,
  monthlyHistory: WxyktMonthlyHistoryState = WxyktMonthlyHistoryState(),
  onLoadMonthlyHistory: (YearMonth) -> Unit = {},
  onClearMonthlyHistory: () -> Unit = {},
) {
  val currentYm = remember { YearMonth.now() }
  val pastMonths = remember(currentYm) { (1L..5L).map { currentYm.minusMonths(it) } }
  val monthLabels = remember(pastMonths) {
    (listOf("本月") + pastMonths.map { "${it.monthValue}月" }).toImmutableList()
  }
  val isHistorySelected = monthlyHistory.selectedYearMonth.isNotBlank()
  val selectedMonthIdx = remember(monthlyHistory.selectedYearMonth, pastMonths) {
    if (!isHistorySelected) {
      0
    } else {
      val idx = pastMonths.indexOfFirst { "%04d-%02d".format(it.year, it.monthValue) == monthlyHistory.selectedYearMonth }
      if (idx >= 0) idx + 1 else 0
    }
  }
  val activeTransactions = if (isHistorySelected) monthlyHistory.transactions else transactions
  val activeStats = if (isHistorySelected) monthlyHistory.stats else monthlyStats

  val overview = remember(activeTransactions, isHistorySelected) {
    CampusCardSpendingAnalyzer.analyze(
      transactions = activeTransactions,
      maxDays = if (isHistorySelected) 31 else 7,
    )
  }
  val momComparison = remember(activeStats, monthlyHistory.previousMonthStats) {
    val curr = activeStats?.expenses?.fen ?: return@remember null
    val prev = monthlyHistory.previousMonthStats?.expenses?.fen ?: return@remember null
    CampusCardSpendingAnalyzer.compareExpenses(curr, prev)
  }
  val maxSingleExpenseFen = remember(activeTransactions) {
    activeTransactions.filterNot { it.isIncome }.maxOfOrNull { abs(it.amount.fen) } ?: 0L
  }
  val dailyAvgExpenseFen = remember(overview) {
    val days = overview.dailyTrend.count { it.expenseFen > 0L }.coerceAtLeast(1)
    if (overview.sampleExpenseFen > 0L) overview.sampleExpenseFen / days else 0L
  }

  var analyticsTab by remember { mutableIntStateOf(0) }
  var ledgerFilter by remember { mutableIntStateOf(0) }
  var showAllLedger by remember(monthlyHistory.selectedYearMonth, ledgerFilter) { mutableStateOf(false) }

  val semantic = MochiTheme.tguSemanticColors
  val slicePalette = listOf(
    MochiTheme.colorScheme.primary,
    MochiTheme.colorScheme.tertiary,
    semantic.success,
    semantic.warning,
    MochiTheme.colorScheme.secondary,
  )

  val filteredTransactions = remember(activeTransactions, ledgerFilter) {
    when (ledgerFilter) {
      1 -> activeTransactions.filterNot { it.isIncome }
      2 -> activeTransactions.filter { it.isIncome }
      else -> activeTransactions
    }
  }
  val visibleTransactions = remember(filteredTransactions, showAllLedger) {
    if (showAllLedger || filteredTransactions.size <= 15) filteredTransactions else filteredTransactions.take(15)
  }
  val groupedLedger = remember(visibleTransactions) {
    val map = LinkedHashMap<String, MutableList<CardTransaction>>()
    visibleTransactions.forEach { tx ->
      val dayKey = extractTxDayHeader(tx.occurredAt)
      map.getOrPut(dayKey) { mutableListOf() }.add(tx)
    }
    map.entries.map { it.key to it.value.toList() }
  }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    // 1. Non-scrolling 6-slot month selector
    MochiSegmentedControl(
      selectedIndex = selectedMonthIdx,
      onSelect = { idx ->
        if (idx == 0) {
          onClearMonthlyHistory()
        } else {
          pastMonths.getOrNull(idx - 1)?.let(onLoadMonthlyHistory)
        }
      },
      items = monthLabels,
      modifier = Modifier.fillMaxWidth(),
    )

    // Loading / Error states
    if (monthlyHistory.loading) {
      TguMochiListCard(showDividers = false) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
          Text(
            text = "正在拉取 ${monthlyHistory.selectedYearMonth} 账单与环比统计…",
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else if (!monthlyHistory.errorMessage.isNullOrBlank() && isHistorySelected) {
      MochiSurface(
        shape = MochiRoundedRectangle(16.dp),
        color = MochiTheme.colorScheme.errorContainer,
        contentColor = MochiTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = monthlyHistory.errorMessage,
          style = MochiTheme.textStyles.bodySmall,
          color = MochiTheme.colorScheme.onErrorContainer,
          modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        )
      }
    }

    if (activeTransactions.isEmpty() && activeStats == null && !monthlyHistory.loading) {
      TguMochiEmptyState(
        title = "暂无消费流水",
        message = if (isHistorySelected) {
          "${monthlyHistory.selectedYearMonth} 暂无消费流水记录"
        } else {
          "暂无近期消费流水，点击右上角刷新同步"
        },
        iconName = TguIconNames.RECEIPT,
      )
      return
    }

    // 2. Clean Mochi Cashflow Summary Card (single groupedContainer surface, zero nested mini boxes)
    if (activeStats != null || overview.hasExpenseData) {
      val expFen = abs(activeStats?.expenses?.fen ?: overview.sampleExpenseFen)
      val incFen = abs(activeStats?.income?.fen ?: activeTransactions.filter { it.isIncome }.sumOf { abs(it.amount.fen) })
      val totalFlow = (expFen + incFen).coerceAtLeast(1L)

      TguMochiListSection(
        header = if (isHistorySelected) "${monthlyHistory.selectedYearMonth} 账单概览" else "${currentYm.monthValue}月账单概览",
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = "累计支出",
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.onSurfaceVariant,
              )
              TguMochiNumericText(
                text = MoneyFen(expFen).formatYuan(),
                style = MochiTheme.textStyles.headlineMedium.copy(
                  fontWeight = FontWeight.Bold,
                  fontFeatureSettings = "tnum",
                ),
                color = MochiTheme.colorScheme.onSurface,
                maxLines = 1,
                contentAlignment = Alignment.CenterStart,
              )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
              val momPct = momComparison?.changePercent
              if (momPct != null) {
                val sign = if (momPct > 0f) "+" else ""
                TguMochiStatusChip(
                  text = "较上月 $sign${momPct.roundToInt()}%",
                  tone = if (momComparison.deltaFen <= 0L) TguMochiTone.SUCCESS else TguMochiTone.NEUTRAL,
                )
              }
              Text(
                text = "收入 +${MoneyFen(incFen).formatYuan()}",
                style = MochiTheme.textStyles.subhead.copy(
                  fontWeight = FontWeight.Medium,
                  fontFeatureSettings = "tnum",
                ),
                color = MochiTheme.colorScheme.onSurfaceVariant,
              )
            }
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
                .fillMaxWidth((expFen.toFloat() / totalFlow.toFloat()).coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(MochiCapsule)
                .background(MochiTheme.colorScheme.primary),
            )
          }

          if (overview.expenseCount > 0) {
            MochiHorizontalDivider()
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              CashflowMiniStat(
                label = "消费笔数",
                value = "${overview.expenseCount} 笔",
                modifier = Modifier.weight(1f),
              )
              CashflowMiniStat(
                label = "活跃日均",
                value = MoneyFen(dailyAvgExpenseFen).formatYuan(),
                modifier = Modifier.weight(1f),
              )
              CashflowMiniStat(
                label = "单笔最高",
                value = MoneyFen(maxSingleExpenseFen).formatYuan(),
                modifier = Modifier.weight(1f),
              )
            }
          }
        }
      }
    }

    // 3. 3-Segment Analytics Card
    if (overview.hasExpenseData) {
      TguMochiListSection(header = "消费分析") {
        Column(modifier = Modifier.padding(16.dp)) {
          MochiSegmentedControl(
            selectedIndex = analyticsTab,
            onSelect = { analyticsTab = it },
            items = CARD_ANALYTICS_TABS,
            modifier = Modifier.fillMaxWidth(),
          )

          Spacer(modifier = Modifier.height(14.dp))

          TguMochiSegmentContent(
            targetState = analyticsTab,
            directionProvider = { from, to -> to.compareTo(from) },
            label = "card_analytics_tab",
          ) { activeAnalyticsTab ->
            when (activeAnalyticsTab) {
            0 -> {
              val chartPoints = remember(overview.dailyTrend) {
                overview.dailyTrend.map { pt ->
                  MochiChartPoint(label = pt.dayLabel, value = pt.expenseFen / 100f)
                }.toImmutableList()
              }
              TguMochiLineChart(
                points = chartPoints,
                color = MochiTheme.colorScheme.primary,
                valueFormatter = { "¥%.2f".format(it) },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(180.dp),
              )
            }
            1 -> {
              val sectorPoints = remember(overview.categories) {
                overview.categories.map { slice ->
                  MochiChartPoint(label = slice.category, value = slice.amountFen / 100f)
                }.toImmutableList()
              }
              TguMochiSectorChart(
                points = sectorPoints,
                valueFormatter = { "¥%.2f".format(it) },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(200.dp),
              ) { selectedIdx ->
                val title = selectedIdx?.let { sectorPoints.getOrNull(it)?.label } ?: "样本支出"
                val value = selectedIdx?.let { sectorPoints.getOrNull(it)?.value }?.let { "¥%.2f".format(it) }
                  ?: MoneyFen(overview.sampleExpenseFen).formatYuan()
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Text(
                    text = title,
                    style = MochiTheme.textStyles.labelSmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                  )
                  Text(
                    text = value,
                    style = MochiTheme.textStyles.titleSmall.copy(
                      fontWeight = FontWeight.Bold,
                      fontFeatureSettings = "tnum",
                    ),
                    color = MochiTheme.colorScheme.onSurface,
                    maxLines = 1,
                  )
                }
              }
              if (overview.categories.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  overview.categories.forEachIndexed { idx, slice ->
                    val dotColor = slicePalette[idx % slicePalette.size]
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                      ) {
                        Box(
                          modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                        )
                        Text(
                          text = slice.category,
                          style = MochiTheme.textStyles.bodySmall,
                          color = MochiTheme.colorScheme.onSurface,
                        )
                      }
                      Text(
                        text = MoneyFen(slice.amountFen).formatYuan(),
                        style = MochiTheme.textStyles.labelMedium.copy(
                          fontWeight = FontWeight.SemiBold,
                          fontFeatureSettings = "tnum",
                        ),
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
              }
            }
            else -> {
              if (overview.topMerchants.isEmpty()) {
                Text(
                  text = "暂无高频商户排行数据",
                  style = MochiTheme.textStyles.bodySmall,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
                )
              } else {
                val maxMerchantFen = overview.topMerchants.maxOf { it.amountFen }.coerceAtLeast(1L)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  overview.topMerchants.forEachIndexed { idx, rank ->
                    val barColor = slicePalette[idx % slicePalette.size]
                    val fraction = (rank.amountFen.toFloat() / maxMerchantFen.toFloat()).coerceIn(0.08f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        Row(
                          modifier = Modifier.weight(1f),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                          MochiSurface(
                            shape = MochiRoundedRectangle(7.dp),
                            color = barColor.copy(alpha = 0.16f),
                            contentColor = barColor,
                            modifier = Modifier.size(22.dp),
                          ) {
                            Box(
                              modifier = Modifier.fillMaxSize(),
                              contentAlignment = Alignment.Center,
                            ) {
                              Text(
                                text = "${idx + 1}",
                                style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = barColor,
                              )
                            }
                          }
                          Text(
                            text = rank.merchantName,
                            style = MochiTheme.textStyles.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MochiTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                          )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                          text = "${MoneyFen(rank.amountFen).formatYuan()}（${rank.transactionCount}笔）",
                          style = MochiTheme.textStyles.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                          ),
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
                            .background(barColor),
                        )
                      }
                    }
                  }
                }
              }
            }
          }
          }
        }
      }
    }

    // 4. Date-grouped Transaction Ledger Card
    if (activeTransactions.isNotEmpty()) {
      TguMochiListSection(header = "账单明细（${filteredTransactions.size}）") {
        Column(modifier = Modifier.padding(16.dp)) {
          MochiSegmentedControl(
            selectedIndex = ledgerFilter,
            onSelect = { ledgerFilter = it },
            items = LEDGER_FILTER_TABS,
            modifier = Modifier.fillMaxWidth(),
          )

          Spacer(modifier = Modifier.height(14.dp))

          TguMochiSegmentContent(
            targetState = ledgerFilter,
            directionProvider = { from, to -> to.compareTo(from) },
            label = "card_ledger_filter",
          ) { activeFilter ->
            val tabFiltered = remember(activeTransactions, activeFilter) {
              when (activeFilter) {
                1 -> activeTransactions.filterNot { it.isIncome }
                2 -> activeTransactions.filter { it.isIncome }
                else -> activeTransactions
              }
            }
            val tabVisible = remember(tabFiltered, showAllLedger) {
              if (showAllLedger || tabFiltered.size <= 15) tabFiltered else tabFiltered.take(15)
            }
            val tabGrouped = remember(tabVisible) {
              val map = LinkedHashMap<String, MutableList<CardTransaction>>()
              tabVisible.forEach { tx ->
                val dayKey = extractTxDayHeader(tx.occurredAt)
                map.getOrPut(dayKey) { mutableListOf() }.add(tx)
              }
              map.entries.map { it.key to it.value.toList() }
            }
            if (tabGrouped.isEmpty()) {
              Text(
                text = if (activeFilter == 1) "该时段暂无支出明细" else "该时段暂无收入/充值明细",
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
              )
            } else {
              Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                tabGrouped.forEach { (dayLabel, dayTxs) ->
                val dayOut = dayTxs.filterNot { it.isIncome }.sumOf { abs(it.amount.fen) }
                val dayIn = dayTxs.filter { it.isIncome }.sumOf { abs(it.amount.fen) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = dayLabel,
                      style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                      color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                    val daySummary = buildList {
                      if (dayOut > 0L) add("支 ${MoneyFen(dayOut).formatYuan()}")
                      if (dayIn > 0L) add("收 ${MoneyFen(dayIn).formatYuan()}")
                    }.joinToString("  ")
                    if (daySummary.isNotBlank()) {
                      Text(
                        text = daySummary,
                        style = MochiTheme.textStyles.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }

                  dayTxs.forEachIndexed { idx, tx ->
                    TransactionLedgerRow(tx = tx)
                    if (idx < dayTxs.lastIndex) {
                      MochiHorizontalDivider(modifier = Modifier.padding(start = 46.dp))
                    }
                  }
                }
              }
            }

            if (!showAllLedger && tabFiltered.size > 15) {
              Spacer(modifier = Modifier.height(12.dp))
              MochiButton(
                onClick = { showAllLedger = true },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text("展开全部 ${tabFiltered.size} 条明细")
              }
            }
          }
          }
        }
      }
    }
  }
}

@Composable
private fun CashflowMiniStat(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(vertical = 2.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(
      text = value,
      style = MochiTheme.textStyles.body.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
      ),
      color = MochiTheme.colorScheme.onSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Text(
      text = label,
      style = MochiTheme.textStyles.footnote,
      color = MochiTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
    )
  }
}

@Composable
private fun TransactionLedgerRow(tx: CardTransaction) {
  val semantic = MochiTheme.tguSemanticColors
  val category = remember(tx.merchantName, tx.typeName) {
    CampusCardSpendingAnalyzer.classifyCategory(tx.merchantName, tx.typeName)
  }
  val iconName = when {
    tx.isIncome -> TguIconNames.WALLET
    category.contains("餐") -> TguIconNames.UTENSILS
    category.contains("超市") || category.contains("购物") -> TguIconNames.SHOPPING_BAG
    category.contains("水电") || category.contains("洗浴") -> TguIconNames.ELECTRICITY
    else -> TguIconNames.RECEIPT
  }
  val timeOnly = remember(tx.occurredAt) { extractTxTimeShort(tx.occurredAt) }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      TguIcon(
        name = iconName,
        contentDescription = null,
        tint = MochiTheme.colorScheme.onSurfaceVariant,
        size = 20.dp,
      )
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = tx.merchantName.ifBlank { tx.typeName.ifBlank { "校园消费" } },
          style = MochiTheme.textStyles.body,
          color = MochiTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val sub = listOfNotNull(
          timeOnly.takeIf { it.isNotBlank() },
          tx.typeName.takeIf { it.isNotBlank() && it != tx.merchantName },
        ).joinToString(" · ")
        if (sub.isNotBlank()) {
          Text(
            text = sub,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
    Spacer(modifier = Modifier.width(8.dp))
    Text(
      text = tx.amount.formatSigned(tx.isIncome),
      style = MochiTheme.textStyles.body.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
      ),
      color = if (tx.isIncome) semantic.success else MochiTheme.colorScheme.onSurface,
    )
  }
}

private val TX_DATE_REGEX = Regex("""(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})""")
private val TX_MD_REGEX = Regex("""(?<!\d)(\d{1,2})[-/.月](\d{1,2})""")
private val TX_TIME_REGEX = Regex("""(\d{1,2}:\d{2})""")

private fun extractTxDayHeader(occurredAt: String): String {
  val trimmed = occurredAt.trim()
  TX_DATE_REGEX.find(trimmed)?.let { m ->
    val mo = m.groupValues[2].toIntOrNull()
    val d = m.groupValues[3].toIntOrNull()
    if (mo != null && d != null) return "${mo}月${d}日"
  }
  TX_MD_REGEX.find(trimmed)?.let { m ->
    val mo = m.groupValues[1].toIntOrNull()
    val d = m.groupValues[2].toIntOrNull()
    if (mo != null && d != null) return "${mo}月${d}日"
  }
  return trimmed.substringBefore(' ').ifBlank { "近期" }
}

private fun extractTxTimeShort(occurredAt: String): String =
  TX_TIME_REGEX.find(occurredAt)?.groupValues?.getOrNull(1) ?: occurredAt.trim()

@Composable
internal fun CampusCardMoreServicesSection(
  onOpenAlipayCardRecharge: () -> Unit,
  onOpenWebPortal: (title: String, routePath: String) -> Unit,
) {
  val portalEntries = remember {
    listOf(
      PortalAccessoryEntry("卡片充值", "通过支付宝快捷充值到校园卡", "/campus-card/?name=cardRecharge", TguIconNames.WALLET),
      PortalAccessoryEntry("账单查询", "在官方门户查看完整历史账单", "/campus-card/?name=billList", TguIconNames.RECEIPT),
      PortalAccessoryEntry("挂失与解挂", "卡片遗失紧急挂失或恢复使用", "/campus-card/?name=cardOperation", TguIconNames.CARD_OFF),
      PortalAccessoryEntry("修改消费密码", "修改 6 位校园卡支付密码", "/campus-card/?name=cardSetPwd", TguIconNames.KEY),
      PortalAccessoryEntry("我的卡包", "查看虚拟卡、绑卡与账户状态", "/campus-card/?name=campusCard", TguIconNames.CAMPUS_CARD),
      PortalAccessoryEntry("完整官方门户", "打开天工大微校一卡通全部服务", "/plat/shouyeUser?index=1", TguIconNames.EXTERNAL_LINK),
    )
  }

  TguMochiListSection(
    header = "更多一卡通业务",
    footer = "长尾业务将通过免密安全沙盒打开校方官方页面。",
  ) {
    portalEntries.forEach { entry ->
      TguMochiListRow(
        title = entry.label,
        subtitle = entry.subtitle,
        leadingStyle = MochiListLeadingStyle.Symbol,
        leading = {
          TguIcon(
            name = entry.iconName,
            contentDescription = null,
            size = 20.dp,
            tint = MochiTheme.colorScheme.onSurfaceVariant,
          )
        },
        chevron = true,
        onClick = {
          if (entry.routePath == "/campus-card/?name=cardRecharge") {
            onOpenAlipayCardRecharge()
          } else {
            onOpenWebPortal(entry.label, entry.routePath)
          }
        },
      )
    }
  }
}
