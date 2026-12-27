package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.DebtInput
import app.mizan.core.math.DebtMath
import app.mizan.core.math.EmergencyFund
import app.mizan.core.math.FiftyThirtyTwenty
import app.mizan.core.math.Forecast
import app.mizan.core.math.ForecastMath
import app.mizan.core.math.Goals
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.PayoffStrategy
import app.mizan.core.math.Period
import app.mizan.core.math.RangeKind
import app.mizan.core.math.SafeToSpend
import app.mizan.core.math.SavingsMath
import app.mizan.core.math.SavingsMonth
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.Weekday
import kotlin.concurrent.Volatile

/** A change the user can accept with one tap. Nothing happens before that tap. */
sealed interface ActionProposal {
    val label: Msg

    data class CreateBudgets(override val label: Msg, val limits: Map<Long, Long>) : ActionProposal
    data class MoveToGoal(override val label: Msg, val budgetId: Long, val goalId: Long, val amount: Long) : ActionProposal
    data class CreateGoal(override val label: Msg, val goal: Goal) : ActionProposal
    data class CreateRecurring(override val label: Msg, val item: RecurringItem) : ActionProposal
    data class QueuePurchase(override val label: Msg, val name: String, val amount: Long) : ActionProposal
    data class Open(override val label: Msg, val destination: String) : ActionProposal
    /** Opens the entry form filled in from [text]; the user still has to save it. */
    data class LogEntry(override val label: Msg, val text: String) : ActionProposal
}

data class Breakdown(val label: String, val amount: Long, val color: Int = 0)

data class CopilotAnswer(
    val messages: List<Msg>,
    val breakdown: List<Breakdown> = emptyList(),
    val series: List<Long> = emptyList(),
    val proposals: List<ActionProposal> = emptyList(),
    val articles: List<Article> = emptyList(),
)

/** Everything the assistant may look at, already computed. */
data class FinanceContext(
    val today: CalendarDate,
    val period: Period,
    val cycle: BudgetCycle,
    val currency: String,
    val analytics: Analytics,
    val transactions: List<Transaction>,
    val balances: List<AccountBalance>,
    val budgets: List<BudgetPlanner.BudgetView>,
    val goals: List<Goal>,
    val debts: List<Debt>,
    val recurring: List<RecurringItem>,
    val safe: SafeToSpend,
    val categories: List<Category>,
    val runwayMonths: Int = 6,
    val toBase: (Long, Long) -> Long = { _, a -> a },
    val firstWeekday: Weekday = Weekday.SATURDAY,
    /** Accounts in these currencies count as zero until the user adds a rate. */
    val missingRates: List<String> = emptyList(),
    val ious: List<Iou> = emptyList(),
) {
    val liquid: Long get() = balances.filter { it.account.type.liquid && !it.account.archived }.sumOf { it.base }
    val netWorth: Long get() = balances.filter { it.account.includeInNetWorth }.sumOf { it.base }

    fun forecast(days: Int, purchase: Long = 0): Forecast {
        val everyday = maxOf(0L, analytics.averageSpend(today) - recurring.filter { it.active && it.type == TxType.EXPENSE }.sumOf { toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) })
        return ForecastMath.project(
            liquid, today, days,
            ScheduleBuilder.upcoming(recurring, Period(today.plusDays(1), today.plusDays(days)), toBase),
            MoneyMath.mulDiv(everyday, 12, 365), purchase,
        )
    }
}

/**
 * Deterministic assistant. It recognises the question, asks the math engine and returns sentences
 * whose figures all come from the ledger. The optional language model only rewords the result.
 */
class Copilot(knowledge: KnowledgeBase) {
    /** The help in the language of the app. It is exchanged as a whole when the language changes. */
    @Volatile
    var knowledge: KnowledgeBase = knowledge
        set(value) { field = value; vocabulary = words(value) }


    enum class Intent {
        ENTRY, ADVICE, CHECKUP, AFFORD, HELP, SAFE, NET_WORTH, MOVE, GOALS, DUE, SUBSCRIPTIONS, MERCHANTS, BUDGET_PLAN, DEBT, RUNWAY, FORECAST, IOU, BIGGEST, COMPARE,
        SAVINGS, BUDGET_STATUS, BALANCE, INCOME, SPENDING, HELLO
    }

