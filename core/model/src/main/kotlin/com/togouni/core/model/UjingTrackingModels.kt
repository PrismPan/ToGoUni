package com.togouni.core.model

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

@Serializable
enum class UjingTrackMode(val label: String) {
  MY_ORDER("运行追踪"),
  IDLE_WATCH("空闲盯梢");

  companion object {
    fun fromNameOrDefault(raw: String): UjingTrackMode =
      entries.firstOrNull { it.name == raw } ?: MY_ORDER
  }
}

@Serializable
enum class UjingWashPhase(val label: String) {
  WASHING("洗涤中"),
  RINSING("漂洗中"),
  SPINNING("脱水中"),
  DRYING("烘干/吹风中"),
  COMPLETED("已结束 · 请取衣"),
}

@Serializable
data class UjingPhaseProgress(
  val phase: UjingWashPhase,
  val progressFraction: Float,
  val remainingSeconds: Long,
  val remainingMinutes: Int,
)

@Serializable
data class TrackedUjingMachine(
  val deviceId: String,
  val qrCode: String = "",
  val label: String,
  val storeId: String = "",
  val storeName: String = "",
  val serviceCategory: UjingServiceCategory = UjingServiceCategory.WASHER,
  val trackMode: UjingTrackMode = UjingTrackMode.MY_ORDER,
  val orderId: String = "",
  val modeName: String = "",
  val startedAtEpochMs: Long = 0L,
  val expectedEndEpochMs: Long = 0L,
  val lastStatusText: String = "",
  val lastCheckedAtEpochMs: Long = 0L,
  val notifiedPreEnd: Boolean = false,
  val notifiedDone: Boolean = false,
  val active: Boolean = true,
) {
  fun resolvePhaseAndProgress(nowEpochMs: Long): UjingPhaseProgress {
    val totalMs = (expectedEndEpochMs - startedAtEpochMs).coerceAtLeast(60_000L)
    val remainMs = (expectedEndEpochMs - nowEpochMs).coerceAtLeast(0L)
    val progress = (1f - remainMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    val remainSec = (remainMs + 999L) / 1000L
    val remainMin = if (remainMs <= 0L) 0 else ((remainMs + 59_999L) / 60_000L).toInt()
    val phase = when {
      remainMs <= 0L -> UjingWashPhase.COMPLETED
      serviceCategory == UjingServiceCategory.DRYER || modeName.contains("烘") -> UjingWashPhase.DRYING
      progress < 0.55f -> UjingWashPhase.WASHING
      progress < 0.85f -> UjingWashPhase.RINSING
      else -> UjingWashPhase.SPINNING
    }
    return UjingPhaseProgress(
      phase = phase,
      progressFraction = progress,
      remainingSeconds = remainSec,
      remainingMinutes = remainMin,
    )
  }
}

@Serializable
data class UjingBillHistoryItem(
  val orderId: String,
  val category: UjingServiceCategory,
  val storeName: String = "",
  val deviceNo: String = "",
  val amountFen: Long = 0L,
  val occurredAtEpochMs: Long = 0L,
  val occurredAtText: String = "",
  val statusText: String = "",
  val extraMeta: String = "",
)

@Serializable
data class UjingMonthlySpendPoint(
  val monthKey: String,
  val monthLabel: String,
  val amountFen: Long,
  val orderCount: Int,
)

@Serializable
data class UjingCategorySpendSlice(
  val category: UjingServiceCategory,
  val amountFen: Long,
  val orderCount: Int,
  val ratio: Float,
)

@Serializable
data class UjingTimeBucketStat(
  val label: String,
  val count: Int,
)

@Serializable
data class UjingMachineUsageRank(
  val machineLabel: String,
  val count: Int,
  val amountFen: Long,
)

@Serializable
data class UjingSpendingAnalytics(
  val totalSpendFen: Long = 0L,
  val totalOrders: Int = 0,
  val monthlyTrend: List<UjingMonthlySpendPoint> = emptyList(),
  val categorySlices: List<UjingCategorySpendSlice> = emptyList(),
  val timeBuckets: List<UjingTimeBucketStat> = emptyList(),
  val topMachines: List<UjingMachineUsageRank> = emptyList(),
) {
  val hasData: Boolean get() = totalOrders > 0
}

/**
 * Pure JVM Ujing long-term bill archive analytics (monthly trend, 4-category breakdown,
 * time-of-day distribution, and top machines).
 */
object UjingSpendingAnalyzer {
  private val CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

  fun analyze(
    bills: List<UjingBillHistoryItem>,
    maxMonths: Int = 6,
    maxTopMachines: Int = 5,
  ): UjingSpendingAnalytics {
    if (bills.isEmpty()) return UjingSpendingAnalytics()

    var totalFen = 0L
    val byMonth = linkedMapOf<String, Pair<Long, Int>>()
    val byCategory = linkedMapOf<UjingServiceCategory, Pair<Long, Int>>()
    var morning = 0
    var afternoon = 0
    var evening = 0
    var lateNight = 0
    val byMachine = linkedMapOf<String, Pair<Int, Long>>()

    bills.forEach { bill ->
      val fen = abs(bill.amountFen)
      totalFen += fen

      val catPrev = byCategory[bill.category] ?: (0L to 0)
      byCategory[bill.category] = (catPrev.first + fen) to (catPrev.second + 1)

      if (bill.occurredAtEpochMs > 0L) {
        val zdt = Instant.ofEpochMilli(bill.occurredAtEpochMs).atZone(CHINA_ZONE)
        val mKey = "%04d-%02d".format(zdt.year, zdt.monthValue)
        val prev = byMonth[mKey] ?: (0L to 0)
        byMonth[mKey] = (prev.first + fen) to (prev.second + 1)

        when (zdt.hour) {
          in 6..11 -> morning++
          in 12..17 -> afternoon++
          in 18..22 -> evening++
          else -> lateNight++
        }
      }

      val machineName = listOf(bill.storeName, bill.deviceNo)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { bill.category.label }
      val mPrev = byMachine[machineName] ?: (0 to 0L)
      byMachine[machineName] = (mPrev.first + 1) to (mPrev.second + fen)
    }

    val monthly = byMonth.entries
      .sortedBy { it.key }
      .takeLast(maxMonths.coerceAtLeast(1))
      .map { (key, pair) ->
        val monthNum = key.substringAfter('-').toIntOrNull() ?: 0
        UjingMonthlySpendPoint(
          monthKey = key,
          monthLabel = if (monthNum > 0) "${monthNum}月" else key,
          amountFen = pair.first,
          orderCount = pair.second,
        )
      }

    val denom = if (totalFen > 0L) totalFen.toFloat() else bills.size.toFloat()
    val slices = byCategory.entries
      .sortedByDescending { if (totalFen > 0L) it.value.first else it.value.second.toLong() }
      .map { (cat, pair) ->
        val numer = if (totalFen > 0L) pair.first.toFloat() else pair.second.toFloat()
        UjingCategorySpendSlice(
          category = cat,
          amountFen = pair.first,
          orderCount = pair.second,
          ratio = (numer / denom).coerceIn(0f, 1f),
        )
      }

    val buckets = listOf(
      UjingTimeBucketStat("上午", morning),
      UjingTimeBucketStat("下午", afternoon),
      UjingTimeBucketStat("晚间", evening),
      UjingTimeBucketStat("深夜", lateNight),
    )

    val topMachines = byMachine.entries
      .sortedWith(compareByDescending<Map.Entry<String, Pair<Int, Long>>> { it.value.first }.thenByDescending { it.value.second })
      .take(maxTopMachines.coerceAtLeast(1))
      .map { (name, pair) ->
        UjingMachineUsageRank(machineLabel = name, count = pair.first, amountFen = pair.second)
      }

    return UjingSpendingAnalytics(
      totalSpendFen = totalFen,
      totalOrders = bills.size,
      monthlyTrend = monthly,
      categorySlices = slices,
      timeBuckets = buckets,
      topMachines = topMachines,
    )
  }
}
