package app.mizan.core.scan

/** A box in pixels. [right] and [bottom] lie just outside. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    operator fun plus(o: Box) = Box(minOf(left, o.left), minOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))
}

/** Something that was read, and where it stands. */
data class Word(val text: String, val box: Box)

/** The print of a scan in black and white: true where there is ink. */
class Ink(val width: Int, val height: Int, private val dark: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = dark[y * width + x]

    /** Every connected piece of ink. Rows of ink are joined with those above them, so nothing has to be visited twice. */
    fun pieces(): List<Box> {
        var parent = IntArray(4_096); var l = IntArray(4_096); var t = IntArray(4_096); var r = IntArray(4_096); var b = IntArray(4_096); var area = IntArray(4_096)
        var n = 0
        fun root(i: Int): Int { var k = i; while (parent[k] != k) { parent[k] = parent[parent[k]]; k = parent[k] }; return k }
        var before = IntArray(0); var beforeCount = 0
        var now = IntArray(width + 2)
        var last = IntArray(width + 2)
        for (y in 0 until height) {
            var count = 0; var x = 0; val row = y * width
            while (x < width) {
                if (!dark[row + x]) { x++; continue }
                val from = x; while (x < width && dark[row + x]) x++
                if (n == parent.size) { val m = n * 2; parent = parent.copyOf(m); l = l.copyOf(m); t = t.copyOf(m); r = r.copyOf(m); b = b.copyOf(m); area = area.copyOf(m) }
                parent[n] = n; l[n] = from; r[n] = x; t[n] = y; b[n] = y + 1; area[n] = x - from
                if (count + 3 > now.size) now = now.copyOf(now.size * 2)
                now[count++] = from; now[count++] = x; now[count++] = n; n++
            }
            var j = 0
            for (i in 0 until count step 3) {
                while (j < beforeCount && before[j + 1] < now[i]) j += 3
                var k = j
                while (k < beforeCount && before[k] <= now[i + 1]) {
                    val a = root(now[i + 2]); val c = root(before[k + 2])
                    if (a != c) { parent[a] = c; l[c] = minOf(l[c], l[a]); r[c] = maxOf(r[c], r[a]); t[c] = minOf(t[c], t[a]); b[c] = maxOf(b[c], b[a]); area[c] += area[a] }
                    k += 3
                }
            }
            before = now; beforeCount = count; now = last; last = before
        }
        val out = ArrayList<Box>()
        for (i in 0 until n) if (parent[i] == i && area[i] >= 4) out += Box(l[i], t[i], r[i], b[i])
        return out
    }
}

/** Pieces of print that stand beside each other like the figures of a number. */
class Run(val glyphs: List<Box>, val line: Box)

object Glyphs {
    const val SIDE = 24

    /** Groups pieces of about the same height and little space between them. Dots, commas and the small Arabic zero join the tall ones beside them. */
    fun runs(ink: Ink, pieces: List<Box> = ink.pieces()): List<Run> {
        val tallest = maxOf(24, minOf(ink.width / 4, 160))
        val tall = pieces.filter { it.height in 9..tallest && it.width <= it.height * 5 / 2 }.sortedBy { it.left }
        val small = pieces.filter { it.height in 2..tallest && it.width in 2..tallest }.sortedBy { it.left }
        val used = HashSet<Box>()
        val out = ArrayList<Run>()
        for (start in tall) {
            if (start in used) continue
            var line = start; var height = start.height; val members = ArrayList<Box>(); members += start
            // First to the end of the number, then back to its beginning, because it may start with a small sign.
            for (forward in listOf(true, false)) while (true) {
                val edge = if (forward) line.right else line.left
                val next = near(small, edge, height, forward).filter { p ->
                    p !in members && p !in used && (if (forward) p.right > line.right - height / 6 && p.left > line.left else p.left < line.left + height / 6 && p.right < line.right) &&
                        (if (forward) p.left - line.right else line.left - p.right) < reach(p, members, forward, height) && fits(p, line, height)
                }.let { l -> if (forward) l.minByOrNull { it.left } else l.maxByOrNull { it.right } } ?: break
                members += next
                if (next.height > height * 6 / 10) { val top = members.filter { it.height > height * 6 / 10 }; line = Box(minOf(line.left, next.left), top.map { it.top }.sorted()[top.size / 2], maxOf(line.right, next.right), top.map { it.bottom }.sorted()[top.size / 2]); height = maxOf(6, line.height) }
                else line = Box(minOf(line.left, next.left), line.top, maxOf(line.right, next.right), line.bottom)
                if (members.size > 24) break
            }
            used += members
            out += Run(joined(members.sortedBy { it.left }, height), Box(members.minOf { it.left }, line.top, members.maxOf { it.right }, line.bottom))
        }
        return out
    }

