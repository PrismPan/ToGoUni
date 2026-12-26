package com.togouni.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.TguMochiNumericText
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.motion.tguMochiBounce
import com.togouni.core.designsystem.motion.tguMochiPressDeform
import com.togouni.core.designsystem.theme.tguSemanticColors
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.theme.MochiTheme

/**
 * Unified restrained semantic tones shared by [TguMochiStatusChip], [TguMochiHeroStage], and
 * [TguMochiSheetHeroStage] across all root tabs, secondary workbenches, and peek drawers.
 */
enum class TguMochiTone {
  NEUTRAL,
  PRIMARY,
  SUCCESS,
  WARNING,
  ERROR,
}

@Composable
fun resolveTguToneColors(tone: TguMochiTone): Pair<Color, Color> {
  val colors = MochiTheme.colorScheme
  val semantic = MochiTheme.tguSemanticColors
  return when (tone) {
    TguMochiTone.NEUTRAL -> colors.surfaceContainerHigh to colors.onSurfaceVariant
    TguMochiTone.PRIMARY -> colors.primary to colors.onPrimary
    TguMochiTone.SUCCESS -> semantic.success.copy(alpha = 0.15f) to semantic.success
    TguMochiTone.WARNING -> semantic.warning.copy(alpha = 0.15f) to semantic.warning
    TguMochiTone.ERROR -> colors.error to colors.onError
  }
}

@Composable
fun resolveTguToneAccentColor(tone: TguMochiTone): Color {
  val colors = MochiTheme.colorScheme
  val semantic = MochiTheme.tguSemanticColors
  return when (tone) {
    TguMochiTone.NEUTRAL -> colors.onSurfaceVariant
    TguMochiTone.PRIMARY -> colors.primary
    TguMochiTone.SUCCESS -> semantic.success
    TguMochiTone.WARNING -> semantic.warning
    TguMochiTone.ERROR -> colors.error
  }
}

/**
 * Pure Mochi-standard status indicator backed directly by [MochiListStatusChip] and its native
 * leading `icon` slot:
 * - [TguMochiTone.ERROR]: Mochi solid `error`/`onError` with alert glyph (highest urgency).
 * - [TguMochiTone.PRIMARY]: Mochi default `primary`/`onPrimary` with live dot (active/running).
 * - [TguMochiTone.WARNING] / [TguMochiTone.SUCCESS]: airy 15% semantic tint with crisp indicator dot.
 * - [TguMochiTone.NEUTRAL]: understated `surfaceContainerHigh` pill without extra chrome.
 */
@Composable
fun TguMochiStatusChip(
  text: String,
  modifier: Modifier = Modifier,
  tone: TguMochiTone = TguMochiTone.NEUTRAL,
) {
  val policy = rememberTguMotionPolicy()
  val (targetContainerColor, targetContentColor) = resolveTguToneColors(tone)
  val containerColor by if (policy.enableSymbolMotion) {
    animateColorAsState(
      targetValue = targetContainerColor,
      animationSpec = TguMochiMotion.controlColor,
      label = "status_chip_bg",
    )
  } else {
    remember(targetContainerColor) { androidx.compose.runtime.mutableStateOf(targetContainerColor) }
  }
  val contentColor by if (policy.enableSymbolMotion) {
    animateColorAsState(
      targetValue = targetContentColor,
      animationSpec = TguMochiMotion.controlColor,
      label = "status_chip_fg",
    )
  } else {
    remember(targetContentColor) { androidx.compose.runtime.mutableStateOf(targetContentColor) }
  }
  val bounceTrigger = if (tone != TguMochiTone.NEUTRAL) tone else null
  val iconSlot: (@Composable (Color) -> Unit)? = when (tone) {
    TguMochiTone.NEUTRAL -> null
    TguMochiTone.ERROR -> {
      { tint ->
        TguIcon(
          name = TguIconNames.ERROR,
          contentDescription = null,
          tint = tint,
          size = 12.dp,
        )
      }
    }
    TguMochiTone.PRIMARY, TguMochiTone.SUCCESS, TguMochiTone.WARNING -> {
      { tint ->
        Box(
          modifier = Modifier
            .size(5.dp)
            .clip(CircleShape)
            .background(tint),
        )
      }
    }
  }
  MochiListStatusChip(
    text = text,
    modifier = modifier.tguMochiBounce(trigger = bounceTrigger),
    icon = iconSlot,
    containerColor = containerColor,
    contentColor = contentColor,
  )
}

