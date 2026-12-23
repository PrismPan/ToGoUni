package com.togouni.core.model.protocol

import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelParseCandidate
import com.togouni.core.model.ParcelPlatform
import java.util.Locale

/**
 * Pure-JVM on-device parser for campus parcel pickup SMS, notification text, clipboard paste,
 * and manual entries. Zero network calls, zero PII retention in normalized outputs.
 */
object ParcelPickupParser {

  private val HYPHEN_CHARS = Regex("[－—–−~～]")
  private val MULTI_SPACE = Regex("\\s+")

  // Explicit pickup-code context keywords
  private val PICKUP_CONTEXT_KEYWORDS = listOf(
    "取件码", "取货码", "提货码", "凭码", "凭证", "取件", "驿站", "快递柜",
    "丰巢", "菜鸟", "妈妈驿站", "兔喜", "多多买菜", "自提", "货架", "到站",
    "包裹", "快件", "快递已到", "凭取件码",
  )

  // Product / promotional context keywords that disqualify ambiguous letter-digit codes (e.g. K-5211)
  private val PRODUCT_NOISE_KEYWORDS = listOf(
    "已售", "包邮", "领券", "满减", "型号", "导热", "规格", "折", "元起", "旗舰店", "直播间",
  )

  // 1) Labeled pickup code: e.g. 取件码：12-3-4567 / 凭 A-2-108 / 取件码 72365 / 取件码为B-13016
  private val LABELED_CODE_REGEX = Regex(
    "(?:取件码|取货码|提货码|提取码|凭码|凭)[：:是为\\s【\\[]*([A-Za-z]{0,3}\\d{1,4}(?:-[A-Za-z0-9]{1,6}){1,3}|[A-Za-z]{1,3}-\\d{3,6}|[A-Za-z]\\d{4,6}|\\d{4,9})",
  )

  // 2) Structured 3-segment shelf code: e.g. 12-3-4567, 101-2-3045, A2-1-809, A-2-108
  private val THREE_SEG_CODE_REGEX = Regex(
    "(?<![A-Za-z0-9-])((?:[A-Za-z]{1,2}\\d{0,3}|\\d{1,3})-\\d{1,3}-\\d{2,6})(?![A-Za-z0-9-])",
  )

  // 3) Structured 2-segment letter-digit or short-shelf code: e.g. B-13016, 12-4058
  private val TWO_SEG_CODE_REGEX = Regex("(?<![A-Za-z0-9.-])([A-Za-z]{1,3}-\\d{3,6}|\\d{1,3}-\\d{3,6})(?![A-Za-z0-9.-])")

  // 4) Date pattern to reject: e.g. 2026-12-19, 2026-11
  private val YEAR_DATE_REGEX = Regex("^(?:19|20)\\d{2}-\\d{1,2}(?:-\\d{1,2})?$")

  // 5) Phone / hotline pattern to reject
  private val PHONE_HYPHEN_REGEX = Regex("^(?:1[3-9]\\d-\\d{4}-\\d{4}|400-\\d{3}-\\d{4}|0\\d{2,3}-\\d{7,8})$")
  private val PURE_PHONE_REGEX = Regex("^1[3-9]\\d{9}$")

  // Waybill extraction patterns
  private val LABELED_WAYBILL_REGEX = Regex(
    "(?:运单号|快递单号|单号|包裹号)[：:是为\\s]*([A-Za-z]{0,4}\\d{10,18})",
  )
  private val PREFIXED_WAYBILL_REGEX = Regex(
    "(?<![A-Za-z0-9])((?:SF|YT|JT|JDVA|JDVB|JDVC|JD|JDX|STO|ZTO|YD|EMS|DPK|CN)\\d{10,16})(?![A-Za-z0-9])",
    RegexOption.IGNORE_CASE,
  )
  private val CARRIER_NUMERIC_WAYBILL_REGEX = Regex(
    "(?:顺丰(?:速运|快递)?|中通(?:快递)?|圆通(?:速递|快递)?|申通(?:快递)?|韵达(?:快递)?|极兔(?:速递|快递)?|京东(?:物流|快递)?|邮政(?:快递包裹|快递)?|EMS|德邦(?:快递|物流)?|菜鸟(?:速递)?)[\\s:：]*(\\d{12,16})(?!\\d)",
    RegexOption.IGNORE_CASE,
  )
  private val PURE_CARRIER_BADGE_LINE_REGEX = Regex(
    "^(?:顺丰|中通|圆通|申通|韵达|极兔|京东|邮政|EMS|德邦|菜鸟)(?:快递|速运|速递|物流)?$",
    RegexOption.IGNORE_CASE,
  )

