package com.togouni.core.designsystem.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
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
  val enableGlobalTextMotion: Boolean,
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
      enableGlobalTextMotion = true,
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
      enableGlobalTextMotion = false,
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
      enableGlobalTextMotion = false,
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

private val DateOrFullTimestampRegex = Regex("""\d{4}[-/.年]\d{1,2}|\d{1,2}:\d{2}:\d{2}|\d{1,2}:\d{2}\s*[-–—~]\s*\d{1,2}:\d{2}""")

/**
 * Computes approximate half-width visual units (`CJK / full-width = 2`, `ASCII = 1`) so typography
 * layout budgets and wheel routing remain consistent across Chinese and Latin/numeric strings.
 */
fun tguVisualTextUnits(text: String): Int {
  var units = 0
  for (ch in text) {
    units += if (isTguWideGlyph(ch)) 2 else 1
  }
  return units
}

private fun isTguWideGlyph(ch: Char): Boolean {
  val code = ch.code
  return code in 0x4E00..0x9FFF ||
    code in 0x3400..0x4DBF ||
    code in 0x3000..0x303F ||
    code in 0xFF00..0xFFEF
}

/**
 * Returns true ONLY when [text] is a compact single-line live numeric readout safe for Mochi's
 * non-wrapping [MochiCounterText] digit wheel (e.g. `"¥128.40"`, `"58.72 度"`, `"3.86"`,
 * `"第 8 / 18 周"`, `"待取 3 件"`, `"68 间空闲"`, `"周一 08:20"`, `"总分 95.5"`).
 *
 * Strictly rejects CJK titles containing years/sections (e.g. `"《大学生健康教育（2026秋）》"`),
 * parenthesized course titles (`"高等数学C(理三1)"`), campus building addresses
 * (`"东区 第二公共教学楼 A217"`), and full dates/timestamps (`"2027-01-11"`, `"08:18:08"`) so
 * [MochiCounterText] can never overflow or collide glyphs inside constrained slots.
 */
fun isTguNumericWheelCandidate(text: String): Boolean {
  if (text.isBlank() || '\n' in text) return false
  if (!text.any { it in '0'..'9' }) return false
  if (
    '《' in text || '》' in text ||
    '（' in text || '）' in text ||
    '(' in text || ')' in text
  ) {
    return false
  }
  if (DateOrFullTimestampRegex.containsMatchIn(text)) return false
  var cjkCount = 0
  var visualUnits = 0
  for (ch in text) {
    if (isTguWideGlyph(ch)) {
      cjkCount++
      visualUnits += 2
    } else {
      visualUnits += 1
    }
  }
  return cjkCount <= 4 && visualUnits <= 14
}

/**
 * Returns true only when [text] is a compact numeric wheel candidate AND its conservative
 * single-line width fits inside [maxWidthPx] (`Int.MAX_VALUE` = unbounded). Mochi's
 * [MochiCounterText] places each character cell inside a standard `Row` without marquee,
 * ellipsis, or auto-sizing; gating on [maxWidthPx] prevents trailing characters from stacking on
 * the right edge in constrained list rows, filter capsules, status chips, or Hero stages.
 */
fun shouldUseTguNumericWheel(
  text: String,
  enableNumericWheel: Boolean,
  measuredWidthPx: Int,
  maxWidthPx: Int,
): Boolean {
  if (!enableNumericWheel || !isTguNumericWheelCandidate(text)) return false
  if (maxWidthPx == Int.MAX_VALUE) return true
  if (maxWidthPx <= 0 || measuredWidthPx < 0) return false
  val conservativeWidthPx = ceil(measuredWidthPx * 1.04f).toInt() + 4
  return conservativeWidthPx <= maxWidthPx
}

private val FirstNumberRegex = Regex("-?\\d+(?:\\.\\d+)?")

internal fun extractLeadingNumberOrNull(text: String): Double? =
  FirstNumberRegex.find(text)?.value?.toDoubleOrNull()

