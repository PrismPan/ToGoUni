package com.togouni.core.data

import com.togouni.core.data.backup.TguBackupPayload
import com.togouni.core.data.backup.TguEncryptedBackupCodec
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.TodayQuickAction
import com.togouni.core.model.TodayWidgetConfig
import com.togouni.core.model.TodayWidgetSize
import com.togouni.core.model.TodayWidgetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TguEncryptedBackupCodecTest {

  private fun samplePayload(): TguBackupPayload = TguBackupPayload(
    exportedAtEpochMs = 1_766_100_000_000L,
    themeModeKey = "DARK",
    pureBlackDark = true,
    fontFamilyKey = "SYSTEM",
    layoutModeKey = "COMPACT_GRID",
    visualPerformanceTierKey = "STANDARD",
    timetableGridView = false,
    weekOneMondayIso = "2026-09-07",
    jwxsDefaultFreeZone = "B",
    chaoxingShowOverdueUnsubmitted = false,
    payCodeAntiScreenshot = true,
    classReminderEnabled = true,
    classReminderMinutesBefore = 20,
    todayWidgets = listOf(
      TodayWidgetConfig(TodayWidgetType.NEXT_CLASS, enabled = true, size = TodayWidgetSize.WIDE),
      TodayWidgetConfig(TodayWidgetType.PARCEL_PICKUP, enabled = true, size = TodayWidgetSize.COMPACT),
    ),
    todayQuickActions = listOf(
      TodayQuickAction.CHAOXING_LIBRARY,
      TodayQuickAction.PAY_CODE,
      TodayQuickAction.JWXS_CLASSROOM,
      TodayQuickAction.CARD_ELECTRICITY,
    ),
    parcelPickups = listOf(
      ParcelPickupItem(
        id = "p1",
        pickupCode = "12-3-4567",
        stationName = "天工大东苑菜鸟驿站",
        campusZone = "东苑",
        platform = ParcelPlatform.CAINIAO,
        status = ParcelPickupStatus.PENDING,
        receivedAtEpochMs = 1_766_000_000_000L,
      ),
    ),
    parcelWaybills = listOf(
      ParcelWaybill(
        waybillNumber = "SF1234567890123",
        carrier = ParcelCarrier.SF,
        label = "设计教材",
        updatedAtEpochMs = 1_766_000_000_000L,
      ),
    ),
  )

  @Test
  fun encryptAndDecryptRoundTripPreservesPayloadAndRandomizesCiphertext() {
    val payload = samplePayload()
    val encA = TguEncryptedBackupCodec.encrypt(payload, "Tgu2026!Safe")
    val encB = TguEncryptedBackupCodec.encrypt(payload, "Tgu2026!Safe")

    assertFalse("Random salt/IV must produce different ciphertexts", encA.contentEquals(encB))
    val decoded = TguEncryptedBackupCodec.decrypt(encA, "Tgu2026!Safe")
    assertEquals(payload, decoded)
  }

  @Test
  fun wrongPasswordAndTamperedCiphertextAreRejected() {
    val enc = TguEncryptedBackupCodec.encrypt(samplePayload(), "CorrectPass99")

    val wrongPwFailed = runCatching {
      TguEncryptedBackupCodec.decrypt(enc, "WrongPass9999")
    }.isFailure
    assertTrue("Wrong password must fail decryption", wrongPwFailed)

    val tampered = enc.copyOf()
    tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
    val tamperFailed = runCatching {
      TguEncryptedBackupCodec.decrypt(tampered, "CorrectPass99")
    }.isFailure
    assertTrue("Tampered GCM ciphertext must fail auth tag check", tamperFailed)
  }

  @Test
  fun shortPasswordIsRejected() {
    val failed = runCatching {
      TguEncryptedBackupCodec.encrypt(samplePayload(), "12345")
    }.isFailure
    assertTrue("Passwords shorter than 6 chars must be rejected", failed)
  }

  @Test
  fun legacyV1PayloadWithoutPureBlackDarkDeserializesCleanly() {
    val legacyJson = """{"schemaVersion":1,"exportedAtEpochMs":1766100000000,"themeModeKey":"DARK","layoutModeKey":"AUTO"}"""
    val parsed = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
      .decodeFromString<TguBackupPayload>(legacyJson)
    assertEquals("DARK", parsed.themeModeKey)
    assertFalse(parsed.pureBlackDark)
    assertEquals("GOOGLE_SANS", parsed.fontFamilyKey)
    assertTrue(parsed.todayQuickActions.isEmpty())
  }

  @Test
  fun serializedBackupSchemaStrictlyExcludesCredentialsAndTokens() {
    val plainJson = TguEncryptedBackupCodec.serializePlainJson(samplePayload()).lowercase()
    val forbiddenKeys = listOf("password", "cookie", "token", "jwt", "biometric", "cardpin", "tink")
    forbiddenKeys.forEach { key ->
      assertFalse("Backup schema must never contain secret key '$key'", plainJson.contains("\"$key\""))
    }
    assertNotEquals("", plainJson)
  }
}
