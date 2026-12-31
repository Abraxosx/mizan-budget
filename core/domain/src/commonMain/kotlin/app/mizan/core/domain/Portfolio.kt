package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath

/** What happened to a holding. IN and OUT are transfers from and to a wallet elsewhere, STAKE is a reward that was earned. */
enum class TradeSide(val adds: Boolean) { BUY(true), SELL(false), IN(true), OUT(false), STAKE(true) }

/** One line of the log. [amount] is in [currency]; [realized] is what a sale earned or lost against its share of the cost. */
data class AssetTrade(
    val id: Long = 0, val accountId: Long, val kind: AssetKind, val symbol: String, val name: String, val side: TradeSide, val quantity: Long, val amount: Long, val currency: String, val realized: Long? = null,
    val date: CalendarDate, val note: String = "", val transactionId: Long? = null, val createdAt: Long = 0,
) { val signed: Long get() = if (side.adds) quantity else -quantity }

/** What the price lists know about one thing. Every price is one unit in [currency] times 10^9, and zero where nobody knows it. */
data class MarketInfo(val kind: AssetKind, val symbol: String, val price: Long, val currency: String, val day: Long = 0, val week: Long = 0, val month: Long = 0, val year: Long = 0, val high: Long = 0, val cap: Long = 0, val rank: Int = 0, val at: Long = 0) {
    fun before(span: Span): Long = when (span) { Span.DAY -> day; Span.WEEK -> week; Span.MONTH -> month; Span.YEAR -> year; Span.ALL -> 0 }
    fun changeBps(span: Span): Long? = before(span).takeIf { it > 0 && price > 0 }?.let { MoneyMath.deltaBps(price, it) }
}

data class AssetWatch(val kind: AssetKind, val symbol: String, val name: String, val above: Long? = null, val below: Long? = null, val told: String = "")

enum class Span(val days: Int, val title: String) { DAY(1, "24 hours"), WEEK(7, "7 days"), MONTH(30, "30 days"), YEAR(365, "1 year"), ALL(0, "All time") }

/** [amount] in the main currency. [whole] is false when some of the holdings have no price from that long ago. */
data class SpanChange(val amount: Long, val bps: Long?, val whole: Boolean)

data class PriceAlert(val watch: AssetWatch, val price: Long, val currency: String, val above: Boolean)

object Portfolio {
    /** What one unit cost on average, times 10^9, in the currency of the account. */
    fun averagePrice(h: Holding, decimals: Int): Long? {
        val cost = h.cost?.takeIf { it > 0 && h.quantity > 0 } ?: return null
        var unit = 1L
        repeat(17 - decimals) { unit *= 10 }
        return runCatching { MoneyMath.mulDiv(cost, unit, h.quantity) }.getOrNull()
    }

    /** What the things that are held now gained over [span], by their prices. All time is against what was paid, with the sales. */
    fun change(views: List<HoldingView>, market: Map<Pair<AssetKind, String>, MarketInfo>, span: Span, realized: Long = 0, gainBase: Long? = null, costBase: Long = 0): SpanChange? {
        if (span == Span.ALL) return if (gainBase == null && realized == 0L) null else MoneyMath.add(gainBase ?: 0, realized).let { SpanChange(it, if (costBase > 0) MoneyMath.ratioBps(it, costBase) else null, views.all { v -> v.gain != null }) }
        var now = 0L; var then = 0L; var all = true
        for (v in views) {
            val h = v.holding
            if (!h.kind.live || v.base == 0L) continue
            val m = market[h.kind to h.symbol]
            val price = m?.price?.takeIf { it > 0 } ?: h.price
            val old = m?.before(span)?.takeIf { it > 0 } ?: if (span == Span.DAY) h.priceBefore else 0
            if (old <= 0 || price <= 0) { all = false; continue }
            now = MoneyMath.add(now, v.base); then = MoneyMath.add(then, MoneyMath.mulDiv(v.base, old, price))
        }
        return if (then == 0L) null else SpanChange(MoneyMath.sub(now, then), MoneyMath.deltaBps(now, then), all)
    }

    /** How much of it was there at the end of [day], worked backwards from today through the log. */
    fun quantityAt(h: Holding, trades: List<AssetTrade>, day: CalendarDate): Long =
        trades.filter { it.accountId == h.accountId && it.kind == h.kind && it.symbol == h.symbol && it.date > day }.fold(h.quantity) { q, t -> MoneyMath.sub(q, t.signed) }.coerceAtLeast(0)

    /**
     * What everything was worth on each day of [days], oldest first, at today's exchange rates. [prices] are the known prices of a
     * thing by day; a day without one takes the last before it. Something without any price from then counts as it is worth now, so
     * that it never looks like a jump. Null when there is not one known price in the whole time.
     */
    fun curve(views: List<HoldingView>, trades: List<AssetTrade>, prices: Map<Pair<AssetKind, String>, List<Pair<CalendarDate, Long>>>, days: List<CalendarDate>): List<Long>? {
        if (days.isEmpty() || views.none { v -> prices[v.holding.kind to v.holding.symbol].orEmpty().count { it.first >= days.first() } > 1 }) return null
        val out = LongArray(days.size)
        for (v in views) {
            val h = v.holding
            val known = prices[h.kind to h.symbol].orEmpty()
            val current = h.price.takeIf { it > 0 }
            var at = 0; var last = known.firstOrNull()?.second
            val log = trades.filter { it.accountId == h.accountId && it.kind == h.kind && it.symbol == h.symbol }
            days.forEachIndexed { i, d ->
                while (at < known.size && known[at].first <= d) last = known[at++].second
                val worth = if (current == null || last == null || i == days.lastIndex) v.base else MoneyMath.mulDiv(v.base, last!!, current)
                val there = if (log.isEmpty() || h.quantity == 0L) worth else MoneyMath.mulDiv(worth, quantityAt(h, log, d), h.quantity)
                out[i] = MoneyMath.add(out[i], there)
            }
        }
        return out.toList()
    }

    /** What a sale of [quantity] for [amount] earned, and the cost that goes with it. */
    fun sale(h: Holding, quantity: Long, amount: Long): Pair<Long?, Long> {
        val part = h.cost?.takeIf { h.quantity > 0 }?.let { MoneyMath.mulDiv(it, quantity, h.quantity) } ?: return null to 0L
        return MoneyMath.sub(amount, part) to part
    }

    /** Which prices were crossed. Each side is told once, until the price has been back on the other side. */
    fun alerts(l: List<AssetWatch>, price: (AssetWatch) -> Pair<Long, String>?): Pair<List<PriceAlert>, List<AssetWatch>> {
        val out = ArrayList<PriceAlert>(); val changed = ArrayList<AssetWatch>()
        for (w in l) {
            val (p, currency) = price(w) ?: continue
            val side = if (w.above != null && p >= w.above) "above" else if (w.below != null && p <= w.below) "below" else ""
            if (side == w.told) continue
            if (side.isNotEmpty()) out += PriceAlert(w, p, currency, side == "above")
            changed += w.copy(told = side)
        }
        return out to changed
    }
}
