package app.mizan.budget.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import androidx.room.TypeConverter
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.AssetKind
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.PlannedStatus
import app.mizan.core.domain.ShoppingSort
import app.mizan.core.domain.ShoppingUnit
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.AlertLevel
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.FamilyRole
import app.mizan.core.math.Frequency
import app.mizan.core.math.RolloverMode

/** Money columns are INTEGER minor units, dates are TEXT `YYYY-MM-DD`, instants are INTEGER UTC millis. */
class Converters {
    @TypeConverter fun dateToText(d: CalendarDate?): String? = d?.toString()
    @TypeConverter fun textToDate(s: String?): CalendarDate? = s?.let(CalendarDate::parse)
}

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: AccountType,
    val currency: String,
    val openingBalance: Long,
    val color: Int,
    val archived: Boolean,
    val includeInNetWorth: Boolean,
    val includeInSafeToSpend: Boolean,
    val includeInStats: Boolean,
    val sortOrder: Int,
    val pinned: Boolean,
    val cardTail: String?,
    @ColumnInfo(defaultValue = "0") val savings: Boolean = false,
    /** Since when the starting balance counts. Filled in for every account by [AccountsAndFood]. */
    val openedOn: CalendarDate? = null,
    val deletedAt: Long? = null,
)

@Entity(tableName = "categories", indices = [Index("parentId")])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val parentId: Long?,
    val name: String,
    val kind: CategoryKind,
    val bucket: Bucket,
    val icon: String,
    val color: Int,
    val includeInStats: Boolean,
    val includeInSafeToSpend: Boolean,
    val archived: Boolean,
    val sortOrder: Int,
    val pinned: Boolean,
    val deletedAt: Long? = null,
)

@Entity(tableName = "tags", indices = [Index("name", unique = true)])
data class TagEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val color: Int)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index("date", "utcMillis"), Index("accountId", "status"), Index("categoryId"), Index("transferGroup"),
        Index("fingerprint", unique = true), Index("deletedAt"), Index("recurringId"),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TxType,
    val accountId: Long,
    val amount: Long,
    val currency: String,
    val date: CalendarDate,
    val utcMillis: Long,
    val categoryId: Long?,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val payee: String,
    val note: String,
    val status: TxStatus,
    val transferGroup: String?,
    val baseAmount: Long,
    val baseCurrency: String,
    val fxRateNanos: Long,
    val scope: TxScope,
    val taxDeductible: Boolean,
    val excludeFromStats: Boolean,
    val fingerprint: String?,
    val source: TxSource,
    val recurringId: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Entity(
    tableName = "splits",
    foreignKeys = [
        ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transactionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("transactionId"), Index("categoryId")],
)
data class SplitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long,
    val categoryId: Long?,
    val amount: Long,
    val note: String,
    val tagId: Long?,
    val excluded: Boolean,
)

@Entity(
    tableName = "transaction_tags",
    primaryKeys = ["transactionId", "tagId"],
    foreignKeys = [
        ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transactionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TagEntity::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tagId")],
)
data class TransactionTagEntity(val transactionId: Long, val tagId: Long)

@Entity(
    tableName = "audit_log",
    foreignKeys = [ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transactionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("transactionId")],
)
data class AuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long,
    val atUtcMillis: Long,
    val field: String,
    val oldValue: String,
    val newValue: String,
)

@Entity(
    tableName = "receipts",
    foreignKeys = [ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transactionId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("transactionId"), Index("outingId")],
)
data class ReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long?,
    val fileName: String,
    val createdAt: Long,
    val warrantyUntil: CalendarDate?,
    /** The order of the pages of a long receipt. */
    @ColumnInfo(defaultValue = "0") val page: Int = 0,
    /** The shared bill this was scanned for. It has no entry until the bill is booked. */
    val outingId: Long? = null,
    /** What was read on it, see [ReceiptTextEntity]. */
    val textId: Long? = null,
)

/**
 * What stood on a scanned receipt, so that old paper can be found by any word on it. A receipt that was only kept has no entry in
 * the ledger; its shop, day and sum are here.
 */
