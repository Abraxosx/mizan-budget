package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInbox
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Insights
import app.mizan.budget.ui.Button
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HSpace
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.largeText
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.swipePeriods
import app.mizan.budget.ui.t
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Budget
import app.mizan.core.domain.BudgetPlanner
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.ReadyCategories
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.BudgetStatus
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.RolloverMode
import app.mizan.core.math.ZeroBased

/**
 * Every category with its monthly limit on one page: what may be spent, what was spent, and the number itself to change.
 * It is the Budgets tab, and with [onBack] the page behind the Categories button of Home.
 */
@Composable
fun BudgetsScreen(s: FinanceState, plan: PlanViewModel, vm: BucketsViewModel, padding: PaddingValues, onBack: (() -> Unit)? = null, go: (String) -> Unit) {
    val f = fmt
    var editing by remember { mutableStateOf<Budget?>(null) }
    var category by remember { mutableStateOf<Category?>(null) }
    var library by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (library) { androidx.activity.compose.BackHandler { library = false }; CategoryLibraryScreen(s) { library = false }; return }
    var kind by rememberSaveable { mutableStateOf(CategoryKind.EXPENSE) }
    var at by rememberSaveable { mutableStateOf<Long?>(null) }
    // A period is kept by one of its days, so it survives a change of the payday.
    val period = at?.let { s.context.cycle.periodContaining(CalendarDate(it)) }?.takeIf { it.end < s.today } ?: s.context.period
    val running = period == s.context.period
    val leftOver = remember(s) { s.context.goals.isNotEmpty() && !s.settings.sweepAuto && plan.leftOver(s) != null }
    val owing = remember(s) { cardsOwed(s).isNotEmpty() }
    if (s.settings.sweepAuto) androidx.compose.runtime.LaunchedEffect(s.context.period) { plan.sweepIfAsked(s) }
    val views = remember(s, period) { s.budgetsIn(period) }
    var divided by rememberSaveable { mutableStateOf(false) }
    val fresh = Budget(name = "", categoryIds = emptyList(), limit = 0, startDate = s.context.period.start)
    val freshCategory = Category(name = "", kind = kind, color = AccountColors[s.categories.size % AccountColors.size], sortOrder = s.categories.size)

    val mains = remember(s.categories, kind) { s.categories.filter { it.kind == kind && it.parentId == null }.sortedBy { it.archived } }
    // Limits first, in the order they had when the page was opened, so that a row does not jump away while it is being changed.
    val front = remember(kind, period) { views.mapNotNull { v -> v.budget.categoryIds.singleOrNull()?.let { id -> s.category(id)?.let { it.parentId ?: it.id } } }.toSet() }
    val ordered = remember(mains, front) { mains.filter { it.id in front } + mains.filter { it.id !in front } }
    val single = remember(views) { views.filter { it.budget.categoryIds.size == 1 }.associateBy { it.budget.categoryIds[0] } }
    val shared = views.filter { it.budget.categoryIds.size != 1 }
    val inside = remember(s.categories) { s.categories.filter { it.parentId != null && !it.archived }.groupBy { it.parentId } }
    val used = remember(s.analytics, period, kind) {
        val income = kind == CategoryKind.INCOME
        val out = HashMap<Long?, Long>()
        s.analytics.byCategory(period, income = income).forEach { out[it.categoryId] = it.total }
        if (!income) s.analytics.bySubcategory(period).forEach { (main, l) -> l.forEach { if (it.categoryId != main) out[it.categoryId] = it.total } }
        out as Map<Long?, Long>
    }
    var opened by rememberSaveable { mutableStateOf(single.keys.mapNotNull { s.category(it)?.parentId }.distinct()) }

    Screen(if (onBack == null) t("Budgets") else t("Categories and limits"), onBack, help = HelpPage.BUDGETS, actions = { if (!s.settings.simpleMode) IconButton({ go("insights") }, Modifier.testTag("open_insights")) { Icon(Icons.Rounded.Insights, t("Insights")) }; IconButton({ go("reports") }, Modifier.testTag("budget_reports")) { Icon(Icons.Rounded.TableChart, t("Reports")) } }) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding())) {
            // The second way of planning only shows up for those who use it.
            if (!s.settings.simpleMode && (divided || s.buckets.isNotEmpty())) item(key = "mode", contentType = "mode") {
                Segments(listOf(false, true), divided, { if (it) t("Buckets") else t("Limits") }, { if (it) "mode_buckets" else "mode_limits" }) { divided = it }
            }
            if (divided && !s.settings.simpleMode) { bucketItems(s, vm, f, go); return@ScreenList }
            item(key = "actions", contentType = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ go("divide") }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("open_divide")) { Icon(Icons.Rounded.CallSplit, null, Modifier.size(20.dp)); HSpace(8.dp); Text(t("Divide money"), maxLines = 1) }
                    FilledTonalButton({ category = freshCategory }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("add_category")) { Icon(Icons.Rounded.Add, null, Modifier.size(20.dp)); HSpace(8.dp); Text(t("Add category"), maxLines = 1) }
                }
            }
            if (views.isEmpty()) {
                item(key = "none") {
                    SectionCard {
                        CardTitle(t("No monthly limit set yet"))
                        Hint(t("Tap Set limit next to a category and type how much you want to spend there each month. Or divide your whole income in one go."))
                    }
                }
                item(key = "ideas") { BudgetIdeasCard(s, plan, f) }
            } else {
                item(key = "period", contentType = "period") {
                    val first = s.analytics.earliest ?: s.today
                    val earlier: () -> Unit = { if (period.start > first) at = s.context.cycle.previous(period).start.epochDay }
                    val later: () -> Unit = { if (!running) at = s.context.cycle.next(period).takeIf { it.end < s.today }?.start?.epochDay }
                    Row(Modifier.fillMaxWidth().swipePeriods(earlier, later).testTag("budget_period"), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(earlier, enabled = period.start > first) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, t("Earlier")) }
                        TextButton({ at = null }, Modifier.weight(1f)) { Text("${f.date(period.start)} – ${f.date(period.end)}", textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                        IconButton(later, enabled = !running) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, t("Later")) }
                    }
                }
                item(key = "total", contentType = "total") { TotalCard(s, views, running) { go("divide") } }
            }
            if (running && s.settings.plan != null) item(key = "plan", contentType = "plan") { YourPlanCard(s, plan, go) }
            // Both are there only now and then. An item without a card would still leave its gap.
            if (running && (leftOver || owing)) item(key = "left") { Column(verticalArrangement = Arrangement.spacedBy(app.mizan.budget.ui.LocalDensityMode.current.gap)) { LeftOverCard(s, plan); CardPaymentCard(s) { id, owed -> go("pay/$id?amount=$owed") } } }
            item(key = "kind", contentType = "kind") { ChoiceChips(CategoryKind.entries.toList(), kind, { f.t(if (it == CategoryKind.EXPENSE) "Expense" else "Income") }) { kind = it } }
            ordered.forEach { c ->
                item(key = "c${c.id}", contentType = "category") {
                    val open = c.id in opened
                    CategoryCard(
                        c, s, single, inside[c.id].orEmpty(), used, running, open, Modifier.animateItem(),
                        onOpen = { opened = if (open) opened - c.id else opened + c.id }, onEdit = { category = it },
                        onAdd = { category = freshCategory.copy(parentId = c.id, icon = c.icon, color = c.color, bucket = c.bucket) },
                        onLimit = { id, a, b -> plan.setLimit(id, a, b) }, onEntries = { go("transactions?category=${c.id}&from=${period.start}&to=${period.end}") }, onSave = { go("savings") },
                    )
                }
            }
            item(key = "library") {
                SectionCard {
                    NavRow(t("Ready categories"), Icons.Rounded.LibraryAdd, t("%1 categories with %2 subcategories. Tick what you want in your list.", f.digits("${ReadyCategories.count}"), f.digits("${ReadyCategories.parts}"))) { library = true }
                    Box(Modifier.testTag("choose_seen")) { NavRow(t("Choose what you see"), Icons.Rounded.Visibility, t("Show or hide whole categories, your own ones too")) { choosing = true } }
                    AddAllReady(s)
                }
            }
            item(key = "shared") {
                SectionCard {
                    CardTitle(t("Limits for several categories together"))
                    shared.forEach { v ->
                        VSpace(8.dp)
                        Column(Modifier.clickable { editing = v.budget }) {
                            Row { Text(f.t(v.budget.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); LeftText(v.status) }
                            BudgetBar(v.status.usedBps, if (running) v.status.paceBps else null, v.status.level)
                            Hint(t("%1 of %2", f.money(v.status.spent), f.money(v.status.available)))
                        }
                    }
                    LinkButton({ editing = fresh }, Modifier.testTag("add_budget")) { Text(t("Add a limit for several categories or all spending")) }
                }
            }
            if (running && s.settings.plan == null) item(key = "plan", contentType = "plan") { YourPlanCard(s, plan, go) }
            item(key = "shortcuts", contentType = "shortcuts") { Shortcuts(planShortcuts, all = false, go) }
            item(key = "more") {
                SectionCard {
                    NavRow(t("What a month costs"), Icons.Rounded.Calculate, t("All of it in one figure, and how far next month is already paid for"), 0xFF2F8F5B) { go("monthcost") }
                    NavRow(t("Ready plans"), Icons.Rounded.AutoAwesome, t("Proven ways to divide an income, filled in with your own numbers"), 0xFF577590) { go("blueprints") }
                    if (s.buckets.isEmpty()) Box(Modifier.testTag("mode_buckets")) { NavRow(t("Buckets"), Icons.Rounded.AllInbox, t("Give every category real money instead of a limit"), 0xFF7A6BC4) { divided = true } }
                }
            }
        }
    }
    if (choosing) HideCategories(s, CategoryKind.entries.toSet()) { choosing = false }
    editing?.let { b -> BudgetForm(b, s, plan) { editing = null } }
    category?.let { c -> androidx.compose.runtime.key(c.id, c.parentId) { CategoryForm(c, s, plan) { category = null } } }
}

