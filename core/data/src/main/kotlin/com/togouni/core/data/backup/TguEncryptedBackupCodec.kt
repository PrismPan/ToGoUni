package com.togouni.core.data.backup

import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.TodayQuickAction
import com.togouni.core.model.TodayWidgetConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Benign user configuration & local records snapshot for encrypted device migration.
 * Strictly excludes passwords, cookies, JWT/SSO tokens, biometric PINs, and Tink hardware keysets.
 */
@Serializable
data class TguBackupPayload(
  val schemaVersion: Int = 1,
  val exportedAtEpochMs: Long = 0L,
  val themeModeKey: String = "SYSTEM",
  val pureBlackDark: Boolean = false,
  val fontFamilyKey: String = "GOOGLE_SANS",
  val layoutModeKey: String = "AUTO",
  val visualPerformanceTierKey: String = "HIGH",
  val timetableGridView: Boolean = true,
  val weekOneMondayIso: String? = null,
  val jwxsDefaultFreeZone: String = "",
  val chaoxingShowOverdueUnsubmitted: Boolean = true,
  val payCodeAntiScreenshot: Boolean = true,
  val classReminderEnabled: Boolean = false,
  val classReminderMinutesBefore: Int = 15,
  val examReminderEnabled: Boolean = false,
  val examReminderMinutesBefore: Int = 120,
  val electricityAlertEnabled: Boolean = false,
  val electricityAlertThreshold: Int = 20,
  val ujingBalanceAlertEnabled: Boolean = false,
  val ujingBalanceAlertThresholdYuan: Int = 5,
  val chaoxingAlertEnabled: Boolean = false,
  val backgroundSyncEnabled: Boolean = false,
  val backgroundSyncIntervalMinutes: Int = 60,
  val todayWidgets: List<TodayWidgetConfig> = emptyList(),
  val todayQuickActions: List<TodayQuickAction> = emptyList(),
  val courseOverrides: List<JwxsCourseOverride> = emptyList(),
  val parcelPickups: List<ParcelPickupItem> = emptyList(),
  val parcelWaybills: List<ParcelWaybill> = emptyList(),
)

/**
 * Password-based on-device backup codec using PBKDF2WithHmacSHA256 + AES-256-GCM.
 * Wire format: MAGIC("TGU2", 4B) + VERSION(1B) + SALT(16B) + IV(12B) + CIPHERTEXT_WITH_GCM_TAG.
 */
object TguEncryptedBackupCodec {

  private val MAGIC = byteArrayOf('T'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), '2'.code.toByte())
  private const val FORMAT_VERSION: Byte = 1
  private const val SALT_BYTES = 16
  private const val IV_BYTES = 12
  private const val GCM_TAG_BITS = 128
  private const val KEY_BITS = 256
  private const val PBKDF2_ITERATIONS = 120_000
  const val MIN_PASSWORD_LENGTH = 6

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
  }

  fun serializePlainJson(payload: TguBackupPayload): String = json.encodeToString(payload)

  fun encrypt(payload: TguBackupPayload, password: String): ByteArray {
    require(password.length >= MIN_PASSWORD_LENGTH) { "备份密码至少需要 $MIN_PASSWORD_LENGTH 位" }
    val plainBytes = serializePlainJson(payload).toByteArray(Charsets.UTF_8)
    val rng = SecureRandom()
    val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
    val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
    val key = deriveAesKey(password, salt)

    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    cipher.updateAAD(MAGIC)
    val cipherText = cipher.doFinal(plainBytes)

    return ByteArrayOutputStream(MAGIC.size + 1 + SALT_BYTES + IV_BYTES + cipherText.size).apply {
      write(MAGIC)
      write(FORMAT_VERSION.toInt())
      write(salt)
      write(iv)
      write(cipherText)
    }.toByteArray()
  }

  fun decrypt(encryptedBytes: ByteArray, password: String): TguBackupPayload {
    require(password.length >= MIN_PASSWORD_LENGTH) { "备份密码至少需要 $MIN_PASSWORD_LENGTH 位" }
    val minLen = MAGIC.size + 1 + SALT_BYTES + IV_BYTES + 16
    require(encryptedBytes.size >= minLen) { "备份文件格式无效或已损坏" }

    val input = ByteArrayInputStream(encryptedBytes)
    val magic = ByteArray(MAGIC.size)
    input.read(magic)
    require(magic.contentEquals(MAGIC)) { "非 ToGoUni 加密备份文件" }

    val version = input.read().toByte()
    require(version == FORMAT_VERSION) { "不支持的备份文件版本 ($version)" }

    val salt = ByteArray(SALT_BYTES)
    input.read(salt)
    val iv = ByteArray(IV_BYTES)
    input.read(iv)
    val cipherText = input.readBytes()

    val key = deriveAesKey(password, salt)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    cipher.updateAAD(MAGIC)

    val plainBytes = try {
      cipher.doFinal(cipherText)
    } catch (e: Exception) {
      throw IllegalArgumentException("解密失败：密码错误或备份文件已被篡改", e)
    }
    val plainJson = plainBytes.toString(Charsets.UTF_8)
    return json.decodeFromString<TguBackupPayload>(plainJson)
  }

  private fun deriveAesKey(password: String, salt: ByteArray): SecretKeySpec {
    val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
    return try {
      val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
      SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    } finally {
      spec.clearPassword()
    }
  }
}
