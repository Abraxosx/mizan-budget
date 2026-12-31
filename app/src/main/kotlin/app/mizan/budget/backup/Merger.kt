package app.mizan.budget.backup

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Puts the rows of one ledger into another one. Somebody used the app without an account, logs in, and there is data already: both
 * belong to them, so nothing may get lost and nothing may count twice.
 *
 * Accounts, categories and tags are the same when they are called the same. An entry is the same when it was written at the same
 * moment. Everything else is the same when every value of it is. What is new gets a number of its own.
 */
class Merger(private val db: SupportSQLiteDatabase) {
    class Row(val table: String, val values: ContentValues)

    /** Everything that is in the ledger now, before another one takes its place. */
    fun read(tables: List<String>): List<Row> = tables.flatMap { t -> db.query("SELECT * FROM `$t`").use { c -> buildList { while (c.moveToNext()) add(Row(t, row(c))) } } }

    private fun row(c: Cursor) = ContentValues().apply {
        for (i in 0 until c.columnCount) when (c.getType(i)) {
            Cursor.FIELD_TYPE_NULL -> putNull(c.getColumnName(i)); Cursor.FIELD_TYPE_INTEGER -> put(c.getColumnName(i), c.getLong(i)); Cursor.FIELD_TYPE_BLOB -> put(c.getColumnName(i), c.getBlob(i))
            else -> put(c.getColumnName(i), c.getString(i))
        }
    }

    /** Returns how many rows were added. Has to run inside a transaction with deferred foreign keys. */
    fun add(rows: List<Row>): Int {
        val byTable = rows.groupBy { it.table }
        val numbers = HashMap<String, HashMap<Long, Long>>()
        val same = HashMap<String, HashSet<Long>>()
        // A family that both have stays as the account has it, because its history goes on there. Another one comes along as a whole.
        val families = db.query("SELECT id FROM family_groups").use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        var added = 0
        for (table in ORDER + (byTable.keys - ORDER.toSet())) {
            val l = byTable[table]?.let { x -> if (table.startsWith("family_")) x.filter { r -> r.values.getAsString(if (table == "family_groups") "id" else "familyId") !in families } else x }?.ifEmpty { null } ?: continue
            if (table == "fx_rates" || table == "undo_log" || table == "import_mappings") { l.forEach { if (table != "fx_rates" && table != "undo_log") db.insert(table, SQLiteDatabase.CONFLICT_IGNORE, it.values) }; continue }
            val numbered = l.first().values.let { it.containsKey("id") && it.get("id") is Long }
            val there = HashMap<String, Long>()
            db.query("SELECT * FROM `$table`").use { c -> while (c.moveToNext()) row(c).let { v -> there[key(table, v)] = if (numbered) v.getAsLong("id") else 0L } }
            var next = if (numbered) db.query("SELECT COALESCE(MAX(id), 0) FROM `$table`").use { it.moveToNext(); it.getLong(0) } else 0L
            val map = numbers.getOrPut(table) { HashMap() }; val known = same.getOrPut(table) { HashSet() }
            // A category can only be compared once its parent is known.
            for (r in if (table == "categories") l.sortedBy { it.values.getAsLong("parentId") != null } else l) {
                val v = ContentValues(r.values)
                val parent = PARENT[table]
                if (parent != null && v.getAsLong(parent.first) in same[parent.second].orEmpty()) continue
                if (!point(table, v, numbers)) continue
                val old = if (numbered) v.getAsLong("id") else 0L
                val match = there[key(table, v)]
                if (match != null) { if (numbered) { map[old] = match; known += old }; continue }
                if (numbered) { next++; map[old] = next; v.put("id", next) }
                if (db.insert(table, SQLiteDatabase.CONFLICT_IGNORE, v) != -1L) added++ else if (numbered) { map.remove(old); known += old }
            }
        }
        return added
    }

