package com.togouni.app.timetable

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.model.TiangongFreeClassroomZone
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import com.togouni.core.designsystem.components.TguMochiListCard
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

internal data class PeriodBlock(
  val label: String,
  val startPeriod: Int,
  val endPeriod: Int,
  val defaultStartTime: String,
)

internal val PERIOD_BLOCKS = listOf(
  PeriodBlock("1–2 节", 1, 2, "08:20"),
  PeriodBlock("3–4 节", 3, 4, "10:15"),
  PeriodBlock("5–6 节", 5, 6, "14:00"),
  PeriodBlock("7–8 节", 7, 8, "15:55"),
  PeriodBlock("9–10 节", 9, 10, "18:30"),
)

internal fun periodBlockIndexForPeriod(period: Int): Int = when {
  period <= 2 -> 0
  period <= 4 -> 1
  period <= 6 -> 2
  period <= 8 -> 3
  else -> 4
}

/**
 * Pure Mochi 4-zone segmented control (`第一公教 | 第二公教 | 北区 | 其他`).
 */
@Composable
internal fun AnimatedZoneSegmentedBar(
  selectedZone: TiangongFreeClassroomZone,
  defaultZone: TiangongFreeClassroomZone,
  enabled: Boolean,
  onSelectZone: (TiangongFreeClassroomZone) -> Unit,
  modifier: Modifier = Modifier,
) {
  val zones = TiangongFreeClassroomZone.entries
  val selectedIdx = zones.indexOf(selectedZone).coerceAtLeast(0)
  val labels = remember(defaultZone) {
    zones.map { it.label }.toImmutableList()
  }

  MochiSegmentedControl(
    selectedIndex = selectedIdx,
    onSelect = { idx ->
      zones.getOrNull(idx)?.let(onSelectZone)
    },
    items = labels,
    enabled = enabled,
    modifier = modifier.fillMaxWidth(),
  )
}

@Composable
internal fun DefaultZoneBadgePill(
  isDefault: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  MochiChip(
    label = if (isDefault) "默认区域" else "设为默认",
    selected = isDefault,
    enabled = enabled && !isDefault,
    onClick = onClick,
    modifier = modifier,
  )
}

/**
 * Today-aligned period range selector (supports single block or multi-block continuous range like 5–8 节).
 */
