package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortfolioTest {
    private val unit = Holding.UNITS
    private val nano = 1_000_000_000L
    private fun day(s: String) = CalendarDate.parse(s)
    private val btc = Holding(1, 7, AssetKind.CRYPTO, "BTC", "Bitcoin", 2 * unit, cost = 60_000_00, price = 50_000 * nano, priceBefore = 40_000 * nano)
    private val car = Holding(2, 7, AssetKind.VEHICLE, "", "Car", unit, cost = null, price = 10_000 * nano)
    private val views = listOf(HoldingView(btc, 100_000_00, 100_000_00, 40_000_00, 6_667), HoldingView(car, 10_000_00, 10_000_00, null, null))
    private val market = mapOf((AssetKind.CRYPTO to "BTC") to MarketInfo(AssetKind.CRYPTO, "BTC", 50_000 * nano, "USD", 40_000 * nano, 62_500 * nano, 0, 25_000 * nano))

    @Test fun changesFollowThePrices() {
        assertEquals(SpanChange(20_000_00, 2_500, true), Portfolio.change(views, market, Span.DAY))
        assertEquals(SpanChange(-25_000_00, -2_000, true), Portfolio.change(views, market, Span.WEEK))
        assertNull(Portfolio.change(views, market, Span.MONTH))
        assertEquals(50_000_00, Portfolio.change(views, market, Span.YEAR)!!.amount)
        // Sales count for all time, and what has no cost is said to be missing.
        assertEquals(SpanChange(45_000_00, 7_500, false), Portfolio.change(views, market, Span.ALL, realized = 5_000_00, gainBase = 40_000_00, costBase = 60_000_00))
        assertEquals(30_000 * nano, Portfolio.averagePrice(btc, 2)); assertNull(Portfolio.averagePrice(car, 2))
    }

    @Test fun theCurveKnowsWhatWasBoughtLater() {
        val trades = listOf(AssetTrade(1, 7, AssetKind.CRYPTO, "BTC", "Bitcoin", TradeSide.BUY, unit, 30_000_00, "USD", date = day("2026-12-03")))
        assertEquals(unit, Portfolio.quantityAt(btc, trades, day("2026-12-02"))); assertEquals(2 * unit, Portfolio.quantityAt(btc, trades, day("2026-12-03")))
        val prices = mapOf((AssetKind.CRYPTO to "BTC") to listOf(day("2026-12-01") to 25_000 * nano, day("2026-12-03") to 40_000 * nano))
        val days = (1..4).map { day("2026-12-0$it") }
        // The car has no older price and never makes a jump. The last day is the price of now.
        assertEquals(listOf(35_000_00L, 35_000_00L, 90_000_00L, 110_000_00L), Portfolio.curve(views, trades, prices, days))
        assertNull(Portfolio.curve(views, trades, emptyMap(), days))
    }

    @Test fun aSaleTakesItsPartOfTheCost() {
        assertEquals(10_000_00L to 30_000_00L, Portfolio.sale(btc, unit, 40_000_00)); assertEquals(null to 0L, Portfolio.sale(car, unit, 5))
    }

    @Test fun anAlertIsToldOnceUntilThePriceWasBack() {
        val w = AssetWatch(AssetKind.CRYPTO, "BTC", "Bitcoin", above = 60_000 * nano, below = 30_000 * nano)
        fun at(p: Long, x: AssetWatch) = Portfolio.alerts(listOf(x)) { p * nano to "USD" }
        assertTrue(at(50_000, w).first.isEmpty())
        val (up, told) = at(61_000, w); assertTrue(up.single().above); assertTrue(at(62_000, told.single()).first.isEmpty())
        val calm = at(50_000, told.single()).second.single(); assertEquals("", calm.told); assertTrue(at(60_000, calm).first.single().above)
        assertFalse(at(29_000, calm).first.single().above); assertTrue(Portfolio.alerts(listOf(w)) { null }.first.isEmpty())
    }
}
