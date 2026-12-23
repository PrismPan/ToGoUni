package com.togouni.connector.ujing

import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingStoreDeviceTag
import com.togouni.core.model.UjingStoreSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal data class UjingStoreCounts(
  val idleWasher: Int,
  val totalWasher: Int,
  val idleDryer: Int,
  val totalDryer: Int,
  val tags: List<UjingStoreDeviceTag> = emptyList(),
)

/**
 * Stateless JSON, distance, timestamp, BLE frame, and QR payload parsers for `:connector:ujing`.
 */
internal object UjingJsonParser {
  private val UJING_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
  private val UJING_TIME_DISPLAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
  private val UJING_FULL_SECONDS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
  private val UJING_MINUTES_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
  private val DISTANCE_NUMBER_REGEX = Regex("""\d+(?:\.\d+)?""")

  fun parseStoreDeviceCounts(obj: JsonObject): UjingStoreCounts {
    var idleWasher = obj["idleWasherCount"].asIntOrNull()
      ?: obj["washerIdleNum"].asIntOrNull()
      ?: obj["freeWasherNum"].asIntOrNull()
      ?: obj["washerFreeCount"].asIntOrNull()
      ?: obj["idleCount"].asIntOrNull()
      ?: obj["freeNum"].asIntOrNull()
      ?: -1
    var totalWasher = obj["totalWasherCount"].asIntOrNull()
      ?: obj["washerTotalNum"].asIntOrNull()
      ?: obj["washerNum"].asIntOrNull()
      ?: obj["washerCount"].asIntOrNull()
      ?: obj["totalCount"].asIntOrNull()
      ?: obj["totalNum"].asIntOrNull()
      ?: -1
    var idleDryer = obj["idleDryerCount"].asIntOrNull()
      ?: obj["dryerIdleNum"].asIntOrNull()
      ?: obj["freeDryerNum"].asIntOrNull()
      ?: obj["dryerFreeCount"].asIntOrNull()
      ?: -1
    var totalDryer = obj["totalDryerCount"].asIntOrNull()
      ?: obj["dryerTotalNum"].asIntOrNull()
      ?: obj["dryerNum"].asIntOrNull()
      ?: obj["dryerCount"].asIntOrNull()
      ?: -1

    val parsedTags = mutableListOf<UjingStoreDeviceTag>()
    val typeList = (obj["storeInfo"] as? JsonArray)
      ?: (obj["deviceTags"] as? JsonArray)
      ?: (obj["deviceTypeList"] as? JsonArray)
      ?: (obj["deviceTypeInfo"] as? JsonArray)
      ?: (obj["deviceCountList"] as? JsonArray)
    if (typeList != null) {
      var wIdle = 0
      var wTotal = 0
      var dIdle = 0
      var dTotal = 0
      typeList.forEach { elem ->
        val item = elem as? JsonObject ?: return@forEach
        val name = item["deviceTypeName"].asStringOrNull() ?: item["name"].asStringOrNull() ?: ""
        val typeId = item["deviceTypeId"].asIntOrNull() ?: item["typeId"].asIntOrNull() ?: 0
        val idle = item["access"].asIntOrNull()
          ?: item["idleNum"].asIntOrNull()
          ?: item["idleCount"].asIntOrNull()
          ?: item["freeCount"].asIntOrNull()
          ?: item["freeNum"].asIntOrNull()
          ?: 0
        val total = item["num"].asIntOrNull()
          ?: item["totalNum"].asIntOrNull()
          ?: item["totalCount"].asIntOrNull()
          ?: item["count"].asIntOrNull()
          ?: 0
        if (name.isNotBlank() || total > 0) {
          parsedTags += UjingStoreDeviceTag(
            deviceTypeId = typeId,
            deviceTypeName = name.ifBlank { "洗衣设备" },
            idleCount = idle.coerceAtLeast(0),
            totalCount = total.coerceAtLeast(idle.coerceAtLeast(0)),
          )
        }
        if (name.contains("烘") || name.contains("干衣") || typeId == 2 || typeId == 3) {
          dIdle += idle.coerceAtLeast(0)
          dTotal += total.coerceAtLeast(0)
        } else {
          wIdle += idle.coerceAtLeast(0)
          wTotal += total.coerceAtLeast(0)
        }
      }
      if (idleWasher < 0) idleWasher = wIdle
      if (totalWasher < 0) totalWasher = wTotal
      if (idleDryer < 0) idleDryer = dIdle
      if (totalDryer < 0) totalDryer = dTotal
    }

    return UjingStoreCounts(
      idleWasher = idleWasher.coerceAtLeast(0),
      totalWasher = totalWasher.coerceAtLeast(0),
      idleDryer = idleDryer.coerceAtLeast(0),
      totalDryer = totalDryer.coerceAtLeast(0),
      tags = parsedTags,
    )
  }

