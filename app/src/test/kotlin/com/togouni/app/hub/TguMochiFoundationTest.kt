package com.togouni.app.hub

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguNavIds
import com.togouni.core.designsystem.components.resolveTguListRowValueMaxWidth
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.TguMotionPolicy
import com.togouni.core.designsystem.motion.isTguNumericWheelCandidate
import com.togouni.core.designsystem.motion.resolveTguMotionPolicy
import com.togouni.core.designsystem.motion.resolveTguNavPageTransition
import com.togouni.core.designsystem.motion.resolveTguTextMotionSlotKey
import com.togouni.core.designsystem.motion.shouldUseTguNumericWheel
import com.togouni.core.designsystem.motion.tguVisualTextUnits
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguDefaultMochiAppearance
import com.togouni.core.designsystem.theme.TguFontFamily
import com.togouni.core.designsystem.theme.TguThemeMode
import com.togouni.core.designsystem.theme.normalizeDarkDynamicMochiColorScheme
import com.togouni.core.designsystem.theme.resolveTguEffectiveDark
import com.togouni.core.designsystem.theme.resolveTguFloatingBarMaterials
import com.togouni.core.designsystem.theme.resolveTguMochiGraphicsLevel
import com.togouni.core.designsystem.theme.resolveTguMochiMaterials
import com.togouni.core.designsystem.theme.resolveTguMochiReduceMotion
import com.togouni.core.designsystem.theme.resolveTguMochiShadows
import com.togouni.core.designsystem.theme.resolveTguTextStyles
import com.togouni.core.designsystem.theme.selectTguWallpaperSeedArgb
import com.togouni.core.designsystem.theme.tguContrastRatio
import com.togouni.core.model.CampusConnectorId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ui.feice.mochi.navigation.MochiPageTransition
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiGraphicsLevel
import ui.feice.mochi.theme.MochiShadows
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.darkColorScheme
import ui.feice.mochi.theme.lightColorScheme

class TguMochiFoundationTest {

  @Test
  fun normalizeDarkDynamicMochiColorScheme_repairsBrightContainerWithDarkOnText() {
    val base = darkColorScheme()
    val problematic = base.copy(
      tertiary = Color(0xFFD9B99F),
      tertiaryContainer = Color(0xFFD5B59C),
      onTertiaryContainer = Color(0xFF3A2416),
      surface = Color(0xFF17130D),
      surfaceContainerHigh = Color(0xFF2B251C),
      onSurface = Color(0xFFECE1D4),
    )

    val fixed = normalizeDarkDynamicMochiColorScheme(problematic)
    assertTrue(fixed.tertiaryContainer.luminance() <= 0.25f)
    assertTrue(fixed.onTertiaryContainer.luminance() >= 0.45f)
    assertTrue(tguContrastRatio(fixed.onTertiaryContainer, fixed.tertiaryContainer) >= 4.5f)
    val blended = fixed.tertiaryContainer.copy(alpha = 0.42f).compositeOver(fixed.surface)
    assertTrue(tguContrastRatio(fixed.onTertiaryContainer, blended) >= 4.5f)

    // Light schemes pass through unchanged
    val light = lightColorScheme()
    assertEquals(light, normalizeDarkDynamicMochiColorScheme(light))
  }

