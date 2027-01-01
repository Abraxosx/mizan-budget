package app.mizan.budget.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Installment
import app.mizan.core.domain.Outing
import app.mizan.core.domain.OutingPayment
import app.mizan.core.domain.OutingPerson
import app.mizan.core.domain.PersonTag
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.SavingsAnalytics
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.TxSplit
import app.mizan.core.domain.TxType
import app.mizan.core.parsing.AmountParser
import app.mizan.core.math.BillItem
import app.mizan.core.math.SplitMode
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.CrossRate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Recurrence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

@Dao
interface TogetherDao {
    @Query("SELECT * FROM installments ORDER BY paid >= count, firstDue, id") fun installments(): Flow<List<InstallmentEntity>>
    @Query("SELECT * FROM installments WHERE id = :id") suspend fun installment(id: Long): InstallmentEntity?
    @Upsert suspend fun upsertInstallment(x: InstallmentEntity): Long
    @Query("DELETE FROM installments WHERE id = :id") suspend fun deleteInstallment(id: Long)
    @Query("SELECT * FROM savings_circles ORDER BY paid >= members AND received, firstDue, id") fun circles(): Flow<List<SavingsCircleEntity>>
    @Query("SELECT * FROM savings_circles WHERE id = :id") suspend fun circle(id: Long): SavingsCircleEntity?
    @Upsert suspend fun upsertCircle(x: SavingsCircleEntity): Long
    @Query("DELETE FROM savings_circles WHERE id = :id") suspend fun deleteCircle(id: Long)

    @Query("SELECT * FROM outings ORDER BY date DESC, id DESC") fun outings(): Flow<List<OutingEntity>>
    @Query("SELECT * FROM outing_items ORDER BY outingId, place") fun outingItems(): Flow<List<OutingItemEntity>>
    @Query("SELECT * FROM outing_participants ORDER BY outingId, place") fun outingPeople(): Flow<List<OutingParticipantEntity>>
    @Query("SELECT * FROM outings WHERE id = :id") suspend fun outing(id: Long): OutingEntity?
    @Upsert suspend fun upsertOuting(x: OutingEntity): Long
    @Query("DELETE FROM outings WHERE id = :id") suspend fun deleteOuting(id: Long)
    @Query("DELETE FROM outing_items WHERE outingId = :id") suspend fun clearItems(id: Long)
    @Query("DELETE FROM outing_participants WHERE outingId = :id") suspend fun clearPeople(id: Long)
    @Insert suspend fun insertItems(x: List<OutingItemEntity>)
    @Insert suspend fun insertPeople(x: List<OutingParticipantEntity>)
    @Query("SELECT * FROM outing_payments ORDER BY outingId, date, id") fun outingPayments(): Flow<List<OutingPaymentEntity>>
    @Query("SELECT * FROM outing_items WHERE outingId = :id ORDER BY place") suspend fun itemsNow(id: Long): List<OutingItemEntity>
    @Query("SELECT * FROM outing_participants WHERE outingId = :id ORDER BY place") suspend fun peopleNow(id: Long): List<OutingParticipantEntity>
    @Query("SELECT * FROM outing_payments WHERE outingId = :id ORDER BY date, id") suspend fun paymentsNow(id: Long): List<OutingPaymentEntity>
    @Query("DELETE FROM outing_payments WHERE outingId = :id") suspend fun clearPayments(id: Long)
    @Insert suspend fun insertPayments(x: List<OutingPaymentEntity>)
    @Query("UPDATE outings SET spaceId = :space WHERE id = :id") suspend fun linkOuting(id: Long, space: String?)
    @Query("UPDATE outing_participants SET paid = :paid, paidEntry = :entry WHERE outingId = :id AND place = :place") suspend fun setPaid(id: Long, place: Int, paid: Boolean, entry: Long?)
    @Query("UPDATE outings SET transactionId = :entry WHERE id = :id") suspend fun setEntry(id: Long, entry: Long?)
}

