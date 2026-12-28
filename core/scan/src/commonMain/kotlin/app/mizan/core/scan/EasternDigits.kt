package app.mizan.core.scan

import kotlin.math.exp

/**
 * Reads numbers written with the digits ٠١٢٣٤٥٦٧٨٩, which the reader for Latin print does not know. It is a small network
 * of 18,000 weights that was trained for this app on receipts drawn with more than thirty Arabic typefaces.
 *
 * It answers with Eastern digits only. Western ones are left to the other reader, and are known here so that a page full of
 * them is not mistaken: 0 looks like ٥ and 1 like ١.
 */
class EasternDigits(weights: ByteArray) {
    private val c1: FloatArray; private val b1: FloatArray; private val c2: FloatArray; private val b2: FloatArray
    private val d1: FloatArray; private val e1: FloatArray; private val d2: FloatArray; private val e2: FloatArray

    init {
        var at = 0
        fun int(): Int { val v = (weights[at].toInt() and 255 shl 24) or (weights[at + 1].toInt() and 255 shl 16) or (weights[at + 2].toInt() and 255 shl 8) or (weights[at + 3].toInt() and 255); at += 4; return v }
        fun part(size: Int): FloatArray { require(int() == size) { "wrong weights" }; val scale = Float.fromBits(int()); return FloatArray(size) { weights[at++] * scale } }
        c1 = part(K1 * 9); b1 = part(K1); c2 = part(K2 * K1 * 9); b2 = part(K2)
        d1 = part(HIDDEN * K2 * 16); e1 = part(HIDDEN); d2 = part(CLASSES * HIDDEN); e2 = part(CLASSES)
        require(at == weights.size) { "wrong weights" }
    }

    /** The numbers of a page with Eastern digits, or nothing when it is written with Western ones. */
    fun read(ink: Ink): List<Word> {
        val runs = Glyphs.runs(ink).map { apart(ink, it) }.filter { it.first.glyphs.size >= 2 }
        var east = 0f; var west = 0f
        for ((_, l) in runs) for (p in l) { if (p[OTHER] > 0.5f) continue; for (d in CLEAR) { east += p[d]; west += p[10 + d] } }
        if (east < 1.5f || east < west * 0.15f) return emptyList()
        val out = runs.flatMap { (r, l) -> words(r, l, east > west) }
        // One or two finds on a page full of Western figures are misread ones.
        return if (out.size < 3 && east < west * 0.6f) emptyList() else out
    }

    /** Looks at every glyph, and cuts wide ones where that turns something unreadable into figures. */
    private fun apart(ink: Ink, r: Run): Pair<Run, List<FloatArray>> {
        val glyphs = ArrayList<Box>(); val seen = ArrayList<FloatArray>(); val h = r.line.height
        for (g in r.glyphs) {
            val whole = guess(Glyphs.picture(ink, g, r.line))
            val best = if (g.width < h * 75 / 100 || g.width > h * 6 || whole[OTHER] < 0.4f) null else cut(ink, g, r.line)
            if (best == null) { glyphs += g; seen += whole } else for ((b, p) in best) { glyphs += b; seen += p }
        }
        return Run(glyphs, r.line) to seen
    }

    private fun cut(ink: Ink, g: Box, line: Box): List<Pair<Box, FloatArray>>? {
        val h = line.height
        val at = listOf(g.left) + Glyphs.seams(ink, g, h) + g.right
        if (at.size < 3) return null
        // The best way to the end, one figure after the other. A figure is between a sixth of its height and a little more than its height wide.
        val worth = FloatArray(at.size) { Float.NEGATIVE_INFINITY }; worth[0] = 0f
        val from = IntArray(at.size); val part = arrayOfNulls<Pair<Box, FloatArray>>(at.size)
        for (j in 1 until at.size) for (i in 0 until j) {
            val w = at[j] - at[i]
            if (w < h / 6 || w > h * 12 / 10 || worth[i] == Float.NEGATIVE_INFINITY) continue
            var top = g.bottom; var bottom = g.top
            for (y in g.top until g.bottom) for (x in at[i] until at[j]) if (ink[x, y]) { if (y < top) top = y; bottom = y + 1; break }
            if (bottom <= top) continue
            val b = Box(at[i], top, at[j], bottom); val p = guess(Glyphs.picture(ink, b, line))
            // Upright strokes are cheap to find in anything, so they count less than a figure with a shape of its own.
            val s = p.indices.filter { it != OTHER }.maxOf { p[it] * (if (it == 1 || it == 11 || it >= 20) 0.75f else 1f) }
            val v = worth[i] + (s - 0.62f) * w
            if (v > worth[j]) { worth[j] = v; from[j] = i; part[j] = b to p }
        }
        if (worth.last() < 0.1f * g.width) return null
        val out = ArrayList<Pair<Box, FloatArray>>(); var j = at.size - 1
        while (j > 0) { out += part[j]!!; j = from[j] }
        return out.reversed()
    }

