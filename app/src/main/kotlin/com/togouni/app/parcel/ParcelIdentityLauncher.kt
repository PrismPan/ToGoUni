package com.togouni.app.parcel

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import com.togouni.core.model.ParcelPlatform
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bundled preset entry loaded from `assets/parcel_presets.json` so end users get
 * zero-config HandyCode-style login out of the box (tap platform -> log in -> show code).
 */
data class ParcelPresetEntry(
  val url: String = "",
  val loginUrl: String = "",
  val appDeepLink: String = "",
  val qrScanDeepLink: String = "",
  val cookieDomains: List<String> = emptyList(),
  val loginCookieProbeUrl: String = "",
  val sameOriginFrom: String = "",
  val sameOriginTo: String = "",
)

/**
 * Slots for official H5 identity code entry points.
 * Reads bundled presets from `assets/parcel_presets.json`, with optional per-slot override
 * saved in private SharedPreferences if a platform ever changes its path.
 */
enum class ParcelIdentitySlot(
  val prefKey: String,
  val presetKey: String,
  val platform: ParcelPlatform,
  val title: String,
  val subtitle: String,
  val primaryPackage: String,
  val fallbackPackage: String = "",
) {
  CAINIAO_PRIMARY(
    prefKey = "url_cainiao_primary",
    presetKey = "cainiao_primary",
    platform = ParcelPlatform.TAOBAO,
    title = "淘宝校园身份码",
    subtitle = "直达淘宝 App 校园身份码（XN 开头）",
    primaryPackage = "com.taobao.taobao",
  ),
  CAINIAO_SECONDARY(
    prefKey = "url_cainiao_secondary",
    presetKey = "cainiao_secondary",
    platform = ParcelPlatform.TAOBAO,
    title = "淘宝校园待取",
    subtitle = "淘宝校园驿站待取包裹与取件码",
    primaryPackage = "com.taobao.taobao",
  ),
  PINDUODUO(
    prefKey = "url_pinduoduo",
    presetKey = "pinduoduo",
    platform = ParcelPlatform.PINDUODUO,
    title = "拼多多官方身份码",
    subtitle = "身份码与待取包裹（自动启用同源改路防 424）",
    primaryPackage = "com.xunmeng.pinduoduo",
  ),
  JD(
    prefKey = "url_jd",
    presetKey = "jd",
    platform = ParcelPlatform.JD,
    title = "京东校园身份码",
    subtitle = "京东官方校园活码（支持点击横屏放大）",
    primaryPackage = "com.jingdong.app.mall",
  ),
  JD_ORDERS(
    prefKey = "url_jd_orders",
    presetKey = "jd_orders",
    platform = ParcelPlatform.JD,
    title = "京东待取订单",
    subtitle = "京东商城订单与驿站到件查看",
    primaryPackage = "com.jingdong.app.mall",
  );

  companion object {
    fun resolve(platform: ParcelPlatform, useSecondary: Boolean): ParcelIdentitySlot = when (platform) {
      ParcelPlatform.CAINIAO, ParcelPlatform.TAOBAO ->
        if (useSecondary) CAINIAO_SECONDARY else CAINIAO_PRIMARY
      ParcelPlatform.PINDUODUO -> PINDUODUO
      ParcelPlatform.JD -> if (useSecondary) JD_ORDERS else JD
      ParcelPlatform.NOTIFICATION, ParcelPlatform.MANUAL -> CAINIAO_PRIMARY
    }
  }
}

/**
 * Launches official parcel apps (using bundled deep links when available) or opens the
 * bundled/user-configured official HTTPS identity pages inside [ParcelWebIdentityActivity].
 */
object ParcelIdentityLauncher {

  private const val PREFS_NAME = "togouni_parcel_identity_prefs"
  private const val PRESET_ASSET_FILE = "parcel_presets.json"
  private const val KEY_PDD_EMBED_MODE = "pdd_embed_mode_enabled"
  private const val KEY_AUTO_SYNC_ENABLED = "parcel_auto_sync_enabled"
  private const val KEY_LAST_SYNC_MS = "parcel_last_sync_ms"
  private const val KEY_WAYBILL_AUTO_SYNC_ENABLED = "parcel_waybill_auto_sync_enabled"
  private const val KEY_WAYBILL_LAST_SYNC_MS = "parcel_waybill_last_sync_ms"
  private const val KEY_SAME_ORIGIN_FROM_SUFFIX = "_same_origin_from"
  private const val KEY_SAME_ORIGIN_TO_SUFFIX = "_same_origin_to"

