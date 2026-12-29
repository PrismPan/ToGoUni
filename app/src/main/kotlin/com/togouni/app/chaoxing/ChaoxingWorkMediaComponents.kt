package com.togouni.app.chaoxing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.util.LruCache
import android.webkit.CookieManager
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.togouni.app.ToGoUniApplication
import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.model.ChaoxingWorkAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.theme.MochiTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_REMOTE_IMAGE_BYTES = 20 * 1024 * 1024
private const val MAX_REMOTE_PDF_BYTES = 35 * 1024 * 1024

internal val WORK_IMAGE_MEMORY_CACHE = object : LruCache<String, DecodedWorkImage>(24 * 1024) {
  override fun sizeOf(key: String, value: DecodedWorkImage): Int {
    return ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
  }
}

private val WORK_IMAGE_FETCH_LOCKS = ConcurrentHashMap<String, Mutex>()

/**
 * High-resolution remote question image with authenticated Chaoxing OkHttp/Cookie loading,
 * in-memory LRU caching, proportionate natural sizing for medium equations, long-image indicator,
 * and a true full-screen pinch-to-zoom / double-tap / pan / vertical-scroll Lightbox.
 */
@Composable
internal fun WorkRemoteImage(
  imageUrl: String,
  compact: Boolean = false,
  enableTapZoom: Boolean = true,
) {
  val appContext = LocalContext.current.applicationContext
  val appContainer = remember(appContext) { (appContext as? ToGoUniApplication)?.container }
  val cachedInitial = remember(imageUrl) { WORK_IMAGE_MEMORY_CACHE.get(imageUrl) }
  var loaded by remember(imageUrl) { mutableStateOf(cachedInitial) }
  var loading by remember(imageUrl) { mutableStateOf(cachedInitial == null) }
  var loadFailed by remember(imageUrl) { mutableStateOf(false) }
  var retryTrigger by remember(imageUrl) { mutableIntStateOf(0) }
  var showFullScreen by remember(imageUrl) { mutableStateOf(false) }

  LaunchedEffect(imageUrl, retryTrigger) {
    val hit = WORK_IMAGE_MEMORY_CACHE.get(imageUrl)
    if (hit != null) {
      loaded = hit
      loading = false
      loadFailed = false
      return@LaunchedEffect
    }
    loading = true
    loadFailed = false
    val result = withContext(Dispatchers.IO) {
      fetchHighResWorkImage(
        imageUrl = imageUrl,
        httpClient = appContainer?.chaoxingHttpClient,
        cookieStore = appContainer?.chaoxingCookieStore,
      )
    }
    loaded = result
    loading = false
    loadFailed = result == null
  }

  val img = loaded
  if (img != null) {
    if (img.isBrokenPixel) return

    val isTallImage = img.height > img.width * 1.45f && img.height > 240
    val isFormulaSized = !isTallImage && img.height <= 120 && img.width < 480
    val isMediumOrSmall = !isTallImage && !isFormulaSized && img.width < 480
    val aspect = img.width.toFloat() / img.height.coerceAtLeast(1).toFloat()
    val formulaMaxWidthDp = if (compact) 220f else 320f
    val rawFormulaH = (img.height / 1.6f).coerceIn(22f, if (compact) 38f else 46f)
    val rawFormulaW = rawFormulaH * aspect
    val (formulaWDp, formulaHDp) = if (rawFormulaW > formulaMaxWidthDp) {
      formulaMaxWidthDp to (formulaMaxWidthDp / aspect).coerceAtLeast(18f)
    } else {
      rawFormulaW.coerceAtLeast(18f) to rawFormulaH
    }
    val naturalMaxWidthDp = ((img.width / 1.5f).coerceIn(64f, if (compact) 260f else 360f)).dp
    val cardShape = when {
      isFormulaSized -> MochiRoundedRectangle(8.dp)
      isMediumOrSmall -> MochiRoundedRectangle(10.dp)
      else -> MochiRoundedRectangle(12.dp)
    }
    val cardModifier = when {
      isFormulaSized -> Modifier.clip(cardShape)
      isMediumOrSmall -> Modifier.widthIn(min = 56.dp, max = naturalMaxWidthDp).clip(cardShape)
      else -> Modifier.fillMaxWidth().clip(cardShape)
    }

    MochiSurface(
      shape = cardShape,
      color = Color.White,
      contentColor = Color.Black,
      onClick = if (enableTapZoom) ({ showFullScreen = true }) else null,
      modifier = cardModifier,
    ) {
      Box(
        modifier = when {
          isFormulaSized -> Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
          isMediumOrSmall -> Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
          else -> Modifier.fillMaxWidth()
        },
      ) {
        Image(
          bitmap = img.bitmap,
          contentDescription = "题目图片",
          contentScale = when {
            isTallImage -> ContentScale.Crop
            isFormulaSized || isMediumOrSmall -> ContentScale.Fit
            else -> ContentScale.FillWidth
          },
          alignment = if (isTallImage) Alignment.TopCenter else Alignment.Center,
          filterQuality = FilterQuality.High,
          modifier = when {
            isTallImage -> Modifier
              .fillMaxWidth()
              .height(if (compact) 200.dp else 340.dp)
            isFormulaSized -> Modifier.size(width = formulaWDp.dp, height = formulaHDp.dp)
            isMediumOrSmall -> Modifier.widthIn(min = 40.dp, max = naturalMaxWidthDp)
            else -> Modifier.fillMaxWidth()
          },
        )
        if (!isFormulaSized && !isMediumOrSmall) {
          MochiSurface(
            shape = MochiCapsule,
            color = Color.Black.copy(alpha = 0.68f),
            contentColor = Color.White,
            modifier = Modifier
              .align(Alignment.BottomEnd)
              .padding(8.dp),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              TguIcon(
                name = TguIconNames.ZOOM_IN,
                contentDescription = null,
                size = 14.dp,
                tint = Color.White,
              )
              Text(
                text = if (isTallImage) "长图，点击全屏缩放查看" else "点击全屏缩放",
                style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
              )
            }
          }
        }
      }
    }

    if (showFullScreen) {
      WorkFullScreenImageDialog(
        image = img,
        onDismiss = { showFullScreen = false },
      )
    }
  } else if (loading) {
    MochiSurface(
      shape = MochiRoundedRectangle(12.dp),
      color = MochiTheme.colorScheme.surfaceContainerHigh,
      contentColor = MochiTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier
        .fillMaxWidth()
        .height(if (compact) 42.dp else 84.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        MochiProgressRing(progress = null, size = 15.dp, strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = if (compact) "加载图片…" else "正在加载高清图片…",
          style = MochiTheme.textStyles.labelMedium,
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  } else if (loadFailed) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text = "图片加载失败",
        style = MochiTheme.textStyles.labelSmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
      MochiButton(
        onClick = { retryTrigger++ },
        style = MochiButtonStyle.Text,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
      ) {
        Text("点击重试", style = MochiTheme.textStyles.labelSmall)
      }
    }
  }
}

