package app.mizan.core.math

/** Shares an income out over categories. */
object DivideMoney {
    /** [weight] says how large this part is next to the others of its group. */
    data class Part(val id: Long, val bucket: Bucket, val weight: Long)

    /**
     * Half for needs, 30 % for wants and 20 % for savings, and inside each group by weight. Amounts are round figures, and
     * every group with at least one part adds up to its share exactly. The share of an empty group stays undivided.
     */
    fun fiftyThirtyTwenty(total: Long, parts: List<Part>, shares: Map<Bucket, Long> = FiftyThirtyTwenty.DEFAULT): Map<Long, Long> {
        if (total <= 0) return emptyMap()
        val targets = MoneyMath.splitByWeights(total, Bucket.entries.map { shares.getValue(it) })
        val step = step(total)
        val out = LinkedHashMap<Long, Long>()
        for (b in Bucket.entries) {
            val group = parts.filter { it.bucket == b }
            if (group.isEmpty()) continue
            val weights = group.map { maxOf(0L, it.weight) }.let { l -> if (l.all { it == 0L }) l.map { 1L } else l }
            val amounts = MoneyMath.splitByWeights(targets[b.ordinal], weights).map { it / step * step }.toMutableList()
            // What rounding left over goes to the largest part, where it is noticed least.
            val largest = weights.indexOf(weights.max())
            amounts[largest] = MoneyMath.add(amounts[largest], targets[b.ordinal] - amounts.sum())
            group.forEachIndexed { i, p -> out[p.id] = amounts[i] }
        }
        return out
    }

    /** A figure a person would write: 1,000 dinars out of 1,500,000, one dollar out of 2,000. */
    private fun step(total: Long): Long {
        var unit = 1L
        while (unit <= total / 10_000) unit *= 10
        return unit
    }

    /** What is given out in all. A part whose [parentOf] has an amount of its own lies inside that amount. */
    fun assigned(amounts: Map<Long, Long>, parentOf: (Long) -> Long?): Long =
        MoneyMath.sum(amounts.filterKeys { id -> parentOf(id)?.let { (amounts[it] ?: 0L) > 0 } != true }.values)
}
