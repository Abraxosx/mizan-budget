package app.mizan.core.math

enum class RolloverMode { NONE, UNUSED_ONLY, FULL }
enum class BudgetLevel { OK, WARNING, OVER }

data class BudgetStatus(
    val limit: Long,
    val carriedIn: Long,
    val available: Long,
    val spent: Long,
    val remaining: Long,
    val usedBps: Long,
    /** Where the "today" marker sits on the bar. */
    val paceBps: Long,
    val projectedSpend: Long,
    val level: BudgetLevel,
)

object BudgetMath {
    const val WARNING_BPS = 7_500L

    /** What moves into the next period. [FULL][RolloverMode.FULL] also carries overspending. */
    fun carryOut(available: Long, spent: Long, mode: RolloverMode): Long {
        val left = MoneyMath.sub(available, spent)
        return when (mode) {
            RolloverMode.NONE -> 0L
            RolloverMode.UNUSED_ONLY -> maxOf(0L, left)
            RolloverMode.FULL -> left
        }
    }

    /** Carry into the period after the last entry of [history] (limit to spent, oldest first). */
    fun carryThrough(history: List<Pair<Long, Long>>, mode: RolloverMode): Long =
        history.fold(0L) { carry, (limit, spent) -> carryOut(MoneyMath.add(limit, carry), spent, mode) }

    fun status(limit: Long, carriedIn: Long, spent: Long, period: Period, today: CalendarDate): BudgetStatus {
        val available = MoneyMath.add(limit, carriedIn)
        val elapsed = when {
            today < period.start -> 0
            today > period.end -> period.days
            else -> period.dayIndex(today)
        }
        val used = when {
            available > 0 -> MoneyMath.mulDiv(spent, MoneyMath.BPS, available)
            spent > 0 -> MoneyMath.BPS + 1
            else -> 0L
        }
        val projected = if (elapsed == 0) spent else MoneyMath.mulDiv(spent, period.days.toLong(), elapsed.toLong())
        return BudgetStatus(
            limit = limit,
            carriedIn = carriedIn,
            available = available,
            spent = spent,
            remaining = MoneyMath.sub(available, spent),
            usedBps = used,
            paceBps = MoneyMath.mulDiv(elapsed.toLong(), MoneyMath.BPS, period.days.toLong()),
            projectedSpend = projected,
            level = when {
                spent > available -> BudgetLevel.OVER
                used >= WARNING_BPS -> BudgetLevel.WARNING
                else -> BudgetLevel.OK
            },
        )
    }

    /** Most urgent first: overspent, then the ones furthest ahead of pace. */
    fun urgency(s: BudgetStatus): Long = when (s.level) {
        BudgetLevel.OVER -> 1_000_000L + s.usedBps
        BudgetLevel.WARNING -> 500_000L + s.usedBps - s.paceBps
        BudgetLevel.OK -> s.usedBps - s.paceBps
    }
}

/**
 * [atHand] is the money that is really there now: the balances of the everyday accounts, however it came in. Everything
 * else that lowers the figure is a promise that still has to be kept before the next salary. [income], [goalContributions],
 * [sinkingFunds] and [spent] describe the whole period and are there to be shown and compared.
 */
data class SafeToSpendInput(
    val atHand: Long,
    /** Bills and waiting payments before the next salary. */
    val upcomingBills: Long,
    /** What is still to be put into savings in this period. */
    val savingsToGo: Long = 0,
    /** What is still to be set aside for coming bills in this period. */
    val fundsToGo: Long = 0,
    /** Money that lies in these accounts but was promised to goals. */
    val promised: Long = 0,
    val income: Long = 0,
    val goalContributions: Long = 0,
    val sinkingFunds: Long = 0,
    val spent: Long = 0,
    val spentToday: Long = 0,
)

data class SafeToSpend(
    val input: SafeToSpendInput,
    val total: Long,
    /** Days the money is spread over: today, the payday and every day between them. Never less than one. */
    val daysRemaining: Int,
    /** What each day until the salary may cost. Nothing when the total is used up. */
    val dailyAllowance: Long,
    /** The day the next salary is expected. */
    val nextSalary: CalendarDate,
)

