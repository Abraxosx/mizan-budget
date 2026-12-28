package app.mizan.budget.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.mizan.budget.BuildConfig
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.TransactionFilter
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.ui.screens.AccountPage
import app.mizan.budget.ui.screens.AccountScreen
import app.mizan.budget.ui.screens.AccountViewModel
import app.mizan.budget.ui.screens.AccountsScreen
import app.mizan.budget.ui.screens.AlertsScreen
import app.mizan.budget.ui.screens.AppearanceScreen
import app.mizan.budget.ui.screens.AssistantScreen
import app.mizan.budget.ui.screens.BackupScreen
import app.mizan.budget.ui.screens.BlueprintsScreen
import app.mizan.budget.ui.screens.BucketsViewModel
import app.mizan.budget.ui.screens.BudgetsScreen
import app.mizan.budget.ui.screens.BusinessScreen
import app.mizan.budget.ui.screens.CardsScreen
import app.mizan.budget.ui.screens.CashCheckScreen
import app.mizan.budget.ui.screens.ChangelogDialog
import app.mizan.budget.ui.screens.ChangesScreen
import app.mizan.budget.ui.screens.CommitmentsScreen
import app.mizan.budget.ui.screens.CopilotScreen
import app.mizan.budget.ui.screens.CopilotViewModel
import app.mizan.budget.ui.screens.DebtsScreen
import app.mizan.budget.ui.screens.DivideOffer
import app.mizan.budget.ui.screens.DivideScreen
import app.mizan.budget.ui.screens.EditHomeScreen
import app.mizan.budget.ui.screens.ExportScreen
import app.mizan.budget.ui.screens.FamilyEntriesScreen
import app.mizan.budget.ui.screens.FamilyMembersScreen
import app.mizan.budget.ui.screens.FamilyScreen
import app.mizan.budget.ui.screens.FamilyViewModel
import app.mizan.budget.ui.screens.GoalsScreen
import app.mizan.budget.ui.screens.HomeScreen
import app.mizan.budget.ui.screens.ImportScreen
import app.mizan.budget.ui.screens.ImportViewModel
import app.mizan.budget.ui.screens.InsightsScreen
import app.mizan.budget.ui.screens.IntegrityScreen
import app.mizan.budget.ui.screens.InvestmentsScreen
import app.mizan.budget.ui.screens.IousScreen
import app.mizan.budget.ui.screens.LicensesScreen
import app.mizan.budget.ui.screens.MonthCostScreen
import app.mizan.budget.ui.screens.OnboardingScreen
import app.mizan.budget.ui.screens.OutingScreen
import app.mizan.budget.ui.screens.OutingsScreen
import app.mizan.budget.ui.screens.OutlookScreen
import app.mizan.budget.ui.screens.PlanViewModel
import app.mizan.budget.ui.screens.PlannedScreen
import app.mizan.budget.ui.screens.QuickAddHost
import app.mizan.budget.ui.screens.QuickAddUi
import app.mizan.budget.ui.screens.QuickAddViewModel
import app.mizan.budget.ui.screens.RatesScreen
import app.mizan.budget.ui.screens.ReceiptsScreen
import app.mizan.budget.ui.screens.RecurringScreen
import app.mizan.budget.ui.screens.ReportsScreen
import app.mizan.budget.ui.screens.ReviewScreen
import app.mizan.budget.ui.screens.RulesScreen
import app.mizan.budget.ui.screens.SavingsScreen
import app.mizan.budget.ui.screens.SecurityScreen
import app.mizan.budget.ui.screens.SettingsScreen
import app.mizan.budget.ui.screens.SetupScreen
import app.mizan.budget.ui.screens.ShoppingListScreen
import app.mizan.budget.ui.screens.ShoppingListsScreen
import app.mizan.budget.ui.screens.ShoppingViewModel
import app.mizan.budget.ui.screens.ShortcutsScreen
import app.mizan.budget.ui.screens.SplitGroupScreen
import app.mizan.budget.ui.screens.SplitGroupsScreen
import app.mizan.budget.ui.screens.TagsScreen
import app.mizan.budget.ui.screens.TogetherViewModel
import app.mizan.budget.ui.screens.ToolsHubScreen
import app.mizan.budget.ui.screens.ToolsViewModel
import app.mizan.budget.ui.screens.TransactionScreen
import app.mizan.budget.ui.screens.TransactionsScreen
import app.mizan.budget.ui.screens.TransactionsViewModel
import app.mizan.budget.ui.screens.TrashScreen
import app.mizan.budget.ui.screens.WealthViewModel
import app.mizan.budget.ui.screens.WhatIfScreen
import app.mizan.budget.ui.screens.YearScreen
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.Look
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import app.mizan.core.math.Weekday
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Rounded.Home), Tab("transactions", "Transactions", Icons.AutoMirrored.Rounded.List),
    Tab("budgets", "Budgets", Icons.Rounded.PieChart), Tab("insights", "Insights", Icons.Rounded.Insights), Tab("tools", "Tools", Icons.Rounded.GridView),
)

