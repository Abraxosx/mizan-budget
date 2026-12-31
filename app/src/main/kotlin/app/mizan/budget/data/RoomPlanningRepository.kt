package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.core.data.LedgerException
import app.mizan.core.data.LedgerRepository
import app.mizan.core.data.PlanningRepository
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.BillInsight
import app.mizan.core.domain.BillPresets
import app.mizan.core.domain.BillPrice
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Invoice
import app.mizan.core.domain.Iou
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.PlannedPurchase
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.Renewals
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Rule
import app.mizan.core.domain.SavingsAnalytics
import app.mizan.core.domain.SubscriptionInfo
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.RolloverMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

class RoomPlanningRepository(private val db: MizanDatabase, private val ledger: LedgerRepository, private val fx: app.mizan.core.data.FxRepository) : PlanningRepository {
    private val dao = db.planning()

    private fun <A, B> Flow<List<A>>.each(f: (A) -> B): Flow<List<B>> = map { l -> l.map(f) }.flowOn(Dispatchers.IO)
    private fun named(name: String) { if (name.isBlank()) throw LedgerException("Give it a name.") }

    override fun budgets(): Flow<List<Budget>> = dao.budgets().each { it.toDomain() }
    override fun budgetAdjustments(): Flow<Map<Long, Map<CalendarDate, Long>>> =
        dao.adjustments().map { l -> l.groupBy { it.budgetId }.mapValues { (_, v) -> v.groupBy { it.periodStart }.mapValues { (_, x) -> x.sumOf { it.amount } } } }.flowOn(Dispatchers.IO)

    override suspend fun saveBudget(b: Budget): Long {
        named(b.name)
        if (b.limit <= 0 && b.shareBps == null) throw LedgerException("Enter an amount above zero.")
        share(b.shareBps)
        return dao.upsertBudget(b.toEntity()).let { if (b.id != 0L) b.id else it }
    }

    private fun share(bps: Long?) { if (bps != null && bps !in 1..MoneyMath.BPS) throw LedgerException("Enter a percentage from 1 to 100.") }

    /** What the limits were before a change, for taking it back. */
    class LimitsBefore internal constructor(internal val old: List<BudgetEntity>, internal val added: List<Long>, internal val category: Long? = null) { val changed: Boolean get() = old.isNotEmpty() || added.isNotEmpty() }

    /**
     * One monthly limit for each category, all or nothing. Zero takes a limit away. Limits over several categories stay as
     * they are. [savings] is the limit of the category that stands for saving, which is made when it is missing.
     * [shares] and [savingsShare] hold the limits that are a percentage of the income; the amount beside them is what that is today.
     */
    suspend fun setLimits(chosen: Map<Long, Long>, start: CalendarDate, rollover: RolloverMode? = null, savings: Long? = null, shares: Map<Long, Long> = emptyMap(), savingsShare: Long? = null): LimitsBefore = db.withTransaction {
        val there = db.ledger().categoriesNow().map { it.toDomain() }
        val aside = SavingsAnalytics.category(there)?.id
        val made = if (savings != null && (savings > 0 || savingsShare != null) && aside == null) ledger.saveCategory(Category(name = "Savings", kind = CategoryKind.EXPENSE, bucket = Bucket.SAVINGS, icon = "savings", color = 0xFF2A9D8F.toInt(), sortOrder = there.size)) else null
        val limits = chosen + listOfNotNull((aside ?: made)?.let { id -> savings?.let { id to it } })
        val parts = shares + listOfNotNull((aside ?: made)?.let { id -> savingsShare?.let { id to it } })
        if (limits.values.any { it < 0 }) throw LedgerException("Amounts cannot be negative.")
        parts.values.forEach(::share)
        val now = dao.budgetsNow()
        val names = db.ledger().categoriesNow().associate { it.id to it.name }
        val old = ArrayList<BudgetEntity>()
        val added = ArrayList<Long>()
        for ((id, limit) in limits) {
            val own = now.filter { it.categoryIds == "$id" }
            val name = names[id] ?: continue
            val part = parts[id]
            if (limit == 0L && part == null) own.forEach { old += it; dao.setBudgetDeleted(it.id, System.currentTimeMillis()) }
            else own.firstOrNull()?.let { b ->
                val next = b.copy(limitAmount = limit, rollover = rollover ?: b.rollover, shareBps = part)
                if (next != b) { old += b; dao.upsertBudget(next) }
            } ?: run { added += dao.upsertBudget(BudgetEntity(name = name, categoryIds = "$id", limitAmount = limit, rollover = rollover ?: RolloverMode.NONE, startDate = start, shareBps = part)) }
        }
        LimitsBefore(old, added, made)
    }

