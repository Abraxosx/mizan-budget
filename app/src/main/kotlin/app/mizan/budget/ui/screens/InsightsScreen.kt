package app.mizan.budget.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DateDialog
import app.mizan.budget.ui.DeltaChip
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Gauge
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.InfoButton
import app.mizan.budget.ui.LegendDot
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.MathDialog
import app.mizan.budget.ui.MathLine
import app.mizan.budget.ui.MonthGrid
import app.mizan.budget.ui.PaceChart
import app.mizan.budget.ui.RankedBar
import app.mizan.budget.ui.RingChart
import app.mizan.budget.ui.RingSlice
import app.mizan.budget.ui.SankeyChart
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.StackedBars
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.swipePeriods
import app.mizan.budget.ui.t
import app.mizan.core.domain.Analytics
import app.mizan.core.domain.AnomalyDetector
import app.mizan.core.domain.CategoryTotal
import app.mizan.core.domain.Finding
import app.mizan.core.domain.MerchantTotal
import app.mizan.core.domain.MonthTotals
import app.mizan.core.domain.RunwayView
import app.mizan.core.domain.Sankey
import app.mizan.core.domain.TxScope
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.EmergencyFund
import app.mizan.core.math.FiftyThirtyTwenty
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.RangeKind
import app.mizan.core.math.StatsMath
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.Weekday
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** Every figure for the chosen range, computed off the main thread in one go. */
private class Report(s: FinanceState, val period: Period, kind: RangeKind, val scope: TxScope?) {
    /** Personal or business alone is worked out from its own entries, not by subtracting. */
    private val a = if (scope == null) s.analytics else s.transactions.filter { it.scope == scope }.let { l -> Analytics(s.accounts.map { it.copy(openedOn = null) }, s.categories, l, app.mizan.core.domain.SavingsAnalytics.movedPerDay(s.accounts, l, emptyList(), emptyList()), s.context.toBase) }
    val previous: Period = TimeRanges.previous(kind, period, s.context.cycle)
    val income = a.income(period)
    /** Entries of savings categories are saved, not spent. */
    val spend = a.expenses(period)
    val saved = a.saved(period)
    val left = a.unspent(period)
    val extraDebt = a.extraDebt(period)
    val incomeDelta = MoneyMath.deltaBps(income, a.income(previous))
    val spendDelta = MoneyMath.deltaBps(spend, a.expenses(previous))
    val savings = a.savingsRateBps(period)
    val savingsDelta = savings?.let { x -> a.savingsRateBps(previous)?.let { x - it } }
    val categories: List<CategoryTotal> = a.byCategory(period, previous).filter { !a.isSaving(it.categoryId) }
    val inside: Map<Long, List<CategoryTotal>> = a.bySubcategory(period, previous)
    val merchants: List<MerchantTotal> = a.merchants(period)
    val perDay = a.perDay(period)
    fun days(p: Period) = a.perDay(p)
    val pace: ImmutableList<Long> = StatsMath.cumulative(perDay, period, s.today).toImmutableList()
    val weekdays: Map<Weekday, Long> = a.byWeekday(period)
    val hours: List<Long> = a.byTimeOfDay(period, Clock.offset())
    val buckets = FiftyThirtyTwenty.evaluate(income, a.shares(period))
    val sankey: Sankey = a.sankey(period)
    val months: List<MonthTotals> = a.months(s.today, 12).dropWhile { it.spend == 0L && it.income == 0L }.takeLast(12)
    private val elapsed: List<CalendarDate> = period.dates().filter { it <= s.today && (a.earliest == null || it >= a.earliest!!) }
    val averageDay = StatsMath.mean(elapsed.map { perDay[it] ?: 0L })
    val medianDay = StatsMath.median(elapsed.map { perDay[it] ?: 0L })
    private val before = previous.dates().filter { a.earliest != null && it >= a.earliest!! }
    /** What a day cost on average, against the period before. */
    val averageDayDelta: Long? = if (before.isEmpty()) null else a.perDay(previous).let { x -> MoneyMath.deltaBps(averageDay, StatsMath.mean(before.map { x[it] ?: 0L })) }
    val merchantsBefore: Map<String, Long> = a.merchants(previous).associate { it.name to it.total }
    private val current = TimeRanges.monthOf(s.today)
    /** This month so far against the same number of days of the month before. */
    val monthDelta: Long? = TimeRanges.monthOf(current.start.plusDays(-1)).let { b -> MoneyMath.deltaBps(a.spend(Period(current.start, s.today)), a.spend(Period(b.start, minOf(b.end, b.start.plusDays(current.start.daysUntil(s.today)))))) }
    private val bucketsBefore = a.shares(previous)
    fun bucketDelta(b: Bucket): Long? = MoneyMath.deltaBps(a.shares(period)[b] ?: 0L, bucketsBefore[b] ?: 0L)
    val quietDays = elapsed.count { it !in perDay.keys }
    val essential = a.averageEssential(s.today)
    val runway = EmergencyFund.runway(s.context.liquid, essential, s.settings.runwayMonths)
    /** How long the money lasted when this budget period began. */
    val runwayDelta: Long? = EmergencyFund.runway(RunwayView.liquidAt(s.context.liquid, s.transactions, s.accounts.filter { it.type.liquid && !it.archived }.map { it.id }.toSet(), s.context.period.start, s.today), essential, s.settings.runwayMonths).let { MoneyMath.deltaBps(runway.centiMonths, it.centiMonths) }
    val outliers = a.outliers(period)
    val findings: List<Finding> = if (scope != null) emptyList() else AnomalyDetector.scan(a, s.transactions, s.context.period, s.context.cycle, s.today, s.context.recurring)
    val worth: ImmutableList<Long> = s.worthHistory().toImmutableList()
    // Budgets cover everything, so one side alone is compared with its own income.
    val planned: Long = if (scope != null) income else app.mizan.core.domain.BudgetPlanner.apart(s.context.budgets, s.categories).sumOf { it.status.available }.takeIf { it > 0 } ?: income
}

