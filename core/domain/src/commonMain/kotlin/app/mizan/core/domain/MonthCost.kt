package app.mizan.core.domain

import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period

/** What an ordinary month takes, from the person's own entries and plans, against what it brings in. */
data class MonthCost(val bills: Long, val everyday: Long, val goals: Long, val debts: Long, val income: Long, val atHand: Long) {
    val total: Long get() = MoneyMath.sum(listOf(bills, everyday, goals, debts))
    val left: Long get() = income - total
    /** How much of the next month is already paid for by money at hand. Never above 100 percent. */
    val coveredBps: Long get() = if (total <= 0) 0 else (MoneyMath.ratioBps(maxOf(0L, atHand), total) ?: 0L).coerceAtMost(10_000)
    /** Tenths of a month the money at hand would last. */
    val monthsTenths: Long get() = if (total <= 0) 0 else MoneyMath.mulDiv(maxOf(0L, atHand), 10, total)
    val missing: Long get() = maxOf(0L, total - maxOf(0L, atHand))

    companion object {
        const val DEBT_CATEGORY = "Debt payments"

        fun of(c: FinanceContext): MonthCost {
            val bills = c.recurring.filter { it.active && it.type == TxType.EXPENSE }
            val fixed = bills.sumOf { c.toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) }
            val spent = c.analytics.averageSpend(c.today)
            // Without a finished month there is only the plan to go by.
            val everyday = if (spent > 0) maxOf(0L, spent - fixed) else maxOf(0L, BudgetPlanner.apart(c.budgets, c.categories).sumOf { it.budget.limit } - fixed)
            // Payments that already show up as spending or as a bill are not counted a second time.
            val paidDebt = c.categories.filter { it.name == DEBT_CATEGORY }.map { it.id }.takeIf { it.isNotEmpty() }?.let { ids -> c.analytics.spendIn(Period(c.today.plusDays(-90), c.today), ids) / 3 } ?: 0L
            val debts = maxOf(0L, c.debts.filter { d -> bills.none { it.name.trim().equals(d.name.trim(), true) } }.sumOf { it.minimum } - paidDebt)
            val planned = c.recurring.filter { it.active && it.type == TxType.INCOME }.sumOf { c.toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) }
            return MonthCost(fixed, everyday, c.goals.sumOf { SafeToSpendPlanner.monthlyFor(it, c.today) }, debts, c.analytics.averageIncome(c.today).takeIf { it > 0 } ?: planned, c.liquid)
        }
    }
}
