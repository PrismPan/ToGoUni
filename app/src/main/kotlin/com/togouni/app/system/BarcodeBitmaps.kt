package com.togouni.app.system

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Fast local ZXing renderer for 20-digit Synjones paycodes (QR + Code128). */
object BarcodeBitmaps {
  fun renderQrCode(content: String, sizePx: Int = 560): Bitmap {
    val hints = mapOf(
      EncodeHintType.MARGIN to 1,
      EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
    )
    val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    return matrixToBitmap(matrix)
  }

  fun renderCode128(content: String, widthPx: Int = 720, heightPx: Int = 200): Bitmap {
    val hints = mapOf(EncodeHintType.MARGIN to 4)
    val matrix = MultiFormatWriter().encode(content, BarcodeFormat.CODE_128, widthPx, heightPx, hints)
    return matrixToBitmap(matrix)
  }

  private fun matrixToBitmap(matrix: com.google.zxing.common.BitMatrix): Bitmap {
    val w = matrix.width
    val h = matrix.height
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
      val rowOffset = y * w
      for (x in 0 until w) {
        pixels[rowOffset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
      }
    }
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
      setPixels(pixels, 0, w, 0, 0, w, h)
    }
  }
}