  // Station name patterns
  private val TEMP_STATION_PIPE_REGEX = Regex(
    "(临时场地\\d*\\s*[|｜]\\s*[\\u4e00-\\u9fa5A-Za-z0-9（）()\\s]{2,32})",
  )
  private val BRACKET_TAG_REGEX = Regex("[【\\[]([^】\\]]{2,24})[】\\]]")
  private val STATION_PHRASE_REGEX = Regex(
    "([\\u4e00-\\u9fa5A-Za-z0-9（）()]{1,40}?(?:菜鸟驿站|妈妈驿站|兔喜生活|兔喜快递超市|快递驿站|驿站|邮政快递|丰巢快递柜|快递柜|自提柜|自提点|服务站|快递超市|收发室|服务中心))",
  )
  private val STATION_PREFIX_SPLIT_REGEX = Regex(
    ".*(?:已到达|已送达|送达|送至|已到|到达|已放入|放入|已存入|存入|寄存在|请到|请前往|前往|位于|到达了|在)",
  )
  private val ADDRESS_NOISE_REGEX = Regex("(?:省|市|区|县|镇|街道|路\\d+号|\\d+号楼|\\d+栋|\\d+单元)")

  /**
   * Parses one or multiple pasted SMS / notification blocks into deduplicated pickup candidates.
   */
  fun parseSmsOrClipboard(
    rawText: String,
    defaultPlatform: ParcelPlatform = ParcelPlatform.MANUAL,
  ): List<ParcelParseCandidate> {
    val cleaned = normalizeText(rawText)
    if (cleaned.isBlank()) return emptyList()

    val segments = splitIntoBlocks(cleaned)
    val seenCodes = LinkedHashSet<String>()
    val results = mutableListOf<ParcelParseCandidate>()

    for (block in segments) {
      val candidate = parseSingleBlock(block, defaultPlatform) ?: continue
      val dedupKey = candidate.pickupCode.uppercase(Locale.ROOT)
      if (seenCodes.add(dedupKey)) {
        results += candidate
      }
    }
    return results
  }

  /**
   * Parses a user-entered manual pickup code with relaxed validation
   * (supports 4–9 digit pure numbers like `72365` and compact `B13016` formats).
   */
  fun parseManualInput(
    rawCode: String,
    stationName: String = "",
    campusZone: String = "",
    waybillNumber: String = "",
    platform: ParcelPlatform = ParcelPlatform.MANUAL,
  ): ParcelParseCandidate? {
    val normalizedCode = normalizeCode(rawCode)
    if (normalizedCode.isBlank()) return null

    val isValidManual =
      normalizedCode.matches(Regex("^[A-Za-z0-9]{1,4}(?:-[A-Za-z0-9]{1,6}){1,3}$")) ||
        normalizedCode.matches(Regex("^[A-Za-z]{1,3}\\d{3,7}$")) ||
        normalizedCode.matches(Regex("^\\d{4,9}$"))

    if (!isValidManual) return null
    if (YEAR_DATE_REGEX.matches(normalizedCode) || PHONE_HYPHEN_REGEX.matches(normalizedCode)) return null

    val cleanedWaybill = waybillNumber.trim().uppercase(Locale.ROOT)
      .takeIf { it.matches(Regex("^[A-Z0-9]{8,22}$")) && !PURE_PHONE_REGEX.matches(it) }
      .orEmpty()
    val inferredZone = campusZone.ifBlank { detectCampusZone(stationName) }
    val carrier = if (cleanedWaybill.isNotEmpty()) {
      inferCarrier(cleanedWaybill, stationName)
    } else {
      ParcelCarrier.UNKNOWN
    }

    return ParcelParseCandidate(
      pickupCode = normalizedCode,
      stationName = stationName.trim().ifBlank { "校园驿站" },
      campusZone = inferredZone,
      platform = platform,
      waybillNumber = cleanedWaybill,
      carrier = carrier,
      confidence = 100,
    )
  }

