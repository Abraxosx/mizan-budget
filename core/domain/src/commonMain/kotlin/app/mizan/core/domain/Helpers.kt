package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Forecast
import app.mizan.core.math.ForecastMath
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.ScheduledAmount

/** One calm sentence under the amount on Home. The first thing that matters wins. */
data class DailyLine(val kind: Kind, val name: String = "", val days: Int = 0) {
    enum class Kind { NO_INCOME, OVER, DUE_TODAY, SEVERAL_TODAY, DUE_SOON, AHEAD, FINE }

    companion object {
        fun of(due: List<DueBill>, left: Long, income: Long, usedBps: Long, evenBps: Long, today: CalendarDate): DailyLine {
            val now = due.filter { it.on <= today }
            val soon = due.filter { it.on > today && today.daysUntil(it.on) <= 3 }.minByOrNull { it.on }
            // Before the first income there is no plan to be over, but a bill can be due all the same.
            val fresh = income <= 0 && usedBps == 0L
            return when {
                left < 0 && !fresh -> DailyLine(Kind.OVER)
                now.size > 1 -> DailyLine(Kind.SEVERAL_TODAY, days = now.size)
                now.isNotEmpty() -> DailyLine(Kind.DUE_TODAY, now[0].name)
                soon != null -> DailyLine(Kind.DUE_SOON, soon.name, today.daysUntil(soon.on))
                fresh -> DailyLine(Kind.NO_INCOME)
                usedBps > evenBps + 1_500 -> DailyLine(Kind.AHEAD)
                else -> DailyLine(Kind.FINE)
            }
        }
    }
}

/** What a rule would do with entries that are there already. */
object RuleTrial {
    fun draftOf(t: Transaction) = EntryDraft(id = t.id, type = t.type, accountId = t.accountId, amount = MoneyMath.abs(t.amount), date = t.date, utcMillis = t.utcMillis, categoryId = t.categoryId, payee = t.payee, note = t.note, status = t.status, scope = t.scope, taxDeductible = t.taxDeductible, excludeFromStats = t.excludeFromStats, splits = t.splits, tagIds = t.tagIds)

    /** Only entries that would really look different, the newest first. Split entries were divided by hand and stay. */
    fun changes(rule: Rule, entries: List<Transaction>): List<Pair<Transaction, EntryDraft>> = entries.filter { it.type != TxType.TRANSFER && it.type != TxType.ADJUSTMENT && it.splits.isEmpty() }.mapNotNull { t ->
        val before = draftOf(t)
        if (!RulesEngine.matches(rule, before, MoneyMath.abs(t.baseAmount))) return@mapNotNull null
        val after = RulesEngine.apply(listOf(rule.copy(enabled = true)), before, MoneyMath.abs(t.baseAmount))
        if (after == before) null else t to after
    }
}

/**
 * Money spent with a credit card is gone from its category but still in the bank. This is the part of it that belongs to the
 * bank already: what is owed, where it came from, and whether the accounts can pay it.
 */
data class CardEnvelope(val account: Account, val owed: Long, val spent: Long, val from: List<Pair<Long?, Long>>, val covered: Boolean) {
    companion object {
        fun of(accounts: List<Account>, base: Map<Long, Long>, entries: List<Transaction>, period: Period, mainOf: (Long?) -> Long?): List<CardEnvelope> {
            val cards = accounts.filter { it.type == AccountType.CARD && !it.archived && (base[it.id] ?: 0L) < 0 }
            var money = accounts.filter { it.type.liquid && it.type != AccountType.CARD && !it.savings && !it.archived }.sumOf { maxOf(0L, base[it.id] ?: 0L) }
            return cards.sortedBy { base[it.id] }.map { a ->
                val owed = -(base[a.id] ?: 0L)
                val here = entries.filter { it.accountId == a.id && it.type == TxType.EXPENSE && it.date in period }
                val from = here.flatMap { t -> if (t.splits.isEmpty()) listOf(t.categoryId to -t.baseAmount) else MoneyMath.splitByWeights(-t.baseAmount, t.splits.map { it.amount }).mapIndexed { i, v -> t.splits[i].categoryId to v } }.groupBy({ mainOf(it.first) ?: it.first }, { it.second }).map { (c, l) -> c to l.sum() }.sortedByDescending { it.second }
                CardEnvelope(a, owed, from.sumOf { it.second }, from, money >= owed).also { money = maxOf(0L, money - owed) }
            }
        }
    }
}

/** A guess for bills that cost something else every time, such as a generator in summer. */
object BillGuess {
    fun amount(x: RecurringItem, entries: List<Transaction>, today: CalendarDate): Long {
        if (x.averaging == Averaging.FIXED) return x.amount
        val paid = entries.filter { it.recurringId == x.id || it.payee.equals(x.name, true) && it.type == x.type }.filter { it.date <= today && it.amount != 0L }.sortedByDescending { it.date }
        if (x.averaging == Averaging.LAST_YEAR) {
            val then = x.nextDate.plusMonths(-12)
            paid.filter { it.date.year == then.year && it.date.month == then.month }.takeIf { it.isNotEmpty() }?.let { l -> return l.sumOf { MoneyMath.abs(it.amount) } / l.size }
        }
        val last = paid.take(3)
        return if (last.isEmpty()) x.amount else last.sumOf { MoneyMath.abs(it.amount) } / last.size
    }
}

