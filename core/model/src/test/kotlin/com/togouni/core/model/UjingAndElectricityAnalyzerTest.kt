package com.togouni.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime
import java.time.ZoneId

class UjingAndElectricityAnalyzerTest {

  @Test
  fun ujingSpendingAnalyzer_groupsAcrossYearsCategoriesAndTimeBuckets() {
    val zone = ZoneId.of("Asia/Shanghai")
    val t1 = ZonedDateTime.of(2025, 12, 28, 20, 15, 0, 0, zone).toInstant().toEpochMilli()
    val t2 = ZonedDateTime.of(2026, 1, 5, 9, 30, 0, 0, zone).toInstant().toEpochMilli()
    val t3 = ZonedDateTime.of(2026, 1, 8, 23, 45, 0, 0, zone).toInstant().toEpochMilli()

    val bills = listOf(
      UjingBillHistoryItem("o1", UjingServiceCategory.WASHER, "东苑1楼", "03号", 400L, t1),
      UjingBillHistoryItem("o2", UjingServiceCategory.DRYER, "东苑1楼", "左机", 40L, t2),
      UjingBillHistoryItem("o3", UjingServiceCategory.WASHER, "东苑1楼", "03号", 400L, t3),
    )

    val analytics = UjingSpendingAnalyzer.analyze(bills)
    assertEquals(840L, analytics.totalSpendFen)
    assertEquals(2, analytics.monthlyTrend.size)
    assertEquals("2025-12", analytics.monthlyTrend[0].monthKey)
    assertEquals("2026-01", analytics.monthlyTrend[1].monthKey)
    assertEquals("东苑1楼 · 03号", analytics.topMachines.first().machineLabel)
    assertEquals(2, analytics.topMachines.first().count)
    assertEquals(1, analytics.timeBuckets.first { it.label == "上午" }.count)
    assertEquals(1, analytics.timeBuckets.first { it.label == "晚间" }.count)
    assertEquals(1, analytics.timeBuckets.first { it.label == "深夜" }.count)
  }

  @Test
  fun electricityUsageAnalyzer_ignoresRechargeJumpsAndEstimatesRemainingDays() {
    val snapshots = listOf(
      ElectricityDailySnapshot("roomA", "2026-12-01", "东苑3-201", 20.0),
      ElectricityDailySnapshot("roomA", "2026-12-02", "东苑3-201", 16.0), // -4 kWh
      ElectricityDailySnapshot("roomA", "2026-12-03", "东苑3-201", 66.0), // +50 recharge -> ignored
      ElectricityDailySnapshot("roomA", "2026-12-05", "东苑3-201", 58.0), // -8 kWh over 2 days = 4/day
    )
    val analysis = ElectricityUsageAnalyzer.analyze(snapshots, windowDays = 14)
    assertTrue(analysis.hasTrendData)
    assertEquals(4.0, analysis.avgDailyConsumptionKwh ?: 0.0, 0.01)
    assertEquals(15, analysis.estimatedRemainingDays) // 58 / 4 = 14.5 -> 15

    // Single snapshot cannot estimate days
    val single = ElectricityUsageAnalyzer.analyze(listOf(snapshots.first()))
    assertNull(single.estimatedRemainingDays)
  }

  @Test
  fun campusCardSpendingAnalyzer_extractsTopMerchantsAndMonthComparison() {
    val txs = listOf(
      CardTransaction("1", "o1", MoneyFen(1500), false, "消费", "东苑一食堂", "", MoneyFen(5000), "2026-12-02 12:00:00"),
      CardTransaction("2", "o2", MoneyFen(1800), false, "消费", "东苑一食堂", "", MoneyFen(3200), "2026-12-03 18:00:00"),
      CardTransaction("3", "o3", MoneyFen(900), false, "消费", "教育超市", "", MoneyFen(2300), "2026-11-28 09:00:00"),
    )
    val dec = CampusCardSpendingAnalyzer.analyzeMonth(txs, "2026-12")
    assertEquals(3300L, dec.sampleExpenseFen)
    assertEquals("东苑一食堂", dec.topMerchants.first().merchantName)
    assertEquals(2, dec.topMerchants.first().transactionCount)

    val cmp = CampusCardSpendingAnalyzer.compareExpenses(currentExpenseFen = 3300L, previousExpenseFen = 3000L)
    assertEquals(300L, cmp.deltaFen)
    assertEquals(10f, cmp.changePercent ?: 0f, 0.1f)
  }
}
