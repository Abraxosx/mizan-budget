package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.mizan.budget.backup.ExportFormat
import app.mizan.budget.backup.Exporter
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.DeltaChip
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LegendDot
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.RankedBar
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.StackedBars
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.fullName
import app.mizan.budget.ui.t
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.domain.ReportRow
import app.mizan.core.domain.ReportTable
import app.mizan.core.domain.SpendingReport
import app.mizan.core.domain.Transaction
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Period
import app.mizan.core.math.ReportRange
import app.mizan.core.math.TimeRanges
import app.mizan.core.parsing.AmountParser
import java.io.File
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun rangeName(r: ReportRange) = when (r) {
    ReportRange.THIS_MONTH -> "This month"; ReportRange.LAST_MONTH -> "Last month"; ReportRange.LAST_30 -> "Last 30 days"; ReportRange.LAST_90 -> "Last 90 days"
    ReportRange.LAST_6_MONTHS -> "Last 6 months"; ReportRange.LAST_12_MONTHS -> "Last 12 months"; ReportRange.THIS_YEAR -> "This year"; ReportRange.ALL -> "All time"; ReportRange.CUSTOM -> "Custom range"
}

/** Spending or income of any span: by month, by category, by subcategory, down to the single entries. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportsScreen(s: FinanceState, onBack: () -> Unit, first: String? = null, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var income by rememberSaveable { mutableStateOf(false) }
    var range by rememberSaveable { mutableStateOf(ReportRange.entries.firstOrNull { it.name == first } ?: ReportRange.LAST_6_MONTHS) }
    var from by rememberSaveable { mutableStateOf(TimeRanges.monthOf(s.today).start.toString()) }
    var to by rememberSaveable { mutableStateOf(s.today.toString()) }
    var opened by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var picked by rememberSaveable { mutableStateOf(listOf<Long>()) }
    val period = range.period(s.today, s.analytics.earliest, CalendarDate.parse(from).let { a -> CalendarDate.parse(to).let { b -> Period(minOf(a, b), maxOf(a, b)) } })
    val report by produceState<SpendingReport?>(null, s, income, period) { value = withContext(Dispatchers.Default) { SpendingReport.build(s.analytics, period, income, s.today) } }
    val sideways = rememberScrollState(Int.MAX_VALUE)
    fun records(id: Long?, all: Boolean = false, exact: Boolean = false, span: Period = period) = go("records?from=${span.start}&to=${span.end}&income=$income&all=$all&exact=$exact&category=${id ?: 0}")
    fun name(r: ReportRow) = if (r.name.isEmpty()) f.t("Without a subcategory") else f.t(r.name)
    Screen(t("Reports"), onBack, help = HelpPage.REPORTS, actions = {
        report?.table?.takeIf { it.rows.isNotEmpty() }?.let { x -> IconButton({ scope.launch { share(context, x, f, ::name) } }) { Icon(Icons.Rounded.Share, t("Share as a table")) } }
    }) { inner ->
        ScreenList(inner) {
            item(key = "side") { Segments(listOf(false, true), income, { if (it) t("Income") else t("Spending") }, { if (it) "report_income" else "report_spending" }) { income = it; opened = emptyList(); picked = emptyList() } }
            item(key = "span") { ChoiceChips(ReportRange.entries.toList(), range, { f.t(rangeName(it)) }) { range = it } }
            if (range == ReportRange.CUSTOM) item(key = "custom") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateBox(t("From"), CalendarDate.parse(from), Modifier.weight(1f).testTag("report_from")) { it?.let { d -> from = d.toString() } }
                    DateBox(t("To"), CalendarDate.parse(to), Modifier.weight(1f).testTag("report_to")) { it?.let { d -> to = d.toString() } }
                }
            }
            val r = report ?: return@ScreenList
            val x = r.table
            if (r.parts.isEmpty()) { item(key = "none") { EmptyState(Icons.Rounded.Share, t("Nothing in this range"), t("Choose another range, or add some entries first.")) }; return@ScreenList }
            item(key = "sum") {
                HeroCard {
                    HeroText(f.date(period.start) + " – " + f.date(minOf(period.end, maxOf(s.today, period.start))))
                    BigMoney(r.total, Modifier.testTag("report_total"), color = LocalContentColor.current)
                    HeroText(when {
                        // Cut months would make a wrong monthly average.
                        range == ReportRange.LAST_30 || range == ReportRange.LAST_90 || range == ReportRange.CUSTOM -> t("%1 a day on average, in %2 categories", f.money(r.total / maxOf(1, Period(period.start, maxOf(period.start, minOf(period.end, s.today))).days)), f.digits("${r.parts.size}"))
                        r.months.size > 1 -> t("%1 a month on average, in %2 categories", f.money(r.average), f.digits("${r.parts.size}"))
                        else -> t("In %1 categories", f.digits("${r.parts.size}"))
                    })
                }
            }
            if (r.months.size > 1) item(key = "bars") {
                SectionCard {
                    CardTitle(t("Month by month"))
                    VSpace(6.dp)
                    // The largest categories keep their colour, everything else is one grey part.
                    val large = x.rows.filter { it.top }.take(6)
                    val grey = MaterialTheme.colorScheme.outlineVariant
                    val shown = r.months.takeLast(12)
                    val skipped = r.months.size - shown.size
                    StackedBars(shown.mapIndexed { k, m ->
                        val i = k + skipped
                        val parts = large.mapIndexed { n, row -> BarSegment(row.categoryId ?: 0, row.cells[i], chartColor(row.color, n)) }
                        BarColumn(f.monthShort(m.month.start.month), parts + BarSegment(-1, m.amount - parts.sumOf { it.amount }, grey), f.month(m.month.start) + " " + f.money(m.amount))
                    }.toImmutableList()) { k, _ -> shown.getOrNull(k)?.let { records(null, all = true, span = it.month) } }
                    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        large.forEachIndexed { n, row -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { LegendDot(chartColor(row.color, n)); Text(name(row), style = MaterialTheme.typography.labelSmall) } }
                        if (x.rows.count { it.top } > large.size) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { LegendDot(grey); Text(t("Everything else"), style = MaterialTheme.typography.labelSmall) }
                    }
                    VSpace(6.dp)
                    r.months.reversed().forEach { m ->
                        ListRow(f.month(m.month.start), subtitle = if (m.month.end > s.today) t("so far") else null, onClick = { records(null, all = true, span = m.month) }, trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { DeltaChip(m.change, goodWhenUp = income); Text(f.money(m.amount), style = MaterialTheme.typography.titleSmall) }
                        })
                    }
                }
            }
            item(key = "parts") {
                SectionCard {
                    CardTitle(t("By category"), action = t("All entries"), onAction = { records(null, all = true) })
                    val max = r.parts.maxOf { it.amount }
                    r.parts.forEachIndexed { i, p ->
                        val id = p.categoryId ?: 0
                        val open = id in picked
                        RankedBar(f.t(p.name) + if (p.parts.isEmpty()) "" else if (open) "  −" else "  +", f.money(p.amount), t("%1 of the total", f.percent(p.shareOfAll)) + (p.change?.let { " · " + f.percent(it, signed = true) } ?: ""), p.amount, max, chartColor(p.color, i), Modifier.testTag("part_${p.name}")) {
                            if (p.parts.isEmpty()) records(p.categoryId) else picked = if (open) picked - id else picked + id
                        }
                        if (open) Column(Modifier.padding(start = 16.dp)) {
                            p.parts.forEach { c ->
                                ListRow(if (c.name.isEmpty()) t("Without a subcategory") else f.t(c.name), Modifier.testTag("sub_${c.name}"), subtitle = t("%1 of %2 · %3 of everything", f.percent(c.shareOfParent), f.t(p.name), f.percent(c.shareOfAll)), onClick = { records(c.categoryId, exact = true) }, trailing = { Text(f.money(c.amount), style = MaterialTheme.typography.titleSmall) })
                            }
                            LinkButton({ records(p.categoryId) }, Modifier.testTag("all_${p.name}")) { Text(t("All %1 entries", f.digits("${p.count}"))) }
                        }
                    }
                }
            }
            item(key = "table") {
                SectionCard {
                    CardTitle(t("By category and month"))
                    VSpace(6.dp)
                    // The names stay in place while the months move under one scroll.
                    val rows = x.rows.filter { it.top || it.parent in opened }
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.width(124.dp)) {
                            Cell("", strong = true)
                            rows.forEach { row ->
                                val parts = row.top && x.rows.any { !it.top && it.parent == row.categoryId }
                                Row(Modifier.height(ROW).fillMaxWidth().clickable { if (parts) { val id = row.categoryId ?: 0; opened = if (id in opened) opened - id else opened + id } else records(row.categoryId, exact = !row.top) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (row.top) LegendDot(chartColor(row.color, 0))
                                    Text(name(row) + if (parts) (if (row.categoryId in opened) "  −" else "  +") else "", Modifier.padding(start = if (row.top) 0.dp else 14.dp, end = 4.dp), style = if (row.top) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Cell(t("Total"), strong = true, left = true)
                            Cell(t("Against the month before"), faint = true, left = true)
                        }
                        Column(Modifier.weight(1f).horizontalScroll(sideways)) {
                            Row { x.columns.forEach { p -> Cell(f.monthShort(p.start.month), strong = true) }; Cell(t("Average"), strong = true); Cell(t("Total"), strong = true) }
                            rows.forEach { row ->
                                Row {
                                    row.cells.forEachIndexed { i, v -> Cell(if (v == 0L) "–" else f.bare(v), faint = v == 0L) { records(row.categoryId, exact = !row.top, span = x.columns[i]) } }
                                    Cell(f.bare(row.average), faint = true); Cell(f.bare(row.total), strong = row.top)
                                }
                            }
                            HorizontalDivider()
                            Row { x.totals.forEach { v -> Cell(f.bare(v), strong = true) }; Cell(f.bare(x.average), strong = true); Cell(f.bare(x.total), strong = true) }
                            Row { r.months.forEach { m -> Cell(m.change?.let { f.percent(it, signed = true) } ?: "–", faint = true) } }
                        }
                    }
                }
            }
            item(key = "more") { SectionCard { NavRow(t("Export"), Icons.Rounded.Share, t("Every entry as Excel, CSV or PDF")) { go("export") } } }
        }
    }
}

private enum class RecordOrder(val title: String) { NEWEST("Newest first"), OLDEST("Oldest first"), LARGEST("Largest first"), SMALLEST("Smallest first") }

/** The entries behind one figure of a report, and nothing else: they add up to exactly that figure. */
@Composable
fun RecordsScreen(s: FinanceState, period: Period, income: Boolean, categoryId: Long?, all: Boolean, exact: Boolean, onBack: () -> Unit, onEdit: (Long) -> Unit, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var word by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(RecordOrder.NEWEST) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    val entries by produceState<List<Transaction>?>(null, s, period, income, categoryId, all, exact) { value = withContext(Dispatchers.Default) { SpendingReport.build(s.analytics, period, income, s.today).records(s.transactions + s.starting, categoryId, all, exact) } }
    // Only the part of a split purchase that belongs here.
    val amounts = remember(s, period, income, categoryId, all, exact) { s.analytics.linesIn(period).filter { it.isIncome == income && (all || it.categoryId == categoryId || !exact && categoryId != null && s.analytics.topLevel(it.categoryId) == categoryId) }.groupBy { it.transactionId }.mapValues { (_, l) -> l.sumOf { if (income) it.income else it.spend } } }
    val shown = remember(entries, word, order) {
        val w = KnowledgeBase.fold(word.trim().lowercase())
        fun has(x: String?) = x != null && KnowledgeBase.fold(x.lowercase()).contains(w)
        entries.orEmpty().filter { x -> w.isEmpty() || has(x.payee) || has(x.note) || has(s.account(x.accountId)?.name) || has(s.category(x.categoryId)?.let { s.fullName(it, f) }) || x.tagIds.any { id -> has(s.tags.firstOrNull { it.id == id }?.name) } || f.bare(amounts[x.id] ?: 0).replace(",", "").contains(w.replace(",", "")) }
            .let { l -> when (order) { RecordOrder.NEWEST -> l.sortedByDescending { it.utcMillis }.sortedByDescending { it.date }; RecordOrder.OLDEST -> l.sortedBy { it.utcMillis }.sortedBy { it.date }; RecordOrder.LARGEST -> l.sortedByDescending { amounts[it.id] ?: 0 }; RecordOrder.SMALLEST -> l.sortedBy { amounts[it.id] ?: 0 } } }
    }
    val title = if (all) (if (income) t("Income") else t("Spending")) else s.category(categoryId)?.let { s.fullName(it, f) } ?: t("Uncategorized")
    Screen(title, onBack, help = HelpPage.REPORTS, actions = { if (shown.isNotEmpty()) IconButton({ exporting = true }, Modifier.testTag("export_records")) { Icon(Icons.Rounded.Share, t("Export")) } }) { inner ->
        ScreenList(inner) {
            item(key = "sum") {
                HeroCard {
                    HeroText(f.date(period.start) + " – " + f.date(period.end))
                    BigMoney(shown.sumOf { amounts[it.id] ?: 0 }, Modifier.testTag("records_total"), color = LocalContentColor.current)
                    HeroText(t("%1 entries", f.digits("${shown.size}")))
                }
            }
            item(key = "search") { TextBox(word, { word = it }, t("Search name, note, account, tag or amount"), Modifier.testTag("records_search")) }
            item(key = "order") { ChoiceChips(RecordOrder.entries.toList(), order, { f.t(it.title) }) { order = it } }
            if (entries != null && shown.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Search, t("Nothing found"), t("Try another word.")) }
            items(shown, { it.id }) { x ->
                SectionCard(onClick = { go(if (x.id < 0) "accounts" else "tx/${x.id}") }) {
                    val c = s.category(x.categoryId)
                    val tags = x.tagIds.mapNotNull { id -> s.tags.firstOrNull { it.id == id }?.name }
                    ListRow(if (x.id < 0) t("Starting balance") else x.payee.ifBlank { c?.let { s.fullName(it, f) } ?: t("Uncategorized") }, Modifier.testTag("record_${x.id}"), subtitle = listOfNotNull(f.date(x.date), s.account(x.accountId)?.name, c?.takeIf { it.id != categoryId }?.let { f.t(it.name) }).joinToString(" · "), leading = { CategoryDot(c?.icon, c?.color ?: 0, id = c?.id) }, trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.money(amounts[x.id] ?: 0), style = MaterialTheme.typography.titleSmall)
                            if (x.id > 0) IconButton({ onEdit(x.id) }, Modifier.testTag("edit_${x.id}")) { Icon(Icons.Rounded.Edit, t("Edit"), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    })
                    if (x.note.isNotBlank()) Hint(x.note)
                    if (tags.isNotEmpty()) Hint(tags.joinToString(" ") { "#$it" })
                }
            }
        }
    }
    if (exporting) FormSheet(t("Export these entries"), { exporting = false }) {
        Hint(t("Anyone who opens this file can read your entries. To keep your data safe, save an encrypted backup instead."))
        ExportFormat.entries.forEach { x -> OutlinedButton({ exporting = false; scope.launch { send(context, s, f, x, period, shown.mapTo(HashSet()) { it.id }) } }, Modifier.fillMaxWidth().testTag("records_${x.extension}")) { Text(when (x) { ExportFormat.CSV -> "CSV"; ExportFormat.XLSX -> "Excel"; ExportFormat.PDF -> "PDF" }) } }
    }
}