@Composable
fun InsightsScreen(s: FinanceState, padding: PaddingValues, onBack: (() -> Unit)? = null, go: (String) -> Unit) {
    val f = fmt
    val settings = koinInject<SettingsStore>()
    val work = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf(RangeKind.CYCLE) }
    var start by rememberSaveable { mutableStateOf<Long?>(null) }
    var end by rememberSaveable { mutableStateOf<Long?>(null) }
    var picking by rememberSaveable { mutableStateOf(0) }
    var scope by rememberSaveable { mutableStateOf<TxScope?>(null) }
    val mixed = remember(s.transactions) { s.transactions.any { it.scope == TxScope.BUSINESS } }
    var draft by rememberSaveable { mutableStateOf<Long?>(null) }
    var view by rememberSaveable { mutableStateOf(InsightView.OVERVIEW) }
    val base = TimeRanges.resolve(kind, s.today, s.context.cycle, s.settings.firstWeekday, s.analytics.earliest)
    val period = if (start != null && end != null) Period(CalendarDate(start!!), CalendarDate(end!!)) else base
    fun show(p: Period) { start = p.start.epochDay; end = p.end.epochDay }
    val report by produceState<Report?>(null, s, period, kind, scope) { value = withContext(Dispatchers.Default) { Report(s, period, kind, scope) } }
    fun entries(extra: String = "") = go("transactions?from=${period.start}&to=${period.end}$extra" + (scope?.let { "&scope=${it.name}" } ?: ""))

    Screen(t("Insights"), onBack, help = HelpPage.INSIGHTS, actions = { IconButton({ go("reports") }, Modifier.testTag("open_reports")) { Icon(Icons.Rounded.TableChart, t("Reports")) } }) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding())) {
            item(key = "view", contentType = "view") { Segments(InsightView.entries.toList(), view, { f.t(when (it) { InsightView.OVERVIEW -> "Overview"; InsightView.FLOW -> "Cash flow"; InsightView.HABITS -> "Habits"; InsightView.TRENDS -> "Trends" }) }, { "view_" + it.name.lowercase() }) { view = it } }
            if (view != InsightView.FLOW) item(key = "range", contentType = "range") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChips(RangeKind.entries.toList(), kind, { f.t(rangeName(it)) }) { k ->
                        if (k == RangeKind.CUSTOM) picking = 1 else { kind = k; start = null; end = null }
                    }
                    if (mixed || scope != null) ChoiceChips(listOf(null, TxScope.PERSONAL, TxScope.BUSINESS), scope, { f.t(if (it == null) "Everything" else scopeName(it)) }) { scope = it }
                    if (kind != RangeKind.ALL) Row(Modifier.swipePeriods({ show(TimeRanges.shift(kind, period, s.context.cycle, false)) }, { if (period.end < s.today) show(TimeRanges.shift(kind, period, s.context.cycle, true)) }), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ show(TimeRanges.shift(kind, period, s.context.cycle, false)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, t("Earlier")) }
                        Text("${f.date(period.start)} – ${f.date(period.end)}", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                        IconButton({ show(TimeRanges.shift(kind, period, s.context.cycle, true)) }, enabled = period.end < s.today) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, t("Later")) }
                    }
                }
            }
            val r = report ?: return@ScreenList
            if (view == InsightView.FLOW) { flowView(s, f, go); return@ScreenList }
            if (r.income == 0L && r.spend == 0L) {
                item { EmptyState(Icons.Rounded.Insights, t("Nothing in this range"), t("Choose another range, or add some entries first."), action = t("Add your first expense"), onAction = { go("add") }) }
                return@ScreenList
            }
            val overview = view == InsightView.OVERVIEW
            val habits = view == InsightView.HABITS
            val trends = view == InsightView.TRENDS
            if (overview) item(key = "kpi", contentType = "kpi") { Totals(r, f) { entries(it) } }
            if (overview) item(key = "ring", contentType = "ring") { CategoriesRing(r, f, { go("reports") }) { id -> entries("&category=${id ?: 0}") } }
            if (habits && r.pace.isNotEmpty()) item(key = "pace", contentType = "pace") { SectionCard { CardTitle(t("Spending pace"), delta = r.spendDelta); Hint(t("Your spending so far, compared with an even pace")); VSpace(8.dp); PaceChart(r.pace, period.days, r.planned) { day -> period.start.plusDays(day).let { d -> go("transactions?type=EXPENSE&from=$d&to=$d" + (scope?.let { "&scope=${it.name}" } ?: "")) } } } }
            if (view == InsightView.OVERVIEW && r.findings.any { it.severity > 0 }) item(key = "findings", contentType = "findings") {
                SectionCard {
                    CardTitle(t("Worth a look"))
                    r.findings.filter { it.severity > 0 }.take(3).forEach { x -> ListRow(f.message(x.message), onClick = x.transactionIds.lastOrNull()?.let { id -> { go("tx/$id") } }) }
                }
            }
            if (overview && r.sankey.total > 0) item(key = "sankey", contentType = "sankey") {
                SectionCard { CardTitle(t("Where the money went"), delta = r.spendDelta); VSpace(10.dp); SankeyChart(r.sankey) { x ->
                    when {
                        x.categoryId != null -> entries("&type=EXPENSE&category=${x.categoryId}")
                        x.to == Analytics.BILLS -> entries("&type=EXPENSE&bills=1")
                        x.to == Analytics.TAXES -> s.categories.firstOrNull { it.name == Analytics.TAXES }?.let { entries("&category=${it.id}") }
                        x.to == Analytics.SAVED && scope == null -> go("savings")
                        x.to == Analytics.LEFT -> entries()
                    }
                } }
            }
            if (overview && r.income > 0) item(key = "needs", contentType = "needs") { NeedsRing(r, f) { b -> if (b == null) entries() else if (b == Bucket.SAVINGS && scope == null && r.extraDebt == 0L) go("savings") else entries("&bucket=${b.name}") } }
            if (trends && s.context.debts.any { it.balance > 0 }) item(key = "debts", contentType = "link") { SectionCard(onClick = { go("debts") }) { ListRow(t("Debts"), subtitle = t("%1 a month at least", f.money(s.context.debts.sumOf { it.minimum })), trailing = { Text(f.money(s.context.debts.sumOf { it.balance }), style = MaterialTheme.typography.titleMedium) }) } }
            // One item for both: an item without a card would still leave its gap.
            if (trends) item(key = "months", contentType = "months") { Column(verticalArrangement = Arrangement.spacedBy(app.mizan.budget.ui.LocalDensityMode.current.gap)) { CategoryTrend(s, f, go); Months(r, f) { p, id -> go("transactions?from=${p.start}&to=${p.end}" + (id?.let { "&category=$it" } ?: "") + (scope?.let { "&scope=${it.name}" } ?: "")) } } }
            if (view == InsightView.OVERVIEW) s.settings.savedCharts.forEach { q ->
                item(key = "chart:$q", contentType = "chart") { KeptChart(q, s, { work.launch { settings.update { it.copy(savedCharts = it.savedCharts - q) } } }, go) }
            }
            if (view == InsightView.OVERVIEW) item(key = "draw", contentType = "link") { SectionCard(onClick = { go("copilot") }) { CardTitle(t("Another chart?"), opens = true); Hint(t("Ask Mizan for it, such as: groceries and fuel per month, or a pie of my shops. Keep it, and it stays on this page.")) } }
            if (habits) item(key = "heat", contentType = "heat") {
                val month = TimeRanges.monthOf(minOf(period.end, s.today))
                SectionCard {
                    CardTitle(t("Spending heatmap"), delta = r.monthDelta.takeIf { month.start == TimeRanges.monthOf(s.today).start && r.scope == null }); Hint(f.month(month.start) + " · " + t("No-spend days in this range: %1", f.digits("${r.quietDays}"))); VSpace(8.dp)
                    MonthGrid(month, s.settings.firstWeekday, s.today, r.days(month)) { d -> go("transactions?from=$d&to=$d" + (scope?.let { "&scope=${it.name}" } ?: "")) }
                }
            }
            if (habits) item(key = "week", contentType = "bars") { WeekAndHours(r, s, f) { entries("&type=EXPENSE$it") } }
            // These describe the whole of your money, not one side of it.
            if (trends && scope == null) item(key = "year", contentType = "link") { SectionCard(onClick = { go("year") }) { CardTitle(t("Your year in review"), opens = true); Hint(t("The year in a few figures, with a picture you can share. It shows no amounts.")) } }
            if (trends && scope == null) item(key = "savings", contentType = "link") { SectionCard(onClick = { go("savings") }) { CardTitle(t("Savings and projections"), opens = true); Hint(t("What you saved each month, and where that leads in 1 and 5 years")) } }
            if (trends && scope == null) item(key = "gauge", contentType = "gauge") { SavingsAndRunway(r, s, f) }
            if (habits && r.merchants.isNotEmpty()) item(key = "merchants", contentType = "merchants") {
                SectionCard {
                    CardTitle(t("Top merchants"), delta = r.spendDelta)
                    val max = r.merchants.first().total
                    r.merchants.take(8).forEachIndexed { i, m ->
                        RankedBar(m.name, f.money(m.total), t("%1 visits · %2 on average", f.digits("${m.visits}"), f.money(m.average)) + (r.merchantsBefore[m.name]?.let { b -> MoneyMath.deltaBps(m.total, b) }?.let { " · " + f.percent(it, signed = true) } ?: ""), m.total, max, chartColor(0, i)) { entries("&payee=" + android.net.Uri.encode(m.name)) }
                    }
                    VSpace(8.dp)
                    r.averageDayDelta?.let { d -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(t("Average day"), style = MaterialTheme.typography.labelLarge); DeltaChip(d, goodWhenUp = false) }; VSpace(4.dp) }
                    Hint(t("On a typical day you spend %1. The average is %2. A few expensive days can push the average up.", f.money(r.medianDay), f.money(r.averageDay)))
                }
            }
            if (habits && r.outliers.isNotEmpty()) item(key = "outliers", contentType = "outliers") {
                SectionCard {
                    CardTitle(t("Out of the ordinary"))
                    Hint(t("Single expenses at least three times what you usually pay in their category."))
                    r.outliers.forEach { x ->
                        val c = s.category(x.categoryId)
                        ListRow(
                            x.payee.ifBlank { c?.let { f.t(it.name) } ?: f.t("Uncategorized") }, subtitle = f.date(x.date) + " · " + t("usually %1", f.money(x.usual)), onClick = { go("tx/${x.transactionId}") },
                            leading = { app.mizan.budget.ui.CategoryDot(c?.icon, c?.color ?: 0, id = c?.id) }, trailing = { Text(f.money(x.amount), style = MaterialTheme.typography.titleSmall, color = moneyColors.expense) },
                        )
                    }
                }
            }
            if (trends && scope == null && r.worth.size > 1) item(key = "worth", contentType = "worth") {
                SectionCard { CardTitle(t("Net worth today")); BigMoney(s.context.netWorth, style = MaterialTheme.typography.headlineMedium); DeltaChip(MoneyMath.deltaBps(r.worth.last(), r.worth[r.worth.size - 2]), goodWhenUp = true, Modifier.padding(top = 4.dp)); Hint(t("Compared with the end of last month")); VSpace(8.dp); TrendChart(r.worth, f.month(s.today.withDayClamped(1).plusMonths(1 - r.worth.size)), f.month(s.today)) }
            }
        }
    }
    if (picking == 1) DateDialog(period.start, { if (draft == null) picking = 0 }) { d -> draft = d.epochDay; picking = 2 }
    if (picking == 2) DateDialog(period.end, { picking = 0; draft = null }) { d -> val a = CalendarDate(draft ?: d.epochDay); show(Period(minOf(a, d), maxOf(a, d))); kind = RangeKind.CUSTOM }
}

