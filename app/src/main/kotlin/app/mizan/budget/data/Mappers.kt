package app.mizan.budget.data

import app.mizan.core.domain.Averaging
import app.mizan.core.domain.Account
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.Debt
import app.mizan.core.domain.FamilyBudget
import app.mizan.core.domain.FamilyContribution
import app.mizan.core.domain.FamilyEntry
import app.mizan.core.domain.FamilyGoal
import app.mizan.core.domain.FamilyMember
import app.mizan.core.domain.Foreign
import app.mizan.core.domain.Goal
import app.mizan.core.domain.Invoice
import app.mizan.core.domain.Iou
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.PlannedPurchase
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Rule
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.SubscriptionInfo
import app.mizan.core.domain.RenewalReminders
import app.mizan.core.domain.Tag
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxSplit
import app.mizan.core.math.Allocation
import app.mizan.core.math.Recurrence

fun AccountEntity.toDomain() = Account(id, name, type, currency, openingBalance, color, archived, includeInNetWorth, includeInSafeToSpend, includeInStats, sortOrder, pinned, cardTail, savings, openedOn)
fun Account.toEntity() = AccountEntity(id, name, type, currency, openingBalance, color, archived, includeInNetWorth, includeInSafeToSpend, includeInStats, sortOrder, pinned, cardTail, savings, openedOn = openedOn)

fun CategoryEntity.toDomain() = Category(id, parentId, name, kind, bucket, icon, color, includeInStats, includeInSafeToSpend, archived, sortOrder, pinned)
fun Category.toEntity() = CategoryEntity(id, parentId, name, kind, bucket, icon, color, includeInStats, includeInSafeToSpend, archived, sortOrder, pinned)

fun TagEntity.toDomain() = Tag(id, name, color)
fun Tag.toEntity() = TagEntity(id, name, color)

fun SplitEntity.toDomain() = TxSplit(id, categoryId, amount, note, tagId, excluded)

fun TransactionWithParts.toDomain() = Transaction(
    tx.id, tx.type, tx.accountId, tx.amount, tx.currency, tx.date, tx.utcMillis, tx.categoryId, tx.payee, tx.note, tx.status, tx.transferGroup,
    tx.baseAmount, tx.baseCurrency, tx.fxRateNanos, tx.scope, tx.taxDeductible, tx.excludeFromStats, tx.fingerprint, tx.source, tx.recurringId,
    splits.sortedBy { it.id }.map { it.toDomain() }, tags.map { it.tagId }, receipts.isNotEmpty(), tx.createdAt,
)

fun BudgetEntity.toDomain() = Budget(id, name, categoryIds.split(',').mapNotNull { it.toLongOrNull() }, limitAmount, rollover, startDate, shareBps)
fun Budget.toEntity() = BudgetEntity(id, name, categoryIds.joinToString(","), limit, rollover, startDate, shareBps = shareBps)

fun GoalEntity.toDomain() = Goal(id, name, kind, target, saved, monthly, due, color, accountId, foreign(foreignAmount, foreignCurrency))
fun Goal.toEntity() = GoalEntity(id, name, kind, target, saved, monthly, due, color, accountId, foreignAmount = foreign?.amount, foreignCurrency = foreign?.currency.orEmpty())

fun DebtEntity.toDomain() = Debt(id, name, balance, aprBps, minimum, accountId, original, lent, currency, openedOn, nextDue, dueDay, payAccountId, note)
fun Debt.toEntity(): DebtEntity = stored().run { DebtEntity(id, name.trim(), balance, aprBps, minimum, accountId, maxOf(original, balance), lent, currency, openedOn, nextDue, if (nextDue == null) 0 else dueDay.takeIf { it > 0 } ?: nextDue!!.day, payAccountId, note.trim()) }
internal fun foreign(amount: Long?, currency: String): Foreign? = amount?.takeIf { it > 0 && currency.isNotEmpty() }?.let { Foreign(it, currency) }

