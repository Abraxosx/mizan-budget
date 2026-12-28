package app.mizan.core.scan

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A point of a picture. Pictures are not money, so ordinary decimals are fine here. */
data class Point(val x: Float, val y: Float) {
    operator fun plus(o: Point) = Point(x + o.x, y + o.y)
    operator fun minus(o: Point) = Point(x - o.x, y - o.y)
    operator fun times(f: Float) = Point(x * f, y * f)
    fun to(o: Point): Float = hypot(x - o.x, y - o.y)
}

data class Size(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
    val turned: Size get() = Size(height, width)
}

/**
 * The four corners of a sheet of paper, from the top left clockwise. They are fractions of the picture, so they fit
 * every size of it: the small one that is searched, the one on the screen and the one that is kept.
 */
data class Quad(val topLeft: Point, val topRight: Point, val bottomRight: Point, val bottomLeft: Point) {
    val corners: List<Point> get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun with(corner: Int, p: Point): Quad {
        val q = Point(p.x.coerceIn(0f, 1f), p.y.coerceIn(0f, 1f))
        return when (corner) { 0 -> copy(topLeft = q); 1 -> copy(topRight = q); 2 -> copy(bottomRight = q); else -> copy(bottomLeft = q) }
    }

    /** Part of the picture that lies inside. */
    val area: Float get() = abs(signedArea(corners))

    /** True while no corner points inwards and no sides cross; anything else cannot be flattened. */
    val usable: Boolean get() {
        val c = corners
        if (area < MIN_AREA) return false
        val turns = c.indices.map { i -> val a = c[i]; val b = c[(i + 1) % 4]; val d = c[(i + 2) % 4]; (b.x - a.x) * (d.y - b.y) - (b.y - a.y) * (d.x - b.x) }
        return turns.all { it > 1e-5f }
    }

    /** The largest distance any corner moved, as a fraction of the picture. */
    fun distance(o: Quad): Float = corners.indices.maxOf { corners[it].to(o.corners[it]) }

    /** The same corners after the picture was turned clockwise by [quarters] quarter turns. */
    fun turned(quarters: Int): Quad {
        var c = corners
        repeat(((quarters % 4) + 4) % 4) { c = c.map { Point(1f - it.y, it.x) }.let { listOf(it[3], it[0], it[1], it[2]) } }
        return Quad(c[0], c[1], c[2], c[3])
    }

    /** A hair smaller, so that no thin line of the table is left along the edge. */
    fun trimmed(by: Float = 0.007f): Quad {
        val m = Point(corners.map { it.x }.average().toFloat(), corners.map { it.y }.average().toFloat())
        val c = corners.map { it + (m - it) * by }
        return Quad(c[0], c[1], c[2], c[3])
    }

    fun encode(): String = corners.joinToString(",") { "${(it.x * SCALE).roundToInt()},${(it.y * SCALE).roundToInt()}" }

    companion object {
        private const val SCALE = 100_000
        private const val MIN_AREA = 0.002f
        val FULL = Quad(Point(0f, 0f), Point(1f, 0f), Point(1f, 1f), Point(0f, 1f))

        fun decode(s: String): Quad? {
            val n = s.split(',').map { it.toIntOrNull() ?: return null }
            if (n.size != 8 || n.any { it !in 0..SCALE }) return null
            val p = n.chunked(2).map { Point(it[0] / SCALE.toFloat(), it[1] / SCALE.toFloat()) }
            return Quad(p[0], p[1], p[2], p[3])
        }

        /** Puts four corners in order. The one nearest to the top left comes first, and then it goes clockwise. */
        fun of(points: List<Point>): Quad {
            require(points.size == 4) { "a sheet has four corners" }
            val c = Point(points.map { it.x }.average().toFloat(), points.map { it.y }.average().toFloat())
            val round = points.sortedBy { kotlin.math.atan2(it.y - c.y, it.x - c.x) }
            val first = round.indices.minBy { round[it].x + round[it].y }
            val o = List(4) { round[(first + it) % 4] }
            return Quad(o[0], o[1], o[2], o[3])
        }

        internal fun signedArea(p: List<Point>): Float { var s = 0f; for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a.x * b.y - b.x * a.y }; return s / 2 }
    }
}

