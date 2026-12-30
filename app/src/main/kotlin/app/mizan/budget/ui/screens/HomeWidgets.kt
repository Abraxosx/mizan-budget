package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Diversity3
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.HomeCard
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.FlowChart
import app.mizan.budget.ui.HSpace
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.LegendDot
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.MonthGrid
import app.mizan.budget.ui.RingChart
import app.mizan.budget.ui.RingSlice
import app.mizan.budget.ui.ScreenPadding
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.ShareBar
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fadingEdge
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.budget.ui.toScreenEdges
import app.mizan.core.domain.Conscience
import app.mizan.core.domain.FamilyReport
import app.mizan.core.domain.OutlookPlanner
import app.mizan.core.domain.SavingsAnalytics
import app.mizan.core.domain.SavingsBasis
import app.mizan.core.domain.ScheduleBuilder
import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.DebtInput
import app.mizan.core.math.DebtMath
import app.mizan.core.math.FiftyThirtyTwenty
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.PayoffStrategy
import app.mizan.core.math.Period
import app.mizan.core.math.SavingsMath
import app.mizan.core.math.TimeRanges
import kotlinx.collections.immutable.toImmutableList
import org.koin.androidx.compose.koinViewModel

/** A widget of Home as the catalog shows it. [sizes] is true when it can be shown small. */
class HomeWidget(val card: HomeCard, val name: String, val about: String, val icon: ImageVector, val color: Long, val group: String, val sizes: Boolean = true)

private const val NOW = "Every day"
private const val PLAN = "Plans and savings"
private const val BACK = "Look back"
private const val MORE = "Shopping, family and more"

