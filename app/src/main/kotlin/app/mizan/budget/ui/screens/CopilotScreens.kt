package app.mizan.budget.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.ai.LocalLlm
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.FlowChart
import app.mizan.budget.ui.FlowColumn
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.RankedBar
import app.mizan.budget.ui.RingChart
import app.mizan.budget.ui.RingSlice
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.StackedBars
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.FxRepository
import app.mizan.core.domain.ActionProposal
import app.mizan.core.domain.AnswerChart
import app.mizan.core.domain.BudgetPlanner
import app.mizan.core.domain.ChartPoint
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.CopilotAnswer
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Msg
import app.mizan.core.math.Currencies
import app.mizan.core.math.EmergencyFund
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.PayYourselfFirst
import app.mizan.core.math.ZeroBased
import app.mizan.core.parsing.MoneyFinder
import java.util.Locale
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Immutable
data class ChatTurn(val id: Int, val question: String, val answer: CopilotAnswer? = null, val reworded: String? = null)

class CopilotViewModel(private val copilot: Copilot, private val store: FinanceStore, private val llm: LocalLlm, private val settings: app.mizan.budget.data.SettingsStore, private val fx: FxRepository) : MizanViewModel() {
    private val state = MutableStateFlow<List<ChatTurn>>(emptyList())
    val turns: StateFlow<List<ChatTurn>> = state.asStateFlow()

    /** The last question in full, so that "and last month?" knows what it is about. */
    private var before: String? = null

    fun ask(question: String, f: Formatter) {
        if (question.isBlank()) return
        val id = state.value.size
        state.update { it + ChatTurn(id, question.trim()) }
        work {
            val s = store.current()
            val amount = MoneyFinder.find(question, s.settings.baseCurrency).filter { it.amount > 0 }.mapNotNull { m ->
                // "$900" in a dinar budget is a dollar price, not nine hundred dinars.
                val currency = m.currency ?: s.settings.baseCurrency
                if (currency == s.settings.baseCurrency) m.amount else fx.rate(currency, s.settings.baseCurrency)?.let { Fx.convert(m.amount, Currencies.of(currency), s.base, it) }
            }.maxOrNull()
            val full = copilot.resolve(question, before, s.context)
            before = full
            val answer = copilot.answer(full, s.context, amount)
            fun set(change: (ChatTurn) -> ChatTurn) = state.update { l -> l.map { if (it.id == id) change(it) else it } }
            set { it.copy(answer = answer) }
            if (!settings.now().llmEnabled) return@work
            // The computed answer is already on screen; the model may replace its wording, never its figures.
            val facts = (answer.messages.map(f::plainMessage) + answer.breakdown.map { "${f.t(it.label)}: ${f.money(it.amount, reveal = true)}" } + answer.articles.take(1).map { it.title + ". " + it.body }).joinToString("\n")
            val language = Locale.forLanguageTag(f.strings.language).getDisplayLanguage(Locale.ENGLISH)
            if (!s.settings.hideBalances) llm.reword(question, facts, language)?.let { text -> set { it.copy(reworded = text) } }
        }
    }
}

@Composable
fun CopilotScreen(s: FinanceState, vm: CopilotViewModel, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val turns by vm.turns.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(turns.size, turns.lastOrNull()?.answer, turns.lastOrNull()?.reworded) { if (turns.isNotEmpty()) list.animateScrollToItem(turns.size) }
    fun send(q: String) { vm.ask(q, f); text = "" }
    Screen(t("Ask Mizan"), onBack) { inner ->
        Column(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).imePadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            LazyColumn(Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth(), list, PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Hint(t("Answers are worked out on this phone from your own entries. They are estimates and general guidelines, not financial advice.")) }
                items(turns.size, key = { turns[it].id }) { i -> Turn(turns[i], f, plan, go, if (i == turns.lastIndex) ::send else null) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("How much can I spend today?", "Show my cash flow", "Report of all categories", "Forecast 90 days", "Show my spending month by month", "Check my finances", "What if I save 100,000 a month?", "Create a 50/30/20 budget", "Compare with last month", "How is my portfolio?", "How do I import a CSV file?").forEach { q -> f.t(q).let { x -> Chip(x) { send(x) } } }
            }
            Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(text, { text = it }, Modifier.weight(1f).testTag("copilot_input"), placeholder = { Text(t("Ask about your money or the app")) }, shape = MaterialTheme.shapes.extraLarge, maxLines = 3, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(text) }))
                IconButton({ send(text) }, enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, t("Send")) }
            }
        }
    }
}

