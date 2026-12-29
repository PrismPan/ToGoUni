package com.togouni.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import ui.feice.mochi.anim.LocalMochiReduceMotion
import ui.feice.mochi.effect.content.MochiThemeRevealHost
import ui.feice.mochi.effect.content.MochiThemeRevealState
import ui.feice.mochi.effect.content.rememberMochiThemeRevealState
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiLucide
import ui.feice.mochi.list.LocalMochiSegmentedLists
import ui.feice.mochi.theme.LocalMochiTonalSurfaces
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiGraphics
import ui.feice.mochi.theme.MochiGraphicsLevel
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiShadows
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiTopBarStyle
import ui.feice.mochi.theme.ProvideMochiIcons
import ui.feice.mochi.theme.defaultMotionScheme
import ui.feice.mochi.theme.defaultShapes
import ui.feice.mochi.theme.defaultTextStyles
import ui.feice.mochi.theme.dynamicMochiColorScheme

/**
 * Exposes semantic campus status colors (`success` / `warning` / `info`) inside [MochiTheme].
 */
val MochiTheme.tguSemanticColors: TguSemanticColors
  @Composable
  @ReadOnlyComposable
  get() = LocalTguSemanticColors.current

/**
 * Root theme-reveal state so appearance controls can trigger circular reveal transitions
 * via `revealState.revealIfShadeChanges(...)` without coupling to [MochiThemeRevealHost].
 */
val LocalTguThemeRevealState = staticCompositionLocalOf<MochiThemeRevealState?> { null }

/**
 * Guards Android 14+ warm-wallpaper OEM Material You dark dynamic palettes where a dark-mode
 * tonal container (`tertiaryContainer`, etc.) may be generated too bright with dark text.
 * Preserves the dynamic hue while guaranteeing WCAG >= 4.5:1 dark tonal contrast.
 */
fun normalizeDarkDynamicMochiColorScheme(raw: MochiColorScheme): MochiColorScheme {
  if (!raw.isDark) return raw
  fun fixPair(container: Color, onContainer: Color, accent: Color): Pair<Color, Color> {
    val containerTooBright = container.luminance() > 0.25f
    val onTextTooDark = onContainer.luminance() < 0.45f
    val contrastLow = tguContrastRatio(onContainer, container) < 4.5f
    return if (containerTooBright || onTextTooDark || contrastLow) {
      val harmonizedContainer = lerp(raw.surfaceContainerHigh, accent, 0.28f)
      val harmonizedOn = if (tguContrastRatio(raw.onSurface, harmonizedContainer) >= 4.5f) {
        raw.onSurface
      } else {
        Color.White
      }
      harmonizedContainer to harmonizedOn
    } else {
      container to onContainer
    }
  }

  val (pCont, onPCont) = fixPair(raw.primaryContainer, raw.onPrimaryContainer, raw.primary)
  val (sCont, onSCont) = fixPair(raw.secondaryContainer, raw.onSecondaryContainer, raw.secondary)
  val (tCont, onTCont) = fixPair(raw.tertiaryContainer, raw.onTertiaryContainer, raw.tertiary)
  val (eCont, onECont) = fixPair(raw.errorContainer, raw.onErrorContainer, raw.error)
  return raw.copy(
    primaryContainer = pCont,
    onPrimaryContainer = onPCont,
    secondaryContainer = sCont,
    onSecondaryContainer = onSCont,
    tertiaryContainer = tCont,
    onTertiaryContainer = onTCont,
    errorContainer = eCont,
    onErrorContainer = onECont,
  )
}

