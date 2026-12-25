package com.togouni.connector.jwxs

import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.JwxsBuildingOption
import com.togouni.core.model.JwxsCampusOption
import com.togouni.core.model.JwxsFreeClassroom
import com.togouni.core.model.TiangongUrpClassroomCatalog
import com.togouni.core.model.protocol.JwxsAcademicParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

internal data class FreeClassroomDiscovery(
  val indexPath: String,
  val discoveredEndpoints: List<String>,
  val dictionaryEndpoints: List<String> = emptyList(),
  val selectOptions: Map<String, String>,
  val defaultCampusName: String = "",
  val campusCatalog: List<JwxsCampusOption> = emptyList(),
  val allBuildingsPositionSuffix: String = "",
)

private data class TodayCampusSnapshot(
  val dateIso: String,
  val fetchedAtMs: Long,
  val campusCode: String,
  val campusName: String,
  val rooms: List<JwxsFreeClassroom>,
  val availablePeriods: Set<Int>,
  val isAfterHours: Boolean = false,
  val afterHoursNotice: String = "",
)

/**
 * Dedicated sub-client for Tiangong New URP free-classroom lookup (`/freeClassroom/index` → `/today`),
 * on-demand North campus building dictionary hydration, serialized rate-limit protection (`Mutex`),
 * and 12-minute bounded campus snapshot caching.
 */
