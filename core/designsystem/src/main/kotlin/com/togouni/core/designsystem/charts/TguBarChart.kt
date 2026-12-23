package com.togouni.core.designsystem.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier

/**
 * Pure native Compose Canvas rounded bar chart with tap selection and performance-tier animation gating.
 */
@Composable
fun TguBarChart(
  entries: List<TguBarEntry>,
  modifier: Modifier = Modifier,
  chartHeight: Dp = 132.dp,
  barColor: Color = MaterialTheme.colorScheme.primary,
  emptyText: String = "暂无统计数据",
  valueFormatter: (Float) -> String = { "%.1f".format(it) },
) {
  if (entries.isEmpty()) {
    Text(
      text = emptyText,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = modifier.padding(vertical = 12.dp),
    )
    return
  }

  val tier = LocalTguPerformanceTier.current
  val (_, maxVal) = remember(entries) {
    computeNiceAxisBounds(entries.map { it.value.coerceAtLeast(0f) }, includeZero = true)
  }
  val safeMax = maxVal.coerceAtLeast(1e-3f)
  var selectedIdx by remember(entries) { mutableIntStateOf(entries.indices.maxByOrNull { entries[it].value } ?: 0) }
  val activeIdx = selectedIdx.coerceIn(0, entries.lastIndex)
  val active = entries[activeIdx]

  val revealProgress = remember(entries, tier) {
    Animatable(if (tier == VisualPerformanceTier.LITE) 1f else 0f)
  }
  LaunchedEffect(entries, tier) {
    if (tier == VisualPerformanceTier.LITE) {
      revealProgress.snapTo(1f)
    } else {
      revealProgress.snapTo(0f)
      revealProgress.animateTo(1f, animationSpec = TguMotion.effectsSpec(tier))
    }
  }

  val baselineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)

  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      val chipAccent = active.color ?: barColor
      Surface(
        shape = RoundedCornerShape(50),
        color = chipAccent.copy(alpha = 0.14f),
        contentColor = MaterialTheme.colorScheme.onSurface,
      ) {
        Text(
          text = "${active.label} · ${active.valueText.ifBlank { valueFormatter(active.value) }}",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          color = chipAccent,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
      }
      Text(
        text = "共 ${entries.size} 项",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Spacer(modifier = Modifier.height(8.dp))

    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(chartHeight)
        .pointerInput(entries) {
          detectTapGestures { offset ->
            val slotW = size.width.toFloat() / entries.size.coerceAtLeast(1)
            val idx = (offset.x / slotW).toInt().coerceIn(0, entries.lastIndex)
            selectedIdx = idx
          }
        },
    ) {
      val padTop = 8.dp.toPx()
      val padBottom = 6.dp.toPx()
      val plotH = (size.height - padTop - padBottom).coerceAtLeast(1f)
      val slotW = size.width / entries.size.coerceAtLeast(1)
      val barW = (slotW * 0.54f).coerceIn(10.dp.toPx(), 34.dp.toPx())
      val corner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
      val progress = revealProgress.value.coerceIn(0f, 1f)

      drawLine(
        color = baselineColor,
        start = Offset(0f, padTop + plotH),
        end = Offset(size.width, padTop + plotH),
        strokeWidth = 1.dp.toPx(),
      )

      entries.forEachIndexed { idx, entry ->
        val frac = (entry.value.coerceAtLeast(0f) / safeMax).coerceIn(0f, 1f) * progress
        val h = (plotH * frac).coerceAtLeast(if (entry.value > 0f) 4.dp.toPx() else 0f)
        val left = idx * slotW + (slotW - barW) * 0.5f
        val top = padTop + plotH - h
        val base = entry.color ?: barColor
        drawRoundRect(
          color = if (idx == activeIdx) base else base.copy(alpha = 0.45f),
          topLeft = Offset(left, top),
          size = Size(barW, h),
          cornerRadius = corner,
        )
      }
    }

    Spacer(modifier = Modifier.height(4.dp))
    Row(modifier = Modifier.fillMaxWidth()) {
      entries.forEachIndexed { idx, entry ->
        Text(
          text = entry.label,
          style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = if (idx == activeIdx) FontWeight.SemiBold else FontWeight.Normal,
          ),
          color = if (idx == activeIdx) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}
