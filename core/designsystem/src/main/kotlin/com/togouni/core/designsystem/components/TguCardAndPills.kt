package com.togouni.core.designsystem.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.tguContrastRatio
import com.togouni.core.designsystem.theme.tguSemanticColors
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.SurfaceProfile
import dev.chrisbanes.haze.glass.hazeGlass

private val TguBentoCardShape = RoundedCornerShape(24.dp)

@Composable
internal fun resolveTguSurfaceContentColor(containerColor: Color): Color {
  val scheme = MaterialTheme.colorScheme
  val effectiveBg = if (containerColor == Color.Transparent) {
    scheme.surfaceContainerLow
  } else if (containerColor.alpha < 1f) {
    containerColor.compositeOver(scheme.surfaceContainerLow)
  } else {
    containerColor
  }
  val matched = if (containerColor.alpha >= 0.85f) {
    contentColorFor(containerColor.copy(alpha = 1f))
  } else {
    Color.Unspecified
  }
  if (matched != Color.Unspecified && tguContrastRatio(matched, effectiveBg) >= 4.5f) {
    return matched
  }
  val onSurfaceRatio = tguContrastRatio(scheme.onSurface, effectiveBg)
  val matchedRatio = if (matched != Color.Unspecified) tguContrastRatio(matched, effectiveBg) else 0f
  return if (matched != Color.Unspecified && matchedRatio > onSurfaceRatio) matched else scheme.onSurface
}

@Immutable
data class TguSurfaceVisualStyle(
  val wallpaperActive: Boolean = false,
  val cardBlurDp: Float = 14f,
  val cardOpacity: Float = 0.78f,
  val wallpaperHazeState: HazeState? = null,
  val performanceTier: VisualPerformanceTier = VisualPerformanceTier.HIGH,
)

val LocalTguSurfaceVisualStyle = compositionLocalOf { TguSurfaceVisualStyle() }

