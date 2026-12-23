package com.togouni.app.hub

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.PowerManager
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.performance.recommendPerformanceTier
import com.togouni.core.designsystem.theme.TguThemeMode
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.SurfaceProfile
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Local wallpaper storage helper: copies a PhotoPicker image into app-private storage,
 * downsampled safely to avoid OOM and independent of transient content-URI permissions.
 */
object TguWallpaperStore {
  private const val WALLPAPER_FILENAME = "tgu_custom_wallpaper.jpg"
  private const val BLUR_CACHE_PREFIX = "tgu_wallpaper_blur_"
  private const val MAX_DIMENSION_PX = 1600
  private const val PREBLUR_MAX_DIMENSION_PX = 420

  suspend fun importFromUri(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val resolver = context.contentResolver
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
      val maxEdge = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
      var sampleSize = 1
      while (maxEdge / (sampleSize * 2) >= MAX_DIMENSION_PX) {
        sampleSize *= 2
      }
      val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
      val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        ?: error("无法读取所选图片")
      val orientation = runCatching {
        resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
      }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
      val oriented = applyExifOrientation(decoded, orientation)
      val outFile = File(context.filesDir, WALLPAPER_FILENAME)
      val tempFile = File(context.filesDir, "$WALLPAPER_FILENAME.tmp")
      FileOutputStream(tempFile).use { fos ->
        oriented.compress(Bitmap.CompressFormat.JPEG, 90, fos)
      }
      if (oriented !== decoded) {
        decoded.recycle()
      }
      oriented.recycle()
      if (outFile.exists()) outFile.delete()
      check(tempFile.renameTo(outFile)) { "保存壁纸文件失败" }
      clearPreBlurredCaches(context)
      // Append timestamp query token so Compose re-reads updated bytes at the same file path.
      "${outFile.absolutePath}?t=${System.currentTimeMillis()}"
    }
  }

  private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
      ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
      ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
      ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
        matrix.setRotate(180f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_TRANSPOSE -> {
        matrix.setRotate(90f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
      ExifInterface.ORIENTATION_TRANSVERSE -> {
        matrix.setRotate(-90f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
      else -> return bitmap
    }
    return runCatching {
      Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
  }

  suspend fun clearWallpaper(context: Context) = withContext(Dispatchers.IO) {
    runCatching {
      File(context.filesDir, WALLPAPER_FILENAME).delete()
      clearPreBlurredCaches(context)
    }
    Unit
  }

  private fun clearPreBlurredCaches(context: Context, keepFileName: String? = null) {
    runCatching {
      context.cacheDir.listFiles()?.forEach { f ->
        if (f.isFile && f.name.startsWith(BLUR_CACHE_PREFIX) && f.name != keepFileName) {
          f.delete()
        }
      }
    }
  }

  /**
   * Generates or loads a cached static downsampled pure-Kotlin box-blurred bitmap for [VisualPerformanceTier.BALANCED],
   * avoiding per-frame GPU blur passes while remaining 100% software-safe on Dispatchers.IO.
   */
  suspend fun loadPreBlurredBitmap(
    context: Context,
    pathWithToken: String?,
    blurDp: Float,
  ): ImageBitmap? = withContext(Dispatchers.IO) {
    val raw = pathWithToken?.trim().orEmpty()
    val cleanPath = raw.substringBefore('?').trim()
    if (cleanPath.isBlank()) return@withContext null
    val srcFile = File(cleanPath)
    if (!srcFile.exists() || srcFile.length() <= 0L) return@withContext null

    val quantizedBlur = blurDp.roundToInt().coerceIn(0, 28)
    if (quantizedBlur <= 0) return@withContext loadBitmap(pathWithToken)

    val token = raw.substringAfter("?t=", "").filter(Char::isLetterOrDigit).ifBlank { srcFile.lastModified().toString() }
    val cacheName = "${BLUR_CACHE_PREFIX}${token}_b${quantizedBlur}.jpg"
    val cacheFile = File(context.cacheDir, cacheName)
    if (cacheFile.exists() && cacheFile.length() > 0L) {
      val cached = runCatching {
        BitmapFactory.decodeFile(cacheFile.absolutePath)?.asImageBitmap()
      }.getOrNull()
      if (cached != null) return@withContext cached
    }

    runCatching {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeFile(srcFile.absolutePath, bounds)
      val maxEdge = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
      var sample = 1
      while (maxEdge / (sample * 2) >= PREBLUR_MAX_DIMENSION_PX) {
        sample *= 2
      }
      val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }
      val small = BitmapFactory.decodeFile(srcFile.absolutePath, decodeOpts) ?: return@runCatching null
      val radius = (quantizedBlur * 0.55f).roundToInt().coerceIn(2, 16)
      val blurred = fastSeparableBoxBlur(small, radius = radius, passes = 2)
      if (blurred !== small) small.recycle()
      clearPreBlurredCaches(context, keepFileName = cacheName)
      runCatching {
        FileOutputStream(cacheFile).use { fos ->
          blurred.compress(Bitmap.CompressFormat.JPEG, 86, fos)
        }
      }
      blurred.asImageBitmap()
    }.getOrNull()
  }

  private fun fastSeparableBoxBlur(source: Bitmap, radius: Int, passes: Int): Bitmap {
    val w = source.width
    val h = source.height
    if (w <= 2 || h <= 2 || radius <= 0) return source
    val srcPixels = IntArray(w * h)
    val tmpPixels = IntArray(w * h)
    source.getPixels(srcPixels, 0, w, 0, 0, w, h)
    val window = radius * 2 + 1

    repeat(passes.coerceIn(1, 3)) {
      // Horizontal pass
      for (y in 0 until h) {
        val rowOffset = y * w
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (dx in -radius..radius) {
          val px = srcPixels[rowOffset + dx.coerceIn(0, w - 1)]
          rSum += (px shr 16) and 0xFF
          gSum += (px shr 8) and 0xFF
          bSum += px and 0xFF
        }
        for (x in 0 until w) {
          tmpPixels[rowOffset + x] = (0xFF shl 24) or ((rSum / window) shl 16) or ((gSum / window) shl 8) or (bSum / window)
          val outPx = srcPixels[rowOffset + (x - radius).coerceIn(0, w - 1)]
          val inPx = srcPixels[rowOffset + (x + radius + 1).coerceIn(0, w - 1)]
          rSum += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
          gSum += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
          bSum += (inPx and 0xFF) - (outPx and 0xFF)
        }
      }
      // Vertical pass
      for (x in 0 until w) {
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (dy in -radius..radius) {
          val px = tmpPixels[dy.coerceIn(0, h - 1) * w + x]
          rSum += (px shr 16) and 0xFF
          gSum += (px shr 8) and 0xFF
          bSum += px and 0xFF
        }
        for (y in 0 until h) {
          srcPixels[y * w + x] = (0xFF shl 24) or ((rSum / window) shl 16) or ((gSum / window) shl 8) or (bSum / window)
          val outPx = tmpPixels[(y - radius).coerceIn(0, h - 1) * w + x]
          val inPx = tmpPixels[(y + radius + 1).coerceIn(0, h - 1) * w + x]
          rSum += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
          gSum += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
          bSum += (inPx and 0xFF) - (outPx and 0xFF)
        }
      }
    }
    return Bitmap.createBitmap(srcPixels, w, h, Bitmap.Config.ARGB_8888)
  }

  suspend fun loadBitmap(pathWithToken: String?): ImageBitmap? = withContext(Dispatchers.IO) {
    val cleanPath = pathWithToken?.substringBefore('?')?.trim().orEmpty()
    if (cleanPath.isBlank()) return@withContext null
    val file = File(cleanPath)
    if (!file.exists() || file.length() <= 0L) return@withContext null
    runCatching {
      val opts = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.RGB_565
      }
      BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
    }.getOrNull()
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalizationSheetContent(
  state: TguHubUiState,
  currentColumns: Int,
  sharedWallpaperBitmap: ImageBitmap? = null,
  onSelectTheme: (TguThemeMode) -> Unit,
  onSelectLayoutMode: (TguLayoutMode) -> Unit,
  onSelectPerformanceTier: (VisualPerformanceTier) -> Unit = {},
  onPickWallpaper: () -> Unit,
  onClearWallpaper: () -> Unit,
  onUpdateWallpaperEffects: (wallpaperBlurDp: Float, wallpaperScrimAlpha: Float, cardBlurDp: Float, cardOpacity: Float) -> Unit,
) {
  val context = LocalContext.current
  val recommendedTier = remember(context) {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    recommendPerformanceTier(
      isLowRamDevice = am?.isLowRamDevice == true,
      isPowerSaveMode = pm?.isPowerSaveMode == true,
    )
  }
  val tier = state.visualPerformanceTier
  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val loadedFallbackBitmap by produceState<ImageBitmap?>(
    initialValue = sharedWallpaperBitmap,
    key1 = state.customWallpaperPath,
    key2 = sharedWallpaperBitmap,
  ) {
    value = sharedWallpaperBitmap ?: TguWallpaperStore.loadBitmap(state.customWallpaperPath)
  }
  val previewBitmap = sharedWallpaperBitmap ?: loadedFallbackBitmap
  val hasWallpaper = previewBitmap != null
  val previewHazeState = rememberHazeState()
  var showClearWallpaperConfirm by remember { mutableStateOf(false) }

  // Independent local slider drafts drive 60fps Haze preview with zero DataStore disk churn;
  // values commit to ViewModel/DataStore only in Slider.onValueChangeFinished.
  var wallpaperBlurDraft by remember(state.wallpaperBlurDp) { mutableFloatStateOf(state.wallpaperBlurDp) }
  var wallpaperScrimDraft by remember(state.wallpaperScrimAlpha) { mutableFloatStateOf(state.wallpaperScrimAlpha) }
  var cardBlurDraft by remember(state.cardBlurDp) { mutableFloatStateOf(state.cardBlurDp) }
  var cardOpacityDraft by remember(state.cardOpacity) { mutableFloatStateOf(state.cardOpacity) }
  fun commitWallpaperDrafts() {
    onUpdateWallpaperEffects(wallpaperBlurDraft, wallpaperScrimDraft, cardBlurDraft, cardOpacityDraft)
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Column {
        Text(
          text = "个性化设置",
          style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        )
        Text(
          text = "统一管理深浅色、自定义壁纸与卡片毛玻璃效果",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    // 1. Live Interactive Preview Card (real Haze glass backdrop matching main screen TguBentoCard)
    item {
      val previewShape = RoundedCornerShape(22.dp)
      val mockCardShape = RoundedCornerShape(18.dp)
      val scrimBase = if (isDark) Color.Black else Color.White
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(148.dp)
          .clip(previewShape)
          .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), previewShape),
      ) {
        // Dedicated sibling backdrop Box as Haze source (does not wrap the foreground card)
        Box(
          modifier = Modifier
            .fillMaxSize()
            .hazeSource(previewHazeState),
        ) {
          if (previewBitmap != null) {
            val blurMod = if (tier.supportsLiveWallpaperBlur && wallpaperBlurDraft > 0.5f) {
              Modifier.blur((wallpaperBlurDraft * 0.7f).dp)
            } else if (tier.supportsPreBlurredWallpaper && wallpaperBlurDraft > 0.5f) {
              Modifier.blur((wallpaperBlurDraft * 0.45f).dp)
            } else {
              Modifier
            }
            Image(
              bitmap = previewBitmap,
              contentDescription = "壁纸预览",
              contentScale = ContentScale.Crop,
              modifier = Modifier
                .fillMaxSize()
                .then(blurMod),
            )
            val effectivePreviewScrim = if (tier == VisualPerformanceTier.LITE) {
              (wallpaperScrimDraft + 0.14f).coerceIn(0.24f, 0.72f)
            } else {
              wallpaperScrimDraft.coerceIn(0f, 0.65f)
            }
            Box(
              modifier = Modifier
                .fillMaxSize()
                .background(scrimBase.copy(alpha = effectivePreviewScrim)),
            )
          } else {
            Box(
              modifier = Modifier
                .fillMaxSize()
                .background(
                  Brush.linearGradient(
                    listOf(
                      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                      MaterialTheme.colorScheme.surfaceContainerHigh,
                      MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                    ),
                  ),
                ),
            )
          }
        }

        // Mock Bento Glass Card inside preview with real Haze backdrop blur
        Box(
          modifier = Modifier
            .align(Alignment.Center)
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        ) {
          val baseContainer = MaterialTheme.colorScheme.surfaceContainerLow
          val usePreviewGlass = tier.supportsLiveCardGlass && hasWallpaper && cardBlurDraft >= 1f
          val mockTint = if (hasWallpaper) {
            val alpha = when (tier) {
              VisualPerformanceTier.HIGH -> cardOpacityDraft.coerceIn(0.45f, 0.96f)
              VisualPerformanceTier.BALANCED -> (cardOpacityDraft + 0.14f).coerceIn(0.84f, 0.97f)
              VisualPerformanceTier.LITE -> 0.95f
            }
            baseContainer.copy(alpha = alpha)
          } else {
            baseContainer
          }
          val previewGlassMod = if (usePreviewGlass) {
            val blurRadiusDp = cardBlurDraft.coerceIn(1f, 26f).dp
            val fallbackColor = baseContainer.copy(alpha = (cardOpacityDraft + 0.14f).coerceIn(0.55f, 0.96f))
            val style = remember(mockTint, fallbackColor, blurRadiusDp) {
              GlassStyle.clear.then {
                shape(mockCardShape)
                surfaceProfile(SurfaceProfile.Squircle)
                optics {
                  copy(
                    refractionStrength = 0.0f,
                    refractionDisplacement = 0.dp,
                    blurRadius = OpticalSizeValue.Fixed(blurRadiusDp),
                  )
                }
                specularIntensity(0.24f)
                chromaticAberrationStrength(0f)
                tint(mockTint)
                fallbackColor(fallbackColor)
              }
            }
            Modifier.hazeGlass(
              input = HazeInput.Sources(previewHazeState),
              style = style,
            )
          } else {
            Modifier
          }
          Surface(
            shape = mockCardShape,
            color = if (usePreviewGlass) Color.Transparent else mockTint,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = androidx.compose.foundation.BorderStroke(
              width = 0.9.dp,
              color = if (hasWallpaper) {
                Color.White.copy(alpha = if (isDark) 0.28f else 0.75f)
              } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
              },
            ),
            modifier = Modifier
              .fillMaxWidth()
              .clip(mockCardShape)
              .then(previewGlassMod),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = if (hasWallpaper) "自定义壁纸已启用" else "系统原生背景",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                  text = if (hasWallpaper) {
                    "壁纸模糊 ${wallpaperBlurDraft.roundToInt()} · 卡片模糊 ${cardBlurDraft.roundToInt()} · 不透明度 ${(cardOpacityDraft * 100).roundToInt()}%"
                  } else {
                    "选择一张照片即可体验全局模糊与毛玻璃卡片"
                  },
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }
      }
    }

    // 2. Light / Dark Mode
    item {
      TguBentoCard(contentPadding = 16.dp) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            PersonalizationSectionBadge(
              icon = Icons.Rounded.Palette,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
              text = "深浅色模式",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
          }
          PersonalizationSlidingPill(
            labels = TguThemeMode.entries.map { it.label },
            selectedIndex = TguThemeMode.entries.indexOf(state.themeMode).coerceAtLeast(0),
            onSelect = { idx -> onSelectTheme(TguThemeMode.entries[idx]) },
          )
        }
      }
    }

    // 2.5 Performance & Rendering Tier (HIGH / BALANCED / LITE)
    item {
      TguBentoCard(contentPadding = 16.dp) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              PersonalizationSectionBadge(
                icon = Icons.Rounded.Speed,
                tint = MaterialTheme.colorScheme.secondary,
              )
              Spacer(modifier = Modifier.width(10.dp))
              Text(
                text = "流畅度与视觉效果",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              )
            }
            if (recommendedTier != VisualPerformanceTier.HIGH) {
              TguStatusPill(
                label = "推荐 ${recommendedTier.label}",
                dotColor = MaterialTheme.colorScheme.secondary,
              )
            }
          }
          PersonalizationSlidingPill(
            labels = VisualPerformanceTier.entries.map { it.label },
            selectedIndex = VisualPerformanceTier.entries.indexOf(tier).coerceAtLeast(0),
            onSelect = { idx -> onSelectPerformanceTier(VisualPerformanceTier.entries[idx]) },
          )
          Text(
            text = tier.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // 3. Custom Wallpaper & Blur Controls
    item {
      TguBentoCard(contentPadding = 16.dp) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            PersonalizationSectionBadge(
              icon = Icons.Rounded.Wallpaper,
              tint = MaterialTheme.colorScheme.tertiary,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
              Text(
                text = "自定义壁纸与毛玻璃",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              )
              Text(
                text = "调用系统照片选择器，无需授予完整相册权限",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = onPickWallpaper,
              shape = RoundedCornerShape(16.dp),
              contentPadding = PaddingValues(vertical = 12.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (hasWallpaper) "更换壁纸" else "选择壁纸")
            }
            if (hasWallpaper) {
              FilledTonalButton(
                onClick = { showClearWallpaperConfirm = true },
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("恢复默认")
              }
            }
          }

          if (hasWallpaper) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            PersonalizationSliderRow(
              icon = Icons.Rounded.BlurOn,
              title = "壁纸模糊强度",
              valueText = "${wallpaperBlurDraft.roundToInt()}",
              value = wallpaperBlurDraft,
              valueRange = 0f..28f,
              onValueChange = { wallpaperBlurDraft = it },
              onValueChangeFinished = ::commitWallpaperDrafts,
            )

            PersonalizationSliderRow(
              icon = Icons.Rounded.Palette,
              title = "壁纸压暗遮罩",
              valueText = "${(wallpaperScrimDraft * 100).roundToInt()}%",
              value = wallpaperScrimDraft,
              valueRange = 0f..0.65f,
              onValueChange = { wallpaperScrimDraft = it },
              onValueChangeFinished = ::commitWallpaperDrafts,
            )

            PersonalizationSliderRow(
              icon = Icons.Rounded.AutoAwesome,
              title = "卡片毛玻璃模糊",
              valueText = "${cardBlurDraft.roundToInt()}",
              value = cardBlurDraft,
              valueRange = 0f..26f,
              onValueChange = { cardBlurDraft = it },
              onValueChangeFinished = ::commitWallpaperDrafts,
            )

            PersonalizationSliderRow(
              icon = Icons.Rounded.DashboardCustomize,
              title = "卡片不透明度",
              valueText = "${(cardOpacityDraft * 100).roundToInt()}%",
              value = cardOpacityDraft,
              valueRange = 0.45f..0.96f,
              onValueChange = { cardOpacityDraft = it },
              onValueChangeFinished = ::commitWallpaperDrafts,
            )
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(20.dp)) }
  }

  if (showClearWallpaperConfirm) {
    AlertDialog(
      onDismissRequest = { showClearWallpaperConfirm = false },
      title = { Text("恢复默认背景") },
      text = { Text("将清除当前自定义壁纸并恢复系统原生表面，确定继续吗？") },
      confirmButton = {
        Button(
          onClick = {
            showClearWallpaperConfirm = false
            onClearWallpaper()
          },
        ) {
          Text("确认恢复")
        }
      },
      dismissButton = {
        TextButton(onClick = { showClearWallpaperConfirm = false }) {
          Text("取消")
        }
      },
    )
  }
}

