package com.togouni.connector.jwxs

import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.TguPreferencesGateway
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.CampusConnectorContract
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.JwxsFreeClassroomCacheResolver
import com.togouni.core.model.JwxsFreeClassroomCacheSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Orchestrates JWXS login/sync into Room SSOT, DataStore term metadata, and ConnectorHealth.
 */
class JwxsSyncCoordinator(
  private val client: JwxsClient,
  private val repository: CampusHubStore,
  private val preferencesStore: TguPreferencesGateway,
) : CampusConnectorContract {

  override val descriptor: CampusConnectorDescriptor = CampusConnectorDescriptor(
    id = CampusConnectorId.JWXS,
    title = "教务系统",
    subtitle = "课表自动导入 · 精准作息 · 校历推算",
    supportsOfflineCache = true,
    requiresCleartextHttp = false,
    phaseTag = "V0.5",
  )

  private val freeClassroomCacheMutex = Mutex()

  override suspend fun probeHealth(): ConnectorHealth {
    val now = System.currentTimeMillis()
    val hasCachedCourses = runSuspendCatching { repository.observeCourses().first().isNotEmpty() }.getOrDefault(false)
    if (!hasSavedSession()) {
      val hasStudentId = !preferencesStore.getCurrent().jwxsStudentId.isNullOrBlank()
      return if (hasCachedCourses || hasStudentId) {
        val health = ConnectorHealth(
          id = CampusConnectorId.JWXS,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.SESSION_EXPIRED,
          summary = if (hasCachedCourses) {
            "离线课表可用 · 教务闲置自然超时，重同步时再登录"
          } else {
            "教务登录态已过期，请重新登录"
          },
          lastSyncedEpochMs = now,
        )
        repository.updateHealth(health)
        health
      } else {
        ConnectorHealth(
          id = CampusConnectorId.JWXS,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.NOT_CONFIGURED,
          summary = "未绑定学号，点击课表页同步",
          lastSyncedEpochMs = null,
        )
      }
    }

    return client.keepAliveAndFetchExams().fold(
      onSuccess = { exams ->
        if (exams.isNotEmpty()) {
          preferencesStore.saveJwxsExams(exams)
        }
        val courseCount = runSuspendCatching { repository.observeCourses().first().size }.getOrDefault(0)
        val examSuffix = if (exams.isNotEmpty()) " · ${exams.size} 场考试" else ""
        val health = ConnectorHealth(
          id = CampusConnectorId.JWXS,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.HEALTHY,
          summary = if (courseCount > 0) {
            "已同步 $courseCount 条课表安排$examSuffix"
          } else {
            "教务会话正常$examSuffix"
          },
          lastSyncedEpochMs = now,
        )
        repository.updateHealth(health)
        health
      },
      onFailure = { err ->
        val status = when {
          err is JwxsSessionExpiredException -> ConnectorStatus.SESSION_EXPIRED
          hasCachedCourses -> ConnectorStatus.DEGRADED
          else -> ConnectorStatus.ERROR
        }
        val summary = when {
          status == ConnectorStatus.SESSION_EXPIRED && hasCachedCourses ->
            "离线课表可用 · 教务闲置自然超时，重同步时再登录"
          status == ConnectorStatus.DEGRADED ->
            "离线课表可用 · ${err.message ?: "网络连接受限"}"
          else -> err.message ?: "教务探测失败"
        }
        val health = ConnectorHealth(
          id = CampusConnectorId.JWXS,
          displayName = DISPLAY_NAME,
          status = status,
          summary = summary,
          lastSyncedEpochMs = now,
        )
        repository.updateHealth(health)
        health
      },
    )
  }
  suspend fun hasSavedSession(): Boolean = client.hasSavedSession()

  suspend fun getSavedCookieHeader(): String = client.exportSavedCookieHeader()

  fun restoreSessionOnLoginDismiss() = client.restoreStashedSessionIfAborted()

  suspend fun prepareLogin(): Result<JwxsLoginChallenge> = client.prepareLogin()

  /** Silent keep-alive & exam check (used on startup/background sync; never opens login UI). */
  suspend fun silentKeepAliveAndSyncExams(): Result<List<JwxsExamItem>> {
    if (!hasSavedSession()) return Result.failure(JwxsSessionExpiredException())
    return client.keepAliveAndFetchExams().onSuccess { exams ->
      if (exams.isNotEmpty()) {
        preferencesStore.saveJwxsExams(exams)
      }
      val courseCount = runSuspendCatching { repository.observeCourses().first().size }.getOrDefault(0)
      if (courseCount > 0) {
        val examSuffix = if (exams.isNotEmpty()) " · ${exams.size} 场考试" else ""
        repository.updateHealth(
          ConnectorHealth(
            id = CampusConnectorId.JWXS,
            displayName = "天工大教务 (jwxs)",
            status = ConnectorStatus.HEALTHY,
            summary = "已同步 $courseCount 条课表安排$examSuffix",
            lastSyncedEpochMs = System.currentTimeMillis(),
          ),
        )
      }
    }
  }

  suspend fun loginAndSync(
    studentId: String,
    password: String,
    captcha: String,
    tokenValue: String,
  ): Result<JwxsSyncBundle> {
    val loginRes = client.login(studentId, password, captcha, tokenValue)
    if (loginRes.isFailure) {
      val msg = loginRes.exceptionOrNull()?.message ?: "教务登录失败"
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.JWXS,
          displayName = "天工大教务 (jwxs)",
          status = ConnectorStatus.ERROR,
          summary = msg,
          lastSyncedEpochMs = System.currentTimeMillis(),
        ),
      )
      return Result.failure(loginRes.exceptionOrNull()!!)
    }
    return persistSyncedBundle(studentId = studentId)
  }

  suspend fun loginWithCookieAndSync(rawCookieHeader: String): Result<JwxsSyncBundle> {
    val loginRes = client.loginWithCookieHeader(rawCookieHeader)
    if (loginRes.isFailure) {
      val msg = loginRes.exceptionOrNull()?.message ?: "教务 Cookie 登录失败"
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.JWXS,
          displayName = "天工大教务 (jwxs)",
          status = ConnectorStatus.ERROR,
          summary = msg,
          lastSyncedEpochMs = System.currentTimeMillis(),
        ),
      )
      return Result.failure(loginRes.exceptionOrNull()!!)
    }
    return persistSyncedBundle(studentId = null)
  }

  suspend fun refreshWithSavedSession(): Result<JwxsSyncBundle> =
    persistSyncedBundle(studentId = null)

  suspend fun saveRememberedCredentials(studentId: String, password: String) =
    client.saveRememberedCredentials(studentId, password)

  suspend fun loadRememberedCredentials(): JwxsSavedCredentials? =
    client.loadRememberedCredentials()

  suspend fun clearRememberedCredentials() =
    client.clearRememberedCredentials()

  /**
   * Syncs V1.5 passing/current-term grades and curriculum plan completion into Room independently.
   * Persists whichever side succeeded before reporting errors, and preserves cached Room rows on failure.
   */
  suspend fun syncAcademicExpansion(): Result<JwxsAcademicExpansionBundle> {
    if (!hasSavedSession()) return Result.failure(JwxsSessionExpiredException())
    val gradesRes = client.fetchAllGrades()
    val planRes = client.fetchPlanModules()

    val grades = gradesRes.getOrNull()
    val plan = planRes.getOrNull()
    if (!grades.isNullOrEmpty()) {
      repository.saveJwxsGrades(grades)
    }
    if (!plan.isNullOrEmpty()) {
      repository.saveJwxsPlanModules(plan)
    }
    if (grades == null && plan == null) {
      val err = gradesRes.exceptionOrNull() ?: planRes.exceptionOrNull()
        ?: java.io.IOException("教务扩展同步失败")
      return Result.failure(err)
    }
    return Result.success(
      JwxsAcademicExpansionBundle(
        grades = grades.orEmpty(),
        planModules = plan.orEmpty(),
        gradesFetched = grades != null,
        planFetched = plan != null,
      ),
    )
  }

  suspend fun queryFreeClassrooms(
    week: Int,
    dayOfWeek: Int,
    startPeriod: Int,
    endPeriod: Int,
    campusKeyword: String = "",
    buildingKeyword: String = "",
    forceRefresh: Boolean = false,
  ) = client.queryFreeClassrooms(week, dayOfWeek, startPeriod, endPeriod, campusKeyword, buildingKeyword, forceRefresh)

  suspend fun prewarmFreeClassroomCatalog() = client.prewarmFreeClassroomCatalog()

  fun getCachedFreeClassroomCatalog() = client.getCachedFreeClassroomCatalog()

  fun getLastFreeClassroomNotice() = client.getLastFreeClassroomNotice()

  fun getLatestTodayFreeClassroomRooms(
    campusKeyword: String,
    buildingKeyword: String,
  ) = client.getLatestTodayFreeClassroomRooms(campusKeyword, buildingKeyword)

  suspend fun readFreeClassroomCache(): List<JwxsFreeClassroomCacheSnapshot> =
    runSuspendCatching { preferencesStore.readJwxsFreeClassroomCache() }.getOrDefault(emptyList())

  suspend fun upsertFreeClassroomCache(snapshot: JwxsFreeClassroomCacheSnapshot) {
    if (snapshot.zoneKey.isBlank() || snapshot.rooms.isEmpty()) return
    freeClassroomCacheMutex.withLock {
      runSuspendCatching {
        val current = preferencesStore.readJwxsFreeClassroomCache()
        val updated = JwxsFreeClassroomCacheResolver.upsertBounded(current, snapshot)
        preferencesStore.saveJwxsFreeClassroomCache(updated)
      }
    }
  }

  suspend fun fetchSelectionAndEvaluationReadOnly() = client.fetchSelectionAndEvaluationReadOnly()

  suspend fun diagnoseAcademicEndpoints(): Result<String> = client.diagnoseAcademicEndpoints()

  private suspend fun persistSyncedBundle(studentId: String?): Result<JwxsSyncBundle> {
    val bundleRes = client.fetchCurrentTermBundle()
    val now = System.currentTimeMillis()
    return bundleRes.fold(
      onSuccess = { bundle ->
        repository.saveSchedule(
          courses = bundle.schedule.sessions,
          bells = bundle.schedule.bellSlots,
        )
        val resolvedTermCode = bundle.schedule.termCode.ifBlank {
          bundle.gpa?.termCode?.takeIf { it.isNotBlank() && it != "0" }.orEmpty()
        }
        preferencesStore.saveTermMetadata(
          termCode = resolvedTermCode,
          weekOneMondayIso = bundle.schedule.weekOneMondayIso,
          totalWeeks = bundle.schedule.totalWeeks,
          studentId = studentId,
          gpaSummary = bundle.gpa,
        )
        if (bundle.examsFetched || bundle.exams.isNotEmpty()) {
          preferencesStore.saveJwxsExams(bundle.exams)
        }
        val examSuffix = if (bundle.exams.isNotEmpty()) " · ${bundle.exams.size} 场考试" else ""
        repository.updateHealth(
          ConnectorHealth(
            id = CampusConnectorId.JWXS,
            displayName = "天工大教务 (jwxs)",
            status = ConnectorStatus.HEALTHY,
            summary = "已同步 ${bundle.schedule.sessions.size} 条课表安排$examSuffix",
            lastSyncedEpochMs = now,
          ),
        )
        Result.success(bundle)
      },
      onFailure = { err ->
        val hasCachedCourses = studentId == null &&
          runSuspendCatching { repository.observeCourses().first().isNotEmpty() }.getOrDefault(false)
        val status = when {
          err is JwxsSessionExpiredException -> ConnectorStatus.SESSION_EXPIRED
          hasCachedCourses -> ConnectorStatus.DEGRADED
          else -> ConnectorStatus.ERROR
        }
        val summary = when {
          status == ConnectorStatus.SESSION_EXPIRED && hasCachedCourses ->
            "离线课表可用 · 教务闲置自然超时，重同步时再登录"
          status == ConnectorStatus.DEGRADED ->
            "离线课表可用 · ${err.message ?: "网络连接受限"}"
          else -> err.message ?: "教务同步失败"
        }
        repository.updateHealth(
          ConnectorHealth(
            id = CampusConnectorId.JWXS,
            displayName = "天工大教务 (jwxs)",
            status = status,
            summary = summary,
            lastSyncedEpochMs = now,
          ),
        )
        Result.failure(err)
      },
    )
  }

  companion object {
    const val DISPLAY_NAME = "天工大教务 (jwxs)"
  }
}