/** Money in and out: the past year, the months ahead, and how old the money is that is spent now. */
private fun androidx.compose.foundation.lazy.LazyListScope.flowView(s: FinanceState, f: Formatter, go: (String) -> Unit) {
    item(key = "flow", contentType = "flow") {
        val past = remember(s) { app.mizan.core.domain.OutlookPlanner.past(s.context, 12) }
        val done = past.dropLast(1).ifEmpty { past }
        SectionCard {
            CardTitle(t("Cash flow"))
            if (past.isEmpty()) { Hint(t("Nothing recorded for this period yet.")); return@SectionCard }
            val net = StatsMath.mean(done.map { it.net - s.analytics.opened(it.month) })
            Text(if (net >= 0) t("On average %1 a month is left over.", f.money(net)) else t("On average you spend %1 a month more than you receive.", f.money(-net)), style = MaterialTheme.typography.bodyMedium)
            VSpace(12.dp)
            app.mizan.budget.ui.FlowChart(flowColumns(past.takeLast(8), f)) { i -> past.takeLast(8)[i].month.let { p -> go("transactions?from=${p.start}&to=${p.end}") } }
            FlowLegend()
            VSpace(6.dp)
            past.takeLast(8).reversed().forEach { m -> ListRow(f.month(m.month.start), subtitle = t("%1 in, %2 out", f.money(m.income), f.money(m.spend)), onClick = { go("transactions?from=${m.month.start}&to=${m.month.end}") }, trailing = { Text(f.money(m.net, signed = true), style = MaterialTheme.typography.titleSmall, color = if (m.net < 0) moneyColors.expense else moneyColors.income) }) }
        }
    }
    item(key = "ahead", contentType = "ahead") {
        val o = remember(s) { app.mizan.core.domain.OutlookPlanner.plan(s.context, 90) }
        SectionCard(onClick = { go("outlook") }) {
            CardTitle(t("The next 90 days"), action = t("Outlook"), onAction = { go("outlook") })
            Text(t("Expected balance: %1", f.money(o.forecast.end)), style = MaterialTheme.typography.bodyMedium)
            VSpace(8.dp)
            TrendChart(o.forecast.points.map { it.balance }.toImmutableList(), t("Now"), f.date(s.today.plusDays(90)), height = 120.dp, mark = o.forecast.points.indexOf(o.forecast.lowest), plannedFrom = 0)
        }
    }
    item(key = "age", contentType = "age") {
        val days = remember(s) { app.mizan.core.domain.AgeOfMoney.days(s.analytics.lines, s.today) }
        if (days != null) SectionCard {
            CardTitle(t("Age of money"))
            Text(t("%1 days", f.digits("$days")), style = MaterialTheme.typography.headlineSmall)
            Hint(if (days >= 30) t("The money you spend today arrived more than a month ago. You are not waiting for payday.") else t("This is how long your money waits before you spend it. Above 30 days, you live on last month's income."))
        }
    }
}

