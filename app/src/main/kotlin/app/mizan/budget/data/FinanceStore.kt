package app.mizan.budget.data

import androidx.compose.runtime.Immutable
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerRepository
import app.mizan.core.data.PlanningRepository
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountBalance
import app.mizan.core.domain.Analytics
import app.mizan.core.domain.BudgetPlanner
import app.mizan.core.domain.Category
import app.mizan.core.domain.Debt
import app.mizan.core.domain.FinanceContext
import app.mizan.core.domain.Goal
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.SafeToSpendPlanner
import app.mizan.core.domain.Tag
import app.mizan.core.domain.Transaction
import app.mizan.core.math.BudgetMath
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Currency
import app.mizan.core.math.Fx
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
    fun today(): CalendarDate = now().let { CalendarDate.fromUtcMillis(it, offset(it)) }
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
    /** Currencies in use that have no exchange rate yet. */
    val missingRates: List<String>,
) {
    val base: Currency get() = Currencies.of(settings.baseCurrency)
    val analytics: Analytics get() = context.analytics
    val activeAccounts: List<Account> get() = accounts.filter { !it.archived }
    val activeCategories: List<Category> get() = categories.filter { !it.archived }
    fun account(id: Long?): Account? = accounts.firstOrNull { it.id == id }
    fun category(id: Long?): Category? = categories.firstOrNull { it.id == id }
}

private data class Ledger(val accounts: List<Account>, val balances: List<AccountBalance>, val categories: List<Category>, val tags: List<Tag>, val transactions: List<Transaction>)
private data class Plans(val goals: List<Goal>, val debts: List<Debt>, val recurring: List<RecurringItem>)

class FinanceStore(
    private val ledger: LedgerRepository,
    private val planning: PlanningRepository,
    private val fx: FxRepository,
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
    private val plans = combine(planning.goals(), planning.debts(), planning.recurring(), ::Plans)

    val state: StateFlow<FinanceState?> = combine(settings.settings, today) { s, d -> s to d }
        .distinctUntilChanged()
        .flatMapLatest { (s, day) ->
            val period = s.cycle.periodContaining(day)
            combine(ledgerFlow, plans, planning.budgets(), planning.budgetAdjustments(period.start), fx.quotes()) { l, p, budgets, adjustments, _ ->
                val rates = l.accounts.map { it.currency }.distinct().associateWith { fx.rate(it, s.baseCurrency) }
                val byAccount = l.accounts.associateBy { it.id }
                val toBase: (Long, Long) -> Long = { accountId, amount ->
                    val currency = byAccount[accountId]?.currency ?: s.baseCurrency
                    rates[currency]?.let { Fx.convert(amount, Currencies.of(currency), Currencies.of(s.baseCurrency), it) } ?: 0L
                }
                val analytics = Analytics(l.accounts, l.categories, l.transactions)
                val views = budgets.map { BudgetPlanner.view(it, analytics, s.cycle, period, day, adjustments[it.id] ?: 0L) }.sortedByDescending { BudgetMath.urgency(it.status) }
                FinanceState(
                    s, day, l.accounts, l.balances, l.categories, l.tags, l.transactions,
                    FinanceContext(
                        day, period, s.cycle, s.baseCurrency, analytics, l.transactions, l.balances, views, p.goals, p.debts, p.recurring,
                        SafeToSpendPlanner.compute(analytics, l.accounts, p.recurring, p.goals, period, day, toBase),
                        l.categories, s.runwayMonths, toBase,
                    ),
                    rates.filterValues { it == null }.keys.toList(),
                )
            }
        }
        // Imports touch many tables at once; settle before recomputing.
        .debounce(40)
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun current(): FinanceState = state.map { it }.first { it != null }!!
}
