package com.togouni.app.parcel

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.togouni.connector.parcel.ParcelWebPolicy
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ParcelPlatform
import com.togouni.core.model.protocol.ParcelPickupParser
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.ByteArrayInputStream

private const val AUTO_SYNC_COOLDOWN_MS = 3 * 60 * 1000L

/**
 * Strictly zero-PII in-memory diagnostic snapshot for the most recent silent sync run.
 * Never stores raw pickup codes, phone numbers, waybill numbers, cookie values, or tokens.
 */
internal object ParcelSilentSyncDiagnostics {
  private val platformReports = LinkedHashMap<String, String>()
  private val platformSummary = LinkedHashMap<String, String>()

  @Volatile
  var lastReport: String = "尚未执行静默同步，请先在「取件」页点击淘宝/拼多多/京东刷新一次后再查看诊断。"

  @Synchronized
  fun beginRun() {
    platformReports.clear()
    platformSummary.clear()
  }

  @Synchronized
  fun record(
    platform: String,
    outcome: String,
    elapsedMs: Long,
    targetPath: String,
    finalPath: String,
    cookieKeys: String,
    viewDim: String,
    docStartOk: Boolean,
    lastHttpError: String,
    lastPageError: String,
    lastConsoleError: String = "",
    parsedCount: Int,
    diagJson: JSONObject?,
  ) {
    platformSummary[platform] = "$platform:$outcome(${elapsedMs}ms,${parsedCount}条)"
    val lines = buildList {
      add("【$platform】$outcome · 耗时 ${elapsedMs}ms · 识别 $parsedCount 条")
      add("入口：$targetPath")
      if (finalPath.isNotBlank() && finalPath != targetPath) add("最终：$finalPath")
      add("Cookie 键名：${cookieKeys.ifBlank { "无" }} · 视口：$viewDim · DocStart=${if (docStartOk) "是" else "降级"}")
      if (diagJson != null) {
        val urlPath = diagJson.optString("urlPath")
        if (urlPath.isNotBlank() && urlPath != targetPath) add("DOM 路径：$urlPath")
        add(
          "DOM：readyState=${diagJson.optString("readyState", "?")} | " +
            "vp=${diagJson.optString("viewport", "?")} | " +
            "body=${diagJson.optInt("bodyLen", -1)} | " +
            "nodes=${diagJson.optInt("nodesLen", -1)} | " +
            "box=${diagJson.optBoolean("foundContainer", false)}",
        )
        val loginReason = diagJson.optString("loginReason")
        val captcha = diagJson.optBoolean("captcha", false)
        if (loginReason.isNotBlank() || captcha) {
          add("拦截：login=$loginReason | captcha=$captcha")
        }
        val mtopInstalled = diagJson.optBoolean("mtopInstalled", false)
        val mtopItems = diagJson.optInt("mtopItems", 0)
        val mtopError = diagJson.optString("mtopError")
        val callsArr = diagJson.optJSONArray("mtopCalls")
        val calls = buildList {
          if (callsArr != null) {
            for (i in 0 until callsArr.length()) add(callsArr.optString(i))
          }
        }.filter { it.isNotBlank() }
        add(
          "接口监听：installed=$mtopInstalled | items=$mtopItems" +
            if (mtopError.isNotBlank()) " | err=$mtopError" else "",
        )
        if (calls.isNotEmpty()) {
          add("接口调用：${calls.joinToString(" ; ")}")
        }
        val jsErrArr = diagJson.optJSONArray("jsErrors")
        val jsErrs = buildList {
          if (jsErrArr != null) {
            for (i in 0 until jsErrArr.length()) add(jsErrArr.optString(i))
          }
        }.filter { it.isNotBlank() }
        if (jsErrs.isNotEmpty()) {
          add("脚本异常：${jsErrs.joinToString(" ; ")}")
        }
        val labelsArr = diagJson.optJSONArray("labels")
        val labels = buildList {
          if (labelsArr != null) {
            for (i in 0 until labelsArr.length()) add(labelsArr.optString(i))
          }
        }.filter { it.isNotBlank() }
        if (labels.isNotEmpty()) {
          add("结构文案：${labels.joinToString(" / ")}")
        }
      }
      if (lastConsoleError.isNotBlank()) add("控制台异常：$lastConsoleError")
      if (lastHttpError.isNotBlank()) add("HTTP 异常：$lastHttpError")
      if (lastPageError.isNotBlank()) add("页面异常：$lastPageError")
    }
    platformReports[platform] = lines.joinToString("\n")
    lastReport = buildString {
      appendLine("耗时总览：${platformSummary.values.joinToString(" | ")}")
      appendLine()
      append(platformReports.values.joinToString("\n\n"))
    }
  }
}

