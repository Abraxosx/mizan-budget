package app.mizan.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutlookMathTest {
    @Test fun aStraightLineIsFound() {
        assertEquals(Trend(250, 100, 500), TrendMath.of(listOf(100, 200, 300, 400)))
        assertEquals(Trend(200, -100, 0), TrendMath.of(listOf(300, 200, 100)))
        assertEquals(0, TrendMath.of(listOf(50, 50, 50))!!.slope)
        assertNull(TrendMath.of(listOf(1, 2)))
    }

    @Test fun aLoanIsPaidOffExactly() {
        val p = LoanMath.payment(1_000_000, 1_200, 12)!!
        assertEquals(12, p.months)
        assertEquals(88_849, p.payment) // the annuity formula says 88,848.79
        assertEquals(0, p.balances.last())
        assertNull(LoanMath.payOff(1_000_000, 1_200, 10_000))
        assertEquals(100_000, LoanMath.payment(1_200_000, 0, 12)!!.payment)
        assertTrue(LoanMath.payment(50, 0, 600)!!.months <= 600)
    }
}