    suspend fun undoLimits(before: LimitsBefore) = db.withTransaction {
        before.added.forEach { dao.deleteBudget(it) }
        before.old.forEach { dao.upsertBudget(it) }
        before.category?.let { ledger.moveToTrash(TrashKind.CATEGORY, it) }
        Unit
    }

    /** A category and its monthly limit in one step. A limit that carries the old name of the category takes the new one. */
    suspend fun saveCategory(c: Category, limit: Long, rollover: RolloverMode, start: CalendarDate, share: Long? = null): Long = db.withTransaction {
        val id = changeCategory(c)
        if (c.kind == CategoryKind.EXPENSE) setLimits(mapOf(id to limit), start, rollover, shares = listOfNotNull(share?.let { id to it }).toMap())
        id
    }

    /** The category alone; its limit stays as it is, under the new name. */
    suspend fun changeCategory(c: Category): Long = db.withTransaction {
        val before = db.ledger().categoriesNow().firstOrNull { it.id == c.id && c.id != 0L }?.name
        val id = ledger.saveCategory(c)
        if (before != null && before != c.name) dao.budgetsNow().filter { it.categoryIds == "$id" && it.name == before }.forEach { dao.upsertBudget(it.copy(name = c.name)) }
        id
    }

    /** What [putInSavings] stored, for taking it back. */
    class Saved internal constructor(val transactionId: Long?, internal val contributionId: Long?, internal val goalId: Long?, internal val amount: Long, val newAccountId: Long?)

    /**
     * Moves money into a savings account or a goal in one step. A goal kept in a savings account gets both the transfer
     * and the mark, and a goal without an account only the mark. With neither, a first savings account is opened.
     */
    suspend fun putInSavings(draft: EntryDraft, goalId: Long?, inBase: Long, newAccount: String): Saved = db.withTransaction {
        if (draft.amount <= 0) throw LedgerException("Enter an amount above zero.")
        val goal = goalId?.let { dao.goal(it) ?: throw LedgerException("This goal no longer exists. Choose another one.") }
        val from = db.ledger().openAccount(draft.accountId) ?: throw LedgerException("Choose an account.")
        val home = goal?.accountId?.let { db.ledger().openAccount(it) }?.takeIf { it.savings && !it.archived && it.id != from.id }?.id
        if (goal != null && home == null) {
            dao.addToGoal(goal.id, inBase)
            return@withTransaction Saved(null, dao.insertContribution(GoalContributionEntity(goalId = goal.id, amount = inBase, date = draft.date, note = draft.note.trim())), goal.id, inBase, null)
        }
        val opened = if (goal == null && draft.toAccountId == null) openSavings(newAccount, from.currency) else null
        val id = ledger.save(draft.copy(type = TxType.TRANSFER, toAccountId = home ?: draft.toAccountId ?: opened))
        if (goal != null) {
            dao.insertContribution(GoalContributionEntity(goalId = goal.id, amount = 0, date = draft.date, transferGroup = db.ledger().transaction(id)?.tx?.transferGroup))
            db.syncGoals()
        }
        Saved(id, null, null, 0, opened)
    }

    suspend fun undoSavings(s: Saved) = db.withTransaction {
        s.transactionId?.let { ledger.trashTransactions(setOf(it)) }
        if (s.contributionId != null && s.goalId != null) { dao.deleteContribution(s.contributionId); dao.addToGoal(s.goalId, -s.amount) }
        s.newAccountId?.let { ledger.moveToTrash(TrashKind.ACCOUNT, it) }
        Unit
    }

    private suspend fun openSavings(name: String, currency: String): Long = ledger.saveAccount(Account(name = name, type = AccountType.SAVINGS, currency = currency, color = 0xFF2563A8.toInt(), sortOrder = db.ledger().accountsNow().size))

