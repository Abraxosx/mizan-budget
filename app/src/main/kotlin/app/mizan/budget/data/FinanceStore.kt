package app.mizan.budget.data

import androidx.compose.runtime.Immutable
import app.mizan.core.data.BucketRepository
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerRepository
import app.mizan.core.data.PlanningRepository
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountBalance
import app.mizan.core.domain.Analytics
import app.mizan.core.domain.AssetSum
import app.mizan.core.domain.BillInsight
import app.mizan.core.domain.BillPrice
import app.mizan.core.domain.Budget
import app.mizan.core.domain.BudgetPlanner
import app.mizan.core.domain.Category
import app.mizan.core.domain.Commitments
import app.mizan.core.domain.Debt
import app.mizan.core.domain.DueBill
import app.mizan.core.domain.FinanceContext
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalContribution
import app.mizan.core.domain.Holding
import app.mizan.core.domain.Installment
import app.mizan.core.domain.Iou
import app.mizan.core.domain.NetWorth
import app.mizan.core.domain.Outing
import app.mizan.core.domain.PaidBack
import app.mizan.core.domain.Payday
import app.mizan.core.domain.PaydayPlan
import app.mizan.core.domain.PriceHike
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.SafeToSpendPlanner
import app.mizan.core.math.SalaryDay
import app.mizan.core.domain.SavingsAnalytics
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.Shortcuts
import app.mizan.core.domain.SubscriptionInfo
import app.mizan.core.domain.Tag
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.domain.Wealth
import app.mizan.core.math.Allocation
import app.mizan.core.math.BucketBalance
import app.mizan.core.math.BucketMath
import app.mizan.core.math.BudgetMath
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Currency
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

object Clock {
    fun now(): Long = System.currentTimeMillis()
    fun offset(at: Long = now()): Long = TimeZone.getDefault().getOffset(at).toLong()
    fun today(): CalendarDate = dateAt(now())
    fun dateAt(at: Long): CalendarDate = CalendarDate.fromUtcMillis(at, offset(at))
}

