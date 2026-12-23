package com.togouni.connector.chaoxing

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.togouni.core.data.CampusHubStore
import com.togouni.core.data.TguPreferencesGateway
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.CampusConnectorContract
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ChaoxingChapterNode
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingLibraryFavorite
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingLibraryRoom
import com.togouni.core.model.ChaoxingLibrarySeat
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingSignInDetail
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkDetail
import com.togouni.core.model.ChaoxingWorkDraft
import com.togouni.core.model.ChaoxingWorkSubmitOutcome
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.isTruncatedCourseName
import com.togouni.core.model.resolveFullCourseName
import com.togouni.core.model.sortChaoxingNoticesByTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first

data class ChaoxingSyncBundle(
  val courses: List<ChaoxingCourse>,
  val todos: List<ChaoxingTodoItem>,
  val notices: List<ChaoxingNotice>,
) {
  val pendingTodoCount: Int
    get() = todos.count { it.isPending }

  val signInNoticeCount: Int
    get() = notices.count { it.isSignInRelated }
}

/**
 * Coordinates read-only Chaoxing sync into Room SSOT, preferences account hint, and ConnectorHealth.
 */
class ChaoxingSyncCoordinator(
  private val client: ChaoxingClient,
  private val repository: CampusHubStore,
  private val preferencesStore: TguPreferencesGateway,
  private val diagnosticClient: ChaoxingDiagnosticClient = client.createDiagnosticClient(),
  private val libraryClient: ChaoxingLibraryClient = client.createLibraryClient(),
  private val signInEngine: ChaoxingSignInEngine = client.createSignInEngine(),
  private val courseReader: ChaoxingCourseReader = client.createCourseReader(),
  private val workEngine: ChaoxingWorkEngine = client.createWorkEngine(),
) : CampusConnectorContract {

  override val descriptor: CampusConnectorDescriptor = CampusConnectorDescriptor(
    id = CampusConnectorId.CHAOXING,
    title = "学习通",
    subtitle = "作业草稿 · 图书馆选座 · 课程章节 · 手动签到（纯合规）",
    supportsOfflineCache = true,
    requiresCleartextHttp = false,
    phaseTag = "V1.6",
  )

  suspend fun hasSavedSession(): Boolean = client.hasSavedSession()

  /** Pure read-only, strictly sanitized V1.6 endpoint probe (library/work/sign-in/chapters). */
  suspend fun diagnoseV16Endpoints(): Result<String> {
    val cachedCourses = runSuspendCatching { repository.observeChaoxingCourses().first() }.getOrDefault(emptyList())
    val cachedTodos = runSuspendCatching { repository.observeChaoxingTodos().first() }.getOrDefault(emptyList())
    return diagnosticClient.diagnoseV16Endpoints(courses = cachedCourses, todos = cachedTodos)
  }

  // --- V1.6 Compliant Manual Library Seat Facade ---
  suspend fun getLibraryDeptIdEnc(): String = libraryClient.getSavedDeptIdEnc()
  suspend fun saveLibraryDeptIdEnc(rawInput: String): Result<String> = libraryClient.saveDeptIdEncFromInput(rawInput)
  suspend fun clearLibraryDeptIdEnc() = libraryClient.clearSavedDeptIdEnc()
  fun buildLibraryPortalUrl(deptIdEnc: String): String = libraryClient.buildSeatPortalUrl(deptIdEnc)
  fun buildLibraryRoomSelectUrl(roomId: String, dayIso: String, deptIdEnc: String): String =
    libraryClient.buildRoomSelectUrl(roomId = roomId, dayIso = dayIso, deptIdEnc = deptIdEnc)
  suspend fun syncLibraryCookiesToWebView() = libraryClient.syncSessionCookiesToWebView()
  suspend fun fetchLibraryRooms(): Result<List<ChaoxingLibraryRoom>> = libraryClient.fetchRooms()
  suspend fun fetchLibraryRoomDetail(
    roomId: String,
    dayIso: String = "",
    fallbackCapacity: Int = 0,
  ): Result<ChaoxingLibraryRoomDetail> = libraryClient.fetchRoomDetail(roomId, dayIso, fallbackCapacity)
  suspend fun fetchLibraryUsedSeatNums(
    roomId: String,
    dayIso: String,
    startTime: String,
    endTime: String,
  ): Result<Set<String>> = libraryClient.fetchUsedSeatNums(roomId, dayIso, startTime, endTime)
  suspend fun fetchLibrarySeatGrid(
    roomId: String,
    dayIso: String = "",
    startTime: String = "",
    endTime: String = "",
  ): Result<List<ChaoxingLibrarySeat>> = libraryClient.fetchSeatGrid(roomId, dayIso, startTime, endTime)
  suspend fun submitLibraryReservation(
    roomId: String,
    dayIso: String,
    startTime: String,
    endTime: String,
    seatNum: String,
  ): Result<ChaoxingReserveSubmitOutcome> {
    val res = libraryClient.submitReservation(roomId, dayIso, startTime, endTime, seatNum)
    if (res.getOrNull()?.success == true) {
      runSuspendCatching { refreshLibraryReservations() }
    }
    return res
  }
  suspend fun refreshLibraryReservations(): Result<List<ChaoxingLibraryReservation>> {
    val res = libraryClient.fetchMyReservations()
    res.getOrNull()?.let { repository.replaceChaoxingLibraryReservations(it) }
    return res
  }
  suspend fun cancelLibraryReservation(reservationId: String): Result<String> =
    performLibraryReservationAction(reservationId, "cancel")
  suspend fun performLibraryReservationAction(reservationId: String, action: String): Result<String> {
    val res = libraryClient.performReservationAction(reservationId, action)
    if (res.isSuccess) { runSuspendCatching { refreshLibraryReservations() } }
    return res
  }
  suspend fun saveLibraryFavorite(favorite: ChaoxingLibraryFavorite) = repository.upsertChaoxingLibraryFavorite(favorite)
  suspend fun deleteLibraryFavorite(id: String) = repository.deleteChaoxingLibraryFavorite(id)

  // --- V1.6 Work Detail, Native Submit & Offline Draft Facade ---
  suspend fun fetchWorkDetail(
    todo: ChaoxingTodoItem,
    forceRedo: Boolean = false,
    explicitRedoUrl: String = "",
  ): Result<ChaoxingWorkDetail> = workEngine.fetchWorkDetail(todo, forceRedo = forceRedo, explicitRedoUrl = explicitRedoUrl)
  suspend fun submitWork(
    detail: ChaoxingWorkDetail,
    answers: Map<String, String>,
    tempSave: Boolean,
  ): Result<ChaoxingWorkSubmitOutcome> = workEngine.submitWork(detail, answers, tempSave)
  suspend fun uploadWorkAttachment(
    detail: ChaoxingWorkDetail,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
  ): Result<com.togouni.core.model.ChaoxingWorkAttachment> =
    workEngine.uploadWorkAttachment(detail, fileName, mimeType, bytes)
  suspend fun saveWorkDraft(draft: ChaoxingWorkDraft) = repository.upsertChaoxingWorkDraft(draft)
  suspend fun deleteWorkDraft(workId: String) = repository.deleteChaoxingWorkDraft(workId)

  // --- V1.6 Compliant Manual Sign-In Facade ---
  suspend fun fetchSignInActivities(): Result<List<ChaoxingSignInActivity>> {
    val courses = resolveEnrichedCoursesForV16()
    return signInEngine.fetchSignInActivities(courses)
  }
  suspend fun fetchSignInDetail(activity: ChaoxingSignInActivity): Result<ChaoxingSignInDetail> =
    signInEngine.fetchSignInDetail(activity)
  fun buildOfficialSignInUrl(activity: ChaoxingSignInActivity): String =
    signInEngine.buildOfficialSignInUrl(activity)
  suspend fun submitNormalSignIn(activeId: String, courseId: String = "", clazzId: String = ""): Result<String> =
    signInEngine.submitNormalSignIn(activeId, courseId, clazzId)
  suspend fun submitCodeSignIn(
    activeId: String,
    signCode: String,
    courseId: String = "",
    clazzId: String = "",
  ): Result<String> = signInEngine.submitCodeSignIn(activeId, signCode, courseId, clazzId)
  suspend fun submitLocationSignIn(
    activeId: String,
    lat: Double,
    lng: Double,
    address: String,
    courseId: String = "",
    clazzId: String = "",
  ): Result<String> = signInEngine.submitLocationSignIn(activeId, lat, lng, address, courseId, clazzId)

  suspend fun submitScannedQrSignIn(
    rawQr: String,
    fallbackActiveId: String = "",
    courseId: String = "",
    clazzId: String = "",
  ): Result<String> = signInEngine.submitScannedQrSignIn(rawQr, fallbackActiveId, courseId, clazzId)

  // --- V1.6 Compliant Course Chapter Reader Facade ---
  suspend fun fetchCourseChapters(course: ChaoxingCourse): Result<List<ChaoxingChapterNode>> {
    val resolved = if (course.clazzId.isNotBlank()) course else {
      resolveEnrichedCoursesForV16().firstOrNull { it.courseId == course.courseId } ?: course
    }
    return courseReader.fetchChapterTree(resolved)
  }
  fun buildStudentCourseUrl(course: ChaoxingCourse): String = courseReader.buildStudentCourseUrl(course)
  fun buildChapterWebUrl(course: ChaoxingCourse, chapterId: String): String = courseReader.buildChapterWebUrl(course, chapterId)

  private suspend fun resolveEnrichedCoursesForV16(): List<ChaoxingCourse> {
    val cachedCourses = runSuspendCatching { repository.observeChaoxingCourses().first() }.getOrDefault(emptyList())
    val cachedTodos = runSuspendCatching { repository.observeChaoxingTodos().first() }.getOrDefault(emptyList())
    return enrichCoursesWithTodoUrls(cachedCourses, cachedTodos)
  }

  suspend fun loginAndSync(account: String, password: String): Result<ChaoxingSyncBundle> {
    val loginRes = client.loginWithPassword(account, password)
    if (loginRes.isFailure) {
      val err = loginRes.exceptionOrNull()!!
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.ERROR,
          summary = err.message ?: "学习通登录失败",
          lastSyncedEpochMs = System.currentTimeMillis(),
        ),
      )
      return Result.failure(err)
    }
    signInEngine.clearConfirmedSignIns()
    preferencesStore.setChaoxingAccountHint(maskAccountHint(account))
    return refreshAll()
  }

  suspend fun importWebCookiesAndSync(
    rawCookieHeader: String,
    accountHint: String? = null,
  ): Result<ChaoxingSyncBundle> {
    val imported = client.importWebLoginCookies(rawCookieHeader)
    if (!imported) {
      val err = ChaoxingAuthException("未获取到有效学习通登录凭证，请重新登录")
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.ERROR,
          summary = err.message ?: "网页登录凭证无效",
          lastSyncedEpochMs = System.currentTimeMillis(),
        ),
      )
      return Result.failure(err)
    }
    signInEngine.clearConfirmedSignIns()
    preferencesStore.setChaoxingAccountHint(maskAccountHint(accountHint) ?: "网页登录")
    return refreshAll()
  }

  suspend fun refreshAll(): Result<ChaoxingSyncBundle> {
    val now = System.currentTimeMillis()
    if (!client.hasSavedSession()) {
      val hasHint = !preferencesStore.getCurrent().chaoxingAccountHint.isNullOrBlank()
      val status = if (hasHint) ConnectorStatus.SESSION_EXPIRED else ConnectorStatus.NOT_CONFIGURED
      val summary = if (hasHint) "学习通登录态已过期，请重新登录" else "未登录账号，点击服务页绑定"
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = status,
          summary = summary,
          lastSyncedEpochMs = now,
        ),
      )
      return Result.failure(ChaoxingSessionExpiredException(summary))
    }

    return try {
      var coursesExpired: ChaoxingSessionExpiredException? = null
      var coursesDegraded = false
      var coursesDegradedCode = ""
      val fetchedCourses = try {
        client.fetchCourses(includeEnded = true)
      } catch (e: CancellationException) {
        throw e
      } catch (e: ChaoxingSessionExpiredException) {
        coursesExpired = e
        coursesDegraded = true
        coursesDegradedCode = "AUTH"
        emptyList()
      } catch (e: Exception) {
        coursesDegraded = true
        coursesDegradedCode = classifyDegradedReason(e)
        emptyList()
      }

      var todosExpired: ChaoxingSessionExpiredException? = null
      var noticesExpired: ChaoxingSessionExpiredException? = null
      var todosDegraded = false
      var noticesDegraded = false
      var todosDegradedCode = ""
      var noticesDegradedCode = ""
      val (todos, notices) = coroutineScope {
        val todosDeferred = async {
          try {
            client.fetchAllTodos(fetchedCourses)
          } catch (e: CancellationException) {
            throw e
          } catch (e: ChaoxingSessionExpiredException) {
            todosExpired = e
            todosDegraded = true
            todosDegradedCode = "AUTH"
            emptyList()
          } catch (e: Exception) {
            todosDegraded = true
            todosDegradedCode = classifyDegradedReason(e)
            emptyList()
          }
        }
        val noticesDeferred = async {
          try {
            client.fetchNotices()
          } catch (e: CancellationException) {
            throw e
          } catch (e: ChaoxingSessionExpiredException) {
            noticesExpired = e
            noticesDegraded = true
            noticesDegradedCode = "AUTH"
            emptyList()
          } catch (e: Exception) {
            noticesDegraded = true
            noticesDegradedCode = classifyDegradedReason(e)
            emptyList()
          }
        }
        todosDeferred.await() to noticesDeferred.await()
      }

      // Only wipe session when notices AND courses/todos genuinely confirm session expiry.
      val primaryExpired = coursesExpired ?: todosExpired
      if (noticesExpired != null && primaryExpired != null && todos.isEmpty() && notices.isEmpty()) {
        throw primaryExpired
      }

      val cachedCoursesBefore = runSuspendCatching { repository.observeChaoxingCourses().first() }.getOrDefault(emptyList())
      val cachedTodosBefore = runSuspendCatching { repository.observeChaoxingTodos().first() }.getOrDefault(emptyList())
      val cachedNoticesBefore = runSuspendCatching { repository.observeChaoxingNotices().first() }.getOrDefault(emptyList())

      val effectiveTodosInput = if (todosDegraded && todos.isEmpty()) cachedTodosBefore else todos
      val effectiveNoticesInput = if (noticesDegraded && notices.isEmpty()) cachedNoticesBefore else notices

      val enrichedTodos = if (todosDegraded && todos.isEmpty()) {
        cachedTodosBefore
      } else {
        enrichTodoCourseNames(
          todos = effectiveTodosInput,
          chaoxingCourses = (fetchedCourses + cachedCoursesBefore).distinctBy { it.courseId.ifBlank { it.courseName } },
          notices = effectiveNoticesInput,
          cachedTodos = cachedTodosBefore,
          allowRemoteLookup = true,
        )
      }

      // Synthesize active courses from unified homework feed if backclazzdata was temporarily rate-limited,
      // and preserve cached courses whenever the course fetch itself degraded.
      val rawCourses = fetchedCourses.ifEmpty {
        val synthesized = enrichedTodos
          .filter { it.courseName.isNotBlank() }
          .distinctBy { it.courseId.ifBlank { it.courseName } }
          .map { item ->
            val parsedUrl = item.detailUrl.trim().toHttpUrlOrNull()
            val extractedClazzId = parsedUrl?.queryParameter("classId").orEmpty()
              .ifBlank { parsedUrl?.queryParameter("clazzId").orEmpty() }
              .ifBlank { parsedUrl?.queryParameter("clazzid").orEmpty() }
            val extractedCpi = parsedUrl?.queryParameter("cpi").orEmpty()
            ChaoxingCourse(
              courseId = item.courseId.ifBlank { item.courseName },
              clazzId = extractedClazzId,
              cpi = extractedCpi,
              courseName = item.courseName,
            )
          }
        if (coursesDegraded) {
          (cachedCoursesBefore + synthesized).distinctBy { it.courseId.ifBlank { it.courseName } }
        } else {
          synthesized
        }
      }
      val courses = enrichCoursesWithTodoUrls(rawCourses, enrichedTodos)

      // Stay HEALTHY when both homework DDLs and notices loaded cleanly, even if backclazzdata was rate-limited.
      val degraded = todosDegraded || noticesDegraded || (coursesDegraded && courses.isEmpty() && enrichedTodos.isEmpty())
      val sortedNotices = sortChaoxingNoticesByTime(effectiveNoticesInput, now)
      val bundle = ChaoxingSyncBundle(
        courses = courses,
        todos = enrichedTodos,
        notices = sortedNotices,
      )
      repository.saveChaoxingData(
        courses = bundle.courses,
        todos = bundle.todos,
        notices = bundle.notices,
      )
      val baseSummary = buildHealthSummary(
        courseCount = bundle.courses.size,
        pendingTodoCount = bundle.pendingTodoCount,
        signInNoticeCount = bundle.signInNoticeCount,
      )
      val degradedTags = buildList {
        if (todosDegraded && todosDegradedCode.isNotBlank()) add("todos:$todosDegradedCode")
        if (noticesDegraded && noticesDegradedCode.isNotBlank()) add("notices:$noticesDegradedCode")
        if (coursesDegraded && courses.isEmpty() && coursesDegradedCode.isNotBlank()) add("courses:$coursesDegradedCode")
      }
      val degradedSummary = if (degradedTags.isNotEmpty()) {
        "$baseSummary · 部分数据降级 (${degradedTags.joinToString(",")})"
      } else {
        "$baseSummary · 部分数据降级"
      }
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = if (degraded) ConnectorStatus.DEGRADED else ConnectorStatus.HEALTHY,
          summary = if (degraded) degradedSummary else baseSummary,
          lastSyncedEpochMs = now,
        ),
      )
      Result.success(bundle)
    } catch (e: CancellationException) {
      throw e
    } catch (e: ChaoxingSessionExpiredException) {
      signInEngine.clearConfirmedSignIns()
      client.logout()
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.SESSION_EXPIRED,
          summary = e.message ?: "学习通登录态已过期，请重新登录",
          lastSyncedEpochMs = now,
        ),
      )
      Result.failure(e)
    } catch (e: Exception) {
      repository.updateHealth(
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.ERROR,
          summary = e.message ?: "学习通同步失败",
          lastSyncedEpochMs = now,
        ),
      )
      Result.failure(e)
    }
  }

  private fun classifyDegradedReason(error: Throwable): String = when (error) {
    is java.net.SocketTimeoutException -> "TIMEOUT"
    is java.net.UnknownHostException, is java.net.ConnectException -> "NETWORK"
    is ChaoxingSessionExpiredException, is ChaoxingAuthException -> "AUTH"
    is kotlinx.serialization.SerializationException, is IllegalArgumentException -> "PARSE"
    is java.io.IOException -> "IO"
    else -> "UNKNOWN"
  }

  suspend fun logout() {
    signInEngine.clearConfirmedSignIns()
    client.logout()
    repository.saveChaoxingData(emptyList(), emptyList(), emptyList())
    preferencesStore.setChaoxingAccountHint(null)
    repository.updateHealth(
      ConnectorHealth(
        id = CampusConnectorId.CHAOXING,
        displayName = DISPLAY_NAME,
        status = ConnectorStatus.NOT_CONFIGURED,
        summary = "未登录账号，点击服务页绑定",
        lastSyncedEpochMs = null,
      ),
    )
  }

  override suspend fun probeHealth(): ConnectorHealth {
    val now = System.currentTimeMillis()
    if (!client.hasSavedSession()) {
      val hasHint = !preferencesStore.getCurrent().chaoxingAccountHint.isNullOrBlank()
      return ConnectorHealth(
        id = CampusConnectorId.CHAOXING,
        displayName = DISPLAY_NAME,
        status = if (hasHint) ConnectorStatus.SESSION_EXPIRED else ConnectorStatus.NOT_CONFIGURED,
        summary = if (hasHint) "学习通登录态已过期，请重新登录" else "未登录账号，点击服务页绑定",
        lastSyncedEpochMs = null,
      )
    }

    return try {
      // Probe the most stable read-only endpoint (`getNoticeList` page 1) first so a transient
      // `backclazzdata` IP challenge never falsely wipes valid cookies during health checks.
      var noticesExpired: ChaoxingSessionExpiredException? = null
      val notices = try {
        client.fetchNotices(maxPages = 1)
      } catch (e: CancellationException) {
        throw e
      } catch (e: ChaoxingSessionExpiredException) {
        noticesExpired = e
        null
      } catch (_: Exception) {
        null
      }

      var todosExpired: ChaoxingSessionExpiredException? = null
      val todos = try {
        client.fetchUnifiedTodos()
      } catch (e: CancellationException) {
        throw e
      } catch (e: ChaoxingSessionExpiredException) {
        todosExpired = e
        null
      } catch (_: Exception) {
        null
      }

      if (noticesExpired != null && todosExpired != null) {
        client.logout()
        val health = ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.SESSION_EXPIRED,
          summary = noticesExpired.message ?: "学习通登录态已过期，请重新登录",
          lastSyncedEpochMs = now,
        )
        repository.updateHealth(health)
        return health
      }

      val cachedCourses = repository.observeChaoxingCourses().first()
      val cachedTodos = repository.observeChaoxingTodos().first()
      val cachedNotices = repository.observeChaoxingNotices().first()
      val effectiveTodos = enrichTodoCourseNames(
        todos = todos ?: cachedTodos,
        chaoxingCourses = cachedCourses,
        notices = notices ?: cachedNotices,
        cachedTodos = cachedTodos,
        allowRemoteLookup = false,
      )
      val effectiveNotices = sortChaoxingNoticesByTime(notices ?: cachedNotices, now)
      val effectiveCourses = cachedCourses.ifEmpty {
        effectiveTodos
          .filter { it.courseName.isNotBlank() }
          .distinctBy { it.courseId.ifBlank { it.courseName } }
          .map { ChaoxingCourse(it.courseId.ifBlank { it.courseName }, "", "", it.courseName) }
      }

      if (notices != null || todos != null) {
        repository.saveChaoxingData(
          courses = effectiveCourses,
          todos = effectiveTodos,
          notices = effectiveNotices,
        )
        val health = ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.HEALTHY,
          summary = buildHealthSummary(
            courseCount = effectiveCourses.size,
            pendingTodoCount = effectiveTodos.count { it.isPending },
            signInNoticeCount = effectiveNotices.count { it.isSignInRelated },
          ),
          lastSyncedEpochMs = now,
        )
        repository.updateHealth(health)
        return health
      }

      val hasCache = cachedCourses.isNotEmpty() || cachedTodos.isNotEmpty() || cachedNotices.isNotEmpty()
      val health = if (hasCache) {
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.DEGRADED,
          summary = "离线缓存 · " + buildHealthSummary(
            courseCount = cachedCourses.size,
            pendingTodoCount = cachedTodos.count { it.isPending },
            signInNoticeCount = cachedNotices.count { it.isSignInRelated },
          ),
          lastSyncedEpochMs = now,
        )
      } else {
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.ERROR,
          summary = "学习通连接异常，请稍后重试",
          lastSyncedEpochMs = now,
        )
      }
      repository.updateHealth(health)
      health
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      val cachedCourses = repository.observeChaoxingCourses().first()
      val cachedTodos = repository.observeChaoxingTodos().first()
      val cachedNotices = repository.observeChaoxingNotices().first()
      val hasCache = cachedCourses.isNotEmpty() || cachedTodos.isNotEmpty() || cachedNotices.isNotEmpty()
      val health = if (hasCache) {
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.DEGRADED,
          summary = "离线缓存 · " + buildHealthSummary(
            courseCount = cachedCourses.size,
            pendingTodoCount = cachedTodos.count { it.isPending },
            signInNoticeCount = cachedNotices.count { it.isSignInRelated },
          ),
          lastSyncedEpochMs = now,
        )
      } else {
        ConnectorHealth(
          id = CampusConnectorId.CHAOXING,
          displayName = DISPLAY_NAME,
          status = ConnectorStatus.ERROR,
          summary = e.message ?: "学习通连接异常",
          lastSyncedEpochMs = now,
        )
      }
      repository.updateHealth(health)
      health
    }
  }

  /**
   * Expands truncated Chaoxing course labels (e.g. `《计算机网络...》`) using full Chaoxing course IDs,
   * previously resolved Room cache entries, authoritative JWXS timetable course titles, and an
   * optional lightweight per-courseId remote lookup for any remaining truncated names.
   */
  private suspend fun enrichTodoCourseNames(
    todos: List<ChaoxingTodoItem>,
    chaoxingCourses: List<ChaoxingCourse>,
    notices: List<ChaoxingNotice> = emptyList(),
    cachedTodos: List<ChaoxingTodoItem> = emptyList(),
    allowRemoteLookup: Boolean = false,
  ): List<ChaoxingTodoItem> {
    if (todos.isEmpty()) return todos
    val fullByCourseId = LinkedHashMap<String, String>()
    chaoxingCourses
      .filter { it.courseId.isNotBlank() && it.courseName.isNotBlank() && !isTruncatedCourseName(it.courseName) }
      .forEach { fullByCourseId[it.courseId] = it.courseName.trim() }
    cachedTodos
      .filter { it.courseId.isNotBlank() && it.courseName.isNotBlank() && !isTruncatedCourseName(it.courseName) }
      .forEach { cached ->
        val existing = fullByCourseId[cached.courseId]
        if (existing == null || cached.courseName.trim().length > existing.length) {
          fullByCourseId[cached.courseId] = cached.courseName.trim()
        }
      }

    val jwxsCourseNames = runSuspendCatching {
      repository.observeCourses().first().map { it.courseName }.distinct()
    }.getOrDefault(emptyList())
    val noticeCourseNames = notices
      .map { it.courseName.trim() }
      .filter { it.isNotBlank() && !isTruncatedCourseName(it) }
    val cachedTodoNames = cachedTodos
      .map { it.courseName.trim() }
      .filter { it.isNotBlank() && !isTruncatedCourseName(it) }
    val knownFullNames = (fullByCourseId.values + jwxsCourseNames + noticeCourseNames + cachedTodoNames).distinct()

    fun resolveItemName(item: ChaoxingTodoItem): String {
      val byId = fullByCourseId[item.courseId]
      return when {
        !byId.isNullOrBlank() && (
          item.courseName.isBlank() ||
            isTruncatedCourseName(item.courseName) ||
            byId.length > item.courseName.length
          ) -> byId
        else -> resolveFullCourseName(item.courseName, knownFullNames)
      }
    }

    val firstPass = todos.map { item ->
      val resolved = resolveItemName(item)
      val normalizedStatus = if (item.isOverdueUnsubmitted) "已截止 · 未提交" else item.statusLabel
      if (resolved == item.courseName && normalizedStatus == item.statusLabel) {
        item
      } else {
        item.copy(courseName = resolved, statusLabel = normalizedStatus)
      }
    }

    if (!allowRemoteLookup) return firstPass

    val unresolvedIds = firstPass
      .filter { it.courseId.isNotBlank() && (it.courseName.isBlank() || isTruncatedCourseName(it.courseName)) }
      .map { it.courseId }
      .distinct()
      .take(6)
    if (unresolvedIds.isEmpty()) return firstPass

    val remoteNames = coroutineScope {
      unresolvedIds.map { cid ->
        async {
          cid to runSuspendCatching { client.fetchCourseFullNameById(cid) }.getOrNull()
        }
      }.mapNotNull { def ->
        val (cid, name) = def.await()
        if (!name.isNullOrBlank() && !isTruncatedCourseName(name)) cid to name.trim() else null
      }.toMap()
    }
    if (remoteNames.isEmpty()) return firstPass

    return firstPass.map { item ->
      val full = remoteNames[item.courseId]
      if (!full.isNullOrBlank() && (item.courseName.isBlank() || isTruncatedCourseName(item.courseName) || full.length > item.courseName.length)) {
        item.copy(courseName = full)
      } else {
        item
      }
    }
  }

  private fun enrichCoursesWithTodoUrls(
    courses: List<ChaoxingCourse>,
    todos: List<ChaoxingTodoItem>,
  ): List<ChaoxingCourse> {
    val metaByCourseId = LinkedHashMap<String, Pair<String, String>>()
    for (t in todos) {
      val parsed = t.detailUrl.trim().toHttpUrlOrNull() ?: continue
      val cid = parsed.queryParameter("courseId").orEmpty()
        .ifBlank { parsed.queryParameter("courseid").orEmpty() }
        .ifBlank { t.courseId }
        .trim()
      val clazzId = parsed.queryParameter("classId").orEmpty()
        .ifBlank { parsed.queryParameter("clazzId").orEmpty() }
        .ifBlank { parsed.queryParameter("clazzid").orEmpty() }
        .trim()
      val cpi = parsed.queryParameter("cpi").orEmpty().trim()
      if (cid.isNotBlank() && clazzId.isNotBlank()) {
        val existing = metaByCourseId[cid]
        if (existing == null || (existing.second.isBlank() && cpi.isNotBlank())) {
          metaByCourseId[cid] = clazzId to cpi
        }
      }
    }
    val enrichedExisting = courses.map { c ->
      val meta = metaByCourseId[c.courseId]
      if (meta != null && (c.clazzId.isBlank() || c.cpi.isBlank())) {
        c.copy(
          clazzId = c.clazzId.ifBlank { meta.first },
          cpi = c.cpi.ifBlank { meta.second },
        )
      } else {
        c
      }
    }
    val existingIds = enrichedExisting.mapTo(HashSet()) { it.courseId }
    val missingFromTodos = todos
      .filter { it.courseId.isNotBlank() && it.courseId !in existingIds && it.courseName.isNotBlank() }
      .distinctBy { it.courseId }
      .mapNotNull { t ->
        val meta = metaByCourseId[t.courseId] ?: return@mapNotNull null
        ChaoxingCourse(
          courseId = t.courseId,
          clazzId = meta.first,
          cpi = meta.second,
          courseName = t.courseName,
        )
      }
    return enrichedExisting + missingFromTodos
  }

  companion object {
    const val DISPLAY_NAME = "超星学习通"

    internal fun buildHealthSummary(
      courseCount: Int,
      pendingTodoCount: Int,
      signInNoticeCount: Int,
    ): String {
      // Timetable is strictly JWXS; keep Chaoxing summary focused on homework DDLs & sign-in alerts.
      return "${pendingTodoCount} 项待交 DDL · ${signInNoticeCount} 条签到提醒"
    }

    internal fun maskAccountHint(raw: String?): String? {
      val trimmed = raw?.trim().orEmpty()
      if (trimmed.isBlank()) return null
      if (trimmed.length == 11 && trimmed.all { it.isDigit() }) {
        return "${trimmed.take(3)}****${trimmed.takeLast(4)}"
      }
      return if (trimmed.length >= 6 && trimmed.all { it.isDigit() }) {
        "${trimmed.take(2)}****${trimmed.takeLast(2)}"
      } else {
        trimmed
      }
    }
  }
}