@Entity(tableName = "receipt_ocr_index", indices = [Index("transactionId"), Index("date")])
data class ReceiptTextEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long?,
    val merchant: String,
    val date: CalendarDate,
    val amount: Long?,
    val currency: String,
    val note: String,
    val text: String,
    val warrantyUntil: CalendarDate?,
    val createdAt: Long,
)

/** What only a subscription has. The payment itself is an ordinary row of [RecurringEntity]. */
@Entity(
    tableName = "subscriptions",
    foreignKeys = [ForeignKey(entity = RecurringEntity::class, parentColumns = ["id"], childColumns = ["recurringId"], onDelete = ForeignKey.CASCADE)],
)
data class SubscriptionEntity(@PrimaryKey val recurringId: Long, val preset: String, val trialEnds: CalendarDate?, val pausedOn: CalendarDate?, val remindDays: Int, val lastUsed: CalendarDate? = null, val endsOn: CalendarDate? = null, @ColumnInfo(defaultValue = "") val reminders: String = "")

/** What a bill cost and since when. The first row is the price it began with. */
@Entity(
    tableName = "recurring_prices", indices = [Index("recurringId", "date")],
    foreignKeys = [ForeignKey(entity = RecurringEntity::class, parentColumns = ["id"], childColumns = ["recurringId"], onDelete = ForeignKey.CASCADE)],
)
data class RecurringPriceEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val recurringId: Long, val date: CalendarDate, val amount: Long)

/** A document of the IDs vault. Everything that says something about a person is inside [sealed], which only the vault's own key opens. */
@Entity(tableName = "id_vault_items")
data class IdItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val kind: String, val expires: CalendarDate?, val sealed: String, val front: String?, val back: String?, val remind: Boolean, val createdAt: Long, val updatedAt: Long,
)

/** Something shared over the internet: a bill or a group. [secrets] never leaves the encrypted database. */
@Entity(tableName = "shared_spaces", indices = [Index("kind", "localId", unique = true)])
data class SharedSpaceEntity(
    @PrimaryKey val id: String, val kind: String, val localId: Long, val myPerson: String, val owner: Boolean, val secrets: String, val cursor: Long, val lastSync: Long, val state: String, val createdAt: Long,
)

/** One field of it, see [app.mizan.core.domain.SharedValue]. What is not [sent] waits for a connection. */
@Entity(
    tableName = "shared_values", primaryKeys = ["spaceId", "key"],
    foreignKeys = [ForeignKey(entity = SharedSpaceEntity::class, parentColumns = ["id"], childColumns = ["spaceId"], onDelete = ForeignKey.CASCADE)],
)
data class SharedValueEntity(val spaceId: String, val key: String, val value: String?, val clock: Long, val author: String, val sent: Boolean)

data class TransactionWithParts(
    @Embedded val tx: TransactionEntity,
    @Relation(parentColumn = "id", entityColumn = "transactionId") val splits: List<SplitEntity>,
    @Relation(parentColumn = "id", entityColumn = "transactionId") val tags: List<TransactionTagEntity>,
    @Relation(parentColumn = "id", entityColumn = "transactionId") val receipts: List<ReceiptEntity>,
)

@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Comma-separated category ids; empty covers all expenses. */
    val categoryIds: String,
    val limitAmount: Long,
    val rollover: RolloverMode,
    val startDate: CalendarDate,
    val deletedAt: Long? = null,
    /** Hundredths of a percent of the income. Empty for a fixed amount. */
    val shareBps: Long? = null,
)

