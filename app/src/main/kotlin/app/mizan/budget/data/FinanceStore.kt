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
import app.mizan.core.domain.Payday
import app.mizan.core.domain.PaydayPlan
import app.mizan.core.domain.PriceHike
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.SafeToSpendPlanner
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
) {
    /** Bills that got dearer lately: by a changed price, or by what was really paid. */
    val hikes: Map<Long, PriceHike> by lazy { context.recurring.filter { it.id > 0 && it.active && it.type == TxType.EXPENSE }.mapNotNull { r -> (BillInsight.hike(prices[r.id].orEmpty(), today) ?: BillInsight.paidMore(r, transactions, today))?.let { r.id to it } }.toMap() }
    /** What has to be paid within the next week. */
    val dueSoon: List<DueBill> by lazy { BillInsight.dueSoon(context.recurring, installments, circles, subscriptions, today, waiting = transactions) }
    fun payday(salary: Long? = null): PaydayPlan = Payday.plan(accounts, categories, transactions, context.recurring, installments, circles, context.budgets.map { it.budget }, savingsCategory?.id, context.period, today, salary)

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
    private fun savedFor(b: Budget): ((Period) -> Long)? = if (savingsCategory != null && savingsCategory.id in b.categoryIds) ::moved else null
    /** The monthly limit of one category alone. */
    fun limitOf(categoryId: Long?): Budget? = context.budgets.firstOrNull { it.budget.categoryIds.singleOrNull() == categoryId && categoryId != null }?.budget

    val assets: Map<Long, AssetSum> get() = context.assets

    private fun extraOf(id: Long, day: CalendarDate): Long = assetDays[id]?.lastOrNull { it.first <= day }?.second ?: 0L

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
    fun category(id: Long?): Category? = id?.let(byId::get)
}

private fun Map<CalendarDate, Long>.inside(p: Period): Long = MoneyMath.sum(filterKeys { it in p }.values)

private data class Ledger(val accounts: List<Account>, val balances: List<AccountBalance>, val categories: List<Category>, val tags: List<Tag>, val transactions: List<Transaction>)
private data class Plans(val goals: List<Goal>, val debts: List<Debt>, val recurring: List<RecurringItem>, val ious: List<Iou>, val shortcuts: List<QuickShortcut>)
private data class Promised(val installments: List<Installment>, val circles: List<SavingsCircle>, val outings: List<Outing>, val subscriptions: Map<Long, SubscriptionInfo>, val prices: Map<Long, List<BillPrice>>)
private data class Divided(val allocations: List<Allocation>, val contributions: List<GoalContribution>, val holdings: List<Holding>, val days: List<AssetDayEntity>)

