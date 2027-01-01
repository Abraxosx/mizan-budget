package app.mizan.core.domain

import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.TimeRanges

/** Money that went back to somebody: an entry, or a payment that was only noted. [amount] is in the main currency. */
data class PaidBack(val date: app.mizan.core.math.CalendarDate, val amount: Long, val transactionId: Long?, val installment: Boolean = false)

/** One piece of an answer to several questions at once. */
data class AnswerPart(val title: String, val answer: CopilotAnswer)

/**
 * Answers sentences that ask for more than one thing. Every subject that is named gets its figures from the place that keeps them,
 * and one that is empty is said to be empty. It is never a reason to leave out the others.
 */
internal class Planner(private val book: Copilot) {
    /** [name] is what charts and lists call it. */
    enum class Topic(val name_: String, val page: String, val pageName: String, val words: List<String>) {
        SAVINGS("Savings", "savings", "Savings", listOf("savings", "saving", "saved", "put aside", "set aside", "مدخرات", "ادخار", "توفير", "وفرت", "ادخرت", "پاشەکەوت")),
        DEBT("Debts", "debts", "Debts and loans", listOf("debt", "debts", "loan", "loans", "owe", "ديون", "ديني", "الدين", "قرض", "قروض", "قەرز")),
        INSTALLMENTS("Installments", "commitments", "Installments and circles", listOf("installment", "installments", "instalment", "instalments", "اقساط", "قسط")),
        INCOME("Income", "insights", "Insights", listOf("income", "salary", "earnings", "دخل", "راتب", "داهات", "مووچە")),
        SPENDING("Expenses", "insights", "Insights", listOf("spending", "expense", "expenses", "spendings", "costs", "مصاريف", "مصروف", "نفقات", "خەرجی")),
        LEFT("Left over", "insights", "Insights", listOf("left over", "leftover", "unspent")),
        BALANCE("Balance", "accounts", "Accounts", listOf("balance", "balances", "account balances", "رصيد", "ارصدة")),
        NET_WORTH("Net worth", "accounts", "Accounts", listOf("net worth", "networth", "صافي الثروة")),
        GOALS("Goals", "goals", "Goals", listOf("goal", "goals", "savings goal", "savings goals", "saving goals", "اهداف")),
        BILLS("Bills", "recurring", "Bills and income", listOf("bill", "bills", "subscription", "subscriptions", "فواتير", "اشتراكات")),
        INVESTMENTS("Investments", "assets", "Investments", listOf("investment", "investments", "portfolio", "crypto", "استثمارات"));

        /** Has a sum for every period. The others only say how much there is today. */
        val flows: Boolean get() = this <= LEFT || this == BILLS
    }

    /** The subjects in the order in which they are named. Longer names win, so a savings goal is a goal and no savings. */
    fun topics(question: String): List<Topic> {
        var q = question
        val out = ArrayList<Pair<Int, Topic>>()
        for ((t, w) in Topic.entries.flatMap { t -> t.words.map { t to it } }.sortedByDescending { it.second.length }) {
            if (!Copilot.hits(q, w, whole = true)) continue
            val at = question.indexOf(w).let { if (it < 0) KnowledgeBase.fold(question).indexOf(KnowledgeBase.fold(w)) else it }
            if (out.none { it.second == t }) out += at to t
            if (w[0] < '\u0600') q = q.replace(Regex("(?<![a-z])" + Regex.escape(w) + "(?![a-z])"), " ") else q = KnowledgeBase.fold(q).replace(KnowledgeBase.fold(w), " ")
        }
        return out.sortedBy { it.first }.map { it.second }
    }

    fun flow(t: Topic, p: Period, c: FinanceContext): Long = when (t) {
        Topic.SAVINGS -> c.analytics.saved(p)
        Topic.DEBT -> paidBack(p, c)
        Topic.INSTALLMENTS -> c.paidBack.filter { it.installment && it.date in p }.sumOf { it.amount }
        Topic.INCOME -> c.analytics.income(p)
        Topic.SPENDING -> c.analytics.expenses(p)
        Topic.LEFT -> c.analytics.unspent(p)
        Topic.BILLS -> c.analytics.linesIn(p).filter { it.bill && !it.isIncome }.sumOf { it.spend }
        else -> 0L
    }

    /** Payments of debts and installments, and entries under a category for debts. What is both counts once. */
    fun paidBack(p: Period, c: FinanceContext): Long {
        val entries = c.analytics.debtEntries(p)
        return entries.values.sum() + c.paidBack.filter { it.date in p && (it.transactionId == null || it.transactionId !in entries) }.sumOf { it.amount }
    }

