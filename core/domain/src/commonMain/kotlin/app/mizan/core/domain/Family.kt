package app.mizan.core.domain

import app.mizan.core.math.AlertLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.ContributionMath
import app.mizan.core.math.ContributionShare
import app.mizan.core.math.FamilyAction
import app.mizan.core.math.FamilyAlerts
import app.mizan.core.math.FamilyRole
import app.mizan.core.math.FamilyRules
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period

/*
 * The family space is a signed list of small events. Every phone replays the same list with the same rules and
 * arrives at the same state, whatever order the events arrived in. Nothing from the personal ledger is in here
 * unless its owner put it there with [FamilyPrivacy.share] or typed it into the family space.
 */

/** Who can decrypt an event: everyone, the adults, or the adults and one child. */
object Audience {
    const val ALL = "all"
    const val ADULTS = "adults"
    fun child(id: String) = "child:$id"
    fun childOf(audience: String): String? = audience.removePrefix("child:").takeIf { it != audience }
    fun includes(audience: String, memberId: String, role: FamilyRole): Boolean = role != FamilyRole.CHILD || audience == ALL || audience == child(memberId)
}

enum class FamilyOp(vararg fields: String) {
    /** Colour and icon travel in an event of their own: a phone with a version before 2.7 refuses those fields, and still gets the name. */
    FAMILY("name", "currency", "color", "icon"),
    MEMBER("name", "role", "sign", "box", "allowance", "from"),
    PROFILE("name"),
    REMOVE("last"),
    /** The owner's signed permission for one unknown person to join. [HELLO] answers it and proves to have held the code. */
    INVITE("role", "key", "expires", "adults"),
    HELLO("name", "sign", "box", "proof"),
    LEAVE,
    TARGETS("split"),
    ENTRY("kind", "amount", "date", "category", "subcategory", "title", "paidBy", "own", "child"),
    ENTRY_DELETE,
    CONTRIBUTION("amount", "date", "goal", "note", "paidBy"),
    CONTRIBUTION_DELETE,
    BUDGET("name", "category", "limit", "warn", "children"),
    BUDGET_DELETE,
    GOAL("name", "target", "due", "children"),
    GOAL_DELETE,
    LIST("name"),
    LIST_DELETE,
    ITEM("list", "name", "quantity", "unit", "price", "note", "urgent", "checked"),
    TICK("checked"),
    ITEM_DELETE,
    ;

    /** Anything outside this list is refused, so a mistake elsewhere cannot leak a private field. */
    val fields: Set<String> = fields.toSet()
}

data class FamilyEvent(
    val id: String,
    val author: String,
    /** Counts the author's own events: 1, 2, 3 … */
    val seq: Long,
    /** Logical time. Always higher than everything the author had seen. */
    val clock: Long,
    val at: Long,
    val op: FamilyOp,
    val target: String,
    val audience: String,
    val fields: Map<String, String> = emptyMap(),
)

/** [signKey] proves who wrote an event, [boxKey] is used to hand over the family's secret keys. */
data class FamilyMember(val id: String, val name: String, val role: FamilyRole, val signKey: String, val boxKey: String, val allowance: Long? = null, val active: Boolean = true)
enum class FamilyKind { EXPENSE, INCOME }

data class FamilyEntry(
    val id: String, val author: String, val kind: FamilyKind, val amount: Long, val date: CalendarDate, val category: String, val subcategory: String = "", val title: String = "",
    val paidBy: String, val ownMoney: Boolean = false, val childId: String? = null, val at: Long = 0,
)
data class FamilyContribution(val id: String, val author: String, val memberId: String, val amount: Long, val date: CalendarDate, val goalId: String? = null, val note: String = "", val at: Long = 0)
/** Monthly. An empty [category] covers all family spending. */
data class FamilyBudget(val id: String, val name: String, val category: String, val limit: Long, val warnBps: Long, val childVisible: Boolean = false)
data class FamilyGoal(val id: String, val name: String, val target: Long, val due: CalendarDate? = null, val childVisible: Boolean = false)
data class FamilyShoppingList(val id: String, val name: String)
data class FamilyShoppingItem(val id: String, val listId: String, val item: ShoppingItem)

