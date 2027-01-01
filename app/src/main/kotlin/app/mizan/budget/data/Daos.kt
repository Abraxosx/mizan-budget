package app.mizan.budget.data

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import kotlinx.coroutines.flow.Flow

data class BalanceRow(val accountId: Long, val currentBalance: Long, val projectedBalance: Long)

@Dao
interface LedgerDao {
    @Query("SELECT * FROM accounts WHERE deletedAt IS NULL ORDER BY archived, sortOrder, id")
    fun accounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE deletedAt IS NULL")
    suspend fun accountsNow(): List<AccountEntity>

    /** Leaves out accounts in the trash, so nothing new can be booked on them. */
    @Query("SELECT * FROM accounts WHERE id = :id AND deletedAt IS NULL")
    suspend fun openAccount(id: Long): AccountEntity?

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun account(id: Long): AccountEntity?

    @Query("SELECT COUNT(*) FROM transactions WHERE accountId = :id")
    suspend fun entryCount(id: Long): Int

    /** Balances are never cached: they are always summed from the ledger. */
    @Query(
        """SELECT a.id AS accountId,
    a.openingBalance + IFNULL(SUM(CASE WHEN t.status = 'CLEARED' THEN t.amount ELSE 0 END), 0) AS currentBalance,
    a.openingBalance + IFNULL(SUM(t.amount), 0) AS projectedBalance
    FROM accounts a LEFT JOIN transactions t ON t.accountId = a.id AND t.deletedAt IS NULL
    WHERE a.deletedAt IS NULL GROUP BY a.id""",
    )
    fun balances(): Flow<List<BalanceRow>>
    @Query(
        """SELECT a.id AS accountId,
    a.openingBalance + IFNULL(SUM(CASE WHEN t.status = 'CLEARED' THEN t.amount ELSE 0 END), 0) AS currentBalance,
    a.openingBalance + IFNULL(SUM(t.amount), 0) AS projectedBalance
    FROM accounts a LEFT JOIN transactions t ON t.accountId = a.id AND t.deletedAt IS NULL
    WHERE a.deletedAt IS NULL GROUP BY a.id""",
    )
    suspend fun balancesNow(): List<BalanceRow>

    @Upsert suspend fun upsertAccount(a: AccountEntity): Long
    @Query("UPDATE accounts SET sortOrder = :order WHERE id = :id") suspend fun orderAccount(id: Long, order: Int)
    @Query("UPDATE categories SET sortOrder = :order WHERE id = :id") suspend fun orderCategory(id: Long, order: Int)
    @Query("SELECT MAX(sortOrder) FROM accounts") suspend fun lastAccountOrder(): Int?
    @Query("UPDATE accounts SET archived = :archived WHERE id = :id") suspend fun archiveAccount(id: Long, archived: Boolean)
    @Query("UPDATE accounts SET deletedAt = :at WHERE id = :id") suspend fun setAccountDeleted(id: Long, at: Long?)

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY archived, sortOrder, id")
    fun categories(): Flow<List<CategoryEntity>>

    @Upsert suspend fun upsertCategory(c: CategoryEntity): Long
    @Query("SELECT id FROM categories WHERE archived = 1 AND id = (SELECT parentId FROM categories WHERE id = :child)") suspend fun hiddenParent(child: Long): Long?
    @Query("UPDATE categories SET archived = :archived WHERE id = :id") suspend fun archiveOne(id: Long, archived: Boolean)
    @Query("UPDATE categories SET archived = :archived WHERE id = :id OR parentId = :id") suspend fun archiveCategory(id: Long, archived: Boolean)
    @Query("SELECT * FROM categories WHERE deletedAt IS NULL") suspend fun categoriesNow(): List<CategoryEntity>
    @Query("UPDATE categories SET deletedAt = :at WHERE id = :id OR parentId = :id") suspend fun setCategoryDeleted(id: Long, at: Long?)

