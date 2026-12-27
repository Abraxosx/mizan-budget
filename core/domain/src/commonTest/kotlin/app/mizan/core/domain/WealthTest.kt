package app.mizan.core.domain

import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WealthTest {
    private val wallet = Account(id = 1, name = "Coins", type = AccountType.CRYPTO, currency = "USD")
    private val dinars = Account(id = 2, name = "Gold", type = AccountType.INVESTMENT, currency = "IQD")
    private fun rate(a: String, b: String): Long? = if (a == "USD" && b == "IQD") 1_500_000_000_000 else if (a == "IQD" && b == "USD") 666_667 else null

    @Test fun coinsAndGoldAreWorthTheirPrice() {
        val coin = Holding(id = 1, accountId = 1, kind = AssetKind.CRYPTO, symbol = "BTC", name = "Bitcoin", quantity = 5_000_000, cost = 4_000_00, price = 100_000_000_000_000)
        assertEquals(5_000_00, coin.value())
        // 10 grams of 21 karat at 100 dollars a pure gram.
        val gold = Holding(id = 2, accountId = 2, kind = AssetKind.GOLD, symbol = "XAU", name = "Ring", quantity = 1_000_000_000, price = 100_000_000_000, karat = 21)
        assertEquals(875_00, gold.value())
        val w = Wealth.value(listOf(coin, gold), listOf(wallet, dinars), "IQD", ::rate)
        assertEquals(5_000_00, w.getValue(1).extra)
        assertEquals(1_000_00, w.getValue(1).views[0].gain)
        assertEquals(2_500, w.getValue(1).views[0].gainBps)
        assertEquals(7_500_000, w.getValue(1).views[0].base)
        assertEquals(1_312_500, w.getValue(2).extra)
        // An ounce is 31.1034768 grams.
        assertEquals(128_602_986_275, Holding.perGram(4_000_000_000_000))
    }

    @Test fun aPurchaseFromTheLedgerDoesNotCountTwice() {
        val h = Holding(accountId = 1, kind = AssetKind.CRYPTO, symbol = "ETH", name = "", quantity = 100_000_000, cost = 3_000_00, booked = 3_000_00, price = 3_300_000_000_000)
        assertEquals(300_00, Wealth.value(listOf(h), listOf(wallet), "USD", ::rate).getValue(1).extra)
        assertEquals(0, Wealth.value(listOf(h.copy(price = 0)), listOf(wallet), "USD", ::rate).getValue(1).extra)
    }

    private fun line(day: Int, amount: Long) = Line(day.toLong(), CalendarDate.of(2026, 1, 1).plusDays(day), 0, 1, null, "", amount, false, amount > 0)

    @Test fun moneyAges() {
        val l = listOf(line(0, 1_000), line(10, -300), line(20, -300), line(25, 1_000), line(30, -500))
        // 10 and 20 days, then the last purchase still uses money from day 0.
        assertEquals(20, AgeOfMoney.days(l, CalendarDate.of(2026, 3, 1)))
        assertNull(AgeOfMoney.days(l.take(2), CalendarDate.of(2026, 3, 1)))
    }

    @Test fun groupsSettleWithFewPayments() {
        val day = CalendarDate.of(2026, 5, 1)
        val costs = listOf(
            SplitCost(groupId = 1, title = "Hotel", amount = 90_000, paidBy = 0, shares = listOf(1, 1, 1), date = day),
            SplitCost(groupId = 1, title = "Fuel", amount = 30_000, paidBy = 1, shares = listOf(10_000, 20_000, 0), exact = true, date = day),
        )
        assertEquals(listOf(50_000L, -20_000L, -30_000L), SplitMath.balances(3, costs))
        val s = SplitMath.settle(SplitMath.balances(3, costs))
        assertEquals(listOf(Settlement(2, 0, 30_000), Settlement(1, 0, 20_000)), s)
        val paid = costs + s.map { SplitCost(groupId = 1, title = "", amount = it.amount, paidBy = it.from, shares = List(3) { i -> if (i == it.to) 1 else 0 }, date = day, settlement = true) }
        assertTrue(SplitMath.balances(3, paid).all { it == 0L })
        assertEquals(120_000, SplitMath.spent(paid))
        repeat(200) { n ->
            val r = Random(n); val people = r.nextInt(2, 9)
            val many = List(r.nextInt(1, 30)) { SplitCost(groupId = 1, title = "", amount = r.nextLong(1, 1_000_000), paidBy = r.nextInt(people), shares = List(people) { i -> if (i == 0) 1 else r.nextLong(0, 4) }, date = day) }
            val b = SplitMath.balances(people, many)
            assertEquals(0, b.sum())
            val plan = SplitMath.settle(b)
            assertTrue(plan.size < people)
            val after = b.toMutableList(); plan.forEach { after[it.from] += it.amount; after[it.to] -= it.amount }
            assertTrue(after.all { it == 0L })
        }
    }

    @Test fun reportsAddUp() {
        val food = Category(id = 1, name = "Food", kind = CategoryKind.EXPENSE)
        val coffee = Category(id = 2, parentId = 1, name = "Coffee", kind = CategoryKind.EXPENSE)
        val cash = Account(id = 1, name = "Cash", type = AccountType.CASH, currency = "IQD")
        fun tx(id: Long, month: Int, amount: Long, category: Long?) = Transaction(id = id, type = TxType.EXPENSE, accountId = 1, amount = -amount, currency = "IQD", date = CalendarDate.of(2026, month, 5), utcMillis = 0, categoryId = category)
        val a = Analytics(listOf(cash), listOf(food, coffee), listOf(tx(1, 1, 100, 1), tx(2, 1, 50, 2), tx(3, 2, 70, 2), tx(4, 2, 5, null)))
        val months = listOf(Period(CalendarDate.of(2026, 1, 1), CalendarDate.of(2026, 1, 31)), Period(CalendarDate.of(2026, 2, 1), CalendarDate.of(2026, 2, 28)))
        val r = ReportTable.build(a, months, income = false)
        assertEquals(listOf(150L, 75L), r.totals)
        assertEquals(listOf("Food", "Coffee", "", "Uncategorized"), r.rows.map { it.name })
        assertEquals(listOf(150L, 70L), r.rows[0].cells)
        assertEquals(225, r.total)
        assertEquals(a.spend(months[0]) + a.spend(months[1]), r.total)
    }

    @Test fun theOutlookKnowsSalariesAndBills() {
        val today = CalendarDate.of(2026, 5, 10)
        val cash = Account(id = 1, name = "Cash", type = AccountType.CASH, currency = "IQD")
        val old = (1..4).flatMap { m -> listOf(
            Transaction(id = m * 2L, type = TxType.INCOME, accountId = 1, amount = 1_000_000, currency = "IQD", date = CalendarDate.of(2026, m, 1), utcMillis = 0),
            Transaction(id = m * 2L + 1, type = TxType.EXPENSE, accountId = 1, amount = -730_000, currency = "IQD", date = CalendarDate.of(2026, m, 3), utcMillis = 0),
        ) }
        val cycle = BudgetCycle.Monthly(1)
        val a = Analytics(listOf(cash), emptyList(), old)
        val period = cycle.periodContaining(today)
        val c = FinanceContext(today, period, cycle, "IQD", a, old, listOf(AccountBalance(cash, 500_000, 500_000, 500_000)), emptyList(), emptyList(), emptyList(), emptyList(), SafeToSpendPlanner.compute(a, listOf(cash), emptyList(), emptyList(), period, today) { _, x -> x }, emptyList())
        val o = OutlookPlanner.plan(c, 90)
        assertEquals(1_000_000, o.assumedIncome)
        assertEquals(24_000, o.daily)
        assertEquals(o.forecast.end, o.months.last().balance)
        assertEquals(500_000 + o.months.sumOf { it.net }, o.forecast.end)
        assertEquals(3, o.scheduled.size)
        assertTrue(OutlookPlanner.plan(c, 90, withIncome = false).forecast.goesNegative)
        assertEquals(o.forecast.end + 2 * 100_000, OutlookPlanner.plan(c, 90, extraMonthly = 100_000).forecast.end)
        assertEquals(4, OutlookPlanner.past(c, 12).count { it.income > 0 })
    }
}
