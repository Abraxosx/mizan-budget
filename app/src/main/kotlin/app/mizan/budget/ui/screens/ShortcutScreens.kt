package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.ScreenPadding
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moved
import app.mizan.budget.ui.rememberReorderState
import app.mizan.budget.ui.reorderHandle
import app.mizan.budget.ui.reorderItem
import app.mizan.budget.ui.t
import app.mizan.budget.ui.toScreenEdges
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.TxType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The guesses for this moment. They are worked out away from the main thread, and again as the day goes on. */
@Composable
fun rememberHabits(s: FinanceState): List<QuickShortcut> {
    val found by produceState(emptyList<QuickShortcut>(), s.transactions, s.allShortcuts, s.accounts, s.categories) {
        while (true) {
            value = withContext(Dispatchers.Default) { s.habits() }
            delay(15 * 60_000L)
        }
    }
    return found
}

/** What a shortcut is about, in one line: category, account and note. */
@Composable
private fun about(x: QuickShortcut, s: FinanceState): String {
    val f = fmt
    return listOfNotNull(
        if (x.type == TxType.TRANSFER) x.goalId?.let { id -> s.context.goals.firstOrNull { it.id == id }?.name } ?: s.account(x.toAccountId)?.name else s.category(x.categoryId)?.let { f.t(it.name) },
        s.account(x.accountId)?.name, x.note.ifBlank { null },
    ).joinToString(" · ")
}

@Composable
private fun amountOf(x: QuickShortcut, s: FinanceState): String? = x.amount?.let { fmt.money(it, x.currency.ifEmpty { s.account(x.accountId)?.currency ?: s.settings.baseCurrency }, reveal = true) }