/**
 * Extracts a stable structural template by stripping digits, numeric separators, signs, and spaces
 * so homologous numeric readouts (e.g. "¥128.40" -> "¥108.40", "68 间空闲" -> "42 间空闲",
 * "总分 95" -> "总分 95.5") share one wheel slot key, whereas structurally different transitions
 * (e.g. "第3章作业" -> "总分 95.0" or "定积分测试题" -> "总分 95.0") produce distinct slot keys and
 * animate cleanly through the unified spring text swap instead of unmounting/dropping animation.
 */
fun resolveTguTextMotionSlotKey(
  text: String,
  enableNumericWheel: Boolean,
): String {
  if (enableNumericWheel && isTguNumericWheelCandidate(text)) {
    val template = buildString(text.length) {
      for (ch in text) {
        if (ch !in '0'..'9' && ch != '.' && ch != ',' && ch != '-' && ch != '+' && !ch.isWhitespace()) {
          append(ch)
        }
      }
    }
    return "wheel:$template"
  }
  return "swap:$text"
}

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

  /**
   * Pixel-calibrated critically damped spring for small fallback `HorizontalPager` hosts
   * (`visibilityThreshold = 1f` px instead of unit-normalized `0.001f`), preventing 300–500ms
   * invisible sub-pixel tails where `isScrollInProgress` lingers and cancels rapid taps.
   */
  val pagerScroll: FiniteAnimationSpec<Float> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 240f,
    visibilityThreshold = 1f,
  )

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

  /** Subtle spring cross-fade for top bar title swaps and general Chinese/mixed text transitions. */
  fun titleSwapTransition(direction: Int = 1): ContentTransform {
    val dir = if (direction >= 0) 1 else -1
    return ContentTransform(
      targetContentEnter = fadeIn(fadeIn) +
        scaleIn(initialScale = 0.965f, animationSpec = settle) +
        slideInVertically(settleOffset) { h -> dir * (h / 5).coerceIn(4, 18) },
      initialContentExit = fadeOut(fadeOut) +
        scaleOut(targetScale = 0.965f, animationSpec = quickSettle) +
        slideOutVertically(settleOffset) { h -> -dir * (h / 6).coerceIn(3, 14) },
      sizeTransform = SizeTransform(clip = false),
    )
  }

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
 * Flicker-free single-line adaptive marquee text that stays 100% static (zero animation, zero
 * offscreen layer, preserving [contentAlignment]) whenever [text] fits inside its container, and
 * smoothly glides with soft feathered edges (`BlendMode.DstIn`) only when [text] overflows.
 *
 * Unlike Mochi 0.7.0's `MochiMarqueeText` (which internally wraps content in `MochiBlurCrossfade`
 * and forces `CenterStart`), this primitive never triggers 480ms blur-scale jumps, never changes
 * outer layout height/width, and automatically degrades to crisp `TextOverflow.Ellipsis` in
 * [VisualPerformanceTier.LITE] or system reduce-motion mode.
 */
@Composable
fun TguMochiMarqueeText(
  text: String,
  modifier: Modifier = Modifier,
  style: TextStyle = MochiTheme.textStyles.body,
  color: Color = MochiTheme.colorScheme.onSurface,
  contentAlignment: Alignment = Alignment.CenterStart,
  enabled: Boolean = true,
  fadeStart: Dp = 6.dp,
  fadeEnd: Dp = 12.dp,
  velocity: Dp = 30.dp,
  initialDelayMillis: Int = 1_200,
  repeatDelayMillis: Int = 1_500,
) {
  val policy = rememberTguMotionPolicy()
  if (!enabled || !policy.enableTagMotion) {
    Text(
      text = text,
      modifier = modifier,
      style = style,
      color = color,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )
    return
  }

  var containerWidthPx by remember { mutableIntStateOf(0) }
  var contentWidthPx by remember(text) { mutableIntStateOf(0) }
  val isOverflowing = containerWidthPx > 0 && contentWidthPx > containerWidthPx + 1

  val fadeModifier = if (isOverflowing) {
    Modifier
      .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
      .drawWithContent {
        drawContent()
        val w = size.width
        val h = size.height
        val startPx = fadeStart.toPx().coerceAtMost(w * 0.25f)
        val endPx = fadeEnd.toPx().coerceAtMost(w * 0.35f)
        if (startPx > 0f) {
          drawRect(
            brush = Brush.horizontalGradient(
              colors = listOf(Color.Transparent, Color.Black),
              startX = 0f,
              endX = startPx,
            ),
            topLeft = Offset.Zero,
            size = Size(startPx, h),
            blendMode = BlendMode.DstIn,
          )
        }
        if (endPx > 0f) {
          drawRect(
            brush = Brush.horizontalGradient(
              colors = listOf(Color.Black, Color.Transparent),
              startX = w - endPx,
              endX = w,
            ),
            topLeft = Offset(w - endPx, 0f),
            size = Size(endPx, h),
            blendMode = BlendMode.DstIn,
          )
        }
      }
  } else {
    Modifier
  }

  Box(
    modifier = modifier
      .onSizeChanged { containerWidthPx = it.width }
      .then(fadeModifier),
    contentAlignment = if (isOverflowing) Alignment.CenterStart else contentAlignment,
  ) {
    BasicText(
      text = text,
      style = style.copy(color = color),
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Clip,
      onTextLayout = { result -> contentWidthPx = result.size.width },
      modifier = Modifier
        .then(if (isOverflowing) Modifier.padding(start = 2.dp) else Modifier)
        .basicMarquee(
          iterations = Int.MAX_VALUE,
          repeatDelayMillis = repeatDelayMillis,
          initialDelayMillis = initialDelayMillis,
          spacing = MarqueeSpacing(28.dp),
          velocity = velocity,
        ),
    )
  }
}

