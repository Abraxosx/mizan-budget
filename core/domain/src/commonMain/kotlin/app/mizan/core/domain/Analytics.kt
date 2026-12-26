package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.BudgetMath
import app.mizan.core.math.BudgetStatus
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.SafeToSpend
import app.mizan.core.math.SafeToSpendInput
import app.mizan.core.math.SafeToSpendMath
import app.mizan.core.math.ScheduledAmount
import app.mizan.core.math.SinkingFunds
import app.mizan.core.math.StatsMath
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.Weekday

/** One categorised piece of a transaction in the main currency. Spending is positive in [spend]. */
data class Line(
    val transactionId: Long,
    val date: CalendarDate,
    val utcMillis: Long,
    val accountId: Long,
    val categoryId: Long?,
    val payee: String,
    val amount: Long,
    val pending: Boolean,
    val isIncome: Boolean,
) {
    val spend: Long get() = if (isIncome) 0L else -amount
    val income: Long get() = if (isIncome) amount else 0L
}

data class CategoryTotal(val categoryId: Long?, val name: String, val color: Int, val total: Long, val previous: Long = 0)
data class MerchantTotal(val name: String, val total: Long, val visits: Int) {
    val average: Long get() = if (visits == 0) 0 else MoneyMath.mulDiv(total, 1, visits.toLong())
}
data class MonthTotals(val month: Period, val income: Long, val spend: Long, val byCategory: Map<Long?, Long>)
data class Flow(val from: String, val to: String, val amount: Long, val color: Int)

/** Money in, on the left; where it went, on the right. Both sides always add up to the same total. */
data class Sankey(val sources: List<Flow>, val targets: List<Flow>, val total: Long)

