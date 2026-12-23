package com.togouni.core.model

import com.togouni.core.model.protocol.SynjonesKeyboardCipher
import com.togouni.core.model.protocol.SynjonesKeyboardPayload
import com.togouni.core.model.protocol.UnsupportedKeyboardCharException
import com.togouni.core.model.protocol.UrpPasswordHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCiphersTest {

  @Test
  fun urpPasswordHasher_matchesDoubleMd5SaltedContract() {
    val hashed = UrpPasswordHasher.hash("TestPass123")
    val parts = hashed.split('*')
    assertEquals(2, parts.size)
    assertEquals(32, parts[0].length)
    assertEquals(32, parts[1].length)
    assertEquals(65, hashed.length)
    assertTrue(parts.all { part -> part.all { it in '0'..'9' || it in 'a'..'f' } })

    val expectedSalted = UrpPasswordHasher.md5Hex(UrpPasswordHasher.md5Hex("TestPass123{Urp602019}"))
    val expectedUnsalted = UrpPasswordHasher.md5Hex(UrpPasswordHasher.md5Hex("TestPass123"))
    assertEquals("$expectedSalted*$expectedUnsalted", hashed)
  }

  @Test
  fun synjonesKeyboardCipher_hasVerified91CharDeterministicTables() {
    assertEquals(10, SynjonesKeyboardCipher.DIGIT_ORDER.length)
    assertEquals(26, SynjonesKeyboardCipher.LOWER_QWERTY_ORDER.length)
    assertEquals(26, SynjonesKeyboardCipher.UPPER_QWERTY_ORDER.length)
    assertEquals(29, SynjonesKeyboardCipher.SYMBOL_ORDER.length)
    assertEquals(29, SynjonesKeyboardCipher.SYMBOL_ORDER.toSet().size)
  }

  @Test
  fun synjonesKeyboardCipher_encodesLoginAndPinDeterministically() {
    val keyboard = SynjonesKeyboardPayload(
      uuid = "11111111-2222-3333-4444-555555555555",
      numberKeyboard = "9876543210",
      lowerLetterKeyboard = "mnbvcxzlkjhgfdsapoiuytrewq",
      upperLetterKeyboard = "MNBVCXZLKJHGFDSAPOIUYTREWQ",
      symbolKeyboard = "_\"^;$'%`|+:.#@&~?><,!/}{][-\\*",
    )
    // '0'->idx0('9'), 'q'->idx0('m'), 'Q'->idx0('M'), '*'->idx0('_'), '_'->idx28('*')
    val encoded = SynjonesKeyboardCipher.encodeLoginPassword("0qQ*_", keyboard)
    assertEquals("9mM_*\$1\$11111111-2222-3333-4444-555555555555", encoded)

    val pin = SynjonesKeyboardCipher.encodeCardPin("012345", keyboard)
    assertEquals("1\$1\$987654\$1\$11111111-2222-3333-4444-555555555555", pin)
  }

  @Test
  fun synjonesKeyboardCipher_rejectsAbsentAsciiSymbols() {
    val keyboard = SynjonesKeyboardPayload(
      uuid = "uuid",
      numberKeyboard = "0123456789",
      lowerLetterKeyboard = SynjonesKeyboardCipher.LOWER_QWERTY_ORDER,
      upperLetterKeyboard = SynjonesKeyboardCipher.UPPER_QWERTY_ORDER,
      symbolKeyboard = SynjonesKeyboardCipher.SYMBOL_ORDER,
    )
    for (forbidden in listOf('(', ')', '=')) {
      val ex = assertThrows(UnsupportedKeyboardCharException::class.java) {
        SynjonesKeyboardCipher.encodeLoginPassword("abc${forbidden}1", keyboard)
      }
      assertEquals(forbidden, ex.unsupportedChar)
    }
  }
}
