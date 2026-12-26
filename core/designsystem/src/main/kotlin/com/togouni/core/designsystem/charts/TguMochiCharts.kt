package com.togouni.core.designsystem.charts

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.Text
import ui.feice.mochi.chart.MochiBarChart
import ui.feice.mochi.chart.MochiChartDefaults
import ui.feice.mochi.chart.MochiChartPoint
import ui.feice.mochi.chart.MochiLineChart
import ui.feice.mochi.chart.MochiSectorChart
import ui.feice.mochi.theme.MochiTheme

/**
 * Unified ToGoUni bar chart backed by [MochiBarChart].
 */
@Composable
fun TguMochiBarChart(
  points: ImmutableList<MochiChartPoint>,
  modifier: Modifier = Modifier,
  color: Color = Color.Unspecified,
  valueFormatter: (Float) -> String = MochiChartDefaults.ValueFormatter,
  axisValueFormatter: (Float) -> String = valueFormatter,
  onSelectionChange: ((Int?) -> Unit)? = null,
) {
  MochiBarChart(
    points = points,
    modifier = modifier,
    color = color,
    valueFormatter = valueFormatter,
    axisValueFormatter = axisValueFormatter,
    onSelectionChange = onSelectionChange,
  )
}

/**
 * Unified ToGoUni smooth trend chart backed by [MochiLineChart].
 */
@Composable
fun TguMochiLineChart(
  points: ImmutableList<MochiChartPoint>,
  modifier: Modifier = Modifier,
  color: Color = Color.Unspecified,
  smooth: Boolean = true,
  showArea: Boolean = true,
  showPoints: Boolean = true,
  includeZero: Boolean = false,
  valueFormatter: (Float) -> String = MochiChartDefaults.ValueFormatter,
  axisValueFormatter: (Float) -> String = valueFormatter,
  onSelectionChange: ((Int?) -> Unit)? = null,
) {
  MochiLineChart(
    points = points,
    modifier = modifier,
    color = color,
    smooth = smooth,
    showArea = showArea,
    showPoints = showPoints,
    includeZero = includeZero,
    valueFormatter = valueFormatter,
    axisValueFormatter = axisValueFormatter,
    onSelectionChange = onSelectionChange,
  )
}

/**
 * Unified ToGoUni donut/sector chart backed by [MochiSectorChart].
 */
@Composable
fun TguMochiSectorChart(
  points: ImmutableList<MochiChartPoint>,
  modifier: Modifier = Modifier,
  valueFormatter: (Float) -> String = MochiChartDefaults.ValueFormatter,
  onSelectionChange: ((Int?) -> Unit)? = null,
  centerContent: (@Composable (selectedIndex: Int?) -> Unit)? = null,
) {
  MochiSectorChart(
    points = points,
    modifier = modifier,
    valueFormatter = valueFormatter,
    onSelectionChange = onSelectionChange,
    centerContent = centerContent?.let { slot -> { selected -> slot(selected) } },
  )
}

/**
 * Unified ToGoUni progress ring backed by [MochiProgressRing], replacing the legacy
 * custom-Canvas `TguProgressRing` (e.g. academic credit completion in JWXS).
 */
@Composable
fun TguMochiProgressRing(
  progress: Float?,
  modifier: Modifier = Modifier,
  size: Dp = 76.dp,
  strokeWidth: Dp = 7.dp,
  color: Color = MochiTheme.colorScheme.primary,
  centerValue: String? = null,
  centerCaption: String? = null,
) {
  MochiProgressRing(
    progress = progress,
    modifier = modifier,
    size = size,
    strokeWidth = strokeWidth,
    color = color,
    content = if (centerValue != null || centerCaption != null) {
      {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          if (centerValue != null) {
            Text(
              text = centerValue,
              style = MochiTheme.textStyles.titleSmall.copy(fontFeatureSettings = "tnum"),
              color = MochiTheme.colorScheme.onSurface,
              maxLines = 1,
            )
          }
          if (centerCaption != null) {
            Text(
              text = centerCaption,
              style = MochiTheme.textStyles.labelSmall,
              color = MochiTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
            )
          }
        }
      }
    } else {
      null
    },
  )
}
