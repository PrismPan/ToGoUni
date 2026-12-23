package com.togouni.core.designsystem.charts

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier

/** Compact native Canvas circular progress ring for dashboard & academic/service metrics. */
@Composable
fun TguProgressRing(
  progress: Float,
  centerText: String,
  modifier: Modifier = Modifier,
  size: Dp = 56.dp,
  strokeWidth: Dp = 6.dp,
  progressColor: Color = MaterialTheme.colorScheme.primary,
  trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
  val tier = LocalTguPerformanceTier.current
  val clamped = progress.coerceIn(0f, 1f)
  val animatedProgress by animateFloatAsState(
    targetValue = clamped,
    animationSpec = TguMotion.effectsSpec(tier),
    label = "tgu_progress_ring",
  )
  val effectiveProgress = if (tier == VisualPerformanceTier.LITE) clamped else animatedProgress

  Box(
    modifier = modifier.size(size),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.size(size)) {
      val strokePx = strokeWidth.toPx()
      val inset = strokePx * 0.5f
      val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
      drawArc(
        color = trackColor,
        startAngle = 0f,
        sweepAngle = 360f,
        useCenter = false,
        topLeft = Offset(inset, inset),
        size = arcSize,
        style = Stroke(width = strokePx),
      )
      if (effectiveProgress > 0.005f) {
        drawArc(
          color = progressColor,
          startAngle = -90f,
          sweepAngle = 360f * effectiveProgress,
          useCenter = false,
          topLeft = Offset(inset, inset),
          size = arcSize,
          style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
      }
    }
    Text(
      text = centerText,
      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
      color = MaterialTheme.colorScheme.onSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/** Compact linear ratio bar for income-vs-expense or credit completion indicators. */
@Composable
fun TguLinearMetricBar(
  leadingLabel: String,
  trailingLabel: String,
  progress: Float,
  modifier: Modifier = Modifier,
  barHeight: Dp = 8.dp,
  fillColor: Color = MaterialTheme.colorScheme.primary,
  trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
  val tier = LocalTguPerformanceTier.current
  val clamped = progress.coerceIn(0f, 1f)
  val animatedProgress by animateFloatAsState(
    targetValue = clamped,
    animationSpec = TguMotion.effectsSpec(tier),
    label = "tgu_linear_metric_bar",
  )
  val effectiveProgress = if (tier == VisualPerformanceTier.LITE) clamped else animatedProgress

  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = leadingLabel,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = trailingLabel,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    Spacer(modifier = Modifier.height(6.dp))
    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(barHeight),
    ) {
      val radius = CornerRadius(size.height * 0.5f, size.height * 0.5f)
      drawRoundRect(
        color = trackColor,
        topLeft = Offset.Zero,
        size = size,
        cornerRadius = radius,
      )
      val fillW = size.width * effectiveProgress
      if (fillW > 1f) {
        drawRoundRect(
          color = fillColor,
          topLeft = Offset.Zero,
          size = Size(fillW, size.height),
          cornerRadius = radius,
        )
      }
    }
  }
}