    @Query("SELECT * FROM tags ORDER BY name") fun tags(): Flow<List<TagEntity>>
    @Query("DELETE FROM tags WHERE id = :id") suspend fun deleteTag(id: Long)
    @Query("SELECT transactionId FROM transaction_tags WHERE tagId = :id") suspend fun entriesWithTag(id: Long): List<Long>
    @Upsert suspend fun upsertTag(t: TagEntity): Long

    @Transaction
    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND date BETWEEN :from AND :to ORDER BY date DESC, utcMillis DESC, id DESC")
    fun transactions(from: CalendarDate, to: CalendarDate): Flow<List<TransactionWithParts>>

    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun transaction(id: Long): TransactionWithParts?

    @Transaction
    @Query("SELECT * FROM transactions WHERE id IN (:ids)")
    suspend fun transactionsByIds(ids: List<Long>): List<TransactionWithParts>

    @Query("SELECT DISTINCT accountId FROM transactions WHERE id IN (:ids)")
    suspend fun accountsOf(ids: List<Long>): List<Long>

    @Query("SELECT * FROM transactions WHERE transferGroup = :group ORDER BY amount")
    suspend fun transferLegs(group: String): List<TransactionEntity>

    @Transaction
    @Query(
        """SELECT * FROM transactions WHERE deletedAt IS NULL
        AND ((:only = 0 AND (:text = '' OR payee LIKE '%' || :text || '%' ESCAPE '\' OR note LIKE '%' || :text || '%' ESCAPE '\'
             OR EXISTS (SELECT 1 FROM splits s WHERE s.transactionId = transactions.id AND s.note LIKE '%' || :text || '%' ESCAPE '\')))
             OR id IN (:found))
        AND (:accountId IS NULL OR accountId = :accountId)
        AND (:type IS NULL OR type = :type)
        AND (:status IS NULL OR status = :status)
        AND (:from IS NULL OR date >= :from) AND (:to IS NULL OR date <= :to)
        AND (:payee IS NULL OR trim(payee) = trim(:payee) COLLATE NOCASE)
        AND (:taxOnly = 0 OR taxDeductible = 1) AND (:scope IS NULL OR scope = :scope) AND (:billsOnly = 0 OR recurringId IS NOT NULL)
        AND (:tagId IS NULL OR EXISTS (SELECT 1 FROM transaction_tags g WHERE g.transactionId = transactions.id AND g.tagId = :tagId))
        AND (:weekday IS NULL OR CAST(strftime('%w', date) AS INTEGER) = :weekday)
        AND (:hours IS NULL OR ((utcMillis + :offset) / 10800000) % 8 = :hours)
        AND (:bucket IS NULL OR (type = 'EXPENSE' AND (EXISTS (SELECT 1 FROM categories c WHERE c.id = transactions.categoryId AND c.bucket = :bucket)
             OR EXISTS (SELECT 1 FROM splits s JOIN categories c ON c.id = s.categoryId WHERE s.transactionId = transactions.id AND c.bucket = :bucket)))
             OR (:bucket = 'SAVINGS' AND type = 'TRANSFER' AND accountId IN (SELECT id FROM accounts WHERE savings = 1)))
        AND (:spent = 0 OR categoryId IS NULL OR NOT EXISTS (SELECT 1 FROM categories c WHERE c.id = transactions.categoryId AND c.kind = 'EXPENSE' AND c.bucket = 'SAVINGS' AND c.name NOT LIKE '%debt%' AND c.name NOT LIKE '%loan%'))
        AND (:uncategorized = 0 OR (categoryId IS NULL AND type IN ('EXPENSE', 'INCOME')))
        AND (:categoryId IS NULL
             OR categoryId IN (SELECT id FROM categories WHERE id = :categoryId OR parentId = :categoryId)
             OR EXISTS (SELECT 1 FROM splits s WHERE s.transactionId = transactions.id
                        AND s.categoryId IN (SELECT id FROM categories WHERE id = :categoryId OR parentId = :categoryId)))
        AND (:several = 0
             OR categoryId IN (SELECT id FROM categories WHERE id IN (:anyOf) OR parentId IN (:anyOf))
             OR EXISTS (SELECT 1 FROM splits s WHERE s.transactionId = transactions.id
                        AND s.categoryId IN (SELECT id FROM categories WHERE id IN (:anyOf) OR parentId IN (:anyOf))))
        ORDER BY date DESC, utcMillis DESC, id DESC""",
    )
    fun page(
        text: String, accountId: Long?, type: TxType?, status: TxStatus?, from: CalendarDate?, to: CalendarDate?, payee: String?,
        taxOnly: Boolean, scope: TxScope?, billsOnly: Boolean, /** Leaves out what was put aside. */ spent: Boolean, tagId: Long?, uncategorized: Boolean, categoryId: Long?,
        /** 0 is Sunday, as in SQLite. */
        weekday: Int?, hours: Int?, offset: Long, bucket: Bucket?, several: Boolean, anyOf: List<Long>,
        /** Entries a more forgiving search found as well. With [only] they are the whole answer. */
        found: List<Long>, only: Boolean,
    ): PagingSource<Int, TransactionWithParts>

