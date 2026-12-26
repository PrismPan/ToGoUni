package com.togouni.app.ujing

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size as AndroidSize
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.togouni.app.ToGoUniApplication
import com.togouni.core.data.TguAppPreferences
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguMochiRoot
import com.togouni.core.designsystem.theme.TguThemeMode
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.mochiEnableEdgeToEdge
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Pure Android Platform Camera2 + ZXing-Core QR & 1D logistics barcode scanner.
 * Replaces `com.journeyapps:zxing-android-embedded` with zero third-party camera SDK bloat.
 * Supports QR_CODE (Ujing / Chaoxing) plus 1D waybill barcodes (CODE_128 / CODE_39 / EAN_13 / EAN_8 / ITF / CODABAR).
 */
class TguQrScannerActivity : ComponentActivity() {

  private var textureView: TextureView? = null
  private var cameraDevice: CameraDevice? = null
  private var captureSession: CameraCaptureSession? = null
  private var imageReader: ImageReader? = null
  private var previewRequestBuilder: CaptureRequest.Builder? = null
  private var cameraThread: HandlerThread? = null
  private var cameraHandler: Handler? = null
  private val mainHandler = Handler(Looper.getMainLooper())

  private var previewSize: AndroidSize = AndroidSize(1280, 720)
  private var sensorOrientation: Int = 90
  private var flashSupported: Boolean = false
  private var isActivityResumed: Boolean = false
  private var isOpeningCamera: Boolean = false
  private val resultDelivered = AtomicBoolean(false)
  private val decodeBusy = AtomicBoolean(false)
  private var lastDecodeAttemptMs: Long = 0L

  private var torchOn by mutableStateOf(false)
  private var cameraError by mutableStateOf<String?>(null)