val homeWidgets: List<HomeWidget> = listOf(
    HomeWidget(HomeCard.SAFE, "Safe to spend", "What is left for this month and for today", Icons.Rounded.Shield, 0xFF0F766E, NOW),
    HomeWidget(HomeCard.CONSCIENCE, "A friendly word", "Shows up when spending runs ahead or something was unusually large", Icons.Rounded.Psychology, 0xFF7A6BC4, NOW, sizes = false),
    HomeWidget(HomeCard.ACCOUNTS, "Accounts", "Every account with its balance in one row, and the total", Icons.Rounded.AccountBalance, 0xFF3F7CAC, NOW),
    HomeWidget(HomeCard.ACTIONS, "Quick buttons", "Add an expense, your salary or savings, and open categories", Icons.Rounded.TouchApp, 0xFFB5483A, NOW, sizes = false),
    HomeWidget(HomeCard.LOOKS, "Insights and reports", "Charts and tables of your spending, one tap away", Icons.Rounded.Insights, 0xFF2F86B0, NOW, sizes = false),
    HomeWidget(HomeCard.PILLS, "This month in four figures", "Income, expenses, savings and what remains, with the change", Icons.Rounded.GridView, 0xFF2F8F5B, NOW),
    HomeWidget(HomeCard.START, "Get started", "The first steps, until they are done", Icons.Rounded.Checklist, 0xFF0F766E, NOW, sizes = false),
    HomeWidget(HomeCard.DUE, "Due soon", "One row with what has to be paid in the next 7 days. Hidden when there is nothing", Icons.Rounded.Event, 0xFFB5483A, NOW, sizes = false),
    HomeWidget(HomeCard.RECENT, "Recent entries", "What you wrote down last", Icons.Rounded.ReceiptLong, 0xFF577590, NOW),
    HomeWidget(HomeCard.SPEED, "1-tap shortcuts", "What you buy often. One tap saves it, and new ones come from your habits", Icons.Rounded.Bolt, 0xFFB0892F, NOW),
    HomeWidget(HomeCard.TEMPLATES, "Pinned favorites", "Accounts, categories and filters you pinned", Icons.Rounded.PushPin, 0xFFAD5389, NOW, sizes = false),
    HomeWidget(HomeCard.SHORTCUTS, "Shortcuts", "Bills, debts, investments and shopping", Icons.Rounded.Apps, 0xFF5F6F79, NOW, sizes = false),
    HomeWidget(HomeCard.ALERTS, "Bank alerts", "Shows up when a bank message waits for you", Icons.Rounded.NotificationsActive, 0xFFC4683C, NOW, sizes = false),
    HomeWidget(HomeCard.CASH, "Cash check", "Reminds you once a week to count your cash", Icons.Rounded.Payments, 0xFF2F8F5B, NOW, sizes = false),
    HomeWidget(HomeCard.PLAN, "Your plan", "What your savings plan wants, and how this period goes", Icons.Rounded.PieChart, 0xFF0F766E, PLAN, sizes = false),
    HomeWidget(HomeCard.CHECKIN, "Weekly look", "Once a week: what is still open, all in one place", Icons.Rounded.CalendarMonth, 0xFF2F8F5B, NOW, sizes = false),
    HomeWidget(HomeCard.CHART, "Your chart", "A chart you asked for, always up to date", Icons.Rounded.PieChart, 0xFF7A6BC4, BACK, sizes = false),
    HomeWidget(HomeCard.BUDGETS, "Budgets", "The three limits that need a look", Icons.Rounded.PieChart, 0xFF0F766E, PLAN),
    HomeWidget(HomeCard.UPCOMING, "Coming bills", "What is due in the next 7 or 30 days", Icons.Rounded.EventRepeat, 0xFF2B6CB0, PLAN),
    HomeWidget(HomeCard.SUBSCRIPTIONS, "Subscriptions", "What they cost each month and each year, and what renews next", Icons.Rounded.Subscriptions, 0xFFB5483A, PLAN),
    HomeWidget(HomeCard.INSTALLMENTS, "Installments and circles", "What is left to pay and the next payment", Icons.Rounded.CreditScore, 0xFFB5483A, PLAN),
    HomeWidget(HomeCard.SAVINGS, "Savings", "What you put aside, its part of your income, and where it leads in 1 and 5 years", Icons.Rounded.Savings, 0xFF7A6BC4, PLAN),
    HomeWidget(HomeCard.GOALS, "Goals", "How far each savings goal is", Icons.Rounded.Flag, 0xFF0F766E, PLAN),
    HomeWidget(HomeCard.WORTH, "Net worth", "What you own less what you owe, and how it moved", Icons.Rounded.TrendingUp, 0xFF3F7CAC, BACK),
    HomeWidget(HomeCard.DEBTS, "Debts", "What you owe and when you are free of it", Icons.Rounded.MoneyOff, 0xFFB5483A, PLAN),
    HomeWidget(HomeCard.RULE, "Needs, wants, savings", "Your month next to the 50/30/20 rule", Icons.Rounded.DonutLarge, 0xFF4B6FA5, BACK),
    HomeWidget(HomeCard.FLOW, "Cash flow", "Income and spending, month by month", Icons.Rounded.SwapVert, 0xFF2A9D8F, BACK),
    HomeWidget(HomeCard.PACE, "Spending pace", "Are you ahead of an even month?", Icons.Rounded.ShowChart, 0xFFC4683C, BACK),
    HomeWidget(HomeCard.HEATMAP, "Spending days", "The darker the day, the more you spent", Icons.Rounded.CalendarMonth, 0xFFB0892F, BACK),
    HomeWidget(HomeCard.STREAK, "No-spend days", "Days without a single expense", Icons.Rounded.Whatshot, 0xFFC4683C, BACK, sizes = false),
    HomeWidget(HomeCard.CATEGORIES, "Top categories", "Where most of it went", Icons.Rounded.TrendingDown, 0xFF6C5B9E, BACK),
    HomeWidget(HomeCard.NARRATIVE, "Last period in three lines", "The month before, in plain words", Icons.Rounded.Speed, 0xFF577590, BACK, sizes = false),
    HomeWidget(HomeCard.SHOPPING, "Shopping list", "Tick things off right on Home", Icons.Rounded.ShoppingBasket, 0xFFC4683C, MORE),
    HomeWidget(HomeCard.FAMILY, "Family budget", "What the family spent and who paid", Icons.Rounded.Groups, 0xFFAD5389, MORE),
    HomeWidget(HomeCard.OUTINGS, "My outings", "Bills with friends and who still owes whom", Icons.Rounded.Restaurant, 0xFF7A6BC4, MORE),
    HomeWidget(HomeCard.GROUPS, "Group costs", "What trips and shared flats owe you, or you them", Icons.Rounded.Diversity3, 0xFF7A6BC4, MORE),
    HomeWidget(HomeCard.LOYALTY, "Loyalty & gift cards", "Your cards for the till, one tap away", Icons.Rounded.CreditCard, 0xFF7A6BC4, MORE, sizes = false),
    HomeWidget(HomeCard.RATE, "Dollar rate", "The market price of 100 dollars", Icons.Rounded.CurrencyExchange, 0xFF0F766E, MORE, sizes = false),
    HomeWidget(HomeCard.DISCOVER, "Discover", "A part of Mizan you have not used yet", Icons.Rounded.Explore, 0xFF0F766E, MORE, sizes = false),
    HomeWidget(HomeCard.TIP, "Tip of the day", "One hint that fits your numbers", Icons.Rounded.Lightbulb, 0xFFB0892F, MORE, sizes = false),
)