  fun extractStoreDeviceTags(data: JsonElement): List<UjingStoreDeviceTag> {
    val obj = data as? JsonObject ?: return emptyList()
    val arr = (obj["deviceTags"] as? JsonArray)
      ?: (obj["storeInfo"] as? JsonArray)
      ?: (obj["deviceTypeList"] as? JsonArray)
      ?: return emptyList()
    return arr.mapNotNull { elem ->
      val item = elem as? JsonObject ?: return@mapNotNull null
      val typeId = item["deviceTypeId"].asIntOrNull() ?: item["typeId"].asIntOrNull() ?: 0
      val name = item["deviceTypeName"].asStringOrNull() ?: item["name"].asStringOrNull() ?: ""
      val idle = item["idleNum"].asIntOrNull()
        ?: item["access"].asIntOrNull()
        ?: item["idleCount"].asIntOrNull()
        ?: item["freeNum"].asIntOrNull()
        ?: 0
      val total = item["totalNum"].asIntOrNull()
        ?: item["num"].asIntOrNull()
        ?: item["totalCount"].asIntOrNull()
        ?: item["count"].asIntOrNull()
        ?: 0
      if (name.isBlank() && total <= 0) return@mapNotNull null
      UjingStoreDeviceTag(
        deviceTypeId = typeId,
        deviceTypeName = name.ifBlank { "洗衣设备" },
        idleCount = idle.coerceAtLeast(0),
        totalCount = total.coerceAtLeast(idle.coerceAtLeast(0)),
      )
    }
  }

  fun extractStoreDeviceObjects(data: JsonElement): List<JsonObject> {
    val direct = extractArray(data, "deviceList", "devices", "washerList", "list", "items")
    if (direct.isNotEmpty()) return direct.mapNotNull { it as? JsonObject }
    val obj = data as? JsonObject ?: return emptyList()
    val grouped = (obj["floorList"] as? JsonArray) ?: (obj["categoryList"] as? JsonArray) ?: return emptyList()
    return grouped.flatMap { groupElem ->
      val groupObj = groupElem as? JsonObject ?: return@flatMap emptyList()
      extractArray(groupObj, "deviceList", "devices", "list").mapNotNull { it as? JsonObject }
    }
  }

  fun parseDeviceOnline(obj: JsonObject): Boolean {
    obj["isOnline"].asBooleanOrNull()?.let { return it }
    obj["online"].asBooleanOrNull()?.let { return it }
    obj["onlineStatus"].asIntOrNull()?.let { return it == 1 }
    val statusStr = obj["status"].asStringOrNull()?.lowercase()
    if (statusStr == "offline" || statusStr == "离线") return false
    return true
  }

