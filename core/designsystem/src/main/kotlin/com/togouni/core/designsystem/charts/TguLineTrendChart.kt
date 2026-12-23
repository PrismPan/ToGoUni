package com.togouni.core.designsystem.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import kotlin.math.abs

/**
 * Pure native Compose Canvas smooth trend line & area chart with touch scrubbing,
 * M3 dynamic theming, performance-tier animation gating, and LazyColumn/Pager gesture arbitration.
 */
@Composable
fun TguLineTrendChart(
  points: List<TguChartPoint>,
  modifier: Modifier = Modifier,
  chartHeight: Dp = 136.dp,
  lineColor: Color = MaterialTheme.colorScheme.primary,
  includeZero: Boolean = true,
  emptyText: String = "暂无趋势数据",
  valueFormatter: (Float) -> String = { "%.1f".format(it) },
) {
  if (points.isEmpty()) {
    Text(
      text = emptyText,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = modifier.padding(vertical = 12.dp),
    )
    return
  }

  val tier = LocalTguPerformanceTier.current
  val (minVal, maxVal) = remember(points, includeZero) {
    computeNiceAxisBounds(points.map { it.value }, includeZero = includeZero)
  }
  val range = (maxVal - minVal).coerceAtLeast(1e-3f)
  var selectedIdx by remember(points) { mutableIntStateOf(points.lastIndex) }
  val activeIdx = selectedIdx.coerceIn(0, points.lastIndex)
  val activePoint = points[activeIdx]

  val revealProgress = remember(points, tier) {
    Animatable(if (tier == VisualPerformanceTier.LITE) 1f else 0f)
  }
  LaunchedEffect(points, tier) {
    if (tier == VisualPerformanceTier.LITE) {
      revealProgress.snapTo(1f)
    } else {
      revealProgress.snapTo(0f)
      revealProgress.animateTo(1f, animationSpec = TguMotion.effectsSpec(tier))
    }
  }

  val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
  val dotBgColor = MaterialTheme.colorScheme.surfaceContainerLow

  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        shape = RoundedCornerShape(50),
        color = lineColor.copy(alpha = 0.14f),
        contentColor = MaterialTheme.colorScheme.onSurface,
      ) {
        Text(
          text = "${activePoint.label} · ${activePoint.valueText.ifBlank { valueFormatter(activePoint.value) }}",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          color = lineColor,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
      }
      Text(
        text = "峰值 ${valueFormatter(points.maxOf { it.value })}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Spacer(modifier = Modifier.height(8.dp))

    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(chartHeight)
        .pointerInput(points) {
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val padH = 12.dp.toPx()
            val plotW = (size.width - padH * 2f).coerceAtLeast(1f)
            val downIdx = resolveChartTouchIndex(down.position.x, padH, plotW, points.size)
            if (downIdx in points.indices) {
              selectedIdx = downIdx
            }
            var draggingHorizontally = false
            while (true) {
              val event = awaitPointerEvent()
              val change = event.changes.firstOrNull() ?: break
              if (!change.pressed) break
              val delta = change.positionChange()
              if (!draggingHorizontally && (abs(delta.x) > 4f || abs(delta.y) > 4f)) {
                if (shouldChartClaimHorizontalDrag(delta.x, delta.y, selectedIdx, points.size)) {
                  draggingHorizontally = true
                } else {
                  break
                }
              }
              if (draggingHorizontally) {
                if (!shouldChartClaimHorizontalDrag(delta.x, delta.y, selectedIdx, points.size)) {
                  break
                }
                change.consume()
                val idx = resolveChartTouchIndex(change.position.x, padH, plotW, points.size)
                if (idx in points.indices) {
                  selectedIdx = idx
                }
              }
            }
          }
        },
    ) {
      val padH = 12.dp.toPx()
      val padTop = 10.dp.toPx()
      val padBottom = 10.dp.toPx()
      val plotW = (size.width - padH * 2f).coerceAtLeast(1f)
      val plotH = (size.height - padTop - padBottom).coerceAtLeast(1f)

      // 3 subtle horizontal reference lines
      val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
      for (i in 0..2) {
        val y = padTop + plotH * (i / 2f)
        drawLine(
          color = gridColor,
          start = Offset(padH, y),
          end = Offset(size.width - padH, y),
          strokeWidth = 1.dp.toPx(),
          pathEffect = if (i == 2) null else dashEffect,
        )
      }

      val progress = revealProgress.value.coerceIn(0f, 1f)
      val coords = points.mapIndexed { idx, pt ->
        val x = if (points.size == 1) {
          padH + plotW * 0.5f
        } else {
          padH + plotW * (idx.toFloat() / (points.size - 1).toFloat())
        }
        val normY = ((pt.value - minVal) / range).coerceIn(0f, 1f) * progress
        val y = padTop + plotH * (1f - normY)
        Offset(x, y)
      }

      if (coords.size >= 2) {
        val linePath = Path().apply {
          moveTo(coords.first().x, coords.first().y)
          for (i in 0 until coords.lastIndex) {
            val p0 = coords[i]
            val p1 = coords[i + 1]
            val ctrlX = (p0.x + p1.x) * 0.5f
            cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
          }
        }
        val areaPath = Path().apply {
          addPath(linePath)
          lineTo(coords.last().x, padTop + plotH)
          lineTo(coords.first().x, padTop + plotH)
          close()
        }
        drawPath(
          path = areaPath,
          brush = Brush.verticalGradient(
            colors = listOf(
              lineColor.copy(alpha = 0.24f),
              lineColor.copy(alpha = 0.02f),
            ),
            startY = padTop,
            endY = padTop + plotH,
          ),
        )
        drawPath(
          path = linePath,
          color = lineColor,
          style = Stroke(
            width = 2.6.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
          ),
        )
      }

      // Vertical highlight guide for active point
      val selectedCoord = coords[activeIdx]
      drawLine(
        color = lineColor.copy(alpha = 0.35f),
        start = Offset(selectedCoord.x, padTop),
        end = Offset(selectedCoord.x, padTop + plotH),
        strokeWidth = 1.2.dp.toPx(),
        pathEffect = dashEffect,
      )

      coords.forEachIndexed { idx, offset ->
        val isSel = idx == activeIdx
        val radius = if (isSel) 5.5.dp.toPx() else 3.dp.toPx()
        drawCircle(
          color = dotBgColor,
          radius = radius + 2.dp.toPx(),
          center = offset,
        )
        drawCircle(
          color = if (isSel) lineColor else lineColor.copy(alpha = 0.72f),
          radius = radius,
          center = offset,
        )
      }
    }

    // Compact X-axis labels (first / middle / last to prevent overlap)
    Spacer(modifier = Modifier.height(4.dp))
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      if (points.size == 1) {
        Text(
          text = points.first().label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Text(
          text = points.first().label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (points.size >= 3) {
          Text(
            text = points[points.size / 2].label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Text(
          text = points.last().label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
