package com.togouni.connector.ujing

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

enum class UjingLaunchTarget {
  OFFICIAL_APP,
  ALIPAY_MINI_PROGRAM,
  WECHAT_FALLBACK,
  CLIPBOARD_ONLY,
  FAILED,
}

data class UjingLaunchOutcome(
  val launched: Boolean,
  val target: UjingLaunchTarget,
  val copiedQrCode: Boolean,
  val message: String,
)

/**
 * 3-tier fallback launcher for official U净 flows (e.g. Nordic silent-reject recovery or recharge):
 * 1. Official U净 App (`com.midea.vm.washer`)
 * 2. Alipay U净 Mini Program scheme
 * 3. Copy [qrCode] to clipboard + launch WeChat (`com.tencent.mm`)
 */
object UjingOfficialLauncher {
  const val UJING_OFFICIAL_PACKAGE = "com.midea.vm.washer"
  const val WECHAT_PACKAGE = "com.tencent.mm"
  const val ALIPAY_UJING_MINI_SCHEME = "alipays://platformapi/startapp?appId=2017060607433708"

  fun openOfficialAppOrFallback(
    context: Context,
    qrCode: String? = null,
  ): UjingLaunchOutcome {
    // 1. Official U净 App
    val officialIntent = context.packageManager.getLaunchIntentForPackage(UJING_OFFICIAL_PACKAGE)
    if (officialIntent != null && startSafely(context, officialIntent)) {
      return UjingLaunchOutcome(
        launched = true,
        target = UjingLaunchTarget.OFFICIAL_APP,
        copiedQrCode = false,
        message = "已打开 U 净官方 App",
      )
    }

    // 2. Alipay U净 Mini Program
    val alipayIntent = Intent(Intent.ACTION_VIEW, ALIPAY_UJING_MINI_SCHEME.toUri())
    if (startSafely(context, alipayIntent)) {
      return UjingLaunchOutcome(
        launched = true,
        target = UjingLaunchTarget.ALIPAY_MINI_PROGRAM,
        copiedQrCode = false,
        message = "已跳转支付宝 U 净小程序",
      )
    }

    // 3. Copy qrCode (if present) and open WeChat
    val copied = copyQrIfPresent(context, qrCode)
    val wechatIntent = context.packageManager.getLaunchIntentForPackage(WECHAT_PACKAGE)
    if (wechatIntent != null && startSafely(context, wechatIntent)) {
      val msg = if (copied) {
        "已复制设备码并打开微信，请在 U 净小程序继续"
      } else {
        "已打开微信，请在 U 净小程序继续"
      }
      return UjingLaunchOutcome(
        launched = true,
        target = UjingLaunchTarget.WECHAT_FALLBACK,
        copiedQrCode = copied,
        message = msg,
      )
    }

    return if (copied) {
      UjingLaunchOutcome(
        launched = false,
        target = UjingLaunchTarget.CLIPBOARD_ONLY,
        copiedQrCode = true,
        message = "未检测到 U 净/支付宝/微信客户端，已复制设备码到剪贴板",
      )
    } else {
      UjingLaunchOutcome(
        launched = false,
        target = UjingLaunchTarget.FAILED,
        copiedQrCode = false,
        message = "未检测到 U 净、支付宝或微信客户端",
      )
    }
  }

  private fun startSafely(context: Context, intent: Intent): Boolean = runCatching {
    if (context !is Activity) {
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    true
  }.getOrDefault(false)

  private fun copyQrIfPresent(context: Context, qrCode: String?): Boolean {
    val clean = qrCode?.trim().orEmpty()
    if (clean.isEmpty()) return false
    return runCatching {
      val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
      clipboard.setPrimaryClip(ClipData.newPlainText("ujing_qr", clean))
      true
    }.getOrDefault(false)
  }
}