  @Test
  fun performanceTierMappings_alignWithMochiGlassAndGraphicsLevels() {
    // Global root materials keep bar = null (top/bottom chrome opt in via resolveTguFloatingBarMaterials),
    // while unifying controls, dropdown menus, alert dialogs, and bottom sheets onto native Liquid Glass.
    val highRoot = resolveTguMochiMaterials(VisualPerformanceTier.HIGH)
    assertNull(highRoot.bar)
    assertEquals(MochiGlassStyle.Regular, highRoot.controlGlass?.style)
    assertEquals(MochiGlassStyle.Regular, highRoot.menuGlass?.style)
    assertEquals(MochiGlassStyle.Regular, highRoot.alertGlass?.style)
    assertEquals(MochiGlassStyle.Regular, highRoot.sheetGlass?.style)

    val balancedRoot = resolveTguMochiMaterials(VisualPerformanceTier.BALANCED)
    assertNull(balancedRoot.bar)
    assertEquals(MochiGlassStyle.Frosted, balancedRoot.controlGlass?.style)
    assertEquals(MochiGlassStyle.Frosted, balancedRoot.menuGlass?.style)
    assertEquals(MochiGlassStyle.Frosted, balancedRoot.alertGlass?.style)
    assertEquals(MochiGlassStyle.Frosted, balancedRoot.sheetGlass?.style)

    assertFalse(resolveTguMochiMaterials(VisualPerformanceTier.LITE).anyGlass)

    // Scoped floating bottom tab bar & top chrome materials provide genuine Liquid Glass per tier.
    val highBar = resolveTguFloatingBarMaterials(VisualPerformanceTier.HIGH)
    assertEquals(MochiGlassStyle.Regular, highBar.bar?.style)
    assertEquals(MochiGlassStyle.Regular, highBar.controlGlass?.style)
    assertEquals(MochiGlassStyle.Regular, highBar.menuGlass?.style)
    assertEquals(MochiGlassStyle.Regular, highBar.alertGlass?.style)
    assertEquals(MochiGlassStyle.Regular, highBar.sheetGlass?.style)
    assertEquals(MochiGraphicsLevel.High, resolveTguMochiGraphicsLevel(VisualPerformanceTier.HIGH))
    assertEquals(MochiShadows(), resolveTguMochiShadows(VisualPerformanceTier.HIGH))
    assertNull(resolveTguMochiReduceMotion(VisualPerformanceTier.HIGH))

    val balancedBar = resolveTguFloatingBarMaterials(VisualPerformanceTier.BALANCED)
    assertEquals(MochiGlassStyle.Frosted, balancedBar.bar?.style)
    assertEquals(MochiGlassStyle.Frosted, balancedBar.controlGlass?.style)
    assertEquals(MochiGlassStyle.Frosted, balancedBar.menuGlass?.style)
    assertEquals(MochiGlassStyle.Frosted, balancedBar.alertGlass?.style)
    assertEquals(MochiGlassStyle.Frosted, balancedBar.sheetGlass?.style)
    assertEquals(MochiGraphicsLevel.High, resolveTguMochiGraphicsLevel(VisualPerformanceTier.BALANCED))
    assertEquals(MochiShadows(), resolveTguMochiShadows(VisualPerformanceTier.BALANCED))
    assertNull(resolveTguMochiReduceMotion(VisualPerformanceTier.BALANCED))

    val liteBar = resolveTguFloatingBarMaterials(VisualPerformanceTier.LITE)
    assertNull(liteBar.bar)
    assertFalse(liteBar.anyGlass)
    assertEquals(MochiGraphicsLevel.Mid, resolveTguMochiGraphicsLevel(VisualPerformanceTier.LITE))
    assertEquals(MochiShadows.None, resolveTguMochiShadows(VisualPerformanceTier.LITE))
    assertEquals(true, resolveTguMochiReduceMotion(VisualPerformanceTier.LITE))
  }

  @Test
  fun themeModeResolutionAndMotionTokens_areDeterministic() {
    assertTrue(resolveTguEffectiveDark(TguThemeMode.DARK, systemDark = false))
    assertFalse(resolveTguEffectiveDark(TguThemeMode.LIGHT, systemDark = true))
    assertTrue(resolveTguEffectiveDark(TguThemeMode.SYSTEM, systemDark = true))
    assertFalse(resolveTguEffectiveDark(TguThemeMode.SYSTEM, systemDark = false))

    assertNotNull(TguMochiMotion.page)
    assertNotNull(TguMochiMotion.present)
    assertNotNull(TguMochiMotion.pop)
    assertNotNull(TguMochiMotion.control)
    assertNotNull(TguMochiMotion.settle)
    assertNotNull(TguMochiMotion.quickSettle)
    assertNotNull(TguMochiMotion.bounce)
    assertNotNull(TguMochiMotion.fadeIn)
    assertNotNull(TguMochiMotion.fadeOut)
    assertNotNull(TguMochiMotion.pageOffset)
    assertNotNull(TguMochiMotion.controlOffset)
    assertNotNull(TguMochiMotion.settleSize)
    assertNotNull(TguMochiMotion.controlColor)
  }

