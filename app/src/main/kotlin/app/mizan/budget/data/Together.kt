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
import app.mizan.core.domain.OutingPerson
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.SavingsAnalytics
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.TxSplit
import app.mizan.core.domain.TxType
import app.mizan.core.math.BillItem
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Recurrence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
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
    @Query("UPDATE outing_participants SET paid = :paid, paidEntry = :entry WHERE outingId = :id AND place = :place") suspend fun setPaid(id: Long, place: Int, paid: Boolean, entry: Long?)
    @Query("UPDATE outings SET transactionId = :entry WHERE id = :id") suspend fun setEntry(id: Long, entry: Long?)
}

fun InstallmentEntity.toDomain() = Installment(id, name, total, count, paid, Recurrence(frequency, every, firstDue), accountId, categoryId, note, remind)
fun Installment.toEntity() = InstallmentEntity(id, name.trim(), total, count, paid, every.frequency, every.interval, every.anchor, accountId, categoryId, note.trim(), remind)
fun SavingsCircleEntity.toDomain() = SavingsCircle(id, name, share, members, turn, paid, received, Recurrence(frequency, every, firstDue), accountId, note, remind)
fun SavingsCircle.toEntity() = SavingsCircleEntity(id, name.trim(), share, members, turn, paid, received, every.frequency, every.interval, every.anchor, accountId, note.trim(), remind)

/** Installments, savings circles and shared bills. Whatever costs money here is an ordinary entry of the ledger. */
class RoomTogetherRepository(private val db: MizanDatabase, private val ledger: RoomLedgerRepository) {
    private val dao = db.together()

    val installments: Flow<List<Installment>> = dao.installments().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    val circles: Flow<List<SavingsCircle>> = dao.circles().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    val outings: Flow<List<Outing>> = combine(dao.outings(), dao.outingItems(), dao.outingPeople()) { o, items, people ->
        val byItems = items.groupBy { it.outingId }; val byPeople = people.groupBy { it.outingId }
        // Between two of the three queries a new outing can still be without its people.
        o.filter { it.id in byPeople }.map { x ->
            Outing(
                x.id, x.name, x.date, x.currency, byPeople.getValue(x.id).map { OutingPerson(it.name, it.paid, it.paidEntry) }, byItems[x.id].orEmpty().map { BillItem(it.name, it.quantity, it.price, it.eaters.split(',').mapNotNull { e -> e.toIntOrNull() }.toSet()) },
                x.tax, x.service, x.payer.coerceIn(0, byPeople.getValue(x.id).lastIndex), x.note, x.transactionId, x.createdAt,
            )
        }
    }.flowOn(Dispatchers.IO)

    suspend fun saveInstallment(x: Installment): Long {
        if (x.name.isBlank()) throw LedgerException("Give it a name.")
        if (x.total <= 0) throw LedgerException("Enter an amount above zero.")
        if (x.count !in 1..600 || x.paid !in 0..x.count) throw LedgerException("Check the number of payments.")
        db.ledger().openAccount(x.accountId) ?: throw LedgerException("Choose an account.")
        return dao.upsertInstallment(x.toEntity()).let { if (x.id != 0L) x.id else it }
    }
    suspend fun deleteInstallment(id: Long) = dao.deleteInstallment(id)

