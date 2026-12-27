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
import org.json.JSONObject
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.utils.mochiEnableEdgeToEdge
import java.util.Locale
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
  )

  private data class GeocodedAddress(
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
            resolveRealLocationForBridge(req.callbackId)
          }
        }
      } else {
        reqs.forEach { req ->
          if (req.forGeolocationApi) {
            deliverBridgeGeoError(req.callbackId, 1, "未授予系统定位权限")
          } else {
            deliverBridgeLocationError(req.callbackId, "未授予系统定位权限")
          }
        }
      }
    }
  }

  private inner class SignInLocationJsBridge {
    @JavascriptInterface
    fun requestRealLocation(callbackId: String) {
      enqueueBridgeLocationRequest(callbackId, forGeolocationApi = false)
    }

    @JavascriptInterface
    fun requestRealGeoPosition(callbackId: String) {
      enqueueBridgeLocationRequest(callbackId, forGeolocationApi = true)
    }
  }

  private fun enqueueBridgeLocationRequest(callbackId: String, forGeolocationApi: Boolean) {
    val cleanId = callbackId.trim().take(64)
    if (cleanId.isBlank() || !SAFE_CALLBACK_ID_REGEX.matches(cleanId)) return
    runOnUiThread {
      val currentUrl = webView?.url.orEmpty()
      if (!isTrustedChaoxingUrl(currentUrl)) {
        if (forGeolocationApi) {
          deliverBridgeGeoError(cleanId, 1, "仅支持学习通官方域名定位")
        } else {
          deliverBridgeLocationError(cleanId, "仅支持学习通官方域名定位")
        }
        return@runOnUiThread
      }
      if (hasLocationPermission()) {
        if (forGeolocationApi) {
          resolveRealGeoPositionForBridge(cleanId)
        } else {
          resolveRealLocationForBridge(cleanId)
        }
      } else {
        pendingBridgeRequests += PendingLocationRequest(cleanId, forGeolocationApi)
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
  private fun resolveRealLocationForBridge(callbackId: String) {
    lifecycleScope.launch {
      val loc = fetchBestRealLocation()
      if (loc == null) {
        deliverBridgeLocationError(callbackId, "暂未获取到系统定位，请打开位置服务后重试")
        return@launch
      }
      val (bdLat, bdLng) = ChaoxingSignInEngine.wgs84ToBd09(loc.latitude, loc.longitude)
      val (gcjLat, gcjLng) = ChaoxingSignInEngine.wgs84ToGcj02(loc.latitude, loc.longitude)
      val geocoded = reverseGeocodeAddress(loc.latitude, loc.longitude)
      val address = geocoded.fullAddress.ifBlank { "天津工业大学" }
      val payload = JSONObject().apply {
        put("success", true)
        put("result", 1)
        put("latitude", String.format(Locale.US, "%.6f", bdLat).toDouble())
        put("longitude", String.format(Locale.US, "%.6f", bdLng).toDouble())
        put("latitude_gd", String.format(Locale.US, "%.6f", gcjLat).toDouble())
        put("longitude_gd", String.format(Locale.US, "%.6f", gcjLng).toDouble())
        put("address", address)
        put("locationText", address)
        put("name", address)
        put("accuracy", loc.accuracy.toDouble().takeIf { it.isFinite() && it > 0.0 } ?: 15.0)
        if (geocoded.province.isNotBlank()) put("province", geocoded.province)
        if (geocoded.city.isNotBlank()) put("city", geocoded.city)
        if (geocoded.district.isNotBlank()) put("district", geocoded.district)
        if (geocoded.street.isNotBlank()) put("street", geocoded.street)
      }.toString()
      deliverBridgeLocationPayload(callbackId, payload)
    }
  }

  @SuppressLint("MissingPermission")
  private fun resolveRealGeoPositionForBridge(callbackId: String) {
    lifecycleScope.launch {
      val loc = fetchBestRealLocation()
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

  private fun deliverBridgeLocationError(callbackId: String, message: String) {
    val payload = JSONObject().apply {
      put("success", false)
      put("result", 0)
      put("message", message)
    }.toString()
    deliverBridgeLocationPayload(callbackId, payload)
  }

  private fun deliverBridgeGeoError(callbackId: String, code: Int, message: String) {
    val payload = JSONObject().apply {
      put("ok", false)
      put("code", code)
      put("message", message)
    }.toString()
    deliverBridgeGeoPayload(callbackId, payload)
  }

  private fun deliverBridgeLocationPayload(callbackId: String, jsonPayload: String) {
    val wv = webView ?: return
    val escapedId = JSONObject.quote(callbackId)
    val js = "window.__tguDeliverSignInLocation && window.__tguDeliverSignInLocation($escapedId, $jsonPayload);"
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

  @SuppressLint("MissingPermission")
  private suspend fun fetchBestRealLocation(): Location? {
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
    if (cached != null && now - cached.time in 0L..120_000L && cached.accuracy in 0.1f..100f) {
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
            MochiWavyProgressBar(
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
                    val scheme = uri.scheme?.lowercase().orEmpty()
                    return scheme != "http" && scheme != "https"
                  }

                  override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (enableSignInBridge && view != null && !url.isNullOrBlank() && isTrustedChaoxingUrl(url)) {
                      view.evaluateJavascript(SIGN_IN_LOCATION_BRIDGE_SHIM_JS, null)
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
    private const val CHAOXING_UA_SUFFIX =
      "com.chaoxing.mobile/ChaoXingStudy_3_6.1.4_android_phone_10817_249"
    private val SAFE_CALLBACK_ID_REGEX = Regex("""^[A-Za-z0-9_-]{1,64}$""")

    /**
     * Compliant document-start real-location JSBridge & Geolocation shim for official Chaoxing
     * sign-in H5 pages. Intercepts `window.jsBridge` even when Chaoxing's `jsBridge.js` reassigns
     * it after document start, captures `CLIENT_USER_LOCATION` `bind` handlers before initial map
     * setup, shields non-location native bridge calls from throwing when `javaJs` is absent, and
     * bridges `navigator.geolocation.getCurrentPosition` to Android's real LocationManager.
     * Strictly zero fabricated coordinates and zero interaction with agreements, logins, or captchas.
     */
    private val SIGN_IN_LOCATION_BRIDGE_SHIM_JS = """
      (function() {
        if (!window.__tguSignInLoc) return;
        var state = window.__tguSignInBridgeState;
        if (!state) {
          state = window.__tguSignInBridgeState = {
            callbacks: {},
            boundHandlers: {},
            geoCallbacks: {},
            seq: 0
          };
        }

        function parseMaybeJson(val) {
          if (typeof val === 'string') {
            try { return JSON.parse(val); } catch (e) { return {}; }
          }
          return val || {};
        }

        window.__tguDeliverSignInLocation = function(id, resp) {
          var cb = state.callbacks[id];
          delete state.callbacks[id];
          try {
            if (typeof cb === 'function') {
              cb(resp);
            } else if (typeof cb === 'string' && typeof window[cb] === 'function') {
              window[cb](resp);
            }
          } catch (e) {}
          var listeners = (state.boundHandlers['CLIENT_USER_LOCATION'] || []).slice();
          for (var i = 0; i < listeners.length; i++) {
            try { listeners[i](resp); } catch (e) {}
          }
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
              if (name === 'CLIENT_USER_LOCATION' && typeof handler === 'function') {
                state.boundHandlers[name] = state.boundHandlers[name] || [];
                if (state.boundHandlers[name].indexOf(handler) === -1) {
                  state.boundHandlers[name].push(handler);
                }
              }
              if (origBind) {
                try { return origBind(name, handler); } catch (e) {}
              }
            };

            var origPost = typeof target.postNotification === 'function'
              ? target.postNotification.bind(target)
              : null;
            target.postNotification = function(name, userInfo) {
              if (name === 'CLIENT_USER_LOCATION') {
                var info = parseMaybeJson(userInfo);
                var id = 'loc_' + (++state.seq);
                if (info && info.callback) {
                  state.callbacks[id] = info.callback;
                }
                window.__tguSignInLoc.requestRealLocation(id);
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
