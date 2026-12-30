package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.AlertDialog
import app.mizan.budget.ui.Button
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.fullName
import app.mizan.budget.ui.t
import app.mizan.core.domain.Transaction
import app.mizan.core.math.CalendarDate

/** After a scan: deduct it as understood, decide by hand, or only keep the paper. */
@Composable
internal fun ReceiptChoice(ui: QuickAddUi, s: FinanceState, vm: QuickAddViewModel, onOuting: (Long) -> Unit, onDone: () -> Unit) {
    val f = fmt
    val r = ui.receipt?.parsed ?: return
    var fixing by rememberSaveable { mutableStateOf(false) }
    var word by rememberSaveable { mutableStateOf<String?>(null) }
    if (fixing) app.mizan.budget.ui.FormSheet(t("Tap what was misread"), { fixing = false }) {
        Hint(t("Correct it once. The next receipt from this shop is then read right."))
        (listOfNotNull(r.merchant) + r.lines.map { it.name }).distinct().forEach { x -> ListRow(x, onClick = { word = x }) }
    }
    word?.let { x ->
        var right by rememberSaveable(x) { mutableStateOf(x) }
        app.mizan.budget.ui.FormSheet(x, { word = null }, t("Save"), right.isNotBlank() && right.trim() != x, { vm.correctWord(x, right); word = null }) { TextBox(right, { right = it.take(60) }, t("What it says"), Modifier.testTag("right_word")) }
    }
    var keeping by rememberSaveable { mutableStateOf(false) }
    val currency = s.account(ui.accountId)?.currency ?: s.settings.baseCurrency
    val amount = vm.amount(ui, currency)
    val category = s.category(ui.categoryId)
    val me = t("Me")
    Column(Modifier.fillMaxWidth().navigationBarsPadding().semantics { testTagsAsResourceId = true }.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).testTag("receipt_choice"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (keeping) t("Keep the receipt only") else t("What should happen with this receipt?"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        ScanStrip(ui.pages, { }, { vm.close(); onDone() })
        if (keeping) return@Column KeepForm(ui, vm, onDone)
        SectionCard {
            ListRow(r.merchant ?: ui.payee.ifBlank { f.t("Receipt") }, subtitle = listOfNotNull(f.date(ui.date), if (r.lines.isNotEmpty()) f.t("%1 items", f.digits("${r.lines.size}")) else null).joinToString(" · "), trailing = { Text(amount?.let { f.money(it, currency, reveal = true) } ?: t("No total found"), Modifier.testTag("receipt_total"), style = MaterialTheme.typography.titleMedium) })
            // "30,000 Groceries + 15,000 Household"
            if (ui.splits.size > 1) Hint(ui.splits.groupBy { it.categoryId }.map { (id, l) -> f.money(l.sumOf { it.amount }, currency) + " " + (s.category(id)?.name?.let(f::t) ?: f.t("Uncategorized")) }.joinToString(" + "), Modifier.testTag("receipt_parts"))
            LinkButton({ fixing = true }, Modifier.testTag("fix_words")) { Text(t("Something misread?")) }
            r.missing?.takeIf { it != 0L && r.lines.size > 1 }?.let { Hint(t("The lines and the total differ by %1. A line may not have been readable.", f.money(kotlin.math.abs(it), r.currency))) }
        }
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CategoryDot(category?.icon, category?.color ?: 0xFF577590.toInt(), id = category?.id)
                Column(Modifier.weight(1f)) {
                    Text(if (ui.splits.size > 1) t("%1 categories", f.digits("${ui.splits.mapNotNull { it.categoryId }.distinct().size}")) else category?.let { s.fullName(it, f) } ?: t("Uncategorized"), Modifier.testTag("receipt_category"), style = MaterialTheme.typography.titleSmall)
                    Hint(t("from %1", s.account(ui.accountId)?.name.orEmpty()))
                }
            }
            Button({ vm.save(onDone = onDone) }, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 52.dp).testTag("receipt_auto"), enabled = amount != null && ui.accountId != null && !ui.saving) { androidx.compose.material3.Icon(Icons.Rounded.AutoAwesome, null, Modifier.padding(end = 8.dp)); Text(t("Deduct it like this")) }
        }
        SectionCard {
            androidx.compose.foundation.layout.Box(Modifier.testTag("receipt_manual")) { NavRow(t("Choose myself"), Icons.Rounded.EditNote, t("Account, category, split and note")) { vm.chooseMyself() } }
            androidx.compose.foundation.layout.Box(Modifier.testTag("receipt_outing")) { NavRow(t("Send to My outings"), Icons.Rounded.Restaurant, t("Several people had something on it")) { vm.toOuting(r.merchant ?: f.t("Shared bill"), me, onOuting) } }
            androidx.compose.foundation.layout.Box(Modifier.testTag("receipt_keep")) { NavRow(t("Keep the receipt only"), Icons.Rounded.Inventory2, t("Photo, words and warranty. No balance changes.")) { keeping = true } }
        }
    }
}

