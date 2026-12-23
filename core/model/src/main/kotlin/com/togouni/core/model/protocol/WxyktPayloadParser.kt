package com.togouni.core.model.protocol

import com.togouni.core.model.CardTransaction
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.PayCodeBatch
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.WalletSnapshot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToLong

object WxyktPayloadParser {
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  fun parseKeyboard(rawJson: String): SynjonesKeyboardPayload {
    val envelope = json.decodeFromString<SynjonesEnvelope<SynjonesKeyboardPayload>>(rawJson)
    return requireNotNull(envelope.data) { "Keyboard response missing data: ${envelope.msg}" }
  }

  fun parseWalletSnapshot(rawJson: String, nowEpochMs: Long): WalletSnapshot {
    val envelope = json.decodeFromString<SynjonesEnvelope<CampusCardsDataDto>>(rawJson)
    val cards = envelope.data?.card.orEmpty()
    // Official Synjones frontend sorts active cards first: sortBy(card, c => c.lostflag || c.freezeflag)
    val card = cards
      .sortedWith(
        compareBy<CampusCardItemDto>(
          { if (it.lostflag != 0) 1 else 0 },
          { if (it.freezeflag != 0) 1 else 0 },
        ),
      )
      .firstOrNull()
      ?: error("Campus cards response contains no card: ${envelope.msg}")
    val dbBalanceFen = card.dbBalance.toFenLong()
    val unsettleFen = card.unsettleAmount.toFenLong()
    val elecAccFen = card.elecAccamt.toFenLong()
    val accInfoSumFen = card.accinfo.sumOf { it.balance.toFenLong() }
    // Official Tiangong `frontInfo` returns `getEcardConfig.type == "0"`, where total balance is
    // `(db_balance + unsettle_amount + sum(accinfo[].balance)) / 100`. Some accounts keep funds
    // exclusively inside `accinfo[].balance` while `db_balance` and `elec_accamt` are 0.
    val effectiveEAccountFen = if (accInfoSumFen != 0L) accInfoSumFen else elecAccFen
    return WalletSnapshot(
      accountId = card.account,
      cardName = card.cardname.ifBlank { "校园一卡通" },
      cardBalance = MoneyFen(dbBalanceFen),
      unsettleAmount = MoneyFen(unsettleFen),
      eAccountBalance = MoneyFen(effectiveEAccountFen),
      isLost = card.lostflag != 0,
      isFrozen = card.freezeflag != 0,
      voucherOfflineSupported = (card.voucherStatus ?: 0) == 1,
      updatedAtEpochMs = nowEpochMs,
    )
  }

  fun parsePayCodeBatch(rawJson: String, nowEpochMs: Long): PayCodeBatch {
    val envelope = json.decodeFromString<SynjonesEnvelope<PayCodeBatchDataDto>>(rawJson)
    val data = requireNotNull(envelope.data) { "PayCode batch missing data: ${envelope.msg}" }
    return PayCodeBatch(
      barcodes = data.barcode,
      fetchedAtEpochMs = nowEpochMs,
      slotExpiresSeconds = data.expires,
    )
  }

  fun parseTurnoverPage(rawJson: String): List<CardTransaction> =
    parseTurnoverPageDetailed(rawJson).records

  fun parseTurnoverPageDetailed(rawJson: String): TurnoverPageResult {
    val envelope = json.decodeFromString<SynjonesEnvelope<TurnoverPageDataDto>>(rawJson)
    val data = envelope.data
    val records = data?.records.orEmpty().mapIndexed { idx, rec ->
      // Verified rule: tranamt is always unsigned positive fen; typeFrom == "1" denotes income (+).
      val isIncome = rec.typeFrom == "1"
      CardTransaction(
        id = rec.pid.ifBlank { "${rec.orderId}_${rec.fromJnNumber}_$idx" },
        orderId = rec.orderId,
        amount = MoneyFen(rec.tranamt),
        isIncome = isIncome,
        typeName = rec.turnoverType.ifBlank { rec.payName },
        merchantName = rec.toMerchant.ifBlank { rec.resume },
        locationName = rec.locationName,
        balanceAfter = MoneyFen(rec.cardBalance),
        occurredAt = normalizeOccurredAt(rec.jndatetimeStr.ifBlank { rec.jndatetime }),
      )
    }
    return TurnoverPageResult(
      records = records,
      total = data?.total ?: records.size,
      pages = data?.pages ?: 1,
      current = data?.current ?: 1,
    )
  }

