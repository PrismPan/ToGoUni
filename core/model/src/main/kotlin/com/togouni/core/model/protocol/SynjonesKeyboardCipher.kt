package com.togouni.core.model.protocol

import kotlinx.serialization.Serializable

@Serializable
data class SynjonesKeyboardPayload(
  val uuid: String,
  val numberKeyboard: String,
  val lowerLetterKeyboard: String = "",
  val upperLetterKeyboard: String = "",
  val symbolKeyboard: String = "",
)

class UnsupportedKeyboardCharException(val unsupportedChar: Char) :
  IllegalArgumentException("Synjones virtual keyboard does not support character '$unsupportedChar'")

/**
 * Deterministic order=0 keyboard mapping verified against wxykt.tiangong.edu.cn
 * (/berserker-secure/keyboard?type=Standard&order=0).
 * Note: '(', ')', and '=' are absent from Synjones's 29-char symbol keyboard.
 */
object SynjonesKeyboardCipher {
  const val DIGIT_ORDER = "0123456789"
  const val LOWER_QWERTY_ORDER = "qwertyuiopasdfghjklzxcvbnm"
  const val UPPER_QWERTY_ORDER = "QWERTYUIOPASDFGHJKLZXCVBNM"
  const val SYMBOL_ORDER = "*\\-[]{}/!,<>?~&@#.:+|`%'\$;^\"_"

  fun encodeLoginPassword(plainPassword: String, keyboard: SynjonesKeyboardPayload): String {
    val mapped = mapChars(plainPassword, keyboard)
    return "$mapped\$1\$${keyboard.uuid}"
  }

  fun encodeCardPin(pin: String, keyboard: SynjonesKeyboardPayload): String {
    val mapped = mapChars(pin, keyboard)
    return "1\$1\$$mapped\$1\$${keyboard.uuid}"
  }

  private fun mapChars(input: String, keyboard: SynjonesKeyboardPayload): String {
    return buildString(input.length) {
      for (ch in input) {
        val mappedChar = when {
          DIGIT_ORDER.indexOf(ch) >= 0 -> {
            val idx = DIGIT_ORDER.indexOf(ch)
            require(idx < keyboard.numberKeyboard.length) { "numberKeyboard too short" }
            keyboard.numberKeyboard[idx]
          }
          LOWER_QWERTY_ORDER.indexOf(ch) >= 0 -> {
            val idx = LOWER_QWERTY_ORDER.indexOf(ch)
            require(idx < keyboard.lowerLetterKeyboard.length) { "lowerLetterKeyboard too short" }
            keyboard.lowerLetterKeyboard[idx]
          }
          UPPER_QWERTY_ORDER.indexOf(ch) >= 0 -> {
            val idx = UPPER_QWERTY_ORDER.indexOf(ch)
            require(idx < keyboard.upperLetterKeyboard.length) { "upperLetterKeyboard too short" }
            keyboard.upperLetterKeyboard[idx]
          }
          SYMBOL_ORDER.indexOf(ch) >= 0 -> {
            val idx = SYMBOL_ORDER.indexOf(ch)
            require(idx < keyboard.symbolKeyboard.length) { "symbolKeyboard too short" }
            keyboard.symbolKeyboard[idx]
          }
          else -> throw UnsupportedKeyboardCharException(ch)
        }
        append(mappedChar)
      }
    }
  }
}