    /** Checked from top to bottom; the first hit wins, so phrases stand before the single words inside them. */
    private val words: List<Pair<Intent, List<String>>> = listOf(
        Intent.SPENDING to listOf("where is my money go", "where does my money go", "where did my money go"),
        Intent.ADVICE to listOf(
            "invest in", "invest my", "should i invest", "good investment", "stock market", "stocks", "tesla stock", "bitcoin", "crypto", "forex", "buy gold", "is gold", "buy shares", "buy stock",
            "get rich", "double my money", "buy dollars", "sell dollars",
        ),
        Intent.CHECKUP to listOf("anomal", "leak", "unusual", "wrong with my spending", "price went up", "went up", "check my finances", "anything wrong", "charged twice", "duplicate", "غير عادي", "مكرر", "نائاسایی", "دووبارە"),
        Intent.AFFORD to listOf("can i buy", "can i afford", "afford", "should i buy", "هل أستطيع شراء", "أقدر أشتري", "اقدر اشتري", "دەتوانم بکڕم", "ئەتوانم بکڕم"),
        Intent.HELP to listOf(
            "how do i", "how do you", "how to", "how can i", "how does", "what is a", "what does", "what is zero", "what is sinking", "what is the 50", "explain", "calculated", "cant see", "can't see",
            "no spend", "no-spend", "streak", "import", "export", "where is", "where are", "where do i find", "where can i find", "why is my balance", "why is safe", "not working", "doesn't work",
            "doesnt work", "does not work", "dont work", "wrong", "error", "failed", "problem", "crash", "slow", "stuck", "missing", "disappeared", "forgot", "lost", "delete", "remove", "edit", "undo",
            "mistake", "restore", "sync", "new phone", "add a", "add an", "add my", "change my", "change the", "counted as", "without internet", "offline", "password", "pay my", "turn on", "turn off",
            "set up", "كيف", "اشرح", "ما هو", "ما هي", "چۆن", "چییە", "ڕوونبکەرەوە",
        ),
        Intent.SAFE to listOf("safe to spend", "left to spend", "daily allowance", "how much can i spend", "can i spend", "spend per day", "safe to", "كم أستطيع أن أصرف", "كم اصرف", "المتاح للصرف", "چەند خەرج بکەم", "چەند دەتوانم خەرج"),
        Intent.NET_WORTH to listOf("net worth", "am i rich", "صافي الثروة", "سامانی پوخت", "سەرمایەی پوخت"),
        Intent.GOALS to listOf("savings goal", "saving goal", "my goal", "goal", "goals", "sinking fund"),
        Intent.DUE to listOf("bills are due", "bill due", "due this", "due next", "due soon", "is due", "upcoming bill", "next bill", "when is my", "coming up"),
        Intent.SUBSCRIPTIONS to listOf("subscription", "recurring", "bills", "اشتراك", "فواتير", "بەشداریکردن", "پسوولە"),
        Intent.MERCHANTS to listOf("merchant", "where do i spend", "which shop", "top shops", "stores", "أين أصرف", "المتاجر", "لە کوێ خەرج", "فرۆشگا"),
        Intent.BUDGET_PLAN to listOf("50/30/20", "create budget", "create a budget", "make a budget", "make me a budget", "suggest budget", "suggest a budget", "plan my budget", "أنشئ ميزانية", "اقترح ميزانية", "بودجە دروست", "بودجەیەک دروست"),
        Intent.DEBT to listOf("debt", "loan", "snowball", "avalanche", "دين", "ديون", "قرض", "قەرز"),
        Intent.RUNWAY to listOf("runway", "emergency", "how long would my money last", "طوارئ", "فریاکەوتن", "حاڵەتی نائاسایی"),
        Intent.FORECAST to listOf(
            "forecast", "predict", "next month", "next year", "end of month", "end of the month", "in 30 days", "in 60 days", "in 90 days", "run out", "will i have", "before payday", "until payday",
            "توقع", "الشهر القادم", "پێشبینی", "مانگی داهاتوو",
        ),
        Intent.IOU to listOf("owes me", "owe me", "i owe", "lent", "borrowed"),
        Intent.BIGGEST to listOf("biggest expense", "biggest purchase", "largest expense", "largest purchase", "most expensive"),
        Intent.COMPARE to listOf("compare", "versus", "vs", "than last", "so much", "spending more", "قارن", "مقارنة", "بەراورد"),
        Intent.SAVINGS to listOf("savings rate", "how much did i save", "did i save", "have i saved", "saving", "ادخار", "وفرت", "پاشەکەوت"),
        Intent.BUDGET_STATUS to listOf("budget", "ميزانية", "الميزانية", "بودجە"),
        Intent.BALANCE to listOf("balance", "money do i have", "money i have", "how much do i have", "رصيد", "كم عندي", "باڵانس", "چەندم هەیە"),
        Intent.INCOME to listOf("income", "earn", "get paid", "got paid", "دخل", "راتب", "داهات", "مووچە"),
        Intent.SPENDING to listOf("spend", "spent", "expense", "cost", "صرف", "أنفقت", "مصروف", "خەرج"),
    )

    /** Category names are stored in English. This gives the name the person sees, so that is what can be asked about. */
    @Volatile
    var shownName: (String) -> String = { it }

    /** Everyday words for the starter categories. */
    private val aliases: List<Pair<List<String>, List<String>>> = listOf(
        listOf("car", "vehicle", "سيارة", "السيارة", "سيارتي") to listOf("Vehicle", "Fuel"),
        listOf("house", "home", "البيت", "السكن") to listOf("Housing", "Rent"),
        listOf("بنزين", "الوقود") to listOf("Fuel"),
        listOf("الطعام", "الأكل", "اكل") to listOf("Groceries", "Dining"),
        listOf("food", "eating", "eat") to listOf("Groceries", "Dining"),
        listOf("taxi", "uber", "careem", "bus") to listOf("Transport"),
        listOf("petrol", "gas", "gasoline") to listOf("Fuel"),
        listOf("doctor", "medicine", "pharmacy", "hospital") to listOf("Health"),
        listOf("clothes", "shoes") to listOf("Shopping"),
        listOf("restaurant", "restaurants", "lunch", "dinner") to listOf("Dining"),
    )

    @Volatile
    private var vocabulary: Set<String> = words(knowledge)

    private fun words(book: KnowledgeBase): Set<String> = book.vocabulary + words.flatMap { (_, w) -> w.flatMap { it.split(' ') } } + aliases.flatMap { it.first } +
        listOf("today", "yesterday", "week", "month", "year", "last", "what", "much", "many", "where", "when", "which", "should", "would", "there", "their", "about") + MONTHS

    fun classify(question: String, categories: List<Category> = emptyList(), payees: Collection<String> = emptyList()): Intent {
        val q = question.lowercase().trim()
        if (q.trim(' ', '?', '!', '.') in GREETINGS) return Intent.HELLO
        if (ENTRY.containsMatchIn(q)) return Intent.ENTRY
        // "Move 50,000 unused dining to savings", but not "move my data to a new phone".
        if (hits(q, "unused") || hits(q, "move", true) && listOf("goal", "fund", "savings").any { hits(q, it) }) return Intent.MOVE
        val aboutPast = listOf("how much", "spent", "spend", "account", "how do i").any { hits(q, it) }
        words.firstOrNull { (intent, w) -> !(intent == Intent.ADVICE && aboutPast) && w.any { hits(q, it, whole = it in WHOLE) } }?.let { return it.first }
        return if (findCategories(q, categories).isNotEmpty() || findPayee(q, payees) != null) Intent.SPENDING else Intent.HELP
    }

