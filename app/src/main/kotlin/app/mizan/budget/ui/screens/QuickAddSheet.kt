package app.mizan.budget.ui.screens

import app.mizan.budget.ui.usualCurrencies
import androidx.compose.material.icons.rounded.ArrowDropDown
import app.mizan.budget.ui.MizanDialog
import app.mizan.budget.ui.LinkButton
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Savings
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.mizan.budget.ui.BottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.DateDialog
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.hairline
import app.mizan.budget.ui.SheetMessages
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.largeText
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.FamilySpace
import app.mizan.core.domain.Account
import app.mizan.core.domain.Category
import app.mizan.core.domain.TxType
import app.mizan.core.math.BucketLevel
import app.mizan.core.math.BucketMath
import app.mizan.core.math.Currencies
import app.mizan.core.math.Deduction
import app.mizan.core.math.FamilyAction
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.SavingsMath
import app.mizan.core.math.SmallNotes
import app.mizan.core.parsing.AmountParser
import app.mizan.core.parsing.Calculator
import java.io.File

@Composable
fun QuickAddHost(vm: QuickAddViewModel, finance: FinanceState, onClosed: () -> Unit = {}, onSaved: () -> Unit = {}, onOuting: (Long) -> Unit = {}) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    if (!ui.open) return
    val saving by rememberUpdatedState(ui.saving)
    BottomSheet({ if (!saving) { vm.close(); onClosed() } }, hold = { saving }) {
        SheetMessages()
        if (ui.choosing && ui.receipt != null && !ui.scanning) ReceiptChoice(ui, finance, vm, { onOuting(it); onClosed() }) { onSaved(); onClosed() }
        else QuickAddForm(ui, finance, vm) { onSaved(); onClosed() }
    }
}

/** The shop has a card of its own in the app: a quiet reminder with its code one tap away. */
@Composable
private fun CardNudge(payee: String) {
    if (payee.trim().length < 3) return
    val f = fmt
    val wealth = org.koin.androidx.compose.koinViewModel<WealthViewModel>()
    val cards by wealth.cards.collectAsStateWithLifecycle()
    val c = cards.orEmpty().firstOrNull { c -> !c.archived && (c.name.contains(payee.trim(), true) || payee.contains(c.name, true)) } ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    app.mizan.budget.ui.Chip((if (c.gift) t("Gift card: %1 left", f.money(c.balance ?: 0, c.currency.ifEmpty { f.baseCurrency })) else c.points?.let { t("Your card here has %1 points", f.digits("$it")) } ?: t("You have a card for this shop")), icon = Icons.Rounded.CreditCard, modifier = Modifier.testTag("card_nudge")) { open = true }
    if (open) CodeSheet(c, wealth, app.mizan.budget.data.Clock.today(), { open = false }) { open = false }
}

