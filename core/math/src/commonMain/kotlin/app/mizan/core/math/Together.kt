package app.mizan.core.math

/** One line of a shared bill. [eaters] are the places of the people who had it; nobody means that it is still open. */
data class BillItem(val name: String, val quantity: Int, val price: Long, val eaters: Set<Int>) {
    init { require(quantity > 0 && price >= 0) }
    val total: Long get() = MoneyMath.mulDiv(price, quantity.toLong(), 1)
}

/** What one person owes: the food, and the part of tax and service that belongs to it. */
data class BillShare(val items: Long, val tax: Long, val service: Long) { val total: Long get() = MoneyMath.add(items, MoneyMath.add(tax, service)) }

data class BillSplit(val shares: List<BillShare>, val open: Long) {
    /** What is on the paper: every share, and what nobody has taken yet. */
    val total: Long get() = MoneyMath.add(MoneyMath.sum(shares.map { it.total }), open)
}

object BillMath {
    /**
     * Everybody pays what they had. Tax and service are divided in the same proportion, and not a single unit is lost: the parts
     * always add up to the bill. As long as something is [open][BillSplit.open], its part of tax and service stays with the others.
     */
    fun split(items: List<BillItem>, people: Int, tax: Long, service: Long): BillSplit {
        require(people > 0 && tax >= 0 && service >= 0)
        val eaten = LongArray(people)
        var open = 0L
        items.forEachIndexed { n, item ->
            val who = item.eaters.filter { it in 0 until people }.sorted()
            if (who.isEmpty()) open = MoneyMath.add(open, item.total)
            // The leftover unit goes to somebody else with every line, so it is not always the first person who pays it.
            else MoneyMath.splitEvenly(item.total, who.size).forEachIndexed { i, part -> who[(i + n) % who.size].let { eaten[it] = MoneyMath.add(eaten[it], part) } }
        }
        val weights = eaten.toList()
        // Before anything is chosen, tax and service belong to all alike.
        val fair = if (weights.all { it == 0L }) List(people) { 1L } else weights
        val taxes = MoneyMath.splitByWeights(tax, fair)
        val services = MoneyMath.splitByWeights(service, fair)
        return BillSplit(List(people) { BillShare(eaten[it], taxes[it], services[it]) }, open)
    }

    /** "10%" on the paper as an amount. */
    fun fee(items: List<BillItem>, bps: Long): Long = MoneyMath.percentOf(MoneyMath.sum(items.map { it.total }), bps)
}

/** A purchase that is paid in [count] parts. [paid] of them are done. */
data class InstallmentPlan(val total: Long, val count: Int, val paid: Int, val every: Recurrence) {
    init { require(total > 0 && count > 0 && paid in 0..count) }
    /** The parts add up to the total exactly; the first ones are a unit larger when it does not divide evenly. */
    val parts: List<Long> get() = MoneyMath.splitEvenly(total, count)
    val paidAmount: Long get() = MoneyMath.sum(parts.take(paid))
    val remaining: Long get() = MoneyMath.sub(total, paidAmount)
    val done: Boolean get() = paid == count
    val nextAmount: Long? get() = parts.getOrNull(paid)
    val nextDue: CalendarDate? get() = if (done) null else every.occurrence(paid)
    val lastDue: CalendarDate get() = every.occurrence(count - 1)
    fun overdue(today: CalendarDate): Boolean = nextDue?.let { it < today } == true
}

/**
 * A savings circle (gam'eya): everybody pays [share] in every round, and each round one member takes all of it. [turn] is the
 * round in which it is this person's, counted from one.
 */
data class CirclePlan(val share: Long, val members: Int, val turn: Int, val paid: Int, val received: Boolean, val every: Recurrence) {
    init { require(share > 0 && members > 1 && turn in 1..members && paid in 0..members) }
    val payout: Long get() = MoneyMath.mulDiv(share, members.toLong(), 1)
    val payoutDate: CalendarDate get() = every.occurrence(turn - 1)
    val lastDue: CalendarDate get() = every.occurrence(members - 1)
    val nextDue: CalendarDate? get() = if (paid == members) null else every.occurrence(paid)
    val paidAmount: Long get() = MoneyMath.mulDiv(share, paid.toLong(), 1)
    val remaining: Long get() = MoneyMath.sub(payout, paidAmount)
    /** Above zero the circle owes this person money, below zero this person owes the circle. */
    val position: Long get() = MoneyMath.sub(paidAmount, if (received) payout else 0)
    val done: Boolean get() = paid == members && received
}

/** The time spans of a report, as one tap. */
enum class ReportRange { THIS_MONTH, LAST_MONTH, LAST_30, LAST_90, LAST_6_MONTHS, LAST_12_MONTHS, THIS_YEAR, ALL, CUSTOM;

    /** [earliest] is the day of the first entry. Months are whole months, so that they can be compared; the running one counts as one of them. */
    fun period(today: CalendarDate, earliest: CalendarDate? = null, custom: Period? = null): Period {
        val month = TimeRanges.monthOf(today)
        return when (this) {
            THIS_MONTH -> month
            LAST_MONTH -> TimeRanges.monthOf(month.start.plusDays(-1))
            LAST_30 -> Period(today.plusDays(-29), today)
            LAST_90 -> Period(today.plusDays(-89), today)
            LAST_6_MONTHS -> Period(month.start.plusMonths(-5), month.end)
            LAST_12_MONTHS -> Period(month.start.plusMonths(-11), month.end)
            THIS_YEAR -> Period(CalendarDate.of(today.year, 1, 1), month.end)
            ALL -> Period(minOf(earliest ?: today, today), maxOf(today, month.end))
            CUSTOM -> custom ?: month
        }
    }

    companion object {
        /**
         * What a period is compared with. Whole months go against as many months before, a running month only against the same days,
         * and anything else against the same number of days right before it.
         */
        fun before(p: Period, today: CalendarDate): Period {
            val end = maxOf(p.start, minOf(p.end, today))
            if (p.start.day != 1 || p.end != TimeRanges.monthOf(p.end).end) return Period(p.start.plusDays(-Period(p.start, end).days), p.start.plusDays(-1))
            val n = months(p).size
            val last = p.start.plusDays(-1)
            return Period(p.start.plusMonths(-n), if (end == p.end) last else minOf(end.plusMonths(-n), last))
        }

        /** The months a period touches, each cut off where the period begins or ends. */
        fun months(p: Period): List<Period> = generateSequence(TimeRanges.monthOf(p.start)) { TimeRanges.monthOf(it.end.plusDays(1)) }.takeWhile { it.start <= p.end }.map { Period(maxOf(it.start, p.start), minOf(it.end, p.end)) }.toList()
    }
}
