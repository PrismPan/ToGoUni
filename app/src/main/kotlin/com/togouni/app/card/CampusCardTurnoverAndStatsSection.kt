package com.togouni.app.card

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CreditCardOff
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.WxyktMonthlyHistoryState
import com.togouni.core.designsystem.charts.TguChartPoint
import com.togouni.core.designsystem.charts.TguDonutChart
import com.togouni.core.designsystem.charts.TguDonutSlice
import com.togouni.core.designsystem.charts.TguLineTrendChart
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CampusCardSpendingAnalyzer
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.TurnoverStats
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

private data class PortalAccessoryTile(
  val label: String,
  val routePath: String,
  val icon: ImageVector,
)

private val CARD_ANALYTICS_TABS = listOf("消费趋势", "分类占比", "高频商户")

/**
 * Redesigned Campus Card Turnover & Analytics section (non-lazy Column hosted in parent LazyColumn):
 * - Zero-LazyRow 6-month compact switcher (eliminates HorizontalPager swipe conflict)
 * - Dedicated tonal Hero cashflow KPI card with MoM badge & 3-stat strip (preserves live `monthlyStats`)
 * - Clean 3-segment analytics card (`消费趋势 / 分类占比 / 高频商户` with progress bars)
 * - Date-grouped, icon-enhanced ledger with inline `全部 / 支出 / 收入` filter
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
  val isHistorySelected = monthlyHistory.selectedYearMonth.isNotBlank()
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

  var analyticsTab by remember { mutableIntStateOf(0) } // 0 = 消费趋势, 1 = 分类占比, 2 = 高频商户
  var ledgerFilter by remember { mutableIntStateOf(0) } // 0 = 全部, 1 = 支出, 2 = 收入
  var showAllLedger by remember(monthlyHistory.selectedYearMonth, ledgerFilter) { mutableStateOf(false) }

  val semantic = MaterialTheme.tguSemanticColors
  val slicePalette = listOf(
    MaterialTheme.colorScheme.primary,
    MaterialTheme.colorScheme.tertiary,
    semantic.success,
    semantic.warning,
    MaterialTheme.colorScheme.secondary,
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
    // 1. Non-Scrolling 6-Slot Month Selector Bar (zero swipe conflict with HorizontalPager)
    Surface(
      shape = RoundedCornerShape(14.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      contentColor = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
      ) {
        MonthBarItem(
          label = "本月",
          selected = !isHistorySelected,
          onClick = onClearMonthlyHistory,
          modifier = Modifier.weight(1.15f),
        )
        pastMonths.forEach { ym ->
          val key = "%04d-%02d".format(ym.year, ym.monthValue)
          MonthBarItem(
            label = "${ym.monthValue}月",
            selected = monthlyHistory.selectedYearMonth == key,
            onClick = { onLoadMonthlyHistory(ym) },
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    // Loading / Error States
    if (monthlyHistory.loading) {
      TguBentoCard {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          Text(
            text = "正在拉取 ${monthlyHistory.selectedYearMonth} 账单与环比统计…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else if (!monthlyHistory.errorMessage.isNullOrBlank() && isHistorySelected) {
      TguBentoCard(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.42f)) {
        Text(
          text = monthlyHistory.errorMessage,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }
    }

    if (activeTransactions.isEmpty() && activeStats == null && !monthlyHistory.loading) {
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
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
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
              )
            }
          }
          Text(
            text = if (isHistorySelected) {
              "${monthlyHistory.selectedYearMonth} 暂无消费流水记录"
            } else {
              "暂无近期消费流水，点击右上角刷新同步"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
          )
        }
      }
      return
    }

    // 2. Dedicated Tonal Hero Cashflow KPI Card
    if (activeStats != null || overview.hasExpenseData) {
      val expFen = abs(activeStats?.expenses?.fen ?: overview.sampleExpenseFen)
      val incFen = abs(activeStats?.income?.fen ?: activeTransactions.filter { it.isIncome }.sumOf { abs(it.amount.fen) })
      val totalFlow = (expFen + incFen).coerceAtLeast(1L)

      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = if (isHistorySelected) "${monthlyHistory.selectedYearMonth} 账单" else "${currentYm.monthValue}月账单概览",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
          )
          val momPct = momComparison?.changePercent
          if (momPct != null) {
            val sign = if (momPct > 0f) "+" else ""
            TguStatusPill(
              label = "较上月 $sign${momPct.roundToInt()}%",
              dotColor = if (momComparison.deltaFen <= 0L) semantic.success else MaterialTheme.colorScheme.tertiary,
            )
          } else {
            TguStatusPill(
              label = "${activeTransactions.size} 笔流水",
              dotColor = MaterialTheme.colorScheme.primary,
            )
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Bottom,
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = "累计支出",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = MoneyFen(expFen).formatYuan(),
              style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            )
          }
          Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = "累计收入",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "+${MoneyFen(incFen).formatYuan()}",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = semantic.success,
            )
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Dual-tone Expense vs Income Ratio Bar
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(semantic.success.copy(alpha = 0.28f)),
        ) {
          Box(
            modifier = Modifier
              .fillMaxWidth((expFen.toFloat() / totalFlow.toFloat()).coerceIn(0f, 1f))
              .fillMaxHeight()
              .clip(RoundedCornerShape(999.dp))
              .background(MaterialTheme.colorScheme.primary),
          )
        }

        if (overview.expenseCount > 0) {
          Spacer(modifier = Modifier.height(10.dp))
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

    // 3. Dedicated 3-Segment Analytics Card (Trend / Category / Top Merchants)
    if (overview.hasExpenseData) {
      TguBentoCard {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
          ) {
            CARD_ANALYTICS_TABS.forEachIndexed { idx, label ->
              val selected = analyticsTab == idx
              Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(9.dp))
                  .clickable { analyticsTab = idx },
              ) {
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  textAlign = TextAlign.Center,
                  maxLines = 1,
                  modifier = Modifier.padding(vertical = 7.dp),
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (analyticsTab) {
          0 -> {
            val chartPoints = remember(overview.dailyTrend) {
              overview.dailyTrend.map { pt ->
                TguChartPoint(
                  label = pt.dayLabel,
                  value = pt.expenseFen / 100f,
                  valueText = MoneyFen(pt.expenseFen).formatYuan(),
                )
              }
            }
            TguLineTrendChart(
              points = chartPoints,
              lineColor = MaterialTheme.colorScheme.primary,
              valueFormatter = { "¥%.2f".format(it) },
            )
          }
          1 -> {
            val donutSlices = remember(overview.categories, slicePalette) {
              overview.categories.mapIndexed { idx, slice ->
                TguDonutSlice(
                  label = slice.category,
                  value = slice.amountFen / 100f,
                  valueText = MoneyFen(slice.amountFen).formatYuan(),
                  color = slicePalette[idx % slicePalette.size],
                )
              }
            }
            TguDonutChart(
              slices = donutSlices,
              centerTitle = "样本支出",
              centerValue = MoneyFen(overview.sampleExpenseFen).formatYuan(),
            )
          }
          else -> {
            if (overview.topMerchants.isEmpty()) {
              Text(
                text = "暂无高频商户排行数据",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        Surface(
                          shape = RoundedCornerShape(7.dp),
                          color = barColor.copy(alpha = 0.16f),
                          contentColor = barColor,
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
                          text = rank.merchantName,
                          style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                      }
                      Spacer(modifier = Modifier.width(8.dp))
                      Text(
                        text = "${MoneyFen(rank.amountFen).formatYuan()} · ${rank.transactionCount}笔",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    Box(
                      modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                      Box(
                        modifier = Modifier
                          .fillMaxWidth(fraction)
                          .fillMaxHeight()
                          .clip(RoundedCornerShape(999.dp))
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

    // 4. Date-Grouped, Icon-Enhanced Transaction Ledger Card
    if (activeTransactions.isNotEmpty()) {
      TguBentoCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "账单明细（${filteredTransactions.size}）",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("全部", "支出", "收入").forEachIndexed { idx, label ->
              val selected = ledgerFilter == idx
              Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                  .clip(RoundedCornerShape(9.dp))
                  .clickable { ledgerFilter = idx },
              ) {
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (groupedLedger.isEmpty()) {
          Text(
            text = if (ledgerFilter == 1) "该时段暂无支出明细" else "该时段暂无收入/充值明细",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
          )
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            groupedLedger.forEach { (dayLabel, dayTxs) ->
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
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  val daySummary = buildList {
                    if (dayOut > 0L) add("支 ${MoneyFen(dayOut).formatYuan()}")
                    if (dayIn > 0L) add("收 ${MoneyFen(dayIn).formatYuan()}")
                  }.joinToString(" · ")
                  if (daySummary.isNotBlank()) {
                    Text(
                      text = daySummary,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }

                dayTxs.forEachIndexed { idx, tx ->
                  TransactionLedgerRow(tx = tx)
                  if (idx < dayTxs.lastIndex) {
                    HorizontalDivider(
                      color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                      modifier = Modifier.padding(start = 46.dp),
                    )
                  }
                }
              }
            }
          }

          if (!showAllLedger && filteredTransactions.size > 15) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
              shape = RoundedCornerShape(11.dp),
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = MaterialTheme.colorScheme.primary,
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(11.dp))
                .clickable { showAllLedger = true },
            ) {
              Text(
                text = "展开全部 ${filteredTransactions.size} 条明细",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 8.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun MonthBarItem(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(11.dp),
    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier
      .clip(RoundedCornerShape(11.dp))
      .clickable(onClick = onClick),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium.copy(
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      ),
      textAlign = TextAlign.Center,
      maxLines = 1,
      modifier = Modifier.padding(vertical = 7.dp),
    )
  }
}

@Composable
private fun CashflowMiniStat(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = value,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun TransactionLedgerRow(tx: CardTransaction) {
  val semantic = MaterialTheme.tguSemanticColors
  val category = remember(tx.merchantName, tx.typeName) {
    CampusCardSpendingAnalyzer.classifyCategory(tx.merchantName, tx.typeName)
  }
  val (icon, tint) = when {
    tx.isIncome -> Icons.Rounded.AccountBalanceWallet to semantic.success
    category.contains("餐") -> Icons.Rounded.Restaurant to MaterialTheme.colorScheme.primary
    category.contains("超市") || category.contains("购物") -> Icons.Rounded.ShoppingBag to MaterialTheme.colorScheme.tertiary
    category.contains("水电") || category.contains("洗浴") -> Icons.Rounded.Bolt to semantic.warning
    else -> Icons.AutoMirrored.Rounded.ReceiptLong to MaterialTheme.colorScheme.secondary
  }
  val timeOnly = remember(tx.occurredAt) { extractTxTimeShort(tx.occurredAt) }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(11.dp),
        color = tint.copy(alpha = 0.14f),
        contentColor = tint,
        modifier = Modifier.size(36.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
          text = tx.merchantName.ifBlank { tx.typeName.ifBlank { "校园消费" } },
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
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
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
    Spacer(modifier = Modifier.width(8.dp))
    Text(
      text = tx.amount.formatSigned(tx.isIncome),
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = if (tx.isIncome) semantic.success else MaterialTheme.colorScheme.onSurface,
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
  TguBentoCard {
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
          Icon(
            imageVector = Icons.Rounded.CreditCard,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
        }
      }
      Text(
        text = "更多一卡通业务",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
      )
    }
    Spacer(modifier = Modifier.height(14.dp))
    val portalEntries = listOf(
      PortalAccessoryTile("卡片充值", "/campus-card/?name=cardRecharge", Icons.Rounded.AddCard),
      PortalAccessoryTile("账单查询", "/campus-card/?name=billList", Icons.AutoMirrored.Rounded.ReceiptLong),
      PortalAccessoryTile("挂失·解挂", "/campus-card/?name=cardOperation", Icons.Rounded.CreditCardOff),
      PortalAccessoryTile("修改密码", "/campus-card/?name=cardSetPwd", Icons.Rounded.Key),
      PortalAccessoryTile("我的卡包", "/campus-card/?name=campusCard", Icons.Rounded.CreditCard),
      PortalAccessoryTile("完整门户", "/plat/shouyeUser?index=1", Icons.Rounded.OpenInBrowser),
    )
    portalEntries.chunked(3).forEachIndexed { rowIdx, rowTiles ->
      if (rowIdx > 0) Spacer(modifier = Modifier.height(8.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        rowTiles.forEach { tile ->
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
              .weight(1f)
              .clip(RoundedCornerShape(16.dp))
              .clickable {
                if (tile.routePath == "/campus-card/?name=cardRecharge") {
                  onOpenAlipayCardRecharge()
                } else {
                  onOpenWebPortal(tile.label, tile.routePath)
                }
              },
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(38.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = tile.icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                  )
                }
              }
              Text(
                text = tile.label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                textAlign = TextAlign.Center,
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