    /** Replaces a misspelt word with the closest known one, for matching only. Names from the ledger are left alone. */
    private fun corrected(q: String, c: FinanceContext, payees: Collection<String>): String {
        val known = vocabulary + (c.categories.map { it.name } + payees).flatMap { it.lowercase().split(' ') }
        return Regex("[a-z]{5,}").replace(q) { m ->
            val w = m.value
            if (w in known || KnowledgeBase.tokenize(w).any { it in knowledge.vocabulary }) w else {
                val allowed = if (w.length >= 9) 2 else 1
                vocabulary.filter { it.length >= 5 && it[0] == w[0] && it.length - w.length in -allowed..allowed }.map { it to distance(it, w) }.filter { it.second <= allowed }.minByOrNull { it.second }?.first ?: w
            }
        }
    }

    /** [amount] is the figure found in the question, if any (for "can I buy a 300,000 phone"). */
    fun answer(question: String, c: FinanceContext, amount: Long? = null): CopilotAnswer {
        val payees = c.analytics.lines.mapTo(LinkedHashSet()) { it.payee.trim().lowercase() }.filter { it.length >= 3 && it !in COMMON }
        val q = corrected(question.lowercase(), c, payees)
        return when (classify(q, c.categories, payees)) {
            Intent.HELLO -> CopilotAnswer(listOf(Msg("Ask me about your money or the app. For example: how much can I spend today, how much did I spend on groceries, how do I back up, scan not working.")))
            Intent.ENTRY -> CopilotAnswer(listOf(Msg("I can fill in the form for you. Nothing is saved until you check it.")), proposals = listOf(ActionProposal.LogEntry(Msg("Fill in the form"), question.trim())))
            Intent.ADVICE -> CopilotAnswer(listOf(Msg("I cannot tell you what to invest in or predict prices. I can check whether an amount fits your plan. Try: can I afford 500,000?")))
            Intent.MOVE -> budgetStatus(c).let { a -> if (a.proposals.any { it is ActionProposal.MoveToGoal }) a else a.copy(messages = a.messages + Msg("Nothing can be moved yet. It needs a goal, and a budget with money left late in the period.")) }
            Intent.GOALS -> goals(c)
            Intent.DUE -> due(q, c)
            Intent.IOU -> owed(c)
            Intent.BIGGEST -> biggest(rangeOf(q, c), c)
            Intent.AFFORD -> if (amount == null) CopilotAnswer(listOf(Msg("Tell me the price, for example: can I buy a phone for 300,000?"))) else afford(c, amount, itemIn(question))
            Intent.SAFE -> safe(c)
            Intent.NET_WORTH -> withRates(c, CopilotAnswer(
                listOf(Msg("Your net worth is %1.", Arg.Money(c.netWorth))),
                c.balances.filter { it.account.includeInNetWorth && it.base != 0L }.sortedByDescending { it.base }.map { Breakdown(it.account.name, it.base, it.account.color) },
            ))
            Intent.BALANCE -> withRates(c, CopilotAnswer(
                listOf(Msg("You have %1 available across %2 accounts.", Arg.Money(c.liquid), Arg.Count(c.balances.count { it.account.type.liquid && !it.account.archived }.toLong()))),
                c.balances.filter { it.account.type.liquid && !it.account.archived }.sortedByDescending { it.base }.map { Breakdown(it.account.name, it.base, it.account.color) },
            ))
            Intent.MERCHANTS -> rangeOf(q, c).let { p ->
                val top = c.analytics.merchants(p).take(6)
                if (top.isEmpty()) nothing(p) else CopilotAnswer(
                    listOf(Msg("%1 is where you spent the most: %2 over %3 visits.", Arg.Text(top[0].name), Arg.Money(top[0].total), Arg.Count(top[0].visits.toLong())), span(p)),
                    top.map { Breakdown(it.name, it.total) },
                )
            }
            Intent.SUBSCRIPTIONS -> subscriptions(c)
            Intent.BUDGET_PLAN -> budgetPlan(c)
            Intent.BUDGET_STATUS -> budgetStatus(c)
            Intent.DEBT -> debt(c)
            Intent.RUNWAY -> runway(c)
            Intent.FORECAST -> withRates(c, forecast(q, c))
            Intent.SAVINGS -> horizon(q)?.let { projection(it, c) } ?: rangeOf(q, c).let { p ->
                val rate = c.analytics.savingsRateBps(p)
                if (rate == null) CopilotAnswer(listOf(Msg("No income recorded for this period yet, so there is no savings rate."), span(p)))
                else if (rate < 0) CopilotAnswer(listOf(Msg("You spent %1 more than you received.", Arg.Money(-c.analytics.kept(p))), span(p)))
                else CopilotAnswer(listOf(Msg("You kept %1 of your income: %2 out of %3.", Arg.Percent(rate), Arg.Money(c.analytics.kept(p)), Arg.Money(c.analytics.income(p))), span(p)))
            }
            Intent.INCOME -> rangeOf(q, c).let { p ->
                CopilotAnswer(listOf(Msg("You received %1.", Arg.Money(c.analytics.income(p))), span(p)), c.analytics.byCategory(p, income = true).map { Breakdown(it.name, it.total, it.color) })
            }
            Intent.COMPARE -> compare(q, c)
            Intent.SPENDING -> spending(q, c, payees)
            Intent.CHECKUP -> AnomalyDetector.scan(c.analytics, c.transactions, c.period, c.cycle, c.today, c.recurring).let { f ->
                CopilotAnswer(if (f.isEmpty()) listOf(Msg("Nothing unusual found. No duplicates, price increases or unusually high spending.")) else f.take(6).map { it.message }, proposals = subscriptions(c).proposals)
            }
            Intent.HELP -> help(q)
        }
    }

