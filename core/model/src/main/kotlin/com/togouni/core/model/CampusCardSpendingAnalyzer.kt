package com.togouni.core.model

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
data class DailySpendingPoint(
  val dayKey: String,
  val dayLabel: String,
  val expenseFen: Long,
)

@Serializable
data class SpendingCategorySlice(
  val category: String,
  val amountFen: Long,
  val ratio: Float,
)

@Serializable
data class MerchantSpendingRank(
  val merchantName: String,
  val amountFen: Long,
  val transactionCount: Int,
)

@Serializable
data class MonthSpendingComparison(
  val currentExpenseFen: Long,
  val previousExpenseFen: Long,
  val deltaFen: Long,
  val changePercent: Float?,
)

@Serializable
data class CardSpendingOverview(
  val dailyTrend: List<DailySpendingPoint> = emptyList(),
  val categories: List<SpendingCategorySlice> = emptyList(),
  val topMerchants: List<MerchantSpendingRank> = emptyList(),
  val sampleExpenseFen: Long = 0L,
  val sampleIncomeFen: Long = 0L,
  val expenseCount: Int = 0,
  val transactionCount: Int = 0,
) {
  val hasExpenseData: Boolean get() = sampleExpenseFen > 0L && expenseCount > 0
}

/**
 * Pure JVM spending aggregator for recent Synjones campus card transactions.
 * Categorizes campus merchants and builds recent daily expense trend points with zero Android deps.
 */
object CampusCardSpendingAnalyzer {
  private val ISO_DATE_REGEX = Regex("""(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})""")
  private val COMPACT_DATE_REGEX = Regex("""\b(\d{4})(\d{2})(\d{2})\b""")
  private val MONTH_DAY_REGEX = Regex("""(?<!\d)(\d{1,2})[-/.月](\d{1,2})""")

  fun analyze(
    transactions: List<CardTransaction>,
    maxDays: Int = 7,
    maxCategories: Int = 4,
  ): CardSpendingOverview {
    if (transactions.isEmpty()) return CardSpendingOverview()

    val safeMaxDays = maxDays.coerceAtLeast(1)
    val safeMaxCategories = maxCategories.coerceAtLeast(1)
    var sampleExpenseFen = 0L
    var sampleIncomeFen = 0L
    var expenseCount = 0

    val dailyExpense = linkedMapOf<String, Pair<String, Long>>()
    val categoryTotals = linkedMapOf<String, Long>()
    val merchantTotals = linkedMapOf<String, Pair<Long, Int>>()

    transactions.forEach { tx ->
      val absFen = abs(tx.amount.fen)
      if (absFen <= 0L) return@forEach
      if (tx.isIncome) {
        sampleIncomeFen += absFen
      } else {
        sampleExpenseFen += absFen
        expenseCount++

        val dayInfo = extractDayKeyAndLabel(tx.occurredAt)
        if (dayInfo != null) {
          val prev = dailyExpense[dayInfo.first]?.second ?: 0L
          dailyExpense[dayInfo.first] = dayInfo.second to (prev + absFen)
        }

        val cat = classifyCategory(tx.merchantName, tx.typeName, tx.locationName)
        categoryTotals[cat] = (categoryTotals[cat] ?: 0L) + absFen

        val merchant = tx.merchantName.trim().ifBlank { tx.typeName.trim().ifBlank { cat } }
        val prevM = merchantTotals[merchant] ?: (0L to 0)
        merchantTotals[merchant] = (prevM.first + absFen) to (prevM.second + 1)
      }
    }

    val trend = dailyExpense.entries
      .sortedBy { it.key }
      .takeLast(safeMaxDays)
      .map { (key, value) ->
        DailySpendingPoint(
          dayKey = key,
          dayLabel = value.first,
          expenseFen = value.second,
        )
      }

    val slices = if (sampleExpenseFen <= 0L || categoryTotals.isEmpty()) {
      emptyList()
    } else {
      val sorted = categoryTotals.entries.sortedByDescending { it.value }
      val merged = if (sorted.size <= safeMaxCategories) {
        sorted.map { it.key to it.value }
      } else {
        val top = sorted.take(safeMaxCategories).map { it.key to it.value }
        val restSum = sorted.drop(safeMaxCategories).sumOf { it.value }
        if (restSum > 0L) {
          val existingOtherIdx = top.indexOfFirst { it.first == "其他" }
          if (existingOtherIdx >= 0) {
            top.mapIndexed { idx, pair ->
              if (idx == existingOtherIdx) pair.first to (pair.second + restSum) else pair
            }
          } else {
            top + ("其他" to restSum)
          }
        } else {
          top
        }
      }
      merged.map { (cat, fen) ->
        SpendingCategorySlice(
          category = cat,
          amountFen = fen,
          ratio = (fen.toFloat() / sampleExpenseFen.toFloat()).coerceIn(0f, 1f),
        )
      }
    }

    val topMerchants = merchantTotals.entries
      .sortedWith(compareByDescending<Map.Entry<String, Pair<Long, Int>>> { it.value.first }.thenByDescending { it.value.second })
      .take(5)
      .map { (name, pair) ->
        MerchantSpendingRank(merchantName = name, amountFen = pair.first, transactionCount = pair.second)
      }

    return CardSpendingOverview(
      dailyTrend = trend,
      categories = slices,
      topMerchants = topMerchants,
      sampleExpenseFen = sampleExpenseFen,
      sampleIncomeFen = sampleIncomeFen,
      expenseCount = expenseCount,
      transactionCount = transactions.size,
    )
  }

