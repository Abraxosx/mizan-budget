package app.mizan.core.scan

import kotlin.math.abs

/**
 * Puts the words of three readers back into the lines of the receipt: Latin print, Arabic print and Eastern digits. Each of
 * them sees nonsense in what another one reads well, so for every place on the paper only one of them is believed.
 */
object PageText {
    /** Lines from top to bottom, with a wide gap between columns. In every line the name comes first and the amount last, whichever way it is written. */
    fun lines(latin: List<Word>, arabic: List<Word> = emptyList(), eastern: List<Word> = emptyList()): List<String> = rows(latin, arabic, eastern).map(::text)

    fun rows(latin: List<Word>, arabic: List<Word>, eastern: List<Word>): List<List<Word>> {
        val names = arabic.mapNotNull { w ->
            val t = w.text.filter { it.isLetter() || it == ' ' || it == '-' || it == '/' || it == ':' || it == '.' }.trim(' ', '-', '/', '.', ':')
            if (t.count(::isArabic) >= 2 && eastern.none { covers(it.box, w.box) }) Word(t, w.box) else null
        }
        // On an Arabic page a word that the Arabic reader missed comes back as small Latin letters without a sense, such as
        // "glgul". Shops that print their name in Latin letters begin it with a capital one.
        val arabicPage = names.size >= 4 && names.sumOf { it.text.length } * 2 > latin.sumOf { w -> w.text.count { it.isLetter() } }
        fun nonsense(t: String) = arabicPage && t.length > 3 && t.all { it.isLetter() } && (t[0].isLowerCase() || t.any { it > '\u007F' && !isArabic(it) })
        val rest = latin.filter { w ->
            val letters = w.text.count { it.isLetter() }; val digits = w.text.count { it in '0'..'9' }
            when {
                w.text.isBlank() || nonsense(w.text) || eastern.any { covers(it.box, w.box) || covers(w.box, it.box) && digits * 2 <= w.text.length } -> false
                // Arabic words come back as a few odd Latin letters. A clean number is believed even there.
                else -> names.none { covers(it.box, w.box) } || digits >= 2 && letters == 0
            }
        }
        val all = (rest + eastern + names).sortedBy { it.box.centerY }
        val out = ArrayList<MutableList<Word>>()
        for (w in all) {
            // The nearest line that this word shares most of its height with. A tall heading does not swallow the lines beside it.
            val row = out.filter { r -> val b = r.last().box; val h = (minOf(b.height, w.box.height) * 2 + maxOf(b.height, w.box.height)) / 3; abs(middle(r) - w.box.centerY) < maxOf(4, h * 6 / 10) }.minByOrNull { r -> abs(middle(r) - w.box.centerY) }
            if (row != null) row += w else out += mutableListOf(w)
        }
        return out.sortedBy(::middle)
    }

    private fun middle(r: List<Word>): Int = r.sumOf { it.box.centerY } / r.size

    /** True when most of [b] lies inside [a]. */
    private fun covers(a: Box, b: Box): Boolean {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left); val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return w > 0 && h > 0 && w.toLong() * h * 2 > b.width.toLong() * b.height
    }

    fun isArabic(c: Char): Boolean = c in '\u0620'..'\u064A' || c in '\u0671'..'\u06D3' || c in '\uFB50'..'\uFEFC'

    private fun text(row: List<Word>): String {
        val letters = row.sumOf { w -> w.text.count { it.isLetter() } }
        val right = letters > 0 && row.sumOf { w -> w.text.count(::isArabic) } * 2 > letters
        val sorted = if (right) row.sortedByDescending { it.box.right } else row.sortedBy { it.box.left }
        val out = StringBuilder(); var last: Word? = null
        for (w in sorted) {
            val before = last
            if (before != null) {
                val gap = if (right) before.box.left - w.box.right else w.box.left - before.box.right
                out.append(if (gap > maxOf(before.box.height, w.box.height)) "   " else " ")
            }
            out.append(w.text); last = w
        }
        return out.toString()
    }
}
