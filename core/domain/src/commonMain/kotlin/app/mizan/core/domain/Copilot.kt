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
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.PayoffStrategy
import app.mizan.core.math.Period
import app.mizan.core.math.RangeKind
import app.mizan.core.math.SafeToSpend
import app.mizan.core.math.TimeRanges

/** A change the user can accept with one tap. Nothing happens before that tap. */
sealed interface ActionProposal {
    val label: Msg

    data class CreateBudgets(override val label: Msg, val limits: Map<Long, Long>) : ActionProposal
    data class MoveToGoal(override val label: Msg, val budgetId: Long, val goalId: Long, val amount: Long) : ActionProposal
    data class CreateGoal(override val label: Msg, val goal: Goal) : ActionProposal
    data class CreateRecurring(override val label: Msg, val item: RecurringItem) : ActionProposal
    data class QueuePurchase(override val label: Msg, val name: String, val amount: Long) : ActionProposal
    data class Open(override val label: Msg, val destination: String) : ActionProposal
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
) {
    val liquid: Long get() = balances.filter { it.account.type.liquid && !it.account.archived }.sumOf { it.base }
    val netWorth: Long get() = balances.filter { it.account.includeInNetWorth }.sumOf { it.base }

    fun forecast(days: Int, purchase: Long = 0): Forecast {
        val everyday = maxOf(0L, analytics.averageSpend(today) - recurring.filter { it.active && it.type == TxType.EXPENSE }.sumOf { toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) })
        return ForecastMath.project(
            liquid, today, days,
            ScheduleBuilder.upcoming(recurring, Period(today.plusDays(1), today.plusDays(days)), toBase),
            everyday / 30, purchase,
        )
    }
}

/**
 * Deterministic assistant. It recognises the question, asks the math engine and returns sentences
 * whose figures all come from the ledger. The optional language model only rewords the result.
 */
class Copilot(private val knowledge: KnowledgeBase) {

    enum class Intent { AFFORD, SAFE, NET_WORTH, BALANCE, MERCHANTS, SUBSCRIPTIONS, BUDGET_PLAN, BUDGET_STATUS, DEBT, RUNWAY, FORECAST, SAVINGS, INCOME, COMPARE, SPENDING, CHECKUP, HELP }

    private val words: List<Pair<Intent, List<String>>> = listOf(
        Intent.AFFORD to listOf("can i buy", "can i afford", "afford", "should i buy", "هل أستطيع شراء", "أقدر أشتري", "اقدر اشتري", "دەتوانم بکڕم", "ئەتوانم بکڕم"),
        Intent.HELP to listOf("how do i", "how to", "how can i", "what is a", "what does", "explain", "import csv", "كيف", "اشرح", "ما هو", "ما هي", "چۆن", "چییە", "ڕوونبکەرەوە"),
        Intent.SAFE to listOf("safe to spend", "left to spend", "daily allowance", "how much can i spend", "spend today", "كم أستطيع أن أصرف", "كم اصرف", "المتاح للصرف", "چەند خەرج بکەم", "چەند دەتوانم خەرج"),
        Intent.NET_WORTH to listOf("net worth", "صافي الثروة", "سامانی پوخت", "سەرمایەی پوخت"),
        Intent.SUBSCRIPTIONS to listOf("subscription", "recurring", "bills", "اشتراك", "فواتير", "بەشداریکردن", "پسوولە"),
        Intent.MERCHANTS to listOf("merchant", "where do i spend", "which shop", "stores", "أين أصرف", "المتاجر", "لە کوێ خەرج", "فرۆشگا"),
        Intent.BUDGET_PLAN to listOf("50/30/20", "create budget", "make a budget", "make me a budget", "suggest budget", "plan my budget", "أنشئ ميزانية", "اقترح ميزانية", "بودجە دروست", "بودجەیەک دروست"),
        Intent.DEBT to listOf("debt", "loan", "snowball", "avalanche", "دين", "ديون", "قرض", "قەرز"),
        Intent.RUNWAY to listOf("runway", "emergency", "how long would my money last", "طوارئ", "فریاکەوتن", "حاڵەتی نائاسایی"),
        Intent.FORECAST to listOf("forecast", "predict", "next month", "end of month", "in 30 days", "in 60 days", "in 90 days", "توقع", "الشهر القادم", "پێشبینی", "مانگی داهاتوو"),
        Intent.CHECKUP to listOf("anomal", "leak", "unusual", "check my finances", "anything wrong", "duplicate", "غير عادي", "مكرر", "نائاسایی", "دووبارە"),
        Intent.SAVINGS to listOf("savings rate", "how much did i save", "saving", "ادخار", "وفرت", "پاشەکەوت"),
        Intent.COMPARE to listOf("compare", "versus", " vs ", "than last", "قارن", "مقارنة", "بەراورد"),
        Intent.BUDGET_STATUS to listOf("budget", "ميزانية", "الميزانية", "بودجە"),
        Intent.BALANCE to listOf("balance", "how much money do i have", "how much do i have", "رصيد", "كم عندي", "باڵانس", "چەندم هەیە"),
        Intent.INCOME to listOf("income", "earn", "دخل", "راتب", "داهات", "مووچە"),
        Intent.SPENDING to listOf("spend", "spent", "expense", "cost", "صرف", "أنفقت", "مصروف", "خەرج"),
    )

