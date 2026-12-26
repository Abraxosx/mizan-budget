package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate

enum class DateOrder { DMY, MDY, YMD }

object DateParser {
    private val months: Map<String, Int> = buildMap {
        listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").forEachIndexed { i, m -> put(m, i + 1) }
    }
    private val numeric = Regex("""(\d{1,4})[/\-.](\d{1,2})[/\-.](\d{1,4})""")
    private val compact = Regex("""(?<!\d)(\d{4})(\d{2})(\d{2})(?!\d{1,5}(?:\D|$))""")
    private val dayMonth = Regex("""(\d{1,2})[\s\-/]*([a-z]{3})[a-z]*[\s\-/,]*(\d{4}|\d{2})""")
    private val monthDay = Regex("""([a-z]{3})[a-z]*\s+(\d{1,2}),?\s+(\d{4})""")

    fun parse(raw: String, order: DateOrder = DateOrder.DMY): CalendarDate? {
        val t = Numerals.clean(raw).trim().lowercase()
        numeric.find(t)?.let { m ->
            val (a, b, c) = m.destructured
            val x = a.toInt(); val y = b.toInt(); val z = c.toInt()
            if (a.length == 4) return CalendarDate.ofOrNull(x, y, z)
            if (c.length == 3) return null
            val year = expandYear(z, c.length)
            return when (order) {
                DateOrder.YMD -> if (a.length <= 2 && c.length <= 2) CalendarDate.ofOrNull(expandYear(x, 2), y, z) else CalendarDate.ofOrNull(year, y, x)
                DateOrder.DMY -> CalendarDate.ofOrNull(year, y, x)
                DateOrder.MDY -> CalendarDate.ofOrNull(year, x, y)
            }
        }
        dayMonth.find(t)?.let { m ->
            val (dd, mon, yy) = m.destructured
            months[mon]?.let { return CalendarDate.ofOrNull(expandYear(yy.toInt(), yy.length), it, dd.toInt()) }
        }
        monthDay.find(t)?.let { m ->
            val (mon, dd, yy) = m.destructured
            months[mon]?.let { return CalendarDate.ofOrNull(yy.toInt(), it, dd.toInt()) }
        }
        compact.find(t)?.let { m ->
            val (yy, mm, dd) = m.destructured
            return CalendarDate.ofOrNull(yy.toInt(), mm.toInt(), dd.toInt())
        }
        return null
    }

    /** Guesses day-first or month-first from a whole column of dates. */
    fun detectOrder(samples: List<String>): DateOrder {
        var dayFirst = 0
        var monthFirst = 0
        for (s in samples) {
            val m = numeric.find(Numerals.clean(s)) ?: continue
            val (a, b, _) = m.destructured
            if (a.length == 4) return DateOrder.YMD
            if (a.toInt() > 12) dayFirst++
            if (b.toInt() > 12) monthFirst++
        }
        return if (monthFirst > dayFirst) DateOrder.MDY else DateOrder.DMY
    }

    private fun expandYear(y: Int, digits: Int): Int = if (digits >= 4) y else if (y >= 70) 1900 + y else 2000 + y
}