/** Pure analytics over a set of transactions. Build one per data change, off the main thread. */
class Analytics(
    accounts: List<Account>,
    categories: List<Category>,
    transactions: List<Transaction>,
) {
    private val accountById = accounts.associateBy { it.id }
    private val categoryById = categories.associateBy { it.id }

    /** Everything that counts as real income or spending; transfers, adjustments and money paid for others are gone. */
    val lines: List<Line> = transactions.flatMap(::toLines)
    val earliest: CalendarDate? = lines.minOfOrNull { it.date }

    fun category(id: Long?): Category? = id?.let(categoryById::get)

    /** Subcategories report under their parent. */
    fun topLevel(id: Long?): Long? = category(id)?.let { it.parentId ?: it.id }

    private fun toLines(t: Transaction): List<Line> {
        if (t.type == TxType.TRANSFER || t.type == TxType.ADJUSTMENT || t.excludeFromStats) return emptyList()
        if (accountById[t.accountId]?.includeInStats == false) return emptyList()
        fun line(categoryId: Long?, amount: Long) = Line(
            t.id, t.date, t.utcMillis, t.accountId, categoryId, t.payee, amount,
            t.status == TxStatus.PENDING, t.type == TxType.INCOME,
        )
        val raw = if (t.splits.isEmpty()) listOf(line(t.categoryId, t.baseAmount)) else {
            // Convert the parts together so rounding never creates or loses money.
            val base = MoneyMath.splitByWeights(t.baseAmount, t.splits.map { MoneyMath.abs(it.amount) })
            t.splits.mapIndexedNotNull { i, s -> if (s.excluded) null else line(s.categoryId, base[i]) }
        }
        return raw.filter { category(it.categoryId)?.includeInStats != false }
    }

    fun linesIn(p: Period, includePending: Boolean = false): List<Line> = lines.filter { it.date in p && (includePending || !it.pending) }

    fun spend(p: Period): Long = MoneyMath.sum(linesIn(p).map { it.spend })
    fun income(p: Period): Long = MoneyMath.sum(linesIn(p).map { it.income })
    fun savingsRateBps(p: Period): Long? = income(p).let { i -> if (i <= 0) null else MoneyMath.ratioBps(i - spend(p), i) }

    fun spendIn(p: Period, categoryIds: Collection<Long>): Long {
        val wanted = categoryIds.toSet()
        return MoneyMath.sum(linesIn(p).filter { !it.isIncome && (wanted.isEmpty() || it.categoryId in wanted || topLevel(it.categoryId) in wanted) }.map { it.spend })
    }

    fun byCategory(p: Period, previous: Period? = null, income: Boolean = false): List<CategoryTotal> {
        fun totals(x: Period) = linesIn(x).filter { it.isIncome == income }.groupBy { topLevel(it.categoryId) }
            .mapValues { (_, v) -> MoneyMath.sum(v.map { if (income) it.income else it.spend }) }
        val before = previous?.let(::totals).orEmpty()
        return totals(p).filterValues { it != 0L }.map { (id, total) ->
            val c = category(id)
            CategoryTotal(id, c?.name ?: UNCATEGORIZED, c?.color ?: 0, total, before[id] ?: 0L)
        }.sortedByDescending { it.total }
    }

    fun byBucket(p: Period): Map<Bucket, Long> = linesIn(p).filter { !it.isIncome }
        .groupBy { category(it.categoryId)?.bucket ?: Bucket.WANTS }
        .mapValues { (_, v) -> MoneyMath.sum(v.map { it.spend }) }

    fun perDay(p: Period): Map<CalendarDate, Long> = linesIn(p).filter { !it.isIncome }
        .groupBy { it.date }.mapValues { (_, v) -> MoneyMath.sum(v.map { it.spend }) }

    fun incomePerDay(p: Period): Map<CalendarDate, Long> = linesIn(p).filter { it.isIncome }
        .groupBy { it.date }.mapValues { (_, v) -> MoneyMath.sum(v.map { it.income }) }

    fun byWeekday(p: Period): Map<Weekday, Long> = linesIn(p).filter { !it.isIncome }
        .groupBy { it.date.weekday }.mapValues { (_, v) -> MoneyMath.sum(v.map { it.spend }) }

    /** Spending per 3-hour block (8 values). [offsetMillis] is the device's current zone offset. */
    fun byTimeOfDay(p: Period, offsetMillis: Long): List<Long> {
        val out = LongArray(8)
        linesIn(p).filter { !it.isIncome }.forEach {
            val hour = ((it.utcMillis + offsetMillis).mod(86_400_000L) / 3_600_000L).toInt()
            out[hour / 3] = MoneyMath.add(out[hour / 3], it.spend)
        }
        return out.toList()
    }

    fun merchants(p: Period): List<MerchantTotal> = linesIn(p).filter { !it.isIncome && it.payee.isNotBlank() }
        .groupBy { it.payee.trim().lowercase() }
        .map { (_, v) -> MerchantTotal(v.last().payee.trim(), MoneyMath.sum(v.map { it.spend }), v.map { it.transactionId }.distinct().size) }
        .sortedByDescending { it.total }

    /** The last [count] calendar months, oldest first, ending with the month of [today]. */
    fun months(today: CalendarDate, count: Int): List<MonthTotals> = (count - 1 downTo 0).map { back ->
        val m = TimeRanges.monthOf(today.withDayClamped(1).plusMonths(-back))
        MonthTotals(m, income(m), spend(m), byCategory(m).associate { it.categoryId to it.total })
    }

    fun sankey(p: Period, maxTargets: Int = 7): Sankey {
        val income = byCategory(p, income = true).map { Flow(it.name, "", it.total, it.color) }
        val spend = byCategory(p).filter { it.total > 0 }
        val shown = spend.take(maxTargets)
        val rest = spend.drop(maxTargets).sumOf { it.total }
        val totalIn = income.sumOf { it.amount }
        val totalOut = spend.sumOf { it.total }
        val targets = shown.mapTo(ArrayList()) { Flow("", it.name, it.total, it.color) }
        if (rest > 0) targets += Flow("", OTHER, rest, 0)
        val sources = ArrayList(income)
        if (totalIn > totalOut) targets += Flow("", SAVED, totalIn - totalOut, 0)
        if (totalOut > totalIn) sources += Flow(FROM_SAVINGS, "", totalOut - totalIn, 0)
        return Sankey(sources, targets, maxOf(totalIn, totalOut))
    }

    /** Average monthly spending on needs over the last [months] full months that have data. */
    fun averageEssential(today: CalendarDate, months: Int = 3): Long = averageOverMonths(today, months) { p -> byBucket(p)[Bucket.NEEDS] ?: 0L }
    fun averageSpend(today: CalendarDate, months: Int = 3): Long = averageOverMonths(today, months, ::spend)
    fun averageIncome(today: CalendarDate, months: Int = 3): Long = averageOverMonths(today, months, ::income)

    private fun averageOverMonths(today: CalendarDate, months: Int, value: (Period) -> Long): Long {
        val first = earliest ?: return 0L
        val full = (1..months).map { TimeRanges.monthOf(today.withDayClamped(1).plusMonths(-it)) }.filter { it.end >= first }
        // In the first month of use the running month is all there is.
        val span = full.ifEmpty { listOf(TimeRanges.monthOf(today)) }
        return StatsMath.mean(span.map(value))
    }

    /** Average per category over the last [days], scaled to 30 days. */
    fun categoryAverages(today: CalendarDate, days: Int = 90): Map<Long, Pair<Bucket, Long>> {
        val first = earliest ?: return emptyMap()
        val start = maxOf(first, today.plusDays(-days + 1))
        val p = Period(start, today)
        return byCategory(p).mapNotNull { t ->
            val c = category(t.categoryId) ?: return@mapNotNull null
            c.id to (c.bucket to MoneyMath.mulDiv(t.total, 30, maxOf(30, p.days).toLong()))
        }.toMap()
    }

    companion object {
        const val UNCATEGORIZED = "Uncategorized"
        const val OTHER = "Other"
        const val SAVED = "Saved"
        const val FROM_SAVINGS = "From savings"
    }
}

