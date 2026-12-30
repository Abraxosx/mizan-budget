package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate

/** What the invoice of a subscription says. Everything can be missing, and nothing is guessed. */
data class ServiceInvoice(val service: String?, val amount: Long?, val currency: String, /** The day it was paid. */ val paid: CalendarDate?, /** The last day it is paid for, or the day of the next payment. */ val until: CalendarDate?, val yearly: Boolean, /** It says that it renews by itself on that day. */ val renews: Boolean = false)

/** Reads the receipt or invoice of something that renews: Netflix, an internet provider, a gym. */
object InvoiceParser {
    private val end = listOf(
        "valid until", "valid till", "valid to", "expires", "expiry", "expiration", "expire", "ends on", "end date", "service period", "billing period", "period", "subscription until", "until",
        "صالح لغاية", "صالح حتى", "لغاية", "ينتهي", "تاريخ الانتهاء", "انتهاء", "حتى",
    )
    private val again = listOf("renews on", "renewal date", "next renewal", "next billing", "next payment", "next charge", "auto-renews", "renews", "التجديد", "الدفعة القادمة")
    private val start = listOf("invoice date", "date paid", "paid on", "payment date", "billing date", "date of issue", "issued", "order date", "date", "تاريخ الدفع", "تاريخ الفاتورة", "التاريخ", "تاريخ")
    private val year = Regex("""\b(?:annual|annually|yearly|per year|/ ?year|1 year|12 months)\b|سنوي|سنة""")
    private val dates = Regex("""\d{1,4}[/\-.]\d{1,2}[/\-.]\d{1,4}|\d{1,2}[\s\-/]*[a-z]{3,9}[\s\-/,]*\d{4}|[a-z]{3,9}\.?\s+\d{1,2},?\s+\d{4}""")

    /** [known] are the names of services that are asked for first; a shop name at the top of the page is the second choice. */
    fun parse(rawLines: List<String>, defaultCurrency: String, today: CalendarDate, known: List<String> = emptyList()): ServiceInvoice {
        val receipt = ReceiptParser.parse(rawLines, defaultCurrency, today)
        val lines = rawLines.map { Numerals.clean(it).trim() }.filter { it.isNotEmpty() }
        val low = lines.map { it.lowercase() }
        val whole = low.joinToString("\n")
        fun has(name: String) = Regex("(?<![\\p{L}\\d])" + Regex.escape(name.lowercase()) + "(?![\\p{L}\\d])").containsMatchIn(whole)
        fun near(words: List<String>): List<CalendarDate> {
            for (w in words) low.forEachIndexed { i, l ->
                val at = Lexicon.wordAt(l, w).takeIf { it >= 0 } ?: return@forEachIndexed
                val found = find(l.substring(at)).ifEmpty { find(low.getOrNull(i + 1).orEmpty()) }
                if (found.isNotEmpty()) return found
            }
            return emptyList()
        }
        val all = low.flatMap(::find)
        // "1 Jan 2027 - 1 Feb 2027" ends with the second one.
        val renewal = near(again).maxOrNull()
        val until = (renewal ?: near(end).maxOrNull())?.takeIf { d -> d >= today.plusDays(-400) }
        val paid = near(start).firstOrNull { it != until && it <= today } ?: all.filter { it <= today && it != until }.maxOrNull()
        val name = known.filter(::has).maxByOrNull { it.length } ?: receipt.merchant
        return ServiceInvoice(name, receipt.total ?: receipt.lines.singleOrNull()?.amount, receipt.currency, paid, until, year.containsMatchIn(whole), renewal != null)
    }

    private fun find(line: String): List<CalendarDate> = dates.findAll(line).mapNotNull { DateParser.parse(it.value) }.filter { it.year in 2015..2060 }.toList()
}
