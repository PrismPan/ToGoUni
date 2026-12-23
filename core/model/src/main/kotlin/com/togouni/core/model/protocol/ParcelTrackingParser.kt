package com.togouni.core.model.protocol

import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelParseCandidate
import com.togouni.core.model.ParcelTrackingEvent
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.ParcelWaybillStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ParcelTrackingOutcomeKind {
  SUCCESS,
  NEEDS_PHONE_LAST4,
  WEB_VERIFICATION_REQUIRED,
  NO_DATA,
  PARSE_ERROR,
}

data class ParcelTrackingParseOutcome(
  val kind: ParcelTrackingOutcomeKind,
  val resolvedCarrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
  val status: ParcelWaybillStatus = ParcelWaybillStatus.UNKNOWN,
  val events: List<ParcelTrackingEvent> = emptyList(),
  val latestSummary: String = "",
  val hint: String = "",
)

data class ParcelTrackingWebFallback(
  val label: String,
  val url: String,
  val description: String,
)

/**
 * Pure-JVM parser and status analyzer for public Chinese courier tracking payloads
 * (Baidu Express JSON/JSONP & Kuaidi100 mobile JSON), plus campus arrival extraction
 * and HTTPS WebView fallback URL builders. Zero Android dependencies and zero PII logging.
 */
object ParcelTrackingParser {

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  private val SHANGHAI_ZONE = ZoneId.of("Asia/Shanghai")
  private val TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

  private val PHONE_HINT_KEYWORDS = listOf(
    "手机", "尾号", "后四位", "后4位", "收件人电话", "寄件人电话", "phone", "mobile",
  )

  private val VERIFY_HINT_KEYWORDS = listOf(
    "验证", "captcha", "vcode", "滑块", "安全校验", "非法访问", "访问过于频繁",
    "频率限制", "请登录", "forbidden", "waf", "人机", "anti",
  )

  private val STATION_HOLD_KEYWORDS = listOf(
    "取件码", "取货码", "提货码", "待取件", "菜鸟驿站", "妈妈驿站", "兔喜",
    "驿站", "快递柜", "丰巢", "自提柜", "自提点", "代收点", "已放入", "已存入",
    "暂存", "代收", "寄存",
  )

  private val OUT_FOR_DELIVERY_KEYWORDS = listOf(
    "派送中", "派件中", "正在派送", "正在为您派件", "安排派送", "派件员", "正在派件",
  )

  private val EXCEPTION_KEYWORDS = listOf(
    "异常", "疑难", "退回", "退签", "拒收", "滞留", "破损", "遗失", "丢失", "拦截",
  )

  private val SIGNED_STRONG_KEYWORDS = listOf(
    "已取件", "本人签收", "已由本人签收", "客户已签收", "已完成取件",
  )

  private val NO_RESULT_PLACEHOLDER_KEYWORDS = listOf(
    "查无结果", "暂无结果", "暂无物流", "暂无轨迹", "暂无记录", "无轨迹",
    "无物流信息", "未查到", "未查询到", "查不到", "没有查到", "无数据",
    "单号不存在", "运单号不存在", "暂无此单", "查询无结果",
  )

  private val HONEYPOT_FAKE_MARKERS = listOf(
    "000-0000-0001",
    "0000-0000",
    "揽收员：小周",
    "揽收人：测试员",
  )

  /** True if a raw description is a known anti-scraper honeypot fake trace (e.g. Kuaidi100 dummy data). */
  fun isFakeHoneypotEvent(description: String): Boolean =
    HONEYPOT_FAKE_MARKERS.any { description.contains(it) }

  /** True if a raw description is a "no tracking data yet" placeholder or known fake honeypot trace. */
  fun isNoResultPlaceholder(description: String): Boolean {
    val trimmed = description.trim()
    if (trimmed.isEmpty()) return true
    if (isFakeHoneypotEvent(trimmed)) return true
    if (trimmed.length > 40) return false
    return NO_RESULT_PLACEHOLDER_KEYWORDS.any { trimmed.contains(it) }
  }

  fun encodeEvents(events: List<ParcelTrackingEvent>): String =
    runCatching { json.encodeToString(events) }.getOrDefault("[]")

