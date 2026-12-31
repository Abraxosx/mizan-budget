package app.mizan.budget.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomShoppingRepository
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.FamilySpace
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyPrivacy
import app.mizan.core.domain.FrequentItem
import app.mizan.core.domain.PriceMemory
import app.mizan.core.domain.Prices
import app.mizan.core.domain.Shopping
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.ShoppingSort
import app.mizan.core.domain.ShoppingUnit
import app.mizan.core.domain.TxType
import app.mizan.core.math.Currencies
import app.mizan.core.math.FamilyAction
import app.mizan.core.parsing.AmountParser
import app.mizan.core.parsing.ShoppingParser
import kotlinx.coroutines.flow.StateFlow

class ShoppingViewModel(private val shopping: RoomShoppingRepository, private val store: FinanceStore, private val ledger: RoomLedgerRepository, private val family: FamilyRepository) : MizanViewModel() {
    val lists: StateFlow<List<ShoppingList>?> = shopping.lists().keepNull()
    val items: StateFlow<List<ShoppingItem>> = shopping.items().keep(emptyList())
    val history: StateFlow<List<ShoppingItem>> = shopping.history().keep(emptyList())
    val families: StateFlow<List<app.mizan.core.data.FamilyHead>> = family.families.keep(emptyList())

    private fun <T : Any> kotlinx.coroutines.flow.Flow<T>.keepNull(): StateFlow<T?> = (this as kotlinx.coroutines.flow.Flow<T?>).keep(null)

    fun saveList(l: ShoppingList, done: (Long) -> Unit) { var id = 0L; work({ done(id) }) { id = shopping.saveList(l) } }
    fun deleteList(l: ShoppingList, done: () -> Unit) = work(done) { shopping.deleteList(l.id); Messages.show("Deleted") }
    fun saveItem(i: ShoppingItem, done: () -> Unit = {}) = work(done) { shopping.saveItem(i) }
    fun tick(i: ShoppingItem) = work { shopping.saveItem(i.copy(checked = !i.checked)) }
    fun favorite(i: ShoppingItem) = work { shopping.setFavorite(i.name, !i.favorite) }
    fun deleteItem(i: ShoppingItem) = work { shopping.deleteItem(i.id); Messages.show("Deleted", undo = { shopping.saveItem(i.copy(id = 0, sharedId = null)) }) }

    /** "2 kg tomatoes, bread" adds two things. A name bought before brings its unit, price and category along. */
    fun add(text: String, list: ShoppingList) = work {
        val said = ShoppingParser.parse(text, emptyList(), force = true) ?: throw LedgerException("Write what you need, for example: 2 kg tomatoes, bread")
        val known = Shopping.frequent(history.value, limit = Int.MAX_VALUE).associateBy { it.name.lowercase() }
        for (i in said.items) {
            val k = known[i.name.lowercase()]
            val unit = i.unit?.let(ShoppingUnit::valueOf) ?: k?.unit ?: ShoppingUnit.PIECE
            shopping.saveItem(ShoppingItem(listId = list.id, name = i.name, quantity = i.quantity, unit = unit, price = k?.price?.takeIf { k.unit == unit }, categoryId = k?.categoryId, favorite = k?.favorite ?: false))
        }
    }
    fun addAgain(x: FrequentItem, list: ShoppingList) = work { shopping.saveItem(ShoppingItem(listId = list.id, name = x.name, quantity = x.quantity, unit = x.unit, price = x.price, categoryId = x.categoryId, favorite = x.favorite)) }

