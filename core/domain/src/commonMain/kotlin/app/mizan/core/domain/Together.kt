package app.mizan.core.domain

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

/** Something bought in parts: a phone, a car, a fridge. */
data class Installment(
    val id: Long = 0, val name: String, val total: Long, val count: Int, val paid: Int, val every: Recurrence, val accountId: Long, val categoryId: Long? = null, val note: String = "", val remind: Boolean = true,
) { val plan: InstallmentPlan get() = InstallmentPlan(total, count, paid, every) }

/** A savings circle (gam'eya) this person takes part in. */
data class SavingsCircle(
    val id: Long = 0, val name: String, val share: Long, val members: Int, val turn: Int, val paid: Int = 0, val received: Boolean = false, val every: Recurrence, val accountId: Long, val note: String = "", val remind: Boolean = true,
) { val plan: CirclePlan get() = CirclePlan(share, members, turn, paid, received, every) }

/** [paidEntry] is the entry that was written when this person paid back. */
data class OutingPerson(val name: String, val paid: Boolean = false, val paidEntry: Long? = null)

/** A bill that several people share. The first of [people] is the owner of this phone, and [payer] is the one who paid at the till. */
data class Outing(
    val id: Long = 0, val name: String, val date: CalendarDate, val currency: String, val people: List<OutingPerson>, val items: List<BillItem> = emptyList(), val tax: Long = 0, val service: Long = 0,
    val payer: Int = 0, val note: String = "", val transactionId: Long? = null, val createdAt: Long = 0,
) {
    val bill: BillSplit get() = BillMath.split(items, people.size, tax, service)
    val mine: Long get() = bill.shares[0].total
    /** What each person still has to give to the payer. */
    val owed: List<Long> get() = bill.shares.mapIndexed { i, s -> if (i == payer || people[i].paid) 0 else s.total }
    val open: Long get() = MoneyMath.sum(owed)
    val settled: Boolean get() = open == 0L && bill.open == 0L
}

/** Installments and circles as future payments, so that Safe to spend, the outlook and the assistant know about them. */
object Commitments {
    /**
     * They exist only while this runs: an id below zero is never written to the ledger. What is late still has to be paid, so it
     * counts for today.
     */
    fun scheduled(installments: List<Installment>, circles: List<SavingsCircle>, savings: Long?, today: CalendarDate): List<RecurringItem> {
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