    private fun words(run: Run, p: List<FloatArray>, page: Boolean): List<Word> {
        // A number is written in one kind of digits. The ones that cannot be confused decide, and the page if there are none.
        val east = p.sumOf { q -> CLEAR.sumOf { q[it].toDouble() } }; val west = p.sumOf { q -> CLEAR.sumOf { q[10 + it].toDouble() } }
        if (west > east && west > 0.6 || east < 0.4 && !page) return emptyList()
        val signs = p.indices.map { i -> sign(p[i], run.glyphs[i], run.line) }
        val out = ArrayList<Word>()
        var from = 0
        while (from < signs.size) {
            if (signs[from] == null) { from++; continue }
            var to = from; while (to < signs.size && signs[to] != null) to++
            // Words touch the figures beside them. What is left of a word may look like ١ or ٥ but hardly like anything else.
            val cut = from > 0 || to < signs.size
            var a = from; var b = to
            while (a < b && signs[a]!! !in '٠'..'٩') a++
            while (b > a && signs[b - 1]!! !in '٠'..'٩') b--
            val text = (a until b).joinToString("") { signs[it].toString() }
            if (!sound(text)) { from = to; continue }
            val digits = text.count { it in '٠'..'٩' }
            val clear = text.count { it in CLEAR_SIGNS }
            if (digits >= 2 && (!cut || clear >= 1 && digits >= 2) && !(clear == 0 && '٠' !in text && digits < 3)) out += Word(text, (a until b).map { run.glyphs[it] }.reduce(Box::plus).let { Box(it.left, run.line.top, it.right, run.line.bottom) })
            from = to
        }
        return out
    }

    /** A figure too many or too few is worse than none. Dates have three parts, and thousands stand in groups of three. */
    private fun sound(t: String): Boolean {
        if ('/' in t || '-' in t) return t.split('/', '-').let { l -> l.size in 2..3 && l.all { it.length in 1..4 && ',' !in it } }
        val l = t.split(',')
        return l.size == 1 && t.length <= 13 || l[0].length in 1..3 && l.drop(1).all { it.length == 3 } || l.size == 2 && l[1].length in 1..2 || l.size > 2 && l.last().length in 1..2 && l.drop(1).dropLast(1).all { it.length == 3 }
    }

    private fun sign(p: FloatArray, g: Box, line: Box): Char? {
        val s = FloatArray(13) { p[if (it < 10) it else it + 10] }
        s[1] += p[11]; s[5] += p[10]; s[9] += p[19]
        // A plain upright stroke is ١ as well as the letter alif, and only its neighbours can tell.
        if (g.height > line.height * 7 / 10 && g.width < line.height * 38 / 100) s[1] += p[OTHER] * 0.75f
        // A small sign is a zero in the middle and a comma at the bottom or, as the Arabic thousands sign, at the top.
        if (g.height < line.height * 5 / 10 && g.width < line.height * 6 / 10) {
            val at = (g.centerY - line.top) * 100 / line.height
            if (at in 28..74) { s[0] += p[OTHER] * 0.5f + p[20] * 0.6f + if (g.width * 10 < g.height * 16) p[22] * 0.7f else 0f } else { s[10] += p[OTHER] * 0.5f + p[0] * 0.8f; s[0] *= 0.2f }
        }
        val best = s.indices.maxBy { s[it] }
        return if (s[best] < 0.42f) null else SIGNS[best]
    }

    private fun guess(x: FloatArray): FloatArray {
        val a = pool(convolve(x, 1, 24, c1, b1, K1), K1, 22)
        val b = pool(convolve(a, K1, 11, c2, b2, K2), K2, 9)
        val h = FloatArray(HIDDEN) { i -> var s = e1[i]; val o = i * b.size; for (k in b.indices) s += d1[o + k] * b[k]; if (s > 0) s else 0f }
        val y = FloatArray(CLASSES) { i -> var s = e2[i]; val o = i * HIDDEN; for (k in h.indices) s += d2[o + k] * h[k]; s }
        val top = y.max(); var sum = 0f
        for (i in y.indices) { y[i] = exp(y[i] - top); sum += y[i] }
        for (i in y.indices) y[i] /= sum
        return y
    }

    private fun convolve(x: FloatArray, channels: Int, side: Int, w: FloatArray, bias: FloatArray, kernels: Int): FloatArray {
        val n = side - 2; val out = FloatArray(kernels * n * n)
        for (k in 0 until kernels) for (y in 0 until n) for (z in 0 until n) {
            var s = bias[k]; var i = k * channels * 9
            for (c in 0 until channels) { val o = c * side * side; for (dy in 0..2) { val r = o + (y + dy) * side + z; s += w[i] * x[r] + w[i + 1] * x[r + 1] + w[i + 2] * x[r + 2]; i += 3 } }
            out[(k * n + y) * n + z] = if (s > 0) s else 0f
        }
        return out
    }

    private fun pool(x: FloatArray, channels: Int, side: Int): FloatArray {
        val n = side / 2; val out = FloatArray(channels * n * n)
        for (c in 0 until channels) for (y in 0 until n) for (z in 0 until n) { val o = c * side * side + 2 * y * side + 2 * z; out[(c * n + y) * n + z] = maxOf(maxOf(x[o], x[o + 1]), maxOf(x[o + side], x[o + side + 1])) }
        return out
    }

    private companion object {
        const val K1 = 10; const val K2 = 20; const val HIDDEN = 48; const val CLASSES = 24; const val OTHER = 23
        /** Digits that look like nothing else in the other script. */
        val CLEAR = intArrayOf(2, 3, 4, 6, 7, 8)
        const val CLEAR_SIGNS = "٢٣٤٦٧٨"
        const val SIGNS = "٠١٢٣٤٥٦٧٨٩,/-"
    }
}
