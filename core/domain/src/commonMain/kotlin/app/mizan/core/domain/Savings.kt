package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.SavingsMonth
import app.mizan.core.math.TimeRanges

/** What counts as "saved" in a month. */
enum class SavingsBasis {
    /** Money that went into savings accounts and goals, less what was taken out. */
    MOVED,
    /** Income that was not spent. */
    KEPT,
}

data class GoalContribution(val goalId: Long, val amount: Long, val date: CalendarDate, val note: String = "", val id: Long = 0, val linked: Boolean = false)

object SavingsAnalytics {
    /** A goal whose money lies in a savings account is already part of that account's balance. */
    fun countedGoals(goals: List<Goal>, accounts: Collection<Account>): List<Goal> {
        val savings = accounts.filter { it.savings }.map { it.id }.toSet()
        return goals.filter { it.accountId !in savings }
    }

    /**
     * Money that was put aside or taken back on each day: transfers of savings accounts and what went into goals that
     * are kept elsewhere. Interest is income and a payment out of savings is an expense, so neither is counted here.
     */
    fun movedPerDay(accounts: Collection<Account>, transactions: List<Transaction>, goals: List<Goal>, contributions: List<GoalContribution>): Map<CalendarDate, Long> {
        val ids = accounts.filter { it.savings }.map { it.id }.toSet()
        val counted = countedGoals(goals, accounts).map { it.id }.toSet()
        val out = HashMap<CalendarDate, Long>()
        fun add(d: CalendarDate, amount: Long) { out[d] = MoneyMath.add(out[d] ?: 0, amount) }
        if (ids.isNotEmpty()) for (t in transactions) if (t.type == TxType.TRANSFER && t.accountId in ids && t.status == TxStatus.CLEARED) add(t.date, t.baseAmount)
        for (c in contributions) if (c.goalId in counted) add(c.date, c.amount)
        return out
    }

    /** Money that lies in an everyday account but was given to a goal without moving it, by goal. */
    fun promised(accounts: Collection<Account>, goals: List<Goal>, contributions: List<GoalContribution>): Map<Long, Long> {
        val given = contributions.groupBy { it.goalId }
        return countedGoals(goals, accounts).mapNotNull { g -> minOf(g.saved, MoneyMath.sum(given[g.id].orEmpty().map { it.amount })).takeIf { it > 0 }?.let { g.id to it } }.toMap()
    }

    /** The category whose monthly limit is the amount to save each month. */
    fun category(categories: List<Category>): Category? = categories.filter { !it.archived && it.parentId == null && it.kind == CategoryKind.EXPENSE && it.bucket == Bucket.SAVINGS }
        .let { l -> l.firstOrNull { it.name == "Savings" } ?: l.firstOrNull { it.icon == "savings" } }

    /** Everything set aside, in the main currency. */
    fun total(balances: List<AccountBalance>, goals: List<Goal>): Long =
        MoneyMath.add(MoneyMath.sum(balances.filter { it.account.savings && !it.account.archived }.map { it.base }), MoneyMath.sum(countedGoals(goals, balances.map { it.account }).map { it.saved }))

    /** The last [count] calendar months, oldest first, ending with the unfinished month of [today]. */
    fun months(
        basis: SavingsBasis, today: CalendarDate, count: Int, analytics: Analytics, accounts: List<Account>, transactions: List<Transaction>, goals: List<Goal>, contributions: List<GoalContribution>,
    ): List<SavingsMonth> {
        val periods = (count - 1 downTo 0).map { TimeRanges.monthOf(today.withDayClamped(1).plusMonths(-it)) }
        val saved: (Period) -> Long = when (basis) {
            SavingsBasis.KEPT -> analytics::kept
            SavingsBasis.MOVED -> {
                val ids = accounts.filter { it.savings }.map { it.id }.toSet()
                val counted = countedGoals(goals, accounts).map { it.id }.toSet()
                val perMonth = HashMap<Int, Long>()
                fun add(d: CalendarDate, amount: Long) { val k = d.year * 12 + d.month; perMonth[k] = MoneyMath.add(perMonth[k] ?: 0, amount) }
                // A corrected balance is not money saved in that month.
                for (t in transactions) if (t.accountId in ids && t.type != TxType.ADJUSTMENT && t.status == TxStatus.CLEARED) add(t.date, t.baseAmount)
                for (c in contributions) if (c.goalId in counted) add(c.date, c.amount);
                { p -> perMonth[p.start.year * 12 + p.start.month] ?: 0 }
            }
        }
        return periods.map { SavingsMonth(it.start, analytics.income(it), saved(it)) }
    }
}