@Composable
internal fun WorkFullScreenImageDialog(
  image: DecodedWorkImage,
  onDismiss: () -> Unit,
) {
  var scale by remember(image) { mutableFloatStateOf(1f) }
  var offset by remember(image) { mutableStateOf(Offset.Zero) }
  var containerSize by remember { mutableStateOf(IntSize.Zero) }
  var imageSize by remember { mutableStateOf(IntSize.Zero) }
  val verticalScrollState = rememberScrollState()

  fun clampOffset(raw: Offset, currentScale: Float): Offset {
    if (currentScale <= 1.01f) return Offset.Zero
    val baseW = max(containerSize.width, imageSize.width)
    val baseH = max(containerSize.height, imageSize.height)
    val maxX = (baseW * (currentScale - 1f) / 2f).coerceAtLeast(0f)
    val maxY = (baseH * (currentScale - 1f) / 2f).coerceAtLeast(0f)
    return Offset(
      x = raw.x.coerceIn(-maxX, maxX),
      y = raw.y.coerceIn(-maxY, maxY),
    )
  }

  val transformState = rememberTransformableState { zoomChange, panChange, _ ->
    val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
    scale = nextScale
    offset = if (nextScale <= 1.01f) {
      Offset.Zero
    } else {
      clampOffset(offset + panChange, nextScale)
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false,
    ),
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color(0xFF0A0A0A))
        .onSizeChanged { containerSize = it },
    ) {
      // Main scrollable + pinch-zoomable high-res image canvas
      Box(
        modifier = Modifier
          .fillMaxSize()
          .verticalScroll(state = verticalScrollState, enabled = scale <= 1.02f)
          .transformable(
            state = transformState,
            canPan = { scale > 1.02f },
          )
          .pointerInput(image) {
            detectTapGestures(
              onDoubleTap = {
                if (scale > 1.2f) {
                  scale = 1f
                  offset = Offset.Zero
                } else {
                  scale = 2.5f
                  offset = Offset.Zero
                }
              },
            )
          },
        contentAlignment = if (image.height > image.width * 1.3f) Alignment.TopCenter else Alignment.Center,
      ) {
        Image(
          bitmap = image.bitmap,
          contentDescription = "题目高清全屏图",
          contentScale = ContentScale.FillWidth,
          filterQuality = FilterQuality.High,
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 64.dp, bottom = 56.dp)
            .background(Color.White)
            .onSizeChanged { imageSize = it }
            .graphicsLayer {
              scaleX = scale
              scaleY = scale
              translationX = offset.x
              translationY = offset.y
            },
        )
      }

      // Floating Top Toolbar (Zoom %, -, +, Reset, Close)
      Row(
        modifier = Modifier
          .align(Alignment.TopCenter)
          .fillMaxWidth()
          .background(Color.Black.copy(alpha = 0.72f))
          .statusBarsPadding()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "${(scale * 100).roundToInt()}%  双指缩放或双击放大",
          style = MochiTheme.textStyles.labelMedium,
          color = Color.White,
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(2.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          MochiIconButton(
            onClick = {
              val next = (scale - 0.5f).coerceAtLeast(1f)
              scale = next
              offset = clampOffset(offset, next)
            },
            size = MochiButtonDefaults.IconSizeSmall,
            style = MochiButtonStyle.Text,
          ) {
            TguIcon(name = TguIconNames.ZOOM_OUT, contentDescription = "缩小", tint = Color.White, size = 18.dp)
          }
          MochiIconButton(
            onClick = {
              val next = (scale + 0.75f).coerceAtMost(5f)
              scale = next
              offset = clampOffset(offset, next)
            },
            size = MochiButtonDefaults.IconSizeSmall,
            style = MochiButtonStyle.Text,
          ) {
            TguIcon(name = TguIconNames.ZOOM_IN, contentDescription = "放大", tint = Color.White, size = 18.dp)
          }
          MochiIconButton(
            onClick = {
              scale = 1f
              offset = Offset.Zero
            },
            size = MochiButtonDefaults.IconSizeSmall,
            style = MochiButtonStyle.Text,
          ) {
            TguIcon(name = TguIconNames.FIT_SCREEN, contentDescription = "还原", tint = Color.White, size = 18.dp)
          }
          MochiSurface(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.16f),
            contentColor = Color.White,
          ) {
            MochiIconButton(
              onClick = onDismiss,
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Text,
            ) {
              TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭", tint = Color.White, size = 18.dp)
            }
          }
        }
      }

      // Bottom hint bar for tall exam papers
      if (image.height > image.width * 1.45f) {
        MochiSurface(
          shape = MochiCapsule,
          color = Color.Black.copy(alpha = 0.7f),
          contentColor = Color.White,
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = 14.dp),
        ) {
          Text(
            text = if (scale <= 1.02f) "上下滑动浏览整张长图，双击放大看公式" else "拖动查看细节，双击或点还原回到滚动模式",
            style = MochiTheme.textStyles.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
          )
        }
      }
    }
  }
}

