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
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Drawn and read on the phone, with no service in between. */
object QrCode {
    /**
     * Some data looks like the corner marks to a reader, about one code in five. The same text can be drawn with eight
     * masks, so the first drawing that is found at once, upright and turned, is the one to show.
     */
    fun draw(text: String, side: Int = 720): Bitmap {
        val usual = paint(text, side, null)
        fun easy(p: Pixels) = look(p, clean = false) == text && look(p.turned(), clean = false) == text
        val best = if (easy(usual)) usual else (0..7).asSequence().map { paint(text, side, it) }.firstOrNull(::easy) ?: usual
        return Bitmap.createBitmap(best.colors, best.width, best.height, Bitmap.Config.ARGB_8888)
    }

    private class Pixels(val colors: IntArray, val width: Int, val height: Int) {
        /** A quarter turn. The search runs line by line, so this is a second, independent chance. */
        fun turned(): Pixels {
            val out = IntArray(colors.size)
            for (y in 0 until height) for (x in 0 until width) out[x * height + (height - 1 - y)] = colors[y * width + x]
            return Pixels(out, height, width)
        }
    }

    private fun Bitmap.pixels() = Pixels(IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }, width, height)

    private fun paint(text: String, side: Int, mask: Int?): Pixels {
        val hints = buildMap<EncodeHintType, Any> { put(EncodeHintType.MARGIN, 4); put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M); mask?.let { put(EncodeHintType.QR_MASK_PATTERN, it) } }
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, side, side, hints)
        return Pixels(IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }, m.width, m.height)
    }

    /** Looks for a clean screenshot first and then tries several sizes, upright and turned. */
    fun read(b: Bitmap): String? {
        look(b.pixels(), clean = true)?.let { return it }
        for (percent in intArrayOf(100, 67, 50, 140, 33)) {
            val w = b.width * percent / 100
            val h = b.height * percent / 100
            if (w < 80 || h < 80 || w > 4_000 || h > 4_000) continue
            val sized = (if (percent == 100) b else Bitmap.createScaledBitmap(b, w, h, true)).pixels()
            look(sized, clean = false)?.let { return it }
            look(sized.turned(), clean = false)?.let { return it }
        }
        return null
    }

    private fun look(p: Pixels, clean: Boolean): String? {
        val source = RGBLuminanceSource(p.width, p.height, p.colors)
        val hints = buildMap<DecodeHintType, Any> { put(DecodeHintType.TRY_HARDER, true); if (clean) put(DecodeHintType.PURE_BARCODE, true) }
        for (binarizer in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            try { return QRCodeReader().decode(BinaryBitmap(binarizer), hints).text } catch (_: ReaderException) { }
        }
        return null
    }
}
