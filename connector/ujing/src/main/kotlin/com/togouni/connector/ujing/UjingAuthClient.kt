package com.togouni.connector.ujing

import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingStoreSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale

/**
 * Shared low-level HTTP transport & Ujing API envelope unwrapper used by all sub-clients.
 */
internal class UjingTransport(
  val httpClient: OkHttpClient,
  val vault: SecureVault,
  val normalizedBase: String,
  val json: Json,
  val clockMs: () -> Long,
) {
  fun buildUrlSegments(
    segments: List<String>,
    appCode: String,
    h5: Boolean,
    queryParams: List<Pair<String, String>> = emptyList(),
  ): String {
    val builder = normalizedBase.toHttpUrl().newBuilder()
    if (h5 && segments.firstOrNull() != appCode) builder.addPathSegment(appCode)
    segments.forEach { seg -> builder.addPathSegment(seg) }
    queryParams.forEach { (k, v) -> builder.addQueryParameter(k, v) }
    return builder.build().toString()
  }

  fun buildUrl(
    path: String,
    appCode: String,
    h5: Boolean,
    queryParams: List<Pair<String, String>> = emptyList(),
  ): String {
    val cleanPath = path.trimStart('/')
    val routedPath = if (h5 && !cleanPath.startsWith("$appCode/")) "$appCode/$cleanPath" else cleanPath
    val builder = "$normalizedBase$routedPath".toHttpUrl().newBuilder()
    queryParams.forEach { (k, v) -> builder.addQueryParameter(k, v) }
    return builder.build().toString()
  }

  suspend fun buildRequest(
    url: String,
    appCode: String,
    h5: Boolean,
    requireAuth: Boolean,
  ): Request.Builder {
    val builder = Request.Builder()
      .url(url)
      .header("x-app-code", appCode)
      .header("x-app-version", APP_VERSION)
      .header("x-mobile-brand", MOBILE_BRAND)
      .header("x-mobile-model", MOBILE_MODEL)
      .header("x-mobile-id", "")
      .header("accept-encoding", "identity")
      .header("User-Agent", USER_AGENT)
    if (h5) {
      builder.header("Content-Type", JSON_CONTENT_TYPE)
    } else {
      builder.header("weex-version", WEEX_VERSION)
    }
    if (requireAuth) {
      val token = vault.getString(VaultKeys.UJING_ACCESS_TOKEN)
        ?.takeIf { it.isNotBlank() }
        ?: throw UjingSessionExpiredException("尚未登录 U 净账号")
      builder.header("Authorization", "Bearer $token")
    }
    return builder
  }

  suspend fun executeGet(
    url: String,
    appCode: String,
    h5: Boolean,
    requireAuth: Boolean,
    allowDeviceControlOk: Boolean = false,
  ): JsonElement {
    val req = buildRequest(url, appCode, h5, requireAuth).get().build()
    return parseAndUnwrap(executeHttp(req), allowDeviceControlOk)
  }

  suspend fun executePost(
    url: String,
    appCode: String,
    body: JsonObject,
    h5: Boolean,
    requireAuth: Boolean,
    allowDeviceControlOk: Boolean = false,
  ): JsonElement = parseAndUnwrap(executeRawPost(url, appCode, body, h5, requireAuth), allowDeviceControlOk)

  suspend fun executeRawPost(
    url: String,
    appCode: String,
    body: JsonObject,
    h5: Boolean,
    requireAuth: Boolean,
  ): String {
    val requestBody = body.toString().toRequestBody(JSON_MEDIA_TYPE)
    val req = buildRequest(url, appCode, h5, requireAuth).post(requestBody).build()
    return executeHttp(req)
  }

  suspend fun executeHttp(request: Request): String {
    httpClient.newCall(request).awaitResponse().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (resp.code == 401) throw UjingSessionExpiredException()
      if (resp.code == 429) throw UjingRiskControlException(429, "请求过于频繁，请稍后重试")
      if (!resp.isSuccessful) {
        val msg = extractEnvelopeMessage(body) ?: "U 净服务请求失败 (HTTP ${resp.code})"
        throw UjingApiException(resp.code, msg)
      }
      return body
    }
  }

  fun parseAndUnwrap(raw: String, allowDeviceControlOk: Boolean): JsonElement {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return JsonNull
    val root = runCatching { json.parseToJsonElement(trimmed) }.getOrElse {
      throw UjingApiException(-1, "U 净响应解析失败")
    }
    return unwrapEnvelope(root, allowDeviceControlOk)
  }

  fun unwrapEnvelope(root: JsonElement, allowDeviceControlOk: Boolean): JsonElement {
    val obj = root as? JsonObject ?: return root
    val code = obj["code"].asIntOrNull() ?: return root
    val message = obj["message"].asStringOrNull() ?: obj["msg"].asStringOrNull() ?: ""
    val data = obj["data"] ?: JsonNull

    if (code == 0) return data
    if (allowDeviceControlOk && code == CODE_DEVICE_CONTROL_COMPAT) {
      val dataObj = data as? JsonObject
      if (dataObj != null && dataObj["errorCode"].asIntOrNull() == 0) return data
    }
    if (code == 401 || code == -99) {
      throw UjingSessionExpiredException(message.ifBlank { "U 净登录态已失效，请重新登录" })
    }
    if (isRiskControlError(code, message, data)) {
      throw UjingRiskControlException(code, message.ifBlank { "触发安全滑块风控，请稍后重试" })
    }
    throw UjingApiException(code, message.ifBlank { "U 净接口返回错误 ($code)" })
  }

  private fun extractEnvelopeMessage(raw: String): String? = runCatching {
    val obj = json.parseToJsonElement(raw) as? JsonObject ?: return null
    obj["message"].asStringOrNull() ?: obj["msg"].asStringOrNull()
  }.getOrNull()

  private fun isRiskControlError(code: Int, message: String, data: JsonElement?): Boolean {
    if (code in RISK_CONTROL_CODES) return true
    val dataObj = data as? JsonObject
    if (dataObj != null) {
      if (dataObj["needCaptcha"].asBooleanOrNull() == true ||
        dataObj["needSlider"].asBooleanOrNull() == true ||
        dataObj["afs"].asBooleanOrNull() == true
      ) {
        return true
      }
    }
    val lower = message.lowercase()
    if (lower.contains("验证码错误") || lower.contains("验证码失效") ||
      lower.contains("验证码过期") || lower.contains("验证码无效")
    ) {
      return false
    }
    return RISK_KEYWORDS.any { lower.contains(it) }
  }

  companion object {
    const val APP_VERSION = "2.4.21"
    const val WEEX_VERSION = "1.1.90"
    const val MOBILE_BRAND = "HUAWEI"
    const val MOBILE_MODEL = "HBN-AL00"
    const val USER_AGENT = "okhttp/4.3.1"
    const val AFS_SWITCH_OFF = "AFS_SWITCH_OFF"
    private const val JSON_CONTENT_TYPE = "application/json; charset=utf-8"
    private val JSON_MEDIA_TYPE = JSON_CONTENT_TYPE.toMediaType()
    private const val CODE_DEVICE_CONTROL_COMPAT = 1703
    private val RISK_CONTROL_CODES = setOf(429, 1004, 1005, 1006, 1010, 4001, 4002, 10006, 10007, 10008)
    private val RISK_KEYWORDS = listOf(
      "滑块", "人机", "风控", "安全验证", "安全校验", "图形验证", "频次", "频繁",
      "slider", "risk", "afs", "robot", "captcha required",
    )
  }
}

