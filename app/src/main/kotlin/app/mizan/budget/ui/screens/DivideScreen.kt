package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import app.mizan.budget.ui.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HSpace
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.largeText
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.math.Bucket
import app.mizan.core.math.DivideMoney
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.MoneyPlan
import app.mizan.core.math.PlanKind
import app.mizan.core.math.SavingsMath

/** Savings may not have a category of their own yet. */
private const val SAVINGS = 0L

/** How an ordinary household spends, for somebody without a history. Only the relation between the figures matters. */
private val typical = mapOf(
    "Housing" to 30L, "Rent" to 30L, "Groceries" to 30L, "Utilities" to 12L, "Transport" to 10L, "Transportation" to 10L, "Vehicle" to 10L, "Household" to 5L, "Health" to 5L, "Children" to 5L, "Education" to 5L,
    "Food" to 10L, "Shopping" to 10L, "Entertainment" to 5L, "Personal care" to 4L, "Subscriptions" to 3L, "Gifts" to 3L,
)

/** One income over all categories on one page. What is saved here are the monthly limits, all of them at once. */
@Composable
fun DivideScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val aside = s.savingsCategory
    val categories = remember(s.categories) { s.activeCategories.filter { it.kind == CategoryKind.EXPENSE && it.id != aside?.id && it.parentId != aside?.id } }
    val parents = remember(categories) { categories.associate { it.id to it.parentId } }
    val saved = remember(s.context.budgets) { categories.mapNotNull { c -> s.limitOf(c.id)?.let { c.id to it.limit } }.toMap() + (SAVINGS to (s.limitOf(aside?.id)?.limit ?: 0L)) }
    val usual = remember(s.analytics) { s.analytics.categoryAverages(s.today).mapValues { it.value.second }.filter { (id, v) -> v > 0 && id in parents } }
    // Without an income in this period, the money that is there can be divided too.
    val income = s.context.safe.input.income.takeIf { it > 0 } ?: maxOf(0L, s.context.safe.input.atHand)
    var total by rememberSaveable(income) { mutableStateOf(income) }
    var amounts by rememberSaveable { mutableStateOf(HashMap(saved)) }
    // The same page in percentages: every figure is then a share of the total, and stays one when the income changes.
    val kept = remember(s.context.budgets) { categories.mapNotNull { c -> s.limitOf(c.id)?.shareBps?.let { c.id to it } }.toMap() + listOfNotNull(s.limitOf(aside?.id)?.shareBps?.let { SAVINGS to it }) }
    var percent by rememberSaveable { mutableStateOf(kept.isNotEmpty()) }
    var shares by rememberSaveable { mutableStateOf(HashMap(kept)) }
    fun partOf(v: Long): Long? = if (total > 0 && v > 0) MoneyMath.ratioBps(v, total)?.coerceIn(1, MoneyMath.BPS) else null
    // A new number for every field after a button has filled them in.
    var filled by rememberSaveable { mutableIntStateOf(0) }
    var all by rememberSaveable { mutableStateOf(false) }
    val left = MoneyMath.sub(total, DivideMoney.assigned(amounts, parents::get))
    fun fill(next: Map<Long, Long>) { amounts = HashMap(next); shares = HashMap(next.mapNotNull { (id, v) -> partOf(v)?.let { id to it } }.toMap()); filled++ }
    fun part(id: Long, x: Long?) {
        shares = HashMap(shares).also { if (x == null) it.remove(id) else it[id] = x }
        amounts = HashMap(amounts).also { it[id] = if (x == null) 0L else MoneyMath.percentOf(total, x) }
    }
    fun retotal(v: Long) {
        total = v
        if (percent && v > 0) amounts = HashMap(amounts).also { m -> shares.forEach { (id, x) -> m[id] = MoneyMath.percentOf(v, x) } }
    }

    val mine = s.settings.plan ?: MoneyPlan.of(PlanKind.FIFTY)
    fun apply(p: MoneyPlan) {
        if (total <= 0) return
        // A category is never given less than what its parts already have.
        fun weight(c: Category) = maxOf(amounts[c.id] ?: 0L, usual[c.id] ?: 0L, MoneyMath.sum(amounts.filterKeys { parents[it] == c.id }.values))
        val mains = categories.filter { it.parentId == null }
        val parts = Bucket.entries.flatMap { b ->
            val group = mains.filter { it.bucket == b }
            // Without any figures yet, an ordinary household is the example.
            val known = group.any { weight(it) > 0 }
            group.map { DivideMoney.Part(it.id, b, if (known) weight(it) else typical[it.name] ?: 0L) }.filter { it.weight > 0 }
        }
        // Limits of subcategories lie inside those of their category and stay as they are.
        fill(amounts.filterKeys { parents[it] != null } + DivideMoney.fiftyThirtyTwenty(total, parts.filter { it.bucket != Bucket.SAVINGS } + DivideMoney.Part(SAVINGS, Bucket.SAVINGS, 1), p.shares))
    }
    // Nothing divided yet: the plan makes the first proposal. Nothing is kept before Save.
    LaunchedEffect(Unit) { if (s.settings.plan != null && saved.none { (id, v) -> id != SAVINGS && v > 0 } && amounts.none { (id, v) -> id != SAVINGS && v > 0 }) apply(mine) }

    // What has an amount or was used comes first. The rest is one tap away.
    val front = remember(filled) { categories.filter { c -> (amounts[c.id] ?: 0L) > 0 || (c.parentId == null && ((usual[c.id] ?: 0L) > 0 || c.name in typical)) } }
    val rest = categories.filter { it.parentId == null && it !in front }
    val shown = (front + if (all) rest else emptyList()).let { l -> l.filter { it.parentId == null }.flatMap { m -> listOf(m) + l.filter { it.parentId == m.id } } + l.filter { c -> c.parentId != null && l.none { it.id == c.parentId } } }

    Screen(t("Divide money"), onBack, help = HelpPage.DIVIDE) { inner ->
        Column(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).navigationBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            // Always in sight, so it is clear what every typed figure does.
            Surface(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.padding(14.dp)) {
                    key(income) { AmountBox(total, { retotal(maxOf(0L, it ?: 0L)) }, t("Total to divide"), s.settings.baseCurrency, Modifier.testTag("divide_total")) }
                    VSpace(8.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (left >= 0) t("Left to assign") else t("Too much by"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(f.money(MoneyMath.abs(left)), Modifier.testTag("divide_left"), style = MaterialTheme.typography.headlineSmall, color = if (left < 0) moneyColors.expense else MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
            ScreenList(PaddingValues(top = 10.dp), Modifier.weight(1f), bottom = 12.dp) {
                item(key = "fill") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (total == 0L) Hint(t("Type your income first, or add your salary first."))
                        Segments(listOf(false, true), percent, { if (it) t("Percentages") else t("Amounts") }, { if (it) "divide_percent" else "divide_amounts" }) { on ->
                            if (on != percent) { if (on) shares = HashMap(amounts.mapNotNull { (id, v) -> partOf(v)?.let { id to it } }.toMap()); percent = on; filled++ }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip(if (mine.kind == PlanKind.FIFTY) t("Apply 50/30/20") else t("Apply my plan"), modifier = Modifier.testTag("divide_502030")) { apply(mine) }
                            if (saved.values.any { it > 0 }) Chip(t("Use last month's limits"), modifier = Modifier.testTag("divide_last")) { fill(saved) }
                            if (usual.isNotEmpty()) Chip(t("What I usually spend"), modifier = Modifier.testTag("divide_usual")) { fill(amounts.filterKeys { parents[it] != null } + usual + (SAVINGS to (amounts[SAVINGS] ?: 0L))) }
                            if (amounts.values.any { it > 0 }) Chip(t("Clear")) { fill(emptyMap()) }
                        }
                    }
                }
                item(key = "savings") { AmountRow(t("Savings"), t("Put aside each month"), aside?.icon ?: "savings", aside?.color ?: 0xFF2A9D8F.toInt(), amounts[SAVINGS], filled, SAVINGS, s, false, if (percent) shares[SAVINGS] ?: 0L else null, partOf(amounts[SAVINGS] ?: 0L), { x -> part(SAVINGS, x) }) { v -> amounts = HashMap(amounts).also { it[SAVINGS] = v } } }
                shown.forEach { c ->
                    item(key = c.id, contentType = "amount") {
                        AmountRow(
                            f.t(c.name), if (c.parentId != null) t("inside %1", f.t(s.category(c.parentId)?.name.orEmpty())) else usual[c.id]?.let { t("usually %1", f.money(it)) } ?: t(groupName(c.bucket)), c.icon, c.color, amounts[c.id], filled, c.id, s, c.parentId != null, if (percent) shares[c.id] ?: 0L else null, partOf(amounts[c.id] ?: 0L), { x -> part(c.id, x) },
                        ) { v -> amounts = HashMap(amounts).also { it[c.id] = v } }
                    }
                }
                if (rest.isNotEmpty()) item(key = "all") { LinkButton({ all = !all }, Modifier.testTag("divide_all")) { Text(if (all) t("Show fewer") else t("All categories: %1 more", f.digits("${rest.size}"))) } }
                item(key = "note") { Hint(if (percent) t("Percentages follow your income: when more comes in, the limits grow with it.") else t("These limits stay the same every month until you change them.")) }
            }
            Button(
                { plan.divideMoney((parents.keys.filter { it in amounts || it in saved }).associateWith { amounts[it] ?: 0L }, amounts[SAVINGS] ?: 0L,
                    if (percent) shares.filterKeys { it != SAVINGS } else kept.filter { (id, _) -> id != SAVINGS && amounts[id] == saved[id] }, if (percent) shares[SAVINGS] else kept[SAVINGS]?.takeIf { amounts[SAVINGS] == saved[SAVINGS] }, onBack) },
                Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 52.dp).testTag("divide_save"), enabled = amounts.values.any { it > 0 } || saved.values.any { it > 0 },
            ) { Text(t("Save limits")) }
        }
    }
}

