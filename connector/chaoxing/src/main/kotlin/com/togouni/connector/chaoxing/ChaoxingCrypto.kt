package com.togouni.connector.chaoxing

import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Standard Chaoxing web login field encryption (AES-128-CBC / PKCS5Padding + Base64). */
object ChaoxingCrypto {
  private const val TRANSFER_KEY = "u2oh6Vu^HWe4_AES"

  fun encryptLoginField(plainText: String): String {
    val keyBytes = TRANSFER_KEY.toByteArray(StandardCharsets.UTF_8)
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(
      Cipher.ENCRYPT_MODE,
      SecretKeySpec(keyBytes, "AES"),
      IvParameterSpec(keyBytes),
    )
    val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
    return Base64.getEncoder().encodeToString(encrypted)
  }
}
