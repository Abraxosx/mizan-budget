package app.mizan.core.domain

import app.mizan.core.math.BillItem
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.SplitMode

/** One field of something shared, as one phone wrote it. No [value] means that it was deleted. */
data class SharedValue(val key: String, val value: String?, val clock: Long, val author: String) {
    /** The later one wins. Two phones that wrote at the same moment are told apart by their names, the same way everywhere. */
    fun beats(other: SharedValue?): Boolean = other == null || clock > other.clock || clock == other.clock && (author > other.author || author == other.author && (value ?: "") > (other.value ?: ""))
}

/**
 * A bill or the costs of a group on several phones at once. It is a set of small fields, and every field is settled on its own: two
 * people who tap their dishes at the same time never undo each other. Deleted fields stay as deleted, so nothing comes back.
 */
data class SharedSheet(val values: Map<String, SharedValue> = emptyMap()) {
    val clock: Long get() = values.values.maxOfOrNull { it.clock } ?: 0L
    val live: Map<String, String> get() = values.values.filter { it.value != null }.associate { it.key to it.value!! }

    fun merge(news: Iterable<SharedValue>): SharedSheet { val m = values.toMutableMap(); for (v in news) if (v.beats(m[v.key])) m[v.key] = v; return SharedSheet(m) }

    /** What [author] has to tell the others so that they see [wanted]. */
    fun changes(wanted: Map<String, String>, author: String): List<SharedValue> {
        val now = live; val at = clock + 1
        return wanted.filter { now[it.key] != it.value }.map { SharedValue(it.key, it.value, at, author) } + (now.keys - wanted.keys).map { SharedValue(it, null, at, author) }
    }

    companion object {
        /** A few named fields as one text. */
        fun pack(vararg fields: Pair<String, Any?>): String = fields.filter { it.second != null && it.second != "" && it.second != 0L && it.second != 0 }.joinToString("\n") { (k, v) -> k + "=" + v.toString().replace("\\", "\\\\").replace("\n", "\\n") }
        fun unpack(text: String): Map<String, String> = text.split('\n').filter { '=' in it }.associate { l ->
            val out = StringBuilder(); val v = l.substringAfter('='); var i = 0
            while (i < v.length) { if (v[i] == '\\' && i + 1 < v.length) { out.append(if (v[i + 1] == 'n') '\n' else v[i + 1]); i += 2 } else out.append(v[i++]) }
            l.substringBefore('=') to out.toString()
        }
    }
}

/** The owner of this phone first, then everybody in the order they have here already, and whoever is new at the end. */
private fun inOrder(me: String, here: List<String>): Comparator<Map.Entry<String, Map<String, String>>> { val at = here.withIndex().associate { (i, u) -> u to i }; return compareByDescending<Map.Entry<String, Map<String, String>>> { it.key == me }.thenBy { at[it.key] ?: Int.MAX_VALUE }.thenBy { it.key } }

/**
 * A shared bill as fields. People and lines carry a name of their own ([uid][OutingPerson.uid]), because their places differ: on every
 * phone its owner comes first. What belongs to one phone only, such as entries in its ledger, is never part of it.
 */
object SharedOuting {
    const val KIND = "outing"

    fun values(x: Outing): Map<String, String> = buildMap {
        put("o", SharedSheet.pack("name" to x.name, "date" to x.date, "currency" to x.currency, "payer" to x.people[x.payer].uid, "note" to x.note, "printed" to x.printed))
        for ((k, v) in listOf("tax" to x.tax, "service" to x.service, "tip" to x.tip, "fees" to x.fees, "discount" to x.discount, "round" to x.roundTo, "cap" to x.cap)) if (v != 0L) put("x/$k", "$v")
        x.people.forEachIndexed { i, p ->
            put("p/${p.uid}", SharedSheet.pack("name" to p.name, "tags" to p.tags.sorted().joinToString(",") { it.name }))
            if (p.put != 0L) put("y/${p.uid}", "${p.put}")
            p.fixed?.let { put("f/${p.uid}", "$it") }
            if (p.paid && i != x.payer) put("d/${p.uid}", "1")
        }
        x.items.forEachIndexed { i, b ->
            put("i/${b.uid}", SharedSheet.pack("name" to b.name, "quantity" to b.quantity, "price" to b.price, "place" to i + 1, "mode" to b.mode.name))
            for (e in b.who) x.people.getOrNull(e)?.let { put("c/${b.uid}/${it.uid}", if (b.mode == SplitMode.EQUAL) "1" else "${b.parts[e]}") }
        }
        x.payments.forEach { p -> put("t/${p.uid}", SharedSheet.pack("from" to x.people[p.from].uid, "to" to x.people[p.to].uid, "amount" to p.amount, "date" to p.date)) }
    }