@Composable
internal fun ParcelSilentSyncDiagDialog(
  onOpenTaobaoPendingPage: () -> Unit,
  onShowBanner: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val report = remember { ParcelSilentSyncDiagnostics.lastReport }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("同步状态诊断（脱敏）") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "仅包含页面路径、Cookie 键名、MTOP 状态码与纯汉字结构标签，不含取件码、手机号或凭证值。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SelectionContainer {
          Text(
            text = report,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          cm?.setPrimaryClip(ClipData.newPlainText("parcel_sync_diag", report))
          onShowBanner("已复制脱敏同步诊断报告")
          onDismiss()
        },
      ) {
        Text("复制报告")
      }
    },
    dismissButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(
          onClick = {
            onDismiss()
            onOpenTaobaoPendingPage()
          },
        ) {
          Text("查看淘宝原页")
        }
        TextButton(onClick = onDismiss) {
          Text("关闭")
        }
      }
    },
  )
}

internal enum class SilentSyncTarget(
  val label: String,
  val slot: ParcelIdentitySlot,
  val identityTab: InlineIdentityTab,
) {
  JD("京东", ParcelIdentitySlot.JD_ORDERS, InlineIdentityTab.JD),
  TAOBAO("淘宝", ParcelIdentitySlot.CAINIAO_SECONDARY, InlineIdentityTab.TAOBAO),
  PDD("拼多多", ParcelIdentitySlot.PINDUODUO, InlineIdentityTab.PDD),
}

internal class ParcelSilentSyncController {
  var activeTarget by mutableStateOf<SilentSyncTarget?>(null)
  var syncNonce by mutableIntStateOf(0)
  var activeWebView by mutableStateOf<WebView?>(null)
  var activeFinalPath by mutableStateOf("")
  var activeDocStartOk by mutableStateOf(false)
  var activeLastHttpError by mutableStateOf("")
  var activeLastPageError by mutableStateOf("")
  var activeLastConsoleError by mutableStateOf("")
}

@Composable
internal fun rememberParcelSilentSyncController(): ParcelSilentSyncController = remember {
  ParcelSilentSyncController()
}

