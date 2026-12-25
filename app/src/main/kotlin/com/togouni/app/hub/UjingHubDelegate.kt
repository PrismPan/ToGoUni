package com.togouni.app.hub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.togouni.app.ujing.UjingHubState
import com.togouni.connector.ujing.UjingAlipayBridge
import com.togouni.connector.ujing.UjingBleController
import com.togouni.connector.ujing.UjingBleResult
import com.togouni.connector.ujing.UjingQrResolutionResult
import com.togouni.connector.ujing.UjingRechargeItem
import com.togouni.connector.ujing.UjingRiskControlException
import com.togouni.connector.ujing.UjingSessionExpiredException
import com.togouni.connector.ujing.UjingSyncCoordinator
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerModel
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingDryerSubDevice
import com.togouni.core.model.UjingServiceCategory
import com.togouni.core.model.UjingShowerStore
import com.togouni.core.model.UjingStoreDeviceSlot
import com.togouni.core.model.UjingStoreSummary
import com.togouni.core.model.UjingWashMode
import com.togouni.core.model.UjingWaterFixCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Domain delegate owning Ujing 4-appliance hub state, category loading, radar search,
 * QR routing, Alipay/ticket payment, BLE control, recharge, and saved device management.
 */
internal class UjingHubDelegate(
  private val scope: CoroutineScope,
  private val coordinatorProvider: () -> UjingSyncCoordinator?,
  private val bleControllerProvider: () -> UjingBleController?,
  private val hasBalanceProvider: () -> Boolean,
  private val persistedTabProvider: () -> UjingHubTab = { UjingHubTab.WASHER },
  private val isSecondaryActiveProvider: () -> Boolean = { false },
  private val onEnsureSecondaryHost: () -> Unit = {},
  private val onPersistTab: (UjingHubTab) -> Unit = {},
  private val onStatsTabOpened: () -> Unit = {},
  private val onShowBanner: (String) -> Unit,
) {
  private val coordinator: UjingSyncCoordinator?
    get() = coordinatorProvider()
  private val bleController: UjingBleController?
    get() = bleControllerProvider()
  val modal = MutableStateFlow(UjingHubState())
  private var storesJob: Job? = null
  private var categoryJob: Job? = null

  suspend fun restoreAuthOnColdStart() {
    val coord = coordinator ?: return
    val hasUjing = runSuspendCatching { coord.isLoggedIn() }.getOrDefault(false)
    if (hasUjing) {
      val masked = runSuspendCatching { coord.getMaskedPhone().orEmpty() }.getOrDefault("")
      modal.update { it.copy(isAuthenticated = true, maskedPhone = masked) }
    }
  }

  fun refreshIfConnected() {
    val coord = coordinator ?: return
    scope.launch {
      if (runSuspendCatching { coord.isLoggedIn() }.getOrDefault(false)) {
        val masked = runSuspendCatching { coord.getMaskedPhone().orEmpty() }.getOrDefault("")
        modal.update { it.copy(isAuthenticated = true, maskedPhone = masked) }
        launch { runSuspendCatching { coord.refreshBalance() } }
        launch {
          val (storeId, storeName) = runSuspendCatching { coord.getPreferredStore() }.getOrDefault("" to "")
          if (storeId.isNotBlank()) {
            val slots = runSuspendCatching { coord.fetchStoreDevices(storeId).getOrDefault(emptyList()) }
              .getOrDefault(emptyList())
            if (slots.isNotEmpty()) {
              modal.update { cur ->
                cur.copy(
                  selectedStoreId = cur.selectedStoreId.ifBlank { storeId },
                  selectedStoreName = cur.selectedStoreName.ifBlank { storeName },
                  storeDevices = slots,
                )
              }
            }
          }
        }
      }
    }
  }

  fun clearPendingOrder(category: UjingServiceCategory) {
    when (category) {
      UjingServiceCategory.WASHER -> {
        val unpaid = modal.value.unpaidWasherOrder
        val coord = coordinator
        if (unpaid != null && coord != null) {
          scope.launch {
            modal.update { it.copy(loading = true, errorMessage = null) }
            coord.cancelWasherOrder(unpaid.orderId).fold(
              onSuccess = {
                modal.update {
                  it.copy(
                    loading = false,
                    pendingOrderId = null,
                    unpaidWasherOrder = null,
                    bleProgressMessage = null,
                    errorMessage = null,
                  )
                }
                onShowBanner("已取消未支付洗衣订单，机器已释放")
              },
              onFailure = { err ->
                modal.update {
                  it.copy(
                    loading = false,
                    pendingOrderId = null,
                    unpaidWasherOrder = null,
                    bleProgressMessage = null,
                    errorMessage = null,
                  )
                }
                onShowBanner("已清除未支付订单（${err.message ?: "若已超时，U 净会自动取消"}）")
              },
            )
          }
        } else {
          modal.update {
            it.copy(
              pendingOrderId = null,
              unpaidWasherOrder = null,
              bleProgressMessage = null,
              errorMessage = null,
            )
          }
          onShowBanner("已放弃待启动洗衣订单，可重新选择模式下单")
        }
      }
      UjingServiceCategory.DRYER -> {
        modal.update { it.copy(pendingDryerOrderId = null, bleProgressMessage = null, errorMessage = null) }
        onShowBanner("已放弃待启动吹风订单，可重新选择档位下单")
      }
      else -> Unit
    }
  }

  fun openHub(initialCategory: UjingServiceCategory? = null) {
    val tab = initialCategory?.takeIf { it != UjingServiceCategory.UNKNOWN }?.let(UjingHubTab::fromServiceCategory)
      ?: persistedTabProvider()
    val cat = tab.serviceCategory ?: UjingServiceCategory.WASHER
    modal.update {
      it.copy(
        activeCategory = cat,
        activeTab = tab,
        errorMessage = null,
        bleProgressMessage = null,
      )
    }
    scope.launch {
      val loggedIn = runSuspendCatching { coordinator?.isLoggedIn() ?: false }.getOrDefault(false)
      val phone = runSuspendCatching { coordinator?.getMaskedPhone().orEmpty() }.getOrDefault("")
      modal.update { it.copy(isAuthenticated = loggedIn, maskedPhone = phone) }
      if (loggedIn) {
        if (tab == UjingHubTab.STATS) {
          onStatsTabOpened()
        } else {
          refreshActiveCategory(cat)
        }
      }
    }
  }

  fun clearTransientState() {
    modal.update {
      it.copy(
        bleProgressMessage = null,
        manualQrRequestedNonce = 0,
      )
    }
  }

  fun selectTab(tab: UjingHubTab) {
    categoryJob?.cancel()
    categoryJob = null
    onPersistTab(tab)
    val cat = tab.serviceCategory
    modal.update { cur ->
      cur.copy(
        activeTab = tab,
        activeCategory = cat ?: cur.activeCategory,
        errorMessage = null,
        bleProgressMessage = null,
      )
    }
    if (modal.value.isAuthenticated) {
      if (tab == UjingHubTab.STATS) {
        onStatsTabOpened()
      } else if (cat != null) {
        categoryJob = scope.launch { refreshActiveCategory(cat) }
      }
    }
  }

  fun selectCategory(category: UjingServiceCategory) {
    if (category == UjingServiceCategory.UNKNOWN) return
    selectTab(UjingHubTab.fromServiceCategory(category))
  }

  fun refreshCurrentTab() {
    if (!modal.value.isAuthenticated) return
    if (modal.value.activeTab == UjingHubTab.STATS) {
      onStatsTabOpened()
      return
    }
    categoryJob?.cancel()
    categoryJob = scope.launch {
      refreshActiveCategory(modal.value.activeCategory)
    }
  }

  private suspend fun refreshActiveCategory(category: UjingServiceCategory) {
    val coord = coordinator ?: return
    modal.update { it.copy(loading = true, errorMessage = null) }
    when (category) {
      UjingServiceCategory.WASHER -> {
        val (savedId, savedName) = coord.getPreferredStore()
        val (cachedStores, _) = coord.getCachedNearStores()
        val existingStores = modal.value.nearStores.ifEmpty { cachedStores }
        val prefStoreId = modal.value.selectedStoreId.ifBlank { savedId }
        val prefStoreName = modal.value.selectedStoreName.ifBlank { savedName }

        if (existingStores.isNotEmpty() && modal.value.nearStores.isEmpty()) {
          modal.update { it.copy(nearStores = existingStores) }
        }

        if (prefStoreId.isNotBlank()) {
          val devicesRes = coroutineScope {
            val balTask = async { runSuspendCatching { coord.refreshBalance() } }
            val devTask = async { coord.fetchStoreDevices(prefStoreId) }
            balTask.await()
            devTask.await()
          }
          val matchedStore = existingStores.firstOrNull { it.storeId == prefStoreId }
          val targetName = matchedStore?.storeName?.takeIf { it.isNotBlank() }
            ?: prefStoreName.ifBlank { matchedStore?.storeName.orEmpty() }
          devicesRes.fold(
            onSuccess = { fetchedDevices ->
              val devices = fetchedDevices.ifEmpty { buildSummarySlotsFromStore(prefStoreId, matchedStore) }
              modal.update {
                it.copy(
                  loading = false,
                  selectedStoreId = prefStoreId,
                  selectedStoreName = targetName,
                  storeDevices = devices,
                )
              }
            },
            onFailure = { err ->
              val fallbackSlots = buildSummarySlotsFromStore(prefStoreId, matchedStore)
              if (err !is UjingSessionExpiredException && fallbackSlots.isNotEmpty()) {
                modal.update {
                  it.copy(
                    loading = false,
                    selectedStoreId = prefStoreId,
                    selectedStoreName = targetName,
                    storeDevices = fallbackSlots,
                  )
                }
              } else {
                handleFailure(err)
              }
            },
          )
        } else if (existingStores.isNotEmpty()) {
          val firstStore = existingStores.first()
          val devicesRes = coroutineScope {
            val balTask = async { runSuspendCatching { coord.refreshBalance() } }
            val devTask = async { coord.fetchStoreDevices(firstStore.storeId) }
            balTask.await()
            devTask.await()
          }
          val devices = devicesRes.getOrDefault(emptyList()).ifEmpty {
            buildSummarySlotsFromStore(firstStore.storeId, firstStore)
          }
          modal.update {
            it.copy(
              loading = false,
              nearStores = existingStores,
              selectedStoreId = firstStore.storeId,
              selectedStoreName = firstStore.storeName,
              storeDevices = devices,
            )
          }
        } else {
          val quickRes = coroutineScope {
            val balTask = async { runSuspendCatching { coord.refreshBalance() } }
            val storeTask = async { coord.fetchQuickNearbyStores() }
            balTask.await()
            storeTask.await()
          }
          quickRes.fold(
            onSuccess = { stores ->
              val picked = stores.firstOrNull()
              val targetId = picked?.storeId.orEmpty()
              val targetName = picked?.storeName.orEmpty()
              val fetchedDevices = if (targetId.isNotBlank()) {
                coord.fetchStoreDevices(targetId).getOrDefault(emptyList())
              } else {
                emptyList()
              }
              val devices = fetchedDevices.ifEmpty { buildSummarySlotsFromStore(targetId, picked) }
              modal.update {
                it.copy(
                  loading = false,
                  nearStores = stores,
                  selectedStoreId = targetId,
                  selectedStoreName = targetName,
                  storeDevices = devices,
                )
              }
            },
            onFailure = { handleFailure(it) },
          )
        }
      }
      UjingServiceCategory.WATER -> {
        runSuspendCatching { coord.refreshBalance() }
        val fixCode = coord.getWaterFixCode().getOrNull()
        val orders = coord.fetchWaterOrders().getOrDefault(emptyList())
        modal.update {
          it.copy(
            loading = false,
            waterFixCode = fixCode,
            waterOrders = orders,
          )
        }
      }
      UjingServiceCategory.SHOWER -> {
        runSuspendCatching { coord.refreshBalance() }
        val storesRes = coord.fetchShowerStores()
        val status = coord.fetchShowerUserStatus().getOrNull()
        val code8 = coord.getShowerCode().getOrNull().orEmpty()
        val savedShowerStoreId = coord.getPreferredShowerStoreId()
        storesRes.fold(
          onSuccess = { (latestId, stores) ->
            val pickedId = modal.value.selectedShowerStoreId
              .ifBlank { savedShowerStoreId }
              .ifBlank { latestId }
              .ifBlank { stores.firstOrNull()?.storeId.orEmpty() }
            val chosenStore = stores.firstOrNull { it.storeId == pickedId }
            val realtime = if (pickedId.isNotBlank()) {
              coord.fetchShowerRealtime(pickedId).getOrNull()?.let { rt ->
                rt.copy(storeName = rt.storeName.ifBlank { chosenStore?.storeName.orEmpty() })
              } ?: chosenStore
            } else {
              chosenStore
            }
            modal.update {
              it.copy(
                loading = false,
                showerStores = stores,
                selectedShowerStoreId = pickedId,
                showerRealtime = realtime,
                showerStatus = status,
                showerCode8 = code8.ifBlank { status?.activeCode8.orEmpty() },
              )
            }
          },
          onFailure = { handleFailure(it) },
        )
      }
      UjingServiceCategory.DRYER, UjingServiceCategory.UNKNOWN -> {
        runSuspendCatching { coord.refreshBalance() }
        modal.update { it.copy(loading = false) }
      }
    }
    refreshCategoryOrders(category)
  }

  private fun buildSummarySlotsFromStore(
    storeId: String,
    store: UjingStoreSummary?,
  ): List<UjingStoreDeviceSlot> =
    store?.deviceTags.orEmpty().mapIndexed { idx, tag ->
      UjingStoreDeviceSlot(
        deviceId = "summary_${storeId}_${tag.deviceTypeId}_$idx",
        deviceNo = "${tag.idleCount}/${tag.totalCount}",
        deviceName = tag.deviceTypeName,
        deviceTypeId = tag.deviceTypeId,
        deviceTypeName = tag.deviceTypeName,
        isIdle = tag.idleCount > 0,
        isOnline = tag.totalCount > 0,
        remainMinutes = tag.waitMinutes,
        idleCount = tag.idleCount,
        totalCount = tag.totalCount,
      )
    }

  fun ensureCampusRadarLoaded(force: Boolean = false) {
    val coord = coordinator ?: return
    storesJob?.cancel()
    storesJob = scope.launch {
      val (cached, cachedAtMs) = coord.getCachedNearStores()
      if (cached.isNotEmpty() && modal.value.nearStores.size < cached.size) {
        modal.update { it.copy(nearStores = cached) }
      }
      val cacheFresh = cached.isNotEmpty() &&
        cachedAtMs > 0L &&
        (System.currentTimeMillis() - cachedAtMs) < STORE_CACHE_TTL_MS
      if (!force && cacheFresh) return@launch

      modal.update { it.copy(storesLoading = true, errorMessage = null) }
      coord.fetchNearStores(keyword = "").fold(
        onSuccess = { stores ->
          modal.update { cur ->
            cur.copy(
              storesLoading = false,
              nearStores = stores.ifEmpty { cur.nearStores },
            )
          }
        },
        onFailure = { err ->
          modal.update { it.copy(storesLoading = false) }
          if (err is UjingSessionExpiredException || modal.value.nearStores.isEmpty()) {
            handleFailure(err)
          }
        },
      )
    }
  }

  fun refreshCategoryOrders(category: UjingServiceCategory) {
    val coord = coordinator ?: return
    val normalizedCat = if (category == UjingServiceCategory.UNKNOWN) UjingServiceCategory.DRYER else category
    scope.launch {
      modal.update { it.copy(ordersLoadingCategory = normalizedCat) }
      coord.fetchRecentOrders(normalizedCat).fold(
        onSuccess = { records ->
          modal.update { cur ->
            cur.copy(
              recentOrdersByCategory = cur.recentOrdersByCategory + (normalizedCat to records),
              ordersLoadingCategory = if (cur.ordersLoadingCategory == normalizedCat) null else cur.ordersLoadingCategory,
            )
          }
        },
        onFailure = {
          modal.update { cur ->
            cur.copy(
              ordersLoadingCategory = if (cur.ordersLoadingCategory == normalizedCat) null else cur.ordersLoadingCategory,
            )
          }
        },
      )
    }
  }

  fun reconnectSavedWasher(device: UjingDevice) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update {
        it.copy(
          activeCategory = UjingServiceCategory.WASHER,
          loading = true,
          errorMessage = null,
          bleProgressMessage = null,
        )
      }
      coord.reconnectSavedWasher(device).fold(
        onSuccess = { (refreshed, initialModes) ->
          val modes = initialModes.ifEmpty { coord.fetchWashModes(refreshed.deviceId).getOrDefault(emptyList()) }
          modal.update {
            it.copy(
              loading = false,
              activeCategory = UjingServiceCategory.WASHER,
              scannedWasher = refreshed,
              washModes = modes,
              pendingOrderId = null,
              unpaidWasherOrder = it.unpaidWasherOrder?.takeIf { u -> u.deviceId == refreshed.deviceId },
              errorMessage = if (!refreshed.createOrderEnabled) {
                refreshed.statusText.ifBlank { "该洗衣机当前正在被使用或离线，请现场确认" }
              } else {
                null
              },
            )
          }
          onShowBanner(
            if (refreshed.createOrderEnabled) {
              "已连接：${refreshed.label}"
            } else {
              "${refreshed.label}：${refreshed.statusText.ifBlank { "当前不可下单" }}"
            },
          )
        },
        onFailure = { err ->
          if (err is UjingSessionExpiredException) {
            handleFailure(err)
          } else {
            modal.update {
              it.copy(
                loading = false,
                activeCategory = UjingServiceCategory.WASHER,
                errorMessage = err.message ?: "该设备当前不可用（可能正在运行或已更换二维码），建议现场重新扫码",
              )
            }
          }
        },
      )
    }
  }

  fun sendCaptcha(mobile: String) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.sendCaptcha(mobile).fold(
        onSuccess = {
          modal.update { it.copy(loading = false) }
          onShowBanner("短信验证码已发送")
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun login(mobile: String, captcha: String) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.login(mobile, captcha).fold(
        onSuccess = { res ->
          modal.update {
            it.copy(
              isAuthenticated = true,
              maskedPhone = res.maskedPhone,
              loading = false,
              errorMessage = null,
            )
          }
          onShowBanner("U 净登录成功")
          refreshActiveCategory(modal.value.activeCategory)
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun logout() {
    val coord = coordinator ?: return
    categoryJob?.cancel()
    categoryJob = null
    storesJob?.cancel()
    storesJob = null
    scope.launch {
      coord.logout()
      modal.value = UjingHubState(
        isAuthenticated = false,
      )
      onShowBanner("已退出 U 净账号")
    }
  }

  fun searchStores(keyword: String) {
    val coord = coordinator ?: return
    val trimmed = keyword.trim()
    if (trimmed.isBlank()) {
      ensureCampusRadarLoaded(force = true)
      return
    }
    storesJob?.cancel()
    storesJob = scope.launch {
      modal.update { it.copy(storesLoading = true, errorMessage = null) }
      coord.fetchNearStores(keyword = trimmed).fold(
        onSuccess = { stores ->
          var mergedStores: List<UjingStoreSummary> = emptyList()
          var grew = false
          modal.update { cur ->
            val byId = LinkedHashMap<String, UjingStoreSummary>()
            cur.nearStores.forEach { byId[it.storeId] = it }
            val beforeSize = byId.size
            stores.forEach { incoming ->
              val existing = byId[incoming.storeId]
              byId[incoming.storeId] = if (existing == null) {
                incoming
              } else {
                incoming.copy(
                  storeName = incoming.storeName.ifBlank { existing.storeName },
                  distanceMeters = if (incoming.distanceMeters > 0) incoming.distanceMeters else existing.distanceMeters,
                  subjectId = if (incoming.subjectId > 0) incoming.subjectId else existing.subjectId,
                  subjectName = incoming.subjectName.ifBlank { existing.subjectName },
                  deviceTags = incoming.deviceTags.ifEmpty { existing.deviceTags },
                )
              }
            }
            mergedStores = byId.values.sortedWith(
              compareBy<UjingStoreSummary>({ if (it.distanceMeters > 0) it.distanceMeters else Int.MAX_VALUE }, { it.storeName }),
            )
            grew = mergedStores.size > beforeSize
            cur.copy(storesLoading = false, nearStores = mergedStores)
          }
          if (grew && mergedStores.isNotEmpty()) {
            coord.cacheMergedNearStores(mergedStores)
          }
        },
        onFailure = { err ->
          modal.update { it.copy(storesLoading = false) }
          handleFailure(err)
        },
      )
    }
  }

  fun selectWasherStore(store: UjingStoreSummary) {
    val coord = coordinator ?: return
    val immediateSlots = buildSummarySlotsFromStore(store.storeId, store)
    scope.launch {
      modal.update {
        it.copy(
          loading = true,
          selectedStoreId = store.storeId,
          selectedStoreName = store.storeName,
          storeDevices = immediateSlots,
          errorMessage = null,
        )
      }
      coord.savePreferredStore(store.storeId, store.storeName)
      coord.fetchStoreDevices(store.storeId).fold(
        onSuccess = { slots ->
          modal.update { it.copy(loading = false, storeDevices = slots.ifEmpty { immediateSlots }) }
        },
        onFailure = { err ->
          if (immediateSlots.isNotEmpty()) {
            modal.update { it.copy(loading = false) }
          } else {
            handleFailure(err)
          }
        },
      )
    }
  }

  fun handleScannedQr(rawQr: String) {
    val coord = coordinator ?: return
    val trimmed = rawQr.trim()
    if (trimmed.isBlank()) return
    val isHostActive = isSecondaryActiveProvider()
    val preferredCategory = if (isHostActive) {
      modal.value.activeCategory.takeIf { it != UjingServiceCategory.UNKNOWN }
    } else {
      null
    }
    val initialDetected = coord.classifyQrCode(trimmed)
    val initialTab = when {
      initialDetected != UjingServiceCategory.UNKNOWN -> initialDetected
      preferredCategory != null -> preferredCategory
      else -> modal.value.activeCategory
    }
    scope.launch {
      val loggedIn = runSuspendCatching { coord.isLoggedIn() }.getOrDefault(false)
      if (!loggedIn) {
        modal.update {
          it.copy(
            isAuthenticated = false,
            errorMessage = "请先登录 U 净账号后再扫码启动设备",
          )
        }
        onEnsureSecondaryHost()
        return@launch
      }
      val masked = modal.value.maskedPhone.ifBlank {
        runSuspendCatching { coord.getMaskedPhone().orEmpty() }.getOrDefault("")
      }
      modal.update {
        it.copy(
          isAuthenticated = true,
          maskedPhone = masked,
          activeCategory = initialTab,
          activeTab = UjingHubTab.fromServiceCategory(initialTab),
          loading = true,
          errorMessage = null,
        )
      }
      onEnsureSecondaryHost()
      if (!hasBalanceProvider()) {
        launch { runSuspendCatching { coord.refreshBalance() } }
      }
      when (val resolved = coord.resolveScannedQr(trimmed, preferredCategory)) {
        is UjingQrResolutionResult.Water -> {
          onPersistTab(UjingHubTab.WATER)
          modal.update {
            it.copy(
              loading = false,
              activeCategory = UjingServiceCategory.WATER,
              activeTab = UjingHubTab.WATER,
              scannedWaterCd = resolved.deviceId,
              scannedWaterModuleId = resolved.moduleId,
              scannedWaterLabel = resolved.label,
              errorMessage = null,
            )
          }
          onShowBanner("饮水机识别成功，点击「开始打水」即可出水")
          refreshCategoryOrders(UjingServiceCategory.WATER)
        }
        is UjingQrResolutionResult.Dryer -> {
          onPersistTab(UjingHubTab.DRYER)
          modal.update {
            it.copy(
              loading = false,
              activeCategory = UjingServiceCategory.DRYER,
              activeTab = UjingHubTab.DRYER,
              scannedDryer = resolved.info,
              pendingDryerOrderId = null,
              errorMessage = null,
            )
          }
          onShowBanner("吹风机识别成功：${resolved.info.deviceName}")
          refreshCategoryOrders(UjingServiceCategory.DRYER)
        }
        is UjingQrResolutionResult.Washer -> {
          onPersistTab(UjingHubTab.WASHER)
          modal.update {
            it.copy(
              loading = false,
              activeCategory = UjingServiceCategory.WASHER,
              activeTab = UjingHubTab.WASHER,
              scannedWasher = resolved.device,
              washModes = resolved.modes,
              pendingOrderId = null,
              unpaidWasherOrder = it.unpaidWasherOrder?.takeIf { u -> u.deviceId == resolved.device.deviceId },
              errorMessage = if (!resolved.device.createOrderEnabled) {
                resolved.device.statusText.ifBlank { "该洗衣机当前正在运行或暂不可下单" }
              } else {
                null
              },
            )
          }
          onShowBanner("洗衣机识别成功：${resolved.device.label}")
          refreshCategoryOrders(UjingServiceCategory.WASHER)
        }
        is UjingQrResolutionResult.Shower -> {
          onPersistTab(UjingHubTab.SHOWER)
          modal.update {
            it.copy(
              loading = false,
              activeCategory = UjingServiceCategory.SHOWER,
              activeTab = UjingHubTab.SHOWER,
              errorMessage = null,
            )
          }
          onShowBanner(resolved.message)
          refreshActiveCategory(UjingServiceCategory.SHOWER)
        }
        is UjingQrResolutionResult.Failed -> {
          val hint = resolved.categoryHint
          if (hint != null && hint != UjingServiceCategory.UNKNOWN) {
            val targetTab = UjingHubTab.fromServiceCategory(hint)
            onPersistTab(targetTab)
            modal.update {
              it.copy(
                activeCategory = hint,
                activeTab = targetTab,
              )
            }
          }
          handleFailure(resolved.error)
        }
      }
    }
  }

  fun payAndPrepareWasher(
    activity: Activity,
    device: UjingDevice,
    mode: UjingWashMode,
    channel: String = "alipay",
    onPaidNeedsBle: (UjingDevice, String) -> Unit,
  ) {
    val coord = coordinator ?: return
    scope.launch {
      val nowMs = System.currentTimeMillis()
      val existingUnpaid = modal.value.unpaidWasherOrder
      val canResumeExisting = existingUnpaid != null &&
        channel != "ticketPay" &&
        existingUnpaid.deviceId == device.deviceId &&
        existingUnpaid.workModelId == mode.workModelId &&
        existingUnpaid.orderInfo.isNotBlank() &&
        existingUnpaid.autoCancelAtEpochMs > nowMs

      modal.update { it.copy(loading = true, errorMessage = null) }
      val preparedRes = if (canResumeExisting) {
        Result.success(
          com.togouni.connector.ujing.UjingPreparedOrder(
            orderId = existingUnpaid.orderId,
            paymentArgs = com.togouni.connector.ujing.UjingPaymentArgs(
              orderInfo = existingUnpaid.orderInfo,
              payUrl = existingUnpaid.payUrl,
              channel = existingUnpaid.channel,
            ),
            modeName = existingUnpaid.modeName,
            durationMinutes = existingUnpaid.durationMinutes,
            amountFen = existingUnpaid.amountFen,
          ),
        )
      } else {
        coord.createWasherOrder(device, mode, channel)
      }

      preparedRes.fold(
        onSuccess = { prepared ->
          val orderId = prepared.orderId
          val effectiveChannel = prepared.paymentArgs.channel.ifBlank { channel }
          val createdAt = if (canResumeExisting) existingUnpaid.createdAtEpochMs else System.currentTimeMillis()
          val unpaidSnapshot = com.togouni.app.ujing.UjingUnpaidWasherOrder(
            orderId = orderId,
            deviceId = device.deviceId,
            deviceLabel = device.label,
            workModelId = mode.workModelId,
            modeName = mode.name,
            amountFen = mode.effectivePriceFen,
            durationMinutes = mode.durationMinutes,
            orderInfo = prepared.paymentArgs.orderInfo,
            payUrl = prepared.paymentArgs.payUrl,
            channel = effectiveChannel,
            createdAtEpochMs = createdAt,
          )
          val paid = when {
            prepared.paymentArgs.skipPay || prepared.paymentArgs.jumpToQuery -> true
            prepared.paymentArgs.orderInfo.isNotBlank() -> {
              val res = UjingAlipayBridge.pay(activity, prepared.paymentArgs.orderInfo)
              if (!res.shouldQueryServer) {
                modal.update {
                  it.copy(
                    loading = false,
                    unpaidWasherOrder = unpaidSnapshot,
                    errorMessage = null,
                  )
                }
                onShowBanner("${res.memo} · 可点击「取消订单」立即释放机器（约 5 分钟后自动取消）")
                return@launch
              }
              true
            }
            prepared.paymentArgs.payUrl.isNotBlank() -> {
              val launched = runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(prepared.paymentArgs.payUrl)))
              }.isSuccess
              modal.update {
                it.copy(
                  loading = false,
                  pendingOrderId = if (launched) orderId else null,
                  unpaidWasherOrder = if (launched) unpaidSnapshot else null,
                  errorMessage = if (launched) null else "未能拉起支付链接，请改用小票余额或官方 U 净 App",
                )
              }
              if (launched) onShowBanner("已跳转外部支付，完成后回到本页点击启动；若未支付可点击取消订单")
              return@launch
            }
            else -> {
              modal.update {
                it.copy(
                  loading = false,
                  unpaidWasherOrder = unpaidSnapshot,
                  errorMessage = "未获取到有效支付参数（渠道 $effectiveChannel），可先取消订单后改用小票余额支付",
                )
              }
              return@launch
            }
          }
          if (paid) {
            val confirm = coord.confirmWasherPayment(
              orderId = orderId,
              deviceLabel = device.label,
              modeName = mode.name,
              durationMinutes = mode.durationMinutes,
              channel = effectiveChannel,
            ).getOrNull()
            modal.update {
              it.copy(
                loading = false,
                pendingOrderId = orderId,
                unpaidWasherOrder = null,
              )
            }
            if (confirm?.paid == true || prepared.paymentArgs.skipPay) {
              onShowBanner(
                if (effectiveChannel == "ticketPay") "小票支付成功，已记录洗涤倒计时" else "支付成功，已记录洗涤倒计时",
              )
              if (device.moduleType.supportsNativeBle) {
                onPaidNeedsBle(device, orderId)
              }
            } else {
              onShowBanner("支付确认中，可稍后点击启动或打开官方 App")
            }
          }
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun executeWasherBleStart(context: Context, device: UjingDevice, orderId: String) {
    val ble = bleController ?: return
    scope.launch {
      modal.update { it.copy(loading = true, bleProgressMessage = "正在扫描身旁的洗衣机蓝牙…", errorMessage = null) }
      val res = ble.startWasherBle(context, device, orderId) { msg ->
        modal.update { it.copy(bleProgressMessage = msg) }
      }
      when (res) {
        is UjingBleResult.Success -> {
          modal.update { it.copy(loading = false, bleProgressMessage = res.message, pendingOrderId = null) }
          onShowBanner(res.message)
        }
        is UjingBleResult.NotReady -> {
          modal.update { it.copy(loading = false, bleProgressMessage = null, errorMessage = res.reason) }
        }
        is UjingBleResult.DeviceNotFound -> {
          modal.update { it.copy(loading = false, bleProgressMessage = null, errorMessage = res.reason) }
        }
        is UjingBleResult.SilentRejected -> {
          modal.update { it.copy(loading = false, bleProgressMessage = null, errorMessage = res.reason) }
        }
        is UjingBleResult.Failed -> {
          modal.update { it.copy(loading = false, bleProgressMessage = null, errorMessage = res.reason) }
        }
      }
    }
  }

  fun clearActiveSession() {
    val coord = coordinator ?: return
    scope.launch {
      coord.clearActiveSession()
      onShowBanner("已结束本地倒计时")
    }
  }

  fun createWaterOrder(cd: String, moduleId: String) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.createWaterOrder(cd, moduleId).fold(
        onSuccess = {
          modal.update { it.copy(loading = false) }
          onShowBanner("饮水机已启动出水，按实际用量结算")
          refreshActiveCategory(UjingServiceCategory.WATER)
          launch {
            delay(4_500L)
            runSuspendCatching { coord.refreshBalance() }
            refreshCategoryOrders(UjingServiceCategory.WATER)
          }
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun saveWaterFixCode(code: String) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.setWaterFixCode(code).fold(
        onSuccess = {
          modal.update { it.copy(loading = false) }
          onShowBanner("固定取水码已更新")
          refreshActiveCategory(UjingServiceCategory.WATER)
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun toggleWaterFixCode(enabled: Boolean) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.setWaterFixCodeEnabled(enabled).fold(
        onSuccess = {
          modal.update { cur ->
            cur.copy(
              loading = false,
              waterFixCode = (cur.waterFixCode ?: UjingWaterFixCode()).copy(enabled = enabled),
            )
          }
          onShowBanner(if (enabled) "已开启固定取水码" else "已关闭固定取水码")
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun selectShowerStore(store: UjingShowerStore) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update {
        it.copy(
          loading = true,
          selectedShowerStoreId = store.storeId,
          showerRealtime = store,
          errorMessage = null,
        )
      }
      runSuspendCatching { coord.savePreferredShowerStore(store.storeId) }
      coord.fetchShowerRealtime(store.storeId).fold(
        onSuccess = { rt ->
          modal.update {
            it.copy(
              loading = false,
              showerRealtime = rt.copy(storeName = rt.storeName.ifBlank { store.storeName }),
            )
          }
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun saveShowerCode(code6: String, isUpdate: Boolean) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.saveShowerCode(code6, isUpdate).fold(
        onSuccess = {
          onShowBanner("洗浴用水码已保存")
          refreshActiveCategory(UjingServiceCategory.SHOWER)
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun activateShowerCode(storeId: String, code8: String, hours: Int) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.activateShowerCode(storeId, code8, hours).fold(
        onSuccess = {
          onShowBanner("洗浴码已激活（$hours 小时）")
          refreshActiveCategory(UjingServiceCategory.SHOWER)
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun cancelShowerCode(storeId: String, code8: String) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.cancelShowerCode(storeId, code8).fold(
        onSuccess = {
          onShowBanner("已取消洗浴码激活")
          refreshActiveCategory(UjingServiceCategory.SHOWER)
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun payAndPrepareDryer(
    activity: Activity,
    scanInfo: UjingDryerScanInfo,
    model: UjingDryerModel,
    channel: String = "alipay",
    onPaidNeedsBle: (UjingDryerScanInfo, String) -> Unit,
  ) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.createDryerOrder(scanInfo, model, channel).fold(
        onSuccess = { prepared ->
          val orderId = prepared.orderId
          val effectiveChannel = prepared.paymentArgs.channel.ifBlank { channel }
          val paid = when {
            prepared.paymentArgs.skipPay || prepared.paymentArgs.jumpToQuery -> true
            prepared.paymentArgs.orderInfo.isNotBlank() -> {
              val res = UjingAlipayBridge.pay(activity, prepared.paymentArgs.orderInfo)
              if (!res.shouldQueryServer) {
                modal.update { it.copy(loading = false, errorMessage = res.memo) }
                return@launch
              }
              true
            }
            prepared.paymentArgs.payUrl.isNotBlank() -> {
              val launched = runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(prepared.paymentArgs.payUrl)))
              }.isSuccess
              modal.update {
                it.copy(
                  loading = false,
                  pendingDryerOrderId = if (launched) orderId else null,
                  errorMessage = if (launched) null else "未能拉起支付链接，请改用小票余额或官方 U 净 App",
                )
              }
              if (launched) onShowBanner("已跳转外部支付，完成后点击蓝牙启动吹风机")
              return@launch
            }
            else -> {
              modal.update {
                it.copy(
                  loading = false,
                  errorMessage = "未获取到有效支付参数，请改用小票支付或官方 U 净 App",
                )
              }
              return@launch
            }
          }
          if (paid) {
            val confirm = coord.confirmDryerPayment(orderId, scanInfo.deviceName, model, effectiveChannel).getOrNull()
            modal.update { it.copy(loading = false, pendingDryerOrderId = orderId) }
            if (confirm?.paid == true || prepared.paymentArgs.skipPay) {
              onPaidNeedsBle(scanInfo, orderId)
            } else {
              onShowBanner("支付确认中，确认到账后可点击「蓝牙直连启动吹风机」")
            }
          }
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun executeDryerBleStart(context: Context, scanInfo: UjingDryerScanInfo, orderId: String) {
    val ble = bleController ?: return
    scope.launch {
      modal.update { it.copy(loading = true, bleProgressMessage = "正在连接吹风机控制盒蓝牙…", errorMessage = null) }
      val res = ble.startDryerBle(context, scanInfo, orderId) { msg ->
        modal.update { it.copy(bleProgressMessage = msg) }
      }
      when (res) {
        is UjingBleResult.Success -> {
          modal.update { it.copy(loading = false, bleProgressMessage = res.message, pendingDryerOrderId = null) }
          onShowBanner(res.message)
        }
        is UjingBleResult.NotReady -> {
          modal.update { it.copy(loading = false, bleProgressMessage = null, errorMessage = res.reason) }
        }
        is UjingBleResult.DeviceNotFound -> {
          modal.update { it.copy(loading = false, bleProgressMessage = null, errorMessage = res.reason) }
        }
        is UjingBleResult.SilentRejected -> {
          modal.update { it.copy(loading = false, bleProgressMessage = null, errorMessage = res.reason) }
        }
        is UjingBleResult.Failed -> {
          modal.update { it.copy(loading = false, bleProgressMessage = null, errorMessage = res.reason) }
        }
      }
    }
  }

  fun controlWasherCloudStart(orderId: String) {
    val coord = coordinator ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.controlWasherStart(orderId).fold(
        onSuccess = {
          modal.update { it.copy(loading = false, pendingOrderId = null) }
          onShowBanner("已发送云端启动指令，请留意洗衣机运行状态")
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun selectDryerSubDevice(subDevice: UjingDryerSubDevice) {
    val coord = coordinator ?: return
    val current = modal.value.scannedDryer ?: return
    scope.launch {
      modal.update { it.copy(loading = true, errorMessage = null) }
      coord.selectDryerSubDevice(current, subDevice).fold(
        onSuccess = { updated ->
          modal.update {
            it.copy(
              loading = false,
              scannedDryer = updated,
              pendingDryerOrderId = null,
            )
          }
        },
        onFailure = { handleFailure(it) },
      )
    }
  }

  fun diagnoseDryerCabinet(qrCode: String) {
    val coord = coordinator ?: return
    if (qrCode.isBlank()) {
      onShowBanner("暂无已保存的吹风机二维码，请先扫码一次")
      return
    }
    scope.launch {
      modal.update { it.copy(dryerDiagLoading = true, dryerDiagReport = null, errorMessage = null) }
      coord.diagnoseDryerCabinet(qrCode).fold(
        onSuccess = { report ->
          modal.update { it.copy(dryerDiagLoading = false, dryerDiagReport = report) }
        },
        onFailure = { err ->
          modal.update { it.copy(dryerDiagLoading = false) }
          handleFailure(err)
        },
      )
    }
  }

  fun dismissDryerDiagReport() {
    modal.update { it.copy(dryerDiagReport = null) }
  }

  fun togglePinDevice(deviceId: String) {
    val coord = coordinator ?: return
    scope.launch {
      coord.togglePinDevice(deviceId)
      modal.update { cur ->
        val current = cur.scannedWasher
        if (current != null && current.deviceId == deviceId) {
          cur.copy(scannedWasher = current.copy(pinned = !current.pinned))
        } else {
          cur
        }
      }
    }
  }

  fun renameDevice(deviceId: String, alias: String) {
    val coord = coordinator ?: return
    val trimmed = alias.trim()
    scope.launch {
      coord.renameSavedDevice(deviceId, trimmed)
      if (trimmed.isNotBlank()) {
        modal.update { cur ->
          val nextWasher = cur.scannedWasher?.let { w ->
            if (w.deviceId == deviceId) w.copy(label = trimmed) else w
          }
          val nextWaterLabel = if (cur.scannedWaterCd == deviceId) trimmed else cur.scannedWaterLabel
          val nextDryer = cur.scannedDryer?.let { d ->
            if (d.hubDeviceId == deviceId || d.subDeviceId == deviceId) d.copy(deviceName = trimmed) else d
          }
          cur.copy(
            scannedWasher = nextWasher,
            scannedWaterLabel = nextWaterLabel,
            scannedDryer = nextDryer,
          )
        }
      }
      onShowBanner(if (trimmed.isNotBlank()) "设备备注已更新为「$trimmed」" else "已恢复默认名称")
    }
  }

  fun deleteDevice(deviceId: String) {
    val coord = coordinator ?: return
    scope.launch {
      coord.deleteSavedDevice(deviceId)
      modal.update { cur ->
        val clearedWasher = cur.scannedWasher?.deviceId == deviceId
        val clearedWater = cur.scannedWaterCd == deviceId
        val clearedDryer = cur.scannedDryer?.let { it.hubDeviceId == deviceId || it.subDeviceId == deviceId } == true
        if (clearedWasher || clearedWater || clearedDryer) {
          cur.copy(
            scannedWasher = if (clearedWasher) null else cur.scannedWasher,
            washModes = if (clearedWasher) emptyList() else cur.washModes,
            scannedWaterCd = if (clearedWater) "" else cur.scannedWaterCd,
            scannedWaterLabel = if (clearedWater) "" else cur.scannedWaterLabel,
            scannedDryer = if (clearedDryer) null else cur.scannedDryer,
            pendingDryerOrderId = if (clearedDryer) null else cur.pendingDryerOrderId,
          )
        } else {
          cur
        }
      }
      onShowBanner("已移除常用设备")
    }
  }

  fun openManualQrInput() {
    modal.update {
      it.copy(
        manualQrRequestedNonce = it.manualQrRequestedNonce + 1,
      )
    }
    onEnsureSecondaryHost()
  }

  private fun handleFailure(err: Throwable) {
    val expired = err is UjingSessionExpiredException
    val msg = when (err) {
      is UjingRiskControlException -> "${err.message}，请改用官方 U 净 App / 小程序"
      else -> err.message ?: "U 净请求失败，请稍后重试"
    }
    modal.update { cur ->
      cur.copy(
        loading = false,
        isAuthenticated = if (expired) false else cur.isAuthenticated,
        errorMessage = msg,
      )
    }
  }

  companion object {
    private const val STORE_CACHE_TTL_MS = 24L * 3600_000L
  }
}