@Composable
private fun TotalCard(s: FinanceState, views: List<BudgetPlanner.BudgetView>, running: Boolean, onFix: () -> Unit) {
    val f = fmt
    // An overall budget and one for a category describe the same money, so it is counted once.
    val apart = BudgetPlanner.apart(views, s.categories)
    val limit = apart.sumOf { it.status.available }
    val spent = apart.sumOf { it.status.spent }
    HeroCard(alarm = limit < spent) {
        HeroText(if (running) t("Left to spend in your limits") else t("Was left to spend in your limits"), style = MaterialTheme.typography.titleMedium)
        BigMoney(limit - spent, color = LocalContentColor.current)
        VSpace(10.dp)
        MoneyMath.ratioBps(spent, limit)?.let { BudgetBar(it, null, if (spent > limit) BudgetLevel.OVER else if (it >= 7_500) BudgetLevel.WARNING else BudgetLevel.OK, height = 10.dp) }
        VSpace(6.dp)
        HeroText(t("%1 spent of %2", f.money(spent), f.money(limit)))
        // Savings count with their limit, as on the page that divides the money, however much was moved already.
        val saving = s.limitOf(s.savingsCategory?.id)?.limit ?: s.context.safe.input.goalContributions
        val spending = BudgetPlanner.apart(views.filter { v -> v.budget.categoryIds.isNotEmpty() && v.budget.categoryIds != listOfNotNull(s.savingsCategory?.id) }, s.categories)
        val free = ZeroBased.unassigned(s.context.safe.input.income, spending.map { it.budget.limit } + saving + s.context.safe.input.sinkingFunds)
        if (running && s.context.safe.input.income > 0) { VSpace(if (free < 0) 8.dp else 2.dp); if (free >= 0) HeroText(t("Income not divided yet: %1", f.money(free)))
            else androidx.compose.material3.Surface(onFix, Modifier.heightIn(min = 48.dp).testTag("fix_over"), shape = MaterialTheme.shapes.large, color = moneyColors.warning, contentColor = moneyColors.warning.let { w -> if (0.2126f * w.red * w.red + 0.7152f * w.green * w.green + 0.0722f * w.blue * w.blue > 0.18f) androidx.compose.ui.graphics.Color(0xFF1B1200) else androidx.compose.ui.graphics.Color.White }) { Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(t("%1 more than your income. Fix it", f.money(-free)), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge); Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp)) } } }
    }
}