  /**
   * Extracts a normalized waybill number from clipboard/scan text, rejecting phone numbers.
   */
  fun extractWaybillNumber(rawText: String): String? {
    val text = normalizeText(rawText)
    if (text.isBlank()) return null

    LABELED_WAYBILL_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { match ->
      val upper = match.uppercase(Locale.ROOT)
      if (!PURE_PHONE_REGEX.matches(upper)) return upper
    }

    PREFIXED_WAYBILL_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { match ->
      return match.uppercase(Locale.ROOT)
    }

    CARRIER_NUMERIC_WAYBILL_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { match ->
      if (!PURE_PHONE_REGEX.matches(match)) return match
    }

    // Pure-digit single-token scan input (12-16 digits, not a phone number)
    val trimmed = text.trim()
    if (trimmed.matches(Regex("^\\d{12,16}$")) && !PURE_PHONE_REGEX.matches(trimmed)) {
      return trimmed
    }

    return null
  }

  /**
   * Infers carrier from waybill prefix or surrounding text keywords.
   */
  fun inferCarrier(waybillNumber: String, contextText: String = ""): ParcelCarrier {
    val upper = waybillNumber.trim().uppercase(Locale.ROOT)
    return when {
      upper.startsWith("SF") -> ParcelCarrier.SF
      upper.startsWith("YT") -> ParcelCarrier.YTO
      upper.startsWith("JT") -> ParcelCarrier.JT
      upper.startsWith("JD") -> ParcelCarrier.JD
      upper.startsWith("STO") -> ParcelCarrier.STO
      upper.startsWith("ZTO") -> ParcelCarrier.ZTO
      upper.startsWith("YD") -> ParcelCarrier.YUNDA
      upper.startsWith("EMS") || upper.startsWith("EA") || upper.startsWith("EB") -> ParcelCarrier.EMS
      upper.startsWith("DPK") -> ParcelCarrier.DEPPON
      upper.startsWith("CN") -> ParcelCarrier.CAINIAO
      upper.matches(Regex("^73\\d{12}$|^75\\d{12}$|^78\\d{12}$")) -> ParcelCarrier.ZTO
      upper.matches(Regex("^77\\d{13}$")) -> ParcelCarrier.STO
      upper.matches(Regex("^43\\d{13}$|^46\\d{13}$|^31\\d{11}$")) -> ParcelCarrier.YUNDA
      upper.matches(Regex("^98\\d{11,13}$|^97\\d{11,13}$")) -> ParcelCarrier.POST
      else -> inferCarrierFromKeywords(contextText)
    }
  }

  /**
   * Extracts the highest-scoring station name and Tiangong campus zone (`东苑` / `西苑`).
   */
  fun extractStationName(rawText: String): Pair<String, String> {
    val text = normalizeText(rawText)
    val zone = detectCampusZone(text)

    // Prioritize explicit temporary campus station headers (e.g. "临时场地1 | 天津工业大学望星体>")
    val candidates = LinkedHashMap<String, Int>()
    TEMP_STATION_PIPE_REGEX.findAll(text).forEach { match ->
      val phrase = cleanupTempStationPhrase(match.groupValues[1])
      if (phrase.length in 4..36) {
        val bonus = if (phrase.contains("天工") || phrase.contains("工业大学") || phrase.contains("望星") || phrase.contains("东苑") || phrase.contains("西苑")) 4 else 0
        candidates[phrase] = maxOf(candidates[phrase] ?: 0, 9 + bonus)
      }
    }

    // Prioritize explicit Tiangong East/West campus station mentions
    STATION_PHRASE_REGEX.findAll(text).forEach { match ->
      val phrase = cleanupStationPhrase(match.groupValues[1])
      if (phrase.length in 2..24) {
        val score = scoreStationCandidate(phrase)
        if (score > 0) {
          candidates[phrase] = maxOf(candidates[phrase] ?: 0, score)
        }
      }
    }

    // Fallback to bracketed SMS sender tags like 【菜鸟驿站】 or 【丰巢】
    BRACKET_TAG_REGEX.findAll(text).forEach { match ->
      val tag = cleanupStationPhrase(match.groupValues[1])
      val score = scoreStationCandidate(tag)
      if (score > 0) {
        candidates[tag] = maxOf(candidates[tag] ?: 0, score)
      }
    }

    val best = candidates.entries.maxByOrNull { it.value }?.key
      ?: when {
        zone == "东苑" -> "工业大学东苑邮政快递"
        zone == "西苑" -> "天津工业大学体育场西侧菜鸟驿站"
        text.contains("菜鸟") -> "菜鸟驿站"
        text.contains("丰巢") -> "丰巢快递柜"
        text.contains("京东") -> "京东快递站"
        text.contains("拼多多") || text.contains("多多买菜") -> "多多驿站"
        else -> "校园驿站"
      }

    return best to zone
  }