@Composable
private fun Turn(turn: ChatTurn, f: Formatter, plan: PlanViewModel, go: (String) -> Unit, onAsk: ((String) -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) { Text(turn.question, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        val a = turn.answer
        if (a == null) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else AnswerCard(a, turn.reworded, f, plan, go)
        if (a != null && onAsk != null && a.next.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { a.next.forEach { q -> f.t(q).let { x -> Chip(x) { onAsk(x) } } } }
    }
}

@Composable
fun AnswerCard(a: CopilotAnswer, reworded: String?, f: Formatter, plan: PlanViewModel, go: (String) -> Unit) {
    var done by rememberSaveable { mutableStateOf(setOf<Int>()) }
    SectionCard {
        if (reworded != null) Text(reworded, style = MaterialTheme.typography.bodyLarge)
        else a.messages.forEachIndexed { i, m -> Text(f.message(m), Modifier.padding(top = if (i == 0) 0.dp else 6.dp), style = if (i == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium) }
        a.articles.forEachIndexed { i, x -> if (i > 0) VSpace(14.dp); Text(x.title, style = MaterialTheme.typography.titleMedium); VSpace(4.dp); Text(x.body, style = MaterialTheme.typography.bodyMedium) }
        if (a.series.size > 1) { VSpace(10.dp); TrendChart(a.series.toImmutableList(), t("Now"), "", height = 110.dp) }
        a.chart?.let { VSpace(12.dp); AnswerPicture(it, f) }
        if (a.breakdown.isNotEmpty()) {
            VSpace(8.dp)
            val max = a.breakdown.maxOf { MoneyMath.abs(it.amount) }
            a.breakdown.forEachIndexed { i, b -> RankedBar(f.t(b.label), f.money(b.amount), null, MoneyMath.abs(b.amount), max, chartColor(b.color, i)) {} }
        }
        a.proposals.forEachIndexed { i, p ->
            VSpace(8.dp)
            Button({ done = done + i; plan.accept(p, go) }, Modifier.fillMaxWidth(), enabled = i !in done || p is ActionProposal.Open || p is ActionProposal.LogEntry) { Text(f.message(p.label)) }
        }
    }
}

/** The picture that belongs to an answer. The figures come from the same calculation as the words. */
@Composable
private fun AnswerPicture(c: AnswerChart, f: Formatter) {
    fun name(p: ChartPoint) = p.month?.let { f.monthShort(it.month) } ?: f.t(p.label)
    fun spoken(p: ChartPoint) = (p.month?.let(f::month) ?: f.t(p.label)) + " " + f.money(p.value)
    when (c.kind) {
        AnswerChart.Kind.LINE -> TrendChart(c.points.map { it.value }.toImmutableList(), c.points.first().month?.let(f::month).orEmpty(), c.points.last().month?.let(f::month).orEmpty(), height = 140.dp, plannedFrom = c.points.indexOfFirst { it.planned }.takeIf { it > 0 }?.let { it - 1 })
        AnswerChart.Kind.BARS -> {
            val color = MaterialTheme.colorScheme.primary
            val columns = c.points.mapIndexed { i, p -> BarColumn(name(p), listOf(BarSegment(i.toLong(), p.value, if (p.planned) color.copy(alpha = 0.4f) else color)), spoken(p)) }.toImmutableList()
            var picked by rememberSaveable { mutableStateOf(c.points.indexOfLast { !it.planned }) }
            StackedBars(columns, height = 130.dp) { i, _ -> picked = i }
            c.points.getOrNull(picked)?.let { p -> VSpace(6.dp); Text(spoken(p) + if (p.planned) " · " + f.t("estimate") else "", style = MaterialTheme.typography.labelLarge) }
        }
        AnswerChart.Kind.FLOW -> {
            var picked by rememberSaveable { mutableStateOf(c.points.indexOfLast { !it.planned }) }
            FlowChart(c.points.map { p -> FlowColumn(name(p), p.value, p.other, p.planned, f.t("%1: %2 in, %3 out", p.month?.let(f::month).orEmpty(), f.money(p.value), f.money(p.other))) }.toImmutableList(), height = 130.dp) { picked = it }
            FlowLegend()
            c.points.getOrNull(picked)?.let { p -> VSpace(6.dp); Text(f.t("%1: %2 in, %3 out", p.month?.let(f::month).orEmpty(), f.money(p.value), f.money(p.other)) + if (p.planned) " · " + f.t("estimate") else "", style = MaterialTheme.typography.labelLarge) }
        }
        AnswerChart.Kind.RING -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val slices = c.points.mapIndexed { i, p -> RingSlice(i.toLong(), f.t(p.label), p.value, chartColor(p.color, i)) }.toImmutableList()
            var picked by rememberSaveable { mutableStateOf(-1) }
            RingChart(slices, size = 170.dp, onTap = { picked = it.key!!.toInt() }) { val p = c.points.getOrNull(picked); Text(p?.let { f.t(it.label) } ?: f.t("Total"), style = MaterialTheme.typography.labelMedium); BigMoney(p?.value ?: c.points.sumOf { it.value }, style = MaterialTheme.typography.titleSmall) }
        }
    }
}

@Composable
fun WhatIfScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    var price by rememberSaveable { mutableStateOf<Long?>(null) }
    var days by rememberSaveable { mutableStateOf(30) }
    var name by rememberSaveable { mutableStateOf("") }
    val cost = price ?: 0L
    val plain = remember(s, days) { s.context.forecast(days) }
    val bought = remember(s, days, cost) { s.context.forecast(days, cost) }
    val after = s.context.safe.total - cost
    val threshold = s.settings.coolingThreshold
    Screen(t("Can I buy it?"), onBack) { inner ->
        ScreenList(inner) {
            item { SectionCard { AmountBox(price, { price = it }, t("Price"), s.settings.baseCurrency); VSpace(10.dp); ChoiceChips(listOf(30, 60, 90), days, { f.t("%1 days", f.digits("$it")) }) { days = it } } }
            item {
                SectionCard {
                    Text(if (cost == 0L) t("Safe to spend now") else if (after >= 0) t("It fits. Left to spend:") else t("Over Safe to spend by"), style = MaterialTheme.typography.titleMedium)
                    BigMoney(if (after < 0) -after else after, color = if (after < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
                    if (after >= 0 && s.context.safe.daysRemaining > 0) Hint(t("%1 a day until %2", f.money(after / s.context.safe.daysRemaining), f.date(s.context.period.end)))
                }
            }
            item {
                SectionCard {
                    CardTitle(t("Balance forecast"))
                    TrendChart(bought.points.map { it.balance }.toImmutableList(), t("Today"), f.date(s.today.plusDays(days)), Modifier.padding(vertical = 10.dp))
                    ListRow(t("Lowest balance"), subtitle = f.date(bought.lowest.date), trailing = { Text(f.money(bought.lowest.balance), color = if (bought.goesNegative) moneyColors.expense else MaterialTheme.colorScheme.onSurface) })
                    ListRow(t("Balance after %1 days", f.digits("$days")), trailing = { Text(f.money(bought.end)) })
                    if (cost > 0) ListRow(t("Without the purchase"), trailing = { Text(f.money(plain.end)) })
                    Hint(t("Counts your bills and income on their dates and your usual daily spending."))
                }
            }
            if (cost > 0) item {
                SectionCard {
                    CardTitle(t("Not sure yet?"))
                    Hint(if (threshold in 1..cost) t("This is above your impulse limit. Wait %1 hours before you decide.", f.digits("${s.settings.coolingHours}")) else t("Put it on the cooling-off list and decide later."))
                    VSpace(8.dp)
                    app.mizan.budget.ui.TextBox(name, { name = it }, t("What is it?"))
                    VSpace(8.dp)
                    Button({ plan.queuePurchase(name.trim(), cost, onBack) }, enabled = name.isNotBlank()) { Text(t("Wait and remind me later")) }
                }
            }
        }
    }
}

@Composable
fun BlueprintsScreen(s: FinanceState, app: AppViewModel, copilot: Copilot, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val c = s.context
    val income = maxOf(s.analytics.averageIncome(s.today), c.safe.input.income)
    Screen(t("Blueprints"), onBack) { inner ->
        ScreenList(inner) {
            item { Hint(t("Proven ways to budget, filled in with your own numbers. Nothing changes until you tap a button.")) }
            item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { CardTitle("50/30/20"); AnswerCard(remember(s) { copilot.budgetPlan(c) }, null, f, plan, go) } }
            item {
                val limits = BudgetPlanner.apart(c.budgets.filter { it.budget.categoryIds.isNotEmpty() }, s.categories).map { it.budget.limit }
                val assigned = limits + listOf(c.safe.input.goalContributions, c.safe.input.sinkingFunds)
                val free = ZeroBased.unassigned(c.safe.input.income, assigned)
                SectionCard {
                    CardTitle(t("Zero-based budget")); Hint(t("Plan where all of your income goes, until nothing is left unassigned.")); VSpace(8.dp)
                    Text(t("Unassigned"), style = MaterialTheme.typography.labelLarge); BigMoney(free, style = MaterialTheme.typography.headlineMedium, color = if (free == 0L) moneyColors.income else if (free < 0) moneyColors.expense else moneyColors.warning)
                    ListRow(t("Income this period"), trailing = { Text(f.money(c.safe.input.income)) }); ListRow(t("Budgets"), trailing = { Text(f.money(limits.sum())) }); ListRow(t("Goals and sinking funds"), trailing = { Text(f.money(c.safe.input.goalContributions + c.safe.input.sinkingFunds)) })
                    Button({ go("budgets") }) { Text(t("Assign to budgets")) }
                }
            }
            item {
                val (reserve, rest) = PayYourselfFirst.spendable(income, s.settings.savingsBps)
                SectionCard {
                    CardTitle(t("Pay yourself first")); Hint(t("Savings are set aside before anything else.")); VSpace(8.dp)
                    ChoiceChips(listOf(500L, 1_000L, 1_500L, 2_000L, 2_500L, 3_000L), s.settings.savingsBps, { f.percent(it) }) { v -> app.update { it.copy(savingsBps = v) } }
                    ListRow(t("Average monthly income"), trailing = { Text(f.money(income)) }); ListRow(t("Set aside first"), trailing = { Text(f.money(reserve)) }); ListRow(t("Left to live on"), trailing = { Text(f.money(rest)) })
                    if (reserve > 0) Button({ plan.accept(ActionProposal.CreateGoal(Msg("Pay yourself first"), Goal(name = f.t("Savings"), kind = GoalKind.SAVINGS, target = reserve * 12, monthly = reserve)), go) }) { Text(t("Set aside %1 a month", f.money(reserve))) }
                }
            }
            item {
                val essential = s.analytics.averageEssential(s.today)
                val r = EmergencyFund.runway(c.liquid, essential, s.settings.runwayMonths)
                SectionCard {
                    CardTitle(t("Emergency fund")); Hint(t("Based only on spending you marked as Needs.")); VSpace(8.dp)
                    ChoiceChips(listOf(3, 4, 6, 9, 12), s.settings.runwayMonths, { f.t("%1 months", f.digits("$it")) }) { v -> app.update { it.copy(runwayMonths = v) } }
                    ListRow(t("Essential spending a month"), trailing = { Text(f.money(essential)) }); ListRow(t("Target"), trailing = { Text(f.money(r.target)) }); ListRow(t("Still missing"), trailing = { Text(f.money(r.shortfall)) })
                    if (r.shortfall > 0 && c.goals.none { it.kind == GoalKind.EMERGENCY }) Button({ plan.accept(ActionProposal.CreateGoal(Msg("Emergency fund"), Goal(name = f.t("Emergency fund"), kind = GoalKind.EMERGENCY, target = r.target, monthly = MoneyMath.mulDiv(r.shortfall, 1, 12))), go) }) { Text(t("Start this fund")) }
                }
            }
            item { SectionCard(onClick = { go("debts") }) { CardTitle(t("Snowball or avalanche")); Hint(t("Compare payoff dates and interest on your real debts.")) } }
            item { SectionCard(onClick = { go("goals") }) { CardTitle(t("Sinking funds")); Hint(t("Spread yearly bills over the months before they are due.")) } }
            item { SectionCard(onClick = { go("planned") }) { CardTitle(t("Cooling-off rule")); Hint(t("Wait one to three days before you buy something you want but do not need.")) } }
            item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { CardTitle(t("Subscriptions and unusual spending")); AnswerCard(remember(s) { copilot.answer("subscription", c).let { a -> a.copy(messages = a.messages + copilot.answer("duplicate", c).messages) } }, null, f, plan, go) } }
        }
    }
}
