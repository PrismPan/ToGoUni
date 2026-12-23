package com.togouni.connector.wxykt

import com.togouni.core.model.MoneyFen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class PayCodeReceipt(
  val amount: MoneyFen,
  val payName: String,
  val orderId: String,
  val occurredAt: String,
)

enum class PaySocketState {
  DISCONNECTED,
  CONNECTING,
  CONNECTED,
}

/**
 * Native WebSocket listener for Synjones POS paycode receipts with automatic reconnect
 * (replaces the official H5 web client's dead heartbeat/reconnect code).
 */
class PayCodeSocketClient(
  private val httpClient: OkHttpClient,
  private val wsUrl: String = WxyktClient.DEFAULT_PAYCODE_WS_URL,
) {
  private val _state = MutableStateFlow(PaySocketState.DISCONNECTED)
  val state: StateFlow<PaySocketState> = _state

  private val _receipts = MutableSharedFlow<PayCodeReceipt>(extraBufferCapacity = 4)
  val receipts: SharedFlow<PayCodeReceipt> = _receipts

  private val socketLock = Any()

  @Volatile
  private var activeSocket: WebSocket? = null

  @Volatile
  private var currentBarcode: String? = null

  @Volatile
  private var closedByClient: Boolean = false

  @Volatile
  private var reconnectJob: Job? = null

  private var reconnectAttempt: Int = 0

  fun connect(scope: CoroutineScope, initialBarcode: String) {
    synchronized(socketLock) {
      closedByClient = false
      currentBarcode = initialBarcode
      reconnectAttempt = 0
    }
    openSocket(scope)
  }

  fun subscribeBarcode(barcode: String) {
    val (socket, frame) = synchronized(socketLock) {
      currentBarcode = barcode
      activeSocket to buildSubscriptionFrame(barcode)
    }
    socket?.send(frame)
  }

  fun close() {
    val oldSocket: WebSocket?
    val oldJob: Job?
    synchronized(socketLock) {
      closedByClient = true
      reconnectAttempt = 0
      oldJob = reconnectJob
      reconnectJob = null
      oldSocket = activeSocket
      activeSocket = null
    }
    oldJob?.cancel()
    oldSocket?.close(1000, "overlay_closed")
    _state.value = PaySocketState.DISCONNECTED
  }

  private fun openSocket(scope: CoroutineScope) {
    val oldSocket: WebSocket?
    val oldJob: Job?
    synchronized(socketLock) {
      if (closedByClient) return
      oldJob = reconnectJob
      reconnectJob = null
      oldSocket = activeSocket
      activeSocket = null
    }
    oldJob?.cancel()
    oldSocket?.close(1000, "reconnecting")

    val req = Request.Builder().url(wsUrl).build()
    var straySocket: WebSocket? = null
    synchronized(socketLock) {
      if (closedByClient) return
      _state.value = PaySocketState.CONNECTING
      val created = httpClient.newWebSocket(
        req,
        object : WebSocketListener() {
          override fun onOpen(webSocket: WebSocket, response: Response) {
            val frameToSend: String?
            val shouldCloseStray: Boolean
            synchronized(socketLock) {
              if (webSocket !== activeSocket || closedByClient) {
                frameToSend = null
                shouldCloseStray = true
              } else {
                reconnectAttempt = 0
                _state.value = PaySocketState.CONNECTED
                frameToSend = currentBarcode?.let(::buildSubscriptionFrame)
                shouldCloseStray = false
              }
            }
            if (shouldCloseStray) {
              webSocket.close(1000, "stale_socket")
              return
            }
            frameToSend?.let { webSocket.send(it) }
          }

          override fun onMessage(webSocket: WebSocket, text: String) {
            val isActive = synchronized(socketLock) { webSocket === activeSocket && !closedByClient }
            if (!isActive) return
            parseSettlementMessage(text)?.let { receipt ->
              _receipts.tryEmit(receipt)
            }
          }

          override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            scheduleReconnectIfActive(scope, webSocket)
          }

          override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            scheduleReconnectIfActive(scope, webSocket)
          }
        },
      )
      if (closedByClient) {
        straySocket = created
      } else {
        activeSocket = created
      }
    }
    straySocket?.close(1000, "closed_during_open")
  }

  private fun scheduleReconnectIfActive(scope: CoroutineScope, failedSocket: WebSocket) {
    val delayMs: Long
    val prevJob: Job?
    synchronized(socketLock) {
      if (failedSocket !== activeSocket) return
      activeSocket = null
      _state.value = PaySocketState.DISCONNECTED
      if (closedByClient) return
      if (reconnectAttempt >= MAX_RECONNECT_ATTEMPTS) return
      val backoffIdx = reconnectAttempt.coerceAtMost(RECONNECT_BACKOFF_MS.lastIndex)
      delayMs = RECONNECT_BACKOFF_MS[backoffIdx]
      reconnectAttempt += 1
      prevJob = reconnectJob
      reconnectJob = scope.launch {
        delay(delayMs)
        val shouldReconnect = synchronized(socketLock) { !closedByClient }
        if (shouldReconnect) openSocket(scope)
      }
    }
    prevJob?.cancel()
  }

  companion object {
    const val MAX_RECONNECT_ATTEMPTS = 6
    private val RECONNECT_BACKOFF_MS = longArrayOf(3_000L, 6_000L, 12_000L, 24_000L, 30_000L, 30_000L)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun buildSubscriptionFrame(barcode: String): String =
      """{"appCode":"mobile_service_platform","module":"qrcode_ykt","userId":"$barcode"}"""

    fun parseSettlementMessage(rawText: String): PayCodeReceipt? {
      val envelope = runCatching { json.decodeFromString<WsEnvelopeDto>(rawText) }.getOrNull() ?: return null
      if (envelope.code != 200) return null
      val contentStr = envelope.data?.content ?: return null
      val consume = runCatching { json.decodeFromString<WsConsumeDto>(contentStr) }.getOrNull() ?: return null
      return PayCodeReceipt(
        amount = MoneyFen(consume.tranamt),
        payName = consume.payName.ifBlank { "校园卡消费" },
        orderId = consume.orderId,
        occurredAt = consume.jndatetimeStr,
      )
    }
  }

  @Serializable
  private data class WsEnvelopeDto(
    val code: Int = 0,
    val data: WsDataDto? = null,
  )

  @Serializable
  private data class WsDataDto(
    val content: String? = null,
  )

  @Serializable
  private data class WsConsumeDto(
    val tranamt: Long = 0L,
    val payName: String = "",
    val orderId: String = "",
    val jndatetimeStr: String = "",
  )
}
