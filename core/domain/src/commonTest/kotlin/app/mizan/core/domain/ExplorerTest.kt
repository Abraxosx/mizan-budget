package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.FamilyRole
import app.mizan.core.math.Period
import app.mizan.core.math.RolloverMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pictures and lookups of the assistant: every figure of a chart comes from the ledger, and a tap knows which entries it stands for. */
class ExplorerTest {
    private val today = CalendarDate.parse("2026-12-20")
    private val period = Period(CalendarDate.parse("2026-12-01"), CalendarDate.parse("2026-12-31"))
    private val book = Copilot(KnowledgeBase(emptyList()))
    private val cash = Account(1, "Cash", AccountType.CASH, "IQD")
    private val categories = listOf(
        Category(10, null, "Dining", CategoryKind.EXPENSE, Bucket.WANTS), Category(11, 10, "Coffee", CategoryKind.EXPENSE, Bucket.WANTS), Category(16, null, "Groceries", CategoryKind.EXPENSE, Bucket.NEEDS), Category(20, null, "Salary", CategoryKind.INCOME),
    )
    private var ids = 0L
    private fun entry(date: String, payee: String, amount: Long, category: Long?, note: String = "") = CalendarDate.parse(date).let { d ->
        Transaction(++ids, if (category == 20L) TxType.INCOME else TxType.EXPENSE, 1, if (category == 20L) amount else -amount, "IQD", d, d.epochDay * 86_400_000 + 36_000_000, category, payee, note)
    }
    private val transactions = (listOf(8, 9, 10, 11).flatMap { m ->
        val month = "2026-${m.toString().padStart(2, '0')}"
        listOf(entry("$month-01", "Company", 1_000_000, 20), entry("$month-05", "Market", 300_000 + (m - 8) * 20_000L, 16), entry("$month-10", "Noori Food", 100_000, 10))
    } + listOf(
        entry("2026-12-01", "Company", 1_000_000, 20), entry("2026-12-03", "Market", 200_000, 16, "for the whole week"), entry("2026-12-10", "Noori Food", 70_000, 10, "with friends"), entry("2026-12-12", "Corner Cafe", 30_000, 11),
        entry("2026-12-19", "noori food ", 7_000, 10),
    )).reversed()
    private val analytics = Analytics(listOf(cash), categories, transactions)
    private val context = FinanceContext(
        today, period, BudgetCycle.Monthly(1), "IQD", analytics, transactions, listOf(AccountBalance(cash, 2_000_000, 2_000_000, 2_000_000)),
        listOf(BudgetPlanner.view(Budget(1, "Dining", listOf(10), 150_000, RolloverMode.NONE, period.start), analytics, BudgetCycle.Monthly(1), period, today)), listOf(Goal(4, "Vacation", GoalKind.SAVINGS, 900_000, saved = 50_000)), emptyList(), emptyList(),
        SafeToSpendPlanner.compute(analytics, listOf(cash), emptyList(), emptyList(), period, today, 0, 0) { _, a -> a }, categories,
    )
    private fun member(id: String, name: String) = FamilyMember(id, name, FamilyRole.ADULT, "", "")
    private fun shared(id: String, who: String, date: String, amount: Long, category: String) = FamilyEntry(id, who, FamilyKind.EXPENSE, amount, CalendarDate.parse(date), category, paidBy = who)
    private fun ask(q: String, r: Records = Records()) = book.answer(q, context, records = r)
    private fun chart(q: String, r: Records = Records()) = assertNotNull(ask(q, r).chart, q)

    @Test fun barsByCategoryKnowTheirEntries() {
        val c = chart("bar chart of my spending by category this month")
        assertEquals(AnswerChart.Kind.RANKED, c.kind); assertEquals(listOf("Groceries" to 200_000L, "Dining" to 107_000L), c.points.map { it.label to it.value })
        val look = c.points[1].look!!; assertEquals(listOf(10L), look.categories); assertEquals(TxType.EXPENSE, look.type); assertEquals(CalendarDate.parse("2026-12-01"), look.period!!.start)
        assertEquals(AnswerChart.Kind.BARS, chart("vertical bar chart of my spending by category").kind)
        assertEquals(AnswerChart.Kind.RANKED, chart("horizontal bars of my spending by month").kind)
        assertEquals("Market", chart("pie chart of my spending by shop").points[0].look!!.payee)
        val stacked = chart("stacked chart of my spending by month"); assertEquals(AnswerChart.Kind.BARS, stacked.kind); assertTrue(stacked.points.all { it.parts.sum() == it.value }); assertEquals(CalendarDate.parse("2026-11-30"), stacked.points[stacked.points.size - 2].look!!.period!!.end)
    }

    @Test fun needsWantsAndSavingsAsARing() {
        val c = chart("donut of 50/30/20"); assertEquals(AnswerChart.Kind.RING, c.kind); assertEquals(listOf(200_000L, 107_000L), c.points.map { it.value }.filter { it > 0 }); assertEquals(Bucket.NEEDS, c.points[0].look!!.bucket)
    }

    @Test fun thisMonthAgainstTheLast() {
        val c = chart("compare this month vs last month"); assertEquals(AnswerChart.Kind.COMPARE, c.kind); assertEquals(listOf("This month", "Last month"), c.names)
        assertEquals(listOf(Triple("Groceries", 200_000L, 360_000L), Triple("Dining", 107_000L, 100_000L)), c.points.map { Triple(it.label, it.value, it.other) })
        assertEquals(listOf("Dining" to 77_000L, "Coffee" to 30_000L), chart("compare dining with last month").points.map { it.label to it.value })
    }