  /** Extracts `yyyy-MM` key from normalized/raw Synjones timestamps for monthly filtering. */
  fun extractYearMonthKey(occurredAt: String): String? {
    val dayKey = extractDayKeyAndLabel(occurredAt)?.first ?: return null
    if (dayKey.startsWith("0000-")) return null
    return dayKey.take(7)
  }

  fun analyzeMonth(
    transactions: List<CardTransaction>,
    yearMonthKey: String,
    maxDays: Int = 31,
  ): CardSpendingOverview {
    val filtered = transactions.filter { extractYearMonthKey(it.occurredAt) == yearMonthKey }
    return analyze(filtered, maxDays = maxDays)
  }

  fun compareExpenses(currentExpenseFen: Long, previousExpenseFen: Long): MonthSpendingComparison {
    val curr = abs(currentExpenseFen)
    val prev = abs(previousExpenseFen)
    val delta = curr - prev
    val pct = if (prev > 0L) ((delta.toFloat() / prev.toFloat()) * 100f) else null
    return MonthSpendingComparison(
      currentExpenseFen = curr,
      previousExpenseFen = prev,
      deltaFen = delta,
      changePercent = pct,
    )
  }

  fun classifyCategory(merchantName: String, typeName: String, locationName: String = ""): String {
    val combined = "$merchantName $typeName $locationName".lowercase()
    return when {
      containsAny(combined, "电费", "控电", "用电", "缴电", "水电", "宿舍电") -> "宿舍电费"
      containsAny(combined, "食堂", "餐厅", "餐饮", "饭堂", "面馆", "快餐", "奶茶", "咖啡", "烘焙", "早点", "风味", "美食", "窗口", "清真", "饮食", "麻辣", "米线", "水饺") -> "校园餐饮"
      containsAny(combined, "浴", "淋浴", "澡堂", "热水", "开水", "直饮水", "饮水", "洗浴", "洗衣") -> "洗浴水务"
      containsAny(combined, "超市", "便利", "商店", "教育超市", "文具", "百货", "水果", "书店", "零售", "售货机") -> "商超零售"
      containsAny(combined, "公交", "校车", "班车", "单车", "地铁", "交通", "打印", "复印", "医疗", "医院", "校医") -> "校园服务"
      else -> "其他"
    }
  }

  internal fun extractDayKeyAndLabel(occurredAt: String): Pair<String, String>? {
    val raw = occurredAt.trim()
    if (raw.isBlank()) return null

    ISO_DATE_REGEX.find(raw)?.let { m ->
      val year = m.groupValues[1].toIntOrNull() ?: return null
      val month = m.groupValues[2].toIntOrNull() ?: return null
      val day = m.groupValues[3].toIntOrNull() ?: return null
      if (month in 1..12 && day in 1..31) {
        val key = "%04d-%02d-%02d".format(year, month, day)
        val label = "$month/$day"
        return key to label
      }
    }

    COMPACT_DATE_REGEX.find(raw)?.let { m ->
      val year = m.groupValues[1].toIntOrNull() ?: return null
      val month = m.groupValues[2].toIntOrNull() ?: return null
      val day = m.groupValues[3].toIntOrNull() ?: return null
      if (year in 2000..2099 && month in 1..12 && day in 1..31) {
        val key = "%04d-%02d-%02d".format(year, month, day)
        val label = "$month/$day"
        return key to label
      }
    }

    MONTH_DAY_REGEX.find(raw)?.let { m ->
      val month = m.groupValues[1].toIntOrNull() ?: return null
      val day = m.groupValues[2].toIntOrNull() ?: return null
      if (month in 1..12 && day in 1..31) {
        val key = "0000-%02d-%02d".format(month, day)
        val label = "$month/$day"
        return key to label
      }
    }

    return null
  }

  private fun containsAny(haystack: String, vararg needles: String): Boolean =
    needles.any { haystack.contains(it) }
}