  fun detectCampusZone(text: String): String = when {
    text.contains("东苑") || text.contains("东区") || text.contains("东侧") -> "东苑"
    text.contains("西苑") || text.contains("西区") || text.contains("体育场西侧") || text.contains("望星") || text.contains("西侧") -> "西苑"
    text.contains("软件园") -> "软件园"
    else -> ""
  }

  fun detectPlatform(text: String, defaultPlatform: ParcelPlatform): ParcelPlatform = when {
    text.contains("拼多多") || text.contains("多多买菜") || text.contains("多多驿站") -> ParcelPlatform.PINDUODUO
    text.contains("菜鸟") -> ParcelPlatform.CAINIAO
    text.contains("淘宝") || text.contains("天猫") -> ParcelPlatform.TAOBAO
    text.contains("京东") -> ParcelPlatform.JD
    else -> defaultPlatform
  }

  fun normalizeCode(raw: String): String =
    raw.trim()
      .replace(HYPHEN_CHARS, "-")
      .replace(Regex("\\s*-\\s*"), "-")
      .replace(" ", "")
      .uppercase(Locale.ROOT)

  private fun parseSingleBlock(
    block: String,
    defaultPlatform: ParcelPlatform,
  ): ParcelParseCandidate? {
    val hasPickupContext = PICKUP_CONTEXT_KEYWORDS.any { block.contains(it) }
    val hasProductNoise = PRODUCT_NOISE_KEYWORDS.any { block.contains(it) }

    // 1. Labeled code (highest confidence)
    val labeled = LABELED_CODE_REGEX.find(block)?.groupValues?.getOrNull(1)
      ?.let(::normalizeCode)
      ?.takeIf { isSafeAutoCode(it, isLabeled = true) }

    // 2. Three-segment code (e.g. 12-3-4567) — reject only if clear product noise without pickup context
    val threeSeg = if (labeled == null && !(hasProductNoise && !hasPickupContext)) {
      THREE_SEG_CODE_REGEX.find(block)?.groupValues?.getOrNull(1)
        ?.let(::normalizeCode)
        ?.takeIf { isSafeAutoCode(it, isLabeled = false) }
    } else {
      null
    }

    // 3. Two-segment code (e.g. B-13016 / 12-4058) — strictly requires pickup context and no product noise
    val twoSeg = if (labeled == null && threeSeg == null && hasPickupContext && !hasProductNoise) {
      TWO_SEG_CODE_REGEX.find(block)?.groupValues?.getOrNull(1)
        ?.let(::normalizeCode)
        ?.takeIf { isSafeAutoCode(it, isLabeled = false) }
    } else {
      null
    }

    val pickupCode = labeled ?: threeSeg ?: twoSeg ?: return null
    val confidence = when {
      labeled != null -> 95
      threeSeg != null && hasPickupContext -> 90
      threeSeg != null -> 75
      else -> 70
    }

    val (stationName, campusZone) = extractStationName(block)
    val waybill = extractWaybillNumber(block).orEmpty()
    val carrier = inferCarrier(waybill, block)
    val platform = detectPlatform(block, defaultPlatform)

    return ParcelParseCandidate(
      pickupCode = pickupCode,
      stationName = stationName,
      campusZone = campusZone,
      platform = platform,
      waybillNumber = waybill,
      carrier = carrier,
      confidence = confidence,
    )
  }

  private fun isSafeAutoCode(code: String, isLabeled: Boolean): Boolean {
    if (code.length !in 4..18) return false
    if (YEAR_DATE_REGEX.matches(code)) return false
    if (PHONE_HYPHEN_REGEX.matches(code)) return false
    if (PURE_PHONE_REGEX.matches(code)) return false
    // Reject pure numbers unless explicitly labeled by 取件码/取货码
    if (code.matches(Regex("^\\d+$")) && !isLabeled) return false
    // Reject 10+ digit pure numbers even when labeled (likely phone/order/waybill)
    if (code.matches(Regex("^\\d{10,}$"))) return false
    return true
  }

  private fun splitIntoBlocks(text: String): List<String> {
    val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.size <= 1) return listOf(text)

    val blocks = mutableListOf<String>()
    val currentLines = mutableListOf<String>()
    var currentStationHeader = ""

