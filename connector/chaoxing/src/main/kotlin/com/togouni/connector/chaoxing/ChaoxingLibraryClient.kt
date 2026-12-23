package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingLibraryRoom
import com.togouni.core.model.ChaoxingLibrarySeat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

data class ChaoxingLibraryTimeSlot(
  val startTime: String,
  val endTime: String,
  val startMinutes: Int,
  val endMinutes: Int,
  val freeSeats: Int,
  val isPast: Boolean,
  val isPaused: Boolean,
) {
  val isUnavailable: Boolean
    get() = isPast || isPaused || freeSeats <= 0
}

data class ChaoxingLibraryRoomDetail(
  val roomId: String,
  val dayIso: String,
  val capacity: Int,
  val timeUnitMinutes: Int,
  val openStartTime: String,
  val openEndTime: String,
  val slots: List<ChaoxingLibraryTimeSlot>,
  val seatNums: List<String>,
  val disabledSeatNums: Set<String>,
  val bookedIntervalsBySeat: Map<String, List<Pair<Int, Int>>>,
  val pauseTimeSummary: String = "",
) {
  /** Computes real-time seat availability for a chosen continuous [startMin, endMin) range. */
  fun seatsForRange(startMin: Int, endMin: Int, extraOccupied: Set<String> = emptySet()): List<ChaoxingLibrarySeat> {
    return seatNums.map { seatNum ->
      val isDisabled = seatNum in disabledSeatNums
      val isOccupied = isDisabled || seatNum in extraOccupied ||
        bookedIntervalsBySeat[seatNum].orEmpty().any { (s, e) -> s < endMin && e > startMin }
      ChaoxingLibrarySeat(
        seatId = seatNum,
        seatNum = seatNum,
        roomId = roomId,
        statusCode = if (isDisabled) 2 else if (isOccupied) 1 else 0,
        isAvailable = !isOccupied,
      )
    }
  }
}

data class ChaoxingReserveSubmitOutcome(
  val success: Boolean,
  val message: String,
  val requiresCaptchaFallback: Boolean = false,
)

/**
 * Compliant, strictly manual Chaoxing library seatengine client for Tiangong University Library.
 * Built-in public defaults: fidEnc=28268795befd8205, seatId=1416, seatIdEnc=6cf15a1ad040fe21 (zero PII).
 * Never schedules automated sniping, background polling, or captcha bypassing.
 */