  @Test
  fun motionPolicyAndNumericWheelRouting_followThreeTierPerformanceContract() {
    assertEquals(TguMotionPolicy.Full, resolveTguMotionPolicy(VisualPerformanceTier.HIGH, reduceMotion = false))
    assertEquals(TguMotionPolicy.Balanced, resolveTguMotionPolicy(VisualPerformanceTier.BALANCED, reduceMotion = false))
    assertEquals(TguMotionPolicy.Reduced, resolveTguMotionPolicy(VisualPerformanceTier.LITE, reduceMotion = false))
    assertEquals(TguMotionPolicy.Reduced, resolveTguMotionPolicy(VisualPerformanceTier.HIGH, reduceMotion = true))
    assertEquals(TguMotionPolicy.Reduced, resolveTguMotionPolicy(VisualPerformanceTier.BALANCED, reduceMotion = true))

    assertTrue(TguMotionPolicy.Full.enableTabPageTransition)
    assertTrue(TguMotionPolicy.Full.enableGlobalTextMotion)
    assertTrue(TguMotionPolicy.Full.enablePressDeform)
    assertTrue(TguMotionPolicy.Full.enableListPlacement)

    assertTrue(TguMotionPolicy.Balanced.enableTabPageTransition)
    assertTrue(TguMotionPolicy.Balanced.enableNumericWheel)
    assertFalse(TguMotionPolicy.Balanced.enableGlobalTextMotion)
    assertFalse(TguMotionPolicy.Balanced.enablePressDeform)
    assertFalse(TguMotionPolicy.Balanced.enableListPlacement)

    assertFalse(TguMotionPolicy.Reduced.enableTabPageTransition)
    assertFalse(TguMotionPolicy.Reduced.enableTagMotion)
    assertFalse(TguMotionPolicy.Reduced.enableNumericWheel)
    assertFalse(TguMotionPolicy.Reduced.enableGlobalTextMotion)

    assertEquals(MochiPageTransition.MochiDepthPush, resolveTguNavPageTransition(VisualPerformanceTier.HIGH, false))
    assertEquals(MochiPageTransition.MochiDepthPush, resolveTguNavPageTransition(VisualPerformanceTier.BALANCED, false))
    assertEquals(MochiPageTransition.MaterialFade, resolveTguNavPageTransition(VisualPerformanceTier.LITE, false))
    assertEquals(MochiPageTransition.MaterialFade, resolveTguNavPageTransition(VisualPerformanceTier.HIGH, true))

    // Numeric wheel accepts compact single-line live counters and strictly rejects CJK titles,
    // building addresses, and full dates/timestamps so MochiCounterText never collides glyphs.
    assertTrue(isTguNumericWheelCandidate("¥128.40"))
    assertTrue(isTguNumericWheelCandidate("58.72 度"))
    assertTrue(isTguNumericWheelCandidate("3.860"))
    assertTrue(isTguNumericWheelCandidate("第 8 / 18 周"))
    assertTrue(isTguNumericWheelCandidate("14 间空闲"))
    assertTrue(isTguNumericWheelCandidate("待取 3 件"))
    assertTrue(isTguNumericWheelCandidate("周一 08:20"))
    assertTrue(isTguNumericWheelCandidate("017号座"))
    assertTrue(isTguNumericWheelCandidate("总分 95.5"))
    assertFalse(isTguNumericWheelCandidate("暂无课程"))
    assertFalse(isTguNumericWheelCandidate("《大学生健康教育（2026秋）》"))
    assertFalse(isTguNumericWheelCandidate("高等数学C(理三1)"))
    assertFalse(isTguNumericWheelCandidate("东区 第二公共教学楼 A217"))
    assertFalse(isTguNumericWheelCandidate("20周 2027-01-11 星期一 08:30-10:30"))
    assertFalse(isTguNumericWheelCandidate("2026-12-13 08:18:08"))
    assertFalse(isTguNumericWheelCandidate("08:20-10:00"))
    assertFalse(isTguNumericWheelCandidate("10:20-12:00"))
    assertFalse(isTguNumericWheelCandidate("08:30–10:30"))
    assertFalse(isTguNumericWheelCandidate("14:00~16:00"))
    assertFalse(isTguNumericWheelCandidate("高等数学C(理三1) · 第二公共教学楼 A301"))
    assertFalse(isTguNumericWheelCandidate("line1\n2"))

    // Numeric wheel overflow guard disables MochiCounterText whenever a numeric candidate would
    // exceed its bounded slot width so trailing digits never stack on top of each other.
    assertTrue(shouldUseTguNumericWheel("¥128.40", enableNumericWheel = true, measuredWidthPx = 120, maxWidthPx = 180))
    assertTrue(shouldUseTguNumericWheel("¥128.40", enableNumericWheel = true, measuredWidthPx = 120, maxWidthPx = Int.MAX_VALUE))
    assertFalse(shouldUseTguNumericWheel("¥128.40", enableNumericWheel = true, measuredWidthPx = 180, maxWidthPx = 180))
    assertFalse(shouldUseTguNumericWheel("¥128.40", enableNumericWheel = true, measuredWidthPx = 220, maxWidthPx = 180))
    assertFalse(shouldUseTguNumericWheel("¥128.40", enableNumericWheel = false, measuredWidthPx = 120, maxWidthPx = 300))
    assertFalse(shouldUseTguNumericWheel("08:20-10:00", enableNumericWheel = true, measuredWidthPx = 100, maxWidthPx = 300))

    // Adaptive list-row trailing budget adapts to actual row width + font scale so wide cards
    // grant generous space while narrower MochiSheet rows NEVER encroach on left-side labels.
    assertEquals(8, tguVisualTextUnits("考试时间"))
    assertEquals(
      224.dp,
      resolveTguListRowValueMaxWidth(
        title = "考试时间",
        hasSubtitle = false,
        hasStatus = false,
        hasTrailing = false,
        hasChevron = false,
        rowWidthDp = 380.dp,
      ),
    )
    val sheetExamTimeBudget = resolveTguListRowValueMaxWidth(
      title = "考试时间",
      hasSubtitle = false,
      hasStatus = false,
      hasTrailing = false,
      hasChevron = false,
      rowWidthDp = 328.dp,
    )
    assertTrue(
      "Sheet row must reserve >=84dp for '考试时间' plus 48dp row chrome (got $sheetExamTimeBudget)",
      sheetExamTimeBudget <= 328.dp - 48.dp - 84.dp && sheetExamTimeBudget >= 180.dp,
    )
    val largeFontBudget = resolveTguListRowValueMaxWidth(
      title = "考试时间",
      hasSubtitle = false,
      hasStatus = false,
      hasTrailing = false,
      hasChevron = false,
      rowWidthDp = 328.dp,
      fontScale = 1.3f,
    )
    assertTrue(
      "Large font scale must further shrink trailing budget to protect left title",
      largeFontBudget < sheetExamTimeBudget,
    )
    assertTrue(
      resolveTguListRowValueMaxWidth(
        title = "考试时间",
        hasSubtitle = false,
        hasStatus = false,
        hasTrailing = false,
        hasChevron = false,
      ) <= 190.dp,
    )
    assertTrue(
      resolveTguListRowValueMaxWidth(
        title = "教务登录状态自动保持",
        hasSubtitle = true,
        hasStatus = false,
        hasTrailing = false,
        hasChevron = false,
        rowWidthDp = 380.dp,
      ) < 200.dp,
    )
    assertTrue(
      resolveTguListRowValueMaxWidth(
        title = "学习通待办",
        hasSubtitle = true,
        hasStatus = true,
        hasTrailing = false,
        hasChevron = true,
        rowWidthDp = 380.dp,
      ) <= 156.dp,
    )

    // Homologous numeric readouts keep the same wheel slot key so MochiCounterText rolls in-place.
    assertEquals(
      resolveTguTextMotionSlotKey("¥128.40", enableNumericWheel = true),
      resolveTguTextMotionSlotKey("¥99", enableNumericWheel = true),
    )
    assertEquals(
      resolveTguTextMotionSlotKey("68 间空闲", enableNumericWheel = true),
      resolveTguTextMotionSlotKey("42 间空闲", enableNumericWheel = true),
    )
    assertEquals(
      resolveTguTextMotionSlotKey("总分 95", enableNumericWheel = true),
      resolveTguTextMotionSlotKey("总分 95.5", enableNumericWheel = true),
    )
    // Structurally distinct transitions (e.g. Chaoxing title -> graded score) always change slot key
    // so the unified spring text swap triggers consistently regardless of title length or digits.
    assertFalse(
      resolveTguTextMotionSlotKey("定积分测试题", enableNumericWheel = true) ==
        resolveTguTextMotionSlotKey("总分 95.0", enableNumericWheel = true),
    )
    assertFalse(
      resolveTguTextMotionSlotKey("第3章作业", enableNumericWheel = true) ==
        resolveTguTextMotionSlotKey("总分 95.0", enableNumericWheel = true),
    )
    assertEquals("swap:未提交", resolveTguTextMotionSlotKey("未提交", enableNumericWheel = true))
    assertEquals("swap:已完成", resolveTguTextMotionSlotKey("已完成", enableNumericWheel = true))
  }

