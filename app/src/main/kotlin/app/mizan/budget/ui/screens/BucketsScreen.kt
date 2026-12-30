package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInbox
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomBucketRepository
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HSpace
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.fullName
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Category
import app.mizan.core.math.Allocation
import app.mizan.core.math.BucketBalance
import app.mizan.core.math.BucketLevel
import app.mizan.core.math.BucketMath
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.MoneyMath

class BucketsViewModel(private val repository: RoomBucketRepository, private val store: FinanceStore) : MizanViewModel() {
    /** Saves the plan for this period. It repeats until it is changed again. */
    fun divide(amounts: Map<Long, Long>, rollover: Map<Long, Boolean> = emptyMap(), done: () -> Unit) = work(done) {
        val s = store.current()
        val start = s.context.period.start
        val before = s.buckets.values.map(::plan)
        val changed = amounts.mapNotNull { (id, amount) ->
            val old = s.buckets[id]
            val keep = rollover[id] ?: old?.rollover ?: false
            if (old == null && amount == 0L) null else if (old != null && old.allocated == amount && old.rollover == keep) null else Allocation(id, start, amount, old?.moved ?: 0, keep)
        }
        if (changed.isEmpty()) return@work
        repository.save(changed)
        Messages.show("Buckets saved", undo = { repository.save(changed.map { c -> before.firstOrNull { it.categoryId == c.categoryId } ?: c.copy(amount = 0, moved = 0) }.map { it.copy(periodStart = start) }) })
    }

    private fun plan(b: BucketBalance) = Allocation(b.categoryId, app.mizan.budget.data.Clock.today(), b.allocated, b.moved, b.rollover)

    fun move(from: Long, to: Long, amount: Long, done: () -> Unit) = work(done) {
        val s = store.current()
        val start = s.context.period.start
        val a = s.buckets[from] ?: throw LedgerException("This bucket is empty.")
        val b = s.buckets[to] ?: BucketBalance(to, 0, 0, 0, 0)
        if (from == to) throw LedgerException("Choose two different buckets.")
        if (amount <= 0) throw LedgerException("Enter an amount above zero.")
        if (amount > a.remaining) throw LedgerException("There is not that much left in this bucket.")
        repository.save(BucketMath.move(a, b, amount, start).toList())
        Messages.show("Moved", undo = { repository.save(listOf(plan(a), plan(b)).map { it.copy(periodStart = start) }) })
    }
}

fun BucketLevel.toBudgetLevel() = when (this) { BucketLevel.OK -> BudgetLevel.OK; BucketLevel.NEAR -> BudgetLevel.WARNING; BucketLevel.EXHAUSTED -> BudgetLevel.OVER }

fun LazyListScope.bucketItems(s: FinanceState, vm: BucketsViewModel, f: Formatter, go: (String) -> Unit) {
    item(key = "undivided", contentType = "undivided") { UndividedCard(s, vm) }
    val order = QuickAddViewModel.categoriesFor(s.categories, app.mizan.core.domain.TxType.EXPENSE).filter { it.id in s.buckets }
    if (order.isEmpty()) item { EmptyState(Icons.Rounded.AllInbox, t("Give your money a place"), t("Divide what you have across categories. Every expense is then taken out of its own bucket, and you always see what is left.")) }
    order.forEach { c -> item(key = "bucket${c.id}", contentType = "bucket") { BucketCard(c, s.buckets.getValue(c.id), s, vm, go) } }
}

