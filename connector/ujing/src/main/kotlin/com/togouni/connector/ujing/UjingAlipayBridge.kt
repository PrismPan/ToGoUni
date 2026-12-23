package com.togouni.connector.ujing

import android.app.Activity
import com.alipay.sdk.app.PayTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class UjingAlipayStatus {
  SUCCESS,
  PROCESSING,
  CANCELLED,
  NETWORK_ERROR,
  UNKNOWN_CHECK_SERVER,
  FAILED,
}

data class UjingAlipayResult(
  val status: UjingAlipayStatus,
  val resultStatus: String,
  val memo: String,
) {
  val isPaid: Boolean
    get() = status == UjingAlipayStatus.SUCCESS

  val shouldQueryServer: Boolean
    get() = status == UjingAlipayStatus.SUCCESS ||
      status == UjingAlipayStatus.PROCESSING ||
      status == UjingAlipayStatus.UNKNOWN_CHECK_SERVER
}

/**
 * Thin coroutine bridge over Alipay Android SDK (`PayTask.payV2`).
 * Never logs [orderInfo] or signed payment payloads.
 */
object UjingAlipayBridge {
  suspend fun pay(activity: Activity, orderInfo: String): UjingAlipayResult =
    withContext(Dispatchers.IO) {
      if (orderInfo.isBlank()) {
        return@withContext UjingAlipayResult(
          status = UjingAlipayStatus.FAILED,
          resultStatus = "4000",
          memo = "支付参数为空",
        )
      }
      val raw = runCatching { PayTask(activity).payV2(orderInfo, true) }.getOrNull()
      parseResultMap(raw)
    }

  fun parseResultMap(raw: Map<String, String>?): UjingAlipayResult {
    if (raw.isNullOrEmpty()) {
      return UjingAlipayResult(
        status = UjingAlipayStatus.FAILED,
        resultStatus = "",
        memo = "未获取到支付宝支付结果",
      )
    }
    val code = raw["resultStatus"].orEmpty().trim()
    val memo = raw["memo"].orEmpty().trim()
    val status = when (code) {
      "9000" -> UjingAlipayStatus.SUCCESS
      "8000" -> UjingAlipayStatus.PROCESSING
      "6001" -> UjingAlipayStatus.CANCELLED
      "6002" -> UjingAlipayStatus.NETWORK_ERROR
      "6004" -> UjingAlipayStatus.UNKNOWN_CHECK_SERVER
      else -> UjingAlipayStatus.FAILED
    }
    val fallbackMemo = when (status) {
      UjingAlipayStatus.SUCCESS -> "支付成功"
      UjingAlipayStatus.PROCESSING -> "支付结果确认中"
      UjingAlipayStatus.CANCELLED -> "已取消支付"
      UjingAlipayStatus.NETWORK_ERROR -> "网络连接异常"
      UjingAlipayStatus.UNKNOWN_CHECK_SERVER -> "支付结果待查单确认"
      UjingAlipayStatus.FAILED -> "支付未完成"
    }
    return UjingAlipayResult(
      status = status,
      resultStatus = code,
      memo = memo.ifBlank { fallbackMemo },
    )
  }
}
