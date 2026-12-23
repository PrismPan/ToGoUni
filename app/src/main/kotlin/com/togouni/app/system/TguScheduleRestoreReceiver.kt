package com.togouni.app.system

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.togouni.app.ToGoUniApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Restores local AlarmManager reminders (class, exam, active laundry timer) and periodic
 * JobScheduler sync after device reboot, clock/timezone change, app update, or exact-alarm grant.
 */
class TguScheduleRestoreReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action ?: return
    if (action !in ALLOWED_ACTIONS) return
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

          if (prefs.examReminderEnabled && prefs.savedJwxsExams.isNotEmpty()) {
            ExamReminderScheduler.scheduleNextExam(
              context = app,
              exams = prefs.savedJwxsExams,
              minutesBefore = prefs.examReminderMinutesBefore,
            )
          }

          val activeLaundry = prefs.activeUjingSession
          if (activeLaundry != null && activeLaundry.expectedEndEpochMs > System.currentTimeMillis()) {
            LaundryTimerScheduler.schedule(app, activeLaundry)
          }

          val activeIdleWatches = container.repository.getActiveIdleWatchMachinesOnce()
          TguBackgroundSyncScheduler.syncIdleWatchSchedule(
            context = app,
            hasActiveWatch = activeIdleWatches.isNotEmpty(),
          )

          TguBackgroundSyncScheduler.syncSchedule(
            context = app,
            enabled = prefs.backgroundSyncEnabled,
            intervalMinutes = prefs.backgroundSyncIntervalMinutes,
          )
        }
      } finally {
        pendingResult.finish()
      }
    }
  }

  companion object {
    private val ALLOWED_ACTIONS = setOf(
      Intent.ACTION_BOOT_COMPLETED,
      Intent.ACTION_TIME_CHANGED,
      Intent.ACTION_TIMEZONE_CHANGED,
      Intent.ACTION_MY_PACKAGE_REPLACED,
      AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
    )
  }
}