internal data class DecodedWorkImage(
  val bitmap: ImageBitmap,
  val width: Int,
  val height: Int,
) {
  val isBrokenPixel: Boolean get() = width <= 2 || height <= 2
  val isInlineFormulaSized: Boolean get() = height <= 120 && width <= 420
}

private const val WORK_IMAGE_UA =
  "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private fun upgradeRemoteImageHttps(rawUrl: String): String {
  val trimmed = rawUrl.trim()
  if (trimmed.startsWith("//")) return "https:$trimmed"
  val parsed = trimmed.toHttpUrlOrNull() ?: return trimmed
  if (parsed.scheme.equals("http", ignoreCase = true)) {
    val host = parsed.host.lowercase()
    if (host != "localhost" && host != "127.0.0.1") {
      return parsed.newBuilder().scheme("https").build().toString()
    }
  }
  return trimmed
}

private fun decodeWorkBitmap(bytes: ByteArray): DecodedWorkImage? {
  if (bytes.isEmpty()) return null
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
  val rawW = bounds.outWidth
  val rawH = bounds.outHeight
  if (rawW <= 0 || rawH <= 0) return null

  // Keep crisp native resolution; only downsample extreme >24MP or >8192px bitmaps to avoid OOM
  var sampleSize = 1
  val pixels = rawW.toLong() * rawH.toLong()
  while ((pixels / (sampleSize.toLong() * sampleSize.toLong())) > 24_000_000L ||
    max(rawW / sampleSize, rawH / sampleSize) > 8192
  ) {
    sampleSize *= 2
  }
  val decodeOpts = BitmapFactory.Options().apply {
    inSampleSize = sampleSize
    inPreferredConfig = Bitmap.Config.ARGB_8888
  }
  val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
  return DecodedWorkImage(
    bitmap = bmp.asImageBitmap(),
    width = bmp.width,
    height = bmp.height,
  )
}

