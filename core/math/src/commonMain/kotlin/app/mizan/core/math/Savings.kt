package app.mizan.core.math

/** One month of saving. [saved] may be negative when money was taken out again. */
data class SavingsMonth(val start: CalendarDate, val income: Long, val saved: Long) {
    val rateBps: Long? get() = if (income > 0) MoneyMath.ratioBps(saved, income) else null
}

data class SavingsChange(val amount: Long, val bps: Long?)

/** [paidIn] is what is put aside, [growth] what a yearly rate would add. [balances] holds the start and every month after it. */
data class SavingsProjection(val start: Long, val paidIn: Long, val growth: Long, val balances: List<Long>) {
    /** Saved over the horizon, without what was there before. */
    val saved: Long get() = MoneyMath.add(paidIn, growth)
    val total: Long get() = balances.last()
}

object SavingsMath {
    const val MAX_MONTHS = 600
    const val MAX_RATE_BPS = 10_000L

    /** Average of the last [window] finished months. Months before the first record are not counted as zero. */
    fun averageMonthly(finished: List<SavingsMonth>, window: Int): Long = finished.dropWhile { it.income == 0L && it.saved == 0L }.takeLast(window).let { l ->
        if (l.isEmpty()) 0 else MoneyMath.mulDiv(MoneyMath.sum(l.map { it.saved }), 1, l.size.toLong())
    }

    /** The worst and the best of the last [window] finished months, or null while there are fewer than two to compare. */
    fun range(finished: List<SavingsMonth>, window: Int): Pair<Long, Long>? = finished.dropWhile { it.income == 0L && it.saved == 0L }.takeLast(window).map { it.saved }.let { l ->
        if (l.size < 2) null else l.min() to l.max()
    }

    /** The shares of an income people choose from when they put money aside. */
    val SHARES = listOf(500L, 1_000L, 1_500L, 2_000L, 3_000L)

    /** What a share of the income comes to, never below zero and rounded to [step] so that nobody saves 187,499 dinars. */
    fun part(income: Long, shareBps: Long, step: Long = 1): Long = MoneyMath.percentOf(maxOf(0L, income), shareBps).let { v -> if (step > 1 && v >= step) (v + step / 2) / step * step else v }

    /** The savings rate over several finished months together, so that a month without income does not count as nothing saved. */
    fun averageRate(finished: List<SavingsMonth>, window: Int): Long? = finished.dropWhile { it.income == 0L && it.saved == 0L }.takeLast(window).let { l ->
        val income = MoneyMath.sum(l.map { it.income })
        if (income > 0) MoneyMath.ratioBps(MoneyMath.sum(l.map { it.saved }), income) else null
    }

    fun change(current: SavingsMonth, previous: SavingsMonth?): SavingsChange? =
        previous?.let { SavingsChange(MoneyMath.sub(current.saved, it.saved), MoneyMath.deltaBps(current.saved, it.saved)) }

    /**
     * Adds [monthly] at the end of every month. A yearly rate is credited monthly as one twelfth of it.
     * This is plain arithmetic, not a promise: a rate of 0 is simple cash.
     */
    fun project(start: Long, monthly: Long, months: Int, yearlyBps: Long = 0): SavingsProjection {
        require(months in 0..MAX_MONTHS) { "horizon out of range" }
        require(yearlyBps in 0..MAX_RATE_BPS) { "rate out of range" }
        val balances = ArrayList<Long>(months + 1)
        var balance = start
        var growth = 0L
        balances += balance
        repeat(months) {
            val gain = if (balance > 0 && yearlyBps > 0) MoneyMath.mulDiv(balance, yearlyBps, 12 * MoneyMath.BPS) else 0
            growth = MoneyMath.add(growth, gain)
            balance = MoneyMath.add(MoneyMath.add(balance, gain), monthly)
            balances += balance
        }
        return SavingsProjection(start, MoneyMath.mulDiv(monthly, months.toLong(), 1), growth, balances)
    }
}