    /** A goal whose money lies in the first savings account, which is opened when there is none yet. */
    suspend fun startGoal(name: String, target: Long, currency: String, newAccount: String): Long = db.withTransaction {
        val open = db.ledger().accountsNow().filter { it.savings && !it.archived && it.deletedAt == null }
        saveGoal(Goal(name = name.trim(), kind = GoalKind.SAVINGS, target = target, accountId = (open.firstOrNull { it.currency == currency } ?: open.firstOrNull())?.id ?: openSavings(newAccount, currency)))
    }

    override suspend fun moveBudgetToGoal(budgetId: Long, goalId: Long, amount: Long, periodStart: CalendarDate): Unit = db.withTransaction {
        dao.insertAdjustment(BudgetAdjustmentEntity(budgetId = budgetId, periodStart = periodStart, amount = -amount))
        dao.addToGoal(goalId, amount)
        dao.insertContribution(GoalContributionEntity(goalId = goalId, amount = amount, date = periodStart))
        Unit
    }

    override fun goals(): Flow<List<Goal>> = dao.goals().each { it.toDomain() }
    override suspend fun saveGoal(g: Goal): Long {
        named(g.name)
        if (g.target <= 0) throw LedgerException("Enter an amount above zero.")
        return dao.upsertGoal(g.toEntity()).let { if (g.id != 0L) g.id else it }
    }

    /** Like [contribute], and says which one it was, so that exactly this can be taken back. */
    suspend fun contributeId(goalId: Long, amount: Long, date: CalendarDate, note: String): Long = db.withTransaction {
        dao.addToGoal(goalId, amount); dao.insertContribution(GoalContributionEntity(goalId = goalId, amount = amount, date = date, note = note.trim()))
    }
    suspend fun takeBack(id: Long, goalId: Long, amount: Long) = db.withTransaction { dao.deleteContribution(id); dao.addToGoal(goalId, -amount) }

    override suspend fun contribute(goalId: Long, amount: Long, date: CalendarDate, note: String): Unit = db.withTransaction {
        dao.addToGoal(goalId, amount)
        dao.insertContribution(GoalContributionEntity(goalId = goalId, amount = amount, date = date, note = note.trim()))
        Unit
    }

    /** Changes what is written about money that went into a goal. A transfer behind it keeps its own note in step. */
    suspend fun noteOnContribution(id: Long, note: String) = db.withTransaction {
        val c = dao.allContributions().firstOrNull { it.id == id } ?: return@withTransaction
        val transfer = c.transferGroup?.let { db.ledger().transferLegs(it).firstOrNull() }
        if (transfer != null) ledger.setNote(transfer.id, note) else dao.updateContributions(listOf(c.copy(note = note.trim().take(RoomLedgerRepository.NOTE))))
        Unit
    }

    override fun debts(): Flow<List<Debt>> = dao.debts().each { it.toDomain() }
    override suspend fun saveDebt(d: Debt): Long {
        named(d.name)
        if (d.balance < 0 || d.aprBps < 0 || d.minimum < 0) throw LedgerException("Amounts cannot be negative.")
        return dao.upsertDebt(d.toEntity()).let { if (d.id != 0L) d.id else it }
    }
    override suspend fun deleteDebt(id: Long) = dao.deleteDebt(id)

    override fun recurring(): Flow<List<RecurringItem>> = dao.recurring().each { it.toDomain() }
    override suspend fun saveRecurring(item: RecurringItem): Long {
        // A guess or the rate of today is only shown. What was typed is what is stored.
        val r = item.stored()
        named(r.name)
        if (r.amount <= 0) throw LedgerException("Enter an amount above zero.")
        return db.withTransaction {
            val old = if (r.id != 0L) dao.recurringNow(r.id) else null
            val id = dao.upsertRecurring(r.toEntity()).let { if (r.id != 0L) r.id else it }
            // Every change of the price is remembered, so that a bill that gets dearer can be noticed.
            if (r.type == TxType.EXPENSE && old?.amount != r.amount) {
                val known = dao.pricesNow(id); val today = Clock.today()
                if (known.isEmpty() && old != null) dao.upsertPrice(RecurringPriceEntity(recurringId = id, date = minOf(old.anchor, today.plusDays(-1)), amount = old.amount))
                // Two changes on one day are a correction.
                dao.upsertPrice(known.lastOrNull()?.takeIf { it.date == today && known.size > 1 }?.copy(amount = r.amount) ?: RecurringPriceEntity(recurringId = id, date = if (known.isEmpty() && old == null) minOf(r.recurrence.anchor, today) else today, amount = r.amount))
            }
            if (!r.subscription) dao.deleteSubscription(id) else if (dao.subscription(id) == null) dao.upsertSubscription(SubscriptionInfo(id, BillPresets.guess(r.name)?.key.orEmpty()).toEntity())
            id
        }
    }

