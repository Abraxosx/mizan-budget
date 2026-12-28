package app.mizan.core.domain

import app.mizan.core.math.BillItem
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TogetherTest {
    private fun day(s: String) = CalendarDate.parse(s)
    private fun monthly(s: String) = Recurrence(Frequency.MONTHLY, 1, day(s))
    private val phone = Installment(1, "Phone", 600_000, 6, 2, monthly("2026-10-05"), 1, 14)
    private val circle = SavingsCircle(2, "Family circle", 100_000, 10, 4, 3, false, monthly("2026-10-01"), 1)

    @Test fun anOutingKnowsWhoOwesWhat() {
        val o = Outing(1, "Dinner", day("2026-12-20"), "IQD", listOf(OutingPerson("Me"), OutingPerson("Sara"), OutingPerson("Ali", paid = true)), listOf(BillItem("Mixed grill", 1, 30_000, setOf(0, 1, 2)), BillItem("Juice", 2, 3_000, setOf(1))), 0, 3_600)
        assertEquals(listOf(11_000L, 17_600L, 11_000L), o.bill.shares.map { it.total }); assertEquals(11_000, o.mine)
        assertEquals(listOf(0L, 17_600L, 0L), o.owed); assertEquals(17_600, o.open); assertTrue(!o.settled)
        // Somebody else paid: what I owe is open until I say that I paid.
        assertEquals(listOf(11_000L, 0L, 0L), o.copy(payer = 1).owed)
        assertTrue(o.copy(people = o.people.map { it.copy(paid = true) }).settled)
    }

    @Test fun whatIsPromisedIsPlanned() {
        val s = Commitments.scheduled(listOf(phone), listOf(circle), 18, day("2026-12-20"))
        // The December part of the phone is late and counts for today, together with nothing else.
        assertEquals(listOf("Phone" to "2026-12-20", "Phone" to "2027-01-05", "Family circle" to "2027-01-01"), s.map { it.name to it.nextDate.toString() })
        assertTrue(s.all { it.id < 0 } && s.map { it.id }.toSet().size == 3); assertEquals(18, s.last().categoryId)
        val year = ScheduleBuilder.upcoming(s, Period(day("2026-12-20"), day("2027-12-31")))
        assertEquals(phone.plan.remaining, -year.filter { it.label == "Phone" }.sumOf { it.amount }); assertEquals(circle.plan.remaining, -year.filter { it.label == "Family circle" }.sumOf { it.amount })
        assertEquals(emptyList(), Commitments.scheduled(listOf(phone.copy(paid = 6)), listOf(circle.copy(paid = 10)), null, day("2026-12-20")))
        assertEquals(200_000, Commitments.dueIn(listOf(phone), listOf(circle), Period(day("2027-01-01"), day("2027-01-31"))) { _, a -> a })
    }

    @Test fun remindersForPaymentsAndForThePayout() {
        val r = Commitments.reminders(listOf(phone), listOf(circle), day("2026-12-30"))
        assertEquals(listOf(Triple("Phone", 100_000L, false), Triple("Family circle", 100_000L, false), Triple("Family circle", 1_000_000L, true)), r.map { Triple(it.name, it.amount, it.payout) })
        assertEquals(3, r.map { it.key }.toSet().size)
        assertEquals(emptyList(), Commitments.reminders(listOf(phone.copy(remind = false)), listOf(circle.copy(paid = 4, received = true)), day("2026-12-30")))
    }
}