object MizanNavigation {
    private val WIDE = 700.dp
    fun isWide(width: Dp) = width >= WIDE
    /** Above the bar, and beside the + button instead of over it. */
    fun snackbarPadding(width: Dp): Modifier = if (isWide(width)) Modifier.padding(16.dp) else Modifier.padding(start = 16.dp, end = 88.dp, bottom = 92.dp)

    /** `transactions?category=3&from=2026-12-01&to=2026-12-31` */
    fun filterFrom(route: String): TransactionFilter {
        val uri = android.net.Uri.parse("mizan://x/$route")
        fun q(name: String) = uri.getQueryParameter(name)
        val from = q("from")?.let(CalendarDate::parseOrNull)
        val to = q("to")?.let(CalendarDate::parseOrNull)
        val category = q("category")?.toLongOrNull()
        return TransactionFilter(
            accountId = q("account")?.toLongOrNull(), categoryId = category?.takeIf { it > 0 }, uncategorized = category == 0L, categoryIds = q("categories")?.split(',')?.mapNotNull { it.toLongOrNull() }?.toSet().orEmpty(), payee = q("payee"),
            period = if (from != null && to != null && from <= to) Period(from, to) else null, taxOnly = q("tax") == "1", scope = TxScope.entries.firstOrNull { it.name == q("scope") } ?: if (q("business") == "1") TxScope.BUSINESS else null, billsOnly = q("bills") == "1",
            type = TxType.entries.firstOrNull { it.name == q("type") }, status = TxStatus.entries.firstOrNull { it.name == q("status") }, tagId = q("tag")?.toLongOrNull(), text = q("text").orEmpty(),
            weekday = Weekday.entries.firstOrNull { it.name == q("weekday") }, hours = q("hours")?.toIntOrNull()?.takeIf { it in 0..7 }, bucket = Bucket.entries.firstOrNull { it.name == q("bucket") },
        )
    }

    /** The page with exactly the entries behind a figure of the assistant. */
    fun routeFor(x: Look): String = routeFor(
        TransactionFilter(
            text = x.text, accountId = x.accountId, categoryId = x.categories.singleOrNull(), categoryIds = if (x.categories.size > 1) x.categories.toSet() else emptySet(), type = x.type, period = x.period,
            payee = x.payee, uncategorized = x.uncategorized, weekday = x.weekday, hours = x.hours, bucket = x.bucket,
        ),
    )

    /** The reverse of [filterFrom], used to keep a filter for the pinned bar. */
    fun routeFor(f: TransactionFilter): String {
        val parts = listOf(
            "account" to f.accountId, "category" to (if (f.uncategorized) 0L else f.categoryId), "categories" to f.categoryIds.sorted().joinToString(",").ifEmpty { null }, "payee" to f.payee, "from" to f.period?.start, "to" to f.period?.end, "type" to f.type?.name, "status" to f.status?.name,
            "tag" to f.tagId, "text" to f.text.ifBlank { null }, "tax" to (if (f.taxOnly) 1 else null), "scope" to f.scope?.name, "bills" to (if (f.billsOnly) 1 else null), "weekday" to f.weekday?.name, "hours" to f.hours, "bucket" to f.bucket?.name,
        )
        return "transactions?" + parts.filter { it.second != null }.joinToString("&") { (k, v) -> "$k=" + android.net.Uri.encode("$v") }
    }

