package app.mizan.budget.backup

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.ui.Formatter
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.Transaction
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.parsing.AmountParser
import java.io.OutputStream

/** Everything somebody needs to be paid back, in one PDF: a table with a sum, the drives, and the receipts with the number of their line. */
class ClaimPack(private val s: FinanceState, private val f: Formatter, private val vault: ReceiptVault) {
    private val doc = PdfDocument()
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f; color = 0xFF202423.toInt() }
    private val bold = TextPaint(body).apply { typeface = Typeface.DEFAULT_BOLD }
    private val title = TextPaint(bold).apply { textSize = 18f }
    private val muted = TextPaint(body).apply { color = 0xFF5F6967.toInt() }
    private val rule = Paint().apply { color = 0xFFDDE2E0.toInt(); strokeWidth = 0.6f }
    private val rtl = f.strings.rtl
    private var number = 0
    private var page: PdfDocument.Page? = null
    private var y = 0f
    private val canvas: Canvas get() = page!!.canvas

    private fun close() { page?.let { it.canvas.drawText("$number", WIDTH / 2f, HEIGHT - 22f, muted); doc.finishPage(it) }; page = null }
    private fun open() { close(); number++; page = doc.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, number).create()); y = MARGIN }
    private fun cell(text: String, x: Float, width: Float, paint: TextPaint, end: Boolean = false) {
        val clipped = TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END)
        val l = StaticLayout.Builder.obtain(clipped, 0, clipped.length, paint, width.toInt()).setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
            .setAlignment(if (end) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL).setMaxLines(1).build()
        canvas.save(); canvas.translate(if (rtl) WIDTH - x - width else x, y); l.draw(canvas); canvas.restore()
    }
    private fun line(h: Float) { y += h; if (y > HEIGHT - 52f) open() }
    private fun rule() = canvas.drawLine(MARGIN, y - 3f, WIDTH - MARGIN, y - 3f, rule)

    fun write(period: Period, entries: List<Transaction>, trips: List<MileageTrip>, receipts: List<Receipt>, who: String, out: OutputStream) {
        val base = s.settings.baseCurrency
        open()
        cell(f.t("Expense claim"), MARGIN, 400f, title); line(26f)
        if (who.isNotBlank()) { cell(who, MARGIN, 400f, bold); line(15f) }
        cell("${f.date(period.start)} – ${f.date(period.end)}", MARGIN, 400f, muted); line(24f)
        val spent = MoneyMath.sum(entries.map { MoneyMath.abs(it.baseAmount) }); val driven = MoneyMath.sum(trips.map { it.value })
        for ((name, v) in listOfNotNull("Receipts and payments" to spent, ("Mileage" to driven).takeIf { trips.isNotEmpty() }, "To be paid back" to MoneyMath.add(spent, driven))) {
            cell(f.t(name), MARGIN, 240f, if (name == "To be paid back") bold else body); cell(f.money(v, base, reveal = true), 300f, WIDTH - MARGIN - 300f, bold, end = true); line(16f)
        }
        line(12f)
        val shown = receipts.filter { r -> entries.any { it.id == r.transactionId } }
        if (entries.isNotEmpty()) {
            cell("#", MARGIN, 22f, bold); cell(f.t("Date"), 62f, 70f, bold); cell(f.t("Description"), 136f, 170f, bold); cell(f.t("Category"), 310f, 100f, bold); cell(f.t("Amount"), 414f, WIDTH - MARGIN - 414f, bold, end = true); line(17f)
            entries.forEachIndexed { i, t ->
                rule()
                cell(f.digits("${i + 1}"), MARGIN, 22f, muted); cell(f.date(t.date), 62f, 70f, muted)
                cell(t.payee.ifBlank { t.note }.ifBlank { f.t(s.category(t.categoryId)?.name ?: "Expense") } + if (shown.any { it.transactionId == t.id }) " *" else "", 136f, 170f, body)
                cell(s.category(t.categoryId)?.name?.let(f::t).orEmpty(), 310f, 100f, muted)
                cell(f.money(MoneyMath.abs(t.amount), t.currency, reveal = true), 414f, WIDTH - MARGIN - 414f, body, end = true)
                line(17f)
            }
            if (shown.isNotEmpty()) { cell("* " + f.t("The receipt is at the end of this file."), MARGIN, 400f, muted); line(14f) }
        }
        if (trips.isNotEmpty()) {
            line(14f); if (y > HEIGHT - 110f) open()
            cell(f.t("Mileage"), MARGIN, 300f, bold); line(18f)
            for (t in trips) {
                rule()
                cell(f.date(t.date), MARGIN, 80f, muted); cell(t.purpose, 124f, 180f, body); cell(f.t("%1 km", f.digits(AmountParser.toPlain(t.meters, 3).trimEnd('0').trimEnd('.'))), 310f, 100f, muted)
                cell(f.money(t.value, base, reveal = true), 414f, WIDTH - MARGIN - 414f, body, end = true); line(17f)
            }
        }
        // Two beside each other are still readable and keep the file small enough for an e-mail.
        val wide = (WIDTH - 2 * MARGIN - 14f) / 2; val high = 340f
        shown.chunked(4).forEach { four ->
            open()
            four.forEachIndexed { i, r ->
                val left = MARGIN + (i % 2) * (wide + 14f); val top = MARGIN + (i / 2) * (high + 34f)
                val line = entries.indexOfFirst { it.id == r.transactionId } + 1
                canvas.drawText("#" + f.digits("$line"), left, top + 10f, bold)
                val b = vault.bitmap(r.fileName, 900) ?: return@forEachIndexed
                val k = minOf(wide / b.width, high / b.height)
                val to = Rect(left.toInt(), (top + 18f).toInt(), (left + b.width * k).toInt(), (top + 18f + b.height * k).toInt())
                canvas.drawBitmap(b, null, to, Paint(Paint.FILTER_BITMAP_FLAG)); b.recycle()
            }
        }
        close()
        doc.writeTo(out); doc.close()
    }

    private companion object { const val WIDTH = 595; const val HEIGHT = 842; const val MARGIN = 38f }
}
