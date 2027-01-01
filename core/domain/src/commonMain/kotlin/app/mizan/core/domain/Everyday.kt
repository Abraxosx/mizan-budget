package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.BucketBalance
import app.mizan.core.math.BucketLevel
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period

/** What was paid for one unit of something, and when. */
data class PricePoint(val date: CalendarDate, val price: Long)

/** [last] is the price before this one. [change] is in basis points against it. */
data class PriceMemory(val last: PricePoint, val lowest: PricePoint, val highest: PricePoint, val times: Int) {
    fun change(price: Long): Long? = MoneyMath.deltaBps(price, last.price)
}

object Prices {
    fun key(name: String, unit: ShoppingUnit): String = unit.name + ":" + name.trim().lowercase()

    /** Only things that were really bought count, and only in the same unit: a kilo is never compared with a box. */
    fun index(history: List<ShoppingItem>): Map<String, PriceMemory> =
        history.filter { it.boughtOn != null && (it.price ?: 0) > 0 }.groupBy { key(it.name, it.unit) }.mapValues { (_, l) ->
            val paid = l.map { PricePoint(it.boughtOn!!, it.price!!) }.sortedByDescending { it.date }
            PriceMemory(paid.first(), paid.minBy { it.price }, paid.maxBy { it.price }, paid.size)
        }

    fun of(name: String, unit: ShoppingUnit, history: List<ShoppingItem>): PriceMemory? = index(history)[key(name, unit)]
}

/** Net worth with other rates than the ones in use, for example the official instead of the street rate. */
object RateView {
    /** [rates] gives the main currency per unit of a foreign one. Null when a rate is missing for money that is there. */
    fun netWorth(balances: List<AccountBalance>, base: String, rates: (String) -> Long?): Long? {
        var sum = 0L
        for (b in balances) {
            if (!b.account.includeInNetWorth) continue
            val currency = b.account.currency
            sum = MoneyMath.add(sum, if (currency == base || b.current == 0L) (if (currency == base) b.current else 0L) else Fx.convert(b.current, Currencies.of(currency), Currencies.of(base), rates(currency) ?: return null))
        }
        return sum
    }
}

/** Limits worked out from what is really spent. Nothing is saved before the person accepts them. */
object BudgetIdeas {
    /** The [count] largest expense categories without a budget. The average of 90 days, or this period while there is no history. */
    fun suggest(a: Analytics, budgets: List<Budget>, period: Period, today: CalendarDate, count: Int = 3): Map<Long, Long> {
        val taken = budgets.flatMap { it.categoryIds }.toSet()
        return a.categoryAverages(today).filter { (id, v) -> id !in taken && v.first != Bucket.SAVINGS && v.second > 0 }.entries.sortedByDescending { it.value.second }.take(count)
            .associate { (id, v) -> id to neat(if (period.days in 28..31) v.second else MoneyMath.mulDiv(v.second, period.days * 12L, 365)) }.filterValues { it > 0 }
    }

    /** Rounded up to two leading digits, because nobody plans 137 250. */
    fun neat(v: Long): Long {
        var unit = 1L
        while (v / unit >= 100) unit *= 10
        return MoneyMath.mulDiv(if (v % unit == 0L) v / unit else v / unit + 1, unit, 1)
    }
}

/** One short alert without any amount, because it can show up on a locked phone. [key] stays the same for the same fact, so it is told only once. */
data class Nudge(val key: String, val title: Msg, val body: Msg, val destination: String)

