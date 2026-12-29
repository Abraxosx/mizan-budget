package app.mizan.core.scan

/** How a flattened scan is made readable. THERMAL is for receipts whose print has faded to a pale grey. */
enum class ScanFilter { ORIGINAL, ENHANCE, GRAY, BLACK_WHITE, THERMAL }

/**
 * Turns a photo of paper into something that looks scanned: even white where the light was uneven, dark print where the
 * thermal paper has faded. It works on a few rows at a time, so a long receipt needs no second copy in memory.
 *
 * [small] is the same picture made much smaller. It is where the light on the paper is read from.
 */
class Enhancer(private val filter: ScanFilter, private val width: Int, private val height: Int, small: IntArray, private val sw: Int, private val sh: Int) {
    /** What white paper looks like at each place, for red, green and blue. */
    private val light = Array(3) { c -> paperLight(IntArray(sw * sh) { small[it] shr (16 - 8 * c) and 255 }) }
    /** Every brightness and what it becomes, once the light is even. */
    private val levels = IntArray(256) { it }
    private var cut = 128

    /** [read] and [write] move whole rows: first row, number of rows, pixels as 0xAARRGGBB. */
    fun run(read: (y: Int, rows: Int, into: IntArray) -> Unit, write: (y: Int, rows: Int, from: IntArray) -> Unit) {
        if (filter == ScanFilter.ORIGINAL) return
        val buffer = IntArray(width * STRIP)
        measure(read, buffer)
        // The rows above and below are needed to sharpen, in the state before the change.
        val even = Array(3) { IntArray(width) }; val above = Array(3) { IntArray(width) }; val below = Array(3) { IntArray(width) }
        val next = IntArray(width)
        var y = 0
        var first = true
        while (y < height) {
            val rows = minOf(STRIP, height - y)
            read(y, rows, buffer)
            if (y + rows < height) read(y + rows, 1, next)
            for (r in 0 until rows) {
                val at = r * width
                if (first) { flat(buffer, at, y + r, even); for (c in 0..2) even[c].copyInto(above[c]); first = false }
                if (r + 1 < rows) flat(buffer, at + width, y + r + 1, below) else if (y + rows < height) flat(next, 0, y + rows, below) else for (c in 0..2) even[c].copyInto(below[c])
                row(buffer, at, even, above, below)
                for (c in 0..2) { even[c].copyInto(above[c]); below[c].copyInto(even[c]) }
            }
            write(y, rows, buffer)
            y += rows
        }
    }

    /** The light over the paper: the brightest value around each place, without print, and then smoothed. */
    private fun paperLight(d: IntArray): IntArray {
        val r = maxOf(2, minOf(sw, sh) / 14)
        // Spreading the brightest values covers the print, and drawing them back in keeps the edge of a hard shadow where it is.
        var a = pass(pass(d, r, false), r, true)
        for (i in a.indices) a[i] = -a[i]
        a = pass(pass(a, r, false), r, true)
        for (i in a.indices) a[i] = -a[i]
        val sorted = a.copyOf().also { it.sort() }
        val floor = sorted[sorted.size * 9 / 10] * 45 / 100
        // A printed black bar is no shadow, so the light never falls to nothing.
        for (i in a.indices) a[i] = maxOf(a[i], floor, 24)
        repeat(2) { a = blur(a, maxOf(1, r / 4)) }
        return a
    }

    private fun pass(d: IntArray, r: Int, down: Boolean): IntArray {
        val o = IntArray(d.size)
        for (y in 0 until sh) for (x in 0 until sw) {
            var m = Int.MIN_VALUE
            if (down) for (k in maxOf(0, y - r)..minOf(sh - 1, y + r)) m = maxOf(m, d[k * sw + x]) else for (k in maxOf(0, x - r)..minOf(sw - 1, x + r)) m = maxOf(m, d[y * sw + k])
            o[y * sw + x] = m
        }
        return o
    }

    private fun blur(d: IntArray, r: Int): IntArray {
        val a = IntArray(d.size); val o = IntArray(d.size)
        for (y in 0 until sh) for (x in 0 until sw) { var s = 0; var n = 0; for (k in maxOf(0, x - r)..minOf(sw - 1, x + r)) { s += d[y * sw + k]; n++ }; a[y * sw + x] = s / n }
        for (y in 0 until sh) for (x in 0 until sw) { var s = 0; var n = 0; for (k in maxOf(0, y - r)..minOf(sh - 1, y + r)) { s += a[k * sw + x]; n++ }; o[y * sw + x] = s / n }
        return o
    }