    fun subscriptionInfo(): Flow<Map<Long, SubscriptionInfo>> = dao.subscriptions().map { l -> l.associate { it.recurringId to it.toDomain() } }.flowOn(Dispatchers.IO)
    fun billPrices(): Flow<Map<Long, List<BillPrice>>> = dao.prices().map { l -> l.map { BillPrice(it.recurringId, it.date, it.amount) }.groupBy { it.recurringId } }.flowOn(Dispatchers.IO)

    /** The bill and what makes it a subscription, together. */
    suspend fun saveSubscription(r: RecurringItem, info: SubscriptionInfo): Long = db.withTransaction { val id = saveRecurring(r.copy(subscription = true)); dao.upsertSubscription(info.copy(recurringId = id).toEntity()); id }

    /** Stops the payments and keeps everything else, or goes on with the next payment that is not over yet. */
    suspend fun pause(id: Long, on: Boolean, today: CalendarDate) = db.withTransaction {
        val r = dao.recurringNow(id)?.toDomain() ?: throw LedgerException("This no longer exists.")
        val info = dao.subscription(id)
        if (on || info == null) { dao.upsertRecurring((if (on) r.copy(active = false) else BillInsight.resume(r, today)).toEntity()); info?.let { dao.upsertSubscription(it.copy(pausedOn = today)) } }
        else Renewals.resume(r, info.toDomain(), today).let { (x, i) -> dao.upsertRecurring(x.toEntity()); dao.upsertSubscription(i.toEntity()) }
        Unit
    }

    // ---- what stands on receipts

    fun receiptTexts(): Flow<List<ReceiptTextEntity>> = dao.receiptTexts().flowOn(Dispatchers.IO)
    suspend fun saveReceiptText(x: ReceiptTextEntity): Long = dao.upsertReceiptText(x).let { if (x.id != 0L) x.id else it }

    /** A receipt with its pages and its words. Without an entry it is only kept, and no balance changes. */
    suspend fun keepReceipt(x: ReceiptTextEntity, files: List<String>): Long = db.withTransaction {
        val id = saveReceiptText(x)
        files.forEachIndexed { i, n -> dao.upsertReceipt(ReceiptEntity(transactionId = x.transactionId, fileName = n, createdAt = x.createdAt, warrantyUntil = x.warrantyUntil, page = i, textId = id)) }
        id
    }
    suspend fun changeKept(x: ReceiptTextEntity) = db.withTransaction { dao.upsertReceiptText(x); dao.receiptsOfText(x.id).forEach { dao.upsertReceipt(it.copy(warrantyUntil = x.warrantyUntil, transactionId = x.transactionId)) } }
    /** Returns the pages, so that Undo can bring them back. */
    suspend fun dropKept(x: ReceiptTextEntity): List<Receipt> = db.withTransaction { val l = dao.receiptsOfText(x.id); l.forEach { dao.deleteReceipt(it) }; dao.deleteReceiptText(x.id); l.map { it.toDomain() } }
    suspend fun restoreKept(x: ReceiptTextEntity, pages: List<Receipt>) = db.withTransaction { dao.upsertReceiptText(x); pages.forEach { dao.upsertReceipt(it.toEntity()) } }

    override suspend fun deleteRecurring(id: Long) = dao.deleteRecurring(id)

