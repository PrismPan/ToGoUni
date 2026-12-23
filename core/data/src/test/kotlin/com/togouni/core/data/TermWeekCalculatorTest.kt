package com.togouni.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TermWeekCalculatorTest {
  @Test
  fun computeCurrentWeek_handlesBeforeDuringAndAfterSemester() {
    val start = "2026-08-31"
    assertEquals(1, TguPreferencesStore.computeCurrentWeek(start, 19, LocalDate.of(2026, 8, 25)))
    assertEquals(1, TguPreferencesStore.computeCurrentWeek(start, 19, LocalDate.of(2026, 8, 31)))
    assertEquals(1, TguPreferencesStore.computeCurrentWeek(start, 19, LocalDate.of(2026, 9, 6)))
    assertEquals(2, TguPreferencesStore.computeCurrentWeek(start, 19, LocalDate.of(2026, 9, 7)))
    assertEquals(15, TguPreferencesStore.computeCurrentWeek(start, 19, LocalDate.of(2026, 12, 8)))
    assertEquals(19, TguPreferencesStore.computeCurrentWeek(start, 19, LocalDate.of(2027, 2, 1)))
    assertEquals(1, TguPreferencesStore.computeCurrentWeek(null, 19, LocalDate.of(2026, 12, 8)))
    // Term-code fallback when weekOneMondayIso is absent (Tiangong 2026-2027-1-1 -> 2026-08-31 -> Week 15 on Dec 8)
    assertEquals("2026-08-31", TguPreferencesStore.resolveEffectiveWeekOneMondayIso(null, "2026-2027-1-1"))
    assertEquals(15, TguPreferencesStore.computeCurrentWeek(null, 19, LocalDate.of(2026, 12, 8), termCode = "2026-2027-1-1"))
    assertEquals("2027-02-22", TguPreferencesStore.resolveEffectiveWeekOneMondayIso(null, "2026-2027-2-1"))
    // Reject poisoned auto-derived Dec 7 Week-1 date (>35d from Aug 31) unless explicitly manual-calibrated
    assertEquals("2026-08-31", TguPreferencesStore.resolveEffectiveWeekOneMondayIso("2026-12-07", "2026-2027-1-1", isManualForTerm = false))
    assertEquals("2026-12-07", TguPreferencesStore.resolveEffectiveWeekOneMondayIso("2026-12-07", "2026-2027-1-1", isManualForTerm = true))
  }

  @Test
  fun resolveManualTermTransition_preservesPreSyncCalibrationAndResetsOnNewSemester() {
    // Manual calibration before first sync binds to the first arriving termCode instead of being overwritten.
    val firstSync = TguPreferencesStore.resolveManualTermTransition(
      previousTermCode = "",
      incomingTermCode = "2026-2027-1-1",
      manualTermCode = TguPreferencesStore.MANUAL_TERM_UNBOUND,
    )
    assertEquals(true, firstSync.keepManualWeekOne)
    assertEquals("2026-2027-1-1", firstSync.updatedManualTermCode)

    // Same-term re-sync continues honoring manual calibration.
    val sameTerm = TguPreferencesStore.resolveManualTermTransition(
      previousTermCode = "2026-2027-1-1",
      incomingTermCode = "2026-2027-1-1",
      manualTermCode = "2026-2027-1-1",
    )
    assertEquals(true, sameTerm.keepManualWeekOne)
    assertEquals("2026-2027-1-1", sameTerm.updatedManualTermCode)

    // Advancing into a new semester clears stale manual calibration so the new term's calendar takes effect.
    val nextTerm = TguPreferencesStore.resolveManualTermTransition(
      previousTermCode = "2026-2027-1-1",
      incomingTermCode = "2026-2027-2-1",
      manualTermCode = "2026-2027-1-1",
    )
    assertEquals(false, nextTerm.keepManualWeekOne)
    assertEquals(null, nextTerm.updatedManualTermCode)
  }
}
