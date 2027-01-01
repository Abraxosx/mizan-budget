package app.mizan.budget.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.HomeCard
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.domain.AnswerChart
import app.mizan.core.math.Currencies
import app.mizan.core.parsing.AmountParser
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A chart with what one can do with it right below: send it as a picture or as a table, or have it on Home. */
@Composable
fun Shareable(title: String, table: () -> List<List<String>>, onHome: (() -> Unit)?, extra: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer(); val scope = rememberCoroutineScope(); val context = LocalContext.current; val f = fmt
    val paper = MaterialTheme.colorScheme.surface
    Column {
        // The layer draws the same thing twice: on the screen and, when asked for, into a picture.
        Column(Modifier.drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }.background(paper).padding(4.dp)) { content() }
        VSpace(8.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(t("Share as image"), icon = Icons.Rounded.Image, modifier = Modifier.testTag("chart_image")) {
                scope.launch {
                    val picture = layer.toImageBitmap().asAndroidBitmap()
                    val file = withContext(Dispatchers.IO) { shareFile(context, title, "png").also { x -> x.outputStream().use { out -> picture.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, out) } } }
                    sendFile(context, file, "image/png", title)
                }
            }
            Chip(t("Export CSV"), icon = Icons.Rounded.TableChart, modifier = Modifier.testTag("chart_csv")) {
                scope.launch { val file = withContext(Dispatchers.IO) { shareFile(context, title, "csv").also { it.writeText("\uFEFF" + csv(table())) } }; sendFile(context, file, "text/csv", title) }
            }
            if (onHome != null) Chip(t("Pin to Home"), icon = Icons.Rounded.PushPin, modifier = Modifier.testTag("chart_home"), onClick = onHome)
            extra()
        }
    }
}

private fun shareFile(context: Context, title: String, end: String) = File(File(context.cacheDir, "capture").apply { mkdirs() }, "mizan-" + title.filter { it.isLetterOrDigit() || it == ' ' }.trim().replace(' ', '-').take(40).ifEmpty { "chart" } + ".$end")

internal fun sendFile(context: Context, file: File, mime: String, title: String) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, uri) }
        context.startActivity(Intent.createChooser(send, title))
    }.onFailure { Messages.show("No app was found that can take this file.") }
}

/** A cell that begins like a formula would run in a spreadsheet, so it is written as text. */
internal fun csv(rows: List<List<String>>): String = rows.joinToString("\r\n") { r -> r.joinToString(",") { c -> val x = if (c.isNotEmpty() && c[0] in "=+@\t" || c.length > 1 && c[0] == '-' && !c[1].isDigit()) "'$c" else c; if (x.any { it in ",\"\n\r" }) "\"" + x.replace("\"", "\"\"") + "\"" else x } }

/** The figures of a chart as rows. Amounts are plain numbers, so that a spreadsheet can go on with them. */
fun AnswerChart.table(f: Formatter): List<List<String>> {
    sankey?.let { x -> return listOf(listOf(f.t("From"), f.t("To"), f.t("Amount"))) + (x.sources + x.targets).map { listOf(f.t(it.from), f.t(it.to), AmountParser.toPlain(it.amount, Currencies.of(f.baseCurrency).decimals)) } }
    val decimals = Currencies.of(f.baseCurrency).decimals
    fun figure(v: Long) = if (unit == AnswerChart.Unit.COUNT) "$v" else AmountParser.toPlain(v, decimals)
    val stacked = names.isNotEmpty() && points.any { it.parts.isNotEmpty() }
    val two = points.any { it.other != 0L }
    val head = listOf(f.t("Name")) + if (stacked) names.map(f::t) else listOf(f.t("Amount")) + if (two) listOf(f.t("Compared with")) else emptyList()
    return listOf(head) + points.map { p -> listOf(p.month?.toString()?.take(7) ?: p.day?.toString() ?: f.t(p.label)) + if (stacked) names.indices.map { figure(p.parts.getOrElse(it) { 0L }) } else listOf(figure(p.value)) + if (two) listOf(figure(p.other)) else emptyList() }
}

/** The one chart somebody wants to see every day. */
@Composable
internal fun PinnedChartCard(s: FinanceState, app: AppViewModel, go: (String) -> Unit) {
    val q = s.settings.pinnedChart
    if (q.isEmpty()) PromptCard(t("Your chart"), t("Ask Mizan for a chart and tap Pin to Home."), t("Ask Mizan")) { go("copilot") }
    else KeptChart(q, s, { app.update { it.copy(pinnedChart = "", hiddenCards = it.hiddenCards + HomeCard.CHART) } }, go = go)
}
