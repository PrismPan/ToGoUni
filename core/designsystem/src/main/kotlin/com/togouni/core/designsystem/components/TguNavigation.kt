package com.togouni.core.designsystem.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ChromaticAberrationMode
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.SurfaceProfile
import dev.chrisbanes.haze.glass.hazeGlass

@Immutable
data class TguOverlayBannerState(
  val message: String? = null,
  val onDismiss: () -> Unit = {},
)

/**
 * Global status-banner bridge so [TguModalBottomSheet] (which runs in its own Android Dialog window)
 * always renders active [statusBanner] notifications above the sheet instead of being covered behind it.
 */
val LocalTguOverlayBanner = compositionLocalOf { TguOverlayBannerState() }

@Immutable
data class GlassNavTab(
  val id: String,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
)

@Immutable
data class GlassSubTab(
  val id: String,
  val label: String,
  val icon: ImageVector,
  val badgeCount: Int = 0,
  val unselectedIcon: ImageVector = icon,
)

enum class TguLayoutMode(val label: String, val subtitle: String) {
  AUTO("自动适配", "根据屏幕宽度自动切换列数"),
  COMPACT_GRID("双列紧凑", "紧凑 Bento 卡片栅格"),
  RELAXED_LIST("单列舒展", "宽幅舒展单列排布"),
}

enum class ShieldHealthState {
  OK,
  WARNING,
  ERROR,
}

/** Resolves effective grid column count from screen width and user layout preference. */
fun resolveAdaptiveColumns(maxWidth: Dp, layoutMode: TguLayoutMode): Int = when (layoutMode) {
  TguLayoutMode.RELAXED_LIST -> 1
  TguLayoutMode.COMPACT_GRID -> if (maxWidth >= 720.dp) 3 else 2
  TguLayoutMode.AUTO -> when {
    maxWidth >= 760.dp -> 3
    maxWidth >= 360.dp -> 2
    else -> 1
  }
}

@Composable
private fun rememberPillSurfaceModifiers(
  pillShape: RoundedCornerShape,
  tier: VisualPerformanceTier,
  hazeState: HazeState?,
  isDark: Boolean,
  highBlurDp: Dp,
  refractionStrength: Float,
  chromaticStrength: Float,
): Pair<Modifier, Brush> {
  val surfaceContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
  val outlineVariant = MaterialTheme.colorScheme.outlineVariant
  val surfaceTint = remember(isDark, surfaceContainerHigh, tier) {
    when (tier) {
      VisualPerformanceTier.HIGH -> if (isDark) surfaceContainerHigh.copy(alpha = 0.56f) else Color.White.copy(alpha = 0.72f)
      VisualPerformanceTier.BALANCED -> surfaceContainerHigh.copy(alpha = if (isDark) 0.78f else 0.86f)
      VisualPerformanceTier.LITE -> surfaceContainerHigh.copy(alpha = 0.98f)
    }
  }
  val fallbackSurface = remember(isDark, surfaceContainerHigh) {
    surfaceContainerHigh.copy(alpha = if (isDark) 0.92f else 0.96f)
  }
  val rimBrush = remember(isDark, outlineVariant, tier) {
    Brush.verticalGradient(
      colors = if (tier == VisualPerformanceTier.LITE) {
        listOf(outlineVariant.copy(alpha = 0.65f), outlineVariant.copy(alpha = 0.45f))
      } else if (isDark) {
        listOf(
          Color.White.copy(alpha = 0.34f),
          Color.White.copy(alpha = 0.08f),
          Color.White.copy(alpha = 0.16f),
        )
      } else {
        listOf(
          Color.White.copy(alpha = 0.88f),
          Color.White.copy(alpha = 0.28f),
          outlineVariant.copy(alpha = 0.40f),
        )
      },
    )
  }

  val bgMod = if (tier.supportsNavBarGlass && hazeState != null) {
    val style = remember(isDark, surfaceTint, fallbackSurface, pillShape, tier, highBlurDp, refractionStrength, chromaticStrength) {
      GlassStyle.clear.then {
        shape(pillShape)
        surfaceProfile(SurfaceProfile.Squircle)
        optics {
          if (tier.supportsFullNavRefraction) {
            copy(
              refractionStrength = refractionStrength,
              refractionHeightFraction = 0.32f,
              refractionDisplacement = 10.dp,
              blurRadius = OpticalSizeValue.Fixed(highBlurDp),
              refractionDetailIntensity = 0.35f,
            )
          } else {
            copy(
              refractionStrength = 0f,
              refractionDisplacement = 0.dp,
              blurRadius = OpticalSizeValue.Fixed(8.dp),
            )
          }
        }
        specularIntensity(if (tier.supportsFullNavRefraction) 0.75f else 0.22f)
        if (tier.supportsFullNavRefraction) {
          chromaticAberrationMode(ChromaticAberrationMode.Full)
          chromaticAberrationStrength(chromaticStrength)
          chromaMultiplier(1.08f)
        } else {
          chromaticAberrationStrength(0f)
        }
        tint(surfaceTint)
        fallbackColor(fallbackSurface)
      }
    }
    Modifier.hazeGlass(
      input = HazeInput.Sources(hazeState),
      style = style,
    )
  } else {
    Modifier.background(surfaceTint, pillShape)
  }
  return bgMod to rimBrush
}