fun InstallmentEntity.toDomain() = Installment(id, name, total, count, paid, Recurrence(frequency, every, firstDue), accountId, categoryId, note, remind, foreign(foreignAmount, foreignCurrency))
fun Installment.toEntity() = InstallmentEntity(id, name.trim(), total, count, paid, every.frequency, every.interval, every.anchor, accountId, categoryId, note.trim(), remind, foreign?.amount, foreign?.currency.orEmpty())
fun SavingsCircleEntity.toDomain() = SavingsCircle(id, name, share, members, turn, paid, received, Recurrence(frequency, every, firstDue), accountId, note, remind, foreign(foreignAmount, foreignCurrency))
fun SavingsCircle.toEntity() = SavingsCircleEntity(id, name.trim(), share, members, turn, paid, received, every.frequency, every.interval, every.anchor, accountId, note.trim(), remind, foreign?.amount, foreign?.currency.orEmpty())

/** Names people and lines of a shared bill the same on every phone. */
object Uid { fun new(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(16) }

fun OutingEntity.toDomain(people: List<OutingParticipantEntity>, items: List<OutingItemEntity>, payments: List<OutingPaymentEntity>): Outing = Outing(
    id, name, date, currency,
    people.map { p -> OutingPerson(p.name, p.paid, p.paidEntry, p.tags.split(',').mapNotNull { n -> PersonTag.entries.firstOrNull { it.name == n } }.toSet(), p.fixed, p.put, p.uid) },
    items.map { b ->
        BillItem(b.name, b.quantity, b.price, b.eaters.split(',').mapNotNull { it.toIntOrNull() }.toSet(), SplitMode.entries.firstOrNull { it.name == b.mode } ?: SplitMode.EQUAL,
            b.parts.split(',').filter { ':' in it }.associate { it.substringBefore(':').toInt() to it.substringAfter(':').toLong() }, b.uid)
    },
    tax, service, payer.coerceIn(0, people.lastIndex), note, transactionId, createdAt, tip, fees, discount, roundTo, cap, printed,
    payments.filter { it.fromPlace in people.indices && it.toPlace in people.indices }.map { OutingPayment(it.fromPlace, it.toPlace, it.amount, it.date, it.entry, it.uid) }, spaceId,
)

/** Installments, savings circles and shared bills. Whatever costs money here is an ordinary entry of the ledger. */
class RoomTogetherRepository(private val db: MizanDatabase, private val ledger: RoomLedgerRepository, private val fx: app.mizan.core.data.FxRepository, private val base: Flow<String>) {
    private val dao = db.together()

    val installments: Flow<List<Installment>> = dao.installments().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    val circles: Flow<List<SavingsCircle>> = dao.circles().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    val outings: Flow<List<Outing>> = combine(dao.outings(), dao.outingItems(), dao.outingPeople(), dao.outingPayments()) { o, items, people, payments ->
        val byItems = items.groupBy { it.outingId }; val byPeople = people.groupBy { it.outingId }; val byPayments = payments.groupBy { it.outingId }
        // Between two of the queries a new outing can still be without its people.
        o.filter { it.id in byPeople }.map { x -> x.toDomain(byPeople.getValue(x.id), byItems[x.id].orEmpty(), byPayments[x.id].orEmpty()) }
    }.flowOn(Dispatchers.IO)

    /** Told about every bill that was changed here, so that the people it is shared with see it too. */
    var changed: suspend (Long) -> Unit = {}

    suspend fun outingNow(id: Long): Outing? = dao.outing(id)?.let { x -> dao.peopleNow(id).takeIf { it.isNotEmpty() }?.let { x.toDomain(it, dao.itemsNow(id), dao.paymentsNow(id)) } }

    suspend fun saveInstallment(x: Installment): Long {
        if (x.name.isBlank()) throw LedgerException("Give it a name.")
        if (x.total <= 0) throw LedgerException("Enter an amount above zero.")
        if (x.count !in 1..600 || x.paid !in 0..x.count) throw LedgerException("Check the number of payments.")
        db.ledger().openAccount(x.accountId) ?: throw LedgerException("Choose an account.")
        return dao.upsertInstallment(x.toEntity()).let { if (x.id != 0L) x.id else it }
    }
    suspend fun deleteInstallment(id: Long) = dao.deleteInstallment(id)

    /** What was paid of each plan, the newest first. */
    val payments: Flow<List<EntryLinkEntity>> = db.links().installmentLinks()

    /** What one of [from] is in [to] right now, the way people say it. Null without any rate. */
    suspend fun rate(from: String, to: String): CrossRate? = if (from == to) null else (fx.rate(from, to) ?: fx.rough(from, to))?.let { CrossRate.of(Currencies.of(from), Currencies.of(to), it) }

