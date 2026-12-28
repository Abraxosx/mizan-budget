package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath

enum class ShoppingSort { UNCHECKED_FIRST, CATEGORY, NAME, PRIORITY }

/** Units people really use at the bazaar. Weight and volume may have parts, pieces may not need to. */
enum class ShoppingUnit(val key: String) { PIECE("pcs"), KG("kg"), GRAM("g"), LITER("L"), PACK("pack"), BOX("box"), BUNCH("bunch"), DOZEN("dozen") }

data class ShoppingList(
    val id: Long = 0,
    val name: String,
    /** The bucket this list is checked against and booked under, unless an item has its own. */
    val categoryId: Long? = null,
    val sort: ShoppingSort = ShoppingSort.UNCHECKED_FIRST,
    /** Set when the list belongs to the family instead of to me alone. */
    val familyId: String? = null,
    val archived: Boolean = false,
    val createdAt: Long = 0,
)

data class ShoppingItem(
    val id: Long = 0,
    val listId: Long,
    val name: String,
    /** Thousandths: 1.5 kg is 1500. */
    val quantity: Long = 1_000,
    val unit: ShoppingUnit = ShoppingUnit.PIECE,
    /** Estimated price of one unit, in the main currency. */
    val price: Long? = null,
    val categoryId: Long? = null,
    val urgent: Boolean = false,
    val note: String = "",
    val checked: Boolean = false,
    val favorite: Boolean = false,
    /** Set by "Finish shopping". Bought items leave the list and stay as history for autocomplete. */
    val boughtOn: CalendarDate? = null,
    /** Identity across the family's phones. */
    val sharedId: String? = null,
) {
    val cost: Long? get() = price?.let { MoneyMath.mulDiv(it, quantity, 1_000) }
}

data class ShoppingTotals(val checked: Long, val open: Long, val withoutPrice: Int) {
    val all: Long get() = MoneyMath.add(checked, open)
}

/** How a list fits the money that is left for it. */
data class ShoppingCheck(val categoryId: Long, val available: Long, val planned: Long) {
    val left: Long get() = MoneyMath.sub(available, planned)
}

data class FrequentItem(val name: String, val times: Int, val unit: ShoppingUnit, val quantity: Long, val price: Long?, val categoryId: Long?, val favorite: Boolean)

object Shopping {
    fun totals(items: List<ShoppingItem>): ShoppingTotals = ShoppingTotals(
        MoneyMath.sum(items.filter { it.checked }.mapNotNull { it.cost }), MoneyMath.sum(items.filter { !it.checked }.mapNotNull { it.cost }), items.count { it.price == null },
    )

    /** One line per bucket the list touches. [source] finds the bucket of a category, [remaining] what is left in it. */
    fun checks(list: ShoppingList, items: List<ShoppingItem>, source: (Long?) -> Long?, remaining: (Long) -> Long?): List<ShoppingCheck> =
        items.groupBy { source(it.categoryId ?: list.categoryId) }.mapNotNull { (bucket, l) ->
            val left = bucket?.let(remaining) ?: return@mapNotNull null
            ShoppingCheck(bucket, left, MoneyMath.sum(l.mapNotNull { it.cost }))
        }.sortedBy { it.left }

    fun sorted(items: List<ShoppingItem>, sort: ShoppingSort, categoryName: (Long?) -> String): List<ShoppingItem> {
        val byName = compareBy<ShoppingItem> { it.name.lowercase() }.thenBy { it.id }
        return items.sortedWith(
            when (sort) {
                ShoppingSort.UNCHECKED_FIRST -> compareBy<ShoppingItem> { it.checked }.thenByDescending { it.urgent }.thenBy { it.id }
                ShoppingSort.CATEGORY -> compareBy<ShoppingItem> { categoryName(it.categoryId).lowercase() }.then(byName)
                ShoppingSort.NAME -> byName
                ShoppingSort.PRIORITY -> compareByDescending<ShoppingItem> { it.urgent }.thenBy { it.checked }.then(byName)
            },
        )
    }

