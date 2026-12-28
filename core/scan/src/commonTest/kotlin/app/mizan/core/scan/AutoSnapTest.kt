package app.mizan.core.scan

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoSnapTest {
    private fun paper(x: Float = 0f) = Paper(Quad(Point(0.2f + x, 0.1f), Point(0.7f + x, 0.1f), Point(0.7f + x, 0.8f), Point(0.2f + x, 0.8f)), 0.9f)
    private fun AutoSnap.watch(from: Long, to: Long, auto: Boolean = true, p: (Long) -> Paper?): List<Long> = (from until to step 80).filter { see(p(it), it, auto).snap }

    @Test fun takesOnePictureOnceThePaperIsStill() {
        val s = AutoSnap()
        val shots = s.watch(0, 5_000) { paper(if (it % 160 == 0L) 0.004f else 0f) }
        assertEquals(1, shots.size); assertTrue(shots[0] in 850..1_200)
    }

    @Test fun waitsWhileThePaperMoves() = assertTrue(AutoSnap().watch(0, 4_000) { paper((it / 80 % 6) * 0.05f) }.isEmpty())

    @Test fun theNextPageIsTakenAfterTheFirstIsGone() {
        val s = AutoSnap()
        assertEquals(1, s.watch(0, 2_000) { paper() }.size)
        assertTrue(s.watch(2_000, 3_200) { null }.isEmpty())
        assertEquals(1, s.watch(3_200, 6_000) { paper() }.size)
        assertEquals(1, s.watch(6_000, 9_000) { paper(0.2f) }.size)
    }

    @Test fun byHandItOnlyShowsTheOutline() {
        val s = AutoSnap()
        assertTrue(s.watch(0, 4_000, auto = false) { paper() }.isEmpty())
        assertNotNull(s.see(paper(), 4_000, false).quad)
        assertFalse(s.see(null, 4_100, false).snap)
        assertNotNull(s.see(null, 4_200, false).quad)
        assertNull(s.see(null, 5_000, false).quad)
    }

    @Test fun aSpeckIsNoPaper() = assertNull(AutoSnap().see(Paper(Quad(Point(0.1f, 0.1f), Point(0.2f, 0.1f), Point(0.2f, 0.2f), Point(0.1f, 0.2f)), 1f), 0, true).quad)
}
