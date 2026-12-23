package com.togouni.connector.wxykt

import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.formatElectricityKwh
import com.togouni.core.model.protocol.SynjonesKeyboardCipher
import com.togouni.core.model.protocol.WxyktPayloadParser
import com.togouni.core.model.stripCampusName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Internal sub-client owning Tiangong dorm electricity (`feeitemid=468`) cascading IEC queries,
 * official WebView cashier bootstrap, native 6-step `CARDTSM` payment, and sanitized diagnostics.
 */
internal class WxyktElectricityCashierClient(
  private val httpClient: OkHttpClient,
  private val normalizedBase: String,
  private val json: Json,
  private val clockMs: () -> Long,
  private val extractErrorMessage: (String) -> String?,
) {
  suspend fun probeElectricityFee468(token: String): Result<ElectricityProbeResult> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val req = Request.Builder()
          .url("$normalizedBase/charge/feeitem/singleFeeitem?feeitemid=468&synAccessSource=h5")
          .header("synjones-auth", "bearer $token")
          .get()
          .build()

        httpClient.newCall(req).awaitResponse().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (resp.code == 401) throw WxyktSessionExpiredException()
          if (resp.isSuccessful && body.trimStart().startsWith("{")) {
            val obj = runSuspendCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            val feeItem = obj?.get("feeitem") as? JsonObject
            val name = feeItem?.get("name")?.jsonPrimitive?.content
            if (!name.isNullOrBlank()) {
              return@use ElectricityProbeResult(
                h5QuerySupported = true,
                feeItemName = name,
                summary = "探针通过：H5 令牌可直接访问「$name」，后续可对接电量直查；缴费仍走微信",
              )
            }
          }
          ElectricityProbeResult(
            h5QuerySupported = false,
            summary = "探针确认：电费接口受微信授权限制，请直接一键跳转微信缴费",
          )
        }
      }
    }

  suspend fun queryElectricityStep(
    token: String,
    level: Int = 0,
    selectedParams: Map<String, String> = emptyMap(),
    isFinalIec: Boolean = false,
    feeItemId: Int = WxyktClient.DEFAULT_ELECTRICITY_FEE_ITEM_ID,
  ): Result<ElectricityStepResult> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val formBuilder = FormBody.Builder()
        .add("feeitemid", feeItemId.toString())
        .add("type", if (isFinalIec) "IEC" else "select")
        .add("level", level.toString())
        .add("synAccessSource", "h5")
      selectedParams.forEach { (k, v) ->
        if (k.isNotBlank() && v.isNotBlank()) formBuilder.add(k, v)
      }

      val req = Request.Builder()
        .url("$normalizedBase/charge/feeitem/getThirdData")
        .header("synjones-auth", "bearer $token")
        .post(formBuilder.build())
        .build()

      httpClient.newCall(req).awaitResponse().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (resp.code == 401) throw WxyktSessionExpiredException()
        if (!resp.isSuccessful) {
          throw WxyktElectricityException(extractErrorMessage(body) ?: "电费查询失败 (HTTP ${resp.code})")
        }
        parseElectricityStepResponse(body, isFinalIec)
      }
    }
  }

  suspend fun prepareElectricityRechargeCheckout(
    token: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
    roomLabel: String,
    amountYuan: String,
    feeItemId: Int = WxyktClient.DEFAULT_ELECTRICITY_FEE_ITEM_ID,
    probeCashierAgentType: Boolean = !WxyktClient.isLoopbackBaseUrl(normalizedBase),
  ): Result<ElectricityRechargeCheckout> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val normalizedAmount = WxyktClient.parseValidatedAmountYuan(amountYuan)
        ?: throw WxyktElectricityException("单次充值金额需在 0.01 ~ 2000 元之间（最多两位小数）")
      val cleanToken = WxyktClient.stripBearerPrefix(token)

      val flag = fetchFeeItemShowFlag(
        client = httpClient,
        feeItemId = feeItemId,
        cleanToken = cleanToken,
        throwOn401 = true,
      )

      val iecStep = queryElectricityStep(
        token = token,
        level = totalLevels,
        selectedParams = selectedParams,
        isFinalIec = true,
        feeItemId = feeItemId,
      ).getOrThrow()
      val thirdPartyJson = buildElectricityThirdPartyJson(iecStep.rawDataJson, selectedParams, roomLabel)

      val (signedParams, orderReq) = buildSignedThirdOrderRequest(
        feeItemId = feeItemId,
        normalizedAmount = normalizedAmount,
        orderSource = "app",
        synAccessSource = "h5",
        cleanToken = cleanToken,
        flag = flag,
        thirdPartyJson = thirdPartyJson,
        includeAccessSourceHeader = false,
      )

      val noRedirectClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

      val bootstrapHtml = noRedirectClient.newCall(orderReq).awaitResponse().use { resp ->
        if (resp.code == 401) throw WxyktSessionExpiredException()
        val location = resp.header("Location")?.trim()
        if (resp.code in 300..399 && !location.isNullOrBlank()) {
          val parsedLoc = WxyktClient.resolveSameOriginLocation(location, normalizedBase)
            ?: throw WxyktElectricityException("电费收银台跳转地址异常，已拦截非校方域名重定向")
          val resolved = parsedLoc.toString()
          if (resolved.contains("/notfound", ignoreCase = true)) {
            val rawMsg = parsedLoc.queryParameter("msg").orEmpty()
            val decodedMsg = runSuspendCatching { java.net.URLDecoder.decode(rawMsg, "UTF-8") }
              .getOrDefault(rawMsg)
              .ifBlank { "电费订单创建未通过，请稍后重试" }
            throw WxyktElectricityException(decodedMsg)
          }
          val orderId = WxyktClient.extractOrderIdFromPaymentUrl(resolved)
          val bestAgentType = if (probeCashierAgentType && !orderId.isNullOrBlank()) {
            runSuspendCatching { probeBestCashierAgentType(orderId = orderId, cleanToken = cleanToken) }
              .getOrDefault("h5")
          } else {
            "h5"
          }
          val sanitizedCashierUrl = WxyktClient.normalizePaymentCashierUrl(
            locationUrl = resolved,
            rawToken = cleanToken,
            baseUrl = normalizedBase,
            agentType = bestAgentType,
          )
          WxyktClient.buildCashierBootstrapHtml(
            targetUrl = sanitizedCashierUrl,
            rawToken = cleanToken,
            agentType = bestAgentType,
          )
        } else {
          WxyktClient.buildAutoSubmitOrderHtml(
            actionUrl = "$normalizedBase/charge/order/thirdOrder",
            fields = signedParams,
            rawToken = cleanToken,
            agentType = "h5",
          )
        }
      }

      ElectricityRechargeCheckout(
        baseUrl = "$normalizedBase/",
        autoSubmitHtml = bootstrapHtml,
        amountYuan = normalizedAmount,
        roomLabel = roomLabel,
      )
    }
  }

  suspend fun prepareNativeElectricityCardPay(
    token: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
    roomLabel: String,
    amountYuan: String,
    feeItemId: Int = WxyktClient.DEFAULT_ELECTRICITY_FEE_ITEM_ID,
  ): Result<PreparedElectricityCardPay> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val normalizedAmount = WxyktClient.parseValidatedAmountYuan(amountYuan)
        ?: throw WxyktElectricityException("单次充值金额需在 0.01 ~ 2000 元之间（最多两位小数）")
      val cleanToken = WxyktClient.stripBearerPrefix(token)

      val flag = fetchFeeItemShowFlag(
        client = httpClient,
        feeItemId = feeItemId,
        cleanToken = cleanToken,
        throwOn401 = false,
      )

      val iecStep = queryElectricityStep(
        token = cleanToken,
        level = totalLevels,
        selectedParams = selectedParams,
        isFinalIec = true,
        feeItemId = feeItemId,
      ).getOrElse { err ->
        if (err is WxyktSessionExpiredException) throw WxyktElectricityException("一卡通登录态需要刷新，请重新登录后重试")
        throw err
      }

      val thirdPartyJson = buildElectricityThirdPartyJson(iecStep.rawDataJson, selectedParams, roomLabel)
      val (_, orderReq) = buildSignedThirdOrderRequest(
        feeItemId = feeItemId,
        normalizedAmount = normalizedAmount,
        orderSource = "app",
        synAccessSource = "h5",
        cleanToken = cleanToken,
        flag = flag,
        thirdPartyJson = thirdPartyJson,
        includeAccessSourceHeader = true,
      )
      val noRedirectClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
      val orderId = noRedirectClient.newCall(orderReq).awaitResponse().use { resp ->
        val location = resp.header("Location")?.trim().orEmpty()
        if (location.isBlank()) {
          throw WxyktElectricityException("未能生成电费订单号 (HTTP ${resp.code})，请稍后重试或改用官方收银台")
        }
        val resolvedUrl = WxyktClient.resolveSameOriginLocation(location, normalizedBase)
          ?: throw WxyktElectricityException("电费订单跳转地址异常，已拦截非校方域名重定向")
        val resolved = resolvedUrl.toString()
        if (resolved.contains("/notfound", ignoreCase = true)) {
          val rawMsg = resolvedUrl.queryParameter("msg").orEmpty()
          val decoded = runCatching { java.net.URLDecoder.decode(rawMsg, "UTF-8") }
            .getOrDefault(rawMsg)
            .ifBlank { "电费订单创建未通过，请稍后重试" }
          throw WxyktElectricityException(decoded)
        }
        WxyktClient.extractOrderIdFromPaymentUrl(resolved)
          ?: throw WxyktElectricityException("未能生成电费订单号 (HTTP ${resp.code})，请稍后重试或改用官方收银台")
      }

      val payInfo = fetchPayInfoForOrder(httpClient, orderId, cleanToken, "h5")
      val cardMethod = payInfo.cardMethod
        ?: throw WxyktElectricityException(
          payInfo.msg.ifBlank { "当前订单未返回卡账户支付方式，请改用官方收银台" },
        )

      val accountStepRaw = linkedMapOf(
        "paytypeid" to cardMethod.payId,
        "paytype" to cardMethod.code,
        "paystep" to "2",
        "orderid" to orderId,
      )
      val accTs = Instant.ofEpochMilli(clockMs())
        .atZone(ZoneId.of("Asia/Shanghai"))
        .format(ORDER_TIMESTAMP_FMT)
      val accNonce = UUID.randomUUID().toString().replace("-", "").take(12)
      val signedAccParams = WxyktClient.signChargeOrderParams(
        params = accountStepRaw,
        timestamp = accTs,
        nonce = accNonce,
      )
      val accForm = FormBody.Builder()
      signedAccParams.forEach { (k, v) -> accForm.add(k, v) }
      accForm.add("synAccessSource", "h5")
      val accReq = Request.Builder()
        .url("$normalizedBase/blade-pay/pay")
        .header("synjones-auth", "bearer $cleanToken")
        .header("synAccessSource", "h5")
        .post(accForm.build())
        .build()
      val accountNo: String? = httpClient.newCall(accReq).awaitResponse().use { resp ->
        val raw = resp.body?.string().orEmpty()
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        val jsonCode = obj?.get("code").asIntOrNull()
        if (resp.code != 200 || (jsonCode != null && jsonCode != 200)) {
          val msg = obj?.get("msg").asStringOrNull()
            ?: obj?.get("message").asStringOrNull()
            ?: "查询卡账户失败 (HTTP ${resp.code})"
          throw WxyktElectricityException(msg)
        }
        val dataElem = obj?.get("data")
        val dataObj = dataElem as? JsonObject
        val fromField = dataObj?.get("accountno").asStringOrNull()?.takeIf { it.isNotBlank() }
          ?: dataObj?.get("accountNo").asStringOrNull()?.takeIf { it.isNotBlank() }
        val fromArray = ((dataObj?.get("accountData") as? JsonArray) ?: (dataElem as? JsonArray))
          ?.firstOrNull()
          .asStringOrNull()
          ?.takeIf { it.isNotBlank() }
        fromField ?: fromArray
      }

      val keyboard = fetchNumberKeyboard(cleanToken)
      PreparedElectricityCardPay(
        orderId = orderId,
        payTypeId = cardMethod.payId,
        payTypeCode = cardMethod.code,
        accountNo = accountNo,
        keyboard = keyboard,
        amountYuan = normalizedAmount,
        roomLabel = roomLabel,
        preparedAtMs = clockMs(),
      )
    }
  }

  suspend fun refreshPreparedElectricityKeyboard(
    token: String,
    prepared: PreparedElectricityCardPay,
  ): Result<PreparedElectricityCardPay> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val kb = fetchNumberKeyboard(WxyktClient.stripBearerPrefix(token))
      prepared.copy(keyboard = kb, preparedAtMs = clockMs())
    }
  }

  suspend fun commitPreparedElectricityCardPay(
    token: String,
    prepared: PreparedElectricityCardPay,
    cardPin: String,
  ): Result<ElectricityNativePayResult> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val cleanPin = cardPin.trim()
      if (cleanPin.length != 6 || !cleanPin.all(Char::isDigit)) {
        throw WxyktElectricityException("请输入 6 位数字校园卡支付密码")
      }
      val cleanToken = WxyktClient.stripBearerPrefix(token)
      val encodedPin = SynjonesKeyboardCipher.encodeCardPin(cleanPin, prepared.keyboard)

      val payRawParams = linkedMapOf(
        "paytypeid" to prepared.payTypeId,
        "paytype" to prepared.payTypeCode,
        "paystep" to "2",
        "orderid" to prepared.orderId,
        "redirect_url" to "$normalizedBase/payment/?name=result",
        "userAgent" to "h5",
        "password" to encodedPin,
        "pwdType" to "1",
      )
      if (!prepared.accountNo.isNullOrBlank()) {
        payRawParams["accountno"] = prepared.accountNo
      }
      val payTs = Instant.ofEpochMilli(clockMs())
        .atZone(ZoneId.of("Asia/Shanghai"))
        .format(ORDER_TIMESTAMP_FMT)
      val payNonce = UUID.randomUUID().toString().replace("-", "").take(12)
      val signedPayParams = WxyktClient.signChargeOrderParams(
        params = payRawParams,
        timestamp = payTs,
        nonce = payNonce,
      )
      val payForm = FormBody.Builder()
      signedPayParams.forEach { (k, v) -> payForm.add(k, v) }
      payForm.add("synAccessSource", "h5")
      val payReq = Request.Builder()
        .url("$normalizedBase/blade-pay/pay")
        .header("synjones-auth", "bearer $cleanToken")
        .header("synAccessSource", "h5")
        .post(payForm.build())
        .build()

      httpClient.newCall(payReq).awaitResponse().use { resp ->
        val raw = resp.body?.string().orEmpty()
        val obj = runSuspendCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        val jsonCode = obj?.get("code").asIntOrNull()
        val msg = obj?.get("msg").asStringOrNull()
          ?: obj?.get("message").asStringOrNull()
          ?: ""
        if (resp.code != 200 || jsonCode != 200) {
          throw WxyktElectricityException(
            msg.ifBlank { "卡账户扣款失败 (HTTP ${resp.code}, code=${jsonCode ?: "-"})" },
          )
        }
        val dataElem = obj?.get("data")
        val dataObj = dataElem as? JsonObject
        val hasExternalRedirect = dataObj != null && (
          !dataObj["webUrl"].asStringOrNull().isNullOrBlank() ||
            !dataObj["paysubmit"].asStringOrNull().isNullOrBlank() ||
            !dataObj["qrCodeUrl"].asStringOrNull().isNullOrBlank()
          )
        if (hasExternalRedirect) {
          throw WxyktElectricityException("校方要求额外页面验证，请点击「改用官方收银台」完成支付")
        }
        val isAsyn = dataObj?.get("asyn")?.let {
          (it as? JsonPrimitive)?.booleanOrNull == true || it.asStringOrNull().equals("true", ignoreCase = true)
        } == true
        ElectricityNativePayResult(
          orderId = prepared.orderId,
          amountYuan = prepared.amountYuan,
          roomLabel = prepared.roomLabel,
          isAsyncPending = isAsyn,
          message = if (isAsyn) {
            "电费已提交入账（¥${prepared.amountYuan}），稍后将自动刷新电量"
          } else {
            msg.ifBlank { "电费充值成功 · ¥${prepared.amountYuan}" }
          },
        )
      }
    }
  }

  suspend fun payElectricityByCardAccount(
    token: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
    roomLabel: String,
    amountYuan: String,
    cardPin: String,
    feeItemId: Int = WxyktClient.DEFAULT_ELECTRICITY_FEE_ITEM_ID,
  ): Result<ElectricityNativePayResult> = runSuspendCatching {
    val cleanPin = cardPin.trim()
    if (cleanPin.length != 6 || !cleanPin.all(Char::isDigit)) {
      throw WxyktElectricityException("请输入 6 位数字校园卡支付密码")
    }
    val prepared = prepareNativeElectricityCardPay(
      token = token,
      totalLevels = totalLevels,
      selectedParams = selectedParams,
      roomLabel = roomLabel,
      amountYuan = amountYuan,
      feeItemId = feeItemId,
    ).getOrThrow()
    commitPreparedElectricityCardPay(
      token = token,
      prepared = prepared,
      cardPin = cleanPin,
    ).getOrThrow()
  }

  suspend fun diagnoseElectricityCardPay(
    token: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
    roomLabel: String,
    feeItemId: Int = WxyktClient.DEFAULT_ELECTRICITY_FEE_ITEM_ID,
  ): Result<String> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val cleanToken = WxyktClient.stripBearerPrefix(token)
      val diagClient = httpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()
      val noRedirectClient = diagClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

      val report = StringBuilder()
      report.appendLine("=== ToGoUni 电费卡账户协议诊断 (已脱敏) ===")
      report.appendLine("room=${stripCampusName(roomLabel).ifBlank { "saved" }} feeItemId=$feeItemId")

      val flag = fetchFeeItemShowFlag(
        client = diagClient,
        feeItemId = feeItemId,
        cleanToken = cleanToken,
        throwOn401 = false,
        onDiag = { line -> report.appendLine(line) },
      )

      val iecRes = queryElectricityStep(
        token = cleanToken,
        level = totalLevels,
        selectedParams = selectedParams,
        isFinalIec = true,
        feeItemId = feeItemId,
      )
      val rawDataJson = if (iecRes.isSuccess) {
        val iec = iecRes.getOrThrow()
        report.appendLine("iecStep: OK summary=${iec.summaryValue}")
        iec.rawDataJson
      } else {
        report.appendLine("iecStep: FAIL ${iecRes.exceptionOrNull()?.message}")
        null
      }
      val thirdPartyJson = buildElectricityThirdPartyJson(rawDataJson, selectedParams, roomLabel)

      val createdOrderIds = mutableListOf<String>()
      try {
        for (orderSource in listOf("app", "h5")) {
          report.appendLine("\n--- [1] thirdOrder source=$orderSource (0.01元测试单) ---")
          val (_, orderReq) = buildSignedThirdOrderRequest(
            feeItemId = feeItemId,
            normalizedAmount = "0.01",
            orderSource = orderSource,
            synAccessSource = orderSource,
            cleanToken = cleanToken,
            flag = flag,
            thirdPartyJson = thirdPartyJson,
            includeAccessSourceHeader = true,
          )

          val orderId: String? = runSuspendCatching {
            noRedirectClient.newCall(orderReq).awaitResponse().use { resp ->
              val loc = resp.header("Location")?.trim().orEmpty()
              val sanitizedLoc = WxyktClient.summarizeSanitizedRedirectLocation(loc)
              report.appendLine("thirdOrder: HTTP ${resp.code} loc=$sanitizedLoc")
              WxyktClient.extractOrderIdFromPaymentUrl(loc)
            }
          }.getOrElse { err ->
            report.appendLine("thirdOrder: ERR ${err.message}")
            null
          }

          if (orderId.isNullOrBlank()) {
            report.appendLine("orderId: <missing, skipped paystep=2>")
            continue
          }
          createdOrderIds += orderId
          report.appendLine("orderId: len=${orderId.length} suffix=${orderId.takeLast(4)}")

          val payInfo = fetchPayInfoForOrder(diagClient, orderId, cleanToken, orderSource)
          val methodsDesc = payInfo.methods.joinToString("; ") { m ->
            "${m.name}(code=${m.code},id=${m.payId},choose=${m.chooseAccount})"
          }.ifBlank { "<empty>" }
          report.appendLine("getpayinfo($orderSource): HTTP ${payInfo.httpCode} code=${payInfo.jsonCode ?: "-"} msg=${payInfo.msg.take(40)} methods=[$methodsDesc]")

          val card = payInfo.cardMethod ?: CashierPayMethodInfo(payId = "1", code = "CARD", name = "fallback", chooseAccount = false)
          val matrix = listOf(
            "h5" to true,
            "app" to true,
            "wechat-mp" to true,
            "wechat-mina" to true,
            "" to true,
            "h5" to false,
          )
          for ((src, withAuth) in matrix) {
            val res = executeBladePayStep2Probe(
              client = diagClient,
              orderId = orderId,
              payTypeId = card.payId,
              payTypeCode = card.code,
              cleanToken = cleanToken,
              accessSource = src,
              includeAuthHeader = withAuth,
            )
            val keysDesc = if (res.dataKeys.isNotEmpty()) " dataKeys=${res.dataKeys.joinToString(",")}" else ""
            report.appendLine(
              "  paystep2(src='${src.ifBlank { "NONE" }}',auth=$withAuth): HTTP ${res.httpCode} code=${res.jsonCode ?: "-"} msg=${res.msg.take(45)}$keysDesc",
            )
          }
        }

        val cardAccount = runSuspendCatching {
          val cardReq = Request.Builder()
            .url("$normalizedBase/berserker-app/ykt/tsm/getCampusCards?synAccessSource=h5")
            .header("synjones-auth", "bearer $cleanToken")
            .get()
            .build()
          diagClient.newCall(cardReq).awaitResponse().use { resp ->
            if (!resp.isSuccessful) null
            else WxyktPayloadParser.parseWalletSnapshot(resp.body?.string().orEmpty(), clockMs()).accountId
          }
        }.getOrNull()
        if (!cardAccount.isNullOrBlank()) {
          report.appendLine("\n--- [2] feeitemid=401 卡片充值支付宝通道探测 (0.01元测试单) ---")
          for (orderSrc in listOf("app", "alipay", "alipay-mina")) {
            val raw401 = linkedMapOf(
              "feeitemid" to "401",
              "appid" to WxyktClient.CHARGE_ORDER_APP_ID,
              "tranamt" to "0.01",
              "source" to orderSrc,
              "synjones-auth" to "bearer $cleanToken",
              "yktcard" to cardAccount,
              "synAccessSource" to orderSrc,
              "abstracts" to """{"type":"recharge"}""",
            )
            val ts401 = Instant.ofEpochMilli(clockMs())
              .atZone(ZoneId.of("Asia/Shanghai"))
              .format(ORDER_TIMESTAMP_FMT)
            val nonce401 = UUID.randomUUID().toString().replace("-", "").take(12)
            val signed401 = WxyktClient.signChargeOrderParams(
              params = raw401,
              timestamp = ts401,
              nonce = nonce401,
            )
            val form401 = FormBody.Builder()
            signed401.forEach { (k, v) -> form401.add(k, v) }
            val req401 = Request.Builder()
              .url("$normalizedBase/charge/order/thirdOrder")
              .header("synjones-auth", "bearer $cleanToken")
              .header("synAccessSource", orderSrc)
              .post(form401.build())
              .build()
            val oid401 = runSuspendCatching {
              noRedirectClient.newCall(req401).awaitResponse().use { resp ->
                val loc = resp.header("Location")?.trim().orEmpty()
                report.appendLine("401 thirdOrder($orderSrc): HTTP ${resp.code} loc=${WxyktClient.summarizeSanitizedRedirectLocation(loc)}")
                WxyktClient.extractOrderIdFromPaymentUrl(loc)
              }
            }.getOrElse { err ->
              report.appendLine("401 thirdOrder($orderSrc): ERR ${err.message}")
              null
            }
            if (oid401.isNullOrBlank()) continue
            createdOrderIds += oid401
            val pi401 = fetchPayInfoForOrder(diagClient, oid401, cleanToken, orderSrc)
            val mDesc = pi401.methods.joinToString("; ") { m ->
              "${m.name}(code=${m.code},id=${m.payId})"
            }.ifBlank { "<empty>" }
            report.appendLine("  getpayinfo($orderSrc): HTTP ${pi401.httpCode} code=${pi401.jsonCode ?: "-"} msg=${pi401.msg.take(40)} methods=[$mDesc]")
            val aliMethod = pi401.methods.firstOrNull { m ->
              m.code.contains("ALI", ignoreCase = true) || m.name.contains("支付宝")
            }
            if (aliMethod != null) {
              val aliProbe = executeBladePayStep2Probe(
                client = diagClient,
                orderId = oid401,
                payTypeId = aliMethod.payId,
                payTypeCode = aliMethod.code,
                cleanToken = cleanToken,
                accessSource = orderSrc,
                includeAuthHeader = true,
              )
              val kDesc = if (aliProbe.dataKeys.isNotEmpty()) " dataKeys=${aliProbe.dataKeys.joinToString(",")}" else ""
              report.appendLine(
                "  401 ali paystep2(src='$orderSrc',code=${aliMethod.code}): HTTP ${aliProbe.httpCode} code=${aliProbe.jsonCode ?: "-"} msg=${aliProbe.msg.take(50)}$kDesc",
              )
            }
          }
        }
      } finally {
        val uniqueOrders = createdOrderIds.distinct()
        if (uniqueOrders.isNotEmpty()) {
          report.appendLine("\n--- [清理] 自动撤销测试订单 ---")
          withContext(NonCancellable) {
            uniqueOrders.forEachIndexed { idx, oid ->
              val cancelRes = runCatching {
                cancelUnpaidOrder(diagClient, oid, cleanToken)
              }.getOrElse { err -> "ERR ${err.message ?: "cancel failed"}" }
              report.appendLine("deleteOrder #${idx + 1}(..${oid.takeLast(4)}): $cancelRes")
            }
          }
        }
      }

      WxyktClient.sanitizeDiagnosticText(report.toString().trim())
    }
  }

  private suspend fun fetchNumberKeyboard(cleanToken: String): com.togouni.core.model.protocol.SynjonesKeyboardPayload {
    val kbReq = Request.Builder()
      .url("$normalizedBase/berserker-secure/keyboard?type=Number&order=0&synAccessSource=h5")
      .header("synjones-auth", "bearer $cleanToken")
      .header("synAccessSource", "h5")
      .get()
      .build()
    val kbJson = httpClient.newCall(kbReq).awaitResponse().use { resp ->
      if (!resp.isSuccessful) throw WxyktElectricityException("获取支付安全键盘失败 (HTTP ${resp.code})")
      resp.body?.string().orEmpty()
    }
    return WxyktPayloadParser.parseKeyboard(kbJson)
  }

  private fun JsonElement?.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.takeIf { it != "null" }

  private fun JsonElement?.asIntOrNull(): Int? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

  private fun parseElectricityStepResponse(raw: String, isFinalIec: Boolean): ElectricityStepResult {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
      ?: throw WxyktElectricityException("电费接口返回格式异常")
    val code = (root["code"] as? JsonPrimitive)?.intOrNull ?: 0
    if (code == 401) throw WxyktSessionExpiredException()
    if (code != 200) {
      val msg = root["msg"].asStringOrNull()
        ?: root["message"].asStringOrNull()
        ?: "电费查询失败 (code=$code)"
      throw WxyktElectricityException(msg)
    }

    val mapObj = root["map"] as? JsonObject ?: JsonObject(emptyMap())
    val moreImpl = (mapObj["moreImpl"] as? JsonPrimitive)?.booleanOrNull ?: false
    val levels = (mapObj["total"] as? JsonArray).orEmpty().mapNotNull { elem ->
      val obj = elem as? JsonObject ?: return@mapNotNull null
      val lvl = (obj["level"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
      val lvlCode = obj["code"].asStringOrNull()?.trim().orEmpty()
      val lvlName = obj["name"].asStringOrNull()?.trim().orEmpty()
      if (lvlCode.isBlank()) null else ElectricityLevelDef(lvl, lvlCode, lvlName.ifBlank { lvlCode })
    }.sortedBy { it.level }

    val options = if (!isFinalIec) parseElectricityOptions(mapObj["data"]) else emptyList()
    val amountText = mapObj["money"].asStringOrNull()?.takeIf { it.isNotBlank() }
      ?: mapObj["iectranamt"].asStringOrNull()?.takeIf { it.isNotBlank() }
    val tipInfo = mapObj["tipinfo"].asStringOrNull()?.takeIf { it.isNotBlank() }

    val details = LinkedHashMap<String, String>()
    if (isFinalIec) {
      parseShowDataInto(mapObj["showData"], details)
      if (!amountText.isNullOrBlank() && details.values.none { it.contains(amountText) }) {
        details["参考金额"] = amountText
      }
    }

    val summaryValue = if (isFinalIec) deriveElectricitySummary(details, amountText, tipInfo) else ""
    val rawDataJson = if (isFinalIec) (mapObj["data"] as? JsonObject)?.toString() else null

    return ElectricityStepResult(
      levels = levels,
      moreImpl = moreImpl,
      options = options,
      details = details,
      summaryValue = summaryValue,
      amountText = amountText,
      tipInfo = tipInfo,
      rawDataJson = rawDataJson,
    )
  }

  private fun parseElectricityOptions(dataElem: JsonElement?): List<ElectricityOption> {
    val arr = dataElem as? JsonArray ?: return emptyList()
    return arr.mapNotNull { item ->
      val obj = item as? JsonObject ?: return@mapNotNull null
      val value = obj["value"].asStringOrNull()
        ?: obj["id"].asStringOrNull()
        ?: obj["code"].asStringOrNull()
        ?: obj.values.firstNotNullOfOrNull { it.asStringOrNull() }
      val name = obj["name"].asStringOrNull()
        ?: obj["label"].asStringOrNull()
        ?: obj["text"].asStringOrNull()
        ?: value
      if (value.isNullOrBlank()) null else ElectricityOption(value = value.trim(), name = name.orEmpty().trim().ifBlank { value.trim() })
    }
  }

  private fun parseShowDataInto(showData: JsonElement?, target: MutableMap<String, String>) {
    when (showData) {
      null, is JsonNull -> Unit
      is JsonPrimitive -> {
        val text = stripCampusName(showData.asStringOrNull().orEmpty())
        if (text.isNotBlank()) target["电控信息"] = text
      }
      is JsonObject -> {
        showData.forEach { (k, v) ->
          val cleaned = stripCampusName(v.asStringOrNull().orEmpty())
          if (k.isNotBlank() && cleaned.isNotBlank()) target[k.trim()] = cleaned
        }
      }
      is JsonArray -> {
        showData.forEachIndexed { idx, elem ->
          when (elem) {
            is JsonObject -> {
              val label = elem["name"].asStringOrNull()
                ?: elem["label"].asStringOrNull()
                ?: elem["key"].asStringOrNull()
                ?: "项目 ${idx + 1}"
              val rawVal = elem["value"].asStringOrNull() ?: elem["val"].asStringOrNull()
              val cleaned = stripCampusName(rawVal.orEmpty())
              if (cleaned.isNotBlank()) target[label.trim()] = cleaned
            }
            is JsonPrimitive -> {
              val text = stripCampusName(elem.asStringOrNull().orEmpty())
              if (text.isNotBlank()) target["信息 ${idx + 1}"] = text
            }
            else -> Unit
          }
        }
      }
    }
  }

  private fun deriveElectricitySummary(
    details: Map<String, String>,
    amountText: String?,
    tipInfo: String?,
  ): String {
    val preferred = details.entries.firstOrNull { (k, v) ->
      k.contains("电量") || k.contains("余额") || k.contains("剩余") ||
        v.contains("度") || v.contains("元") || v.contains("kWh", ignoreCase = true)
    }?.value
    if (!preferred.isNullOrBlank()) return formatElectricityKwh(preferred)
    if (!amountText.isNullOrBlank()) return formatElectricityKwh(amountText)
    details.values.firstOrNull { it.isNotBlank() }?.let { return formatElectricityKwh(it) }
    if (!tipInfo.isNullOrBlank()) return tipInfo.take(18)
    return "已查询"
  }

  private suspend fun fetchFeeItemShowFlag(
    client: OkHttpClient,
    feeItemId: Int,
    cleanToken: String,
    throwOn401: Boolean,
    onDiag: ((String) -> Unit)? = null,
  ): String = runSuspendCatching {
    val req = Request.Builder()
      .url("$normalizedBase/charge/feeitem/singleFeeitem?feeitemid=$feeItemId&synAccessSource=h5")
      .header("synjones-auth", "bearer $cleanToken")
      .get()
      .build()
    client.newCall(req).awaitResponse().use { resp ->
      if (throwOn401 && resp.code == 401) throw WxyktSessionExpiredException()
      val raw = resp.body?.string().orEmpty()
      val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
      val show = obj?.get("show").asStringOrNull()
      onDiag?.invoke("singleFeeitem: HTTP ${resp.code} show=${show ?: "-"}")
      show
    }
  }.getOrElse { err ->
    if (throwOn401 && err is WxyktSessionExpiredException) throw err
    onDiag?.invoke("singleFeeitem: ERR ${err.message}")
    null
  }.orEmpty().ifBlank { "choose" }

  private fun buildElectricityThirdPartyJson(
    rawDataJson: String?,
    selectedParams: Map<String, String>,
    roomLabel: String,
  ): String {
    val baseThirdMap = LinkedHashMap<String, JsonElement>()
    val rawObj = rawDataJson?.let { raw ->
      runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    }
    if (rawObj != null) {
      rawObj.forEach { (k, v) -> baseThirdMap[k] = v }
    } else {
      selectedParams.forEach { (k, v) -> baseThirdMap[k] = JsonPrimitive(v) }
    }
    if (roomLabel.isNotBlank()) {
      baseThirdMap["myCustomInfo"] = JsonPrimitive(roomLabel)
    }
    return JsonObject(baseThirdMap).toString()
  }

  private fun buildSignedThirdOrderRequest(
    feeItemId: Int,
    normalizedAmount: String,
    orderSource: String,
    synAccessSource: String,
    cleanToken: String,
    flag: String,
    thirdPartyJson: String,
    includeAccessSourceHeader: Boolean,
  ): Pair<Map<String, String>, Request> {
    val rawParams = linkedMapOf(
      "feeitemid" to feeItemId.toString(),
      "appid" to WxyktClient.CHARGE_ORDER_APP_ID,
      "tranamt" to normalizedAmount,
      "source" to orderSource,
      "synjones-auth" to "bearer $cleanToken",
      "synAccessSource" to synAccessSource,
      "flag" to flag,
      "third_party" to thirdPartyJson,
    )
    val ts = Instant.ofEpochMilli(clockMs())
      .atZone(ZoneId.of("Asia/Shanghai"))
      .format(ORDER_TIMESTAMP_FMT)
    val nonce = UUID.randomUUID().toString().replace("-", "").take(12)
    val signedParams = WxyktClient.signChargeOrderParams(
      params = rawParams,
      timestamp = ts,
      nonce = nonce,
    )
    val orderForm = FormBody.Builder()
    signedParams.forEach { (k, v) -> orderForm.add(k, v) }
    val reqBuilder = Request.Builder()
      .url("$normalizedBase/charge/order/thirdOrder")
      .header("synjones-auth", "bearer $cleanToken")
      .post(orderForm.build())
    if (includeAccessSourceHeader) {
      reqBuilder.header("synAccessSource", synAccessSource)
    }
    return signedParams to reqBuilder.build()
  }

  private suspend fun probeBestCashierAgentType(orderId: String, cleanToken: String): String {
    val probeClient = httpClient.newBuilder()
      .connectTimeout(5, TimeUnit.SECONDS)
      .readTimeout(5, TimeUnit.SECONDS)
      .writeTimeout(5, TimeUnit.SECONDS)
      .build()
    val payInfo = fetchPayInfoForOrder(probeClient, orderId, cleanToken, "h5")
    val cardMethod = payInfo.cardMethod ?: return "h5"
    for (cand in listOf("h5", "app", "wechat-mp", "wechat-mina")) {
      val probeRes = executeBladePayStep2Probe(
        client = probeClient,
        orderId = orderId,
        payTypeId = cardMethod.payId,
        payTypeCode = cardMethod.code,
        cleanToken = cleanToken,
        accessSource = cand,
        includeAuthHeader = true,
      )
      if (probeRes.httpCode == 200 && probeRes.jsonCode == 200) return cand
    }
    return "h5"
  }

  private data class CashierPayMethodInfo(
    val payId: String,
    val code: String,
    val name: String,
    val chooseAccount: Boolean,
  )

  private data class CashierPayInfoProbe(
    val httpCode: Int,
    val jsonCode: Int?,
    val msg: String,
    val methods: List<CashierPayMethodInfo>,
    val cardMethod: CashierPayMethodInfo?,
  )

  private data class BladePayStep2Probe(
    val httpCode: Int,
    val jsonCode: Int?,
    val msg: String,
    val dataKeys: List<String>,
  )

  private suspend fun fetchPayInfoForOrder(
    client: OkHttpClient,
    orderId: String,
    cleanToken: String,
    accessSource: String,
  ): CashierPayInfoProbe {
    val url = buildString {
      append(normalizedBase).append("/charge/pay/getpayinfo?orderid=").append(orderId)
      if (accessSource.isNotBlank()) append("&synAccessSource=").append(accessSource)
    }
    val reqBuilder = Request.Builder()
      .url(url)
      .header("synjones-auth", "bearer $cleanToken")
      .get()
    if (accessSource.isNotBlank()) reqBuilder.header("synAccessSource", accessSource)
    return runSuspendCatching {
      client.newCall(reqBuilder.build()).awaitResponse().use { resp ->
        val body = resp.body?.string().orEmpty()
        val obj = runSuspendCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val jsonCode = obj?.get("code").asIntOrNull()
        val msg = obj?.get("msg").asStringOrNull() ?: obj?.get("message").asStringOrNull() ?: ""
        val dataObj = obj?.get("data") as? JsonObject
        val payArr = (obj?.get("payList") as? JsonArray)
          ?: (dataObj?.get("payList") as? JsonArray)
          ?: (obj?.get("paylist") as? JsonArray)
          ?: JsonArray(emptyList())
        val methods = payArr.mapNotNull { elem ->
          val item = elem as? JsonObject ?: return@mapNotNull null
          val payId = item["payid"].asStringOrNull() ?: item["payId"].asStringOrNull() ?: item["id"].asStringOrNull() ?: ""
          val code = item["code"].asStringOrNull() ?: item["paytype"].asStringOrNull() ?: ""
          val name = item["name"].asStringOrNull() ?: item["payname"].asStringOrNull() ?: code
          val chooseAccount = item["chooseAccount"]?.let {
            (it as? JsonPrimitive)?.booleanOrNull == true || it.asStringOrNull() == "1"
          } ?: false
          if (payId.isBlank() && code.isBlank()) null
          else CashierPayMethodInfo(payId = payId, code = code, name = name, chooseAccount = chooseAccount)
        }
        val cardMethod = methods.firstOrNull { m ->
          m.code.contains("CARD", ignoreCase = true) ||
            m.code.contains("ACCOUNT", ignoreCase = true) ||
            m.code.contains("YKT", ignoreCase = true) ||
            m.name.contains("卡账户") ||
            m.name.contains("校园卡") ||
            m.name.contains("一卡通")
        } ?: methods.firstOrNull { m ->
          !m.code.contains("WX", ignoreCase = true) &&
            !m.code.contains("WECHAT", ignoreCase = true) &&
            !m.code.contains("ALI", ignoreCase = true)
        }
        CashierPayInfoProbe(resp.code, jsonCode, msg, methods, cardMethod)
      }
    }.getOrElse { err ->
      CashierPayInfoProbe(-1, null, err.message ?: "请求异常", emptyList(), null)
    }
  }

  private suspend fun executeBladePayStep2Probe(
    client: OkHttpClient,
    orderId: String,
    payTypeId: String,
    payTypeCode: String,
    cleanToken: String,
    accessSource: String,
    includeAuthHeader: Boolean,
  ): BladePayStep2Probe {
    val rawParams = linkedMapOf(
      "paytypeid" to payTypeId,
      "paytype" to payTypeCode,
      "paystep" to "2",
      "orderid" to orderId,
    )
    val ts = Instant.ofEpochMilli(clockMs())
      .atZone(ZoneId.of("Asia/Shanghai"))
      .format(ORDER_TIMESTAMP_FMT)
    val nonce = UUID.randomUUID().toString().replace("-", "").take(12)
    val signed = WxyktClient.signChargeOrderParams(params = rawParams, timestamp = ts, nonce = nonce)
    val form = FormBody.Builder()
    signed.forEach { (k, v) -> form.add(k, v) }
    if (accessSource.isNotBlank()) form.add("synAccessSource", accessSource)
    val reqBuilder = Request.Builder()
      .url("$normalizedBase/blade-pay/pay")
      .post(form.build())
    if (accessSource.isNotBlank()) reqBuilder.header("synAccessSource", accessSource)
    if (includeAuthHeader && cleanToken.isNotBlank()) {
      reqBuilder.header("synjones-auth", "bearer $cleanToken")
    }
    return runSuspendCatching {
      client.newCall(reqBuilder.build()).awaitResponse().use { resp ->
        val body = resp.body?.string().orEmpty()
        val obj = runSuspendCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val jsonCode = obj?.get("code").asIntOrNull()
        val msg = obj?.get("msg").asStringOrNull() ?: obj?.get("message").asStringOrNull() ?: body.take(80)
        val dataKeys = (obj?.get("data") as? JsonObject)?.keys?.sorted().orEmpty()
        BladePayStep2Probe(resp.code, jsonCode, msg, dataKeys)
      }
    }.getOrElse { err ->
      BladePayStep2Probe(-1, null, err.message ?: "请求异常", emptyList())
    }
  }

  private suspend fun cancelUnpaidOrder(
    client: OkHttpClient,
    orderId: String,
    cleanToken: String,
  ): String {
    val jsonBody = JsonObject(
      mapOf(
        "orderid" to JsonPrimitive(orderId),
        "synAccessSource" to JsonPrimitive("h5"),
      ),
    ).toString().toRequestBody("application/json; charset=utf-8".toMediaType())
    val req = Request.Builder()
      .url("$normalizedBase/charge/order/deleteOrder")
      .header("synjones-auth", "bearer $cleanToken")
      .header("synAccessSource", "h5")
      .post(jsonBody)
      .build()
    return runSuspendCatching {
      client.newCall(req).awaitResponse().use { resp ->
        val body = resp.body?.string().orEmpty()
        val obj = runSuspendCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val code = obj?.get("code").asIntOrNull()
        val msg = obj?.get("msg").asStringOrNull() ?: obj?.get("message").asStringOrNull() ?: ""
        "HTTP ${resp.code} code=${code ?: "-"} ${msg.take(40)}".trim()
      }
    }.getOrElse { err -> "ERR ${err.message ?: "cancel failed"}" }
  }

  private companion object {
    val ORDER_TIMESTAMP_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
  }
}
