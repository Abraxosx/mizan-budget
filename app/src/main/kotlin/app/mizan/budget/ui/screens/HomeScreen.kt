package app.mizan.budget.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.HomeCard
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.ChartPalette
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ColorCard
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FitMoney
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Hairline
import app.mizan.budget.ui.HelpButton
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.LocalQuietTitles
import app.mizan.budget.ui.MathDialog
import app.mizan.budget.ui.MathLine
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.PaceChart
import app.mizan.budget.ui.RankedBar
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.ScreenPadding
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.largeText
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.moved
import app.mizan.budget.ui.rememberReorderState
import app.mizan.budget.ui.reorderItem
import app.mizan.budget.ui.swipePeriods
import app.mizan.budget.ui.t
import app.mizan.budget.ui.toScreenEdges
import app.mizan.budget.ui.upTo
import app.mizan.budget.ui.withShownOrder
import app.mizan.core.domain.Conscience
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.Payday
import app.mizan.core.domain.ReadyCategories
import app.mizan.core.domain.ScheduleBuilder
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.StatsMath
import app.mizan.core.math.TimeRanges
import kotlinx.collections.immutable.toImmutableList
import org.koin.compose.koinInject

@Composable
fun HomeScreen(s: FinanceState, app: AppViewModel, plan: PlanViewModel, quick: QuickAddViewModel, padding: PaddingValues, go: (String) -> Unit) {
    val waiting by plan.suggestions.collectAsStateWithLifecycle()
    val habits = rememberHabits(s)
    val start = wantsStart(s)
    val word = remember(s) { if (s.settings.conscience) Conscience.speak(s.context)?.takeIf { it.key != s.settings.conscienceDone } else null }
    // Notices only show up when there is something to say. A new person gets the first steps instead of empty cards.
    // The cards of the default stay away while they are empty; what somebody added on purpose stays, and says how to fill it.
    val cards = s.settings.homeCards.filter { card ->
        card !in s.settings.hiddenCards && (!s.settings.simpleMode || card in HomeCard.SIMPLE) && when (card) {
            HomeCard.ALERTS -> waiting.isNotEmpty()
            HomeCard.TEMPLATES -> s.activeAccounts.any { it.pinned } || s.activeCategories.any { it.pinned } || s.settings.savedFilters.isNotEmpty()
            HomeCard.START -> start
            HomeCard.DUE -> s.dueSoon.isNotEmpty()
            HomeCard.CASH -> cashCheckDue(s)
            HomeCard.SPEED -> s.shortcuts.any { it.pinned } || habits.isNotEmpty()
            HomeCard.RATE -> wantsDollarRate(s)
            HomeCard.BUDGETS -> s.context.budgets.isNotEmpty()
            HomeCard.UPCOMING -> !start || s.context.recurring.any { it.active }
            HomeCard.RECENT -> !start || s.transactions.isNotEmpty()
            HomeCard.NARRATIVE -> s.analytics.earliest != null
            HomeCard.CONSCIENCE -> word != null
            HomeCard.CHECKIN -> checkinDue(s)
            HomeCard.CHART -> s.settings.pinnedChart.isNotEmpty() || !start
            HomeCard.DISCOVER -> !s.settings.simpleMode && !start && discoveryFor(s) != null
            else -> true
        }
    }
    // Somebody who came with fewer categories than there are is asked once.
    val offer = remember(s.categories, s.settings.readyAsked) { !s.settings.readyAsked && ReadyCategories.left(s.categories).isNotEmpty() }
    val (folded, front) = cards.partition { it in s.settings.moreCards }
    // An earlier period, chosen at the top. The hero, the four figures, the limits and the entries follow it.
    var back by rememberSaveable { mutableStateOf(0) }
    val period = remember(s, back) { generateSequence(s.context.period) { s.context.cycle.previous(it) }.elementAt(back) }
    // While a card is in hand its new place is only known here; it is saved when the card is dropped.
    var draft by remember { mutableStateOf<List<HomeCard>?>(null) }
    val order = draft?.filter { it in front } ?: front
    androidx.compose.runtime.LaunchedEffect(front) { draft = null }
    val reorder = rememberReorderState(
        rememberLazyListState(), canMove = { key -> front.any { it.name == key } },
        onMove = { from, to -> draft = order.moved(HomeCard.valueOf(from as String), HomeCard.valueOf(to as String)) },
        onDrop = { draft?.let { shown -> if (shown != front) app.update { it.copy(homeCards = it.homeCards.withShownOrder(shown)) } } },
    )
    var held by remember { mutableStateOf<HomeCard?>(null) }
    reorder.onHold = { key -> held = HomeCard.entries.firstOrNull { it.name == key } }
    held?.let { card -> HideCardSheet(card, app, s, { go("customize") }) { held = null } }
    Screen(
        t("Mizan"), null, titleContent = { PeriodSwitch(s, period) { back = it } },
        actions = {
            IconButton({ app.update { it.copy(hideBalances = !it.hideBalances) } }, Modifier.testTag("hide_balances")) {
                Icon(if (s.settings.hideBalances) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (s.settings.hideBalances) t("Show balances") else t("Hide balances"))
            }
            BackupDot(s.settings) { go(if (s.settings.accountEmail.isNotEmpty()) "account" else "backup") }
            HelpButton(HelpPage.HOME)
            IconButton({ go("customize") }, Modifier.testTag("edit_home")) { Icon(Icons.Rounded.Edit, t("Edit Home")) }
        },
    ) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding()), bottom = 24.dp, state = reorder.list, listModifier = Modifier.testTag("home_cards"), gap = if (s.settings.compact) 12.dp else 20.dp) {
            if (offer) item(key = "ready", contentType = "notice") { MissingCategories(s) }
            if (s.missingRates.isNotEmpty()) item(key = "rates", contentType = "notice") {
                SectionCard(onClick = { go("rates") }, color = MaterialTheme.colorScheme.errorContainer) {
                    Text(t("Add a rate for %1 so its balance counts in your totals.", s.missingRates.joinToString()), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (Payday.due(s.transactions, s.categories, s.settings.lastPayday, s.context.period, s.today)) item(key = "payday", contentType = "notice") {
                SectionCard(Modifier.testTag("payday_notice"), onClick = { go("payday") }, color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(t("Payday"), style = MaterialTheme.typography.titleSmall); Text(t("Is your salary there? One tap pays what is due and puts savings aside."), style = MaterialTheme.typography.bodyMedium) }
                        IconButton({ app.update { it.copy(lastPayday = s.today.epochDay) } }, Modifier.testTag("payday_later")) { Icon(Icons.Rounded.Close, t("Not now")) }
                    }
                }
            }
            order.forEach { card ->
                item(key = card.name, contentType = card.name) {
                    val held = reorder.dragged == card.name
                    val corners = MaterialTheme.shapes.large
                    // Rails and rows of buttons have no surface that could cast a shadow.
                    val raised = card !in bare
                    // The card in hand follows the finger; the others glide out of its way.
                    val place = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.shift; scaleX = 1.02f; scaleY = 1.02f; if (raised) { shadowElevation = 10.dp.toPx(); shape = corners } } else Modifier.animateItem()
                    Box(Modifier.reorderItem(reorder, card.name).then(place)) { HomeCardContent(card, s, period, app, plan, quick, habits, go) }
                }
            }
if (folded.isNotEmpty()) item(key = "more", contentType = "more") { MoreRow(folded.size, s.settings.moreOpen) { app.update { it.copy(moreOpen = !it.moreOpen) } } }
            if (s.settings.moreOpen) folded.forEach { card -> item(key = card.name, contentType = card.name) { Box(Modifier.animateItem()) { HomeCardContent(card, s, period, app, plan, quick, habits, go) } } }
        }
    }
}