/** One category over a year, with where it is heading. */
@Composable
private fun CategoryTrend(s: FinanceState, f: Formatter, go: (String) -> Unit) {
    var id by rememberSaveable { mutableStateOf<Long?>(null) }
    val tops = remember(s) { s.analytics.byCategory(Period(s.today.plusMonths(-6), s.today)).filter { it.categoryId != null }.take(8) }
    val months = remember(s) { (11 downTo 0).map { TimeRanges.monthOf(s.today.withDayClamped(1).plusMonths(-it)) }.filter { p -> s.analytics.earliest?.let { it <= p.end } == true } }
    val chosen = id ?: tops.firstOrNull()?.categoryId ?: return
    if (months.size < 2) return
    val values = remember(s, chosen) { months.map { s.analytics.spendIn(it, listOf(chosen)) } }
    val trend = app.mizan.core.math.TrendMath.of(values.dropLast(1))
    val color = chartColor(s.category(chosen)?.color ?: 0, 0)
    SectionCard {
        CardTitle(t("Trend of a category"))
        VSpace(6.dp)
        ChoiceChips(tops.map { it.categoryId!! }, chosen, { x -> f.t(s.category(x)?.name.orEmpty()) }) { id = it }
        VSpace(10.dp)
        val ahead = trend?.let { maxOf(0L, it.next + it.slope) }
        val columns = months.mapIndexed { i, m -> BarColumn(f.monthShort(m.start.month), listOf(BarSegment(i.toLong(), values[i], color)), f.month(m.start) + " " + f.money(values[i])) } + listOfNotNull(ahead?.let { BarColumn(f.monthShort(s.today.withDayClamped(1).plusMonths(1).month), listOf(BarSegment(-1, it, color.copy(alpha = 0.4f))), t("estimate") + " " + f.money(it)) })
        StackedBars(columns.toImmutableList(), height = 120.dp) { i, _ -> months.getOrNull(i)?.let { go("transactions?category=$chosen&from=${it.start}&to=${it.end}") } }
        if (trend != null && trend.average > 0) {
            VSpace(8.dp)
            val steep = MoneyMath.abs(trend.slopeBps ?: 0) >= 300
            Text(if (!steep) t("It stays about the same from month to month.") else if (trend.slope > 0) t("It rises by about %1 a month.", f.money(trend.slope)) else t("It falls by about %1 a month.", f.money(-trend.slope)), style = MaterialTheme.typography.bodyMedium)
            Hint(t("%1 a month on average. The pale bar is an estimate for next month.", f.money(trend.average)))
        }
    }
}

