package app.mizan.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun d(s: String) = CalendarDate.parse(s)
private fun month(n: Int) = TimeRanges.monthOf(CalendarDate.of(2026, n, 1))

class BucketMathTest {
    // Food(1) → Groceries(11), Dining(12), Coffee(13); Transport(2) → Fuel(21)
    private val parents = mapOf(1L to null, 11L to 1L, 12L to 1L, 13L to 1L, 2L to null, 21L to 2L)
    private fun plan(id: Long, amount: Long, m: Int = 1, moved: Long = 0, rollover: Boolean = false) = Allocation(id, month(m).start, amount, moved, rollover)

    @Test fun expenseComesOutOfTheSubcategoryFirst() {
        assertEquals(11, BucketMath.source(11, parents, setOf(1, 11)))
        assertEquals(1, BucketMath.source(12, parents, setOf(1, 11)))
        assertNull(BucketMath.source(21, parents, setOf(1, 11)))
        assertNull(BucketMath.source(null, parents, setOf(1)))
    }

    @Test fun parentNeverPaysTwiceForItsChildren() {
        val b = BucketMath.balances(listOf(plan(1, 1_000), plan(11, 500)), listOf(month(1)), parents) { mapOf(11L to 200L, 12L to 300L, 1L to 50L, null to 999L) }
        assertEquals(300, b.getValue(11).remaining)
        assertEquals(650, b.getValue(1).remaining)
        assertEquals(550, b.values.sumOf { it.spent })
    }

    @Test fun plansRepeatUntilTheyAreReplaced() {
        val plans = listOf(plan(11, 500, 1, moved = 70), plan(11, 800, 3))
        assertEquals(570, BucketMath.balances(plans, listOf(month(1)), parents) { emptyMap() }.getValue(11).available)
        assertEquals(500, BucketMath.balances(plans, listOf(month(2)), parents) { emptyMap() }.getValue(11).available)
        assertEquals(800, BucketMath.balances(plans, listOf(month(4)), parents) { emptyMap() }.getValue(11).available)
        assertTrue(BucketMath.balances(plans + plan(11, 0, 5), listOf(month(5)), parents) { emptyMap() }.isEmpty())
    }

    @Test fun onlyUnusedMoneyRollsOver() {
        val spent = mapOf(1 to 400L, 2 to 900L, 3 to 0L)
        fun at(m: Int, rollover: Boolean) = BucketMath.balances(listOf(plan(11, 500, rollover = rollover)), (1..m).map(::month), parents) { p -> mapOf(11L to spent.getValue(p.start.month)) }.getValue(11)
        assertEquals(100, at(2, true).carriedIn)
        assertEquals(-300, at(2, true).remaining)
        assertEquals(0, at(3, true).carriedIn)
        assertEquals(0, at(2, false).carriedIn)
    }

    @Test fun movingKeepsTheTotal() {
        val b = BucketMath.balances(listOf(plan(12, 500), plan(21, 100)), listOf(month(1)), parents) { mapOf(12L to 100L, 21L to 130L) }
        val (from, to) = BucketMath.move(b.getValue(12), b.getValue(21), 30, month(1).start)
        val after = BucketMath.balances(listOf(from, to), listOf(month(1)), parents) { mapOf(12L to 100L, 21L to 130L) }
        assertEquals(370, after.getValue(12).remaining)
        assertEquals(0, after.getValue(21).remaining)
        assertEquals(b.values.sumOf { it.remaining }, after.values.sumOf { it.remaining })
        assertFailsWith<IllegalArgumentException> { BucketMath.move(b.getValue(12), b.getValue(21), 401, month(1).start) }
        assertFailsWith<IllegalArgumentException> { BucketMath.move(b.getValue(12), b.getValue(12), 1, month(1).start) }
    }

