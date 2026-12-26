package app.mizan.core.math

/**
 * Exact integer money arithmetic. Every amount in the app is a [Long] count of minor units
 * (cents, fils, or whole dinars for 0-decimal currencies). Floating point is never used.
 */
object MoneyMath {
    const val BPS = 10_000L

    fun add(a: Long, b: Long): Long {
        val r = a + b
        if (((a xor r) and (b xor r)) < 0) throw ArithmeticException("money overflow")
        return r
    }

    fun sub(a: Long, b: Long): Long {
        val r = a - b
        if (((a xor b) and (a xor r)) < 0) throw ArithmeticException("money overflow")
        return r
    }

    fun sum(values: Iterable<Long>): Long = values.fold(0L) { acc, v -> add(acc, v) }

    fun abs(a: Long): Long {
        if (a == Long.MIN_VALUE) throw ArithmeticException("money overflow")
        return if (a < 0) -a else a
    }

    /** a * b / c with a 128-bit intermediate and banker's rounding (half to even). */
    fun mulDiv(a: Long, b: Long, c: Long): Long {
        require(c != 0L) { "division by zero" }
        if (a == 0L || b == 0L) return 0L
        val negative = ((a < 0) xor (b < 0)) xor (c < 0)
        val ua = abs(a).toULong()
        val ub = abs(b).toULong()
        val uc = abs(c).toULong()

        val mask = 0xFFFFFFFFuL
        val aLo = ua and mask
        val aHi = ua shr 32
        val bLo = ub and mask
        val bHi = ub shr 32
        val ll = aLo * bLo
        val lh = aLo * bHi
        val hl = aHi * bLo
        val hh = aHi * bHi
        val mid = (ll shr 32) + (lh and mask) + (hl and mask)
        val lo = (ll and mask) or (mid shl 32)
        val hi = hh + (lh shr 32) + (hl shr 32) + (mid shr 32)

        var quotient: ULong
        var remainder: ULong
        if (hi == 0uL) {
            quotient = lo / uc
            remainder = lo % uc
        } else {
            if (hi >= uc) throw ArithmeticException("money overflow")
            quotient = 0uL
            remainder = hi
            for (i in 63 downTo 0) {
                // remainder < uc <= 2^63, so the shift cannot lose a bit.
                remainder = (remainder shl 1) or ((lo shr i) and 1uL)
                quotient = quotient shl 1
                if (remainder >= uc) {
                    remainder -= uc
                    quotient = quotient or 1uL
                }
            }
        }
        val twice = remainder shl 1
        if (twice > uc || (twice == uc && (quotient and 1uL) == 1uL)) quotient += 1uL
        if (quotient > Long.MAX_VALUE.toULong()) throw ArithmeticException("money overflow")
        val result = quotient.toLong()
        return if (negative) -result else result
    }

    /** [bps] is in basis points: 5000 = 50 %. */
    fun percentOf(amount: Long, bps: Long): Long = mulDiv(amount, bps, BPS)

    /** part / whole in basis points, or null when the whole is zero. */
    fun ratioBps(part: Long, whole: Long): Long? =
        if (whole == 0L) null else mulDiv(part, BPS, whole)

    /** Change versus the previous period in basis points, or null when there is no baseline. */
    fun deltaBps(current: Long, previous: Long): Long? =
        if (previous == 0L) null else mulDiv(sub(current, previous), BPS, abs(previous))

    /** Splits so that the parts always add up to [total]; leftover units go to the first parts. */
    fun splitEvenly(total: Long, parts: Int): List<Long> {
        require(parts > 0) { "parts must be positive" }
        val base = total / parts
        val leftover = (total % parts).toInt()
        val step = if (leftover < 0) -1 else 1
        val count = if (leftover < 0) -leftover else leftover
        return List(parts) { i -> if (i < count) base + step else base }
    }

    /** Largest-remainder allocation by weight. The result always sums to [total]. */
    fun splitByWeights(total: Long, weights: List<Long>): List<Long> {
        require(weights.isNotEmpty() && weights.all { it >= 0 }) { "weights must be >= 0" }
        val whole = sum(weights)
        require(whole > 0) { "at least one weight must be positive" }
        val sign = if (total < 0) -1L else 1L
        val magnitude = abs(total)
        val floors = weights.map { w ->
            val rounded = mulDiv(magnitude, w, whole)
            // mulDiv rounds to nearest; step back when it rounded up.
            if (mulDivRoundedUp(magnitude, w, whole, rounded)) rounded - 1 else rounded
        }
        var left = magnitude - sum(floors)
        val order = weights.indices.sortedWith(
            compareByDescending<Int> { fractionalRank(magnitude, weights[it], whole, floors[it]) }.thenBy { it },
        )
        val out = floors.toMutableList()
        var i = 0
        while (left > 0) {
            val index = order[i % order.size]
            if (weights[index] > 0) {
                out[index] += 1
                left--
            }
            i++
        }
        return out.map { it * sign }
    }

    // The low 64 bits are enough here: the true difference is always smaller than 2^63.
    private fun mulDivRoundedUp(a: Long, b: Long, c: Long, q: Long): Boolean = a * b - q * c < 0

    private fun fractionalRank(a: Long, b: Long, c: Long, floor: Long): Long = a * b - floor * c
}

/** Factor of ten helpers for currencies with different numbers of decimals. */
internal fun pow10(n: Int): Long {
    require(n in 0..18)
    var r = 1L
    repeat(n) { r *= 10 }
    return r
}
