package com.togouni.app.hub

import com.togouni.connector.wxykt.WxyktSessionExpiredException
import com.togouni.connector.wxykt.WxyktSyncCoordinator
import com.togouni.core.model.CampusCodeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Domain delegate owning Campus PayCode / AuthCode overlay state and batch loading.
 * Extracted from [TguHubViewModel] to keep ViewModel well within single-file boundaries.
 */
internal class WxyktPayCodeDelegate(
  private val scope: CoroutineScope,
  private val coordinatorProvider: () -> WxyktSyncCoordinator?,
  private val onSessionExpired: () -> Unit,
  private val onShowBanner: (String) -> Unit,
) {
  val modal = MutableStateFlow(PayCodeModalState())
  private var loadJob: Job? = null

  fun open(initialMode: CampusCodeMode = CampusCodeMode.PAY_CODE) {
    modal.update {
      it.copy(
        isOpen = true,
        mode = initialMode,
        loading = true,
        error = null,
      )
    }
    loadBatch(mode = initialMode, forceRefresh = false)
  }

  fun selectMode(mode: CampusCodeMode) {
    if (modal.value.mode == mode && !modal.value.loading) return
    loadJob?.cancel()
    loadJob = null
    val existing = if (mode == CampusCodeMode.PAY_CODE) modal.value.payBatch else modal.value.authBatch
    val needsFetch = existing == null || existing.activeCodeAt(System.currentTimeMillis(), 0) == null
    modal.update { it.copy(mode = mode, loading = needsFetch, error = null) }
    if (needsFetch) {
      loadBatch(mode = mode, forceRefresh = false)
    }
  }

  fun forceRefresh() {
    loadBatch(mode = modal.value.mode, forceRefresh = true)
  }

  fun dismiss() {
    loadJob?.cancel()
    loadJob = null
    modal.update { it.copy(isOpen = false, loading = false) }
  }

  fun cancelPendingLoad() {
    loadJob?.cancel()
    loadJob = null
  }

  fun clearCachedBatches() {
    modal.update { it.copy(payBatch = null, authBatch = null, loading = false, error = null) }
  }

  private fun loadBatch(mode: CampusCodeMode, forceRefresh: Boolean) {
    loadJob?.cancel()
    loadJob = scope.launch {
      val coord = coordinatorProvider()
      if (coord == null) {
        modal.update { it.copy(loading = false, error = "一卡通服务未初始化") }
        return@launch
      }
      modal.update { it.copy(loading = true, error = null) }
      val res = if (mode == CampusCodeMode.PAY_CODE) {
        coord.loadOrFetchPayCodeBatch(forceRefresh = forceRefresh)
      } else {
        coord.loadOrFetchAuthCodeBatch(forceRefresh = forceRefresh)
      }
      res.fold(
        onSuccess = { batch ->
          modal.update { cur ->
            if (mode == CampusCodeMode.PAY_CODE) {
              cur.copy(payBatch = batch, loading = false, error = null)
            } else {
              cur.copy(authBatch = batch, loading = false, error = null)
            }
          }
          if (forceRefresh) {
            onShowBanner(
              if (mode == CampusCodeMode.PAY_CODE) "已拉取新一批离线付款码" else "已拉取新一批离线身份码",
            )
          }
        },
        onFailure = { err ->
          val expired = err is WxyktSessionExpiredException
          if (expired) onSessionExpired()
          modal.update { cur ->
            cur.copy(
              payBatch = if (expired && mode == CampusCodeMode.PAY_CODE) null else cur.payBatch,
              authBatch = if (expired && mode == CampusCodeMode.AUTH_CODE) null else cur.authBatch,
              loading = false,
              error = err.message,
            )
          }
        },
      )
    }
  }
}