@Composable
private fun PersonalizationSliderRow(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
  valueText: String,
  value: Float,
  valueRange: ClosedFloatingPointRange<Float>,
  onValueChange: (Float) -> Unit,
  onValueChangeFinished: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
      }
      Text(
        text = valueText,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    Slider(
      value = value.coerceIn(valueRange.start, valueRange.endInclusive),
      onValueChange = onValueChange,
      onValueChangeFinished = onValueChangeFinished,
      valueRange = valueRange,
    )
  }
}

@Composable
private fun PersonalizationSectionBadge(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  tint: Color,
) {
  Surface(
    shape = CircleShape,
    color = tint.copy(alpha = 0.14f),
    contentColor = tint,
    modifier = Modifier.size(32.dp),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(17.dp),
      )
    }
  }
}

@Composable
private fun PersonalizationSlidingPill(
  labels: List<String>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
) {
  val view = LocalView.current
  val fractionState = animateFloatAsState(
    targetValue = selectedIndex.toFloat(),
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioNoBouncy,
      stiffness = Spring.StiffnessMedium,
    ),
    label = "personalization_pill_slide",
  )
  val indicatorColor = MaterialTheme.colorScheme.primaryContainer
  Surface(
    shape = CircleShape,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(4.dp)
        .drawBehind {
          if (labels.isEmpty()) return@drawBehind
          val segWidth = size.width / labels.size
          val radius = size.height / 2f
          drawRoundRect(
            color = indicatorColor,
            topLeft = Offset(segWidth * fractionState.value, 0f),
            size = Size(segWidth, size.height),
            cornerRadius = CornerRadius(radius, radius),
          )
        },
    ) {
      labels.forEachIndexed { idx, label ->
        val selected = idx == selectedIndex
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .weight(1f)
            .clip(CircleShape)
            .clickable {
              if (!selected) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSelect(idx)
              }
            }
            .padding(vertical = 9.dp),
        ) {
          Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
      }
    }
  }
}
