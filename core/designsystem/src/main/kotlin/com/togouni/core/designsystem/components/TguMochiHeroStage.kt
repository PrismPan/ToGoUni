package com.togouni.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMochiAnimatedText
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.TguMochiNumericText
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.motion.tguMochiPressDeform
import com.togouni.core.designsystem.theme.tguSemanticColors
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.effect.glow.mochiPressIndication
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
 * Minimalist Mochi typographic status indicator using pure semantic text color (no pill chrome
 * or status dot clutter) with smooth spring color transitions and global-tier text motion:
 * - [TguMochiTone.ERROR]: Mochi `error` (highest urgency / failure / overdue)
 * - [TguMochiTone.WARNING]: semantic `warning` amber (attention / pending / cached)
 * - [TguMochiTone.PRIMARY]: Mochi `primary` (live active / syncing / running)
 * - [TguMochiTone.SUCCESS]: semantic `success` green (completed / healthy / available)
 * - [TguMochiTone.NEUTRAL]: restrained `onSurfaceVariant` (eyebrow / metadata)
 */
@Composable
fun TguMochiStatusChip(
  text: String,
  modifier: Modifier = Modifier,
  tone: TguMochiTone = TguMochiTone.NEUTRAL,
  style: TextStyle = MochiTheme.textStyles.subhead.copy(
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
  ),
) {
  val policy = rememberTguMotionPolicy()
  val targetColor = resolveTguToneAccentColor(tone)
  val contentColor by if (policy.enableSymbolMotion) {
    animateColorAsState(
      targetValue = targetColor,
      animationSpec = TguMochiMotion.controlColor,
      label = "status_text_fg",
    )
  } else {
    remember(targetColor) { androidx.compose.runtime.mutableStateOf(targetColor) }
  }
  TguMochiAnimatedText(
    text = text,
    modifier = modifier,
    style = style,
    color = contentColor,
    maxLines = 1,
    softWrap = false,
    overflow = TextOverflow.Ellipsis,
    contentAlignment = Alignment.Center,
    enableNumericWheel = true,
    globalTierOnly = true,
    label = "tgu_status_text",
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
        style = MochiTheme.textStyles.labelMedium.copy(
          fontWeight = FontWeight.SemiBold,
          fontFeatureSettings = "tnum",
        ),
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
      minFontScale = 0.72f,
    )
    if (!subtitle.isNullOrBlank()) {
      TguMochiAnimatedText(
        text = subtitle,
        style = MochiTheme.textStyles.body.copy(textAlign = TextAlign.Center),
        color = colors.onSurface,
        maxLines = 2,
        softWrap = true,
        overflow = TextOverflow.Ellipsis,
        contentAlignment = Alignment.Center,
        enableNumericWheel = false,
        globalTierOnly = true,
        label = "tgu_hero_subtitle",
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
      TguMochiAnimatedText(
        text = meta,
        style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
        color = colors.onSurfaceVariant,
        maxLines = 2,
        softWrap = true,
        overflow = TextOverflow.Ellipsis,
        contentAlignment = Alignment.Center,
        enableNumericWheel = false,
        globalTierOnly = true,
        label = "tgu_hero_meta",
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
        style = MochiTheme.textStyles.labelMedium.copy(
          fontWeight = FontWeight.SemiBold,
          fontFeatureSettings = "tnum",
        ),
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
      minFontScale = 0.72f,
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
      TguMochiAnimatedText(
        text = subtitle,
        style = MochiTheme.textStyles.subhead.copy(textAlign = TextAlign.Center),
        color = colors.onSurfaceVariant,
        maxLines = 2,
        softWrap = true,
        overflow = TextOverflow.Ellipsis,
        contentAlignment = Alignment.Center,
        enableNumericWheel = false,
        globalTierOnly = true,
        label = "tgu_sheet_hero_subtitle",
      )
    }
  }
}