    /** Months in "how much will I save in 5 years". Null when the question is about the past. */
    private fun horizon(q: String): Int? {
        val m = Regex("\\b(?:in|after|within|next|for)\\s+(?:the\\s+next\\s+)?(\\d{1,2}|a|an|one|two|three|five|ten)?\\s*(year|month)").find(q) ?: return if ("will i" in q || "at this pace" in q) 12 else null
        if ("last" in q || "did i" in q) return null
        val n = when (val w = m.groupValues[1]) { "", "a", "an", "one" -> 1; "two" -> 2; "three" -> 3; "five" -> 5; "ten" -> 10; else -> w.toInt() }
        return (if (m.groupValues[2] == "year") n * 12 else n).takeIf { it in 1..SavingsMath.MAX_MONTHS }
    }

    private fun projection(months: Int, c: FinanceContext): CopilotAnswer {
        val finished = c.analytics.months(c.today, 4).dropLast(1).map { SavingsMonth(it.month.start, it.income, c.analytics.kept(it.month)) }
        val pace = SavingsMath.averageMonthly(finished, 3)
        val open = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Savings")), "savings"))
        if (finished.all { it.income == 0L && it.saved == 0L }) return CopilotAnswer(listOf(Msg("I need one finished month of entries to project your savings.")), proposals = open)
        val p = SavingsMath.project(0, pace, months)
        return CopilotAnswer(
            listOf(
                Msg("In the last 3 months you kept %1 a month on average.", Arg.Money(pace)),
                if (months % 12 == 0) Msg("At this pace that is %1 in %2 years.", Arg.Money(p.saved), Arg.Count(months / 12L)) else Msg("At this pace that is %1 in %2 months.", Arg.Money(p.saved), Arg.Count(months.toLong())),
                Msg("This is simple arithmetic without interest, not a promise."),
            ),
            proposals = open,
        )
    }

