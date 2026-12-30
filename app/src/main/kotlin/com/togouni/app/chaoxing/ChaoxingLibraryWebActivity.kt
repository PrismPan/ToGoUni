package com.togouni.app.chaoxing

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.togouni.app.ToGoUniApplication
import com.togouni.connector.chaoxing.ChaoxingSignInEngine
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguMochiRoot
import com.togouni.core.designsystem.theme.TguThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.m3.M3WavyProgressBar
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.utils.mochiEnableEdgeToEdge
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * In-app authenticated WebView for Tiangong University Library seatengine selection & QR check-in.
 * Uses ToGoUni's already-logged-in Chaoxing cookies (synced before launch) and real device
 * geolocation callback so students can complete official QR check-in without leaving ToGoUni.
 */
class ChaoxingLibraryWebActivity : ComponentActivity() {

  private data class PendingLocationRequest(
    val callbackId: String,
    val forGeolocationApi: Boolean,
    val eventName: String = DEFAULT_LOCATION_BRIDGE_EVENT,
  )

  internal data class GeocodedAddress(
    val fullAddress: String = "",
    val province: String = "",
    val city: String = "",
    val district: String = "",
    val street: String = "",
  )

  private var webView: WebView? = null
  private var pendingGeoOrigin: String? = null
  private var pendingGeoCallback: GeolocationPermissions.Callback? = null
  private val pendingBridgeRequests = mutableListOf<PendingLocationRequest>()
  private val nativeBridgeSeq = AtomicInteger(0)
  private val locationRequestSeq = AtomicInteger(0)
  private val httpsUpgradeClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .followRedirects(true)
      .build()
  }

  private val locationPermissionLauncher = registerForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions(),
  ) { grants ->
    val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
      grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    val origin = pendingGeoOrigin
    val cb = pendingGeoCallback
    pendingGeoOrigin = null
    pendingGeoCallback = null
    if (origin != null && cb != null) {
      cb.invoke(origin, granted, false)
    }
    if (pendingBridgeRequests.isNotEmpty()) {
      val reqs = pendingBridgeRequests.toList()
      pendingBridgeRequests.clear()
      if (granted) {
        reqs.forEach { req ->
          if (req.forGeolocationApi) {
            resolveRealGeoPositionForBridge(req.callbackId)
          } else {
            resolveRealLocationForBridge(req.callbackId, req.eventName)
          }
        }
      } else {
        reqs.forEach { req ->
          if (req.forGeolocationApi) {
            deliverBridgeGeoError(req.callbackId, 1, "未授予系统定位权限")
          } else {
            deliverBridgeLocationError(req.callbackId, req.eventName, "未授予系统定位权限")
          }
        }
      }
    }
  }

  private inner class SignInLocationJsBridge {
    @JavascriptInterface
    fun requestRealLocation(callbackId: String) {
      enqueueBridgeLocationRequest(callbackId, forGeolocationApi = false, eventName = DEFAULT_LOCATION_BRIDGE_EVENT)
    }

    @JavascriptInterface
    fun requestRealLocation(callbackId: String, eventName: String) {
      val cleanEvent = eventName.trim().take(64).ifBlank { DEFAULT_LOCATION_BRIDGE_EVENT }
      enqueueBridgeLocationRequest(callbackId, forGeolocationApi = false, eventName = cleanEvent)
    }

    @JavascriptInterface
    fun requestRealGeoPosition(callbackId: String) {
      enqueueBridgeLocationRequest(callbackId, forGeolocationApi = true)
    }

    @JavascriptInterface
    fun requestCloseView() {
      runOnUiThread {
        if (isTrustedChaoxingUrl(webView?.url.orEmpty())) {
          finish()
        }
      }
    }
  }

  /**
   * Native `androidjsbridge` object expected by Chaoxing's official `CXJSBridge.js` once
   * `jsBridge.setDevice('android')` activates Android bridge routing.
   */
  private inner class ChaoxingAndroidJsBridge {
    @JavascriptInterface
    fun postNotification(name: String?, userInfoJson: String?) {
      val cmd = name?.trim().orEmpty().take(96)
      if (cmd.isBlank()) return
      runOnUiThread {
        val currentUrl = webView?.url.orEmpty()
        if (!isTrustedChaoxingUrl(currentUrl)) return@runOnUiThread
        when {
          isLocationBridgeCommand(cmd) -> {
            val cbId = "native_loc_${nativeBridgeSeq.incrementAndGet()}"
            val explicitCb = runCatching {
              userInfoJson?.takeIf(String::isNotBlank)?.let { JSONObject(it).optString("callback", "").trim() }
            }.getOrNull().orEmpty()
            if (explicitCb.isNotBlank() && SAFE_CALLBACK_ID_REGEX.matches(explicitCb)) {
              val wv = webView
              val escapedId = JSONObject.quote(cbId)
              val escapedFn = JSONObject.quote(explicitCb)
              wv?.evaluateJavascript(
                "window.__tguSignInBridgeState && (window.__tguSignInBridgeState.callbacks[$escapedId] = $escapedFn);",
                null,
              )
            }
            enqueueBridgeLocationRequest(cbId, forGeolocationApi = false, eventName = cmd)
          }
          isExitBridgeCommand(cmd) -> finish()
          cmd.equals(BRIDGE_CMD_DEVICE_ID, ignoreCase = true) -> {
            val wv = webView ?: return@runOnUiThread
            wv.evaluateJavascript(
              "window.jsBridge && typeof window.jsBridge.trigger === 'function' && window.jsBridge.trigger('CLIENT_DEVICE_ID', {status:1,deviceId:'',imei:''});",
              null,
            )
          }
        }
      }
    }
  }

  private fun enqueueBridgeLocationRequest(
    callbackId: String,
    forGeolocationApi: Boolean,
    eventName: String = DEFAULT_LOCATION_BRIDGE_EVENT,
  ) {
    val cleanId = callbackId.trim().take(64)
    if (cleanId.isBlank() || !SAFE_CALLBACK_ID_REGEX.matches(cleanId)) return
    val cleanEvent = eventName.trim().take(64)
      .takeIf { it.isNotBlank() && SAFE_CALLBACK_ID_REGEX.matches(it) }
      ?: DEFAULT_LOCATION_BRIDGE_EVENT
    runOnUiThread {
      val currentUrl = webView?.url.orEmpty()
      if (!isTrustedChaoxingUrl(currentUrl)) {
        if (forGeolocationApi) {
          deliverBridgeGeoError(cleanId, 1, "仅支持学习通官方域名定位")
        } else {
          deliverBridgeLocationError(cleanId, cleanEvent, "仅支持学习通官方域名定位")
        }
        return@runOnUiThread
      }
      if (hasLocationPermission()) {
        if (forGeolocationApi) {
          resolveRealGeoPositionForBridge(cleanId)
        } else {
          resolveRealLocationForBridge(cleanId, cleanEvent)
        }
      } else {
        pendingBridgeRequests += PendingLocationRequest(cleanId, forGeolocationApi, cleanEvent)
        locationPermissionLauncher.launch(
          arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
          ),
        )
      }
    }
  }

  private fun hasLocationPermission(): Boolean {
    val fineGranted = ContextCompat.checkSelfPermission(
      this,
      Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    val coarseGranted = ContextCompat.checkSelfPermission(
      this,
      Manifest.permission.ACCESS_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    return fineGranted || coarseGranted
  }

  private fun isTrustedChaoxingUrl(url: String): Boolean {
    val host = runCatching { Uri.parse(url).host?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
    return host == "chaoxing.com" || host.endsWith(".chaoxing.com")
  }

  @SuppressLint("MissingPermission")
  private fun resolveRealLocationForBridge(callbackId: String, eventName: String) {
    val forceFresh = locationRequestSeq.getAndIncrement() > 0
    lifecycleScope.launch {
      val loc = fetchBestRealLocation(forceFresh = forceFresh)
      if (loc == null) {
        deliverBridgeLocationError(callbackId, eventName, "暂未获取到系统定位，请打开位置服务后重试")
        return@launch
      }
      val geocoded = reverseGeocodeAddress(loc.latitude, loc.longitude)
      val payload = buildBridgeLocationPayload(
        wgsLatitude = loc.latitude,
        wgsLongitude = loc.longitude,
        accuracyMeters = loc.accuracy.toDouble(),
        geocoded = geocoded,
      )
      deliverBridgeLocationPayload(callbackId, eventName, payload)
    }
  }

  @SuppressLint("MissingPermission")
  private fun resolveRealGeoPositionForBridge(callbackId: String) {
    val forceFresh = locationRequestSeq.getAndIncrement() > 0
    lifecycleScope.launch {
      val loc = fetchBestRealLocation(forceFresh = forceFresh)
      if (loc == null) {
        deliverBridgeGeoError(callbackId, 2, "暂未获取到系统定位，请打开位置服务后重试")
        return@launch
      }
      val payload = JSONObject().apply {
        put("ok", true)
        put("latitude", loc.latitude)
        put("longitude", loc.longitude)
        put("accuracy", loc.accuracy.toDouble().takeIf { it.isFinite() && it > 0.0 } ?: 20.0)
        put("timestamp", loc.time.takeIf { it > 0L } ?: System.currentTimeMillis())
      }.toString()
      deliverBridgeGeoPayload(callbackId, payload)
    }
  }

  private fun deliverBridgeLocationError(callbackId: String, eventName: String, message: String) {
    val payload = JSONObject().apply {
      put("success", false)
      put("result", 0)
      put("status", 0)
      put("code", -1)
      put("message", message)
    }.toString()
    deliverBridgeLocationPayload(callbackId, eventName, payload)
  }

  private fun deliverBridgeGeoError(callbackId: String, code: Int, message: String) {
    val payload = JSONObject().apply {
      put("ok", false)
      put("code", code)
      put("message", message)
    }.toString()
    deliverBridgeGeoPayload(callbackId, payload)
  }

  private fun deliverBridgeLocationPayload(callbackId: String, eventName: String, jsonPayload: String) {
    val wv = webView ?: return
    val escapedId = JSONObject.quote(callbackId)
    val escapedEvent = JSONObject.quote(eventName)
    val js = "window.__tguDeliverSignInLocation && window.__tguDeliverSignInLocation($escapedId, $escapedEvent, $jsonPayload);"
    runOnUiThread {
      if (webView === wv) {
        wv.evaluateJavascript(js, null)
      }
    }
  }

  private fun deliverBridgeGeoPayload(callbackId: String, jsonPayload: String) {
    val wv = webView ?: return
    val escapedId = JSONObject.quote(callbackId)
    val js = "window.__tguDeliverGeoPosition && window.__tguDeliverGeoPosition($escapedId, $jsonPayload);"
    runOnUiThread {
      if (webView === wv) {
        wv.evaluateJavascript(js, null)
      }
    }
  }

  private fun fetchUpgradedHttpsSubresource(
    request: WebResourceRequest,
    upgradedUrl: String,
  ): WebResourceResponse? {
    return runCatching {
      val reqBuilder = Request.Builder().url(upgradedUrl).get()
      request.requestHeaders["Accept"]?.takeIf(String::isNotBlank)?.let { reqBuilder.header("Accept", it) }
      request.requestHeaders["User-Agent"]?.takeIf(String::isNotBlank)?.let { reqBuilder.header("User-Agent", it) }
      request.requestHeaders["Referer"]?.takeIf(String::isNotBlank)?.let { reqBuilder.header("Referer", it) }
      if (isTrustedChaoxingUrl(upgradedUrl)) {
        CookieManager.getInstance().getCookie(upgradedUrl)
          ?.takeIf(String::isNotBlank)
          ?.let { reqBuilder.header("Cookie", it) }
      }
      httpsUpgradeClient.newCall(reqBuilder.build()).execute().use { resp ->
        val contentLength = resp.body?.contentLength() ?: -1L
        if (contentLength > MAX_UPGRADED_SUBRESOURCE_BYTES) return null
        val bytes = resp.body?.bytes() ?: return null
        if (bytes.size > MAX_UPGRADED_SUBRESOURCE_BYTES) return null
        val contentType = resp.body?.contentType()
        val mimeType = contentType?.let { "${it.type}/${it.subtype}" } ?: "application/octet-stream"
        val charset = contentType?.charset()?.name() ?: "utf-8"
        val headers = LinkedHashMap<String, String>()
        resp.headers.names().forEach { headerName ->
          if (!headerName.equals("Set-Cookie", ignoreCase = true) &&
            !headerName.equals("Content-Encoding", ignoreCase = true) &&
            !headerName.equals("Transfer-Encoding", ignoreCase = true)
          ) {
            resp.header(headerName)?.let { headers[headerName] = it }
          }
        }
        if (headers.keys.none { it.equals("Access-Control-Allow-Origin", ignoreCase = true) } &&
          !isTrustedChaoxingUrl(upgradedUrl)
        ) {
          headers["Access-Control-Allow-Origin"] = "*"
        }
        WebResourceResponse(
          mimeType,
          charset,
          resp.code,
          resp.message.ifBlank { "OK" },
          headers,
          ByteArrayInputStream(bytes),
        )
      }
    }.getOrNull()
  }

  @SuppressLint("MissingPermission")
  private suspend fun fetchBestRealLocation(forceFresh: Boolean = false): Location? {
    val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(
      LocationManager.FUSED_PROVIDER,
      LocationManager.NETWORK_PROVIDER,
      LocationManager.GPS_PROVIDER,
    )
    val cached = (providers + LocationManager.PASSIVE_PROVIDER).mapNotNull { provider ->
      runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
    }.maxByOrNull { it.time }
    val now = System.currentTimeMillis()
    if (!forceFresh && cached != null && now - cached.time in 0L..120_000L && cached.accuracy in 0.1f..100f) {
      return cached
    }
    val enabled = providers.filter { p ->
      runCatching { lm.allProviders.contains(p) && lm.isProviderEnabled(p) }.getOrDefault(false)
    }
    for (provider in enabled) {
      val fresh = withTimeoutOrNull(4_500L) {
        suspendCancellableCoroutine<Location?> { cont ->
          val signal = CancellationSignal()
          cont.invokeOnCancellation { signal.cancel() }
          runCatching {
            lm.getCurrentLocation(provider, signal, mainExecutor) { location ->
              if (cont.isActive) cont.resume(location)
            }
          }.onFailure {
            if (cont.isActive) cont.resume(null)
          }
        }
      }
      if (fresh != null) return fresh
    }
    return cached?.takeIf { now - it.time in 0L..300_000L }
  }

  private suspend fun reverseGeocodeAddress(latitude: Double, longitude: Double): GeocodedAddress =
    withContext(Dispatchers.IO) {
      if (!Geocoder.isPresent()) return@withContext GeocodedAddress()
      val geocoder = runCatching { Geocoder(this@ChaoxingLibraryWebActivity, Locale.CHINA) }.getOrNull()
        ?: return@withContext GeocodedAddress()
      val addr: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        withTimeoutOrNull(2_000L) {
          suspendCancellableCoroutine { cont ->
            runCatching {
              geocoder.getFromLocation(latitude, longitude, 1) { list ->
                if (cont.isActive) cont.resume(list.firstOrNull())
              }
            }.onFailure {
              if (cont.isActive) cont.resume(null)
            }
          }
        }
      } else {
        withTimeoutOrNull(2_000L) {
          @Suppress("DEPRECATION")
          runCatching { geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull() }.getOrNull()
        }
      }
      if (addr == null) return@withContext GeocodedAddress()
      val line = runCatching { addr.getAddressLine(0)?.trim().orEmpty() }.getOrDefault("")
      val full = if (line.isNotBlank()) {
        line.take(80)
      } else {
        listOfNotNull(
          addr.adminArea?.takeIf(String::isNotBlank),
          addr.locality?.takeIf(String::isNotBlank),
          addr.subLocality?.takeIf(String::isNotBlank),
          addr.thoroughfare?.takeIf(String::isNotBlank),
          addr.featureName?.takeIf(String::isNotBlank),
        ).distinct().joinToString("").take(80)
      }
      GeocodedAddress(
        fullAddress = full,
        province = addr.adminArea.orEmpty().trim(),
        city = addr.locality.orEmpty().trim().ifBlank { addr.adminArea.orEmpty().trim() },
        district = addr.subLocality.orEmpty().trim(),
        street = addr.thoroughfare.orEmpty().trim(),
      )
    }

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    mochiEnableEdgeToEdge()
    super.onCreate(savedInstanceState)

    val titleText = intent.getStringExtra(EXTRA_TITLE) ?: "天工大图书馆选座"
    val hintText = intent.getStringExtra(EXTRA_HINT).orEmpty()
    val targetUrl = intent.getStringExtra(EXTRA_URL)
    val enableSignInBridge = intent.getBooleanExtra(EXTRA_ENABLE_SIGN_IN_BRIDGE, false)
    if (targetUrl.isNullOrBlank()) {
      finish()
      return
    }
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
            subtitle = hintText.takeIf(String::isNotBlank),
            modifier = Modifier.zIndex(1f),
            navigationIcon = {
              MochiBarIconButton(onClick = { finish() }) {
                TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭")
              }
            },
            actions = {
              MochiBarIconButton(onClick = { webView?.reload() }) {
                TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新")
              }
            },
          )
          if (progress in 1..99) {
            M3WavyProgressBar(
              progress = progress / 100f,
              active = false,
              amplitude = 0.dp,
              strokeWidth = 2.5.dp,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          MochiMaterialsScope(MochiMaterials()) {
            AndroidView(
              modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
              factory = { ctx ->
              WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT,
                  ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                settings.apply {
                  javaScriptEnabled = true
                  domStorageEnabled = true
                  databaseEnabled = true
                  loadsImagesAutomatically = true
                  blockNetworkImage = false
                  setGeolocationEnabled(true)
                  useWideViewPort = true
                  loadWithOverviewMode = true
                  textZoom = 100
                  setSupportMultipleWindows(false)
                  builtInZoomControls = true
                  displayZoomControls = false
                  mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                  if (enableSignInBridge && !userAgentString.contains("ChaoXingStudy", ignoreCase = true)) {
                    userAgentString = "$userAgentString $CHAOXING_UA_SUFFIX"
                  }
                }
                if (enableSignInBridge) {
                  addJavascriptInterface(SignInLocationJsBridge(), "__tguSignInLoc")
                  addJavascriptInterface(ChaoxingAndroidJsBridge(), "androidjsbridge")
                  if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    runCatching {
                      WebViewCompat.addDocumentStartJavaScript(
                        this,
                        SIGN_IN_LOCATION_BRIDGE_SHIM_JS,
                        setOf("https://*.chaoxing.com", "http://*.chaoxing.com"),
                      )
                    }
                  }
                }
                webChromeClient = object : WebChromeClient() {
                  override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress
                  }

                  override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?,
                  ) {
                    if (origin.isNullOrBlank() || callback == null) return
                    val trusted = origin.contains("chaoxing.com", ignoreCase = true) ||
                      origin.contains("tiangong.edu.cn", ignoreCase = true) ||
                      (enableSignInBridge && (
                        origin.contains("baidu.com", ignoreCase = true) ||
                          origin.contains("amap.com", ignoreCase = true) ||
                          origin.contains("qq.com", ignoreCase = true)
                        ))
                    if (!trusted) {
                      callback.invoke(origin, false, false)
                      return
                    }
                    val fineGranted = ContextCompat.checkSelfPermission(
                      this@ChaoxingLibraryWebActivity,
                      Manifest.permission.ACCESS_FINE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
                    val coarseGranted = ContextCompat.checkSelfPermission(
                      this@ChaoxingLibraryWebActivity,
                      Manifest.permission.ACCESS_COARSE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (fineGranted || coarseGranted) {
                      callback.invoke(origin, true, false)
                    } else {
                      pendingGeoOrigin = origin
                      pendingGeoCallback = callback
                      locationPermissionLauncher.launch(
                        arrayOf(
                          Manifest.permission.ACCESS_FINE_LOCATION,
                          Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                      )
                    }
                  }
                }
                webViewClient = object : WebViewClient() {
                  override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                  ): Boolean {
                    val uri = request?.url ?: return false
                    val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
                    if (enableSignInBridge && scheme == "jsbridge") {
                      if (view != null && isTrustedChaoxingUrl(view.url.orEmpty())) {
                        val host = uri.host.orEmpty()
                        if (host.equals("NotificationReady", ignoreCase = true)) {
                          view.evaluateJavascript(
                            "window.__tguEnsureJsBridgeReady && window.__tguEnsureJsBridgeReady(false);",
                            null,
                          )
                        }
                      }
                      return true
                    }
                    return scheme != "http" && scheme != "https"
                  }

                  override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                  ): WebResourceResponse? {
                    if (!enableSignInBridge || request == null) return super.shouldInterceptRequest(view, request)
                    if (!request.method.equals("GET", ignoreCase = true)) {
                      return super.shouldInterceptRequest(view, request)
                    }
                    val upgradedUrl = resolveUpgradedSubresourceUrl(request.url?.toString().orEmpty())
                      ?: return super.shouldInterceptRequest(view, request)
                    return fetchUpgradedHttpsSubresource(request, upgradedUrl)
                      ?: super.shouldInterceptRequest(view, request)
                  }

                  override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (enableSignInBridge && view != null && !url.isNullOrBlank() && isTrustedChaoxingUrl(url)) {
                      view.evaluateJavascript(
                        "$SIGN_IN_LOCATION_BRIDGE_SHIM_JS\nwindow.__tguEnsureJsBridgeReady && window.__tguEnsureJsBridgeReady(true);",
                        null,
                      )
                    }
                  }
                }
                webView = this
                loadUrl(targetUrl)
              }
            },
          )
          }
        }
      }
    }
  }

  override fun onDestroy() {
    webView?.apply {
      stopLoading()
      loadUrl("about:blank")
      destroy()
    }
    webView = null
    super.onDestroy()
  }

  companion object {
    private const val EXTRA_TITLE = "extra_title"
    private const val EXTRA_URL = "extra_url"
    private const val EXTRA_HINT = "extra_hint"
    private const val EXTRA_ENABLE_SIGN_IN_BRIDGE = "extra_enable_sign_in_bridge"
    private const val DEFAULT_LOCATION_BRIDGE_EVENT = "CLIENT_USER_LOCATION"
    private const val BRIDGE_CMD_DEVICE_ID = "CLIENT_DEVICE_ID"
    private const val MAX_UPGRADED_SUBRESOURCE_BYTES = 8 * 1024 * 1024
    internal val CHAOXING_UA_SUFFIX: String = ChaoxingSignInEngine.buildWebViewUserAgentSuffix()
    private val SAFE_CALLBACK_ID_REGEX = Regex("""^[A-Za-z0-9_-]{1,64}$""")
    private val EXIT_BRIDGE_COMMANDS = setOf(
      "CLIENT_EXIT_LEVEL",
      "CLIENT_EXIT_WEBAPP",
      "CLIENT_BACK_HOME",
    )
    private val UPGRADABLE_SUBRESOURCE_DOMAINS = listOf(
      "chaoxing.com",
      "cldisk.com",
      "map.baidu.com",
      "bdimg.com",
      "amap.com",
      "map.qq.com",
      "gtimg.cn",
    )

    internal fun buildBridgeLocationPayload(
      wgsLatitude: Double,
      wgsLongitude: Double,
      accuracyMeters: Double,
      geocoded: GeocodedAddress = GeocodedAddress(),
    ): String {
      val (bdLat, bdLng) = ChaoxingSignInEngine.wgs84ToBd09(wgsLatitude, wgsLongitude)
      val (gcjLat, gcjLng) = ChaoxingSignInEngine.wgs84ToGcj02(wgsLatitude, wgsLongitude)
      val inMainlandChina = wgsLongitude in 72.004..137.8347 && wgsLatitude in 0.8293..55.8271
      val address = geocoded.fullAddress.ifBlank { "天津工业大学" }
      val formattedBdLat = String.format(Locale.US, "%.6f", bdLat).toDouble()
      val formattedBdLng = String.format(Locale.US, "%.6f", bdLng).toDouble()
      val formattedGcjLat = String.format(Locale.US, "%.6f", gcjLat).toDouble()
      val formattedGcjLng = String.format(Locale.US, "%.6f", gcjLng).toDouble()
      val safeAccuracy = accuracyMeters.takeIf { it.isFinite() && it > 0.0 } ?: 15.0
      return buildString {
        append('{')
        append("\"success\":true,")
        append("\"result\":1,")
        append("\"status\":1,")
        append("\"code\":0,")
        append("\"latitude\":$formattedBdLat,")
        append("\"longitude\":$formattedBdLng,")
        append("\"lat\":$formattedBdLat,")
        append("\"lng\":$formattedBdLng,")
        append("\"latitude_gd\":$formattedGcjLat,")
        append("\"longitude_gd\":$formattedGcjLng,")
        val quotedAddress = quoteJsonString(address)
        append("\"address\":$quotedAddress,")
        append("\"addr\":$quotedAddress,")
        append("\"locationText\":$quotedAddress,")
        append("\"name\":$quotedAddress,")
        append("\"describe\":$quotedAddress,")
        append("\"accuracy\":$safeAccuracy,")
        append("\"coordType\":\"bd09ll\",")
        append("\"vpProbability\":-1,")
        append("\"vpStrategy\":\"\",")
        append("\"mockData\":{\"strategy\":0,\"probability\":-1}")
        if (inMainlandChina) append(",\"country\":\"中国\"")
        if (geocoded.province.isNotBlank()) append(",\"province\":${quoteJsonString(geocoded.province)}")
        if (geocoded.city.isNotBlank()) append(",\"city\":${quoteJsonString(geocoded.city)}")
        if (geocoded.district.isNotBlank()) append(",\"district\":${quoteJsonString(geocoded.district)}")
        if (geocoded.street.isNotBlank()) append(",\"street\":${quoteJsonString(geocoded.street)}")
        append('}')
      }
    }

    private fun quoteJsonString(raw: String): String = buildString(raw.length + 2) {
      append('"')
      for (ch in raw) {
        when (ch) {
          '\\' -> append("\\\\")
          '"' -> append("\\\"")
          '\n' -> append("\\n")
          '\r' -> append("\\r")
          '\t' -> append("\\t")
          '\b' -> append("\\b")
          '\u000C' -> append("\\f")
          else -> if (ch.code < 0x20) {
            append(String.format(Locale.US, "\\u%04x", ch.code))
          } else {
            append(ch)
          }
        }
      }
      append('"')
    }

    internal fun isLocationBridgeCommand(name: String): Boolean {
      val upper = name.trim().uppercase(Locale.ROOT)
      return upper.startsWith("CLIENT_") && upper.contains("LOCATION")
    }

    internal fun isExitBridgeCommand(name: String): Boolean =
      name.trim().uppercase(Locale.ROOT) in EXIT_BRIDGE_COMMANDS

    internal fun resolveUpgradedSubresourceUrl(rawUrl: String): String? {
      val trimmed = rawUrl.trim()
      if (!trimmed.startsWith("http://", ignoreCase = true)) return null
      val host = runCatching { java.net.URI(trimmed).host?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
      if (host.isBlank()) return null
      val trusted = UPGRADABLE_SUBRESOURCE_DOMAINS.any { domain ->
        host == domain || host.endsWith(".$domain")
      }
      if (!trusted) return null
      return "https://${trimmed.substring(7)}"
    }

    /**
     * Compliant document-start real-location JSBridge & Geolocation shim for official Chaoxing
     * sign-in H5 pages. Matches live `CXJSBridge.js` lifecycle: activates `setDevice('android')`
     * (firing `window._jsBridgeReady()` once per page), intercepts `CLIENT_*LOCATION*` commands,
     * delivers real Android LocationManager coordinates via `jsBridge.trigger(eventName, resp)`,
     * handles clean exit/device-id notifications without throwing, and bridges standard
     * `navigator.geolocation.getCurrentPosition`. Strictly zero fabricated coordinates and zero
     * interaction with agreements, logins, or captchas.
     */
    internal val SIGN_IN_LOCATION_BRIDGE_SHIM_JS = """
      (function() {
        if (!window.__tguSignInLoc) return;
        var state = window.__tguSignInBridgeState;
        if (!state) {
          state = window.__tguSignInBridgeState = {
            callbacks: {},
            boundHandlers: {},
            geoCallbacks: {},
            seq: 0,
            bridgeReadyDispatched: false,
            domReadyListenerAdded: false
          };
        }

        function parseMaybeJson(val) {
          if (typeof val === 'string') {
            try { return JSON.parse(val); } catch (e) { return {}; }
          }
          return val || {};
        }

        function isLocationCmd(name) {
          if (typeof name !== 'string') return false;
          var upper = name.trim().toUpperCase();
          return upper.indexOf('CLIENT_') === 0 && upper.indexOf('LOCATION') !== -1;
        }

        function isExitCmd(name) {
          if (typeof name !== 'string') return false;
          var upper = name.trim().toUpperCase();
          return upper === 'CLIENT_EXIT_LEVEL' || upper === 'CLIENT_EXIT_WEBAPP' || upper === 'CLIENT_BACK_HOME';
        }

        function formatBaiduGeocoderAddress(rs, defaultCountry) {
          if (!rs || typeof rs !== 'object') return '';
          var ac = (rs.addressComponents && typeof rs.addressComponents === 'object') ? rs.addressComponents : {};
          var raw = (typeof rs.address === 'string') ? rs.address.trim() : '';
          if (!raw) {
            var parts = [];
            var candidates = [ac.province, ac.city, ac.district, ac.town, ac.street, ac.streetNumber];
            for (var i = 0; i < candidates.length; i++) {
              var part = (typeof candidates[i] === 'string') ? candidates[i].trim() : '';
              if (part && parts.indexOf(part) === -1) {
                parts.push(part);
              }
            }
            raw = parts.join('');
          } else {
            var town = (typeof ac.town === 'string') ? ac.town.trim() : '';
            var district = (typeof ac.district === 'string') ? ac.district.trim() : '';
            if (town && district && raw.indexOf(town) === -1 && raw.indexOf(district) !== -1) {
              raw = raw.replace(district, district + town);
            }
          }
          if (!raw) return '';
          var country = (typeof ac.country === 'string' && ac.country.trim())
            ? ac.country.trim()
            : (defaultCountry || '');
          if (country && raw.indexOf(country) !== 0) {
            raw = country + raw;
          }
          return raw;
        }

        function resolveBaiduMapNamespace() {
          if (window.BMap && typeof window.BMap.Geocoder === 'function' && typeof window.BMap.Point === 'function') {
            return window.BMap;
          }
          if (window.BMapGL && typeof window.BMapGL.Geocoder === 'function' && typeof window.BMapGL.Point === 'function') {
            return window.BMapGL;
          }
          return null;
        }

        function hasBaiduMapScript() {
          if (window.BMap || window.BMapGL) return true;
          try {
            var scripts = document.getElementsByTagName('script');
            for (var i = 0; i < scripts.length; i++) {
              var src = (scripts[i] && scripts[i].src) ? scripts[i].src : '';
              if (src.indexOf('map.baidu.com') !== -1) return true;
            }
          } catch (e) {}
          return false;
        }

        function enrichWithBaiduGeocoder(resp, onDone) {
          if (!resp || !resp.success || typeof resp.latitude !== 'number' || typeof resp.longitude !== 'number') {
            onDone(resp);
            return;
          }
          var settled = false;
          var fallbackTimer = null;
          function finish(finalResp) {
            if (settled) return;
            settled = true;
            if (fallbackTimer) {
              clearTimeout(fallbackTimer);
              fallbackTimer = null;
            }
            onDone(finalResp);
          }

          function runGeocoder(ns) {
            try {
              var geoc = new ns.Geocoder();
              var pt = new ns.Point(resp.longitude, resp.latitude);
              geoc.getLocation(pt, function(rs) {
                try {
                  var formatted = formatBaiduGeocoderAddress(rs, resp.country || '');
                  if (formatted) {
                    resp.address = formatted;
                    resp.addr = formatted;
                    resp.locationText = formatted;
                    resp.name = formatted;
                    resp.describe = formatted;
                  }
                  var ac = (rs && rs.addressComponents) ? rs.addressComponents : null;
                  if (ac) {
                    if (ac.province) resp.province = ac.province;
                    if (ac.city) resp.city = ac.city;
                    if (ac.district) resp.district = ac.district;
                    if (ac.street) resp.street = ac.street;
                  }
                } catch (e) {}
                finish(resp);
              });
            } catch (e) {
              finish(resp);
            }
          }

          var directNs = resolveBaiduMapNamespace();
          if (directNs) {
            fallbackTimer = setTimeout(function() { finish(resp); }, 1500);
            runGeocoder(directNs);
            return;
          }
          if (!hasBaiduMapScript()) {
            finish(resp);
            return;
          }
          fallbackTimer = setTimeout(function() { finish(resp); }, 1800);
          var waitStart = Date.now();
          (function waitForBMap() {
            if (settled) return;
            var ns = resolveBaiduMapNamespace();
            if (ns) {
              runGeocoder(ns);
              return;
            }
            if (Date.now() - waitStart >= 450) {
              finish(resp);
              return;
            }
            setTimeout(waitForBMap, 75);
          })();
        }

        function dispatchDeliveredLocation(cb, eventName, resp) {
          try {
            if (typeof cb === 'function') {
              cb(resp);
            } else if (typeof cb === 'string' && typeof window[cb] === 'function') {
              window[cb](resp);
            }
          } catch (e) {}
          var targetEvent = eventName || 'CLIENT_USER_LOCATION';
          if (window.jsBridge && typeof window.jsBridge.trigger === 'function') {
            try { window.jsBridge.trigger(targetEvent, resp); } catch (e) {}
          } else {
            var listeners = (state.boundHandlers[targetEvent] || []).slice();
            for (var i = 0; i < listeners.length; i++) {
              try { listeners[i](resp); } catch (e) {}
            }
          }
        }

        window.__tguDeliverSignInLocation = function(id, eventName, resp) {
          var cb = id ? state.callbacks[id] : null;
          if (id) delete state.callbacks[id];
          enrichWithBaiduGeocoder(resp, function(enrichedResp) {
            dispatchDeliveredLocation(cb, eventName, enrichedResp);
          });
        };

        window.__tguDeliverGeoPosition = function(id, resp) {
          var entry = state.geoCallbacks[id];
          delete state.geoCallbacks[id];
          if (!entry) return;
          if (resp && resp.ok) {
            var pos = {
              coords: {
                latitude: resp.latitude,
                longitude: resp.longitude,
                accuracy: resp.accuracy || 20,
                altitude: null,
                altitudeAccuracy: null,
                heading: null,
                speed: null
              },
              timestamp: resp.timestamp || Date.now()
            };
            try { if (typeof entry.success === 'function') entry.success(pos); } catch (e) {}
          } else {
            var errObj = {
              code: (resp && resp.code) || 2,
              message: (resp && resp.message) || 'Location unavailable',
              PERMISSION_DENIED: 1,
              POSITION_UNAVAILABLE: 2,
              TIMEOUT: 3
            };
            try { if (typeof entry.error === 'function') entry.error(errObj); } catch (e) {}
          }
        };

        function wrapBridgeObject(target) {
          if (!target || typeof target !== 'object') return target;
          if (target.__tguWrapped) return target;
          try {
            var origBind = typeof target.bind === 'function' ? target.bind.bind(target) : null;
            target.bind = function(name, handler) {
              if (isLocationCmd(name) && typeof handler === 'function') {
                state.boundHandlers[name] = state.boundHandlers[name] || [];
                if (state.boundHandlers[name].indexOf(handler) === -1) {
                  state.boundHandlers[name].push(handler);
                }
              }
              if (origBind) {
                try { return origBind(name, handler); } catch (e) {}
              }
            };

            var origUnbind = typeof target.unbind === 'function' ? target.unbind.bind(target) : null;
            target.unbind = function(name, handler) {
              if (isLocationCmd(name)) {
                if (!handler) {
                  delete state.boundHandlers[name];
                } else if (state.boundHandlers[name]) {
                  state.boundHandlers[name] = state.boundHandlers[name].filter(function(fn) { return fn !== handler; });
                }
              }
              if (origUnbind) {
                try {
                  return arguments.length > 1 ? origUnbind(name, handler) : origUnbind(name);
                } catch (e) {}
              }
            };

            var origPost = typeof target.postNotification === 'function'
              ? target.postNotification.bind(target)
              : null;
            target.postNotification = function(name, userInfo) {
              if (isLocationCmd(name)) {
                var info = parseMaybeJson(userInfo);
                var id = 'loc_' + (++state.seq);
                if (info && info.callback) {
                  state.callbacks[id] = info.callback;
                }
                window.__tguSignInLoc.requestRealLocation(id, name);
                return;
              }
              if (isExitCmd(name)) {
                try { window.__tguSignInLoc.requestCloseView(); } catch (e) {}
                return;
              }
              if (typeof name === 'string' && name.trim().toUpperCase() === 'CLIENT_DEVICE_ID') {
                setTimeout(function() {
                  if (window.jsBridge && typeof window.jsBridge.trigger === 'function') {
                    try { window.jsBridge.trigger('CLIENT_DEVICE_ID', { status: 1, deviceId: '', imei: '' }); } catch (e) {}
                  }
                }, 0);
                return;
              }
              if (origPost) {
                try { return origPost(name, userInfo); } catch (e) {}
              }
            };

            target.__tguWrapped = true;
          } catch (e) {}
          return target;
        }

        window.__tguEnsureJsBridgeReady = function(force) {
          var b = window.jsBridge;
          if (b && !b.__tguWrapped) {
            wrapBridgeObject(b);
          }
          if (!b) return;
          var hasReadyFn = typeof window._jsBridgeReady === 'function';
          if (state.bridgeReadyDispatched) {
            if (b.device !== 'android') b.device = 'android';
            return;
          }
          if (!hasReadyFn && !force) {
            b.device = 'android';
            return;
          }
          if (typeof b.setDevice === 'function') {
            if (hasReadyFn) state.bridgeReadyDispatched = true;
            try { b.setDevice('android'); } catch (e) {}
          } else {
            b.device = 'android';
            if (hasReadyFn) {
              state.bridgeReadyDispatched = true;
              try { window._jsBridgeReady(); } catch (e) {}
            }
          }
        };

        if (!window.__tguJsBridgePropHooked) {
          window.__tguJsBridgePropHooked = true;
          var currentBridge = wrapBridgeObject(window.jsBridge || {});
          try {
            Object.defineProperty(window, 'jsBridge', {
              configurable: true,
              enumerable: true,
              get: function() { return currentBridge; },
              set: function(nextVal) {
                currentBridge = wrapBridgeObject(nextVal || {});
              }
            });
          } catch (e) {
            window.jsBridge = currentBridge;
          }
        } else if (window.jsBridge) {
          wrapBridgeObject(window.jsBridge);
        }

        if (!state.domReadyListenerAdded && document && typeof document.addEventListener === 'function') {
          state.domReadyListenerAdded = true;
          document.addEventListener('DOMContentLoaded', function() {
            setTimeout(function() {
              window.__tguEnsureJsBridgeReady && window.__tguEnsureJsBridgeReady(false);
            }, 0);
          }, false);
        }

        if (!window.__tguGeoHooked && navigator && navigator.geolocation) {
          window.__tguGeoHooked = true;
          try {
            var origGet = typeof navigator.geolocation.getCurrentPosition === 'function'
              ? navigator.geolocation.getCurrentPosition.bind(navigator.geolocation)
              : null;
            navigator.geolocation.getCurrentPosition = function(successCb, errorCb, options) {
              try {
                var id = 'geo_' + (++state.seq);
                state.geoCallbacks[id] = { success: successCb, error: errorCb };
                window.__tguSignInLoc.requestRealGeoPosition(id);
              } catch (e) {
                if (origGet) origGet(successCb, errorCb, options);
              }
            };
          } catch (e) {}
        }
      })();
    """.trimIndent()

    fun createIntent(
      context: Context,
      title: String,
      url: String,
      hint: String = "",
      enableSignInBridge: Boolean = false,
    ): Intent =
      Intent(context, ChaoxingLibraryWebActivity::class.java)
        .putExtra(EXTRA_TITLE, title)
        .putExtra(EXTRA_URL, url)
        .putExtra(EXTRA_HINT, hint)
        .putExtra(EXTRA_ENABLE_SIGN_IN_BRIDGE, enableSignInBridge)
  }
}
