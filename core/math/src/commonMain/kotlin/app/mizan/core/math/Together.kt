package app.mizan.core.math

/** How one line is divided. PIECES counts plates, the others say how the whole line is shared. */
enum class SplitMode { EQUAL, PIECES, WEIGHTS, AMOUNTS, PERCENT }

/**
 * One line of a shared bill. [eaters] are the places of the people who had it; nobody means that it is still open.
 * With another [mode] than EQUAL, [parts] says how much: pieces in 60ths, weights, amounts, or hundredths of a percent.
 */
data class BillItem(val name: String, val quantity: Int, val price: Long, val eaters: Set<Int>, val mode: SplitMode = SplitMode.EQUAL, val parts: Map<Int, Long> = emptyMap(), val uid: String = "") {
    init { require(quantity > 0 && price >= 0) }
    val total: Long get() = MoneyMath.mulDiv(price, quantity.toLong(), 1)

    /** Everybody who has a part in it, in whatever way. */
    val who: Set<Int> get() = if (mode == SplitMode.EQUAL) eaters else parts.filterValues { it > 0 }.keys

    /** Without somebody, and with everyone behind them one place further up. */
    fun without(place: Int): BillItem {
        fun up(i: Int) = if (i > place) i - 1 else i
        return copy(eaters = eaters.filter { it != place }.map(::up).toSet(), parts = parts.filterKeys { it != place }.mapKeys { up(it.key) })
    }

    companion object {
        /** A half, a third, a quarter, a fifth and a sixth of a plate are all whole numbers of these. */
        const val PIECE = 60L
        const val WHOLE = 10_000L
    }
}

/** What stands under the lines of a bill. [fees] are delivery and the like. */
data class BillExtras(val tax: Long = 0, val service: Long = 0, val tip: Long = 0, val fees: Long = 0, val discount: Long = 0) {
    init { require(tax >= 0 && service >= 0 && tip >= 0 && fees >= 0 && discount >= 0) }
    val added: Long get() = MoneyMath.sum(listOf(tax, service, tip, fees))
    val sum: Long get() = MoneyMath.sub(added, discount)
    val none: Boolean get() = added == 0L && discount == 0L
}

/** What one person owes: the food, and the part of everything else that belongs to it. [adjusted] is a change by hand or a rounding. */
data class BillShare(val items: Long, val tax: Long, val service: Long, val tip: Long = 0, val fees: Long = 0, val discount: Long = 0, val adjusted: Long = 0) {
    val total: Long get() = MoneyMath.add(MoneyMath.sub(MoneyMath.sum(listOf(items, tax, service, tip, fees)), discount), adjusted)
}

/** [open] is what nobody has taken yet. Below zero, more was typed than there is on the paper. */
data class BillSplit(val shares: List<BillShare>, val open: Long) {
    /** What is on the paper: every share, and what nobody has taken yet. */
    val total: Long get() = MoneyMath.add(MoneyMath.sum(shares.map { it.total }), open)
}

object BillMath {
    fun split(items: List<BillItem>, people: Int, tax: Long, service: Long): BillSplit = split(items, people, BillExtras(tax, service))

    /**
     * Everybody pays what they had. Tax, service, tip, fees and the discount are divided in the same proportion, and not a single
     * unit is lost: the parts always add up to the bill. As long as something is [open][BillSplit.open], its part of the extras
     * stays with the others. Nobody in [exempt] pays a part of anything they did not have. [fixed] shares were set by hand, and
     * the others carry the difference.
     */
    fun split(items: List<BillItem>, people: Int, extras: BillExtras, exempt: Set<Int> = emptySet(), fixed: Map<Int, Long> = emptyMap()): BillSplit {
        require(people > 0)
        val eaten = LongArray(people)
        var open = 0L
        items.forEachIndexed { n, item -> val (parts, rest) = parts(item, people, n); parts.forEach { (i, x) -> eaten[i] = MoneyMath.add(eaten[i], x) }; open = MoneyMath.add(open, rest) }
        val food = eaten.toList()
        // Before anything is chosen, the extras belong to all alike.
        val fair = if (food.all { it == 0L }) List(people) { if (it in exempt && exempt.size < people) 0L else 1L } else food
        val taxes = MoneyMath.splitByWeights(extras.tax, fair); val services = MoneyMath.splitByWeights(extras.service, fair)
        val tips = MoneyMath.splitByWeights(extras.tip, fair); val fees = MoneyMath.splitByWeights(extras.fees, fair)
        // Nobody can get back more than they pay, so a discount larger than everything taken so far waits with what is open.
        val before = List(people) { MoneyMath.sum(listOf(food[it], taxes[it], services[it], tips[it], fees[it])) }
        val used = minOf(extras.discount, MoneyMath.sum(before))
        open = MoneyMath.sub(open, MoneyMath.sub(extras.discount, used))
        val off = if (used == 0L) List(people) { 0L } else MoneyMath.splitByWeights(used, if (used <= MoneyMath.sum(food)) food else before)
        val shares = List(people) { BillShare(food[it], taxes[it], services[it], tips[it], fees[it], off[it]) }
        return adjust(BillSplit(shares, open), exempt, fixed.filterKeys { it in 0 until people })
    }

