package app.mizan.budget

import app.mizan.budget.data.AppSettings
import app.mizan.budget.ui.screens.homeWidgets
import app.mizan.budget.ui.barOf
import app.mizan.budget.ui.barPlaces
import app.mizan.core.theme.Themes
import app.mizan.core.domain.ReadyCategories
import app.mizan.core.domain.Named
import app.mizan.core.domain.HomeState
import app.mizan.core.domain.AppState
import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkManager
import app.mizan.budget.data.ChangeExecutor
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.LoggedLine
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomShoppingRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.ThemeMode
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.MizanNavigation
import app.mizan.budget.ui.Strings
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.AnswerChart
import app.mizan.core.domain.Commands
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.Starter
import app.mizan.core.domain.StarterTemplate
import app.mizan.core.domain.TxType
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.Frequency
import app.mizan.core.math.Recurrence
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From a sentence to the database and back: what was asked for is what is stored, and Undo leaves nothing behind. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AssistantEditTest {
    private lateinit var db: MizanDatabase
    private lateinit var app: KoinApplication
    private lateinit var ledger: RoomLedgerRepository
    private lateinit var planning: RoomPlanningRepository
    private lateinit var shopping: RoomShoppingRepository
    private lateinit var settings: SettingsStore
    private lateinit var store: FinanceStore
    private lateinit var desk: ChangeExecutor
    private lateinit var copilot: Copilot
    private var ids = emptyMap<String, Long>()

    @Before
    fun start() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(testContext(), Configuration.Builder().build())
        db = inMemoryDatabase()
        app = koinApplication { androidContext(testContext()); modules(appModule, module { single { db } }) }
        val k = app.koin
        ledger = k.get(); planning = k.get(); shopping = k.get(); settings = k.get(); store = k.get(); desk = k.get(); copilot = k.get()
        runBlocking {
            settings.clear()
            settings.update { it.copy(onboarded = true, cycle = BudgetCycle.EveryDays(Clock.today().plusDays(-20), 30)) }
            val cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 1_000_000))
            ledger.saveAccount(Account(name = "Savings box", type = AccountType.SAVINGS, currency = "IQD"))
            ledger.addCategories(Starter.setup(StarterTemplate.FIFTY_THIRTY_TWENTY).categories)
            ids = ledger.categories().first().sortedBy { it.parentId == null }.associate { it.name to it.id }
            val now = Clock.now(); val today = Clock.today()
            fun entry(name: String, amount: Long, ago: Int, category: String, note: String = "") = EntryDraft(type = if (category == "Salary") TxType.INCOME else TxType.EXPENSE, accountId = cash, amount = amount, date = today.plusDays(-ago), utcMillis = now - ago * 86_400_000L, categoryId = ids.getValue(category), payee = name, note = note)
            ledger.saveAll(listOf(entry("Company", 1_000_000, 10, "Salary"), entry("Corner Cafe", 3_500, 1, "Coffee"), entry("Noori Food", 7_000, 2, "Dining", "with friends"), entry("Company", 1_000_000, 40, "Salary"), entry("Market", 300_000, 41, "Groceries")))
            planning.setLimits(mapOf(ids.getValue("Transport") to 150_000L, ids.getValue("Entertainment") to 120_000L), today.plusDays(-20))
            planning.saveShortcut(QuickShortcut(name = "Noori Food", type = TxType.EXPENSE, amount = 7_000, accountId = cash, categoryId = ids["Dining"], payee = "Noori Food"))
            planning.saveRecurring(RecurringItem(name = "Rent", type = TxType.EXPENSE, amount = 400_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, today.plusDays(9)), nextDate = today.plusDays(9)))
            planning.saveGoal(Goal(name = "Vacation", kind = GoalKind.SAVINGS, target = 900_000))
            val list = shopping.saveList(ShoppingList(name = "Bazaar"))
            shopping.saveItem(ShoppingItem(listId = list, name = "Tomatoes"))
        }
    }

    @After
    fun stop() { app.koin.get<CoroutineScope>().cancel(); app.close(); db.close() }

    private suspend fun until(ready: (FinanceState) -> Boolean): FinanceState = withTimeout(10_000) { store.state.first { it != null && ready(it) }!! }
    private suspend fun read(q: String, s: FinanceState): Commands.Plan? = copilot.commands.read(q, s.context, desk.records(s, arrangement(s)), null, desk.figures(q, s), desk.entries(q, s))
    private fun arrangement(s: FinanceState): AppState {
        fun home(x: AppSettings) = HomeState(x.homeCards.map { it.name }, x.hiddenCards.map { it.name }.toSet())
        return AppState(
            barPlaces.flatMap { it.second }.map { Named(it.route, it.name) }, barOf(s.settings), homeWidgets.map { Named(it.card.name, it.name) },
            home(s.settings), themes = Themes.all.map { Named(it.id, it.name) },
        )
    }
    private suspend fun does(q: String): String {
        // One request after the other, as fast as nobody types: the figures have to settle in between.
        delay(400)
        val s = until { it.transactions.isNotEmpty() && it.shortcuts.isNotEmpty() }
        val p = assertNotNull(read(q, s), q)
        assertEquals(emptyList(), p.problems, q); assertTrue(p.changes.isNotEmpty(), q)
        val f = Formatter(Strings.English, s.settings)
        val lines = (copilot.commands.answer(p, s.context).proposals.first() as app.mizan.core.domain.ActionProposal.Apply).lines
        return desk.apply(p.changes, lines.map { LoggedLine(f.plain(it.title), it.field, it.before?.let(f::plain).orEmpty(), it.after?.let(f::plain).orEmpty()) }, s)
    }
    private suspend fun limit(name: String) = planning.budgets().first().firstOrNull { it.categoryIds == listOf(ids.getValue(name)) }?.limit

    /** Everything a person could have changed, as text. */
    private suspend fun picture(): String = listOf(
        ledger.transactions().first().map { listOf(it.id, it.amount, it.baseAmount, it.payee, it.note, it.categoryId, it.accountId, it.date) }, planning.shortcuts().first(), planning.recurring().first(), ledger.categories().first(),
        planning.budgets().first().sortedBy { it.id }, planning.goals().first(), shopping.items().first(), ledger.accounts().first(), settings.now().copy(readyAsked = false), planning.ious().first(), planning.rules().first(), planning.planned().first(), shopping.lists().first(),
    ).joinToString("\n")

    @Test
    fun theOwnersSentencesReachTheDatabaseAndComeBack() = runBlocking {
        val before = picture()
        val first = does("Change my Noori Food shortcut to 8,000 IQD and add note 'lunch meal'")
        planning.shortcuts().first().single().let { assertEquals(8_000L to "lunch meal", it.amount to it.note) }
        val second = does("Edit yesterday's coffee expense note to 'with friends' and move it to Dining Out")
        ledger.transactions().first().first { it.payee == "Corner Cafe" }.let { assertEquals("with friends" to ids["Dining"], it.note to it.categoryId) }
        val third = does("Raise my Transportation limit to 18% and move 50,000 IQD from Entertainment to Savings")
        assertEquals(listOf(180_000L, 70_000L, 50_000L), listOf(limit("Transport"), limit("Entertainment"), limit("Savings")))
        val fourth = does("Update my recurring rent bill to 450,000, rename category Transport to \"Getting around\" and check off tomatoes on my Bazaar list")
        assertEquals(450_000, planning.recurring().first().single().amount); assertEquals(true, shopping.items().first().single().checked)
        assertEquals("Getting around", ledger.categories().first().first { it.id == ids["Transport"] }.name); assertEquals(true, planning.budgets().first().any { it.name == "Getting around" })
        val log = planning.changes().first()
        assertEquals(4, log.map { it.batch }.distinct().size); assertTrue(log.any { it.title == "Noori Food" && it.field == "Note" && it.oldValue == "" && it.newValue == "lunch meal" })
        for (batch in listOf(fourth, third, second, first)) desk.undo(batch)
        assertEquals(before, picture()); assertTrue(planning.changes().first().all { it.undone })
    }

    @Test
    fun moneyMovesAndRecordsComeAndGo() = runBlocking {
        val before = picture()
        val undo = listOf(
            does("transfer 50,000 from Cash to Savings box"), does("save 30,000 to my vacation goal"), does("add a shortcut Falafel 2,500 for Dining"), does("create a category called Pets under Groceries"),
            does("add milk and eggs to my bazaar list"), does("delete the last noori food expense"), does("switch to dark mode and hide my balances"), does("delete the vacation goal"), does("change the balance of my Cash account to 900,000"),
        )
        val s = until { x -> x.settings.theme == ThemeMode.DARK && x.balances.first { it.account.name == "Cash" }.current == 900_000L }
        assertEquals(50_000L, s.balances.first { it.account.name == "Savings box" }.current); assertEquals(true, s.settings.hideBalances); assertEquals(3, shopping.items().first().size); assertEquals(emptyList(), s.context.goals)
        undo.reversed().forEach { desk.undo(it) }
        assertEquals(before, picture()); assertEquals(true, ledger.checkIntegrity().clean)
    }

    /** Every tool that arranges the app or adds a record of another part, carried out for real and taken back. */
    @Test
    fun theAppItselfIsChangedAndComesBack() = runBlocking {
        val pets = ids.getValue("Pets"); ledger.setCategoryArchived(pets, true)
        settings.update { it.copy(theme = ThemeMode.LIGHT) }
        until { x -> x.category(pets)?.archived == true && x.settings.theme == ThemeMode.LIGHT }
        val before = picture(); val undo = ArrayList<String>()
        suspend fun run(q: String) { undo += does(q) }
        run("add all categories"); assertEquals(false, ledger.categories().first().first { it.id == pets }.archived); assertEquals(emptyList(), ReadyCategories.left(ledger.categories().first()))
        run("Add expense 7,000 IQD for Noori Food from Cash")
        ledger.transactions().first().first { it.amount == -7_000L && it.date == Clock.today() }.let { assertEquals("Noori Food" to ids["Dining"], it.payee to it.categoryId) }
        run("add 7,000 IQD expense"); assertEquals("", ledger.transactions().first().maxBy { it.id }.payee)
        run("add income 250,000 from Company"); ledger.transactions().first().maxBy { it.id }.let { assertEquals(TxType.INCOME to 250_000L, it.type to it.amount) }
        run("split 60,000 at Carrefour into 40,000 groceries and 20,000 dining"); ledger.transactions().first().maxBy { it.id }.let { t -> assertEquals(listOf(40_000L, 20_000L), t.splits.map { it.amount }); assertEquals("Carrefour", t.payee) }
        run("Put Reports and Insights on my bottom toolbar"); assertEquals("home,reports,insights,tools", settings.now().bottomTabs)
        run("Move Accounts to the bottom of Home"); run("Add Subscriptions widget to Home"); run("Hide Get Started")
        settings.now().let { s -> val shown = s.homeCards.filter { it !in s.hiddenCards }.map { it.name }; assertEquals("SUBSCRIPTIONS", shown.last()); assertEquals("ACCOUNTS", shown[shown.size - 2]); assertTrue("START" !in shown) }
        run("Switch to Pure AMOLED"); assertEquals(ThemeMode.OLED, settings.now().theme); run("Change my theme to Aurora Borealis"); settings.now().let { assertEquals(ThemeMode.DARK to "aurora_borealis", it.theme to it.look.dark) }
        run("Change Cash account color to emerald"); assertEquals(0xFF1F8A5F.toInt(), ledger.accounts().first().first { it.name == "Cash" }.color)
        run("Add category Beekeeping under Needs with limit 200,000 IQD"); val bees = ledger.categories().first().single { it.name == "Beekeeping" }; assertEquals(200_000L, planning.budgets().first().single { it.categoryIds == listOf(bees.id) }.limit)
        run("hide the category Shopping"); assertTrue(ledger.categories().first().filter { it.id == ids["Shopping"] || it.parentId == ids["Shopping"] }.all { it.archived })
        for (q in listOf("add an installment Samsung TV 900,000 in 6 months", "add a savings circle 100,000 with 10 people, my turn is 4", "create a group Erbil trip with Ali and Omar", "create a shopping list called Party", "add a loyalty card Carrefour 1234567890", "add PS5 700,000 to my wait list", "always put Bolt under Transport", "Ahmed owes me 20,000 for lunch", "set the dollar to 150,000", "I counted 45,000 in my cash", "divide my income 50/30/20")) run(q)
        assertEquals(45_000L, until { x -> x.balances.first { it.account.name == "Cash" }.current == 45_000L }.balances.first { it.account.name == "Cash" }.current)
        undo.reversed().forEach { desk.undo(it) }
        assertEquals(before, picture()); assertEquals(true, ledger.checkIntegrity().clean)
    }

    @Test
    fun allOrNothing() = runBlocking {
        val s = until { it.shortcuts.isNotEmpty() }
        val p = read("change my Noori Food shortcut to 8,000 and rename category Transport to \"Rides\"", s)!!
        // The category was changed elsewhere after the card was drawn.
        planning.changeCategory(ledger.categories().first().first { it.id == ids["Transport"] }.copy(name = "Taxis"))
        assertFailsWith<LedgerException> { desk.apply(p.changes, emptyList(), s) }
        assertEquals(7_000L, planning.shortcuts().first().single().amount); assertEquals(emptyList(), planning.changes().first())
    }

    @Test
    fun figuresAreReadLikeInTheForm() = runBlocking {
        val s = until { it.transactions.isNotEmpty() }
        suspend fun figures(q: String) = desk.figures(q, s)(q).map { it.amount }
        assertEquals(listOf(8_000L), figures("change it to 8,000 IQD")); assertEquals(listOf(8_000L), figures("change it to 8k"))
        assertEquals(emptyList(), figures("raise it to 18%")); assertEquals(emptyList(), figures("on the 5th")); assertEquals(emptyList(), figures("move it to 2026-12-05"))
    }

    @Test
    fun theSuggestedQuestionsWorkInBothLanguages() = runBlocking {
        for (language in listOf("en", "ar")) {
            val f = Formatter(Strings.load(testContext(), language), settings.now())
            copilot.shownName = { f.t(it) }
            val s = until { it.transactions.isNotEmpty() }
            val r = desk.records(s)
            suspend fun kind(q: String) = copilot.answer(f.t(q), s.context, records = r).chart?.kind
            assertEquals(AnswerChart.Kind.COMPARE, kind("Compare this month with last month"), language)
            for (q in listOf("Projection of my savings for 5 years", "Projection of my spending for 1 year", "Projection of my net worth for 5 years")) assertEquals(AnswerChart.Kind.BAND, kind(q), "$language $q")
            assertEquals(61, copilot.answer(f.t("Projection of my savings for 5 years"), s.context, records = r).chart!!.points.size, language)
            assertEquals(AnswerChart.Kind.PACE, kind("Burn-down pace of this month"), language)
            assertEquals(listOf("with friends"), copilot.answer(f.t("Show my notes"), s.context, records = r).entries.map { it.note }, language)
            assertEquals("You have no family space yet.", copilot.answer(f.t("Family spending by member and month"), s.context, records = r).messages[0].key, language)
            assertEquals(1, assertNotNull(read(f.t("Raise my Dining limit to 15%"), s), language).changes.size, language)
            // The chips under an answer have to work when they are tapped.
            ledger.setCategoryArchived(ids.getValue("Pets"), true); val now = until { x -> x.category(ids["Pets"])?.archived == true }
            for (q in listOf("Add all categories", "Add expense 7,000 for lunch", "Put Reports on the bottom bar", "Move Accounts to the top of Home", "Switch to Pure AMOLED")) {
                val p = assertNotNull(read(f.t(q), now), "$language $q")
                assertEquals(if (q.startsWith("Move")) 0 else 1, p.changes.size, "$language $q ${p.problems}")
            }
        }
    }

    @Test
    fun aTapOnABarOpensItsEntries() = runBlocking {
        val s = until { it.transactions.isNotEmpty() }
        val look = copilot.answer("bar chart of my spending by category", s.context).chart!!.points.first { it.label == "Dining" }.look!!
        val filter = MizanNavigation.filterFrom(MizanNavigation.routeFor(look))
        assertEquals(ids["Dining"], filter.categoryId); assertEquals(TxType.EXPENSE, filter.type); assertEquals(s.context.period, filter.period)
    }
}
