package app.mizan.core.domain

import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Recurrence
import app.mizan.core.math.RolloverMode

enum class AccountType(val liquid: Boolean, val liability: Boolean = false) {
    CASH(true), BANK(true), CARD(true), EWALLET(true), SAVINGS(true),
    LOAN(false, true), INVESTMENT(false), RETIREMENT(false), CRYPTO(false), PROPERTY(false),
}

data class Account(
    val id: Long = 0,
    val name: String,
    val type: AccountType,
    val currency: String,
    val openingBalance: Long = 0,
    val color: Int = 0,
    val archived: Boolean = false,
    val includeInNetWorth: Boolean = true,
    val includeInSafeToSpend: Boolean = true,
    val includeInStats: Boolean = true,
    val sortOrder: Int = 0,
    val pinned: Boolean = false,
    /** Last four digits, used to match bank alerts to this account. */
    val cardTail: String? = null,
    /** Money put aside. New savings accounts start with this on. */
    val savings: Boolean = type == AccountType.SAVINGS,
    /** The day the account was added. Its starting balance counts as money that came in on that day. */
    val openedOn: CalendarDate? = null,
) {
    /** Everyday money: what can be paid with, and is neither put away nor left out. */
    val everyday: Boolean get() = type.liquid && !savings && !archived && includeInSafeToSpend
}

/** [current] counts cleared entries, [projected] also counts pending ones. [base] is current in the main currency. */
data class AccountBalance(val account: Account, val current: Long, val projected: Long, val base: Long)

enum class CategoryKind { EXPENSE, INCOME }

data class Category(
    val id: Long = 0,
    val parentId: Long? = null,
    val name: String,
    val kind: CategoryKind,
    val bucket: Bucket = Bucket.WANTS,
    val icon: String = "category",
    val color: Int = 0,
    val includeInStats: Boolean = true,
    val includeInSafeToSpend: Boolean = true,
    val archived: Boolean = false,
    val sortOrder: Int = 0,
    val pinned: Boolean = false,
)

data class Tag(val id: Long = 0, val name: String, val color: Int = 0)

enum class TxType { EXPENSE, INCOME, TRANSFER, ADJUSTMENT }
enum class TxStatus { CLEARED, PENDING }
enum class TxScope { PERSONAL, BUSINESS }
enum class TxSource { MANUAL, IMPORT, ALERT, RECEIPT, VOICE, RECURRING, TEMPLATE, RECONCILE }

/** [excluded] parts were paid for someone else and never count as personal spending. */
data class TxSplit(
    val id: Long = 0,
    val categoryId: Long?,
    val amount: Long,
    val note: String = "",
    val tagId: Long? = null,
    val excluded: Boolean = false,
)

/**
 * One ledger entry. [amount] is signed from the account's point of view: money out is negative.
 * [baseAmount] is the same value in the main currency at the rate locked in [fxRateNanos].
 */
data class Transaction(
    val id: Long = 0,
    val type: TxType,
    val accountId: Long,
    val amount: Long,
    val currency: String,
    val date: CalendarDate,
    val utcMillis: Long,
    val categoryId: Long? = null,
    val payee: String = "",
    val note: String = "",
    val status: TxStatus = TxStatus.CLEARED,
    val transferGroup: String? = null,
    val baseAmount: Long = amount,
    val baseCurrency: String = currency,
    val fxRateNanos: Long = 1_000_000_000L,
    val scope: TxScope = TxScope.PERSONAL,
    val taxDeductible: Boolean = false,
    val excludeFromStats: Boolean = false,
    val fingerprint: String? = null,
    val source: TxSource = TxSource.MANUAL,
    val recurringId: Long? = null,
    val splits: List<TxSplit> = emptyList(),
    val tagIds: List<Long> = emptyList(),
    val hasReceipt: Boolean = false,
    /** When it was written down, whatever day it is for. */
    val createdAt: Long = 0,
)

/** What a form, import or alert wants to save. Amounts are positive; the type sets the sign. */
data class EntryDraft(
    val id: Long = 0,
    val type: TxType,
    val accountId: Long,
    val amount: Long,
    val date: CalendarDate,
    val utcMillis: Long,
    val categoryId: Long? = null,
    val payee: String = "",
    val note: String = "",
    val status: TxStatus = TxStatus.CLEARED,
    val splits: List<TxSplit> = emptyList(),
    val tagIds: List<Long> = emptyList(),
    val scope: TxScope = TxScope.PERSONAL,
    val taxDeductible: Boolean = false,
    val excludeFromStats: Boolean = false,
    /** Null uses the newest known rate; a value is a manual or street rate. */
    val fxRateNanos: Long? = null,
    val fingerprint: String? = null,
    val source: TxSource = TxSource.MANUAL,
    val recurringId: Long? = null,
    /** Transfers only. */
    val toAccountId: Long? = null,
    /** Amount that arrived, when the two accounts use different currencies. */
    val toAmount: Long? = null,
)

data class AuditEntry(val id: Long, val transactionId: Long, val atUtcMillis: Long, val field: String, val before: String, val after: String)

data class Budget(
    val id: Long = 0,
    val name: String,
    /** Empty means every expense category. */
    val categoryIds: List<Long>,
    val limit: Long,
    val rollover: RolloverMode = RolloverMode.NONE,
    val startDate: CalendarDate,
    /** A share of the income instead of a fixed amount, in hundredths of a percent. [limit] is then what it comes to right now. */
    val shareBps: Long? = null,
)

enum class GoalKind { SAVINGS, SINKING_FUND, EMERGENCY }