@Entity(
    tableName = "budget_adjustments",
    foreignKeys = [ForeignKey(entity = BudgetEntity::class, parentColumns = ["id"], childColumns = ["budgetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("budgetId", "periodStart")],
)
data class BudgetAdjustmentEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val budgetId: Long, val periodStart: CalendarDate, val amount: Long)

@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: GoalKind,
    val target: Long,
    val saved: Long,
    val monthly: Long,
    val due: CalendarDate?,
    val color: Int,
    val accountId: Long? = null,
    val deletedAt: Long? = null,
    /** What was agreed on, in another currency than the one it is counted in. The amount beside it is what that was worth last. */
    val foreignAmount: Long? = null, @ColumnInfo(defaultValue = "") val foreignCurrency: String = "",
)

@Entity(
    tableName = "goal_contributions",
    foreignKeys = [ForeignKey(entity = GoalEntity::class, parentColumns = ["id"], childColumns = ["goalId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("goalId")],
)
data class GoalContributionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val goalId: Long, val amount: Long, val date: CalendarDate,
    /** The transfer that brought the money. The amount then follows that transfer when it is edited, deleted or restored. */
    val transferGroup: String? = null,
    @ColumnInfo(defaultValue = "") val note: String = "",
)

@Entity(tableName = "debts")
data class DebtEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val balance: Long,
    val aprBps: Long,
    val minimum: Long,
    val accountId: Long?,
    @ColumnInfo(defaultValue = "0") val original: Long = 0,
    /** Others owe it to the owner of the phone. */
    @ColumnInfo(defaultValue = "0") val lent: Boolean = false,
    /** Of all amounts of this row. Empty is the main currency. */
    @ColumnInfo(defaultValue = "") val currency: String = "",
    val openedOn: CalendarDate? = null, val nextDue: CalendarDate? = null, @ColumnInfo(defaultValue = "0") val dueDay: Int = 0, val payAccountId: Long? = null, @ColumnInfo(defaultValue = "") val note: String = "",
)

/** A payment of a debt that was only noted and moved no money. The others are entries, tied to the debt by [EntryLinkEntity]. */
@Entity(tableName = "debt_payments", indices = [Index("debtId")], foreignKeys = [ForeignKey(entity = DebtEntity::class, parentColumns = ["id"], childColumns = ["debtId"], onDelete = ForeignKey.CASCADE)])
data class DebtPaymentEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val debtId: Long, val amount: Long, val date: CalendarDate, @ColumnInfo(defaultValue = "0") val due: Boolean = false)

@Entity(tableName = "recurring", indices = [Index("nextDate")])
data class RecurringEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TxType,
    val amount: Long,
    val accountId: Long,
    val toAccountId: Long?,
    val categoryId: Long?,
    val frequency: Frequency,
    val intervalCount: Int,
    val anchor: CalendarDate,
    val until: CalendarDate?,
    val nextDate: CalendarDate,
    val autoPost: Boolean,
    val subscription: Boolean,
    val active: Boolean,
    @ColumnInfo(defaultValue = "") val note: String = "",
    /** 0 the amount as it is, 1 the average of the last three, 2 what it was in the same month a year ago. */
    @ColumnInfo(defaultValue = "0") val averaging: Int = 0,
    /** What was agreed on, in another currency than the one it is counted in. The amount beside it is what that was worth last. */
    val foreignAmount: Long? = null, @ColumnInfo(defaultValue = "") val foreignCurrency: String = "",
)

/** What one tap writes. [suggested] rows came from a habit; [dismissed] ones only remember that a guess was not wanted. */
@Entity(tableName = "quick_shortcuts")
data class QuickShortcutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TxType,
    val amount: Long?,
    @ColumnInfo(defaultValue = "") val currency: String,
    val accountId: Long?,
    val toAccountId: Long?,
    val goalId: Long?,
    val categoryId: Long?,
    @ColumnInfo(defaultValue = "") val payee: String,
    @ColumnInfo(defaultValue = "") val note: String,
    @ColumnInfo(defaultValue = "1") val pinned: Boolean,
    @ColumnInfo(defaultValue = "0") val suggested: Boolean,
    @ColumnInfo(defaultValue = "0") val dismissed: Boolean,
    @ColumnInfo(defaultValue = "0") val uses: Int,
    @ColumnInfo(defaultValue = "0") val lastUsedAt: Long,
    @ColumnInfo(defaultValue = "0") val sortOrder: Int,
)

/** What the assistant changed, in plain words, for looking it up later. Rows with the same [batch] were one request. */
@Entity(tableName = "change_log", indices = [Index("atUtcMillis")])
data class ChangeLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batch: String,
    val atUtcMillis: Long,
    val title: String,
    val field: String,
    val oldValue: String,
    val newValue: String,
    @ColumnInfo(defaultValue = "0") val undone: Boolean = false,
)