data class FamilyState(
    val name: String = "",
    val currency: String = "IQD",
    val founder: String = "",
    /** An accent and a sign, so several families are told apart at a glance. 0 and "" are the usual ones. */
    val color: Int = 0,
    val icon: String = "",
    val members: Map<String, FamilyMember> = emptyMap(),
    /** Agreed parts of the shared costs, in basis points. Empty when nothing was agreed. */
    val split: Map<String, Long> = emptyMap(),
    val entries: List<FamilyEntry> = emptyList(),
    val contributions: List<FamilyContribution> = emptyList(),
    val budgets: List<FamilyBudget> = emptyList(),
    val goals: List<FamilyGoal> = emptyList(),
    val lists: List<FamilyShoppingList> = emptyList(),
    val items: List<FamilyShoppingItem> = emptyList(),
    /** Events that broke a rule. They change nothing. */
    val refused: Int = 0,
) {
    val active: List<FamilyMember> get() = members.values.filter { it.active }.sortedWith(compareBy<FamilyMember> { it.role }.thenBy { it.name })
}

object FamilyReducer {
    const val MAX_AMOUNT = 1_000_000_000_000_000L

    fun reduce(events: Collection<FamilyEvent>, founder: String): FamilyState {
        val unique = events.sortedBy { it.id }.distinctBy { it.id }.distinctBy { it.author to it.seq }
        val owner = unique.filter { it.author == founder }.sortedBy { it.seq }
        // Roles follow the author's own counter, not the clock: a member who lost a role cannot backdate an event.
        val roles = HashMap<String, MutableList<Pair<Long, FamilyRole?>>>()
        val members = LinkedHashMap<String, FamilyMember>()
        // Whoever holds an invitation introduces themselves, so nobody has to wait for the owner's phone. The proof was checked
        // when the packet arrived. An invitation counts once, for the first who used it.
        val invites = owner.filter { it.op == FamilyOp.INVITE }.associateBy { it.target }
        val used = HashSet<String>()
        for (e in unique.filter { it.op == FamilyOp.HELLO && it.seq == 1L && it.author != founder }.sortedWith(compareBy<FamilyEvent> { it.clock }.thenBy { it.author })) {
            val invite = invites[e.target] ?: continue
            val role = FamilyRole.entries.firstOrNull { it.name == invite.fields["role"] && it != FamilyRole.OWNER } ?: continue
            if (!used.add(e.target)) continue
            members[e.author] = FamilyMember(e.author, e.fields["name"].orEmpty().take(60), role, e.fields["sign"].orEmpty(), e.fields["box"].orEmpty())
            roles.getOrPut(e.author) { ArrayList() } += 0L to role
        }
        for (e in owner) when (e.op) {
            FamilyOp.MEMBER -> {
                val role = if (e.target == founder) FamilyRole.OWNER else FamilyRole.entries.firstOrNull { it.name == e.fields["role"] && it != FamilyRole.OWNER } ?: continue
                val old = members[e.target]
                val m = FamilyMember(e.target, e.fields["name"].orEmpty().take(60), role, old?.signKey ?: e.fields["sign"].orEmpty(), old?.boxKey ?: e.fields["box"].orEmpty(), e.fields["allowance"]?.toLongOrNull()?.takeIf { it in 0..MAX_AMOUNT })
                members[e.target] = m
                roles.getOrPut(e.target) { ArrayList() } += (e.fields["from"]?.toLongOrNull() ?: 0L) to role
            }
            FamilyOp.REMOVE -> if (e.target != founder) members[e.target]?.let {
                members[e.target] = it.copy(active = false)
                roles.getOrPut(e.target) { ArrayList() } += ((e.fields["last"]?.toLongOrNull() ?: 0L) + 1) to null
            }
            else -> Unit
        }
        for (e in unique) if (e.op == FamilyOp.LEAVE && e.author != founder) members[e.author]?.let {
            members[e.author] = it.copy(active = false)
            roles.getOrPut(e.author) { ArrayList() } += (e.seq + 1) to null
        }
        fun roleOf(e: FamilyEvent): FamilyRole? = if (e.author == founder) FamilyRole.OWNER else roles[e.author]?.lastOrNull { it.first <= e.seq }?.second

        val work = Work(FamilyState(founder = founder, members = members))
        for (e in unique.sortedWith(compareBy<FamilyEvent> { it.clock }.thenBy { it.author }.thenBy { it.id })) {
            val role = roleOf(e)
            val ok = role != null && (e.fields.keys - e.op.fields).isEmpty() && runCatching { work.apply(e, role) }.getOrDefault(false)
            if (!ok) work.refused++
        }
        return work.result()
    }

