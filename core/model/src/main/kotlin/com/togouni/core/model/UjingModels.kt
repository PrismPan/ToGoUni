package com.togouni.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class UjingServiceCategory(val label: String, val appCode: String) {
  WASHER("洗烘", "BA"),
  WATER("饮水", "CA"),
  SHOWER("洗浴", "DA"),
  DRYER("吹风", "FA"),
  UNKNOWN("其他设备", "BA");

  companion object {
    fun fromNameOrDefault(name: String): UjingServiceCategory =
      entries.firstOrNull { it.name == name } ?: UNKNOWN
  }
}

@Serializable
enum class UjingModuleType(val code: Int, val label: String) {
  CELLULAR_2G(0, "2G 云端"),
  NORDIC_BLE(1, "Nordic 蓝牙"),
  NB_IOT(2, "NB-IoT 云端"),
  HYBRID_2G_BLE(3, "2G+蓝牙"),
  HYBRID_NB_BLE(4, "NB+蓝牙"),
  CYPRESS_BLE(5, "Cypress 蓝牙"),
  WIFI_MESH(6, "Wi-Fi Mesh"),
  CELLULAR_4G(7, "4G 云端"),
  UNKNOWN(-1, "未知通信模块");

  val supportsNativeBle: Boolean
    get() = this == NORDIC_BLE || this == CYPRESS_BLE

  companion object {
    fun fromCode(code: Int?): UjingModuleType =
      entries.firstOrNull { it.code == code } ?: UNKNOWN
  }
}