    /** What each one has of a line, and what is left of it. [turn] moves the leftover unit on, so it is not always the first who pays it. */
    fun parts(item: BillItem, people: Int, turn: Int = 0): Pair<Map<Int, Long>, Long> {
        val who = item.who.filter { it in 0 until people }.sorted()
        if (who.isEmpty()) return emptyMap<Int, Long>() to item.total
        val given = who.map { item.parts[it] ?: 0L }
        fun weighed(whole: Long): Pair<Map<Int, Long>, Long> {
            val rest = maxOf(0L, whole - MoneyMath.sum(given))
            val l = MoneyMath.splitByWeights(item.total, given + rest)
            return who.zip(l).toMap() to l.last()
        }
        return when (item.mode) {
            SplitMode.EQUAL -> MoneyMath.splitEvenly(item.total, who.size).mapIndexed { i, part -> who[(i + turn) % who.size] to part }.toMap() to 0L
            SplitMode.WEIGHTS -> who.zip(MoneyMath.splitByWeights(item.total, given)).toMap() to 0L
            SplitMode.PIECES -> weighed(item.quantity * BillItem.PIECE)
            SplitMode.PERCENT -> weighed(BillItem.WHOLE)
            SplitMode.AMOUNTS -> who.zip(given).toMap() to MoneyMath.sub(item.total, MoneyMath.sum(given))
        }
    }

    private fun adjust(s: BillSplit, exempt: Set<Int>, fixed: Map<Int, Long>): BillSplit {
        if (fixed.isEmpty()) return s
        val totals = s.shares.map { it.total }
        val gap = MoneyMath.sum(fixed.map { (i, x) -> MoneyMath.sub(totals[i], x) })
        val others = totals.indices.filter { it !in fixed && it !in exempt }
        val weights = others.map { totals[it] }
        // Whoever is left pays the difference in proportion, but nobody can owe less than nothing.
        val moved = if (others.isEmpty()) 0L else if (gap < 0) maxOf(gap, -MoneyMath.sum(weights)) else gap
        val parts = if (moved == 0L) others.map { 0L } else MoneyMath.splitByWeights(moved, if (weights.all { it == 0L }) weights.map { 1L } else weights)
        val more = others.zip(parts).toMap() + fixed.mapValues { (i, x) -> MoneyMath.sub(x, totals[i]) }
        return BillSplit(s.shares.mapIndexed { i, x -> x.copy(adjusted = more[i] ?: 0L) }, MoneyMath.add(s.open, MoneyMath.sub(gap, moved)))
    }

    /** Every share as a round sum. [keeper], who paid at the till, takes what is left over or missing. */
    fun rounded(s: BillSplit, step: Long, keeper: Int): BillSplit {
        if (step <= 1) return s
        val changes = s.shares.mapIndexed { i, x -> if (i == keeper) 0L else MoneyMath.sub(MoneyMath.mulDiv(MoneyMath.mulDiv(x.total, 1, step), step, 1), x.total) }
        val kept = MoneyMath.sub(s.shares[keeper].total, MoneyMath.sum(changes))
        if (kept < 0) return s
        return s.copy(shares = s.shares.mapIndexed { i, x -> x.copy(adjusted = MoneyMath.add(x.adjusted, if (i == keeper) -MoneyMath.sum(changes) else changes[i])) })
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
