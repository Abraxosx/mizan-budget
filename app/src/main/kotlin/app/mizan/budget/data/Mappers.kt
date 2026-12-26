package app.mizan.budget.data

import app.mizan.core.domain.Account
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryTemplate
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
import app.mizan.core.domain.TxSplit
import app.mizan.core.math.Recurrence

fun AccountEntity.toDomain() = Account(id, name, type, currency, openingBalance, color, archived, includeInNetWorth, includeInSafeToSpend, includeInStats, sortOrder, pinned, cardTail)
fun Account.toEntity() = AccountEntity(id, name, type, currency, openingBalance, color, archived, includeInNetWorth, includeInSafeToSpend, includeInStats, sortOrder, pinned, cardTail)

fun CategoryEntity.toDomain() = Category(id, parentId, name, kind, bucket, icon, color, includeInStats, includeInSafeToSpend, archived, sortOrder, pinned)
fun Category.toEntity() = CategoryEntity(id, parentId, name, kind, bucket, icon, color, includeInStats, includeInSafeToSpend, archived, sortOrder, pinned)

fun TagEntity.toDomain() = Tag(id, name, color)
fun Tag.toEntity() = TagEntity(id, name, color)

fun SplitEntity.toDomain() = TxSplit(id, categoryId, amount, note, tagId, excluded)

fun TransactionWithParts.toDomain() = Transaction(
    tx.id, tx.type, tx.accountId, tx.amount, tx.currency, tx.date, tx.utcMillis, tx.categoryId, tx.payee, tx.note, tx.status, tx.transferGroup,
    tx.baseAmount, tx.baseCurrency, tx.fxRateNanos, tx.scope, tx.taxDeductible, tx.excludeFromStats, tx.fingerprint, tx.source, tx.recurringId,
    splits.sortedBy { it.id }.map { it.toDomain() }, tags.map { it.tagId }, receipts.isNotEmpty(),
)

fun BudgetEntity.toDomain() = Budget(id, name, categoryIds.split(',').mapNotNull { it.toLongOrNull() }, limitAmount, rollover, startDate)
fun Budget.toEntity() = BudgetEntity(id, name, categoryIds.joinToString(","), limit, rollover, startDate)

fun GoalEntity.toDomain() = Goal(id, name, kind, target, saved, monthly, due, color)
fun Goal.toEntity() = GoalEntity(id, name, kind, target, saved, monthly, due, color)

fun DebtEntity.toDomain() = Debt(id, name, balance, aprBps, minimum, accountId)
fun Debt.toEntity() = DebtEntity(id, name, balance, aprBps, minimum, accountId)

fun RecurringEntity.toDomain() = RecurringItem(id, name, type, amount, accountId, toAccountId, categoryId, Recurrence(frequency, intervalCount, anchor, until), nextDate, autoPost, subscription, active)
fun RecurringItem.toEntity() = RecurringEntity(id, name, type, amount, accountId, toAccountId, categoryId, recurrence.frequency, recurrence.interval, recurrence.anchor, recurrence.until, nextDate, autoPost, subscription, active)

fun TemplateEntity.toDomain() = EntryTemplate(id, name, type, amount, accountId, categoryId, payee, pinned)
fun EntryTemplate.toEntity() = TemplateEntity(id, name, type, amount, accountId, categoryId, payee, pinned)

fun IouEntity.toDomain() = Iou(id, person, amount, currency, date, note, transactionId, settledOn)
fun Iou.toEntity() = IouEntity(id, person, amount, currency, date, note, transactionId, settledOn)

fun RuleEntity.toDomain() = Rule(id, name, priority, enabled, learned, payeeContains, minAmount, maxAmount, accountId, type, setCategoryId, setTagId, setPayee, splitCategoryId, splitBps)
fun Rule.toEntity() = RuleEntity(id, name, priority, enabled, learned, payeeContains, minAmount, maxAmount, accountId, type, setCategoryId, setTagId, setPayee, splitCategoryId, splitBps)

fun TripEntity.toDomain() = MileageTrip(id, date, meters, purpose, ratePerKm)
fun MileageTrip.toEntity() = TripEntity(id, date, meters, purpose, ratePerKm)

fun InvoiceEntity.toDomain() = Invoice(id, number, client, amount, currency, issued, due, paidOn, note)
fun Invoice.toEntity() = InvoiceEntity(id, number, client, amount, currency, issued, due, paidOn, note)

fun PlannedPurchaseEntity.toDomain() = PlannedPurchase(id, name, amount, createdAt, decideAt, status)
fun PlannedPurchase.toEntity() = PlannedPurchaseEntity(id, name, amount, createdAt, decideAt, status)

fun ReceiptEntity.toDomain() = Receipt(id, transactionId, fileName, createdAt, warrantyUntil)
fun Receipt.toEntity() = ReceiptEntity(id, transactionId, fileName, createdAt, warrantyUntil)