@Composable
private fun QuickAddForm(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, onDone: () -> Unit) {
    val f = fmt
    val currency = s.account(ui.accountId)?.currency ?: s.settings.baseCurrency
    val amount = vm.amount(ui, currency)
    var pickDate by remember { mutableStateOf(false) }
    var impulse by remember { mutableStateOf(false) }
    // A tap on "Note" brings the field up from below the categories, right under the amount, with the keyboard open.
    var noteFirst by rememberSaveable { mutableStateOf(false) }
    val noteFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val note: @Composable () -> Unit = {
        TextBox(ui.note, { v -> vm.set { it.copy(note = v.take(app.mizan.budget.data.RoomLedgerRepository.NOTE)) } }, t("Note (optional)"), Modifier.focusRequester(noteFocus).testTag("quick_note"), singleLine = false)
    }
    val capture = rememberCapture(vm, s.settings.voiceNoticeSeen)
    if (ui.batch.isNotEmpty()) return BatchForm(ui, s, vm, onDone)
    val families by vm.families.collectAsStateWithLifecycle()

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
                Text(if (ui.editId != 0L) t("Edit entry") else if (ui.deposit) t("Deposit to account") else t(ui.mode.title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton({ vm.set { it.copy(typing = !it.typing) } }) { Icon(Icons.Rounded.Keyboard, t("Type a sentence")) }
                IconButton(capture.voice) { Icon(Icons.Rounded.Mic, t("Add by voice")) }
                Box {
                    var scanning by remember { mutableStateOf(false) }
                    IconButton({ scanning = true }) { Icon(Icons.Rounded.DocumentScanner, t("Scan receipt")) }
                    androidx.compose.material3.DropdownMenu(scanning, { scanning = false }) {
                        androidx.compose.material3.DropdownMenuItem({ Text(t("Scan with the camera")) }, { scanning = false; capture.camera() }, Modifier.testTag("scan_camera"), leadingIcon = { Icon(Icons.Rounded.DocumentScanner, null) })
                        androidx.compose.material3.DropdownMenuItem({ Text(t("From the gallery")) }, { scanning = false; capture.gallery() }, Modifier.testTag("scan_from_gallery"), leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null) })
                    }
                }
            }
            // With less to see, only amount, account and category are there at first.
            val rest = !s.settings.simpleMode || ui.more || ui.editId != 0L
            val modes = when { ui.editId == 0L -> EntryMode.entries.toList(); ui.type == TxType.TRANSFER -> emptyList(); else -> listOf(EntryMode.EXPENSE, EntryMode.INCOME) }
            if (modes.isNotEmpty()) Segments(modes, ui.mode, { f.t(it.label) }, { "type_" + it.name.lowercase() }) { vm.mode(it, s) }
            when (ui.mode) { EntryMode.SAVINGS -> Hint(t("This is not spending. The money stays yours.")); EntryMode.TRANSFER -> Hint(t("From one of your accounts to another. It does not count as spending.")); else -> Unit }
            if (ui.typing) SentenceBox(vm::sentence)
            if (ui.listening) ListeningCard(ui.heard) { vm.stopListening() }
            if (ui.scanning) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(Modifier.size(22.dp)); Text(t("Reading the receipt on this phone…")) }
            if (ui.pages.isNotEmpty()) ScanStrip(ui.pages, { capture.edit(ui.pages, it) }, { vm.set { it.copy(pages = emptyList()) } })

            val pinned = s.shortcuts
            if (!ui.started && pinned.isNotEmpty()) Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pinned.forEach { x -> Chip(x.name, icon = Icons.Rounded.Bolt) { vm.openTemplate(x) } }
            }

            if (!s.settings.simpleMode && !ui.started && !ui.typing && ui.editId == 0L && ui.mode == EntryMode.EXPENSE) Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(t("Several at once"), icon = Icons.Rounded.PlaylistAdd, modifier = Modifier.testTag("quick_several")) { vm.set { it.copy(typing = true) } }
                Chip(t("Deposit to account"), icon = Icons.Rounded.AddCard, modifier = Modifier.testTag("quick_deposit")) { vm.openDeposit() }
            }
            if (ui.deposit) Text(t("Which account?"), style = MaterialTheme.typography.titleSmall)

            AmountDisplay(ui, ui.currency ?: currency, ui.currency?.let { vm.said(ui, it) } ?: amount, s) { vm.typeIn(it) }
            if (ui.currency != null && ui.currency != currency && amount != null) Hint(t("That is %1 from %2, at today's rate.", f.money(amount, currency, reveal = true), s.account(ui.accountId)?.name.orEmpty()), Modifier.fillMaxWidth().testTag("qa_converted"))
            if (ui.shareWays > 1 && ui.splits.isEmpty() && amount != null) Hint(t("Shared by %1. Only your share counts as spending: %2", f.digits("${ui.shareWays}"), f.money(MoneyMath.splitEvenly(amount, ui.shareWays)[0], currency)), Modifier.fillMaxWidth().testTag("shared_hint"))

            // Above the long list of categories, where it is seen before saving.
            vm.deduction(ui, s)?.let { DeductionCard(it, ui.coverFrom, s) { id -> vm.set { it.copy(coverFrom = id) } } }

            // Nothing to add a tip to or to share before there is an amount.
            if (ui.expression.isNotEmpty()) Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // "25" in dinars is nearly always 25 000.
                if (ui.currency == null && ui.expression.all(Char::isDigit)) amount?.let { SmallNotes.thousands(it, currency) }?.let { v ->
                    Chip(f.money(v, currency, reveal = true), selected = true, icon = Icons.Rounded.Bolt, modifier = Modifier.testTag("thousands")) { vm.set { it.copy(expression = it.expression + "000") } }
                }
                if (!noteFirst) Chip(ui.note.ifBlank { t("Note") }.let { if (it.length > 18) it.take(17) + "…" else it }, selected = ui.note.isNotBlank(), icon = Icons.AutoMirrored.Rounded.Notes, modifier = Modifier.testTag("note_chip")) { noteFirst = true }
                if (ui.type == TxType.EXPENSE) listOf("÷2", "÷3", "÷4", "+5%", "+10%", "+15%").forEach { c -> Chip("\u2066" + f.digits(c) + "\u2069") { vm.adjust(c) } }
            }

            if (noteFirst) { note(); LaunchedEffect(Unit) { runCatching { noteFocus.requestFocus() } } }

            val accounts = s.activeAccounts.sortedByDescending { it.pinned }
            if (ui.savings) SavingsPlace(ui, s, vm, currency, accounts)
            else if (ui.type == TxType.TRANSFER) {
                Picker(t("From"), accounts, s.account(ui.accountId), { it.name }) { a -> vm.account(a?.id, s) }
                Picker(t("To"), accounts.filter { it.id != ui.accountId }, s.account(ui.toAccountId), { it.name }) { a -> vm.set { it.copy(toAccountId = a?.id, toAmount = null, rate = "") } }
                val to = s.account(ui.toAccountId)
                if (to != null && to.currency != currency) androidx.compose.runtime.key(ui.accountId, ui.toAccountId, ui.expression) { AmountBox(ui.toAmount, { v -> vm.set { it.copy(toAmount = v) } }, t("Amount received, if you know it"), to.currency) }
            } else {
                ChoiceChips(accounts, s.account(ui.accountId), { it.name }) { a -> vm.account(a.id, s) }
                if (ui.splits.isEmpty()) CategoryPicker(s, ui.type, ui.categoryId) { id -> vm.set { it.copy(categoryId = id, guessed = false, coverFrom = null) } }
                if (rest || ui.payee.isNotBlank()) TextBox(ui.payee, vm::payee, if (ui.type == TxType.INCOME) t("Received from") else t("Paid to"))
                if (ui.type == TxType.EXPENSE) CardNudge(ui.payee)
                if (rest && ui.suggestions.isNotEmpty()) Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.suggestions.take(5).forEach { x -> Chip(x.payee) { vm.choose(x, s) } }
                }
            }
            if (rest || ui.date != s.today) Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Today", 1 to "Yesterday", 2 to "2 days ago").forEach { (back, name) -> Chip(f.t(name), ui.date == s.today.plusDays(-back)) { vm.set { it.copy(date = s.today.plusDays(-back)) } } }
                Chip(if (s.today.daysUntil(ui.date) in -2..0) t("Other date") else f.date(ui.date), s.today.daysUntil(ui.date) !in -2..0) { pickDate = true }
            }
            if (!noteFirst && (ui.more || ui.savings || ui.note.isNotBlank())) note()
            if (!ui.savings) Chip(if (ui.more) t("Less") else t("More"), icon = if (ui.more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, modifier = Modifier.testTag("quick_more")) { vm.set { it.copy(more = !it.more) } }
            AnimatedVisibility(ui.more && !ui.savings) { MoreOptions(ui, s, vm, currency, amount, families) }
        }
        // Two keyboards on top of each other leave no room for what is being typed.
        if (!keyboardOpen()) Keypad(vm::key)
        // The rate box is in the folded part, so a missing rate has to open it.
        val rateNeeded = vm.rateCurrency(ui, s)?.takeIf { it in s.missingRates && ui.rate.isBlank() && ui.toAmount == null }
        LaunchedEffect(rateNeeded) { if (rateNeeded != null) vm.set { it.copy(more = true) } }
        val ready = amount != null && ui.accountId != null && !ui.saving && (ui.splits.isEmpty() || (vm.remaining(ui, currency) == 0L && ui.splits.all { it.amount > 0 })) && (ui.savings || ui.type != TxType.TRANSFER || ui.toAccountId != null)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // With large letters there is room for one button, and that is the one everybody needs.
            if (ui.editId == 0L && !largeText) OutlinedButton({ vm.save(andNew = true) }, Modifier.heightIn(min = 52.dp), enabled = ready) { Text(t("Save and add another")) }
            val haptics = LocalHapticFeedback.current
            Button({ haptics.performHapticFeedback(HapticFeedbackType.Confirm); if (vm.isImpulse(ui, s)) impulse = true else vm.save(onDone = onDone) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("quick_save"), enabled = ready) {
                // A gray button that keeps quiet leaves people guessing.
                Text(when { ready || ui.saving -> t("Save"); amount == null -> t("Type an amount"); ui.accountId == null -> t("Choose an account"); ui.type == TxType.TRANSFER && !ui.savings && ui.toAccountId == null -> t("Choose where it goes"); else -> t("Save") }, maxLines = 1)
            }
        }
    }
    ui.twice?.let { x -> TwiceDialog(x, vm, onDone) }
    if (impulse) MizanDialog(
        { impulse = false }, title = { Text(t("Buy it now or sleep on it?")) }, text = { Text(t("This is above the limit you set for spontaneous purchases.")) },
        confirmButton = { TextButton({ impulse = false; vm.wait(onDone) }) { Text(t("Wait first")) } }, dismissButton = { TextButton({ impulse = false; vm.save(onDone = onDone) }) { Text(t("Save anyway")) } },
    )
    if (pickDate) DateDialog(ui.date, { pickDate = false }) { d -> vm.set { it.copy(date = d) } }
}

