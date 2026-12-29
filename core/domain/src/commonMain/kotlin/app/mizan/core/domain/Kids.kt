package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period

/** Something a child can do to earn money. [done] is ticked by the child, and paid when an adult agrees. */
data class Chore(val id: String, val childId: String, val name: String, val reward: Long, val done: Boolean)
data class ChoreReward(val childId: String, val name: String, val amount: Long, val on: CalendarDate)
/** [weekly] pays the allowance out week by week, and [matchBps] is what the parents add when the child saves. */
data class KidRules(val weekly: Boolean = false, val matchBps: Long = 0)
data class Pocket(val credited: Long, val earned: Long, val spent: Long, val saved: Long) { val left: Long get() = credited + earned - spent - saved }

/**
 * Chores and the rules for a child travel in a list of their own, so that they need nothing new from the server. Only an adult
 * writes in it; a child can tick what is done.
 */
object Kids {
    const val LIST = "mizan-kids"
    private const val CHORE = "chore"
    private const val REWARD = "reward"
    private const val RULES = "rules"

    private fun of(s: FamilyState) = s.items.filter { it.listId == LIST }.map { it to it.item.note.split('|') }
    fun chores(s: FamilyState, child: String): List<Chore> = of(s).filter { (_, p) -> p[0] == CHORE && p.getOrNull(1) == child }.map { (i, _) -> Chore(i.id, child, i.item.name, i.item.price ?: 0, i.item.checked) }
    fun rewards(s: FamilyState, child: String): List<ChoreReward> = of(s).filter { (_, p) -> p[0] == REWARD && p.getOrNull(1) == child }.mapNotNull { (i, p) -> p.getOrNull(2)?.let(CalendarDate::parseOrNull)?.let { ChoreReward(child, i.item.name, i.item.price ?: 0, it) } }
    fun rules(s: FamilyState, child: String): KidRules = of(s).firstOrNull { (_, p) -> p[0] == RULES && p.getOrNull(1) == child }?.second?.let { p -> KidRules(p.getOrNull(2) == "1", p.getOrNull(3)?.toLongOrNull()?.coerceIn(0, MoneyMath.BPS) ?: 0) } ?: KidRules()

    /** What to write. The key is the id of the line. */
    fun chore(child: String, name: String, reward: Long, done: Boolean = false): Map<String, String> = fields(name, reward, "$CHORE|$child", done)
    fun reward(child: String, name: String, amount: Long, on: CalendarDate): Map<String, String> = fields(name, amount, "$REWARD|$child|$on", true)
    fun rules(child: String, r: KidRules): Pair<String, Map<String, String>> = "rules-$child" to fields("rules", 0, "$RULES|$child|${if (r.weekly) 1 else 0}|${r.matchBps}", false)
    private fun fields(name: String, price: Long, note: String, checked: Boolean) = mapOf("list" to LIST, "name" to name.trim().take(80), "quantity" to "1000", "unit" to ShoppingUnit.PIECE.name, "price" to "$price", "note" to note, "urgent" to "0", "checked" to if (checked) "1" else "0")

    /** What a child has this month: the allowance as far as it was paid out, what was earned, and what is gone. */
    fun pocket(s: FamilyState, child: String, month: Period, today: CalendarDate): Pocket {
        val allowance = s.members[child]?.allowance ?: 0
        val credited = if (!rules(s, child).weekly) allowance else {
            val weeks = (month.days + 6) / 7
            val begun = if (today < month.start) 0 else minOf(weeks, (month.start.daysUntil(minOf(today, month.end)) / 7) + 1)
            MoneyMath.mulDiv(allowance, begun.toLong(), weeks.toLong())
        }
        return Pocket(
            credited, MoneyMath.sum(rewards(s, child).filter { it.on in month }.map { it.amount }),
            MoneyMath.sum(s.entries.filter { it.kind == FamilyKind.EXPENSE && it.date in month && (it.childId ?: it.paidBy) == child }.map { it.amount }),
            MoneyMath.sum(s.contributions.filter { it.memberId == child && it.date in month }.map { it.amount }),
        )
    }

    /** What the parents still have to add to what a child has saved this month. */
    fun match(s: FamilyState, child: String, month: Period): Long {
        val r = rules(s, child); if (r.matchBps == 0L) return 0
        val own = MoneyMath.sum(s.contributions.filter { it.memberId == child && it.date in month }.map { it.amount })
        val added = MoneyMath.sum(s.contributions.filter { it.note == matched(child) && it.date in month }.map { it.amount })
        return maxOf(0L, MoneyMath.percentOf(own, r.matchBps) - added)
    }
    fun matched(child: String) = "match:$child"
}
