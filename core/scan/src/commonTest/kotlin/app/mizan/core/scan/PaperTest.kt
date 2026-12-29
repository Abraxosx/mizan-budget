package app.mizan.core.scan

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaperTest {
    private fun inside(q: Quad, x: Float, y: Float): Boolean { val c = q.corners; return c.indices.all { i -> val a = c[i]; val b = c[(i + 1) % 4]; (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x) >= 0 } }

    /** A receipt with print on a table, in uneven light. */
    private fun drawn(q: Quad, w: Int = 900, h: Int = 1_200, paper: Int = 225, table: Int = 95, noise: Int = 8): Gray {
        val r = Random(4)
        return Gray(w, h, IntArray(w * h) { i ->
            val x = (i % w) / w.toFloat(); val y = (i / w) / h.toFloat()
            val print = (i / w) / 14 % 3 == 0 && (i % w) / 5 % 3 != 0 && inside(q, x - 0.05f, y - 0.05f) && inside(q, x + 0.05f, y + 0.05f)
            val v = if (!inside(q, x, y)) table + ((i / w) / 40 % 2) * 12 else if (print) 70 else paper
            (v * (0.75f + 0.3f * x) + r.nextInt(-noise, noise + 1)).toInt().coerceIn(0, 255)
        })
    }

    private val tilted = Quad(Point(0.22f, 0.12f), Point(0.74f, 0.2f), Point(0.68f, 0.9f), Point(0.14f, 0.8f))

    @Test fun findsATiltedReceiptOnATable() {
        for ((paper, table) in listOf(225 to 95, 235 to 160, 180 to 60)) {
            val found = assertNotNull(PaperFinder.findExactly(drawn(tilted, paper = paper, table = table)), "$paper on $table")
            assertTrue(found.quad.distance(tilted) < 0.02f, "$paper on $table: off by ${found.quad.distance(tilted)}")
            assertTrue(found.confidence >= PaperFinder.SURE)
        }
    }

    @Test fun theViewfinderFindsItInASmallPictureToo() = assertTrue(assertNotNull(PaperFinder.find(drawn(tilted, 360, 480))).quad.distance(tilted) < 0.04f)

    @Test fun anEmptyTableIsNoPaper() {
        val r = Random(1)
        assertNull(PaperFinder.find(Gray(600, 800, IntArray(480_000) { 120 + r.nextInt(-10, 11) })))
        assertNull(PaperFinder.findExactly(Gray(8, 8, IntArray(64))))
        assertNull(PaperFinder.find(Gray(1, 1, IntArray(1))))
    }

    private fun filtered(f: ScanFilter, w: Int, h: Int, pixels: IntArray): IntArray {
        val g = Gray(w, h, IntArray(pixels.size) { pixels[it] and 255 }); val z = Enhancer.small(Size(w, h))
        val small = IntArray(z.width * z.height) { i -> val x0 = (i % z.width) * w / z.width; val y0 = (i / z.width) * h / z.height; val x1 = maxOf(x0 + 1, (i % z.width + 1) * w / z.width); val y1 = maxOf(y0 + 1, (i / z.width + 1) * h / z.height); var s = 0; for (y in y0 until y1) for (x in x0 until x1) s += g.data[y * w + x]; val v = s / ((y1 - y0) * (x1 - x0)); v shl 16 or (v shl 8) or v }
        val out = pixels.copyOf()
        Enhancer(f, w, h, small, z.width, z.height).run({ y, n, a -> out.copyInto(a, 0, y * w, (y + n) * w) }, { y, n, a -> a.copyInto(out, y * w, 0, n * w) })
        return out
    }
    private fun page(w: Int, h: Int) = IntArray(w * h) { i -> val x = i % w; val y = i / w; val light = if (x + y > (w + h) / 2) 120 else 235; val v = if (y / 6 % 4 == 0 && x / 4 % 3 == 0 && x in 20 until w - 20) light * 45 / 100 else light; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }

    @Test fun aShadowDisappearsAndThePrintStays() {
        val w = 400; val h = 600; val page = page(w, h)
        for (f in listOf(ScanFilter.ENHANCE, ScanFilter.GRAY, ScanFilter.BLACK_WHITE)) {
            val out = filtered(f, w, h, page)
            fun mean(right: Boolean, print: Boolean): Int { var s = 0L; var n = 0; for (y in 40 until h - 40) for (x in 30 until w - 30) { val dark = y / 6 % 4 == 0 && x / 4 % 3 == 0; if (dark == print && (x + y > (w + h) / 2 + 60) == right && (right || x + y < (w + h) / 2 - 60)) { s += out[y * w + x] and 255; n++ } }; return (s / n).toInt() }
            assertTrue(mean(true, false) > 215 && mean(false, false) > 215, "$f paper ${mean(true, false)} and ${mean(false, false)}")
            assertTrue(mean(true, true) < 110 && mean(false, true) < 110, "$f print ${mean(true, true)} and ${mean(false, true)}")
            assertTrue(out.all { it ushr 24 == 255 })
            if (f == ScanFilter.BLACK_WHITE) assertTrue(out.all { it and 0xFFFFFF == 0 || it and 0xFFFFFF == 0xFFFFFF })
        }
        assertTrue(filtered(ScanFilter.ORIGINAL, w, h, page).contentEquals(page))
    }

    @Test fun anEmptySheetStaysWhiteAndOddSizesWork() {
        val r = Random(2)
        val blank = filtered(ScanFilter.BLACK_WHITE, 200, 200, IntArray(40_000) { val v = 200 + r.nextInt(-6, 7); (0xFF shl 24) or (v shl 16) or (v shl 8) or v })
        assertTrue(blank.count { it and 255 == 0 } < 400, "noise turned black")
        for ((w, h) in listOf(1 to 1, 1 to 200, 200 to 1, 7 to 65, 64 to 64)) for (f in ScanFilter.entries) assertEquals(w * h, filtered(f, w, h, page(w, h)).size)
        assertTrue(Enhancer.small(Size(300, 8_000)).let { it.width * it.height < 400_000 })
    }

    /** Print that is only a tenth darker than the paper comes out black, and the paper around it white. */
    @Test fun fadedThermalPrintIsReadableAgain() {
        val w = 240; val h = 240; val r = kotlin.random.Random(3)
        fun print(x: Int, y: Int) = y % 24 in 8..13 && x % 12 in 3..7 && x in 20..220
        val page = IntArray(w * h) { i -> val v = (if (print(i % w, i / w)) 186 else 212) + r.nextInt(-3, 4); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val out = filtered(ScanFilter.THERMAL, w, h, page)
        val inside = (0 until w * h).filter { val x = it % w; val y = it / w; y % 24 in 9..12 && x % 12 in 4..6 && x in 24..216 }.map { out[it] and 255 }
        val paper = (0 until w * h).filter { it / w % 24 in 17..23 }.map { out[it] and 255 }
        assertTrue(inside.average() < 70, "print ${inside.average()}"); assertTrue(paper.average() > 235, "paper ${paper.average()}")
        val gray = filtered(ScanFilter.GRAY, w, h, page).let { g -> (0 until w * h).filter { val x = it % w; val y = it / w; y % 24 in 9..12 && x % 12 in 4..6 && x in 24..216 }.map { g[it] and 255 }.average() }
        assertTrue(inside.average() < gray)
    }

    @Test fun piecesOfInkAreFoundWhole() {
        val art = listOf("..#...#....", "..#...#..##", "..#####..##", "...........", "####.......")
        val ink = Ink(11, 5, BooleanArray(55) { art[it / 11][it % 11] == '#' })
        assertEquals(setOf(Box(2, 0, 7, 3), Box(9, 1, 11, 3), Box(0, 4, 4, 5)), ink.pieces().toSet())
    }
}
