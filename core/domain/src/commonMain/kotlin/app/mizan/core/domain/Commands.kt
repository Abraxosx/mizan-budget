package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Recurrence

/** A figure in a sentence and where it stands. [amount] is in minor units of the main currency. */
class Figure(val amount: Long, val start: Int, val end: Int, /** The figure as it was said, when that was another currency. */ val own: Foreign? = null)

/** Settings the assistant may change. Locks, passwords and backups are not among them on purpose. */
enum class AppSetting(val title: String) { THEME("Theme"), HIDE_BALANCES("Hide balances"), LANGUAGE("Language"), SUMMARY("Summary"), SIMPLE("Simple mode"), DIGITS("Eastern Arabic digits"), COMPACT("Compact") }

/** What the assistant may look at and change besides the figures in [FinanceContext]. */
data class Records(
    val shortcuts: List<QuickShortcut> = emptyList(),
    val lists: List<ShoppingList> = emptyList(),
    val items: List<ShoppingItem> = emptyList(),
    val settings: Map<AppSetting, String> = emptyMap(),
    val contributions: List<GoalContribution> = emptyList(),
    /** The shared space, cut down to what this member may see. */
    val family: FamilyState? = null,
    /** The arrangement of the app itself. Without it the assistant leaves Home, the bar and the themes alone. */
    val app: AppState? = null,
    val installments: List<Installment> = emptyList(),
    val circles: List<SavingsCircle> = emptyList(),
    val groups: List<SplitGroup> = emptyList(),
    /** Money that others owe, in the main currency. */
    val lent: List<Debt> = emptyList(),
    val subscriptions: Map<Long, SubscriptionInfo> = emptyMap(),
)

/** One typed step of a request. All steps of a request are carried out together or not at all. */
sealed interface Change {
    /** A record as it is and as it will be. Null before means new, null after means it goes away. */
    data class Row(val before: Any?, val after: Any?) : Change { val any: Any get() = after ?: before!! }
    /** The monthly limit of a category. Zero is no limit. Without [categoryId] it is the one for savings. */
    data class Limit(val categoryId: Long?, val name: String, val before: Long, val after: Long, val shareBps: Long? = null) : Change
    data class Balance(val account: Account, val before: Long, val after: Long, val note: String = "") : Change
    /** Money that really moves: into another account or into a goal. [amount] is in the currency of [from]. */
    data class Move(val from: Account, val to: Account?, val goal: Goal?, val amount: Long, val note: String = "") : Change
    data class Setting(val key: AppSetting, val before: String, val after: String) : Change
    /** Every ready category that is missing or hidden. */
    data class Ready(val plan: ReadyPlan) : Change
    data class NewCategory(val category: Category, val limit: Long, val shareBps: Long? = null) : Change
    /** A new entry. With [ways] it is shared, and only the first part counts as spending. */
    data class Entry(val draft: EntryDraft, val currency: String, val ways: Int = 1) : Change
    data class Bar(val before: List<String>, val after: List<String>) : Change
    data class Home(val before: HomeState, val after: HomeState, val names: Map<String, String>) : Change
    data class Theme(val before: Named?, val after: Named) : Change
    /** The colour of an account, a category or a goal. */
    data class Paint(val any: Any, val color: Int, val name: String) : Change
    data class Plan(val before: app.mizan.core.math.MoneyPlan?, val after: app.mizan.core.math.MoneyPlan) : Change
    /** What a hundred dollars cost in the main currency. */
    data class Rate(val hundred: Long) : Change
    /** A new loan with the money that came or went with it. */
    data class Loan(val debt: Debt, val accountId: Long, val account: String) : Change
    /** A payment of a debt, or money that came back. [amount] is in the currency of the debt, where empty is the main one. */
    data class PayDebt(val id: Long, val name: String, val amount: Long, val currency: String, val lent: Boolean, val accountId: Long, val account: String) : Change
    /** The next part of an installment plan or a circle. */
    data class Pay(val kind: String, val id: Long, val name: String, val amount: Long, val accountId: Long) : Change { companion object { const val INSTALLMENT = "installment"; const val CIRCLE = "circle" } }
}

/** One line of the card a person sees before anything happens. [field] is a word the app translates. */
data class Diff(val title: Arg, val field: String, val before: Arg?, val after: Arg?)

/**
 * Turns a sentence such as "change my Noori Food shortcut to 8,000 and add note 'lunch meal'" into typed steps. It only reads;
 * nothing is changed here. Every figure comes from the sentence or from the ledger, never from a language model.
 */
class Commands(private val book: Copilot) {
    /** [choices] are the possible meanings when a sentence fits several records. [subject] is what "it" means next time. */
    class Plan(val changes: List<Change>, val problems: List<Msg>, val choices: List<Change>, val subject: Any?)

    internal enum class Op { SET, UP, DOWN, RENAME, MOVE, DELETE, ADD, TICK, UNTICK, SAVE, HIDE, SHOW, ON, OFF, NOTE, PAUSE, RESUME, KEEP, LOG, RESET, PAINT, COUNT, PAY, ALWAYS, DIVIDE, SPLIT }
    private enum class Noun { SHORTCUT, LIMIT, BILL, CATEGORY, GOAL, DEBT, ACCOUNT, ITEM, ENTRY }

    /** A part of the request in lower case, with the same text as it was written beside it. */
    private class Clause(val q: String, val raw: String, val op: Op, val rest: IntRange)