    fun lineContainsPickupCode(line: String): Boolean {
      if (LABELED_CODE_REGEX.containsMatchIn(line)) return true
      val three = THREE_SEG_CODE_REGEX.find(line)?.groupValues?.getOrNull(1)?.let(::normalizeCode)
      return three != null && isSafeAutoCode(three, isLabeled = false)
    }

    fun isStationHeaderLine(line: String): Boolean {
      if (lineContainsPickupCode(line)) return false
      return TEMP_STATION_PIPE_REGEX.containsMatchIn(line) ||
        (STATION_PHRASE_REGEX.containsMatchIn(line) && line.length <= 42)
    }

    fun flushCurrent() {
      if (currentLines.isNotEmpty()) {
        blocks += currentLines.joinToString(" ").trim()
        currentLines.clear()
      }
    }

    for (line in lines) {
      val currentHasCode = currentLines.any(::lineContainsPickupCode)
      when {
        line.startsWith("【") || line.startsWith("[") -> {
          flushCurrent()
          currentLines += line
        }
        isStationHeaderLine(line) -> {
          currentStationHeader = line
          if (currentHasCode) {
            flushCurrent()
          }
          currentLines += line
        }
        currentHasCode && lineContainsPickupCode(line) -> {
          // Carry trailing pure carrier badge line (e.g. "圆通") into the new card to avoid cross-card carrier bleed
          val carriedCarrier = if (currentLines.size >= 2 && PURE_CARRIER_BADGE_LINE_REGEX.matches(currentLines.last())) {
            currentLines.removeAt(currentLines.lastIndex)
          } else {
            null
          }
          flushCurrent()
          if (currentStationHeader.isNotBlank()) {
            currentLines += currentStationHeader
          }
          if (carriedCarrier != null) {
            currentLines += carriedCarrier
          }
          currentLines += line
        }
        else -> {
          currentLines += line
        }
      }
    }
    flushCurrent()
    return blocks
  }

  private fun cleanupTempStationPhrase(raw: String): String =
    raw.trim()
      .replace(Regex("(?:查看地址|求助).*$"), "")
      .replace(Regex("\\s*[|｜]\\s*"), " | ")
      .trim(' ', '>', '＞', '，', '。', '：', ':')

  private fun cleanupStationPhrase(raw: String): String =
    raw.trim()
      .replace(STATION_PREFIX_SPLIT_REGEX, "")
      .trim(' ', '，', '。', '：', ':', '(', ')', '（', '）')

  private fun scoreStationCandidate(phrase: String): Int {
    if (phrase.isBlank()) return 0
    if (ADDRESS_NOISE_REGEX.containsMatchIn(phrase) && !phrase.contains("天工大") && !phrase.contains("天津工业大学")) {
      return 0
    }
    var score = when {
      phrase.contains("驿站") || phrase.contains("邮政快递") -> 5
      phrase.contains("快递柜") || phrase.contains("丰巢") || phrase.contains("自提") ||
        phrase.contains("服务站") || phrase.contains("快递超市") || phrase.contains("收发室") -> 3
      phrase.contains("服务中心") -> 1
      else -> 0
    }
    if (score > 0 && (phrase.contains("天工") || phrase.contains("工业大学") || phrase.contains("东苑") || phrase.contains("西苑") || phrase.contains("体育场西侧") || phrase.contains("望星"))) {
      score += 3
    }
    return score
  }

  private fun inferCarrierFromKeywords(text: String): ParcelCarrier = when {
    text.contains("顺丰") -> ParcelCarrier.SF
    text.contains("中通") -> ParcelCarrier.ZTO
    text.contains("圆通") -> ParcelCarrier.YTO
    text.contains("申通") -> ParcelCarrier.STO
    text.contains("韵达") -> ParcelCarrier.YUNDA
    text.contains("京东") -> ParcelCarrier.JD
    text.contains("极兔") -> ParcelCarrier.JT
    text.contains("EMS", ignoreCase = true) -> ParcelCarrier.EMS
    text.contains("邮政") -> ParcelCarrier.POST
    text.contains("德邦") -> ParcelCarrier.DEPPON
    text.contains("菜鸟") -> ParcelCarrier.CAINIAO
    else -> ParcelCarrier.UNKNOWN
  }

  private fun normalizeText(raw: String): String =
    raw.replace("\r\n", "\n")
      .replace('\r', '\n')
      .replace(HYPHEN_CHARS, "-")
      .lines()
      .joinToString("\n") { it.replace(MULTI_SPACE, " ").trim() }
      .trim()
}
