package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath

/** [live] kinds have a price that can be looked up. */
enum class AssetKind(val live: Boolean) { CRYPTO(true), GOLD(true), SILVER(true), STOCK(true), PROPERTY(false), VEHICLE(false), OTHER(false) }

/**
 * Something of value inside an account: coins, shares, gold, a car. The account shows what it is worth today.
 * [quantity] is times 10^8. Gold and silver are counted in grams of [karat] out of 24.
 */
data class Holding(
    val id: Long = 0,
    val accountId: Long,
    val kind: AssetKind,
    val symbol: String,
    val name: String,
    val quantity: Long,
    /** What was paid for it, in the currency of the account. Null when nobody knows. */
    val cost: Long? = null,
    /** The part of the account's own entries that went into it. Without this, a purchase would count twice. */
    val booked: Long = 0,
    /** One unit in [priceCurrency] times 10^9. */
    val price: Long = 0,
    val priceCurrency: String = "USD",
    val priceAt: Long = 0,
    /** The price of the day before, to show today's change. */
    val priceBefore: Long = 0,
    val karat: Int = 24,
    /** Where the quantity comes from: empty for typed in, "BTC:address" for a public address, "BINANCE" for an exchange. */
    val source: String = "",
    val checkedAt: Long = 0,
) {
    val linked: Boolean get() = source.isNotEmpty()
    val changeBps: Long? get() = if (priceBefore > 0 && price > 0) MoneyMath.deltaBps(price, priceBefore) else null

    /** Worth today, in the smallest unit of [priceCurrency]. */
    fun value(at: Long = price): Long {
        var unit = 1L
        repeat(17 - Currencies.of(priceCurrency).decimals) { unit *= 10 }
        val pure = MoneyMath.mulDiv(quantity, at, unit)
        return if (kind == AssetKind.GOLD || kind == AssetKind.SILVER) MoneyMath.mulDiv(pure, karat.toLong(), 24) else pure
    }

    companion object {
        const val UNITS = 100_000_000L
        /** A troy ounce, the unit of world prices, in ten-millionths of a gram. */
        const val OUNCE = 311_034_768L
        /** The weight goldsmiths in Iraq quote: one mithqal is five grams. */
        const val MITHQAL_GRAMS = 5L
        fun perGram(ouncePrice: Long): Long = MoneyMath.mulDiv(ouncePrice, 10_000_000L, OUNCE)
    }
}

/** [value] is in the currency of the account, [gain] too. [base] is in the main currency. */
data class HoldingView(val holding: Holding, val value: Long, val base: Long, val gain: Long?, val gainBps: Long?)

/** What the holdings add to an account, in its own currency. */
data class AssetSum(val views: List<HoldingView>, val extra: Long)

object Wealth {
    /** [rate] turns one unit of a currency into another, times 10^9, or null when it is unknown. */
    fun value(holdings: List<Holding>, accounts: List<Account>, base: String, rate: (String, String) -> Long?): Map<Long, AssetSum> {
        val byId = accounts.associateBy { it.id }
        fun convert(amount: Long, from: String, to: String): Long? = if (from == to) amount else rate(from, to)?.let { Fx.convert(amount, Currencies.of(from), Currencies.of(to), it) }
        return holdings.filter { it.accountId in byId }.groupBy { it.accountId }.mapValues { (id, l) ->
            val currency = byId.getValue(id).currency
            var extra = 0L
            val views = l.mapNotNull { h ->
                // Until a price or a rate is known, it counts as what was paid for it.
                val value = (if (h.price > 0) convert(h.value(), h.priceCurrency, currency) else h.cost) ?: h.cost ?: 0L
                extra = MoneyMath.add(extra, MoneyMath.sub(value, h.booked))
                val gain = h.cost?.takeIf { h.price > 0 }?.let { MoneyMath.sub(value, it) }
                HoldingView(h, value, convert(value, currency, base) ?: 0L, gain, gain?.let { g -> MoneyMath.ratioBps(g, h.cost!!) })
            }.sortedByDescending { it.base }
            AssetSum(views, extra)
        }
    }

    /** The groups on the page of accounts, in the order people think of them. */
    enum class Group { MONEY, SAVINGS, INVESTMENTS, PROPERTY, LOANS }

    fun group(a: Account): Group = when {
        a.type.liability -> Group.LOANS
        a.type == AccountType.PROPERTY -> Group.PROPERTY
        a.type == AccountType.INVESTMENT || a.type == AccountType.RETIREMENT || a.type == AccountType.CRYPTO -> Group.INVESTMENTS
        a.savings || a.type == AccountType.SAVINGS -> Group.SAVINGS
        else -> Group.MONEY
    }
}

object AgeOfMoney {
    /**
     * Days between receiving money and spending it, averaged over the last ten expenses. The oldest money is spent first.
     * Null while there is too little to go on.
     */
    fun days(lines: List<Line>, today: CalendarDate, last: Int = 10): Int? {
        val sorted = lines.filter { !it.pending && it.date <= today && it.amount != 0L }.sortedWith(compareBy({ it.date }, { !it.isIncome }))
        val received = ArrayDeque<Pair<CalendarDate, Long>>()
        val ages = ArrayList<Int>()
        for (l in sorted) {
            if (l.income > 0) { received.addLast(l.date to l.income); continue }
            var left = l.spend
            var oldest: Int? = null
            while (left > 0 && received.isNotEmpty()) {
                val (day, amount) = received.removeFirst()
                oldest = maxOf(oldest ?: 0, day.daysUntil(l.date))
                if (amount > left) received.addFirst(day to amount - left)
                left -= amount
            }
            // Money spent beyond what was recorded as income says nothing about age.
            oldest?.let(ages::add)
        }
        return if (ages.size < 3) null else ages.takeLast(last).let { it.sum() / it.size }
    }
}
