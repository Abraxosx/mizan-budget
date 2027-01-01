package app.mizan.budget.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import app.mizan.core.math.MoneyMath
import kotlinx.coroutines.flow.Flow

/** Which tool wrote an entry. */
enum class LinkKind { INSTALLMENT, CIRCLE, POT, DEBT, /** A payment that was due, so the next one moves on. */ DEBT_DUE, /** The money of a loan itself. */ LOAN, INVOICE, IOU, GROUP, ROUNDUP, SWEEP }

/** Ties an entry to what it paid for. Whoever deletes, restores or changes the entry anywhere moves the other side along. */
@Entity(
    tableName = "entry_links", indices = [Index("kind", "refId")],
    foreignKeys = [ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transactionId"], onDelete = ForeignKey.CASCADE)],
)
data class EntryLinkEntity(
    @PrimaryKey val transactionId: Long, val kind: String, val refId: Long, val amount: Long,
    /** What [amount] is in, when that is not the currency of the entry or the main one. */
    @ColumnInfo(defaultValue = "") val currency: String = "",
    /** The rate this one payment was made at: so many of the other currency for one [rateUnit]. Later rates never change it. */
    val rateNanos: Long? = null, @ColumnInfo(defaultValue = "") val rateUnit: String = "",
)

/** A contract, an invoice or a voice memo. The file itself lies sealed in the vault for receipts. [kind] and [refId] say what it belongs to. */
@Entity(tableName = "attachments", indices = [Index("kind", "refId")])
data class AttachmentEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val kind: String, val refId: Long, val name: String, val mime: String, val file: String, val bytes: Long, val createdAt: Long)

/** What the scanner always reads wrong in the shops of this person, and what it should be. */
@Entity(tableName = "ocr_words")
data class OcrWordEntity(@PrimaryKey val wrong: String, val right: String, val createdAt: Long)

/** One step that can be taken back. [payload] holds how the changed rows looked before and after, see [Journal]. */
@Entity(tableName = "undo_log", indices = [Index("atUtcMillis")])
data class UndoStepEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val atUtcMillis: Long, val title: String, val detail: String, val payload: String, @ColumnInfo(defaultValue = "0") val undone: Boolean = false)

@Dao
interface LinksDao {
    @Upsert suspend fun link(x: EntryLinkEntity)
    @Query("SELECT * FROM entry_links") fun links(): Flow<List<EntryLinkEntity>>
    @Query("SELECT * FROM entry_links WHERE transactionId = :id") suspend fun linkOf(id: Long): EntryLinkEntity?
    @Query("SELECT l.* FROM entry_links l JOIN transactions t ON t.id = l.transactionId WHERE l.kind IN ('DEBT', 'DEBT_DUE', 'LOAN') AND t.deletedAt IS NULL") fun debtLinks(): Flow<List<EntryLinkEntity>>
    @Query("SELECT l.* FROM entry_links l JOIN transactions t ON t.id = l.transactionId WHERE l.kind = 'INSTALLMENT' AND t.deletedAt IS NULL ORDER BY t.date DESC, t.id DESC") fun installmentLinks(): Flow<List<EntryLinkEntity>>
    @Query("SELECT id FROM transactions WHERE id IN (:ids) AND deletedAt IS NOT NULL") suspend fun deleted(ids: List<Long>): List<Long>
    @Query("UPDATE invoices SET paidOn = :on WHERE id = :id") suspend fun payInvoice(id: Long, on: String?)
    @Query("UPDATE ious SET settledOn = :on WHERE id = :id") suspend fun settleIou(id: Long, on: String?)
    @Query("DELETE FROM split_costs WHERE id = :id") suspend fun dropCost(id: Long)

    @Query("SELECT * FROM attachments ORDER BY createdAt DESC") fun attachments(): Flow<List<AttachmentEntity>>
    @Query("SELECT file FROM attachments") suspend fun attachmentFiles(): List<String>
    @Upsert suspend fun attach(x: AttachmentEntity): Long
    @Query("DELETE FROM attachments WHERE id = :id") suspend fun detach(id: Long)