/** Subscriptions nobody has said they still use, and what a year without them would save. */
/** What somebody usually pays for at this time of the day. Only a clear habit counts, and never a guess from two entries. */
object Habit {
    private const val AROUND = 90
    /** [past] holds the minute of the day and the category of earlier expenses. */
    fun category(past: List<Pair<Int, Long>>, minute: Int): Long? {
        val near = past.filter { (m, _) -> val d = if (m > minute) m - minute else minute - m; minOf(d, 1_440 - d) <= AROUND }
        val (id, n) = near.groupingBy { it.second }.eachCount().maxByOrNull { it.value } ?: return null
        return id.takeIf { n >= 4 && n * 2 >= near.size }
    }
}

object SubscriptionAudit {
    data class Idle(val item: RecurringItem, val yearly: Long, val lastUsed: CalendarDate?)
    const val QUARTER = 90
    fun idle(items: List<RecurringItem>, info: Map<Long, SubscriptionInfo>, today: CalendarDate, toBase: (Long, Long) -> Long = { _, a -> a }): List<Idle> =
        items.filter { it.subscription && it.active && it.type == TxType.EXPENSE }.mapNotNull { x ->
            val used = info[x.id]?.lastUsed
            // A new one gets a quarter before anybody asks.
            if ((used ?: x.recurrence.anchor).daysUntil(today) < QUARTER) null else Idle(x, toBase(x.accountId, BillInsight.yearly(x.amount, x.recurrence)), used)
        }.sortedByDescending { it.yearly }
}

/** The price of one thing over time, and where it was cheapest. A list usually carries the name of a shop or a market. */
data class PriceTrail(val points: List<PricePoint>, val best: String?, val places: List<Pair<String, Long>>) {
    val changeBps: Long? get() = if (points.size < 2) null else MoneyMath.deltaBps(points.last().price, points.first().price)

    companion object {
        fun of(name: String, unit: ShoppingUnit, history: List<ShoppingItem>, places: Map<Long, String>, today: CalendarDate): PriceTrail {
            val key = Prices.key(name, unit)
            val l = history.filter { it.boughtOn != null && (it.price ?: 0) > 0 && Prices.key(it.name, it.unit) == key }.sortedBy { it.boughtOn }
            val near = l.filter { it.boughtOn!!.daysUntil(today) <= 180 }.groupBy { places[it.listId].orEmpty().trim() }.filterKeys { it.isNotEmpty() }.map { (p, x) -> p to x.sumOf { it.price!! } / x.size }.sortedBy { it.second }
            // One place alone cannot be the best one.
            return PriceTrail(l.map { PricePoint(it.boughtOn!!, it.price!!) }, near.takeIf { it.size > 1 && it[0].second < it[1].second }?.first()?.first, near)
        }
    }
}

/** What was planned for wants and needs last period and not used. It can move to savings in one go. */
object Sweep {
    fun left(views: List<BudgetPlanner.BudgetView>, categories: List<Category>, savings: Long?): Long =
        BudgetPlanner.apart(views.filter { it.budget.categoryIds.isNotEmpty() && savings !in it.budget.categoryIds }, categories).sumOf { maxOf(0L, it.status.remaining) }
}

/** A "what if" for the next months: money that comes or goes once, and money that comes or goes every month. */
data class LifeEvent(val name: String, val once: Long = 0, val monthly: Long = 0, val afterMonths: Int = 0, /** 0 for ever. */ val months: Int = 0) {
    fun write(): String = listOf(name.replace('|', ' ').replace(';', ' ').replace('\n', ' '), once, monthly, afterMonths, months).joinToString("|")
    companion object { fun read(s: String): LifeEvent? = runCatching { val p = s.split('|'); LifeEvent(p[0], p[1].toLong(), p[2].toLong(), p[3].toInt(), p[4].toInt()) }.getOrNull() }
}

object Scenarios {
    /** The same forecast once more with [events] in it. The two curves share every other assumption. */
    fun with(o: Outlook, today: CalendarDate, start: Long, days: Int, events: List<LifeEvent>): Forecast {
        val extra = events.flatMap { e ->
            val first = today.plusMonths(e.afterMonths).let { if (it <= today) today.plusDays(1) else it }
            val once = if (e.once != 0L) listOf(ScheduledAmount(first, e.once, e.name)) else emptyList()
            val each = if (e.monthly == 0L) emptyList() else (0 until (if (e.months > 0) e.months else 1_200)).asSequence().map { first.plusMonths(it) }.takeWhile { it <= today.plusDays(days) }.map { ScheduledAmount(it, e.monthly, e.name) }.toList()
            once + each
        }
        return ForecastMath.project(start, today, days, o.scheduled + extra, o.daily)
    }
}

/** Entries that still need a category. */
fun List<Transaction>.uncategorized(): List<Transaction> = filter { it.categoryId == null && it.splits.isEmpty() && it.type == TxType.EXPENSE && !it.excludeFromStats }

/** The tools that stay in sight for somebody who wants it simple. */
object SimpleMode {
    val TOOLS = setOf("accounts", "savings", "lists", "recurring", "scan", "calculator", "budgets", "categories", "backup", "copilot", "settings", "ious", "export")
    fun shows(route: String, simple: Boolean): Boolean = !simple || route in TOOLS
}
