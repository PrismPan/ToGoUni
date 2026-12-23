package com.togouni.app.hub

import com.togouni.connector.chaoxing.ChaoxingSecurityChallengeException
import com.togouni.connector.chaoxing.ChaoxingSessionExpiredException
import com.togouni.connector.chaoxing.ChaoxingSyncCoordinator
import com.togouni.core.data.network.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Domain delegate owning Chaoxing modal state, password/WebView login,
 * refresh job cancellation, and logout.
 */
internal class ChaoxingHubDelegate(
  private val scope: CoroutineScope,
  private val coordinatorProvider: () -> ChaoxingSyncCoordinator?,
  private val hasTodosProvider: () -> Boolean,
  private val isSecondaryActiveProvider: () -> Boolean = { false },
  private val onShowBanner: (String) -> Unit,
) {
  private val coordinator: ChaoxingSyncCoordinator?
    get() = coordinatorProvider()
  val modal = MutableStateFlow(ChaoxingModalState())
  private var refreshJob: Job? = null

  fun closeModal() {
    modal.update { it.copy(isOpen = false) }
  }

  suspend fun restoreAuthOnColdStart() {
    val coord = coordinator ?: return
    val hasChaoxing = runSuspendCatching { coord.hasSavedSession() }.getOrDefault(false)
    if (hasChaoxing) {
      modal.update { it.copy(authenticated = true) }
    }
  }

  fun refreshIfConnected() {
    val coord = coordinator ?: return
    scope.launch {
      if (runSuspendCatching { coord.hasSavedSession() }.getOrDefault(false)) {
        modal.update { it.copy(authenticated = true) }
        runSuspendCatching { coord.refreshAll() }
      }
    }
  }

  fun openHub(openAsModal: Boolean = true) {
    modal.update { it.copy(isOpen = openAsModal, error = null) }
    scope.launch {
      val hasSession = runSuspendCatching { coordinator?.hasSavedSession() ?: false }.getOrDefault(false)
      modal.update { it.copy(authenticated = hasSession) }
      if (hasSession && !hasTodosProvider()) {
        refresh()
      }
    }
  }

  fun dismissHub() {
    modal.update { it.copy(isOpen = false) }
  }

  fun submitPasswordLogin(account: String, password: String) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, error = null) }
      coord.loginAndSync(account, password).fold(
        onSuccess = { bundle ->
          modal.update { it.copy(authenticated = true, loading = false, error = null) }
          onShowBanner("学习通同步完成：${bundle.pendingTodoCount} 项待交 DDL")
        },
        onFailure = { err ->
          val msg = if (err is ChaoxingSecurityChallengeException) {
            "触发安全验证，请点击下方「网页登录」完成认证"
          } else {
            err.message ?: "学习通登录失败"
          }
          modal.update { it.copy(loading = false, error = msg) }
        },
      )
    }
  }

  fun importWebCookies(rawCookieHeader: String) {
    val coord = coordinator ?: return
    scope.launch {
      val shouldOpenModal = !isSecondaryActiveProvider()
      modal.update { it.copy(isOpen = shouldOpenModal, loading = true, error = null) }
      coord.importWebCookiesAndSync(rawCookieHeader).fold(
        onSuccess = { bundle ->
          modal.update { it.copy(authenticated = true, loading = false, error = null) }
          onShowBanner("网页登录成功：${bundle.pendingTodoCount} 项待交 DDL")
        },
        onFailure = { err ->
          modal.update { it.copy(loading = false, error = err.message ?: "导入凭证失败") }
        },
      )
    }
  }

  fun refresh() {
    val coord = coordinator ?: return
    refreshJob?.cancel()
    refreshJob = scope.launch {
      modal.update { it.copy(loading = true, error = null) }
      coord.refreshAll().fold(
        onSuccess = { bundle ->
          modal.update { it.copy(authenticated = true, loading = false, error = null) }
          onShowBanner("已同步 ${bundle.courses.size} 门课程 · ${bundle.pendingTodoCount} 项待交")
        },
        onFailure = { err ->
          val expired = err is ChaoxingSessionExpiredException
          modal.update { cur ->
            cur.copy(
              authenticated = !expired && cur.authenticated,
              loading = false,
              error = err.message ?: "同步失败",
            )
          }
        },
      )
    }
  }

  fun logout() {
    val coord = coordinator ?: return
    refreshJob?.cancel()
    refreshJob = null
    scope.launch {
      coord.logout()
      modal.value = ChaoxingModalState(
        isOpen = !isSecondaryActiveProvider(),
        authenticated = false,
      )
      onShowBanner("已退出超星学习通")
    }
  }
}
