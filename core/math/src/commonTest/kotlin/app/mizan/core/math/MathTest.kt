package app.mizan.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun d(s: String) = CalendarDate.parse(s)

class MoneyMathTest {
    @Test fun roundsHalfToEven() {
        assertEquals(2, MoneyMath.mulDiv(5, 1, 2))
        assertEquals(4, MoneyMath.mulDiv(7, 1, 2))
        assertEquals(-2, MoneyMath.mulDiv(-5, 1, 2))
        assertEquals(3, MoneyMath.mulDiv(10, 1, 3))
    }

    @Test fun survivesProductsBeyond64Bits() {
        assertEquals(4_000_000_000_000_000_000, MoneyMath.mulDiv(4_000_000_000_000_000_000, 7_000_000_000, 7_000_000_000))
        assertEquals(1_310_500_000_000_000, MoneyMath.mulDiv(1_000_000_000_000_000, 1_310_500_000, 1_000_000_000))
        assertFailsWith<ArithmeticException> { MoneyMath.mulDiv(Long.MAX_VALUE, 3, 2) }
    }

    @Test fun additionDetectsOverflow() {
        assertFailsWith<ArithmeticException> { MoneyMath.add(Long.MAX_VALUE, 1) }
        assertFailsWith<ArithmeticException> { MoneyMath.sub(Long.MIN_VALUE, 1) }
    }

    @Test fun evenSplitNeverLosesAUnit() {
        assertEquals(listOf(6_000L, 6_000L, 6_000L), MoneyMath.splitEvenly(18_000, 3))
        assertEquals(listOf(34L, 33L, 33L), MoneyMath.splitEvenly(100, 3))
        assertEquals(listOf(-34L, -33L, -33L), MoneyMath.splitEvenly(-100, 3))
    }

    @Test fun weightedSplitAlwaysSumsToTotal() {
        for (total in listOf(1L, 99L, 100L, 1_001L, 987_654_321L, -100L)) {
            for (w in listOf(listOf(1L, 1L, 1L), listOf(5_000L, 3_000L, 2_000L), listOf(0L, 7L, 13L), listOf(2L, 3L))) {
                val parts = MoneyMath.splitByWeights(total, w)
                assertEquals(total, parts.sum(), "total=$total weights=$w")
                w.forEachIndexed { i, x -> if (x == 0L) assertEquals(0L, parts[i]) }
            }
        }
        assertEquals(listOf(50L, 30L, 20L), MoneyMath.splitByWeights(100, listOf(5, 3, 2)))
    }

    @Test fun deltaHasNoBaselineAtZero() {
        assertNull(MoneyMath.deltaBps(100, 0))
        assertEquals(2_500L, MoneyMath.deltaBps(125, 100))
        assertEquals(-5_000L, MoneyMath.deltaBps(50, 100))
        assertEquals(5_000L, MoneyMath.deltaBps(-50, -100))
    }
}

class FxTest {
    private val usd = Currencies.of("USD")
    private val iqd = Currencies.of("IQD")
    private val kwd = Currencies.of("KWD")

    @Test fun convertsAcrossDecimalCounts() {
        val rate = Fx.parseRate("1310.5")!!
        assertEquals(13_105L, Fx.convert(1_000, usd, iqd, rate)) // $10.00
        assertEquals(1_000L, Fx.convert(13_105, iqd, usd, Fx.inverse(rate)))
        assertEquals(3_070L, Fx.convert(1_000, usd, kwd, Fx.parseRate("0.307")!!)) // 10.00 USD = 3.070 KWD
    }

    @Test fun parsesRatesExactly() {
        assertEquals(1_310_500_000_000, Fx.parseRate("1310.5"))
        assertEquals("1310.5", Fx.formatRate(1_310_500_000_000))
        assertNull(Fx.parseRate("0"))
        assertNull(Fx.parseRate("1.2.3"))
        assertNull(Fx.parseRate("abc"))
    }

    @Test fun lockedRateIsIndependentOfLaterRates() {
        val locked = Fx.convert(5_000, usd, iqd, Fx.parseRate("1500")!!)
        Fx.convert(5_000, usd, iqd, Fx.parseRate("1310")!!)
        assertEquals(75_000L, locked)
    }
}

class CalendarDateTest {
    @Test fun roundTripsFourHundredYears() {
        var date = d("1900-01-01")
        repeat(146_097) {
            assertEquals(date, CalendarDate.parse(date.toString()))
            date = date.plusDays(1)
        }
        assertEquals("2300-01-01", date.toString())
    }