@Entity(tableName = "ious", indices = [Index("transactionId")])
data class IouEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val person: String,
    val amount: Long,
    val currency: String,
    val date: CalendarDate,
    val note: String,
    val transactionId: Long?,
    val settledOn: CalendarDate?,
)

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val priority: Int,
    val enabled: Boolean,
    val learned: Boolean,
    val payeeContains: String,
    val minAmount: Long?,
    val maxAmount: Long?,
    val accountId: Long?,
    val type: TxType?,
    val setCategoryId: Long?,
    val setTagId: Long?,
    val setPayee: String?,
    val splitCategoryId: Long?,
    val splitBps: Long?,
)

@Entity(tableName = "trips")
data class TripEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val date: CalendarDate, val meters: Long, val purpose: String, val ratePerKm: Long)

@Entity(tableName = "invoices")
data class InvoiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val number: String,
    val client: String,
    val amount: Long,
    val currency: String,
    val issued: CalendarDate,
    val due: CalendarDate,
    val paidOn: CalendarDate?,
    val note: String,
)

@Entity(tableName = "planned_purchases")
data class PlannedPurchaseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amount: Long,
    val createdAt: Long,
    val decideAt: Long,
    val status: PlannedStatus,
)

@Entity(tableName = "fx_rates", primaryKeys = ["base", "quote", "date", "manual"])
data class FxRateEntity(val base: String, val quote: String, val date: CalendarDate, val manual: Boolean, val rateNanos: Long)

@Entity(tableName = "import_mappings")
data class ImportMappingEntity(@PrimaryKey val signature: String, val name: String, val mapping: String)

/** A bank alert that was understood and waits for confirmation. The original text is never stored. */
@Entity(tableName = "suggestions", indices = [Index("dedupeKey", unique = true)])
data class SuggestionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TxType,
    val amount: Long,
    val currency: String,
    val payee: String,
    val categoryHint: String?,
    val accountHint: String?,
    val date: CalendarDate,
    val utcMillis: Long,
    val dedupeKey: String,
)

@Entity(
    tableName = "shopping_lists",
    foreignKeys = [ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("categoryId"), Index("sharedId", unique = true)],
)
data class ShoppingListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val categoryId: Long?,
    val sort: ShoppingSort,
    val familyId: String?,
    val sharedId: String?,
    val archived: Boolean,
    val createdAt: Long,
)

/** Bought items stay as history, also after their list is gone. */
@Entity(
    tableName = "shopping_items",
    foreignKeys = [
        ForeignKey(entity = ShoppingListEntity::class, parentColumns = ["id"], childColumns = ["listId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("listId", "boughtOn"), Index("categoryId"), Index("name"), Index("sharedId", unique = true)],
)
data class ShoppingItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: Long?,
    val name: String,
    val quantity: Long,
    val unit: ShoppingUnit,
    val price: Long?,
    val categoryId: Long?,
    val urgent: Boolean,
    val note: String,
    val checked: Boolean,
    val favorite: Boolean,
    val boughtOn: CalendarDate?,
    val sharedId: String?,
)

@Entity(
    tableName = "category_allocations",
    primaryKeys = ["categoryId", "periodStart"],
    foreignKeys = [ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.CASCADE)],
)
data class AllocationEntity(val categoryId: Long, val periodStart: CalendarDate, val amount: Long, val moved: Long, val rollover: Boolean)

/** [secrets] holds this member's private keys and the family keys. It exists only inside the encrypted database. */
@Entity(tableName = "family_groups")
data class FamilyGroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val currency: String,
    val founder: String,
    val myId: String,
    val secrets: String,
    /** Not empty once the family syncs over the internet. Empty in the demo and in families made before version 1.10. */
    val service: String,
    val cursor: Long,
    val lastSync: Long,
    val demo: Boolean,
    val createdAt: Long,
    /** When it was looked at last. The newest is the one that is open. */
    @ColumnInfo(defaultValue = "0") val opened: Long = 0,
    @ColumnInfo(defaultValue = "0") val color: Int = 0,
    @ColumnInfo(defaultValue = "''") val icon: String = "",
)