/** What happened, how the days look, and where it is going. */
private enum class InsightView { OVERVIEW, FLOW, HABITS, TRENDS }

private fun rangeName(k: RangeKind) = when (k) { RangeKind.WEEK -> "Week"; RangeKind.CYCLE -> "Budget period"; RangeKind.MONTH -> "Month"; RangeKind.QUARTER -> "Quarter"; RangeKind.YEAR -> "Year"; RangeKind.ALL -> "All time"; RangeKind.CUSTOM -> "Custom" }

@Composable
private fun Totals(r: Report, f: Formatter, open: (String) -> Unit) {
    SectionCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) { Hint(t("Income")); BigMoney(r.income, style = MaterialTheme.typography.headlineMedium, color = moneyColors.income); DeltaChip(r.incomeDelta, goodWhenUp = true, Modifier.padding(top = 4.dp)) }
            Column(Modifier.weight(1f)) { Hint(t("Spent")); BigMoney(r.spend, style = MaterialTheme.typography.headlineMedium); DeltaChip(r.spendDelta, goodWhenUp = false, Modifier.padding(top = 4.dp)) }
        }
        VSpace(8.dp)
        ListRow(t("Saved"), Modifier.testTag("insights_saved"), trailing = { Text(f.money(r.saved), style = MaterialTheme.typography.titleMedium, color = moneyColors.savings) })
        ListRow(t("Left over"), Modifier.testTag("insights_left"), onClick = { open("") }, trailing = { Text(f.money(r.left, signed = true), style = MaterialTheme.typography.titleMedium) })
        Hint(t("Compared with %1 to %2", f.date(r.previous.start), f.date(r.previous.end)))
    }
}