@Serializable
data class UjingDevice(
  val deviceId: String,
  val qrCode: String,
  val label: String,
  val serviceCategory: UjingServiceCategory,
  val storeId: String = "",
  val macAddress: String = "",
  val moduleType: UjingModuleType = UjingModuleType.UNKNOWN,
  val deviceTypeId: Int = 0,
  val washerType: Int = 1,
  val createOrderEnabled: Boolean = true,
  val statusText: String = "",
  val pinned: Boolean = false,
  val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class UjingStoreDeviceTag(
  val deviceTypeId: Int = 0,
  val deviceTypeName: String,
  val idleCount: Int,
  val totalCount: Int,
  val waitMinutes: Int = 0,
)

@Serializable
data class UjingStoreSummary(
  val storeId: String,
  val storeName: String,
  val distanceMeters: Int = 0,
  val subjectId: Int = 0,
  val subjectName: String = "",
  val idleWasherCount: Int = 0,
  val totalWasherCount: Int = 0,
  val idleDryerCount: Int = 0,
  val totalDryerCount: Int = 0,
  val deviceTags: List<UjingStoreDeviceTag> = emptyList(),
) {
  val totalIdleDevices: Int
    get() = if (deviceTags.isNotEmpty()) deviceTags.sumOf { it.idleCount } else idleWasherCount + idleDryerCount

  val totalDeviceCount: Int
    get() = if (deviceTags.isNotEmpty()) deviceTags.sumOf { it.totalCount } else totalWasherCount + totalDryerCount
}

@Serializable
data class UjingStoreDeviceSlot(
  val deviceId: String,
  val deviceNo: String,
  val deviceName: String,
  val deviceTypeId: Int,
  val deviceTypeName: String,
  val isIdle: Boolean,
  val isOnline: Boolean = true,
  val remainMinutes: Int = 0,
  val macAddress: String = "",
  val moduleType: UjingModuleType = UjingModuleType.UNKNOWN,
  val idleCount: Int = 0,
  val totalCount: Int = 0,
) {
  val isCategorySummary: Boolean
    get() = totalCount > 0
}

@Serializable
data class UjingWashMode(
  val workModelId: String,
  val name: String,
  val durationMinutes: Int,
  val basePriceFen: Long,
  val promotionPriceFen: Long = 0L,
  val isDefault: Boolean = false,
) {
  /** U净 returns promotionPrice == 0 (not null) when no promo applies; never render 0.00. */
  val effectivePriceFen: Long
    get() = promotionPriceFen.takeIf { it > 0L } ?: basePriceFen

  val hasPromotion: Boolean
    get() = promotionPriceFen in 1L until basePriceFen

  val displayPrice: MoneyFen
    get() = MoneyFen(effectivePriceFen)
}

@Serializable
data class UjingBalance(
  val rechargeBalanceFen: Long = 0L,
  val giftBalanceFen: Long = 0L,
  val channelBalanceFen: Long = 0L,
  val updatedAtEpochMs: Long = 0L,
) {
  /**
   * U净 returns `channelBalance` as an overlapping channel total alongside `rechargeBalance + giftBalance`;
   * never sum `channelBalance` on top of `rechargeBalance + giftBalance` or the balance doubles.
   */
  val totalBalance: MoneyFen
    get() = MoneyFen(
      if (rechargeBalanceFen > 0L || giftBalanceFen > 0L) {
        rechargeBalanceFen + giftBalanceFen
      } else {
        channelBalanceFen
      },
    )
}

@Serializable
data class UjingWaterFixCode(
  val code: String = "",
  val enabled: Boolean = false,
)

@Serializable
data class UjingWaterOrder(
  val orderId: String,
  val status: Int,
  val statusText: String,
  val amountFen: Long = 0L,
  val volumeLabel: String = "",
  val createdAt: String = "",
  val storeName: String = "",
  val deviceNo: String = "",
)

/** Unified recent bill / order record shared across all 4 U净 sub-menus (Washer, Water, Shower, Dryer). */
@Serializable
data class UjingOrderRecord(
  val category: UjingServiceCategory,
  val orderId: String,
  val storeName: String = "",
  val deviceNo: String = "",
  val timeText: String = "",
  val amountText: String = "",
  val statusText: String = "",
  val extraMeta: String = "",
  val amountFen: Long = 0L,
  val occurredAtEpochMs: Long = 0L,
)

@Serializable
data class UjingShowerStore(
  val storeId: String,
  val storeName: String,
  val freeCount: Int = 0,
  val busyCount: Int = 0,
  val faultCount: Int = 0,
)

@Serializable
data class UjingShowerUserStatus(
  val status: Int = 0,
  val activeCode8: String = "",
  val ttlSeconds: Int = 0,
  val minHours: Int = 1,
  val defaultHours: Int = 2,
  val maxHours: Int = 4,
  val latestStoreId: String = "",
  val rechargeBalanceFen: Long? = null,
) {
  val isActivated: Boolean
    get() = status != 0 && status != 3 && ttlSeconds > 0
}

@Serializable
data class UjingDryerModel(
  val priceTagId: Int,
  val name: String,
  val durationMinutes: Int,
  val priceFen: Long,
  val hubDeviceModelId: Int = 1,
) {
  val displayPrice: MoneyFen get() = MoneyFen(priceFen)
}

@Serializable
data class UjingDryerSubDevice(
  val subDeviceId: String,
  val index: Int = 1,
  val name: String = "",
  val status: Int = 1,
  val orderId: String = "",
  val reason: String = "",
) {
  val isIdle: Boolean get() = status == 1
  val displayName: String
    get() = name.ifBlank { if (index == 1) "左机" else if (index == 2) "右机" else "${index}号吹风机" }
}

@Serializable
data class UjingDryerScanInfo(
  val subDeviceId: String,
  val hubDeviceId: String,
  val deviceName: String,
  val macAddress: String,
  val deviceIndex: Int = 1,
  val createOrderEnabled: Boolean,
  val reason: String = "",
  val models: List<UjingDryerModel> = emptyList(),
  val subDevices: List<UjingDryerSubDevice> = emptyList(),
  val qrCode: String = "",
)

@Serializable
data class UjingActiveSession(
  val orderId: String,
  val deviceLabel: String,
  val serviceCategory: UjingServiceCategory,
  val modeName: String,
  val startedAtEpochMs: Long,
  val expectedEndEpochMs: Long,
) {
  fun remainingMinutesAt(nowEpochMs: Long): Int {
    val diffMs = expectedEndEpochMs - nowEpochMs
    if (diffMs <= 0L) return 0
    return ((diffMs + 59_999L) / 60_000L).toInt()
  }
}