/** Everything the screens show, computed together so that no two figures can disagree. */
@Immutable
data class FinanceState(
    val settings: AppSettings,
    val today: CalendarDate,
    val accounts: List<Account>,
    val balances: List<AccountBalance>,
    val categories: List<Category>,
    val tags: List<Tag>,
    val transactions: List<Transaction>,
    val context: FinanceContext,
    /** What every category bucket still holds in this period. */
    val buckets: Map<Long, BucketBalance> = emptyMap(),
    /** Money at hand that no bucket has claimed. */
    val undivided: Long = 0,
    val goalContributions: List<GoalContribution> = emptyList(),
    val quotes: List<app.mizan.core.data.FxQuote> = emptyList(),
    /** What the holdings added to each account on each recorded day, oldest first, in the currency of the account. */
    val assetDays: Map<Long, List<Pair<CalendarDate, Long>>> = emptyMap(),
    /** Per budget: what was moved out of it into a goal, by period. */
    val budgetMoves: Map<Long, Map<CalendarDate, Long>> = emptyMap(),
    /** Money put aside or taken back, by day. */
    val movedDays: Map<CalendarDate, Long> = emptyMap(),
    /** Every stored shortcut, also the guesses that were dismissed. */
    val allShortcuts: List<QuickShortcut> = emptyList(),
    val installments: List<Installment> = emptyList(),
    val circles: List<SavingsCircle> = emptyList(),
    val outings: List<Outing> = emptyList(),
    /** What subscriptions have beyond their payment, by the id of the bill. */
    val subscriptions: Map<Long, SubscriptionInfo> = emptyMap(),
    val prices: Map<Long, List<BillPrice>> = emptyMap(),
    /** What is owed and what was lent, each in its own currency. The figures of [context] only know the first, in the main currency. */
    val debts: List<Debt> = emptyList(),
    val debtPayments: List<app.mizan.core.domain.DebtPayment> = emptyList(),
    /** What was paid of installment plans, the newest first. */
    val partPayments: List<EntryLinkEntity> = emptyList(),
) {
    /** What others still owe, in the main currency. */
    val lent: List<Debt> by lazy { debts.filter { it.lent }.map(::counted) }
    /** A debt with its amounts in the main currency. */
    fun counted(d: Debt): Debt = if (d.currency.isEmpty() || d.currency == settings.baseCurrency) d else rateTo(d.currency)?.let { d.inBase(base, it) } ?: d
    private fun rateTo(from: String): Long? { val c = Currencies.of(from); var one = 1L; repeat(c.decimals) { one *= 10 }; return convert(one * 1_000, from, settings.baseCurrency)?.let { v -> var u = 1L; repeat(base.decimals) { u *= 10 }; MoneyMath.mulDiv(v, Fx.SCALE, u * 1_000) } }
    /** An amount of the main currency in the currency of an account, the other way round than [FinanceContext.toBase]. */
    fun fromBase(accountId: Long, amount: Long): Long = account(accountId)?.currency?.takeIf { it != settings.baseCurrency }?.let { convert(amount, settings.baseCurrency, it) } ?: amount
    /** Everything that waits to be paid in the next [days] days, what is late included. */
    fun pending(days: Int): List<DueBill> = BillInsight.dueSoon(context.recurring, installments, circles, subscriptions, today, days, transactions, context.debts, usualAccount ?: activeAccounts.firstOrNull { it.type.liquid && !it.savings }?.id, ::fromBase)

    /** The currency a page is shown in, or null when every amount stays as it is kept. */
    fun viewIn(section: String): String? = settings.viewCurrencies.split(';').firstOrNull { it.substringBefore('=') == section }?.substringAfter('=')?.takeIf { it.isNotEmpty() }
    /** An amount as the page [section] shows it. Without a rate it stays as it is. */
    fun shown(section: String, amount: Long, currency: String): Pair<Long, String> = viewIn(section)?.takeIf { it != currency }?.let { to -> convert(amount, currency, to)?.let { it to to } } ?: (amount to currency)

    /** Bills that got dearer lately: by a changed price, or by what was really paid. */
    val hikes: Map<Long, PriceHike> by lazy { context.recurring.filter { it.id > 0 && it.active && it.foreign == null && it.type == TxType.EXPENSE }.mapNotNull { r -> (BillInsight.hike(prices[r.id].orEmpty(), today) ?: BillInsight.paidMore(r, transactions, today))?.let { r.id to it } }.toMap() }
    /** What has to be paid within the next week. */
    val dueSoon: List<DueBill> by lazy { BillInsight.dueSoon(context.recurring, installments, circles, subscriptions, today, waiting = transactions, debts = context.debts, debtAccount = usualAccount, fromBase = ::fromBase) }
    fun payday(salary: Long? = null): PaydayPlan = Payday.plan(accounts, categories, transactions, context.recurring, installments, circles, context.budgets.map { it.budget }, savingsCategory?.id, context.period, today, salary, context.debts, ::fromBase)

    /** What the person made or kept, in their order. */
    val shortcuts: List<QuickShortcut> = Shortcuts.own(allShortcuts)
    /** What is written down again and again, the most fitting for this hour first. Reads the ledger, so not on the main thread. */
    fun habits(now: Long = Clock.now(), limit: Int = 6): List<QuickShortcut> = Shortcuts.habits(transactions, accounts, categories, allShortcuts, today, now, Clock.offset(now), limit)

    /** The budgets as they stood when [p] ended. For the running period these are the ones of today. */
    fun budgetsIn(p: Period): List<BudgetPlanner.BudgetView> = if (today in p) context.budgets
    else context.budgets.map { BudgetPlanner.view(it.budget, analytics, context.cycle, p, p.end, budgetMoves[it.budget.id].orEmpty(), savedFor(it.budget), analytics.income(p)) }.sortedByDescending { BudgetMath.urgency(it.status) }

    /** What percentages of the income are taken of in the running period. */
    val planIncome: Long = BudgetPlanner.incomeFor(context.safe.input.income, analytics, today)

    /** The category that stands for saving. Its limit is what should be put aside each month. */
    val savingsCategory: Category? = SavingsAnalytics.category(categories)
    /** What was moved into savings accounts and loose goals in [p], less what was taken back. */
    fun moved(p: Period): Long = movedDays.inside(p)
    /** What was saved in [p]. Every screen asks here. */
    fun saved(p: Period): Long = analytics.saved(p)
    private fun savedFor(b: Budget): ((Period) -> Long)? = if (savingsCategory != null && savingsCategory.id in b.categoryIds) ::moved else null
    /** The monthly limit of one category alone. */
    fun limitOf(categoryId: Long?): Budget? = context.budgets.firstOrNull { it.budget.categoryIds.singleOrNull() == categoryId && categoryId != null }?.budget

    val assets: Map<Long, AssetSum> get() = context.assets

    private fun extraOf(id: Long, day: CalendarDate): Long = assetDays[id]?.lastOrNull { it.first <= day }?.second ?: 0L

    /** An amount in another currency, with the rates of the accounts. Null when there is no such account or rate. */
    fun convert(amount: Long, from: String, to: String): Long? {
        if (from == to) return amount
        fun rate(c: String): Long? = if (c == settings.baseCurrency) Fx.SCALE else quotes.firstOrNull { it.base == c && it.quote == settings.baseCurrency }?.rateNanos
            ?: quotes.firstOrNull { it.base == settings.baseCurrency && it.quote == c }?.let { Fx.inverse(it.rateNanos) }
            ?: quotes.firstOrNull { it.base == RoomFxRepository.PIVOT && it.quote == c }?.let { x -> (if (settings.baseCurrency == RoomFxRepository.PIVOT) Fx.SCALE else quotes.firstOrNull { it.base == RoomFxRepository.PIVOT && it.quote == settings.baseCurrency }?.rateNanos)?.let { Fx.cross(x.rateNanos, it) } }
        val base = rate(from)?.let { Fx.convert(amount, Currencies.of(from), Currencies.of(settings.baseCurrency), it) } ?: return null
        return if (to == settings.baseCurrency) base else rate(to)?.let { Fx.convert(base, Currencies.of(settings.baseCurrency), Currencies.of(to), Fx.inverse(it)) }
    }

    val lastSalary: CalendarDate? by lazy { salaryDay(transactions, categories, settings, today) }
    /** Whether to ask today if the salary is in. Somebody who set the app up today is left alone. */
    val asksForSalary: Boolean by lazy {
        fun day(x: Long) = x.takeIf { it > 0 }?.let(::CalendarDate)
        !settings.demo && accounts.any { (it.openedOn ?: today) < today } && SalaryDay.ask(settings.cycle, day(settings.nextSalaryPromptDate), lastSalary, day(settings.salaryAskedOn), today)
    }

    /** Starting balances as they stand in the income of a period. They are no entries, so their id is that of the account with a minus. */
    val starting: List<Transaction> by lazy {
        analytics.lines.filter { it.categoryId == Analytics.OPENING }.mapNotNull { l ->
            account(l.accountId)?.let { a -> Transaction(id = l.transactionId, type = app.mizan.core.domain.TxType.INCOME, accountId = a.id, amount = a.openingBalance, currency = a.currency, baseAmount = l.amount, date = l.date, utcMillis = 0, payee = l.payee, categoryId = Analytics.OPENING) }
        }
    }

    /** The everyday money at the end of [p]. For the running period it is what is there now, the same figure Safe to spend starts from. */
    fun leftAt(p: Period): Long {
        val now = context.safe.input.atHand
        if (p.end >= today) return now
        val ids = accounts.filter { it.everyday }.associateBy { it.id }
        var out = now
        for (t in transactions) if (t.date > p.end && t.status == TxStatus.CLEARED && t.accountId in ids) out = MoneyMath.sub(out, context.toBase(t.accountId, t.amount))
        for (a in ids.values) if (a.openedOn?.let { it > p.end } == true) out = MoneyMath.sub(out, context.toBase(a.id, a.openingBalance))
        return out
    }

    /** The balance of an account at the end of each of the last [days] days, worked backwards from today. */
    fun balanceDays(id: Long, days: Int): List<Long> {
        val now = balances.firstOrNull { it.account.id == id } ?: return emptyList()
        val changes = HashMap<CalendarDate, Long>()
        for (t in transactions) if (t.accountId == id && t.status == TxStatus.CLEARED) changes[t.date] = (changes[t.date] ?: 0L) + t.amount
        val extra = assets[id]?.extra ?: 0L
        // Entries with a date in the future are part of today's balance already.
        var ledger = now.current - extra
        val out = ArrayList<Long>(days)
        for (i in 0 until days) {
            val day = today.plusDays(-i)
            out += ledger + if (i == 0) extra else extraOf(id, day)
            ledger -= changes[day] ?: 0L
        }
        return out.reversed()
    }

    /** Month-end net worth, oldest first. Prices of the past are taken from the recorded days. */
    fun worthHistory(months: Int = 60): List<Long> {
        val counted = assets.filterKeys { id -> account(id)?.includeInNetWorth == true }
        val extra = counted.entries.sumOf { (id, a) -> context.toBase(id, a.extra) }
        val l = NetWorth.history(context.netWorth - extra, accounts, transactions.filter { it.status == TxStatus.CLEARED }, today, months)
        val first = today.withDayClamped(1)
        return l.mapIndexed { i, v -> if (i == l.lastIndex) v + extra else first.plusMonths(i + 2 - l.size).plusDays(-1).let { end -> v + counted.keys.sumOf { context.toBase(it, extraOf(it, end)) } } }
    }

    private val parents: Map<Long, Long?> = categories.associate { it.id to it.parentId }
    private val byId: Map<Long, Category> = categories.associateBy { it.id }
    /** For every transfer the accounts it goes from and to. */
    private val routes: Map<String, Pair<Long?, Long?>> = HashMap<String, Pair<Long?, Long?>>().apply {
        for (t in transactions) t.transferGroup?.let { g -> val r = get(g); put(g, if (t.amount < 0) t.accountId to r?.second else r?.first to t.accountId) }
    }
    /** From where to where a transfer goes. */
    fun route(t: Transaction): Pair<Account?, Account?>? = t.transferGroup?.let(routes::get)?.let { (a, b) -> account(a) to account(b) }
    /** Currencies in use that have no exchange rate yet. */
    val missingRates: List<String> get() = context.missingRates
    val base: Currency get() = Currencies.of(settings.baseCurrency)
    val analytics: Analytics get() = context.analytics
    /** The account somebody pays from most of the time, judged by the last weeks. */
    val usualAccount: Long? by lazy { transactions.asSequence().filter { it.type == app.mizan.core.domain.TxType.EXPENSE }.take(60).groupingBy { it.accountId }.eachCount().filterKeys { id -> accounts.any { it.id == id && !it.archived } }.maxByOrNull { it.value }?.key }
    val activeAccounts: List<Account> get() = accounts.filter { !it.archived }
    val activeCategories: List<Category> get() = categories.filter { !it.archived }
    fun account(id: Long?): Account? = accounts.firstOrNull { it.id == id }
    /** The bucket an expense in this category is taken from. */
    fun bucketOf(categoryId: Long?): BucketBalance? = BucketMath.source(categoryId, parents, buckets.keys)?.let(buckets::get)
    fun category(id: Long?): Category? = if (id == Analytics.OPENING) analytics.category(id) else id?.let(byId::get)
}

