package app.mizan.core.domain

import app.mizan.core.math.*
import kotlin.test.*

class HelpersTest {
    private val today = CalendarDate.of(2026, 12, 29); private val month = Period(CalendarDate.of(2026, 12, 1), CalendarDate.of(2026, 12, 31))
    private fun spend(id: Long, amount: Long, account: Long = 1, category: Long? = null, day: CalendarDate = today, payee: String = "Shop", bill: Long? = null) = Transaction(id, TxType.EXPENSE, account, -amount, "IQD", day, 0, categoryId = category, payee = payee, recurringId = bill)

    @Test fun theLineOnHome() {
        fun due(name: String, on: Int) = DueBill(name, 1, 1, today.plusDays(on), name, "")
        fun line(d: List<DueBill> = emptyList(), left: Long = 5, used: Long = 100) = DailyLine.of(d, left, 10, used, 9_000, today)
        assertEquals(DailyLine.Kind.FINE, line().kind); assertEquals(DailyLine(DailyLine.Kind.DUE_SOON, "Rent", 2), line(listOf(due("Water", 5), due("Rent", 2)))); assertEquals("Rent", line(listOf(due("Rent", 0))).name)
        assertEquals(2, line(listOf(due("a", -3), due("b", 0))).days); assertEquals(DailyLine.Kind.OVER, line(listOf(due("a", 0)), left = -1).kind); assertEquals(DailyLine.Kind.AHEAD, DailyLine.of(emptyList(), 5, 10, 6_000, 4_000, today).kind)
        assertEquals(DailyLine.Kind.NO_INCOME, DailyLine.of(emptyList(), 0, 0, 0, 0, today).kind); assertEquals(DailyLine(DailyLine.Kind.DUE_TODAY, "Netflix"), DailyLine.of(listOf(due("Netflix", 0)), -13, 0, 0, 0, today))
    }
    @Test fun aRuleShowsWhatItWouldChange() {
        val rule = Rule(name = "Noori", payeeContains = "noori", setCategoryId = 7)
        val l = listOf(spend(1, 5, payee = "Noori Food"), spend(2, 5, category = 7, payee = "Noori Food"), spend(3, 5, payee = "Other"), spend(4, 5, payee = "NOORI").copy(splits = listOf(TxSplit(categoryId = 1, amount = 5))))
        assertEquals(listOf(1L), RuleTrial.changes(rule, l).map { it.first.id }); assertEquals(7L, RuleTrial.changes(rule, l)[0].second.categoryId); assertEquals(5L, RuleTrial.changes(rule, l)[0].second.amount)
    }
    @Test fun moneyThatBelongsToTheCard() {
        val accounts = listOf(Account(1, "Cash", AccountType.CASH, "IQD"), Account(2, "Visa", AccountType.CARD, "IQD"), Account(3, "Old", AccountType.CARD, "IQD"))
        val e = CardEnvelope.of(accounts, mapOf(1L to 100L, 2L to -80L, 3L to 0L), listOf(spend(1, 50, 2, 11), spend(2, 30, 2, 10), spend(3, 9, 1, 10)), month) { if (it == 11L) 10L else it }
        assertEquals(1, e.size); assertEquals(80, e[0].owed); assertEquals(listOf(10L to 80L), e[0].from); assertTrue(e[0].covered)
        // Two cards cannot both be paid from the same money.
        val two = CardEnvelope.of(accounts, mapOf(1L to 100L, 2L to -80L, 3L to -60L), emptyList(), month) { it }; assertEquals(listOf(true, false), two.map { it.covered })
    }
    @Test fun billsThatChange() {
        val r = Recurrence(Frequency.MONTHLY, 1, CalendarDate.of(2025, 1, 5)); val x = RecurringItem(4, "Generator", TxType.EXPENSE, 50_000, 1, recurrence = r, nextDate = CalendarDate.of(2027, 1, 5))
        val paid = listOf(spend(1, 30_000, bill = 4, day = CalendarDate.of(2026, 1, 5))) + (9..12).map { spend(it.toLong(), it * 10_000L, bill = 4, day = CalendarDate.of(2026, it, 5)) }
        assertEquals(50_000L, BillGuess.amount(x, paid, today)); assertEquals(110_000L, BillGuess.amount(x.copy(averaging = Averaging.LAST_THREE), paid, today)); assertEquals(30_000L, BillGuess.amount(x.copy(averaging = Averaging.LAST_YEAR), paid, today))
        assertEquals(50_000L, BillGuess.amount(x.copy(averaging = Averaging.LAST_THREE), emptyList(), today))
    }
    @Test fun subscriptionsNobodyUses() {
        val r = Recurrence(Frequency.MONTHLY, 1, CalendarDate.of(2026, 1, 5)); fun s(id: Long, amount: Long, anchor: CalendarDate = r.anchor) = RecurringItem(id, "S$id", TxType.EXPENSE, amount, 1, recurrence = r.copy(anchor = anchor), nextDate = today, subscription = true)
        val l = SubscriptionAudit.idle(listOf(s(1, 10), s(2, 20), s(3, 30, today.plusDays(-10)), s(4, 5)), mapOf(2L to SubscriptionInfo(2, lastUsed = today.plusDays(-20)), 4L to SubscriptionInfo(4, lastUsed = today.plusDays(-120))), today)
        assertEquals(listOf(1L to 120L, 4L to 60L), l.map { it.item.id to it.yearly })
    }
    @Test fun pricesOverTime() {
        fun item(list: Long, price: Long, daysAgo: Int) = ShoppingItem(listId = list, name = "Chicken", unit = ShoppingUnit.KG, price = price, boughtOn = today.plusDays(-daysAgo))
        val t = PriceTrail.of("chicken", ShoppingUnit.KG, listOf(item(1, 8_250, 1), item(1, 6_500, 120), item(2, 6_000, 30)), mapOf(1L to "Carrefour", 2L to "Bazaar"), today)
        assertEquals(listOf(6_500L, 6_000L, 8_250L), t.points.map { it.price }); assertEquals("Bazaar", t.best); assertEquals(2_692L, t.changeBps)
        assertNull(PriceTrail.of("chicken", ShoppingUnit.KG, listOf(item(1, 5, 1)), mapOf(1L to "X"), today).best)
    }
    @Test fun twoFutures() {
        val o = Outlook(ForecastMath.project(1_000, today, 90, emptyList(), 1), emptyList(), 1, emptyList(), 0)
        val car = listOf(LifeEvent("Car", once = -300, monthly = -50, afterMonths = 1)); val f = Scenarios.with(o, today, 1_000, 90, car)
        assertEquals(910L, o.forecast.end); assertEquals(910L - 300 - 50 * 3, f.end + 0L.also { assertEquals(f.points.size, o.forecast.points.size) })
        assertEquals(car[0], LifeEvent.read(car[0].write())); assertNull(LifeEvent.read("x"))
    }
    @Test fun simpleModeKeepsWhatIsNeeded() { assertTrue(SimpleMode.shows("accounts", true)); assertFalse(SimpleMode.shows("business", true)); assertTrue(SimpleMode.shows("business", false)) }
}