    /** Points a row at the new numbers. False when what it belongs to did not come along. */
    private fun point(table: String, v: ContentValues, numbers: Map<String, Map<Long, Long>>): Boolean {
        for ((column, target) in LINKS[table].orEmpty()) {
            val old = v.getAsLong(column) ?: continue
            if (old == 0L) continue
            val now = numbers[target]?.get(old)
            if (now != null) v.put(column, now) else if (PARENT[table]?.first == column || column == "accountId" && table != "quick_shortcuts" && table != "rules" && table != "goals" && table != "debts") return false else v.putNull(column)
        }
        if (table == "budgets") v.put("categoryIds", v.getAsString("categoryIds").split(',').mapNotNull { it.toLongOrNull() }.mapNotNull { numbers["categories"]?.get(it) }.joinToString(","))
        if (table == "item_styles") v.put("refId", numbers[STYLED[v.getAsString("kind")] ?: return false]?.get(v.getAsLong("refId")) ?: return false)
        LINKED[v.getAsString("kind")]?.takeIf { table == "entry_links" || table == "attachments" }?.let { t -> v.put("refId", numbers[t]?.get(v.getAsLong("refId")) ?: return false) }
        if (table == "shared_spaces") v.put("localId", numbers[if (v.getAsString("kind") == "outing") "outings" else "split_groups"]?.get(v.getAsLong("localId")) ?: return false)
        return true
    }

    private fun key(table: String, v: ContentValues): String {
        fun s(c: String) = v.get(c)?.toString().orEmpty().trim().lowercase()
        return when (table) {
            "accounts" -> listOf(s("name"), s("type"), s("currency"), s("deletedAt").isEmpty()).joinToString("|")
            "categories" -> listOf(s("name"), s("kind"), s("parentId"), s("deletedAt").isEmpty()).joinToString("|")
            "tags" -> s("name")
            "transactions" -> listOf(s("createdAt"), s("accountId"), s("type"), s("date"), s("amount")).joinToString("|")
            "budgets" -> if (s("categoryIds").isEmpty()) s("name") + s("deletedAt") else s("categoryIds") + "|" + s("deletedAt")
            "shopping_lists" -> s("sharedId").ifEmpty { s("name") + "|" + s("createdAt") }
            "outings", "loyalty_gift_cards", "split_groups" -> s("name") + "|" + s("createdAt")
            "shared_spaces", "family_groups", "custom_themes" -> s("id")
            "item_styles" -> s("kind") + "|" + s("refId")
            "attachments" -> s("file")
            "ocr_words" -> s("wrong")
            "undo_log" -> s("atUtcMillis")
            "asset_market", "asset_watch", "asset_prices" -> s("kind") + "|" + s("symbol") + "|" + s("day")
            "category_allocations", "subscriptions", "asset_days", "transaction_tags", "entry_links" -> (LINKS[table].orEmpty().keys + setOf("periodStart", "day")).joinToString("|") { s(it) }
            else -> v.keySet().sorted().filter { it !in LOOSE }.joinToString("|") { it + "=" + s(it) }
        }
    }

    private fun count(table: String): Long = db.query("SELECT COUNT(*) FROM `$table`").use { it.moveToNext(); it.getLong(0) }

