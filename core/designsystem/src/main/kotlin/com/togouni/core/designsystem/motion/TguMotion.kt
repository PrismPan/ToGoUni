package com.togouni.core.designsystem.motion

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Unified ToGoUni Motion Engine (V1.3).
 * Centralizes spring physics, effect durations, content transitions, and press/stagger modifiers
 * so every screen, card, sheet, and floating liquid-glass widget shares one cohesive feel.
 */
object TguMotion {

  /** Snappy Q-elastic spring for tactile feedback: press-scale, pills, switches, nav bar. */
  fun <T> spatialSnappy(): FiniteAnimationSpec<T> = spring(
    dampingRatio = 0.62f,
    stiffness = 460f,
  )

  /** Soothing fluid spring for navigation transitions, metric swaps, and list expand/collapse. */
  fun <T> spatialFluid(): FiniteAnimationSpec<T> = spring(
    dampingRatio = 0.78f,
    stiffness = 280f,
  )

  /** Expressive Q-elastic spring for floating liquid-glass overlays, toasts, and card reveals. */
  fun <T> spatialExpressive(): FiniteAnimationSpec<T> = spring(
    dampingRatio = 0.68f,
    stiffness = 230f,
  )

  /** Zero-overshoot soothing spring dedicated to bottom-sheet height settles (eliminates text jitter). */
  fun <T> spatialSheetSettle(): FiniteAnimationSpec<T> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 290f,
  )

  /** Fast easing spec for opacity and color changes (180ms). */
  fun <T> effectsFast(): FiniteAnimationSpec<T> = tween(
    durationMillis = 180,
    easing = FastOutSlowInEasing,
  )

  /** Standard easing spec for calm cross-fades and surface transitions (280ms). */
  fun <T> effectsStandard(): FiniteAnimationSpec<T> = tween(
    durationMillis = 280,
    easing = FastOutSlowInEasing,
  )

  /** Performance-tier-aware effects spec (LITE uses crisp 150ms fast fade). */
  fun <T> effectsSpec(tier: VisualPerformanceTier): FiniteAnimationSpec<T> = when (tier) {
    VisualPerformanceTier.HIGH -> effectsStandard()
    VisualPerformanceTier.BALANCED -> tween(durationMillis = 200, easing = FastOutSlowInEasing)
    VisualPerformanceTier.LITE -> tween(durationMillis = 150, easing = FastOutSlowInEasing)
  }

  /** Performance-tier-aware spatial spec (BALANCED reduces overshoot; LITE uses crisp tween). */
  fun <T> spatialSpec(tier: VisualPerformanceTier): FiniteAnimationSpec<T> = when (tier) {
    VisualPerformanceTier.HIGH -> spatialFluid()
    VisualPerformanceTier.BALANCED -> spring(dampingRatio = 0.92f, stiffness = 360f)
    VisualPerformanceTier.LITE -> tween(durationMillis = 150, easing = FastOutSlowInEasing)
  }

  /** Secondary full-screen page entrance transition gated by performance tier. */
  fun secondaryEnter(tier: VisualPerformanceTier): EnterTransition = when (tier) {
    VisualPerformanceTier.LITE -> fadeIn(animationSpec = tween(150, easing = FastOutSlowInEasing))
    VisualPerformanceTier.BALANCED -> fadeIn(animationSpec = tween(180, easing = FastOutSlowInEasing)) +
      slideInHorizontally(animationSpec = spatialSpec(tier)) { width -> (width * 0.08f).toInt() }
    VisualPerformanceTier.HIGH -> fadeIn(animationSpec = effectsFast()) +
      slideInHorizontally(animationSpec = spatialFluid()) { width -> (width * 0.12f).toInt() } +
      scaleIn(animationSpec = spatialFluid(), initialScale = 0.985f)
  }

  /** Secondary full-screen page exit transition gated by performance tier. */
  fun secondaryExit(tier: VisualPerformanceTier): ExitTransition = when (tier) {
    VisualPerformanceTier.LITE -> fadeOut(animationSpec = tween(140, easing = FastOutSlowInEasing))
    VisualPerformanceTier.BALANCED -> fadeOut(animationSpec = tween(200, easing = FastOutSlowInEasing)) +
      scaleOut(animationSpec = tween(200, easing = FastOutSlowInEasing), targetScale = 0.95f)
    VisualPerformanceTier.HIGH -> fadeOut(animationSpec = tween(220, easing = FastOutSlowInEasing)) +
      scaleOut(animationSpec = tween(220, easing = FastOutSlowInEasing), targetScale = 0.94f)
  }

  /** Top bar title reveal matching Campus Services' horizontal glide + fade. */
  fun titleSwapTransition(): ContentTransform =
    ContentTransform(
      targetContentEnter = fadeIn(animationSpec = effectsFast()) +
        expandHorizontally(animationSpec = spatialSnappy<IntSize>(), expandFrom = Alignment.Start),
      initialContentExit = fadeOut(animationSpec = effectsFast()) +
        shrinkHorizontally(animationSpec = spatialSnappy<IntSize>(), shrinkTowards = Alignment.Start),
      sizeTransform = null,
    )

  /** Bottom tab content transition: direction-aware soothing horizontal parallax + gentle scale + fade. */
  fun tabContentTransition(forward: Boolean = true): ContentTransform {
    val direction = if (forward) 1 else -1
    return ContentTransform(
      targetContentEnter = fadeIn(animationSpec = effectsStandard()) +
        slideInHorizontally(animationSpec = spatialFluid<IntOffset>()) { width ->
          (width * 0.08f * direction).toInt()
        } +
        scaleIn(animationSpec = spatialFluid(), initialScale = 0.982f),
      initialContentExit = fadeOut(animationSpec = effectsFast()) +
        slideOutHorizontally(animationSpec = effectsFast<IntOffset>()) { width ->
          (-width * 0.06f * direction).toInt()
        } +
        scaleOut(animationSpec = effectsFast(), targetScale = 0.988f),
      sizeTransform = null,
    )
  }

  /** Hub sheet sub-tab transition (e.g. Ujing 4 tabs, Chaoxing Todos/Notices, CampusCard 3 tabs). */
  fun hubCategoryTransition(forward: Boolean = true): ContentTransform {
    val direction = if (forward) 1 else -1
    return ContentTransform(
      targetContentEnter = fadeIn(animationSpec = effectsStandard()) +
        slideInHorizontally(animationSpec = spatialFluid<IntOffset>()) { width ->
          (width * 0.12f * direction).toInt()
        } +
        scaleIn(animationSpec = spatialFluid(), initialScale = 0.985f),
      initialContentExit = fadeOut(animationSpec = effectsFast()) +
        slideOutHorizontally(animationSpec = effectsFast<IntOffset>()) { width ->
          (-width * 0.09f * direction).toInt()
        } +
        scaleOut(animationSpec = effectsFast(), targetScale = 0.99f),
      sizeTransform = SizeTransform(clip = false),
    )
  }

  /** In-card metric / mode switch (e.g. Campus Card Balance ↔ Electricity ↔ Turnover). */
  fun metricSwapTransition(): ContentTransform =
    (fadeIn(animationSpec = effectsFast()) +
      slideInVertically(animationSpec = spatialSnappy<IntOffset>()) { it / 5 }) togetherWith
      (fadeOut(animationSpec = effectsFast()) +
        slideOutVertically(animationSpec = effectsFast<IntOffset>()) { -it / 6 })

  /** Icon glyph morph transition (e.g. Health Shield ✓ / ! / ×). */
  fun glyphMorphTransition(): ContentTransform =
    (fadeIn(animationSpec = effectsFast()) +
      scaleIn(animationSpec = spatialSnappy(), initialScale = 0.72f)) togetherWith
      (fadeOut(animationSpec = effectsFast()) +
        scaleOut(animationSpec = effectsFast(), targetScale = 0.72f))

  /** Full-screen overlay (PayCode / AuthCode) enter & exit. */
  fun overlayEnter(): EnterTransition =
    fadeIn(animationSpec = effectsStandard()) +
      scaleIn(animationSpec = spatialExpressive(), initialScale = 0.94f)

  fun overlayExit(): ExitTransition =
    fadeOut(animationSpec = effectsFast()) +
      scaleOut(animationSpec = effectsFast(), targetScale = 0.95f)

  /** Collapsible section (older notices, bills, full-screen footers) — strictly non-bouncy so height changes never jitter sibling layouts. */
  fun expandableEnter(): EnterTransition =
    fadeIn(animationSpec = effectsFast()) +
      expandVertically(animationSpec = spatialSheetSettle<IntSize>(), expandFrom = Alignment.Top)

  fun expandableExit(): ExitTransition =
    fadeOut(animationSpec = effectsFast()) +
      shrinkVertically(animationSpec = spatialSheetSettle<IntSize>(), shrinkTowards = Alignment.Top)

  /** Floating liquid-glass snackbar/toast enter & exit above the nav bar. */
  fun floatingToastEnter(): EnterTransition =
    fadeIn(animationSpec = effectsFast()) +
      slideInVertically(animationSpec = spatialExpressive<IntOffset>()) { it / 2 } +
      scaleIn(animationSpec = spatialExpressive(), initialScale = 0.90f)

  fun floatingToastExit(): ExitTransition =
    fadeOut(animationSpec = effectsFast()) +
      slideOutVertically(animationSpec = effectsFast<IntOffset>()) { it / 3 } +
      scaleOut(animationSpec = effectsFast(), targetScale = 0.92f)

  /** Directional horizontal carousel transition (e.g. Timetable week or weekday switching). */
  fun horizontalCarouselTransition(forward: Boolean): ContentTransform {
    val direction = if (forward) 1 else -1
    return ContentTransform(
      targetContentEnter = fadeIn(animationSpec = effectsStandard()) +
        slideInHorizontally(animationSpec = spatialFluid<IntOffset>()) { width ->
          (width * 0.16f * direction).toInt()
        },
      initialContentExit = fadeOut(animationSpec = effectsFast()) +
        slideOutHorizontally(animationSpec = effectsFast<IntOffset>()) { width ->
          (-width * 0.12f * direction).toInt()
        },
      sizeTransform = SizeTransform(clip = false),
    )
  }

  /** View mode morph transition (e.g. Timetable Week Grid ↔ Day Timeline). */
  fun viewModeSwapTransition(toGrid: Boolean): ContentTransform {
    val direction = if (toGrid) -1 else 1
    return ContentTransform(
      targetContentEnter = fadeIn(animationSpec = effectsStandard()) +
        scaleIn(animationSpec = spatialFluid(), initialScale = 0.965f) +
        slideInHorizontally(animationSpec = spatialFluid<IntOffset>()) { width ->
          (width * 0.08f * direction).toInt()
        },
      initialContentExit = fadeOut(animationSpec = effectsFast()) +
        scaleOut(animationSpec = effectsFast(), targetScale = 0.975f) +
        slideOutHorizontally(animationSpec = effectsFast<IntOffset>()) { width ->
          (-width * 0.06f * direction).toInt()
        },
      sizeTransform = SizeTransform(clip = false),
    )
  }
}