    @Test fun warnsAtThreeQuartersAndWhenEmpty() {
        fun level(spent: Long) = BucketBalance(1, 1_000, 0, 0, spent).level
        assertEquals(BucketLevel.OK, level(749))
        assertEquals(BucketLevel.NEAR, level(750))
        assertEquals(BucketLevel.NEAR, level(999))
        assertEquals(BucketLevel.EXHAUSTED, level(1_000))
        assertEquals(BucketLevel.EXHAUSTED, level(1_001))
        assertEquals(BucketLevel.OK, BucketBalance(1, 0, 0, 0, 0).level)
        assertEquals(BucketLevel.EXHAUSTED, BucketBalance(1, 0, 0, 0, 5).level)
    }

    @Test fun shortfallIsOnlyWhatThisExpenseCannotPay() {
        assertEquals(20, BucketMath.deduct(BucketBalance(1, 100, 0, 0, 60), 60).shortfall)
        assertEquals(0, BucketMath.deduct(BucketBalance(1, 100, 0, 0, 40), 60).shortfall)
        assertEquals(60, BucketMath.deduct(BucketBalance(1, 100, 0, 0, 150), 60).shortfall)
        val all = listOf(BucketBalance(1, 100, 0, 0, 150), BucketBalance(2, 90, 0, 0, 0), BucketBalance(3, 40, 0, 0, 0), BucketBalance(4, 10, 0, 0, 10))
        assertEquals(listOf(2L, 3L), BucketMath.donors(1, 50, all).map { it.categoryId })
    }

    @Test fun undividedMoneyIgnoresOverspentBuckets() {
        assertEquals(850, BucketMath.undivided(1_000, listOf(BucketBalance(1, 200, 0, 0, 50), BucketBalance(2, 100, 0, 0, 180))))
        assertEquals(-50, BucketMath.undivided(100, listOf(BucketBalance(1, 150, 0, 0, 0))))
        assertEquals(1_001, BucketMath.divide(1_001, mapOf(1L to 1L, 2L to 1L, 3L to 1L)).values.sum())
    }
}

class SavingsMathTest {
    private fun m(n: Int, income: Long, saved: Long) = SavingsMonth(d("2026-%02d-01".replace("%02d", "$n".padStart(2, '0'))), income, saved)

    @Test fun averagesOnlyRecordedMonths() {
        val l = listOf(m(1, 0, 0), m(2, 1_000, 300), m(3, 1_000, 0), m(4, 1_000, -60))
        assertEquals(80, SavingsMath.averageMonthly(l, 12))
        assertEquals(-30, SavingsMath.averageMonthly(l, 2))
        assertEquals(0, SavingsMath.averageMonthly(emptyList(), 3))
    }

    @Test fun simpleCashIsPlainMultiplication() {
        val p = SavingsMath.project(500_000, 250_000, 60)
        assertEquals(15_000_000, p.saved)
        assertEquals(15_500_000, p.total)
        assertEquals(0, p.growth)
        assertEquals(61, p.balances.size)
        assertEquals(3_000_000, SavingsMath.project(500_000, 250_000, 12).saved)
    }

    @Test fun compoundsMonthlyInWholeUnits() {
        // Checked by hand: 12 % a year is exactly 1 % a month. 100000 → 101000+1000 → 103020+1000 (1020) → 105060.2 …
        val p = SavingsMath.project(100_000, 1_000, 3, 1_200)
        assertEquals(listOf(100_000L, 102_000L, 104_020L, 106_060L), p.balances)
        assertEquals(3_000, p.paidIn)
        assertEquals(3_060, p.growth)
        assertEquals(p.total, p.start + p.paidIn + p.growth)
    }

    @Test fun debtLikeBalancesNeverEarn() {
        val p = SavingsMath.project(1_000, -500, 4, 1_200)
        assertEquals(-985, p.total)
        assertFailsWith<IllegalArgumentException> { SavingsMath.project(0, 1, 601) }
        assertFailsWith<ArithmeticException> { SavingsMath.project(0, Long.MAX_VALUE / 2, 12) }
    }

