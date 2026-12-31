package app.mizan.budget.data

import app.mizan.core.domain.AppState
import app.mizan.core.domain.BottomTabs
import app.mizan.core.domain.CardIdea
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Installment
import app.mizan.core.domain.Iou
import app.mizan.core.domain.PlannedPurchase
import app.mizan.core.domain.Rule
import app.mizan.core.domain.RulesEngine
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.SplitCost
import app.mizan.core.domain.SplitGroup
import app.mizan.core.domain.Starter
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxSplit
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.RolloverMode
import app.mizan.core.parsing.EntryKind
import app.mizan.core.parsing.QuickAddParser
import app.mizan.core.theme.Themes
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
    private val family: FamilySyncRepository, private val settings: SettingsStore, private val fx: FxRepository, private val together: RoomTogetherRepository, private val wealth: RoomWealthRepository, private val looks: LooksRepository, private val loans: DebtRepository,
) {
    private val undos = ConcurrentHashMap<String, List<suspend () -> Unit>>()

    /** What the assistant may read besides the figures. */
    suspend fun records(s: FinanceState, app: AppState? = null): Records {
        val x = s.settings
        return Records(
            s.allShortcuts, shopping.lists().first(), shopping.items().first(),
            mapOf(AppSetting.THEME to x.theme.name, AppSetting.HIDE_BALANCES to "${x.hideBalances}", AppSetting.LANGUAGE to x.language, AppSetting.SUMMARY to x.digest.name, AppSetting.SIMPLE to "${x.simpleMode}", AppSetting.DIGITS to "${x.easternDigits}", AppSetting.COMPACT to "${x.compact}"),
            s.goalContributions, family.space.first()?.let { FamilyPrivacy.viewFor(it.state, it.myId) },
            app, together.installments.first(), together.circles.first(), wealth.groups().first(), s.lent, s.subscriptions,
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
                amount?.let { Figure(it, m.start, m.end, if (currency == base) null else app.mizan.core.domain.Foreign(m.amount, currency)) }
            }
        }
    }

    /**
     * Reads a new entry from a sentence, with the parser of the form, the rules of the person and today's rates. Asked for once per
     * request, so that every part of it is read with the same figures. Null when there is no amount in the words.
     */
    suspend fun entries(question: String, s: FinanceState): (String) -> Change.Entry? {
        val base = s.settings.baseCurrency
        val rules = planning.rulesNow()
        val currencies = (MoneyFinder.find(question, base).mapNotNull { it.currency } + base).distinct()
        val rates = currencies.flatMap { a -> s.activeAccounts.map { it.currency }.distinct().filter { it != a }.mapNotNull { b -> fx.rate(a, b)?.let { (a to b) to it } } }.toMap()
        val now = Clock.now()
        return { raw -> entry(raw, s, rules, rates, now) }
    }

    private fun entry(raw: String, s: FinanceState, rules: List<app.mizan.core.domain.Rule>, rates: Map<Pair<String, String>, Long>, now: Long): Change.Entry? {
        // The words of the order are not the name of a shop.
        val said = ORDER.replace(raw.trim(), " ").trim()
        val income = INCOME.containsMatchIn(raw)
        val text = (if (income) "received " else "") + KIND.replace(said, " ")
        val e = QuickAddParser.parse(text, s.settings.baseCurrency, s.today, s.activeAccounts.map { it.name }) ?: return null
        if (e.amount <= 0) return null
        val type = when { income -> TxType.INCOME; e.kind == EntryKind.INCOME -> TxType.INCOME; e.kind == EntryKind.TRANSFER && e.toAccountHint != null -> TxType.TRANSFER; else -> TxType.EXPENSE }
        fun named(hint: String?) = hint?.let { h -> s.activeAccounts.firstOrNull { it.name.equals(h, true) || it.cardTail == h } }
        val open = s.activeAccounts.let { l -> l.filter { !it.savings }.ifEmpty { l } }
        val last = s.transactions.firstOrNull { t -> t.type == type && open.any { it.id == t.accountId } }?.accountId
        val account = named(e.accountHint) ?: open.firstOrNull { it.id == last && it.currency == e.currency } ?: open.firstOrNull { it.currency == e.currency } ?: open.firstOrNull { it.id == last } ?: open.firstOrNull() ?: return null
        val amount = if (account.currency == e.currency) e.amount else Fx.convert(e.amount, Currencies.of(e.currency), Currencies.of(account.currency), rates[e.currency to account.currency] ?: return null)
        val kind = if (type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        val category = e.categoryHint?.let { h -> Starter.path(h).firstNotNullOfOrNull { n -> s.activeCategories.firstOrNull { it.kind == kind && it.name.equals(n, true) } } }
        // The parser reads in small letters. The name keeps the letters it was written in.
        val payee = e.merchant.orEmpty().let { m -> raw.indexOf(m, ignoreCase = true).let { if (it >= 0 && m.isNotEmpty()) raw.substring(it, it + m.length).replaceFirstChar { c -> c.uppercase() } else m } }.takeIf { m -> WORDS.none { it.equals(m.trim(), true) } }.orEmpty()
        val date = e.date ?: s.today
        val plain = EntryDraft(
            type = type, accountId = account.id, amount = amount, date = date, utcMillis = now - (s.today.epochDay - date.epochDay) * 86_400_000L, categoryId = category?.id, payee = payee, source = TxSource.VOICE,
            toAccountId = if (type == TxType.TRANSFER) named(e.toAccountHint)?.id?.takeIf { it != account.id } ?: return null else null,
        )
        val draft = RulesEngine.apply(rules, plain, s.context.toBase(account.id, amount)).let { if (it.type == type) it else plain }
        return Change.Entry(draft, account.currency, if (type == TxType.EXPENSE && draft.splits.isEmpty()) e.splitWays else 1)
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
                is Change.Row -> row(x, back, s)
                is Change.Balance -> ledger.reconcile(x.account.id, x.after, Clock.today(), x.note)?.let { id -> back += { ledger.trashTransactions(setOf(id)) } }
                is Change.Move -> {
                    val draft = EntryDraft(type = TxType.TRANSFER, accountId = x.from.id, amount = x.amount, date = Clock.today(), utcMillis = Clock.now(), note = x.note, toAccountId = x.to?.id)
                    val saved = planning.putInSavings(draft, x.goal?.id, s.context.toBase(x.from.id, x.amount), "Savings")
                    back += { planning.undoSavings(saved) }
                }
                is Change.Ready -> { val b = ledger.applyReady(x.plan); back += { ledger.undoReady(b) } }
                is Change.NewCategory -> {
                    if (ledger.categories().first().any { it.parentId == x.category.parentId && it.kind == x.category.kind && !it.archived && it.name.equals(x.category.name, true) }) throw LedgerException("There is already a category with this name.")
                    val id = planning.saveCategory(x.category, x.limit, RolloverMode.NONE, start, x.shareBps)
                    // Its limit goes with it, or it would be back with the next category that is restored.
                    back += { if (x.limit > 0 || x.shareBps != null) planning.setLimits(mapOf(id to 0L), start); ledger.moveToTrash(TrashKind.CATEGORY, id) }
                }
                is Change.Entry -> {
                    val shares = if (x.ways > 1) MoneyMath.splitEvenly(x.draft.amount, x.ways) else emptyList()
                    val draft = if (shares.isEmpty()) x.draft else x.draft.copy(splits = listOf(TxSplit(categoryId = x.draft.categoryId, amount = shares[0]), TxSplit(categoryId = null, amount = x.draft.amount - shares[0], excluded = true)))
                    val id = ledger.saveEntry(draft, EntryExtras(shares.drop(1).map { Iou(person = "?", amount = it, currency = x.currency, date = x.draft.date, note = x.draft.payee) }.ifEmpty { null }))
                    back += { ledger.trashTransactions(setOf(id)) }
                }
                is Change.Paint -> paint(x, back)
                is Change.Loan -> { val o = loans.open(x.debt, x.accountId, Clock.now()); back += { loans.undo(o) } }
                is Change.PayDebt -> { val p = loans.pay(x.id, x.amount, x.accountId, Clock.today(), Clock.now()); back += { loans.undo(p) } }
                is Change.Pay -> {
                    val now = Clock.now()
                    if (x.kind == Change.Pay.INSTALLMENT) { val id = together.payInstallment(x.id, Clock.today(), now); back += { together.unpayInstallment(x.id, id) } }
                    else { val id = together.payCircle(x.id, Clock.today(), now); back += { together.undoCircle(x.id, id, false) } }
                }
                is Change.Rate -> {
                    val base = s.settings.baseCurrency; var unit = 1L
                    repeat(Currencies.of(base).decimals) { unit *= 10 }
                    val old = fx.quotes().first().firstOrNull { it.manual && it.base == "USD" && it.quote == base }
                    fx.setManual("USD", base, MoneyMath.mulDiv(x.hundred, Fx.SCALE, 100 * unit).takeIf { it > 0 } ?: throw LedgerException("Enter the exchange rate as a number above zero."), Clock.today())
                    back += { if (old == null) fx.clearManual("USD", base) else fx.setManual("USD", base, old.rateNanos, old.date) }
                }
                is Change.Plan -> {
                    val before = planning.setLimits(emptyMap(), start, savings = MoneyMath.percentOf(s.planIncome, x.after.savings), savingsShare = x.after.savings.takeIf { it > 0 })
                    back += { planning.undoLimits(before) }
                }
                is Change.Limit, is Change.Setting, is Change.Bar, is Change.Home, is Change.Theme -> Unit
            }
            val at = Clock.now()
            db.planning().insertChanges(lines.map { ChangeLogEntity(batch = batch, atUtcMillis = at, title = it.title, field = it.field, oldValue = it.before, newValue = it.after) })
            db.planning().purgeChanges(at - KEEP)
        }
        // Settings live outside the database, so they come last, when nothing can fail any more.
        for (x in changes) arrange(x, back)
        undos[batch] = back.reversed()
        return batch
    }

    /** Everything about the app itself. Undo puts back what this step changed and nothing that was changed later. */
    private suspend fun arrange(x: Change, back: MutableList<suspend () -> Unit>) {
        val old = settings.now()
        when (x) {
            is Change.Setting -> { put(x.key, x.after); back += { put(x.key, x.before) } }
            is Change.Bar -> { settings.update { it.copy(bottomTabs = BottomTabs.write(x.after)) }; back += { settings.update { it.copy(bottomTabs = old.bottomTabs) } } }
            is Change.Home -> {
                fun cards(l: Collection<String>) = l.mapNotNull { n -> HomeCard.entries.firstOrNull { it.name == n } }
                settings.update { it.copy(homeCards = HomeCard.complete(cards(x.after.order)), hiddenCards = cards(x.after.hidden).toSet(), moreCards = it.moreCards - cards(x.after.shown.filter { n -> n !in x.before.shown }).toSet()) }
                back += { settings.update { it.copy(homeCards = old.homeCards, hiddenCards = old.hiddenCards, moreCards = old.moreCards) } }
            }
            is Change.Theme -> {
                val t = Themes.of(x.after.id) ?: looks.theme(x.after.id) ?: throw LedgerException("This no longer exists.")
                looks.change { a -> if (t.amoled) a.copy(oled = t.id) else if (t.dark) a.copy(dark = t.id) else a.copy(light = t.id) }
                settings.update { it.copy(theme = if (t.amoled) ThemeMode.OLED else if (t.dark) ThemeMode.DARK else ThemeMode.LIGHT) }
                back += { looks.change { a -> a.copy(light = old.look.light, dark = old.look.dark, oled = old.look.oled) }; settings.update { it.copy(theme = old.theme) } }
            }
            is Change.Plan -> { settings.update { it.copy(moneyPlan = x.after.write(), savingsBps = x.after.savings) }; back += { settings.update { it.copy(moneyPlan = old.moneyPlan, savingsBps = old.savingsBps) } } }
            // A price that was typed counts from now on, not the one of the market.
            is Change.Rate -> { settings.update { it.copy(streetUsed = false) }; back += { settings.update { it.copy(streetUsed = old.streetUsed) } } }
            is Change.Ready -> { settings.update { it.copy(readyAsked = true) }; back += { settings.update { it.copy(readyAsked = old.readyAsked) } } }
            else -> Unit
        }
    }

    private suspend fun paint(x: Change.Paint, back: MutableList<suspend () -> Unit>) {
        val (kind, id) = when (val any = x.any) {
            is Account -> { ledger.saveAccount(any.copy(color = x.color)); back += { ledger.saveAccount(any) }; Styled.ACCOUNT to any.id }
            is Category -> { planning.changeCategory(any.copy(color = x.color)); back += { planning.changeCategory(any) }; Styled.CATEGORY to any.id }
            is Goal -> { planning.saveGoal(any.copy(color = x.color)); back += { planning.saveGoal(any) }; Styled.GOAL to any.id }
            else -> error("unknown record")
        }
        // A finish that was chosen for this one thing has colours of its own, which would hide the new one.
        val style = looks.styleNow(kind, id)
        if (style.color != 0) { looks.style(kind, id, style.copy(color = x.color, second = 0)); back += { looks.style(kind, id, style) } }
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
            AppSetting.SIMPLE -> s.copy(simpleMode = value == "true")
            AppSetting.DIGITS -> s.copy(easternDigits = value == "true")
            AppSetting.COMPACT -> s.copy(compact = value == "true")
            AppSetting.SUMMARY -> s.copy(digest = Digest.entries.firstOrNull { it.name == value } ?: s.digest)
        }
    }

    /** What was shown as "before" has to be what is there now. */
    private fun same(ok: Boolean) { if (!ok) throw LedgerException("This has changed in the meantime. Ask me once more.") }

    private suspend fun row(x: Change.Row, back: MutableList<suspend () -> Unit>, s: FinanceState) {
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
                if (old != null) same(planning.recurring().first().any { it == (old as RecurringItem).stored() })
                if (new == null) { planning.deleteRecurring(any.id); back += { planning.saveRecurring(any) } }
                // Pausing and going on also change what belongs to the subscription.
                else if (old != null && any.subscription && any.active != (old as RecurringItem).active) { val info = s.subscriptions[any.id] ?: app.mizan.core.domain.SubscriptionInfo(any.id); planning.pause(any.id, !any.active, Clock.today()); back += { planning.saveSubscription(old, info) } }
                else { val id = planning.saveRecurring(any); back += { if (old == null) planning.deleteRecurring(id) else planning.saveRecurring(old as RecurringItem) } }
            }
            is Category -> {
                if (old != null) same(ledger.categories().first().any { it == old })
                if (new == null) trash(TrashKind.CATEGORY, any.id)
                // Hiding takes the subcategories along, and showing brings back exactly those that were seen before.
                else if (old != null && any.archived != (old as Category).archived) { val inside = ledger.categories().first().filter { it.parentId == any.id }; ledger.setCategoryArchived(any.id, any.archived); back += { ledger.setCategoryArchived(any.id, old.archived); inside.forEach { ledger.setCategoryArchived(it.id, it.archived) } } }
                else { val id = planning.changeCategory(any); back += { if (old == null) ledger.moveToTrash(TrashKind.CATEGORY, id) else planning.changeCategory(old as Category) } }
            }
            is Goal -> {
                if (old != null) same(planning.goals().first().any { it.copy(target = 0) == (old as Goal).copy(target = 0) })
                if (new == null) trash(TrashKind.GOAL, any.id)
                else { val id = planning.saveGoal(any); back += { if (old == null) ledger.moveToTrash(TrashKind.GOAL, id) else planning.saveGoal(old as Goal) } }
            }
            is Debt -> {
                if (new == null) back += loans.delete(any.id)
                else if (old == null) { val o = loans.open(any, null, Clock.now()); back += { loans.undo(o) } }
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
            is Iou -> { val id = planning.saveIou(any); back += { planning.deleteIou(id) } }
            is Rule -> { val id = planning.saveRule(any); back += { planning.deleteRule(id) } }
            is PlannedPurchase -> { val now = Clock.now(); val id = planning.savePlanned(any.copy(createdAt = now, decideAt = now + settings.now().coolingHours * 3_600_000L)); back += { planning.deletePlanned(id) } }
            is ShoppingList -> { val id = shopping.saveList(any.copy(createdAt = Clock.now())); back += { shopping.deleteList(id) } }
            is Installment -> { val id = together.saveInstallment(any); back += { together.deleteInstallment(id) } }
            is SavingsCircle -> { val id = together.saveCircle(any); back += { together.deleteCircle(id) } }
            is SplitGroup -> { val id = wealth.saveGroup(any.copy(createdAt = Clock.now())); back += { wealth.deleteGroup(id) } }
            is SplitCost -> { val id = wealth.saveCost(any, any.shares.size); back += { wealth.deleteCost(any.copy(id = id)) } }
            is CardIdea -> { val id = wealth.saveCard(LoyaltyCardEntity(name = any.name, code = any.code, format = app.mizan.budget.ui.screens.CardCode.guess(any.code), color = 0xFF1F8A5F.toInt(), note = "", createdAt = 0)); back += { wealth.deleteCard(id) } }
            else -> error("unknown record")
        }
    }

    private companion object {
        private val ORDER = Regex("""^(?:please |can you |could you )?(?:add|log|record|create|insert|new|أضف|اضف|سجّل|سجل)\s+""", RegexOption.IGNORE_CASE)
        private val KIND = Regex("""(?:^|(?<=\s))(?:an?\s+|new\s+|my\s+)*(?:expenses?|entry|transaction|purchase|spending|payment|income|(?:ال)?مصروف|قيد|دخل)(?=\s|$)(?:\s+of(?=\s))?""", RegexOption.IGNORE_CASE)
        private val INCOME = Regex("""\b(?:income|salary|refund|received|earned|got paid|i got)\b|دخل|راتب|استلمت""", RegexOption.IGNORE_CASE)
        /** Words that are left when nothing was named. */
        private val WORDS = setOf("add", "expense", "income", "an", "a", "of", "for", "from", "to", "received", "iqd", "usd")
        const val KEEP = 180 * 86_400_000L
        /** 18%, the 5th, 2026-12-05 and "1-tap" are not amounts of money. */
        val NO_AMOUNT = Regex("""^(?:\s*[%٪]|\s*percent\b|st\b|nd\b|rd\b|th\b|-\d|-tap)""")
    }
}