/**
 * Unified flicker-free Mochi animated text primitive covering BOTH Chinese/general copy and
 * numeric readouts inside a single stable `AnimatedContent` host:
 * - When [enableNumericWheel] is true and consecutive values share the same compact numeric
 *   template (e.g. `"¥128.40"` -> `"¥108.40"`, `"68 间空闲"` -> `"42 间空闲"`), the slot stays
 *   mounted and rolls digits smoothly through Mochi's native [MochiCounterText] (`MochiDigitWheel`).
 * - Whenever text changes between arbitrary Chinese strings OR crosses between non-numeric titles
 *   and numeric readouts, the slot key changes inside the SAME host and triggers
 *   [TguMochiMotion.titleSwapTransition], eliminating branch-switch animation dropouts.
 * - Supports Mochi's native [minFontScale] (`MochiScaleAutoSize`) for responsive Hero headlines
 *   and [marqueeOnOverflow] ([TguMochiMarqueeText]) for constrained single-line value slots.
 * - Never calls Mochi 0.7.0's `MochiBlurText`, keeping zero blur-scale jumps on initial mount.
 */
@Composable
fun TguMochiAnimatedText(
  text: String,
  modifier: Modifier = Modifier,
  style: TextStyle = MochiTheme.textStyles.body,
  color: Color = MochiTheme.colorScheme.onSurface,
  maxLines: Int = Int.MAX_VALUE,
  softWrap: Boolean = maxLines > 1,
  overflow: TextOverflow = TextOverflow.Ellipsis,
  contentAlignment: Alignment = Alignment.CenterStart,
  enableNumericWheel: Boolean = false,
  globalTierOnly: Boolean = false,
  minFontScale: Float = 1f,
  marqueeOnOverflow: Boolean = false,
  maxWidthHint: Dp = Dp.Unspecified,
  label: String = "tgu_mochi_animated_text",
) {
  val policy = rememberTguMotionPolicy()
  val activeTextMotion = if (globalTierOnly) policy.enableGlobalTextMotion else policy.enableTextMotion
  val useMarquee = marqueeOnOverflow && maxLines == 1 && !softWrap
  if (!activeTextMotion) {
    if (useMarquee) {
      TguMochiMarqueeText(
        text = text,
        modifier = modifier,
        style = style,
        color = color,
        contentAlignment = contentAlignment,
        enabled = policy.enableTagMotion,
      )
    } else {
      Text(
        text = text,
        style = style,
        color = color,
        maxLines = maxLines,
        softWrap = softWrap,
        overflow = overflow,
        minFontScale = minFontScale,
        modifier = modifier,
      )
    }
    return
  }

  val allowWheel = enableNumericWheel && policy.enableNumericWheel
  if (allowWheel) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val wheelStyle = remember(style) {
      if (style.fontFeatureSettings != null) style else style.copy(fontFeatureSettings = "tnum")
    }
    val observedMaxWidthPx = remember { mutableIntStateOf(Int.MAX_VALUE) }
    val hintMaxWidthPx = if (maxWidthHint != Dp.Unspecified && maxWidthHint > 0.dp) {
      with(density) { maxWidthHint.roundToPx() }
    } else {
      Int.MAX_VALUE
    }
    val availableMaxWidthPx = minOf(hintMaxWidthPx, observedMaxWidthPx.intValue)
    val effectiveAllowWheel = remember(text, wheelStyle, availableMaxWidthPx, textMeasurer) {
      if (!isTguNumericWheelCandidate(text)) {
        false
      } else if (availableMaxWidthPx == Int.MAX_VALUE) {
        true
      } else {
        val measuredWidth = textMeasurer.measure(
          text = AnnotatedString(text),
          style = wheelStyle,
          maxLines = 1,
          softWrap = false,
        ).size.width
        shouldUseTguNumericWheel(
          text = text,
          enableNumericWheel = true,
          measuredWidthPx = measuredWidth,
          maxWidthPx = availableMaxWidthPx,
        )
      }
    }
    TguBoundedWidthObserverBox(
      modifier = modifier,
      contentAlignment = contentAlignment,
      maxWidthPxState = observedMaxWidthPx,
    ) {
      TguMochiAnimatedTextHost(
        text = text,
        modifier = Modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        softWrap = softWrap,
        overflow = overflow,
        contentAlignment = contentAlignment,
        allowWheel = effectiveAllowWheel,
        useMarquee = useMarquee,
        enableMarqueeMotion = policy.enableTagMotion,
        minFontScale = minFontScale,
        label = label,
      )
    }
    return
  }

  TguMochiAnimatedTextHost(
    text = text,
    modifier = modifier,
    style = style,
    color = color,
    maxLines = maxLines,
    softWrap = softWrap,
    overflow = overflow,
    contentAlignment = contentAlignment,
    allowWheel = false,
    useMarquee = useMarquee,
    enableMarqueeMotion = policy.enableTagMotion,
    minFontScale = minFontScale,
    label = label,
  )
}

