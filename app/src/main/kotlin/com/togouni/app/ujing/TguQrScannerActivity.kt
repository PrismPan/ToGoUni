package com.togouni.app.ujing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.ResultPoint
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.BarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.togouni.core.designsystem.theme.TguTheme
import com.togouni.core.designsystem.theme.TguThemeMode

/**
 * Portrait-locked Material 3 Expressive QR code scanner matching ToGoUni's visual language.
 * Embeds ZXing's [BarcodeView] directly with a smooth animated Compose viewfinder HUD and torch toggle.
 */
class TguQrScannerActivity : ComponentActivity() {

  private var barcodeView: BarcodeView? = null
  private var cameraResumed = false
  private var resultDelivered = false
  private var torchOn by mutableStateOf(false)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    WindowCompat.getInsetsController(window, window.decorView).apply {
      isAppearanceLightStatusBars = false
      isAppearanceLightNavigationBars = false
    }

    val title = intent.getStringExtra(EXTRA_TITLE) ?: "扫描 U 净设备码"
    val hint = intent.getStringExtra(EXTRA_HINT)
      ?: "将取景框对准 U 净洗衣机 / 饮水机 / 吹风机二维码"
    val manualInputLabel = intent.getStringExtra(EXTRA_MANUAL_LABEL) ?: "改用手动输入设备码"

    setContent {
      TguTheme(themeMode = TguThemeMode.DARK) {
        TguQrScannerScreen(
          title = title,
          hint = hint,
          manualInputLabel = manualInputLabel,
          torchOn = torchOn,
          onAttachBarcodeView = { view ->
            barcodeView = view
            view.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            view.decodeSingle(
              object : BarcodeCallback {
                override fun barcodeResult(result: BarcodeResult?) {
                  val text = result?.text?.trim().orEmpty()
                  if (text.isNotBlank() && !resultDelivered) {
                    resultDelivered = true
                    setResult(
                      Activity.RESULT_OK,
                      Intent().putExtra(EXTRA_QR_CONTENT, text),
                    )
                    finish()
                  }
                }

                override fun possibleResultPoints(resultPoints: MutableList<ResultPoint>?) = Unit
              },
            )
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !cameraResumed) {
              cameraResumed = true
              view.resume()
            }
          },
          onToggleTorch = { enabled ->
            torchOn = enabled
            runCatching { barcodeView?.setTorch(enabled) }
          },
          onRequestManualInput = {
            if (!resultDelivered) {
              resultDelivered = true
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
    if (!cameraResumed) {
      barcodeView?.let {
        cameraResumed = true
        it.resume()
      }
    }
  }

  override fun onPause() {
    torchOn = false
    runCatching { barcodeView?.setTorch(false) }
    if (cameraResumed) {
      cameraResumed = false
      barcodeView?.pause()
    }
    super.onPause()
  }

  override fun onDestroy() {
    if (cameraResumed) {
      cameraResumed = false
      runCatching { barcodeView?.pause() }
    }
    barcodeView = null
    super.onDestroy()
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
  onAttachBarcodeView: (BarcodeView) -> Unit,
  onToggleTorch: (Boolean) -> Unit,
  onRequestManualInput: () -> Unit,
  onBack: () -> Unit,
) {
  var attachedView by remember { mutableStateOf<BarcodeView?>(null) }
  val primaryColor = MaterialTheme.colorScheme.primary

  DisposableEffect(Unit) {
    onDispose {
      runCatching { attachedView?.pause() }
    }
  }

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
    AndroidView(
      factory = { ctx ->
        BarcodeView(ctx).also { view ->
          attachedView = view
          onAttachBarcodeView(view)
        }
      },
      modifier = Modifier.fillMaxSize(),
    )

    // Static dimmed cutout + 4 corner brackets cached in drawWithCache (0 per-frame allocations)
    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
          val boxSize = (size.minDimension * 0.68f).coerceIn(220.dp.toPx(), 300.dp.toPx())
          val left = (size.width - boxSize) / 2f
          val top = (size.height - boxSize) * 0.44f
          val corner = 24.dp.toPx()
          val cornerRadius = CornerRadius(corner, corner)
          val boxTopLeft = Offset(left, top)
          val boxRectSize = Size(boxSize, boxSize)
          val hairlineStroke = Stroke(width = 1.dp.toPx())
          val bracketStroke = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
          val arm = 24.dp.toPx()
          val r = corner
          val right = left + boxSize
          val bottom = top + boxSize
          val cornersPath = Path().apply {
            // Top-left
            moveTo(left, top + r + arm * 0.5f)
            lineTo(left, top + r)
            arcTo(Rect(left, top, left + 2 * r, top + 2 * r), 180f, 90f, false)
            lineTo(left + r + arm * 0.5f, top)
            // Top-right
            moveTo(right - r - arm * 0.5f, top)
            lineTo(right - r, top)
            arcTo(Rect(right - 2 * r, top, right, top + 2 * r), 270f, 90f, false)
            lineTo(right, top + r + arm * 0.5f)
            // Bottom-right
            moveTo(right, bottom - r - arm * 0.5f)
            lineTo(right, bottom - r)
            arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
            lineTo(right - r - arm * 0.5f, bottom)
            // Bottom-left
            moveTo(left + r + arm * 0.5f, bottom)
            lineTo(left + r, bottom)
            arcTo(Rect(left, bottom - 2 * r, left + 2 * r, bottom), 90f, 90f, false)
            lineTo(left, bottom - r - arm * 0.5f)
          }
          val backdropColor = Color.Black.copy(alpha = 0.56f)
          val borderColor = Color.White.copy(alpha = 0.25f)

          onDrawBehind {
            drawRect(color = backdropColor)
            drawRoundRect(
              color = Color.Transparent,
              topLeft = boxTopLeft,
              size = boxRectSize,
              cornerRadius = cornerRadius,
              blendMode = BlendMode.Clear,
            )
            drawRoundRect(
              color = borderColor,
              topLeft = boxTopLeft,
              size = boxRectSize,
              cornerRadius = cornerRadius,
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

    // Dedicated scan beam overlay: reads beamProgressState inside draw phase only (0 recompositions)
    Box(
      modifier = Modifier
        .fillMaxSize()
        .drawWithCache {
          val boxSize = (size.minDimension * 0.68f).coerceIn(220.dp.toPx(), 300.dp.toPx())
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
      Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.45f),
      ) {
        IconButton(onClick = onBack) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "返回",
            tint = Color.White,
          )
        }
      }

      Surface(
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.45f),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.QrCodeScanner,
            contentDescription = null,
            tint = primaryColor,
            modifier = Modifier.size(17.dp),
          )
          Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
          )
        }
      }

      Surface(
        shape = CircleShape,
        color = if (torchOn) primaryColor.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.45f),
      ) {
        IconButton(
          onClick = { onToggleTorch(!torchOn) },
        ) {
          Icon(
            imageVector = if (torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
            contentDescription = if (torchOn) "关闭手电筒" else "打开手电筒",
            tint = if (torchOn) MaterialTheme.colorScheme.onPrimary else Color.White,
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
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Black.copy(alpha = 0.52f),
      ) {
        Text(
          text = hint,
          style = MaterialTheme.typography.bodySmall,
          color = Color.White.copy(alpha = 0.92f),
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
      }

      FilledTonalButton(onClick = onRequestManualInput) {
        Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(manualInputLabel)
      }
    }
  }
}
