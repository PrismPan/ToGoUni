package com.togouni.app.system

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.togouni.app.MainActivity
import com.togouni.app.R
import com.togouni.app.ToGoUniApplication
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CourseSession
import com.togouni.core.model.UjingActiveSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object ClassReminderScheduler {
  const val CHANNEL_ID = "tgu_class_reminders"
  private val CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
  private const val EXTRA_TITLE = "course_title"
  private const val EXTRA_BODY = "course_body"
  internal const val EXTRA_EVENT_KEY = "course_event_key"
  private const val REQ_CODE = 10042

  fun occurrenceKey(session: CourseSession, startDateTime: LocalDateTime): String =
    "cls_${session.id}_$startDateTime"

  fun ensureChannel(context: Context) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel = NotificationChannel(
      CHANNEL_ID,
      "课程通知",
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      description = "根据教务课表在课程开始前发送上课时间与教室提醒"
    }
    manager.createNotificationChannel(channel)
  }

  /**
   * Schedules an alarm for the next upcoming class across current and next teaching week.
   * When an upcoming class is already inside its [minutesBefore] lead window, delivers it at most once
   * (guarded by persistent ordered dedup keys) and immediately schedules the subsequent future class.
   */
  fun scheduleNextReminder(
    context: Context,
    courses: List<CourseSession>,
    bellSlots: List<BellSlot>,
    currentWeek: Int,
    minutesBefore: Int,
    totalWeeks: Int = 24,
  ): String? {
    ensureChannel(context)
    val now = LocalDateTime.now(CHINA_ZONE)
    val excluded = TguNotificationCenter.readAlertedEventsSnapshot(context).toMutableSet()

    while (true) {
      val next = findNextUpcomingSession(
        courses = courses,
        bellSlots = bellSlots,
        currentWeek = currentWeek,
        now = now,
        totalWeeks = totalWeeks,
        excludedKeys = excluded,
      ) ?: run {
        cancel(context)
        return null
      }

      val eventKey = occurrenceKey(next.session, next.startDateTime)
      val title = "即将上课：${next.session.courseName}"
      val body = "${next.startTimeText} · ${next.session.locationDisplay}（第 ${next.session.startPeriod}-${next.session.endPeriod} 节）"
      val triggerAt = next.startDateTime.minusMinutes(minutesBefore.toLong())

      if (!triggerAt.isAfter(now)) {
        // Already inside the lead window: deliver once immediately (if permitted) and advance to the next future class.
        TguNotificationCenter.markAlertedEvents(context, listOf(eventKey))
        excluded += eventKey
        TguNotificationCenter.postNotification(
          context = context,
          channelId = CHANNEL_ID,
          notificationId = REQ_CODE,
          title = title,
          body = body,
        )
        continue
      }

      val triggerMs = triggerAt.atZone(CHINA_ZONE).toInstant().toEpochMilli()
      val intent = Intent(context, ClassReminderReceiver::class.java).apply {
        putExtra(EXTRA_TITLE, title)
        putExtra(EXTRA_BODY, body)
        putExtra(EXTRA_EVENT_KEY, eventKey)
      }
      val pi = PendingIntent.getBroadcast(
        context,
        REQ_CODE,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

      val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
      if (alarmManager.canScheduleExactAlarms()) {
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
      } else {
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
      }
      return "${next.session.courseName} (${next.startTimeText})"
    }
  }

  fun cancel(context: Context) {
    val intent = Intent(context, ClassReminderReceiver::class.java)
    val pi = PendingIntent.getBroadcast(
      context,
      REQ_CODE,
      intent,
      PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) ?: return
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    alarmManager.cancel(pi)
  }

  data class UpcomingCourse(
    val session: CourseSession,
    val startDateTime: LocalDateTime,
    val startTimeText: String,
  )

  fun findNextUpcomingSession(
    courses: List<CourseSession>,
    bellSlots: List<BellSlot>,
    currentWeek: Int,
    now: LocalDateTime = LocalDateTime.now(CHINA_ZONE),
    totalWeeks: Int = 24,
    excludedKeys: Set<String> = emptySet(),
  ): UpcomingCourse? {
    val bellsByPeriod = bellSlots.associateBy { it.period }
    val today = now.toLocalDate()
    val todayZeroBasedDow = today.dayOfWeek.value - 1
    val candidates = mutableListOf<UpcomingCourse>()

    for (dayOffset in 0L..6L) {
      val date = today.plusDays(dayOffset)
      val weekOffset = ((todayZeroBasedDow + dayOffset) / 7L).toInt()
      val targetWeek = currentWeek + weekOffset
      if (targetWeek > totalWeeks) continue
      val dow = date.dayOfWeek.value
      courses.filter { it.dayOfWeek == dow && it.isActiveInWeek(targetWeek) }.forEach { session ->
        val startStr = bellsByPeriod[session.startPeriod]?.startTime ?: return@forEach
        val localTime = runCatching { LocalTime.parse(startStr) }.getOrNull() ?: return@forEach
        val dt = LocalDateTime.of(date, localTime)
        if (dt.isAfter(now) && occurrenceKey(session, dt) !in excludedKeys) {
          candidates += UpcomingCourse(session, dt, startStr)
        }
      }
    }
    return candidates.minByOrNull { it.startDateTime }
  }
}