    /** True when the reducer would accept [op]. Screens ask this before showing a button. */
    fun action(op: FamilyOp, exists: Boolean, kind: FamilyKind = FamilyKind.EXPENSE): FamilyAction? = when (op) {
        FamilyOp.FAMILY -> FamilyAction.RENAME_FAMILY
        FamilyOp.MEMBER -> if (exists) FamilyAction.CHANGE_ROLE else FamilyAction.INVITE
        FamilyOp.PROFILE, FamilyOp.HELLO, FamilyOp.LEAVE -> null
        FamilyOp.INVITE -> FamilyAction.INVITE
        FamilyOp.REMOVE -> FamilyAction.REMOVE_MEMBER
        FamilyOp.TARGETS -> FamilyAction.SET_TARGETS
        FamilyOp.ENTRY -> if (exists) FamilyAction.EDIT_ENTRY else if (kind == FamilyKind.INCOME) FamilyAction.ADD_INCOME else FamilyAction.ADD_EXPENSE
        FamilyOp.ENTRY_DELETE -> FamilyAction.DELETE_ENTRY
        FamilyOp.CONTRIBUTION -> FamilyAction.CONTRIBUTE
        FamilyOp.CONTRIBUTION_DELETE -> FamilyAction.DELETE_CONTRIBUTION
        FamilyOp.BUDGET -> FamilyAction.EDIT_BUDGET
        FamilyOp.BUDGET_DELETE -> FamilyAction.DELETE_BUDGET
        FamilyOp.GOAL -> FamilyAction.EDIT_GOAL
        FamilyOp.GOAL_DELETE -> FamilyAction.DELETE_GOAL
        FamilyOp.LIST, FamilyOp.LIST_DELETE, FamilyOp.ITEM, FamilyOp.ITEM_DELETE -> FamilyAction.MANAGE_LISTS
        FamilyOp.TICK -> FamilyAction.TICK_LIST_ITEMS
    }

    private class Work(private var s: FamilyState) {
        private val entries = LinkedHashMap<String, FamilyEntry>()
        private val contributions = LinkedHashMap<String, FamilyContribution>()
        private val budgets = LinkedHashMap<String, FamilyBudget>()
        private val goals = LinkedHashMap<String, FamilyGoal>()
        private val lists = LinkedHashMap<String, FamilyShoppingList>()
        private val items = LinkedHashMap<String, FamilyShoppingItem>()
        private val deleted = HashSet<String>()
        var refused = 0

        fun result() = s.copy(
            entries = entries.values.sortedWith(compareByDescending<FamilyEntry> { it.date }.thenByDescending { it.at }.thenBy { it.id }), contributions = contributions.values.sortedWith(compareByDescending<FamilyContribution> { it.date }.thenByDescending { it.at }.thenBy { it.id }),
            budgets = budgets.values.toList(), goals = goals.values.toList(), lists = lists.values.toList(), items = items.values.toList(), refused = refused,
        )

