package app.mizan.budget.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.ShoppingCartCheckout
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.HomeCard
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FitMoney
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroButton
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.InfoButton
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.MathDialog
import app.mizan.budget.ui.MathLine
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.PaceChart
import app.mizan.budget.ui.RankedBar
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.largeText
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.moved
import app.mizan.budget.ui.rememberReorderState
import app.mizan.budget.ui.reorderItem
import app.mizan.budget.ui.t
import app.mizan.budget.ui.upTo
import app.mizan.budget.ui.withShownOrder
import app.mizan.core.domain.Conscience
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.ScheduleBuilder
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.StatsMath
import kotlinx.collections.immutable.toImmutableList
import org.koin.compose.koinInject

/** With so many entries the app knows enough about somebody to offer shortcuts. */
private const val ENOUGH = 8

@Composable
fun HomeScreen(s: FinanceState, app: AppViewModel, plan: PlanViewModel, quick: QuickAddViewModel, padding: PaddingValues, go: (String) -> Unit) {
    val waiting by plan.suggestions.collectAsStateWithLifecycle()
    val habits = rememberHabits(s)
    val start = wantsStart(s)
    val word = remember(s) { if (s.settings.conscience) Conscience.speak(s.context)?.takeIf { it.key != s.settings.conscienceDone } else null }
    // Notices only show up when there is something to say. A new person gets the first steps instead of empty cards.
    // Whatever somebody added on purpose stays, and says how to fill it.
    val cards = s.settings.homeCards.filter { card ->
        card !in s.settings.hiddenCards && when (card) {
            HomeCard.ALERTS -> waiting.isNotEmpty()
            HomeCard.TEMPLATES -> s.activeAccounts.any { it.pinned } || s.activeCategories.any { it.pinned } || s.settings.savedFilters.isNotEmpty()
            HomeCard.CASH -> cashCheckDue(s)
            // Nothing to show on the first days; after that an empty one says how to fill it.
            HomeCard.SPEED -> s.shortcuts.isNotEmpty() || habits.isNotEmpty() || s.transactions.size >= ENOUGH
            HomeCard.RATE -> wantsDollarRate(s)
            HomeCard.BUDGETS -> !start || s.context.budgets.isNotEmpty()
            HomeCard.UPCOMING -> !start || s.context.recurring.any { it.active }
            HomeCard.RECENT -> !start || s.transactions.isNotEmpty()
            HomeCard.NARRATIVE -> s.analytics.earliest != null
            HomeCard.CONSCIENCE -> word != null
            HomeCard.DISCOVER -> !start && discoveryFor(s) != null
            else -> true
        }
    }
    // While a card is in hand its new place is only known here; it is saved when the card is dropped.
    var draft by remember { mutableStateOf<List<HomeCard>?>(null) }
    val order = draft?.filter { it in cards } ?: cards
    androidx.compose.runtime.LaunchedEffect(cards) { draft = null }
    val reorder = rememberReorderState(
        rememberLazyListState(), canMove = { key -> cards.any { it.name == key } },
        onMove = { from, to -> draft = order.moved(HomeCard.valueOf(from as String), HomeCard.valueOf(to as String)) },
        onDrop = { draft?.let { shown -> if (shown != cards) app.update { it.copy(homeCards = it.homeCards.withShownOrder(shown)) } } },
    )
    Screen(
        t("Mizan"), null, help = HelpPage.HOME,
        actions = {
            IconButton({ app.update { it.copy(hideBalances = !it.hideBalances) } }, Modifier.testTag("hide_balances")) {
                Icon(if (s.settings.hideBalances) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (s.settings.hideBalances) t("Show balances") else t("Hide balances"))
            }
            IconButton({ go("customize") }, Modifier.testTag("edit_home")) { Icon(Icons.Rounded.DashboardCustomize, t("Edit Home")) }
        },
    ) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding()), bottom = 96.dp, state = reorder.list, listModifier = Modifier.testTag("home_cards")) {
            if (s.missingRates.isNotEmpty()) item(key = "rates", contentType = "notice") {
                SectionCard(onClick = { go("rates") }, color = MaterialTheme.colorScheme.errorContainer) {
                    Text(t("Add a rate for %1 so its balance counts in your totals.", s.missingRates.joinToString()), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            fun first() = item(key = "start", contentType = "start") {
                StartCard(s, app) { step -> when (step) { "add" -> quick.openNew(); "salary" -> quick.openSalary(); "savings" -> quick.openSavings(); else -> go(step) } }
            }
            val anchor = listOf(HomeCard.PILLS, HomeCard.ACTIONS).firstOrNull { it in order }
            if (start && anchor == null) first()
            order.forEach { card ->
                item(key = card.name, contentType = card.name) {
                    val held = reorder.dragged == card.name
                    val corners = MaterialTheme.shapes.large
                    // The row of pinned chips has no surface that could cast a shadow.
                    val raised = card != HomeCard.TEMPLATES
                    // The card in hand follows the finger; the others glide out of its way.
                    val place = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.shift; scaleX = 1.02f; scaleY = 1.02f; if (raised) { shadowElevation = 10.dp.toPx(); shape = corners } } else Modifier.animateItem()
                    Box(Modifier.reorderItem(reorder, card.name).then(place)) { HomeCardContent(card, s, app, plan, quick, habits, go) }
                }
                if (start && card == anchor) first()
            }
            item(key = "arrange", contentType = "arrange") { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TextButton({ go("customize") }, Modifier.testTag("edit_home_end")) { Icon(Icons.Rounded.DashboardCustomize, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(t("Edit Home")) } } }
        }
    }
}