/** What was understood from one sentence, one line for each entry. */
@Composable
private fun BatchForm(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, onDone: () -> Unit) {
    val f = fmt
    Column(Modifier.fillMaxWidth().navigationBarsPadding().semantics { testTagsAsResourceId = true }) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("%1 entries", f.digits("${ui.batch.size}")), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Hint(t("This is what Mizan understood. Correct a category or remove a line, then save all of them."))
            // "50 coffee and 120 gas" in dinars is nearly always 50,000 and 120,000.
            val thousands = ui.batch.map { d -> SmallNotes.thousands(d.amount, s.account(d.accountId)?.currency ?: s.settings.baseCurrency) }
            if (thousands.isNotEmpty() && thousands.all { it != null }) Chip(thousands.take(3).mapIndexed { i, v -> f.money(v!!, s.account(ui.batch[i].accountId)?.currency ?: s.settings.baseCurrency, reveal = true) }.joinToString(" · "), selected = true, icon = Icons.Rounded.Bolt, modifier = Modifier.testTag("batch_thousands")) {
                thousands.forEachIndexed { i, v -> vm.changeInBatch(i) { it.copy(amount = v!!) } }
            }
            ui.batch.forEachIndexed { i, d ->
                val account = s.account(d.accountId)
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().testTag("batch_$i")) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(f.money(if (d.type == TxType.INCOME) d.amount else -d.amount, account?.currency ?: s.settings.baseCurrency, signed = d.type == TxType.INCOME, reveal = true), style = MaterialTheme.typography.titleLarge, color = if (d.type == TxType.INCOME) moneyColors.income else MaterialTheme.colorScheme.onSurface)
                                Hint(listOfNotNull(d.payee.ifBlank { null }, account?.name, if (d.date == s.today) t("Today") else f.date(d.date)).joinToString(" · "))
                            }
                            IconButton({ vm.dropFromBatch(i) }, Modifier.testTag("batch_remove_$i")) { Icon(Icons.Rounded.Close, t("Remove")) }
                        }
                        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, d.type), s.category(d.categoryId), none = t("Uncategorized")) { c -> vm.changeInBatch(i) { it.copy(categoryId = c?.id) } }
                    }
                }
            }
        }
        Button({ vm.saveBatch(onDone) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 52.dp).testTag("batch_save"), enabled = !ui.saving) { Text(t("Save all %1", f.digits("${ui.batch.size}"))) }
    }
}

