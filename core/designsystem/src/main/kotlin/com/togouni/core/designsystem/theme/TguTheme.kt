package com.togouni.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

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

enum class TguFontFamily(val label: String) {
  GOOGLE_SANS("Google Sans"),
  SYSTEM("跟随系统");

  companion object {
    fun fromKey(raw: String?): TguFontFamily = when (raw?.trim()?.uppercase()) {
      "SYSTEM" -> SYSTEM
      else -> GOOGLE_SANS
    }
  }
}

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

private val DefaultLightTguSemanticColors = TguSemanticColors(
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

val LocalTguSemanticColors = staticCompositionLocalOf { DefaultLightTguSemanticColors }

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
