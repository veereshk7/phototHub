package com.photohub.core.discovery

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object QrCodeUtils {

    fun generateQrBitmap(
        content: String,
        widthPx: Int = 512,
        heightPx: Int = 512
    ): Bitmap? {
        return try {
            val hints = hashMapOf<EncodeHintType, Any>().apply {
                put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M)
                put(EncodeHintType.MARGIN, 2)
            }

            val bitMatrix = QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                widthPx,
                heightPx,
                hints
            )

            val pixels = IntArray(widthPx * heightPx)
            for (y in 0 until heightPx) {
                val offset = y * widthPx
                for (x in 0 until widthPx) {
                    pixels[offset + x] = if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }

            Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun generateQrImageBitmap(
        content: String,
        widthPx: Int = 512,
        heightPx: Int = 512
    ): ImageBitmap? {
        return generateQrBitmap(content, widthPx, heightPx)?.asImageBitmap()
    }
}
