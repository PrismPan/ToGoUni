package com.togouni.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ParcelPlatform(val displayName: String) {
  CAINIAO("菜鸟"),
  TAOBAO("淘宝"),
  PINDUODUO("拼多多"),
  JD("京东"),
  NOTIFICATION("通知识别"),
  MANUAL("手动录入"),
}

@Serializable
enum class ParcelPickupStatus {
  PENDING,
  PICKED_UP,
  ARCHIVED,
}

@Serializable
enum class ParcelWaybillStatus(val displayName: String) {
  IN_TRANSIT("运输中"),
  OUT_FOR_DELIVERY("派送中"),
  AT_STATION("待取件"),
  SIGNED("已签收"),
  EXCEPTION("异常"),
  UNKNOWN("待查询"),
}

@Serializable
enum class ParcelCarrier(val code: String, val displayName: String) {
  SF("SF", "顺丰速运"),
  ZTO("ZTO", "中通快递"),
  YTO("YTO", "圆通速递"),
  STO("STO", "申通快递"),
  YUNDA("YUNDA", "韵达快递"),
  JD("JD", "京东物流"),
  JT("JT", "极兔速递"),
  EMS("EMS", "中国邮政 EMS"),
  POST("POST", "邮政快递包裹"),
  DEPPON("DEPPON", "德邦快递"),
  CAINIAO("CAINIAO", "菜鸟速递"),
  UNKNOWN("UNKNOWN", "未知承运商"),
}

@Serializable
data class ParcelPickupItem(
  val id: String,
  val pickupCode: String,
  val stationName: String,
  val campusZone: String = "",
  val platform: ParcelPlatform = ParcelPlatform.MANUAL,
  val waybillNumber: String = "",
  val carrierCode: String = "",
  val note: String = "",
  val status: ParcelPickupStatus = ParcelPickupStatus.PENDING,
  val pinned: Boolean = false,
  val receivedAtEpochMs: Long = 0L,
  val pickedUpAtEpochMs: Long? = null,
  val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class ParcelTrackingEvent(
  val timeText: String,
  val description: String,
  val location: String = "",
)

@Serializable
data class ParcelWaybill(
  val waybillNumber: String,
  val carrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
  val platform: ParcelPlatform = ParcelPlatform.MANUAL,
  val label: String = "",
  val pickupCode: String = "",
  val stationName: String = "",
  val status: ParcelWaybillStatus = ParcelWaybillStatus.UNKNOWN,
  val latestSummary: String = "",
  val eventsJson: String = "[]",
  val isArchived: Boolean = false,
  val lastCheckedAtEpochMs: Long = 0L,
  val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class ParcelParseCandidate(
  val pickupCode: String,
  val stationName: String,
  val campusZone: String = "",
  val platform: ParcelPlatform = ParcelPlatform.MANUAL,
  val waybillNumber: String = "",
  val carrier: ParcelCarrier = ParcelCarrier.UNKNOWN,
  val confidence: Int = 0,
)