/**
 * Intrinsics-safe single-pass [Layout] wrapper that observes the incoming bounded `constraints.maxWidth`
 * without using `SubcomposeLayout` / `BoxWithConstraints`. Supports all 4 intrinsic measurement
 * queries so [TguMochiAnimatedText] works safely inside `ButtonRowMeasurePolicy` (`MochiDropdown`,
 * `MochiPopoverButton`, `MochiButton`), `MochiListRow`, and `IntrinsicSize.Min`/`Max` containers.
 */
@Composable
private fun TguBoundedWidthObserverBox(
  modifier: Modifier,
  contentAlignment: Alignment,
  maxWidthPxState: MutableIntState,
  content: @Composable () -> Unit,
) {
  val measurePolicy = remember(contentAlignment, maxWidthPxState) {
    object : MeasurePolicy {
      override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
      ): MeasureResult {
        if (!isLookingAhead) {
          val boundedMaxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
          Snapshot.withoutReadObservation {
            if (maxWidthPxState.intValue != boundedMaxWidth) {
              maxWidthPxState.intValue = boundedMaxWidth
            }
          }
        }
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        val width = (placeables.maxOfOrNull { it.width } ?: 0)
          .coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (placeables.maxOfOrNull { it.height } ?: 0)
          .coerceIn(constraints.minHeight, constraints.maxHeight)
        return layout(width, height) {
          val containerSize = IntSize(width, height)
          placeables.forEach { placeable ->
            val offset = contentAlignment.align(
              size = IntSize(placeable.width, placeable.height),
              space = containerSize,
              layoutDirection = layoutDirection,
            )
            placeable.placeRelative(offset)
          }
        }
      }

      override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
      ): Int = measurables.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0

      override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
      ): Int = measurables.maxOfOrNull { it.maxIntrinsicWidth(height) } ?: 0

      override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
      ): Int = measurables.maxOfOrNull { it.minIntrinsicHeight(width) } ?: 0

      override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
      ): Int = measurables.maxOfOrNull { it.maxIntrinsicHeight(width) } ?: 0
    }
  }
  Layout(
    content = content,
    modifier = modifier,
    measurePolicy = measurePolicy,
  )
}

