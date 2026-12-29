package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath

/** A trip, a flat or a dinner that several people pay for. [members] are names; the first one is the owner of this phone. */
/**
 * [ratios] are the usual shares of a flat or a crew, used for every new cost; empty means evenly. [cap] is the most the group wants to
 * spend, and [uids] tell its members apart on every phone.
 */
data class SplitGroup(
    val id: Long = 0, val name: String, val currency: String, val members: List<String>, val archived: Boolean = false, val createdAt: Long = 0,
    val ratios: List<Long> = emptyList(), val cap: Long = 0, val uids: List<String> = emptyList(), val spaceId: String? = null,
) { val usual: List<Long> get() = if (ratios.size == members.size && ratios.any { it > 0 }) ratios else members.map { 1L } }

/** [shares] holds one number for every member: a weight, or an exact amount when [exact]. A settlement moves money from [paidBy] to the only member with a share. */
data class SplitCost(
    val id: Long = 0, val groupId: Long, val title: String, val amount: Long, val paidBy: Int, val shares: List<Long>, val exact: Boolean = false,
    val date: CalendarDate, val settlement: Boolean = false, val transactionId: Long? = null,
    /** What was paid in another currency, at the rate of that day. [amount] is already in the currency of the group and stays. */
    val foreign: Long? = null, val foreignCurrency: String = "", val uid: String = "",
)

data class Settlement(val from: Int, val to: Int, val amount: Long)

object SplitMath {
    /** What each member owes for one cost. The parts always add up to the amount. */
    fun parts(c: SplitCost): List<Long> = if (c.exact) c.shares else MoneyMath.splitByWeights(c.amount, c.shares)

    fun valid(c: SplitCost, members: Int): Boolean = c.amount > 0 && c.paidBy in 0 until members && c.shares.size == members && c.shares.all { it >= 0 } && (if (c.exact) c.shares.sum() == c.amount else c.shares.sum() > 0)

    /** Above zero gets money back, below zero still has to pay. The sum is always zero. */
    fun balances(members: Int, costs: List<SplitCost>): List<Long> {
        val out = LongArray(members)
        for (c in costs) {
            if (!valid(c, members)) continue
            out[c.paidBy] = MoneyMath.add(out[c.paidBy], c.amount)
            parts(c).forEachIndexed { i, x -> out[i] = MoneyMath.sub(out[i], x) }
        }
        return out.toList()
    }

    /**
     * As few payments as possible. A set of people who are even among themselves needs one payment less than it has people, so the
     * most such sets give the fewest payments. That is worked out exactly for up to [EXACT] people with an open balance; in larger
     * groups whoever owes most pays whoever gets most.
     */
    fun settle(balances: List<Long>): List<Settlement> {
        val open = balances.indices.filter { balances[it] != 0L }
        if (open.size !in 3..EXACT || open.fold(0L) { a, i -> a + balances[i] } != 0L) return greedy(balances)
        val all = (1 shl open.size) - 1
        val sums = LongArray(all + 1)
        for (m in 1..all) { val low = m.countTrailingZeroBits(); sums[m] = sums[m and (m - 1)] + balances[open[low]] }
        // How many even sets a set can be cut into, and the person whose removal leads there.
        val sets = IntArray(all + 1); val from = IntArray(all + 1)
        for (m in 1..all) {
            var best = -1
            for (i in open.indices) if (m shr i and 1 == 1) { val n = sets[m xor (1 shl i)]; if (n > best) { best = n; from[m] = i } }
            sets[m] = best + if (sums[m] == 0L) 1 else 0
        }
        val out = ArrayList<Settlement>()
        var m = all; var group = ArrayList<Int>()
        while (m != 0) {
            if (sums[m] == 0L && group.isNotEmpty()) { out += greedy(balances.mapIndexed { i, x -> if (i in group) x else 0L }); group = ArrayList() }
            group += open[from[m]]; m = m xor (1 shl from[m])
        }
        return out + greedy(balances.mapIndexed { i, x -> if (i in group) x else 0L })
    }

    private const val EXACT = 14

    private fun greedy(balances: List<Long>): List<Settlement> {
        val left = balances.toMutableList()
        val out = ArrayList<Settlement>()
        while (true) {
            val to = left.indices.maxByOrNull { left[it] } ?: break
            val from = left.indices.minByOrNull { left[it] } ?: break
            if (left[to] <= 0 || left[from] >= 0) break
            // Two people who are exactly even with each other settle first; that saves a payment.
            val match = left.indices.firstOrNull { it != from && left[it] == -left[from] }
            val receiver = match ?: to
            val amount = minOf(left[receiver], -left[from])
            left[receiver] -= amount; left[from] += amount
            out += Settlement(from, receiver, amount)
        }
        return out
    }

    /** Null when this person paid for something, because then the others still owe them. Their part of every cost goes to the others. */
    fun without(costs: List<SplitCost>, person: Int): List<SplitCost>? {
        if (costs.any { it.paidBy == person || it.settlement && it.shares.getOrElse(person) { 0L } > 0 }) return null
        return costs.map { c ->
            val rest = c.shares.filterIndexed { i, _ -> i != person }
            val shares = when {
                rest.all { it == 0L } -> if (c.exact) MoneyMath.splitEvenly(c.amount, rest.size) else rest.map { 1L }
                c.exact -> MoneyMath.splitByWeights(c.amount, rest)
                // Percentages still have to add up to a hundred.
                c.shares.sum() == WHOLE -> MoneyMath.splitByWeights(WHOLE, rest)
                else -> rest
            }
            c.copy(paidBy = if (c.paidBy > person) c.paidBy - 1 else c.paidBy, shares = shares)
        }
    }

    /** Weights for percentages: 10 000 stands for the whole, so what is missing or too much can be shown. */
    const val WHOLE = 10_000L

    /** What a member put in for the group, what they used of it, and how often they paid. Settlements are neither. */
    data class Part(val paid: Long, val used: Long, val times: Int)

    fun shares(members: Int, costs: List<SplitCost>): List<Part> {
        val real = costs.filter { !it.settlement && valid(it, members) }
        val used = LongArray(members)
        real.forEach { c -> parts(c).forEachIndexed { i, x -> used[i] = MoneyMath.add(used[i], x) } }
        return List(members) { i -> real.filter { it.paidBy == i }.let { l -> Part(MoneyMath.sum(l.map { it.amount }), used[i], l.size) } }
    }

    fun spent(costs: List<SplitCost>): Long = MoneyMath.sum(costs.filter { !it.settlement }.map { it.amount })
}
