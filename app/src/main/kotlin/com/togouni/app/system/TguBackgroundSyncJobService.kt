package com.togouni.app.system

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.glance.appwidget.updateAll
import com.togouni.app.ToGoUniApplication
import com.togouni.core.data.network.runSuspendCatching
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Optional user-controlled periodic background refresh built on Android's native JobScheduler
 * (zero extra dependencies). Only runs when the user explicitly turns on "后台定时拉取" in Settings.
 */
object TguBackgroundSyncScheduler {
  internal const val JOB_ID = 20042
  internal const val JOB_ID_UJING_IDLE_WATCH = 20043
  private const val MIN_IDLE_WATCH_INTERVAL_MS = 15L * 60_000L

  fun syncSchedule(context: Context, enabled: Boolean, intervalMinutes: Int) {
    val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
    if (!enabled) {
      scheduler.cancel(JOB_ID)
      return
    }
    val intervalMs = intervalMinutes.coerceIn(15, 360) * 60_000L
    val existing = scheduler.getPendingJob(JOB_ID)
    if (existing != null && existing.intervalMillis == intervalMs && existing.isPersisted) {
      return
    }
    val info = JobInfo.Builder(
      JOB_ID,
      ComponentName(context, TguBackgroundSyncJobService::class.java),
    )
      .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
      .setPeriodic(intervalMs)
      .setPersisted(true)
      .build()
    scheduler.schedule(info)
  }

  /**
   * Independent periodic scheduler for active Ujing `IDLE_WATCH` tasks.
   * Runs whenever at least one machine is being watched and cancels itself automatically once empty,
   * independent of the global `backgroundSyncEnabled` setting.
   */
  fun syncIdleWatchSchedule(context: Context, hasActiveWatch: Boolean) {
    val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
    if (!hasActiveWatch) {
      scheduler.cancel(JOB_ID_UJING_IDLE_WATCH)
      return
    }
    val existing = scheduler.getPendingJob(JOB_ID_UJING_IDLE_WATCH)
    if (existing != null && existing.intervalMillis == MIN_IDLE_WATCH_INTERVAL_MS && existing.isPersisted) {
      return
    }
    val info = JobInfo.Builder(
      JOB_ID_UJING_IDLE_WATCH,
      ComponentName(context, TguBackgroundSyncJobService::class.java),
    )
      .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
      .setPeriodic(MIN_IDLE_WATCH_INTERVAL_MS)
      .setPersisted(true)
      .build()
    scheduler.schedule(info)
  }
}

class TguBackgroundSyncJobService : JobService() {
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var activeJob: Job? = null
  @Volatile private var stoppedBySystem = false

