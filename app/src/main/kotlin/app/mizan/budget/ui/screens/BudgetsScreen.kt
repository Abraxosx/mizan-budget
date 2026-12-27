package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HSpace
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.swipePeriods
import app.mizan.budget.ui.t
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Budget
import app.mizan.core.domain.BudgetPlanner
import app.mizan.core.domain.CategoryKind
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.RolloverMode
import app.mizan.core.math.ZeroBased

@Composable
fun BudgetsScreen(s: FinanceState, plan: PlanViewModel, vm: BucketsViewModel, padding: PaddingValues, go: (String) -> Unit) {
    var editing by remember { mutableStateOf<Budget?>(null) }
    val f = fmt
    var at by rememberSaveable { mutableStateOf<Long?>(null) }
    // A period is kept by one of its days, so it survives a change of the payday.
    val period = at?.let { s.context.cycle.periodContaining(CalendarDate(it)) }?.takeIf { it.end < s.today } ?: s.context.period
    val running = period == s.context.period
    val views = remember(s, period) { s.budgetsIn(period) }
    var divided by rememberSaveable { mutableStateOf(false) }
    val fresh = Budget(name = "", categoryIds = emptyList(), limit = 0, startDate = s.context.period.start)
    Screen(
        t("Budgets"), null,
        actions = {
            IconButton({ go("blueprints") }) { Icon(Icons.Rounded.AutoAwesome, t("Blueprints")) }
            if (!divided) IconButton({ editing = fresh }, Modifier.testTag("add_budget")) { Icon(Icons.Rounded.Add, t("Add budget")) }
        },
    ) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding()), bottom = 96.dp) {
            item(key = "mode", contentType = "mode") {
                Segments(listOf(false, true), divided, { if (it) t("Buckets") else t("Limits") }, { if (it) "mode_buckets" else "mode_limits" }) { divided = it }
            }
            item(key = "shortcuts", contentType = "shortcuts") { Shortcuts(planShortcuts, all = false, go) }
            if (divided) { bucketItems(s, vm, f, go); return@ScreenList }
            if (views.isEmpty()) {
                item {
                    EmptyState(Icons.Rounded.PieChart, t("No budgets yet"), t("Set a limit for a category, or let a blueprint work one out from your history."), action = t("Add budget"), onAction = { editing = fresh })
                }
                item(key = "ideas") { BudgetIdeasCard(s, plan, f) }
                item { SectionCard(onClick = { go("blueprints") }) { CardTitle(t("Blueprints")); Hint(t("50/30/20, zero-based, pay yourself first and more")) } }
                return@ScreenList
            }
            item(key = "period", contentType = "period") {
                val first = s.analytics.earliest ?: s.today
                val earlier: () -> Unit = { if (period.start > first) at = s.context.cycle.previous(period).start.epochDay }
                val later: () -> Unit = { if (!running) at = s.context.cycle.next(period).takeIf { it.end < s.today }?.start?.epochDay }
                Row(Modifier.fillMaxWidth().swipePeriods(earlier, later).testTag("budget_period"), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(earlier, enabled = period.start > first) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, t("Earlier")) }
                    TextButton({ at = null }, Modifier.weight(1f)) { Text("${f.date(period.start)} – ${f.date(period.end)}") }
                    IconButton(later, enabled = !running) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, t("Later")) }
                }
            }
            item(key = "total", contentType = "total") {
                // An overall budget and one for a category describe the same money, so it is counted once.
                val apart = BudgetPlanner.apart(views, s.categories)
                val limit = apart.sumOf { it.status.available }
                val spent = apart.sumOf { it.status.spent }
                HeroCard(alarm = limit < spent) {
                    HeroText(if (running) t("Left in all budgets") else t("Was left in all budgets"), style = MaterialTheme.typography.titleMedium)
                    BigMoney(limit - spent, color = LocalContentColor.current)
                    VSpace(10.dp)
                    MoneyMath.ratioBps(spent, limit)?.let { BudgetBar(it, null, if (spent > limit) BudgetLevel.OVER else if (it >= 7_500) BudgetLevel.WARNING else BudgetLevel.OK, height = 10.dp) }
                    VSpace(6.dp)
                    HeroText(t("%1 spent of %2", f.money(spent), f.money(limit)))
                    val free = ZeroBased.unassigned(s.context.safe.input.income, BudgetPlanner.apart(views.filter { it.budget.categoryIds.isNotEmpty() }, s.categories).map { it.budget.limit } + s.context.safe.input.goalContributions + s.context.safe.input.sinkingFunds)
                    if (running && s.context.safe.input.income > 0) { VSpace(4.dp); HeroText(if (free >= 0) t("Income not assigned yet: %1", f.money(free)) else t("Assigned above your income: %1", f.money(-free))) }
                }
            }
            views.forEach { v ->
                item(key = v.budget.id, contentType = "budget") {
                    val st = v.status
                    val icon = s.category(v.budget.categoryIds.firstOrNull())
                    SectionCard(Modifier.animateItem(), onClick = { editing = v.budget }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CategoryDot(icon?.icon, icon?.color ?: 0)
                            HSpace(12.dp)
                            Text(f.t(v.budget.name), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (st.remaining >= 0) t("%1 left", f.money(st.remaining)) else t("%1 over", f.money(-st.remaining)), style = MaterialTheme.typography.titleSmall,
                                color = when (st.level) { BudgetLevel.OVER -> moneyColors.expense; BudgetLevel.WARNING -> moneyColors.warning; BudgetLevel.OK -> MaterialTheme.colorScheme.onSurface },
                            )
                        }
                        VSpace(10.dp)
                        BudgetBar(st.usedBps, if (running) st.paceBps else null, st.level, height = 16.dp)
                        VSpace(4.dp)
                        Hint(t("%1 of %2", f.money(st.spent), f.money(st.available)) + if (st.carriedIn != 0L) " · " + t("%1 carried over", f.money(st.carriedIn, signed = true)) else "")
                        if (running && st.level != BudgetLevel.OVER && st.projectedSpend > st.available && st.paceBps > 1_500) Text(t("At this pace you will spend %1", f.money(st.projectedSpend)), style = MaterialTheme.typography.bodySmall, color = moneyColors.warning)
                        TextButton({
                            val p = period
                            val ids = v.budget.categoryIds
                            go("transactions?from=${p.start}&to=${p.end}" + when (ids.size) { 0 -> "&type=EXPENSE"; 1 -> "&category=${ids[0]}"; else -> "&categories=" + ids.joinToString(",") })
                        }) { Text(t("See entries")) }
                    }
                }
            }
            item(key = "cost") { SectionCard(onClick = { go("monthcost") }) { CardTitle(t("What a month costs")); Hint(t("All of it in one figure, and how far next month is already paid for")) } }
            item { SectionCard(onClick = { go("blueprints") }) { CardTitle(t("Blueprints")); Hint(t("50/30/20, zero-based, pay yourself first and more")) } }
        }
    }
    editing?.let { b -> BudgetForm(b, s, plan) { editing = null } }
}