        fun apply(e: FamilyEvent, role: FamilyRole): Boolean {
            val f = e.fields
            fun allowed(exists: Boolean, own: Boolean, kind: FamilyKind = FamilyKind.EXPENSE) = action(e.op, exists, kind)?.let { FamilyRules.can(role, it, own) } ?: true
            fun amount(key: String) = f.getValue(key).toLong().also { require(it in 1..MAX_AMOUNT) }
            fun <T> remove(from: MutableMap<String, T>, author: (T) -> String?): Boolean {
                val old = from[e.target]
                if (!allowed(true, old != null && author(old) == e.author)) return false
                from.remove(e.target)
                // A late edit from another phone must not bring a deleted record back.
                deleted += e.target
                return true
            }
            if (e.target in deleted) return true
            when (e.op) {
                FamilyOp.MEMBER, FamilyOp.REMOVE, FamilyOp.INVITE -> return e.author == s.founder
                FamilyOp.HELLO -> return e.seq == 1L && e.author != s.founder
                FamilyOp.LEAVE -> return e.author != s.founder
                FamilyOp.FAMILY -> { if (!allowed(true, false)) return false; s = s.copy(name = f["name"]?.take(60) ?: s.name, currency = f["currency"] ?: s.currency, color = f["color"]?.toIntOrNull() ?: s.color, icon = f["icon"]?.filter { it in 'a'..'z' || it == '_' }?.take(24) ?: s.icon) }
                FamilyOp.PROFILE -> { val m = s.members[e.author] ?: return false; s = s.copy(members = s.members + (e.author to m.copy(name = f.getValue("name").take(60)))) }
                FamilyOp.TARGETS -> {
                    if (!allowed(true, false)) return false
                    s = s.copy(split = f["split"].orEmpty().split(',').filter { ':' in it }.associate { it.substringBefore(':') to it.substringAfter(':').toLong().also { v -> require(v in 0..MoneyMath.BPS) } })
                }
                FamilyOp.ENTRY -> {
                    val old = entries[e.target]
                    val kind = FamilyKind.valueOf(f.getValue("kind"))
                    if (!allowed(old != null, old?.author == e.author, kind)) return false
                    val child = role == FamilyRole.CHILD
                    // A child writes only about itself and never as income.
                    if (child && (kind != FamilyKind.EXPENSE || f["paidBy"] != e.author || (f["child"] ?: e.author) != e.author)) return false
                    entries[e.target] = FamilyEntry(
                        e.target, old?.author ?: e.author, kind, amount("amount"), CalendarDate.parse(f.getValue("date")), f["category"].orEmpty().take(60), f["subcategory"].orEmpty().take(60), f["title"].orEmpty().take(120),
                        f["paidBy"]?.takeIf { it in s.members } ?: e.author, f["own"] == "1", if (child) e.author else f["child"]?.takeIf { s.members[it]?.role == FamilyRole.CHILD }, e.at,
                    )
                }
                FamilyOp.ENTRY_DELETE -> return remove(entries) { it.author }
                FamilyOp.CONTRIBUTION -> {
                    val old = contributions[e.target]
                    if (!allowed(old != null, true) || (old != null && old.author != e.author && role != FamilyRole.OWNER)) return false
                    contributions[e.target] = FamilyContribution(e.target, old?.author ?: e.author, f["paidBy"]?.takeIf { it in s.members } ?: e.author, amount("amount"), CalendarDate.parse(f.getValue("date")), f["goal"]?.ifEmpty { null }, f["note"].orEmpty().take(200), e.at)
                }
                FamilyOp.CONTRIBUTION_DELETE -> return remove(contributions) { it.author }
                FamilyOp.BUDGET -> {
                    if (!allowed(e.target in budgets, false)) return false
                    budgets[e.target] = FamilyBudget(e.target, f["name"].orEmpty().take(60), f["category"].orEmpty().take(60), amount("limit"), f["warn"]?.toLong()?.coerceIn(1, MoneyMath.BPS) ?: 8_000, f["children"] == "1")
                }
                FamilyOp.BUDGET_DELETE -> return remove(budgets) { null }
                FamilyOp.GOAL -> {
                    if (!allowed(e.target in goals, false)) return false
                    goals[e.target] = FamilyGoal(e.target, f["name"].orEmpty().take(60), amount("target"), f["due"]?.ifEmpty { null }?.let(CalendarDate::parse), f["children"] == "1")
                }
                FamilyOp.GOAL_DELETE -> return remove(goals) { null }
                FamilyOp.LIST -> { if (!allowed(false, false)) return false; lists[e.target] = FamilyShoppingList(e.target, f["name"].orEmpty().take(60)) }
                FamilyOp.LIST_DELETE -> return remove(lists) { null }.also { done -> if (done) items.values.removeAll { it.listId == e.target } }
                FamilyOp.ITEM -> {
                    if (!allowed(false, false)) return false
                    val list = f.getValue("list")
                    // A child cannot raise its own reward.
                    if (list == Kids.LIST && role == FamilyRole.CHILD) return false
                    if (list in deleted) return true
                    items[e.target] = FamilyShoppingItem(
                        e.target, list,
                        ShoppingItem(
                            listId = 0, name = f.getValue("name").take(80), quantity = f["quantity"]?.toLong()?.also { require(it in 1..1_000_000_000) } ?: 1_000, unit = ShoppingUnit.entries.firstOrNull { it.name == f["unit"] } ?: ShoppingUnit.PIECE,
                            price = f["price"]?.toLongOrNull()?.takeIf { it in 0..MAX_AMOUNT }, note = f["note"].orEmpty().take(200), urgent = f["urgent"] == "1", checked = f["checked"] == "1", sharedId = e.target,
                        ),
                    )
                }
                FamilyOp.TICK -> { if (!allowed(true, false)) return false; items[e.target]?.let { items[e.target] = it.copy(item = it.item.copy(checked = f["checked"] == "1")) } }
                FamilyOp.ITEM_DELETE -> return if (items[e.target]?.listId == Kids.LIST && role == FamilyRole.CHILD) false else remove(items) { null }
            }
            return true
        }
    }
}

