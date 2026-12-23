package com.togouni.core.designsystem.theme

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class TguThemeMode(val label: String) {
  SYSTEM("跟随系统"),
  LIGHT("浅色模式"),
  DARK("深色模式");

  companion object {
    fun fromKey(raw: String?): TguThemeMode = when (raw?.trim()?.uppercase()) {
      "LIGHT" -> LIGHT
      "DARK", "AMOLED_BLACK" -> DARK
      else -> SYSTEM
    }
  }
}

// Tiangong Indigo brand palette inspired by TGU textile & engineering heritage.
private val TiangongLightColors = lightColorScheme(
  primary = Color(0xFF2852A8),
  onPrimary = Color(0xFFFFFFFF),
  primaryContainer = Color(0xFFD9E4FF),
  onPrimaryContainer = Color(0xFF0A245B),
  secondary = Color(0xFF0B6B68),
  onSecondary = Color(0xFFFFFFFF),
  secondaryContainer = Color(0xFFC5F0ED),
  onSecondaryContainer = Color(0xFF00201F),
  tertiary = Color(0xFFB64D2D),
  onTertiary = Color(0xFFFFFFFF),
  tertiaryContainer = Color(0xFFFFDBD0),
  onTertiaryContainer = Color(0xFF3E1003),
  background = Color(0xFFF6F8FC),
  onBackground = Color(0xFF131823),
  surface = Color(0xFFF6F8FC),
  onSurface = Color(0xFF131823),
  surfaceVariant = Color(0xFFE3E8F3),
  onSurfaceVariant = Color(0xFF475063),
  surfaceContainerLowest = Color(0xFFFFFFFF),
  surfaceContainerLow = Color(0xFFF0F3FA),
  surfaceContainer = Color(0xFFEAEFF8),
  surfaceContainerHigh = Color(0xFFE2E8F4),
  surfaceContainerHighest = Color(0xFFD9E1F0),
  outline = Color(0xFF778196),
  outlineVariant = Color(0xFFC7D0E2),
)

private val TiangongDarkColors = darkColorScheme(
  primary = Color(0xFFA8C7FF),
  onPrimary = Color(0xFF092A6B),
  primaryContainer = Color(0xFF1A3F8A),
  onPrimaryContainer = Color(0xFFD9E4FF),
  secondary = Color(0xFF7AD8D2),
  onSecondary = Color(0xFF003735),
  secondaryContainer = Color(0xFF00504D),
  onSecondaryContainer = Color(0xFFC5F0ED),
  tertiary = Color(0xFFFFB59E),
  onTertiary = Color(0xFF5E1B06),
  tertiaryContainer = Color(0xFF81321A),
  onTertiaryContainer = Color(0xFFFFDBD0),
  background = Color(0xFF0E131D),
  onBackground = Color(0xFFE6ECF7),
  surface = Color(0xFF0E131D),
  onSurface = Color(0xFFE6ECF7),
  surfaceVariant = Color(0xFF1D2434),
  onSurfaceVariant = Color(0xFFAAB4C8),
  surfaceContainerLowest = Color(0xFF0A0E16),
  surfaceContainerLow = Color(0xFF141A26),
  surfaceContainer = Color(0xFF19202F),
  surfaceContainerHigh = Color(0xFF21293B),
  surfaceContainerHighest = Color(0xFF2A3348),
  outline = Color(0xFF7A859C),
  outlineVariant = Color(0xFF333D52),
)

@Immutable
data class TguSemanticColors(
  val success: Color,
  val onSuccess: Color,
  val successContainer: Color,
  val onSuccessContainer: Color,
  val warning: Color,
  val onWarning: Color,
  val warningContainer: Color,
  val onWarningContainer: Color,
  val info: Color,
  val onInfo: Color,
  val infoContainer: Color,
  val onInfoContainer: Color,
)

