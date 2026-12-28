package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import app.mizan.core.math.ReportRange
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportTest {
    private val cash = Account(1, "Cash", AccountType.CASH, "IQD")
    private val categories = listOf(Category(10, null, "Dining", CategoryKind.EXPENSE), Category(11, 10, "Coffee", CategoryKind.EXPENSE), Category(12, 10, "Lunch", CategoryKind.EXPENSE), Category(16, null, "Groceries", CategoryKind.EXPENSE), Category(20, null, "Salary", CategoryKind.INCOME))
    private var ids = 0L
    private fun entry(date: String, amount: Long, category: Long?, splits: List<TxSplit> = emptyList()) = CalendarDate.parse(date).let { d ->
        Transaction(++ids, if (category == 20L) TxType.INCOME else TxType.EXPENSE, 1, if (category == 20L) amount else -amount, "IQD", d, d.epochDay * 86_400_000, category, "x", splits = splits)
    }
    private fun period(a: String, b: String) = Period(CalendarDate.parse(a), CalendarDate.parse(b))

    @Test fun categoriesSubcategoriesAndTheirShares() {
        val list = listOf(entry("2026-11-10", 50_000, 10), entry("2026-12-02", 10_000, 11), entry("2026-12-05", 20_000, 12), entry("2026-12-06", 10_000, 10), entry("2026-12-07", 60_000, 16), entry("2026-12-08", 500_000, 20))
        val r = SpendingReport.build(Analytics(listOf(cash), categories, list), period("2026-12-01", "2026-12-31"), false)
        assertEquals(100_000, r.total); assertEquals(listOf("Groceries" to 6_000L, "Dining" to 4_000L), r.parts.map { it.name to it.shareOfAll })
        val dining = r.parts[1]; assertEquals(50_000, dining.previous); assertEquals(-2_000L, dining.change); assertEquals(3, dining.count)
        assertEquals(listOf("Lunch" to 5_000L, "Coffee" to 2_500L, "" to 2_500L).sortedBy { it.first }, dining.parts.map { it.name to it.shareOfParent }.sortedBy { it.first }); assertEquals(2_000, dining.parts.first { it.name == "Lunch" }.shareOfAll)
        assertTrue(r.parts[0].parts.isEmpty()); assertNull(r.parts[0].change)
        assertEquals(listOf(2L, 3L, 4L), r.records(list, 10).map { it.id }); assertEquals(listOf(2L), r.records(list, 11).map { it.id }); assertEquals(listOf(4L), r.records(list, 10, exact = true).map { it.id }); assertEquals(4, r.records(list, null, all = true).size)
        assertEquals(500_000, SpendingReport.build(Analytics(listOf(cash), categories, list), period("2026-12-01", "2026-12-31"), true).total)
    }

    @Test fun monthByMonthWithTheChange() {
        val list = listOf(entry("2026-10-20", 40_000, 16), entry("2026-11-10", 50_000, 10), entry("2026-12-02", 25_000, 11))
        val r = SpendingReport.build(Analytics(listOf(cash), categories, list), period("2026-10-15", "2026-12-28"), false)
        assertEquals(listOf(40_000L, 50_000L, 25_000L), r.months.map { it.amount }); assertEquals(listOf(null, 2_500L, -5_000L), r.months.map { it.change })
        assertEquals(listOf("Dining", "Coffee", ""), r.table.rows.filter { it.parent == 10L || it.categoryId == 10L }.map { it.name }.let { l -> listOf("Dining", "Coffee", "").filter { it in l } })
    }

    @Test fun anyPeriodAddsUpToItsRecords() {
        val random = Random(11)
        val list = List(600) {
            val d = CalendarDate.parse("2026-01-01").plusDays(random.nextInt(360))
            if (random.nextInt(8) == 0) { val a = random.nextLong(1, 5_000); val b = random.nextLong(1, 5_000); entry("$d", a + b, null, listOf(TxSplit(1, 11, a), TxSplit(2, 16, b))) } else entry("$d", random.nextLong(1, 9_000), listOf(10L, 11L, 12L, 16L, null)[random.nextInt(5)])
        }
        val a = Analytics(listOf(cash), categories, list)
        repeat(60) {
            val from = CalendarDate.parse("2026-01-01").plusDays(random.nextInt(300)); val p = Period(from, from.plusDays(random.nextInt(1, 120)))
            val r = SpendingReport.build(a, p, false)
            assertEquals(list.filter { it.date in p }.sumOf { -it.amount }, r.total); assertEquals(r.total, r.months.sumOf { it.amount }); assertEquals(r.total, r.table.total)
            for (part in r.parts) {
                if (part.parts.isNotEmpty()) assertEquals(part.amount, part.parts.sumOf { it.amount })
                val top = part.categoryId
                val mine = r.records(list, top).sumOf { t -> if (t.splits.isEmpty()) -t.amount else t.splits.filter { s -> s.categoryId == top || a.topLevel(s.categoryId) == top && top != null }.sumOf { it.amount } }
                assertEquals(part.amount, mine, part.name)
            }
        }
        assertEquals(30, ReportRange.LAST_30.period(CalendarDate.parse("2026-12-28")).days)
    }
}