object BudgetPlanner {
    data class BudgetView(val budget: Budget, val status: BudgetStatus)

    fun view(budget: Budget, analytics: Analytics, cycle: BudgetCycle, period: Period, today: CalendarDate, adjustment: Long = 0): BudgetView {
        val history = ArrayList<Pair<Long, Long>>()
        var p = cycle.periodContaining(maxOf(budget.startDate, period.start.plusDays(-MAX_HISTORY_DAYS)))
        while (p.end < period.start) {
            history += budget.limit to analytics.spendIn(p, budget.categoryIds)
            p = cycle.next(p)
        }
        val carried = BudgetMath.carryThrough(history, budget.rollover)
        val spent = analytics.spendIn(period, budget.categoryIds)
        return BudgetView(budget, BudgetMath.status(MoneyMath.add(budget.limit, adjustment), carried, spent, period, today))
    }

    private const val MAX_HISTORY_DAYS = 730
}

object SafeToSpendPlanner {
    /**
     * Income counts what arrived plus what is still scheduled this period. Bills are unposted
     * recurring items and pending entries. Goals and sinking funds are reserved up front.
     */
    fun compute(
        analytics: Analytics,
        accounts: List<Account>,
        recurring: List<RecurringItem>,
        goals: List<Goal>,
        period: Period,
        today: CalendarDate,
        toBase: (Long, Long) -> Long = { _, amount -> amount },
    ): SafeToSpend {
        val blocked = accounts.filter { !it.includeInSafeToSpend }.map { it.id }.toSet()
        val inPeriod = analytics.linesIn(period, includePending = true)
            .filter { it.accountId !in blocked && analytics.category(it.categoryId)?.includeInSafeToSpend != false }
        val upcoming = recurring.filter { it.active && it.accountId !in blocked && it.type != TxType.TRANSFER }.flatMap { r ->
            val from = maxOf(r.nextDate, period.start)
            if (from > period.end) emptyList()
            else r.recurrence.occurrencesIn(Period(from, period.end)).map { r.type to toBase(r.accountId, r.amount) }
        }
        val bills = upcoming.filter { it.first == TxType.EXPENSE }.sumOf { it.second } + inPeriod.filter { it.pending }.sumOf { it.spend }
        val income = upcoming.filter { it.first == TxType.INCOME }.sumOf { it.second } + inPeriod.sumOf { it.income }
        val sinking = goals.filter { it.kind == GoalKind.SINKING_FUND }.sumOf { monthlyFor(it, today) }
        val savings = goals.filter { it.kind != GoalKind.SINKING_FUND }.sumOf { monthlyFor(it, today) }
        val spentLines = inPeriod.filter { !it.pending }
        return SafeToSpendMath.compute(
            SafeToSpendInput(
                income = income,
                upcomingBills = bills,
                // Goals are planned per month; shorter or longer cycles reserve their share.
                goalContributions = perPeriod(savings, period),
                sinkingFunds = perPeriod(sinking, period),
                spent = spentLines.sumOf { it.spend },
                spentToday = spentLines.filter { it.date == today }.sumOf { it.spend },
            ),
            period, today,
        )
    }