private fun buildMergedCookieHeader(
  url: String,
  cookieStore: PersistentCookieStore?,
): String {
  val merged = LinkedHashMap<String, String>()
  val httpUrl = url.toHttpUrlOrNull()
  if (httpUrl != null && cookieStore != null) {
    cookieStore.loadForRequest(httpUrl).forEach { cookie ->
      if (cookie.name.isNotBlank()) merged[cookie.name] = cookie.value
    }
  }
  runCatching { CookieManager.getInstance().getCookie(url) }
    .getOrNull()
    ?.split(';')
    ?.forEach { pair ->
      val idx = pair.indexOf('=')
      if (idx > 0) {
        val k = pair.substring(0, idx).trim()
        val v = pair.substring(idx + 1).trim()
        if (k.isNotBlank() && !merged.containsKey(k)) {
          merged[k] = v
        }
      }
    }
  return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

private suspend fun fetchImageBytesWithOkHttp(
  client: OkHttpClient,
  startUrl: String,
  referer: String?,
  manualCookieHeader: String?,
): ByteArray? {
  var currentUrl = upgradeRemoteImageHttps(startUrl)
  repeat(5) {
    val reqBuilder = Request.Builder()
      .url(currentUrl)
      .header("User-Agent", WORK_IMAGE_UA)
      .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
      .get()
    if (!referer.isNullOrBlank()) {
      reqBuilder.header("Referer", referer)
    }
    if (!manualCookieHeader.isNullOrBlank()) {
      reqBuilder.header("Cookie", manualCookieHeader)
    }
    client.newCall(reqBuilder.build()).awaitResponse().use { resp ->
      if (resp.code in 300..399) {
        val loc = resp.header("Location")?.trim().orEmpty()
        if (loc.isBlank()) return null
        val next = resp.request.url.resolve(loc)?.toString() ?: loc
        currentUrl = upgradeRemoteImageHttps(next)
        return@repeat
      }
      if (!resp.isSuccessful) return null
      val bodyStream = resp.body?.byteStream() ?: return null
      val out = ByteArrayOutputStream()
      val buf = ByteArray(16 * 1024)
      var total = 0
      while (true) {
        val read = bodyStream.read(buf)
        if (read <= 0) break
        total += read
        if (total > MAX_REMOTE_IMAGE_BYTES) return null
        out.write(buf, 0, read)
      }
      return out.toByteArray()
    }
  }
  return null
}

internal suspend fun fetchHighResWorkImage(
  imageUrl: String,
  httpClient: OkHttpClient? = null,
  cookieStore: PersistentCookieStore? = null,
): DecodedWorkImage? {
  WORK_IMAGE_MEMORY_CACHE.get(imageUrl)?.let { return it }

  val urlLock = WORK_IMAGE_FETCH_LOCKS.computeIfAbsent(imageUrl) { Mutex() }
  return urlLock.withLock {
    WORK_IMAGE_MEMORY_CACHE.get(imageUrl)?.let { return@withLock it }
    fetchHighResWorkImageUncached(imageUrl, httpClient, cookieStore)
  }
}

private suspend fun fetchHighResWorkImageUncached(
  imageUrl: String,
  httpClient: OkHttpClient? = null,
  cookieStore: PersistentCookieStore? = null,
): DecodedWorkImage? {
  if (imageUrl.startsWith("data:", ignoreCase = true)) {
    return runSuspendCatching {
      val commaIdx = imageUrl.indexOf(',')
      if (commaIdx <= 0) return@runSuspendCatching null
      val payload = imageUrl.substring(commaIdx + 1).trim()
      val bytes = Base64.decode(payload, Base64.DEFAULT)
      decodeWorkBitmap(bytes)?.also { WORK_IMAGE_MEMORY_CACHE.put(imageUrl, it) }
    }.getOrNull()
  }

  val targetUrl = upgradeRemoteImageHttps(imageUrl)
  if (httpClient != null) {
    val noRedirectClient = httpClient.newBuilder()
      .connectTimeout(8, TimeUnit.SECONDS)
      .readTimeout(12, TimeUnit.SECONDS)
      .followRedirects(false)
      .followSslRedirects(false)
      .build()

    // Attempt 1: Authenticated OkHttp client (uses PersistentCookieStore CookieJar directly)
    val bytes1 = runSuspendCatching {
      fetchImageBytesWithOkHttp(
        client = noRedirectClient,
        startUrl = targetUrl,
        referer = "https://mooc1-api.chaoxing.com/",
        manualCookieHeader = null,
      )
    }.getOrNull()
    decodeWorkBitmap(bytes1 ?: ByteArray(0))?.let {
      WORK_IMAGE_MEMORY_CACHE.put(imageUrl, it)
      return it
    }

    // Attempt 2 & 3: Bypass CookieJar so BridgeInterceptor never clobbers merged PersistentCookieStore + WebView cookies
    val noCookieJarClient = noRedirectClient.newBuilder()
      .cookieJar(CookieJar.NO_COOKIES)
      .build()
    val mergedCookie = buildMergedCookieHeader(targetUrl, cookieStore)
    for (altReferer in listOf("https://mooc1.chaoxing.com/", null)) {
      val altBytes = runSuspendCatching {
        fetchImageBytesWithOkHttp(
          client = noCookieJarClient,
          startUrl = targetUrl,
          referer = altReferer,
          manualCookieHeader = mergedCookie.ifBlank { null },
        )
      }.getOrNull()
      decodeWorkBitmap(altBytes ?: ByteArray(0))?.let {
        WORK_IMAGE_MEMORY_CACHE.put(imageUrl, it)
        return it
      }
    }
    return null
  }

  // Fallback when no OkHttpClient was provided
  return runSuspendCatching {
    val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
      connectTimeout = 12_000
      readTimeout = 20_000
      instanceFollowRedirects = true
      setRequestProperty("Referer", "https://mooc1-api.chaoxing.com/")
      setRequestProperty("User-Agent", WORK_IMAGE_UA)
      buildMergedCookieHeader(targetUrl, cookieStore)
        .takeIf(String::isNotBlank)
        ?.let { setRequestProperty("Cookie", it) }
    }
    try {
      if (conn.responseCode !in 200..299) return@runSuspendCatching null
      val bytes = conn.inputStream.use { input ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
          val read = input.read(buf)
          if (read <= 0) break
          total += read
          if (total > MAX_REMOTE_IMAGE_BYTES) return@runSuspendCatching null
          out.write(buf, 0, read)
        }
        out.toByteArray()
      }
      decodeWorkBitmap(bytes)?.also { WORK_IMAGE_MEMORY_CACHE.put(imageUrl, it) }
    } finally {
      conn.disconnect()
    }
  }.getOrNull()
}

