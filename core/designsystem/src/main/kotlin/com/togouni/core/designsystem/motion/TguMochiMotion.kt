package com.togouni.core.designsystem.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.anim.MochiSpringState
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.anim.MochiTransition
import ui.feice.mochi.anim.ProvideMochiTransition
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiCounterText
import ui.feice.mochi.effect.content.mochiBounce
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.symbol.MochiDiscreteSymbolEffect
import ui.feice.mochi.effect.symbol.MochiIndefiniteSymbolEffect
import ui.feice.mochi.effect.symbol.mochiSymbolEffect
import ui.feice.mochi.navigation.MochiPageTransition
import ui.feice.mochi.theme.MochiTheme

/**
 * Unified 3-tier motion capability policy derived from [VisualPerformanceTier] and Android's
 * system reduce-motion preference ([mochiReduceMotion]):
 * - [VisualPerformanceTier.HIGH]: full Mochi springs, native `MochiTabPageTransition`,
 *   `MochiDepthPush`, numeric digit wheels, symbol effects, press deform, and list placement.
 * - [VisualPerformanceTier.BALANCED]: retains `MochiTabPageTransition`, `MochiDepthPush`,
 *   tag/segment springs, numeric wheels, and lightweight symbol feedback while disabling
 *   high-frequency press deform layers and list placement animations.
 * - [VisualPerformanceTier.LITE] or system reduce-motion: instant cuts, zero offscreen layers.
 */
@Immutable
data class TguMotionPolicy(
  val enablePageMotion: Boolean,
  val enableTabPageTransition: Boolean,
  val enableTagMotion: Boolean,
  val enableNumericWheel: Boolean,
  val enableTextMotion: Boolean,
  val enableSymbolMotion: Boolean,
  val enablePressDeform: Boolean,
  val enableListPlacement: Boolean,
) {
  companion object {
    val Full = TguMotionPolicy(
      enablePageMotion = true,
      enableTabPageTransition = true,
      enableTagMotion = true,
      enableNumericWheel = true,
      enableTextMotion = true,
      enableSymbolMotion = true,
      enablePressDeform = true,
      enableListPlacement = true,
    )

    val Balanced = TguMotionPolicy(
      enablePageMotion = true,
      enableTabPageTransition = true,
      enableTagMotion = true,
      enableNumericWheel = true,
      enableTextMotion = true,
      enableSymbolMotion = true,
      enablePressDeform = false,
      enableListPlacement = false,
    )

    val Reduced = TguMotionPolicy(
      enablePageMotion = false,
      enableTabPageTransition = false,
      enableTagMotion = false,
      enableNumericWheel = false,
      enableTextMotion = false,
      enableSymbolMotion = false,
      enablePressDeform = false,
      enableListPlacement = false,
    )
  }
}

/** Pure, unit-testable resolver mapping [VisualPerformanceTier] + [reduceMotion] to [TguMotionPolicy]. */
fun resolveTguMotionPolicy(
  tier: VisualPerformanceTier,
  reduceMotion: Boolean,
): TguMotionPolicy {
  if (reduceMotion) return TguMotionPolicy.Reduced
  return when (tier) {
    VisualPerformanceTier.HIGH -> TguMotionPolicy.Full
    VisualPerformanceTier.BALANCED -> TguMotionPolicy.Balanced
    VisualPerformanceTier.LITE -> TguMotionPolicy.Reduced
  }
}

/** Pure resolver selecting the root [MochiPageTransition] for [ui.feice.mochi.navigation.MochiNavHost]. */
fun resolveTguNavPageTransition(
  tier: VisualPerformanceTier,
  reduceMotion: Boolean,
): MochiPageTransition =
  if (reduceMotion || tier == VisualPerformanceTier.LITE) {
    MochiPageTransition.MaterialFade
  } else {
    MochiPageTransition.MochiDepthPush
  }

/**
 * Returns true when [text] is a concise single-line numeric readout safe for Mochi's single-line
 * [MochiCounterText] rolling digit wheel (e.g. "¥128.40", "58.72 度", "3.86", "第 8 / 18 周",
 * "待取 3 件"). Long multi-word or multi-line titles return false so they never clip.
 */