    private fun help(q: String): CopilotAnswer {
        val found = knowledge.search(q)
        return if (found.isEmpty()) CopilotAnswer(listOf(Msg("I can only help with your money and with this app. Try a few plain words, such as \"add a bill\" or \"backup\".")), proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Settings")), "settings")))
        else CopilotAnswer(emptyList(), articles = found, proposals = found.mapNotNull { it.open }.distinct().map { (route, label) -> ActionProposal.Open(Msg("Open %1", Arg.Term(label)), route) })
    }

    private fun withRates(c: FinanceContext, a: CopilotAnswer): CopilotAnswer = if (c.missingRates.isEmpty()) a else a.copy(
        messages = a.messages + Msg("Accounts in %1 are not counted yet because no exchange rate is set.", Arg.Text(c.missingRates.joinToString(", "))),
        proposals = a.proposals + ActionProposal.Open(Msg("Add a rate"), "rates"),
    )

    private fun goals(c: FinanceContext): CopilotAnswer {
        val open = c.goals.filter { it.saved < it.target }
        if (open.isEmpty()) return CopilotAnswer(listOf(Msg(if (c.goals.isEmpty()) "You have no goals yet." else "All your goals are reached.")), proposals = listOf(ActionProposal.Open(Msg("Add a goal"), "goals")))
        return CopilotAnswer(
            open.take(5).map { g ->
                val eta = Goals.eta(g.target, g.saved, SafeToSpendPlanner.monthlyFor(g, c.today), c.today)
                if (eta == null) Msg("%1: %2 of %3 saved.", Arg.Text(g.name), Arg.Money(g.saved), Arg.Money(g.target))
                else Msg("%1: %2 of %3 saved. At this speed it is done around %4.", Arg.Text(g.name), Arg.Money(g.saved), Arg.Money(g.target), Arg.Day(eta))
            },
            proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Goals")), "goals")),
        )
    }

    private fun due(q: String, c: FinanceContext): CopilotAnswer {
        val days = if (hits(q, "week")) 7 else 30
        val all = ScheduleBuilder.upcoming(c.recurring, Period(c.today, c.today.plusDays(days)), c.toBase).filter { it.amount < 0 }
        val named = all.filter { hits(q, it.label.lowercase(), true) }
        val list = named.ifEmpty { all }
        val open = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Bills and subscriptions")), "recurring"))
        if (list.isEmpty()) return CopilotAnswer(listOf(Msg("No bills are due in the next %1 days.", Arg.Count(days.toLong()))), proposals = open)
        val messages = ArrayList<Msg>()
        if (named.isEmpty()) messages += Msg("Bills in the next %1 days add up to %2.", Arg.Count(days.toLong()), Arg.Money(-list.sumOf { it.amount }))
        list.take(6).forEach { messages += Msg("%1: %2 on %3.", Arg.Text(it.label), Arg.Money(-it.amount), Arg.Day(it.date)) }
        return CopilotAnswer(messages, proposals = open)
    }

    private fun owed(c: FinanceContext): CopilotAnswer {
        val open = c.ious.filter { it.settledOn == null && it.amount != 0L }
        val go = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Shared bills and IOUs")), "ious"))
        if (open.isEmpty()) return CopilotAnswer(listOf(Msg("Nobody owes you money, and you owe nobody, as far as Mizan knows.")), proposals = go)
        val net = open.groupBy { it.person.trim() to it.currency }.mapValues { (_, v) -> v.sumOf { it.amount } }.filterValues { it != 0L }
        return CopilotAnswer(net.entries.sortedByDescending { MoneyMath.abs(it.value) }.take(6).map { (k, v) ->
            if (v > 0) Msg("%1 owes you %2.", Arg.Text(k.first), Arg.Money(v, k.second)) else Msg("You owe %1 %2.", Arg.Text(k.first), Arg.Money(-v, k.second))
        }, proposals = go)
    }

    private fun biggest(p: Period, c: FinanceContext): CopilotAnswer {
        val top = c.analytics.linesIn(p).filter { it.spend > 0 }.sortedByDescending { it.spend }.take(5)
        if (top.isEmpty()) return nothing(p)
        fun name(l: Line) = l.payee.ifBlank { c.analytics.category(l.categoryId)?.name ?: Analytics.UNCATEGORIZED }
        return CopilotAnswer(listOf(Msg("Your biggest expense was %1 for %2 on %3.", Arg.Text(name(top[0])), Arg.Money(top[0].spend), Arg.Day(top[0].date)), span(p)), top.map { Breakdown(name(it), it.spend) })
    }

    /** "a phone" out of "Can I buy a phone for 300,000?", for the waiting list. */
    private fun itemIn(question: String): String =
        Regex("""(?:buy|afford|get)\s+(?:an?\s+|the\s+|some\s+|this\s+|that\s+)?(.+?)(?:\s+(?:for|at|costing|that)\b.*|[?.!]|$)""", RegexOption.IGNORE_CASE).find(question)
            ?.groupValues?.get(1)?.trim()?.takeIf { w -> w.length in 2..40 && w.first().isLetter() && w.lowercase() !in setOf("this", "it", "that") }?.replaceFirstChar { it.uppercase() } ?: ""

    private fun nothing(p: Period) = CopilotAnswer(listOf(Msg("Nothing recorded for this period yet."), span(p)))
    private fun span(p: Period) = Msg("Period: %1 to %2.", Arg.Day(p.start), Arg.Day(p.end))

    private fun afford(c: FinanceContext, price: Long, item: String): CopilotAnswer {
        val after = c.safe.total - price
        val f = c.forecast(30, price)
        val messages = ArrayList<Msg>()
        messages += if (after >= 0 && f.goesNegative) Msg("It is within Safe to spend (%1 to %2), but your balance could run out first.", Arg.Money(c.safe.total), Arg.Money(after))
        else if (after >= 0) Msg("It fits. Safe to spend drops from %1 to %2.", Arg.Money(c.safe.total), Arg.Money(after))
        else Msg("This costs %1 more than you can safely spend.", Arg.Money(-after))
        if (after >= 0 && c.safe.daysRemaining > 0) messages += Msg("That leaves %1 a day for the next %2 days.", Arg.Money(after / c.safe.daysRemaining), Arg.Count(c.safe.daysRemaining.toLong()))
        messages += if (f.goesNegative) Msg("Your balance would fall below zero, to %1 on %2.", Arg.Money(f.lowest.balance), Arg.Day(f.lowest.date))
        else Msg("Lowest balance in the next 30 days would be %1 on %2.", Arg.Money(f.lowest.balance), Arg.Day(f.lowest.date))
        return CopilotAnswer(
            messages, series = f.points.map { it.balance },
            proposals = listOf(ActionProposal.QueuePurchase(Msg("Wait and remind me later"), item, price)),
        )
    }

    private fun safe(c: FinanceContext): CopilotAnswer {
        val s = c.safe
        return CopilotAnswer(
            listOf(
                Msg("Safe to spend: %1 until %2.", Arg.Money(s.total), Arg.Day(c.period.end)),
                Msg("Today's allowance is %1 and %2 is left.", Arg.Money(s.dailyAllowance), Arg.Money(s.leftToday)),
            ),
            listOf(
                Breakdown("Income", s.input.income), Breakdown("Upcoming bills", -s.input.upcomingBills), Breakdown("Goals", -s.input.goalContributions),
                Breakdown("Sinking funds", -s.input.sinkingFunds), Breakdown("Spent", -s.input.spent),
            ).filter { it.amount != 0L },
        )
    }

    private fun subscriptions(c: FinanceContext): CopilotAnswer {
        val active = c.recurring.filter { it.active && it.type == TxType.EXPENSE }
        val monthly = active.map { it to c.toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) }.sortedByDescending { it.second }
        val found = AnomalyDetector.detectSubscriptions(c.transactions, c.today).filter { s -> c.recurring.none { it.name.equals(s.payee, true) } }
        val total = monthly.sumOf { it.second }
        val messages = arrayListOf(
            if (monthly.isEmpty()) Msg("No recurring bills are tracked yet.")
            else Msg("Bills and subscriptions: %1. Together they cost %2 a month, %3 a year.", Arg.Count(monthly.size.toLong()), Arg.Money(total), Arg.Money(total * 12)),
        )
        if (found.isNotEmpty()) messages += Msg("Possible subscriptions not tracked yet: %1", Arg.Count(found.size.toLong()))
        return CopilotAnswer(
            messages, monthly.take(8).map { Breakdown(it.first.name, it.second) },
            proposals = found.take(3).map { ActionProposal.CreateRecurring(Msg("Track %1", Arg.Text(it.payee)), it.toRecurring()) },
        )
    }

    fun budgetPlan(c: FinanceContext): CopilotAnswer {
        val averages = c.analytics.categoryAverages(c.today)
        val income = c.analytics.averageIncome(c.today)
        if (averages.isEmpty() || income <= 0) return CopilotAnswer(listOf(Msg("I need some income and spending history first. A few weeks is enough.")))
        // Limits are saved per budget period, which can be a week or two instead of a month.
        val budgeted = c.budgets.flatMap { it.budget.categoryIds }.toSet()
        val limits = FiftyThirtyTwenty.suggestLimits(income, averages).filterKeys { it !in budgeted }
            .mapValues { (_, v) -> if (c.period.days in 28..31) v else MoneyMath.mulDiv(v, c.period.days * 12L, 365) }.filterValues { it > 0 }
        val actual = averages.values.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
        val r = FiftyThirtyTwenty.evaluate(income, actual)
        return CopilotAnswer(
            listOf(
                Msg("On an average monthly take-home income of %1, the 50/30/20 split is %2 for needs, %3 for wants and %4 for savings and extra debt payments.", Arg.Money(income), Arg.Money(r[0].target), Arg.Money(r[1].target), Arg.Money(r[2].target)),
                Msg("Your recent average is %1 on needs and %2 on wants.", Arg.Money(r[0].actual), Arg.Money(r[1].actual)),
            ),
            limits.map { (id, v) -> Breakdown(c.analytics.category(id)?.name ?: "", v, c.analytics.category(id)?.color ?: 0) },
            proposals = if (limits.isEmpty()) emptyList() else listOf(ActionProposal.CreateBudgets(Msg("Create %1 budgets from the last 90 days", Arg.Count(limits.size.toLong())), limits)),
        )
    }

