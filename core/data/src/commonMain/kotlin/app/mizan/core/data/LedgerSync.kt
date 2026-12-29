package app.mizan.core.data

typealias SyncRow = Map<String, Any?>
/** Rows by table. Values are Long, String, ByteArray or null. */
typealias SyncLedger = Map<String, List<SyncRow>>

/** How the tables hang together. [keys] are the primary keys, [links] columns that hold the number of a row elsewhere, [parents] rows that are part of another one. */
class SyncShape(
    val order: List<String>, val keys: Map<String, List<String>>, val links: Map<String, Map<String, String>>, val parents: Map<String, Pair<String, String>>,
    /** Points columns that are not plain numbers at their new rows. Null when the row it belongs to is gone. */
    val special: (table: String, row: SyncRow, at: (table: String, old: Long) -> Long) -> SyncRow = { _, r, _ -> r },
    /** Taken from this phone as they are, because every phone works them out by itself. */
    val own: Set<String> = emptySet(),
    /** Belong to one phone at a time. They come over only when there are none here. */
    val whole: Set<String> = emptySet(),
)

/**
 * Brings two phones of one person together. Both started from [merge]'s base; what each has changed since then is kept. When both
 * changed the same row, the later change wins with everything that belongs to it. A row that one deleted and the other changed stays.
 * New rows of both may carry the same number: then the one from here gets a new one, and everything that points to it follows.
 */
class LedgerSync(private val shape: SyncShape) {
    private enum class Side { MINE, THEIRS }

    fun merge(base: SyncLedger, mine: SyncLedger, theirs: SyncLedger): SyncLedger {
        val tables = shape.order + ((mine.keys + theirs.keys) - shape.order.toSet())
        val moved = HashMap<String, HashMap<Long, Long>>()
        val dropped = HashMap<String, HashSet<Long>>()
        for (t in tables) if (t !in shape.own && t !in shape.whole && numbered(t)) renumber(t, base[t].orEmpty(), mine[t].orEmpty(), theirs[t].orEmpty(), moved, dropped)
        fun at(table: String, old: Long) = moved[table]?.get(old) ?: old

        val winners = HashMap<String, HashMap<String, Side>>()
        val out = LinkedHashMap<String, List<SyncRow>>()
        for (t in tables) {
            if (t in shape.own) { out[t] = mine[t].orEmpty().ifEmpty { theirs[t].orEmpty() }; continue }
            if (t in shape.whole) { out[t] = if (shape.whole.any { mine[it].orEmpty().isNotEmpty() }) mine[t].orEmpty() else theirs[t].orEmpty(); continue }
            val parent = shape.parents[t]
            val m = mine[t].orEmpty().filter { r -> (parent == null || (r[parent.first] as? Long) !in dropped[parent.second].orEmpty()) && (!numbered(t) || r["id"] !in dropped[t].orEmpty()) }.map { r ->
                var x = r
                if (numbered(t)) x = x + ("id" to at(t, x["id"] as Long))
                shape.links[t]?.forEach { (column, target) -> (x[column] as? Long)?.let { x = x + (column to at(target, it)) } }
                shape.special(t, x, ::at)
            }
            out[t] = rows(t, base[t].orEmpty(), m, theirs[t].orEmpty(), winners)
        }
        return prune(out)
    }

    private fun numbered(t: String) = shape.keys[t] == listOf("id") && t !in TEXT_IDS
    private fun key(t: String, r: SyncRow) = shape.keys[t].orEmpty().joinToString("|") { "${r[it]}" }

    /** The same thing made on both phones, such as a bill that each wrote down by itself on its day. */
    private fun twin(t: String, r: SyncRow): String? = when (t) {
        "tags" -> "${r["name"]}".trim().lowercase()
        "accounts" -> if (r["deletedAt"] != null) null else "${r["name"]}|${r["type"]}|${r["currency"]}".lowercase()
        "categories" -> if (r["deletedAt"] != null) null else "${r["name"]}|${r["kind"]}|${r["parentId"]}".lowercase()
        "suggestions" -> "${r["dedupeKey"]}"
        "shopping_lists", "shopping_items" -> r["sharedId"]?.let { "$it" }
        // The same line of a statement, imported on both phones, or a bill that each wrote down by itself.
        "transactions" -> r["fingerprint"]?.let { "f|$it" } ?: r["recurringId"]?.let { "$it|${r["date"]}|${r["accountId"]}|${r["type"]}" }
        else -> null
    }