    @Query("SELECT * FROM ocr_words") fun words(): Flow<List<OcrWordEntity>>
    @Upsert suspend fun learnWord(x: OcrWordEntity)
    @Query("DELETE FROM ocr_words WHERE wrong = :wrong") suspend fun forgetWord(wrong: String)

    @Insert suspend fun addStep(x: UndoStepEntity): Long
    @Query("SELECT id, atUtcMillis, title, detail, '' AS payload, undone FROM undo_log ORDER BY id DESC LIMIT 300") fun steps(): Flow<List<UndoStepEntity>>
    @Query("SELECT * FROM undo_log WHERE id = :id") suspend fun step(id: Long): UndoStepEntity?
    @Query("UPDATE undo_log SET undone = :on WHERE id = :id") suspend fun markStep(id: Long, on: Boolean)
    @Query("DELETE FROM undo_log WHERE atUtcMillis < :before OR id NOT IN (SELECT id FROM undo_log ORDER BY id DESC LIMIT 300)") suspend fun tidySteps(before: Long)
}

/**
 * Moves the other side of entries that go to the trash ([back] false) or come back from it. Runs inside the transaction that
 * changes the entries, so that a balance and what it paid for can never disagree.
 */
internal suspend fun MizanDatabase.followLinks(ids: Collection<Long>, back: Boolean) {
    for (id in ids) {
        val x = links().linkOf(id) ?: continue
        val sign = if (back) 1 else -1
        val day = ledger().transaction(id)?.tx?.date
        when (LinkKind.valueOf(x.kind)) {
            LinkKind.INSTALLMENT -> together().installment(x.refId)?.let { together().upsertInstallment(it.copy(paid = (it.paid + sign).coerceIn(0, it.count))) }
            LinkKind.CIRCLE -> together().circle(x.refId)?.let { together().upsertCircle(it.copy(paid = (it.paid + sign).coerceIn(0, it.members))) }
            LinkKind.POT -> together().circle(x.refId)?.let { together().upsertCircle(it.copy(received = back)) }
            LinkKind.DEBT, LinkKind.DEBT_DUE -> planning().debtNow(x.refId)?.let { d ->
                val next = d.toDomain().let { q -> if (x.kind == LinkKind.DEBT_DUE.name) q.nextDue?.let { q.after(it, sign) } else q.nextDue }
                planning().upsertDebt(d.copy(balance = maxOf(0L, MoneyMath.sub(d.balance, sign * x.amount)), nextDue = next))
            }
            // The debt stays when the entry of its money goes: it is still owed.
            LinkKind.LOAN -> Unit
            LinkKind.INVOICE -> links().payInvoice(x.refId, if (back) day?.toString() else null)
            LinkKind.IOU -> links().settleIou(x.refId, if (back) day?.toString() else null)
            // A settlement that never happened leaves the group as well.
            LinkKind.GROUP -> if (!back) links().dropCost(x.refId)
            // The change that was rounded up goes back with the entry it came from.
            LinkKind.ROUNDUP, LinkKind.SWEEP -> { planning().insertContribution(GoalContributionEntity(goalId = x.refId, amount = sign * x.amount, date = day ?: Clock.today())); planning().addToGoal(x.refId, sign * x.amount) }
        }
    }
}

/** An entry was corrected from [before] to [now], both in the main currency: the debt it paid follows, in its own currency. */
internal suspend fun MizanDatabase.linkChanged(id: Long, before: Long, now: Long) {
    val x = links().linkOf(id) ?: return
    // A part of a price in another currency was agreed on and stays what it is.
    if (x.currency.isNotEmpty()) return
    val amount = if (x.amount == before || before <= 0) now else MoneyMath.mulDiv(x.amount, now, before)
    // What was rounded up once stays as it was.
    if (x.amount == amount || x.kind == LinkKind.LOAN.name || x.kind == LinkKind.ROUNDUP.name || x.kind == LinkKind.SWEEP.name) return
    if (x.kind == LinkKind.DEBT.name || x.kind == LinkKind.DEBT_DUE.name) planning().debtNow(x.refId)?.let { planning().upsertDebt(it.copy(balance = maxOf(0L, MoneyMath.add(it.balance, x.amount - amount)))) }
    links().link(x.copy(amount = amount))
}