@Composable
private fun HomeCardContent(card: HomeCard, s: FinanceState, period: Period, app: AppViewModel, plan: PlanViewModel, quick: QuickAddViewModel, habits: List<app.mizan.core.domain.QuickShortcut>, go: (String) -> Unit) {
    val compact = s.settings.compact || card in s.settings.compactCards
    CompositionLocalProvider(LocalQuietTitles provides true) {
        when (card) {
            HomeCard.SAFE -> SafeCard(s, period, compact, { app.update { it.copy(formulaSeen = true) } }) { scope -> app.update { it.copy(heroScope = scope) } }
            HomeCard.CONSCIENCE -> remember(s) { Conscience.speak(s.context) }?.let { ConscienceCard(it, app, go) }
            HomeCard.DISCOVER -> DiscoverCard(s, app, go)
            HomeCard.ACTIONS -> ActionsRow(quick, compact, go)
            HomeCard.LOOKS -> LooksRow(go)
            HomeCard.PILLS -> MonthCard(s, period, quick, compact, go)
            HomeCard.SHORTCUTS -> Shortcuts(homeShortcuts, all = true, go)
            HomeCard.ALERTS -> AlertsCard(plan, go)
            HomeCard.TEMPLATES -> PinnedBar(s, go)
            HomeCard.SPEED -> SpeedWidget(s, habits, plan, quick, compact, go)
            HomeCard.ACCOUNTS -> AccountsRail(s, plan, quick, compact, go)
            HomeCard.PACE -> PaceCard(s, compact, go)
            HomeCard.CASH -> CashCard(go)
            HomeCard.START -> StartCard(s, app) { step -> when (step) { "add" -> quick.openNew(); "salary" -> quick.openSalary(); "savings" -> quick.openSavings(); else -> go(step) } }
            HomeCard.DUE -> DueStrip(s, go)
            HomeCard.SUBSCRIPTIONS -> SubscriptionsWidget(s, compact, go)
            HomeCard.INSTALLMENTS -> InstallmentsWidget(s, compact, go)
            HomeCard.OUTINGS -> OutingsWidget(s, compact, go)
            HomeCard.GROUPS -> GroupsWidget(compact, go)
            HomeCard.LOYALTY -> LoyaltyWidget(go)
            HomeCard.RATE -> DollarGlance(s, plan, go)
            HomeCard.BUDGETS -> WatchCard(s, period, compact, go)
            HomeCard.UPCOMING -> UpcomingCard(s, compact, go)
            HomeCard.PLAN -> YourPlanCard(s, plan, go)
            HomeCard.CHECKIN -> CheckinCard(s, plan, app, go)
            HomeCard.CHART -> PinnedChartCard(s, app, go)
            HomeCard.CATEGORIES -> CategoriesCard(s, compact, go)
            HomeCard.GOALS -> GoalsCard(s, quick, compact, go)
            HomeCard.SAVINGS -> SavingsWidget(s, quick, compact, go)
            HomeCard.WORTH -> WorthWidget(s, compact, go)
            HomeCard.SHOPPING -> ShoppingWidget(compact, go)
            HomeCard.FAMILY -> FamilyWidget(s, compact, go)
            HomeCard.RULE -> RuleWidget(s, compact, go)
            HomeCard.FLOW -> FlowWidget(s, compact, go)
            HomeCard.HEATMAP -> HeatWidget(s, compact, go)
            HomeCard.DEBTS -> DebtsWidget(s, compact, go)
            HomeCard.TIP -> TipWidget(s, go)
            HomeCard.NARRATIVE -> NarrativeCard(s, go)
            HomeCard.STREAK -> StreakCard(s)
            HomeCard.RECENT -> RecentCard(s, period, quick, compact, go)
        }
    }
}