/** One tap writes it down, holding it shows what else can be done. */
@Composable
private fun ShortcutChip(x: QuickShortcut, s: FinanceState, compact: Boolean, onMore: () -> Unit, onTap: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val amount = amountOf(x, s)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier.combinedClickable(onLongClickLabel = t("More"), onLongClick = onMore, onClickLabel = t("Save")) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onTap() }
                .testTag("shortcut_${x.name}").heightIn(min = 48.dp).padding(horizontal = if (compact) 12.dp else 14.dp, vertical = if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(if (x.type == TxType.TRANSFER) Icons.Rounded.Savings else app.mizan.budget.ui.CategoryIcons.of(s.category(x.categoryId)?.icon), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            if (amount != null) Text(amount, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(x.name, Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Found by the app, not made by the person.
            if (x.suggested) Icon(Icons.Rounded.AutoAwesome, t("Suggested"), Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Home: one row to swipe through, first what the person kept, then what the habits of this hour suggest. */
@Composable
internal fun SpeedWidget(s: FinanceState, habits: List<QuickShortcut>, plan: PlanViewModel, quick: QuickAddViewModel, compact: Boolean, go: (String) -> Unit) {
    val own = s.shortcuts.filter { it.pinned }
    var more by remember { mutableStateOf<QuickShortcut?>(null) }
    if (own.isEmpty() && habits.isEmpty()) return PromptCard(t("1-tap shortcuts"), t("Keep what you buy often, such as lunch or fuel, and save it with one tap. Mizan also learns from what you write down."), t("Add shortcut")) { go("shortcuts") }
    Column {
        RailTitle(t("1-tap shortcuts"), t("Edit")) { go("shortcuts") }
        VSpace(8.dp)
        LazyRow(Modifier.toScreenEdges().fillMaxWidth().testTag("shortcut_rail"), contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(own + habits.take(MANY), { "${it.id}/" + app.mizan.core.domain.Shortcuts.key(it) }) { x -> ShortcutChip(x, s, compact, { more = x }) { quick.logNow(x) } }
        }
    }
    more?.let { x -> ShortcutMenu(x, s, plan, quick, go) { more = null } }
}

@Composable
private fun ShortcutMenu(x: QuickShortcut, s: FinanceState, plan: PlanViewModel, quick: QuickAddViewModel, go: (String) -> Unit, onDismiss: () -> Unit) {
    fun done(what: () -> Unit) { onDismiss(); what() }
    FormSheet(listOfNotNull(amountOf(x, s), x.name).joinToString(" · "), onDismiss) {
        about(x, s).takeIf { it.isNotEmpty() }?.let { Hint(it) }
        if (x.suggested) Hint(t("Found in your entries: %1 times lately.", fmt.digits("${x.uses}")))
        NavRow(t("Change something first"), Icons.Rounded.Tune, color = 0xFF3F7CAC) { done { quick.openTemplate(x) } }
        if (x.suggested) {
            NavRow(t("Keep it on Home"), Icons.Rounded.PushPin, color = 0xFF0F766E) { done { plan.keepShortcut(x) } }
            NavRow(t("Do not suggest it again"), Icons.Rounded.Close, color = 0xFFB5483A) { done { plan.dismissShortcut(x) } }
        } else NavRow(t("Edit shortcut"), Icons.Rounded.Edit, color = 0xFFB0892F) { done { go("shortcut/${x.id}") } }
    }
}

/** All shortcuts: the own ones in an order that can be dragged, then the suggestions with a button to keep or refuse each. */
@Composable
fun ShortcutsScreen(s: FinanceState, plan: PlanViewModel, quick: QuickAddViewModel, onBack: () -> Unit, edit: Long? = null) {
    val f = fmt
    val habits = rememberHabits(s)
    val own = s.shortcuts
    var editing by remember { mutableStateOf(own.firstOrNull { it.id == edit }) }
    var draft by remember { mutableStateOf<List<Long>?>(null) }
    val byId = own.associateBy { it.id }
    val order = draft?.filter { it in byId }?.takeIf { it.size == own.size } ?: own.map { it.id }
    LaunchedEffect(own) { draft = null }
    val reorder = rememberReorderState(rememberLazyListState(), canMove = { it is Long }, onMove = { a, b -> draft = order.moved(a as Long, b as Long) }, onDrop = { draft?.let { if (it != own.map { x -> x.id }) plan.orderShortcuts(it) } })
    val fresh = QuickShortcut(name = "", type = TxType.EXPENSE, amount = null, accountId = s.activeAccounts.firstOrNull { !it.savings }?.id, categoryId = null)
    Screen(t("1-tap shortcuts"), onBack, help = HelpPage.SHORTCUTS, add = AddAction("Add shortcut") { editing = fresh }) { inner ->
        ScreenList(inner, state = reorder.list, listModifier = Modifier.testTag("shortcut_list")) {
            if (own.isEmpty() && habits.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Bolt, t("No shortcuts yet"), t("Keep what you buy often, such as lunch or fuel, and save it with one tap. Mizan also learns from what you write down.")) }
            if (own.isNotEmpty()) item(key = "own") { SectionLabel(t("Yours")) }
            order.forEach { id ->
                val x = byId.getValue(id)
                item(key = id, contentType = "own") {
                    val held = reorder.dragged == id
                    val place = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.shift; scaleX = 1.02f; scaleY = 1.02f } else Modifier.animateItem()
                    Box(Modifier.reorderItem(reorder, id).then(place)) {
                        SectionCard(onClick = { editing = x }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.DragHandle, t("Drag to move"), Modifier.reorderHandle(reorder, id).size(48.dp).padding(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Column(Modifier.weight(1f)) {
                                    Text(listOfNotNull(amountOf(x, s), x.name).joinToString(" · "), style = MaterialTheme.typography.bodyLarge)
                                    Hint(listOfNotNull(about(x, s).ifEmpty { null }, if (x.uses > 0) t("Used %1 times", f.digits("${x.uses}")) else null).joinToString(" · "))
                                }
                                LinkButton({ quick.logNow(x) }, Modifier.padding(start = 12.dp).testTag("log_${x.name}")) { Text(t(if (x.ready) "Save" else "Open")) }
                            }
                        }
                    }
                }
            }
            if (habits.isNotEmpty()) {
                item(key = "habits") { Column { SectionLabel(t("From your habits")); Hint(t("Worked out on this phone from how often, how recently and at what time you buy something.")) } }
                habits.forEach { x ->
                    item(key = "h" + app.mizan.core.domain.Shortcuts.key(x), contentType = "habit") {
                        SectionCard(Modifier.animateItem()) {
                            ListRow(listOfNotNull(amountOf(x, s), x.name).joinToString(" · "), subtitle = about(x, s), leading = { Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) }, trailing = {
                                Row {
                                    LinkButton({ plan.keepShortcut(x) }, Modifier.padding(start = 12.dp).testTag("keep_${x.name}")) { Text(t("Keep")) }
                                    IconButton({ plan.dismissShortcut(x) }, Modifier.testTag("dismiss_${x.name}")) { Icon(Icons.Rounded.Close, t("Do not suggest it again")) }
                                }
                            })
                        }
                    }
                }
            }
            if (own.isNotEmpty() || habits.isNotEmpty()) item(key = "launcher") {
                val context = androidx.compose.ui.platform.LocalContext.current
                val widgets = remember { android.appwidget.AppWidgetManager.getInstance(context) }
                if (widgets.isRequestPinAppWidgetSupported) SectionCard {
                    ListRow(t("Without opening Mizan"), subtitle = t("Put these buttons on the home screen of your phone."), trailing = {
                        LinkButton({ widgets.requestPinAppWidget(android.content.ComponentName(context, app.mizan.budget.platform.ShortcutsWidgetReceiver::class.java), null, null) }, Modifier.testTag("pin_widget")) { Text(t("Add")) }
                    })
                }
            }
            if (s.allShortcuts.any { it.dismissed }) item(key = "forgive") { LinkButton({ plan.forgiveShortcuts() }) { Text(t("Allow dismissed suggestions again")) } }
        }
    }
    editing?.let { x -> androidx.compose.runtime.key(x.id) { ShortcutForm(x, s, plan) { editing = null } } }
}

/** Money put aside is one of the three kinds, as in the add form. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ShortcutForm(x: QuickShortcut, s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable { mutableStateOf(x.name) }
    var type by rememberSaveable { mutableStateOf(x.type) }
    var amount by rememberSaveable { mutableStateOf(x.amount) }
    var account by rememberSaveable { mutableStateOf(x.accountId) }
    var category by rememberSaveable { mutableStateOf(x.categoryId) }
    var payee by rememberSaveable { mutableStateOf(x.payee) }
    var note by rememberSaveable { mutableStateOf(x.note) }
    var pinned by rememberSaveable { mutableStateOf(x.pinned) }
    var to by rememberSaveable { mutableStateOf(x.toAccountId) }
    var goal by rememberSaveable { mutableStateOf(x.goalId) }
    val saving = type == TxType.TRANSFER
    val currency = s.account(account)?.currency ?: s.settings.baseCurrency
    val places = s.activeAccounts.filter { it.savings && it.id != account }
    val placed = !saving || to != null || goal != null
    FormSheet(
        if (x.id == 0L) t("Add shortcut") else t("Edit shortcut"), onDismiss, t("Save"), name.isNotBlank() && placed,
        { plan.saveShortcut(x.copy(name = name.trim(), type = type, amount = amount?.takeIf { it > 0 }, accountId = account, categoryId = if (saving) null else category, payee = if (saving) "" else payee, note = note, pinned = pinned, toAccountId = if (saving) to else null, goalId = if (saving) goal else null)) { onDismiss() } },
        if (x.id == 0L) null else ({ plan.deleteShortcut(x); onDismiss() }), missing = t(if (name.isBlank()) "Type a name first" else "Choose where it goes"),
    ) {
        ChoiceChips(listOf(TxType.EXPENSE, TxType.INCOME, TxType.TRANSFER), type, { f.t(if (it == TxType.TRANSFER) "Savings" else f.typeName(it)) }) { type = it; category = null }
        TextBox(name, { name = it.take(60) }, t("Name"))
        if (x.id == 0L && type == TxType.EXPENSE && name.isBlank()) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            app.mizan.core.domain.Presets.quick.forEach { p -> app.mizan.budget.ui.Chip(f.t(p.name), false, app.mizan.budget.ui.CategoryIcons.of(p.icon), Modifier.testTag("quick_${p.name}")) { name = f.t(p.name); category = app.mizan.core.domain.Presets.categoryFor(p, s.activeCategories) } }
        }
        AmountBox(amount, { amount = it }, t("Amount"), currency)
        if (amount == null) Hint(t("Without an amount the tap opens the form."))
        Picker(t("Account"), s.activeAccounts, s.account(account), { it.name }, none = t("Last used")) { account = it?.id }
        if (saving) {
            Picker(t("Into savings"), places, s.account(to), { it.name }, none = t("None")) { to = it?.id; if (it != null) goal = null }
            if (s.context.goals.isNotEmpty()) Picker(t("Or into a goal"), s.context.goals, s.context.goals.firstOrNull { it.id == goal }, { it.name }, none = t("None")) { goal = it?.id; if (it != null) to = null }
        } else {
            CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, type), s.category(category), none = t("Uncategorized")) { category = it?.id }
            TextBox(payee, { payee = it.take(120) }, t("Shop or person (optional)"))
        }
        TextBox(note, { note = it.take(app.mizan.budget.data.RoomLedgerRepository.NOTE) }, t("Note for every entry (optional)"), singleLine = false)
        SwitchRow(t("Show on Home and in the widget"), pinned) { pinned = it }
    }
}

private const val MANY = 4
