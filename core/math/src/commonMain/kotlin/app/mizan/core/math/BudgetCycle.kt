package app.mizan.core.math

/** When a budget period starts and ends. */
sealed interface BudgetCycle {
    fun periodContaining(date: CalendarDate): Period
    fun next(period: Period): Period = periodContaining(period.end.plusDays(1))
    fun previous(period: Period): Period = periodContaining(period.start.plusDays(-1))
    fun encode(): String

    /** Starts on a fixed day of the month. Day 31 falls back to the last day of short months. */
    data class Monthly(val startDay: Int = 1) : BudgetCycle {
        init { require(startDay in 1..31) }

        override fun periodContaining(date: CalendarDate): Period {
            val thisStart = date.withDayClamped(startDay)
            val start = if (date >= thisStart) thisStart else date.withDayClamped(1).plusMonths(-1).withDayClamped(startDay)
            val nextStart = start.withDayClamped(1).plusMonths(1).withDayClamped(startDay)
            return Period(start, nextStart.plusDays(-1))
        }

        override fun encode() = "monthly:$startDay"
    }

    /** Weekly (7), biweekly (14) or any fixed length counted from a known payday. */
    data class EveryDays(val anchor: CalendarDate, val length: Int = 14) : BudgetCycle {
        init { require(length in 1..366) }

        override fun periodContaining(date: CalendarDate): Period {
            val index = (date.epochDay - anchor.epochDay).floorDiv(length.toLong())
            val start = CalendarDate(anchor.epochDay + index * length)
            return Period(start, start.plusDays(length - 1))
        }

        override fun encode() = "every:$length:$anchor"
    }

    /** Irregular paydays. Outside the known dates the typical gap is used. */
    data class Paydays(val dates: List<CalendarDate>) : BudgetCycle {
        private val sorted = dates.distinct().sorted()
        init { require(sorted.isNotEmpty()) { "at least one payday is needed" } }

        private val typicalGap: Int =
            sorted.zipWithNext { a, b -> a.daysUntil(b) }.sorted().let { if (it.isEmpty()) 30 else it[it.size / 2] }

        override fun periodContaining(date: CalendarDate): Period {
            val first = sorted.first()
            val last = sorted.last()
            if (date < first) return EveryDays(first, typicalGap).periodContaining(date)
            if (date >= last) return EveryDays(last, typicalGap).periodContaining(date)
            val i = sorted.indexOfLast { it <= date }
            return Period(sorted[i], sorted[i + 1].plusDays(-1))
        }

        override fun encode() = "paydays:" + sorted.joinToString(",")
    }

    companion object {
        fun decode(text: String): BudgetCycle = runCatching {
            val parts = text.split(':')
            when (parts[0]) {
                "every" -> EveryDays(CalendarDate.parse(parts[2]), parts[1].toInt())
                "paydays" -> Paydays(parts[1].split(',').map(CalendarDate::parse))
                else -> Monthly(parts[1].toInt())
            }
        }.getOrDefault(Monthly(1))
    }
}

enum class RangeKind { WEEK, CYCLE, MONTH, QUARTER, YEAR, ALL, CUSTOM }

/** The universal time-range switcher used by every chart. */
object TimeRanges {
    fun resolve(
        kind: RangeKind,
        today: CalendarDate,
        cycle: BudgetCycle,
        firstWeekday: Weekday = Weekday.SATURDAY,
        earliest: CalendarDate? = null,
        custom: Period? = null,
    ): Period = when (kind) {
        RangeKind.WEEK -> weekOf(today, firstWeekday)
        RangeKind.CYCLE -> cycle.periodContaining(today)
        RangeKind.MONTH -> monthOf(today)
        RangeKind.QUARTER -> {
            val start = CalendarDate.of(today.year, (today.month - 1) / 3 * 3 + 1, 1)
            Period(start, start.plusMonths(3).plusDays(-1))
        }
        RangeKind.YEAR -> Period(CalendarDate.of(today.year, 1, 1), CalendarDate.of(today.year, 12, 31))
        RangeKind.ALL -> Period(minOf(earliest ?: today, today), today)
        RangeKind.CUSTOM -> custom ?: monthOf(today)
    }

