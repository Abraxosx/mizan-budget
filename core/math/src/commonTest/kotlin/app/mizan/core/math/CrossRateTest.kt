package app.mizan.core.math

import kotlin.test.Test
import kotlin.test.assertEquals

class CrossRateTest {
    private val usd = Currencies.of("USD"); private val iqd = Currencies.of("IQD")
    @Test fun bothDirectionsAreExact() {
        val r = CrossRate(usd, iqd, 1_500 * Fx.SCALE); val dinar = pow10(iqd.decimals)
        assertEquals(150_000 * dinar, r.convert(100_00, iqd)); assertEquals(100_00L, r.convert(150_000 * dinar, usd))
        // Thirty million dinars are twenty thousand dollars and not a cent more.
        assertEquals(20_000_00L, r.convert(30_000_000 * dinar, usd)); assertEquals(0L, r.convert(0, usd))
    }
    @Test fun theRateIsSaidTheWayPeopleSayIt() {
        assertEquals(CrossRate(usd, iqd, 1_500 * Fx.SCALE), CrossRate.of(usd, iqd, 1_500 * Fx.SCALE))
        assertEquals(CrossRate(usd, iqd, 1_500 * Fx.SCALE), CrossRate.of(iqd, usd, Fx.inverse(1_500 * Fx.SCALE)))
    }
}