  @Test
  fun mochi081DefaultAppearanceNavIdsAndSegmentedRowBudget_areConsistent() {
    assertTrue(TguDefaultMochiAppearance.tonalSurfaces)
    assertTrue(TguDefaultMochiAppearance.segmentedLists)

    val navIds = setOf(
      TguNavIds.TRAILING_GROUP,
      TguNavIds.ACTION_PRIMARY,
      TguNavIds.ACTION_SECONDARY,
      TguNavIds.ACTION_HEALTH,
    )
    assertEquals(4, navIds.size)
    navIds.forEach { id -> assertTrue(id.startsWith("tgu.bar.")) }

    // Segmented rows widen leading icon circle to 40dp while hiding chevron (22dp).
    val segmentedLeadingBudget = resolveTguListRowValueMaxWidth(
      title = "校园一卡通",
      hasSubtitle = true,
      hasStatus = false,
      hasTrailing = false,
      hasChevron = true,
      rowWidthDp = 360.dp,
      hasLeading = true,
      segmented = true,
    )
    val groupedLeadingBudget = resolveTguListRowValueMaxWidth(
      title = "校园一卡通",
      hasSubtitle = true,
      hasStatus = false,
      hasTrailing = false,
      hasChevron = true,
      rowWidthDp = 360.dp,
      hasLeading = true,
      segmented = false,
    )
    assertTrue(segmentedLeadingBudget in 120.dp..176.dp)
    assertTrue(groupedLeadingBudget in 120.dp..176.dp)

    // Standard 360dp phone (328dp card width) with segmented 40dp leading badge reserves comfortable
    // room for long course names while still fitting static HH:mm-HH:mm time ranges (~86-88dp).
    val timetableSegmentedRowBudget = resolveTguListRowValueMaxWidth(
      title = "高等数学C(理三1)",
      hasSubtitle = true,
      hasStatus = false,
      hasTrailing = false,
      hasChevron = true,
      rowWidthDp = 328.dp,
      hasLeading = true,
      leadingSize = 40.dp,
      segmented = true,
    )
    assertTrue(
      "Segmented leading row on 360dp screen should keep >=90dp value budget (got $timetableSegmentedRowBudget)",
      timetableSegmentedRowBudget >= 90.dp,
    )
  }

