package app.mizan.budget.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import app.mizan.core.scan.Enhancer
import app.mizan.core.scan.Gray
import app.mizan.core.scan.Ink
import app.mizan.core.scan.Quad
import app.mizan.core.scan.ScanFilter
import app.mizan.core.scan.Size
import app.mizan.core.scan.SmartFit

/** The pixel work of the scanner: pulls the four corners of the paper into a rectangle and cleans the print. */
object Flatten {
    /** The paper alone, straight and upright, filling the whole picture. */
    fun straight(source: Bitmap, quad: Quad, quarters: Int, maxPixels: Long = SmartFit.MAX_PIXELS): Bitmap {
        val q = if (quad.usable) quad else Quad.FULL
        val flat = SmartFit.size(q, Size(source.width, source.height), maxPixels)
        val z = if (quarters % 2 == 0) flat else flat.turned
        val from = q.corners.flatMap { listOf(it.x * source.width, it.y * source.height) }.toFloatArray()
        val rim = listOf(0f to 0f, z.width.toFloat() to 0f, z.width.toFloat() to z.height.toFloat(), 0f to z.height.toFloat())
        // The top left corner of the photo ends up one corner further for each quarter turn.
        val to = (0..3).flatMap { rim[(it + quarters) % 4].toList() }.toFloatArray()
        val out = Bitmap.createBitmap(z.width, z.height, Bitmap.Config.ARGB_8888)
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(from, 0, to, 0, 4)) matrix.setScale(z.width / source.width.toFloat(), z.height / source.height.toFloat())
        Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
        return out
    }

    /** Changes [b] itself, so a long receipt never needs twice the memory. */
    fun clean(b: Bitmap, filter: ScanFilter): Bitmap {
        enhancer(b, filter)?.run({ y, n, a -> b.getPixels(a, 0, b.width, 0, y, b.width, n) }, { y, n, a -> b.setPixels(a, 0, b.width, 0, y, b.width, n) })
        return b
    }

    /** Where the print is. Leaves [b] as it is. */
    fun ink(b: Bitmap): Ink {
        val dark = BooleanArray(b.width * b.height)
        enhancer(b, ScanFilter.BLACK_WHITE)!!.run({ y, n, a -> b.getPixels(a, 0, b.width, 0, y, b.width, n) }, { y, n, a -> val o = y * b.width; for (i in 0 until n * b.width) dark[o + i] = a[i] and 255 < 128 })
        return Ink(b.width, b.height, dark)
    }

    private fun enhancer(b: Bitmap, filter: ScanFilter): Enhancer? {
        if (filter == ScanFilter.ORIGINAL) return null
        val z = Enhancer.small(Size(b.width, b.height))
        val small = shrunk(b, z.width, z.height)
        val pixels = IntArray(z.width * z.height).also { small.getPixels(it, 0, z.width, 0, 0, z.width, z.height) }
        if (small !== b) small.recycle()
        return Enhancer(filter, b.width, b.height, pixels, z.width, z.height)
    }

    fun gray(b: Bitmap, longest: Int = 900): Gray {
        val long = maxOf(b.width, b.height)
        val small = if (long <= longest) b else shrunk(b, maxOf(8, b.width * longest / long), maxOf(8, b.height * longest / long))
        val p = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
        val out = Gray(small.width, small.height, IntArray(p.size) { val v = p[it]; ((v shr 16 and 255) * 77 + (v shr 8 and 255) * 150 + (v and 255) * 29) shr 8 })
        if (small !== b) small.recycle()
        return out
    }

    /** Halves the picture until it is nearly small enough, because one big step would skip most pixels and with them the print. */
    fun shrunk(b: Bitmap, width: Int, height: Int): Bitmap {
        var now = b
        while (now.width >= width * 2 && now.height >= height * 2) {
            val next = Bitmap.createScaledBitmap(now, now.width / 2, now.height / 2, true)
            if (now !== b) now.recycle()
            now = next
        }
        val out = Bitmap.createScaledBitmap(now, width, height, true)
        if (now !== b && now !== out) now.recycle()
        return out
    }
}
