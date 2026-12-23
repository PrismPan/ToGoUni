package com.togouni.core.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToLong

/** Strongly typed RMB monetary amount stored in fen (1/100 yuan) to prevent unit confusion. */
@Serializable
@JvmInline
value class MoneyFen(val fen: Long) : Comparable<MoneyFen> {
  operator fun plus(other: MoneyFen): MoneyFen = MoneyFen(fen + other.fen)
  operator fun minus(other: MoneyFen): MoneyFen = MoneyFen(fen - other.fen)
  override fun compareTo(other: MoneyFen): Int = fen.compareTo(other.fen)

  fun formatYuan(includeSymbol: Boolean = true): String {
    val sign = if (fen < 0) "-" else ""
    val absolute = abs(fen)
    val yuan = absolute / 100
    val remainder = absolute % 100
    val prefix = if (includeSymbol) "¥" else ""
    return "$sign$prefix$yuan.${remainder.toString().padStart(2, '0')}"
  }

  fun formatSigned(isIncome: Boolean): String {
    val absolute = MoneyFen(abs(fen)).formatYuan(includeSymbol = false)
    return if (isIncome) "+¥$absolute" else "-¥$absolute"
  }

  companion object {
    val ZERO = MoneyFen(0L)

    /** Synjones statistics endpoints return fen values encoded as JSON floats. */
    fun fromFloatFen(value: Double): MoneyFen = MoneyFen(value.roundToLong())
  }
}
