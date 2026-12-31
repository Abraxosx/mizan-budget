package app.mizan.core.domain

import app.mizan.core.math.BillExtras
import app.mizan.core.math.BillItem
import app.mizan.core.math.BillMath
import app.mizan.core.math.BillSplit
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.CirclePlan
import app.mizan.core.math.Frequency
import app.mizan.core.math.InstallmentPlan
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.SplitMode

/** Something bought in parts: a phone, a car, a fridge. */
data class Installment(
    val id: Long = 0, val name: String, val total: Long, val count: Int, val paid: Int, val every: Recurrence, val accountId: Long, val categoryId: Long? = null, val note: String = "", val remind: Boolean = true,
    /** The whole price in another currency. [total] is what that is today in the currency of the account. */
    val foreign: Foreign? = null,
) {
    val plan: InstallmentPlan get() = InstallmentPlan(total, count, paid, every)
    /** The plan in the currency it was agreed in. */
    val agreed: InstallmentPlan get() = foreign?.let { InstallmentPlan(it.amount, count, paid, every) } ?: plan
}

/** A savings circle (gam'eya) this person takes part in. */
data class SavingsCircle(
    val id: Long = 0, val name: String, val share: Long, val members: Int, val turn: Int, val paid: Int = 0, val received: Boolean = false, val every: Recurrence, val accountId: Long, val note: String = "", val remind: Boolean = true,
    /** The part in another currency. [share] is what that is today in the currency of the account. */
    val foreign: Foreign? = null,
) { val plan: CirclePlan get() = CirclePlan(share, members, turn, paid, received, every) }

/** One tap says for whom a whole kind of dish is not. EXEMPT pays nothing that they did not take themselves. */
enum class PersonTag { NO_ALCOHOL, VEGETARIAN, DRIVER, LATE, EXEMPT }

/** Who a dish is for, as one tap. Everybody else can still be added or taken out by hand. */
enum class TableGroup(val without: Set<PersonTag>) {
    ALL(setOf(PersonTag.EXEMPT)), DRINKS(setOf(PersonTag.EXEMPT, PersonTag.NO_ALCOHOL, PersonTag.DRIVER)), MEAT(setOf(PersonTag.EXEMPT, PersonTag.VEGETARIAN)), EARLY(setOf(PersonTag.EXEMPT, PersonTag.LATE))
}

/**
 * [put] is what this person gave at the till; the main payer covers the rest and needs none. [fixed] is a share that was set by hand.
 * [paid] and [paidEntry] come from bills made before partial payments existed, and mean "everything".
 */
data class OutingPerson(val name: String, val paid: Boolean = false, val paidEntry: Long? = null, val tags: Set<PersonTag> = emptySet(), val fixed: Long? = null, val put: Long = 0, val uid: String = "")

/** Money that went from one person to another afterwards. [entry] is what was written into the ledger of this phone for it. */
data class OutingPayment(val from: Int, val to: Int, val amount: Long, val date: CalendarDate, val entry: Long? = null, val uid: String = "")

/** Things on a bill that should be looked at before anybody pays. */
data class BillCheck(val untaken: List<Int>, val overdrawn: List<Int>, val doubles: List<Int>, val missing: Long) {
    val fine: Boolean get() = untaken.isEmpty() && overdrawn.isEmpty() && missing == 0L
}

/**
 * A bill that several people share. The first of [people] is the owner of this phone, and [payer] is the one who paid at the till,
 * or most of it. [printed] is the total on the paper, when it was read, to notice a line that was missed.
 */
