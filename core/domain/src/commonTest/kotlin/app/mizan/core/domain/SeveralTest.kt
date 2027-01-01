package app.mizan.core.domain

import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.Bucket
import app.mizan.core.math.FiftyThirtyTwenty
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 1.1 million came in, 200,000 was saved, 233,000 is still there. Nobody may say 433,000 was saved. */
class SeveralTest {
    private fun d(s: String) = CalendarDate.parse(s)
    private val today = d("2027-01-01")
    private val december = Period(d("2026-12-01"), d("2026-12-31"))
    private val cash = Account(1, "Cash", AccountType.CASH, "IQD")
    private val box = Account(2, "Box", AccountType.SAVINGS, "IQD")
    private val categories = listOf(
        Category(1, null, "Salary", CategoryKind.INCOME), Category(2, null, "Groceries", CategoryKind.EXPENSE, Bucket.NEEDS), Category(3, null, "Shopping", CategoryKind.EXPENSE, Bucket.WANTS),
        Category(4, null, "Savings", CategoryKind.EXPENSE, Bucket.SAVINGS), Category(5, null, "Debt payments", CategoryKind.EXPENSE, Bucket.NEEDS), Category(6, null, "Extra debt payments", CategoryKind.EXPENSE, Bucket.SAVINGS),
    )
    private var next = 1L
    private fun tx(day: String, amount: Long, category: Long? = null, type: TxType = if (amount > 0) TxType.INCOME else TxType.EXPENSE, account: Long = 1) = Transaction(next++, type, account, amount, "IQD", d(day), d(day).epochDay * 86_400_000L, categoryId = category)
    private val usual = listOf(tx("2026-12-01", 1_100_000, 1), tx("2026-12-05", -400_000, 2), tx("2026-12-20", -167_000, 3), tx("2026-12-31", -100_000, 5))
    private enum class Way { ENTRY, TRANSFER, GOAL, ALL }

    private fun analytics(way: Way?, more: List<Transaction> = emptyList()): Pair<Analytics, List<Transaction>> {
        val goal = Goal(1, "Trip", GoalKind.SAVINGS, 1_000_000, saved = 200_000)
        val given = when (way) { Way.GOAL -> listOf(GoalContribution(1, 200_000, d("2026-12-31"))); Way.ALL -> listOf(GoalContribution(1, 50_000, d("2026-12-31"))); else -> emptyList() }
        val l = usual + more + when (way) {
            Way.ENTRY -> listOf(tx("2026-12-01", -200_000, 4))
            Way.TRANSFER -> listOf(tx("2026-12-31", -200_000, type = TxType.TRANSFER), tx("2026-12-31", 200_000, type = TxType.TRANSFER, account = 2))
            Way.ALL -> listOf(tx("2026-12-31", -100_000, type = TxType.TRANSFER), tx("2026-12-31", 100_000, type = TxType.TRANSFER, account = 2), tx("2026-12-01", -50_000, 4))
            else -> emptyList()
        }
        return Analytics(listOf(cash, box), categories, l, SavingsAnalytics.movedPerDay(listOf(cash, box), l, listOf(goal), given)) to l
    }
    private fun context(way: Way?, debts: List<Debt> = emptyList(), installments: List<Installment> = emptyList(), paidBack: List<PaidBack> = emptyList(), more: List<Transaction> = emptyList()): FinanceContext {
        val (a, l) = analytics(way, more)
        val period = Period(today, d("2027-01-31"))
        val boxed = l.filter { it.accountId == 2L }.sumOf { it.amount }
        return FinanceContext(
            today, period, BudgetCycle.Monthly(1), "IQD", a, l, listOf(AccountBalance(cash, 233_000, 233_000, 233_000), AccountBalance(box, boxed, boxed, boxed)), emptyList(), if (way == Way.GOAL) listOf(Goal(1, "Trip", GoalKind.SAVINGS, 1_000_000, saved = 200_000)) else emptyList(),
            debts, emptyList(), SafeToSpendPlanner.compute(a, listOf(cash, box), emptyList(), emptyList(), period, today), categories, installments = installments, paidBack = paidBack,
        )
    }
    private val copilot = Copilot(KnowledgeBase(emptyList()))
    private val loan = Debt(1, "Uncle", 300_000, 0, 50_000, original = 400_000)
    private fun CopilotAnswer.says(key: String) = said.firstOrNull { it.key == key }
    private fun Msg?.money() = (this!!.args.first { it is Arg.Money } as Arg.Money).minor
    private val savedKey = "You saved %1 from %2 to %3."