/** Whether the money of a limit goes faster than its time. Nothing is said while both go together. */
@Composable
internal fun VelocityBadge(st: BudgetStatus, s: FinanceState) {
    val v = if (st.available <= 0) app.mizan.core.domain.Velocity.EVEN else app.mizan.core.domain.Velocity.of(st.usedBps, s.context.period, s.today)
    if (v == app.mizan.core.domain.Velocity.EVEN) return
    val fast = v == app.mizan.core.domain.Velocity.FAST
    Text(if (fast) "↑ " + t("Fast") else "↓ " + t("Calm"), Modifier.padding(end = 8.dp).testTag(if (fast) "velocity_fast" else "velocity_calm"), style = MaterialTheme.typography.labelMedium, color = if (fast) moneyColors.warning else moneyColors.income)
}

@Composable
internal fun LeftText(st: BudgetStatus, saving: Boolean = false) {
    val f = fmt
    Text(
        when { st.available <= 0 && st.spent <= 0 -> t("Waiting for income"); saving && st.remaining <= 0 -> t("Reached!"); saving -> t("%1 to go", f.money(st.remaining)); st.remaining >= 0 -> t("%1 left", f.money(st.remaining)); else -> t("%1 over", f.money(-st.remaining)) }, style = MaterialTheme.typography.titleSmall,
        color = if (st.available <= 0 && st.spent <= 0) MaterialTheme.colorScheme.onSurfaceVariant else if (saving) moneyColors.income else when (st.level) { BudgetLevel.OVER -> moneyColors.expense; BudgetLevel.WARNING -> moneyColors.warning; BudgetLevel.OK -> MaterialTheme.colorScheme.onSurface },
    )
}

