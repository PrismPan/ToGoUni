package com.togouni.app.hub

import com.togouni.connector.wxykt.WxyktSessionExpiredException
import com.togouni.connector.wxykt.WxyktSyncCoordinator
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.PendingAlipayElectricityBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth

/**
 * Domain delegate owning WXYKT campus card login, wallet refresh, and isolated historical
 * monthly spending queries (keeping [TguHubViewModel] well below the 1,500-line ceiling).
 */
internal class WxyktHubDelegate(
  private val scope: CoroutineScope,
  private val cardModal: MutableStateFlow<CardModalState>,
  private val coordinatorProvider: () -> WxyktSyncCoordinator?,
  private val persistPendingAlipayBridge: suspend (PendingAlipayElectricityBridge?) -> Unit,
  private val onCancelPayCodeAndResetBridge: () -> Unit,
  private val onClearCachedPayCodeBatches: () -> Unit,
  private val onCancelElectricityPicker: () -> Unit,
  private val onShowBanner: (String) -> Unit,
) {
  private val coordinator: WxyktSyncCoordinator?
    get() = coordinatorProvider()

  val monthlyHistory = MutableStateFlow(WxyktMonthlyHistoryState())
  private var refreshJob: Job? = null
  private var historyJob: Job? = null

  fun openCampusCard(asSecondary: Boolean = false) {
    cardModal.update { it.copy(isOpen = !asSecondary, error = null) }
    scope.launch {
      val hasToken = runSuspendCatching { coordinator?.hasToken() ?: false }.getOrDefault(false)
      val hasBiometricPin = if (hasToken) {
        runSuspendCatching { coordinator?.hasBiometricCardPin() ?: false }.getOrDefault(false)
      } else {
        false
      }
      cardModal.update {
        it.copy(
          authenticated = hasToken,
          biometricCardPinEnabled = hasBiometricPin,
        )
      }
      if (hasToken) refreshWxykt()
    }
  }

  fun dismissCampusCard() {
    onCancelElectricityPicker()
    cardModal.update {
      it.copy(
        isOpen = false,
        electricityPicker = ElectricityPickerState(isEditing = false),
        rechargePreparing = false,
        diagRunning = false,
        diagReport = null,
      )
    }
  }

  fun submitLogin(studentId: String, password: String) {
    val coord = coordinator ?: return
    refreshJob?.cancel()
    refreshJob = null
    historyJob?.cancel()
    monthlyHistory.value = WxyktMonthlyHistoryState()
    onCancelPayCodeAndResetBridge()
    scope.launch {
      cardModal.update { it.copy(loading = true, error = null) }
      coord.loginAndSync(studentId, password).fold(
        onSuccess = { bundle ->
          runSuspendCatching { persistPendingAlipayBridge(null) }
          onClearCachedPayCodeBatches()
          cardModal.update {
            it.copy(
              authenticated = true,
              loading = false,
              error = null,
              monthlyStats = bundle.monthlyStats,
              biometricCardPinEnabled = false,
              electricityPayFlow = ElectricityPayFlowState(),
            )
          }
          onShowBanner("一卡通绑定成功，余额 ${bundle.wallet.totalAssets.formatYuan()}")
        },
        onFailure = { err ->
          cardModal.update { it.copy(loading = false, error = err.message ?: "一卡通登录失败") }
        },
      )
    }
  }

  fun refreshWxykt() {
    val coord = coordinator ?: return
    refreshJob?.cancel()
    refreshJob = scope.launch {
      cardModal.update { it.copy(loading = true, error = null) }
      coord.refreshWallet().fold(
        onSuccess = { bundle ->
          cardModal.update {
            it.copy(
              authenticated = true,
              loading = false,
              monthlyStats = bundle.monthlyStats,
            )
          }
        },
        onFailure = { err ->
          val expired = err is WxyktSessionExpiredException
          cardModal.update { cur ->
            cur.copy(
              authenticated = !expired && cur.authenticated,
              loading = false,
              error = err.message ?: "刷新失败",
            )
          }
        },
      )
    }
  }

  /** Queries isolated historical month stats & transactions without modifying `cardModal.monthlyStats`. */
  fun loadMonthlyHistory(yearMonth: YearMonth) {
    val coord = coordinator ?: return
    val ymKey = yearMonth.toString()
    historyJob?.cancel()
    historyJob = scope.launch {
      monthlyHistory.update { it.copy(selectedYearMonth = ymKey, loading = true, errorMessage = null) }
      coord.fetchMonthlyHistory(yearMonth).fold(
        onSuccess = { bundle ->
          monthlyHistory.value = WxyktMonthlyHistoryState(
            selectedYearMonth = bundle.yearMonth,
            loading = false,
            errorMessage = null,
            stats = bundle.stats,
            previousMonthStats = bundle.previousMonthStats,
            transactions = bundle.transactions,
          )
        },
        onFailure = { err ->
          monthlyHistory.update {
            it.copy(
              loading = false,
              errorMessage = err.message ?: "月度账单加载失败",
            )
          }
        },
      )
    }
  }

  fun clearMonthlyHistory() {
    historyJob?.cancel()
    monthlyHistory.value = WxyktMonthlyHistoryState()
  }
}
