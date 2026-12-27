package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.CashFlowMonth
import app.mizan.core.math.Forecast
import app.mizan.core.math.ForecastMath
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.ScheduledAmount
import app.mizan.core.math.TimeRanges

/** Money ahead: every bill and salary on its day, plus the usual daily spending. */
data class Outlook(val forecast: Forecast, val months: List<CashFlowMonth>, val daily: Long, val scheduled: List<ScheduledAmount>, val assumedIncome: Long)

object OutlookPlanner {
    const val USUAL_INCOME = "Usual income"

    /**
     * [everyday] is what is spent on an average day beside the bills; null works it out. When no salary is planned, the average
     * income is assumed on the first day of every budget period, because a forecast without any income would only ever fall.
     */
    fun plan(c: FinanceContext, days: Int, extraMonthly: Long = 0, everyday: Long? = null, withIncome: Boolean = true): Outlook {
        val end = c.today.plusDays(days)
        val planned = ScheduleBuilder.upcoming(c.recurring, Period(c.today.plusDays(1), end), c.toBase)
        val salary = c.recurring.any { it.active && it.type == TxType.INCOME }
        val usual = if (salary || !withIncome) 0L else c.analytics.averageIncome(c.today)
        val pays = if (usual <= 0) emptyList() else generateSequence(c.cycle.next(c.period)) { c.cycle.next(it) }.takeWhile { it.start <= end }.map { p ->
            ScheduledAmount(p.start, if (p.days in 28..31) usual else MoneyMath.mulDiv(usual, p.days * 12L, 365), USUAL_INCOME)
        }.toList()
        val saving = if (extraMonthly == 0L) emptyList() else generateSequence(c.today.plusMonths(1)) { it.plusMonths(1) }.takeWhile { it <= end }.map { ScheduledAmount(it, extraMonthly, "") }.toList()
        val all = (planned + pays + saving).sortedBy { it.date }
        val daily = everyday ?: usualDay(c)
        val f = ForecastMath.project(c.liquid, c.today, days, all, daily)
        return Outlook(f, months(c, f, all, daily, end), daily, planned + pays, usual)
    }

    fun usualDay(c: FinanceContext): Long {
        val bills = c.recurring.filter { it.active && it.type == TxType.EXPENSE }.sumOf { c.toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) }
        return MoneyMath.mulDiv(maxOf(0L, c.analytics.averageSpend(c.today) - bills), 12, 365)
    }

    private fun months(c: FinanceContext, f: Forecast, all: List<ScheduledAmount>, daily: Long, end: CalendarDate): List<CashFlowMonth> {
        val out = ArrayList<CashFlowMonth>()
        var start = c.today.plusDays(1)
        while (start <= end) {
            val m = TimeRanges.monthOf(start)
            val p = Period(start, minOf(m.end, end))
            val inside = all.filter { it.date in p }
            val income = inside.filter { it.amount > 0 }.sumOf { it.amount }
            val spend = -inside.filter { it.amount < 0 }.sumOf { it.amount } + daily * p.days
            out += CashFlowMonth(p, income, spend, f.points[c.today.daysUntil(p.end)].balance, planned = true)
            start = m.end.plusDays(1)
        }
        return out
    }

    /** The finished months and the current one, oldest first. */
    fun past(c: FinanceContext, count: Int): List<CashFlowMonth> = c.analytics.months(c.today, count).dropWhile { it.income == 0L && it.spend == 0L }.map { CashFlowMonth(it.month, it.income, it.spend) }
}