/** Which savings account or goal gets the money. The one used last is chosen already. */
@Composable
private fun SavingsPlace(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, currency: String, accounts: List<Account>) {
    val f = fmt
    var naming by rememberSaveable { mutableStateOf(false) }
    val name = t("Savings")
    LaunchedEffect(name) { vm.set { it.copy(savingsName = name) } }
    val places = accounts.filter { it.savings && it.id != ui.accountId }
    val goals = s.context.goals.filter { it.saved < it.target || it.id == ui.goalId }
    val typed = vm.amount(ui, currency)?.let { a -> ui.accountId?.let { s.context.toBase(it, a) } ?: a }
    if (s.planIncome > 0) {
        val goal = s.limitOf(s.savingsCategory?.id)
        // The usual shares fit side by side; what the monthly goal still asks for stands behind them.
        val rest = goal?.limit?.let { MoneyMath.sub(it, maxOf(0L, s.moved(s.context.period))) }?.takeIf { it > 0 }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("Share of your income"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            typed?.let { a -> MoneyMath.ratioBps(a, s.planIncome) }?.let { Text(t("%1 of income", f.percent(it)), Modifier.testTag("save_share_now"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
        }
        Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SavingsMath.SHARES.forEach { x ->
                val part = SavingsMath.part(s.planIncome, x, shareStep(s.settings.baseCurrency))
                Chip(f.percent(x), typed == part, modifier = Modifier.testTag("save_share_${x / 100}")) { vm.saveShare(part, s) }
            }
            if (rest != null) Chip(t("Rest of this month's goal") + " · " + f.money(rest, reveal = true), typed == rest, modifier = Modifier.testTag("save_rest")) { vm.saveShare(rest, s) }
        }
    }
    Text(t("Where do you save it?"), style = MaterialTheme.typography.titleSmall)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (places.isEmpty()) Chip(name, ui.goalId == null, Icons.Rounded.Savings, Modifier.testTag("save_new")) { vm.place(null, null) }
        places.forEach { a -> Chip(a.name, a.id == ui.toAccountId, Icons.Rounded.Savings, Modifier.testTag("save_account_${a.name}")) { vm.place(a.id, null) } }
        goals.forEach { g -> Chip(g.name, g.id == ui.goalId, Icons.Rounded.Flag, Modifier.testTag("save_goal_${g.name}")) { vm.place(null, g.id) } }
        Chip(t("New goal"), false, Icons.Rounded.Add, Modifier.testTag("new_goal")) { naming = true }
    }
    val goal = s.context.goals.firstOrNull { it.id == ui.goalId }
    val home = s.account(goal?.accountId ?: ui.toAccountId)
    if (goal != null) Hint(t("%1 of %2", f.money(goal.saved), f.money(goal.target)) + if (home?.savings == true) " · " + home.name else "")
    if (goal != null && home?.savings != true) Hint(t("This goal has no savings account, so your account balances stay the same."))
    val sources = accounts.filter { !it.savings && it.id != ui.toAccountId }.ifEmpty { accounts.filter { it.id != ui.toAccountId } }
    if (sources.size > 1) Picker(t("Taken from"), sources, s.account(ui.accountId), { it.name }) { a -> vm.account(a?.id, s) }
    else sources.firstOrNull()?.let { Hint(t("Taken from: %1", it.name)) }
    // With a known rate the app does the sum itself.
    if (home != null && home.savings && home.currency != currency && listOf(home.currency, currency).any { it in s.missingRates }) androidx.compose.runtime.key(ui.accountId, home.id, ui.expression) { AmountBox(ui.toAmount, { v -> vm.set { it.copy(toAmount = v) } }, t("Amount received, if you know it"), home.currency) }
    if (naming) NewGoal(s, vm) { naming = false }
}

@Composable
private fun NewGoal(s: FinanceState, vm: QuickAddViewModel, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf<Long?>(null) }
    FormSheet(t("New goal"), onDismiss, t("Save"), name.isNotBlank() && (target ?: 0) > 0, { vm.newGoal(name, target ?: 0, onDismiss) }, missing = t(if (name.isBlank()) "Type a name first" else "Type an amount")) {
        TextBox(name, { name = it }, t("What are you saving for?"), Modifier.testTag("goal_name"))
        AmountBox(target, { target = it }, t("How much do you need?"), s.settings.baseCurrency, Modifier.testTag("goal_target"))
        Hint(t("You can change the goal later, and add a date or a monthly amount."))
    }
}