class ChaoxingLibraryClient(
  private val httpClient: OkHttpClient,
  private val cookieStore: PersistentCookieStore,
  private val vault: SecureVault,
  officeBase: String = ChaoxingDiagnosticClient.DEFAULT_OFFICE_BASE,
  reserveBase: String = if (officeBase == ChaoxingDiagnosticClient.DEFAULT_OFFICE_BASE) {
    ChaoxingDiagnosticClient.DEFAULT_RESERVE_BASE
  } else {
    officeBase
  },
  private val defaultFidEnc: String = DEFAULT_TIANGONG_FID_ENC,
  private val defaultSeatId: String = DEFAULT_TIANGONG_SEAT_ID,
  private val defaultSeatIdEnc: String = DEFAULT_TIANGONG_SEAT_ID_ENC,
) {
  private val officeRoot = officeBase.trimEnd('/')
  private val reserveRoot = reserveBase.trimEnd('/')
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  suspend fun getSavedDeptIdEnc(): String =
    vault.getString(VaultKeys.CHAOXING_LIBRARY_DEPT_ID_ENC).orEmpty().trim().ifBlank { defaultFidEnc }

  /**
   * Saves a library `fidEnc` / `deptIdEnc` extracted either from a pasted Chaoxing seat link
   * (`...?fidEnc=...` or `...?deptIdEnc=...`) or a direct token string.
   */
  suspend fun saveDeptIdEncFromInput(rawInput: String): Result<String> = runSuspendCatching {
    val extracted = extractDeptIdEnc(rawInput)
    require(extracted.isNotBlank()) { "未识别到有效的图书馆 fidEnc/deptIdEnc 参数或选座链接" }
    vault.putString(VaultKeys.CHAOXING_LIBRARY_DEPT_ID_ENC, extracted)
    extracted
  }

  suspend fun clearSavedDeptIdEnc() {
    vault.remove(VaultKeys.CHAOXING_LIBRARY_DEPT_ID_ENC)
  }

  fun buildSeatPortalUrl(deptIdEnc: String): String {
    val enc = deptIdEnc.trim().ifBlank { defaultFidEnc }
    return buildString {
      append("$officeRoot/front/third/apps/seatengine/index?fidEnc=$enc")
      if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
    }
  }

  fun buildRoomSelectUrl(roomId: String, dayIso: String, deptIdEnc: String = defaultFidEnc): String {
    val enc = deptIdEnc.trim().ifBlank { defaultFidEnc }
    return buildString {
      append("$officeRoot/front/third/apps/seatengine/select?id=${roomId.trim()}&day=${dayIso.trim()}&backLevel=2&fidEnc=$enc")
      if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
    }
  }

  suspend fun fetchRooms(deptIdEncOverride: String? = null): Result<List<ChaoxingLibraryRoom>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val enc = deptIdEncOverride?.trim().orEmpty().ifBlank { getSavedDeptIdEnc() }
        val today = todayIso()
        val reserveUrl = buildString {
          append("$reserveRoot/data/apps/seatengine/room/list?cpage=1&pageSize=100&firstLevelName=&secondLevelName=&thirdLevelName=&day=$today")
          if (enc.isNotBlank()) append("&deptIdEnc=$enc")
          if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
        }
        val reserveRooms = runCatching {
          parseRooms(getJsonText(reserveUrl, enc, referer = "$reserveRoot/front/apps/seatengine/index?deptIdEnc=$enc&seatId=$defaultSeatId"))
        }.getOrDefault(emptyList())
        if (reserveRooms.isNotEmpty()) return@runSuspendCatching reserveRooms

        val officeUrl = buildString {
          append("$officeRoot/data/apps/seatengine/room/list?cpage=1&pageSize=100&day=$today")
          if (enc.isNotBlank()) append("&deptIdEnc=$enc")
          if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
        }
        val officeRooms = runCatching { parseRooms(getJsonText(officeUrl, enc)) }.getOrDefault(emptyList())
        if (officeRooms.isNotEmpty()) return@runSuspendCatching officeRooms

        val fallbackUrl = buildString {
          append("$officeRoot/data/apps/seat/room/list?cpage=1&pageSize=30")
          if (enc.isNotBlank()) append("&deptIdEnc=$enc")
        }
        parseRooms(getJsonText(fallbackUrl, enc))
      }
    }

  /** Syncs authenticated Chaoxing session cookies into Android WebView CookieManager for seamless in-app seat selection. */
  suspend fun syncSessionCookiesToWebView() {
    runSuspendCatching {
      ensureSessionLoaded()
      listOf(
        "$officeRoot/",
        "$reserveRoot/",
        "${ChaoxingDiagnosticClient.DEFAULT_I_BASE}/",
        "${ChaoxingDiagnosticClient.DEFAULT_MOBILE_LEARN_BASE}/",
      ).forEach { origin ->
        origin.toHttpUrlOrNull()?.let { cookieStore.syncToWebView(it) }
      }
    }
  }

  /**
   * Fetches authoritative native room schedule, 30-min time slots, disabled seat attributes,
   * pause windows, and real-time per-seat reservation intervals from `POST /data/apps/seatengine/room/info`.
   */
  suspend fun fetchRoomDetail(
    roomId: String,
    dayIso: String = "",
    fallbackCapacity: Int = 0,
  ): Result<ChaoxingLibraryRoomDetail> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val cleanRoomId = roomId.trim()
        require(cleanRoomId.isNotBlank()) { "阅览室编号为空" }
        val effectiveDay = dayIso.trim().ifBlank { todayIso() }
        val enc = getSavedDeptIdEnc()
        val referer = "$reserveRoot/front/apps/seatengine/select?id=$cleanRoomId&day=$effectiveDay&backLevel=1&seatId=$defaultSeatId&fidEnc=$enc"
        val raw = postFormText(
          url = "$reserveRoot/data/apps/seatengine/room/info",
          form = mapOf(
            "id" to cleanRoomId,
            "toDay" to effectiveDay,
            "queryReserve" to "true",
          ),
          referer = referer,
          origin = reserveRoot,
        )
        parseRoomInfoJson(
          roomId = cleanRoomId,
          dayIso = effectiveDay,
          raw = raw,
          fallbackCapacity = fallbackCapacity,
        )
      }
    }

  /** Queries exact occupied seat numbers for a specific [startTime, endTime] window. */
  suspend fun fetchUsedSeatNums(
    roomId: String,
    dayIso: String,
    startTime: String,
    endTime: String,
  ): Result<Set<String>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val cleanRoomId = roomId.trim()
        val enc = getSavedDeptIdEnc()
        val url = buildString {
          append("$reserveRoot/data/apps/seatengine/getusedseatnums?roomId=$cleanRoomId&day=${dayIso.trim()}&startTime=${startTime.trim()}&endTime=${endTime.trim()}")
          if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
        }
        val referer = "$reserveRoot/front/apps/seatengine/select?id=$cleanRoomId&day=${dayIso.trim()}&backLevel=1&seatId=$defaultSeatId&fidEnc=$enc"
        parseUsedSeatNums(getJsonText(url, enc, referer = referer, xhr = true))
      }
    }

  suspend fun fetchSeatGrid(
    roomId: String,
    dayIso: String = "",
    startTime: String = "",
    endTime: String = "",
  ): Result<List<ChaoxingLibrarySeat>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val cleanRoomId = roomId.trim()
        require(cleanRoomId.isNotBlank()) { "阅览室编号为空" }
        val enc = getSavedDeptIdEnc()
        val effectiveDay = dayIso.trim().ifBlank { todayIso() }

        // 1. Primary native seatengine source: POST /data/apps/seatengine/room/info
        val roomDetail = runCatching { fetchRoomDetail(cleanRoomId, effectiveDay).getOrNull() }.getOrNull()
        if (roomDetail != null && roomDetail.seatNums.isNotEmpty()) {
          val qStart = parseClockMinutes(startTime)
          val qEnd = parseClockMinutes(endTime)
          val extraUsed = if (startTime.isNotBlank() && endTime.isNotBlank()) {
            runCatching { fetchUsedSeatNums(cleanRoomId, effectiveDay, startTime, endTime).getOrDefault(emptySet()) }
              .getOrDefault(emptySet())
          } else {
            emptySet()
          }
          val sMin = qStart ?: roomDetail.slots.firstOrNull { !it.isPast }?.startMinutes ?: (8 * 60)
          val eMin = qEnd ?: (sMin + roomDetail.timeUnitMinutes)
          return@runSuspendCatching roomDetail.seatsForRange(sMin, eMin, extraUsed)
        }

        // 2. Fallback: embedded select HTML or standalone seatgrid JSON
        val selectUrl = buildRoomSelectUrl(cleanRoomId, effectiveDay, enc)
        var seats = runCatching { parseSeatsFromSelectHtml(cleanRoomId, getHtmlText(selectUrl, enc)) }
          .getOrDefault(emptyList())

        if (seats.isEmpty()) {
          val engineUrl = buildString {
            append("$officeRoot/data/apps/seatengine/seatgrid/roomid?roomId=$cleanRoomId")
            if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
          }
          seats = runCatching { parseSeatGrid(cleanRoomId, getJsonText(engineUrl, enc)) }.getOrDefault(emptyList())
        }
        if (seats.isEmpty()) {
          val legacyUrl = "$officeRoot/data/apps/seat/seatgrid/roomid?roomId=$cleanRoomId"
          seats = runCatching { parseSeatGrid(cleanRoomId, getJsonText(legacyUrl, enc)) }.getOrDefault(emptyList())
        }

        if (seats.isNotEmpty()) {
          val usedUrl = buildString {
            append("$officeRoot/data/apps/seatengine/getusedtimes?roomId=$cleanRoomId&day=$effectiveDay")
            if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
          }
          val usedBySeat = runCatching { parseUsedSeatTimes(getJsonText(usedUrl, enc, referer = selectUrl)) }
            .getOrDefault(emptyMap())
          if (usedBySeat.isNotEmpty()) {
            seats = applyUsedTimeConflicts(seats, usedBySeat, startTime.trim(), endTime.trim())
          }
        }
        seats
      }
    }

  suspend fun fetchMyReservations(): Result<List<ChaoxingLibraryReservation>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val enc = getSavedDeptIdEnc()
        val reserveReferer = "$reserveRoot/front/apps/seatengine/index?deptIdEnc=$enc&seatId=$defaultSeatId"
        val candidates = listOf(
          buildString {
            append("$reserveRoot/data/apps/seatengine/reservelist?cpage=1&pageSize=20&type=-1&showQrCode=1")
            if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
            if (defaultSeatIdEnc.isNotBlank()) append("&seatIdEnc=$defaultSeatIdEnc")
          },
          buildString {
            append("$officeRoot/data/apps/seatengine/reservelist?cpage=1&pageSize=20&type=-1&showQrCode=1")
            if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
            if (defaultSeatIdEnc.isNotBlank()) append("&seatIdEnc=$defaultSeatIdEnc")
          },
          buildString {
            append("$officeRoot/data/apps/seatengine/reservelist?cpage=1&pageSize=20&type=2")
            if (enc.isNotBlank()) append("&deptIdEnc=$enc")
            if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
          },
          "$officeRoot/data/apps/seat/reservelist?indexId=0&pageSize=20&type=-1",
        )
        for (url in candidates) {
          val parsed = runCatching {
            parseReservations(getJsonText(url, enc, referer = reserveReferer, xhr = true))
          }.getOrNull()
          if (!parsed.isNullOrEmpty()) return@runSuspendCatching parsed
        }
        emptyList()
      }
    }

  /**
   * Single manual user-triggered reservation submission following the official H5 session sequence.
   * Never bypasses captcha: if Chaoxing triggers slider/risk verification, returns
   * `requiresCaptchaFallback = true` so the UI opens the official cookie-synced verification page.
   */
  suspend fun submitReservation(
    roomId: String,
    dayIso: String,
    startTime: String,
    endTime: String,
    seatNum: String,
  ): Result<ChaoxingReserveSubmitOutcome> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val cleanRoomId = roomId.trim()
        val cleanDay = dayIso.trim().ifBlank { todayIso() }
        val cleanStart = startTime.trim()
        val cleanEnd = endTime.trim()
        val cleanSeat = seatNum.trim()
        require(cleanRoomId.isNotBlank() && cleanStart.isNotBlank() && cleanEnd.isNotBlank() && cleanSeat.isNotBlank()) {
          "预约参数不完整"
        }
        val enc = getSavedDeptIdEnc()
        val baseReferer = "$reserveRoot/front/apps/seatengine/select?id=$cleanRoomId&day=$cleanDay&backLevel=1&seatId=$defaultSeatId&fidEnc=$enc"

        // Follow official H5 mounted sequence on the same OkHttpClient session
        runCatching {
          postFormText(
            url = "$reserveRoot/data/apps/seat/captcha/type",
            form = mapOf("appType" to "2", "appId" to defaultSeatId),
            referer = baseReferer,
            origin = reserveRoot,
          )
        }
        runCatching {
          postFormText(
            url = "$officeRoot/data/apps/seat/risk/check/config",
            form = mapOf("appType" to "2", "appId" to defaultSeatId),
            referer = baseReferer,
            origin = officeRoot,
          )
        }

        var lastOutcome = ChaoxingReserveSubmitOutcome(
          success = false,
          message = "需在官方选座页完成安全验证",
          requiresCaptchaFallback = true,
        )
        repeat(2) { attempt ->
          val saltPair = fetchSubmitSalt(cleanRoomId, cleanDay, enc)
          if (saltPair == null) {
            return@runSuspendCatching ChaoxingReserveSubmitOutcome(
              success = false,
              message = "未获取到页面安全校验参数，已为你准备官方选座页",
              requiresCaptchaFallback = true,
            )
          }
          val (salt, saltPageUrl) = saltPair
          val params = linkedMapOf(
            "roomId" to cleanRoomId,
            "day" to cleanDay,
            "startTime" to cleanStart,
            "endTime" to cleanEnd,
            "seatNum" to cleanSeat,
            "captcha" to "",
            "wyToken" to "",
            "wfwEngineEnc" to "",
          )
          val sig = computeSubmitEnc(params, salt)
          val submitForm = LinkedHashMap(params).apply { put("enc", sig) }
          val respRaw = postFormText(
            url = "$reserveRoot/data/apps/seatengine/submit",
            form = submitForm,
            referer = saltPageUrl,
            origin = reserveRoot,
          )
          val root = parseJsonObject(respRaw)
          val ok = root?.get("success")?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: false
          val code = root?.int("code")
          val msg = root?.str("msg", "message").orEmpty()
          if (ok) {
            return@runSuspendCatching ChaoxingReserveSubmitOutcome(
              success = true,
              message = msg.ifBlank { "已成功预约 ${cleanSeat}号座（$cleanStart-$cleanEnd）" },
            )
          }
          val isStaleSalt = code == 303 || msg.contains("停留过久") || msg.contains("超时")
          if (isStaleSalt && attempt == 0) {
            return@repeat
          }
          val needsCaptcha = msg.contains("验证") || msg.contains("滑块") || msg.contains("风控") ||
            msg.contains("captcha", ignoreCase = true) || msg.contains("参数") || msg.isBlank()
          lastOutcome = ChaoxingReserveSubmitOutcome(
            success = false,
            message = msg.ifBlank { "预约提交未通过，请前往官方选座页完成验证" },
            requiresCaptchaFallback = needsCaptcha,
          )
          return@runSuspendCatching lastOutcome
        }
        lastOutcome
      }
    }

  /** Single manual user-triggered cancellation of an active reservation. */
  suspend fun cancelReservation(reservationId: String): Result<String> =
    performReservationAction(reservationId, "cancel")

  /**
   * Single manual user-triggered state action on an active reservation:
   * `cancel` (取消), `leave` (暂离), `signlongout` / `signback` (退座).
   */
  suspend fun performReservationAction(reservationId: String, action: String): Result<String> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        val id = reservationId.trim()
        val cleanAction = action.trim().lowercase(Locale.US)
        require(id.isNotBlank()) { "预约单号为空" }
        require(cleanAction in setOf("cancel", "leave", "signback", "signlongback", "signlongout")) {
          "不支持的预约操作：$cleanAction"
        }
        val enc = getSavedDeptIdEnc()
        val reserveReferer = "$reserveRoot/front/apps/seatengine/index?deptIdEnc=$enc&seatId=$defaultSeatId"
        val candidates = listOf(
          buildString {
            append("$reserveRoot/data/apps/seatengine/$cleanAction?id=$id")
            if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
          },
          buildString {
            append("$officeRoot/data/apps/seatengine/$cleanAction?id=$id")
            if (defaultSeatId.isNotBlank()) append("&seatId=$defaultSeatId")
          },
          "$reserveRoot/data/apps/seat/$cleanAction?id=$id",
        )
        var lastErrorMsg = ""
        for (url in candidates) {
          val body = runCatching { getJsonText(url, enc, referer = reserveReferer, xhr = true) }.getOrNull() ?: continue
          val root = parseJsonObject(body) ?: continue
          val ok = root["success"]?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: false
          val msg = root.str("msg", "message", "data")
          if (ok) {
            return@runSuspendCatching msg.ifBlank { defaultActionSuccessLabel(cleanAction) }
          }
          if (msg.isNotBlank()) lastErrorMsg = msg
        }
        throw IllegalStateException(lastErrorMsg.ifBlank { "${defaultActionLabel(cleanAction)}失败，请稍后重试" })
      }
    }

  private suspend fun fetchSubmitSalt(roomId: String, dayIso: String, fidEnc: String): Pair<String, String>? {
    val ts = System.currentTimeMillis()
    val candidates = listOf(
      "$reserveRoot/front/apps/seatengine/select?id=$roomId&day=$dayIso&backLevel=1&seatId=$defaultSeatId&fidEnc=$fidEnc&wfwEngineEnc=&_t=$ts",
      "$officeRoot/front/third/apps/seatengine/select?id=$roomId&day=$dayIso&backLevel=2&seatId=$defaultSeatId&fidEnc=$fidEnc&_t=$ts",
    )
    for (url in candidates) {
      val html = runCatching { getHtmlText(url, fidEnc) }.getOrNull().orEmpty()
      val salt = extractSubmitEncSalt(html)
      if (salt.isNotBlank()) return salt to url
    }
    return null
  }

  internal fun extractSubmitEncSalt(html: String): String {
    if (html.isBlank()) return ""
    SUBMIT_ENC_REGEX_1.find(html)?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    SUBMIT_ENC_REGEX_2.find(html)?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    return ""
  }

  internal fun computeSubmitEnc(params: Map<String, String>, salt: String): String {
    val sb = StringBuilder()
    params.toSortedMap().forEach { (k, v) -> sb.append("[$k=$v]") }
    sb.append("[$salt]")
    return md5Hex(sb.toString())
  }

  private fun md5Hex(input: String): String {
    val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  private fun defaultActionLabel(action: String): String = when (action) {
    "cancel" -> "取消预约"
    "leave" -> "暂离"
    "signback", "signlongback", "signlongout" -> "退座"
    else -> "预约操作"
  }

  private fun defaultActionSuccessLabel(action: String): String = when (action) {
    "cancel" -> "已取消该座位预约"
    "leave" -> "已登记暂离"
    "signback", "signlongback", "signlongout" -> "已成功退座"
    else -> "操作成功"
  }

  private suspend fun getJsonText(
    url: String,
    fidEnc: String = defaultFidEnc,
    referer: String = buildSeatPortalUrl(fidEnc),
    xhr: Boolean = false,
  ): String = getText(
    url = url,
    referer = referer,
    accept = if (xhr) "application/json, text/javascript, */*; q=0.01" else "application/json, text/plain, */*",
    xhr = xhr,
  )

  private suspend fun getHtmlText(url: String, fidEnc: String = defaultFidEnc): String =
    getText(url = url, referer = buildSeatPortalUrl(fidEnc), accept = "text/html, application/xhtml+xml, */*", xhr = false)

  private suspend fun getText(url: String, referer: String, accept: String, xhr: Boolean): String {
    val builder = Request.Builder()
      .url(url)
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", referer)
      .header("Accept", accept)
      .header("Accept-Language", "zh-CN,zh;q=0.9")
      .get()
    if (xhr) builder.header("X-Requested-With", "XMLHttpRequest")
    httpClient.newCall(builder.build()).awaitResponse().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (resp.code == 401 || resp.code == 403 || body.contains("fanyalogin", ignoreCase = true)) {
        throw ChaoxingSessionExpiredException()
      }
      if (!resp.isSuccessful) {
        throw IllegalStateException("图书馆选座服务返回 HTTP ${resp.code}")
      }
      return body
    }
  }

  private suspend fun postFormText(
    url: String,
    form: Map<String, String>,
    referer: String,
    origin: String,
  ): String {
    val bodyBuilder = FormBody.Builder()
    form.forEach { (k, v) -> bodyBuilder.add(k, v) }
    val req = Request.Builder()
      .url(url)
      .header("User-Agent", DEFAULT_USER_AGENT)
      .header("Referer", referer)
      .header("Origin", origin)
      .header("X-Requested-With", "XMLHttpRequest")
      .header("Accept", "application/json, text/javascript, */*; q=0.01")
      .header("Accept-Language", "zh-CN,zh;q=0.9")
      .post(bodyBuilder.build())
      .build()
    httpClient.newCall(req).awaitResponse().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (resp.code == 401 || resp.code == 403 || body.contains("fanyalogin", ignoreCase = true)) {
        throw ChaoxingSessionExpiredException()
      }
      if (!resp.isSuccessful) {
        throw IllegalStateException("图书馆选座服务返回 HTTP ${resp.code}")
      }
      return body
    }
  }

  private suspend fun ensureSessionLoaded() {
    if (!cookieStore.hasCookie("UID") && !cookieStore.hasCookie("_uid") && !cookieStore.hasCookie("vc3")) {
      cookieStore.loadFromVault(vault, VaultKeys.CHAOXING_COOKIE_STORE)
    }
    if (!cookieStore.hasCookie("UID") && !cookieStore.hasCookie("_uid") && !cookieStore.hasCookie("vc3")) {
      throw ChaoxingSessionExpiredException()
    }
  }

  internal fun parseRooms(raw: String, targetDate: LocalDate = LocalDate.now(SHANGHAI_ZONE)): List<ChaoxingLibraryRoom> {
    val root = parseJsonObject(raw) ?: return emptyList()
    val dataObj = root["data"] as? JsonObject
    val arr = (dataObj?.get("seatRoomList") as? JsonArray)
      ?: (dataObj?.get("list") as? JsonArray)
      ?: (root["data"] as? JsonArray)
      ?: return emptyList()
    val dowPrefix = weekdayPrefix(targetDate)
    return arr.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val roomId = obj.str("id", "roomId")
      val second = obj.str("secondLevelName", "roomName", "name")
      val third = obj.str("thirdLevelName")
      val roomName = listOf(second, third).filter { it.isNotBlank() }.joinToString(" · ")
      if (roomId.isBlank() || roomName.isBlank()) return@mapNotNull null
      val specialTime = obj["seatEngineSpecialTime"] as? JsonObject
      val openRange = resolveWeekdayOpenTime(specialTime, obj, dowPrefix)
      ChaoxingLibraryRoom(
        roomId = roomId,
        campusName = obj.str("firstLevelName", "deptName", "campusName"),
        roomName = roomName,
        capacity = obj.int("capacity", "seatNum", "totalCount") ?: 0,
        availableCount = obj.int("availableCount", "freeCount", "usableCount"),
        openTimeText = openRange,
        deptId = obj.str("deptId"),
      )
    }
  }

  internal fun parseRoomInfoJson(
    roomId: String,
    dayIso: String,
    raw: String,
    fallbackCapacity: Int = 0,
  ): ChaoxingLibraryRoomDetail {
    val root = parseJsonObject(raw) ?: throw IllegalStateException("阅览室详情数据格式异常")
    val ok = root["success"]?.let { (it as? JsonPrimitive)?.booleanOrNull }
    if (ok == false) {
      throw IllegalStateException(root.str("msg", "message").ifBlank { "暂无法获取该阅览室实时座位" })
    }
    val data = (root["data"] as? JsonObject) ?: root
    val seatRoom = data["seatRoom"] as? JsonObject
    val seatConfig = data["seatConfig"] as? JsonObject
    val targetDate = runCatching { LocalDate.parse(dayIso) }.getOrElse { LocalDate.now(SHANGHAI_ZONE) }
    val dowPrefix = weekdayPrefix(targetDate)

    val capacity = seatRoom?.int("capacity", "seatNum", "totalCount")
      ?: data.int("capacity")
      ?: fallbackCapacity
    val timeUnit = (seatConfig?.int("timeUnit", "minTimeUnit") ?: 30).coerceIn(15, 120)
    val allowReserveNow = seatConfig?.int("allowReserveNow") ?: 1

    val specialTime = (seatRoom?.get("seatEngineSpecialTime") as? JsonObject)
      ?: (data["seatEngineSpecialTime"] as? JsonObject)
    val commonTime = seatConfig?.get("commonTimeConfig") as? JsonObject
    val openPair = resolveOpenStartEndMinutes(specialTime, commonTime, seatRoom, dowPrefix)
    val openStartMin = openPair.first
    val openEndMin = openPair.second

    val serverNowMs = data.long("serverNow") ?: root.long("serverNow") ?: System.currentTimeMillis()
    val serverNowZdt = Instant.ofEpochMilli(serverNowMs).atZone(SHANGHAI_ZONE)
    val isToday = targetDate == serverNowZdt.toLocalDate()
    val isPastDate = targetDate.isBefore(serverNowZdt.toLocalDate())
    val nowMinutes = serverNowZdt.hour * 60 + serverNowZdt.minute

    // Parse disabled seats (seatAttributes where isReserve == 0)
    val disabledSeats = LinkedHashSet<String>()
    val sampleSeatKeys = LinkedHashSet<String>()
    (data["seatAttributes"] as? JsonArray)?.forEach { el ->
      val obj = el as? JsonObject ?: return@forEach
      val num = obj.str("seatNum", "seatNo", "num")
      if (num.isNotBlank()) {
        sampleSeatKeys += num
        if (obj.int("isReserve") == 0) disabledSeats += num
      }
    }

    // Parse groupedReservesMap: { "001": [ { startTime: epochMs|"08:00", endTime: epochMs|"12:00" } ] }
    val bookedBySeat = LinkedHashMap<String, MutableList<Pair<Int, Int>>>()
    (data["groupedReservesMap"] as? JsonObject)?.forEach { (seatKey, valueEl) ->
      val cleanKey = seatKey.trim()
      if (cleanKey.isBlank()) return@forEach
      sampleSeatKeys += cleanKey
      val arr = valueEl as? JsonArray ?: return@forEach
      val list = bookedBySeat.getOrPut(cleanKey) { mutableListOf() }
      arr.forEach { item ->
        val obj = item as? JsonObject ?: return@forEach
        val sMin = parseTimeFieldToMinutes(obj["startTime"] ?: obj["beginTime"])
        val eMin = parseTimeFieldToMinutes(obj["endTime"])
        if (sMin != null && eMin != null && eMin > sMin) {
          list += sMin to eMin
        }
      }
    }

    // Build canonical seat numbers (respect server padding width such as "001" vs "1")
    val padWidth = sampleSeatKeys.firstOrNull { it.all(Char::isDigit) }?.length ?: if (capacity >= 100) 3 else 2
    val seatSet = LinkedHashSet<String>()
    if (capacity > 0) {
      for (i in 1..capacity) {
        seatSet += i.toString().padStart(padWidth, '0')
      }
    }
    sampleSeatKeys.forEach { seatSet += it }
    val seatNums = seatSet.toList()
    val effectiveCapacity = seatNums.size

    // Parse pause intervals (<dow>PauseTimes / pauseTimes across specialTime, commonTime, seatRoom, seatConfig, data)
    val pauseIntervals = parsePauseIntervals(
      specialTime = specialTime,
      commonTime = commonTime,
      seatRoom = seatRoom,
      seatConfig = seatConfig,
      data = data,
      targetDate = targetDate,
      dayIso = dayIso,
    )
    val pauseSummary = pauseIntervals.joinToString(" / ") { (s, e) -> "${formatMinutes(s)}-${formatMinutes(e)}" }

    // Slice into timeUnit (default 30 min) slots
    val slots = mutableListOf<ChaoxingLibraryTimeSlot>()
    var cursor = openStartMin
    while (cursor + timeUnit <= openEndMin) {
      val slotEnd = cursor + timeUnit
      val isPast = isPastDate || (isToday && if (allowReserveNow <= 1) slotEnd <= nowMinutes else cursor < nowMinutes)
      val isPaused = pauseIntervals.any { (ps, pe) -> ps < slotEnd && pe > cursor }
      var busyCount = 0
      for (seat in seatNums) {
        if (seat in disabledSeats || bookedBySeat[seat].orEmpty().any { (bs, be) -> bs < slotEnd && be > cursor }) {
          busyCount++
        }
      }
      val freeSeats = (effectiveCapacity - busyCount).coerceAtLeast(0)
      slots += ChaoxingLibraryTimeSlot(
        startTime = formatMinutes(cursor),
        endTime = formatMinutes(slotEnd),
        startMinutes = cursor,
        endMinutes = slotEnd,
        freeSeats = if (isPaused) 0 else freeSeats,
        isPast = isPast,
        isPaused = isPaused,
      )
      cursor = slotEnd
    }

    return ChaoxingLibraryRoomDetail(
      roomId = roomId,
      dayIso = dayIso,
      capacity = effectiveCapacity,
      timeUnitMinutes = timeUnit,
      openStartTime = formatMinutes(openStartMin),
      openEndTime = formatMinutes(openEndMin),
      slots = slots,
      seatNums = seatNums,
      disabledSeatNums = disabledSeats,
      bookedIntervalsBySeat = bookedBySeat,
      pauseTimeSummary = pauseSummary,
    )
  }

  internal fun parseUsedSeatNums(raw: String): Set<String> {
    val out = LinkedHashSet<String>()
    val root = parseJsonObject(raw)
    if (root != null) {
      val dataEl = root["data"]
      val arr = when (dataEl) {
        is JsonArray -> dataEl
        is JsonObject -> (dataEl["seatNums"] as? JsonArray)
          ?: (dataEl["seatDatas"] as? JsonArray)
          ?: (dataEl["list"] as? JsonArray)
        else -> null
      }
      arr?.forEach { el ->
        when (el) {
          is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf(String::isNotBlank)?.let { out += it }
          is JsonObject -> el.str("seatNum", "seatNo", "num").takeIf(String::isNotBlank)?.let { out += it }
          else -> Unit
        }
      }
    }
    if (out.isEmpty()) {
      USED_SEAT_NUM_REGEX.findAll(raw).forEach { m ->
        m.groupValues.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)?.let { out += it }
      }
    }
    return out
  }

  internal fun parseSeatsFromSelectHtml(roomId: String, html: String): List<ChaoxingLibrarySeat> {
    if (html.isBlank()) return emptyList()
    SEAT_DATAS_JSON_PARSE_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { escaped ->
      val unescaped = escaped
        .replace("\\\"", "\"")
        .replace("\\'", "'")
        .replace("\\\\", "\\")
      val parsed = parseSeatArrayText(roomId, unescaped)
      if (parsed.isNotEmpty()) return parsed
    }
    for (regex in listOf(SEAT_DATAS_VAR_REGEX, SEAT_DATAS_PROP_REGEX)) {
      val match = regex.find(html) ?: continue
      val arraySlice = extractBalancedJsonArray(html, match.range.last)
      if (arraySlice.isNotBlank()) {
        val parsed = parseSeatArrayText(roomId, arraySlice)
        if (parsed.isNotEmpty()) return parsed
      }
    }
    val domSeats = LinkedHashMap<String, ChaoxingLibrarySeat>()
    DOM_SEAT_ATTR_REGEX.findAll(html).forEach { m ->
      val num = m.groupValues.getOrNull(1)?.trim().orEmpty()
      if (num.isNotBlank()) {
        domSeats.putIfAbsent(
          num,
          ChaoxingLibrarySeat(seatId = num, seatNum = num, roomId = roomId, statusCode = 0, isAvailable = true),
        )
      }
    }
    return domSeats.values.toList()
  }

  internal fun parseSeatGrid(roomId: String, raw: String): List<ChaoxingLibrarySeat> {
    val root = parseJsonObject(raw) ?: return emptyList()
    val dataObj = root["data"] as? JsonObject
    val arr = (dataObj?.get("seatDatas") as? JsonArray)
      ?: (dataObj?.get("seats") as? JsonArray)
      ?: (dataObj?.get("list") as? JsonArray)
      ?: (root["data"] as? JsonArray)
      ?: return emptyList()
    return parseSeatJsonArray(roomId, arr)
  }

  private fun parseSeatArrayText(roomId: String, rawArray: String): List<ChaoxingLibrarySeat> {
    val arr = runCatching { json.parseToJsonElement(rawArray) as? JsonArray }.getOrNull() ?: return emptyList()
    return parseSeatJsonArray(roomId, arr)
  }

  private fun parseSeatJsonArray(roomId: String, arr: JsonArray): List<ChaoxingLibrarySeat> {
    return arr.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val seatId = obj.str("id", "seatId")
      val seatNum = obj.str("seatNum", "seatNo", "num", "name", "code")
      if (seatId.isBlank() && seatNum.isBlank()) return@mapNotNull null
      val status = obj.int("status", "seatStatus", "state") ?: 0
      val typeVal = obj.int("type")
      if (seatNum.isBlank() && typeVal != null && typeVal != 0 && typeVal != 1) return@mapNotNull null
      ChaoxingLibrarySeat(
        seatId = seatId.ifBlank { seatNum },
        seatNum = seatNum.ifBlank { seatId },
        roomId = roomId,
        statusCode = status,
        isAvailable = status == 0,
      )
    }
  }

  internal fun parseUsedSeatTimes(raw: String): Map<String, List<Pair<Int, Int>>> {
    val root = parseJsonObject(raw) ?: return emptyMap()
    val dataEl = root["data"] ?: return emptyMap()
    val arr = when (dataEl) {
      is JsonArray -> dataEl
      is JsonObject -> (dataEl["seatDatas"] as? JsonArray)
        ?: (dataEl["usedTimes"] as? JsonArray)
        ?: (dataEl["list"] as? JsonArray)
        ?: return emptyMap()
      else -> return emptyMap()
    }
    val out = LinkedHashMap<String, MutableList<Pair<Int, Int>>>()
    for (el in arr) {
      val obj = el as? JsonObject ?: continue
      val seatNum = obj.str("seatNum", "seatNo", "num", "seatId")
      if (seatNum.isBlank()) continue
      val startMin = parseTimeFieldToMinutes(obj["startTime"] ?: obj["beginTime"])
      val endMin = parseTimeFieldToMinutes(obj["endTime"])
      val list = out.getOrPut(seatNum) { mutableListOf() }
      if (startMin != null && endMin != null && endMin > startMin) {
        list += startMin to endMin
      } else {
        list += 0 to (24 * 60)
      }
    }
    return out
  }

  internal fun applyUsedTimeConflicts(
    seats: List<ChaoxingLibrarySeat>,
    usedBySeat: Map<String, List<Pair<Int, Int>>>,
    startTime: String,
    endTime: String,
  ): List<ChaoxingLibrarySeat> {
    val qStart = parseClockMinutes(startTime)
    val qEnd = parseClockMinutes(endTime)
    return seats.map { seat ->
      val ranges = usedBySeat[seat.seatNum] ?: usedBySeat[seat.seatId] ?: return@map seat
      val conflicts = if (qStart != null && qEnd != null && qEnd > qStart) {
        ranges.any { (s, e) -> s < qEnd && e > qStart }
      } else {
        ranges.isNotEmpty()
      }
      if (conflicts && seat.isAvailable) seat.copy(statusCode = 1, isAvailable = false) else seat
    }
  }

  internal fun parseReservations(raw: String, nowEpochMs: Long = System.currentTimeMillis()): List<ChaoxingLibraryReservation> {
    val root = parseJsonObject(raw) ?: return emptyList()
    val dataObj = root["data"] as? JsonObject
    val arr = (dataObj?.get("reserveList") as? JsonArray)
      ?: (dataObj?.get("list") as? JsonArray)
      ?: (dataObj?.get("rows") as? JsonArray)
      ?: (root["data"] as? JsonArray)
      ?: return emptyList()
    return arr.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val id = obj.str("id", "reserveId", "reservationId")
      val first = obj.str("firstLevelName")
      val second = obj.str("secondLevelName", "roomName")
      val third = obj.str("thirdLevelName")
      val roomName = listOf(first, second, third).filter { it.isNotBlank() }.distinct().joinToString(" · ")
      if (id.isBlank() && roomName.isBlank()) return@mapNotNull null
      val statusNum = obj.int("status")
      val statusText = obj.str("statusName", "statusText").ifBlank {
        when (statusNum) {
          0, 9 -> "待签到"
          1 -> "使用中"
          2, 3, 5 -> "暂离"
          4, 8 -> "违约"
          6 -> "已取消"
          7 -> "已结束"
          else -> "已记录"
        }
      }
      val isActive = statusNum in setOf(0, 1, 2, 3, 5, 9) ||
        statusText.contains("待签到") || statusText.contains("待履约") ||
        statusText.contains("使用中") || statusText.contains("暂离") || statusText.contains("预约成功")
      val startMs = obj.long("startTimestamp", "startTimeMs") ?: obj.long("startTime")
      val endMs = obj.long("endTimestamp", "endTimeMs") ?: obj.long("endTime")
      val startClock = obj.str("startTime").takeIf { it.contains(':') }
        ?: startMs?.let { formatEpochClock(it) }.orEmpty()
      val endClock = obj.str("endTime").takeIf { it.contains(':') }
        ?: endMs?.let { formatEpochClock(it) }.orEmpty()
      val dayText = obj.str("day", "reserveDate", "date").ifBlank {
        startMs?.let { Instant.ofEpochMilli(it).atZone(SHANGHAI_ZONE).toLocalDate().toString() }.orEmpty()
      }
      ChaoxingLibraryReservation(
        reservationId = id.ifBlank { "${roomName}_${obj.str("seatNum")}_$nowEpochMs" },
        roomId = obj.str("roomId"),
        roomName = roomName.ifBlank { "图书馆阅览室" },
        seatNum = obj.str("seatNum", "seatName"),
        dayText = dayText,
        timeSlotText = listOf(startClock, endClock).filter { it.isNotBlank() }.joinToString("-"),
        statusText = statusText,
        isActive = isActive,
        startEpochMs = startMs,
        endEpochMs = endMs,
        updatedAtEpochMs = nowEpochMs,
      )
    }
  }

  private fun weekdayPrefix(date: LocalDate): String = when (date.dayOfWeek.value) {
    1 -> "mon"
    2 -> "tue"
    3 -> "wed"
    4 -> "thu"
    5 -> "fri"
    6 -> "sat"
    else -> "sun"
  }

  private fun resolveWeekdayOpenTime(specialTime: JsonObject?, roomObj: JsonObject, dowPrefix: String): String {
    val spStart = specialTime?.str("${dowPrefix}StartTime").orEmpty().takeIf { it.contains(':') }
    val spEnd = specialTime?.str("${dowPrefix}EndTime").orEmpty().takeIf { it.contains(':') }
    if (spStart != null && spEnd != null) return "$spStart-$spEnd"
    return listOf(roomObj.str("startTime", "openTime"), roomObj.str("endTime", "closeTime"))
      .filter { it.contains(':') }
      .joinToString("-")
  }

  private fun resolveOpenStartEndMinutes(
    specialTime: JsonObject?,
    commonTime: JsonObject?,
    seatRoom: JsonObject?,
    dowPrefix: String,
  ): Pair<Int, Int> {
    val startCandidates = listOfNotNull(
      specialTime?.str("${dowPrefix}StartTime"),
      commonTime?.str("${dowPrefix}StartTime", "startTime"),
      seatRoom?.str("startTime", "openTime"),
    )
    val endCandidates = listOfNotNull(
      specialTime?.str("${dowPrefix}EndTime"),
      commonTime?.str("${dowPrefix}EndTime", "endTime"),
      seatRoom?.str("endTime", "closeTime"),
    )
    val startMin = startCandidates.firstNotNullOfOrNull { parseClockMinutes(it) } ?: (7 * 60)
    val endMin = endCandidates.firstNotNullOfOrNull { parseClockMinutes(it) } ?: (22 * 60)
    return if (endMin > startMin) startMin to endMin else (7 * 60) to (22 * 60)
  }

  private fun weekdayAliases(date: LocalDate): List<String> = when (date.dayOfWeek.value) {
    1 -> listOf("mon", "monday")
    2 -> listOf("tue", "tues", "tuesday")
    3 -> listOf("wed", "wednesday")
    4 -> listOf("thu", "thur", "thurs", "thursday")
    5 -> listOf("fri", "friday")
    6 -> listOf("sat", "saturday")
    else -> listOf("sun", "sunday")
  }

  private fun parsePauseIntervals(
    specialTime: JsonObject?,
    commonTime: JsonObject?,
    seatRoom: JsonObject?,
    seatConfig: JsonObject?,
    data: JsonObject,
    targetDate: LocalDate,
    dayIso: String,
  ): List<Pair<Int, Int>> {
    val result = LinkedHashSet<Pair<Int, Int>>()
    val aliases = weekdayAliases(targetDate)
    val weekdayKeys = aliases.flatMap { p ->
      listOf("${p}PauseTimes", "${p}PauseTime", "${p}CloseTimes", "${p}RestTimes")
    }
    val genericKeys = listOf(
      "pauseTimes",
      "pauseTime",
      "pauseTimeList",
      "seatEnginePauseTimes",
      "closeTimes",
      "restTimes",
    )
    val containers = listOfNotNull(
      specialTime,
      commonTime,
      seatRoom,
      seatConfig,
      data,
      seatRoom?.get("pauseTimeConfig") as? JsonObject,
      seatConfig?.get("pauseTimeConfig") as? JsonObject,
      data["pauseTimeConfig"] as? JsonObject,
    )
    for (container in containers) {
      for (key in weekdayKeys) {
        container[key]?.let { extractPauseIntervalsFromElement(it, dayIso, result) }
      }
      for (key in genericKeys) {
        container[key]?.let { extractPauseIntervalsFromElement(it, dayIso, result) }
      }
      val ps = parseTimeFieldToMinutes(container["pauseStartTime"])
      val pe = parseTimeFieldToMinutes(container["pauseEndTime"])
      if (ps != null && pe != null && pe > ps) {
        result += ps to pe
      }
    }
    return result.sortedWith(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
  }

  private fun extractPauseIntervalsFromElement(
    el: kotlinx.serialization.json.JsonElement,
    dayIso: String,
    out: MutableSet<Pair<Int, Int>>,
  ) {
    when (el) {
      is JsonPrimitive -> {
        val raw = el.contentOrNull?.trim().orEmpty()
        if (raw.isBlank() || raw.equals("null", ignoreCase = true)) return
        if ((raw.startsWith("[") && raw.endsWith("]")) || (raw.startsWith("{") && raw.endsWith("}"))) {
          runCatching { json.parseToJsonElement(raw) }.getOrNull()?.let { nested ->
            extractPauseIntervalsFromElement(nested, dayIso, out)
            if (out.isNotEmpty()) return
          }
        }
        PAUSE_RANGE_REGEX.findAll(raw).forEach { m ->
          val s = parseClockMinutes(m.groupValues[1])
          val e = parseClockMinutes(m.groupValues[2])
          if (s != null && e != null && e > s) out += s to e
        }
      }
      is JsonArray -> {
        if (el.size == 2 && el[0] is JsonPrimitive && el[1] is JsonPrimitive) {
          val s = parseTimeFieldToMinutes(el[0])
          val e = parseTimeFieldToMinutes(el[1])
          if (s != null && e != null && e > s) {
            out += s to e
            return
          }
        }
        el.forEach { item -> extractPauseIntervalsFromElement(item, dayIso, out) }
      }
      is JsonObject -> {
        val itemDay = el.str("day", "date", "pauseDate")
        if (itemDay.isNotBlank() && dayIso.isNotBlank() && itemDay != dayIso) return
        val s = parseTimeFieldToMinutes(el["startTime"] ?: el["beginTime"] ?: el["start"] ?: el["pauseStartTime"])
        val e = parseTimeFieldToMinutes(el["endTime"] ?: el["end"] ?: el["pauseEndTime"])
        if (s != null && e != null && e > s) {
          out += s to e
        } else {
          val rangeStr = el.str("time", "timeRange", "range", "pauseTime")
          if (rangeStr.isNotBlank()) {
            PAUSE_RANGE_REGEX.findAll(rangeStr).forEach { m ->
              val rs = parseClockMinutes(m.groupValues[1])
              val re = parseClockMinutes(m.groupValues[2])
              if (rs != null && re != null && re > rs) out += rs to re
            }
          }
        }
      }
    }
  }

  private fun parseTimeFieldToMinutes(el: kotlinx.serialization.json.JsonElement?): Int? {
    val prim = el as? JsonPrimitive ?: return null
    val asStr = prim.contentOrNull?.trim().orEmpty()
    if (asStr.contains(':')) return parseClockMinutes(asStr)
    val epoch = prim.longOrNull ?: asStr.toLongOrNull() ?: return null
    if (epoch > 1_000_000_000_000L) {
      val zdt: ZonedDateTime = Instant.ofEpochMilli(epoch).atZone(SHANGHAI_ZONE)
      return zdt.hour * 60 + zdt.minute
    }
    return null
  }

  private fun formatEpochClock(epochMs: Long): String {
    val zdt = Instant.ofEpochMilli(epochMs).atZone(SHANGHAI_ZONE)
    return "%02d:%02d".format(Locale.US, zdt.hour, zdt.minute)
  }

  private fun formatMinutes(totalMinutes: Int): String =
    "%02d:%02d".format(Locale.US, totalMinutes / 60, totalMinutes % 60)

  private fun extractBalancedJsonArray(text: String, openBracketIdx: Int): String {
    if (openBracketIdx !in text.indices || text[openBracketIdx] != '[') return ""
    var depth = 0
    var inStr = false
    var quoteChar = '"'
    var escaped = false
    val limit = minOf(text.length, openBracketIdx + 180_000)
    for (i in openBracketIdx until limit) {
      val ch = text[i]
      if (inStr) {
        if (escaped) {
          escaped = false
        } else if (ch == '\\') {
          escaped = true
        } else if (ch == quoteChar) {
          inStr = false
        }
      } else {
        when (ch) {
          '"', '\'' -> {
            inStr = true
            quoteChar = ch
          }
          '[' -> depth++
          ']' -> {
            depth--
            if (depth == 0) return text.substring(openBracketIdx, i + 1)
          }
        }
      }
    }
    return ""
  }

  private fun parseClockMinutes(raw: String): Int? {
    val m = CLOCK_HM_REGEX.find(raw.trim()) ?: return null
    val h = m.groupValues[1].toIntOrNull() ?: return null
    val min = m.groupValues[2].toIntOrNull() ?: return null
    return if (h in 0..24 && min in 0..59) h * 60 + min else null
  }

  private fun todayIso(): String = LocalDate.now(SHANGHAI_ZONE).toString()

  private fun parseJsonObject(raw: String): JsonObject? =
    runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

  private fun JsonObject.str(vararg keys: String): String {
    for (k in keys) {
      val v = (this[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
      if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
    }
    return ""
  }

  private fun JsonObject.int(vararg keys: String): Int? {
    for (k in keys) {
      val v = (this[k] as? JsonPrimitive)?.intOrNull
      if (v != null) return v
    }
    return null
  }

  private fun JsonObject.long(vararg keys: String): Long? {
    for (k in keys) {
      val v = (this[k] as? JsonPrimitive)?.longOrNull
      if (v != null) return v
    }
    return null
  }

  companion object {
    const val DEFAULT_TIANGONG_FID_ENC = "28268795befd8205"
    const val DEFAULT_TIANGONG_SEAT_ID = "1416"
    const val DEFAULT_TIANGONG_SEAT_ID_ENC = "6cf15a1ad040fe21"

    private val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    private const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel Build/UP1A.231005.007; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36"

    private val DEPT_ID_ENC_REGEX = Regex("""(?i)(?:deptIdEnc|fidEnc)=([A-Za-z0-9_%-]{6,64})""")
    private val RAW_TOKEN_REGEX = Regex("""^[A-Za-z0-9_-]{8,64}$""")
    private val SEAT_DATAS_JSON_PARSE_REGEX = Regex("""(?is)seatDatas\s*=\s*JSON\.parse\(\s*['"](.+?)['"]\s*\)""")
    private val SEAT_DATAS_VAR_REGEX = Regex("""(?i)(?:var|let|const)?\s*seatDatas\s*=\s*\[""")
    private val SEAT_DATAS_PROP_REGEX = Regex("""(?i)["']seatDatas["']\s*:\s*\[""")
    private val DOM_SEAT_ATTR_REGEX = Regex("""(?i)data-seatnum\s*=\s*["']([A-Za-z0-9_-]{1,12})["']""")
    private val SUBMIT_ENC_REGEX_1 = Regex("""(?i)id\s*=\s*["']submit_enc["'][^>]*value\s*=\s*["']([^"']+)["']""")
    private val SUBMIT_ENC_REGEX_2 = Regex("""(?i)value\s*=\s*["']([^"']+)["'][^>]*id\s*=\s*["']submit_enc["']""")
    private val USED_SEAT_NUM_REGEX = Regex("""(?i)["']seatNum["']\s*:\s*["']([A-Za-z0-9_-]{1,12})["']""")
    private val CLOCK_HM_REGEX = Regex("""(\d{1,2}):(\d{2})""")
    private val PAUSE_RANGE_REGEX = Regex("""(\d{1,2}:\d{2})\s*[-~–—至]\s*(\d{1,2}:\d{2})""")

    fun extractDeptIdEnc(rawInput: String): String {
      val trimmed = rawInput.trim()
      if (trimmed.isBlank()) return ""
      val parsed = trimmed.toHttpUrlOrNull()
      parsed?.queryParameter("deptIdEnc")?.trim()?.takeIf { it.length >= 6 }?.let { return it }
      parsed?.queryParameter("fidEnc")?.trim()?.takeIf { it.length >= 6 }?.let { return it }
      DEPT_ID_ENC_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.length >= 6 }?.let { return it }
      if (RAW_TOKEN_REGEX.matches(trimmed)) return trimmed
      return ""
    }
  }
}