@Composable
private fun AmountRow(name: String, detail: String, icon: String, color: Int, amount: Long?, filled: Int, id: Long, s: FinanceState, part: Boolean, share: Long?, now: Long?, onShare: (Long?) -> Unit, onChange: (Long) -> Unit) {
    val f = fmt
    SectionCard(if (part) Modifier.padding(start = 20.dp) else Modifier) {
        val box: @Composable (Modifier) -> Unit = { m -> key(id, filled, share != null) { if (share != null) PartBox(share.takeIf { it > 0 }, m.testTag("divide_share_${s.category(id)?.name ?: "Savings"}"), onShare) else AmountBox(amount, { onChange(maxOf(0L, it ?: 0L)) }, t("Amount"), s.settings.baseCurrency, m.testTag("divide_${s.category(id)?.name ?: "Savings"}")) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryDot(icon, color)
            HSpace(10.dp)
            Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                Hint(detail)
                // The other way of saying the same thing: the share beside an amount, the amount beside a share.
                val other = if (share != null) amount?.takeIf { it > 0 }?.let { f.money(it) } else now?.let { t("%1 of income", f.percent(it)) }
                if (other != null) Text(other, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (!largeText) { HSpace(10.dp); box(Modifier.weight(1.3f)) }
        }
        if (largeText) { VSpace(8.dp); box(Modifier) }
    }
}

@Composable
private fun PartBox(share: Long?, modifier: Modifier, onChange: (Long?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(share?.let(::plainShare).orEmpty()) }
    androidx.compose.material3.OutlinedTextField(
        text, { text = it.take(6); onChange(parseShare(it)) }, modifier.fillMaxWidth(), label = { Text(t("Share")) }, singleLine = true, shape = MaterialTheme.shapes.medium, suffix = { Text("%") },
        isError = text.isNotBlank() && parseShare(text) == null, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
    )
}

/** Asked once after a salary: a plan is easiest to make when the money has just arrived. */
@Composable
fun DivideOffer(income: Long, currency: String, onLater: () -> Unit, onSave: (Long) -> Unit, onDivide: () -> Unit) {
    val f = fmt
    FormSheet(t("Divide this money?"), onLater) {
        Text(t("Give every category what it may use this month. Then you always see what is left."), style = MaterialTheme.typography.bodyLarge)
        Button(onDivide, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("offer_divide")) { Text(t("Divide money")) }
        if (income > 0) {
            Text(t("Or put a part of it aside first"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SavingsMath.SHARES.forEach { x -> SavingsMath.part(income, x, shareStep(currency)).let { part -> Chip(f.percent(x) + " · " + f.money(part, reveal = true), icon = null, modifier = Modifier.testTag("offer_save_${x / 100}")) { onSave(part) } } }
            }
        }
        TextButton(onLater, Modifier.fillMaxWidth().testTag("offer_later")) { Text(t("Not now")) }
    }
}
