package app.mizan.core.math

import kotlin.test.*

class ZakatTest {
    @Test fun theIslamicCalendar() {
        // Known days of the arithmetic calendar.
        assertEquals(CalendarDate.of(622, 7, 19), HijriDate(1, 1, 1).toCalendar())
        for (i in -200_000..40_000 step 37) { val d = CalendarDate(i.toLong()); assertEquals(d, HijriDate.from(d).toCalendar(), "$d") }
        val y = HijriDate(1448, 9, 1); assertTrue(y.toCalendar().daysUntil(y.nextYear().toCalendar()) in 354..355)
    }
    @Test fun aFortiethAboveTheNisab() {
        val gold = ZakatMath.nisab(NisabBasis.GOLD, 200_000, null)!!; assertEquals(17_000_000L, gold)
        assertNull(ZakatMath.nisab(NisabBasis.SILVER, 1, null))
        assertEquals(500_000L, ZakatMath.work(ZakatInput(12_000_000, 9_000_000, 0, owed = 1_000_000), gold, false).due)
        assertEquals(0L, ZakatMath.work(ZakatInput(16_999_999, 0, 0), gold, false).due); assertEquals(425_000L, ZakatMath.work(ZakatInput(17_000_000, 0, 0), gold, false).due)
        assertEquals(515_500L, ZakatMath.work(ZakatInput(20_000_000, 0, 0), gold, true).due)
        assertFalse(ZakatMath.work(ZakatInput(5, 0, 0), null, false).reached)
    }
    @Test fun roundingUp() { assertEquals(750L, RoundUp.of(4_250, 1_000)); assertEquals(0L, RoundUp.of(5_000, 1_000)); assertEquals(0L, RoundUp.of(5, 0)); assertEquals(1_750L, RoundUp.of(23_250, 5_000)) }

    @Test fun metalsArePricedByKaratAndMithqal() {
        // 130 dollars a gram at 1,530 dinars a dollar.
        assertEquals(198_900L, Metals.price(130_000_000_000, 1_530_000_000_000, 0)); assertEquals(174_038L, Metals.price(130_000_000_000, 1_530_000_000_000, 0, 21))
        assertEquals(870_188L, Metals.price(130_000_000_000, 1_530_000_000_000, 0, 21, Metals.MITHQAL)); assertEquals(9_750L, Metals.price(130_000_000_000, 1_000_000_000, 2, 18)); assertEquals(0L, Metals.price(0, 1, 0))
    }
}
