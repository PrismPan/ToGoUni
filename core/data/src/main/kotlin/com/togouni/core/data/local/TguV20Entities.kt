package com.togouni.core.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.togouni.core.model.ParcelCarrier
import com.togouni.core.model.ParcelPickupItem
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.ParcelWaybill
import com.togouni.core.model.ParcelWaybillStatus

@Entity(
  tableName = "parcel_pickup_items",
  indices = [
    Index(
      value = ["status", "pinned", "updatedAtEpochMs"],
      name = "index_parcel_pickup_items_status_pinned_updatedAt",
    ),
  ],
)
data class ParcelPickupItemEntity(
  @PrimaryKey val id: String,
  val pickupCode: String,
  val stationName: String,
  val campusZone: String,
  val platform: String,
  val waybillNumber: String,
  val carrierCode: String,
  val note: String,
  val status: String,
  val pinned: Boolean,
  val receivedAtEpochMs: Long,
  val pickedUpAtEpochMs: Long?,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): ParcelPickupItem = ParcelPickupItem(
    id = id,
    pickupCode = pickupCode,
    stationName = stationName,
    campusZone = campusZone,
    platform = runCatching { ParcelPlatform.valueOf(platform) }.getOrDefault(ParcelPlatform.MANUAL),
    waybillNumber = waybillNumber,
    carrierCode = carrierCode,
    note = note,
    status = runCatching { ParcelPickupStatus.valueOf(status) }.getOrDefault(ParcelPickupStatus.PENDING),
    pinned = pinned,
    receivedAtEpochMs = receivedAtEpochMs,
    pickedUpAtEpochMs = pickedUpAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun ParcelPickupItem.toEntity(): ParcelPickupItemEntity = ParcelPickupItemEntity(
  id = id,
  pickupCode = pickupCode,
  stationName = stationName,
  campusZone = campusZone,
  platform = platform.name,
  waybillNumber = waybillNumber,
  carrierCode = carrierCode,
  note = note,
  status = status.name,
  pinned = pinned,
  receivedAtEpochMs = receivedAtEpochMs,
  pickedUpAtEpochMs = pickedUpAtEpochMs,
  updatedAtEpochMs = updatedAtEpochMs,
)

@Entity(
  tableName = "parcel_waybills",
  indices = [
    Index(
      value = ["isArchived", "updatedAtEpochMs"],
      name = "index_parcel_waybills_archived_updatedAt",
    ),
  ],
)
data class ParcelWaybillEntity(
  @PrimaryKey val waybillNumber: String,
  val carrierCode: String,
  val platform: String,
  val label: String,
  val pickupCode: String,
  val stationName: String,
  val status: String,
  val latestSummary: String,
  val eventsJson: String,
  val isArchived: Boolean,
  val lastCheckedAtEpochMs: Long,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): ParcelWaybill = ParcelWaybill(
    waybillNumber = waybillNumber,
    carrier = ParcelCarrier.entries.firstOrNull { it.code == carrierCode } ?: ParcelCarrier.UNKNOWN,
    platform = runCatching { ParcelPlatform.valueOf(platform) }.getOrDefault(ParcelPlatform.MANUAL),
    label = label,
    pickupCode = pickupCode,
    stationName = stationName,
    status = runCatching { ParcelWaybillStatus.valueOf(status) }.getOrDefault(ParcelWaybillStatus.UNKNOWN),
    latestSummary = latestSummary,
    eventsJson = eventsJson,
    isArchived = isArchived,
    lastCheckedAtEpochMs = lastCheckedAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun ParcelWaybill.toEntity(): ParcelWaybillEntity = ParcelWaybillEntity(
  waybillNumber = waybillNumber,
  carrierCode = carrier.code,
  platform = platform.name,
  label = label,
  pickupCode = pickupCode,
  stationName = stationName,
  status = status.name,
  latestSummary = latestSummary,
  eventsJson = eventsJson,
  isArchived = isArchived,
  lastCheckedAtEpochMs = lastCheckedAtEpochMs,
  updatedAtEpochMs = updatedAtEpochMs,
)