    @Test fun projectionsHaveALowAndAHighLine() {
        // Left over in August to November: 600, 580, 560 and 540 thousand.
        val c = chart("projection of my savings for 5 years"); assertEquals(AnswerChart.Kind.BAND, c.kind); assertEquals(61, c.points.size)
        assertEquals(570_000L * 60, c.points.last().value); assertEquals(0, c.points.first().value)
        assertTrue(c.points.drop(1).all { it.low < it.value && it.value < it.high }); assertTrue(c.points.zipWithNext().all { (a, b) -> b.high - b.low >= a.high - a.low })
        assertEquals(13, chart("projected spending for the next 12 months").points.size); assertEquals(430_000L * 12, chart("projected spending for the next 12 months").points.last().value)
        assertEquals(2_000_000L + 570_000 * 12, chart("projection of my net worth").points.last().value)
        assertEquals(100_000L * 6, chart("project my dining spending 6 months").points.last().value)
        assertEquals(AnswerChart.Kind.BAND, chart("how much will i save in 5 years").kind)
        assertNull(Projection.of(emptyList(), 12, today)); assertEquals(listOf(80L, 120L), Projection.of(listOf(100), 1, today)!!.last().let { listOf(if (it.low in 60..80) 80L else it.low, if (it.high in 120..140) 120L else it.high) })
        assertEquals(0, Projection.spread(listOf(5, 5, 5))); assertTrue(Projection.spread(listOf(0, 14_142_135_624)) in 9_999_000_000..10_001_000_000)
    }

    @Test fun paceRunsAgainstTheLimit() {
        val a = ask("burn-down pace of dining"); val c = a.chart!!
        assertEquals(AnswerChart.Kind.PACE, c.kind); assertEquals(20, c.points.size); assertEquals(107_000, c.points.last().value); assertEquals(150_000, c.target); assertEquals(31, c.days)
        assertEquals("You have used %1 of %2 after %3 of %4 days.", a.messages[0].key); assertEquals(307_000, chart("am i on pace?").points.last().value)
        assertNull(ask("spending pace of groceries").chart)
    }

    @Test fun theFamilyByMember() {
        val f = FamilyState("Home", "IQD", "a", mapOf("a" to member("a", "Sara"), "b" to member("b", "Ali")), entries = listOf(shared("1", "a", "2026-12-02", 50_000, "Food"), shared("2", "b", "2026-12-04", 80_000, "Home"), shared("3", "a", "2026-11-04", 10_000, "Food")))
        val c = chart("bar chart of family spending by member", Records(family = f)); assertEquals(listOf("Ali" to 80_000L, "Sara" to 50_000L), c.points.map { it.label to it.value })
        val months = chart("family spending by member and month", Records(family = f)); assertEquals(listOf("Ali", "Sara"), months.names); assertEquals(listOf(listOf(0L, 10_000L), listOf(80_000L, 50_000L)), months.points.map { it.parts })
        assertEquals(listOf("Home", "Food"), chart("family spending by category", Records(family = f)).points.map { it.label })
        assertEquals("You have no family space yet.", ask("spending by family member").messages[0].key)
    }

    @Test fun entriesAndNotesAreFound() {
        assertEquals(listOf("with friends"), ask("find my notes about friends").entries.map { it.note })
        assertEquals(2, ask("show my notes").entries.size)
        assertEquals(listOf(7_000L, 70_000L), ask("show my expenses at noori food this month").entries.map { -it.amount })
        assertEquals("You spent %1 at %2 over %3 visits.", ask("how much did I spend at noori food?").messages[0].key)
        assertEquals(6, ask("list my transactions").entries.size); assertNotNull(ask("list my transactions").look)
        assertEquals("I found no entry that fits.", ask("show my expenses today").messages[0].key)
        val r = Records(shortcuts = listOf(QuickShortcut(1, "Noori Food", TxType.EXPENSE, 7_000, 1, 10, "Noori Food", note = "lunch meal", currency = "IQD")))
        assertEquals("%1: %2", ask("find notes with lunch", r).messages[0].key); assertEquals(listOf("Noori Food"), ask("show my shortcuts", r).breakdown.map { it.label })
    }

    @Test fun otherRecordsAreRead() {
        val r = Records(lists = listOf(ShoppingList(1, "Bazaar")), items = listOf(ShoppingItem(1, 1, "Tomatoes", price = 1_000), ShoppingItem(2, 1, "Rice", checked = true)), settings = mapOf(AppSetting.THEME to "DARK"), contributions = listOf(GoalContribution(4, 50_000, today, "from the bonus", 1)))
        val l = ask("what is on my bazaar list", r); assertEquals(listOf<Arg>(Arg.Count(1), Arg.Count(2)), l.messages[0].args); assertTrue(l.messages.last().args[1].let { it is Arg.Text && "✓ Rice" in it.value })
        assertEquals(listOf<Arg>(Arg.Term("Theme"), Arg.Term("Dark")), ask("what are my settings", r).messages[0].args)
        assertEquals(Arg.Text("from the bonus"), ask("show my contributions", r).messages[1].args.last())
        assertEquals(listOf<Arg>(Arg.Term("Dining"), Arg.Money(150_000)), ask("what is my dining limit").messages[0].args)
        assertEquals("%1 has no monthly limit.", ask("what is my groceries limit").messages[0].key)
    }
}
