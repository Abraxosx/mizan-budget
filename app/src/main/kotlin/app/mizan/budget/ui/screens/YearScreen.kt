package app.mizan.budget.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Share
import app.mizan.budget.ui.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.DeltaChip
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.StackedBars
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.YearReview
import java.io.File
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun YearScreen(s: FinanceState, onBack: () -> Unit, onHome: (String) -> Unit = {}, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = s.analytics.earliest?.year ?: s.today.year
    // In January the year worth looking at is the one that has just ended.
    var year by rememberSaveable { mutableStateOf(if (s.today.month == 1 && first < s.today.year) s.today.year - 1 else s.today.year) }
    val r = remember(s, year) { YearReview.of(year, s.analytics, s.transactions, s.today) }
    var amounts by rememberSaveable { mutableStateOf(false) }
    val milestones = remember(s, year) {
        // A goal counts for the year in which its last part arrived.
        val full = s.context.goals.filter { it.target > 0 && it.saved >= it.target }.map { it.id }.toSet()
        Milestones(s.goalContributions.filter { it.goalId in full && it.amount > 0 }.groupBy { it.goalId }.count { (_, l) -> l.maxOf { it.date }.year == year }, s.moved(r.period))
    }
    Screen(t("Year in review"), onBack, help = HelpPage.YEAR) { inner ->
        ScreenList(inner) {
            item(key = "year") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ year -= 1 }, enabled = year > first) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, t("Earlier")) }
                    Text(f.digits("$year"), Modifier.weight(1f).testTag("review_year"), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMedium)
                    IconButton({ year += 1 }, enabled = year < s.today.year) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, t("Later")) }
                }
            }
            if (r.entries == 0) { item { EmptyState(Icons.Rounded.Insights, t("Nothing in this year"), t("Choose another year, or add some entries first.")) }; return@ScreenList }
            item(key = "totals") {
                SectionCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1f)) { Hint(t("Income")); BigMoney(r.income, style = MaterialTheme.typography.headlineSmall, color = moneyColors.income) }
                        Column(Modifier.weight(1f)) { Hint(t("Spent")); BigMoney(r.spend, style = MaterialTheme.typography.headlineSmall); DeltaChip(r.spendChangeBps, goodWhenUp = false, Modifier.padding(top = 4.dp)) }
                    }
                    VSpace(12.dp)
                    Hint(t("Kept"))
                    BigMoney(r.saved, style = MaterialTheme.typography.headlineMedium, color = if (r.saved < 0) moneyColors.expense else moneyColors.income)
                    r.savedBps?.let { Hint(t("%1 of income", f.percent(it))) }
                }
            }
            item(key = "months") {
                SectionCard {
                    CardTitle(t("Month by month"))
                    VSpace(10.dp)
                    val color = MaterialTheme.colorScheme.primary
                    Shareable(f.t("Month by month") + " " + r.year, { listOf(listOf(f.t("Month"), f.t("Spent"))) + r.months.map { m -> listOf(m.month.start.toString().take(7), app.mizan.core.parsing.AmountParser.toPlain(m.spend, app.mizan.core.math.Currencies.of(f.baseCurrency).decimals)) } }, { onHome("Spending in ${r.year} by month as a bar chart") }) { StackedBars(r.months.map { m -> BarColumn(f.monthShort(m.month.start.month), listOf(BarSegment(null, m.spend, color)), f.month(m.month.start) + " " + f.money(m.spend)) }.toImmutableList()) { i, _ -> r.months[i].month.let { go("transactions?type=EXPENSE&from=${it.start}&to=${it.end}") } } }
                    r.cheapestMonth?.let { ListRow(t("Cheapest month"), trailing = { Text(f.monthName(it.month.start.month)) }) }
                    r.dearestMonth?.let { ListRow(t("Most expensive month"), trailing = { Text(f.monthName(it.month.start.month)) }) }
                }
            }
            item(key = "facts") {
                SectionCard {
                    CardTitle(t("What stood out"))
                    val value = MaterialTheme.typography.titleSmall
                    r.topCategory?.let { c -> ListRow(t("Largest category"), subtitle = f.t(c.name), onClick = { go("transactions?type=EXPENSE&from=${r.period.start}&to=${r.period.end}&category=${c.categoryId ?: 0}") }, trailing = { Text(f.money(c.total), style = value) }) }
                    r.topMerchant?.let { m -> ListRow(t("Where you paid most"), subtitle = m.name, trailing = { Text(f.money(m.total), style = value) }) }
                    r.dearestDay?.let { (d, v) -> ListRow(t("Most expensive day"), subtitle = f.date(d), onClick = { go("transactions?from=$d&to=$d") }, trailing = { Text(f.money(v), style = value) }) }
                    milestones.kept?.takeIf { it > 0 }?.let { ListRow(t("Put aside"), onClick = { go("savings") }, trailing = { Text(f.money(it), style = value) }) }
                    if (milestones.goals > 0) ListRow(t("Savings goals reached"), onClick = { go("goals") }, trailing = { Text(f.digits("${milestones.goals}"), style = value) })
                    ListRow(t("Days without spending"), trailing = { Text(f.digits("${r.quietDays}"), style = value) })
                    ListRow(t("Longest run of such days"), trailing = { Text(f.digits("${r.longestStreak}"), style = value) })
                    ListRow(t("Entries written down"), trailing = { Text(f.digits("${r.entries}"), style = value) })
                }
            }
            item(key = "share") {
                SectionCard {
                    CardTitle(t("Share your year"))
                    SwitchRow(t("Show amounts"), amounts, t("Without them the picture shows percentages, days and category names. Shops are never on it.")) { amounts = it }
                    Button({ scope.launch { share(context, r, f, if (amounts) milestones else milestones.copy(kept = null), amounts) } }, Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 52.dp)) { Icon(Icons.Rounded.Share, null, Modifier.padding(end = 8.dp)); Text(t("Share picture")) }
                }
            }
        }
    }
}

