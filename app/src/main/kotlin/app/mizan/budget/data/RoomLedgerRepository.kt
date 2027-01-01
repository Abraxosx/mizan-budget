package app.mizan.budget.data

import androidx.paging.PagingSource
import androidx.room.withTransaction
import app.mizan.core.data.BulkEdit
import app.mizan.core.data.FxRepository
import app.mizan.core.data.IntegrityReport
import app.mizan.core.data.LedgerException
import app.mizan.core.data.LedgerRepository
import app.mizan.core.data.TrashItem
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountBalance
import app.mizan.core.domain.AuditEntry
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Iou
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.Rule
import app.mizan.core.domain.StarterCategory
import app.mizan.core.domain.Tag
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.Allocation
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.LedgerMath
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.Weekday
import app.mizan.core.parsing.AmountParser
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

data class TransactionFilter(
    val text: String = "",
    val accountId: Long? = null,
    val categoryId: Long? = null,
    /** Any of these, as a budget over several categories needs it. */
    val categoryIds: Set<Long> = emptySet(),
    val type: TxType? = null,
    val status: TxStatus? = null,
    val period: Period? = null,
    val payee: String? = null,
    val tagId: Long? = null,
    val taxOnly: Boolean = false,
    val scope: TxScope? = null,
    /** Only entries made by a scheduled bill or income. */
    val billsOnly: Boolean = false,
    /** Without entries of savings categories, which are saved and not spent. */
    val spent: Boolean = false,
    val uncategorized: Boolean = false,
    val weekday: Weekday? = null,
    /** Three-hour block of the day, 0 to 7. */
    val hours: Int? = null,
    val bucket: Bucket? = null,
) {
    val activeCount: Int
        get() = listOf(accountId, categoryId, type, status, period, payee, tagId, weekday, hours, bucket, scope).count { it != null } +
            listOf(taxOnly, billsOnly, spent, uncategorized, categoryIds.isNotEmpty()).count { it }
}

/** What Quick Add stores next to an entry. [shares] null means "leave the IOUs alone". */
class EntryExtras(val shares: List<Iou>? = null, val receipts: List<Receipt> = emptyList(), val suggestionId: Long? = null, val rule: Rule? = null, val moves: List<Allocation> = emptyList())