data class Outing(
    val id: Long = 0, val name: String, val date: CalendarDate, val currency: String, val people: List<OutingPerson>, val items: List<BillItem> = emptyList(), val tax: Long = 0, val service: Long = 0,
    val payer: Int = 0, val note: String = "", val transactionId: Long? = null, val createdAt: Long = 0, val tip: Long = 0, val fees: Long = 0, val discount: Long = 0, val roundTo: Long = 0, val cap: Long = 0,
    val printed: Long? = null, val payments: List<OutingPayment> = emptyList(), val spaceId: String? = null,
) {
    val extras: BillExtras get() = BillExtras(tax, service, tip, fees, discount)
    val exempt: Set<Int> get() = people.indices.filter { PersonTag.EXEMPT in people[it].tags }.toSet()
    val bill: BillSplit by lazy { BillMath.rounded(BillMath.split(items, people.size, extras, exempt, people.withIndex().mapNotNull { (i, p) -> p.fixed?.let { i to it } }.toMap()), roundTo, payer) }
    val mine: Long get() = bill.shares[0].total

    /** What each one gave at the till. The main payer covers whatever the others did not. */
    val puts: List<Long> get() { val others = MoneyMath.sum(people.filterIndexed { i, _ -> i != payer }.map { it.put }); return people.mapIndexed { i, p -> if (i == payer) MoneyMath.sub(bill.total, others) else p.put } }

    /** Above zero gets money back. What nobody has taken yet is not anybody's debt, so the main payer waits with it. */
    val balances: List<Long> get() {
        val out = puts.mapIndexed { i, x -> MoneyMath.sub(x, bill.shares[i].total) }.toMutableList()
        out[payer] = MoneyMath.sub(out[payer], bill.open)
        payments.filter { it.from in out.indices && it.to in out.indices }.forEach { out[it.from] = MoneyMath.add(out[it.from], it.amount); out[it.to] = MoneyMath.sub(out[it.to], it.amount) }
        people.forEachIndexed { i, p -> if (p.paid && i != payer && out[i] < 0) { out[payer] = MoneyMath.add(out[payer], out[i]); out[i] = 0 } }
        return out
    }
    /** Who pays whom, in as few payments as possible. */
    val plan: List<Settlement> get() = SplitMath.settle(balances)
    /** What each person still has to give to somebody. */
    val owed: List<Long> get() = balances.map { maxOf(0L, -it) }
    val open: Long get() = MoneyMath.sum(owed)
    val settled: Boolean get() = open == 0L && bill.open == 0L
    /** What the owner of this phone still gets back. */
    val toMe: Long get() = maxOf(0L, balances[0])
    /** How much of the limit is used, in hundredths of a percent, or null without one. */
    val capUsed: Long? get() = if (cap > 0) MoneyMath.ratioBps(bill.total, cap) else null

    fun check(): BillCheck = BillCheck(
        untaken = items.indices.filter { items[it].total > 0 && BillMath.parts(items[it], people.size).second > 0 },
        overdrawn = items.indices.filter { i -> val x = items[i]; val sum = MoneyMath.sum(x.parts.values); when (x.mode) { SplitMode.PIECES -> sum > x.quantity * BillItem.PIECE; SplitMode.PERCENT -> sum > BillItem.WHOLE; SplitMode.AMOUNTS -> sum > x.total; else -> false } },
        doubles = items.indices.filter { i -> (0 until i).any { items[it].name.equals(items[i].name, true) && items[it].price == items[i].price && items[it].quantity == items[i].quantity } },
        missing = printed?.let { MoneyMath.sub(it, bill.total) } ?: 0L,
    )

    /** Whoever fits [g] shares the line evenly. */
    fun give(item: Int, g: TableGroup): Outing = change(item) { it.copy(mode = SplitMode.EQUAL, parts = emptyMap(), eaters = people.indices.filter { i -> people[i].tags.none { t -> t in g.without } }.toSet()) }
    fun change(item: Int, how: (BillItem) -> BillItem): Outing = copy(items = items.mapIndexed { i, x -> if (i == item) how(x) else x })

    /** One tap on a name: has it, or does not have it. In a line by pieces it is one piece more. */
    fun toggle(item: Int, person: Int): Outing = change(item) { x ->
        if (x.mode == SplitMode.EQUAL) x.copy(eaters = if (person in x.eaters) x.eaters - person else x.eaters + person)
        else x.copy(parts = if (person in x.who) x.parts - person else x.parts + (person to when (x.mode) { SplitMode.PIECES -> BillItem.PIECE; SplitMode.WEIGHTS -> 1L; else -> maxOf(0L, BillMath.parts(x, people.size).second.let { rest -> if (x.mode == SplitMode.PERCENT) BillItem.WHOLE - MoneyMath.sum(x.parts.values) else rest }) }))
    }

    /** What only this person had. It is open once they are gone. */
    fun onlyBy(person: Int): List<Int> = items.indices.filter { items[it].who == setOf(person) }

    /** Everything is divided anew without this person. Their money at the till is covered by the main payer, their payments fall away. */
    fun without(person: Int): Outing {
        require(person in 1..people.lastIndex)
        fun up(i: Int) = if (i > person) i - 1 else i
        return copy(
            people = people.filterIndexed { i, _ -> i != person }, items = items.map { it.without(person) }, payer = if (payer == person) 0 else up(payer),
            payments = payments.filter { it.from != person && it.to != person }.map { it.copy(from = up(it.from), to = up(it.to)) },
        )
    }

    /** The bill of one person: each dish with the part of it, then the extras. */
    fun proof(person: Int): List<Pair<BillItem, Long>> = items.mapIndexedNotNull { n, x -> BillMath.parts(x, people.size, n).first[person]?.takeIf { it > 0 }?.let { x to it } }
}