    @Test fun knownWeekdays() {
        assertEquals(Weekday.SATURDAY, d("2026-12-26").weekday)
        assertEquals(Weekday.THURSDAY, d("1970-01-01").weekday)
        assertEquals(0L, d("1970-01-01").epochDay)
    }

    @Test fun monthMathClamps() {
        assertEquals("2027-02-28", d("2027-01-31").plusMonths(1).toString())
        assertEquals("2028-02-29", d("2028-01-31").plusMonths(1).toString())
        assertEquals("2026-11-30", d("2027-01-30").plusMonths(-2).toString())
    }

    @Test fun rejectsNonsense() {
        assertNull(CalendarDate.parseOrNull("2026-02-30"))
        assertNull(CalendarDate.parseOrNull("2026/02/10"))
    }

    @Test fun utcInstantMapsToLocalDay() {
        val late = d("2026-12-26").epochDay * 86_400_000L + 22 * 3_600_000L
        assertEquals("2026-12-27", CalendarDate.fromUtcMillis(late, 3 * 3_600_000L).toString())
        assertEquals("2026-12-26", CalendarDate.fromUtcMillis(late, 0).toString())
    }
}

class BudgetCycleTest {
    @Test fun paydayOnThe25th() {
        val c = BudgetCycle.Monthly(25)
        assertEquals(Period(d("2026-12-25"), d("2027-01-24")), c.periodContaining(d("2026-12-26")))
        assertEquals(Period(d("2026-11-25"), d("2026-12-24")), c.periodContaining(d("2026-12-24")))
    }

    @Test fun day31WorksInShortMonths() {
        val c = BudgetCycle.Monthly(31)
        assertEquals(Period(d("2027-02-28"), d("2027-03-30")), c.periodContaining(d("2027-03-15")))
        assertEquals(Period(d("2027-01-31"), d("2027-02-27")), c.periodContaining(d("2027-02-10")))
    }

    @Test fun periodsTileWithoutGapsOrOverlap() {
        val cycles = listOf(
            BudgetCycle.Monthly(1), BudgetCycle.Monthly(29), BudgetCycle.Monthly(31),
            BudgetCycle.EveryDays(d("2026-01-09"), 14),
            BudgetCycle.Paydays(listOf(d("2026-03-02"), d("2026-04-01"), d("2026-04-28"))),
        )
        for (c in cycles) {
            var p = c.periodContaining(d("2025-12-01"))
            repeat(40) {
                p.dates().forEach { day -> assertEquals(p, c.periodContaining(day), "$c on $day") }
                val n = c.next(p)
                assertEquals(p.end.plusDays(1), n.start, "$c")
                assertEquals(p, c.previous(n), "$c")
                p = n
            }
        }
    }

    @Test fun encodingRoundTrips() {
        for (c in listOf(
            BudgetCycle.Monthly(25), BudgetCycle.EveryDays(d("2026-01-09"), 14),
            BudgetCycle.Paydays(listOf(d("2026-03-02"), d("2026-04-01"))),
        )) assertEquals(c, BudgetCycle.decode(c.encode()))
        assertEquals(BudgetCycle.Monthly(1), BudgetCycle.decode("garbage"))
    }

    @Test fun weekStartsOnSaturday() {
        assertEquals(Period(d("2026-12-26"), d("2027-01-01")), TimeRanges.weekOf(d("2026-12-30"), Weekday.SATURDAY))
    }

    @Test fun previousPeriodMatchesShape() {
        val c = BudgetCycle.Monthly(1)
        val jan = TimeRanges.monthOf(d("2027-01-10"))
        assertEquals(TimeRanges.monthOf(d("2026-12-01")), TimeRanges.previous(RangeKind.MONTH, jan, c))
        assertEquals(jan, TimeRanges.shift(RangeKind.MONTH, TimeRanges.monthOf(d("2026-12-01")), c, true))
    }
}

class RecurrenceTest {
    @Test fun monthEndBillDoesNotDrift() {
        val r = Recurrence(Frequency.MONTHLY, 1, d("2027-01-31"))
        val got = r.occurrencesIn(Period(d("2027-01-01"), d("2027-04-30"))).map { it.toString() }
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30"), got)
    }

    @Test fun respectsEndDateAndFarStart() {
        val r = Recurrence(Frequency.WEEKLY, 2, d("2020-01-03"), until = d("2026-12-31"))
        assertEquals(listOf(d("2026-12-11"), d("2026-12-25")), r.occurrencesIn(Period(d("2026-12-10"), d("2027-02-01"))))
        assertNull(r.nextOnOrAfter(d("2027-01-01")))
    }

