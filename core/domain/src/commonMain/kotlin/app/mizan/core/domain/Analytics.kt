package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.BudgetMath
import app.mizan.core.math.BudgetStatus
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.RolloverMode
import app.mizan.core.math.SafeToSpend
import app.mizan.core.math.SafeToSpendInput
import app.mizan.core.math.SafeToSpendMath
import app.mizan.core.math.ScheduledAmount
import app.mizan.core.math.SinkingFunds
import app.mizan.core.math.StatsMath
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.Weekday

/** One categorised piece of a transaction in the main currency. Spending is positive in [spend]. */
/** One expense that stands out, beside what is [usual] in its category. */
data class Outlier(val transactionId: Long, val date: CalendarDate, val payee: String, val categoryId: Long?, val amount: Long, val usual: Long)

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
    /** Paid by a scheduled bill or subscription. */
    val bill: Boolean = false,
) {
    val spend: Long get() = if (isIncome) 0L else -amount
    val income: Long get() = if (isIncome) amount else 0L
}

data class CategoryTotal(val categoryId: Long?, val name: String, val color: Int, val total: Long, val previous: Long = 0)
data class MerchantTotal(val name: String, val total: Long, val visits: Int) {
    val average: Long get() = if (visits == 0) 0 else MoneyMath.mulDiv(total, 1, visits.toLong())
}
data class MonthTotals(val month: Period, val income: Long, val spend: Long, val byCategory: Map<Long?, Long>)
/** [categoryId] is set when one category stands behind the target, so a tap can open its entries. */
data class Flow(val from: String, val to: String, val amount: Long, val color: Int, val categoryId: Long? = null)

/** Money in, on the left; where it went, on the right. Both sides always add up to the same total. */
data class Sankey(val sources: List<Flow>, val targets: List<Flow>, val total: Long)

/** The entries of a list sorted newest first that fall in [p]. A binary search; nothing is copied. */
fun <T> List<T>.newestFirstIn(p: Period, date: (T) -> CalendarDate): List<T> {
    // The comparison never returns 0, so the search always ends at -(position + 1).
    val from = -binarySearch { if (date(it) > p.end) -1 else 1 } - 1
    val to = -binarySearch(from) { if (date(it) >= p.start) -1 else 1 } - 1
    return subList(from, to)
}

