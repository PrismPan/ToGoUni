package com.togouni.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusCardSpendingAnalyzerTest {

  private fun tx(
    id: String,
    fen: Long,
    isIncome: Boolean = false,
    merchant: String = "一食堂风味窗口",
    type: String = "消费",
    at: String = "2026-12-10 12:10:00",
  ) = CardTransaction(
    id = id,
    orderId = id,
    amount = MoneyFen(fen),
    isIncome = isIncome,
    typeName = type,
    merchantName = merchant,
    locationName = "",
    balanceAfter = MoneyFen(5000),
    occurredAt = at,
  )

  @Test
  fun analyze_emptyAndIncomeOnly_returnSafeEmptyOverview() {
    val empty = CampusCardSpendingAnalyzer.analyze(emptyList())
    assertFalse(empty.hasExpenseData)
    assertTrue(empty.dailyTrend.isEmpty())
    assertTrue(empty.categories.isEmpty())

    val incomeOnly = CampusCardSpendingAnalyzer.analyze(
      listOf(tx("1", 10000, isIncome = true, merchant = "支付宝充值")),
    )
    assertFalse(incomeOnly.hasExpenseData)
    assertEquals(10000L, incomeOnly.sampleIncomeFen)
    assertEquals(0L, incomeOnly.sampleExpenseFen)
    assertTrue(incomeOnly.dailyTrend.isEmpty())
    assertTrue(incomeOnly.categories.isEmpty())
  }

  @Test
  fun analyze_aggregatesDailyTrendAndCategoriesWithTopMerge() {
    val list = listOf(
      tx("1", 1500, merchant = "东苑食堂", at = "2026-12-08 11:30"),
      tx("2", 1200, merchant = "清真餐厅", at = "2026-12-08 18:10"),
      tx("3", 5000, merchant = "宿舍控电缴费", at = "2026-12-09 09:00"),
      tx("4", 800, merchant = "教育超市", at = "2026-12-10 15:20"),
      tx("5", 600, merchant = "西苑澡堂淋浴", at = "2026-12-10 21:00"),
      tx("6", 300, merchant = "校园打印店", at = "2026-12-10 14:00"),
      tx("7", 200, merchant = "未知终端A", at = "bad-date"),
      tx("8", 20000, isIncome = true, merchant = "支付宝充值", at = "2026-12-10 08:00"),
    )

    val result = CampusCardSpendingAnalyzer.analyze(list, maxDays = 7, maxCategories = 4)
    assertTrue(result.hasExpenseData)
    assertEquals(9600L, result.sampleExpenseFen)
    assertEquals(20000L, result.sampleIncomeFen)
    assertEquals(7, result.expenseCount)
    assertEquals(8, result.transactionCount)

    // 3 valid days sorted chronologically; malformed date is safely skipped for daily trend
    assertEquals(3, result.dailyTrend.size)
    assertEquals("12/8", result.dailyTrend[0].dayLabel)
    assertEquals(2700L, result.dailyTrend[0].expenseFen)
    assertEquals("12/9", result.dailyTrend[1].dayLabel)
    assertEquals(5000L, result.dailyTrend[1].expenseFen)
    assertEquals("12/10", result.dailyTrend[2].dayLabel)
    assertEquals(1700L, result.dailyTrend[2].expenseFen)

    // 6 distinct categories -> top 4 + merged "其他"
    assertEquals(5, result.categories.size)
    assertEquals("宿舍电费", result.categories[0].category)
    assertEquals(5000L, result.categories[0].amountFen)
    assertEquals("校园餐饮", result.categories[1].category)
    assertEquals(2700L, result.categories[1].amountFen)
    assertEquals("其他", result.categories.last().category)
    assertEquals(500L, result.categories.last().amountFen)
    assertEquals(1.0f, result.categories.sumOf { it.ratio.toDouble() }.toFloat(), 0.01f)
  }

  @Test
  fun analyze_handlesSingleDayAndCompactDates() {
    val result = CampusCardSpendingAnalyzer.analyze(
      listOf(
        tx("1", 950, merchant = "二食堂早点", at = "20261211 07:45"),
        tx("2", 1050, merchant = "二食堂午餐", at = "2026/12/11 12:15"),
      ),
    )
    assertEquals(1, result.dailyTrend.size)
    assertEquals("12/11", result.dailyTrend.first().dayLabel)
    assertEquals(2000L, result.dailyTrend.first().expenseFen)
    assertEquals(1, result.categories.size)
    assertEquals("校园餐饮", result.categories.first().category)
  }
}