@Composable
private fun AmountDisplay(ui: QuickAddUi, currency: String, amount: Long?, s: FinanceState, onCurrency: (String) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf(false) }
    val f = fmt
    val c = Currencies.of(currency)
    val isSum = Calculator.isExpression(ui.expression)
    val color = when (ui.type) { TxType.INCOME -> moneyColors.income; else -> MaterialTheme.colorScheme.onSurface }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("amount_display"), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) {
            val shown = if (ui.expression.isEmpty()) f.digits("0") else if (isSum) f.digits(ui.expression) else grouped(ui.expression, f.settings.easternDigits, f.settings.thousandSeparator, f.settings.decimalSeparator)
            BasicText(
                "\u2066$shown\u2069", style = MaterialTheme.typography.displayMedium.copy(color = if (ui.expression.isEmpty()) MaterialTheme.colorScheme.outline else color, textAlign = TextAlign.Center),
                maxLines = 1, autoSize = TextAutoSize.StepBased(16.sp, 40.sp, 1.sp),
            )
        }
        Box {
            Row(Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Currency")) { choosing = true }.padding(horizontal = 12.dp, vertical = 6.dp).testTag("qa_currency"), verticalAlignment = Alignment.CenterVertically) {
                Text(if (isSum && amount != null) "= " + f.money(amount, currency, reveal = true) else c.code, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(androidx.compose.material.icons.Icons.Rounded.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.DropdownMenu(choosing, { choosing = false }) {
                s.usualCurrencies(currency).forEach { x -> androidx.compose.material3.DropdownMenuItem({ Text(x) }, { choosing = false; onCurrency(x) }, Modifier.testTag("qa_in_$x")) }
                androidx.compose.material3.DropdownMenuItem({ Text(t("Other")) }, { choosing = false; other = true })
            }
        }
        if (other) app.mizan.budget.ui.CurrencyDialog({ other = false }) { other = false; onCurrency(it) }
    }
}

/** Thousands separators while typing, without touching the raw expression. */
internal fun grouped(e: String, eastern: Boolean, thousands: String, decimal: String): String {
    val whole = e.substringBefore('.').ifEmpty { "0" }
    val body = whole.reversed().chunked(3).joinToString(thousands.reversed()).reversed() + if ('.' in e) decimal + e.substringAfter('.') else ""
    return if (eastern) app.mizan.core.parsing.Numerals.toEastern(body) else body
}

/** The categories used most, one tap away. */
private const val FRONT = 4

/**
 * A field that drops down all categories and their subcategories, and under it the ones used most. Every bucket shows
 * what is left in it, so it is clear where the money comes from.
 */
@Composable
fun CategoryPicker(s: FinanceState, type: TxType, selected: Long?, onPick: (Long?) -> Unit) {
    val all = remember(s.categories, type) { QuickAddViewModel.categoriesFor(s.activeCategories, type) }
    val front = remember(s.transactions, all) { QuickAddViewModel.often(s, all).take(FRONT) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CategoryBox(s, all, s.category(selected), none = t("Uncategorized")) { onPick(it?.id) }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            front.forEach { c -> CategoryTile(c, s, c.id == selected, Modifier.weight(1f)) { onPick(if (c.id == selected) null else c.id) } }
        }
    }
}

