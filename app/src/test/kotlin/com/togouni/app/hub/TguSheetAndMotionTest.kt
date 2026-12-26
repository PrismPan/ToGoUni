package com.togouni.app.hub

import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.performance.recommendPerformanceTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.LocalDateTime

class TguSheetAndMotionTest {

  @Test
  fun tguMochiMotion_transitionsConstructCleanly() {
    assertNotNull(TguMochiMotion.horizontalCarouselTransition(forward = true))
    assertNotNull(TguMochiMotion.horizontalCarouselTransition(forward = false))
    assertNotNull(TguMochiMotion.titleSwapTransition())
    assertNotNull(TguMochiMotion.glyphMorphTransition())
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
}