object SafeToSpendMath {
    /**
     * `safe to spend / days`, where the days count today and the payday: with the salary tomorrow it is halves, because the
     * salary may come in the evening. Rounded down: rounding up would promise money that is not there.
     */
    fun compute(i: SafeToSpendInput, nextSalary: CalendarDate, today: CalendarDate): SafeToSpend {
        val total = MoneyMath.sub(i.atHand, MoneyMath.sum(listOf(i.upcomingBills, i.savingsToGo, i.fundsToGo, i.promised)))
        val days = maxOf(1, today.daysUntil(nextSalary) + 1)
        return SafeToSpend(i, total, days, if (total <= 0) 0L else total / days, nextSalary)
    }
}

/** When the next salary comes. Pure, so the first of a month, a leap day and a moved payday are all testable. */
object SalaryDay {
    /**
     * [moved] is the day somebody gave when the salary was late or early, [last] the day the last one was written down.
     * On the payday itself the money has to last one more day, until the salary is in; from then on it lasts to the next one.
     */
    fun next(cycle: BudgetCycle, moved: CalendarDate?, last: CalendarDate?, today: CalendarDate): CalendarDate {
        val p = cycle.periodContaining(today)
        if (moved != null && moved >= today && !arrived(p, moved, last)) return moved
        return if (p.start == today && !arrived(p, p.start, last)) today else p.end.plusDays(1)
    }

    /** Whether the salary expected on [day] is in. It may come early, by up to half a period. */
    fun arrived(p: Period, day: CalendarDate, last: CalendarDate?): Boolean = last != null && last > day.plusDays(-maxOf(1, p.days / 2))

    /**
     * Whether to ask "Is your salary in?" when the app opens. [asked] is the day it was last answered or put off.
     * The question waits a few days for somebody who does not open the app on the payday.
     */
    fun ask(cycle: BudgetCycle, moved: CalendarDate?, last: CalendarDate?, asked: CalendarDate?, today: CalendarDate): Boolean {
        val p = cycle.periodContaining(today)
        // A day that was given replaces the one of the calendar for this salary.
        val day = moved?.takeIf { it > p.start.plusDays(-maxOf(1, p.days / 2)) } ?: p.start
        return day.daysUntil(today) in 0..WAIT && !arrived(p, day, last) && (asked == null || asked < day)
    }

    private const val WAIT = 5
}

object LedgerMath {
    /** Opening balance plus every signed ledger entry. */
    fun balance(opening: Long, entries: Iterable<Long>): Long = MoneyMath.add(opening, MoneyMath.sum(entries))

    /** Signed entry that makes the ledger match the real-world balance; null when they agree. */
    fun reconciliationEntry(ledgerBalance: Long, actualBalance: Long): Long? =
        MoneyMath.sub(actualBalance, ledgerBalance).takeIf { it != 0L }

    /** Live "Remaining to allocate" guard for split transactions. */
    fun remainingToAllocate(total: Long, parts: Iterable<Long>): Long = MoneyMath.sub(total, MoneyMath.sum(parts))
}

object StatsMath {
    fun mean(values: List<Long>): Long =
        if (values.isEmpty()) 0L else MoneyMath.mulDiv(MoneyMath.sum(values), 1, values.size.toLong())

    fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0L
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else MoneyMath.mulDiv(MoneyMath.add(s[m - 1], s[m]), 1, 2)
    }

    /** Consecutive days without spending, counted back from [today]. */
    fun noSpendStreak(spendDays: Set<CalendarDate>, today: CalendarDate, since: CalendarDate): Int {
        var d = today
        var n = 0
        while (d >= since && d !in spendDays) {
            n++
            d = d.plusDays(-1)
        }
        return n
    }

    /** Cumulative spend per day; days after [today] are left out. */
    fun cumulative(perDay: Map<CalendarDate, Long>, period: Period, today: CalendarDate): List<Long> {
        var run = 0L
        return period.dates().takeWhile { it <= today }.map { d ->
            run = MoneyMath.add(run, perDay[d] ?: 0L)
            run
        }
    }

    /** Heat level 0..4 relative to the busiest day. */
    fun heatLevel(value: Long, max: Long): Int = when {
        value <= 0 || max <= 0 -> 0
        else -> (MoneyMath.mulDiv(value, 4, max).toInt()).coerceIn(1, 4)
    }
}
