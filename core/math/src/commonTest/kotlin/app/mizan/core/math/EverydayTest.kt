package app.mizan.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EverydayTest {
    @Test fun smallFiguresMeanThousandsOnlyWhereTheyDo() {
        assertEquals(25_000L, SmallNotes.thousands(25, "IQD"))
        assertEquals(999_000L, SmallNotes.thousands(999, "IQD"))
        for (v in listOf(250L, 500L, 750L, 1_000L, 25_000L, 0L, -5L)) assertNull(SmallNotes.thousands(v, "IQD"), "$v")
        assertNull(SmallNotes.thousands(25_00, "USD"))
    }

    @Test fun generatorBills() {
        assertEquals(60_000L, GeneratorBill.total(5_000, 12_000))
        assertEquals(30_000L, GeneratorBill.total(2_500, 12_000))
    }

    @Test fun versions() {
        assertTrue(Versions.isNewer("v1.10.0", "1.9.3"))
        assertTrue(Versions.isNewer("1.1", "1.0.9"))
        for ((a, b) in listOf("1.0.0" to "1.0.0", "1.0" to "1.0.0", "0.9" to "1.0.0", "nightly" to "1.0.0", "" to "1.0.0", "v1.0.0-beta" to "1.0.0")) assertFalse(Versions.isNewer(a, b), "$a $b")
    }

    @Test fun savingsRangeNeedsTwoMonths() {
        fun m(saved: Long, income: Long = 100) = SavingsMonth(CalendarDate.of(2026, 1, 1), income, saved)
        assertNull(SavingsMath.range(listOf(m(0, 0), m(50)), 3))
        assertEquals(-10L to 50L, SavingsMath.range(listOf(m(900), m(50), m(-10), m(20)), 3))
    }

    @Test fun dividingByFiftyThirtyTwentyLeavesNothingOver() {
        fun p(id: Long, b: Bucket, w: Long = 0) = DivideMoney.Part(id, b, w)
        val parts = listOf(p(1, Bucket.NEEDS, 400), p(2, Bucket.NEEDS, 200), p(3, Bucket.NEEDS, 100), p(4, Bucket.WANTS), p(5, Bucket.WANTS), p(6, Bucket.SAVINGS))
        for (total in listOf(1_500_000L, 1_234_567L, 999L, 1L, 200_000L)) assertEquals(total, DivideMoney.fiftyThirtyTwenty(total, parts).values.sum(), "$total")
        val m = DivideMoney.fiftyThirtyTwenty(1_500_000, parts)
        assertEquals(listOf(429_000L, 214_000L, 107_000L, 225_000L, 225_000L, 300_000L), (1L..6L).map { m.getValue(it) })
        // No category for wants: their share is still there to be given out.
        assertEquals(1_050_000L, DivideMoney.fiftyThirtyTwenty(1_500_000, parts.filter { it.bucket != Bucket.WANTS }).values.sum())
        assertTrue(DivideMoney.fiftyThirtyTwenty(0, parts).isEmpty())
    }

    @Test fun aPartInsideAnotherIsNotGivenOutTwice() {
        val parent = mapOf(2L to 1L, 3L to 1L, 5L to 4L)
        assertEquals(150L, DivideMoney.assigned(mapOf(1L to 100, 2L to 60, 3L to 0, 5L to 50), parent::get))
        assertEquals(110L, DivideMoney.assigned(mapOf(1L to 0, 2L to 60, 5L to 50), parent::get))
    }
}
