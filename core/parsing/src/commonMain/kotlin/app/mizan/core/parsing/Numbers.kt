package app.mizan.core.parsing

import app.mizan.core.math.MoneyMath

/** Makes Eastern Arabic, Persian/Kurdish and full-width digits readable by every parser. */
object Numerals {
    fun normalize(text: String): String = buildString(text.length) {
        for (c in text) append(
            when (c) {
                in '\u0660'..'\u0669' -> '0' + (c - '\u0660') // Arabic-Indic
                in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0') // Persian, Kurdish, Urdu
                in '\uFF10'..'\uFF19' -> '0' + (c - '\uFF10') // full-width
                '\u066B' -> '.' // Arabic decimal separator
                '\u066C' -> ',' // Arabic thousands separator
                '\u060C' -> ',' // Arabic comma
                '\u2212' -> '-'
                '\u00A0', '\u202F', '\u2009' -> ' '
                else -> c
            },
        )
    }

    /** Also drops bidirectional control marks that banks put around amounts. */
    fun clean(text: String): String =
        normalize(text).filter { it !in '\u200B'..'\u200F' && it !in '\u202A'..'\u202E' && it !in '\u2066'..'\u2069' && it != '\uFEFF' }

    fun toEastern(text: String): String = buildString(text.length) {
        for (c in text) append(if (c in '0'..'9') '\u0660' + (c - '0') else c)
    }
}

object AmountParser {
    /**
     * Turns "18,000", "1.234,56", "1 234.5", "(45.00)", "-12" into minor units.
     * Returns null for anything that is not one clean number.
     */
    fun parse(raw: String, decimals: Int): Long? {
        var t = Numerals.clean(raw).trim()
        if (t.isEmpty()) return null
        var negative = false
        if (t.startsWith("(") && t.endsWith(")")) {
            negative = true
            t = t.substring(1, t.length - 1).trim()
        }
        if (t.endsWith("-")) { negative = !negative; t = t.dropLast(1).trim() }
        if (t.startsWith("-")) { negative = !negative; t = t.drop(1).trim() } else if (t.startsWith("+")) t = t.drop(1).trim()
        if (t.isEmpty() || !t.first().let { it in '0'..'9' || it == '.' || it == ',' }) return null
        if (t.any { it !in '0'..'9' && it != '.' && it != ',' && it != ' ' && it != '\'' }) return null
        t = t.replace(" ", "").replace("'", "")

        val point = decimalSeparatorIndex(t, decimals)
        val wholeText = (if (point >= 0) t.substring(0, point) else t).filter { it in '0'..'9' }
        val fracText = if (point >= 0) t.substring(point + 1) else ""
        if (fracText.any { it !in '0'..'9' }) return null
        if (wholeText.isEmpty() && fracText.isEmpty()) return null
        if (wholeText.length > 15) return null

        var unit = 1L
        repeat(decimals) { unit *= 10 }
        val whole = MoneyMath.mulDiv(wholeText.ifEmpty { "0" }.toLong(), unit, 1)
        val frac = if (fracText.isEmpty()) 0L else {
            val digits = fracText.take(12)
            var scale = 1L
            repeat(digits.length) { scale *= 10 }
            MoneyMath.mulDiv(digits.toLong(), unit, scale)
        }
        val value = MoneyMath.add(whole, frac)
        return if (negative) -value else value
    }

    /** Index of the decimal separator, or -1 when every separator groups thousands. */
    private fun decimalSeparatorIndex(t: String, decimals: Int): Int {
        val dot = t.lastIndexOf('.')
        val comma = t.lastIndexOf(',')
        if (dot < 0 && comma < 0) return -1
        if (dot >= 0 && comma >= 0) return maxOf(dot, comma)
        val sep = maxOf(dot, comma)
        val c = t[sep]
        if (t.count { it == c } > 1) return -1
        val after = t.length - sep - 1
        if (after != 3) return sep
        // "1.250": thousands for most currencies, decimals for 3-decimal ones written with a dot.
        val head = t.substring(0, sep)
        if (head.isEmpty() || head == "0") return sep
        return if (c == '.' && decimals >= 3) sep else -1
    }

    /** Plain decimal text such as "12.50" for a minor-unit amount. */
    fun toPlain(minor: Long, decimals: Int): String {
        if (decimals == 0) return minor.toString()
        val digits = MoneyMath.abs(minor).toString().padStart(decimals + 1, '0')
        val sign = if (minor < 0) "-" else ""
        return sign + digits.dropLast(decimals) + "." + digits.takeLast(decimals)
    }
}

/** Calculator keypad engine: exact integer math on micro-units, standard precedence. */
object Calculator {
    private const val MICRO = 1_000_000L

    /** Result in minor units, or null while the expression is incomplete or invalid. */
    fun evaluate(expression: String, decimals: Int): Long? {
        val e = Numerals.clean(expression).replace('×', '*').replace('÷', '/').replace('−', '-').replace(",", "").replace(" ", "")
        if (e.isEmpty()) return null
        return runCatching {
            val p = Parser(e)
            val micro = p.expression()
            if (!p.done) return null
            var unit = 1L
            repeat(decimals) { unit *= 10 }
            MoneyMath.mulDiv(micro, unit, MICRO)
        }.getOrNull()
    }

    fun isExpression(text: String): Boolean = Numerals.clean(text).drop(1).any { it in "+-*/×÷−%" }

    private class Parser(private val s: String) {
        private var i = 0
        val done get() = i == s.length

        fun expression(): Long {
            var v = term()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i++]
                val start = i
                val r = term()
                // "200 + 10%" means ten percent of the running total.
                val isPercent = s.substring(start, i).let { t -> t.endsWith("%") && t.none { it in "*/" } }
                val x = if (isPercent) MoneyMath.mulDiv(v, r, MICRO) else r
                v = if (op == '+') MoneyMath.add(v, x) else MoneyMath.sub(v, x)
            }
            return v
        }

        private fun term(): Long {
            var v = factor()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]
                val r = factor()
                v = if (op == '*') MoneyMath.mulDiv(v, r, MICRO) else MoneyMath.mulDiv(v, MICRO, r)
            }
            return v
        }

        private fun factor(): Long {
            if (i < s.length && s[i] == '-') { i++; return -factor() }
            var v = if (i < s.length && s[i] == '(') {
                i++
                val inner = expression()
                require(i < s.length && s[i] == ')')
                i++
                inner
            } else number()
            if (i < s.length && s[i] == '%') { i++; v = MoneyMath.mulDiv(v, 1, 100) }
            return v
        }

        private fun number(): Long {
            val start = i
            while (i < s.length && (s[i] in '0'..'9' || s[i] == '.')) i++
            val t = s.substring(start, i)
            require(t.isNotEmpty() && t != "." && t.count { it == '.' } <= 1)
            val whole = t.substringBefore('.').ifEmpty { "0" }.toLong()
            val frac = t.substringAfter('.', "").take(6).padEnd(6, '0').toLong()
            return MoneyMath.add(MoneyMath.mulDiv(whole, MICRO, 1), frac)
        }
    }
}