@Composable
private fun HomeCardContent(card: HomeCard, s: FinanceState, app: AppViewModel, plan: PlanViewModel, quick: QuickAddViewModel, habits: List<app.mizan.core.domain.QuickShortcut>, go: (String) -> Unit) {
    val compact = card in s.settings.compactCards
    Box {
        when (card) {
            HomeCard.SAFE -> SafeCard(s, compact, go)
            HomeCard.CONSCIENCE -> remember(s) { Conscience.speak(s.context) }?.let { ConscienceCard(it, app, go) }
            HomeCard.DISCOVER -> DiscoverCard(s, app, go)
            HomeCard.ACTIONS -> ActionsCard(quick, go)
            HomeCard.PILLS -> PillsCard(s, quick, compact, go)
            HomeCard.SHORTCUTS -> Shortcuts(homeShortcuts, all = true, go)
            HomeCard.ALERTS -> AlertsCard(plan, go)
            HomeCard.TEMPLATES -> PinnedBar(s, go)
            HomeCard.SPEED -> SpeedWidget(s, habits, plan, quick, compact, go)
            HomeCard.ACCOUNTS -> AccountsCard(s, plan, quick, compact, go)
            HomeCard.PACE -> PaceCard(s, compact, go)
            HomeCard.CASH -> CashCard(go)
            HomeCard.RATE -> DollarGlance(s, plan, go)
            HomeCard.BUDGETS -> BudgetsCard(s, compact, go)
            HomeCard.UPCOMING -> UpcomingCard(s, compact, go)
            HomeCard.CATEGORIES -> CategoriesCard(s, compact, go)
            HomeCard.GOALS -> GoalsCard(s, quick, compact, go)
            HomeCard.SAVINGS -> SavingsWidget(s, quick, compact, go)
            HomeCard.SHOPPING -> ShoppingWidget(compact, go)
            HomeCard.FAMILY -> FamilyWidget(s, compact, go)
            HomeCard.RULE -> RuleWidget(s, compact, go)
            HomeCard.FLOW -> FlowWidget(s, compact, go)
            HomeCard.HEATMAP -> HeatWidget(s, compact, go)
            HomeCard.DEBTS -> DebtsWidget(s, compact, go)
            HomeCard.TIP -> TipWidget(s, go)
            HomeCard.NARRATIVE -> NarrativeCard(s, go)
            HomeCard.STREAK -> StreakCard(s)
            HomeCard.RECENT -> RecentCard(s, quick, compact, go)
        }
    }
}