fun isTguNumericWheelCandidate(text: String): Boolean {
  if (text.isBlank() || text.length > 16 || '\n' in text) return false
  return text.any { it in '0'..'9' }
}

private val FirstNumberRegex = Regex("-?\\d+(?:\\.\\d+)?")

internal fun extractLeadingNumberOrNull(text: String): Double? =
  FirstNumberRegex.find(text)?.value?.toDoubleOrNull()

/** Reads the active [TguMotionPolicy] from [LocalTguPerformanceTier] and [mochiReduceMotion]. */
@Composable
fun rememberTguMotionPolicy(): TguMotionPolicy {
  val tier = LocalTguPerformanceTier.current
  val reduceMotion = mochiReduceMotion()
  return remember(tier, reduceMotion) {
    resolveTguMotionPolicy(tier = tier, reduceMotion = reduceMotion)
  }
}

/**
 * Unified ToGoUni motion tokens delegated directly to `mochi-compose`'s physics spring engine
 * (`ui.feice.mochi.anim.MochiMotionTokens` & `MochiSprings`) so every page push, tab switch,
 * sheet, control, tag filter, and content transition shares identical velocity-preserving curves.
 */
object TguMochiMotion {
  /** Page push, tab switches, progress bars (critical damping, 0.42s). */
  val page: FiniteAnimationSpec<Float> get() = MochiMotionTokens.Page

  /** Sheet rise, toast, overlay present (0.42s, ζ = 0.86). */
  val present: FiniteAnimationSpec<Float> get() = MochiMotionTokens.Present

  /** Dialogs, badges, small floating popovers (0.36s, ζ = 0.78). */
  val pop: FiniteAnimationSpec<Float> get() = MochiMotionTokens.Pop

  /** Sliders, segmented controls, swipe rows, reorder settle (0.34s, ζ = 0.86). */
  val control: FiniteAnimationSpec<Float> get() = MochiMotionTokens.Control

  /** Dismiss, card height settle, disclosure chevrons (critical damping, 0.28s). */
  val settle: FiniteAnimationSpec<Float> get() = MochiMotionTokens.Settle

  /** Short-range exit / rapid settle (critical damping, 0.16s). */
  val quickSettle: FiniteAnimationSpec<Float> get() = MochiMotionTokens.QuickSettle

  /** Selection highlight & tactile bounce (0.34s, ζ = 0.55). */
  val bounce: FiniteAnimationSpec<Float> get() = MochiMotionTokens.Bounce

  /** Press down / press release tactile feedback. */
  val pressDown: FiniteAnimationSpec<Float> get() = MochiMotionTokens.PressDown
  val pressRelease: FiniteAnimationSpec<Float> get() = MochiMotionTokens.PressRelease

  /** Independent short opacity fades decoupled from spatial springs. */
  val fadeIn: FiniteAnimationSpec<Float> get() = MochiMotionTokens.Fade
  val fadeOut: FiniteAnimationSpec<Float> get() = MochiMotionTokens.FadeOut

  /** Typed Mochi spring specs for offsets, sizes, and colors. */
  val pageOffset: FiniteAnimationSpec<IntOffset> get() = MochiSprings.smooth()
  val controlOffset: FiniteAnimationSpec<IntOffset> get() = MochiSprings.snappy()
  val settleOffset: FiniteAnimationSpec<IntOffset> get() = MochiSprings.crisp()
  val settleSize: FiniteAnimationSpec<IntSize> get() = MochiSprings.crisp()
  val controlColor: FiniteAnimationSpec<Color> get() = MochiSprings.snappy()

  /** Default synchronized spatial + fade transition for list disclosures & container changes. */
  val defaultTransition: MochiTransition get() = MochiTransition.Default

  /** Smooth depth-fade transition for timetable week/section switching without dual-slide jank. */
  fun horizontalCarouselTransition(@Suppress("UNUSED_PARAMETER") forward: Boolean): ContentTransform =
    ContentTransform(
      targetContentEnter = scaleIn(initialScale = 0.985f, animationSpec = quickSettle) + fadeIn(fadeIn),
      initialContentExit = fadeOut(fadeOut),
      sizeTransform = SizeTransform(clip = false),
    )

