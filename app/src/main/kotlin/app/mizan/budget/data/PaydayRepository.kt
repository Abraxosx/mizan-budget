package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.core.domain.EntryDraft
import app.mizan.core.data.BulkEdit
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Installment
import app.mizan.core.domain.PaydayStep
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate

/** The salary, and everything that was chosen to happen with it, as one step that can also be taken back as one. */
class PaydayRepository(private val db: MizanDatabase, private val ledger: RoomLedgerRepository, private val planning: RoomPlanningRepository, private val together: RoomTogetherRepository, private val debts: DebtRepository) {
    class Done internal constructor(internal val entries: List<Long>, internal val confirmed: Set<Long>, internal val bills: List<RecurringItem>, internal val parts: List<Pair<Installment, Long>>, internal val rounds: List<Pair<SavingsCircle, Long>>, internal val saved: RoomPlanningRepository.Saved?, internal val debts: List<Long> = emptyList()) { /** The entry that was written, when it was one thing. */ val entry: Long? get() = entries.singleOrNull() ?: parts.singleOrNull()?.second ?: rounds.singleOrNull()?.second ?: debts.singleOrNull() ?: confirmed.singleOrNull() }

    /** [toBase] turns an amount of an account into the main currency. Either all of it happens or nothing. */
    suspend fun run(salary: EntryDraft?, steps: List<PaydayStep>, savingsName: String, s: FinanceState, today: CalendarDate, now: Long): Done = db.withTransaction {
        val confirmed = LinkedHashSet<Long>(); val entries = ArrayList<Long>(); val bills = ArrayList<RecurringItem>(); val parts = ArrayList<Pair<Installment, Long>>(); val rounds = ArrayList<Pair<SavingsCircle, Long>>(); val owed = ArrayList<Long>()
        var saved: RoomPlanningRepository.Saved? = null
        if (salary != null) entries += ledger.save(salary)
        for (x in steps) {
            val id = x.key.drop(1).toLongOrNull()
            when (x.kind) {
                PaydayStep.Kind.WAITING -> id?.let { confirmed += it }
                PaydayStep.Kind.BILL -> {
                    // As it is stored, not as it is shown: a guess must not become the price.
                    val r = id?.let { db.planning().recurringNow(it) }?.toDomain() ?: throw LedgerException("This no longer exists.")
                    entries += ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = x.accountId, amount = x.amount, date = today, utcMillis = now, categoryId = r.categoryId, payee = r.name, note = r.note, status = TxStatus.CLEARED, source = TxSource.RECURRING, recurringId = r.id))
                    bills += r
                    val next = r.recurrence.nextOnOrAfter(maxOf(r.nextDate, today.plusDays(-31)).plusDays(1))
                    // A subscription runs until its end day, also after the last payment.
                    val rest = if (next == null && r.subscription) r.recurrence.copy(until = null).nextOnOrAfter(r.nextDate.plusDays(1)) else null
                    planning.saveRecurring(r.copy(nextDate = next ?: rest ?: r.nextDate, active = next != null || rest != null))
                }
                PaydayStep.Kind.INSTALLMENT -> s.installments.firstOrNull { it.id == id }?.let { parts += it to together.payInstallment(it.id, today, now, x.accountId) }
                PaydayStep.Kind.CIRCLE -> s.circles.firstOrNull { it.id == id }?.let { rounds += it to together.payCircle(it.id, today, now, x.accountId) }
                PaydayStep.Kind.DEBT -> id?.let { debts.payDue(it, x.accountId, today, now)?.let(owed::add) }
                PaydayStep.Kind.SAVINGS -> {
                    val to = s.activeAccounts.firstOrNull { it.savings && it.id != x.accountId }?.id
                    saved = planning.putInSavings(EntryDraft(type = TxType.TRANSFER, accountId = x.accountId, toAccountId = to, amount = x.amount, date = today, utcMillis = now), null, s.context.toBase(x.accountId, x.amount), savingsName)
                }
            }
        }
        if (confirmed.isNotEmpty()) ledger.bulkEdit(confirmed, BulkEdit(status = TxStatus.CLEARED))
        Done(entries, confirmed, bills, parts, rounds, saved, owed)
    }

    suspend fun undo(d: Done) = db.withTransaction {
        d.saved?.let { planning.undoSavings(it) }
        d.rounds.asReversed().forEach { (x, e) -> together.undoCircle(x.id, e, payout = false) }
        d.parts.asReversed().forEach { (x, e) -> together.unpayInstallment(x.id, e) }
        d.bills.forEach { planning.saveRecurring(it) }
        if (d.confirmed.isNotEmpty()) ledger.bulkEdit(d.confirmed, BulkEdit(status = TxStatus.PENDING))
        if (d.entries.isNotEmpty() || d.debts.isNotEmpty()) ledger.trashTransactions((d.entries + d.debts).toSet())
        Unit
    }
}
