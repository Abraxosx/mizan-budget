package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ColorChoice
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.rememberGrouping
import app.mizan.budget.ui.t
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Starter
import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.RolloverMode
import app.mizan.core.math.SmallNotes
import app.mizan.core.parsing.AmountParser
import app.mizan.core.parsing.Calculator

/** Budgets follow the payday. Most people have one a month; for everybody else the word would be wrong. */
fun limitName(s: FinanceState): String = s.settings.cycle.let { if (it is BudgetCycle.EveryDays && it.length !in 28..31) "Limit per period" else "Monthly limit" }

fun rolloverName(r: RolloverMode) = when (r) { RolloverMode.NONE -> "Start fresh"; RolloverMode.UNUSED_ONLY -> "Carry unused money"; RolloverMode.FULL -> "Carry unused and overspent" }

/** Everything about one category on one sheet: name, monthly limit, group, place, picture. */
@Composable
fun CategoryForm(c: Category, s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val shownName = f.t(c.name)
    val own = remember(c.id) { s.limitOf(c.id.takeIf { it != 0L }) }
    val children = s.categories.any { it.parentId == c.id && c.id != 0L }
    var name by rememberSaveable { mutableStateOf(shownName) }
    var kind by rememberSaveable { mutableStateOf(c.kind) }
    var parent by rememberSaveable { mutableStateOf(c.parentId) }
    var bucket by rememberSaveable { mutableStateOf(c.bucket) }
    var limit by rememberSaveable { mutableStateOf(own?.limit) }
    var share by rememberSaveable { mutableStateOf(own?.shareBps) }
    var rollover by rememberSaveable { mutableStateOf(own?.rollover ?: RolloverMode.NONE) }
    var icon by rememberSaveable { mutableStateOf(c.icon) }
    var color by rememberSaveable { mutableStateOf(c.color) }
    var stats by rememberSaveable { mutableStateOf(c.includeInStats) }
    var safe by rememberSaveable { mutableStateOf(c.includeInSafeToSpend) }
    var pinned by rememberSaveable { mutableStateOf(c.pinned) }
    var looks by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    val spending = kind == CategoryKind.EXPENSE
    FormSheet(
        if (c.id == 0L) t("Add category") else t("Edit category"), onDismiss, t("Save"), name.isNotBlank() && (limit ?: 0) >= 0,
        {
            plan.saveCategory(
                c.copy(name = if (name.trim() == shownName) c.name else name.trim(), kind = kind, parentId = parent, bucket = bucket, icon = icon, color = color, includeInStats = stats, includeInSafeToSpend = safe, pinned = pinned),
                limit ?: 0, share, rollover, onDismiss,
            )
        },
        if (c.id == 0L) null else ({ plan.trash(TrashKind.CATEGORY, c.id, f.t(c.name)); onDismiss() }), missing = t("Type a name first"),
    ) {
        TextBox(name, { name = it }, t("Name"), Modifier.testTag("category_name"))
        // Ready names for this category, so most subcategories need no typing.
        val parentName = s.category(parent)?.name
        val taken = s.categories.filter { it.parentId == parent }.map { it.name.lowercase() }.toSet()
        if (c.id == 0L && parentName != null) Starter.library.firstOrNull { it.name.equals(parentName, true) }?.children?.filter { it.name.lowercase() !in taken }?.takeIf { it.isNotEmpty() }?.let { l ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { l.forEach { x -> Chip(f.t(x.name), name == f.t(x.name), CategoryIcons.of(x.icon)) { name = f.t(x.name); icon = x.icon } } }
        }
        if (c.id == 0L && parent == null) Starter.library.filter { x -> x.kind == kind && x.name.lowercase() !in taken }.takeIf { it.isNotEmpty() }?.let { l ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { l.forEach { x -> Chip(f.t(x.name), name == f.t(x.name), CategoryIcons.of(x.icon), Modifier.testTag("ready_${x.name}")) { name = f.t(x.name); icon = x.icon; color = x.color; bucket = x.bucket } } }
        }
        if (c.id == 0L && parent == null) ChoiceChips(CategoryKind.entries.toList(), kind, { f.t(if (it == CategoryKind.EXPENSE) "Expense" else "Income") }) { kind = it }
        if (spending) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LimitBox(limit, share, s, t(limitName(s)) + " · " + t("optional"), "category_limit") { a, b -> limit = a; share = b }
            limit?.takeIf { share == null }?.let { SmallNotes.thousands(it, s.settings.baseCurrency) }?.let { Hint(t("Did you mean %1?", f.money(it, reveal = true))) }
            Hint(if (c.id != 0L && c.id == s.savingsCategory?.id) t("How much you want to put in savings each month.") else t("Set how much you want to spend here each month. Leave it empty for no limit."))
        }
        if (spending) {
            Text(t("What kind of spending is it?"), style = MaterialTheme.typography.titleSmall)
            ChoiceChips(Bucket.entries.toList(), bucket, { f.t(groupName(it)) }) { bucket = it }
        }
        // Two levels are enough, so a category that has subcategories stays a main one.
        if (!children) {
            val main = s.activeCategories.filter { it.parentId == null && it.kind == kind && it.id != c.id }
            Picker(t("Inside another category (optional)"), main, s.category(parent)?.takeIf { it.kind == kind }, { f.t(it.name) }, Modifier.testTag("category_parent"), none = t("No, it is a main category")) { p ->
                parent = p?.id
                if (p != null && c.id == 0L) { color = p.color; bucket = p.bucket; if (icon == "category") icon = p.icon }
            }
        }
        ListRow(
            t("Icon and color"), Modifier.testTag("category_looks"), onClick = { looks = !looks }, leading = { CategoryDot(icon, color) },
            trailing = { Icon(if (looks) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) },
        )
        AnimatedVisibility(looks) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ColorChoice(AccountColors, color) { color = it }
                app.mizan.budget.ui.look.StyleSection(app.mizan.budget.data.Styled.CATEGORY, c.id, color, name)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CategoryIcons.all.forEach { (key, image) -> IconButton({ icon = key }) { Icon(image, key, tint = if (icon == key) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) } }
                }
            }
        }
        LinkButton({ more = !more }) { Icon(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null); Text(if (more) t("Fewer options") else t("More options")) }
        AnimatedVisibility(more) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (spending && (limit ?: 0) > 0) {
                    Text(t("At the end of the period"), style = MaterialTheme.typography.titleSmall)
                    ChoiceChips(RolloverMode.entries.toList(), rollover, { f.t(rolloverName(it)) }) { rollover = it }
                }
                SwitchRow(t("Pin to the front"), pinned) { pinned = it }
                SwitchRow(t("Count in statistics"), stats) { stats = it }
                SwitchRow(t("Count in Safe to spend"), safe) { safe = it }
                if (c.id != 0L) TextButton({ plan.archiveCategory(c); onDismiss() }) { Text(if (c.archived) t("Unarchive") else t("Archive")) }
            }
        }
    }
}