    override suspend fun postDueItems(today: CalendarDate, nowUtc: Long): Int {
        var posted = 0
        dao.endSubscriptions(today)
        for (row in dao.due(today)) {
            // One transaction per item: a missing exchange rate on one bill must not block the others.
            posted += runCatching {
                db.withTransaction {
                    // Read again inside the transaction: the app and the background job can both start at once.
                    val item = dao.stillDue(row.id, today)?.toDomain() ?: return@withTransaction 0
                    var next: CalendarDate? = item.nextDate
                    var n = 0
                    val last = item.recurrence.until
                    // With an end before the next payment nothing is paid any more.
                    if (item.subscription && last != null && item.nextDate > last) return@withTransaction 0
                    while (next != null && next <= today && n < MAX_CATCH_UP) {
                        val due = next
                        ledger.save(
                            EntryDraft(
                                type = item.type, accountId = item.accountId, toAccountId = item.toAccountId, amount = priceNow(item, due), date = due,
                                utcMillis = nowUtc - due.daysUntil(today) * 86_400_000L, categoryId = item.categoryId, payee = item.name, note = item.note,
                                status = if (item.autoPost) TxStatus.CLEARED else TxStatus.PENDING, source = TxSource.RECURRING, recurringId = item.id,
                            ),
                        )
                        n++
                        next = item.recurrence.nextOnOrAfter(due.plusDays(1))
                    }
                    // A subscription runs until its end day, also after the last payment.
                    val rest = if (next == null && item.subscription) item.recurrence.copy(until = null).nextOnOrAfter(today.plusDays(1)) else null
                    dao.upsertRecurring(item.copy(nextDate = next ?: rest ?: item.nextDate, active = next != null || rest != null).toEntity())
                    n
                }
            }.getOrDefault(0)
        }
        return posted
    }

    /** What a bill costs in the account that pays it. One in dollars follows the rate of its day. */
    suspend fun priceNow(r: RecurringItem, day: CalendarDate, account: Long = r.accountId): Long {
        val to = db.ledger().openAccount(account)?.currency ?: throw LedgerException("Choose an account.")
        val (amount, from) = r.foreign?.let { it.amount to it.currency } ?: (r.amount to (db.ledger().openAccount(r.accountId)?.currency ?: to))
        if (from == to) return amount
        val rate = fx.rate(from, to, day) ?: fx.rough(from, to) ?: return if (account == r.accountId) r.amount else throw LedgerException("Add an exchange rate for this currency first.")
        return app.mizan.core.math.Fx.convert(amount, app.mizan.core.math.Currencies.of(from), app.mizan.core.math.Currencies.of(to), rate)
    }

    /** Everything that is stored, also the guesses that were dismissed. [app.mizan.core.domain.Shortcuts.own] leaves those out. */
    override fun shortcuts(): Flow<List<QuickShortcut>> = dao.shortcuts().each { it.toDomain() }
    override suspend fun saveShortcut(x: QuickShortcut): Long {
        named(x.name)
        if ((x.amount ?: 1) <= 0) throw LedgerException("Enter an amount above zero.")
        val currency = x.accountId?.let { db.ledger().openAccount(it)?.currency } ?: x.currency
        val order = if (x.id == 0L && x.sortOrder == 0) (dao.shortcuts().first().maxOfOrNull { it.sortOrder } ?: 0) + 1 else x.sortOrder
        return dao.upsertShortcut(x.copy(currency = currency, sortOrder = order).toEntity()).let { if (x.id != 0L) x.id else it }
    }
    override suspend fun deleteShortcut(id: Long) = dao.deleteShortcut(id)
    suspend fun orderShortcuts(ids: List<Long>) = db.withTransaction { ids.forEachIndexed { i, id -> dao.orderShortcut(id, i + 1) } }

    /** What a tap on a shortcut wrote, for taking it back. */
    class Tapped internal constructor(val transactionId: Long?, internal val saved: Saved?, internal val shortcut: QuickShortcutEntity?)

    /** Writes the entry of a shortcut and counts the use, both or neither. */
    suspend fun tap(x: QuickShortcut, draft: EntryDraft, inBase: Long): Tapped = db.withTransaction {
        val before = if (x.id != 0L) dao.shortcut(x.id) else null
        val saved = if (x.type == TxType.TRANSFER) putInSavings(draft, x.goalId, inBase, "Savings") else null
        val id = if (saved != null) saved.transactionId else ledger.save(draft)
        if (before != null) dao.usedShortcut(before.id, draft.utcMillis)
        Tapped(id, saved, before)
    }

    suspend fun undoTap(t: Tapped) = db.withTransaction {
        if (t.saved != null) undoSavings(t.saved) else t.transactionId?.let { ledger.trashTransactions(setOf(it)) }
        // Only the count goes back. The shortcut itself may have been edited since.
        t.shortcut?.let { old -> dao.shortcut(old.id)?.let { now -> dao.upsertShortcut(now.copy(uses = old.uses, lastUsedAt = old.lastUsedAt)) } }
        Unit
    }

