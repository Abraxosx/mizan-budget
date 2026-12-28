package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath

/**
 * Finds what a person writes down again and again, so that it takes one tap. Everything is worked out on the phone from
 * how often something was bought, how recently, at what price, and at what time of the day and week.
 */
object Shortcuts {
    /** What a habit is about. Two entries with the same key are the same habit, whatever they cost. */
    fun key(type: TxType, title: String, toAccountId: Long? = null, goalId: Long? = null): String =
        "$type|${tidy(title).lowercase()}|${toAccountId ?: goalId?.let { "g$it" } ?: ""}"

    private fun tidy(s: String) = s.split(' ', '\n', '\t').filter { it.isNotEmpty() }.joinToString(" ")

    fun key(x: QuickShortcut): String = key(x.type, x.payee.ifBlank { x.name }, x.toAccountId.takeIf { x.type == TxType.TRANSFER }, x.goalId)

    private class Seen(val t: Transaction, val title: String, val to: Long?)

    /**
     * The habits of the last [WINDOW] days, the most fitting one for this moment first. [known] are the shortcuts that exist
     * already, also the ones that were dismissed; those are left out. [offsetMillis] is the clock of the phone against UTC.
     */
    fun habits(
        transactions: List<Transaction>, accounts: List<Account>, categories: List<Category>, known: List<QuickShortcut>,
        today: CalendarDate, nowUtc: Long, offsetMillis: Long, limit: Int = 6,
    ): List<QuickShortcut> {
        val open = accounts.filter { !it.archived }.associateBy { it.id }
        val usable = categories.filter { !it.archived }.associateBy { it.id }
        val arrivals = HashMap<String, Long>()
        val seen = ArrayList<Seen>()
        val from = today.plusDays(-WINDOW)
        val recent = transactions.filter { it.date > from && it.date <= today && it.status == TxStatus.CLEARED && !it.excludeFromStats || it.type == TxType.TRANSFER && it.date > from && it.date <= today }
        for (t in recent) if (t.type == TxType.TRANSFER && t.amount > 0) t.transferGroup?.let { arrivals[it] = t.accountId }
        for (t in recent) {
            // Bills write themselves, and a split bill is never the same twice.
            if (t.recurringId != null || t.splits.isNotEmpty() || t.amount == 0L) continue
            when (t.type) {
                TxType.EXPENSE, TxType.INCOME -> {
                    val title = t.payee.ifBlank { t.note.takeIf { it.length <= 40 }.orEmpty() }.ifBlank { t.categoryId?.let(usable::get)?.name.orEmpty() }.let(::tidy)
                    if (title.isNotEmpty()) seen += Seen(t, title, null)
                }
                TxType.TRANSFER -> {
                    val to = t.transferGroup?.let(arrivals::get)?.let(open::get)
                    if (t.amount < 0 && to != null && to.savings && open[t.accountId]?.savings == false) seen += Seen(t, to.name, to.id)
                }
                TxType.ADJUSTMENT -> Unit
            }
        }
        val taken = known.mapTo(HashSet(), ::key)
        val hour = ((nowUtc + offsetMillis).mod(DAY) / HOUR).toInt()
        return seen.groupBy { key(it.t.type, it.title, it.to) }.filterKeys { it !in taken }
            .mapNotNull { (_, l) -> habit(l, open, usable, today, nowUtc, hour, offsetMillis) }
            .sortedWith(compareByDescending<Pair<QuickShortcut, Long>> { it.second }.thenBy { it.first.name }).take(limit).map { it.first }
    }