@Composable
private fun TguMochiAnimatedTextHost(
  text: String,
  modifier: Modifier,
  style: TextStyle,
  color: Color,
  maxLines: Int,
  softWrap: Boolean,
  overflow: TextOverflow,
  contentAlignment: Alignment,
  allowWheel: Boolean,
  useMarquee: Boolean,
  enableMarqueeMotion: Boolean,
  minFontScale: Float,
  label: String,
) {
  val currentSlotKey = resolveTguTextMotionSlotKey(text = text, enableNumericWheel = allowWheel)
  var previousNumber by remember { mutableStateOf(extractLeadingNumberOrNull(text)) }
  var direction by remember { mutableIntStateOf(1) }
  val currentNumber = extractLeadingNumberOrNull(text)
  LaunchedEffect(text) {
    val prev = previousNumber
    val curr = currentNumber
    if (prev != null && curr != null && curr != prev) {
      direction = if (curr > prev) 1 else -1
    } else if (prev == null && curr != null) {
      direction = 1
    }
    previousNumber = curr
  }

  AnimatedContent(
    targetState = currentSlotKey,
    modifier = modifier,
    transitionSpec = { TguMochiMotion.titleSwapTransition(direction = direction) },
    contentAlignment = contentAlignment,
    label = label,
  ) { slotKey ->
    if (slotKey.startsWith("wheel:")) {
      // Freeze exiting wheel text when slotKey is retiring so exit transition shows the old value,
      // while updating in-place when slotKey remains active so MochiCounterText rolls digits.
      var slotText by remember(slotKey) { mutableStateOf(text) }
      if (slotKey == currentSlotKey && slotText != text) {
        slotText = text
      }
      Box(contentAlignment = contentAlignment) {
        MochiCounterText(
          text = slotText,
          direction = direction,
          color = color,
          style = style,
        )
      }
    } else if (useMarquee) {
      TguMochiMarqueeText(
        text = slotKey.removePrefix("swap:"),
        style = style,
        color = color,
        contentAlignment = contentAlignment,
        enabled = enableMarqueeMotion,
      )
    } else {
      Text(
        text = slotKey.removePrefix("swap:"),
        style = style,
        color = color,
        maxLines = maxLines,
        softWrap = softWrap,
        overflow = overflow,
        minFontScale = minFontScale,
      )
    }
  }
}

/**
 * Flicker-free Mochi text transition for top bar titles, contextual summaries, and non-numeric
 * headlines. Delegates to [TguMochiAnimatedText] with wheel disabled.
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
  TguMochiAnimatedText(
    text = text,
    modifier = modifier,
    style = style,
    color = color,
    maxLines = maxLines,
    softWrap = softWrap,
    overflow = overflow,
    contentAlignment = contentAlignment,
    enableNumericWheel = false,
    globalTierOnly = false,
    label = label,
  )
}

/**
 * Safe Mochi numeric readout built on [TguMochiAnimatedText] + native [MochiCounterText].
 * Smoothly rolls digits for homologous numeric updates AND seamlessly transitions via spring
 * text swap whenever crossing between Chinese titles/placeholders and numeric values.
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
  minFontScale: Float = 1f,
) {
  val policy = rememberTguMotionPolicy()
  if (!allowTextSwapFallback && (!policy.enableNumericWheel || !isTguNumericWheelCandidate(text))) {
    Text(
      text = text,
      modifier = modifier,
      style = style,
      color = color,
      maxLines = maxLines,
      softWrap = maxLines > 1,
      overflow = overflow,
      minFontScale = minFontScale,
    )
    return
  }
  TguMochiAnimatedText(
    text = text,
    modifier = modifier,
    style = style,
    color = color,
    maxLines = maxLines,
    softWrap = maxLines > 1,
    overflow = overflow,
    contentAlignment = contentAlignment,
    enableNumericWheel = true,
    globalTierOnly = false,
    minFontScale = minFontScale,
    label = "tgu_numeric_readout",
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
