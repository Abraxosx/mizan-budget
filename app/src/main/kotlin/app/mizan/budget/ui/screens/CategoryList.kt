package app.mizan.budget.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.Motion
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.fullName
import app.mizan.budget.ui.t
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.domain.StarterCategory
import app.mizan.core.math.Bucket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel

/** One field that drops down every category; a category in turn drops down its subcategories. [none] is offered as the first row. */
@Composable
fun CategoryBox(s: FinanceState, options: List<Category>, selected: Category?, modifier: Modifier = Modifier, label: String = t("Category"), none: String? = null, onSelect: (Category?) -> Unit) {
    val f = fmt
    var open by rememberSaveable { mutableStateOf(false) }
    Surface({ open = true }, modifier.fillMaxWidth().testTag("category_box").semantics { role = Role.DropdownList }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.heightIn(min = 60.dp).padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryDot(selected?.icon, selected?.color ?: 0, size = 38.dp, id = selected?.id)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(selected?.let { s.fullName(it, f) } ?: none ?: t("Choose a category"), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            selected?.let { s.buckets[it.id] }?.let { Text(f.money(it.remaining), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Icon(Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (open) CategorySheet(s, options, selected, label, none, { open = false }) { open = false; onSelect(it) }
}

/** Changes to the list of categories from wherever one is being chosen. */
class CategoryViewModel(private val ledger: RoomLedgerRepository) : MizanViewModel() {
    fun create(name: String, parent: Category?, kind: CategoryKind, place: Int, done: (Category) -> Unit) = work {
        val c = Category(parentId = parent?.id, name = name.trim(), kind = parent?.kind ?: kind, bucket = parent?.bucket ?: Bucket.WANTS, icon = parent?.icon ?: "category", color = parent?.color ?: AccountColors[place % AccountColors.size], sortOrder = place)
        val id = ledger.saveCategory(c)
        withContext(Dispatchers.Main) { done(c.copy(id = id)) }
    }

    fun show(changes: Map<Long, Boolean>, done: () -> Unit) = work(done) {
        changes.forEach { (id, visible) -> ledger.setCategoryArchived(id, !visible) }
        if (changes.isNotEmpty()) Messages.show("Categories changed", undo = { changes.forEach { (id, visible) -> ledger.setCategoryArchived(id, visible) } })
    }
}

/** The main categories with a tick. What is unticked stays in old entries and is out of the way everywhere else. */
@Composable
private fun HideCategories(s: FinanceState, kinds: Set<CategoryKind>, vm: CategoryViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val tops = remember(s.categories) { s.categories.filter { it.parentId == null && it.kind in kinds }.sortedBy { it.sortOrder } }
    val used = remember(s.transactions, s.context.budgets) {
        buildSet { s.transactions.forEach { x -> (listOf(x.categoryId) + x.splits.map { it.categoryId }).forEach { id -> s.category(id)?.let { add(it.parentId ?: it.id) } } }; s.context.budgets.forEach { b -> b.budget.categoryIds.forEach { id -> s.category(id)?.let { add(it.parentId ?: it.id) } } }; s.context.recurring.forEach { r -> s.category(r.categoryId)?.let { add(it.parentId ?: it.id) } } }
    }
    var off by remember { mutableStateOf(tops.filter { it.archived }.map { it.id }.toSet()) }
    val before = remember { tops.filter { it.archived }.map { it.id }.toSet() }
    FormSheet(t("Choose what you see"), onDismiss, t("Save"), off.size < tops.size, { vm.show(tops.filter { (it.id in off) != (it.id in before) }.associate { it.id to (it.id !in off) }, onDismiss) }) {
        Hint(t("Hidden categories keep their old entries, and you can bring them back here."))
        val idle = tops.filter { it.id !in used && it.id !in off }
        if (idle.isNotEmpty() && idle.size < tops.size) OutlinedButton({ off = off + idle.map { it.id } }, Modifier.testTag("hide_unused")) { Text(t("Hide all %1 without entries", f.digits("${idle.size}"))) }
        tops.forEach { c ->
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).testTag("show_${c.name}").toggleable(c.id !in off, role = Role.Checkbox) { off = if (it) off - c.id else off + c.id }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.Checkbox(c.id !in off, null)
                CategoryDot(c.icon, c.color, size = 32.dp, id = c.id)
                Text(f.t(c.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategorySheet(s: FinanceState, options: List<Category>, selected: Category?, label: String, none: String?, onDismiss: () -> Unit, onSelect: (Category?) -> Unit) {
    val f = fmt
    val used = remember(s.transactions, s.categories) { QuickAddViewModel.usage(s) }
    val ids = remember(options) { options.map { it.id }.toSet() }
    val inside = remember(options, used) { options.filter { it.parentId in ids }.groupBy { it.parentId }.mapValues { (_, l) -> l.sortedByDescending { used[it.id] ?: 0 } } }
    // A subcategory whose category is not offered still has to be reachable.
    val tops = remember(options, used) { options.filter { it.parentId !in ids }.sortedWith(compareBy<Category> { it.kind }.thenByDescending { it.pinned }.thenByDescending { used[it.id] ?: 0 }) }
    var opened by rememberSaveable { mutableStateOf(selected?.let { it.parentId ?: it.id }) }
    var word by rememberSaveable { mutableStateOf("") }
    val wanted = KnowledgeBase.fold(word.trim().lowercase())
    val found = remember(wanted, options) { if (wanted.isEmpty()) emptyList() else options.filter { KnowledgeBase.fold(f.t(it.name).lowercase()).contains(wanted) || it.name.lowercase().contains(wanted) } }
    val vm = koinViewModel<CategoryViewModel>()
    var hiding by rememberSaveable { mutableStateOf(false) }
    val kind = options.firstOrNull()?.kind ?: CategoryKind.EXPENSE
    fun create(parent: Category?) = vm.create(word, parent, kind, s.categories.size, onSelect)
    val list = rememberLazyListState(maxOf(0, tops.indexOfFirst { it.id == opened }))
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface, contentWindowInsets = { WindowInsets.statusBars }) {
        // As tall as it can be from the start, so nothing jumps when a category opens.
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.92f).semantics { testTagsAsResourceId = true }) {
            Column {
                Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onDismiss) { Icon(Icons.Rounded.Close, t("Close")) }
                }
                TextBox(word, { word = it }, t("Search or type a new category"), Modifier.padding(horizontal = 16.dp).testTag("category_search"))
                LazyColumn(Modifier.weight(1f).testTag("category_list"), list, PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 40.dp)) {
                    if (wanted.isNotEmpty()) {
                        items(found, { "found${it.id}" }) { c -> PickRow(s, c, s.fullName(c, f), c.id == selected?.id, Modifier.testTag("pick_${c.name}")) { onSelect(c) } }
                        // What is not there yet is one tap away, on its own or inside the category that fits.
                        if (found.none { f.t(it.name).equals(word.trim(), true) }) {
                            item(key = "create") { NewRow(t("Add “%1” as a category", word.trim()), Modifier.testTag("create_category")) { create(null) } }
                            (found.map { s.category(it.parentId) ?: it } + listOfNotNull(tops.firstOrNull { it.id == opened })).distinctBy { it.id }.take(3).forEach { p -> item(key = "in${p.id}") { NewRow(t("Add “%1” under %2", word.trim(), f.t(p.name)), Modifier.testTag("create_in_${p.name}")) { create(p) } } }
                        }
                    } else {
                        if (none != null) item(key = "none") { PickRow(s, null, none, selected == null, Modifier.testTag("pick_none")) { onSelect(null) } }
                        for (c in tops) {
                            val children = inside[c.id].orEmpty()
                            if (children.isEmpty()) item(key = c.id) { PickRow(s, c, f.t(c.name), c.id == selected?.id, Modifier.testTag("pick_${c.name}")) { onSelect(c) } }
                            else {
                                val isOpen = opened == c.id
                                item(key = c.id) {
                                    HeadRow(f.t(c.name), c.icon, c.color, children.size, isOpen, selected?.parentId == c.id || selected?.id == c.id, Modifier.testTag("pick_${c.name}"), s.buckets[c.id]?.let { f.money(it.remaining) }) { opened = if (isOpen) null else c.id }
                                }
                                if (isOpen) {
                                    item(key = "all${c.id}") { PickRow(s, c, t("%1 in general", f.t(c.name)), c.id == selected?.id, Modifier.animateItem().testTag("general_${c.name}"), INSET) { onSelect(c) } }
                                    items(children, { it.id }) { x -> PickRow(s, x, f.t(x.name), x.id == selected?.id, Modifier.animateItem().testTag("pick_${x.name}"), INSET) { onSelect(x) } }
                                }
                            }
                        }
                        item(key = "hide") { TextButton({ hiding = true }, Modifier.padding(top = 8.dp).testTag("hide_categories")) { Text(t("Hide categories you do not use")) } }
                    }
                }
            }
        }
    }
    if (hiding) HideCategories(s, options.map { it.kind }.toSet(), vm) { hiding = false }
}

@Composable
private fun NewRow(text: String, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary) }
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
}

private val INSET = 20.dp

@Composable
private fun PickRow(s: FinanceState, c: Category?, name: String, chosen: Boolean, modifier: Modifier, inset: Dp = 0.dp, onClick: () -> Unit) {
    val f = fmt
    Row(
        modifier.fillMaxWidth().padding(start = inset).clip(MaterialTheme.shapes.medium).background(if (chosen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).semantics { selected = chosen }.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryDot(c?.icon, c?.color ?: 0, size = if (inset > 0.dp) 32.dp else 38.dp, id = c?.id)
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        c?.let { s.buckets[it.id] }?.let { Text(f.money(it.remaining), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (chosen) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** A category that opens and closes. [box] takes the place of the icon where categories are ticked. */
@Composable
private fun HeadRow(name: String, icon: String, color: Int, count: Int, open: Boolean, chosen: Boolean, modifier: Modifier, left: String? = null, box: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val f = fmt
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.settle(), label = "arrow")
    val spoken = t("%1 subcategories", f.digits("$count"))
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (chosen && !open) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(role = Role.DropdownList, onClick = onClick).semantics { if (open) collapse { onClick(); true } else expand { onClick(); true } }.heightIn(min = 52.dp).padding(start = if (box == null) 12.dp else 0.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (box == null) 12.dp else 8.dp),
    ) {
        box?.invoke()
        CategoryDot(icon, color, size = 38.dp)
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (left != null) Text(left, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (count > 0) {
            Text(f.digits("$count"), Modifier.semantics { contentDescription = spoken }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(24.dp).rotate(turn), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * The ready-made categories of the first start, each with a list of its subcategories to drop down. [skipped] holds
 * what is left out: "Vehicle" for all of it, "Vehicle/Fuel" for one part.
 */
@Composable
fun StarterChoice(categories: List<StarterCategory>, skipped: List<String>, onChange: (List<String>) -> Unit) {
    val f = fmt
    var opened by rememberSaveable { mutableStateOf("") }
    Column {
        categories.forEach { c ->
            val keys = c.children.map { c.name + "/" + it.name }
            val off = c.name in skipped
            val missing = keys.count { it in skipped }
            val open = opened == c.name && keys.isNotEmpty()
            fun whole() = onChange(if (off || missing > 0) skipped - c.name - keys.toSet() else skipped + c.name)
            HeadRow(
                f.t(c.name), c.icon, c.color, keys.size, open, false, Modifier.testTag("starter_${c.name}"),
                box = { TriStateCheckbox(if (off) ToggleableState.Off else if (missing > 0) ToggleableState.Indeterminate else ToggleableState.On, { whole() }, Modifier.testTag("take_${c.name}").semantics { contentDescription = f.t(c.name) }) },
            ) { if (keys.isEmpty()) whole() else opened = if (open) "" else c.name }
            if (open) c.children.forEachIndexed { i, x ->
                val on = !off && keys[i] !in skipped
                Row(
                    Modifier.fillMaxWidth().padding(start = INSET).clip(MaterialTheme.shapes.medium).testTag("take_${x.name}").toggleable(on, role = Role.Checkbox) {
                        // The first part of a category that was left out brings back the category, but not its other parts.
                        onChange(if (off) skipped - c.name - keys.toSet() + (keys - keys[i]) else if (on) skipped + keys[i] else skipped - keys[i])
                    }.heightIn(min = 48.dp).padding(end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.Checkbox(on, null) }
                    CategoryDot(x.icon, c.color, size = 32.dp)
                    Text(f.t(x.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
