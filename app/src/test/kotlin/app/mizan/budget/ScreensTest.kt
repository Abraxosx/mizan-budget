package app.mizan.budget

import app.mizan.budget.ui.screens.BottomBarScreen
import app.mizan.budget.ui.screens.HideCategories
import app.mizan.budget.ui.barOf
import app.mizan.core.domain.BottomTabs
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.ReadyCategories
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import app.mizan.budget.data.LooksRepository
import app.mizan.budget.data.Styled
import app.mizan.budget.ui.BottomBar
import app.mizan.budget.ui.look.AppearanceStudio
import app.mizan.budget.ui.look.LooksViewModel
import app.mizan.budget.ui.look.ThemeStudio
import app.mizan.core.theme.CardLook
import app.mizan.core.theme.Finish
import app.mizan.core.theme.IconStyle
import app.mizan.core.theme.ItemStyle
import app.mizan.core.theme.NavStyle
import app.mizan.core.theme.Themes
import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.work.Configuration
import androidx.work.WorkManager
import app.mizan.budget.account.AccountRepository
import app.mizan.budget.account.AccountService
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.ChangeLogEntity
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.FxRateEntity
import app.mizan.budget.data.HomeCard
import app.mizan.budget.data.LoyaltyCardEntity
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomBucketRepository
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomShoppingRepository
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.data.RoomWealthRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.ThemeMode
import app.mizan.budget.platform.AssetUpdater
import app.mizan.budget.platform.StreetRateCheck
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.HelpActions
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.LocalHelp
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanTheme
import app.mizan.budget.ui.ShortTour
import app.mizan.budget.ui.FullTour
import app.mizan.budget.ui.fullTour
import app.mizan.budget.ui.shortTour
import app.mizan.budget.ui.tourTexts
import app.mizan.budget.ui.UiMessage
import app.mizan.budget.ui.screens.ShareViewModel
import app.mizan.budget.ui.screens.AccountOrderScreen
import app.mizan.budget.ui.screens.AccountPage
import app.mizan.budget.ui.screens.AccountScreen
import app.mizan.budget.ui.screens.AccountViewModel
import app.mizan.budget.ui.screens.AccountsScreen
import app.mizan.budget.ui.screens.AlertsScreen
import app.mizan.budget.ui.screens.BudgetsScreen
import app.mizan.budget.ui.screens.CategoriesScreen
import app.mizan.budget.ui.screens.SalaryQuestion
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.click
import app.mizan.budget.ui.screens.settingPlaces
import app.mizan.budget.ui.screens.toolGroups
import app.mizan.budget.ui.screens.SubscriptionsScreen
import app.mizan.budget.ui.screens.CalculatorScreen
import app.mizan.budget.ui.screens.CardCode
import app.mizan.budget.ui.screens.CardsScreen
import app.mizan.budget.ui.screens.CashCheckScreen
import app.mizan.budget.ui.screens.ChangesScreen
import app.mizan.budget.ui.screens.CommitmentsScreen
import app.mizan.budget.ui.screens.DebtsScreen
import app.mizan.budget.ui.screens.CopilotScreen
import app.mizan.budget.ui.screens.CopilotViewModel
import app.mizan.budget.ui.screens.CrashQuestion
import app.mizan.budget.ui.screens.DivideScreen
import app.mizan.budget.ui.screens.DollarCard
import app.mizan.budget.ui.screens.EditHomeScreen
import app.mizan.budget.ui.screens.FamilyScreen
import app.mizan.budget.ui.screens.FamilyViewModel
import app.mizan.budget.ui.screens.HomeScreen
import app.mizan.budget.ui.screens.InsightsScreen
import app.mizan.budget.ui.screens.InvestmentsScreen
import app.mizan.budget.ui.screens.MonthCostScreen
import app.mizan.budget.ui.screens.OnboardingScreen
import app.mizan.budget.ui.screens.OutingScreen
import app.mizan.budget.ui.screens.OutingsScreen
import app.mizan.budget.ui.screens.OutlookScreen
import app.mizan.budget.ui.screens.PlanViewModel
import app.mizan.budget.ui.screens.QuickAddHost
import app.mizan.budget.ui.screens.QuickAddViewModel
import app.mizan.budget.ui.screens.RecordsScreen
import app.mizan.budget.ui.screens.RecurringScreen
import app.mizan.budget.ui.screens.ReportsScreen
import app.mizan.budget.ui.screens.SavingsScreen
import app.mizan.budget.ui.screens.SettingsScreen
import app.mizan.budget.ui.screens.SetupScreen
import app.mizan.budget.ui.screens.ShoppingListScreen
import app.mizan.budget.ui.screens.ShoppingViewModel
import app.mizan.budget.ui.screens.ShortcutsScreen
import app.mizan.budget.ui.screens.SplitGroupScreen
import app.mizan.budget.ui.screens.TogetherViewModel
import app.mizan.budget.ui.screens.ToolsHubScreen
import app.mizan.budget.ui.screens.ToolsViewModel
import app.mizan.budget.ui.screens.TransactionScreen
import app.mizan.budget.ui.screens.TransactionsScreen
import app.mizan.budget.ui.screens.TransactionsViewModel
import app.mizan.budget.ui.screens.WealthViewModel
import app.mizan.budget.ui.screens.YearPicture
import app.mizan.budget.ui.screens.YearScreen
import app.mizan.budget.ui.screens.homeWidgets
import app.mizan.budget.ui.screens.outingText
import app.mizan.core.data.FxRepository
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Installment
import app.mizan.core.domain.MonthCost
import app.mizan.core.domain.Outing
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.ReportTable
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.ShoppingUnit
import app.mizan.core.domain.SpendingReport
import app.mizan.core.domain.SplitCost
import app.mizan.core.domain.SplitGroup
import app.mizan.core.domain.Starter
import app.mizan.core.domain.StarterTemplate
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxSplit
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.domain.YearReview
import app.mizan.core.math.Allocation
import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.FamilyRole
import app.mizan.core.math.Frequency
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.ReportRange
import app.mizan.core.math.SavingsMath
import app.mizan.core.math.TimeRanges
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.compose.KoinIsolatedContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val WAIT = 20_000L
private const val DAY = 86_400_000L