  fun parseDeviceIdle(obj: JsonObject, isOnline: Boolean, remainMinutes: Int): Boolean {
    if (!isOnline) return false
    obj["isIdle"].asBooleanOrNull()?.let { return it }
    obj["idle"].asBooleanOrNull()?.let { return it }
    obj["canUse"].asBooleanOrNull()?.let { return it }
    obj["createOrderEnabled"].asBooleanOrNull()?.let { return it }
    val workStatus = obj["workStatus"].asIntOrNull()
      ?: obj["runStatus"].asIntOrNull()
      ?: obj["useStatus"].asIntOrNull()
    if (workStatus != null) return workStatus == 0 && remainMinutes <= 0
    val statusStr = (obj["deviceStatus"].asStringOrNull() ?: obj["status"].asStringOrNull())?.lowercase()
    return when (statusStr) {
      "idle", "free", "available", "空闲", "0" -> remainMinutes <= 0
      "busy", "running", "fault", "offline", "使用中", "故障", "离线" -> false
      else -> remainMinutes <= 0
    }
  }

  fun isPayUrlScheme(value: String): Boolean {
    val lower = value.trim().lowercase()
    return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("alipays://")
  }

  fun extractOrderInfoAndPayUrl(json: Json, obj: JsonObject): Pair<String, String> {
    val payInfoElem = obj["payInfo"]
    val payInfoObj = when (payInfoElem) {
      is JsonObject -> payInfoElem
      is JsonPrimitive -> payInfoElem.contentOrNull?.trim()
        ?.takeIf { it.startsWith("{") }
        ?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
      else -> null
    }
    val rawPayInfoStr = if (payInfoObj == null) payInfoElem.asStringOrNull()?.trim().orEmpty() else ""
    val rawOrderCandidate = payInfoObj?.get("orderInfo").asStringOrNull()?.trim()
      ?: obj["orderInfo"].asStringOrNull()?.trim()
      ?: obj["alipayOrderInfo"].asStringOrNull()?.trim()
      ?: obj["signStr"].asStringOrNull()?.trim()
      ?: rawPayInfoStr.takeIf { it.isNotBlank() && !it.startsWith("{") }
      ?: ""
    val rawUrlCandidate = payInfoObj?.get("url").asStringOrNull()?.trim()
      ?: obj["url"].asStringOrNull()?.trim()
      ?: ""
    return if (isPayUrlScheme(rawOrderCandidate)) {
      "" to rawUrlCandidate.ifBlank { rawOrderCandidate }
    } else {
      rawOrderCandidate to rawUrlCandidate
    }
  }

  fun parsePayStatus(data: JsonElement): UjingPayStatusResult = when (data) {
    is JsonPrimitive -> {
      val raw = data.contentOrNull.orEmpty()
      UjingPayStatusResult(
        paid = raw == "3" || raw.equals("true", ignoreCase = true) || raw.equals("PAID", ignoreCase = true),
        status = raw,
      )
    }
    is JsonObject -> {
      val status = data["status"].asStringOrNull()
        ?: data["payStatus"].asStringOrNull()
        ?: data["orderStatus"].asStringOrNull()
        ?: ""
      val paidFlag = data["paid"].asBooleanOrNull() ?: data["isPay"].asBooleanOrNull()
      val paid = paidFlag ?: (status == "3" || status.equals("PAID", ignoreCase = true) || status.equals("SUCCESS", ignoreCase = true))
      val msg = data["message"].asStringOrNull() ?: data["statusDesc"].asStringOrNull() ?: ""
      UjingPayStatusResult(paid = paid, status = status, message = msg)
    }
    else -> UjingPayStatusResult(paid = false, status = "")
  }

  fun parseCypressResult(data: JsonElement): UjingCypressBleResult {
    val obj = data as? JsonObject
    val commandHex = extractCommandHex(data)
    val ackHex = obj?.get("ack").asStringOrNull()
      ?: obj?.get("ackData").asStringOrNull()
      ?: obj?.get("ackCommand").asStringOrNull()
    val finished = obj?.get("finished").asBooleanOrNull()
      ?: obj?.get("isFinish").asBooleanOrNull()
      ?: obj?.get("complete").asBooleanOrNull()
      ?: (obj?.get("status").asIntOrNull() == 1 && commandHex.isNullOrBlank())
    return UjingCypressBleResult(commandHex, ackHex, finished, data)
  }

