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
import app.mizan.core.math.StatsMath
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.TrendMath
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
    /** Shows every step as before and after, and carries out all of them or none. */
    data class Apply(override val label: Msg, val changes: List<Change>, val lines: List<Diff>) : ActionProposal
}

/** The entries behind a figure, so that a tap on it can open them. */
data class Look(
    val period: Period? = null, val categories: List<Long> = emptyList(), val payee: String? = null, val accountId: Long? = null, val type: TxType? = null,
    val weekday: Weekday? = null, val hours: Int? = null, val bucket: Bucket? = null, val text: String = "", val uncategorized: Boolean = false,
)

data class Breakdown(val label: String, val amount: Long, val color: Int = 0, val look: Look? = null)

/** One point of a picture in an answer. A [month] is named by the app; [planned] ones lie ahead. */
data class ChartPoint(
    val value: Long, val month: CalendarDate? = null, val label: String = "", val other: Long = 0, val planned: Boolean = false, val color: Int = 0,
    /** The first day of a point that stands for one day or one week. */
    val day: CalendarDate? = null,
    /** The pieces of a stacked bar, in the order of [AnswerChart.names]. */
    val parts: List<Long> = emptyList(),
    val look: Look? = null,
    /** How low and how high a figure of the future may be. */
    val low: Long = value, val high: Long = value,
)

/**
 * What the app draws for an answer. LINE is a curve, BARS standing bars, FLOW money in against money out, RING shares of a whole,
 * RANKED lying bars, COMPARE two times beside each other, BAND the future between a low and a high line, PACE the spending of
 * each day against an even way to [target] over [days] days.
 */
data class AnswerChart(
    val kind: Kind, val points: List<ChartPoint>, val unit: Unit = Unit.MONEY, val names: List<String> = emptyList(), val colors: List<Int> = emptyList(),
    /** The categories behind [names], when they are categories. */
    val keys: List<Long> = emptyList(),
    val target: Long = 0, val days: Int = 0, val sankey: Sankey? = null,
) {
    enum class Kind { LINE, BARS, FLOW, RING, RANKED, COMPARE, BAND, PACE, /** Bars of several things beside each other. */ GROUPED, TABLE, /** Where the income went, see [sankey]. */ SANKEY }

    /** Other ways to draw the same figures, this one included. One alone means that only this picture makes sense. */
    val options: List<Kind> get() = when {
        kind !in SWITCHABLE || points.isEmpty() || points.any { it.planned } -> listOf(kind)
        points.any { it.parts.isNotEmpty() } -> listOfNotNull(Kind.GROUPED, Kind.BARS.takeIf { points.all { p -> p.parts.all { it >= 0 } } }, Kind.TABLE)
        else -> listOfNotNull(Kind.BARS.takeIf { points.all { it.value >= 0 } }, Kind.RING.takeIf { points.size in 2..12 && points.all { it.value >= 0 } && points.count { it.value > 0 } > 1 }, Kind.LINE.takeIf { points.size > 1 && points.all { it.month != null || it.day != null } }, Kind.RANKED.takeIf { points.size <= 31 }, Kind.TABLE)
    }
    fun view(to: Kind): AnswerChart = if (to in options) copy(kind = to) else this
    enum class Unit { MONEY, COUNT }
    companion object { private val SWITCHABLE = setOf(Kind.LINE, Kind.BARS, Kind.RING, Kind.RANKED, Kind.GROUPED, Kind.TABLE) }
}