/** The signed history. The other family tables are worked out from it and can be rebuilt at any time. */
@Entity(
    tableName = "family_events",
    foreignKeys = [ForeignKey(entity = FamilyGroupEntity::class, parentColumns = ["id"], childColumns = ["familyId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("familyId", "author", "seq", unique = true)],
)
data class FamilyEventEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val author: String,
    val seq: Long,
    val clock: Long,
    /** Readable text, or empty when this phone may carry the packet but not read it. */
    val body: String,
    val packet: String,
    val sent: Boolean,
)

@Entity(
    tableName = "family_members", primaryKeys = ["familyId", "id"],
    foreignKeys = [ForeignKey(entity = FamilyGroupEntity::class, parentColumns = ["id"], childColumns = ["familyId"], onDelete = ForeignKey.CASCADE)],
)
data class FamilyMemberEntity(val familyId: String, val id: String, val name: String, val role: FamilyRole, val signKey: String, val boxKey: String, val allowance: Long?, val agreedBps: Long?, val active: Boolean)

@Entity(
    tableName = "family_transactions", primaryKeys = ["familyId", "id"], indices = [Index("familyId", "date")],
    foreignKeys = [ForeignKey(entity = FamilyGroupEntity::class, parentColumns = ["id"], childColumns = ["familyId"], onDelete = ForeignKey.CASCADE)],
)
data class FamilyTransactionEntity(
    val familyId: String, val id: String, val author: String, val kind: FamilyKind, val amount: Long, val date: CalendarDate, val category: String, val subcategory: String, val title: String,
    val paidBy: String, val ownMoney: Boolean, val childId: String?, val at: Long,
)

@Entity(
    tableName = "family_contributions", primaryKeys = ["familyId", "id"], indices = [Index("familyId", "date")],
    foreignKeys = [ForeignKey(entity = FamilyGroupEntity::class, parentColumns = ["id"], childColumns = ["familyId"], onDelete = ForeignKey.CASCADE)],
)
data class FamilyContributionEntity(val familyId: String, val id: String, val author: String, val memberId: String, val amount: Long, val date: CalendarDate, val goalId: String?, val note: String, val at: Long)

@Entity(
    tableName = "family_goals", primaryKeys = ["familyId", "id"],
    foreignKeys = [ForeignKey(entity = FamilyGroupEntity::class, parentColumns = ["id"], childColumns = ["familyId"], onDelete = ForeignKey.CASCADE)],
)
data class FamilyGoalEntity(val familyId: String, val id: String, val name: String, val target: Long, val due: CalendarDate?, val childVisible: Boolean)

@Entity(
    tableName = "family_budgets", primaryKeys = ["familyId", "id"],
    foreignKeys = [ForeignKey(entity = FamilyGroupEntity::class, parentColumns = ["id"], childColumns = ["familyId"], onDelete = ForeignKey.CASCADE)],
)
data class FamilyBudgetEntity(val familyId: String, val id: String, val name: String, val category: String, val limitAmount: Long, val warnBps: Long, val childVisible: Boolean)

/** One row per budget, month and level, so nobody is told twice. */
@Entity(
    tableName = "family_budget_alerts", primaryKeys = ["familyId", "budgetId", "month", "level"],
    foreignKeys = [ForeignKey(entity = FamilyGroupEntity::class, parentColumns = ["id"], childColumns = ["familyId"], onDelete = ForeignKey.CASCADE)],
)
data class FamilyBudgetAlertEntity(val familyId: String, val budgetId: String, val month: CalendarDate, val level: AlertLevel, val at: Long, val shown: Boolean)

/** Coins, shares, gold and other things of value inside an account. See [app.mizan.core.domain.Holding]. */
@Entity(
    tableName = "holdings", indices = [Index("accountId")],
    foreignKeys = [ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.CASCADE)],
)
data class HoldingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    val kind: AssetKind,
    val symbol: String,
    val name: String,
    val quantity: Long,
    val cost: Long?,
    val booked: Long,
    val price: Long,
    val priceCurrency: String,
    val priceAt: Long,
    val priceBefore: Long,
    val karat: Int,
    val source: String,
    val checkedAt: Long,
)

