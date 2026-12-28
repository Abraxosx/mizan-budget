package app.mizan.core.scan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Brightness of a picture, 0 to 255, row by row. */
class Gray(val width: Int, val height: Int, val data: IntArray) {
    init { require(width > 0 && height > 0 && data.size >= width * height) { "no picture" } }
    val size: Size get() = Size(width, height)

    /** Averages whole blocks, so fine print turns into an even gray instead of noise. */
    fun shrunk(longest: Int): Gray {
        val long = maxOf(width, height)
        if (long <= longest) return this
        val w = maxOf(8, width * longest / long); val h = maxOf(8, height * longest / long)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = y * height / h; val y1 = maxOf(y0 + 1, (y + 1) * height / h)
            for (x in 0 until w) {
                val x0 = x * width / w; val x1 = maxOf(x0 + 1, (x + 1) * width / w)
                var s = 0; for (yy in y0 until y1) { val r = yy * width; for (xx in x0 until x1) s += data[r + xx] }
                out[y * w + x] = s / ((y1 - y0) * (x1 - x0))
            }
        }
        return Gray(w, h, out)
    }
}

/** [confidence] from 0 to 1 says how much of the outline is really there as an edge. */
data class Paper(val quad: Quad, val confidence: Float)

/**
 * Finds a sheet of paper in a photo, without any model and in a few milliseconds.
 *
 * Two ways propose outlines: areas brighter than what is around them, and long straight lines. Every proposal is measured
 * the same way, by how much of its four sides lies on a real edge, and the best one is then laid exactly onto its edges.
 */
object PaperFinder {
    private const val WORK = 300
    private const val FINE = 900
    /** What a side counts for that runs along the rim of the picture. Four of them are the picture itself and no find. */
    private const val RIM = 0.45f
    /** Below this it is only a guess, and the whole picture is the better answer. */
    const val SURE = 0.55f

    /** A quick search for the viewfinder. */
    fun find(picture: Gray): Paper? = search(Field(picture.shrunk(WORK)))

    /** The same search, and then a closer look at the corners in a larger version of the photo. */
    fun findExactly(picture: Gray): Paper? {
        val rough = find(picture) ?: return null
        val fine = Field(picture.shrunk(FINE))
        val q = fine.settle(rough.quad.corners.map { Point(it.x * fine.w, it.y * fine.h) }, maxOf(4, FINE / WORK * 3)) ?: return rough
        val quad = Quad.of(q.map { fine.fraction(it) })
        return if (quad.usable && quad.distance(rough.quad) < 0.05f) Paper(quad, rough.confidence) else rough
    }

    private fun search(f: Field): Paper? {
        var best: List<Point>? = null
        var top = 0f
        fun offer(corners: List<Point>) {
            val settled = f.settle(corners, 6) ?: corners
            for (c in listOf(settled, corners)) { val s = f.score(c); if (s > top) { top = s; best = c } }
        }
        f.regions().forEach(::offer)
        f.lines().forEach(::offer)
        val c = best ?: return null
        val quad = Quad.of(c.map(f::fraction))
        val sure = f.support(c)
        return if (quad.usable && sure >= SURE) Paper(quad, minOf(1f, sure)) else null
    }

    /** The small picture with its edges. */
    private class Field(g: Gray) {
        val w = g.width; val h = g.height
        private val soft = blur(blur(g.data, 1), 1)
        private val gx = IntArray(w * h)
        private val gy = IntArray(w * h)
        private val strength = IntArray(w * h)
        /** An edge weaker than this is texture or noise. It follows the picture, so a dim photo has weaker edges that still count. */
        private val weak: Int

        init {
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                gx[i] = soft[i - w + 1] + 2 * soft[i + 1] + soft[i + w + 1] - soft[i - w - 1] - 2 * soft[i - 1] - soft[i + w - 1]
                gy[i] = soft[i + w - 1] + 2 * soft[i + w] + soft[i + w + 1] - soft[i - w - 1] - 2 * soft[i - w] - soft[i - w + 1]
                strength[i] = hypot(gx[i].toFloat(), gy[i].toFloat()).toInt()
            }
            val counts = IntArray(1_500); for (s in strength) counts[minOf(1_499, s)]++
            var seen = 0; var at = 0
            while (at < 1_499 && seen < w * h * 85 / 100) seen += counts[at++]
            weak = at.coerceIn(22, 90)
        }