private enum class AttachmentPreviewKind { VIDEO, PDF, IMAGE, WEB }

private fun classifyAttachmentPreview(att: ChaoxingWorkAttachment): AttachmentPreviewKind {
  val ext = att.fileType.uppercase()
  val lowerUrl = att.url.lowercase().substringBefore('?')
  val lowerName = att.name.lowercase()
  return when {
    ext in setOf("MP4", "MOV", "AVI", "MKV", "WEBM", "M4V") ||
      lowerUrl.endsWith(".mp4") || lowerUrl.endsWith(".mov") || lowerUrl.endsWith(".webm") || lowerUrl.endsWith(".m4v") -> AttachmentPreviewKind.VIDEO
    lowerUrl.endsWith(".pdf") || ext == "PDF" -> AttachmentPreviewKind.PDF
    ext in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF") ||
      lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg") || lowerUrl.endsWith(".png") || lowerUrl.endsWith(".webp") ||
      lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") || lowerName.endsWith(".png") -> AttachmentPreviewKind.IMAGE
    else -> AttachmentPreviewKind.WEB
  }
}

internal fun canPreviewAttachmentNatively(att: ChaoxingWorkAttachment): Boolean {
  return classifyAttachmentPreview(att) != AttachmentPreviewKind.WEB
}

@Composable
internal fun WorkAttachmentRow(
  attachment: ChaoxingWorkAttachment,
  onClick: () -> Unit,
) {
  val ext = attachment.fileType.uppercase()
  val lowerName = attachment.name.lowercase()
  val (iconName, badgeLabel) = when {
    ext in setOf("MP4", "MOV", "AVI", "MKV", "FLV", "WEBM", "M4V") || lowerName.endsWith(".mp4") -> TguIconNames.PLAY_CIRCLE to (ext.ifBlank { "VIDEO" })
    ext in setOf("PPT", "PPTX") || lowerName.endsWith(".ppt") || lowerName.endsWith(".pptx") -> TguIconNames.PRESENTATION to (ext.ifBlank { "PPT" })
    ext == "PDF" || lowerName.endsWith(".pdf") -> TguIconNames.FILE_TEXT to "PDF"
    ext in setOf("DOC", "DOCX", "WPS", "RTF") -> TguIconNames.FILE_TEXT to ext
    ext in setOf("MP3", "WAV", "M4A", "AAC", "OGG") -> TguIconNames.MUSIC to ext
    ext in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF", "HEIC") -> TguIconNames.IMAGE to ext
    ext in setOf("ZIP", "RAR", "7Z") -> TguIconNames.ARCHIVE_ZIP to ext
    else -> TguIconNames.PAPERCLIP to ext
  }
  val actionHint = when (classifyAttachmentPreview(attachment)) {
    AttachmentPreviewKind.VIDEO -> "原生播放"
    AttachmentPreviewKind.PDF -> "原生预览"
    AttachmentPreviewKind.IMAGE -> "高清查看"
    AttachmentPreviewKind.WEB -> "打开"
  }
  TguMochiListRow(
    title = attachment.name,
    subtitle = badgeLabel.takeIf { it.isNotBlank() },
    value = actionHint,
    leading = {
      TguIcon(
        name = iconName,
        contentDescription = null,
        tint = MochiTheme.colorScheme.onSurfaceVariant,
        size = 18.dp,
      )
    },
    leadingStyle = MochiListLeadingStyle.Symbol,
    chevron = true,
    onClick = onClick,
  )
}