    fun monthlyFor(g: Goal, today: CalendarDate): Long {
        val left = g.target - g.saved
        if (left <= 0) return 0L
        val planned = if (g.monthly > 0) g.monthly else g.due?.let { SinkingFunds.monthly(g.target, g.saved, today, it) } ?: 0L
        return minOf(planned, left)
    }

    private fun perPeriod(monthly: Long, p: Period): Long =
        if (p.days in 28..31) monthly else MoneyMath.mulDiv(monthly, p.days * 12L, 365)
}

data class Finding(val kind: Kind, val message: Msg, val transactionIds: List<Long> = emptyList(), val severity: Int = 1) {
    enum class Kind { DUPLICATE, PRICE_HIKE, SPIKE, STALE_PENDING, CREEP, NEW_SUBSCRIPTION }
}

/** Quiet, local checks for leaks and mistakes. */
object AnomalyDetector {
    private const val HIKE_BPS = 500L
    private const val SPIKE_BPS = 5_000L

    fun scan(analytics: Analytics, transactions: List<Transaction>, period: Period, cycle: BudgetCycle, today: CalendarDate, knownRecurring: List<RecurringItem> = emptyList()): List<Finding> {
        val out = ArrayList<Finding>()
        val expenses = transactions.filter { it.type == TxType.EXPENSE && it.payee.isNotBlank() }

        expenses.filter { it.date >= today.plusDays(-14) }
            .groupBy { Triple(it.payee.trim().lowercase(), it.amount, it.date) }
            .filterValues { it.size > 1 }
            .forEach { (_, v) ->
                out += Finding(Finding.Kind.DUPLICATE, Msg("%1 was charged %2 times on %3 for %4 each. Possible duplicate.", Arg.Text(v[0].payee), Arg.Count(v.size.toLong()), Arg.Day(v[0].date), Arg.Money(-v[0].amount, v[0].currency)), v.map { it.id }, 3)
            }

        for (s in detectSubscriptions(expenses, today)) {
            val before = StatsMath.median(s.charges.dropLast(1).map { -it.amount })
            val last = -s.charges.last().amount
            val change = MoneyMath.deltaBps(last, before)
            if (change != null && change >= HIKE_BPS) {
                out += Finding(Finding.Kind.PRICE_HIKE, Msg("%1 went up from %2 to %3 (%4).", Arg.Text(s.payee), Arg.Money(before, s.currency), Arg.Money(last, s.currency), Arg.Percent(change)), listOf(s.charges.last().id), 2)
            }
            if (knownRecurring.none { it.name.equals(s.payee, true) }) {
                out += Finding(Finding.Kind.NEW_SUBSCRIPTION, Msg("%1 repeats every month at about %2. Track it as a subscription?", Arg.Text(s.payee), Arg.Money(before, s.currency)), s.charges.map { it.id }, 0)
            }
        }

        val previous = (1..3).runningFold(period) { p, _ -> cycle.previous(p) }.drop(1).filter { p -> analytics.earliest?.let { it <= p.start } == true }
        if (previous.size >= 2) for (t in analytics.byCategory(period)) {
            val usual = StatsMath.mean(previous.map { p -> analytics.byCategory(p).firstOrNull { it.categoryId == t.categoryId }?.total ?: 0L })
            val over = MoneyMath.deltaBps(t.total, usual) ?: continue
            if (usual > 0 && over >= SPIKE_BPS) out += Finding(Finding.Kind.SPIKE, Msg("%1 is %2 above your usual %3.", Arg.Term(t.name), Arg.Percent(over), Arg.Money(usual)), severity = 2)
        }

        transactions.filter { it.status == TxStatus.PENDING && it.type != TxType.TRANSFER && it.date <= today.plusDays(-14) }.forEach {
            out += Finding(Finding.Kind.STALE_PENDING, Msg("%1 has been pending since %2.", Arg.Text(it.payee.ifBlank { it.note }.ifBlank { "#${it.id}" }), Arg.Day(it.date)), listOf(it.id), 1)
        }

        val history = analytics.months(today.withDayClamped(1).plusDays(-1), 12).dropWhile { it.income == 0L && it.spend == 0L }
        app.mizan.core.math.CreepMath.lifestyleCreepBps(history.map { it.income }, history.map { it.spend })?.let { creep ->
            if (creep >= 1_000) out += Finding(Finding.Kind.CREEP, Msg("Spending grew %1 faster than income over the last %2 months.", Arg.Percent(creep), Arg.Count(history.size.toLong())), severity = 2)
        }
        return out.sortedByDescending { it.severity }
    }