class RoomLedgerRepository(
    private val db: MizanDatabase,
    private val fx: FxRepository,
    private val baseCurrency: Flow<String>,
    private val now: () -> Long = System::currentTimeMillis,
) : LedgerRepository {
    private val dao = db.ledger()

    override fun accounts(): Flow<List<Account>> = dao.accounts().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    override fun categories(): Flow<List<Category>> = dao.categories().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    override fun tags(): Flow<List<Tag>> = dao.tags().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)

    override fun balances(): Flow<List<AccountBalance>> =
        combine(dao.accounts(), dao.balances(), fx.quotes(), baseCurrency) { accounts, rows, _, base ->
            val byId = rows.associateBy { it.accountId }
            accounts.map { a ->
                val r = byId[a.id]
                val current = r?.currentBalance ?: a.openingBalance
                val rate = if (a.currency == base) Fx.SCALE else fx.rough(a.currency, base)
                val inBase = rate?.let { Fx.convert(current, Currencies.of(a.currency), Currencies.of(base), it) } ?: 0L
                AccountBalance(a.toDomain(), current, r?.projectedBalance ?: a.openingBalance, inBase)
            }
        }.flowOn(Dispatchers.IO)

    override fun transactions(period: Period?): Flow<List<Transaction>> =
        dao.transactions(period?.start ?: MIN_DATE, period?.end ?: MAX_DATE).map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)

    /** Slips of the pen, the other alphabet, and plain words such as "coffee last week" or "over 50k". [names] gives a category in every language of the app. */
    fun search(text: String, s: FinanceState, names: (String) -> String): Pair<List<Long>, Boolean> {
        val q = app.mizan.core.parsing.SearchQuery.read(text, Currencies.of(s.settings.baseCurrency).decimals, s.today)
        val period = q.period; val low = q.min; val high = q.max
        val kinds = s.categories.associate { it.id to it.name + " " + names(it.name) }
        val found = s.transactions.filter { t ->
            val v = app.mizan.core.math.MoneyMath.abs(t.amount)
            (period == null || t.date in period) && (low == null || v >= low) && (high == null || v <= high) &&
                app.mizan.core.parsing.Search.matches(q.words, t.payee, t.note, kinds[t.categoryId].orEmpty(), s.account(t.accountId)?.name.orEmpty())
        }
        return found.map { it.id } to !q.plain
    }

    fun page(f: TransactionFilter, found: List<Long> = emptyList(), only: Boolean = false): PagingSource<Int, TransactionWithParts> = dao.page(
        // Percent signs and underscores are ordinary letters for a person who searches.
        f.text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"), f.accountId, f.type, f.status, f.period?.start, f.period?.end, f.payee, f.taxOnly, f.scope, f.billsOnly, f.spent, f.tagId, f.uncategorized, f.categoryId,
        f.weekday?.let { (it.ordinal + 1) % 7 }, f.hours, Clock.offset(), f.bucket, f.categoryIds.isNotEmpty(), f.categoryIds.toList(), found.take(MOST_FOUND), only,
    )

    override suspend fun saveAccount(a: Account): Long {
        if (a.name.isBlank()) throw LedgerException("Give the account a name.")
        val old = if (a.id != 0L) dao.account(a.id) else null
        // Existing entries keep their currency, so it cannot change underneath them.
        if (old != null && old.currency != a.currency && dao.entryCount(a.id) > 0) throw LedgerException("The currency cannot change once an account has entries. Add a new account for the other currency.")
        // A new account stands behind the others until somebody moves it.
        val id = dao.upsertAccount((if (a.id == 0L) a.copy(sortOrder = (dao.lastAccountOrder() ?: -1) + 1) else a).let { if (it.openedOn == null) it.copy(openedOn = old?.openedOn ?: Clock.today()) else it }.toEntity())
        return if (a.id != 0L) a.id else id
    }

    /** Accounts of an older copy get the day since when they count. */
    suspend fun tidy() = db.withTransaction { AccountsAndFood.tidy(db.openHelper.writableDatabase) }

    suspend fun saveAccounts(l: List<Account>) = db.withTransaction { l.forEach { saveAccount(it) } }

    suspend fun orderAccounts(ids: List<Long>) = db.withTransaction { ids.forEachIndexed { i, id -> dao.orderAccount(id, i) } }

    suspend fun orderCategories(ids: List<Long>) = db.withTransaction { ids.forEachIndexed { i, id -> dao.orderCategory(id, i) } }

    override suspend fun setAccountArchived(id: Long, archived: Boolean) = dao.archiveAccount(id, archived)

    override suspend fun saveCategory(c: Category): Long {
        if (c.name.isBlank()) throw LedgerException("Give the category a name.")
        if (c.parentId != null && c.parentId == c.id) throw LedgerException("A category cannot be placed inside itself. Choose another one.")
        val id = dao.upsertCategory(c.toEntity())
        return if (c.id != 0L) c.id else id
    }

    /** Adds what is missing of [wanted] and leaves everything that is there alone. Returns the new ids, for undo. */
    suspend fun addCategories(wanted: List<StarterCategory>): List<Long> = db.withTransaction {
        val there = dao.categoriesNow().toMutableList()
        val added = ArrayList<Long>()
        fun find(name: String, parent: Long?, kind: CategoryKind) = there.firstOrNull { it.kind == kind && it.parentId == parent && it.name.equals(name, true) }
        for (c in wanted) {
            // Someone who had "Fuel" on its own before gets "Vehicle" with the rest; their own "Fuel" stays where it is.
            val parent = find(c.name, null, c.kind)?.id ?: dao.upsertCategory(Category(name = c.name, kind = c.kind, bucket = c.bucket, icon = c.icon, color = c.color, sortOrder = there.size).toEntity()).also { added += it }
            c.children.forEachIndexed { i, x ->
                if (find(x.name, parent, c.kind) == null) added += dao.upsertCategory(Category(parentId = parent, name = x.name, kind = c.kind, bucket = c.bucket, icon = x.icon, color = c.color, sortOrder = i).toEntity())
            }
        }
        added
    }

    class ReadyBefore(val added: List<Long>, val archived: Map<Long, Boolean>)

    /** Brings the ready categories to what was ticked, in one go. Nothing is deleted: what is unticked is only hidden. */
    suspend fun applyReady(p: app.mizan.core.domain.ReadyPlan): ReadyBefore = db.withTransaction {
        val there = dao.categoriesNow()
        val before = there.filter { it.id in p.show || it.id in p.hide || it.parentId in p.hide }.associate { it.id to it.archived }
        p.show.forEach { dao.archiveOne(it, false) }
        p.hide.forEach { dao.archiveCategory(it, true) }
        ReadyBefore(addCategories(p.add), before)
    }
    suspend fun undoReady(b: ReadyBefore) = db.withTransaction {
        // Subcategories first, so none of them is left without its category.
        b.added.reversed().forEach { moveToTrash(TrashKind.CATEGORY, it) }
        b.archived.forEach { (id, was) -> dao.archiveOne(id, was) }
    }

    override suspend fun setCategoryArchived(id: Long, archived: Boolean) = db.withTransaction {
        if (!archived) dao.hiddenParent(id)?.let { dao.archiveOne(it, false) }
        dao.archiveCategory(id, archived)
    }

    /** Puts every category in [seen] into the state that stands there, in one step. */
    suspend fun setSeen(seen: Map<Long, Boolean>) = db.withTransaction { seen.forEach { (id, on) -> dao.archiveOne(id, !on) } }

    /** Undoes an import completely. Entries left in the trash would still count as "already in Mizan" the next time. */
    suspend fun erase(ids: Set<Long>): Int = db.withTransaction { ids.chunked(900).sumOf { dao.eraseTransactions(it) } }

    /** Takes the tag off every entry and returns which ones had it, so it can be put back. */
    suspend fun deleteTag(id: Long): List<Long> = db.withTransaction { dao.entriesWithTag(id).also { dao.deleteTag(id) } }
    suspend fun restoreTag(tag: Tag, entries: List<Long>) = db.withTransaction { dao.upsertTag(tag.toEntity()); dao.insertTags(entries.map { TransactionTagEntity(it, tag.id) }) }

    override suspend fun saveTag(t: Tag): Long {
        dao.tags().first().firstOrNull { it.name.equals(t.name.trim(), ignoreCase = true) && it.id != t.id }?.let { return it.id }
        val id = dao.upsertTag(t.copy(name = t.name.trim()).toEntity())
        return if (t.id != 0L) t.id else id
    }

    override suspend fun transaction(id: Long): Transaction? = dao.transaction(id)?.toDomain()

    override suspend fun save(draft: EntryDraft): Long = db.withTransaction { write(draft).also { if (draft.id != 0L && draft.type == TxType.TRANSFER) db.syncGoals() } }

    /** All or nothing: one bad row leaves the ledger untouched. */
    override suspend fun saveAll(drafts: List<EntryDraft>): Int = db.withTransaction {
        drafts.forEach { write(it) }
        drafts.size
    }

    /** Like [saveAll], and says which entries came of it. */
    suspend fun saveEntries(drafts: List<EntryDraft>): List<Long> = db.withTransaction { drafts.map { write(it) } }

    private suspend fun write(d: EntryDraft): Long {
        if (d.amount <= 0 && d.type != TxType.ADJUSTMENT) throw LedgerException("Enter an amount above zero.")
        val account = dao.openAccount(d.accountId) ?: throw LedgerException("Choose an account.")
        val old = if (d.id != 0L) dao.transaction(d.id) ?: throw LedgerException("This entry no longer exists. If it was deleted, look in the trash.") else null
        if (old != null && (old.tx.type == TxType.TRANSFER) != (d.type == TxType.TRANSFER)) {
            throw LedgerException("A transfer cannot be turned into another type. Delete it and add a new entry.")
        }
        return if (d.type == TxType.TRANSFER) writeTransfer(d, account, old) else writeEntry(d, account, old)
    }

    private suspend fun writeEntry(d: EntryDraft, account: AccountEntity, old: TransactionWithParts?): Long {
        if (d.splits.isNotEmpty() && LedgerMath.remainingToAllocate(d.amount, d.splits.map { it.amount }) != 0L) {
            throw LedgerException("The split parts must add up to the full amount.")
        }
        if (d.splits.any { it.amount <= 0 }) throw LedgerException("Every split part needs an amount above zero.")
        val signed = if (d.type == TxType.EXPENSE) -d.amount else d.amount
        val base = baseCurrency.first()
        val rate = lockedRate(account.currency, base, d.fxRateNanos, d.date, old?.tx)
        val stamp = now()
        val entity = TransactionEntity(
            id = d.id, type = d.type, accountId = d.accountId, amount = signed, currency = account.currency, date = d.date, utcMillis = d.utcMillis,
            categoryId = if (d.splits.isEmpty()) d.categoryId else d.splits.firstOrNull { it.categoryId != null }?.categoryId,
            payee = d.payee.trim(), note = d.note.trim(), status = d.status, transferGroup = null,
            baseAmount = Fx.convert(signed, Currencies.of(account.currency), Currencies.of(base), rate), baseCurrency = base, fxRateNanos = rate,
            scope = d.scope, taxDeductible = d.taxDeductible, excludeFromStats = d.excludeFromStats,
            fingerprint = d.fingerprint ?: old?.tx?.fingerprint, source = old?.tx?.source ?: d.source, recurringId = d.recurringId ?: old?.tx?.recurringId,
            createdAt = old?.tx?.createdAt ?: stamp, updatedAt = stamp, deletedAt = null,
        )
        val id = if (old == null) dao.insertTransaction(entity) else {
            dao.updateTransaction(entity)
            dao.insertAudit(changes(old.tx, entity, stamp))
            dao.clearSplits(d.id)
            dao.clearTags(d.id)
            db.linkChanged(d.id, MoneyMath.abs(old.tx.baseAmount), MoneyMath.abs(entity.baseAmount))
            d.id
        }
        if (d.splits.isNotEmpty()) dao.insertSplits(d.splits.map { SplitEntity(0, id, it.categoryId, it.amount, it.note, it.tagId, it.excluded) })
        if (d.tagIds.isNotEmpty()) dao.insertTags(d.tagIds.distinct().map { TransactionTagEntity(id, it) })
        return id
    }

    private suspend fun writeTransfer(d: EntryDraft, from: AccountEntity, old: TransactionWithParts?): Long {
        val toId = d.toAccountId ?: throw LedgerException("Choose where the money goes.")
        if (toId == d.accountId) throw LedgerException("Choose two different accounts.")
        val to = dao.openAccount(toId) ?: throw LedgerException("Choose where the money goes.")
        val explicit = d.toAmount
        val base = baseCurrency.first()
        // A typed rate always means "one unit of the foreign currency in the main currency".
        val foreign = if (from.currency != base) from.currency else to.currency
        val typed = d.fxRateNanos?.takeIf { foreign != base }
        val received = when {
            from.currency == to.currency -> d.amount
            explicit != null && explicit > 0 -> explicit
            else -> {
                val rate = when {
                    typed != null && to.currency == base -> typed
                    typed != null && from.currency == base -> Fx.inverse(typed)
                    else -> fx.rate(from.currency, to.currency, d.date)
                } ?: throw LedgerException("Add an exchange rate for this currency first.")
                Fx.convert(d.amount, Currencies.of(from.currency), Currencies.of(to.currency), rate)
            }
        }
        val group = old?.tx?.transferGroup ?: UUID.randomUUID().toString()
        val legs = if (old == null) emptyList() else dao.transferLegs(group)
        val stamp = now()

        suspend fun leg(existing: TransactionEntity?, account: AccountEntity, signed: Long): Long {
            val rate = lockedRate(account.currency, base, typed.takeIf { account.currency == foreign }, d.date, existing)
            val e = TransactionEntity(
                id = existing?.id ?: 0, type = TxType.TRANSFER, accountId = account.id, amount = signed, currency = account.currency, date = d.date, utcMillis = d.utcMillis,
                categoryId = null, payee = d.payee.trim(), note = d.note.trim(), status = d.status, transferGroup = group,
                baseAmount = Fx.convert(signed, Currencies.of(account.currency), Currencies.of(base), rate), baseCurrency = base, fxRateNanos = rate,
                scope = d.scope, taxDeductible = false, excludeFromStats = true,
                // Only the outgoing leg carries the bank's fingerprint, because the column is unique.
                fingerprint = if (signed < 0) d.fingerprint ?: existing?.fingerprint else existing?.fingerprint,
                source = existing?.source ?: d.source, recurringId = d.recurringId ?: existing?.recurringId,
                createdAt = existing?.createdAt ?: stamp, updatedAt = stamp, deletedAt = null,
            )
            if (existing == null) return dao.insertTransaction(e)
            dao.updateTransaction(e)
            dao.insertAudit(changes(existing, e, stamp))
            return e.id
        }

        val out = leg(legs.firstOrNull { it.amount < 0 }, from, -d.amount)
        val incoming = leg(legs.firstOrNull { it.amount > 0 }, to, received)
        return if (d.id == incoming) incoming else out
    }

    /** Explicit rate, then the rate already locked on the entry, then the best rate for that day. */
    private suspend fun lockedRate(currency: String, base: String, explicit: Long?, date: CalendarDate, old: TransactionEntity?): Long = when {
        currency == base -> Fx.SCALE
        explicit != null -> explicit
        old != null && old.currency == currency && old.baseCurrency == base -> old.fxRateNanos
        else -> fx.rate(currency, base, date) ?: throw LedgerException("Add an exchange rate for this currency first.")
    }

    private fun changes(a: TransactionEntity, b: TransactionEntity, at: Long): List<AuditEntity> {
        fun money(t: TransactionEntity) = AmountParser.toPlain(t.amount, Currencies.of(t.currency).decimals) + " " + t.currency
        return listOf(
            Triple("amount", money(a), money(b)),
            Triple("category", a.categoryId?.toString().orEmpty(), b.categoryId?.toString().orEmpty()),
            Triple("account", a.accountId.toString(), b.accountId.toString()),
            Triple("date", a.date.toString(), b.date.toString()),
            Triple("payee", a.payee, b.payee),
            Triple("note", a.note, b.note),
            Triple("status", a.status.name, b.status.name),
        ).filter { it.second != it.third }.map { (field, x, y) -> AuditEntity(transactionId = b.id, atUtcMillis = at, field = field, oldValue = x, newValue = y) }
    }

    override suspend fun setStatus(id: Long, status: TxStatus) {
        bulkEdit(setOf(id), BulkEdit(status = status))
    }

    override suspend fun bulkEdit(ids: Set<Long>, edit: BulkEdit): List<Transaction> = db.withTransaction {
        // Date and status belong to the whole transfer, so both legs follow.
        val linked = if (edit.date != null || edit.status != null) dao.linkedLegs(ids.toList()) else emptyList()
        val before = dao.transactionsByIds((ids + linked).toList())
        val stamp = now()
        val target = edit.accountId?.let { dao.openAccount(it) ?: throw LedgerException("Choose an account.") }
        val newDate = edit.date
        val newTag = edit.addTagId
        for (row in before) {
            val t = row.tx
            var e = t.copy(updatedAt = stamp, date = newDate ?: t.date, status = edit.status ?: t.status)
            if (newDate != null) e = e.copy(utcMillis = t.utcMillis + (newDate.epochDay - t.date.epochDay) * DAY)
            if (t.id in ids && t.type != TxType.TRANSFER) {
                if (edit.categoryId != null && row.splits.isEmpty()) e = e.copy(categoryId = edit.categoryId)
                if (target != null && target.id != t.accountId) {
                    if (target.currency != t.currency) throw LedgerException("Entries can only move to an account with the same currency. Choose another account.")
                    e = e.copy(accountId = target.id)
                }
            }
            dao.updateTransaction(e)
            dao.insertAudit(changes(t, e, stamp))
            if (newTag != null && t.id in ids) dao.insertTags(listOf(TransactionTagEntity(t.id, newTag)))
        }
        before.map { it.toDomain() }
    }

    override suspend fun setNote(id: Long, note: String) = db.withTransaction {
        val stamp = now()
        for (row in dao.transactionsByIds((dao.linkedLegs(listOf(id)) + id).distinct())) {
            val e = row.tx.copy(note = note.trim().take(NOTE), updatedAt = stamp)
            if (e.note == row.tx.note) continue
            dao.updateTransaction(e)
            dao.insertAudit(changes(row.tx, e, stamp))
        }
        db.syncGoals()
    }

    /** One part of a split entry has a note of its own. */
    suspend fun setSplitNote(splitId: Long, note: String) = dao.setSplitNote(splitId, note.trim().take(NOTE))

    override suspend fun restoreState(previous: List<Transaction>) = db.withTransaction {
        val stamp = now()
        for (p in previous) {
            val current = dao.transaction(p.id)?.tx ?: continue
            val e = current.copy(
                accountId = p.accountId, amount = p.amount, currency = p.currency, date = p.date, utcMillis = p.utcMillis, categoryId = p.categoryId,
                payee = p.payee, note = p.note, status = p.status, baseAmount = p.baseAmount, baseCurrency = p.baseCurrency, fxRateNanos = p.fxRateNanos,
                updatedAt = stamp, deletedAt = null,
            )
            dao.updateTransaction(e)
            dao.insertAudit(changes(current, e, stamp))
            dao.clearTags(p.id)
            if (p.tagIds.isNotEmpty()) dao.insertTags(p.tagIds.map { TransactionTagEntity(p.id, it) })
        }
    }

    override suspend fun trashTransactions(ids: Set<Long>): Set<Long> = db.withTransaction {
        val all = ids + dao.linkedLegs(ids.toList())
        val stamp = now()
        val gone = all.chunked(500).flatMap { db.links().deleted(it) }.toSet()
        dao.setDeleted(all.toList(), stamp, stamp)
        db.followLinks(all - gone, back = false)
        db.syncGoals()
        all
    }

    override suspend fun restoreTransactions(ids: Set<Long>) = db.withTransaction {
        val all = (ids + dao.linkedLegs(ids.toList())).toList()
        if (all.chunked(500).flatMap { dao.accountsOf(it) }.any { dao.openAccount(it) == null }) throw LedgerException("The account of this entry is in the trash. Restore the account first.")
        val gone = all.chunked(500).flatMap { db.links().deleted(it) }
        dao.setDeleted(all, null, now())
        db.followLinks(gone, back = true)
        db.syncGoals()
    }

    override fun history(transactionId: Long): Flow<List<AuditEntry>> =
        dao.audit(transactionId).map { l -> l.map { AuditEntry(it.id, it.transactionId, it.atUtcMillis, it.field, it.oldValue, it.newValue) } }.flowOn(Dispatchers.IO)

    override suspend fun payeeSuggestions(prefix: String): List<Transaction> = dao.suggestions(prefix.trim()).map { it.toDomain() }

    // SQLite limits the number of bound values, so long imports are checked in slices.
    override suspend fun knownFingerprints(candidates: Collection<String>): Set<String> =
        candidates.chunked(500).flatMap { dao.knownFingerprints(it) }.toSet()

    /** The entry and everything that belongs to it. Either all of it is stored or none of it. */
    suspend fun saveEntry(draft: EntryDraft, extras: EntryExtras): Long = db.withTransaction {
        val plans = db.planning()
        val id = save(draft)
        extras.shares?.let { shares ->
            // Shares already paid back are history, so an edit only rebuilds the open ones.
            plans.deleteOpenIousOf(id)
            for (s in shares) plans.upsertIou(s.copy(transactionId = id).toEntity())
        }
        for (r in extras.receipts) plans.upsertReceipt(r.copy(transactionId = id).toEntity())
        extras.suggestionId?.let { plans.deleteSuggestion(it) }
        if (extras.moves.isNotEmpty()) db.modules().upsertAllocations(extras.moves.map { it.toEntity() })
        extras.rule?.let { plans.upsertRule(it.toEntity()) }
        id
    }

    /** Records the money coming back and closes the IOU in one step. */
    suspend fun settle(iou: Iou, draft: EntryDraft, on: CalendarDate): Long = db.withTransaction {
        val id = save(draft)
        db.planning().upsertIou(iou.copy(settledOn = on).toEntity())
        if (iou.id != 0L) db.links().link(EntryLinkEntity(id, LinkKind.IOU.name, iou.id, draft.amount))
        id
    }

    /** An entry that pays for something a tool keeps track of. Both change together, also when the entry is deleted or corrected later. */
    suspend fun saveLinked(draft: EntryDraft, kind: LinkKind, ref: Long, amount: Long? = null, currency: String = "", rate: app.mizan.core.math.CrossRate? = null): Long = db.withTransaction {
        val id = save(draft)
        db.links().link(EntryLinkEntity(id, kind.name, ref, amount ?: MoneyMath.abs(dao.transaction(id)!!.tx.baseAmount), currency, rate?.nanos, rate?.unit?.code.orEmpty()))
        db.followLinks(listOf(id), back = true)
        id
    }

    override suspend fun reconcile(accountId: Long, actualBalance: Long, date: CalendarDate, note: String): Long? = db.withTransaction {
        val current = dao.balancesNow().first { it.accountId == accountId }.currentBalance
        val difference = LedgerMath.reconciliationEntry(current, actualBalance) ?: return@withTransaction null
        save(
            EntryDraft(type = TxType.ADJUSTMENT, accountId = accountId, amount = difference, date = date, utcMillis = now(), note = note, excludeFromStats = true, source = TxSource.RECONCILE),
        )
    }

    /** Recomputes everything from the raw rows in Kotlin and compares it with what SQL reports. */
    override suspend fun checkIntegrity(): IntegrityReport = db.withTransaction {
        val accounts = dao.accountsNow()
        val reported = dao.balancesNow().associate { it.accountId to it.projectedBalance }
        val live = dao.allRaw().filter { it.deletedAt == null }
        val byAccount = live.groupBy { it.accountId }
        val splits = dao.allSplits().groupBy { it.transactionId }
        val knownAccounts = accounts.map { it.id }.toSet()
        IntegrityReport(
            accountsChecked = accounts.size,
            transactionsChecked = live.size,
            balanceMismatches = accounts.count { a -> LedgerMath.balance(a.openingBalance, byAccount[a.id].orEmpty().map { it.amount }) != reported[a.id] },
            brokenTransfers = live.filter { it.type == TxType.TRANSFER }.groupBy { it.transferGroup }.count { (group, legs) ->
                group == null || legs.size != 2 || legs.count { it.amount < 0 } != 1 || (legs[0].currency == legs[1].currency && legs[0].amount != -legs[1].amount)
            },
            brokenSplits = live.count { t -> splits[t.id]?.let { s -> MoneyMath.sum(s.map { it.amount }) != MoneyMath.abs(t.amount) } == true },
            orphans = live.count { it.accountId !in knownAccounts },
        )
    }

    /** Re-expresses the whole ledger in a new main currency. Rolls back if any rate is missing. */
    suspend fun rebase(newBase: String) = db.withTransaction {
        val oldBase = baseCurrency.first()
        if (oldBase == newBase) return@withTransaction
        rebasePlans(oldBase, newBase)
        for (t in dao.allRaw()) {
            val rate = if (t.currency == newBase) Fx.SCALE else fx.rate(t.currency, newBase, t.date) ?: throw LedgerException("Add an exchange rate for this currency first.")
            dao.setBase(t.id, Fx.convert(t.amount, Currencies.of(t.currency), Currencies.of(newBase), rate), newBase, rate)
        }
        db.syncGoals()
    }

    /** True when every entry is already kept in [currency], so an interrupted change had in fact finished. */
    suspend fun isKeptIn(currency: String): Boolean = dao.allRaw().let { l -> l.isNotEmpty() && l.all { it.baseCurrency == currency } }

    /** Budgets, goals and debts are plans, not history, so they move at the newest rate. */
    private suspend fun rebasePlans(oldBase: String, newBase: String) {
        val p = db.planning()
        val budgets = p.allBudgets(); val adjustments = p.allAdjustments(); val goals = p.allGoals(); val contributions = p.allContributions()
        val debts = p.allDebts(); val planned = p.allPlanned(); val trips = p.allTrips()
        if (listOf(budgets, goals, debts, planned, trips).all { it.isEmpty() }) return
        val rate = fx.rate(oldBase, newBase) ?: throw LedgerException("Add an exchange rate for this currency first.")
        val from = Currencies.of(oldBase)
        val to = Currencies.of(newBase)
        fun Long.moved() = Fx.convert(this, from, to, rate)
        p.updateBudgets(budgets.map { it.copy(limitAmount = it.limitAmount.moved()) })
        p.updateAdjustments(adjustments.map { it.copy(amount = it.amount.moved()) })
        p.updateGoals(goals.map { it.copy(target = it.target.moved(), saved = it.saved.moved(), monthly = it.monthly.moved()) })
        p.updateContributions(contributions.map { it.copy(amount = it.amount.moved()) })
        p.updateDebts(debts.map { if (it.currency == newBase) it.copy(currency = "") else if (it.currency.isNotEmpty()) it else it.copy(balance = it.balance.moved(), minimum = it.minimum.moved(), original = it.original.moved()) })
        p.updatePlanned(planned.map { it.copy(amount = it.amount.moved()) })
        p.updateTrips(trips.map { it.copy(ratePerKm = it.ratePerKm.moved()) })
    }

    override fun trash(): Flow<List<TrashItem>> = combine(
        dao.trashedTransactions(), dao.trashedAccounts(), dao.trashedCategories(), db.planning().trashedBudgets(), db.planning().trashedGoals(),
    ) { tx, accounts, categories, budgets, goals ->
        val gone = accounts.map { it.id }.toSet()
        val single = tx.filter { it.accountId !in gone && (it.transferGroup == null || it.amount < 0) }
        val items = single.map { TrashItem(TrashKind.TRANSACTION, it.id, it.payee.ifBlank { it.note }, it.amount, it.currency, it.deletedAt ?: 0) } +
            accounts.map { TrashItem(TrashKind.ACCOUNT, it.id, it.name, null, null, it.deletedAt ?: 0) } +
            categories.map { TrashItem(TrashKind.CATEGORY, it.id, it.name, null, null, it.deletedAt ?: 0) } +
            budgets.map { TrashItem(TrashKind.BUDGET, it.id, it.name, it.limitAmount, null, it.deletedAt ?: 0) } +
            goals.map { TrashItem(TrashKind.GOAL, it.id, it.name, it.target, null, it.deletedAt ?: 0) }
        items.sortedByDescending { it.deletedAt }
    }.flowOn(Dispatchers.IO)

    override suspend fun moveToTrash(kind: TrashKind, id: Long) {
        val stamp = now()
        when (kind) {
            TrashKind.TRANSACTION -> trashTransactions(setOf(id))
            TrashKind.ACCOUNT -> db.withTransaction {
                dao.trashEntriesOf(id, stamp)
                // The other side of a transfer cannot stay behind on its own.
                dao.setGroupsDeleted(dao.groupsTrashedWith(id, stamp), stamp, stamp)
                dao.setAccountDeleted(id, stamp)
                db.syncGoals()
            }
            TrashKind.CATEGORY -> dao.setCategoryDeleted(id, stamp)
            TrashKind.BUDGET -> db.planning().setBudgetDeleted(id, stamp)
            TrashKind.GOAL -> db.planning().setGoalDeleted(id, stamp)
        }
    }

    override suspend fun restore(item: TrashItem) {
        when (item.kind) {
            TrashKind.TRANSACTION -> restoreTransactions(setOf(item.id))
            TrashKind.ACCOUNT -> db.withTransaction {
                val groups = dao.groupsTrashedWith(item.id, item.deletedAt)
                dao.setAccountDeleted(item.id, null)
                dao.restoreEntriesOf(item.id, item.deletedAt)
                dao.setGroupsDeleted(groups, null, now())
                db.syncGoals()
            }
            TrashKind.CATEGORY -> dao.setCategoryDeleted(item.id, null)
            TrashKind.BUDGET -> db.planning().setBudgetDeleted(item.id, null)
            TrashKind.GOAL -> db.planning().setGoalDeleted(item.id, null)
        }
    }

    override suspend fun purgeTrash(olderThanMillis: Long): Int = db.withTransaction {
        // Otherwise a debt or a photo would come back without the entry it belongs to.
        db.planning().purgeIous(olderThanMillis)
        db.planning().purgeReceipts(olderThanMillis); db.planning().purgeReceiptTexts(olderThanMillis)
        dao.purgeTransactions(olderThanMillis) + dao.purgeAccounts(olderThanMillis) + dao.purgeCategories(olderThanMillis) +
            db.planning().purgeBudgets(olderThanMillis) + db.planning().purgeGoals(olderThanMillis)
    }

    companion object {
        private const val DAY = 86_400_000L
        const val MOST_FOUND = 8_000
        const val NOTE = 500
        val MIN_DATE: CalendarDate = CalendarDate.of(1900, 1, 1)
        val MAX_DATE: CalendarDate = CalendarDate.of(9999, 12, 31)
    }
}

/** Brings every goal in line with the transfers that filled it, whatever happened to them. */
internal suspend fun MizanDatabase.syncGoals() {
    val plans = planning()
    val linked = plans.linkedContributions()
    if (linked.isEmpty()) return
    val arrived = plans.arrivedInGoals().associateBy { it.transferGroup }
    for (c in linked) {
        val t = arrived[c.transferGroup]
        val amount = t?.baseAmount ?: 0L
        if (amount == c.amount && (t == null || t.date == c.date && t.note == c.note)) continue
        plans.updateContributions(listOf(c.copy(amount = amount, date = t?.date ?: c.date, note = t?.note ?: c.note)))
        plans.addToGoal(c.goalId, MoneyMath.sub(amount, c.amount))
    }
}
