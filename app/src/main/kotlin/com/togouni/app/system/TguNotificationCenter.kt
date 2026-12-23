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
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.extractChaoxingExamNoticeHint
import com.togouni.core.model.extractElectricityNumericKwh
import com.togouni.core.model.stripCampusName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Unified local notification center managing categorized campus alert channels:
 * JWXS official exam reminders, Chaoxing alerts (sign-in/DDL/exams), low-balance warnings, and anti-spam throttling.
 */
object TguNotificationCenter {
  const val CHANNEL_EXAM_REMINDERS = "tgu_exam_reminders"
  const val CHANNEL_LOW_ELECTRICITY = "tgu_low_electricity"
  const val CHANNEL_LOW_UJING_BALANCE = "tgu_low_ujing_balance"
  const val CHANNEL_CHAOXING_ALERTS = "tgu_chaoxing_alerts"
  const val CHANNEL_PARCEL_ALERTS = "tgu_parcel_alerts"

  private const val PREFS_NAME = "tgu_notification_throttle"
  private const val KEY_LAST_ELEC_PREFIX = "last_elec_"
  private const val KEY_LAST_UJING_MS = "last_ujing_ms"
  private const val KEY_LEGACY_ALERTED_IDS = "alerted_event_ids"
  private const val KEY_ALERTED_IDS_ORDERED = "alerted_event_ids_ordered_v2"
  private const val MAX_ORDERED_ALERT_IDS = 200
  private const val TWELVE_HOURS_MS = 12L * 3_600_000L
  private const val TWENTY_FOUR_HOURS_MS = 24L * 3_600_000L

  internal const val NOTIF_ID_JWXS_EXAM = 10044
  private const val NOTIF_ID_ELECTRICITY = 10045
  private const val NOTIF_ID_UJING_BALANCE = 10046
  private const val NOTIF_ID_CHAOXING_SIGNIN = 10047
  private const val NOTIF_ID_CHAOXING_EXAM = 10048
  private const val NOTIF_ID_CHAOXING_EXAM_NOTICE = 10049
  private const val NOTIF_ID_CHAOXING_DDL = 10050
  private const val NOTIF_ID_CHAOXING_LIBRARY_CHECKIN = 10051
  private const val NOTIF_ID_UJING_IDLE_WATCH = 10053
  private const val NOTIF_ID_PARCEL_ARRIVAL = 10054

  private val throttleLock = Any()
  private val FIRST_DECIMAL_REGEX = Regex("""-?\d+(?:\.\d+)?""")

