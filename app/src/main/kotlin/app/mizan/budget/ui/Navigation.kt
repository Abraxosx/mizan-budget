package app.mizan.budget.ui

import app.mizan.budget.ui.look.AppearanceStudio
import app.mizan.budget.ui.look.LooksViewModel
import app.mizan.budget.ui.look.ThemesScreen
import app.mizan.budget.ui.look.ThemeStudio
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.twotone.Home
import androidx.compose.material.icons.twotone.Insights
import androidx.compose.material.icons.twotone.GridView
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.twotone.ListAlt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import app.mizan.budget.ui.screens.AccountOrderScreen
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
import app.mizan.budget.ui.screens.BottomBarScreen
import app.mizan.budget.ui.screens.BudgetsScreen
import app.mizan.budget.ui.screens.BusinessScreen
import app.mizan.budget.ui.screens.CalculatorScreen
import app.mizan.budget.ui.screens.CategoriesScreen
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
import app.mizan.budget.data.HomeCard
import app.mizan.budget.ui.screens.QuickAddUi
import app.mizan.budget.ui.screens.ExtrasViewModel
import app.mizan.budget.ui.screens.DesktopScreen
import app.mizan.budget.ui.screens.AttachmentsScreen
import app.mizan.budget.ui.screens.ClaimScreen
import app.mizan.budget.ui.screens.ScenarioScreen
import app.mizan.budget.ui.screens.ZakatScreen
import app.mizan.budget.ui.screens.InboxScreen
import app.mizan.budget.ui.screens.UndoHistoryScreen
import app.mizan.budget.ui.screens.QuickAddViewModel
import app.mizan.budget.ui.screens.RatesScreen
import app.mizan.budget.ui.screens.ReceiptsScreen
import app.mizan.budget.ui.screens.RecordsScreen
import app.mizan.budget.ui.screens.RecurringScreen
import app.mizan.budget.ui.screens.ReportsScreen
import app.mizan.budget.ui.screens.ReviewScreen
import app.mizan.budget.ui.screens.RulesScreen
import app.mizan.budget.ui.screens.SalaryQuestion
import app.mizan.budget.ui.screens.SavingsScreen
import app.mizan.budget.ui.screens.SecurityScreen
import app.mizan.budget.ui.screens.ReportScreen
import app.mizan.budget.ui.screens.ReportViewModel
import app.mizan.budget.ui.screens.SettingsScreen
import app.mizan.budget.ui.screens.SetupScreen
import app.mizan.budget.ui.screens.ShareViewModel
import app.mizan.budget.ui.screens.ShoppingListScreen
import app.mizan.budget.ui.screens.ShoppingListsScreen
import app.mizan.budget.ui.screens.ShoppingViewModel
import app.mizan.budget.ui.screens.ShortcutsScreen
import app.mizan.budget.ui.screens.SplitGroupScreen
import app.mizan.budget.ui.screens.SplitGroupsScreen
import app.mizan.budget.ui.screens.SubscriptionsScreen
import app.mizan.budget.ui.screens.TagsScreen
import app.mizan.budget.ui.screens.TogetherViewModel
import app.mizan.budget.ui.screens.ToolsHubScreen
import app.mizan.budget.ui.screens.ToolsViewModel
import app.mizan.budget.ui.screens.TransactionScreen
import app.mizan.budget.ui.screens.TransactionsScreen
import app.mizan.budget.ui.screens.TransactionsViewModel
import app.mizan.budget.ui.screens.TrashScreen
import app.mizan.budget.ui.screens.VaultScreen
import app.mizan.budget.ui.screens.VaultViewModel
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

private data class Tab(val route: String, val label: String, val icon: ImageVector, val outlined: ImageVector, val twoTone: ImageVector) {
    fun of(s: app.mizan.core.theme.IconStyle) = when (s) { app.mizan.core.theme.IconStyle.FILLED -> icon; app.mizan.core.theme.IconStyle.OUTLINED -> outlined; app.mizan.core.theme.IconStyle.TWO_TONE -> twoTone }
}