@Composable
private fun CategoryCard(
    c: Category, s: FinanceState, limits: Map<Long, BudgetPlanner.BudgetView>, inside: List<Category>, used: Map<Long?, Long>, running: Boolean, open: Boolean, modifier: Modifier,
    onOpen: () -> Unit, onEdit: (Category) -> Unit, onAdd: () -> Unit, onLimit: (Long, Long, Long?) -> Unit, onEntries: () -> Unit, onSave: () -> Unit,
) {
    val f = fmt
    val view = limits[c.id]
    val spending = c.kind == CategoryKind.EXPENSE
    val saving = c.id == s.savingsCategory?.id
    var typing by remember { mutableStateOf(false) }
    SectionCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Edit category")) { onEdit(c) }.testTag("category_${c.name}").heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                CategoryDot(c.icon, c.color, id = c.id)
                HSpace(10.dp)
                Column {
                    Text(f.t(c.name) + if (c.archived) " · " + t("Archived") else "", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Hint(if (spending) t(groupName(c.bucket)) else if (inside.isEmpty()) f.money(used[c.id] ?: 0) else t("%1 subcategories", f.digits("${inside.size}")))
                }
            }
            val below = largeText
            if (spending) { if (!below) InlineLimit(view?.budget?.limit, view?.budget?.shareBps, s.planIncome, c.name, running && !c.archived, { typing = it }) { a, b -> onLimit(c.id, a, b) } } else if (inside.isNotEmpty()) Text(f.money(used[c.id] ?: 0), style = MaterialTheme.typography.titleSmall)
            // The field needs the room while somebody types.
            if (!typing) IconButton(onOpen, Modifier.testTag("open_${c.name}")) { Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, t("Subcategories of %1", f.t(c.name))) }
        }
        if (spending && largeText) InlineLimit(view?.budget?.limit, view?.budget?.shareBps, s.planIncome, c.name, running && !c.archived) { a, b -> onLimit(c.id, a, b) }
        if (view != null) {
            val st = view.status
            VSpace(6.dp)
            BudgetBar(st.usedBps, if (running && !saving) st.paceBps else null, st.level, height = 12.dp, own = c.color.takeIf { it != 0 }?.let { barPaint(Color(it), app.mizan.budget.ui.itemStyle(app.mizan.budget.data.Styled.CATEGORY, c.id)) })
            VSpace(4.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Hint((if (saving) t("%1 put aside", f.money(st.spent)) else t("%1 spent", f.money(st.spent))) + if (st.carriedIn != 0L) " · " + t("%1 carried over", f.money(st.carriedIn, signed = true)) else "", Modifier.weight(1f).padding(end = 8.dp))
                if (!saving && running) VelocityBadge(st, s)
                LeftText(st, saving)
            }
            if (!saving && running && st.level != BudgetLevel.OVER && st.projectedSpend > st.available && st.paceBps > 1_500) Text(t("At this pace you will spend %1", f.money(st.projectedSpend)), style = MaterialTheme.typography.bodySmall, color = moneyColors.warning)
        } else if (spending && running && !c.archived) {
            val out = (used[c.id] ?: 0L) + if (saving) maxOf(0L, s.moved(s.context.period)) else 0L
            Hint(if (saving && out > 0) t("%1 put aside", f.money(out)) else if (out > 0) t("%1 spent, no monthly limit yet", f.money(out)) else t("No monthly limit yet"))
        }
        if (open) {
            VSpace(4.dp)
            inside.forEach { x ->
                Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Edit category")) { onEdit(x) }.testTag("category_${x.name}").heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        CategoryDot(x.icon, x.color, size = 28.dp, id = x.id)
                        HSpace(10.dp)
                        Column {
                            Text(f.t(x.name), style = MaterialTheme.typography.bodyLarge)
                            val v = limits[x.id]
                            val out = used[x.id] ?: 0L
                            if (v != null) Hint(t("%1 spent", f.money(v.status.spent)) + " · " + if (v.status.remaining >= 0) t("%1 left", f.money(v.status.remaining)) else t("%1 over", f.money(-v.status.remaining))) else if (out > 0) Hint(t("%1 spent", f.money(out)))
                        }
                    }
                    if (spending) InlineLimit(limits[x.id]?.budget?.limit, limits[x.id]?.budget?.shareBps, s.planIncome, x.name, running) { a, b -> onLimit(x.id, a, b) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(t("Add subcategory"), icon = Icons.Rounded.Add) { onAdd() }
                Chip(t("See entries"), icon = Icons.Rounded.ReceiptLong) { onEntries() }
                if (saving) Chip(t("Savings"), icon = Icons.Rounded.Savings) { onSave() }
            }
        }
    }
}