    fun owed(c: FinanceContext): List<Breakdown> = c.debts.filter { it.balance > 0 }.map { Breakdown(it.name, it.balance) } + installments(c) +
        c.ious.filter { it.settledOn == null && it.amount < 0 && it.currency == c.currency }.groupBy { it.person.trim() }.map { (n, l) -> Breakdown(n, -l.sumOf { it.amount }) }
    private fun installments(c: FinanceContext) = c.installments.filter { !it.plan.done }.map { Breakdown(it.name, c.toBase(it.accountId, it.plan.remaining)) }
    /** What others owe to the owner of this phone. */
    fun lent(c: FinanceContext): Long = c.lent.sumOf { it.balance } + c.ious.filter { it.settledOn == null && it.amount > 0 && it.currency == c.currency }.sumOf { it.amount }

    fun stock(t: Topic, c: FinanceContext): Long? = when (t) {
        Topic.SAVINGS -> SavingsAnalytics.total(c.balances, c.goals)
        Topic.DEBT -> owed(c).sumOf { it.amount }
        Topic.INSTALLMENTS -> installments(c).sumOf { it.amount }
        Topic.BALANCE -> c.liquid
        Topic.NET_WORTH -> c.netWorth
        Topic.GOALS -> c.goals.sumOf { it.saved }
        Topic.INVESTMENTS -> c.assets.values.flatMap { it.views }.sumOf { it.base }
        else -> null
    }

    private fun page(t: Topic): ActionProposal = ActionProposal.Open(Msg("Open %1", Arg.Term(t.pageName)), t.page)

