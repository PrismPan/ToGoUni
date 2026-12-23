package com.togouni.connector.ujing

import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingBillHistoryItem
import com.togouni.core.model.UjingOrderRecord
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingTrackMode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class UjingMachineProbeResult(
  val deviceId: String,
  val isIdleNow: Boolean,
  val remainMinutes: Int,
  val statusText: String,
)

/**
 * Helper encapsulating long-term 4-category bill archiving and throttled machine status probing
 * (keeping [UjingSyncCoordinator] well below the 1,500-line ceiling).
 */
internal object UjingTrackingProbeHelper {
  suspend fun archiveOrderRecords(
    repository: CampusHubStore,
    records: List<UjingOrderRecord>,
  ) {
    if (records.isEmpty()) return
    val items = records.mapNotNull { rec ->
      if (rec.orderId.isBlank()) return@mapNotNull null
      UjingBillHistoryItem(
        orderId = rec.orderId,
        category = rec.category,
        storeName = rec.storeName,
        deviceNo = rec.deviceNo,
        amountFen = rec.amountFen.coerceAtLeast(0L),
        occurredAtEpochMs = rec.occurredAtEpochMs,
        occurredAtText = rec.timeText,
        statusText = rec.statusText,
        extraMeta = rec.extraMeta,
      )
    }
    if (items.isNotEmpty()) {
      runSuspendCatching { repository.upsertUjingBillHistory(items) }
    }
  }

  suspend fun syncAllBillCategories(
    client: UjingClient,
    repository: CampusHubStore,
  ): Result<Int> = coroutineScope {
    val tasks = listOf(
      async { runSuspendCatching { client.fetchWasherOrders().getOrNull().orEmpty() }.getOrDefault(emptyList()) },
      async {
        runSuspendCatching {
          client.fetchWaterOrderEntries().getOrNull().orEmpty().map { it.second }
        }.getOrDefault(emptyList())
      },
      async { runSuspendCatching { client.fetchShowerOrders().getOrNull().orEmpty() }.getOrDefault(emptyList()) },
      async { runSuspendCatching { client.fetchDryerOrders().getOrNull().orEmpty() }.getOrDefault(emptyList()) },
    )
    val merged = tasks.awaitAll().flatten()
    archiveOrderRecords(repository, merged)
    Result.success(merged.size)
  }

  /**
   * Probes whether a tracked washer/dryer has become idle (`IDLE_WATCH`) or updates status text
   * for an active user run (`MY_ORDER`), using lightweight read-only store/device queries.
   */
  suspend fun probeTrackedMachine(
    client: UjingClient,
    machine: TrackedUjingMachine,
  ): Result<UjingMachineProbeResult> = runSuspendCatching {
    if (machine.trackMode == UjingTrackMode.MY_ORDER) {
      val now = System.currentTimeMillis()
      val phase = machine.resolvePhaseAndProgress(now)
      return@runSuspendCatching UjingMachineProbeResult(
        deviceId = machine.deviceId,
        isIdleNow = phase.remainingSeconds <= 0L,
        remainMinutes = phase.remainingMinutes,
        statusText = if (phase.remainingSeconds <= 0L) "已结束 · 请取衣" else "${phase.phase.label} · 约剩 ${phase.remainingMinutes} 分钟",
      )
    }

    // IDLE_WATCH: prefer lightweight store slot lookup when storeId is present, fallback to QR scan.
    if (machine.storeId.isNotBlank() && machine.serviceCategory == UjingServiceCategory.WASHER) {
      val slots = client.fetchStoreDevices(machine.storeId).getOrNull().orEmpty()
      val matched = slots.firstOrNull { it.deviceId == machine.deviceId }
        ?: if (machine.qrCode.isBlank()) slots.firstOrNull { it.isCategorySummary && (it.isIdle || it.idleCount > 0) } else null
      if (matched != null) {
        val idleNow = if (matched.isCategorySummary) matched.idleCount > 0 else matched.isIdle
        return@runSuspendCatching UjingMachineProbeResult(
          deviceId = machine.deviceId,
          isIdleNow = idleNow,
          remainMinutes = matched.remainMinutes,
          statusText = if (idleNow) "已空闲，可立即下单" else if (matched.remainMinutes > 0) "使用中 · 约剩 ${matched.remainMinutes} 分钟" else "使用中",
        )
      }
    }

    if (machine.qrCode.isNotBlank()) {
      return@runSuspendCatching when (machine.serviceCategory) {
        UjingServiceCategory.DRYER -> {
          val info = client.scanDryer(machine.qrCode).getOrThrow()
          val idle = info.createOrderEnabled || info.subDevices.any { it.isIdle }
          UjingMachineProbeResult(
            deviceId = machine.deviceId,
            isIdleNow = idle,
            remainMinutes = 0,
            statusText = if (idle) "吹风机已空闲" else info.reason.ifBlank { "使用中" },
          )
        }
        else -> {
          val dev = client.scanWasher(machine.qrCode).getOrThrow()
          UjingMachineProbeResult(
            deviceId = machine.deviceId,
            isIdleNow = dev.createOrderEnabled,
            remainMinutes = 0,
            statusText = if (dev.createOrderEnabled) "设备已空闲，可立即使用" else dev.statusText.ifBlank { "使用中" },
          )
        }
      }
    }

    UjingMachineProbeResult(
      deviceId = machine.deviceId,
      isIdleNow = false,
      remainMinutes = 0,
      statusText = machine.lastStatusText.ifBlank { "等待空闲探测" },
    )
  }
}