/** The pages that are made to stand on their own. They keep the bar, whatever was put on it. */
private val mainTabs = listOf(
    Tab("home", "Home", Icons.Rounded.Home, Icons.Outlined.Home, Icons.TwoTone.Home), Tab("transactions", "Entries", Icons.AutoMirrored.Rounded.List, Icons.AutoMirrored.Outlined.ListAlt, Icons.AutoMirrored.TwoTone.ListAlt),
    Tab("insights", "Insights", Icons.Rounded.Insights, Icons.Outlined.Insights, Icons.TwoTone.Insights), Tab("tools", "Tools", Icons.Rounded.GridView, Icons.Outlined.GridView, Icons.TwoTone.GridView),
)

/** Under a small picture there is room for one word. */
private val short = mapOf(
    "lists" to "Shopping", "family" to "Family", "divide" to "Divide", "recurring" to "Bills", "commitments" to "Installments", "goals" to "Goals", "categories" to "Categories", "whatif" to "Can I buy it?", "monthcost" to "Month cost",
    "blueprints" to "Plans", "planned" to "Wait-first", "shortcuts" to "Shortcuts", "scenarios" to "Futures", "year" to "Year", "scan" to "Scan", "receipts" to "Receipts", "outings" to "Outings", "groups" to "Groups", "ious" to "IOUs",
    "claims" to "Claims", "business" to "Business", "cards" to "Cards", "backup" to "Backup", "vault" to "IDs", "attachments" to "Files", "undo" to "Undo", "desktop" to "Computer", "rules" to "Rules", "report" to "Report", "rates" to "Rates",
)

/** Every place that can stand on the bar. The names in full are the ones of [barPlaces]. */
private val allTabs: Map<String, Tab> by lazy {
    (app.mizan.budget.ui.screens.toolGroups.flatMap { it.second }.map { Tab(it.route, short[it.route] ?: it.name, it.icon, it.icon, it.icon) } + mainTabs).associateBy { it.route }
}
internal val barRoutes: Set<String> get() = allTabs.keys
/** Route, name and picture of what can stand on the bar, in the order in which it is offered. */
internal val barPlaces: List<Pair<String, List<app.mizan.budget.ui.screens.Place>>> by lazy {
    listOf("Main pages" to mainTabs.map { app.mizan.budget.ui.screens.Place(it.label, it.route, it.icon, 0xFF1F8A5F) }) + app.mizan.budget.ui.screens.toolGroups.map { (name, l) -> name to l.filter { p -> mainTabs.none { it.route == p.route } } }
}

/** Two for the left of the + and two for its right. */
internal fun barOf(s: app.mizan.budget.data.AppSettings): List<String> = app.mizan.core.domain.BottomTabs.read(s.bottomTabs, barRoutes)

/** With less to see, the tools are what else there is. */
private fun tabsFor(routes: List<String>, simple: Boolean): List<Tab> = routes.map { allTabs.getValue(it) }.map { if (simple && it.route == "tools") it.copy(label = "More") else it }

internal fun navItems(s: app.mizan.core.theme.IconStyle, routes: List<String> = app.mizan.core.domain.BottomTabs.DEFAULT): List<ImageVector> = tabsFor(routes, false).map { it.of(s) }

object MizanNavigation {
    private val WIDE = 700.dp
    fun isWide(width: Dp) = width >= WIDE
    /** Right above the bar. */
    fun snackbarPadding(width: Dp): Modifier = if (isWide(width)) Modifier.padding(16.dp) else Modifier.padding(start = 8.dp, end = 8.dp, bottom = 88.dp)

    /** `transactions?category=3&from=2026-12-01&to=2026-12-31` */
    fun filterFrom(route: String): TransactionFilter {
        val uri = android.net.Uri.parse("mizan://x/$route")
        fun q(name: String) = uri.getQueryParameter(name)
        val from = q("from")?.let(CalendarDate::parseOrNull)
        val to = q("to")?.let(CalendarDate::parseOrNull)
        val category = q("category")?.toLongOrNull()
        return TransactionFilter(
            accountId = q("account")?.toLongOrNull(), categoryId = category?.takeIf { it > 0 }, uncategorized = category == 0L, categoryIds = q("categories")?.split(',')?.mapNotNull { it.toLongOrNull() }?.toSet().orEmpty(), payee = q("payee"),
            period = if (from != null && to != null && from <= to) Period(from, to) else null, taxOnly = q("tax") == "1", spent = q("spent") == "1", scope = TxScope.entries.firstOrNull { it.name == q("scope") } ?: if (q("business") == "1") TxScope.BUSINESS else null, billsOnly = q("bills") == "1",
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
            "tag" to f.tagId, "text" to f.text.ifBlank { null }, "tax" to (if (f.taxOnly) 1 else null), "scope" to f.scope?.name, "spent" to (if (f.spent) 1 else null), "bills" to (if (f.billsOnly) 1 else null), "weekday" to f.weekday?.name, "hours" to f.hours, "bucket" to f.bucket?.name,
        )
        return "transactions?" + parts.filter { it.second != null }.joinToString("&") { (k, v) -> "$k=" + android.net.Uri.encode("$v") }
    }