  fun ensureAllChannels(context: Context) {
    ClassReminderScheduler.ensureChannel(context)
    LaundryTimerScheduler.ensureChannel(context)
    UjingLiveTrackingNotifier.ensureChannel(context)
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channels = listOf(
      NotificationChannel(
        CHANNEL_EXAM_REMINDERS,
        "教务考试通知",
        NotificationManager.IMPORTANCE_HIGH,
      ).apply { description = "天工大教务系统正式考试安排的考前定时提醒" },
      NotificationChannel(
        CHANNEL_LOW_ELECTRICITY,
        "电费余额不足通知",
        NotificationManager.IMPORTANCE_HIGH,
      ).apply { description = "宿舍剩余电量或电费低于预警阈值时提醒" },
      NotificationChannel(
        CHANNEL_LOW_UJING_BALANCE,
        "U 净余额不足通知",
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply { description = "U 净小票余额低于预警阈值时提醒" },
      NotificationChannel(
        CHANNEL_CHAOXING_ALERTS,
        "学习通通知",
        NotificationManager.IMPORTANCE_HIGH,
      ).apply { description = "学习通签到、24 小时内截止作业与学习通考试通知" },
      NotificationChannel(
        CHANNEL_PARCEL_ALERTS,
        "快递与取件提醒",
        NotificationManager.IMPORTANCE_HIGH,
      ).apply { description = "手机本地识别到新取件码或快递状态更新时提醒" },
    )
    channels.forEach { manager.createNotificationChannel(it) }
  }

  /**
   * Posts a privacy-safe local notification when new parcel pickup code(s) are ingested.
   * Deliberately omits raw pickup codes and waybill numbers from the lock-screen preview.
   */
  fun notifyParcelPickupAdded(
    context: Context,
    addedCount: Int,
    stationHint: String,
  ) {
    if (addedCount <= 0 || !hasNotificationPermission(context)) return
    ensureAllChannels(context)
    val launchIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val pendingIntent = PendingIntent.getActivity(
      context,
      NOTIF_ID_PARCEL_ARRIVAL,
      launchIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val title = if (addedCount == 1) "收到 1 件新待取快递" else "收到 $addedCount 件新待取快递"
    val body = if (stationHint.isNotBlank()) {
      "已收录至快递看板（$stationHint），点击查看取件码"
    } else {
      "已收录至快递看板，点击查看取件码"
    }
    val notification = NotificationCompat.Builder(context, CHANNEL_PARCEL_ALERTS)
      .setSmallIcon(R.drawable.ic_launcher_foreground)
      .setContentTitle(title)
      .setContentText(body)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setAutoCancel(true)
      .setContentIntent(pendingIntent)
      .build()
    if (!hasNotificationPermission(context)) return
    try {
      NotificationManagerCompat.from(context).notify(NOTIF_ID_PARCEL_ARRIVAL, notification)
    } catch (_: SecurityException) {
      // User revoked POST_NOTIFICATIONS at runtime.
    }
  }

  fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

  /** Pure ordered-dedup merger keeping the most recent [maxSize] distinct keys in insertion order. */
  internal fun mergeOrderedAlertKeys(
    existing: List<String>,
    added: Collection<String>,
    maxSize: Int = MAX_ORDERED_ALERT_IDS,
  ): List<String> {
    val ordered = LinkedHashSet<String>()
    existing.forEach { raw ->
      val k = raw.replace('\n', ' ').replace('\r', ' ').trim()
      if (k.isNotEmpty()) ordered += k
    }
    added.forEach { raw ->
      val k = raw.replace('\n', ' ').replace('\r', ' ').trim()
      if (k.isNotEmpty()) {
        ordered.remove(k)
        ordered += k
      }
    }
    val list = ordered.toList()
    return if (list.size > maxSize) list.takeLast(maxSize) else list
  }

  private fun readOrderedAlertKeysLocked(prefs: android.content.SharedPreferences): MutableList<String> {
    val orderedRaw = runCatching { prefs.getString(KEY_ALERTED_IDS_ORDERED, null) }.getOrNull()
    if (orderedRaw != null) {
      return orderedRaw.split('\n').filter { it.isNotBlank() }.toMutableList()
    }
    // One-time safe migration from legacy unordered StringSet key without ClassCastException.
    val legacy = runCatching { prefs.getStringSet(KEY_LEGACY_ALERTED_IDS, emptySet()).orEmpty() }
      .getOrDefault(emptySet())
    val migrated = mergeOrderedAlertKeys(emptyList(), legacy)
    if (legacy.isNotEmpty() || prefs.contains(KEY_LEGACY_ALERTED_IDS)) {
      prefs.edit()
        .putString(KEY_ALERTED_IDS_ORDERED, migrated.joinToString("\n"))
        .remove(KEY_LEGACY_ALERTED_IDS)
        .apply()
    }
    return migrated.toMutableList()
  }

  internal fun readAlertedEventsSnapshot(context: Context): Set<String> = synchronized(throttleLock) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    readOrderedAlertKeysLocked(prefs).toSet()
  }

  internal fun markAlertedEvents(context: Context, keys: Collection<String>) {
    if (keys.isEmpty()) return
    synchronized(throttleLock) {
      val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      val existing = readOrderedAlertKeysLocked(prefs)
      val merged = mergeOrderedAlertKeys(existing, keys)
      prefs.edit()
        .putString(KEY_ALERTED_IDS_ORDERED, merged.joinToString("\n"))
        .remove(KEY_LEGACY_ALERTED_IDS)
        .apply()
    }
  }

  /**
   * Evaluates current state against user notification preferences and dispatches throttled
   * local alerts without spamming duplicate notifications.
   */
  fun evaluateAndDispatchAlerts(
    context: Context,
    prefs: TguAppPreferences,
    savedElectricity: SavedElectricityState? = prefs.savedElectricity,
    ujingBalance: UjingBalance? = prefs.ujingBalance,
    jwxsExams: List<JwxsExamItem> = prefs.savedJwxsExams,
    chaoxingTodos: List<ChaoxingTodoItem> = emptyList(),
    chaoxingNotices: List<ChaoxingNotice> = emptyList(),
    libraryReservations: List<ChaoxingLibraryReservation> = emptyList(),
    nowEpochMs: Long = System.currentTimeMillis(),
  ) {
    ensureAllChannels(context)

    // Keep JWXS exam alarm synchronized regardless of immediate notification throttling.
    if (prefs.examReminderEnabled) {
      ExamReminderScheduler.scheduleNextExam(
        context = context,
        exams = jwxsExams,
        minutesBefore = prefs.examReminderMinutesBefore,
        nowEpochMs = nowEpochMs,
      )
    } else {
      ExamReminderScheduler.cancel(context)
    }

    if (!hasNotificationPermission(context)) return

    synchronized(throttleLock) {
      val throttlePrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      val existingOrdered = readOrderedAlertKeysLocked(throttlePrefs)
      val alertedIds = existingOrdered.toMutableSet()
      val newlyAlerted = mutableListOf<String>()

      // 1. Low Dorm Electricity Alert
      if (prefs.electricityAlertEnabled && savedElectricity != null) {
        val reading = parseElectricityNumericValue(savedElectricity.summaryValue, savedElectricity.details)
        if (reading != null && reading < prefs.electricityAlertThreshold.toDouble()) {
          val roomKey = KEY_LAST_ELEC_PREFIX + savedElectricity.roomLabel.hashCode()
          val lastAt = throttlePrefs.getLong(roomKey, 0L)
          if (nowEpochMs - lastAt >= TWELVE_HOURS_MS) {
            val roomLabel = stripCampusName(savedElectricity.roomLabel).ifBlank { "当前宿舍" }
            val summary = savedElectricity.summaryValue.ifBlank { String.format(Locale.US, "%.2f", reading) }
            postNotification(
              context = context,
              channelId = CHANNEL_LOW_ELECTRICITY,
              notificationId = NOTIF_ID_ELECTRICITY,
              title = "宿舍电费余额不足",
              body = "$roomLabel 当前余量 $summary（低于预警值 ${prefs.electricityAlertThreshold} 度），请及时充值",
            )
            throttlePrefs.edit().putLong(roomKey, nowEpochMs).apply()
          }
        }
      }

      // 2. Low U净 Balance Alert
      if (prefs.ujingBalanceAlertEnabled && ujingBalance != null) {
        val thresholdFen = prefs.ujingBalanceAlertThresholdYuan.toLong() * 100L
        if (ujingBalance.totalBalance.fen < thresholdFen) {
          val lastAt = throttlePrefs.getLong(KEY_LAST_UJING_MS, 0L)
          if (nowEpochMs - lastAt >= TWELVE_HOURS_MS) {
            postNotification(
              context = context,
              channelId = CHANNEL_LOW_UJING_BALANCE,
              notificationId = NOTIF_ID_UJING_BALANCE,
              title = "U 净小票余额不足",
              body = "当前 U 净余额 ${ujingBalance.totalBalance.formatYuan()}（低于 ¥${prefs.ujingBalanceAlertThresholdYuan}），影响洗浴/饮水前请及时充值",
            )
            throttlePrefs.edit().putLong(KEY_LAST_UJING_MS, nowEpochMs).apply()
          }
        }
      }

      // 3. Chaoxing Alerts (online exams, exam notices, sign-ins, 24h DDL, library check-in — strictly decoupled from JWXS exam reminders)
      if (prefs.chaoxingAlertEnabled) {
        val selected = selectChaoxingAlertsForDispatch(
          chaoxingTodos = chaoxingTodos,
          chaoxingNotices = chaoxingNotices,
          libraryReservations = libraryReservations,
          alertedIds = alertedIds,
          nowEpochMs = nowEpochMs,
        )
        if (selected.upcomingCxExams.isNotEmpty()) {
          val first = selected.upcomingCxExams.first()
          val extra = if (selected.upcomingCxExams.size > 1) " 等 ${selected.upcomingCxExams.size} 项" else ""
          val ddl = first.deadlineText.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()
          postNotification(
            context = context,
            channelId = CHANNEL_CHAOXING_ALERTS,
            notificationId = NOTIF_ID_CHAOXING_EXAM,
            title = "学习通考试提醒",
            body = "${first.courseName.ifBlank { "课程考试" }}：${first.title}$ddl$extra",
          )
          selected.upcomingCxExams.forEach {
            val k = "cx_exam_${it.id}"
            alertedIds += k
            newlyAlerted += k
          }
        }
        if (selected.examNotices.isNotEmpty()) {
          val first = selected.examNotices.first()
          val extra = if (selected.examNotices.size > 1) " 等 ${selected.examNotices.size} 条" else ""
          postNotification(
            context = context,
            channelId = CHANNEL_CHAOXING_ALERTS,
            notificationId = NOTIF_ID_CHAOXING_EXAM_NOTICE,
            title = "学习通考试通知",
            body = "${first.title}$extra",
          )
          selected.examNotices.forEach {
            val k = "cx_exam_notice_${it.id}"
            alertedIds += k
            newlyAlerted += k
          }
        }
        if (selected.newSignIns.isNotEmpty()) {
          val first = selected.newSignIns.first()
          val extra = if (selected.newSignIns.size > 1) "（共 ${selected.newSignIns.size} 条签到）" else ""
          postNotification(
            context = context,
            channelId = CHANNEL_CHAOXING_ALERTS,
            notificationId = NOTIF_ID_CHAOXING_SIGNIN,
            title = "学习通签到提醒$extra",
            body = first.title,
          )
          selected.newSignIns.forEach {
            val k = "cx_sign_${it.id}"
            alertedIds += k
            newlyAlerted += k
          }
        }
        if (selected.urgentTodos.isNotEmpty()) {
          val first = selected.urgentTodos.first()
          val extra = if (selected.urgentTodos.size > 1) " 等 ${selected.urgentTodos.size} 项即将截止" else ""
          postNotification(
            context = context,
            channelId = CHANNEL_CHAOXING_ALERTS,
            notificationId = NOTIF_ID_CHAOXING_DDL,
            title = "学习通作业临近截止",
            body = "${first.courseName} · ${first.title}（${first.deadlineText.ifBlank { "24 小时内截止" }}）$extra",
          )
          selected.urgentTodos.forEach {
            val k = "cx_ddl_${it.id}"
            alertedIds += k
            newlyAlerted += k
          }
        }
        if (selected.upcomingLibCheckIns.isNotEmpty()) {
          val first = selected.upcomingLibCheckIns.first()
          val seatLabel = first.seatNum.takeIf(String::isNotBlank)?.let { "${it}号座" }.orEmpty()
          val slotLabel = first.timeSlotText.takeIf(String::isNotBlank)?.let { "（$it）" }.orEmpty()
          postNotification(
            context = context,
            channelId = CHANNEL_CHAOXING_ALERTS,
            notificationId = NOTIF_ID_CHAOXING_LIBRARY_CHECKIN,
            title = "图书馆即将到馆签到",
            body = "${first.roomName} $seatLabel$slotLabel 即将开始，请到馆扫码签到防违约",
          )
          selected.upcomingLibCheckIns.forEach {
            val k = "cx_lib_checkin_${it.reservationId}"
            alertedIds += k
            newlyAlerted += k
          }
        }
      }

      if (newlyAlerted.isNotEmpty()) {
        val merged = mergeOrderedAlertKeys(existingOrdered, newlyAlerted)
        throttlePrefs.edit()
          .putString(KEY_ALERTED_IDS_ORDERED, merged.joinToString("\n"))
          .remove(KEY_LEGACY_ALERTED_IDS)
          .apply()
      }
    }
  }

  /** Extracts numeric electricity balance (kWh or yuan) from IEC summaryValue or details map. */
  fun parseElectricityNumericValue(
    summaryValue: String,
    details: Map<String, String> = emptyMap(),
  ): Double? {
    extractElectricityNumericKwh(summaryValue)?.let { return it }
    for ((k, v) in details) {
      if (k.contains("余") || k.contains("电") || k.contains("额") || k.contains("度")) {
        extractElectricityNumericKwh(v)?.let { return it }
      }
    }
    return null
  }

  /** Dispatches a one-shot idle-available alert when a watched Ujing washer/dryer becomes free. */
  fun notifyUjingMachineIdle(context: Context, machineLabel: String, detailText: String) {
    ensureAllChannels(context)
    postNotification(
      context = context,
      channelId = LaundryTimerScheduler.CHANNEL_ID,
      notificationId = NOTIF_ID_UJING_IDLE_WATCH,
      title = "蹲守设备已空闲：$machineLabel",
      body = detailText.ifBlank { "现在可以前往使用并下单" },
    )
  }

  internal data class ChaoxingAlertBatch(
    val upcomingCxExams: List<ChaoxingTodoItem>,
    val examNotices: List<ChaoxingNotice>,
    val newSignIns: List<ChaoxingNotice>,
    val urgentTodos: List<ChaoxingTodoItem>,
    val upcomingLibCheckIns: List<ChaoxingLibraryReservation>,
  )

  internal fun selectChaoxingAlertsForDispatch(
    chaoxingTodos: List<ChaoxingTodoItem>,
    chaoxingNotices: List<ChaoxingNotice>,
    libraryReservations: List<ChaoxingLibraryReservation>,
    alertedIds: Set<String>,
    nowEpochMs: Long,
  ): ChaoxingAlertBatch {
    val chinaZone = java.time.ZoneId.of("Asia/Shanghai")
    val today = java.time.Instant.ofEpochMilli(nowEpochMs).atZone(chinaZone).toLocalDate()
    val staleCutoffMs = nowEpochMs - 45L * 86_400_000L
    return ChaoxingAlertBatch(
      upcomingCxExams = chaoxingTodos.filter { item ->
        val ddl = item.deadlineEpochMs
        item.isPending && item.isExam && (ddl == null || ddl >= nowEpochMs) && "cx_exam_${item.id}" !in alertedIds
      },
      examNotices = chaoxingNotices.filter { notice ->
        if (!notice.isExamRelated || "cx_exam_notice_${notice.id}" in alertedIds) return@filter false
        val hint = extractChaoxingExamNoticeHint(
          title = notice.title,
          preview = notice.preview,
          publishedAt = notice.publishedAt,
          nowEpochMs = nowEpochMs,
        )
        val extractedDate = hint.examDateIso.takeIf(String::isNotBlank)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        if (extractedDate != null && extractedDate.isBefore(today)) return@filter false
        val pubMs = notice.publishedEpochMs(nowEpochMs)
        if (pubMs != null && pubMs < staleCutoffMs && extractedDate == null) return@filter false
        true
      },
      newSignIns = chaoxingNotices.filter { notice ->
        notice.isSignInRelated && "cx_sign_${notice.id}" !in alertedIds
      },
      urgentTodos = chaoxingTodos.filter { item ->
        val ddl = item.deadlineEpochMs
        item.isPending && !item.isExam &&
          ddl != null &&
          ddl in nowEpochMs..(nowEpochMs + TWENTY_FOUR_HOURS_MS) &&
          "cx_ddl_${item.id}" !in alertedIds
      },
      upcomingLibCheckIns = libraryReservations.filter { res ->
        val startMs = parseLibraryReservationStartEpochMs(res) ?: return@filter false
        val alreadyCheckedIn = res.statusText.contains("已签到") || res.statusText.contains("使用中") || res.statusText.contains("暂离")
        res.isActive && !alreadyCheckedIn &&
          startMs in (nowEpochMs - FIFTEEN_MINUTES_MS)..(nowEpochMs + FIFTEEN_MINUTES_MS) &&
          "cx_lib_checkin_${res.reservationId}" !in alertedIds
      },
    )
  }

  fun examOccurrenceKey(exam: JwxsExamItem): String =
    "exam_${exam.id}_${exam.startEpochMs ?: 0L}"

  fun findNextUpcomingJwxsExam(
    exams: List<JwxsExamItem>,
    nowEpochMs: Long = System.currentTimeMillis(),
    excludedKeys: Set<String> = emptySet(),
  ): JwxsExamItem? =
    exams
      .filter {
        val start = it.startEpochMs
        start != null && start > nowEpochMs && examOccurrenceKey(it) !in excludedKeys
      }
      .minByOrNull { it.startEpochMs!! }

  private const val FIFTEEN_MINUTES_MS = 15L * 60_000L

  internal fun parseLibraryReservationStartEpochMs(res: ChaoxingLibraryReservation): Long? {
    res.startEpochMs?.takeIf { it > 0L }?.let { return it }
    val rawSlot = res.timeSlotText.trim()
    val rawDay = res.dayText.trim()
    if (rawSlot.isBlank()) return null
    val zone = java.time.ZoneId.of("Asia/Shanghai")
    val fullMatch = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})[ T](\d{1,2}):(\d{2})""").find(rawSlot)
    if (fullMatch != null) {
      return runCatching {
        val (y, m, d, h, min) = fullMatch.destructured
        java.time.LocalDateTime.of(y.toInt(), m.toInt(), d.toInt(), h.toInt(), min.toInt())
          .atZone(zone).toInstant().toEpochMilli()
      }.getOrNull()
    }
    val timeMatch = Regex("""(\d{1,2}):(\d{2})""").find(rawSlot) ?: return null
    val (hh, mm) = timeMatch.destructured
    val date = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""").find(rawDay)?.let { m ->
      runCatching { java.time.LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
    } ?: Regex("""(\d{1,2})-(\d{1,2})""").find(rawDay)?.let { m ->
      val nowYear = java.time.LocalDate.now(zone).year
      runCatching { java.time.LocalDate.of(nowYear, m.groupValues[1].toInt(), m.groupValues[2].toInt()) }.getOrNull()
    } ?: java.time.LocalDate.now(zone)
    return runCatching {
      date.atTime(hh.toInt(), mm.toInt()).atZone(zone).toInstant().toEpochMilli()
    }.getOrNull()
  }

  internal fun postNotification(
    context: Context,
    channelId: String,
    notificationId: Int,
    title: String,
    body: String,
  ) {
    if (!hasNotificationPermission(context)) return
    val openIntent = PendingIntent.getActivity(
      context,
      notificationId,
      Intent(context, MainActivity::class.java),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = NotificationCompat.Builder(context, channelId)
      .setSmallIcon(R.drawable.ic_stat_togouni)
      .setContentTitle(title)
      .setContentText(body)
      .setStyle(NotificationCompat.BigTextStyle().bigText(body))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setAutoCancel(true)
      .setContentIntent(openIntent)
      .build()
    try {
      NotificationManagerCompat.from(context).notify(notificationId, notification)
    } catch (_: SecurityException) {
      // User revoked POST_NOTIFICATIONS at runtime.
    }
  }
}