  @Volatile
  private var cachedPresets: Map<String, ParcelPresetEntry>? = null

  private fun loadPresets(context: Context): Map<String, ParcelPresetEntry> {
    cachedPresets?.let { return it }
    val loaded: Map<String, ParcelPresetEntry> = runCatching {
      val raw = context.applicationContext.assets.open(PRESET_ASSET_FILE).bufferedReader().use { it.readText() }
      val root = JSONObject(raw)
      buildMap {
        val keys = root.keys()
        while (keys.hasNext()) {
          val key = keys.next()
          val obj = root.optJSONObject(key) ?: continue
          val domainsArr = obj.optJSONArray("cookieDomains")
          val domains = buildList {
            if (domainsArr != null) {
              for (i in 0 until domainsArr.length()) {
                val d = domainsArr.optString(i).trim()
                if (d.isNotEmpty()) add(d)
              }
            }
          }
          put(
            key,
            ParcelPresetEntry(
              url = obj.optString("url").trim(),
              loginUrl = obj.optString("loginUrl").trim(),
              appDeepLink = obj.optString("appDeepLink").trim(),
              qrScanDeepLink = obj.optString("qrScanDeepLink").trim(),
              cookieDomains = domains,
              loginCookieProbeUrl = obj.optString("loginCookieProbeUrl").trim(),
              sameOriginFrom = obj.optString("sameOriginFrom").trim(),
              sameOriginTo = obj.optString("sameOriginTo").trim(),
            ),
          )
        }
      }
    }.getOrDefault(emptyMap())
    cachedPresets = loaded
    return loaded
  }

  private fun getPreset(context: Context, slot: ParcelIdentitySlot): ParcelPresetEntry? =
    loadPresets(context)[slot.presetKey]

  /** Returns user override URL if saved, otherwise the bundled preset URL from assets. */
  fun getSavedUrl(context: Context, slot: ParcelIdentitySlot): String {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val custom = prefs.getString(slot.prefKey, "").orEmpty().trim()
    if (isValidHttpsUrl(custom)) return custom
    return getPreset(context, slot)?.url.orEmpty().trim()
  }

  fun saveUrl(context: Context, slot: ParcelIdentitySlot, url: String) {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().putString(slot.prefKey, url.trim()).apply()
  }

  fun getSameOriginRule(context: Context, slot: ParcelIdentitySlot): Pair<String, String> {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val customFrom = prefs.getString("${slot.prefKey}$KEY_SAME_ORIGIN_FROM_SUFFIX", "").orEmpty().trim()
    val customTo = prefs.getString("${slot.prefKey}$KEY_SAME_ORIGIN_TO_SUFFIX", "").orEmpty().trim()
    if (customFrom.isNotBlank() && customTo.isNotBlank()) {
      return customFrom to customTo
    }
    val preset = getPreset(context, slot)
    return preset?.sameOriginFrom.orEmpty().trim() to preset?.sameOriginTo.orEmpty().trim()
  }

  fun saveSameOriginRule(context: Context, slot: ParcelIdentitySlot, fromPrefix: String, toPrefix: String) {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit()
      .putString("${slot.prefKey}$KEY_SAME_ORIGIN_FROM_SUFFIX", fromPrefix.trim())
      .putString("${slot.prefKey}$KEY_SAME_ORIGIN_TO_SUFFIX", toPrefix.trim())
      .apply()
  }

  fun isPddEmbedModeEnabled(context: Context): Boolean = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    .getBoolean(KEY_PDD_EMBED_MODE, true)

  fun setPddEmbedModeEnabled(context: Context, enabled: Boolean) {
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(KEY_PDD_EMBED_MODE, enabled)
      .apply()
  }

  fun isAutoSyncEnabled(context: Context): Boolean = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    .getBoolean(KEY_AUTO_SYNC_ENABLED, true)

  fun setAutoSyncEnabled(context: Context, enabled: Boolean) {
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(KEY_AUTO_SYNC_ENABLED, enabled)
      .apply()
  }

  fun getLastSyncTimestampMs(context: Context): Long = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    .getLong(KEY_LAST_SYNC_MS, 0L)