/**
 * Unified spring press-scale clickable modifier with subtle haptic feedback.
 */
fun Modifier.tguBounceClick(
  enabled: Boolean = true,
  pressedScale: Float = 0.965f,
  role: Role? = null,
  hapticEnabled: Boolean = true,
  onClick: () -> Unit,
): Modifier = composed {
  val tier = LocalTguPerformanceTier.current
  val view = LocalView.current
  val interactionSource = remember { MutableInteractionSource() }
  val scaleMod = if (tier.supportsExpressiveBounce) {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
      targetValue = if (pressed && enabled) pressedScale else 1f,
      animationSpec = if (tier == VisualPerformanceTier.HIGH) {
        TguMotion.spatialSnappy()
      } else {
        tween(durationMillis = 120, easing = FastOutSlowInEasing)
      },
      label = "tgu_bounce_scale",
    )
    Modifier.graphicsLayer {
      scaleX = scale
      scaleY = scale
    }
  } else {
    Modifier
  }
  this
    .then(scaleMod)
    .clickable(
      enabled = enabled,
      interactionSource = interactionSource,
      indication = null,
      role = role,
    ) {
      if (hapticEnabled) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
      }
      onClick()
    }
}

/**
 * Gentle staggered entrance reveal for Bento cards and hub items.
 * Fires once per composition instance (capped at 6 staggered slots so long lists stay instant),
 * scales reveal distance by display density, and respects Android's reduce-motion setting
 * as well as [VisualPerformanceTier.LITE].
 */
