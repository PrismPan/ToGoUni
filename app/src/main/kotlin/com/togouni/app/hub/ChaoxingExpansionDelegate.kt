package com.togouni.app.hub

import androidx.compose.runtime.Immutable
import com.togouni.connector.chaoxing.ChaoxingLibraryClient
import com.togouni.connector.chaoxing.ChaoxingLibraryRoomDetail
import com.togouni.connector.chaoxing.ChaoxingSignInWebFallbackException
import com.togouni.connector.chaoxing.ChaoxingSyncCoordinator
import com.togouni.core.data.CampusHubRepository
import com.togouni.core.model.ChaoxingChapterNode
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingLibraryFavorite
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingLibraryRoom
import com.togouni.core.model.ChaoxingLibrarySeat
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingSignInDetail
import com.togouni.core.model.ChaoxingSignInUserState
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkAttachment
import com.togouni.core.model.ChaoxingWorkDetail
import com.togouni.core.model.ChaoxingWorkDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ChaoxingSignInFallbackPrompt(
  val activity: ChaoxingSignInActivity,
  val reason: String,
  val errorCode: String = "",
)

@Immutable
data class ChaoxingExpansionState(
  val diagLoading: Boolean = false,
  val diagReport: String? = null,
  // Library seat (single source of truth from ChaoxingLibraryClient)
  val libraryDeptIdEnc: String = ChaoxingLibraryClient.DEFAULT_TIANGONG_FID_ENC,
  val libraryRooms: List<ChaoxingLibraryRoom> = emptyList(),
  val libraryRoomsLoading: Boolean = false,
  val selectedLibraryRoomId: String = "",
  val libraryRoomDetail: ChaoxingLibraryRoomDetail? = null,
  val libraryRoomDetailLoading: Boolean = false,
  val libraryExtraOccupiedSeats: Set<String> = emptySet(),
  val librarySeats: List<ChaoxingLibrarySeat> = emptyList(),
  val librarySeatsLoading: Boolean = false,
  val libraryFavorites: List<ChaoxingLibraryFavorite> = emptyList(),
  val libraryReservations: List<ChaoxingLibraryReservation> = emptyList(),
  val libraryActionBusy: Boolean = false,
  // Work detail, native submission & offline work drafts (Room v5)
  val workDrafts: List<ChaoxingWorkDraft> = emptyList(),
  val selectedWorkDetail: ChaoxingWorkDetail? = null,
  val workDetailLoading: Boolean = false,
  val workDetailError: String? = null,
  val workSubmitBusy: Boolean = false,
  val workUploadBusy: Boolean = false,
  // Classroom sign-in (R2/R3 verified mobilelearn activelist + on-demand getPPTActiveInfo)
  val signInActivities: List<ChaoxingSignInActivity> = emptyList(),
  val signInLoading: Boolean = false,
  val signInBusyActiveId: String? = null,
  val selectedSignInDetail: ChaoxingSignInDetail? = null,
  val signInDetailLoading: Boolean = false,
  val signInWebFallbackPrompt: ChaoxingSignInFallbackPrompt? = null,
  // Course chapter tree (R3 verified /gas/clazz App UA)
  val selectedCourseId: String = "",
  val chapters: List<ChaoxingChapterNode> = emptyList(),
  val chaptersLoading: Boolean = false,
)

/**
 * Isolated V1.6 domain delegate for Chaoxing compliant manual expansion features
 * (read-only diagnostics, library seat, offline work drafts, manual sign-in, course chapter reader).
 * Keeps [TguHubViewModel] well under the 1,500-line ceiling.
 */