    @Test fun savedIsOnlyWhatWasPutAsideAndTheRestIsLeftOver() {
        for (way in Way.entries) {
            val (a, _) = analytics(way)
            assertEquals(200_000L, a.saved(december), "$way"); assertEquals(233_000L, a.unspent(december), "$way"); assertEquals(667_000L, a.expenses(december), "$way"); assertEquals(1_818L, a.savingsRateBps(december))
            val s = a.sankey(december)
            assertEquals(200_000L, s.targets.single { it.to == Analytics.SAVED }.amount, "$way"); assertEquals(233_000L, s.targets.single { it.to == Analytics.LEFT }.amount)
            assertEquals(1_100_000L, s.total); assertEquals(s.total, s.sources.sumOf { it.amount }); assertEquals(s.total, s.targets.sumOf { it.amount }); assertFalse(s.targets.any { it.amount == 433_000L })
            val ring = FiftyThirtyTwenty.evaluate(a.income(december), a.shares(december)).associate { it.bucket to it.actual }
            assertEquals(mapOf(Bucket.NEEDS to 500_000L, Bucket.WANTS to 167_000L, Bucket.SAVINGS to 200_000L), ring, "$way")
            assertEquals(a.income(december), ring.values.sum() + a.unspent(december))
        }
    }

    @Test fun theMonthlyListCountsEverySourceOnItsFirstAndLastDay() {
        val goal = Goal(1, "Trip", GoalKind.SAVINGS, 1_000_000)
        for (way in Way.entries) {
            val (a, l) = analytics(way)
            val given = when (way) { Way.GOAL -> listOf(GoalContribution(1, 200_000, d("2026-12-31"))); Way.ALL -> listOf(GoalContribution(1, 50_000, d("2026-12-31"))); else -> emptyList() }
            assertEquals(listOf(0L, 200_000L, 0L), SavingsAnalytics.months(SavingsBasis.MOVED, today, 3, a, listOf(cash, box), l, listOf(goal), given).map { it.saved }, "$way")
        }
    }

    @Test fun takingMoneyOutAndPayingDebtsFasterAreNoSavings() {
        val (a, _) = analytics(null, listOf(tx("2026-12-10", 80_000, type = TxType.TRANSFER), tx("2026-12-10", -80_000, type = TxType.TRANSFER, account = 2), tx("2026-12-11", -30_000, 6)))
        assertEquals(-80_000L, a.saved(december)); assertEquals(30_000L, a.extraDebt(december)); assertEquals(30_000L, a.shares(december)[Bucket.SAVINGS])
        val s = a.sankey(december); assertEquals(80_000L, s.sources.single { it.from == Analytics.FROM_SAVINGS }.amount); assertEquals(s.sources.sumOf { it.amount }, s.targets.sumOf { it.amount })
    }

    @Test fun bothHalvesOfAQuestionAreAnswered() {
        for (q in listOf("How much are my savings and debts", "how much are my savings and debts?", "hw mch svngs n dbts i got", "savngs and dept pls", "what r my debts & savings", "كم مدخراتي وديوني", "شكد مدخراتي وديوني")) {
            val a = copilot.answer(q, context(Way.TRANSFER, listOf(loan)))
            assertEquals(200_000L, a.says(savedKey).money(), q); assertEquals(300_000L, a.says("You still owe %1 in all.").money(), q); assertEquals(100_000L, a.says("You paid back %1 from %2 to %3.").money(), q)
            assertEquals(listOf(200_000L, 300_000L).sorted(), a.chart!!.points.map { it.value }.sorted(), q)
        }
        // One side is empty. It is said, and the other side is still there.
        val one = copilot.answer("How much are my savings and debts", context(null, listOf(loan)))
        assertNotNull(one.says("No savings are recorded from %1 to %2.")); assertEquals(300_000L, one.says("You still owe %1 in all.").money())
        val other = copilot.answer("How much are my savings and debts", context(Way.ENTRY))
        assertEquals(200_000L, other.says(savedKey).money()); assertNotNull(other.says("You owe nothing at the moment.")); assertNull(other.says("No debts are recorded."))
    }

    @Test fun theChartComparesTheRealSums() {
        for (q in listOf("Chart of savings and debt", "chrt of svngs n dbt", "graph my debts vs savings")) {
            val a = copilot.answer(q, context(Way.ENTRY, listOf(loan)))
            assertEquals(mapOf("Savings" to 200_000L, "Debts" to 100_000L), a.chart!!.points.associate { it.label to it.value }, q); assertTrue(a.made)
            // From the first of December to the first of January, both days included.
            assertEquals(listOf(d("2026-12-01"), today), a.says(savedKey)!!.args.filterIsInstance<Arg.Day>().map { it.date })
        }
        val one = copilot.answer("Chart of savings and debt", context(null, emptyList()))
        assertEquals(mapOf("Savings" to 0L, "Debts" to 100_000L), one.chart!!.points.associate { it.label to it.value }); assertNotNull(one.says("No savings are recorded from %1 to %2."))
        val months = copilot.answer("savings and debt per month", context(Way.ENTRY)).chart!!
        assertEquals(AnswerChart.Kind.GROUPED, months.kind); assertEquals(listOf(listOf(200_000L, 100_000L), listOf(0L, 0L)), months.points.map { it.parts })
    }