/** Pure analytics over a set of transactions. Build one per data change, off the main thread. */
class Analytics(
    accounts: List<Account>,
    categories: List<Category>,
    transactions: List<Transaction>,
    /** Money put aside or taken back by transfers and goals on each day, see [SavingsAnalytics.movedPerDay]. */
    private val moved: Map<CalendarDate, Long> = emptyMap(),
    toBase: (Long, Long) -> Long = { _, amount -> amount },
) {
    private val accountById = accounts.associateBy { it.id }
    /** The money that was there when an everyday account was added, as income of that day. Without it the account would be full and every figure empty. */
    private val openings: List<Line> = accounts.mapNotNull { a ->
        val day = a.openedOn ?: return@mapNotNull null
        if (a.openingBalance <= 0 || !a.type.liquid || a.savings) return@mapNotNull null
        toBase(a.id, a.openingBalance).takeIf { it > 0 }?.let { Line(-a.id, day, 0L, a.id, OPENING, STARTING, it, pending = false, isIncome = true) }
    }
    private val categoryById = categories.associateBy { it.id } + if (openings.isEmpty()) emptyMap() else mapOf(OPENING to Category(OPENING, null, STARTING, CategoryKind.INCOME, icon = "wallet"))
    private val topLevelOf = categories.associate { it.id to (it.parentId ?: it.id) } + (OPENING to OPENING)

    /** Real income and spending, also from accounts and categories that are left out of the statistics. */
    private val everything: List<Line> = ArrayList<Line>(transactions.size).also { out ->
        transactions.forEach { addLines(it, out) }
        // Each one goes to its day, so a list that is sorted stays sorted.
        for (o in openings) out.add(out.indexOfFirst { it.date <= o.date }.let { if (it < 0) out.size else it }, o)
    }

    /** Everything that counts in the statistics; transfers, adjustments and money paid for others are gone. */
    val lines: List<Line> = everything.filter { inStats(it) }
    val earliest: CalendarDate? = lines.minOfOrNull { if (it.categoryId == OPENING) CalendarDate(Long.MAX_VALUE) else it.date }?.takeIf { it.epochDay != Long.MAX_VALUE }

    /** True for a ledger read from the database. A period is then one block of [lines] and nothing else is visited. */
    private val newestFirst = (1 until lines.size).all { lines[it - 1].date >= lines[it].date }

    fun category(id: Long?): Category? = id?.let(categoryById::get)

    /** Subcategories report under their parent. */
    fun topLevel(id: Long?): Long? = id?.let(topLevelOf::get)

    private fun addLines(t: Transaction, out: MutableList<Line>) {
        if (t.type == TxType.TRANSFER || t.type == TxType.ADJUSTMENT || t.excludeFromStats) return
        fun add(categoryId: Long?, amount: Long) {
            out += Line(
                t.id, t.date, t.utcMillis, t.accountId, categoryId, t.payee, amount,
                t.status == TxStatus.PENDING, t.type == TxType.INCOME, t.recurringId != null,
            )
        }
        if (t.splits.isEmpty()) add(t.categoryId, t.baseAmount) else {
            // Convert the parts together so rounding never creates or loses money.
            val base = MoneyMath.splitByWeights(t.baseAmount, t.splits.map { MoneyMath.abs(it.amount) })
            t.splits.forEachIndexed { i, s -> if (!s.excluded) add(s.categoryId, base[i]) }
        }
    }

    private fun inStats(l: Line) = accountById[l.accountId]?.includeInStats != false && category(l.categoryId)?.includeInStats != false

    /** The statistics and Safe to spend have separate switches, so this keeps what the statistics leave out. */
    fun forSafeToSpend(p: Period): List<Line> = everything.filter {
        it.date in p && accountById[it.accountId]?.includeInSafeToSpend != false && category(it.categoryId)?.includeInSafeToSpend != false
    }

    /** Waiting payments of everyday accounts up to [end], also the ones that should have left long ago. */
    fun waiting(end: CalendarDate): List<Line> = everything.filter { it.pending && it.date <= end && accountById[it.accountId]?.includeInSafeToSpend != false && category(it.categoryId)?.includeInSafeToSpend != false }

    /** What the entries alone leave in the everyday accounts at the end of [day]. */
    fun left(day: CalendarDate): Long = MoneyMath.sum(everything.filter { !it.pending && it.date <= day && accountById[it.accountId]?.includeInSafeToSpend != false && category(it.categoryId)?.includeInSafeToSpend != false }.map { it.amount })

    /** What starting balances added in [p]. */
    fun opened(p: Period): Long = MoneyMath.sum(openings.filter { it.date in p }.map { it.amount })

    private fun allIn(p: Period): List<Line> = if (newestFirst) lines.newestFirstIn(p) { it.date } else lines.filter { it.date in p }
    fun linesIn(p: Period, includePending: Boolean = false): List<Line> = allIn(p).let { l -> if (includePending) l else l.filter { !it.pending } }

    /** Adds up [value] over the cleared lines of the period without building a list first. */
    private inline fun total(p: Period, value: (Line) -> Long): Long {
        var sum = 0L
        for (l in allIn(p)) if (!l.pending) sum = MoneyMath.add(sum, value(l))
        return sum
    }

    private class Sum(var value: Long = 0L)

    /** [total] per key, for income or for spending. Keys keep the order in which they first appear. */
    private inline fun <K> totals(p: Period, income: Boolean, key: (Line) -> K): Map<K, Long> {
        val out = LinkedHashMap<K, Sum>()
        for (l in allIn(p)) if (!l.pending && l.isIncome == income) out.getOrPut(key(l)) { Sum() }.let { it.value = MoneyMath.add(it.value, if (income) l.income else l.spend) }
        return out.mapValues { it.value.value }
    }

    fun spend(p: Period): Long = total(p) { it.spend }
    fun income(p: Period): Long = total(p) { it.income }

    /** An entry here puts money aside. Paying a debt faster belongs to the same share of a plan, but nothing is saved by it. */
    fun isSaving(categoryId: Long?): Boolean = category(categoryId)?.let { c -> c.kind == CategoryKind.EXPENSE && c.bucket == Bucket.SAVINGS && listOfNotNull(c, category(topLevel(categoryId))).none { DEBT.containsMatchIn(it.name) } } == true
    fun savedEntries(p: Period): Long = total(p) { if (isSaving(it.categoryId)) it.spend else 0L }

    /**
     * What was saved in [p], and the only place that says so: transfers into savings accounts, what was given to goals, and entries
     * of savings categories, less what was taken out again. Income that is merely not spent yet is [unspent].
     */
    fun saved(p: Period): Long = MoneyMath.add(savedEntries(p), MoneyMath.sum(moved.entries.filter { it.key in p }.map { it.value }))
    /** Spending without what was put aside. */
    fun expenses(p: Period): Long = MoneyMath.sub(spend(p), savedEntries(p))
    /** Income that was neither spent nor saved. Below zero, money from before was used. */
    fun unspent(p: Period): Long = income(p) - expenses(p) - saved(p)
    /** Everything that is not used up, whether it was put aside or not. */
    fun kept(p: Period): Long = income(p) - expenses(p)
    fun savingsRateBps(p: Period): Long? = income(p).let { i -> if (i <= 0) null else MoneyMath.ratioBps(saved(p), i) }
    val savesAnything: Boolean by lazy { moved.isNotEmpty() || lines.any { isSaving(it.categoryId) } }

    /** Needs, wants and the share for later, which is what was saved and what went into debts faster than it had to. */
    fun shares(p: Period): Map<Bucket, Long> = byBucket(p).let { b -> b + (Bucket.SAVINGS to maxOf(0L, saved(p)) + extraDebt(p)) }
    fun extraDebt(p: Period): Long = maxOf(0L, (byBucket(p)[Bucket.SAVINGS] ?: 0L) - savedEntries(p))
    private fun isDebt(categoryId: Long?): Boolean = category(categoryId)?.kind == CategoryKind.EXPENSE && listOfNotNull(category(categoryId), category(topLevel(categoryId))).any { DEBT.containsMatchIn(it.name) }
    /** Entries that paid something back, by the entry they belong to. */
    fun debtEntries(p: Period): Map<Long, Long> = linesIn(p).filter { !it.isIncome && isDebt(it.categoryId) }.groupBy { it.transactionId }.mapValues { (_, l) -> l.sumOf { it.spend } }

    fun spendIn(p: Period, categoryIds: Collection<Long>): Long {
        val wanted = categoryIds.toSet()
        return total(p) { if (wanted.isEmpty() || it.categoryId in wanted || topLevel(it.categoryId) in wanted) it.spend else 0L }
    }

    /** Spending by category, without what was put aside. Together it is [expenses]. */
    fun spentBy(p: Period, previous: Period? = null): List<CategoryTotal> = byCategory(p, previous).filter { !isSaving(it.categoryId) }
    fun byCategory(p: Period, previous: Period? = null, income: Boolean = false): List<CategoryTotal> {
        val before = previous?.let { x -> totals(x, income) { topLevel(it.categoryId) } }.orEmpty()
        return totals(p, income) { topLevel(it.categoryId) }.filterValues { it != 0L }.map { (id, total) ->
            val c = category(id)
            CategoryTotal(id, c?.name ?: UNCATEGORIZED, c?.color ?: 0, total, before[id] ?: 0L)
        }.sortedByDescending { it.total }
    }

    /** What is inside each category. Entries on the category itself come last, under its own name. */
    fun bySubcategory(p: Period, previous: Period? = null): Map<Long, List<CategoryTotal>> {
        val before = previous?.let { x -> totals(x, income = false) { it.categoryId } }.orEmpty()
        return totals(p, income = false) { it.categoryId }.filterValues { it != 0L }.entries.mapNotNull { (id, total) -> category(id)?.let { c -> CategoryTotal(id, c.name, c.color, total, before[id] ?: 0L) } }
            .groupBy { topLevel(it.categoryId)!! }.filterValues { l -> l.any { topLevel(it.categoryId) != it.categoryId } }
            .mapValues { (top, l) -> l.sortedWith(compareBy<CategoryTotal> { it.categoryId == top }.thenByDescending { it.total }) }
    }

    fun byBucket(p: Period): Map<Bucket, Long> = totals(p, income = false) { category(it.categoryId)?.bucket ?: Bucket.WANTS }
    fun perDay(p: Period): Map<CalendarDate, Long> = totals(p, income = false) { it.date }
    fun incomePerDay(p: Period): Map<CalendarDate, Long> = totals(p, income = true) { it.date }
    fun byWeekday(p: Period): Map<Weekday, Long> = totals(p, income = false) { it.date.weekday }

    /** The latest day up to [day] with spending, or null. */
    fun lastSpendDay(day: CalendarDate): CalendarDate? {
        val first = earliest?.takeIf { it <= day } ?: return null
        val block = allIn(Period(first, day))
        return if (newestFirst) block.firstOrNull { !it.isIncome && !it.pending }?.date else block.filter { !it.isIncome && !it.pending }.maxOfOrNull { it.date }
    }

    /** Spending per 3-hour block (8 values). [offsetMillis] is the device's current zone offset. */
    fun byTimeOfDay(p: Period, offsetMillis: Long): List<Long> {
        val out = LongArray(8)
        for (it in allIn(p)) if (!it.isIncome && !it.pending) {
            val hour = ((it.utcMillis + offsetMillis).mod(86_400_000L) / 3_600_000L).toInt()
            out[hour / 3] = MoneyMath.add(out[hour / 3], it.spend)
        }
        return out.toList()
    }

    private class Merchant {
        var payee = ""
        var total = 0L
        var visits = 0
        var lastId: Long? = null
    }

    /**
     * Single expenses far above what is usual in their category: at least three times the median of the last half year,
     * where five or more entries say what usual is. Bills are left out, because their amount is known beforehand.
     */
    fun outliers(p: Period, limit: Int = 5): List<Outlier> {
        fun entries(q: Period): List<Outlier> = linesIn(q).filter { !it.isIncome && !it.bill }.groupBy { it.transactionId to it.categoryId }.map { (key, l) -> Outlier(key.first, l[0].date, l[0].payee, key.second, l.sumOf { it.spend }, 0) }.filter { it.amount > 0 }
        val usual = entries(Period(p.end.plusDays(-182), p.end)).groupBy { it.categoryId }.filterValues { it.size >= 5 }.mapValues { (_, l) -> StatsMath.median(l.map { it.amount }) }
        return entries(p).mapNotNull { x -> usual[x.categoryId]?.takeIf { it > 0 && x.amount >= MoneyMath.mulDiv(it, 3, 1) }?.let { x.copy(usual = it) } }.sortedByDescending { it.amount }.take(limit)
    }

    fun merchants(p: Period): List<MerchantTotal> {
        val byName = LinkedHashMap<String, Merchant>()
        // Names repeat a lot, so each spelling is normalised once.
        val bySpelling = HashMap<String, Merchant>()
        for (l in allIn(p)) {
            if (l.isIncome || l.pending || l.payee.isBlank()) continue
            val m = bySpelling.getOrPut(l.payee) { byName.getOrPut(l.payee.trim().lowercase()) { Merchant() } }
            m.payee = l.payee
            m.total = MoneyMath.add(m.total, l.spend)
            // The parts of a split entry follow each other and count as one visit.
            if (m.lastId != l.transactionId) m.visits++
            m.lastId = l.transactionId
        }
        return byName.values.map { MerchantTotal(it.payee.trim(), it.total, it.visits) }.sortedByDescending { it.total }
    }

    /** The last [count] calendar months, oldest first, ending with the month of [today]. */
    fun months(today: CalendarDate, count: Int): List<MonthTotals> = (count - 1 downTo 0).map { back ->
        val m = TimeRanges.monthOf(today.withDayClamped(1).plusMonths(-back))
        MonthTotals(m, income(m), spend(m), byCategory(m).associate { it.categoryId to it.total })
    }

    private fun isTax(categoryId: Long?): Boolean = listOfNotNull(category(categoryId), category(topLevel(categoryId))).any { TAX.containsMatchIn(it.name) }

    /** Income sources to taxes, bills, the largest categories, what was saved and what is left. Every amount appears in one place only. */
    fun sankey(p: Period, maxTargets: Int = 6): Sankey {
        val income = byCategory(p, income = true).map { Flow(it.name, "", it.total, it.color, it.categoryId) }
        // Taxes win over bills: a scheduled tax payment is still a tax.
        val groups = totals(p, income = false) { if (isSaving(it.categoryId)) SAVED to null else if (isTax(it.categoryId)) TAXES to null else if (it.bill) BILLS to null else "" to topLevel(it.categoryId) }.filter { (k, v) -> v > 0 && k.first != SAVED }
        val fixed = listOf(TAXES, BILLS).mapNotNull { name -> groups[name to null]?.let { Flow("", name, it, 0) } }
        val spend = groups.filterKeys { it.first.isEmpty() }.map { (k, total) -> category(k.second).let { Flow("", it?.name ?: UNCATEGORIZED, total, it?.color ?: 0, k.second ?: 0L) } }.sortedByDescending { it.amount }
        val rest = spend.drop(maxTargets).sumOf { it.amount }
        val totalIn = income.sumOf { it.amount }
        val saved = saved(p)
        val left = totalIn - groups.values.sum() - saved
        val targets = ArrayList(fixed + spend.take(maxTargets))
        if (rest > 0) targets += Flow("", OTHER, rest, 0)
        val sources = ArrayList(income)
        if (saved > 0) targets += Flow("", SAVED, saved, 0) else if (saved < 0) sources += Flow(FROM_SAVINGS, "", -saved, 0)
        if (left > 0) targets += Flow("", LEFT, left, 0) else if (left < 0) sources += Flow(FROM_BEFORE, "", -left, 0)
        return Sankey(sources, targets, targets.sumOf { it.amount })
    }

    /** Average monthly spending on needs over the last [months] full months that have data. */
    fun averageEssential(today: CalendarDate, months: Int = 3): Long = averageOverMonths(today, months) { p -> byBucket(p)[Bucket.NEEDS] ?: 0L }
    fun averageSpend(today: CalendarDate, months: Int = 3): Long = averageOverMonths(today, months, ::spend)
    fun averageIncome(today: CalendarDate, months: Int = 3): Long = averageOverMonths(today, months) { income(it) - opened(it) }

    private fun averageOverMonths(today: CalendarDate, months: Int, value: (Period) -> Long): Long {
        val first = earliest ?: return 0L
        // A month that began more than a week before the first entry is not a full month.
        val full = (1..months).map { TimeRanges.monthOf(today.withDayClamped(1).plusMonths(-it)) }.filter { it.start.plusDays(6) >= first }
        if (full.isNotEmpty()) return StatsMath.mean(full.map(value))
        val recent = Period(maxOf(minOf(first, today), today.plusDays(-29)), today)
        // With only a few days of entries, scaling up would guess too much.
        return if (recent.days < 7) value(recent) else MoneyMath.mulDiv(value(recent), 30, recent.days.toLong())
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
        /** Where starting balances are counted. No category of the ledger has this id. */
        const val OPENING = -1L
        const val STARTING = "Starting balance"
        const val OTHER = "Other"
        const val SAVED = "Saved"
        const val FROM_SAVINGS = "From savings"
        /** Income that is still there. */
        const val LEFT = "Left over"
        const val FROM_BEFORE = "Money from before"
        private val DEBT = Regex("\\b(?:debts?|loans?)\\b|\\bدين|ديون|قرض|قروض|قەرز", RegexOption.IGNORE_CASE)
        const val TAXES = "Taxes"
        const val BILLS = "Bills"
        private val TAX = Regex("\\btax(es)?\\b|ضريبة|ضرائب", RegexOption.IGNORE_CASE)
    }
}