/** Widgets without a surface of their own. */
private val bare = setOf(HomeCard.TEMPLATES, HomeCard.DUE, HomeCard.LOYALTY, HomeCard.LOOKS, HomeCard.ACTIONS, HomeCard.SPEED, HomeCard.ACCOUNTS)

/** "Dec 2026", or the two days between which a period from payday to payday runs. */
internal fun periodName(p: Period, f: Formatter): String {
    fun month(d: CalendarDate) = if (f.strings.language == "en") f.monthShort(d.month) else f.monthName(d.month)
    return if (p.start.day == 1 && p == TimeRanges.monthOf(p.start)) month(p.start) + " " + f.digits("${p.start.year}")
    else f.digits("${p.start.day} ") + month(p.start) + " – " + f.digits("${p.end.day} ") + month(p.end)
}

/** The title of Home is the period it shows. A tap leads to the ones before. */
@Composable
private fun PeriodSwitch(s: FinanceState, shown: Period, onPick: (Int) -> Unit) {
    val f = fmt
    var open by rememberSaveable { mutableStateOf(false) }
    val first = s.analytics.earliest ?: s.today
    val choices = remember(s) { generateSequence(s.context.period) { s.context.cycle.previous(it) }.take(12).takeWhile { it == s.context.period || it.end >= first }.toList() }
    Box {
        Row(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = choices.size > 1, onClickLabel = t("Choose a period"), role = Role.Button) { open = true }.testTag("home_period").heightIn(min = 48.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(periodName(shown, f), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (choices.size > 1) Icon(Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }) {
            choices.forEachIndexed { i, p -> DropdownMenuItem({ Text(periodName(p, f), color = if (p == shown) MaterialTheme.colorScheme.primary else Color.Unspecified) }, { open = false; onPick(i) }, Modifier.testTag("period_$i")) }
        }
    }
}

@Composable
private fun MoreRow(count: Int, open: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).testTag("home_more").heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(t("More on Home"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!open) Text(fmt.digits("$count"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (open) t("Close") else t("Open"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The title above a rail, which has no card around it. */
@Composable
internal fun RailTitle(text: String, action: String, onAction: () -> Unit) = Box { CardTitle(text, action = action, onAction = onAction) }

/** The one figure that matters: what can still be spent, how much of that a day, and whether that is more than an even pace. */
@Composable
private fun SafeCard(s: FinanceState, period: Period, compact: Boolean, onFormula: () -> Unit, onScope: (String) -> Unit) {
    val f = fmt
    val safe = s.context.safe
    val running = period == s.context.period
    var math by rememberSaveable { mutableStateOf(false) }
    val all = if (running) safe.total else s.analytics.income(period) - s.analytics.spend(period) - s.moved(period)
    // A swipe looks at one kind of money only: what of the safe amount is there in cash, or in the bank.
    val cash = remember(s) { s.balances.filter { !it.account.archived && !it.account.savings && it.account.type == app.mizan.core.domain.AccountType.CASH }.sumOf { it.base } }
    val bank = remember(s) { s.balances.filter { !it.account.archived && !it.account.savings && it.account.type.liquid && it.account.type != app.mizan.core.domain.AccountType.CASH }.sumOf { it.base } }
    val scopes = if (running && s.activeAccounts.count { !it.savings && it.type.liquid } > 1) listOf("ALL", "CASH", "BANK") else listOf("ALL")
    val scope = s.settings.heroScope.takeIf { it in scopes } ?: "ALL"
    val there = if (scope == "CASH") cash else if (scope == "BANK") bank else null
    val left = there?.let { minOf(all, maxOf(0L, it)) } ?: all
    fun turn(by: Int) { val at = scopes.indexOf(scope) + by; if (at in scopes.indices) onScope(scopes[at]) }
    HeroCard(if (scopes.size > 1) Modifier.swipePeriods({ turn(-1) }) { turn(1) }.testTag("safe_card") else Modifier, alarm = all < 0) {
        HeroText(if (!running) t("What remained") else when (scope) { "CASH" -> t("Safe to spend in cash"); "BANK" -> t("Safe to spend from the bank"); else -> if (s.settings.simpleMode) t("Left to spend") else t("Safe to spend") }, style = MaterialTheme.typography.titleSmall)
        // The first income is the moment to show once where the figure comes from.
        if (running && !s.settings.formulaSeen && safe.input.income > 0) FormulaHint(s) { onFormula() }
        VSpace(2.dp)
        BigMoney(
            left, Modifier.fillMaxWidth().let { if (running) it.clickable(onClickLabel = t("Show the math")) { math = true } else it }.testTag("safe_total"),
            style = if (compact) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayLarge, color = LocalContentColor.current,
        )
        HeroText(
            when { !running -> t("%1 spent", f.money(s.analytics.spend(period))); safe.input.income == 0L && safe.input.spent == 0L && left == 0L -> t("Add your salary to begin"); left == 0L -> t("Nothing left until %1", f.date(period.end)); left < 0 && safe.input.income == 0L -> t("Spent before any income was added"); left < 0 -> t("Over budget until %1", f.date(period.end)); else -> t("About %1 left a day", f.money(safe.dailyAllowance)) },
            Modifier.testTag("safe_daily"),
        )
        if (running) HeroText(dailyWords(s), Modifier.padding(top = 2.dp).testTag("daily_line"))
        // How much of the money is gone, against how much of the time.
        val spent = safe.input.spent
        val whole = MoneyMath.add(spent, maxOf(0L, safe.total))
        if (running && whole > 0) {
            VSpace(if (compact) 8.dp else 12.dp)
            val used = MoneyMath.ratioBps(spent, whole) ?: 0L
            val even = period.dayIndex(s.today) * 10_000L / period.days
            BudgetBar(used, even, if (left < 0) BudgetLevel.OVER else if (used > even + 1_500) BudgetLevel.WARNING else BudgetLevel.OK, height = 6.dp)
        }
        if (scopes.size > 1) {
            VSpace(10.dp)
            if (there != null) HeroText(if (scope == "CASH") t("%1 in cash altogether", f.money(there)) else t("%1 in the bank altogether", f.money(there)), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                scopes.forEach { x ->
                    val on = x == scope
                    Text(
                        when (x) { "CASH" -> t("Cash"); "BANK" -> t("Bank"); else -> t("All") },
                        Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { onScope(x) }.testTag("scope_$x").padding(vertical = 10.dp, horizontal = 6.dp),
                        style = if (on) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = if (on) 1f else 0.62f),
                    )
                }
            }
        }
    }
    if (math) MathDialog(
        t("Safe to spend"),
        listOf(
            MathLine(t("Income this period"), f.money(safe.input.income)), MathLine(t("Upcoming bills"), f.money(-safe.input.upcomingBills)), MathLine(t("Savings"), f.money(-safe.input.goalContributions)),
            MathLine(t("Set aside for bills"), f.money(-safe.input.sinkingFunds)), MathLine(t("Already spent"), f.money(-safe.input.spent)), MathLine(t("Safe to spend"), f.money(safe.total), strong = true),
        ),
        t("Divided by the %1 days left, counting today, this gives %2 a day.", f.digits("${safe.daysRemaining}"), f.money(safe.dailyAllowance)),
    ) { math = false }
}

/** The four things done most, one word each. */
@Composable
private fun ActionsRow(quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionPill(Icons.Rounded.RemoveCircle, t("Expense"), "act_expense", compact) { quick.openNew() }
        ActionPill(Icons.Rounded.Payments, t("Salary"), "act_income", compact) { quick.openSalary() }
        ActionPill(Icons.Rounded.Savings, t("Savings"), "act_savings", compact) { quick.openSavings() }
        ActionPill(Icons.Rounded.Category, t("Categories"), "act_categories", compact) { go("categories") }
    }
}

/** What the figures look like and what they add up to. Neither has a tab of its own, so both are here. */
@Composable
private fun LooksRow(go: (String) -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    LookButton(Icons.Rounded.Insights, t("Insights"), "home_insights") { go("insights") }
    LookButton(Icons.Rounded.TableChart, t("Reports"), "home_reports") { go("reports") }
}

@Composable
private fun RowScope.LookButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, onClick: () -> Unit) =
    Surface(onClick, Modifier.weight(1f).testTag(tag), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface, border = app.mizan.budget.ui.style.border) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.titleSmall.upTo(1.3f), maxLines = 1, softWrap = false)
        }
    }

