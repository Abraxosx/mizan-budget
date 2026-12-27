package app.mizan.budget.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.DateDialog
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.SheetMessages
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.fullName
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.FamilySpace
import app.mizan.core.domain.Category
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.domain.TxType
import app.mizan.core.math.BucketLevel
import app.mizan.core.math.BucketMath
import app.mizan.core.math.Currencies
import app.mizan.core.math.Deduction
import app.mizan.core.math.FamilyAction
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.SmallNotes
import app.mizan.core.parsing.AmountParser
import app.mizan.core.parsing.Calculator
import java.io.File

@Composable
fun QuickAddHost(vm: QuickAddViewModel, finance: FinanceState, onClosed: () -> Unit = {}, onSaved: () -> Unit = {}) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    if (!ui.open) return
    val saving by rememberUpdatedState(ui.saving)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || !saving })
    ModalBottomSheet({ if (!saving) { vm.close(); onClosed() } }, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface, contentWindowInsets = { WindowInsets.statusBars }) {
        SheetMessages()
        QuickAddForm(ui, finance, vm) { onSaved(); onClosed() }
    }
}

@Composable
private fun QuickAddForm(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, onDone: () -> Unit) {
    val f = fmt
    val currency = s.account(ui.accountId)?.currency ?: s.settings.baseCurrency
    val amount = vm.amount(ui, currency)
    var pickDate by remember { mutableStateOf(false) }
    var impulse by remember { mutableStateOf(false) }
    val capture = rememberCapture(vm, s.settings.voiceNoticeSeen)
    val templates by vm.templates.collectAsStateWithLifecycle()
    val space by vm.space.collectAsStateWithLifecycle()

    LaunchedEffect(ui.askFor) {
        when (ui.askFor) {
            QuickAddUi.AskFor.VOICE -> capture.voice()
            QuickAddUi.AskFor.PHOTO -> capture.camera()
            QuickAddUi.AskFor.NOTHING -> Unit
        }
        if (ui.askFor != QuickAddUi.AskFor.NOTHING) vm.set { it.copy(askFor = QuickAddUi.AskFor.NOTHING) }
    }

    Column(Modifier.fillMaxWidth().navigationBarsPadding().semantics { testTagsAsResourceId = true }) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val editingTransfer = ui.editId != 0L && ui.type == TxType.TRANSFER
                val types = if (editingTransfer) listOf(TxType.TRANSFER) else if (ui.editId != 0L) listOf(TxType.EXPENSE, TxType.INCOME) else listOf(TxType.EXPENSE, TxType.INCOME, TxType.TRANSFER)
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    types.forEachIndexed { i, type ->
                        SegmentedButton(
                            type == ui.type, { vm.type(type) }, SegmentedButtonDefaults.itemShape(i, types.size), Modifier.heightIn(min = 48.dp),
                            icon = {}, contentPadding = PaddingValues(horizontal = 4.dp),
                        ) { Text(f.t(f.typeName(type)), maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, 14.sp, 0.5.sp)) }
                    }
                }
                IconButton({ vm.set { it.copy(typing = !it.typing) } }) { Icon(Icons.Rounded.Keyboard, t("Type a sentence")) }
                IconButton(capture.voice) { Icon(Icons.Rounded.Mic, t("Add by voice")) }
                IconButton(capture.camera) { Icon(Icons.Rounded.DocumentScanner, t("Scan receipt")) }
            }
            if (ui.typing) SentenceBox(vm::sentence)
            if (ui.listening) ListeningCard(ui.heard) { vm.stopListening() }
            if (ui.scanning) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(Modifier.size(22.dp)); Text(t("Reading the receipt on this phone…")) }

            val pinned = templates.filter { it.pinned }
            if (!ui.started && pinned.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pinned.forEach { x -> Chip(x.name, icon = Icons.Rounded.Bolt) { vm.openTemplate(x) } }
            }

            AmountDisplay(ui, currency, amount)
            if (ui.shareWays > 1 && ui.splits.isEmpty() && amount != null) Hint(t("Shared by %1. Only your share counts as spending: %2", f.digits("${ui.shareWays}"), f.money(MoneyMath.splitEvenly(amount, ui.shareWays)[0], currency)), Modifier.fillMaxWidth().testTag("shared_hint"))

            // Above the long list of categories, where it is seen before saving.
            vm.deduction(ui, s)?.let { DeductionCard(it, ui.coverFrom, s) { id -> vm.set { it.copy(coverFrom = id) } } }

            // "25" in dinars is nearly always 25 000.
            if (ui.expression.isNotEmpty() && ui.expression.all(Char::isDigit)) amount?.let { SmallNotes.thousands(it, currency) }?.let { v ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Chip(f.money(v, currency, reveal = true), selected = true, icon = Icons.Rounded.Bolt, modifier = Modifier.testTag("thousands")) { vm.set { it.copy(expression = it.expression + "000") } } }
            }

            val accounts = s.activeAccounts.sortedByDescending { it.pinned }
            if (ui.type == TxType.TRANSFER) {
                Picker(t("From"), accounts, s.account(ui.accountId), { it.name }) { a -> vm.account(a?.id, s) }
                Picker(t("To"), accounts.filter { it.id != ui.accountId }, s.account(ui.toAccountId), { it.name }) { a -> vm.set { it.copy(toAccountId = a?.id, toAmount = null, rate = "") } }
                val to = s.account(ui.toAccountId)
                if (to != null && to.currency != currency) androidx.compose.runtime.key(ui.accountId, ui.toAccountId, ui.expression) { AmountBox(ui.toAmount, { v -> vm.set { it.copy(toAmount = v) } }, t("Amount received, if you know it"), to.currency) }
            } else {
                ChoiceChips(accounts, s.account(ui.accountId), { it.name }) { a -> vm.account(a.id, s) }
                if (ui.splits.isEmpty()) CategoryPicker(s, ui.type, ui.categoryId) { id -> vm.set { it.copy(categoryId = if (it.categoryId == id) null else id, coverFrom = null) } }
                TextBox(ui.payee, vm::payee, if (ui.type == TxType.INCOME) t("Received from") else t("Paid to"))
                if (ui.suggestions.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.suggestions.take(5).forEach { x -> Chip(x.payee) { vm.choose(x, s) } }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Today", 1 to "Yesterday", 2 to "2 days ago").forEach { (back, name) -> Chip(f.t(name), ui.date == s.today.plusDays(-back)) { vm.set { it.copy(date = s.today.plusDays(-back)) } } }
                Chip(if (s.today.daysUntil(ui.date) in -2..0) t("Other date") else f.date(ui.date), s.today.daysUntil(ui.date) !in -2..0) { pickDate = true }
            }
            TextButton({ vm.set { it.copy(more = !it.more) } }) {
                Icon(if (ui.more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                Text(if (ui.more) t("Fewer options") else t("More options"))
            }
            AnimatedVisibility(ui.more) { MoreOptions(ui, s, vm, currency, amount, space) }
        }
        Keypad(vm::key)
        // The rate box is in the folded part, so a missing rate has to open it.
        val rateNeeded = vm.rateCurrency(ui, s)?.takeIf { it in s.missingRates && ui.rate.isBlank() && ui.toAmount == null }
        LaunchedEffect(rateNeeded) { if (rateNeeded != null) vm.set { it.copy(more = true) } }
        val ready = amount != null && ui.accountId != null && !ui.saving && (ui.splits.isEmpty() || (vm.remaining(ui, currency) == 0L && ui.splits.all { it.amount > 0 })) && (ui.type != TxType.TRANSFER || ui.toAccountId != null)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (ui.editId == 0L) OutlinedButton({ vm.save(andNew = true) }, Modifier.heightIn(min = 52.dp), enabled = ready) { Text(t("Save and add more")) }
            Button({ if (vm.isImpulse(ui, s)) impulse = true else vm.save(onDone = onDone) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("quick_save"), enabled = ready) { Text(t("Save")) }
        }
    }
    if (impulse) androidx.compose.material3.AlertDialog(
        { impulse = false }, title = { Text(t("Buy it now or sleep on it?")) }, text = { Text(t("This is above the limit you set for spontaneous purchases.")) },
        confirmButton = { TextButton({ impulse = false; vm.wait(onDone) }) { Text(t("Wait first")) } }, dismissButton = { TextButton({ impulse = false; vm.save(onDone = onDone) }) { Text(t("Save anyway")) } },
    )
    if (pickDate) DateDialog(ui.date, { pickDate = false }) { d -> vm.set { it.copy(date = d) } }
}