    private fun budgetStatus(c: FinanceContext): CopilotAnswer {
        if (c.budgets.isEmpty()) return budgetPlan(c).let { it.copy(messages = listOf(Msg("You have no budgets yet.")) + it.messages) }
        val over = c.budgets.filter { it.status.level == BudgetLevel.OVER }
        val slack = c.budgets.filter { it.status.level == BudgetLevel.OK && it.status.projectedSpend < it.status.available }.maxByOrNull { it.status.available - it.status.projectedSpend }
        val goal = c.goals.filter { it.saved < it.target }.let { g -> g.firstOrNull { it.kind == GoalKind.EMERGENCY } ?: g.firstOrNull() }
        val proposals = ArrayList<ActionProposal>()
        // Only the money the current pace leaves over, and only late enough in the period to trust it.
        if (slack != null && goal != null && slack.status.paceBps >= 5_000) {
            val spare = minOf(slack.status.available - slack.status.projectedSpend, goal.target - goal.saved)
            if (spare > 0) proposals += ActionProposal.MoveToGoal(Msg("Move %1 unused %2 to %3", Arg.Money(spare), Arg.Term(slack.budget.name), Arg.Text(goal.name)), slack.budget.id, goal.id, spare)
        }
        return CopilotAnswer(
            listOf(
                if (over.isEmpty()) Msg("Budgets checked: %1. All are within their limits.", Arg.Count(c.budgets.size.toLong()))
                else Msg("Budgets over their limit: %1 of %2. The biggest is %3, by %4.", Arg.Count(over.size.toLong()), Arg.Count(c.budgets.size.toLong()), over.maxBy { -it.status.remaining }.let { Arg.Term(it.budget.name) }, Arg.Money(over.maxOf { -it.status.remaining })),
            ),
            c.budgets.sortedBy { it.status.remaining }.map { Breakdown(it.budget.name, it.status.remaining) }, proposals = proposals,
        )
    }

    private fun debt(c: FinanceContext): CopilotAnswer {
        if (c.debts.isEmpty()) return CopilotAnswer(listOf(Msg("No debts are recorded.")), proposals = listOf(ActionProposal.Open(Msg("Add a debt"), "debts")))
        val input = c.debts.map { DebtInput(it.id, it.name, it.balance, it.aprBps, it.minimum) }
        val snow = DebtMath.plan(input, 0, PayoffStrategy.SNOWBALL)
        val ava = DebtMath.plan(input, 0, PayoffStrategy.AVALANCHE)
        val messages = ArrayList<Msg>()
        messages += Msg("You owe %1 across %2 debts.", Arg.Money(c.debts.sumOf { it.balance }), Arg.Count(c.debts.size.toLong()))
        if (snow == null || ava == null) messages += Msg("With only the minimum payments, these debts are never paid off. Add an extra monthly payment.")
        else {
            messages += Msg("Snowball clears them in %1 months with %2 interest. Avalanche takes %3 months with %4 interest.", Arg.Count(snow.months.toLong()), Arg.Money(snow.totalInterest), Arg.Count(ava.months.toLong()), Arg.Money(ava.totalInterest))
            if (snow.totalInterest > ava.totalInterest) messages += Msg("Avalanche saves %1 in interest in this estimate.", Arg.Money(snow.totalInterest - ava.totalInterest))
        }
        return CopilotAnswer(messages, c.debts.map { Breakdown(it.name, it.balance) }, ava?.balances.orEmpty(), listOf(ActionProposal.Open(Msg("Compare payoff plans"), "debts")))
    }

    private fun runway(c: FinanceContext): CopilotAnswer {
        val essential = c.analytics.averageEssential(c.today)
        if (essential <= 0) return CopilotAnswer(listOf(Msg("I need some spending in categories marked as Needs before I can work out how long your money would last.")))
        val r = EmergencyFund.runway(c.liquid, essential, c.runwayMonths)
        val proposals = if (r.shortfall > 0 && c.goals.none { it.kind == GoalKind.EMERGENCY }) listOf(
            ActionProposal.CreateGoal(Msg("Create an emergency fund goal of %1", Arg.Money(r.target)), Goal(name = "Emergency fund", kind = GoalKind.EMERGENCY, target = r.target, saved = r.target - r.shortfall, monthly = (r.shortfall + 11) / 12)),
        ) else emptyList()
        return CopilotAnswer(
            listOf(
                Msg("Your available money covers %1 months of essential spending (%2 a month).", Arg.Hundredths(r.centiMonths), Arg.Money(essential)),
                if (r.shortfall > 0) Msg("You need %2 more to cover %1 months.", Arg.Count(c.runwayMonths.toLong()), Arg.Money(r.shortfall)) else Msg("That already meets your %1-month target.", Arg.Count(c.runwayMonths.toLong())),
            ),
            proposals = proposals,
        )
    }

    private fun forecast(q: String, c: FinanceContext): CopilotAnswer {
        val asked = Regex("""(\d{1,3})\s+(day|week|month|year)""").find(q)?.destructured?.let { (n, unit) -> n.toInt() * when (unit) { "day" -> 1; "week" -> 7; "month" -> 30; else -> 365 } }
        val days = (asked ?: when {
            hits(q, "next year") -> 365
            hits(q, "end of month") || hits(q, "end of the month") -> c.today.daysUntil(TimeRanges.monthOf(c.today).end)
            hits(q, "payday") -> c.today.daysUntil(c.period.end)
            else -> 30
        }).coerceIn(1, 365)
        val f = c.forecast(days)
        return CopilotAnswer(
            listOf(
                Msg("If nothing changes, your balance in %1 days would be about %2.", Arg.Count(days.toLong()), Arg.Money(f.end)),
                Msg("Your lowest balance should be about %1 on %2.", Arg.Money(f.lowest.balance), Arg.Day(f.lowest.date)),
                Msg("This assumes that your bills, income and usual daily spending continue."),
            ),
            series = f.points.map { it.balance },
        )
    }