@Composable
private fun CategoriesRing(r: Report, f: Formatter, onAll: () -> Unit, open: (Long?) -> Unit) {
    val rows = r.categories.filter { it.total > 0 }
    if (rows.isEmpty()) return
    var opened by rememberSaveable { mutableStateOf(listOf<Long>()) }
    val colors = rows.mapIndexed { i, c -> chartColor(c.color, i) }
    val slices = remember(rows, colors) { rows.mapIndexed { i, c -> RingSlice(c.categoryId, f.t(c.name), c.total, colors[i]) }.toImmutableList() }
    SectionCard {
        CardTitle(t("Categories"), action = t("See all"), onAction = onAll)
        Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // One tap says what a slice is, the next one on it shows its entries.
            var picked by remember(slices) { mutableStateOf<Int?>(null) }
            fun tap(at: Int?) { val (now, opens) = app.mizan.budget.ui.RingPick.tap(picked, at); picked = now; if (opens) open(slices[at!!].key) }
            RingChart(slices, Modifier.testTag("category_ring"), onTap = { tap(slices.indexOf(it)) }, picked = picked, onBeside = { tap(null) }) {
                val x = picked?.let(slices::getOrNull)
                if (x == null) { Hint(t("Spent")); BigMoney(r.spend, style = MaterialTheme.typography.titleLarge) }
                else Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = t("See entries")) { open(x.key) }.testTag("ring_picked").padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(x.label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2)
                    BigMoney(x.amount, style = MaterialTheme.typography.titleLarge)
                    Hint(MoneyMath.ratioBps(x.amount, r.spend)?.let { f.percent(it) }.orEmpty())
                }
            }
            Hint(if (picked == null) t("Tap a slice to see what it is") else t("Tap it again to see its entries"), Modifier.padding(top = 8.dp))
        }
        VSpace(8.dp)
        rows.take(8).forEachIndexed { i, c ->
            val parts = r.inside[c.categoryId].orEmpty()
            val unfolded = c.categoryId in opened
            ListRow(f.t(c.name), onClick = { open(c.categoryId) }, leading = { LegendDot(colors[i]) }, trailing = {
                Column(horizontalAlignment = Alignment.End) { Text(f.money(c.total), style = MaterialTheme.typography.titleSmall); DeltaChip(MoneyMath.deltaBps(c.total, c.previous), goodWhenUp = false) }
                if (parts.isNotEmpty()) IconButton({ opened = if (unfolded) opened - c.categoryId!! else opened + c.categoryId!! }) { Icon(if (unfolded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, t("Subcategories of %1", f.t(c.name))) }
                else if (r.inside.any { it.value.isNotEmpty() }) Spacer(Modifier.width(48.dp))
            })
            if (unfolded) parts.forEach { x ->
                Box(Modifier.padding(start = 28.dp)) {
                    ListRow(if (x.categoryId == c.categoryId) t("Without a subcategory") else f.t(x.name), onClick = { open(x.categoryId) }, subtitle = MoneyMath.ratioBps(x.total, c.total)?.let { f.percent(it) }, trailing = { Column(horizontalAlignment = Alignment.End) { Text(f.money(x.total), style = MaterialTheme.typography.bodyMedium); DeltaChip(MoneyMath.deltaBps(x.total, x.previous), goodWhenUp = false) } })
                }
            }
        }
    }
}