object FamilyPrivacy {
    /**
     * The only door between the personal ledger and the family. It carries the amount, the day and the category names,
     * and the payee only on request. Accounts, balances, notes, tags, receipts and exchange rates never pass.
     */
    fun share(amount: Long, kind: FamilyKind, date: CalendarDate, category: String, subcategory: String, payee: String?, me: String, ownMoney: Boolean): Map<String, String> = buildMap {
        put("kind", kind.name); put("amount", amount.toString()); put("date", date.toString()); put("category", category); put("subcategory", subcategory)
        put("paidBy", me); put("own", if (ownMoney) "1" else "0")
        if (!payee.isNullOrBlank()) put("title", payee.trim())
    }

    /** Decides who gets the key to an event. When in doubt only the adults do. */
    fun audience(op: FamilyOp, target: String, fields: Map<String, String>, author: String, state: FamilyState): String = when (op) {
        FamilyOp.FAMILY, FamilyOp.MEMBER, FamilyOp.PROFILE, FamilyOp.REMOVE, FamilyOp.INVITE, FamilyOp.HELLO, FamilyOp.LEAVE -> Audience.ALL
        FamilyOp.LIST, FamilyOp.LIST_DELETE, FamilyOp.ITEM, FamilyOp.TICK, FamilyOp.ITEM_DELETE -> Audience.ALL
        FamilyOp.TARGETS -> Audience.ADULTS
        FamilyOp.ENTRY, FamilyOp.ENTRY_DELETE -> {
            val child = author.takeIf { state.members[it]?.role == FamilyRole.CHILD } ?: fields["child"]?.ifEmpty { null } ?: state.entries.firstOrNull { it.id == target }?.childId
            if (child != null) Audience.child(child) else Audience.ADULTS
        }
        FamilyOp.CONTRIBUTION, FamilyOp.CONTRIBUTION_DELETE -> {
            val goal = fields["goal"] ?: state.contributions.firstOrNull { it.id == target }?.goalId
            // What was put aside for a child is the business of that child too.
            val child = (fields["paidBy"] ?: state.contributions.firstOrNull { it.id == target }?.memberId)?.takeIf { state.members[it]?.role == FamilyRole.CHILD }
            if (state.goals.any { it.id == goal && it.childVisible }) Audience.ALL else if (child != null) Audience.child(child) else Audience.ADULTS
        }
        // Hiding a record again has to reach the children too.
        FamilyOp.BUDGET, FamilyOp.BUDGET_DELETE -> if (fields["children"] == "1" || state.budgets.any { it.id == target && it.childVisible }) Audience.ALL else Audience.ADULTS
        FamilyOp.GOAL, FamilyOp.GOAL_DELETE -> if (fields["children"] == "1" || state.goals.any { it.id == target && it.childVisible }) Audience.ALL else Audience.ADULTS
    }