    private fun habit(l: List<Seen>, open: Map<Long, Account>, usable: Map<Long, Category>, today: CalendarDate, nowUtc: Long, hour: Int, offset: Long): Pair<QuickShortcut, Long>? {
        val days = l.map { it.t.date }.distinct()
        if (days.size < LEAST || days.max().daysUntil(today) > STALE) return null
        fun weight(t: Transaction): Long = 1_000L * HALF / (HALF + t.date.daysUntil(today))
        val alive = l.filter { it.t.accountId in open }.ifEmpty { return null }
        // The price and the account belong together: 7,000 dinars in cash is not 7,000 dollars on a card.
        val (place, same) = alive.groupBy { it.t.accountId to MoneyMath.abs(it.t.amount) }.maxWithOrNull(compareBy<Map.Entry<Pair<Long, Long>, List<Seen>>> { e -> e.value.sumOf { weight(it.t) } }.thenBy { e -> e.value.maxOf { it.t.utcMillis } })!!
        // One tap must not write a wrong amount, so a shop that costs something else each time is no habit.
        if (same.size < 2 || same.size * 3 < alive.size) return null
        val newest = same.maxBy { it.t.utcMillis }
        val category = same.mapNotNull { it.t.categoryId?.takeIf(usable::containsKey) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val note = same.map { it.t.note.trim() }.groupingBy { it }.eachCount().maxBy { it.value }.let { (n, count) -> if (count * 2 > same.size) n else "" }
        val score = l.sumOf { x ->
            val at = ((x.t.utcMillis + offset).mod(DAY) / HOUR).toInt()
            val apart = MoneyMath.abs(at - hour.toLong()).let { minOf(it, 24 - it) }
            val time = when { apart <= 1 -> 8L; apart <= 2 -> 5L; apart <= 4 -> 2L; else -> 1L }
            weight(x.t) * time * (if (x.t.date.weekday == today.weekday) 3 else 2)
        }
        // Lunch was just written down, so it is not the next thing to write down.
        val justNow = l.any { nowUtc - it.t.utcMillis in 0 until 3 * HOUR && it.t.date == today }
        val payee = tidy(newest.t.payee)
        return QuickShortcut(
            name = newest.title, type = newest.t.type, amount = place.second, accountId = place.first, categoryId = if (newest.t.type == TxType.TRANSFER) null else category, payee = if (newest.t.type == TxType.TRANSFER) "" else payee,
            pinned = false, note = note, currency = newest.t.currency, toAccountId = newest.to, suggested = true, uses = l.size, lastUsedAt = l.maxOf { it.t.utcMillis },
        ) to if (justNow) score / 20 else score
    }

    /** What the person made or kept, pinned ones first and in their own order. None of them is ever left out. */
    fun own(known: List<QuickShortcut>): List<QuickShortcut> =
        known.filter { !it.dismissed }.sortedWith(compareByDescending<QuickShortcut> { it.pinned }.thenBy { it.sortOrder }.thenByDescending { it.uses }.thenBy { it.id })

    /** For a small place such as the launcher: first the own ones, then guesses as long as there is room. */
    fun shown(known: List<QuickShortcut>, habits: List<QuickShortcut>, room: Int): List<QuickShortcut> = (own(known) + habits).take(room)

    /** The entry a tap writes, or null when something is missing and the form has to ask. */
    fun draft(x: QuickShortcut, accounts: List<Account>, categories: List<Category>, today: CalendarDate, nowUtc: Long): EntryDraft? {
        if (!x.ready || x.dismissed) return null
        val account = accounts.firstOrNull { it.id == x.accountId && !it.archived } ?: return null
        if (x.currency.isNotEmpty() && x.currency != account.currency) return null
        if (x.type == TxType.ADJUSTMENT || x.type == TxType.TRANSFER && x.goalId == null && accounts.none { it.id == x.toAccountId && !it.archived && it.id != account.id }) return null
        val saving = x.type == TxType.TRANSFER
        return EntryDraft(
            type = x.type, accountId = account.id, amount = x.amount!!, date = today, utcMillis = nowUtc,
            categoryId = if (saving) null else x.categoryId?.takeIf { id -> categories.any { it.id == id && !it.archived } },
            payee = if (saving) x.payee else x.payee.ifBlank { x.name }, note = x.note, source = TxSource.TEMPLATE, toAccountId = if (saving) x.toAccountId else null,
        )
    }

    private const val WINDOW = 120
    /** On fewer days than this it is a coincidence. */
    private const val LEAST = 3
    private const val STALE = 45
    /** After three weeks an entry counts half. */
    private const val HALF = 21L
    private const val HOUR = 3_600_000L
    private const val DAY = 86_400_000L
}
