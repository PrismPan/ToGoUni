package com.togouni.connector.parcel

import com.togouni.core.data.CampusHubStore
import com.togouni.core.model.CampusConnectorContract
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelParseCandidate
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.ParcelWaybillStatus
import com.togouni.core.model.protocol.ParcelPickupParser
import com.togouni.core.model.protocol.ParcelTrackingParser
import java.util.Locale

data class ParcelIngestResult(
  val addedCount: Int,
  val skippedArchivedCount: Int,
  val duplicatePendingCount: Int,
  val linkedWaybillCount: Int,
)

data class ParcelBatchRefreshResult(
  val totalCount: Int,
  val succeededCount: Int,
  val needsPhoneCount: Int,
  val webFallbackCount: Int,
  val failedCount: Int,
)

/**
 * Pure on-device coordinator for ParcelHub: manages offline pickup-code ingestion,
 * archive-aware anti-backflow deduplication, waybill tracking records, and ConnectorHealth.
 * Zero raw pickup codes, phone numbers, or PII are ever emitted into health summaries or logs.
 */
class ParcelCoordinator(
  private val store: CampusHubStore,
  private val trackingClient: ParcelTrackingClient? = null,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) : CampusConnectorContract {

  override val descriptor: CampusConnectorDescriptor = CampusConnectorDescriptor(
    id = CampusConnectorId.PARCEL,
    title = "快递聚合",
    subtitle = "三平台官方身份码 · 端侧取件码看板 · 运单物流",
    supportsOfflineCache = true,
    requiresCleartextHttp = false,
    phaseTag = "V2.0",
  )

  override suspend fun probeHealth(): ConnectorHealth {
    val pickups = store.getParcelPickupItemsOnce()
    val waybills = store.getParcelWaybillsOnce()
    val pendingCount = pickups.count { it.status == ParcelPickupStatus.PENDING }
    val activeWaybills = waybills.count { !it.isArchived }
    val summary = when {
      pendingCount > 0 && activeWaybills > 0 -> "$pendingCount 件待取 · $activeWaybills 条在途运单"
      pendingCount > 0 -> "$pendingCount 件待取快递"
      activeWaybills > 0 -> "$activeWaybills 条在途运单 · 无待取件"
      else -> "端侧取件码看板就绪 · 无待取件"
    }
    val health = ConnectorHealth(
      id = CampusConnectorId.PARCEL,
      displayName = "快递聚合",
      status = ConnectorStatus.HEALTHY,
      summary = summary,
      lastSyncedEpochMs = clockMs(),
    )
    store.updateHealth(health)
    return health
  }

  /**
   * Parses SMS / notification / clipboard text and inserts new pending pickup items.
   * Respects archive anti-backflow: codes already marked PICKED_UP or ARCHIVED are not resurrected.
   */
  suspend fun ingestFromText(
    rawText: String,
    sourcePlatform: ParcelPlatform = ParcelPlatform.MANUAL,
  ): ParcelIngestResult {
    val candidates = ParcelPickupParser.parseSmsOrClipboard(rawText, defaultPlatform = sourcePlatform)
    return ingestCandidates(candidates)
  }

  private suspend fun ingestCandidates(
    candidates: List<ParcelParseCandidate>,
  ): ParcelIngestResult {
    if (candidates.isEmpty()) {
      return ParcelIngestResult(0, 0, 0, 0)
    }

    val now = clockMs()
    val existing = store.getParcelPickupItemsOnce()
    val existingByCode = existing.associateBy { it.pickupCode.uppercase(Locale.ROOT) }
    val existingWaybills = store.getParcelWaybillsOnce().associateBy { it.waybillNumber.uppercase(Locale.ROOT) }

    val toInsert = mutableListOf<ParcelPickupItem>()
    var skippedArchived = 0
    var duplicatePending = 0
    var linkedWaybills = 0

    for (cand in candidates) {
      val codeKey = cand.pickupCode.uppercase(Locale.ROOT)
      val current = existingByCode[codeKey]
      if (current != null) {
        if (current.status != ParcelPickupStatus.PENDING) {
          skippedArchived++
        } else {
          duplicatePending++
          // Enrich missing waybill/station info on existing pending item without unnecessary DB rewrites
          val enriched = current.copy(
            stationName = if (current.stationName == "校园驿站" && cand.stationName != "校园驿站") {
              cand.stationName
            } else {
              current.stationName
            },
            campusZone = current.campusZone.ifBlank { cand.campusZone },
            waybillNumber = current.waybillNumber.ifBlank { cand.waybillNumber },
            carrierCode = current.carrierCode.ifBlank {
              cand.carrier.takeIf { it != ParcelCarrier.UNKNOWN }?.code.orEmpty()
            },
          )
          if (enriched != current) {
            toInsert += enriched.copy(updatedAtEpochMs = now)
          }
        }
        continue
      }

      val id = buildPickupId(cand.pickupCode, cand.stationName)
      toInsert += ParcelPickupItem(
        id = id,
        pickupCode = cand.pickupCode,
        stationName = cand.stationName,
        campusZone = cand.campusZone,
        platform = cand.platform,
        waybillNumber = cand.waybillNumber,
        carrierCode = cand.carrier.takeIf { it != ParcelCarrier.UNKNOWN }?.code.orEmpty(),
        note = "",
        status = ParcelPickupStatus.PENDING,
        pinned = false,
        receivedAtEpochMs = now,
        pickedUpAtEpochMs = null,
        updatedAtEpochMs = now,
      )

      if (cand.waybillNumber.isNotBlank() && cand.waybillNumber.uppercase(Locale.ROOT) !in existingWaybills) {
        store.upsertParcelWaybill(
          ParcelWaybill(
            waybillNumber = cand.waybillNumber.uppercase(Locale.ROOT),
            carrier = cand.carrier,
            platform = cand.platform,
            label = cand.stationName,
            pickupCode = cand.pickupCode,
            stationName = cand.stationName,
            status = ParcelWaybillStatus.AT_STATION,
            latestSummary = "已到达 ${cand.stationName}",
            eventsJson = "[]",
            isArchived = false,
            lastCheckedAtEpochMs = now,
            updatedAtEpochMs = now,
          ),
        )
        linkedWaybills++
      }
    }

    if (toInsert.isNotEmpty()) {
      store.upsertParcelPickupItems(toInsert)
    }
    probeHealth()

    val addedCount = toInsert.count { it.pickupCode.uppercase(Locale.ROOT) !in existingByCode }
    return ParcelIngestResult(
      addedCount = addedCount,
      skippedArchivedCount = skippedArchived,
      duplicatePendingCount = duplicatePending,
      linkedWaybillCount = linkedWaybills,
    )
  }

  suspend fun addManualPickup(
    rawCode: String,
    stationName: String = "",
    campusZone: String = "",
    waybillNumber: String = "",
    note: String = "",
  ): ParcelPickupItem? {
    val cand = ParcelPickupParser.parseManualInput(
      rawCode = rawCode,
      stationName = stationName,
      campusZone = campusZone,
      waybillNumber = waybillNumber,
      platform = ParcelPlatform.MANUAL,
    ) ?: return null

    val now = clockMs()
    val item = ParcelPickupItem(
      id = buildPickupId(cand.pickupCode, cand.stationName),
      pickupCode = cand.pickupCode,
      stationName = cand.stationName,
      campusZone = cand.campusZone,
      platform = ParcelPlatform.MANUAL,
      waybillNumber = cand.waybillNumber,
      carrierCode = cand.carrier.takeIf { it != ParcelCarrier.UNKNOWN }?.code.orEmpty(),
      note = note.trim().take(60),
      status = ParcelPickupStatus.PENDING,
      pinned = false,
      receivedAtEpochMs = now,
      pickedUpAtEpochMs = null,
      updatedAtEpochMs = now,
    )
    store.upsertParcelPickupItem(item)
    probeHealth()
    return item
  }

  suspend fun markPickedUp(id: String) {
    val now = clockMs()
    store.updateParcelPickupStatus(
      id = id,
      status = ParcelPickupStatus.PICKED_UP,
      pickedUpAtEpochMs = now,
      updatedAtEpochMs = now,
    )
    probeHealth()
  }

  suspend fun restoreToPending(id: String) {
    store.updateParcelPickupStatus(
      id = id,
      status = ParcelPickupStatus.PENDING,
      pickedUpAtEpochMs = null,
      updatedAtEpochMs = clockMs(),
    )
    probeHealth()
  }

  suspend fun setPinned(id: String, pinned: Boolean) {
    store.updateParcelPickupPinned(id = id, pinned = pinned, updatedAtEpochMs = clockMs())
  }

  suspend fun deletePickup(id: String) {
    store.deleteParcelPickupItem(id)
    probeHealth()
  }

  suspend fun addWaybillFromInput(
    rawInput: String,
    label: String = "",
    platform: ParcelPlatform = ParcelPlatform.MANUAL,
  ): ParcelWaybill? {
    val waybillNo = ParcelPickupParser.extractWaybillNumber(rawInput) ?: return null
    val carrier = ParcelPickupParser.inferCarrier(waybillNo, "$rawInput $label")
    val now = clockMs()
    val item = ParcelWaybill(
      waybillNumber = waybillNo,
      carrier = carrier,
      platform = platform,
      label = label.trim().take(48).ifBlank { carrier.displayName },
      pickupCode = "",
      stationName = "",
      status = ParcelWaybillStatus.UNKNOWN,
      latestSummary = "点击查询最新轨迹",
      eventsJson = "[]",
      isArchived = false,
      lastCheckedAtEpochMs = 0L,
      updatedAtEpochMs = now,
    )
    store.upsertParcelWaybill(item)
    probeHealth()
    return item
  }

  suspend fun setWaybillArchived(waybillNumber: String, archived: Boolean) {
    val existing = store.getParcelWaybillsOnce().firstOrNull { it.waybillNumber == waybillNumber } ?: return
    val restoredStatus = if (!archived && existing.status == ParcelWaybillStatus.SIGNED) {
      val validEvents = ParcelTrackingParser.decodeEvents(existing.eventsJson)
        .filterNot { ParcelTrackingParser.isNoResultPlaceholder(it.description) }
      if (validEvents.isEmpty()) {
        ParcelWaybillStatus.UNKNOWN
      } else {
        ParcelTrackingParser.inferWaybillStatus(null, validEvents)
      }
    } else {
      existing.status
    }
    store.upsertParcelWaybill(
      existing.copy(
        isArchived = archived,
        status = if (archived) ParcelWaybillStatus.SIGNED else restoredStatus,
        updatedAtEpochMs = clockMs(),
      ),
    )
    probeHealth()
  }

  suspend fun deleteWaybill(waybillNumber: String) {
    store.deleteParcelWaybill(waybillNumber)
    probeHealth()
  }

  suspend fun updateWaybillCarrier(waybillNumber: String, carrier: ParcelCarrier): ParcelWaybill? {
    val existing = store.getParcelWaybillsOnce().firstOrNull { it.waybillNumber == waybillNumber } ?: return null
    val updatedLabel = if (existing.label.isBlank() || existing.label == existing.carrier.displayName) {
      carrier.displayName
    } else {
      existing.label
    }
    val updated = existing.copy(
      carrier = carrier,
      label = updatedLabel,
      updatedAtEpochMs = clockMs(),
    )
    store.upsertParcelWaybill(updated)
    return updated
  }

  /**
   * Queries latest tracking events for [waybillNumber] via [trackingClient] and persists the result
   * into Room. Preserves previously cached events on failure or verification prompts (SWR).
   */
  suspend fun refreshWaybillTracking(
    waybillNumber: String,
    carrierOverride: ParcelCarrier? = null,
    phoneLast4: String = "",
  ): ParcelTrackingResult {
    val existing = store.getParcelWaybillsOnce().firstOrNull { it.waybillNumber == waybillNumber }
      ?: return ParcelTrackingResult(
        fetchStatus = ParcelTrackingFetchStatus.NO_DATA,
        userHint = "未找到该运单记录",
      )

    val effectiveCarrier = carrierOverride?.takeIf { it != ParcelCarrier.UNKNOWN } ?: existing.carrier
    val client = trackingClient
      ?: return ParcelTrackingResult(
        fetchStatus = ParcelTrackingFetchStatus.NETWORK_ERROR,
        resolvedCarrier = effectiveCarrier,
        userHint = "轨迹查询客户端未初始化",
      )

    val result = client.queryTracking(
      waybillNumber = existing.waybillNumber,
      carrierHint = effectiveCarrier,
      phoneLast4 = phoneLast4,
    )

    val now = clockMs()
    val resolvedCarrier = result.resolvedCarrier.takeIf { it != ParcelCarrier.UNKNOWN } ?: effectiveCarrier
    val updatedLabel = if (existing.label.isBlank() || existing.label == existing.carrier.displayName) {
      resolvedCarrier.displayName
    } else {
      existing.label
    }
    val validCachedEvents = ParcelTrackingParser.decodeEvents(existing.eventsJson)
      .filterNot { ParcelTrackingParser.isNoResultPlaceholder(it.description) }
    val hadCachedEvents = validCachedEvents.isNotEmpty()

    val updated = if (result.fetchStatus == ParcelTrackingFetchStatus.SUCCESS && result.events.isNotEmpty()) {
      val arrivalCandidate = ParcelTrackingParser.extractArrivalPickupCandidate(existing, result.events)
      val arrivalStation = arrivalCandidate?.stationName
        ?.takeIf { it.isNotBlank() && it != "校园驿站" }
        ?: ParcelTrackingParser.extractArrivalStationName(result.events)
      existing.copy(
        carrier = resolvedCarrier,
        label = updatedLabel,
        status = result.waybillStatus,
        latestSummary = result.latestSummary.ifBlank { existing.latestSummary },
        eventsJson = ParcelTrackingParser.encodeEvents(result.events),
        pickupCode = existing.pickupCode.ifBlank { arrivalCandidate?.pickupCode.orEmpty() },
        stationName = existing.stationName.ifBlank { arrivalStation },
        lastCheckedAtEpochMs = now,
        updatedAtEpochMs = now,
      )
    } else {
      val healedStatus = if (!hadCachedEvents && !existing.isArchived) {
        ParcelWaybillStatus.UNKNOWN
      } else {
        existing.status
      }
      existing.copy(
        carrier = resolvedCarrier,
        label = updatedLabel,
        status = healedStatus,
        eventsJson = if (hadCachedEvents) existing.eventsJson else "[]",
        latestSummary = if (hadCachedEvents) {
          existing.latestSummary
        } else {
          result.userHint.ifBlank { "暂无物流信息（可能刚发货尚未揽收）" }
        },
        lastCheckedAtEpochMs = now,
        updatedAtEpochMs = now,
      )
    }

    store.upsertParcelWaybill(updated)
    probeHealth()
    return result.copy(resolvedCarrier = resolvedCarrier)
  }

  /**
   * Ingests real tracking data captured by the 1dp silent Baidu Mobile WebView extractor
   * (`json` from `wise_express` or `dom` fallback from the rendered official express card)
   * and persists it into Room with the same SWR, arrival-pickup extraction, and health updates.
   */
  suspend fun ingestWebCapturedTracking(
    waybillNumber: String,
    payloadType: String,
    rawPayload: String,
    carrierOverride: ParcelCarrier? = null,
  ): ParcelTrackingResult {
    val existing = store.getParcelWaybillsOnce().firstOrNull { it.waybillNumber == waybillNumber }
      ?: return ParcelTrackingResult(
        fetchStatus = ParcelTrackingFetchStatus.NO_DATA,
        userHint = "未找到该运单记录",
      )

    val effectiveCarrier = carrierOverride?.takeIf { it != ParcelCarrier.UNKNOWN } ?: existing.carrier
    val outcome = if (payloadType == "dom") {
      ParcelTrackingParser.parseBaiduWiseDomSnapshot(rawPayload, effectiveCarrier)
    } else {
      ParcelTrackingParser.parseBaiduExpressResponse(rawPayload, effectiveCarrier)
    }

    val fetchStatus = when (outcome.kind) {
      com.togouni.core.model.protocol.ParcelTrackingOutcomeKind.SUCCESS -> ParcelTrackingFetchStatus.SUCCESS
      com.togouni.core.model.protocol.ParcelTrackingOutcomeKind.NEEDS_PHONE_LAST4 -> ParcelTrackingFetchStatus.NEEDS_PHONE_LAST4
      com.togouni.core.model.protocol.ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED -> ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED
      com.togouni.core.model.protocol.ParcelTrackingOutcomeKind.NO_DATA,
      com.togouni.core.model.protocol.ParcelTrackingOutcomeKind.PARSE_ERROR,
      -> ParcelTrackingFetchStatus.NO_DATA
    }

    val result = ParcelTrackingResult(
      fetchStatus = fetchStatus,
      resolvedCarrier = outcome.resolvedCarrier.takeIf { it != ParcelCarrier.UNKNOWN } ?: effectiveCarrier,
      waybillStatus = outcome.status,
      events = outcome.events,
      latestSummary = outcome.latestSummary,
      sourceLabel = "百度快递",
      userHint = outcome.hint.ifBlank {
        if (fetchStatus == ParcelTrackingFetchStatus.SUCCESS) "已更新最新物流轨迹" else "暂无物流信息（可能刚发货尚未揽收）"
      },
    )

    val now = clockMs()
    val resolvedCarrier = result.resolvedCarrier.takeIf { it != ParcelCarrier.UNKNOWN } ?: effectiveCarrier
    val updatedLabel = if (existing.label.isBlank() || existing.label == existing.carrier.displayName) {
      resolvedCarrier.displayName
    } else {
      existing.label
    }
    val validCachedEvents = ParcelTrackingParser.decodeEvents(existing.eventsJson)
      .filterNot { ParcelTrackingParser.isNoResultPlaceholder(it.description) }
    val hadCachedEvents = validCachedEvents.isNotEmpty()

    val updated = if (result.fetchStatus == ParcelTrackingFetchStatus.SUCCESS && result.events.isNotEmpty()) {
      val arrivalCandidate = ParcelTrackingParser.extractArrivalPickupCandidate(existing, result.events)
      val arrivalStation = arrivalCandidate?.stationName
        ?.takeIf { it.isNotBlank() && it != "校园驿站" }
        ?: ParcelTrackingParser.extractArrivalStationName(result.events)
      existing.copy(
        carrier = resolvedCarrier,
        label = updatedLabel,
        status = result.waybillStatus,
        latestSummary = result.latestSummary.ifBlank { existing.latestSummary },
        eventsJson = ParcelTrackingParser.encodeEvents(result.events),
        pickupCode = existing.pickupCode.ifBlank { arrivalCandidate?.pickupCode.orEmpty() },
        stationName = existing.stationName.ifBlank { arrivalStation },
        lastCheckedAtEpochMs = now,
        updatedAtEpochMs = now,
      )
    } else {
      val healedStatus = if (!hadCachedEvents && !existing.isArchived) {
        ParcelWaybillStatus.UNKNOWN
      } else {
        existing.status
      }
      existing.copy(
        carrier = resolvedCarrier,
        label = updatedLabel,
        status = healedStatus,
        eventsJson = if (hadCachedEvents) existing.eventsJson else "[]",
        latestSummary = if (hadCachedEvents) {
          existing.latestSummary
        } else {
          result.userHint
        },
        lastCheckedAtEpochMs = now,
        updatedAtEpochMs = now,
      )
    }

    store.upsertParcelWaybill(updated)
    probeHealth()
    return result
  }

  suspend fun getActiveWaybillsSnapshot(): List<ParcelWaybill> =
    store.getParcelWaybillsOnce().filter { !it.isArchived }

  /** Sequentially refreshes all active (non-archived) waybills with built-in rate limiting. */
  suspend fun refreshAllActiveWaybills(): ParcelBatchRefreshResult {
    val active = store.getParcelWaybillsOnce().filter { !it.isArchived }
    if (active.isEmpty()) {
      return ParcelBatchRefreshResult(0, 0, 0, 0, 0)
    }
    var succeeded = 0
    var needsPhone = 0
    var webFallback = 0
    var failed = 0
    for (wb in active) {
      val res = refreshWaybillTracking(wb.waybillNumber)
      when (res.fetchStatus) {
        ParcelTrackingFetchStatus.SUCCESS -> succeeded++
        ParcelTrackingFetchStatus.NEEDS_PHONE_LAST4 -> needsPhone++
        ParcelTrackingFetchStatus.WEB_VERIFICATION_REQUIRED -> webFallback++
        ParcelTrackingFetchStatus.NO_DATA,
        ParcelTrackingFetchStatus.NETWORK_ERROR,
        -> failed++
      }
    }
    return ParcelBatchRefreshResult(
      totalCount = active.size,
      succeededCount = succeeded,
      needsPhoneCount = needsPhone,
      webFallbackCount = webFallback,
      failedCount = failed,
    )
  }

  /**
   * Imports an arrival pickup code discovered inside a waybill's tracking events into the
   * Pickup Board while preserving archive anti-backflow deduplication.
   */
  suspend fun importArrivalPickupFromWaybill(waybillNumber: String): ParcelIngestResult {
    val wb = store.getParcelWaybillsOnce().firstOrNull { it.waybillNumber == waybillNumber }
      ?: return ParcelIngestResult(0, 0, 0, 0)
    val events = ParcelTrackingParser.decodeEvents(wb.eventsJson)
    val parsed = ParcelTrackingParser.extractArrivalPickupCandidate(wb, events)
    val candidate = parsed ?: wb.pickupCode.takeIf { it.isNotBlank() }?.let { code ->
      ParcelPickupParser.parseManualInput(
        rawCode = code,
        stationName = wb.stationName,
        waybillNumber = wb.waybillNumber,
        platform = wb.platform,
      )
    } ?: return ParcelIngestResult(0, 0, 0, 0)
    return ingestCandidates(listOf(candidate))
  }

  private fun buildPickupId(pickupCode: String, stationName: String): String {
    val normCode = pickupCode.uppercase(Locale.ROOT)
    val normStation = stationName.trim().lowercase(Locale.ROOT).take(20)
    return "pickup_${normCode}_${normStation.hashCode().toUInt().toString(16)}"
  }
}