/**
 * Global [MochiMaterials] applied at the theme root.
 * Keeps `bar = null` globally (scoped top/bottom floating chrome opts into `bar` glass via
 * [resolveTguFloatingBarMaterials]), while unifying interactive controls (`control`), dropdown
 * menus (`menu`), alert/confirm dialogs (`alert`), and modal bottom sheets (`sheet`) onto native
 * Mochi Liquid Glass according to [VisualPerformanceTier]:
 * - [VisualPerformanceTier.HIGH]: real AGSL Liquid Glass (`Regular`) across all popup layers.
 * - [VisualPerformanceTier.BALANCED]: lightweight frosted glass (`Frosted`) across all popup layers.
 * - [VisualPerformanceTier.LITE]: crisp solid controls/popups (`null`).
 *
 * WebView routes isolate themselves with `MochiMaterialsScope(MochiMaterials())`,
 * `LocalMochiBackdrop = null`, and `LocalTguOverlayBackdrop = null`.
 */
/**
 * Balanced top-bar scroll-edge feathering curve shared across root and secondary scaffolds.
 * Keeps `MochiTitleBar`'s signature smooth `SolidFade` dissolve (`~8.5.dp` downward feathering
 * ramp with `inset = 0.dp` completely masking the top scroll clip seam) while avoiding the
 * `15.3.dp` default overhang that dimmed initial top-of-page headers at scroll position 0.
 */
private val TguTopBarScrollEdge = MochiScrollEdge(
  style = MochiTopBarStyle.SolidFade,
  fill = 0.86f,
  fillDark = 0.80f,
  extent = 10.dp,
  softness = 10.dp,
  inset = 0.dp,
)

fun resolveTguMochiMaterials(tier: VisualPerformanceTier): MochiMaterials = when (tier) {
  VisualPerformanceTier.HIGH -> MochiMaterials(
    bar = null,
    scrollEdge = TguTopBarScrollEdge,
    control = MochiGlass(style = MochiGlassStyle.Regular),
    menu = MochiGlass(style = MochiGlassStyle.Regular),
    alert = MochiGlass(style = MochiGlassStyle.Regular),
    sheet = MochiGlass(style = MochiGlassStyle.Regular),
  )
  VisualPerformanceTier.BALANCED -> MochiMaterials(
    bar = null,
    scrollEdge = TguTopBarScrollEdge,
    control = MochiGlass(style = MochiGlassStyle.Frosted),
    menu = MochiGlass(style = MochiGlassStyle.Frosted),
    alert = MochiGlass(style = MochiGlassStyle.Frosted),
    sheet = MochiGlass(style = MochiGlassStyle.Frosted),
  )
  VisualPerformanceTier.LITE -> MochiMaterials(
    bar = null,
    scrollEdge = TguTopBarScrollEdge,
    control = null,
    menu = null,
    alert = null,
    sheet = null,
  )
}

/**
 * Scoped [MochiMaterials] for floating bottom [ui.feice.mochi.basic.MochiTabBar] capsules and
 * non-WebView top bar chrome paired with a live `MochiBackdrop` source (never wrapping WebViews):
 * - [VisualPerformanceTier.HIGH]: genuine AGSL Liquid Glass refraction (`Regular`).
 * - [VisualPerformanceTier.BALANCED]: lightweight frosted glass (`Frosted`).
 * - [VisualPerformanceTier.LITE]: crisp solid capsule (`null`).
 */
fun resolveTguFloatingBarMaterials(tier: VisualPerformanceTier): MochiMaterials = when (tier) {
  VisualPerformanceTier.HIGH -> MochiMaterials(
    bar = MochiGlass(style = MochiGlassStyle.Regular),
    scrollEdge = TguTopBarScrollEdge,
    control = MochiGlass(style = MochiGlassStyle.Regular),
    menu = MochiGlass(style = MochiGlassStyle.Regular),
    alert = MochiGlass(style = MochiGlassStyle.Regular),
    sheet = MochiGlass(style = MochiGlassStyle.Regular),
  )
  VisualPerformanceTier.BALANCED -> MochiMaterials(
    bar = MochiGlass(style = MochiGlassStyle.Frosted),
    scrollEdge = TguTopBarScrollEdge,
    control = MochiGlass(style = MochiGlassStyle.Frosted),
    menu = MochiGlass(style = MochiGlassStyle.Frosted),
    alert = MochiGlass(style = MochiGlassStyle.Frosted),
    sheet = MochiGlass(style = MochiGlassStyle.Frosted),
  )
  VisualPerformanceTier.LITE -> resolveTguMochiMaterials(tier)
}