/**
 * Full-screen invisible background WebView host mounted at the root [Box] of [ParcelPickupBoardTab]
 * (outside [LazyColumn] and card clipping).
 * - Renders nothing when idle (`activeTarget == null`).
 * - While syncing, mounts at most ONE non-interactive, non-focusable WebView at full viewport bounds
 *   with `alpha(0.001f)` so Chromium's `IntersectionObserver` sees the entire page and mounts
 *   below-the-fold Alibaba UniApp/Rax sections (e.g. Taobao "待取件 1") without ever showing a WebView
 *   or intercepting a single touch event.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun ParcelSilentSyncWebHost(
  controller: ParcelSilentSyncController,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val current = controller.activeTarget ?: return
  val targetUrl = remember(current) { ParcelIdentityLauncher.getSavedUrl(context, current.slot) }
  val (sameOriginFrom, sameOriginTo) = remember(current) {
    ParcelIdentityLauncher.getSameOriginRule(context, current.slot)
  }
  if (!ParcelIdentityLauncher.isValidHttpsUrl(targetUrl)) return

  Box(modifier = modifier.alpha(0.01f)) {
    key(current, controller.syncNonce) {
      AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
          object : WebView(ctx) {
            override fun onTouchEvent(event: MotionEvent?): Boolean = false
            override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = false
          }.apply {
            layoutParams = ViewGroup.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(AndroidColor.TRANSPARENT)
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            settings.apply {
              val isTaobao = current == SilentSyncTarget.TAOBAO
              javaScriptEnabled = true
              domStorageEnabled = true
              databaseEnabled = isTaobao
              // Taobao UniApp/Rax relies on full image/script lifecycle parity with ParcelWebIdentityActivity;
              // keep image skipping only for PDD/JD where static banners are safely skippable.
              loadsImagesAutomatically = isTaobao
              blockNetworkImage = !isTaobao
              useWideViewPort = true
              loadWithOverviewMode = true
              textZoom = 100
              mediaPlaybackRequiresUserGesture = false
              setSupportMultipleWindows(false)
              javaScriptCanOpenWindowsAutomatically = isTaobao
              allowFileAccess = false
              allowContentAccess = true
              cacheMode = WebSettings.LOAD_DEFAULT
              mixedContentMode = if (current == SilentSyncTarget.PDD) {
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
              } else {
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
              }
              if (current == SilentSyncTarget.PDD) {
                userAgentString = userAgentString
                  .replace("; wv)", ")")
                  .replace("Version/4.0 ", "")
              }
            }
            val webView = this
            CookieManager.getInstance().apply {
              setAcceptCookie(true)
              setAcceptThirdPartyCookies(webView, current != SilentSyncTarget.JD)
            }
            val docStartScript = when (current) {
              SilentSyncTarget.JD -> ParcelWebPolicy.buildJdOrdersObserverJs()
              SilentSyncTarget.TAOBAO -> ParcelWebPolicy.buildTaobaoPendingObserverJs()
              SilentSyncTarget.PDD -> buildString {
                if (sameOriginFrom.isNotBlank() && sameOriginTo.isNotBlank()) {
                  appendLine(ParcelWebPolicy.buildSameOriginShimJs(sameOriginFrom, sameOriginTo))
                }
                append(ParcelWebPolicy.buildPddPendingObserverJs())
              }
            }
            var docStartOk = false
            if (docStartScript.isNotEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
              runCatching {
                WebViewCompat.addDocumentStartJavaScript(webView, docStartScript, setOf("*"))
                docStartOk = true
              }
            }
            controller.activeDocStartOk = docStartOk
            webChromeClient = object : WebChromeClient() {
              override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                  val rawMsg = consoleMessage.message().orEmpty()
                  val safeMsg = rawMsg
                    .replace(Regex("""https?://\S+"""), "[u]")
                    .replace(Regex("""\d{4,}"""), "***")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                    .take(88)
                  val srcBase = consoleMessage.sourceId().orEmpty()
                    .substringBefore('?')
                    .substringAfterLast('/')
                    .take(28)
                  val line = consoleMessage.lineNumber()
                  if (safeMsg.isNotBlank()) {
                    controller.activeLastConsoleError = buildString {
                      append(safeMsg)
                      if (srcBase.isNotBlank()) append(" ($srcBase:$line)")
                    }.take(120)
                  }
                }
                return super.onConsoleMessage(consoleMessage)
              }
            }
            webViewClient = object : WebViewClient() {
              override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
              ): WebResourceResponse? {
                if (current == SilentSyncTarget.TAOBAO) {
                  return super.shouldInterceptRequest(view, request)
                }
                val reqUrl = request?.url?.toString().orEmpty()
                val isMain = request?.isForMainFrame == true
                if (ParcelWebPolicy.shouldSkipSilentSyncResource(reqUrl, isForMainFrame = isMain)) {
                  return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    204,
                    "No Content",
                    mapOf("Access-Control-Allow-Origin" to "*"),
                    ByteArrayInputStream(ByteArray(0)),
                  )
                }
                return super.shouldInterceptRequest(view, request)
              }

              override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
              ): Boolean = ParcelWebPolicy.shouldBlockExternalScheme(request?.url?.toString().orEmpty())

              override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val path = extractSafeHostPath(url.orEmpty())
                if (path.isNotBlank()) controller.activeFinalPath = path
              }

              override fun onPageFinished(view: WebView?, url: String?) {
                val path = extractSafeHostPath(url.orEmpty())
                if (path.isNotBlank()) controller.activeFinalPath = path
                if (docStartScript.isNotEmpty() && !docStartOk) {
                  view?.evaluateJavascript(docStartScript, null)
                }
                when (current) {
                  SilentSyncTarget.TAOBAO ->
                    view?.evaluateJavascript(ParcelWebPolicy.buildTaobaoPendingHelperJs(), null)
                  SilentSyncTarget.PDD ->
                    view?.evaluateJavascript(ParcelWebPolicy.buildPddPendingExtractorJs(), null)
                  SilentSyncTarget.JD -> Unit
                }
                CookieManager.getInstance().flush()
              }

              override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
              ) {
                val code = errorResponse?.statusCode ?: 0
                if (code >= 400) {
                  val host = request?.url?.host.orEmpty()
                  val scopeTag = if (request?.isForMainFrame == true) "主页面" else "子资源"
                  controller.activeLastHttpError = "$scopeTag HTTP $code ($host)"
                }
              }

              override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
              ) {
                if (request?.isForMainFrame == true) {
                  val host = request.url?.host.orEmpty()
                  val code = error?.errorCode ?: 0
                  controller.activeLastPageError = "错误码 $code ($host)"
                }
              }
            }
            loadUrl(targetUrl)
            controller.activeWebView = this
          }
        },
        onRelease = { wv ->
          if (controller.activeWebView === wv) controller.activeWebView = null
          wv.stopLoading()
          wv.destroy()
        },
      )
    }
  }
}

/**
 * Pure-native unified sync bar mounted inside the "取件" (Pickup Board) page:
 * - Smart auto-sync: automatically runs after first frame settles (with 3-min cooldown) and
 *   immediately when returning from a fresh platform login; user can toggle auto-sync on/off
 *   anytime or trigger/cancel manual sync on demand.
 * - Tapping a logged-in platform chip syncs that platform individually; tapping an unlogged-in
 *   chip jumps straight to the corresponding "身份码" login tab.
 * - Zero visible WebViews on the pickup page: delegated to [ParcelSilentSyncWebHost] in the
 *   background layer (destroyed immediately upon extraction).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ParcelSilentSyncBar(
  controller: ParcelSilentSyncController,
  onIngestPlatformText: (String, ParcelPlatform) -> Unit,
  onJumpToIdentityTab: (InlineIdentityTab) -> Unit,
  onShowBanner: (String) -> Unit,
) {
  val context = LocalContext.current
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
  val lifecycleOwner = LocalLifecycleOwner.current
  var probeNonce by remember { mutableIntStateOf(0) }
  var autoSyncEnabled by remember { mutableStateOf(ParcelIdentityLauncher.isAutoSyncEnabled(context)) }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) probeNonce++
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val taobaoLoggedIn = remember(probeNonce) {
    ParcelIdentityLauncher.hasSessionCookie(context, ParcelIdentitySlot.CAINIAO_PRIMARY)
  }
  val pddLoggedIn = remember(probeNonce) {
    ParcelIdentityLauncher.hasSessionCookie(context, ParcelIdentitySlot.PINDUODUO)
  }
  val jdLoggedIn = remember(probeNonce) {
    ParcelIdentityLauncher.hasSessionCookie(context, ParcelIdentitySlot.JD)
  }

  val loggedInTargets = remember(jdLoggedIn, taobaoLoggedIn, pddLoggedIn) {
    buildList {
      if (taobaoLoggedIn) add(SilentSyncTarget.TAOBAO)
      if (pddLoggedIn) add(SilentSyncTarget.PDD)
      if (jdLoggedIn) add(SilentSyncTarget.JD)
    }
  }

  var previousLoggedIn by remember { mutableStateOf<Set<SilentSyncTarget>>(emptySet()) }
  var hasCheckedInitialAutoSync by remember { mutableStateOf(false) }

  var syncQueue by remember { mutableStateOf<List<SilentSyncTarget>>(emptyList()) }
  var totalPlanned by remember { mutableIntStateOf(0) }
  var completedSteps by remember { mutableIntStateOf(0) }
  var statusNote by remember { mutableStateOf("") }
  var syncedCount by remember { mutableIntStateOf(0) }
  var completedOkCount by remember { mutableIntStateOf(0) }
  var expiredLoginLabels by remember { mutableStateOf<List<String>>(emptyList()) }
  var captchaLabels by remember { mutableStateOf<List<String>>(emptyList()) }
  var currentRunIsManual by remember { mutableStateOf(false) }

  val activeTarget = controller.activeTarget
  val isSyncing = activeTarget != null

  fun startSync(targets: List<SilentSyncTarget>, manual: Boolean) {
    if (targets.isEmpty() || isSyncing) return
    ParcelSilentSyncDiagnostics.beginRun()
    currentRunIsManual = manual
    syncedCount = 0
    completedOkCount = 0
    expiredLoginLabels = emptyList()
    captchaLabels = emptyList()
    totalPlanned = targets.size
    completedSteps = 0
    controller.activeFinalPath = ""
    controller.activeDocStartOk = false
    controller.activeLastHttpError = ""
    controller.activeLastPageError = ""
    controller.activeLastConsoleError = ""
    controller.activeTarget = targets.first()
    syncQueue = targets.drop(1)
    controller.syncNonce++
  }

  fun cancelSync() {
    controller.activeWebView?.stopLoading()
    controller.activeWebView = null
    syncQueue = emptyList()
    controller.activeTarget = null
    totalPlanned = 0
    completedSteps = 0
    statusNote = "已停止同步"
  }

  fun advanceQueue(
    extractedAny: Boolean,
    completedCleanly: Boolean = true,
    expiredPlatformLabel: String? = null,
    captchaPlatformLabel: String? = null,
  ) {
    if (extractedAny) syncedCount++
    if (completedCleanly) completedOkCount++
    if (!expiredPlatformLabel.isNullOrBlank()) {
      expiredLoginLabels = (expiredLoginLabels + expiredPlatformLabel).distinct()
    }
    if (!captchaPlatformLabel.isNullOrBlank()) {
      captchaLabels = (captchaLabels + captchaPlatformLabel).distinct()
    }
    completedSteps++
    controller.activeWebView?.stopLoading()
    controller.activeWebView = null
    controller.activeFinalPath = ""
    controller.activeDocStartOk = false
    controller.activeLastHttpError = ""
    controller.activeLastPageError = ""
    controller.activeLastConsoleError = ""
    val remaining = syncQueue
    if (remaining.isEmpty()) {
      val finishedCount = syncedCount
      val okCount = completedOkCount
      val expired = expiredLoginLabels
      val captchas = captchaLabels
      val wasManual = currentRunIsManual
      controller.activeTarget = null
      if (okCount > 0) {
        ParcelIdentityLauncher.markSyncedNow(context)
      }
      statusNote = when {
        finishedCount > 0 -> "同步完成 · 新取件码已归入下方列表"
        expired.isNotEmpty() -> "${expired.joinToString("/")}登录态已失效，请在「身份码」页重新登录"
        captchas.isNotEmpty() -> "${captchas.joinToString("/")}需安全验证，请从右上角「⋯ → 打开淘宝校园待取」完成验证"
        okCount == 0 -> "同步超时 · 可点右上角「⋯ → 同步状态诊断」查看原因"
        else -> "已是最新 · 暂无新增待取码"
      }
      if (wasManual || finishedCount > 0 || expired.isNotEmpty() || captchas.isNotEmpty()) {
        onShowBanner(statusNote)
      }
    } else {
      controller.activeTarget = remaining.first()
      syncQueue = remaining.drop(1)
      controller.syncNonce++
    }
  }

  // Smart automatic sync trigger:
  // 1) Initial entry after 650ms transition settle (respects 3-min cooldown)
  // 2) Returning from a fresh login immediately syncs the newly logged-in platform(s)
  LaunchedEffect(probeNonce, autoSyncEnabled, loggedInTargets) {
    val currentSet = loggedInTargets.toSet()
    val newlyLoggedIn = if (hasCheckedInitialAutoSync) {
      loggedInTargets.filter { it !in previousLoggedIn }
    } else {
      emptyList()
    }
    previousLoggedIn = currentSet

    if (!autoSyncEnabled || loggedInTargets.isEmpty() || isSyncing) {
      hasCheckedInitialAutoSync = true
      return@LaunchedEffect
    }

    if (newlyLoggedIn.isNotEmpty()) {
      delay(350L)
      startSync(newlyLoggedIn, manual = false)
      return@LaunchedEffect
    }

    val elapsed = System.currentTimeMillis() - ParcelIdentityLauncher.getLastSyncTimestampMs(context)
    if (!hasCheckedInitialAutoSync) {
      hasCheckedInitialAutoSync = true
      if (elapsed >= AUTO_SYNC_COOLDOWN_MS) {
        delay(650L)
        startSync(loggedInTargets, manual = false)
      }
    } else if (elapsed >= AUTO_SYNC_COOLDOWN_MS) {
      delay(450L)
      startSync(loggedInTargets, manual = false)
    }
  }

  // Serial polling loop for whichever single platform is currently active
  LaunchedEffect(controller.activeTarget, controller.syncNonce) {
    val target = controller.activeTarget ?: return@LaunchedEffect
    statusNote = "正在静默同步${target.label}待取码 (${completedSteps + 1}/${totalPlanned.coerceAtLeast(1)})…"
    val startedAt = System.currentTimeMillis()
    val targetUrl = ParcelIdentityLauncher.getSavedUrl(context, target.slot)
    val targetPath = extractSafeHostPath(targetUrl)
    val cookieKeys = extractSafeCookieKeys(targetUrl)
    val maxAttempts = if (target == SilentSyncTarget.TAOBAO) 45 else 24
    val pollDelayMs = 400L
    var lastDiagJson: JSONObject? = null
    var taobaoScrollPokedOnce = false
    var taobaoReloadedOnce = false
    var done = false

    fun recordDiag(outcome: String, parsedCount: Int, diag: JSONObject? = lastDiagJson) {
      val wv = controller.activeWebView
      val viewDim = if (wv != null) "${wv.width}x${wv.height}" else "0x0"
      ParcelSilentSyncDiagnostics.record(
        platform = target.label,
        outcome = outcome,
        elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
        targetPath = targetPath,
        finalPath = controller.activeFinalPath,
        cookieKeys = cookieKeys,
        viewDim = viewDim,
        docStartOk = controller.activeDocStartOk,
        lastHttpError = controller.activeLastHttpError,
        lastPageError = controller.activeLastPageError,
        lastConsoleError = controller.activeLastConsoleError,
        parsedCount = parsedCount,
        diagJson = diag,
      )
    }

    delay(450L)
    repeat(maxAttempts) { attempt ->
      if (attempt > 0) delay(pollDelayMs)
      val wv = controller.activeWebView ?: return@repeat
      when (target) {
        SilentSyncTarget.JD -> {
          if (controller.activeFinalPath.contains("plogin.m.jd.com", ignoreCase = true)) {
            done = true
            recordDiag("NEEDS_LOGIN", 0)
            advanceQueue(
              extractedAny = false,
              completedCleanly = false,
              expiredPlatformLabel = target.label,
            )
            return@LaunchedEffect
          }
          wv.evaluateJavascript("window.__tguGetJdOrdersJson ? window.__tguGetJdOrdersJson() : ''") { raw ->
            if (done) return@evaluateJavascript
            val jsonText = decodeJsString(raw)
            if (jsonText.startsWith("{")) {
              runCatching {
                val obj = JSONObject(jsonText)
                if (obj.optBoolean("busy", false)) {
                  done = true
                  recordDiag("JD_BUSY", 0)
                  advanceQueue(false)
                } else if (obj.optBoolean("captured", false)) {
                  val arr = obj.optJSONArray("items")
                  var addedCount = 0
                  if (arr != null) {
                    for (i in 0 until arr.length()) {
                      val row = arr.optJSONObject(i) ?: continue
                      val code = row.optString("code").trim()
                      if (code.isNotBlank()) {
                        val station = row.optString("station").trim().ifBlank { "京东驿站" }
                        val name = row.optString("name").trim()
                        onIngestPlatformText("【$station】取件码：$code $name", target.slot.platform)
                        addedCount++
                      }
                    }
                  }
                  done = true
                  recordDiag(if (addedCount > 0) "OK_ADDED" else "OK_EMPTY", addedCount)
                  advanceQueue(extractedAny = addedCount > 0, completedCleanly = true)
                }
              }
            }
          }
        }

        SilentSyncTarget.TAOBAO -> {
          // Ensure extractor helper is installed immediately without waiting for full page onload
          wv.evaluateJavascript(ParcelWebPolicy.buildTaobaoPendingHelperJs(), null)
          wv.evaluateJavascript("window.__tguExtractTaobaoPendingJson ? window.__tguExtractTaobaoPendingJson() : ''") { raw ->
            if (done) return@evaluateJavascript
            val jsonText = decodeJsString(raw)
            if (jsonText.startsWith("{")) {
              runCatching {
                val obj = JSONObject(jsonText)
                val diag = obj.optJSONObject("diag")
                if (diag != null) lastDiagJson = diag
                if (obj.optBoolean("needsLogin", false)) {
                  done = true
                  recordDiag("NEEDS_LOGIN", 0, diag)
                  advanceQueue(
                    extractedAny = false,
                    completedCleanly = false,
                    expiredPlatformLabel = target.label,
                  )
                  return@runCatching
                }
                if (obj.optBoolean("captcha", false)) {
                  done = true
                  recordDiag("CAPTCHA", 0, diag)
                  advanceQueue(
                    extractedAny = false,
                    completedCleanly = false,
                    captchaPlatformLabel = target.label,
                  )
                  return@runCatching
                }
                val ready = obj.optBoolean("ready", false)
                val text = obj.optString("text")
                val parsed = ParcelPickupParser.parseSmsOrClipboard(
                  rawText = text,
                  defaultPlatform = target.slot.platform,
                )
                if (parsed.isNotEmpty()) {
                  onIngestPlatformText(text, target.slot.platform)
                  done = true
                  recordDiag("OK_ADDED", parsed.size, diag)
                  advanceQueue(extractedAny = true, completedCleanly = true)
                } else if (
                  !taobaoScrollPokedOnce &&
                  attempt in 6..10 &&
                  diag != null &&
                  diag.optString("readyState") == "complete" &&
                  !diag.optBoolean("foundContainer", false) &&
                  diag.optInt("mtopItems", 0) == 0
                ) {
                  // Gently poke scroll once to trigger lazy-mounted below-the-fold UniApp blocks.
                  taobaoScrollPokedOnce = true
                  wv.evaluateJavascript("window.__tguTaobaoPokeScroll && window.__tguTaobaoPokeScroll()", null)
                } else if (
                  !taobaoReloadedOnce &&
                  attempt in 14..20 &&
                  diag != null &&
                  diag.optString("readyState") == "complete" &&
                  !diag.optBoolean("foundContainer", false) &&
                  diag.optInt("bodyLen", 0) <= 160 &&
                  diag.optInt("mtopItems", 0) == 0
                ) {
                  // Cold Taobao UniApp load occasionally stalls at the top header (e.g. stale _m_h5_tk
                  // refreshed by gettimestamp); one clean reload mounts the pending list reliably.
                  taobaoReloadedOnce = true
                  wv.reload()
                } else if (ready || attempt >= maxAttempts - 2) {
                  done = true
                  recordDiag(if (ready) "OK_EMPTY" else "TIMEOUT", 0, diag)
                  advanceQueue(extractedAny = false, completedCleanly = ready)
                }
              }
            }
          }
        }

        SilentSyncTarget.PDD -> {
          if (controller.activeFinalPath.contains("/login.html", ignoreCase = true)) {
            done = true
            recordDiag("NEEDS_LOGIN", 0)
            advanceQueue(
              extractedAny = false,
              completedCleanly = false,
              expiredPlatformLabel = target.label,
            )
            return@LaunchedEffect
          }
          wv.evaluateJavascript(ParcelWebPolicy.buildPddPendingExtractorJs(), null)
          wv.evaluateJavascript("window.__tguExtractPddPendingJson ? window.__tguExtractPddPendingJson() : ''") { raw ->
            if (done) return@evaluateJavascript
            val jsonText = decodeJsString(raw)
            if (jsonText.startsWith("{")) {
              runCatching {
                val obj = JSONObject(jsonText)
                val diag = obj.optJSONObject("diag")
                if (diag != null) lastDiagJson = diag
                if (obj.optBoolean("needsLogin", false)) {
                  done = true
                  recordDiag("NEEDS_LOGIN", 0, diag)
                  advanceQueue(
                    extractedAny = false,
                    completedCleanly = false,
                    expiredPlatformLabel = target.label,
                  )
                  return@runCatching
                }
                val ready = obj.optBoolean("ready", false)
                val text = obj.optString("text")
                val parsed = ParcelPickupParser.parseSmsOrClipboard(
                  rawText = text,
                  defaultPlatform = target.slot.platform,
                )
                if (parsed.isNotEmpty()) {
                  onIngestPlatformText(text, target.slot.platform)
                  done = true
                  recordDiag("OK_ADDED", parsed.size, diag)
                  advanceQueue(extractedAny = true, completedCleanly = true)
                } else if (ready || attempt >= maxAttempts - 2) {
                  done = true
                  recordDiag(if (ready) "OK_EMPTY" else "TIMEOUT", 0, diag)
                  advanceQueue(extractedAny = false, completedCleanly = ready)
                }
              }
            }
          }
        }
      }
      if (done) return@LaunchedEffect
    }
    if (!done) {
      recordDiag("TIMEOUT_NO_RESPONSE", 0)
      advanceQueue(extractedAny = false, completedCleanly = false)
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      controller.activeWebView?.apply {
        stopLoading()
        destroy()
      }
      controller.activeWebView = null
      controller.activeTarget = null
    }
  }

  // Smooth rotating icon & pulsing dot animations while syncing
  val infiniteTransition = rememberInfiniteTransition(label = "parcel_sync_motion")
  val syncSpinDeg by infiniteTransition.animateFloat(
    initialValue = 0f,
    targetValue = 360f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 1000, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "sync_icon_spin",
  )
  val pulseAlpha by infiniteTransition.animateFloat(
    initialValue = 0.35f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 650, easing = LinearEasing),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "sync_dot_pulse",
  )
  val animatedProgress by animateFloatAsState(
    targetValue = if (!isSyncing || totalPlanned <= 0) {
      0f
    } else {
      ((completedSteps + 0.35f) / totalPlanned.toFloat()).coerceIn(0.12f, 0.96f)
    },
    animationSpec = tween(durationMillis = 360),
    label = "sync_bar_progress",
  )

  val autoBg by animateColorAsState(
    targetValue = if (autoSyncEnabled) {
      MaterialTheme.colorScheme.secondaryContainer
    } else {
      MaterialTheme.colorScheme.surfaceContainerHigh
    },
    label = "auto_sync_bg",
  )
  val autoFg by animateColorAsState(
    targetValue = if (autoSyncEnabled) {
      MaterialTheme.colorScheme.onSecondaryContainer
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    },
    label = "auto_sync_fg",
  )

  val subtitleText = statusNote.ifBlank {
    val count = loggedInTargets.size
    when {
      count == 0 -> "先在「身份码」登录一次，即可自动同步三平台取件码"
      autoSyncEnabled -> "已登录 $count 个平台 · 进页自动同步，点击平台可单独刷新"
      else -> "已登录 $count 个平台 · 当前仅手动同步"
    }
  }

  TguBentoCard(contentPadding = 14.dp) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = "三平台待取码同步",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          // Compact persisted Auto-Sync Toggle Pill
          Surface(
            shape = CircleShape,
            color = autoBg,
            contentColor = autoFg,
            modifier = Modifier
              .clip(CircleShape)
              .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val next = !autoSyncEnabled
                autoSyncEnabled = next
                ParcelIdentityLauncher.setAutoSyncEnabled(context, next)
                onShowBanner(if (next) "已开启待取码自动同步" else "已切为仅手动同步")
              },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = if (autoSyncEnabled) Icons.Rounded.AutoMode else Icons.Rounded.SyncDisabled,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
              )
              Text(
                text = if (autoSyncEnabled) "自动" else "手动",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
              )
            }
          }
        }
        Spacer(modifier = Modifier.height(2.dp))
        AnimatedContent(
          targetState = subtitleText,
          transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically { it / 3 }) togetherWith
              (fadeOut(tween(160)) + slideOutVertically { -it / 3 })
          },
          label = "sync_status_text",
        ) { line ->
          Text(
            text = line,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Spacer(modifier = Modifier.width(8.dp))
      FilledTonalButton(
        onClick = {
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          if (isSyncing) {
            cancelSync()
          } else if (loggedInTargets.isEmpty()) {
            onShowBanner("请先在「身份码」页登录任意平台")
            onJumpToIdentityTab(InlineIdentityTab.TAOBAO)
          } else {
            startSync(loggedInTargets, manual = true)
          }
        },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
      ) {
        Icon(
          imageVector = if (isSyncing) Icons.Rounded.Stop else Icons.Rounded.Sync,
          contentDescription = null,
          modifier = Modifier
            .size(16.dp)
            .graphicsLayer { rotationZ = if (isSyncing) syncSpinDeg else 0f },
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
          text = if (isSyncing) "停止" else "立即同步",
          style = MaterialTheme.typography.labelMedium,
        )
      }
    }

    AnimatedVisibility(
      visible = isSyncing,
      enter = fadeIn(tween(200)) + expandVertically(tween(220)),
      exit = fadeOut(tween(180)) + shrinkVertically(tween(200)),
    ) {
      Column {
        Spacer(modifier = Modifier.height(10.dp))
        LinearProgressIndicator(
          progress = { animatedProgress },
          modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(CircleShape),
          strokeCap = StrokeCap.Round,
        )
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val chips = listOf(
        Triple("淘宝校园", taobaoLoggedIn, SilentSyncTarget.TAOBAO),
        Triple("拼多多", pddLoggedIn, SilentSyncTarget.PDD),
        Triple("京东校园", jdLoggedIn, SilentSyncTarget.JD),
      )
      chips.forEach { (label, loggedIn, target) ->
        val syncingThis = activeTarget == target
        val chipBg by animateColorAsState(
          targetValue = when {
            syncingThis -> MaterialTheme.colorScheme.primaryContainer
            loggedIn -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
          },
          label = "chip_bg_${target.name}",
        )
        val chipFg by animateColorAsState(
          targetValue = when {
            syncingThis -> MaterialTheme.colorScheme.onPrimaryContainer
            loggedIn -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
          },
          label = "chip_fg_${target.name}",
        )
        val dotColor by animateColorAsState(
          targetValue = when {
            syncingThis -> MaterialTheme.colorScheme.primary
            loggedIn -> semantic.success
            else -> MaterialTheme.colorScheme.outlineVariant
          },
          label = "chip_dot_${target.name}",
        )
        Surface(
          shape = CircleShape,
          color = chipBg,
          contentColor = chipFg,
          modifier = Modifier
            .weight(1f)
            .clip(CircleShape)
            .clickable {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              if (!loggedIn) {
                onJumpToIdentityTab(target.identityTab)
              } else if (!isSyncing) {
                startSync(listOf(target), manual = true)
              }
            },
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
          ) {
            Box(
              modifier = Modifier
                .size(6.dp)
                .graphicsLayer { alpha = if (syncingThis) pulseAlpha else 1f }
                .clip(CircleShape)
                .background(dotColor),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
              text = when {
                syncingThis -> "${target.label}同步中"
                loggedIn -> label
                else -> "$label·去登录"
              },
              style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (syncingThis) FontWeight.Bold else FontWeight.Medium,
              ),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

private fun extractSafeHostPath(url: String): String = runCatching {
  if (url.isBlank()) return ""
  val u = Uri.parse(url)
  "${u.host.orEmpty()}${u.path.orEmpty()}"
}.getOrDefault("")

private fun extractSafeCookieKeys(url: String): String = runCatching {
  val raw = CookieManager.getInstance().getCookie(url).orEmpty()
  if (raw.isBlank()) return ""
  val known = listOf("cookie2", "_m_h5_tk", "_tb_token_", "unb", "csg", "sg", "PDDAccessToken", "pdd_user_id", "pt_key", "pt_pin")
  known.filter { k -> raw.contains("$k=") }.joinToString(",")
}.getOrDefault("")

private fun decodeJsString(raw: String?): String {
  if (raw.isNullOrBlank() || raw == "null") return ""
  return runCatching { JSONObject("{\"v\":$raw}").optString("v") }.getOrDefault(raw.trim('"'))
}
