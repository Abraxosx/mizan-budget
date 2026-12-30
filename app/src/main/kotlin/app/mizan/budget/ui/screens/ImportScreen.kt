package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import app.mizan.budget.ui.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.ImportPlan
import app.mizan.core.data.ImportPlanner
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.ErrorKind
import app.mizan.core.domain.TelemetryEvent
import app.mizan.core.domain.TxType
import app.mizan.core.math.Currencies
import app.mizan.core.parsing.Csv
import app.mizan.core.parsing.CsvMapping
import app.mizan.core.parsing.DateOrder
import app.mizan.core.parsing.Ofx
import app.mizan.core.parsing.Qif
import app.mizan.core.parsing.SkippedRow
import app.mizan.core.parsing.StatementCsv
import app.mizan.core.parsing.StatementResult
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

@Immutable
data class ImportUi(
    val fileName: String = "",
    val accountId: Long? = null,
    /** CSV only: raw rows and the column mapping. */
    val rows: List<List<String>> = emptyList(),
    val mapping: CsvMapping? = null,
    val statement: StatementResult? = null,
    val plan: ImportPlan? = null,
    val busy: Boolean = false,
    val imported: Int? = null,
)

class ImportViewModel(
    private val ledger: RoomLedgerRepository,
    private val planning: RoomPlanningRepository,
    private val store: FinanceStore,
    private val backup: BackupManager,
    private val context: Context,
) : MizanViewModel() {
    private val state = MutableStateFlow(ImportUi())
    val ui: StateFlow<ImportUi> = state.asStateFlow()
    private var text = ""

    fun open(uri: Uri) = work {
        state.update { ImportUi(accountId = it.accountId, busy = true) }
        try {
            val s = store.current()
            val name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use(::readLimited) } ?: throw LedgerException("That file could not be read. Try again, or choose another file.")
            text = decode(bytes)
            val account = state.value.accountId ?: s.activeAccounts.firstOrNull()?.id
            state.update { it.copy(fileName = name, accountId = account) }
            val head = text.take(4_000).uppercase()
            if ("<OFX" in head || "<STMTTRN>" in text.uppercase() || "OFXHEADER" in head) plan(Ofx.parse(text, decimals()))
            else if (head.trimStart().startsWith("!TYPE") || head.trimStart().startsWith("!ACCOUNT")) plan(Qif.parse(text, decimals()))
            else {
                val rows = Csv.parse(text)
                if (rows.isEmpty()) throw LedgerException("That file is empty. Choose another file.")
                val saved = planning.importMapping(CsvMapping.signature(rows.first()))?.let(CsvMapping::decode)
                val mapping = saved ?: StatementCsv.guessMapping(rows) ?: CsvMapping(date = 0, description = minOf(1, rows.first().lastIndex), amount = rows.first().lastIndex)
                state.update { it.copy(rows = rows, mapping = mapping) }
                plan(StatementCsv.read(rows, mapping, decimals()))
            }
        } catch (e: Exception) {
            if (e !is LedgerException) Diagnostics.error(ErrorKind.CSV, e)
            throw e
        } finally {
            state.update { it.copy(busy = false) }
        }
    }

    /** Stops reading at the limit, so a wrong file cannot fill the memory. */
    private fun readLimited(input: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > 40_000_000) throw LedgerException("That file is too large for a bank statement. Choose one under 40 MB.")
        }
    }

    /** UTF-8 when it is valid, otherwise the Arabic Windows code page many banks in the region still use. */
    private fun decode(b: ByteArray): String {
        if (b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, Charsets.UTF_16LE)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
        } catch (e: CharacterCodingException) {
            String(b, if (Charset.isSupported("windows-1256")) Charset.forName("windows-1256") else Charsets.ISO_8859_1)
        }
    }

    private suspend fun decimals(): Int = store.current().let { s -> Currencies.of(s.account(state.value.accountId)?.currency ?: s.settings.baseCurrency).decimals }

    private suspend fun plan(statement: StatementResult) {
        val s = store.current()
        val account = state.value.accountId ?: throw LedgerException("Choose an account.")
        val known = ledger.knownFingerprints(ImportPlanner.fingerprints(statement, account))
        val plan = ImportPlanner.plan(statement, account, known, planning.rulesNow(), s.categories, Clock.offset()) { s.context.toBase(account, it) }
        state.update { it.copy(statement = statement, plan = plan, imported = null) }
    }

    fun choose(accountId: Long) = work {
        state.update { it.copy(accountId = accountId) }
        // Another account can mean another currency, so amounts are read again.
        val m = state.value.mapping
        if (m != null) plan(StatementCsv.read(state.value.rows, m, decimals()))
        else if (state.value.statement != null) plan(if ("<STMTTRN>" in text.uppercase()) Ofx.parse(text, decimals()) else Qif.parse(text, decimals()))
    }

    fun remap(change: (CsvMapping) -> CsvMapping) = work {
        val m = change(state.value.mapping ?: return@work)
        state.update { it.copy(mapping = m) }
        plan(StatementCsv.read(state.value.rows, m, decimals()))
    }

    fun run() = work {
        val u = state.value
        val plan = u.plan ?: return@work
        state.update { it.copy(busy = true) }
        try {
            backup.snapshot("import")
            val n = ledger.saveAll(plan.drafts)
            u.mapping?.let { planning.saveImportMapping(CsvMapping.signature(u.rows.first()), u.fileName, it.encode()) }
            state.update { it.copy(imported = n, plan = null, statement = null, rows = emptyList(), mapping = null) }
            val keys = plan.drafts.mapNotNull { it.fingerprint }.toSet()
            Diagnostics.event(TelemetryEvent.IMPORTED)
            Messages.show("Imported: %1", "$n", undo = {
                val ids = ledger.transactions().first().filter { it.fingerprint in keys }.map { it.id }.toSet()
                if (ids.isNotEmpty()) ledger.erase(ids)
            })
        } finally {
            state.update { it.copy(busy = false) }
        }
    }

    fun writeSample(uri: Uri) = work { withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + Csv.sampleTemplate.toByteArray()) } }; Messages.show("Sample saved") }
}

