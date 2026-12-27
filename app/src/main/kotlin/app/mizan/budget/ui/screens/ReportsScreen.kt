package app.mizan.budget.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.LegendDot
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.domain.ReportRow
import app.mizan.core.domain.ReportTable
import app.mizan.core.math.Currencies
import app.mizan.core.math.Period
import app.mizan.core.math.TimeRanges
import app.mizan.core.parsing.AmountParser
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every category you used against every month, also the small ones. */
@Composable
fun ReportsScreen(s: FinanceState, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var income by rememberSaveable { mutableStateOf(false) }
    var months by rememberSaveable { mutableStateOf(6) }
    var opened by rememberSaveable { mutableStateOf(listOf<Long>()) }
    val columns = (months - 1 downTo 0).map { TimeRanges.monthOf(s.today.withDayClamped(1).plusMonths(-it)) }.filter { p -> s.analytics.earliest?.let { it <= p.end } == true }
    val table by produceState<ReportTable?>(null, s, income, months) { value = withContext(Dispatchers.Default) { ReportTable.build(s.analytics, columns, income) } }
    val sideways = rememberScrollState(Int.MAX_VALUE)
    fun name(r: ReportRow) = if (r.name.isEmpty()) f.t("Without a subcategory") else f.t(r.name)
    Screen(t("Reports"), onBack, help = HelpPage.REPORTS, actions = {
        table?.takeIf { it.rows.isNotEmpty() }?.let { x -> IconButton({ scope.launch { share(context, x, f, ::name) } }) { Icon(Icons.Rounded.Share, t("Share as a table")) } }
    }) { inner ->
        ScreenList(inner) {
            item(key = "side") { Segments(listOf(false, true), income, { if (it) t("Income") else t("Spending") }, { if (it) "report_income" else "report_spending" }) { income = it; opened = emptyList() } }
            item(key = "span") { ChoiceChips(listOf(3, 6, 12, 24), months, { f.t(when (it) { 3 -> "3 months"; 6 -> "6 months"; 12 -> "1 year"; else -> "2 years" }) }) { months = it } }
            val x = table ?: return@ScreenList
            if (x.rows.isEmpty()) { item(key = "none") { EmptyState(Icons.Rounded.Share, t("Nothing in this range"), t("Choose another range, or add some entries first.")) }; return@ScreenList }
            item(key = "sum") {
                HeroCard {
                    HeroText(if (income) t("Received in %1 months", f.digits("${x.columns.size}")) else t("Spent in %1 months", f.digits("${x.columns.size}")))
                    BigMoney(x.total, Modifier.testTag("report_total"), color = LocalContentColor.current)
                    HeroText(t("%1 a month on average, in %2 categories", f.money(x.average), f.digits("${x.rows.count { it.top }}")))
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
                            rows.forEach { r ->
                                val parts = r.top && x.rows.any { !it.top && it.parent == r.categoryId }
                                Row(Modifier.height(ROW).fillMaxWidth().clickable { if (parts) { val id = r.categoryId ?: 0; opened = if (id in opened) opened - id else opened + id } else go("transactions?category=${r.categoryId ?: 0}&from=${x.columns.first().start}&to=${x.columns.last().end}") }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (r.top) LegendDot(chartColor(r.color, 0))
                                    Text(name(r) + if (parts) (if (r.categoryId in opened) "  −" else "  +") else "", Modifier.padding(start = if (r.top) 0.dp else 14.dp, end = 4.dp), style = if (r.top) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Cell(t("Total"), strong = true, left = true)
                        }
                        Column(Modifier.weight(1f).horizontalScroll(sideways)) {
                            Row { x.columns.forEach { p -> Cell(f.monthShort(p.start.month), strong = true) }; Cell(t("Average"), strong = true); Cell(t("Total"), strong = true) }
                            rows.forEach { r ->
                                Row {
                                    r.cells.forEachIndexed { i, v -> Cell(if (v == 0L) "–" else f.bare(v), faint = v == 0L) { go("transactions?category=${r.categoryId ?: 0}&from=${x.columns[i].start}&to=${x.columns[i].end}") } }
                                    Cell(f.bare(r.average), faint = true); Cell(f.bare(r.total), strong = r.top)
                                }
                            }
                            HorizontalDivider()
                            Row { x.totals.forEach { v -> Cell(f.bare(v), strong = true) }; Cell(f.bare(x.average), strong = true); Cell(f.bare(x.total), strong = true) }
                        }
                    }
                }
            }
            item(key = "ranking") {
                SectionCard {
                    CardTitle(t("Largest first"))
                    val tops = x.rows.filter { it.top }
                    val max = tops.maxOf { it.total }
                    tops.forEachIndexed { i, r -> app.mizan.budget.ui.RankedBar(name(r), f.money(r.total), t("%1 of the total", f.percent(app.mizan.core.math.MoneyMath.ratioBps(r.total, x.total) ?: 0)), r.total, max, chartColor(r.color, i)) { go("transactions?category=${r.categoryId ?: 0}&from=${x.columns.first().start}&to=${x.columns.last().end}") } }
                }
            }
            item(key = "more") { SectionCard { NavRow(t("Export"), Icons.Rounded.Share, t("Every entry as Excel, CSV or PDF")) { go("export") } } }
        }
    }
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
