package com.togouni.connector.wxykt

import com.togouni.core.data.security.SecureVault
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.PayCodeBatch
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.WalletSnapshot
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class WxyktLoginResult(
  val accessToken: String,
  val expiresInSeconds: Long,
  val studentName: String,
)

data class WxyktSyncBundle(
  val wallet: WalletSnapshot,
  val transactions: List<CardTransaction>,
  val monthlyStats: TurnoverStats?,
)

data class ElectricityProbeResult(
  val h5QuerySupported: Boolean,
  val summary: String,
  val feeItemName: String? = null,
)

data class ElectricityLevelDef(
  val level: Int,
  val code: String,
  val name: String,
)

data class ElectricityOption(
  val value: String,
  val name: String,
)

data class ElectricityStepResult(
  val levels: List<ElectricityLevelDef> = emptyList(),
  val moreImpl: Boolean = false,
  val options: List<ElectricityOption> = emptyList(),
  val details: Map<String, String> = emptyMap(),
  val summaryValue: String = "",
  val amountText: String? = null,
  val tipInfo: String? = null,
  val rawDataJson: String? = null,
)

data class ElectricityRechargeCheckout(
  val baseUrl: String,
  val autoSubmitHtml: String,
  val amountYuan: String,
  val roomLabel: String,
)

data class ElectricityNativePayResult(
  val orderId: String,
  val amountYuan: String,
  val roomLabel: String,
  val isAsyncPending: Boolean = false,
  val message: String = "电费充值成功",
)

data class PreparedElectricityCardPay(
  val orderId: String,
  val payTypeId: String,
  val payTypeCode: String,
  val accountNo: String?,
  val keyboard: com.togouni.core.model.protocol.SynjonesKeyboardPayload,
  val amountYuan: String,
  val roomLabel: String,
  val preparedAtMs: Long,
)

class WxyktSessionExpiredException(message: String = "一卡通登录态已失效，请重新登录") : IOException(message)

class WxyktAuthException(message: String) : IOException(message)

class WxyktElectricityException(message: String) : IOException(message)

/**
 * Verified Synjones "慧新e校" Berserker API client facade for http://wxykt.tiangong.edu.cn.
 * Delegates to [WxyktAuthAndCardClient] and [WxyktElectricityCashierClient] while keeping
 * public constructor, methods, and companion helpers backward-compatible.
 */
