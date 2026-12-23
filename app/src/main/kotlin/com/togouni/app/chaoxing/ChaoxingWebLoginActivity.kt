package com.togouni.app.chaoxing

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.togouni.core.designsystem.theme.TguTheme

/**
 * Isolated official Chaoxing mobile/SSO web login container.
 * Captures authenticated chaoxing.com session cookies (UID + vc3/_d) without storing passwords
 * or bypassing school SSO / security challenges.
 */
class ChaoxingWebLoginActivity : ComponentActivity() {

  private var delivered = false
  private var webView: WebView? = null

  @OptIn(ExperimentalMaterial3Api::class)
  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    clearChaoxingWebCookies()

    setContent {
      BackHandler {
        val current = webView
        if (current != null && current.canGoBack()) {
          current.goBack()
        } else {
          finish()
        }
      }
      var loadProgress by remember { mutableIntStateOf(0) }
      var statusHint by remember { mutableStateOf("请完成学习通或天工大统一身份认证登录") }

      TguTheme {
        Scaffold(
          topBar = {
            TopAppBar(
              title = {
                Column {
                  Text("学习通网页登录", style = MaterialTheme.typography.titleMedium)
                  Text(
                    text = statusHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              },
              navigationIcon = {
                IconButton(onClick = { finish() }) {
                  Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                }
              },
              actions = {
                TextButton(
                  onClick = {
                    val captured = collectChaoxingCookies()
                    if (hasAuthCookiePair(captured)) {
                      deliverCookiesAndFinish(captured)
                    } else {
                      statusHint = "尚未检测到登录态，请先完成页面登录"
                    }
                  },
                ) {
                  Text("已完成")
                }
              },
            )
          },
        ) { innerPadding ->
          Column(
            modifier = Modifier
              .fillMaxSize()
              .padding(innerPadding),
          ) {
            if (loadProgress in 1..99) {
              LinearProgressIndicator(
                progress = { loadProgress / 100f },
                modifier = Modifier.fillMaxWidth(),
              )
            }
            AndroidView(
              modifier = Modifier.fillMaxSize(),
              factory = { ctx ->
                WebView(ctx).apply {
                  webView = this
                  settings.javaScriptEnabled = true
                  settings.domStorageEnabled = true
                  settings.allowFileAccess = false
                  settings.allowContentAccess = false
                  settings.useWideViewPort = true
                  settings.loadWithOverviewMode = true
                  cm.setAcceptThirdPartyCookies(this, true)
                  webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                      loadProgress = newProgress
                    }
                  }
                  webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                      view: WebView?,
                      request: WebResourceRequest?,
                    ): Boolean {
                      val scheme = request?.url?.scheme?.lowercase().orEmpty()
                      return scheme != "https" && scheme != "http"
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                      val currentUrl = url.orEmpty()
                      val parsedUri = runCatching { android.net.Uri.parse(currentUrl) }.getOrNull()
                      val host = parsedUri?.host?.lowercase().orEmpty()
                      val isChaoxingHost = host == "chaoxing.com" || host.endsWith(".chaoxing.com")
                      val path = parsedUri?.path.orEmpty()
                      val cookies = collectChaoxingCookies()
                      val leftLoginPage = isChaoxingHost &&
                        !path.contains("/login", ignoreCase = true) &&
                        !path.contains("/mlogin", ignoreCase = true)
                      if (leftLoginPage && hasAuthCookiePair(cookies)) {
                        deliverCookiesAndFinish(cookies)
                      }
                    }
                  }
                  loadUrl(LOGIN_URL)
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

  private fun collectChaoxingCookies(): String {
    val cm = CookieManager.getInstance()
    cm.flush()
    val merged = LinkedHashMap<String, String>()
    COOKIE_PROBE_URLS.forEach { probeUrl ->
      val raw = cm.getCookie(probeUrl).orEmpty()
      raw.split(';').forEach { part ->
        val idx = part.indexOf('=')
        if (idx > 0) {
          val k = part.substring(0, idx).trim()
          val v = part.substring(idx + 1).trim()
          if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
        }
      }
    }
    return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
  }

  private fun hasAuthCookiePair(rawCookieHeader: String): Boolean {
    if (rawCookieHeader.isBlank()) return false
    val names = rawCookieHeader.split(';')
      .mapNotNull { it.substringBefore('=').trim().takeIf(String::isNotBlank) }
      .toSet()
    val hasUid = names.any { it.equals("UID", ignoreCase = true) || it.equals("_uid", ignoreCase = true) }
    val hasToken = names.any { it.equals("vc3", ignoreCase = true) || it.equals("_d", ignoreCase = true) }
    return hasUid && hasToken
  }

  private fun deliverCookiesAndFinish(rawCookieHeader: String) {
    if (delivered) return
    delivered = true
    setResult(
      RESULT_OK,
      Intent().putExtra(EXTRA_COOKIE_HEADER, rawCookieHeader),
    )
    finish()
  }

  companion object {
    const val LOGIN_URL = "https://passport2.chaoxing.com/mlogin"
    const val EXTRA_COOKIE_HEADER = "extra_chaoxing_cookie_header"

    private val COOKIE_PROBE_URLS = listOf(
      "https://chaoxing.com",
      "https://passport2.chaoxing.com",
      "https://i.chaoxing.com",
      "https://mooc1.chaoxing.com",
      "https://mooc1-api.chaoxing.com",
      "https://mooc2-ans.chaoxing.com",
      "https://mobilelearn.chaoxing.com",
      "https://notice.chaoxing.com",
    )

    /**
     * Selectively expires Chaoxing cookies in Android WebView's shared CookieManager so
     * switching or re-logging into Chaoxing never auto-reuses a stale session, while leaving
     * unrelated campus domains (such as wxykt.tiangong.edu.cn) untouched.
     */
    fun clearChaoxingWebCookies() {
      runCatching {
        val cm = CookieManager.getInstance()
        val cookieNames = LinkedHashSet<String>()
        COOKIE_PROBE_URLS.forEach { probeUrl ->
          cm.getCookie(probeUrl).orEmpty().split(';').forEach { part ->
            val name = part.substringBefore('=').trim()
            if (name.isNotBlank()) cookieNames += name
          }
        }
        if (cookieNames.isEmpty()) return@runCatching
        val expireSuffix = "=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
        COOKIE_PROBE_URLS.forEach { probeUrl ->
          cookieNames.forEach { name ->
            cm.setCookie(probeUrl, "$name$expireSuffix")
            cm.setCookie(probeUrl, "$name$expireSuffix; Domain=.chaoxing.com")
          }
        }
        cm.flush()
      }
    }

    fun createIntent(context: Context): Intent = Intent(context, ChaoxingWebLoginActivity::class.java)
  }
}