    /** The sentences about one subject. They always say something, also when there is nothing. */
    fun words(t: Topic, p: Period, c: FinanceContext): List<Msg> {
        val sum = flow(t, p, c)
        fun during(some: Msg, none: String) = if (sum != 0L) some else Msg(none, Arg.Day(p.start), Arg.Day(p.end))
        val (a, b) = Arg.Day(p.start) to Arg.Day(p.end)
        return when (t) {
            Topic.SAVINGS -> listOfNotNull(
                stock(t, c)!!.takeIf { it != 0L }?.let { Msg("You have %1 in savings in all.", Arg.Money(it)) },
                if (sum < 0) Msg("You took %1 out of your savings from %2 to %3.", Arg.Money(-sum), a, b) else during(Msg("You saved %1 from %2 to %3.", Arg.Money(sum), a, b), "No savings are recorded from %1 to %2."),
            )
            Topic.DEBT -> listOfNotNull(
                owed(c).let { l -> if (l.isEmpty()) Msg("You owe nothing at the moment.") else Msg("You still owe %1 in all.", Arg.Money(l.sumOf { it.amount })) },
                during(Msg("You paid back %1 from %2 to %3.", Arg.Money(sum), a, b), "No payments of debts are recorded from %1 to %2."),
                lent(c).takeIf { it > 0 }?.let { Msg("Others owe you %1.", Arg.Money(it)) },
            )
            Topic.INSTALLMENTS -> installments(c).let { l -> listOf(if (l.isEmpty()) Msg("You have no open installments.") else Msg("You still have %1 to pay on %2 installment plans.", Arg.Money(l.sumOf { it.amount }), Arg.Count(l.size.toLong()))) } +
                listOfNotNull(if (sum > 0) Msg("You paid %1 in installments from %2 to %3.", Arg.Money(sum), a, b) else null)
            Topic.INCOME -> listOf(during(Msg("You received %1 from %2 to %3.", Arg.Money(sum), a, b), "No income is recorded from %1 to %2."))
            Topic.SPENDING -> listOf(during(Msg("You spent %1 from %2 to %3.", Arg.Money(sum), a, b), "No expenses are recorded from %1 to %2."))
            Topic.LEFT -> listOf(if (sum >= 0) Msg("%1 is left over, neither spent nor saved.", Arg.Money(sum)) else Msg("You used %1 more than you received.", Arg.Money(-sum)))
            Topic.BALANCE -> listOf(Msg("You have %1 available across %2 accounts.", Arg.Money(c.liquid), Arg.Count(c.balances.count { it.account.type.liquid && !it.account.archived }.toLong())))
            Topic.NET_WORTH -> listOf(Msg("Your net worth is %1.", Arg.Money(c.netWorth)))
            Topic.GOALS -> if (c.goals.isEmpty()) listOf(Msg("You have no goals yet.")) else c.goals.take(4).map { Msg("%1: %2 of %3 saved.", Arg.Text(it.name), Arg.Money(it.saved), Arg.Money(it.target)) }
            Topic.BILLS -> c.recurring.filter { it.active && it.type == TxType.EXPENSE }.let { l -> listOf(if (l.isEmpty()) Msg("No recurring bills are tracked yet.") else Msg("Your bills cost %1 a month.", Arg.Money(l.sumOf { c.toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) }))) }
            Topic.INVESTMENTS -> stock(t, c)!!.let { v -> listOf(if (v == 0L) Msg("You have not added any coins, shares or gold yet.") else Msg("Your investments are worth %1.", Arg.Money(v))) }
        }
    }

    private fun rows(t: Topic, c: FinanceContext): List<Breakdown> = when (t) {
        Topic.SAVINGS -> c.balances.filter { it.account.savings && !it.account.archived && it.base != 0L }.map { Breakdown(it.account.name, it.base, it.account.color) } + SavingsAnalytics.countedGoals(c.goals, c.balances.map { it.account }).filter { it.saved != 0L }.map { Breakdown(it.name, it.saved, it.color) }
        Topic.DEBT -> owed(c)
        Topic.INSTALLMENTS -> installments(c)
        Topic.BALANCE -> c.balances.filter { it.account.type.liquid && !it.account.archived }.map { Breakdown(it.account.name, it.base, it.account.color) }
        Topic.GOALS -> c.goals.map { Breakdown(it.name, it.saved, it.color) }
        else -> emptyList()
    }.sortedByDescending { it.amount }

    /** Null when the sentence is about one thing that has its own answer. */
    fun answer(q: String, c: FinanceContext): CopilotAnswer? {
        if (EXPLAIN.containsMatchIn(q)) return null
        val topics = topics(q)
        val drawing = ChartMaker.drawing(q)
        val monthly = MONTHLY.any { Copilot.hits(q, it) }
        val named = if (drawing && topics.isNotEmpty()) categories(q, topics, c) else emptyList()
        if (topics.size + named.size >= 2) return several(topics, named, q, c, drawing, monthly)
        val one = topics.singleOrNull() ?: return null
        return when {
            one == Topic.SAVINGS && !c.analytics.savesAnything && stock(one, c) == 0L -> null
            one == Topic.SAVINGS && (drawing || monthly) -> months(listOf(one), q, c)
            (one == Topic.DEBT || one == Topic.INSTALLMENTS) && monthly -> months(listOf(one), q, c)
            one in setOf(Topic.DEBT, Topic.INSTALLMENTS, Topic.BALANCE, Topic.GOALS) && drawing -> parts(one, q, c)
            one == Topic.INSTALLMENTS && ASKED.containsMatchIn(q) -> CopilotAnswer(words(one, range(q, c), c), rows(one, c).take(8), proposals = listOf(page(one)))
            else -> null
        }
    }

    /** "Savings and groceries": categories that are named beside a subject. The ones that only carry the name of the subject are not. */
    private fun categories(q: String, topics: List<Topic>, c: FinanceContext): List<Category> {
        val rest = topics.flatMap { it.words }.sortedByDescending { it.length }.fold(q) { t, w -> if (w[0] < '\u0600') t.replace(Regex("(?<![a-z])" + Regex.escape(w) + "(?![a-z])"), " ") else t.replace(w, " ") }
        return book.categoriesIn(book.withoutShop(rest, c), c.categories).filter { !c.analytics.isSaving(it.id) }
    }

    private fun range(q: String, c: FinanceContext): Period = if (book.rangeSaid(q)) book.rangeOf(q, c).let { Period(it.start, maxOf(it.start, minOf(it.end, c.today))) } else {
        // Without a time the last half year counts, from the first entry on. On the first of a month there would be nothing otherwise.
        val first = minOf(c.analytics.earliest ?: c.today, c.paidBack.minOfOrNull { it.date } ?: c.today, c.today)
        Period(maxOf(TimeRanges.monthOf(c.today).start.plusMonths(-5), TimeRanges.monthOf(first).start), c.today)
    }

    private fun several(topics: List<Topic>, named: List<Category>, q: String, c: FinanceContext, drawing: Boolean, monthly: Boolean): CopilotAnswer {
        if (monthly && topics.all { it.flows }) return months(topics, q, c, named)
        // A question about now is about this period. A chart needs some time to show.
        val p = if (drawing || book.rangeSaid(q)) range(q, c) else if (c.period.dayIndex(c.today) > MANY_DAYS) Period(c.period.start, c.today) else range(q, c)
        val messages = topics.flatMap { words(it, p, c) } + named.map { Msg("You spent %1 on %2.", Arg.Money(c.analytics.spendIn(p, listOf(it.id))), Arg.Term(it.name)) }
        // Sums of a period and what there is today are two kinds of figures, and one picture shows only one of them.
        val flows = topics.filter { it.flows }.map { it to flow(it, p, c) }
        val stocks = topics.mapNotNull { t -> stock(t, c)?.let { t to it } }
        val now = named.isEmpty() && stocks.size == topics.size && (flows.size < topics.size || !drawing && !book.rangeSaid(q) || flows.all { it.second == 0L })
        val values = (if (now) stocks else flows).map { (t, v) -> ChartPoint(v, label = t.name_, look = looks(t, p).takeIf { !now }) } + if (now) emptyList() else named.map { ChartPoint(c.analytics.spendIn(p, listOf(it.id)), label = it.name, color = it.color, look = Look(p, listOf(it.id), type = TxType.EXPENSE)) }
        val chart = values.takeIf { l -> l.size > 1 && l.any { it.value != 0L } }?.let { AnswerChart(AnswerChart.Kind.BARS, it) }
        val lists = if (drawing) emptyList() else topics.filter { it != Topic.BALANCE || topics.size == 2 }.flatMap { rows(it, c).take(4) }.take(8)
        return CopilotAnswer(
            messages + listOfNotNull(if (chart != null && now && drawing) Msg("The chart shows what there is today.") else null), lists, chart = chart?.let { it.view(shape(q, it)) }, made = chart != null,
            proposals = topics.distinctBy { it.page }.take(3).map(::page), next = if (flows.size == topics.size && !monthly) listOf(if (topics.toSet() == setOf(Topic.SAVINGS, Topic.DEBT)) "Savings and debts per month" else "Chart of ${topics.joinToString(" and ") { it.name_.lowercase() }} per month") else emptyList(),
        )
    }

    private fun looks(t: Topic, p: Period): Look? = when (t) {
        Topic.SAVINGS -> Look(p, bucket = app.mizan.core.math.Bucket.SAVINGS)
        Topic.INCOME -> Look(p, type = TxType.INCOME)
        Topic.SPENDING -> Look(p, type = TxType.EXPENSE)
        else -> null
    }

    /** One bar for each subject in every month. */
    private fun months(topics: List<Topic>, q: String, c: FinanceContext, named: List<Category> = emptyList()): CopilotAnswer {
        val whole = if (book.rangeSaid(q)) range(q, c) else range(q, c).let { r -> Period(maxOf(r.start, TimeRanges.monthOf(c.today).start.plusMonths(1 - book.monthsAsked(q, 6))), r.end) }
        val list = generateSequence(TimeRanges.monthOf(whole.start)) { TimeRanges.monthOf(it.end.plusDays(1)) }.takeWhile { it.start <= whole.end }.map { Period(maxOf(it.start, whole.start), minOf(it.end, whole.end)) }.toList()
        val columns: List<Pair<String, (Period) -> Long>> = topics.map { t -> t.name_ to { p: Period -> flow(t, p, c) } } + named.map { x -> x.name to { p: Period -> c.analytics.spendIn(p, listOf(x.id)) } }
        val points = list.map { p -> columns.map { it.second(p) }.let { v -> ChartPoint(if (v.size == 1) v[0] else v.sum(), TimeRanges.monthOf(p.start).start, parts = if (v.size == 1) emptyList() else v, look = if (columns.size == 1) looks(topics[0], p) else null) } }
        val messages = topics.flatMap { words(it, whole, c) } + named.map { Msg("You spent %1 on %2.", Arg.Money(c.analytics.spendIn(whole, listOf(it.id))), Arg.Term(it.name)) }
        val chart = if (points.all { x -> x.value == 0L && x.parts.all { it == 0L } }) null else AnswerChart(if (columns.size == 1) AnswerChart.Kind.BARS else AnswerChart.Kind.GROUPED, points, names = if (columns.size == 1) emptyList() else columns.map { it.first }, colors = if (columns.size == 1) emptyList() else topics.map { 0 } + named.map { it.color })
        return CopilotAnswer(messages, chart = chart?.let { it.view(shape(q, it)) }, made = chart != null, proposals = topics.distinctBy { it.page }.take(3).map(::page))
    }

    /** What one subject is made of: every debt, every account, every goal. */
    private fun parts(t: Topic, q: String, c: FinanceContext): CopilotAnswer {
        val l = rows(t, c).filter { it.amount != 0L }.let { all -> if (all.size <= MOST) all else all.take(MOST - 1) + Breakdown(Analytics.OTHER, all.drop(MOST - 1).sumOf { it.amount }) }
        val messages = words(t, range(q, c), c)
        // Nothing is owed any more, but it was paid back: then the payments are the picture.
        if (l.isEmpty()) return if (t == Topic.DEBT && paidBack(range(q, c), c) > 0) months(listOf(t), q, c) else CopilotAnswer(messages, proposals = listOf(page(t)))
        val chart = AnswerChart(if (l.size > 1 && l.all { it.amount > 0 }) AnswerChart.Kind.RING else AnswerChart.Kind.RANKED, l.map { ChartPoint(it.amount, label = it.label, color = it.color) })
        return CopilotAnswer(messages, chart = chart.view(shape(q, chart)), made = true, proposals = listOf(page(t)))
    }

    /** How the sentence wants it drawn, if that is possible with these figures. */
    fun shape(q: String, c: AnswerChart): AnswerChart.Kind = ChartMaker.kind(q)?.takeIf { it in c.options } ?: c.kind

    companion object {
        private const val MOST = 8
        /** From this day of a period on, it is long enough to answer with it alone. */
        private const val MANY_DAYS = 7
        private val MONTHLY = listOf("per month", "by month", "monthly", "each month", "every month", "month by month", "over time", "trend", "history of", "شهريا", "كل شهر", "حسب الشهر")
        private val EXPLAIN = Regex("""\b(?:difference between|what is an?|explain|should i|how do i|how to|how can i)\b|الفرق بين|اشرح|كيف""")
        private val ASKED = Regex("""\b(?:how much|how many|show|list|what|my|do i|total)\b|كم|ما|اعرض""")
        /** A piece that can be asked alone. */
        private val QUESTION = Regex("""^(?:so |ok |please |pls |and |also |then |can you )*(?:how|what|when|which|where|who|show|chart|graph|draw|plot|list|tell me|give me|is|are|do|does|did|can i|am i|whats|كم|متى|ما|اين|أين|هل|اعرض|أرني|ارسم|من)(?![\p{L}])""")
        private val BREAK = Regex("""[?؟;\n]+\s*|\s*[,،.]\s+(?=\D)|\s+(?:and then|and also|and|also|then|plus|ثم)\s+|\s+و\s*(?=كم|متى|ما |أين|اين|هل|اعرض|أرني|ارسم)""")

        private val ORDER = Regex("""^(?:so |ok |please |pls |and |also |then |can you |could you )*(?:add|log|record|note|i spent|i paid|i got|i received|spent|paid|pay|move|transfer|set|change|edit|update|rename|delete|remove|create|make|switch|put|hide|raise|lower|mark|أضف|اضف|سجل|احذف|انقل|غير|غيّر|حول|ادفع)(?![\p{L}])""")
        private fun asks(x: String) = QUESTION.containsMatchIn(x.lowercase()) || ChartMaker.drawing(x.lowercase())

        /** "Add 5,000 for lunch and show my savings" is something to do and something to answer, one after the other. */
        fun turns(question: String): List<String> {
            val out = ArrayList<String>()
            var from = 0
            for (x in BREAK.split(question).map { it.trim(' ', '.', ',', '!', '،') }.filter { it.isNotEmpty() }) {
                val at = question.indexOf(x, from)
                if (out.isNotEmpty() && !asks(x) && !ORDER.containsMatchIn(x.lowercase())) { val start = question.lastIndexOf(out.last(), at); out[out.lastIndex] = question.substring(start, at + x.length) } else out += x
                from = at + x.length
            }
            val orders = out.count { !asks(it) && ORDER.containsMatchIn(it.lowercase()) }
            return if (out.size in 2..5 && orders in 1 until out.size && out.count(::asks) + orders == out.size) out else listOf(question)
        }

        /** "What is my balance and when is rent due?" is two questions. One that leans on the other stays whole. */
        fun pieces(question: String): List<String> {
            val l = BREAK.split(question).map { it.trim(' ', '.', ',', '!', '،') }.filter { it.isNotEmpty() }
            if (l.size < 2) return listOf(question)
            val out = ArrayList<String>()
            // What cannot stand alone belongs to the piece before it, with the words that were between them.
            var from = 0
            for (x in l) {
                val at = question.indexOf(x, from)
                if (out.isNotEmpty() && !QUESTION.containsMatchIn(x.lowercase())) { val start = question.indexOf(out.last().take(1), 0).let { question.lastIndexOf(out.last()) }; out[out.lastIndex] = question.substring(start, at + x.length) } else out += x
                from = at + x.length
            }
            return if (out.size in 2..5 && QUESTION.containsMatchIn(out[0].lowercase())) out else listOf(question)
        }
    }
}