  /** Subtle cross-fade for top bar title swaps. */
  fun titleSwapTransition(): ContentTransform =
    ContentTransform(
      targetContentEnter = fadeIn(fadeIn) + slideInVertically(settleOffset) { it / 6 },
      initialContentExit = fadeOut(fadeOut) + slideOutVertically(settleOffset) { -it / 8 },
      sizeTransform = SizeTransform(clip = false),
    )

  /** Compact scale + fade morph for status badge glyph changes. */
  fun glyphMorphTransition(): ContentTransform =
    (scaleIn(initialScale = 0.82f, animationSpec = pop) + fadeIn(fadeIn))
      .togetherWith(scaleOut(targetScale = 0.82f, animationSpec = quickSettle) + fadeOut(fadeOut))

  /** Direction-aware Mochi spring content transform for Tag / Segment / Filter transitions. */
  fun segmentTransform(
    direction: Int,
    allowScale: Boolean = true,
    clip: Boolean = false,
  ): ContentTransform {
    val enter = if (direction != 0) {
      slideInHorizontally(controlOffset) { width -> direction * (width / 10).coerceIn(18, 72) } +
        fadeIn(fadeIn)
    } else if (allowScale) {
      scaleIn(initialScale = 0.985f, animationSpec = settle) + fadeIn(fadeIn)
    } else {
      fadeIn(fadeIn)
    }
    val exit = if (direction != 0) {
      slideOutHorizontally(settleOffset) { width -> -direction * (width / 12).coerceIn(14, 56) } +
        fadeOut(fadeOut)
    } else {
      fadeOut(fadeOut)
    }
    return ContentTransform(
      targetContentEnter = enter,
      initialContentExit = exit,
      sizeTransform = SizeTransform(clip = clip),
    )
  }

  /** Level-2 <-> Level-3 sub-page spring push/pop transition inside secondary workbenches. */
  fun subPageTransform(
    forward: Boolean,
    clip: Boolean = false,
  ): ContentTransform {
    val dir = if (forward) 1 else -1
    return ContentTransform(
      targetContentEnter = slideInHorizontally(pageOffset) { width -> dir * (width / 5) } + fadeIn(fadeIn),
      initialContentExit = slideOutHorizontally(settleOffset) { width -> -dir * (width / 6) } + fadeOut(fadeOut),
      sizeTransform = SizeTransform(clip = clip),
    )
  }
}

/**
 * Direction-aware Mochi spring switcher for Tag / SegmentedControl / Filter / Question views.
 * Automatically short-circuits to direct rendering with zero overhead when [TguMotionPolicy.enableTagMotion]
 * is false (`LITE` tier or system reduce-motion), and keeps `clip = false` by default so full-bleed
 * elastic rows and controls never hit an artificial bounding box.
 */
@Composable
fun <T> TguMochiSegmentContent(
  targetState: T,
  modifier: Modifier = Modifier,
  direction: Int = 0,
  directionProvider: ((initialState: T, targetState: T) -> Int)? = null,
  allowScale: Boolean = true,
  clip: Boolean = false,
  contentAlignment: Alignment = Alignment.TopStart,
  contentKey: (T) -> Any? = { it },
  label: String = "tgu_mochi_segment",
  content: @Composable (T) -> Unit,
) {
  val policy = rememberTguMotionPolicy()
  if (!policy.enableTagMotion) {
    content(targetState)
    return
  }
  AnimatedContent(
    targetState = targetState,
    modifier = modifier,
    transitionSpec = {
      val resolvedDir = directionProvider?.invoke(initialState, this.targetState) ?: direction
      TguMochiMotion.segmentTransform(direction = resolvedDir, allowScale = allowScale, clip = clip)
    },
    contentAlignment = contentAlignment,
    label = label,
    contentKey = contentKey,
  ) { state ->
    content(state)
  }
}

/**
 * Pure Mochi physics spring transition for Level-2 <-> Level-3 sub-pages inside secondary workbenches
 * (e.g. Chaoxing homework detail, course chapters, library seat picker).
 */