    /** [paid] is in the account's currency. With [lines] every item with a price becomes an entry of its own. */
    fun finish(list: ShoppingList, items: List<ShoppingItem>, accountId: Long, paid: Long, lines: Boolean, shareWithFamily: Boolean, note: String, done: () -> Unit) = work(done) {
        val s = store.current()
        val currency = s.account(accountId)?.currency ?: throw LedgerException("Choose an account.")
        val toBase = s.context.toBase
        // Prices are estimates in the main currency, so they are weighed in the currency that was paid.
        val one = toBase(accountId, UNIT)
        val cost: (ShoppingItem) -> Long? = { i -> i.cost?.let { c -> if (currency == s.settings.baseCurrency || one <= 0) c else app.mizan.core.math.MoneyMath.mulDiv(c, UNIT, one) } }
        val drafts: List<EntryDraft> = if (lines) Shopping.toLineExpenses(list, items, accountId, s.today, Clock.now(), note, cost) else listOf(Shopping.toExpense(list, items, paid, accountId, s.today, Clock.now(), note, cost))
        if (drafts.isEmpty()) throw LedgerException("Enter an amount above zero.")
        val ids = items.map { it.id }.toSet()
        val saved = shopping.checkOut(ids, drafts, s.today)
        if (shareWithFamily) share(list, drafts, currency, s)
        app.mizan.budget.platform.Diagnostics.event(app.mizan.core.domain.TelemetryEvent.SHOPPING_DONE)
        Messages.show("Shopping saved as an expense", undo = { ledger.trashTransactions(saved); shopping.unfinish(ids) })
    }

    private suspend fun share(list: ShoppingList, drafts: List<EntryDraft>, currency: String, s: FinanceState) {
        val home = families.value.let { l -> l.firstOrNull { it.id == list.familyId } ?: l.firstOrNull { it.open } } ?: return
        val to = Currencies.of(home.currency); val me = family.me(home.id)
        for (d in drafts) {
            val base = s.context.toBase(d.accountId, d.amount)
            val amount = if (to.code == currency) d.amount else if (to.code == s.settings.baseCurrency) base else throw LedgerException("Add an exchange rate for this currency first.")
            val c = s.category(d.categoryId ?: list.categoryId)
            val top = c?.parentId?.let(s::category) ?: c
            family.add(FamilyOp.ENTRY, FamilyPrivacy.share(amount, FamilyKind.EXPENSE, d.date, top?.name.orEmpty(), if (c != top) c?.name.orEmpty() else "", list.name, me, ownMoney = true), home.id)
        }
    }

    private companion object { const val UNIT = 1_000_000L }
}

@Composable
fun ShoppingListsScreen(s: FinanceState, vm: ShoppingViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val lists by vm.lists.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ShoppingList?>(null) }
    Screen(t("Shopping lists"), onBack, help = HelpPage.SHOPPING, add = AddAction("New list", "add_list") { editing = ShoppingList(name = "") }) { inner ->
        ScreenList(inner) {
            val shown = lists ?: return@ScreenList
            if (shown.isEmpty()) item { EmptyState(Icons.Rounded.ShoppingBasket, t("Plan it before you pay for it"), t("Write a list for the bazaar or the supermarket, see what it will cost, and turn it into an expense when you are done.")) }
            shown.forEach { l ->
                item(key = l.id) {
                    val mine = items.filter { it.listId == l.id }
                    val total = Shopping.totals(mine)
                    SectionCard(onClick = { go("list/${l.id}") }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(l.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            if (total.all > 0) Text(f.money(total.all), style = MaterialTheme.typography.titleSmall)
                        }
                        Hint(listOfNotNull(if (mine.isEmpty()) t("Empty") else t("%1 of %2 ticked", f.digits("${mine.count { it.checked }}"), f.digits("${mine.size}")), if (l.familyId != null) t("Shared with the family") else null).joinToString(" · "))
                    }
                }
            }
        }
    }
    editing?.let { l -> ListForm(l, s, vm, { editing = null }) { id -> editing = null; go("list/$id") } }
}

