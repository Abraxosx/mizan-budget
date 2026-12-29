package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BillsTest {
    private fun day(s: String) = CalendarDate.parse(s)
    private val today = day("2026-12-29")
    private fun bill(id: Long, name: String, amount: Long, next: String, subscription: Boolean = false) = RecurringItem(id, name, TxType.EXPENSE, amount, 1, recurrence = Recurrence(Frequency.MONTHLY, 1, day(next)), nextDate = day(next), subscription = subscription)

    @Test fun presetsLeadToRealCategories() {
        assertEquals(BillPresets.all.size, BillPresets.all.map { it.key }.toSet().size)
        for (x in BillPresets.all) {
            val top = assertNotNull(Starter.library.firstOrNull { it.name == x.category }, x.key)
            assertTrue(top.children.any { it.name == x.sub }, "${x.key}: ${x.category} / ${x.sub}")
        }
        assertEquals("netflix", BillPresets.guess("netflix family")?.key); assertNull(BillPresets.guess("Uncle Hama"))
        val there = listOf(Category(1, null, "Utilities", CategoryKind.EXPENSE), Category(2, 1, "Generator", CategoryKind.EXPENSE))
        assertEquals(2, BillPresets.categoryFor(BillPresets.of("generator")!!, there)); assertEquals(1, BillPresets.categoryFor(BillPresets.of("water")!!, there)); assertNull(BillPresets.categoryFor(BillPresets.of("netflix")!!, there))
    }

    @Test fun whatAYearCosts() {
        fun r(f: Frequency, n: Int) = Recurrence(f, n, today)
        assertEquals(120_000, BillInsight.yearly(10_000, r(Frequency.MONTHLY, 1))); assertEquals(40_000, BillInsight.yearly(10_000, r(Frequency.MONTHLY, 3))); assertEquals(520_000, BillInsight.yearly(10_000, r(Frequency.WEEKLY, 1))); assertEquals(5_000, BillInsight.yearly(10_000, r(Frequency.YEARLY, 2)))
    }

    @Test fun aPriceThatWentUp() {
        fun p(vararg x: Pair<String, Long>) = x.map { BillPrice(1, day(it.first), it.second) }
        assertEquals(PriceHike(15_000, 18_000, day("2026-12-20")), BillInsight.hike(p("2026-01-01" to 15_000, "2026-12-20" to 18_000), today)); assertEquals(2_000, BillInsight.hike(p("2026-01-01" to 15_000, "2026-12-20" to 18_000), today)!!.bps)
        assertNull(BillInsight.hike(p("2026-01-01" to 15_000), today)); assertNull(BillInsight.hike(p("2026-01-01" to 15_000, "2026-12-20" to 12_000), today)); assertNull(BillInsight.hike(p("2025-01-01" to 15_000, "2026-02-20" to 18_000), today), "old news")
    }

    @Test fun theNextSevenDays() {
        val l = listOf(bill(1, "Rent", 400_000, "2027-01-01"), bill(2, "Netflix", 15_000, "2026-12-30", true), bill(3, "Water", 9_000, "2027-01-20"), bill(4, "Net", 40_000, "2026-12-25").copy(active = false), bill(5, "Late", 5_000, "2026-12-20"))
        val i = Installment(9, "Phone", 600_000, 6, 1, Recurrence(Frequency.MONTHLY, 1, day("2026-12-03")), 1)
        val due = BillInsight.dueSoon(l, listOf(i), emptyList(), mapOf(2L to SubscriptionInfo(2, trialEnds = day("2026-12-30"))), today)
        assertEquals(listOf("Late", "Netflix", "Rent", "Phone"), due.map { it.name }); assertEquals(today, due[0].on); assertTrue(due[1].trial); assertEquals("subscriptions", due[1].route)
        assertEquals(listOf("Netflix"), BillInsight.trialsEnding(l, mapOf(2L to SubscriptionInfo(2, trialEnds = day("2026-12-30")), 1L to SubscriptionInfo(1, trialEnds = day("2027-02-01"))), today).map { it.first.name })
        // The day of the generator has come, and nobody has said yet that it is paid.
        val waiting = Transaction(70, TxType.EXPENSE, 1, -60_000, "IQD", day("2026-12-27"), 0, status = TxStatus.PENDING, recurringId = 5)
        val more = BillInsight.dueSoon(l, emptyList(), emptyList(), emptyMap(), today, waiting = listOf(waiting, waiting.copy(id = 71, status = TxStatus.CLEARED), waiting.copy(id = 72, recurringId = null)))
        assertEquals(listOf("p70", "r5"), more.take(2).map { it.key }); assertEquals("Late", more[0].name); assertEquals(60_000, more[0].amount); assertEquals("tx/70", more[0].route)
        // After a pause of half a year nothing is caught up on.
        val back = BillInsight.resume(bill(1, "x", 1, "2026-06-15").copy(active = false), today); assertEquals(day("2027-01-15"), back.nextDate); assertTrue(back.active)
    }

    @Test fun fastAndCalm() {
        val month = Period(day("2026-12-01"), day("2026-12-31"))
        assertEquals(Velocity.FAST, Velocity.of(8_000, month, day("2026-12-10"))); assertEquals(Velocity.EVEN, Velocity.of(3_500, month, day("2026-12-10"))); assertEquals(Velocity.CALM, Velocity.of(1_000, month, day("2026-12-20"))); assertEquals(Velocity.EVEN, Velocity.of(9_000, month, day("2026-12-01"))); assertEquals(Velocity.EVEN, Velocity.of(9_000, month, day("2026-11-01")))
    }

    @Test fun thePaydaySheet() {
        val accounts = listOf(Account(1, "Bank", AccountType.BANK, "IQD"), Account(2, "Box", AccountType.SAVINGS, "IQD", savings = true))
        val cats = listOf(Category(1, null, "Salary", CategoryKind.INCOME, icon = "work"), Category(2, null, "Savings", CategoryKind.EXPENSE), Category(3, null, "Groceries", CategoryKind.EXPENSE))
        val budgets = listOf(Budget(1, "Savings", listOf(2), 0, startDate = today, shareBps = 2_000), Budget(2, "Groceries", listOf(3), 0, startDate = today, shareBps = 3_000), Budget(3, "Fixed", listOf(4), 200_000, startDate = today))
        val p = Payday.plan(accounts, cats, emptyList(), listOf(bill(1, "Rent", 400_000, "2027-01-01"), bill(2, "Far", 1, "2027-02-20")), emptyList(), emptyList(), budgets, 2, Period(day("2026-12-25"), day("2027-01-24")), today, salaryNow = 1_500_000)
        assertEquals(listOf("r1", "savings"), p.steps.map { it.key }); assertEquals(300_000, p.steps.last().amount); assertEquals(listOf("Groceries" to 450_000L), p.limits); assertEquals(1, p.accountId); assertEquals(1, p.categoryId)
        val open = Transaction(70, TxType.EXPENSE, 1, -400_000, "IQD", today, 0, status = TxStatus.PENDING, recurringId = 1)
        val q = Payday.plan(accounts, cats, listOf(open), listOf(bill(1, "Rent", 400_000, "2027-02-01")), emptyList(), emptyList(), emptyList(), 2, Period(day("2026-12-25"), day("2027-01-24")), today, salaryNow = 1_500_000)
        assertEquals(listOf("p70" to 400_000L), q.steps.map { it.key to it.amount })
        assertEquals(0, Payday.plan(accounts, cats, emptyList(), emptyList(), emptyList(), emptyList(), budgets, 2, Period(day("2026-12-25"), day("2027-01-24")), today).amount)
    }
}