    fun classify(question: String, categories: List<Category> = emptyList()): Intent {
        val q = question.lowercase()
        words.firstOrNull { (_, w) -> w.any { it in q } }?.let { return it.first }
        return if (findCategory(q, categories) != null) Intent.SPENDING else Intent.HELP
    }

    /** [amount] is the figure found in the question, if any (for "can I buy a 300,000 phone"). */
    fun answer(question: String, c: FinanceContext, amount: Long? = null): CopilotAnswer {
        val q = question.lowercase()
        return when (classify(q, c.categories)) {
            Intent.AFFORD -> if (amount == null) CopilotAnswer(listOf(Msg("Tell me the price, for example: can I buy a phone for 300,000?"))) else afford(c, amount)
            Intent.SAFE -> safe(c)
            Intent.NET_WORTH -> CopilotAnswer(
                listOf(Msg("Your net worth is %1.", Arg.Money(c.netWorth))),
                c.balances.filter { it.account.includeInNetWorth && it.base != 0L }.sortedByDescending { it.base }.map { Breakdown(it.account.name, it.base, it.account.color) },
            )
            Intent.BALANCE -> CopilotAnswer(
                listOf(Msg("You have %1 available across %2 accounts.", Arg.Money(c.liquid), Arg.Count(c.balances.count { it.account.type.liquid && !it.account.archived }.toLong()))),
                c.balances.filter { it.account.type.liquid && !it.account.archived }.sortedByDescending { it.base }.map { Breakdown(it.account.name, it.base, it.account.color) },
            )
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
            Intent.FORECAST -> forecast(q, c)
            Intent.SAVINGS -> rangeOf(q, c).let { p ->
                val rate = c.analytics.savingsRateBps(p)
                if (rate == null) CopilotAnswer(listOf(Msg("No income recorded for this period yet, so there is no savings rate."), span(p)))
                else CopilotAnswer(listOf(Msg("You kept %1 of your income: %2 out of %3.", Arg.Percent(rate), Arg.Money(c.analytics.income(p) - c.analytics.spend(p)), Arg.Money(c.analytics.income(p))), span(p)))
            }
            Intent.INCOME -> rangeOf(q, c).let { p ->
                CopilotAnswer(listOf(Msg("You received %1.", Arg.Money(c.analytics.income(p))), span(p)), c.analytics.byCategory(p, income = true).map { Breakdown(it.name, it.total, it.color) })
            }
            Intent.COMPARE -> compare(c)
            Intent.SPENDING -> spending(q, c)
            Intent.CHECKUP -> AnomalyDetector.scan(c.analytics, c.transactions, c.period, c.cycle, c.today, c.recurring).let { f ->
                CopilotAnswer(if (f.isEmpty()) listOf(Msg("Nothing unusual found. No duplicates, price rises or spending spikes.")) else f.take(6).map { it.message })
            }
            Intent.HELP -> help(question)
        }
    }