/** Says what will be here, and the tap that begins it. */
@Composable
internal fun PromptCard(title: String, text: String, action: String, onClick: () -> Unit) = SectionCard {
    CardTitle(title)
    Hint(text)
    LinkButton(onClick, Modifier.offset(x = (-12).dp)) { Text(action) }
}

@Composable
internal fun SavingsWidget(s: FinanceState, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val total = remember(s) { SavingsAnalytics.total(s.balances, s.context.goals) }
    if (total == 0L && s.movedDays.isEmpty()) return PromptCard(t("Savings"), t("Nothing put aside yet. Even a small amount counts."), t("Put in savings")) { quick.openSavings() }
    val now = s.moved(s.context.period)
    val plan = s.limitOf(s.savingsCategory?.id)?.limit
    SectionCard(onClick = { go("savings") }) {
        CardTitle(t("Savings"), action = t("Put in savings"), onAction = { quick.openSavings() })
        BigMoney(total, style = MaterialTheme.typography.headlineMedium)
        val part = s.analytics.income(s.context.period).takeIf { it > 0 }?.let { MoneyMath.ratioBps(now, it) }
        Hint((if (plan != null) t("This month: %1 of %2", f.money(now), f.money(plan)) else t("This month: %1", f.money(now, signed = true))) + (part?.let { " · " + t("%1 of income", f.percent(it)) } ?: ""))
        if (compact) return@SectionCard
        // The same figures as on the savings page: the average of the last finished months.
        val ahead = remember(s) {
            val done = SavingsAnalytics.months(SavingsBasis.MOVED, s.today, 13, s.analytics, s.accounts, s.transactions, s.context.goals, s.goalContributions).dropLast(1)
            if (done.all { it.saved == 0L }) null else runCatching { SavingsMath.averageMonthly(done, 3).let { m -> SavingsMath.project(total, m, 12, 0).total to SavingsMath.project(total, m, 60, 0).total } }.getOrNull()
        }
        if (ahead != null) Hint(t("In 1 year: %1 · in 5 years: %2", f.money(ahead.first), f.money(ahead.second)))
    }
}

/** What is owned less what is owed, with the last year behind it. */
@Composable
internal fun WorthWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val history = remember(s) { s.worthHistory(13).toImmutableList() }
    SectionCard(onClick = { go("accounts") }) {
        CardTitle(t("Net worth"), delta = if (history.size > 1) MoneyMath.deltaBps(history.last(), history[history.size - 2]) else null, goodWhenUp = true)
        BigMoney(s.context.netWorth, style = MaterialTheme.typography.headlineMedium)
        if (history.size > 1) Hint(t("Compared with the end of last month"))
        if (!compact && history.size > 2) app.mizan.budget.ui.TrendChart(history, f.month(s.today.withDayClamped(1).plusMonths(1 - history.size)), t("Now"), Modifier.padding(top = 10.dp), 90.dp)
    }
}

