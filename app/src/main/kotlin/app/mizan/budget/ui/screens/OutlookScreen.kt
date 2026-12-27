package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.FlowChart
import app.mizan.budget.ui.FlowColumn
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LegendDot
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.Outlook
import app.mizan.core.domain.OutlookPlanner
import app.mizan.core.math.CashFlowMonth
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun flowColumns(l: List<CashFlowMonth>, f: Formatter): ImmutableList<FlowColumn> = l.map { m ->
    FlowColumn(f.monthShort(m.month.start.month), m.income, m.spend, m.planned, f.t("%1: %2 in, %3 out", f.month(m.month.start), f.money(m.income), f.money(m.spend)))
}.toImmutableList()

@Composable
fun FlowLegend() = Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { LegendDot(moneyColors.income); Hint(t("Income")) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { LegendDot(moneyColors.expense); Hint(t("Spent")) }
}

/** What the balance will look like if life goes on as it does now. */
@Composable
fun OutlookScreen(s: FinanceState, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    var days by rememberSaveable { mutableStateOf(90) }
    var income by rememberSaveable { mutableStateOf(true) }
    var daily by rememberSaveable { mutableStateOf<Long?>(null) }
    val plan by produceState<Outlook?>(null, s, days, income, daily) { value = withContext(Dispatchers.Default) { OutlookPlanner.plan(s.context, days, everyday = daily, withIncome = income) } }
    val usual = remember(s) { OutlookPlanner.usualDay(s.context) }
    Screen(t("Outlook"), onBack, help = HelpPage.OUTLOOK) { inner ->
        ScreenList(inner) {
            val o = plan ?: return@ScreenList
            item(key = "end") {
                HeroCard(alarm = o.forecast.goesNegative) {
                    HeroText(t("On %1 you should have", f.date(s.today.plusDays(days))), style = MaterialTheme.typography.titleMedium)
                    BigMoney(o.forecast.end, Modifier.testTag("outlook_end"), color = LocalContentColor.current)
                    HeroText(if (o.forecast.goesNegative) t("The money runs short: %1 on %2.", f.money(o.forecast.lowest.balance), f.date(o.forecast.lowest.date)) else t("Lowest point: %1 on %2.", f.money(o.forecast.lowest.balance), f.date(o.forecast.lowest.date)))
                }
            }
            item(key = "curve") {
                SectionCard {
                    CardTitle(t("Balance forecast"))
                    VSpace(8.dp)
                    ChoiceChips(listOf(30, 90, 180, 365), days, { f.t(when (it) { 30 -> "30 days"; 90 -> "90 days"; 180 -> "6 months"; else -> "1 year" }) }) { days = it }
                    VSpace(12.dp)
                    // The past month in front shows where the line comes from.
                    val curve = o.forecast.points.map { it.balance }.toImmutableList()
                    TrendChart(curve, t("Now"), f.date(s.today.plusDays(days)), height = 180.dp, mark = o.forecast.points.indexOf(o.forecast.lowest), plannedFrom = 0)
                }
            }
            item(key = "months") {
                SectionCard {
                    CardTitle(t("Cash flow ahead"))
                    VSpace(10.dp)
                    val past = remember(s) { OutlookPlanner.past(s.context, 4).dropLast(1) }
                    FlowChart(flowColumns(past + o.months.take(9), f))
                    FlowLegend()
                    o.months.take(12).forEachIndexed { i, m -> ListRow(if (i == 0 && m.month.start.day > 1) t("Rest of %1", f.month(m.month.start)) else f.month(m.month.start), subtitle = t("%1 in, %2 out", f.money(m.income), f.money(m.spend)), trailing = { Column(horizontalAlignment = Alignment.End) { Text(f.money(m.net, signed = true), style = MaterialTheme.typography.titleSmall, color = if (m.net < 0) moneyColors.expense else moneyColors.income); Hint(f.money(m.balance ?: 0)) } }) }
                }
            }
            item(key = "basis") {
                SectionCard {
                    CardTitle(t("What this is based on"))
                    ListRow(t("Usual spending a day"), subtitle = t("Without bills, from the last three months"), trailing = { Text(f.money(usual), style = MaterialTheme.typography.titleSmall) })
                    AmountBox(daily, { daily = it }, t("Try another amount a day"), s.settings.baseCurrency)
                    if (o.assumedIncome > 0 || !income) SwitchRow(t("Count my usual income"), income, t("No salary is planned, so your average income is assumed on every payday.")) { income = it }
                    ListRow(t("Bills and income that are planned"), subtitle = t("%1 in this time", f.digits("${o.scheduled.count { it.label != OutlookPlanner.USUAL_INCOME }}")), onClick = { go("recurring") })
                    Hint(t("This is arithmetic on your own entries, not a promise."))
                }
            }
        }
    }
}
