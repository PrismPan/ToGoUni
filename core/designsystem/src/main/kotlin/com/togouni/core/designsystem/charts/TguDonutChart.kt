package com.togouni.core.designsystem.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import kotlin.math.roundToInt

/**
 * Pure native Compose Canvas donut breakdown chart with central metric display
 * and interactive legend rows.
 */
@Composable
fun TguDonutChart(
  slices: List<TguDonutSlice>,
  centerTitle: String,
  centerValue: String,
  modifier: Modifier = Modifier,
  diameter: Dp = 112.dp,
  strokeWidth: Dp = 14.dp,
  emptyText: String = "暂无分类数据",
) {
  val validSlices = remember(slices) { slices.filter { it.value.isFinite() && it.value > 0f } }
  if (validSlices.isEmpty()) {
    Text(
      text = emptyText,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = modifier.padding(vertical = 8.dp),
    )
    return
  }

  val tier = LocalTguPerformanceTier.current
  val total = remember(validSlices) { validSlices.sumOf { it.value.toDouble() }.toFloat().coerceAtLeast(1e-3f) }
  var selectedIdx by remember(validSlices) { mutableIntStateOf(-1) }
  val activeSlice = validSlices.getOrNull(selectedIdx)

  val sweepProgress = remember(validSlices, tier) {
    Animatable(if (tier == VisualPerformanceTier.LITE) 1f else 0f)
  }
  LaunchedEffect(validSlices, tier) {
    if (tier == VisualPerformanceTier.LITE) {
      sweepProgress.snapTo(1f)
    } else {
      sweepProgress.snapTo(0f)
      sweepProgress.animateTo(1f, animationSpec = TguMotion.effectsSpec(tier))
    }
  }

  val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

  Row(
    modifier = modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Box(
      modifier = Modifier.size(diameter),
      contentAlignment = Alignment.Center,
    ) {
      Canvas(modifier = Modifier.size(diameter)) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx * 0.5f + 2.dp.toPx()
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        val topLeft = Offset(inset, inset)

        drawArc(
          color = trackColor,
          startAngle = 0f,
          sweepAngle = 360f,
          useCenter = false,
          topLeft = topLeft,
          size = arcSize,
          style = Stroke(width = strokePx),
        )

        val gapDeg = if (validSlices.size > 1) 3.5f else 0f
        val progress = sweepProgress.value.coerceIn(0f, 1f)
        var startAngle = -90f
        validSlices.forEachIndexed { idx, slice ->
          val fullSweep = (slice.value / total) * 360f
          val drawSweep = ((fullSweep - gapDeg).coerceAtLeast(1.5f)) * progress
          val isHighlighted = selectedIdx < 0 || selectedIdx == idx
          drawArc(
            color = if (isHighlighted) slice.color else slice.color.copy(alpha = 0.28f),
            startAngle = startAngle,
            sweepAngle = drawSweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(
              width = if (selectedIdx == idx) strokePx + 2.dp.toPx() else strokePx,
              cap = StrokeCap.Round,
            ),
          )
          startAngle += fullSweep
        }
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 10.dp),
      ) {
        Text(
          text = activeSlice?.label ?: centerTitle,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = activeSlice?.valueText?.ifBlank { centerValue } ?: centerValue,
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      validSlices.forEachIndexed { idx, slice ->
        val pct = ((slice.value / total) * 100f).roundToInt().coerceIn(0, 100)
        val isSel = selectedIdx == idx
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
              if (isSel) slice.color.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
            )
            .clickable { selectedIdx = if (isSel) -1 else idx }
            .padding(horizontal = 6.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(slice.color),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = slice.label,
              style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
              ),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = if (slice.valueText.isNotBlank()) "${slice.valueText} ($pct%)" else "$pct%",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
      }
    }
  }
}