@Composable
private fun AmountDisplay(ui: QuickAddUi, currency: String, amount: Long?) {
    val f = fmt
    val c = Currencies.of(currency)
    val isSum = Calculator.isExpression(ui.expression)
    val color = when (ui.type) { TxType.INCOME -> moneyColors.income; TxType.TRANSFER -> MaterialTheme.colorScheme.onSurface; else -> MaterialTheme.colorScheme.onSurface }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("amount_display"), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) {
            val shown = if (ui.expression.isEmpty()) f.digits("0") else if (isSum) f.digits(ui.expression) else grouped(ui.expression, f.settings.easternDigits, f.settings.thousandSeparator, f.settings.decimalSeparator)
            BasicText(
                "\u2066$shown\u2069", style = MaterialTheme.typography.displayMedium.copy(color = if (ui.expression.isEmpty()) MaterialTheme.colorScheme.outline else color, textAlign = TextAlign.Center),
                maxLines = 1, autoSize = TextAutoSize.StepBased(16.sp, 40.sp, 1.sp),
            )
        }
        Text(
            if (isSum && amount != null) "= " + f.money(amount, currency, reveal = true) else c.code,
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Thousands separators while typing, without touching the raw expression. */
private fun grouped(e: String, eastern: Boolean, thousands: String, decimal: String): String {
    val whole = e.substringBefore('.').ifEmpty { "0" }
    val body = whole.reversed().chunked(3).joinToString(thousands.reversed()).reversed() + if ('.' in e) decimal + e.substringAfter('.') else ""
    return if (eastern) app.mizan.core.parsing.Numerals.toEastern(body) else body
}

/** How many categories stand in front before "All" is tapped. */
private const val FRONT = 10

/**
 * First the categories, most used first. Once one with subcategories is chosen, those take the place of the list, so
 * nothing has to be scrolled. Every bucket shows what is left in it, so it is clear where the money comes from.
 */
@Composable
fun CategoryPicker(s: FinanceState, type: TxType, selected: Long?, onPick: (Long) -> Unit) {
    val f = fmt
    val all = remember(s.categories, type) { QuickAddViewModel.categoriesFor(s.activeCategories, type) }
    val used = remember(s.transactions, s.categories) { QuickAddViewModel.usage(s) }
    val parent = s.category(selected)?.let { it.parentId ?: it.id }
    var listing by rememberSaveable(type) { mutableStateOf(false) }
    var everything by rememberSaveable(type) { mutableStateOf(false) }
    var searching by rememberSaveable(type) { mutableStateOf(false) }
    var word by rememberSaveable(type) { mutableStateOf("") }
    val children = remember(all, parent, used) { all.filter { it.parentId != null && it.parentId == parent }.sortedByDescending { used[it.id] ?: 0 } }
    fun pick(id: Long) { listing = false; everything = false; searching = false; word = ""; onPick(id) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (searching) {
            TextBox(word, { word = it }, t("Search a category"), Modifier.testTag("category_search"))
            val wanted = KnowledgeBase.fold(word.trim().lowercase())
            val found = remember(wanted, all) { if (wanted.isEmpty()) emptyList() else all.filter { KnowledgeBase.fold(f.t(it.name).lowercase()).contains(wanted) || it.name.lowercase().contains(wanted) }.take(16) }
            Tiles(found.map { c -> tile { m -> CategoryTile(c, s, c.id == selected, m, c.parentId?.let(s::category)?.let { f.t(it.name) }) { pick(c.id) } } } + tile { m -> PlainTile(t("Close search"), Icons.Rounded.Close, m) { searching = false; word = "" } })
        } else if (children.isNotEmpty() && !listing) {
            val top = s.category(parent) ?: return@Column
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(f.t(top.name), selected == top.id, CategoryIcons.of(top.icon)) { pick(top.id) }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                TextButton({ listing = true }, Modifier.testTag("other_category")) { Icon(Icons.Rounded.SwapHoriz, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Other category")) }
            }
            Tiles(children.map { c -> tile { m -> CategoryTile(c, s, c.id == selected, m) { pick(c.id) } } })
        } else {
            val tops = all.filter { it.parentId == null }.sortedWith(compareByDescending<Category> { it.pinned }.thenByDescending { used[it.id] ?: 0 })
            val few = tops.size <= FRONT + 1 || everything
            // The chosen one never hides behind "All".
            val shown = if (few) tops else tops.take(FRONT).let { l -> if (parent == null || l.any { it.id == parent }) l else l.dropLast(1) + tops.first { it.id == parent } }
            Tiles(
                shown.map { c -> tile { m -> CategoryTile(c, s, c.id == parent, m) { pick(c.id) } } } +
                    listOfNotNull(if (few) null else tile { m -> PlainTile(t("All"), Icons.Rounded.Apps, m.testTag("all_categories")) { everything = true } }, tile { m -> PlainTile(t("Search"), Icons.Rounded.Search, m.testTag("find_category")) { searching = true } }),
            )
        }
    }
}

private typealias Tile = @Composable (Modifier) -> Unit

private fun tile(content: Tile): Tile = content

/** Four across. Icons in their own color are found faster than words. */
@Composable
private fun Tiles(tiles: List<Tile>) {
    val across = 4
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        tiles.chunked(across).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { tile -> tile(Modifier.weight(1f)) }
                repeat(across - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CategoryTile(c: Category, s: FinanceState, selected: Boolean, modifier: Modifier, above: String? = null, onClick: () -> Unit) {
    val f = fmt
    val own = s.buckets[c.id]
    val name = if (above == null) f.t(c.name) else above + " · " + f.t(c.name)
    val spoken = own?.let { f.t("%1, %2 left", f.t(c.name), f.money(it.remaining)) }
    Column(
        modifier.clip(MaterialTheme.shapes.small).background(if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .toggleable(selected, role = Role.Checkbox) { onClick() }.then(if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken }).heightIn(min = 76.dp).padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CategoryDot(c.icon, c.color, size = 42.dp)
        androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
        Text(name, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = if (above == null) 2 else 3, overflow = TextOverflow.Ellipsis, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
        if (own != null) Text(
            f.compact(own.remaining), style = MaterialTheme.typography.labelSmall, maxLines = 1,
            color = when (own.level) { BucketLevel.EXHAUSTED -> moneyColors.expense; BucketLevel.NEAR -> moneyColors.warning; else -> MaterialTheme.colorScheme.onSurfaceVariant },
        )
    }
}

@Composable
private fun PlainTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).heightIn(min = 76.dp).padding(horizontal = 2.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconTile(icon, 0xFF5F6F79, size = 42.dp)
        androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Names the bucket this expense is taken from and offers to cover what it cannot pay. */
@Composable
private fun DeductionCard(d: Deduction, coverFrom: Long?, s: FinanceState, onCover: (Long?) -> Unit) {
    val f = fmt
    val bucket = s.buckets[d.categoryId] ?: return
    val level = bucket.copy(spent = bucket.available - d.after).level
    val tone = when (level) { BucketLevel.EXHAUSTED -> moneyColors.expense; BucketLevel.NEAR -> moneyColors.warning; BucketLevel.OK -> moneyColors.income }
    Surface(shape = MaterialTheme.shapes.medium, color = tone.copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth().testTag("deduction")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("Taken from %1: %2 → %3", s.category(d.categoryId)?.let { f.t(it.name) }.orEmpty(), f.money(d.before), f.money(d.after)), style = MaterialTheme.typography.bodyMedium)
            if (d.shortfall > 0) {
                val donors = BucketMath.donors(d.categoryId, d.shortfall, s.buckets.values)
                Text(if (donors.isEmpty()) t("This bucket is %1 short. You can save anyway.", f.money(d.shortfall)) else t("This bucket is %1 short. Save anyway, or cover it from:", f.money(d.shortfall)), style = MaterialTheme.typography.bodySmall, color = tone)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    donors.take(6).forEach { b -> Chip("${s.category(b.categoryId)?.let { f.t(it.name) }.orEmpty()} · ${f.money(b.remaining)}", b.categoryId == coverFrom) { onCover(if (coverFrom == b.categoryId) null else b.categoryId) } }
                }
            }
        }
    }
}

@Composable
private fun SentenceBox(onDone: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextBox(text, { text = it }, t("For example: lunch 12,000 yesterday"), Modifier.weight(1f).testTag("sentence"))
        TextButton({ onDone(text) }, enabled = text.isNotBlank()) { Text(t("Fill in")) }
    }
}

@Composable
private fun MoreOptions(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, currency: String, amount: Long?, space: FamilySpace?) {
    val f = fmt
    var tagName by rememberSaveable { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    var templateName by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("+5%", "+10%", "+15%", "÷2", "÷3", "÷4").forEach { c -> Chip(f.digits(c)) { vm.adjust(c) } }
        }
        TextBox(ui.note, { v -> vm.set { it.copy(note = v) } }, t("Note"), singleLine = false)
        SwitchRow(t("Pending"), ui.pending, t("The money has not moved yet, such as an expected refund or an uncashed check")) { v -> vm.set { it.copy(pending = v) } }

        if (ui.type != TxType.TRANSFER) {
            if (ui.type == TxType.EXPENSE && ui.splits.isEmpty()) {
                Text(t("Share this bill"), style = MaterialTheme.typography.titleSmall)
                ChoiceChips(listOf(1, 2, 3, 4, 5, 6, 8, 10), ui.shareWays, { n -> if (n == 1) f.t("Just me") else f.t("%1 people", f.digits("$n")) }) { n -> vm.set { it.copy(shareWays = n) } }
                if (ui.shareWays > 1) {
                    TextBox(ui.sharePeople, { v -> vm.set { it.copy(sharePeople = v) } }, t("Who owes you? Separate names with commas"))
                    if (amount != null) Hint(t("Your share is %1. The rest goes to the IOU list and stays out of your spending.", f.money(MoneyMath.splitEvenly(amount, ui.shareWays)[0], currency, reveal = true)))
                }
            }
            SplitEditor(ui, s, vm, currency, amount)
            Text(t("Tags"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                s.tags.forEach { tag -> Chip(tag.name, tag.id in ui.tagIds) { vm.set { it.copy(tagIds = if (tag.id in it.tagIds) it.tagIds - tag.id else it.tagIds + tag.id) } } }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextBox(tagName, { tagName = it }, t("New tag"), Modifier.weight(1f))
                IconButton({ vm.newTag(tagName); tagName = "" }, enabled = tagName.isNotBlank()) { Icon(Icons.Rounded.Add, t("Add tag")) }
            }
            SwitchRow(t("Business or freelance"), ui.business) { v -> vm.set { it.copy(business = v) } }
            SwitchRow(t("Tax-deductible"), ui.taxDeductible) { v -> vm.set { it.copy(taxDeductible = v) } }
            SwitchRow(t("Leave out of statistics"), ui.excludeFromStats) { v -> vm.set { it.copy(excludeFromStats = v) } }
        }
        if (space != null && ui.type != TxType.TRANSFER && FamilyRepository.can(space.role, if (ui.type == TxType.INCOME) FamilyAction.ADD_INCOME else FamilyAction.ADD_EXPENSE)) {
            SwitchRow(t("Share with family"), ui.familyShare, t("Copies the amount, the day and the category to %1. Your accounts stay private.", space.state.name)) { v -> vm.set { it.copy(familyShare = v) } }
            if (ui.familyShare) {
                if (ui.type == TxType.EXPENSE) SwitchRow(t("Paid with my own money"), ui.familyOwnMoney, t("Counts as your contribution")) { v -> vm.set { it.copy(familyOwnMoney = v) } }
                SwitchRow(t("Also show who was paid"), ui.familyPayee) { v -> vm.set { it.copy(familyPayee = v) } }
            }
        }
        val foreign = vm.rateCurrency(ui, s)
        if (foreign != null) {
            TextBox(ui.rate, { v -> vm.set { it.copy(rate = v) } }, t("Rate: 1 %1 in %2", foreign, s.settings.baseCurrency), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
            val typed = AmountParser.parse(ui.rate, 9)
            Hint(if (typed != null && typed > 0) t("1 %1 = %2 %3. The rate is locked to this entry.", foreign, f.digits(Fx.formatRate(typed)), s.settings.baseCurrency) else t("Leave empty to use the saved rate. This entry keeps its rate, even if rates change later."))
        }
        ui.receipt?.let { bitmap ->
            Box {
                Image(bitmap.asImageBitmap(), t("Receipt photo"), Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
                IconButton({ vm.set { it.copy(receipt = null) } }, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Rounded.Close, t("Remove photo")) }
            }
        }
        if (naming) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextBox(templateName, { templateName = it }, t("Template name"), Modifier.weight(1f))
            TextButton({ vm.saveAsTemplate(templateName); naming = false }, enabled = templateName.isNotBlank()) { Text(t("Save")) }
        } else TextButton({ templateName = ui.payee; naming = true }) { Text(t("Save as template")) }
    }
}

@Composable
private fun SplitEditor(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, currency: String, amount: Long?) {
    val f = fmt
    if (ui.splits.isEmpty()) {
        TextButton({
            val total = amount ?: 0
            vm.set { it.copy(shareWays = 1, splits = MoneyMath.splitEvenly(total, 2).mapIndexed { i, v -> SplitRow(categoryId = if (i == 0) it.categoryId else null, amount = v) }) }
        }, enabled = amount != null && amount > 1) { Text(t("Split across categories")) }
        return
    }
    val categories = QuickAddViewModel.categoriesFor(s.activeCategories, ui.type)
    Text(t("Split across categories"), style = MaterialTheme.typography.titleSmall)
    ui.splits.forEach { row ->
        fun change(edit: (SplitRow) -> SplitRow) = vm.set { u -> u.copy(splits = u.splits.map { if (it.key == row.key) edit(it) else it }) }
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Picker(t("Category"), categories, s.category(row.categoryId), { c -> s.fullName(c, f) + (s.buckets[c.id]?.let { " · " + f.money(it.remaining) } ?: "") }, Modifier.weight(1f), none = t("Uncategorized")) { c -> change { it.copy(categoryId = c?.id) } }
                    IconButton({ vm.set { u -> u.copy(splits = u.splits.filter { it.key != row.key }) } }) { Icon(Icons.Rounded.Close, t("Remove part")) }
                }
                androidx.compose.runtime.key(row.key) { AmountBox(row.amount, { v -> change { it.copy(amount = v ?: 0) } }, t("Amount"), currency) }
                TextBox(row.note, { v -> change { it.copy(note = v) } }, t("Note"))
                if (s.tags.isNotEmpty()) Picker(t("Tag"), s.tags, s.tags.firstOrNull { it.id == row.tagId }, { it.name }, none = t("None")) { tag -> change { it.copy(tagId = tag?.id) } }
                SwitchRow(t("Paid for others"), row.excluded, t("Stays out of your spending")) { v -> change { it.copy(excluded = v) } }
            }
        }
    }
    val left = vm.remaining(ui, currency)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(t("Remaining to allocate: %1", f.money(left, currency, reveal = true)), Modifier.weight(1f).testTag("split_remaining"), color = if (left == 0L) moneyColors.income else moneyColors.expense, style = MaterialTheme.typography.titleSmall)
        TextButton({ vm.set { it.copy(splits = it.splits + SplitRow(amount = maxOf(0, left))) } }) { Text(t("Add part")) }
    }
}

