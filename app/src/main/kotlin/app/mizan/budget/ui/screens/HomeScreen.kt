package app.mizan.budget.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingCartCheckout
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
import app.mizan.budget.ui.FormSheet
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
import app.mizan.budget.ui.withShownOrder
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.ScheduleBuilder
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.StatsMath
import kotlinx.collections.immutable.toImmutableList
import org.koin.compose.koinInject

@Composable
fun HomeScreen(s: FinanceState, app: AppViewModel, plan: PlanViewModel, quick: QuickAddViewModel, padding: PaddingValues, go: (String) -> Unit) {
    var arranging by rememberSaveable { mutableStateOf(false) }
    val waiting by plan.suggestions.collectAsStateWithLifecycle()
    val templates by plan.templates.collectAsStateWithLifecycle()
    // Cards with nothing to show are left out, so they do not leave a gap.
    val cards = s.settings.homeCards.filter { card ->
        card !in s.settings.hiddenCards && when (card) {
            HomeCard.ALERTS -> waiting.isNotEmpty()
            HomeCard.TEMPLATES -> templates.any { it.pinned } || s.activeAccounts.any { it.pinned } || s.activeCategories.any { it.pinned } || s.settings.savedFilters.isNotEmpty()
            HomeCard.BUDGETS -> s.context.budgets.isNotEmpty()
            HomeCard.CASH -> cashCheckDue(s)
            HomeCard.RATE -> wantsDollarRate(s)
            HomeCard.RECENT -> s.transactions.isNotEmpty() || !wantsStart(s)
            HomeCard.GOALS -> s.context.goals.isNotEmpty()
            HomeCard.UPCOMING -> s.context.recurring.any { it.active }
            HomeCard.STREAK -> s.settings.streaks && s.analytics.earliest != null
            HomeCard.PACE, HomeCard.CATEGORIES -> s.analytics.spend(s.context.period) != 0L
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
            IconButton({ go("copilot") }) { Icon(Icons.Rounded.AutoAwesome, t("Ask")) }
            IconButton({ go("settings") }, Modifier.testTag("open_settings")) { Icon(Icons.Rounded.Settings, t("Settings")) }
        },
    ) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding()), bottom = 96.dp, state = reorder.list, listModifier = Modifier.testTag("home_cards")) {
            if (s.missingRates.isNotEmpty()) item(key = "rates", contentType = "notice") {
                SectionCard(onClick = { go("rates") }, color = MaterialTheme.colorScheme.errorContainer) {
                    Text(t("Add a rate for %1 so its balance counts in your totals.", s.missingRates.joinToString()), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            val start = wantsStart(s)
            fun first() = item(key = "start", contentType = "start") {
                StartCard(s, app) { step -> when (step) { "add" -> quick.openNew(); "salary" -> quick.openSalary(); "savings" -> quick.openSavings(); else -> go(step) } }
            }
            if (start && HomeCard.ACTIONS !in order) first()
            order.forEach { card ->
                item(key = card.name, contentType = card.name) {
                    val held = reorder.dragged == card.name
                    val corners = MaterialTheme.shapes.large
                    // The row of pinned chips has no surface that could cast a shadow.
                    val raised = card != HomeCard.TEMPLATES
                    // The card in hand follows the finger; the others glide out of its way.
                    val place = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.shift; scaleX = 1.02f; scaleY = 1.02f; if (raised) { shadowElevation = 10.dp.toPx(); shape = corners } } else Modifier.animateItem()
                    Box(Modifier.reorderItem(reorder, card.name).then(place)) { HomeCardContent(card, s, app, plan, quick, go) }
                }
                if (start && card == HomeCard.ACTIONS) first()
            }
            item(key = "arrange", contentType = "arrange") { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TextButton({ arranging = true }) { Icon(Icons.Rounded.Tune, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(t("Arrange cards")) } } }
        }
    }
    if (arranging) ArrangeCards(s, app) { arranging = false }
}