    /** The equally shaped period immediately before [period], for delta chips. */
    fun previous(kind: RangeKind, period: Period, cycle: BudgetCycle): Period = when (kind) {
        RangeKind.CYCLE -> cycle.previous(period)
        RangeKind.MONTH -> monthOf(period.start.plusDays(-1))
        RangeKind.QUARTER -> Period(period.start.plusMonths(-3), period.start.plusDays(-1))
        RangeKind.YEAR -> Period(period.start.plusMonths(-12), period.start.plusDays(-1))
        else -> Period(period.start.plusDays(-period.days), period.start.plusDays(-1))
    }

    fun shift(kind: RangeKind, period: Period, cycle: BudgetCycle, forward: Boolean): Period {
        if (!forward) return previous(kind, period, cycle)
        return when (kind) {
            RangeKind.CYCLE -> cycle.next(period)
            RangeKind.MONTH -> monthOf(period.end.plusDays(1))
            RangeKind.QUARTER -> period.end.plusDays(1).let { Period(it, it.plusMonths(3).plusDays(-1)) }
            RangeKind.YEAR -> period.end.plusDays(1).let { Period(it, it.plusMonths(12).plusDays(-1)) }
            else -> Period(period.end.plusDays(1), period.end.plusDays(period.days))
        }
    }

    fun monthOf(d: CalendarDate): Period = Period(d.withDayClamped(1), d.withDayClamped(31))

    fun weekOf(d: CalendarDate, first: Weekday): Period {
        val back = (d.weekday.ordinal - first.ordinal).mod(7)
        val start = d.plusDays(-back)
        return Period(start, start.plusDays(6))
    }
}

enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

/** Occurrences are always computed from [anchor], so a bill on the 31st never drifts to the 28th. */
data class Recurrence(
    val frequency: Frequency,
    val interval: Int,
    val anchor: CalendarDate,
    val until: CalendarDate? = null,
) {
    init { require(interval >= 1) }

    fun occurrence(n: Int): CalendarDate = when (frequency) {
        Frequency.DAILY -> anchor.plusDays(n * interval)
        Frequency.WEEKLY -> anchor.plusDays(n * interval * 7)
        Frequency.MONTHLY -> anchor.plusMonths(n * interval)
        Frequency.YEARLY -> anchor.plusMonths(n * interval * 12)
    }

    fun occurrencesIn(period: Period): List<CalendarDate> {
        val last = until?.let { minOf(it, period.end) } ?: period.end
        val out = ArrayList<CalendarDate>()
        var n = firstIndexAtOrAfter(period.start)
        while (true) {
            val d = occurrence(n++)
            if (d > last) break
            out += d
        }
        return out
    }

    fun nextOnOrAfter(date: CalendarDate): CalendarDate? =
        occurrence(firstIndexAtOrAfter(date)).takeIf { until == null || it <= until }

    private fun firstIndexAtOrAfter(date: CalendarDate): Int {
        if (date <= anchor) return 0
        val gap = anchor.daysUntil(date)
        val roughDays = when (frequency) {
            Frequency.DAILY -> interval
            Frequency.WEEKLY -> interval * 7
            Frequency.MONTHLY -> interval * 31
            Frequency.YEARLY -> interval * 366
        }
        var n = gap / roughDays
        while (occurrence(n) < date) n++
        return n
    }

    /** Average cost per month of an amount that repeats on this schedule. */
    fun monthlyEquivalent(amount: Long): Long = when (frequency) {
        Frequency.DAILY -> MoneyMath.mulDiv(amount, 365, 12L * interval)
        Frequency.WEEKLY -> MoneyMath.mulDiv(amount, 52, 12L * interval)
        Frequency.MONTHLY -> MoneyMath.mulDiv(amount, 1, interval.toLong())
        Frequency.YEARLY -> MoneyMath.mulDiv(amount, 1, 12L * interval)
    }
}