/**
 * Maps ToGoUni's 3-tier [VisualPerformanceTier] to Mochi's global graphics quality level.
 * Enables [MochiGraphicsLevel.High] on [VisualPerformanceTier.HIGH]/[VisualPerformanceTier.BALANCED]
 * so floating [ui.feice.mochi.basic.MochiTabBar] capsules render genuine AGSL Liquid Glass
 * (safe because all Mochi 0.7.0 `MochiBlurText`/`MochiEmptyState` call sites are replaced with
 * static wrappers).
 */
fun resolveTguMochiGraphicsLevel(tier: VisualPerformanceTier): MochiGraphicsLevel = when (tier) {
  VisualPerformanceTier.HIGH, VisualPerformanceTier.BALANCED -> MochiGraphicsLevel.High
  VisualPerformanceTier.LITE -> MochiGraphicsLevel.Mid
}

/** Maps ToGoUni's 3-tier [VisualPerformanceTier] to Mochi's floating shadow tokens. */
fun resolveTguMochiShadows(tier: VisualPerformanceTier): MochiShadows = when (tier) {
  VisualPerformanceTier.HIGH, VisualPerformanceTier.BALANCED -> MochiShadows()
  VisualPerformanceTier.LITE -> MochiShadows.None
}

/** Maps [VisualPerformanceTier] to [LocalMochiReduceMotion] (`null` delegates to Android system scale). */
fun resolveTguMochiReduceMotion(tier: VisualPerformanceTier): Boolean? = when (tier) {
  VisualPerformanceTier.LITE -> true
  VisualPerformanceTier.HIGH, VisualPerformanceTier.BALANCED -> null
}

/** Resolves effective dark mode boolean from [TguThemeMode] and system dark state. */
fun resolveTguEffectiveDark(themeMode: TguThemeMode, systemDark: Boolean): Boolean = when (themeMode) {
  TguThemeMode.SYSTEM -> systemDark
  TguThemeMode.LIGHT -> false
  TguThemeMode.DARK -> true
}

/**
 * Global Mochi 0.8.1 appearance specification shared across all Activities via [TguMochiRoot].
 * Defaults enable Material You light-mode tonal card surfaces ([LocalMochiTonalSurfaces]) and
 * separate segmented list cards ([LocalMochiSegmentedLists]) as ToGoUni's unified visual baseline.
 */
data class TguMochiAppearanceConfig(
  val tonalSurfaces: Boolean = true,
  val segmentedLists: Boolean = true,
)

val TguDefaultMochiAppearance = TguMochiAppearanceConfig(
  tonalSurfaces = true,
  segmentedLists = true,
)

/**
 * Unified ToGoUni × Mochi 0.8.1 application root theme.
 * Mount once at the root of each Activity: manages Monet dynamic colors, optional AMOLED pure-black
 * canvas, WCAG dark-container normalization, light-mode tonal surfaces, separate segmented lists,
 * 3-tier graphics/liquid-glass mapping, circular theme reveal transitions, Lucide icon provider,
 * system bar contrast, and Mochi overscroll physics.
 */