    /**
     * Books the next part and counts it, both or neither. Returns the entry. The plan goes down by the agreed part in its own currency,
     * the account by what that is at [rate], or at today's rate without one. A rate that is given counts for this payment alone.
     */
    suspend fun payInstallment(id: Long, today: CalendarDate, now: Long, from: Long? = null, rate: CrossRate? = null): Long = db.withTransaction {
        val x = dao.installment(id)?.toDomain() ?: throw LedgerException("This no longer exists.")
        val part = x.agreed.nextAmount ?: throw LedgerException("Everything is paid already.")
        val account = from ?: x.accountId
        val pays = db.ledger().openAccount(account)?.currency ?: throw LedgerException("Choose an account.")
        val own = x.foreign?.currency ?: db.ledger().account(x.accountId)?.currency ?: pays
        val used = if (own == pays) null else rate ?: rate(own, pays) ?: throw LedgerException("Add an exchange rate for this currency first.")
        val amount = used?.convert(part, Currencies.of(pays)) ?: part
        if (amount <= 0) throw LedgerException("Enter an amount above zero.")
        val count = "${x.paid + 1}/${x.count}"
        val note = if (used == null) x.note.ifBlank { count } else listOf(x.note.ifBlank { count }, "${AmountParser.toPlain(part, Currencies.of(own).decimals)} $own", "1 ${used.unit.code} = ${Fx.formatRate(used.nanos)} ${used.quote.code}").joinToString(" · ")
        // The entry of a dollar account counts in the main currency at the same rate, not at the one of the day.
        val counted = used?.takeIf { rate != null && own == base.first() && it.unit.code == pays }?.nanos
        ledger.saveLinked(EntryDraft(type = TxType.EXPENSE, accountId = account, amount = amount, date = today, utcMillis = now, categoryId = x.categoryId, payee = x.name, note = note, fxRateNanos = counted), LinkKind.INSTALLMENT, id, part, own, used)
    }
    /** [amount] of [currency] at today's rate, in the currency of the account that pays. */
    private suspend fun inAccount(amount: Long, currency: String?, account: Long): Long {
        val to = db.ledger().openAccount(account)?.currency ?: throw LedgerException("Choose an account.")
        if (currency == null || currency == to) return amount
        val rate = fx.rate(currency, to) ?: fx.rough(currency, to) ?: throw LedgerException("Add an exchange rate for this currency first.")
        return Fx.convert(amount, Currencies.of(currency), Currencies.of(to), rate)
    }

    suspend fun unpayInstallment(id: Long, entry: Long) = db.withTransaction {
        // Entries from before they were linked do not take the payment back by themselves.
        val linked = db.links().linkOf(entry) != null
        ledger.trashTransactions(setOf(entry))
        if (!linked) dao.installment(id)?.let { dao.upsertInstallment(it.copy(paid = maxOf(0, it.paid - 1))) }
        Unit
    }

    suspend fun saveCircle(x: SavingsCircle): Long {
        if (x.name.isBlank()) throw LedgerException("Give it a name.")
        if (x.share <= 0) throw LedgerException("Enter an amount above zero.")
        if (x.members !in 2..200 || x.turn !in 1..x.members || x.paid !in 0..x.members) throw LedgerException("Check the number of people and your turn.")
        db.ledger().openAccount(x.accountId) ?: throw LedgerException("Choose an account.")
        return dao.upsertCircle(x.toEntity()).let { if (x.id != 0L) x.id else it }
    }
    suspend fun deleteCircle(id: Long) = dao.deleteCircle(id)