object BudgetPlanner {
    data class BudgetView(val budget: Budget, val status: BudgetStatus)

    /**
     * The budgets that can be added up without counting money twice. One for all spending already contains the rest,
     * and one for a category contains those for its parts.
     */
    fun apart(views: List<BudgetView>, categories: List<Category>): List<BudgetView> {
        views.filter { it.budget.categoryIds.isEmpty() }.maxByOrNull { it.status.available }?.let { return listOf(it) }
        val parent = categories.associate { it.id to it.parentId }
        val out = ArrayList<BudgetView>()
        // The one that covers most comes first, so the smaller ones inside it are the ones left out.
        for (v in views.sortedByDescending { v -> v.budget.categoryIds.count { parent[it] == null } }) {
            val taken = out.flatMapTo(HashSet()) { it.budget.categoryIds }
            if (v.budget.categoryIds.none { it in taken || parent[it] in taken }) out += v
        }
        return out
    }

    /** What a percentage limit is a share of: the income that came and is still expected, or that of an ordinary month before the first one arrives. */
    fun incomeFor(expected: Long, analytics: Analytics, today: CalendarDate): Long = if (expected > 0) expected else maxOf(0L, analytics.averageIncome(today))

    /** [income] is what a percentage is taken of in [period]. The periods before it use the income they really had. */
    fun view(budget: Budget, analytics: Analytics, cycle: BudgetCycle, period: Period, today: CalendarDate, adjustments: Map<CalendarDate, Long> = emptyMap(), saved: ((Period) -> Long)? = null, income: Long = 0): BudgetView {
        /** For the savings category, money moved into savings fulfils the plan just as a payment would. */
        fun used(p: Period) = MoneyMath.add(analytics.spendIn(p, budget.categoryIds), maxOf(0L, saved?.invoke(p) ?: 0L))
        /** The limit of one period, less what was moved out of it into a goal. */
        fun base(p: Period): Long = budget.shareBps?.let { share -> (if (p == period) income else analytics.income(p)).takeIf { it > 0 }?.let { MoneyMath.percentOf(it, share) } } ?: budget.limit
        fun limitIn(p: Period) = MoneyMath.add(base(p), adjustments.entries.sumOf { (day, amount) -> if (day in p) amount else 0L })
        val history = ArrayList<Pair<Long, Long>>()
        // Without rollover nothing is carried over, so the past does not matter.
        if (budget.rollover != RolloverMode.NONE) {
            var p = cycle.periodContaining(budget.startDate)
            while (p.end < period.start) {
                history += limitIn(p) to used(p)
                p = cycle.next(p)
            }
        }
        val carried = BudgetMath.carryThrough(history, budget.rollover)
        val status = BudgetMath.status(limitIn(period), carried, used(period), period, today)
        // Saving more than planned is nothing to warn about.
        return BudgetView(if (budget.shareBps == null) budget else budget.copy(limit = base(period)), if (saved == null) status else status.copy(level = BudgetLevel.OK))
    }
}