object Nudges {
    fun find(c: FinanceContext, buckets: Collection<BucketBalance>, findings: List<Finding>): List<Nudge> {
        val at = c.period.start
        val out = ArrayList<Nudge>()
        fun limit(kind: String, id: Long, name: String, over: Boolean) {
            out += Nudge("$kind:$id:${if (over) "over" else "near"}:$at", if (over) Msg("Budget used up") else Msg("Budget running low"), if (over) Msg("%1 is used up.", Arg.Term(name)) else Msg("%1 is close to its limit.", Arg.Term(name)), "budgets")
        }
        for (v in c.budgets) when (v.status.level) {
            BudgetLevel.OVER -> limit("budget", v.budget.id, v.budget.name, true)
            BudgetLevel.WARNING -> limit("budget", v.budget.id, v.budget.name, false)
            BudgetLevel.OK -> Unit
        }
        for (b in buckets) {
            val name = c.analytics.category(b.categoryId)?.name ?: continue
            if (b.level != BucketLevel.OK) limit("bucket", b.categoryId, name, b.level == BucketLevel.EXHAUSTED)
        }
        for (f in findings) {
            val id = f.transactionIds.lastOrNull() ?: continue
            val payee = f.message.args.firstOrNull() ?: continue
            when (f.kind) {
                Finding.Kind.DUPLICATE -> out += Nudge("${f.kind}:$id", Msg("Charged twice?"), Msg("%1 may have charged you twice. Tap to check.", payee), "tx/$id")
                Finding.Kind.PRICE_HIKE -> out += Nudge("${f.kind}:$id", Msg("A price went up"), Msg("%1 costs more than before. Tap to see it.", payee), "tx/$id")
                else -> Unit
            }
        }
        for (r in c.recurring) {
            if (!r.active || r.type != TxType.EXPENSE) continue
            val days = c.today.daysUntil(r.nextDate)
            if (days in 0..1) out += Nudge("due:${r.id}:${r.nextDate}", Msg("A bill is due"), Msg(if (days == 0) "%1 is due today." else "%1 is due tomorrow.", Arg.Text(r.name)), "recurring")
        }
        return out
    }
}

/** A finished or running year in a few figures. [savedBps] and the shares can be shown to others without telling an amount. */
data class YearReview(
    val year: Int, val period: Period, val entries: Int, val income: Long, val spend: Long, val saved: Long, val savedBps: Long?, val spendChangeBps: Long?,
    val topCategory: CategoryTotal?, val topCategoryBps: Long, val topMerchant: MerchantTotal?, val dearestDay: Pair<CalendarDate, Long>?, val quietDays: Int, val longestStreak: Int,
    val cheapestMonth: MonthTotals?, val dearestMonth: MonthTotals?, val months: List<MonthTotals>,
) {
    companion object {
        fun of(year: Int, a: Analytics, transactions: List<Transaction>, today: CalendarDate): YearReview {
            val whole = Period(CalendarDate.of(year, 1, 1), CalendarDate.of(year, 12, 31))
            val last = minOf(whole.end, today)
            val first = maxOf(whole.start, a.earliest ?: whole.start)
            val perDay = a.perDay(whole)
            val lived = if (first > last) emptyList() else Period(first, last).dates()
            var run = 0
            var longest = 0
            for (d in lived) { run = if ((perDay[d] ?: 0L) == 0L) run + 1 else 0; longest = maxOf(longest, run) }
            val income = a.income(whole)
            val spend = a.expenses(whole)
            val categories = a.spentBy(whole)
            // The year before is only compared over the same days, or half a year would always look thrifty.
            val before = CalendarDate.of(year - 1, last.month, minOf(last.day, 28)).let { end -> Period(CalendarDate.of(year - 1, 1, 1), if (last == whole.end) CalendarDate.of(year - 1, 12, 31) else end) }
            val full = a.earliest?.let { it <= before.start } == true
            val months = (1..12).map { m -> Period(CalendarDate.of(year, m, 1), CalendarDate.of(year, m, 1).plusMonths(1).plusDays(-1)) }.filter { it.start <= last }.map { MonthTotals(it, a.income(it), a.expenses(it), emptyMap()) }
            // The running month is cheap only because it is not over.
            val finished = months.filter { it.month.end <= last && it.spend > 0 }
            return YearReview(
                year, whole, transactions.count { it.date in whole }, income, spend, a.saved(whole), a.savingsRateBps(whole), if (full) MoneyMath.deltaBps(spend, a.expenses(before)) else null,
                categories.firstOrNull(), categories.firstOrNull()?.let { MoneyMath.ratioBps(it.total, spend) } ?: 0L, a.merchants(whole).firstOrNull(), perDay.maxByOrNull { it.value }?.let { it.key to it.value },
                lived.count { (perDay[it] ?: 0L) == 0L }, longest, if (finished.size > 1) finished.minBy { it.spend } else null, if (finished.size > 1) finished.maxBy { it.spend } else null, months,
            )
        }
    }
}

/** Liquid money at the start of a period, worked back from today, to compare how long it lasts now and then. */
object RunwayView {
    fun liquidAt(now: Long, transactions: List<Transaction>, liquid: Set<Long>, start: CalendarDate, today: CalendarDate): Long {
        var sum = now
        for (t in transactions) if (t.accountId in liquid && t.status == TxStatus.CLEARED && t.date >= start && t.date <= today) sum = MoneyMath.sub(sum, t.baseAmount)
        return sum
    }
}