class RecapTest {
    private val today = CalendarDate.parse("2026-12-18")
    private val period = Period(CalendarDate.parse("2026-12-01"), CalendarDate.parse("2026-12-31"))
    private val cash = Account(1, "Cash", AccountType.CASH, "IQD")
    private val categories = listOf(Category(10, null, "Dining", CategoryKind.EXPENSE), Category(20, null, "Salary", CategoryKind.INCOME))
    private var ids = 0L
    private fun entry(ago: Int, amount: Long, payee: String = "Cafe", income: Boolean = false) = today.plusDays(-ago).let { d -> Transaction(++ids, if (income) TxType.INCOME else TxType.EXPENSE, 1, if (income) amount else -amount, "IQD", d, d.epochDay * 86_400_000, if (income) 20 else 10, payee) }
    private fun context(l: List<Transaction>): FinanceContext = Analytics(listOf(cash), categories, l).let { a ->
        FinanceContext(today, period, app.mizan.core.math.BudgetCycle.Monthly(1), "IQD", a, l, listOf(AccountBalance(cash, 0, 0, 0)), emptyList(), emptyList(), emptyList(), emptyList(), SafeToSpendPlanner.compute(a, listOf(cash), emptyList(), emptyList(), period, today, 0, 0) { _, x -> x }, categories)
    }

    @Test fun theWeekInThreeSentences() {
        val r = WeekRecap.of(Analytics(listOf(cash), categories, listOf(entry(0, 99_000), entry(1, 10_000), entry(7, 20_000), entry(8, 40_000), entry(14, 20_000), entry(15, 5_000))), today)
        assertEquals(30_000, r.spent); assertEquals(60_000, r.before); assertEquals(-5_000L, r.change); assertEquals("Dining", r.top!!.name)
        assertEquals(listOf("You spent %1 in the last seven days.", "Most of it went to %1: %2.", "%1 less than the week before."), r.lines().map { it.key })
        assertEquals(1, WeekRecap.of(Analytics(listOf(cash), categories, emptyList()), today).lines().size)
    }

    @Test fun aFriendlyWordOnlyWhenThereIsAReason() {
        val salary = entry(17, 1_000_000, income = true)
        val calm = List(12) { entry(it + 2, 20_000) }
        assertNull(Conscience.speak(context(listOf(salary) + calm)))
        // 800,000 of 1,000,000 gone after 18 of 31 days.
        assertEquals("pace:2026-12-01", Conscience.speak(context(listOf(salary) + List(16) { entry(it + 1, 50_000) }))!!.key)
        val big = entry(0, 300_000, "Phone shop")
        assertEquals("large:${big.id}", Conscience.speak(context(listOf(salary, big) + calm))!!.key)
        // Two days before the end there is nothing left to steer.
        assertNull(Conscience.speak(context(emptyList())))
    }
}