@Composable
private fun NeedsRing(r: Report, f: Formatter, open: (Bucket?) -> Unit) {
    val names = mapOf(Bucket.NEEDS to "Needs", Bucket.WANTS to "Wants", Bucket.SAVINGS to if (r.extraDebt > 0) "Savings and debt" else "Savings")
    val colors = mapOf(Bucket.NEEDS to chartColor(0xFF4B6FA5.toInt(), 0), Bucket.WANTS to chartColor(0xFFC4683C.toInt(), 1), Bucket.SAVINGS to moneyColors.savings)
    val rest = moneyColors.left
    // What is merely not spent yet has a slice of its own. It is not saved.
    val left = maxOf(0L, r.left)
    SectionCard(Modifier.testTag("needs_card")) {
        CardTitle(t("Needs, wants, savings"))
        Hint(t("Guideline: 50% needs, 30% wants, 20% savings"))
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val slices = r.buckets.filter { it.actual > 0 }.map { b -> RingSlice(b.bucket.ordinal.toLong(), f.t(names.getValue(b.bucket)), b.actual, colors.getValue(b.bucket)) } + if (left > 0) listOf(RingSlice(LEFT, f.t(Analytics.LEFT), left, rest)) else emptyList()
            RingChart(slices.toImmutableList(), size = 170.dp, onTap = { open(Bucket.entries.getOrNull(it.key!!.toInt())) }) { Text(f.percent(r.savings ?: 0), Modifier.testTag("needs_rate"), style = MaterialTheme.typography.titleLarge); Hint(t("saved")) }
        }
        r.buckets.forEach { b ->
            ListRow(f.t(names.getValue(b.bucket)), Modifier.testTag("needs_${b.bucket.name.lowercase()}"), onClick = { open(b.bucket) }, leading = { LegendDot(colors.getValue(b.bucket)) }, subtitle = t("Target %1", f.money(b.target)), trailing = { Column(horizontalAlignment = Alignment.End) { Text(f.money(b.actual) + "  " + f.percent(MoneyMath.ratioBps(b.actual, r.income) ?: 0), style = MaterialTheme.typography.titleSmall); DeltaChip(r.bucketDelta(b.bucket), goodWhenUp = b.bucket == Bucket.SAVINGS) } })
        }
        if (left > 0) ListRow(t(Analytics.LEFT), Modifier.testTag("needs_left"), onClick = { open(null) }, leading = { LegendDot(rest) }, subtitle = t("Not spent and not saved yet"), trailing = { Text(f.money(left) + "  " + f.percent(MoneyMath.ratioBps(left, r.income) ?: 0), style = MaterialTheme.typography.titleSmall) })
    }
}
/** The slice of what is left, after the three of a plan. */
private val LEFT = Bucket.entries.size.toLong()

@Composable
private fun Months(r: Report, f: Formatter, open: (Period, Long?) -> Unit) {
    if (r.months.isEmpty()) return
    val order = r.months.flatMap { it.byCategory.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.sum() }.entries.sortedByDescending { it.value }.map { it.key }
    val known = r.categories.associateBy { it.categoryId }
    val palette = order.mapIndexed { i, id -> id to chartColor(known[id]?.color ?: 0, i) }.toMap()
    val columns = remember(r, palette) {
        r.months.map { m -> BarColumn(f.monthShort(m.month.start.month), order.mapNotNull { id -> m.byCategory[id]?.takeIf { it > 0 }?.let { BarSegment(id, it, palette.getValue(id)) } }, f.month(m.month.start) + " " + f.money(m.spend)) }.toImmutableList()
    }
    SectionCard {
        CardTitle(t("Month by month"), delta = r.monthDelta)
        VSpace(10.dp)
        StackedBars(columns) { i, id -> open(r.months[i].month, id) }
        VSpace(8.dp)
        Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            order.take(7).forEach { id -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { LegendDot(palette.getValue(id)); Hint(f.t(known[id]?.name ?: app.mizan.core.domain.Analytics.UNCATEGORIZED)) } }
        }
    }
}