@Composable
private fun HomeCardContent(card: HomeCard, s: FinanceState, app: AppViewModel, plan: PlanViewModel, quick: QuickAddViewModel, go: (String) -> Unit) {
    Box {
        when (card) {
            HomeCard.SAFE -> SafeCard(s, go)
            HomeCard.ACTIONS -> ActionsCard(s, quick, go)
            HomeCard.SHORTCUTS -> Shortcuts(homeShortcuts, all = true, go)
            HomeCard.ALERTS -> AlertsCard(plan, go)
            HomeCard.TEMPLATES -> PinnedBar(s, plan, quick, go)
            HomeCard.ACCOUNTS -> AccountsCard(s, go)
            HomeCard.PACE -> PaceCard(s, go)
            HomeCard.CASH -> CashCard(go)
            HomeCard.RATE -> DollarGlance(s, plan, go)
            HomeCard.BUDGETS -> BudgetsCard(s, go)
            HomeCard.UPCOMING -> UpcomingCard(s, go)
            HomeCard.CATEGORIES -> CategoriesCard(s, go)
            HomeCard.GOALS -> GoalsCard(s, go)
            HomeCard.NARRATIVE -> NarrativeCard(s, go)
            HomeCard.STREAK -> if (s.settings.streaks) StreakCard(s)
            HomeCard.RECENT -> RecentCard(s, go)
        }
    }
}

@Composable
private fun SafeCard(s: FinanceState, go: (String) -> Unit) {
    val f = fmt
    val safe = s.context.safe
    var math by rememberSaveable { mutableStateOf(false) }
    val negative = safe.total < 0
    HeroCard(alarm = negative) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeroText(t("Safe to spend"), Modifier.weight(1f), MaterialTheme.typography.titleMedium)
            IconButton({ math = true }, Modifier.size(32.dp)) { Icon(Icons.Rounded.Info, t("Show the math"), Modifier.size(20.dp)) }
        }
        BigMoney(safe.total, Modifier.fillMaxWidth().clickable(onClickLabel = t("Show the math")) { math = true }.testTag("safe_total"), style = MaterialTheme.typography.displayLarge, color = LocalContentColor.current)
        VSpace(4.dp)
        HeroText(
            if (negative) t("Over by this amount for the period ending %1", f.date(s.context.period.end)) else t("%1 a day until %2", f.money(safe.dailyAllowance), f.date(s.context.period.end)),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (!negative && safe.dailyAllowance > 0) {
            VSpace(14.dp)
            val used = MoneyMath.ratioBps(safe.input.spentToday, safe.dailyAllowance) ?: 0L
            BudgetBar(used, null, if (safe.leftToday < 0) BudgetLevel.OVER else if (used >= 7_500) BudgetLevel.WARNING else BudgetLevel.OK, height = 10.dp)
            VSpace(4.dp)
            HeroText(if (safe.leftToday >= 0) t("Left today: %1", f.money(safe.leftToday)) else t("Over today by %1", f.money(-safe.leftToday)))
        }
        VSpace(14.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

/** The four things done most, and under them what this month looks like so far. */
@Composable
private fun ActionsCard(s: FinanceState, quick: QuickAddViewModel, go: (String) -> Unit) {
    val p = s.context.period
    val range = "from=${p.start}&to=${p.end}"
    val income = remember(s) { s.analytics.income(p) }
    val spent = remember(s) { s.analytics.spend(p) }
    val saved = remember(s) { s.moved(p) }
    SectionCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Shortcut(Icons.Rounded.RemoveCircle, 0xFFB5483A, t("Add expense"), Modifier.testTag("act_expense")) { quick.openNew() }
            Shortcut(Icons.Rounded.Payments, 0xFF2F8F5B, t("Add salary"), Modifier.testTag("act_income")) { quick.openSalary() }
            Shortcut(Icons.Rounded.Savings, 0xFF7A6BC4, t("Move to savings"), Modifier.testTag("act_savings")) { quick.openSavings() }
            Shortcut(Icons.Rounded.Category, 0xFF0F766E, t("Categories"), Modifier.testTag("act_categories")) { go("categories") }
        }
        VSpace(14.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(t("Income"), income, moneyColors.income, "pill_income") { if (income == 0L) quick.openSalary() else go("transactions?type=INCOME&$range") }
                Pill(t("Expenses"), spent, moneyColors.expense, "pill_expenses") { if (spent == 0L) quick.openNew() else go("transactions?type=EXPENSE&$range") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(t("Savings"), saved, chartColor(0xFF7A6BC4.toInt(), 0), "pill_savings") { if (saved == 0L) quick.openSavings() else go("savings") }
                Pill(t("Remaining"), income - spent - saved, MaterialTheme.colorScheme.primary, "pill_remaining") { go("transactions?$range") }
            }
        }
    }
}