/** Installments and circles as future payments, so that Safe to spend, the outlook and the assistant know about them. */
object Commitments {
    /**
     * They exist only while this runs: an id below zero is never written to the ledger. What is late still has to be paid, so it
     * counts for today.
     */
    fun scheduled(installments: List<Installment>, circles: List<SavingsCircle>, savings: Long?, today: CalendarDate, debts: List<Debt> = emptyList(), spending: Long? = null, category: Long? = null, fromBase: (Long, Long) -> Long = { _, v -> v }): List<RecurringItem> {
        val out = ArrayList<RecurringItem>()
        fun add(name: String, note: String, account: Long, category: Long?, every: Recurrence, paid: Int, count: Int, amount: (Int) -> Long) {
            var next = paid
            var late = 0L
            while (next < count && every.occurrence(next) < today) late = MoneyMath.add(late, amount(next++))
            if (late > 0) out += RecurringItem(-1L - out.size, name, TxType.EXPENSE, late, account, categoryId = category, recurrence = Recurrence(Frequency.DAILY, 1, today, today), nextDate = today, note = note)
            if (next < count) out += RecurringItem(-1L - out.size, name, TxType.EXPENSE, amount(next), account, categoryId = category, recurrence = every.copy(until = every.occurrence(count - 1)), nextDate = every.occurrence(next), note = note)
        }
        installments.filter { !it.plan.done }.forEach { x -> val parts = x.plan.parts; add(x.name, x.note, x.accountId, x.categoryId, x.every, x.paid, x.count) { parts[it] } }
        circles.forEach { x -> add(x.name, x.note, x.accountId, savings, x.every, x.paid, x.members) { x.share } }
        // [debts] are in the main currency here. One that follows an account has its payments there.
        debts.filter { !it.lent && it.balance > 0 && it.nextDue != null }.forEach { x ->
            val account = x.payAccountId ?: spending ?: return@forEach
            val step = x.installment
            val count = ((x.balance + step - 1) / step).coerceIn(1, 600).toInt()
            add(x.name, x.note, account, category, Recurrence(Frequency.MONTHLY, 1, x.nextDue!!), 0, count) { i -> fromBase(account, if (i == count - 1) MoneyMath.sub(x.balance, step * i) else step) }
        }
        return out
    }

    data class Reminder(val name: String, val amount: Long, val accountId: Long, val on: CalendarDate, val payout: Boolean, val key: String)

    /** What is due from today until [days] from now, and what is late. The key names the round, so each one is told once. */
    fun reminders(installments: List<Installment>, circles: List<SavingsCircle>, today: CalendarDate, days: Int = 2): List<Reminder> {
        val until = today.plusDays(days)
        return installments.filter { it.remind }.mapNotNull { x -> x.plan.nextDue?.takeIf { it <= until }?.let { Reminder(x.name, x.plan.nextAmount!!, x.accountId, it, false, "i${x.id}-${x.paid}") } } +
            circles.filter { it.remind }.flatMap { x ->
                listOfNotNull(
                    x.plan.nextDue?.takeIf { it <= until }?.let { Reminder(x.name, x.share, x.accountId, it, false, "c${x.id}-${x.paid}") },
                    if (!x.received && x.plan.payoutDate <= until) Reminder(x.name, x.plan.payout, x.accountId, x.plan.payoutDate, true, "p${x.id}") else null,
                )
            }
    }

    /** What all of them take each month in [period], for the summary on top of the page. */
    fun dueIn(installments: List<Installment>, circles: List<SavingsCircle>, period: Period, toBase: (Long, Long) -> Long): Long = MoneyMath.sum(
        installments.flatMap { x -> (x.paid until x.count).filter { x.every.occurrence(it) in period }.map { toBase(x.accountId, x.plan.parts[it]) } } + circles.flatMap { x -> (x.paid until x.members).filter { x.every.occurrence(it) in period }.map { toBase(x.accountId, x.share) } },
    )
}