@Composable
internal fun WorkNativeAttachmentPreviewDialog(
  attachment: ChaoxingWorkAttachment,
  onDismiss: () -> Unit,
  onOpenInWeb: () -> Unit,
) {
  when (classifyAttachmentPreview(attachment)) {
    AttachmentPreviewKind.VIDEO -> WorkVideoPreviewDialog(attachment, onDismiss, onOpenInWeb)
    AttachmentPreviewKind.PDF -> WorkPdfPreviewDialog(attachment, onDismiss, onOpenInWeb)
    AttachmentPreviewKind.IMAGE -> WorkImageAttachmentDialog(attachment, onDismiss, onOpenInWeb)
    AttachmentPreviewKind.WEB -> LaunchedEffect(attachment.url) { onOpenInWeb() }
  }
}

@Composable
private fun WorkImageAttachmentDialog(
  attachment: ChaoxingWorkAttachment,
  onDismiss: () -> Unit,
  onOpenInWeb: () -> Unit,
) {
  val appContext = LocalContext.current.applicationContext
  val appContainer = remember(appContext) { (appContext as? ToGoUniApplication)?.container }
  var loaded by remember(attachment.url) { mutableStateOf(WORK_IMAGE_MEMORY_CACHE.get(attachment.url)) }
  var failed by remember(attachment.url) { mutableStateOf(false) }
  LaunchedEffect(attachment.url) {
    if (loaded == null) {
      val res = withContext(Dispatchers.IO) {
        fetchHighResWorkImage(
          imageUrl = attachment.url,
          httpClient = appContainer?.chaoxingHttpClient,
          cookieStore = appContainer?.chaoxingCookieStore,
        )
      }
      loaded = res
      failed = res == null
    }
  }
  val img = loaded
  if (img != null) {
    WorkFullScreenImageDialog(image = img, onDismiss = onDismiss)
  } else {
    Dialog(onDismissRequest = onDismiss) {
      MochiSurface(
        shape = MochiRoundedRectangle(18.dp),
        color = MochiTheme.colorScheme.surface,
        contentColor = MochiTheme.colorScheme.onSurface,
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          if (failed) {
            Text("图片附件加载失败，可改用官方页查看", style = MochiTheme.textStyles.body)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              MochiButton(onClick = onDismiss, style = MochiButtonStyle.Text) {
                Text("关闭")
              }
              MochiButton(onClick = onOpenInWeb, style = MochiButtonStyle.Tonal) {
                Text("官方页打开")
              }
            }
          } else {
            MochiProgressRing(progress = null, size = 24.dp, strokeWidth = 2.dp)
            Text("正在加载高清图片…", style = MochiTheme.textStyles.bodySmall)
          }
        }
      }
    }
  }
}

