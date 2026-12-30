package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.Button
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.BudgetPlanner
import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.MoneyPlan
import app.mizan.core.math.PlanKind
import app.mizan.core.math.ZeroBased

/** The plan somebody chose, also when it was chosen in a version that called it a starting setup. */
val AppSettings.plan: MoneyPlan? get() = MoneyPlan.read(moneyPlan) ?: if (moneyPlan.isEmpty()) MoneyPlan.ofTemplate(template) else null

internal fun planPart(b: Bucket) = when (b) { Bucket.NEEDS -> "Needs"; Bucket.WANTS -> "Wants"; Bucket.SAVINGS -> "Savings" }

/** A round salary for the example, in the smallest unit: a million dinars, a thousand of most other currencies. */
internal fun sampleSalary(currency: String): Long { var unit = if (currency == "IQD") 1_000_000L else if (currency == "IRR") 100_000_000L else 1_000L; repeat(Currencies.of(currency).decimals) { unit *= 10 }; return unit }

/** What the plan does with an income, in one sentence with real figures. */
@Composable
internal fun planExample(p: MoneyPlan, income: Long, currency: String): String {
    val f = fmt; val x = p.split(income); fun m(b: Bucket) = f.money(x.getValue(b), currency, reveal = true)
    val all = f.money(income, currency, reveal = true)
    return when (p.kind) {
        PlanKind.PAY_FIRST -> t("From %1 you save %2 on payday and spend %3 as you like.", all, m(Bucket.SAVINGS), f.money(income - x.getValue(Bucket.SAVINGS), currency, reveal = true))
        PlanKind.ZERO -> t("You hand out all of %1, for example %2 for needs, %3 for wants and %4 for savings, until 0 is left.", all, m(Bucket.NEEDS), m(Bucket.WANTS), m(Bucket.SAVINGS))
        else -> t("From %1: %2 for needs, %3 for wants, %4 for savings.", all, m(Bucket.NEEDS), m(Bucket.WANTS), m(Bucket.SAVINGS))
    }
}

/** The four plans, each with what it does and what it would mean. Used at the first start and to change the plan later. */
@Composable
internal fun PlanChoice(chosen: MoneyPlan?, income: Long, currency: String, onPick: (MoneyPlan) -> Unit) {
    val f = fmt
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlanKind.entries.forEach { kind ->
            val on = chosen?.kind == kind
            val shown = if (on) chosen!! else MoneyPlan.of(kind)
            Surface(shape = MaterialTheme.shapes.medium, color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).selectable(on, role = Role.RadioButton) { onPick(shown) }.testTag("plan_${kind.name.lowercase()}").padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(on, null)
                        Column(Modifier.padding(start = 12.dp)) { Text(t(kind.title), style = MaterialTheme.typography.titleMedium); Text(t(kind.rule), style = MaterialTheme.typography.bodyMedium) }
                    }
                    Text(planExample(shown, income, currency), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (on && kind != PlanKind.FIFTY) {
                        VSpace(8.dp)
                        Text(t("Part for savings"), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { listOf(0L, 500L, 1_000L, 1_500L, 2_000L, 3_000L).forEach { x -> Chip(f.percent(x), shown.savings == x, modifier = Modifier.testTag("plan_save_${x / 100}")) { onPick(shown.saving(x)) } } }
                    }
                    if (on && kind == PlanKind.CUSTOM) {
                        VSpace(8.dp)
                        Text(t("Part for needs"), style = MaterialTheme.typography.labelLarge)
                        val rest = MoneyMath.BPS - shown.savings
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { listOf(3_000L, 4_000L, 5_000L, 6_000L, 7_000L).filter { it <= rest }.forEach { x -> Chip(f.percent(x), shown.needs == x) { onPick(shown.copy(needs = x, wants = rest - x)) } } }
                    }
                }
            }
        }
    }
}

