package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.core.data.FamilySyncRepository
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.data.TrashItem
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AppSetting
import app.mizan.core.domain.Category
import app.mizan.core.domain.Change
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.FamilyPrivacy
import app.mizan.core.domain.Figure
import app.mizan.core.domain.Goal
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Records
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxType
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.parsing.MoneyFinder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.first

/** One line of the list of changes, already in words. */
class LoggedLine(val title: String, val field: String, val before: String, val after: String)

/**
 * Carries out what the assistant prepared and the person approved. Every step goes through the same repositories as the forms,
 * all steps of one request happen together or not at all, and each one is written down and can be taken back.
 */
class ChangeExecutor(
    private val db: MizanDatabase, private val ledger: RoomLedgerRepository, private val planning: RoomPlanningRepository, private val shopping: RoomShoppingRepository,
    private val family: FamilySyncRepository, private val settings: SettingsStore, private val fx: FxRepository,
) {
    private val undos = ConcurrentHashMap<String, List<suspend () -> Unit>>()

    /** What the assistant may read besides the figures. */
    suspend fun records(s: FinanceState): Records {
        val x = s.settings
        return Records(
            s.allShortcuts, shopping.lists().first(), shopping.items().first(),
            mapOf(AppSetting.THEME to x.theme.name, AppSetting.HIDE_BALANCES to "${x.hideBalances}", AppSetting.LANGUAGE to x.language, AppSetting.SUMMARY to x.digest.name),
            s.goalContributions, family.space.first()?.let { FamilyPrivacy.viewFor(it.state, it.myId) },
        )
    }

    /** Finds the amounts in a text, in minor units of the main currency. "$9" in a dinar budget is worth nine dollars. */
    suspend fun figures(question: String, s: FinanceState): (String) -> List<Figure> {
        val base = s.settings.baseCurrency
        val rates = MoneyFinder.find(question, base).mapNotNull { it.currency }.distinct().filter { it != base }.associateWith { fx.rate(it, base) }
        return { text ->
            MoneyFinder.find(text, base).filter { m -> !NO_AMOUNT.containsMatchIn(text.substring(m.end)) && !(m.start > 0 && text[m.start - 1] == '-') && m.amount > 0 }.mapNotNull { m ->
                val currency = m.currency ?: base
                val amount = if (currency == base) m.amount else rates[currency]?.let { Fx.convert(m.amount, Currencies.of(currency), s.base, it) }
                amount?.let { Figure(it, m.start, m.end) }
            }
        }
    }

    /** Returns the name under which [undo] takes everything back. */
    suspend fun apply(changes: List<Change>, lines: List<LoggedLine>, s: FinanceState): String {
        val back = ArrayList<suspend () -> Unit>()
        val batch = UUID.randomUUID().toString()
        db.withTransaction {
            val start = s.context.period.start
            val limits = changes.filterIsInstance<Change.Limit>()
            if (limits.isNotEmpty()) {
                val before = planning.setLimits(limits.mapNotNull { x -> x.categoryId?.let { it to x.after } }.toMap(), start, savings = limits.firstOrNull { it.categoryId == null }?.after, shares = limits.mapNotNull { x -> x.categoryId?.let { id -> x.shareBps?.let { id to it } } }.toMap(), savingsShare = limits.firstOrNull { it.categoryId == null }?.shareBps)
                back += { planning.undoLimits(before) }
            }
            for (x in changes) when (x) {
                is Change.Row -> row(x, back)
                is Change.Balance -> ledger.reconcile(x.account.id, x.after, Clock.today(), x.note)?.let { id -> back += { ledger.trashTransactions(setOf(id)) } }
                is Change.Move -> {
                    val draft = EntryDraft(type = TxType.TRANSFER, accountId = x.from.id, amount = x.amount, date = Clock.today(), utcMillis = Clock.now(), note = x.note, toAccountId = x.to?.id)
                    val saved = planning.putInSavings(draft, x.goal?.id, s.context.toBase(x.from.id, x.amount), "Savings")
                    back += { planning.undoSavings(saved) }
                }
                is Change.Limit, is Change.Setting -> Unit
            }
            val at = Clock.now()
            db.planning().insertChanges(lines.map { ChangeLogEntity(batch = batch, atUtcMillis = at, title = it.title, field = it.field, oldValue = it.before, newValue = it.after) })
            db.planning().purgeChanges(at - KEEP)
        }
        // Settings live outside the database, so they come last, when nothing can fail any more.
        for (x in changes.filterIsInstance<Change.Setting>()) { put(x.key, x.after); back += { put(x.key, x.before) } }
        undos[batch] = back.reversed()
        return batch
    }

    fun canUndo(batch: String): Boolean = undos.containsKey(batch)

    suspend fun undo(batch: String) {
        val steps = undos.remove(batch) ?: return
        try { db.withTransaction { steps.forEach { it() }; db.planning().undoneChanges(batch) } } catch (e: Exception) { undos[batch] = steps; throw e }
    }

    private suspend fun put(key: AppSetting, value: String) = settings.update { s ->
        when (key) {
            AppSetting.THEME -> s.copy(theme = ThemeMode.entries.firstOrNull { it.name == value } ?: s.theme)
            AppSetting.HIDE_BALANCES -> s.copy(hideBalances = value == "true")
            AppSetting.LANGUAGE -> s.copy(language = value)
            AppSetting.SUMMARY -> s.copy(digest = Digest.entries.firstOrNull { it.name == value } ?: s.digest)
        }
    }

    /** What was shown as "before" has to be what is there now. */
    private fun same(ok: Boolean) { if (!ok) throw LedgerException("This has changed in the meantime. Ask me once more.") }

    private suspend fun row(x: Change.Row, back: MutableList<suspend () -> Unit>) {
        val old = x.before
        val new = x.after
        suspend fun trash(kind: TrashKind, id: Long) { ledger.moveToTrash(kind, id); back += { ledger.restore(ledger.trash().first().first { it.kind == kind && it.id == id }) } }
        when (val any = x.any) {
            is Transaction -> {
                val a = old as Transaction
                same(ledger.transaction(a.id)?.let { it.amount == a.amount && it.payee == a.payee && it.note == a.note && it.categoryId == a.categoryId && it.date == a.date && it.accountId == a.accountId } == true)
                if (new == null) { val gone = ledger.trashTransactions(setOf(a.id)); back += { ledger.restoreTransactions(gone) } }
                else if (a.copy(note = any.note) == any) { ledger.setNote(a.id, any.note); back += { ledger.setNote(a.id, a.note) } }
                else { ledger.restoreState(listOf(any)); back += { ledger.restoreState(listOf(a)) } }
            }
            is QuickShortcut -> {
                if (old != null) same(planning.shortcuts().first().any { it.id == any.id && it.copy(uses = 0, lastUsedAt = 0) == (old as QuickShortcut).copy(uses = 0, lastUsedAt = 0) })
                if (new == null) { planning.deleteShortcut(any.id); back += { planning.saveShortcut(any) } }
                else { val id = planning.saveShortcut(any); back += { if (old == null) planning.deleteShortcut(id) else planning.saveShortcut(old as QuickShortcut) } }
            }
            is RecurringItem -> {
                if (old != null) same(planning.recurring().first().any { it == old })
                if (new == null) { planning.deleteRecurring(any.id); back += { planning.saveRecurring(any) } }
                else { val id = planning.saveRecurring(any); back += { if (old == null) planning.deleteRecurring(id) else planning.saveRecurring(old as RecurringItem) } }
            }
            is Category -> {
                if (old != null) same(ledger.categories().first().any { it == old })
                if (new == null) trash(TrashKind.CATEGORY, any.id)
                else { val id = planning.changeCategory(any); back += { if (old == null) ledger.moveToTrash(TrashKind.CATEGORY, id) else planning.changeCategory(old as Category) } }
            }
            is Goal -> {
                if (old != null) same(planning.goals().first().any { it == old })
                if (new == null) trash(TrashKind.GOAL, any.id)
                else { val id = planning.saveGoal(any); back += { if (old == null) ledger.moveToTrash(TrashKind.GOAL, id) else planning.saveGoal(old as Goal) } }
            }
            is Debt -> {
                if (new == null) { planning.deleteDebt(any.id); back += { planning.saveDebt(any) } }
                else { val id = planning.saveDebt(any); back += { if (old == null) planning.deleteDebt(id) else planning.saveDebt(old as Debt) } }
            }
            is Account -> {
                if (new == null) trash(TrashKind.ACCOUNT, any.id)
                else { val id = ledger.saveAccount(any); back += { if (old == null) ledger.moveToTrash(TrashKind.ACCOUNT, id) else ledger.saveAccount(old as Account) } }
            }
            is ShoppingItem -> {
                if (old != null) same(shopping.items().first().any { it == old })
                if (new == null) { shopping.deleteItem(any.id); back += { shopping.saveItem(any) } }
                else { val id = shopping.saveItem(any); back += { if (old == null) shopping.deleteItem(id) else shopping.saveItem(old as ShoppingItem) } }
            }
            else -> error("unknown record")
        }
    }

    private companion object {
        const val KEEP = 180 * 86_400_000L
        /** 18%, the 5th, 2026-12-05 and "1-tap" are not amounts of money. */
        val NO_AMOUNT = Regex("""^(?:\s*[%٪]|\s*percent\b|st\b|nd\b|rd\b|th\b|-\d|-tap)""")
    }
}