        fun fraction(p: Point) = Point((p.x / w).coerceIn(0f, 1f), (p.y / h).coerceIn(0f, 1f))

        private fun blur(d: IntArray, r: Int): IntArray {
            val a = IntArray(w * h); val out = IntArray(w * h); val n = 2 * r + 1
            for (y in 0 until h) for (x in 0 until w) { var s = 0; for (k in -r..r) s += d[y * w + (x + k).coerceIn(0, w - 1)]; a[y * w + x] = s / n }
            for (y in 0 until h) for (x in 0 until w) { var s = 0; for (k in -r..r) s += a[(y + k).coerceIn(0, h - 1) * w + x]; out[y * w + x] = s / n }
            return out
        }

        /** The brightest (or darkest) value within [r], first along the rows and then along the columns. */
        private fun reach(d: IntArray, r: Int, bright: Boolean): IntArray {
            val a = IntArray(w * h); val out = IntArray(w * h)
            fun pick(x: Int, y: Int) = if (bright) maxOf(x, y) else minOf(x, y)
            for (y in 0 until h) for (x in 0 until w) { var s = d[y * w + x]; for (k in maxOf(0, x - r)..minOf(w - 1, x + r)) s = pick(s, d[y * w + k]); a[y * w + x] = s }
            for (y in 0 until h) for (x in 0 until w) { var s = a[y * w + x]; for (k in maxOf(0, y - r)..minOf(h - 1, y + r)) s = pick(s, a[k * w + x]); out[y * w + x] = s }
            return out
        }

        // ---- proposals

        /** Bright areas at several levels, each as the four-sided shape around it. */
        fun regions(): List<List<Point>> {
            // Closing the gaps first makes the print on the paper disappear.
            val filled = reach(reach(soft, 4, true), 4, false)
            val counts = IntArray(256); for (v in filled) counts[v.coerceIn(0, 255)]++
            fun level(part: Int): Int { var s = 0; for (v in 0..255) { s += counts[v]; if (s >= w.toLong() * h * part / 100) return v }; return 255 }
            val levels = (listOf(otsu(counts)) + listOf(15, 30, 45, 55, 65, 75, 85, 92).map(::level)).distinct()
            val out = ArrayList<List<Point>>()
            for (t in levels) out += shapes(BooleanArray(w * h) { filled[it] > t })
            return out
        }

        private fun otsu(c: IntArray): Int {
            val all = c.sum().toDouble(); var sum = 0.0; for (i in c.indices) sum += i.toDouble() * c[i]
            var n = 0.0; var s = 0.0; var best = 0.0; var at = 127
            for (i in 0..254) {
                n += c[i]; s += i.toDouble() * c[i]
                if (n == 0.0 || n == all) continue
                val d = s / n - (sum - s) / (all - n); val v = n * (all - n) * d * d
                if (v > best) { best = v; at = i }
            }
            return at
        }

        private fun shapes(on: BooleanArray): List<List<Point>> {
            val seen = BooleanArray(w * h); val stack = IntArray(w * h); val out = ArrayList<List<Point>>()
            for (start in on.indices) {
                if (!on[start] || seen[start]) continue
                var n = 0; var count = 0; stack[n++] = start; seen[start] = true
                val left = IntArray(h) { Int.MAX_VALUE }; val right = IntArray(h) { -1 }
                while (n > 0) {
                    val i = stack[--n]; val x = i % w; val y = i / w; count++
                    if (x < left[y]) left[y] = x; if (x > right[y]) right[y] = x
                    if (x > 0 && on[i - 1] && !seen[i - 1]) { seen[i - 1] = true; stack[n++] = i - 1 }
                    if (x < w - 1 && on[i + 1] && !seen[i + 1]) { seen[i + 1] = true; stack[n++] = i + 1 }
                    if (y > 0 && on[i - w] && !seen[i - w]) { seen[i - w] = true; stack[n++] = i - w }
                    if (y < h - 1 && on[i + w] && !seen[i + w]) { seen[i + w] = true; stack[n++] = i + w }
                }
                if (count < w * h / 25) continue
                val rim = ArrayList<Point>()
                for (y in 0 until h) if (right[y] >= 0) { rim += Point(left[y].toFloat(), y.toFloat()); rim += Point(right[y] + 1f, y.toFloat()); rim += Point(left[y].toFloat(), y + 1f); rim += Point(right[y] + 1f, y + 1f) }
                val four = fourSides(hull(rim)) ?: continue
                // A sheet fills its own outline. A bright wall behind things does not.
                if (count > abs(Quad.signedArea(four)) * 0.72f) out += four
            }
            return out
        }

