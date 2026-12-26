package app.mizan.core.math

enum class FamilyRole { OWNER, ADULT, CHILD }

enum class FamilyAction {
    INVITE, REMOVE_MEMBER, CHANGE_ROLE, RENAME_FAMILY,
    ADD_EXPENSE, ADD_INCOME, EDIT_ENTRY, DELETE_ENTRY,
    CONTRIBUTE, DELETE_CONTRIBUTION, SET_TARGETS,
    EDIT_BUDGET, DELETE_BUDGET, EDIT_GOAL, DELETE_GOAL,
    VIEW_REPORTS, VIEW_INCOME, MANAGE_LISTS, TICK_LIST_ITEMS,
}

/** Who may do what. The same table is written down a second time in the database rules of the sync service. */
object FamilyRules {
    private val adult = setOf(
        FamilyAction.ADD_EXPENSE, FamilyAction.ADD_INCOME, FamilyAction.EDIT_ENTRY, FamilyAction.CONTRIBUTE, FamilyAction.VIEW_REPORTS, FamilyAction.VIEW_INCOME,
        FamilyAction.MANAGE_LISTS, FamilyAction.TICK_LIST_ITEMS,
    )
    private val adultOwn = setOf(FamilyAction.DELETE_ENTRY, FamilyAction.DELETE_CONTRIBUTION)
    private val child = setOf(FamilyAction.ADD_EXPENSE, FamilyAction.TICK_LIST_ITEMS)

    /** [own] is true for a record the person made. */
    fun can(role: FamilyRole, action: FamilyAction, own: Boolean = false): Boolean = when (role) {
        FamilyRole.OWNER -> true
        FamilyRole.ADULT -> action in adult || (own && action in adultOwn)
        FamilyRole.CHILD -> action in child || (own && action == FamilyAction.EDIT_ENTRY)
    }
}

/** [target] and [difference] are null without an agreed split. A positive difference means "paid more than agreed". */
data class ContributionShare(val memberId: String, val amount: Long, val shareBps: Long, val target: Long? = null) {
    val difference: Long? get() = target?.let { MoneyMath.sub(amount, it) }
}

object ContributionMath {
    /** Shares always add up to exactly 100 %, and targets to exactly the total. */
    fun shares(paid: Map<String, Long>, agreed: Map<String, Long>? = null): List<ContributionShare> {
        val ids = paid.keys.sorted()
        val total = MoneyMath.sum(paid.values)
        val bps = if (total > 0) MoneyMath.splitByWeights(MoneyMath.BPS, ids.map { paid.getValue(it) }) else ids.map { 0L }
        val weights = agreed?.let { a -> ids.map { a[it] ?: 0 } }?.takeIf { w -> w.any { it > 0 } }
        val targets = weights?.let { MoneyMath.splitByWeights(total, it) }
        return ids.mapIndexed { i, id -> ContributionShare(id, paid.getValue(id), bps[i], targets?.get(i)) }
    }

    fun equal(ids: Collection<String>): Map<String, Long> = ids.sorted().let { l -> if (l.isEmpty()) emptyMap() else l.zip(MoneyMath.splitEvenly(MoneyMath.BPS, l.size)).toMap() }

    /** Everyone pays the same part of what they earn. Without any income it falls back to equal shares. */
    fun byIncome(incomes: Map<String, Long>): Map<String, Long> {
        val ids = incomes.keys.sorted()
        if (incomes.values.all { it <= 0 }) return equal(ids)
        return ids.zip(MoneyMath.splitByWeights(MoneyMath.BPS, ids.map { maxOf(0, incomes.getValue(it)) })).toMap()
    }
}

enum class AlertLevel { NONE, WARNING, OVER }

object FamilyAlerts {
    fun level(limit: Long, spent: Long, warnBps: Long): AlertLevel = when {
        limit <= 0 -> AlertLevel.NONE
        spent >= limit -> AlertLevel.OVER
        (MoneyMath.ratioBps(spent, limit) ?: 0) >= warnBps -> AlertLevel.WARNING
        else -> AlertLevel.NONE
    }
}
