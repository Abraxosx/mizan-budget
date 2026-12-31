package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.core.data.LedgerException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** While a whole ledger comes in, the journal rests. */
internal fun MizanDatabase.rest(on: Boolean) { val raw = openHelper.writableDatabase; if (raw.query("SELECT 1 FROM sqlite_temp_master WHERE name = 'journal_rest'").use { it.moveToFirst() }) raw.execSQL(if (on) "INSERT INTO temp.journal_rest VALUES (1)" else "DELETE FROM temp.journal_rest") }

/**
 * Notices every change of the ledger, whoever makes it: a form, a bulk edit, Payday, the assistant or a bill that writes itself.
 * The database itself keeps how a row looked before and after, so nothing can be forgotten. What happens together becomes one
 * step, and each step can be taken back for 180 days.
 */
class Journal(private val db: MizanDatabase, private val now: () -> Long = Clock::now) {
    private var on = false

    fun start(scope: CoroutineScope) {
        if (!watch()) return
        scope.launch { db.invalidationTracker.createFlow(*WATCHED.toTypedArray(), emitInitialState = false).debounce(900).collect { runCatching { collect() } } }
    }

    /** False when the database of this phone cannot write JSON. Then there is no history, and nothing else changes. */
    internal fun watch(): Boolean = runCatching {
        val raw = db.openHelper.writableDatabase
        db.runInTransaction {
            raw.execSQL("CREATE TEMP TABLE IF NOT EXISTS journal (id INTEGER PRIMARY KEY AUTOINCREMENT, t TEXT NOT NULL, o TEXT, n TEXT)")
            raw.execSQL("CREATE TEMP TABLE IF NOT EXISTS journal_rest (x INTEGER)")
            for (t in WATCHED) {
                val names = raw.query("PRAGMA table_info(`$t`)").use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }
                fun json(side: String) = "json_object(" + names.joinToString(",") { "'$it',$side.`$it`" } + ")"
                val quiet = "WHEN NOT EXISTS (SELECT 1 FROM temp.journal_rest)"
                raw.execSQL("CREATE TEMP TRIGGER IF NOT EXISTS j_${t}_i AFTER INSERT ON main.`$t` $quiet BEGIN INSERT INTO journal (t, o, n) VALUES ('$t', NULL, ${json("NEW")}); END")
                raw.execSQL("CREATE TEMP TRIGGER IF NOT EXISTS j_${t}_u AFTER UPDATE ON main.`$t` $quiet BEGIN INSERT INTO journal (t, o, n) VALUES ('$t', ${json("OLD")}, ${json("NEW")}); END")
                raw.execSQL("CREATE TEMP TRIGGER IF NOT EXISTS j_${t}_d AFTER DELETE ON main.`$t` $quiet BEGIN INSERT INTO journal (t, o, n) VALUES ('$t', ${json("OLD")}, NULL); END")
            }
        }
        on = true
    }.isSuccess

    /** Turns what was noticed into one step. */
    internal suspend fun collect() {
        if (!on) return
        db.withTransaction {
            val raw = db.openHelper.writableDatabase
            val seen = raw.query("SELECT t, o, n FROM temp.journal ORDER BY id").use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(0), if (c.isNull(1)) null else c.getString(1), if (c.isNull(2)) null else c.getString(2))) } }
            if (seen.isEmpty()) return@withTransaction
            raw.execSQL("DELETE FROM temp.journal")
            // A row that changed twice counts once: how it was at first, and how it is now.
            val rows = LinkedHashMap<String, Row>()
            for ((t, o, n) in seen) { val k = t + "|" + key(t, JSONObject(n ?: o!!)); rows[k] = rows[k]?.copy(after = n) ?: Row(t, o, n) }
            val real = rows.values.filter { it.before != it.after && !(it.before == null && it.after == null) && !same(it) }
            // Thousands of rows are an import or a restore. Those have safety copies.
            if (real.isEmpty() || real.size > LARGEST) return@withTransaction
            val (title, detail) = describe(real)
            db.links().addStep(UndoStepEntity(atUtcMillis = now(), title = title, detail = detail, payload = JSONArray(real.map { JSONObject().put("t", it.table).put("o", it.before ?: JSONObject.NULL).put("n", it.after ?: JSONObject.NULL) }).toString()))
            db.links().tidySteps(now() - DAYS * 86_400_000L)
        }
    }

    /** Puts every row back as it was. All of it or nothing, and only if nothing has changed there since. */
    suspend fun undo(id: Long) {
        collect()
        db.withTransaction {
            val step = db.links().step(id) ?: throw LedgerException("This no longer exists.")
            if (step.undone) return@withTransaction
            val raw = db.openHelper.writableDatabase
            raw.execSQL("PRAGMA defer_foreign_keys = ON")
            val list = JSONArray(step.payload).let { a -> List(a.length()) { a.getJSONObject(it) } }.map { Row(it.getString("t"), it.opt("o") as? String, it.opt("n") as? String) }
            for (r in list) if (current(r)?.let { strip(it) } != r.after?.let { strip(JSONObject(it)) }) throw LedgerException("Something here was changed again later. Take that back first.")
            raw.execSQL("INSERT INTO temp.journal_rest VALUES (1)")
            try {
                for (r in list.asReversed()) {
                    val pk = JSONObject(r.after ?: r.before!!); val where = KEYS.getOrDefault(r.table, listOf("id"))
                    raw.delete(r.table, where.joinToString(" AND ") { "`$it` = ?" }, where.map { pk.get(it).toString() }.toTypedArray())
                    r.before?.let { b -> val o = JSONObject(b); raw.insert(r.table, android.database.sqlite.SQLiteDatabase.CONFLICT_ABORT, android.content.ContentValues().also { v -> o.keys().forEach { k -> when (val x = o.get(k)) { JSONObject.NULL -> v.putNull(k); is Number -> v.put(k, if (k == "updatedAt") now() else x.toLong()); else -> v.put(k, x.toString()) } } }) }
                }
            } finally { raw.execSQL("DELETE FROM temp.journal_rest") }
            db.links().markStep(id, true)
        }
    }

    private fun current(r: Row): JSONObject? {
        val raw = db.openHelper.writableDatabase
        val pk = JSONObject(r.after ?: r.before!!); val where = KEYS.getOrDefault(r.table, listOf("id"))
        return raw.query("SELECT * FROM `${r.table}` WHERE " + where.joinToString(" AND ") { "`$it` = ?" }, where.map { pk.get(it).toString() }.toTypedArray()).use { c ->
            if (!c.moveToFirst()) null else JSONObject().also { o -> for (i in 0 until c.columnCount) o.put(c.getColumnName(i), when (c.getType(i)) { android.database.Cursor.FIELD_TYPE_NULL -> JSONObject.NULL; android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i); else -> c.getString(i) }) }
        }
    }

    private data class Row(val table: String, val before: String?, val after: String?)
    private fun key(t: String, o: JSONObject) = KEYS.getOrDefault(t, listOf("id")).joinToString("|") { o.get(it).toString() }
    private fun strip(o: JSONObject): Map<String, String> = o.keys().asSequence().filter { it !in BESIDE }.associateWith { o.get(it).toString() }
    private fun same(r: Row) = r.before != null && r.after != null && strip(JSONObject(r.before)) == strip(JSONObject(r.after))

    /** A sentence and what it is about. The sentence is a key of the translations. */
    private fun describe(rows: List<Row>): Pair<String, String> {
        fun o(r: Row) = JSONObject(r.after ?: r.before!!)
        val entries = rows.filter { it.table == "transactions" }.distinctBy { r -> o(r).let { it.optString("transferGroup").takeIf { g -> g.isNotEmpty() && g != "null" } ?: it.get("id").toString() } }
        val others = rows.filter { it.table != "transactions" && it.table in NAMES }
        if (entries.isNotEmpty()) {
            val name = o(entries[0]).optString("payee").ifBlank { o(entries[0]).optString("note") }
            if (entries.size > 1) return (if (entries.all { it.before == null }) "Entries added: %1" else if (entries.all(::gone)) "Entries deleted: %1" else "Entries changed: %1") to "${entries.size}"
            val e = entries[0]
            return (if (e.before == null) "Entry added" else if (gone(e)) "Entry deleted" else if (o(e).isNull("deletedAt") && !JSONObject(e.before).isNull("deletedAt")) "Entry restored" else "Entry changed") to name
        }
        val first = others.firstOrNull() ?: return part(rows[0])
        val name = o(first).let { x -> listOf("name", "title", "person", "client", "purpose").firstNotNullOfOrNull { k -> x.optString(k).takeIf { it.isNotBlank() && it != "null" } }.orEmpty() }
        return NAMES.getValue(first.table) to if (others.count { it.table == first.table } > 1) "${others.count { it.table == first.table }}" else name
    }
    /** A row that only belongs to something, such as a dish of a bill, is named after what it belongs to. */
    private fun part(r: Row): Pair<String, String> {
        val (title, key, from) = OWNERS[r.table] ?: return "Changed" to ""
        val id = JSONObject(r.after ?: r.before!!).optString(key)
        return title to runCatching { db.openHelper.writableDatabase.query("SELECT ${from.first} FROM ${from.second} WHERE id = ?", arrayOf(id)).use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() else "" } }.getOrDefault("")
    }
    private fun gone(r: Row) = r.after == null || r.before != null && JSONObject(r.before).isNull("deletedAt") && !JSONObject(r.after).isNull("deletedAt")

    companion object {
        const val DAYS = 180L
        private const val LARGEST = 1_500
        private val BESIDE = setOf("updatedAt", "uses", "lastUsedAt")
        private val NAMES = mapOf(
            "accounts" to "Account changed", "categories" to "Category changed", "budgets" to "Limits changed", "goals" to "Goal changed", "goal_contributions" to "Money for a goal", "debts" to "Debt changed", "recurring" to "Bill changed", "installments" to "Installment plan changed",
            "savings_circles" to "Savings circle changed", "quick_shortcuts" to "Shortcut changed", "ious" to "Shared bill changed", "rules" to "Rule changed", "trips" to "Trip changed", "invoices" to "Invoice changed", "planned_purchases" to "Wait-first list changed",
            "shopping_lists" to "Shopping list changed", "shopping_items" to "Shopping list changed", "category_allocations" to "Buckets changed", "holdings" to "Investment changed", "split_groups" to "Group changed", "split_costs" to "Group cost changed", "outings" to "Outing changed",
            "loyalty_gift_cards" to "Card changed", "gift_card_uses" to "Card changed", "tags" to "Tag changed", "budget_adjustments" to "Limits changed", "subscriptions" to "Subscription changed", "asset_trades" to "Investment changed", "asset_watch" to "Watchlist changed",
        )
        /** The sentence, the column that points to the owner, and where the name of the owner stands. */
        private val OWNERS = run {
            val entry = "COALESCE(NULLIF(payee, ''), note)" to "transactions"
            mapOf(
                "splits" to Triple("Entry changed", "transactionId", entry), "transaction_tags" to Triple("Entry changed", "transactionId", entry), "entry_links" to Triple("Entry changed", "transactionId", entry),
                "recurring_prices" to Triple("Bill changed", "recurringId", "name" to "recurring"), "debt_payments" to Triple("Debt changed", "debtId", "name" to "debts"),
                "outing_items" to Triple("Outing changed", "outingId", "name" to "outings"), "outing_participants" to Triple("Outing changed", "outingId", "name" to "outings"), "outing_payments" to Triple("Outing changed", "outingId", "name" to "outings"),
            )
        }
        /** Everything a person can change, and what belongs to it. */
        private val WATCHED = NAMES.keys.toList() + listOf("transactions", "splits", "transaction_tags", "entry_links", "recurring_prices", "debt_payments", "outing_items", "outing_participants", "outing_payments")
        private val KEYS = mapOf("transaction_tags" to listOf("transactionId", "tagId"), "entry_links" to listOf("transactionId"), "category_allocations" to listOf("categoryId", "periodStart"), "subscriptions" to listOf("recurringId"), "asset_watch" to listOf("kind", "symbol"))
    }
}
