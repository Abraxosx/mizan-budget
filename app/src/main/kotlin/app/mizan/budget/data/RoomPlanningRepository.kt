package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.core.data.LedgerException
import app.mizan.core.data.LedgerRepository
import app.mizan.core.data.PlanningRepository
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.EntryTemplate
import app.mizan.core.domain.Goal
import app.mizan.core.domain.Invoice
import app.mizan.core.domain.Iou
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.PlannedPurchase
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Rule
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxStatus
import app.mizan.core.math.CalendarDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

class RoomPlanningRepository(private val db: MizanDatabase, private val ledger: LedgerRepository) : PlanningRepository {
    private val dao = db.planning()

    private fun <A, B> Flow<List<A>>.each(f: (A) -> B): Flow<List<B>> = map { l -> l.map(f) }.flowOn(Dispatchers.IO)
    private fun named(name: String) { if (name.isBlank()) throw LedgerException("Give it a name.") }

    override fun budgets(): Flow<List<Budget>> = dao.budgets().each { it.toDomain() }
    override fun budgetAdjustments(): Flow<Map<Long, Map<CalendarDate, Long>>> =
        dao.adjustments().map { l -> l.groupBy { it.budgetId }.mapValues { (_, v) -> v.groupBy { it.periodStart }.mapValues { (_, x) -> x.sumOf { it.amount } } } }.flowOn(Dispatchers.IO)

    override suspend fun saveBudget(b: Budget): Long {
        named(b.name)
        if (b.limit <= 0) throw LedgerException("Enter an amount above zero.")
        return dao.upsertBudget(b.toEntity()).let { if (b.id != 0L) b.id else it }
    }

    override suspend fun moveBudgetToGoal(budgetId: Long, goalId: Long, amount: Long, periodStart: CalendarDate) = db.withTransaction {
        dao.insertAdjustment(BudgetAdjustmentEntity(budgetId = budgetId, periodStart = periodStart, amount = -amount))
        dao.addToGoal(goalId, amount)
        dao.insertContribution(GoalContributionEntity(goalId = goalId, amount = amount, date = periodStart))
    }

    override fun goals(): Flow<List<Goal>> = dao.goals().each { it.toDomain() }
    override suspend fun saveGoal(g: Goal): Long {
        named(g.name)
        if (g.target <= 0) throw LedgerException("Enter an amount above zero.")
        return dao.upsertGoal(g.toEntity()).let { if (g.id != 0L) g.id else it }
    }

    override suspend fun contribute(goalId: Long, amount: Long, date: CalendarDate) = db.withTransaction {
        dao.addToGoal(goalId, amount)
        dao.insertContribution(GoalContributionEntity(goalId = goalId, amount = amount, date = date))
    }

    override fun debts(): Flow<List<Debt>> = dao.debts().each { it.toDomain() }
    override suspend fun saveDebt(d: Debt): Long {
        named(d.name)
        if (d.balance < 0 || d.aprBps < 0 || d.minimum < 0) throw LedgerException("Amounts cannot be negative.")
        return dao.upsertDebt(d.toEntity())
    }
    override suspend fun deleteDebt(id: Long) = dao.deleteDebt(id)

    override fun recurring(): Flow<List<RecurringItem>> = dao.recurring().each { it.toDomain() }
    override suspend fun saveRecurring(r: RecurringItem): Long {
        named(r.name)
        if (r.amount <= 0) throw LedgerException("Enter an amount above zero.")
        return dao.upsertRecurring(r.toEntity())
    }
    override suspend fun deleteRecurring(id: Long) = dao.deleteRecurring(id)

    override suspend fun postDueItems(today: CalendarDate, nowUtc: Long): Int {
        var posted = 0
        for (row in dao.due(today)) {
            // One transaction per item: a missing exchange rate on one bill must not block the others.
            posted += runCatching {
                db.withTransaction {
                    // Read again inside the transaction: the app and the background job can both start at once.
                    val item = dao.stillDue(row.id, today)?.toDomain() ?: return@withTransaction 0
                    var next: CalendarDate? = item.nextDate
                    var n = 0
                    while (next != null && next <= today && n < MAX_CATCH_UP) {
                        val due = next
                        ledger.save(
                            EntryDraft(
                                type = item.type, accountId = item.accountId, toAccountId = item.toAccountId, amount = item.amount, date = due,
                                utcMillis = nowUtc - due.daysUntil(today) * 86_400_000L, categoryId = item.categoryId, payee = item.name,
                                status = if (item.autoPost) TxStatus.CLEARED else TxStatus.PENDING, source = TxSource.RECURRING, recurringId = item.id,
                            ),
                        )
                        n++
                        next = item.recurrence.nextOnOrAfter(due.plusDays(1))
                    }
                    dao.upsertRecurring(item.copy(nextDate = next ?: item.nextDate, active = next != null).toEntity())
                    n
                }
            }.getOrDefault(0)
        }
        return posted
    }

    override fun templates(): Flow<List<EntryTemplate>> = dao.templates().each { it.toDomain() }
    override suspend fun saveTemplate(t: EntryTemplate): Long { named(t.name); return dao.upsertTemplate(t.toEntity()) }
    override suspend fun deleteTemplate(id: Long) = dao.deleteTemplate(id)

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
    override suspend fun savePlanned(p: PlannedPurchase): Long { named(p.name); return dao.upsertPlanned(p.toEntity()) }

    override fun receipts(transactionId: Long?): Flow<List<Receipt>> = dao.receipts(transactionId).each { it.toDomain() }
    override suspend fun saveReceipt(r: Receipt): Long = dao.upsertReceipt(r.toEntity())
    override suspend fun deleteReceipt(id: Long) { dao.receipt(id)?.let { dao.deleteReceipt(it) } }

    override suspend fun importMapping(signature: String): String? = dao.mapping(signature)
    override suspend fun saveImportMapping(signature: String, name: String, mapping: String) = dao.upsertMapping(ImportMappingEntity(signature, name, mapping))

    fun suggestions(): Flow<List<SuggestionEntity>> = dao.suggestions().flowOn(Dispatchers.IO)
    suspend fun addSuggestion(s: SuggestionEntity): Boolean = dao.insertSuggestion(s) != -1L
    suspend fun expireSuggestions(before: Long): Int = dao.expireSuggestions(before)
    suspend fun receiptFiles(): Set<String> = dao.receiptFiles().toSet()
    suspend fun removeSuggestion(id: Long) = dao.deleteSuggestion(id)
    suspend fun rulesNow(): List<Rule> = rules().first()

    private companion object { const val MAX_CATCH_UP = 400 }
}
