package com.togouni.app.hub

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.togouni.core.designsystem.charts.computeNiceAxisBounds
import com.togouni.core.designsystem.charts.resolveChartTouchIndex
import com.togouni.core.designsystem.charts.shouldChartClaimHorizontalDrag
import com.togouni.core.designsystem.components.TGU_SHEET_DEFAULT_FRACTION
import com.togouni.core.designsystem.components.TGU_SHEET_FULL_FRACTION
import com.togouni.core.designsystem.components.computeSheetScrimAlpha
import com.togouni.core.designsystem.components.computeSheetTopCornerFraction
import com.togouni.core.designsystem.components.computeSheetTopStatusInsetPx
import com.togouni.core.designsystem.components.resolveSheetSnapTarget
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.performance.recommendPerformanceTier
import com.togouni.core.designsystem.theme.normalizeDarkDynamicColorScheme
import com.togouni.core.designsystem.theme.tguContrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TguSheetAndMotionTest {

  @Test
  fun resolveSheetSnapTarget_expandsOnUpwardFlingEvenNearDefaultHeight() {
    val target = resolveSheetSnapTarget(
      currentFraction = 0.82f,
      velocityY = -700f,
    )
    assertEquals(TGU_SHEET_FULL_FRACTION, target, 0.0001f)
  }

  @Test
  fun resolveSheetSnapTarget_collapsesOnDownwardFlingEvenNearFullScreen() {
    val target = resolveSheetSnapTarget(
      currentFraction = 0.98f,
      velocityY = 650f,
    )
    assertEquals(TGU_SHEET_DEFAULT_FRACTION, target, 0.0001f)
  }

  @Test
  fun resolveSheetSnapTarget_snapsByMidpointWhenReleasedSlowly() {
    assertEquals(
      TGU_SHEET_FULL_FRACTION,
      resolveSheetSnapTarget(currentFraction = 0.90f, velocityY = 0f),
      0.0001f,
    )
    assertEquals(
      TGU_SHEET_DEFAULT_FRACTION,
      resolveSheetSnapTarget(currentFraction = 0.86f, velocityY = 0f),
      0.0001f,
    )
  }

  @Test
  fun computeSheetScrimAlpha_handlesFrameZeroFullDefaultAndDismissRange() {
    val maxPx = 2000f
    val collapsedPx = 400f
    assertEquals(0f, computeSheetScrimAlpha(Float.NaN, collapsedPx, maxPx), 0.0001f)
    assertEquals(0.42f, computeSheetScrimAlpha(0f, collapsedPx, maxPx), 0.0001f)
    assertEquals(0.42f, computeSheetScrimAlpha(collapsedPx, collapsedPx, maxPx), 0.0001f)
    assertEquals(0.21f, computeSheetScrimAlpha(1200f, collapsedPx, maxPx), 0.0001f)
    assertEquals(0f, computeSheetScrimAlpha(maxPx, collapsedPx, maxPx), 0.0001f)
  }

  @Test
  fun computeSheetTopCornerAndStatusInset_morphFlushAtFullScreen() {
    val collapsedPx = 480f
    val statusBarPx = 120f
    // At 80% default height: full rounded corners, zero extra status bar inset
    assertEquals(1f, computeSheetTopCornerFraction(collapsedPx, collapsedPx), 0.0001f)
    assertEquals(0f, computeSheetTopStatusInsetPx(collapsedPx, statusBarPx), 0.0001f)
    // Midway through status bar: corners flatten & status bar inset rises smoothly
    assertEquals(0.125f, computeSheetTopCornerFraction(60f, collapsedPx), 0.0001f)
    assertEquals(60f, computeSheetTopStatusInsetPx(60f, statusBarPx), 0.0001f)
    // At 100% full screen: flush square corners (0f) & full status bar inset
    assertEquals(0f, computeSheetTopCornerFraction(0f, collapsedPx), 0.0001f)
    assertEquals(statusBarPx, computeSheetTopStatusInsetPx(0f, statusBarPx), 0.0001f)
    // Dismissing downward stays rounded with zero status bar inset
    assertEquals(1f, computeSheetTopCornerFraction(900f, collapsedPx), 0.0001f)
    assertEquals(0f, computeSheetTopStatusInsetPx(900f, statusBarPx), 0.0001f)
  }

  @Test
  fun tguMotion_timetableTransitionsConstructCleanly() {
    assertNotNull(TguMotion.horizontalCarouselTransition(forward = true))
    assertNotNull(TguMotion.horizontalCarouselTransition(forward = false))
    assertNotNull(TguMotion.viewModeSwapTransition(toGrid = true))
    assertNotNull(TguMotion.viewModeSwapTransition(toGrid = false))
    assertNotNull(TguMotion.hubCategoryTransition(forward = true))
    assertNotNull(TguMotion.hubCategoryTransition(forward = false))
    assertNotNull(TguMotion.spatialSheetSettle<Float>())
    VisualPerformanceTier.entries.forEach { tier ->
      assertNotNull(TguMotion.effectsSpec<Float>(tier))
      assertNotNull(TguMotion.spatialSpec<Float>(tier))
      assertNotNull(TguMotion.secondaryEnter(tier))
      assertNotNull(TguMotion.secondaryExit(tier))
    }
  }

  @Test
  fun performanceTierRecommendationAndParsing_workDeterministically() {
    assertEquals(VisualPerformanceTier.HIGH, recommendPerformanceTier(isLowRamDevice = false, isPowerSaveMode = false))
    assertEquals(VisualPerformanceTier.BALANCED, recommendPerformanceTier(isLowRamDevice = true, isPowerSaveMode = false))
    assertEquals(VisualPerformanceTier.LITE, recommendPerformanceTier(isLowRamDevice = false, isPowerSaveMode = true))
    assertEquals(VisualPerformanceTier.LITE, recommendPerformanceTier(isLowRamDevice = true, isPowerSaveMode = true))

    assertEquals(VisualPerformanceTier.BALANCED, VisualPerformanceTier.fromKey("balanced"))
    assertEquals(VisualPerformanceTier.LITE, VisualPerformanceTier.fromKey("LITE"))
    assertEquals(VisualPerformanceTier.HIGH, VisualPerformanceTier.fromKey("unknown"))
    assertEquals(VisualPerformanceTier.HIGH, VisualPerformanceTier.fromKey(null))
  }

  @Test
  fun chartMathAndGestureArbitration_guardEdgeCasesCleanly() {
    val (eMin, eMax) = computeNiceAxisBounds(emptyList())
    assertTrue(eMax > eMin)

    val (cMin, cMax) = computeNiceAxisBounds(listOf(5f, 5f))
    assertTrue(cMax > cMin)
    assertEquals(0f, cMin, 0.0001f)

    val (nMin, nMax) = computeNiceAxisBounds(listOf(Float.NaN, 12.5f, 38.2f))
    assertEquals(0f, nMin, 0.0001f)
    assertTrue(nMax >= 38.2f)

    assertEquals(-1, resolveChartTouchIndex(10f, 0f, 100f, count = 0))
    assertEquals(0, resolveChartTouchIndex(10f, 0f, 100f, count = 1))
    assertEquals(0, resolveChartTouchIndex(-20f, 10f, 200f, count = 5))
    assertEquals(4, resolveChartTouchIndex(250f, 10f, 200f, count = 5))
    assertEquals(2, resolveChartTouchIndex(110f, 10f, 200f, count = 5))

    // Vertical drags must never be claimed by chart (protects LazyColumn / bottom sheet scrolling)
    assertFalse(shouldChartClaimHorizontalDrag(dragDx = 12f, dragDy = 30f, selectedIndex = 2, itemCount = 5))
    // Boundary outward drags yield cleanly to parent HorizontalPager
    assertFalse(shouldChartClaimHorizontalDrag(dragDx = 24f, dragDy = 2f, selectedIndex = 0, itemCount = 5))
    assertFalse(shouldChartClaimHorizontalDrag(dragDx = -24f, dragDy = 2f, selectedIndex = 4, itemCount = 5))
    // Interior horizontal scrubbing is claimed
    assertTrue(shouldChartClaimHorizontalDrag(dragDx = -24f, dragDy = 3f, selectedIndex = 2, itemCount = 5))
    assertTrue(shouldChartClaimHorizontalDrag(dragDx = 24f, dragDy = 3f, selectedIndex = 2, itemCount = 5))
  }

  @Test
  fun formatCourseCountdown_alignsToMinuteClockConsistently() {
    val start = LocalDateTime.of(2026, 12, 23, 16, 0, 0)
    // Status bar shows 15:56 while class starts at 16:00 -> must read "4 分钟后" even at 15:56:45
    assertEquals("4 分钟后", formatCourseCountdown(LocalDateTime.of(2026, 12, 23, 15, 56, 45), start))
    assertEquals("1 分钟后", formatCourseCountdown(LocalDateTime.of(2026, 12, 23, 15, 59, 59), start))
    assertEquals("即将上课", formatCourseCountdown(LocalDateTime.of(2026, 12, 23, 16, 0, 0), start))
    assertEquals("即将上课", formatCourseCountdown(LocalDateTime.of(2026, 12, 23, 16, 2, 10), start))
    assertEquals("1 小时后", formatCourseCountdown(LocalDateTime.of(2026, 12, 23, 15, 0, 30), start))
    assertEquals("1h35m 后", formatCourseCountdown(LocalDateTime.of(2026, 12, 23, 14, 25, 10), start))
  }

  @Test
  fun normalizeDarkDynamicColorScheme_repairsBrightContainerWithDarkOnText() {
    val problematic = darkColorScheme(
      primary = Color(0xFFE0C38C),
      primaryContainer = Color(0xFF564419),
      onPrimaryContainer = Color(0xFFFDE0A5),
      secondary = Color(0xFFD3C5A8),
      secondaryContainer = Color(0xFF4E4630),
      onSecondaryContainer = Color(0xFFF0E1C3),
      tertiary = Color(0xFFD9B99F),
      // Simulates Android 14+ warm-wallpaper OEM dynamic dark palette with light tan container & dark brown text
      tertiaryContainer = Color(0xFFD5B59C),
      onTertiaryContainer = Color(0xFF3A2416),
      surface = Color(0xFF17130D),
      surfaceContainerHigh = Color(0xFF2B251C),
      onSurface = Color(0xFFECE1D4),
    )

    val fixed = normalizeDarkDynamicColorScheme(problematic)
    // Already-compliant dark primary/secondary containers remain unchanged
    assertEquals(problematic.primaryContainer, fixed.primaryContainer)
    assertEquals(problematic.onPrimaryContainer, fixed.onPrimaryContainer)
    assertEquals(problematic.secondaryContainer, fixed.secondaryContainer)
    assertEquals(problematic.onSecondaryContainer, fixed.onSecondaryContainer)

    // Problematic tertiaryContainer is harmonized into a true dark container with readable light text
    assertTrue(fixed.tertiaryContainer.luminance() <= 0.25f)
    assertTrue(fixed.onTertiaryContainer.luminance() >= 0.45f)
    assertTrue(tguContrastRatio(fixed.onTertiaryContainer, fixed.tertiaryContainer) >= 4.5f)
    val translucentBg = fixed.tertiaryContainer.copy(alpha = 0.42f).compositeOver(fixed.surface)
    assertTrue(tguContrastRatio(fixed.onTertiaryContainer, translucentBg) >= 4.5f)
  }
}
