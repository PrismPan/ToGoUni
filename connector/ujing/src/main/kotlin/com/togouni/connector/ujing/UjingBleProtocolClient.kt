package com.togouni.connector.ujing

import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingModuleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.roundToLong

/**
 * Internal sub-client owning Nordic/Cypress BLE cloud relays and FA ControlBox hair-dryer
 * scanning, pure-BLE false-busy reconciliation (`/info` + `/status`), Yuan price parsing, and diagnostics.
 */
internal class UjingBleProtocolClient(
  private val transport: UjingTransport,
) {
  private data class DryerSubLiveStatus(val status: Int, val reason: String, val orderId: String)

  private data class DryerModelBundle(
    val models: List<UjingDryerModel>,
    val storeName: String = "",
    val deviceNo: String = "",
    val deviceTypeName: String = "",
  )

  private fun String.hasActiveDryerOrderId(): Boolean {
    val t = trim()
    return t.isNotBlank() && t != "0"
  }

  suspend fun reportNordicBle(
    deviceId: String,
    orderId: String,
    type: Int,
    payloadMap: Map<String, Any?>,
  ): Result<UjingNordicReportResult> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val body = buildJsonObject {
        put("deviceId", deviceId)
        put("orderId", orderId)
        put("type", type)
        payloadMap.forEach { (key, value) -> put(key, value.toJsonElement()) }
      }
      val url = transport.buildUrl("ble/data/report/nordic", UjingClient.APP_CODE_WASHER, h5 = false)
      val raw = transport.executeRawPost(url = url, appCode = UjingClient.APP_CODE_WASHER, body = body, h5 = false, requireAuth = true)
      val trimmed = raw.trim()
      if (trimmed.isEmpty() || trimmed == "{}") {
        return@runSuspendCatching UjingNordicReportResult(false, null, true, "云端返回空响应")
      }
      val root = transport.json.parseToJsonElement(trimmed)
      if (root is JsonObject && root.isEmpty()) {
        return@runSuspendCatching UjingNordicReportResult(false, null, true, "云端返回空对象")
      }
      val data = transport.unwrapEnvelope(root, allowDeviceControlOk = true)
      UjingNordicReportResult(
        accepted = true,
        commandHex = UjingJsonParser.extractCommandHex(data),
        rawEmpty = false,
        message = (data as? JsonObject)?.get("message").asStringOrNull().orEmpty(),
      )
    }
  }

  suspend fun reportCypressBle(macAddress: String, reportData: String): Result<UjingCypressBleResult> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val payload = buildJsonObject {
          put("macAddress", macAddress)
          put("reportData", buildJsonArray { add(JsonPrimitive(reportData)) })
        }
        val url = transport.buildUrl("ble/data/report", UjingClient.APP_CODE_WASHER, h5 = false)
        val data = transport.executePost(url, UjingClient.APP_CODE_WASHER, payload, h5 = false, requireAuth = true, allowDeviceControlOk = true)
        UjingJsonParser.parseCypressResult(data)
      }
    }

  suspend fun acquireCypressCommand(macAddress: String, command: String): Result<UjingCypressBleResult> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val payload = buildJsonObject { put("macAddress", macAddress); put("command", command) }
        val url = transport.buildUrl("ble/command/acquire", UjingClient.APP_CODE_WASHER, h5 = false)
        val data = transport.executePost(url, UjingClient.APP_CODE_WASHER, payload, h5 = false, requireAuth = true, allowDeviceControlOk = true)
        UjingJsonParser.parseCypressResult(data)
      }
    }

  suspend fun fetchDryerHubInfo(hubDeviceId: String): Result<Pair<String, List<UjingDryerSubDevice>>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val url = transport.buildUrlSegments(listOf("controlBox", "devices", hubDeviceId, "info"), UjingClient.APP_CODE_DRYER, h5 = false)
        val data = transport.executeGet(url, UjingClient.APP_CODE_DRYER, h5 = false, requireAuth = true)
        val obj = data as? JsonObject ?: JsonObject(emptyMap())
        val mac = obj["macAddress"].asStringOrNull() ?: obj["mac"].asStringOrNull() ?: obj["bleMac"].asStringOrNull() ?: ""
        val hubModuleType = obj["moduleType"].asIntOrNull()
        val isPureBleHub = hubModuleType == null || UjingModuleType.fromCode(hubModuleType).supportsNativeBle
        val arr = UjingJsonParser.extractArray(data, "subDevice", "subDevices", "devices", "list")
        val rawSubs = arr.mapIndexedNotNull { idx, elem ->
          val item = elem as? JsonObject ?: return@mapIndexedNotNull null
          val subId = item["subDeviceId"].asStringOrNull() ?: item["deviceId"].asStringOrNull() ?: item["id"].asStringOrNull() ?: return@mapIndexedNotNull null
          val portIdx = item["index"].asIntOrNull() ?: item["deviceIndex"].asIntOrNull() ?: (idx + 1)
          val name = item["name"].asStringOrNull() ?: item["subDeviceName"].asStringOrNull()
            ?: if (portIdx == 1) "左机" else if (portIdx == 2) "右机" else "${portIdx}号吹风机"
          val infoStatus = item["status"].asIntOrNull()
          val infoOrderId = item["orderId"].asStringOrNull().orEmpty().trim()
          Triple(
            UjingDryerSubDevice(
              subDeviceId = subId,
              index = portIdx,
              name = name,
              status = infoStatus ?: 1,
              orderId = if (infoOrderId.hasActiveDryerOrderId()) infoOrderId else "",
            ),
            infoStatus,
            infoOrderId,
          )
        }
        val liveSubs = coroutineScope {
          rawSubs.map { (sub, infoStatus, infoOrderId) ->
            async {
              // Pure-BLE offline controlBoxes (moduleType 1/5) have no cloud uplink to report cycle end;
              // before BLE dataReport handshake, /status persistently returns spurious status=3 with orderId=0
              // even when idle. Trust /info (status="1", orderId="0") on pure-BLE hubs unless a real non-zero
              // orderId or an explicit non-busy fault/offline status is returned. Cloud-connected hubs still trust /status.
              val live = fetchDryerSubDeviceLiveStatus(sub.subDeviceId).getOrNull()
              val resolvedOrderId = live?.orderId?.takeIf { it.hasActiveDryerOrderId() }
                ?: infoOrderId.takeIf { it.hasActiveDryerOrderId() }
                ?: ""
              val infoConfirmedIdle = infoStatus == 1 && !infoOrderId.hasActiveDryerOrderId()
              when {
                resolvedOrderId.hasActiveDryerOrderId() -> {
                  val effectiveStatus = when {
                    live != null && live.status != 1 -> live.status
                    sub.status != 1 -> sub.status
                    else -> 3
                  }
                  sub.copy(
                    status = effectiveStatus,
                    reason = live?.reason.orEmpty().ifBlank { "使用中" },
                    orderId = resolvedOrderId,
                  )
                }
                isPureBleHub && infoConfirmedIdle && (live == null || live.status == 1 || live.status == 3) -> {
                  sub.copy(status = 1, reason = "", orderId = "")
                }
                live != null -> {
                  val effectiveReason = if (live.status == 1) "" else live.reason
                  sub.copy(
                    status = live.status,
                    reason = effectiveReason,
                    orderId = "",
                  )
                }
                infoStatus == null || infoStatus == 0 -> sub.copy(status = 1)
                else -> sub
              }
            }
          }.awaitAll()
        }
        mac to liveSubs
      }
    }

  private suspend fun fetchDryerSubDeviceLiveStatus(subDeviceId: String): Result<DryerSubLiveStatus> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val url = transport.buildUrlSegments(listOf("controlBox", "devices", subDeviceId, "status"), UjingClient.APP_CODE_DRYER, h5 = false)
        val data = transport.executeGet(url, UjingClient.APP_CODE_DRYER, h5 = false, requireAuth = true)
        val obj = data as? JsonObject
        DryerSubLiveStatus(
          status = obj?.get("status").asIntOrNull() ?: 1,
          reason = obj?.get("reason").asStringOrNull().orEmpty(),
          orderId = obj?.get("orderId").asStringOrNull().orEmpty().trim(),
        )
      }
    }

  suspend fun fetchDryerSubDeviceStatus(subDeviceId: String): Result<Pair<Int, String>> =
    fetchDryerSubDeviceLiveStatus(subDeviceId).map { it.status to it.reason }

  suspend fun scanDryer(qrCode: String): Result<UjingDryerScanInfo> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val trimmed = qrCode.trim()
      require(trimmed.isNotBlank()) { "二维码不能为空" }
      val payload = buildJsonObject { put("qrCode", trimmed) }
      val url = transport.buildUrl("controlBox/devices/scan", UjingClient.APP_CODE_DRYER, h5 = false)
      val data = transport.executePost(url, UjingClient.APP_CODE_DRYER, payload, h5 = false, requireAuth = true)
      val obj = data as? JsonObject ?: throw UjingApiException(-1, "吹风机扫码响应格式异常")
      val explicitSubId = obj["subDeviceId"].asStringOrNull()?.takeIf { it.isNotBlank() }
      val hubDeviceId = obj["hubDeviceId"].asStringOrNull()
        ?: obj["controlBoxId"].asStringOrNull()
        ?: obj["boxDeviceId"].asStringOrNull()
        ?: obj["parentDeviceId"].asStringOrNull()
        ?: obj["deviceId"].asStringOrNull()
        ?: obj["id"].asStringOrNull()
        ?: throw UjingApiException(-1, "吹风机扫码未返回机柜设备 ID")
      val scanCreateEnabled = obj["createOrderEnabled"].asBooleanOrNull() ?: true
      val scanReason = obj["reason"].asStringOrNull() ?: obj["disableReason"].asStringOrNull() ?: ""
      var macAddress = obj["macAddress"].asStringOrNull() ?: obj["mac"].asStringOrNull() ?: obj["bleMac"].asStringOrNull() ?: obj["hubMacAddress"].asStringOrNull() ?: ""
      val rawName = obj["deviceName"].asStringOrNull() ?: obj["subDeviceName"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: ""

      var subDevices: List<UjingDryerSubDevice> = emptyList()
      val selectedSub: UjingDryerSubDevice?
      if (explicitSubId != null) {
        selectedSub = UjingDryerSubDevice(
          subDeviceId = explicitSubId,
          index = obj["deviceIndex"].asIntOrNull() ?: obj["portIndex"].asIntOrNull() ?: obj["index"].asIntOrNull() ?: 1,
          name = rawName.ifBlank { "吹风机" },
          status = if (scanCreateEnabled) 1 else 3,
          reason = scanReason,
        )
        subDevices = listOf(selectedSub)
      } else {
        val hubInfo = fetchDryerHubInfo(hubDeviceId).getOrThrow()
        if (hubInfo.first.isNotBlank()) macAddress = hubInfo.first
        subDevices = hubInfo.second
        selectedSub = subDevices.firstOrNull { it.isIdle } ?: subDevices.firstOrNull()
      }

      val targetSubId = selectedSub?.subDeviceId ?: throw UjingApiException(-1, scanReason.ifBlank { "未找到该吹风机机柜下的可用子设备" })
      val modelBundle = fetchDryerModelBundle(targetSubId).getOrThrow()
      val readableFromModel = buildString {
        if (modelBundle.storeName.isNotBlank()) append(modelBundle.storeName)
        val noPart = modelBundle.deviceNo.trim()
        val typePart = modelBundle.deviceTypeName.trim().ifBlank { "电吹风" }
        if (noPart.isNotBlank()) {
          if (isNotEmpty()) append(" · ")
          append("${noPart}号$typePart")
        }
      }
      val displayName = rawName.ifBlank { readableFromModel.ifBlank { "吹风机机柜 (${hubDeviceId.takeLast(6)})" } }
      val effectiveEnabled = scanCreateEnabled && (selectedSub.isIdle || subDevices.any { it.isIdle })
      val effectiveReason = if (effectiveEnabled) "" else selectedSub.reason.ifBlank { scanReason.ifBlank { "当前吹风机使用中" } }

      UjingDryerScanInfo(
        subDeviceId = targetSubId,
        hubDeviceId = hubDeviceId,
        deviceName = displayName,
        macAddress = macAddress,
        deviceIndex = selectedSub.index,
        createOrderEnabled = effectiveEnabled,
        reason = effectiveReason,
        models = modelBundle.models,
        subDevices = subDevices,
        qrCode = trimmed,
      )
    }
  }

  suspend fun fetchDryerModels(subDeviceId: String): Result<List<UjingDryerModel>> =
    fetchDryerModelBundle(subDeviceId).map { it.models }

  private suspend fun fetchDryerModelBundle(subDeviceId: String): Result<DryerModelBundle> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val url = transport.buildUrlSegments(listOf("controlBox", "devices", subDeviceId, "model"), UjingClient.APP_CODE_DRYER, h5 = false)
        val data = transport.executeGet(url, UjingClient.APP_CODE_DRYER, h5 = false, requireAuth = true)
        val rootObj = data as? JsonObject
        val deviceObj = rootObj?.get("device") as? JsonObject
        val storeObj = rootObj?.get("store") as? JsonObject
        val deviceHubModelId = deviceObj?.get("hubDeviceTypeId").asIntOrNull() ?: deviceObj?.get("hubDeviceModelId").asIntOrNull() ?: 1
        val arr = UjingJsonParser.extractArray(data, "workModels", "models", "modelList", "list", "priceTags")
        val models = arr.mapNotNull { elem ->
          val obj = elem as? JsonObject ?: return@mapNotNull null
          val priceTagId = obj["hubPriceTagId"].asIntOrNull() ?: obj["priceTagId"].asIntOrNull() ?: obj["id"].asIntOrNull() ?: obj["modelId"].asIntOrNull() ?: return@mapNotNull null
          val name = obj["workModel"].asStringOrNull() ?: obj["workModelName"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: obj["modelName"].asStringOrNull() ?: obj["title"].asStringOrNull() ?: "吹风档位"
          val duration = obj["durationMinutes"].asIntOrNull() ?: obj["time"].asIntOrNull() ?: obj["duration"].asIntOrNull() ?: obj["workTime"].asIntOrNull() ?: 0
          val washPriceYuan = obj["washPrice"].asYuanDoubleOrNull()
          val priceFen = if (washPriceYuan != null) {
            val baseFen = (washPriceYuan * 100.0).roundToLong().coerceAtLeast(0L)
            val isPromoFlag = obj["isPromotion"]?.let { it.asIntOrNull() == 1 || it.asBooleanOrNull() == true } ?: true
            val promoYuan = obj["promotionPrice"].asYuanDoubleOrNull()?.takeIf { it > 0.0 }
            val promoFen = if (isPromoFlag && promoYuan != null) (promoYuan * 100.0).roundToLong().coerceAtLeast(0L) else 0L
            promoFen.takeIf { it > 0L } ?: baseFen
          } else {
            val promo = obj["promotionPrice"].asFlexiblePriceFenOrNull() ?: 0L
            val base = obj["price"].asFlexiblePriceFenOrNull() ?: obj["basePrice"].asFlexiblePriceFenOrNull() ?: obj["priceFen"].asLongFenOrNull() ?: 0L
            promo.takeIf { it > 0L } ?: base
          }
          val hubModelId = obj["hubDeviceModelId"].asIntOrNull() ?: obj["deviceModelId"].asIntOrNull() ?: deviceHubModelId
          UjingDryerModel(priceTagId, name, duration, priceFen, hubModelId)
        }
        DryerModelBundle(
          models = models,
          storeName = storeObj?.get("storeName").asStringOrNull().orEmpty().trim(),
          deviceNo = deviceObj?.get("no").asStringOrNull().orEmpty().trim(),
          deviceTypeName = deviceObj?.get("hubDeviceTypeName").asStringOrNull().orEmpty().trim(),
        )
      }
    }

  suspend fun diagnoseDryerCabinet(qrCode: String): Result<String> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val trimmed = qrCode.trim()
      require(trimmed.isNotBlank()) { "吹风机二维码为空" }
      val sb = StringBuilder()
      sb.appendLine("=== U净吹风只读协议诊断（已脱敏） ===")
      val parsedUrl = trimmed.toHttpUrlOrNull()
      sb.appendLine("qrCategory=${UjingJsonParser.classifyQrCode(trimmed)} host=${parsedUrl?.host ?: "raw"} path=${parsedUrl?.encodedPath ?: trimmed.take(24)}")

      fun sanitizeJson(raw: String): String {
        val maskedFields = raw.replace(
          Regex("""(?i)("(?:token|accessToken|refreshToken|authorization|cookie|mobile|phone|userPhone|password)"\s*:\s*")([^"]*)(")"""),
          """$1***$3""",
        )
        return maskedFields.replace(Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""")) { m ->
          "${m.value.take(3)}****${m.value.takeLast(4)}"
        }
      }

      suspend fun probeGet(label: String, segments: List<String>): JsonElement? {
        val url = transport.buildUrlSegments(segments, UjingClient.APP_CODE_DRYER, h5 = false)
        return runSuspendCatching {
          val req = transport.buildRequest(url, UjingClient.APP_CODE_DRYER, h5 = false, requireAuth = true).get().build()
          val raw = transport.executeHttp(req)
          sb.appendLine("\n[$label] GET /api/v1/${segments.joinToString("/")}")
          sb.appendLine(sanitizeJson(raw).take(3000))
          transport.parseAndUnwrap(raw, allowDeviceControlOk = false)
        }.onFailure { err ->
          sb.appendLine("\n[$label] GET /api/v1/${segments.joinToString("/")} ERROR: ${err.javaClass.simpleName}: ${err.message}")
        }.getOrNull()
      }

      val scanPayload = buildJsonObject { put("qrCode", trimmed) }
      val scanUrl = transport.buildUrl("controlBox/devices/scan", UjingClient.APP_CODE_DRYER, h5 = false)
      val scanData = runSuspendCatching {
        val raw = transport.executeRawPost(scanUrl, UjingClient.APP_CODE_DRYER, scanPayload, h5 = false, requireAuth = true)
        sb.appendLine("\n[1. scan] POST /api/v1/controlBox/devices/scan")
        sb.appendLine(sanitizeJson(raw).take(3000))
        transport.parseAndUnwrap(raw, allowDeviceControlOk = false)
      }.onFailure { err ->
        sb.appendLine("\n[1. scan] ERROR: ${err.javaClass.simpleName}: ${err.message}")
      }.getOrNull()

      val scanObj = scanData as? JsonObject
      val hubDeviceId = scanObj?.get("hubDeviceId").asStringOrNull()
        ?: scanObj?.get("controlBoxId").asStringOrNull()
        ?: scanObj?.get("boxDeviceId").asStringOrNull()
        ?: scanObj?.get("parentDeviceId").asStringOrNull()
        ?: scanObj?.get("deviceId").asStringOrNull()
        ?: scanObj?.get("id").asStringOrNull()
      val explicitSubId = scanObj?.get("subDeviceId").asStringOrNull()?.takeIf { it.isNotBlank() }
      val discoveredSubIds = LinkedHashSet<String>()
      if (explicitSubId != null) discoveredSubIds += explicitSubId

      if (!hubDeviceId.isNullOrBlank()) {
        val infoData = probeGet("2. hub/info", listOf("controlBox", "devices", hubDeviceId, "info"))
        if (infoData != null) {
          UjingJsonParser.extractArray(infoData, "subDevice", "subDevices", "devices", "list").forEach { elem ->
            val item = elem as? JsonObject ?: return@forEach
            val sid = item["subDeviceId"].asStringOrNull() ?: item["deviceId"].asStringOrNull() ?: item["id"].asStringOrNull()
            if (!sid.isNullOrBlank()) discoveredSubIds += sid
          }
        }
      }
      discoveredSubIds.take(4).forEachIndexed { idx, sid ->
        probeGet("3.${idx + 1} sub/status", listOf("controlBox", "devices", sid, "status"))
      }
      val firstSub = discoveredSubIds.firstOrNull() ?: hubDeviceId
      if (!firstSub.isNullOrBlank()) probeGet("4. sub/model", listOf("controlBox", "devices", firstSub, "model"))
      sb.toString().trim()
    }
  }

  suspend fun createDryerOrder(hubDeviceId: String, subDeviceId: String, priceTagId: Int, hubDeviceModelId: Int = 1): Result<String> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val payload = buildJsonObject {
          put("hubDeviceId", hubDeviceId)
          put("subDeviceId", subDeviceId)
          put("hubPriceTagId", priceTagId)
          put("hubDeviceModelId", hubDeviceModelId)
        }
        val url = transport.buildUrl("controlBox/orders/create", UjingClient.APP_CODE_DRYER, h5 = false)
        val data = transport.executePost(url, UjingClient.APP_CODE_DRYER, payload, h5 = false, requireAuth = true)
        UjingJsonParser.extractOrderId(data) ?: throw UjingApiException(-1, "吹风机下单未返回订单号")
      }
    }

  suspend fun dryerDataReport(macAddress: String, frames: List<UjingDryerReportFrame>): Result<UjingDryerFrameResponse> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val payload = buildJsonObject {
          put("macAddress", macAddress)
          put(
            "reportData",
            buildJsonArray {
              frames.forEach { frame ->
                add(
                  buildJsonObject {
                    put("packagePayload", frame.packagePayload)
                    put("packagePayloadLen", frame.packagePayloadLen)
                    put("packageSerialNum", frame.packageSerialNum)
                  },
                )
              }
            },
          )
        }
        val url = transport.buildUrl("controlBox/devices/dataReport", UjingClient.APP_CODE_DRYER, h5 = false)
        val data = transport.executePost(url, UjingClient.APP_CODE_DRYER, payload, h5 = false, requireAuth = true, allowDeviceControlOk = true)
        UjingJsonParser.parseDryerFrameResponse(data)
      }
    }

  suspend fun dryerCommandFrames(type: String, macAddress: String, deviceIndex: Int): Result<UjingDryerFrameResponse> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val payload = buildJsonObject { put("type", type); put("macAddress", macAddress); put("deviceIndex", deviceIndex) }
        val url = transport.buildUrl("controlBox/devices/commandInfoByType", UjingClient.APP_CODE_DRYER, h5 = false)
        val data = transport.executePost(url, UjingClient.APP_CODE_DRYER, payload, h5 = false, requireAuth = true, allowDeviceControlOk = true)
        UjingJsonParser.parseDryerFrameResponse(data)
      }
    }

  suspend fun dryerStartWash(macAddress: String, deviceIndex: Int, orderId: String): Result<UjingDryerFrameResponse> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val payload = buildJsonObject { put("macAddress", macAddress); put("deviceIndex", deviceIndex); put("orderId", orderId) }
        val url = transport.buildUrl("controlBox/devices/startWash", UjingClient.APP_CODE_DRYER, h5 = false)
        val data = transport.executePost(url, UjingClient.APP_CODE_DRYER, payload, h5 = false, requireAuth = true, allowDeviceControlOk = true)
        UjingJsonParser.parseDryerFrameResponse(data)
      }
    }
}