    @Test fun yearlyBillBecomesMonthlyShare() {
        assertEquals(10_000L, Recurrence(Frequency.YEARLY, 1, d("2026-01-01")).monthlyEquivalent(120_000))
    }
}

class BudgetMathTest {
    private val dec = Period(d("2026-12-01"), d("2026-12-31"))

    @Test fun rolloverModes() {
        assertEquals(0L, BudgetMath.carryOut(100, 60, RolloverMode.NONE))
        assertEquals(40L, BudgetMath.carryOut(100, 60, RolloverMode.UNUSED_ONLY))
        assertEquals(0L, BudgetMath.carryOut(100, 130, RolloverMode.UNUSED_ONLY))
        assertEquals(-30L, BudgetMath.carryOut(100, 130, RolloverMode.FULL))
        assertEquals(20L, BudgetMath.carryThrough(listOf(100L to 130L, 100L to 50L), RolloverMode.FULL))
        assertEquals(50L, BudgetMath.carryThrough(listOf(100L to 130L, 100L to 50L), RolloverMode.UNUSED_ONLY))
    }

    @Test fun statusLevelsAndPace() {
        val s = BudgetMath.status(1_000, 200, 900, dec, d("2026-12-15"))
        assertEquals(1_200L, s.available)
        assertEquals(300L, s.remaining)
        assertEquals(7_500L, s.usedBps)
        assertEquals(BudgetLevel.WARNING, s.level)
        assertEquals(1_860L, s.projectedSpend)
        assertEquals(BudgetLevel.OVER, BudgetMath.status(0, 0, 1, dec, d("2026-12-15")).level)
        assertEquals(BudgetLevel.OK, BudgetMath.status(0, 0, 0, dec, d("2026-12-15")).level)
    }

    private fun safe(atHand: Long, salary: String, today: String, bills: Long = 0) = SafeToSpendMath.compute(SafeToSpendInput(atHand, bills), d(salary), d(today))

    @Test fun safeToSpendStartsWithTheMoneyThatIsThere() {
        val r = SafeToSpendMath.compute(SafeToSpendInput(1_000_000, 200_000, 100_000, 50_000, 40_000, income = 9, spent = 7), d("2027-01-01"), d("2026-12-22"))
        assertEquals(610_000L, r.total); assertEquals(11, r.daysRemaining); assertEquals(610_000L / 11, r.dailyAllowance)
    }

    @Test fun theDailyFigureLastsUntilTheSalary() {
        for ((salary, today, days) in listOf(
            Triple("2027-01-01", "2026-12-30", 3), Triple("2026-12-15", "2026-12-01", 15), Triple("2026-12-25", "2026-11-25", 31), Triple("2026-12-26", "2026-12-25", 2),
            Triple("2026-12-25", "2026-12-25", 1), Triple("2028-03-01", "2028-02-28", 3), Triple("2027-03-01", "2027-02-28", 2), Triple("2028-02-29", "2028-02-01", 29),
        )) safe(900_001, salary, today).let { assertEquals(days, it.daysRemaining, "$today to $salary"); assertEquals(900_001L / days, it.dailyAllowance) }
    }

    /** Today and the payday are both counted: half for today and half for tomorrow, and twenty days get a twentieth each. */
    @Test fun theDailyFigureKeepsSomethingForThePayday() {
        safe(100_000, "2027-01-01", "2026-12-31").let { assertEquals(2, it.daysRemaining); assertEquals(50_000L, it.dailyAllowance) }
        safe(244_750, "2027-01-01", "2026-12-31").let { assertEquals(122_375L, it.dailyAllowance); assertEquals(244_750L, it.total) }
        // The 20th day, counting today, is the payday.
        safe(200_000, "2026-12-20", "2026-12-01").let { assertEquals(20, it.daysRemaining); assertEquals(10_000L, it.dailyAllowance) }
    }

    @Test fun safeToSpendNeverPromisesMoneyWhenNegative() {
        safe(100, "2027-01-01", "2026-12-22", bills = 200).let { assertEquals(-100L, it.total); assertEquals(0L, it.dailyAllowance) }
        safe(200, "2027-01-01", "2026-12-22", bills = 200).let { assertEquals(0L, it.total); assertEquals(0L, it.dailyAllowance) }
    }

