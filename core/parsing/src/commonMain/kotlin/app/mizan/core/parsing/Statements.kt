package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate

/** One row of any imported statement. [amount] is signed: negative means money out. */
data class StatementRow(
    val date: CalendarDate,
    val amount: Long,
    val description: String,
    val category: String? = null,
    val note: String? = null,
    val bankId: String? = null,
    val sourceLine: Int = 0,
)

data class SkippedRow(val line: Int, val reason: Reason, val content: String) {
    enum class Reason { MISSING_COLUMNS, BAD_DATE, BAD_AMOUNT }
}

data class StatementResult(val rows: List<StatementRow>, val skipped: List<SkippedRow>)

object Csv {
    /** RFC 4180 reader that also accepts `;`, tab and `|` and keeps line breaks inside quotes. */
    fun parse(text: String, delimiter: Char = detectDelimiter(text)): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        val t = text.removePrefix("\uFEFF")
        fun endCell() { row.add(cell.toString().trim()); cell.clear() }
        fun endRow() {
            endCell()
            if (row.any { it.isNotEmpty() }) rows.add(row)
            row = ArrayList()
        }
        while (i < t.length) {
            val c = t[i]
            when {
                quoted && c == '"' && i + 1 < t.length && t[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' && (quoted || cell.isBlank()) -> { if (!quoted) cell.clear(); quoted = !quoted }
                quoted -> cell.append(c)
                c == delimiter -> endCell()
                c == '\r' -> { if (i + 1 >= t.length || t[i + 1] != '\n') endRow() }
                c == '\n' -> endRow()
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    fun detectDelimiter(text: String): Char {
        val lines = text.lineSequence().filter { it.isNotBlank() }.take(10).toList()
        return listOf(',', ';', '\t', '|').maxBy { d -> lines.sumOf { l -> countOutsideQuotes(l, d) } }
    }

    private fun countOutsideQuotes(line: String, d: Char): Int {
        var q = false
        var n = 0
        for (c in line) { if (c == '"') q = !q else if (c == d && !q) n++ }
        return n
    }

    fun write(rows: List<List<String>>): String = buildString {
        for (r in rows) { append(r.joinToString(",") { escape(it) }); append("\r\n") }
    }

    /** Cells that a spreadsheet would run as a formula are neutralised with a leading apostrophe. */
    private fun escape(raw: String): String {
        // Some spreadsheets split on semicolons, so a formula can also start inside the text.
        val v = if (AmountParser.parse(raw, 6) != null) raw else raw.replace(Regex("(^|[;\t|\r\n,])(\\s*[=+\\-@])"), "$1'$2")
        return if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
    }

    val sampleTemplate: String = write(
        listOf(
            listOf("Date", "Description", "Amount", "Category", "Note"),
            listOf("2026-12-01", "Salary", "1500000", "Salary", "Money in is positive"),
            listOf("2026-12-02", "Supermarket", "-42500", "Groceries", "Money out is negative"),
            listOf("2026-12-03", "Fuel station", "-25000", "Fuel", ""),
        ),
    )
}

/** Column numbers are 0-based. Use either [amount] or the [debit]/[credit] pair. */
data class CsvMapping(
    val hasHeader: Boolean = true,
    val date: Int,
    val description: Int,
    val amount: Int? = null,
    val debit: Int? = null,
    val credit: Int? = null,
    val category: Int? = null,
    val note: Int? = null,
    val dateOrder: DateOrder = DateOrder.DMY,
    val invertSign: Boolean = false,
) {
    fun encode(): String = listOf(hasHeader, date, description, amount, debit, credit, category, note, dateOrder, invertSign)
        .joinToString("|") { it?.toString() ?: "" }

    companion object {
        fun decode(s: String): CsvMapping? = runCatching {
            val p = s.split('|')
            CsvMapping(
                p[0].toBoolean(), p[1].toInt(), p[2].toInt(), p[3].toIntOrNull(), p[4].toIntOrNull(),
                p[5].toIntOrNull(), p[6].toIntOrNull(), p[7].toIntOrNull(), DateOrder.valueOf(p[8]), p[9].toBoolean(),
            )
        }.getOrNull()

        /** Stable key so the same bank's file finds its saved mapping again. */
        fun signature(header: List<String>): String = Sha256.hex(header.joinToString("|") { it.lowercase().trim() }).take(16)
    }
}

object StatementCsv {
    private val dateNames = listOf("date", "تاريخ", "التاريخ", "بەروار", "ڕێکەوت", "datum", "fecha", "tarih")
    private val descNames = listOf("description", "details", "payee", "merchant", "narration", "memo", "الوصف", "البيان", "التفاصيل", "وەسف", "وردەکاری", "açıklama")
    private val amountNames = listOf("amount", "value", "المبلغ", "بڕ", "betrag", "importe", "tutar")
    private val debitNames = listOf("debit", "withdrawal", "money out", "paid out", "مدين", "سحب")
    private val creditNames = listOf("credit", "deposit", "money in", "paid in", "دائن", "إيداع")
    private val categoryNames = listOf("category", "الفئة", "پۆل")
    private val noteNames = listOf("note", "notes", "reference", "ملاحظة", "تێبینی")

    fun guessMapping(rows: List<List<String>>): CsvMapping? {
        val head = rows.firstOrNull()?.map { it.lowercase() } ?: return null
        fun col(names: List<String>, taken: Set<Int?> = emptySet()): Int? {
            val exact = head.indices.firstOrNull { it !in taken && head[it] in names }
            return exact ?: head.indices.firstOrNull { i -> i !in taken && names.any { head[i].contains(it) } }
        }
        val date = col(dateNames)
        val body = rows.drop(1).take(50)
        if (date != null) {
            val desc = col(descNames, setOf(date))
            val debit = col(debitNames, setOf(date, desc))
            val credit = col(creditNames, setOf(date, desc, debit))
            val amount = if (debit != null && credit != null) null else col(amountNames, setOf(date, desc))
            if (amount != null || (debit != null && credit != null)) {
                return CsvMapping(
                    hasHeader = true, date = date, description = desc ?: date, amount = amount,
                    debit = if (amount == null) debit else null, credit = if (amount == null) credit else null,
                    category = col(categoryNames), note = col(noteNames, setOf(desc)),
                    dateOrder = DateParser.detectOrder(body.mapNotNull { it.getOrNull(date) }),
                )
            }
        }
        // No header: work out the columns from their content.
        val sample = rows.take(50)
        val width = sample.maxOf { it.size }
        fun share(i: Int, test: (String) -> Boolean) = sample.count { r -> r.getOrNull(i)?.let(test) == true } * 100 / sample.size
        val d = (0 until width).firstOrNull { i -> share(i) { DateParser.parse(it) != null } >= 80 } ?: return null
        val a = (0 until width).lastOrNull { i -> i != d && share(i) { AmountParser.parse(it, 2) != null } >= 80 } ?: return null
        val t = (0 until width).filter { it != d && it != a }.maxByOrNull { i -> sample.sumOf { it.getOrNull(i)?.length ?: 0 } } ?: d
        return CsvMapping(false, d, t, a, dateOrder = DateParser.detectOrder(sample.mapNotNull { it.getOrNull(d) }))
    }

    fun read(rows: List<List<String>>, m: CsvMapping, decimals: Int): StatementResult {
        val ok = ArrayList<StatementRow>()
        val bad = ArrayList<SkippedRow>()
        rows.forEachIndexed { index, r ->
            if (index == 0 && m.hasHeader) return@forEachIndexed
            val line = index + 1
            fun skip(why: SkippedRow.Reason) { bad += SkippedRow(line, why, r.joinToString(", ").take(120)) }
            val needed = listOfNotNull(m.date, m.description, m.amount).max()
            if (r.size <= needed) return@forEachIndexed skip(SkippedRow.Reason.MISSING_COLUMNS)
            val date = DateParser.parse(r[m.date], m.dateOrder) ?: return@forEachIndexed skip(SkippedRow.Reason.BAD_DATE)
            val amount = if (m.amount != null) {
                AmountParser.parse(stripCurrency(r[m.amount]), decimals)
            } else {
                val debit = m.debit?.let { r.getOrNull(it) }?.takeIf { it.isNotBlank() }?.let { AmountParser.parse(stripCurrency(it), decimals) }
                val credit = m.credit?.let { r.getOrNull(it) }?.takeIf { it.isNotBlank() }?.let { AmountParser.parse(stripCurrency(it), decimals) }
                when {
                    credit != null && credit != 0L -> if (credit < 0) -credit else credit
                    debit != null && debit != 0L -> if (debit > 0) -debit else debit
                    else -> null
                }
            }
            if (amount == null || amount == 0L) return@forEachIndexed skip(SkippedRow.Reason.BAD_AMOUNT)
            ok += StatementRow(
                date = date,
                amount = if (m.invertSign) -amount else amount,
                description = r[m.description],
                category = m.category?.let { r.getOrNull(it) }?.ifBlank { null },
                note = m.note?.let { r.getOrNull(it) }?.ifBlank { null },
                sourceLine = line,
            )
        }
        return StatementResult(ok, bad)
    }

    private val currencyNoise = Regex("""[A-Za-z$€£¥₺₹₽₩﷼\u0600-\u065F\u066D-\u06EF]+\.?""")
    internal fun stripCurrency(s: String) = Numerals.clean(s).replace(currencyNoise, "").trim()
}

object Ofx {
    /** Reads both OFX 1.x (SGML without closing tags) and 2.x (XML). */
    fun parse(text: String, decimals: Int): StatementResult {
        val ok = ArrayList<StatementRow>()
        val bad = ArrayList<SkippedRow>()
        val blocks = text.split(Regex("<STMTTRN>", RegexOption.IGNORE_CASE)).drop(1)
        blocks.forEachIndexed { i, raw ->
            val b = raw.split(Regex("</STMTTRN>|</BANKTRANLIST>", RegexOption.IGNORE_CASE)).first()
            fun tag(name: String) = Regex("<$name>([^<\\r\\n]*)", RegexOption.IGNORE_CASE).find(b)?.groupValues?.get(1)?.trim()?.let(::unescape)
            val stamp = tag("DTPOSTED")?.take(8)
            val date = stamp?.takeIf { it.length == 8 }?.let { CalendarDate.parseOrNull("${it.take(4)}-${it.substring(4, 6)}-${it.substring(6)}") }
            val amount = tag("TRNAMT")?.let { AmountParser.parse(it, decimals) }
            when {
                date == null -> bad += SkippedRow(i + 1, SkippedRow.Reason.BAD_DATE, b.trim().take(120))
                amount == null || amount == 0L -> bad += SkippedRow(i + 1, SkippedRow.Reason.BAD_AMOUNT, b.trim().take(120))
                else -> ok += StatementRow(date, amount, tag("NAME") ?: tag("MEMO") ?: tag("TRNTYPE") ?: "", note = tag("MEMO"), bankId = tag("FITID"), sourceLine = i + 1)
            }
        }
        return StatementResult(ok, bad)
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}

object Qif {
    fun parse(text: String, decimals: Int, order: DateOrder? = null): StatementResult {
        val records = text.lineSequence().map { it.trimEnd() }.fold(mutableListOf(mutableListOf<String>())) { acc, l ->
            if (l.startsWith("^")) acc.add(mutableListOf()) else if (l.isNotBlank() && !l.startsWith("!")) acc.last().add(l)
            acc
        }.filter { it.isNotEmpty() }
        // Quicken writes dates like 12/25'26.
        fun date(s: String) = s.replace("'", "/").replace(" ", "")
        val dateOrder = order ?: DateParser.detectOrder(records.mapNotNull { r -> r.firstOrNull { it.startsWith("D") }?.drop(1)?.let(::date) })
        val ok = ArrayList<StatementRow>()
        val bad = ArrayList<SkippedRow>()
        records.forEachIndexed { i, r ->
            fun field(c: Char) = r.firstOrNull { it[0] == c }?.drop(1)?.trim()
            val d = field('D')?.let { DateParser.parse(date(it), dateOrder) }
            val a = (field('T') ?: field('U'))?.let { AmountParser.parse(it, decimals) }
            when {
                d == null -> bad += SkippedRow(i + 1, SkippedRow.Reason.BAD_DATE, r.joinToString(" ").take(120))
                a == null || a == 0L -> bad += SkippedRow(i + 1, SkippedRow.Reason.BAD_AMOUNT, r.joinToString(" ").take(120))
                else -> ok += StatementRow(d, a, field('P') ?: field('M') ?: "", category = field('L')?.trim('[', ']'), note = field('M'), sourceLine = i + 1)
            }
        }
        return StatementResult(ok, bad)
    }
}

object Fingerprint {
    private val noise = Regex("""[^\p{L}\p{N}]+""")

    fun normalizeDescription(s: String): String = Numerals.clean(s).lowercase().replace(noise, " ").trim()

    /**
     * Same date, amount and description give the same key. [occurrence] separates two genuinely
     * identical purchases on one statement (two bus tickets), so overlapping files still dedupe
     * and real repeats survive.
     */
    fun of(date: CalendarDate, amount: Long, description: String, occurrence: Int = 0): String =
        Sha256.hex("$date|$amount|${normalizeDescription(description)}|$occurrence").take(32)

    fun forStatement(rows: List<StatementRow>): List<String> {
        val seen = HashMap<String, Int>()
        return rows.map { r ->
            val key = "${r.date}|${r.amount}|${normalizeDescription(r.description)}"
            val n = seen[key] ?: 0
            seen[key] = n + 1
            of(r.date, r.amount, r.description, n)
        }
    }
}

/** Small pure-Kotlin SHA-256, so fingerprints are identical on every future platform. */
object Sha256 {
    private val K = intArrayOf(
        0x428a2f98, 0x71374491, -0x4a3f0431, -0x164a245b, 0x3956c25b, 0x59f111f1, -0x6dc07d5c, -0x54e3a12b,
        -0x27f85568, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, -0x7f214e02, -0x6423f959, -0x3e640e8c,
        -0x1b64963f, -0x1041b87a, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        -0x67c1aeae, -0x57ce3993, -0x4ffcd838, -0x40a68039, -0x391ff40d, -0x2a586eb9, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, -0x7e3d36d2, -0x6d8dd37b,
        -0x5d40175f, -0x57e599b5, -0x3db47490, -0x3893ae5d, -0x2e6d17e7, -0x2966f9dc, -0xbf1ca7b, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, -0x7b3787ec, -0x7338fdf8, -0x6f410006, -0x5baf9315, -0x41065c09, -0x398e870e,
    )

    fun hex(text: String): String {
        val msg = text.encodeToByteArray()
        val bits = msg.size * 8L
        val padded = ByteArray((msg.size + 8) / 64 * 64 + 64)
        msg.copyInto(padded)
        padded[msg.size] = 0x80.toByte()
        for (i in 0 until 8) padded[padded.size - 1 - i] = (bits ushr (8 * i)).toByte()
        val h = intArrayOf(0x6a09e667, -0x4498517b, 0x3c6ef372, -0x5ab00ac6, 0x510e527f, -0x64fa9774, 0x1f83d9ab, 0x5be0cd19)
        val w = IntArray(64)
        for (block in padded.indices step 64) {
            for (i in 0 until 16) {
                val j = block + i * 4
                w[i] = (padded[j].toInt() and 255 shl 24) or (padded[j + 1].toInt() and 255 shl 16) or
                    (padded[j + 2].toInt() and 255 shl 8) or (padded[j + 3].toInt() and 255)
            }
            for (i in 16 until 64) {
                val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }
            val v = h.copyOf()
            for (i in 0 until 64) {
                val s1 = v[4].rotateRight(6) xor v[4].rotateRight(11) xor v[4].rotateRight(25)
                val ch = (v[4] and v[5]) xor (v[4].inv() and v[6])
                val t1 = v[7] + s1 + ch + K[i] + w[i]
                val s0 = v[0].rotateRight(2) xor v[0].rotateRight(13) xor v[0].rotateRight(22)
                val maj = (v[0] and v[1]) xor (v[0] and v[2]) xor (v[1] and v[2])
                val t2 = s0 + maj
                v[7] = v[6]; v[6] = v[5]; v[5] = v[4]; v[4] = v[3] + t1
                v[3] = v[2]; v[2] = v[1]; v[1] = v[0]; v[0] = t1 + t2
            }
            for (i in 0 until 8) h[i] += v[i]
        }
        return h.joinToString("") { it.toUInt().toString(16).padStart(8, '0') }
    }
}