@Composable
internal fun ShoppingWidget(compact: Boolean, go: (String) -> Unit) {
    val vm = koinViewModel<ShoppingViewModel>()
    val lists by vm.lists.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val shown = lists ?: return
    val list = shown.firstOrNull { l -> items.any { it.listId == l.id && !it.checked } } ?: shown.firstOrNull()
        ?: return PromptCard(t("Shopping list"), t("Write down what you need, and tick it off here."), t("Make a list")) { go("lists") }
    val mine = items.filter { it.listId == list.id }
    val open = mine.filter { !it.checked }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val f = fmt
    SectionCard {
        CardTitle(list.name, action = t("Open"), onAction = { go("list/${list.id}") })
        Hint(if (open.isEmpty()) t("Everything is ticked off.") else t("%1 of %2 still to buy", f.digits("${open.size}"), f.digits("${mine.size}")))
        open.take(if (compact) 3 else 6).forEach { i ->
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm); vm.tick(i) }.heightIn(min = 48.dp).testTag("tick_${i.name}"), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(i.checked, { vm.tick(i) })
                Text(i.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                i.cost?.let { Text(f.money(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
internal fun FamilyWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val vm = koinViewModel<FamilyViewModel>()
    val space by vm.space.collectAsStateWithLifecycle()
    val x = space ?: return PromptCard(t("Family budget"), t("Share a budget with your household. Your own entries stay private."), t("Look at it")) { go("family") }
    val f = fmt
    val currency = x.state.currency
    val r = remember(x.state, s.today) { FamilyReport(x.state, TimeRanges.monthOf(s.today)) }
    SectionCard(onClick = { go("family") }) {
        CardTitle(x.state.name.ifEmpty { t("Family budget") })
        Hint(t("Spent this month"))
        BigMoney(r.expenses, currency = currency, style = MaterialTheme.typography.headlineMedium)
        if (compact) return@SectionCard
        val most = r.contributed.values.maxOrNull() ?: 0L
        if (most > 0) VSpace(6.dp)
        if (most > 0) r.contributed.entries.sortedByDescending { it.value }.take(4).forEach { (id, amount) ->
            Row(Modifier.padding(top = 6.dp)) { Text(x.state.members[id]?.name ?: "?", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(f.money(amount, currency), style = MaterialTheme.typography.titleSmall) }
            BudgetBar(MoneyMath.ratioBps(amount, most) ?: 0L, null, BudgetLevel.OK, height = 8.dp)
        }
    }
}

@Composable
internal fun RuleWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val p = s.context.period
    val names = mapOf(Bucket.NEEDS to "Needs", Bucket.WANTS to "Wants", Bucket.SAVINGS to "Savings")
    val colors = mapOf(Bucket.NEEDS to chartColor(0xFF4B6FA5.toInt(), 0), Bucket.WANTS to chartColor(0xFFC4683C.toInt(), 1), Bucket.SAVINGS to moneyColors.income)
    val income = remember(s) { s.analytics.income(p) }
    // As on the insights page, whatever was not spent counts as saved.
    val values = remember(s) { val spend = s.analytics.spend(p); FiftyThirtyTwenty.evaluate(income, s.analytics.byBucket(p)).map { it to if (it.bucket == Bucket.SAVINGS) it.actual + maxOf(0L, income - spend) else it.actual } }
    if (values.all { it.second <= 0 }) return PromptCard(t("Needs, wants, savings"), t("Add an income or an expense, and see how your month compares with 50/30/20."), t("Insights")) { go("insights") }
    fun open(b: Bucket) = go("transactions?bucket=${b.name}&from=${p.start}&to=${p.end}")
    SectionCard(onClick = { go("insights") }) {
        CardTitle(t("Needs, wants, savings"))
        VSpace(8.dp)
        if (compact) ShareBar(values.filter { it.second > 0 }.map { (b, v) -> colors.getValue(b.bucket) to v }.toImmutableList())
        else Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            RingChart(values.filter { it.second > 0 }.map { (b, v) -> RingSlice(b.bucket.ordinal.toLong(), f.t(names.getValue(b.bucket)), v, colors.getValue(b.bucket)) }.toImmutableList(), size = 150.dp, onTap = { x -> x.key?.let { open(Bucket.entries[it.toInt()]) } }) { Hint("50/30/20") }
        }
        VSpace(6.dp)
        val whole = maxOf(income, values.sumOf { it.second })
        values.forEach { (b, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendDot(colors.getValue(b.bucket)); HSpace(8.dp)
                Text(f.t(names.getValue(b.bucket)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(t("%1 of %2", f.percent(MoneyMath.ratioBps(v, whole) ?: 0), f.percent(b.targetBps)), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@Composable
internal fun FlowWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val months = remember(s, compact) { OutlookPlanner.past(s.context, if (compact) 4 else 6) }
    if (months.isEmpty()) return PromptCard(t("Cash flow"), t("Income and spending of each month appear here."), t("Insights")) { go("insights") }
    SectionCard(onClick = { go("insights") }) {
        CardTitle(t("Cash flow"))
        val last = months.last()
        Hint(t("%1 in, %2 out", f.money(last.income), f.money(last.spend)))
        VSpace(8.dp)
        FlowChart(flowColumns(months, f), height = if (compact) 80.dp else 140.dp) { i -> months[i].month.let { p -> go("transactions?from=${p.start}&to=${p.end}") } }
        if (!compact) FlowLegend()
    }
}

@Composable
internal fun HeatWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val range: Period = if (compact) TimeRanges.weekOf(s.today, s.settings.firstWeekday) else TimeRanges.monthOf(s.today)
    val spent = remember(s, compact) { s.analytics.perDay(range) }
    SectionCard {
        CardTitle(t("Spending days"))
        Hint(if (compact) t("This week") else fmt.month(range.start))
        VSpace(8.dp)
        MonthGrid(range, s.settings.firstWeekday, s.today, spent) { d -> go("transactions?from=$d&to=$d") }
    }
}

@Composable
internal fun DebtsWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val debts = s.context.debts.filter { it.balance > 0 }
    if (debts.isEmpty()) return PromptCard(t("Debts"), if (s.context.debts.isEmpty()) t("Add what you owe, and see when you are free of it.") else t("Everything is paid off. Well done."), t("Open")) { go("debts") }
    val f = fmt
    val total = debts.sumOf { it.balance }
    val plan = remember(debts) { DebtMath.plan(debts.map { DebtInput(it.id, it.name, it.balance, it.aprBps, it.minimum) }, 0, PayoffStrategy.AVALANCHE) }
    SectionCard(onClick = { go("debts") }) {
        CardTitle(t("Debts"))
        BigMoney(total, style = MaterialTheme.typography.headlineMedium)
        Hint(if (plan == null) t("At these payments the debt never ends. Tap to see what helps.") else t("Free of debt in %1", f.month(s.today.plusMonths(maxOf(0, plan.months - 1)))))
        if (compact) return@SectionCard
        debts.sortedByDescending { it.balance }.take(4).forEach { d ->
            Row(Modifier.padding(top = 8.dp)) { Text(d.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); Text(f.money(d.balance), style = MaterialTheme.typography.titleSmall) }
            DebtBar(d)
            if (debts.size > 1) plan?.payoffMonths?.firstOrNull { it.first == d.id }?.second?.let { Hint(t("Paid off in %1", f.month(s.today.plusMonths(maxOf(0, it - 1))))) }
        }
    }
}

/** Something worth a second look, said kindly. Put away, it stays away until there is another reason. */
@Composable
internal fun ConscienceCard(x: Conscience, app: AppViewModel, go: (String) -> Unit) {
    val f = fmt
    SectionCard {
        Row(verticalAlignment = Alignment.Top) {
            Text(f.message(x.text), Modifier.weight(1f).padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
            androidx.compose.material3.IconButton({ app.update { it.copy(conscienceDone = x.key) } }, Modifier.offset(x = 12.dp, y = (-8).dp).testTag("conscience_done")) { androidx.compose.material3.Icon(Icons.Rounded.Close, t("All good"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        LinkButton({ go("reports/THIS_MONTH") }, Modifier.offset(x = (-12).dp).testTag("where_did_it_go")) { Text(t("Where did my money go?")) }
    }
}

private class Discovery(val key: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val text: String, val route: String, val used: (FinanceState) -> Boolean)

/** What somebody has not touched yet, the most useful first. */
private val discoveries = listOf(
    Discovery("shortcuts", Icons.Rounded.Bolt, "Save a coffee with one tap", "Keep what you buy often as a shortcut, with its amount and category.", "shortcuts") { it.shortcuts.isNotEmpty() },
    Discovery("outings", Icons.Rounded.Restaurant, "Split the bill", "Photograph a restaurant bill, tap who had what, and send everyone their part.", "outings") { it.outings.isNotEmpty() },
    Discovery("commitments", Icons.Rounded.CreditScore, "Paying in installments?", "Follow installment plans and savings circles, and be reminded of every round.", "commitments") { it.installments.isNotEmpty() || it.circles.isNotEmpty() },
    Discovery("lists", Icons.Rounded.ShoppingBasket, "Shop with a list", "Write down what you need for the bazaar and see at once whether the money is enough.", "lists") { false },
    Discovery("savingrate", Icons.Rounded.Savings, "Save a part of your income", "Choose a percentage, and Mizan shows what it brings in 1 and 5 years.", "savings") { it.limitOf(it.savingsCategory?.id) != null },
    Discovery("reports", Icons.Rounded.TableChart, "Every month side by side", "The reports show each category month by month, down to the single entry.", "reports") { it.transactions.size < 15 },
    Discovery("copilot", Icons.Rounded.AutoAwesome, "Just say it", "Tell the assistant: 50 coffee and 120 gas. Or ask where your money went.", "copilot") { false },
    Discovery("family", Icons.Rounded.Groups, "Plan together", "Share a budget with your family, end-to-end encrypted.", "family") { false },
    Discovery("goals", Icons.Rounded.Flag, "Save for something", "A goal shows how much to put aside each month.", "goals") { it.context.goals.isNotEmpty() },
)

internal fun discoveryFor(s: FinanceState): String? = if (s.transactions.size < 3) null else discoveries.firstOrNull { it.key !in s.settings.discovered && !it.used(s) }?.key

@Composable
internal fun DiscoverCard(s: FinanceState, app: AppViewModel, go: (String) -> Unit) {
    val x = discoveries.firstOrNull { it.key == discoveryFor(s) } ?: return
    fun done() = app.update { it.copy(discovered = it.discovered + x.key) }
    SectionCard(onClick = { done(); go(x.route) }) {
        ListRow(t(x.title), Modifier.testTag("discover_${x.key}"), subtitle = t(x.text), leading = { IconTile(x.icon, 0xFF0F766E) }, trailing = {
            androidx.compose.material3.IconButton({ done() }, Modifier.testTag("discover_away")) { androidx.compose.material3.Icon(Icons.Rounded.Close, t("Not interested")) }
        })
    }
}

/** What to say today, and the page it is about. Something in the person's own numbers comes before general advice. */
internal fun tipFor(s: FinanceState, f: app.mizan.budget.ui.Formatter): Pair<String, String> {
    s.context.budgets.firstOrNull { it.status.level == BudgetLevel.OVER }?.let { return f.t("%1 is over its limit by %2. Move the limit, or take it easy there until the month ends.", f.t(it.budget.name), f.money(-it.status.remaining)) to "categories" }
    ScheduleBuilder.upcoming(s.context.recurring, Period(s.today, s.today.plusDays(2)), s.context.toBase).firstOrNull { it.amount < 0 }?.let { return f.t("%1 is due soon: %2.", it.label, f.money(-it.amount)) to "recurring" }
    s.limitOf(s.savingsCategory?.id)?.limit?.let { plan -> val left = plan - s.moved(s.context.period); if (left > 0) return f.t("%1 more, and this month's savings are complete.", f.money(left)) to "savings" }
    if (s.context.budgets.isEmpty()) return f.t("Give one category a monthly limit. One is enough to begin.") to "categories"
    return general[Math.floorMod(s.today.epochDay, general.size.toLong()).toInt()].let { (text, route) -> f.t(text) to route }
}

private val general = listOf(
    "Put savings aside on payday, before the money is spent." to "savings", "Swipe an entry to the side to edit or delete it." to "transactions",
    "Ask the assistant for any chart in your own words." to "copilot", "A weekly cash check finds forgotten expenses in a minute." to "cash",
    "Hold a card on Home and drag it where you want it." to "customize", "Keep what you buy often as a shortcut, and one tap writes it down." to "shortcuts",
    "Write the shopping list here. Mizan remembers what things cost." to "lists", "Look at your subscriptions. Which one did you not use this month?" to "recurring",
)

@Composable
internal fun TipWidget(s: FinanceState, go: (String) -> Unit) {
    val f = fmt
    val (text, route) = remember(s, f) { tipFor(s, f) }
    SectionCard(onClick = { go(route) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.material3.Icon(Icons.Rounded.Lightbulb, null, tint = MaterialTheme.colorScheme.primary)
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** What has to be paid in the next seven days, as one row to swipe through. */
@Composable
internal fun DueStrip(s: FinanceState, go: (String) -> Unit) {
    val f = fmt
    Column {
        RailTitle(t("Due soon"), t("See all")) { go("subscriptions") }
        VSpace(8.dp)
        val row = androidx.compose.foundation.lazy.rememberLazyListState()
        androidx.compose.foundation.lazy.LazyRow(Modifier.toScreenEdges().fillMaxWidth().testTag("due_strip").fadingEdge({ row.canScrollForward }, { row.canScrollBackward }), row, androidx.compose.foundation.layout.PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(s.dueSoon.size, { s.dueSoon[it].key }) { i ->
                val x = s.dueSoon[i]
                val days = s.today.daysUntil(x.on)
                androidx.compose.material3.Surface({ go(x.route) }, Modifier.testTag("due_${x.name}"), shape = MaterialTheme.shapes.large, color = if (days <= 1) moneyColors.warning.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(x.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.money(x.amount, s.account(x.accountId)?.currency ?: f.baseCurrency), style = MaterialTheme.typography.titleSmall)
                        Hint(if (x.trial) t("Trial ends %1", f.dayHeading(x.on, s.today)) else f.dayHeading(x.on, s.today))
                    }
                }
            }
        }
    }
}

@Composable
internal fun SubscriptionsWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val l = remember(s) { s.context.recurring.filter { it.id > 0 && it.subscription && it.type == app.mizan.core.domain.TxType.EXPENSE } }
    if (l.isEmpty()) return PromptCard(t("Subscriptions"), t("Pick what you subscribe to from the list, and see what it takes in a year."), t("Add")) { go("subscriptions") }
    val on = l.filter { it.active }
    val year = on.sumOf { s.context.toBase(it.accountId, app.mizan.core.domain.BillInsight.yearly(it.amount, it.recurrence)) }
    SectionCard(onClick = { go("subscriptions") }) {
        CardTitle(t("Subscriptions"))
        BigMoney(year / 12, style = MaterialTheme.typography.headlineMedium)
        Hint(t("each month · %1 a year", f.money(year)))
        s.hikes.keys.count { id -> on.any { it.id == id } }.takeIf { it > 0 }?.let { Text(t("More expensive: %1", f.digits("$it")), color = moneyColors.warning, style = MaterialTheme.typography.bodyMedium) }
        if (!compact) on.sortedBy { it.nextDate }.take(3).forEach { x -> ListRow(x.name, subtitle = f.dayHeading(x.nextDate, s.today), trailing = { Text(f.money(x.amount, s.account(x.accountId)?.currency ?: f.baseCurrency), style = MaterialTheme.typography.titleSmall) }) }
    }
}

@Composable
internal fun InstallmentsWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val open = s.installments.filter { !it.plan.done }; val circles = s.circles.filter { !it.plan.done }
    if (open.isEmpty() && circles.isEmpty()) return PromptCard(t("Installments and circles"), t("Add what you pay in parts, such as a phone or a car, or a savings circle with friends. Mizan keeps the money aside and reminds you."), t("Add")) { go("commitments") }
    SectionCard(onClick = { go("commitments") }) {
        CardTitle(t("Installments and circles"))
        if (open.isNotEmpty()) { BigMoney(open.sumOf { s.context.toBase(it.accountId, it.plan.remaining) }, style = MaterialTheme.typography.headlineMedium); Hint(t("left to pay")) }
        (open.map { Triple(it.name, it.plan.nextDue, it.plan.nextAmount to it.accountId) } + circles.map { Triple(it.name, it.plan.nextDue, (it.share as Long?) to it.accountId) }).filter { it.second != null }.sortedBy { it.second }.take(if (compact) 1 else 3).forEach { (n, d, a) ->
            ListRow(n, subtitle = f.dayHeading(d!!, s.today), trailing = { Text(f.money(a.first ?: 0, s.account(a.second)?.currency ?: f.baseCurrency), style = MaterialTheme.typography.titleSmall) })
        }
    }
}

@Composable
internal fun OutingsWidget(s: FinanceState, compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    if (s.outings.isEmpty()) return PromptCard(t("My outings"), t("Photograph a restaurant bill, tap who had what, and send everyone their part."), t("Split a bill")) { go("outings") }
    val open = s.outings.filter { !it.settled }
    SectionCard(onClick = { go("outings") }) {
        CardTitle(t("My outings"))
        if (open.isEmpty()) Hint(t("Everything is settled."))
        open.take(if (compact) 1 else 3).forEach { x -> ListRow(x.name, subtitle = if (x.toMe > 0) t("Friends still owe you") else if (x.owed[0] > 0) t("you owe") else t("%1 open", f.money(x.open + x.bill.open, x.currency)), onClick = { go("outing/${x.id}") }, trailing = { Text(f.money(if (x.toMe > 0) x.toMe else if (x.owed[0] > 0) x.owed[0] else x.bill.total, x.currency), style = MaterialTheme.typography.titleSmall) }) }
    }
}

@Composable
internal fun GroupsWidget(compact: Boolean, go: (String) -> Unit) {
    val f = fmt
    val vm = koinViewModel<WealthViewModel>()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val costs by vm.costs.collectAsStateWithLifecycle()
    val l = (groups ?: return).filter { !it.archived }
    if (l.isEmpty()) return PromptCard(t("Group costs"), t("For a trip, a shared flat or a dinner. Everybody's costs go in, and Mizan says who pays whom."), t("New group")) { go("groups") }
    SectionCard(onClick = { go("groups") }) {
        CardTitle(t("Group costs"))
        l.take(if (compact) 1 else 3).forEach { g ->
            val mine = remember(costs, g) { app.mizan.core.domain.SplitMath.balances(g.members.size, costs.orEmpty().filter { it.groupId == g.id })[0] }
            ListRow(g.name, subtitle = if (mine > 0) t("you get back") else if (mine < 0) t("you owe") else t("even"), onClick = { go("group/${g.id}") }, trailing = { if (mine != 0L) Text(f.money(mine, g.currency, signed = true), style = MaterialTheme.typography.titleSmall, color = if (mine > 0) moneyColors.income else moneyColors.expense) })
        }
    }
}

@Composable
internal fun LoyaltyWidget(go: (String) -> Unit) {
    val f = fmt
    val vm = koinViewModel<WealthViewModel>()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val l = (cards ?: return).filter { !it.archived }
    if (l.isEmpty()) return PromptCard(t("Loyalty & gift cards"), t("Keep the barcodes of your loyalty cards here and show them at the till."), t("Add a card")) { go("cards") }
    Column {
        RailTitle(t("Loyalty & gift cards"), t("See all")) { go("cards") }
        VSpace(8.dp)
        val row = androidx.compose.foundation.lazy.rememberLazyListState()
        androidx.compose.foundation.lazy.LazyRow(Modifier.toScreenEdges().fillMaxWidth().fadingEdge({ row.canScrollForward }, { row.canScrollBackward }), row, androidx.compose.foundation.layout.PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(l.size, { l[it].id }) { i ->
                val c = l[i]
                app.mizan.budget.ui.ColorCard(androidx.compose.ui.graphics.Color(c.color), Modifier.testTag("home_card_${c.name}"), 0.dp, { go("cards?open=${c.id}") }, app.mizan.budget.ui.itemStyle(app.mizan.budget.data.Styled.CARD, c.id)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { Text(c.name, style = MaterialTheme.typography.titleSmall, maxLines = 1); Text(c.balance?.let { f.money(it, c.currency.ifEmpty { f.baseCurrency }) } ?: c.points?.let { t("%1 points", f.digits("$it")) } ?: c.code.takeLast(6), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                }
            }
        }
    }
}