    private fun compare(q: String, c: FinanceContext): CopilotAnswer {
        val yearly = hits(q, "year")
        val whole = if (yearly) Period(CalendarDate.of(c.today.year, 1, 1), CalendarDate.of(c.today.year, 12, 31)) else c.period
        val before = if (yearly) Period(CalendarDate.of(c.today.year - 1, 1, 1), CalendarDate.of(c.today.year - 1, 12, 31)) else c.cycle.previous(c.period)
        // Compare the same number of days, otherwise a half-finished month always looks good.
        val days = whole.dayIndex(c.today)
        val a = Period(whole.start, whole.start.plusDays(days - 1))
        val b = Period(before.start, minOf(before.end, before.start.plusDays(days - 1)))
        val now = c.analytics.spend(a)
        val then = c.analytics.spend(b)
        val change = MoneyMath.deltaBps(now, then) ?: return CopilotAnswer(listOf(Msg("You spent %1 so far. There is no earlier period to compare with.", Arg.Money(now))))
        val rows = c.analytics.byCategory(a, b)
        return CopilotAnswer(
            listOf(
                if (change >= 0) Msg("You spent %1, which is %2 more than the same days last period (%3).", Arg.Money(now), Arg.Percent(change), Arg.Money(then))
                else Msg("You spent %1, which is %2 less than the same days last period (%3).", Arg.Money(now), Arg.Percent(-change), Arg.Money(then)),
                span(a), Msg("Compared with: %1 to %2.", Arg.Day(b.start), Arg.Day(b.end)),
            ),
            rows.map { Breakdown(it.name, it.total - it.previous, it.color) }.filter { it.amount != 0L }.sortedByDescending { MoneyMath.abs(it.amount) }.take(6),
        )
    }

    private fun spending(q: String, c: FinanceContext, payees: Collection<String>): CopilotAnswer {
        val p = rangeOf(q, c)
        val found = findCategories(q, c.categories)
        if (found.isNotEmpty()) {
            val ids = found.map { it.id }
            val total = c.analytics.spendIn(p, ids)
            val share = MoneyMath.ratioBps(total, c.analytics.spend(p))
            val messages = arrayListOf(if (found.size == 1) Msg("You spent %1 on %2.", Arg.Money(total), Arg.Term(found[0].name)) else Msg("You spent %1 on %2 and %3.", Arg.Money(total), Arg.Term(found[0].name), Arg.Term(found[1].name)))
            if (share != null && total > 0) messages += Msg("That is %1 of all spending in this period.", Arg.Percent(share))
            messages += span(p)
            val by = c.analytics.linesIn(p).filter { !it.isIncome && (it.categoryId in ids || c.analytics.topLevel(it.categoryId) in ids) }
                .groupBy { it.payee.ifBlank { c.analytics.category(it.categoryId)?.name ?: found[0].name } }.map { (k, v) -> Breakdown(k, v.sumOf { it.spend }) }.sortedByDescending { it.amount }.take(6)
            val usual = c.analytics.categoryAverages(c.today)[ids[0]]?.second ?: 0L
            val free = found.size == 1 && usual > 0 && c.budgets.none { b -> b.budget.categoryIds.isEmpty() || ids[0] in b.budget.categoryIds }
            val limit = if (c.period.days in 28..31) usual else MoneyMath.mulDiv(usual, c.period.days * 12L, 365)
            return CopilotAnswer(messages, by, proposals = if (free && limit > 0) listOf(ActionProposal.CreateBudgets(Msg("Set a budget of %1 for %2", Arg.Money(limit), Arg.Term(found[0].name)), mapOf(ids[0] to limit))) else emptyList())
        }
        findPayee(q, payees)?.let { name ->
            val m = c.analytics.merchants(p).firstOrNull { it.name.lowercase() == name } ?: return nothing(p)
            return CopilotAnswer(listOf(Msg("You spent %1 at %2 over %3 visits.", Arg.Money(m.total), Arg.Text(m.name), Arg.Count(m.visits.toLong())), span(p)))
        }
        // A name that is not in the ledger must not be answered with the total of everything.
        Regex("""\b(?:on|at)\s+([a-z]{3,})""").findAll(q).map { it.groupValues[1] }.firstOrNull { it !in TIME_WORDS }?.let {
            return CopilotAnswer(listOf(Msg("I found no category or shop called %1 in your entries.", Arg.Text(it))))
        }
        val rows = c.analytics.byCategory(p)
        if (rows.isEmpty()) return nothing(p)
        return CopilotAnswer(
            listOf(Msg("You spent %1. The biggest category was %2 at %3.", Arg.Money(c.analytics.spend(p)), Arg.Term(rows[0].name), Arg.Money(rows[0].total)), span(p)),
            rows.take(8).map { Breakdown(it.name, it.total, it.color) },
        )
    }

    private fun findCategories(q: String, categories: List<Category>): List<Category> {
        val expense = categories.filter { it.kind == CategoryKind.EXPENSE && it.name.length > 2 }
        expense.sortedByDescending { it.name.length }.firstOrNull { hits(q, it.name.lowercase(), true) || hits(q, shownName(it.name).lowercase(), true) }?.let { return listOf(it) }
        val names = aliases.firstOrNull { (w, _) -> w.any { hits(q, it, true) } }?.second ?: return emptyList()
        return names.mapNotNull { n -> expense.firstOrNull { it.name == n } }.let { l -> l.filter { x -> l.none { it.id == x.parentId } } }
    }

    private fun findPayee(q: String, payees: Collection<String>): String? = payees.sortedByDescending { it.length }.firstOrNull { hits(q, it, true) }