/** Real screens, view models and repositories on an in-memory ledger; only the encrypted database is swapped. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: MizanDatabase
    private lateinit var application: KoinApplication
    private lateinit var settings: SettingsStore
    private lateinit var ledger: RoomLedgerRepository
    private lateinit var app: AppViewModel
    private lateinit var plan: PlanViewModel
    private lateinit var quick: QuickAddViewModel
    private lateinit var transactions: TransactionsViewModel
    private lateinit var tools: ToolsViewModel

    @Before
    fun start() {
        // ToolsViewModel reaches WorkManager through the optional language model.
        if (!WorkManager.isInitialized()) WorkManager.initialize(testContext(), Configuration.Builder().build())
        db = inMemoryDatabase()
        application = koinApplication {
            androidContext(testContext())
            modules(appModule, module { single { db } })
        }
        val koin = application.koin
        settings = koin.get()
        ledger = koin.get()
        val planning = koin.get<RoomPlanningRepository>()
        val fx = koin.get<RoomFxRepository>()
        runBlocking {
            settings.clear()
            settings.update {
                it.copy(onboarded = true, readyAsked = true, theme = ThemeMode.LIGHT, cycle = BudgetCycle.EveryDays(Clock.today().plusDays(-20), 30), seenVersion = BuildConfig.VERSION_CODE)
            }
            fill(planning, fx)
        }
        app = koin.get()
        plan = koin.get()
        quick = koin.get()
        transactions = koin.get()
        tools = koin.get()
    }

    @After
    fun stop() {
        val scopes = listOf<ViewModel>(app, plan, quick, transactions, tools).map { it.viewModelScope } + application.koin.get<CoroutineScope>()
        scopes.forEach { it.cancel() }
        rule.waitUntil(WAIT) { rule.waitForIdle(); scopes.all { it.coroutineContext.job.isCompleted } }
        application.close()
        db.close()
    }

    @Test
    fun home() {
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {} }
        sees("Safe to spend")
        waitFor(hasTestTag("pill_savings"))
        rule.onNodeWithTag("act_savings").assertDoesNotExist()
        inBothThemes("home")
        // The default is short. What is below comes from the catalog and is not there by itself.
        for (title in listOf("1-tap shortcuts", "Accounts", "Limits", "Recent")) scrollTo(title)
        rule.saveScreenshot("home_end_dark")
        rule.onNodeWithText("Spending pace").assertDoesNotExist()
        rule.onNodeWithText("Speed dial").assertDoesNotExist()
        rule.onNodeWithText("Coming up").assertDoesNotExist()
    }

    /** Ten accounts, large figures and a dozen widgets, in every look the app has. */
    @Test
    fun aFullHomeStaysReadable() {
        runBlocking {
            repeat(6) { ledger.saveAccount(Account(name = "Account number ${it + 1}", type = AccountType.BANK, currency = "IQD", openingBalance = 1_234_567_890L * (it + 1))) }
            settings.update { it.copy(hiddenCards = emptySet(), moreCards = setOf(HomeCard.HEATMAP, HomeCard.DEBTS, HomeCard.FLOW)) }
        }
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {} }
        sees("Safe to spend")
        fun look(name: String, change: (AppSettings) -> AppSettings) {
            runBlocking { settings.update(change) }
            rule.waitForIdle()
            rule.onNodeWithTag("home_cards").performScrollToIndex(0)
            rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.let { it.settings == runBlocking { settings.now() } && it.finance?.settings == it.settings } == true }
            rule.saveScreenshot(name)
        }
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.OLED)) for (small in listOf(false, true)) look("home_full_${mode.name.lowercase()}${if (small) "_compact" else ""}") { it.copy(theme = mode, compact = small) }
        look("home_full_hidden") { it.copy(theme = ThemeMode.LIGHT, compact = false, hideBalances = true) }
        look("home_full_arabic") { it.copy(hideBalances = false, language = "ar") }
        look("home_full_plain") { it.copy(language = "en") }
        // What is folded away opens with one tap and stays open.
        // Some widgets read their own tables and grow a moment later, which pushes the last row down again.
        rule.waitUntil(WAIT) { rule.onNodeWithTag("home_cards").performScrollToKey("more"); rule.waitForIdle(); rule.onAllNodesWithTag("home_more").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("home_more").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance?.settings?.moreOpen == true }
        rule.onNodeWithTag("home_cards").performScrollToKey(HomeCard.HEATMAP.name)
        rule.saveScreenshot("home_more_open")
        // Another month, and back.
        rule.onNodeWithTag("home_cards").performScrollToIndex(0)
        rule.onNodeWithTag("home_period").performClick()
        waitFor(hasTestTag("period_1"))
        rule.onNodeWithTag("period_1").performClick()
        sees("What remained")
        rule.saveScreenshot("home_earlier_period")
    }

    @Test
    fun everyWidgetHasTwoSizesAndNothingFailsWithoutData() {
        runBlocking { settings.update { it.copy(hiddenCards = emptySet()) } }
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {} }
        sees("Safe to spend")
        fun through(name: String) = homeWidgets.map { it.card }.sortedBy { c -> runBlocking { settings.now().homeCards }.indexOf(c) }.forEachIndexed { i, card ->
            // Notices are not on the page while there is nothing to say, and the first steps stand in for a few empty cards.
            val silent = setOf(HomeCard.ALERTS, HomeCard.CASH, HomeCard.TEMPLATES, HomeCard.CONSCIENCE, HomeCard.DISCOVER, HomeCard.DUE, HomeCard.CHECKIN, HomeCard.CHART) + if (name != "widgets_new") setOf(HomeCard.START) else setOf(HomeCard.SPEED, HomeCard.BUDGETS, HomeCard.UPCOMING, HomeCard.RECENT, HomeCard.NARRATIVE, HomeCard.RATE)
            if (card in silent) return@forEachIndexed
            rule.onNodeWithTag("home_cards").performScrollToKey(card.name)
            rule.waitForIdle()
            if (i % 3 == 0 || i == homeWidgets.lastIndex) rule.saveScreenshot("${name}_${i / 3}")
        }
        through("widgets")
        runBlocking { settings.update { s -> s.copy(compactCards = homeWidgets.filter { it.sizes }.map { it.card }.toSet()) } }
        rule.waitForIdle()
        through("widgets_compact")
        // A phone on its first day: each widget says what belongs in it.
        runBlocking(kotlinx.coroutines.Dispatchers.IO) { db.clearAllTables(); settings.update { it.copy(compactCards = emptySet()) } }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance?.transactions?.isEmpty() == true }
        through("widgets_new")
    }

    @Test
    fun homeIsEditedAndRemembersIt() {
        show { s -> EditHomeScreen(s.settings, app) {} }
        waitFor(hasTestTag("widget_SAFE"))
        inBothThemes("edit_home")
        fun now() = runBlocking { settings.now() }
        fun shown() = now().let { s -> s.homeCards.filter { it !in s.hiddenCards } }
        fun reach(tag: String) = rule.onNodeWithTag("edit_list").performScrollToNode(hasTestTag(tag))
        fun until(done: () -> Boolean) = rule.waitUntil(WAIT) { rule.waitForIdle(); done() }
        assertEquals(HomeCard.SHOWN, shown().toSet())
        // Added at the end, taken away, moved with the buttons, made small.
        reach("add_SHOPPING"); rule.onNodeWithTag("add_SHOPPING").performClick()
        until { shown().last() == HomeCard.SHOPPING }
        // The row may stop under the bar at the edge, where a tap at a position hits the bar. The button itself is asked.
        rule.onNodeWithTag("edit_list").performScrollToIndex(0); reach("remove_ACCOUNTS"); rule.waitForIdle()
        rule.onNodeWithTag("remove_ACCOUNTS").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        until { HomeCard.ACCOUNTS !in shown() }
        reach("widget_PILLS"); rule.onNodeWithTag("widget_PILLS").performClick()
        waitFor(hasTestTag("up_PILLS"))
        rule.saveScreenshot("edit_home_row")
        rule.onNodeWithTag("up_PILLS").performClick()
        until { shown().indexOf(HomeCard.PILLS) == 2 }
        reach("size_PILLS"); rule.onNodeWithTag("size_PILLS").performClick()
        until { HomeCard.PILLS in now().compactCards }
        // The handle moves a row, with a finger that rests on it first just as well.
        for (attempt in 1..4) {
            if (shown().indexOf(HomeCard.SAFE) > 0) break
            // A row that is still on its way after the last change slips from under the finger.
            reach("widget_SAFE"); rule.waitForIdle(); rule.mainClock.advanceTimeBy(1_000)
            rule.onNodeWithTag("widget_SAFE").performTouchInput { down(Offset(28.dp.toPx(), 32.dp.toPx())) }
            rule.mainClock.advanceTimeBy(900)
            repeat(10) { rule.onNodeWithTag("edit_list").performTouchInput { moveBy(Offset(0f, 16.dp.toPx())) }; rule.waitForIdle() }
            rule.onNodeWithTag("edit_list").performTouchInput { up() }
            rule.waitForIdle(); Thread.sleep(300)
        }
        until { shown().indexOf(HomeCard.SAFE) > 0 }
        // A new store reads the same file: this is what the next start of the app sees.
        val kept = now()
        assertEquals(kept.homeCards, runBlocking { settings.settings.first() }.homeCards)
        // One tap for the default, and one to take that back.
        reach("reset_home"); rule.onNodeWithTag("reset_home").performClick()
        until { now().homeCards == HomeCard.entries.toList() && now().hiddenCards == HomeCard.HIDDEN && now().compactCards == HomeCard.COMPACT }
    }

    @Test
    fun anOldHomeKeepsItsShape() {
        // Changed by its owner: stays. New widgets wait in the catalog and do not push in.
        val own = listOf(HomeCard.RECENT, HomeCard.SAFE)
        assertEquals(false, HomeCard.untouched(own, emptySet()))
        val all = HomeCard.complete(own)
        assertEquals(HomeCard.entries.toSet(), all.toSet())
        assertEquals(HomeCard.entries.size, all.size)
        assertEquals(true, all.indexOf(HomeCard.RECENT) < all.indexOf(HomeCard.SAFE))
        // Never changed: gets the new default.
        val old = listOf(HomeCard.SAFE, HomeCard.SHORTCUTS, HomeCard.ALERTS, HomeCard.CASH, HomeCard.TEMPLATES, HomeCard.ACCOUNTS, HomeCard.RATE, HomeCard.BUDGETS, HomeCard.PACE, HomeCard.UPCOMING, HomeCard.CATEGORIES, HomeCard.GOALS, HomeCard.NARRATIVE, HomeCard.STREAK, HomeCard.RECENT)
        assertEquals(true, HomeCard.untouched(HomeCard.complete(old), emptySet()))
        assertEquals(homeWidgets.map { it.card }.toSet(), HomeCard.entries.toSet())
        // Shortcuts used to sit among the pinned favorites. They appear in that place, and nowhere if the favorites were taken off.
        val mine = HomeCard.complete(own)
        val hidden = HomeCard.entries.toSet() - setOf(HomeCard.RECENT, HomeCard.SAFE, HomeCard.TEMPLATES)
        HomeCard.withShortcuts(mine, hidden).let { (order, off) -> assertEquals(order.indexOf(HomeCard.TEMPLATES) - 1, order.indexOf(HomeCard.SPEED)); assertEquals(false, HomeCard.SPEED in off); assertEquals(HomeCard.entries.size, order.toSet().size) }
        HomeCard.withShortcuts(mine, hidden + HomeCard.TEMPLATES).let { (order, off) -> assertEquals(mine, order); assertEquals(true, HomeCard.SPEED in off) }
    }

    @Test
    fun oneTapOnTheSpeedDialSaves() {
        show { s -> QuickAddHost(quick, s) }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance != null }
        val coffee = runBlocking { application.koin.get<RoomPlanningRepository>().shortcuts().first() }.first { it.name == "Morning coffee" }
        fun saved() = runBlocking { ledger.transactions().first() }.size
        val before = saved()
        rule.runOnIdle { quick.logNow(coffee) }
        rule.waitUntil(WAIT) { rule.waitForIdle(); saved() == before + 1 || quick.ui.value.open }
        assertEquals(coffee.amount != null && coffee.accountId != null, saved() == before + 1)
        // Without an amount the form asks for it.
        rule.runOnIdle { quick.close(); quick.logNow(coffee.copy(amount = null)) }
        waitFor(hasTestTag("quick_save"))
        sees("Type an amount")
    }

    @Test
    fun whatWasTypedComesBack() {
        show { s -> QuickAddHost(quick, s) }
        quick.openNew()
        waitFor(hasTestTag("quick_save"))
        sees("Type an amount")
        type(listOf("4", "5", "000"))
        var message: UiMessage? = null
        val listening = CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        listening.launch { Messages.all.collect { message = it } }
        rule.runOnIdle { quick.close() }
        rule.waitUntil(WAIT) { rule.waitForIdle(); !quick.ui.value.open && message != null }
        listening.cancel()
        rule.runOnIdle { runBlocking { message!!.undo!!.invoke() } }
        waitFor(hasTestTag("quick_save"))
        rule.runOnIdle { assertEquals("45000", quick.ui.value.expression) }
    }

    @Test
    fun aTransferIsOneRow() {
        show { s -> TransactionsScreen(s, transactions, quick, PaddingValues(), wide = false, onBack = null) {} }
        sees("Put in savings")
        rule.saveScreenshot("transfers")
        rule.onNodeWithText("Transfer in", substring = true).assertDoesNotExist()
    }

    @Test
    fun aHomeCardCanBeHeldAndDragged() {
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {} }
        sees("Safe to spend")
        val before = runBlocking { settings.settings.first().homeCards }
        val list = rule.onNodeWithTag("home_cards")
        // The card is held in its lower half, away from the figure that opens the calculation, and pulled down over the ones below it.
        val safe = rule.onNodeWithTag("safe_total").fetchSemanticsNode().boundsInRoot; val top = list.fetchSemanticsNode().boundsInRoot.top
        list.performTouchInput { down(Offset(center.x, safe.top - top - 12.dp.toPx())) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        repeat(12) { list.performTouchInput { moveBy(Offset(0f, 40.dp.toPx())) }; rule.waitForIdle() }
        rule.saveScreenshot("home_dragging")
        list.performTouchInput { up() }
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { settings.settings.first().homeCards } != before }
        val after = runBlocking { settings.settings.first().homeCards }
        assertEquals(before.toSet(), after.toSet())
        assertEquals(before.size, after.size)
        assertEquals(true, after.indexOf(HomeCard.SAFE) > before.indexOf(HomeCard.SAFE))
    }

    @Test
    fun hiddenBalancesStayHiddenOnHome() {
        runBlocking { settings.update { it.copy(hideBalances = true) } }
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {} }
        waitFor(hasTestTag("safe_total") and hasContentDescription("Hidden"))
        sees("••••", substring = true)
        rule.saveScreenshot("home_hidden")
    }

    @Test
    fun budgets() {
        show { s -> BudgetsScreen(s, plan, application.koin.get(), PaddingValues(), null) {} }
        sees("Left to spend in your limits")
        sees("Groceries")
        sees(" over", substring = true)
        inBothThemes("budgets")
        scrollTo("Ready plans")
    }

    @Test
    fun budgetsCanBeSwipedBackToAnEarlierPeriod() {
        show { s -> BudgetsScreen(s, plan, application.koin.get(), PaddingValues(), null) {} }
        sees("Left to spend in your limits")
        rule.onNodeWithTag("budget_period").performTouchInput { swipeRight() }
        sees("Was left to spend in your limits")
        // Two visits to the market in the period before: 42,500 and 39,500.
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("82,000", substring = true))
        rule.saveScreenshot("budgets_earlier_light")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("budget_period"))
        rule.onNodeWithTag("budget_period").performTouchInput { swipeLeft() }
        sees("Left to spend in your limits")
    }

    @Test
    fun bucketsShowWhatIsLeftBeforeSpending() {
        val food = runBlocking { ledger.categories().first().first { it.name == "Groceries" }.id }
        val dining = runBlocking { ledger.categories().first().first { it.name == "Food" }.id }
        val start = Clock.today().plusDays(-20)
        runBlocking { application.koin.get<RoomBucketRepository>().save(listOf(Allocation(food, start, 160_000), Allocation(dining, start, 500_000, rollover = true))) }
        show { s -> BudgetsScreen(s, plan, application.koin.get(), PaddingValues(), null) {}; QuickAddHost(quick, s) }
        waitFor(hasTestTag("mode_buckets"))
        rule.onNodeWithTag("mode_buckets").performClick()
        sees("Not in a bucket yet")
        inBothThemes("buckets")
        quick.openNew(categoryId = food)
        waitFor(hasTestTag("quick_save"))
        for (key in listOf("5", "0", "000")) rule.onNodeWithTag("key_$key").performClick()
        // 160,000 less what was already bought leaves less than 50,000, so another bucket is offered.
        waitFor(hasTestTag("deduction"))
        waitFor(hasText("cover it from", substring = true))
        rule.saveScreenshot("bucket_cover_dark")
        quick.set { it.copy(coverFrom = dining) }
        rule.onNodeWithTag("quick_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); !quick.ui.value.open && app.ui.value?.finance?.buckets?.get(food)?.remaining == 0L }
        assertEquals(0L, app.ui.value!!.finance!!.buckets.values.sumOf { it.moved })
    }

    private fun goal() = app.ui.value!!.finance!!.let { it.limitOf(it.savingsCategory?.id) }

    @Test
    fun savingsHavePercentages() {
        show { s -> SavingsScreen(s, {}, {}, { share, amount -> plan.setSavingsGoal(share, amount) }) {}; QuickAddHost(quick, s) }
        waitFor(hasTestTag("savings_rate"))
        val s = app.ui.value!!.finance!!
        val f = app.ui.value!!.formatter
        val income = s.analytics.income(s.context.period)
        // What was put aside in this period, out of what came in.
        waitFor(hasTestTag("rate_now_0") and hasText(f.percent(MoneyMath.ratioBps(s.moved(s.context.period), income)!!)))
        // One tap on a share makes it the goal.
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("rate_15"))
        rule.saveScreenshot("savings_shares_light")
        rule.onNodeWithTag("rate_15").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); goal()?.shareBps == 1_500L }
        assertEquals(MoneyMath.percentOf(app.ui.value!!.finance!!.planIncome, 1_500), goal()!!.limit)
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("savings_goal"))
        inBothThemes("savings_goal")
        // More income, a larger goal, without touching it.
        val bank = s.accounts.first { it.name == "Bank account" }.id
        val salary = s.categories.first { it.name == "Salary" }.id
        val was = goal()!!.limit
        runBlocking { ledger.save(EntryDraft(type = TxType.INCOME, accountId = bank, amount = 1_000_000, date = s.today, utcMillis = System.currentTimeMillis(), categoryId = salary)) }
        rule.waitUntil(WAIT) { rule.waitForIdle(); goal()!!.limit == was + 150_000L }
        // In Quick Add a share of the income is one tap, and the rest of the goal another.
        quick.openSavings()
        waitFor(hasTestTag("save_share_10"))
        rule.onNodeWithTag("save_share_10").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); quick.ui.value.expression.isNotEmpty() }
        rule.saveScreenshot("add_savings_share_light")
        val typed = quick.ui.value.expression.toLong()
        assertEquals(SavingsMath.part(app.ui.value!!.finance!!.planIncome, 1_000, 250), typed)
        rule.onNodeWithTag("save_rest").assertExists()
        quick.close()
    }

    @Test
    fun aLimitCanBeAPercentage() {
        show { s -> BudgetsScreen(s, plan, application.koin.get(), PaddingValues(), null) {} }
        sees("Limits")
        fun own(name: String) = app.ui.value!!.finance!!.let { x -> x.limitOf(x.categories.first { it.name == name && it.parentId == null }.id) }
        val income = app.ui.value!!.finance!!.planIncome
        roll("limit_Food")
        rule.onNodeWithTag("limit_Food").performClick()
        waitFor(hasTestTag("limit_field"))
        rule.onNodeWithTag("limit_percent").performClick()
        rule.onNodeWithTag("limit_field").performTextReplacement("18")
        rule.saveScreenshot("limit_percent_light")
        rule.onNodeWithTag("limit_done").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); own("Food")?.shareBps == 1_800L }
        assertEquals(MoneyMath.percentOf(income, 1_800), own("Food")!!.limit)
        rule.saveScreenshot("limit_percent_shown_light")
    }

    @Test
    fun moneyIsDividedInPercentages() {
        var closed = false
        show { s -> DivideScreen(s, plan) { closed = true } }
        waitFor(hasTestTag("divide_percent"))
        rule.onNodeWithTag("divide_percent").performClick()
        waitFor(hasTestTag("divide_share_Savings"))
        rule.onNodeWithTag("divide_share_Savings").performTextReplacement("25")
        inBothThemes("divide_percent")
        rule.onNodeWithTag("divide_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); closed && goal()?.shareBps == 2_500L }
    }

    @Test
    fun accountsAreOrderedAndTheCalculatorKnowsTheIncome() {
        var page by mutableStateOf(0)
        show { s -> if (page == 0) AccountOrderScreen(s, plan) {} else CalculatorScreen(s, quick, {}) {} }
        fun order() = app.ui.value!!.finance!!.accounts.filter { !it.archived }.map { it.name }
        waitFor(hasTestTag("account_order_list"))
        val before = order()
        waitFor(hasTestTag("order_${before[1]}"))
        rule.saveScreenshot("account_order_light")
        rule.onNodeWithTag("order_up_${before[1]}").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); order().first() == before[1] }
        assertEquals(before[0], order()[1])
        rule.runOnIdle { page = 1 }
        waitFor(hasTestTag("calc_expense"))
        type(listOf("4", "0", "000", "+", "2", "000"))
        sees("Part of your income")
        inBothThemes("calculator")
        rule.onNodeWithTag("calc_expense").performClick()
        rule.waitUntil(WAIT) { quick.ui.value.let { it.open && it.expression == "40000+2000" } }
        quick.close()
    }

    @Test
    fun savingsAndProjections() {
        show { s -> SavingsScreen(s, {}) {} }
        waitFor(hasTestTag("savings_total"))
        sees("Saved each month")
        inBothThemes("savings")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("projection"))
        rule.saveScreenshot("savings_projection_dark")
        scrollTo("Look further")
        rule.saveScreenshot("savings_horizon_dark")
    }

    @Test
    fun shoppingListBecomesAnExpense() {
        val lists = application.koin.get<ShoppingViewModel>()
        val repository = application.koin.get<RoomShoppingRepository>()
        val food = runBlocking { ledger.categories().first().first { it.name == "Groceries" }.id }
        val id = runBlocking {
            val l = repository.saveList(ShoppingList(name = "Weekly bazaar", categoryId = food))
            repository.saveItem(ShoppingItem(listId = l, name = "Rice", quantity = 5_000, unit = ShoppingUnit.KG, price = 2_500, checked = true))
            repository.saveItem(ShoppingItem(listId = l, name = "Tomatoes", quantity = 2_500, unit = ShoppingUnit.KG, price = 1_000, urgent = true))
            repository.saveItem(ShoppingItem(listId = l, name = "Bread"))
            l
        }
        show { s -> ShoppingListScreen(id, s, lists, {}) {} }
        sees("Tomatoes")
        waitFor(hasTestTag("list_total"))
        inBothThemes("shopping_list")
        val account = runBlocking { ledger.accounts().first().first { it.name == "Cash" }.id }
        val items = runBlocking { repository.items().first() }
        var done = false
        rule.runOnIdle { lists.finish(ShoppingList(id, "Weekly bazaar", food), items.filter { it.checked }, account, 13_000, lines = false, shareWithFamily = false, note = "for the guests") { done = true } }
        rule.waitUntil(WAIT) { rule.waitForIdle(); done }
        runBlocking {
            ledger.transactions().first().first { it.payee == "Weekly bazaar" }.let { assertEquals(-13_000L, it.amount); assertEquals("for the guests\nRice", it.note) }
            assertEquals(listOf("Tomatoes", "Bread"), repository.items().first().map { it.name })
        }
        lists.viewModelScope.cancel()
    }

    @Test
    fun familyDemo() {
        val family = application.koin.get<FamilyViewModel>()
        show { s -> FamilyScreen(s, family, {}) {} }
        sees("Look at an example family first")
        rule.saveScreenshot("family_welcome")
        rule.onNodeWithTag("family_demo").performScrollTo().performClick()
        sees("In the family pot")
        inBothThemes("family")
        val child = family.space.value!!.state.active.first { it.role == FamilyRole.CHILD }
        family.actAs(child.id)
        sees("Your spending")
        rule.onAllNodes(hasText("Family income")).assertCountEquals(0)
        rule.saveScreenshot("family_child")
        family.viewModelScope.cancel()
    }

    /** The + in the exact middle, four tabs of one width, and the same distance to both sides: at every width and in both directions. */
    @Test
    fun theBottomBarIsEven() {
        var width by androidx.compose.runtime.mutableIntStateOf(360); var rtl by androidx.compose.runtime.mutableStateOf(false)
        var routes by androidx.compose.runtime.mutableStateOf(listOf("home", "transactions", "budgets", "tools"))
        show { _ ->
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.requiredWidth(width.dp).testTag("page")) {
                    BottomBar("home", routes, false, androidx.compose.ui.Modifier, { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(52.dp).testTag("plus")) }) {}
                }
            }
        }
        waitFor(hasTestTag("page"))
        // The longest names there are must not push the + aside either.
        for (own in listOf(listOf("home", "transactions", "budgets", "tools"), listOf("subscriptions", "commitments", "whatif", "calculator"))) for (r in listOf(false, true)) for (w in listOf(320, 360, 390, 412, 480)) {
            routes = own; rtl = r; width = w; rule.waitForIdle()
            fun at(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().let { androidx.compose.ui.geometry.Rect(it.positionInRoot, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }
            val page = at("page"); val plus = at("plus"); val tabs = own.map { at("tab_$it") }.sortedBy { it.left }
            assertEquals(page.center.x, plus.center.x, 1f, "the + at $w, $r")
            assertEquals(true, tabs.maxOf { it.width } - tabs.minOf { it.width } <= 1f, "widths at $w, $r: $tabs")
            assertEquals(tabs.first().left - page.left, page.right - tabs.last().right, 1f, "sides at $w, $r")
            assertEquals(1, tabs.map { it.top to it.bottom }.toSet().size)
            assertEquals(if (r) at("tab_${own.first()}") else at("tab_${own.last()}"), tabs.last())
        }
        rule.saveScreenshot("bottom_bar")
    }

    @Test
    fun insights() {
        show { s -> InsightsScreen(s, PaddingValues()) {} }
        sees("Income")
        inBothThemes("insights")
        scrollTo("Categories")
        scrollTo("Where the money went")
        rule.saveScreenshot("insights_sankey_dark")
        scrollTo("Needs, wants, savings")
        view("habits")
        scrollTo("Spending heatmap")
        rule.saveScreenshot("insights_heatmap_dark")
        for (title in listOf("Spending pace", "Day of the week", "Top merchants")) scrollTo(title)
        view("trends")
        for (title in listOf("Month by month", "Savings rate", "Net worth today")) scrollTo(title)
        rule.saveScreenshot("insights_end_dark")
    }

    @Test
    fun transactions() {
        show { s -> TransactionsScreen(s, transactions, quick, PaddingValues(), wide = false, onBack = null) {} }
        sees("Today")
        sees("Corner Cafe")
        sees("Put in savings")
        inBothThemes("transactions")
        rule.onNodeWithTag("toggle_calendar").performClick()
        waitFor(hasContentDescription("Next month"))
        rule.saveScreenshot("calendar_dark")
    }

    @Test
    fun investmentsCountInTheNetWorth() {
        val wealth = WealthViewModel(application.koin.get(), AssetUpdater(testContext(), application.koin.get(), ledger, application.koin.get<RoomFxRepository>(), settings, FakePrices, NoSeal), ledger, settings, application.koin.get<RoomFxRepository>(), application.koin.get(), application.koin.get(), testContext())
        val before = waitState().context.netWorth
        show { s -> InvestmentsScreen(s, wealth, onBack = {}) }
        sees("Nothing here yet")
        rule.onNodeWithTag("add_asset").performClick()
        waitFor(hasTestTag("coin_search"))
        rule.onNodeWithTag("coin_search").performScrollTo().performTextInput("btc")
        rule.onNodeWithTag("asset_quantity").performScrollTo().performTextInput("0.5")
        rule.saveScreenshot("asset_form_light")
        rule.onNodeWithTag("form_save").performClick()
        waitFor(hasTestTag("assets_total"))
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.assets.values.flatMap { it.views }.any { it.holding.price > 0 } }
        val dollars = runBlocking { application.koin.get<RoomFxRepository>().rate("USD", "IQD") }!!
        val worth = Fx.convert(25_000_00, Currencies.of("USD"), Currencies.of("IQD"), dollars)
        assertEquals(before + worth, app.ui.value!!.finance!!.context.netWorth)
        // The ledger itself has no entry for it, and the history starts today.
        assertEquals(worth, app.ui.value!!.finance!!.worthHistory(3).let { it.last() - before })
        inBothThemes("investments")
        wealth.viewModelScope.cancel()
    }

    @Test
    fun accountsAreGroupedAndHaveTheirOwnPage() {
        var opened = ""
        show { s -> AccountsScreen(s, plan, {}) { opened = it } }
        waitFor(hasTestTag("net_worth"))
        sees("Cash, bank and cards")
        inBothThemes("accounts")
        rule.onNodeWithTag("add_account").performClick()
        waitFor(hasTestTag("type_loan"))
        rule.onNodeWithTag("type_loan").performScrollTo().performClick()
        rule.onNodeWithTag("account_title").performScrollTo().performTextInput("Car loan")
        rule.onNodeWithTag("account_opening").performScrollTo().performTextInput("900000")
        rule.saveScreenshot("account_form_light")
        rule.onNodeWithTag("form_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.balances.any { it.account.name == "Car loan" && it.current == -900_000L } }
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodesWithTag("form_save").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Car loan").performScrollTo().performClick()
        assertEquals("accountpage/", opened.take(12))
    }

    @Test
    fun anAccountPageShowsItsCurve() {
        val id = waitState().accounts.first { it.name == "Bank account" }.id
        val wealth = application.koin.get<WealthViewModel>()
        show { s -> AccountPage(id, s, plan, wealth, {}) {} }
        sees("Balance over time")
        val s = app.ui.value!!.finance!!
        val days = s.balanceDays(id, 90)
        assertEquals(90, days.size)
        assertEquals(s.balances.first { it.account.id == id }.current, days.last())
        rule.saveScreenshot("account_page_light")
        wealth.viewModelScope.cancel()
    }

    @Test
    fun outlookAndReportsShowTheSameMoney() {
        var page by mutableStateOf("outlook")
        show { s -> if (page == "outlook") OutlookScreen(s, {}) {} else ReportsScreen(s, {}) {} }
        waitFor(hasTestTag("outlook_end"))
        inBothThemes("outlook")
        scrollTo("What this is based on")
        page = "reports"
        waitFor(hasTestTag("report_total"))
        val s = app.ui.value!!.finance!!
        val months = (5 downTo 0).map { TimeRanges.monthOf(s.today.withDayClamped(1).plusMonths(-it)) }
        assertEquals(months.sumOf { s.analytics.spend(it) }, ReportTable.build(s.analytics, months, false).total)
        inBothThemes("reports")
    }

    @Test
    fun aGroupSettlesUp() {
        val wealth = application.koin.get<WealthViewModel>()
        val repository = application.koin.get<RoomWealthRepository>()
        val id = runBlocking {
            val g = repository.saveGroup(SplitGroup(name = "Trip to Erbil", currency = "IQD", members = listOf("Me", "Sara", "Omar")))
            repository.saveCost(SplitCost(groupId = g, title = "Hotel", amount = 90_000, paidBy = 0, shares = listOf(1, 1, 1), date = Clock.today()), 3)
            repository.saveCost(SplitCost(groupId = g, title = "Fuel", amount = 30_000, paidBy = 1, shares = listOf(1, 1, 1), date = Clock.today()), 3)
            g
        }
        show { s -> SplitGroupScreen(id, s, wealth, application.koin.get(), {}) {} }
        sees("Who pays whom")
        inBothThemes("group")
        scrollTo("Who paid and who used")
        rule.onNodeWithTag("remind_2").assertExists()
        rule.saveScreenshot("group_shares_dark")
        rule.onNodeWithTag("add_cost").performClick()
        waitFor(hasTestTag("cost_title"))
        rule.onNodeWithTag("cost_title").performScrollTo().performTextInput("Dinner")
        rule.onNodeWithTag("cost_amount").performScrollTo().performTextInput("60000")
        rule.onNodeWithTag("way_percent").performScrollTo().performClick()
        rule.onNodeWithTag("percent_0").performScrollTo().performTextReplacement("50")
        sees("Too much by", substring = true)
        rule.onNodeWithTag("form_save").assertIsNotEnabled()
        rule.saveScreenshot("group_percent_dark")
        rule.onNodeWithTag("way_even").performScrollTo().performClick()
        rule.onNodeWithTag("cost_foreign").performScrollTo().assertExists()
        rule.saveScreenshot("group_cost_light")
        rule.onNodeWithTag("form_save").performClick()
        // My third of the dinner is an entry of its own.
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.transactions.any { it.payee == "Dinner" && it.amount == -20_000L } }
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodesWithTag("form_save").fetchSemanticsNodes().isEmpty() }
        waitFor(hasTestTag("settle_2"))
        rule.onNodeWithTag("settle_2").performScrollTo().performClick()
        waitFor(hasTestTag("form_save"))
        rule.onNodeWithTag("form_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { repository.costs().first() }.any { it.settlement } }
        wealth.viewModelScope.cancel()
    }

    @Test
    fun shopCardsAreDrawnAndRead() {
        for ((code, format) in listOf("4006381333931" to "EAN_13", "Club 12345" to "CODE_128", "https://shop.example/7" to "QR_CODE")) assertEquals(code to format, CardCode.read(CardCode.draw(code, format)!!))
        assertEquals("EAN_13", CardCode.guess("4006381333931"))
        assertEquals("CODE_128", CardCode.guess("4006381333932"))
        val wealth = application.koin.get<WealthViewModel>()
        runBlocking { application.koin.get<RoomWealthRepository>().saveCard(LoyaltyCardEntity(name = "Carrefour", code = "4006381333931", format = "EAN_13", color = 0xFF2B6CB0.toInt(), note = "", createdAt = 0)) }
        show { s -> CardsScreen(s, wealth) {} }
        sees("Carrefour")
        rule.onNodeWithText("Carrefour").performClick()
        waitFor(hasTestTag("card_code"))
        rule.saveScreenshot("shop_card_light")
        wealth.viewModelScope.cancel()
    }

    @Test
    fun theAssistantDrawsPictures() {
        val copilot = application.koin.get<CopilotViewModel>()
        show { s -> CopilotScreen(s, copilot, plan, false, {}) {} }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance != null }
        fun ask(q: String, part: String) { copilot.ask(q, app.ui.value!!.formatter); waitFor(hasText(part, substring = true)); rule.waitForIdle() }
        ask("show my cash flow", "On average")
        rule.saveScreenshot("assistant_flow_light")
        ask("show food month by month", "a month on Food")
        rule.saveScreenshot("assistant_trend_light")
        ask("report of all categories", "categories")
        rule.saveScreenshot("assistant_report_light")
        ask("chart groceries vs dining per month", "Period:")
        rule.saveScreenshot("assistant_two_light")
        ask("bar chart of my spending by weekday", "Highest: ")
        rule.saveScreenshot("assistant_weekday_light")
        rule.onAllNodesWithTag("keep_chart").onLast().performScrollTo().performClick()
        rule.waitUntil(WAIT) { runBlocking { settings.now() }.savedCharts.size == 1 }
        copilot.viewModelScope.cancel()
    }

    @Test
    fun theAssistantShowsBeforeAndAfterAndTakesItBack() {
        val copilot = application.koin.get<CopilotViewModel>()
        val opened = ArrayList<String>()
        show { s -> CopilotScreen(s, copilot, plan, false, {}) { opened += it } }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance != null }
        fun ask(q: String) { copilot.ask(q, app.ui.value!!.formatter); rule.waitUntil(WAIT) { rule.waitForIdle(); copilot.turns.value.last().answer != null } }
        fun shortcut() = runBlocking { application.koin.get<RoomPlanningRepository>().shortcuts().first().single() }
        ask("Change my Morning coffee shortcut to 4,000 IQD and add note 'with milk', and raise my dining limit to 150,000")
        waitFor(hasTestTag("change_card"))
        sees("with milk")
        // Said in plain words, so it is done already, with before and after and a way back.
        waitFor(hasTestTag("change_undo"))
        shortcut().let { assertEquals(4_000L to "with milk", it.amount to it.note) }
        inBothThemes("assistant_change")
        rule.onNodeWithTag("change_undo").performScrollTo().performClick()
        waitFor(hasText("Taken back.", substring = true))
        shortcut().let { assertEquals(3_500L to "", it.amount to it.note) }
        // Deleting is shown first and waits.
        ask("delete my Morning coffee shortcut")
        waitFor(hasTestTag("change_apply")); rule.saveScreenshot("assistant_preview_light"); assertEquals(3_500L, shortcut().amount)
        // Two that fit: the person chooses.
        ask("move the taxi payment on this month to Entertainment")
        ask("compare this month with last month")
        rule.saveScreenshot("assistant_compare_light")
        rule.onAllNodesWithTag("compare_bar").onFirst().performScrollTo().performClick()
        assertEquals(true, opened.last().startsWith("transactions?") && "category=" in opened.last())
        ask("projection of my savings for 5 years")
        waitFor(hasTestTag("band_chart"))
        inBothThemes("assistant_projection")
        ask("burn-down pace of dining")
        waitFor(hasTestTag("pace_chart"))
        rule.saveScreenshot("assistant_pace_light")
        ask("stacked vertical bars of my spending by month")
        rule.saveScreenshot("assistant_stacked_light")
        ask("show my dining expenses")
        waitFor(hasTestTag("answer_entry"))
        rule.saveScreenshot("assistant_entries_light")
        copilot.viewModelScope.cancel()
    }

    @Test
    fun whatTheAssistantChangedIsListed() {
        runBlocking { db.planning().insertChanges(listOf(ChangeLogEntity(batch = "a", atUtcMillis = Clock.now(), title = "Food", field = "Monthly limit", oldValue = "IQD 120,000", newValue = "IQD 150,000"))) }
        show { ChangesScreen(plan) {} }
        waitFor(hasText("150,000", substring = true))
        inBothThemes("changes")
    }

    @Test
    fun suggestionsAreKeptOrRefused() {
        val planning = application.koin.get<RoomPlanningRepository>()
        fun stored() = runBlocking { planning.shortcuts().first() }
        show { s -> ShortcutsScreen(s, plan, quick, {}) }
        waitFor(hasTestTag("log_Morning coffee"))
        // City Market and the others were bought again and again in the last months.
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodes(SemanticsMatcher("keep") { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("keep_") == true }).fetchSemanticsNodes().isNotEmpty() }
        inBothThemes("shortcuts")
        val names = rule.onAllNodes(SemanticsMatcher("keep") { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("keep_") == true }).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag].removePrefix("keep_") }
        assertEquals(false, "Morning coffee" in names)
        rule.onNodeWithTag("keep_${names[0]}").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); stored().any { it.name == names[0] && it.pinned && !it.suggested } }
        if (names.size > 1) {
            rule.onNodeWithTag("dismiss_${names[1]}").performScrollTo().performClick()
            rule.waitUntil(WAIT) { rule.waitForIdle(); stored().any { it.name == names[1] && it.dismissed } }
        }
        val before = runBlocking { ledger.transactions().first() }.size
        rule.onNodeWithTag("log_Morning coffee").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { ledger.transactions().first() }.size == before + 1 }
        assertEquals(1, stored().first { it.name == "Morning coffee" }.uses)
    }

    @Test
    fun aNoteIsChangedWhereItIsRead() {
        val id = runBlocking { ledger.transactions().first().first { it.payee == "Family dinner" }.id }
        show { s -> TransactionScreen(id, s, transactions, quick) {} }
        waitFor(hasTestTag("note"))
        rule.saveScreenshot("note_light")
        runBlocking { ledger.setNote(id, "with friends") }
        sees("with friends")
        // The search finds it, and a copy of the entry carries it on.
        rule.runOnIdle { quick.openExisting(id, asNew = true) }
        rule.waitUntil(WAIT) { rule.waitForIdle(); quick.ui.value.open }
        assertEquals("with friends", quick.ui.value.note)
        runBlocking { ledger.setNote(id, "x".repeat(900)); assertEquals(500, ledger.transaction(id)!!.note.length) }
    }

    @Test
    fun theQuestionAfterACrash() {
        var said: Boolean? = null
        show { CrashQuestion { said = it } }
        sees("Mizan closed by itself last time")
        rule.saveScreenshot("crash_question_light")
        rule.onNodeWithText("No, thanks").performClick()
        rule.runOnIdle { assertEquals(false, said) }
    }

    @Test
    fun theAssistantTalksWithoutAModel() {
        val copilot = application.koin.get<CopilotViewModel>()
        show { s -> CopilotScreen(s, copilot, plan, false, {}) {} }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance != null }
        fun said(q: String): String { copilot.ask(q, app.ui.value!!.formatter); rule.waitUntil(WAIT) { rule.waitForIdle(); copilot.turns.value.last().answer != null }; return copilot.turns.value.last().reworded.orEmpty() }
        val jokes = List(4) { said("tell me a joke") }
        assertEquals(4, jokes.toSet().size)
        assertEquals(true, said("swear at me").isNotEmpty() && said("roast me").isNotEmpty())
        rule.saveScreenshot("assistant_talk_light")
        assertEquals("Heads.", generateSequence { said("flip a coin") }.first { it == "Heads." })
        assertEquals(true, "emergency" in said("i want to die"))
        // A question about money is never taken for small talk.
        assertEquals("", said("how much did I spend on groceries, i swear it was 5"))
        copilot.viewModelScope.cancel()
    }

    @Test
    fun aKeptChartStandsUnderInsights() {
        runBlocking { settings.update { it.copy(savedCharts = listOf("pie chart of my spending by shop", "groceries and dining per month as a chart")) } }
        var opened = ""
        show { s -> InsightsScreen(s, PaddingValues()) { opened = it } }
        sees("Overview")
        rule.waitUntil(WAIT) { rule.waitForIdle(); runCatching { scrollTo("Pie chart of my spending by shop") }.isSuccess }
        rule.waitForIdle()
        rule.saveScreenshot("insights_kept_light")
        scrollTo("Another chart?")
        rule.saveScreenshot("insights_kept_more_light")
    }

    @Test
    fun aMonthHasItsPrice() {
        show { s -> MonthCostScreen(s, {}) {} }
        waitFor(hasTestTag("month_cost"))
        inBothThemes("month_cost")
        val c = app.ui.value!!.finance!!.context
        val m = MonthCost.of(c)
        assertEquals(m.total, m.bills + m.everyday + m.goals + m.debts)
        sees(app.ui.value!!.formatter.money(m.bills))
    }

    /** For pages that build only what is on the screen. */
    private fun scrollFor(m: SemanticsMatcher) = rule.waitUntil(WAIT) { rule.waitForIdle(); runCatching { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(m) }.isSuccess }

    private fun waitState(): FinanceState { runBlocking { kotlinx.coroutines.withTimeout(WAIT) { application.koin.get<FinanceStore>().state.first { it != null } } }; return runBlocking { application.koin.get<FinanceStore>().current() } }

    /** The page from the message of the owner: copies in the account, an empty box, and no way out. */
    @Test
    fun aLostPasswordLocksNobodyOut() {
        runBlocking { settings.update { it.copy(accountServer = "https://fake.example|public-key-of-the-project") } }
        val server = FakeAccountServer(); val number = "+9647701234567"
        val repository = AccountRepository(testContext(), settings, application.koin.get(), server, NoSeal, 1_000)
        val account = AccountViewModel(testContext(), repository, settings, db, application.koin.get(), application.koin.get(), application.koin.get())
        runBlocking { repository.sendCode(number); repository.checkCode(number, server.codeFor(number)) }
        server.put(number, AccountService.name(1_790_000_000_000, "0123456789ab", "01234567"), "MIZANBAK".toByteArray() + ByteArray(80) { 1 })
        val before = server.contents(); var home = 0
        show { s -> AccountScreen(s.settings, account, onHome = { home++ }) {} }
        waitFor(hasTestTag("copies_found"))
        // Nothing was typed, and both ways out are open.
        rule.onNodeWithTag("password_lost").performScrollTo().assertIsEnabled()
        rule.onNodeWithTag("password_skip").performScrollTo().assertIsEnabled().performClick()
        waitFor(hasTestTag("skip_local")); rule.saveScreenshot("account_skip_light")
        rule.onNodeWithTag("skip_later").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); home == 1 }
        assertTrue(runBlocking { settings.now() }.accountLater); assertEquals(before, server.contents())
        rule.onNodeWithTag("password_lost").performScrollTo().performClick()
        waitFor(hasTestTag("key_nothing")); rule.saveScreenshot("account_lost_light")
        rule.onNodeWithText("New password (optional), at least 8 characters").performScrollTo().performTextInput("battery staple")
        rule.onNodeWithTag("fresh_start").performScrollTo().performClick()
        sees("Start fresh?")
        rule.onNodeWithText("Start fresh").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); home == 2 }
        waitFor(hasTestTag("account_copy")); scrollFor(hasTestTag("old_copies"))
        assertTrue(runBlocking { settings.now() }.let { it.accountReady && !it.accountLater })
        rule.saveScreenshot("account_fresh_light")
    }

    @Test
    fun theAccountPageLeadsFromLoginToCopies() {
        runBlocking { settings.update { it.copy(accountServer = "https://fake.example|public-key-of-the-project") } }
        val server = FakeAccountServer()
        val account = AccountViewModel(testContext(), AccountRepository(testContext(), settings, application.koin.get(), server, NoSeal, 1_000), settings, db, application.koin.get(), application.koin.get(), application.koin.get())
        var left = 0
        show { s -> AccountScreen(s.settings, account) { left++ } }
        sees("Continue with Google")
        rule.saveScreenshot("account_login_light")
        rule.onNodeWithTag("account_phone").performScrollTo().performClick()
        waitFor(hasTestTag("account_number"))
        rule.onNodeWithTag("account_number").performScrollTo().performTextInput("0770 123 4567")
        rule.onNodeWithTag("account_send").performScrollTo().performClick()
        waitFor(hasTestTag("account_telegram"))
        rule.onNodeWithTag("account_code").performScrollTo().performTextInput(server.codeFor("+9647701234567"))
        rule.saveScreenshot("account_phone_light")
        rule.onNodeWithTag("account_check").performScrollTo().performClick()
        sees("Backup password")
        rule.saveScreenshot("account_password_light")
        // Nobody is held up here: the login stays, and the copies wait for a password.
        rule.onNodeWithTag("password_skip").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); left == 1 }
        assertEquals(true, runBlocking { settings.now() }.let { it.accountEmail.isNotEmpty() && !it.accountReady })
        rule.onNodeWithText("Log out").performScrollTo().performClick()
        sees("Continue with Google")
        rule.onNodeWithTag("account_new").performScrollTo().performClick()
        waitFor(hasText("Password, at least 8 characters"))
        rule.onNodeWithTag("account_email").performScrollTo().performTextInput("ali@example.com")
        rule.onNodeWithText("Password, at least 8 characters").performScrollTo().performTextInput("correct horse")
        rule.onNodeWithTag("account_go").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Repeat the password").performScrollTo().performTextInput("correct horse")
        rule.saveScreenshot("account_new_light")
        rule.onNodeWithTag("account_go").performScrollTo().performClick()
        // The code comes with the password, once, and does not stand in the way.
        waitFor(hasTestTag("recovery_done")); rule.saveScreenshot("account_code_light")
        rule.onNodeWithTag("recovery_done").performClick()
        waitFor(hasTestTag("account_copy"))
        sees("ali@example.com")
        // The button says "Loading" and does nothing until the account is ready.
        sees("Save a copy now")
        rule.onNodeWithTag("account_copy").performClick()
        waitFor(hasTestTag("backup_health"))
        rule.waitForIdle()
        inBothThemes("account_mine")
        scrollFor(hasText("This phone", substring = true))
        scrollFor(hasText("Log out"))
        rule.onNodeWithText("Log out").performScrollTo().performClick()
        sees("Log out?")
        rule.onAllNodesWithText("Log out").onLast().performClick()
        sees("Continue with Google")
        account.viewModelScope.cancel()
    }

    @Test
    fun theStartingSetupCanBeChangedLater() {
        fun names(archived: Boolean) = runBlocking { ledger.categories().first() }.filter { it.archived == archived && it.parentId == null }.map { it.name }.toSet()
        val before = names(false)
        var back = false
        show { s -> SetupScreen(s, app, { back = true }) {} }
        sees("Starting setup")
        rule.onNodeWithTag("start_minimal").performScrollTo().performClick()
        waitFor(hasTestTag("setup_apply"))
        rule.saveScreenshot("setup_light")
        // Nothing is hidden unless somebody asks for it.
        rule.onNodeWithText("Hide categories I have never used").performScrollTo().performClick(); rule.waitForIdle()
        val s = app.ui.value!!.finance!!
        val used = s.transactions.mapNotNull { it.categoryId }.toSet()
        rule.onNodeWithTag("setup_apply").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); back }
        assertEquals("MINIMAL", runBlocking { settings.now() }.template)
        assertEquals(true, names(false).size < before.size, "nothing was hidden")
        assertEquals(emptyList(), runBlocking { ledger.categories().first() }.filter { it.archived && it.id in used })
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.categories.any { it.archived } }
        assertEquals(s.transactions.size, app.ui.value!!.finance!!.transactions.size)
    }

    @Test
    fun starterCategoriesCanBeChangedBeforeStarting() {
        show { s -> OnboardingScreen(s.settings, app, {}) {} }
        fun next(title: String) { rule.waitForIdle(); rule.onNodeWithTag("onboarding_next").performClick(); sees(title); rule.waitForIdle() }
        sees("Know what you can spend")
        rule.onNodeWithTag("onboarding_account").assertExists()
        rule.saveScreenshot("start_1_welcome")
        next("Write down an expense in seconds")
        rule.saveScreenshot("start_2_entries")
        next("See what you can still spend")
        inBothThemes("start_3_budgets")
        next("Save for what matters")
        rule.saveScreenshot("start_4_goals")
        // Back and forward again keeps everything in place.
        rule.onNodeWithTag("onboarding_back").performClick()
        sees("See what you can still spend")
        rule.waitForIdle()
        rule.onNodeWithTag("onboarding_skip").performClick()
        sees("Which currency do you use?")
        rule.waitForIdle()
        rule.saveScreenshot("start_5_currency")
        next("Where is your money now?")
        rule.onNodeWithTag("start_add_account").performScrollTo().performClick()
        rule.onNodeWithTag("start_amount_0").performScrollTo().performTextInput("150000")
        rule.onNodeWithTag("start_add_account").performScrollTo().performClick()
        rule.onNodeWithTag("start_type_1_card").performScrollTo().performClick()
        rule.saveScreenshot("start_5_accounts")
        next("Choose your savings plan")
        rule.onNodeWithTag("plan_custom").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("plan_save_15").performScrollTo().performClick()
        rule.saveScreenshot("start_6_mode")
        next("Pick your categories")
        rule.onNodeWithTag("start_freelancer").performScrollTo().performClick()
        rule.saveScreenshot("start_7_categories")
        // The test household has every category but this one, which comes chosen. Only one of its parts is wanted.
        rule.onNodeWithTag("take_Business").performScrollTo().performClick()
        rule.onNodeWithTag("starter_Business").performScrollTo().performClick()
        rule.onNodeWithTag("take_Advertising").performScrollTo().performClick()
        rule.saveScreenshot("start_7_categories_open")
        rule.onNodeWithTag("onboarding_category").performScrollTo().performTextInput("Beekeeping")
        next("Help Mizan get better?")
        app.ui.value!!.settings.let { assertTrue(!it.crashReports && !it.betaShare) }
        rule.saveScreenshot("start_7_sharing")
        next("When do you get paid?")
        rule.saveScreenshot("start_8_payday")
        rule.onNodeWithTag("onboarding_start").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { app.ui.value?.settings?.onboarded == true && ledger.categories().first().any { it.name == "Beekeeping" } } }
        val all = runBlocking { ledger.categories().first() }
        val business = all.single { it.name == "Business" && it.parentId == null }
        assertEquals(listOf("Advertising"), all.filter { it.parentId == business.id }.map { it.name })
        assertEquals(1, all.count { it.name == "Vehicle" })
        // The part of the income to save, chosen on the way, is the savings goal now.
        assertEquals(1_500L, runBlocking { application.koin.get<RoomPlanningRepository>().budgets().first() }.single { it.categoryIds == listOf(all.single { c -> c.name == "Savings" && c.parentId == null }.id) }.shareBps)
    }

    @Test
    fun anAccountCanBeSkippedInTheFirstStart() {
        var skipped = 0
        val account = AccountViewModel(testContext(), AccountRepository(testContext(), settings, application.koin.get(), FakeAccountServer(), NoSeal, 1_000), settings, db, application.koin.get(), application.koin.get(), application.koin.get())
        show { s -> if (skipped == 0) AccountScreen(s.settings, account, { skipped++ }) {} else OnboardingScreen(s.settings, app, {}, ahead = true) {} }
        waitFor(hasTestTag("account_skip"))
        rule.saveScreenshot("account_skip_light")
        rule.onNodeWithTag("account_skip").performClick()
        rule.runOnIdle { assertEquals(1, skipped) }
        account.viewModelScope.cancel()
    }

    @Test
    fun aBillIsSplitAndSent() {
        val vm = application.koin.get<TogetherViewModel>()
        val share = application.koin.get<ShareViewModel>()
        var opened by mutableStateOf(0L)
        show { s -> if (opened == 0L) OutingsScreen(s, vm, share, {}, { opened = it.substringAfterLast('/').toLong() }) else OutingScreen(opened, s, vm, share, {}) {} }
        sees("No shared bills yet")
        rule.onNodeWithTag("add_outing").performClick()
        rule.onNodeWithTag("outing_name").performTextInput("Dinner at Noori")
        for (n in listOf("Sara", "Omar")) { rule.onNodeWithTag("outing_person").performScrollTo().performTextInput(n); rule.onNodeWithTag("outing_add_person").performClick() }
        rule.onNodeWithTag("form_save").performClick()
        waitFor(hasTestTag("add_item"))
        fun item(name: String, price: String, count: String) {
            rule.onNodeWithTag("add_item").performClick()
            waitFor(hasTestTag("item_name"))
            rule.onNodeWithTag("item_name").performTextInput(name); rule.onNodeWithTag("item_price").performTextInput(price)
            rule.onNodeWithTag("item_count").performTextClearance(); rule.onNodeWithTag("item_count").performTextInput(count)
            rule.onNodeWithTag("form_save").performClick()
            rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.outings.single().items.any { it.name == name } }
        }
        item("Rice", "10000", "3"); item("Fish", "20000", "1")
        fun tap(tag: String, done: (Outing) -> Boolean) { rule.onNodeWithTag(tag).performScrollTo().performClick(); rule.waitUntil(WAIT) { rule.waitForIdle(); done(app.ui.value!!.finance!!.outings.single()) } }
        tap("eats_0_all") { it.items[0].eaters.size == 3 }
        tap("eats_1_1") { it.items[1].eaters == setOf(1) }
        rule.onNodeWithTag("extras").performScrollTo().performClick()
        waitFor(hasTestTag("extra_1"))
        rule.onNodeWithTag("extra_1").performScrollTo().performTextInput("5000")
        rule.onNodeWithTag("form_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.outings.single().service == 5_000L }
        inBothThemes("outing")
        val x = app.ui.value!!.finance!!.outings.single()
        assertEquals(listOf(11_000L, 33_000L, 11_000L), x.bill.shares.map { it.total })
        val text = outingText(x, app.ui.value!!.formatter)
        assertEquals(true, "Sara" in text && "33,000" in text && "3 × Rice" in text, text)
    }

    @Test
    fun commitmentsShowWhatIsLeft() {
        val vm = application.koin.get<TogetherViewModel>()
        val together = application.koin.get<RoomTogetherRepository>()
        runBlocking {
            val cash = ledger.accounts().first().first().id
            val first = Clock.today().withDayClamped(1).plusMonths(-2)
            together.saveInstallment(Installment(name = "Phone", total = 1_200_000, count = 12, paid = 2, every = Recurrence(Frequency.MONTHLY, 1, first), accountId = cash))
            together.saveCircle(SavingsCircle(name = "Work", share = 100_000, members = 10, turn = 3, paid = 2, every = Recurrence(Frequency.MONTHLY, 1, first), accountId = cash))
        }
        show { s -> CommitmentsScreen(s, vm, {}) {} }
        waitFor(hasTestTag("pay_Phone"))
        inBothThemes("commitments")
        rule.onNodeWithTag("pay_Phone").performScrollTo().performClick()
        waitFor(hasTestTag("pay_line")); rule.saveScreenshot("installment_pay_light")
        rule.onNodeWithTag("form_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.installments.single().paid == 3 }
        rule.onNodeWithTag("receive_Work").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.circles.single().received }
        rule.onNodeWithTag("add_commitment").performClick()
        sees("An installment plan")
    }

    @Test
    fun oneSentenceMakesSeveralEntries() {
        show { s -> QuickAddHost(quick, s) }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance != null }
        val before = app.ui.value!!.finance!!.transactions.size
        quick.openText("9 coffee and 25 fuel", TxSource.VOICE)
        waitFor(hasTestTag("batch_1"))
        rule.saveScreenshot("quick_add_several")
        assertEquals(listOf(9L, 25L), quick.ui.value.batch.map { it.amount })
        rule.onNodeWithTag("batch_thousands").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); quick.ui.value.batch.map { it.amount } == listOf(9_000L, 25_000L) }
        rule.onNodeWithTag("batch_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.transactions.size == before + 2 }
    }

    @Test
    fun aMissingCategoryIsMadeOnTheSpot() {
        show { s -> QuickAddHost(quick, s) }
        quick.openNew()
        waitFor(hasTestTag("category_box"))
        rule.onNodeWithTag("category_box").performScrollTo().performClick()
        waitFor(hasTestTag("category_search"))
        rule.onNodeWithTag("category_search").performTextInput("Beekeeping")
        waitFor(hasTestTag("create_category"))
        rule.saveScreenshot("category_create")
        rule.onNodeWithTag("create_category").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); val id = quick.ui.value.categoryId; id != null && app.ui.value!!.finance!!.category(id)?.name == "Beekeeping" }
    }

    @Test
    fun aReportLeadsToItsEntries() {
        var route by mutableStateOf("")
        show { s ->
            if (route.isEmpty()) ReportsScreen(s, {}, "LAST_12_MONTHS") { route = it }
            else android.net.Uri.parse("mizan://x/$route").let { u -> RecordsScreen(s, Period(CalendarDate.parse(u.getQueryParameter("from")!!), CalendarDate.parse(u.getQueryParameter("to")!!)), false, u.getQueryParameter("category")!!.toLong().takeIf { it > 0 }, u.getQueryParameter("all") == "true", u.getQueryParameter("exact") == "true", {}, {}) {} }
        }
        waitFor(hasTestTag("report_total"))
        val s = app.ui.value!!.finance!!
        val top = SpendingReport.build(s.analytics, ReportRange.LAST_12_MONTHS.period(s.today), false, s.today).parts.first { it.parts.isEmpty() }
        rule.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(hasTestTag("part_${top.name}"))
        rule.onNodeWithTag("part_${top.name}").performScrollTo().performClick()
        waitFor(hasTestTag("records_total"))
        // The entries of the page add up to the figure that was tapped.
        fun written() = rule.onNodeWithTag("records_total").fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("").orEmpty().filter { it.isDigit() }
        val expected = app.ui.value!!.formatter.money(top.amount).filter { it.isDigit() }
        runCatching { rule.waitUntil(WAIT) { rule.waitForIdle(); written() == expected } }
        assertEquals(expected, written(), "${top.name}: $route")
        inBothThemes("records")
    }

    @Test
    fun smallDinarFiguresBecomeThousands() {
        show { s -> QuickAddHost(quick, s) }
        quick.openNew()
        waitFor(hasTestTag("key_2"))
        for (k in listOf("2", "5")) rule.onNodeWithTag("key_$k").performClick()
        waitFor(hasTestTag("thousands"))
        rule.saveScreenshot("quick_add_thousands_light")
        rule.onNodeWithTag("thousands").performClick()
        rule.waitUntil(WAIT) { quick.ui.value.expression == "25000" }
    }

    @Test
    fun theDollarCardComparesBothRates() {
        runBlocking { db.fx().upsert(listOf(FxRateEntity("USD", "IQD", Clock.today(), false, 1_200 * Fx.SCALE))) }
        show { s -> DollarCard(s, plan) }
        // The street rate of the test household is 1 310.
        waitFor(hasContentDescription("131,000", substring = true))
        sees("120,000", substring = true)
        sees("The market is", substring = true)
        rule.saveScreenshot("dollar_card_light")
        rule.onNode(hasText("Today's rate")).performClick()
        rule.waitForIdle()
        plan.saveDollarPrice(150_000) {}
        waitFor(hasContentDescription("150,000", substring = true))
    }

    @Test
    fun theMarketPriceComesFromTheChannel() {
        val now = Clock.now()
        fun page(vararg posts: Pair<Long, String>) = posts.joinToString("") { (at, text) ->
            """<div data-post="PMCgroup/$at"><div class="tgme_widget_message_text js-message_text" dir="auto">$text</div><time datetime="${java.time.Instant.ofEpochMilli(at).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)}" class="time">x</time></div>"""
        }
        val fx = application.koin.get<FxRepository>()
        fun read(html: String?) = runBlocking { StreetRateCheck.run(settings, fx) { html } }
        runBlocking {
            db.fx().upsert(listOf(FxRateEntity("USD", "IQD", Clock.today(), false, 1_310 * Fx.SCALE)))
            settings.update { it.copy(streetOn = true, streetUsed = true) }
        }
        assertEquals(StreetRateCheck.Result.UPDATED, read(page(now - 30 * 3_600_000L to "100&#036;=168,400", now to "100&#036;=168,600<br/>100€=106&#036;/107&#036;")))
        show { s -> DollarCard(s, plan) }
        waitFor(hasContentDescription("168,600", substring = true))
        sees("Market in Sulaymaniyah", substring = true)
        sees("131,000", substring = true)
        sees("The market is", substring = true)
        inBothThemes("dollar_live")
        assertEquals(1_686 * Fx.SCALE, runBlocking { fx.rate("USD", "IQD") })
        // Without a connection, or with a page that says nothing, the last price stays.
        assertEquals(StreetRateCheck.Result.OFFLINE, read(null))
        assertEquals(StreetRateCheck.Result.NO_PRICE, read("<html></html>"))
        assertEquals(1_686 * Fx.SCALE, runBlocking { settings.now().street })
        // One tap counts the money at the international rate, while the market price stays on the card.
        rule.onNodeWithTag("use_international").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { fx.rate("USD", "IQD") } == 1_310 * Fx.SCALE }
        read(page(now to "100&#036;=169,000"))
        waitFor(hasContentDescription("169,000", substring = true))
        assertEquals(1_310 * Fx.SCALE, runBlocking { fx.rate("USD", "IQD") })
        rule.onNodeWithTag("use_street").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { fx.rate("USD", "IQD") } == 1_690 * Fx.SCALE }
    }

    @Test
    fun missingCashBecomesSpending() {
        var left = false
        show { s -> CashCheckScreen(s, plan) { left = true } }
        runBlocking { ledger.reconcile(ledger.accounts().first().first { it.name == "Cash" }.id, 100_000, Clock.today(), "") }
        val cash = runBlocking { ledger.balances().first().first { it.account.name == "Cash" } }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance?.balances?.any { it.account.name == "Cash" && it.current == 100_000L } == true }
        waitFor(hasTestTag("counted_${cash.account.id}"))
        rule.onNodeWithTag("counted_${cash.account.id}").performTextInput("0")
        rule.waitForIdle()
        fun money(v: Long) = app.ui.value!!.formatter.money(v, "IQD")
        rule.onNodeWithTag("gap").assertTextEquals("${money(cash.current)} less than expected")
        rule.onNodeWithTag("counted_${cash.account.id}").performTextReplacement("${cash.current + 4_000}"); rule.waitForIdle()
        rule.onNodeWithTag("gap").assertTextEquals("${money(4_000)} more than expected")
        inBothThemes("cash_check")
        rule.onNodeWithTag("counted_${cash.account.id}").performTextReplacement("${cash.current}"); rule.waitForIdle()
        rule.onNodeWithTag("gap").assertTextEquals("Matches expected balance")
        plan.cashCheck(mapOf(cash.account.id to cash.current - 7_000), true, "Not written down") { left = true }
        rule.waitUntil(WAIT) { rule.waitForIdle(); left }
        val now = runBlocking { ledger.balances().first().first { it.account.name == "Cash" } }
        assertEquals(cash.current - 7_000, now.current)
        assertEquals(TxType.EXPENSE, runBlocking { ledger.transactions().first() }.first { it.payee == "Not written down" }.type)
    }

    @Test
    fun generatorBillFollowsThePriceOfAnAmpere() {
        val account = runBlocking { ledger.accounts().first().first().id }
        show { s -> RecurringScreen(s, plan, {}, {}) }
        waitFor(hasTestTag("preset_generator"))
        rule.onNodeWithTag("preset_generator").performScrollTo().performClick()
        waitFor(hasTestTag("amps"))
        rule.saveScreenshot("generator_light")
        fun bills() = runBlocking { app.ui.value!!.finance!!.context.recurring.filter { it.name == "Generator" } }
        plan.saveGenerator(5_000, 12_000, account, null, Clock.today().plusDays(9), "Generator") {}
        rule.waitUntil(WAIT) { rule.waitForIdle(); bills().singleOrNull()?.amount == 60_000L }
        // Next month's price changes the same bill instead of adding a second one.
        plan.saveGenerator(5_000, 14_000, account, null, Clock.today().plusDays(9), "Generator") {}
        rule.waitUntil(WAIT) { rule.waitForIdle(); bills().singleOrNull()?.amount == 70_000L }
    }

    @Test
    fun theYearHasAPictureWithoutAmounts() {
        show { s -> YearScreen(s, {}) {} }
        sees("Kept")
        inBothThemes("year")
        scrollTo("Share your year")
        val s = app.ui.value!!
        val review = YearReview.of(Clock.today().year, s.finance!!.analytics, s.finance!!.transactions, Clock.today())
        val written = YearPicture.facts(review, s.formatter).joinToString { it.first + it.second }
        for (secret in listOf(review.income, review.spend, review.saved)) assertEquals(false, s.formatter.money(secret) in written)
        assertEquals(false, review.topMerchant!!.name in written)
        val picture = YearPicture.draw(review, s.formatter)
        java.io.File("build/screenshots").mkdirs()
        java.io.File("build/screenshots/year_picture.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun anEmptyBudgetScreenSuggestsLimits() {
        runBlocking { application.koin.get<RoomLedgerRepository>().let { l -> application.koin.get<RoomPlanningRepository>().budgets().first().forEach { b -> l.moveToTrash(TrashKind.BUDGET, b.id) } } }
        show { s -> BudgetsScreen(s, plan, application.koin.get(), PaddingValues(), null) {} }
        waitFor(hasTestTag("accept_ideas"))
        rule.saveScreenshot("budget_ideas_light")
        rule.onNodeWithTag("accept_ideas").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { application.koin.get<RoomPlanningRepository>().budgets().first() }.size == 3 }
    }

    @Test
    fun everyMainScreenWorksInArabic() {
        runBlocking { settings.update { it.copy(language = "ar") } }
        var page by mutableStateOf("home")
        show { s ->
            when (page) {
                "home" -> HomeScreen(s, app, plan, quick, PaddingValues()) {}
                "insights" -> InsightsScreen(s, PaddingValues()) {}
                "transactions" -> TransactionsScreen(s, transactions, quick, PaddingValues(), wide = false, onBack = null) {}
                "budgets" -> BudgetsScreen(s, plan, application.koin.get(), PaddingValues(), null) {}
                "savings" -> SavingsScreen(s, {}) {}
                "settings" -> SettingsScreen(s, tools, {}) {}
                "year" -> YearScreen(s, {}) {}
                "alerts" -> AlertsScreen(s, app, tools, {}) {}
                "bills" -> RecurringScreen(s, plan, {}, {})
                "setup" -> SetupScreen(s, app, {}) {}
                "account" -> AccountScreen(s.settings, application.koin.get()) {}
                "onboarding" -> OnboardingScreen(s.settings, app, {}) {}
            }
        }
        val titles = mapOf("home" to "المتاح للصرف", "insights" to "التحليلات", "transactions" to "القيود", "budgets" to "الحدود", "savings" to "الادخار", "settings" to "الإعدادات", "year" to "السنة في لمحة", "alerts" to "تنبيهات المصرف", "bills" to "الفواتير والدخل", "setup" to "إعداد البداية", "account" to "الحساب", "onboarding" to "اعرف كم تستطيع أن تصرف")
        for ((name, title) in titles) {
            page = name
            sees(title)
            rule.waitForIdle()
            rule.saveScreenshot("ar_$name")
        }
        page = "insights"
        sees("نظرة عامة")
        rule.waitUntil(WAIT) { rule.waitForIdle(); runCatching { scrollTo("أين ذهب المال") }.isSuccess }
        rule.saveScreenshot("ar_insights_flow")
        val s = app.ui.value!!
        assertEquals(true, s.formatter.strings.rtl)
        YearPicture.draw(YearReview.of(Clock.today().year, s.finance!!.analytics, s.finance!!.transactions, Clock.today()), s.formatter).let { b -> java.io.File("build/screenshots/ar_year_picture.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test
    fun monthsAreSwipedInTheEntryList() {
        show { s -> TransactionsScreen(s, transactions, quick, PaddingValues(), wide = false, onBack = null) {} }
        sees("All months")
        val bar = rule.onNodeWithTag("month_bar")
        bar.performTouchInput { swipeRight() }
        rule.waitUntil(WAIT) { transactions.filter.value.period == TimeRanges.monthOf(Clock.today()) }
        bar.performTouchInput { swipeRight() }
        val earlier = TimeRanges.monthOf(TimeRanges.monthOf(Clock.today()).start.plusDays(-1))
        rule.waitUntil(WAIT) { transactions.filter.value.period == earlier }
        rule.saveScreenshot("transactions_month_light")
        repeat(2) { bar.performTouchInput { swipeLeft() }; rule.waitForIdle() }
        rule.waitUntil(WAIT) { transactions.filter.value.period == null }
        sees("All months")
    }

    @Test
    fun insightsShowOneSideOfTheMoney() {
        runBlocking {
            val s = ledger.accounts().first().first { it.name == "Bank account" }
            ledger.saveAll(listOf(EntryDraft(type = TxType.EXPENSE, accountId = s.id, amount = 77_000, date = Clock.today(), utcMillis = Clock.now(), payee = "Web hosting", scope = TxScope.BUSINESS)))
        }
        var opened = ""
        show { s -> InsightsScreen(s, PaddingValues()) { opened = it } }
        waitFor(hasText("Business"))
        rule.onNode(hasText("Business")).performClick()
        sees("77,000", substring = true)
        rule.saveScreenshot("insights_business_light")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("insights_left"))
        rule.onNodeWithTag("insights_left").performClick()
        rule.waitUntil(WAIT) { opened.endsWith("&scope=BUSINESS") }
    }

    @Test
    fun settings() {
        show { s -> SettingsScreen(s, tools, {}) {} }
        sees("How you sort your money")
        inBothThemes("settings")
        scrollTo("Security and privacy")
    }

    @Test
    fun aSubcategoryIsTwoTapsAway() {
        show { s -> QuickAddHost(quick, s) }
        quick.openNew()
        waitFor(hasTestTag("quick_save"))
        val box = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        fun picked() = app.ui.value?.finance?.category(quick.ui.value.categoryId)?.name
        rule.onNodeWithTag("category_box").performScrollTo().performClick()
        waitFor(hasTestTag("category_list"))
        rule.saveScreenshot("quick_add_list")
        fun row(tag: String) { rule.onNodeWithTag("category_list").performScrollToNode(hasTestTag(tag)); rule.onNodeWithTag(tag).performClick(); rule.waitForIdle() }
        row("pick_Vehicle")
        rule.saveScreenshot("quick_add_list_open")
        row("pick_Parking")
        rule.runOnIdle { assertEquals("Parking", picked()) }
        rule.onNodeWithTag("category_list").assertDoesNotExist()
        sees("Car · Parking")
        rule.saveScreenshot("quick_add_vehicle")
        // The category itself can be chosen as well, and the search finds a subcategory by its own name.
        rule.onNodeWithTag("category_box").performScrollTo().performClick()
        waitFor(hasTestTag("category_list"))
        row("general_Vehicle")
        rule.runOnIdle { assertEquals("Vehicle", picked()) }
        rule.onNodeWithTag("category_box").performScrollTo().performClick()
        rule.onNodeWithTag("category_search").performTextInput("dent")
        waitFor(hasText("Health · Dentist"))
        rule.onNodeWithTag("pick_Dentist").performClick()
        rule.runOnIdle { assertEquals("Dentist", picked()) }
        // One of the categories used most is a single tap, and a second tap takes it back.
        rule.onNode(hasText("Groceries") and box).performScrollTo().performClick()
        rule.runOnIdle { assertEquals("Groceries", picked()) }
        rule.onNode(hasText("Groceries") and box).performClick()
        rule.runOnIdle { assertEquals(null, picked()) }
    }

    @Test
    fun everyToolIsFoundOnOnePage() {
        var opened = ""
        show { s -> ToolsHubScreen(s.settings, app, PaddingValues()) { opened = it } }
        sees("Used most")
        scrollTo("Rules")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tools_search"))
        inBothThemes("tools")
        rule.onNodeWithTag("tools_search").performTextInput("pin")
        waitFor(hasText("Security and privacy"))
        rule.onNodeWithText("Security and privacy").performClick()
        rule.runOnIdle { assertEquals("security", opened) }
    }

    @Test
    fun aNewPersonSeesTheFirstSteps() {
        runBlocking(kotlinx.coroutines.Dispatchers.IO) { db.clearAllTables() }
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {} }
        sees("Get started")
        sees("Add your salary")
        inBothThemes("home_new")
        scrollTo("Hide")
        rule.onNodeWithText("Hide").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { settings.now().startHidden } }
    }

    /** What was ticked is what is in the list afterwards. Going back asks, and neither answer surprises. */
    @Test
    fun readyCategoriesAreSavedAndNeverLost() {
        runBlocking { ledger.categories().first().first { it.name == "Parking" }.let { ledger.moveToTrash(TrashKind.CATEGORY, it.id) } }
        fun all() = runBlocking { ledger.categories().first() }
        fun seen(name: String) = all().any { it.name == name && !it.archived }
        fun tick(name: String) { rule.onNodeWithTag("take_$name").performScrollTo().performClick(); rule.waitForIdle() }
        val entries = runBlocking { ledger.transactions().first() }.size
        show { s -> CategoriesScreen(s, plan, {}) {} }
        waitFor(hasTestTag("categories_list"))
        rule.saveScreenshot("categories")
        fun open() { scrollTo("Ready categories"); rule.onNodeWithText("Ready categories").performClick(); waitFor(hasTestTag("save_ready")); rule.waitForIdle() }
        open()
        inBothThemes("category_library")
        // One main category is missing and one subcategory was deleted.
        assertEquals(false, seen("Business") || seen("Parking"))
        rule.onNodeWithText("Save 29 categories").assertIsDisplayed()
        tick("Pets")
        rule.onNodeWithText("Save 28 categories").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        waitFor(hasTestTag("unsaved")); rule.saveScreenshot("category_library_unsaved")
        rule.onNodeWithTag("unsaved_discard").performClick()
        waitFor(hasTestTag("categories_list")); assertEquals(true, seen("Pets"))
        // The same again, this time kept from the question.
        open(); tick("Pets")
        rule.onNodeWithContentDescription("Back").performClick(); waitFor(hasTestTag("unsaved"))
        rule.onNodeWithTag("unsaved_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); !seen("Pets") }
        assertEquals(true, all().any { it.name == "Pets" }, "hidden, not deleted")
        // The button that is always there.
        waitFor(hasScrollToNodeAction()); open(); tick("Business")
        rule.onNodeWithTag("save_ready").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); seen("Business") && seen("Advertising") }
        assertEquals(false, seen("Pets"))
        // One tap for everything that is missing or hidden.
        waitFor(hasScrollToNodeAction()); open()
        rule.onNodeWithTag("add_all_ready").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); ReadyCategories.left(all()).isEmpty() }
        assertEquals("Vehicle", all().first { x -> x.id == all().single { it.name == "Parking" }.parentId }.name)
        sees("Save 30 categories")
        assertEquals(entries, runBlocking { ledger.transactions().first() }.size)
    }

    @Test
    fun chooseWhatYouSeeHoldsEveryCategory() {
        show { s -> HideCategories(s, setOf(CategoryKind.EXPENSE)) {} }
        waitFor(hasTestTag("show_Business"))
        inBothThemes("choose_seen")
        // Business was never added. It is there to be ticked all the same.
        rule.onNodeWithTag("show_Business").performScrollTo().performClick(); rule.onNodeWithTag("show_Pets").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Save", substring = true).performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { ledger.categories().first() }.let { l -> l.any { it.name == "Business" && !it.archived } && l.any { it.name == "Pets" && it.archived } } }
    }

    @Test
    fun homeOffersTheMissingCategoriesOnce() {
        runBlocking { settings.update { it.copy(readyAsked = false) } }
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {} }
        waitFor(hasTestTag("add_all_ready")); rule.saveScreenshot("home_missing")
        rule.onNodeWithTag("add_all_ready").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { settings.now().readyAsked && ledger.categories().first().count { it.parentId == null && !it.archived } >= 30 } }
    }

    @Test
    fun anyToolStandsOnTheBottomBar() {
        fun bar() = barOf(runBlocking { settings.now() })
        show { s -> BottomBarScreen(s.settings, app) {} }
        waitFor(hasTestTag("slot_2"))
        inBothThemes("bottom_bar_edit")
        fun put(slot: Int, route: String) {
            rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("slot_$slot")); rule.onNodeWithTag("slot_$slot").performClick()
            rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("bar_$route")); rule.onNodeWithTag("bar_$route").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            rule.waitUntil(WAIT) { rule.waitForIdle(); bar()[slot] == route }
        }
        put(2, "reports"); put(1, "insights")
        assertEquals(listOf("home", "insights", "reports", "tools"), bar())
        // One that is on the bar already changes places.
        put(0, "tools"); assertEquals(listOf("tools", "insights", "reports", "home"), bar())
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("reset_bar")); rule.onNodeWithTag("reset_bar").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitUntil(WAIT) { rule.waitForIdle(); bar() == BottomTabs.DEFAULT }
    }

    /** What the owner asked for, word for word. Each one happens without another tap and is taken back with one. */
    @Test
    fun theAssistantDoesWhatItIsTold() {
        val copilot = application.koin.get<CopilotViewModel>()
        show { s -> CopilotScreen(s, copilot, plan, false, {}) {} }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.finance != null }
        fun ask(q: String) { val n = copilot.turns.value.size; copilot.ask(q, app.ui.value!!.formatter); rule.waitUntil(WAIT) { rule.waitForIdle(); copilot.turns.value.getOrNull(n)?.let { it.done != null && !it.busy } == true }; waitFor(hasTestTag("change_undo")) }
        fun missing() = runBlocking { ReadyCategories.left(ledger.categories().first()) }
        assertEquals(true, missing().isNotEmpty())
        ask("add all categories"); assertEquals(emptyList(), missing()); rule.saveScreenshot("assistant_all_categories")
        val before = runBlocking { ledger.transactions().first() }.size
        ask("add 7,000 IQD expense"); assertEquals(before + 1, runBlocking { ledger.transactions().first() }.size)
        ask("put Reports on the bottom toolbar"); assertEquals(true, "reports" in barOf(runBlocking { settings.now() }))
        ask("Move Accounts to the bottom of Home"); assertEquals(HomeCard.ACCOUNTS, runBlocking { settings.now() }.let { s -> s.homeCards.last { it !in s.hiddenCards } })
        ask("Switch to Pure AMOLED"); assertEquals(ThemeMode.OLED, runBlocking { settings.now() }.theme)
        rule.saveScreenshot("assistant_done_amoled")
        rule.onAllNodesWithTag("change_undo").onLast().performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { settings.now() }.theme == ThemeMode.LIGHT }
        // Nothing is ever just refused.
        copilot.ask("put the thing over there", app.ui.value!!.formatter)
        rule.waitUntil(WAIT) { rule.waitForIdle(); copilot.turns.value.last().answer?.next?.isNotEmpty() == true }
        copilot.viewModelScope.cancel()
    }

    private fun type(digits: List<String>) { for (key in digits) rule.onNodeWithTag("key_$key").performClick() }
    private fun saveQuick() {
        rule.onNodeWithTag("quick_save").assertIsEnabled().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); !quick.ui.value.open }
    }
    private fun balanceOf(name: String) = runBlocking { ledger.balances().first() }.first { it.account.name == name }.current
    private fun limits() = runBlocking { application.koin.get<RoomPlanningRepository>().budgets().first() }.associate { it.name to it.limit }
    private fun roll(tag: String) = rule.onNode(hasTestTag("home_cards") or hasScrollToNodeAction()).performScrollToNode(hasTestTag(tag))

    @Test
    fun theFourButtonsAndThePillsLeadSomewhere() {
        runBlocking { settings.update { it.copy(hiddenCards = it.hiddenCards - HomeCard.ACTIONS) } }
        val opened = ArrayList<String>()
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) { opened += it } }
        for (tag in listOf("act_expense", "act_income", "act_savings", "act_categories", "pill_income", "pill_expenses", "pill_savings", "pill_remaining")) waitFor(hasTestTag(tag))
        // What remains is the everyday money that is really there.
        val f = app.ui.value!!.finance!!
        val p = f.context.period
        assertEquals(131_000L, f.moved(p))
        waitFor(hasText(app.ui.value!!.formatter.money(balanceOf("Cash") + balanceOf("Bank account"))))
        for (tag in listOf("act_categories", "pill_income", "pill_expenses", "pill_savings", "pill_remaining")) rule.onNodeWithTag(tag).performClick()
        val range = "from=${p.start}&to=${p.end}"
        rule.runOnIdle { assertEquals(listOf("categories", "transactions?type=INCOME&$range", "transactions?type=EXPENSE&spent=1&$range", "savings", "transactions?$range"), opened) }
        rule.onNodeWithTag("act_expense").performClick()
        rule.waitUntil(WAIT) { quick.ui.value.let { it.open && it.type == TxType.EXPENSE } }
    }

    @Test
    fun aSalaryIsTwoTapsAndAnAmount() {
        runBlocking { settings.update { it.copy(hiddenCards = it.hiddenCards - HomeCard.ACTIONS) } }
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {}; QuickAddHost(quick, s) }
        waitFor(hasTestTag("act_income"))
        rule.onNodeWithTag("act_income").performClick()
        waitFor(hasTestTag("quick_save"))
        rule.runOnIdle { assertEquals("Salary", app.ui.value?.finance?.category(quick.ui.value.categoryId)?.name) }
        type(listOf("9", "0", "0", "000"))
        rule.saveScreenshot("add_salary_light")
        val before = balanceOf("Bank account")
        saveQuick()
        val saved = runBlocking { ledger.transactions().first() }.first { it.amount == 900_000L }
        assertEquals(TxType.INCOME, saved.type)
        // It goes where the last salary went, and Mizan offers to divide it.
        assertEquals(before + 900_000L, balanceOf("Bank account"))
        assertEquals(true, quick.divide.value)
    }

    @Test
    fun savingIsAnAmountAndAPlace() {
        runBlocking { settings.update { it.copy(hiddenCards = it.hiddenCards - HomeCard.ACTIONS) } }
        show { s -> HomeScreen(s, app, plan, quick, PaddingValues()) {}; QuickAddHost(quick, s) }
        waitFor(hasTestTag("act_savings"))
        val before = app.ui.value!!.finance!!.context.safe.total
        rule.onNodeWithTag("act_savings").performClick()
        waitFor(hasTestTag("save_account_Dollar savings"))
        rule.onNodeWithTag("quick_save").assertIsNotEnabled()
        type(listOf("2", "6", "2", "000"))
        rule.saveScreenshot("add_savings_light")
        val cash = balanceOf("Cash"); val dollars = balanceOf("Dollar savings")
        saveQuick()
        // 262,000 dinars at 1,310 are 200 dollars.
        assertEquals(cash - 262_000L, balanceOf("Cash"))
        assertEquals(dollars + 200_00L, balanceOf("Dollar savings"))
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.let { it.moved(it.context.period) } == 393_000L }
        assertEquals(true, app.ui.value!!.finance!!.context.safe.total < before)

        // A goal started from inside the form is chosen at once and grows with the same tap on Save.
        quick.openSavings()
        waitFor(hasTestTag("new_goal"))
        rule.onNodeWithTag("new_goal").performScrollTo().performClick()
        waitFor(hasTestTag("goal_name"))
        rule.onNodeWithTag("goal_name").performTextInput("Wedding")
        rule.onNodeWithTag("goal_target").performTextInput("5000000")
        rule.saveScreenshot("new_goal_light")
        rule.onNodeWithTag("form_save").performClick()
        waitFor(hasTestTag("save_goal_Wedding"))
        rule.waitUntil(WAIT) { rule.waitForIdle(); quick.ui.value.goalId != null }
        type(listOf("1", "3", "1", "000"))
        rule.saveScreenshot("add_savings_goal_light")
        saveQuick()
        assertEquals(131_000L, runBlocking { application.koin.get<RoomPlanningRepository>().goals().first() }.first { it.name == "Wedding" }.saved)
        assertEquals(dollars + 300_00L, balanceOf("Dollar savings"))
    }

    @Test
    fun categoriesAreNamedSortedAndHidden() {
        show { s -> CategoriesScreen(s, plan, {}) {} }
        waitFor(hasTestTag("add_category"))
        // Nothing here asks for a limit: that is the other page.
        rule.onNodeWithTag("limit_Groceries").assertDoesNotExist()
        rule.onNodeWithTag("add_category").performClick()
        waitFor(hasTestTag("category_name"))
        rule.onNodeWithTag("category_limit").assertDoesNotExist()
        rule.onNodeWithTag("category_name").performTextInput("Transportation")
        rule.onNode(hasText("Need") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).performScrollTo().performClick()
        rule.saveScreenshot("category_form_light")
        rule.onNodeWithTag("form_save").performClick()
        fun all() = runBlocking { ledger.categories().first() }
        rule.waitUntil(WAIT) { rule.waitForIdle(); all().any { it.name == "Transportation" && it.bucket == Bucket.NEEDS } }
        assertEquals("Food", all().let { l -> l.first { x -> x.id == l.first { it.name == "Snacks and sweets" }.parentId } }.name)
        val list = rule.onNodeWithTag("categories_list")
        fun order() = all().filter { it.parentId == null && it.kind == CategoryKind.EXPENSE && !it.archived }.map { it.name }
        assertEquals(listOf("Groceries", "Food"), order().take(2))
        list.performScrollToNode(hasTestTag("open_Food")); rule.onNodeWithTag("open_Food").performClick()
        list.performScrollToNode(hasTestTag("up_Food")); rule.onNodeWithTag("up_Food").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); order().take(2) == listOf("Food", "Groceries") }
        inBothThemes("categories_page")
        list.performScrollToNode(hasTestTag("hide_Food")); rule.onNodeWithTag("hide_Food").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); "Food" !in order() }
        rule.waitUntil(WAIT) { rule.waitForIdle(); runCatching { list.performScrollToNode(hasTestTag("unhide_Food")) }.isSuccess }; rule.onNodeWithTag("unhide_Food").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); "Food" in order() }
        assertTrue(all().let { l -> l.filter { x -> x.parentId == l.first { it.name == "Food" }.id }.let { p -> p.isNotEmpty() && p.none { it.archived } } })
    }

    @Test
    fun aSliceIsLookedAtBeforeItOpens() {
        val opened = ArrayList<String>()
        show { s -> InsightsScreen(s, PaddingValues()) { opened += it } }
        waitFor(hasTestTag("view_overview"))
        rule.waitUntil(WAIT) { rule.waitForIdle(); runCatching { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("category_ring")) }.isSuccess }
        // At the top of the ring, a little to the right, lies the first and largest slice.
        fun tap() { rule.onNodeWithTag("category_ring").performTouchInput { click(Offset(center.x + 10.dp.toPx(), 12.dp.toPx())) }; rule.waitForIdle() }
        tap()
        waitFor(hasTestTag("ring_picked")); assertEquals(emptyList<String>(), opened)
        rule.saveScreenshot("insights_ring_picked")
        // Beside the ring it is let go of.
        rule.onNodeWithTag("category_ring").performTouchInput { click(Offset(2.dp.toPx(), 2.dp.toPx())) }; rule.waitForIdle()
        rule.onNodeWithTag("ring_picked").assertDoesNotExist()
        tap(); tap()
        val s = app.ui.value!!.finance!!; val top = s.analytics.byCategory(s.context.period).first()
        assertEquals(listOf("transactions?from=${s.context.period.start}&to=${s.context.period.end}&category=${top.categoryId}"), opened)
        // The words in the middle open the same.
        rule.onNodeWithTag("ring_picked").performClick(); rule.runOnIdle { assertEquals(2, opened.size) }
    }

    @Test
    fun theSalaryQuestionWaitsForTheDayThatIsGiven() {
        val today = Clock.today()
        runBlocking { settings.update { it.copy(cycle = BudgetCycle.Monthly(today.day)) } }
        var open by mutableStateOf(true); var arrived = 0
        show { s -> if (open) SalaryQuestion(s, app, { open = false }) { arrived++ } }
        waitFor(hasTestTag("salary_here")); rule.saveScreenshot("salary_question")
        rule.onNodeWithTag("salary_here").performClick(); rule.runOnIdle { assertEquals(1, arrived) }
        rule.onNodeWithTag("salary_other").performClick()
        waitFor(hasTestTag("salary_in_3")); rule.saveScreenshot("salary_question_days")
        rule.onNodeWithTag("salary_in_3").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); !open && app.ui.value!!.finance!!.settings.nextSalaryPromptDate == today.plusDays(3).epochDay }
        val s = app.ui.value!!.finance!!
        assertEquals(false, s.asksForSalary); assertEquals(today.plusDays(3), s.context.safe.nextSalary); assertEquals(4, s.context.safe.daysRemaining); assertEquals(maxOf(0L, s.context.safe.total) / 4, s.context.safe.dailyAllowance)
    }

    @Test
    fun aSubscriptionHasAnEndAndSeveralReminders() {
        show { s -> SubscriptionsScreen(s, plan, {}) {} }
        waitFor(hasTestTag("subscriptions_month"))
        roll("sub_Phone plan"); rule.onNodeWithTag("sub_Phone plan").performClick()
        waitFor(hasTestTag("sub_name"))
        rule.onNodeWithText("It has an end date").performScrollTo().performClick()
        waitFor(hasTestTag("sub_ends"))
        for (d in listOf(7, 1)) rule.onNodeWithTag("remind_$d").performScrollTo().performClick()
        inBothThemes("subscription_form")
        rule.onNodeWithTag("form_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.finance!!.let { s -> s.subscriptions[s.context.recurring.first { it.name == "Phone plan" }.id]?.endsOn != null } }
        val s = app.ui.value!!.finance!!; val r = s.context.recurring.first { it.name == "Phone plan" }
        assertEquals(setOf(7, 3, 1, 0), s.subscriptions.getValue(r.id).reminders); assertEquals(true, r.active)
        fun plan() = app.ui.value!!.finance!!.context.recurring.first { it.name == "Phone plan" }
        // Paused and only reactivated: on again, with the same day, and nothing is paid.
        val before = balanceOf("Bank account")
        roll("pause_Phone plan"); rule.onNodeWithTag("pause_Phone plan").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); !plan().active }
        roll("pause_Phone plan"); rule.onNodeWithTag("pause_Phone plan").performClick()
        waitFor(hasTestTag("renew_free")); rule.saveScreenshot("subscription_renew")
        rule.onNodeWithTag("renew_free").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); plan().active }
        assertEquals(r.nextDate, plan().nextDate); assertEquals(before, balanceOf("Bank account"))
        // With a payment: it is there, and the next time begins.
        roll("pause_Phone plan"); rule.onNodeWithTag("pause_Phone plan").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); !plan().active }
        roll("pause_Phone plan"); rule.onNodeWithTag("pause_Phone plan").performClick()
        waitFor(hasTestTag("renew_pay"))
        rule.onNodeWithTag("renew_pay").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); balanceOf("Bank account") == before - 25_000L }
        assertEquals(r.id, runBlocking { ledger.transactions().first() }.first { it.amount == -25_000L && it.date == Clock.today() }.recurringId)
    }

    /** What was typed into a long form waits, also when its page is left. Quick Add starts fresh every time. */
    @Test
    fun aFormThatWasLeftComesBackAndQuickAddDoesNot() {
        var there by mutableStateOf(true)
        show { s -> if (there) DebtsScreen(s, plan, {}); QuickAddHost(quick, s) }
        waitFor(hasTestTag("add_debt")); rule.onNodeWithTag("add_debt").performClick()
        waitFor(hasTestTag("debt_name")); rule.waitUntil(WAIT) { rule.mainClock.advanceTimeBy(300); true }
        rule.onNodeWithTag("debt_name").performScrollTo().performTextInput("Ahmed"); rule.onNodeWithTag("debt_amount").performScrollTo().performTextInput("250000")
        rule.mainClock.advanceTimeBy(1_500); rule.waitForIdle()
        rule.runOnIdle { there = false }; rule.waitForIdle(); rule.runOnIdle { there = true }
        waitFor(hasTestTag("draft_card")); rule.saveScreenshot("draft_waits"); rule.onNodeWithTag("draft_card").performClick()
        waitFor(hasTestTag("clear_draft")); sees("Ahmed"); rule.saveScreenshot("draft_back")
        rule.onNodeWithTag("clear_draft").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodes(hasText("Ahmed")).fetchSemanticsNodes().isEmpty() }
        rule.runOnIdle { there = false }; rule.waitForIdle()

        rule.runOnIdle { quick.openNew() }; waitFor(hasTestTag("quick_save")); type(listOf("4", "5", "000"))
        rule.runOnIdle { quick.close() }; rule.waitUntil(WAIT) { rule.waitForIdle(); !quick.ui.value.open }
        rule.runOnIdle { quick.openNew() }; waitFor(hasTestTag("quick_save")); rule.runOnIdle { assertEquals("", quick.ui.value.expression) }
    }

    @Test
    fun aBillThatWaitsIsPaidFromTheEntries() {
        runBlocking { application.koin.get<RoomPlanningRepository>().saveRecurring(RecurringItem(name = "Water", type = TxType.EXPENSE, amount = 15_000, accountId = waitState().accounts.first { it.name == "Bank account" }.id, recurrence = Recurrence(Frequency.MONTHLY, 1, Clock.today().plusDays(1)), nextDate = Clock.today().plusDays(1), autoPost = false)) }
        val before = balanceOf("Bank account")
        show { s -> TransactionsScreen(s, transactions, quick, PaddingValues(), wide = false, onBack = null, plan = plan) {} }
        waitFor(hasTestTag("pay_now_Water")); inBothThemes("entries_pending")
        rule.onNodeWithTag("pay_now_Water").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); balanceOf("Bank account") == before - 15_000L || rule.onAllNodesWithTag("form_save").fetchSemanticsNodes().isNotEmpty() }
        if (balanceOf("Bank account") == before) rule.onNodeWithTag("form_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); balanceOf("Bank account") == before - 15_000L }
    }

    @Test
    fun toolsAreHiddenAndBroughtBack() {
        show { s -> ToolsHubScreen(s.settings, app, PaddingValues()) {} }
        fun page(tag: String) = rule.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasTestTag(tag))
        waitFor(hasTestTag("tools_search"))
        page("tool_zakat"); rule.onNodeWithTag("tool_zakat").performTouchInput { longClick() }
        waitFor(hasText("Hide")); rule.onNodeWithText("Hide").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.settings.hiddenTools == "zakat" }
        page("choose_tools"); rule.onNodeWithTag("choose_tools").performClick()
        waitFor(hasTestTag("show_all_tools")); rule.saveScreenshot("choose_tools")
        rule.onNodeWithTag("show_all_tools").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value!!.settings.hiddenTools.isEmpty() }
        // The choice is part of the copy that goes to the next phone.
        runBlocking { settings.update { it.copy(hiddenTools = "cards,zakat", nextSalaryPromptDate = 20_000, salaryAskedOn = 19_990) }; val copy = settings.portable(); settings.clear(); settings.restorePortable(copy); settings.now().let { assertEquals(Triple("cards,zakat", 20_000L, 19_990L), Triple(it.hiddenTools, it.nextSalaryPromptDate, it.salaryAskedOn)); assertEquals(false, it.tourSeen) } }
    }

    @Test
    fun theFullTourGoesThroughEveryPage() {
        var at = 0; val opened = ArrayList<String>(); var open by mutableStateOf(true)
        show { if (open) FullTour(0, { at = it }, { opened += it }) { open = false } }
        waitFor(hasTestTag("full_tour")); rule.saveScreenshot("full_tour")
        rule.onNodeWithTag("tour_next").performClick(); rule.waitUntil(WAIT) { rule.waitForIdle(); at == 1 }
        rule.onNodeWithTag("tour_open").performClick(); rule.runOnIdle { assertEquals(listOf(fullTour[1].route), opened) }
        rule.onNodeWithTag("tour_skip").performClick(); rule.waitUntil(WAIT) { rule.waitForIdle(); !open }
        // A page that is added later has to have its words here.
        val pages = (toolGroups + settingPlaces).flatMap { it.second }.map { it.route }.toSet()
        assertEquals(emptySet(), pages - tourTexts.keys); assertEquals(emptySet(), pages - fullTour.map { it.route }.toSet())
        assertEquals(listOf("home", "budgets", "insights", "tools", "copilot"), shortTour.map { it.route })
    }

    @Test
    fun aLimitIsChangedByTappingItsNumber() {
        show { s -> BudgetsScreen(s, plan, application.koin.get(), PaddingValues(), null) {} }
        sees("Limits")
        roll("limit_Food")
        rule.onNodeWithTag("limit_Food").performClick()
        waitFor(hasTestTag("limit_field"))
        rule.onNodeWithTag("limit_field").performTextReplacement("175000")
        rule.saveScreenshot("limit_inline_light")
        rule.onNodeWithTag("limit_done").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); limits()["Food"] == 175_000L }
        // Three digits are thousands in dinars, and a category without a limit gets one the same way.
        roll("limit_Health")
        rule.onNodeWithTag("limit_Health").performClick()
        waitFor(hasTestTag("limit_field"))
        rule.onNodeWithTag("limit_field").performTextReplacement("40")
        rule.onNodeWithTag("limit_thousands").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); limits()["Health"] == 40_000L && app.ui.value!!.finance!!.context.budgets.any { it.budget.limit == 40_000L } }
        roll("limit_Health")
        rule.onNodeWithTag("limit_Health").performClick()
        waitFor(hasTestTag("limit_field"))
        rule.onNodeWithTag("limit_field").performTextReplacement("")
        rule.onNodeWithTag("limit_done").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); "Health" !in limits() }
    }

    @Test
    fun anIncomeIsDividedOnOnePage() {
        var closed = false
        show { s -> DivideScreen(s, plan) { closed = true } }
        waitFor(hasTestTag("divide_total"))
        rule.saveScreenshot("divide_light")
        rule.onNodeWithTag("divide_502030").performClick()
        waitFor(hasTestTag("divide_left") and hasText("0", substring = true))
        inBothThemes("divide_filled")
        rule.onNodeWithTag("divide_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); closed }
        val f = app.ui.value!!.finance!!
        val mains = runBlocking { ledger.categories().first() }.filter { it.parentId == null }.associate { it.name to it.bucket }
        val now = limits()
        // The salary of 1,500,000: a fifth is the savings limit, and the rest is given out to the last dinar.
        assertEquals(300_000L, now["Savings"])
        assertEquals(1_500_000L, now.filterKeys { it in mains }.values.sum())
        assertEquals(750_000L, now.filterKeys { mains[it] == Bucket.NEEDS }.values.sum())
        assertEquals(60_000L, now["Fuel"])
    }

    @Test
    fun everyMainPageExplainsItself() {
        val opened = ArrayList<String>()
        var tour by mutableStateOf(false)
        show { s ->
            androidx.compose.runtime.CompositionLocalProvider(LocalHelp provides HelpActions({ opened += it }, salary = { opened += "salary" }, tour = { tour = true })) { HomeScreen(s, app, plan, quick, PaddingValues()) {} }
            if (tour) ShortTour({ tour = false })
        }
        waitFor(hasTestTag("help"))
        rule.onNodeWithTag("help").performClick()
        waitFor(hasTestTag("help_salary"))
        rule.onNodeWithTag("help_salary").performClick()
        waitFor(hasTestTag("help_do"))
        rule.saveScreenshot("help_light")
        rule.onNodeWithTag("help_do").performClick()
        rule.onNodeWithTag("help").performClick()
        waitFor(hasTestTag("help_ask"))
        rule.onNodeWithTag("help_ask").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(listOf("salary", "copilot"), opened) }
        rule.onNodeWithTag("help").performClick()
        waitFor(hasTestTag("help_tour"))
        rule.onNodeWithTag("help_tour").performScrollTo().performClick()
        waitFor(hasTestTag("tour"))
        rule.saveScreenshot("tour_light")
        repeat(4) { rule.onNodeWithTag("tour_next").performClick(); rule.waitForIdle() }
        waitFor(hasTestTag("tour_full"))
        rule.onNodeWithTag("tour_next").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); !tour }
        // Every page says what it is for and answers at least one question in three steps, and none twice.
        for (page in HelpPage.entries) { assertEquals(true, page.topics.isNotEmpty() && page.about.length > 15, page.name); assertEquals(page.topics.size, page.topics.distinct().size, page.name); page.topics.forEach { assertEquals(3, it.steps.size, it.name) } }
    }

    @Test
    fun quickAddSavesAnExpense() {
        show { s -> QuickAddHost(quick, s) }
        quick.openNew()
        waitFor(hasTestTag("quick_save"))
        rule.onNodeWithTag("quick_save").assertIsNotEnabled()
        for (key in listOf("1", "2", "0", "0", "0")) rule.onNodeWithTag("key_$key").performClick()
        sees("12,000", substring = true)

        rule.onNode(hasText("Groceries") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).performScrollTo().performClick()
        rule.runOnIdle { assertEquals("Groceries", app.ui.value?.finance?.category(quick.ui.value.categoryId)?.name) }
        inBothThemes("quick_add")

        rule.onNodeWithTag("quick_save").assertIsEnabled().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); !quick.ui.value.open }
        val saved = runBlocking { ledger.transactions().first() }.first { it.amount == -12_000L }
        assertEquals(TxType.EXPENSE, saved.type)
        assertEquals(Clock.today(), saved.date)
    }

    /** Home in themes of every collection, and an account, a category and a card in colours of their own. */
    @Test
    fun homeWearsManyThemes() {
        val looks = application.koin.get<LooksRepository>()
        val cash = runBlocking { ledger.accounts().first().first() }
        runBlocking { looks.style(Styled.ACCOUNT, cash.id, ItemStyle(second = 0xFF5B3FB8.toInt(), finish = Finish.METAL, emblem = "diamond")) }
        rule.setContent {
            KoinIsolatedContext(application) {
                val ui by app.ui.collectAsStateWithLifecycle(); val styles by looks.styles.collectAsStateWithLifecycle()
                ui?.let { u -> u.finance?.let { s -> MizanTheme(u.settings, u.formatter, styles) { HomeScreen(s, app, plan, quick, PaddingValues()) {} } } }
            }
        }
        sees("Safe to spend")
        for (id in listOf("emerald_obsidian", "aurora_borealis", "velvet_sunset", "solar_horizon", "glacier_breeze", "royal_gold_and_onyx", "warm_sand", "hyper_emerald_pulse", "infrared_horizon", "liquid_titanium_gold", "stealth_amber_terminal", "phantom_void")) {
            val dark = Themes.of(id)!!.dark
            runBlocking { looks.change { if (dark) it.copy(dark = id) else it.copy(light = id) }; settings.update { it.copy(theme = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) } }
            rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.settings == runBlocking { settings.now() } }
            rule.saveScreenshot("theme_home_$id")
        }
    }

    @Test
    fun appearanceIsChangedWithATap() {
        val vm = application.koin.get<LooksViewModel>()
        show { s -> AppearanceStudio(s.settings, app, vm, {}) {} }
        waitFor(hasTestTag("mini_mizan"))
        rule.saveScreenshot("appearance_light")
        scrollTo("Hairline"); rule.onNode(hasText("Hairline")).performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.settings?.look?.look == CardLook.HAIRLINE }
        for (x in listOf("DM Sans", "Floating", "Outlined")) { scrollTo(x); rule.onNode(hasText(x)).performClick(); rule.waitForIdle() }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.settings?.look?.let { it.font == "dm" && it.nav == NavStyle.PILL && it.icons == IconStyle.OUTLINED } == true }
        rule.saveScreenshot("appearance_changed")
    }

    @Test
    fun aThemeIsMadeRepairedAndSaved() {
        val vm = application.koin.get<LooksViewModel>(); val looks = application.koin.get<LooksRepository>()
        var left = false
        show { s -> ThemeStudio("aurora_borealis", s.settings, vm) { left = true } }
        waitFor(hasTestTag("studio_list"))
        rule.saveScreenshot("studio_dark")
        // A text nobody could read is noticed, and one tap repairs it.
        rule.runOnIdle { vm.change { it.copy(text = 0xFF20242C.toInt()) } }
        waitFor(hasTestTag("hard_to_read")); rule.saveScreenshot("studio_hard_to_read")
        rule.onNodeWithTag("fix_contrast").performClick()
        waitFor(hasTestTag("readable"))
        rule.onNodeWithTag("theme_undo").performClick(); waitFor(hasTestTag("hard_to_read")); rule.onNodeWithTag("theme_redo").performClick(); waitFor(hasTestTag("readable"))
        rule.onNodeWithTag("studio_list").performScrollToNode(hasTestTag("field_bg"))
        rule.onNodeWithTag("field_bg").performClick()
        waitFor(hasTestTag("color_wheel")); rule.saveScreenshot("color_picker")
        rule.onNodeWithTag("color_hex").performTextReplacement("#101828"); rule.waitForIdle()
        rule.onNodeWithTag("form_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); vm.draft.value?.tokens?.background == 0xFF101828.toInt() }
        rule.onNodeWithTag("save_theme").performClick()
        waitFor(hasTestTag("theme_name")); rule.onNodeWithTag("theme_name").performTextReplacement("Mine"); rule.waitForIdle()
        rule.onNodeWithTag("form_save").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); left }
        val made = runBlocking { looks.themes.first() }.single(); assertEquals("Mine", made.name); assertEquals(0xFF101828.toInt(), made.background)
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.settings?.look?.dark == made.id }
    }

    private fun show(content: @Composable (FinanceState) -> Unit) = rule.setContent {
        KoinIsolatedContext(application) {
            val ui by app.ui.collectAsStateWithLifecycle()
            val state = ui
            val finance = state?.finance
            if (state != null && finance != null) MizanTheme(state.settings, state.formatter) { content(finance) }
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        rule.waitUntil(WAIT) { rule.onAllNodes(matcher).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }

    private fun sees(text: String, substring: Boolean = false) = waitFor(hasText(text, substring = substring))

    /** Insights has three views. */
    private fun view(name: String) {
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("view_$name"))
        rule.onNodeWithTag("view_$name").performClick()
        rule.waitForIdle()
    }

    private fun scrollTo(text: String) {
        // Home also has rows that scroll sideways.
        rule.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasText(text))
    }

    private fun inBothThemes(name: String) {
        rule.saveScreenshot("${name}_light")
        runBlocking { settings.update { it.copy(theme = ThemeMode.DARK) } }
        rule.waitUntil(WAIT) { rule.waitForIdle(); app.ui.value?.settings?.theme == ThemeMode.DARK }
        rule.saveScreenshot("${name}_dark")
    }

    /** Four 30-day periods of an ordinary household, with the current one starting 20 days ago. */
    private suspend fun fill(planning: RoomPlanningRepository, fx: RoomFxRepository) {
        val today = Clock.today()
        val now = Clock.now()
        val cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 350_000, color = 0xFF2E7D6B.toInt(), pinned = true, openedOn = today.plusDays(-200)))
        val bank = ledger.saveAccount(Account(name = "Bank account", type = AccountType.BANK, currency = "IQD", openingBalance = 1_200_000, color = 0xFF3F7CAC.toInt(), openedOn = today.plusDays(-200)))
        val dollars = ledger.saveAccount(Account(name = "Dollar savings", type = AccountType.SAVINGS, currency = "USD", openingBalance = 1_500_00, color = 0xFFB0892F.toInt()))
        fx.setManual("USD", "IQD", 1_310 * Fx.SCALE, today.plusDays(-200))

        // Everything but one, so that there is something left to add.
        ledger.addCategories(Starter.setup(StarterTemplate.FIFTY_THIRTY_TWENTY).categories.filter { it.name != "Business" })
        // Subcategories last, so "Books" of Education and the like cannot take the place of a category.
        val categories = ledger.categories().first().sortedBy { it.parentId == null }.associate { it.name to it.id }

        val drafts = ArrayList<EntryDraft>()
        fun entry(category: String, amount: Long, daysAgo: Int, payee: String, account: Long = cash) {
            drafts += EntryDraft(
                type = if (category == "Salary") TxType.INCOME else TxType.EXPENSE, accountId = account, amount = amount, date = today.plusDays(-daysAgo), utcMillis = now - daysAgo * DAY,
                categoryId = categories.getValue(category), payee = payee,
            )
        }
        for (period in 0..3) {
            val back = 30 * period
            entry("Salary", 1_500_000, back + 20, "Monthly salary", bank)
            entry("Rent", 400_000, back + 19, "Landlord", bank)
            entry("Groceries", 42_500, back + 17, "City Market")
            entry("Utilities", 45_000, back + 15, "Home internet", bank)
            entry("Food", 18_000, back + 14, "Corner Grill")
            entry("Transport", 5_000, back + 12, "Taxi")
            entry("Groceries", 38_000 + 1_500L * period, back + 10, "City Market")
            entry("Entertainment", if (period == 0) 12_500 else 10_000, back + 9, "Streaming", bank)
            entry("Food", 24_500, back + 8, "Corner Grill")
            entry("Fuel", 30_000, back + 6, "Fuel station")
            entry("Coffee", 3_500, back, "Corner Cafe")
        }
        entry("Food", 95_000, 2, "Family dinner")
        drafts += EntryDraft(
            type = TxType.EXPENSE, accountId = cash, amount = 60_000, date = today.plusDays(-5), utcMillis = now - 5 * DAY, payee = "Hypermarket",
            splits = listOf(TxSplit(categoryId = categories.getValue("Groceries"), amount = 45_000), TxSplit(categoryId = categories.getValue("Household"), amount = 15_000)),
        )
        drafts += EntryDraft(
            type = TxType.EXPENSE, accountId = bank, amount = 25_000, date = today.plusDays(-1), utcMillis = now - DAY, categoryId = categories.getValue("Shopping"), payee = "Online order",
            status = TxStatus.PENDING,
        )
        drafts += EntryDraft(type = TxType.TRANSFER, accountId = bank, toAccountId = dollars, amount = 131_000, date = today.plusDays(-1), utcMillis = now - DAY, note = "Savings")
        ledger.saveAll(drafts)

        val start = today.plusDays(-20)
        planning.saveBudget(Budget(name = "Groceries", categoryIds = listOf(categories.getValue("Groceries")), limit = 250_000, startDate = start))
        planning.saveBudget(Budget(name = "Food", categoryIds = listOf(categories.getValue("Food")), limit = 120_000, startDate = start))
        planning.saveBudget(Budget(name = "Fuel", categoryIds = listOf(categories.getValue("Fuel")), limit = 60_000, startDate = start))
        planning.saveGoal(Goal(name = "Emergency fund", kind = GoalKind.EMERGENCY, target = 3_000_000, saved = 900_000, monthly = 150_000))
        planning.saveGoal(Goal(name = "Car insurance", kind = GoalKind.SINKING_FUND, target = 240_000, saved = 60_000, due = today.plusDays(120)))
        planning.saveDebt(Debt(name = "Car loan", balance = 4_000_000, aprBps = 1_200, minimum = 200_000, original = 6_000_000))
        val phone = today.plusDays(4)
        planning.saveRecurring(
            RecurringItem(name = "Phone plan", type = TxType.EXPENSE, amount = 25_000, accountId = bank, categoryId = categories.getValue("Utilities"), recurrence = Recurrence(Frequency.MONTHLY, 1, phone), nextDate = phone, subscription = true),
        )
        planning.saveShortcut(QuickShortcut(name = "Morning coffee", type = TxType.EXPENSE, amount = 3_500, accountId = cash, categoryId = categories.getValue("Coffee"), payee = "Corner Cafe"))
    }
}