@Composable
fun TguMochiRoot(
  themeMode: TguThemeMode = TguThemeMode.SYSTEM,
  pureBlackDark: Boolean = false,
  performanceTier: VisualPerformanceTier = VisualPerformanceTier.HIGH,
  darkTheme: Boolean = isSystemInDarkTheme(),
  systemBarAppearance: Boolean = true,
  enableThemeReveal: Boolean = true,
  appearance: TguMochiAppearanceConfig = TguDefaultMochiAppearance,
  content: @Composable () -> Unit,
) {
  val effectiveDark = resolveTguEffectiveDark(themeMode, darkTheme)
  val graphicsLevel = resolveTguMochiGraphicsLevel(performanceTier)
  SideEffect {
    if (MochiGraphics.level != graphicsLevel) {
      MochiGraphics.level = graphicsLevel
    }
  }

  val rawDynamic = dynamicMochiColorScheme(dark = effectiveDark, pureBlackDark = pureBlackDark)
  val normalizedScheme = remember(rawDynamic) {
    if (rawDynamic.isDark) normalizeDarkDynamicMochiColorScheme(rawDynamic) else rawDynamic
  }
  val semanticColors = remember(effectiveDark) { tguSemanticColorsFor(effectiveDark) }
  val materials = remember(performanceTier) { resolveTguMochiMaterials(performanceTier) }
  val shadows = remember(performanceTier) { resolveTguMochiShadows(performanceTier) }
  val reduceMotion = resolveTguMochiReduceMotion(performanceTier)

  val revealState = if (enableThemeReveal) rememberMochiThemeRevealState() else null

  val themedBody: @Composable () -> Unit = {
    // Pass normalizedScheme directly (no 420ms animateMochiColorScheme cold-start color fade flash);
    // user-initiated light/dark switches transition smoothly via MochiThemeRevealHost.
    CompositionLocalProvider(
      LocalTguSemanticColors provides semanticColors,
      LocalTguPerformanceTier provides performanceTier,
      LocalMochiReduceMotion provides reduceMotion,
      LocalTguThemeRevealState provides revealState,
      LocalMochiTonalSurfaces provides appearance.tonalSurfaces,
      LocalMochiSegmentedLists provides appearance.segmentedLists,
    ) {
      MochiTheme(
        colors = normalizedScheme,
        textStyles = defaultTextStyles(),
        shapes = defaultShapes(),
        motionScheme = defaultMotionScheme(),
        systemBarAppearance = systemBarAppearance,
        pureBlackDark = false,
        materials = materials,
        shadows = shadows,
      ) {
        ProvideMochiIcons(MochiLucide.Provider) {
          ProvideMochiOverscroll {
            content()
          }
        }
      }
    }
  }

  if (revealState != null) {
    MochiThemeRevealHost(state = revealState) {
      themedBody()
    }
  } else {
    themedBody()
  }
}

private val MochiLightSemanticColors = TguSemanticColors(
  success = Color(0xFF157A4E),
  onSuccess = Color(0xFFFFFFFF),
  successContainer = Color(0xFFD5F3E3),
  onSuccessContainer = Color(0xFF0A4D30),
  warning = Color(0xFFA65400),
  onWarning = Color(0xFFFFFFFF),
  warningContainer = Color(0xFFFFE6CC),
  onWarningContainer = Color(0xFF5A2B00),
  info = Color(0xFF1E56A0),
  onInfo = Color(0xFFFFFFFF),
  infoContainer = Color(0xFFDCE8FF),
  onInfoContainer = Color(0xFF0E2F5E),
)

private val MochiDarkSemanticColors = TguSemanticColors(
  success = Color(0xFF56D49A),
  onSuccess = Color(0xFF003821),
  successContainer = Color(0xFF113F2B),
  onSuccessContainer = Color(0xFF9DF0C5),
  warning = Color(0xFFFFB74D),
  onWarning = Color(0xFF422200),
  warningContainer = Color(0xFF4A2E09),
  onWarningContainer = Color(0xFFFFDCA8),
  info = Color(0xFF8AB8FF),
  onInfo = Color(0xFF052A5E),
  infoContainer = Color(0xFF15345E),
  onInfoContainer = Color(0xFFD4E5FF),
)

internal fun tguSemanticColorsFor(dark: Boolean): TguSemanticColors =
  if (dark) MochiDarkSemanticColors else MochiLightSemanticColors