  private val multiFormatReader: MultiFormatReader by lazy {
    MultiFormatReader().apply {
      val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java)
      hints[DecodeHintType.POSSIBLE_FORMATS] = listOf(
        BarcodeFormat.QR_CODE,
        BarcodeFormat.CODE_128,
        BarcodeFormat.CODE_39,
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.ITF,
        BarcodeFormat.CODABAR,
      )
      hints[DecodeHintType.TRY_HARDER] = true
      setHints(hints)
    }
  }

  private val surfaceTextureListener = object : TextureView.SurfaceTextureListener {
    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
      configurePreviewTransform(width, height)
      if (isActivityResumed) {
        openBackCamera()
      }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
      configurePreviewTransform(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
      closeCamera()
      return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    mochiEnableEdgeToEdge()
    super.onCreate(savedInstanceState)
    WindowCompat.getInsetsController(window, window.decorView).apply {
      isAppearanceLightStatusBars = false
      isAppearanceLightNavigationBars = false
    }

    val title = intent.getStringExtra(EXTRA_TITLE) ?: "扫描 U 净设备码"
    val hint = intent.getStringExtra(EXTRA_HINT)
      ?: "将取景框对准二维码或快递条形码"
    val manualInputLabel = intent.getStringExtra(EXTRA_MANUAL_LABEL) ?: "改用手动输入设备码"
    val prefsStore = (application as ToGoUniApplication).container.preferencesStore

    setContent {
      val prefs by prefsStore.preferences.collectAsStateWithLifecycle(initialValue = TguAppPreferences())
      TguMochiRoot(
        themeMode = TguThemeMode.DARK,
        pureBlackDark = true,
        performanceTier = VisualPerformanceTier.fromKey(prefs.visualPerformanceTierKey),
        systemBarAppearance = false,
        enableThemeReveal = false,
      ) {
        TguQrScannerScreen(
          title = title,
          hint = hint,
          manualInputLabel = manualInputLabel,
          torchOn = torchOn,
          flashSupported = flashSupported,
          cameraError = cameraError,
          onAttachTextureView = { tv ->
            textureView = tv
            tv.surfaceTextureListener = surfaceTextureListener
            if (tv.isAvailable && isActivityResumed) {
              configurePreviewTransform(tv.width, tv.height)
              openBackCamera()
            }
          },
          onToggleTorch = { enabled ->
            setTorchEnabled(enabled)
          },
          onRequestManualInput = {
            if (resultDelivered.compareAndSet(false, true)) {
              setResult(
                Activity.RESULT_OK,
                Intent().putExtra(EXTRA_REQUEST_MANUAL_INPUT, true),
              )
              finish()
            }
          },
          onBack = { finish() },
        )
      }
    }
  }

  override fun onResume() {
    super.onResume()
    isActivityResumed = true
    startCameraThread()
    val tv = textureView
    if (tv != null && tv.isAvailable) {
      configurePreviewTransform(tv.width, tv.height)
      openBackCamera()
    }
  }

  override fun onPause() {
    isActivityResumed = false
    torchOn = false
    closeCamera()
    stopCameraThread()
    super.onPause()
  }

  override fun onDestroy() {
    closeCamera()
    stopCameraThread()
    textureView?.surfaceTextureListener = null
    textureView = null
    super.onDestroy()
  }

  private fun startCameraThread() {
    if (cameraThread != null) return
    val thread = HandlerThread("TguCamera2Scanner").apply { start() }
    cameraThread = thread
    cameraHandler = Handler(thread.looper)
  }

  private fun stopCameraThread() {
    val thread = cameraThread ?: return
    cameraThread = null
    cameraHandler = null
    runCatching {
      thread.quitSafely()
      thread.join(500L)
    }
  }

  @SuppressLint("MissingPermission")
  private fun openBackCamera() {
    if (isOpeningCamera || cameraDevice != null || resultDelivered.get()) return
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      cameraError = "缺少相机权限，请返回授权后重试或改用手动输入"
      return
    }
    val handler = cameraHandler ?: run {
      startCameraThread()
      cameraHandler
    } ?: return

    val manager = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: run {
      cameraError = "无法访问系统相机服务"
      return
    }

    val selectedCameraId = runCatching {
      manager.cameraIdList.firstOrNull { id ->
        val chars = manager.getCameraCharacteristics(id)
        chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
      } ?: manager.cameraIdList.firstOrNull()
    }.getOrNull()

    if (selectedCameraId == null) {
      cameraError = "未检测到可用摄像头"
      return
    }

    runCatching {
      val chars = manager.getCameraCharacteristics(selectedCameraId)
      sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
      flashSupported = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
      val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
      val yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
      val stSizes = map?.getOutputSizes(SurfaceTexture::class.java).orEmpty()
      previewSize = chooseOptimalSize(stSizes, yuvSizes)
      mainHandler.post {
        textureView?.let { tv ->
          if (tv.width > 0 && tv.height > 0) configurePreviewTransform(tv.width, tv.height)
        }
      }

      isOpeningCamera = true
      cameraError = null
      manager.openCamera(
        selectedCameraId,
        object : CameraDevice.StateCallback() {
          override fun onOpened(camera: CameraDevice) {
            isOpeningCamera = false
            if (!isActivityResumed || resultDelivered.get()) {
              runCatching { camera.close() }
              return
            }
            cameraDevice = camera
            createCaptureSession(camera)
          }

          override fun onDisconnected(camera: CameraDevice) {
            isOpeningCamera = false
            runCatching { camera.close() }
            if (cameraDevice === camera) cameraDevice = null
          }

          override fun onError(camera: CameraDevice, error: Int) {
            isOpeningCamera = false
            runCatching { camera.close() }
            if (cameraDevice === camera) cameraDevice = null
            mainHandler.post { cameraError = "相机初始化异常（错误码 $error），可改用手动输入" }
          }
        },
        handler,
      )
    }.onFailure { err ->
      isOpeningCamera = false
      cameraError = "打开相机失败：${err.message ?: "请检查相机权限"}"
    }
  }

  @Suppress("DEPRECATION")
  private fun createCaptureSession(camera: CameraDevice) {
    val tv = textureView ?: return
    val surfaceTexture = tv.surfaceTexture ?: return
    val handler = cameraHandler ?: return

    runCatching {
      surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
      val previewSurface = Surface(surfaceTexture)
      val reader = ImageReader.newInstance(
        previewSize.width,
        previewSize.height,
        ImageFormat.YUV_420_888,
        2,
      )
      reader.setOnImageAvailableListener({ r -> processNextImage(r) }, handler)
      imageReader?.close()
      imageReader = reader

      val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
        addTarget(previewSurface)
        addTarget(reader.surface)
        set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        set(
          CaptureRequest.FLASH_MODE,
          if (torchOn && flashSupported) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
        )
      }
      previewRequestBuilder = requestBuilder

      camera.createCaptureSession(
        listOf(previewSurface, reader.surface),
        object : CameraCaptureSession.StateCallback() {
          override fun onConfigured(session: CameraCaptureSession) {
            if (cameraDevice !== camera || !isActivityResumed) {
              runCatching { session.close() }
              return
            }
            captureSession = session
            runCatching {
              session.setRepeatingRequest(requestBuilder.build(), null, handler)
            }.onFailure { err ->
              mainHandler.post { cameraError = "预览启动失败：${err.message ?: "请重试"}" }
            }
          }

          override fun onConfigureFailed(session: CameraCaptureSession) {
            mainHandler.post { cameraError = "相机预览配置失败，可改用手动输入" }
          }
        },
        handler,
      )
    }.onFailure { err ->
      mainHandler.post { cameraError = "相机启动失败：${err.message ?: "请重试"}" }
    }
  }

  private fun setTorchEnabled(enabled: Boolean) {
    if (!flashSupported) {
      torchOn = false
      return
    }
    torchOn = enabled
    val session = captureSession ?: return
    val builder = previewRequestBuilder ?: return
    val handler = cameraHandler ?: return
    runCatching {
      builder.set(
        CaptureRequest.FLASH_MODE,
        if (enabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
      )
      session.setRepeatingRequest(builder.build(), null, handler)
    }
  }

  private fun closeCamera() {
    isOpeningCamera = false
    runCatching { captureSession?.stopRepeating() }
    runCatching { captureSession?.close() }
    captureSession = null
    previewRequestBuilder = null
    runCatching { cameraDevice?.close() }
    cameraDevice = null
    runCatching { imageReader?.close() }
    imageReader = null
  }

  private fun processNextImage(reader: ImageReader) {
    val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
    try {
      if (resultDelivered.get()) return
      val now = System.currentTimeMillis()
      if (now - lastDecodeAttemptMs < 110L) return
      if (!decodeBusy.compareAndSet(false, true)) return
      lastDecodeAttemptMs = now

      val width = image.width
      val height = image.height
      val yPlane = image.planes[0]
      val yBuffer = yPlane.buffer
      val rowStride = yPlane.rowStride
      val pixelStride = yPlane.pixelStride

      // Pack luminance cleanly even when rowStride != width or pixelStride > 1.
      val packedY = ByteArray(width * height)
      if (pixelStride == 1 && rowStride == width) {
        yBuffer.get(packedY, 0, packedY.size)
      } else {
        val rowBytes = ByteArray(rowStride)
        for (row in 0 until height) {
          val remaining = yBuffer.remaining()
          if (remaining <= 0) break
          val toRead = minOf(rowStride, remaining)
          yBuffer.get(rowBytes, 0, toRead)
          val dstOffset = row * width
          if (pixelStride == 1) {
            System.arraycopy(rowBytes, 0, packedY, dstOffset, minOf(width, toRead))
          } else {
            for (col in 0 until width) {
              val srcIdx = col * pixelStride
              if (srcIdx < toRead) packedY[dstOffset + col] = rowBytes[srcIdx]
            }
          }
        }
      }

      // 1) Try native sensor orientation (covers QR codes & vertical barcodes directly)
      val decodedText = decodeLuminance(packedY, width, height)
        ?: run {
          // 2) Rotate 90° clockwise into portrait coordinates so horizontal 1D logistics barcodes decode smoothly
          val rotated = rotateLuminance90Cw(packedY, width, height)
          decodeLuminance(rotated, height, width)
        }

      if (!decodedText.isNullOrBlank() && resultDelivered.compareAndSet(false, true)) {
        mainHandler.post {
          setResult(
            Activity.RESULT_OK,
            Intent().putExtra(EXTRA_QR_CONTENT, decodedText),
          )
          finish()
        }
      }
    } catch (_: Throwable) {
      // Ignore individual bad frames; next frame retries cleanly.
    } finally {
      decodeBusy.set(false)
      runCatching { image.close() }
    }
  }

  private fun decodeLuminance(data: ByteArray, width: Int, height: Int): String? {
    // Center 80% crop keeps focus inside viewfinder while remaining generous for wide 1D waybills.
    val cropW = (width * 0.84f).toInt().coerceIn(1, width)
    val cropH = (height * 0.84f).toInt().coerceIn(1, height)
    val left = (width - cropW) / 2
    val top = (height - cropH) / 2
    val source = PlanarYUVLuminanceSource(
      data,
      width,
      height,
      left,
      top,
      cropW,
      cropH,
      false,
    )
    return try {
      multiFormatReader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))?.text?.trim()
    } catch (_: Exception) {
      try {
        multiFormatReader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source)))?.text?.trim()
      } catch (_: Exception) {
        null
      }
    } finally {
      multiFormatReader.reset()
    }
  }

  private fun rotateLuminance90Cw(src: ByteArray, width: Int, height: Int): ByteArray {
    val dst = ByteArray(src.size)
    var dstIndex = 0
    for (x in 0 until width) {
      for (y in height - 1 downTo 0) {
        dst[dstIndex++] = src[y * width + x]
      }
    }
    return dst
  }

  private fun configurePreviewTransform(viewWidth: Int, viewHeight: Int) {
    val tv = textureView ?: return
    if (viewWidth <= 0 || viewHeight <= 0) return

    // In portrait lock, sensor landscape dimensions swap relative to TextureView bounds.
    val swapDimensions = sensorOrientation == 90 || sensorOrientation == 270
    val bufferW = if (swapDimensions) previewSize.height.toFloat() else previewSize.width.toFloat()
    val bufferH = if (swapDimensions) previewSize.width.toFloat() else previewSize.height.toFloat()

    val viewW = viewWidth.toFloat()
    val viewH = viewHeight.toFloat()
    val scaleX = bufferW / viewW
    val scaleY = bufferH / viewH
    // Center-crop fill so the preview covers the full viewport without distortion.
    val fillScale = maxOf(1f / scaleX, 1f / scaleY)
    val matrix = Matrix()
    val centerX = viewW / 2f
    val centerY = viewH / 2f
    val bufferRect = RectF(0f, 0f, bufferW, bufferH)
    val viewRect = RectF(0f, 0f, viewW, viewH)
    bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
    matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
    matrix.postScale(fillScale, fillScale, centerX, centerY)
    tv.setTransform(matrix)
  }

  private fun chooseOptimalSize(
    previewChoices: Array<out AndroidSize>,
    yuvChoices: Array<out AndroidSize>,
  ): AndroidSize {
    val yuvSet = yuvChoices.toSet()
    val common = previewChoices.filter { it in yuvSet }.ifEmpty { previewChoices.toList() }
    val targetArea = 1280 * 720
    return common
      .filter { it.width in 640..1920 && it.height in 480..1080 }
      .minByOrNull { abs(it.width * it.height - targetArea) }
      ?: common.firstOrNull()
      ?: AndroidSize(1280, 720)
  }

  companion object {
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_HINT = "extra_hint"
    const val EXTRA_MANUAL_LABEL = "extra_manual_label"
    const val EXTRA_QR_CONTENT = "extra_qr_content"
    const val EXTRA_REQUEST_MANUAL_INPUT = "extra_request_manual_input"

    fun createIntent(
      context: Context,
      hint: String? = null,
      title: String? = null,
      manualInputLabel: String? = null,
    ): Intent =
      Intent(context, TguQrScannerActivity::class.java).apply {
        if (!title.isNullOrBlank()) putExtra(EXTRA_TITLE, title)
        if (!hint.isNullOrBlank()) putExtra(EXTRA_HINT, hint)
        if (!manualInputLabel.isNullOrBlank()) putExtra(EXTRA_MANUAL_LABEL, manualInputLabel)
      }
  }
}