/** What the holdings added to the balance of an account at the end of a day, in the currency of the account. */
@Entity(
    tableName = "asset_days", primaryKeys = ["accountId", "day"],
    foreignKeys = [ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.CASCADE)],
)
data class AssetDayEntity(val accountId: Long, val day: CalendarDate, val value: Long)

/** Something bought, sold, moved or earned. [amount] is in [currency], [realized] is what a sale earned or lost against its cost. */
@Entity(
    tableName = "asset_trades", indices = [Index("accountId")],
    foreignKeys = [ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.CASCADE)],
)
data class AssetTradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val accountId: Long, val kind: AssetKind, val symbol: String, val name: String, val side: app.mizan.core.domain.TradeSide, val quantity: Long, val amount: Long, val currency: String,
    val realized: Long?, val date: CalendarDate, val note: String, val transactionId: Long?, val createdAt: Long,
)

/** What the price lists say about a coin, a share or a metal: earlier prices and its size. Worked out again on every phone. */
@Entity(tableName = "asset_market", primaryKeys = ["kind", "symbol"])
data class AssetMarketEntity(val kind: AssetKind, val symbol: String, val price: Long, val currency: String, val day: Long, val week: Long, val month: Long, val year: Long, val high: Long, val cap: Long, val rank: Int, val at: Long)

/** One price of one day. */
@Entity(tableName = "asset_prices", primaryKeys = ["kind", "symbol", "day"])
data class AssetPriceEntity(val kind: AssetKind, val symbol: String, val day: CalendarDate, val price: Long, val currency: String)

/** Something to keep an eye on, and the prices at which to say so. [told] is the side that was reported already. */
@Entity(tableName = "asset_watch", primaryKeys = ["kind", "symbol"])
data class AssetWatchEntity(val kind: AssetKind, val symbol: String, val name: String, val above: Long?, val below: Long?, val told: String, val createdAt: Long)

/** [members] is a JSON list of names; the owner of the phone comes first. */
@Entity(tableName = "split_groups")
data class SplitGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val currency: String, val members: String, val archived: Boolean, val createdAt: Long,
    @ColumnInfo(defaultValue = "") val ratios: String = "", @ColumnInfo(defaultValue = "0") val cap: Long = 0, @ColumnInfo(defaultValue = "") val uids: String = "", val spaceId: String? = null,
)

/** [shares] is a list of numbers with commas, one for every member. */
@Entity(
    tableName = "split_costs", indices = [Index("groupId")],
    foreignKeys = [ForeignKey(entity = SplitGroupEntity::class, parentColumns = ["id"], childColumns = ["groupId"], onDelete = ForeignKey.CASCADE)],
)
data class SplitCostEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val groupId: Long, val title: String, val amount: Long, val paidBy: Int, val shares: String, val exact: Boolean, val date: CalendarDate,
    val settlement: Boolean, val transactionId: Long?,
    val foreignAmount: Long? = null, @ColumnInfo(defaultValue = "") val foreignCurrency: String = "", @ColumnInfo(defaultValue = "") val uid: String = "",
)

/** The number behind a shop's card, shown as a barcode at the till. A [gift] card also has money on it, which is spent bit by bit. */
@Entity(tableName = "loyalty_gift_cards")
data class LoyaltyCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val code: String, val format: String, val color: Int, val note: String, val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val gift: Boolean = false, val balance: Long? = null, @ColumnInfo(defaultValue = "") val currency: String = "", val points: Long? = null, val expires: CalendarDate? = null,
    val front: String? = null, val back: String? = null, @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
)

@Entity(tableName = "gift_card_uses", indices = [Index("cardId")], foreignKeys = [ForeignKey(entity = LoyaltyCardEntity::class, parentColumns = ["id"], childColumns = ["cardId"], onDelete = ForeignKey.CASCADE)])
data class GiftUseEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cardId: Long, val amount: Long, val date: CalendarDate, val note: String)

