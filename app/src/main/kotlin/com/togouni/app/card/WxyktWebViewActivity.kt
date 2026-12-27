package com.togouni.app.card

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.togouni.app.ToGoUniApplication
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguMochiRoot
import com.togouni.core.designsystem.theme.TguThemeMode
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.mochiEnableEdgeToEdge

/**
 * Lightweight token-authenticated WebView sandbox covering all long-tail wxykt.tiangong.edu.cn
 * functions (card recharge 401, loss/unloss, password change, bank card bind, full portal).
 */
class WxyktWebViewActivity : ComponentActivity() {

  private var webView: WebView? = null

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    mochiEnableEdgeToEdge()
    super.onCreate(savedInstanceState)

    val titleText = intent.getStringExtra(EXTRA_TITLE) ?: "校园一卡通服务"
    val targetUrl = intent.getStringExtra(EXTRA_URL)
    val postHtml = intent.getStringExtra(EXTRA_POST_HTML)
    val baseUrl = intent.getStringExtra(EXTRA_BASE_URL) ?: "http://wxykt.tiangong.edu.cn/"
    if (targetUrl.isNullOrBlank() && postHtml.isNullOrBlank()) return finish()

    val isElectricityCashier = !postHtml.isNullOrBlank()
    setResult(RESULT_OK)
    val prefsStore = (application as ToGoUniApplication).container.preferencesStore