        private fun hull(points: List<Point>): List<Point> {
            val p = points.distinct().sortedWith(compareBy({ it.x }, { it.y }))
            if (p.size < 4) return p
            fun turn(a: Point, b: Point, c: Point) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
            fun half(l: List<Point>): MutableList<Point> { val s = ArrayList<Point>(); for (q in l) { while (s.size >= 2 && turn(s[s.size - 2], s[s.size - 1], q) <= 0) s.removeAt(s.size - 1); s += q }; s.removeAt(s.size - 1); return s }
            return half(p) + half(p.reversed())
        }

        /** Takes away the side whose neighbours, made longer, add the least area, until four are left. */
        private fun fourSides(hull: List<Point>): List<Point>? {
            val p = hull.toMutableList()
            while (p.size > 4) {
                var least = Float.MAX_VALUE; var at = -1; var corner: Point? = null
                for (i in p.indices) {
                    val a = p[(i + p.size - 1) % p.size]; val b = p[i]; val c = p[(i + 1) % p.size]; val d = p[(i + 2) % p.size]
                    val x = cross(a, b, d, c) ?: continue
                    // The two sides have to meet beyond this one, not behind it.
                    if ((x - b).let { it.x * (b.x - a.x) + it.y * (b.y - a.y) } < 0) continue
                    val more = abs((b.x - x.x) * (c.y - x.y) - (b.y - x.y) * (c.x - x.x)) / 2
                    if (more < least) { least = more; at = i; corner = x }
                }
                if (at < 0) return null
                val next = (at + 1) % p.size
                p[at] = corner!!; p.removeAt(next)
            }
            return p.takeIf { it.size == 4 && inside(it) }
        }

        private fun cross(a: Point, b: Point, c: Point, d: Point): Point? {
            val r = b - a; val s = d - c; val n = r.x * s.y - r.y * s.x
            if (abs(n) < 1e-3f) return null
            val t = ((c.x - a.x) * s.y - (c.y - a.y) * s.x) / n
            return a + r * t
        }

        private fun inside(p: List<Point>): Boolean = p.all { it.x > -w * 0.06f && it.x < w * 1.06f && it.y > -h * 0.06f && it.y < h * 1.06f }