    private inner class Reader(override val c: FinanceContext, override val r: Records, val figures: (String) -> List<Figure>, val quotes: List<String>, last: Any?, val entryOf: (String) -> Change.Entry?) : ToolHost {
        override fun step(key: String, x: Change, subject: Any?) { steps[key] = x; if (subject != null) it = subject }
        override fun made(key: String): Change? = steps[key]
        override fun problem(m: Msg) { problems += m }
        override fun figures(s: String): List<Figure> = figures.invoke(s)
        override fun shown(name: String): String = book.shownName(name)
        private val tools = AssistantTools(this)

        var it: Any? = last
        val steps = LinkedHashMap<String, Change>()
        val problems = ArrayList<Msg>()
        val choices = ArrayList<Change>()

        // ---- what was changed so far in this request

        private fun key(x: Any): String = when (x) {
            is QuickShortcut -> "s${x.id}${if (x.id == 0L) x.name else ""}"; is Transaction -> "t${x.id}"; is RecurringItem -> "b${x.id}${if (x.id == 0L) x.name else ""}"; is Category -> "c${x.id}${if (x.id == 0L) x.name else ""}"
            is Goal -> "g${x.id}${if (x.id == 0L) x.name else ""}"; is Debt -> "d${x.id}${if (x.id == 0L) x.name else ""}"; is Account -> "a${x.id}${if (x.id == 0L) x.name else ""}"; is ShoppingItem -> "i${x.id}${if (x.id == 0L) x.name else ""}"
            else -> x.toString()
        }
        /** The record as an earlier part of the sentence left it. */
        @Suppress("UNCHECKED_CAST")
        private fun <T : Any> now(x: T): T = (steps[key(x)] as? Change.Row)?.after as T? ?: x
        fun <T : Any> edit(x: T, change: (T) -> T) {
            val old = steps[key(x)] as? Change.Row
            val next = change(now(x))
            if (old == null && next == x) return
            steps[key(x)] = if (old != null) old.copy(after = next) else Change.Row(x, next)
            it = x
        }
        private fun add(x: Any) { steps[key(x)] = Change.Row(null, x); it = x }
        private fun drop(x: Any) { if (x is String) { steps.remove(x); it = null; return }; steps[key(x)] = Change.Row(x, null); it = null }
        private fun limitNow(category: Category?): Long = (steps["l${category?.id}"] as? Change.Limit)?.after ?: limitOf(category)
        private fun limitOf(category: Category?): Long = c.budgets.firstOrNull { it.budget.categoryIds.singleOrNull() == (category?.id ?: saving()?.id) && category?.id ?: saving()?.id != null }?.budget?.limit ?: 0
        private fun saving(): Category? = SavingsAnalytics.category(c.categories)
        private fun limit(category: Category?, value: Long, share: Long? = null) {
            val mine = category?.takeIf { it.id != saving()?.id }
            steps["l${mine?.id}"] = Change.Limit(mine?.id, mine?.name ?: saving()?.name ?: "Savings", limitOf(mine), maxOf(0L, value), share)
            it = category ?: saving()
        }

        // ---- finding what is meant

        private fun names(name: String) = listOf(name, book.shownName(name)).distinct()
        private fun <T> best(said: List<String>, all: List<T>, name: (T) -> String): List<T> {
            val scored = all.map { x -> x to names(name(x)).maxOf { score(said, it) } }.filter { it.second >= ENOUGH }
            val top = scored.maxOfOrNull { it.second } ?: return emptyList()
            return scored.filter { it.second == top }.map { it.first }
        }
        override fun category(said: String, kind: CategoryKind?): Category? {
            val all = c.categories.filter { !it.archived && (kind == null || it.kind == kind) }
            return best(words(said), all) { it.name }.minByOrNull { it.parentId ?: -1 } ?: book.categoriesIn(said, all).firstOrNull()
        }
        override fun account(said: String): Account? {
            val open = c.balances.map { it.account }.filter { !it.archived }
            val w = words(said)
            return best(w, open) { it.name }.firstOrNull() ?: TYPES.firstOrNull { (words, _) -> words.any { it in w } }?.let { (_, type) -> open.filter { it.type == type }.singleOrNull() ?: open.firstOrNull { it.type == type && it.pinned } }
        }
        override fun goal(said: String): Goal? = best(words(said), c.goals) { it.name }.firstOrNull()
        private fun shortcut(said: String): QuickShortcut? = best(words(said), r.shortcuts.filter { !it.dismissed }) { it.name }.firstOrNull()
        private fun bill(said: String): RecurringItem? = best(words(said), c.recurring.filter { it.id > 0 }) { it.name }.let { l -> l.firstOrNull { it.active } ?: l.firstOrNull() }
        private fun debt(said: String): Debt? = best(words(said), c.debts) { it.name }.firstOrNull()

        /** Entries that fit the words, the newest first. */
        private fun entries(said: String): List<Transaction> {
            val period = if (book.rangeSaid(said)) book.rangeOf(said, c) else null
            val pool = c.transactions.filter { (period == null || it.date in period) && !(it.type == TxType.TRANSFER && it.amount > 0) }.let { if (period == null) it.take(1_500) else it }
            val price = figures(said).firstOrNull()?.amount
            val w = words(said).filter { it !in TIME }
            if (w.isEmpty() && price == null) return if (period != null || NEWEST.any { Copilot.hits(said, it, true) } || ENTRY.any { Copilot.hits(said, it, true) }) pool else emptyList()
            val scored = pool.map { t ->
                val own = t.categoryId?.let { id -> c.categories.firstOrNull { it.id == id } }
                val top = own?.parentId?.let { id -> c.categories.firstOrNull { it.id == id } }
                val text = if (w.isEmpty()) 0 else maxOf(score(w, t.payee), listOfNotNull(own, top).maxOfOrNull { x -> names(x.name).maxOf { score(w, it) } } ?: 0, if (t.note.length <= 60) score(w, t.note) else 0)
                t to (if (w.isNotEmpty() && text < ENOUGH) 0 else text + if (price != null) (if (MoneyMath.abs(t.baseAmount) == price) 500 else -1_000) else 0)
            }.filter { it.second > 0 }
            val top = scored.maxOfOrNull { it.second } ?: return emptyList()
            return scored.filter { it.second == top }.map { it.first }
        }

        /** Runs [change] on the entry that is meant, on all of them after "all", or asks which one it is. */
        private fun onEntry(said: String, change: (Transaction) -> Change?): Boolean {
            val found = entries(said)
            if (found.isEmpty()) return false
            val all = Regex("""\b(?:all|every|each)\b|\b(?:كل|جميع)\b|(?:^|\s)(?:كل|جميع)\s""").containsMatchIn(said)
            val newest = NEWEST.any { Copilot.hits(said, it, true) } || !book.rangeSaid(said)
            when {
                all -> found.take(MANY).forEach { t -> change(t)?.let { steps[key(t)] = it } }
                found.size == 1 || newest -> { val t = found.first(); change(t)?.let { steps[key(t)] = it }; it = t }
                else -> found.take(6).forEach { t -> change(t)?.let(choices::add) }
            }
            return true
        }
        private fun entry(said: String, change: (Transaction) -> Transaction): Boolean = onEntry(said) { t -> (steps[key(t)] as? Change.Row).let { old -> change(old?.after as? Transaction ?: t).let { n -> if (n == t) null else Change.Row(t, n) } } }

        // ---- one part of the sentence

        fun quoted(s: String): String? = s.firstOrNull { it in QUOTE }?.let { quotes[it - QUOTE.first] }
        private fun plain(s: String) = s.filter { it !in QUOTE }
        private fun written(s: String) = (quoted(s) ?: s).trim(' ', ',', '.', ':', '"', '\'').trim()

        /** The note in a part of the sentence, and what is left of that part without it. */
        private fun noteIn(k: Clause): Pair<String?, String>? {
            val m = NOTE.find(k.q) ?: return null
            val before = k.q.substring(k.rest.first, maxOf(k.rest.first, m.range.first))
            val after = k.q.substring(m.range.last + 1)
            val rawAfter = k.raw.substring(m.range.last + 1)
            val quote = quoted(after)
            if (quote != null) return quote to before + " " + plain(after).replace(Regex("""^\s*(?:to|that says|saying|:|إلى|الى)\s*"""), " ")
            if (k.op == Op.DELETE) return "" to "$before $after"
            Regex("""^\s*(?:to|that says|saying|:|=|إلى|الى)\s*(.+)$""").find(after)?.let { return rawAfter.substring(it.groups[1]!!.range) to before }
            Regex("""^\s+(.+?)\s+(?:to|on|for|على|في)\s+((?:my|the|yesterday|today|last|it|that).*)$""").find(after)?.let { return rawAfter.substring(it.groups[1]!!.range) to before + " " + it.groupValues[2] }
            return rawAfter.trim().ifEmpty { null } to before
        }

        private fun noun(q: String): Noun? = NOUNS.firstOrNull { (_, w) -> w.any { Copilot.hits(q, it, true) } }?.first
        private fun pointsBack(q: String) = words(q).filter { it !in BACK }.isEmpty() || Regex("""^\s*(?:it|that|this|them|its|ها|ه)\b""").containsMatchIn(q)

        /** True when this part was understood, also when it ends in a [problem][problems]. */
        fun read(k: Clause): Boolean {
            val whole = k.q.substring(k.rest)
            if (k.op == Op.LOG || k.op == Op.SPLIT || k.op == Op.ADD && ENTRY_FIRST.containsMatchIn(whole) && figures(plain(whole)).isNotEmpty() && !NOT_ENTRY.containsMatchIn(whole)) return enter(k)
            val note = noteIn(k)
            if (note != null) {
                val (text, target) = note
                if (text == null) { problems += Msg("What should the note say? Put it in quotation marks."); return true }
                return setNote(text, target, k)
            }
            val body = whole
            // Quotation marks are gone here, and what stood in them is back in its place.
            val raw = restored(k.raw.substring(k.rest)); val low = restored(body).lowercase()
            if (tools.read(k.op, if (low.length == raw.length) low else raw, raw)) return true
            return when (k.op) {
                Op.TICK, Op.UNTICK -> tick(body, k.op == Op.TICK)
                Op.RENAME -> rename(k)
                Op.MOVE, Op.SAVE -> saveShare(k, body) || move(k, body)
                Op.ADD, Op.KEEP -> k.op == Op.ADD && into(body) && move(k, body) || create(k, body) || k.op == Op.ADD && figures(plain(body)).isNotEmpty() && (aside(k, body) || enter(k))
                Op.LOG, Op.SPLIT -> enter(k)
                Op.PAY -> figures(plain(body)).isNotEmpty() && enter(k)
                Op.RESET, Op.PAINT, Op.COUNT, Op.ALWAYS, Op.DIVIDE -> false
                Op.DELETE -> delete(body)
                Op.HIDE, Op.SHOW, Op.ON, Op.OFF -> setting(k.op, body)
                Op.PAUSE, Op.RESUME -> bill(body)?.let { b -> edit(b) { if (k.op == Op.RESUME) Renewals.resume(it, r.subscriptions[it.id] ?: SubscriptionInfo(it.id), c.today).first else it.copy(active = false) }; true } ?: false
                Op.NOTE -> false
                Op.SET, Op.UP, Op.DOWN -> setting(k.op, body) || saveShare(k, body) || set(k, body)
            }
        }

        private fun restored(s: String): String = s.map { ch -> if (ch in QUOTE) quotes[ch - QUOTE.first] else "$ch" }.joinToString("")

        /** "Add 20,000 to savings" moves money, it does not spend it. */
        private fun aside(k: Clause, body: String): Boolean = SAVINGS.any { Copilot.hits(body, it) } && move(k, if (TO_OR_IN.containsMatchIn(body)) body else "$body to savings") || goal(body) != null && move(k, body)

        /** "20,000 to my vacation goal": the amount first, then a goal that is there already. */
        private fun into(body: String): Boolean = figures(body).firstOrNull()?.let { f -> body.substring(0, f.start).isBlank() && Regex("""\s(?:to|into|إلى|الى)\s(.+)$""").find(body, f.end - 1)?.let { goal(plain(it.groupValues[1])) } != null } == true

        /** A new entry in the words of the person. The app reads it as in the form; what the ledger knows about the place is added here. */
        private fun enter(k: Clause): Boolean {
            val said = restored(k.raw)
            val m = Regex("""\s+(?:and |with )?(?:a |the )?note:?\s+(.+)$|\s+مع ملاحظة:?\s+(.+)$""", RegexOption.IGNORE_CASE).find(said)
            val text = if (m != null) said.substring(0, m.range.first) else said
            val note = m?.let { (it.groups[1] ?: it.groups[2])?.value }?.trim(' ', '"', '\'', '“', '”', '.').orEmpty()
            val x = parts(text)?.let { (whole, parts) -> entryOf(whole)?.let { e -> e.copy(draft = e.draft.copy(splits = parts.map { (name, v) -> TxSplit(categoryId = category(name.lowercase(), CategoryKind.EXPENSE)?.id, amount = own(e, v)) }).let { d -> d.copy(amount = MoneyMath.sum(d.splits.map { it.amount }), categoryId = null) }) } } ?: entryOf(text) ?: return false
            val d = x.draft
            // "Under Needs" or "in Groceries" says it outright, a visit before says it nearly as well, a guess from the words comes last.
            val named = Regex("""\s(?:under|in|into|category|as|تحت|في)\s+(?:the |my )?(.+)$""", RegexOption.IGNORE_CASE).findAll(text).lastOrNull()?.let { g -> category(g.groupValues[1].lowercase(), if (d.type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE)?.takeIf { c -> names(c.name).any { score(words(g.groupValues[1]), it) >= 100 } } }
            val id = if (d.type == TxType.TRANSFER || d.splits.isNotEmpty()) d.categoryId else named?.id ?: usual(d.payee) ?: d.categoryId
            step("+e${steps.size}", x.copy(draft = d.copy(categoryId = id, note = note.ifEmpty { d.note })), null)
            it = "+e${steps.size - 1}"
            return true
        }
        private fun own(e: Change.Entry, base: Long): Long = c.balances.firstOrNull { it.account.id == e.draft.accountId }?.let { inside(it.account, base) } ?: base

        /** "Split 60,000 at Carrefour into 40,000 groceries and 20,000 household". */
        private fun parts(text: String): Pair<String, List<Pair<String, Long>>>? {
            val cut = Regex("""\s(?:into|as|:|إلى|الى)\s+(?=.*\d)""", RegexOption.IGNORE_CASE).find(text) ?: return null
            val l = text.substring(cut.range.last + 1).split(Regex("""\s(?:and|plus)\s|,(?!\d{3})|،|\sو(?=\d)""", RegexOption.IGNORE_CASE)).mapNotNull { p -> figures(p.lowercase()).firstOrNull()?.let { f -> p.removeRange(f.start, f.end).replace(Regex("""\b(?:for|on|in|iqd|dinars?)\b""", RegexOption.IGNORE_CASE), " ").trim() to f.amount } }.filter { it.first.isNotEmpty() && it.second > 0 }
            return if (l.size < 2) null else text.substring(0, cut.range.first) to l
        }

        private fun setNote(text: String, target: String, k: Clause): Boolean {
            val value = text.trim().take(500)
            // "Change the shortcut to 8,000 with note x" sets both.
            val figure = figures(plain(target)).firstOrNull()
            val said = plain(target)
            val x: Any? = if (pointsBack(said)) it else null
            fun on(x: Any): Boolean {
                when (x) {
                    // What was written down a moment ago in the same sentence.
                    is String -> (steps[x] as? Change.Entry)?.let { e -> steps[x] = e.copy(draft = e.draft.copy(note = value)) } ?: return false
                    is QuickShortcut -> edit(x) { it.copy(note = value, amount = figure?.amount ?: it.amount) }
                    is Transaction -> edit(x) { it.copy(note = value) }
                    is RecurringItem -> edit(x) { it.copy(note = value, amount = it.amount).let { n -> if (figure != null) n.priced(figure.amount) else n } }
                    is ShoppingItem -> edit(x) { it.copy(note = value) }
                    else -> return false
                }
                return true
            }
            if (x != null) return on(x) || true.also { problems += Msg("Only entries, shortcuts, bills and shopping items have a note.") }
            when (noun(said)) {
                Noun.SHORTCUT -> { shortcut(said)?.let { return on(it) }; problems += Msg("I found no shortcut with that name."); return true }
                Noun.BILL -> bill(said)?.let { return on(it) }
                Noun.ITEM -> item(said).firstOrNull()?.let { return on(it) }
                else -> Unit
            }
            if (entry(said) { it.copy(note = value) }) return true
            shortcut(said)?.let { return on(it) }
            if (k.op == Op.ADD && words(said).isEmpty()) c.transactions.firstOrNull()?.let { return on(it) }
            problems += Msg("I found no entry that fits. Say when it was or where, such as: yesterday's coffee.")
            return true
        }

        private fun item(said: String, checked: Boolean? = null): List<ShoppingItem> {
            val open = r.items.filter { it.boughtOn == null && (checked == null || it.checked == checked) }
            return said.split(Regex(""",|\band\b|،|\sو(?=\S)""")).flatMap { part -> best(words(part), open) { it.name } }.distinct()
        }

        private fun tick(body: String, on: Boolean): Boolean {
            val found = item(body, !on)
            if (found.isEmpty()) {
                if (r.items.isEmpty() && noun(body) != Noun.ITEM) return false
                problems += Msg("I found nothing like that on your shopping lists."); return true
            }
            found.forEach { x -> edit(x) { it.copy(checked = on) } }
            return true
        }

        private fun rename(k: Clause): Boolean {
            val cut = splitAt(k) ?: return false
            val name = written(k.raw.substring(cut.last + 1)).take(60)
            val said = plain(k.q.substring(k.rest.first, cut.first))
            if (name.isEmpty()) return false
            return name(noun(said), said, name)
        }

        private fun name(noun: Noun?, said: String, name: String): Boolean {
            val back = if (pointsBack(said)) it else null
            val x: Any = back ?: when (noun) {
                Noun.SHORTCUT -> shortcut(said); Noun.BILL -> bill(said); Noun.GOAL -> goal(said); Noun.DEBT -> debt(said); Noun.ACCOUNT -> account(said); Noun.ITEM -> item(said).firstOrNull(); Noun.CATEGORY -> category(said)
                else -> category(said) ?: shortcut(said) ?: goal(said) ?: bill(said) ?: account(said) ?: debt(said)
            } ?: run { problems += Msg("I found nothing with that name."); return true }
            when (x) {
                is Category -> edit(x) { it.copy(name = name) }; is QuickShortcut -> edit(x) { it.copy(name = name, payee = if (it.payee.isEmpty() || it.payee == it.name) name else it.payee) }; is Goal -> edit(x) { it.copy(name = name) }
                is RecurringItem -> edit(x) { it.copy(name = name) }; is Account -> edit(x) { it.copy(name = name) }; is Debt -> edit(x) { it.copy(name = name) }; is ShoppingItem -> edit(x) { it.copy(name = name) }
                is Transaction -> edit(x) { it.copy(payee = name) }
                else -> return false
            }
            return true
        }

        /** Where the value begins: the last "to" of the part. */
        private fun splitAt(k: Clause): IntRange? = TO.findAll(k.q, k.rest.first).lastOrNull()?.range

        private fun income(): Long = c.safe.input.income.takeIf { it > 0 } ?: c.analytics.averageIncome(c.today)

        private fun move(k: Clause, body: String): Boolean {
            val figure = figures(body).firstOrNull { it.amount > 0 }
            val clean = if (figure != null) body.removeRange(figure.start, figure.end) else body
            val between = Regex("""(?:\bfrom|من)\s+(.+?)\s+(?:in)?(?:to|إلى|الى)\s+(.+)$""").find(clean) ?: Regex("""(?:\b(?:in)?to|إلى|الى)\s+(.+?)\s+(?:from|من)\s+(.+)$""").find(clean)?.let { m -> Regex("(.+)\u0000(.+)").find(m.groupValues[2] + "\u0000" + m.groupValues[1]) }
            if (figure == null || between == null && noun(body) == Noun.ENTRY) {
                // "Move it to Dining Out": the entry gets another category or account.
                val cut = splitAt(k) ?: return false
                val said = k.q.substring(k.rest.first, cut.first)
                val goes = k.q.substring(cut.last + 1)
                val category = category(plain(quoted(goes)?.lowercase() ?: goes))
                val account = if (category == null) account(goes) else null
                if (category == null && account == null) { if (entries(said).isEmpty() && !pointsBack(said)) return false; problems += Msg("I found no category or account called %1.", Arg.Text(written(k.raw.substring(cut.last + 1)))); return true }
                val x = if (pointsBack(said)) it else null
                when (x) {
                    is Transaction -> { edit(x) { t -> placed(t, category, account) }; return true }
                    is QuickShortcut -> { edit(x) { it.copy(categoryId = category?.id ?: it.categoryId, accountId = account?.id ?: it.accountId) }; return true }
                    is RecurringItem -> { edit(x) { it.copy(categoryId = category?.id ?: it.categoryId, accountId = account?.id ?: it.accountId) }; return true }
                    else -> Unit
                }
                // A subcategory finds a new place.
                if (noun(said) == Noun.CATEGORY && category != null) category(said)?.takeIf { it.id != category.id }?.let { x2 -> edit(x2) { it.copy(parentId = category.parentId ?: category.id) }; return true }
                if (noun(said) == Noun.SHORTCUT) shortcut(said)?.let { x2 -> edit(x2) { it.copy(categoryId = category?.id ?: it.categoryId, accountId = account?.id ?: it.accountId) }; return true }
                return entry(said) { t -> placed(t, category, account) }
            }
            val amount = figure.amount
            val from = between?.groupValues?.get(1)
            val to = between?.groupValues?.get(2) ?: TO_OR_IN.findAll(clean).lastOrNull()?.let { clean.substring(it.range.last + 1) } ?: return false
            val aside = SAVINGS.any { Copilot.hits(to, it) }
            val account = from?.let { account(it) }
            val source = if (from == null || account != null && score(words(from), account.name) >= ENOUGH) null else category(from, CategoryKind.EXPENSE)
            if (source != null) {
                val goal = goal(to)
                val target = if (goal != null) null else category(to, CategoryKind.EXPENSE)?.takeIf { it.id != source.id }
                if (goal == null && target == null && !aside) { problems += Msg("I found no category or goal to move it to."); return true }
                val left = limitNow(source)
                if (left <= 0) { problems += Msg("%1 has no monthly limit to take it from.", Arg.Term(source.name)); return true }
                if (left < amount) { problems += Msg("The limit of %1 is only %2.", Arg.Term(source.name), Arg.Money(left)); return true }
                limit(source, left - amount)
                // Into a goal it counts as saved, so the plan for savings grows by it.
                if (target != null) limit(target, limitNow(target) + amount) else limit(null, limitNow(null) + amount)
                return true
            }
            val giver = account ?: spending() ?: return false
            val goal = goal(to)
            val taker = if (goal != null) null else account(to)?.takeIf { it.id != giver.id } ?: if (aside) c.balances.map { it.account }.firstOrNull { it.savings && !it.archived && it.id != giver.id } else null
            if (goal == null && taker == null) { if (from == null && !aside) return false; problems += Msg("I found no account or goal called %1.", Arg.Text(to.trim())); return true }
            val own = inside(giver, amount)
            steps["m${steps.size}"] = Change.Move(giver, taker, goal, own)
            return true
        }

        private fun placed(t: Transaction, category: Category?, account: Account?): Transaction =
            if (t.type == TxType.TRANSFER || t.type == TxType.ADJUSTMENT || t.splits.isNotEmpty() && category != null) t.also { problems += Msg("An entry that is split has to be changed in its form.").takeIf { _ -> t.splits.isNotEmpty() } ?: Msg("Transfers and corrections are changed in their own form. Here I can only change their note.") } else t.copy(categoryId = category?.id ?: t.categoryId, accountId = account?.takeIf { it.currency == t.currency }?.id ?: t.accountId)

        /** The account money usually leaves from. */
        override fun spending(): Account? {
            val open = c.balances.map { it.account }.filter { !it.archived && !it.savings && it.type.liquid }
            return c.transactions.firstOrNull { t -> t.type == TxType.EXPENSE && open.any { it.id == t.accountId } }?.let { t -> open.first { it.id == t.accountId } } ?: open.firstOrNull()
        }
        /** An amount of the main currency in the currency of [a]. */
        override fun inside(a: Account, base: Long): Long { val one = c.toBase(a.id, UNIT); return if (a.currency == c.currency || one <= 0) base else MoneyMath.mulDiv(base, UNIT, one) }

        /**
         * "Set my savings goal to 15%" and "save 15% of my income every month" set the monthly goal. "Save 10% of my salary"
         * without a rhythm moves that much into savings once.
         */
        private fun saveShare(k: Clause, body: String): Boolean {
            val share = PERCENT.find(body)?.let(::hundredths) ?: return false
            if (share !in 1..MoneyMath.BPS || figures(body).isNotEmpty() || Regex("""\bby\b|بمقدار|بنسبة""").containsMatchIn(body)) return false
            val aside = SAVINGS.any { Copilot.hits(body, it) }
            val said = plain(body.replace(PERCENT, " "))
            if (k.op != Op.SAVE && (!aside || goal(said) != null || category(said, CategoryKind.EXPENSE)?.let { x -> x.id != saving()?.id && SAVINGS.none { Copilot.hits(x.name.lowercase(), it) } } == true)) return false
            if (k.op == Op.SAVE && !aside && WAGES.none { Copilot.hits(body, it, true) }) return false
            val income = income()
            if (income <= 0) { problems += Msg("To work out a share I need an income. Add your salary first."); return true }
            val amount = MoneyMath.percentOf(income, share)
            if (k.op != Op.SAVE || MONTHLY.any { Copilot.hits(body, it, true) }) { limit(null, amount, share); return true }
            val giver = spending() ?: return false
            val taker = c.balances.map { it.account }.firstOrNull { it.savings && !it.archived && it.id != giver.id }
            if (taker == null) { limit(null, amount, share); return true }
            steps["m${steps.size}"] = Change.Move(giver, taker, null, inside(giver, amount))
            return true
        }

        private fun delete(body: String): Boolean {
            val said = plain(body)
            (if (pointsBack(said)) it else null)?.let { drop(it); return true }
            when (noun(said)) {
                Noun.LIMIT -> category(said, CategoryKind.EXPENSE)?.let { x -> if (limitOf(x) == 0L) problems += Msg("%1 has no monthly limit.", Arg.Term(x.name)) else limit(x, 0); return true }
                Noun.SHORTCUT -> { shortcut(said)?.let(::drop) ?: run { problems += Msg("I found no shortcut with that name.") }; return true }
                Noun.BILL -> bill(said)?.let { drop(it); return true }
                Noun.CATEGORY -> category(said)?.let { drop(it); return true }
                Noun.GOAL -> goal(said)?.let { drop(it); return true }
                Noun.DEBT -> debt(said)?.let { drop(it); return true }
                Noun.ACCOUNT -> account(said)?.let { drop(it); return true }
                Noun.ITEM -> item(said).let { l -> l.forEach(::drop); if (l.isNotEmpty()) return true }
                Noun.ENTRY -> if (onEntry(said) { t -> Change.Row(t, null) }) return true
                null -> {
                    if (book.rangeSaid(said) || NEWEST.any { Copilot.hits(said, it, true) }) { if (onEntry(said) { t -> Change.Row(t, null) }) return true }
                    (shortcut(said) ?: bill(said) ?: goal(said) ?: item(said).firstOrNull())?.let { drop(it); return true }
                    return false
                }
            }
            problems += Msg("I found nothing with that name.")
            return true
        }

        private fun setting(op: Op, body: String): Boolean {
            if (op == Op.RESET || op == Op.PAINT) return false
            fun put(key: AppSetting, value: String): Boolean { steps["x$key"] = Change.Setting(key, r.settings[key].orEmpty(), value); return true }
            fun has(vararg w: String) = w.any { Copilot.hits(body, it, true) }
            if (has("lock", "pin", "password", "passcode", "fingerprint", "قفل", "كلمة المرور") && noun(body) == null) { problems += Msg(LOCKS); return true }
            val theme = has("theme", "mode", "appearance", "المظهر", "الوضع") || has("dark", "داكن") && op == Op.ON
            if (theme) when {
                has("oled", "black", "أسود") -> return put(AppSetting.THEME, "OLED")
                has("dark", "داكن") -> return put(AppSetting.THEME, if (op == Op.OFF) "LIGHT" else "DARK")
                has("light", "فاتح") -> return put(AppSetting.THEME, if (op == Op.OFF) "DARK" else "LIGHT")
                has("system", "automatic", "النظام") -> return put(AppSetting.THEME, "SYSTEM")
            }
            // "Show my balance" asks for the figure as long as nothing is hidden.
            if (op == Op.SHOW && has("balance", "balances", "amounts", "الأرصدة", "المبالغ") && r.settings[AppSetting.HIDE_BALANCES] != "true") return false
            if (has("balances", "balance", "amounts", "الأرصدة", "المبالغ") && (op == Op.HIDE || op == Op.SHOW || has("hide", "hidden", "إخفاء"))) return put(AppSetting.HIDE_BALANCES, "${op == Op.HIDE || op != Op.SHOW && op != Op.OFF}")
            if (has("simple mode", "الوضع البسيط")) return put(AppSetting.SIMPLE, "${op != Op.OFF && op != Op.HIDE}")
            if (has("compact", "مضغوط") && !has("widget")) return put(AppSetting.COMPACT, "${op != Op.OFF}")
            if (has("eastern digits", "eastern arabic digits", "arabic digits", "arabic numbers", "الأرقام العربية")) return put(AppSetting.DIGITS, "${op != Op.OFF && op != Op.HIDE}")
            if (has("language", "اللغة")) { if (has("arabic", "العربية")) return put(AppSetting.LANGUAGE, "ar"); if (has("english", "الإنجليزية")) return put(AppSetting.LANGUAGE, "en") }
            if (has("summary", "digest", "الملخص")) when {
                op == Op.OFF || has("off") -> return put(AppSetting.SUMMARY, "OFF")
                has("daily", "every day", "يومي") -> return put(AppSetting.SUMMARY, "DAILY")
                has("weekly", "every week", "أسبوعي") || op == Op.ON -> return put(AppSetting.SUMMARY, "WEEKLY")
            }
            return false
        }

        private fun set(k: Clause, body: String): Boolean {
            val cut = splitAt(k)
            val left = if (cut != null) k.q.substring(k.rest.first, cut.first) else body
            val right = if (cut != null) k.q.substring(cut.last + 1) else body
            val share = PERCENT.find(right)?.let(::hundredths)
            val figure = if (share != null) null else figures(right).firstOrNull()
            val by = Regex("""\bby\b|بمقدار|بنسبة""").containsMatchIn(body)
            fun next(old: Long): Long? = when {
                share != null && by -> MoneyMath.percentOf(old, share).let { if (k.op == Op.DOWN) old - it else old + it }
                figure != null && by -> if (k.op == Op.DOWN) old - figure.amount else old + figure.amount
                figure != null -> figure.amount
                else -> null
            }
            val target = plain(if (cut == null && figure != null) body.removeRange(figure.start, figure.end) else if (cut == null) body.replace(PERCENT, " ") else left)
            val noun = noun(target)
            val back = if (pointsBack(target)) it else null
            val value = written(if (cut != null) k.raw.substring(cut.last + 1) else "")
            val percentOrFigure = share != null || figure != null

            // Whatever a sentence ago was about comes first, then what the sentence calls it, then names alone.
            val x: Any? = back ?: when (noun) {
                Noun.SHORTCUT -> shortcut(target) ?: return true.also { problems += Msg("I found no shortcut with that name.") }
                Noun.LIMIT -> category(target, CategoryKind.EXPENSE)
                Noun.BILL -> bill(target) ?: return true.also { problems += Msg("I found no bill with that name.") }
                Noun.GOAL -> goal(target) ?: return true.also { problems += Msg("I found no goal with that name.") }
                Noun.DEBT -> debt(target) ?: return true.also { problems += Msg("I found no debt with that name.") }
                Noun.ACCOUNT -> account(target) ?: return true.also { problems += Msg("I found no account with that name.") }
                Noun.CATEGORY -> category(target) ?: return true.also { problems += Msg("I found no category with that name.") }
                Noun.ITEM -> item(target).firstOrNull()
                Noun.ENTRY -> null
                null -> if (book.rangeSaid(target) || NEWEST.any { Copilot.hits(target, it, true) }) null else shortcut(target)?.takeIf { figure != null } ?: bill(target)?.takeIf { figure != null } ?: goal(target)?.takeIf { figure != null } ?: category(target, CategoryKind.EXPENSE)?.takeIf { percentOrFigure }
            }
            if (noun == Noun.LIMIT && back == null || x is Category && percentOrFigure) {
                val category = x as? Category
                if (category == null && SAVINGS.none { Copilot.hits(target, it) }) { problems += Msg("I found no category with that name."); return true }
                if (share != null && !by) {
                    val income = income()
                    if (income <= 0) { problems += Msg("To work out a share I need an income. Add your salary first."); return true }
                    limit(category, MoneyMath.percentOf(income, share), share); return true
                }
                limit(category, next(limitNow(category)) ?: return true.also { problems += Msg("How much should the limit be? Say an amount or a share, such as 18%.") }); return true
            }
            when (x) {
                is QuickShortcut -> {
                    val v = next(x.amount ?: 0)
                    if (v != null) edit(x) { it.copy(amount = maxOf(1L, v)) } else return field(x, left, right, value)
                    return true
                }
                is RecurringItem -> {
                    val v = next(x.amount)
                    val day = day(right)
                    if (Copilot.hits(target, "date", true) && day != null || v == null && day != null) (if (day!! < c.today) day.plusMonths(12).takeIf { MONTHS.any { m -> m.take(3) in right } } ?: day.plusMonths(1) else day).let { on -> edit(x) { it.copy(nextDate = on, recurrence = it.recurrence.copy(anchor = on)) } }
                    else if (v != null) edit(x) { it.priced(maxOf(1L, v)) } else return field(x, left, right, value)
                    return true
                }
                is Goal -> { val v = next(if (MONTHLY.any { Copilot.hits(target, it, true) }) x.monthly else x.target) ?: return field(x, left, right, value); edit(x) { if (MONTHLY.any { w -> Copilot.hits(target, w, true) }) it.copy(monthly = maxOf(0L, v)) else it.copy(target = maxOf(1L, v), foreign = null) }; return true }
                is Debt -> { if (x.accountId != null) { problems += Msg("This debt follows the balance of an account. Change that balance instead."); return true }; val v = next(if (Copilot.hits(target, "minimum") || MONTHLY.any { Copilot.hits(target, it, true) }) x.minimum else x.balance) ?: return field(x, left, right, value); edit(x) { if (Copilot.hits(target, "minimum") || MONTHLY.any { w -> Copilot.hits(target, w, true) }) it.copy(minimum = maxOf(0L, v)) else it.copy(balance = maxOf(0L, v)) }; return true }
                is Account -> { val v = figure ?: return field(x, left, right, value); val b = c.balances.first { it.account.id == x.id }; steps["b${x.id}"] = Change.Balance(x, b.current, inside(x, v.amount)); return true }
                is ShoppingItem -> { val v = next(x.price ?: 0) ?: return field(x, left, right, value); edit(x) { it.copy(price = maxOf(0L, v)) }; return true }
                is Category -> return field(x, left, right, value)
                is Transaction -> { if (!change(x, target, right, value, ::next)) return false; return true }
                else -> Unit
            }
            // What is left is about an entry.
            if (noun != Noun.ENTRY && !book.rangeSaid(target) && NEWEST.none { Copilot.hits(target, it, true) } && !percentOrFigure && category(right) == null) return false
            var understood = true
            val found = onEntry(target.replace(FIELD, " ")) { t ->
                val before = steps[key(t)]
                it = t
                if (!change(t, target, right, value, ::next)) understood = false
                val made = steps[key(t)]
                if (before == null) steps.remove(key(t)) else steps[key(t)] = before
                made
            }
            if (!found) { if (noun != Noun.ENTRY && !book.rangeSaid(target)) return false; problems += Msg("I found no entry that fits. Say when it was or where, such as: yesterday's coffee.") }
            else if (!understood) problems += Msg("I did not understand what should change. Try: change yesterday's coffee to 4,000.")
            return true
        }

        /** The amount, category, account, day or name of an entry. */
        private fun change(t: Transaction, target: String, right: String, value: String, next: (Long) -> Long?): Boolean {
            val sign = if (t.amount < 0) -1 else 1
            val day = day(right)
            val named = Regex("""\b(?:shop|payee|name|merchant|place|title)\b|المتجر|الاسم""").containsMatchIn(target)
            val v = next(MoneyMath.abs(t.baseAmount))
            if (t.type == TxType.TRANSFER || t.type == TxType.ADJUSTMENT) { problems += Msg("Transfers and corrections are changed in their own form. Here I can only change their note."); return true }
            when {
                named && value.isNotEmpty() -> edit(t) { it.copy(payee = value.take(120)) }
                Copilot.hits(target, "date", true) || day != null && v == null -> {
                    val on = day ?: return false
                    edit(t) { it.copy(date = on, utcMillis = it.utcMillis + (on.epochDay - it.date.epochDay) * DAY) }
                }
                v != null && t.type != TxType.ADJUSTMENT -> {
                    val own = if (t.currency == t.baseCurrency) v else MoneyMath.mulDiv(v, MoneyMath.abs(t.amount), maxOf(1L, MoneyMath.abs(t.baseAmount)))
                    if (own <= 0) return false
                    if (t.splits.isNotEmpty()) { problems += Msg("An entry that is split has to be changed in its form."); return true }
                    edit(t) { it.copy(amount = sign * own, baseAmount = sign * v) }
                }
                else -> {
                    val kind = if (t.type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
                    val category = if (Copilot.hits(target, "account", true)) null else category(value.lowercase().ifEmpty { right }, kind)
                    val account = if (category == null) account(right)?.takeIf { it.currency == t.currency } else null
                    if (category == null && account == null) return false
                    if (category != null && t.splits.isNotEmpty()) { problems += Msg("An entry that is split has to be changed in its form."); return true }
                    edit(t) { placed(it, category, account) }
                }
            }
            return true
        }

        /** "Change the category of my coffee shortcut to Food", "change the name of ... to ...". */
        private fun field(x: Any, left: String, right: String, value: String): Boolean {
            val category = category(value.lowercase().ifEmpty { right })
            val account = account(right)
            when {
                Copilot.hits(left, "name", true) && value.isNotEmpty() -> { this.it = x; return name(null, "it", value) }
                x is QuickShortcut && category != null -> edit(x) { it.copy(categoryId = category.id) }
                x is QuickShortcut && account != null -> edit(x) { it.copy(accountId = account.id, currency = account.currency) }
                x is RecurringItem && category != null -> edit(x) { it.copy(categoryId = category.id) }
                x is RecurringItem && account != null -> edit(x) { it.copy(accountId = account.id) }
                x is Category && BUCKETS.any { (w, _) -> w.any { Copilot.hits(right, it, true) } } -> edit(x) { it.copy(bucket = BUCKETS.first { (w, _) -> w.any { s -> Copilot.hits(right, s, true) } }.second) }
                x is Goal && day(right) != null -> edit(x) { it.copy(due = day(right)) }
                else -> { problems += Msg("I did not understand what should change. Try: change yesterday's coffee to 4,000."); return true }
            }
            return true
        }

        /** A single day: yesterday, 5 December, the 12th, 2026-12-05. */
        private fun day(q: String): CalendarDate? {
            Regex("""\b(\d{4}-\d{2}-\d{2})\b""").find(q)?.let { return runCatching { CalendarDate.parse(it.groupValues[1]) }.getOrNull() }
            if (listOf("today", "اليوم").any { Copilot.hits(q, it, true) }) return c.today
            if (listOf("yesterday", "أمس").any { Copilot.hits(q, it, true) }) return c.today.plusDays(-1)
            if (listOf("tomorrow", "غدا", "غدًا").any { Copilot.hits(q, it, true) }) return c.today.plusDays(1)
            val month = MONTHS.indexOfFirst { m -> Regex("\\b(?:$m|${m.take(3)})\\b").containsMatchIn(q) }
            if (month >= 0) return Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\b""").find(q)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..31 }?.let { d -> CalendarDate.of(c.today.year, month + 1, 1).withDayClamped(d) }
            return Regex("""\bthe\s+(\d{1,2})(?:st|nd|rd|th)\b|\b(\d{1,2})(?:st|nd|rd|th)\b""").find(q)?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toInt() }?.takeIf { it in 1..31 }?.let { c.today.withDayClamped(it) }
        }

        private fun create(k: Clause, body: String): Boolean {
            val noun = noun(body) ?: if (r.lists.any { l -> Copilot.hits(body, l.name.lowercase(), true) } && TO_OR_IN.containsMatchIn(body)) Noun.ITEM else return false
            val figure = figures(body).firstOrNull { it.amount > 0 }
            val hasFrequency = FREQUENCIES.firstOrNull { (w, _) -> w.any { Copilot.hits(body, it, true) } }
            // The name is what stands in quotation marks, or what is left once everything known is taken away.
            fun title(): String {
                quoted(body)?.let { return it.trim().take(60) }
                val raw = k.raw.substring(k.rest)
                var end = figure?.start ?: raw.length
                Regex("""\s(?:for|in|under|from|with|of|on|every|by|at|في|تحت|من|إلى|الى|بمبلغ)\s""").findAll(body).firstOrNull { it.range.first > (NAMED.find(body)?.range?.last ?: 0) }?.let { end = minOf(end, it.range.first) }
                val from = NAMED.find(body)?.range?.last?.plus(1) ?: 0
                val own = if (from < end) raw.substring(from, end) else if (figure != null) raw.substring(figure.end) else ""
                return own.split(' ').filter { w -> w.isNotBlank() && w.lowercase().trim(',', ':') !in FILLER && FREQUENCIES.none { (f, _) -> w.lowercase() in f } }.joinToString(" ").trim(' ', ',', ':').take(60)
            }
            val place = Regex("""\s(?:for|in|under|as|في|تحت)\s+(.+)$""").find(plain(body))?.groupValues?.get(1)
            fun need(): Boolean { problems += Msg("Say a name and an amount, such as: add a shortcut Noori Food 7,000 for Food."); return true }
            when (noun) {
                Noun.LIMIT -> {
                    val category = category(plain(body), CategoryKind.EXPENSE) ?: return true.also { problems += Msg("I found no category with that name.") }
                    val share = PERCENT.find(body)?.groupValues?.get(1)?.substringBefore('.')?.toLong()?.times(100)
                    if (share != null && income() > 0) limit(category, MoneyMath.percentOf(income(), share), share) else limit(category, figure?.amount ?: return need())
                }
                Noun.SHORTCUT -> {
                    val name = title().ifEmpty { return need() }
                    val account = Regex("""\bfrom\s+(.+?)(?:\s+(?:for|in|under)\b|$)""").find(plain(body))?.let { account(it.groupValues[1]) } ?: spending()
                    add(QuickShortcut(name = name, type = TxType.EXPENSE, amount = figure?.amount?.let { a -> account?.let { inside(it, a) } ?: a }, accountId = account?.id, categoryId = place?.let { category(it, CategoryKind.EXPENSE) }?.id ?: usual(name), payee = name, currency = account?.currency ?: c.currency))
                }
                Noun.CATEGORY -> {
                    val name = title().ifEmpty { return need() }
                    val parent = Regex("""\b(?:under|in|inside)\s+(.+)$|(?:تحت|في)\s+(.+)$""").find(plain(body))?.let { m -> category(m.groupValues[1].ifEmpty { m.groupValues[2] }) }
                    if (c.categories.any { it.name.equals(name, true) && it.parentId == (parent?.parentId ?: parent?.id) }) { problems += Msg("There is already a category called %1.", Arg.Text(name)); return true }
                    val top = parent?.let { p -> if (p.parentId == null) p else c.categories.first { it.id == p.parentId } }
                    add(Category(parentId = top?.id, name = name, kind = if (Copilot.hits(body, "income", true)) CategoryKind.INCOME else top?.kind ?: CategoryKind.EXPENSE, bucket = top?.bucket ?: Bucket.WANTS, icon = top?.icon ?: "category", color = top?.color ?: 0, sortOrder = c.categories.size))
                }
                Noun.GOAL -> add(Goal(name = title().ifEmpty { return need() }, kind = GoalKind.SAVINGS, target = figure?.amount ?: return need(), due = Regex("""\bby\s+(.+)$""").find(body)?.let { m -> day(m.groupValues[1]) ?: MONTHS.indexOfFirst { it in m.groupValues[1] }.takeIf { it >= 0 }?.let { i -> CalendarDate.of(c.today.year + if (i + 1 < c.today.month) 1 else 0, i + 1, 1) } }))
                Noun.DEBT -> add(Debt(name = title().ifEmpty { return need() }, balance = figure?.amount ?: return need(), aprBps = 0, minimum = 0))
                Noun.BILL -> {
                    val name = title().ifEmpty { return need() }
                    val account = spending() ?: return false
                    val said = day(body)
                    val next = (said ?: c.today).let { d -> if (d < c.today) d.plusMonths(1) else d }
                    val (frequency, interval) = hasFrequency?.second ?: (Frequency.MONTHLY to 1)
                    add(RecurringItem(name = name, type = TxType.EXPENSE, amount = inside(account, figure?.amount ?: return need()), accountId = account.id, categoryId = place?.let { category(it, CategoryKind.EXPENSE) }?.id ?: usual(name), recurrence = Recurrence(frequency, interval, next), nextDate = next, subscription = Copilot.hits(body, "subscription"), foreign = figure.own?.takeIf { it.currency != account.currency }))
                }
                Noun.ITEM -> {
                    val list = best(words(body), r.lists.filter { !it.archived }) { it.name }.firstOrNull() ?: r.lists.firstOrNull { !it.archived } ?: return false
                    val cut = TO_OR_IN.findAll(body).lastOrNull()?.range?.first ?: body.length
                    val things = (quoted(body) ?: k.raw.substring(k.rest).take(cut)).split(Regex(""",|\band\b|،|\sو(?=\S)""")).map { it.trim(' ', '.') }.filter { it.length > 1 && it.lowercase() !in NOISE }
                    if (things.isEmpty()) return false
                    things.forEach { add(ShoppingItem(listId = list.id, name = it.take(60))) }
                }
                Noun.ACCOUNT -> {
                    val name = title().ifEmpty { return need() }
                    val type = TYPES.firstOrNull { (w, _) -> w.any { Copilot.hits(body, it, true) } }?.second ?: AccountType.BANK
                    add(Account(name = name, type = type, currency = c.currency, openingBalance = figure?.amount ?: 0, sortOrder = c.balances.size))
                }
                Noun.ENTRY -> return false
            }
            return true
        }

        /** The category something was booked under last time. */
        private fun usual(name: String): Long? = if (name.isBlank()) null else c.transactions.firstOrNull { it.payee.equals(name, true) && it.categoryId != null }?.categoryId
    }

    /**
     * Null when [text] asks for nothing to be changed. [figures] finds the amounts in a text and gives them in the main currency.
     * [last] is what the request before was about.
     */
    fun read(text: String, c: FinanceContext, r: Records, last: Any? = null, figures: (String) -> List<Figure>, entries: (String) -> Change.Entry? = { null }): Plan? {
        val desk = Reader(c, r, figures, emptyList(), last, entries)
        fun one(x: Change) = Plan(listOf(x), emptyList(), emptyList(), (x as? Change.Row)?.any ?: (x as? Change.Loan)?.debt)
        val said = text.trim().take(300)
        DebtWords.repay(said, c, r.lent, figures, desk::account, desk.spending())?.let { return one(it) }
        DebtWords.read(said, c, figures, { book.shownName(it) }, desk::account)?.let { return one(it) }
        RuleWords.rule(said) { desk.category(it.lowercase(), null) }?.let { return one(Change.Row(null, it)) }
        RuleWords.repeated(said, c, figures, desk.spending(), desk::account, { desk.category(it, CategoryKind.EXPENSE) }, desk::inside)?.let { return one(Change.Row(null, it)) }
        AssistantTools.debtOf(text.trim().take(300), c, figures)?.let { return Plan(listOf(Change.Row(null, it)), emptyList(), emptyList(), it) }
        val quotes = ArrayList<String>()
        val plain = QUOTED.replace(text.trim().take(600)) { m -> if (quotes.size == QUOTE.count()) return@replace m.value; quotes += m.groupValues.drop(1).first { it.isNotEmpty() }; "${QUOTE.first + quotes.size - 1}" }
        val low = plain.lowercase().let { if (it.length == plain.length) it else plain }
        // "Make me an installment" is "add an installment"; "make my rent 500,000" is a change.
        MAKE.find(low)?.let { m -> return read(text.trim().let { t -> if (t.length == low.length) t.substring(0, m.range.first) + "add " + t.substring(m.range.last + 1) else "add " + t.substringAfter(' ') }, c, r, last, figures, entries) }
        val start = POLITE.find(low)?.range?.last?.plus(1) ?: 0
        val cuts = AND.findAll(low, start).toList()
        val bounds = (listOf(start) + cuts.map { it.range.last + 1 }).zip(cuts.map { it.range.first } + low.length)
        val parts = bounds.mapNotNull { (a, b) -> if (a >= b) null else a to b }
        if (parts.isEmpty() || op(low.substring(parts[0].first)) == null) return null
        val reader = Reader(c, r, figures, quotes, last, entries)
        var understood = false
        for ((a, b) in parts) {
            val q = low.substring(a, b).trimEnd(' ', '?', '!', '.', '؟')
            val (op, length) = op(q) ?: continue
            val ok = reader.read(Clause(q, plain.substring(a, a + q.length), op, length until q.length))
            if (ok) understood = true
            // A first part that means nothing here is a question for somebody else.
            else if (!understood && parts.size == 1) return null
            else reader.problems += Msg("I did not understand this part: %1", Arg.Text(plain.substring(a, b).trim().map { ch -> if (ch in QUOTE) "“${quotes[ch - QUOTE.first]}”" else "$ch" }.joinToString("")))
        }
        if (!understood) return null
        return Plan(reader.steps.values.toList(), reader.problems, reader.choices, reader.it)
    }

    private fun op(q: String): Pair<Op, Int>? = OPS.firstNotNullOfOrNull { (op, w) -> w.firstOrNull { q.startsWith(it) && q.getOrNull(it.length)?.isLetter() != true }?.let { op to it.length } }

    /** What was asked for in plain words and can be taken back is done at once. Deleting, changes in bulk and anything unclear are shown first. */
    fun direct(p: Plan): Boolean = p.changes.isNotEmpty() && p.problems.isEmpty() && p.choices.isEmpty() && p.changes.none { it is Change.Row && it.after == null } && p.changes.count { it is Change.Row && it.before != null } <= FEW

    /** The plan as an answer: what would change, what is unclear, and one button for all of it. */
    fun answer(p: Plan, c: FinanceContext, app: AppState? = null): CopilotAnswer {
        val places = app?.places.orEmpty().associate { it.id to it.name }
        val messages = ArrayList<Msg>()
        if (direct(p)) messages += Msg("Here is what I changed. One tap takes it back.")
        else if (p.changes.isNotEmpty()) messages += Msg("This is what would change. Nothing happens before you tap Apply.")
        else if (p.choices.isNotEmpty()) messages += Msg("Several entries fit. Which one do you mean?")
        messages += p.problems
        val proposals = ArrayList<ActionProposal>()
        if (p.changes.isNotEmpty()) proposals += ActionProposal.Apply(Msg("Apply"), p.changes, p.changes.flatMap { Changes.diff(it, c, places) })
        p.choices.forEach { x -> ((x as Change.Row).before as Transaction).let { t -> proposals += ActionProposal.Apply(Msg("%1 · %2 · %3", Changes.title(t, c), Arg.Money(MoneyMath.abs(t.amount), t.currency), Arg.Day(t.date)), listOf(x), Changes.diff(x, c)) } }
        if (p.problems.any { it.key == LOCKS }) proposals += ActionProposal.Open(Msg("Open %1", Arg.Term("Settings")), "settings")
        return CopilotAnswer(messages, proposals = proposals)
    }

    companion object {
        const val LOCKS = "For your safety, locks and passwords are only changed in Settings."
        private const val ENOUGH = 40
        private const val MANY = 200
        /** More changed records than these are a change in bulk. */
        private const val FEW = 4
        private val ENTRY_FIRST = Regex("""^\s*(?:(?:a|an|new|my|this|another|the)\s+)*(?:expense|income|entry|transaction|purchase|spending|payment|salary|refund)\b|\b(?:expense|income)\b|^\s*(?:مصروف|دخل|راتب|قيد|عملية)""")
        private val NOT_ENTRY = Regex("""\b(?:limit|budget|categor(?:y|ies)|shortcut|goal|rule|group|to my last|to the last|note to)\b|حد|فئة|اختصار|هدف""")
        private const val UNIT = 1_000_000L
        private const val DAY = 86_400_000L
        private val QUOTE = '\uE000'..'\uE00F'
        private val QUOTED = Regex("(?:(?<=[\\s(])|^)(?:\"([^\"]+)\"|“([^”]+)”|«([^»]+)»|„([^“]+)“|[‘']([^’']+(?:['’](?![\\s.,)!?]|$)[^’']*)*)['’])(?=[\\s.,;:)!?]|$)")
        private val POLITE = Regex("""^(?:(?:please|pls|hey|ok|okay|now|mizan|could you|can you|would you|will you|i want you to|i want to|i would like to|i'd like to|let's|just|go ahead and|من فضلك|رجاء|رجاءً|أريد أن|هل يمكنك)[\s,]+)+""")
        private val MAKE = Regex("""^(?:please |can you |could you |i want you to |i want to )*(?:make|set up|setup|open|give|build|track|register|record)(?: (?:me|us|for me))?(?= (?:an? |another |new )*(?:[\p{L}]+ )?(?:installments?|instal?ment plan|subscription|bill|rule|goal|savings goal|category|shortcut|savings circle|circle|shopping list)\b) """)
        private val OPS: List<Pair<Op, List<String>>> = listOf(
            Op.UNTICK to listOf("untick", "uncheck", "un-check", "ألغ التأشير"), Op.TICK to listOf("check off", "tick off", "cross off", "tick", "cross out", "mark", "اشطب", "أشر على", "علّم على"),
            Op.LOG to listOf("log", "record", "i spent", "spent", "i paid for", "i paid", "paid", "i bought", "bought", "i received", "received", "i got paid", "i got", "i earned", "earned", "صرفت", "دفعت", "اشتريت", "استلمت", "سجل", "سجّل"), Op.COUNT to listOf("i counted", "counted", "count", "عديت", "عدّ"),
            Op.PAY to listOf("pay", "ادفع", "سدد"), Op.ALWAYS to listOf("always", "دائما", "دائمًا"), Op.RESET to listOf("reset", "restore the default", "restore default"), Op.PAINT to listOf("paint", "color", "colour", "لوّن", "لون"), Op.DIVIDE to listOf("divide", "قسم", "قسّم"), Op.SPLIT to listOf("split"),
            Op.RENAME to listOf("rename", "أعد تسمية", "اعد تسمية", "سمّ", "سم"), Op.PAUSE to listOf("pause", "أوقف مؤقتا", "أوقف مؤقتًا"), Op.RESUME to listOf("resume", "reactivate", "unpause", "restart", "activate", "استأنف"),
            Op.ON to listOf("turn on", "switch on", "enable", "شغّل", "شغل", "فعّل", "فعل"), Op.OFF to listOf("turn off", "switch off", "disable", "أطفئ", "عطّل", "عطل"),
            Op.UP to listOf("raise", "increase", "ارفع", "زد", "زِد"), Op.DOWN to listOf("lower", "reduce", "decrease", "cut", "خفض", "خفّض", "قلل", "قلّل"),
            Op.MOVE to listOf("move", "transfer", "shift", "recategorize", "انقل", "حوّل", "حول"), Op.SAVE to listOf("put", "place", "deposit", "save", "set aside", "ادخر", "أودع", "ضع"),
            Op.DELETE to listOf("delete", "remove", "erase", "trash", "cancel", "احذف", "امسح", "أزل", "ألغ"),
            Op.ADD to listOf("add", "create", "new", "start", "insert", "أضف", "اضف", "أنشئ", "انشئ"), Op.KEEP to listOf("pin", "ثبّت", "ثبت"), Op.HIDE to listOf("hide", "أخف", "اخف", "أخفِ"), Op.SHOW to listOf("unhide", "show", "bring back", "restore", "get back", "display", "أظهر", "اظهر", "أعد", "أرجع", "رجع", "أظهر الأرصدة", "أظهر المبالغ"),
            Op.NOTE to listOf("note"), Op.SET to listOf("change", "edit", "update", "set", "make", "correct", "fix", "adjust", "switch", "replace", "swap", "use", "apply", "turn", "غيّر", "غير", "عدّل", "عدل", "اجعل", "حدّد", "حدد", "صحّح", "صحح"),
        )
        /** A new part begins only where a verb follows, so "phone and internet" stays together. */
        private val AND = Regex("""(?:\s*[,;،]\s*|\.\s+|\s+)(?:(?:and then|and also|and|then|also|or|ثم)\s+(?=(?:${OPS.flatMap { it.second }.joinToString("|") { Regex.escape(it) }})\s)|و(?=(?:${OPS.flatMap { it.second }.filter { it[0] > '\u0600' }.joinToString("|") { Regex.escape(it) }})\s))|\s*[,;،]\s*(?=(?:${OPS.flatMap { it.second }.joinToString("|") { Regex.escape(it) }})\s)""")
        private val NOTE = Regex("""\b(?:(?:the|a|its|their|with|that|new)\s+)*notes?\b|(?:ال)?ملاحظة|(?:ال)?ملاحظه""")
        private val TO = Regex("""(?:^|\s)(?:to|as|=|إلى|الى)(?=\s)""")
        private val TO_OR_IN = Regex("""(?:^|\s)(?:into|to|in|on|onto|إلى|الى|في)(?=\s)""")
        internal fun hundredths(m: MatchResult): Long = m.groupValues[1].replace(',', '.').split('.').let { p -> p[0].toLong() * 100 + (p.getOrNull(1)?.take(2)?.padEnd(2, '0')?.toLong() ?: 0) }
        private val WAGES = listOf("income", "salary", "pay", "wage", "دخلي", "الدخل", "راتبي", "الراتب")
        private val PERCENT = Regex("""(\d{1,3}(?:[.,]\d{1,2})?)\s*(?:%|٪|percent|per cent|بالمئة|بالمائة)""")
        private val FIELD = Regex("""\b(?:amount|price|category|account|date|shop|payee|name|merchant|place|title)\b(?:\s+of\b)?|المبلغ|الفئة|التاريخ""")
        private val NAMED = Regex("""\b(?:shortcut|preset|category|subcategory|goal|debt|loan|bill|subscription|account|wallet)\b(?:\s+(?:called|named|for|:))?|(?:اختصار|فئة|هدف|دين|قرض|فاتورة|اشتراك|حساب)(?:ا|ًا|اً)?(?:\s+(?:باسم|اسمه|اسمها))?""")
        private val NOUNS: List<Pair<Noun, List<String>>> = listOf(
            Noun.SHORTCUT to listOf("shortcut", "shortcuts", "preset", "template", "اختصار", "الاختصار"), Noun.LIMIT to listOf("limit", "limits", "budget", "cap", "حد", "الحد", "ميزانية"),
            Noun.BILL to listOf("bill", "recurring", "subscription", "فاتورة", "اشتراك"), Noun.CATEGORY to listOf("category", "subcategory", "فئة", "الفئة"), Noun.GOAL to listOf("goal", "هدف", "الهدف"),
            Noun.DEBT to listOf("debt", "loan", "دين", "قرض"), Noun.ITEM to listOf("list", "bazaar", "groceries list", "قائمة", "البازار"),
            Noun.ENTRY to listOf("expense", "expenses", "entry", "entries", "transaction", "transactions", "purchase", "payment", "record", "مصروف", "قيد", "القيد", "عملية"), Noun.ACCOUNT to listOf("account", "wallet", "balance", "حساب", "رصيد"),
        )
        private val ENTRY = NOUNS.first { it.first == Noun.ENTRY }.second
        private val NEWEST = listOf("last", "latest", "newest", "most recent", "آخر", "اخر")
        private val SAVINGS = listOf("saving", "savings", "ادخار", "المدخرات", "مدخرات", "الادخار")
        private val MONTHLY = listOf("monthly", "month", "شهري", "الشهري")
        private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        private val TYPES = listOf(listOf("cash", "نقد", "النقد") to AccountType.CASH, listOf("bank", "مصرف", "بنك") to AccountType.BANK, listOf("card", "بطاقة") to AccountType.CARD, listOf("ewallet", "wallet", "محفظة") to AccountType.EWALLET, listOf("savings", "saving", "ادخار") to AccountType.SAVINGS)
        private val BUCKETS = listOf(listOf("needs", "need", "essential", "ضروريات") to Bucket.NEEDS, listOf("wants", "want", "رغبات") to Bucket.WANTS, listOf("savings", "saving", "ادخار") to Bucket.SAVINGS)
        private val FREQUENCIES = listOf(listOf("weekly", "week", "أسبوعي", "أسبوعية") to (Frequency.WEEKLY to 1), listOf("yearly", "annual", "year", "سنوي", "سنوية") to (Frequency.YEARLY to 1), listOf("quarterly", "quarter") to (Frequency.MONTHLY to 3), listOf("daily", "يومي", "يومية") to (Frequency.DAILY to 1), listOf("monthly", "month", "شهري", "شهرية") to (Frequency.MONTHLY to 1))
        private val FILLER = setOf("iqd", "usd", "dinar", "dinars", "dollars", "of", "for", "the", "a", "an", "my", "called", "named", "with", "دينار", "باسم")
        /** Words that say nothing about which record is meant. */
        private val NOISE = setOf(
            "my", "the", "a", "an", "of", "for", "in", "on", "to", "from", "at", "is", "it", "its", "that", "this", "and", "with", "called", "named", "name", "by", "off", "new", "please", "monthly", "month", "amount", "price", "category", "date", "shop", "payee", "account", "one", "tap", "1-tap",
            "all", "every", "each", "as", "was", "bought", "done", "mark", "out", "own", "current", "recurring", "limit", "limits", "budget", "cap", "shortcut", "shortcuts", "preset", "template", "bill", "subscription", "subcategory", "goal", "debt", "loan", "list", "expense", "expenses", "entry", "entries", "transaction", "transactions",
            "purchase", "payment", "record", "wallet", "balance", "last", "latest", "newest", "most", "recent", "iqd", "usd", "dinar", "dinars", "dollar", "dollars", "note", "notes",
            "حد", "الحد", "اختصار", "الاختصار", "فئة", "الفئة", "هدف", "الهدف", "فاتورة", "اشتراك", "قائمة", "مصروف", "قيد", "القيد", "في", "من", "على", "إلى", "الى", "دينار", "آخر", "كل", "حساب", "رصيد", "المبلغ",
        )
        private val BACK = setOf("it", "that", "this", "them")
        private val TIME = setOf("today", "yesterday", "todays", "yesterdays", "week", "weeks", "month", "months", "year", "last", "this", "اليوم", "أمس", "امس", "الشهر", "الأسبوع", "الاسبوع", "الماضي") + MONTHS

        internal fun words(s: String): List<String> = KnowledgeBase.fold(s.lowercase()).replace(Regex("['’]s\\b"), "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in FOLDED && it.any(Char::isLetter) }
        private val FOLDED = NOISE.map { KnowledgeBase.fold(it) }.toSet()

        /** How well the words of a person fit a name: 100 and more when every word of the name was said, less when only a part was. */
        internal fun score(said: List<String>, name: String): Int {
            if (said.isEmpty() || name.isBlank()) return 0
            val n = KnowledgeBase.fold(name.lowercase()).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in setOf("and", "the", "of", "و") }.let { all -> all.filter { it !in FOLDED }.ifEmpty { all } }
            if (n.isEmpty()) return 0
            val hit = n.filter { w -> said.any { close(it, w) } }
            if (hit.isEmpty()) return 0
            // Words that were said but are not in the name count against it a little.
            val stray = said.count { w -> n.none { close(w, it) } }
            return if (hit.size == n.size) 100 + n.size * 10 - stray else if (hit.any { it.length >= 4 }) 40 + 30 * hit.size / n.size - minOf(stray, 9) + 9 else 0
        }

        private fun close(a: String, b: String): Boolean {
            val x = a.removePrefix("ال"); val y = b.removePrefix("ال")
            if (x == y) return true
            val same = x.commonPrefixWith(y).length
            val long = maxOf(x.length, y.length)
            // Transport and transportation, tomato and tomatoes, but not car and card.
            if (minOf(x.length, y.length) >= 5 && same >= 5 && same * 10 >= long * 6) return true
            return minOf(x.length, y.length) >= 5 && long - minOf(x.length, y.length) <= 1 && Copilot.distance(x, y) <= 1
        }
    }
}

/** What each step means, in words a person can check. */
object Changes {
    private fun name(id: Long?, c: FinanceContext): Arg = c.categories.firstOrNull { it.id == id }?.let { Arg.Term(it.name) } ?: Arg.Term(Analytics.UNCATEGORIZED)
    private fun place(id: Long?, c: FinanceContext): Arg = Arg.Text(c.balances.firstOrNull { it.account.id == id }?.account?.name.orEmpty())
    private fun text(s: String): Arg? = s.takeIf { it.isNotBlank() }?.let { Arg.Text(it) }

    fun title(t: Transaction, c: FinanceContext): Arg = text(t.payee) ?: text(t.note) ?: if (t.type == TxType.TRANSFER) Arg.Term("Transfer") else name(t.categoryId, c)

    fun title(x: Any, c: FinanceContext): Arg = when (x) {
        is Transaction -> title(x, c); is QuickShortcut -> Arg.Text(x.name); is RecurringItem -> Arg.Text(x.name); is Category -> Arg.Term(x.name); is Goal -> Arg.Text(x.name)
        is Debt -> Arg.Text(x.name); is Account -> Arg.Text(x.name); is ShoppingItem -> Arg.Text(x.name); is ShoppingList -> Arg.Text(x.name); is Installment -> Arg.Text(x.name); is SavingsCircle -> Arg.Text(x.name)
        is SplitGroup -> Arg.Text(x.name); is SplitCost -> Arg.Text(x.title); is Iou -> Arg.Text(x.person); is Rule -> Arg.Text(x.name); is PlannedPurchase -> Arg.Text(x.name); is CardIdea -> Arg.Text(x.name); else -> Arg.Text("")
    }

    /** The kind of record, as a word the app translates. */
    fun kind(x: Any): String = when (x) { is Transaction -> "Entry"; is QuickShortcut -> "Shortcut"; is RecurringItem -> "Bill"; is Category -> "Category"; is Goal -> "Goal"; is Debt -> if (x.lent) "Money lent" else "Debt"; is Account -> "Account"; is ShoppingItem -> "Shopping item"; is ShoppingList -> "Shopping list"; is Installment -> "Installment"; is SavingsCircle -> "Savings circle"; is SplitGroup -> "Group"; is SplitCost -> "Expense"; is Iou -> "IOU"; is Rule -> "Rule"; is PlannedPurchase -> "Wait-first list"; is CardIdea -> "Loyalty card"; else -> "" }

    private fun fields(x: Any, c: FinanceContext): List<Pair<String, Arg?>> = when (x) {
        is Transaction -> listOf("Amount" to Arg.Money(MoneyMath.abs(x.amount), x.currency), "Category" to if (x.type == TxType.TRANSFER) null else name(x.categoryId, c), "Account" to place(x.accountId, c), "Payee" to text(x.payee), "Date" to Arg.Day(x.date), "Note" to text(x.note))
        is QuickShortcut -> listOf("Name" to Arg.Text(x.name), "Amount" to x.amount?.let { Arg.Money(it, x.currency.ifEmpty { null }) }, "Category" to x.categoryId?.let { name(it, c) }, "Account" to x.accountId?.let { place(it, c) }, "Note" to text(x.note))
        is RecurringItem -> listOf("Name" to Arg.Text(x.name), "Amount" to (x.foreign?.let { Arg.Money(it.amount, it.currency) } ?: Arg.Money(x.amount, c.balances.firstOrNull { it.account.id == x.accountId }?.account?.currency)), "Category" to x.categoryId?.let { name(it, c) }, "Account" to place(x.accountId, c), "To" to x.toAccountId?.let { place(it, c) }, "Repeats" to Arg.Term(rhythm(x.recurrence)), "Next date" to Arg.Day(x.nextDate), "Active" to Arg.Term(if (x.active) "On" else "Off"), "Note" to text(x.note))
        is Category -> listOf("Name" to Arg.Term(x.name), "Inside" to x.parentId?.let { name(it, c) }, "Kind" to Arg.Term(x.bucket.name.lowercase().replaceFirstChar { it.uppercase() }), "Shown in your list" to Arg.Term(if (x.archived) "No" else "Yes"))
        is Goal -> listOf("Name" to Arg.Text(x.name), "Target" to Arg.Money(x.target), "Monthly amount" to x.monthly.takeIf { it > 0 }?.let { Arg.Money(it) }, "Due date" to x.due?.let { Arg.Day(it) })
        is Debt -> x.currency.takeIf { it.isNotEmpty() && x.own == null }.let { k -> listOf("Name" to Arg.Text(x.name), (if (x.lent) "Owes you" else "Still owed") to Arg.Money(x.balance, k), "Monthly payment" to x.minimum.takeIf { it > 0 }?.let { Arg.Money(it, k) }, "Payments" to x.minimum.takeIf { it > 0 }?.let { Arg.Count((x.balance + it - 1) / it) }, (if (x.minimum > 0 || !x.lent) "Next payment" else "Expected back") to x.nextDue?.let { Arg.Day(it) }) }
        is Account -> listOf("Name" to Arg.Text(x.name), "Balance at the start" to Arg.Money(x.openingBalance, x.currency))
        is ShoppingItem -> listOf("Name" to Arg.Text(x.name), "Price" to x.price?.let { Arg.Money(it) }, "Ticked off" to Arg.Term(if (x.checked) "Yes" else "No"), "Note" to text(x.note))
        is Installment -> listOf("Whole price" to (x.foreign?.let { Arg.Money(it.amount, it.currency) } ?: Arg.Money(x.total, currency(x.accountId, c))), "Parts" to Arg.Count(x.count.toLong()), "Each part" to x.agreed.nextAmount?.let { Arg.Money(it, x.foreign?.currency ?: currency(x.accountId, c)) }, "Next date" to Arg.Day(x.every.anchor), "Account" to place(x.accountId, c))
        is SavingsCircle -> listOf("Each part" to Arg.Money(x.share, currency(x.accountId, c)), "People" to Arg.Count(x.members.toLong()), "Your turn" to Arg.Count(x.turn.toLong()), "Account" to place(x.accountId, c))
        is SplitGroup -> listOf("People" to Arg.Text(x.members.joinToString(", ")))
        is SplitCost -> listOf("Amount" to Arg.Money(x.amount), "Date" to Arg.Day(x.date))
        is Iou -> listOf((if (x.amount >= 0) "Owes you" else "You owe") to Arg.Money(MoneyMath.abs(x.amount), x.currency), "Note" to text(x.note))
        is Rule -> listOf("When the name contains" to text(x.payeeContains), "Category" to name(x.setCategoryId, c))
        is PlannedPurchase -> listOf("Amount" to Arg.Money(x.amount))
        is CardIdea -> listOf("Number" to Arg.Text(x.code))
        else -> emptyList()
    }
    private fun currency(id: Long, c: FinanceContext) = c.balances.firstOrNull { it.account.id == id }?.account?.currency

    private fun rhythm(r: Recurrence): String = when (r.frequency) { Frequency.DAILY -> "Every day"; Frequency.WEEKLY -> "Every week"; Frequency.MONTHLY -> when (r.interval) { 1 -> "Every month"; 3 -> "Every 3 months"; 6 -> "Every 6 months"; else -> "Every few months" }; Frequency.YEARLY -> "Every year" }

    private val SLOTS = listOf("First place", "Second place", "Third place", "Fourth place")
    private fun percent(p: app.mizan.core.math.MoneyPlan): Arg = Arg.Text("${p.needs / 100}/${p.wants / 100}/${p.savings / 100}")

    /** [places] gives the names of the pages on the bottom bar. */
    fun diff(x: Change, c: FinanceContext, places: Map<String, String> = emptyMap()): List<Diff> = when (x) {
        is Change.Limit -> listOf(Diff(Arg.Term(x.name), "Monthly limit", if (x.before > 0) Arg.Money(x.before) else null, if (x.after > 0) Arg.Money(x.after) else null)) + listOfNotNull(x.shareBps?.let { Diff(Arg.Term(x.name), "Share of income", null, Arg.Percent(it)) })
        is Change.Balance -> listOf(Diff(Arg.Text(x.account.name), "Balance", Arg.Money(x.before, x.account.currency), Arg.Money(x.after, x.account.currency)))
        is Change.Move -> Arg.Text(x.from.name).let { t -> listOf(Diff(t, "Money that moves", null, Arg.Money(x.amount, x.from.currency)), Diff(t, "To", null, Arg.Text(x.to?.name ?: x.goal?.name.orEmpty()))) }
        is Change.Ready -> listOfNotNull(
            Diff(Arg.Term("Ready categories"), "Categories added", null, Arg.Count(x.plan.add.count { a -> c.categories.none { it.parentId == null && it.kind == a.kind && it.name.equals(a.name, true) } }.toLong())).takeIf { it.after != Arg.Count(0) },
            Diff(Arg.Term("Ready categories"), "Subcategories added", null, Arg.Count(x.plan.add.sumOf { it.children.size }.toLong())).takeIf { it.after != Arg.Count(0) },
            Diff(Arg.Term("Ready categories"), "Shown again", null, Arg.Count(x.plan.show.size.toLong())).takeIf { x.plan.show.isNotEmpty() },
        )
        is Change.NewCategory -> Arg.Term(x.category.name).let { t -> listOf(Diff(t, "Kind", null, Arg.Term(x.category.bucket.name.lowercase().replaceFirstChar { it.uppercase() }))) + listOfNotNull(if (x.limit > 0) Diff(t, "Monthly limit", null, Arg.Money(x.limit)) else null, x.shareBps?.let { Diff(t, "Share of income", null, Arg.Percent(it)) }) }
        is Change.Entry -> x.draft.let { d ->
            val t = text(d.payee) ?: if (d.type == TxType.TRANSFER) Arg.Term("Transfer") else name(d.categoryId, c)
            listOf(
                Diff(t, when (d.type) { TxType.INCOME -> "Income"; TxType.TRANSFER -> "Transfer"; else -> "Expense" }, null, Arg.Money(d.amount, x.currency)),
            ) + d.splits.map { Diff(t, "Part", null, name(it.categoryId, c)) } + listOfNotNull(
                if (d.type == TxType.TRANSFER || d.splits.isNotEmpty()) null else Diff(t, "Category", null, name(d.categoryId, c)), Diff(t, "Account", null, place(d.accountId, c)), d.toAccountId?.let { Diff(t, "To", null, place(it, c)) },
                if (d.date != c.today) Diff(t, "Date", null, Arg.Day(d.date)) else null, if (x.ways > 1) Diff(t, "Shared by", null, Arg.Count(x.ways.toLong())) else null, text(d.note)?.let { Diff(t, "Note", null, it) },
            )
        }
        is Change.Bar -> SLOTS.indices.filter { x.before[it] != x.after[it] }.map { i -> Diff(Arg.Term("Bottom bar"), SLOTS[i], Arg.Term(places[x.before[i]] ?: x.before[i]), Arg.Term(places[x.after[i]] ?: x.after[i])) }
        is Change.Home -> (x.before.shown + x.after.shown).distinct().let { all ->
            fun at(h: HomeState, id: String): Arg = h.shown.indexOf(id).let { if (it < 0) Arg.Term("Not on Home") else Arg.Count(it + 1L) }
            // Only what came, went or was moved itself; the ones that made room for it are no news.
            val same = kept(x.before.shown.filter { it in x.after.shown }, x.after.shown.filter { it in x.before.shown })
            all.filter { it !in same }.map { Diff(Arg.Term(x.names[it] ?: it), "Place on Home", at(x.before, it), at(x.after, it)) }.ifEmpty { listOf(Diff(Arg.Term("Home"), "Place on Home", null, Arg.Term("Default"))) }
        }
        is Change.Theme -> listOf(Diff(Arg.Term("Appearance"), "Theme", x.before?.let { Arg.Term(it.name) }, Arg.Term(x.after.name)))
        is Change.Paint -> listOf(Diff(title(x.any, c), "Color", null, Arg.Term(x.name)))
        is Change.Plan -> listOf(Diff(Arg.Term("Your plan"), "Needs, wants, savings", x.before?.let(::percent), percent(x.after)))
        is Change.Rate -> listOf(Diff(Arg.Term("Exchange rates"), "Price of 100 dollars", null, Arg.Money(x.hundred)))
        is Change.Loan -> diff(Change.Row(null, x.debt), c, places) + Diff(Arg.Text(x.debt.name), if (x.debt.lent) "Taken from" else "Put into", null, Arg.Text(x.account))
        is Change.PayDebt -> listOf(Diff(Arg.Text(x.name), if (x.lent) "Came back" else "Paid now", null, Arg.Money(x.amount, x.currency.ifEmpty { null })), Diff(Arg.Text(x.name), "Account", null, Arg.Text(x.account)))
        is Change.Pay -> listOf(Diff(Arg.Text(x.name), "Paid now", null, Arg.Money(x.amount, currency(x.accountId, c))))
        is Change.Setting -> listOf(Diff(Arg.Term(x.key.title), "Setting", setting(x.before), setting(x.after)))
        is Change.Row -> {
            val old = x.before?.let { fields(it, c) }.orEmpty()
            val new = x.after?.let { fields(it, c) }.orEmpty()
            val title = title(x.before ?: x.after!!, c)
            when {
                x.before == null -> new.filter { it.second != null && it.first != "Name" && it.first != "Active" && it.first != "Ticked off" }.map { Diff(title, it.first, null, it.second) }.ifEmpty { listOf(Diff(title, "New", null, title)) }
                x.after == null -> listOf(Diff(title, "Deleted", old.firstOrNull { it.first == "Amount" }?.second ?: title, null))
                else -> old.zip(new).filter { (a, b) -> a.second != b.second }.map { (a, b) -> Diff(title, a.first, a.second, b.second) }
            }
        }
    }

    /** The longest run of cards that kept their order. */
    private fun kept(a: List<String>, b: List<String>): Set<String> {
        val n = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) n[i][j] = if (a[i] == b[j]) n[i + 1][j + 1] + 1 else maxOf(n[i + 1][j], n[i][j + 1])
        val out = HashSet<String>(); var i = 0; var j = 0
        while (i < a.size && j < b.size) if (a[i] == b[j]) { out += a[i]; i++; j++ } else if (n[i + 1][j] >= n[i][j + 1]) i++ else j++
        return out
    }

    internal fun setting(v: String): Arg? = when (v) {
        "true" -> Arg.Term("On"); "false" -> Arg.Term("Off"); "ar" -> Arg.Text("العربية"); "en" -> Arg.Text("English"); "" -> null
        "OLED" -> Arg.Term("Pure AMOLED"); else -> Arg.Term(v.lowercase().replaceFirstChar { it.uppercase() })
    }
}
