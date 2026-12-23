package com.togouni.core.model.protocol

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Verified Tiangong University URP login password hash (jwxs.tiangong.edu.cn):
 * j_password = md5(md5(pwd + "{Urp602019}")) + "*" + md5(md5(pwd))
 */
object UrpPasswordHasher {
  private const val URP_SALT = "{Urp602019}"

  fun hash(plainPassword: String): String {
    val saltedPart = md5Hex(md5Hex(plainPassword + URP_SALT))
    val unsaltedPart = md5Hex(md5Hex(plainPassword))
    return "$saltedPart*$unsaltedPart"
  }

  internal fun md5Hex(input: String): String {
    val digest = MessageDigest.getInstance("MD5")
      .digest(input.toByteArray(StandardCharsets.UTF_8))
    return buildString(digest.size * 2) {
      for (byte in digest) {
        val v = byte.toInt() and 0xFF
        append(HEX_CHARS[v ushr 4])
        append(HEX_CHARS[v and 0x0F])
      }
    }
  }

  private const val HEX_CHARS = "0123456789abcdef"
}
