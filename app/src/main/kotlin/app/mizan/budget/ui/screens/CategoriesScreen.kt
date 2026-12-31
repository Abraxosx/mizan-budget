package app.mizan.budget.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.fillMaxWidth
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LinkButton
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moved
import app.mizan.budget.ui.rememberReorderState
import app.mizan.budget.ui.reorderHandle
import app.mizan.budget.ui.reorderItem
import app.mizan.budget.ui.t
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.HiddenCategories
import app.mizan.core.domain.HiddenGroup
import app.mizan.core.domain.ReadyCategories
import org.koin.androidx.compose.koinViewModel

/** What the categories are: their names, looks, order, and which of them are seen. What may be spent in them is on the Limits page. */
@Composable
fun CategoriesScreen(s: FinanceState, plan: PlanViewModel, onBack: (() -> Unit)?, go: (String) -> Unit) {
    val f = fmt
    val vm = koinViewModel<CategoryViewModel>()
    var library by rememberSaveable { mutableStateOf(false) }
    if (library) { androidx.activity.compose.BackHandler { library = false }; CategoryLibraryScreen(s) { library = false }; return }
    var kind by rememberSaveable { mutableStateOf(CategoryKind.EXPENSE) }
    var editing by remember { mutableStateOf<Category?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf(listOf<Long>()) }
    val tops = remember(s.categories, kind) { s.categories.filter { it.kind == kind && it.parentId == null && !it.archived } }
    val hidden = remember(s.categories, kind) { HiddenCategories.groups(s.categories, kind) }
    val inside = remember(s.categories) { s.categories.filter { it.parentId != null && !it.archived }.groupBy { it.parentId } }
    val byId = remember(tops) { tops.associateBy { it.id } }
    val fresh = Category(name = "", kind = kind, color = AccountColors[s.categories.size % AccountColors.size], sortOrder = s.categories.size)
    var draft by remember { mutableStateOf<List<Long>?>(null) }
    val order = draft?.filter { it in byId }?.takeIf { it.size == tops.size } ?: tops.map { it.id }
    LaunchedEffect(tops) { draft = null }
    val reorder = rememberReorderState(rememberLazyListState(), canMove = { it is Long }, onMove = { a, b -> draft = order.moved(a as Long, b as Long) }, onDrop = { draft?.let { if (it != tops.map { x -> x.id }) vm.order(it) } })

    Screen(t("Categories"), onBack, help = HelpPage.BUDGETS, add = AddAction("Add category", "add_category") { editing = fresh }) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = inner.calculateBottomPadding()), state = reorder.list, listModifier = Modifier.testTag("categories_list")) {
            item(key = "kind", contentType = "kind") { ChoiceChips(CategoryKind.entries.toList(), kind, { f.t(if (it == CategoryKind.EXPENSE) "Expense" else "Income") }) { kind = it } }
            item(key = "library") {
                SectionCard {
                    NavRow(t("Ready categories"), Icons.Rounded.LibraryAdd, t("%1 categories with %2 subcategories. Tick what you want in your list.", f.digits("${ReadyCategories.count}"), f.digits("${ReadyCategories.parts}"))) { library = true }
                    Box(Modifier.testTag("choose_seen")) { NavRow(t("Choose what you see"), Icons.Rounded.Visibility, t("Show or hide whole categories, your own ones too")) { choosing = true } }
                    AddAllReady(s)
                }
            }
            item(key = "how") { Hint(t("Tap a category to change its name, icon or color. Drag it by the handle to change the order.")) }
            order.forEachIndexed { i, id ->
                val c = byId.getValue(id)
                item(key = id, contentType = "category") {
                    val held = reorder.dragged == id
                    val place = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.shift; scaleX = 1.02f; scaleY = 1.02f } else Modifier.animateItem()
                    val open = id in opened
                    Box(Modifier.reorderItem(reorder, id).then(place)) {
                        SectionCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.DragHandle, t("Drag to move"), Modifier.reorderHandle(reorder, id).size(44.dp).padding(10.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                CategoryName(c, t("%1 subcategories", f.digits("${inside[id].orEmpty().size}")), Modifier.weight(1f)) { editing = c }
                                IconButton({ opened = if (open) opened - id else opened + id }, Modifier.testTag("open_${c.name}")) { Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, t("Subcategories of %1", f.t(c.name))) }
                            }
                            if (open) {
                                val children = inside[id].orEmpty()
                                children.forEachIndexed { at, x ->
                                    fun shift(by: Int) = vm.order(children.map { it.id }.let { l -> l.moved(l[at], l[at + by]) })
                                    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        CategoryName(x, null, Modifier.weight(1f)) { editing = x }
                                        IconButton({ shift(-1) }, Modifier.testTag("up_${x.name}"), enabled = at > 0) { Icon(Icons.Rounded.KeyboardArrowUp, t("Move up")) }
                                        IconButton({ shift(1) }, enabled = at < children.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, t("Move down")) }
                                        IconButton({ vm.hide(x, true) }, Modifier.testTag("hide_${x.name}")) { Icon(Icons.Rounded.VisibilityOff, t("Hide")) }
                                    }
                                }
                                VSpace(6.dp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Chip(t("Add subcategory"), icon = Icons.Rounded.Add) { editing = fresh.copy(parentId = c.id, icon = c.icon, color = c.color, bucket = c.bucket) }
                                    Chip(t("Hide"), icon = Icons.Rounded.VisibilityOff, modifier = Modifier.testTag("hide_${c.name}")) { vm.hide(c, true) }
                                    if (i > 0) Chip(t("Move up"), icon = Icons.Rounded.KeyboardArrowUp, modifier = Modifier.testTag("up_${c.name}")) { vm.order(order.moved(id, order[i - 1])) }
                                }
                            }
                        }
                    }
                }
            }
            if (hidden.isNotEmpty()) {
                item(key = "hidden") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(t("Hidden categories"), Modifier.weight(1f))
                        if (hidden.size > 1) LinkButton({ vm.restore(hidden) }, Modifier.testTag("restore_everything")) { Text(t("Restore everything")) }
                    }
                }
                hidden.forEach { g -> item(key = "hidden${g.parent.id}", contentType = "hidden") { HiddenRow(g, vm) { editing = it } } }
            }
            if (kind == CategoryKind.EXPENSE) item(key = "limits") { LinkButton({ go("budgets") }, Modifier.testTag("to_limits")) { Text(t("What each may cost is on the Limits page")) } }
        }
    }
    if (choosing) HideCategories(s, CategoryKind.entries.toSet()) { choosing = false }
    editing?.let { c -> androidx.compose.runtime.key(c.id, c.parentId) { CategoryForm(c, s, plan) { editing = null } } }
}