private fun Map<CalendarDate, Long>.inside(p: Period): Long = MoneyMath.sum(filterKeys { it in p }.values)

private data class Ledger(val accounts: List<Account>, val balances: List<AccountBalance>, val categories: List<Category>, val tags: List<Tag>, val transactions: List<Transaction>)
private data class Plans(val goals: List<Goal>, val debts: List<Debt>, val recurring: List<RecurringItem>, val ious: List<Iou>, val shortcuts: List<QuickShortcut>)
private data class Promised(val installments: List<Installment>, val circles: List<SavingsCircle>, val outings: List<Outing>, val subscriptions: Map<Long, SubscriptionInfo>, val prices: Map<Long, List<BillPrice>>)
private data class Loans(val payments: List<app.mizan.core.domain.DebtPayment>, val parts: List<EntryLinkEntity>)
private data class Divided(val allocations: List<Allocation>, val contributions: List<GoalContribution>, val holdings: List<Holding>, val days: List<AssetDayEntity>)

/** An account that arrived without its day, from an older version on another phone, counts since its first entry. */
private fun dated(l: Ledger): Ledger = if (l.accounts.none { it.openedOn == null }) l else l.copy(accounts = l.accounts.map { a -> if (a.openedOn != null) a else a.copy(openedOn = l.transactions.filter { it.accountId == a.id }.minOfOrNull { it.date }?.let { minOf(it, Clock.today()) } ?: Clock.today()) })