    /** Books the next part and counts it, both or neither. Returns the entry. */
    suspend fun payInstallment(id: Long, today: CalendarDate, now: Long): Long = db.withTransaction {
        val x = dao.installment(id)?.toDomain() ?: throw LedgerException("This no longer exists.")
        val amount = x.plan.nextAmount ?: throw LedgerException("Everything is paid already.")
        val entry = ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = x.accountId, amount = amount, date = today, utcMillis = now, categoryId = x.categoryId, payee = x.name, note = x.note.ifBlank { "${x.paid + 1}/${x.count}" }))
        dao.upsertInstallment(x.copy(paid = x.paid + 1).toEntity())
        entry
    }
    suspend fun unpayInstallment(id: Long, entry: Long) = db.withTransaction {
        ledger.trashTransactions(setOf(entry))
        dao.installment(id)?.let { dao.upsertInstallment(it.copy(paid = maxOf(0, it.paid - 1))) }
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
    suspend fun payCircle(id: Long, today: CalendarDate, now: Long): Long = db.withTransaction {
        val x = dao.circle(id)?.toDomain() ?: throw LedgerException("This no longer exists.")
        if (x.paid >= x.members) throw LedgerException("Everything is paid already.")
        val there = db.ledger().categoriesNow().map { it.toDomain() }
        val savings = SavingsAnalytics.category(there)?.id ?: ledger.saveCategory(Category(name = "Savings", kind = CategoryKind.EXPENSE, bucket = Bucket.SAVINGS, icon = "savings", color = 0xFF2A9D8F.toInt(), sortOrder = there.size))
        val entry = ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = x.accountId, amount = x.share, date = today, utcMillis = now, categoryId = savings, payee = x.name, note = x.note.ifBlank { "${x.paid + 1}/${x.members}" }))
        dao.upsertCircle(x.copy(paid = x.paid + 1).toEntity())
        entry
    }
    /** The pot is one's own money and that of others, not an income. */
    suspend fun receiveCircle(id: Long, today: CalendarDate, now: Long): Long = db.withTransaction {
        val x = dao.circle(id)?.toDomain() ?: throw LedgerException("This no longer exists.")
        if (x.received) throw LedgerException("You have received this already.")
        val entry = ledger.save(EntryDraft(type = TxType.INCOME, accountId = x.accountId, amount = x.plan.payout, date = today, utcMillis = now, payee = x.name, note = x.note, excludeFromStats = true))
        dao.upsertCircle(x.copy(received = true).toEntity())
        entry
    }
    suspend fun undoCircle(id: Long, entry: Long, payout: Boolean) = db.withTransaction {
        ledger.trashTransactions(setOf(entry))
        dao.circle(id)?.let { dao.upsertCircle(if (payout) it.copy(received = false) else it.copy(paid = maxOf(0, it.paid - 1))) }
        Unit
    }

    /** The bill with its lines and people, all or nothing. Who has paid stays with the name, also when somebody is added. */
    suspend fun saveOuting(x: Outing): Long = db.withTransaction {
        if (x.name.isBlank() || x.people.any { it.name.isBlank() }) throw LedgerException("Give it a name.")
        if (x.people.size !in 1..50) throw LedgerException("Check the number of people and your turn.")
        val old = if (x.id != 0L) dao.outing(x.id) else null
        val id = dao.upsertOuting(OutingEntity(x.id, x.name.trim(), x.date, x.currency, x.tax, x.service, x.payer.coerceIn(0, x.people.lastIndex), x.note.trim(), old?.transactionId ?: x.transactionId, old?.createdAt ?: Clock.now())).let { if (x.id != 0L) x.id else it }
        dao.clearItems(id); dao.clearPeople(id)
        dao.insertItems(x.items.mapIndexed { i, b -> OutingItemEntity(outingId = id, place = i, name = b.name.trim(), quantity = b.quantity, price = b.price, eaters = b.eaters.filter { it in x.people.indices }.sorted().joinToString(",")) })
        dao.insertPeople(x.people.mapIndexed { i, p -> OutingParticipantEntity(outingId = id, place = i, name = p.name.trim(), paid = p.paid, paidEntry = p.paidEntry) })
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
     * Writes the bill into the ledger. Whoever paid for everybody has spent the whole amount, but only their own share counts as
     * spending; whoever did not pay owes and spends just that share.
     */
    suspend fun book(x: Outing, accountId: Long, categoryId: Long?, now: Long): Long = db.withTransaction {
        // An entry that was thrown away no longer counts.
        if (x.transactionId?.let { db.ledger().transaction(it) }?.tx?.let { it.deletedAt == null } == true) throw LedgerException("This is in your entries already.")
        val whole = x.bill.total
        val mine = x.mine
        val out = if (x.payer == 0) whole else mine
        if (out <= 0) throw LedgerException("Enter an amount above zero.")
        val splits = if (x.payer == 0 && whole != mine) listOfNotNull(if (mine > 0) TxSplit(categoryId = categoryId, amount = mine) else null, TxSplit(categoryId = null, amount = MoneyMath.sub(whole, mine), excluded = true)) else emptyList()
        val entry = ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = accountId, amount = out, date = x.date, utcMillis = now - x.date.daysUntil(Clock.today()) * 86_400_000L, categoryId = categoryId, payee = x.name, note = x.note, splits = splits))
        dao.setEntry(x.id, entry)
        db.planning().bookReceipts(x.id, entry)
        if (x.payer != 0) dao.setPaid(x.id, 0, true, entry)
        entry
    }
    suspend fun unbook(x: Outing, entry: Long) = db.withTransaction { ledger.trashTransactions(setOf(entry)); dao.setEntry(x.id, null); db.planning().bookReceipts(x.id, null); if (x.payer != 0) dao.setPaid(x.id, 0, false, null) }

    /** Somebody paid back. If the bill is in the ledger, the money arrives in the account it was paid from. It is not an income. */
    suspend fun paidBack(x: Outing, place: Int, paid: Boolean, now: Long) = db.withTransaction {
        val person = x.people[place]
        if (!paid) { person.paidEntry?.let { ledger.trashTransactions(setOf(it)) }; dao.setPaid(x.id, place, false, null); return@withTransaction }
        val from = x.transactionId?.takeIf { x.payer == 0 && place != 0 }?.let { ledger.transaction(it) }
        val amount = x.bill.shares[place].total
        val entry = if (from != null && amount > 0) ledger.save(EntryDraft(type = TxType.INCOME, accountId = from.accountId, amount = amount, date = Clock.today(), utcMillis = now, payee = person.name, note = x.name, excludeFromStats = true)) else null
        dao.setPaid(x.id, place, true, entry)
    }
}