@Composable
private fun RowScope.ActionPill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, compact: Boolean, onClick: () -> Unit) =
    Surface(onClick, Modifier.weight(1f).testTag(tag), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface, border = app.mizan.budget.ui.style.border) {
        Column(Modifier.heightIn(min = if (compact) 56.dp else 72.dp).padding(horizontal = 4.dp, vertical = if (compact) 8.dp else 12.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            BasicText(label, style = MaterialTheme.typography.labelMedium.upTo(1.3f).copy(color = MaterialTheme.colorScheme.onSurface), maxLines = 1, autoSize = TextAutoSize.StepBased(9.sp, MaterialTheme.typography.labelMedium.upTo(1.3f).fontSize, 0.5.sp))
        }
    }

/** The period in four figures. Income less the other two is what remains. Changes are against the same days of the period before. */
@Composable
private fun MonthCard(s: FinanceState, p: Period, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    val range = "from=${p.start}&to=${p.end}"
    val now = remember(s, p) { listOf(s.analytics.income(p), s.analytics.spend(p), s.moved(p)) }
    val before = remember(s, p) {
        val b = s.context.cycle.previous(p)
        val days = Period(p.start, maxOf(p.start, minOf(p.end, s.today))).days
        val same = if (p.end <= s.today) b else Period(b.start, minOf(b.end, b.start.plusDays(days - 1)))
        if (s.analytics.earliest?.let { it <= same.end } == true) listOf(s.analytics.income(same), s.analytics.spend(same), s.moved(same)) else null
    }
    fun change(i: Int) = before?.let { MoneyMath.deltaBps(now[i], it[i]) }
    val (income, spent, saved) = now
    val left = income - spent - saved
    fun part(v: Long) = if (income > 0) MoneyMath.ratioBps(v, income) else null
    val c = moneyColors
    val cells: List<@Composable RowScope.() -> Unit> = listOf(
        { Figure(t("Income"), Icons.Rounded.SouthWest, c.income, income, null, change(0), true, compact, "pill_income") { if (income == 0L) quick.openSalary() else go("transactions?type=INCOME&$range") } },
        { Figure(t("Expenses"), Icons.Rounded.NorthEast, c.expense, spent, part(spent), change(1), false, compact, "pill_expenses") { if (spent == 0L) quick.openNew() else go("transactions?type=EXPENSE&$range") } },
        { Figure(t("Savings"), Icons.Rounded.Savings, c.savings, saved, part(saved), change(2), true, compact, "pill_savings") { if (saved == 0L) quick.openSavings() else go("savings") } },
        { Figure(t("Remaining"), Icons.Rounded.AccountBalanceWallet, c.left, left, null, null, true, compact, "pill_remaining") { go("transactions?$range") } },
    )
    val gap = if (compact) 8.dp else 10.dp
    Column(verticalArrangement = Arrangement.spacedBy(gap)) { cells.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(gap)) { row.forEach { it() } } } }
}

