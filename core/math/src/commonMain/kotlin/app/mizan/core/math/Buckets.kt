package app.mizan.core.math

/** One planned amount. It repeats every period until a newer plan for the same category replaces it. */
data class Allocation(
    val categoryId: Long,
    val periodStart: CalendarDate,
    val amount: Long,
    /** Net amount moved in from (or out to) other buckets. It counts in this one period only. */
    val moved: Long = 0,
    /** Hands an unused rest to the next period. */
    val rollover: Boolean = false,
)

enum class BucketLevel { OK, NEAR, EXHAUSTED }

data class BucketBalance(val categoryId: Long, val allocated: Long, val carriedIn: Long, val moved: Long, val spent: Long, val rollover: Boolean = false) {
    /** Everything this bucket may spend in the period. */
    val available: Long get() = MoneyMath.add(MoneyMath.add(allocated, carriedIn), moved)
    val remaining: Long get() = MoneyMath.sub(available, spent)
    val usedBps: Long get() = if (available > 0) MoneyMath.ratioBps(spent, available) ?: 0 else if (spent > 0) MoneyMath.BPS else 0

    val level: BucketLevel get() = when {
        spent > 0 && remaining <= 0 -> BucketLevel.EXHAUSTED
        remaining < 0 -> BucketLevel.EXHAUSTED
        usedBps >= BucketMath.NEAR_BPS -> BucketLevel.NEAR
        else -> BucketLevel.OK
    }
}

/** What an expense would do to the bucket it comes out of. [shortfall] is the part the bucket cannot pay. */
data class Deduction(val categoryId: Long, val before: Long, val after: Long) {
    val shortfall: Long get() = if (after >= 0) 0 else minOf(-after, before - after)
}

/** Dividing money into category and subcategory buckets, and taking expenses out of exactly one of them. */
object BucketMath {
    const val NEAR_BPS = 7_500L

    /** The subcategory's own bucket, or the closest one above it. Null when no bucket covers the category. */
    fun source(categoryId: Long?, parentOf: Map<Long, Long?>, buckets: Set<Long>): Long? {
        var id = categoryId
        var steps = 0
        while (id != null && steps++ < 16) {
            if (id in buckets) return id
            id = parentOf[id]
        }
        return null
    }

    /** The newest plan of every category that is in force in the period starting at [start]. A zero plan closes the bucket. */
    fun inForce(plans: List<Allocation>, start: CalendarDate): Map<Long, Allocation> = plans.filter { it.periodStart <= start }.groupBy { it.categoryId }
        .mapValues { (_, l) -> l.maxBy { it.periodStart }.let { if (it.periodStart == start) it else it.copy(periodStart = start, moved = 0) } }
        .filterValues { it.amount != 0L || it.moved != 0L }

    /**
     * Balances of the last of [periods] (oldest first, back to back). [spent] gives the spending per category
     * of one period. Each expense is taken out of one bucket only, so the buckets always add up.
     */
    fun balances(plans: List<Allocation>, periods: List<Period>, parentOf: Map<Long, Long?>, spent: (Period) -> Map<Long?, Long>): Map<Long, BucketBalance> {
        var carried = emptyMap<Long, Long>()
        var result = emptyMap<Long, BucketBalance>()
        for (p in periods) {
            val plan = inForce(plans, p.start)
            val ids = plan.keys + carried.keys
            val used = HashMap<Long, Long>()
            for ((category, amount) in spent(p)) source(category, parentOf, ids)?.let { used[it] = MoneyMath.add(used[it] ?: 0, amount) }
            result = ids.associateWith { id ->
                val a = plan[id]
                BucketBalance(id, a?.amount ?: 0, carried[id] ?: 0, a?.moved ?: 0, used[id] ?: 0, a?.rollover ?: true)
            }
            carried = result.filterValues { it.rollover && it.remaining > 0 }.mapValues { it.value.remaining }
        }
        return result
    }

    /** Money at hand that no bucket has claimed yet. Negative when more was divided than there is. */
    fun undivided(moneyAtHand: Long, balances: Collection<BucketBalance>): Long = MoneyMath.sub(moneyAtHand, MoneyMath.sum(balances.map { maxOf(0, it.remaining) }))

    fun deduct(b: BucketBalance, amount: Long): Deduction = Deduction(b.categoryId, b.remaining, MoneyMath.sub(b.remaining, amount))

    /** Checks a move and returns the two changed plans for the period: first the giver, then the taker. */
    fun move(from: BucketBalance, to: BucketBalance, amount: Long, start: CalendarDate): Pair<Allocation, Allocation> {
        require(from.categoryId != to.categoryId) { "two different buckets" }
        require(amount > 0 && amount <= from.remaining) { "more than the bucket holds" }
        return Allocation(from.categoryId, start, from.allocated, MoneyMath.sub(from.moved, amount), from.rollover) to
            Allocation(to.categoryId, start, to.allocated, MoneyMath.add(to.moved, amount), to.rollover)
    }

    /** Buckets that could cover [shortfall] of bucket [id], those with the most left first. */
    fun donors(id: Long, shortfall: Long, balances: Collection<BucketBalance>): List<BucketBalance> =
        balances.filter { it.categoryId != id && it.remaining > 0 && shortfall > 0 }.sortedWith(compareByDescending<BucketBalance> { it.remaining >= shortfall }.thenByDescending { it.remaining })

    /** Shares [total] out like last time: by weight, without losing a single minor unit. */
    fun divide(total: Long, weights: Map<Long, Long>): Map<Long, Long> = weights.keys.toList().let { ids -> ids.zip(MoneyMath.splitByWeights(total, ids.map { weights.getValue(it) })).toMap() }
}