  /**
   * Architectural guardrail: `:core:designsystem` leaf primitives placed inside Mochi list rows,
   * buttons, dropdowns, popovers, or `IntrinsicSize` containers must NEVER use `BoxWithConstraints`
   * or `SubcomposeLayout` (which throws `IllegalStateException` on intrinsic measurement queries).
   * Width-aware leaf primitives must use a single-pass `Layout` implementing all 4 intrinsic methods.
   */
  @Test
  fun designsystemLeafPrimitives_neverUseSubcomposeLayoutOrBoxWithConstraints() {
    val rootCandidates = listOf(
      java.io.File("core/designsystem/src/main/kotlin/com/togouni/core/designsystem"),
      java.io.File("../core/designsystem/src/main/kotlin/com/togouni/core/designsystem"),
    )
    val designSystemRoot = rootCandidates.firstOrNull { it.isDirectory }
      ?: error("Could not locate :core:designsystem source root from ${java.io.File(".").absolutePath}")

    val leafFiles = listOf(
      "motion/TguMochiMotion.kt",
      "components/TguMochiList.kt",
      "components/TguMochiHeroStage.kt",
      "components/TguMochiFilters.kt",
      "components/TguMochiFeedback.kt",
    )
    val forbiddenCallRegex = Regex("""\b(BoxWithConstraints|SubcomposeLayout)\s*\(""")
    val forbiddenImportRegex = Regex("""^\s*import\s+.*\.(BoxWithConstraints|SubcomposeLayout)\b""", RegexOption.MULTILINE)

    leafFiles.forEach { relPath ->
      val file = java.io.File(designSystemRoot, relPath)
      assertTrue("Expected designsystem leaf file to exist: ${file.path}", file.isFile)
      val source = file.readText()
      assertFalse(
        "$relPath must not import BoxWithConstraints or SubcomposeLayout (breaks intrinsics in Mochi buttons/dropdowns/list rows)",
        forbiddenImportRegex.containsMatchIn(source),
      )
      assertFalse(
        "$relPath must not call BoxWithConstraints(...) or SubcomposeLayout(...) (use a single-pass Layout with 4 intrinsic methods)",
        forbiddenCallRegex.containsMatchIn(source),
      )
    }
  }