/** How large the flattened sheet becomes. */
object SmartFit {
    /** Enough to read small print on a receipt as wide as a hand, and no more than a phone can hold in memory. */
    const val MAX_PIXELS = 5_000_000L
    const val MAX_WIDTH = 1_600
    const val MAX_HEIGHT = 8_000

    /**
     * Width through height of the real sheet, worked out from how perspective bent it (Zhang and He, "Whiteboard scanning
     * and image enhancement"). A camera sees a square from the side as a trapezium; the average length of opposite sides
     * would make the text look squeezed. Falls back to those lengths when the view is almost straight or the numbers make no sense.
     */
    fun aspect(q: Quad, picture: Size): Float {
        val w = picture.width.toFloat(); val h = picture.height.toFloat()
        val m = q.corners.map { Point(it.x * w, it.y * h) }
        val across = (m[0].to(m[1]) + m[3].to(m[2])) / 2
        val down = (m[0].to(m[3]) + m[1].to(m[2])) / 2
        val plain = across / maxOf(1f, down)
        // The corners in the order of the paper: m1 top left, m2 top right, m3 bottom left, m4 bottom right, around the middle.
        fun at(p: Point) = doubleArrayOf((p.x - w / 2).toDouble(), (p.y - h / 2).toDouble(), 1.0)
        val m1 = at(m[0]); val m2 = at(m[1]); val m3 = at(m[3]); val m4 = at(m[2])
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val d2 = dot(cross(m2, m4), m3); val d3 = dot(cross(m3, m4), m2)
        if (abs(d2) < 1e-6 || abs(d3) < 1e-6) return plain
        val k2 = dot(cross(m1, m4), m3) / d2
        val k3 = dot(cross(m1, m4), m2) / d3
        val n2 = DoubleArray(3) { k2 * m2[it] - m1[it] }
        val n3 = DoubleArray(3) { k3 * m3[it] - m1[it] }
        // Nearly no perspective: the lengths themselves are right, and the focal length cannot be told.
        if (abs(n2[2]) < 0.03 || abs(n3[2]) < 0.03) return plain
        val f2 = -(n2[0] * n3[0] + n2[1] * n3[1]) / (n2[2] * n3[2])
        val long = maxOf(w, h).toDouble()
        // Phone cameras see between a wide and a gentle tele angle. Anything else is noise in the corners.
        if (f2 < (0.45 * long) * (0.45 * long) || f2 > (3.5 * long) * (3.5 * long)) return plain
        val a = sqrt((n2[0] * n2[0] + n2[1] * n2[1]) / f2 + n2[2] * n2[2])
        val b = sqrt((n3[0] * n3[0] + n3[1] * n3[1]) / f2 + n3[2] * n3[2])
        val real = (a / b).toFloat()
        return if (real.isNaN() || real < plain / 2 || real > plain * 2) plain else real
    }

    /** The size of the saved picture: the shape of the paper, as sharp as the photo was, inside what memory allows. */
    fun size(q: Quad, picture: Size, maxPixels: Long = MAX_PIXELS): Size {
        val w = picture.width.toFloat(); val h = picture.height.toFloat()
        val m = q.corners.map { Point(it.x * w, it.y * h) }
        val aspect = aspect(q, picture).coerceIn(0.02f, 50f)
        val across = maxOf(m[0].to(m[1]), m[3].to(m[2]))
        val down = maxOf(m[0].to(m[3]), m[1].to(m[2]))
        // Neither direction loses detail that the photo has.
        var width = maxOf(across, down * aspect)
        var height = width / aspect
        val shrink = minOf(1f, MAX_WIDTH / minOf(width, height), MAX_HEIGHT / maxOf(width, height), sqrt(maxPixels.toDouble() / (width.toDouble() * height)).toFloat())
        width *= shrink; height *= shrink
        return Size(maxOf(1, width.toInt()), maxOf(1, height.toInt()))
    }

    /** How often a photo is halved while it is opened, so that it never takes more than [maxPixels]. */
    fun sample(picture: Size, maxPixels: Long): Int {
        var s = 1
        while (picture.pixels / (s.toLong() * s) > maxPixels) s *= 2
        return s
    }
}