/**
 * Internal sub-client owning ZA/BA auth, read-only profile & subject discovery, balance, and recharge.
 * Deliberately NEVER calls `captchaHasLogin`.
 */
internal class UjingAuthClient(
  private val transport: UjingTransport,
  private val fetchNearStoresQuick: suspend () -> List<UjingStoreSummary>,
) {
  suspend fun getSavedToken(): String? = transport.vault.getString(VaultKeys.UJING_ACCESS_TOKEN)

  suspend fun getSavedSubjectId(): Int? = transport.vault.getString(VaultKeys.UJING_SUBJECT_ID)?.toIntOrNull()

  suspend fun getSavedMaskedPhone(): String? = transport.vault.getString(VaultKeys.UJING_PHONE_MASKED)

  suspend fun clearSession() {
    transport.vault.remove(VaultKeys.UJING_ACCESS_TOKEN)
    transport.vault.remove(VaultKeys.UJING_SUBJECT_ID)
    transport.vault.remove(VaultKeys.UJING_PHONE_MASKED)
  }

  suspend fun sendCaptcha(mobile: String, voice: Boolean = false): Result<Unit> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val trimmed = mobile.trim()
        require(trimmed.isNotBlank()) { "请输入手机号" }
        val url = transport.buildUrl(
          path = "v1/captcha",
          appCode = UjingClient.APP_CODE_AUTH,
          h5 = false,
          queryParams = listOf(
            "mobile" to trimmed,
            "type" to if (voice) "3" else "1",
            "sessionId" to UjingTransport.AFS_SWITCH_OFF,
            "token" to UjingTransport.AFS_SWITCH_OFF,
            "sig" to UjingTransport.AFS_SWITCH_OFF,
          ),
        )
        transport.executeGet(url = url, appCode = UjingClient.APP_CODE_AUTH, h5 = false, requireAuth = false)
        Unit
      }
    }

  suspend fun login(mobile: String, captcha: String): Result<UjingLoginResult> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val trimmedMobile = mobile.trim()
        val trimmedCaptcha = captcha.trim()
        require(trimmedMobile.isNotBlank()) { "请输入手机号" }
        require(trimmedCaptcha.isNotBlank()) { "请输入验证码" }

        val payload = buildJsonObject {
          put("mobile", trimmedMobile)
          put("captcha", trimmedCaptcha)
        }
        val url = transport.buildUrl("login", UjingClient.APP_CODE_AUTH, h5 = false)
        val data = transport.executePost(url = url, appCode = UjingClient.APP_CODE_AUTH, body = payload, h5 = false, requireAuth = false)
        val obj = data as? JsonObject ?: throw UjingApiException(-1, "登录响应格式异常")
        val userObj = obj["user"] as? JsonObject

        val token = obj["token"].asStringOrNull()
          ?: obj["accessToken"].asStringOrNull()
          ?: obj["access_token"].asStringOrNull()
          ?: userObj?.get("token").asStringOrNull()
          ?: throw UjingApiException(-1, "登录未返回有效令牌")
        val subjectId = obj["serviceSubjectId"].asIntOrNull()?.takeIf { it > 0 }
          ?: obj["subjectId"].asIntOrNull()?.takeIf { it > 0 }
          ?: userObj?.get("serviceSubjectId").asIntOrNull()?.takeIf { it > 0 }
          ?: userObj?.get("subjectId").asIntOrNull()?.takeIf { it > 0 }
          ?: UjingClient.DEFAULT_SUBJECT_ID
        val college = obj["college"].asStringOrNull()
          ?: obj["collegeName"].asStringOrNull()
          ?: obj["schoolName"].asStringOrNull()
          ?: obj["serviceSubjectName"].asStringOrNull()
          ?: userObj?.get("college").asStringOrNull()
          ?: userObj?.get("schoolName").asStringOrNull()
          ?: ""
        val rawPhone = obj["mobile"].asStringOrNull() ?: obj["phone"].asStringOrNull() ?: trimmedMobile
        val maskedPhone = UjingJsonParser.maskPhone(rawPhone)

        transport.vault.putString(VaultKeys.UJING_ACCESS_TOKEN, token)
        transport.vault.putString(VaultKeys.UJING_SUBJECT_ID, subjectId.toString())
        transport.vault.putString(VaultKeys.UJING_PHONE_MASKED, maskedPhone)

        UjingLoginResult(token = token, subjectId = subjectId, maskedPhone = maskedPhone, college = college)
      }
    }

  suspend fun fetchUserProfile(): Result<UjingUserProfile> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val url = transport.buildUrl("users/", UjingClient.APP_CODE_AUTH, h5 = false)
      val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_AUTH, h5 = false, requireAuth = true)
      val obj = data as? JsonObject ?: JsonObject(emptyMap())
      val userObj = obj["user"] as? JsonObject
      val subjectObj = (obj["serviceSubject"] as? JsonObject) ?: (userObj?.get("serviceSubject") as? JsonObject)
      val subjectId = obj["serviceSubjectId"].asIntOrNull()?.takeIf { it > 0 }
        ?: obj["subjectId"].asIntOrNull()?.takeIf { it > 0 }
        ?: obj["lastServiceSubjectId"].asIntOrNull()?.takeIf { it > 0 }
        ?: subjectObj?.get("id").asIntOrNull()?.takeIf { it > 0 }
        ?: subjectObj?.get("_id").asIntOrNull()?.takeIf { it > 0 }
        ?: userObj?.get("serviceSubjectId").asIntOrNull()?.takeIf { it > 0 }
        ?: userObj?.get("subjectId").asIntOrNull()?.takeIf { it > 0 }
        ?: UjingJsonParser.extractSubjectIdsFromJson(data).firstOrNull()
        ?: 0
      val rawPhone = obj["mobile"].asStringOrNull()
        ?: obj["phone"].asStringOrNull()
        ?: userObj?.get("mobile").asStringOrNull()
        ?: ""
      val college = obj["college"].asStringOrNull()
        ?: obj["collegeName"].asStringOrNull()
        ?: obj["schoolName"].asStringOrNull()
        ?: subjectObj?.get("name").asStringOrNull()
        ?: userObj?.get("college").asStringOrNull()
        ?: ""
      UjingUserProfile(
        subjectId = subjectId,
        maskedPhone = if (rawPhone.isNotBlank()) UjingJsonParser.maskPhone(rawPhone) else "",
        college = college,
      )
    }
  }

  suspend fun discoverCandidateSubjectIds(): List<Int> = withContext(Dispatchers.IO) {
    coroutineScope {
      val profileTask = async {
        runSuspendCatching {
          val url = transport.buildUrl("users/", UjingClient.APP_CODE_AUTH, h5 = false)
          UjingJsonParser.extractSubjectIdsFromJson(transport.executeGet(url, UjingClient.APP_CODE_AUTH, h5 = false, requireAuth = true))
        }.getOrDefault(emptyList())
      }
      val washerHistoryTask = async {
        runSuspendCatching {
          val url = transport.buildUrl("orders/history", UjingClient.APP_CODE_WASHER, h5 = false)
          UjingJsonParser.extractSubjectIdsFromJson(transport.executeGet(url, UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true))
        }.getOrDefault(emptyList())
      }
      val waterHistoryTask = async {
        runSuspendCatching {
          val payload = buildJsonObject { put("page", 1); put("limit", 10) }
          val url = transport.buildUrl("water/waterOrderList", UjingClient.APP_CODE_WATER, h5 = true)
          UjingJsonParser.extractSubjectIdsFromJson(transport.executePost(url, UjingClient.APP_CODE_WATER, payload, h5 = true, requireAuth = true))
        }.getOrDefault(emptyList())
      }
      val showerHistoryTask = async {
        runSuspendCatching {
          val payload = buildJsonObject { put("orderType", 2); put("skip", 0); put("limit", 10) }
          val url = transport.buildUrl("shower/order/list", UjingClient.APP_CODE_SHOWER, h5 = false)
          UjingJsonParser.extractSubjectIdsFromJson(transport.executePost(url, UjingClient.APP_CODE_SHOWER, payload, h5 = false, requireAuth = true))
        }.getOrDefault(emptyList())
      }
      val dryerHistoryTask = async {
        runSuspendCatching {
          val url = transport.buildUrl("controlBox/orders/history", UjingClient.APP_CODE_DRYER, h5 = false)
          UjingJsonParser.extractSubjectIdsFromJson(transport.executeGet(url, UjingClient.APP_CODE_DRYER, h5 = false, requireAuth = true))
        }.getOrDefault(emptyList())
      }
      val nearStoresTask = async {
        runSuspendCatching {
          val direct = LinkedHashSet<Int>()
          val nearby = fetchNearStoresQuick()
          nearby.mapNotNull { it.subjectId.takeIf { id -> id > 0 } }.forEach { direct += it }
          if (direct.isEmpty()) {
            nearby
              .distinctBy { it.subjectName.ifBlank { it.storeId } }
              .map { it.storeId }
              .take(2)
              .forEach { sid ->
                runSuspendCatching {
                  val infoUrl = transport.buildUrl("app/washer/store/info", UjingClient.APP_CODE_WASHER, h5 = false, queryParams = listOf("storeId" to sid))
                  direct += UjingJsonParser.extractSubjectIdsFromJson(transport.executeGet(infoUrl, UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true))
                }
              }
          }
          direct.toList()
        }.getOrDefault(emptyList())
      }

      val combined = LinkedHashSet<Int>()
      listOf(profileTask, washerHistoryTask, waterHistoryTask, showerHistoryTask, dryerHistoryTask, nearStoresTask)
        .awaitAll()
        .flatten()
        .filter { it in 100..99_999_999 }
        .forEach { combined += it }
      combined.toList()
    }
  }

  suspend fun fetchBalance(subjectId: Int): Result<UjingBalance> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
      val url = transport.buildUrl(
        path = "bill/user/balance",
        appCode = UjingClient.APP_CODE_WASHER,
        h5 = false,
        queryParams = listOf("serviceSubjectId" to effectiveSubjectId.toString()),
      )
      val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true)
      val rootObj = data as? JsonObject ?: JsonObject(emptyMap())
      val nestedObj = (rootObj["account"] as? JsonObject)
        ?: (rootObj["wallet"] as? JsonObject)
        ?: (rootObj["balanceInfo"] as? JsonObject)
      val obj = if (
        rootObj.containsKey("rechargeBalance") ||
        rootObj.containsKey("giftBalance") ||
        rootObj.containsKey("presentBalance") ||
        rootObj.containsKey("channelBalance") ||
        rootObj.containsKey("ticketBalance") ||
        rootObj.containsKey("balance")
      ) {
        rootObj
      } else {
        nestedObj ?: rootObj
      }
      val recharge = obj["rechargeBalance"].asLongFenOrNull() ?: 0L
      val gift = obj["giftBalance"].asLongFenOrNull() ?: obj["presentBalance"].asLongFenOrNull() ?: 0L
      val channel = obj["channelBalance"].asLongFenOrNull() ?: 0L
      val fallbackTotal = if (recharge + gift + channel == 0L) {
        obj["ticketBalance"].asLongFenOrNull()
          ?: obj["userTicketBalance"].asLongFenOrNull()
          ?: obj["balance"].asLongFenOrNull()
          ?: obj["availableBalance"].asLongFenOrNull()
          ?: obj["totalBalance"].asLongFenOrNull()
          ?: 0L
      } else {
        0L
      }
      UjingBalance(
        rechargeBalanceFen = if (recharge > 0L) recharge else fallbackTotal,
        giftBalanceFen = gift,
        channelBalanceFen = channel,
        updatedAtEpochMs = transport.clockMs(),
      )
    }
  }

  suspend fun fetchRechargeItems(): Result<List<UjingRechargeItem>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val url = transport.buildUrl("app/bill/recharge/itemV2", UjingClient.APP_CODE_WASHER, h5 = false)
      val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true)
      val arr = UjingJsonParser.extractArray(data, "list", "items", "rechargeItems", "records")
      arr.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val amountFen = obj["price"].asLongFenOrNull()
          ?: obj["amount"].asLongFenOrNull()
          ?: obj["rechargeAmount"].asLongFenOrNull()
          ?: 0L
        if (amountFen <= 0L) return@mapNotNull null
        val itemId = obj["id"].asStringOrNull() ?: obj["itemId"].asStringOrNull() ?: "recharge_$amountFen"
        val giftFen = obj["giftAmount"].asLongFenOrNull()
          ?: obj["presentAmount"].asLongFenOrNull()
          ?: obj["giveAmount"].asLongFenOrNull()
          ?: 0L
        val yuanLabel = if (amountFen % 100L == 0L) "${amountFen / 100L} 元" else String.format(Locale.US, "%.2f 元", amountFen / 100.0)
        val title = obj["title"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: obj["desc"].asStringOrNull() ?: "充 $yuanLabel"
        val giftTag = if (giftFen > 0L) {
          val gYuan = if (giftFen % 100L == 0L) "${giftFen / 100L}" else String.format(Locale.US, "%.2f", giftFen / 100.0)
          "赠 ¥$gYuan"
        } else {
          ""
        }
        val tag = obj["tag"].asStringOrNull() ?: obj["label"].asStringOrNull() ?: obj["tip"].asStringOrNull() ?: giftTag
        UjingRechargeItem(itemId, title, amountFen, giftFen, tag)
      }
    }
  }

  suspend fun createRechargeOrder(
    totalFeeFen: Long,
    subjectId: Int,
    channel: String = "alipay",
    branchType: Int = 0,
  ): Result<UjingRechargeCreateResult> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      require(totalFeeFen > 0L) { "充值金额无效" }
      val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
      fun buildPayload(payVer: Int) = buildJsonObject {
        put("serviceSubjectId", effectiveSubjectId)
        put("totalFee", totalFeeFen)
        put("channel", channel)
        put("redPacketId", 0)
        put("branchType", branchType)
        put("payVersion", payVer)
      }
      val url = transport.buildUrl("bill/recharge/create", UjingClient.APP_CODE_WASHER, h5 = false)
      val data = try {
        transport.executePost(url = url, appCode = UjingClient.APP_CODE_WASHER, body = buildPayload(1), h5 = false, requireAuth = true)
      } catch (err: UjingApiException) {
        if (UjingOrderPayClient.isLowVersionError(err)) {
          transport.executePost(url = url, appCode = UjingClient.APP_CODE_WASHER, body = buildPayload(2), h5 = false, requireAuth = true)
        } else {
          throw err
        }
      }
      val obj = data as? JsonObject ?: JsonObject(emptyMap())
      val (orderInfo, payUrl) = UjingJsonParser.extractOrderInfoAndPayUrl(transport.json, obj)
      val orderNo = obj["orderNo"].asStringOrNull() ?: obj["orderId"].asStringOrNull() ?: ""
      UjingRechargeCreateResult(orderInfo = orderInfo, payUrl = payUrl, orderNo = orderNo)
    }
  }

  suspend fun checkRechargeLastStatus(): Result<UjingRechargeStatusResult> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val url = transport.buildUrl("bill/rechargeOrder/lastStatus", UjingClient.APP_CODE_WASHER, h5 = false)
      val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true)
      val status = (data as? JsonObject)?.get("status").asIntOrNull() ?: -1
      UjingRechargeStatusResult(paid = status in setOf(1, 2, 20, 50), status = status)
    }
  }
}