/** The last salary: an entry of that category, or the payday sheet, whatever category was used there. */
private fun salaryDay(l: List<Transaction>, categories: List<Category>, s: AppSettings, today: CalendarDate): CalendarDate? =
    maxOf(Payday.lastSalary(l, categories, today)?.epochDay ?: 0L, s.lastPayday).takeIf { it > 0 }?.let(::CalendarDate)

class FinanceStore(
    private val ledger: LedgerRepository,
    private val planning: PlanningRepository,
    private val divided: BucketRepository,
    private val fx: FxRepository,
    wealth: RoomWealthRepository,
    together: RoomTogetherRepository,
    bills: RoomPlanningRepository,
    settings: SettingsStore,
    loans: DebtRepository,
    scope: CoroutineScope,
) {
    /** Emits again after midnight, so "today" is never stale. */
    private val today: Flow<CalendarDate> = flow {
        while (true) {
            emit(Clock.today())
            delay(60_000)
        }
    }.distinctUntilChanged()

    private val ledgerFlow = combine(ledger.accounts(), ledger.balances(), ledger.categories(), ledger.tags(), ledger.transactions(), ::Ledger).map(::dated)
    private val plans = combine(planning.goals(), planning.debts(), planning.recurring(), planning.ious(), planning.shortcuts(), ::Plans)
    private val promised = combine(together.installments, together.circles, together.outings, bills.subscriptionInfo(), bills.billPrices(), ::Promised)
    private val paid = combine(loans.payments, together.payments, ::Loans)
    private val money = combine(divided.allocations(), divided.goalContributions(), wealth.holdings(), wealth.days(), ::Divided)

    val state: StateFlow<FinanceState?> = combine(settings.settings, today) { s, d -> s to d }
        .distinctUntilChanged()
        .flatMapLatest { (s, day) ->
            val period = s.cycle.periodContaining(day)
            combine(ledgerFlow, plans, combine(planning.budgets(), planning.budgetAdjustments(), combine(promised, paid, ::Pair), ::Triple), money, fx.quotes()) { ledgerNow, own, (budgets, adjustments, shared), m, quotes ->
                val (rawInstallments, rawCircles, outings, subscriptions, prices) = shared.first
                // Bills that cost something else every time count with what they usually cost.
                // What was agreed on in another currency costs what it costs at today's rate.
                val near = HashMap<Pair<String, String>, Long?>()
                suspend fun now(x: app.mizan.core.domain.Foreign, account: Long): Long? { val to = ledgerNow.accounts.firstOrNull { it.id == account }?.currency ?: return null; return if (to == x.currency) x.amount else near.getOrPut(x.currency to to) { fx.rough(x.currency, to) }?.let { Fx.convert(x.amount, Currencies.of(x.currency), Currencies.of(to), it) } }
                val installments = rawInstallments.map { x -> x.foreign?.let { now(it, x.accountId) }?.let { x.copy(total = it) } ?: x }
                val circles = rawCircles.map { x -> x.foreign?.let { now(it, x.accountId) }?.let { x.copy(share = it) } ?: x }
                val bills = own.recurring.map { x -> x.foreign?.let { now(it, x.accountId) }?.let { x.copy(amount = it, typed = x.amount) } ?: if (x.averaging == app.mizan.core.domain.Averaging.FIXED) x else x.copy(amount = app.mizan.core.domain.BillGuess.amount(x, ledgerNow.transactions, day), typed = x.amount) }
                val goals = own.goals.map { g -> g.foreign?.let { f -> if (f.currency == s.baseCurrency) f.amount else near.getOrPut(f.currency to s.baseCurrency) { fx.rough(f.currency, s.baseCurrency) }?.let { Fx.convert(f.amount, Currencies.of(f.currency), Currencies.of(s.baseCurrency), it) } }?.let { g.copy(target = it) } ?: g }
                val owed = own.debts.map { d -> if (d.currency.isEmpty() || d.currency == s.baseCurrency) d else near.getOrPut(d.currency to s.baseCurrency) { fx.rough(d.currency, s.baseCurrency) }?.let { d.inBase(Currencies.of(s.baseCurrency), it) } ?: d }
                val spending = ledgerNow.transactions.firstOrNull { t -> t.type == TxType.EXPENSE && ledgerNow.accounts.any { it.id == t.accountId && !it.archived && it.type.liquid && !it.savings } }?.accountId ?: ledgerNow.accounts.firstOrNull { !it.archived && it.type.liquid && !it.savings }?.id
                val back = ledgerNow.accounts.associate { a -> a.id to if (a.currency == s.baseCurrency) null else near.getOrPut(s.baseCurrency to a.currency) { fx.rough(s.baseCurrency, a.currency) } }
                val p = own.copy(goals = goals, debts = owed.filter { !it.lent }, recurring = bills + Commitments.scheduled(installments, circles, SavingsAnalytics.category(ledgerNow.categories)?.id, day, owed.filter { it.accountId == null }, spending, ledgerNow.categories.firstOrNull { !it.archived && it.parentId == null && it.name == "Debt payments" }?.id) { a, v -> back[a]?.let { r -> Fx.convert(v, Currencies.of(s.baseCurrency), Currencies.of(ledgerNow.accounts.first { it.id == a }.currency), r) } ?: v })
                val pairs = (ledgerNow.accounts.map { it.currency } + m.holdings.map { it.priceCurrency } + s.baseCurrency).distinct()
                val cross = if (m.holdings.isEmpty()) emptyMap() else pairs.flatMap { a -> pairs.filter { it != a }.map { b -> (a to b) to fx.rough(a, b) } }.toMap()
                val assets = Wealth.value(m.holdings, ledgerNow.accounts, s.baseCurrency) { a, b -> cross[a to b] }
                val l = if (assets.isEmpty()) ledgerNow else ledgerNow.copy(balances = ledgerNow.balances.map { b ->
                    val extra = assets[b.account.id]?.extra ?: return@map b
                    val more = if (b.account.currency == s.baseCurrency) extra else fx.rough(b.account.currency, s.baseCurrency)?.let { Fx.convert(extra, Currencies.of(b.account.currency), Currencies.of(s.baseCurrency), it) } ?: 0L
                    b.copy(current = b.current + extra, projected = b.projected + extra, base = b.base + more)
                })
                val rates = l.accounts.map { it.currency }.distinct().associateWith { fx.rough(it, s.baseCurrency) }
                val byAccount = l.accounts.associateBy { it.id }
                val toBase: (Long, Long) -> Long = { accountId, amount ->
                    val currency = byAccount[accountId]?.currency ?: s.baseCurrency
                    rates[currency]?.let { Fx.convert(amount, Currencies.of(currency), Currencies.of(s.baseCurrency), it) } ?: 0L
                }
                val movedDays = SavingsAnalytics.movedPerDay(l.accounts, l.transactions, p.goals, m.contributions)
                val analytics = Analytics(l.accounts, l.categories, l.transactions, movedDays, toBase)
                val saving = SavingsAnalytics.category(l.categories)?.id
                // The expected income does not depend on the limits, so it is known before them. Only percentages need it.
                val lastSalary = salaryDay(l.transactions, l.categories, s, day)
                val nextSalary = SalaryDay.next(s.cycle, CalendarDate(s.nextSalaryPromptDate).takeIf { s.nextSalaryPromptDate > 0 }, lastSalary, day)
                // One figure for the money that is there. Home, the widgets, the watch and the assistant all start from it.
                val atHand = l.balances.filter { it.account.everyday }.sumOf { it.base }
                val funds = p.goals.filter { it.kind == app.mizan.core.domain.GoalKind.SINKING_FUND }.map { it.id }.toSet()
                val funded = m.contributions.filter { it.goalId in funds && it.date in period }.sumOf { it.amount }
                val income = if (budgets.none { it.shareBps != null }) 0L else BudgetPlanner.incomeFor(SafeToSpendPlanner.compute(analytics, l.accounts, p.recurring, p.goals, period, day, toBase = toBase).input.income, analytics, day)
                val views = budgets.map { b -> BudgetPlanner.view(b, analytics, s.cycle, period, day, adjustments[b.id].orEmpty(), if (saving != null && saving in b.categoryIds) movedDays::inside else null, income) }.sortedByDescending { BudgetMath.urgency(it.status) }
                // Entries under the savings category are spending already, so only the rest of the plan is still to be put aside.
                val savingsPlan = views.firstOrNull { it.budget.categoryIds == listOfNotNull(saving) && saving != null }?.let { maxOf(0L, it.budget.limit - analytics.spendIn(period, it.budget.categoryIds)) } ?: 0L
                val first = m.allocations.minOfOrNull { it.periodStart }
                // Only as far back as money can roll over from.
                val periods = if (first == null) emptyList() else generateSequence(period, s.cycle::previous).take(MAX_CARRY).takeWhile { it.start >= first || it == period }.toList().reversed()
                val buckets = if (periods.isEmpty()) emptyMap() else BucketMath.balances(m.allocations, periods, l.categories.associate { it.id to it.parentId }) { q ->
                    analytics.linesIn(q).filter { !it.isIncome }.groupBy { it.categoryId }.mapValues { (_, x) -> x.sumOf { it.spend } }
                }
                // A debt that follows an account is as large as that account says today.
                val debts = p.debts.map { d -> l.balances.firstOrNull { it.account.id == d.accountId }?.let { b -> val owed = maxOf(0L, -b.base); d.copy(balance = owed, original = maxOf(d.original, owed, if (b.base == b.current) -b.account.openingBalance else 0L)) } ?: d }
                // What went back to somebody, in the main currency. An entry counts with the rate it was written down at.
                val entries = l.transactions.associateBy { it.id }
                val returned = shared.second.payments.mapNotNull { x ->
                    val d = own.debts.firstOrNull { it.id == x.debtId }?.takeIf { !it.lent && !x.opening } ?: return@mapNotNull null
                    val t = x.transactionId?.let { entries[it] ?: return@mapNotNull null }
                    PaidBack(x.date, if (t != null) MoneyMath.abs(t.baseAmount) else if (d.currency.isEmpty() || d.currency == s.baseCurrency) x.amount else near[d.currency to s.baseCurrency]?.let { Fx.convert(x.amount, Currencies.of(d.currency), Currencies.of(s.baseCurrency), it) } ?: return@mapNotNull null, t?.id)
                } + shared.second.parts.mapNotNull { x -> entries[x.transactionId]?.let { PaidBack(it.date, MoneyMath.abs(it.baseAmount), it.id, installment = true) } }
                FinanceState(
                    s, day, l.accounts, l.balances, l.categories, l.tags, l.transactions,
                    FinanceContext(
                        day, period, s.cycle, s.baseCurrency, analytics, l.transactions, l.balances, views, p.goals, debts, p.recurring,
                        SafeToSpendPlanner.compute(analytics, l.accounts, p.recurring, p.goals, period, day, savingsPlan, movedDays.inside(period) - funded, toBase, atHand, nextSalary, funded, SavingsAnalytics.promised(l.accounts, p.goals, m.contributions)),
                        l.categories, s.runwayMonths, toBase, s.firstWeekday, rates.filter { (code, rate) -> rate == null || code != s.baseCurrency && quotes.none { it.base == code || it.quote == code } }.keys.toList(), p.ious.filter { it.settledOn == null }, assets, Clock.offset(),
                        lent = owed.filter { it.lent }, installments = installments, paidBack = returned,
                    ),
                    buckets, BucketMath.undivided(atHand, buckets.values), m.contributions, quotes, m.days.groupBy { it.accountId }.mapValues { (_, x) -> x.map { it.day to it.value } }, adjustments, movedDays, p.shortcuts, installments, circles, outings, subscriptions, prices, own.debts.map { d -> if (d.accountId == null) d else debts.firstOrNull { it.id == d.id }?.copy(own = null) ?: d }, shared.second.payments, shared.second.parts,
                )
            }
        }
        // Imports touch many tables at once; settle before recomputing.
        .debounce(40)
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    private companion object { const val MAX_CARRY = 36 }

    suspend fun current(): FinanceState = state.map { it }.first { it != null }!!
}