@Composable
private fun TguQrScannerScreen(
  title: String,
  hint: String,
  manualInputLabel: String,
  torchOn: Boolean,
  flashSupported: Boolean,
  cameraError: String?,
  onAttachTextureView: (TextureView) -> Unit,
  onToggleTorch: (Boolean) -> Unit,
  onRequestManualInput: () -> Unit,
  onBack: () -> Unit,
) {
  val primaryColor = MochiTheme.colorScheme.primary

  val infinite = rememberInfiniteTransition(label = "qr_scan_beam")
  val beamProgressState: State<Float> = infinite.animateFloat(
    initialValue = 0.08f,
    targetValue = 0.92f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 2_100, easing = LinearEasing),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "qr_beam_pos",
  )

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black),
  ) {
    // Isolate Camera2 TextureView inside solid MochiMaterialsScope for Vulkan surface safety.
    MochiMaterialsScope(MochiMaterials()) {
      AndroidView(
        factory = { ctx ->
          TextureView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT,
            )
            onAttachTextureView(this)
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    }

    // Static dimmed cutout + 4 corner brackets cached in drawWithCache (0 per-frame allocations)
    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
          val boxSize = (size.minDimension * 0.72f).coerceIn(220.dp.toPx(), 310.dp.toPx())
          val left = (size.width - boxSize) / 2f
          val top = (size.height - boxSize) * 0.44f
          val corner = 24.dp.toPx()
          val cutoutPath = Path().apply {
            addRoundRect(
              RoundRect(
                left = left,
                top = top,
                right = left + boxSize,
                bottom = top + boxSize,
                cornerRadius = CornerRadius(corner, corner),
              ),
            )
          }
          val hairlineStroke = Stroke(width = 1.dp.toPx())
          val bracketStroke = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
          val arm = 24.dp.toPx()
          val r = corner
          val right = left + boxSize
          val bottom = top + boxSize
          val cornersPath = Path().apply {
            moveTo(left, top + r + arm * 0.5f)
            lineTo(left, top + r)
            arcTo(Rect(left, top, left + 2 * r, top + 2 * r), 180f, 90f, false)
            lineTo(left + r + arm * 0.5f, top)

            moveTo(right - r - arm * 0.5f, top)
            lineTo(right - r, top)
            arcTo(Rect(right - 2 * r, top, right, top + 2 * r), 270f, 90f, false)
            lineTo(right, top + r + arm * 0.5f)

            moveTo(right, bottom - r - arm * 0.5f)
            lineTo(right, bottom - r)
            arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
            lineTo(right - r - arm * 0.5f, bottom)

            moveTo(left + r + arm * 0.5f, bottom)
            lineTo(left + r, bottom)
            arcTo(Rect(left, bottom - 2 * r, left + 2 * r, bottom), 90f, 90f, false)
            lineTo(left, bottom - r - arm * 0.5f)
          }
          val backdropColor = Color.Black.copy(alpha = 0.56f)
          val borderColor = Color.White.copy(alpha = 0.25f)

          onDrawBehind {
            drawRect(color = backdropColor)
            drawPath(
              path = cutoutPath,
              color = Color.Transparent,
              blendMode = BlendMode.Clear,
            )
            drawPath(
              path = cutoutPath,
              color = borderColor,
              style = hairlineStroke,
            )
            drawPath(
              path = cornersPath,
              color = primaryColor,
              style = bracketStroke,
            )
          }
        },
    )

    // Dedicated scan beam overlay: reads beamProgressState in draw phase only (0 recompositions)
    if (cameraError == null) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .drawWithCache {
            val boxSize = (size.minDimension * 0.72f).coerceIn(220.dp.toPx(), 310.dp.toPx())
            val left = (size.width - boxSize) / 2f
            val top = (size.height - boxSize) * 0.44f
            val inset = 16.dp.toPx()
            val beamStartX = left + inset
            val beamEndX = left + boxSize - inset
            val beamStrokePx = 2.6.dp.toPx()
            val beamBrush = Brush.horizontalGradient(
              colors = listOf(
                Color.Transparent,
                primaryColor.copy(alpha = 0.9f),
                Color.White.copy(alpha = 0.95f),
                primaryColor.copy(alpha = 0.9f),
                Color.Transparent,
              ),
              startX = beamStartX,
              endX = beamEndX,
            )
            onDrawBehind {
              val beamY = top + boxSize * beamProgressState.value
              drawLine(
                brush = beamBrush,
                start = Offset(beamStartX, beamY),
                end = Offset(beamEndX, beamY),
                strokeWidth = beamStrokePx,
                cap = StrokeCap.Round,
              )
            }
          },
      )
    }

    // Top Floating Controls
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .padding(horizontal = 16.dp, vertical = 12.dp)
        .align(Alignment.TopCenter),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      MochiSurface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.48f),
        contentColor = Color.White,
      ) {
        MochiIconButton(
          onClick = onBack,
          style = MochiButtonStyle.Text,
          size = MochiButtonDefaults.BarItemSize,
        ) {
          TguIcon(name = TguIconNames.BACK, contentDescription = "返回", tint = Color.White)
        }
      }

      MochiSurface(
        shape = MochiCapsule,
        color = Color.Black.copy(alpha = 0.48f),
        contentColor = Color.White,
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          TguIcon(name = TguIconNames.SCAN, contentDescription = null, tint = primaryColor, size = 17.dp)
          Text(
            text = title,
            style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
          )
        }
      }

      MochiSurface(
        shape = CircleShape,
        color = if (torchOn) primaryColor.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.48f),
        contentColor = if (torchOn) MochiTheme.colorScheme.onPrimary else Color.White,
      ) {
        MochiIconButton(
          onClick = { onToggleTorch(!torchOn) },
          enabled = flashSupported,
          style = MochiButtonStyle.Text,
          size = MochiButtonDefaults.BarItemSize,
        ) {
          TguIcon(
            name = if (torchOn) TguIconNames.FLASHLIGHT else TguIconNames.FLASHLIGHT_OFF,
            contentDescription = if (torchOn) "关闭手电筒" else "打开手电筒",
            tint = if (torchOn) MochiTheme.colorScheme.onPrimary else Color.White,
          )
        }
      }
    }

    // Bottom Hint + Manual Input Shortcut
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp, vertical = 28.dp)
        .align(Alignment.BottomCenter),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      MochiSurface(
        shape = MochiRoundedRectangle(16.dp),
        color = if (cameraError != null) {
          MochiTheme.colorScheme.errorContainer.copy(alpha = 0.9f)
        } else {
          Color.Black.copy(alpha = 0.56f)
        },
        contentColor = if (cameraError != null) MochiTheme.colorScheme.onErrorContainer else Color.White,
      ) {
        Text(
          text = cameraError ?: hint,
          style = MochiTheme.textStyles.bodySmall.copy(textAlign = TextAlign.Center),
          color = if (cameraError != null) MochiTheme.colorScheme.onErrorContainer else Color.White.copy(alpha = 0.92f),
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
      }

      MochiButton(
        onClick = onRequestManualInput,
        style = MochiButtonStyle.Tonal,
      ) {
        Text(manualInputLabel, maxLines = 1, softWrap = false)
      }
    }
  }
}
