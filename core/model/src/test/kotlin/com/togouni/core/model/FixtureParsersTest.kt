package com.togouni.core.model

import com.togouni.core.model.protocol.JwxsScheduleParser
import com.togouni.core.model.protocol.WxyktPayloadParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FixtureParsersTest {

  private fun readFixture(name: String): String {
    val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/$name")) {
      "Missing fixture: $name"
    }
    return stream.bufferedReader().use { it.readText() }
  }

  @Test
  fun jwxsFixtures_parseScheduleBellsWeekOneAndGpa() {
    val schedule = JwxsScheduleParser.parseScheduleCallback(readFixture("jwxs_schedule_callback.json"))
    assertEquals("2026-2027-1-1", schedule.termCode)
    assertEquals(10, schedule.bellSlots.size)
    assertEquals("08:20", schedule.bellSlots.first().startTime)
    assertEquals("20:10", schedule.bellSlots.last().endTime)
    assertEquals(3, schedule.sessions.size)

    val mondaySession = schedule.sessions.first()
    assertEquals("数据结构与算法", mondaySession.courseName)
    assertEquals("第二公共教学楼 B201", mondaySession.locationDisplay)
    assertTrue(mondaySession.isActiveInWeek(1))
    assertTrue(mondaySession.isActiveInWeek(16))
    assertFalse(mondaySession.isActiveInWeek(17))

    // 2026-09-01 is Tuesday of Week 1 -> Week 1 Monday must be 2026-08-31.
    val weekOneMonday = JwxsScheduleParser.deriveWeekOneMondayIso(
      readFixture("jwxs_proctor_full.json"),
      schedule,
    )
    assertEquals("2026-08-31", weekOneMonday)

    val gpa = requireNotNull(JwxsScheduleParser.parseAcademicInfo(readFixture("jwxs_academic_info.json")))
    assertEquals(3.68, gpa.gpa, 0.001)
    assertEquals(28, gpa.passedCourses)
    assertFalse(gpa.isHoliday)
  }

  @Test
  fun wxyktFixtures_parseFenAmountsSignsStatsAndPayCodeRotation() {
    val keyboard = WxyktPayloadParser.parseKeyboard(readFixture("wxykt_keyboard_standard.json"))
    assertEquals(29, keyboard.symbolKeyboard.length)

    val wallet = WxyktPayloadParser.parseWalletSnapshot(readFixture("wxykt_campus_cards.json"), 1_700_000_000_000L)
    assertEquals(MoneyFen(4250), wallet.cardBalance)
    assertEquals(MoneyFen(4750), wallet.availableCardBalance)
    assertEquals(MoneyFen(5950), wallet.totalAssets)
    assertEquals("¥47.50", wallet.availableCardBalance.formatYuan())
    assertFalse(wallet.voucherOfflineSupported)

    val txList = WxyktPayloadParser.parseTurnoverPage(readFixture("wxykt_turnover_page.json"))
    assertEquals(2, txList.size)
    assertFalse(txList[0].isIncome)
    assertEquals("-¥13.50", txList[0].amount.formatSigned(txList[0].isIncome))
    assertTrue(txList[1].isIncome)
    assertEquals("+¥100.00", txList[1].amount.formatSigned(txList[1].isIncome))

    val stats = WxyktPayloadParser.parseTurnoverStats(
      readFixture("wxykt_turnover_stats.json"),
      "2026-12-01",
      "2026-12-08",
    )
    assertEquals("¥100.00", stats.income.formatYuan())
    assertEquals("¥348.50", stats.expenses.formatYuan())

    val fetchedAt = 1_700_000_000_000L
    val batch = WxyktPayloadParser.parsePayCodeBatch(readFixture("wxykt_paycode_batch.json"), fetchedAt)
    assertEquals(10, batch.barcodes.size)
    assertEquals("40000000000000000001", batch.activeCodeAt(fetchedAt + 10_000L, consumedCount = 0))
    assertEquals("40000000000000000002", batch.activeCodeAt(fetchedAt + 65_000L, consumedCount = 0))
    assertEquals("40000000000000000004", batch.activeCodeAt(fetchedAt + 10_000L, consumedCount = 3))
    assertNull(batch.activeCodeAt(fetchedAt + 172_800_001L, consumedCount = 0))
  }

  @Test
  fun wxyktWallet_sumsAccinfoSubAccountsAndPrioritizesActiveCard() {
    val raw = """
      {
        "code": 200,
        "success": true,
        "data": {
          "retcode": "0",
          "card": [
            {"account":"old_lost","cardname":"已挂失卡","db_balance":0,"unsettle_amount":0,"elec_accamt":0,"lostflag":1,"freezeflag":0},
            {"account":"active_01","cardname":"学生卡","db_balance":0,"unsettle_amount":0,"elec_accamt":0,"lostflag":0,"freezeflag":0,"accinfo":[{"type":"0","name":"主钱包","balance":1}]}
          ]
        }
      }
    """.trimIndent()
    val wallet = WxyktPayloadParser.parseWalletSnapshot(raw, 1_700_000_000_000L)
    assertEquals("active_01", wallet.accountId)
    assertEquals(MoneyFen(1), wallet.eAccountBalance)
    assertEquals(MoneyFen(1), wallet.totalAssets)
    assertEquals("¥0.01", wallet.totalAssets.formatYuan())
  }

  @Test
  fun wxyktNormalizeOccurredAt_standardizesCompactTimestamps() {
    assertEquals("2026-12-08 12:30:45", WxyktPayloadParser.normalizeOccurredAt("20261208123045"))
    assertEquals("2026-12-08", WxyktPayloadParser.normalizeOccurredAt("20261208"))
    assertEquals("2026-12-08 12:30:00", WxyktPayloadParser.normalizeOccurredAt("2026-12-08 12:30:00"))
    assertEquals("", WxyktPayloadParser.normalizeOccurredAt("   "))
  }

  @Test
  fun payCodeBatch_respectsCustomRotationAnchorAndBatchExpiryHorizon() {
    val fetchedAt = 1_700_000_000_000L
    val batch = PayCodeBatch(
      barcodes = listOf("CODE_1", "CODE_2", "CODE_3", "CODE_4"),
      fetchedAtEpochMs = fetchedAt,
      slotExpiresSeconds = 100L,
      refreshIntervalSeconds = 60,
    )
    // User manually rotated at t=+35s (consumedCount=1, anchor=fetchedAt+35s).
    val anchor = fetchedAt + 35_000L
    // At anchor + 55s (t=+90s), countdown has not reached 60s since anchor -> stay on CODE_2.
    assertEquals(0, batch.autoRotationSteps(anchor + 55_000L, rotationAnchorEpochMs = anchor))
    assertEquals("CODE_2", batch.activeCodeAt(anchor + 55_000L, consumedCount = 1, rotationAnchorEpochMs = anchor))
    // At anchor + 60s (t=+95s), 1 auto step elapses -> advance to CODE_3.
    assertEquals(1, batch.autoRotationSteps(anchor + 60_000L, rotationAnchorEpochMs = anchor))
    assertEquals("CODE_3", batch.activeCodeAt(anchor + 60_000L, consumedCount = 1, rotationAnchorEpochMs = anchor))
    // Batch slot horizon is still strictly anchored to fetchedAtEpochMs + barcodes.size * slotExpiresSeconds.
    assertNull(batch.activeCodeAt(fetchedAt + 400_001L, consumedCount = 1, rotationAnchorEpochMs = anchor))
  }
}
