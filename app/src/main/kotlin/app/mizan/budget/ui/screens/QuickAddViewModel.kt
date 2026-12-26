package app.mizan.budget.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import app.mizan.budget.ai.ReceiptScanner
import app.mizan.budget.ai.VoiceEvent
import app.mizan.budget.ai.VoiceInput
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SuggestionEntity
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.Strings
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.EntryTemplate
import app.mizan.core.domain.Iou
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RulesEngine
import app.mizan.core.domain.Tag
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxSplit
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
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
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class SplitRow(val key: String = UUID.randomUUID().toString(), val categoryId: Long? = null, val amount: Long = 0, val note: String = "", val excluded: Boolean = false)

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
    /** Number of people the bill is shared between, including me. */
    val shareWays: Int = 1,
    val sharePeople: String = "",
    val source: TxSource = TxSource.MANUAL,
    val receipt: Bitmap? = null,
    val suggestions: List<Transaction> = emptyList(),
    val listening: Boolean = false,
    val heard: String = "",
    val scanning: Boolean = false,
    val askFor: AskFor = AskFor.NOTHING,
    val more: Boolean = false,
    val saving: Boolean = false,
    /** The entry as the parser understood it; a correction becomes a rule. */
    val parsed: EntryDraft? = null,
    val suggestionId: Long? = null,
    val savedCount: Int = 0,
) {
    enum class AskFor { NOTHING, VOICE, PHOTO }
}

