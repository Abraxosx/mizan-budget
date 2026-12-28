package app.mizan.core.scan

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmartFitTest {
    private val photo = Size(3_000, 4_000)

    /** Where a camera above a table sees the corners of a sheet that is turned and tilted. */
    private fun seen(wide: Float, tall: Float, turn: Double, tiltX: Double, tiltY: Double, far: Float = 3f, focal: Float = 3_200f, picture: Size = photo): Quad {
        val p = listOf(-wide to -tall, wide to -tall, wide to tall, -wide to tall).map { (x0, y0) ->
            val x = x0 / 2 * cos(turn) - y0 / 2 * sin(turn); val y = x0 / 2 * sin(turn) + y0 / 2 * cos(turn)
            val y1 = y * cos(tiltX); val z1 = y * sin(tiltX)
            val x2 = x * cos(tiltY) + z1 * sin(tiltY); val z2 = -x * sin(tiltY) + z1 * cos(tiltY) + far
            Point(((picture.width / 2 + focal * x2 / z2) / picture.width).toFloat(), ((picture.height / 2 + focal * y1 / z2) / picture.height).toFloat())
        }
        return Quad(p[0], p[1], p[2], p[3])
    }

    @Test fun aTiltedReceiptKeepsItsRealShape() {
        for ((wide, tall) in listOf(0.8f to 2.0f, 1.0f to 1.41f, 1.6f to 1.0f, 0.5f to 2.2f)) for (turn in listOf(0.0, 0.15, -0.3)) for (tilt in listOf(0.0, 0.25, 0.5)) {
            val q = seen(wide, tall, turn, tilt, tilt / 2)
            val a = SmartFit.aspect(q, photo)
            assertTrue(abs(a / (wide / tall) - 1) < 0.06f, "$wide x $tall turned $turn tilted $tilt became $a")
        }
    }

    @Test fun theSavedSizeFollowsTheShapeAndIsNeverEmpty() {
        val q = seen(0.8f, 2.0f, 0.1, 0.3, 0.1)
        val z = SmartFit.size(q, photo)
        assertTrue(abs(z.width / z.height.toFloat() - 0.4f) < 0.03f, "$z")
        for (tiny in listOf(Quad(Point(0f, 0f), Point(1e-4f, 0f), Point(1e-4f, 1e-4f), Point(0f, 1e-4f)), Quad(Point(0f, 0f), Point(0f, 0f), Point(0f, 0f), Point(0f, 0f)))) {
            val s = SmartFit.size(tiny, photo); assertTrue(s.width >= 1 && s.height >= 1, "$s")
        }
    }

    @Test fun aHugePhotoStaysInsideTheMemoryOfAPhone() {
        for (p in listOf(Size(12_000, 9_000), Size(1_000, 60_000), Size(60_000, 1_000), Size(16_320, 12_240))) {
            val z = SmartFit.size(Quad.FULL, p)
            assertTrue(z.pixels <= SmartFit.MAX_PIXELS && minOf(z.width, z.height) in 1..SmartFit.MAX_WIDTH && maxOf(z.width, z.height) <= SmartFit.MAX_HEIGHT, "$p became $z")
            val s = SmartFit.sample(p, 8_000_000); assertTrue(p.pixels / (s.toLong() * s) <= 8_000_000 && (s == 1 || p.pixels / (s.toLong() * s / 4) > 8_000_000))
        }
        assertEquals(1, SmartFit.sample(Size(1_000, 1_000), 8_000_000))
    }

    @Test fun aSmallPhotoIsNotMadeLarger() = assertEquals(Size(600, 800), SmartFit.size(Quad.FULL, Size(600, 800)))

    @Test fun turningThePhotoTurnsTheCornersAndTheSize() {
        val q = seen(0.8f, 1.8f, 0.12, 0.3, 0.1)
        assertTrue(q.usable && q.turned(1).usable && q.turned(3).usable)
        assertTrue(q.turned(4).distance(q) < 1e-5f && q.turned(1).turned(3).distance(q) < 1e-5f && q.turned(-1).distance(q.turned(3)) < 1e-5f)
        val a = SmartFit.size(q, photo); val b = SmartFit.size(q.turned(1), photo.turned)
        assertTrue(abs(a.width - b.height) <= 2 && abs(a.height - b.width) <= 2, "$a and $b")
        // What was at the top left is at the top right after a turn clockwise.
        assertEquals(1f - q.topLeft.y, q.turned(1).topRight.x)
    }

    @Test fun cornersSurviveBeingWrittenDown() {
        val q = seen(0.9f, 1.4f, 0.2, 0.2, 0.2)
        assertTrue(assertNotNull(Quad.decode(q.encode())).distance(q) < 1e-4f)
        for (bad in listOf("", "1,2,3", "a,b,c,d,e,f,g,h", "0,0,0,0,0,0,0,999999", "-1,0,0,0,0,0,0,0")) assertNull(Quad.decode(bad), bad)
    }

    @Test fun cornersComeInOrderHoweverTheyAreGiven() {
        val q = seen(0.9f, 1.4f, 0.1, 0.1, 0.1)
        for (order in listOf(listOf(2, 0, 3, 1), listOf(3, 2, 1, 0), listOf(1, 3, 0, 2))) assertTrue(Quad.of(order.map { q.corners[it] }).distance(q) < 1e-6f)
    }

    @Test fun trimmingStaysInsideAndSmall() {
        val q = seen(0.9f, 1.4f, 0.2, 0.2, 0.2); val t = q.trimmed()
        assertTrue(t.usable && t.area < q.area && t.area > q.area * 0.98f && t.distance(q) < 0.006f)
    }

    @Test fun crossedOrBentCornersAreNotUsed() {
        val q = Quad.FULL
        assertTrue(q.usable)
        assertFalse(Quad(q.topRight, q.topLeft, q.bottomRight, q.bottomLeft).usable)
        assertFalse(q.with(2, Point(0.2f, 0.2f)).usable)
        assertEquals(Point(1f, 0f), q.with(1, Point(5f, -3f)).topRight)
    }
}
