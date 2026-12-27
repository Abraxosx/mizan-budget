package app.mizan.core.math

/** A straight line through monthly figures. [next] is what the line says about the month after the last one. */
data class Trend(val average: Long, val slope: Long, val next: Long) {
    /** Change a month compared with the average, in basis points. */
    val slopeBps: Long? get() = MoneyMath.ratioBps(slope, average)
}

object TrendMath {
    /** Least squares in whole numbers. Null with fewer than three months, because two points always make a perfect line. */
    fun of(values: List<Long>): Trend? {
        val n = values.size
        if (n < 3) return null
        val average = StatsMath.mean(values)
        // Positions are doubled and centred, so they stay whole: -3 -1 1 3 for four months.
        var top = 0L
        var bottom = 0L
        values.forEachIndexed { i, v -> val x = 2L * i - (n - 1); top = MoneyMath.add(top, MoneyMath.mulDiv(v - average, x, 1)); bottom += x * x }
        // Half a step of x is one month, hence the 2.
        val slope = MoneyMath.mulDiv(top, 2, bottom)
        return Trend(average, slope, MoneyMath.add(average, MoneyMath.mulDiv(slope, n + 1L, 2)))
    }
}

/** One month of a loan with equal payments. */
data class LoanPlan(val payment: Long, val months: Int, val totalInterest: Long, val balances: List<Long>) { val totalPaid: Long get() = MoneyMath.add(balances.first(), totalInterest) }

object LoanMath {
    const val MAX_MONTHS = 600

    /** Pays [payment] a month until nothing is left. Null when the payment does not even cover the interest. */
    fun payOff(amount: Long, aprBps: Long, payment: Long): LoanPlan? {
        require(amount > 0 && payment > 0 && aprBps >= 0) { "amounts must be positive" }
        val balances = arrayListOf(amount)
        var interest = 0L
        while (balances.last() > 0) {
            val due = DebtMath.monthlyInterest(balances.last(), aprBps)
            if (payment <= due || balances.size > MAX_MONTHS) return null
            interest = MoneyMath.add(interest, due)
            balances += maxOf(0L, balances.last() + due - payment)
        }
        return LoanPlan(payment, balances.size - 1, interest, balances)
    }

    /** The smallest payment that clears the loan in [months]. Found by halving, so no fractions are needed. */
    fun payment(amount: Long, aprBps: Long, months: Int): LoanPlan? {
        require(months in 1..MAX_MONTHS) { "months out of range" }
        var low = 1L
        var high = MoneyMath.add(amount, DebtMath.monthlyInterest(amount, aprBps))
        while (low < high) {
            val mid = low + (high - low) / 2
            val p = payOff(amount, aprBps, mid)
            if (p != null && p.months <= months) high = mid else low = mid + 1
        }
        return payOff(amount, aprBps, low)
    }
}

/** What comes in and goes out in one month, in the past or ahead. */
data class CashFlowMonth(val month: Period, val income: Long, val spend: Long, val balance: Long? = null, val planned: Boolean = false) { val net: Long get() = MoneyMath.sub(income, spend) }