@Composable
internal fun TodayPeriodQuickStrip(
  startBlockIdx: Int,
  endBlockIdx: Int,
  currentPeriod: Int,
  bellStartByPeriod: Map<Int, String>,
  loading: Boolean,
  onSelectBlock: (Int) -> Unit,
  onResetToNow: () -> Unit,
  onQueryRange: () -> Unit,
) {
  val rangeStart = PERIOD_BLOCKS[startBlockIdx.coerceIn(0, PERIOD_BLOCKS.lastIndex)].startPeriod
  val rangeEnd = PERIOD_BLOCKS[endBlockIdx.coerceIn(0, PERIOD_BLOCKS.lastIndex)].endPeriod

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "今日节次（点两块可连选，当前：第 $rangeStart–$rangeEnd 节）",
        style = MochiTheme.textStyles.labelSmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      MochiButton(
        onClick = onResetToNow,
        enabled = !loading,
        style = MochiButtonStyle.Text,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
      ) {
        Text("此刻", style = MochiTheme.textStyles.labelSmall, maxLines = 1, softWrap = false)
      }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      listOf(PERIOD_BLOCKS.subList(0, 3), PERIOD_BLOCKS.subList(3, 5)).forEachIndexed { rowIdx, rowBlocks ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          rowBlocks.forEachIndexed { colIdx, block ->
            val blockIdx = rowIdx * 3 + colIdx
            val selected = blockIdx in startBlockIdx..endBlockIdx
            val isPast = currentPeriod in 1..10 && block.endPeriod < currentPeriod
            val startTime = bellStartByPeriod[block.startPeriod] ?: block.defaultStartTime
            val containerColor by animateColorAsState(
              targetValue = when {
                selected -> MochiTheme.colorScheme.primary
                isPast -> MochiTheme.colorScheme.surface.copy(alpha = 0.42f)
                else -> MochiTheme.colorScheme.surface.copy(alpha = 0.78f)
              },
              label = "period_bg_$blockIdx",
            )
            val contentColor by animateColorAsState(
              targetValue = when {
                selected -> MochiTheme.colorScheme.onPrimary
                isPast -> MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                else -> MochiTheme.colorScheme.onSurface
              },
              label = "period_fg_$blockIdx",
            )
            MochiSurface(
              shape = MochiRoundedRectangle(12.dp),
              color = containerColor,
              contentColor = contentColor,
              enabled = !loading,
              onClick = { onSelectBlock(blockIdx) },
              modifier = Modifier.weight(1f),
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 6.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
              ) {
                Text(
                  text = block.label,
                  style = MochiTheme.textStyles.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  color = contentColor,
                  maxLines = 1,
                )
                Text(
                  text = if (isPast) "已过" else startTime,
                  style = MochiTheme.textStyles.labelSmall,
                  color = if (selected) {
                    MochiTheme.colorScheme.onPrimary.copy(alpha = 0.84f)
                  } else {
                    contentColor.copy(alpha = 0.78f)
                  },
                  maxLines = 1,
                )
              }
            }
          }
          if (rowBlocks.size < 3) {
            MochiButton(
              onClick = onQueryRange,
              enabled = !loading,
              style = MochiButtonStyle.Tonal,
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
              modifier = Modifier.weight(1f),
            ) {
              Text("查询", maxLines = 1, softWrap = false)
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun HeroActionPill(
  iconName: String,
  label: String,
  active: Boolean,
  trailingExpanded: Boolean? = null,
  enabled: Boolean = true,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tier = LocalTguPerformanceTier.current
  val containerColor by animateColorAsState(
    targetValue = if (active) {
      MochiTheme.colorScheme.surface.copy(alpha = 0.94f)
    } else {
      MochiTheme.colorScheme.surface.copy(alpha = 0.68f)
    },
    label = "hero_pill_bg",
  )
  val chevronRotation by animateFloatAsState(
    targetValue = if (trailingExpanded == true) 180f else 0f,
    animationSpec = if (tier == VisualPerformanceTier.LITE) tween(1) else tween(200),
    label = "hero_pill_chevron",
  )

  MochiSurface(
    shape = MochiRoundedRectangle(13.dp),
    color = containerColor,
    contentColor = MochiTheme.colorScheme.onSurface,
    enabled = enabled,
    onClick = onClick,
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        TguIcon(
          name = iconName,
          contentDescription = null,
          tint = MochiTheme.colorScheme.primary,
          size = 15.dp,
        )
        Text(
          text = label,
          style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.Medium),
          color = MochiTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (trailingExpanded != null) {
        TguIcon(
          name = TguIconNames.CHEVRON_DOWN,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 16.dp,
          modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
        )
      }
    }
  }
}

@Composable
internal fun CompactRoomSearchBar(
  value: String,
  onValueChange: (String) -> Unit,
  placeholder: String,
) {
  MochiSearchBar(
    query = value,
    onQueryChange = onValueChange,
    placeholder = placeholder,
    modifier = Modifier.fillMaxWidth(),
  )
}

@Composable
internal fun QuickFilterPill(
  label: String,
  count: Int?,
  selected: Boolean,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  MochiChip(
    label = if (count != null) "$label $count" else label,
    selected = selected,
    enabled = enabled,
    onClick = onClick,
  )
}

@Composable
internal fun FloorPill(
  label: String,
  selected: Boolean,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  MochiChip(
    label = label,
    selected = selected,
    enabled = enabled,
    onClick = onClick,
  )
}

/**
 * Lightweight Shimmer skeleton mirroring a Mochi building card + 3-column room grid.
 * Degrades to static tonal placeholder on [VisualPerformanceTier.LITE] or reduce-motion.
 */
@Composable
internal fun FreeClassroomLoadingSkeleton(
  campusName: String,
) {
  val tier = LocalTguPerformanceTier.current
  val context = LocalContext.current
  val reduceMotion = remember(context) {
    runCatching {
      Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f) == 0f
  }
  val baseColor = MochiTheme.colorScheme.surfaceContainerHigh
  val highlightColor = MochiTheme.colorScheme.surfaceContainerHighest
  val brush = if (tier == VisualPerformanceTier.LITE || reduceMotion) {
    SolidColor(baseColor)
  } else {
    val transition = rememberInfiniteTransition(label = "classroom_skeleton")
    val shift by transition.animateFloat(
      initialValue = 0f,
      targetValue = 900f,
      animationSpec = infiniteRepeatable(
        animation = tween(durationMillis = 1150, easing = LinearEasing),
        repeatMode = RepeatMode.Restart,
      ),
      label = "classroom_skeleton_shift",
    )
    Brush.linearGradient(
      colors = listOf(baseColor, highlightColor, baseColor),
      start = Offset(shift - 320f, 0f),
      end = Offset(shift, 220f),
    )
  }

  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    repeat(2) { cardIdx ->
      TguMochiListCard(showDividers = false) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(38.dp)
                  .clip(MochiRoundedRectangle(12.dp))
                  .background(brush),
              )
              Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(
                  modifier = Modifier
                    .width(if (cardIdx == 0) 118.dp else 96.dp)
                    .height(14.dp)
                    .clip(MochiRoundedRectangle(6.dp))
                    .background(brush),
                )
                Box(
                  modifier = Modifier
                    .width(if (cardIdx == 0) 76.dp else 64.dp)
                    .height(10.dp)
                    .clip(MochiRoundedRectangle(5.dp))
                    .background(brush),
                )
              }
            }
            Box(
              modifier = Modifier
                .width(52.dp)
                .height(22.dp)
                .clip(MochiCapsule)
                .background(brush),
            )
          }
          if (cardIdx == 0) {
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              repeat(2) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  repeat(3) {
                    Box(
                      modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(MochiRoundedRectangle(13.dp))
                        .background(brush),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
    Text(
      text = "正在同步${campusName.ifBlank { "教务" }}实时空教室状态…",
      style = MochiTheme.textStyles.labelSmall.copy(textAlign = TextAlign.Center),
      color = MochiTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier
        .fillMaxWidth()
        .padding(top = 2.dp),
    )
  }
}