/** One figure in its own colour, with the part of the income it takes. */
@Composable
private fun RowScope.Figure(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, amount: Long, share: Long?, change: Long?, goodWhenUp: Boolean, compact: Boolean, tag: String, onClick: () -> Unit) {
    val dark = moneyColors.dark
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val st = app.mizan.budget.ui.style
    // On a screen that switches its pixels off, a breath of the colour is enough.
    val black = st.tokens.amoled
    val brush = remember(tint, base, dark, black) { androidx.compose.ui.graphics.Brush.linearGradient(listOf(tint.copy(alpha = if (black) 0.13f else if (dark) 0.24f else 0.18f).compositeOver(base), tint.copy(alpha = if (black) 0.03f else if (dark) 0.10f else 0.06f).compositeOver(base))) }
    val edge = st.border?.let { androidx.compose.foundation.BorderStroke(it.width, tint.copy(alpha = 0.28f)) }
    val alarm = amount < 0
    Column(
        Modifier.weight(1f).clip(MaterialTheme.shapes.large).background(brush).let { m -> if (edge != null) m.border(edge, MaterialTheme.shapes.large) else m }.clickable(role = Role.Button, onClick = onClick).testTag(tag).padding(horizontal = if (compact) 12.dp else 14.dp, vertical = if (compact) 8.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val mark = if (compact) 20.dp else 24.dp
            Box(Modifier.size(mark).clip(androidx.compose.foundation.shape.CircleShape).background(tint.copy(alpha = if (dark) 0.26f else 0.18f)), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(mark * 0.58f), tint = tint) }
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge.upTo(1.3f), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (change != null && change != 0L && !largeText) Text(fmt.percent(change, signed = true), style = MaterialTheme.typography.labelSmall.upTo(1.2f), color = if ((change > 0) == goodWhenUp) moneyColors.income else moneyColors.expense, maxLines = 1)
        }
        // Income and what remains are the whole and the rest: a bar under them would say nothing new.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FitMoney(amount, Modifier.weight(1f), style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, color = if (alarm) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
            if (share != null) { val spoken = t("%1 of income", fmt.percent(share)); Text(fmt.percent(share), Modifier.testTag(tag + "_share").clearAndSetSemantics { contentDescription = spoken }, style = MaterialTheme.typography.labelMedium.upTo(1.2f), color = tint, maxLines = 1) }
        }
    }
}