class WxyktClient(
  httpClient: OkHttpClient,
  vault: SecureVault? = null,
  baseUrl: String = DEFAULT_BASE_URL,
  clockMs: () -> Long = System::currentTimeMillis,
) {
  private val normalizedBase = baseUrl.trimEnd('/')
  private val json = Json { ignoreUnknownKeys = true; isLenient = true }
  private val authAndCard = WxyktAuthAndCardClient(httpClient, vault, normalizedBase, json, clockMs)
  private val electricityCashier = WxyktElectricityCashierClient(
    httpClient = httpClient,
    normalizedBase = normalizedBase,
    json = json,
    clockMs = clockMs,
    extractErrorMessage = authAndCard::extractErrorMessage,
  )

  suspend fun login(studentId: String, plainPassword: String): Result<WxyktLoginResult> =
    authAndCard.login(studentId, plainPassword)

  suspend fun getSavedToken(): String? = authAndCard.getSavedToken()

  suspend fun clearCachedPayCodeBatch() = authAndCard.clearCachedPayCodeBatch()

  suspend fun clearCachedAuthCodeBatch() = authAndCard.clearCachedAuthCodeBatch()

  suspend fun clearSession() = authAndCard.clearSession()

  suspend fun hasBiometricCardPin(): Boolean = authAndCard.hasBiometricCardPin()

  suspend fun saveBiometricCardPin(cardPin: String) = authAndCard.saveBiometricCardPin(cardPin)

  suspend fun loadBiometricCardPin(): String? = authAndCard.loadBiometricCardPin()

  suspend fun clearBiometricCardPin() = authAndCard.clearBiometricCardPin()

  suspend fun fetchWalletAndTurnover(
    token: String,
    today: LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai")),
  ): Result<WxyktSyncBundle> = authAndCard.fetchWalletAndTurnover(token, today)

  suspend fun fetchMonthlyHistory(
    token: String,
    yearMonth: YearMonth,
    maxPages: Int = 4,
  ): Result<WxyktMonthlyHistoryBundle> = authAndCard.fetchMonthlyHistory(token, yearMonth, maxPages)

  suspend fun fetchPayCodeBatch(token: String): Result<PayCodeBatch> = authAndCard.fetchPayCodeBatch(token)

  suspend fun loadCachedPayCodeBatch(): PayCodeBatch? = authAndCard.loadCachedPayCodeBatch()

  suspend fun fetchAuthCodeBatch(token: String): Result<PayCodeBatch> = authAndCard.fetchAuthCodeBatch(token)

  suspend fun loadCachedAuthCodeBatch(): PayCodeBatch? = authAndCard.loadCachedAuthCodeBatch()

  suspend fun probeElectricityFee468(token: String): Result<ElectricityProbeResult> =
    electricityCashier.probeElectricityFee468(token)

  suspend fun queryElectricityStep(
    token: String,
    level: Int = 0,
    selectedParams: Map<String, String> = emptyMap(),
    isFinalIec: Boolean = false,
    feeItemId: Int = DEFAULT_ELECTRICITY_FEE_ITEM_ID,
  ): Result<ElectricityStepResult> =
    electricityCashier.queryElectricityStep(token, level, selectedParams, isFinalIec, feeItemId)

  suspend fun prepareElectricityRechargeCheckout(
    token: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
    roomLabel: String,
    amountYuan: String,
    feeItemId: Int = DEFAULT_ELECTRICITY_FEE_ITEM_ID,
    probeCashierAgentType: Boolean = !isLoopbackBaseUrl(normalizedBase),
  ): Result<ElectricityRechargeCheckout> = electricityCashier.prepareElectricityRechargeCheckout(
    token = token,
    totalLevels = totalLevels,
    selectedParams = selectedParams,
    roomLabel = roomLabel,
    amountYuan = amountYuan,
    feeItemId = feeItemId,
    probeCashierAgentType = probeCashierAgentType,
  )

  suspend fun prepareNativeElectricityCardPay(
    token: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
    roomLabel: String,
    amountYuan: String,
    feeItemId: Int = DEFAULT_ELECTRICITY_FEE_ITEM_ID,
  ): Result<PreparedElectricityCardPay> = electricityCashier.prepareNativeElectricityCardPay(
    token = token,
    totalLevels = totalLevels,
    selectedParams = selectedParams,
    roomLabel = roomLabel,
    amountYuan = amountYuan,
    feeItemId = feeItemId,
  )

  suspend fun refreshPreparedElectricityKeyboard(
    token: String,
    prepared: PreparedElectricityCardPay,
  ): Result<PreparedElectricityCardPay> = electricityCashier.refreshPreparedElectricityKeyboard(token, prepared)

  suspend fun commitPreparedElectricityCardPay(
    token: String,
    prepared: PreparedElectricityCardPay,
    cardPin: String,
  ): Result<ElectricityNativePayResult> = electricityCashier.commitPreparedElectricityCardPay(token, prepared, cardPin)

  suspend fun payElectricityByCardAccount(
    token: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
    roomLabel: String,
    amountYuan: String,
    cardPin: String,
    feeItemId: Int = DEFAULT_ELECTRICITY_FEE_ITEM_ID,
  ): Result<ElectricityNativePayResult> = electricityCashier.payElectricityByCardAccount(
    token = token,
    totalLevels = totalLevels,
    selectedParams = selectedParams,
    roomLabel = roomLabel,
    amountYuan = amountYuan,
    cardPin = cardPin,
    feeItemId = feeItemId,
  )

  suspend fun diagnoseElectricityCardPay(
    token: String,
    totalLevels: Int,
    selectedParams: Map<String, String>,
    roomLabel: String,
    feeItemId: Int = DEFAULT_ELECTRICITY_FEE_ITEM_ID,
  ): Result<String> = electricityCashier.diagnoseElectricityCardPay(
    token = token,
    totalLevels = totalLevels,
    selectedParams = selectedParams,
    roomLabel = roomLabel,
    feeItemId = feeItemId,
  )

  fun buildPortalWebUrl(routePath: String, token: String): String =
    authAndCard.buildPortalWebUrl(routePath, token)

  companion object {
    const val DEFAULT_BASE_URL = "http://wxykt.tiangong.edu.cn"
    const val DEFAULT_PAYCODE_WS_URL = "ws://wxykt.tiangong.edu.cn/websocket/mobile_service_platform/qrcode_ykt/payCode"
    const val DEFAULT_ELECTRICITY_FEE_ITEM_ID = 468
    const val DEFAULT_ELECTRICITY_PORTAL_PATH = "/charge-pc/#/pays/468"
    /** Verified Tiangong Alipay campus-card direct recharge page scheme (skips mini-program home). */
    const val ALIPAY_CARD_RECHARGE_SCHEME =
      "alipays://platformapi/startapp?appId=2021002134618431&page=pages%2Frecargar%2Frecargar"
    internal const val CHARGE_ORDER_APP_ID = "56321"
    private const val CHARGE_ORDER_SECRET_KEY = "0osTIhce7uPvDKHz6aa67bhCukaKoYl4"

    fun signChargeOrderParams(
      params: Map<String, String>,
      appId: String = CHARGE_ORDER_APP_ID,
      secretKey: String = CHARGE_ORDER_SECRET_KEY,
      timestamp: String,
      nonce: String,
    ): Map<String, String> {
      val merged = LinkedHashMap<String, String>(params.size + 5)
      merged.putAll(params)
      merged["APP_ID"] = appId
      merged["TIMESTAMP"] = timestamp
      merged["SIGN_TYPE"] = "SHA256"
      merged["NONCE"] = nonce
      val sb = StringBuilder()
      merged.keys.sorted().forEach { key ->
        if (key == "SIGN" || key == "SECRET_KEY") return@forEach
        val value = merged[key]
        if (!value.isNullOrEmpty()) {
          sb.append(key).append('=').append(value).append('&')
        }
      }
      sb.append("SECRET_KEY=").append(secretKey)
      val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))
      val hex = buildString(digest.size * 2) {
        for (b in digest) {
          val v = b.toInt() and 0xFF
          if (v < 16) append('0')
          append(v.toString(16))
        }
      }.uppercase()
      merged["SIGN"] = hex
      return merged
    }

    internal fun stripBearerPrefix(raw: String): String {
      var s = raw.trim()
      while (s.startsWith("bearer ", ignoreCase = true)) {
        s = s.substring(7).trimStart()
      }
      return s
    }

    internal fun isLoopbackBaseUrl(url: String): Boolean {
      val lower = url.lowercase()
      return lower.contains("://127.0.0.1") || lower.contains("://localhost") || lower.contains("://[::1]")
    }

    internal fun extractOrderIdFromPaymentUrl(url: String): String? {
      if (url.isBlank()) return null
      val parsed = url.toHttpUrlOrNull()
      parsed?.queryParameter("orderid")?.takeIf { it.isNotBlank() }?.let { return it }
      val match = Regex("""(?:[?&#]|^)orderid=([^&#\s]+)""", RegexOption.IGNORE_CASE).find(url)
      return match?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
        runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
      }
    }

    internal fun summarizeSanitizedRedirectLocation(location: String): String {
      if (location.isBlank()) return "<none>"
      val pathAndRoute = location.substringBefore('?')
      val hasHash = location.contains('#')
      val queryParts = buildList {
        val beforeHash = location.substringBefore('#')
        if (beforeHash.contains('?')) add(beforeHash.substringAfter('?'))
        if (hasHash) {
          val frag = location.substringAfter('#')
          if (frag.contains('?')) add(frag.substringAfter('?'))
        }
      }
      val safeParams = queryParts.flatMap { it.split('&') }.mapNotNull { seg ->
        val idx = seg.indexOf('=')
        if (idx <= 0) return@mapNotNull null
        val k = seg.substring(0, idx)
        val v = seg.substring(idx + 1)
        when {
          k.equals("synjones-auth", ignoreCase = true) ||
            k.equals("token", ignoreCase = true) ||
            k.equals("access_token", ignoreCase = true) -> {
            val hasBearer = v.startsWith("bearer", ignoreCase = true)
            "$k=<redacted:bearer=$hasBearer,len=${v.length}>"
          }
          k.equals("orderid", ignoreCase = true) -> "$k=..${v.takeLast(4)}"
          k.equals("wxAgentType", ignoreCase = true) ||
            k.equals("synAccessSource", ignoreCase = true) ||
            k.equals("msg", ignoreCase = true) -> "$k=$v"
          else -> "$k=<present>"
        }
      }
      return "$pathAndRoute(hash=$hasHash,params=[${safeParams.joinToString(",")}])"
    }

    fun sanitizeDiagnosticText(raw: String): String {
      var out = raw
      out = out.replace(Regex("""eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+"""), "<jwt>")
      out = out.replace(Regex("""(?i)(bearer\s+)[A-Za-z0-9._-]{8,}"""), "$1<redacted>")
      out = out.replace(Regex("""(?i)(synjones-auth|access_token|token|password)=[^&\s,\]]+"""), "$1=<redacted>")
      out = out.replace(Regex("""\b\d{9,}\b"""), "<num>")
      return out
    }

    private fun normalizeAgentType(agentType: String): String {
      val trimmed = agentType.trim()
      return if (trimmed.isBlank() || trimmed.equals("pc", ignoreCase = true)) "h5" else trimmed
    }

    private fun normalizeFragmentQuery(fragment: String, cleanToken: String, effectiveAgent: String): String {
      val qIdx = fragment.indexOf('?')
      if (qIdx < 0) return fragment
      val routePrefix = fragment.substring(0, qIdx)
      val rawQuery = fragment.substring(qIdx + 1)
      if (rawQuery.isBlank()) return fragment
      val kept = mutableListOf<String>()
      var hasWxAgent = false
      var hasSynSrc = false
      rawQuery.split('&').forEach { seg ->
        if (seg.isBlank()) return@forEach
        val eq = seg.indexOf('=')
        val name = if (eq >= 0) seg.substring(0, eq) else seg
        val rawVal = if (eq >= 0) seg.substring(eq + 1) else ""
        val decoded = runCatching { java.net.URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
        when {
          name.equals("synjones-auth", ignoreCase = true) || name.equals("token", ignoreCase = true) -> {
            val normalized = stripBearerPrefix(decoded).ifBlank { cleanToken }
            if (normalized.isNotBlank()) {
              kept += "$name=${java.net.URLEncoder.encode(normalized, "UTF-8")}"
            }
          }
          name.equals("wxAgentType", ignoreCase = true) -> {
            kept += "$name=$effectiveAgent"
            hasWxAgent = true
          }
          name.equals("synAccessSource", ignoreCase = true) -> {
            kept += "$name=$effectiveAgent"
            hasSynSrc = true
          }
          else -> kept += seg
        }
      }
      if (!hasWxAgent) kept += "wxAgentType=$effectiveAgent"
      if (!hasSynSrc) kept += "synAccessSource=$effectiveAgent"
      return "$routePrefix?${kept.joinToString("&")}"
    }

    private val STRICT_AMOUNT_REGEX = Regex("""^\d+(?:\.\d{1,2})?$""")
    private val MIN_ELECTRICITY_AMOUNT = java.math.BigDecimal("0.01")
    private val MAX_ELECTRICITY_AMOUNT = java.math.BigDecimal("2000.00")

    fun parseValidatedAmountYuan(raw: String): String? {
      val trimmed = raw.trim()
      if (!STRICT_AMOUNT_REGEX.matches(trimmed)) return null
      val bd = runCatching { java.math.BigDecimal(trimmed) }.getOrNull() ?: return null
      if (bd < MIN_ELECTRICITY_AMOUNT || bd > MAX_ELECTRICITY_AMOUNT) return null
      val scaled = bd.setScale(2, java.math.RoundingMode.UNNECESSARY)
      val fen = scaled.movePointRight(2).longValueExact()
      return if (fen % 100L == 0L) (fen / 100L).toString() else scaled.toPlainString()
    }

    fun resolveSameOriginLocation(location: String, baseUrl: String = DEFAULT_BASE_URL): okhttp3.HttpUrl? {
      val base = baseUrl.trimEnd('/').plus("/").toHttpUrlOrNull() ?: return null
      val resolved = base.resolve(location.trim()) ?: return null
      val sameHostAsBase = resolved.host.equals(base.host, ignoreCase = true)
      if (sameHostAsBase) {
        val samePort = resolved.port == base.port
        val safeHttpsUpgrade = base.scheme == "http" && base.port == 80 &&
          resolved.scheme == "https" && resolved.port == 443
        return if (samePort || safeHttpsUpgrade) resolved else null
      }
      val defaultBase = DEFAULT_BASE_URL.toHttpUrl()
      if (isLoopbackBaseUrl(baseUrl) && resolved.host.equals(defaultBase.host, ignoreCase = true)) {
        val validDefaultPort = (resolved.scheme == "http" && resolved.port == 80) ||
          (resolved.scheme == "https" && resolved.port == 443)
        if (validDefaultPort) return resolved
      }
      return null
    }

    fun normalizePaymentCashierUrl(
      locationUrl: String,
      rawToken: String,
      baseUrl: String = DEFAULT_BASE_URL,
      agentType: String = "h5",
    ): String {
      val cleanToken = stripBearerPrefix(rawToken)
      val effectiveAgent = normalizeAgentType(agentType)
      val parsed = resolveSameOriginLocation(locationUrl, baseUrl)
        ?: throw WxyktElectricityException("电费收银台跳转地址异常，已拦截非校方域名重定向")
      val builder = parsed.newBuilder().query(null)
      if (parsed.encodedPath.equals("/payment-pc", ignoreCase = true) ||
        parsed.encodedPath.startsWith("/payment-pc/", ignoreCase = true)
      ) {
        val suffix = parsed.encodedPath.substring("/payment-pc".length).trimStart('/')
        builder.encodedPath(if (suffix.isEmpty()) "/payment/" else "/payment/$suffix")
      }
      var hasAuthParam = false
      var hasWxAgentType = false
      var hasSynAccessSource = false
      for (i in 0 until parsed.querySize) {
        val name = parsed.queryParameterName(i)
        val value = parsed.queryParameterValue(i)
        when {
          name.equals("synjones-auth", ignoreCase = true) || name.equals("token", ignoreCase = true) -> {
            val normalized = value?.let(::stripBearerPrefix).orEmpty().ifBlank { cleanToken }
            if (normalized.isNotBlank()) {
              builder.addQueryParameter(name, normalized)
              hasAuthParam = true
            }
          }
          name.equals("wxAgentType", ignoreCase = true) -> {
            builder.addQueryParameter(name, effectiveAgent)
            hasWxAgentType = true
          }
          name.equals("synAccessSource", ignoreCase = true) -> {
            builder.addQueryParameter(name, effectiveAgent)
            hasSynAccessSource = true
          }
          else -> builder.addQueryParameter(name, value)
        }
      }
      if (!hasAuthParam && cleanToken.isNotBlank()) builder.addQueryParameter("synjones-auth", cleanToken)
      if (!hasWxAgentType) builder.addQueryParameter("wxAgentType", effectiveAgent)
      if (!hasSynAccessSource) builder.addQueryParameter("synAccessSource", effectiveAgent)
      val existingFragment = parsed.encodedFragment
      if (!existingFragment.isNullOrBlank()) {
        builder.encodedFragment(normalizeFragmentQuery(existingFragment, cleanToken, effectiveAgent))
      }
      return builder.build().toString()
    }

    private fun escapeJsString(raw: String): String = buildString(raw.length + 8) {
      for (ch in raw) {
        when (ch) {
          '\\' -> append("\\\\")
          '"' -> append("\\\"")
          '\'' -> append("\\'")
          '\n' -> append("\\n")
          '\r' -> append("\\r")
          '<' -> append("\\u003C")
          '>' -> append("\\u003E")
          else -> append(ch)
        }
      }
    }

    fun buildCashierBootstrapHtml(
      targetUrl: String,
      rawToken: String,
      agentType: String = "h5",
    ): String {
      val cleanToken = stripBearerPrefix(rawToken)
      val effectiveAgent = normalizeAgentType(agentType)
      val tokenJs = escapeJsString(cleanToken)
      val agentJs = escapeJsString(effectiveAgent)
      val urlJs = escapeJsString(targetUrl)
      return """
        <!DOCTYPE html>
        <html>
        <head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>
        <body style="font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;margin:0;color:#475063;background:#F6F8FC;">
          <p>正在进入天工大官方电费收银台…</p>
          <script>
            try {
              if ("$tokenJs") {
                sessionStorage.setItem("access_token", "$tokenJs");
                sessionStorage.setItem("token_type", "bearer");
              }
              sessionStorage.setItem("agentType", "$agentJs");
              sessionStorage.removeItem("synjonesAgent");
              localStorage.removeItem("H5AuthCode");
              localStorage.removeItem("frontConfig");
              localStorage.removeItem("ecardConfig");
            } catch (e) {}
            window.location.replace("$urlJs");
          </script>
        </body>
        </html>
      """.trimIndent()
    }

    fun buildAutoSubmitOrderHtml(
      actionUrl: String,
      fields: Map<String, String>,
      rawToken: String = "",
      agentType: String = "h5",
    ): String {
      fun esc(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
      val cleanToken = stripBearerPrefix(rawToken.ifBlank { fields["synjones-auth"].orEmpty() })
      val effectiveAgent = normalizeAgentType(agentType)
      val tokenJs = escapeJsString(cleanToken)
      val agentJs = escapeJsString(effectiveAgent)
      val inputs = fields.entries.joinToString("\n") { (k, v) ->
        """<input type="hidden" name="${esc(k)}" value="${esc(v)}" />"""
      }
      return """
        <!DOCTYPE html>
        <html>
        <head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>
        <body style="font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;margin:0;color:#475063;background:#F6F8FC;">
          <p>正在安全跳转天工大官方电费收银台…</p>
          <form id="tguOrderForm" method="post" action="${esc(actionUrl)}">
            $inputs
          </form>
          <script>
            try {
              if ("$tokenJs") {
                sessionStorage.setItem("access_token", "$tokenJs");
                sessionStorage.setItem("token_type", "bearer");
              }
              sessionStorage.setItem("agentType", "$agentJs");
              sessionStorage.removeItem("synjonesAgent");
              localStorage.removeItem("H5AuthCode");
              localStorage.removeItem("frontConfig");
              localStorage.removeItem("ecardConfig");
            } catch (e) {}
            document.getElementById('tguOrderForm').submit();
          </script>
        </body>
        </html>
      """.trimIndent()
    }
  }
}