  fun decodeEvents(eventsJson: String): List<ParcelTrackingEvent> {
    if (eventsJson.isBlank() || eventsJson.trim() == "[]") return emptyList()
    return runCatching { json.decodeFromString<List<ParcelTrackingEvent>>(eventsJson) }
      .getOrDefault(emptyList())
  }

  /** Kuaidi100 canonical lowercase carrier code. */
  fun toKuaidi100Code(carrier: ParcelCarrier): String = when (carrier) {
    ParcelCarrier.SF -> "shunfeng"
    ParcelCarrier.ZTO -> "zhongtong"
    ParcelCarrier.YTO -> "yuantong"
    ParcelCarrier.STO -> "shentong"
    ParcelCarrier.YUNDA -> "yunda"
    ParcelCarrier.JD -> "jd"
    ParcelCarrier.JT -> "jtexpress"
    ParcelCarrier.EMS -> "ems"
    ParcelCarrier.POST -> "youzhengguonei"
    ParcelCarrier.DEPPON -> "debangkuaidi"
    ParcelCarrier.CAINIAO -> "danniao"
    ParcelCarrier.UNKNOWN -> ""
  }

  /** Ordered candidate carrier codes accepted by Baidu Express endpoints. */
  fun toBaiduCodes(carrier: ParcelCarrier): List<String> = when (carrier) {
    ParcelCarrier.SF -> listOf("shunfeng")
    ParcelCarrier.ZTO -> listOf("zhongtong")
    ParcelCarrier.YTO -> listOf("yuantong")
    ParcelCarrier.STO -> listOf("shentong")
    ParcelCarrier.YUNDA -> listOf("yunda")
    ParcelCarrier.JD -> listOf("jd")
    ParcelCarrier.JT -> listOf("jtexpress", "jt")
    ParcelCarrier.EMS -> listOf("ems")
    ParcelCarrier.POST -> listOf("youzhengguonei", "youzhengbk")
    ParcelCarrier.DEPPON -> listOf("debangkuaidi", "debangwuliu")
    ParcelCarrier.CAINIAO -> listOf("danniao", "cainiao")
    ParcelCarrier.UNKNOWN -> emptyList()
  }

  /** Maps upstream carrier code or Chinese carrier display name back to [ParcelCarrier]. */
  fun fromUpstreamCarrierCode(rawCode: String?, rawName: String? = null): ParcelCarrier {
    val norm = rawCode.orEmpty().trim().lowercase(Locale.ROOT)
    val byCode = when (norm) {
      "shunfeng", "sf", "sfexpress", "shunfengkuaiyun" -> ParcelCarrier.SF
      "zhongtong", "zto", "zhongtongkuaiyun" -> ParcelCarrier.ZTO
      "yuantong", "yto" -> ParcelCarrier.YTO
      "shentong", "sto" -> ParcelCarrier.STO
      "yunda", "yd", "yundakuaiyun" -> ParcelCarrier.YUNDA
      "jd", "jingdong", "jdkuaiyun" -> ParcelCarrier.JD
      "jtexpress", "jt", "jitu" -> ParcelCarrier.JT
      "ems", "emsguoji", "emsbg" -> ParcelCarrier.EMS
      "youzhengguonei", "youzhengbk", "post", "chinapost", "youzhengdsbk" -> ParcelCarrier.POST
      "debangkuaidi", "debangwuliu", "deppon", "dbl" -> ParcelCarrier.DEPPON
      "danniao", "cainiao", "cainiaosudi", "cainiaozhisong" -> ParcelCarrier.CAINIAO
      else -> ParcelCarrier.UNKNOWN
    }
    if (byCode != ParcelCarrier.UNKNOWN) return byCode
    if (!rawName.isNullOrBlank()) {
      return ParcelPickupParser.inferCarrier("", rawName)
    }
    return ParcelCarrier.UNKNOWN
  }

  /** True for carriers that commonly require last-4 recipient/sender phone digits on web queries. */
  fun commonlyRequiresPhoneLast4(carrier: ParcelCarrier): Boolean =
    carrier == ParcelCarrier.SF || carrier == ParcelCarrier.ZTO || carrier == ParcelCarrier.JD

  /** Sanitizes user-entered phone tail to 4 ASCII digits, or empty if invalid. */
  fun normalizePhoneLast4(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    return if (digits.length >= 4) digits.takeLast(4) else ""
  }