data class Goal(
    val id: Long = 0,
    val name: String,
    val kind: GoalKind,
    val target: Long,
    val saved: Long = 0,
    val monthly: Long = 0,
    val due: CalendarDate? = null,
    val color: Int = 0,
    /** Where this money lies. Keeps the savings total from counting it twice. */
    val accountId: Long? = null,
)

data class Debt(
    val id: Long = 0,
    val name: String,
    val balance: Long,
    val aprBps: Long,
    val minimum: Long,
    val accountId: Long? = null,
    /** What was owed at the start, or the most that was ever owed here. */
    val original: Long = 0,
) {
    /** How much of it is paid, in hundredths of a percent. */
    val paidBps: Long get() = if (original <= 0) 0 else (MoneyMath.ratioBps(original - balance, original) ?: 0).coerceIn(0, 10_000)
}

enum class Averaging { FIXED, LAST_THREE, LAST_YEAR }

data class RecurringItem(
    val id: Long = 0,
    val name: String,
    val type: TxType,
    val amount: Long,
    val accountId: Long,
    val toAccountId: Long? = null,
    val categoryId: Long? = null,
    val recurrence: Recurrence,
    /** First occurrence that has not been posted yet. */
    val nextDate: CalendarDate,
    val autoPost: Boolean = false,
    val subscription: Boolean = false,
    val active: Boolean = true,
    /** Goes into every entry it writes. */
    val note: String = "",
    /** How the amount of a bill that changes every month is guessed beforehand. */
    val averaging: Averaging = Averaging.FIXED,
)

/**
 * One tap that writes a whole entry: what, how much, from where and what for. The ones a person made or kept never go
 * away by themselves; the app adds its own guesses from habits next to them (see [Shortcuts]).
 */
data class QuickShortcut(
    val id: Long = 0,
    val name: String,
    /** A transfer is money put into savings: into [toAccountId] or [goalId]. */
    val type: TxType,
    /** Without an amount the tap opens the form. */
    val amount: Long?,
    val accountId: Long?,
    val categoryId: Long?,
    val payee: String = "",
    /** Stands in front, in the order the person gave it. */
    val pinned: Boolean = true,
    /** Goes into every entry it writes. */
    val note: String = "",
    /** The currency of [amount]. Empty means that of the account. */
    val currency: String = "",
    val toAccountId: Long? = null,
    val goalId: Long? = null,
    /** Found by the app, not made by the person. */
    val suggested: Boolean = false,
    /** A guess the person does not want to see again. */
    val dismissed: Boolean = false,
    val uses: Int = 0,
    val lastUsedAt: Long = 0,
    val sortOrder: Int = 0,
) {
    /** Everything needed to save it without asking. */
    val ready: Boolean get() = (amount ?: 0) > 0 && accountId != null && (type != TxType.TRANSFER || toAccountId != null || goalId != null)
}

/** Positive [amount]: they owe me. Negative: I owe them. */
data class Iou(
    val id: Long = 0,
    val person: String,
    val amount: Long,
    val currency: String,
    val date: CalendarDate,
    val note: String = "",
    val transactionId: Long? = null,
    val settledOn: CalendarDate? = null,
)

data class MileageTrip(val id: Long = 0, val date: CalendarDate, val meters: Long, val purpose: String, val ratePerKm: Long) {
    val value: Long get() = app.mizan.core.math.MoneyMath.mulDiv(meters, ratePerKm, 1_000)
}

data class Invoice(
    val id: Long = 0,
    val number: String,
    val client: String,
    val amount: Long,
    val currency: String,
    val issued: CalendarDate,
    val due: CalendarDate,
    val paidOn: CalendarDate? = null,
    val note: String = "",
)

enum class PlannedStatus { WAITING, BOUGHT, SKIPPED }

/** Cooling-off queue entry. */
data class PlannedPurchase(
    val id: Long = 0,
    val name: String,
    val amount: Long,
    val createdAt: Long,
    val decideAt: Long,
    val status: PlannedStatus = PlannedStatus.WAITING,
)

data class Receipt(val id: Long = 0, val transactionId: Long?, val fileName: String, val createdAt: Long, val warrantyUntil: CalendarDate? = null, val page: Int = 0, val outingId: Long? = null, val textId: Long? = null)

data class Rule(
    val id: Long = 0,
    val name: String,
    val priority: Int = 0,
    val enabled: Boolean = true,
    /** Created automatically from a correction. */
    val learned: Boolean = false,
    val payeeContains: String = "",
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
    val accountId: Long? = null,
    val type: TxType? = null,
    val setCategoryId: Long? = null,
    val setTagId: Long? = null,
    val setPayee: String? = null,
    val splitCategoryId: Long? = null,
    /** Share of the amount that goes to [splitCategoryId], in basis points. */
    val splitBps: Long? = null,
)

/** Text the app translates: [key] is the English sentence with %1, %2 placeholders. */
data class Msg(val key: String, val args: List<Arg> = emptyList()) {
    constructor(key: String, vararg args: Arg) : this(key, args.toList())
}

sealed interface Arg {
    data class Money(val minor: Long, val currency: String? = null) : Arg
    data class Percent(val bps: Long) : Arg
    data class Day(val date: CalendarDate) : Arg
    /** Shown as "March 2027". */
    data class Month(val date: CalendarDate) : Arg
    data class Count(val value: Long) : Arg
    /** 350 is shown as 3.5. */
    data class Hundredths(val value: Long) : Arg
    /** User content, never translated. */
    data class Text(val value: String) : Arg
    /** Starter names and enum labels that have a translation. */
    data class Term(val key: String) : Arg
}