object SafeToSpendPlanner {
    /**
     * Safe to spend starts with the money that is there: [atHand], the balances of the everyday accounts. It makes no difference
     * whether it was typed as a starting balance, written down as income, or is left over from last month. What still has to be
     * paid before [nextSalary] and what is still to be put aside is taken off. A salary that has not arrived is not counted.
     *
     * [savingsPlan] is what should be saved in this period, [moved] what already was and [funded] what already went into funds for
     * coming bills. [aside] is money in these accounts that belongs to a goal, by goal. Without [atHand] the entries decide.
     */
    fun compute(
        analytics: Analytics,
        accounts: List<Account>,
        recurring: List<RecurringItem>,
        goals: List<Goal>,
        period: Period,
        today: CalendarDate,
        savingsPlan: Long = 0,
        moved: Long = 0,
        toBase: (Long, Long) -> Long = { _, amount -> amount },
        atHand: Long? = null,
        nextSalary: CalendarDate = period.end.plusDays(1),
        funded: Long = 0,
        aside: Map<Long, Long> = emptyMap(),
    ): SafeToSpend {
        val blocked = accounts.filter { !it.includeInSafeToSpend }.map { it.id }.toSet()
        val inPeriod = analytics.forSafeToSpend(period)
        val counted = recurring.filter { it.active && it.accountId !in blocked && it.type != TxType.TRANSFER && analytics.category(it.categoryId)?.includeInSafeToSpend != false }
        fun ahead(r: RecurringItem, end: CalendarDate): List<Pair<RecurringItem, Long>> {
            val from = maxOf(r.nextDate, period.start)
            return if (from > end) emptyList() else r.recurrence.occurrencesIn(Period(from, end)).map { r to toBase(r.accountId, r.amount) }
        }
        // On the payday itself, what is due that day is still paid from this money.
        val last = maxOf(today, nextSalary.plusDays(-1))
        val upcoming = counted.filter { it.type == TxType.EXPENSE }.flatMap { ahead(it, last) }
        val spentLines = inPeriod.filter { !it.pending }
        // In the period a bill is due, its fund pays for it: only what the fund does not cover is taken from the rest.
        val (dueFunds, savingFunds) = goals.filter { it.kind == GoalKind.SINKING_FUND }.partition { it.due != null && it.due in period }
        var upcomingCovered = 0L
        var spentCovered = 0L
        var released = 0L
        for (f in dueFunds) {
            val bill = upcoming.filter { it.first.name.equals(f.name, true) }.sumOf { it.second }
            val paid = spentLines.filter { it.payee.equals(f.name, true) }.sumOf { it.spend }
            val fromAhead = minOf(f.saved, bill)
            upcomingCovered += fromAhead
            val used = minOf(f.saved - fromAhead, maxOf(0L, paid))
            spentCovered += used
            released += minOf(used, aside[f.id] ?: 0L)
        }
        val bills = upcoming.sumOf { it.second } + analytics.waiting(last).sumOf { it.spend } - upcomingCovered
        // A due fund without a matching bill still needs the rest of its target.
        val sinking = savingFunds.sumOf { monthlyFor(it, today) } + dueFunds.filter { f -> upcoming.none { it.first.name.equals(f.name, true) } && spentLines.none { it.payee.equals(f.name, true) } }.sumOf { monthlyFor(it, today) }
        val savings = goals.filter { it.kind != GoalKind.SINKING_FUND }.sumOf { monthlyFor(it, today) }
        val funds = perPeriod(sinking, period)
        val planned = maxOf(perPeriod(savings, period), savingsPlan)
        return SafeToSpendMath.compute(
            SafeToSpendInput(
                atHand = atHand ?: MoneyMath.add(analytics.left(today), spentCovered),
                upcomingBills = bills,
                // What was put aside has left these accounts already, so only the rest of the plan is taken off.
                savingsToGo = maxOf(0L, planned - maxOf(0L, moved)),
                fundsToGo = maxOf(0L, funds - maxOf(0L, funded)),
                promised = maxOf(0L, MoneyMath.sum(aside.values) - released),
                // What came in and what is still scheduled: limits that are a part of the income need both.
                // A starting balance only stands in for an income while there is none: 20% of the salary is not 20% of everything somebody owns.
                income = (counted.filter { it.type == TxType.INCOME }.flatMap { ahead(it, period.end) }.sumOf { it.second } + inPeriod.filter { it.categoryId != Analytics.OPENING }.sumOf { it.income }).takeIf { it > 0 } ?: inPeriod.sumOf { it.income },
                goalContributions = maxOf(planned, moved),
                sinkingFunds = funds,
                spent = spentLines.sumOf { it.spend } - spentCovered,
                spentToday = spentLines.filter { it.date == today }.sumOf { it.spend },
            ),
            nextSalary, today,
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
                out += Finding(Finding.Kind.DUPLICATE, Msg("%1 charged you %2 times on %3, %4 each time. This may be a duplicate.", Arg.Text(v[0].payee), Arg.Count(v.size.toLong()), Arg.Day(v[0].date), Arg.Money(-v[0].amount, v[0].currency)), v.map { it.id }, 3)
            }

        for (s in detectSubscriptions(expenses, today)) {
            val before = StatsMath.median(s.charges.dropLast(1).map { -it.amount })
            val last = -s.charges.last().amount
            val change = MoneyMath.deltaBps(last, before)
            if (change != null && change >= HIKE_BPS) {
                out += Finding(Finding.Kind.PRICE_HIKE, Msg("%1 went up from %2 to %3 (%4).", Arg.Text(s.payee), Arg.Money(before, s.currency), Arg.Money(last, s.currency), Arg.Percent(change)), listOf(s.charges.last().id), 2)
            } else {
                // Small steps that never look like a jump, but add up over half a year or more.
                val first = s.charges.first().let { -it.amount }
                val drift = MoneyMath.deltaBps(last, first)
                if (drift != null && drift >= HIKE_BPS && s.charges.first().date.daysUntil(s.charges.last().date) >= 150) {
                    out += Finding(Finding.Kind.PRICE_HIKE, Msg("%1 has crept up from %2 to %3 since %4.", Arg.Text(s.payee), Arg.Money(first, s.currency), Arg.Money(last, s.currency), Arg.Day(s.charges.first().date)), listOf(s.charges.last().id), 1)
                }
            }
            if (knownRecurring.none { it.name.equals(s.payee, true) }) {
                out += Finding(Finding.Kind.NEW_SUBSCRIPTION, Msg("%1 repeats every month at about %2. Track it as a subscription?", Arg.Text(s.payee), Arg.Money(before, s.currency)), s.charges.map { it.id }, 0)
            }
        }

        val previous = (1..3).runningFold(period) { p, _ -> cycle.previous(p) }.drop(1).filter { p -> analytics.earliest?.let { it <= p.start } == true }
        val earlier = previous.map { p -> analytics.byCategory(p).associate { it.categoryId to it.total } }
        if (previous.size >= 2) for (t in analytics.byCategory(period)) {
            val usual = StatsMath.mean(earlier.map { it[t.categoryId] ?: 0L })
            val over = MoneyMath.deltaBps(t.total, usual) ?: continue
            if (usual > 0 && over >= SPIKE_BPS) out += Finding(Finding.Kind.SPIKE, Msg("%1 is %2 above your usual %3.", Arg.Term(t.name), Arg.Percent(over), Arg.Money(usual)), severity = 2)
        }

        transactions.filter { it.status == TxStatus.PENDING && it.type != TxType.TRANSFER && it.date <= today.plusDays(-14) }.forEach {
            out += Finding(Finding.Kind.STALE_PENDING, Msg("%1 has been pending since %2.", Arg.Text(it.payee.ifBlank { it.note }.ifBlank { "#${it.id}" }), Arg.Day(it.date)), listOf(it.id), 1)
        }

        val history = analytics.months(today.withDayClamped(1).plusDays(-1), 12).dropWhile { it.income == 0L && it.spend == 0L }
        app.mizan.core.math.CreepMath.lifestyleCreepBps(history.map { it.income }, history.map { it.spend })?.let { creep ->
            if (creep >= 1_000) out += Finding(Finding.Kind.CREEP, Msg("Your spending is growing faster than your income: the gap is %1 over the last %2 months.", Arg.Percent(creep), Arg.Count(history.size.toLong())), severity = 2)
        }
        return out.sortedByDescending { it.severity }
    }