@Composable
private fun BudgetForm(b: Budget, s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable { mutableStateOf(b.name) }
    var limit by rememberSaveable { mutableStateOf<Long?>(b.limit) }
    var ids by rememberSaveable { mutableStateOf(b.categoryIds) }
    var rollover by rememberSaveable { mutableStateOf(b.rollover) }
    val top = s.activeCategories.filter { it.kind == CategoryKind.EXPENSE && it.parentId == null }
    val auto = ids.singleOrNull()?.let { s.category(it)?.name }?.let(f::t).orEmpty()
    FormSheet(
        if (b.id == 0L) t("Add budget") else t("Edit budget"), onDismiss, t("Save"), (limit ?: 0) > 0 && (name.isNotBlank() || auto.isNotEmpty() || ids.isEmpty()),
        onSave = { plan.saveBudget(b.copy(name = name.ifBlank { auto.ifEmpty { f.t("All spending") } }, limit = limit ?: 0, categoryIds = ids, rollover = rollover), onDismiss) },
        onDelete = if (b.id == 0L) null else ({ plan.trash(TrashKind.BUDGET, b.id, f.t(b.name)); onDismiss() }),
    ) {
        AmountBox(limit, { limit = it }, t("Limit per period"), s.settings.baseCurrency)
        Text(t("Categories"), style = MaterialTheme.typography.titleSmall)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(t("All spending"), ids.isEmpty()) { ids = emptyList() }
            top.forEach { c -> Chip(f.t(c.name), c.id in ids) { ids = if (c.id in ids) ids - c.id else ids - s.categories.filter { it.parentId == c.id }.map { it.id }.toSet() + c.id } }
        }
        // A limit for fuel alone is as useful as one for the whole vehicle.
        val inside = s.activeCategories.filter { it.parentId != null && (it.parentId in ids || s.categories.any { x -> x.parentId == it.parentId && x.id in ids }) }
        if (inside.isNotEmpty()) {
            Hint(t("Or only for a part of it"))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // The part takes the place of the whole, so nothing is counted twice.
                inside.forEach { c -> Chip(f.t(c.name), c.id in ids) { ids = if (c.id in ids) ids - c.id else ids - setOf(c.parentId!!) + c.id } }
            }
        }
        val average = remember(ids) { s.analytics.categoryAverages(s.today).filterKeys { ids.isEmpty() || it in ids }.values.sumOf { it.second } }
        if (average > 0) Hint(t("You usually spend %1 a month here.", f.money(average)))
        TextBox(name, { name = it }, t("Name (optional)"))
        Text(t("At the end of the period"), style = MaterialTheme.typography.titleSmall)
        ChoiceChips(RolloverMode.entries.toList(), rollover, { f.t(when (it) { RolloverMode.NONE -> "Start fresh"; RolloverMode.UNUSED_ONLY -> "Carry unused money"; RolloverMode.FULL -> "Carry unused and overspent" }) }) { rollover = it }
    }
}

