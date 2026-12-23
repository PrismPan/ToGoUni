package com.togouni.app.parcel

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.togouni.connector.parcel.ParcelWebPolicy
import com.togouni.core.designsystem.theme.TguTheme
import com.togouni.core.designsystem.theme.TguThemeMode
import kotlinx.coroutines.launch

/**
 * Isolated official H5 WebView container for Cainiao / Taobao / Pinduoduo / JD identity codes.
 * - Blocks forced shopping-app launch schemes (tbopen/pinduoduo/openapp.jdmobile/intent).
 * - Injects same-origin proxy shims at DOCUMENT_START via AndroidX WebKit before page scripts run.
 * - Temporarily boosts screen brightness for barcode scanning and honors FLAG_SECURE.
 * - Supports in-place target=_blank handling, full-page login fallback, and per-site cookie clearing.
 */
class ParcelWebIdentityActivity : ComponentActivity() {

  private var previousBrightness: Float = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE

  @OptIn(ExperimentalMaterial3Api::class)
  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "快递官方身份码" }
    val targetUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
    val loginUrl = intent.getStringExtra(EXTRA_LOGIN_URL).orEmpty()
    val appPackage = intent.getStringExtra(EXTRA_APP_PACKAGE).orEmpty()
    val appDeepLink = intent.getStringExtra(EXTRA_APP_DEEP_LINK).orEmpty()
    val cookieDomains = intent.getStringArrayListExtra(EXTRA_COOKIE_DOMAINS).orEmpty()
    val antiScreenshot = intent.getBooleanExtra(EXTRA_ANTI_SCREENSHOT, true)
    val boostBrightness = intent.getBooleanExtra(EXTRA_BOOST_BRIGHTNESS, true)
    val sameOriginFrom = intent.getStringExtra(EXTRA_SAME_ORIGIN_FROM).orEmpty()
    val sameOriginTo = intent.getStringExtra(EXTRA_SAME_ORIGIN_TO).orEmpty()

    if (antiScreenshot) {
      window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    if (boostBrightness) {
      val lp = window.attributes
      previousBrightness = lp.screenBrightness
      lp.screenBrightness = 0.92f
      window.attributes = lp
    }

    if (targetUrl.isBlank()) {
      finish()
      return
    }

    setContent {
      TguTheme(themeMode = TguThemeMode.SYSTEM) {
        ParcelWebIdentityContent(
          title = title,
          targetUrl = targetUrl,
          loginUrl = loginUrl,
          appPackage = appPackage,
          appDeepLink = appDeepLink,
          cookieDomains = cookieDomains,
          sameOriginFrom = sameOriginFrom,
          sameOriginTo = sameOriginTo,
          onOpenOfficialApp = { openOfficialApp(appPackage, appDeepLink) },
          onClose = { finish() },
        )
      }
    }
  }

  override fun onDestroy() {
    val lp = window.attributes
    lp.screenBrightness = previousBrightness
    window.attributes = lp
    super.onDestroy()
  }

  private fun openOfficialApp(appPackage: String, appDeepLink: String): Boolean {
    if (appDeepLink.isNotBlank()) {
      val deepOk = runCatching {
        startActivity(
          Intent(Intent.ACTION_VIEW, Uri.parse(appDeepLink)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          },
        )
        true
      }.getOrDefault(false)
      if (deepOk) return true
    }
    if (appPackage.isNotBlank()) {
      val launch = packageManager.getLaunchIntentForPackage(appPackage)
      if (launch != null) {
        return runCatching {
          startActivity(launch)
          true
        }.getOrDefault(false)
      }
    }
    return false
  }

  companion object {
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_URL = "extra_url"
    const val EXTRA_LOGIN_URL = "extra_login_url"
    const val EXTRA_APP_PACKAGE = "extra_app_package"
    const val EXTRA_APP_DEEP_LINK = "extra_app_deep_link"
    const val EXTRA_COOKIE_DOMAINS = "extra_cookie_domains"
    const val EXTRA_ANTI_SCREENSHOT = "extra_anti_screenshot"
    const val EXTRA_BOOST_BRIGHTNESS = "extra_boost_brightness"
    const val EXTRA_SAME_ORIGIN_FROM = "extra_same_origin_from"
    const val EXTRA_SAME_ORIGIN_TO = "extra_same_origin_to"

    fun createIntent(
      context: Context,
      title: String,
      url: String,
      loginUrl: String = "",
      appPackage: String = "",
      appDeepLink: String = "",
      cookieDomains: List<String> = emptyList(),
      antiScreenshot: Boolean = true,
      boostBrightness: Boolean = true,
      sameOriginFrom: String = "",
      sameOriginTo: String = "",
    ): Intent = Intent(context, ParcelWebIdentityActivity::class.java).apply {
      putExtra(EXTRA_TITLE, title)
      putExtra(EXTRA_URL, url)
      putExtra(EXTRA_LOGIN_URL, loginUrl)
      putExtra(EXTRA_APP_PACKAGE, appPackage)
      putExtra(EXTRA_APP_DEEP_LINK, appDeepLink)
      putStringArrayListExtra(EXTRA_COOKIE_DOMAINS, ArrayList(cookieDomains))
      putExtra(EXTRA_ANTI_SCREENSHOT, antiScreenshot)
      putExtra(EXTRA_BOOST_BRIGHTNESS, boostBrightness)
      putExtra(EXTRA_SAME_ORIGIN_FROM, sameOriginFrom)
      putExtra(EXTRA_SAME_ORIGIN_TO, sameOriginTo)
    }

    /** Clears cookies only for the specified platform domains without disturbing other sites. */
    fun clearPlatformCookies(domains: List<String>) {
      val cm = CookieManager.getInstance()
      domains.forEach { domain ->
        val cleanDomain = domain.trim().removePrefix(".")
        if (cleanDomain.isBlank()) return@forEach
        val url = "https://$cleanDomain/"
        val rawCookies = cm.getCookie(url).orEmpty()
        rawCookies.split(';').forEach { pair ->
          val name = pair.substringBefore('=').trim()
          if (name.isNotEmpty()) {
            cm.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
            cm.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Domain=.$cleanDomain; Path=/")
          }
        }
      }
      cm.flush()
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ParcelWebIdentityContent(
  title: String,
  targetUrl: String,
  loginUrl: String,
  appPackage: String,
  appDeepLink: String,
  cookieDomains: List<String>,
  sameOriginFrom: String,
  sameOriginTo: String,
  onOpenOfficialApp: () -> Boolean,
  onClose: () -> Unit,
) {
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var progress by remember { mutableIntStateOf(0) }
  var showOverflow by remember { mutableStateOf(false) }
  var showDiagDialog by remember { mutableStateOf(false) }
  var currentPath by remember {
    mutableStateOf(
      runCatching {
        val u = Uri.parse(targetUrl)
        "${u.host.orEmpty()}${u.path.orEmpty()}"
      }.getOrDefault(""),
    )
  }
  var docStartInstalled by remember { mutableStateOf(false) }
  var blockedSchemeCount by remember { mutableIntStateOf(0) }
  var domSummary by remember { mutableStateOf("检测中…") }
  var lastHttpError by remember { mutableStateOf("无") }
  var lastPageError by remember { mutableStateOf("无") }
  var lastJsError by remember { mutableStateOf("无") }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()

  val shimJs = remember(sameOriginFrom, sameOriginTo) {
    if (sameOriginFrom.isNotBlank() && sameOriginTo.isNotBlank()) {
      ParcelWebPolicy.buildSameOriginShimJs(sameOriginFrom, sameOriginTo)
    } else {
      ""
    }
  }

  BackHandler {
    val wv = webViewRef
    if (wv != null && wv.canGoBack()) {
      wv.goBack()
    } else {
      onClose()
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      webViewRef?.apply {
        stopLoading()
        destroy()
      }
      webViewRef = null
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        },
        navigationIcon = {
          IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
          }
        },
        actions = {
          val resolvedLoginUrl = remember(loginUrl, targetUrl) {
            when {
              loginUrl.isBlank() -> ""
              loginUrl.contains("?") -> loginUrl
              else -> "$loginUrl?redirectURL=${Uri.encode(targetUrl)}"
            }
          }
          if (resolvedLoginUrl.isNotBlank()) {
            TextButton(onClick = { webViewRef?.loadUrl(resolvedLoginUrl) }) {
              Text("登录")
            }
          }
          IconButton(onClick = { webViewRef?.reload() }) {
            Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
          }
          Box {
            IconButton(onClick = { showOverflow = true }) {
              Icon(Icons.Rounded.MoreVert, contentDescription = "更多操作")
            }
            DropdownMenu(
              expanded = showOverflow,
              onDismissRequest = { showOverflow = false },
            ) {
              if (resolvedLoginUrl.isNotBlank()) {
                DropdownMenuItem(
                  text = { Text("整页登录（登录后自动返回）") },
                  leadingIcon = {
                    Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                  },
                  onClick = {
                    showOverflow = false
                    webViewRef?.loadUrl(resolvedLoginUrl)
                  },
                )
              }
              if (appPackage.isNotBlank() || appDeepLink.isNotBlank()) {
                DropdownMenuItem(
                  text = { Text("在官方 App 打开") },
                  leadingIcon = {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                  },
                  onClick = {
                    showOverflow = false
                    if (!onOpenOfficialApp()) {
                      scope.launch { snackbarHostState.showSnackbar("未检测到对应的官方 App") }
                    }
                  },
                )
              }
              if (cookieDomains.isNotEmpty()) {
                DropdownMenuItem(
                  text = { Text("清除当前平台登录态") },
                  leadingIcon = {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                  },
                  onClick = {
                    showOverflow = false
                    ParcelWebIdentityActivity.clearPlatformCookies(cookieDomains)
                    webViewRef?.loadUrl(targetUrl)
                    scope.launch { snackbarHostState.showSnackbar("已清除当前平台 Cookie，不影响其他平台") }
                  },
                )
              }
              DropdownMenuItem(
                text = { Text("页面状态诊断") },
                leadingIcon = {
                  Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                onClick = {
                  showOverflow = false
                  domSummary = "检测中…"
                  val wv = webViewRef
                  val viewDim = if (wv != null) "${wv.width}x${wv.height}" else "0x0"
                  val cmRaw = runCatching { CookieManager.getInstance().getCookie(targetUrl).orEmpty() }.getOrDefault("")
                  val cookieFlags = buildList {
                    if (cmRaw.contains("cookie2=")) add("cookie2")
                    if (cmRaw.contains("_m_h5_tk=")) add("_m_h5_tk")
                    if (cmRaw.contains("_tb_token_=")) add("_tb_token_")
                    if (cmRaw.contains("PDDAccessToken=")) add("pdd_token")
                    if (cmRaw.contains("pt_key=")) add("pt_key")
                    if (cmRaw.contains("pt_pin=")) add("pt_pin")
                  }.joinToString(",").ifEmpty { "无" }
                  wv?.evaluateJavascript(
                    "(function(){var b=document.body;var t=b?(b.innerText||'').trim().length:0;return document.readyState+' | 视口:'+window.innerWidth+'x'+window.innerHeight+' | 文本:'+t+'字 | img:'+document.images.length+' canvas:'+document.querySelectorAll('canvas').length+' svg:'+document.querySelectorAll('svg').length+' | 改写:'+(window.__tguRewriteCount||0)+'次 | rej:'+(window.__tguLastRej||'无');})()",
                  ) { raw ->
                    domSummary = "View:$viewDim | Cookie[$cookieFlags] | " + raw?.trim('"').orEmpty().ifBlank { "无法读取" }
                  }
                  showDiagDialog = true
                },
              )
            }
          }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { padding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding),
    ) {
      AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
          WebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              databaseEnabled = true
              loadsImagesAutomatically = true
              blockNetworkImage = false
              useWideViewPort = true
              loadWithOverviewMode = true
              textZoom = 100
              builtInZoomControls = false
              displayZoomControls = false
              mediaPlaybackRequiresUserGesture = false
              // Keep target=_blank and window.open inside the same WebView so login/SMS popups preserve cookies
              setSupportMultipleWindows(false)
              javaScriptCanOpenWindowsAutomatically = true
              allowContentAccess = true
              allowFileAccess = false
              // Allow HTTPS pages to render legacy HTTP CDN barcode/QR images
              val isPdd = targetUrl.contains("pinduoduo", ignoreCase = true)
              mixedContentMode = if (isPdd) {
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
              } else {
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
              }
              cacheMode = WebSettings.LOAD_DEFAULT
              // Keep default Android WebView UA for Taobao & JD; only clean UA for PDD
              if (isPdd) {
                userAgentString = userAgentString
                  .replace("; wv)", ")")
                  .replace("Version/4.0 ", "")
              }
            }
            val webView = this
            CookieManager.getInstance().apply {
              setAcceptCookie(true)
              setAcceptThirdPartyCookies(webView, true)
            }
            val diagRejectionJs = """
              (function(){if(window.__tguRejHooked)return;window.__tguRejHooked=true;
              window.addEventListener('unhandledrejection',function(e){
                try{var r=e&&e.reason;if(!r)return;
                var c=Array.isArray(r.ret)?r.ret.join(','):(r.ret||r.code||r.errorCode||'');
                var m=r.message||r.msg||r.errorMsg||'';
                var s=(c&&m&&String(m).indexOf(String(c))<0)?(c+':'+m):(c||m||r.name||typeof r);
                window.__tguLastRej=String(s).replace(/https?:\/\/\S+/g,'[u]').replace(/\d{5,}/g,'***').slice(0,80);
                }catch(_){}});})();
            """.trimIndent()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
              runCatching {
                WebViewCompat.addDocumentStartJavaScript(webView, diagRejectionJs, setOf("*"))
                if (shimJs.isNotEmpty()) {
                  WebViewCompat.addDocumentStartJavaScript(webView, shimJs, setOf("*"))
                  docStartInstalled = true
                }
              }
            }
            webViewClient = object : WebViewClient() {
              override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
              ): Boolean {
                val url = request?.url?.toString().orEmpty()
                if (ParcelWebPolicy.shouldBlockExternalScheme(url)) {
                  blockedSchemeCount += 1
                  return true
                }
                return false
              }

              override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val path = runCatching {
                  val u = Uri.parse(url.orEmpty())
                  "${u.host.orEmpty()}${u.path.orEmpty()}"
                }.getOrDefault("")
                if (path.isNotBlank()) currentPath = path
                if (shimJs.isNotEmpty() && !docStartInstalled) {
                  view?.evaluateJavascript(shimJs, null)
                }
              }

              override fun onPageFinished(view: WebView?, url: String?) {
                if (shimJs.isNotEmpty() && !docStartInstalled) {
                  view?.evaluateJavascript(shimJs, null)
                }
                val finished = url.orEmpty()
                when {
                  finished.contains("taobao", ignoreCase = true) ->
                    view?.evaluateJavascript(ParcelWebPolicy.buildTaobaoIdentityHelperJs(), null)
                  finished.contains("/identityCode", ignoreCase = true) ->
                    view?.evaluateJavascript(ParcelWebPolicy.buildJdIdentityProjectionJs(), null)
                  finished.contains("/login.html", ignoreCase = true) ->
                    view?.evaluateJavascript(ParcelWebPolicy.buildPddQrLoginJs(), null)
                }
                CookieManager.getInstance().flush()
              }

              override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
              ) {
                val host = request?.url?.host.orEmpty()
                val code = errorResponse?.statusCode ?: 0
                if (code >= 400) {
                  val scopeTag = if (request?.isForMainFrame == true) "主页面" else "子资源"
                  lastHttpError = "$scopeTag HTTP $code ($host)"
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
                  lastPageError = "错误码 $code ($host)"
                }
              }
            }
            webChromeClient = object : WebChromeClient() {
              override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress = newProgress
              }

              override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                val rawMsg = consoleMessage?.message().orEmpty()
                if (rawMsg.startsWith("__TGU_PDD_QR_SAVE__:")) {
                  val b64 = rawMsg.removePrefix("__TGU_PDD_QR_SAVE__:")
                  ParcelIdentityLauncher.savePddQrAndOpenScanner(context, b64) { toast ->
                    scope.launch { snackbarHostState.showSnackbar(toast) }
                  }
                  return true
                }
                if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                  val safeMsg = rawMsg
                    .replace(Regex("https?://\\S+"), "[url]")
                    .replace(Regex("\\d{5,}"), "***")
                    .take(64)
                  lastJsError = "L${consoleMessage.lineNumber()}: $safeMsg"
                }
                return false
              }

              override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
              ): Boolean {
                val href = view?.hitTestResult?.extra
                if (!href.isNullOrBlank() && !ParcelWebPolicy.shouldBlockExternalScheme(href)) {
                  view.loadUrl(href)
                  return false
                }
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val temp = WebView(ctx).apply {
                  webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                      val nextUrl = req?.url?.toString().orEmpty()
                      if (nextUrl.isNotBlank() && !ParcelWebPolicy.shouldBlockExternalScheme(nextUrl)) {
                        webView.loadUrl(nextUrl)
                      }
                      v?.destroy()
                      return true
                    }
                  }
                }
                transport.webView = temp
                resultMsg.sendToTarget()
                return true
              }
            }
            loadUrl(targetUrl)
            webViewRef = this
          }
        },
      )
      if (progress in 1..99) {
        LinearProgressIndicator(
          progress = { progress / 100f },
          modifier = Modifier
            .fillMaxWidth()
            .height(2.dp)
            .align(Alignment.TopCenter),
        )
      }
    }
  }

  if (showDiagDialog) {
    AlertDialog(
      onDismissRequest = { showDiagDialog = false },
      title = { Text("页面状态诊断（脱敏）") },
      text = {
        Text(
          buildString {
            appendLine("当前路径：${currentPath.ifBlank { "未知" }}")
            appendLine("加载进度：$progress%")
            appendLine("DOM 状态：$domSummary")
            appendLine("Document-Start 改路：${if (shimJs.isEmpty()) "未启用" else if (docStartInstalled) "已生效" else "降级模式"}")
            appendLine("拦截拉端跳转：${blockedSchemeCount} 次")
            appendLine("最近 HTTP 异常：$lastHttpError")
            appendLine("最近页面错误：$lastPageError")
            append("最近脚本异常：$lastJsError")
          },
        )
      },
      confirmButton = {
        TextButton(onClick = { showDiagDialog = false }) {
          Text("关闭")
        }
      },
    )
  }
}