/** Reads what was typed in a hurry. Only for finding out what is meant: names in the ledger and figures are never touched. */
internal object Shorthand {
    private val SLANG: Map<String, String> = """
        n=and; nd=and; adn=and; &=and; u=you; r=are; ur=your; hw=how; hwo=how; howmuch=how much; mch=much; mutch=much; muhc=much; mny=many; wat=what; wht=what; wut=what; wats=what is; whats=what is; wher=where; whr=where; wen=when; whn=when;
        abt=about; pls=please; plz=please; gimme=give me; shw=show; sho=show; lemme=let me; tdy=today; 2day=today; tmrw=tomorrow; yday=yesterday; wk=week; wks=weeks; mth=month; mnth=month; mnths=months; mo=month; yr=year; yrs=years; lst=last; ths=this; dis=this; da=the; teh=the;
        dept=debt; depts=debts; det=debt; dets=debts; detb=debt; dbt=debt; inc=income; incom=income; exp=expenses; expence=expense; expences=expenses; xpenses=expenses; sub=subscription; subs=subscriptions; insta=installments; savs=savings; sav=savings; chrt=chart; graf=graph; grph=graph; bal=balance; acc=account; accs=accounts; acct=account;
        moeny=money; mony=money; mney=money; spnt=spent; spend't=spent; cmpare=compare; comprae=compare; b4=before; rn=now; atm=now; wanna=want to; gonna=going to;
        شكد=كم; شگد=كم; اشكد=كم; شقد=كم; قديش=كم; چەند=كم; شنو=ما; شنوو=ما; وين=أين; فلوسي=رصيد
    """.split(';').map { it.trim() }.filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }

    /** Words that are often typed without their vowels. */
    private val CORE = listOf("savings", "saving", "debts", "debt", "loans", "loan", "spending", "expenses", "expense", "income", "salary", "balance", "installments", "installment", "subscriptions", "subscription", "investments", "budget", "budgets", "goals", "bills", "accounts", "account", "groceries", "month", "chart", "graph", "compare", "worth", "money", "total", "report", "weekly", "monthly", "forecast")
    private fun bones(w: String) = w.first() + w.drop(1).filter { it !in "aeiou" }.fold("") { s, c -> if (s.endsWith(c)) s else s + c }
    private val BONES: Map<String, String> = CORE.reversed().associateBy(::bones)

    fun expand(q: String, known: (String) -> Boolean): String = Regex("""[\p{L}\p{N}\p{M}&']+""").replace(q) { m ->
        val w = m.value
        // Before a figure "exp" and the like may be part of a name, so known words always win.
        if (known(w)) w else SLANG[w] ?: if (w.length >= 3 && w.all { it in 'a'..'z' } && w.drop(1).count { it in "aeiou" } <= 1) BONES[bones(w)] ?: w else w
    }
}

/** What a sentence is made of, for whoever shows or keeps it. */
object Sentence {
    /** What is asked and what is to be done in one sentence, one piece for each, in their order. */
    fun turns(question: String): List<String> = Planner.turns(question)

    /** The question of a chart without how it is drawn. */
    fun undrawn(question: String): String = question.trim().replace(Copilot.AS, "").trim()
    /** The same question, so that it is drawn as [c] is. Kept and pinned charts are worked out again from it. */
    fun drawn(question: String, c: AnswerChart): String = undrawn(question) + when (c.kind) {
        AnswerChart.Kind.BARS -> if (c.points.any { it.parts.isNotEmpty() }) " as stacked bars" else " as bars"
        AnswerChart.Kind.RING -> " as a pie"; AnswerChart.Kind.LINE -> " as a line"; AnswerChart.Kind.RANKED -> " as a list"
        AnswerChart.Kind.GROUPED -> " as grouped bars"; AnswerChart.Kind.TABLE -> " as a table"; else -> ""
    }
}