class QuickAddViewModel(
    private val ledger: RoomLedgerRepository,
    private val planning: RoomPlanningRepository,
    private val store: FinanceStore,
    private val vault: ReceiptVault,
    private val scanner: ReceiptScanner,
    private val voice: VoiceInput,
    private val fx: FxRepository,
    private val context: Context,
) : MizanViewModel() {
    private val state = MutableStateFlow(QuickAddUi())
    val ui: StateFlow<QuickAddUi> = state.asStateFlow()
    private var suggestJob: Job? = null
    private var voiceJob: Job? = null

    fun set(change: (QuickAddUi) -> QuickAddUi) = state.update(change)
    fun close() { voiceJob?.cancel(); state.value = QuickAddUi() }

    private fun currencyOf(s: FinanceState, accountId: Long?) = s.account(accountId)?.currency ?: s.settings.baseCurrency

    private fun defaultAccount(s: FinanceState): Long? {
        val active = s.activeAccounts
        val recent = s.transactions.firstOrNull { t -> t.type == TxType.EXPENSE && active.any { it.id == t.accountId } }?.accountId
        return recent ?: active.firstOrNull { it.pinned }?.id ?: active.firstOrNull()?.id
    }

    fun openNew(type: TxType = TxType.EXPENSE, accountId: Long? = null, categoryId: Long? = null, ask: QuickAddUi.AskFor = QuickAddUi.AskFor.NOTHING) = work {
        val s = store.current()
        state.value = QuickAddUi(open = true, type = type, accountId = accountId ?: defaultAccount(s), categoryId = categoryId, date = s.today, askFor = ask)
        suggest("")
    }

    /** `mizan://add?amount=&type=&payee=&note=&account=&category=&template=&start=` from the tile, widget, Tasker or an NFC tag. */
    fun openFrom(uri: Uri) = work {
        val s = store.current()
        uri.getQueryParameter("template")?.toLongOrNull()?.let { id ->
            planning.templates().first().firstOrNull { it.id == id }?.let { return@work useTemplate(it, s) }
        }
        val account = uri.getQueryParameter("account")?.let { n -> s.activeAccounts.firstOrNull { it.name.equals(n, true) } }?.id ?: defaultAccount(s)
        val type = when (uri.getQueryParameter("type")?.lowercase()) { "income" -> TxType.INCOME; "transfer" -> TxType.TRANSFER; else -> TxType.EXPENSE }
        val decimals = Currencies.of(currencyOf(s, account)).decimals
        state.value = QuickAddUi(
            open = true, type = type, accountId = account, date = s.today,
            expression = uri.getQueryParameter("amount")?.let { AmountParser.parse(it, decimals) }?.takeIf { it > 0 }?.let { AmountParser.toPlain(it, decimals) }.orEmpty(),
            payee = uri.getQueryParameter("payee").orEmpty().take(120), note = uri.getQueryParameter("note").orEmpty().take(500),
            categoryId = uri.getQueryParameter("category")?.let { n -> s.activeCategories.firstOrNull { it.name.equals(n, true) } }?.id,
            askFor = when (uri.getQueryParameter("start")) { "voice" -> QuickAddUi.AskFor.VOICE; "scan" -> QuickAddUi.AskFor.PHOTO; else -> QuickAddUi.AskFor.NOTHING },
        )
        suggest("")
    }

    fun openTemplate(t: EntryTemplate) = work { useTemplate(t, store.current()) }

    private fun useTemplate(t: EntryTemplate, s: FinanceState) {
        val account = t.accountId?.takeIf { id -> s.activeAccounts.any { it.id == id } } ?: defaultAccount(s)
        state.value = QuickAddUi(
            open = true, type = t.type, accountId = account, categoryId = t.categoryId, payee = t.payee.ifBlank { t.name }, date = s.today,
            expression = t.amount?.let { AmountParser.toPlain(it, Currencies.of(currencyOf(s, account)).decimals) }.orEmpty(), source = TxSource.TEMPLATE,
        )
    }

    /** [asNew] is "Log again": the same entry, dated today. */
    fun openExisting(id: Long, asNew: Boolean) = work {
        val s = store.current()
        val t = ledger.transaction(id) ?: throw LedgerException("This entry no longer exists.")
        if (t.type == TxType.ADJUSTMENT) throw LedgerException("Balance adjustments cannot be edited. Delete it and reconcile again.")
        val legs = if (t.transferGroup != null) s.transactions.filter { it.transferGroup == t.transferGroup } else emptyList()
        val from = legs.firstOrNull { it.amount < 0 } ?: t
        val to = legs.firstOrNull { it.amount > 0 && it.id != from.id }
        state.value = QuickAddUi(
            open = true, editId = if (asNew) 0 else from.id, type = t.type, accountId = from.accountId, toAccountId = to?.accountId,
            toAmount = to?.amount?.takeIf { to.currency != from.currency },
            expression = AmountParser.toPlain(MoneyMath.abs(from.amount), Currencies.of(from.currency).decimals), categoryId = t.categoryId, payee = t.payee, note = t.note,
            date = if (asNew) s.today else t.date, pending = !asNew && t.status == TxStatus.PENDING,
            splits = t.splits.map { SplitRow(categoryId = it.categoryId, amount = it.amount, note = it.note, excluded = it.excluded) },
            tagIds = t.tagIds, business = t.scope == TxScope.BUSINESS, taxDeductible = t.taxDeductible, excludeFromStats = t.excludeFromStats && t.type != TxType.TRANSFER,
            rate = if (!asNew && t.currency != t.baseCurrency) Fx.formatRate(t.fxRateNanos) else "",
            more = t.splits.isNotEmpty(),
        )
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
            s, TxSource.ALERT, account?.id, x.id,
        )
    }

    /** Shared text is a bank message or a sentence; whichever parser understands it wins. */
    fun openText(text: String, source: TxSource = TxSource.MANUAL) = work { understand(text, source, keepOpen = true) }

    private suspend fun understand(text: String, source: TxSource, keepOpen: Boolean) {
        val s = store.current()
        val currency = currencyOf(s, state.value.accountId ?: defaultAccount(s))
        val entry = BankAlertParser.parse(text, currency, s.today) ?: QuickAddParser.parse(text, currency, s.today, s.activeAccounts.map { it.name })
        if (entry == null) {
            Messages.show("No amount found in that text.")
            if (keepOpen) state.value = QuickAddUi(open = true, accountId = defaultAccount(s), note = text.take(500), date = s.today)
            return
        }
        fill(entry, s, source, null, null)
    }

    private suspend fun fill(e: ParsedEntry, s: FinanceState, source: TxSource, account: Long?, suggestionId: Long?) {
        val type = when (e.kind) { EntryKind.INCOME -> TxType.INCOME; EntryKind.TRANSFER -> TxType.TRANSFER; EntryKind.EXPENSE -> TxType.EXPENSE }
        val accountId = account
            ?: s.activeAccounts.firstOrNull { a -> e.accountHint != null && (a.name.equals(e.accountHint, true) || a.cardTail == e.accountHint) }?.id
            ?: s.activeAccounts.firstOrNull { it.id == defaultAccount(s) && it.currency == e.currency }?.id
            ?: s.activeAccounts.firstOrNull { it.currency == e.currency }?.id
            ?: defaultAccount(s)
        val target = Currencies.of(currencyOf(s, accountId))
        // A dollar purchase on a dinar card is entered in dinars at today's known rate.
        val amount = if (target.code == e.currency) e.amount else fx.rate(e.currency, target.code)?.let { Fx.convert(e.amount, Currencies.of(e.currency), target, it) }
        val draft = RulesEngine.apply(
            planning.rulesNow(),
            EntryDraft(
                type = type, accountId = accountId ?: 0, amount = amount ?: 0, date = e.date ?: s.today, utcMillis = Clock.now(),
                categoryId = categoryFor(e.categoryHint, type, s), payee = e.merchant.orEmpty(), source = source,
            ),
        )
        state.value = QuickAddUi(
            open = true, type = type, accountId = accountId, date = draft.date, expression = amount?.let { AmountParser.toPlain(it, target.decimals) }.orEmpty(),
            categoryId = draft.categoryId, payee = draft.payee, tagIds = draft.tagIds, splits = draft.splits.map { SplitRow(categoryId = it.categoryId, amount = it.amount) },
            note = if (amount == null) "${AmountParser.toPlain(e.amount, Currencies.of(e.currency).decimals)} ${e.currency}" else "",
            shareWays = e.splitWays, source = source, suggestionId = suggestionId, more = draft.splits.isNotEmpty() || e.splitWays > 1,
            parsed = draft.copy(payee = e.merchant.orEmpty(), categoryId = categoryFor(e.categoryHint, type, s)),
        )
    }

    /** Matches the parser's English hint against the user's own, possibly translated, category names. */
    private suspend fun categoryFor(hint: String?, type: TxType, s: FinanceState): Long? {
        if (hint == null || type == TxType.TRANSFER) return null
        val kind = if (type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        val names = listOf(hint) + listOf("ar", "ckb").map { translated(it).get(hint) }
        return s.activeCategories.firstOrNull { c -> c.kind == kind && names.any { it.equals(c.name, true) } }?.id
    }

    private val tables = HashMap<String, Strings>()
    private suspend fun translated(language: String): Strings = tables[language] ?: withContext(Dispatchers.IO) {
        Strings.load(context, language)
    }.also { tables[language] = it }

    fun key(k: String) = state.update { s ->
        val e = s.expression
        s.copy(
            expression = when (k) {
                "C" -> ""
                "⌫" -> e.dropLast(1)
                "+", "-", "×", "÷" -> if (e.isEmpty()) e else if (e.last() in "+-×÷") e.dropLast(1) + k else e + k
                "." -> if (e.takeLastWhile { it.isDigit() || it == '.' }.contains('.')) e else if (e.isEmpty() || !e.last().isDigit()) e + "0." else "$e."
                else -> if (e.length >= 40) e else e + k
            },
        )
    }

    /** Tip and divide chips rewrite the calculator line, so the sum stays visible. */
    fun adjust(suffix: String) = state.update { s -> if (s.expression.isEmpty() || !s.expression.last().let { it.isDigit() || it == '%' || it == ')' }) s else s.copy(expression = if (suffix.startsWith("÷") && s.expression.any { it in "+-" }) "(${s.expression})$suffix" else s.expression + suffix) }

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

    /** Autocomplete also brings back the category used last time. */
    fun choose(t: Transaction) = state.update { it.copy(payee = t.payee, categoryId = t.categoryId ?: it.categoryId, type = if (it.type == TxType.TRANSFER) it.type else t.type, suggestions = emptyList()) }

    fun listen(language: String) {
        voiceJob?.cancel()
        voiceJob = viewModelScope.launch {
            voice.listen(language).collect { e ->
                when (e) {
                    VoiceEvent.Listening -> state.update { it.copy(listening = true, heard = "") }
                    is VoiceEvent.Partial -> state.update { it.copy(heard = e.text) }
                    is VoiceEvent.Failed -> { state.update { it.copy(listening = false) }; Messages.show(e.key) }
                    is VoiceEvent.Done -> { state.update { it.copy(listening = false, heard = e.text) }; work { understand(e.text, TxSource.VOICE, keepOpen = false) } }
                }
            }
            state.update { it.copy(listening = false) }
        }
    }

    fun stopListening() { voiceJob?.cancel(); state.update { it.copy(listening = false) } }
    val voiceAvailable: Boolean get() = voice.available

    /** A photo, a screenshot or a PDF. Bank screenshots go through the alert parser first. */
    fun scan(uri: Uri) = work {
        val s = store.current()
        state.update { it.copy(open = true, scanning = true, accountId = it.accountId ?: defaultAccount(s), askFor = QuickAddUi.AskFor.NOTHING) }
        try {
            val bitmap = withContext(Dispatchers.IO) { vault.load(uri) }
            val lines = scanner.lines(bitmap)
            val currency = currencyOf(s, state.value.accountId)
            val alert = BankAlertParser.parse(lines.joinToString(" "), currency, s.today)
            val receipt = ReceiptParser.parse(lines, currency, s.today)
            val rest = receipt.unallocated
            if (alert != null && receipt.lines.size < 2) {
                fill(alert, s, TxSource.RECEIPT, null, null)
                state.update { it.copy(receipt = bitmap) }
            } else {
                val total = receipt.total
                if (total == null) Messages.show("No total found. The photo is attached; type the amount yourself.")
                val byCategory = receipt.lines.groupBy { it.categoryHint }.map { (hint, items) -> Triple(categoryFor(hint, TxType.EXPENSE, s), items.sumOf { it.amount }, items.joinToString { it.name }.take(120)) }
                // Line items are only used when they explain the total exactly or leave a positive rest.
                val usable = total != null && rest != null && rest >= 0 && byCategory.size > 1
                val splits = if (!usable) emptyList() else byCategory.map { SplitRow(categoryId = it.first, amount = it.second, note = it.third) } + if (rest!! > 0) listOf(SplitRow(categoryId = byCategory.maxBy { it.second }.first, amount = rest)) else emptyList()
                state.update {
                    it.copy(
                        expression = total?.let { v -> AmountParser.toPlain(v, Currencies.of(currency).decimals) }.orEmpty(), payee = receipt.merchant.orEmpty(), date = receipt.date ?: s.today,
                        categoryId = byCategory.maxByOrNull { c -> c.second }?.first, splits = splits, more = splits.isNotEmpty(), receipt = bitmap, source = TxSource.RECEIPT, type = TxType.EXPENSE,
                    )
                }
            }
        } finally {
            state.update { it.copy(scanning = false) }
        }
    }

    fun amount(ui: QuickAddUi, currency: String): Long? = Calculator.evaluate(ui.expression, Currencies.of(currency).decimals)?.takeIf { it > 0 }

    fun remaining(ui: QuickAddUi, currency: String): Long = LedgerMath.remainingToAllocate(amount(ui, currency) ?: 0, ui.splits.map { it.amount })

    fun save(andNew: Boolean = false, onDone: () -> Unit = {}) {
        if (state.value.saving) return
        state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val ok = attempt { store(state.value) }
            state.update { it.copy(saving = false) }
            if (!ok) return@launch
            val account = state.value.accountId
            val type = state.value.type
            if (andNew) state.update { QuickAddUi(open = true, type = type, accountId = account, savedCount = it.savedCount + 1) } else { close(); onDone() }
        }
    }

    private suspend fun store(u: QuickAddUi) {
        val s = store.current()
        val account = s.account(u.accountId) ?: throw LedgerException("Choose an account.")
        val amount = amount(u, account.currency) ?: throw LedgerException("Enter an amount above zero.")
        val rate = u.rate.trim().takeIf { it.isNotEmpty() }?.let { Fx.parseRate(Numerals.clean(it)) ?: throw LedgerException("That exchange rate is not a number.") }
        val people = u.sharePeople.split(',', '،').map { it.trim() }.filter { it.isNotEmpty() }
        val shares = if (u.shareWays > 1 && u.type == TxType.EXPENSE && u.splits.isEmpty()) MoneyMath.splitEvenly(amount, u.shareWays) else emptyList()
        val splits = if (shares.isNotEmpty()) {
            listOf(TxSplit(categoryId = u.categoryId, amount = shares[0]), TxSplit(categoryId = null, amount = amount - shares[0], excluded = true))
        } else u.splits.map { TxSplit(categoryId = it.categoryId, amount = it.amount, note = it.note, excluded = it.excluded) }
        val old = if (u.editId != 0L) ledger.transaction(u.editId) else null
        val now = Clock.now()
        val draft = EntryDraft(
            id = u.editId, type = u.type, accountId = account.id, toAccountId = u.toAccountId, toAmount = u.toAmount, amount = amount, date = u.date,
            // Keeps the time of day and moves the instant with the chosen date.
            utcMillis = old?.let { it.utcMillis + (u.date.epochDay - it.date.epochDay) * DAY } ?: (now - (s.today.epochDay - u.date.epochDay) * DAY),
            categoryId = u.categoryId, payee = u.payee, note = u.note, status = if (u.pending) TxStatus.PENDING else TxStatus.CLEARED, splits = splits, tagIds = u.tagIds,
            scope = if (u.business) TxScope.BUSINESS else TxScope.PERSONAL, taxDeductible = u.taxDeductible, excludeFromStats = u.excludeFromStats, fxRateNanos = rate, source = u.source,
        )
        val id = ledger.save(draft)
        shares.drop(1).forEachIndexed { i, share ->
            planning.saveIou(Iou(person = people.getOrNull(i) ?: "?", amount = share, currency = account.currency, date = u.date, note = u.payee, transactionId = id))
        }
        u.receipt?.let { planning.saveReceipt(Receipt(transactionId = id, fileName = vault.store(it), createdAt = now)) }
        u.suggestionId?.let { planning.removeSuggestion(it) }
        u.parsed?.let { parsed -> RulesEngine.learn(planning.rulesNow(), parsed, draft)?.let { planning.saveRule(it) } }
        if (u.editId == 0L) Messages.show("Saved", undo = { ledger.trashTransactions(setOf(id)) }) else Messages.show("Changes saved")
    }

    fun newTag(name: String) = work {
        if (name.isBlank()) return@work
        val id = ledger.saveTag(Tag(name = name.trim()))
        state.update { it.copy(tagIds = (it.tagIds + id).distinct()) }
    }

    fun saveAsTemplate(name: String) = work {
        val u = state.value
        val s = store.current()
        planning.saveTemplate(EntryTemplate(name = name, type = u.type, amount = amount(u, currencyOf(s, u.accountId)), accountId = u.accountId, categoryId = u.categoryId, payee = u.payee))
        Messages.show("Template saved")
    }

    companion object {
        private const val DAY = 86_400_000L
        fun categoriesFor(all: List<Category>, type: TxType): List<Category> {
            val kind = if (type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
            val top = all.filter { it.kind == kind && it.parentId == null }.sortedByDescending { it.pinned }
            return top.flatMap { p -> listOf(p) + all.filter { it.parentId == p.id } }
        }
    }
}