@Composable
private fun WorkVideoPreviewDialog(
  attachment: ChaoxingWorkAttachment,
  onDismiss: () -> Unit,
  onOpenInWeb: () -> Unit,
) {
  var playbackError by remember(attachment.url) { mutableStateOf(false) }
  var buffering by remember(attachment.url) { mutableStateOf(true) }
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
  ) {
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0A0A0A))) {
      if (!playbackError) {
        MochiMaterialsScope(MochiMaterials()) {
          AndroidView(
            factory = { ctx ->
              VideoView(ctx).apply {
                val headers = HashMap<String, String>()
                headers["Referer"] = "https://mooc1-api.chaoxing.com/"
                headers["User-Agent"] = WORK_IMAGE_UA
                runCatching { CookieManager.getInstance().getCookie(attachment.url) }
                  .getOrNull()?.takeIf(String::isNotBlank)?.let { headers["Cookie"] = it }
                val mc = MediaController(ctx)
                mc.setAnchorView(this)
                setMediaController(mc)
                setOnPreparedListener { mp ->
                  buffering = false
                  mp.isLooping = false
                  start()
                }
                setOnErrorListener { _, _, _ ->
                  buffering = false
                  playbackError = true
                  true
                }
                setVideoURI(Uri.parse(attachment.url), headers)
              }
            },
            modifier = Modifier.fillMaxSize().padding(top = 64.dp, bottom = 24.dp),
          )
        }
      }
      if (buffering && !playbackError) {
        MochiProgressRing(
          progress = null,
          color = Color.White,
          modifier = Modifier.align(Alignment.Center),
        )
      }
      if (playbackError) {
        Column(
          modifier = Modifier.align(Alignment.Center).padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "当前视频格式暂不支持直接播放，或需要验证登录状态",
            color = Color.White,
            style = MochiTheme.textStyles.body,
          )
          MochiButton(onClick = onOpenInWeb, style = MochiButtonStyle.Tonal) {
            Text("改用应用内官方页播放", maxLines = 1, softWrap = false)
          }
        }
      }
      Row(
        modifier = Modifier
          .align(Alignment.TopCenter)
          .fillMaxWidth()
          .background(Color.Black.copy(alpha = 0.75f))
          .statusBarsPadding()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = attachment.name,
          style = MochiTheme.textStyles.labelLarge,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        MochiButton(onClick = onOpenInWeb, style = MochiButtonStyle.Text) {
          Text("官方页", color = Color.White)
        }
        MochiIconButton(
          onClick = onDismiss,
          size = MochiButtonDefaults.IconSizeSmall,
          style = MochiButtonStyle.Text,
        ) {
          TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭", tint = Color.White, size = 18.dp)
        }
      }
    }
  }
}

@Composable
private fun WorkPdfPreviewDialog(
  attachment: ChaoxingWorkAttachment,
  onDismiss: () -> Unit,
  onOpenInWeb: () -> Unit,
) {
  val context = LocalContext.current
  var pdfDoc by remember(attachment.url) { mutableStateOf<LazyPdfDocument?>(null) }
  var loading by remember(attachment.url) { mutableStateOf(true) }
  var failed by remember(attachment.url) { mutableStateOf(false) }

  LaunchedEffect(attachment.url) {
    loading = true
    failed = false
    val opened = withContext(Dispatchers.IO) { downloadAndOpenLazyPdf(context.cacheDir, attachment.url) }
    pdfDoc = opened
    loading = false
    failed = opened == null || opened.pageCount <= 0
  }
  DisposableEffect(pdfDoc) {
    val handle = pdfDoc
    onDispose { handle?.close() }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
  ) {
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF121212))) {
      val doc = pdfDoc
      if (doc != null && doc.pageCount > 0) {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(top = 72.dp, bottom = 32.dp, start = 12.dp, end = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
          flingBehavior = MochiScrollDefaults.flingBehavior(),
        ) {
          items(doc.pageCount, key = { it }) { index ->
            WorkLazyPdfPageItem(doc = doc, pageIndex = index, totalPages = doc.pageCount)
          }
        }
      } else if (loading) {
        Column(
          modifier = Modifier.align(Alignment.Center),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          MochiProgressRing(progress = null, color = Color.White)
          Text("正在加载课件 / PDF…", color = Color.White, style = MochiTheme.textStyles.labelMedium)
        }
      } else if (failed) {
        Column(
          modifier = Modifier.align(Alignment.Center).padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "该附件暂无法直接预览，请改用官方页面查看",
            color = Color.White,
            style = MochiTheme.textStyles.body,
          )
          MochiButton(onClick = onOpenInWeb, style = MochiButtonStyle.Tonal) {
            Text("用应用内官方页打开", maxLines = 1, softWrap = false)
          }
        }
      }
      Row(
        modifier = Modifier
          .align(Alignment.TopCenter)
          .fillMaxWidth()
          .background(Color.Black.copy(alpha = 0.78f))
          .statusBarsPadding()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = attachment.name,
          style = MochiTheme.textStyles.labelLarge,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        MochiButton(onClick = onOpenInWeb, style = MochiButtonStyle.Text) {
          Text("官方页", color = Color.White)
        }
        MochiIconButton(
          onClick = onDismiss,
          size = MochiButtonDefaults.IconSizeSmall,
          style = MochiButtonStyle.Text,
        ) {
          TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭", tint = Color.White, size = 18.dp)
        }
      }
    }
  }
}