class FinanceStore(
    private val ledger: LedgerRepository,
    private val planning: PlanningRepository,
    private val divided: BucketRepository,
    private val fx: FxRepository,
    wealth: RoomWealthRepository,
    together: RoomTogetherRepository,
    bills: RoomPlanningRepository,
    settings: SettingsStore,
    scope: CoroutineScope,
) {
    /** Emits again after midnight, so "today" is never stale. */
    private val today: Flow<CalendarDate> = flow {
        while (true) {
            emit(Clock.today())
            delay(60_000)
        }
    }.distinctUntilChanged()

    private val ledgerFlow = combine(ledger.accounts(), ledger.balances(), ledger.categories(), ledger.tags(), ledger.transactions(), ::Ledger)
    private val plans = combine(planning.goals(), planning.debts(), planning.recurring(), planning.ious(), planning.shortcuts(), ::Plans)
    private val promised = combine(together.installments, together.circles, together.outings, bills.subscriptionInfo(), bills.billPrices(), ::Promised)
    private val money = combine(divided.allocations(), divided.goalContributions(), wealth.holdings(), wealth.days(), ::Divided)

    val state: StateFlow<FinanceState?> = combine(settings.settings, today) { s, d -> s to d }
        .distinctUntilChanged()
        .flatMapLatest { (s, day) ->
            val period = s.cycle.periodContaining(day)
            combine(ledgerFlow, plans, combine(planning.budgets(), planning.budgetAdjustments(), promised, ::Triple), money, fx.quotes()) { ledgerNow, own, (budgets, adjustments, shared), m, quotes ->
                val (installments, circles, outings, subscriptions, prices) = shared
                // Bills that cost something else every time count with what they usually cost.
                val p = own.copy(recurring = own.recurring.map { x -> if (x.averaging == app.mizan.core.domain.Averaging.FIXED) x else x.copy(amount = app.mizan.core.domain.BillGuess.amount(x, ledgerNow.transactions, day)) } + Commitments.scheduled(installments, circles, SavingsAnalytics.category(ledgerNow.categories)?.id, day))
                val pairs = (ledgerNow.accounts.map { it.currency } + m.holdings.map { it.priceCurrency } + s.baseCurrency).distinct()
                val cross = if (m.holdings.isEmpty()) emptyMap() else pairs.flatMap { a -> pairs.filter { it != a }.map { b -> (a to b) to fx.rate(a, b) } }.toMap()
                val assets = Wealth.value(m.holdings, ledgerNow.accounts, s.baseCurrency) { a, b -> cross[a to b] }
                val l = if (assets.isEmpty()) ledgerNow else ledgerNow.copy(balances = ledgerNow.balances.map { b ->
                    val extra = assets[b.account.id]?.extra ?: return@map b
                    val more = if (b.account.currency == s.baseCurrency) extra else fx.rate(b.account.currency, s.baseCurrency)?.let { Fx.convert(extra, Currencies.of(b.account.currency), Currencies.of(s.baseCurrency), it) } ?: 0L
                    b.copy(current = b.current + extra, projected = b.projected + extra, base = b.base + more)
                })
                val rates = l.accounts.map { it.currency }.distinct().associateWith { fx.rate(it, s.baseCurrency) }
                val byAccount = l.accounts.associateBy { it.id }
                val toBase: (Long, Long) -> Long = { accountId, amount ->
                    val currency = byAccount[accountId]?.currency ?: s.baseCurrency
                    rates[currency]?.let { Fx.convert(amount, Currencies.of(currency), Currencies.of(s.baseCurrency), it) } ?: 0L
                }
                val analytics = Analytics(l.accounts, l.categories, l.transactions)
                val movedDays = SavingsAnalytics.movedPerDay(l.accounts, l.transactions, p.goals, m.contributions)
                val saving = SavingsAnalytics.category(l.categories)?.id
                // The expected income does not depend on the limits, so it is known before them. Only percentages need it.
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
                val atHand = l.balances.filter { it.account.type.liquid && it.account.includeInSafeToSpend && !it.account.archived && !it.account.savings }.sumOf { it.base }
                // A debt that follows an account is as large as that account says today.
                val debts = p.debts.map { d -> l.balances.firstOrNull { it.account.id == d.accountId }?.let { b -> val owed = maxOf(0L, -b.base); d.copy(balance = owed, original = maxOf(d.original, owed, if (b.base == b.current) -b.account.openingBalance else 0L)) } ?: d }
                FinanceState(
                    s, day, l.accounts, l.balances, l.categories, l.tags, l.transactions,
                    FinanceContext(
                        day, period, s.cycle, s.baseCurrency, analytics, l.transactions, l.balances, views, p.goals, debts, p.recurring,
                        SafeToSpendPlanner.compute(analytics, l.accounts, p.recurring, p.goals, period, day, savingsPlan, movedDays.inside(period), toBase),
                        l.categories, s.runwayMonths, toBase, s.firstWeekday, rates.filterValues { it == null }.keys.toList(), p.ious.filter { it.settledOn == null }, assets, Clock.offset(),
                    ),
                    buckets, BucketMath.undivided(atHand, buckets.values), m.contributions, quotes, m.days.groupBy { it.accountId }.mapValues { (_, x) -> x.map { it.day to it.value } }, adjustments, movedDays, p.shortcuts, installments, circles, outings, subscriptions, prices,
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