object LaundryTimerScheduler {
  const val CHANNEL_ID = "tgu_laundry_done"
  private const val EXTRA_TITLE = "laundry_title"
  private const val EXTRA_BODY = "laundry_body"
  private const val EXTRA_NOTIF_ID = "laundry_notif_id"
  private const val EXTRA_IS_DONE = "laundry_is_done"
  internal const val REQ_CODE_DONE = 10043
  internal const val REQ_CODE_PRE_END = 10051
  private const val PRE_END_LEAD_MS = 3L * 60_000L

  fun ensureChannel(context: Context) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel = NotificationChannel(
      CHANNEL_ID,
      "U 净洗涤完成提醒",
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      description = "在 U 净洗衣或烘干结束前 3 分钟及完成后发送本地提醒"
    }
    manager.createNotificationChannel(channel)
  }

  fun schedule(context: Context, session: UjingActiveSession, nowMs: Long = System.currentTimeMillis()) {
    ensureChannel(context)
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    val doneTriggerMs = session.expectedEndEpochMs.coerceAtLeast(nowMs + 5_000L)
    val doneIntent = Intent(context, LaundryTimerReceiver::class.java).apply {
      putExtra(EXTRA_TITLE, "${session.serviceCategory.label}预计已完成")
      putExtra(EXTRA_BODY, "${session.deviceLabel} · ${session.modeName} 已到预计结束时间，请记得及时取走")
      putExtra(EXTRA_NOTIF_ID, REQ_CODE_DONE)
      putExtra(EXTRA_IS_DONE, true)
    }
    val donePi = PendingIntent.getBroadcast(
      context,
      REQ_CODE_DONE,
      doneIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    scheduleAlarm(alarmManager, doneTriggerMs, donePi)

    val preEndTriggerMs = session.expectedEndEpochMs - PRE_END_LEAD_MS
    if (shouldSchedulePreEndAlert(session.expectedEndEpochMs, nowMs)) {
      val preIntent = Intent(context, LaundryTimerReceiver::class.java).apply {
        putExtra(EXTRA_TITLE, "${session.serviceCategory.label}即将完成（约剩 3 分钟）")
        putExtra(EXTRA_BODY, "${session.deviceLabel} · ${session.modeName} 即将结束，可提前准备取衣")
        putExtra(EXTRA_NOTIF_ID, REQ_CODE_PRE_END)
        putExtra(EXTRA_IS_DONE, false)
      }
      val prePi = PendingIntent.getBroadcast(
        context,
        REQ_CODE_PRE_END,
        preIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      scheduleAlarm(alarmManager, preEndTriggerMs, prePi)
    } else {
      cancelRequestCode(context, REQ_CODE_PRE_END)
    }
    UjingLiveTrackingNotifier.showOrUpdateFromSession(context, session, nowMs)
  }

  internal fun shouldSchedulePreEndAlert(expectedEndEpochMs: Long, nowMs: Long): Boolean =
    expectedEndEpochMs - nowMs > PRE_END_LEAD_MS + 15_000L

  private fun scheduleAlarm(alarmManager: AlarmManager, triggerMs: Long, pi: PendingIntent) {
    if (alarmManager.canScheduleExactAlarms()) {
      alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
    } else {
      alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
    }
  }

  private fun cancelRequestCode(context: Context, requestCode: Int) {
    val intent = Intent(context, LaundryTimerReceiver::class.java)
    val pi = PendingIntent.getBroadcast(
      context,
      requestCode,
      intent,
      PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) ?: return
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    alarmManager.cancel(pi)
  }

  fun cancel(context: Context) {
    cancelRequestCode(context, REQ_CODE_DONE)
    cancelRequestCode(context, REQ_CODE_PRE_END)
    UjingLiveTrackingNotifier.cancel(context)
  }
}

class LaundryTimerReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    LaundryTimerScheduler.ensureChannel(context)
    val isDone = intent.getBooleanExtra("laundry_is_done", true)
    if (isDone) {
      UjingLiveTrackingNotifier.cancel(context)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    val notifId = intent.getIntExtra("laundry_notif_id", LaundryTimerScheduler.REQ_CODE_DONE)
    val title = intent.getStringExtra("laundry_title") ?: "U 净洗涤完成提醒"
    val body = intent.getStringExtra("laundry_body") ?: "请记得前往洗衣房及时取出衣物"
    val openIntent = PendingIntent.getActivity(
      context,
      notifId,
      Intent(context, MainActivity::class.java),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = NotificationCompat.Builder(context, LaundryTimerScheduler.CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_stat_togouni)
      .setContentTitle(title)
      .setContentText(body)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setAutoCancel(true)
      .setContentIntent(openIntent)
      .build()
    NotificationManagerCompat.from(context).notify(notifId, notification)
  }
}

class ClassReminderReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    ClassReminderScheduler.ensureChannel(context)
    val eventKey = intent.getStringExtra(ClassReminderScheduler.EXTRA_EVENT_KEY)
    if (!eventKey.isNullOrBlank()) {
      TguNotificationCenter.markAlertedEvents(context, listOf(eventKey))
    }

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    ) {
      val title = intent.getStringExtra("course_title") ?: "ToGoUni 上课提醒"
      val body = intent.getStringExtra("course_body") ?: "请准备前往教室"

      val openIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

      val notification = NotificationCompat.Builder(context, ClassReminderScheduler.CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_togouni)
        .setContentTitle(title)
        .setContentText(body)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        .setContentIntent(openIntent)
        .build()

      NotificationManagerCompat.from(context).notify(10042, notification)
    }

    // Chain the next upcoming class alarm so reminders keep firing without reopening MainActivity.
    val app = context.applicationContext as? ToGoUniApplication ?: return
    val pendingResult = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
      try {
        withTimeoutOrNull(8_000L) {
          val container = app.container
          val prefs = container.preferencesStore.getCurrent()
          if (prefs.classReminderEnabled) {
            val courses = container.repository.observeEffectiveCourses().first()
            val bells = container.repository.observeBellSlots().first()
            if (courses.isNotEmpty()) {
              ClassReminderScheduler.scheduleNextReminder(
                context = app,
                courses = courses,
                bellSlots = bells,
                currentWeek = prefs.computeCurrentWeek(),
                minutesBefore = prefs.classReminderMinutesBefore,
                totalWeeks = prefs.totalWeeks,
              )
            }
          }
        }
      } finally {
        pendingResult.finish()
      }
    }
  }
}