@Composable
fun <T> TguMochiSubPageTransition(
  targetState: T,
  isForward: (initialState: T, targetState: T) -> Boolean,
  modifier: Modifier = Modifier,
  clip: Boolean = false,
  contentKey: (T) -> Any? = { it },
  label: String = "tgu_mochi_subpage",
  content: @Composable (T) -> Unit,
) {
  val policy = rememberTguMotionPolicy()
  if (!policy.enablePageMotion) {
    content(targetState)
    return
  }
  AnimatedContent(
    targetState = targetState,
    modifier = modifier,
    transitionSpec = {
      TguMochiMotion.subPageTransform(
        forward = isForward(initialState, this.targetState),
        clip = clip,
      )
    },
    label = label,
    contentKey = contentKey,
  ) { state ->
    content(state)
  }
}

/**
 * Unified Mochi spring vertical expand/collapse host for accordions, filter drawers, inline alerts,
 * and conditional forms. Zero animation overhead when [TguMotionPolicy.enableTagMotion] is false.
 */
@Composable
fun TguMochiExpandable(
  visible: Boolean,
  modifier: Modifier = Modifier,
  label: String = "tgu_mochi_expandable",
  content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
  val policy = rememberTguMotionPolicy()
  AnimatedVisibility(
    visible = visible,
    modifier = modifier,
    enter = if (policy.enableTagMotion) {
      expandVertically(
        animationSpec = TguMochiMotion.settleSize,
        expandFrom = Alignment.Top,
      ) + fadeIn(TguMochiMotion.fadeIn)
    } else {
      fadeIn(snap())
    },
    exit = if (policy.enableTagMotion) {
      shrinkVertically(
        animationSpec = TguMochiMotion.settleSize,
        shrinkTowards = Alignment.Top,
      ) + fadeOut(TguMochiMotion.fadeOut)
    } else {
      fadeOut(snap())
    },
    label = label,
    content = content,
  )
}

/**
 * Flicker-free Mochi text transition for top bar titles, contextual summaries, and non-numeric
 * headlines. Never calls Mochi 0.7.0's `MochiBlurText` (eliminating blur-crossfade 1-frame jumps).
 */
@Composable
fun TguMochiTextSwap(
  text: String,
  modifier: Modifier = Modifier,
  style: TextStyle = MochiTheme.textStyles.body,
  color: Color = MochiTheme.colorScheme.onSurface,
  maxLines: Int = 1,
  softWrap: Boolean = maxLines > 1,
  overflow: TextOverflow = TextOverflow.Ellipsis,
  contentAlignment: Alignment = Alignment.CenterStart,
  label: String = "tgu_mochi_text_swap",
) {
  val policy = rememberTguMotionPolicy()
  if (!policy.enableTextMotion) {
    Text(
      text = text,
      style = style,
      color = color,
      maxLines = maxLines,
      softWrap = softWrap,
      overflow = overflow,
      modifier = modifier,
    )
    return
  }
  AnimatedContent(
    targetState = text,
    modifier = modifier,
    transitionSpec = { TguMochiMotion.titleSwapTransition() },
    contentAlignment = contentAlignment,
    label = label,
  ) { value ->
    Text(
      text = value,
      style = style,
      color = color,
      maxLines = maxLines,
      softWrap = softWrap,
      overflow = overflow,
    )
  }
}

/**
 * Safe Mochi numeric readout built on native [MochiCounterText] (rolling `MochiDigitWheel` for
 * digits `'0'..'9'`). Automatically:
 * - Uses [MochiCounterText] for concise single-line numeric strings (balances, kWh, GPA, counts,
 *   week labels, countdowns) in `HIGH`/`BALANCED` tiers with direction inferred from numeric delta.
 * - Falls back to [TguMochiTextSwap] (or static [Text]) for non-numeric / long / multi-line strings
 *   or when `LITE` / system reduce-motion is active, avoiding any truncation or cold-start jitter.
 */