fun groupName(b: Bucket) = when (b) { Bucket.NEEDS -> "Need"; Bucket.WANTS -> "Want"; Bucket.SAVINGS -> "Savings" }

/** The monthly limit of a category, changed right where it stands: tap the number, type, done. */
@Composable
fun InlineLimit(limit: Long?, share: Long?, income: Long, tag: String, enabled: Boolean, onEditing: (Boolean) -> Unit = {}, onSave: (Long, Long?) -> Unit) {
    val f = fmt
    var editing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(editing) { onEditing(editing) }
    if (!editing) {
        val shape = MaterialTheme.shapes.small
        Row(
            Modifier.clip(shape).then(if (enabled) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)) else Modifier)
                .clickable(enabled, onClickLabel = t("Change the limit"), role = Role.Button) { editing = true }.testTag("limit_$tag").heightIn(min = 40.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(horizontalAlignment = Alignment.End) {
                Text(if (limit != null) f.money(limit) else t("Set limit"), style = MaterialTheme.typography.titleSmall, color = if (limit != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
                if (share != null) Text(t("%1 of income", f.percent(share)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (enabled) Icon(Icons.Rounded.Edit, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val currency = f.baseCurrency
    val decimals = Currencies.of(currency).decimals
    val focus = remember { FocusRequester() }
    var percent by remember { mutableStateOf(share != null) }
    fun shown(part: Boolean): TextFieldValue = (if (part) (share ?: shareOf(limit ?: 0, income))?.let(::plainShare) else limit?.let { AmountParser.toPlain(it, decimals) }).orEmpty().let { TextFieldValue(it, TextRange(0, it.length)) }
    var text by remember { mutableStateOf(shown(percent)) }
    var held by remember { mutableStateOf(false) }
    // "18%" is understood in either way of typing.
    val part = if (percent || text.text.trim().endsWith("%")) parseShare(text.text) else null
    val value = text.text.trim().let { if (it.isEmpty()) 0L else if (percent || it.endsWith("%")) part?.let { x -> MoneyMath.percentOf(income, x) } else if (Calculator.isExpression(it)) Calculator.evaluate(it, decimals) else AmountParser.parse(it, decimals) }?.takeIf { it >= 0 }
    val haptics = LocalHapticFeedback.current
    fun finish(amount: Long?, of: Long? = part) { if (amount != null && editing) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); editing = false; if (amount != (limit ?: 0L) || of != share) onSave(amount, of) } }
    Column(horizontalAlignment = Alignment.End) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it }, Modifier.width(140.dp).focusRequester(focus).onFocusChanged { x -> if (x.isFocused) held = true else if (held) { if (value != null) finish(value) else editing = false } }.testTag("limit_field"),
                singleLine = true, isError = value == null, shape = MaterialTheme.shapes.medium, textStyle = MaterialTheme.typography.titleSmall.copy(textAlign = TextAlign.End),
                visualTransformation = rememberGrouping(), suffix = if (percent) ({ Text("%") }) else null,
                placeholder = { Text(t("No limit"), style = MaterialTheme.typography.bodySmall) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { finish(value) }),
            )
            IconButton({ finish(value) }, Modifier.testTag("limit_done"), enabled = value != null) { Icon(Icons.Rounded.Check, t("Save")) }
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(t("% of income"), percent, modifier = Modifier.testTag("limit_percent")) { percent = !percent; text = shown(percent) }
        }
        if (part != null && income > 0) Hint(f.money(MoneyMath.percentOf(income, part)))
        // "150" in dinars nearly always means 150,000.
        value?.takeIf { part == null }?.let { SmallNotes.thousands(it, currency) }?.let { v -> Box(Modifier.padding(top = 4.dp)) { Chip(f.money(v, currency, reveal = true), modifier = Modifier.testTag("limit_thousands")) { finish(v, null) } } }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