  override fun onStartJob(params: JobParameters): Boolean {
    val app = application as? ToGoUniApplication ?: return false
    val container = app.container
    stoppedBySystem = false
    activeJob?.cancel()
    activeJob = serviceScope.launch {
      try {
        if (params.jobId == TguBackgroundSyncScheduler.JOB_ID_UJING_IDLE_WATCH) {
          runIdleWatchProbe(container)
          return@launch
        }
        val prefs = container.preferencesStore.getCurrent()
        if (!prefs.backgroundSyncEnabled) {
          TguBackgroundSyncScheduler.syncSchedule(this@TguBackgroundSyncJobService, false, prefs.backgroundSyncIntervalMinutes)
          return@launch
        }
        coroutineScope {
          val tasks = buildList {
            if (prefs.electricityAlertEnabled && prefs.savedElectricity != null) {
              add(async {
                if (runSuspendCatching { container.wxyktCoordinator.hasToken() }.getOrDefault(false)) {
                  runSuspendCatching { container.wxyktCoordinator.refreshSavedElectricity() }
                }
              })
            }
            if (prefs.ujingBalanceAlertEnabled) {
              add(async {
                if (runSuspendCatching { container.ujingCoordinator.isLoggedIn() }.getOrDefault(false)) {
                  runSuspendCatching { container.ujingCoordinator.refreshBalance() }
                }
              })
            }
            if (prefs.chaoxingAlertEnabled) {
              add(async {
                if (runSuspendCatching { container.chaoxingCoordinator.hasSavedSession() }.getOrDefault(false)) {
                  runSuspendCatching { container.chaoxingCoordinator.probeHealth() }
                }
              })
            }
            if (prefs.jwxsKeepAliveEnabled || prefs.examReminderEnabled) {
              add(async {
                if (runSuspendCatching { container.jwxsCoordinator.hasSavedSession() }.getOrDefault(false)) {
                  runSuspendCatching { container.jwxsCoordinator.silentKeepAliveAndSyncExams() }
                }
              })
            }
          }
          tasks.awaitAll()
        }

        val updatedPrefs = container.preferencesStore.getCurrent()
        val todos = runSuspendCatching { container.repository.observeChaoxingTodos().first() }.getOrDefault(emptyList())
        val notices = runSuspendCatching { container.repository.observeChaoxingNotices().first() }.getOrDefault(emptyList())
        val libReservations = runSuspendCatching { container.repository.observeChaoxingLibraryReservations().first() }.getOrDefault(emptyList())
        TguNotificationCenter.evaluateAndDispatchAlerts(
          context = this@TguBackgroundSyncJobService,
          prefs = updatedPrefs,
          chaoxingTodos = todos,
          chaoxingNotices = notices,
          libraryReservations = libReservations,
        )
        runSuspendCatching { TodayScheduleWidget.updateIfChanged(this@TguBackgroundSyncJobService) }
        runSuspendCatching {
          val courses = container.repository.getEffectiveCoursesOnce()
          if (updatedPrefs.classReminderEnabled && courses.isNotEmpty()) {
            val bells = container.repository.getBellSlotsOnce()
            val currentWeek = updatedPrefs.computeCurrentWeek(LocalDate.now(ZoneId.of("Asia/Shanghai")))
            ClassReminderScheduler.scheduleNextReminder(
              context = this@TguBackgroundSyncJobService,
              courses = courses,
              bellSlots = bells,
              currentWeek = currentWeek,
              minutesBefore = updatedPrefs.classReminderMinutesBefore,
              totalWeeks = updatedPrefs.totalWeeks,
            )
          } else {
            ClassReminderScheduler.cancel(this@TguBackgroundSyncJobService)
          }
        }
      } finally {
        if (!stoppedBySystem) {
          jobFinished(params, false)
        }
      }
    }
    return true
  }

  private suspend fun runIdleWatchProbe(container: com.togouni.app.AppContainer) {
    val watched = runSuspendCatching { container.repository.getActiveIdleWatchMachinesOnce() }.getOrDefault(emptyList())
    if (watched.isEmpty()) {
      TguBackgroundSyncScheduler.syncIdleWatchSchedule(this, hasActiveWatch = false)
      return
    }
    val loggedIn = runSuspendCatching { container.ujingCoordinator.isLoggedIn() }.getOrDefault(false)
    if (!loggedIn) return

    var remainingActive = 0
    for (machine in watched) {
      val probe = runSuspendCatching { container.ujingCoordinator.probeTrackedMachine(machine).getOrNull() }.getOrNull()
      val now = System.currentTimeMillis()
      if (probe != null && probe.isIdleNow) {
        TguNotificationCenter.notifyUjingMachineIdle(this, machine.label, probe.statusText)
        runSuspendCatching {
          container.repository.upsertTrackedUjingMachine(
            machine.copy(
              active = false,
              lastStatusText = probe.statusText,
              lastCheckedAtEpochMs = now,
              notifiedDone = true,
            ),
          )
        }
      } else {
        remainingActive++
        if (probe != null) {
          runSuspendCatching {
            container.repository.upsertTrackedUjingMachine(
              machine.copy(lastStatusText = probe.statusText, lastCheckedAtEpochMs = now),
            )
          }
        }
      }
    }
    if (remainingActive == 0) {
      TguBackgroundSyncScheduler.syncIdleWatchSchedule(this, hasActiveWatch = false)
    }
  }

  override fun onStopJob(params: JobParameters): Boolean {
    stoppedBySystem = true
    activeJob?.cancel()
    return true
  }

  override fun onDestroy() {
    super.onDestroy()
    serviceScope.cancel()
  }
}
