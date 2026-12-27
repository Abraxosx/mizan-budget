package app.mizan.budget.family

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter

/** Drawn and read on the phone, with no service in between. */
object QrCode {
    fun draw(text: String, side: Int = 720): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, side, side, mapOf(EncodeHintType.MARGIN to 2))
        val pixels = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
    }

    /**
     * One look finds only about four of five codes, because the search for the corners depends on the size in pixels.
     * So it looks for a clean screenshot first and then tries several sizes.
     */
    fun read(b: Bitmap): String? {
        look(b, clean = true)?.let { return it }
        for (percent in intArrayOf(100, 67, 50, 140, 33)) {
            val w = b.width * percent / 100
            val h = b.height * percent / 100
            if (w < 80 || h < 80 || w > 4_000 || h > 4_000) continue
            look(if (percent == 100) b else Bitmap.createScaledBitmap(b, w, h, true), clean = false)?.let { return it }
        }
        return null
    }

    private fun look(b: Bitmap, clean: Boolean): String? {
        val pixels = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val source = RGBLuminanceSource(b.width, b.height, pixels)
        val hints = buildMap<DecodeHintType, Any> { put(DecodeHintType.TRY_HARDER, true); if (clean) put(DecodeHintType.PURE_BARCODE, true) }
        for (binarizer in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            try { return QRCodeReader().decode(BinaryBitmap(binarizer), hints).text } catch (_: ReaderException) { }
        }
        return null
    }
}