@Composable
private fun AlertsCard(plan: PlanViewModel, go: (String) -> Unit) {
    val waiting by plan.suggestions.collectAsStateWithLifecycle()
    if (waiting.isEmpty()) return
    NoticeRow(Icons.Rounded.NotificationsActive, t("Bank alerts to review: %1", fmt.digits("${waiting.size}"))) { go("review") }
}

/** Something to look at, in one line. It is not there when there is nothing to say. */
@Composable
internal fun NoticeRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, tag: String = "notice", alarm: Boolean = false, onClick: () -> Unit) {
    val tone = if (alarm) moneyColors.expense else MaterialTheme.colorScheme.primary
    Surface(onClick, Modifier.fillMaxWidth().testTag(tag), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = tone)
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Every account as a small card in one row, the total in front, and what one can do with them at the end. */
@Composable
private fun AccountsRail(s: FinanceState, plan: PlanViewModel, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    var math by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    // An account that is empty and was never used says nothing here. It is still in the list of accounts.
    val shown = remember(s) {
        val all = s.balances.filter { !it.account.archived }.sortedByDescending { it.account.pinned }
        val used = s.transactions.mapTo(HashSet()) { it.accountId }
        all.filter { it.current != 0L || it.account.pinned || it.account.id in used }.ifEmpty { all }
    }
    val rail = rememberLazyListState()
    // A second account puts the total in front; the row starts there and not where it was.
    androidx.compose.runtime.LaunchedEffect(shown.size) { rail.scrollToItem(0) }
    Column {
        RailTitle(t("Accounts"), t("See all")) { go("accounts") }
        VSpace(8.dp)
        LazyRow(Modifier.toScreenEdges().fillMaxWidth().testTag("accounts_rail"), state = rail, contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shown.size > 1) item(key = "total") { MiniAccount(t("Total"), Icons.Rounded.AccountBalanceWallet, null, s.context.netWorth, s.settings.baseCurrency, compact, Modifier.testTag("accounts_total")) { math = true } }
            items(shown, { it.account.id }) { b -> MiniAccount(b.account.name, accountIcon(b.account), accountColor(b.account, s), b.current, b.account.currency, compact, Modifier.testTag("home_account_${b.account.name}"), app.mizan.budget.ui.itemStyle(app.mizan.budget.data.Styled.ACCOUNT, b.account.id), b.account.cardTail) { go("accountpage/${b.account.id}") } }
            item(key = "deposit") { EndChip(Icons.Rounded.AddCard, t("Deposit"), compact, "home_deposit") { quick.openDeposit() } }
            item(key = "add") { EndChip(Icons.Rounded.Add, t("Add account"), compact, "home_add_account") { adding = true } }
        }
    }
    if (adding) AccountForm(app.mizan.core.domain.Account(name = "", type = app.mizan.core.domain.AccountType.BANK, currency = s.settings.baseCurrency, color = AccountColors[s.accounts.size % AccountColors.size]), plan) { adding = false }
    if (math) MathDialog(
        t("Net worth"), s.balances.filter { it.account.includeInNetWorth }.map { MathLine(it.account.name, f.money(it.base)) } + MathLine(t("Net worth"), f.money(s.context.netWorth), strong = true),
        t("Accounts in other currencies are converted at the newest saved rate."),
    ) { math = false }
}

/** The colour of an account. One without a choice takes its place in the palette, so that two never look the same by accident. */
internal fun accountColor(a: app.mizan.core.domain.Account, s: FinanceState): Color = if (a.color != 0) Color(a.color) else ChartPalette[maxOf(0, s.accounts.indexOfFirst { it.id == a.id }) % ChartPalette.size]

/** Like a bank card: the account's own colour, its sign and its balance. The total in front stays neutral. */
@Composable
private fun MiniAccount(name: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color?, amount: Long, currency: String, compact: Boolean, modifier: Modifier, own: app.mizan.core.theme.ItemStyle? = null, tail: String? = null, onClick: () -> Unit) {
    val flat = own != null && own.shape != app.mizan.core.theme.CardShape.CARD
    val space = PaddingValues(horizontal = 14.dp, vertical = if (compact) 8.dp else 14.dp)
    // The width does not depend on the figure, so nothing moves when balances are hidden.
    val body: @Composable () -> Unit = {
        if (flat) Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = LocalContentColor.current)
            Text(name, Modifier.widthIn(max = 120.dp), style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current, maxLines = 1, overflow = TextOverflow.Ellipsis)
            MoneyText(amount, currency = currency, style = MaterialTheme.typography.titleSmall, color = LocalContentColor.current)
        } else Column(Modifier.widthIn(min = if (compact) 136.dp else 152.dp, max = 260.dp).heightIn(min = if (compact) 54.dp else 80.dp).padding(space), verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, null, Modifier.size(if (compact) 14.dp else 18.dp), tint = LocalContentColor.current)
                Text(name, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tail != null && own?.tail != false) Text("·· " + fmt.digits(tail), style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(alpha = 0.8f), maxLines = 1)
            }
            MoneyText(amount, currency = currency, style = MaterialTheme.typography.titleMedium, color = LocalContentColor.current)
        }
    }
    if (color == null) Surface(onClick, modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, content = body)
    else ColorCard(color, modifier, 0.dp, onClick, own, when (own?.shape) { app.mizan.core.theme.CardShape.PILL -> androidx.compose.foundation.shape.CircleShape; app.mizan.core.theme.CardShape.ROW -> MaterialTheme.shapes.small; else -> MaterialTheme.shapes.large }) { body() }
}