    data class Subscription(val payee: String, val currency: String, val charges: List<Transaction>, val nextExpected: CalendarDate, val frequency: Frequency = Frequency.MONTHLY) {
        fun toRecurring(): RecurringItem = charges.last().let { t ->
            RecurringItem(
                name = payee, type = TxType.EXPENSE, amount = -t.amount, accountId = t.accountId, categoryId = t.categoryId,
                recurrence = Recurrence(frequency, 1, t.date), nextDate = nextExpected, subscription = true,
            )
        }
    }

    /** Regular charges from one payee with similar amounts: four or more weekly, three or more monthly, two or more yearly. */
    fun detectSubscriptions(expenses: List<Transaction>, today: CalendarDate): List<Subscription> {
        val names = HashMap<String, String>()
        fun key(t: Transaction) = names.getOrPut(t.payee) { t.payee.trim().lowercase() } to t.currency
        val candidates = expenses.filter { it.type == TxType.EXPENSE && it.payee.isNotBlank() }
        // Weekly and monthly payees had a charge lately. A yearly one has only a few in the whole history.
        val recent = today.plusDays(-45)
        val active = candidates.filter { it.date >= recent }.mapTo(HashSet(), ::key)
        val count = HashMap<Pair<String, String>, Int>()
        for (t in candidates) key(t).let { count[it] = (count[it] ?: 0) + 1 }
        return candidates.filter { t -> key(t).let { it in active || count.getValue(it) in 2..6 } }.groupBy(::key).mapNotNull { (k, v) -> subscription(v, k in active, today) }
    }