  fun parseDryerFrameResponse(data: JsonElement): UjingDryerFrameResponse {
    val frames = mutableListOf<String>()
    val ackFrames = mutableListOf<String>()
    var finished = false
    when (data) {
      is JsonPrimitive -> data.contentOrNull?.takeIf { it.isNotBlank() }?.let { frames += it }
      is JsonArray -> extractFrameHexes(data, frames)
      is JsonObject -> {
        finished = data["finished"].asBooleanOrNull() ?: data["isFinish"].asBooleanOrNull() ?: false
        val primaryArr = (data["packageList"] as? JsonArray)
          ?: (data["commands"] as? JsonArray)
          ?: (data["frames"] as? JsonArray)
          ?: (data["commandList"] as? JsonArray)
          ?: (data["list"] as? JsonArray)
        if (primaryArr != null) {
          extractFrameHexes(primaryArr, frames)
        } else {
          listOf("orderCommand", "washCommand").forEach { key ->
            val nested = data[key] as? JsonObject ?: return@forEach
            val inner = nested["data"]
            when (inner) {
              is JsonArray -> extractFrameHexes(inner, frames)
              is JsonPrimitive -> inner.contentOrNull?.takeIf { it.isNotBlank() }?.let { frames += it }
              is JsonObject -> {
                val arr = (inner["packages"] as? JsonArray) ?: (inner["packageList"] as? JsonArray)
                if (arr != null) extractFrameHexes(arr, frames) else extractCommandHex(inner)?.let { frames += it }
              }
              else -> Unit
            }
          }
          if (frames.isEmpty()) extractCommandHex(data)?.let { frames += it }
        }
        val ackArr = (data["ackList"] as? JsonArray) ?: (data["ackFrames"] as? JsonArray)
        if (ackArr != null) {
          extractFrameHexes(ackArr, ackFrames)
        } else {
          (data["ack"].asStringOrNull() ?: data["ackData"].asStringOrNull() ?: data["ackFrame"].asStringOrNull())
            ?.takeIf { it.isNotBlank() }
            ?.let { ackFrames += it }
        }
      }
    }
    return UjingDryerFrameResponse(frames, ackFrames, finished, data)
  }

  private fun extractFrameHexes(array: JsonArray, target: MutableList<String>) {
    array.forEach { elem ->
      when (elem) {
        is JsonPrimitive -> elem.contentOrNull?.takeIf { it.isNotBlank() }?.let { target += it }
        is JsonObject -> {
          val hex = elem["packagePayload"].asStringOrNull()
            ?: elem["command"].asStringOrNull()
            ?: elem["cmd"].asStringOrNull()
            ?: elem["hex"].asStringOrNull()
            ?: elem["data"].asStringOrNull()
          if (!hex.isNullOrBlank()) target += hex
        }
        else -> Unit
      }
    }
  }

  fun extractCommandHex(data: JsonElement): String? = when (data) {
    is JsonPrimitive -> data.contentOrNull?.takeIf { it.isNotBlank() }
    is JsonObject -> {
      data["command"].asStringOrNull()
        ?: data["commandHex"].asStringOrNull()
        ?: data["commandData"].asStringOrNull()
        ?: data["cmd"].asStringOrNull()
        ?: data["bleCommand"].asStringOrNull()
        ?: data["writeData"].asStringOrNull()
        ?: data["packagePayload"].asStringOrNull()
        ?: data["data"].asStringOrNull()
    }
    else -> null
  }

  fun extractOrderId(data: JsonElement): String? = when (data) {
    is JsonPrimitive -> data.contentOrNull?.takeIf { it.isNotBlank() }
    is JsonObject -> data["orderId"].asStringOrNull() ?: data["id"].asStringOrNull() ?: data["orderNo"].asStringOrNull()
    else -> null
  }