/**
 * Fixed-coordinate top bar shared across all tabs so title position and typography never jump.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TguTopBar(
  title: String,
  modifier: Modifier = Modifier,
  trailingActions: @Composable RowScope.() -> Unit = {},
) {
  val tier = LocalTguPerformanceTier.current
  Row(
    modifier = modifier
      .fillMaxWidth()
      .statusBarsPadding()
      .height(64.dp)
      .padding(horizontal = 20.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    if (tier == VisualPerformanceTier.LITE) {
      Text(
        text = title,
        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
    } else {
      AnimatedContent(
        targetState = title,
        modifier = Modifier.weight(1f),
        contentAlignment = Alignment.CenterStart,
        transitionSpec = { TguMotion.titleSwapTransition() },
        label = "topbar_title",
      ) { currentTitle ->
        Text(
          text = currentTitle,
          style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onBackground,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    Row(
      modifier = Modifier.height(48.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.CenterVertically,
      content = trailingActions,
    )
  }
}

/**
 * Custom vector Shield button dynamically rendering ✓ (OK), ! (WARNING), or × (ERROR) inside.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DynamicHealthShieldIcon(
  state: ShieldHealthState,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val view = LocalView.current
  val tier = LocalTguPerformanceTier.current
  val interactionSource = remember { MutableInteractionSource() }
  val scaleMod = if (tier.supportsExpressiveBounce) {
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
      targetValue = if (pressed) 0.90f else 1f,
      animationSpec = if (tier == VisualPerformanceTier.HIGH) {
        TguMotion.spatialSnappy()
      } else {
        tween(120, easing = FastOutSlowInEasing)
      },
      label = "shield_press_scale",
    )
    Modifier.graphicsLayer {
      scaleX = pressScale
      scaleY = pressScale
    }
  } else {
    Modifier
  }
  val semantic = MaterialTheme.tguSemanticColors
  val shieldColor by animateColorAsState(
    targetValue = when (state) {
      ShieldHealthState.OK -> semantic.success
      ShieldHealthState.WARNING -> semantic.warning
      ShieldHealthState.ERROR -> MaterialTheme.colorScheme.error
    },
    animationSpec = TguMotion.effectsFast(),
    label = "shield_color",
  )
  val glyphColor by animateColorAsState(
    targetValue = when (state) {
      ShieldHealthState.OK -> semantic.onSuccess
      ShieldHealthState.WARNING -> semantic.onWarning
      ShieldHealthState.ERROR -> MaterialTheme.colorScheme.onError
    },
    animationSpec = TguMotion.effectsFast(),
    label = "shield_glyph_color",
  )
  val desc = when (state) {
    ShieldHealthState.OK -> "服务状态：正常"
    ShieldHealthState.WARNING -> "服务状态：需注意"
    ShieldHealthState.ERROR -> "服务状态：异常"
  }

  Box(
    modifier = modifier
      .size(44.dp)
      .then(scaleMod)
      .clip(CircleShape)
      .background(shieldColor.copy(alpha = 0.13f))
      .semantics { contentDescription = desc }
      .clickable(
        interactionSource = interactionSource,
        indication = null,
        role = Role.Button,
      ) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onClick()
      },
    contentAlignment = Alignment.Center,
  ) {
    AnimatedContent(
      targetState = state,
      transitionSpec = { TguMotion.glyphMorphTransition() },
      label = "shield_glyph",
    ) { currentState ->
      Canvas(modifier = Modifier.size(23.dp)) {
        val w = size.width
        val h = size.height
        val shieldPath = Path().apply {
          moveTo(w * 0.50f, h * 0.06f)
          lineTo(w * 0.88f, h * 0.21f)
          lineTo(w * 0.88f, h * 0.50f)
          cubicTo(
            w * 0.88f, h * 0.74f,
            w * 0.69f, h * 0.88f,
            w * 0.50f, h * 0.95f,
          )
          cubicTo(
            w * 0.31f, h * 0.88f,
            w * 0.12f, h * 0.74f,
            w * 0.12f, h * 0.50f,
          )
          lineTo(w * 0.12f, h * 0.21f)
          close()
        }
        drawPath(path = shieldPath, color = shieldColor)

        val strokeWidth = w * 0.105f
        when (currentState) {
          ShieldHealthState.OK -> {
            val checkPath = Path().apply {
              moveTo(w * 0.33f, h * 0.51f)
              lineTo(w * 0.45f, h * 0.64f)
              lineTo(w * 0.69f, h * 0.38f)
            }
            drawPath(
              path = checkPath,
              color = glyphColor,
              style = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
              ),
            )
          }
          ShieldHealthState.WARNING -> {
            drawLine(
              color = glyphColor,
              start = Offset(w * 0.50f, h * 0.32f),
              end = Offset(w * 0.50f, h * 0.55f),
              strokeWidth = strokeWidth,
              cap = StrokeCap.Round,
            )
            drawCircle(
              color = glyphColor,
              radius = strokeWidth * 0.55f,
              center = Offset(w * 0.50f, h * 0.70f),
            )
          }
          ShieldHealthState.ERROR -> {
            drawLine(
              color = glyphColor,
              start = Offset(w * 0.36f, h * 0.37f),
              end = Offset(w * 0.64f, h * 0.65f),
              strokeWidth = strokeWidth,
              cap = StrokeCap.Round,
            )
            drawLine(
              color = glyphColor,
              start = Offset(w * 0.64f, h * 0.37f),
              end = Offset(w * 0.36f, h * 0.65f),
              strokeWidth = strokeWidth,
              cap = StrokeCap.Round,
            )
          }
        }
      }
    }
  }
}

/**
 * Tonal Bento card with hairline border, unified TguMotion spring press-scale, and performance-tier
 * aware GPU frosted-glass adaptation when a custom wallpaper is active.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TguBentoCard(
  modifier: Modifier = Modifier,
  containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
  contentPadding: Dp = 18.dp,
  onClick: (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val visualStyle = LocalTguSurfaceVisualStyle.current
  val tier = visualStyle.performanceTier
  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val cardShape = TguBentoCardShape
  val useGlassBackdrop = tier.supportsLiveCardGlass &&
    visualStyle.wallpaperActive &&
    visualStyle.wallpaperHazeState != null &&
    visualStyle.cardBlurDp >= 1f

  val pressInteractionSource = if (onClick != null) remember { MutableInteractionSource() } else null
  val scaleModifier = if (pressInteractionSource != null && tier.supportsExpressiveBounce) {
    val pressed by pressInteractionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
      targetValue = if (pressed) 0.975f else 1f,
      animationSpec = if (tier == VisualPerformanceTier.HIGH) {
        TguMotion.spatialSnappy()
      } else {
        tween(120, easing = FastOutSlowInEasing)
      },
      label = "bento_card_scale",
    )
    Modifier.graphicsLayer {
      scaleX = scale
      scaleY = scale
    }
  } else {
    Modifier
  }

  val clickModifier = if (onClick != null && pressInteractionSource != null) {
    val view = LocalView.current
    Modifier.clickable(
      interactionSource = pressInteractionSource,
      indication = null,
    ) {
      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
      onClick()
    }
  } else {
    Modifier
  }

  val effectiveTint = if (visualStyle.wallpaperActive) {
    val targetAlpha = when (tier) {
      VisualPerformanceTier.HIGH -> visualStyle.cardOpacity.coerceIn(0.38f, 0.98f)
      VisualPerformanceTier.BALANCED -> (visualStyle.cardOpacity + 0.14f).coerceIn(0.84f, 0.97f)
      VisualPerformanceTier.LITE -> 0.95f
    }
    containerColor.copy(alpha = targetAlpha)
  } else {
    containerColor
  }
  val resolvedContentColor = resolveTguSurfaceContentColor(effectiveTint)
  val glassModifier = if (useGlassBackdrop) {
    val blurRadiusDp = visualStyle.cardBlurDp.coerceIn(1f, 28f).dp
    val fallbackColor = containerColor.copy(alpha = (visualStyle.cardOpacity + 0.14f).coerceIn(0.55f, 0.96f))
    val cardGlassStyle = remember(effectiveTint, fallbackColor, blurRadiusDp) {
      GlassStyle.clear.then {
        shape(cardShape)
        surfaceProfile(SurfaceProfile.Squircle)
        optics {
          copy(
            refractionStrength = 0.0f,
            refractionDisplacement = 0.dp,
            blurRadius = OpticalSizeValue.Fixed(blurRadiusDp),
          )
        }
        specularIntensity(0.24f)
        chromaticAberrationStrength(0f)
        tint(effectiveTint)
        fallbackColor(fallbackColor)
      }
    }
    Modifier.hazeGlass(
      input = HazeInput.Sources(visualStyle.wallpaperHazeState!!),
      style = cardGlassStyle,
    )
  } else {
    Modifier
  }

  val borderColor = if (visualStyle.wallpaperActive && tier == VisualPerformanceTier.HIGH) {
    if (isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.65f)
  } else {
    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
  }

  Surface(
    modifier = modifier
      .then(scaleModifier)
      .clip(cardShape)
      .then(glassModifier)
      .then(clickModifier),
    shape = cardShape,
    color = if (useGlassBackdrop) Color.Transparent else effectiveTint,
    contentColor = resolvedContentColor,
    border = BorderStroke(
      width = if (visualStyle.wallpaperActive && tier == VisualPerformanceTier.HIGH) 0.9.dp else 0.75.dp,
      color = borderColor,
    ),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(contentPadding),
      content = content,
    )
  }
}

@Composable
fun TguStatusPill(
  label: String,
  dotColor: Color,
  modifier: Modifier = Modifier,
  containerColor: Color = dotColor.copy(alpha = 0.14f),
  contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
  Row(
    modifier = modifier
      .clip(CircleShape)
      .background(containerColor)
      .padding(horizontal = 10.dp, vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .size(7.dp)
        .clip(CircleShape)
        .background(dotColor),
    )
    Spacer(modifier = Modifier.width(6.dp))
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = contentColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TguQuickActionChip(
  label: String,
  icon: ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  highlighted: Boolean = false,
) {
  val tier = LocalTguPerformanceTier.current
  val interactionSource = remember { MutableInteractionSource() }
  val scaleMod = if (tier.supportsExpressiveBounce) {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
      targetValue = if (pressed) 0.95f else 1f,
      animationSpec = if (tier == VisualPerformanceTier.HIGH) {
        TguMotion.spatialSnappy()
      } else {
        tween(120, easing = FastOutSlowInEasing)
      },
      label = "quick_chip_scale",
    )
    Modifier.graphicsLayer {
      scaleX = scale
      scaleY = scale
    }
  } else {
    Modifier
  }
  val view = LocalView.current
  val visualStyle = LocalTguSurfaceVisualStyle.current
  val baseBg = if (highlighted) {
    MaterialTheme.colorScheme.primaryContainer
  } else {
    MaterialTheme.colorScheme.surfaceContainerHigh
  }
  val bgColor = if (visualStyle.wallpaperActive) {
    val alpha = if (tier == VisualPerformanceTier.LITE) 0.96f else (visualStyle.cardOpacity + 0.08f).coerceIn(0.62f, 0.96f)
    baseBg.copy(alpha = alpha)
  } else {
    baseBg
  }
  val fgColor = if (highlighted) {
    MaterialTheme.colorScheme.onPrimaryContainer
  } else {
    MaterialTheme.colorScheme.onSurface
  }

  Surface(
    modifier = modifier
      .then(scaleMod)
      .clip(CircleShape)
      .clickable(
        interactionSource = interactionSource,
        indication = null,
      ) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onClick()
      },
    shape = CircleShape,
    color = bgColor,
    contentColor = fgColor,
    border = BorderStroke(
      width = 0.75.dp,
      color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    ),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = fgColor,
        modifier = Modifier.size(17.dp),
      )
      Spacer(modifier = Modifier.width(5.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge.copy(
          fontSize = 13.sp,
          fontWeight = FontWeight.SemiBold,
        ),
        color = fgColor,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