@Composable
private fun ListeningCard(heard: String, onStop: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Mic, null)
            Text(heard.ifEmpty { t("Listening. Try: lunch 12,000 yesterday") }, Modifier.weight(1f))
            TextButton(onStop) { Text(t("Stop")) }
        }
    }
}

/** Always laid out left to right, as calculators are in Arabic too. */
@Composable
private fun Keypad(onKey: (String) -> Unit) {
    val f = fmt
    val haptics = LocalHapticFeedback.current
    val spoken = mapOf("⌫" to t("Delete last digit"), "C" to t("Clear"), "÷" to t("Divide"), "×" to t("Multiply"), "-" to t("Minus"), "+" to t("Plus"))
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(listOf("7", "8", "9", "÷", "C"), listOf("4", "5", "6", "×", "⌫"), listOf("1", "2", "3", "-", "."), listOf("0", "00", "000", "+")).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { k ->
                        val operator = k in "÷×-+C⌫"
                        Box(
                            Modifier.weight(if (row.size == 4) 1.25f else 1f).height(48.dp).clip(MaterialTheme.shapes.small)
                                .background(if (operator) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onKey(k) }
                                .semantics { spoken[k]?.let { contentDescription = it } }.testTag("key_$k"),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (k == "⌫") Icon(Icons.AutoMirrored.Rounded.Backspace, null, Modifier.size(20.dp)) else Text(f.digits(if (k == "-") "−" else k), style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
    }
}

private class Capture(val voice: () -> Unit, val camera: () -> Unit, val gallery: () -> Unit)

@Composable
private fun rememberCapture(vm: QuickAddViewModel, voiceAccepted: Boolean): Capture {
    val context = LocalContext.current
    val language = fmt.strings.language
    var choosing by remember { mutableStateOf(false) }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.listen(language) else Messages.show("Microphone access is off. You can turn it on in the phone's settings.") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) photo?.let(vm::scan) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::scan) }
    if (choosing) androidx.compose.material3.AlertDialog(
        { choosing = false }, title = { Text(t("Scan receipt")) }, text = { Text(t("The photo is read on this phone. It is uploaded only if you turn on Google Drive backup, and then it is encrypted. Only Latin letters and digits can be read.")) },
        confirmButton = {
            TextButton({
                choosing = false
                val file = File(File(context.cacheDir, "capture").apply { mkdirs() }, "receipt.jpg")
                photo = FileProvider.getUriForFile(context, "${context.packageName}.files", file).also { uri -> runCatching { camera.launch(uri) }.onFailure { Messages.show("No camera app was found. Choose a photo from the gallery instead.") } }
            }) { Icon(Icons.Rounded.PhotoCamera, null); Text(t("Camera")) }
        },
        dismissButton = { TextButton({ choosing = false; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Rounded.PhotoLibrary, null); Text(t("Gallery")) } },
    )
    val listen = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.listen(language) else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }
    var explaining by remember { mutableStateOf(false) }
    if (explaining) ConfirmDialog(
        t("Before you speak"), t("Mizan uses the speech service of your phone and keeps only the text. On some phones that service sends the sound to its provider, such as Google. If you do not want that, type the sentence instead."), t("Continue"), { explaining = false },
    ) { vm.acceptVoice(); listen() }
    return Capture(
        voice = {
            when {
                !vm.voiceAvailable -> Messages.show("Voice input is not available right now. Type the sentence instead.")
                !voiceAccepted -> explaining = true
                else -> listen()
            }
        },
        camera = { choosing = true },
        gallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
    )
}