    @Insert suspend fun insertTransaction(t: TransactionEntity): Long
    @Update suspend fun updateTransaction(t: TransactionEntity)
    @Insert suspend fun insertSplits(s: List<SplitEntity>)
    @Query("DELETE FROM splits WHERE transactionId = :id") suspend fun clearSplits(id: Long)
    @Query("UPDATE splits SET note = :note WHERE id = :id") suspend fun setSplitNote(id: Long, note: String)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTags(t: List<TransactionTagEntity>)
    @Query("DELETE FROM transaction_tags WHERE transactionId = :id") suspend fun clearTags(id: Long)

    @Query("UPDATE transactions SET deletedAt = :at, updatedAt = :now WHERE id IN (:ids)")
    suspend fun setDeleted(ids: List<Long>, at: Long?, now: Long)

    @Query("SELECT id FROM transactions WHERE transferGroup IN (SELECT transferGroup FROM transactions WHERE id IN (:ids) AND transferGroup IS NOT NULL)")
    suspend fun linkedLegs(ids: List<Long>): List<Long>

    @Insert suspend fun insertAudit(a: List<AuditEntity>)
    @Query("SELECT * FROM audit_log WHERE transactionId = :id ORDER BY atUtcMillis DESC, id DESC") fun audit(id: Long): Flow<List<AuditEntity>>

    @Transaction
    @Query(
        """SELECT * FROM transactions WHERE id IN (
        SELECT MAX(id) FROM transactions WHERE deletedAt IS NULL AND payee <> '' AND type IN ('EXPENSE', 'INCOME')
        AND payee LIKE :prefix || '%' GROUP BY payee) ORDER BY utcMillis DESC LIMIT 6""",
    )
    suspend fun suggestions(prefix: String): List<TransactionWithParts>

    @Query("SELECT fingerprint FROM transactions WHERE fingerprint IN (:candidates)")
    suspend fun knownFingerprints(candidates: List<String>): List<String>

    @Query("SELECT * FROM transactions") suspend fun allRaw(): List<TransactionEntity>
    @Query("SELECT * FROM splits") suspend fun allSplits(): List<SplitEntity>
    @Query("UPDATE transactions SET baseAmount = :base, baseCurrency = :currency, fxRateNanos = :rate WHERE id = :id")
    suspend fun setBase(id: Long, base: Long, currency: String, rate: Long)