@Composable
private fun EndChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, compact: Boolean, tag: String, onClick: () -> Unit) =
    Surface(onClick, Modifier.testTag(tag), shape = MaterialTheme.shapes.large, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.primary, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.widthIn(min = 84.dp).heightIn(min = if (compact) 54.dp else 80.dp).padding(horizontal = 10.dp, vertical = if (compact) 6.dp else 12.dp), Arrangement.spacedBy(if (compact) 2.dp else 6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(20.dp)); Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }

/** The three limits that need a look: pinned categories first, then whatever is closest to its end. */
@Composable
private fun WatchCard(s: FinanceState, period: Period, compact: Boolean, go: (String) -> Unit) {
    if (s.context.budgets.isEmpty()) return PromptCard(t("Budgets"), t("No monthly limit set yet. Tap to give a category one."), t("Set limit")) { go("categories") }
    val f = fmt
    val views = remember(s, period) {
        val saving = listOfNotNull(s.savingsCategory?.id)
        s.budgetsIn(period).filter { it.budget.categoryIds != saving }.sortedWith(compareByDescending<app.mizan.core.domain.BudgetPlanner.BudgetView> { v -> v.budget.categoryIds.any { s.category(it)?.pinned == true } }.thenByDescending { it.status.usedBps }).take(3)
    }
    SectionCard {
        CardTitle(t("Budgets"), action = t("See all"), onAction = { go("budgets") })
        views.forEach { v ->
            VSpace(if (compact) 6.dp else 12.dp)
            Row(verticalAlignment = Alignment.CenterVertically) { Text(f.t(v.budget.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); LeftText(v.status) }
            BudgetBar(v.status.usedBps, if (period == s.context.period) v.status.paceBps else null, v.status.level, height = if (compact) 4.dp else 6.dp)
        }
    }
}

@Composable
private fun UpcomingCard(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val next = remember(s, compact) { ScheduleBuilder.upcoming(s.context.recurring, Period(s.today, s.today.plusDays(if (compact) 7 else 30)), s.context.toBase).take(3) }
    if (s.context.recurring.none { it.active }) return PromptCard(t("Coming up"), t("Add your rent, subscriptions and other bills, and nothing comes as a surprise."), t("Add bill")) { go("recurring") }
    SectionCard {
        CardTitle(t("Coming up"), action = t("See all"), onAction = { go("recurring") })
        if (next.isEmpty()) Hint(if (compact) t("Nothing is due in the next 7 days.") else t("Nothing is due in the next 30 days."))
        next.forEach { x -> ListRow(x.label, subtitle = f.dayHeading(x.date, s.today), trailing = { MoneyText(x.amount, signed = true, color = if (x.amount > 0) moneyColors.income else MaterialTheme.colorScheme.onSurface) }) }
    }
}

@Composable
private fun RecentCard(s: FinanceState, period: Period, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    if (s.transactions.isEmpty()) {
        EmptyState(Icons.Rounded.ReceiptLong, t("No entries yet"), t("Tap + to add your first expense.") + " " + keptWhere(s), action = t("Add expense"), onAction = { quick.openNew() })
        return
    }
    val f = fmt
    val rows = remember(s, period, compact) { s.transactions.asSequence().filter { !it.arrives && (period == s.context.period || it.date in period) }.take(if (compact) 3 else 5).toList() }
    SectionCard {
        CardTitle(t("Recent"), action = t("View all"), onAction = { go(if (period == s.context.period) "transactions" else "transactions?from=${period.start}&to=${period.end}") })
        if (rows.isEmpty()) Hint(t("Nothing in this range"))
        rows.forEachIndexed { i, x -> if (i > 0) Hairline(Modifier.padding(start = 52.dp)); TransactionLine(x, s, f, Modifier, merged = true, onClick = { go("tx/${x.id}") }) }
    }
}

@Composable
private fun PinnedBar(s: FinanceState, go: (String) -> Unit) {
    val f = fmt
    val p = s.context.period
    val accounts = s.activeAccounts.filter { it.pinned }
    val categories = s.activeCategories.filter { it.pinned }
    if (accounts.isEmpty() && categories.isEmpty() && s.settings.savedFilters.isEmpty()) return
    Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        accounts.forEach { x -> Chip(x.name, icon = CategoryIcons.account(x.type)) { go("transactions?account=${x.id}") } }
        categories.forEach { x -> Chip(f.t(x.name), icon = CategoryIcons.of(x.icon)) { go("transactions?category=${x.id}&from=${p.start}&to=${p.end}") } }
        s.settings.savedFilters.forEach { x -> Chip(x.name, icon = Icons.Rounded.FilterList) { go(x.route) } }
    }
}