private val LightTguSemanticColors = TguSemanticColors(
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

private val DarkTguSemanticColors = TguSemanticColors(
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

val LocalTguSemanticColors = staticCompositionLocalOf { LightTguSemanticColors }

val MaterialTheme.tguSemanticColors: TguSemanticColors
  @Composable
  @ReadOnlyComposable
  get() = LocalTguSemanticColors.current

val TguShapes = Shapes(
  extraSmall = RoundedCornerShape(10.dp),
  small = RoundedCornerShape(14.dp),
  medium = RoundedCornerShape(20.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

val TguTypography = Typography(
  displaySmall = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = 32.sp,
    lineHeight = 38.sp,
    letterSpacing = (-0.5).sp,
    fontFeatureSettings = "tnum",
  ),
  headlineMedium = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 24.sp,
    lineHeight = 30.sp,
    letterSpacing = (-0.25).sp,
    fontFeatureSettings = "tnum",
  ),
  titleLarge = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 20.sp,
    lineHeight = 26.sp,
    fontFeatureSettings = "tnum",
  ),
  titleMedium = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp,
    lineHeight = 22.sp,
    fontFeatureSettings = "tnum",
  ),
  bodyMedium = TextStyle(
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 20.sp,
  ),
  labelLarge = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 13.sp,
    lineHeight = 18.sp,
    fontFeatureSettings = "tnum",
  ),
  labelMedium = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    fontFeatureSettings = "tnum",
  ),
)

/**
 * Computes WCAG 2.1 relative-luminance contrast ratio between [foreground] and opaque [background].
 */
fun tguContrastRatio(foreground: Color, background: Color): Float {
  val l1 = foreground.luminance()
  val l2 = background.luminance()
  val lighter = maxOf(l1, l2)
  val darker = minOf(l1, l2)
  return (lighter + 0.05f) / (darker + 0.05f)
}

/**
 * Guards against Android 14+ OEM Material You dynamic dark schemes where a dark-mode tonal
 * container (especially `tertiaryContainer` on warm wallpapers) is generated as a light/mid tone
 * paired with a dark `on*Container` (e.g., dark brown text). When cards blend that container at
 * reduced alpha over dark surfaces, dark `on*Container` text becomes unreadable.
 * Preserves the dynamic hue while guaranteeing true dark tonal containers and high-contrast text.
 */
fun normalizeDarkDynamicColorScheme(raw: ColorScheme): ColorScheme {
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TguTheme(
  themeMode: TguThemeMode = TguThemeMode.SYSTEM,
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit,
) {
  val context = LocalContext.current
  val view = LocalView.current
  val effectiveDark = when (themeMode) {
    TguThemeMode.SYSTEM -> darkTheme
    TguThemeMode.LIGHT -> false
    TguThemeMode.DARK -> true
  }

  if (!view.isInEditMode) {
    SideEffect {
      val window = (view.context as? Activity)?.window ?: return@SideEffect
      val controller = WindowCompat.getInsetsController(window, view)
      controller.isAppearanceLightStatusBars = !effectiveDark
      controller.isAppearanceLightNavigationBars = !effectiveDark
    }
  }

  val uiModeNight = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK
  val isEditMode = view.isInEditMode
  val colorScheme = remember(context, isEditMode, effectiveDark, uiModeNight) {
    if (isEditMode) {
      if (effectiveDark) TiangongDarkColors else TiangongLightColors
    } else {
      if (effectiveDark) {
        normalizeDarkDynamicColorScheme(dynamicDarkColorScheme(context))
      } else {
        dynamicLightColorScheme(context)
      }
    }
  }
  val semanticColors = if (effectiveDark) DarkTguSemanticColors else LightTguSemanticColors

  CompositionLocalProvider(
    LocalTguSemanticColors provides semanticColors,
    LocalContentColor provides colorScheme.onBackground,
  ) {
    MaterialExpressiveTheme(
      colorScheme = colorScheme,
      typography = TguTypography,
      shapes = TguShapes,
      motionScheme = MotionScheme.expressive(),
      content = content,
    )
  }
}