    /** What [memberId] may see. Adults see everything; a child sees its own spending and what was opened to children. */
    fun viewFor(state: FamilyState, memberId: String): FamilyState {
        val me = state.members[memberId]?.takeIf { it.active } ?: return FamilyState(name = state.name, currency = state.currency, founder = state.founder)
        if (me.role != FamilyRole.CHILD) return state
        val goals = state.goals.filter { it.childVisible }
        val goalIds = goals.map { it.id }.toSet()
        return state.copy(
            entries = state.entries.filter { it.childId == memberId && it.kind == FamilyKind.EXPENSE }, budgets = state.budgets.filter { it.childVisible }, goals = goals,
            contributions = state.contributions.filter { it.goalId in goalIds || it.memberId == memberId }, split = emptyMap(),
            members = state.members.mapValues { (id, m) -> if (id == memberId) m else m.copy(allowance = null) },
        )
    }
}

data class FamilyBudgetView(val budget: FamilyBudget, val spent: Long, val level: AlertLevel) {
    val remaining: Long get() = MoneyMath.sub(budget.limit, spent)
}
data class FamilyGoalView(val goal: FamilyGoal, val saved: Long, val byMember: Map<String, Long>)

/** Figures for one period, from the state a member may see. */
class FamilyReport(private val state: FamilyState, val period: Period) {
    private val entries = state.entries.filter { it.date in period }
    private val spending = entries.filter { it.kind == FamilyKind.EXPENSE }
    val income: Long = MoneyMath.sum(entries.filter { it.kind == FamilyKind.INCOME }.map { it.amount })
    val expenses: Long = MoneyMath.sum(spending.map { it.amount })
    val byCategory: List<Pair<String, Long>> = group(spending) { it.category }
    val byMember: List<Pair<String, Long>> = group(spending) { it.paidBy }
    fun bySubcategory(category: String): List<Pair<String, Long>> = group(spending.filter { it.category == category }) { it.subcategory }

    val budgets: List<FamilyBudgetView> = state.budgets.map { b ->
        val spent = MoneyMath.sum(spending.filter { b.category.isEmpty() || it.category.equals(b.category, true) || it.subcategory.equals(b.category, true) }.map { it.amount })
        FamilyBudgetView(b, spent, FamilyAlerts.level(b.limit, spent, b.warnBps))
    }

    /** Money given to the pool or to goals, plus family costs paid with one's own money. */
    val contributed: Map<String, Long> = contributedIn(period)
    val shares: List<ContributionShare> = ContributionMath.shares(contributed, state.split.ifEmpty { null })

    fun contributedIn(p: Period?): Map<String, Long> {
        val out = LinkedHashMap<String, Long>()
        // Children do not carry household costs, so they are not listed with zero.
        state.active.filter { it.role != FamilyRole.CHILD }.forEach { out[it.id] = 0 }
        for (c in state.contributions) if (p == null || c.date in p) out[c.memberId] = MoneyMath.add(out[c.memberId] ?: 0, c.amount)
        for (e in state.entries) if (e.ownMoney && e.kind == FamilyKind.EXPENSE && (p == null || e.date in p)) out[e.paidBy] = MoneyMath.add(out[e.paidBy] ?: 0, e.amount)
        return out
    }

    val goals: List<FamilyGoalView> = state.goals.map { g ->
        val l = state.contributions.filter { it.goalId == g.id }
        FamilyGoalView(g, MoneyMath.sum(l.map { it.amount }), l.groupBy { it.memberId }.mapValues { (_, x) -> MoneyMath.sum(x.map { it.amount }) })
    }

    /** What is left in the shared pot since the beginning. Costs paid with one's own money never touched it. */
    val pool: Long = MoneyMath.sub(
        MoneyMath.add(MoneyMath.sum(state.contributions.filter { it.goalId == null }.map { it.amount }), MoneyMath.sum(state.entries.filter { it.kind == FamilyKind.INCOME }.map { it.amount })),
        MoneyMath.sum(state.entries.filter { it.kind == FamilyKind.EXPENSE && !it.ownMoney }.map { it.amount }),
    )

    private fun group(l: List<FamilyEntry>, key: (FamilyEntry) -> String) = l.groupBy(key).map { (k, v) -> k to MoneyMath.sum(v.map { it.amount }) }.sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
}

/**
 * What a QR code or an invitation text says: which family, the token the server checks, and the key that unlocks the family's
 * keys. The key never reaches the server. Short on purpose, because a dense QR code is hard to scan.
 */
