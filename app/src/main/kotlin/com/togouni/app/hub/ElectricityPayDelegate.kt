package com.togouni.app.hub

import com.togouni.connector.wxykt.ElectricityLevelDef
import com.togouni.connector.wxykt.ElectricityOption
import com.togouni.connector.wxykt.ElectricityRechargeCheckout
import com.togouni.connector.wxykt.PreparedElectricityCardPay
import com.togouni.connector.wxykt.WxyktClient
import com.togouni.connector.wxykt.WxyktSessionExpiredException
import com.togouni.connector.wxykt.WxyktSyncCoordinator
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.PendingAlipayElectricityBridge
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.WalletSnapshot
import com.togouni.core.model.stripCampusName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.util.Locale

/**
 * Domain delegate owning dorm electricity room picker, Alipay recharge bridge,
 * native CARDTSM pre-warm & commit, biometric PIN pay, and protocol diagnostics.
 * Operates atomically on the shared [cardModal] StateFlow.
 */
internal class ElectricityPayDelegate(
  private val scope: CoroutineScope,
  private val cardModal: MutableStateFlow<CardModalState>,
  private val coordinatorProvider: () -> WxyktSyncCoordinator?,
  private val persistPendingAlipayBridge: suspend (PendingAlipayElectricityBridge?) -> Unit,
  private val savedElectricityProvider: () -> SavedElectricityState?,
  private val walletProvider: () -> WalletSnapshot?,
  private val monthlyStatsProvider: () -> TurnoverStats?,
  private val onShowBanner: (String) -> Unit,
  private val onRefreshWxykt: () -> Unit,
) {
  private val coordinator: WxyktSyncCoordinator?
    get() = coordinatorProvider()
  private var electricityJob: Job? = null
  private var bridgePollJob: Job? = null
  private var prewarmJob: Job? = null
  private var preparedNativePay: PreparedElectricityCardPay? = null

  /** Cancels only the room picker / query job while keeping active Alipay bridge polling intact. */
  fun cancelPickerJob() {
    electricityJob?.cancel()
    electricityJob = null
  }

  /** Cancels all in-flight electricity jobs and clears prewarmed state on account switch. */
  fun resetForAccountSwitch() {
    electricityJob?.cancel()
    electricityJob = null
    bridgePollJob?.cancel()
    bridgePollJob = null
    prewarmJob?.cancel()
    prewarmJob = null
    preparedNativePay = null
  }

  suspend fun restorePendingBridgeIfNeeded(preferencesFlow: Flow<TguAppPreferences>) {
    val savedBridge = runSuspendCatching { preferencesFlow.first().pendingAlipayBridge }.getOrNull() ?: return
    val nowMs = System.currentTimeMillis()
    if (nowMs - savedBridge.createdAtEpochMs in 0L..ALIPAY_BRIDGE_TTL_MS) {
      cardModal.update {
        it.copy(
          isOpen = true,
          electricityPayFlow = ElectricityPayFlowState(
            stage = ElectricityPayStage.WAITING_ALIPAY_RETURN,
            isAlipayBridge = true,
            roomLabel = savedBridge.roomLabel,
            baselineSpendableFen = savedBridge.baselineSpendableFen,
            latestSpendableFen = savedBridge.baselineSpendableFen,
            baselineIncomeFen = savedBridge.baselineIncomeFen,
            statusHint = "已恢复切出支付宝前的电费订单，正在自动检测实充金额…",
          ),
        )
      }
      checkAlipayBridgeArrival(maxAttempts = 3)
    } else {
      runSuspendCatching { persistPendingAlipayBridge(null) }
    }
  }

  fun onForegroundResumed() {
    if (cardModal.value.electricityPayFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN) {
      checkAlipayBridgeArrival(maxAttempts = 3)
    }
  }

  fun startElectricityPicker() {
    val coord = coordinator ?: return
    electricityJob?.cancel()
    electricityJob = scope.launch {
      cardModal.update {
        it.copy(electricityPicker = ElectricityPickerState(isEditing = true, isLoading = true))
      }
      coord.loadElectricityStep(level = 0, isFinalIec = false).fold(
        onSuccess = { step ->
          if (step.levels.isEmpty() && step.options.isEmpty() && step.tipInfo.isNullOrBlank()) {
            coord.queryAndSaveElectricity("我的宿舍", 0, emptyMap()).fold(
              onSuccess = { saved ->
                cardModal.update { it.copy(electricityPicker = ElectricityPickerState(isEditing = false)) }
                onShowBanner("宿舍电费已更新：${saved.summaryValue}")
              },
              onFailure = { err -> handleElectricityFailure(err, keepEditing = true) },
            )
          } else if (step.levels.isNotEmpty() && (step.levels.size > 1 || step.moreImpl)) {
            val firstLevel = step.levels.first()
            val autoCampus = step.options.firstOrNull { it.name.contains("天津工业大学") }
              ?: step.options.singleOrNull()?.takeIf { firstLevel.name.contains("校区") }
            if (autoCampus != null) {
              val selectedVals = mapOf(firstLevel.code to autoCampus.value)
              val selectedLbls = mapOf(firstLevel.code to autoCampus.name)
              coord.loadElectricityStep(
                level = firstLevel.level,
                selectedParams = selectedVals,
                isFinalIec = false,
              ).fold(
                onSuccess = { nextStep ->
                  val resolvedLevels = mergeElectricityLevels(step.levels, nextStep.levels)
                  val nextLevelNum = firstLevel.level + 1
                  cardModal.update {
                    it.copy(
                      electricityPicker = ElectricityPickerState(
                        isEditing = true,
                        isLoading = false,
                        levels = resolvedLevels,
                        hiddenLevels = setOf(firstLevel.level),
                        moreImpl = step.moreImpl || nextStep.moreImpl,
                        optionsByLevel = buildMap {
                          put(firstLevel.level, step.options)
                          if (nextStep.options.isNotEmpty()) put(nextLevelNum, nextStep.options)
                        },
                        selectedValues = selectedVals,
                        selectedLabels = selectedLbls,
                        tipInfo = nextStep.tipInfo,
                      ),
                    )
                  }
                },
                onFailure = { err -> handleElectricityFailure(err, keepEditing = true) },
              )
            } else {
              cardModal.update {
                it.copy(
                  electricityPicker = ElectricityPickerState(
                    isEditing = true,
                    isLoading = false,
                    levels = step.levels,
                    moreImpl = step.moreImpl,
                    optionsByLevel = if (step.options.isNotEmpty()) mapOf(firstLevel.level to step.options) else emptyMap(),
                    tipInfo = step.tipInfo,
                  ),
                )
              }
            }
          } else {
            val firstLevel = step.levels.firstOrNull()?.level ?: 1
            cardModal.update {
              it.copy(
                electricityPicker = ElectricityPickerState(
                  isEditing = true,
                  isLoading = false,
                  levels = step.levels,
                  moreImpl = step.moreImpl,
                  optionsByLevel = if (step.options.isNotEmpty()) mapOf(firstLevel to step.options) else emptyMap(),
                  tipInfo = step.tipInfo,
                ),
              )
            }
          }
        },
        onFailure = { err -> handleElectricityFailure(err, keepEditing = true) },
      )
    }
  }

  private fun mergeElectricityLevels(
    base: List<ElectricityLevelDef>,
    incoming: List<ElectricityLevelDef>,
  ): List<ElectricityLevelDef> {
    if (incoming.isEmpty()) return base
    val byLevel = LinkedHashMap<Int, ElectricityLevelDef>()
    base.forEach { byLevel[it.level] = it }
    incoming.forEach { byLevel[it.level] = it }
    return byLevel.values.sortedBy { it.level }
  }

  fun rewindElectricityLevel(targetLevel: Int) {
    electricityJob?.cancel()
    electricityJob = null
    cardModal.update { cur ->
      val current = cur.electricityPicker
      val keptCodes = current.levels
        .filter { it.level < targetLevel || it.level in current.hiddenLevels }
        .map { it.code }
        .toSet()
      cur.copy(
        electricityPicker = current.copy(
          isLoading = false,
          isFinalQuerying = false,
          selectedValues = current.selectedValues.filterKeys { it in keptCodes },
          selectedLabels = current.selectedLabels.filterKeys { it in keptCodes },
          optionsByLevel = current.optionsByLevel.filterKeys { it <= targetLevel },
          tipInfo = null,
          errorMessage = null,
        ),
      )
    }
  }

  fun cancelElectricityPicker() {
    electricityJob?.cancel()
    electricityJob = null
    cardModal.update { it.copy(electricityPicker = ElectricityPickerState(isEditing = false)) }
  }

  fun selectElectricityOption(levelDef: ElectricityLevelDef, option: ElectricityOption) {
    advanceElectricityLevel(levelDef, option.value, option.name)
  }

  fun submitElectricityManualInput(levelDef: ElectricityLevelDef, rawInput: String) {
    val trimmed = rawInput.trim()
    if (trimmed.isBlank()) return
    advanceElectricityLevel(levelDef, trimmed, trimmed)
  }

  private fun advanceElectricityLevel(levelDef: ElectricityLevelDef, value: String, label: String) {
    val coord = coordinator ?: return
    val previous = cardModal.value.electricityPicker
    val keptCodes = previous.levels
      .filter { it.level < levelDef.level || it.level in previous.hiddenLevels }
      .map { it.code }
      .toSet()
    val updatedValues = LinkedHashMap<String, String>().apply {
      previous.selectedValues.forEach { (k, v) -> if (k in keptCodes) put(k, v) }
      put(levelDef.code, value)
    }
    val updatedLabels = LinkedHashMap<String, String>().apply {
      previous.selectedLabels.forEach { (k, v) -> if (k in keptCodes) put(k, v) }
      put(levelDef.code, label)
    }
    val trimmedOptions = previous.optionsByLevel.filterKeys { it <= levelDef.level }

    val maxLevel = previous.levels.maxOfOrNull { it.level } ?: previous.levels.size
    val isFinal = previous.levels.isNotEmpty() &&
      levelDef.level >= maxLevel &&
      !(previous.moreImpl && levelDef.level == 1)

    cardModal.update {
      it.copy(
        electricityPicker = previous.copy(
          isLoading = true,
          isFinalQuerying = isFinal,
          optionsByLevel = trimmedOptions,
          selectedValues = updatedValues,
          selectedLabels = updatedLabels,
          tipInfo = null,
          errorMessage = null,
        ),
      )
    }

    electricityJob?.cancel()
    electricityJob = scope.launch {
      if (isFinal) {
        val roomLabel = previous.levels
          .filter { it.level !in previous.hiddenLevels }
          .mapNotNull { updatedLabels[it.code]?.let(::stripCampusName)?.takeIf(String::isNotBlank) }
          .joinToString(" ")
          .ifBlank { stripCampusName(label).ifBlank { label } }
        coord.queryAndSaveElectricity(
          roomLabel = roomLabel,
          totalLevels = maxLevel,
          selectedParams = updatedValues,
        ).fold(
          onSuccess = { saved ->
            cardModal.update { it.copy(electricityPicker = ElectricityPickerState(isEditing = false)) }
            onShowBanner("宿舍电费已更新：${saved.summaryValue}")
          },
          onFailure = { err ->
            handleElectricityFailure(err, keepEditing = true, rollbackTo = previous)
          },
        )
      } else {
        coord.loadElectricityStep(
          level = levelDef.level,
          selectedParams = updatedValues,
          isFinalIec = false,
        ).fold(
          onSuccess = { step ->
            val resolvedLevels = mergeElectricityLevels(previous.levels, step.levels)
            val nextLevelNum = levelDef.level + 1
            val nextOptions = if (step.options.isNotEmpty()) {
              trimmedOptions + (nextLevelNum to step.options)
            } else {
              trimmedOptions
            }
            cardModal.update { cur ->
              cur.copy(
                electricityPicker = cur.electricityPicker.copy(
                  isLoading = false,
                  isFinalQuerying = false,
                  levels = resolvedLevels,
                  moreImpl = step.moreImpl || previous.moreImpl,
                  optionsByLevel = nextOptions,
                  tipInfo = step.tipInfo,
                  errorMessage = null,
                ),
              )
            }
          },
          onFailure = { err ->
            handleElectricityFailure(err, keepEditing = true, rollbackTo = previous)
          },
        )
      }
    }
  }

  fun refreshSavedElectricity() {
    val coord = coordinator ?: return
    electricityJob?.cancel()
    electricityJob = scope.launch {
      cardModal.update { cur ->
        cur.copy(
          electricityPicker = cur.electricityPicker.copy(
            isLoading = true,
            isFinalQuerying = true,
            tipInfo = null,
            errorMessage = null,
          ),
        )
      }
      coord.refreshSavedElectricity().fold(
        onSuccess = { saved ->
          cardModal.update { it.copy(electricityPicker = ElectricityPickerState(isEditing = false)) }
          onShowBanner("宿舍电费已刷新：${saved.summaryValue}")
        },
        onFailure = { err -> handleElectricityFailure(err, keepEditing = false) },
      )
    }
  }

  private fun handleElectricityFailure(
    err: Throwable,
    keepEditing: Boolean,
    rollbackTo: ElectricityPickerState? = null,
  ) {
    val expired = err is WxyktSessionExpiredException
    cardModal.update { cur ->
      val base = rollbackTo ?: cur.electricityPicker
      cur.copy(
        authenticated = !expired && cur.authenticated,
        electricityPicker = base.copy(
          isEditing = keepEditing && !expired,
          isLoading = false,
          isFinalQuerying = false,
          errorMessage = err.message ?: "电费查询失败，请尝试官方电费页或微信缴费",
        ),
      )
    }
  }

  suspend fun prepareElectricityRecharge(amountYuan: String): Result<ElectricityRechargeCheckout> {
    val coord = coordinator
      ?: return Result.failure(IllegalStateException("一卡通模块未初始化"))
    if (cardModal.value.rechargePreparing) {
      return Result.failure(IllegalStateException("正在生成电费订单，请稍候…"))
    }
    cardModal.update { it.copy(rechargePreparing = true) }
    return try {
      coord.prepareElectricityRecharge(amountYuan).onFailure { err ->
        if (err is WxyktSessionExpiredException) {
          cardModal.update { it.copy(authenticated = false) }
        }
        onShowBanner(err.message ?: "生成电费订单失败，请稍后重试")
      }
    } finally {
      cardModal.update { it.copy(rechargePreparing = false) }
    }
  }

  fun diagnoseElectricityCardPay() {
    val coord = coordinator ?: return
    if (cardModal.value.diagRunning) return
    scope.launch {
      cardModal.update { it.copy(diagRunning = true, diagReport = null) }
      coord.diagnoseElectricityCardPay().fold(
        onSuccess = { report ->
          cardModal.update { it.copy(diagRunning = false, diagReport = report) }
        },
        onFailure = { err ->
          cardModal.update { it.copy(diagRunning = false) }
          onShowBanner(err.message ?: "卡账户协议诊断失败，请稍后重试")
        },
      )
    }
  }

  fun dismissElectricityDiagReport() {
    cardModal.update { it.copy(diagReport = null) }
  }

  private fun formatFenAsOrderYuan(fen: Long): String =
    if (fen % 100L == 0L) (fen / 100L).toString()
    else String.format(Locale.US, "%.2f", fen / 100.0)

  private fun parseNormalizedElectricityAmount(rawAmount: String): Pair<String, Long>? {
    val normalized = WxyktClient.parseValidatedAmountYuan(rawAmount) ?: return null
    val fen = runCatching {
      BigDecimal(normalized).movePointRight(2).longValueExact()
    }.getOrNull() ?: return null
    if (fen <= 0L) return null
    return normalized to fen
  }

  private fun WalletSnapshot.spendableFen(): Long = totalAssets.fen

  fun startQuickAlipayElectricityBridge(onLaunchAlipay: () -> Boolean) {
    val coord = coordinator ?: return
    val currentFlow = cardModal.value.electricityPayFlow
    if (currentFlow.stage == ElectricityPayStage.PREPARING_BRIDGE ||
      currentFlow.stage == ElectricityPayStage.SUBMITTING_PIN
    ) {
      return
    }
    val saved = savedElectricityProvider()
    if (saved == null) {
      onShowBanner("请先选定宿舍房间后再充值电费")
      return
    }
    bridgePollJob?.cancel()
    prewarmJob?.cancel()
    preparedNativePay = null
    bridgePollJob = scope.launch {
      val fallbackSpendable = walletProvider()?.spendableFen() ?: 0L
      val fallbackIncome = monthlyStatsProvider()?.income?.fen
      cardModal.update {
        it.copy(
          electricityPayFlow = ElectricityPayFlowState(
            stage = ElectricityPayStage.PREPARING_BRIDGE,
            isAlipayBridge = true,
            roomLabel = saved.roomLabel,
            baselineSpendableFen = fallbackSpendable,
            latestSpendableFen = fallbackSpendable,
            baselineIncomeFen = fallbackIncome,
            statusHint = "正在记录当前余额并直达支付宝充值页…",
          ),
        )
      }
      val refreshBundle = coord.refreshWallet().getOrNull()
      val baselineSpendable = refreshBundle?.wallet?.spendableFen() ?: fallbackSpendable
      val baselineIncome = refreshBundle?.monthlyStats?.income?.fen ?: fallbackIncome
      val launched = onLaunchAlipay()
      if (!launched) {
        cardModal.update { it.copy(electricityPayFlow = ElectricityPayFlowState()) }
        onShowBanner("未检测到支付宝客户端，请先安装支付宝或改用校园卡余额直扣")
        return@launch
      }
      runSuspendCatching {
        persistPendingAlipayBridge(
          PendingAlipayElectricityBridge(
            roomLabel = saved.roomLabel,
            baselineSpendableFen = baselineSpendable,
            baselineIncomeFen = baselineIncome,
            createdAtEpochMs = System.currentTimeMillis(),
          ),
        )
      }
      cardModal.update {
        it.copy(
          electricityPayFlow = ElectricityPayFlowState(
            stage = ElectricityPayStage.WAITING_ALIPAY_RETURN,
            isAlipayBridge = true,
            roomLabel = saved.roomLabel,
            baselineSpendableFen = baselineSpendable,
            latestSpendableFen = baselineSpendable,
            baselineIncomeFen = baselineIncome,
            statusHint = "请在支付宝充值页选择金额并付款，切回 ToGoUni 后将自动按实充金额缴电费（原卡余额不动）",
          ),
        )
      }
    }
  }

  fun startDirectCardElectricityPay(amountYuan: String) {
    val currentFlow = cardModal.value.electricityPayFlow
    if (currentFlow.stage == ElectricityPayStage.SUBMITTING_PIN) return
    val saved = savedElectricityProvider()
    if (saved == null) {
      onShowBanner("请先选定宿舍房间后再缴电费")
      return
    }
    val parsed = parseNormalizedElectricityAmount(amountYuan)
    if (parsed == null) {
      onShowBanner("请输入 0.01 ~ 2000 元之间的有效金额")
      return
    }
    val (normalizedAmount, amountFen) = parsed
    bridgePollJob?.cancel()
    prewarmJob?.cancel()
    preparedNativePay = null
    scope.launch { runSuspendCatching { persistPendingAlipayBridge(null) } }
    val currentSpendable = walletProvider()?.spendableFen() ?: 0L
    cardModal.update {
      it.copy(
        electricityPayFlow = ElectricityPayFlowState(
          stage = ElectricityPayStage.READY_FOR_PIN,
          isAlipayBridge = false,
          amountYuan = normalizedAmount,
          amountFen = amountFen,
          roomLabel = saved.roomLabel,
          baselineSpendableFen = currentSpendable,
          latestSpendableFen = currentSpendable,
          isBiometricPromptPending = false,
          statusHint = "将直接从校园卡余额（含过渡余额）支付 ¥$normalizedAmount，请核对金额后确认",
        ),
      )
    }
    prewarmNativeElectricityOrder(normalizedAmount)
  }

  fun checkAlipayBridgeArrival(maxAttempts: Int = 3) {
    val coord = coordinator ?: return
    val flow = cardModal.value.electricityPayFlow
    if (flow.stage != ElectricityPayStage.WAITING_ALIPAY_RETURN &&
      flow.stage != ElectricityPayStage.CHECKING_ARRIVAL
    ) {
      return
    }
    bridgePollJob?.cancel()
    bridgePollJob = scope.launch {
      cardModal.update { cur ->
        cur.copy(
          electricityPayFlow = cur.electricityPayFlow.copy(
            stage = ElectricityPayStage.CHECKING_ARRIVAL,
            statusHint = "正在自动识别支付宝实充金额…",
            errorMessage = null,
          ),
        )
      }
      var latestSpendable = flow.latestSpendableFen
      var lastErr: String? = null
      for (attempt in 1..maxAttempts.coerceAtLeast(1)) {
        val current = cardModal.value.electricityPayFlow
        if (current.stage != ElectricityPayStage.CHECKING_ARRIVAL) return@launch
        val res = coord.refreshWallet()
        if (res.isSuccess) {
          lastErr = null
          val bundle = res.getOrThrow()
          latestSpendable = bundle.wallet.spendableFen()
          val walletDeltaFen = latestSpendable - current.baselineSpendableFen
          val latestIncomeFen = bundle.monthlyStats?.income?.fen
          val incomeDeltaFen = if (current.baselineIncomeFen != null && latestIncomeFen != null) {
            latestIncomeFen - current.baselineIncomeFen
          } else {
            0L
          }
          val detectedDeltaFen = maxOf(walletDeltaFen, incomeDeltaFen)
          val requiredMinFen = if (current.amountFen > 0L) current.amountFen else 1L
          if (detectedDeltaFen >= requiredMinFen) {
            val effectiveFen = if (current.amountFen > 0L) current.amountFen else detectedDeltaFen.coerceAtMost(200_000L)
            val effectiveYuan = formatFenAsOrderYuan(effectiveFen)
            cardModal.update { cur ->
              val biometricEnabled = cur.biometricCardPinEnabled
              cur.copy(
                electricityPayFlow = cur.electricityPayFlow.copy(
                  stage = ElectricityPayStage.READY_FOR_PIN,
                  amountYuan = effectiveYuan,
                  amountFen = effectiveFen,
                  latestSpendableFen = latestSpendable,
                  isBiometricPromptPending = false,
                  statusHint = if (biometricEnabled) {
                    "已识别支付宝实充 ¥$effectiveYuan，核对金额后可点击生物识别或输入 6 位密码确认扣款（原卡余额不动）"
                  } else {
                    "已识别支付宝实充 ¥$effectiveYuan，核对金额后输入 6 位校园卡密码并点击确认扣款（原卡余额不动）"
                  },
                  errorMessage = null,
                ),
              )
            }
            prewarmNativeElectricityOrder(effectiveYuan)
            return@launch
          }
        } else {
          lastErr = res.exceptionOrNull()?.message
        }
        if (attempt < maxAttempts) {
          cardModal.update { cur ->
            cur.copy(
              electricityPayFlow = cur.electricityPayFlow.copy(
                stage = ElectricityPayStage.CHECKING_ARRIVAL,
                latestSpendableFen = latestSpendable,
                statusHint = "正在检测支付宝到账（第 $attempt/$maxAttempts 次）…",
              ),
            )
          }
          delay(1_200L)
        }
      }
      cardModal.update { cur ->
        val latestState = cur.electricityPayFlow
        if (latestState.stage == ElectricityPayStage.CHECKING_ARRIVAL) {
          cur.copy(
            electricityPayFlow = latestState.copy(
              stage = ElectricityPayStage.WAITING_ALIPAY_RETURN,
              latestSpendableFen = latestSpendable,
              statusHint = "暂未检测到新增余额到账；如刚完成支付宝付款请点「再次检测余额」",
              errorMessage = lastErr,
            ),
          )
        } else {
          cur
        }
      }
    }
  }

  fun updateReadyElectricityPayAmount(newAmountYuan: String) {
    val flow = cardModal.value.electricityPayFlow
    if (flow.stage != ElectricityPayStage.READY_FOR_PIN) return
    val parsed = parseNormalizedElectricityAmount(newAmountYuan) ?: run {
      cardModal.update { cur ->
        cur.copy(
          electricityPayFlow = cur.electricityPayFlow.copy(
            errorMessage = "请输入 0.01 ~ 2000 元之间的有效金额",
          ),
        )
      }
      return
    }
    val (normalized, fen) = parsed
    prewarmJob?.cancel()
    preparedNativePay = null
    cardModal.update { cur ->
      cur.copy(
        electricityPayFlow = cur.electricityPayFlow.copy(
          amountYuan = normalized,
          amountFen = fen,
          isOrderPrewarmed = false,
          isPrewarming = false,
          errorMessage = null,
          statusHint = "已将本次电费扣款金额调整为 ¥$normalized",
        ),
      )
    }
    prewarmNativeElectricityOrder(normalized)
  }

  private fun prewarmNativeElectricityOrder(amountYuan: String) {
    val coord = coordinator ?: return
    prewarmJob?.cancel()
    preparedNativePay = null
    cardModal.update { cur ->
      cur.copy(
        electricityPayFlow = cur.electricityPayFlow.copy(
          isPrewarming = true,
          isOrderPrewarmed = false,
        ),
      )
    }
    prewarmJob = scope.launch {
      val res = coord.prepareNativeElectricityCardPay(amountYuan)
      val curFlow = cardModal.value.electricityPayFlow
      if (curFlow.amountYuan != amountYuan ||
        (curFlow.stage != ElectricityPayStage.READY_FOR_PIN && curFlow.stage != ElectricityPayStage.SUBMITTING_PIN)
      ) {
        return@launch
      }
      res.fold(
        onSuccess = { prepared ->
          preparedNativePay = prepared
          cardModal.update { cur ->
            cur.copy(
              electricityPayFlow = cur.electricityPayFlow.copy(
                isPrewarming = false,
                isOrderPrewarmed = true,
              ),
            )
          }
        },
        onFailure = {
          preparedNativePay = null
          cardModal.update { cur ->
            cur.copy(
              electricityPayFlow = cur.electricityPayFlow.copy(
                isPrewarming = false,
                isOrderPrewarmed = false,
              ),
            )
          }
        },
      )
    }
  }

  fun consumeBiometricPromptPending() {
    cardModal.update { cur ->
      if (cur.electricityPayFlow.isBiometricPromptPending) {
        cur.copy(electricityPayFlow = cur.electricityPayFlow.copy(isBiometricPromptPending = false))
      } else {
        cur
      }
    }
  }

  fun reportBiometricElectricityPayError(message: String) {
    cardModal.update { cur ->
      if (cur.electricityPayFlow.stage == ElectricityPayStage.READY_FOR_PIN) {
        cur.copy(
          electricityPayFlow = cur.electricityPayFlow.copy(
            errorMessage = message.ifBlank { "生物识别验证失败，请改用密码" },
          ),
        )
      } else {
        cur
      }
    }
  }

  fun submitBiometricElectricityPay() {
    val coord = coordinator ?: return
    if (cardModal.value.electricityPayFlow.stage != ElectricityPayStage.READY_FOR_PIN) return
    scope.launch {
      val storedPin = runSuspendCatching { coord.loadBiometricCardPin() }.getOrNull()
      if (storedPin.isNullOrBlank()) {
        cardModal.update { cur ->
          cur.copy(
            biometricCardPinEnabled = false,
            electricityPayFlow = cur.electricityPayFlow.copy(
              isBiometricPromptPending = false,
              errorMessage = "未读取到已加密的校园卡密码，请手动输入 6 位密码",
            ),
          )
        }
        return@launch
      }
      submitNativeElectricityPin(cardPin = storedPin, enableBiometricOnSuccess = false)
    }
  }

  fun disableBiometricCardPin() {
    val coord = coordinator ?: return
    scope.launch {
      runSuspendCatching { coord.clearBiometricCardPin() }
      cardModal.update { cur ->
        cur.copy(
          biometricCardPinEnabled = false,
          electricityPayFlow = cur.electricityPayFlow.copy(
            isBiometricPromptPending = false,
            lastSuccessTitle = "已关闭指纹/面容快捷支付",
            lastSuccessDetail = "本地加密密码已安全清除",
            lastSuccessAtMs = System.currentTimeMillis(),
          ),
        )
      }
      onShowBanner("已关闭指纹/面容快捷支付并清除已加密密码")
    }
  }

  fun submitNativeElectricityPin(
    cardPin: String,
    enableBiometricOnSuccess: Boolean = false,
  ) {
    val coord = coordinator ?: return
    val flow = cardModal.value.electricityPayFlow
    if (flow.stage != ElectricityPayStage.READY_FOR_PIN) return
    val cleanPin = cardPin.trim()
    if (cleanPin.length != 6 || !cleanPin.all(Char::isDigit)) {
      cardModal.update { cur ->
        cur.copy(
          electricityPayFlow = cur.electricityPayFlow.copy(
            errorMessage = "请输入 6 位数字校园卡密码",
          ),
        )
      }
      return
    }
    cardModal.update { cur ->
      cur.copy(
        electricityPayFlow = cur.electricityPayFlow.copy(
          stage = ElectricityPayStage.SUBMITTING_PIN,
          isBiometricPromptPending = false,
          statusHint = "正在安全加密扣款…",
          errorMessage = null,
        ),
      )
    }
    scope.launch {
      prewarmJob?.let { job ->
        if (job.isActive) runSuspendCatching { job.join() }
      }
      val cachedPrepared = preparedNativePay
        ?.takeIf { it.amountYuan == flow.amountYuan && System.currentTimeMillis() - it.preparedAtMs < 240_000L }
      preparedNativePay = null

      val payResult = if (cachedPrepared != null) {
        coord.commitPreparedElectricityCardPay(prepared = cachedPrepared, cardPin = cleanPin)
      } else {
        coord.payElectricityByCardAccount(amountYuan = flow.amountYuan, cardPin = cleanPin)
      }

      payResult.fold(
        onSuccess = { res ->
          var biometricSavedNote = ""
          if (enableBiometricOnSuccess) {
            runSuspendCatching { coord.saveBiometricCardPin(cleanPin) }.onSuccess {
              cardModal.update { it.copy(biometricCardPinEnabled = true) }
              biometricSavedNote = " · 已开启指纹快捷支付"
            }
          }
          val successTitle = if (res.isAsyncPending) {
            "电费已提交入账 · ¥${res.amountYuan}"
          } else {
            "电费充值成功 · ¥${res.amountYuan}"
          }
          val successDetail = buildString {
            if (flow.isAlipayBridge) {
              append("原校园卡余额未动 · 电量与余额已自动同步")
            } else {
              append("已从校园卡扣款 · 电量与余额已自动同步")
            }
            append(biometricSavedNote)
          }
          runSuspendCatching { persistPendingAlipayBridge(null) }
          cardModal.update { cur ->
            cur.copy(
              electricityPayFlow = ElectricityPayFlowState(
                lastSuccessTitle = successTitle,
                lastSuccessDetail = successDetail,
                lastSuccessAtMs = System.currentTimeMillis(),
              ),
            )
          }
          onShowBanner("$successTitle（$successDetail）")
          refreshSavedElectricity()
          onRefreshWxykt()
          if (res.isAsyncPending) {
            scope.launch {
              delay(3_000L)
              refreshSavedElectricity()
              onRefreshWxykt()
            }
          }
        },
        onFailure = { err ->
          val curStage = cardModal.value.electricityPayFlow.stage
          if (curStage == ElectricityPayStage.SUBMITTING_PIN) {
            cardModal.update { cur ->
              cur.copy(
                electricityPayFlow = cur.electricityPayFlow.copy(
                  stage = ElectricityPayStage.READY_FOR_PIN,
                  isOrderPrewarmed = false,
                  errorMessage = err.message ?: "卡账户扣款失败，请核对密码后重试或改用官方收银台",
                ),
              )
            }
            if (cachedPrepared != null) {
              prewarmJob = scope.launch {
                coord.refreshPreparedElectricityKeyboard(cachedPrepared).onSuccess { refreshed ->
                  val latest = cardModal.value.electricityPayFlow
                  if (latest.stage == ElectricityPayStage.READY_FOR_PIN && latest.amountYuan == refreshed.amountYuan) {
                    preparedNativePay = refreshed
                    cardModal.update { cur ->
                      cur.copy(
                        electricityPayFlow = cur.electricityPayFlow.copy(
                          isOrderPrewarmed = true,
                          isPrewarming = false,
                        ),
                      )
                    }
                  }
                }
              }
            }
          }
        },
      )
    }
  }

  fun cancelElectricityPayFlow() {
    if (cardModal.value.electricityPayFlow.stage == ElectricityPayStage.SUBMITTING_PIN) return
    bridgePollJob?.cancel()
    bridgePollJob = null
    prewarmJob?.cancel()
    prewarmJob = null
    preparedNativePay = null
    scope.launch { runSuspendCatching { persistPendingAlipayBridge(null) } }
    cardModal.update { it.copy(electricityPayFlow = ElectricityPayFlowState()) }
  }

  companion object {
    private const val ALIPAY_BRIDGE_TTL_MS = 20L * 60_000L
  }
}