internal class JwxsFreeClassroomClient(
  private val normalizedBase: String,
  private val ensureSessionLoaded: suspend () -> Unit,
  private val persistCookies: suspend () -> Unit,
  private val clearAllDiscoveryCaches: () -> Unit,
  private val discoverMenuRoutes: suspend () -> List<JwxsAcademicParser.UrpMenuRoute>,
  private val authedGet: suspend (path: String, referer: String, xhr: Boolean) -> String,
  private val authedPost: suspend (path: String, referer: String, params: Map<String, String>, xhr: Boolean) -> String,
  private val postOrGetQuery: suspend (path: String, referer: String, params: Map<String, String>) -> Result<String>,
  private val isExcludedAcademicSubpath: (String) -> Boolean,
) {
  private val json = Json { ignoreUnknownKeys = true; isLenient = true }

  @Volatile
  private var cachedFreeClassroomDiscovery: FreeClassroomDiscovery? = null

  @Volatile
  private var preferPostForToday: Boolean = true

  @Volatile
  private var todayBuildingPositionStyle: Int = 0

  @Volatile
  private var todayCampusPositionStyle: Int = 0

  @Volatile
  private var lastFreeClassroomNotice: String = ""

  @Volatile
  private var lastTodayRequestFinishedMs: Long = 0L

  private val todayCampusCache = ConcurrentHashMap<String, TodayCampusSnapshot>()
  private val hydratedCampusCodes = ConcurrentHashMap.newKeySet<String>()
  private val todayRequestMutex = Mutex()
  private val todayParseSemaphore = Semaphore(1)

  private fun putTodayCacheBounded(key: String, snapshot: TodayCampusSnapshot) {
    val now = System.currentTimeMillis()
    todayCampusCache.entries.removeIf { (_, v) -> (now - v.fetchedAtMs) > TODAY_SNAPSHOT_TTL_MS }
    if (todayCampusCache.size >= 10 && !todayCampusCache.containsKey(key)) {
      val oldestKey = todayCampusCache.entries.minByOrNull { it.value.fetchedAtMs }?.key
      if (oldestKey != null) todayCampusCache.remove(oldestKey)
    }
    todayCampusCache[key] = snapshot
  }

  fun clearCache() {
    cachedFreeClassroomDiscovery = null
    hydratedCampusCodes.clear()
    preferPostForToday = true
    todayBuildingPositionStyle = 0
    todayCampusPositionStyle = 0
    lastFreeClassroomNotice = ""
    todayCampusCache.clear()
  }

  fun getCachedCatalog(): List<JwxsCampusOption> =
    cachedFreeClassroomDiscovery?.campusCatalog.orEmpty()

  fun getLastNotice(): String = lastFreeClassroomNotice

  /**
   * Returns the latest in-memory full-day (all periods) room list for today's matching campus/building
   * scope so callers can persist complete full-day snapshots for offline/expired-session fallback.
   */
  fun getLatestTodaySnapshotRooms(
    campusKeyword: String,
    buildingKeyword: String,
  ): List<JwxsFreeClassroom> {
    val todayIso = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
    val discovery = cachedFreeClassroomDiscovery
    val activeCatalog = discovery?.campusCatalog?.ifEmpty { null } ?: TiangongUrpClassroomCatalog.defaultCampuses
    val mergedOptions = discovery?.selectOptions.orEmpty()
    val selectedCampusOpt = campusKeyword.trim().takeIf { it.isNotBlank() }?.let { kw ->
      activeCatalog.firstOrNull { it.name.equals(kw, ignoreCase = true) || it.code.equals(kw, ignoreCase = true) }
        ?: activeCatalog.firstOrNull { it.name.contains(kw, ignoreCase = true) }
    }
    val scopedBuildings = selectedCampusOpt?.buildings?.ifEmpty { null }
      ?: activeCatalog.flatMap { it.buildings }
    val selectedBuildingOpt = buildingKeyword.trim().takeIf { it.isNotBlank() }?.let { kw ->
      scopedBuildings.firstOrNull { it.name.equals(kw, ignoreCase = true) || (it.code.isNotBlank() && it.code.equals(kw, ignoreCase = true)) }
        ?: scopedBuildings.firstOrNull { it.name.contains(kw, ignoreCase = true) }
    }
    val resolvedCampusName = selectedCampusOpt?.name ?: campusKeyword.trim()
    val resolvedBuildingName = selectedBuildingOpt?.name ?: buildingKeyword.trim()
    val campusCode = selectedCampusOpt?.code?.takeIf { it.isNotBlank() }
      ?: resolveOptionCode(mergedOptions, campusKeyword)
    val buildingCode = selectedBuildingOpt?.code?.takeIf { it.isNotBlank() }
      ?: resolveOptionCode(mergedOptions, buildingKeyword)
    val campusScopeKey = campusCode.ifBlank { resolvedCampusName.ifBlank { "__default__" } }
    val buildingScopeKey = buildingCode.ifBlank { resolvedBuildingName.ifBlank { buildingKeyword.trim().ifBlank { "__all__" } } }
    val exactKey = "${campusScopeKey}_${buildingScopeKey}_$todayIso"
    todayCampusCache[exactKey]?.takeIf { !it.isAfterHours && it.rooms.isNotEmpty() }?.let { return it.rooms }

    val targetBld = resolvedBuildingName.ifBlank { buildingKeyword.trim() }
    val matching = todayCampusCache.values
      .filter { snap ->
        snap.dateIso == todayIso &&
          !snap.isAfterHours &&
          snap.rooms.isNotEmpty() &&
          (resolvedCampusName.isBlank() || snap.campusName.equals(resolvedCampusName, ignoreCase = true) || snap.campusCode == campusCode)
      }
      .maxByOrNull { it.fetchedAtMs }
      ?: return emptyList()
    return if (targetBld.isBlank()) {
      matching.rooms
    } else {
      matching.rooms.filter { r ->
        r.buildingName.equals(targetBld, ignoreCase = true) ||
          r.buildingName.contains(targetBld, ignoreCase = true)
      }
    }
  }

  /** Silently prewarms `/freeClassroom/index` routes and official campus/building catalog. */
  suspend fun prewarmCatalog(): Result<List<JwxsCampusOption>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionLoaded()
      discoverFreeClassroomEndpoints().campusCatalog
    }
  }

  /**
   * Queries free classrooms via `/freeClassroom/index` discovery + `/today` serialized POST/GET,
   * preserving non-blank form params and real errors instead of masking with 404.
   */
  suspend fun queryFreeClassrooms(
    week: Int,
    dayOfWeek: Int,
    startPeriod: Int,
    endPeriod: Int,
    campusKeyword: String = "",
    buildingKeyword: String = "",
    forceRefresh: Boolean = false,
  ): Result<List<JwxsFreeClassroom>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      ensureSessionLoaded()
      lastFreeClassroomNotice = ""
      val safeWeek = week.coerceIn(1, 24)
      val safeDay = dayOfWeek.coerceIn(1, 7)
      val safeStart = startPeriod.coerceIn(1, 10)
      val safeEnd = endPeriod.coerceIn(safeStart, 10)
      val periodMask = buildString(10) {
        for (p in 1..10) append(if (p in safeStart..safeEnd) '1' else '0')
      }
      val todayIso = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()

      var discovery = discoverFreeClassroomEndpoints()
      var mergedOptions = discovery.selectOptions
      var activeCatalog = discovery.campusCatalog.ifEmpty { TiangongUrpClassroomCatalog.defaultCampuses }
      var selectedCampusOpt = campusKeyword.trim().takeIf { it.isNotBlank() }?.let { kw ->
        activeCatalog.firstOrNull { it.name.equals(kw, ignoreCase = true) || it.code.equals(kw, ignoreCase = true) }
          ?: activeCatalog.firstOrNull { it.name.contains(kw, ignoreCase = true) }
      }
      var scopedBuildings = selectedCampusOpt?.buildings?.ifEmpty { null }
        ?: activeCatalog.flatMap { it.buildings }
      var selectedBuildingOpt = buildingKeyword.trim().takeIf { it.isNotBlank() }?.let { kw ->
        scopedBuildings.firstOrNull { it.name.equals(kw, ignoreCase = true) || (it.code.isNotBlank() && it.code.equals(kw, ignoreCase = true)) }
          ?: scopedBuildings.firstOrNull { it.name.contains(kw, ignoreCase = true) }
      }
      // Tiangong URP `/freeClassroom/index` only pre-populates popular buildings (01:51, 02:20) and leaves 03(北区) empty.
      // Hydrate missing campus building codes on demand from `queryCodeTeaBuildingList` so 教学B / 教学C get real jxlh codes.
      if (buildingKeyword.isNotBlank() && (selectedBuildingOpt == null || selectedBuildingOpt.code.isBlank()) && selectedCampusOpt != null && selectedCampusOpt.code.isNotBlank()) {
        val hydrated = hydrateCampusBuildingsIfNeeded(selectedCampusOpt.code, discovery.indexPath)
        if (hydrated.isNotEmpty()) {
          discovery = cachedFreeClassroomDiscovery ?: discovery
          mergedOptions = discovery.selectOptions
          activeCatalog = discovery.campusCatalog.ifEmpty { TiangongUrpClassroomCatalog.defaultCampuses }
          selectedCampusOpt = activeCatalog.firstOrNull { it.code == selectedCampusOpt.code } ?: selectedCampusOpt
          scopedBuildings = selectedCampusOpt.buildings.ifEmpty { hydrated }
          val kw = buildingKeyword.trim()
          selectedBuildingOpt = scopedBuildings.firstOrNull { it.name.equals(kw, ignoreCase = true) || (it.code.isNotBlank() && it.code.equals(kw, ignoreCase = true)) }
            ?: scopedBuildings.firstOrNull { it.name.contains(kw, ignoreCase = true) }
        }
      }
      val resolvedCampusName = selectedCampusOpt?.name ?: campusKeyword.trim()
      val resolvedBuildingName = selectedBuildingOpt?.name ?: buildingKeyword.trim()
      val buildingCodeToName = scopedBuildings
        .filter { it.code.isNotBlank() && it.name.isNotBlank() }
        .associate { it.code to it.name }

      fun resolveScopedCampusCode(options: Map<String, String>): String =
        selectedCampusOpt?.code?.takeIf { it.isNotBlank() }
          ?: resolveOptionCode(options, campusKeyword)

      fun resolveScopedBuildingCode(options: Map<String, String>): String =
        selectedBuildingOpt?.code?.takeIf { it.isNotBlank() }
          ?: resolveOptionCode(options, buildingKeyword)

      fun buildScopeLabel(): String = buildList {
        if (resolvedCampusName.isNotBlank()) add(resolvedCampusName)
        if (resolvedBuildingName.isNotBlank()) add(resolvedBuildingName)
      }.joinToString(" · ").ifBlank { "当前校区" }

      val initialCampusCode = resolveScopedCampusCode(mergedOptions)
      val initialBuildingCode = resolveScopedBuildingCode(mergedOptions)
      val campusScopeKey = initialCampusCode.ifBlank { resolvedCampusName.ifBlank { "__default__" } }
      val buildingScopeKey = initialBuildingCode.ifBlank { resolvedBuildingName.ifBlank { buildingKeyword.trim().ifBlank { "__all__" } } }
      val exactSnapshotKey = "${campusScopeKey}_${buildingScopeKey}_$todayIso"
      val campusWideSnapshotKey = "${campusScopeKey}___all___$todayIso"
      if (!forceRefresh) {
        val nowMs = System.currentTimeMillis()
        val exactCached = todayCampusCache[exactSnapshotKey]
          ?.takeIf { (nowMs - it.fetchedAtMs) <= TODAY_SNAPSHOT_TTL_MS }
        if (exactCached != null) {
          if (exactCached.isAfterHours) {
            lastFreeClassroomNotice = exactCached.afterHoursNotice
            return@runSuspendCatching emptyList()
          }
          val requestedRange = (safeStart..safeEnd).toSet()
          val filteredCached = filterCachedTodayRooms(
            snapshot = exactCached,
            requestedPeriods = requestedRange,
            buildingKeyword = "",
          )
          if (filteredCached.isEmpty()) {
            val minAvail = exactCached.availablePeriods.minOrNull()
            lastFreeClassroomNotice = if (minAvail != null && safeEnd < minAvail) {
              "今日第 $safeStart–$safeEnd 节已结束，仅提供第 ${minAvail}–10 节实时空教室数据。"
            } else {
              "${buildScopeLabel()}在所选时段暂无空闲教室，可切换其他教学楼或节次。"
            }
          }
          return@runSuspendCatching filteredCached
        }
        // Fallback to campus-wide snapshot ONLY if it actually carries building names matching the requested building
        if (buildingScopeKey != "__all__") {
          val campusCached = todayCampusCache[campusWideSnapshotKey]
            ?.takeIf { (nowMs - it.fetchedAtMs) <= TODAY_SNAPSHOT_TTL_MS }
          if (campusCached != null) {
            if (campusCached.isAfterHours) {
              lastFreeClassroomNotice = campusCached.afterHoursNotice
              return@runSuspendCatching emptyList()
            }
            val targetBld = resolvedBuildingName.ifBlank { buildingKeyword.trim() }
            val hasNamedBuilding = campusCached.rooms.any { r ->
              r.buildingName.isNotBlank() && r.buildingName.contains(targetBld, ignoreCase = true)
            }
            if (hasNamedBuilding) {
              val requestedRange = (safeStart..safeEnd).toSet()
              val filteredCached = filterCachedTodayRooms(
                snapshot = campusCached,
                requestedPeriods = requestedRange,
                buildingKeyword = targetBld,
              )
              if (filteredCached.isEmpty()) {
                val minAvail = campusCached.availablePeriods.minOrNull()
                lastFreeClassroomNotice = if (minAvail != null && safeEnd < minAvail) {
                  "今日第 $safeStart–$safeEnd 节已结束，仅提供第 ${minAvail}–10 节实时空教室数据。"
                } else {
                  "${buildScopeLabel()}在所选时段暂无空闲教室，可切换其他教学楼或节次。"
                }
              }
              return@runSuspendCatching filteredCached
            }
          }
        }
      }

      suspend fun parseRooms(rawBody: String, filterByRequestedPeriod: Boolean = true): List<JwxsFreeClassroom> =
        todayParseSemaphore.withPermit {
          currentCoroutineContext().ensureActive()
          withContext(Dispatchers.Default) {
            currentCoroutineContext().ensureActive()
            JwxsAcademicParser.parseFreeClassroomsPayload(
              raw = rawBody,
              requestedPeriodsMask = periodMask,
              startPeriod = if (filterByRequestedPeriod) safeStart else 0,
              endPeriod = if (filterByRequestedPeriod) safeEnd else 0,
              knownBuildingNames = scopedBuildings.map { it.name } + mergedOptions.keys,
              defaultCampusName = discovery.defaultCampusName,
              selectedCampusName = resolvedCampusName,
              selectedBuildingName = resolvedBuildingName,
              buildingCodeToName = buildingCodeToName,
            )
          }
        }

      val discoveredQueue = LinkedHashSet<String>(discovery.discoveredEndpoints)
      val dictionaryQueue = LinkedHashSet<String>(discovery.dictionaryEndpoints)
      val fallbackQueue = LinkedHashSet<String>().apply {
        val parentDir = discovery.indexPath.substringBeforeLast('/', "")
        if (parentDir.isNotBlank()) {
          add("$parentDir/search")
          add("$parentDir/query")
          add("$parentDir/list")
          add("$parentDir/jasInfo")
        }
        add("/student/teachingResources/freeClassroomQuery/search")
        add("/student/teachingResources/freeClassroom/search")
      }

      fun buildNonBlankParams(options: Map<String, String>): Map<String, String> {
        val campusCode = resolveScopedCampusCode(options)
        val buildingCode = resolveScopedBuildingCode(options)
        val periodsCsv = (safeStart..safeEnd).joinToString(",")
        return linkedMapOf<String, String>().apply {
          put("weeks", safeWeek.toString())
          put("zc", safeWeek.toString())
          put("dayOfWeek", safeDay.toString())
          put("xq", safeDay.toString())
          put("startPeriod", safeStart.toString())
          put("endPeriod", safeEnd.toString())
          put("jc", periodsCsv)
          put("jcs", periodsCsv)
          put("wSection", "$safeDay/$safeStart-$safeEnd")
          put("searchDate", todayIso)
          if (campusCode.isNotBlank()) put("xqh", campusCode)
          if (resolvedCampusName.isNotBlank()) put("xqm", resolvedCampusName)
          if (buildingCode.isNotBlank()) put("jxlh", buildingCode)
          if (resolvedBuildingName.isNotBlank()) {
            put("jxlm", resolvedBuildingName)
            put("jasm", resolvedBuildingName)
          }
          put("pageNum", "1")
          put("pageSize", "200")
        }
      }

      var discoveredErr: Throwable? = null
      var fallbackErr: Throwable? = null
      var anySucceeded = false
      var sawUnparsedTodayHtml = false
      var sawRecognizedEmptyToday = false
      var sawAfterHoursToday = false
      var usedExactCampusFilter = false
      var usedExactBuildingFilter = false
      var rooms = emptyList<JwxsFreeClassroom>()

      fun buildTodayFormParams(
        campusCode: String,
        buildingCode: String,
        positionStyle: Int = if (buildingCode.isNotBlank()) todayBuildingPositionStyle else todayCampusPositionStyle,
      ): Map<String, String> =
        linkedMapOf<String, String>().apply {
          if (buildingCode.isNotBlank()) {
            val cleanTformOnly = positionStyle >= 3
            if (!cleanTformOnly) {
              if (campusCode.isNotBlank()) put("xqh", campusCode)
              put("jxlh", buildingCode)
            }
            if (resolvedCampusName.isNotBlank()) put("xqm", resolvedCampusName)
            val pos = when (positionStyle) {
              1 -> buildingCode
              2, 4 -> if (campusCode.isNotBlank()) "$campusCode,$buildingCode" else buildingCode
              5 -> if (campusCode.isNotBlank()) "$campusCode#$buildingCode" else buildingCode
              else -> if (campusCode.isNotBlank()) "${campusCode}_$buildingCode" else buildingCode
            }
            put("position", pos)
          } else if (campusCode.isNotBlank()) {
            if (positionStyle == 0) put("xqh", campusCode)
            if (resolvedCampusName.isNotBlank()) put("xqm", resolvedCampusName)
            val suffix = discovery.allBuildingsPositionSuffix
            val pos = when (positionStyle) {
              1 -> "${campusCode}_-1"
              2 -> "${campusCode}_0"
              3 -> "${campusCode}_00"
              4 -> "${campusCode}_all"
              5 -> "${campusCode}_"
              6 -> campusCode
              else -> if (suffix.isNotBlank()) "$campusCode$suffix" else campusCode
            }
            put("position", pos)
          }
        }

      fun inspectTodayEcho(body: String, reqCampusCode: String, reqBuildingCode: String): Pair<Boolean, Boolean> {
        val hidden = JwxsAcademicParser.extractHiddenInputValues(body)
        val hasHiddenXqh = hidden.containsKey("xqh")
        val hasHiddenJxlh = hidden.containsKey("jxlh")
        val echoedXqh = hidden["xqh"].orEmpty().trim()
        val echoedJxlh = hidden["jxlh"].orEmpty().trim()
        val campusMismatch = reqCampusCode.isNotBlank() && (
          (hasHiddenXqh && echoedXqh.isBlank()) ||
            (echoedXqh.isNotBlank() && !echoedXqh.equals(reqCampusCode, ignoreCase = true))
          )
        val buildingMismatch = reqBuildingCode.isNotBlank() && (
          (hasHiddenJxlh && echoedJxlh.isBlank()) ||
            (echoedJxlh.isNotBlank() && !echoedJxlh.equals(reqBuildingCode, ignoreCase = true))
          )
        return (reqCampusCode.isNotBlank() && !campusMismatch) to (reqBuildingCode.isNotBlank() && !buildingMismatch)
      }

      // 1. Try discovered endpoints first (with POST method learning, echo-before-parse & campus snapshot caching)
      val secondaryDiscovered = LinkedHashSet<String>()
      val todayEndpoints = LinkedHashSet<String>()
      var primaryUsedPost = false
      for (ep in discoveredQueue) {
        val isTodayLike = ep.substringAfterLast('/').equals("today", ignoreCase = true)
        if (isTodayLike) todayEndpoints += ep
        val campusCode = resolveScopedCampusCode(mergedOptions)
        val buildingCode = resolveScopedBuildingCode(mergedOptions)
        val useDirectPost = isTodayLike && preferPostForToday && (campusCode.isNotBlank() || buildingCode.isNotBlank())
        if (useDirectPost) primaryUsedPost = true
        var res = if (useDirectPost) {
          executeTodayRequest { authedPost(ep, discovery.indexPath, buildTodayFormParams(campusCode, buildingCode), false) }
        } else if (isTodayLike) {
          val todayPath = buildTodayQueryPath(ep, campusCode, resolvedCampusName, buildingCode)
          executeTodayRequest { authedGet(todayPath, discovery.indexPath, false) }
        } else {
          postOrGetQuery(ep, discovery.indexPath, buildNonBlankParams(mergedOptions))
        }
        var err = res.exceptionOrNull()
        if (err is JwxsSessionExpiredException) {
          clearAllDiscoveryCaches()
          throw err
        }
        // If direct POST failed with HTTP 400/500, probe alternative URP `position` styles before giving up on POST
        if (useDirectPost && res.isFailure && err is UrpHttpStatusException && (err.code == 400 || err.code == 500)) {
          val altStyles = if (buildingCode.isNotBlank()) {
            listOf(0, 1, 2, 3, 4, 5).filter { it != todayBuildingPositionStyle }
          } else {
            listOf(0, 1, 2, 3, 4, 5, 6).filter { it != todayCampusPositionStyle }
          }
          for (style in altStyles) {
            val altRes = executeTodayRequest {
              authedPost(ep, discovery.indexPath, buildTodayFormParams(campusCode, buildingCode, positionStyle = style), false)
            }
            val altErr = altRes.exceptionOrNull()
            if (altErr is JwxsSessionExpiredException) {
              clearAllDiscoveryCaches()
              throw altErr
            }
            if (altRes.isSuccess) {
              if (buildingCode.isNotBlank()) todayBuildingPositionStyle = style else todayCampusPositionStyle = style
              res = altRes
              err = null
              break
            }
          }
        }
        // If direct POST still failed with HTTP error (e.g. HTTP 405 on an older URP deployment), fall back cleanly to GET once
        if (useDirectPost && res.isFailure && err is UrpHttpStatusException) {
          if (err.code == 405) preferPostForToday = false
          val todayPath = buildTodayQueryPath(ep, campusCode, resolvedCampusName, buildingCode)
          res = executeTodayRequest { authedGet(todayPath, discovery.indexPath, false) }
          err = res.exceptionOrNull()
          if (err is JwxsSessionExpiredException) {
            clearAllDiscoveryCaches()
            throw err
          }
        }
        val body = res.getOrNull()
        if (body != null) {
          var effectiveBody: String = body
          var trimmed = effectiveBody.trimStart()
          var parsed: List<JwxsFreeClassroom>

          if (isTodayLike && !trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            var effectiveMeta = JwxsAcademicParser.inspectUrpTodayPage(effectiveBody)
            val (echoCampusOk, echoBuildingOk) = inspectTodayEcho(effectiveBody, campusCode, buildingCode)
            val filterContradicted =
              (campusCode.isNotBlank() && !echoCampusOk) || (buildingCode.isNotBlank() && !echoBuildingOk)

            // Check echo BEFORE parsing 1MB HTML: if GET or current POST position style ignored xqh/jxlh, probe URP `position` styles
            if (filterContradicted && !effectiveMeta.isAfterHours) {
              val candidateStyles = if (buildingCode.isNotBlank()) {
                val allStyles = listOf(todayBuildingPositionStyle) + listOf(0, 1, 2, 3, 4, 5).filter { it != todayBuildingPositionStyle }
                if (useDirectPost) allStyles.drop(1) else allStyles
              } else {
                val allStyles = listOf(todayCampusPositionStyle) + listOf(0, 1, 2, 3, 4, 5, 6).filter { it != todayCampusPositionStyle }
                if (useDirectPost) allStyles.drop(1) else allStyles
              }
              var matchedPost = false
              for (style in candidateStyles) {
                val cleanPostParams = buildTodayFormParams(campusCode, buildingCode, positionStyle = style)
                val postRes = executeTodayRequest { authedPost(ep, discovery.indexPath, cleanPostParams, false) }
                val postErr = postRes.exceptionOrNull()
                if (postErr is JwxsSessionExpiredException) {
                  clearAllDiscoveryCaches()
                  throw postErr
                }
                val postBody = postRes.getOrNull() ?: continue
                val (postCampusOk, postBuildingOk) = inspectTodayEcho(postBody, campusCode, buildingCode)
                val postMeta = JwxsAcademicParser.inspectUrpTodayPage(postBody)
                val postHonored = (campusCode.isBlank() || postCampusOk) && (buildingCode.isBlank() || postBuildingOk)
                if (postHonored && postMeta.recognized) {
                  preferPostForToday = true
                  if (buildingCode.isNotBlank()) todayBuildingPositionStyle = style
                  effectiveBody = postBody
                  effectiveMeta = postMeta
                  trimmed = postBody.trimStart()
                  usedExactCampusFilter = postCampusOk
                  usedExactBuildingFilter = postBuildingOk
                  matchedPost = true
                  break
                }
              }
              if (!matchedPost) {
                usedExactCampusFilter = echoCampusOk
                usedExactBuildingFilter = echoBuildingOk
              }
            } else {
              usedExactCampusFilter = echoCampusOk
              usedExactBuildingFilter = echoBuildingOk
            }

            if (effectiveMeta.isAfterHours) {
              anySucceeded = true
              sawAfterHoursToday = true
              sawRecognizedEmptyToday = true
              lastFreeClassroomNotice = "今日排课节次已结束（第 1–${effectiveMeta.endPeriod ?: 10} 节已过），天工大教务仅在当日行课期间提供空教室实时数据，明早开课后自动恢复查询。"
              putTodayCacheBounded(
                exactSnapshotKey,
                TodayCampusSnapshot(
                  dateIso = todayIso,
                  fetchedAtMs = System.currentTimeMillis(),
                  campusCode = campusCode,
                  campusName = resolvedCampusName,
                  rooms = emptyList(),
                  availablePeriods = emptySet(),
                  isAfterHours = true,
                  afterHoursNotice = lastFreeClassroomNotice,
                ),
              )
              break
            }

            // Parse full-day periods once on Default dispatcher so we can cache the exact campus/building snapshot
            val allDayParsed = parseRooms(effectiveBody, filterByRequestedPeriod = false)
            if (allDayParsed.isNotEmpty()) {
              val stampedAll = allDayParsed.map { r ->
                r.copy(
                  campusName = if (usedExactCampusFilter && resolvedCampusName.isNotBlank()) resolvedCampusName else r.campusName,
                  buildingName = if (usedExactBuildingFilter && resolvedBuildingName.isNotBlank()) resolvedBuildingName else r.buildingName,
                )
              }
              val availPeriods = stampedAll.flatMapTo(HashSet()) { extractPeriodsFromMask(it.freePeriodsMask) }
              putTodayCacheBounded(
                exactSnapshotKey,
                TodayCampusSnapshot(
                  dateIso = todayIso,
                  fetchedAtMs = System.currentTimeMillis(),
                  campusCode = campusCode,
                  campusName = resolvedCampusName,
                  rooms = stampedAll,
                  availablePeriods = availPeriods,
                ),
              )
            }
            parsed = filterParsedTodayRoomsByPeriod(allDayParsed, safeStart, safeEnd)

            if (parsed.isEmpty() && effectiveMeta.recognized) {
              sawRecognizedEmptyToday = true
              val scopeConfirmed = (campusCode.isBlank() || usedExactCampusFilter) && (buildingCode.isBlank() || usedExactBuildingFilter)
              if (scopeConfirmed) {
                // Early break: confirmed daytime empty building/period — avoid 5-7 wasted dictionary/fallback requests
                anySucceeded = true
                val minAvail = allDayParsed.flatMap { extractPeriodsFromMask(it.freePeriodsMask) }.minOrNull()
                lastFreeClassroomNotice = if (allDayParsed.isNotEmpty() && minAvail != null && safeEnd < minAvail) {
                  "今日第 $safeStart–$safeEnd 节已结束，仅提供第 ${minAvail}–10 节实时空教室数据。"
                } else {
                  "${buildScopeLabel()}在所选时段暂无空闲教室，可切换其他教学楼或查看全校区。"
                }
                break
              }
            }
          } else {
            parsed = parseRooms(effectiveBody, filterByRequestedPeriod = true)
          }

          if ((!isUrpRateLimitedResponse(effectiveBody) && (trimmed.startsWith("{") || trimmed.startsWith("["))) || parsed.isNotEmpty()) {
            anySucceeded = true
          }
          if (parsed.isNotEmpty()) {
            rooms = parsed
            break
          }
          // If `/today` (or sub-view) returned an HTML fragment, inspect sub-routes, dictionaries, & form endpoints
          if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            if (isTodayLike && !sawRecognizedEmptyToday) sawUnparsedTodayHtml = true
            val subOptions = JwxsAcademicParser.extractSelectOptions(effectiveBody)
            if (subOptions.isNotEmpty()) {
              mergedOptions = mergedOptions + subOptions
            }
            val subUrls = JwxsAcademicParser.extractDynamicEndpointUrls(
              html = effectiveBody,
              pathKeywords = listOf("search", "query", "freeClassroom", "classroom", "jasInfo", "data", "list", "callback", "ajax"),
              basePagePath = ep,
            ) + JwxsAcademicParser.extractModuleSubRoutes(effectiveBody, "/student/teachingResources/freeClassroom/")
            for (sub in subUrls) {
              if (sub == ep || sub == discovery.indexPath || sub.endsWith("/index", ignoreCase = true) || isExcludedAcademicSubpath(sub)) {
                continue
              }
              if (isFreeClassroomDictionaryEndpoint(sub)) {
                dictionaryQueue += sub
              } else {
                secondaryDiscovered += sub
              }
            }
          }
        } else if (discoveredErr == null) {
          discoveredErr = err
        }
      }

      // Enrich campus/building codes from dictionary APIs (`queryCodeCampusList`/`queryCodeTeaBuildingList`) without treating them as room results
      if (rooms.isEmpty() && !sawAfterHoursToday && dictionaryQueue.isNotEmpty() && (campusKeyword.isNotBlank() || buildingKeyword.isNotBlank())) {
        for (dictEp in dictionaryQueue.take(3)) {
          val dictBody = runSuspendCatching { authedGet(dictEp, discovery.indexPath, true) }.getOrNull()
            ?: runSuspendCatching { authedPost(dictEp, discovery.indexPath, emptyMap(), true) }.getOrNull()
          if (!dictBody.isNullOrBlank()) {
            val dictMap = JwxsAcademicParser.parseCodeDictionaryPayload(dictBody)
            if (dictMap.isNotEmpty()) mergedOptions = mergedOptions + dictMap
          }
        }
      }

      // 2. Try any real (non-dictionary) secondary endpoints revealed inside `/today` HTML sub-view
      if (rooms.isEmpty() && !sawAfterHoursToday) {
        val params = buildNonBlankParams(mergedOptions)
        for (ep in secondaryDiscovered) {
          val res = postOrGetQuery(ep, discovery.indexPath, params)
          val err = res.exceptionOrNull()
          if (err is JwxsSessionExpiredException) {
            clearAllDiscoveryCaches()
            throw err
          }
          val body = res.getOrNull()
          if (body != null) {
            val parsed = parseRooms(body)
            if (body.trimStart().startsWith("{") || body.trimStart().startsWith("[") || parsed.isNotEmpty()) {
              anySucceeded = true
            }
            if (parsed.isNotEmpty()) {
              rooms = parsed
              break
            }
          } else if (discoveredErr == null) {
            discoveredErr = err
          }
        }
      }

      // 2b. If `/today` GET HTML had no parseable rooms (and is not after-hours/rate-limited), try POST `/today`
      if (rooms.isEmpty() && !sawAfterHoursToday && !primaryUsedPost && discoveredErr == null && todayEndpoints.isNotEmpty()) {
        val campusCode = resolveScopedCampusCode(mergedOptions)
        val buildingCode = resolveScopedBuildingCode(mergedOptions)
        val cleanParams = buildTodayFormParams(campusCode, buildingCode)
        val fallbackParams = buildNonBlankParams(mergedOptions)
        val paramSets = listOf(cleanParams, fallbackParams).filter { it.isNotEmpty() }.ifEmpty { listOf(fallbackParams) }.distinct()
        for (ep in todayEndpoints) {
          for (postParams in paramSets) {
            val postRes = executeTodayRequest { authedPost(ep, discovery.indexPath, postParams, false) }
            val postErr = postRes.exceptionOrNull()
            if (postErr is JwxsSessionExpiredException) {
              clearAllDiscoveryCaches()
              throw postErr
            }
            val postBody = postRes.getOrNull()
            if (postBody != null) {
              val postParsed = parseRooms(postBody)
              val trimmed = postBody.trimStart()
              if ((!isUrpRateLimitedResponse(postBody) && (trimmed.startsWith("{") || trimmed.startsWith("["))) || postParsed.isNotEmpty()) {
                anySucceeded = true
              } else {
                val postMeta = JwxsAcademicParser.inspectUrpTodayPage(postBody)
                if (postMeta.recognized) sawRecognizedEmptyToday = true
              }
              if (postParsed.isNotEmpty()) {
                val (postCampusOk, postBuildingOk) = inspectTodayEcho(postBody, campusCode, buildingCode)
                usedExactCampusFilter = postCampusOk
                usedExactBuildingFilter = postBuildingOk
                rooms = postParsed
                break
              }
            }
          }
          if (rooms.isNotEmpty()) break
        }
      }

      // Recognized daytime URP `/today` page with legitimately 0 free rooms (e.g. sports venue / empty building)
      if (rooms.isEmpty() && !anySucceeded && sawRecognizedEmptyToday) {
        anySucceeded = true
        if (lastFreeClassroomNotice.isBlank()) {
          lastFreeClassroomNotice = "${buildScopeLabel()}在所选时段暂无空闲教室，可切换其他教学楼或查看全校区。"
        }
      }

      // 3. Lowest-priority fallback endpoints (never overwrite a non-404 discoveredErr)
      if (rooms.isEmpty() && !anySucceeded) {
        val params = buildNonBlankParams(mergedOptions)
        for (ep in fallbackQueue) {
          if (ep in discoveredQueue || ep in secondaryDiscovered || ep in dictionaryQueue) continue
          val res = postOrGetQuery(ep, discovery.indexPath, params)
          val err = res.exceptionOrNull()
          if (err is JwxsSessionExpiredException) {
            clearAllDiscoveryCaches()
            throw err
          }
          val body = res.getOrNull()
          if (body != null) {
            val parsed = parseRooms(body)
            if (body.trimStart().startsWith("{") || body.trimStart().startsWith("[") || parsed.isNotEmpty()) {
              anySucceeded = true
            }
            if (parsed.isNotEmpty()) {
              rooms = parsed
              break
            }
          } else if (fallbackErr == null) {
            fallbackErr = err
          }
        }
      }

      if (rooms.isEmpty() && !anySucceeded) {
        if (sawUnparsedTodayHtml) {
          throw IOException("已连通 /freeClassroom/today 页面，但暂未识别到空教室数据结构，请运行开发者模式「URP 只读接口诊断」并复制报告反馈")
        }
        val reportedErr = discoveredErr ?: fallbackErr
        val httpErr = reportedErr as? UrpHttpStatusException
        if (httpErr != null) {
          throw IOException("空教室接口返回 HTTP ${httpErr.code} (${httpErr.path})，请运行开发者模式「URP 只读接口诊断」并复制报告反馈")
        }
        if (reportedErr != null) throw reportedErr
      }

      persistCookies()
      val stampedRooms = rooms.map { r ->
        r.copy(
          campusName = if (usedExactCampusFilter && resolvedCampusName.isNotBlank()) resolvedCampusName else r.campusName,
          buildingName = if (usedExactBuildingFilter && resolvedBuildingName.isNotBlank()) resolvedBuildingName else r.buildingName,
        )
      }
      stampedRooms.filter { r ->
        val campusMatch = usedExactCampusFilter || campusKeyword.isBlank() ||
          r.campusName.contains(campusKeyword, ignoreCase = true) ||
          r.displayName.contains(campusKeyword, ignoreCase = true)
        val buildingMatch = usedExactBuildingFilter || buildingKeyword.isBlank() ||
          r.buildingName.contains(buildingKeyword, ignoreCase = true) ||
          r.displayName.contains(buildingKeyword, ignoreCase = true)
        campusMatch && buildingMatch
      }
    }
  }

  internal fun extractAllBuildingsPositionSuffix(indexHtml: String): String {
    val idx = indexHtml.indexOf("全部教学楼")
    if (idx < 0) return ""
    val window = indexHtml.substring((idx - 650).coerceAtLeast(0), idx)
    val m = ALL_BUILDINGS_VAL_SUFFIX_REGEX.findAll(window).lastOrNull()
    return m?.groupValues?.getOrNull(1)?.trim().orEmpty()
  }

  internal suspend fun fetchCampusBuildingsFromDictionary(campusCode: String, referer: String): List<JwxsBuildingOption> {
    val dictPath = "/student/teachingResources/freeClassroom/queryCodeTeaBuildingList"
    val raw = runSuspendCatching {
      authedPost(dictPath, referer, mapOf("xqh" to campusCode, "campusNumber" to campusCode), true)
    }.getOrNull()?.takeIf { it.trimStart().startsWith("{") || it.trimStart().startsWith("[") }
      ?: runSuspendCatching {
        authedGet("$dictPath?xqh=$campusCode", referer, true)
      }.getOrNull()
      ?: return emptyList()
    return parseBuildingListJson(raw)
  }

  private suspend fun discoverFreeClassroomEndpoints(): FreeClassroomDiscovery {
    cachedFreeClassroomDiscovery?.let { return it }
    val menuRoutes = discoverMenuRoutes()
    val indexCandidates = LinkedHashSet<String>().apply {
      menuRoutes
        .filter { route ->
          route.path.contains("freeClassroom", ignoreCase = true) ||
            route.path.contains("classroomQuery", ignoreCase = true) ||
            route.title.contains("空闲教室") ||
            route.title.contains("空教室") ||
            route.title.contains("教室查询")
        }
        .forEach { add(it.path) }
      add("/student/teachingResources/freeClassroom/index")
      add("/student/teachingResources/freeClassroomQuery/index")
    }

    for (indexPath in indexCandidates) {
      val res = runSuspendCatching { authedGet(indexPath, "/index", false) }
      val err = res.exceptionOrNull()
      if (err is JwxsSessionExpiredException) {
        clearAllDiscoveryCaches()
        throw err
      }
      val html = res.getOrNull() ?: continue
      val rawEndpoints = (
        JwxsAcademicParser.extractDynamicEndpointUrls(
          html = html,
          pathKeywords = listOf("today", "search", "freeClassroom", "classroom", "query", "jasInfo", "data", "list", "callback", "ajax"),
          basePagePath = indexPath,
        ) + JwxsAcademicParser.extractModuleSubRoutes(html, "/student/teachingResources/freeClassroom/")
      ).distinct().filter { it != indexPath && !it.endsWith("/index", ignoreCase = true) && !isExcludedAcademicSubpath(it) }
      val dynamicEndpoints = rawEndpoints.filterNot(::isFreeClassroomDictionaryEndpoint)
      val dictionaryEndpoints = rawEndpoints.filter(::isFreeClassroomDictionaryEndpoint)
      val campusCatalog = JwxsAcademicParser.extractFreeClassroomCatalog(html)
      val options = JwxsAcademicParser.extractSelectOptions(html) +
        JwxsAcademicParser.extractFreeClassroomIndexCatalog(html)
      val defaultCampusName = JwxsAcademicParser.extractDefaultCampusName(html)
      val allBuildingsSuffix = extractAllBuildingsPositionSuffix(html)
      val found = FreeClassroomDiscovery(
        indexPath = indexPath,
        discoveredEndpoints = dynamicEndpoints,
        dictionaryEndpoints = dictionaryEndpoints,
        selectOptions = options,
        defaultCampusName = defaultCampusName,
        campusCatalog = campusCatalog,
        allBuildingsPositionSuffix = allBuildingsSuffix,
      )
      cachedFreeClassroomDiscovery = found
      return found
    }

    return FreeClassroomDiscovery(
      indexPath = "/student/teachingResources/freeClassroom/index",
      discoveredEndpoints = emptyList(),
      selectOptions = emptyMap(),
    )
  }

  private suspend fun hydrateCampusBuildingsIfNeeded(campusCode: String, referer: String): List<JwxsBuildingOption> {
    if (campusCode.isBlank() || !hydratedCampusCodes.add(campusCode)) {
      return cachedFreeClassroomDiscovery?.campusCatalog?.firstOrNull { it.code == campusCode }?.buildings.orEmpty()
    }
    val fetched = fetchCampusBuildingsFromDictionary(campusCode, referer)
    if (fetched.isEmpty()) return emptyList()
    val cur = cachedFreeClassroomDiscovery
    if (cur != null) {
      val updatedCatalog = if (cur.campusCatalog.any { it.code == campusCode }) {
        cur.campusCatalog.map { c ->
          if (c.code != campusCode) c
          else {
            val merged = LinkedHashMap<String, JwxsBuildingOption>()
            c.buildings.forEach { if (it.code.isNotBlank()) merged[it.name] = it }
            fetched.forEach { merged.putIfAbsent(it.name, it) }
            c.copy(buildings = merged.values.toList())
          }
        }
      } else {
        val name = TiangongUrpClassroomCatalog.defaultCampuses.firstOrNull { it.code == campusCode }?.name ?: campusCode
        cur.campusCatalog + JwxsCampusOption(code = campusCode, name = name, buildings = fetched)
      }
      val extraOptions = fetched.associate { it.name to it.code }
      cachedFreeClassroomDiscovery = cur.copy(
        campusCatalog = updatedCatalog,
        selectOptions = cur.selectOptions + extraOptions,
      )
    }
    return fetched
  }

  private fun parseBuildingListJson(raw: String): List<JwxsBuildingOption> {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return emptyList()
    val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
    val out = LinkedHashMap<String, JwxsBuildingOption>()
    fun JsonObject.str(vararg keys: String): String {
      for (k in keys) {
        val v = (this[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
      }
      return ""
    }
    fun walk(el: JsonElement) {
      when (el) {
        is JsonArray -> el.forEach(::walk)
        is JsonObject -> {
          val idObj = el["id"] as? JsonObject
          val code = el.str("teachingBuildingNumber", "jxlh", "buildingCode", "dm", "code", "value", "id")
            .ifBlank { idObj?.str("teachingBuildingNumber", "jxlh", "code").orEmpty() }
          val name = el.str("teachingBuildingName", "jxlm", "jxlmc", "buildingName", "mc", "name", "text", "label")
          if (code.isNotBlank() && name.isNotBlank() && !name.contains("请选择")) {
            out.putIfAbsent(name, JwxsBuildingOption(code = code, name = name))
          }
          el.entries.forEach { (k, v) ->
            if (k != "id" && (v is JsonArray || v is JsonObject)) walk(v)
          }
        }
        else -> Unit
      }
    }
    walk(root)
    return out.values.toList()
  }

  private fun isFreeClassroomDictionaryEndpoint(path: String): Boolean =
    FREE_CLASSROOM_DICT_TOKENS.any { path.contains(it, ignoreCase = true) }

  private fun buildTodayQueryPath(
    ep: String,
    campusCode: String,
    campusName: String,
    buildingCode: String,
  ): String {
    if (campusCode.isBlank() && buildingCode.isBlank()) return ep
    val builder = "$normalizedBase$ep".toHttpUrlOrNull()?.newBuilder() ?: return ep
    if (campusCode.isNotBlank()) builder.addQueryParameter("xqh", campusCode)
    if (campusName.isNotBlank()) builder.addQueryParameter("xqm", campusName)
    if (buildingCode.isNotBlank()) builder.addQueryParameter("jxlh", buildingCode)
    val built = builder.build()
    return built.encodedPath + (built.encodedQuery?.let { "?$it" }.orEmpty())
  }

  private fun resolveOptionCode(options: Map<String, String>, keyword: String): String {
    val q = keyword.trim()
    if (q.isBlank() || options.isEmpty()) return ""
    options.entries.firstOrNull { it.key.equals(q, ignoreCase = true) }?.let { return it.value }
    options.entries.firstOrNull { it.key.contains(q, ignoreCase = true) }?.let { return it.value }
    return ""
  }

  private suspend fun executeTodayRequest(block: suspend () -> String): Result<String> =
    todayRequestMutex.withLock {
      val backoffMs = longArrayOf(750L, 1500L)
      for (attempt in 0..backoffMs.size) {
        val elapsed = System.currentTimeMillis() - lastTodayRequestFinishedMs
        if (lastTodayRequestFinishedMs > 0L && elapsed in 0 until TODAY_MIN_REQUEST_GAP_MS) {
          delay(TODAY_MIN_REQUEST_GAP_MS - elapsed)
        }
        val res = runSuspendCatching { block() }
        lastTodayRequestFinishedMs = System.currentTimeMillis()
        val body = res.getOrNull() ?: return@withLock res
        if (!isUrpRateLimitedResponse(body)) {
          return@withLock res
        }
        if (attempt < backoffMs.size) {
          delay(backoffMs[attempt])
        }
      }
      Result.failure(IOException("教务系统空教室查询过于频繁（status 203），请稍等 1–2 秒后重试"))
    }

  private fun isUrpRateLimitedResponse(body: String): Boolean {
    val trimmed = body.trimStart()
    if (!trimmed.startsWith("{") || trimmed.length > 4096) return false
    if (URP_STATUS_203_REGEX.containsMatchIn(trimmed)) return true
    return trimmed.contains("\"status\"", ignoreCase = true) &&
      (trimmed.contains("频繁") || trimmed.contains("稍后") || trimmed.contains("重复提交"))
  }

  private fun extractPeriodsFromMask(mask: String): Set<Int> = buildSet {
    mask.forEachIndexed { idx, ch -> if (ch == '1' && idx < 10) add(idx + 1) }
  }

  private fun filterParsedTodayRoomsByPeriod(
    allRooms: List<JwxsFreeClassroom>,
    startPeriod: Int,
    endPeriod: Int,
  ): List<JwxsFreeClassroom> {
    if (allRooms.isEmpty() || startPeriod !in 1..10 || endPeriod !in startPeriod..10) return allRooms
    val allDetected = allRooms.flatMapTo(HashSet()) { extractPeriodsFromMask(it.freePeriodsMask) }
    if (allDetected.size < 2) return allRooms
    val requested = (startPeriod..endPeriod).toSet()
    val overlapping = requested.intersect(allDetected)
    if (overlapping.isEmpty()) return emptyList()
    return allRooms.filter { room ->
      val pSet = extractPeriodsFromMask(room.freePeriodsMask)
      overlapping.all { it in pSet }
    }
  }

  private fun filterCachedTodayRooms(
    snapshot: TodayCampusSnapshot,
    requestedPeriods: Set<Int>,
    buildingKeyword: String,
  ): List<JwxsFreeClassroom> {
    val overlapping = requestedPeriods.intersect(snapshot.availablePeriods)
    if (snapshot.availablePeriods.size >= 2 && requestedPeriods.isNotEmpty() && overlapping.isEmpty()) {
      return emptyList()
    }
    return snapshot.rooms.filter { room ->
      val buildingMatch = buildingKeyword.isBlank() ||
        room.buildingName.equals(buildingKeyword, ignoreCase = true) ||
        room.buildingName.contains(buildingKeyword, ignoreCase = true) ||
        room.displayName.contains(buildingKeyword, ignoreCase = true)
      if (!buildingMatch) return@filter false
      if (snapshot.availablePeriods.size < 2 || overlapping.isEmpty()) return@filter true
      val pSet = extractPeriodsFromMask(room.freePeriodsMask)
      overlapping.all { it in pSet }
    }
  }

  private companion object {
    const val TODAY_SNAPSHOT_TTL_MS = 12L * 60_000L
    const val TODAY_MIN_REQUEST_GAP_MS = 380L
    val URP_STATUS_203_REGEX = Regex("""(?i)["']status["']\s*:\s*["']?203["']?""")
    val ALL_BUILDINGS_VAL_SUFFIX_REGEX = Regex("""(?:var\s+)?val\s*=\s*v\.campusNumber\s*\+\s*["']([^"']*)["']""")
    val FREE_CLASSROOM_DICT_TOKENS = listOf(
      "queryCode",
      "CampusList",
      "BuildingList",
    )
  }
}
