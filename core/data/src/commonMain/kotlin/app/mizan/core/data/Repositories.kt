package app.mizan.core.data

import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountBalance
import app.mizan.core.domain.AuditEntry
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Goal
import app.mizan.core.domain.Invoice
import app.mizan.core.domain.Iou
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.PlannedPurchase
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Rule
import app.mizan.core.domain.Tag
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxStatus
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import kotlinx.coroutines.flow.Flow

/** A problem the user can fix. [key] is an English sentence the app translates. */
open class LedgerException(val key: String) : Exception(key)

enum class TrashKind { TRANSACTION, ACCOUNT, BUDGET, GOAL, CATEGORY }
data class TrashItem(val kind: TrashKind, val id: Long, val title: String, val amount: Long?, val currency: String?, val deletedAt: Long)

data class BulkEdit(
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val addTagId: Long? = null,
    val date: CalendarDate? = null,
    val status: TxStatus? = null,
)

/** Result of recomputing balances directly from the raw ledger. */
data class IntegrityReport(
    val accountsChecked: Int,
    val transactionsChecked: Int,
    val balanceMismatches: Int,
    val brokenTransfers: Int,
    val brokenSplits: Int,
    val orphans: Int,
) {
    val clean: Boolean get() = balanceMismatches + brokenTransfers + brokenSplits + orphans == 0
}

interface LedgerRepository {
    fun accounts(): Flow<List<Account>>
    fun balances(): Flow<List<AccountBalance>>
    fun categories(): Flow<List<Category>>
    fun tags(): Flow<List<Tag>>
    /** Null reads the whole ledger. */
    fun transactions(period: Period? = null): Flow<List<Transaction>>

    suspend fun saveAccount(a: Account): Long
    suspend fun setAccountArchived(id: Long, archived: Boolean)
    suspend fun saveCategory(c: Category): Long
    /** A category takes its subcategories along. A subcategory that comes back brings the category it is in, or nobody would see it. */
    suspend fun setCategoryArchived(id: Long, archived: Boolean)
    suspend fun saveTag(t: Tag): Long

    suspend fun transaction(id: Long): Transaction?
    /** Writes both legs of a transfer, or an entry with its splits, in one database transaction. */
    suspend fun save(draft: EntryDraft): Long
    suspend fun saveAll(drafts: List<EntryDraft>): Int
    suspend fun setStatus(id: Long, status: TxStatus)
    /** Returns the previous state for [restoreState]. */
    suspend fun bulkEdit(ids: Set<Long>, edit: BulkEdit): List<Transaction>
    suspend fun restoreState(previous: List<Transaction>)
    /** Moving one transfer leg to the trash moves the other as well. Returns every affected id. */
    suspend fun trashTransactions(ids: Set<Long>): Set<Long>
    suspend fun restoreTransactions(ids: Set<Long>)
    fun history(transactionId: Long): Flow<List<AuditEntry>>
    suspend fun payeeSuggestions(prefix: String): List<Transaction>
    suspend fun knownFingerprints(candidates: Collection<String>): Set<String>
    suspend fun reconcile(accountId: Long, actualBalance: Long, date: CalendarDate, note: String = ""): Long?
    /** Changes only the note, on both sides of a transfer. */
    suspend fun setNote(id: Long, note: String)
    suspend fun checkIntegrity(): IntegrityReport

    fun trash(): Flow<List<TrashItem>>
    suspend fun moveToTrash(kind: TrashKind, id: Long)
    suspend fun restore(item: TrashItem)
    suspend fun purgeTrash(olderThanMillis: Long): Int
}

interface PlanningRepository {
    fun budgets(): Flow<List<Budget>>
    /** Extra money moved into or out of a budget for one period. */
    /** Per budget: what was moved out of it, by the first day of the period it was taken from. */
    fun budgetAdjustments(): Flow<Map<Long, Map<CalendarDate, Long>>>
    suspend fun saveBudget(b: Budget): Long
    suspend fun moveBudgetToGoal(budgetId: Long, goalId: Long, amount: Long, periodStart: CalendarDate)
    fun goals(): Flow<List<Goal>>
    suspend fun saveGoal(g: Goal): Long
    suspend fun contribute(goalId: Long, amount: Long, date: CalendarDate, note: String = "")
    fun debts(): Flow<List<Debt>>
    suspend fun saveDebt(d: Debt): Long
    suspend fun deleteDebt(id: Long)
    fun recurring(): Flow<List<RecurringItem>>
    suspend fun saveRecurring(r: RecurringItem): Long
    suspend fun deleteRecurring(id: Long)
    /** Posts due items: automatic ones as cleared, the others as pending. Returns how many. */
    suspend fun postDueItems(today: CalendarDate, nowUtc: Long): Int
    fun shortcuts(): Flow<List<QuickShortcut>>
    suspend fun saveShortcut(x: QuickShortcut): Long
    suspend fun deleteShortcut(id: Long)
    fun ious(): Flow<List<Iou>>
    suspend fun saveIou(i: Iou): Long
    suspend fun deleteIou(id: Long)
    fun rules(): Flow<List<Rule>>
    suspend fun saveRule(r: Rule): Long
    suspend fun deleteRule(id: Long)
    fun trips(): Flow<List<MileageTrip>>
    suspend fun saveTrip(t: MileageTrip): Long
    suspend fun deleteTrip(id: Long)
    fun invoices(): Flow<List<Invoice>>
    suspend fun saveInvoice(i: Invoice): Long
    suspend fun deleteInvoice(id: Long)
    fun planned(): Flow<List<PlannedPurchase>>
    suspend fun savePlanned(p: PlannedPurchase): Long
    fun receipts(transactionId: Long?): Flow<List<Receipt>>
    suspend fun saveReceipt(r: Receipt): Long
    suspend fun deleteReceipt(id: Long)
    suspend fun importMapping(signature: String): String?
    suspend fun saveImportMapping(signature: String, name: String, mapping: String)
}

data class FxQuote(val base: String, val quote: String, val date: CalendarDate, val rateNanos: Long, val manual: Boolean)

interface FxRepository {
    fun quotes(): Flow<List<FxQuote>>
    /** Units of [to] per unit of [from]. A manual rate always beats a downloaded one. */
    suspend fun rate(from: String, to: String, on: CalendarDate? = null): Long?
    /** Good enough for a total when nothing better is known. Never written into an entry. */
    suspend fun rough(from: String, to: String): Long? = rate(from, to)
    suspend fun setManual(from: String, to: String, rateNanos: Long, date: CalendarDate)
    suspend fun clearManual(from: String, to: String)
    /** Optional free download; false when offline or switched off. */
    suspend fun refresh(base: String): Boolean
}

/**
 * Where encrypted backups can go. Drive's hidden app folder is the shipped implementation; a
 * household sync through shared Drive files, Supabase or Firebase would implement the same contract.
 * Implementations only ever see ciphertext.
 */
interface EncryptedBlobStore {
    data class Blob(val id: String, val name: String, val modifiedAt: Long, val size: Long)
    suspend fun list(): List<Blob>
    suspend fun upload(name: String, bytes: ByteArray)
    suspend fun download(id: String): ByteArray
    suspend fun delete(id: String)
}