    @Composable
    operator fun invoke(ui: AppUi, app: AppViewModel, quick: QuickAddViewModel, width: Dp, target: String?, onTarget: () -> Unit) {
        val tools = koinViewModel<ToolsViewModel>()
        var first by rememberSaveable { mutableStateOf("") }
        // The account was skipped, so the first start goes on after its first page.
        var ahead by rememberSaveable { mutableStateOf(false) }
        if (!ui.settings.onboarded) {
            LaunchedEffect(target) { if (target == "account") { first = "account"; onTarget() } }
            androidx.activity.compose.BackHandler(first.isNotEmpty()) { first = "" }
            // Whatever was already chosen is still there after a look at the account page.
            val pages = rememberSaveableStateHolder()
            when (first) {
                "backup" -> BackupScreen(null, tools) { first = "" }
                "account" -> AccountScreen(ui.settings, koinViewModel<AccountViewModel>(), { ahead = true; first = "" }, { app.enterNow(ui.formatter.strings) }) { first = "" }
                else -> pages.SaveableStateProvider("first") { OnboardingScreen(ui.settings, app, { ahead = false; first = "account" }, ahead) { first = "backup" } }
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
        val bar = remember(ui.settings.bottomTabs) { barOf(ui.settings) }
        val page = here.substringBefore('?')
        val main = mainTabs.any { it.route == page }
        // Somebody may have taken Home off the bar. The main pages keep it anyway, or there would be no way on from them.
        val onTab = main || page in bar

        fun go(route: String) {
            if (route.startsWith("log?")) quick.openText(android.net.Uri.parse("mizan://x/$route").getQueryParameter("text").orEmpty(), TxSource.VOICE)
            else if (route == "add") quick.openNew()
            else if (route.startsWith("pay/")) { val u = android.net.Uri.parse("mizan://x/$route"); quick.openMove(u.lastPathSegment?.toLongOrNull(), u.getQueryParameter("amount")?.toLongOrNull()) }
            else if (route == "scan") quick.openNew(ask = QuickAddUi.AskFor.PHOTO)
            else if (route.startsWith("transactions")) {
                ledger.setFilter { filterFrom(route) }
                if (route == "transactions" || here == "transactions") nav.tab("transactions") else nav.navigate("entries") { launchSingleTop = true }
            } else if (mainTabs.any { it.route == route } || route in bar) nav.tab(route)
            else nav.navigate(route) { launchSingleTop = true }
        }
        LaunchedEffect(target) { if (target != null) { go(target); onTarget() } }
        fun onBar(route: String) { if (route == "transactions") ledger.setFilter { TransactionFilter() }; if (route == "scan") go(route) else nav.tab(route) }

        var touring by rememberSaveable { mutableStateOf(false) }
        var full by rememberSaveable { mutableStateOf(false) }
        var fullAt by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
        var asked by rememberSaveable { mutableStateOf(0L) }
        // Closed without an answer, it comes again the next time the app is opened.
        androidx.lifecycle.compose.LifecycleEventEffect(Lifecycle.Event.ON_STOP) { asked = 0L }
        val help = remember(nav, quick) { HelpActions(::go, { quick.openNew() }, { quick.openSalary() }, { quick.openSavings() }, { touring = true }, { fullAt = maxOf(fullAt, 0); full = true }) }
        val tabs = remember(bar) { mainTabs.map { it.route }.toSet() + bar }
        CompositionLocalProvider(LocalHelp provides help, LocalTabs provides tabs) { Column(Modifier.fillMaxSize()) {
            if (ui.settings.demo) DemoBanner { app.leaveDemo() }
            Row(Modifier.weight(1f).then(if (ui.settings.demo) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
            if (wide) NavigationRail(containerColor = MaterialTheme.colorScheme.background, header = { AddButton(quick, 60.dp, ::go) }) {
                tabsFor(bar, ui.settings.simpleMode).forEach { x -> NavigationRailItem(x.route == page, { onBar(x.route) }, { Icon(x.icon, null) }, Modifier.testTag("tab_${x.route}"), label = { Text(t(x.label), maxLines = 1) }) }
            }
            Box(Modifier.weight(1f)) {
                val under = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val bottom = if (wide || !onTab) under else if (main) 80.dp + under else 0.dp
                // The main pages scroll behind the bar. A tool that was put on the bar ends above it, whatever it has at its lower edge.
                val above = if (onTab && !main && !wide) Modifier.padding(bottom = 80.dp + under).consumeWindowInsets(PaddingValues(bottom = 80.dp + under)) else Modifier
                Box(above) { Graph(nav, s, app, quick, ledger, tools, PaddingValues(bottom = bottom), wide, bar, ::go) }
                // The button is part of the bar, so it can never lie over anything on the page.
                if (onTab && !wide) BottomBar(page, tabsFor(bar, ui.settings.simpleMode), Modifier.align(Alignment.BottomCenter), { AddButton(quick, 52.dp, ::go) }, { go("bottombar") }, ::onBar)
            }
            }
        } }
        QuickAddHost(quick, s, onOuting = { go("outing/$it") })
        val adding by quick.ui.collectAsStateWithLifecycle()
        val divide by quick.divide.collectAsStateWithLifecycle()
        if (divide && !adding.open) DivideOffer(quick.arrived, ui.settings.baseCurrency, { quick.dividingAnswered() }, { part -> quick.dividingAnswered(); quick.openSavings(amount = part) }) { quick.dividingAnswered(); go("divide") }
        if (ui.settings.seenVersion < BuildConfig.VERSION_CODE) ChangelogDialog { app.update { it.copy(seenVersion = BuildConfig.VERSION_CODE) } }
        // Once for everybody, on Home and not on top of anything else.
        else if (touring || (!ui.settings.tourSeen && here == "home" && !adding.open && !divide)) ShortTour({ touring = false; app.update { it.copy(tourSeen = true) } }) { touring = false; full = true; app.update { it.copy(tourSeen = true) } }
        else if (full) FullTour(fullAt, { fullAt = it }, { full = false; go(it) }) { full = false }
        // The day the salary is expected, or the day that was given instead: asked when the app opens, once each time.
        else if (s.asksForSalary && asked != s.today.epochDay && !adding.open && !divide) SalaryQuestion(s, app, { asked = s.today.epochDay }) { asked = s.today.epochDay; go("payday") }
    }

    private fun NavHostController.tab(route: String) = navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Always in sight, so that nobody takes the pretended household for their own. */
@Composable
private fun DemoBanner(onLeave: () -> Unit) = androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.fillMaxWidth().testTag("demo_banner")) {
    Row(Modifier.padding(WindowInsets.statusBars.asPaddingValues()).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("Demo: changes are not saved"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 2)
        androidx.compose.material3.TextButton(onLeave, Modifier.testTag("leave_demo")) { Text(t("Set up my own"), color = MaterialTheme.colorScheme.onPrimaryContainer) }
    }
}

/** A tap adds an expense. Holding it opens the other things one can add. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun AddButton(quick: QuickAddViewModel, size: Dp, go: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box {
        androidx.compose.material3.Surface(Modifier.size(size), shape = MaterialTheme.shapes.large, color = androidx.compose.ui.graphics.Color(style.tokens.fab), contentColor = androidx.compose.ui.graphics.Color(style.tokens.onFab), shadowElevation = 2.dp) {
            Box(
                Modifier.fillMaxSize().combinedClickable(role = androidx.compose.ui.semantics.Role.Button, onLongClickLabel = t("More ways to add"), onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); open = true }) { quick.openNew() }.testTag("add"),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Add, t("Add entry"), Modifier.size(28.dp)) }
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }, Modifier.semantics { testTagsAsResourceId = true }) {
            @Composable fun choice(name: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String, onClick: () -> Unit) =
                androidx.compose.material3.DropdownMenuItem({ Text(t(name)) }, { open = false; onClick() }, Modifier.testTag(tag), leadingIcon = { Icon(icon, null) })
            choice("Talk to Mizan", Icons.Rounded.RecordVoiceOver, "menu_talk") { go("copilot?voice=1") }
            choice("Salary", Icons.Rounded.Payments, "menu_salary") { quick.openSalary() }
            choice("Deposit to account", Icons.Rounded.AddCard, "menu_deposit") { quick.openDeposit() }
            choice("Put in savings", Icons.Rounded.Savings, "menu_savings") { quick.openSavings() }
            choice("Move between accounts", Icons.Rounded.SwapHoriz, "menu_move") { quick.openNew(app.mizan.core.domain.TxType.TRANSFER) }
            choice("Add by voice", Icons.Rounded.Mic, "menu_voice") { quick.openNew(ask = app.mizan.budget.ui.screens.QuickAddUi.AskFor.VOICE) }
            choice("Scan receipt", Icons.Rounded.DocumentScanner, "menu_scan") { quick.openNew(ask = app.mizan.budget.ui.screens.QuickAddUi.AskFor.PHOTO) }
            choice("Split a bill", Icons.Rounded.Restaurant, "menu_outing") { go("outings") }
        }
    }
}

/** Two tabs, the +, two tabs. The four are equally wide, and the + is laid over the exact middle instead of being counted along. Holding a tab opens the page where they are chosen. */
@Composable
internal fun BottomBar(here: String, routes: List<String>, simple: Boolean, modifier: Modifier, add: @Composable () -> Unit, onHold: () -> Unit = {}, onTab: (String) -> Unit) = BottomBar(here, tabsFor(routes, simple), modifier, add, onHold, onTab)

@Composable
private fun BottomBar(here: String, shown: List<Tab>, modifier: Modifier, add: @Composable () -> Unit, onHold: () -> Unit, onTab: (String) -> Unit) {
    @Composable fun bar(height: Dp) = Box(Modifier.fillMaxWidth().height(height).testTag("bottom_bar"), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            app.mizan.core.domain.BottomTabs.SIZE.let { shown.take(it / 2) }.forEach { Item(it, here, onHold, onTab) }
            androidx.compose.foundation.layout.Spacer(Modifier.width(72.dp))
            shown.drop(app.mizan.core.domain.BottomTabs.SIZE / 2).forEach { Item(it, here, onHold, onTab) }
        }
        add()
    }
    val s = style; val color = androidx.compose.ui.graphics.Color(s.tokens.navBar)
    if (s.look.nav != app.mizan.core.theme.NavStyle.PILL) return androidx.compose.material3.Surface(modifier.fillMaxWidth(), color = color) { Box(Modifier.padding(WindowInsets.navigationBars.asPaddingValues())) { bar(80.dp) } }
    // Floats above the page. Its corners are clear, so what scrolls behind it can be seen there.
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
    androidx.compose.material3.Surface(modifier.padding(WindowInsets.navigationBars.asPaddingValues()).padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth(), shape = shape, color = color, border = s.border ?: androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 6.dp) { bar(68.dp) }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun androidx.compose.foundation.layout.RowScope.Item(x: Tab, here: String, onHold: () -> Unit, onTab: (String) -> Unit) {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val on = x.route == here
    val active = androidx.compose.ui.graphics.Color(style.tokens.navActive); val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val icons = style.look.nav == app.mizan.core.theme.NavStyle.ICONS
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.large)
            .combinedClickable(role = androidx.compose.ui.semantics.Role.Tab, onLongClickLabel = t("Customize bottom bar"), onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onHold() }) { onTab(x.route) }
            .semantics { selected = on }.testTag("tab_${x.route}"),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp, 32.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (on) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent), contentAlignment = Alignment.Center) {
            Icon(x.of(style.look.icons), if (icons) t(x.label) else null, Modifier.size(24.dp), tint = if (on) active else quiet)
        }
        // The name of a tool can be longer than the ones the bar was drawn for. It gets smaller before it is cut.
        if (!icons) tabLabel().let { st -> androidx.compose.foundation.text.BasicText(t(x.label), Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp), style = st.copy(color = if (on) active else quiet, textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(st.fontSize * 0.72f, st.fontSize, 0.25.sp)) }
    }
}