@Composable
private fun SafeCard(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val safe = s.context.safe
    var math by rememberSaveable { mutableStateOf(false) }
    val negative = safe.total < 0
    HeroCard(alarm = negative) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeroText(t("Safe to spend"), Modifier.weight(1f), MaterialTheme.typography.titleMedium)
            IconButton({ math = true }, Modifier.size(32.dp)) { Icon(Icons.Rounded.Info, t("Show the math"), Modifier.size(20.dp)) }
        }
        BigMoney(safe.total, Modifier.fillMaxWidth().clickable(onClickLabel = t("Show the math")) { math = true }.testTag("safe_total"), style = if (compact) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayLarge, color = LocalContentColor.current)
        VSpace(4.dp)
        HeroText(
            if (negative) t("Over by this amount for the period ending %1", f.date(s.context.period.end)) else t("%1 a day until %2", f.money(safe.dailyAllowance), f.date(s.context.period.end)),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (!compact && !negative && safe.dailyAllowance > 0) {
            VSpace(14.dp)
            val used = MoneyMath.ratioBps(safe.input.spentToday, safe.dailyAllowance) ?: 0L
            BudgetBar(used, null, if (safe.leftToday < 0) BudgetLevel.OVER else if (used >= 7_500) BudgetLevel.WARNING else BudgetLevel.OK, height = 10.dp)
            VSpace(4.dp)
            HeroText(if (safe.leftToday >= 0) t("Left today: %1", f.money(safe.leftToday)) else t("Over today by %1", f.money(-safe.leftToday)))
        }
        if (!compact) VSpace(14.dp)
        if (!compact) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroButton(t("Can I buy it?"), Icons.Rounded.ShoppingCartCheckout) { go("whatif") }
            HeroButton(t("Ask"), Icons.Rounded.AutoAwesome) { go("copilot") }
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

/** The four things done most. */
@Composable
private fun ActionsCard(quick: QuickAddViewModel, go: (String) -> Unit) {
    SectionCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Shortcut(Icons.Rounded.RemoveCircle, 0xFFB5483A, t("Add expense"), Modifier.testTag("act_expense")) { quick.openNew() }
            Shortcut(Icons.Rounded.Payments, 0xFF2F8F5B, t("Add salary"), Modifier.testTag("act_income")) { quick.openSalary() }
            Shortcut(Icons.Rounded.Savings, 0xFF7A6BC4, t("Move to savings"), Modifier.testTag("act_savings")) { quick.openSavings() }
            Shortcut(Icons.Rounded.Category, 0xFF0F766E, t("Categories"), Modifier.testTag("act_categories")) { go("categories") }
        }
    }
}

/** What this month looks like so far. Income less the other two is what remains. */
@Composable
private fun PillsCard(s: FinanceState, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    val p = s.context.period
    val range = "from=${p.start}&to=${p.end}"
    val income = remember(s) { s.analytics.income(p) }
    val spent = remember(s) { s.analytics.spend(p) }
    val saved = remember(s) { s.moved(p) }
    val income1: @Composable RowScope.() -> Unit = { Pill(t("Income"), income, moneyColors.income, compact, "pill_income") { if (income == 0L) quick.openSalary() else go("transactions?type=INCOME&$range") } }
    val spent1: @Composable RowScope.() -> Unit = { Pill(t("Expenses"), spent, moneyColors.expense, compact, "pill_expenses") { if (spent == 0L) quick.openNew() else go("transactions?type=EXPENSE&$range") } }
    val saved1: @Composable RowScope.() -> Unit = { Pill(t("Savings"), saved, chartColor(0xFF7A6BC4.toInt(), 0), compact, "pill_savings") { if (saved == 0L) quick.openSavings() else go("savings") } }
    val left1: @Composable RowScope.() -> Unit = { Pill(t("Remaining"), income - spent - saved, MaterialTheme.colorScheme.primary, compact, "pill_remaining") { go("transactions?$range") } }
    if (compact) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { income1(); spent1(); saved1(); left1() }
    else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { income1(); spent1() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { saved1(); left1() }
    }
}

