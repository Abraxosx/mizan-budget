package app.mizan.budget

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.compose
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.StartupGate
import app.mizan.budget.platform.SafeToSpendWidget
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.screens.allowanceText
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.domain.ReportTable
import app.mizan.core.domain.SpendingReport
import app.mizan.core.domain.TxType
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Money is money: typed as what is in the wallet, or written down as income, it is the same figure in every corner of the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OneBalanceTest {
    private lateinit var db: MizanDatabase
    private lateinit var koin: Koin
    private val ledger get() = koin.get<RoomLedgerRepository>()

    @Before
    fun start() {
        db = inMemoryDatabase()
        koin = startKoin { androidContext(testContext()); modules(appModule, module { single { db }; single { StartupGate(get(), { db }, {}) } }) }.koin
        runBlocking { koin.get<StartupGate>().open(); koin.get<SettingsStore>().let { it.clear(); it.update { s -> s.copy(onboarded = true) } } }
    }

    @After
    fun stop() { stopKoin(); db.close() }

    private fun state(ready: (FinanceState) -> Boolean): FinanceState = runBlocking { withTimeout(30_000) { koin.get<FinanceStore>().state.first { it != null && ready(it) }!! } }

    private fun widget(): String {
        val out = ArrayList<String>()
        fun walk(v: View) { if (v is TextView) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(runBlocking { SafeToSpendWidget().compose(testContext(), size = DpSize(300.dp, 200.dp)) }.apply(testContext(), FrameLayout(testContext())))
        return out.joinToString("|")
    }

    /** Every figure somebody can see, from one state of the app. */
    private fun everywhere(s: FinanceState): Map<String, Any?> {
        val p = s.context.period; val f = Formatter(Strings.load(testContext(), "en"), s.settings)
        val report = SpendingReport.build(s.analytics, p, true, s.today)
        return linkedMapOf(
            "accounts" to s.balances.sumOf { it.base }, "net worth" to s.context.netWorth, "safe to spend" to s.context.safe.total, "a day" to s.context.safe.dailyAllowance, "words" to allowanceText(s, f),
            "income" to s.analytics.income(p), "remaining" to s.leftAt(p), "expenses" to s.analytics.spend(p), "insights by category" to s.analytics.byCategory(p, income = true).sumOf { it.total },
            "money flow" to s.analytics.sankey(p).total, "report" to report.total, "report entries" to report.records(s.transactions + s.starting, null, true).size, "table" to ReportTable.build(s.analytics, listOf(p), true).total,
            "divide" to s.planIncome, "widget" to widget(),
            "assistant" to Copilot(KnowledgeBase(emptyList())).answer("how much can i spend", s.context).messages,
        )
    }

    private fun check(figures: Map<String, Any?>, amount: Long) {
        for (k in listOf("accounts", "net worth", "safe to spend", "remaining")) assertEquals(amount, figures[k], k)
        assertTrue(Formatter(Strings.load(testContext(), "en"), koin.get<FinanceStore>().state.value!!.settings).money(amount) in "${figures["widget"]}", "${figures["widget"]}")
    }

    @Test
    fun aStartingBalanceAndAnIncomeAreTheSameMoney() = runBlocking<Unit> {
        val gift = ledger.saveCategory(Category(name = "Other income", kind = CategoryKind.INCOME))
        val food = ledger.saveCategory(Category(name = "Food", kind = CategoryKind.EXPENSE))
        val typed = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 500_000))
        val opened = everywhere(state { it.balances.any { b -> b.base == 500_000L } })
        check(opened, 500_000); assertEquals(500_000L, opened["income"]); assertEquals(500_000L, opened["report"]); assertEquals(500_000L, opened["insights by category"])

        // The same amount as an entry of an empty wallet.
        ledger.saveAccount(ledger.accounts().first().single().copy(openingBalance = 0))
        state { it.balances.all { b -> b.base == 0L } && it.context.safe.total == 0L && it.analytics.income(it.context.period) == 0L }
        val id = ledger.save(EntryDraft(type = TxType.INCOME, accountId = typed, amount = 500_000, date = Clock.today(), utcMillis = Clock.now(), categoryId = gift))
        val written = everywhere(state { it.balances.any { b -> b.base == 500_000L } })
        assertEquals(opened, written)

        // Changed, spent from, deleted: every place follows at once.
        ledger.save(EntryDraft(id = id, type = TxType.INCOME, accountId = typed, amount = 300_000, date = Clock.today(), utcMillis = Clock.now(), categoryId = gift))
        check(everywhere(state { it.balances.any { b -> b.base == 300_000L } }), 300_000)
        ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = typed, amount = 50_000, date = Clock.today(), utcMillis = Clock.now(), categoryId = food))
        check(everywhere(state { it.balances.any { b -> b.base == 250_000L } }), 250_000)
        ledger.moveToTrash(app.mizan.core.data.TrashKind.ACCOUNT, typed)
        val gone = state { it.accounts.isEmpty() }
        assertEquals(0L, gone.context.safe.total); assertEquals(0L, gone.context.netWorth)
    }

    /** Left over from last month there is no income this month, and still money to spend. */
    @Test
    fun moneyFromBeforeIsStillThere() = runBlocking<Unit> {
        ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 800_000, openedOn = Clock.today().plusDays(-45)))
        val s = state { it.balances.isNotEmpty() }
        assertEquals(0L, s.analytics.income(s.context.period)); check(everywhere(s), 800_000)
        val before = s.context.cycle.previous(s.context.period)
        assertEquals(800_000L, s.leftAt(before)); assertEquals(0L, s.leftAt(s.context.cycle.previous(s.context.cycle.previous(before))))
    }

    /** A wallet in dollars counted as nothing until a rate was downloaded. */
    @Test
    fun anotherCurrencyIsNeverNothing() = runBlocking<Unit> {
        ledger.saveAccount(Account(name = "Dollars", type = AccountType.CASH, currency = "USD", openingBalance = 100_00))
        val s = state { it.balances.isNotEmpty() }
        assertTrue(s.context.safe.total > 100_000, "${s.context.safe.total}"); assertEquals(s.context.netWorth, s.context.safe.total); assertEquals(s.context.safe.total, s.analytics.income(s.context.period))
        assertEquals(listOf("USD"), s.missingRates)
    }

    @Test
    fun savingsAndWhatIsLeftOutStayOut() = runBlocking<Unit> {
        ledger.saveAccounts(listOf(
            Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 100_000), Account(name = "Savings", type = AccountType.SAVINGS, currency = "IQD", openingBalance = 700_000),
            Account(name = "Not mine", type = AccountType.BANK, currency = "IQD", openingBalance = 40_000, includeInSafeToSpend = false, includeInStats = false),
        ))
        val s = state { it.balances.size == 3 }
        assertEquals(840_000L, s.context.netWorth); assertEquals(100_000L, s.context.safe.total); assertEquals(100_000L, s.analytics.income(s.context.period)); assertEquals(100_000L, s.leftAt(s.context.period))
    }
}
