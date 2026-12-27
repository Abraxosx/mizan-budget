package app.mizan.budget

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.Clock
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.StartupGate
import app.mizan.budget.platform.BillsWidget
import app.mizan.budget.platform.BudgetsWidget
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.TxType
import app.mizan.core.math.Frequency
import app.mizan.core.math.Recurrence
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetTest {
    private lateinit var db: MizanDatabase
    private lateinit var settings: SettingsStore

    @Before
    fun start() {
        db = inMemoryDatabase()
        val koin = startKoin { androidContext(testContext()); modules(appModule, module { single { db }; single { StartupGate(get(), { db }, {}) } }) }.koin
        settings = koin.get()
        runBlocking {
            koin.get<StartupGate>().open()
            settings.clear()
            settings.update { it.copy(onboarded = true) }
            val ledger = koin.get<RoomLedgerRepository>()
            val planning = koin.get<RoomPlanningRepository>()
            val cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 500_000))
            val food = ledger.saveCategory(Category(name = "Groceries", kind = CategoryKind.EXPENSE))
            ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = cash, amount = 90_000, date = Clock.today(), utcMillis = Clock.now(), categoryId = food))
            planning.saveBudget(Budget(name = "Groceries", categoryIds = listOf(food), limit = 100_000, startDate = Clock.today().withDayClamped(1)))
            val due = Clock.today().plusDays(3)
            planning.saveRecurring(RecurringItem(name = "Generator", type = TxType.EXPENSE, amount = 60_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, due), nextDate = due))
        }
    }

    @After
    fun stop() { stopKoin(); db.close() }

    private fun shown(widget: GlanceAppWidget): String {
        val views = runBlocking { widget.compose(testContext(), size = DpSize(300.dp, 200.dp)) }
        val out = ArrayList<String>()
        fun walk(v: View) { if (v is TextView) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(views.apply(testContext(), FrameLayout(testContext())))
        return out.joinToString("|")
    }

    @Test
    fun widgetsShowWhatIsLeftAndWhatIsDue() {
        val budgets = shown(BudgetsWidget())
        assertTrue("Groceries" in budgets && "10,000" in budgets, budgets)
        val bills = shown(BillsWidget())
        assertTrue("Generator" in bills && "60,000" in bills, bills)
    }

    @Test
    fun aLockedAppKeepsItsWidgetsShut() {
        runBlocking { settings.update { it.copy(pinHash = "x") } }
        for (w in listOf(BudgetsWidget(), BillsWidget())) shown(w).let { assertTrue("10,000" !in it && "60,000" !in it && "Generator" !in it, it) }
    }
}
