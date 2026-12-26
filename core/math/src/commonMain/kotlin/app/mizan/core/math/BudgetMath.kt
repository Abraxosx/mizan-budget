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

data class SafeToSpendInput(
    val income: Long,
    val upcomingBills: Long,
    val goalContributions: Long,
    val sinkingFunds: Long,
    val spent: Long,
    val spentToday: Long,
)

data class SafeToSpend(
    val input: SafeToSpendInput,
    val total: Long,
    val daysRemaining: Int,
    /** Allowance for the whole of today, before today's spending. */
    val dailyAllowance: Long,
    val leftToday: Long,
)

object SafeToSpendMath {
    fun compute(i: SafeToSpendInput, period: Period, today: CalendarDate): SafeToSpend {
        val reserved = MoneyMath.sum(listOf(i.upcomingBills, i.goalContributions, i.sinkingFunds, i.spent))
        val total = MoneyMath.sub(i.income, reserved)
        val days = period.daysRemaining(today)
        val morning = MoneyMath.add(total, i.spentToday)
        // Floor division: rounding up would promise money that is not there.
        val daily = if (days == 0 || morning <= 0) 0L else morning / days
        return SafeToSpend(i, total, days, daily, MoneyMath.sub(daily, i.spentToday))
    }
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