    /** What goes into the circle is put aside, not spent, so it is booked under Savings. */
    suspend fun payCircle(id: Long, today: CalendarDate, now: Long, from: Long? = null): Long = db.withTransaction {
        val x = dao.circle(id)?.toDomain() ?: throw LedgerException("This no longer exists.")
        if (x.paid >= x.members) throw LedgerException("Everything is paid already.")
        val there = db.ledger().categoriesNow().map { it.toDomain() }
        val savings = SavingsAnalytics.category(there)?.id ?: ledger.saveCategory(Category(name = "Savings", kind = CategoryKind.EXPENSE, bucket = Bucket.SAVINGS, icon = "savings", color = 0xFF2A9D8F.toInt(), sortOrder = there.size))
        ledger.saveLinked(EntryDraft(type = TxType.EXPENSE, accountId = from ?: x.accountId, amount = inAccount(x.foreign?.amount ?: x.share, x.foreign?.currency ?: db.ledger().openAccount(x.accountId)?.currency, from ?: x.accountId), date = today, utcMillis = now, categoryId = savings, payee = x.name, note = x.note.ifBlank { "${x.paid + 1}/${x.members}" }), LinkKind.CIRCLE, id)
    }
    /** The pot is one's own money and that of others, not an income. */
    suspend fun receiveCircle(id: Long, today: CalendarDate, now: Long): Long = db.withTransaction {
        val x = dao.circle(id)?.toDomain() ?: throw LedgerException("This no longer exists.")
        if (x.received) throw LedgerException("You have received this already.")
        ledger.saveLinked(EntryDraft(type = TxType.INCOME, accountId = x.accountId, amount = inAccount(x.foreign?.let { it.amount * x.members } ?: x.plan.payout, x.foreign?.currency, x.accountId), date = today, utcMillis = now, payee = x.name, note = x.note, excludeFromStats = true), LinkKind.POT, id)
    }
    suspend fun undoCircle(id: Long, entry: Long, payout: Boolean) = db.withTransaction {
        val linked = db.links().linkOf(entry) != null
        ledger.trashTransactions(setOf(entry))
        if (!linked) dao.circle(id)?.let { dao.upsertCircle(if (payout) it.copy(received = false) else it.copy(paid = maxOf(0, it.paid - 1))) }
        Unit
    }

    /** The bill with its lines, people and payments, all or nothing. */
    suspend fun saveOuting(x: Outing): Long = keepOuting(x).also { changed(it) }

    /** Without telling the others, for what came from them. */
    suspend fun keepOuting(x: Outing): Long = db.withTransaction {
        if (x.name.isBlank() || x.people.any { it.name.isBlank() }) throw LedgerException("Give it a name.")
        if (x.people.size !in 1..50) throw LedgerException("Check the number of people and your turn.")
        val old = if (x.id != 0L) dao.outing(x.id) else null
        val id = dao.upsertOuting(OutingEntity(x.id, x.name.trim(), x.date, x.currency, x.tax, x.service, x.payer.coerceIn(0, x.people.lastIndex), x.note.trim(), old?.transactionId ?: x.transactionId, old?.createdAt ?: x.createdAt.takeIf { it > 0 } ?: Clock.now(), x.tip, x.fees, x.discount, x.roundTo, x.cap, x.printed, old?.spaceId ?: x.spaceId)).let { if (x.id != 0L) x.id else it }
        dao.clearItems(id); dao.clearPeople(id); dao.clearPayments(id)
        dao.insertItems(x.items.mapIndexed { i, b -> OutingItemEntity(outingId = id, place = i, name = b.name.trim(), quantity = b.quantity, price = b.price, eaters = b.eaters.filter { it in x.people.indices }.sorted().joinToString(","), mode = b.mode.name, parts = b.parts.filter { it.key in x.people.indices && it.value > 0 }.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }, uid = b.uid.ifEmpty { Uid.new() }) })
        dao.insertPeople(x.people.mapIndexed { i, p -> OutingParticipantEntity(outingId = id, place = i, name = p.name.trim(), paid = p.paid, paidEntry = p.paidEntry, tags = p.tags.sorted().joinToString(",") { it.name }, fixed = p.fixed, put = p.put, uid = p.uid.ifEmpty { Uid.new() }) })
        dao.insertPayments(x.payments.filter { it.from in x.people.indices && it.to in x.people.indices && it.from != it.to }.map { OutingPaymentEntity(outingId = id, fromPlace = it.from, toPlace = it.to, amount = it.amount, date = it.date, entry = it.entry, uid = it.uid.ifEmpty { Uid.new() }) })
        id
    }
    /** Photos that are part of an entry stay with it. The others go, and are returned so that Undo can bring them back. */
    suspend fun deleteOuting(id: Long): List<Receipt> = db.withTransaction {
        val photos = db.planning().receiptsOfOutingNow(id).map { it.toDomain() }
        db.planning().dropReceiptsOfOuting(id); db.planning().freeReceiptsOfOuting(id)
        dao.deleteOuting(id)
        photos
    }
    suspend fun restoreOuting(x: Outing, photos: List<Receipt>) = db.withTransaction { val id = saveOuting(x); photos.forEach { db.planning().upsertReceipt(it.copy(outingId = id).toEntity()) } }

