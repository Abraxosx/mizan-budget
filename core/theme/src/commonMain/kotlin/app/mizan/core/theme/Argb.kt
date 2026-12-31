package app.mizan.core.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Colours as plain 0xAARRGGBB numbers, so that themes need nothing of Android. */
object Argb {
    const val BLACK: Int = 0xFF000000.toInt()
    const val WHITE: Int = 0xFFFFFFFF.toInt()

    fun of(a: Int, r: Int, g: Int, b: Int): Int = (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    fun rgb(r: Int, g: Int, b: Int): Int = of(255, r, g, b)
    fun alpha(c: Int): Int = c ushr 24
    fun red(c: Int): Int = c shr 16 and 255
    fun green(c: Int): Int = c shr 8 and 255
    fun blue(c: Int): Int = c and 255
    fun solid(c: Int): Int = c or BLACK
    fun withAlpha(c: Int, percent: Int): Int = (c and 0xFFFFFF) or ((percent.coerceIn(0, 100) * 255 / 100) shl 24)

    /** [part] of 0 is [a], 1 is [b]. */
    fun mix(a: Int, b: Int, part: Double): Int {
        fun m(x: Int, y: Int) = (x + (y - x) * part.coerceIn(0.0, 1.0)).roundToInt()
        return of(m(alpha(a), alpha(b)), m(red(a), red(b)), m(green(a), green(b)), m(blue(a), blue(b)))
    }

    /** What is seen when [top], which may be partly transparent, lies on [under]. */
    fun over(top: Int, under: Int): Int = solid(mix(solid(under), solid(top), alpha(top) / 255.0))

    private fun linear(v: Int): Double { val x = v / 255.0; return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
    fun luminance(c: Int): Double = 0.2126 * linear(red(c)) + 0.7152 * linear(green(c)) + 0.0722 * linear(blue(c))

    /** The contrast ratio of WCAG 2, from 1 to 21. */
    fun contrast(a: Int, b: Int): Double { val x = luminance(a); val y = luminance(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }

    fun hex(c: Int): String = (if (alpha(c) == 255) c and 0xFFFFFF else c).let { v ->
        val digits = if (alpha(c) == 255) 6 else 8
        "#" + (v.toLong() and 0xFFFFFFFFL).toString(16).uppercase().padStart(digits, '0')
    }

    /** Takes "#0F8", "0F766E" and "FF0F766E", with or without the sign in front. */
    fun parse(text: String): Int? {
        val t = text.trim().removePrefix("#")
        if (t.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
        return when (t.length) {
            3 -> t.map { "$it$it" }.joinToString("").toLong(16).toInt() or BLACK
            6 -> t.toLong(16).toInt() or BLACK
            8 -> t.toLong(16).toInt()
            else -> null
        }
    }

    /** Hue in degrees, saturation and lightness from 0 to 1. */
    fun hsl(c: Int): Triple<Double, Double, Double> {
        val r = red(c) / 255.0; val g = green(c) / 255.0; val b = blue(c) / 255.0
        val hi = maxOf(r, g, b); val lo = minOf(r, g, b); val l = (hi + lo) / 2; val d = hi - lo
        if (d < 1e-9) return Triple(0.0, 0.0, l)
        val s = d / (1 - abs(2 * l - 1))
        val h = when (hi) { r -> ((g - b) / d).mod(6.0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60
        return Triple(h, s.coerceIn(0.0, 1.0), l)
    }

    fun ofHsl(h: Double, s: Double, l: Double): Int {
        val c = (1 - abs(2 * l - 1)) * s; val x = c * (1 - abs((h / 60).mod(2.0) - 1)); val m = l - c / 2
        val (r, g, b) = when ((h.mod(360.0) / 60).toInt()) { 0 -> Triple(c, x, 0.0); 1 -> Triple(x, c, 0.0); 2 -> Triple(0.0, c, x); 3 -> Triple(0.0, x, c); 4 -> Triple(x, 0.0, c); else -> Triple(c, 0.0, x) }
        return rgb(((r + m) * 255).roundToInt(), ((g + m) * 255).roundToInt(), ((b + m) * 255).roundToInt())
    }
}

/** Makes colours livelier without losing what they are. Quiet colours, such as the white of Phantom Void, stay quiet. */
object Vivid {
    private const val QUIET = 0.12

    /** The neighbour of [c] on the colour wheel, a little stronger. */
    fun shift(c: Int, degrees: Double, strength: Double = 1.12, light: Double = 1.0): Int {
        val (h, s, l) = Argb.hsl(c)
        return if (s < QUIET) Argb.ofHsl(h, s, (l * light).coerceIn(0.0, 1.0)) else Argb.ofHsl(h + degrees, (s * strength).coerceAtMost(1.0), (l * light).coerceIn(0.0, 1.0))
    }

    /** What a button and a bar flow through when a theme names only one accent. */
    fun flow(c: Int): Gradient = Gradient(listOf(shift(c, -14.0), c, shift(c, 24.0)), 90)

    /** Two colours become three, with a brighter beginning. A gradient that is strong already is left alone. */
    fun rich(g: Gradient): Gradient {
        if (g.colors.size != 2) return g
        val (a, b) = g.colors
        if (Argb.hsl(a).second.let { it < QUIET || it > 0.95 && Argb.hsl(a).third > 0.45 }) return g
        val bright = shift(a, -8.0, 1.2, if (Argb.hsl(a).third < 0.45) 1.32 else 1.04)
        return Gradient(listOf(bright, shift(Argb.mix(a, b, 0.4), 14.0, 1.25), b), g.angle, g.type)
    }
}

/** Finds colours that can be read. [AA] is what WCAG asks of normal text, [LARGE] of big figures, icons and hints. */
object Contrast {
    const val AA = 4.5
    const val LARGE = 3.0

    /** The nearest shade of [ink] that reaches [ratio] on every one of [on]. The hue stays, only the lightness moves. */
    fun fix(ink: Int, on: List<Int>, ratio: Double = AA): Int {
        fun worst(c: Int) = on.minOf { Argb.contrast(c, it) }
        if (on.isEmpty() || worst(ink) >= ratio) return ink
        for (step in 1..50) {
            val light = Argb.mix(ink, Argb.WHITE, step / 50.0); val dark = Argb.mix(ink, Argb.BLACK, step / 50.0)
            val best = if (worst(light) >= worst(dark)) light else dark
            if (worst(best) >= ratio) return best
        }
        return if (worst(Argb.WHITE) >= worst(Argb.BLACK)) Argb.WHITE else Argb.BLACK
    }

    /** White or near-black, whichever is easier to read on all of [on]. */
    fun ink(on: List<Int>): Int { val dark = 0xFF0B0F0E.toInt(); return if (on.minOf { Argb.contrast(Argb.WHITE, it) } >= on.minOf { Argb.contrast(dark, it) }) Argb.WHITE else dark }

    /** Moves [colors] away from [ink] until it can be read on each of them. */
    fun under(ink: Int, colors: List<Int>, ratio: Double = AA): List<Int> {
        val away = if (Argb.luminance(ink) > 0.4) Argb.BLACK else Argb.WHITE
        return colors.map { c -> (0..50).map { Argb.mix(c, away, it / 50.0) }.firstOrNull { Argb.contrast(ink, it) >= ratio } ?: away }
    }
}
