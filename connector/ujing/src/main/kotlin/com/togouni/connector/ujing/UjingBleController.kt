package com.togouni.connector.ujing

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.togouni.core.model.UjingDevice
import com.togouni.core.model.UjingDryerScanInfo
import com.togouni.core.model.UjingModuleType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

sealed class UjingBleResult {
  data class Success(val message: String, val detail: String = "") : UjingBleResult()
  data class NotReady(val reason: String) : UjingBleResult()
  data class DeviceNotFound(
    val macAddress: String,
    val reason: String = "未扫描到目标蓝牙设备，请靠近设备后重试",
  ) : UjingBleResult()
  data class SilentRejected(
    val reason: String = "云端未返回蓝牙启动指令，建议使用官方 App 启动",
  ) : UjingBleResult()
  data class Failed(val reason: String, val cause: Throwable? = null) : UjingBleResult()
}

/**
 * Android BLE GATT cloud-relay controller for U净 Nordic nRF51822 (moduleType=1)
 * and Cypress CYBLE-20736 (moduleType=5 washer & FA hair dryer) devices.
 */
class UjingBleController(
  private val client: UjingClient,
) {
  fun isBluetoothReady(context: Context): Pair<Boolean, String> {
    val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = btManager?.adapter ?: return false to "当前设备不支持蓝牙"
    if (!adapter.isEnabled) return false to "蓝牙未开启，请先打开系统蓝牙"

    val hasScan = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
      PackageManager.PERMISSION_GRANTED
    val hasConnect = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
      PackageManager.PERMISSION_GRANTED
    if (!hasScan || !hasConnect) {
      return false to "缺少附近设备（蓝牙扫描/连接）权限"
    }

    if (adapter.bluetoothLeScanner == null) return false to "蓝牙低功耗扫描器不可用"
    return true to "蓝牙就绪"
  }

  suspend fun startWasherBle(
    context: Context,
    device: UjingDevice,
    orderId: String,
    onProgress: (String) -> Unit = {},
  ): UjingBleResult = withContext(Dispatchers.IO) {
    if (!device.moduleType.supportsNativeBle) {
      return@withContext UjingBleResult.Failed("该设备 (${device.moduleType.label}) 无需原生蓝牙直连")
    }
    if (device.macAddress.isBlank()) {
      return@withContext UjingBleResult.Failed("设备缺少蓝牙 MAC 地址")
    }
    val (ready, reason) = isBluetoothReady(context)
    if (!ready) return@withContext UjingBleResult.NotReady(reason)

    when (device.moduleType) {
      UjingModuleType.NORDIC_BLE -> runNordicWasher(context, device, orderId, onProgress)
      UjingModuleType.CYPRESS_BLE -> runCypressWasher(context, device.macAddress, onProgress)
      else -> UjingBleResult.Failed("不支持的蓝牙模块类型: ${device.moduleType.label}")
    }
  }

  suspend fun startDryerBle(
    context: Context,
    scanInfo: UjingDryerScanInfo,
    orderId: String,
    onProgress: (String) -> Unit = {},
  ): UjingBleResult = withContext(Dispatchers.IO) {
    if (scanInfo.macAddress.isBlank()) {
      return@withContext UjingBleResult.Failed("吹风机缺少控制盒蓝牙 MAC 地址")
    }
    val (ready, reason) = isBluetoothReady(context)
    if (!ready) return@withContext UjingBleResult.NotReady(reason)

    runCypressDryer(
      context = context,
      macAddress = scanInfo.macAddress,
      deviceIndex = scanInfo.deviceIndex,
      orderId = orderId,
      onProgress = onProgress,
    )
  }

  // region Nordic nRF51822 (moduleType == 1)

  @SuppressLint("MissingPermission")
  private suspend fun runNordicWasher(
    context: Context,
    device: UjingDevice,
    orderId: String,
    onProgress: (String) -> Unit,
  ): UjingBleResult {
    onProgress("正在扫描洗衣机蓝牙…")
    val bleDevice = scanForDeviceByMac(context, device.macAddress)
      ?: return UjingBleResult.DeviceNotFound(device.macAddress)

    delay(POST_STOP_SCAN_DELAY_MS)
    onProgress("正在连接 Nordic 蓝牙模块…")
    val session = connectWithRetry(context.applicationContext, bleDevice)
      ?: return UjingBleResult.Failed("蓝牙连接失败，请靠近洗衣机后重试")

    return try {
      val service = session.gatt.getService(NORDIC_SERVICE_UUID)
        ?: return UjingBleResult.Failed("未发现 Nordic 控制服务")

      onProgress("读取设备蓝牙状态…")
      val versionChar = service.getCharacteristic(NORDIC_CHAR_BLE_VERSION_UUID)
      val statusChar = service.getCharacteristic(NORDIC_CHAR_STATUS_UUID)
      val orderChar = service.getCharacteristic(NORDIC_CHAR_ORDER_NO_UUID)
        ?: return UjingBleResult.Failed("未发现 Nordic 订单写入特征")

      val versionBytes = versionChar?.let { session.readCharacteristic(it) }
      val statusBytes = statusChar?.let { session.readCharacteristic(it) }
      val payload = buildMap<String, Any?> {
        if (versionBytes != null) put("bleVersion", bytesToHex(versionBytes))
        if (statusBytes != null) put("status", bytesToHex(statusBytes))
        put("macAddress", device.macAddress)
      }

      onProgress("上报设备状态至 U 净云端…")
      val report = client.reportNordicBle(
        deviceId = device.deviceId,
        orderId = orderId,
        type = 1,
        payloadMap = payload,
      ).getOrElse { err ->
        return UjingBleResult.Failed(err.message ?: "云端上报失败", err)
      }

      if (report.rawEmpty || !report.accepted) {
        return UjingBleResult.SilentRejected()
      }

      onProgress("写入订单与启动指令…")
      val orderBytes = orderId.toByteArray(StandardCharsets.UTF_8)
      if (!session.writeCharacteristic(orderChar, orderBytes)) {
        return UjingBleResult.Failed("写入订单号到蓝牙模块失败")
      }

      val commandHex = report.commandHex
      if (!commandHex.isNullOrBlank()) {
        val cmdBytes = hexToBytes(commandHex)
        if (cmdBytes.isNotEmpty()) {
          val targetChar = service.getCharacteristic(NORDIC_CHAR_COMMAND_UUID) ?: orderChar
          if (!session.writeCharacteristic(targetChar, cmdBytes)) {
            return UjingBleResult.Failed("写入启动指令到蓝牙模块失败")
          }
        }
      }

      UjingBleResult.Success(message = "洗衣机蓝牙启动指令已下发", detail = "Nordic nRF51822")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      UjingBleResult.Failed(e.message ?: "Nordic 蓝牙控制异常", e)
    } finally {
      session.close()
    }
  }

  // endregion

  // region Cypress CYBLE-20736 Washer (moduleType == 5)

  @SuppressLint("MissingPermission")
  private suspend fun runCypressWasher(
    context: Context,
    macAddress: String,
    onProgress: (String) -> Unit,
  ): UjingBleResult {
    onProgress("正在扫描 Cypress 蓝牙设备…")
    val bleDevice = scanForDeviceByMac(context, macAddress)
      ?: return UjingBleResult.DeviceNotFound(macAddress)

    delay(POST_STOP_SCAN_DELAY_MS)
    onProgress("正在连接 Cypress 蓝牙模块…")
    val session = connectWithRetry(context.applicationContext, bleDevice)
      ?: return UjingBleResult.Failed("蓝牙连接失败，请靠近设备后重试")

    return try {
      val chars = resolveCypressCharacteristics(session.gatt)
        ?: return UjingBleResult.Failed("未发现 Cypress 蓝牙服务或特征")

      if (!session.enableNotification(chars.notify)) {
        return UjingBleResult.Failed("开启蓝牙通知监听失败，请重试")
      }
      chars.ackNotify?.let { session.enableNotification(it) }

      onProgress("正在与设备握手…")
      if (!session.writeCharacteristic(chars.write, hexToBytes(CYPRESS_READ_RANDOM_HEX))) {
        return UjingBleResult.Failed("写入 Cypress 握手指令失败")
      }

      var relayStep = 0
      var lastCommandWritten = false
      while (relayStep < MAX_CYPRESS_RELAY_ROUNDS) {
        relayStep++
        val packet = session.awaitNotification(CYPRESS_NOTIFY_UUID, GATT_OP_TIMEOUT_MS)
          ?: if (lastCommandWritten) {
            return UjingBleResult.Success(message = "洗衣机蓝牙启动完成", detail = "Cypress CYBLE")
          } else {
            return UjingBleResult.Failed("等待设备蓝牙回包超时")
          }
        val packetHex = bytesToHex(packet)

        onProgress("云端校验蓝牙报文 ($relayStep)…")
        val reportRes = client.reportCypressBle(macAddress, packetHex).getOrElse { err ->
          return UjingBleResult.Failed(err.message ?: "Cypress 报文上报失败", err)
        }

        if (!reportRes.ackHex.isNullOrBlank() && chars.ackWrite != null) {
          session.writeCharacteristic(chars.ackWrite, hexToBytes(reportRes.ackHex))
        }

        val nextCmd = reportRes.commandHex
          ?: if (!reportRes.finished && relayStep == 1) {
            client.acquireCypressCommand(macAddress, "queryOrder").getOrNull()?.commandHex
          } else {
            null
          }

        if (reportRes.finished && nextCmd.isNullOrBlank()) {
          return UjingBleResult.Success(message = "洗衣机蓝牙启动完成", detail = "Cypress CYBLE")
        }
        if (!nextCmd.isNullOrBlank()) {
          val cmdBytes = hexToBytes(nextCmd)
          if (cmdBytes.isNotEmpty()) {
            if (!session.writeCharacteristic(chars.write, cmdBytes)) {
              return UjingBleResult.Failed("写入 Cypress 控制帧失败")
            }
            lastCommandWritten = true
          }
        } else if (lastCommandWritten) {
          return UjingBleResult.Success(message = "洗衣机蓝牙启动指令已下发", detail = "Cypress CYBLE")
        }
      }

      UjingBleResult.Success(message = "洗衣机蓝牙指令交互完成", detail = "Cypress CYBLE")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      UjingBleResult.Failed(e.message ?: "Cypress 蓝牙控制异常", e)
    } finally {
      session.close()
    }
  }

  // endregion

  // region Cypress CYBLE-20736 Dryer / ControlBox (FA)

  @SuppressLint("MissingPermission")
  private suspend fun runCypressDryer(
    context: Context,
    macAddress: String,
    deviceIndex: Int,
    orderId: String,
    onProgress: (String) -> Unit,
  ): UjingBleResult {
    onProgress("正在扫描吹风机控制盒蓝牙…")
    val bleDevice = scanForDeviceByMac(context, macAddress)
      ?: return UjingBleResult.DeviceNotFound(macAddress)

    delay(POST_STOP_SCAN_DELAY_MS)
    onProgress("正在连接吹风机控制盒…")
    val session = connectWithRetry(context.applicationContext, bleDevice)
      ?: return UjingBleResult.Failed("吹风机控制盒蓝牙连接失败，请靠近设备后重试")

    return try {
      val chars = resolveCypressCharacteristics(session.gatt)
        ?: return UjingBleResult.Failed("未发现控制盒 Cypress 服务")

      if (!session.enableNotification(chars.notify)) {
        return UjingBleResult.Failed("开启蓝牙通知监听失败，请重试")
      }
      chars.ackNotify?.let { session.enableNotification(it) }

      // 1. Handshake (READ_RANDOM)
      onProgress("控制盒蓝牙握手…")
      if (!session.writeCharacteristic(chars.write, hexToBytes(CYPRESS_READ_RANDOM_HEX))) {
        return UjingBleResult.Failed("控制盒握手帧写入失败")
      }
      val handshakeFrames = session.collectNotificationBurst(CYPRESS_NOTIFY_UUID)
      if (handshakeFrames.isEmpty()) {
        return UjingBleResult.Failed("未收到控制盒握手响应")
      }

      // CRITICAL: report frames to dryerDataReport BEFORE writing ACK frame.
      onProgress("上报控制盒握手数据…")
      val handshakeReport = client.dryerDataReport(macAddress, handshakeFrames.toDryerFrames()).getOrElse { err ->
        return UjingBleResult.Failed(err.message ?: "控制盒握手数据上报失败", err)
      }
      writeAckFrames(session, chars.ackWrite, handshakeReport.ackFrames)

      // 2. Request startWash frames (fallback to commandInfoByType if empty)
      onProgress("获取吹风机启动帧…")
      val startResp = client.dryerStartWash(macAddress, deviceIndex, orderId).getOrElse { err ->
        return UjingBleResult.Failed(err.message ?: "获取吹风机启动指令失败", err)
      }
      val startFrames = startResp.frames.ifEmpty {
        client.dryerCommandFrames(type = "startWash", macAddress = macAddress, deviceIndex = deviceIndex)
          .getOrNull()?.frames.orEmpty()
      }
      if (startFrames.isEmpty()) {
        return UjingBleResult.SilentRejected("云端未下发吹风机启动指令帧")
      }

      onProgress("下发吹风机启动指令…")
      for (frameHex in startFrames) {
        val bytes = hexToBytes(frameHex)
        if (bytes.isNotEmpty() && !session.writeCharacteristic(chars.write, bytes)) {
          return UjingBleResult.Failed("写入吹风机启动帧失败")
        }
      }

      // 3. Collect device reply and again report BEFORE writing ACK.
      val replyFrames = session.collectNotificationBurst(CYPRESS_NOTIFY_UUID, firstTimeoutMs = 4_000L)
      if (replyFrames.isNotEmpty()) {
        val replyReport = client.dryerDataReport(macAddress, replyFrames.toDryerFrames()).getOrNull()
        if (replyReport != null) {
          writeAckFrames(session, chars.ackWrite, replyReport.ackFrames)
        }
      }

      UjingBleResult.Success(message = "吹风机蓝牙启动成功", detail = "ControlBox Cypress")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      UjingBleResult.Failed(e.message ?: "吹风机蓝牙控制异常", e)
    } finally {
      session.close()
    }
  }

  private suspend fun writeAckFrames(
    session: BleGattSession,
    ackWriteChar: BluetoothGattCharacteristic?,
    ackFrames: List<String>,
  ) {
    if (ackWriteChar == null || ackFrames.isEmpty()) return
    for (ackHex in ackFrames) {
      val bytes = hexToBytes(ackHex)
      if (bytes.isNotEmpty()) {
        session.writeCharacteristic(ackWriteChar, bytes)
      }
    }
  }

  private fun List<ByteArray>.toDryerFrames(): List<UjingDryerReportFrame> =
    mapIndexed { idx, bytes ->
      UjingDryerReportFrame(
        packagePayload = bytesToHex(bytes),
        packagePayloadLen = bytes.size,
        packageSerialNum = idx + 1,
      )
    }

  private data class CypressCharacteristics(
    val write: BluetoothGattCharacteristic,
    val notify: BluetoothGattCharacteristic,
    val ackWrite: BluetoothGattCharacteristic?,
    val ackNotify: BluetoothGattCharacteristic?,
  )

  private fun resolveCypressCharacteristics(gatt: BluetoothGatt): CypressCharacteristics? {
    val service = gatt.getService(CYPRESS_SERVICE_UUID) ?: return null
    val write = service.getCharacteristic(CYPRESS_WRITE_UUID) ?: return null
    val notify = service.getCharacteristic(CYPRESS_NOTIFY_UUID) ?: return null
    return CypressCharacteristics(
      write = write,
      notify = notify,
      ackWrite = service.getCharacteristic(CYPRESS_ACK_WRITE_UUID),
      ackNotify = service.getCharacteristic(CYPRESS_ACK_NOTIFY_UUID),
    )
  }

  // endregion

  // region BLE Scan & GATT Connection Hygiene

  /**
   * Scans with an empty [ScanFilter] list and matches normalized MAC in software.
   * Required for Random Static Addresses (e.g. `E2:...`) where Android hardware filters miss packets.
   */
  @SuppressLint("MissingPermission")
  private suspend fun scanForDeviceByMac(context: Context, targetMac: String): BluetoothDevice? {
    val normalizedTarget = normalizeMac(targetMac)
    if (normalizedTarget.isEmpty()) return null
    val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return null
    val scanner = btManager.adapter?.bluetoothLeScanner ?: return null

    val found = CompletableDeferred<BluetoothDevice?>()
    val callback = object : ScanCallback() {
      override fun onScanResult(callbackType: Int, result: ScanResult) {
        val addr = normalizeMac(result.device?.address.orEmpty())
        if (addr == normalizedTarget && !found.isCompleted) {
          found.complete(result.device)
        }
      }

      override fun onBatchScanResults(results: MutableList<ScanResult>) {
        for (r in results) {
          val addr = normalizeMac(r.device?.address.orEmpty())
          if (addr == normalizedTarget && !found.isCompleted) {
            found.complete(r.device)
            return
          }
        }
      }

      override fun onScanFailed(errorCode: Int) {
        if (!found.isCompleted) found.complete(null)
      }
    }

    val settings = ScanSettings.Builder()
      .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
      .build()

    return try {
      scanner.startScan(emptyList<ScanFilter>(), settings, callback)
      withTimeoutOrNull(SCAN_TIMEOUT_MS) { found.await() }
    } finally {
      runCatching { scanner.stopScan(callback) }
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun connectWithRetry(
    appContext: Context,
    device: BluetoothDevice,
  ): BleGattSession? {
    repeat(2) { attempt ->
      val session = connectOnce(appContext, device)
      if (session != null) return session
      if (attempt == 0) delay(CONNECT_RETRY_DELAY_MS)
    }
    return null
  }

  @SuppressLint("MissingPermission")
  @Suppress("DEPRECATION")
  private suspend fun connectOnce(
    appContext: Context,
    device: BluetoothDevice,
  ): BleGattSession? {
    val session = BleGattSession()
    val gatt = device.connectGatt(appContext, false, session.callback, BluetoothDevice.TRANSPORT_LE)
      ?: return null
    session.attach(gatt)

    val ready = try {
      withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { session.awaitServicesDiscovered() } == true
    } catch (t: Throwable) {
      session.close()
      throw t
    }
    if (!ready) {
      session.close()
      return null
    }
    return session
  }

  // endregion

  private class BleGattSession {
    @Volatile
    private var gattRef: BluetoothGatt? = null

    val gatt: BluetoothGatt
      get() = requireNotNull(gattRef) { "BluetoothGatt is not attached" }

    private val closed = AtomicBoolean(false)
    private val servicesReady = CompletableDeferred<Boolean>()
    @Volatile
    private var pendingRead: CompletableDeferred<ByteArray?>? = null
    @Volatile
    private var pendingWrite: CompletableDeferred<Boolean>? = null
    @Volatile
    private var pendingDescriptorWrite: CompletableDeferred<Boolean>? = null
    private val notifyChannel = Channel<Pair<UUID, ByteArray>>(Channel.UNLIMITED)

    @SuppressLint("MissingPermission")
    fun attach(gatt: BluetoothGatt) {
      gattRef = gatt
      if (closed.get()) {
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
      }
    }

    @SuppressLint("MissingPermission")
    val callback = object : BluetoothGattCallback() {
      override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
          gatt.discoverServices()
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
          servicesReady.complete(false)
          pendingRead?.complete(null)
          pendingWrite?.complete(false)
          pendingDescriptorWrite?.complete(false)
        }
      }

      override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        servicesReady.complete(status == BluetoothGatt.GATT_SUCCESS)
      }

      @Suppress("DEPRECATION")
      @Deprecated("Android < 33 callback")
      override fun onCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
      ) {
        handleRead(characteristic.value, status)
      }

      override fun onCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        status: Int,
      ) {
        handleRead(value, status)
      }

      override fun onCharacteristicWrite(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
      ) {
        pendingWrite?.complete(status == BluetoothGatt.GATT_SUCCESS)
      }

      override fun onDescriptorWrite(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        status: Int,
      ) {
        pendingDescriptorWrite?.complete(status == BluetoothGatt.GATT_SUCCESS)
      }

      @Suppress("DEPRECATION")
      @Deprecated("Android < 33 callback")
      override fun onCharacteristicChanged(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
      ) {
        val bytes = characteristic.value ?: return
        notifyChannel.trySend(characteristic.uuid to bytes.copyOf())
      }

      override fun onCharacteristicChanged(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
      ) {
        notifyChannel.trySend(characteristic.uuid to value.copyOf())
      }

      private fun handleRead(value: ByteArray?, status: Int) {
        pendingRead?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value?.copyOf() else null)
      }
    }

    suspend fun awaitServicesDiscovered(): Boolean = servicesReady.await()

    @SuppressLint("MissingPermission")
    suspend fun readCharacteristic(characteristic: BluetoothGattCharacteristic): ByteArray? {
      val deferred = CompletableDeferred<ByteArray?>()
      pendingRead = deferred
      if (!gatt.readCharacteristic(characteristic)) {
        pendingRead = null
        return null
      }
      return try {
        withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { deferred.await() }
      } finally {
        pendingRead = null
      }
    }

    @SuppressLint("MissingPermission")
    suspend fun writeCharacteristic(
      characteristic: BluetoothGattCharacteristic,
      value: ByteArray,
    ): Boolean {
      val writeType = if (
        (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 &&
        (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) == 0
      ) {
        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
      } else {
        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
      }
      val deferred = CompletableDeferred<Boolean>()
      pendingWrite = deferred
      val started = writeCharacteristicCompat(gatt, characteristic, value, writeType)
      if (!started) {
        pendingWrite = null
        return false
      }
      return try {
        withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { deferred.await() } == true
      } finally {
        pendingWrite = null
      }
    }

    @SuppressLint("MissingPermission")
    suspend fun enableNotification(characteristic: BluetoothGattCharacteristic): Boolean {
      if (!gatt.setCharacteristicNotification(characteristic, true)) return false
      val cccd = characteristic.getDescriptor(CCCD_UUID) ?: return true
      val deferred = CompletableDeferred<Boolean>()
      pendingDescriptorWrite = deferred
      val started = writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
      if (!started) {
        pendingDescriptorWrite = null
        return false
      }
      return try {
        withTimeoutOrNull(GATT_OP_TIMEOUT_MS) { deferred.await() } == true
      } finally {
        pendingDescriptorWrite = null
      }
    }

    suspend fun awaitNotification(expectedUuid: UUID, timeoutMs: Long): ByteArray? =
      withTimeoutOrNull(timeoutMs) {
        while (true) {
          val (uuid, data) = notifyChannel.receive()
          if (uuid == expectedUuid) return@withTimeoutOrNull data
        }
        @Suppress("UNREACHABLE_CODE")
        null
      }

    suspend fun collectNotificationBurst(
      expectedUuid: UUID,
      firstTimeoutMs: Long = GATT_OP_TIMEOUT_MS,
      interFrameTimeoutMs: Long = 350L,
      maxFrames: Int = 8,
    ): List<ByteArray> {
      val result = mutableListOf<ByteArray>()
      val first = awaitNotification(expectedUuid, firstTimeoutMs) ?: return result
      result += first
      while (result.size < maxFrames) {
        val next = awaitNotification(expectedUuid, interFrameTimeoutMs) ?: break
        result += next
      }
      return result
    }

    @SuppressLint("MissingPermission")
    fun close() {
      if (!closed.compareAndSet(false, true)) return
      servicesReady.complete(false)
      pendingRead?.complete(null)
      pendingWrite?.complete(false)
      pendingDescriptorWrite?.complete(false)
      notifyChannel.close()
      gattRef?.let { g ->
        runCatching { g.disconnect() }
        runCatching { g.close() }
      }
    }
  }

  companion object {
    val NORDIC_SERVICE_UUID: UUID = UUID.fromString("4A323000-79A1-44DE-A67E-11071F138630")
    val NORDIC_CHAR_BLE_VERSION_UUID: UUID = UUID.fromString("4A320001-79A1-44DE-A67E-11071F138630")
    val NORDIC_CHAR_STATUS_UUID: UUID = UUID.fromString("4A320009-79A1-44DE-A67E-11071F138630")
    val NORDIC_CHAR_ORDER_NO_UUID: UUID = UUID.fromString("4A32000B-79A1-44DE-A67E-11071F138630")
    val NORDIC_CHAR_COMMAND_UUID: UUID = UUID.fromString("4A32000A-79A1-44DE-A67E-11071F138630")

    val CYPRESS_SERVICE_UUID: UUID = UUID.fromString("6569A8E8-1C4D-A184-5C4B-3D365C6DF1F3")
    val CYPRESS_WRITE_UUID: UUID = UUID.fromString("195FB501-E2ED-14B0-984C-041AE69F1A39")
    val CYPRESS_NOTIFY_UUID: UUID = UUID.fromString("27BF7B55-19B2-44B3-414B-4E37809D959E")
    val CYPRESS_ACK_WRITE_UUID: UUID = UUID.fromString("6E2C0961-AB91-2481-BC4E-3D0DB126FDD7")
    val CYPRESS_ACK_NOTIFY_UUID: UUID = UUID.fromString("239B91E2-66A0-18BF-8D44-05515BC685C4")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    const val CYPRESS_READ_RANDOM_HEX = "00010100FFFFFFFF"
    const val SCAN_TIMEOUT_MS = 10_000L
    const val POST_STOP_SCAN_DELAY_MS = 400L
    const val CONNECT_RETRY_DELAY_MS = 600L
    const val GATT_OP_TIMEOUT_MS = 8_000L
    private const val MAX_CYPRESS_RELAY_ROUNDS = 6

    fun normalizeMac(mac: String): String =
      mac.trim().replace(":", "").replace("-", "").uppercase()

    fun hexToBytes(hex: String): ByteArray {
      val clean = hex.trim().replace(" ", "")
      if (clean.isEmpty() || clean.length % 2 != 0) return ByteArray(0)
      return ByteArray(clean.length / 2) { idx ->
        clean.substring(idx * 2, idx * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
      }
    }

    fun bytesToHex(bytes: ByteArray): String =
      bytes.joinToString("") { "%02X".format(it) }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
      value: ByteArray,
      writeType: Int,
    ): Boolean {
      return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        gatt.writeCharacteristic(characteristic, value, writeType) == BluetoothGatt.GATT_SUCCESS
      } else {
        characteristic.writeType = writeType
        characteristic.value = value
        gatt.writeCharacteristic(characteristic)
      }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeDescriptorCompat(
      gatt: BluetoothGatt,
      descriptor: BluetoothGattDescriptor,
      value: ByteArray,
    ): Boolean {
      return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        gatt.writeDescriptor(descriptor, value) == BluetoothGatt.GATT_SUCCESS
      } else {
        descriptor.value = value
        gatt.writeDescriptor(descriptor)
      }
    }
  }
}