@Composable
fun TguMochiNumericText(
  text: String,
  modifier: Modifier = Modifier,
  style: TextStyle = MochiTheme.textStyles.displaySmall,
  color: Color = MochiTheme.colorScheme.onSurface,
  maxLines: Int = 2,
  overflow: TextOverflow = TextOverflow.Ellipsis,
  contentAlignment: Alignment = Alignment.Center,
  allowTextSwapFallback: Boolean = true,
) {
  val policy = rememberTguMotionPolicy()
  val useWheel = policy.enableNumericWheel && isTguNumericWheelCandidate(text)
  if (!useWheel) {
    if (allowTextSwapFallback && policy.enableTextMotion) {
      TguMochiTextSwap(
        text = text,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        softWrap = maxLines > 1,
        overflow = overflow,
        contentAlignment = contentAlignment,
        label = "tgu_numeric_fallback",
      )
    } else {
      Text(
        text = text,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        softWrap = maxLines > 1,
        overflow = overflow,
      )
    }
    return
  }

  var previousNumber by remember { mutableStateOf(extractLeadingNumberOrNull(text)) }
  var direction by remember { mutableIntStateOf(1) }
  val currentNumber = extractLeadingNumberOrNull(text)
  LaunchedEffect(text) {
    val prev = previousNumber
    val curr = currentNumber
    if (prev != null && curr != null && curr != prev) {
      direction = if (curr > prev) 1 else -1
    }
    previousNumber = curr
  }

  MochiCounterText(
    text = text,
    direction = direction,
    modifier = modifier,
    color = color,
    style = style,
  )
}

/** Tier-gated native Mochi elastic press deformation (active in [VisualPerformanceTier.HIGH]). */
@Composable
fun Modifier.tguMochiPressDeform(enabled: Boolean = true): Modifier {
  val policy = rememberTguMotionPolicy()
  return if (enabled && policy.enablePressDeform) {
    this.mochiPressDeform()
  } else {
    this
  }
}

/** Tier-gated native Mochi spring bounce triggered whenever [trigger] changes. */
@Composable
fun Modifier.tguMochiBounce(
  trigger: Any?,
  enabled: Boolean = true,
): Modifier {
  val policy = rememberTguMotionPolicy()
  return if (enabled && policy.enableSymbolMotion && trigger != null) {
    this.mochiBounce(trigger = trigger)
  } else {
    this
  }
}

/** Tier-gated native Mochi discrete symbol effect (Bounce / Wiggle / Rotate / Scale / Pulse). */
@Composable
fun Modifier.tguMochiSymbolEffect(
  effect: MochiDiscreteSymbolEffect,
  trigger: Any?,
  enabled: Boolean = true,
): Modifier {
  val policy = rememberTguMotionPolicy()
  return if (enabled && policy.enableSymbolMotion && trigger != null) {
    this.mochiSymbolEffect(effect = effect, trigger = trigger)
  } else {
    this
  }
}

/** Tier-gated native Mochi indefinite symbol effect (Rotate / Pulse / Breathe while active). */
@Composable
fun Modifier.tguMochiSymbolEffect(
  effect: MochiIndefiniteSymbolEffect,
  active: Boolean,
  enabled: Boolean = true,
): Modifier {
  val policy = rememberTguMotionPolicy()
  return if (enabled && policy.enableSymbolMotion) {
    this.mochiSymbolEffect(effect = effect, isActive = active)
  } else {
    this
  }
}

/** Smooth Mochi spring rotation (`0f` collapsed -> `180f` expanded) for disclosure chevrons. */
@Composable
fun rememberTguChevronRotation(expanded: Boolean): Float {
  val policy = rememberTguMotionPolicy()
  val target = if (expanded) 180f else 0f
  if (!policy.enableSymbolMotion) return target
  val rotation by animateFloatAsState(
    targetValue = target,
    animationSpec = TguMochiMotion.settle,
    label = "tgu_chevron_rotation",
  )
  return rotation
}

/** Remembers a velocity-preserving [MochiSpringState] for interruptible gesture/state animations. */
@Composable
fun rememberTguSpringState(initialValue: Float): MochiSpringState =
  remember { MochiSpringState(initialValue) }

/** Scopes a synchronized [MochiTransition] to sibling animating elements. */
@Composable
fun ProvideTguTransition(
  transition: MochiTransition = TguMochiMotion.defaultTransition,
  content: @Composable () -> Unit,
) {
  ProvideMochiTransition(transition = transition, content = content)
}