@Composable
private fun BudgetForm(b: Budget, s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable { mutableStateOf(b.name) }
    var limit by rememberSaveable { mutableStateOf<Long?>(b.limit) }
    var share by rememberSaveable { mutableStateOf(b.shareBps) }
    var ids by rememberSaveable { mutableStateOf(b.categoryIds) }
    var rollover by rememberSaveable { mutableStateOf(b.rollover) }
    val top = s.activeCategories.filter { it.kind == CategoryKind.EXPENSE && it.parentId == null }
    val auto = ids.singleOrNull()?.let { s.category(it)?.name }?.let(f::t).orEmpty()
    FormSheet(
        if (b.id == 0L) t("Add limit") else t("Edit limit"), onDismiss, t("Save"), ((limit ?: 0) > 0 || share != null) && (name.isNotBlank() || auto.isNotEmpty() || ids.isEmpty()),
        onSave = { plan.saveBudget(b.copy(name = name.ifBlank { auto.ifEmpty { f.t("All spending") } }, limit = limit ?: 0, categoryIds = ids, rollover = rollover, shareBps = share), onDismiss) },
        onDelete = if (b.id == 0L) null else ({ plan.trash(TrashKind.BUDGET, b.id, f.t(b.name)); onDismiss() }),
    ) {
        LimitBox(limit, share, s, t(limitName(s)), "budget_limit") { x, y -> limit = x; share = y }
        Hint(t("One limit for all the categories you choose here."))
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
        ChoiceChips(RolloverMode.entries.toList(), rollover, { f.t(rolloverName(it)) }) { rollover = it }
    }
}