@Composable
fun GoalsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    var editing by remember { mutableStateOf<app.mizan.core.domain.Goal?>(null) }
    var adding by remember { mutableStateOf<app.mizan.core.domain.Goal?>(null) }
    val fresh = app.mizan.core.domain.Goal(name = "", kind = app.mizan.core.domain.GoalKind.SAVINGS, target = 0)
    Screen(t("Goals"), onBack, actions = { IconButton({ editing = fresh }) { Icon(Icons.Rounded.Add, t("Add goal")) } }) { inner ->
        ScreenList(inner) {
            if (s.context.goals.isEmpty()) item { EmptyState(Icons.Rounded.PieChart, t("No goals yet"), t("Save for something you want, or spread a yearly bill over the months before it."), action = t("Add goal"), onAction = { editing = fresh }) }
            s.context.goals.forEach { g ->
                item(key = g.id) {
                    val monthly = app.mizan.core.domain.SafeToSpendPlanner.monthlyFor(g, s.today)
                    val eta = app.mizan.core.math.Goals.eta(g.target, g.saved, monthly, s.today)
                    SectionCard(onClick = { editing = g }) {
                        Row { Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(f.percent(MoneyMath.ratioBps(g.saved, g.target) ?: 0), style = MaterialTheme.typography.titleSmall) }
                        Hint(t(kindName(g.kind)))
                        VSpace(8.dp)
                        BudgetBar(MoneyMath.ratioBps(g.saved, g.target) ?: 0, null, BudgetLevel.OK)
                        VSpace(4.dp)
                        Text(t("%1 of %2", f.money(g.saved), f.money(g.target)), style = MaterialTheme.typography.bodyMedium)
                        milestone(MoneyMath.ratioBps(g.saved, g.target) ?: 0)?.let { Text(t(it), style = MaterialTheme.typography.labelLarge, color = moneyColors.income) }
                        if (g.saved < g.target) Hint(if (monthly > 0 && eta != null) t("%1 a month gets you there in %2", f.money(monthly), f.month(eta)) else t("Set a monthly amount or a due date to see when you get there."))
                        TextButton({ adding = g }) { Text(t("Add money")) }
                    }
                }
            }
            item { SectionCard(onClick = { plan.planSinkingFunds {} }) { CardTitle(t("Sinking funds from your bills")); Hint(t("Sets money aside every month for each bill that is due less often than monthly.")) } }
        }
    }
    editing?.let { g ->
        var name by rememberSaveable { mutableStateOf(g.name) }
        var kind by rememberSaveable { mutableStateOf(g.kind) }
        var target by rememberSaveable { mutableStateOf<Long?>(g.target) }
        var monthly by rememberSaveable { mutableStateOf<Long?>(g.monthly) }
        var due by remember { mutableStateOf(g.due) }
        var account by rememberSaveable { mutableStateOf(g.accountId) }
        FormSheet(if (g.id == 0L) t("Add goal") else t("Edit goal"), { editing = null }, t("Save"), name.isNotBlank() && (target ?: 0) > 0, { plan.saveGoal(g.copy(name = name, kind = kind, target = target ?: 0, monthly = monthly ?: 0, due = due, accountId = account)) { editing = null } }, if (g.id == 0L) null else ({ plan.trash(TrashKind.GOAL, g.id, g.name); editing = null })) {
            ChoiceChips(app.mizan.core.domain.GoalKind.entries.toList(), kind, { f.t(kindName(it)) }) { kind = it }
            TextBox(name, { name = it }, t("Name"))
            AmountBox(target, { target = it }, t("Target"), s.settings.baseCurrency)
            AmountBox(monthly, { monthly = it }, t("Monthly amount (optional)"), s.settings.baseCurrency)
            app.mizan.budget.ui.DateBox(t("Due date (optional)"), due, clearable = true) { due = it }
            app.mizan.budget.ui.Picker(t("Where is this money kept?"), s.activeAccounts, s.account(account), { it.name }, none = t("Not decided")) { account = it?.id }
            Hint(t("If it lies in a savings account, the savings total counts it only once."))
        }
    }
    adding?.let { g ->
        var amount by rememberSaveable { mutableStateOf<Long?>(null) }
        FormSheet(t("Add to %1", g.name), { adding = null }, t("Save"), amount != null && amount != 0L, { plan.contribute(g, amount ?: 0) { adding = null } }) {
            AmountBox(amount, { amount = it }, t("Amount"), s.settings.baseCurrency)
            Hint(t("This marks money as set aside. Your account balances do not change. Use a minus sign to take money out."))
        }
    }
}

/** Small steps on the way, so a far target does not feel endless. */
private fun milestone(bps: Long): String? = when { bps >= 10_000 -> "Reached!"; bps >= 7_500 -> "Three quarters done"; bps >= 5_000 -> "Halfway there"; bps >= 2_500 -> "First quarter done"; else -> null }

private fun kindName(k: app.mizan.core.domain.GoalKind) = when (k) { app.mizan.core.domain.GoalKind.SAVINGS -> "Savings goal"; app.mizan.core.domain.GoalKind.SINKING_FUND -> "Sinking fund"; app.mizan.core.domain.GoalKind.EMERGENCY -> "Emergency fund" }