        /** Long straight edges, taken two and two. This finds white paper on a white table, where no area stands out. */
        fun lines(): List<List<Point>> {
            val steps = 90; val reach = hypot(w.toFloat(), h.toFloat()).toInt() + 2
            val votes = Array(steps) { IntArray(2 * reach + 1) }
            val cs = FloatArray(steps) { cos(it * PI / steps).toFloat() }; val sn = FloatArray(steps) { sin(it * PI / steps).toFloat() }
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x; val s = strength[i]
                if (s < weak) continue
                // The edge itself knows its direction, so it only votes for lines that run its way.
                var angle = kotlin.math.atan2(gy[i].toFloat(), gx[i].toFloat()); if (angle < 0) angle += PI.toFloat()
                val a = (angle * steps / PI).roundToInt()
                for (k in a - 2..a + 2) { val t = ((k % steps) + steps) % steps; votes[t][(x * cs[t] + y * sn[t]).roundToInt() + reach]++ }
            }
            class Line(val t: Int, val r: Int, val n: Int)
            val found = ArrayList<Line>()
            val enough = minOf(w, h) / 4
            for (t in 0 until steps) for (r in 1 until 2 * reach) if (votes[t][r] + votes[t][r - 1] + votes[t][r + 1] >= enough && votes[t][r] >= votes[t][r - 1] && votes[t][r] >= votes[t][r + 1]) found += Line(t, r - reach, votes[t][r] + votes[t][r - 1] + votes[t][r + 1])
            val kept = ArrayList<Line>()
            for (l in found.sortedByDescending { it.n }) {
                if (kept.size >= 14) break
                if (kept.none { o -> val d = abs(o.t - l.t).let { minOf(it, steps - it) }; val r = if (abs(o.t - l.t) > steps / 2) -l.r else l.r; d <= 4 && abs(o.r - r) < 7 }) kept += l
            }
            fun meet(a: Line, b: Line): Point? { val n = cs[a.t] * sn[b.t] - sn[a.t] * cs[b.t]; if (abs(n) < 0.25f) return null; return Point((a.r * sn[b.t] - b.r * sn[a.t]) / n, (b.r * cs[a.t] - a.r * cs[b.t]) / n) }
            fun apart(a: Line, b: Line) = abs(a.t - b.t).let { minOf(it, steps - it) }
            val pairs = ArrayList<Pair<Line, Line>>()
            for (i in kept.indices) for (j in i + 1 until kept.size) if (apart(kept[i], kept[j]) <= 13) pairs += kept[i] to kept[j]
            val out = ArrayList<Pair<Float, List<Point>>>()
            for (i in pairs.indices) for (j in i + 1 until pairs.size) {
                val (a, b) = pairs[i]; val (c, d) = pairs[j]
                val p = listOf(meet(a, c) ?: continue, meet(c, b) ?: continue, meet(b, d) ?: continue, meet(d, a) ?: continue)
                if (!inside(p) || abs(Quad.signedArea(p)) < w * h * 0.06f) continue
                val s = score(p); if (s > 0) out += s to p
            }
            return out.sortedByDescending { it.first }.take(4).map { it.second }
        }

        // ---- measuring

        /** The part of the outline that lies on edges, the weakest side counting most. */
        fun support(p: List<Point>): Float {
            val middle = Point(p.map { it.x }.average().toFloat(), p.map { it.y }.average().toFloat())
            val sides = p.indices.map { i -> side(p[i], p[(i + 1) % 4], middle) }
            return sides.min() * 0.5f + sides.average().toFloat() * 0.5f
        }

        private fun side(a: Point, b: Point, middle: Point): Float {
            val long = a.to(b); if (long < 8) return 0f
            val nx = -(b.y - a.y) / long; val ny = (b.x - a.x) / long
            // Paper that runs out of the picture has no edge there. That is no proof against it.
            val rim = 0.015f
            fun onRim(p: Point) = p.x < w * rim + 2 && middle.x > p.x || p.x > w * (1 - rim) - 2 || p.y < h * rim + 2 || p.y > h * (1 - rim) - 2
            if (onRim(a) && onRim(b) && (abs(a.x - b.x) < w * 0.03f && (a.x < w * 0.03f || a.x > w * 0.97f) || abs(a.y - b.y) < h * 0.03f && (a.y < h * 0.03f || a.y > h * 0.97f))) return RIM
            val inward = if ((middle.x - a.x) * nx + (middle.y - a.y) * ny > 0) 1 else -1
            val n = maxOf(12, (long / 3).toInt()); var hits = 0f
            for (k in 0 until n) {
                val t = 0.04f + 0.92f * k / (n - 1)
                val x = a.x + (b.x - a.x) * t; val y = a.y + (b.y - a.y) * t
                var most = 0f
                for (o in -2..2) {
                    val xx = (x + nx * o).roundToInt(); val yy = (y + ny * o).roundToInt()
                    if (xx < 1 || yy < 1 || xx > w - 2 || yy > h - 2) continue
                    val i = yy * w + xx; val along = (gx[i] * nx + gy[i] * ny) * inward
                    // Brighter inside is what paper looks like; the other way round it may still be paper on a white sheet.
                    most = maxOf(most, if (along > 0) along else -along * 0.6f)
                }
                if (most >= weak) hits += 1f else if (most >= weak * 0.5f) hits += 0.4f
            }
            return hits / n
        }

        /** Support first, then size: of two outlines that are both there, the larger one is the sheet and the smaller one something printed on it. */
        fun score(p: List<Point>): Float {
            val area = abs(Quad.signedArea(p)) / (w * h)
            if (area < 0.05f || !shapely(p)) return 0f
            return support(p) * (0.55f + 0.45f * sqrt(minOf(1f, area)))
        }

        /** Corners of a real sheet stay well away from flat and from needle sharp, however it is tilted. */
        private fun shapely(p: List<Point>): Boolean = p.indices.all { i ->
            val a = p[(i + 3) % 4] - p[i]; val b = p[(i + 1) % 4] - p[i]
            val c = (a.x * b.x + a.y * b.y) / maxOf(1f, hypot(a.x, a.y) * hypot(b.x, b.y))
            abs(c) < 0.62f
        }

        /** Lays each side onto the strongest edge near it and lets the sides meet again. */
        fun settle(p: List<Point>, reach: Int): List<Point>? {
            val middle = Point(p.map { it.x }.average().toFloat(), p.map { it.y }.average().toFloat())
            val sides = p.indices.map { i -> fit(p[i], p[(i + 1) % 4], middle, reach) }
            val out = p.indices.map { i -> val a = sides[(i + 3) % 4]; val b = sides[i]; cross(a.first, a.second, b.first, b.second) ?: return null }
            return out.takeIf { inside(it) && it.indices.all { i -> it[i].to(p[i]) < reach * 3 + maxOf(w, h) * 0.03f } }
        }

        private fun fit(a: Point, b: Point, middle: Point, reach: Int): Pair<Point, Point> {
            val long = a.to(b); if (long < 8) return a to b
            val nx = -(b.y - a.y) / long; val ny = (b.x - a.x) / long
            val inward = if ((middle.x - a.x) * nx + (middle.y - a.y) * ny > 0) 1 else -1
            val n = (long / 2).toInt().coerceIn(12, 240)
            val at = FloatArray(n); val off = FloatArray(n); val weight = FloatArray(n)
            for (k in 0 until n) {
                val t = 0.06f + 0.88f * k / (n - 1); at[k] = t
                val x = a.x + (b.x - a.x) * t; val y = a.y + (b.y - a.y) * t
                var most = 0f
                for (o in -reach..reach) {
                    val xx = (x + nx * o).roundToInt(); val yy = (y + ny * o).roundToInt()
                    if (xx < 1 || yy < 1 || xx > w - 2 || yy > h - 2) continue
                    val i = yy * w + xx; val along = (gx[i] * nx + gy[i] * ny) * inward
                    val v = (if (along > 0) along else -along * 0.4f) * (1f - 0.35f * abs(o) / (reach + 1))
                    if (v > most && v >= weak * 0.6f) { most = v; off[k] = o.toFloat() }
                }
                weight[k] = most
            }
            if (weight.count { it > 0 } < n / 4) return a to b
            // Two rounds: the first line shows which points belong to something else, the second leaves them out.
            var m = 0f; var c = 0f
            for (round in 0..3) {
                var sw = 0f; var sx = 0f; var sy = 0f; var sxx = 0f; var sxy = 0f
                for (k in 0 until n) {
                    if (weight[k] <= 0f) continue
                    val d = abs(off[k] - (m * at[k] + c)); val v = if (round == 0) 1f else 1f / (1f + d * d * round)
                    sw += v; sx += v * at[k]; sy += v * off[k]; sxx += v * at[k] * at[k]; sxy += v * at[k] * off[k]
                }
                val det = sw * sxx - sx * sx
                if (det < 1e-4f) { c = if (sw > 0) sy / sw else 0f; m = 0f } else { m = (sw * sxy - sx * sy) / det; c = (sy - m * sx) / sw }
            }
            return Point(a.x + nx * c, a.y + ny * c) to Point(b.x + nx * (m + c), b.y + ny * (m + c))
        }
    }
}