private suspend fun send(context: Context, s: FinanceState, f: Formatter, format: ExportFormat, period: Period, ids: Set<Long>) = try {
    val uri = withContext(Dispatchers.IO) {
        val file = File(File(context.cacheDir, "capture").apply { mkdirs() }, "mizan-${period.start}-${period.end}.${format.extension}")
        file.outputStream().use { Exporter(s, f).write(format, period, it, ids) }
        FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }
    val send = Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, uri) }
    context.startActivity(Intent.createChooser(send, null))
} catch (e: android.content.ActivityNotFoundException) {
    Messages.show("No app was found that can take this file.")
} catch (e: java.io.IOException) {
    Messages.show("There is not enough free storage. Free up some space, then try again.")
}

private val ROW = 44.dp

@Composable
private fun Cell(text: String, strong: Boolean = false, faint: Boolean = false, left: Boolean = false, onClick: (() -> Unit)? = null) = Row(
    Modifier.height(ROW).width(if (left) 124.dp else 76.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
) { Text(text, Modifier.fillMaxWidth(), style = if (strong) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall, fontWeight = if (strong) FontWeight.SemiBold else null, color = if (faint) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, textAlign = if (left) TextAlign.Start else TextAlign.End, maxLines = 1) }

/** The same table as a file any spreadsheet opens. */
private suspend fun share(context: Context, x: ReportTable, f: Formatter, name: (ReportRow) -> String) {
    val decimals = Currencies.of(f.baseCurrency).decimals
    fun cell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
    val text = buildString {
        append('\uFEFF')
        appendLine((listOf(f.t("Category"), f.t("Subcategory")) + x.columns.map { p: Period -> p.start.toString().take(7) } + listOf(f.t("Average"), f.t("Total"))).joinToString(",", transform = ::cell))
        var top = ""
        x.rows.forEach { r ->
            if (r.top) top = name(r)
            appendLine((listOf(cell(top), cell(if (r.top) "" else name(r))) + (r.cells + r.average + r.total).map { AmountParser.toPlain(it, decimals) }).joinToString(","))
        }
        appendLine((listOf(cell(f.t("Total")), "\"\"") + (x.totals + x.average + x.total).map { AmountParser.toPlain(it, decimals) }).joinToString(","))
    }
    val uri = withContext(Dispatchers.IO) {
        val file = File(File(context.cacheDir, "capture").apply { mkdirs() }, "mizan-report.csv")
        file.writeText(text)
        FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, uri) }
    runCatching { context.startActivity(Intent.createChooser(send, null)) }.onFailure { Messages.show("No app was found that can take this file.") }
}
