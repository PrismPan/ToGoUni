package com.togouni.app.parcel

import android.annotation.SuppressLint
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.togouni.app.hub.WaybillWebTrackRequest
import com.togouni.connector.parcel.ParcelWebPolicy
import com.togouni.core.model.protocol.ParcelTrackingParser
import kotlinx.coroutines.delay
import org.json.JSONObject
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope

/**
 * Pure-native silent 1dp WebView extractor for Baidu Mobile express tracking (`m.baidu.com/s?word=...`).
 * Mirrors `ParcelSilentSyncBar` discipline:
 * - At most ONE 1dp invisible WebView is mounted at a time (strictly serial queue).
 * - Uses default Android WebView UA + WebView CookieManager so Baidu serves its official mobile
 *   express card cleanly without triggering non-browser TLS WAF blocks.
 * - Captures `wise_express` JSON (Document-Start fetch/XHR hook or in-page JSONP) with official
 *   rendered card DOM fallback; NEVER touches or bypasses any CAPTCHA/security dialog.
 * - Destroys the WebView immediately upon capture, timeout, cancellation, or dispose.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ParcelWaybillSilentExtractor(
  activeRequest: WaybillWebTrackRequest?,
  onComplete: (
    waybillNumber: String,
    payloadType: String,
    rawPayload: String,
    wasCaptcha: Boolean,
  ) -> Unit,
) {
  if (activeRequest == null) return

  var webViewRef by remember(activeRequest.requestId) { mutableStateOf<WebView?>(null) }

  DisposableEffect(activeRequest.requestId) {
    onDispose {
      webViewRef?.apply {
        stopLoading()
        destroy()
      }
      webViewRef = null
    }
  }

  LaunchedEffect(activeRequest.requestId) {
    val carrierCode = ParcelTrackingParser.toKuaidi100Code(activeRequest.carrier)
    val extractJs = ParcelWebPolicy.buildBaiduExpressExtractJs(
      waybillNumber = activeRequest.waybillNumber,
      carrierCode = carrierCode,
      phoneLast4 = activeRequest.phoneLast4,
    )

    var finished = false
    var fallbackDomPayload = ""
    var domWaitPolls = 0

    fun finish(payloadType: String, rawPayload: String, wasCaptcha: Boolean) {
      if (finished) return
      finished = true
      webViewRef?.apply {
        stopLoading()
        destroy()
      }
      webViewRef = null
      onComplete(activeRequest.waybillNumber, payloadType, rawPayload, wasCaptcha)
    }

    delay(900L)
    repeat(11) { attempt ->
      if (finished) return@LaunchedEffect
      val wv = webViewRef
      if (wv != null) {
        wv.evaluateJavascript(extractJs) { raw ->
          if (finished) return@evaluateJavascript
          val decoded = decodeJsEvalString(raw)
          if (decoded.startsWith("{")) {
            runCatching {
              val obj = JSONObject(decoded)
              when (obj.optString("state")) {
                "captcha" -> finish("", "", wasCaptcha = true)
                "ok" -> finish(
                  payloadType = obj.optString("payloadType").ifBlank { "json" },
                  rawPayload = obj.optString("payload"),
                  wasCaptcha = false,
                )
                "dom_ready" -> {
                  val dom = obj.optString("payload")
                  if (dom.isNotBlank()) {
                    fallbackDomPayload = dom
                  }
                  domWaitPolls++
                  // Give in-page wise_express JSONP ~2 extra polls to return full multi-node timeline
                  if (domWaitPolls >= 3 || attempt >= 8) {
                    finish("dom", fallbackDomPayload, wasCaptcha = false)
                  }
                }
              }
            }
          }
        }
      }
      delay(850L)
    }

    if (!finished) {
      if (fallbackDomPayload.isNotBlank()) {
        finish("dom", fallbackDomPayload, wasCaptcha = false)
      } else {
        finish("", "", wasCaptcha = false)
      }
    }
  }

  key(activeRequest.requestId) {
    MochiMaterialsScope(MochiMaterials()) {
      Box(
        modifier = Modifier
          .size(1.dp)
          .alpha(0.01f),
      ) {
        AndroidView(
          modifier = Modifier.size(1.dp),
        factory = { ctx ->
          val observerJs = ParcelWebPolicy.buildBaiduExpressObserverJs()
          val targetUrl = "https://m.baidu.com/s?word=${Uri.encode(activeRequest.waybillNumber)}"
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
              loadsImagesAutomatically = false
              blockNetworkImage = true
              useWideViewPort = true
              loadWithOverviewMode = true
              textZoom = 100
              setSupportMultipleWindows(false)
              allowFileAccess = false
              mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
              cacheMode = WebSettings.LOAD_DEFAULT
            }
            val webView = this
            CookieManager.getInstance().apply {
              setAcceptCookie(true)
              setAcceptThirdPartyCookies(webView, true)
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
              runCatching {
                WebViewCompat.addDocumentStartJavaScript(webView, observerJs, setOf("*"))
              }
            }
            webViewClient = object : WebViewClient() {
              override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
              ): Boolean {
                val url = request?.url?.toString().orEmpty()
                return ParcelWebPolicy.shouldBlockExternalScheme(url)
              }

              override fun onPageFinished(view: WebView?, url: String?) {
                view?.evaluateJavascript(observerJs, null)
                CookieManager.getInstance().flush()
              }
            }
            loadUrl(targetUrl)
            webViewRef = this
          }
        },
      )
      }
    }
  }
}

private fun decodeJsEvalString(raw: String?): String {
  if (raw.isNullOrBlank() || raw == "null") return ""
  return runCatching { JSONObject("{\"v\":$raw}").optString("v") }.getOrDefault("")
}