    private fun help(q: String): CopilotAnswer {
        val found = knowledge.search(q)
        return if (found.isEmpty()) CopilotAnswer(listOf(Msg("I could not match that. Try asking about spending, budgets, debts, savings, or how a feature works.")))
        else CopilotAnswer(emptyList(), articles = found)
    }

    private fun nothing(p: Period) = CopilotAnswer(listOf(Msg("Nothing recorded for this period yet."), span(p)))
    private fun span(p: Period) = Msg("Period: %1 to %2.", Arg.Day(p.start), Arg.Day(p.end))

    private fun afford(c: FinanceContext, price: Long): CopilotAnswer {
        val after = c.safe.total - price
        val f = c.forecast(30, price)
        val messages = ArrayList<Msg>()
        messages += if (after >= 0) Msg("Yes, it fits. Safe to spend drops from %1 to %2.", Arg.Money(c.safe.total), Arg.Money(after))
        else Msg("It is over your safe-to-spend by %1.", Arg.Money(-after))
        if (after >= 0 && c.safe.daysRemaining > 0) messages += Msg("That leaves %1 a day for the next %2 days.", Arg.Money(after / c.safe.daysRemaining), Arg.Count(c.safe.daysRemaining.toLong()))
        messages += if (f.goesNegative) Msg("Your balance would dip to %1 on %2.", Arg.Money(f.lowest.balance), Arg.Day(f.lowest.date))
        else Msg("Lowest balance in the next 30 days would be %1 on %2.", Arg.Money(f.lowest.balance), Arg.Day(f.lowest.date))
        return CopilotAnswer(
            messages, series = f.points.map { it.balance },
            proposals = listOf(ActionProposal.QueuePurchase(Msg("Wait and remind me later"), "", price)),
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
            else Msg("%1 recurring bills cost %2 a month, %3 a year.", Arg.Count(monthly.size.toLong()), Arg.Money(total), Arg.Money(total * 12)),
        )
        if (found.isNotEmpty()) messages += Msg("%1 untracked charges look like subscriptions.", Arg.Count(found.size.toLong()))
        return CopilotAnswer(
            messages, monthly.take(8).map { Breakdown(it.first.name, it.second) },
            proposals = found.take(3).map { ActionProposal.CreateRecurring(Msg("Track %1", Arg.Text(it.payee)), it.toRecurring()) },
        )
    }

    fun budgetPlan(c: FinanceContext): CopilotAnswer {
        val averages = c.analytics.categoryAverages(c.today)
        val income = c.analytics.averageIncome(c.today)
        if (averages.isEmpty() || income <= 0) return CopilotAnswer(listOf(Msg("I need some income and spending history first. A few weeks is enough.")))
        val limits = FiftyThirtyTwenty.suggestLimits(income, averages)
        val actual = averages.values.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
        val r = FiftyThirtyTwenty.evaluate(income, actual)
        return CopilotAnswer(
            listOf(
                Msg("On an average income of %1 the 50/30/20 split is %2 for needs, %3 for wants and %4 for savings.", Arg.Money(income), Arg.Money(r[0].target), Arg.Money(r[1].target), Arg.Money(r[2].target)),
                Msg("Your recent average is %1 on needs and %2 on wants.", Arg.Money(r[0].actual), Arg.Money(r[1].actual)),
            ),
            limits.map { (id, v) -> Breakdown(c.analytics.category(id)?.name ?: "", v, c.analytics.category(id)?.color ?: 0) },
            proposals = listOf(ActionProposal.CreateBudgets(Msg("Create %1 budgets from the last 90 days", Arg.Count(limits.size.toLong())), limits)),
        )
    }