    private fun next(day: Int, today: String, moved: String? = null, last: String? = null) = SalaryDay.next(BudgetCycle.Monthly(day), moved?.let(::d), last?.let(::d), d(today)).toString()

    @Test fun theNextSalaryFollowsTheCalendar() {
        assertEquals("2027-01-01", next(1, "2026-12-30")); assertEquals("2027-01-15", next(15, "2026-12-15", last = "2026-12-15")); assertEquals("2026-12-25", next(25, "2026-12-24"))
        // On the payday the money lasts one more day, until the salary is in. It may have come early.
        assertEquals("2026-12-25", next(25, "2026-12-25", last = "2026-11-25")); assertEquals("2027-01-25", next(25, "2026-12-25", last = "2026-12-25")); assertEquals("2027-01-25", next(25, "2026-12-25", last = "2026-12-22"))
        assertEquals("2028-02-29", next(31, "2028-02-10")); assertEquals("2027-02-28", next(31, "2027-02-10")); assertEquals("2027-01-31", next(31, "2026-12-31", last = "2026-12-31"))
    }

    @Test fun aMovedPaydayCountsAtOnceAndOnlyOnce() {
        assertEquals("2026-12-26", next(25, "2026-12-25", moved = "2026-12-26", last = "2026-11-25"))
        assertEquals("2026-12-26", next(25, "2026-12-26", moved = "2026-12-26", last = "2026-11-25"))
        assertEquals("2027-01-25", next(25, "2026-12-26", moved = "2026-12-26", last = "2026-12-26"))
        assertEquals("2027-01-25", next(25, "2026-12-27", moved = "2026-12-26", last = "2026-11-25"))
        // Moved ahead of time.
        assertEquals("2027-01-28", next(25, "2027-01-20", moved = "2027-01-28", last = "2026-12-25"))
    }

    @Test fun theQuestionWaitsForTheDayThatWasGiven() {
        fun ask(today: String, moved: String? = null, last: String? = "2026-11-25", asked: String? = null) = SalaryDay.ask(BudgetCycle.Monthly(25), moved?.let(::d), last?.let(::d), asked?.let(::d), d(today))
        assertFalse(ask("2026-12-24")); assertTrue(ask("2026-12-25")); assertTrue(ask("2026-12-27")); assertFalse(ask("2026-12-31"))
        assertFalse(ask("2026-12-25", last = "2026-12-25")); assertTrue(ask("2026-12-25", last = null))
        assertFalse(ask("2026-12-25", moved = "2026-12-28", asked = "2026-12-25")); assertFalse(ask("2026-12-27", moved = "2026-12-28", asked = "2026-12-25")); assertTrue(ask("2026-12-28", moved = "2026-12-28", asked = "2026-12-25"))
        assertFalse(ask("2026-12-28", moved = "2026-12-28", asked = "2026-12-28")); assertFalse(ask("2026-12-26", asked = "2026-12-25"))
        assertTrue(ask("2027-01-25", moved = "2026-12-28", last = "2026-12-28", asked = "2026-12-28"))
    }

    @Test fun reconciliation() {
        assertEquals(-500L, LedgerMath.reconciliationEntry(10_500, 10_000))
        assertNull(LedgerMath.reconciliationEntry(10, 10))
        assertEquals(0L, LedgerMath.remainingToAllocate(100, listOf(60, 40)))
        assertEquals(1_250L, LedgerMath.balance(1_000, listOf(500, -250)))
    }

    @Test fun meanAndMedian() {
        assertEquals(3L, StatsMath.median(listOf(1, 3, 100)))
        assertEquals(2L, StatsMath.median(listOf(1, 3)))
        assertEquals(35L, StatsMath.mean(listOf(1, 3, 100)))
        assertEquals(0L, StatsMath.median(emptyList()))
    }

    @Test fun noSpendStreakStopsAtLastSpend() {
        assertEquals(3, StatsMath.noSpendStreak(setOf(d("2026-12-10")), d("2026-12-13"), d("2026-12-01")))
        assertEquals(2, StatsMath.noSpendStreak(emptySet(), d("2026-12-02"), d("2026-12-01")))
    }
}

class FrameworksTest {
    @Test fun fiftyThirtyTwenty() {
        val r = FiftyThirtyTwenty.evaluate(1_000_001, mapOf(Bucket.NEEDS to 600_000, Bucket.WANTS to 200_000))
        assertEquals(1_000_001L, r.sumOf { it.target })
        assertEquals(6_000L, r[0].actualBps)
        assertTrue(r[0].gap < 0)
        assertTrue(r[1].gap > 0)
    }