    @Composable
    operator fun invoke(ui: AppUi, app: AppViewModel, quick: QuickAddViewModel, width: Dp, target: String?, onTarget: () -> Unit) {
        val tools = koinViewModel<ToolsViewModel>()
        var first by rememberSaveable { mutableStateOf("") }
        if (!ui.settings.onboarded) {
            LaunchedEffect(target) { if (target == "account") { first = "account"; onTarget() } }
            androidx.activity.compose.BackHandler(first.isNotEmpty()) { first = "" }
            // Whatever was already chosen is still there after a look at the account page.
            val pages = rememberSaveableStateHolder()
            when (first) {
                "backup" -> BackupScreen(null, tools) { first = "" }
                "account" -> AccountScreen(ui.settings, koinViewModel<AccountViewModel>()) { first = "" }
                else -> pages.SaveableStateProvider("first") { OnboardingScreen(ui.settings, app, { first = "account" }) { first = "backup" } }
            }
            return
        }
        val s = ui.finance ?: return
        val nav = rememberNavController()
        val ledger = koinViewModel<TransactionsViewModel>()
        val entry by nav.currentBackStackEntryAsState()
        val here = entry?.destination?.route ?: "home"
        LaunchedEffect(here) { Diagnostics.screen(here) }
        val wide = isWide(width)
        val onTab = tabs.any { it.route == here }

        fun go(route: String) {
            if (route.startsWith("log?")) quick.openText(android.net.Uri.parse("mizan://x/$route").getQueryParameter("text").orEmpty(), TxSource.VOICE)
            else if (route.startsWith("transactions")) {
                ledger.setFilter { filterFrom(route) }
                if (route == "transactions" || here == "transactions") nav.tab("transactions") else nav.navigate("entries") { launchSingleTop = true }
            } else if (tabs.any { it.route == route }) nav.tab(route)
            else nav.navigate(route) { launchSingleTop = true }
        }
        LaunchedEffect(target) { if (target != null) { go(target); onTarget() } }

        var touring by rememberSaveable { mutableStateOf(false) }
        val help = remember(nav, quick) { HelpActions(::go, { quick.openNew() }, { quick.openSalary() }, { quick.openSavings() }, { touring = true }) }
        CompositionLocalProvider(LocalHelp provides help) { Row(Modifier.fillMaxSize()) {
            if (wide) NavigationRail(containerColor = MaterialTheme.colorScheme.background, header = { AddButton { quick.openNew() } }) {
                tabs.forEach { x -> NavigationRailItem(x.route == here, { if (x.route == "transactions") ledger.setFilter { TransactionFilter() }; nav.tab(x.route) }, { Icon(x.icon, null) }, Modifier.testTag("tab_${x.route}"), label = { Text(t(x.label), maxLines = 1) }) }
            }
            Box(Modifier.weight(1f)) {
                val bottom = if (onTab && !wide) 80.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                Graph(nav, s, app, quick, ledger, tools, PaddingValues(bottom = bottom), wide, ::go)
                if (onTab && !wide) {
                    BottomBar(here, Modifier.align(Alignment.BottomCenter)) { x -> if (x == "transactions") ledger.setFilter { TransactionFilter() }; nav.tab(x) }
                    // Low and at the side, where a thumb is, and above the five tabs instead of between them.
                    if (here != "tools") Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottom + 14.dp)) { AddButton { quick.openNew() } }
                }
            }
        } }
        QuickAddHost(quick, s)
        val adding by quick.ui.collectAsStateWithLifecycle()
        val divide by quick.divide.collectAsStateWithLifecycle()
        if (divide && !adding.open) DivideOffer({ quick.dividingAnswered() }) { quick.dividingAnswered(); go("divide") }
        if (ui.settings.seenVersion < BuildConfig.VERSION_CODE) ChangelogDialog { app.update { it.copy(seenVersion = BuildConfig.VERSION_CODE) } }
        // Once for everybody, on Home and not on top of anything else.
        else if (touring || (!ui.settings.tourSeen && here == "home" && !adding.open && !divide)) ShortTour { touring = false; app.update { it.copy(tourSeen = true) } }
    }

    private fun NavHostController.tab(route: String) = navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun AddButton(onClick: () -> Unit) = FloatingActionButton(onClick, Modifier.size(60.dp).testTag("add"), shape = MaterialTheme.shapes.large, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Icon(Icons.Rounded.Add, t("Add entry"), Modifier.size(30.dp)) }

