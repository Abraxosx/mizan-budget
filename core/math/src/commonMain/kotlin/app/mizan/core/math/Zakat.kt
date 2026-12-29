package app.mizan.core.math

/** The Islamic calendar by its arithmetic rule. The sighted month can begin a day earlier or later. */
data class HijriDate(val year: Int, val month: Int, val day: Int) {
    fun toCalendar(): CalendarDate = CalendarDate(0L + EPOCH + (year - 1) * 354 + (3 + 11 * year) / 30 + monthDays(month) + day - 1)
    /** The same day of the next Islamic year. The 30th falls back when that month is shorter. */
    fun nextYear(): HijriDate = copy(year = year + 1).let { if (it.day == 30 && from(it.toCalendar()).month != month) it.copy(day = 29) else it }

    companion object {
        /** 1 Muharram 1 counted from 1 January 1970. */
        private const val EPOCH = -492_148
        private fun monthDays(m: Int) = 29 * (m - 1) + m / 2
        fun from(d: CalendarDate): HijriDate {
            val days = (d.epochDay - EPOCH).toInt()
            val year = (30 * days + 10_646) / 10_631
            val start = (year - 1) * 354 + (3 + 11 * year) / 30
            val inside = days - start
            val month = minOf(12, (0..11).last { monthDays(it + 1) <= inside } + 1)
            return HijriDate(year, month, inside - monthDays(month) + 1)
        }
    }
}

enum class NisabBasis { SILVER, GOLD }

/** What zakat is worked out from, all in the main currency. [owed] is what has to be paid back soon. */
data class ZakatInput(val cash: Long, val savings: Long, val metals: Long, val trade: Long = 0, val lent: Long = 0, val owed: Long = 0)
data class ZakatResult(val base: Long, val nisab: Long?, val due: Long) { val reached: Boolean get() = nisab != null && base >= nisab }

object ZakatMath {
    /** 85 grams of pure gold or 595 grams of pure silver. */
    private const val GOLD_GRAMS = 85L
    private const val SILVER_GRAMS = 595L
    /** A fortieth for an Islamic year. A solar year is eleven days longer, so its part is a little larger. */
    const val LUNAR = 25_000L
    const val SOLAR = 25_775L
    private const val WHOLE = 1_000_000L

    fun nisab(basis: NisabBasis, goldGram: Long?, silverGram: Long?): Long? = when (basis) {
        NisabBasis.GOLD -> goldGram?.takeIf { it > 0 }?.let { MoneyMath.mulDiv(it, GOLD_GRAMS, 1) }
        NisabBasis.SILVER -> silverGram?.takeIf { it > 0 }?.let { MoneyMath.mulDiv(it, SILVER_GRAMS, 1) }
    }

    fun work(x: ZakatInput, nisab: Long?, solar: Boolean): ZakatResult {
        val base = maxOf(0L, MoneyMath.sum(listOf(x.cash, x.savings, x.metals, x.trade, x.lent)) - maxOf(0L, x.owed))
        return ZakatResult(base, nisab, if (nisab == null || base < nisab) 0L else MoneyMath.mulDiv(base, if (solar) SOLAR else LUNAR, WHOLE))
    }
}

object RoundUp {
    /** What is missing to the next full [step]. A round amount adds nothing. */
    fun of(amount: Long, step: Long): Long = if (step <= 0 || amount <= 0) 0L else (step - amount % step) % step
}

/** Gold and silver as the bazaar counts them: by karat, and by the mithqal of 5 grams. */
object Metals {
    const val MITHQAL = 5_000L
    val KARATS = listOf(24, 22, 21, 18)
    /** [gram] is one gram of the pure metal in dollars and [rate] one dollar in the main currency, both times 10^9. The weight is in milligrams. */
    fun price(gram: Long, rate: Long, decimals: Int, karat: Int = 24, milligrams: Long = 1_000): Long {
        if (gram <= 0 || rate <= 0) return 0
        var unit = 1L; repeat(decimals) { unit *= 10 }
        val pure = MoneyMath.mulDiv(gram, rate, 1_000_000_000L)
        return MoneyMath.mulDiv(MoneyMath.mulDiv(MoneyMath.mulDiv(pure, karat.toLong(), 24), milligrams, 1_000), unit, 1_000_000_000L)
    }
}
