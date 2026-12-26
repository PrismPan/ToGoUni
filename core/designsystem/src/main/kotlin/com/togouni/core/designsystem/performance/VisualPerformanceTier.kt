package com.togouni.core.designsystem.performance

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Rendering and motion performance tier for ToGoUni (minSdk = 31 / Android 12+).
 * Mapped directly to Mochi Compose's native rendering pipeline:
 * - [HIGH]: real AGSL Liquid Glass floating tab bar, full Mochi springs, soft shadows, theme reveal.
 * - [BALANCED]: lightweight frosted floating tab bar, smooth Mochi motion, soft shadows.
 * - [LITE]: solid floating tab bar, zero shadows, reduced motion.
 */
enum class VisualPerformanceTier(
  val label: String,
  val subtitle: String,
) {
  HIGH("液态全特效", "悬浮底栏实时液态玻璃折射、完整弹簧与柔影"),
  BALANCED("均衡磨砂", "悬浮底栏轻磨砂玻璃与顺滑物理动效"),
  LITE("极速省电", "零阴影纯实底界面，关闭过渡动效");

  val supportsLiquidGlass: Boolean get() = this == HIGH
  val supportsFrostedGlass: Boolean get() = this != LITE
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