data class CopilotAnswer(
    val messages: List<Msg>,
    val breakdown: List<Breakdown> = emptyList(),
    val series: List<Long> = emptyList(),
    val proposals: List<ActionProposal> = emptyList(),
    val articles: List<Article> = emptyList(),
    val chart: AnswerChart? = null,
    /** Short questions that make sense next. */
    val next: List<String> = emptyList(),
    /** Drawn on request, so it can be kept. */
    val made: Boolean = false,
    /** Neither the figures nor the help had an answer. */
    val open: Boolean = false,
    /** Entries the answer is about, the newest first, and where all of them can be seen. */
    val entries: List<Transaction> = emptyList(),
    val look: Look? = null,
    /** A page that opens by itself while this is said. */
    val go: String? = null,
    /** The first line is the answer itself and is shown large. */
    val lead: Boolean = false,
    /** The answers to several questions that came in one sentence, each under its own title. */
    val parts: List<AnswerPart> = emptyList(),
) {
    /** Everything that is said, for reading it aloud. */
    val said: List<Msg> get() = messages + parts.flatMap { it.answer.said }
}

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
    val assets: Map<Long, AssetSum> = emptyMap(),
    /** The clock of this phone against UTC, for questions about the time of day. */
    val offsetMillis: Long = 0,
    /** What others owe, in the main currency. */
    val lent: List<Debt> = emptyList(),
    val installments: List<Installment> = emptyList(),
    /** Payments of debts and installments, with or without an entry. Loans that were given are not among them. */
    val paidBack: List<PaidBack> = emptyList(),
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
        ENTRY, WHAT_IF, PORTFOLIO, CASH_FLOW, TREND, COUNT, LAST, AVERAGE, REPORT, AGE, ADVICE, CHECKUP, AFFORD, HELP, SAFE, NET_WORTH, MOVE, GOALS, DUE, SUBSCRIPTIONS, MERCHANTS, BUDGET_PLAN, DEBT, RUNWAY, FORECAST, IOU, BIGGEST, COMPARE,
        SAVINGS, BUDGET_STATUS, BALANCE, INCOME, SPENDING, HELLO
    }

    /** Checked from top to bottom; the first hit wins, so phrases stand before the single words inside them. */
    private val words: List<Pair<Intent, List<String>>> = listOf(
        Intent.SPENDING to listOf("where is my money go", "where does my money go", "where did my money go"),
        Intent.WHAT_IF to listOf("if i save", "if i put aside", "if i cut", "if i spend less", "if i stop", "if i reduce", "saving an extra", "لو وفرت", "لو ادخرت", "إذا وفرت", "اذا وفرت", "إذا ادخرت", "لو قللت", "إذا قللت"),
        Intent.PORTFOLIO to listOf("portfolio", "my crypto", "my coins", "my bitcoin", "my investments", "my gold", "my stocks", "my shares", "my assets", "investments worth", "crypto worth", "gold worth", "محفظتي", "استثماراتي", "ذهبي", "عملاتي الرقمية", "أصولي"),
        Intent.CASH_FLOW to listOf("cash flow", "cashflow", "money in and out", "income and spending", "income vs", "income versus", "income against", "التدفق النقدي", "الدخل والمصروف", "الدخل مقابل"),
        Intent.TREND to listOf("trend", "graph", "chart", "plot", "over time", "month by month", "per month", "each month", "every month", "history of", "الاتجاه", "رسم بياني", "شهريا", "شهرياً", "شهرا بشهر", "شهراً بشهر", "كل شهر"),
        Intent.COUNT to listOf("how many times", "how often", "كم مرة"),
        Intent.LAST to listOf("last time", "when did i last", "most recent", "آخر مرة", "اخر مرة"),
        Intent.AVERAGE to listOf("average", "on average", "usually spend", "typically", "normally spend", "متوسط", "المعدل", "عادة"),
        Intent.REPORT to listOf("report", "all categories", "breakdown", "every category", "تقرير", "كل الفئات", "جميع الفئات"),
        Intent.AGE to listOf("age of money", "how old is my money", "عمر المال", "عمر أموالي"),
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
        listOf("الطعام", "الأكل", "اكل") to listOf("Groceries", "Food", "Dining"),
        listOf("food", "eating", "eat") to listOf("Groceries", "Food", "Dining"),
        listOf("dining", "dining out", "eating out", "مطاعم", "المطاعم") to listOf("Food", "Dining"),
        listOf("taxi", "uber", "careem", "bus") to listOf("Transport"),
        listOf("petrol", "gas", "gasoline") to listOf("Fuel"),
        listOf("doctor", "medicine", "pharmacy", "hospital") to listOf("Health"),
        listOf("clothes", "shoes") to listOf("Shopping"),
        listOf("restaurant", "restaurants", "lunch", "dinner") to listOf("Food", "Dining"),
    )

    /** Jokes, facts and the like, in the language of the app. */
    @Volatile
    var talk: SmallTalk = SmallTalk("")

    private val charts = ChartMaker(this)
    private val explorer = Explorer(this)
    private val planner = Planner(this)

    /** What is owed in all, by debts, installments and friends, and what others owe. */
    fun owedInAll(c: FinanceContext): Long = planner.owed(c).sumOf { it.amount }
    fun lentInAll(c: FinanceContext): Long = planner.lent(c)

    /** Understands requests to change something. */
    val commands = Commands(this)

    @Volatile
    private var vocabulary: Set<String> = words(knowledge)

    private fun words(book: KnowledgeBase): Set<String> = book.vocabulary + words.flatMap { (_, w) -> w.flatMap { it.split(' ') } } + aliases.flatMap { it.first } +
        ChartMaker.WORDS + Explorer.WORDS + Planner.Topic.entries.flatMap { t -> t.words.flatMap { it.split(' ') } } + listOf("today", "yesterday", "week", "month", "year", "last", "what", "much", "many", "where", "when", "which", "should", "would", "there", "their", "about") + MONTHS

    fun classify(question: String, categories: List<Category> = emptyList(), payees: Collection<String> = emptyList()): Intent {
        val q = question.lowercase().trim()
        if (q.trim(' ', '?', '!', '.') in GREETINGS) return Intent.HELLO
        if (ENTRY.containsMatchIn(q) || SEVERAL.matches(q)) return Intent.ENTRY
        // "Move 50,000 unused dining to savings", but not "move my data to a new phone".
        if (hits(q, "unused") || hits(q, "move", true) && listOf("goal", "fund", "savings").any { hits(q, it) }) return Intent.MOVE
        val aboutPast = listOf("how much", "spent", "spend", "account", "how do i").any { hits(q, it) }
        words.firstOrNull { (intent, w) -> !(intent == Intent.ADVICE && aboutPast) && w.any { hits(q, it, whole = it in WHOLE) } }?.let { return it.first }
        return if (findCategories(q, categories).isNotEmpty() || findPayee(q, payees) != null) Intent.SPENDING else Intent.HELP
    }

    /** Replaces a misspelt word with the closest known one, for matching only. Names from the ledger are left alone. */
    private fun corrected(q: String, c: FinanceContext, payees: Collection<String>): String {
        val known = vocabulary + (c.categories.map { it.name } + payees).flatMap { it.lowercase().split(' ') }
        return Regex("[a-z]{5,}").replace(Shorthand.expand(q) { it in known && it !in SHORT || it.length > 4 && KnowledgeBase.tokenize(it).any { x -> x in knowledge.vocabulary } }) { m ->
            val w = m.value
            if (w in known || KnowledgeBase.tokenize(w).any { it in knowledge.vocabulary }) w else {
                val allowed = if (w.length >= 9) 2 else 1
                vocabulary.filter { it.length >= 5 && it[0] == w[0] && it.length - w.length in -allowed..allowed }.map { it to distance(it, w) }.filter { it.second <= allowed }.minByOrNull { it.second }?.first ?: w
            }
        }
    }

    /** The question in full: "and last month?" after "how much on dining?" asks about dining last month. */
    fun resolve(question: String, before: String?, c: FinanceContext): String = before?.let { ChartMaker.changed(question, it.lowercase()) ?: followUp(question.lowercase(), it.lowercase(), c, payeesOf(c)) } ?: question

    internal fun payeesOf(c: FinanceContext) = c.analytics.lines.mapTo(LinkedHashSet()) { it.payee.trim().lowercase() }.filter { it.length >= 3 && it !in COMMON }

    /** [amount] is the figure found in the question, if any (for "can I buy a 300,000 phone"). */
    /** "What is depreciation?" and "the difference between budgets and categories" ask for an explanation, not for figures. */
    fun defined(question: String): Article? {
        val q = KnowledgeBase.fold(question.lowercase().replace('’', '\'')).trim(' ', '?', '؟', '!', '.')
        if (Regex("\\b(?:my|i|this|last|next)\\b").containsMatchIn(q)) return null
        val tags = knowledge.articles.flatMap { a -> (a.tags + a.title).map { KnowledgeBase.fold(it.lowercase()).trim(' ', '?', '؟') to a } }
        if (COMPARING.containsMatchIn(q)) return tags.filter { (t, _) -> ' ' in t && hits(q, t, true) }.maxByOrNull { it.first.length }?.second
        val what = MEANING.find(q)?.let { q.substring(it.range.last + 1).removeSuffix(" mean").removeSuffix(" work").removeSuffix(" to me").trim() }?.takeIf { it.isNotEmpty() } ?: return null
        return tags.firstOrNull { it.first == what }?.second
    }

    /** "Who invented paper?": a question about the world, which neither the figures nor the help can answer. */
    fun general(question: String): Boolean {
        val q = question.lowercase().trim()
        return WORLD.containsMatchIn(q) && !OWN.containsMatchIn(q)
    }

    /** "Make me a debt", "set up a rule", "take 50,000 a month": something is to be done, not told. */
    internal fun ordered(question: String): Boolean {
        val q = question.lowercase().trim()
        return !q.endsWith("?") && !q.endsWith("؟") && ORDERED.containsMatchIn(q) && !TOLD.containsMatchIn(q) && !ENTRY.containsMatchIn(q)
    }

    fun answer(question: String, c: FinanceContext, amount: Long? = null, before: String? = null, records: Records = Records()): CopilotAnswer {
        AppTasks.read(question, c)?.let { return it }
        defined(question)?.let { return CopilotAnswer(emptyList(), articles = listOf(it)) }
        // An order that no tool understood is never answered with averages.
        if (ordered(question)) return CopilotAnswer(listOf(Msg("I can do that when you name the thing, and the amount if there is one. For example:")), open = true)
        // "… as a table" after any chart draws the same figures in that way.
        AS.find(question.trim())?.let { m ->
            val a = answer(question.trim().removeRange(m.range), c, amount, before, records)
            val kind = ChartMaker.kind(m.value.lowercase())
            if (a.chart != null && kind != null && kind in a.chart.options) return a.copy(chart = a.chart.view(kind), made = true)
        }
        val payees = payeesOf(c)
        val q = corrected(resolve(question, before, c).lowercase(), c, payees)
        val pieces = Planner.pieces(q)
        if (pieces.size > 1) pieces.map { it to answer(it, c, null, null, records) }.let { l ->
            // Help pages beside figures would only be noise, so then the sentence is read as one.
            if (l.none { (_, a) -> a.open || a.go != null || a.chart == null && a.messages.isEmpty() && a.articles.isEmpty() }) return CopilotAnswer(emptyList(), parts = l.map { (x, a) -> AnswerPart(x.replaceFirstChar { it.uppercase() }, a.copy(next = emptyList(), lead = false)) })
        }
        if (Explorer.PROJECT.none { hits(q, it) } && planner.topics(q).size > 1) planner.answer(q, c)?.let { return withRates(c, it) }
        explorer.answer(q, c, records)?.let { return it }
        if (SANKEY.any { hits(q, it) }) return withRates(c, sankey(q, c))
        planner.answer(q, c)?.let { return withRates(c, it) }
        if (charts.wanted(q, c)) return withRates(c, charts.make(q, c))
        return when (classify(q, c.categories, payees)) {
            Intent.HELLO -> CopilotAnswer(listOf(Msg("Hi! Ask me anything about your money or the app, or have me draw a chart: spending by weekday, a pie of my shops, groceries and fuel per month. I also do jokes.")), next = listOf("How much can I spend today?", "Chart of my spending by weekday", "Tell me a joke"))
            Intent.ENTRY -> CopilotAnswer(listOf(Msg("I can fill in the form for you. Nothing is saved until you check it.")), proposals = listOf(ActionProposal.LogEntry(Msg("Fill in the form"), question.trim())))
            Intent.ADVICE -> CopilotAnswer(listOf(Msg("I cannot tell you what to invest in or predict prices. I can check whether an amount fits your plan. Try: can I afford 500,000?")))
            Intent.MOVE -> budgetStatus(c).let { a -> if (a.proposals.any { it is ActionProposal.MoveToGoal }) a else a.copy(messages = a.messages + Msg("Nothing can be moved yet. It needs a goal, and a budget with money left late in the period.")) }
            Intent.WHAT_IF -> whatIf(q, c, amount)
            Intent.PORTFOLIO -> portfolio(c)
            Intent.CASH_FLOW -> withRates(c, cashFlow(q, c))
            Intent.TREND -> trend(q, c, payees)
            Intent.COUNT -> count(q, c, payees)
            Intent.LAST -> lastTime(q, c, payees)
            Intent.AVERAGE -> average(q, c, payees)
            Intent.REPORT -> report(q, c)
            Intent.AGE -> age(c)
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
            Intent.BALANCE -> accountIn(q, c)?.let { b -> CopilotAnswer(listOf(Msg("%1 holds %2.", Arg.Text(b.account.name), Arg.Money(b.current, b.account.currency))), proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Accounts")), "accounts"))) } ?: withRates(c, CopilotAnswer(
                listOf(Msg("You have %1 available across %2 accounts.", Arg.Money(c.liquid), Arg.Count(c.balances.count { it.account.type.liquid && !it.account.archived }.toLong()))),
                c.balances.filter { it.account.type.liquid && !it.account.archived }.sortedByDescending { it.base }.map { Breakdown(it.account.name, it.base, it.account.color) },
            ))
            Intent.MERCHANTS -> rangeOf(q, c).let { p ->
                val top = c.analytics.merchants(p).take(6)
                if (top.isEmpty()) nothing(p) else CopilotAnswer(
                    listOf(Msg("%1 is where you spent the most: %2 over %3 visits.", Arg.Text(top[0].name), Arg.Money(top[0].total), Arg.Count(top[0].visits.toLong())), span(p)),
                    top.map { Breakdown(it.name, it.total, look = Look(p, payee = it.name, type = TxType.EXPENSE)) },
                )
            }
            Intent.SUBSCRIPTIONS -> subscriptions(c)
            Intent.BUDGET_PLAN -> budgetPlan(c)
            Intent.BUDGET_STATUS -> budgetStatus(c)
            Intent.DEBT -> debt(c)
            Intent.RUNWAY -> runway(c)
            Intent.FORECAST -> withRates(c, forecast(q, c))
            Intent.SAVINGS -> horizon(q)?.let { projection(it, c) } ?: rangeOf(q, c).let { p ->
                val saved = c.analytics.saved(p)
                val rate = if (c.analytics.savesAnything) c.analytics.savingsRateBps(p) else c.analytics.income(p).let { i -> if (i <= 0) null else MoneyMath.ratioBps(c.analytics.kept(p), i) }
                if (c.analytics.savesAnything) CopilotAnswer(planner.words(Planner.Topic.SAVINGS, p, c) + listOfNotNull(rate?.takeIf { saved > 0 }?.let { Msg("That is %1 of your income.", Arg.Percent(it)) }, c.analytics.unspent(p).takeIf { it > 0 }?.let { Msg("Another %1 is left over, neither spent nor saved.", Arg.Money(it)) }), proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Savings")), "savings")))
                else if (rate == null) CopilotAnswer(listOf(Msg("No income recorded for this period yet, so there is no savings rate."), span(p)))
                else if (rate < 0) CopilotAnswer(listOf(Msg("You spent %1 more than you received.", Arg.Money(-c.analytics.kept(p))), span(p)))
                else CopilotAnswer(listOf(Msg("You kept %1 of your income: %2 out of %3.", Arg.Percent(rate), Arg.Money(c.analytics.kept(p)), Arg.Money(c.analytics.income(p))), span(p)))
            }
            Intent.INCOME -> rangeOf(q, c).let { p ->
                CopilotAnswer(listOf(Msg("You received %1.", Arg.Money(c.analytics.income(p))), span(p)), c.analytics.byCategory(p, income = true).map { Breakdown(it.name, it.total, it.color, look(it, p, true)) })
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
        val finished = c.analytics.months(c.today, 4).dropLast(1).map { SavingsMonth(it.month.start, it.income, if (c.analytics.savesAnything) c.analytics.saved(it.month) else c.analytics.kept(it.month)) }
        val pace = SavingsMath.averageMonthly(finished, 3)
        val open = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Savings")), "savings"))
        if (finished.all { it.income == 0L && it.saved == 0L }) return CopilotAnswer(listOf(Msg("I need one finished month of entries to project your savings.")), proposals = open)
        val p = SavingsMath.project(0, pace, months)
        val band = Projection.of(finished.dropWhile { it.income == 0L && it.saved == 0L }.map { it.saved }, months, c.today)
        return CopilotAnswer(
            listOfNotNull(
                Msg(if (c.analytics.savesAnything) "In the last 3 months you saved %1 a month on average." else "In the last 3 months you kept %1 a month on average.", Arg.Money(pace)),
                if (months % 12 == 0) Msg("At this pace that is %1 in %2 years.", Arg.Money(p.saved), Arg.Count(months / 12L)) else Msg("At this pace that is %1 in %2 months.", Arg.Money(p.saved), Arg.Count(months.toLong())),
                band?.let { Msg("It could also be between %1 and %2.", Arg.Money(it.last().low), Arg.Money(it.last().high)) },
                Msg("This is simple arithmetic without interest, not a promise."),
            ),
            proposals = open, chart = band?.let { AnswerChart(AnswerChart.Kind.BAND, it) },
        )
    }

    /** "And last month?" keeps the subject of the question before it, "what about dining?" keeps the time. Null when it stands on its own. */
    private fun followUp(q: String, before: String, c: FinanceContext, payees: Collection<String>): String? {
        val text = q.trim(' ', '?', '!', '.', '؟')
        val opener = FOLLOW.find(text)
        val rest = opener?.let { text.removeRange(it.range).trim() } ?: text
        val short = rest.split(' ').size <= 4
        if (opener == null && rest !in FOLLOW_WHOLE || !short) return null
        var old = before
        val ranged = RANGES.any { it.containsMatchIn(rest) }
        if (ranged) RANGES.forEach { old = it.replace(old, " ") }
        val subject = findCategories(rest, c.categories).firstOrNull()?.name ?: findPayee(rest, payees)
        if (subject != null) {
            (findCategories(old, c.categories).flatMap { listOf(it.name, shownName(it.name)) } + listOfNotNull(findPayee(old, payees)) + aliases.flatMap { it.first }.filter { hits(old, it, true) })
                .sortedByDescending { it.length }.forEach { old = old.replace(it.lowercase(), " ") }
        }
        // Another way of looking at the same thing: "month by month", "on average".
        val view = words.firstOrNull { (i, w) -> i in VIEWS && w.any { hits(rest, it, whole = it in WHOLE) } } != null
        return if (view) "$rest " + VIEW_WORDS.fold(old) { o, w -> o.replace(w, " ") } else "$old $rest"
    }

    internal fun look(x: CategoryTotal, p: Period, income: Boolean = false) = Look(p, listOfNotNull(x.categoryId), type = if (income) TxType.INCOME else TxType.EXPENSE, uncategorized = x.categoryId == null)

    private fun ring(rows: List<CategoryTotal>, p: Period): AnswerChart? = rows.filter { it.total > 0 }.takeIf { it.size > 1 }?.let { l ->
        AnswerChart(AnswerChart.Kind.RING, l.take(7).map { ChartPoint(it.total, label = it.name, color = it.color, look = look(it, p)) } + l.drop(7).sumOf { it.total }.let { r -> if (r > 0) listOf(ChartPoint(r, label = Analytics.OTHER)) else emptyList() })
    }

    /** What a question is about: some categories, one shop, income, or everything. */
    private class Subject(val name: Arg?, val income: Boolean, val look: (Period) -> Look, val value: (Period) -> Long)

    private fun subjectOf(q: String, c: FinanceContext, payees: Collection<String>): Subject {
        val found = findCategories(withoutShop(q, c), c.categories)
        if (found.isNotEmpty()) return Subject(Arg.Term(found[0].name), false, { Look(it, found.map { x -> x.id }, type = TxType.EXPENSE) }) { p -> c.analytics.spendIn(p, found.map { it.id }) }
        findPayee(q, payees)?.let { name -> return Subject(Arg.Text(c.analytics.lines.first { it.payee.trim().lowercase() == name }.payee.trim()), false, { Look(it, payee = name, type = TxType.EXPENSE) }) { p -> c.analytics.linesIn(p).filter { !it.isIncome && it.payee.trim().lowercase() == name }.sumOf { it.spend } } }
        if (listOf("income", "earn", "salary", "دخل", "راتب").any { hits(q, it) }) return Subject(null, true, { Look(it, type = TxType.INCOME) }) { p -> c.analytics.income(p) }
        return Subject(null, false, { Look(it, type = TxType.EXPENSE) }) { p -> c.analytics.expenses(p) }
    }

    internal fun monthsAsked(q: String, usual: Int): Int = Regex("""(\d{1,2})\s+month""").find(q)?.groupValues?.get(1)?.toInt()?.coerceIn(3, 24) ?: if (hits(q, "year") || hits(q, "سنة")) 12 else usual

    private fun trend(q: String, c: FinanceContext, payees: Collection<String>): CopilotAnswer {
        if (listOf("net worth", "worth", "صافي الثروة").any { hits(q, it) }) return NetWorth.history(c.netWorth, c.balances.map { it.account }, c.transactions, c.today, monthsAsked(q, 12)).let { l ->
            CopilotAnswer(
                listOfNotNull(Msg("Your net worth is %1.", Arg.Money(c.netWorth)), if (l.size > 1) Msg("%1 months ago it was %2.", Arg.Count(l.size - 1L), Arg.Money(l.first())) else null),
                chart = AnswerChart(AnswerChart.Kind.LINE, l.mapIndexed { i, v -> ChartPoint(v, c.today.withDayClamped(1).plusMonths(i + 1 - l.size)) }),
                proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Accounts")), "accounts")),
            )
        }
        val s = subjectOf(q, c, payees)
        val months = (monthsAsked(q, 6) - 1 downTo 0).map { TimeRanges.monthOf(c.today.withDayClamped(1).plusMonths(-it)) }.dropWhile { m -> c.analytics.earliest?.let { it > m.end } != false }
        val values = months.map(s.value)
        if (values.all { it == 0L }) return CopilotAnswer(listOf(Msg("Nothing recorded for this period yet.")))
        // The running month is not finished, so it does not count for the trend.
        val done = values.dropLast(1)
        val t = TrendMath.of(done)
        val messages = ArrayList<Msg>()
        val average = if (done.isEmpty()) values.last() else StatsMath.mean(done)
        messages += when { s.income -> Msg("You receive %1 a month on average.", Arg.Money(average)); s.name != null -> Msg("You spend %1 a month on %2 on average.", Arg.Money(average), s.name); else -> Msg("You spend %1 a month on average.", Arg.Money(average)) }
        val points = months.mapIndexed { i, m -> ChartPoint(values[i], m.start, look = s.look(m)) }.toMutableList()
        if (t != null && average > 0) {
            val steep = MoneyMath.abs(t.slopeBps ?: 0) >= 300
            messages += if (!steep) Msg("It stays about the same from month to month.") else if (t.slope > 0) Msg("It rises by about %1 a month.", Arg.Money(t.slope)) else Msg("It falls by about %1 a month.", Arg.Money(-t.slope))
            // The line is asked about the month after the running one.
            val ahead = maxOf(0L, t.next + t.slope)
            messages += Msg("If that goes on, next month would be about %1.", Arg.Money(ahead))
            points += ChartPoint(ahead, c.today.withDayClamped(1).plusMonths(1), planned = true)
        }
        return CopilotAnswer(messages, chart = AnswerChart(AnswerChart.Kind.BARS, points), next = if (s.name == null) listOf("Show my cash flow", "Report of all categories") else listOf("And this year?", "On average?"))
    }

    private fun cashFlow(q: String, c: FinanceContext): CopilotAnswer {
        val past = OutlookPlanner.past(c, monthsAsked(q, 6))
        if (past.isEmpty()) return nothing(c.period)
        val done = past.dropLast(1).ifEmpty { past }
        val net = StatsMath.mean(done.map { it.net })
        // The rest of this month is still open, so the months ahead begin with the next one.
        val ahead = OutlookPlanner.plan(c, c.today.daysUntil(TimeRanges.monthOf(c.today.withDayClamped(1).plusMonths(3)).end)).months.filter { it.month.start.month != c.today.month }.take(3)
        val messages = arrayListOf(if (net >= 0) Msg("On average %1 a month is left over.", Arg.Money(net)) else Msg("On average you spend %1 a month more than you receive.", Arg.Money(-net)))
        done.maxByOrNull { it.net }?.let { b -> done.minByOrNull { it.net }?.takeIf { it !== b }?.let { w -> messages += Msg("The best month began on %1 with %2, the weakest on %3 with %4.", Arg.Day(b.month.start), Arg.Money(b.net), Arg.Day(w.month.start), Arg.Money(w.net)) } }
        ahead.firstOrNull()?.let { messages += Msg("Next month should bring in %1 and take out %2.", Arg.Money(it.income), Arg.Money(it.spend)) }
        return CopilotAnswer(
            messages, chart = AnswerChart(AnswerChart.Kind.FLOW, past.map { ChartPoint(it.income, it.month.start, other = it.spend) } + ahead.map { ChartPoint(it.income, it.month.start.withDayClamped(1), other = it.spend, planned = true) }),
            proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Outlook")), "outlook")), next = listOf("Forecast 90 days", "Report of all categories"),
        )
    }

    private fun portfolio(c: FinanceContext): CopilotAnswer {
        val open = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Investments")), "assets"))
        val views = c.assets.values.flatMap { it.views }.sortedByDescending { it.base }
        if (views.isEmpty()) return CopilotAnswer(listOf(Msg("You have not added any coins, shares or gold yet.")), proposals = open)
        val total = views.sumOf { it.base }
        val messages = arrayListOf(Msg("Your investments are worth %1.", Arg.Money(total)))
        c.assets.entries.mapNotNull { (id, a) -> a.views.mapNotNull { it.gain }.takeIf { it.isNotEmpty() }?.let { c.toBase(id, it.sum()) } }.takeIf { it.isNotEmpty() }?.sum()?.let { g -> messages += if (g >= 0) Msg("That is %1 more than you paid.", Arg.Money(g)) else Msg("That is %1 less than you paid.", Arg.Money(-g)) }
        val rows = views.groupBy { it.holding.name.ifBlank { it.holding.symbol } }.map { (k, v) -> Breakdown(k, v.sumOf { it.base }) }
        return CopilotAnswer(messages, rows.take(8), proposals = open, chart = if (rows.size > 1) AnswerChart(AnswerChart.Kind.RING, rows.take(8).map { ChartPoint(it.amount, label = it.label) }) else null)
    }

    internal fun matching(q: String, c: FinanceContext, payees: Collection<String>, p: Period): Pair<Arg?, List<Line>> {
        val found = findCategories(withoutShop(q, c), c.categories)
        val lines = c.analytics.linesIn(p).filter { !it.isIncome }
        if (found.isNotEmpty()) return Arg.Term(found[0].name) to found.map { it.id }.let { ids -> lines.filter { it.categoryId in ids || c.analytics.topLevel(it.categoryId) in ids } }
        findPayee(q, payees)?.let { n -> return lines.filter { it.payee.trim().lowercase() == n }.let { l -> (Arg.Text(l.firstOrNull()?.payee?.trim() ?: n)) to l } }
        return null to lines
    }

    private fun count(q: String, c: FinanceContext, payees: Collection<String>): CopilotAnswer {
        val p = rangeOf(q, c)
        val (name, lines) = matching(q, c, payees, p)
        val visits = lines.map { it.transactionId }.distinct().size
        if (visits == 0) return nothing(p)
        val total = lines.sumOf { it.spend }
        return CopilotAnswer(listOf(if (name == null) Msg("You have %1 expenses, %2 in all.", Arg.Count(visits.toLong()), Arg.Money(total)) else Msg("%1: %2 times, %3 in all.", name, Arg.Count(visits.toLong()), Arg.Money(total)), Msg("That is %1 each time on average.", Arg.Money(total / visits)), span(p)), next = listOf("And last month?", "Month by month"))
    }

    private fun lastTime(q: String, c: FinanceContext, payees: Collection<String>): CopilotAnswer {
        val all = Period(c.analytics.earliest ?: c.today, c.today)
        val (name, lines) = matching(q, c, payees, all)
        val last = lines.filter { !it.pending }.maxByOrNull { it.date } ?: return CopilotAnswer(listOf(Msg("Nothing recorded for this period yet.")))
        val shown = name ?: Arg.Text(last.payee.ifBlank { c.analytics.category(last.categoryId)?.name ?: Analytics.UNCATEGORIZED })
        return CopilotAnswer(listOf(Msg("The last time was on %1: %2 for %3.", Arg.Day(last.date), Arg.Money(lines.filter { it.transactionId == last.transactionId }.sumOf { it.spend }), shown), Msg("That was %1 days ago.", Arg.Count(last.date.daysUntil(c.today).toLong()))))
    }

    private fun average(q: String, c: FinanceContext, payees: Collection<String>): CopilotAnswer {
        val first = c.analytics.earliest ?: return nothing(c.period)
        val p = Period(maxOf(first, c.today.plusDays(-89)), c.today)
        val s = subjectOf(q, c, payees)
        val total = s.value(p)
        val day = MoneyMath.mulDiv(total, 1, p.days.toLong())
        val month = MoneyMath.mulDiv(total, 365, p.days * 12L)
        val head = if (s.income) Msg("On average you receive %1 a month.", Arg.Money(month)) else if (s.name != null) Msg("On average you spend %1 a month on %2, which is %3 a day.", Arg.Money(month), s.name, Arg.Money(day)) else Msg("On average you spend %1 a month, which is %2 a day.", Arg.Money(month), Arg.Money(day))
        return CopilotAnswer(listOf(head, span(p)), next = listOf("Month by month"))
    }

    private fun report(q: String, c: FinanceContext): CopilotAnswer {
        val p = rangeOf(q, c)
        val rows = c.analytics.spentBy(p, c.cycle.previous(p))
        if (rows.isEmpty()) return nothing(p)
        val income = c.analytics.income(p)
        return CopilotAnswer(
            listOfNotNull(Msg("You spent %1 in %2 categories.", Arg.Money(c.analytics.expenses(p)), Arg.Count(rows.size.toLong())), if (income > 0) Msg("You received %1.", Arg.Money(income)) else null, span(p)),
            rows.map { Breakdown(it.name, it.total, it.color, look(it, p)) }, chart = ring(rows, p), proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Reports")), "reports")), next = listOf("And last month?", "Show my cash flow"),
        )
    }

    private fun age(c: FinanceContext): CopilotAnswer {
        val days = AgeOfMoney.days(c.analytics.lines, c.today) ?: return CopilotAnswer(listOf(Msg("I need some income and a few expenses first.")))
        return CopilotAnswer(listOf(Msg("The money you spend now arrived %1 days ago.", Arg.Count(days.toLong())), if (days >= 30) Msg("You live on last month's income. That is a comfortable place to be.") else Msg("Above 30 days you live on last month's income instead of waiting for payday.")))
    }

    /** "If I save 100,000 a month" and "if I cut dining by half". */
    private fun whatIf(q: String, c: FinanceContext, amount: Long?): CopilotAnswer {
        val percent = Regex("""(\d{1,3})\s*(?:%|percent|٪|بالمئة)""").find(q)?.groupValues?.get(1)?.toLong()?.coerceIn(1, 100) ?: if (hits(q, "half") || hits(q, "نصف")) 50L else if (hits(q, "stop") || hits(q, "توقف")) 100L else null
        val found = findCategories(withoutShop(q, c), c.categories)
        val usual = if (found.isNotEmpty()) c.analytics.categoryAverages(c.today)[found[0].id]?.second ?: MoneyMath.mulDiv(c.analytics.spendIn(Period(c.today.plusDays(-89), c.today), found.map { it.id }), 1, 3) else c.analytics.averageSpend(c.today)
        val monthly = when {
            percent != null -> MoneyMath.percentOf(usual, percent * 100)
            amount != null -> if (hits(q, "a week") || hits(q, "per week") || hits(q, "weekly") || hits(q, "أسبوع")) MoneyMath.mulDiv(amount, 52, 12) else if (hits(q, "a day") || hits(q, "per day") || hits(q, "daily") || hits(q, "يوم")) MoneyMath.mulDiv(amount, 365, 12) else amount
            else -> return CopilotAnswer(listOf(Msg("Tell me how much, for example: what if I save 100,000 a month? Or: what if I cut dining by 30%?")))
        }
        if (monthly <= 0) return CopilotAnswer(listOf(Msg("Nothing recorded for this period yet.")))
        val messages = arrayListOf(if (found.isNotEmpty() && percent != null) Msg("You usually spend %1 a month on %2. Cutting %3 saves %4 a month.", Arg.Money(usual), Arg.Term(found[0].name), Arg.Percent(percent * 100), Arg.Money(monthly)) else Msg("%1 a month adds up quickly.", Arg.Money(monthly)))
        messages += Msg("After one year that is %1, after five years %2.", Arg.Money(monthly * 12), Arg.Money(monthly * 60))
        val goal = c.goals.filter { it.saved < it.target }.minByOrNull { it.target - it.saved }
        goal?.let { g ->
            val normal = SafeToSpendPlanner.monthlyFor(g, c.today)
            Goals.eta(g.target, g.saved, normal + monthly, c.today)?.let { messages += Msg("Put into %1, you would reach it around %2.", Arg.Text(g.name), Arg.Day(it)) }
        }
        return CopilotAnswer(messages, chart = AnswerChart(AnswerChart.Kind.LINE, (0..12).map { ChartPoint(monthly * it, c.today.withDayClamped(1).plusMonths(it), planned = it > 0) }), proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Savings")), "savings")))
    }

    private fun accountIn(q: String, c: FinanceContext): AccountBalance? = c.balances.filter { !it.account.archived && it.account.name.length > 2 }.sortedByDescending { it.account.name.length }.firstOrNull { hits(q, it.account.name.lowercase(), true) }

    private fun help(q: String): CopilotAnswer {
        val found = knowledge.search(q)
        return if (found.isEmpty()) CopilotAnswer(listOf(Msg("I have no answer to that yet. Try a few plain words, such as \"add a bill\" or \"backup\". With the free language model turned on, you can chat with me about anything.")), proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Assistant")), "assistant")), open = true)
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
        val open = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Bills and income")), "recurring"))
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
        return CopilotAnswer(listOf(Msg("Your biggest expense was %1 for %2 on %3.", Arg.Text(name(top[0])), Arg.Money(top[0].spend), Arg.Day(top[0].date)), span(p)), top.map { Breakdown(name(it), it.spend, look = Look(Period(it.date, it.date), listOfNotNull(it.categoryId), it.payee.trim().ifEmpty { null }, type = TxType.EXPENSE)) })
    }

    /** "a phone" out of "Can I buy a phone for 300,000?", for the waiting list. */
    private fun itemIn(question: String): String =
        Regex("""(?:buy|afford|get)\s+(?:an?\s+|the\s+|some\s+|this\s+|that\s+)?(.+?)(?:\s+(?:for|at|costing|that)\b.*|[?.!]|$)""", RegexOption.IGNORE_CASE).find(question)
            ?.groupValues?.get(1)?.trim()?.takeIf { w -> w.length in 2..40 && w.first().isLetter() && w.lowercase() !in setOf("this", "it", "that") }?.replaceFirstChar { it.uppercase() } ?: ""

    internal fun nothing(p: Period) = CopilotAnswer(listOf(Msg("Nothing recorded for this period yet."), span(p)))
    internal fun span(p: Period) = Msg("Period: %1 to %2.", Arg.Day(p.start), Arg.Day(p.end))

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
                // The figure of the day comes first; what there is in all only explains it.
                if (s.total <= 0) Msg("Nothing left for today") else Msg("%1 today", Arg.Money(s.dailyAllowance)),
                if (s.total <= 0) Msg("Your cash is %1 short until your salary on %2, so every purchase now goes over the limit.", Arg.Money(-s.total), Arg.Day(s.nextSalary))
                else Msg("%1 in all until your salary on %2 · days covered: %3", Arg.Money(s.total), Arg.Day(s.nextSalary), Arg.Count(s.daysRemaining.toLong())),
            ),
            listOf(
                Breakdown("Money you have now", s.input.atHand), Breakdown("Bills before payday", -s.input.upcomingBills), Breakdown("Still to save", -s.input.savingsToGo),
                Breakdown("Still to set aside for bills", -s.input.fundsToGo), Breakdown("Kept for goals", -s.input.promised),
            ).filter { it.amount != 0L }, lead = true,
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

    internal fun budgetStatus(c: FinanceContext): CopilotAnswer {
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
        if (c.debts.none { it.balance > 0 }) {
            // Somebody without an entry in the list of debts may still pay installments, owe a friend, or have paid everything back.
            val all = Period(TimeRanges.monthOf(c.today).start.plusMonths(-11), c.today)
            val rows = planner.owed(c)
            val open = ActionProposal.Open(Msg(if (rows.isEmpty()) "Add a debt" else "Open %1", Arg.Term("Debts and loans")), "debts")
            if (rows.isEmpty() && planner.paidBack(all, c) == 0L && planner.lent(c) == 0L) return CopilotAnswer(listOf(Msg("No debts are recorded.")), proposals = listOf(open))
            return CopilotAnswer(planner.words(Planner.Topic.DEBT, all, c), rows.take(8), proposals = listOfNotNull(open, if (c.installments.any { !it.plan.done }) ActionProposal.Open(Msg("Open %1", Arg.Term("Installments and circles")), "commitments") else null))
        }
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

    /** Income on one side, and everything it became on the other. */
    private fun sankey(q: String, c: FinanceContext): CopilotAnswer {
        val p = if (rangeSaid(q)) rangeOf(q, c) else if (c.analytics.linesIn(c.period).isNotEmpty()) c.period else Period(TimeRanges.monthOf(c.today).start.plusMonths(-1), c.today)
        val s = c.analytics.sankey(p)
        if (s.total == 0L) return nothing(p)
        return CopilotAnswer(listOf(Msg("You received %1.", Arg.Money(c.analytics.income(p))), Msg("You spent %1, saved %2, and %3 is left over.", Arg.Money(c.analytics.expenses(p)), Arg.Money(c.analytics.saved(p)), Arg.Money(c.analytics.unspent(p))), span(p)),
            chart = AnswerChart(AnswerChart.Kind.SANKEY, s.targets.map { x -> ChartPoint(x.amount, label = x.to, color = x.color, look = x.categoryId?.let { Look(p, listOf(it), type = TxType.EXPENSE) }) }, sankey = s), made = true)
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
        val f = OutlookPlanner.plan(c, days).forecast
        return CopilotAnswer(
            listOf(
                Msg("If nothing changes, your balance in %1 days would be about %2.", Arg.Count(days.toLong()), Arg.Money(f.end)),
                Msg("Your lowest balance should be about %1 on %2.", Arg.Money(f.lowest.balance), Arg.Day(f.lowest.date)),
                Msg("This assumes that your bills, income and usual daily spending continue."),
            ),
            series = f.points.map { it.balance },
            proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Outlook")), "outlook")),
            next = listOf("Show my cash flow", "Report of all categories"),
        )
    }

    internal fun compare(q: String, c: FinanceContext): CopilotAnswer {
        val yearly = hits(q, "year") || hits(q, "سنة")
        val weekly = !yearly && (hits(q, "week") || hits(q, "أسبوع"))
        val whole = if (yearly) Period(CalendarDate.of(c.today.year, 1, 1), CalendarDate.of(c.today.year, 12, 31)) else if (weekly) TimeRanges.weekOf(c.today, c.firstWeekday) else c.period
        val before = if (yearly) Period(CalendarDate.of(c.today.year - 1, 1, 1), CalendarDate.of(c.today.year - 1, 12, 31)) else if (weekly) TimeRanges.weekOf(c.today.plusDays(-7), c.firstWeekday) else c.cycle.previous(c.period)
        // Compare the same number of days, otherwise a half-finished month always looks good.
        val days = whole.dayIndex(c.today)
        val a = Period(whole.start, whole.start.plusDays(days - 1))
        val b = Period(before.start, minOf(before.end, before.start.plusDays(days - 1)))
        // "Compare my groceries with last month" is about that category and what belongs to it.
        val one = findCategories(withoutShop(q, c), c.categories).firstOrNull()
        val now = if (one == null) c.analytics.expenses(a) else c.analytics.spendIn(a, listOf(one.id))
        val then = if (one == null) c.analytics.expenses(b) else c.analytics.spendIn(b, listOf(one.id))
        val change = MoneyMath.deltaBps(now, then) ?: return CopilotAnswer(listOf(Msg("You spent %1 so far. There is no earlier period to compare with.", Arg.Money(now))))
        val rows: List<Triple<Pair<String, Int>, Long?, Pair<Long, Long>>> = if (one == null) {
            val l = c.analytics.byCategory(a, b)
            (l + c.analytics.byCategory(b).filter { x -> l.none { it.categoryId == x.categoryId } }.map { it.copy(total = 0, previous = it.total) }).map { Triple(it.name to it.color, it.categoryId, it.total to it.previous) }
        } else (listOf(one) + c.categories.filter { it.parentId == one.id }).map { x ->
            fun own(p: Period) = c.analytics.linesIn(p).filter { !it.isIncome && it.categoryId == x.id }.sumOf { it.spend }
            Triple(x.name to 0, x.id, own(a) to own(b))
        }.filter { it.third != 0L to 0L }
        val shown = rows.sortedByDescending { maxOf(it.third.first, it.third.second) }.take(8)
        val names = if (yearly) listOf("This year", "Last year") else if (weekly) listOf("This week", "Last week") else if (c.period == TimeRanges.monthOf(c.today)) listOf("This month", "Last month") else listOf("This period", "The period before")
        return CopilotAnswer(
            listOfNotNull(
                one?.let { Msg("This is about %1.", Arg.Term(it.name)) },
                if (change >= 0) Msg("You spent %1, which is %2 more than the same days last period (%3).", Arg.Money(now), Arg.Percent(change), Arg.Money(then))
                else Msg("You spent %1, which is %2 less than the same days last period (%3).", Arg.Money(now), Arg.Percent(-change), Arg.Money(then)),
                span(a), Msg("Compared with: %1 to %2.", Arg.Day(b.start), Arg.Day(b.end)),
            ),
            rows.map { (n, id, v) -> Breakdown(n.first, v.first - v.second, n.second, Look(a, listOfNotNull(id), type = TxType.EXPENSE, uncategorized = id == null)) }.filter { it.amount != 0L }.sortedByDescending { MoneyMath.abs(it.amount) }.take(6),
            chart = if (shown.isEmpty()) null else AnswerChart(AnswerChart.Kind.COMPARE, shown.map { (n, id, v) -> ChartPoint(v.first, label = n.first, other = v.second, color = n.second, look = Look(a, listOfNotNull(id), type = TxType.EXPENSE, uncategorized = id == null)) }, names = names),
            made = true,
        )
    }

    private fun spending(q: String, c: FinanceContext, payees: Collection<String>): CopilotAnswer {
        val p = rangeOf(q, c)
        val found = findCategories(withoutShop(q, c), c.categories)
        if (found.isNotEmpty()) {
            val ids = found.map { it.id }
            val total = c.analytics.spendIn(p, ids)
            val share = MoneyMath.ratioBps(total, c.analytics.spend(p))
            val messages = arrayListOf(if (found.size == 1) Msg("You spent %1 on %2.", Arg.Money(total), Arg.Term(found[0].name)) else Msg("You spent %1 on %2 and %3.", Arg.Money(total), Arg.Term(found[0].name), Arg.Term(found[1].name)))
            if (share != null && total > 0) messages += Msg("That is %1 of all spending in this period.", Arg.Percent(share))
            messages += span(p)
            val by = c.analytics.linesIn(p).filter { !it.isIncome && (it.categoryId in ids || c.analytics.topLevel(it.categoryId) in ids) }
                .groupBy { it.payee.ifBlank { c.analytics.category(it.categoryId)?.name ?: found[0].name } }.map { (k, v) -> Breakdown(k, v.sumOf { it.spend }, look = Look(p, ids, v[0].payee.trim().ifEmpty { null }, type = TxType.EXPENSE)) }.sortedByDescending { it.amount }.take(6)
            val usual = c.analytics.categoryAverages(c.today)[ids[0]]?.second ?: 0L
            val free = found.size == 1 && usual > 0 && c.budgets.none { b -> b.budget.categoryIds.isEmpty() || ids[0] in b.budget.categoryIds }
            val limit = if (c.period.days in 28..31) usual else MoneyMath.mulDiv(usual, c.period.days * 12L, 365)
            return CopilotAnswer(messages, by, proposals = if (free && limit > 0) listOf(ActionProposal.CreateBudgets(Msg("Set a budget of %1 for %2", Arg.Money(limit), Arg.Term(found[0].name)), mapOf(ids[0] to limit))) else emptyList(), next = listOf("Month by month", "And last month?", "On average?"))
        }
        findPayee(q, payees)?.let { name ->
            val m = c.analytics.merchants(p).firstOrNull { it.name.lowercase() == name } ?: return nothing(p)
            return CopilotAnswer(listOf(Msg("You spent %1 at %2 over %3 visits.", Arg.Money(m.total), Arg.Text(m.name), Arg.Count(m.visits.toLong())), span(p)))
        }
        // A name that is not in the ledger must not be answered with the total of everything.
        Regex("""\b(?:on|at)\s+([a-z]{3,})""").findAll(q).map { it.groupValues[1] }.firstOrNull { it !in TIME_WORDS }?.let {
            return CopilotAnswer(listOf(Msg("I found no category or shop called %1 in your entries.", Arg.Text(it))))
        }
        val rows = c.analytics.spentBy(p)
        if (rows.isEmpty()) return nothing(p)
        return CopilotAnswer(
            listOf(Msg("You spent %1. The biggest category was %2 at %3.", Arg.Money(c.analytics.expenses(p)), Arg.Term(rows[0].name), Arg.Money(rows[0].total)), span(p)),
            rows.take(8).map { Breakdown(it.name, it.total, it.color, look(it, p)) },
            chart = ring(rows, p), next = listOf("Month by month", "And last month?", "Compare with last month"),
        )
    }

    /** "Noori Food" is a shop, so the food in its name does not mean groceries. */
    internal fun withoutShop(q: String, c: FinanceContext): String {
        val shop = findPayee(q, payeesOf(c)) ?: return q
        return if (c.categories.any { it.name.equals(shop, true) || shownName(it.name).equals(shop, true) }) q else q.replace(shop, " ")
    }

    private fun findCategories(q: String, categories: List<Category>): List<Category> {
        val expense = categories.filter { it.kind == CategoryKind.EXPENSE && it.name.length > 2 }
        expense.sortedByDescending { it.name.length }.firstOrNull { hits(q, it.name.lowercase(), true) || hits(q, shownName(it.name).lowercase(), true) }?.let { return listOf(it) }
        val names = aliases.firstOrNull { (w, _) -> w.any { hits(q, it, true) } }?.second ?: return emptyList()
        return names.mapNotNull { n -> expense.firstOrNull { it.name == n } }.let { l -> l.filter { x -> l.none { it.id == x.parentId } } }
    }

    /** Every category the question names. Longer names go first, so "Phone and internet" does not also bring "Phone". */
    internal fun categoriesIn(q: String, categories: List<Category>): List<Category> {
        var rest = q
        val out = ArrayList<Pair<Int, Category>>()
        for (c in categories.filter { it.kind == CategoryKind.EXPENSE && !it.archived && it.name.length > 2 }.sortedByDescending { maxOf(it.name.length, shownName(it.name).length) }) {
            val word = listOf(c.name.lowercase(), shownName(c.name).lowercase()).firstOrNull { hits(rest, it, true) } ?: continue
            out += q.indexOf(word) to c
            rest = rest.replace(word, " ")
        }
        return if (out.isEmpty()) findCategories(q, categories) else out.sortedBy { it.first }.map { it.second }
    }

    internal fun payeeIn(q: String, c: FinanceContext): String? = findPayee(q, payeesOf(c))

    internal fun findPayee(q: String, payees: Collection<String>): String? = payees.sortedByDescending { it.length }.firstOrNull { hits(q, it, true) }

    /** True when the question names a time itself. */
    internal fun rangeSaid(q: String): Boolean = RANGES.any { it.containsMatchIn(q) } || Regex("""\b(?:last|past)\s+\d""").containsMatchIn(q)

    internal fun rangeOf(q: String, c: FinanceContext): Period {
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
        /** Short words of the help that nobody means when they type them in a question about money. */
        private val SHORT = setOf("n", "r", "u", "exp", "sub", "inc", "acc", "bal", "mo")
        private val ORDERED = Regex("""^(?:please |can you |could you |i want(?: you)? to |من فضلك )*(?:make|create|add|set up|setup|set|delete|remove|cancel|edit|change|update|rename|pause|resume|reactivate|deduct|take|transfer|schedule|automate|register|always|whenever|when i|every (?:month|week|day|year)|أضف|اضف|أنشئ|انشئ|احذف|امسح|غيّر|غير|عدّل|عدل|اجعل|سوي|كل ما|كلما)(?![\p{L}])(?=.*\b(?:debts?|loans?|installments?|mortgage|rules?|subscriptions?|bills?|expenses?|incomes?|entry|entries|accounts?|categor(?:y|ies)|goals?|limits?|shortcuts?|monthly|months|reminders?|circles?|theme|toolbar|home)\b|.*(?:دين|قرض|قسط|أقساط|قاعدة|اشتراك|فاتورة|مصروف|حساب|فئة|هدف|حد|شهر))""")
        private val WORLD = Regex("""^(?:who|what|when|where|why|how|which|is|are|was|were|does|did|can|tell me|من|ما|متى|أين|اين|لماذا|كيف|كم|هل)(?![\p{L}])""")
        private val OWN = Regex("""\b(?:my|mine|me|i|i'm|we|our|mizan|app|today|spend|spent|budget|limit|account|entry|entries)\b|ميزان|راتبي|حسابي|صرفت|عندي""")
        private val TOLD = Regex("""\b(?:chart|graph|pie|plot|report|joke|laugh|sense|up my mind|plan|summary|forecast|sure|unused|50/30/20|budgets? for me|difference)\b|رسم|مخطط|تقرير|نكتة""")
        private val COMPARING = Regex("difference between|(?:credit|debit) card or|differ from|\\bvs\\b|\\bversus\\b|الفرق بين")
        private val MEANING = Regex("^(?:what is|what's|whats|what are|what does|how does|how do|tell me about|teach me about|define|explain|meaning of|ما هو|ما هي|ما معني|اشرح|عرف)(?: an?| the)? ")
        private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        private val GREETINGS = setOf("hi", "hello", "hey", "thanks", "thank you", "help", "what can you do", "what can i ask")
        private val ENTRY = Regex("""^(?:i\s+)?(?:paid|bought|spent|add)\b.*\d""")
        /** "50 coffee and 120 gas": figures with what they were for, and no question around them. */
        private val SEVERAL = Regex("""[\d.,]+k?\s+\p{L}+(?:\s\p{L}+){0,3}(?:\s*(?:,|،|\+|\sand\s|\sو)\s*[\d.,]+k?\s+\p{L}+(?:\s\p{L}+){0,3})+[.!]?""")
        private val FOLLOW = Regex("""^(?:and\s+for|and\s+in|and\s+on|and\s+at|and|what about|how about|same for|also|then|وماذا عن|ماذا عن|وماذا|و(?=ال|في|عن|آخر|هذا|هذه))\s*""")
        /** These make no sense alone, but do after another question. */
        private val FOLLOW_WHOLE = setOf("last month", "this month", "last week", "this week", "this year", "last year", "yesterday", "today", "month by month", "on average", "per month", "over time", "الشهر الماضي", "هذا الشهر", "الأسبوع الماضي", "هذه السنة", "السنة الماضية", "شهراً بشهر", "في المتوسط")
        private val RANGES = listOf(
            Regex("""(?:in\s+|during\s+)?(?:the\s+)?(?:last|past|this|current|previous)\s+(?:\d{1,3}\s+)?(?:day|week|month|year)s?"""), Regex("""\b(?:today|yesterday|all time)\b"""),
            Regex("""(?:\bin\s+)(?:january|february|march|april|may|june|july|august|september|october|november|december)|\b(?:january|february|april|june|july|august|september|october|november|december)\b"""),
            Regex("(?:هذا |هذه )?(?:اليوم|أمس|الشهر|الأسبوع|السنة)(?: الماضي| الماضية)?"),
        )
        private val VIEWS = setOf(Intent.TREND, Intent.AVERAGE, Intent.COUNT, Intent.LAST, Intent.COMPARE)
        /** Words of the question before that would pull the answer back to the old view. */
        private val VIEW_WORDS = listOf("month by month", "on average", "per month", "each month", "over time", "how many times", "how often", "compare", "trend", "report", "breakdown", "شهراً بشهر", "شهرياً", "شهريا", "كل شهر", "في المتوسط", "تقرير")
        private val WHOLE = setOf("goal", "goals", "lent", "cost", "edit", "lost", "slow", "leak", "vs", "stocks", "remove", "error")
        private val TIME_WORDS = setOf("average", "the", "this", "that", "last", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "weekends", "everything", "all", "things", "stuff", "least", "most", "what", "my")
        /** Payees with these names would match nearly every question. */
        private val COMMON = setOf("the", "money", "today", "month", "week", "year", "spend", "spent", "much", "how", "and", "for", "shop", "last", "this")

        private val SANKEY = listOf("sankey", "money flow", "flow of my money", "flow chart", "flow of money", "where the money went", "مخطط التدفق", "تدفق المال")
        internal val AS = Regex("""\s+as (?:an? )?(?:pie|donut|table|list|line|bars|grouped bars|stacked bars|ring)(?: chart)?[.?!]?$""", RegexOption.IGNORE_CASE)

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

        internal fun distance(a: String, b: String): Int {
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