  fun markSyncedNow(context: Context) {
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis())
      .apply()
  }

  fun isWaybillAutoSyncEnabled(context: Context): Boolean = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    .getBoolean(KEY_WAYBILL_AUTO_SYNC_ENABLED, true)

  fun setWaybillAutoSyncEnabled(context: Context, enabled: Boolean) {
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(KEY_WAYBILL_AUTO_SYNC_ENABLED, enabled)
      .apply()
  }

  fun getWaybillLastSyncTimestampMs(context: Context): Long = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    .getLong(KEY_WAYBILL_LAST_SYNC_MS, 0L)

  fun markWaybillSyncedNow(context: Context) {
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putLong(KEY_WAYBILL_LAST_SYNC_MS, System.currentTimeMillis())
      .apply()
  }

  fun getLoginUrl(context: Context, slot: ParcelIdentitySlot): String =
    getPreset(context, slot)?.loginUrl.orEmpty().trim()

  fun getCookieDomains(context: Context, slot: ParcelIdentitySlot): List<String> {
    val preset = getPreset(context, slot)
    val targetUrl = getSavedUrl(context, slot)
    val host = runCatching { Uri.parse(targetUrl).host.orEmpty() }.getOrDefault("")
    return buildList {
      preset?.cookieDomains?.forEach { if (it.isNotBlank()) add(it.trim()) }
      if (host.isNotBlank()) {
        add(host)
        val parts = host.split('.')
        if (parts.size >= 3) add(parts.takeLast(2).joinToString("."))
      }
    }.distinct()
  }

  fun isValidHttpsUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("https://", ignoreCase = true)) return false
    val host = runCatching { Uri.parse(trimmed).host.orEmpty() }.getOrDefault("")
    return host.contains('.') && host.length >= 4
  }

  /**
   * Local read-only check of whether WebView already has a login session cookie for [slot].
   * Never persists or exports cookie values — returns only a display boolean.
   */
  fun hasSessionCookie(context: Context, slot: ParcelIdentitySlot): Boolean {
    val preset = getPreset(context, slot)
    val probe = preset?.loginCookieProbeUrl?.takeIf { it.isNotBlank() }
      ?: getSavedUrl(context, slot)
    if (!isValidHttpsUrl(probe)) return false
    val raw = runCatching { CookieManager.getInstance().getCookie(probe).orEmpty() }.getOrDefault("")
    if (raw.isBlank()) return false
    return when (slot.platform) {
      ParcelPlatform.CAINIAO, ParcelPlatform.TAOBAO ->
        raw.contains("cookie2=") || raw.contains("_tb_token_=") || raw.contains("unb=")
      ParcelPlatform.PINDUODUO ->
        raw.contains("PDDAccessToken=") || raw.contains("pdd_user_id=")
      ParcelPlatform.JD ->
        raw.contains("pt_key=") || raw.contains("pt_pin=")
      else -> false
    }
  }

  fun openOfficialApp(context: Context, platform: ParcelPlatform): Boolean {
    val slot = ParcelIdentitySlot.resolve(platform, useSecondary = false)
    val deepLink = getPreset(context, slot)?.appDeepLink.orEmpty().trim()
    if (deepLink.isNotBlank()) {
      val openedViaDeepLink = runCatching {
        context.startActivity(
          Intent(Intent.ACTION_VIEW, Uri.parse(deepLink)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          },
        )
        true
      }.getOrDefault(false)
      if (openedViaDeepLink) return true
    }

    val candidates = listOf(slot.primaryPackage, slot.fallbackPackage).filter { it.isNotBlank() }
    val pm = context.packageManager
    for (pkg in candidates) {
      val intent = pm.getLaunchIntentForPackage(pkg) ?: continue
      val launched = runCatching {
        context.startActivity(intent)
        true
      }.getOrDefault(false)
      if (launched) return true
    }
    return false
  }

  /**
   * Opens [ParcelWebIdentityActivity] directly with the bundled (or user-overridden)
   * official H5 URL and automatic same-origin rewrite rules.
   */
  fun launchIdentityContainer(
    context: Context,
    slot: ParcelIdentitySlot,
    antiScreenshot: Boolean,
  ): Boolean {
    val targetUrl = getSavedUrl(context, slot)
    if (!isValidHttpsUrl(targetUrl)) return false

    val preset = getPreset(context, slot)
    val host = runCatching { Uri.parse(targetUrl).host.orEmpty() }.getOrDefault("")
    val domains = buildList {
      preset?.cookieDomains?.forEach { if (it.isNotBlank()) add(it.trim()) }
      if (host.isNotBlank()) {
        add(host)
        val parts = host.split('.')
        if (parts.size >= 3) {
          add(parts.takeLast(2).joinToString("."))
        }
      }
    }.distinct()

    val (sameOriginFrom, sameOriginTo) = getSameOriginRule(context, slot)

    val intent = ParcelWebIdentityActivity.createIntent(
      context = context,
      title = slot.title,
      url = targetUrl,
      loginUrl = preset?.loginUrl.orEmpty(),
      appPackage = slot.primaryPackage,
      appDeepLink = preset?.appDeepLink.orEmpty(),
      cookieDomains = domains,
      antiScreenshot = antiScreenshot,
      boostBrightness = true,
      sameOriginFrom = sameOriginFrom,
      sameOriginTo = sameOriginTo,
    )
    return runCatching {
      context.startActivity(intent)
      true
    }.getOrDefault(false)
  }

  private val qrSaveInFlight = AtomicBoolean(false)
  @Volatile
  private var lastSavedQrUri: Uri? = null

  /**
   * HandyCode-aligned PDD QR login helper:
   * Frames the official login QR code onto a crisp 640x640 white PNG in Pictures/ToGoUni
   * and jumps straight to PDD App's built-in QR scanner so users stay signed in simultaneously
   * without kicking out their main PDD mobile app account.
   */
  fun savePddQrAndOpenScanner(
    context: Context,
    base64Png: String,
    onResult: (String) -> Unit,
  ) {
    if (base64Png.length < 64 || base64Png.length > 512_000) return
    if (!qrSaveInFlight.compareAndSet(false, true)) return
    val appContext = context.applicationContext
    val mainHandler = Handler(Looper.getMainLooper())
    val qrScanDeepLink = getPreset(appContext, ParcelIdentitySlot.PINDUODUO)?.qrScanDeepLink.orEmpty().trim()
    Thread {
      var decoded: Bitmap? = null
      var framed: Bitmap? = null
      var message = "已保存二维码，请在拼多多「扫一扫 → 相册」选择第一张图确认登录"
      try {
        val raw = Base64.decode(base64Png, Base64.DEFAULT)
        decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size)
        if (decoded == null || decoded.width < 64 || decoded.height < 64 || decoded.width > 2048 || decoded.height > 2048) {
          message = "二维码尚未准备好，请稍后重试"
        } else {
          framed = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
          val canvas = Canvas(framed)
          canvas.drawColor(Color.WHITE)
          val paint = Paint().apply { isFilterBitmap = false }
          canvas.drawBitmap(decoded, null, Rect(64, 64, 576, 576), paint)
          val resolver = appContext.contentResolver
          lastSavedQrUri?.let { old -> runCatching { resolver.delete(old, null, null) } }
          val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "togouni_pdd_qr_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
              put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ToGoUni")
              put(MediaStore.Images.Media.IS_PENDING, 1)
            }
          }
          val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
          if (uri == null) {
            message = "无法保存到相册，请先截图再用拼多多扫码"
          } else {
            resolver.openOutputStream(uri)?.use { out ->
              if (!framed.compress(Bitmap.CompressFormat.PNG, 100, out)) error("compress failed")
              out.flush()
            } ?: error("openOutputStream null")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
              resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }
            lastSavedQrUri = uri
            mainHandler.post {
              val launched = if (qrScanDeepLink.isNotBlank()) {
                runCatching {
                  appContext.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(qrScanDeepLink)).apply {
                      setPackage(ParcelIdentitySlot.PINDUODUO.primaryPackage)
                      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                  )
                  true
                }.getOrDefault(false)
              } else {
                false
              }
              if (!launched) {
                val openedApp = openOfficialApp(appContext, ParcelPlatform.PINDUODUO)
                if (!openedApp) {
                  onResult("二维码已保存到相册，请手动打开拼多多扫一扫相册选图")
                  return@post
                }
              }
              onResult(message)
            }
            return@Thread
          }
        }
      } catch (_: Throwable) {
        message = "保存二维码失败，请先截图再用拼多多扫码"
      } finally {
        decoded?.recycle()
        framed?.recycle()
        qrSaveInFlight.set(false)
      }
      mainHandler.post { onResult(message) }
    }.start()
  }
}