    /** One row as it would look in even light. Between the places of the small picture the light changes gradually. */
    private fun flat(from: IntArray, at: Int, y: Int, into: Array<IntArray>) {
        val fy = ((y * 2 + 1L) * sh * 128 / height - 128).toInt().coerceIn(0, (sh - 1) * 256)
        val y0 = fy shr 8; val y1 = minOf(sh - 1, y0 + 1); val ty = fy and 255
        for (x in 0 until width) {
            val fx = ((x * 2 + 1L) * sw * 128 / width - 128).toInt().coerceIn(0, (sw - 1) * 256)
            val x0 = fx shr 8; val x1 = minOf(sw - 1, x0 + 1); val tx = fx and 255
            val p = from[at + x]
            for (c in 0..2) {
                val l = light[c]
                val a = l[y0 * sw + x0] * (256 - tx) + l[y0 * sw + x1] * tx; val b = l[y1 * sw + x0] * (256 - tx) + l[y1 * sw + x1] * tx
                val paper = maxOf(1, (a shr 8) * (256 - ty) + (b shr 8) * ty shr 8)
                into[c][x] = minOf(255, (p shr (16 - 8 * c) and 255) * 250 / paper)
            }
        }
    }

    private fun gray(r: Int, g: Int, b: Int) = (r * 77 + g * 150 + b * 29) shr 8

    /** Reads every few rows to see how dark the print really is. Faded print is made as dark as fresh print. */
    private fun measure(read: (Int, Int, IntArray) -> Unit, buffer: IntArray) {
        val counts = IntArray(256); val rows = Array(3) { IntArray(width) }; var n = 0
        var y = 0; val step = maxOf(1, height / 240)
        while (y < height) { read(y, 1, buffer); flat(buffer, 0, y, rows); for (x in 0 until width) counts[gray(rows[0][x], rows[1][x], rows[2][x])]++; n += width; y += step }
        fun part(of: Int): Int { var s = 0L; for (v in 0..255) { s += counts[v]; if (s >= n.toLong() * of / 1_000) return v }; return 255 }
        val paper = part(500).coerceIn(150, 250)
        // The darkest hundredth is print. On an empty sheet it is only noise, and that must not turn black.
        val pale = filter == ScanFilter.THERMAL
        val ink = minOf(part(12), paper * (if (pale) 91 else 78) / 100)
        val dark = when (filter) { ScanFilter.GRAY -> ink * 6 / 10; ScanFilter.THERMAL -> ink + (paper - ink) * 30 / 100; else -> ink * 9 / 10 }
        val white = when (filter) { ScanFilter.GRAY -> paper; ScanFilter.THERMAL -> ink + (paper - ink) * 72 / 100; else -> paper * 95 / 100 }
        for (v in 0..255) levels[v] = ((v - dark) * 255 / maxOf(1, white - dark)).coerceIn(0, 255)
        cut = ink + (paper - ink) * 52 / 100
    }

    private fun row(out: IntArray, at: Int, even: Array<IntArray>, above: Array<IntArray>, below: Array<IntArray>) {
        for (x in 0 until width) {
            val l = maxOf(0, x - 1); val r = minOf(width - 1, x + 1)
            fun crisp(c: Int): Int { val v = even[c][x]; return (v + (4 * v - even[c][l] - even[c][r] - above[c][x] - below[c][x]) * 3 / 10).coerceIn(0, 255) }
            // Two levels show every grain, so black and white is smoothed a little where the others are sharpened.
            fun calm(c: Int): Int = (4 * even[c][x] + even[c][l] + even[c][r] + above[c][x] + below[c][x]) shr 3
            out[at + x] = OPAQUE or when (filter) {
                ScanFilter.ENHANCE -> (levels[crisp(0)] shl 16) or (levels[crisp(1)] shl 8) or levels[crisp(2)]
                ScanFilter.GRAY -> levels[gray(even[0][x], even[1][x], even[2][x])].let { it shl 16 or (it shl 8) or it }
                ScanFilter.BLACK_WHITE -> if (gray(calm(0), calm(1), calm(2)) > cut) 0xFFFFFF else 0
                // Pale print is close to the grain of the paper, so it is calmed first and then pulled apart.
                ScanFilter.THERMAL -> levels[gray(calm(0), calm(1), calm(2))].let { it shl 16 or (it shl 8) or it }
                ScanFilter.ORIGINAL -> out[at + x]
            }
        }
    }

    companion object {
        private const val STRIP = 64
        private const val OPAQUE = 0xFF shl 24

        /** The size of the picture the light is read from. Its narrow side still shows more than a few letters. */
        fun small(size: Size): Size {
            val narrow = minOf(size.width, size.height)
            val scale = minOf(1f, 110f / narrow)
            return Size(maxOf(1, (size.width * scale).toInt()), maxOf(1, (size.height * scale).toInt()).coerceAtMost(1_600))
        }
    }
}
