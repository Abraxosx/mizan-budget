package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DeltaChip
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroButton
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.StackedBars
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.SavingsAnalytics
import app.mizan.core.domain.SavingsBasis
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.SavingsMath
import app.mizan.core.math.TimeRanges
import app.mizan.core.parsing.AmountParser
import kotlinx.collections.immutable.toImmutableList

private const val CUSTOM = 0

@Composable
fun SavingsScreen(s: FinanceState, onBack: () -> Unit, onAdd: () -> Unit = {}, go: (String) -> Unit) {
    val f = fmt
    val marked = s.accounts.any { it.savings } || s.context.goals.isNotEmpty()
    var basis by rememberSaveable { mutableStateOf(if (marked) SavingsBasis.MOVED else SavingsBasis.KEPT) }
    var window by rememberSaveable { mutableStateOf(3) }
    var custom by rememberSaveable { mutableStateOf<Long?>(null) }
    var horizon by rememberSaveable { mutableStateOf(60) }
    var years by rememberSaveable { mutableStateOf("") }
    var extra by rememberSaveable { mutableFloatStateOf(0f) }
    var withRate by rememberSaveable { mutableStateOf(false) }
    var rate by rememberSaveable { mutableStateOf("5") }

    val total = remember(s) { SavingsAnalytics.total(s.balances, s.context.goals) }
    val months = remember(s, basis) { SavingsAnalytics.months(basis, s.today, 13, s.analytics, s.accounts, s.transactions, s.context.goals, s.goalContributions) }
    val finished = months.dropLast(1)
    // One unfinished month says nothing about the next five years, so there is no projection before a month is complete.
    val early = finished.all { it.saved == 0L && it.income == 0L }
    val average = if (early) 0 else SavingsMath.averageMonthly(finished, if (window == CUSTOM) 3 else window)
    val pace = if (window == CUSTOM) custom ?: 0 else average
    val known = window == CUSTOM || !early
    val range = if (window == CUSTOM) null else SavingsMath.range(finished, window)
    // The slider moves in steps a person would choose, scaled to what is saved now.
    val step = maxOf(1L, roundStep(maxOf(MoneyMath.abs(pace), s.analytics.averageIncome(s.today) / 10) / 10))
    val monthly = pace + step * extra.toLong()
    val yearly = if (withRate) (AmountParser.parse(rate, 2) ?: 0).coerceIn(0, SavingsMath.MAX_RATE_BPS) else 0
    fun project(n: Int, amount: Long = monthly) = runCatching { SavingsMath.project(total, amount, n, yearly) }.getOrNull()

    Screen(t("Savings"), onBack, help = HelpPage.SAVINGS) { inner ->
        ScreenList(inner) {
            item(key = "total") {
                HeroCard {
                    HeroText(t("Saved in total"), style = MaterialTheme.typography.titleMedium)
                    BigMoney(total, Modifier.testTag("savings_total"), color = androidx.compose.material3.LocalContentColor.current)
                    VSpace(12.dp)
                    HeroButton(t("Put in savings"), Icons.Rounded.Savings, Modifier.testTag("savings_add"), onAdd)
                }
            }
            item(key = "places") {
                SectionCard {
                    s.balances.filter { it.account.savings && !it.account.archived }.forEach { b -> ListRow(b.account.name, subtitle = t("Account"), trailing = { Text(f.money(b.base), style = MaterialTheme.typography.titleSmall) }) }
                    SavingsAnalytics.countedGoals(s.context.goals, s.accounts).filter { it.saved != 0L }.forEach { g -> ListRow(g.name, subtitle = t("Goal"), trailing = { Text(f.money(g.saved), style = MaterialTheme.typography.titleSmall) }) }
                    if (!marked) Hint(t("Mark an account as savings, or start a goal, and it is counted here."))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TextButton({ go("accounts") }) { Text(t("Accounts")) }; TextButton({ go("goals") }) { Text(t("Goals")) } }
                }
            }
            item(key = "history") {
                SectionCard {
                    CardTitle(t("Saved each month"))
                    VSpace(8.dp)
                    ChoiceChips(SavingsBasis.entries.toList(), basis, { f.t(if (it == SavingsBasis.MOVED) "Put into savings" else "Income not spent") }) { basis = it }
                    VSpace(10.dp)
                    val used = maxOf(1, months.size - months.indexOfFirst { it.saved != 0L || it.income != 0L }.let { if (it < 0) months.lastIndex else it })
                    val shown = months.takeLast(12)
                    val good = moneyColors.income
                    val bad = moneyColors.expense
                    // Bars show the size, colour and the list below show the direction.
                    StackedBars(shown.map { m -> BarColumn(f.monthShort(m.start.month), listOf(BarSegment(m.start.epochDay, MoneyMath.abs(m.saved), if (m.saved >= 0) good else bad)), f.t("%1: %2", f.month(m.start), f.money(m.saved, signed = true))) }.toImmutableList(), onTap = { i, _ -> TimeRanges.monthOf(shown[i].start).let { go("transactions?from=${it.start}&to=${it.end}") } })
                    VSpace(8.dp)
                    months.indices.reversed().take(minOf(12, used)).forEach { i ->
                        val m = months[i]
                        val change = SavingsMath.change(m, months.getOrNull(i - 1))
                        ListRow(
                            f.month(m.start), subtitle = listOfNotNull(m.rateBps?.let { f.t("%1 of income", f.percent(it)) }, if (i == months.lastIndex) f.t("month still running") else null).joinToString(" · ").ifEmpty { null },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (i < months.lastIndex) DeltaChip(change?.bps, goodWhenUp = true)
                                    Text(f.money(m.saved, signed = true), style = MaterialTheme.typography.titleSmall, color = if (m.saved < 0) bad else MaterialTheme.colorScheme.onSurface)
                                }
                            },
                        )
                    }
                }
            }
            item(key = "projection") {
                SectionCard {
                    CardTitle(t("Where this leads"))
                    VSpace(8.dp)
                    ChoiceChips(listOf(3, 6, 12, CUSTOM), window, { if (it == CUSTOM) f.t("Own amount") else f.t("Last %1 months", f.digits("$it")) }) { window = it; extra = 0f }
                    VSpace(8.dp)
                    if (window == CUSTOM) AmountBox(custom, { custom = it }, t("Saved per month"), s.settings.baseCurrency)
                    else Hint(if (early) t("Your projection appears after your first complete month. Until then, choose Own amount to try a figure.") else t("Average per month: %1", f.money(pace, signed = true)))
                    if (!known) return@SectionCard
                    VSpace(10.dp)
                    val one = project(12)
                    val five = project(60)
                    if (one != null && five != null) {
                        Text(t("At this pace you save %1 in 1 year and %2 in 5 years.", f.money(one.saved), f.money(five.saved)), Modifier.testTag("projection"), style = MaterialTheme.typography.titleMedium)
                        Hint(t("Together with what you have: %1 and %2.", f.money(one.total), f.money(five.total)))
                        // An average hides how different the months were, so the careful and the best case are shown too.
                        range?.let { (low, high) -> project(12, low)?.let { a -> project(12, high)?.let { b -> if (a.saved != b.saved) Hint(t("Your months were between %1 and %2. That makes %3 to %4 in 1 year.", f.money(low, signed = true), f.money(high, signed = true), f.money(a.saved), f.money(b.saved))) } } }
                        if (window != CUSTOM && finished.count { it.saved != 0L || it.income != 0L } < 3) Text(t("Based on fewer than three months, so take it as a first guess."), style = MaterialTheme.typography.bodySmall, color = moneyColors.warning)
                    } else Hint(t("These numbers are too large to calculate."))
                    VSpace(12.dp)
                    val what = t("What if you saved %1 a month?", f.money(monthly))
                    Text(what, style = MaterialTheme.typography.bodyLarge)
                    Slider(extra, { extra = it }, Modifier.fillMaxWidth().testTag("savings_slider").semantics { contentDescription = what }, valueRange = -10f..20f, steps = 29)
                    if (extra != 0f && one != null && five != null) {
                        val (a, b) = project(12, pace) to project(60, pace)
                        if (a != null && b != null) Text(t("Difference: %1 in 1 year, %2 in 5 years", f.money(one.saved - a.saved, signed = true), f.money(five.saved - b.saved, signed = true)), style = MaterialTheme.typography.bodyMedium, color = if (extra > 0) moneyColors.income else moneyColors.expense)
                        TextButton({ extra = 0f }) { Text(t("Reset")) }
                    }
                }
            }
            if (known) item(key = "horizon") {
                SectionCard {
                    CardTitle(t("Look further"))
                    VSpace(8.dp)
                    ChoiceChips(listOf(6, 12, 36, 60, CUSTOM), horizon, { f.t(when (it) { 6 -> "6 months"; 12 -> "1 year"; 36 -> "3 years"; 60 -> "5 years"; else -> "Other" }) }) { horizon = it }
                    VSpace(8.dp)
                    if (horizon == CUSTOM) TextBox(years, { years = it }, t("Years, up to 50"), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
                    val n = if (horizon == CUSTOM) (((AmountParser.parse(years, 2) ?: 0) * 12 + 50) / 100).toInt().coerceIn(0, SavingsMath.MAX_MONTHS) else horizon
                    val p = if (n > 0) project(n) else null
                    if (p != null) {
                        BigMoney(p.total)
                        Hint(t("On %1", f.date(s.today.plusMonths(n))))
                        VSpace(8.dp)
                        TrendChart(p.balances.toImmutableList(), t("Now"), f.month(s.today.plusMonths(n)))
                        ListRow(t("What you have"), trailing = { Text(f.money(p.start)) })
                        ListRow(t("What you add"), trailing = { Text(f.money(p.paidIn, signed = true)) })
                        if (yearly > 0) ListRow(t("Estimated return"), trailing = { Text(f.money(p.growth, signed = true)) })
                    }
                    SwitchRow(t("Add a yearly return or profit rate"), withRate, t("Off means simple cash: 0%")) { withRate = it }
                    if (withRate) TextBox(rate, { rate = it }, t("Rate per year, %"), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
                    Hint(t("This is simple arithmetic on your own numbers, not a promise. Real returns change and can be negative."))
                }
            }
        }
    }
}

/** 1, 2 or 5 times a power of ten. */
private fun roundStep(v: Long): Long {
    var unit = 1L
    while (unit * 10 <= v) unit *= 10
    return when { v >= unit * 5 -> unit * 5; v >= unit * 2 -> unit * 2; else -> unit }
}