  @Test
  fun selectTguWallpaperSeedArgb_prefersExpressiveWallpaperAndProducesTonalSpec2025() {
    val monetGold = 0xFF8A6218.toInt()
    val pink = 0xFFE8A4C4.toInt()
    val navy = 0xFF2C3E7A.toInt()
    val nearWhite = 0xFFECEAEF.toInt()
    val neutralGrey = 0xFF888888.toInt()

    // Expressive primary wallpaper color wins immediately over stale OEM Monet gold.
    assertEquals(
      navy,
      selectTguWallpaperSeedArgb(
        primaryArgb = navy,
        secondaryArgb = pink,
        tertiaryArgb = null,
        systemMonetArgb = monetGold,
      ),
    )

    // Light/white-background wallpaper skips near-white primary and picks true chromatic secondary.
    assertEquals(
      pink,
      selectTguWallpaperSeedArgb(
        primaryArgb = nearWhite,
        secondaryArgb = pink,
        tertiaryArgb = navy,
        systemMonetArgb = monetGold,
      ),
    )

    // Fully achromatic or missing wallpaper colors cleanly fall back to system Monet accent.
    assertEquals(
      monetGold,
      selectTguWallpaperSeedArgb(
        primaryArgb = nearWhite,
        secondaryArgb = neutralGrey,
        tertiaryArgb = 0xFF101010.toInt(),
        systemMonetArgb = monetGold,
      ),
    )
    assertEquals(
      monetGold,
      selectTguWallpaperSeedArgb(
        primaryArgb = null,
        secondaryArgb = null,
        tertiaryArgb = null,
        systemMonetArgb = monetGold,
      ),
    )

    // Mochi 0.8.5 SPEC_2025 lightColorScheme keeps light surfaceBright tinted (never stark #FFFFFF)
    // and distinct from surfaceContainer.
    val lightTonal = lightColorScheme(
      Color(pink),
      PaletteStyle.TonalSpot,
    )
    assertFalse(lightTonal.surfaceBright == Color.White)
    assertFalse(lightTonal.surfaceBright == lightTonal.surfaceContainer)
    assertTrue(lightTonal.surfaceBright.luminance() > lightTonal.surfaceContainer.luminance())
  }

  @Test
  fun tguFontFamily_parsesKeysAndAppliesUniformlyAcrossAll20MochiTextStyles() {
    assertEquals(TguFontFamily.GOOGLE_SANS, TguFontFamily.fromKey(null))
    assertEquals(TguFontFamily.GOOGLE_SANS, TguFontFamily.fromKey("GOOGLE_SANS"))
    assertEquals(TguFontFamily.GOOGLE_SANS, TguFontFamily.fromKey("unknown"))
    assertEquals(TguFontFamily.SYSTEM, TguFontFamily.fromKey("SYSTEM"))
    assertEquals(TguFontFamily.SYSTEM, TguFontFamily.fromKey(" system "))

    val systemStyles = resolveTguTextStyles(TguFontFamily.SYSTEM)
    val googleStyles = resolveTguTextStyles(
      fontFamily = TguFontFamily.GOOGLE_SANS,
      googleSansFamily = FontFamily.SansSerif,
    )
    val allGoogleSlots = listOf(
      googleStyles.displayLarge,
      googleStyles.displayMedium,
      googleStyles.displaySmall,
      googleStyles.headlineLarge,
      googleStyles.headlineMedium,
      googleStyles.headlineSmall,
      googleStyles.titleLarge,
      googleStyles.titleMedium,
      googleStyles.titleSmall,
      googleStyles.bodyLarge,
      googleStyles.bodyMedium,
      googleStyles.bodySmall,
      googleStyles.labelLarge,
      googleStyles.labelMedium,
      googleStyles.labelSmall,
      googleStyles.largeTitle,
      googleStyles.navTitle,
      googleStyles.body,
      googleStyles.subhead,
      googleStyles.footnote,
    )
    assertEquals(20, allGoogleSlots.size)
    allGoogleSlots.forEach { slot ->
      assertEquals(FontFamily.SansSerif, slot.fontFamily)
    }
    assertNull(systemStyles.body.fontFamily)
  }

  @Test
  fun tguRoutes_roundTripAllCampusServices() {
    assertNull(TguRoutes.parseService(TguRoutes.ROOT))
    assertNull(TguRoutes.parseService("service/UNKNOWN"))
    CampusConnectorId.entries.forEach { id ->
      val route = TguRoutes.serviceRoute(id)
      assertEquals(id, TguRoutes.parseService(route))
      assertTrue(TguRoutes.titleFor(route).isNotBlank())
    }
  }
}
