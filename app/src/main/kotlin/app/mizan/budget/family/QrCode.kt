package app.mizan.budget.family

import android.graphics.Bitmap
import android.graphics.Matrix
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
    /**
     * Some data looks like the corner marks to a reader, about one code in five. The same text can be drawn with eight
     * masks, so the first drawing that is found at once, upright and turned, is the one to show.
     */
    fun draw(text: String, side: Int = 720): Bitmap {
        val usual = paint(text, side, null)
        if (easy(usual, text)) return usual
        return (0..7).asSequence().map { paint(text, side, it) }.firstOrNull { easy(it, text) } ?: usual
    }

    private fun paint(text: String, side: Int, mask: Int?): Bitmap {
        val hints = buildMap<EncodeHintType, Any> { put(EncodeHintType.MARGIN, 2); mask?.let { put(EncodeHintType.QR_MASK_PATTERN, it) } }
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, side, side, hints)
        val pixels = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
    }

    private fun easy(b: Bitmap, text: String) = look(b, clean = false) == text && look(turned(b), clean = false) == text

    private fun turned(b: Bitmap): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(90f) }, false)

    /** Looks for a clean screenshot first and then tries several sizes, upright and turned. */
    fun read(b: Bitmap): String? {
        look(b, clean = true)?.let { return it }
        for (percent in intArrayOf(100, 67, 50, 140, 33)) {
            val w = b.width * percent / 100
            val h = b.height * percent / 100
            if (w < 80 || h < 80 || w > 4_000 || h > 4_000) continue
            val sized = if (percent == 100) b else Bitmap.createScaledBitmap(b, w, h, true)
            look(sized, clean = false)?.let { return it }
            look(turned(sized), clean = false)?.let { return it }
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