@Composable
private fun RowScope.Pill(label: String, amount: Long, color: Color, tag: String, onClick: () -> Unit) {
    Surface(onClick, Modifier.weight(1f).testTag(tag), shape = MaterialTheme.shapes.medium, color = color.copy(alpha = 0.10f)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FitMoney(amount, color = if (amount < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
            }
            if (!largeText) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = color)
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
private fun PinnedBar(s: FinanceState, plan: PlanViewModel, quick: QuickAddViewModel, go: (String) -> Unit) {
    val f = fmt
    val p = s.context.period
    val templates by plan.templates.collectAsStateWithLifecycle()
    val pinned = templates.filter { it.pinned }
    val accounts = s.activeAccounts.filter { it.pinned }
    val categories = s.activeCategories.filter { it.pinned }
    if (pinned.isEmpty() && accounts.isEmpty() && categories.isEmpty() && s.settings.savedFilters.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pinned.forEach { x -> Chip(x.name) { quick.openTemplate(x) } }
        accounts.forEach { x -> Chip(x.name, icon = CategoryIcons.account(x.type)) { go("transactions?account=${x.id}") } }
        categories.forEach { x -> Chip(f.t(x.name), icon = CategoryIcons.of(x.icon)) { go("transactions?category=${x.id}&from=${p.start}&to=${p.end}") } }
        s.settings.savedFilters.forEach { x -> Chip(x.name, icon = Icons.Rounded.FilterList) { go(x.route) } }
        if (pinned.isNotEmpty()) Chip(t("Edit")) { go("templates") }
    }
}

/** Net worth and every account as a tile, side by side, so ten accounts take no more room than two. */
@Composable
private fun AccountsCard(s: FinanceState, go: (String) -> Unit) {
    val f = fmt
    var math by rememberSaveable { mutableStateOf(false) }
    val shown = s.balances.filter { !it.account.archived }.sortedByDescending { it.account.pinned }
    SectionCard {
        CardTitle(t("Accounts"), action = t("See all"), onAction = { go("accounts") })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClickLabel = t("Show the math")) { math = true }) {
                Hint(t("Net worth"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigMoney(s.context.netWorth, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineMedium)
                    // Against the end of last month.
                    val change = remember(s) { s.worthHistory(2).let { l -> if (l.size > 1) MoneyMath.deltaBps(l.last(), l[l.size - 2]) else null } }
                    app.mizan.budget.ui.DeltaChip(change, goodWhenUp = true)
                }
            }
            InfoButton({ math = true }, t("Show the math"))
        }
        VSpace(10.dp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    if (math) MathDialog(
        t("Net worth"), s.balances.filter { it.account.includeInNetWorth }.map { MathLine(it.account.name, f.money(it.base)) } + MathLine(t("Net worth"), f.money(s.context.netWorth), strong = true),
        t("Accounts in other currencies are converted at the newest saved rate."),
    ) { math = false }
}

@Composable
private fun PaceCard(s: FinanceState, go: (String) -> Unit) {
    val p = s.context.period
    val actual = remember(s.analytics, p, s.today) { StatsMath.cumulative(s.analytics.perDay(p), p, s.today).toImmutableList() }
    val target = app.mizan.core.domain.BudgetPlanner.apart(s.context.budgets, s.categories).sumOf { it.status.available }.takeIf { it > 0 }
        ?: maxOf(0L, s.context.safe.input.income - s.context.safe.input.goalContributions - s.context.safe.input.sinkingFunds)
    if (actual.lastOrNull() ?: 0L == 0L) return
    // Against the same number of days of the period before.
    val delta = remember(s.analytics, p, s.today) { s.context.cycle.previous(p).let { b -> MoneyMath.deltaBps(actual.last(), s.analytics.spend(Period(b.start, minOf(b.end, b.start.plusDays(actual.size - 1))))) } }
    SectionCard(onClick = { go("insights") }) {
        CardTitle(t("Spending pace"), delta = delta)
        VSpace(8.dp)
        PaceChart(actual, p.days, target)
    }
}

@Composable
private fun BudgetsCard(s: FinanceState, go: (String) -> Unit) {
    if (s.context.budgets.isEmpty()) return
    val f = fmt
    SectionCard {
        CardTitle(t("Monthly limits"), action = t("See all"), onAction = { go("budgets") })
        s.context.budgets.take(3).forEach { v ->
            VSpace(8.dp)
            Row { Text(f.t(v.budget.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); LeftText(v.status, saving = v.budget.categoryIds == listOfNotNull(s.savingsCategory?.id)) }
            BudgetBar(v.status.usedBps, v.status.paceBps, v.status.level)
        }
    }
}

@Composable
private fun UpcomingCard(s: FinanceState, go: (String) -> Unit) {
    val f = fmt
    val next = remember(s) { ScheduleBuilder.upcoming(s.context.recurring, Period(s.today, s.today.plusDays(30)), s.context.toBase).take(4) }
    if (next.isEmpty()) return
    SectionCard {
        CardTitle(t("Coming up"), action = t("See all"), onAction = { go("recurring") })
        val soon = remember(s) { app.mizan.core.domain.OutlookPlanner.plan(s.context, 30).forecast }
        next.forEach { x -> ListRow(x.label, subtitle = f.dayHeading(x.date, s.today), trailing = { MoneyText(x.amount, signed = true, color = if (x.amount > 0) moneyColors.income else MaterialTheme.colorScheme.onSurface) }) }
        ListRow(t("Balance in 30 days"), subtitle = t("If life goes on as usual"), onClick = { go("outlook") }, trailing = { Text(t("about %1", f.money(soon.end)), style = MaterialTheme.typography.titleSmall, color = if (soon.goesNegative) moneyColors.expense else MaterialTheme.colorScheme.onSurface) })
    }
}

@Composable
private fun CategoriesCard(s: FinanceState, go: (String) -> Unit) {
    val f = fmt
    val p = s.context.period
    val rows = remember(s.analytics, p) { s.analytics.byCategory(p, s.context.cycle.previous(p)) }
    if (rows.isEmpty()) return
    val max = rows.first().total
    SectionCard {
        CardTitle(t("Top categories"), action = t("Insights"), onAction = { go("insights") })
        rows.take(4).forEachIndexed { i, r ->
            RankedBar(f.t(r.name), f.money(r.total), null, r.total, max, chartColor(r.color, i)) { go("transactions?category=${r.categoryId ?: 0}&from=${p.start}&to=${p.end}") }
        }
    }
}

@Composable
private fun GoalsCard(s: FinanceState, go: (String) -> Unit) {
    if (s.context.goals.isEmpty()) return
    val f = fmt
    SectionCard {
        CardTitle(t("Goals"), action = t("See all"), onAction = { go("goals") })
        s.context.goals.take(3).forEach { g ->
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
        lines.forEach { m -> Text("•  " + f.message(m), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun StreakCard(s: FinanceState) {
    val f = fmt
    val first = s.analytics.earliest ?: return
    val p = s.context.period
    val streak = remember(s) { StatsMath.noSpendStreak(s.analytics.perDay(Period(minOf(first, s.today), s.today)).keys, s.today, first) }
    val quiet = remember(s) { val spent = s.analytics.perDay(p).keys; p.dates().count { it <= s.today && it >= first && it !in spent } }
    if (quiet == 0) return
    SectionCard {
        CardTitle(t("No-spend days"))
        VSpace(4.dp)
        Text(t("%1 this period", f.digits("$quiet")), style = MaterialTheme.typography.headlineSmall)
        if (streak > 1) Hint(t("Current streak: %1 days", f.digits("$streak")))
    }
}

@Composable
private fun RecentCard(s: FinanceState, go: (String) -> Unit) {
    if (s.transactions.isEmpty()) {
        EmptyState(Icons.Rounded.ReceiptLong, t("No entries yet"), t("Tap + to add your first expense. It stays on this phone unless you make a backup."))
        return
    }
    val f = fmt
    SectionCard {
        CardTitle(t("Recent"), action = t("See all"), onAction = { go("transactions") })
        s.transactions.take(5).forEach { x -> TransactionLine(x, s, f, Modifier, onClick = { go("tx/${x.id}") }) }
    }
}

/** Long-press a handle and drag, or use the arrows. Both work with TalkBack and large fonts. */
@Composable
private fun ArrangeCards(s: FinanceState, app: AppViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val names = mapOf(
        HomeCard.SAFE to "Safe to spend", HomeCard.ALERTS to "Bank alerts", HomeCard.CASH to "Cash check", HomeCard.RATE to "Dollar rate", HomeCard.TEMPLATES to "Pinned favorites", HomeCard.ACCOUNTS to "Accounts", HomeCard.PACE to "Spending pace", HomeCard.BUDGETS to "Budgets",
        HomeCard.UPCOMING to "Coming up", HomeCard.CATEGORIES to "Top categories", HomeCard.GOALS to "Goals", HomeCard.NARRATIVE to "Last period in three lines", HomeCard.STREAK to "No-spend days", HomeCard.RECENT to "Recent", HomeCard.SHORTCUTS to "Shortcuts", HomeCard.ACTIONS to "Quick buttons and this month",
    )
    val order by rememberUpdatedState(s.settings.homeCards)
    fun move(card: HomeCard, by: Int) {
        val from = order.indexOf(card)
        val to = (from + by).coerceIn(0, order.lastIndex)
        if (from != to) app.update { it.copy(homeCards = it.homeCards.toMutableList().apply { remove(card); add(to, card) }) }
    }
    FormSheet(t("Arrange cards"), onDismiss) {
        order.forEach { card ->
            androidx.compose.runtime.key(card) {
                var drag by remember { mutableFloatStateOf(0f) }
                Surface(Modifier.fillMaxWidth().zIndex(if (drag != 0f) 1f else 0f).graphicsLayer { translationY = drag }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.DragHandle, null,
                            Modifier.size(48.dp).padding(12.dp).pointerInput(card) {
                                val row = 68.dp.toPx()
                                detectDragGesturesAfterLongPress(onDragEnd = { move(card, Math.round(drag / row)); drag = 0f }, onDragCancel = { drag = 0f }) { c, d -> c.consume(); drag += d.y }
                            },
                        )
                        Text(f.t(names.getValue(card)), Modifier.weight(1f).widthIn(min = 60.dp))
                        IconButton({ move(card, -1) }) { Icon(Icons.Rounded.KeyboardArrowUp, t("Move up")) }
                        IconButton({ move(card, 1) }) { Icon(Icons.Rounded.KeyboardArrowDown, t("Move down")) }
                        Switch(card !in s.settings.hiddenCards, { on -> app.update { it.copy(hiddenCards = if (on) it.hiddenCards - card else it.hiddenCards + card) } }, Modifier.padding(horizontal = 6.dp))
                    }
                }
            }
        }
    }
}