  fun extractSubjectIdsFromJson(elem: JsonElement): List<Int> {
    val found = LinkedHashSet<Int>()
    fun walk(node: JsonElement, parentKey: String = "") {
      when (node) {
        is JsonObject -> {
          val isSubjectObj = parentKey.equals("serviceSubject", ignoreCase = true) ||
            parentKey.equals("subject", ignoreCase = true)
          node.entries.forEach { (k, v) ->
            val lower = k.lowercase()
            val directMatch = lower == "servicesubjectid" ||
              lower == "newservicesubjectid" ||
              lower == "lastservicesubjectid" ||
              lower == "subjectid" ||
              (isSubjectObj && (lower == "id" || lower == "_id"))
            if (directMatch) v.asIntOrNull()?.takeIf { it > 0 }?.let { found += it }
            if (v is JsonObject || v is JsonArray) walk(v, k)
          }
        }
        is JsonArray -> node.forEach { walk(it, parentKey) }
        else -> Unit
      }
    }
    walk(elem)
    return found.toList()
  }

  fun extractArray(data: JsonElement, vararg keys: String): JsonArray {
    if (data is JsonArray) return data
    val obj = data as? JsonObject ?: return JsonArray(emptyList())
    for (key in keys) {
      val arr = obj[key] as? JsonArray
      if (arr != null) return arr
    }
    return JsonArray(emptyList())
  }

  fun normalizeHours(raw: Int?, default: Int): Int {
    if (raw == null || raw <= 0) return default
    return if (raw > 24) (raw / 3600).coerceAtLeast(1) else raw
  }

  fun parseDistanceMeters(distanceElem: JsonElement?, distanceMetersElem: JsonElement?): Int {
    val rawText = distanceElem.asStringOrNull()?.trim().orEmpty()
    if (rawText.isNotBlank()) {
      val lower = rawText.lowercase(Locale.US)
      val numericPart = DISTANCE_NUMBER_REGEX.find(lower)?.value?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
      if (numericPart != null) {
        return when {
          lower.contains("km") || lower.contains("公里") -> (numericPart * 1000.0).roundToInt()
          lower.contains("m") || lower.contains("米") -> numericPart.roundToInt()
          else -> normalizeBareDistanceMeters(numericPart)
        }
      }
    }
    val rawDist = distanceElem.asDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    if (rawDist != null) return normalizeBareDistanceMeters(rawDist)
    return distanceMetersElem.asIntOrNull()?.coerceAtLeast(0) ?: 0
  }

  private fun normalizeBareDistanceMeters(rawDist: Double): Int {
    val isFractionalKm = rawDist > 0.0 && rawDist < 10.0 && (rawDist < 1.0 || rawDist != kotlin.math.floor(rawDist))
    return if (isFractionalKm) (rawDist * 1000.0).roundToInt() else rawDist.roundToInt()
  }

  fun parseUjingOrderEpochMs(raw: String): Long {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return 0L
    runCatching { return Instant.parse(trimmed).toEpochMilli() }
    val normalized = trimmed.replace('T', ' ').substringBefore('.').removeSuffix("Z").trim()
    if (normalized.length >= 19) {
      runCatching {
        return LocalDateTime.parse(normalized.take(19), UJING_FULL_SECONDS_FMT)
          .atZone(UJING_CHINA_ZONE)
          .toInstant()
          .toEpochMilli()
      }
    }
    if (normalized.length >= 16) {
      runCatching {
        return LocalDateTime.parse(normalized.take(16), UJING_MINUTES_FMT)
          .atZone(UJING_CHINA_ZONE)
          .toInstant()
          .toEpochMilli()
      }
    }
    return 0L
  }

