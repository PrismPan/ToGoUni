package com.togouni.core.designsystem.performance

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Rendering and motion performance tier for ToGoUni (minSdk = 31 / Android 12+).
 * - [HIGH]: full Haze liquid-glass refraction, live wallpaper blur, spring physics.
 * - [BALANCED]: light frosted nav bar, solid Bento cards, static pre-blurred wallpaper, near-critical damping.
 * - [LITE]: zero Haze blur sampling, flat M3 tonal surfaces, high-contrast scrim, minimal 150ms fades.
 */
enum class VisualPerformanceTier(
  val label: String,
  val subtitle: String,
) {
  HIGH("精致全特效", "液态玻璃折射 · 实时壁纸模糊 · 弹性动效"),
  BALANCED("均衡流畅", "静态预模糊壁纸 · 纯色高不透明卡片 · 高续航"),
  LITE("极速省电", "关闭毛玻璃引擎 · 扁平实底 · 极简过渡");

  val supportsLiveCardGlass: Boolean get() = this == HIGH
  val supportsLiveWallpaperBlur: Boolean get() = this == HIGH
  val supportsPreBlurredWallpaper: Boolean get() = this == BALANCED
  val supportsNavBarGlass: Boolean get() = this != LITE
  val supportsFullNavRefraction: Boolean get() = this == HIGH
  val supportsExpressiveBounce: Boolean get() = this != LITE

  companion object {
    fun fromKey(raw: String?): VisualPerformanceTier = when (raw?.trim()?.uppercase()) {
      "BALANCED" -> BALANCED
      "LITE" -> LITE
      else -> HIGH
    }
  }
}

/**
 * Pure device-state recommendation helper for Android 12+ devices.
 * Power-save mode takes priority ([VisualPerformanceTier.LITE]); low-RAM devices recommend [VisualPerformanceTier.BALANCED].
 */
fun recommendPerformanceTier(
  isLowRamDevice: Boolean,
  isPowerSaveMode: Boolean,
): VisualPerformanceTier = when {
  isPowerSaveMode -> VisualPerformanceTier.LITE
  isLowRamDevice -> VisualPerformanceTier.BALANCED
  else -> VisualPerformanceTier.HIGH
}

val LocalTguPerformanceTier = staticCompositionLocalOf { VisualPerformanceTier.HIGH }