/** The colour of one thing on a bar, light enough for a dark card and strong enough for a white one. */
@Composable
internal fun barPaint(color: Color, own: app.mizan.core.theme.ItemStyle?): app.mizan.budget.ui.Paint {
    val t = app.mizan.budget.ui.style.tokens
    return remember(color, own, t) {
        fun seen(c: Int) = app.mizan.core.theme.Contrast.fix(c, listOf(t.card), 2.2)
        val l = listOf(color.toArgb(), own?.second?.takeIf { it != 0 } ?: color.toArgb()).map(::seen)
        app.mizan.budget.ui.Paint(androidx.compose.ui.graphics.Brush.horizontalGradient(l.map { Color(it) }), Color.Unspecified, l.map { Color(it) })
    }
}

@Composable
fun GoalsScreen(s: FinanceState, plan: PlanViewModel, settings: app.mizan.budget.ui.AppViewModel, onBack: () -> Unit, onSave: (Long) -> Unit = {}) {
    val f = fmt
    var editing by remember { mutableStateOf<app.mizan.core.domain.Goal?>(null) }
    var adding by remember { mutableStateOf<app.mizan.core.domain.Goal?>(null) }
    var aiming by remember { mutableStateOf<app.mizan.core.domain.Goal?>(null) }
    aiming?.let { g -> NumberSheet(t("Target") + " · " + g.name, g.target, s.settings.baseCurrency, { aiming = null }) { v -> plan.saveGoal(g.copy(target = v)) {} } }
    val fresh = app.mizan.core.domain.Goal(name = "", kind = app.mizan.core.domain.GoalKind.SAVINGS, target = 0, accountId = s.activeAccounts.firstOrNull { it.savings }?.id)
    Screen(t("Goals"), onBack, help = HelpPage.SAVINGS, add = AddAction("Add goal", "page_add") { editing = fresh }) { inner ->
        ScreenList(inner) {
            if (s.context.goals.isEmpty()) item { EmptyState(Icons.Rounded.Flag, t("No goals yet"), t("Save for something you want, or spread a yearly bill over the months before it.")) }
            s.context.goals.forEach { g ->
                item(key = g.id) {
                    val monthly = app.mizan.core.domain.SafeToSpendPlanner.monthlyFor(g, s.today)
                    val eta = app.mizan.core.math.Goals.eta(g.target, g.saved, monthly, s.today)
                    SectionCard(onClick = { editing = g }) {
                        Row { Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(f.percent(MoneyMath.ratioBps(g.saved, g.target) ?: 0), style = MaterialTheme.typography.titleSmall) }
                        Hint(t(kindName(g.kind)))
                        VSpace(8.dp)
                        BudgetBar(MoneyMath.ratioBps(g.saved, g.target) ?: 0, null, BudgetLevel.OK, own = app.mizan.budget.ui.itemStyle(app.mizan.budget.data.Styled.GOAL, g.id).let { o -> (o?.color?.takeIf { it != 0 } ?: g.color.takeIf { it != 0 })?.let { barPaint(Color(it), o) } })
                        VSpace(4.dp)
                        Text(t("%1 of %2", f.money(g.saved), f.money(g.target)), Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = f.t("Change the target")) { aiming = g }.padding(vertical = 4.dp).testTag("goal_target_${g.name}"), style = MaterialTheme.typography.bodyMedium)
                        milestone(MoneyMath.ratioBps(g.saved, g.target) ?: 0)?.let { Text(t(it), style = MaterialTheme.typography.labelLarge, color = moneyColors.income) }
                        if (g.saved < g.target) Hint(if (monthly > 0 && eta != null) t("%1 a month gets you there in %2", f.money(monthly), f.month(eta)) else t("Set a monthly amount or a due date to see when you get there."))
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { LinkButton({ onSave(g.id) }) { Text(t("Put in savings")) }; LinkButton({ adding = g }) { Text(t("Correct the amount")) } }
                        WhatWentIn(g.id, s, plan)
                    }
                }
            }
            item(key = "round") { RoundUpCard(s, settings) }
            item { SectionCard { CardTitle(t("Save up for your bills"), action = t("Set up"), onAction = { plan.planSinkingFunds {} }); Hint(t("Sets money aside every month for each bill that is due less often than monthly.")) } }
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
            TextBox(name, { name = it }, t("Name"))
            if (g.id == 0L && name.isBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { app.mizan.core.domain.Presets.goals.forEach { (n, icon, k) -> Chip(f.t(n), false, CategoryIcons.of(icon), Modifier.testTag("goal_$n")) { name = f.t(n); kind = k } } }
            app.mizan.budget.ui.look.StyleSection(app.mizan.budget.data.Styled.GOAL, g.id, g.color, name, ownColor = true)
            ChoiceChips(app.mizan.core.domain.GoalKind.entries.toList(), kind, { f.t(kindName(it)) }) { kind = it }
            AmountBox(target, { target = it }, t("Target"), s.settings.baseCurrency)
            AmountBox(monthly, { monthly = it }, t("Monthly amount (optional)"), s.settings.baseCurrency)
            app.mizan.budget.ui.DateBox(t("Due date (optional)"), due, clearable = true) { due = it }
            app.mizan.budget.ui.Picker(t("Where is this money kept?"), s.activeAccounts, s.account(account), { it.name }, none = t("Not decided")) { account = it?.id }
            Hint(t("If it lies in a savings account, the savings total counts it only once."))
        }
    }
    adding?.let { g ->
        var amount by rememberSaveable { mutableStateOf<Long?>(null) }
        var note by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Add to %1", g.name), { adding = null }, t("Save"), amount != null && amount != 0L, { plan.contribute(g, amount ?: 0, note) { adding = null } }) {
            AmountBox(amount, { amount = it }, t("Amount"), s.settings.baseCurrency)
            TextBox(note, { note = it }, t("Note (optional)"))
            Hint(t("This marks money as set aside. Your account balances do not change. Use a minus sign to take money out."))
        }
    }
}

