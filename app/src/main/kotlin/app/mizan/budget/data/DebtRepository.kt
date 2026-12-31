package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Debt
import app.mizan.core.domain.DebtPayment
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn

/**
 * Money that was borrowed and money that was lent, with what came of it. A payment moves the account, writes an entry and lowers
 * the debt in one step, or does none of it. Amounts are in the currency of the debt.
 */
class DebtRepository(private val db: MizanDatabase, private val ledger: RoomLedgerRepository, private val fx: FxRepository, private val base: Flow<String>) {
    private val dao = db.planning()

    /** Every payment of every debt, the newest first: entries and payments that were only noted. */
    val payments: Flow<List<DebtPayment>> = combine(db.links().debtLinks(), dao.debtPayments(), db.ledger().transactions(CalendarDate.of(1, 1, 1), CalendarDate.of(9999, 12, 31))) { links, noted, entries ->
        val days = entries.associate { it.tx.id to it.tx.date }
        (links.mapNotNull { l -> days[l.transactionId]?.let { DebtPayment(l.transactionId, l.refId, l.amount, it, l.transactionId, l.kind == LinkKind.LOAN.name) } } + noted.map { DebtPayment(it.id, it.debtId, it.amount, it.date, null) }).sortedByDescending { it.date }
    }.flowOn(Dispatchers.IO)

    private suspend fun currency(d: Debt) = d.currency.ifEmpty { base.first() }

    /** [amount] of the debt in the currency of the account, at today's rate. */
    private suspend fun inAccount(amount: Long, d: Debt, account: Long): Long {
        val to = db.ledger().openAccount(account)?.currency ?: throw LedgerException("Choose an account.")
        val from = currency(d)
        if (from == to) return amount
        val rate = fx.rate(from, to) ?: throw LedgerException("Add an exchange rate for this currency first.")
        return Fx.convert(amount, Currencies.of(from), Currencies.of(to), rate)
    }

    /** A new loan. With [account] the money goes in there, or comes out of it when it was lent. It is no income and no spending. */
    suspend fun open(d: Debt, account: Long?, now: Long): Opened = db.withTransaction {
        val x = d.stored()
        if (x.name.isBlank()) throw LedgerException("Give it a name.")
        if (x.balance <= 0) throw LedgerException("Enter an amount above zero.")
        if (x.aprBps < 0 || x.minimum < 0) throw LedgerException("Amounts cannot be negative.")
        val day = x.openedOn ?: Clock.today()
        val id = dao.upsertDebt(x.copy(openedOn = day).toEntity())
        val entry = account?.let { ledger.saveLinked(EntryDraft(type = if (x.lent) TxType.EXPENSE else TxType.INCOME, accountId = it, amount = inAccount(x.balance, x, it), date = day, utcMillis = now - day.daysUntil(Clock.today()) * 86_400_000L, payee = x.name, note = x.note, excludeFromStats = true), LinkKind.LOAN, id, x.balance) }
        Opened(id, entry)
    }
    class Opened(val id: Long, val entry: Long?)
    suspend fun undo(o: Opened) = db.withTransaction { o.entry?.let { ledger.trashTransactions(setOf(it)) }; dao.deleteDebt(o.id) }

    /**
     * Pays [amount] back, or takes it in when it was lent. Without [account] it is only noted. Whatever is as large as the monthly part
     * settles the payment that is due next.
     */
    suspend fun pay(id: Long, amount: Long, account: Long?, day: CalendarDate, now: Long): Paid = db.withTransaction {
        val d = dao.debtNow(id)?.toDomain() ?: throw LedgerException("This no longer exists.")
        if (amount <= 0) throw LedgerException("Enter an amount above zero.")
        if (d.balance <= 0) throw LedgerException("Everything is paid already.")
        if (amount > d.balance) throw LedgerException("That is more than what is still owed.")
        val due = d.nextDue != null && d.minimum > 0 && amount >= d.installment && day.daysUntil(d.nextDue!!) <= EARLY
        if (account == null) {
            val note = dao.upsertDebtPayment(DebtPaymentEntity(debtId = id, amount = amount, date = day, due = due))
            dao.upsertDebt(d.copy(balance = MoneyMath.sub(d.balance, amount), nextDue = if (due) d.after(d.nextDue!!) else d.nextDue).toEntity())
            return@withTransaction Paid(id, null, note)
        }
        val at = now - day.daysUntil(Clock.today()) * 86_400_000L
        // What was lent comes back and is no income. Paying a debt counts as spending of its own kind, as before.
        val draft = if (d.accountId != null) EntryDraft(type = TxType.TRANSFER, accountId = account, toAccountId = d.accountId, amount = inAccount(amount, d, account), date = day, utcMillis = at, payee = d.name)
        else EntryDraft(type = if (d.lent) TxType.INCOME else TxType.EXPENSE, accountId = account, amount = inAccount(amount, d, account), date = day, utcMillis = at, payee = d.name, excludeFromStats = d.lent,
            categoryId = if (d.lent) null else db.ledger().categoriesNow().firstOrNull { !it.archived && it.deletedAt == null && it.parentId == null && it.name == "Debt payments" }?.id)
        Paid(id, if (d.accountId != null) ledger.save(draft) else ledger.saveLinked(draft, if (due) LinkKind.DEBT_DUE else LinkKind.DEBT, id, amount), null)
    }
    class Paid(val debt: Long, val entry: Long?, val note: Long?)
    suspend fun undo(p: Paid) { if (p.entry != null) ledger.trashTransactions(setOf(p.entry)) else p.note?.let { unnote(it, p.debt) } }

    /** Takes a payment back that was only noted. */
    suspend fun unnote(note: Long, debt: Long) = db.withTransaction {
        val x = dao.debtPaymentsNow(debt).firstOrNull { it.id == note } ?: return@withTransaction
        dao.deleteDebtPayment(note)
        dao.debtNow(debt)?.toDomain()?.let { d -> dao.upsertDebt(d.copy(balance = MoneyMath.add(d.balance, x.amount), nextDue = if (x.due) d.nextDue?.let { d.after(it, -1) } else d.nextDue).toEntity()) }
        Unit
    }

    /** The payment that is due, from the list of what waits. */
    suspend fun payDue(id: Long, account: Long, day: CalendarDate, now: Long): Long? = pay(id, dao.debtNow(id)?.toDomain()?.installment ?: throw LedgerException("This no longer exists."), account, day, now).entry

    /** The entries stay, because that money really moved. Returns what Undo needs. */
    suspend fun delete(id: Long): suspend () -> Unit = db.withTransaction {
        val d = dao.debtNow(id) ?: return@withTransaction {}
        val notes = dao.debtPaymentsNow(id)
        dao.deleteDebt(id);
        { db.withTransaction { dao.upsertDebt(d); notes.forEach { dao.upsertDebtPayment(it) } } }
    }

    private companion object { /** A payment up to this many days early is the next one. */ const val EARLY = 27 }
}
