package com.togouni.app.timetable

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.motion.tguBounceClick
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.model.TiangongFreeClassroomZone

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
 * Animated 4-zone segmented bar (`第一公教 | 第二公教 | 北区 | 其他`) with a smooth sliding primary indicator.
 * Respects [LocalTguPerformanceTier] (instant snap on LITE, snappy spring on HIGH/BALANCED).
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
  val tier = LocalTguPerformanceTier.current
  val selectedIdx = zones.indexOf(selectedZone).coerceAtLeast(0)
  val weights = remember { zones.map { if (it.label.length >= 4) 1.16f else 0.84f } }
  val totalWeight = remember { weights.sum().coerceAtLeast(1f) }
  val targetStartFrac = remember(selectedIdx) {
    var acc = 0f
    for (i in 0 until selectedIdx) acc += weights[i]
    acc / totalWeight
  }
  val targetSpanFrac = remember(selectedIdx) { weights[selectedIdx] / totalWeight }
  val motionSpec = remember(tier) {
    if (tier == VisualPerformanceTier.LITE) tween<Float>(durationMillis = 1) else TguMotion.spatialSnappy()
  }
  // Keep State<Float> references and read ONLY inside drawBehind for zero relayout/recomposition per frame
  val animStartFrac = animateFloatAsState(targetValue = targetStartFrac, animationSpec = motionSpec, label = "zone_ind_start")
  val animSpanFrac = animateFloatAsState(targetValue = targetSpanFrac, animationSpec = motionSpec, label = "zone_ind_span")
  val animGapCount = animateFloatAsState(targetValue = selectedIdx.toFloat(), animationSpec = motionSpec, label = "zone_ind_gap")
  val indicatorColor = MaterialTheme.colorScheme.primary
  val gap = 3.dp

  Surface(
    shape = RoundedCornerShape(13.dp),
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = modifier.fillMaxWidth(),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .padding(3.dp)
        .height(34.dp)
        .drawBehind {
          val gapPx = gap.toPx()
          val usablePx = (size.width - gapPx * (zones.size - 1).coerceAtLeast(0)).coerceAtLeast(0f)
          val leftPx = usablePx * animStartFrac.value + gapPx * animGapCount.value
          val pillWidthPx = usablePx * animSpanFrac.value
          val radiusPx = 10.dp.toPx()
          drawRoundRect(
            color = indicatorColor,
            topLeft = Offset(leftPx, 0f),
            size = Size(pillWidthPx, size.height),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
          )
        },
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        zones.forEachIndexed { idx, zone ->
          val selected = idx == selectedIdx
          val isDefault = zone == defaultZone
          val textColor by animateColorAsState(
            targetValue = if (selected) {
              MaterialTheme.colorScheme.onPrimary
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
            animationSpec = TguMotion.effectsFast(),
            label = "zone_text_$idx",
          )
          Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
              .weight(weights[idx])
              .fillMaxHeight()
              .clip(RoundedCornerShape(10.dp))
              .tguBounceClick(enabled = enabled && !selected, pressedScale = 0.96f) {
                onSelectZone(zone)
              },
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(3.dp),
              modifier = Modifier.padding(horizontal = 4.dp),
            ) {
              Text(
                text = zone.label,
                style = MaterialTheme.typography.labelMedium.copy(
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                color = textColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (isDefault) {
                Box(
                  modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(
                      if (selected) {
                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                      } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                      },
                    ),
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun DefaultZoneBadgePill(
  isDefault: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val bg by animateColorAsState(
    targetValue = if (isDefault) {
      MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else {
      MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    },
    animationSpec = TguMotion.effectsFast(),
    label = "default_zone_bg",
  )
  val fg by animateColorAsState(
    targetValue = if (isDefault) {
      MaterialTheme.colorScheme.primary
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    },
    animationSpec = TguMotion.effectsFast(),
    label = "default_zone_fg",
  )
  Surface(
    shape = RoundedCornerShape(999.dp),
    color = bg,
    contentColor = fg,
    modifier = modifier
      .clip(RoundedCornerShape(999.dp))
      .tguBounceClick(enabled = enabled && !isDefault, pressedScale = 0.94f, onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.PushPin,
        contentDescription = null,
        modifier = Modifier.size(11.dp),
      )
      Text(
        text = if (isDefault) "默认区域" else "设为默认",
        style = MaterialTheme.typography.labelSmall.copy(
          fontWeight = if (isDefault) FontWeight.SemiBold else FontWeight.Medium,
        ),
        maxLines = 1,
      )
    }
  }
}

/**
 * Today-aligned period range selector (supports single block or multi-block continuous range like 5–8 节).
 * Clearly dims already-finished periods today so users never get misled by `/freeClassroom/today` scope.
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
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      TextButton(
        onClick = onResetToNow,
        enabled = !loading,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
      ) {
        Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(14.dp))
        Spacer(modifier = Modifier.width(2.dp))
        Text("此刻", style = MaterialTheme.typography.labelSmall)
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
                selected -> MaterialTheme.colorScheme.primary
                isPast -> MaterialTheme.colorScheme.surface.copy(alpha = 0.42f)
                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
              },
              animationSpec = TguMotion.effectsFast(),
              label = "period_bg_$blockIdx",
            )
            val contentColor by animateColorAsState(
              targetValue = when {
                selected -> MaterialTheme.colorScheme.onPrimary
                isPast -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.onSurface
              },
              animationSpec = TguMotion.effectsFast(),
              label = "period_fg_$blockIdx",
            )
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = containerColor,
              contentColor = contentColor,
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .tguBounceClick(enabled = !loading, pressedScale = 0.95f) {
                  onSelectBlock(blockIdx)
                },
            ) {
              Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
              ) {
                Text(
                  text = block.label,
                  style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  maxLines = 1,
                )
                Text(
                  text = if (isPast) "已过" else startTime,
                  style = MaterialTheme.typography.labelSmall,
                  color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.84f)
                  } else {
                    contentColor.copy(alpha = 0.78f)
                  },
                  maxLines = 1,
                )
              }
            }
          }
          if (rowBlocks.size < 3) {
            FilledTonalButton(
              onClick = onQueryRange,
              enabled = !loading,
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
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
  icon: ImageVector,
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
      MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
    } else {
      MaterialTheme.colorScheme.surface.copy(alpha = 0.68f)
    },
    animationSpec = TguMotion.effectsFast(),
    label = "hero_pill_bg",
  )
  val borderColor by animateColorAsState(
    targetValue = if (active) {
      MaterialTheme.colorScheme.primary.copy(alpha = 0.44f)
    } else {
      Color.Transparent
    },
    animationSpec = TguMotion.effectsFast(),
    label = "hero_pill_border",
  )
  val chevronRotation by animateFloatAsState(
    targetValue = if (trailingExpanded == true) 180f else 0f,
    animationSpec = if (tier == VisualPerformanceTier.LITE) tween(1) else TguMotion.spatialSnappy(),
    label = "hero_pill_chevron",
  )

  Surface(
    shape = RoundedCornerShape(13.dp),
    color = containerColor,
    contentColor = MaterialTheme.colorScheme.onSurface,
    border = if (borderColor.alpha > 0.01f) BorderStroke(1.dp, borderColor) else null,
    modifier = modifier
      .clip(RoundedCornerShape(13.dp))
      .tguBounceClick(enabled = enabled, pressedScale = 0.97f, onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(15.dp),
        )
        Text(
          text = label,
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (trailingExpanded != null) {
        Icon(
          imageVector = Icons.Rounded.ExpandMore,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier
            .size(16.dp)
            .graphicsLayer { rotationZ = chevronRotation },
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
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 11.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.Search,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
      )
      Box(modifier = Modifier.weight(1f)) {
        if (value.isEmpty()) {
          Text(
            text = placeholder,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        BasicTextField(
          value = value,
          onValueChange = onValueChange,
          singleLine = true,
          textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = MaterialTheme.colorScheme.onSurface,
          ),
          cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
          modifier = Modifier.fillMaxWidth(),
        )
      }
      AnimatedVisibility(
        visible = value.isNotEmpty(),
        enter = fadeIn(TguMotion.effectsFast()) + scaleIn(TguMotion.spatialSnappy(), initialScale = 0.72f),
        exit = fadeOut(TguMotion.effectsFast()) + scaleOut(TguMotion.effectsFast(), targetScale = 0.72f),
      ) {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .tguBounceClick(pressedScale = 0.88f) { onValueChange("") },
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "清空",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
          )
        }
      }
    }
  }
}

@Composable
internal fun QuickFilterPill(
  label: String,
  count: Int?,
  selected: Boolean,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  val containerColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.primaryContainer
    } else {
      MaterialTheme.colorScheme.surfaceContainerLow
    },
    animationSpec = TguMotion.effectsFast(),
    label = "quick_pill_bg",
  )
  val contentColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.onPrimaryContainer
    } else {
      MaterialTheme.colorScheme.onSurface
    },
    animationSpec = TguMotion.effectsFast(),
    label = "quick_pill_fg",
  )
  val borderColor by animateColorAsState(
    targetValue = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else Color.Transparent,
    animationSpec = TguMotion.effectsFast(),
    label = "quick_pill_border",
  )

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = containerColor,
    contentColor = contentColor,
    border = if (borderColor.alpha > 0.01f) BorderStroke(1.dp, borderColor) else null,
    modifier = Modifier
      .clip(RoundedCornerShape(12.dp))
      .tguBounceClick(enabled = enabled, pressedScale = 0.95f, onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium.copy(
          fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        ),
        maxLines = 1,
      )
      if (count != null) {
        Text(
          text = "$count",
          style = MaterialTheme.typography.labelSmall,
          color = if (selected) {
            MaterialTheme.colorScheme.primary
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant
          },
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
internal fun FloorPill(
  label: String,
  selected: Boolean,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  val containerColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.secondaryContainer
    } else {
      MaterialTheme.colorScheme.surfaceContainerLow
    },
    animationSpec = TguMotion.effectsFast(),
    label = "floor_pill_bg",
  )
  val contentColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.onSecondaryContainer
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    },
    animationSpec = TguMotion.effectsFast(),
    label = "floor_pill_fg",
  )

  Surface(
    shape = RoundedCornerShape(10.dp),
    color = containerColor,
    contentColor = contentColor,
    modifier = Modifier
      .clip(RoundedCornerShape(10.dp))
      .tguBounceClick(enabled = enabled, pressedScale = 0.94f, onClick = onClick),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall.copy(
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      ),
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    )
  }
}

/**
 * Lightweight Shimmer skeleton mirroring a Bento building accordion card + 3-column room grid.
 * Automatically degrades to a static tonal placeholder on [VisualPerformanceTier.LITE] or reduce-motion.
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
  val baseColor = MaterialTheme.colorScheme.surfaceContainerHigh
  val highlightColor = MaterialTheme.colorScheme.surfaceContainerHighest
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
      TguBentoCard(contentPadding = 14.dp) {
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
                .clip(RoundedCornerShape(12.dp))
                .background(brush),
            )
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
              Box(
                modifier = Modifier
                  .width(if (cardIdx == 0) 118.dp else 96.dp)
                  .height(14.dp)
                  .clip(RoundedCornerShape(6.dp))
                  .background(brush),
              )
              Box(
                modifier = Modifier
                  .width(if (cardIdx == 0) 76.dp else 64.dp)
                  .height(10.dp)
                  .clip(RoundedCornerShape(5.dp))
                  .background(brush),
              )
            }
          }
          Box(
            modifier = Modifier
              .width(52.dp)
              .height(22.dp)
              .clip(RoundedCornerShape(11.dp))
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
                      .clip(RoundedCornerShape(13.dp))
                      .background(brush),
                  )
                }
              }
            }
          }
        }
      }
    }
    Text(
      text = "正在同步${campusName.ifBlank { "教务" }}实时空教室状态…",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      modifier = Modifier
        .fillMaxWidth()
        .padding(top = 2.dp),
    )
  }
}