    /** [local] keeps what only this phone knows. Null as long as the first fields have not arrived. */
    fun read(v: Map<String, String>, me: String, local: Outing?): Outing? {
        val o = SharedSheet.unpack(v["o"] ?: return null)
        fun of(kind: String) = v.filterKeys { it.startsWith("$kind/") }.mapKeys { it.key.substringAfter('/') }
        fun x(k: String) = v["x/$k"]?.toLongOrNull()?.takeIf { it > 0 } ?: 0L
        val people = of("p").mapValues { SharedSheet.unpack(it.value) }.entries.sortedWith(inOrder(me, local?.people?.map { it.uid }.orEmpty()))
        if (people.isEmpty()) return null
        val place = people.withIndex().associate { (i, p) -> p.key to i }
        val claims = of("c").entries.groupBy({ it.key.substringBefore('/') }) { it.key.substringAfter('/') to it.value }
        val items = of("i").mapValues { SharedSheet.unpack(it.value) }.entries.sortedWith(compareBy({ it.value["place"]?.toIntOrNull() ?: 0 }, { it.key })).map { (id, b) ->
            val mode = SplitMode.entries.firstOrNull { it.name == b["mode"] } ?: SplitMode.EQUAL
            val who = claims[id].orEmpty().mapNotNull { (p, n) -> place[p]?.let { i -> i to (n.toLongOrNull() ?: 0L) } }.filter { it.second > 0 }.toMap()
            BillItem(b["name"].orEmpty(), (b["quantity"]?.toIntOrNull() ?: 1).coerceIn(1, 999), maxOf(0L, b["price"]?.toLongOrNull() ?: 0L), if (mode == SplitMode.EQUAL) who.keys else emptySet(), mode, if (mode == SplitMode.EQUAL) emptyMap() else who, id)
        }
        val entries = local?.payments.orEmpty().associate { it.uid to it.entry }
        val mine = local?.people?.associateBy { it.uid }.orEmpty()
        return Outing(
            id = local?.id ?: 0, name = o["name"].orEmpty().ifBlank { "?" }, date = o["date"]?.let(CalendarDate::parse) ?: return null, currency = o["currency"] ?: return null,
            people = people.map { (id, p) -> OutingPerson(p["name"].orEmpty().ifBlank { "?" }, v["d/$id"] == "1", mine[id]?.paidEntry, p["tags"].orEmpty().split(',').mapNotNull { n -> PersonTag.entries.firstOrNull { it.name == n } }.toSet(), v["f/$id"]?.toLongOrNull()?.takeIf { it >= 0 }, v["y/$id"]?.toLongOrNull()?.takeIf { it > 0 } ?: 0L, id) },
            items = items, tax = x("tax"), service = x("service"), payer = place[o["payer"]] ?: 0, note = o["note"].orEmpty(), transactionId = local?.transactionId, createdAt = local?.createdAt ?: 0, tip = x("tip"), fees = x("fees"), discount = x("discount"),
            roundTo = x("round"), cap = x("cap"), printed = o["printed"]?.toLongOrNull(), spaceId = local?.spaceId,
            payments = of("t").entries.sortedBy { it.key }.mapNotNull { (id, t) -> val p = SharedSheet.unpack(t); OutingPayment(place[p["from"]] ?: return@mapNotNull null, place[p["to"]] ?: return@mapNotNull null, p["amount"]?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null, p["date"]?.let(CalendarDate::parse) ?: return@mapNotNull null, entries[id], id) },
        )
    }
}

/** The costs of a group as fields. Its members keep their places, because the shares of every cost are lists in that order. */
object SharedGroup {
    const val KIND = "group"

    fun values(g: SplitGroup, costs: List<SplitCost>): Map<String, String> = buildMap {
        put("g", SharedSheet.pack("name" to g.name, "currency" to g.currency, "cap" to g.cap))
        g.members.forEachIndexed { i, n -> put("p/${g.uids[i]}", SharedSheet.pack("name" to n, "ratio" to g.usual[i])) }
        costs.forEach { c ->
            put("e/${c.uid}", SharedSheet.pack(
                "title" to c.title, "amount" to c.amount, "by" to g.uids[c.paidBy], "shares" to c.shares.mapIndexedNotNull { i, x -> if (x > 0) g.uids[i] + ":" + x else null }.joinToString(","), "exact" to if (c.exact) 1 else 0,
                "date" to c.date, "settlement" to if (c.settlement) 1 else 0, "foreign" to c.foreign, "currency" to c.foreignCurrency,
            ))
        }
    }

    fun read(v: Map<String, String>, me: String, local: SplitGroup?, before: List<SplitCost>): Pair<SplitGroup, List<SplitCost>>? {
        val o = SharedSheet.unpack(v["g"] ?: return null)
        val people = v.filterKeys { it.startsWith("p/") }.mapKeys { it.key.drop(2) }.mapValues { SharedSheet.unpack(it.value) }.entries.sortedWith(inOrder(me, local?.uids.orEmpty()))
        if (people.isEmpty()) return null
        val place = people.withIndex().associate { (i, p) -> p.key to i }
        val g = SplitGroup(local?.id ?: 0, o["name"].orEmpty().ifBlank { "?" }, o["currency"] ?: return null, people.map { it.value["name"].orEmpty().ifBlank { "?" } }, local?.archived ?: false, local?.createdAt ?: 0, people.map { it.value["ratio"]?.toLongOrNull() ?: 1L }, o["cap"]?.toLongOrNull() ?: 0, people.map { it.key }, local?.spaceId)
        val old = before.associateBy { it.uid }
        val costs = v.filterKeys { it.startsWith("e/") }.mapNotNull { (k, text) ->
            val c = SharedSheet.unpack(text); val id = k.drop(2)
            val shares = LongArray(people.size); c["shares"].orEmpty().split(',').forEach { s -> place[s.substringBefore(':')]?.let { shares[it] = s.substringAfter(':').toLongOrNull() ?: 0L } }
            SplitCost(old[id]?.id ?: 0, g.id, c["title"].orEmpty(), c["amount"]?.toLongOrNull() ?: return@mapNotNull null, place[c["by"]] ?: return@mapNotNull null, shares.toList(), c["exact"] == "1", c["date"]?.let(CalendarDate::parse) ?: return@mapNotNull null, c["settlement"] == "1", old[id]?.transactionId, c["foreign"]?.toLongOrNull(), c["currency"].orEmpty(), id)
        }.filter { SplitMath.valid(it, people.size) }
        return g to costs
    }
}