@Composable
private fun PaceCard(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val p = s.context.period
    val actual = remember(s.analytics, p, s.today) { StatsMath.cumulative(s.analytics.perDay(p), p, s.today).toImmutableList() }
    val target = app.mizan.core.domain.BudgetPlanner.apart(s.context.budgets, s.categories).sumOf { it.status.available }.takeIf { it > 0 }
        ?: maxOf(0L, s.context.safe.input.income - s.context.safe.input.goalContributions - s.context.safe.input.sinkingFunds)
    if ((actual.lastOrNull() ?: 0L) == 0L) return PromptCard(t("Spending pace"), t("With your first expense this month you see here how fast you spend."), t("Insights")) { go("insights") }
    // Against the same number of days of the period before.
    val delta = remember(s.analytics, p, s.today) { s.context.cycle.previous(p).let { b -> MoneyMath.deltaBps(actual.last(), s.analytics.spend(Period(b.start, minOf(b.end, b.start.plusDays(actual.size - 1))))) } }
    SectionCard(onClick = { go("insights") }) {
        CardTitle(t("Spending pace"), delta = delta)
        VSpace(8.dp)
        PaceChart(actual, p.days, target, height = if (compact) 90.dp else 170.dp)
    }
}

@Composable
private fun CategoriesCard(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val p = s.context.period
    val rows = remember(s.analytics, p) { s.analytics.byCategory(p, s.context.cycle.previous(p)) }
    if (rows.isEmpty()) return PromptCard(t("Top categories"), t("With your first expense this month you see here where it goes."), t("Insights")) { go("insights") }
    val max = rows.first().total
    SectionCard {
        CardTitle(t("Top categories"), action = t("Insights"), onAction = { go("insights") })
        rows.take(if (compact) 3 else 6).forEachIndexed { i, r ->
            RankedBar(f.t(r.name), f.money(r.total), null, r.total, max, chartColor(r.color, i)) { go("transactions?category=${r.categoryId ?: 0}&from=${p.start}&to=${p.end}") }
        }
    }
}

@Composable
private fun GoalsCard(s: FinanceState, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    if (s.context.goals.isEmpty()) return PromptCard(t("Goals"), t("What are you saving for? Name it, and watch it come closer."), t("New goal")) { quick.openSavings() }
    val f = fmt
    SectionCard {
        CardTitle(t("Goals"), action = t("See all"), onAction = { go("goals") })
        s.context.goals.take(if (compact) 2 else 5).forEach { g ->
            VSpace(8.dp)
            Row { Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); Text(t("%1 of %2", f.money(g.saved), f.money(g.target)), style = MaterialTheme.typography.bodyMedium) }
            BudgetBar(MoneyMath.ratioBps(g.saved, g.target) ?: 0, null, BudgetLevel.OK, height = 10.dp)
        }
    }
}

@Composable
private fun NarrativeCard(s: FinanceState, go: (String) -> Unit) {
    val copilot = koinInject<Copilot>()
    val f = fmt
    val finished = s.context.cycle.previous(s.context.period)
    val lines = remember(s) { if (s.analytics.linesIn(finished).isEmpty()) emptyList() else copilot.monthlyNarrative(s.context, finished) }
    if (lines.isEmpty()) return
    SectionCard(onClick = { go("copilot") }) {
        CardTitle(t("Last period in three lines"))
        lines.forEach { m -> Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("•", style = MaterialTheme.typography.bodyMedium); Text(f.message(m), style = MaterialTheme.typography.bodyMedium) } }
    }
}

@Composable
private fun StreakCard(s: FinanceState) {
    val f = fmt
    val first = s.analytics.earliest ?: s.today
    val p = s.context.period
    val streak = remember(s) { StatsMath.noSpendStreak(s.analytics.perDay(Period(minOf(first, s.today), s.today)).keys, s.today, first) }
    val quiet = remember(s) { val spent = s.analytics.perDay(p).keys; p.dates().count { it <= s.today && it >= first && it !in spent } }
    SectionCard {
        CardTitle(t("No-spend days"))
        VSpace(4.dp)
        Text(t("%1 this period", f.digits("$quiet")), style = MaterialTheme.typography.headlineSmall)
        if (streak > 1) Hint(t("Current streak: %1 days", f.digits("$streak")))
    }
}


/** Where the entries are kept, as it is right now. */
@Composable
internal fun keptWhere(s: FinanceState): String = if (s.settings.accountEmail.isNotEmpty()) t("Synced to your account.") else t("Local only — sign in to keep your data across reinstalls.")