    companion object {
        /** What may differ between two rows that mean the same. */
        private val LOOSE = setOf("id", "updatedAt", "uses", "lastUsedAt", "sortOrder", "color", "place")
        /** What others point at comes first. */
        val ORDER = listOf("accounts", "categories", "tags", "recurring", "goals", "transactions", "outings", "receipt_ocr_index", "split_groups", "split_costs", "installments", "savings_circles", "debts", "invoices", "ious", "shopping_lists", "loyalty_gift_cards", "budgets")
        /** Rows that are a part of another one, and are there already when that one is. */
        val PARENT = mapOf(
            "splits" to ("transactionId" to "transactions"), "transaction_tags" to ("transactionId" to "transactions"), "audit_log" to ("transactionId" to "transactions"), "budget_adjustments" to ("budgetId" to "budgets"),
            "goal_contributions" to ("goalId" to "goals"), "split_costs" to ("groupId" to "split_groups"), "outing_items" to ("outingId" to "outings"), "outing_participants" to ("outingId" to "outings"), "outing_payments" to ("outingId" to "outings"),
            "subscriptions" to ("recurringId" to "recurring"), "recurring_prices" to ("recurringId" to "recurring"), "gift_card_uses" to ("cardId" to "loyalty_gift_cards"), "category_allocations" to ("categoryId" to "categories"), "asset_days" to ("accountId" to "accounts"), "asset_trades" to ("accountId" to "accounts"), "debt_payments" to ("debtId" to "debts"), "entry_links" to ("transactionId" to "transactions"),
        )
        /** What the kinds of [app.mizan.budget.data.Styled] stand for. */
        val STYLED = mapOf("ACCOUNT" to "accounts", "CATEGORY" to "categories", "GOAL" to "goals", "CARD" to "loyalty_gift_cards", "OUTING" to "outings", "GROUP" to "split_groups")
        /** What an entry can pay for, and what a file can belong to. */
        val LINKED = mapOf("INSTALLMENT" to "installments", "CIRCLE" to "savings_circles", "POT" to "savings_circles", "DEBT" to "debts", "DEBT_DUE" to "debts", "LOAN" to "debts", "INVOICE" to "invoices", "IOU" to "ious", "GROUP" to "split_costs", "ROUNDUP" to "goals", "SWEEP" to "goals", "ENTRY" to "transactions", "BILL" to "recurring")
        private const val A = "accounts"; private const val C = "categories"; private const val T = "transactions"
        /** Every column that holds the number of a row in another table. A test compares this with the foreign keys of the schema. */
        val LINKS: Map<String, Map<String, String>> = mapOf(
            "categories" to mapOf("parentId" to C), "transactions" to mapOf("accountId" to A, "categoryId" to C, "recurringId" to "recurring"), "splits" to mapOf("transactionId" to T, "categoryId" to C, "tagId" to "tags"),
            "transaction_tags" to mapOf("transactionId" to T, "tagId" to "tags"), "audit_log" to mapOf("transactionId" to T), "receipts" to mapOf("transactionId" to T, "outingId" to "outings", "textId" to "receipt_ocr_index"),
            "budget_adjustments" to mapOf("budgetId" to "budgets"), "goals" to mapOf("accountId" to A), "goal_contributions" to mapOf("goalId" to "goals"), "debts" to mapOf("accountId" to A, "payAccountId" to A), "debt_payments" to mapOf("debtId" to "debts"), "asset_trades" to mapOf("accountId" to A, "transactionId" to T),
            "recurring" to mapOf("accountId" to A, "toAccountId" to A, "categoryId" to C), "quick_shortcuts" to mapOf("accountId" to A, "toAccountId" to A, "goalId" to "goals", "categoryId" to C), "ious" to mapOf("transactionId" to T),
            "rules" to mapOf("accountId" to A, "setCategoryId" to C, "setTagId" to "tags", "splitCategoryId" to C), "shopping_lists" to mapOf("categoryId" to C), "shopping_items" to mapOf("listId" to "shopping_lists", "categoryId" to C),
            "category_allocations" to mapOf("categoryId" to C), "holdings" to mapOf("accountId" to A), "asset_days" to mapOf("accountId" to A), "split_costs" to mapOf("groupId" to "split_groups", "transactionId" to T),
            "installments" to mapOf("accountId" to A, "categoryId" to C), "savings_circles" to mapOf("accountId" to A), "outings" to mapOf("transactionId" to T), "outing_items" to mapOf("outingId" to "outings"),
            "outing_participants" to mapOf("outingId" to "outings", "paidEntry" to T), "outing_payments" to mapOf("outingId" to "outings", "entry" to T), "subscriptions" to mapOf("recurringId" to "recurring"), "recurring_prices" to mapOf("recurringId" to "recurring"),
            "receipt_ocr_index" to mapOf("transactionId" to T), "gift_card_uses" to mapOf("cardId" to "loyalty_gift_cards"), "entry_links" to mapOf("transactionId" to T),
        )
    }
}