    private fun rangeOf(q: String, c: FinanceContext): Period {
        fun any(vararg w: String) = w.any { hits(q, it, true) }
        val month = TimeRanges.monthOf(c.today)
        Regex("""(?:last|past)\s+(\d{1,3})\s+(day|week|month)""").find(q)?.destructured?.let { (count, unit) ->
            val n = count.toInt().coerceIn(1, 366)
            return Period(when (unit) { "day" -> c.today.plusDays(1 - n); "week" -> c.today.plusDays(1 - 7 * n); else -> c.today.plusMonths(-n).plusDays(1) }, c.today)
        }
        // "may" and "march" are also ordinary words, so they need "in" before them.
        MONTHS.indexOfFirst { any("in $it") || it != "may" && it != "march" && any(it) }.takeIf { it >= 0 }?.let { i ->
            return TimeRanges.monthOf(CalendarDate.of(if (i + 1 <= c.today.month) c.today.year else c.today.year - 1, i + 1, 1))
        }
        return when {
            any("today", "اليوم", "ئەمڕۆ") -> Period(c.today, c.today)
            any("yesterday", "أمس", "دوێنێ") -> c.today.plusDays(-1).let { Period(it, it) }
            any("last month", "الشهر الماضي", "مانگی ڕابردوو", "مانگی پێشوو") -> TimeRanges.monthOf(month.start.plusDays(-1))
            any("last week", "الأسبوع الماضي", "هەفتەی ڕابردوو") -> TimeRanges.weekOf(c.today.plusDays(-7), c.firstWeekday)
            any("week", "الأسبوع", "هەفتە") -> TimeRanges.weekOf(c.today, c.firstWeekday)
            any("last year", "السنة الماضية", "ساڵی ڕابردوو") -> Period(CalendarDate.of(c.today.year - 1, 1, 1), CalendarDate.of(c.today.year - 1, 12, 31))
            any("year", "السنة", "ساڵ") -> TimeRanges.resolve(RangeKind.YEAR, c.today, c.cycle)
            any("all time", "ever", "كل الوقت", "هەموو کات") -> TimeRanges.resolve(RangeKind.ALL, c.today, c.cycle, earliest = c.analytics.earliest)
            any("month", "الشهر", "مانگ") -> month
            else -> c.period
        }
    }

    /** Three bullets: what improved, what rose, one thing to do. */
    fun monthlyNarrative(c: FinanceContext, finished: Period): List<Msg> {
        val before = c.cycle.previous(finished)
        val rows = c.analytics.byCategory(finished, before)
        val gone = c.analytics.byCategory(before).filter { b -> rows.none { it.categoryId == b.categoryId } }.map { it.copy(total = 0, previous = it.total) }
        val all = rows + gone
        if (all.isEmpty()) return listOf(Msg("Nothing recorded for this period yet."))
        val better = all.filter { it.previous > 0 }.minByOrNull { it.total - it.previous }?.takeIf { it.total < it.previous }
        val worse = all.maxByOrNull { it.total - it.previous }?.takeIf { it.total > it.previous && it.previous > 0 }
        val out = ArrayList<Msg>()
        out += if (better != null) Msg("Improved: %1 fell by %2.", Arg.Term(better.name), Arg.Money(better.previous - better.total))
        else c.analytics.savingsRateBps(finished)?.takeIf { it > 0 }?.let { Msg("Improved: you kept %1 of your income.", Arg.Percent(it)) } ?: Msg("No category fell compared with the period before.")
        out += if (worse != null) Msg("Rose: %1 went up by %2.", Arg.Term(worse.name), Arg.Money(worse.total - worse.previous)) else Msg("Nothing rose compared with the period before.")
        // Rent and other regular bills are not something to cut next week.
        val fixed = c.recurring.mapNotNull { it.categoryId }.toSet()
        fun wanted(id: Long?) = c.categories.firstOrNull { it.id == id }?.bucket == Bucket.WANTS
        val target = worse?.takeIf { it.categoryId !in fixed && wanted(it.categoryId) } ?: rows.filter { it.categoryId !in fixed && wanted(it.categoryId) }.maxByOrNull { it.total }
        out += if (target != null) Msg("Idea: try to keep %1 under %2 this period.", Arg.Term(target.name), Arg.Money(if (target === worse) worse.previous else MoneyMath.percentOf(target.total, 9_000)))
        else Msg("Idea: add every expense for a week.")
        return out
    }

    internal companion object {
        private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        private val GREETINGS = setOf("hi", "hello", "hey", "thanks", "thank you", "help", "what can you do", "what can i ask")
        private val ENTRY = Regex("""^(?:i\s+)?(?:paid|bought|spent|add)\b.*\d""")
        private val WHOLE = setOf("goal", "goals", "lent", "cost", "edit", "lost", "slow", "leak", "vs", "stocks", "remove", "error")
        private val TIME_WORDS = setOf("average", "the", "this", "that", "last", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "weekends", "everything", "all", "things", "stuff", "least", "most", "what", "my")
        /** Payees with these names would match nearly every question. */
        private val COMMON = setOf("the", "money", "today", "month", "week", "year", "spend", "spent", "much", "how", "and", "for", "shop", "last", "this")

        /** Latin words must begin at a word start, and end at one too when [whole]. Arabic and Kurdish take prefixes, so they match anywhere. */
        fun hits(question: String, word: String, whole: Boolean = false): Boolean {
            if (word.isEmpty()) return false
            val arabic = word[0] > '\u0600'
            val q = if (arabic) KnowledgeBase.fold(question) else question
            val w = if (arabic) KnowledgeBase.fold(word) else word
            var i = q.indexOf(w)
            while (i >= 0) {
                if (w[0] !in 'a'..'z' && w[0] !in '0'..'9' || q.getOrNull(i - 1)?.isLetterOrDigit() != true && (!whole || q.getOrNull(i + w.length)?.isLetterOrDigit() != true)) return true
                i = q.indexOf(w, i + 1)
            }
            return false
        }

        private fun distance(a: String, b: String): Int {
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return row[b.length]
        }
    }
}