    private fun renumber(t: String, base: List<SyncRow>, mine: List<SyncRow>, theirs: List<SyncRow>, moved: HashMap<String, HashMap<Long, Long>>, dropped: HashMap<String, HashSet<Long>>) {
        fun id(r: SyncRow) = r["id"] as Long
        val old = base.mapTo(HashSet(), ::id); val there = theirs.associateBy(::id)
        val twins = theirs.filter { id(it) !in old }.mapNotNull { r -> twin(t, r)?.let { it to id(r) } }.toMap()
        var next = maxOf(base.maxOfOrNull(::id) ?: 0, mine.maxOfOrNull(::id) ?: 0, theirs.maxOfOrNull(::id) ?: 0)
        for (r in mine) if (id(r) !in old) {
            val linked = shape.links[t]?.entries?.fold(r) { x, (column, target) -> (x[column] as? Long)?.let { v -> x + (column to (moved[target]?.get(v) ?: v)) } ?: x } ?: r
            val same = twin(t, linked)?.let { twins[it] }
            when {
                same != null -> { if (same != id(r)) moved.getOrPut(t) { HashMap() }[id(r)] = same; dropped.getOrPut(t) { HashSet() } += id(r) }
                id(r) in there && !alike(there.getValue(id(r)), linked) -> moved.getOrPut(t) { HashMap() }[id(r)] = ++next
            }
        }
    }

    private fun rows(t: String, base: List<SyncRow>, mine: List<SyncRow>, theirs: List<SyncRow>, winners: HashMap<String, HashMap<String, Side>>): List<SyncRow> {
        val b = base.associateBy { key(t, it) }; val m = mine.associateBy { key(t, it) }; val o = theirs.associateBy { key(t, it) }
        val parent = shape.parents[t]
        val out = ArrayList<SyncRow>()
        for (k in LinkedHashSet<String>(o.keys).apply { addAll(m.keys) }) {
            val x = b[k]; val here = m[k]; val there = o[k]?.let { filled(it, here ?: x) }
            // Parts of a row that both have changed come from the one who won.
            val side = parent?.let { p -> winners[p.second]?.get("${(here ?: there)!![p.first]}") }
            val keep = if (side != null) (if (side == Side.MINE) here else there) else when {
                here == null -> if (x == null || !alike(there!!, x)) there else null
                there == null -> if (x == null || !alike(here, x)) here else null
                alike(here, there) -> there
                x != null && alike(there, x) -> here
                x != null && alike(here, x) -> there
                else -> {
                    val won = if (stamp(here) >= stamp(there)) Side.MINE else Side.THEIRS
                    winners.getOrPut(t) { HashMap() }[k] = won
                    if (won == Side.MINE) here else there
                }
            }
            if (keep != null) out += keep
        }
        return out
    }

    /** A copy of an older version does not know every column. */
    private fun filled(r: SyncRow, other: SyncRow?): SyncRow = if (other == null || r.keys.containsAll(other.keys)) r else other + r

    /** No row may point to one that is gone. */
    private fun prune(all: Map<String, List<SyncRow>>): SyncLedger {
        val out = LinkedHashMap(all)
        repeat(3) {
            val ids = out.filterKeys(::numbered).mapValues { (_, l) -> l.mapTo(HashSet()) { it["id"] as Long } }
            for ((t, l) in all) if (t !in shape.own && t !in shape.whole) out[t] = out.getValue(t).mapNotNull { r ->
                var x: SyncRow? = r
                shape.links[t]?.forEach { (column, target) ->
                    val v = r[column] as? Long ?: return@forEach
                    if (v == 0L || v in ids[target].orEmpty()) return@forEach
                    x = if (shape.parents[t]?.first == column || column in FIRM) null else x?.plus(column to null)
                }
                x
            }
        }
        return out
    }

    private fun stamp(r: SyncRow): Long = (r["updatedAt"] as? Long) ?: (r["createdAt"] as? Long) ?: 0L

    companion object {
        /** Tables whose id is a text of its own and never collides. */
        private val TEXT_IDS = setOf("shared_spaces", "shared_values", "custom_themes")
        private val FIRM = setOf("accountId")

        fun alike(a: SyncRow, b: SyncRow): Boolean = (a.keys + b.keys).all { k -> same(a[k], b[k]) }
        private fun same(a: Any?, b: Any?) = if (a is ByteArray && b is ByteArray) a.contentEquals(b) else a == b

        /** Settings, one by one: what only one phone changed is taken from there, and this phone decides the rest. */
        fun <V> settings(base: Map<String, V>, mine: Map<String, V>, theirs: Map<String, V>): Map<String, V> = buildMap {
            for (k in mine.keys + theirs.keys) { val v = if (mine[k] == base[k]) (if (k in theirs) theirs[k] else null) else mine[k]; if (v != null) put(k, v) }
        }

        /** The newest copy that both phones have seen, or null when they never met. [mine] is what this phone still holds, the newest first. */
        fun ancestor(mine: List<String>, theirs: Collection<String>): String? = mine.firstOrNull { it in theirs }
    }
}