/** A theme somebody made, as the same line of text that can be sent to a friend. */
@Entity(tableName = "custom_themes")
data class CustomThemeEntity(@PrimaryKey val id: String, val name: String, val code: String, val createdAt: Long, val changedAt: Long)

/** The own colours of one account, category, goal, card, bill or group. [kind] says which table [refId] belongs to. */
@Entity(tableName = "item_styles", primaryKeys = ["kind", "refId"])
data class ItemStyleEntity(val kind: String, val refId: Long, val style: String)

/** Something paid in parts. The rhythm is stored like that of a bill. */
@Entity(tableName = "installments")
data class InstallmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val total: Long, val count: Int, val paid: Int, val frequency: Frequency, val every: Int, val firstDue: CalendarDate, val accountId: Long, val categoryId: Long?,
    val note: String, val remind: Boolean,
    /** What was agreed on, in another currency than the one it is counted in. The amount beside it is what that was worth last. */
    val foreignAmount: Long? = null, @ColumnInfo(defaultValue = "") val foreignCurrency: String = "",
)

@Entity(tableName = "savings_circles")
data class SavingsCircleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val share: Long, val members: Int, val turn: Int, val paid: Int, val received: Boolean, val frequency: Frequency, val every: Int, val firstDue: CalendarDate,
    val accountId: Long, val note: String, val remind: Boolean,
    /** What was agreed on, in another currency than the one it is counted in. The amount beside it is what that was worth last. */
    val foreignAmount: Long? = null, @ColumnInfo(defaultValue = "") val foreignCurrency: String = "",
)

@Entity(tableName = "outings", indices = [Index("date")])
data class OutingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val date: CalendarDate, val currency: String, val tax: Long, val service: Long, val payer: Int, val note: String, val transactionId: Long?, val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val tip: Long = 0, @ColumnInfo(defaultValue = "0") val fees: Long = 0, @ColumnInfo(defaultValue = "0") val discount: Long = 0, @ColumnInfo(defaultValue = "0") val roundTo: Long = 0,
    @ColumnInfo(defaultValue = "0") val cap: Long = 0, val printed: Long? = null, val spaceId: String? = null,
)

@Entity(tableName = "outing_payments", indices = [Index("outingId")], foreignKeys = [ForeignKey(entity = OutingEntity::class, parentColumns = ["id"], childColumns = ["outingId"], onDelete = ForeignKey.CASCADE)])
data class OutingPaymentEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val outingId: Long, val fromPlace: Int, val toPlace: Int, val amount: Long, val date: CalendarDate, val entry: Long?, val uid: String)

/** [eaters] are the places of the people who had it, with commas. */
@Entity(tableName = "outing_items", indices = [Index("outingId")], foreignKeys = [ForeignKey(entity = OutingEntity::class, parentColumns = ["id"], childColumns = ["outingId"], onDelete = ForeignKey.CASCADE)])
data class OutingItemEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val outingId: Long, val place: Int, val name: String, val quantity: Int, val price: Long, val eaters: String,
    @ColumnInfo(defaultValue = "EQUAL") val mode: String = "EQUAL", @ColumnInfo(defaultValue = "") val parts: String = "", @ColumnInfo(defaultValue = "") val uid: String = "")

@Entity(tableName = "outing_participants", indices = [Index("outingId")], foreignKeys = [ForeignKey(entity = OutingEntity::class, parentColumns = ["id"], childColumns = ["outingId"], onDelete = ForeignKey.CASCADE)])
data class OutingParticipantEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val outingId: Long, val place: Int, val name: String, val paid: Boolean, val paidEntry: Long?,
    @ColumnInfo(defaultValue = "") val tags: String = "", val fixed: Long? = null, @ColumnInfo(defaultValue = "0") val put: Long = 0, @ColumnInfo(defaultValue = "") val uid: String = "")

/** A report that waits for a connection. The number makes sure that sending it twice counts once. */
@Entity(tableName = "outbox")
data class OutboxEntity(@PrimaryKey val id: String, val kind: String, val body: String, val at: Long, @ColumnInfo(defaultValue = "0") val tries: Int = 0)