@Composable
private fun UndividedCard(s: FinanceState, vm: BucketsViewModel) {
    val f = fmt
    var dividing by rememberSaveable { mutableStateOf(false) }
    SectionCard {
        Text(if (s.undivided >= 0) t("Not in a bucket yet") else t("Divided more than you have"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BigMoney(MoneyMath.abs(s.undivided), color = if (s.undivided < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
        Hint(t("Money in your spending accounts, minus what is left in the buckets."))
        VSpace(10.dp)
        Button({ dividing = true }, Modifier.fillMaxWidth().testTag("divide")) { Text(t("Fill the buckets")) }
    }
    if (dividing) DivideForm(s, vm) { dividing = false }
}

@Composable
private fun DivideForm(s: FinanceState, vm: BucketsViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val categories = QuickAddViewModel.categoriesFor(s.activeCategories, app.mizan.core.domain.TxType.EXPENSE)
    val amounts = remember { mutableStateMapOf<Long, Long>().apply { s.buckets.values.forEach { put(it.categoryId, it.allocated) } } }
    var version by remember { mutableStateOf(0) }
    // What the buckets still hold does not depend on what is being typed, only the difference to the old plan does.
    val left = s.undivided - (amounts.values.sum() - s.buckets.values.sumOf { it.allocated })
    FormSheet(t("Fill the buckets"), onDismiss, t("Save"), true, { vm.divide(amounts.toMap(), done = onDismiss) }) {
        Text(if (left >= 0) t("Left to divide: %1", f.money(left)) else t("%1 more than you have", f.money(-left)), style = MaterialTheme.typography.titleMedium, color = if (left >= 0) moneyColors.income else moneyColors.expense, modifier = Modifier.testTag("left_to_divide"))
        val usual = remember { s.analytics.categoryAverages(s.today).mapValues { it.value.second }.filterValues { it > 0 } }
        if (usual.isNotEmpty()) LinkButton({ usual.forEach { (id, v) -> amounts[id] = v }; version++ }) { Text(t("Fill in what you usually spend")) }
        // Two hundred fields would be too many, so subcategories open one category at a time. Those with money in them always show.
        val children = remember(categories) { categories.filter { it.parentId != null }.groupBy { it.parentId } }
        var opened by rememberSaveable { mutableStateOf(listOf<Long>()) }
        val filled = remember(version) { amounts.filterValues { it > 0 }.keys.toSet() }
        categories.filter { it.parentId == null }.forEach { c ->
            androidx.compose.runtime.key(c.id, version) { AmountBox(amounts[c.id], { v -> amounts[c.id] = maxOf(0, v ?: 0) }, f.t(c.name), s.settings.baseCurrency) }
            val inside = children[c.id].orEmpty()
            inside.filter { c.id in opened || it.id in filled }.forEach { x ->
                androidx.compose.runtime.key(x.id, version) { AmountBox(amounts[x.id], { v -> amounts[x.id] = maxOf(0, v ?: 0) }, f.t(x.name), s.settings.baseCurrency, Modifier.padding(start = 20.dp)) }
            }
            if (inside.isNotEmpty() && c.id !in opened) LinkButton({ opened = opened + c.id }) { Text(t("Subcategories of %1", f.t(c.name))) }
        }
        Hint(t("The plan repeats every period until you change it. An expense is taken from the subcategory's bucket, or from the category above it when it has none."))
    }
}

@Composable
private fun BucketCard(c: Category, b: BucketBalance, s: FinanceState, vm: BucketsViewModel, go: (String) -> Unit) {
    val f = fmt
    var moving by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val tone = when (b.level) { BucketLevel.EXHAUSTED -> moneyColors.expense; BucketLevel.NEAR -> moneyColors.warning; BucketLevel.OK -> MaterialTheme.colorScheme.onSurface }
    SectionCard(Modifier.padding(start = if (c.parentId != null) 20.dp else 0.dp), onClick = { editing = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryDot(c.icon, c.color, id = c.id)
            HSpace(12.dp)
            Text(f.t(c.name), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(if (b.remaining >= 0) t("%1 left", f.money(b.remaining)) else t("%1 over", f.money(-b.remaining)), style = MaterialTheme.typography.titleSmall, color = tone)
        }
        VSpace(10.dp)
        BudgetBar(b.usedBps, null, b.level.toBudgetLevel())
        VSpace(4.dp)
        Hint(
            t("%1 of %2", f.money(b.spent), f.money(b.available)) + (if (b.carriedIn != 0L) " · " + t("%1 carried over", f.money(b.carriedIn, signed = true)) else "") + if (b.moved != 0L) " · " + t("%1 moved", f.money(b.moved, signed = true)) else "",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (b.remaining < 0) Button({ moving = true }) { Text(t("Cover it")) } else LinkButton({ moving = true }) { Text(t("Move money")) }
            LinkButton({ go("transactions?from=${s.context.period.start}&to=${s.context.period.end}&category=${c.id}") }) { Text(t("See entries")) }
        }
    }
    if (moving) MoveForm(c, b, s, vm) { moving = false }
    if (editing) {
        var amount by rememberSaveable { mutableStateOf<Long?>(b.allocated) }
        var rollover by rememberSaveable { mutableStateOf(b.rollover) }
        FormSheet(f.t(c.name), { editing = false }, t("Save"), (amount ?: 0) >= 0, { vm.divide(mapOf(c.id to (amount ?: 0)), mapOf(c.id to rollover)) { editing = false } }) {
            AmountBox(amount, { amount = it }, t("Amount every period"), s.settings.baseCurrency)
            SwitchRow(t("Keep what is left"), rollover, t("Unused money moves on to the next period")) { rollover = it }
            Hint(t("An amount of zero closes the bucket."))
        }
    }
}

@Composable
private fun MoveForm(c: Category, b: BucketBalance, s: FinanceState, vm: BucketsViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val short = maxOf(0, -b.remaining)
    var out by rememberSaveable { mutableStateOf(short == 0L) }
    var other by rememberSaveable { mutableStateOf(if (short > 0) BucketMath.donors(c.id, short, s.buckets.values).firstOrNull()?.categoryId else null) }
    var amount by rememberSaveable { mutableStateOf<Long?>(short.takeIf { it > 0 }) }
    val label: @Composable (Category) -> String = { x -> s.fullName(x, f) + (s.buckets[x.id]?.let { " · " + f.money(it.remaining) } ?: "") }
    val all = QuickAddViewModel.categoriesFor(s.activeCategories, app.mizan.core.domain.TxType.EXPENSE).filter { it.id != c.id }
    FormSheet(f.t(c.name), onDismiss, t("Move"), other != null && (amount ?: 0) > 0, { if (out) vm.move(c.id, other!!, amount ?: 0, onDismiss) else vm.move(other!!, c.id, amount ?: 0, onDismiss) }) {
        Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(t("Take money out"), out) { out = true; other = null }
            Chip(t("Put money in"), !out) { out = false; other = null }
        }
        Hint(t("%1 left in this bucket", f.money(b.remaining)))
        val options = if (out) all else all.filter { (s.buckets[it.id]?.remaining ?: 0) > 0 }
        Picker(if (out) t("To") else t("From"), options, s.category(other), label) { other = it?.id }
        AmountBox(amount, { amount = it }, t("Amount"), s.settings.baseCurrency)
        if (!out && options.isEmpty()) Hint(t("No other bucket has money left."))
    }
}