fun RecurringEntity.toDomain() = RecurringItem(id, name, type, amount, accountId, toAccountId, categoryId, Recurrence(frequency, intervalCount, anchor, until), nextDate, autoPost, subscription, active, note, Averaging.entries.getOrElse(averaging) { Averaging.FIXED }, foreign(foreignAmount, foreignCurrency))
fun RecurringItem.toEntity() = RecurringEntity(id, name, type, typed ?: amount, accountId, toAccountId, categoryId, recurrence.frequency, recurrence.interval, recurrence.anchor, recurrence.until, nextDate, autoPost, subscription, active, note, averaging.ordinal, foreign?.amount, foreign?.currency.orEmpty())

fun QuickShortcutEntity.toDomain() = QuickShortcut(id, name, type, amount, accountId, categoryId, payee, pinned, note, currency, toAccountId, goalId, suggested, dismissed, uses, lastUsedAt, sortOrder)
fun QuickShortcut.toEntity() = QuickShortcutEntity(id, name.trim(), type, amount, currency, accountId, toAccountId, goalId, categoryId, payee.trim(), note.trim(), pinned, suggested, dismissed, uses, lastUsedAt, sortOrder)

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

fun ReceiptEntity.toDomain() = Receipt(id, transactionId, fileName, createdAt, warrantyUntil, page, outingId, textId)
fun Receipt.toEntity() = ReceiptEntity(id, transactionId, fileName, createdAt, warrantyUntil, page, outingId, textId)
fun SubscriptionEntity.toDomain() = SubscriptionInfo(recurringId, preset, trialEnds, pausedOn, remindDays, lastUsed, endsOn, RenewalReminders.decode(reminders, remindDays))
fun SubscriptionInfo.toEntity() = SubscriptionEntity(recurringId, preset, trialEnds, pausedOn, reminders.maxOrNull() ?: 0, lastUsed, endsOn, RenewalReminders.encode(reminders))

fun ShoppingListEntity.toDomain() = ShoppingList(id, name, categoryId, sort, familyId, archived, createdAt)
fun ShoppingItemEntity.toDomain() = ShoppingItem(id, listId ?: 0, name, quantity, unit, price, categoryId, urgent, note, checked, favorite, boughtOn, sharedId)
fun ShoppingItem.toEntity() = ShoppingItemEntity(id, listId.takeIf { it != 0L }, name, quantity, unit, price, categoryId, urgent, note, checked, favorite, boughtOn, sharedId)

fun AllocationEntity.toDomain() = Allocation(categoryId, periodStart, amount, moved, rollover)
fun Allocation.toEntity() = AllocationEntity(categoryId, periodStart, amount, moved, rollover)

fun FamilyEntry.toEntity(family: String) = FamilyTransactionEntity(family, id, author, kind, amount, date, category, subcategory, title, paidBy, ownMoney, childId, at)
fun FamilyTransactionEntity.toDomain() = FamilyEntry(id, author, kind, amount, date, category, subcategory, title, paidBy, ownMoney, childId, at)
fun FamilyContribution.toEntity(family: String) = FamilyContributionEntity(family, id, author, memberId, amount, date, goalId, note, at)
fun FamilyContributionEntity.toDomain() = FamilyContribution(id, author, memberId, amount, date, goalId, note, at)
fun FamilyBudget.toEntity(family: String) = FamilyBudgetEntity(family, id, name, category, limit, warnBps, childVisible)
fun FamilyBudgetEntity.toDomain() = FamilyBudget(id, name, category, limitAmount, warnBps, childVisible)
fun FamilyGoal.toEntity(family: String) = FamilyGoalEntity(family, id, name, target, due, childVisible)
fun FamilyGoalEntity.toDomain() = FamilyGoal(id, name, target, due, childVisible)
fun FamilyMember.toEntity(family: String, agreed: Long?) = FamilyMemberEntity(family, id, name, role, signKey, boxKey, allowance, agreed, active)
fun FamilyMemberEntity.toDomain() = FamilyMember(id, name, role, signKey, boxKey, allowance, active)