private suspend fun share(context: Context, r: YearReview, f: Formatter, m: Milestones, amounts: Boolean) {
    val file = withContext(Dispatchers.IO) {
        File(File(context.cacheDir, "capture").apply { mkdirs() }, "mizan-${r.year}.png").also { out -> out.outputStream().use { YearPicture.draw(r, f, m, amounts).compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, uri) }
    context.startActivity(Intent.createChooser(send, f.t("Share picture")))
}

/** What was reached with savings in a year: goals that are full, and what was put aside. */
data class Milestones(val goals: Int = 0, val kept: Long? = null)

/** The year on one square. Shop names never reach this picture, and amounts only when somebody asks for them. */
object YearPicture {
    /** What is written on it, largest first: a figure and what it means. */
    fun facts(r: YearReview, f: Formatter, m: Milestones = Milestones(), amounts: Boolean = false): List<Pair<String, String>> = listOfNotNull(
        if (amounts && r.spend > 0) f.money(r.spend, reveal = true) to f.t("spent in the whole year") else null,
        if (amounts) m.kept?.takeIf { it > 0 }?.let { f.money(it, reveal = true) to f.t("put aside") } else null,
        if (m.goals > 0) f.digits("${m.goals}") to f.t(if (m.goals == 1) "savings goal reached" else "savings goals reached") else null,
        r.savedBps?.takeIf { it > 0 }?.let { f.percent(it) to f.t("of my income kept") },
        f.digits("${r.quietDays}") to f.t("days without spending"),
        f.digits("${r.longestStreak}") to f.t("days in a row, my longest run"),
        r.topCategory?.let { f.percent(r.topCategoryBps) to f.t("went to %1", f.t(it.name)) },
        r.cheapestMonth?.let { f.monthName(it.month.start.month) to f.t("was my cheapest month") },
        f.digits("${r.entries}") to f.t("entries written down"),
    )

    fun draw(r: YearReview, f: Formatter, m: Milestones = Milestones(), amounts: Boolean = false, side: Int = 1_080): Bitmap {
        val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val u = side / 1_080f
        c.drawColor(0xFF0F3D38.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        // Shrinks a long word instead of cutting it off, whatever the language.
        fun text(s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, room: Float) {
            paint.color = color
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textSize = size * u
            val wide = paint.measureText(s)
            if (wide > room) paint.textSize *= room / wide
            c.drawText(s, x, y, paint)
        }
        text(f.t("My %1 with Mizan", f.digits("${r.year}")), side / 2f, 118 * u, 58f, 0xFFFFFFFF.toInt(), true, side - 120 * u)
        val gap = 28 * u
        val left = 60 * u
        val w = (side - 2 * left - gap) / 2
        val h = 250 * u
        facts(r, f, m, amounts).take(6).forEachIndexed { i, (figure, meaning) ->
            // Reading order follows the language.
            val column = if (f.strings.rtl) 1 - i % 2 else i % 2
            val x = left + column * (w + gap)
            val y = 180 * u + (i / 2) * (h + gap)
            paint.color = 0xFF1A544D.toInt()
            c.drawRoundRect(RectF(x, y, x + w, y + h), 36 * u, 36 * u, paint)
            text(figure, x + w / 2, y + 128 * u, 88f, 0xFF7FE0D0.toInt(), true, w - 40 * u)
            text(meaning, x + w / 2, y + 196 * u, 36f, 0xFFD6EAE6.toInt(), false, w - 40 * u)
        }
        return b
    }
}
