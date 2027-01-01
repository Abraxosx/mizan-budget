package app.mizan.core.math

/**
 * A price in one currency, paid in another. The rate is kept the way people say it, "1 USD = 1,500 IQD": units of [quote] for one
 * [unit]. Both directions are worked out from that one figure, so 150,000 dinars for 100 dollars are exactly that and not a dinar off.
 */
data class CrossRate(val unit: Currency, val quote: Currency, val nanos: Long) {
    init { require(nanos > 0) { "rate must be positive" } }

    fun convert(minor: Long, to: Currency): Long = when (to.code) {
        quote.code -> Fx.convert(minor, unit, quote, nanos)
        unit.code -> {
            val shift = unit.decimals - quote.decimals
            if (shift >= 0) MoneyMath.mulDiv(minor, MoneyMath.mulDiv(Fx.SCALE, pow10(shift), 1), nanos) else MoneyMath.mulDiv(minor, Fx.SCALE, MoneyMath.mulDiv(nanos, pow10(-shift), 1))
        }
        else -> throw IllegalArgumentException("a rate between ${unit.code} and ${quote.code}")
    }

    companion object {
        /** From what one [from] is in [to]. The side that is worth more is the one counted as one. */
        fun of(from: Currency, to: Currency, rate: Long): CrossRate = if (rate >= Fx.SCALE) CrossRate(from, to, rate) else CrossRate(to, from, readable(Fx.inverse(rate)))

        /** 1/1500 has no end, and turned round again it is 1499.99925. Nobody meant that. */
        private fun readable(nanos: Long): Long {
            val step = when { nanos >= 100 * Fx.SCALE -> Fx.SCALE / 100; nanos >= Fx.SCALE -> Fx.SCALE / 10_000; else -> 1L }
            return maxOf(1L, MoneyMath.mulDiv(nanos, 1, step) * step)
        }
    }
}