    @Test fun suggestedLimitsOnlyCutOverspentBuckets() {
        val limits = FiftyThirtyTwenty.suggestLimits(
            1_000, mapOf(1L to (Bucket.NEEDS to 300L), 2L to (Bucket.WANTS to 400L), 3L to (Bucket.WANTS to 200L)),
        )
        assertEquals(300L, limits[1])
        assertEquals(300L, limits.getValue(2) + limits.getValue(3))
        assertEquals(200L, limits[2])
    }

    @Test fun zeroBasedAndPayYourselfFirst() {
        assertEquals(0L, ZeroBased.unassigned(1_000, listOf(400, 600)))
        assertEquals(200L to 800L, PayYourselfFirst.spendable(1_000, 2_000))
    }

    @Test fun emergencyRunway() {
        val r = EmergencyFund.runway(350, 100, 6)
        assertEquals(350L, r.centiMonths)
        assertEquals(250L, r.shortfall)
        assertEquals(0L, EmergencyFund.runway(100, 0, 6).centiMonths)
    }

    @Test fun sinkingFundRoundsUp() {
        assertEquals(34L, SinkingFunds.monthly(100, 0, d("2026-12-26"), d("2027-03-01")))
        assertEquals(0L, SinkingFunds.monthly(100, 100, d("2026-12-26"), d("2027-03-01")))
        assertEquals(100L, SinkingFunds.monthly(100, 0, d("2026-12-26"), d("2026-12-28")))
    }

    private val debts = listOf(
        DebtInput(1, "Card", 300_000, 2_400, 15_000),
        DebtInput(2, "Phone", 60_000, 0, 10_000),
        DebtInput(3, "Car", 900_000, 700, 30_000),
    )

    @Test fun avalancheNeverCostsMoreInterest() {
        val snow = assertNotNull(DebtMath.plan(debts, 50_000, PayoffStrategy.SNOWBALL))
        val ava = assertNotNull(DebtMath.plan(debts, 50_000, PayoffStrategy.AVALANCHE))
        assertTrue(ava.totalInterest <= snow.totalInterest)
        assertEquals(2L, snow.payoffMonths.first().first)
        assertEquals(1L, ava.payoffMonths.minBy { if (it.first == 2L) 999 else it.second }.first)
        for (p in listOf(snow, ava)) {
            assertEquals(1_260_000 + p.totalInterest, p.totalPaid)
            assertEquals(0L, p.balances.last())
            assertEquals(3, p.payoffMonths.size)
        }
    }

    @Test fun hopelessDebtIsReported() {
        assertNull(DebtMath.plan(listOf(DebtInput(1, "X", 1_000_000, 3_600, 10_000)), 0, PayoffStrategy.AVALANCHE))
        assertNull(DebtMath.plan(listOf(DebtInput(1, "X", 1_000, 0, 0)), 0, PayoffStrategy.AVALANCHE))
    }

    @Test fun slowInterestFreeDebtStillHasAPlan() {
        val p = assertNotNull(DebtMath.plan(listOf(DebtInput(1, "Family", 12_000, 0, 100)), 0, PayoffStrategy.SNOWBALL))
        assertEquals(120, p.months)
    }

    @Test fun lifestyleCreep() {
        val income = List(12) { 1_000L }
        val spend = List(6) { 500L } + List(6) { 600L }
        assertEquals(2_000L, CreepMath.lifestyleCreepBps(income, spend))
        assertNull(CreepMath.lifestyleCreepBps(income.take(3), spend.take(3)))
    }

    @Test fun forecastFindsTheLowPoint() {
        val today = d("2026-12-26")
        val f = ForecastMath.project(
            1_000, today, 30,
            listOf(ScheduledAmount(d("2026-12-28"), -900, "Rent"), ScheduledAmount(d("2027-01-01"), 2_000, "Salary")), 20,
        )
        assertEquals(d("2026-12-31"), f.lowest.date)
        assertEquals(0L, f.lowest.balance)
        assertEquals(1_500L, f.end)
        assertTrue(ForecastMath.project(1_000, today, 30, emptyList(), 0, purchase = 1_200).goesNegative)
    }

    @Test fun goalEta() {
        assertEquals(d("2027-03-26"), Goals.eta(300, 0, 100, d("2026-12-26")))
        assertNull(Goals.eta(300, 0, 0, d("2026-12-26")))
    }
}
