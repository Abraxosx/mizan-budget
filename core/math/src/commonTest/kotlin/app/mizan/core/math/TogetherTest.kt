package app.mizan.core.math

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TogetherTest {
    private fun day(s: String) = CalendarDate.parse(s)

    @Test fun everybodyPaysWhatTheyHad() {
        // Sara: a kebab and half the tea. Ali: two kebabs and half the tea. 10 % service, 5 000 tax.
        val items = listOf(BillItem("Kebab", 1, 12_000, setOf(0)), BillItem("Kebab", 2, 12_000, setOf(1)), BillItem("Tea", 4, 1_000, setOf(0, 1)))
        val service = BillMath.fee(items, 1_000); assertEquals(4_000, service)
        val s = BillMath.split(items, 2, 5_000, service)
        assertEquals(listOf(BillShare(14_000, 1_750, 1_400), BillShare(26_000, 3_250, 2_600)), s.shares); assertEquals(49_000, s.total); assertEquals(0, s.open)
    }

    @Test fun notASingleUnitIsLost() {
        val random = Random(3)
        repeat(3_000) {
            val people = random.nextInt(1, 9)
            val items = List(random.nextInt(0, 8)) { BillItem("x", random.nextInt(1, 5), random.nextLong(0, 30_001), (0 until people).filter { random.nextInt(3) > 0 }.toSet()) }
            val tax = random.nextLong(0, 9_999); val service = random.nextLong(0, 9_999)
            val s = BillMath.split(items, people, tax, service)
            assertEquals(items.sumOf { it.total } + tax + service, s.total)
            assertEquals(tax, s.shares.sumOf { it.tax }); assertEquals(service, s.shares.sumOf { it.service })
            // Who had nothing pays nothing, once somebody had something.
            if (s.shares.any { it.items > 0 }) assertTrue(s.shares.all { it.items > 0 || it.total == 0L })
        }
    }

    @Test fun whatNobodyTookIsShown() {
        val s = BillMath.split(listOf(BillItem("Salad", 1, 5_000, emptySet()), BillItem("Soup", 1, 3_000, setOf(0))), 2, 0, 800)
        assertEquals(5_000, s.open); assertEquals(listOf(3_800L, 0L), s.shares.map { it.total })
        assertEquals(listOf(400L, 400L), BillMath.split(emptyList(), 2, 0, 800).shares.map { it.total })
    }

    @Test fun installments() {
        val p = InstallmentPlan(1_000_000, 12, 5, Recurrence(Frequency.MONTHLY, 1, day("2026-08-31")))
        assertEquals(1_000_000, p.parts.sum()); assertEquals(listOf(83_334L, 83_333L), p.parts.distinct())
        assertEquals(416_669, p.paidAmount); assertEquals(583_331, p.remaining); assertEquals(83_333, p.nextAmount)
        assertEquals(day("2027-01-31"), p.nextDue); assertEquals(day("2027-07-31"), p.lastDue); assertEquals(day("2027-02-28"), p.copy(paid = 6).nextDue)
        assertTrue(p.overdue(day("2027-02-01"))); assertFalse(p.overdue(day("2027-01-31")))
        val done = p.copy(paid = 12); assertTrue(done.done); assertNull(done.nextDue); assertNull(done.nextAmount); assertEquals(0, done.remaining)
    }

    @Test fun savingsCircle() {
        // Ten people, 100 000 a month, and the fourth month is mine.
        val c = CirclePlan(100_000, 10, 4, 3, false, Recurrence(Frequency.MONTHLY, 1, day("2026-10-01")))
        assertEquals(1_000_000, c.payout); assertEquals(day("2027-01-01"), c.payoutDate); assertEquals(day("2027-01-01"), c.nextDue); assertEquals(day("2027-07-01"), c.lastDue)
        assertEquals(300_000, c.position); assertEquals(700_000, c.remaining)
        val after = c.copy(paid = 4, received = true); assertEquals(-600_000, after.position); assertFalse(after.done)
        val end = c.copy(paid = 10, received = true); assertTrue(end.done); assertEquals(0, end.position); assertNull(end.nextDue)
        assertEquals(day("2026-10-22"), CirclePlan(5_000, 4, 4, 0, false, Recurrence(Frequency.WEEKLY, 1, day("2026-10-01"))).payoutDate)
    }

    @Test fun rangesOfAReport() {
        val today = day("2026-12-28")
        fun of(r: ReportRange, custom: Period? = null) = r.period(today, day("2025-03-09"), custom).let { "${it.start} ${it.end}" }
        assertEquals("2026-12-01 2026-12-31", of(ReportRange.THIS_MONTH)); assertEquals("2026-11-01 2026-11-30", of(ReportRange.LAST_MONTH))
        assertEquals("2026-11-29 2026-12-28", of(ReportRange.LAST_30)); assertEquals(30, ReportRange.LAST_30.period(today).days); assertEquals(90, ReportRange.LAST_90.period(today).days)
        assertEquals("2026-07-01 2026-12-31", of(ReportRange.LAST_6_MONTHS)); assertEquals("2026-01-01 2026-12-31", of(ReportRange.LAST_12_MONTHS)); assertEquals("2026-01-01 2026-12-31", of(ReportRange.THIS_YEAR))
        assertEquals("2025-03-09 2026-12-31", of(ReportRange.ALL)); assertEquals("2026-12-01 2026-12-31", ReportRange.ALL.period(today).let { "${maxOf(it.start, day("2026-12-01")).withDayClamped(1)} ${it.end}" })
        assertEquals("2026-05-05 2026-06-06", of(ReportRange.CUSTOM, Period(day("2026-05-05"), day("2026-06-06"))))
        val m = ReportRange.months(Period(day("2026-10-15"), day("2026-12-03"))); assertEquals(listOf("2026-10-15 2026-10-31", "2026-11-01 2026-11-30", "2026-12-01 2026-12-03"), m.map { "${it.start} ${it.end}" })
    }

    @Test fun periodsAreComparedFairly() {
        fun p(a: String, b: String) = Period(CalendarDate.parse(a), CalendarDate.parse(b))
        val today = CalendarDate.parse("2026-12-18")
        assertEquals(p("2026-11-01", "2026-11-18"), ReportRange.before(p("2026-12-01", "2026-12-31"), today))
        assertEquals(p("2026-10-01", "2026-10-31"), ReportRange.before(p("2026-11-01", "2026-11-30"), today))
        assertEquals(p("2026-01-01", "2026-06-18"), ReportRange.before(p("2026-07-01", "2026-12-31"), today))
        assertEquals(p("2026-10-20", "2026-11-18"), ReportRange.before(p("2026-11-19", "2026-12-18"), today))
        assertEquals(p("2025-03-01", "2025-12-31"), ReportRange.before(ReportRange.THIS_YEAR.period(CalendarDate.parse("2026-10-31")), CalendarDate.parse("2026-10-31")))
    }
}