@Composable
private fun WorkLazyPdfPageItem(
  doc: LazyPdfDocument,
  pageIndex: Int,
  totalPages: Int,
) {
  var pageBitmap by remember(doc, pageIndex) { mutableStateOf(doc.getCachedPage(pageIndex)) }
  LaunchedEffect(doc, pageIndex) {
    if (pageBitmap == null) {
      pageBitmap = withContext(Dispatchers.IO) { doc.renderPage(pageIndex) }
    }
  }
  MochiSurface(
    shape = MochiRoundedRectangle(10.dp),
    color = Color.White,
    contentColor = Color.DarkGray,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      val bmp = pageBitmap
      if (bmp != null) {
        Image(
          bitmap = bmp,
          contentDescription = "第 ${pageIndex + 1} 页",
          contentScale = ContentScale.FillWidth,
          filterQuality = FilterQuality.High,
          modifier = Modifier.fillMaxWidth(),
        )
      } else {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(260.dp),
          contentAlignment = Alignment.Center,
        ) {
          MochiProgressRing(progress = null, size = 22.dp, strokeWidth = 2.dp)
        }
      }
      Text(
        text = "第 ${pageIndex + 1} / $totalPages 页",
        style = MochiTheme.textStyles.labelSmall,
        color = Color.DarkGray,
        modifier = Modifier.align(Alignment.End).padding(horizontal = 10.dp, vertical = 4.dp),
      )
    }
  }
}

private class LazyPdfDocument(
  private val file: File,
  private val pfd: ParcelFileDescriptor,
  private val renderer: PdfRenderer,
) {
  val pageCount: Int = renderer.pageCount
  private val renderMutex = Mutex()
  @Volatile private var closed = false
  private val pageCache = object : LruCache<Int, ImageBitmap>(16 * 1024) {
    override fun sizeOf(key: Int, value: ImageBitmap): Int {
      return ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }
  }

  fun getCachedPage(index: Int): ImageBitmap? = pageCache.get(index)

  suspend fun renderPage(index: Int): ImageBitmap? {
    pageCache.get(index)?.let { return it }
    if (closed || index !in 0 until pageCount) return null
    return renderMutex.withLock {
      if (closed) return@withLock null
      pageCache.get(index)?.let { return@withLock it }
      runCatching {
        renderer.openPage(index).use { page ->
          val targetW = 1440
          val scale = targetW.toFloat() / page.width.coerceAtLeast(1)
          val targetH = (page.height * scale).roundToInt().coerceIn(200, 3200)
          val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
          bmp.eraseColor(android.graphics.Color.WHITE)
          page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
          bmp.asImageBitmap().also { pageCache.put(index, it) }
        }
      }.getOrNull()
    }
  }

  fun close() {
    if (closed) return
    closed = true
    pageCache.evictAll()
    runCatching { renderer.close() }
    runCatching { pfd.close() }
    runCatching { file.delete() }
  }
}

private fun downloadAndOpenLazyPdf(cacheDir: File, pdfUrl: String): LazyPdfDocument? {
  var tmpFile: File? = null
  return runCatching {
    val conn = (URL(pdfUrl).openConnection() as HttpURLConnection).apply {
      connectTimeout = 12_000
      readTimeout = 25_000
      instanceFollowRedirects = true
      setRequestProperty("Referer", "https://mooc1-api.chaoxing.com/")
      setRequestProperty(
        "User-Agent",
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
      )
      runCatching { CookieManager.getInstance().getCookie(pdfUrl) }
        .getOrNull()?.takeIf(String::isNotBlank)?.let { setRequestProperty("Cookie", it) }
    }
    val targetFile = File.createTempFile("tgu_work_att_", ".pdf", cacheDir)
    tmpFile = targetFile
    try {
      if (conn.responseCode !in 200..299) {
        targetFile.delete()
        return@runCatching null
      }
      var totalBytes = 0
      var validHeader = false
      conn.inputStream.use { input ->
        FileOutputStream(targetFile).use { output ->
          val buf = ByteArray(16 * 1024)
          while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            if (totalBytes == 0) {
              validHeader = read >= 4 &&
                buf[0] == '%'.code.toByte() &&
                buf[1] == 'P'.code.toByte() &&
                buf[2] == 'D'.code.toByte() &&
                buf[3] == 'F'.code.toByte()
              if (!validHeader) {
                targetFile.delete()
                return@runCatching null
              }
            }
            totalBytes += read
            if (totalBytes > MAX_REMOTE_PDF_BYTES) {
              targetFile.delete()
              return@runCatching null
            }
            output.write(buf, 0, read)
          }
        }
      }
      if (!validHeader || totalBytes < 16) {
        targetFile.delete()
        return@runCatching null
      }
      val pfd = ParcelFileDescriptor.open(targetFile, ParcelFileDescriptor.MODE_READ_ONLY)
      val renderer = try {
        PdfRenderer(pfd)
      } catch (e: Throwable) {
        runCatching { pfd.close() }
        targetFile.delete()
        throw e
      }
      LazyPdfDocument(file = targetFile, pfd = pfd, renderer = renderer)
    } finally {
      conn.disconnect()
    }
  }.onFailure {
    runCatching { tmpFile?.delete() }
  }.getOrNull()
}
