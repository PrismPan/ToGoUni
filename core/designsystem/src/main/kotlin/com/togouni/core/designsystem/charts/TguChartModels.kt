package com.togouni.core.designsystem.charts

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

@Immutable
data class TguChartPoint(
  val label: String,
  val value: Float,
  val valueText: String = "",
)

@Immutable
data class TguBarEntry(
  val label: String,
  val value: Float,
  val valueText: String = "",
  val color: Color? = null,
)

@Immutable
data class TguDonutSlice(
  val label: String,
  val value: Float,
  val valueText: String = "",
  val color: Color,
)

/**
 * Computes clean non-degenerate `(min, max)` axis bounds for charts.
 * Guarantees `max > min` even for empty, constant, zero-only, or non-finite inputs.
 */
fun computeNiceAxisBounds(
  values: List<Float>,
  includeZero: Boolean = true,
): Pair<Float, Float> {
  val finite = values.filter { it.isFinite() }
  if (finite.isEmpty()) return 0f to 10f
  var minV = finite.min()
  var maxV = finite.max()
  if (includeZero) {
    minV = minOf(minV, 0f)
    maxV = maxOf(maxV, 0f)
  }
  if (abs(maxV - minV) < 1e-4f) {
    val pad = if (abs(maxV) < 1f) 1f else abs(maxV) * 0.25f
    val lower = if (includeZero && minV >= 0f) 0f else minV - pad
    val upper = maxV + pad
    return lower to if (upper <= lower) lower + 1f else upper
  }
  val span = maxV - minV
  val magnitude = 10.0.pow(floor(log10(span.toDouble()))).toFloat().coerceAtLeast(1e-3f)
  val niceStep = when {
    span / magnitude <= 1.5f -> magnitude * 0.25f
    span / magnitude <= 3f -> magnitude * 0.5f
    span / magnitude <= 7f -> magnitude
    else -> magnitude * 2f
  }
  val niceMin = if (includeZero && minV >= 0f) 0f else floor(minV / niceStep) * niceStep
  val niceMax = (ceil(maxV / niceStep) * niceStep).let { if (it <= niceMin) niceMin + niceStep else it }
  return niceMin to niceMax
}

/** Maps a horizontal touch X coordinate inside `[plotLeft, plotLeft + plotWidth]` to `[0, count - 1]`. */
fun resolveChartTouchIndex(
  touchX: Float,
  plotLeft: Float,
  plotWidth: Float,
  count: Int,
): Int {
  if (count <= 0 || !touchX.isFinite() || plotWidth <= 0f) return -1
  if (count == 1) return 0
  val fraction = ((touchX - plotLeft) / plotWidth).coerceIn(0f, 1f)
  return (fraction * (count - 1)).roundToInt().coerceIn(0, count - 1)
}

/**
 * Pure edge-arbitration gate between chart horizontal scrubbing and parent [HorizontalPager] / [LazyColumn]:
 * - Never claims vertical drags (`abs(dragDy) >= abs(dragDx)`).
 * - Releases horizontal drags at the chart's left/right boundary so outer `HorizontalPager` can swipe seamlessly.
 */
fun shouldChartClaimHorizontalDrag(
  dragDx: Float,
  dragDy: Float,
  selectedIndex: Int,
  itemCount: Int,
): Boolean {
  if (itemCount <= 1) return false
  if (abs(dragDx) <= abs(dragDy)) return false
  if (selectedIndex <= 0 && dragDx > 0f) return false
  if (selectedIndex >= itemCount - 1 && dragDx < 0f) return false
  return true
}