    @Test fun showsRateAndChange() {
        assertEquals(2_500, m(1, 1_000, 250).rateBps)
        assertNull(m(1, 0, 250).rateBps)
        assertEquals(SavingsChange(-50, -2_000), SavingsMath.change(m(2, 1_000, 200), m(1, 1_000, 250)))
        assertNull(SavingsMath.change(m(1, 1, 1), null))
    }
}

class FamilyRulesTest {
    private fun allowed(role: FamilyRole, own: Boolean = false) = FamilyAction.entries.filter { FamilyRules.can(role, it, own) }.toSet()

    @Test fun ownerMayDoEverything() = assertEquals(FamilyAction.entries.toSet(), allowed(FamilyRole.OWNER))

    @Test fun adultsShareButDoNotGovern() {
        val a = allowed(FamilyRole.ADULT)
        assertTrue(a.containsAll(listOf(FamilyAction.ADD_EXPENSE, FamilyAction.EDIT_ENTRY, FamilyAction.CONTRIBUTE, FamilyAction.VIEW_REPORTS, FamilyAction.MANAGE_LISTS)))
        for (x in listOf(FamilyAction.INVITE, FamilyAction.REMOVE_MEMBER, FamilyAction.CHANGE_ROLE, FamilyAction.EDIT_BUDGET, FamilyAction.DELETE_BUDGET, FamilyAction.EDIT_GOAL, FamilyAction.DELETE_GOAL, FamilyAction.DELETE_ENTRY, FamilyAction.SET_TARGETS)) assertFalse(x in a, x.name)
        assertTrue(FamilyRules.can(FamilyRole.ADULT, FamilyAction.DELETE_ENTRY, own = true))
        assertFalse(FamilyRules.can(FamilyRole.ADULT, FamilyAction.DELETE_BUDGET, own = true))
    }

    @Test fun childrenAreRestricted() {
        assertEquals(setOf(FamilyAction.ADD_EXPENSE, FamilyAction.TICK_LIST_ITEMS), allowed(FamilyRole.CHILD))
        assertEquals(setOf(FamilyAction.ADD_EXPENSE, FamilyAction.TICK_LIST_ITEMS, FamilyAction.EDIT_ENTRY), allowed(FamilyRole.CHILD, own = true))
    }

    @Test fun sharesAddUpToTheWhole() {
        val s = ContributionMath.shares(mapOf("a" to 100L, "b" to 100L, "c" to 100L))
        assertEquals(10_000, s.sumOf { it.shareBps })
        assertEquals(listOf(3_334L, 3_333L, 3_333L), s.map { it.shareBps })
        assertNull(s[0].target)
        assertEquals(listOf(0L, 0L), ContributionMath.shares(mapOf("a" to 0L, "b" to 0L)).map { it.shareBps })
    }

    @Test fun agreedSplitsShowWhoIsAhead() {
        val half = ContributionMath.shares(mapOf("a" to 700L, "b" to 301L), ContributionMath.equal(listOf("a", "b")))
        assertEquals(1_001, half.sumOf { it.target!! })
        assertEquals(listOf(199L, -199L), half.map { it.difference })
        assertEquals(mapOf("a" to 7_500L, "b" to 2_500L), ContributionMath.byIncome(mapOf("a" to 3_000_000L, "b" to 1_000_000L)))
        assertEquals(mapOf("a" to 5_000L, "b" to 5_000L), ContributionMath.byIncome(mapOf("a" to 0L, "b" to 0L)))
    }

    @Test fun alertsFollowTheChosenThreshold() {
        assertEquals(AlertLevel.NONE, FamilyAlerts.level(1_000, 799, 8_000))
        assertEquals(AlertLevel.WARNING, FamilyAlerts.level(1_000, 800, 8_000))
        assertEquals(AlertLevel.OVER, FamilyAlerts.level(1_000, 1_000, 8_000))
        assertEquals(AlertLevel.NONE, FamilyAlerts.level(0, 50, 8_000))
    }
}
