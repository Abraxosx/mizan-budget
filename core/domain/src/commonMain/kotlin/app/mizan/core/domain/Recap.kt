package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period

/** The seven days before today against the seven before those. */
data class WeekRecap(val week: Period, val spent: Long, val before: Long, val top: CategoryTotal?) {
    val change: Long? get() = MoneyMath.deltaBps(spent, before)

    /** Two or three short sentences for a notification. Without [amounts] nothing on a locked phone tells how much it was. */
    fun lines(amounts: Boolean = true): List<Msg> = listOfNotNull(
        if (spent == 0L) Msg("You spent nothing in the last seven days.") else if (amounts) Msg("You spent %1 in the last seven days.", Arg.Money(spent)) else null,
        top?.let { if (amounts) Msg("Most of it went to %1: %2.", Arg.Term(it.name), Arg.Money(it.total)) else Msg("Most of it went to %1.", Arg.Term(it.name)) },
        change?.let { c -> if (c == 0L) Msg("Exactly as much as the week before.") else if (c > 0) Msg("%1 more than the week before.", Arg.Percent(c)) else Msg("%1 less than the week before.", Arg.Percent(-c)) },
    )

    companion object {
        fun of(a: Analytics, today: CalendarDate): WeekRecap {
            val week = Period(today.plusDays(-7), today.plusDays(-1))
            return WeekRecap(week, a.spend(week), a.spend(Period(today.plusDays(-14), today.plusDays(-8))), a.byCategory(week).firstOrNull())
        }
    }
}

/** A friendly word when spending runs ahead. It never blames, and says each thing once: [key] stays the same for the same reason. */
data class Conscience(val key: String, val text: Msg) {
    companion object {
        private const val AHEAD = 11_500L
        private const val EARLY = 5
        private const val LARGE = 4

        fun speak(c: FinanceContext): Conscience? = large(c) ?: pace(c)

        /** One purchase far above the usual ones, from today or yesterday. Bills are no surprise. */
        private fun large(c: FinanceContext): Conscience? {
            val lines = c.analytics.linesIn(Period(c.today.plusDays(-90), c.today)).filter { !it.isIncome && !it.bill && it.spend > 0 }
            val each = lines.groupBy { it.transactionId }.values
            if (each.size < 10) return null
            val usual = MoneyMath.sum(lines.map { it.spend }) / each.size
            val month = c.analytics.averageSpend(c.today)
            val top = each.filter { it[0].date >= c.today.plusDays(-1) }.maxByOrNull { l -> l.sumOf { it.spend } } ?: return null
            val amount = top.sumOf { it.spend }
            if (amount < MoneyMath.mulDiv(usual, LARGE.toLong(), 1) || amount < month / 10) return null
            val name = top[0].payee.ifBlank { null }?.let { Arg.Text(it) } ?: Arg.Term(c.analytics.category(top[0].categoryId)?.name ?: Analytics.UNCATEGORIZED)
            return Conscience("large:${top[0].transactionId}", Msg("%1 was a big one. All good if you planned it. Shall we look at the month together?", name))
        }

        /** More than a seventh ahead of an even month, once enough days have passed to tell. */
        private fun pace(c: FinanceContext): Conscience? {
            val passed = c.period.dayIndex(c.today)
            if (passed < EARLY || c.period.days - passed < 2) return null
            val spent = c.safe.input.spent
            val target = MoneyMath.add(c.safe.total, spent)
            if (target <= 0 || spent <= 0) return null
            val even = MoneyMath.mulDiv(target, passed.toLong(), c.period.days.toLong())
            if (spent <= MoneyMath.percentOf(even, AHEAD)) return null
            return Conscience("pace:${c.period.start}", Msg("This month is running a little faster than planned. No drama: a few quiet days bring it back."))
        }
    }
}