    @Query("SELECT * FROM transactions WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun trashedTransactions(): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM accounts WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun trashedAccounts(): Flow<List<AccountEntity>>
    @Query("SELECT * FROM categories WHERE deletedAt IS NOT NULL AND (parentId IS NULL OR parentId NOT IN (SELECT id FROM categories WHERE deletedAt IS NOT NULL)) ORDER BY deletedAt DESC")
    fun trashedCategories(): Flow<List<CategoryEntity>>

    @Query("DELETE FROM transactions WHERE id IN (:ids)") suspend fun eraseTransactions(ids: List<Long>): Int
    @Query("DELETE FROM transactions WHERE deletedAt < :before") suspend fun purgeTransactions(before: Long): Int
    /** An account is only erased once none of its entries are left; until then it stays in the trash. */
    @Query("DELETE FROM accounts WHERE deletedAt < :before AND id NOT IN (SELECT accountId FROM transactions)") suspend fun purgeAccounts(before: Long): Int
    @Query("DELETE FROM categories WHERE deletedAt < :before") suspend fun purgeCategories(before: Long): Int
    @Query("UPDATE transactions SET deletedAt = :at, updatedAt = :at WHERE accountId = :accountId AND deletedAt IS NULL") suspend fun trashEntriesOf(accountId: Long, at: Long)
    @Query("UPDATE transactions SET deletedAt = NULL WHERE accountId = :accountId AND deletedAt = :at") suspend fun restoreEntriesOf(accountId: Long, at: Long)
    @Query("SELECT transferGroup FROM transactions WHERE accountId = :accountId AND deletedAt = :at AND transferGroup IS NOT NULL") suspend fun groupsTrashedWith(accountId: Long, at: Long): List<String>
    @Query("UPDATE transactions SET deletedAt = :at, updatedAt = :now WHERE transferGroup IN (:groups)") suspend fun setGroupsDeleted(groups: List<String>, at: Long?, now: Long)
}

@Dao
interface PlanningDao {
    // Everything kept in the main currency, for changing that currency.
    @Query("SELECT * FROM budgets") suspend fun allBudgets(): List<BudgetEntity>
    @Query("SELECT * FROM budget_adjustments") suspend fun allAdjustments(): List<BudgetAdjustmentEntity>
    @Query("SELECT * FROM goals") suspend fun allGoals(): List<GoalEntity>
    @Query("SELECT * FROM goal_contributions") suspend fun allContributions(): List<GoalContributionEntity>
    @Query("SELECT * FROM debts") suspend fun allDebts(): List<DebtEntity>
    @Query("SELECT * FROM planned_purchases") suspend fun allPlanned(): List<PlannedPurchaseEntity>
    @Query("SELECT * FROM trips") suspend fun allTrips(): List<TripEntity>
    @Update suspend fun updateAdjustments(x: List<BudgetAdjustmentEntity>)
    @Update suspend fun updateContributions(x: List<GoalContributionEntity>)
    @Update suspend fun updateBudgets(x: List<BudgetEntity>)
    @Update suspend fun updateGoals(x: List<GoalEntity>)
    @Update suspend fun updateDebts(x: List<DebtEntity>)
    @Update suspend fun updatePlanned(x: List<PlannedPurchaseEntity>)
    @Update suspend fun updateTrips(x: List<TripEntity>)