/**
 * Unboxed Mochi hero readout stage rendered directly on `groupedBackground`.
 * Shared across the Home tab and all five secondary campus workbenches:
 * 1 contextual eyebrow chip + 1 tabular primary readout + 1 concise fact line +
 * optional live [MochiWavyProgressBar] + 1 subtle footnote + optional action bar.
 */
@Composable
fun TguMochiHeroStage(
  headline: String,
  modifier: Modifier = Modifier,
  eyebrow: String? = null,
  eyebrowTone: TguMochiTone = TguMochiTone.NEUTRAL,
  subtitle: String? = null,
  meta: String? = null,
  progress: Float? = null,
  onClick: (() -> Unit)? = null,
  actions: (@Composable () -> Unit)? = null,
) {
  val colors = MochiTheme.colorScheme
  val clickModifier = if (onClick != null) {
    Modifier
      .tguMochiPressDeform()
      .clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = mochiPressIndication(shape = MochiTheme.shapes.large),
        onClick = onClick,
      )
  } else {
    Modifier
  }

  Column(
    modifier = modifier
      .fillMaxWidth()
      .then(clickModifier)
      .padding(horizontal = 12.dp, vertical = 10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (!eyebrow.isNullOrBlank()) {
      TguMochiStatusChip(
        text = eyebrow,
        tone = eyebrowTone,
      )
    }
    TguMochiNumericText(
      text = headline,
      style = MochiTheme.textStyles.displaySmall.copy(
        textAlign = TextAlign.Center,
        fontFeatureSettings = "tnum",
      ),
      color = colors.onSurface,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      contentAlignment = Alignment.Center,
    )
    if (!subtitle.isNullOrBlank()) {
      Text(
        text = subtitle,
        style = MochiTheme.textStyles.body.copy(textAlign = TextAlign.Center),
        color = colors.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
    if (progress != null) {
      MochiWavyProgressBar(
        progress = progress.coerceIn(0f, 1f),
        modifier = Modifier
          .fillMaxWidth(0.68f)
          .padding(vertical = 2.dp),
      )
    }
    if (!meta.isNullOrBlank()) {
      Text(
        text = meta,
        style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
        color = colors.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
    if (actions != null) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        actions()
      }
    }
  }
}

/**
 * Compact unboxed Mochi metric header for [TguMochiSheet] / [TguMochiPayloadSheet] drawers so peek
 * sheets share the exact visual hierarchy of root and secondary stages without adding nested boxes.
 */
@Composable
fun TguMochiSheetHeroStage(
  headline: String,
  modifier: Modifier = Modifier,
  eyebrow: String? = null,
  eyebrowTone: TguMochiTone = TguMochiTone.NEUTRAL,
  subtitle: String? = null,
  progress: Float? = null,
) {
  val colors = MochiTheme.colorScheme
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 8.dp, vertical = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    if (!eyebrow.isNullOrBlank()) {
      TguMochiStatusChip(
        text = eyebrow,
        tone = eyebrowTone,
      )
    }
    TguMochiNumericText(
      text = headline,
      style = MochiTheme.textStyles.headlineMedium.copy(
        textAlign = TextAlign.Center,
        fontFeatureSettings = "tnum",
      ),
      color = colors.onSurface,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      contentAlignment = Alignment.Center,
    )
    if (progress != null) {
      MochiWavyProgressBar(
        progress = progress.coerceIn(0f, 1f),
        modifier = Modifier
          .fillMaxWidth(0.72f)
          .padding(vertical = 2.dp),
      )
    }
    if (!subtitle.isNullOrBlank()) {
      Text(
        text = subtitle,
        style = MochiTheme.textStyles.subhead.copy(textAlign = TextAlign.Center),
        color = colors.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