@Composable
private fun KeepForm(ui: QuickAddUi, vm: QuickAddViewModel, onDone: () -> Unit) {
    val r = ui.receipt?.parsed ?: return
    var merchant by rememberSaveable { mutableStateOf(r.merchant.orEmpty()) }
    var date by remember { mutableStateOf(r.date ?: Clock.today()) }
    var note by rememberSaveable { mutableStateOf("") }
    var until by remember { mutableStateOf<CalendarDate?>(null) }
    TextBox(merchant, { merchant = it.take(60) }, t("Shop"), Modifier.testTag("keep_shop"))
    DateBox(t("Date"), date) { d -> d?.let { date = it } }
    WarrantyPicker(date, until) { until = it }
    TextBox(note, { note = it.take(500) }, t("Note (optional)"), Modifier.testTag("keep_note"), singleLine = false)
    Button({ vm.keepOnly(merchant, date, note, until, onDone) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("keep_save")) { Text(t("Keep it")) }
}

/** The usual lengths as chips, any other day in the field. */
@Composable
internal fun WarrantyPicker(from: CalendarDate, until: CalendarDate?, onChange: (CalendarDate?) -> Unit) {
    val f = fmt
    Text(t("Warranty"), style = MaterialTheme.typography.titleSmall)
    ChoiceChips(listOf(0, 6, 12, 24, 36), if (until == null) 0 else listOf(6, 12, 24, 36).firstOrNull { from.plusMonths(it) == until } ?: -1, { m -> when (m) { 0 -> f.t("None"); 6 -> f.t("6 months"); 12 -> f.t("1 year"); else -> f.t("%1 years", f.digits("${m / 12}")) } }) { m -> onChange(if (m == 0) null else from.plusMonths(m)) }
    DateBox(t("Warranty ends on (optional)"), until, clearable = true, onChange = onChange)
    if (until != null) Hint(t("You are reminded 30 days before."))
}

@Composable
internal fun TwiceDialog(x: Transaction, vm: QuickAddViewModel, onDone: () -> Unit) {
    val f = fmt
    AlertDialog(
        { vm.notTwice() }, title = { Text(t("Write it down twice?")) },
        text = { Text(t("%1 was saved a moment ago with the same amount: %2.", x.payee.ifBlank { f.t("An entry") }, f.money(kotlin.math.abs(x.amount), x.currency, reveal = true))) },
        confirmButton = { TextButton({ vm.notTwice(); vm.save(sure = true, onDone = onDone) }, Modifier.testTag("twice_yes")) { Text(t("Save anyway")) } },
        dismissButton = { TextButton({ vm.notTwice(); vm.close(); onDone() }, Modifier.testTag("twice_no")) { Text(t("It is the same one")) } },
    )
}
