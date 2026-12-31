package app.mizan.budget.ui.screens

import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.PaydayRepository
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.SuggestionEntity
import app.mizan.budget.platform.Schedule
import app.mizan.budget.platform.StreetRateCheck
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.core.data.LedgerException
import app.mizan.core.data.TrashItem
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.ActionProposal
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Invoice
import app.mizan.core.domain.Iou
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.PaydayStep
import app.mizan.core.domain.PlannedPurchase
import app.mizan.core.domain.PlannedStatus
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Rule
import app.mizan.core.domain.StarterCategory
import app.mizan.core.domain.SubscriptionInfo
import app.mizan.core.domain.TxType
import app.mizan.core.domain.step
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Frequency
import app.mizan.core.math.Fx
import app.mizan.core.math.GeneratorBill
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Recurrence
import app.mizan.core.math.RolloverMode
import app.mizan.core.parsing.StreetChannel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/** Accounts, categories and every planning list. All edits go through [work], so failures are always explained. */
class PlanViewModel(
    private val planning: RoomPlanningRepository,
    private val ledger: RoomLedgerRepository,
    private val store: FinanceStore,
    private val settings: SettingsStore,
    private val vault: ReceiptVault,
    private val fx: RoomFxRepository,
    private val context: android.content.Context,
    private val payday: PaydayRepository,
    private val loans: app.mizan.budget.data.DebtRepository,
) : MizanViewModel() {
    val changes: StateFlow<List<app.mizan.budget.data.ChangeLogEntity>> = planning.changes().keep(emptyList())
    val ious: StateFlow<List<Iou>> = planning.ious().keep(emptyList())
    val rules: StateFlow<List<Rule>> = planning.rules().keep(emptyList())
    val trips: StateFlow<List<MileageTrip>> = planning.trips().keep(emptyList())
    val invoices: StateFlow<List<Invoice>> = planning.invoices().keep(emptyList())
    val planned: StateFlow<List<PlannedPurchase>> = planning.planned().keep(emptyList())
    val suggestions: StateFlow<List<SuggestionEntity>> = planning.suggestions().keep(emptyList())
    val receipts: StateFlow<List<Receipt>> = planning.receipts(null).keep(emptyList())
    val trash: StateFlow<List<TrashItem>> = ledger.trash().keep(emptyList())

    fun saveAccount(a: Account, done: () -> Unit) = work(done) { ledger.saveAccount(a) }
    fun archiveAccount(a: Account) = work { ledger.setAccountArchived(a.id, !a.archived); Messages.show(if (a.archived) "Account restored to the list" else "Account archived", undo = { ledger.setAccountArchived(a.id, a.archived) }) }
    fun reconcile(a: Account, actual: Long, note: String, done: () -> Unit) = work(done) {
        val id = ledger.reconcile(a.id, actual, Clock.today(), note)
        if (id == null) Messages.show("The balance already matches.") else Messages.show("Balance adjusted", undo = { ledger.trashTransactions(setOf(id)) })
    }

    private val checking = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** True while the market price is being read. */
    val streetBusy: StateFlow<Boolean> = checking

    /** Turns on both live prices: the market from the channel and the international rate to compare it with. */
    fun liveRates(on: Boolean) = work {
        settings.update { it.copy(streetOn = on, streetUsed = on, fxAuto = it.fxAuto || on) }
        if (on) refreshStreet(quiet = false)
    }

    /** [quiet] is the check that runs by itself while the app is open. */
    fun refreshStreet(quiet: Boolean) {
        if (checking.value) return
        work {
            val s = settings.now()
            if (!s.streetOn || quiet && Clock.now() - s.lastStreetAt < FRESH) return@work
            checking.value = true
            try {
                if (Clock.now() - s.lastFxAt > OFFICIAL && fx.refresh(s.baseCurrency)) settings.update { it.copy(lastFxAt = Clock.now()) }
                val r = StreetRateCheck.run(settings, fx)
                if (!quiet) Messages.show(when (r) { StreetRateCheck.Result.UPDATED -> "Rates updated"; StreetRateCheck.Result.NO_PRICE -> "No dollar price was found in this channel. The last one stays in use."; StreetRateCheck.Result.OFFLINE -> "Telegram could not be reached. The last price stays in use." })
            } finally { checking.value = false }
        }
    }

    /** Takes over another channel only when a price can be read from it. */
    fun saveStreet(link: String, city: String, currency: String, done: () -> Unit) = work(done) {
        val channel = StreetChannel.name(link) ?: throw LedgerException("Enter the link of a public Telegram channel, such as t.me/PMCgroup.")
        val s = settings.now()
        if (channel != s.streetChannel || currency != s.streetCurrency) {
            checking.value = true
            val (result, _) = try { StreetRateCheck.look(channel, currency, fx) } finally { checking.value = false }
            if (result == StreetRateCheck.Result.OFFLINE) throw LedgerException("Telegram could not be reached. Check your internet connection and try again.")
            if (result == StreetRateCheck.Result.NO_PRICE) throw LedgerException("No dollar price was found in this channel. Mizan looks for a line such as 100 USD = 168,600.")
            if (s.streetUsed && currency != s.streetCurrency) fx.clearManual("USD", s.streetCurrency)
            settings.update { it.copy(streetChannel = channel, streetCurrency = currency, street = 0, streetAt = 0, streetBefore = 0, streetOthers = "") }
            StreetRateCheck.run(settings, fx)
        }
        settings.update { it.copy(streetCity = city.trim()) }
    }

    /** Which price the person's dollars are counted at. */
    fun useStreet() = work { settings.update { it.copy(streetUsed = true) }; StreetRateCheck.use(settings, fx) }
    /** Whatever is live for this currency: the market if its price is known, the international list otherwise. */
    fun useLive() = work {
        val s = settings.now()
        if (s.streetCurrency == s.baseCurrency) { settings.update { it.copy(streetOn = true, streetUsed = true, fxAuto = true) }; if (s.street > 0) StreetRateCheck.use(settings, fx) else fx.clearManual("USD", s.baseCurrency); refreshStreet(quiet = true) }
        else { settings.update { it.copy(fxAuto = true, streetUsed = false) }; fx.clearManual("USD", s.baseCurrency) }
    }
    fun useInternational() = work { val s = settings.now(); settings.update { it.copy(streetUsed = false) }; fx.clearManual("USD", s.baseCurrency) }

    /** [hundred] is the price of 100 dollars in the main currency, as money changers quote it. */
    fun saveDollarPrice(hundred: Long, done: () -> Unit) = work(done) {
        val base = settings.now().baseCurrency
        var unit = 1L
        repeat(Currencies.of(base).decimals) { unit *= 10 }
        fx.setManual("USD", base, MoneyMath.mulDiv(hundred, Fx.SCALE, 100 * unit).takeIf { it > 0 } ?: throw LedgerException("Enter the exchange rate as a number above zero."), Clock.today())
        settings.update { it.copy(streetUsed = false) }
        Messages.show("Rate saved")
    }

    /** Brings every counted wallet in line. Missing money becomes an expense when [spending] is on, otherwise a correction. */
    fun cashCheck(counted: Map<Long, Long>, spending: Boolean, payee: String, done: () -> Unit) = work(done) {
        val s = store.current()
        val saved = ArrayList<Long>()
        for ((id, real) in counted) {
            val now = s.balances.firstOrNull { it.account.id == id }?.current ?: continue
            if (real < now && spending) saved += ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = id, amount = now - real, date = Clock.today(), utcMillis = Clock.now(), payee = payee))
            else ledger.reconcile(id, real, Clock.today())?.let { saved += it }
        }
        settings.update { it.copy(lastCashCheckAt = Clock.now()) }
        if (saved.isEmpty()) Messages.show("Your cash matches.") else Messages.show("Cash corrected", undo = { ledger.trashTransactions(saved.toSet()) })
    }

    /** One bill that changes its amount whenever the price per ampere does. */
    fun saveGenerator(milliamps: Long, price: Long, accountId: Long, categoryId: Long?, next: CalendarDate, name: String, done: () -> Unit) = work(done) {
        val s = store.current()
        val old = s.context.recurring.firstOrNull { it.id != 0L && it.id == s.settings.generatorItem }
        val amount = GeneratorBill.total(milliamps, price)
        val item = old?.copy(amount = amount, typed = null, foreign = null, accountId = accountId, categoryId = categoryId, nextDate = next, active = true, recurrence = if (next == old.nextDate) old.recurrence else Recurrence(Frequency.MONTHLY, 1, next))
            ?: RecurringItem(name = name, type = TxType.EXPENSE, amount = amount, accountId = accountId, categoryId = categoryId, recurrence = Recurrence(Frequency.MONTHLY, 1, next), nextDate = next)
        val id = planning.saveRecurring(item)
        settings.update { it.copy(generatorAmps = milliamps, generatorPrice = price, generatorItem = old?.id ?: id) }
        Messages.show("Generator bill saved")
    }

    fun saveTag(x: app.mizan.core.domain.Tag, done: () -> Unit) = work(done) { ledger.saveTag(x.copy(name = x.name.trim())) }
    fun deleteTag(x: app.mizan.core.domain.Tag) = work { val had = ledger.deleteTag(x.id); Messages.show("Deleted", undo = { ledger.restoreTag(x, had) }) }

    fun saveCategory(c: Category, limit: Long, share: Long?, rollover: RolloverMode, done: () -> Unit) = work(done) { planning.saveCategory(c, limit, rollover, store.current().context.period.start, share) }

    /** One number of the list. Zero takes the limit away. */
    fun setLimit(category: Long, limit: Long, share: Long? = null) = work {
        val before = planning.setLimits(mapOf(category to limit), store.current().context.period.start, shares = listOfNotNull(share?.let { category to it }).toMap())
        if (before.changed) Messages.show(if (limit == 0L && share == null) "Limit removed" else "Limit saved", undo = { planning.undoLimits(before) })
    }

    /** What to put aside each month, as a share of the income or as a fixed amount. Neither takes the goal away. */
    fun setSavingsGoal(share: Long?, amount: Long = 0) = work {
        val s = store.current()
        val before = planning.setLimits(emptyMap(), s.context.period.start, savings = if (share != null) MoneyMath.percentOf(s.planIncome, share) else amount, savingsShare = share)
        if (before.changed) Messages.show(if (share == null && amount == 0L) "Savings goal removed" else "Savings goal saved", undo = { planning.undoLimits(before) })
    }

    /** Takes over a way to divide the income. The part for savings becomes the savings goal, so that Payday and Safe to spend follow it. */
    fun choosePlan(p: app.mizan.core.math.MoneyPlan) = work {
        val s = store.current(); val old = s.settings
        settings.update { it.copy(moneyPlan = p.write(), savingsBps = p.savings) }
        val before = planning.setLimits(emptyMap(), s.context.period.start, savings = MoneyMath.percentOf(s.planIncome, p.savings), savingsShare = p.savings.takeIf { it > 0 })
        Messages.show("Your plan is saved", undo = { settings.update { it.copy(moneyPlan = old.moneyPlan, savingsBps = old.savingsBps) }; planning.undoLimits(before) })
    }

    /** All limits of a divided income at once. [savings] is what to put aside each month. [shares] are the ones that follow the income. */
    fun divideMoney(limits: Map<Long, Long>, savings: Long, shares: Map<Long, Long> = emptyMap(), savingsShare: Long? = null, done: () -> Unit) = work(done) {
        val before = planning.setLimits(limits, store.current().context.period.start, savings = savings, shares = shares, savingsShare = savingsShare)
        Messages.show("Your limits are saved", undo = { planning.undoLimits(before) })
    }
    fun addCategories(wanted: List<StarterCategory>, done: () -> Unit) = work(done) {
        val ids = ledger.addCategories(wanted)
        // Subcategories first, so none of them is left without its category.
        Messages.show("Categories added: %1", "${ids.size}", undo = { ids.reversed().forEach { ledger.moveToTrash(TrashKind.CATEGORY, it) } })
    }
    /** One entry from the inbox gets its category, and Mizan remembers it for that shop. */
    fun sortEntry(x: app.mizan.core.domain.Transaction, categoryId: Long) = work {
        val before = ledger.bulkEdit(setOf(x.id), app.mizan.core.data.BulkEdit(categoryId = categoryId))
        val rules = planning.rulesNow(); val d = app.mizan.core.domain.RuleTrial.draftOf(x)
        val rule = app.mizan.core.domain.RulesEngine.learn(rules, d, d.copy(categoryId = categoryId))?.let { r -> r.copy(id = planning.saveRule(r).let { if (r.id != 0L) r.id else it }) }
        Messages.show("Sorted", undo = { ledger.restoreState(before); if (rule != null) rules.firstOrNull { it.id == rule.id }?.let { planning.saveRule(it) } ?: planning.deleteRule(rule.id) })
    }
    /** Applies a rule to entries that are there already. */
    fun applyRule(rule: app.mizan.core.domain.Rule, changes: List<Pair<app.mizan.core.domain.Transaction, EntryDraft>>, done: () -> Unit = {}) = work(done) {
        changes.map { it.second }.let { l -> ledger.saveAll(l) }
        Messages.show("%1 entries updated", "${changes.size}", undo = { ledger.restoreState(changes.map { it.first }) })
    }

    fun archiveCategory(c: Category) = work { ledger.setCategoryArchived(c.id, !c.archived) }

    fun trash(kind: TrashKind, id: Long, name: String) = work {
        val at = System.currentTimeMillis()
        ledger.moveToTrash(kind, id)
        Messages.show("%1 moved to the trash", name, undo = {
            val item = ledger.trash().first { l -> l.any { it.kind == kind && it.id == id } }.first { it.kind == kind && it.id == id }
            if (item.deletedAt >= at) ledger.restore(item)
        })
    }
    fun restore(item: TrashItem) = work { ledger.restore(item); Messages.show("Restored") }
    fun emptyTrash() = work {
        val before = planning.receiptFiles()
        ledger.purgeTrash(Long.MAX_VALUE)
        (before - planning.receiptFiles()).forEach(vault::delete)
        Messages.show("Trash emptied")
    }

    fun saveBudget(b: Budget, done: () -> Unit) = work(done) { planning.saveBudget(b) }
    /** What the last period left in its limits, and the period it belongs to. Null when there is nothing to move or it was answered already. */
    fun leftOver(s: FinanceState): Pair<Long, app.mizan.core.math.Period>? {
        val now = s.context.period; val before = s.context.cycle.previous(now)
        // A question for the first days. Later it would only be in the way.
        if (now.dayIndex(s.today) > 10 || s.settings.sweepDone >= now.start.epochDay || s.context.budgets.isEmpty() || (s.analytics.earliest ?: s.today) > before.start) return null
        val kept = app.mizan.core.domain.Sweep.left(s.budgetsIn(before), s.categories, s.savingsCategory?.id)
        // Never more than there really is.
        return minOf(kept, maxOf(0L, s.context.safe.total)).takeIf { it > 0 }?.let { it to before }
    }
    fun sweep(s: FinanceState, goal: Goal, amount: Long) = work {
        val before = s.settings.sweepDone
        val id = planning.contributeId(goal.id, amount, s.today, "")
        settings.update { it.copy(sweepDone = s.context.period.start.epochDay.toLong()) }
        Messages.show("Moved to %1", goal.name, undo = { planning.takeBack(id, goal.id, amount); settings.update { it.copy(sweepDone = before) } })
    }
    fun keepLeftOver(s: FinanceState) = work { settings.update { it.copy(sweepDone = s.context.period.start.epochDay.toLong()) } }
    /** By itself, once a period, for whoever asked for it. */
    fun sweepIfAsked(s: FinanceState) { if (s.settings.sweepAuto && !s.settings.demo) s.context.goals.firstOrNull { it.id == s.settings.roundUpGoal }?.let { g -> leftOver(s)?.let { sweep(s, g, it.first) } } }

    fun saveGoal(g: Goal, done: () -> Unit) = work(done) { planning.saveGoal(g) }
    fun contribute(g: Goal, amount: Long, note: String, done: () -> Unit) = work(done) { planning.contribute(g.id, amount, Clock.today(), note) }
    fun noteOnContribution(id: Long, note: String) = work { planning.noteOnContribution(id, note) }
    fun saveDebt(d: Debt, done: () -> Unit) = work(done) { planning.saveDebt(d) }
    fun deleteDebt(d: Debt) = work { val back = loans.delete(d.id); Messages.show("Deleted", undo = back) }
    /** A new loan. With [account] the money moves there or comes from there at the same time. */
    fun openDebt(d: Debt, account: Long?, done: () -> Unit) = work(done) { val o = loans.open(d, account, Clock.now()); Messages.show(if (d.lent) "Money lent is written down" else "Debt saved", undo = { loans.undo(o) }) }
    /** [amount] is in the currency of the debt. */
    fun payLoan(d: Debt, amount: Long, account: Long?) = work { val p = loans.pay(d.id, amount, account, Clock.today(), Clock.now()); Messages.show(if (d.lent) "The money is back" else if (account == null) "Payment noted" else "Payment saved", undo = { loans.undo(p) }) }
    fun unnote(p: app.mizan.core.domain.DebtPayment) = work { loans.unnote(p.id, p.debtId) }
    /** One tap on a row that waits: the money leaves the account, the entry is written and the next payment moves on. */
    fun payPending(b: app.mizan.core.domain.DueBill, account: Long? = null, amount: Long? = null) = work {
        val s = store.current(); val id = b.key.drop(1).toLong(); val today = Clock.today()
        val from = account ?: b.accountId
        // Fresh figures: the row may be older than the last change.
        val now = s.pending(PENDING).firstOrNull { it.key == b.key } ?: throw LedgerException("This has changed in the meantime. Ask me once more.")
        if (b.key[0] == 'p') {
            val t = ledger.transaction(id) ?: throw LedgerException("This no longer exists.")
            if (from != t.accountId || amount != null) {
                val to = s.account(from)?.currency ?: throw LedgerException("Choose an account.")
                val own = amount ?: s.convert(MoneyMath.abs(t.amount), t.currency, to) ?: throw LedgerException("Add an exchange rate for this currency first.")
                ledger.save(app.mizan.core.domain.EntryDraft(id = t.id, type = t.type, accountId = from, amount = own, date = today, utcMillis = Clock.now(), categoryId = t.categoryId, payee = t.payee, note = t.note, tagIds = t.tagIds, scope = t.scope, taxDeductible = t.taxDeductible, excludeFromStats = t.excludeFromStats))
            } else ledger.bulkEdit(setOf(id), app.mizan.core.data.BulkEdit(date = today, status = app.mizan.core.domain.TxStatus.CLEARED))
            Messages.show("%1 is paid", b.name, undo = { ledger.restoreState(listOf(t)) }); return@work
        }
        val own = amount ?: if (b.key[0] == 'r' && from != b.accountId) planning.priceNow(s.context.recurring.first { it.id == id }, today, from) else now.amount
        val d = payday.run(null, listOf(now.copy(amount = own, accountId = from).step()), "Savings", s, today, Clock.now())
        Messages.show("%1 is paid", b.name, undo = { payday.undo(d) })
    }
    fun saveRecurring(r: RecurringItem, done: () -> Unit) = work(done) { planning.saveRecurring(r); planning.postDueItems(Clock.today(), Clock.now()) }
    fun deleteRecurring(r: RecurringItem) = work { planning.deleteRecurring(r.id); Messages.show("Deleted", undo = { planning.saveRecurring(r) }) }
    /** [paidOn] writes the payment of an invoice down as well, tied to the subscription. [saved] gets its id. */
    fun saveSubscription(r: RecurringItem, info: SubscriptionInfo, paidOn: CalendarDate? = null, saved: (Long) -> Unit = {}, done: () -> Unit) = work(done) {
        val id = planning.saveSubscription(app.mizan.core.domain.Renewals.settle(r, info, Clock.today()), info)
        if (paidOn != null) paid(r.copy(id = id), paidOn)
        saved(id)
        planning.postDueItems(Clock.today(), Clock.now())
    }
    private suspend fun paid(r: RecurringItem, on: CalendarDate): Long = ledger.save(
        app.mizan.core.domain.EntryDraft(type = TxType.EXPENSE, accountId = r.accountId, amount = planning.priceNow(r.stored(), on), date = on, utcMillis = Clock.now() - on.daysUntil(Clock.today()) * 86_400_000L, categoryId = r.categoryId, payee = r.name, note = r.note, source = app.mizan.core.domain.TxSource.RECURRING, recurringId = r.id),
    )
    /** One tap: the payment is written down today and the next time begins. One undo takes both back. */
    fun renew(r: RecurringItem, info: SubscriptionInfo, pay: Boolean = true, on: CalendarDate? = null) = work {
        val today = Clock.today()
        // Without a payment nothing moves: it is on again, and the next payment is on the day that was chosen.
        val (next, fresh) = if (pay) app.mizan.core.domain.Renewals.renew(r, info, today) else app.mizan.core.domain.Renewals.resume(r, info, today, on ?: app.mizan.core.domain.Renewals.nextOf(r, today))
        val entry = if (pay) paid(r, Clock.today()) else null
        planning.saveSubscription(next, fresh)
        Messages.show("%1 is active again", r.name, undo = { entry?.let { ledger.trashTransactions(setOf(it)) }; planning.saveSubscription(r, info) })
    }
    fun deleteSubscription(r: RecurringItem, info: SubscriptionInfo) = work { planning.deleteRecurring(r.id); Messages.show("Deleted", undo = { planning.saveSubscription(r, info) }) }
    /** Confirmed by hand: this one is worth its money for another quarter. */
    fun used(r: RecurringItem, s: FinanceState) = work { val old = s.subscriptions[r.id] ?: SubscriptionInfo(r.id); planning.saveSubscription(r, old.copy(lastUsed = s.today)); Messages.show("Good to know", undo = { planning.saveSubscription(r, old) }) }
    fun pause(r: RecurringItem, on: Boolean) = work { planning.pause(r.id, on, Clock.today()); Messages.show(if (on) "%1 is paused" else "%1 goes on", r.name, undo = { planning.pause(r.id, !on, Clock.today()) }) }
    /** The salary and everything chosen with it. One undo takes all of it back. */
    fun payday(amount: Long, accountId: Long, categoryId: Long?, payee: String, steps: List<PaydayStep>, savingsName: String, done: () -> Unit) = work(done) {
        val today = Clock.today(); val now = Clock.now()
        val d = payday.run(app.mizan.core.domain.EntryDraft(type = TxType.INCOME, accountId = accountId, amount = amount, date = today, utcMillis = now, categoryId = categoryId, payee = payee), steps, savingsName, store.current(), today, now)
        settings.update { it.copy(lastPayday = today.epochDay, nextSalaryPromptDate = 0) }
        Messages.show("Payday is done", undo = { payday.undo(d) })
    }
    fun saveShortcut(x: QuickShortcut, done: () -> Unit = {}) = work(done) { planning.saveShortcut(x) }
    fun deleteShortcut(x: QuickShortcut) = work { planning.deleteShortcut(x.id); Messages.show("Deleted", undo = { planning.saveShortcut(x) }) }
    fun orderAccounts(ids: List<Long>) = work { ledger.orderAccounts(ids) }
    fun orderShortcuts(ids: List<Long>) = work { planning.orderShortcuts(ids) }
    /** A guess becomes the person's own and stays from now on. */
    fun keepShortcut(x: QuickShortcut) = work { val id = planning.saveShortcut(x.copy(id = 0, pinned = true, suggested = false, uses = 0, lastUsedAt = 0)); Messages.show("%1 stays on Home now", x.name, undo = { planning.deleteShortcut(id) }) }
    /** A guess that was not wanted is remembered, so that it does not come back tomorrow. */
    fun dismissShortcut(x: QuickShortcut) = work { val id = planning.saveShortcut(x.copy(id = 0, pinned = false, suggested = true, dismissed = true)); Messages.show("%1 will not be suggested again", x.name, undo = { planning.deleteShortcut(id) }) }
    fun forgiveShortcuts() = work { planning.shortcuts().first().filter { it.dismissed }.forEach { planning.deleteShortcut(it.id) }; Messages.show("Dismissed suggestions may come back") }
    fun saveRule(r: Rule, done: () -> Unit) = work(done) { planning.saveRule(r) }
    fun deleteRule(r: Rule) = work { planning.deleteRule(r.id); Messages.show("Deleted", undo = { planning.saveRule(r) }) }
    fun saveTrip(t: MileageTrip, done: () -> Unit) = work(done) { planning.saveTrip(t) }
    fun deleteTrip(t: MileageTrip) = work { planning.deleteTrip(t.id); Messages.show("Deleted", undo = { planning.saveTrip(t) }) }
    fun payInvoice(i: Invoice, accountId: Long?) = work {
        val today = Clock.today()
        if (accountId == null) { planning.saveInvoice(i.copy(paidOn = today)); Messages.show("Marked as paid", undo = { planning.saveInvoice(i) }); return@work }
        val id = ledger.saveLinked(EntryDraft(type = TxType.INCOME, accountId = accountId, amount = i.amount, date = today, utcMillis = Clock.now(), payee = i.client, note = i.number, scope = app.mizan.core.domain.TxScope.BUSINESS, categoryId = store.current().categories.firstOrNull { !it.archived && it.name == "Business income" }?.id), app.mizan.budget.data.LinkKind.INVOICE, i.id)
        Messages.show("Marked as paid", undo = { ledger.trashTransactions(setOf(id)) })
    }
    fun saveInvoice(i: Invoice, done: () -> Unit) = work(done) { planning.saveInvoice(i) }
    fun deleteInvoice(i: Invoice) = work { planning.deleteInvoice(i.id); Messages.show("Deleted", undo = { planning.saveInvoice(i) }) }
    fun saveIou(i: Iou, done: () -> Unit) = work(done) { planning.saveIou(i) }
    fun deleteIou(i: Iou) = work { planning.deleteIou(i.id); Messages.show("Deleted", undo = { planning.saveIou(i) }) }

    /** Repayments move real money but are not income or spending, so they stay out of the statistics. */
    fun settle(i: Iou, accountId: Long?) = work {
        val today = Clock.today()
        val entry = accountId?.let {
            ledger.settle(
                i,
                EntryDraft(
                    type = if (i.amount > 0) TxType.INCOME else TxType.EXPENSE, accountId = it, amount = kotlin.math.abs(i.amount), date = today, utcMillis = Clock.now(),
                    payee = i.person, note = i.note, excludeFromStats = true,
                ),
                today,
            )
        }
        if (entry == null) planning.saveIou(i.copy(settledOn = today))
        Messages.show("Settled", undo = { planning.saveIou(i); entry?.let { ledger.trashTransactions(setOf(it)) } })
    }

    fun queuePurchase(name: String, amount: Long, done: () -> Unit = {}) = work(done) {
        val now = Clock.now()
        planning.savePlanned(PlannedPurchase(name = name, amount = amount, createdAt = now, decideAt = now + settings.now().coolingHours * 3_600_000L))
        Messages.show("Added to the wait-first list. Mizan will ask you again after the waiting time.")
    }
    fun decide(p: PlannedPurchase, status: PlannedStatus) = work { planning.savePlanned(p.copy(status = status)) }

    val receiptTexts: StateFlow<List<app.mizan.budget.data.ReceiptTextEntity>> = planning.receiptTexts().keep(emptyList())
    fun changeKept(x: app.mizan.budget.data.ReceiptTextEntity, done: () -> Unit) = work(done) { planning.changeKept(x) }
    fun dropKept(x: app.mizan.budget.data.ReceiptTextEntity) = work { val pages = planning.dropKept(x); Messages.show("Deleted", undo = { planning.restoreKept(x, pages) }) }
    fun deleteReceipt(r: Receipt) = work { planning.deleteReceipt(r.id); Messages.show("Photo deleted", undo = { planning.saveReceipt(r) }) }

    fun dismissSuggestion(s: SuggestionEntity) = work { planning.removeSuggestion(s.id); Messages.show("Dismissed", undo = { planning.addSuggestion(s) }) }

    /** Carries out a proposal the user tapped. */
    fun accept(p: ActionProposal, navigate: (String) -> Unit) {
        if (p is ActionProposal.Open) return navigate(p.destination)
        if (p is ActionProposal.LogEntry) return navigate("log?text=" + android.net.Uri.encode(p.text))
        work {
            val s = store.current()
            when (p) {
                is ActionProposal.CreateBudgets -> {
                    val taken = s.context.budgets.flatMap { it.budget.categoryIds }.toSet()
                    val ids = p.limits.filterKeys { it !in taken }.map { (id, limit) -> planning.saveBudget(Budget(name = s.category(id)?.name.orEmpty(), categoryIds = listOf(id), limit = limit, startDate = s.context.period.start)) }
                    Messages.show("%1 budgets created", "${ids.size}", undo = { ids.forEach { ledger.moveToTrash(TrashKind.BUDGET, it) } })
                }
                is ActionProposal.MoveToGoal -> {
                    planning.moveBudgetToGoal(p.budgetId, p.goalId, p.amount, s.context.period.start)
                    Messages.show("Moved to your goal", undo = { planning.moveBudgetToGoal(p.budgetId, p.goalId, -p.amount, s.context.period.start) })
                }
                is ActionProposal.CreateGoal -> planning.saveGoal(p.goal).let { id -> Messages.show("Goal created", undo = { ledger.moveToTrash(TrashKind.GOAL, id) }) }
                is ActionProposal.CreateRecurring -> planning.saveRecurring(p.item).let { id -> Messages.show("Now tracked as a subscription", undo = { planning.deleteRecurring(id) }) }
                is ActionProposal.QueuePurchase -> queuePurchase(p.name.ifBlank { "?" }, p.amount)
                // The assistant carries these out itself, because it also takes them back.
                is ActionProposal.Open, is ActionProposal.LogEntry, is ActionProposal.Apply -> Unit
            }
        }
    }

    /** Turns yearly and quarterly bills into sinking funds with a monthly set-aside. */
    fun planSinkingFunds(done: () -> Unit) = work(done) {
        val s = store.current()
        val irregular = s.context.recurring.filter { r -> r.active && r.type == TxType.EXPENSE && r.recurrence.monthlyEquivalent(r.amount) < r.amount && s.context.goals.none { it.name == r.name } }
        irregular.forEach { r -> planning.saveGoal(Goal(name = r.name, kind = GoalKind.SINKING_FUND, target = s.context.toBase(r.accountId, r.amount), due = r.nextDate)) }
        if (irregular.isEmpty()) Messages.show("There is no bill that comes less often than monthly. Add one under Bills and income.") else Messages.show("Savings plans for bills: %1", "${irregular.size}")
    }

    private companion object {
        /** How far ahead a row can be paid. */
        const val PENDING = 400
        const val FRESH = 4 * 60_000L
        const val OFFICIAL = 20 * 3_600_000L
    }
}
