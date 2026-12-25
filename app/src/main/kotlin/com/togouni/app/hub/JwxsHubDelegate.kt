package com.togouni.app.hub

import com.togouni.connector.jwxs.JwxsSessionExpiredException
import com.togouni.connector.jwxs.JwxsSyncCoordinator
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.BellSlot
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.JwxsFreeClassroom
import com.togouni.core.model.JwxsFreeClassroomCacheResolver
import com.togouni.core.model.JwxsFreeClassroomCacheSnapshot
import com.togouni.core.model.TiangongFreeClassroomZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Domain delegate owning JWXS timetable sync, captcha refresh, password/cookie login,
 * throttled session keep-alive, encrypted credential memory, and V1.5 academic extensions
 * (grades, plan completion, free classrooms, local course overrides, selection/eval, dev diagnostics).
 */
internal class JwxsHubDelegate(
  private val scope: CoroutineScope,
  private val coordinatorProvider: () -> JwxsSyncCoordinator?,
  private val saveCourseOverrideAction: suspend (JwxsCourseOverride) -> Unit = {},
  private val deleteCourseOverrideAction: suspend (String) -> Unit = {},
  private val deleteOverridesForCourseAction: suspend (String) -> Unit = {},
  private val rememberCredentialsEnabledProvider: () -> Boolean = { false },
  private val onPersistRememberCredentials: (Boolean) -> Unit = {},
  private val onShowBanner: (String) -> Unit,
  private val onResetSelectedWeek: () -> Unit,
) {
  private val coordinator: JwxsSyncCoordinator?
    get() = coordinatorProvider()
  val modal = MutableStateFlow(JwxsModalState())
  val academic = MutableStateFlow(JwxsAcademicState())
  private var captchaJob: Job? = null
  private var expansionJob: Job? = null
  private var freeClassroomJob: Job? = null
  private var lastKeepAliveMs: Long = 0L

  fun closeModal() {
    modal.update { it.copy(isOpen = false) }
  }

  fun clearTransientAcademicState() {
    academic.update {
      it.copy(
        diagReport = null,
        expansionError = null,
        freeClassroomsNotice = null,
        freeClassroomsError = null,
      )
    }
  }

  fun keepAliveIfNeeded(force: Boolean, keepAliveEnabled: Boolean, nowMs: Long) {
    val coord = coordinator ?: return
    if (!keepAliveEnabled) return
    if (!force && nowMs - lastKeepAliveMs < KEEP_ALIVE_COOLDOWN_MS) return
    scope.launch {
      if (runSuspendCatching { coord.hasSavedSession() }.getOrDefault(false)) {
        lastKeepAliveMs = System.currentTimeMillis()
        runSuspendCatching { coord.silentKeepAliveAndSyncExams() }
      }
    }
  }

  fun loadRememberedCredentialsIfEnabled() {
    val coord = coordinator ?: return
    scope.launch {
      if (!rememberCredentialsEnabledProvider()) {
        academic.update { it.copy(rememberedStudentId = "", rememberedPassword = "") }
        return@launch
      }
      val saved = runSuspendCatching { coord.loadRememberedCredentials() }.getOrNull()
      academic.update {
        it.copy(
          rememberedStudentId = saved?.studentId.orEmpty(),
          rememberedPassword = saved?.password.orEmpty(),
        )
      }
    }
  }

  fun setRememberCredentialsEnabled(enabled: Boolean) {
    onPersistRememberCredentials(enabled)
    if (!enabled) {
      scope.launch {
        runSuspendCatching { coordinator?.clearRememberedCredentials() }
        academic.update { it.copy(rememberedStudentId = "", rememberedPassword = "") }
        onShowBanner("已关闭并清除本机加密记忆的教务密码")
      }
    }
  }

  fun triggerTimetableSync() {
    val coord = coordinator
    if (coord == null) {
      onShowBanner("教务服务未初始化")
      return
    }
    if (modal.value.loading) return
    scope.launch {
      modal.update { it.copy(loading = true) }
      var openedLoginSheet = false
      try {
        val silent = coord.refreshWithSavedSession()
        if (silent.isSuccess) {
          val bundle = silent.getOrThrow()
          val count = bundle.schedule.sessions.size
          val examPart = if (bundle.exams.isNotEmpty()) "，${bundle.exams.size} 场考试" else ""
          onResetSelectedWeek()
          onShowBanner("教务已同步（共 $count 条课表$examPart）")
          syncAcademicExpansion(silent = true)
        } else {
          val err = silent.exceptionOrNull()
          val initialError = if (err is JwxsSessionExpiredException) null else err?.message
          val savedCookie = runSuspendCatching { coord.getSavedCookieHeader() }.getOrDefault("")
          loadRememberedCredentialsIfEnabled()
          openedLoginSheet = true
          modal.value = JwxsModalState(
            isOpen = true,
            error = initialError,
            savedCookieHeader = savedCookie,
          )
          refreshCaptcha(preserveError = !initialError.isNullOrBlank())
        }
      } finally {
        if (!openedLoginSheet) {
          modal.update { it.copy(loading = false) }
        }
      }
    }
  }

  fun refreshCaptcha(preserveError: Boolean = false) {
    val coord = coordinator ?: return
    captchaJob?.cancel()
    captchaJob = scope.launch {
      val keptError = if (preserveError) modal.value.error else null
      modal.update { it.copy(loading = true, error = keptError) }
      coord.prepareLogin().fold(
        onSuccess = { ch ->
          modal.update { cur ->
            cur.copy(
              challenge = ch,
              loading = false,
              error = if (preserveError) cur.error else null,
            )
          }
        },
        onFailure = { err ->
          modal.update { cur ->
            cur.copy(
              loading = false,
              error = keptError ?: err.message ?: "验证码加载失败",
            )
          }
        },
      )
    }
  }

  fun submitLogin(studentId: String, password: String, captcha: String, rememberCredentials: Boolean = rememberCredentialsEnabledProvider()) {
    val coord = coordinator ?: return
    val token = modal.value.challenge?.tokenValue ?: return
    captchaJob?.cancel()
    scope.launch {
      modal.update { it.copy(loading = true, error = null) }
      coord.loginAndSync(studentId, password, captcha, token).fold(
        onSuccess = { bundle ->
          if (rememberCredentials) {
            runSuspendCatching { coord.saveRememberedCredentials(studentId, password) }
            academic.update { it.copy(rememberedStudentId = studentId.trim(), rememberedPassword = password) }
          } else {
            runSuspendCatching { coord.clearRememberedCredentials() }
            academic.update { it.copy(rememberedStudentId = "", rememberedPassword = "") }
          }
          val capturedCookie = runSuspendCatching { coord.getSavedCookieHeader() }.getOrDefault("")
          modal.value = JwxsModalState(isOpen = false, savedCookieHeader = capturedCookie)
          onResetSelectedWeek()
          lastKeepAliveMs = System.currentTimeMillis()
          val examPart = if (bundle.exams.isNotEmpty()) "，${bundle.exams.size} 场考试" else ""
          onShowBanner("教务同步成功（${bundle.schedule.sessions.size} 条课表$examPart）")
          syncAcademicExpansion(silent = true)
        },
        onFailure = { err ->
          modal.update {
            it.copy(
              loading = false,
              error = err.message ?: "教务登录失败，请核对学号、密码与验证码",
            )
          }
          refreshCaptcha(preserveError = true)
        },
      )
    }
  }

  fun submitCookieLogin(rawCookie: String) {
    val coord = coordinator ?: return
    captchaJob?.cancel()
    scope.launch {
      modal.update { it.copy(loading = true, error = null) }
      coord.loginWithCookieAndSync(rawCookie).fold(
        onSuccess = { bundle ->
          modal.value = JwxsModalState(isOpen = false)
          onResetSelectedWeek()
          lastKeepAliveMs = System.currentTimeMillis()
          val examPart = if (bundle.exams.isNotEmpty()) "，${bundle.exams.size} 场考试" else ""
          onShowBanner("教务 Cookie 同步成功（${bundle.schedule.sessions.size} 条课表$examPart）")
          syncAcademicExpansion(silent = true)
        },
        onFailure = { err ->
          modal.update {
            it.copy(
              loading = false,
              error = err.message ?: "Cookie 校验失败，请确认已复制完整 JSESSIONID",
            )
          }
        },
      )
    }
  }

  fun dismissLogin() {
    captchaJob?.cancel()
    coordinator?.restoreSessionOnLoginDismiss()
    modal.update { it.copy(isOpen = false) }
  }

  fun syncAcademicExpansion(silent: Boolean = false) {
    val coord = coordinator ?: return
    if (expansionJob?.isActive == true) return
    expansionJob = scope.launch {
      academic.update { it.copy(expansionLoading = true, expansionError = null) }
      coord.syncAcademicExpansion().fold(
        onSuccess = { bundle ->
          val selEval = runSuspendCatching { coord.fetchSelectionAndEvaluationReadOnly().getOrNull() }.getOrNull()
          academic.update { cur ->
            cur.copy(
              expansionLoading = false,
              expansionError = null,
              selections = selEval?.selections ?: cur.selections,
              evaluationStatus = selEval?.evaluationStatus ?: cur.evaluationStatus,
            )
          }
          if (!silent) {
            val gradePart = if (bundle.grades.isNotEmpty()) "${bundle.grades.size} 门成绩" else "无新增成绩"
            val planPart = if (bundle.planModules.isNotEmpty()) " · ${bundle.planModules.size} 个方案模块" else ""
            onShowBanner("教务学业同步完成：$gradePart$planPart")
          }
        },
        onFailure = { err ->
          val msg = if (err is JwxsSessionExpiredException) "教务登录态已过期，请先点右上角同步重新登录" else (err.message ?: "学业数据同步失败")
          academic.update { it.copy(expansionLoading = false, expansionError = if (silent) null else msg) }
          if (!silent) onShowBanner(msg)
        },
      )
    }
  }

  private var prewarmCatalogJob: Job? = null
  private var prewarmCoreZonesJob: Job? = null

  fun prewarmFreeClassroomCatalog() {
    val coord = coordinator ?: return
    if (prewarmCatalogJob?.isActive == true) return
    prewarmCatalogJob = scope.launch {
      val catalog = runSuspendCatching { coord.prewarmFreeClassroomCatalog().getOrNull() }.getOrNull()
      if (!catalog.isNullOrEmpty()) {
        academic.update { cur ->
          cur.copy(freeClassroomCatalog = catalog)
        }
      }
    }
  }

  private suspend fun persistZoneCacheSnapshot(
    coord: JwxsSyncCoordinator,
    zone: TiangongFreeClassroomZone,
    week: Int,
    dayOfWeek: Int,
    fallbackRooms: List<JwxsFreeClassroom>,
  ) {
    val fullDayRooms: List<JwxsFreeClassroom> = when (zone) {
      TiangongFreeClassroomZone.FIRST_PUBLIC -> {
        coord.getLatestTodayFreeClassroomRooms("西区", "第一公共教学楼")
          .filter { TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.FIRST_PUBLIC, it.classroomName) }
          .map { it.copy(campusName = it.campusName.ifBlank { "西区" }, buildingName = "第一公共教学楼") }
          .ifEmpty { fallbackRooms }
      }
      TiangongFreeClassroomZone.SECOND_PUBLIC -> {
        coord.getLatestTodayFreeClassroomRooms("东区", "第二公共教学楼")
          .filter { TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.SECOND_PUBLIC, it.classroomName) }
          .map { it.copy(campusName = it.campusName.ifBlank { "东区" }, buildingName = "第二公共教学楼") }
          .ifEmpty { fallbackRooms }
      }
      TiangongFreeClassroomZone.NORTH_CORE -> {
        val deduped = LinkedHashMap<String, JwxsFreeClassroom>()
        zone.coreBuildings.forEach { bld ->
          coord.getLatestTodayFreeClassroomRooms("北区", bld)
            .filter { TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.NORTH_CORE, it.classroomName) }
            .forEach { r ->
              val stamped = r.copy(campusName = r.campusName.ifBlank { "北区" }, buildingName = bld)
              deduped.putIfAbsent("${stamped.buildingName}|${stamped.classroomName}", stamped)
            }
        }
        deduped.values.toList().ifEmpty { fallbackRooms }
      }
      TiangongFreeClassroomZone.OTHER -> fallbackRooms
    }
    if (fullDayRooms.isEmpty()) return
    val todayIso = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
    coord.upsertFreeClassroomCache(
      JwxsFreeClassroomCacheSnapshot(
        zoneKey = zone.key,
        dateIso = todayIso,
        dayOfWeek = dayOfWeek,
        week = week,
        fetchedAtEpochMs = System.currentTimeMillis(),
        rooms = fullDayRooms,
      ),
    )
  }

  private fun formatCacheTimestamp(epochMs: Long, isSameDay: Boolean): String {
    val dt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.of("Asia/Shanghai"))
    val pattern = if (isSameDay) "HH:mm" else "MM-dd HH:mm"
    return DateTimeFormatter.ofPattern(pattern).format(dt)
  }

  private fun scheduleCoreZonesPrewarm(
    coord: JwxsSyncCoordinator,
    week: Int,
    dayOfWeek: Int,
    startPeriod: Int,
    endPeriod: Int,
    completedZone: TiangongFreeClassroomZone,
  ) {
    val targets = buildList {
      if (completedZone != TiangongFreeClassroomZone.FIRST_PUBLIC) {
        add(Triple(TiangongFreeClassroomZone.FIRST_PUBLIC, "西区", "第一公共教学楼"))
      }
      if (completedZone != TiangongFreeClassroomZone.SECOND_PUBLIC) {
        add(Triple(TiangongFreeClassroomZone.SECOND_PUBLIC, "东区", "第二公共教学楼"))
      }
      if (completedZone != TiangongFreeClassroomZone.NORTH_CORE) {
        add(Triple(TiangongFreeClassroomZone.NORTH_CORE, "北区", "教学B"))
        add(Triple(TiangongFreeClassroomZone.NORTH_CORE, "北区", "教学C"))
      }
    }
    if (targets.isEmpty()) return
    prewarmCoreZonesJob?.cancel()
    prewarmCoreZonesJob = scope.launch {
      var northAnySucceeded = false
      for ((zone, campus, bld) in targets) {
        delay(800L)
        val res = runSuspendCatching {
          coord.queryFreeClassrooms(
            week = week,
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            campusKeyword = campus,
            buildingKeyword = bld,
            forceRefresh = false,
          )
        }.getOrNull()
        val fetched = res?.getOrNull()
        if (fetched != null) {
          if (zone == TiangongFreeClassroomZone.NORTH_CORE) {
            northAnySucceeded = true
          } else {
            persistZoneCacheSnapshot(coord, zone, week, dayOfWeek, fetched)
          }
        }
      }
      if (northAnySucceeded) {
        persistZoneCacheSnapshot(coord, TiangongFreeClassroomZone.NORTH_CORE, week, dayOfWeek, emptyList())
      }
    }
  }

  fun queryFreeClassrooms(
    week: Int,
    dayOfWeek: Int,
    startPeriod: Int,
    endPeriod: Int,
    campusKeyword: String = "",
    buildingKeyword: String = "",
    slotLabel: String = "",
    forceRefresh: Boolean = false,
    isNowMode: Boolean = false,
  ) {
    val coord = coordinator ?: return
    prewarmCoreZonesJob?.cancel()
    freeClassroomJob?.cancel()
    val targetZone = TiangongFreeClassroomZone.fromKeyOrDefault(
      campusKeyword.trim().ifBlank { academic.value.selectedFreeZone },
    )
    val primaryCampus = targetZone.urpCampuses.firstOrNull().orEmpty()
    val targetBuilding = buildingKeyword.trim()
    val effectiveSlotLabel = slotLabel.ifBlank {
      if (startPeriod == endPeriod) "今日第 $startPeriod 节" else "今日第 $startPeriod–$endPeriod 节"
    }
    // Update UI state synchronously BEFORE launching coroutine, keeping previous rooms intact
    // during the fetch so UI can smoothly cross-fade/hold without skeleton flash or animation drops.
    academic.update { cur ->
      cur.copy(
        freeClassroomsLoading = true,
        freeClassroomsNotice = null,
        freeClassroomsError = null,
        selectedFreeZone = targetZone.key,
        selectedFreeCampus = primaryCampus,
        selectedFreeBuilding = targetBuilding,
        freeClassroomsSlotLabel = effectiveSlotLabel,
        freeClassroomsStartPeriod = startPeriod,
        freeClassroomsEndPeriod = endPeriod,
        freeClassroomsIsNowMode = isNowMode,
      )
    }
    freeClassroomJob = scope.launch {

      val zoneResult: Result<List<JwxsFreeClassroom>> = when (targetZone) {
        TiangongFreeClassroomZone.FIRST_PUBLIC -> {
          coord.queryFreeClassrooms(
            week = week,
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            campusKeyword = "西区",
            buildingKeyword = "第一公共教学楼",
            forceRefresh = forceRefresh,
          ).map { rooms ->
            rooms
              .filter { TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.FIRST_PUBLIC, it.classroomName) }
              .map { r ->
                r.copy(
                  campusName = r.campusName.ifBlank { "西区" },
                  buildingName = "第一公共教学楼",
                )
              }
          }
        }

        TiangongFreeClassroomZone.SECOND_PUBLIC -> {
          coord.queryFreeClassrooms(
            week = week,
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            campusKeyword = "东区",
            buildingKeyword = "第二公共教学楼",
            forceRefresh = forceRefresh,
          ).map { rooms ->
            rooms
              .filter { TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.SECOND_PUBLIC, it.classroomName) }
              .map { r ->
                r.copy(
                  campusName = r.campusName.ifBlank { "东区" },
                  buildingName = "第二公共教学楼",
                )
              }
          }
        }

        TiangongFreeClassroomZone.NORTH_CORE -> {
          runSuspendCatching {
            runSuspendCatching { coord.prewarmFreeClassroomCatalog() }
            // Query 教学B and 教学C sequentially to avoid URP per-session concurrency throttle (status=203)
            val results = targetZone.coreBuildings.map { bld ->
              bld to coord.queryFreeClassrooms(
                week = week,
                dayOfWeek = dayOfWeek,
                startPeriod = startPeriod,
                endPeriod = endPeriod,
                campusKeyword = "北区",
                buildingKeyword = bld,
                forceRefresh = forceRefresh,
              )
            }
            val successes = results.mapNotNull { (bld, res) ->
              res.getOrNull()
                ?.filter { TiangongFreeClassroomZone.matchesCoreRoomName(TiangongFreeClassroomZone.NORTH_CORE, it.classroomName) }
                ?.map { r ->
                  r.copy(
                    campusName = r.campusName.ifBlank { "北区" },
                    buildingName = bld,
                  )
                }
            }
            if (successes.isEmpty()) {
              val errors = results.mapNotNull { it.second.exceptionOrNull() }
              val sessionExpired = errors.firstOrNull { it is JwxsSessionExpiredException }
              throw (sessionExpired ?: errors.firstOrNull() ?: IllegalStateException("空教室查询失败"))
            }
            val deduped = LinkedHashMap<String, JwxsFreeClassroom>()
            successes.flatten().forEach { room ->
              deduped.putIfAbsent("${room.buildingName}|${room.classroomName}", room)
            }
            deduped.values.toList()
          }
        }

        TiangongFreeClassroomZone.OTHER -> {
          runSuspendCatching {
            // Warm `/freeClassroom/index` once before spawning parallel campus & core-building queries
            runSuspendCatching { coord.prewarmFreeClassroomCatalog() }
            val coreScopes = listOf(
              Triple("西区", "第一公共教学楼", TiangongFreeClassroomZone.FIRST_PUBLIC),
              Triple("东区", "第二公共教学楼", TiangongFreeClassroomZone.SECOND_PUBLIC),
              Triple("北区", "教学B", TiangongFreeClassroomZone.NORTH_CORE),
              Triple("北区", "教学C", TiangongFreeClassroomZone.NORTH_CORE),
            )
            // Query sequentially (cached core buildings return in 0ms; uncached hits avoid URP status=203 throttle)
            val coreResults = coreScopes.map { (campus, bld, zone) ->
              Triple(
                campus,
                zone,
                coord.queryFreeClassrooms(
                  week = week,
                  dayOfWeek = dayOfWeek,
                  startPeriod = startPeriod,
                  endPeriod = endPeriod,
                  campusKeyword = campus,
                  buildingKeyword = bld,
                  forceRefresh = forceRefresh,
                ),
              )
            }
            val campusResults = targetZone.urpCampuses.map { campus ->
              campus to coord.queryFreeClassrooms(
                week = week,
                dayOfWeek = dayOfWeek,
                startPeriod = startPeriod,
                endPeriod = endPeriod,
                campusKeyword = campus,
                buildingKeyword = "",
                forceRefresh = forceRefresh,
              )
            }
            val successes = campusResults.mapNotNull { (campus, res) ->
              res.getOrNull()?.map { r ->
                val resolvedCampus = r.campusName.ifBlank { campus }
                val resolvedBld = r.buildingName.ifBlank { "${resolvedCampus}其他教室" }
                r.copy(campusName = resolvedCampus, buildingName = resolvedBld)
              }
            }
            if (successes.isEmpty()) {
              val errors = campusResults.mapNotNull { it.second.exceptionOrNull() }
              val sessionExpired = errors.firstOrNull { it is JwxsSessionExpiredException }
              throw (sessionExpired ?: errors.firstOrNull() ?: IllegalStateException("空教室查询失败"))
            }
            val coreRoomKeys = HashSet<String>()
            coreResults.forEach { (campus, zone, res) ->
              res.getOrNull()?.forEach { r ->
                if (TiangongFreeClassroomZone.matchesCoreRoomName(zone, r.classroomName)) {
                  coreRoomKeys += "${r.campusName.ifBlank { campus }}|${r.classroomName.trim()}"
                }
              }
            }
            val deduped = LinkedHashMap<String, JwxsFreeClassroom>()
            successes.flatten().forEach { room ->
              val roomKey = "${room.campusName}|${room.classroomName.trim()}"
              if (roomKey !in coreRoomKeys && TiangongFreeClassroomZone.classify(room) == TiangongFreeClassroomZone.OTHER) {
                deduped.putIfAbsent("${room.campusName}|${room.buildingName}|${room.classroomName}", room)
              }
            }
            deduped.values.toList()
          }
        }
      }

      zoneResult.fold(
        onSuccess = { rooms ->
          val liveCatalog = coord.getCachedFreeClassroomCatalog()
          val rawNotice = coord.getLastFreeClassroomNotice().ifBlank { null }
          val notice = when {
            rooms.isNotEmpty() -> null
            rawNotice != null && (rawNotice.contains("结束") || rawNotice.contains("非教学") || rawNotice.contains("夜间")) -> rawNotice
            else -> "${targetZone.label}在所选时段暂无空闲教室，可切换其他区域或节次。"
          }
          academic.update { cur ->
            cur.copy(
              freeClassrooms = rooms,
              freeClassroomCatalog = liveCatalog.ifEmpty { cur.freeClassroomCatalog },
              freeClassroomsLoadedZone = targetZone.key,
              freeClassroomsLoadedCampus = primaryCampus,
              freeClassroomsQueryRevision = cur.freeClassroomsQueryRevision + 1,
              freeClassroomsLoading = false,
              freeClassroomsQueried = true,
              freeClassroomsFromCache = false,
              freeClassroomsCacheHint = null,
              freeClassroomsNotice = notice,
              freeClassroomsError = null,
            )
          }
          if (rooms.isNotEmpty()) {
            persistZoneCacheSnapshot(coord, targetZone, week, dayOfWeek, rooms)
          }
          if (rooms.isNotEmpty() && targetZone != TiangongFreeClassroomZone.OTHER) {
            scheduleCoreZonesPrewarm(
              coord = coord,
              week = week,
              dayOfWeek = dayOfWeek,
              startPeriod = startPeriod,
              endPeriod = endPeriod,
              completedZone = targetZone,
            )
          }
        },
        onFailure = { err ->
          val liveCatalog = coord.getCachedFreeClassroomCatalog()
          val isSessionExpired = err is JwxsSessionExpiredException
          val todayIso = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
          val cachedSnapshots = coord.readFreeClassroomCache()
          val cacheHit = JwxsFreeClassroomCacheResolver.resolveForPeriod(
            snapshots = cachedSnapshots,
            zoneKey = targetZone.key,
            todayIso = todayIso,
            todayDayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
          )
          if (cacheHit != null) {
            val timeLabel = formatCacheTimestamp(cacheHit.snapshot.fetchedAtEpochMs, cacheHit.isSameDay)
            val cacheHint = when {
              cacheHit.isSameDay && isSessionExpired ->
                "当前展示今日 $timeLabel 缓存数据（教务登录态已过期，无需重登亦可查楼层与节次）"
              cacheHit.isSameDay ->
                "当前展示今日 $timeLabel 缓存数据（实时拉取暂不可用）"
              isSessionExpired ->
                "当前展示 $timeLabel 同星期缓存参考数据（教务登录态已过期，实际以实时课表为准）"
              else ->
                "当前展示 $timeLabel 同星期缓存参考数据（实时拉取暂不可用，实际以实时课表为准）"
            }
            val emptyCacheNotice = if (cacheHit.filteredRooms.isEmpty()) {
              val minAvail = cacheHit.availablePeriods.minOrNull()
              if (minAvail != null && endPeriod < minAvail) {
                "缓存快照仅包含第 ${minAvail}–10 节空教室数据，请切换后续节次或重新登录刷新。"
              } else {
                "缓存显示${targetZone.label}在所选时段暂无空闲教室，可切换其他区域或节次。"
              }
            } else {
              null
            }
            academic.update { cur ->
              cur.copy(
                freeClassrooms = cacheHit.filteredRooms,
                freeClassroomCatalog = liveCatalog.ifEmpty { cur.freeClassroomCatalog },
                freeClassroomsLoadedZone = targetZone.key,
                freeClassroomsLoadedCampus = primaryCampus,
                freeClassroomsQueryRevision = cur.freeClassroomsQueryRevision + 1,
                freeClassroomsLoading = false,
                freeClassroomsQueried = true,
                freeClassroomsFromCache = true,
                freeClassroomsCacheHint = cacheHint,
                freeClassroomsNotice = emptyCacheNotice,
                freeClassroomsError = null,
              )
            }
            if (forceRefresh) {
              onShowBanner(
                if (isSessionExpired) "教务登录态已过期，当前继续展示缓存数据，可点「重新登录刷新」更新"
                else "实时刷新失败，当前继续展示本地缓存数据",
              )
            }
          } else {
            val msg = if (isSessionExpired) "教务会话已过期，请重新登录后查询空教室" else (err.message ?: "空教室查询失败")
            academic.update { cur ->
              cur.copy(
                freeClassroomCatalog = liveCatalog.ifEmpty { cur.freeClassroomCatalog },
                freeClassroomsQueryRevision = cur.freeClassroomsQueryRevision + 1,
                freeClassroomsLoading = false,
                freeClassroomsFromCache = false,
                freeClassroomsCacheHint = null,
                freeClassroomsNotice = null,
                freeClassroomsError = msg,
              )
            }
          }
        },
      )
    }
  }

  fun queryFreeClassroomsNow(
    currentWeek: Int,
    bellSlots: List<BellSlot>,
    campusKeyword: String = "",
    buildingKeyword: String = "",
    forceRefresh: Boolean = false,
  ) {
    val chinaZone = ZoneId.of("Asia/Shanghai")
    val today = LocalDate.now(chinaZone)
    val nowTime = LocalTime.now(chinaZone)
    val window = JwxsAcademicAnalyzer.resolveCurrentFreeSlotWindow(nowTime, bellSlots)
    queryFreeClassrooms(
      week = currentWeek,
      dayOfWeek = today.dayOfWeek.value,
      startPeriod = window.currentPeriod,
      endPeriod = window.nextPeriod,
      campusKeyword = campusKeyword,
      buildingKeyword = buildingKeyword,
      slotLabel = "此刻有空 · ${window.label}",
      forceRefresh = forceRefresh,
      isNowMode = true,
    )
  }

  fun forceRefreshFreeClassrooms(
    currentWeek: Int,
    bellSlots: List<BellSlot>,
    campusKeyword: String = "",
    buildingKeyword: String = "",
  ) {
    val cur = academic.value
    if (cur.freeClassroomsIsNowMode || cur.freeClassroomsStartPeriod !in 1..10) {
      queryFreeClassroomsNow(
        currentWeek = currentWeek,
        bellSlots = bellSlots,
        campusKeyword = campusKeyword,
        buildingKeyword = buildingKeyword,
        forceRefresh = true,
      )
    } else {
      val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
      queryFreeClassrooms(
        week = currentWeek,
        dayOfWeek = today.dayOfWeek.value,
        startPeriod = cur.freeClassroomsStartPeriod,
        endPeriod = cur.freeClassroomsEndPeriod.coerceAtLeast(cur.freeClassroomsStartPeriod),
        campusKeyword = campusKeyword,
        buildingKeyword = buildingKeyword,
        forceRefresh = true,
        isNowMode = false,
      )
    }
  }

  fun diagnoseAcademicEndpoints() {
    val coord = coordinator ?: return
    scope.launch {
      academic.update { it.copy(diagLoading = true, diagReport = null) }
      coord.diagnoseAcademicEndpoints().fold(
        onSuccess = { report ->
          academic.update { it.copy(diagLoading = false, diagReport = report) }
        },
        onFailure = { err ->
          academic.update { it.copy(diagLoading = false, diagReport = "诊断失败：${err.message ?: "未知错误"}") }
        },
      )
    }
  }

  fun dismissAcademicDiagReport() {
    academic.update { it.copy(diagReport = null) }
  }

  fun saveCourseOverride(override: JwxsCourseOverride) {
    scope.launch {
      runSuspendCatching { saveCourseOverrideAction(override) }
      onShowBanner("已保存「${override.overrideType.label}」，不会被教务同步覆盖")
    }
  }

  fun deleteCourseOverride(overrideId: String) {
    scope.launch {
      runSuspendCatching { deleteCourseOverrideAction(overrideId) }
      onShowBanner("已撤销本地课程覆写")
    }
  }

  fun restoreOfficialCourse(targetCourseId: String) {
    scope.launch {
      runSuspendCatching { deleteOverridesForCourseAction(targetCourseId) }
      onShowBanner("已恢复该课程的教务原始安排")
    }
  }

  companion object {
    private const val KEEP_ALIVE_COOLDOWN_MS = 10L * 60_000L
  }
}