    /** What was bought before, favorites first, then the most frequent. [history] is newest first. */
    fun frequent(history: List<ShoppingItem>, prefix: String = "", limit: Int = 20): List<FrequentItem> {
        val wanted = prefix.trim().lowercase()
        return history.groupBy { it.name.trim().lowercase() }.filterKeys { it.isNotEmpty() && it.startsWith(wanted) }.values
            .map { l -> l.first().let { n -> FrequentItem(n.name.trim(), l.size, n.unit, n.quantity, l.firstNotNullOfOrNull { it.price }, l.firstNotNullOfOrNull { it.categoryId }, l.any { it.favorite }) } }
            .sortedWith(compareByDescending<FrequentItem> { it.favorite }.thenByDescending { it.times }.thenBy { it.name.lowercase() }).take(limit)
    }

    /**
     * The expense for the bought [items]. [paid] is the amount on the bill in the account's currency; [estimates] are the
     * items' costs in that same currency. A difference between bill and estimates is spread over the buckets by weight,
     * so the parts always add up to what was paid.
     */
    fun toExpense(list: ShoppingList, items: List<ShoppingItem>, paid: Long, accountId: Long, date: CalendarDate, now: Long, note: String = "", estimate: (ShoppingItem) -> Long? = { it.cost }): EntryDraft {
        require(items.isNotEmpty() && paid > 0) { "nothing bought" }
        val groups = items.groupBy { it.categoryId ?: list.categoryId }.toList()
        val weights = groups.map { (_, l) -> MoneyMath.sum(l.mapNotNull(estimate)) }
        // Without any estimate every item weighs the same.
        val parts = MoneyMath.splitByWeights(paid, if (weights.any { it > 0 }) weights else groups.map { it.second.size.toLong() })
        val used = groups.zip(parts).filter { it.second > 0 }
        val names = items.joinToString { it.name }.take(300)
        return EntryDraft(
            type = TxType.EXPENSE, accountId = accountId, amount = paid, date = date, utcMillis = now, categoryId = used.singleOrNull()?.first?.first, payee = list.name, note = if (note.isBlank()) names else note.trim() + "\n" + names,
            splits = if (used.size < 2) emptyList() else used.map { (g, amount) -> TxSplit(categoryId = g.first, amount = amount, note = g.second.joinToString { it.name }.take(120)) },
        )
    }

    /** One expense per item, for people who want every line in the ledger. */
    fun toLineExpenses(list: ShoppingList, items: List<ShoppingItem>, accountId: Long, date: CalendarDate, now: Long, note: String = "", cost: (ShoppingItem) -> Long? = { it.cost }): List<EntryDraft> =
        items.mapNotNull { i -> cost(i)?.takeIf { it > 0 }?.let { EntryDraft(type = TxType.EXPENSE, accountId = accountId, amount = it, date = date, utcMillis = now, categoryId = i.categoryId ?: list.categoryId, payee = i.name, note = listOf(note.trim(), i.note.trim(), list.name).filter { it.isNotEmpty() }.joinToString(" · ")) } }

    /** Plain text for any messenger. Prices stay out unless they are asked for. */
    fun shareText(list: ShoppingList, items: List<ShoppingItem>, unitName: (ShoppingUnit) -> String, price: ((Long) -> String)? = null): String = buildString {
        append(list.name)
        for (i in items) {
            append('\n').append(if (i.checked) "☑ " else "☐ ").append(i.name)
            if (i.quantity != 1_000L || i.unit != ShoppingUnit.PIECE) append(" – ").append(quantity(i.quantity)).append(' ').append(unitName(i.unit))
            if (i.note.isNotBlank()) append(" (").append(i.note.trim()).append(')')
            if (price != null) i.cost?.let { append(" · ").append(price(it)) }
        }
    }

    /** 1500 becomes "1.5". */
    fun quantity(thousandths: Long): String = (thousandths / 1_000).toString() + (thousandths % 1_000).let { if (it == 0L) "" else "." + it.toString().padStart(3, '0').trimEnd('0') }
}
