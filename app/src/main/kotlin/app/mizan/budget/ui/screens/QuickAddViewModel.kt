package app.mizan.budget.ui.screens

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import app.mizan.budget.ai.VoiceEvent
import app.mizan.budget.ai.VoiceInput
import app.mizan.budget.data.Clock
import app.mizan.budget.data.EntryExtras
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.SuggestionEntity
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.scan.ReceiptScannerManager
import app.mizan.budget.scan.ScanPage
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.core.data.FamilySpace
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.data.ShoppingRepository
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.ErrorKind
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyPrivacy
import app.mizan.core.domain.Iou
import app.mizan.core.domain.PlannedPurchase
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RulesEngine
import app.mizan.core.domain.Shopping
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.ShoppingUnit
import app.mizan.core.domain.Shortcuts
import app.mizan.core.domain.Starter
import app.mizan.core.domain.Tag
import app.mizan.core.domain.TelemetryEvent
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxSplit
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.Allocation
import app.mizan.core.math.BucketMath
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Deduction
import app.mizan.core.math.Fx
import app.mizan.core.math.LedgerMath
import app.mizan.core.math.MoneyMath
import app.mizan.core.parsing.AmountParser
import app.mizan.core.parsing.BankAlertParser
import app.mizan.core.parsing.Calculator
import app.mizan.core.parsing.EntryKind
import app.mizan.core.parsing.Numerals
import app.mizan.core.parsing.ParsedEntry
import app.mizan.core.parsing.QuickAddParser
import app.mizan.core.parsing.ReceiptParser
import app.mizan.core.parsing.ShoppingParser
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class SplitRow(val key: String = UUID.randomUUID().toString(), val categoryId: Long? = null, val amount: Long = 0, val note: String = "", val tagId: Long? = null, val excluded: Boolean = false)

/** The four things a person can write down. Putting money in savings is kept as a transfer, but nobody has to know that word. */
enum class EntryMode(val type: TxType, val label: String, val title: String) {
    EXPENSE(TxType.EXPENSE, "Expense", "Add expense"), INCOME(TxType.INCOME, "Income", "Add income"), SAVINGS(TxType.TRANSFER, "Savings", "Put in savings"), TRANSFER(TxType.TRANSFER, "Transfer", "Move between accounts")
}

@Immutable
data class QuickAddUi(
    val open: Boolean = false,
    val editId: Long = 0,
    val type: TxType = TxType.EXPENSE,
    val expression: String = "",
    val accountId: Long? = null,
    val toAccountId: Long? = null,
    val toAmount: Long? = null,
    val categoryId: Long? = null,
    val payee: String = "",
    val note: String = "",
    val date: CalendarDate = Clock.today(),
    val pending: Boolean = false,
    val splits: List<SplitRow> = emptyList(),
    val tagIds: List<Long> = emptyList(),
    val business: Boolean = false,
    val taxDeductible: Boolean = false,
    val excludeFromStats: Boolean = false,
    val rate: String = "",
    /** The currency the amount is typed in, when it is another one than that of the account, with what one of it is worth there. */
    val currency: String? = null,
    val worth: Map<String, Long> = emptyMap(),
    /** Number of people the bill is shared between, including me. */
    val shareWays: Int = 1,
    val sharePeople: String = "",
    val source: TxSource = TxSource.MANUAL,
    /** The scanned pages, as they can still be changed. */
    val pages: List<ScanPage> = emptyList(),
    val suggestions: List<Transaction> = emptyList(),
    val listening: Boolean = false,
    val heard: String = "",
    /** The category came from the time of the day and gives way to anything that is known better. */
    val guessed: Boolean = false,
    val scanning: Boolean = false,
    val askFor: AskFor = AskFor.NOTHING,
    val more: Boolean = false,
    val saving: Boolean = false,
    /** The entry as the parser understood it; a correction becomes a rule. */
    val parsed: EntryDraft? = null,
    val suggestionId: Long? = null,
    val savedCount: Int = 0,
    /** False while editing an entry whose shares were partly paid back: those stay as they are. */
    val rebuildShares: Boolean = true,
    /** Another bucket that pays for what the chosen one cannot. */
    val coverFrom: Long? = null,
    val typing: Boolean = false,
    /** Puts a copy of this entry into the family space. */
    val familyShare: Boolean = false,
    /** Which family gets it. Null is the one that is open. */
    val familyId: String? = null,
    val familyOwnMoney: Boolean = true,
    val familyPayee: Boolean = false,
    /** Money is put aside: into [toAccountId], into [goalId], or into a first savings account when both are empty. */
    val savings: Boolean = false,
    val goalId: Long? = null,
    /** What that first savings account is called, in the language of the app. */
    val savingsName: String = "Savings",
    /** Money that arrives in one of the accounts, asked for by that name. */
    val deposit: Boolean = false,
    /** Several entries understood from one sentence. They are looked over and saved together. */
    val batch: List<EntryDraft> = emptyList(),
    /** A receipt was read, and nobody has said yet what should happen with it. */
    val receipt: ReadReceipt? = null,
    val choosing: Boolean = false,
    /** The same amount at the same place was written down a moment ago. */
    val twice: Transaction? = null,
) {
    enum class AskFor { NOTHING, VOICE, PHOTO }

    val mode: EntryMode get() = when { savings -> EntryMode.SAVINGS; type == TxType.INCOME -> EntryMode.INCOME; type == TxType.TRANSFER -> EntryMode.TRANSFER; else -> EntryMode.EXPENSE }

    /** Something the person entered that a scan or a sentence must not wipe. */
    val started: Boolean get() = editId != 0L || note.isNotBlank() || tagIds.isNotEmpty() || pages.isNotEmpty() || pending || payee.isNotBlank() || expression.isNotEmpty()
}

/** What stands on a scanned receipt: the words for the search, and the figures. */
data class ReadReceipt(val parsed: app.mizan.core.parsing.ParsedReceipt, val text: String)

/** The calculator line [e] after the key [k]. */
internal fun pressed(e: String, k: String): String = when (k) {
    "C" -> ""
    "⌫" -> e.dropLast(1)
    "+", "-", "×", "÷" -> if (e.isEmpty()) e else if (e.last() in "+-×÷") e.dropLast(1) + k else e + k
    "." -> if (e.isNotEmpty() && e.last() in "%)") e else if (e.takeLastWhile { it.isDigit() || it == '.' }.contains('.')) e else if (e.isEmpty() || !e.last().isDigit()) e + "0." else e + "."
    // A digit straight after "%" or ")" would make no sum.
    else -> if (e.length >= 40 || (e.isNotEmpty() && e.last() in "%)")) e else e + k
}

/** The line with a tip, a discount or a division behind it. A sum is put in brackets before it is divided. */
internal fun adjusted(e: String, suffix: String): String =
    if (e.isEmpty() || !e.last().let { it.isDigit() || it == '%' || it == ')' }) e else if (suffix.startsWith("÷") && e.any { it in "+-" }) "($e)$suffix" else e + suffix