    /** Figures stand close together. Only the small zero has the room of a whole figure around it. */
    private fun reach(p: Box, members: List<Box>, forward: Boolean, height: Int): Int {
        val end = if (forward) members.maxBy { it.right } else members.minBy { it.left }
        fun dot(b: Box) = b.height < height * 4 / 10 && b.width < height * 5 / 10
        return if (dot(p) && dot(end)) height * 11 / 10 else if (dot(p) || dot(end)) height * 85 / 100 else if (minOf(p.width, end.width) < height * 38 / 100) height * 75 / 100 else height * 58 / 100
    }

    /** Where a wide piece may be cut because two figures touch: columns with less ink than those around them. */
    fun seams(ink: Ink, b: Box, height: Int): List<Int> {
        val count = IntArray(b.width) { x -> (b.top until b.bottom).count { ink[b.left + x, it] } }
        val out = ArrayList<Int>(); val gap = maxOf(3, height / 6)
        for (x in gap until b.width - gap) {
            if (count[x] > maxOf(3, height * 45 / 100)) continue
            val around = (maxOf(0, x - gap / 2)..minOf(b.width - 1, x + gap / 2))
            if (around.any { count[it] < count[x] }) continue
            if (out.isNotEmpty() && x - out.last() < gap) { if (count[x] < count[out.last()]) out[out.size - 1] = x } else out += x
        }
        return if (out.size <= 14) out.map { it + b.left } else out.sortedBy { count[it] }.take(14).sorted().map { it + b.left }
    }

    private fun near(sorted: List<Box>, edge: Int, height: Int, forward: Boolean): List<Box> {
        val from = if (forward) edge - height / 2 else edge - height * 3; val to = if (forward) edge + height else edge + height / 2
        var lo = 0; var hi = sorted.size
        while (lo < hi) { val m = (lo + hi) / 2; if (sorted[m].left < from) lo = m + 1 else hi = m }
        val out = ArrayList<Box>(); while (lo < sorted.size && sorted[lo].left <= to) out += sorted[lo++]
        return out
    }

    private fun fits(p: Box, line: Box, height: Int): Boolean =
        if (p.height > height * 6 / 10) p.height < height * 17 / 10 && minOf(p.bottom, line.bottom) - maxOf(p.top, line.top) > minOf(p.height, height) / 2
        else p.centerY > line.top - height / 6 && p.centerY < line.bottom + height * 4 / 10

    /** A figure that broke into parts above each other is one figure again. */
    private fun joined(l: List<Box>, height: Int): List<Box> {
        val out = ArrayList<Box>()
        for (p in l) {
            val q = out.lastOrNull()
            val shared = if (q == null) 0 else minOf(p.right, q.right) - maxOf(p.left, q.left)
            if (q != null && shared * 10 > minOf(p.width, q.width) * 6 && (p + q).width <= height * 12 / 10) out[out.size - 1] = p + q else out += p
        }
        return out
    }

    /**
     * One glyph as [SIDE] by [SIDE] values from 0 to 1. Its height is that of the whole number and not its own, because a
     * small sign in the middle is a zero and the same sign at the bottom is a comma.
     */
    fun picture(ink: Ink, glyph: Box, line: Box): FloatArray {
        val h = line.height * 15 / 10f; val top = line.top - line.height * 0.2f
        val left = (glyph.left + glyph.right) / 2f - h / 2
        val out = FloatArray(SIDE * SIDE); val step = h / SIDE
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            val x0 = (left + x * step); val y0 = (top + y * step); var s = 0; var n = 0
            var yy = y0.toInt(); do { var xx = x0.toInt(); do { n++; if (xx >= glyph.left && xx < glyph.right && xx in 0 until ink.width && yy in 0 until ink.height && ink[xx, yy]) s++; xx++ } while (xx < x0 + step); yy++ } while (yy < y0 + step)
            out[y * SIDE + x] = s.toFloat() / n
        }
        return out
    }
}