/** Every amount that went into a goal, with its day and its note. */
@Composable
private fun WhatWentIn(goal: Long, s: FinanceState, plan: PlanViewModel) {
    val f = fmt
    val all = remember(s.goalContributions, goal) { s.goalContributions.filter { it.goalId == goal && it.amount != 0L }.sortedWith(compareByDescending<app.mizan.core.domain.GoalContribution> { it.date }.thenByDescending { it.id }) }
    if (all.isEmpty()) return
    var open by rememberSaveable(goal) { mutableStateOf(false) }
    LinkButton({ open = !open }, Modifier.testTag("goal_history_$goal")) { Text(if (open) t("Hide") else t("What went in: %1", f.digits("${all.size}"))) }
    if (open) all.take(40).forEach { c ->
        app.mizan.budget.ui.ListRow(f.date(c.date), trailing = { Text(f.money(c.amount, signed = true)) })
        NoteEditor(c.note, "goal_note_${c.id}", small = true) { plan.noteOnContribution(c.id, it) }
    }
}

/** Small steps on the way, so a far target does not feel endless. */
private fun milestone(bps: Long): String? = when { bps >= 10_000 -> "Reached!"; bps >= 7_500 -> "Three quarters done"; bps >= 5_000 -> "Halfway there"; bps >= 2_500 -> "First quarter done"; else -> null }

private fun kindName(k: app.mizan.core.domain.GoalKind) = when (k) { app.mizan.core.domain.GoalKind.SAVINGS -> "Savings goal"; app.mizan.core.domain.GoalKind.SINKING_FUND -> "Saving for a bill"; app.mizan.core.domain.GoalKind.EMERGENCY -> "Emergency fund" }