  fun formatUjingOrderTime(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return ""
    runCatching {
      val instant = Instant.parse(trimmed)
      return UJING_TIME_DISPLAY_FMT.format(instant.atZone(UJING_CHINA_ZONE))
    }
    val normalized = trimmed.replace('T', ' ').substringBefore('.').removeSuffix("Z").trim()
    if (normalized.length >= 19) {
      runCatching {
        val dt = LocalDateTime.parse(normalized.take(19), UJING_FULL_SECONDS_FMT)
        return UJING_TIME_DISPLAY_FMT.format(dt)
      }
    }
    if (normalized.length >= 16) {
      runCatching {
        val dt = LocalDateTime.parse(normalized.take(16), UJING_MINUTES_FMT)
        return UJING_TIME_DISPLAY_FMT.format(dt)
      }
    }
    return normalized
  }

  fun formatDurationShort(seconds: Int): String {
    if (seconds <= 0) return ""
    val mins = seconds / 60
    val remSec = seconds % 60
    return if (mins > 0) "${mins}分${remSec}秒" else "${remSec}秒"
  }

  fun mapWaterStatusText(status: Int): String = when (status) {
    0 -> "待结算"
    1 -> "出水中"
    2, 3 -> "已支付"
    4 -> "已取消"
    else -> "状态 $status"
  }

  fun isTiangongCampusStore(store: UjingStoreSummary): Boolean {
    val subj = store.subjectName.trim()
    if (subj.isBlank()) return true
    return subj.contains("天津工业大学") || subj.contains("工大")
  }

  fun maskPhone(mobile: String): String {
    val trimmed = mobile.trim()
    if (trimmed.contains("****")) return trimmed
    val digits = trimmed.filter { it.isDigit() }
    return if (digits.length >= 7) "${digits.take(3)}****${digits.takeLast(4)}" else "***"
  }

  fun classifyQrCode(qrCode: String): UjingServiceCategory {
    val s = qrCode.trim()
    if (s.isEmpty()) return UjingServiceCategory.UNKNOWN
    val lower = s.lowercase()
    return when {
      lower.contains("q.ujing.com.cn/6d") || lower.contains("/6d/") ||
        lower.contains("/fa/") || lower.contains("controlbox") || lower.contains("dryer") ->
        UjingServiceCategory.DRYER
      lower.contains("q.ujing.com.cn/ba") || lower.contains("/ba/") ||
        lower.contains("littleswan") || lower.contains("washer") ->
        UjingServiceCategory.WASHER
      lower.contains("water") || lower.contains("/ca/") ||
        Regex("""(?i)(?:^|[?&#])(?:moduleid|cd)=""").containsMatchIn(s) ||
        Regex("""(?i)(?:^|[?&])ka=|/ka(?:/|\?|$)""").containsMatchIn(s) ->
        UjingServiceCategory.WATER
      lower.contains("shower") || lower.contains("/da/") ->
        UjingServiceCategory.SHOWER
      else -> UjingServiceCategory.UNKNOWN
    }
  }

  fun parseWaterQr(qrCode: String): UjingWaterQrParseResult {
    val raw = qrCode.trim()
    if (raw.isBlank()) return UjingWaterQrParseResult(errorMessage = "饮水机二维码为空")
    if (Regex("""(?i)(?:^|[?&])ka=|/ka(?:/|\?|$)""").containsMatchIn(raw) &&
      !raw.contains("cd=", ignoreCase = true)
    ) {
      return UjingWaterQrParseResult(errorMessage = "该二维码属于水卡模块，请在官方 U 净 App 绑定水卡")
    }
    val params = LinkedHashMap<String, String>()
    fun collectQuery(part: String) {
      if (!part.contains('=')) return
      part.split('&').forEach { seg ->
        val idx = seg.indexOf('=')
        if (idx > 0) {
          val k = seg.substring(0, idx).trim().lowercase()
          val rawVal = seg.substring(idx + 1).trim()
          val v = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal).trim()
          if (k.isNotBlank() && v.isNotBlank() && !params.containsKey(k)) params[k] = v
        }
      }
    }
    val beforeHash = raw.substringBefore('#')
    val afterHash = if (raw.contains('#')) raw.substringAfter('#') else ""
    if (beforeHash.contains('?')) {
      collectQuery(beforeHash.substringAfter('?'))
    } else if (!beforeHash.startsWith("http://", true) && !beforeHash.startsWith("https://", true)) {
      collectQuery(beforeHash)
    }
    if (afterHash.contains('?')) {
      collectQuery(afterHash.substringAfter('?'))
    } else if (afterHash.contains('=')) {
      collectQuery(afterHash)
    }
    val cd = params["cd"] ?: params["code"] ?: params["deviceid"] ?: params["d"]
      ?: raw.takeIf { it.length >= 20 && it.all(Char::isLetterOrDigit) }
      ?: ""
    if (cd.isBlank()) return UjingWaterQrParseResult(errorMessage = "未识别到饮水机设备码，请确认所扫为饮水机二维码")
    if (cd.all { it == '0' }) return UjingWaterQrParseResult(errorMessage = "该饮水机已解绑，请先在官方 U 净 App 完成绑定")
    val moduleId = params["moduleid"] ?: params["module"] ?: "7"
    return UjingWaterQrParseResult(cd = cd, moduleId = moduleId)
  }
}