@Composable
private fun ListForm(l: ShoppingList, s: FinanceState, vm: ShoppingViewModel, onDismiss: () -> Unit, onSaved: (Long) -> Unit) {
    val f = fmt
    val families by vm.families.collectAsStateWithLifecycle()
    val open = families.filter { FamilyRepository.can(it.role, FamilyAction.MANAGE_LISTS) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    val chosen = open.firstOrNull { it.id == target } ?: open.firstOrNull { it.open } ?: open.firstOrNull()
    var name by rememberSaveable { mutableStateOf(l.name) }
    var category by rememberSaveable { mutableStateOf(l.categoryId) }
    var shared by rememberSaveable { mutableStateOf(l.familyId != null) }
    var deleting by remember { mutableStateOf(false) }
    val categories = QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE)
    FormSheet(if (l.id == 0L) t("New list") else t("Edit list"), onDismiss, t("Save"), name.isNotBlank(), { vm.saveList(l.copy(name = name, categoryId = category, familyId = l.familyId ?: if (shared) chosen?.id else null, createdAt = l.createdAt), onSaved) }, if (l.id == 0L) null else ({ deleting = true })) {
        TextBox(name, { name = it }, t("Name"))
        if (l.id == 0L) Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Weekly bazaar", "Supermarket", "Household", "Trip").forEach { x -> f.t(x).let { v -> Chip(v) { name = v } } } }
        CategoryBox(s, categories, s.category(category), label = t("Paid from this category"), none = t("Uncategorized")) { category = it?.id }
        if (l.id == 0L && chosen != null) SwitchRow(t("Share with family"), shared, t("Everyone in the family sees this list and can tick things off")) { shared = it }
        if (l.id == 0L && shared && open.size > 1) ChoiceChips(open, chosen, { it.name }) { target = it.id }
    }
    if (deleting) ConfirmDialog(t("Delete this list?"), t("What you bought from it stays in the history."), t("Delete"), { deleting = false }, danger = true) { vm.deleteList(l) { onSaved(0) } }
}