    @Query("SELECT * FROM budgets WHERE deletedAt IS NULL ORDER BY id") fun budgets(): Flow<List<BudgetEntity>>
    @Query("SELECT * FROM budgets WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun trashedBudgets(): Flow<List<BudgetEntity>>
    @Upsert suspend fun upsertBudget(b: BudgetEntity): Long
    @Query("UPDATE budgets SET deletedAt = :at WHERE id = :id") suspend fun setBudgetDeleted(id: Long, at: Long?)
    @Query("DELETE FROM budgets WHERE deletedAt < :before") suspend fun purgeBudgets(before: Long): Int
    @Query("SELECT * FROM budget_adjustments") fun adjustments(): Flow<List<BudgetAdjustmentEntity>>
    @Insert suspend fun insertAdjustment(a: BudgetAdjustmentEntity)

    @Query("SELECT * FROM goals WHERE deletedAt IS NULL ORDER BY id") fun goals(): Flow<List<GoalEntity>>
    @Query("SELECT * FROM goals WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun trashedGoals(): Flow<List<GoalEntity>>
    @Upsert suspend fun upsertGoal(g: GoalEntity): Long
    @Query("UPDATE goals SET deletedAt = :at WHERE id = :id") suspend fun setGoalDeleted(id: Long, at: Long?)
    @Query("DELETE FROM goals WHERE deletedAt < :before") suspend fun purgeGoals(before: Long): Int
    @Query("UPDATE goals SET saved = saved + :amount WHERE id = :id") suspend fun addToGoal(id: Long, amount: Long)
    @Insert suspend fun insertContribution(c: GoalContributionEntity): Long
    @Query("DELETE FROM goal_contributions WHERE id = :id") suspend fun deleteContribution(id: Long)
    @Query("SELECT * FROM goal_contributions WHERE transferGroup IS NOT NULL") suspend fun linkedContributions(): List<GoalContributionEntity>
    @Query("SELECT * FROM transactions WHERE transferGroup IN (SELECT transferGroup FROM goal_contributions WHERE transferGroup IS NOT NULL) AND amount > 0 AND deletedAt IS NULL")
    suspend fun arrivedInGoals(): List<TransactionEntity>
    @Query("SELECT * FROM goals WHERE id = :id AND deletedAt IS NULL") suspend fun goal(id: Long): GoalEntity?
    @Query("SELECT * FROM budgets WHERE deletedAt IS NULL ORDER BY id") suspend fun budgetsNow(): List<BudgetEntity>
    @Query("DELETE FROM budgets WHERE id = :id") suspend fun deleteBudget(id: Long)

    @Query("SELECT * FROM debts ORDER BY id") fun debts(): Flow<List<DebtEntity>>
    @Query("SELECT * FROM debts WHERE id = :id") suspend fun debtNow(id: Long): DebtEntity?
    @Upsert suspend fun upsertDebt(d: DebtEntity): Long
    @Query("SELECT * FROM debt_payments ORDER BY date DESC, id DESC") fun debtPayments(): Flow<List<DebtPaymentEntity>>
    @Query("SELECT * FROM debt_payments WHERE debtId = :id") suspend fun debtPaymentsNow(id: Long): List<DebtPaymentEntity>
    @Upsert suspend fun upsertDebtPayment(x: DebtPaymentEntity): Long
    @Query("DELETE FROM debt_payments WHERE id = :id") suspend fun deleteDebtPayment(id: Long)
    @Query("DELETE FROM debts WHERE id = :id") suspend fun deleteDebt(id: Long)

    @Query("SELECT * FROM recurring ORDER BY nextDate") fun recurring(): Flow<List<RecurringEntity>>
    @Query("SELECT * FROM recurring WHERE id = :id AND active = 1 AND nextDate <= :today") suspend fun stillDue(id: Long, today: CalendarDate): RecurringEntity?
    @Query("SELECT * FROM recurring WHERE active = 1 AND nextDate <= :today") suspend fun due(today: CalendarDate): List<RecurringEntity>
    @Upsert suspend fun upsertRecurring(r: RecurringEntity): Long
    /** Subscriptions whose end has come. */
    @Query("UPDATE recurring SET active = 0 WHERE active = 1 AND id IN (SELECT recurringId FROM subscriptions WHERE endsOn IS NOT NULL AND endsOn <= :today)") suspend fun endSubscriptions(today: CalendarDate)
    @Query("DELETE FROM recurring WHERE id = :id") suspend fun deleteRecurring(id: Long)
    @Query("SELECT * FROM recurring WHERE id = :id") suspend fun recurringNow(id: Long): RecurringEntity?
    @Query("SELECT * FROM subscriptions") fun subscriptions(): Flow<List<SubscriptionEntity>>
    @Query("SELECT * FROM subscriptions WHERE recurringId = :id") suspend fun subscription(id: Long): SubscriptionEntity?
    @Upsert suspend fun upsertSubscription(x: SubscriptionEntity)
    @Query("DELETE FROM subscriptions WHERE recurringId = :id") suspend fun deleteSubscription(id: Long)
    @Query("SELECT * FROM recurring_prices ORDER BY date, id") fun prices(): Flow<List<RecurringPriceEntity>>
    @Query("SELECT * FROM recurring_prices WHERE recurringId = :id ORDER BY date, id") suspend fun pricesNow(id: Long): List<RecurringPriceEntity>
    @Upsert suspend fun upsertPrice(x: RecurringPriceEntity)

    /** What stood on receipts. Those of an entry in the trash are hidden with it. */
    @Query("SELECT * FROM receipt_ocr_index WHERE transactionId IS NULL OR transactionId NOT IN (SELECT id FROM transactions WHERE deletedAt IS NOT NULL) ORDER BY date DESC, id DESC")
    fun receiptTexts(): Flow<List<ReceiptTextEntity>>
    @Query("SELECT * FROM receipt_ocr_index WHERE id = :id") suspend fun receiptText(id: Long): ReceiptTextEntity?
    @Upsert suspend fun upsertReceiptText(x: ReceiptTextEntity): Long
    @Query("DELETE FROM receipt_ocr_index WHERE id = :id") suspend fun deleteReceiptText(id: Long)
    @Query("SELECT * FROM receipts WHERE textId = :id ORDER BY page, id") suspend fun receiptsOfText(id: Long): List<ReceiptEntity>

    @Query("SELECT * FROM quick_shortcuts ORDER BY pinned DESC, sortOrder, id") fun shortcuts(): Flow<List<QuickShortcutEntity>>
    @Query("SELECT * FROM quick_shortcuts WHERE id = :id") suspend fun shortcut(id: Long): QuickShortcutEntity?
    @Upsert suspend fun upsertShortcut(x: QuickShortcutEntity): Long
    @Query("DELETE FROM quick_shortcuts WHERE id = :id") suspend fun deleteShortcut(id: Long)
    @Query("UPDATE quick_shortcuts SET uses = uses + 1, lastUsedAt = :at WHERE id = :id") suspend fun usedShortcut(id: Long, at: Long)
    @Query("UPDATE quick_shortcuts SET sortOrder = :order WHERE id = :id") suspend fun orderShortcut(id: Long, order: Int)

    @Query("SELECT * FROM change_log ORDER BY atUtcMillis DESC, id LIMIT 400") fun changes(): Flow<List<ChangeLogEntity>>
    @Insert suspend fun insertChanges(x: List<ChangeLogEntity>)
    @Query("UPDATE change_log SET undone = 1 WHERE batch = :batch") suspend fun undoneChanges(batch: String)
    @Query("DELETE FROM change_log WHERE atUtcMillis < :before") suspend fun purgeChanges(before: Long)

    /** Shares of an entry in the trash are hidden with it. */
    @Query("SELECT * FROM ious WHERE transactionId IS NULL OR transactionId NOT IN (SELECT id FROM transactions WHERE deletedAt IS NOT NULL) ORDER BY settledOn IS NOT NULL, date DESC")
    fun ious(): Flow<List<IouEntity>>
    @Query("SELECT * FROM ious WHERE transactionId = :id") suspend fun iousOf(id: Long): List<IouEntity>
    @Query("DELETE FROM ious WHERE transactionId = :id AND settledOn IS NULL") suspend fun deleteOpenIousOf(id: Long)
    @Query("DELETE FROM ious WHERE transactionId IN (SELECT id FROM transactions WHERE deletedAt < :before)") suspend fun purgeIous(before: Long)
    @Query("DELETE FROM receipts WHERE transactionId IN (SELECT id FROM transactions WHERE deletedAt < :before)") suspend fun purgeReceipts(before: Long)
    @Query("DELETE FROM receipt_ocr_index WHERE transactionId IN (SELECT id FROM transactions WHERE deletedAt < :before)") suspend fun purgeReceiptTexts(before: Long)
    /** Every photo something still refers to: receipts, cards and documents. */
    @Query("SELECT fileName FROM receipts UNION SELECT front FROM loyalty_gift_cards WHERE front IS NOT NULL UNION SELECT back FROM loyalty_gift_cards WHERE back IS NOT NULL UNION SELECT front FROM id_vault_items WHERE front IS NOT NULL UNION SELECT back FROM id_vault_items WHERE back IS NOT NULL") suspend fun receiptFiles(): List<String>
    @Query("DELETE FROM suggestions WHERE utcMillis < :before") suspend fun expireSuggestions(before: Long): Int
    @Upsert suspend fun upsertIou(i: IouEntity): Long
    @Query("DELETE FROM ious WHERE id = :id") suspend fun deleteIou(id: Long)

    @Query("SELECT * FROM rules ORDER BY priority DESC, learned, id DESC") fun rules(): Flow<List<RuleEntity>>
    @Upsert suspend fun upsertRule(r: RuleEntity): Long
    @Query("DELETE FROM rules WHERE id = :id") suspend fun deleteRule(id: Long)

    @Query("SELECT * FROM trips ORDER BY date DESC") fun trips(): Flow<List<TripEntity>>
    @Upsert suspend fun upsertTrip(t: TripEntity): Long
    @Query("DELETE FROM trips WHERE id = :id") suspend fun deleteTrip(id: Long)

    @Query("SELECT * FROM invoices ORDER BY paidOn IS NOT NULL, due") fun invoices(): Flow<List<InvoiceEntity>>
    @Upsert suspend fun upsertInvoice(i: InvoiceEntity): Long
    @Query("DELETE FROM invoices WHERE id = :id") suspend fun deleteInvoice(id: Long)

    @Query("DELETE FROM planned_purchases WHERE id = :id") suspend fun deletePlanned(id: Long)
    @Query("SELECT * FROM planned_purchases ORDER BY status = 'WAITING' DESC, decideAt") fun planned(): Flow<List<PlannedPurchaseEntity>>
    @Upsert suspend fun upsertPlanned(p: PlannedPurchaseEntity): Long

    @Query("SELECT * FROM receipts WHERE (:transactionId IS NULL OR transactionId = :transactionId) ORDER BY createdAt DESC, page, id")
    fun receipts(transactionId: Long?): Flow<List<ReceiptEntity>>
    @Query("SELECT * FROM receipts WHERE outingId = :id ORDER BY createdAt, page, id") fun receiptsOfOuting(id: Long): Flow<List<ReceiptEntity>>
    @Query("SELECT * FROM receipts WHERE outingId = :id ORDER BY createdAt, page, id") suspend fun receiptsOfOutingNow(id: Long): List<ReceiptEntity>
    @Query("UPDATE receipts SET transactionId = :entry WHERE outingId = :id") suspend fun bookReceipts(id: Long, entry: Long?)
    @Query("DELETE FROM receipts WHERE outingId = :id AND transactionId IS NULL") suspend fun dropReceiptsOfOuting(id: Long)
    @Query("UPDATE receipts SET outingId = NULL WHERE outingId = :id") suspend fun freeReceiptsOfOuting(id: Long)
    @Query("SELECT * FROM receipts WHERE id = :id") suspend fun receipt(id: Long): ReceiptEntity?
    @Upsert suspend fun upsertReceipt(r: ReceiptEntity): Long
    @Delete suspend fun deleteReceipt(r: ReceiptEntity)

    @Query("SELECT mapping FROM import_mappings WHERE signature = :signature") suspend fun mapping(signature: String): String?
    @Upsert suspend fun upsertMapping(m: ImportMappingEntity)

    @Query("SELECT * FROM suggestions ORDER BY utcMillis DESC") fun suggestions(): Flow<List<SuggestionEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertSuggestion(s: SuggestionEntity): Long
    @Query("DELETE FROM suggestions WHERE id = :id") suspend fun deleteSuggestion(id: Long)
}

@Dao
interface FxDao {
    @Query("SELECT * FROM fx_rates ORDER BY date DESC") fun all(): Flow<List<FxRateEntity>>

    /** Newest rate on or before the day; manual rates come first. */
    @Query("SELECT * FROM fx_rates WHERE base = :base AND quote = :quote AND date <= :day ORDER BY manual DESC, date DESC LIMIT 1")
    suspend fun latest(base: String, quote: String, day: CalendarDate): FxRateEntity?

    /** Used when an entry is older than every stored rate. */
    @Query("SELECT * FROM fx_rates WHERE base = :base AND quote = :quote ORDER BY manual DESC, date ASC LIMIT 1")
    suspend fun oldest(base: String, quote: String): FxRateEntity?

    @Upsert suspend fun upsert(rates: List<FxRateEntity>)
    @Query("DELETE FROM fx_rates WHERE manual = 1 AND ((base = :a AND quote = :b) OR (base = :b AND quote = :a))") suspend fun clearManual(a: String, b: String)
}