internal fun JsonElement?.asStringOrNull(): String? {
  val p = this as? JsonPrimitive ?: return null
  return p.contentOrNull?.takeIf { it != "null" }
}

internal fun JsonElement?.asIntOrNull(): Int? {
  val p = this as? JsonPrimitive ?: return null
  return p.intOrNull
    ?: p.doubleOrNull?.takeIf { it.isFinite() }?.roundToInt()
    ?: p.contentOrNull?.trim()?.toIntOrNull()
}

internal fun JsonElement?.asDoubleOrNull(): Double? {
  val p = this as? JsonPrimitive ?: return null
  return (p.doubleOrNull ?: p.contentOrNull?.trim()?.toDoubleOrNull())?.takeIf { it.isFinite() }
}

internal fun JsonElement?.asYuanDoubleOrNull(): Double? {
  val p = this as? JsonPrimitive ?: return null
  if (p is JsonNull) return null
  return (p.doubleOrNull ?: p.contentOrNull?.trim()?.toDoubleOrNull())?.takeIf { it.isFinite() }
}

internal fun JsonElement?.asLongFenOrNull(): Long? {
  val p = this as? JsonPrimitive ?: return null
  return p.longOrNull
    ?: p.doubleOrNull?.takeIf { it.isFinite() }?.roundToLong()
    ?: p.contentOrNull?.trim()?.toLongOrNull()
}

internal fun JsonElement?.asFlexiblePriceFenOrNull(): Long? {
  val p = this as? JsonPrimitive ?: return null
  if (p is JsonNull) return null
  val raw = p.contentOrNull?.trim().orEmpty()
  if (raw.contains('.')) {
    val yuan = (p.doubleOrNull ?: raw.toDoubleOrNull())?.takeIf { it.isFinite() } ?: return null
    return (yuan * 100.0).roundToLong().coerceAtLeast(0L)
  }
  return asLongFenOrNull()
}

internal fun JsonElement?.asBooleanOrNull(): Boolean? {
  val p = this as? JsonPrimitive ?: return null
  return p.booleanOrNull ?: when (p.contentOrNull?.lowercase()) {
    "true" -> true
    "false" -> false
    else -> null
  }
}

internal fun Any?.toJsonElement(): JsonElement = when (this) {
  null -> JsonNull
  is JsonElement -> this
  is String -> JsonPrimitive(this)
  is Boolean -> JsonPrimitive(this)
  is Int -> JsonPrimitive(this)
  is Long -> JsonPrimitive(this)
  is Double -> JsonPrimitive(this)
  is Float -> JsonPrimitive(this)
  is Number -> JsonPrimitive(this.toDouble())
  is Map<*, *> -> buildJsonObject {
    entries.forEach { (k, v) -> if (k != null) put(k.toString(), v.toJsonElement()) }
  }
  is Iterable<*> -> buildJsonArray { forEach { add(it.toJsonElement()) } }
  else -> JsonPrimitive(toString())
}
