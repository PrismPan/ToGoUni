package com.togouni.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayCustomizationModelsTest {

  @Test
  fun quickActionCatalog_coversAllFiveServiceGroupsWithConciseLabels() {
    assertEquals(23, TodayQuickAction.entries.size)
    val coveredGroups = TodayQuickAction.entries.map { it.group }.toSet()
    assertEquals(TodayQuickActionGroup.entries.toSet(), coveredGroups)
    TodayQuickAction.entries.forEach { action ->
      assertTrue("Action ${action.name} label must not be blank", action.label.isNotBlank())
      assertTrue("Action ${action.name} description must not be blank", action.description.isNotBlank())
      assertTrue("Action ${action.name} label should stay compact for 4-slot layout", action.label.length <= 5)
    }
  }

  @Test
  fun quickActionDefaults_normalizesBoundsDeduplicatesAndComputesFocalSlot() {
    assertEquals(
      listOf(TodayQuickAction.UJING_SCAN, TodayQuickAction.PAY_CODE, TodayQuickAction.CHAOXING_TODO),
      TodayQuickActionDefaults.normalize(null),
    )
    assertEquals(
      listOf(TodayQuickAction.UJING_SCAN, TodayQuickAction.PAY_CODE, TodayQuickAction.CHAOXING_TODO),
      TodayQuickActionDefaults.normalize(emptyList()),
    )
    // Single item gets padded to MIN_COUNT (2) using default fallback without duplication.
    val padded = TodayQuickActionDefaults.normalize(listOf(TodayQuickAction.JWXS_CLASSROOM))
    assertEquals(2, padded.size)
    assertEquals(TodayQuickAction.JWXS_CLASSROOM, padded[0])
    assertEquals(2, padded.toSet().size)

    // Duplicates and >4 items are deduplicated and clamped to MAX_COUNT (4).
    val clamped = TodayQuickActionDefaults.normalize(
      listOf(
        TodayQuickAction.PAY_CODE,
        TodayQuickAction.PAY_CODE,
        TodayQuickAction.CHAOXING_LIBRARY,
        TodayQuickAction.JWXS_CLASSROOM,
        TodayQuickAction.CARD_ELECTRICITY,
        TodayQuickAction.PARCEL_PICKUP,
      ),
    )
    assertEquals(
      listOf(
        TodayQuickAction.PAY_CODE,
        TodayQuickAction.CHAOXING_LIBRARY,
        TodayQuickAction.JWXS_CLASSROOM,
        TodayQuickAction.CARD_ELECTRICITY,
      ),
      clamped,
    )

    assertEquals(0, TodayQuickActionDefaults.focalIndexFor(2))
    assertEquals(1, TodayQuickActionDefaults.focalIndexFor(3))
    assertEquals(0, TodayQuickActionDefaults.focalIndexFor(4))
  }

  @Test
  fun widgetDefaultsNormalize_pinsAndReEnablesFixedTopStageWhilePreservingOverviewOrder() {
    val legacySaved = listOf(
      TodayWidgetConfig(TodayWidgetType.PARCEL_PICKUP, enabled = true),
      TodayWidgetConfig(TodayWidgetType.NEXT_CLASS, enabled = false),
      TodayWidgetConfig(TodayWidgetType.GPA, enabled = false),
      TodayWidgetConfig(TodayWidgetType.QUICK_ACTIONS, enabled = false),
      TodayWidgetConfig(TodayWidgetType.CAMPUS_CARD, enabled = true),
    )
    val normalized = TodayWidgetDefaults.normalize(legacySaved)
    assertEquals(TodayWidgetType.NEXT_CLASS, normalized[0].type)
    assertTrue(normalized[0].enabled)
    assertEquals(TodayWidgetType.QUICK_ACTIONS, normalized[1].type)
    assertTrue(normalized[1].enabled)

    val overviewTypes = normalized.drop(2).map { it.type }
    assertEquals(TodayWidgetType.PARCEL_PICKUP, overviewTypes[0])
    assertEquals(TodayWidgetType.GPA, overviewTypes[1])
    assertFalse(normalized.first { it.type == TodayWidgetType.GPA }.enabled)
    assertEquals(TodayWidgetType.CAMPUS_CARD, overviewTypes[2])
    assertEquals(TodayWidgetType.entries.size, normalized.size)
  }

  @Test
  fun dailyQuoteCatalog_isDeterministicPerDayAndCyclesCleanly() {
    assertTrue(TodayDailyQuoteCatalog.quotes.size >= 20)
    TodayDailyQuoteCatalog.quotes.forEach { quote ->
      assertTrue(quote.isNotBlank())
    }
    val day = 20_817L
    val first = TodayDailyQuoteCatalog.quoteForDay(day, offset = 0)
    val repeated = TodayDailyQuoteCatalog.quoteForDay(day, offset = 0)
    val next = TodayDailyQuoteCatalog.quoteForDay(day, offset = 1)
    val wrapped = TodayDailyQuoteCatalog.quoteForDay(day, offset = TodayDailyQuoteCatalog.quotes.size)
    assertEquals(first, repeated)
    assertNotEquals(first, next)
    assertEquals(first, wrapped)
    assertTrue(TodayDailyQuoteCatalog.quoteForDay(day, offset = -5).isNotBlank())
  }
}