  /** Strips optional JSONP callback wrapper such as `jQuery123({...});` or `/**/cb({...})`. */
  fun stripJsonp(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) return trimmed
    val startObj = trimmed.indexOf('{')
    val startArr = trimmed.indexOf('[')
    val start = when {
      startObj < 0 -> startArr
      startArr < 0 -> startObj
      else -> minOf(startObj, startArr)
    }
    if (start < 0) return trimmed
    val endChar = if (trimmed[start] == '{') '}' else ']'
    val end = trimmed.lastIndexOf(endChar)
    if (end <= start) return trimmed
    return trimmed.substring(start, end + 1)
  }

  /** Extracts `tokenV2` from Baidu search HTML/script payload, preserving its original encoding. */
  fun extractBaiduTokenV2(html: String): String {
    if (html.isBlank()) return ""
    val patterns = listOf(
      Regex("""pc_express\?[^"'\s<>]*[?&]tokenV2=([^"'&\s<>\\]{8,256})"""),
      Regex("""[?&]tokenV2=([^"'&\s<>\\]{8,256})"""),
      Regex("""tokenV2\s*[:=]\s*["']([^"'&\s<>\\]{8,256})["']"""),
      Regex(""""tokenV2"\s*:\s*"([^"\\]{8,256})""""),
    )
    for (regex in patterns) {
      val value = regex.find(html)?.groupValues?.getOrNull(1)?.trim()
      if (!value.isNullOrBlank()) return value
    }
    return ""
  }

  /** Extracts Baidu's auto-detected carrier code embedded in the `pc_express` URL on the search page. */
  fun extractBaiduSearchCarrier(html: String): ParcelCarrier {
    if (html.isBlank()) return ParcelCarrier.UNKNOWN
    val patterns = listOf(
      Regex("""pc_express\?[^"'\s<>]*[?&]com=([a-zA-Z0-9_]+)"""),
      Regex(""""com"\s*:\s*"([a-zA-Z0-9_]+)""""),
    )
    for (regex in patterns) {
      val code = regex.find(html)?.groupValues?.getOrNull(1)?.trim()
      val resolved = fromUpstreamCarrierCode(code)
      if (resolved != ParcelCarrier.UNKNOWN) return resolved
    }
    return ParcelCarrier.UNKNOWN
  }

  /** Parses Kuaidi100 `autonumber/auto` JSON array into best-matching [ParcelCarrier]. */
  fun parseKuaidi100AutoCarrier(rawBody: String): ParcelCarrier {
    val cleaned = stripJsonp(rawBody)
    if (!cleaned.startsWith("[")) return ParcelCarrier.UNKNOWN
    val arr = runCatching { json.parseToJsonElement(cleaned).jsonArray }.getOrNull() ?: return ParcelCarrier.UNKNOWN
    for (el in arr) {
      val obj = el as? JsonObject ?: continue
      val code = obj.optString("comCode")
      val name = obj.optString("name")
      val carrier = fromUpstreamCarrierCode(code, name)
      if (carrier != ParcelCarrier.UNKNOWN) return carrier
    }
    return ParcelCarrier.UNKNOWN
  }

  /** Parses Baidu Express `get_com` JSON/JSONP response into [ParcelCarrier]. */
  fun parseBaiduAutoCarrier(rawBody: String): ParcelCarrier {
    val cleaned = stripJsonp(rawBody)
    if (!cleaned.startsWith("{")) return ParcelCarrier.UNKNOWN
    val root = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull() ?: return ParcelCarrier.UNKNOWN
    val dataObj = root.optObject("data") ?: root
    val comCode = dataObj.optString("com").ifBlank { dataObj.optString("comCode") }
    val comName = dataObj.optString("company").ifBlank { dataObj.optString("comName") }
    return fromUpstreamCarrierCode(comCode, comName)
  }

  /** Parses Baidu Express (`alayn.baidu.com/express/appdetail/pc_express` / `express.baidu.com`) JSON/JSONP payload. */
  fun parseBaiduExpressResponse(
    rawBody: String,
    fallbackCarrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
  ): ParcelTrackingParseOutcome {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.NO_DATA,
        resolvedCarrier = fallbackCarrier,
        hint = "暂未查到物流记录",
      )
    }
    if (trimmed.startsWith("<") && containsAny(trimmed, VERIFY_HINT_KEYWORDS)) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED,
        resolvedCarrier = fallbackCarrier,
        hint = "查询通道触发安全验证，可在内置网页直接查看",
      )
    }

    val cleaned = stripJsonp(trimmed)
    val root = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull()
      ?: return ParcelTrackingParseOutcome(
        kind = if (containsAny(trimmed, VERIFY_HINT_KEYWORDS)) {
          ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED
        } else {
          ParcelTrackingOutcomeKind.PARSE_ERROR
        },
        resolvedCarrier = fallbackCarrier,
        hint = "物流数据格式异常，可尝试内置网页查件",
      )

    val topMsg = root.optString("msg").ifBlank { root.optString("message") }
    val topError = root.optString("error_code")
      .ifBlank { root.optString("status") }
      .ifBlank { root.optString("code") }
    val dataObj = root.optObject("data")
    val infoObj = dataObj?.optObject("info") ?: root.optObject("info")
    val officialServiceObj = dataObj?.optObject("officalService") ?: dataObj?.optObject("officialService")
    val detailMsg = listOf(
      topMsg,
      dataObj?.optString("msg").orEmpty(),
      infoObj?.optString("msg").orEmpty(),
      infoObj?.optString("reason").orEmpty(),
      infoObj?.optString("state_desc").orEmpty(),
    ).firstOrNull { it.isNotBlank() }.orEmpty()

    val rawCom = infoObj?.optString("com").orEmpty()
      .ifBlank { officialServiceObj?.optString("comCode").orEmpty() }
      .ifBlank { dataObj?.optString("com").orEmpty() }
      .ifBlank { root.optString("com") }
    val rawComName = infoObj?.optString("comName").orEmpty()
      .ifBlank { officialServiceObj?.optString("comName").orEmpty() }
      .ifBlank { dataObj?.optString("company").orEmpty() }
      .ifBlank { infoObj?.optString("company").orEmpty() }
    val resolvedCarrier = fromUpstreamCarrierCode(rawCom, rawComName)
      .takeIf { it != ParcelCarrier.UNKNOWN }
      ?: fallbackCarrier

    val contextArray = infoObj?.optArray("context")
      ?: dataObj?.optArray("context")
      ?: dataObj?.optArray("list")
      ?: infoObj?.optArray("list")
      ?: root.optArray("context")
    val events = parseEventList(contextArray)

    if (events.isNotEmpty()) {
      val stateCode = infoObj?.optString("state").orEmpty()
        .ifBlank { dataObj?.optString("state").orEmpty() }
        .ifBlank { infoObj?.optString("status").orEmpty() }
        .ifBlank { dataObj?.optString("status").orEmpty() }
      val status = inferWaybillStatus(stateCode, events)
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.SUCCESS,
        resolvedCarrier = resolvedCarrier,
        status = status,
        events = events,
        latestSummary = events.first().description,
      )
    }

    val combinedHints = "$topMsg $detailMsg"
    if (containsAny(combinedHints, PHONE_HINT_KEYWORDS)) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.NEEDS_PHONE_LAST4,
        resolvedCarrier = resolvedCarrier,
        hint = "该承运商需要验证收/寄件人手机号后 4 位",
      )
    }
    if (
      containsAny(combinedHints, VERIFY_HINT_KEYWORDS) ||
      combinedHints.contains("过期") ||
      topError == "403" ||
      topError == "-3" ||
      topError == "-1" ||
      topError == "11005"
    ) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED,
        resolvedCarrier = resolvedCarrier,
        hint = "公开查询通道触发校验或会话过期，可重试或点击内置网页查看",
      )
    }
    return ParcelTrackingParseOutcome(
      kind = ParcelTrackingOutcomeKind.NO_DATA,
      resolvedCarrier = resolvedCarrier,
      hint = if (commonlyRequiresPhoneLast4(resolvedCarrier)) {
        "暂无物流信息；${resolvedCarrier.displayName}常需验证手机尾号后 4 位或通过内置网页查看"
      } else {
        "暂无物流信息（可能刚发货尚未揽收，稍后将自动重试）"
      },
    )
  }

  /** Parses Kuaidi100 mobile public JSON (`m.kuaidi100.com/query`) response. */
  fun parseKuaidi100Response(
    rawBody: String,
    fallbackCarrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
  ): ParcelTrackingParseOutcome {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.NO_DATA,
        resolvedCarrier = fallbackCarrier,
        hint = "暂未查到物流记录",
      )
    }
    if (trimmed.startsWith("<")) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED,
        resolvedCarrier = fallbackCarrier,
        hint = "快递100 公开通道需要网页校验，可在内置网页直接查看",
      )
    }

    val cleaned = stripJsonp(trimmed)
    val root = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull()
      ?: return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.PARSE_ERROR,
        resolvedCarrier = fallbackCarrier,
        hint = "物流数据格式异常",
      )

    val statusCode = root.optString("status")
    val message = root.optString("message")
    val resolvedCarrier = fromUpstreamCarrierCode(root.optString("com"))
      .takeIf { it != ParcelCarrier.UNKNOWN }
      ?: fallbackCarrier
    val events = parseEventList(root.optArray("data"))

    if (statusCode == "200" && events.isNotEmpty()) {
      val state = root.optString("state")
      val waybillStatus = inferWaybillStatus(state, events)
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.SUCCESS,
        resolvedCarrier = resolvedCarrier,
        status = waybillStatus,
        events = events,
        latestSummary = events.first().description,
      )
    }

    if (containsAny(message, PHONE_HINT_KEYWORDS)) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.NEEDS_PHONE_LAST4,
        resolvedCarrier = resolvedCarrier,
        hint = "该承运商需要验证收/寄件人手机号后 4 位",
      )
    }
    if (statusCode == "403" || statusCode == "400" || containsAny(message, VERIFY_HINT_KEYWORDS)) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED,
        resolvedCarrier = resolvedCarrier,
        hint = "公开接口触发防爬校验，可一键在内置网页查看轨迹",
      )
    }
    return ParcelTrackingParseOutcome(
      kind = ParcelTrackingOutcomeKind.NO_DATA,
      resolvedCarrier = resolvedCarrier,
      hint = if (commonlyRequiresPhoneLast4(resolvedCarrier)) {
        "暂无物流信息；${resolvedCarrier.displayName}常需手机尾号后 4 位或内置网页查件"
      } else {
        "暂无物流信息（可能刚发货尚未揽收，稍后将自动重试）"
      },
    )
  }

  /**
   * Infers high-precision [ParcelWaybillStatus] combining Chinese campus semantics
   * (distinguishing station drop-off waiting for pickup from actual student sign-off)
   * with upstream numeric state codes.
   */
  fun inferWaybillStatus(
    rawStateCode: String?,
    events: List<ParcelTrackingEvent>,
  ): ParcelWaybillStatus {
    val validEvents = events.filterNot { isNoResultPlaceholder(it.description) }
    if (validEvents.isEmpty()) {
      return ParcelWaybillStatus.UNKNOWN
    }
    val latestEvent = validEvents.first()
    val latest = latestEvent.description
    if (SIGNED_STRONG_KEYWORDS.any { latest.contains(it) }) {
      return ParcelWaybillStatus.SIGNED
    }
    val mentionsStationHold = STATION_HOLD_KEYWORDS.any { latest.contains(it) }
    if (mentionsStationHold) {
      return ParcelWaybillStatus.AT_STATION
    }
    if (latest.contains("已签收") || latest.contains("签收") || latest.contains("已妥投")) {
      return ParcelWaybillStatus.SIGNED
    }
    if (OUT_FOR_DELIVERY_KEYWORDS.any { latest.contains(it) }) {
      return ParcelWaybillStatus.OUT_FOR_DELIVERY
    }
    if (EXCEPTION_KEYWORDS.any { latest.contains(it) }) {
      return ParcelWaybillStatus.EXCEPTION
    }

    return when (rawStateCode?.trim()) {
      "3" -> if (validEvents.size > 1 || latestEvent.timeText.isNotBlank()) {
        ParcelWaybillStatus.SIGNED
      } else {
        ParcelWaybillStatus.IN_TRANSIT
      }
      "5" -> ParcelWaybillStatus.OUT_FOR_DELIVERY
      "2", "4", "6" -> ParcelWaybillStatus.EXCEPTION
      "0", "1", "7", "8" -> ParcelWaybillStatus.IN_TRANSIT
      else -> ParcelWaybillStatus.IN_TRANSIT
    }
  }

  /**
   * Scans the most recent tracking events for an actionable campus pickup code so the user
   * can import it into the Pickup Board with one tap.
   */
  fun extractArrivalPickupCandidate(
    waybill: ParcelWaybill,
    events: List<ParcelTrackingEvent>,
  ): ParcelParseCandidate? {
    for (event in events.take(3)) {
      val parsed = ParcelPickupParser.parseSmsOrClipboard(
        rawText = event.description,
        defaultPlatform = waybill.platform,
      ).firstOrNull()
      if (parsed != null) {
        return parsed.copy(
          waybillNumber = parsed.waybillNumber.ifBlank { waybill.waybillNumber },
          carrier = parsed.carrier.takeIf { it != ParcelCarrier.UNKNOWN } ?: waybill.carrier,
        )
      }
    }
    return null
  }

  /** Extracts a recognizable campus station name from recent arrival tracking events if present. */
  fun extractArrivalStationName(events: List<ParcelTrackingEvent>): String {
    for (event in events.take(2)) {
      val desc = event.description
      if (STATION_HOLD_KEYWORDS.any { desc.contains(it) }) {
        val (station, _) = ParcelPickupParser.extractStationName(desc)
        if (station.isNotBlank() && station != "校园驿站") return station
      }
    }
    return ""
  }

  /**
   * Parses a structured DOM snapshot extracted from Baidu Mobile's official express card
   * (`m.baidu.com/s?word=...`) when direct JSON endpoints are unavailable.
   */
  fun parseBaiduWiseDomSnapshot(
    rawJson: String,
    fallbackCarrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
  ): ParcelTrackingParseOutcome {
    val trimmed = rawJson.trim()
    if (!trimmed.startsWith("{")) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.NO_DATA,
        resolvedCarrier = fallbackCarrier,
        hint = "暂无物流信息（可能刚发货尚未揽收）",
      )
    }
    val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
      ?: return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.PARSE_ERROR,
        resolvedCarrier = fallbackCarrier,
        hint = "物流数据格式异常",
      )

    val carrierName = root.optString("carrierName")
    val carrierCode = root.optString("carrierCode")
    val resolvedCarrier = fromUpstreamCarrierCode(carrierCode, carrierName)
      .takeIf { it != ParcelCarrier.UNKNOWN }
      ?: fallbackCarrier
    val statusText = root.optString("statusText")
    val events = parseEventList(root.optArray("events"))

    if (events.isNotEmpty()) {
      val mergedStatus = inferStatusFromText(statusText, events)
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.SUCCESS,
        resolvedCarrier = resolvedCarrier,
        status = mergedStatus,
        events = events,
        latestSummary = events.first().description,
      )
    }

    if (containsAny(statusText, PHONE_HINT_KEYWORDS)) {
      return ParcelTrackingParseOutcome(
        kind = ParcelTrackingOutcomeKind.NEEDS_PHONE_LAST4,
        resolvedCarrier = resolvedCarrier,
        hint = "该承运商需要验证收/寄件人手机号后 4 位",
      )
    }
    return ParcelTrackingParseOutcome(
      kind = ParcelTrackingOutcomeKind.NO_DATA,
      resolvedCarrier = resolvedCarrier,
      hint = "暂无物流信息（可能刚发货尚未揽收，稍后将自动重试）",
    )
  }

  private fun inferStatusFromText(
    statusText: String,
    events: List<ParcelTrackingEvent>,
  ): ParcelWaybillStatus {
    val fromEvents = inferWaybillStatus(null, events)
    if (fromEvents != ParcelWaybillStatus.IN_TRANSIT && fromEvents != ParcelWaybillStatus.UNKNOWN) {
      return fromEvents
    }
    return when {
      statusText.contains("待取") || statusText.contains("驿站") -> ParcelWaybillStatus.AT_STATION
      statusText.contains("派送") || statusText.contains("派件") -> ParcelWaybillStatus.OUT_FOR_DELIVERY
      statusText.contains("签收") -> ParcelWaybillStatus.SIGNED
      statusText.contains("异常") || statusText.contains("退回") -> ParcelWaybillStatus.EXCEPTION
      statusText.contains("揽") || statusText.contains("运输") || statusText.contains("在途") -> ParcelWaybillStatus.IN_TRANSIT
      else -> fromEvents
    }
  }

  /** Builds strictly HTTPS in-app WebView fallback URLs for zero-key real-time tracking. */
  fun buildWebFallbackUrls(
    waybillNumber: String,
    carrier: ParcelCarrier,
  ): List<ParcelTrackingWebFallback> {
    val cleanNu = waybillNumber.trim().uppercase(Locale.ROOT)
    if (cleanNu.isBlank()) return emptyList()
    val encodedNu = URLEncoder.encode(cleanNu, StandardCharsets.UTF_8.name())
    val kd100Code = toKuaidi100Code(carrier)
    val baiduUrl = "https://m.baidu.com/s?word=$encodedNu"
    val kd100Url = if (kd100Code.isNotBlank()) {
      "https://m.kuaidi100.com/result.jsp?nu=$encodedNu&com=${URLEncoder.encode(kd100Code, StandardCharsets.UTF_8.name())}"
    } else {
      "https://m.kuaidi100.com/result.jsp?nu=$encodedNu"
    }
    return listOf(
      ParcelTrackingWebFallback(
        label = "内置百度快递查件",
        url = baiduUrl,
        description = "免登录打开百度快递官方卡片，全承运商实时可用",
      ),
      ParcelTrackingWebFallback(
        label = "内置快递100查件",
        url = kd100Url,
        description = "备用快递100 移动查件页",
      ),
    )
  }

  internal fun formatEpochIfNumeric(rawTime: String): String {
    val trimmed = rawTime.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.matches(Regex("^\\d{10}$"))) {
      val epochSec = trimmed.toLongOrNull() ?: return trimmed
      return runCatching {
        Instant.ofEpochSecond(epochSec).atZone(SHANGHAI_ZONE).format(TIME_FORMATTER)
      }.getOrDefault(trimmed)
    }
    if (trimmed.matches(Regex("^\\d{13}$"))) {
      val epochMs = trimmed.toLongOrNull() ?: return trimmed
      return runCatching {
        Instant.ofEpochMilli(epochMs).atZone(SHANGHAI_ZONE).format(TIME_FORMATTER)
      }.getOrDefault(trimmed)
    }
    return trimmed
  }

  private fun parseEventList(array: JsonArray?): List<ParcelTrackingEvent> {
    if (array == null || array.isEmpty()) return emptyList()
    val out = ArrayList<ParcelTrackingEvent>(array.size)
    for (el in array) {
      val obj = el as? JsonObject ?: continue
      val desc = obj.optString("desc")
        .ifBlank { obj.optString("context") }
        .ifBlank { obj.optString("status_desc") }
        .ifBlank { obj.optString("content") }
        .trim()
      if (desc.isEmpty() || isNoResultPlaceholder(desc)) continue
      val timeText = obj.optString("ftime")
        .ifBlank { formatEpochIfNumeric(obj.optString("time")) }
        .ifBlank { obj.optString("acceptTime") }
        .trim()
      val location = obj.optString("location")
        .ifBlank { obj.optString("zone") }
        .ifBlank { obj.optString("areaName") }
        .trim()
      out += ParcelTrackingEvent(
        timeText = timeText,
        description = desc,
        location = location,
      )
    }
    return out
  }

  private fun containsAny(text: String, keywords: List<String>): Boolean {
    if (text.isBlank()) return false
    val lower = text.lowercase(Locale.ROOT)
    return keywords.any { lower.contains(it.lowercase(Locale.ROOT)) }
  }

  private fun JsonObject.optString(key: String): String {
    val el: JsonElement = this[key] ?: return ""
    val prim = el as? JsonPrimitive ?: return ""
    return prim.contentOrNull?.trim().orEmpty()
  }

  private fun JsonObject.optObject(key: String): JsonObject? = this[key] as? JsonObject

  private fun JsonObject.optArray(key: String): JsonArray? = this[key] as? JsonArray
}