fun Modifier.tguStaggeredReveal(
  index: Int,
  enabled: Boolean = true,
): Modifier = composed {
  val tier = LocalTguPerformanceTier.current
  if (!enabled || tier == VisualPerformanceTier.LITE) return@composed this
  val context = LocalContext.current
  val reduceMotion = remember(context) {
    runCatching {
      Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f) == 0f
  }
  if (reduceMotion) return@composed this
  val initialOffsetPx = with(LocalDensity.current) { (if (tier == VisualPerformanceTier.BALANCED) 8.dp else 12.dp).toPx() }
  val alpha = remember { Animatable(0f) }
  val translateY = remember(initialOffsetPx) { Animatable(initialOffsetPx) }
  LaunchedEffect(Unit) {
    val slot = index.coerceIn(0, 6)
    if (slot > 0) delay(slot * (if (tier == VisualPerformanceTier.BALANCED) 18L else 28L))
    launch {
      alpha.animateTo(1f, animationSpec = TguMotion.effectsSpec(tier))
    }
    launch {
      translateY.animateTo(
        0f,
        animationSpec = if (tier == VisualPerformanceTier.HIGH) {
          TguMotion.spatialExpressive()
        } else {
          TguMotion.spatialSpec(tier)
        },
      )
    }
  }
  this.graphicsLayer {
    this.alpha = alpha.value
    this.translationY = translateY.value
  }
}