@Composable
private fun Graph(
    nav: NavHostController, s: FinanceState, app: AppViewModel, quick: QuickAddViewModel, ledger: TransactionsViewModel, tools: ToolsViewModel, padding: PaddingValues, wide: Boolean, bar: List<String>, go: (String) -> Unit,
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
    val isTab = remember(bar) { { route: String? -> route != null && (mainTabs.any { it.route == route } || route.substringBefore('?') in bar) } }
    SharedTransitionLayout { NavHost(
        nav, "home", Modifier.fillMaxSize(),
        enterTransition = { if (isTab(targetState.destination.route)) fadeIn(tween(Motion.ENTER)) else slideInHorizontally(tween(Motion.ENTER)) { sign * it / 8 } + fadeIn(tween(Motion.ENTER)) },
        exitTransition = { fadeOut(tween(Motion.EXIT)) },
        popEnterTransition = { fadeIn(tween(Motion.ENTER)) },
        popExitTransition = { slideOutHorizontally(tween(Motion.EXIT)) { sign * it / 8 } + fadeOut(tween(Motion.EXIT)) },
    ) {
        composable("home") { HomeScreen(s, app, plan, quick, padding, go) }
        composable("transactions") { Shared(this) { TransactionsScreen(s, ledger, quick, padding, wide, null, plan, go) } }
        composable("entries") { Shared(this) { TransactionsScreen(s, ledger, quick, padding, wide, back, plan, go) } }
        composable("budgets") { BudgetsScreen(s, plan, buckets, PaddingValues(bottom = padding.calculateBottomPadding()), if ("budgets" in bar) null else back, go) }
        composable("lists") { ShoppingListsScreen(s, koinViewModel<ShoppingViewModel>(), back, go) }
        composable("list/{id}") { e -> ShoppingListScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, koinViewModel<ShoppingViewModel>(), back, go) }
        composable("savings") { SavingsScreen(s, back, { quick.openSavings() }, { share, amount -> plan.setSavingsGoal(share, amount) }, plan, go) }
        composable("divide") { DivideScreen(s, plan, back) }
        composable("family") { FamilyScreen(s, koinViewModel<FamilyViewModel>(), back, go) }
        composable("family/members") { FamilyMembersScreen(koinViewModel<FamilyViewModel>(), back) }
        composable("family/entries") { FamilyEntriesScreen(koinViewModel<FamilyViewModel>(), back) }
        composable("insights") { InsightsScreen(s, padding, null, go) }
        composable("tx/{id}") { e -> Shared(this) { TransactionScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, ledger, quick, back) } }
        composable("accounts") { AccountsScreen(s, plan, back, go) }
        composable("accountpage/{id}") { e -> AccountPage(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, plan, koinViewModel<WealthViewModel>(), back, go) }
        composable("assets?focus={focus}") { e -> InvestmentsScreen(s, koinViewModel<WealthViewModel>(), e.arguments?.getString("focus") == "gold", back, go) }
        composable("monthcost") { MonthCostScreen(s, back, go) }
        composable("outlook") { OutlookScreen(s, back, go) }
        composable("records?from={from}&to={to}&income={income}&all={all}&exact={exact}&category={category}") { e ->
            fun arg(n: String) = e.arguments?.getString(n).orEmpty()
            fun day(n: String) = runCatching { CalendarDate.parse(arg(n)) }.getOrDefault(s.today)
            RecordsScreen(s, Period(minOf(day("from"), day("to")), day("to")), arg("income") == "true", arg("category").toLongOrNull()?.takeIf { it > 0 }, arg("all") == "true", arg("exact") == "true", back, { quick.openExisting(it, asNew = false) }, go)
        }
        composable("reports") { ReportsScreen(s, back, null, go) }
        composable("reports/{range}") { e -> ReportsScreen(s, back, e.arguments?.getString("range"), go) }
        composable("groups") { SplitGroupsScreen(s, koinViewModel<WealthViewModel>(), back, go) }
        composable("group/{id}") { e -> SplitGroupScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, koinViewModel<WealthViewModel>(), koinViewModel<ShareViewModel>(), back, go) }
        composable("cards?open={open}") { e -> CardsScreen(s, koinViewModel<WealthViewModel>(), e.arguments?.getString("open")?.toLongOrNull(), back) }
        composable("vault") { VaultScreen(s.settings, koinViewModel<VaultViewModel>(), back, go) }
        composable("categories") { CategoriesScreen(s, plan, if ("categories" in bar) null else back, go) }
        composable("goals") { GoalsScreen(s, plan, app, back) { quick.openSavings(it) } }
        composable("debts") { DebtsScreen(s, plan, back, go) }
        composable("recurring") { RecurringScreen(s, plan, back, go) }
        composable("payday") { RecurringScreen(s, plan, back, go, payday = true) }
        composable("subscriptions") { SubscriptionsScreen(s, plan, back, go) }
        composable("ious") { IousScreen(s, plan, back) }
        composable("rules") { RulesScreen(s, plan, back) }
        composable("shortcuts") { ShortcutsScreen(s, plan, quick, back) }
        composable("shortcut/{id}") { e -> ShortcutsScreen(s, plan, quick, back, e.arguments?.getString("id")?.toLongOrNull()) }
        composable("planned") { PlannedScreen(s, plan, back) }
        composable("review") { ReviewScreen(s, plan, quick, back) }
        composable("year") { YearScreen(s, back, { q -> app.update { it.copy(pinnedChart = q, hiddenCards = it.hiddenCards - HomeCard.CHART) }; Messages.show("The chart is on Home now") }, go) }
        composable("cash") { CashCheckScreen(s, plan, back) }
        composable("business") { BusinessScreen(s, plan, back, go) }
        composable("receipts") { ReceiptsScreen(s, plan, back, { quick.openNew(ask = QuickAddUi.AskFor.PHOTO) }, go) }
        composable("trash") { TrashScreen(plan, back) }
        composable("report") { ReportScreen(s.settings, koinViewModel<ReportViewModel>(), back, go) }
        composable("undo") { UndoHistoryScreen(s, koinViewModel<ExtrasViewModel>(), back) }
        composable("inbox") { InboxScreen(s, plan, back, go) }
        composable("zakat") { ZakatScreen(s, app, koinViewModel<ExtrasViewModel>(), back) }
        composable("scenarios") { ScenarioScreen(s, app, back) }
        composable("claims") { ClaimScreen(s, plan, koinViewModel<ExtrasViewModel>(), back) }
        composable("attachments") { AttachmentsScreen(s, koinViewModel<ExtrasViewModel>(), back, go) }
        composable("desktop") { DesktopScreen(s, back) }
        composable("outings?people={people}&receipt={receipt}") { e -> OutingsScreen(s, koinViewModel<TogetherViewModel>(), koinViewModel<ShareViewModel>(), back, go, e.arguments?.getString("people")?.toIntOrNull(), e.arguments?.getString("receipt") == "1") }
        composable("outing/{id}") { e -> OutingScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0, s, koinViewModel<TogetherViewModel>(), koinViewModel<ShareViewModel>(), back, go) }
        composable("commitments") { CommitmentsScreen(s, koinViewModel<TogetherViewModel>(), back, go) }
        composable("changes") { ChangesScreen(plan, back) }
        composable("copilot?voice={voice}") { e -> CopilotScreen(s, koinViewModel<CopilotViewModel>(), plan, e.arguments?.getString("voice") == "1", back, go) }
        composable("calculator") { CalculatorScreen(s, quick, back, go) }
        composable("accountorder") { AccountOrderScreen(s, plan, back) }
        composable("whatif") { WhatIfScreen(s, plan, back) }
        composable("blueprints") { BlueprintsScreen(s, app, copilot, plan, back, go) }
        composable("import") { ImportScreen(s, koinViewModel<ImportViewModel>(), back, go) }
        composable("export") { ExportScreen(s, app, tools, back) }
        composable("backup") { BackupScreen(s, tools, back) }
        composable("account") { AccountScreen(s.settings, koinViewModel<AccountViewModel>(), onHome = { if (!nav.popBackStack("home", false)) back() }, onBack = back) }
        composable("setup") { SetupScreen(s, app, back, go) }
        composable("integrity") { IntegrityScreen(tools, back) }
        composable("tools") { ToolsHubScreen(s.settings, app, padding, go) }
        composable("customize") { EditHomeScreen(s.settings, app, go, back) }
        composable("bottombar") { BottomBarScreen(s.settings, app, back) }
        composable("settings") { SettingsScreen(s, tools, back, go) }
        composable("appearance") { AppearanceScreen(s, app, tools, back) }
        composable("look") { AppearanceStudio(s.settings, app, koinViewModel<LooksViewModel>(), back, go) }
        composable("themes") { ThemesScreen(s.settings, koinViewModel<LooksViewModel>(), back, go) }
        composable("theme/{id}") { e -> ThemeStudio(e.arguments?.getString("id").orEmpty(), s.settings, koinViewModel<LooksViewModel>(), back) }
        composable("security") { SecurityScreen(s, app, tools, back, go) }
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