    setContent {
      val prefs by prefsStore.preferences.collectAsStateWithLifecycle(initialValue = TguAppPreferences())
      BackHandler {
        val current = webView
        if (current != null && current.canGoBack()) {
          current.goBack()
        } else {
          finish()
        }
      }
      TguMochiRoot(
        themeMode = TguThemeMode.fromKey(prefs.themeModeKey),
        pureBlackDark = prefs.pureBlackDark,
        performanceTier = VisualPerformanceTier.fromKey(prefs.visualPerformanceTierKey),
        enableThemeReveal = false,
      ) {
        var progress by remember { mutableIntStateOf(0) }
        Column(
          modifier = Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground())
            .navigationBarsPadding(),
        ) {
          MochiTitleBar(
            title = titleText,
            modifier = Modifier.zIndex(1f),
            navigationIcon = {
              MochiBarIconButton(onClick = { finish() }) {
                TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭")
              }
            },
            actions = {
              if (isElectricityCashier) {
                MochiBarButton(
                  text = "去微信",
                  onClick = { launchWeChatApp(this@WxyktWebViewActivity) },
                )
              }
            },
          )
          if (isElectricityCashier) {
            MochiSurface(
              shape = MochiRoundedRectangle(0.dp),
              color = MochiTheme.colorScheme.secondaryContainer,
              contentColor = MochiTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "支持直接使用校园卡余额支付；如需使用微信支付，因校方仅支持在微信内完成付款，请点右上角「去微信」",
                style = MochiTheme.textStyles.labelSmall,
                color = MochiTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 14.dp, vertical = 6.dp),
              )
            }
          }
          if (progress in 1..99) {
            MochiWavyProgressBar(
              progress = progress / 100f,
              active = false,
              amplitude = 0.dp,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          // Isolate WebView inside solid materials scope so Vulkan Backdrop never captures native layers.
          MochiMaterialsScope(MochiMaterials()) {
            AndroidView(
              modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
              factory = { ctx ->
                WebView(ctx).apply {
                  webView = this
                  layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                  )
                  setLayerType(View.LAYER_TYPE_HARDWARE, null)
                  CookieManager.getInstance().setAcceptCookie(true)
                  CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                  settings.javaScriptEnabled = true
                  settings.domStorageEnabled = true
                  settings.allowFileAccess = false
                  settings.allowContentAccess = false
                  settings.useWideViewPort = true
                  settings.loadWithOverviewMode = true
                  settings.textZoom = 100
                  settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                  webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                      progress = newProgress
                    }
                  }
                  webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                      view: WebView?,
                      request: WebResourceRequest?,
                    ): Boolean {
                      val uri = request?.url ?: return false
                      val urlStr = uri.toString()
                      val scheme = uri.scheme?.lowercase().orEmpty()
                      // Sanitize duplicate `bearer ` prefix and `pc` agentType on `/payment/` redirects
                      // so cashier SPA never sends `synjones-auth: bearer bearer <jwt>` or `synAccessSource=pc`
                      // (both trigger HTTP 401 `服务大厅未授权(1)` on `/blade-pay/pay`).
                      if (uri.host.equals("wxykt.tiangong.edu.cn", ignoreCase = true) &&
                        uri.path?.startsWith("/payment", ignoreCase = true) == true
                      ) {
                        val isPcCashier = uri.path.equals("/payment-pc", ignoreCase = true) ||
                          uri.path?.startsWith("/payment-pc/", ignoreCase = true) == true
                        val rawAuth = uri.getQueryParameter("synjones-auth")
                        val rawTok = uri.getQueryParameter("token")
                        val rawAgent = uri.getQueryParameter("wxAgentType")
                        val rawSrc = uri.getQueryParameter("synAccessSource")
                        val frag = uri.encodedFragment.orEmpty()
                        val hasDupBearer = rawAuth?.trim()?.startsWith("bearer ", ignoreCase = true) == true ||
                          rawTok?.trim()?.startsWith("bearer ", ignoreCase = true) == true ||
                          frag.contains("bearer%20", ignoreCase = true) ||
                          frag.contains("bearer+", ignoreCase = true)
                        val needsNonPcSource = isPcCashier ||
                          rawAgent.isNullOrBlank() ||
                          rawAgent.equals("pc", ignoreCase = true) ||
                          rawSrc.isNullOrBlank() ||
                          rawSrc.equals("pc", ignoreCase = true) ||
                          frag.contains("wxAgentType=pc", ignoreCase = true) ||
                          frag.contains("synAccessSource=pc", ignoreCase = true)
                        if (hasDupBearer || needsNonPcSource) {
                          val cleaned = sanitizePaymentRedirectUri(uri)
                          view?.loadUrl(cleaned)
                          return true
                        }
                      }
                      // WeChat H5 Pay requires the merchant Referer header inside Android WebView.
                      val host = uri.host?.lowercase().orEmpty()
                      if (host == "wx.tenpay.com" || host.endsWith(".wx.tenpay.com")) {
                        val existingReferer = request.requestHeaders?.entries
                          ?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                        if (existingReferer.isNullOrBlank()) {
                          view?.loadUrl(urlStr, mapOf("Referer" to "http://wxykt.tiangong.edu.cn/"))
                          return true
                        }
                        return false
                      }
                      if (scheme == "intent") {
                        runCatching {
                          val parsedIntent = Intent.parseUri(urlStr, Intent.URI_INTENT_SCHEME).apply {
                            component = null
                            selector = null
                            addCategory(Intent.CATEGORY_BROWSABLE)
                          }
                          val targetScheme = parsedIntent.data?.scheme?.lowercase().orEmpty()
                          val targetPkg = parsedIntent.`package`
                          val targetAction = parsedIntent.action
                          val schemeAllowed = targetScheme in ALLOWED_PAYMENT_SCHEMES
                          val packageAllowed = targetPkg == null || targetPkg in ALLOWED_PAYMENT_PACKAGES
                          val actionAllowed = targetAction == null || targetAction == Intent.ACTION_VIEW
                          if (schemeAllowed && packageAllowed && actionAllowed) {
                            startActivity(parsedIntent)
                          }
                        }
                        return true
                      }
                      if (scheme != "http" && scheme != "https") {
                        if (scheme in ALLOWED_PAYMENT_SCHEMES) {
                          runCatching {
                            startActivity(
                              Intent(Intent.ACTION_VIEW, uri).apply {
                                addCategory(Intent.CATEGORY_BROWSABLE)
                              },
                            )
                          }
                        }
                        return true
                      }
                      return false
                    }

                    override fun onPageStarted(
                      view: WebView?,
                      url: String?,
                      favicon: android.graphics.Bitmap?,
                    ) {
                      super.onPageStarted(view, url, favicon)
                      val parsedPageUri = url?.let { runCatching { Uri.parse(it) }.getOrNull() }
                      val isWxyktPaymentPage = parsedPageUri?.host.equals("wxykt.tiangong.edu.cn", ignoreCase = true) &&
                        parsedPageUri?.path?.startsWith("/payment", ignoreCase = true) == true
                      if (isWxyktPaymentPage) {
                        view?.evaluateJavascript(
                          """
                          (function() {
                            try {
                              var a = sessionStorage.getItem('agentType');
                              if (!a || a.toLowerCase() === 'pc') {
                                sessionStorage.setItem('agentType', 'h5');
                              }
                              sessionStorage.removeItem('synjonesAgent');
                              var t = sessionStorage.getItem('access_token');
                              if (t && /^bearer\s+/i.test(t.trim())) {
                                sessionStorage.setItem('access_token', t.trim().replace(/^(bearer\s+)+/i, ''));
                              }
                            } catch (e) {}
                          })();
                          """.trimIndent(),
                          null,
                        )
                      }
                    }
                  }
                  if (!postHtml.isNullOrBlank()) {
                    loadDataWithBaseURL(baseUrl, postHtml, "text/html", "UTF-8", baseUrl)
                  } else if (!targetUrl.isNullOrBlank()) {
                    loadUrl(targetUrl)
                  }
                }
              },
            )
          }
        }
      }
    }
  }

  override fun onDestroy() {
    webView?.let { wv ->
      runCatching {
        wv.stopLoading()
        wv.webViewClient = WebViewClient()
        wv.webChromeClient = null
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.removeAllViews()
        wv.destroy()
      }
    }
    webView = null
    super.onDestroy()
  }

  companion object {
    private const val EXTRA_TITLE = "extra_title"
    private const val EXTRA_URL = "extra_url"
    private const val EXTRA_POST_HTML = "extra_post_html"
    private const val EXTRA_BASE_URL = "extra_base_url"
    private val ALLOWED_PAYMENT_SCHEMES = setOf("alipays", "alipay", "weixin", "weixinpay")
    private val ALLOWED_PAYMENT_PACKAGES = setOf("com.eg.android.AlipayGphone", "com.tencent.mm")

    fun launch(context: Context, title: String, url: String) {
      context.startActivity(createUrlIntent(context, title, url))
    }

    fun createUrlIntent(context: Context, title: String, url: String): Intent =
      Intent(context, WxyktWebViewActivity::class.java).apply {
        putExtra(EXTRA_TITLE, title)
        putExtra(EXTRA_URL, url)
      }

    fun createPostHtmlIntent(
      context: Context,
      title: String,
      baseUrl: String,
      postHtml: String,
    ): Intent = Intent(context, WxyktWebViewActivity::class.java).apply {
      putExtra(EXTRA_TITLE, title)
      putExtra(EXTRA_BASE_URL, baseUrl)
      putExtra(EXTRA_POST_HTML, postHtml)
    }

    fun launchWeChatApp(context: Context): Boolean {
      val pm = context.packageManager
      val launchIntent = pm.getLaunchIntentForPackage("com.tencent.mm")
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("weixin://"))
      return runCatching {
        context.startActivity(launchIntent)
        true
      }.getOrDefault(false)
    }

    fun launchAlipayCardRecharge(context: Context): Boolean {
      val schemeUri = Uri.parse(com.togouni.connector.wxykt.WxyktClient.ALIPAY_CARD_RECHARGE_SCHEME)
      val intent = Intent(Intent.ACTION_VIEW, schemeUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      return runCatching {
        context.startActivity(intent)
        true
      }.getOrDefault(false)
    }

    private fun normalizeMobileAgent(raw: String?): String {
      val trimmed = raw?.trim().orEmpty()
      return if (trimmed.isBlank() || trimmed.equals("pc", ignoreCase = true)) "h5" else trimmed
    }

    private fun sanitizePaymentRedirectUri(uri: Uri): String {
      val preferredAgent = normalizeMobileAgent(
        uri.getQueryParameter("wxAgentType")?.takeUnless { it.equals("pc", ignoreCase = true) }
          ?: uri.getQueryParameter("synAccessSource"),
      )
      val builder = uri.buildUpon().clearQuery()
      val path = uri.path.orEmpty()
      if (path.equals("/payment-pc", ignoreCase = true) || path.startsWith("/payment-pc/", ignoreCase = true)) {
        val suffix = path.substring("/payment-pc".length).trimStart('/')
        builder.path(if (suffix.isEmpty()) "/payment/" else "/payment/$suffix")
      }
      var hasWxAgentType = false
      var hasSynAccessSource = false
      uri.queryParameterNames.forEach { name ->
        val raw = uri.getQueryParameter(name)
        when {
          name.equals("synjones-auth", ignoreCase = true) ||
            name.equals("token", ignoreCase = true) -> {
            var v = raw.orEmpty().trim()
            while (v.startsWith("bearer ", ignoreCase = true)) {
              v = v.substring(7).trimStart()
            }
            builder.appendQueryParameter(name, v)
          }
          name.equals("wxAgentType", ignoreCase = true) -> {
            builder.appendQueryParameter(name, normalizeMobileAgent(raw))
            hasWxAgentType = true
          }
          name.equals("synAccessSource", ignoreCase = true) -> {
            builder.appendQueryParameter(name, normalizeMobileAgent(raw))
            hasSynAccessSource = true
          }
          else -> {
            builder.appendQueryParameter(name, raw.orEmpty())
          }
        }
      }
      if (!hasWxAgentType) builder.appendQueryParameter("wxAgentType", preferredAgent)
      if (!hasSynAccessSource) builder.appendQueryParameter("synAccessSource", preferredAgent)
      val rawFrag = uri.encodedFragment
      if (!rawFrag.isNullOrBlank() && rawFrag.contains('?')) {
        val cleanedFrag = rawFrag
          .replace(Regex("""(?i)(synjones-auth|token)=(?:bearer(?:%20|\+))+"""), "$1=")
          .replace(Regex("""(?i)wxAgentType=pc(?=&|$)"""), "wxAgentType=$preferredAgent")
          .replace(Regex("""(?i)synAccessSource=pc(?=&|$)"""), "synAccessSource=$preferredAgent")
        builder.encodedFragment(cleanedFrag)
      }
      return builder.build().toString()
    }
  }
}