    fun changes(): Flow<List<ChangeLogEntity>> = dao.changes().flowOn(Dispatchers.IO)

    override fun ious(): Flow<List<Iou>> = dao.ious().each { it.toDomain() }
    override suspend fun saveIou(i: Iou): Long { named(i.person); return dao.upsertIou(i.toEntity()) }
    suspend fun iousOf(transactionId: Long): List<Iou> = dao.iousOf(transactionId).map { it.toDomain() }
    override suspend fun deleteIou(id: Long) = dao.deleteIou(id)

    override fun rules(): Flow<List<Rule>> = dao.rules().each { it.toDomain() }
    override suspend fun saveRule(r: Rule): Long { named(r.name); return dao.upsertRule(r.toEntity()) }
    override suspend fun deleteRule(id: Long) = dao.deleteRule(id)

    override fun trips(): Flow<List<MileageTrip>> = dao.trips().each { it.toDomain() }
    override suspend fun saveTrip(t: MileageTrip): Long = dao.upsertTrip(t.toEntity())
    override suspend fun deleteTrip(id: Long) = dao.deleteTrip(id)

    override fun invoices(): Flow<List<Invoice>> = dao.invoices().each { it.toDomain() }
    override suspend fun saveInvoice(i: Invoice): Long { named(i.client); return dao.upsertInvoice(i.toEntity()) }
    override suspend fun deleteInvoice(id: Long) = dao.deleteInvoice(id)

    override fun planned(): Flow<List<PlannedPurchase>> = dao.planned().each { it.toDomain() }
    suspend fun deletePlanned(id: Long) = dao.deletePlanned(id)
    override suspend fun savePlanned(p: PlannedPurchase): Long { named(p.name); return dao.upsertPlanned(p.toEntity()) }

    override fun receipts(transactionId: Long?): Flow<List<Receipt>> = dao.receipts(transactionId).each { it.toDomain() }
    fun receiptsOfOuting(id: Long): Flow<List<Receipt>> = dao.receiptsOfOuting(id).each { it.toDomain() }
    /** All pages of one scan, or none of them. */
    suspend fun saveReceipts(l: List<Receipt>) = db.withTransaction { l.forEach { dao.upsertReceipt(it.toEntity()) } }
    override suspend fun saveReceipt(r: Receipt): Long = dao.upsertReceipt(r.toEntity())
    override suspend fun deleteReceipt(id: Long) { dao.receipt(id)?.let { dao.deleteReceipt(it) } }

    override suspend fun importMapping(signature: String): String? = dao.mapping(signature)
    override suspend fun saveImportMapping(signature: String, name: String, mapping: String) = dao.upsertMapping(ImportMappingEntity(signature, name, mapping))

    fun suggestions(): Flow<List<SuggestionEntity>> = dao.suggestions().flowOn(Dispatchers.IO)
    suspend fun addSuggestion(s: SuggestionEntity): Boolean = dao.insertSuggestion(s) != -1L
    suspend fun expireSuggestions(before: Long): Int = dao.expireSuggestions(before)
    /** The change up to the next full [step] goes to a goal, and comes back when the entry is deleted. Returns that part. */
    suspend fun roundUp(id: Long, goalId: Long, step: Long): Long = db.withTransaction {
        val x = db.ledger().transaction(id)?.tx ?: return@withTransaction 0L
        if (x.amount >= 0 || x.transferGroup != null || db.links().linkOf(id) != null || dao.goal(goalId) == null) return@withTransaction 0L
        val part = app.mizan.core.math.RoundUp.of(-x.baseAmount, step)
        if (part > 0) { contribute(goalId, part, x.date, ""); db.links().link(EntryLinkEntity(id, LinkKind.ROUNDUP.name, goalId, part)) }
        part
    }

    suspend fun learnWord(wrong: String, right: String) = db.links().learnWord(OcrWordEntity(wrong, right, Clock.now()))

    suspend fun receiptFiles(): Set<String> = dao.receiptFiles().toSet() + db.links().attachmentFiles()
    suspend fun removeSuggestion(id: Long) = dao.deleteSuggestion(id)
    suspend fun rulesNow(): List<Rule> = rules().first()

    private companion object { const val MAX_CATCH_UP = 400 }
}