@Composable
fun ShoppingListScreen(id: Long, s: FinanceState, vm: ShoppingViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val lists by vm.lists.collectAsStateWithLifecycle()
    val all by vm.items.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val families by vm.families.collectAsStateWithLifecycle()
    val list = lists?.firstOrNull { it.id == id }
    // The family the list belongs to, or the one that is open.
    val home = families.firstOrNull { it.id == list?.familyId } ?: families.firstOrNull { it.open }
    var text by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<ShoppingItem?>(null) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var finishing by rememberSaveable { mutableStateOf(false) }
    val items = remember(all, list?.sort) { Shopping.sorted(all.filter { it.listId == id }, list?.sort ?: ShoppingSort.UNCHECKED_FIRST) { c -> s.category(c ?: list?.categoryId)?.let { f.t(it.name) }.orEmpty() } }
    val prices = remember(history) { Prices.index(history) }
    val manage = list?.familyId == null || FamilyRepository.can(home?.role, FamilyAction.MANAGE_LISTS)

    Screen(
        list?.name.orEmpty(), onBack, help = HelpPage.SHOPPING,
        actions = {
            IconButton({ list?.let { share(context, it, items, f) } }) { Icon(Icons.Rounded.Share, t("Share list")) }
            if (manage) IconButton({ settings = true }) { Icon(Icons.Rounded.Edit, t("Edit list")) }
        },
    ) { inner ->
        if (list != null) ScreenList(inner) {
            if (manage) item(key = "add") {
                val open = items.map { it.name.lowercase() }.toSet()
                val again = remember(history, text, open) { Shopping.frequent(history, ShoppingParser.parse(text, emptyList(), force = true)?.items?.lastOrNull()?.name.orEmpty(), 24).filter { it.name.lowercase() !in open }.take(12) }
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextBox(text, { text = it }, t("Add, for example: 2 kg tomatoes, bread"), Modifier.weight(1f).testTag("add_item"))
                        IconButton({ vm.add(text, list); text = "" }, Modifier.testTag("add_item_button"), enabled = text.isNotBlank()) { Icon(Icons.Rounded.Add, t("Add to list")) }
                    }
                    if (again.isNotEmpty()) { VSpace(8.dp); Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { again.forEach { x -> Chip(x.name, icon = if (x.favorite) Icons.Rounded.Star else null) { vm.addAgain(x, list); text = "" } } } }
                }
            }
            if (manage) item(key = "shelves") { Shelves(items.map { it.name.lowercase() }.toSet(), items.isEmpty()) { vm.add(it, list) } }
            if (items.isNotEmpty()) item(key = "total") { TotalCard(list, items, s) }
            if (items.size > 1) item(key = "sort") { ChoiceChips(ShoppingSort.entries.toList(), list.sort, { f.t(when (it) { ShoppingSort.UNCHECKED_FIRST -> "Open first"; ShoppingSort.CATEGORY -> "By category"; ShoppingSort.NAME -> "A to Z"; ShoppingSort.PRIORITY -> "Urgent first" }) }) { v -> vm.saveList(list.copy(sort = v)) {} } }
            items.forEach { i ->
                item(key = i.id, contentType = "item") {
                    val spoken = f.t("Tick %1", i.name)
                    ListRow(
                        i.name, Modifier.animateItem(),
                        subtitle = listOfNotNull(if (i.quantity != 1_000L || i.unit != ShoppingUnit.PIECE) f.digits(Shopping.quantity(i.quantity)) + " " + f.t(i.unit.key) else null, i.categoryId?.let(s::category)?.let { f.t(it.name) }, i.note.ifBlank { null }, priceNote(i, prices, f)).joinToString(" · "),
                        onClick = if (manage) ({ editing = i }) else null,
                        leading = { Checkbox(i.checked, { vm.tick(i) }, Modifier.semantics { contentDescription = spoken }) },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (i.urgent) Icon(Icons.Rounded.PriorityHigh, t("Urgent"), tint = moneyColors.warning)
                                i.cost?.let { Text(f.money(it), style = MaterialTheme.typography.titleSmall, textDecoration = if (i.checked) TextDecoration.LineThrough else null) }
                                IconButton({ vm.favorite(i) }) { Icon(if (i.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (i.favorite) t("Remove from favorites") else t("Add to favorites")) }
                            }
                        },
                        titleColor = if (i.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (items.isNotEmpty() && manage) item(key = "finish") { Button({ finishing = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("finish_shopping")) { Text(t("Finish shopping")) } }
        }
    }
    if (list != null && settings) ListForm(list, s, vm, { settings = false }) { saved -> settings = false; if (saved == 0L) onBack() }
    editing?.let { i -> ItemForm(i, s, vm, prices) { editing = null } }
    if (list != null && finishing) FinishForm(list, items, s, vm, home, { finishing = false }) { finishing = false }
}

/** "25% more than on 12/12", or nothing when the price has not changed. */
/** What most lists hold, shelf by shelf. One tap puts it on the list. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Shelves(there: Set<String>, first: Boolean, onAdd: (String) -> Unit) {
    val f = fmt
    // Open on an empty list. Once something is on it, the list itself matters more, unless a shelf was tapped.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val shelf = (chosen ?: if (first) "Vegetables" else null)?.ifEmpty { null }
    SectionCard {
        CardTitle(t("Add without typing"))
        ChoiceChips(app.mizan.core.domain.Presets.bazaar.map { it.first }, shelf, { f.t(it) }) { chosen = if (shelf == it) "" else it }
        app.mizan.core.domain.Presets.bazaar.firstOrNull { it.first == shelf }?.second?.filter { f.t(it).lowercase() !in there }?.let { l ->
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { l.forEach { n -> Chip(f.t(n), modifier = Modifier.testTag("shelf_$n")) { chosen = shelf; onAdd(f.t(n)) } } }
        }
    }
}

/** How the price of one thing moved, and where it cost least. */
@Composable
private fun PriceTrailRow(name: String, unit: ShoppingUnit, history: List<ShoppingItem>, lists: List<ShoppingList>, s: FinanceState) {
    val f = fmt
    val x = remember(name, unit, history, lists) { app.mizan.core.domain.PriceTrail.of(name, unit, history, lists.associate { it.id to it.name }, s.today) }
    if (x.points.size > 1) {
        val a = x.points.first(); val b = x.points.last()
        val change = x.changeBps
        Text(f.money(a.price) + " → " + f.money(b.price) + (change?.takeIf { it != 0L }?.let { " · " + f.percent(it, signed = true) } ?: "") + " · " + t("since %1", f.date(a.date)), Modifier.testTag("price_trail"), style = MaterialTheme.typography.bodyMedium)
        app.mizan.budget.ui.TrendChart(x.points.takeLast(12).map { it.price }.let { l -> kotlinx.collections.immutable.persistentListOf<Long>().addAll(l) }, f.date(x.points.takeLast(12).first().date), f.date(b.date), height = 64.dp)
    }
    x.best?.let { p -> Chip(t("Cheapest at %1", p), selected = true, icon = Icons.Rounded.Storefront, modifier = Modifier.testTag("best_shop")) { } }
}

private fun priceNote(i: ShoppingItem, prices: Map<String, PriceMemory>, f: Formatter): String? {
    val memory = prices[Prices.key(i.name, i.unit)] ?: return null
    val now = i.price ?: return f.t("Last time: %1 on %2", f.money(memory.last.price), f.date(memory.last.date))
    val change = memory.change(now)?.takeIf { it != 0L } ?: return null
    return if (change > 0) f.t("%1 more than on %2", f.percent(change), f.date(memory.last.date)) else f.t("%1 less than on %2", f.percent(-change), f.date(memory.last.date))
}

@Composable
private fun TotalCard(list: ShoppingList, items: List<ShoppingItem>, s: FinanceState) {
    val f = fmt
    val total = Shopping.totals(items)
    SectionCard {
        Text(t("Estimated total"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BigMoney(total.all, Modifier.testTag("list_total"))
        Hint(t("%1 ticked · %2 still open", f.money(total.checked), f.money(total.open)) + if (total.withoutPrice > 0) " · " + t("%1 without a price", f.digits("${total.withoutPrice}")) else "")
        VSpace(8.dp)
        // The buckets first; a category without one falls back to its budget limit.
        fun source(c: Long?): Long? = s.bucketOf(c)?.categoryId ?: c?.let { id -> (listOf(id) + listOfNotNull(s.category(id)?.parentId)).firstOrNull { x -> s.context.budgets.any { it.budget.categoryIds == listOf(x) } } }
        fun left(id: Long): Long? = s.buckets[id]?.remaining ?: s.context.budgets.firstOrNull { it.budget.categoryIds == listOf(id) }?.status?.remaining
        Shopping.checks(list, items, ::source, ::left).forEach { c ->
            val name = s.category(c.categoryId)?.let { f.t(it.name) }.orEmpty()
            Text(
                if (c.left >= 0) t("%1: %2 available, %3 left after this", name, f.money(c.available), f.money(c.left)) else t("%1: %2 available, this list is %3 over", name, f.money(c.available), f.money(-c.left)),
                style = MaterialTheme.typography.bodyMedium, color = if (c.left >= 0) moneyColors.income else moneyColors.expense, modifier = Modifier.testTag("list_check"),
            )
        }
    }
}

@Composable
private fun ItemForm(i: ShoppingItem, s: FinanceState, vm: ShoppingViewModel, prices: Map<String, PriceMemory>, onDismiss: () -> Unit) {
    val history by vm.history.collectAsStateWithLifecycle(); val lists by vm.lists.collectAsStateWithLifecycle()
    val f = fmt
    var name by rememberSaveable { mutableStateOf(i.name) }
    var quantity by rememberSaveable { mutableStateOf(Shopping.quantity(i.quantity)) }
    var unit by rememberSaveable { mutableStateOf(i.unit) }
    var price by rememberSaveable { mutableStateOf(i.price) }
    var category by rememberSaveable { mutableStateOf(i.categoryId) }
    var urgent by rememberSaveable { mutableStateOf(i.urgent) }
    var note by rememberSaveable { mutableStateOf(i.note) }
    val amount = AmountParser.parse(quantity, 3)?.takeIf { it > 0 }
    FormSheet(t("Edit item"), onDismiss, t("Save"), name.isNotBlank() && amount != null, { vm.saveItem(i.copy(name = name, quantity = amount ?: 1_000, unit = unit, price = price?.takeIf { it > 0 }, categoryId = category, urgent = urgent, note = note), onDismiss) }, { vm.deleteItem(i); onDismiss() }) {
        TextBox(name, { name = it }, t("Name"))
        TextBox(quantity, { quantity = it }, t("Quantity"), keyboard = KeyboardType.Decimal, error = if (amount == null) t("Enter an amount above zero.") else null)
        ChoiceChips(ShoppingUnit.entries.toList(), unit, { f.t(it.key) }) { unit = it }
        AmountBox(price, { price = it }, t("Price of one (%1)", f.t(unit.key)), s.settings.baseCurrency)
        price?.let { app.mizan.core.math.SmallNotes.thousands(it, s.settings.baseCurrency) }?.let { Hint(t("Did you mean %1?", f.money(it, reveal = true))) }
        prices[Prices.key(name, unit)]?.let { m ->
            Hint(t("Last time: %1 on %2", f.money(m.last.price), f.date(m.last.date)), Modifier.testTag("last_price"))
            PriceTrailRow(name, unit, history, lists.orEmpty(), s)
            if (m.times > 1) Hint(t("Between %1 and %2 in %3 purchases", f.money(m.lowest.price), f.money(m.highest.price), f.digits("${m.times}")))
        }
        if (amount != null) price?.takeIf { it > 0 }?.let { Hint(t("Together: %1", f.money(app.mizan.core.math.MoneyMath.mulDiv(it, amount, 1_000)))) }
        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(category), none = t("Same as the list")) { category = it?.id }
        TextBox(note, { note = it }, t("Note"))
        SwitchRow(t("Urgent"), urgent) { urgent = it }
    }
}

@Composable
private fun FinishForm(list: ShoppingList, items: List<ShoppingItem>, s: FinanceState, vm: ShoppingViewModel, home: app.mizan.core.data.FamilyHead?, onDismiss: () -> Unit, onDone: () -> Unit) {
    val f = fmt
    val bought = items.filter { it.checked }.ifEmpty { items }
    val accounts = s.activeAccounts.filter { !it.type.liability }
    var account by rememberSaveable { mutableStateOf(accounts.firstOrNull { it.pinned }?.id ?: accounts.firstOrNull { it.currency == s.settings.baseCurrency }?.id ?: accounts.firstOrNull()?.id) }
    var lines by rememberSaveable { mutableStateOf(false) }
    var share by rememberSaveable { mutableStateOf(list.familyId != null) }
    var note by rememberSaveable { mutableStateOf("") }
    val currency = s.account(account)?.currency ?: s.settings.baseCurrency
    val estimate = Shopping.totals(bought).all
    var paid by rememberSaveable(currency) { mutableStateOf<Long?>(estimate.takeIf { it > 0 && currency == s.settings.baseCurrency }) }
    val ready = account != null && if (lines) estimate > 0 else (paid ?: 0) > 0
    FormSheet(t("Finish shopping"), onDismiss, t("Save expense"), ready, { vm.finish(list, bought, account!!, paid ?: 0, lines, share, note, onDone) }) {
        Hint(if (items.any { it.checked }) t("%1 ticked items leave the list. The rest stays.", f.digits("${bought.size}")) else t("Nothing is ticked, so everything on the list counts as bought."))
        ChoiceChips(listOf(false, true), lines, { f.t(if (it) "One entry per item" else "One total") }) { lines = it }
        if (lines) Hint(t("Items without a price are not booked. Total: %1", f.money(estimate))) else AmountBox(paid, { paid = it }, t("Amount paid"), currency)
        Picker(t("Account"), accounts, s.account(account), { "${it.name} · ${it.currency}" }) { account = it?.id }
        app.mizan.budget.ui.TextBox(note, { note = it.take(300) }, t("Note (optional)"))
        // Shows where the money comes from before it is taken.
        bought.groupBy { it.categoryId ?: list.categoryId }.keys.forEach { c ->
            val name = s.category(c)?.let { f.t(it.name) } ?: t("Uncategorized")
            val b = s.bucketOf(c)
            Hint(if (b != null) t("%1: taken from a bucket with %2 left", name, f.money(b.remaining)) else t("Booked under %1", name))
        }
        if (FamilyRepository.can(home?.role, FamilyAction.ADD_EXPENSE)) SwitchRow(t("Share with family"), share, t("Paid with my own money")) { share = it }
    }
}

private fun share(context: Context, list: ShoppingList, items: List<ShoppingItem>, f: Formatter) {
    val text = Shopping.shareText(list, items, { f.t(it.key) })
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), list.name))
}
