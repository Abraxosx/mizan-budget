package app.mizan.core.math

enum class Weekday { MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY }

/**
 * A calendar day with no time zone. Transactions keep this next to their UTC timestamp, so a trip
 * across time zones never moves an entry to another day.
 */
data class CalendarDate(val epochDay: Long) : Comparable<CalendarDate> {
    private val civil: Triple<Int, Int, Int> get() = civilFromDays(epochDay)
    val year: Int get() = civil.first
    val month: Int get() = civil.second
    val day: Int get() = civil.third

    val weekday: Weekday get() = Weekday.entries[(epochDay + 3).mod(7L).toInt()]
    val lengthOfMonth: Int get() = civil.let { daysInMonth(it.first, it.second) }

    fun plusDays(n: Int): CalendarDate = CalendarDate(epochDay + n)

    /** Clamps to the last day when the target month is shorter. */
    fun plusMonths(n: Int): CalendarDate {
        val (y, m, d) = civil
        val index = y * 12L + (m - 1) + n
        val ny = index.floorDiv(12L).toInt()
        val nm = index.mod(12L).toInt() + 1
        return of(ny, nm, minOf(d, daysInMonth(ny, nm)))
    }

    fun withDayClamped(d: Int): CalendarDate {
        val (y, m, _) = civil
        return of(y, m, d.coerceIn(1, daysInMonth(y, m)))
    }

    fun daysUntil(other: CalendarDate): Int = (other.epochDay - epochDay).toInt()

    override fun compareTo(other: CalendarDate): Int = epochDay.compareTo(other.epochDay)

    override fun toString(): String {
        val (y, m, d) = civil
        return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
    }

    companion object {
        fun of(year: Int, month: Int, day: Int): CalendarDate {
            require(month in 1..12 && day in 1..daysInMonth(year, month)) { "invalid date $year-$month-$day" }
            return CalendarDate(daysFromCivil(year, month, day))
        }

        fun ofOrNull(year: Int, month: Int, day: Int): CalendarDate? =
            if (year in 1..9999 && month in 1..12 && day in 1..daysInMonth(year, month)) of(year, month, day) else null

        /** Strict `YYYY-MM-DD`. */
        fun parse(iso: String): CalendarDate = parseOrNull(iso) ?: throw IllegalArgumentException("invalid date: $iso")

        fun parseOrNull(iso: String): CalendarDate? {
            if (iso.length != 10 || iso[4] != '-' || iso[7] != '-') return null
            val y = iso.substring(0, 4).toIntOrNull() ?: return null
            val m = iso.substring(5, 7).toIntOrNull() ?: return null
            val d = iso.substring(8, 10).toIntOrNull() ?: return null
            return ofOrNull(y, m, d)
        }

        /** The local calendar day of a UTC instant, given the zone's offset at that instant. */
        fun fromUtcMillis(utcMillis: Long, offsetMillis: Long): CalendarDate =
            CalendarDate((utcMillis + offsetMillis).floorDiv(86_400_000L))

        fun isLeap(y: Int): Boolean = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0

        fun daysInMonth(y: Int, m: Int): Int = when (m) {
            2 -> if (isLeap(y)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }

        // Howard Hinnant's proleptic Gregorian algorithms.
        private fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
            val y = if (m <= 2) y0 - 1L else y0.toLong()
            val era = y.floorDiv(400L)
            val yoe = y - era * 400
            val doy = (153L * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097 + doe - 719468
        }

        private fun civilFromDays(z0: Long): Triple<Int, Int, Int> {
            val z = z0 + 719468
            val era = z.floorDiv(146097L)
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
            val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
            val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
            return Triple(y.toInt(), m, d)
        }
    }
}

/** An inclusive span of days. */
data class Period(val start: CalendarDate, val end: CalendarDate) {
    init { require(start <= end) { "period ends before it starts" } }

    val days: Int get() = start.daysUntil(end) + 1
    operator fun contains(d: CalendarDate): Boolean = d in start..end

    /** 1-based index of [today] inside the period, clamped to its bounds. */
    fun dayIndex(today: CalendarDate): Int = (start.daysUntil(today) + 1).coerceIn(1, days)

    /** Days left including [today]; 0 once the period is over. */
    fun daysRemaining(today: CalendarDate): Int = when {
        today < start -> days
        today > end -> 0
        else -> today.daysUntil(end) + 1
    }

    fun dates(): List<CalendarDate> = List(days) { start.plusDays(it) }
}