    data class Subscription(val payee: String, val currency: String, val charges: List<Transaction>, val nextExpected: CalendarDate) {
        fun toRecurring(): RecurringItem = charges.last().let { t ->
            RecurringItem(
                name = payee, type = TxType.EXPENSE, amount = -t.amount, accountId = t.accountId, categoryId = t.categoryId,
                recurrence = Recurrence(Frequency.MONTHLY, 1, t.date), nextDate = nextExpected, subscription = true,
            )
        }
    }

    /** Three or more charges from one payee, 26 to 35 days apart, with similar amounts. */
    fun detectSubscriptions(expenses: List<Transaction>, today: CalendarDate): List<Subscription> =
        expenses.filter { it.type == TxType.EXPENSE && it.payee.isNotBlank() }
            .groupBy { it.payee.trim().lowercase() to it.currency }
            .mapNotNull { (_, v) ->
                val s = v.sortedBy { it.date }.takeLast(12)
                if (s.size < 3) return@mapNotNull null
                val regular = s.zipWithNext { a, b -> a.date.daysUntil(b.date) }.all { it in 26..35 }
                val low = s.minOf { -it.amount }
                val high = s.maxOf { -it.amount }
                if (!regular || low <= 0 || high > low * 2 || s.last().date < today.plusDays(-45)) return@mapNotNull null
                Subscription(s.last().payee.trim(), s.last().currency, s, s.last().date.plusMonths(1))
            }
}

object ScheduleBuilder {
    /** Upcoming recurring items in [period] as signed amounts in the main currency. */
    fun upcoming(recurring: List<RecurringItem>, period: Period, toBase: (Long, Long) -> Long = { _, a -> a }): List<ScheduledAmount> =
        recurring.filter { it.active && it.type != TxType.TRANSFER }.flatMap { r ->
            val from = maxOf(r.nextDate, period.start)
            if (from > period.end) emptyList() else {
                val base = toBase(r.accountId, r.amount)
                r.recurrence.occurrencesIn(Period(from, period.end)).map { ScheduledAmount(it, if (r.type == TxType.INCOME) base else -base, r.name) }
            }
        }.sortedBy { it.date }
}
