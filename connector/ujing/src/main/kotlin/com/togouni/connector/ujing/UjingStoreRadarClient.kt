package com.togouni.connector.ujing

import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingModuleType
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore
import com.togouni.core.model.UjingShowerUserStatus
import com.togouni.core.model.UjingStoreDeviceSlot
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingWashMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/**
 * Internal sub-client owning Tiangong 3-subject laundry store radar, store slot queries,
 * QR redirect resolution, washer scanning/modes, and DA shower stores/code activation.
 */
internal class UjingStoreRadarClient(
  private val transport: UjingTransport,
) {
  suspend fun fetchNearStores(
    lat: Double = UjingClient.DEFAULT_LAT,
    lont: Double = UjingClient.DEFAULT_LONT,
    keyword: String = "",
    page: Int = 1,
    size: Int = 20,
    scopeOverride: String? = null,
  ): Result<List<UjingStoreSummary>> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val effectiveScope = scopeOverride?.takeIf { it.isNotBlank() }
        ?: if (keyword.isNotBlank()) "20000" else "2000"
      val params = buildList {
        add("lat" to lat.toString())
        add("lont" to lont.toString())
        add("page" to page.toString())
        add("size" to size.toString())
        add("scope" to effectiveScope)
        add("mode" to UjingClient.APP_CODE_WASHER)
        if (keyword.isNotBlank()) add("keyword" to keyword.trim())
      }
      val url = transport.buildUrl("stores/near", UjingClient.APP_CODE_WASHER, h5 = false, queryParams = params)
      val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true)
      val arr = UjingJsonParser.extractArray(data, "storeList", "list", "stores", "records", "rows", "items")
      arr.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val storeId = obj["storeId"].asStringOrNull() ?: obj["id"].asStringOrNull() ?: return@mapNotNull null
        val storeName = obj["storeName"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: storeId
        val distanceMeters = UjingJsonParser.parseDistanceMeters(obj["distance"], obj["distanceMeters"])
        val subjectObj = obj["serviceSubject"] as? JsonObject
        val subjectId = obj["serviceSubjectId"].asIntOrNull()?.takeIf { it > 0 }
          ?: obj["subjectId"].asIntOrNull()?.takeIf { it > 0 }
          ?: subjectObj?.get("id").asIntOrNull()?.takeIf { it > 0 }
          ?: subjectObj?.get("_id").asIntOrNull()?.takeIf { it > 0 }
          ?: subjectObj?.get("serviceSubjectId").asIntOrNull()?.takeIf { it > 0 }
          ?: 0
        val subjectName = obj["serviceSubjectName"].asStringOrNull()
          ?: obj["subjectName"].asStringOrNull()
          ?: subjectObj?.get("name").asStringOrNull()
          ?: subjectObj?.get("subjectName").asStringOrNull()
          ?: obj["collegeName"].asStringOrNull()
          ?: obj["schoolName"].asStringOrNull()
          ?: ""
        val counts = UjingJsonParser.parseStoreDeviceCounts(obj)
        UjingStoreSummary(
          storeId = storeId,
          storeName = storeName,
          distanceMeters = distanceMeters,
          subjectId = subjectId,
          subjectName = subjectName,
          idleWasherCount = counts.idleWasher,
          totalWasherCount = counts.totalWasher,
          idleDryerCount = counts.idleDryer,
          totalDryerCount = counts.totalDryer,
          deviceTags = counts.tags,
        )
      }
    }
  }

  suspend fun fetchNearStoresAllPages(
    lat: Double = UjingClient.DEFAULT_LAT,
    lont: Double = UjingClient.DEFAULT_LONT,
    keyword: String = "",
    maxPages: Int = 4,
    pageSize: Int = 50,
    scopeOverride: String? = null,
  ): Result<List<UjingStoreSummary>> = withContext(Dispatchers.IO) {
    val merged = LinkedHashMap<String, UjingStoreSummary>()
    var firstError: Throwable? = null
    var anySucceeded = false
    for (page in 1..maxPages.coerceAtLeast(1)) {
      val res = fetchNearStores(lat, lont, keyword, page, pageSize, scopeOverride)
      if (res.isFailure) {
        val err = res.exceptionOrNull()!!
        if (err is UjingSessionExpiredException) return@withContext Result.failure(err)
        if (firstError == null) firstError = err
        break
      }
      anySucceeded = true
      val items = res.getOrDefault(emptyList())
      if (items.isEmpty()) break
      var addedNew = 0
      items.forEach { item ->
        val existing = merged[item.storeId]
        if (existing == null) {
          merged[item.storeId] = item
          addedNew++
        } else {
          merged[item.storeId] = mergeStoreSummary(existing, item)
        }
      }
      if (addedNew == 0 || items.size < 10) break
    }
    if (!anySucceeded) Result.failure(firstError ?: UjingApiException(-1, "获取附近洗衣房失败"))
    else Result.success(merged.values.toList())
  }

  suspend fun fetchCampusRadarStores(
    lat: Double = UjingClient.DEFAULT_LAT,
    lont: Double = UjingClient.DEFAULT_LONT,
  ): Result<List<UjingStoreSummary>> = withContext(Dispatchers.IO) {
    coroutineScope {
      data class RadarSweep(val sweepLat: Double, val sweepLont: Double, val keyword: String, val maxPages: Int, val scope: String)
      val sweeps = listOf(
        RadarSweep(lat, lont, "", maxPages = 3, scope = "5000"),
        RadarSweep(UjingClient.EAST_CAMPUS_LAT, UjingClient.EAST_CAMPUS_LONT, "", maxPages = 4, scope = "5000"),
        RadarSweep(UjingClient.EAST_CAMPUS_LAT, UjingClient.EAST_CAMPUS_LONT, "东苑", maxPages = 3, scope = "20000"),
        RadarSweep(lat, lont, "天津工业大学", maxPages = 2, scope = "20000"),
        RadarSweep(UjingClient.EAST_CAMPUS_LAT, UjingClient.EAST_CAMPUS_LONT, "工大", maxPages = 3, scope = "20000"),
      )
      val concurrencyGuard = Semaphore(permits = 2)
      val results = sweeps.map { sweep ->
        async {
          concurrencyGuard.withPermit {
            fetchNearStoresAllPages(sweep.sweepLat, sweep.sweepLont, sweep.keyword, sweep.maxPages, 50, sweep.scope)
          }
        }
      }.awaitAll()

      val sessionErr = results.firstNotNullOfOrNull { it.exceptionOrNull() as? UjingSessionExpiredException }
      if (sessionErr != null) return@coroutineScope Result.failure(sessionErr)
      if (results.none { it.isSuccess }) {
        return@coroutineScope Result.failure(
          results.firstNotNullOfOrNull { it.exceptionOrNull() } ?: UjingApiException(-1, "获取校园洗衣房列表失败"),
        )
      }

      val merged = LinkedHashMap<String, UjingStoreSummary>()
      results.forEachIndexed { idx, res ->
        if (res.isSuccess) {
          val isPrimaryAnchor = idx == 0
          res.getOrDefault(emptyList()).forEach { candidate ->
            val existing = merged[candidate.storeId]
            merged[candidate.storeId] = if (existing == null) candidate
            else mergeStoreSummary(existing, candidate, preferExistingDistance = !isPrimaryAnchor)
          }
        }
      }
      val allValues = merged.values.toList()
      val tguFiltered = allValues.filter { UjingJsonParser.isTiangongCampusStore(it) }
      val effectiveList = if (tguFiltered.isNotEmpty()) tguFiltered else allValues
      Result.success(
        effectiveList.sortedWith(
          compareBy<UjingStoreSummary>({ if (it.distanceMeters > 0) it.distanceMeters else Int.MAX_VALUE }, { it.storeName }),
        ),
      )
    }
  }

  /**
   * Dual-anchor (West/Center + East Dorms) campus store search.
   * Covers stores under `工大-工大` (such as `东苑1-1-4`) that lie outside a ~1 km radius from West
   * campus, and broadens fine-grained hyphen/digit queries (e.g. `东苑1-1` → `东苑`) when Ujing's
   * server-side search tokenizer returns zero hits.
   */
  suspend fun searchCampusStores(
    keyword: String,
    lat: Double = UjingClient.DEFAULT_LAT,
    lont: Double = UjingClient.DEFAULT_LONT,
    maxPages: Int = 3,
    pageSize: Int = 50,
  ): Result<List<UjingStoreSummary>> = withContext(Dispatchers.IO) {
    val trimmed = keyword.trim()
    if (trimmed.isBlank()) return@withContext fetchCampusRadarStores(lat, lont)
    coroutineScope {
      suspend fun sweepBothAnchors(query: String): List<Result<List<UjingStoreSummary>>> {
        val anchors = buildList {
          add(lat to lont)
          if (kotlin.math.abs(lat - UjingClient.EAST_CAMPUS_LAT) > 0.0005 ||
            kotlin.math.abs(lont - UjingClient.EAST_CAMPUS_LONT) > 0.0005
          ) {
            add(UjingClient.EAST_CAMPUS_LAT to UjingClient.EAST_CAMPUS_LONT)
          }
        }
        val guard = Semaphore(permits = 2)
        return anchors.map { (aLat, aLont) ->
          async {
            guard.withPermit {
              fetchNearStoresAllPages(
                lat = aLat,
                lont = aLont,
                keyword = query,
                maxPages = maxPages,
                pageSize = pageSize,
                scopeOverride = "20000",
              )
            }
          }
        }.awaitAll()
      }

      val primaryResults = sweepBothAnchors(trimmed)
      val sessionErr = primaryResults.firstNotNullOfOrNull { it.exceptionOrNull() as? UjingSessionExpiredException }
      if (sessionErr != null) return@coroutineScope Result.failure(sessionErr)
      if (primaryResults.none { it.isSuccess }) {
        return@coroutineScope Result.failure(
          primaryResults.firstNotNullOfOrNull { it.exceptionOrNull() } ?: UjingApiException(-1, "搜索洗衣房失败"),
        )
      }

      val merged = LinkedHashMap<String, UjingStoreSummary>()
      fun absorb(list: List<Result<List<UjingStoreSummary>>>) {
        list.forEachIndexed { idx, res ->
          if (res.isSuccess) {
            val isPrimaryAnchor = idx == 0
            res.getOrDefault(emptyList()).forEach { candidate ->
              val existing = merged[candidate.storeId]
              merged[candidate.storeId] = if (existing == null) candidate
              else mergeStoreSummary(existing, candidate, preferExistingDistance = !isPrimaryAnchor)
            }
          }
        }
      }
      absorb(primaryResults)

      if (merged.isEmpty()) {
        val broaderPrefix = extractBroaderSearchPrefix(trimmed)
        if (broaderPrefix.isNotBlank() && !broaderPrefix.equals(trimmed, ignoreCase = true)) {
          val fallbackResults = sweepBothAnchors(broaderPrefix)
          val fbSessionErr = fallbackResults.firstNotNullOfOrNull { it.exceptionOrNull() as? UjingSessionExpiredException }
          if (fbSessionErr != null) return@coroutineScope Result.failure(fbSessionErr)
          absorb(fallbackResults)
        }
      }

      val allValues = merged.values.toList()
      val tguFiltered = allValues.filter { UjingJsonParser.isTiangongCampusStore(it) }
      val effectiveList = if (tguFiltered.isNotEmpty()) tguFiltered else allValues
      Result.success(
        effectiveList.sortedWith(
          compareBy<UjingStoreSummary>({ if (it.distanceMeters > 0) it.distanceMeters else Int.MAX_VALUE }, { it.storeName }),
        ),
      )
    }
  }

  private fun extractBroaderSearchPrefix(query: String): String {
    val normalized = query.trim().replace('－', '-').replace('—', '-').replace('–', '-')
    val leading = normalized.takeWhile { ch ->
      !ch.isDigit() && ch != '-' && !ch.isWhitespace()
    }.trim()
    return if (leading.length >= 2) leading else ""
  }

  private fun mergeStoreSummary(
    existing: UjingStoreSummary,
    candidate: UjingStoreSummary,
    preferExistingDistance: Boolean = false,
  ): UjingStoreSummary = existing.copy(
    storeName = existing.storeName.ifBlank { candidate.storeName },
    distanceMeters = when {
      preferExistingDistance && existing.distanceMeters > 0 -> existing.distanceMeters
      existing.distanceMeters > 0 && candidate.distanceMeters > 0 -> minOf(existing.distanceMeters, candidate.distanceMeters)
      existing.distanceMeters > 0 -> existing.distanceMeters
      else -> candidate.distanceMeters
    },
    subjectId = if (existing.subjectId > 0) existing.subjectId else candidate.subjectId,
    subjectName = existing.subjectName.ifBlank { candidate.subjectName },
    idleWasherCount = maxOf(existing.idleWasherCount, candidate.idleWasherCount),
    totalWasherCount = maxOf(existing.totalWasherCount, candidate.totalWasherCount),
    idleDryerCount = maxOf(existing.idleDryerCount, candidate.idleDryerCount),
    totalDryerCount = maxOf(existing.totalDryerCount, candidate.totalDryerCount),
    deviceTags = if (existing.deviceTags.size >= candidate.deviceTags.size) existing.deviceTags else candidate.deviceTags,
  )

  suspend fun resolveQrRedirectUrl(
    qrCode: String,
    allowedRedirectHosts: Set<String> = UjingClient.ALLOWED_QR_REDIRECT_DOMAINS,
  ): String = withContext(Dispatchers.IO) {
    val initial = qrCode.trim()
    val parsed = initial.toHttpUrlOrNull() ?: return@withContext initial
    if (!UjingClient.isAllowedQrRedirectUrl(parsed, allowedRedirectHosts)) return@withContext initial

    val noRedirectClient = transport.httpClient.newBuilder()
      .followRedirects(false)
      .followSslRedirects(false)
      .build()
    var current = initial
    repeat(2) {
      val next = runSuspendCatching {
        val req = Request.Builder().url(current).header("User-Agent", UjingTransport.USER_AGENT).get().build()
        noRedirectClient.newCall(req).awaitResponse().use { resp ->
          val loc = resp.header("Location")?.trim()
          if (resp.code in 300..399 && !loc.isNullOrBlank()) {
            val resolved = resp.request.url.resolve(loc)
            if (resolved != null && UjingClient.isAllowedQrRedirectUrl(resolved, allowedRedirectHosts)) resolved.toString() else null
          } else null
        }
      }.getOrNull() ?: return@withContext current
      if (next == current) return@withContext current
      current = next
    }
    current
  }

  suspend fun fetchStoreDevices(storeId: String): Result<List<UjingStoreDeviceSlot>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val url = transport.buildUrl(
          path = "app/washer/store/info",
          appCode = UjingClient.APP_CODE_WASHER,
          h5 = false,
          queryParams = listOf("storeId" to storeId),
        )
        val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true)
        val items = UjingJsonParser.extractStoreDeviceObjects(data)
        if (items.isNotEmpty()) {
          return@runSuspendCatching items.mapNotNull { obj ->
            val deviceId = obj["deviceId"].asStringOrNull() ?: obj["id"].asStringOrNull() ?: return@mapNotNull null
            val deviceNo = obj["deviceNo"].asStringOrNull() ?: obj["num"].asStringOrNull() ?: obj["number"].asStringOrNull() ?: obj["code"].asStringOrNull() ?: ""
            val deviceName = obj["deviceName"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: if (deviceNo.isNotBlank()) "${deviceNo}号机" else deviceId
            val deviceTypeId = obj["deviceTypeId"].asIntOrNull() ?: obj["firstCategoryId"].asIntOrNull() ?: obj["typeId"].asIntOrNull() ?: 1
            val deviceTypeName = obj["deviceTypeName"].asStringOrNull() ?: obj["firstCategoryName"].asStringOrNull() ?: obj["typeName"].asStringOrNull() ?: obj["categoryName"].asStringOrNull() ?: ""
            val remainMinutes = obj["remainMinutes"].asIntOrNull() ?: obj["remainTime"].asIntOrNull() ?: obj["remainingTime"].asIntOrNull() ?: obj["leftTime"].asIntOrNull() ?: obj["surplusTime"].asIntOrNull() ?: 0
            val isOnline = UjingJsonParser.parseDeviceOnline(obj)
            val isIdle = UjingJsonParser.parseDeviceIdle(obj, isOnline, remainMinutes)
            val macAddress = obj["macAddress"].asStringOrNull() ?: obj["mac"].asStringOrNull() ?: obj["bleMac"].asStringOrNull() ?: ""
            val moduleCode = obj["moduleType"].asIntOrNull() ?: obj["commType"].asIntOrNull()
            UjingStoreDeviceSlot(
              deviceId = deviceId,
              deviceNo = deviceNo,
              deviceName = deviceName,
              deviceTypeId = deviceTypeId,
              deviceTypeName = deviceTypeName,
              isIdle = isIdle,
              isOnline = isOnline,
              remainMinutes = remainMinutes.coerceAtLeast(0),
              macAddress = macAddress,
              moduleType = UjingModuleType.fromCode(moduleCode),
            )
          }
        }
        val tagObjs = UjingJsonParser.extractStoreDeviceTags(data)
        if (tagObjs.isEmpty()) return@runSuspendCatching emptyList()
        coroutineScope {
          tagObjs.mapIndexed { idx, tag ->
            async {
              val reserveInfo = if (tag.deviceTypeId > 0 && tag.idleCount == 0 && tag.totalCount > 0) {
                runSuspendCatching { fetchStoreReserveSummary(storeId, tag.deviceTypeId) }.getOrNull()
              } else null
              val effectiveIdle = (reserveInfo?.first ?: tag.idleCount).coerceAtLeast(0)
              val effectiveTotal = (reserveInfo?.second ?: tag.totalCount).coerceAtLeast(effectiveIdle)
              val waitMinutes = (reserveInfo?.third ?: tag.waitMinutes).coerceAtLeast(0)
              UjingStoreDeviceSlot(
                deviceId = "tag_${storeId}_${tag.deviceTypeId}_$idx",
                deviceNo = "$effectiveIdle/$effectiveTotal",
                deviceName = tag.deviceTypeName.ifBlank { "洗衣设备" },
                deviceTypeId = tag.deviceTypeId,
                deviceTypeName = tag.deviceTypeName.ifBlank { "洗衣设备" },
                isIdle = effectiveIdle > 0,
                isOnline = effectiveTotal > 0,
                remainMinutes = if (effectiveIdle == 0) waitMinutes else 0,
                idleCount = effectiveIdle,
                totalCount = effectiveTotal,
              )
            }
          }.awaitAll()
        }
      }
    }

  private suspend fun fetchStoreReserveSummary(storeId: String, deviceTypeId: Int): Triple<Int?, Int?, Int> {
    val url = transport.buildUrl(
      path = "devices/reserve",
      appCode = UjingClient.APP_CODE_WASHER,
      h5 = false,
      queryParams = listOf("storeId" to storeId, "deviceTypeId" to deviceTypeId.toString()),
    )
    val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true)
    val firstEntry = (data as? JsonObject)?.get("devices")?.let { it as? JsonArray }?.firstOrNull() as? JsonObject
      ?: return Triple(null, null, 0)
    val deviceObj = (firstEntry["device"] as? JsonObject) ?: firstEntry
    val free = deviceObj["free"].asIntOrNull() ?: deviceObj["idleNum"].asIntOrNull()
    val total = deviceObj["total"].asIntOrNull() ?: deviceObj["totalNum"].asIntOrNull()
    val wait = deviceObj["waitTime"].asIntOrNull() ?: deviceObj["waitMinutes"].asIntOrNull() ?: 0
    return Triple(free, total, wait.coerceAtLeast(0))
  }

  suspend fun scanWasher(qrCode: String): Result<UjingDevice> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val trimmed = qrCode.trim()
      require(trimmed.isNotBlank()) { "二维码不能为空" }
      val payload = buildJsonObject { put("qrCode", trimmed) }
      val url = transport.buildUrl("devices/scanWasherCode", UjingClient.APP_CODE_WASHER, h5 = false)
      val data = transport.executePost(url = url, appCode = UjingClient.APP_CODE_WASHER, body = payload, h5 = false, requireAuth = true)
      val rootObj = data as? JsonObject ?: throw UjingApiException(-1, "扫码响应格式异常")
      val obj = (rootObj["result"] as? JsonObject) ?: rootObj
      val deviceId = obj["deviceId"].asStringOrNull() ?: obj["id"].asStringOrNull() ?: throw UjingApiException(-1, "扫码未返回设备 ID")
      val storeName = obj["storeName"].asStringOrNull().orEmpty()
      val deviceName = obj["deviceName"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: ""
      val label = when {
        storeName.isNotBlank() && deviceName.isNotBlank() && !deviceName.contains(storeName) -> "$storeName · $deviceName"
        deviceName.isNotBlank() -> deviceName
        storeName.isNotBlank() -> storeName
        else -> "U 净洗衣机"
      }
      val createOrderEnabled = obj["createOrderEnabled"].asBooleanOrNull() ?: true
      val reason = obj["reason"].asStringOrNull() ?: obj["statusText"].asStringOrNull() ?: if (createOrderEnabled) "空闲可用" else "设备暂不可下单"
      UjingDevice(
        deviceId = deviceId,
        qrCode = trimmed,
        label = label,
        serviceCategory = UjingServiceCategory.WASHER,
        storeId = obj["storeId"].asStringOrNull().orEmpty(),
        macAddress = obj["macAddress"].asStringOrNull() ?: obj["mac"].asStringOrNull() ?: obj["bleMac"].asStringOrNull() ?: "",
        moduleType = UjingModuleType.fromCode(obj["moduleType"].asIntOrNull()),
        deviceTypeId = obj["deviceTypeId"].asIntOrNull() ?: obj["firstCategoryId"].asIntOrNull() ?: 0,
        createOrderEnabled = createOrderEnabled,
        statusText = reason,
        updatedAtEpochMs = transport.clockMs(),
      )
    }
  }

  suspend fun fetchWasherProgramDetail(deviceId: String): Result<UjingWasherProgramDetail> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val url = transport.buildUrl(
          path = "app/washer/devices/program/info",
          appCode = UjingClient.APP_CODE_WASHER,
          h5 = false,
          queryParams = listOf("deviceId" to deviceId),
        )
        val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_WASHER, h5 = false, requireAuth = true)
        val rootObj = data as? JsonObject
        val arr = UjingJsonParser.extractArray(data, "deviceWashModel", "programList", "programs", "workModels", "list", "models")
        val modes = arr.mapNotNull { elem ->
          val obj = elem as? JsonObject ?: return@mapNotNull null
          if (obj["hide"].asBooleanOrNull() == true || obj["hide"].asIntOrNull() == 1) return@mapNotNull null
          val workModelId = obj["workModelId"].asStringOrNull() ?: obj["id"].asStringOrNull() ?: obj["programId"].asStringOrNull() ?: return@mapNotNull null
          val name = obj["workModelName"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: obj["programName"].asStringOrNull() ?: "洗涤模式"
          val time = obj["time"].asIntOrNull() ?: obj["duration"].asIntOrNull() ?: obj["durationMinutes"].asIntOrNull() ?: obj["workTime"].asIntOrNull() ?: 0
          val basePrice = obj["basePrice"].asLongFenOrNull() ?: obj["price"].asLongFenOrNull() ?: obj["originPrice"].asLongFenOrNull() ?: 0L
          val promoPrice = obj["promotionPrice"].asLongFenOrNull() ?: obj["discountPrice"].asLongFenOrNull() ?: 0L
          val isDefault = obj["isDefault"].asBooleanOrNull() ?: (obj["isDefault"].asIntOrNull() == 1)
          UjingWashMode(workModelId, name, time, basePrice, promoPrice, isDefault)
        }
        UjingWasherProgramDetail(
          deviceId = rootObj?.get("deviceId").asStringOrNull().orEmpty().ifBlank { deviceId },
          deviceNo = rootObj?.get("deviceNo").asStringOrNull().orEmpty(),
          deviceTypeId = rootObj?.get("deviceTypeId").asIntOrNull() ?: 0,
          deviceTypeName = rootObj?.get("deviceTypeName").asStringOrNull().orEmpty(),
          storeId = rootObj?.get("storeId").asStringOrNull().orEmpty(),
          storeName = rootObj?.get("storeName").asStringOrNull().orEmpty(),
          macAddress = rootObj?.get("macAddress").asStringOrNull().orEmpty(),
          moduleType = UjingModuleType.fromCode(rootObj?.get("moduleType").asIntOrNull()),
          washerType = rootObj?.get("type").asIntOrNull()?.takeIf { it > 0 } ?: 1,
          serviceSubjectId = rootObj?.get("serviceSubjectId").asIntOrNull() ?: 0,
          modes = modes,
        )
      }
    }

  suspend fun fetchShowerStores(subjectId: Int): Result<Pair<String, List<UjingShowerStore>>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
        val url = transport.buildUrl(
          path = "shower/serviceSubject/store",
          appCode = UjingClient.APP_CODE_SHOWER,
          h5 = false,
          queryParams = listOf("serviceSubjectId" to effectiveSubjectId.toString()),
        )
        val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_SHOWER, h5 = false, requireAuth = true)
        val obj = data as? JsonObject
        val latestStoreId = obj?.get("latestStoreId").asStringOrNull()
          ?: obj?.get("lastStoreId").asStringOrNull()
          ?: obj?.get("defaultStoreId").asStringOrNull()
          ?: ""
        val arr = UjingJsonParser.extractArray(data, "stores", "storeList", "list", "records")
        val stores = arr.mapNotNull { elem ->
          val item = elem as? JsonObject ?: return@mapNotNull null
          val id = item["storeId"].asStringOrNull() ?: item["id"].asStringOrNull() ?: return@mapNotNull null
          UjingShowerStore(
            storeId = id,
            storeName = item["storeName"].asStringOrNull() ?: item["name"].asStringOrNull() ?: id,
            freeCount = item["free"].asIntOrNull() ?: item["freeCount"].asIntOrNull() ?: 0,
            busyCount = item["busy"].asIntOrNull() ?: item["busyCount"].asIntOrNull() ?: 0,
            faultCount = item["fault"].asIntOrNull() ?: item["faultCount"].asIntOrNull() ?: 0,
          )
        }
        latestStoreId to stores
      }
    }

  suspend fun fetchShowerRealtime(storeId: String): Result<UjingShowerStore> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val url = transport.buildUrl(
          path = "shower/store/realtime",
          appCode = UjingClient.APP_CODE_SHOWER,
          h5 = false,
          queryParams = listOf("storeId" to storeId),
        )
        val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_SHOWER, h5 = false, requireAuth = true)
        val obj = data as? JsonObject ?: JsonObject(emptyMap())
        UjingShowerStore(
          storeId = obj["storeId"].asStringOrNull() ?: storeId,
          storeName = obj["storeName"].asStringOrNull() ?: obj["name"].asStringOrNull() ?: "",
          freeCount = obj["free"].asIntOrNull() ?: obj["freeCount"].asIntOrNull() ?: obj["idle"].asIntOrNull() ?: 0,
          busyCount = obj["busy"].asIntOrNull() ?: obj["busyCount"].asIntOrNull() ?: obj["using"].asIntOrNull() ?: 0,
          faultCount = obj["fault"].asIntOrNull() ?: obj["faultCount"].asIntOrNull() ?: obj["errorCount"].asIntOrNull() ?: 0,
        )
      }
    }

  suspend fun fetchShowerUserStatus(subjectId: Int): Result<UjingShowerUserStatus> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
        val url = transport.buildUrl(
          path = "shower/user/status",
          appCode = UjingClient.APP_CODE_SHOWER,
          h5 = false,
          queryParams = listOf("serviceSubjectId" to effectiveSubjectId.toString()),
        )
        val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_SHOWER, h5 = false, requireAuth = true)
        val obj = data as? JsonObject ?: JsonObject(emptyMap())
        UjingShowerUserStatus(
          status = obj["status"].asIntOrNull() ?: 0,
          activeCode8 = obj["code"].asStringOrNull() ?: obj["activeCode"].asStringOrNull() ?: obj["showerCode"].asStringOrNull() ?: obj["code8"].asStringOrNull() ?: "",
          ttlSeconds = obj["ttl"].asIntOrNull() ?: obj["ttlSeconds"].asIntOrNull() ?: obj["remainTime"].asIntOrNull() ?: obj["leftTime"].asIntOrNull() ?: 0,
          minHours = UjingJsonParser.normalizeHours(obj["codeMinHours"].asIntOrNull() ?: obj["minHours"].asIntOrNull() ?: obj["minTime"].asIntOrNull(), 1),
          defaultHours = UjingJsonParser.normalizeHours(obj["codeDefaultHours"].asIntOrNull() ?: obj["defaultHours"].asIntOrNull() ?: obj["defaultTime"].asIntOrNull(), 2),
          maxHours = UjingJsonParser.normalizeHours(obj["codeMaxHours"].asIntOrNull() ?: obj["maxHours"].asIntOrNull() ?: obj["maxTime"].asIntOrNull(), 4),
          latestStoreId = obj["latestStoreId"].asStringOrNull() ?: obj["storeId"].asStringOrNull() ?: "",
          rechargeBalanceFen = obj["rechargeBalance"].asLongFenOrNull(),
        )
      }
    }

  suspend fun getShowerCode(subjectId: Int): Result<String> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
      val url = transport.buildUrl(
        path = "shower/showerCode",
        appCode = UjingClient.APP_CODE_SHOWER,
        h5 = false,
        queryParams = listOf("serviceSubjectId" to effectiveSubjectId.toString()),
      )
      when (val data = transport.executeGet(url = url, appCode = UjingClient.APP_CODE_SHOWER, h5 = false, requireAuth = true)) {
        is JsonPrimitive -> data.contentOrNull.orEmpty()
        is JsonObject -> data["code"].asStringOrNull() ?: data["showerCode"].asStringOrNull() ?: ""
        else -> ""
      }
    }
  }

  suspend fun createOrUpdateShowerCode(subjectId: Int, code6: String, isUpdate: Boolean): Result<Unit> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
        val trimmed = code6.trim().take(6)
        require(trimmed.isNotBlank()) { "洗浴密码不能为空" }
        val payload = buildJsonObject {
          put("serviceSubjectId", effectiveSubjectId)
          put("code", trimmed)
        }
        val endpoint = if (isUpdate) "shower/showerCode/update" else "shower/showerCode/create"
        val url = transport.buildUrl(endpoint, UjingClient.APP_CODE_SHOWER, h5 = false)
        transport.executePost(url = url, appCode = UjingClient.APP_CODE_SHOWER, body = payload, h5 = false, requireAuth = true)
        Unit
      }
    }

  suspend fun activateShowerCode(subjectId: Int, storeId: String, code8: String, hours: Int): Result<UjingShowerActivationResult> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
        val activateSeconds = hours.coerceAtLeast(1) * 3600
        val payload = buildJsonObject {
          put("serviceSubjectId", effectiveSubjectId.toString())
          put("storeId", storeId)
          put("code", code8.trim())
          put("activateTime", activateSeconds)
          put("force", 1)
        }
        val url = transport.buildUrl("shower/showerCode/activate", UjingClient.APP_CODE_SHOWER, h5 = false)
        val data = transport.executePost(url = url, appCode = UjingClient.APP_CODE_SHOWER, body = payload, h5 = false, requireAuth = true)
        val obj = data as? JsonObject
        UjingShowerActivationResult(
          activeCode8 = obj?.get("code").asStringOrNull() ?: obj?.get("activeCode").asStringOrNull() ?: code8.trim(),
          ttlSeconds = obj?.get("ttl").asIntOrNull() ?: obj?.get("ttlSeconds").asIntOrNull() ?: activateSeconds,
          storeId = obj?.get("storeId").asStringOrNull() ?: storeId,
        )
      }
    }

  suspend fun cancelShowerCode(subjectId: Int, storeId: String, code8: String): Result<Unit> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        val effectiveSubjectId = subjectId.takeIf { it > 0 } ?: UjingClient.DEFAULT_SUBJECT_ID
        require(storeId.isNotBlank()) { "取消洗浴激活必须提供门店 ID" }
        val payload = buildJsonObject {
          put("serviceSubjectId", effectiveSubjectId.toString())
          put("storeId", storeId)
          put("code", code8.trim())
        }
        val url = transport.buildUrl("shower/showerCode/cancel", UjingClient.APP_CODE_SHOWER, h5 = false)
        transport.executePost(url = url, appCode = UjingClient.APP_CODE_SHOWER, body = payload, h5 = false, requireAuth = true)
        Unit
      }
    }
}