class QuickAddViewModel(
    private val ledger: RoomLedgerRepository,
    private val planning: RoomPlanningRepository,
    private val store: FinanceStore,
    private val scanner: ReceiptScannerManager,
    private val voice: VoiceInput,
    private val fx: FxRepository,
    private val shopping: ShoppingRepository,
    private val family: FamilyRepository,
    private val settings: SettingsStore,
    private val together: app.mizan.budget.data.RoomTogetherRepository,
) : MizanViewModel() {
    private val state = MutableStateFlow(QuickAddUi())
    val ui: StateFlow<QuickAddUi> = state.asStateFlow()
    private var suggestJob: Job? = null
    private var voiceJob: Job? = null
    private var scanJob: Job? = null
    val space: StateFlow<FamilySpace?> = family.space.keep(null)
    val families: StateFlow<List<app.mizan.core.data.FamilyHead>> = family.families.keep(emptyList())

    /** False after the process was restored, when an open form has to be started again from its intent. */
    var started = false
        private set

    /** Every way of opening the form ends what the previous one was still doing. */
    private fun show(next: QuickAddUi) { stopWork(); started = true; state.value = next }
    private fun stopWork() { voiceJob?.cancel(); scanJob?.cancel(); suggestJob?.cancel() }

    fun set(change: (QuickAddUi) -> QuickAddUi) = state.update(change)
    /** Swiping the form away while it is being saved must not lose anything, so that is ignored. */
    fun close() {
        val last = state.value
        if (last.saving) return
        reset()
        // Swiped away by accident: what was typed is one tap away.
        if (last.open && last.editId == 0L && (last.expression.isNotEmpty() || last.note.isNotBlank() || last.pages.isNotEmpty())) Messages.show("Not saved", undo = { started = true; state.value = last.copy(listening = false, scanning = false) })
    }
    private fun reset() { stopWork(); state.value = QuickAddUi() }

    /** "Deposit to account": an income whose place matters more than its source. */
    fun openDeposit(accountId: Long? = null) = work { val s = store.current(); show(QuickAddUi(open = true, type = TxType.INCOME, accountId = accountId ?: spendingAccount(s, TxType.INCOME), date = s.today, deposit = true)) }

    fun changeInBatch(i: Int, change: (EntryDraft) -> EntryDraft) = state.update { u -> u.copy(batch = u.batch.mapIndexed { k, d -> if (k == i) change(d) else d }) }
    fun dropFromBatch(i: Int) = state.update { u -> u.copy(batch = u.batch.filterIndexed { k, _ -> k != i }) }

    /** All of them or none, and one tap takes all of them back. */
    fun saveBatch(onDone: () -> Unit = {}) {
        if (!saving.compareAndSet(false, true)) return
        state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val ok = withContext(NonCancellable) { attempt {
                val ids = ledger.saveEntries(state.value.batch)
                Diagnostics.event(TelemetryEvent.ENTRY_SAVED)
                Messages.show("%1 entries saved", "${ids.size}", undo = { ledger.trashTransactions(ids.toSet()) })
            } }
            saving.set(false)
            state.update { it.copy(saving = false) }
            if (ok) { reset(); onDone() }
        }
    }

    /** Tapping the kind that is already chosen changes nothing. */
    fun mode(mode: EntryMode, s: FinanceState) = state.update {
        if (it.mode == mode) return@update it
        val next = it.copy(type = mode.type, savings = false, deposit = false, goalId = null, categoryId = null, splits = emptyList(), shareWays = 1, toAccountId = null, toAmount = null, rate = "", coverFrom = null, pending = false)
        if (mode == EntryMode.SAVINGS) aside(next, s, null) else next
    }

    private var lastPlace: Pair<Long?, Long?>? = null

    /** Fills in where the money comes from and where it goes, so that only the amount is left to type. */
    private fun aside(u: QuickAddUi, s: FinanceState, goal: Long?): QuickAddUi {
        val from = s.account(u.accountId)?.takeIf { !it.savings && !it.archived }?.id ?: spendingAccount(s, TxType.EXPENSE)
        val places = s.activeAccounts.filter { it.savings && it.id != from }.map { it.id }
        val goals = s.context.goals.filter { it.saved < it.target }.map { it.id }
        val used = s.transactions.firstOrNull { it.type == TxType.TRANSFER && it.amount > 0 && it.accountId in places }?.accountId
        val (account, wish) = when {
            goal != null -> null to goal
            else -> lastPlace?.takeIf { (a, g) -> a in places || g in goals } ?: used?.let { it to null } ?: places.firstOrNull()?.let { it to null } ?: (null to goals.firstOrNull())
        }
        return u.copy(type = TxType.TRANSFER, savings = true, accountId = from, toAccountId = account, goalId = wish)
    }

    /** One of the two is chosen, never both. */
    fun place(accountId: Long?, goalId: Long?) = state.update { it.copy(toAccountId = accountId, goalId = goalId, toAmount = null) }

    /** Starts a goal from inside the form and saves into it right away. */
    fun newGoal(name: String, target: Long, done: () -> Unit) = work(done) {
        val s = store.current()
        val id = planning.startGoal(name, target, s.settings.baseCurrency, state.value.savingsName)
        store.state.first { it != null && it.context.goals.any { g -> g.id == id } }
        place(null, id)
    }

    private val offer = MutableStateFlow(false)
    /** True after an income worth dividing was saved, until the person answers. */
    val divide: StateFlow<Boolean> = offer.asStateFlow()
    fun dividingAnswered() { offer.value = false }
    /** The income the offer is about, in the main currency. */
    var arrived: Long = 0
        private set

    /** Small amounts next to the income of the period do not ask to be divided again. */
    private fun worthDividing(u: QuickAddUi, s: FinanceState): Boolean {
        if (u.editId != 0L || u.type != TxType.INCOME || u.date !in s.context.period || u.pending || u.excludeFromStats) return false
        val amount = s.context.toBase(u.accountId ?: return false, amount(u, currencyOf(s, u.accountId)) ?: return false)
        val category = s.category(u.categoryId)
        return (category?.parentId?.let(s::category) ?: category)?.name == SALARY || amount * 5 >= s.analytics.income(s.context.period)
    }

    /** Another currency may count in other units, so split parts and typed rates cannot simply stay. */
    fun account(id: Long?, s: FinanceState) = state.update {
        val from = Currencies.of(currencyOf(s, it.accountId))
        val to = Currencies.of(currencyOf(s, id))
        val same = from.code == to.code
        val splits = if (from.decimals == to.decimals) it.splits else it.splits.map { row -> row.copy(amount = Fx.convert(row.amount, from, to, Fx.SCALE)) }
        it.copy(accountId = id, toAccountId = it.toAccountId.takeIf { t -> t != id }, splits = splits, rate = if (same) it.rate else "", toAmount = if (same) it.toAmount else null)
    }

    /** The currency a typed rate is about: one unit of it in the main currency. Null when no rate is needed. */
    fun rateCurrency(u: QuickAddUi, s: FinanceState): String? = listOfNotNull(currencyOf(s, u.accountId), if (u.type == TxType.TRANSFER && u.toAccountId != null) currencyOf(s, u.toAccountId) else null).firstOrNull { it != s.settings.baseCurrency }

    private fun currencyOf(s: FinanceState, accountId: Long?) = s.account(accountId)?.currency ?: s.settings.baseCurrency

    private fun defaultAccount(s: FinanceState): Long? = spendingAccount(s, TxType.EXPENSE)

    /** Where money of this kind went or arrived last time. Savings are not spent by accident. */
    private fun spendingAccount(s: FinanceState, type: TxType): Long? {
        val active = s.activeAccounts.let { l -> l.filter { !it.savings }.ifEmpty { l } }
        val recent = s.transactions.firstOrNull { t -> t.type == type && active.any { it.id == t.accountId } }?.accountId
        return recent ?: active.firstOrNull { it.pinned }?.id ?: active.firstOrNull()?.id
    }

    /** Coffee in the morning and dinner in the evening, once that is really a habit. */
    private fun usualCategory(s: FinanceState): Long? {
        val zone = java.time.ZoneId.systemDefault()
        fun minute(at: Long) = java.time.Instant.ofEpochMilli(at).atZone(zone).let { it.hour * 60 + it.minute }
        val fit = s.activeCategories.filter { it.kind == CategoryKind.EXPENSE }.map { it.id }.toSet()
        // Only entries typed in on the day itself tell a time.
        val past = s.transactions.asSequence().filter { it.type == TxType.EXPENSE && it.splits.isEmpty() && it.source == TxSource.MANUAL && it.categoryId in fit && it.date > s.today.plusDays(-60) }.take(400).map { minute(it.utcMillis) to it.categoryId!! }.toList()
        return app.mizan.core.domain.Habit.category(past, minute(Clock.now()))
    }

    /** Where money from this account went last time. */
    private fun lastTarget(s: FinanceState, from: Long?): Long? {
        val group = s.transactions.firstOrNull { it.type == TxType.TRANSFER && it.accountId == from && it.amount < 0 }?.transferGroup ?: return null
        return s.transactions.firstOrNull { it.transferGroup == group && it.amount > 0 }?.accountId?.takeIf { id -> s.activeAccounts.any { it.id == id } }
    }

    fun openNew(type: TxType = TxType.EXPENSE, accountId: Long? = null, categoryId: Long? = null, ask: QuickAddUi.AskFor = QuickAddUi.AskFor.NOTHING) = work {
        val s = store.current()
        val from = accountId?.takeIf { id -> s.activeAccounts.any { it.id == id } } ?: spendingAccount(s, if (type == TxType.INCOME) type else TxType.EXPENSE)
        val usual = if (type == TxType.EXPENSE && ask == QuickAddUi.AskFor.NOTHING) usualCategory(s) else null
        show(QuickAddUi(open = true, type = type, accountId = from, toAccountId = if (type == TxType.TRANSFER) lastTarget(s, from) else null, categoryId = categoryId ?: usual, guessed = categoryId == null && usual != null, date = s.today, askFor = ask))
        suggest("")
    }

    /** The income form with the salary category already chosen. */
    fun openSalary() = work {
        val s = store.current()
        val income = s.activeCategories.filter { it.kind == CategoryKind.INCOME }
        openNew(TxType.INCOME, categoryId = (income.firstOrNull { it.name == SALARY } ?: income.firstOrNull { it.icon == "work" && it.parentId == null } ?: income.singleOrNull { it.parentId == null })?.id)
    }

    /** Amount, place, done. [amount] in the main currency fills the first of them in. */
    fun openSavings(goal: Long? = null, amount: Long? = null) = work {
        val s = store.current()
        val u = aside(QuickAddUi(open = true, date = s.today), s, goal)
        show(if (amount == null || amount <= 0) u else u.copy(expression = typed(amount, u, s)))
    }

    /** Pays a card from the account that is used most. [owed] is in the main currency. */
    fun openMove(to: Long?, owed: Long?) = work {
        val s = store.current(); val from = spendingAccount(s, TxType.EXPENSE).let { id -> if (id != to && s.account(id)?.type != app.mizan.core.domain.AccountType.CARD) id else s.activeAccounts.firstOrNull { it.id != to && it.type.liquid && it.type != app.mizan.core.domain.AccountType.CARD }?.id }
        val u = QuickAddUi(open = true, type = TxType.TRANSFER, accountId = from, toAccountId = to, date = s.today)
        show(if (owed == null || owed <= 0) u else u.copy(expression = typed(owed, u, s)))
    }

    /** An amount of the main currency as it would be typed for the account it is taken from. */
    private fun typed(base: Long, u: QuickAddUi, s: FinanceState): String {
        val currency = currencyOf(s, u.accountId)
        val one = u.accountId?.let { s.context.toBase(it, MILLION) } ?: MILLION
        val own = if (currency == s.settings.baseCurrency || one <= 0) base else MoneyMath.mulDiv(base, MILLION, one)
        return AmountParser.toPlain(own, Currencies.of(currency).decimals)
    }

    /** A share of the income goes into the amount. The same share twice empties it again. */
    fun saveShare(amount: Long, s: FinanceState) = state.update { u -> typed(amount, u, s).let { u.copy(expression = if (u.expression == it) "" else it) } }

    /** `mizan://add?amount=&type=&payee=&note=&account=&category=&template=&start=` from the tile, widget, Tasker or an NFC tag. */
    fun openFrom(uri: Uri, trusted: Boolean) = work {
        val s = store.current()
        uri.getQueryParameter("template")?.toLongOrNull()?.let { id ->
            planning.shortcuts().first().firstOrNull { it.id == id }?.let { return@work useTemplate(it, s) }
        }
        val account = uri.getQueryParameter("account")?.let { n -> s.activeAccounts.firstOrNull { it.name.equals(n, true) } }?.id ?: defaultAccount(s)
        val type = when (uri.getQueryParameter("type")?.lowercase()) { "income" -> TxType.INCOME; "transfer" -> TxType.TRANSFER; else -> TxType.EXPENSE }
        val decimals = Currencies.of(currencyOf(s, account)).decimals
        show(QuickAddUi(
            open = true, type = type, accountId = account, date = s.today,
            expression = uri.getQueryParameter("amount")?.let { AmountParser.parse(it, decimals) }?.takeIf { it > 0 }?.let { AmountParser.toPlain(it, decimals) }.orEmpty(),
            payee = uri.getQueryParameter("payee").orEmpty().take(120), note = uri.getQueryParameter("note").orEmpty().take(500),
            categoryId = uri.getQueryParameter("category")?.let { n -> s.activeCategories.firstOrNull { it.name.equals(n, true) } }?.id,
            // A link on a web page may fill in the form, but it may not switch the microphone on.
            askFor = if (!trusted) QuickAddUi.AskFor.NOTHING else when (uri.getQueryParameter("start")) { "voice" -> QuickAddUi.AskFor.VOICE; "scan" -> QuickAddUi.AskFor.PHOTO; else -> QuickAddUi.AskFor.NOTHING },
        ))
        suggest("")
    }

    /** One tap on a shortcut writes the entry. Whatever is missing to do that opens the form instead. */
    fun logNow(x: QuickShortcut) = work {
        val s = store.current()
        val draft = Shortcuts.draft(x, s.activeAccounts, s.activeCategories, s.today, Clock.now())
        val inBase = draft?.let { s.context.toBase(it.accountId, it.amount) } ?: 0
        if (draft == null || inBase <= 0) return@work useTemplate(x, s)
        val tapped = planning.tap(x, draft, inBase)
        tapped.transactionId?.let { roundUp(it, s) }
        Diagnostics.event(TelemetryEvent.SHORTCUT_LOGGED)
        Messages.show("Saved: %1", x.name, undo = { planning.undoTap(tapped) }, edit = tapped.transactionId?.let { id -> { openExisting(id, asNew = false) } })
    }

    fun openTemplate(t: QuickShortcut) = work { useTemplate(t, store.current()) }

    private suspend fun useTemplate(t: QuickShortcut, s: FinanceState) {
        val account = t.accountId?.takeIf { id -> s.activeAccounts.any { it.id == id } } ?: defaultAccount(s)
        val target = Currencies.of(currencyOf(s, account))
        // The amount was saved in the template's own account currency.
        val saved = Currencies.of(t.currency.ifEmpty { currencyOf(s, t.accountId) })
        val amount = t.amount?.let { a -> if (saved.code == target.code) a else fx.rate(saved.code, target.code)?.let { Fx.convert(a, saved, target, it) } }
        show(QuickAddUi(
            open = true, type = t.type, accountId = account, toAccountId = if (t.type == TxType.TRANSFER) t.toAccountId ?: if (t.goalId != null) null else lastTarget(s, account) else null, categoryId = t.categoryId?.takeIf { id -> s.activeCategories.any { it.id == id } },
            savings = t.type == TxType.TRANSFER && (t.goalId != null || s.account(t.toAccountId)?.savings == true), goalId = t.goalId, note = t.note,
            payee = if (t.type == TxType.TRANSFER) "" else t.payee.ifBlank { t.name }, date = s.today, expression = amount?.let { AmountParser.toPlain(it, target.decimals) }.orEmpty(), source = TxSource.TEMPLATE,
        ))
    }

    /** [asNew] is "Add again": the same entry, dated today. */
    fun openExisting(id: Long, asNew: Boolean) = work {
        val s = store.current()
        val t = ledger.transaction(id) ?: throw LedgerException("This entry no longer exists. If it was deleted, look in the trash.")
        if (t.type == TxType.ADJUSTMENT) throw LedgerException("A balance adjustment cannot be edited. Delete it, then use Adjust balance again.")
        val legs = if (t.transferGroup != null) s.transactions.filter { it.transferGroup == t.transferGroup } else emptyList()
        val from = legs.firstOrNull { it.amount < 0 } ?: t
        val to = legs.firstOrNull { it.amount > 0 && it.id != from.id }
        val foreign = if (from.currency != from.baseCurrency) from else to?.takeIf { it.currency != it.baseCurrency }
        val account = if (asNew && s.account(from.accountId)?.archived != false) s.activeAccounts.firstOrNull { it.currency == from.currency }?.id ?: defaultAccount(s) else from.accountId
        val ious = planning.iousOf(id)
        // A bill shared evenly goes back to "shared by 3", not to two mysterious parts.
        val total = MoneyMath.abs(from.amount)
        val shared = t.splits.size == 2 && t.splits[1].excluded && ious.isNotEmpty() && t.splits[0].amount == MoneyMath.splitEvenly(total, ious.size + 1)[0]
        val settled = ious.any { it.settledOn != null }
        val even = shared && (asNew || !settled)
        val fromFile = t.source in setOf(TxSource.IMPORT, TxSource.ALERT, TxSource.RECEIPT, TxSource.VOICE)
        val sharedWith = if (asNew) null else family.sharedIn(id).keys.firstOrNull()
        show(QuickAddUi(
            open = true, editId = if (asNew) 0 else from.id, type = t.type, accountId = account, toAccountId = to?.accountId,
            toAmount = to?.amount?.takeIf { to.currency != from.currency && !asNew },
            expression = AmountParser.toPlain(total, Currencies.of(from.currency).decimals), categoryId = if (even) t.splits[0].categoryId else t.categoryId, payee = t.payee, note = t.note,
            date = if (asNew) s.today else t.date, pending = !asNew && t.status == TxStatus.PENDING,
            splits = if (even) emptyList() else t.splits.map { SplitRow(categoryId = it.categoryId, amount = it.amount, note = it.note, tagId = it.tagId, excluded = it.excluded) },
            tagIds = t.tagIds, business = t.scope == TxScope.BUSINESS, taxDeductible = t.taxDeductible, excludeFromStats = t.excludeFromStats && t.type != TxType.TRANSFER,
            rate = if (!asNew && foreign != null) Fx.formatRate(foreign.fxRateNanos) else "", shareWays = if (even) ious.size + 1 else 1, sharePeople = if (even) ious.joinToString { it.person } else "",
            rebuildShares = asNew || !settled, more = t.splits.isNotEmpty(), familyShare = sharedWith != null, familyId = sharedWith,
            // Correcting an imported entry teaches the same lesson as correcting a new one.
            parsed = if (!asNew && fromFile) EntryDraft(type = t.type, accountId = from.accountId, amount = total, date = t.date, utcMillis = t.utcMillis, categoryId = t.categoryId, payee = t.payee) else null,
        ))
    }

    fun openSuggestion(x: SuggestionEntity) = work {
        val s = store.current()
        val account = x.accountHint?.let { tail -> s.activeAccounts.firstOrNull { it.cardTail == tail } }
            ?: s.activeAccounts.firstOrNull { it.currency == x.currency && !it.type.liability }
        fill(
            ParsedEntry(
                kind = when (x.type) { TxType.INCOME -> EntryKind.INCOME; TxType.TRANSFER -> EntryKind.TRANSFER; else -> EntryKind.EXPENSE },
                amount = x.amount, currency = x.currency, merchant = x.payee.ifBlank { null }, categoryHint = x.categoryHint, date = x.date,
            ),
            s, TxSource.ALERT, account?.id, x.id, fresh = true,
        )
    }

    /** Shared text is a bank message or a sentence; whichever parser understands it wins. */
    fun openText(text: String, source: TxSource = TxSource.MANUAL) = work { stopWork(); understand(text.take(MAX_TEXT), source, fresh = true) }

    /** A sentence typed into the open form. */
    fun sentence(text: String) = work { state.update { it.copy(typing = false) }; understand(text.take(MAX_TEXT), TxSource.VOICE, fresh = false) }

    private suspend fun understand(text: String, source: TxSource, fresh: Boolean) {
        val s = store.current()
        if (state.value.editId == 0L || fresh) shoppingFrom(text)?.let { return }
        val currency = currencyOf(s, state.value.accountId ?: defaultAccount(s))
        // "50 coffee and 120 gas" is two entries. A bank message is one, however many figures it holds.
        if (state.value.editId == 0L && (source == TxSource.VOICE || BankAlertParser.parse(text, currency, s.today) == null)) {
            val many = QuickAddParser.parseMany(text, currency, s.today, s.activeAccounts.map { it.name })
            if (many.size > 1) { batch(many, s, source); return }
        }
        val spoken = QuickAddParser.parse(text, currency, s.today, s.activeAccounts.map { it.name })
        // A person who speaks means what the sentence says; a bank message is for the bank parser unless a person clearly wrote it.
        val sentence = source == TxSource.VOICE || (spoken != null && (spoken.splitWays > 1 || spoken.toAccountHint != null || (spoken.date != null && spoken.date != s.today)))
        val entry = if (sentence) spoken ?: BankAlertParser.parse(text, currency, s.today) else BankAlertParser.parse(text, currency, s.today) ?: spoken
        if (entry == null) {
            Messages.show("No amount was found in that text. Type the amount yourself.")
            if (fresh) show(QuickAddUi(open = true, accountId = defaultAccount(s), note = text.take(500), date = s.today))
            return
        }
        fill(entry, s, source, null, null, fresh)
    }

    /** "Add 2 kg tomatoes to the Bazaar list" is not an expense yet. */
    /** Something went to a shopping list instead of into the form. */
    val listed = MutableStateFlow(false)

    private suspend fun shoppingFrom(text: String): Unit? {
        val lists = shopping.lists().first()
        val said = ShoppingParser.parse(text, lists.map { it.name }) ?: return null
        val list = lists.firstOrNull { it.name == said.list } ?: lists.firstOrNull() ?: ShoppingList(name = "Bazaar", createdAt = Clock.now()).let { it.copy(id = shopping.saveList(it)) }
        val known = Shopping.frequent(shopping.history().first(), limit = Int.MAX_VALUE).associateBy { it.name.lowercase() }
        val ids = said.items.map { i ->
            val before = known[i.name.lowercase()]
            shopping.saveItem(
                ShoppingItem(
                    listId = list.id, name = i.name, quantity = i.quantity, unit = i.unit?.let(ShoppingUnit::valueOf) ?: before?.unit ?: ShoppingUnit.PIECE, price = before?.price?.takeIf { i.unit == null || before.unit.name == i.unit },
                    categoryId = before?.categoryId, favorite = before?.favorite ?: false,
                ),
            )
        }
        Messages.show("Added to %1: %2", list.name, said.items.joinToString { it.name }, undo = { ids.forEach { shopping.deleteItem(it) } })
        if (!state.value.started) reset()
        listed.value = true
        return Unit
    }

    /** Puts what was understood into the form. Unless [fresh], everything the person already entered stays. */
    private suspend fun batch(many: List<ParsedEntry>, s: FinanceState, source: TxSource) {
        val rules = planning.rulesNow()
        val now = Clock.now()
        val drafts = many.mapIndexed { i, e ->
            val type = when (e.kind) { EntryKind.INCOME -> TxType.INCOME; else -> TxType.EXPENSE }
            val account = e.accountHint?.let { h -> s.activeAccounts.firstOrNull { it.name.equals(h, true) || it.cardTail == h } } ?: s.account(spendingAccount(s, type)?.takeIf { s.account(it)?.currency == e.currency })
                ?: s.activeAccounts.firstOrNull { it.currency == e.currency && !it.savings } ?: s.account(defaultAccount(s)) ?: throw LedgerException("Choose an account.")
            val amount = if (account.currency == e.currency) e.amount else Fx.convert(e.amount, Currencies.of(e.currency), Currencies.of(account.currency), fx.rate(e.currency, account.currency) ?: throw LedgerException("Add an exchange rate for this currency first."))
            val date = e.date ?: s.today
            val plain = EntryDraft(type = type, accountId = account.id, amount = amount, date = date, utcMillis = now - (s.today.epochDay - date.epochDay) * DAY + i, categoryId = categoryFor(e.categoryHint, type, s), payee = e.merchant.orEmpty(), source = source)
            // Rules that split an entry need the whole form.
            RulesEngine.apply(rules, plain, s.context.toBase(account.id, amount)).let { d -> if (d.type == type && d.splits.isEmpty()) d else plain }
        }
        val pages = state.value.pages
        stopWork(); started = true
        state.value = QuickAddUi(open = true, accountId = drafts[0].accountId, date = s.today, source = source, batch = drafts, pages = pages)
    }

    private suspend fun fill(e: ParsedEntry, s: FinanceState, source: TxSource, account: Long?, suggestionId: Long?, fresh: Boolean) {
        val old = state.value.takeIf { !fresh && it.open }
        val editing = old != null && old.editId != 0L
        val type = if (editing) old!!.type else when (e.kind) { EntryKind.INCOME -> TxType.INCOME; EntryKind.TRANSFER -> TxType.TRANSFER; EntryKind.EXPENSE -> TxType.EXPENSE }
        fun named(hint: String?) = hint?.let { h -> s.activeAccounts.firstOrNull { it.name.equals(h, true) || it.cardTail == h }?.id }
        val accountId = (if (editing) old!!.accountId else account ?: named(e.accountHint))
            ?: s.activeAccounts.firstOrNull { it.id == (old?.accountId ?: defaultAccount(s)) && it.currency == e.currency }?.id
            ?: s.activeAccounts.firstOrNull { it.currency == e.currency }?.id
            ?: old?.accountId ?: defaultAccount(s)
        val target = Currencies.of(currencyOf(s, accountId))
        // A dollar purchase on a dinar card is entered in dinars at today's known rate.
        val amount = if (target.code == e.currency) e.amount else fx.rate(e.currency, target.code)?.let { Fx.convert(e.amount, Currencies.of(e.currency), target, it) }
        val guess = categoryFor(e.categoryHint, type, s)
        val plain = EntryDraft(type = type, accountId = accountId ?: 0, amount = amount ?: 0, date = e.date ?: old?.date ?: s.today, utcMillis = Clock.now(), categoryId = guess, payee = e.merchant.orEmpty(), source = source)
        val draft = RulesEngine.apply(planning.rulesNow(), plain, accountId?.let { s.context.toBase(it, plain.amount) } ?: plain.amount)
        val unread = if (amount == null) "${AmountParser.toPlain(e.amount, Currencies.of(e.currency).decimals)} ${e.currency}" else ""
        if (amount == null) Messages.show("There is no exchange rate for %1 yet. The amount is in the note.", e.currency)
        // A rule that splits an entry and a bill shared with friends cannot both decide about the parts.
        val splits = if (e.splitWays > 1) emptyList() else draft.splits.map { SplitRow(categoryId = it.categoryId, amount = it.amount) }
        val base = old ?: QuickAddUi()
        if (fresh) stopWork()
        started = true
        state.value = base.copy(
            open = true, type = type, savings = false, goalId = null, accountId = accountId, date = draft.date, expression = amount?.let { AmountParser.toPlain(it, target.decimals) } ?: base.expression,
            categoryId = draft.categoryId ?: base.categoryId, payee = draft.payee.ifBlank { base.payee }, tagIds = (base.tagIds + draft.tagIds).distinct(), splits = splits,
            toAccountId = if (type == TxType.TRANSFER) named(e.toAccountHint)?.takeIf { it != accountId } ?: base.toAccountId ?: lastTarget(s, accountId) else null, toAmount = null,
            note = listOf(base.note, unread).filter { it.isNotBlank() }.joinToString("\n"), shareWays = if (type == TxType.EXPENSE) e.splitWays else 1, source = if (editing) base.source else source, suggestionId = suggestionId ?: base.suggestionId,
            more = base.more || splits.isNotEmpty() || e.splitWays > 1, parsed = if (editing) base.parsed else plain, listening = false, scanning = false, suggestions = emptyList(),
        )
    }

    /** Matches the parser's English hint against the user's own category names. */
    private fun categoryFor(hint: String?, type: TxType, s: FinanceState): Long? {
        if (hint == null || type == TxType.TRANSFER) return null
        val kind = if (type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        // "Parking" when it is there, else "Vehicle", else "Transport".
        return Starter.path(hint).firstNotNullOfOrNull { name -> s.activeCategories.firstOrNull { it.kind == kind && it.name.equals(name, true) } }?.id
    }

    fun key(k: String) = state.update { s -> s.copy(expression = pressed(s.expression, k)) }

    /** Tip and divide chips rewrite the calculator line, so the sum stays visible. */
    fun adjust(suffix: String) = state.update { s -> s.copy(expression = adjusted(s.expression, suffix)) }

    /** Quick Add with a sum that was already worked out somewhere else. */
    fun openAmount(type: TxType, line: String) = work { val s = store.current(); show(QuickAddUi(open = true, type = type, accountId = spendingAccount(s, type), date = s.today, expression = line)); suggest("") }

    fun payee(text: String) {
        state.update { it.copy(payee = text) }
        suggest(text)
    }

    private fun suggest(text: String) {
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch(Dispatchers.Default) {
            val found = runCatching { ledger.payeeSuggestions(text) }.getOrDefault(emptyList())
            state.update { it.copy(suggestions = found.filter { t -> !t.payee.equals(it.payee, true) }) }
        }
    }

    /** Autocomplete also brings back the category used last time, unless one was chosen already or it no longer fits. */
    fun choose(t: Transaction, s: FinanceState) = state.update { u ->
        val kind = if (u.type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        u.copy(payee = t.payee, guessed = false, categoryId = u.categoryId?.takeIf { !u.guessed } ?: t.categoryId?.takeIf { id -> s.activeCategories.any { it.id == id && it.kind == kind } } ?: u.categoryId, suggestions = emptyList())
    }

    fun listen(language: String) {
        voiceJob?.cancel()
        voiceJob = viewModelScope.launch {
            voice.listen(language).collect { e ->
                when (e) {
                    VoiceEvent.Listening -> state.update { it.copy(listening = true, heard = "") }
                    is VoiceEvent.Partial -> state.update { it.copy(heard = e.text) }
                    is VoiceEvent.Failed -> { state.update { it.copy(listening = false) }; Messages.show(e.key) }
                    is VoiceEvent.Done -> { state.update { it.copy(listening = false, heard = e.text) }; work { understand(e.text, TxSource.VOICE, fresh = false) } }
                }
            }
            state.update { it.copy(listening = false) }
        }
    }

    fun acceptVoice() = work { settings.update { it.copy(voiceNoticeSeen = true) } }
    fun stopListening() { voiceJob?.cancel(); state.update { it.copy(listening = false) } }
    val voiceAvailable: Boolean get() = voice.available

    /** Photos, screenshots or PDFs from other apps. The paper in them is found and straightened without asking; a tap on the pages opens them for changes. */
    fun share(uris: List<Uri>) {
        scanJob?.cancel()
        started = true
        scanJob = viewModelScope.launch { attempt { read { uris.take(ScanPage.MAX).flatMap { scanner.bring(it) }.take(ScanPage.MAX) } } }
    }

    /** What the scanner gave back: new pages, or the ones from before with other corners, filters or order. */
    fun scanned(pages: List<ScanPage>) {
        scanJob?.cancel()
        started = true
        val u = state.value
        val same = u.pages.map { it.file to it.quad.encode() } == pages.map { it.file to it.quad.encode() }
        // What was typed or corrected since the last reading is worth more than reading again.
        if (u.pages.isNotEmpty() && (same || u.expression.isNotEmpty() && u.expression != readAmount)) { state.update { it.copy(pages = pages) }; keepSoon(pages); return }
        if (u.pages.isNotEmpty() && u.splits == readSplits) state.update { it.copy(splits = emptyList()) }
        scanJob = viewModelScope.launch { attempt { read { pages } } }
    }

    private var readAmount = ""
    private var readSplits: List<SplitRow> = emptyList()

    /** The pages go into the vault while the form is looked over, so that Save is instant. */
    private fun keepSoon(pages: List<ScanPage>) { viewModelScope.launch { runCatching { scanner.keep(pages) } } }

    private suspend fun read(take: suspend () -> List<ScanPage>) {
        val s = store.current()
        state.update { it.copy(open = true, scanning = true, accountId = it.accountId ?: defaultAccount(s), askFor = QuickAddUi.AskFor.NOTHING) }
        try {
            // The other app may have taken its permission back.
            val pages = try { take() } catch (e: java.io.IOException) { throw LedgerException("That picture could not be opened.") } catch (e: SecurityException) { throw LedgerException("That picture could not be opened.") }
            if (pages.isEmpty()) throw LedgerException("That picture could not be opened.")
            state.update { it.copy(pages = pages) }
            // While editing, a photo is only attached. The figures are already right.
            if (state.value.editId != 0L) { state.update { it.copy(more = true) }; keepSoon(pages); return }
            val lines = try { scanner.lines(pages) } catch (e: java.io.IOException) { Diagnostics.error(ErrorKind.OCR, e); throw LedgerException("That picture could not be opened.") }
            keepSoon(pages)
            Diagnostics.event(TelemetryEvent.RECEIPT_READ)
            val currency = currencyOf(s, state.value.accountId)
            val alert = BankAlertParser.parse(lines.joinToString(" "), currency, s.today)
            val receipt = ReceiptParser.parse(lines, currency, s.today)
            state.update { it.copy(receipt = ReadReceipt(receipt, lines.joinToString("\n").take(20_000)), choosing = true) }
            if (alert != null && receipt.lines.size < 2) return fill(alert, s, TxSource.RECEIPT, null, null, fresh = false)
            val total = receipt.total
            if (total == null) {
                Messages.show("No total found. The photo is attached; type the amount yourself.")
                state.update { it.copy(payee = it.payee.ifBlank { receipt.merchant.orEmpty() }, date = receipt.date ?: it.date, source = TxSource.RECEIPT) }
                return
            }
            val byHint = receipt.lines.groupBy { it.categoryHint }.map { (hint, items) -> Triple(hint, items.sumOf { it.amount }, items.joinToString { it.name }.take(120)) }
            val main = byHint.filter { it.first != null }.maxByOrNull { it.second }?.first
            fill(ParsedEntry(EntryKind.EXPENSE, total, receipt.currency, receipt.merchant, main, receipt.date), s, TxSource.RECEIPT, null, null, fresh = false)
            // Line items are only used when they explain the total exactly or leave a positive rest, in the currency of the account.
            val rest = receipt.unallocated
            val u = state.value
            if (byHint.size > 1 && rest != null && rest >= 0 && currencyOf(s, u.accountId) == receipt.currency && u.splits.isEmpty() && u.type == TxType.EXPENSE) {
                val parts = byHint.map { SplitRow(categoryId = categoryFor(it.first, TxType.EXPENSE, s), amount = it.second, note = it.third) }.filter { it.amount > 0 }
                state.update { it.copy(splits = parts + if (rest > 0) listOf(SplitRow(categoryId = categoryFor(main, TxType.EXPENSE, s), amount = rest)) else emptyList(), more = true) }
            }
        } finally {
            state.update { it.copy(scanning = false) }
            readAmount = state.value.expression; readSplits = state.value.splits
        }
    }

    /** Put right once, read right from then on. What was read from this receipt changes as well. */
    fun correctWord(wrong: String, right: String) = work {
        val a = wrong.trim().take(60); val b = right.trim().take(60)
        if (a.isEmpty() || b.isEmpty() || a == b) return@work
        val s = store.current(); val u = state.value; val r = u.receipt ?: return@work
        planning.learnWord(a, b)
        val lines = r.text.lines().map { app.mizan.core.parsing.OcrWords.fix(it, mapOf(a to b)) }
        val again = ReceiptParser.parse(lines, currencyOf(s, u.accountId), s.today)
        state.update { it.copy(receipt = ReadReceipt(again, lines.joinToString("\n")), payee = app.mizan.core.parsing.OcrWords.fix(it.payee, mapOf(a to b)), splits = it.splits.map { x -> x.copy(note = app.mizan.core.parsing.OcrWords.fix(x.note, mapOf(a to b))) }) }
        Messages.show("Mizan will read this right from now on")
    }

    /** The second way: the form, with everything that was read already in it. */
    fun chooseMyself() = state.update { it.copy(choosing = false) }

    /** The third way: the picture, the words and a warranty are kept, and no balance changes. */
    fun keepOnly(merchant: String, date: CalendarDate, note: String, warranty: CalendarDate?, done: () -> Unit) = work({ reset(); done() }) {
        val u = state.value; val r = u.receipt ?: return@work
        val x = app.mizan.budget.data.ReceiptTextEntity(transactionId = null, merchant = merchant.trim(), date = date, amount = r.parsed.total, currency = r.parsed.currency, note = note.trim(), text = r.text, warrantyUntil = warranty, createdAt = Clock.now())
        val files = scanner.keep(u.pages)
        val id = planning.keepReceipt(x, files)
        scanner.forget(u.pages)
        Messages.show("Kept in your receipts. No balance has changed.", undo = { planning.dropKept(x.copy(id = id)) })
    }

    /** The bill goes to the friends: its lines wait there for whoever had them. */
    fun toOuting(name: String, me: String, open: (Long) -> Unit) = work {
        val u = state.value; val r = u.receipt ?: return@work
        val now = Clock.now()
        val empty = app.mizan.core.domain.Outing(name = name.ifBlank { r.parsed.merchant.orEmpty() }, date = r.parsed.date ?: u.date, currency = r.parsed.currency, people = listOf(app.mizan.core.domain.OutingPerson(me, uid = app.mizan.budget.data.Uid.new())), createdAt = now)
        val id = together.saveOuting(empty.with(r.parsed))
        planning.saveReceipts(scanner.keep(u.pages).mapIndexed { i, n -> Receipt(transactionId = null, fileName = n, createdAt = now, page = i, outingId = id) })
        planning.saveReceiptText(app.mizan.budget.data.ReceiptTextEntity(transactionId = null, merchant = empty.name, date = empty.date, amount = r.parsed.total, currency = r.parsed.currency, note = "", text = r.text, warrantyUntil = null, createdAt = now))
        scanner.forget(u.pages)
        reset()
        withContext(Dispatchers.Main) { open(id) }
    }

    fun notTwice() = state.update { it.copy(twice = null) }

    /** What was typed, in the currency [currency] of the account. Dollars from a wallet of dinars are worth what they cost today. */
    fun amount(ui: QuickAddUi, currency: String): Long? {
        val own = ui.currency?.takeIf { it != currency } ?: return Calculator.evaluate(ui.expression, Currencies.of(currency).decimals)?.takeIf { it > 0 }
        val said = said(ui, own) ?: return null
        return ui.worth[currency]?.let { Fx.convert(said, Currencies.of(own), Currencies.of(currency), it) }?.takeIf { it > 0 }
    }
    fun said(ui: QuickAddUi, currency: String): Long? = Calculator.evaluate(ui.expression, Currencies.of(currency).decimals)?.takeIf { it > 0 }

    /** The amount is typed in [code] from now on. Nothing else of the app changes. */
    fun typeIn(code: String) = work {
        val s = store.current()
        if (code == currencyOf(s, state.value.accountId)) { state.update { it.copy(currency = null, worth = emptyMap()) }; return@work }
        val worth = (s.activeAccounts.map { it.currency } + s.settings.baseCurrency).distinct().mapNotNull { c -> (if (c == code) Fx.SCALE else fx.rate(code, c))?.let { c to it } }.toMap()
        if (currencyOf(s, state.value.accountId) !in worth) throw LedgerException("Add an exchange rate for this currency first.")
        state.update { it.copy(currency = code, worth = worth, rate = "") }
    }

    fun remaining(ui: QuickAddUi, currency: String): Long = LedgerMath.remainingToAllocate(amount(ui, currency) ?: 0, ui.splits.map { it.amount })

    /** What this expense does to the bucket it comes out of, in the main currency. */
    fun deduction(ui: QuickAddUi, s: FinanceState): Deduction? {
        if (ui.type != TxType.EXPENSE || ui.excludeFromStats || ui.splits.isNotEmpty() || ui.date !in s.context.period) return null
        val account = ui.accountId ?: return null
        val amount = amount(ui, currencyOf(s, account)) ?: return null
        val mine = if (ui.shareWays > 1) MoneyMath.splitEvenly(amount, ui.shareWays)[0] else amount
        val bucket = s.bucketOf(ui.categoryId) ?: return null
        // While editing, the old amount is still in the bucket's spending.
        val old = s.transactions.firstOrNull { it.id == ui.editId && ui.editId != 0L && it.date in s.context.period && s.bucketOf(it.categoryId)?.categoryId == bucket.categoryId }?.let { -it.baseAmount } ?: 0
        return BucketMath.deduct(bucket.copy(spent = bucket.spent - old), s.context.toBase(account, mine))
    }

    /** True when the wait-before-you-buy limit applies, so the form asks first. */
    fun isImpulse(ui: QuickAddUi, s: FinanceState): Boolean {
        val limit = s.settings.coolingThreshold
        val account = ui.accountId ?: return false
        if (limit <= 0 || ui.type != TxType.EXPENSE || ui.editId != 0L || ui.date != s.today || ui.source == TxSource.ALERT || ui.source == TxSource.RECEIPT) return false
        return amount(ui, currencyOf(s, account))?.let { s.context.toBase(account, it) >= limit } == true
    }

    /** Puts the purchase on the cooling-off list instead of into the ledger. */
    fun wait(done: () -> Unit) = work({ reset(); done() }) {
        val u = state.value
        val s = store.current()
        val account = u.accountId ?: throw LedgerException("Choose an account.")
        val amount = s.context.toBase(account, amount(u, currencyOf(s, account)) ?: throw LedgerException("Enter an amount above zero."))
        val now = Clock.now()
        planning.savePlanned(PlannedPurchase(name = u.payee.ifBlank { s.category(u.categoryId)?.name ?: u.note.take(60).ifBlank { "?" } }, amount = amount, createdAt = now, decideAt = now + s.settings.coolingHours * 3_600_000L))
        Messages.show("Added to the wait-first list. Mizan will ask you again after the waiting time.")
    }

    fun save(andNew: Boolean = false, sure: Boolean = false, onDone: () -> Unit = {}) {
        // Set at once, so a second tap in the same frame finds the door closed.
        if (!saving.compareAndSet(false, true)) return
        state.update { it.copy(saving = true) }
        viewModelScope.launch {
            if (!sure) recently()?.let { x -> saving.set(false); state.update { it.copy(saving = false, twice = x) }; return@launch }
            // Leaving the app must not cut a save in half.
            val worth = runCatching { !andNew && worthDividing(state.value, store.current()) }.getOrDefault(false)
            val came = if (worth) runCatching { val s = store.current(); val u = state.value; s.context.toBase(u.accountId!!, amount(u, currencyOf(s, u.accountId))!!) }.getOrDefault(0L) else 0L
            val ok = withContext(NonCancellable) { attempt { store(state.value) } }
            saving.set(false)
            state.update { it.copy(saving = false) }
            if (!ok) return@launch
            if (worth) { arrived = came; offer.value = true }
            val u = state.value
            if (andNew) show(QuickAddUi(open = true, type = u.type, savings = u.savings, goalId = u.goalId, accountId = u.accountId, toAccountId = u.toAccountId, date = u.date, savedCount = u.savedCount + 1)) else { reset(); onDone() }
        }
    }

    private suspend fun recently(): Transaction? = runCatching {
        val s = store.current(); val u = state.value
        if (!s.settings.duplicateGuard || u.editId != 0L || u.savings || u.type == TxType.TRANSFER) null
        else app.mizan.core.domain.Duplicates.recent(s.transactions, u.type, amount(u, currencyOf(s, u.accountId)) ?: 0, u.payee, u.accountId ?: 0, u.categoryId, Clock.now())
    }.getOrNull()

    private suspend fun roundUp(id: Long, s: FinanceState) { if (s.settings.roundUp > 0 && s.settings.roundUpGoal > 0) planning.roundUp(id, s.settings.roundUpGoal, s.settings.roundUp) }

    /** What was really paid stays readable: "20.00 USD". */
    private fun noted(u: QuickAddUi, account: String): String {
        val own = u.currency?.takeIf { it != account } ?: return u.note
        val said = said(u, own) ?: return u.note
        return listOf(u.note.trim(), AmountParser.toPlain(said, Currencies.of(own).decimals) + " " + own).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private suspend fun store(u: QuickAddUi) {
        val s = store.current()
        val account = s.account(u.accountId) ?: throw LedgerException("Choose an account.")
        val amount = amount(u, account.currency) ?: throw LedgerException("Enter an amount above zero.")
        if (u.savings) return putAside(u, s, account.id, amount)
        val rate = u.rate.trim().takeIf { it.isNotEmpty() && rateCurrency(u, s) != null }?.let { AmountParser.parse(it, 9)?.takeIf { r -> r > 0 } ?: throw LedgerException("Enter the exchange rate as a number above zero.") }
        val people = u.sharePeople.split(',', '،').map { it.trim() }.filter { it.isNotEmpty() }
        val shares = if (u.shareWays > 1 && u.type == TxType.EXPENSE && u.splits.isEmpty()) MoneyMath.splitEvenly(amount, u.shareWays) else emptyList()
        val splits = if (shares.isNotEmpty()) {
            listOf(TxSplit(categoryId = u.categoryId, amount = shares[0]), TxSplit(categoryId = null, amount = amount - shares[0], excluded = true))
        } else u.splits.map { TxSplit(categoryId = it.categoryId, amount = it.amount, note = it.note, tagId = it.tagId, excluded = it.excluded) }
        val old = if (u.editId != 0L) ledger.transaction(u.editId) else null
        val now = Clock.now()
        val draft = EntryDraft(
            id = u.editId, type = u.type, accountId = account.id, toAccountId = u.toAccountId, toAmount = u.toAmount, amount = amount, date = u.date,
            // Keeps the time of day and moves the instant with the chosen date.
            utcMillis = old?.let { it.utcMillis + (u.date.epochDay - it.date.epochDay) * DAY } ?: (now - (s.today.epochDay - u.date.epochDay) * DAY),
            categoryId = u.categoryId, payee = u.payee, note = noted(u, account.currency), status = if (u.pending) TxStatus.PENDING else TxStatus.CLEARED, splits = splits, tagIds = u.tagIds,
            scope = if (u.business) TxScope.BUSINESS else TxScope.PERSONAL, taxDeductible = u.taxDeductible, excludeFromStats = u.excludeFromStats, fxRateNanos = rate, source = u.source,
        )
        val ious = shares.drop(1).mapIndexed { i, share -> Iou(person = people.getOrNull(i) ?: "?", amount = share, currency = account.currency, date = u.date, note = u.payee) }
        val rule = u.parsed?.let { RulesEngine.learn(planning.rulesNow(), it, draft) }
        val photos = if (u.pages.isEmpty()) emptyList() else try { scanner.keep(u.pages) } catch (e: java.io.IOException) { throw LedgerException("The photo is no longer there. Remove it or scan the receipt again.") }
        val id = ledger.saveEntry(draft, EntryExtras(if (u.rebuildShares) ious else null, photos.mapIndexed { i, n -> Receipt(transactionId = null, fileName = n, createdAt = now, page = i) }, u.suggestionId, rule, cover(u, s)))
        if (u.editId == 0L && u.type == TxType.EXPENSE) roundUp(id, s)
        scanner.forget(u.pages)
        // The words of the receipt stay with the entry, so that a search for one of them finds it years later.
        if (u.receipt != null && u.pages.isNotEmpty() && u.editId == 0L) planning.saveReceiptText(app.mizan.budget.data.ReceiptTextEntity(transactionId = id, merchant = u.payee.ifBlank { u.receipt.parsed.merchant.orEmpty() }, date = u.date, amount = amount, currency = account.currency, note = "", text = u.receipt.text, warrantyUntil = null, createdAt = now))
        val shared = shareWithFamily(u, s, id, account.currency, shares.firstOrNull() ?: amount)
        Diagnostics.event(TelemetryEvent.ENTRY_SAVED)
        if (u.editId == 0L) Messages.show("Saved", undo = { ledger.trashTransactions(setOf(id)); shared?.let { (f, x) -> family.record(FamilyOp.ENTRY_DELETE, x, emptyMap(), f) } }) else Messages.show("Changes saved")
    }

    private suspend fun putAside(u: QuickAddUi, s: FinanceState, from: Long, amount: Long) {
        val inBase = s.context.toBase(from, amount).takeIf { it > 0 } ?: throw LedgerException("Add an exchange rate for this currency first.")
        val draft = EntryDraft(type = TxType.TRANSFER, accountId = from, toAccountId = u.toAccountId, toAmount = u.toAmount, amount = amount, date = u.date, utcMillis = Clock.now() - (s.today.epochDay - u.date.epochDay) * DAY, note = u.note, source = u.source)
        val saved = planning.putInSavings(draft, u.goalId, inBase, u.savingsName)
        lastPlace = (u.toAccountId ?: saved.newAccountId) to u.goalId
        Messages.show("Put in savings", undo = { planning.undoSavings(saved) })
    }

    private fun cover(u: QuickAddUi, s: FinanceState): List<Allocation> {
        val short = deduction(u, s)?.takeIf { it.shortfall > 0 } ?: return emptyList()
        val from = u.coverFrom?.let { s.buckets[it] } ?: return emptyList()
        val amount = minOf(short.shortfall, from.remaining)
        return if (amount <= 0) emptyList() else BucketMath.move(from, s.buckets.getValue(short.categoryId), amount, s.context.period.start).toList()
    }

    /** Copies amount, day and category into the family space, and the payee only when asked. Nothing else leaves the ledger. */
    private suspend fun shareWithFamily(u: QuickAddUi, s: FinanceState, id: Long, currency: String, mine: Long): Pair<String, String>? {
        val there = if (u.editId != 0L) family.sharedIn(id) else emptyMap()
        val chosen = if (!u.familyShare || (u.type != TxType.EXPENSE && u.type != TxType.INCOME)) null else family.families.first().let { l -> l.firstOrNull { it.id == u.familyId } ?: l.firstOrNull { it.open } }
        // Moved to another family, or not shared any more: it leaves the ones where it was.
        for ((f, target) in there) if (f != chosen?.id) family.record(FamilyOp.ENTRY_DELETE, target, emptyMap(), f)
        val target = family.sharedIdOf(id, chosen?.id ?: return null) ?: return null
        val to = Currencies.of(chosen.currency)
        val amount = if (to.code == currency) mine else Fx.convert(mine, Currencies.of(currency), to, fx.rate(currency, to.code, u.date) ?: throw LedgerException("Add an exchange rate for this currency first."))
        val category = s.category(u.categoryId)
        val top = category?.parentId?.let(s::category) ?: category
        val kind = if (u.type == TxType.INCOME) FamilyKind.INCOME else FamilyKind.EXPENSE
        family.record(FamilyOp.ENTRY, target, FamilyPrivacy.share(amount, kind, u.date, top?.name.orEmpty(), if (category != top) category?.name.orEmpty() else "", u.payee.takeIf { u.familyPayee }, family.me(chosen.id), u.familyOwnMoney), chosen.id)
        return chosen.id to target
    }

    private val saving = AtomicBoolean(false)

    fun newTag(name: String) = work {
        if (name.isBlank()) return@work
        val id = ledger.saveTag(Tag(name = name.trim()))
        state.update { it.copy(tagIds = (it.tagIds + id).distinct()) }
    }

    /** Keeps what is in the form as a shortcut, with its note. */
    fun saveAsShortcut(name: String) = work {
        val u = state.value
        val s = store.current()
        planning.saveShortcut(QuickShortcut(
            name = name, type = u.type, amount = amount(u, currencyOf(s, u.accountId)), accountId = u.accountId, categoryId = u.categoryId, payee = u.payee, note = u.note,
            toAccountId = u.toAccountId.takeIf { u.savings }, goalId = u.goalId.takeIf { u.savings },
        ))
        Messages.show("Shortcut saved")
    }

    companion object {
        private const val MILLION = 1_000_000L
        private const val DAY = 86_400_000L
        private const val SALARY = "Salary"
        private const val MAX_TEXT = 4_000
        fun categoriesFor(all: List<Category>, type: TxType): List<Category> {
            val kind = if (type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
            val top = all.filter { it.kind == kind && it.parentId == null }.sortedByDescending { it.pinned }
            val children = all.groupBy { it.parentId }
            return top.flatMap { p -> listOf(p) + children[p.id].orEmpty() }
        }

        /** Every category followed by its subcategories, spending first. */
        fun grouped(all: List<Category>): List<Category> = all.groupBy { it.parentId }.let { children -> all.filter { it.parentId == null }.sortedBy { it.kind }.flatMap { p -> listOf(p) + children[p.id].orEmpty() } }

        /** The categories of [all] by how often they were chosen themselves. Before the first entries it is the order of the list, main ones first. */
        fun often(s: FinanceState, all: List<Category>): List<Category> {
            val used = usage(s)
            val inside = all.groupBy { it.parentId }
            fun own(c: Category) = (used[c.id] ?: 0) - inside[c.id].orEmpty().sumOf { used[it.id] ?: 0 }
            return all.sortedWith(compareByDescending<Category> { it.pinned }.thenByDescending(::own).thenBy { it.parentId != null })
        }

        /** How often each category was used lately. The ones used most stand first, so a long list stays quick. */
        fun usage(s: FinanceState): Map<Long, Int> {
            val since = s.today.plusDays(-90)
            val out = HashMap<Long, Int>()
            val parents = s.categories.associate { it.id to it.parentId }
            for (t in s.transactions) {
                if (t.date < since) break
                for (id in if (t.splits.isEmpty()) listOf(t.categoryId) else t.splits.map { it.categoryId }) if (id != null) { out[id] = (out[id] ?: 0) + 1; parents[id]?.let { p -> out[p] = (out[p] ?: 0) + 1 } }
            }
            return out
        }
    }
}
