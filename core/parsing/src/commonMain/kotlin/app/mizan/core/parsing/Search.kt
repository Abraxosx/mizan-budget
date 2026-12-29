package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import app.mizan.core.math.TimeRanges

/** "coffee last week", "over 50k", "قهوة أمس". What is left after amounts and dates are the words to look for. */
data class SearchQuery(val words: List<String> = emptyList(), val min: Long? = null, val max: Long? = null, val period: Period? = null) {
    val plain: Boolean get() = min == null && max == null && period == null

    companion object {
        private val over = setOf("over", "above", "more", "least", "from", "اكثر", "فوق", "زیاتر", "سەرووی").map(Search::fold).toSet()
        private val under = setOf("under", "below", "less", "most", "upto", "اقل", "تحت", "کەمتر", "خوار").map(Search::fold).toSet()
        private val times = mapOf("k" to 1_000L, "thousand" to 1_000L, "الف" to 1_000L, Search.fold("هەزار") to 1_000L, "m" to 1_000_000L, "million" to 1_000_000L, "مليون" to 1_000_000L)
        private val fill = setOf("than", "at", "the", "in", "on", "من", "عن", "في", "لە", "of", "for").map(Search::fold).toSet()
        private val months = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

        fun read(text: String, decimals: Int, today: CalendarDate): SearchQuery {
            val w = Search.fold(text).split(Regex("""\s+|,\s+|،\s*""")).filter { it.isNotBlank() }
            val words = ArrayList<String>(); var min: Long? = null; var max: Long? = null; var period: Period? = null
            var i = 0
            fun at(k: Int) = w.getOrNull(k).orEmpty()
            fun amount(k: Int): Pair<Long, Int>? {
                val one = at(k); if (one.isEmpty() || !one[0].isDigit()) return null
                val two = times[at(k + 1)]
                val end = one.takeLastWhile { it.isLetter() }
                val v = AmountParser.parse(one.dropLast(end.length), decimals)?.takeIf { it > 0 } ?: return null
                val by = two ?: if (end.isEmpty()) 1L else times[end] ?: return null
                return if (v > Long.MAX_VALUE / 1_000_000) null else v * by to if (two != null) 2 else 1
            }
            while (i < w.size) {
                val x = w[i]
                if (x in over || x in under || x == ">" || x == "<") {
                    var k = i + 1; while (at(k) in fill) k++
                    val a = amount(k)
                    if (a != null) { if (x in over || x == ">") min = a.first else max = a.first; i = k + a.second; continue }
                }
                val y = at(i + 1)
                val p = when {
                    x == "today" || x == "اليوم" || x == Search.fold("ئەمڕۆ") -> Period(today, today) to 1
                    x == "yesterday" || x == "امس" || x == Search.fold("دوێنێ") -> today.plusDays(-1).let { Period(it, it) } to 1
                    (x == "last" || x == "past") && y == "week" || x == "الاسبوع" && y == "الماضي" -> Period(today.plusDays(-13), today.plusDays(-7)).let { Period(it.start, today.plusDays(-1)) } to 2
                    x == "last" && y == "month" || x == "الشهر" && y == "الماضي" -> TimeRanges.monthOf(today.plusMonths(-1)) to 2
                    x == "this" && y == "week" || x == "هذا" && y == "الاسبوع" -> Period(today.plusDays(-6), today) to 2
                    x == "this" && y == "month" || x == "هذا" && y == "الشهر" -> TimeRanges.monthOf(today) to 2
                    x == "last" && y == "year" -> Period(CalendarDate.of(today.year - 1, 1, 1), CalendarDate.of(today.year - 1, 12, 31)) to 2
                    x.length >= 3 && (x != "may" || w.size > 1) && months.any { it == x || it.take(3) == x } && (i == 0 || at(i - 1) in fill || w.size > 1) -> {
                        val m = months.indexOfFirst { it == x || it.take(3) == x } + 1
                        TimeRanges.monthOf(CalendarDate.of(if (m > today.month) today.year - 1 else today.year, m, 1)) to 1
                    }
                    else -> null
                }
                if (p != null && period == null) { period = p.first; i += p.second; continue }
                if (x !in fill || w.size == 1) words += x
                i++
            }
            return SearchQuery(words, min, max, period)
        }
    }
}

object Search {
    private val same = mapOf('أ' to 'ا', 'إ' to 'ا', 'آ' to 'ا', 'ٱ' to 'ا', 'ى' to 'ي', 'ی' to 'ي', 'ة' to 'ه', 'ە' to 'ه', 'ؤ' to 'و', 'ئ' to 'ي', 'ک' to 'ك', 'ڕ' to 'ر', 'ڵ' to 'ل', 'ۆ' to 'و', 'ێ' to 'ي', 'é' to 'e', 'è' to 'e', 'ç' to 'c', 'ü' to 'u', 'ö' to 'o', 'ş' to 's', 'ı' to 'i')
    /** Letters that people mix up become one, digits of the East become ours, and marks go. */
    fun fold(s: String): String = buildString(s.length) { for (c in Numerals.normalize(s).lowercase()) { if (c in '\u064B'..'\u0652' || c == '\u0640') continue; append(same[c] ?: c) } }