internal class ChaoxingExpansionDelegate(
  private val scope: CoroutineScope,
  private val repository: CampusHubRepository?,
  private val coordinatorProvider: () -> ChaoxingSyncCoordinator?,
  private val onShowBanner: (String) -> Unit,
) {
  val state = MutableStateFlow(ChaoxingExpansionState())
  private var diagJob: Job? = null
  private var libraryJob: Job? = null
  private var libraryConfigJob: Job? = null
  private var seatGridJob: Job? = null
  private var usedSeatsJob: Job? = null
  private var signInJob: Job? = null
  private var signInDetailJob: Job? = null
  private var chapterJob: Job? = null
  private var workDetailJob: Job? = null

  init {
    if (repository != null) {
      scope.launch {
        repository.observeChaoxingLibraryFavorites().collect { favs ->
          state.update { it.copy(libraryFavorites = favs) }
        }
      }
      scope.launch {
        repository.observeChaoxingLibraryReservations().collect { reserves ->
          state.update { it.copy(libraryReservations = reserves) }
        }
      }
      scope.launch {
        repository.observeChaoxingWorkDrafts().collect { drafts ->
          state.update { it.copy(workDrafts = drafts) }
        }
      }
    }
  }

  fun runReadOnlyDiagnostics() {
    val coord = coordinatorProvider() ?: return
    if (state.value.diagLoading) return
    diagJob?.cancel()
    diagJob = scope.launch {
      state.update { it.copy(diagLoading = true, diagReport = null) }
      coord.diagnoseV16Endpoints().fold(
        onSuccess = { report ->
          state.update { it.copy(diagLoading = false, diagReport = report) }
        },
        onFailure = { err ->
          state.update { it.copy(diagLoading = false) }
          onShowBanner("学习通只读诊断失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun dismissDiagReport() {
    state.update { it.copy(diagReport = null) }
  }

  // --- Library Seat ---
  fun refreshLibraryOverview() {
    val coord = coordinatorProvider() ?: return
    libraryJob?.cancel()
    libraryJob = scope.launch {
      val savedEnc = coord.getLibraryDeptIdEnc()
      state.update { it.copy(libraryDeptIdEnc = savedEnc, libraryRoomsLoading = true) }
      coord.refreshLibraryReservations()
      if (savedEnc.isBlank()) {
        state.update { it.copy(libraryRoomsLoading = false, libraryRooms = emptyList()) }
        return@launch
      }
      coord.fetchLibraryRooms().fold(
        onSuccess = { rooms ->
          state.update { it.copy(libraryRoomsLoading = false, libraryRooms = rooms) }
        },
        onFailure = { err ->
          state.update { it.copy(libraryRoomsLoading = false) }
          onShowBanner("刷新图书馆阅览室失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun saveLibraryDeptIdEnc(rawInput: String) {
    val coord = coordinatorProvider() ?: return
    libraryConfigJob?.cancel()
    libraryConfigJob = scope.launch {
      coord.saveLibraryDeptIdEnc(rawInput).fold(
        onSuccess = { enc ->
          state.update { it.copy(libraryDeptIdEnc = enc) }
          onShowBanner("已绑定图书馆馆区参数，正在加载阅览室…")
          refreshLibraryOverview()
        },
        onFailure = { err ->
          onShowBanner(err.message ?: "未识别到有效的图书馆链接或 deptIdEnc")
        },
      )
    }
  }

  fun clearLibraryDeptIdEnc() {
    val coord = coordinatorProvider() ?: return
    libraryConfigJob?.cancel()
    usedSeatsJob?.cancel()
    libraryConfigJob = scope.launch {
      coord.clearLibraryDeptIdEnc()
      state.update {
        it.copy(
          libraryDeptIdEnc = "",
          libraryRooms = emptyList(),
          selectedLibraryRoomId = "",
          librarySeats = emptyList(),
        )
      }
      onShowBanner("已清除已绑定的图书馆馆区参数")
    }
  }

  fun loadLibraryRoomDetail(roomId: String, dayIso: String, fallbackCapacity: Int = 0) {
    val coord = coordinatorProvider() ?: return
    seatGridJob?.cancel()
    usedSeatsJob?.cancel()
    seatGridJob = scope.launch {
      state.update {
        it.copy(
          selectedLibraryRoomId = roomId,
          libraryRoomDetailLoading = true,
          libraryExtraOccupiedSeats = emptySet(),
        )
      }
      coord.fetchLibraryRoomDetail(roomId, dayIso, fallbackCapacity).fold(
        onSuccess = { detail ->
          state.update {
            it.copy(
              libraryRoomDetailLoading = false,
              libraryRoomDetail = detail,
            )
          }
        },
        onFailure = { err ->
          state.update { it.copy(libraryRoomDetailLoading = false, libraryRoomDetail = null) }
          onShowBanner("加载阅览室实时时段失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun refreshLibraryUsedSeats(roomId: String, dayIso: String, startTime: String, endTime: String) {
    val coord = coordinatorProvider() ?: return
    usedSeatsJob?.cancel()
    usedSeatsJob = scope.launch {
      coord.fetchLibraryUsedSeatNums(roomId, dayIso, startTime, endTime).onSuccess { used ->
        if (state.value.selectedLibraryRoomId == roomId) {
          state.update { it.copy(libraryExtraOccupiedSeats = used) }
        }
      }
    }
  }

  fun loadLibrarySeatGrid(
    roomId: String,
    dayIso: String = "",
    startTime: String = "",
    endTime: String = "",
  ) {
    val coord = coordinatorProvider() ?: return
    seatGridJob?.cancel()
    seatGridJob = scope.launch {
      state.update { it.copy(selectedLibraryRoomId = roomId, librarySeatsLoading = true) }
      coord.fetchLibrarySeatGrid(roomId, dayIso, startTime, endTime).fold(
        onSuccess = { seats ->
          state.update { it.copy(librarySeatsLoading = false, librarySeats = seats) }
        },
        onFailure = { err ->
          state.update { it.copy(librarySeatsLoading = false) }
          onShowBanner("加载座位图失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun submitLibraryReservation(
    room: ChaoxingLibraryRoom,
    dayIso: String,
    startTime: String,
    endTime: String,
    seatNum: String,
    onSuccessDone: () -> Unit,
    onCaptchaFallback: () -> Unit,
  ) {
    val coord = coordinatorProvider() ?: return
    if (state.value.libraryActionBusy) return
    scope.launch {
      state.update { it.copy(libraryActionBusy = true) }
      coord.submitLibraryReservation(room.roomId, dayIso, startTime, endTime, seatNum).fold(
        onSuccess = { outcome ->
          state.update { it.copy(libraryActionBusy = false) }
          if (outcome.success) {
            onShowBanner(outcome.message)
            onSuccessDone()
            delay(850)
            coord.refreshLibraryReservations()
          } else if (outcome.requiresCaptchaFallback) {
            onShowBanner("${outcome.message}，正在打开官方验证页…")
            onCaptchaFallback()
          } else {
            onShowBanner(outcome.message)
          }
        },
        onFailure = { err ->
          state.update { it.copy(libraryActionBusy = false) }
          onShowBanner("提交预约失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun cancelLibraryReservation(reservationId: String) = performLibraryReservationAction(reservationId, "cancel")

  fun performLibraryReservationAction(reservationId: String, action: String) {
    val coord = coordinatorProvider() ?: return
    if (state.value.libraryActionBusy) return
    scope.launch {
      state.update { it.copy(libraryActionBusy = true) }
      coord.performLibraryReservationAction(reservationId, action).fold(
        onSuccess = { msg ->
          state.update { it.copy(libraryActionBusy = false) }
          onShowBanner(msg)
          delay(850)
          coord.refreshLibraryReservations()
        },
        onFailure = { err ->
          state.update { it.copy(libraryActionBusy = false) }
          onShowBanner("操作失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun toggleLibraryFavorite(room: ChaoxingLibraryRoom, seatNum: String = "") {
    val coord = coordinatorProvider() ?: return
    val favId = if (seatNum.isBlank()) "room_${room.roomId}" else "seat_${room.roomId}_$seatNum"
    val exists = state.value.libraryFavorites.any { it.id == favId }
    scope.launch {
      if (exists) {
        coord.deleteLibraryFavorite(favId)
        onShowBanner("已取消收藏")
      } else {
        coord.saveLibraryFavorite(
          ChaoxingLibraryFavorite(
            id = favId,
            roomId = room.roomId,
            campusName = room.campusName,
            roomName = room.roomName,
            seatNum = seatNum,
            pinnedAtEpochMs = System.currentTimeMillis(),
          ),
        )
        onShowBanner(if (seatNum.isBlank()) "已收藏 ${room.roomName}" else "已收藏 ${room.roomName} $seatNum 号座")
      }
    }
  }

  fun deleteLibraryFavorite(id: String) {
    val coord = coordinatorProvider() ?: return
    scope.launch { coord.deleteLibraryFavorite(id) }
  }

  fun buildLibraryPortalUrl(): String =
    coordinatorProvider()?.buildLibraryPortalUrl(state.value.libraryDeptIdEnc).orEmpty()

  fun buildLibraryRoomSelectUrl(roomId: String, dayIso: String = ""): String {
    val targetDay = dayIso.trim().ifBlank { java.time.LocalDate.now().toString() }
    val enc = state.value.libraryDeptIdEnc
    return coordinatorProvider()?.buildLibraryRoomSelectUrl(roomId = roomId, dayIso = targetDay, deptIdEnc = enc).orEmpty()
  }

  suspend fun prepareLibraryWebSession() {
    coordinatorProvider()?.syncLibraryCookiesToWebView()
  }

  // --- Work Detail & Offline Drafts ---
  fun loadWorkDetail(
    todo: ChaoxingTodoItem,
    forceRedo: Boolean = false,
    explicitRedoUrl: String = "",
    silent: Boolean = false,
  ) {
    val coord = coordinatorProvider() ?: return
    workDetailJob?.cancel()
    workDetailJob = scope.launch {
      if (!silent) {
        state.update {
          it.copy(
            workDetailLoading = true,
            workDetailError = null,
            selectedWorkDetail = it.selectedWorkDetail?.takeIf { d -> d.workId == todo.id },
          )
        }
      }
      // Keep WebView CookieManager aligned with OkHttp session so cold-start image/PDF previews stay authenticated.
      runCatching { coord.syncLibraryCookiesToWebView() }
      coord.fetchWorkDetail(todo, forceRedo = forceRedo, explicitRedoUrl = explicitRedoUrl).fold(
        onSuccess = { detail ->
          state.update {
            it.copy(
              selectedWorkDetail = detail,
              workDetailLoading = false,
              workDetailError = null,
            )
          }
          if (forceRedo && detail.canNativeSubmit) {
            onShowBanner("已进入原生修改 / 重做模式")
          } else if (forceRedo && !detail.canNativeSubmit) {
            onShowBanner("该作业重做页暂不支持原生编辑，可点底部「官方页」修改")
          }
        },
        onFailure = { err ->
          if (!silent) {
            state.update {
              it.copy(
                workDetailLoading = false,
                workDetailError = err.message ?: "加载作业详情失败，可直接打开应用内官方页作答",
              )
            }
          }
        },
      )
    }
  }

  fun clearWorkDetail() {
    workDetailJob?.cancel()
    state.update { it.copy(selectedWorkDetail = null, workDetailLoading = false, workDetailError = null, workSubmitBusy = false, workUploadBusy = false) }
  }

  fun submitWork(
    todo: ChaoxingTodoItem,
    detail: ChaoxingWorkDetail,
    answers: Map<String, String>,
    tempSave: Boolean,
    onWebFallback: (url: String, hint: String) -> Unit,
    onSubmitted: () -> Unit,
  ) {
    val coord = coordinatorProvider() ?: return
    if (state.value.workSubmitBusy) return
    scope.launch {
      state.update { it.copy(workSubmitBusy = true) }
      coord.submitWork(detail = detail, answers = answers, tempSave = tempSave).fold(
        onSuccess = { outcome ->
          state.update { it.copy(workSubmitBusy = false) }
          onShowBanner(outcome.message)
          if (outcome.success) {
            if (!tempSave) {
              coord.deleteWorkDraft(detail.workId)
              onSubmitted()
              delay(600)
              coord.refreshAll()
            } else {
              loadWorkDetail(todo, silent = true)
            }
          } else if (outcome.requiresWebFallback) {
            onWebFallback(
              detail.detailUrl.ifBlank { todo.detailUrl },
              outcome.message,
            )
          }
        },
        onFailure = { err ->
          state.update { it.copy(workSubmitBusy = false) }
          onShowBanner("${if (tempSave) "云端暂存" else "提交作业"}失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun uploadWorkAttachment(
    detail: ChaoxingWorkDetail,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
    onUploaded: (ChaoxingWorkAttachment) -> Unit,
  ) {
    val coord = coordinatorProvider() ?: return
    if (state.value.workUploadBusy) return
    scope.launch {
      state.update { it.copy(workUploadBusy = true) }
      coord.uploadWorkAttachment(detail, fileName, mimeType, bytes).fold(
        onSuccess = { att ->
          state.update { it.copy(workUploadBusy = false) }
          onShowBanner("附件已上传：${att.name}")
          onUploaded(att)
        },
        onFailure = { err ->
          state.update { it.copy(workUploadBusy = false) }
          onShowBanner("附件上传失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun saveWorkDraft(
    workId: String,
    courseId: String,
    courseName: String,
    workTitle: String,
    answerText: String,
    detailUrl: String,
  ) {
    val coord = coordinatorProvider() ?: return
    scope.launch {
      val trimmed = answerText.trim()
      if (trimmed.isBlank()) {
        coord.deleteWorkDraft(workId)
        onShowBanner("已清空本地作业草稿")
      } else {
        coord.saveWorkDraft(
          ChaoxingWorkDraft(
            workId = workId,
            courseId = courseId,
            courseName = courseName,
            workTitle = workTitle,
            answerText = trimmed,
            detailUrl = detailUrl,
            updatedAtEpochMs = System.currentTimeMillis(),
          ),
        )
        onShowBanner("作业草稿已离线保存")
      }
    }
  }

  fun deleteWorkDraft(workId: String) {
    val coord = coordinatorProvider() ?: return
    scope.launch {
      coord.deleteWorkDraft(workId)
      onShowBanner("已删除本地草稿")
    }
  }

  // --- Compliant Manual Sign-In ---
  fun refreshSignInActivities() {
    val coord = coordinatorProvider() ?: return
    signInJob?.cancel()
    signInJob = scope.launch {
      state.update { it.copy(signInLoading = true) }
      coord.fetchSignInActivities().fold(
        onSuccess = { list ->
          state.update { it.copy(signInLoading = false, signInActivities = list) }
        },
        onFailure = { err ->
          state.update { it.copy(signInLoading = false) }
          onShowBanner("拉取课堂签到列表失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun loadSignInDetail(activity: ChaoxingSignInActivity) {
    val coord = coordinatorProvider() ?: return
    signInDetailJob?.cancel()
    signInDetailJob = scope.launch {
      state.update {
        it.copy(
          signInDetailLoading = true,
          selectedSignInDetail = it.selectedSignInDetail?.takeIf { d -> d.activeId == activity.activeId },
        )
      }
      coord.fetchSignInDetail(activity).fold(
        onSuccess = { detail ->
          state.update { cur ->
            val updatedList = if (detail.serverSignState != ChaoxingSignInUserState.UNKNOWN) {
              cur.signInActivities.map { item ->
                if (item.activeId == activity.activeId) {
                  item.copy(signState = detail.serverSignState)
                } else {
                  item
                }
              }
            } else {
              cur.signInActivities
            }
            cur.copy(
              signInActivities = updatedList,
              selectedSignInDetail = detail,
              signInDetailLoading = false,
            )
          }
        },
        onFailure = {
          state.update { it.copy(signInDetailLoading = false) }
        },
      )
    }
  }

  fun clearSignInDetail() {
    signInDetailJob?.cancel()
    state.update { it.copy(selectedSignInDetail = null, signInDetailLoading = false) }
  }

  fun dismissSignInFallbackPrompt() {
    state.update { it.copy(signInWebFallbackPrompt = null) }
  }

  private fun handleSignInSubmitFailure(
    activeId: String,
    courseId: String,
    clazzId: String,
    err: Throwable,
    fallbackBanner: String,
  ) {
    if (err is ChaoxingSignInWebFallbackException) {
      val cleanId = activeId.trim()
      val matched = state.value.signInActivities.firstOrNull { it.activeId == cleanId }
        ?: ChaoxingSignInActivity(
          activeId = cleanId,
          courseId = courseId,
          clazzId = clazzId,
          courseName = "课堂签到",
          title = "课堂签到",
          otherId = -1,
          statusCode = 1,
        )
      state.update {
        it.copy(
          signInBusyActiveId = null,
          signInWebFallbackPrompt = ChaoxingSignInFallbackPrompt(
            activity = matched,
            reason = err.message ?: fallbackBanner,
            errorCode = err.errorCode,
          ),
        )
      }
    } else {
      state.update { it.copy(signInBusyActiveId = null) }
      onShowBanner(err.message ?: fallbackBanner)
    }
  }

  fun buildOfficialSignInUrl(activity: ChaoxingSignInActivity): String =
    coordinatorProvider()?.buildOfficialSignInUrl(activity).orEmpty()

  fun tryBeginSignInBusy(activeId: String): Boolean {
    val cleanId = activeId.trim()
    if (cleanId.isBlank()) return false
    var acquired = false
    state.update { cur ->
      if (cur.signInBusyActiveId == null) {
        acquired = true
        cur.copy(signInBusyActiveId = cleanId)
      } else {
        cur
      }
    }
    return acquired
  }

  fun clearSignInBusyIfMatches(activeId: String) {
    state.update { cur ->
      if (cur.signInBusyActiveId == activeId) cur.copy(signInBusyActiveId = null) else cur
    }
  }

  private fun resolveSignInCoursePair(activeId: String, courseId: String = "", clazzId: String = ""): Pair<String, String> {
    if (courseId.isNotBlank() && clazzId.isNotBlank()) return courseId to clazzId
    val matched = state.value.signInActivities.firstOrNull { it.activeId == activeId.trim() }
    return courseId.ifBlank { matched?.courseId.orEmpty() } to clazzId.ifBlank { matched?.clazzId.orEmpty() }
  }

  fun submitNormalSignIn(activeId: String, courseId: String = "", clazzId: String = "") {
    val coord = coordinatorProvider() ?: return
    if (state.value.signInBusyActiveId != null) return
    val (resolvedCourseId, resolvedClazzId) = resolveSignInCoursePair(activeId, courseId, clazzId)
    scope.launch {
      state.update { it.copy(signInBusyActiveId = activeId) }
      coord.submitNormalSignIn(activeId, resolvedCourseId, resolvedClazzId).fold(
        onSuccess = { msg ->
          state.update { it.copy(signInBusyActiveId = null) }
          onShowBanner(msg)
          refreshSignInActivities()
        },
        onFailure = { err ->
          handleSignInSubmitFailure(activeId, resolvedCourseId, resolvedClazzId, err, "签到失败，请重试")
        },
      )
    }
  }

  fun submitCodeSignIn(activeId: String, code: String, courseId: String = "", clazzId: String = "") {
    val coord = coordinatorProvider() ?: return
    if (state.value.signInBusyActiveId != null) return
    val (resolvedCourseId, resolvedClazzId) = resolveSignInCoursePair(activeId, courseId, clazzId)
    scope.launch {
      state.update { it.copy(signInBusyActiveId = activeId) }
      coord.submitCodeSignIn(activeId, code, resolvedCourseId, resolvedClazzId).fold(
        onSuccess = { msg ->
          state.update { it.copy(signInBusyActiveId = null) }
          onShowBanner(msg)
          refreshSignInActivities()
        },
        onFailure = { err ->
          handleSignInSubmitFailure(activeId, resolvedCourseId, resolvedClazzId, err, "签到码提交失败")
        },
      )
    }
  }

  fun submitLocationSignIn(
    activeId: String,
    lat: Double,
    lng: Double,
    address: String,
    courseId: String = "",
    clazzId: String = "",
  ) {
    val coord = coordinatorProvider() ?: return
    val currentBusy = state.value.signInBusyActiveId
    if (currentBusy != null && currentBusy != activeId) return
    val (resolvedCourseId, resolvedClazzId) = resolveSignInCoursePair(activeId, courseId, clazzId)
    scope.launch {
      state.update { it.copy(signInBusyActiveId = activeId) }
      coord.submitLocationSignIn(activeId, lat, lng, address, resolvedCourseId, resolvedClazzId).fold(
        onSuccess = { msg ->
          state.update { it.copy(signInBusyActiveId = null) }
          onShowBanner(msg)
          refreshSignInActivities()
        },
        onFailure = { err ->
          handleSignInSubmitFailure(activeId, resolvedCourseId, resolvedClazzId, err, "定位签到失败")
        },
      )
    }
  }

  fun submitScannedQrSignIn(
    rawQr: String,
    fallbackActiveId: String = "",
    courseId: String = "",
    clazzId: String = "",
  ) {
    val coord = coordinatorProvider() ?: return
    if (state.value.signInBusyActiveId != null) return
    val busyKey = fallbackActiveId.ifBlank { "qr_scan" }
    val (resolvedCourseId, resolvedClazzId) = resolveSignInCoursePair(fallbackActiveId, courseId, clazzId)
    scope.launch {
      state.update { it.copy(signInBusyActiveId = busyKey) }
      coord.submitScannedQrSignIn(rawQr, fallbackActiveId, resolvedCourseId, resolvedClazzId).fold(
        onSuccess = { msg ->
          state.update { it.copy(signInBusyActiveId = null) }
          onShowBanner(msg)
          refreshSignInActivities()
        },
        onFailure = { err ->
          handleSignInSubmitFailure(fallbackActiveId, resolvedCourseId, resolvedClazzId, err, "二维码签到失败")
        },
      )
    }
  }

  // --- Course Chapter Tree Reader ---
  fun loadCourseChapters(course: ChaoxingCourse) {
    val coord = coordinatorProvider() ?: return
    chapterJob?.cancel()
    chapterJob = scope.launch {
      state.update { it.copy(selectedCourseId = course.courseId, chaptersLoading = true, chapters = emptyList()) }
      coord.fetchCourseChapters(course).fold(
        onSuccess = { nodes ->
          state.update { it.copy(chaptersLoading = false, chapters = nodes) }
        },
        onFailure = { err ->
          state.update { it.copy(chaptersLoading = false) }
          onShowBanner("加载课程章节失败：${err.message ?: err.javaClass.simpleName}")
        },
      )
    }
  }

  fun buildStudentCourseUrl(course: ChaoxingCourse): String =
    coordinatorProvider()?.buildStudentCourseUrl(course).orEmpty()

  fun buildChapterWebUrl(course: ChaoxingCourse, chapterId: String): String =
    coordinatorProvider()?.buildChapterWebUrl(course, chapterId).orEmpty()

  fun clearTransientState() {
    diagJob?.cancel()
    libraryJob?.cancel()
    seatGridJob?.cancel()
    signInJob?.cancel()
    signInDetailJob?.cancel()
    chapterJob?.cancel()
    state.update {
      it.copy(
        diagLoading = false,
        diagReport = null,
        libraryRooms = emptyList(),
        libraryRoomsLoading = false,
        selectedLibraryRoomId = "",
        librarySeats = emptyList(),
        librarySeatsLoading = false,
        libraryActionBusy = false,
        signInActivities = emptyList(),
        signInLoading = false,
        signInBusyActiveId = null,
        selectedSignInDetail = null,
        signInDetailLoading = false,
        signInWebFallbackPrompt = null,
        selectedCourseId = "",
        chapters = emptyList(),
        chaptersLoading = false,
      )
    }
  }
}