@Immutable
private data class FloatingPillItem(
  val id: String,
  val label: String,
  val contentDescription: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val showBadgeDot: Boolean = false,
)

/**
 * Shared global floating liquid-glass pill navigation dock used by both [FloatingGlassNavBar]
 * and [FloatingSubTabBar]. Keeps geometry, Haze 2.2.0 refraction/rim optics, three-tier
 * [VisualPerformanceTier] degradation, and selected-only horizontal label expansion 100% unified.
 */
@Composable
private fun FloatingGlassPillBar(
  items: List<FloatingPillItem>,
  selectedItemId: String,
  onSelectItem: (Int, FloatingPillItem) -> Unit,
  hazeState: HazeState,
  modifier: Modifier = Modifier,
) {
  if (items.isEmpty()) return
  val view = LocalView.current
  val tier = LocalTguPerformanceTier.current
  val pillShape = remember { RoundedCornerShape(32.dp) }
  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val (glassBgMod, rimBrush) = rememberPillSurfaceModifiers(
    pillShape = pillShape,
    tier = tier,
    hazeState = hazeState,
    isDark = isDark,
    highBlurDp = 12.dp,
    refractionStrength = 0.35f,
    chromaticStrength = 0.08f,
  )
  val navExpandSpec = remember { tween<IntSize>(durationMillis = 160, easing = FastOutSlowInEasing) }
  val navScaleSpec = remember { tween<Float>(durationMillis = 150, easing = FastOutSlowInEasing) }
  val navColorSpec = remember { tween<Color>(durationMillis = 140, easing = FastOutSlowInEasing) }
  val labelEnter = remember(navExpandSpec) {
    fadeIn(animationSpec = tween(120, easing = FastOutSlowInEasing)) +
      expandHorizontally(animationSpec = navExpandSpec, expandFrom = Alignment.Start)
  }
  val labelExit = remember(navExpandSpec) {
    fadeOut(animationSpec = tween(100, easing = FastOutSlowInEasing)) +
      shrinkHorizontally(animationSpec = navExpandSpec, shrinkTowards = Alignment.Start)
  }

  val isCompactMultiTab = items.size >= 5
  val outerHorizontalPadding = if (isCompactMultiTab) 10.dp else 16.dp
  val pillHorizontalPadding = if (isCompactMultiTab) 5.dp else 7.dp
  val itemSpacing = if (isCompactMultiTab) 2.dp else 3.dp
  val selectedHorizontalPadding = if (isCompactMultiTab) 12.dp else 15.dp
  val unselectedHorizontalPadding = if (isCompactMultiTab) 10.dp else 13.dp

  Box(
    modifier = modifier
      .fillMaxWidth()
      .navigationBarsPadding()
      .padding(horizontal = outerHorizontalPadding, vertical = 12.dp),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      modifier = Modifier
        .clip(pillShape)
        .then(glassBgMod)
        .border(1.dp, rimBrush, pillShape)
        .padding(horizontal = pillHorizontalPadding, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(itemSpacing),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      items.forEachIndexed { index, item ->
        val selected = item.id == selectedItemId
        val activeContainer by animateColorAsState(
          targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.56f else 0.62f)
          } else {
            Color.Transparent
          },
          animationSpec = navColorSpec,
          label = "pill_bg_${item.id}",
        )
        val contentColor by animateColorAsState(
          targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
          } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
          },
          animationSpec = navColorSpec,
          label = "pill_fg_${item.id}",
        )
        val scaleMod = if (tier.supportsExpressiveBounce) {
          val itemScale by animateFloatAsState(
            targetValue = if (selected) 1.02f else 0.98f,
            animationSpec = navScaleSpec,
            label = "pill_scale_${item.id}",
          )
          Modifier.graphicsLayer {
            scaleX = itemScale
            scaleY = itemScale
          }
        } else {
          Modifier
        }

        Row(
          modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .then(scaleMod)
            .clip(CircleShape)
            .background(activeContainer)
            .clickable(
              interactionSource = remember { MutableInteractionSource() },
              indication = null,
            ) {
              if (!selected) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSelectItem(index, item)
              }
            }
            .padding(horizontal = if (selected) selectedHorizontalPadding else unselectedHorizontalPadding, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
              contentDescription = item.contentDescription,
              tint = contentColor,
              modifier = Modifier.size(21.dp),
            )
            if (!selected && item.showBadgeDot) {
              Box(
                modifier = Modifier
                  .align(Alignment.TopEnd)
                  .offset(x = 2.dp, y = (-2).dp)
                  .size(6.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.primary),
              )
            }
          }
          AnimatedVisibility(
            visible = selected,
            enter = labelEnter,
            exit = labelExit,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = item.label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }
  }
}