/** "Your plan" on Budgets, Savings and Home: what was meant, and how this period really goes. */
@Composable
fun YourPlanCard(s: FinanceState, plan: PlanViewModel, go: (String) -> Unit) {
    val f = fmt
    var changing by rememberSaveable { mutableStateOf(false) }
    var explaining by rememberSaveable { mutableStateOf(false) }
    val p = s.settings.plan
    if (p == null) SectionCard(Modifier.testTag("plan_card")) {
        CardTitle(t("Your plan")); Hint(t("A plan says how much of your income is for needs, wants and savings. Mizan then shows how the month compares."))
        Button({ changing = true }, Modifier.padding(top = 10.dp).testTag("plan_change")) { Text(t("Choose a plan")) }
    } else SectionCard(Modifier.testTag("plan_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(t("Your plan"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(t(p.kind.title), style = MaterialTheme.typography.titleMedium) }
            IconButton({ explaining = true }, Modifier.testTag("plan_explain")) { Icon(Icons.AutoMirrored.Rounded.HelpOutline, t("Explain this plan")) }
            LinkButton({ changing = true }, Modifier.padding(start = 12.dp).testTag("plan_change")) { Text(t("Change plan")) }
        }
        val income = s.planIncome
        if (income <= 0) Hint(t("Add your salary, and the parts of this plan appear here."))
        else {
            val period = s.context.period
            val spent = remember(s) { s.analytics.byBucket(period) }
            val aside = maxOf(0L, spent[Bucket.SAVINGS] ?: 0L) + maxOf(0L, s.moved(period))
            val target = p.split(income)
            when (p.kind) {
                PlanKind.PAY_FIRST -> { Part(t("Save first"), aside, target.getValue(Bucket.SAVINGS), true); Part(t("Left to live on"), (spent[Bucket.NEEDS] ?: 0) + (spent[Bucket.WANTS] ?: 0), income - target.getValue(Bucket.SAVINGS), false) }
                else -> Bucket.entries.forEach { b -> Part(t(planPart(b)), if (b == Bucket.SAVINGS) aside else spent[b] ?: 0, target.getValue(b), b == Bucket.SAVINGS) }
            }
            if (p.kind == PlanKind.ZERO) {
                val saving = s.limitOf(s.savingsCategory?.id)?.limit ?: s.context.safe.input.goalContributions
                val free = ZeroBased.unassigned(income, BudgetPlanner.apart(s.context.budgets.filter { v -> v.budget.categoryIds.isNotEmpty() && v.budget.categoryIds != listOfNotNull(s.savingsCategory?.id) }, s.categories).map { it.budget.limit } + saving)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(if (free == 0L) t("Everything is assigned") else if (free > 0) t("Not assigned yet: %1", f.money(free)) else t("Divided more than your income: %1", f.money(-free)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); if (free != 0L) TextButton({ go("divide") }) { Text(t("Divide money")) } }
            }
        }
    }
    if (explaining && p != null) FormSheet(t(p.kind.title), { explaining = false }, t("Change plan"), true, { explaining = false; changing = true }) {
        Text(t(p.kind.rule), style = MaterialTheme.typography.titleMedium)
        Text(t(p.kind.meaning), style = MaterialTheme.typography.bodyLarge)
        Text(planExample(p, s.planIncome.takeIf { it > 0 } ?: sampleSalary(s.settings.baseCurrency), s.settings.baseCurrency), style = MaterialTheme.typography.bodyLarge)
        Hint(t("Each category is marked as a need, a want or savings. Change that by tapping the category."))
        Hint(t("Divide money and Payday use this plan. Nothing is moved without you."))
    }
    if (changing) {
        var next by remember { mutableStateOf(p ?: MoneyPlan.of(PlanKind.FIFTY)) }
        FormSheet(t("Choose a plan"), { changing = false }, t("Use this plan"), true, { plan.choosePlan(next); changing = false }) { PlanChoice(next, s.planIncome.takeIf { it > 0 } ?: sampleSalary(s.settings.baseCurrency), s.settings.baseCurrency) { next = it } }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Part(name: String, now: Long, target: Long, saving: Boolean) {
    val f = fmt
    val used = MoneyMath.ratioBps(now, target) ?: 0
    VSpace(8.dp)
    // With large letters the amounts go below the name, which would otherwise be broken letter by letter.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyLarge)
        Text(t("%1 of %2", f.money(now), f.money(target)), style = MaterialTheme.typography.bodyMedium, color = if (!saving && now > target) moneyColors.expense else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    BudgetBar(used, null, if (saving || used < 7_500) BudgetLevel.OK else if (used <= MoneyMath.BPS) BudgetLevel.WARNING else BudgetLevel.OVER, height = 8.dp)
}