@Composable
private fun BottomBar(here: String, modifier: Modifier, onTab: (String) -> Unit) {
    NavigationBar(modifier.fillMaxWidth(), containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
        tabs.forEach { x -> Item(x, here, onTab) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Item(x: Tab, here: String, onTab: (String) -> Unit) =
    NavigationBarItem(x.route == here, { onTab(x.route) }, { Icon(x.icon, null) }, Modifier.testTag("tab_${x.route}"), label = { Text(t(x.label), maxLines = 1, style = tabLabel()) })

@Composable
private fun Graph(
    nav: NavHostController, s: FinanceState, app: AppViewModel, quick: QuickAddViewModel, ledger: TransactionsViewModel, tools: ToolsViewModel, padding: PaddingValues, wide: Boolean, go: (String) -> Unit,
) {
    val plan = koinViewModel<PlanViewModel>()
    // Fresh while the app is in front, quiet when nobody looks.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(s.settings.streetOn, owner) {
        if (s.settings.streetOn) owner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { plan.refreshStreet(quiet = true); kotlinx.coroutines.delay(5 * 60_000L) } }
    }
    val buckets = koinViewModel<BucketsViewModel>()
    val copilot = koinInject<Copilot>()
    // A second tap while the screen is already leaving would close the one below as well.
    val back: () -> Unit = { if (nav.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) nav.popBackStack() }
    // Slides follow the reading direction.
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val isTab = remember { { route: String? -> tabs.any { it.route == route } } }
    SharedTransitionLayout { NavHost(
        nav, "home", Modifier.fillMaxSize(),
        enterTransition = { if (isTab(targetState.destination.route)) fadeIn(tween(Motion.ENTER)) else slideInHorizontally(tween(Motion.ENTER)) { sign * it / 8 } + fadeIn(tween(Motion.ENTER)) },
        exitTransition = { fadeOut(tween(Motion.EXIT)) },
        popEnterTransition = { fadeIn(tween(Motion.ENTER)) },
        popExitTransition = { slideOutHorizontally(tween(Motion.EXIT)) { sign * it / 8 } + fadeOut(tween(Motion.EXIT)) },
    ) {
        composable("home") { HomeScreen(s, app, plan, quick, padding, go) }
        composable("transactions") { Shared(this) { TransactionsScreen(s, ledger, quick, padding, wide, null, go) } }
        composable("entries") { Shared(this) { TransactionsScreen(s, ledger, quick, padding, wide, back, go) } }
        composable("budgets") { BudgetsScreen(s, plan, buckets, padding, go = go) }
        composable("lists") { ShoppingListsScreen(s, koinViewModel<ShoppingViewModel>(), back, go) }
        composable("list/{id}") { e -> ShoppingListScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, koinViewModel<ShoppingViewModel>(), back, go) }
        composable("savings") { SavingsScreen(s, back, { quick.openSavings() }, go) }
        composable("divide") { DivideScreen(s, plan, back) }
        composable("family") { FamilyScreen(s, koinViewModel<FamilyViewModel>(), back, go) }
        composable("family/members") { FamilyMembersScreen(koinViewModel<FamilyViewModel>(), back) }
        composable("family/entries") { FamilyEntriesScreen(koinViewModel<FamilyViewModel>(), back) }
        composable("insights") { InsightsScreen(s, padding, go) }
        composable("tx/{id}") { e -> Shared(this) { TransactionScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, ledger, quick, back) } }
        composable("accounts") { AccountsScreen(s, plan, back, go) }
        composable("accountpage/{id}") { e -> AccountPage(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, plan, koinViewModel<WealthViewModel>(), back, go) }
        composable("assets") { InvestmentsScreen(s, koinViewModel<WealthViewModel>(), back) }
        composable("monthcost") { MonthCostScreen(s, back, go) }
        composable("outlook") { OutlookScreen(s, back, go) }
        composable("reports") { ReportsScreen(s, back, go) }
        composable("groups") { SplitGroupsScreen(s, koinViewModel<WealthViewModel>(), back, go) }
        composable("group/{id}") { e -> SplitGroupScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, koinViewModel<WealthViewModel>(), back, go) }
        composable("cards") { CardsScreen(koinViewModel<WealthViewModel>(), back) }
        composable("categories") { BudgetsScreen(s, plan, buckets, PaddingValues(bottom = padding.calculateBottomPadding()), back, go) }
        composable("goals") { GoalsScreen(s, plan, back) { quick.openSavings(it) } }
        composable("debts") { DebtsScreen(s, plan, back) }
        composable("recurring") { RecurringScreen(s, plan, back) }
        composable("ious") { IousScreen(s, plan, back) }
        composable("rules") { RulesScreen(s, plan, back) }
        composable("shortcuts") { ShortcutsScreen(s, plan, quick, back) }
        composable("shortcut/{id}") { e -> ShortcutsScreen(s, plan, quick, back, e.arguments?.getString("id")?.toLongOrNull()) }
        composable("planned") { PlannedScreen(s, plan, back) }
        composable("review") { ReviewScreen(s, plan, quick, back) }
        composable("year") { YearScreen(s, back, go) }
        composable("cash") { CashCheckScreen(s, plan, back) }
        composable("business") { BusinessScreen(s, plan, back, go) }
        composable("receipts") { ReceiptsScreen(s, plan, back, { quick.openNew(ask = QuickAddUi.AskFor.PHOTO) }, go) }
        composable("trash") { TrashScreen(plan, back) }
        composable("outings") { OutingsScreen(s, koinViewModel<TogetherViewModel>(), back, go) }
        composable("outing/{id}") { e -> OutingScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, koinViewModel<TogetherViewModel>(), back, go) }
        composable("commitments") { CommitmentsScreen(s, koinViewModel<TogetherViewModel>(), back, go) }
        composable("changes") { ChangesScreen(plan, back) }
        composable("copilot") { CopilotScreen(s, koinViewModel<CopilotViewModel>(), plan, back, go) }
        composable("whatif") { WhatIfScreen(s, plan, back) }
        composable("blueprints") { BlueprintsScreen(s, app, copilot, plan, back, go) }
        composable("import") { ImportScreen(s, koinViewModel<ImportViewModel>(), back, go) }
        composable("export") { ExportScreen(s, app, tools, back) }
        composable("backup") { BackupScreen(s, tools, back) }
        composable("account") { AccountScreen(s.settings, koinViewModel<AccountViewModel>(), back) }
        composable("setup") { SetupScreen(s, app, back, go) }
        composable("integrity") { IntegrityScreen(tools, back) }
        composable("tools") { ToolsHubScreen(padding, go) }
        composable("customize") { EditHomeScreen(s.settings, app, back) }
        composable("settings") { SettingsScreen(s, tools, back, go) }
        composable("appearance") { AppearanceScreen(s, app, tools, back) }
        composable("security") { SecurityScreen(s, app, tools, back) }
        composable("alerts") { AlertsScreen(s, app, tools, back, go) }
        composable("assistant") { AssistantScreen(s, app, tools, back) }
        composable("licenses") { LicensesScreen(back) }
        composable("tags") { TagsScreen(s, plan, back) }
        composable("rates") { RatesScreen(s, app, tools, plan, back) }
    } }
    // The library's own handler throws when a second back press arrives while the first page is still leaving. This one
    // was added later, so it is asked first, and it lets such a press pass without doing anything.
    val top by nav.currentBackStackEntryAsState()
    androidx.activity.compose.BackHandler(top != null && nav.previousBackStackEntry != null) { back() }
}

@Composable
private fun SharedTransitionScope.Shared(scope: AnimatedVisibilityScope, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalSharedScope provides SharedScope(this, scope), content = content)

/** Five labels share one row, so they stop growing at 1.05 times. Screen readers and the icons still cover larger needs. */
@Composable
private fun tabLabel(): TextStyle {
    val scale = LocalDensity.current.fontScale
    return MaterialTheme.typography.labelSmall.let { it.copy(fontSize = it.fontSize * (minOf(scale, 1.05f) / scale)) }
}