@Composable
private fun RowScope.Pill(label: String, amount: Long, color: Color, compact: Boolean, tag: String, onClick: () -> Unit) {
    Surface(onClick, Modifier.weight(1f).testTag(tag), shape = MaterialTheme.shapes.medium, color = color.copy(alpha = 0.12f)) {
        Row(Modifier.padding(horizontal = if (compact) 8.dp else 14.dp, vertical = if (compact) 8.dp else 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium.upTo(if (compact) 1f else 1.3f), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                FitMoney(amount, style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium, color = if (amount < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
            }
            if (!largeText && !compact) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = color)
        }
    }
}

@Composable
private fun AlertsCard(plan: PlanViewModel, go: (String) -> Unit) {
    val waiting by plan.suggestions.collectAsStateWithLifecycle()
    if (waiting.isEmpty()) return
    SectionCard(onClick = { go("review") }, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.NotificationsActive, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(t("Bank alerts to review: %1", fmt.digits("${waiting.size}")), Modifier.weight(1f), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleSmall)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun PinnedBar(s: FinanceState, go: (String) -> Unit) {
    val f = fmt
    val p = s.context.period
    val accounts = s.activeAccounts.filter { it.pinned }
    val categories = s.activeCategories.filter { it.pinned }
    if (accounts.isEmpty() && categories.isEmpty() && s.settings.savedFilters.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        accounts.forEach { x -> Chip(x.name, icon = CategoryIcons.account(x.type)) { go("transactions?account=${x.id}") } }
        categories.forEach { x -> Chip(f.t(x.name), icon = CategoryIcons.of(x.icon)) { go("transactions?category=${x.id}&from=${p.start}&to=${p.end}") } }
        s.settings.savedFilters.forEach { x -> Chip(x.name, icon = Icons.Rounded.FilterList) { go(x.route) } }
    }
}

/** Net worth and every account as a tile, side by side, so ten accounts take no more room than two. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AccountsCard(s: FinanceState, plan: PlanViewModel, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    var math by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val shown = s.balances.filter { !it.account.archived }.sortedByDescending { it.account.pinned }
    SectionCard {
        CardTitle(if (compact) t("Net worth") else t("Accounts"), action = t("Accounts").takeIf { compact } ?: t("See all"), onAction = { go("accounts") })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClickLabel = t("Show the math")) { math = true }) {
                if (!compact) Hint(t("Everything together"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigMoney(s.context.netWorth, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineMedium)
                    // Against the end of last month.
                    val change = remember(s) { s.worthHistory(2).let { l -> if (l.size > 1) MoneyMath.deltaBps(l.last(), l[l.size - 2]) else null } }
                    app.mizan.budget.ui.DeltaChip(change, goodWhenUp = true)
                }
            }
            InfoButton({ math = true }, t("Show the math"))
        }
        if (!compact) VSpace(10.dp)
        // Small, the accounts are a row to swipe through. Otherwise every one has its line.
        if (!compact) shown.forEach { b ->
            ListRow(b.account.name, Modifier.testTag("home_account_${b.account.name}"), subtitle = t(accountTypeName(b.account.type)), onClick = { go("accountpage/${b.account.id}") }, leading = { app.mizan.budget.ui.IconTile(CategoryIcons.account(b.account.type), chartColor(b.account.color, 0).toArgb().toLong() and 0xFFFFFFFFL) }, trailing = {
                MoneyText(b.current, currency = b.account.currency, style = MaterialTheme.typography.titleMedium, color = if (b.current < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
            })
        }
        if (!compact) FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ quick.openDeposit() }, Modifier.testTag("home_deposit")) { Icon(Icons.Rounded.AddCard, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(t("Deposit to account")) }
            OutlinedButton({ adding = true }, Modifier.testTag("home_add_account")) { Icon(Icons.Rounded.Add, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Add account")) }
        }
        if (compact) Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEach { b ->
                val tint = chartColor(b.account.color, 0)
                Surface({ go("accountpage/${b.account.id}") }, shape = MaterialTheme.shapes.medium, color = tint.copy(alpha = 0.12f)) {
                    Column(Modifier.widthIn(min = 116.dp, max = 170.dp).padding(12.dp)) {
                        Icon(CategoryIcons.account(b.account.type), null, Modifier.size(20.dp), tint = tint)
                        VSpace(8.dp)
                        Text(b.account.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        MoneyText(b.current, currency = b.account.currency, style = MaterialTheme.typography.titleSmall, color = if (b.current < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
    if (adding) AccountForm(app.mizan.core.domain.Account(name = "", type = app.mizan.core.domain.AccountType.BANK, currency = s.settings.baseCurrency, color = AccountColors[s.accounts.size % AccountColors.size]), plan) { adding = false }
    if (math) MathDialog(
        t("Net worth"), s.balances.filter { it.account.includeInNetWorth }.map { MathLine(it.account.name, f.money(it.base)) } + MathLine(t("Net worth"), f.money(s.context.netWorth), strong = true),
        t("Accounts in other currencies are converted at the newest saved rate."),
    ) { math = false }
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
private fun BudgetsCard(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    if (s.context.budgets.isEmpty()) return PromptCard(t("Monthly limits"), t("No monthly limit set yet. Tap to give a category one."), t("Set limit")) { go("categories") }
    val f = fmt
    SectionCard {
        CardTitle(t("Monthly limits"), action = t("See all"), onAction = { go("budgets") })
        s.context.budgets.take(if (compact) 3 else 5).forEach { v ->
            VSpace(if (compact) 6.dp else 10.dp)
            Row { Text(f.t(v.budget.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); LeftText(v.status, saving = v.budget.categoryIds == listOfNotNull(s.savingsCategory?.id)) }
            if (!compact) BudgetBar(v.status.usedBps, v.status.paceBps, v.status.level)
        }
    }
}

@Composable
private fun UpcomingCard(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val next = remember(s, compact) { ScheduleBuilder.upcoming(s.context.recurring, Period(s.today, s.today.plusDays(if (compact) 7 else 30)), s.context.toBase).take(if (compact) 3 else 5) }
    if (s.context.recurring.none { it.active }) return PromptCard(t("Coming up"), t("Add your rent, subscriptions and other bills, and nothing comes as a surprise."), t("Add bill")) { go("recurring") }
    SectionCard {
        CardTitle(t("Coming up"), action = t("See all"), onAction = { go("recurring") })
        if (next.isEmpty()) Hint(t("Nothing is due in the next 7 days."))
        val soon = if (compact) null else remember(s) { app.mizan.core.domain.OutlookPlanner.plan(s.context, 30).forecast }
        next.forEach { x -> ListRow(x.label, subtitle = f.dayHeading(x.date, s.today), trailing = { MoneyText(x.amount, signed = true, color = if (x.amount > 0) moneyColors.income else MaterialTheme.colorScheme.onSurface) }) }
        if (soon != null) ListRow(t("Balance in 30 days"), subtitle = t("If life goes on as usual"), onClick = { go("outlook") }, trailing = { Text(t("about %1", f.money(soon.end)), style = MaterialTheme.typography.titleSmall, color = if (soon.goesNegative) moneyColors.expense else MaterialTheme.colorScheme.onSurface) })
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

@Composable
private fun RecentCard(s: FinanceState, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    if (s.transactions.isEmpty()) {
        EmptyState(Icons.Rounded.ReceiptLong, t("No entries yet"), t("Tap + to add your first expense. It stays on this phone unless you make a backup."), action = t("Add expense"), onAction = { quick.openNew() })
        return
    }
    val f = fmt
    SectionCard {
        CardTitle(t("Recent"), action = t("See all"), onAction = { go("transactions") })
        s.transactions.asSequence().filter { !it.arrives }.take(if (compact) 3 else 6).forEach { x -> TransactionLine(x, s, f, Modifier, merged = true, onClick = { go("tx/${x.id}") }) }
    }
}