@Composable
fun ImportScreen(s: FinanceState, vm: ImportViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::open) }
    val sample = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { it?.let(vm::writeSample) }
    Screen(t("Import"), onBack, help = HelpPage.IMPORT) { inner ->
        ScreenList(inner) {
            item {
                SectionCard {
                    CardTitle(t("Bank statement"))
                    Hint(t("Download a CSV, OFX or QIF file from your bank and choose it here. Entries that are already in Mizan are skipped."))
                    VSpace(12.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button({ pick.launch(arrayOf("*/*")) }, enabled = !ui.busy) { Text(t("Choose file")) }; OutlinedButton({ sample.launch("mizan-sample.csv") }) { Text(t("Sample CSV")) } }
                    if (ui.fileName.isNotEmpty()) { VSpace(8.dp); Hint(ui.fileName) }
                }
            }
            if (ui.statement == null && ui.imported == null) item { SectionCard { CardTitle(t("What the sample looks like")); Table(Csv.parse(Csv.sampleTemplate)) } }
            ui.imported?.let { n -> item { SectionCard { CardTitle(t("Done")); Text(t("Imported: %1", f.digits("$n"))); LinkButton({ go("transactions") }) { Text(t("See entries")) } } } }
            if (ui.statement != null) item { SectionCard { Picker(t("Into account"), s.activeAccounts, s.account(ui.accountId), { "${it.name} · ${it.currency}" }) { a -> a?.let { vm.choose(it.id) } } } }
            ui.mapping?.let { m ->
                item {
                    val columns = ui.rows.maxOfOrNull { it.size } ?: 0
                    val names: (Int) -> String = { i -> if (m.hasHeader) ui.rows.first().getOrNull(i)?.ifBlank { null } ?: "${i + 1}" else "${i + 1}: ${ui.rows.first().getOrNull(i).orEmpty()}" }
                    val all = (0 until columns).toList()
                    SectionCard {
                        CardTitle(t("Columns"))
                        Table(ui.rows.take(4))
                        VSpace(10.dp)
                        SwitchRow(t("First row is a heading"), m.hasHeader) { v -> vm.remap { it.copy(hasHeader = v) } }
                        Picker(t("Date"), all, m.date, { names(it) }) { v -> v?.let { x -> vm.remap { it.copy(date = x) } } }
                        ChoiceChips(DateOrder.entries.toList(), m.dateOrder, { it.name.toList().joinToString("/") { c -> when (c) { 'D' -> "DD"; 'M' -> "MM"; else -> "YYYY" } } }, Modifier.padding(vertical = 8.dp)) { v -> vm.remap { it.copy(dateOrder = v) } }
                        Picker(t("Description"), all, m.description, { names(it) }) { v -> v?.let { x -> vm.remap { it.copy(description = x) } } }
                        VSpace(8.dp)
                        Picker(t("Amount"), all, m.amount, { names(it) }, none = t("Two columns: money out and money in")) { v -> vm.remap { if (v == null) it.copy(amount = null, debit = it.debit ?: all.lastIndex - 1, credit = it.credit ?: all.lastIndex) else it.copy(amount = v, debit = null, credit = null) } }
                        if (m.amount == null) { VSpace(8.dp); Picker(t("Money out"), all, m.debit, { names(it) }) { v -> vm.remap { it.copy(debit = v) } }; VSpace(8.dp); Picker(t("Money in"), all, m.credit, { names(it) }) { v -> vm.remap { it.copy(credit = v) } } }
                        VSpace(8.dp)
                        Picker(t("Category"), all, m.category, { names(it) }, none = t("None")) { v -> vm.remap { it.copy(category = v) } }
                        SwitchRow(t("Spending is shown as positive numbers"), m.invertSign) { v -> vm.remap { it.copy(invertSign = v) } }
                        Hint(t("This layout is remembered for the next file from the same bank."))
                    }
                }
            }
            ui.plan?.let { p ->
                item {
                    SectionCard {
                        CardTitle(t("Ready to import"))
                        ListRow(t("New entries"), trailing = { Text(f.digits("${p.drafts.size}"), style = MaterialTheme.typography.titleMedium) })
                        ListRow(t("Already in Mizan"), trailing = { Text(f.digits("${p.duplicates}")) })
                        ListRow(t("Rows that could not be read"), trailing = { Text(f.digits("${p.skipped.size}"), color = if (p.skipped.isEmpty()) MaterialTheme.colorScheme.onSurface else moneyColors.warning) })
                        p.skipped.take(5).forEach { r -> Hint(t("Line %1: %2", f.digits("${r.line}"), f.t(when (r.reason) { SkippedRow.Reason.MISSING_COLUMNS -> "columns are missing"; SkippedRow.Reason.BAD_DATE -> "the date is unclear"; SkippedRow.Reason.BAD_AMOUNT -> "the amount is unclear" }))) }
                        VSpace(10.dp)
                        Button(vm::run, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = p.drafts.isNotEmpty() && !ui.busy) { Text(t("Import")) }
                        Hint(t("A safety copy is saved first."), Modifier.padding(top = 6.dp))
                    }
                }
                items(minOf(p.drafts.size, 30)) { i ->
                    val d = p.drafts[i]
                    ListRow(d.payee.ifBlank { "–" }, subtitle = f.date(d.date) + (s.category(d.categoryId)?.let { " · " + f.t(it.name) } ?: ""), trailing = { MoneyText(if (d.type == TxType.INCOME) d.amount else -d.amount, currency = s.account(d.accountId)?.currency ?: s.settings.baseCurrency, signed = true, color = if (d.type == TxType.INCOME) moneyColors.income else MaterialTheme.colorScheme.onSurface) })
                }
            }
        }
    }
}

@Composable
private fun Table(rows: List<List<String>>) {
    androidx.compose.foundation.layout.Column(Modifier.horizontalScroll(rememberScrollState())) {
        rows.forEachIndexed { i, r -> Row(Modifier.padding(vertical = 4.dp)) { r.forEach { c -> Text(c, Modifier.width(120.dp).padding(end = 8.dp), style = if (i == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
    }
}