  /**
   * Normalizes Synjones turnover timestamps (e.g. 14-digit `20261208123000` or 8-digit `20261208`)
   * into consistent ISO-like `yyyy-MM-dd HH:mm:ss` text so chronological display and sorting align.
   */
  fun normalizeOccurredAt(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return ""
    if (trimmed.length == 14 && trimmed.all(Char::isDigit)) {
      return "${trimmed.substring(0, 4)}-${trimmed.substring(4, 6)}-${trimmed.substring(6, 8)} " +
        "${trimmed.substring(8, 10)}:${trimmed.substring(10, 12)}:${trimmed.substring(12, 14)}"
    }
    if (trimmed.length == 8 && trimmed.all(Char::isDigit)) {
      return "${trimmed.substring(0, 4)}-${trimmed.substring(4, 6)}-${trimmed.substring(6, 8)}"
    }
    return trimmed
  }

  fun parseTurnoverStats(rawJson: String, fromDate: String, toDate: String): TurnoverStats {
    val envelope = json.decodeFromString<SynjonesEnvelope<TurnoverStatsDataDto>>(rawJson)
    val data = requireNotNull(envelope.data) { "Turnover stats missing data: ${envelope.msg}" }
    return TurnoverStats(
      fromDate = fromDate,
      toDate = toDate,
      income = MoneyFen.fromFloatFen(data.income),
      expenses = MoneyFen.fromFloatFen(data.expenses),
    )
  }
}

@Serializable
private data class SynjonesEnvelope<T>(
  val code: Int = 0,
  val success: Boolean = false,
  val data: T? = null,
  val msg: String = "",
)

@Serializable
private data class CampusCardsDataDto(
  val retcode: String = "",
  val card: List<CampusCardItemDto> = emptyList(),
)

@Serializable
private data class CampusCardAccInfoDto(
  val type: String = "",
  val name: String = "",
  val balance: JsonElement? = null,
)

@Serializable
private data class CampusCardItemDto(
  val account: String = "",
  val cardname: String = "",
  @SerialName("db_balance") val dbBalance: JsonElement? = null,
  @SerialName("unsettle_amount") val unsettleAmount: JsonElement? = null,
  @SerialName("elec_accamt") val elecAccamt: JsonElement? = null,
  val accinfo: List<CampusCardAccInfoDto> = emptyList(),
  val lostflag: Int = 0,
  val freezeflag: Int = 0,
  val voucherStatus: Int? = 0,
)

private fun JsonElement?.toFenLong(): Long {
  val p = this as? JsonPrimitive ?: return 0L
  return p.longOrNull
    ?: p.doubleOrNull?.roundToLong()
    ?: p.contentOrNull?.trim()?.let { raw ->
      raw.toLongOrNull() ?: raw.toDoubleOrNull()?.roundToLong()
    }
    ?: 0L
}

@Serializable
private data class PayCodeBatchDataDto(
  val retcode: String = "",
  val expires: Long = 17280L,
  val barcode: List<String> = emptyList(),
)

data class TurnoverPageResult(
  val records: List<CardTransaction>,
  val total: Int,
  val pages: Int,
  val current: Int,
)

@Serializable
private data class TurnoverPageDataDto(
  val records: List<TurnoverRecordDto> = emptyList(),
  val total: Int = 0,
  val pages: Int = 1,
  val current: Int = 1,
)

@Serializable
private data class TurnoverRecordDto(
  val pid: String = "",
  val orderId: String = "",
  val fromJnNumber: Long = 0L,
  val tranamt: Long = 0L,
  val cardBalance: Long = 0L,
  val typeFrom: String = "2",
  val turnoverType: String = "",
  val payName: String = "",
  val toMerchant: String = "",
  val locationName: String = "",
  val resume: String = "",
  val jndatetime: String = "",
  val jndatetimeStr: String = "",
)

@Serializable
private data class TurnoverStatsDataDto(
  val income: Double = 0.0,
  val expenses: Double = 0.0,
)