object ExamReminderScheduler {
  private const val EXTRA_TITLE = "exam_title"
  private const val EXTRA_BODY = "exam_body"
  internal const val EXTRA_EVENT_KEY = "exam_event_key"
  private const val REQ_CODE = TguNotificationCenter.NOTIF_ID_JWXS_EXAM

  fun scheduleNextExam(
    context: Context,
    exams: List<JwxsExamItem>,
    minutesBefore: Int,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): String? {
    TguNotificationCenter.ensureAllChannels(context)
    val excluded = TguNotificationCenter.readAlertedEventsSnapshot(context).toMutableSet()

    while (true) {
      val next = TguNotificationCenter.findNextUpcomingJwxsExam(exams, nowEpochMs, excluded) ?: run {
        cancel(context)
        return null
      }
      val startMs = next.startEpochMs ?: return null
      val eventKey = TguNotificationCenter.examOccurrenceKey(next)
      val leadMs = minutesBefore.coerceIn(30, 2880) * 60_000L
      val triggerMs = startMs - leadMs

      val placePart = listOfNotNull(
        next.place.takeIf(String::isNotBlank),
        next.seat.takeIf(String::isNotBlank)?.let { "座位 $it" },
      ).joinToString(" · ")
      val body = listOfNotNull(
        next.timeText.takeIf(String::isNotBlank),
        placePart.takeIf(String::isNotBlank),
      ).joinToString(" · ").ifBlank { "请提前备好证件前往考场" }
      val title = "即将考试：${next.courseName}"

      if (triggerMs <= nowEpochMs) {
        // Inside lead window: only mark & post when notification permission is granted, and use
        // per-exam IDs so two same-day exams inside a 1-day lead window never overwrite each other.
        if (TguNotificationCenter.hasNotificationPermission(context)) {
          TguNotificationCenter.markAlertedEvents(context, listOf(eventKey))
          val notifId = REQ_CODE + ((eventKey.hashCode() and 0x7FFF) % 500) + 1
          TguNotificationCenter.postNotification(
            context = context,
            channelId = TguNotificationCenter.CHANNEL_EXAM_REMINDERS,
            notificationId = notifId,
            title = title,
            body = body,
          )
        }
        excluded += eventKey
        continue
      }

      val intent = Intent(context, ExamReminderReceiver::class.java).apply {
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
      return next.courseName
    }
  }

  fun cancel(context: Context) {
    val intent = Intent(context, ExamReminderReceiver::class.java)
    val pi = PendingIntent.getBroadcast(
      context,
      REQ_CODE,
      intent,
      PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) ?: return
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    alarmManager.cancel(pi)
  }
}

class ExamReminderReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    TguNotificationCenter.ensureAllChannels(context)
    val eventKey = intent.getStringExtra(ExamReminderScheduler.EXTRA_EVENT_KEY)
    if (!eventKey.isNullOrBlank()) {
      TguNotificationCenter.markAlertedEvents(context, listOf(eventKey))
    }

    val title = intent.getStringExtra("exam_title") ?: "考试提醒"
    val body = intent.getStringExtra("exam_body") ?: "请携带有效证件按时参加考试"
    TguNotificationCenter.postNotification(
      context = context,
      channelId = TguNotificationCenter.CHANNEL_EXAM_REMINDERS,
      notificationId = TguNotificationCenter.NOTIF_ID_JWXS_EXAM,
      title = title,
      body = body,
    )

    // Chain the next upcoming JWXS exam alarm.
    val app = context.applicationContext as? ToGoUniApplication ?: return
    val pendingResult = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
      try {
        withTimeoutOrNull(8_000L) {
          val prefs = app.container.preferencesStore.getCurrent()
          if (prefs.examReminderEnabled) {
            ExamReminderScheduler.scheduleNextExam(
              context = app,
              exams = prefs.savedJwxsExams,
              minutesBefore = prefs.examReminderMinutesBefore,
            )
          }
        }
      } finally {
        pendingResult.finish()
      }
    }
  }
}