/**
 * Centered compact floating liquid-glass pill navigation bar powered by Haze 2.2.0
 * with automatic three-tier [VisualPerformanceTier] adaptation.
 */
@Composable
fun FloatingGlassNavBar(
  tabs: List<GlassNavTab>,
  selectedTabId: String,
  onSelectTab: (String) -> Unit,
  hazeState: HazeState,
  modifier: Modifier = Modifier,
) {
  val items = remember(tabs) {
    tabs.map { tab ->
      FloatingPillItem(
        id = tab.id,
        label = tab.label,
        contentDescription = tab.label,
        selectedIcon = tab.selectedIcon,
        unselectedIcon = tab.unselectedIcon,
      )
    }
  }
  FloatingGlassPillBar(
    items = items,
    selectedItemId = selectedTabId,
    onSelectItem = { _, item -> onSelectTab(item.id) },
    hazeState = hazeState,
    modifier = modifier,
  )
}

/**
 * Centered compact floating liquid-glass sub-tab dock for [TguSecondaryScaffold], sharing the
 * exact same pill geometry, optics, and selected-only label expansion as [FloatingGlassNavBar].
 */
@Composable
fun FloatingSubTabBar(
  tabs: List<GlassSubTab>,
  selectedIndex: Int,
  onSelectIndex: (Int) -> Unit,
  hazeState: HazeState,
  modifier: Modifier = Modifier,
) {
  if (tabs.isEmpty()) return
  val clampedIndex = selectedIndex.coerceIn(0, tabs.lastIndex)
  val items = remember(tabs) {
    val compactFive = tabs.size >= 5
    tabs.map { tab ->
      FloatingPillItem(
        id = tab.id,
        label = if (tab.badgeCount > 0 && !compactFive) "${tab.label} (${tab.badgeCount})" else tab.label,
        contentDescription = tab.label,
        selectedIcon = tab.icon,
        unselectedIcon = tab.unselectedIcon,
        showBadgeDot = tab.badgeCount > 0,
      )
    }
  }
  FloatingGlassPillBar(
    items = items,
    selectedItemId = items[clampedIndex].id,
    onSelectItem = { index, _ -> onSelectIndex(index) },
    hazeState = hazeState,
    modifier = modifier,
  )
}

/**
 * Floating liquid-glass status banner matching [FloatingGlassNavBar]'s Haze 2.2.0 refraction
 * and automatically degrading across [VisualPerformanceTier].
 */
@Composable
fun FloatingGlassSnackbar(
  message: String?,
  hazeState: HazeState?,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tier = LocalTguPerformanceTier.current
  val pillShape = remember { RoundedCornerShape(24.dp) }
  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val (glassBgMod, rimBrush) = rememberPillSurfaceModifiers(
    pillShape = pillShape,
    tier = tier,
    hazeState = hazeState,
    isDark = isDark,
    highBlurDp = 14.dp,
    refractionStrength = 0.28f,
    chromaticStrength = 0.06f,
  )

  AnimatedVisibility(
    visible = !message.isNullOrBlank(),
    enter = if (tier == VisualPerformanceTier.LITE) {
      fadeIn(animationSpec = tween(150, easing = FastOutSlowInEasing))
    } else {
      TguMotion.floatingToastEnter()
    },
    exit = if (tier == VisualPerformanceTier.LITE) {
      fadeOut(animationSpec = tween(120, easing = FastOutSlowInEasing))
    } else {
      TguMotion.floatingToastExit()
    },
    modifier = modifier,
  ) {
    val displayText = message.orEmpty()
    Row(
      modifier = Modifier
        .clip(pillShape)
        .then(glassBgMod)
        .border(1.dp, rimBrush, pillShape)
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          onClick = onDismiss,
        )
        .padding(horizontal = 16.dp, vertical = 11.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(
        modifier = Modifier
          .size(7.dp)
          .clip(CircleShape)
          .background(MaterialTheme.colorScheme.primary),
      )
      Text(
        text = displayText,
        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