/**
 * Compliant handoff helper to open the official Chaoxing mobile app or fallback to official web portal.
 */
object ChaoxingAppLauncher {
  const val CHAOXING_PACKAGE_NAME = "com.chaoxing.mobile"
  const val DEFAULT_FALLBACK_URL = "https://i.chaoxing.com"

  fun isOfficialAppInstalled(context: Context): Boolean =
    context.packageManager.getLaunchIntentForPackage(CHAOXING_PACKAGE_NAME) != null

  fun resolveFallbackUrl(detailUrl: String? = null): String {
    val trimmed = detailUrl?.trim().orEmpty()
    return when {
      trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true) -> trimmed
      trimmed.startsWith("//") -> "https:$trimmed"
      else -> DEFAULT_FALLBACK_URL
    }
  }

  fun buildOfficialAppIntent(context: Context): Intent? =
    context.packageManager.getLaunchIntentForPackage(CHAOXING_PACKAGE_NAME)?.apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

  fun buildBrowserFallbackIntent(detailUrl: String? = null): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(resolveFallbackUrl(detailUrl))).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

  fun openOfficialAppOrWeb(
    context: Context,
    detailUrl: String? = null,
    preferOfficialApp: Boolean = true,
  ): Boolean {
    if (preferOfficialApp) {
      val appIntent = buildOfficialAppIntent(context)
      if (appIntent != null && runCatching { context.startActivity(appIntent) }.isSuccess) {
        return true
      }
    }
    return runCatching { context.startActivity(buildBrowserFallbackIntent(detailUrl)) }.isSuccess
  }
}