    /** Every word has to be found, each one also with a slip of the finger. */
    fun matches(words: List<String>, vararg texts: String): Boolean {
        if (words.isEmpty()) return true
        val all = texts.joinToString(" ") { fold(it) }; val parts = all.split(' ', '-', '/', '.', ',', '·').filter { it.isNotEmpty() }
        return words.all { w -> val x = fold(w); all.contains(x) || x.length >= 4 && parts.any { near(x, it) } }
    }

    /** One slip in a word of four letters, two in a long one. Two letters that changed places count as one. */
    fun near(a: String, b: String): Boolean {
        val allowed = if (a.length >= 8) 2 else 1
        // Somebody may still be typing, so the beginning of a longer word counts too.
        return listOf(b, b.take(a.length), b.take(a.length + 1)).distinct().any { distance(a, it, allowed) <= allowed }
    }

    private fun distance(a: String, b: String, limit: Int): Int {
        if (a.length - b.length > limit || b.length - a.length > limit) return limit + 1
        var before = IntArray(b.length + 1); var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val now = IntArray(b.length + 1); now[0] = i
            for (j in 1..b.length) {
                now[j] = minOf(last[j] + 1, now[j - 1] + 1, last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) now[j] = minOf(now[j], before[j - 2] + 1)
            }
            before = last; last = now
        }
        return last[b.length]
    }
}

/** "POS*NOORI FD 04/26 SLY" is what a bank writes. "Noori Food" is what a person calls it. */
object ShopNames {
    private val noise = setOf("pos", "purchase", "payment", "pmt", "debit", "credit", "card", "visa", "mastercard", "txn", "trx", "ref", "auth", "ecom", "ecommerce", "atm", "online", "intl", "iq", "irq", "iraq", "sly", "slm", "sul", "ebl", "erb", "bgd", "bgw", "bsr", "krk", "dhk", "ltd", "llc", "inc", "co", "www", "com")
    private val short = mapOf("fd" to "Food", "mkt" to "Market", "mrkt" to "Market", "rest" to "Restaurant", "rst" to "Restaurant", "pharm" to "Pharmacy", "phar" to "Pharmacy", "supermkt" to "Supermarket", "stn" to "Station", "caf" to "Cafe", "elec" to "Electronics", "ctr" to "Center", "hosp" to "Hospital")

    /** [known] are names this person has used before; a cut-off name is completed from them. */
    fun clean(raw: String, known: Collection<String> = emptyList()): String {
        val text = raw.trim()
        // Somebody wrote this by hand: it stays exactly as it is.
        val machine = text.any { it == '*' || it == '#' } || text.any { it.isLetter() } && text.none { it.isLowerCase() } && text.any { it in 'A'..'Z' } && (text.any { it.isDigit() } || text.split(' ').any { it.lowercase() in noise || it.lowercase() in short })
        if (!machine) return text
        val words = text.split(' ', '*', '#', '/', '-', '_', '.', ',').filter { w -> w.isNotEmpty() && w.none { it.isDigit() } && w.length > 1 && w.lowercase() !in noise }
        if (words.isEmpty()) return text
        known.filter { it.isNotBlank() && !it.contains('*') }.firstOrNull { k -> val kw = k.split(' ').filter { it.isNotEmpty() }; kw.size == words.size && kw.indices.all { fits(words[it], kw[it]) } }?.let { return it }
        return words.joinToString(" ") { w -> short[w.lowercase()] ?: w.lowercase().replaceFirstChar { it.uppercase() } }
    }

    /** The letters of a short form in their order, beginning with the same one. */
    private fun fits(short: String, full: String): Boolean {
        val s = short.lowercase(); val f = full.lowercase()
        if (s.isEmpty() || f.isEmpty() || s[0] != f[0]) return false
        var i = 0; for (c in f) if (i < s.length && s[i] == c) i++
        return i == s.length && (s.length >= 3 || s.length * 3 >= f.length)
    }
}

/** Words the scanner misreads again and again on the receipts of one person, put right before anything is understood from them. */
object OcrWords {
    fun fix(line: String, words: Map<String, String>): String {
        if (words.isEmpty() || line.isBlank()) return line
        var out = line
        // The longest first, so that a whole name wins over one word of it.
        for ((wrong, right) in words.entries.sortedByDescending { it.key.length }) {
            if (wrong.isBlank()) continue
            var from = 0
            while (true) {
                val i = out.indexOf(wrong, from, ignoreCase = true); if (i < 0) break
                val end = i + wrong.length
                val alone = (i == 0 || !out[i - 1].isLetterOrDigit()) && (end == out.length || !out[end].isLetterOrDigit())
                if (alone) { out = out.substring(0, i) + right + out.substring(end); from = i + right.length } else from = end
            }
        }
        return out
    }
}
