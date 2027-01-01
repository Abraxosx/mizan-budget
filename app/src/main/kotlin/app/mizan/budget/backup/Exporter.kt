package app.mizan.budget.backup

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.Formatter
import app.mizan.core.domain.Transaction
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.parsing.AmountParser
import app.mizan.core.parsing.Csv
import app.mizan.core.parsing.Xlsx
import app.mizan.core.parsing.XlsxCell
import app.mizan.core.parsing.XlsxSheet
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportFormat(val extension: String, val mime: String) {
    CSV("csv", "text/csv"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    PDF("pdf", "application/pdf"),
}

/** Plain, unencrypted exports. The screen warns about that before calling this. */
class Exporter(private val state: FinanceState, private val f: Formatter) {
    private val head = listOf("Date", "Type", "Account", "Description", "Category", "Amount", "Currency", "Amount in main currency", "Status", "Tags", "Business", "Tax deductible", "Note")

    /** [only] limits the file to these entries. */
    fun write(format: ExportFormat, period: Period, out: OutputStream, only: Set<Long>? = null) {
        val rows = state.transactions.filter { it.date in period && (only == null || it.id in only) }.sortedWith(compareBy({ it.date }, { it.utcMillis }))
        when (format) {
            ExportFormat.CSV -> out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + Csv.write(listOf(head) + rows.flatMap(::cells)).toByteArray())
            ExportFormat.XLSX -> xlsx(rows, period, out)
            ExportFormat.PDF -> pdf(rows, period, out)
        }
    }

    private fun plain(minor: Long, currency: String) = AmountParser.toPlain(minor, Currencies.of(currency).decimals)

    /** A split purchase becomes one row per part, so category totals stay right in a spreadsheet. */
    private fun cells(t: Transaction): List<List<String>> {
        fun row(category: String, amount: Long, base: Long, note: String) = listOf(
            t.date.toString(), t.type.name.lowercase(), state.account(t.accountId)?.name.orEmpty(), t.payee, category,
            plain(amount, t.currency), t.currency, plain(base, t.baseCurrency), t.status.name.lowercase(),
            t.tagIds.mapNotNull { id -> state.tags.firstOrNull { it.id == id }?.name }.joinToString(" "),
            if (t.scope.name == "BUSINESS") "yes" else "", if (t.taxDeductible) "yes" else "", note,
        )
        if (t.splits.isEmpty()) return listOf(row(state.category(t.categoryId)?.name?.let(f::t).orEmpty(), t.amount, t.baseAmount, t.note))
        val sign = if (t.amount < 0) -1 else 1
        val base = MoneyMath.splitByWeights(t.baseAmount, t.splits.map { it.amount })
        return t.splits.mapIndexed { i, s -> row(if (s.excluded) f.t("Paid for others") else state.category(s.categoryId)?.name?.let(f::t).orEmpty(), sign * s.amount, base[i], s.note.ifBlank { t.note }) }
    }

    private fun xlsx(rows: List<Transaction>, period: Period, out: OutputStream) {
        fun text(vararg s: String) = s.map { XlsxCell.Text(it) }
        val numeric = setOf(5, 7)
        val entries = listOf(head.map { XlsxCell.Text(it) }) + rows.flatMap(::cells).map { r -> r.mapIndexed { i, v -> if (i in numeric) XlsxCell.Number(v) else XlsxCell.Text(v) } }
        val base = state.settings.baseCurrency
        val categories = listOf(text("Category", "Spent ($base)")) + state.analytics.byCategory(period).map { listOf(XlsxCell.Text(f.t(it.name)), XlsxCell.Number(plain(it.total, base))) }
        val accounts = listOf(text("Account", "Currency", "Balance")) + state.balances.map { listOf(XlsxCell.Text(it.account.name), XlsxCell.Text(it.account.currency), XlsxCell.Number(plain(it.current, it.account.currency))) }
        ZipOutputStream(out).use { zip ->
            for ((name, xml) in Xlsx.parts(listOf(XlsxSheet("Transactions", entries), XlsxSheet("Categories", categories), XlsxSheet("Accounts", accounts)))) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun pdf(rows: List<Transaction>, period: Period, out: OutputStream) {
        val doc = PdfDocument()
        val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = 0xFF202423.toInt() }
        val bold = TextPaint(body).apply { typeface = Typeface.DEFAULT_BOLD }
        val title = TextPaint(bold).apply { textSize = 17f }
        val muted = TextPaint(body).apply { color = 0xFF6A7270.toInt() }
        val rule = Paint().apply { color = 0xFFDDE2E0.toInt(); strokeWidth = 0.6f }
        val rtl = f.strings.rtl
        var number = 0
        var page: PdfDocument.Page? = null
        var y = 0f

        fun close() {
            page?.let { p ->
                p.canvas.drawText("$number", WIDTH / 2f, HEIGHT - 22f, muted)
                doc.finishPage(p)
            }
        }
        fun open() {
            close()
            number++
            page = doc.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, number).create())
            y = MARGIN
        }
        // StaticLayout shapes Arabic correctly, which Canvas.drawText alone does not.
        fun cell(s: String, x: Float, width: Float, paint: TextPaint, end: Boolean = false) {
            val left = if (rtl) WIDTH - x - width else x
            val clipped = TextUtils.ellipsize(s, paint, width, TextUtils.TruncateAt.END)
            val layout = StaticLayout.Builder.obtain(clipped, 0, clipped.length, paint, width.toInt())
                .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
                .setAlignment(if (end) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(1).build()
            page!!.canvas.apply { save(); translate(left, y); layout.draw(this); restore() }
        }
        fun line(height: Float) {
            y += height
            if (y > HEIGHT - 48f) open()
        }

        open()
        cell(f.t("Mizan report"), MARGIN, 400f, title); line(24f)
        cell("${f.date(period.start)} – ${f.date(period.end)}", MARGIN, 400f, muted); line(22f)
        val a = state.analytics
        for ((label, value) in listOf("Income" to a.income(period), "Spent" to a.expenses(period), "Saved" to a.saved(period), "Left over" to a.unspent(period))) {
            cell(f.t(label), MARGIN, 200f, body); cell(f.money(value, reveal = true), 300f, WIDTH - MARGIN - 300f, bold, end = true); line(15f)
        }
        line(8f)
        for (c in a.byCategory(period).take(12)) {
            cell(f.t(c.name), MARGIN, 240f, body); cell(f.money(c.total, reveal = true), 300f, WIDTH - MARGIN - 300f, body, end = true); line(14f)
        }
        line(12f)
        cell(f.t("Transactions"), MARGIN, 300f, bold); line(18f)
        for (t in rows) {
            page!!.canvas.drawLine(MARGIN, y - 3f, WIDTH - MARGIN, y - 3f, rule)
            cell(f.date(t.date), MARGIN, 66f, muted)
            cell(t.payee.ifBlank { t.note }.ifBlank { f.t(state.category(t.categoryId)?.name ?: f.typeName(t.type)) }, 108f, 180f, body)
            cell(state.category(t.categoryId)?.name?.let(f::t).orEmpty(), 292f, 110f, muted)
            cell(f.money(t.amount, t.currency, reveal = true), 404f, WIDTH - MARGIN - 404f, body, end = true)
            line(16f)
        }
        close()
        doc.writeTo(out)
        doc.close()
    }

    private companion object {
        const val WIDTH = 595
        const val HEIGHT = 842
        const val MARGIN = 38f
    }
}
