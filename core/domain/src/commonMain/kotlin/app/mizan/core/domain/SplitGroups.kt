package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath

/** A trip, a flat or a dinner that several people pay for. [members] are names; the first one is the owner of this phone. */
data class SplitGroup(val id: Long = 0, val name: String, val currency: String, val members: List<String>, val archived: Boolean = false, val createdAt: Long = 0)

/** [shares] holds one number for every member: a weight, or an exact amount when [exact]. A settlement moves money from [paidBy] to the only member with a share. */
data class SplitCost(
    val id: Long = 0, val groupId: Long, val title: String, val amount: Long, val paidBy: Int, val shares: List<Long>, val exact: Boolean = false,
    val date: CalendarDate, val settlement: Boolean = false, val transactionId: Long? = null,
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

    /** Few payments that settle everything: whoever owes most pays whoever gets most. Never more than one less than the number of people. */
    fun settle(balances: List<Long>): List<Settlement> {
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
