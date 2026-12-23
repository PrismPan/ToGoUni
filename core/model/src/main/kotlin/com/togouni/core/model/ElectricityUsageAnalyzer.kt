package com.togouni.core.model

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private val ELECTRICITY_FIRST_NUMBER_REGEX = Regex("""-?\d+(?:\.\d+)?""")

/** Shared pure numeric extraction for dorm electricity readings (reused by analyzer & notification alerts). */
fun extractElectricityNumericKwh(raw: String?): Double? {
  if (raw.isNullOrBlank()) return null
  val cleaned = stripCampusName(raw)
  return ELECTRICITY_FIRST_NUMBER_REGEX.find(cleaned)?.value?.toDoubleOrNull()
}

/** Deterministic sanitized room key derived from selected room parameters (no studentId/account). */
fun buildElectricityRoomKey(selectedParams: Map<String, String>, fallbackLabel: String): String {
  val paramPart = selectedParams.entries
    .filter { it.value.isNotBlank() }
    .sortedBy { it.key }
    .joinToString("|") { "${it.key.trim()}=${it.value.trim()}" }
  if (paramPart.isNotBlank()) return paramPart
  return stripCampusName(fallbackLabel).ifBlank { "default_room" }
}

@Serializable
data class ElectricityDailySnapshot(
  val roomKey: String,
  val dayKey: String, // yyyy-MM-dd (Asia/Shanghai)
  val roomLabel: String = "",
  val remainingKwh: Double,
  val rawSummary: String = "",
  val recordedAtEpochMs: Long = 0L,
)

@Serializable
data class ElectricityUsageAnalysis(
  val points: List<ElectricityDailySnapshot> = emptyList(),
  val latestKwh: Double? = null,
  val avgDailyConsumptionKwh: Double? = null,
  val estimatedRemainingDays: Int? = null,
  val observedConsumptionDays: Int = 0,
) {
  val hasTrendData: Boolean get() = points.size >= 2
}

/**
 * Pure JVM dorm electricity snapshot analyzer.
 * Ignores positive recharge jumps when estimating average daily kWh burn & remaining days.
 */
object ElectricityUsageAnalyzer {
  fun analyze(
    snapshots: List<ElectricityDailySnapshot>,
    windowDays: Int = 14,
  ): ElectricityUsageAnalysis {
    if (snapshots.isEmpty()) return ElectricityUsageAnalysis()
    val ordered = snapshots
      .filter { it.dayKey.isNotBlank() && it.remainingKwh.isFinite() }
      .sortedBy { it.dayKey }
      .takeLast(windowDays.coerceAtLeast(2))
    if (ordered.isEmpty()) return ElectricityUsageAnalysis()

    val latest = ordered.last().remainingKwh
    var totalBurnKwh = 0.0
    var totalBurnDays = 0L

    for (idx in 1 until ordered.size) {
      val prev = ordered[idx - 1]
      val curr = ordered[idx]
      val prevDate = runCatching { LocalDate.parse(prev.dayKey) }.getOrNull() ?: continue
      val currDate = runCatching { LocalDate.parse(curr.dayKey) }.getOrNull() ?: continue
      val daySpan = ChronoUnit.DAYS.between(prevDate, currDate)
      if (daySpan <= 0L) continue
      val delta = prev.remainingKwh - curr.remainingKwh
      // Ignore recharge spikes (delta <= 0) so topping up doesn't skew burn rate.
      if (delta > 0.0) {
        totalBurnKwh += delta
        totalBurnDays += daySpan
      }
    }

    val avgDaily = if (totalBurnDays > 0L && totalBurnKwh > 0.0) {
      totalBurnKwh / totalBurnDays.toDouble()
    } else {
      null
    }
    val estDays = if (avgDaily != null && avgDaily > 0.05 && latest >= 0.0) {
      (latest / avgDaily).roundToInt().coerceIn(0, 999)
    } else {
      null
    }

    return ElectricityUsageAnalysis(
      points = ordered,
      latestKwh = latest,
      avgDailyConsumptionKwh = avgDaily,
      estimatedRemainingDays = estDays,
      observedConsumptionDays = totalBurnDays.toInt(),
    )
  }
}