    /**
     * Writes the bill into the ledger. What was given at the till has left the account, but only the own share counts as spending.
     * Whoever gave nothing pays that share to the others, and the payments of the plan are noted with it.
     */
    suspend fun book(x: Outing, accountId: Long, categoryId: Long?, now: Long): Long = db.withTransaction {
        // An entry that was thrown away no longer counts.
        if (x.transactionId?.let { db.ledger().transaction(it) }?.tx?.let { it.deletedAt == null } == true) throw LedgerException("This is in your entries already.")
        val put = x.puts[0]
        val mine = x.mine
        val out = if (put > 0) put else mine
        if (out <= 0) throw LedgerException("Enter an amount above zero.")
        val own = minOf(mine, out)
        val splits = if (own != out) listOfNotNull(if (own > 0) TxSplit(categoryId = categoryId, amount = own) else null, TxSplit(categoryId = null, amount = MoneyMath.sub(out, own), excluded = true)) else emptyList()
        val entry = ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = accountId, amount = out, date = x.date, utcMillis = now - x.date.daysUntil(Clock.today()) * 86_400_000L, categoryId = categoryId, payee = x.name, note = x.note, splits = splits))
        dao.setEntry(x.id, entry)
        db.planning().bookReceipts(x.id, entry)
        if (put <= 0) dao.insertPayments(x.plan.filter { it.from == 0 }.map { OutingPaymentEntity(outingId = x.id, fromPlace = 0, toPlace = it.to, amount = it.amount, date = Clock.today(), entry = entry, uid = Uid.new()) })
        entry
    }.also { changed(x.id) }
    suspend fun unbook(x: Outing, entry: Long) { db.withTransaction { ledger.trashTransactions(setOf(entry)); dao.setEntry(x.id, null); db.planning().bookReceipts(x.id, null); outingNow(x.id)?.let { now -> keepOuting(now.copy(payments = now.payments.filter { it.entry != entry }, transactionId = null)) } }; changed(x.id) }

    /**
     * Somebody gave somebody else what they owed, or a part of it. If the owner of this phone is one of them and the bill is in the
     * ledger, the money moves in the account of that entry. What comes back is no income; what is still owed for the own food is spending.
     */
    suspend fun pay(x: Outing, p: OutingPayment, now: Long) { db.withTransaction {
        if (p.amount <= 0) throw LedgerException("Enter an amount above zero.")
        val booked = x.transactionId?.let { ledger.transaction(it) }
        val other = x.people[if (p.from == 0) p.to else p.from].name
        val entry = when {
            booked == null -> null
            p.to == 0 -> ledger.save(EntryDraft(type = TxType.INCOME, accountId = booked.accountId, amount = p.amount, date = p.date, utcMillis = now, payee = other, note = x.name, excludeFromStats = true))
            p.from == 0 && x.puts[0] > 0 -> ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = booked.accountId, amount = p.amount, date = p.date, utcMillis = now, categoryId = booked.splits.firstOrNull { !it.excluded }?.categoryId ?: booked.categoryId, payee = x.name, note = other))
            else -> null
        }
        keepOuting(x.copy(payments = x.payments + p.copy(entry = entry, uid = Uid.new())))
        Unit
    }; changed(x.id) }

    suspend fun unpay(x: Outing, p: OutingPayment) { db.withTransaction { p.entry?.takeIf { it != x.transactionId }?.let { ledger.trashTransactions(setOf(it)) }; keepOuting(x.copy(payments = x.payments.filter { it.uid != p.uid })); Unit }; changed(x.id) }

    /** Takes back the "has paid" of a bill from before partial payments. */
    suspend fun unpaid(x: Outing, place: Int) { db.withTransaction { x.people[place].paidEntry?.let { ledger.trashTransactions(setOf(it)) }; dao.setPaid(x.id, place, false, null) }; changed(x.id) }
}