    @Test fun everythingThatPaysADebtCountsOnce() {
        val phone = Installment(1, "Phone", 1_200_000, 12, 3, Recurrence(Frequency.MONTHLY, 1, d("2026-10-01")), 1)
        val entry = usual.last().id
        val c = context(Way.ENTRY, listOf(loan), listOf(phone), listOf(PaidBack(d("2026-12-31"), 100_000, entry), PaidBack(d("2027-01-01"), 40_000, null), PaidBack(d("2026-12-01"), 100_000, 999, installment = true)))
        val a = copilot.answer("How much are my savings and debts", c)
        assertEquals(1_200_000L, a.says("You still owe %1 in all.").money()); assertEquals(240_000L, a.says("You paid back %1 from %2 to %3.").money())
        // Without a list of debts the installments and the payments still answer.
        val only = copilot.answer("how much debt do I have", c.copy(debts = emptyList()))
        assertEquals(900_000L, only.says("You still owe %1 in all.").money()); assertEquals(listOf("Phone"), only.breakdown.map { it.label })
        assertEquals(AnswerChart.Kind.RING, copilot.answer("pie chart of my debts", c).chart?.kind)
    }

    @Test fun twoQuestionsInOneSentenceGetTwoAnswers() {
        val a = copilot.answer("What is my net worth and how much did I spend on groceries last month?", context(Way.ENTRY))
        assertEquals(2, a.parts.size); assertNotNull(a.says("Your net worth is %1.")); assertEquals(400_000L, a.says("You spent %1 on %2.").money())
        assertEquals(listOf("one thing and another"), Planner.pieces("one thing and another"))
        assertEquals(3, Planner.pieces("what is my balance, when is rent due and show my goals").size)
    }

    @Test fun aChartCanBeDrawnInOtherWays() {
        val c = copilot.answer("Chart of savings and debt", context(Way.ENTRY)).chart!!
        assertEquals(setOf(AnswerChart.Kind.BARS, AnswerChart.Kind.RING, AnswerChart.Kind.LINE, AnswerChart.Kind.RANKED, AnswerChart.Kind.TABLE), c.options.toSet())
        assertEquals(AnswerChart.Kind.RING, copilot.answer("Chart of savings and debt as a pie", context(Way.ENTRY)).chart!!.kind)
        assertEquals(AnswerChart.Kind.TABLE, copilot.answer("Chart of savings and debt as a table", context(Way.ENTRY)).chart!!.kind)
        val s = copilot.answer("sankey of last month", context(Way.ENTRY)).chart!!
        assertEquals(AnswerChart.Kind.SANKEY, s.kind); assertEquals(200_000L, s.sankey!!.targets.single { it.to == Analytics.SAVED }.amount)
    }

    @Test fun theAssistantSaysTheSameSum() {
        val a = copilot.answer("how much did I save last month", context(Way.TRANSFER))
        assertEquals(200_000L, a.says(savedKey).money()); assertEquals(233_000L, a.says("Another %1 is left over, neither spent nor saved.").money())
        assertEquals(1_818L, (a.says("That is %1 of your income.")!!.args[0] as Arg.Percent).bps)
    }

    @Test fun anOrderAndAQuestionAreTwoTurns() {
        assertEquals(listOf("add 5,000 for lunch", "show my savings"), Sentence.turns("add 5,000 for lunch and show my savings"))
        assertEquals(listOf("How much are my debts", "log 7000 taxi"), Sentence.turns("How much are my debts? log 7000 taxi"))
        // Only questions, or only things to do, stay one sentence: others take care of those.
        for (q in listOf("How much are my savings and debts", "add 5,000 for lunch and 3,000 for coffee", "add bread and milk to my list", "move 5000 to savings and then delete the taxi")) assertEquals(listOf(q), Sentence.turns(q))
    }

    @Test fun aKeptChartComesBackTheWayItWasChosen() {
        val q = "Chart of savings and debt"
        for (kind in copilot.answer(q, context(Way.ENTRY)).chart!!.options) {
            val c = copilot.answer(q, context(Way.ENTRY)).chart!!.view(kind)
            assertEquals(kind, copilot.answer(Sentence.drawn(q, c), context(Way.ENTRY)).chart!!.kind); assertEquals(q, Sentence.undrawn(Sentence.drawn(q, c)))
        }
        val m = "Chart of savings and debt per month"
        for (kind in listOf(AnswerChart.Kind.GROUPED, AnswerChart.Kind.BARS, AnswerChart.Kind.TABLE)) { val c = copilot.answer(m, context(Way.ENTRY)).chart!!.view(kind); assertEquals(kind, copilot.answer(Sentence.drawn(m, c), context(Way.ENTRY)).chart!!.kind) }
    }

    @Test fun manyKindsOfFiguresCanBeCompared() {
        val c = context(Way.ALL, listOf(loan))
        for (q in listOf("income vs expenses chart", "chart of net worth and debts", "compare my balance and my debts", "graph income, expenses and savings per month", "burn down of my spending last month", "line chart of my spending per month", "donut of 50/30/20 last month", "table of spending by category last month"))
            assertNotNull(copilot.answer(q, c).let { a -> a.chart ?: a.parts.firstNotNullOfOrNull { it.answer.chart } }, q)
    }
}
