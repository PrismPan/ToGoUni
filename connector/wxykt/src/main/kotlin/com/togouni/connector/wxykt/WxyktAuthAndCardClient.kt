package com.togouni.connector.wxykt

import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.CampusCardSpendingAnalyzer
import com.togouni.core.model.CardTransaction
import com.togouni.core.model.PayCodeBatch
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.protocol.SynjonesKeyboardCipher
import com.togouni.core.model.protocol.UnsupportedKeyboardCharException
import com.togouni.core.model.protocol.WxyktPayloadParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class WxyktMonthlyHistoryBundle(
  val yearMonth: String,
  val stats: TurnoverStats?,
  val previousMonthStats: TurnoverStats?,
  val transactions: List<CardTransaction>,
)

/**
 * Internal sub-client owning WXYKT 70-day OAuth login, real-time card balance, turnover/monthly
 * stats queries, offline 10-code PayCode/AuthCode batches, and biometric PIN vault storage.
 */
internal class WxyktAuthAndCardClient(
  private val httpClient: OkHttpClient,
  private val vault: SecureVault?,
  private val normalizedBase: String,
  private val json: Json,
  private val clockMs: () -> Long,
) {
  suspend fun login(studentId: String, plainPassword: String): Result<WxyktLoginResult> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        require(studentId.isNotBlank()) { "请输入学号" }
        require(plainPassword.isNotBlank()) { "请输入密码" }

        val kbReq = Request.Builder()
          .url("$normalizedBase/berserker-secure/keyboard?type=Standard&order=0&synAccessSource=h5")
          .get()
          .build()
        val kbJson = httpClient.newCall(kbReq).awaitResponse().use { resp ->
          if (!resp.isSuccessful) throw IOException("获取安全键盘失败 (HTTP ${resp.code})")
          resp.body?.string().orEmpty()
        }
        val keyboard = WxyktPayloadParser.parseKeyboard(kbJson)

        val encodedPwd = try {
          SynjonesKeyboardCipher.encodeLoginPassword(plainPassword, keyboard)
        } catch (ex: UnsupportedKeyboardCharException) {
          throw WxyktAuthException("一卡通安全键盘暂不支持字符「${ex.unsupportedChar}」（不支持圆括号与等号）")
        }

        val form = FormBody.Builder()
          .add("username", studentId.trim())
          .add("password", encodedPwd)
          .add("grant_type", "password")
          .add("scope", "all")
          .add("loginFrom", "h5")
          .add("logintype", "snoNew")
          .add("device_token", "h5")
          .add("synAccessSource", "h5")
          .build()

        val tokenReq = Request.Builder()
          .url("$normalizedBase/berserker-auth/oauth/token")
          .header("Authorization", H5_CLIENT_BASIC_AUTH)
          .post(form)
          .build()

        val tokenBody = httpClient.newCall(tokenReq).awaitResponse().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            val errMsg = extractErrorMessage(raw) ?: "一卡通登录失败 (HTTP ${resp.code})"
            throw WxyktAuthException(errMsg)
          }
          raw
        }

        val dto = json.decodeFromString<OAuthTokenDto>(tokenBody)
        if (dto.access_token.isBlank()) {
          throw WxyktAuthException(extractErrorMessage(tokenBody) ?: "登录未返回有效令牌")
        }

        vault?.putString(VaultKeys.WXYKT_ACCESS_TOKEN, dto.access_token)
        WxyktLoginResult(
          accessToken = dto.access_token,
          expiresInSeconds = dto.expires_in,
          studentName = dto.name,
        )
      }
    }

  suspend fun getSavedToken(): String? = vault?.getString(VaultKeys.WXYKT_ACCESS_TOKEN)

  suspend fun clearCachedPayCodeBatch() {
    vault?.remove(VaultKeys.WXYKT_PAYCODE_BATCH)
  }

  suspend fun clearCachedAuthCodeBatch() {
    vault?.remove(VaultKeys.WXYKT_AUTHCODE_BATCH)
  }

  suspend fun clearSession() {
    vault?.remove(VaultKeys.WXYKT_ACCESS_TOKEN)
    vault?.remove(VaultKeys.WXYKT_PAYCODE_BATCH)
    vault?.remove(VaultKeys.WXYKT_AUTHCODE_BATCH)
    vault?.remove(VaultKeys.WXYKT_BIOMETRIC_CARD_PIN)
  }

  suspend fun hasBiometricCardPin(): Boolean =
    !vault?.getString(VaultKeys.WXYKT_BIOMETRIC_CARD_PIN).isNullOrBlank()

  suspend fun saveBiometricCardPin(cardPin: String) {
    val clean = cardPin.trim()
    require(clean.length == 6 && clean.all(Char::isDigit)) { "校园卡密码必须为 6 位数字" }
    vault?.putString(VaultKeys.WXYKT_BIOMETRIC_CARD_PIN, clean)
  }

  suspend fun loadBiometricCardPin(): String? =
    vault?.getString(VaultKeys.WXYKT_BIOMETRIC_CARD_PIN)
      ?.trim()
      ?.takeIf { it.length == 6 && it.all(Char::isDigit) }

  suspend fun clearBiometricCardPin() {
    vault?.remove(VaultKeys.WXYKT_BIOMETRIC_CARD_PIN)
  }

  suspend fun fetchWalletAndTurnover(
    token: String,
    today: LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai")),
  ): Result<WxyktSyncBundle> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val cardsJson = try {
        authedGet("$normalizedBase/berserker-app/ykt/tsm/queryCard?synAccessSource=h5", token)
      } catch (ex: WxyktSessionExpiredException) {
        throw ex
      } catch (_: Exception) {
        authedGet("$normalizedBase/berserker-app/ykt/tsm/getCampusCards?synAccessSource=h5", token)
      }
      val wallet = WxyktPayloadParser.parseWalletSnapshot(cardsJson, clockMs())

      val turnoverJson = authedGet(
        "$normalizedBase/berserker-search/search/personal/turnover?size=20&current=1&synAccessSource=h5",
        token,
      )
      val transactions = WxyktPayloadParser.parseTurnoverPage(turnoverJson)

      val fromDate = today.withDayOfMonth(1).toString()
      val toDate = today.toString()
      val stats = fetchStatsForRange(token, fromDate, toDate)

      WxyktSyncBundle(
        wallet = wallet,
        transactions = transactions,
        monthlyStats = stats,
      )
    }
  }

  /**
   * Fetches isolated historical month stats (plus previous month for MoM comparison) and
   * defensive paginated turnover filtered client-side by [yearMonth].
   * NEVER overwrites caller's live `monthlyStats` or Room `card_transactions`.
   */
  suspend fun fetchMonthlyHistory(
    token: String,
    yearMonth: YearMonth,
    maxPages: Int = 4,
  ): Result<WxyktMonthlyHistoryBundle> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val ymKey = yearMonth.toString()
      val fromDate = yearMonth.atDay(1).toString()
      val toDate = yearMonth.atEndOfMonth().toString()
      val stats = fetchStatsForRange(token, fromDate, toDate)

      val prevYm = yearMonth.minusMonths(1)
      val prevStats = fetchStatsForRange(
        token = token,
        fromDate = prevYm.atDay(1).toString(),
        toDate = prevYm.atEndOfMonth().toString(),
      )

      val collected = LinkedHashMap<String, CardTransaction>()
      val safeMaxPages = maxPages.coerceIn(1, 5)
      for (page in 1..safeMaxPages) {
        val raw = authedGet(
          "$normalizedBase/berserker-search/search/personal/turnover?size=50&current=$page&synAccessSource=h5",
          token,
        )
        val parsed = WxyktPayloadParser.parseTurnoverPageDetailed(raw)
        if (parsed.records.isEmpty()) break
        var oldestYm: String? = null
        parsed.records.forEach { tx ->
          val txYm = CampusCardSpendingAnalyzer.extractYearMonthKey(tx.occurredAt)
          val prevOldest = oldestYm
          if (txYm != null && (prevOldest == null || txYm < prevOldest)) {
            oldestYm = txYm
          }
          if (txYm == ymKey) {
            collected.putIfAbsent(tx.id, tx)
          }
        }
        if (page >= parsed.pages) break
        val settledOldest = oldestYm
        if (settledOldest != null && settledOldest < ymKey) break
      }

      WxyktMonthlyHistoryBundle(
        yearMonth = ymKey,
        stats = stats,
        previousMonthStats = prevStats,
        transactions = collected.values.toList(),
      )
    }
  }

  private suspend fun fetchStatsForRange(token: String, fromDate: String, toDate: String): TurnoverStats? =
    runSuspendCatching {
      val statsJson = authedGet(
        "$normalizedBase/berserker-search/statistics/turnover/count?timeFrom=$fromDate&timeTo=$toDate&synAccessSource=h5",
        token,
      )
      WxyktPayloadParser.parseTurnoverStats(statsJson, fromDate, toDate)
    }.getOrNull()

  suspend fun fetchPayCodeBatch(token: String): Result<PayCodeBatch> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val infoJson = authedGet("$normalizedBase/berserker-app/ykt/tsm/codebarPayinfo?synAccessSource=h5", token)
      val infoEnv = json.decodeFromString<PayInfoEnvelopeDto>(infoJson)
      val payInfo = infoEnv.data.firstOrNull() ?: throw IOException("未查询到校园卡付款账户")

      val batchUrl = "$normalizedBase/berserker-app/ykt/tsm/batchGetBarCodeGet".toHttpUrl()
        .newBuilder()
        .addQueryParameter("account", payInfo.account)
        .addQueryParameter("payacc", payInfo.payacc.ifBlank { "###" })
        .addQueryParameter("paytype", payInfo.paytype.ifBlank { "1" })
        .addQueryParameter("synAccessSource", "h5")
        .build()

      val batchJson = authedGet(batchUrl.toString(), token)
      val batch = WxyktPayloadParser.parsePayCodeBatch(batchJson, clockMs())
      vault?.putString(VaultKeys.WXYKT_PAYCODE_BATCH, json.encodeToString(batch))
      batch
    }
  }

  suspend fun loadCachedPayCodeBatch(): PayCodeBatch? {
    val raw = vault?.getString(VaultKeys.WXYKT_PAYCODE_BATCH) ?: return null
    return runSuspendCatching { json.decodeFromString<PayCodeBatch>(raw) }.getOrNull()
  }

  suspend fun fetchAuthCodeBatch(token: String): Result<PayCodeBatch> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val account = runSuspendCatching {
        val cardsJson = authedGet("$normalizedBase/berserker-app/ykt/tsm/getCampusCards?synAccessSource=h5", token)
        WxyktPayloadParser.parseWalletSnapshot(cardsJson, clockMs()).accountId
      }.getOrNull().orEmpty().ifBlank {
        val infoJson = authedGet("$normalizedBase/berserker-app/ykt/tsm/codebarPayinfo?synAccessSource=h5", token)
        json.decodeFromString<PayInfoEnvelopeDto>(infoJson).data.firstOrNull()?.account.orEmpty()
      }
      if (account.isBlank()) throw IOException("未查询到校园卡身份账户")

      val batchUrl = "$normalizedBase/berserker-app/ykt/tsm/batchGetBarCodeGet".toHttpUrl()
        .newBuilder()
        .addQueryParameter("account", account)
        .addQueryParameter("payacc", "###")
        .addQueryParameter("paytype", "1")
        .addQueryParameter("codeType", "authCode")
        .addQueryParameter("synAccessSource", "h5")
        .build()

      val batchJson = authedGet(batchUrl.toString(), token)
      val batch = WxyktPayloadParser.parsePayCodeBatch(batchJson, clockMs())
      vault?.putString(VaultKeys.WXYKT_AUTHCODE_BATCH, json.encodeToString(batch))
      batch
    }
  }

  suspend fun loadCachedAuthCodeBatch(): PayCodeBatch? {
    val raw = vault?.getString(VaultKeys.WXYKT_AUTHCODE_BATCH) ?: return null
    return runSuspendCatching { json.decodeFromString<PayCodeBatch>(raw) }.getOrNull()
  }

  fun buildPortalWebUrl(routePath: String, token: String): String {
    val cleanPath = if (routePath.startsWith("/")) routePath else "/$routePath"
    val cleanToken = WxyktClient.stripBearerPrefix(token)
    val encodedToken = java.net.URLEncoder.encode(cleanToken, "UTF-8")
    if (cleanPath.contains("#")) {
      val beforeHash = cleanPath.substringBefore("#")
      val fragment = cleanPath.substringAfter("#")
      val sep = if (fragment.contains("?")) "&" else "?"
      return "$normalizedBase$beforeHash#$fragment${sep}loginFrom=h5&synAccessSource=h5&synjones-auth=$encodedToken"
    }
    val base = normalizedBase.toHttpUrlOrNull()
    val resolved = base?.resolve(cleanPath)
    if (resolved != null) {
      return resolved.newBuilder()
        .addQueryParameter("loginFrom", "h5")
        .addQueryParameter("synAccessSource", "h5")
        .addQueryParameter("synjones-auth", cleanToken)
        .build()
        .toString()
    }
    val sep = if (cleanPath.contains("?")) "&" else "?"
    return "$normalizedBase$cleanPath${sep}loginFrom=h5&synAccessSource=h5&synjones-auth=$encodedToken"
  }

  suspend fun authedGet(url: String, token: String): String {
    val req = Request.Builder()
      .url(url)
      .header("synjones-auth", "bearer $token")
      .get()
      .build()
    return httpClient.newCall(req).awaitResponse().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (resp.code == 401) throw WxyktSessionExpiredException()
      if (!resp.isSuccessful) throw IOException("一卡通接口请求失败 (HTTP ${resp.code})")
      body
    }
  }

  fun extractErrorMessage(raw: String): String? = runCatching {
    val obj = json.parseToJsonElement(raw).jsonObject
    obj["error_description"]?.jsonPrimitive?.content
      ?: obj["msg"]?.jsonPrimitive?.content
      ?: obj["message"]?.jsonPrimitive?.content
  }.getOrNull()

  @Serializable
  private data class OAuthTokenDto(
    val access_token: String = "",
    val expires_in: Long = 6047999L,
    val name: String = "",
  )

  @Serializable
  private data class PayInfoEnvelopeDto(
    val data: List<PayInfoItemDto> = emptyList(),
  )

  @Serializable
  private data class PayInfoItemDto(
    val account: String = "",
    val payacc: String = "###",
    val paytype: String = "1",
  )

  private companion object {
    const val H5_CLIENT_BASIC_AUTH =
      "Basic bW9iaWxlX3NlcnZpY2VfcGxhdGZvcm06bW9iaWxlX3NlcnZpY2VfcGxhdGZvcm1fc2VjcmV0"
  }
}