    private fun subscription(charges: List<Transaction>, recent: Boolean, today: CalendarDate): Subscription? {
        if (charges.size < 2) return null
        // An everyday shop has many charges within a month. That is cheaper to see than to sort.
        val last = charges.maxOf { it.date }
        if (charges.count { it.date > last.plusDays(-26) } > 4) return null
        val s = charges.sortedBy { it.date }.takeLast(12)
        val low = s.minOf { -it.amount }
        val high = s.maxOf { -it.amount }
        if (low <= 0 || high > low * 2) return null
        val gaps = s.zipWithNext { a, b -> a.date.daysUntil(b.date) }
        val frequency = when {
            recent && s.size >= 4 && gaps.all { it in 6..8 } -> Frequency.WEEKLY
            recent && s.size >= 3 && gaps.all { it in 26..35 } -> Frequency.MONTHLY
            gaps.all { it in 355..376 } && last > today.plusDays(-380) -> Frequency.YEARLY
            else -> return null
        }
        val next = when (frequency) { Frequency.WEEKLY -> last.plusDays(7); Frequency.YEARLY -> last.plusMonths(12); else -> last.plusMonths(1) }
        return Subscription(s.last().payee.trim(), s.last().currency, s, next, frequency)
    }
}

object NetWorth {
    /** Month-end net worth for up to [months] months, oldest first, walked backwards from the net worth [now]. */
    fun history(now: Long, accounts: List<Account>, transactions: List<Transaction>, today: CalendarDate, months: Int = 60): List<Long> {
        val counted = accounts.filter { it.includeInNetWorth }.map { it.id }.toSet()
        val changes = HashMap<Int, Long>()
        var month = TimeRanges.monthOf(today)
        var index = today.year * 12 + today.month
        for (t in transactions) {
            if (t.accountId !in counted) continue
            // Neighbours are nearly always in the same month, so the calendar is rarely consulted.
            if (t.date !in month) { month = TimeRanges.monthOf(t.date); index = t.date.year * 12 + t.date.month }
            changes[index] = (changes[index] ?: 0L) + t.baseAmount
        }
        val current = today.year * 12 + today.month
        val first = changes.keys.minOrNull() ?: current
        val out = ArrayList<Long>()
        var value = now
        for (m in current downTo maxOf(first - 1, current - months + 1)) { out += value; value -= changes[m] ?: 0L }
        return out.reversed()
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