/** A hidden category, or one with hidden parts. One tap brings back all of it; opened, it lets one choose. */
@Composable
private fun HiddenRow(g: HiddenGroup, vm: CategoryViewModel, onEdit: (Category) -> Unit) {
    val f = fmt
    var open by rememberSaveable(g.parent.id) { mutableStateOf(false) }
    var chosen by rememberSaveable(g.parent.id) { mutableStateOf(listOf<Long>()) }
    val name = g.parent.name
    SectionCard(Modifier.testTag("hidden_$name")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryName(g.parent, if (g.whole) t("Hidden with %1 subcategories", f.digits("${g.parts.size}")) else t("%1 hidden subcategories", f.digits("${g.parts.size}")), Modifier.weight(1f)) { onEdit(g.parent) }
            if (g.parts.isNotEmpty()) IconButton({ open = !open }, Modifier.testTag("open_hidden_$name")) { Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, t("Subcategories of %1", f.t(name))) }
        }
        if (open) {
            g.parts.forEach { c ->
                val on = c.id in chosen
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp).clip(MaterialTheme.shapes.medium).testTag("choose_hidden_${c.name}").toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) { chosen = if (it) chosen + c.id else chosen - c.id }.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.Checkbox(on, null) }
                    CategoryDot(c.icon, c.color, size = 30.dp, id = c.id)
                    Text(f.t(c.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
            }
            val some = chosen.filter { id -> g.parts.any { it.id == id } }.toSet()
            if (some.isNotEmpty() || g.whole) androidx.compose.material3.OutlinedButton({ vm.restore(listOf(g), some) }, Modifier.fillMaxWidth().padding(top = 6.dp).testTag("restore_chosen_$name")) {
                Text(if (some.isEmpty()) t("Restore only %1 itself", f.t(name)) else t("Restore the %1 chosen", f.digits("${some.size}")))
            }
        }
        app.mizan.budget.ui.Button({ vm.restore(listOf(g)) }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("unhide_$name")) { Text(if (g.whole && g.parts.isEmpty()) t("Unhide category") else t("Restore all")) }
    }
}

@Composable
private fun CategoryName(c: Category, under: String?, modifier: Modifier, onEdit: () -> Unit) = Row(
    modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Edit category"), onClick = onEdit).testTag("category_${c.name}").heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    CategoryDot(c.icon, c.color, size = if (c.parentId == null) 38.dp else 30.dp, id = c.id)
    Column {
        Text(fmt.t(c.name), style = if (c.parentId == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (under != null) Hint(under)
    }
}