@Composable
private fun WeekAndHours(r: Report, s: FinanceState, f: Formatter, open: (String) -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    val days = List(7) { Weekday.entries[(s.settings.firstWeekday.ordinal + it) % 7] }
    val week = remember(r, color) { days.map { d -> BarColumn(f.weekdayShort(d), listOf(BarSegment(null, r.weekdays[d] ?: 0, color)), f.t(f.weekdayName(d)) + " " + f.money(r.weekdays[d] ?: 0)) }.toImmutableList() }
    val hours = remember(r, color) { r.hours.mapIndexed { i, v -> BarColumn(f.digits("${i * 3}"), listOf(BarSegment(null, v, color)), f.digits("${i * 3}:00") + " " + f.money(v)) }.toImmutableList() }
    SectionCard {
        CardTitle(t("Day of the week"), delta = r.spendDelta); VSpace(8.dp); StackedBars(week, height = 110.dp) { i, _ -> open("&weekday=${days[i].name}") }
        days.maxByOrNull { r.weekdays[it] ?: 0 }?.let { top -> VSpace(4.dp); Hint(t("Most is spent on %1.", f.t(f.weekdayName(top)))) }
        VSpace(16.dp)
        CardTitle(t("Time of day"), delta = r.spendDelta); VSpace(8.dp); StackedBars(hours, height = 90.dp) { i, _ -> open("&hours=$i") }
        // 21:00 to 03:00, the hours in which small orders add up unnoticed.
        val late = r.hours[7] + r.hours[0]
        if (r.spend > 0 && late > 0) { VSpace(4.dp); Hint(t("%1 of your spending is between 21:00 and 03:00.", f.percent(MoneyMath.ratioBps(late, r.spend) ?: 0))) }
    }
}

@Composable
private fun SavingsAndRunway(r: Report, s: FinanceState, f: Formatter) {
    var math by rememberSaveable { mutableStateOf(0) }
    val good = moneyColors.income
    val bad = moneyColors.expense
    val warn = moneyColors.warning
    SectionCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Show the math")) { math = 1 }, horizontalAlignment = Alignment.CenterHorizontally) {
                val rate = r.savings ?: 0
                Gauge(rate / 5_000f, if (rate >= s.settings.savingsBps) good else if (rate > 0) warn else bad, t("Savings rate") + " " + f.percent(rate)) { Text(if (r.savings == null) "–" else f.percent(rate), style = MaterialTheme.typography.titleLarge) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text(t("Savings rate"), style = MaterialTheme.typography.labelLarge); InfoButton({ math = 1 }, t("Show the math")) }
                DeltaChip(r.savingsDelta, goodWhenUp = true)
            }
            Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Show the math")) { math = 2 }, horizontalAlignment = Alignment.CenterHorizontally) {
                val months = r.runway.centiMonths
                Gauge(months / (s.settings.runwayMonths * 100f), if (r.runway.shortfall == 0L) good else if (months >= 300) warn else bad, t("Money lasts")) { Text(t("%1 months", f.digits("${months / 100}.${months % 100 / 10}")), style = MaterialTheme.typography.titleMedium) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text(t("Money lasts"), style = MaterialTheme.typography.labelLarge); InfoButton({ math = 2 }, t("Show the math")) }
                DeltaChip(r.runwayDelta, goodWhenUp = true)
            }
        }
    }
    if (math == 1) MathDialog(t("Savings rate"), listOf(MathLine(t("Income"), f.money(r.income)), MathLine(t("Saved"), f.money(r.saved)), MathLine(t("Savings rate"), r.savings?.let { f.percent(it) } ?: "–", strong = true)), t("What you put aside, divided by income.")) { math = 0 }
    if (math == 2) MathDialog(t("Money lasts"), listOf(MathLine(t("Money available now"), f.money(r.runway.liquid)), MathLine(t("Essential spending a month"), f.money(r.essential)), MathLine(t("Money lasts"), t("%1 months", f.digits("${r.runway.centiMonths / 100}.${r.runway.centiMonths % 100 / 10}")), strong = true)), t("Only categories marked as Needs count as essential, averaged over up to three full months.")) { math = 0 }
}