@Composable
private fun CategoryTile(c: Category, s: FinanceState, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val f = fmt
    val own = s.buckets[c.id]
    val spoken = own?.let { f.t("%1, %2 left", f.t(c.name), f.money(it.remaining)) }
    Column(
        modifier.clip(MaterialTheme.shapes.small).background(if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .toggleable(selected, role = Role.Checkbox) { onClick() }.then(if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken }).heightIn(min = 76.dp).padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CategoryDot(c.icon, c.color, size = 42.dp, id = c.id)
        androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
        Text(f.t(c.name), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
        if (own != null) Text(
            f.compact(own.remaining), style = MaterialTheme.typography.labelSmall, maxLines = 1,
            color = when (own.level) { BucketLevel.EXHAUSTED -> moneyColors.expense; BucketLevel.NEAR -> moneyColors.warning; else -> MaterialTheme.colorScheme.onSurfaceVariant },
        )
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
                Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        TextBox(text, { text = it }, t("For example: 50 coffee and 120 gas"), Modifier.weight(1f).testTag("sentence"))
        LinkButton({ onDone(text) }, enabled = text.isNotBlank()) { Text(t("Fill in")) }
    }
}

@Composable
private fun MoreOptions(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, currency: String, amount: Long?, families: List<app.mizan.core.data.FamilyHead>) {
    val f = fmt
    var tagName by rememberSaveable { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    var templateName by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
        val open = families.filter { FamilyRepository.can(it.role, if (ui.type == TxType.INCOME) FamilyAction.ADD_INCOME else FamilyAction.ADD_EXPENSE) }
        val chosen = open.firstOrNull { it.id == ui.familyId } ?: open.firstOrNull { it.open } ?: open.firstOrNull()
        if (chosen != null && ui.type != TxType.TRANSFER) {
            SwitchRow(t("Share with family"), ui.familyShare, t("Copies the amount, the day and the category to %1. Your accounts stay private.", chosen.name)) { v -> vm.set { it.copy(familyShare = v, familyId = chosen.id) } }
            if (ui.familyShare && open.size > 1) ChoiceChips(open, chosen, { it.name }) { x -> vm.set { it.copy(familyId = x.id) } }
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
        if (naming) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextBox(templateName, { templateName = it }, t("Name of the shortcut"), Modifier.weight(1f))
            LinkButton({ vm.saveAsShortcut(templateName); naming = false }, enabled = templateName.isNotBlank()) { Text(t("Save")) }
        } else LinkButton({ templateName = ui.payee; naming = true }) { Text(t("Save as 1-tap shortcut")) }
    }
}

@Composable
private fun SplitEditor(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, currency: String, amount: Long?) {
    val f = fmt
    if (ui.splits.isEmpty()) {
        LinkButton({
            val total = amount ?: 0
            vm.set { it.copy(shareWays = 1, splits = MoneyMath.splitEvenly(total, 2).mapIndexed { i, v -> SplitRow(categoryId = if (i == 0) it.categoryId else null, amount = v) }) }
        }, enabled = amount != null && amount > 1) { Text(t("Split across categories")) }
        return
    }
    val categories = QuickAddViewModel.categoriesFor(s.activeCategories, ui.type)
    Text(t("Split across categories"), style = MaterialTheme.typography.titleSmall)
    ui.splits.forEach { row ->
        fun change(edit: (SplitRow) -> SplitRow) = vm.set { u -> u.copy(splits = u.splits.map { if (it.key == row.key) edit(it) else it }) }
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, border = app.mizan.budget.ui.style.hair) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CategoryBox(s, categories, s.category(row.categoryId), Modifier.weight(1f), none = t("Uncategorized")) { c -> change { it.copy(categoryId = c?.id) } }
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
        Text(t("Left to divide: %1", f.money(left, currency, reveal = true)), Modifier.weight(1f).testTag("split_remaining"), color = if (left == 0L) moneyColors.income else moneyColors.expense, style = MaterialTheme.typography.titleSmall)
        LinkButton({ vm.set { it.copy(splits = it.splits + SplitRow(amount = maxOf(0, left))) } }) { Text(t("Add part")) }
    }
}

@Composable
private fun ListeningCard(heard: String, onStop: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Mic, null)
            Text(heard.ifEmpty { t("Listening. Try: lunch 12,000 yesterday") }, Modifier.weight(1f))
            LinkButton(onStop) { Text(t("Stop")) }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun keyboardOpen(): Boolean = WindowInsets.isImeVisible

/** Always laid out left to right, as calculators are in Arabic too. */
@Composable
internal fun Keypad(onKey: (String) -> Unit) {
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
                                .background(if (operator) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer).hairline(MaterialTheme.shapes.small)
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

private class Capture(val voice: () -> Unit, val camera: () -> Unit, val gallery: () -> Unit, val edit: (List<app.mizan.budget.scan.ScanPage>, Int) -> Unit)

@Composable
private fun rememberCapture(vm: QuickAddViewModel, voiceAccepted: Boolean): Capture {
    val context = LocalContext.current
    val language = fmt.strings.language
    val scanner = rememberScanner(vm::scanned)
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.listen(language) else Messages.show("Microphone access is off. You can turn it on in the phone's settings.") }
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
        camera = scanner.camera, gallery = scanner.gallery, edit = scanner.edit,
    )
}