    private fun budgetStatus(c: FinanceContext): CopilotAnswer {
        if (c.budgets.isEmpty()) return budgetPlan(c).let { it.copy(messages = listOf(Msg("You have no budgets yet.")) + it.messages) }
        val over = c.budgets.filter { it.status.level == BudgetLevel.OVER }
        val slack = c.budgets.filter { it.status.level == BudgetLevel.OK && it.status.projectedSpend < it.status.available }.maxByOrNull { it.status.available - it.status.projectedSpend }
        val goal = c.goals.firstOrNull { it.saved < it.target }
        val proposals = ArrayList<ActionProposal>()
        // Only the money the current pace leaves over, and only late enough in the period to trust it.
        if (slack != null && goal != null && slack.status.paceBps >= 5_000) {
            val spare = minOf(slack.status.available - slack.status.projectedSpend, goal.target - goal.saved)
            if (spare > 0) proposals += ActionProposal.MoveToGoal(Msg("Move %1 unused %2 to %3", Arg.Money(spare), Arg.Term(slack.budget.name), Arg.Text(goal.name)), slack.budget.id, goal.id, spare)
        }
        return CopilotAnswer(
            listOf(
                if (over.isEmpty()) Msg("All %1 budgets are within their limits.", Arg.Count(c.budgets.size.toLong()))
                else Msg("%1 of %2 budgets are over. The biggest is %3, by %4.", Arg.Count(over.size.toLong()), Arg.Count(c.budgets.size.toLong()), over.maxBy { -it.status.remaining }.let { Arg.Term(it.budget.name) }, Arg.Money(over.maxOf { -it.status.remaining })),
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
        if (snow == null || ava == null) messages += Msg("At the current minimum payments these debts never clear. An extra monthly payment is needed.")
        else {
            messages += Msg("Snowball clears them in %1 months with %2 interest. Avalanche takes %3 months with %4 interest.", Arg.Count(snow.months.toLong()), Arg.Money(snow.totalInterest), Arg.Count(ava.months.toLong()), Arg.Money(ava.totalInterest))
            if (snow.totalInterest > ava.totalInterest) messages += Msg("Avalanche saves %1 in interest.", Arg.Money(snow.totalInterest - ava.totalInterest))
        }
        return CopilotAnswer(messages, c.debts.map { Breakdown(it.name, it.balance) }, ava?.balances.orEmpty(), listOf(ActionProposal.Open(Msg("Compare payoff plans"), "debts")))
    }

    private fun runway(c: FinanceContext): CopilotAnswer {
        val essential = c.analytics.averageEssential(c.today)
        if (essential <= 0) return CopilotAnswer(listOf(Msg("I need some spending in categories marked as Needs before I can work out a runway.")))
        val r = EmergencyFund.runway(c.liquid, essential, c.runwayMonths)
        val proposals = if (r.shortfall > 0 && c.goals.none { it.kind == GoalKind.EMERGENCY }) listOf(
            ActionProposal.CreateGoal(Msg("Create an emergency fund goal of %1", Arg.Money(r.target)), Goal(name = "Emergency fund", kind = GoalKind.EMERGENCY, target = r.target, monthly = MoneyMath.mulDiv(r.shortfall, 1, 12))),
        ) else emptyList()
        return CopilotAnswer(
            listOf(
                Msg("Your cash covers %1 months of essential spending (%2 a month).", Arg.Hundredths(r.centiMonths), Arg.Money(essential)),
                if (r.shortfall > 0) Msg("A %1-month cushion needs %2 more.", Arg.Count(c.runwayMonths.toLong()), Arg.Money(r.shortfall)) else Msg("That already meets your %1-month target.", Arg.Count(c.runwayMonths.toLong())),
            ),
            proposals = proposals,
        )
    }

    private fun forecast(q: String, c: FinanceContext): CopilotAnswer {
        val days = Regex("""\b(30|60|90)\b""").find(q)?.value?.toInt() ?: 30
        val f = c.forecast(days)
        return CopilotAnswer(
            listOf(
                Msg("In %1 days your balance should be about %2.", Arg.Count(days.toLong()), Arg.Money(f.end)),
                Msg("The low point is %1 on %2.", Arg.Money(f.lowest.balance), Arg.Day(f.lowest.date)),
                Msg("This assumes your recurring items and your usual daily spending continue."),
            ),
            series = f.points.map { it.balance },
        )
    }

    private fun compare(c: FinanceContext): CopilotAnswer {
        val before = c.cycle.previous(c.period)
        // Compare the same number of days, otherwise a half-finished month always looks good.
        val days = c.period.dayIndex(c.today)
        val a = Period(c.period.start, c.period.start.plusDays(days - 1))
        val b = Period(before.start, minOf(before.end, before.start.plusDays(days - 1)))
        val now = c.analytics.spend(a)
        val then = c.analytics.spend(b)
        val change = MoneyMath.deltaBps(now, then) ?: return CopilotAnswer(listOf(Msg("You spent %1 so far. There is no earlier period to compare with.", Arg.Money(now))))
        val rows = c.analytics.byCategory(a, b)
        return CopilotAnswer(
            listOf(
                if (change >= 0) Msg("You spent %1, which is %2 more than the same days last period (%3).", Arg.Money(now), Arg.Percent(change), Arg.Money(then))
                else Msg("You spent %1, which is %2 less than the same days last period (%3).", Arg.Money(now), Arg.Percent(-change), Arg.Money(then)),
            ),
            rows.map { Breakdown(it.name, it.total - it.previous, it.color) }.filter { it.amount != 0L }.sortedByDescending { MoneyMath.abs(it.amount) }.take(6),
        )
    }

    private fun spending(q: String, c: FinanceContext): CopilotAnswer {
        val p = rangeOf(q, c)
        val category = findCategory(q, c.categories)
        if (category != null) {
            val total = c.analytics.spendIn(p, listOf(category.id))
            val share = MoneyMath.ratioBps(total, c.analytics.spend(p))
            val messages = arrayListOf(Msg("You spent %1 on %2.", Arg.Money(total), Arg.Term(category.name)))
            if (share != null && total > 0) messages += Msg("That is %1 of all spending in this period.", Arg.Percent(share))
            messages += span(p)
            val by = c.analytics.linesIn(p).filter { !it.isIncome && (it.categoryId == category.id || c.analytics.topLevel(it.categoryId) == category.id) }
                .groupBy { it.payee.ifBlank { category.name } }.map { (k, v) -> Breakdown(k, v.sumOf { it.spend }) }.sortedByDescending { it.amount }.take(6)
            return CopilotAnswer(messages, by)
        }
        val rows = c.analytics.byCategory(p)
        if (rows.isEmpty()) return nothing(p)
        return CopilotAnswer(
            listOf(Msg("You spent %1. The biggest category was %2 at %3.", Arg.Money(c.analytics.spend(p)), Arg.Term(rows[0].name), Arg.Money(rows[0].total)), span(p)),
            rows.take(8).map { Breakdown(it.name, it.total, it.color) },
        )
    }

    private fun findCategory(q: String, categories: List<Category>): Category? =
        categories.filter { it.kind == CategoryKind.EXPENSE && it.name.length > 2 }.sortedByDescending { it.name.length }.firstOrNull { it.name.lowercase() in q }

    private fun rangeOf(q: String, c: FinanceContext): Period {
        fun any(vararg w: String) = w.any { it in q }
        val month = TimeRanges.monthOf(c.today)
        return when {
            any("today", "اليوم", "ئەمڕۆ") -> Period(c.today, c.today)
            any("yesterday", "أمس", "دوێنێ") -> c.today.plusDays(-1).let { Period(it, it) }
            any("last month", "الشهر الماضي", "مانگی ڕابردوو", "مانگی پێشوو") -> TimeRanges.monthOf(month.start.plusDays(-1))
            any("last week", "الأسبوع الماضي", "هەفتەی ڕابردوو") -> TimeRanges.weekOf(c.today.plusDays(-7), app.mizan.core.math.Weekday.SATURDAY)
            any("week", "الأسبوع", "هەفتە") -> TimeRanges.weekOf(c.today, app.mizan.core.math.Weekday.SATURDAY)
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
        val target = worse?.takeIf { it.categoryId !in fixed } ?: rows.filter { it.categoryId !in fixed && wanted(it.categoryId) }.maxByOrNull { it.total }
        out += if (target != null) Msg("Next step: keep %1 under %2 this period.", Arg.Term(target.name), Arg.Money(if (target === worse) worse.previous else MoneyMath.percentOf(target.total, 9_000)))
        else Msg("Next step: log every expense for a week.")
        return out
    }
}
