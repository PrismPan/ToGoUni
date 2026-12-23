package com.togouni.app.system

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.togouni.app.MainActivity
import com.togouni.app.R
import com.togouni.core.model.TrackedUjingMachine
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.UjingWashPhase

/**
 * Ongoing live progress notifier for active Ujing washer/dryer sessions.
 * Uses Android 16 (API 36+) `Notification.ProgressStyle` + `setRequestPromotedOngoing(true)`
 * status-bar Live Updates when permitted, smoothly falling back to standard progress notifications
 * on API 31-35 or when promoted updates are disabled by the user.
 */
object UjingLiveTrackingNotifier {
  const val CHANNEL_ID = "tgu_ujing_live_progress"
  private const val NOTIF_ID = 10052

  fun ensureChannel(context: Context) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel = NotificationChannel(
      CHANNEL_ID,
      "U 净运行实况进度",
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = "在状态栏与通知栏实时展示 U 净洗烘运行阶段与剩余倒计时"
      setShowBadge(false)
    }
    manager.createNotificationChannel(channel)
  }

  fun showOrUpdateFromSession(
    context: Context,
    session: UjingActiveSession,
    nowEpochMs: Long = System.currentTimeMillis(),
  ) {
    val tracked = TrackedUjingMachine(
      deviceId = session.orderId.ifBlank { session.deviceLabel },
      label = session.deviceLabel,
      serviceCategory = session.serviceCategory,
      trackMode = UjingTrackMode.MY_ORDER,
      orderId = session.orderId,
      modeName = session.modeName,
      startedAtEpochMs = session.startedAtEpochMs,
      expectedEndEpochMs = session.expectedEndEpochMs,
    )
    showOrUpdate(context, tracked, nowEpochMs)
  }

  @SuppressLint("MissingPermission")
  fun showOrUpdate(
    context: Context,
    machine: TrackedUjingMachine,
    nowEpochMs: Long = System.currentTimeMillis(),
  ) {
    if (!TguNotificationCenter.hasNotificationPermission(context)) return
    ensureChannel(context)
    val progressInfo = machine.resolvePhaseAndProgress(nowEpochMs)
    if (progressInfo.remainingSeconds <= 0L) {
      cancel(context)
      return
    }
    val percent = (progressInfo.progressFraction * 100f).toInt().coerceIn(1, 100)
    val title = "${machine.label} · ${progressInfo.phase.label}"
    val body = "${machine.modeName.ifBlank { machine.serviceCategory.label }} · 预计还剩 ${progressInfo.remainingMinutes} 分钟"
    val openIntent = PendingIntent.getActivity(
      context,
      NOTIF_ID,
      Intent(context, MainActivity::class.java),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= 36 && runCatching { manager.canPostPromotedNotifications() }.getOrDefault(false)) {
      val style = Notification.ProgressStyle()
        .setProgress(percent)
        .setStyledByProgress(true)
        .setProgressSegments(
          listOf(
            Notification.ProgressStyle.Segment(55).setColor(Color.parseColor("#3B82F6")),
            Notification.ProgressStyle.Segment(30).setColor(Color.parseColor("#0EA5E9")),
            Notification.ProgressStyle.Segment(15).setColor(Color.parseColor("#10B981")),
          ),
        )
      val chipText = when (progressInfo.phase) {
        UjingWashPhase.COMPLETED -> "已完成"
        else -> "剩${progressInfo.remainingMinutes}分"
      }
      val notif = Notification.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_togouni)
        .setContentTitle(title)
        .setContentText(body)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openIntent)
        .apply {
          if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            setRequestPromotedOngoing(true)
          }
        }
        .setShortCriticalText(chipText)
        .setStyle(style)
        .build()
      manager.notify(NOTIF_ID, notif)
      return
    }

    val compat = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_stat_togouni)
      .setContentTitle(title)
      .setContentText(body)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setProgress(100, percent, false)
      .setContentIntent(openIntent)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .build()
    NotificationManagerCompat.from(context).notify(NOTIF_ID, compat)
  }

  fun cancel(context: Context) {
    runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID) }
  }
}