data class FamilyLink(val familyId: String, val token: String, val key: String, val expires: Long, /** To a shared bill or group, and not to a family. */ val share: Boolean = false) {
    val text: String get() = body(this).let { (if (share) SHARE else START) + it + "&c=" + check(it) }

    sealed interface Result {
        data class Found(val link: FamilyLink) : Result
        /** Nothing in the text looks like an invitation. */
        data object None : Result
        /** It is an invitation, but letters are missing or wrong. */
        data object Damaged : Result
        data object Expired : Result
        /** Made by an app that is newer or much older than this one. */
        data object OtherVersion : Result
    }

    companion object {
        const val START = "mizan://family/join?"
        const val SHARE = "mizan://share/join?"
        private const val VERSION = "1"
        private val ID = Regex("f[A-Za-z0-9_-]{22}")
        private val TOKEN = Regex("[A-Za-z0-9_-]{22}")
        private val KEY = Regex("[A-Za-z0-9_-]{43}")

        private fun body(l: FamilyLink) = "v=$VERSION&id=${l.familyId}&token=${l.token}&key=${l.key}&until=${l.expires / 1_000}"

        /** Finds a slip of a letter. It is no protection, that is the server's part. */
        private fun check(text: String): String { var h = 0x811c9dc5.toInt(); for (c in text) { h = h xor c.code; h *= 16_777_619 }; return h.toUInt().toString(16).padStart(8, '0') }

        /** The invitation in [text], which may be a whole chat message around it. */
        fun parse(text: String, now: Long): Result {
            val family = text.indexOf(START, ignoreCase = true)
            val at = if (family >= 0) family else text.indexOf(SHARE, ignoreCase = true)
            if (at < 0) return if ("MIZAN1." in text) Result.OtherVersion else Result.None
            val query = text.substring(at + (if (family >= 0) START else SHARE).length).takeWhile { !it.isWhitespace() && it !in "\"'<>)" }
            val parts = query.split('&').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()
            val version = parts["v"]
            if (version != null && version != VERSION && version.toIntOrNull() != null) return Result.OtherVersion
            val until = parts["until"]?.toLongOrNull()?.takeIf { it in 1..9_999_999_999 } ?: return Result.Damaged
            val l = FamilyLink(parts["id"].orEmpty(), parts["token"].orEmpty(), parts["key"].orEmpty(), until * 1_000, share = family < 0)
            if (!ID.matches(l.familyId) || !TOKEN.matches(l.token) || !KEY.matches(l.key) || parts["c"] != check(body(l))) return Result.Damaged
            return if (l.expires < now) Result.Expired else Result.Found(l)
        }
    }
}

/** Text form of an event before it is encrypted. One `key=value` per line. */
object FamilyCodec {
    private const val VERSION = "mizan-family-1"

    fun encode(e: FamilyEvent): String = buildString {
        append(VERSION)
        fun line(k: String, v: String) { append('\n').append(escape(k)).append('=').append(escape(v)) }
        line("id", e.id); line("author", e.author); line("seq", e.seq.toString()); line("clock", e.clock.toString()); line("at", e.at.toString())
        line("op", e.op.name); line("target", e.target); line("audience", e.audience)
        for ((k, v) in e.fields.entries.sortedBy { it.key }) line("f.$k", v)
    }

    /** Null for anything that is not a well-formed event of this version. */
    fun decode(text: String): FamilyEvent? = runCatching {
        val lines = text.split('\n')
        if (lines.first() != VERSION) return null
        val m = lines.drop(1).associate { l -> val i = l.indexOf('='); require(i > 0); unescape(l.substring(0, i)) to unescape(l.substring(i + 1)) }
        FamilyEvent(
            m.getValue("id"), m.getValue("author"), m.getValue("seq").toLong(), m.getValue("clock").toLong(), m.getValue("at").toLong(), FamilyOp.valueOf(m.getValue("op")), m.getValue("target"), m.getValue("audience"),
            m.filterKeys { it.startsWith("f.") }.mapKeys { it.key.drop(2) },
        )
    }.getOrNull()

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("=", "\\e")
    private fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            if (c != '\\' || i >= s.length) { append(c); continue }
            append(when (s[i++]) { 'n' -> '\n'; 'r' -> '\r'; 'e' -> '='; else -> '\\' })
        }
    }
}
