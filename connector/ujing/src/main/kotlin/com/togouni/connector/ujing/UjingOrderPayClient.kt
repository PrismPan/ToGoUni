package com.togouni.connector.ujing

import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.UjingOrderRecord
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingWaterFixCode
import com.togouni.core.model.UjingWaterOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

/**
 * Internal sub-client owning washer/water/shower/dryer order creation, payment queries,
 * cancellation, water fix-code management, and 4-category recent bill history parsing
 * (with full epoch timestamps and defensive amountFen extraction for long-term archiving).
 */
internal class UjingOrderPayClient(
  private val transport: UjingTransport,
) {
  suspend fun createWasherOrder(
    deviceId: String,
    workModelId: String,
    deviceTypeId: Int,
    storeId: String,
    washerType: Int = 1,
  ): Result<String> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val modelIdInt = workModelId.trim().toIntOrNull()
      val payload = buildJsonObject {
        put("type", washerType.takeIf { it > 0 } ?: 1)
        put("deviceTypeId", deviceTypeId)
        put("deviceId", deviceId)
        if (modelIdInt != null) put("deviceWashModelId", modelIdInt) else put("deviceWashModelId", workModelId.trim())
        put("storeId", storeId)
      }
      val url = transport.buildUrl("orders/create", UjingClient.APP_CODE_WASHER, h5 = false)
      val data = transport.executePost(url = url, appCode = UjingClient.APP_CODE_WASHER, body = payload, h5 = false, requireAuth = true)
      UjingJsonParser.extractOrderId(data) ?: throw UjingApiException(-1, "下单未返回订单号")
    }
  }

  suspend fun controlWasherOrder(orderId: String, action: String = "start"): Result<Unit> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val url = transport.buildUrlSegments(listOf("orders", orderId, "control", action), UjingClient.APP_CODE_WASHER, h5 = false)
        transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true, allowDeviceControlOk = true)
        Unit
      }
    }

  suspend fun fetchPayMethods(
    orderId: String,
    serviceSubjectId: Int = 0,
    deviceId: String = "",
    appCode: String = UjingClient.APP_CODE_WASHER,
  ): Result<List<UjingPayChannel>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val params = buildList {
        if (orderId.isNotBlank()) add("orderId" to orderId)
        if (serviceSubjectId > 0) add("serviceSubjectId" to serviceSubjectId.toString())
        if (deviceId.isNotBlank()) add("deviceId" to deviceId)
      }
      val url = transport.buildUrl("payment/methods", appCode, h5 = false, queryParams = params)
      val data = transport.executeGet(url = url, appCode = appCode, h5 = false, requireAuth = true)
      val arr = UjingJsonParser.extractArray(data, "channels", "list")
      arr.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val ch = obj["channel"].asStringOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val signed = (obj["isPaymentSignAgreen"].asBooleanOrNull() == true) ||
          (obj["isPaymentSignAgreen"].asIntOrNull() == 1) ||
          (obj["paymentSigned"].asBooleanOrNull() == true) ||
          (obj["paymentSigned"].asIntOrNull() == 1)
        val needUpgrade = (obj["needUpgrade"].asBooleanOrNull() == true) || (obj["needUpgrade"].asIntOrNull() == 1)
        UjingPayChannel(ch, obj["name"].asStringOrNull().orEmpty(), obj["branchType"].asIntOrNull() ?: 0, signed, needUpgrade)
      }
    }
  }

  suspend fun fetchPaymentArguments(
    orderId: String,
    appCode: String = UjingClient.APP_CODE_WASHER,
    channel: String = "alipay",
    branchType: Int = 0,
    chooseSign: Int = 0,
  ): Result<UjingPaymentArgs> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      suspend fun requestWithPayVersion(payVersion: String) =
        transport.executeGet(
          url = transport.buildUrl(
            path = "payment/arguments",
            appCode = appCode,
            h5 = false,
            queryParams = buildList {
              add("channel" to channel)
              add("orderId" to orderId)
              add("couponId" to "")
              add("isUseRedPacket" to "false")
              add("redPacketId" to "0")
              add("alipayF2FNoAds" to "false")
              add("branchType" to branchType.toString())
              add("jumpToAliMini" to "false")
              add("payVersion" to payVersion)
              if (chooseSign > 0) add("chooseSign" to chooseSign.toString())
            },
          ),
          appCode = appCode,
          h5 = false,
          requireAuth = true,
        )

      val data = try {
        requestWithPayVersion("1")
      } catch (err: UjingApiException) {
        if (isLowVersionError(err)) {
          requestWithPayVersion("2")
        } else {
          throw err
        }
      }

      when (data) {
        is JsonPrimitive -> {
          val raw = data.contentOrNull.orEmpty().trim()
          if (UjingJsonParser.isPayUrlScheme(raw)) UjingPaymentArgs("", raw, channel = channel)
          else UjingPaymentArgs(raw, channel = channel)
        }
        is JsonObject -> {
          val (orderInfo, payUrl) = UjingJsonParser.extractOrderInfoAndPayUrl(transport.json, data)
          val skipPay = data["skipPay"].asBooleanOrNull() ?: (data["skipPay"].asIntOrNull() == 1)
          val jumpToQuery = data["jumpToQuery"].asBooleanOrNull() ?: (data["jumpToQuery"].asIntOrNull() == 1)
          UjingPaymentArgs(orderInfo, payUrl, skipPay, jumpToQuery, channel)
        }
        else -> UjingPaymentArgs("", channel = channel)
      }
    }
  }

  suspend fun checkPayStatus(
    orderId: String,
    channel: String = "alipay",
    appCode: String = UjingClient.APP_CODE_WASHER,
  ): Result<UjingPayStatusResult> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val url = transport.buildUrlSegments(
        segments = listOf("payment", orderId, "payStatus"),
        appCode = appCode,
        h5 = false,
        queryParams = listOf("channel" to channel),
      )
      UjingJsonParser.parsePayStatus(transport.executeGet(url = url, appCode = appCode, h5 = false, requireAuth = true))
    }
  }

  suspend fun checkLastPayStatus(
    orderId: String,
    appCode: String = UjingClient.APP_CODE_WASHER,
  ): Result<UjingPayStatusResult> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val url = transport.buildUrlSegments(listOf("app", "payment", orderId, "lastPayStatus"), appCode, h5 = false)
      UjingJsonParser.parsePayStatus(transport.executeGet(url = url, appCode = appCode, h5 = false, requireAuth = true))
    }
  }

  suspend fun cancelWasherOrder(orderId: String): Result<Unit> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val payload = buildJsonObject { put("orderId", orderId) }
      val url = transport.buildUrlSegments(listOf("orders", orderId, "cancel"), UjingClient.APP_CODE_WASHER, h5 = false)
      transport.executePost(url = url, appCode = UjingClient.APP_CODE_WASHER, body = payload, h5 = false, requireAuth = true)
      Unit
    }
  }

  suspend fun waterChangeSubject(cd: String, moduleId: String): Result<UjingWaterSubjectResult> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val effectiveModuleId = moduleId.trim().ifBlank { "7" }
        val payload = buildJsonObject {
          put("cd", cd.trim())
          put("moduleId", effectiveModuleId)
        }
        val url = transport.buildUrl("water/serviceSubject/changeWithScan", UjingClient.APP_CODE_WATER, h5 = true)
        val data = transport.executePost(url = url, appCode = UjingClient.APP_CODE_WATER, body = payload, h5 = true, requireAuth = true)
        val obj = data as? JsonObject ?: JsonObject(emptyMap())
        val subjectId = obj["newServiceSubjectId"].asIntOrNull()?.takeIf { it > 0 }
          ?: obj["serviceSubjectId"].asIntOrNull()?.takeIf { it > 0 }
          ?: obj["subjectId"].asIntOrNull()?.takeIf { it > 0 }
          ?: 0
        val balanceFen = obj["balance"].asLongFenOrNull()
          ?: obj["totalBalance"].asLongFenOrNull()
          ?: ((obj["rechargeBalance"].asLongFenOrNull() ?: 0L) + (obj["giftBalance"].asLongFenOrNull() ?: 0L))
        UjingWaterSubjectResult(
          subjectId = subjectId,
          balanceFen = balanceFen,
          deviceId = obj["deviceId"].asStringOrNull().orEmpty().ifBlank { cd.trim() },
          deviceName = obj["deviceName"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: obj["storeName"].asStringOrNull() ?: "",
        )
      }
    }

  suspend fun createWaterOrder(deviceId: String, moduleId: String, subjectId: Int, productNum: Int = 1): Result<String> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
        val payload = buildJsonObject {
          put("deviceId", deviceId.trim())
          put("moduleId", moduleId.trim().ifBlank { "7" })
          put("serviceSubjectId", effectiveSubjectId.toString())
          put("productNum", productNum)
        }
        val url = transport.buildUrl("water/createWaterOrder", UjingClient.APP_CODE_WATER, h5 = true)
        val data = transport.executePost(url = url, appCode = UjingClient.APP_CODE_WATER, body = payload, h5 = true, requireAuth = true)
        UjingJsonParser.extractOrderId(data) ?: throw UjingApiException(-1, "饮水下单未返回订单号")
      }
    }

  suspend fun fetchWaterOrders(page: Int = 1, limit: Int = 20): Result<List<UjingWaterOrder>> =
    withContext(Dispatchers.IO) {
      fetchWaterOrderEntries(page, limit).map { list -> list.map { it.first } }
    }

  /** Returns paired `(UjingWaterOrder, UjingOrderRecord)` preserving full epoch ms for archiving. */
  suspend fun fetchWaterOrderEntries(page: Int = 1, limit: Int = 20): Result<List<Pair<UjingWaterOrder, UjingOrderRecord>>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val payload = buildJsonObject { put("page", page); put("limit", limit) }
        val url = transport.buildUrl("water/waterOrderList", UjingClient.APP_CODE_WATER, h5 = true)
        val data = transport.executePost(url = url, appCode = UjingClient.APP_CODE_WATER, body = payload, h5 = true, requireAuth = true)
        val arr = (data as? JsonArray) ?: UjingJsonParser.extractArray(data, "list", "orders", "records")
        arr.mapNotNull { elem ->
          val obj = elem as? JsonObject ?: return@mapNotNull null
          val orderId = obj["id"].asStringOrNull() ?: obj["orderId"].asStringOrNull() ?: obj["orderNo"].asStringOrNull() ?: return@mapNotNull null
          val payFlag = obj["payFlag"].asIntOrNull()
          val rawStatus = obj["status"].asIntOrNull() ?: obj["orderStatus"].asIntOrNull()
          val status = when {
            payFlag == 1 -> 2
            rawStatus != null -> rawStatus
            else -> 0
          }
          val statusText = obj["statusRemark"].asStringOrNull()
            ?: obj["statusText"].asStringOrNull()
            ?: obj["statusDesc"].asStringOrNull()
            ?: obj["statusName"].asStringOrNull()
            ?: when {
              payFlag == 1 -> "已支付"
              payFlag == 0 -> "待结算"
              rawStatus != null -> UjingJsonParser.mapWaterStatusText(rawStatus)
              else -> "已完成"
            }
          val yuanDirect = obj["payment"].asYuanDoubleOrNull() ?: obj["payPrice"].asYuanDoubleOrNull()
          val amountFen = if (yuanDirect != null && yuanDirect.isFinite()) {
            (yuanDirect * 100.0).roundToLong().coerceAtLeast(0L)
          } else {
            obj["amount"].asLongFenOrNull()
              ?: obj["payAmount"].asLongFenOrNull()
              ?: obj["realAmount"].asLongFenOrNull()
              ?: obj["money"].asLongFenOrNull()
              ?: 0L
          }
          val rawVolume = obj["volumeLabel"].asStringOrNull() ?: obj["waterVolume"].asStringOrNull() ?: obj["volume"].asStringOrNull() ?: obj["flow"].asStringOrNull() ?: ""
          val volumeLabel = if (rawVolume.isNotBlank() && rawVolume.all { it.isDigit() || it == '.' }) "${rawVolume}ml" else rawVolume
          val rawTime = obj["createAt"].asStringOrNull() ?: obj["createdAt"].asStringOrNull() ?: obj["createTime"].asStringOrNull() ?: obj["orderTime"].asStringOrNull() ?: ""
          val epochMs = UjingJsonParser.parseUjingOrderEpochMs(rawTime)
          val displayTime = UjingJsonParser.formatUjingOrderTime(rawTime)
          val storeName = obj["storeName"].asStringOrNull().orEmpty()
          val deviceNo = obj["no"].asStringOrNull() ?: obj["deviceNo"].asStringOrNull() ?: ""
          val waterOrder = UjingWaterOrder(orderId, status, statusText, amountFen, volumeLabel, displayTime, storeName, deviceNo)
          val record = UjingOrderRecord(
            category = UjingServiceCategory.WATER,
            orderId = orderId,
            storeName = storeName,
            deviceNo = deviceNo,
            timeText = displayTime,
            amountText = if (amountFen > 0L) MoneyFen(amountFen).formatYuan() else "",
            statusText = statusText,
            extraMeta = volumeLabel,
            amountFen = amountFen,
            occurredAtEpochMs = epochMs,
          )
          waterOrder to record
        }
      }
    }

  suspend fun fetchWasherOrders(): Result<List<UjingOrderRecord>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val url = transport.buildUrl("orders/history", UjingClient.APP_CODE_WASHER, h5 = false)
      val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true)
      val arr = (data as? JsonArray) ?: UjingJsonParser.extractArray(data, "list", "orders", "records")
      arr.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val orderId = obj["orderId"].asStringOrNull() ?: obj["orderNo"].asStringOrNull() ?: obj["id"].asStringOrNull() ?: return@mapNotNull null
        val storeName = obj["storeName"].asStringOrNull().orEmpty()
        val deviceNo = obj["deviceNo"].asStringOrNull() ?: obj["no"].asStringOrNull().orEmpty()
        val rawTime = obj["createAt"].asStringOrNull() ?: obj["createdAt"].asStringOrNull() ?: obj["createTime"].asStringOrNull() ?: ""
        val epochMs = UjingJsonParser.parseUjingOrderEpochMs(rawTime)
        val yuan = obj["payPrice"].asYuanDoubleOrNull() ?: obj["payment"].asYuanDoubleOrNull()
        val amountFen = when {
          yuan != null && yuan.isFinite() && yuan > 0.0 -> (yuan * 100.0).roundToLong()
          else -> obj["payAmount"].asLongFenOrNull()?.coerceAtLeast(0L) ?: 0L
        }
        val statusText = obj["statusRemark"].asStringOrNull() ?: obj["statusText"].asStringOrNull() ?: obj["statusName"].asStringOrNull() ?: "洗烘订单"
        val modeName = obj["washModelName"].asStringOrNull() ?: obj["workModelName"].asStringOrNull() ?: ""
        UjingOrderRecord(
          category = UjingServiceCategory.WASHER,
          orderId = orderId,
          storeName = storeName,
          deviceNo = deviceNo,
          timeText = UjingJsonParser.formatUjingOrderTime(rawTime),
          amountText = if (amountFen > 0L) MoneyFen(amountFen).formatYuan() else "",
          statusText = statusText,
          extraMeta = modeName,
          amountFen = amountFen,
          occurredAtEpochMs = epochMs,
        )
      }
    }
  }

  suspend fun fetchShowerOrders(limit: Int = 20): Result<List<UjingOrderRecord>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val combined = LinkedHashMap<String, Triple<Long, String, UjingOrderRecord>>()
      var lastErr: Throwable? = null
      for ((idx, orderType) in listOf(2, 1, 3).withIndex()) {
        if (idx > 0) delay(120L)
        val res = runSuspendCatching {
          val payload = buildJsonObject { put("orderType", orderType); put("skip", 0); put("limit", limit) }
          val url = transport.buildUrl("shower/order/list", UjingClient.APP_CODE_SHOWER, h5 = false)
          val data = transport.executePost(url = url, appCode = UjingClient.APP_CODE_SHOWER, body = payload, h5 = false, requireAuth = true)
          val arr = (data as? JsonArray) ?: UjingJsonParser.extractArray(data, "orders", "list", "records")
          arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val orderId = obj["orderNo"].asStringOrNull() ?: obj["orderId"].asStringOrNull() ?: obj["id"].asStringOrNull() ?: return@mapNotNull null
            val storeName = obj["storeName"].asStringOrNull().orEmpty()
            val deviceNo = obj["deviceNo"].asStringOrNull().orEmpty()
            val rawTime = obj["createdAt"].asStringOrNull() ?: obj["createAt"].asStringOrNull() ?: obj["createTime"].asStringOrNull() ?: ""
            val epochMs = UjingJsonParser.parseUjingOrderEpochMs(rawTime)
            val payFen = (obj["payment"].asLongFenOrNull() ?: obj["payAmount"].asLongFenOrNull() ?: 0L).coerceAtLeast(0L)
            val waterMl = obj["waterAmount"].asIntOrNull() ?: 0
            val busySec = obj["busySeconds"].asIntOrNull() ?: 0
            val extra = listOfNotNull(
              waterMl.takeIf { it > 0 }?.let { "${it}ml" },
              busySec.takeIf { it > 0 }?.let { UjingJsonParser.formatDurationShort(it) },
            ).joinToString(" · ")
            val statusText = obj["statusRemark"].asStringOrNull() ?: obj["statusText"].asStringOrNull() ?: "洗浴订单"
            val record = UjingOrderRecord(
              category = UjingServiceCategory.SHOWER,
              orderId = orderId,
              storeName = storeName,
              deviceNo = deviceNo,
              timeText = UjingJsonParser.formatUjingOrderTime(rawTime),
              amountText = if (payFen > 0L) MoneyFen(payFen).formatYuan() else "",
              statusText = statusText,
              extraMeta = extra,
              amountFen = payFen,
              occurredAtEpochMs = epochMs,
            )
            Triple(epochMs, rawTime, record)
          }
        }
        res.onSuccess { list -> list.forEach { entry -> combined.putIfAbsent(entry.third.orderId, entry) } }
          .onFailure { err ->
            if (err is UjingSessionExpiredException) throw err
            lastErr = err
          }
      }
      if (combined.isEmpty()) lastErr?.let { throw it }
      combined.values
        .sortedWith(compareByDescending<Triple<Long, String, UjingOrderRecord>> { it.first }.thenByDescending { it.second })
        .map { it.third }
    }
  }

  /** Fetches recent Hair Dryer cabinet orders (`GET controlBox/orders/history`), defensively parsing Yuan/Fen amount. */
  suspend fun fetchDryerOrders(): Result<List<UjingOrderRecord>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val url = transport.buildUrl("controlBox/orders/history", UjingClient.APP_CODE_DRYER, h5 = false)
      val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_DRYER, h5 = false, requireAuth = true)
      val arr = (data as? JsonArray) ?: UjingJsonParser.extractArray(data, "list", "orders", "records")
      arr.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val orderId = obj["orderId"].asStringOrNull() ?: obj["orderNo"].asStringOrNull() ?: obj["id"].asStringOrNull() ?: return@mapNotNull null
        val storeName = obj["storeName"].asStringOrNull().orEmpty()
        val deviceNo = obj["deviceNo"].asStringOrNull() ?: obj["no"].asStringOrNull().orEmpty()
        val rawTime = obj["createAt"].asStringOrNull() ?: obj["createdAt"].asStringOrNull() ?: obj["createTime"].asStringOrNull() ?: ""
        val epochMs = UjingJsonParser.parseUjingOrderEpochMs(rawTime)
        // Dryer endpoints typically report Yuan floats in `payPrice`/`washPrice`/`actualPrice`/`payment`.
        val yuanDirect = obj["payPrice"].asYuanDoubleOrNull()
          ?: obj["actualPrice"].asYuanDoubleOrNull()
          ?: obj["washPrice"].asYuanDoubleOrNull()
          ?: obj["payMoney"].asYuanDoubleOrNull()
        val amountFen = when {
          yuanDirect != null && yuanDirect.isFinite() && yuanDirect > 0.0 -> (yuanDirect * 100.0).roundToLong()
          else -> (obj["payment"].asFlexiblePriceFenOrNull()
            ?: obj["payAmount"].asFlexiblePriceFenOrNull()
            ?: obj["amount"].asFlexiblePriceFenOrNull()
            ?: 0L).coerceAtLeast(0L)
        }
        val statusText = obj["statusRemark"].asStringOrNull() ?: obj["statusText"].asStringOrNull() ?: "吹风订单"
        val modeName = obj["workModel"].asStringOrNull() ?: obj["workModelName"].asStringOrNull() ?: ""
        UjingOrderRecord(
          category = UjingServiceCategory.DRYER,
          orderId = orderId,
          storeName = storeName,
          deviceNo = deviceNo,
          timeText = UjingJsonParser.formatUjingOrderTime(rawTime),
          amountText = if (amountFen > 0L) MoneyFen(amountFen).formatYuan() else "",
          statusText = statusText,
          extraMeta = modeName,
          amountFen = amountFen,
          occurredAtEpochMs = epochMs,
        )
      }
    }
  }

  suspend fun getWaterFixCode(subjectId: Int): Result<UjingWaterFixCode> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
      val url = transport.buildUrl(
        path = "water/fixCode",
        appCode = UjingClient.APP_CODE_WATER,
        h5 = true,
        queryParams = listOf("serviceSubjectId" to effectiveSubjectId.toString()),
      )
      when (val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WATER, h5 = true, requireAuth = true)) {
        is JsonPrimitive -> {
          val code = data.contentOrNull.orEmpty()
          UjingWaterFixCode(code = code, enabled = code.isNotBlank())
        }
        is JsonObject -> {
          val code = data["keyword"].asStringOrNull() ?: data["fixCode"].asStringOrNull() ?: data["code"].asStringOrNull() ?: ""
          val disabled = data["disable"].asIntOrNull()?.let { it != 0 } ?: data["disable"].asBooleanOrNull() ?: data["disabled"].asBooleanOrNull()
          val enabled = disabled?.let { !it } ?: data["enabled"].asBooleanOrNull() ?: data["status"].asIntOrNull()?.let { it == 1 } ?: code.isNotBlank()
          UjingWaterFixCode(code = code, enabled = enabled)
        }
        else -> UjingWaterFixCode()
      }
    }
  }

  suspend fun setWaterFixCode(subjectId: Int, keyword: String): Result<Unit> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
      val trimmed = keyword.trim()
      require(trimmed.isNotBlank()) { "饮水口令不能为空" }
      val payload = buildJsonObject { put("serviceSubjectId", effectiveSubjectId); put("keyword", trimmed) }
      val url = transport.buildUrl("water/fixCode", UjingClient.APP_CODE_WATER, h5 = true)
      transport.executePost(url = url, appCode = UjingClient.APP_CODE_WATER, body = payload, h5 = true, requireAuth = true)
      Unit
    }
  }

  suspend fun setWaterFixCodeEnabled(subjectId: Int, enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
      val payload = buildJsonObject { put("serviceSubjectId", effectiveSubjectId); put("disable", if (enabled) 0 else 1) }
      val url = transport.buildUrl("water/fixCodeStatus", UjingClient.APP_CODE_WATER, h5 = true)
      transport.executePost(url = url, appCode = UjingClient.APP_CODE_WATER, body = payload, h5 = true, requireAuth = true)
      Unit
    }
  }

  companion object {
    internal fun isLowVersionError(err: UjingApiException): Boolean {
      val msg = err.message.orEmpty()
      return msg.contains("版本过低") || msg.contains("更新版本") || msg.contains("升级版本")
    }
  }
}
