package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.RolloverMode
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.Weekday
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun d(s: String) = CalendarDate.parse(s)
private val today = d("2026-12-20")
private val december = TimeRanges.monthOf(today)
private val cycle = BudgetCycle.Monthly(1)

private val cash = Account(1, "Cash", AccountType.CASH, "IQD")
private val hidden = Account(2, "Side", AccountType.BANK, "IQD", includeInStats = false)
private val groceries = Category(1, null, "Groceries", CategoryKind.EXPENSE, Bucket.NEEDS)
private val dining = Category(2, null, "Dining", CategoryKind.EXPENSE, Bucket.WANTS)
private val pizza = Category(3, 2, "Pizza", CategoryKind.EXPENSE, Bucket.WANTS)
private val salary = Category(4, null, "Salary", CategoryKind.INCOME, Bucket.SAVINGS)
private val muted = Category(5, null, "Ignored", CategoryKind.EXPENSE, includeInStats = false)
private val categories = listOf(groceries, dining, pizza, salary, muted)

private var nextId = 1L
private fun tx(
    date: String, amount: Long, category: Long?, payee: String = "", type: TxType = if (amount > 0) TxType.INCOME else TxType.EXPENSE,
    account: Long = 1, status: TxStatus = TxStatus.CLEARED, splits: List<TxSplit> = emptyList(), base: Long = amount, exclude: Boolean = false,
) = Transaction(
    id = nextId++, type = type, accountId = account, amount = amount, currency = "IQD", date = d(date), utcMillis = d(date).epochDay * 86_400_000L + 36_000_000L,
    categoryId = category, payee = payee, status = status, splits = splits, baseAmount = base, excludeFromStats = exclude,
)

private fun analytics(vararg t: Transaction) = Analytics(listOf(cash, hidden), categories, t.toList())

class AnalyticsTest {
    @Test fun aCategoryOpensIntoItsParts() {
        val tree = listOf(Category(1, null, "Vehicle", CategoryKind.EXPENSE), Category(2, 1, "Fuel", CategoryKind.EXPENSE), Category(3, 1, "Parking", CategoryKind.EXPENSE), Category(4, null, "Rent", CategoryKind.EXPENSE))
        val parts = Analytics(listOf(cash), tree, listOf(tx("2026-12-05", -3_000, 3), tx("2026-12-04", -9_000, 1), tx("2026-12-03", -20_000, 2), tx("2026-12-02", -50_000, 4), tx("2026-11-20", -15_000, 2))).bySubcategory(december, Period(d("2026-11-01"), d("2026-11-30")))
        assertEquals(setOf(1L), parts.keys)
        assertEquals(listOf(Triple(2L, 20_000L, 15_000L), Triple(3L, 3_000L, 0L), Triple(1L, 9_000L, 0L)), parts.getValue(1).map { Triple(it.categoryId, it.total, it.previous) })
    }

    @Test fun onlyPersonalSpendingCounts() {
        val a = analytics(
            tx("2026-12-01", 1_000_000, 4),
            tx("2026-12-02", -50_000, 1),
            tx("2026-12-03", -20_000, null, type = TxType.TRANSFER),
            tx("2026-12-03", -7_000, null, type = TxType.ADJUSTMENT),
            tx("2026-12-04", -9_000, 1, account = 2),
            tx("2026-12-05", -8_000, 5),
            tx("2026-12-06", -6_000, 1, exclude = true),
            tx("2026-12-07", -5_000, 1, status = TxStatus.PENDING),
        )
        assertEquals(50_000L, a.spend(december))
        assertEquals(1_000_000L, a.income(december))
        assertEquals(950_000L, a.unspent(december)); assertEquals(0L, a.saved(december)); assertEquals(0L, a.savingsRateBps(december))
    }

    @Test fun sharedDinnerOnlyCountsMyShare() {
        val t = tx("2026-12-02", -18_000, 2, splits = listOf(TxSplit(categoryId = 2, amount = 6_000), TxSplit(categoryId = null, amount = 12_000, excluded = true)))
        assertEquals(6_000L, analytics(t).spend(december))
    }

    @Test fun splitConversionNeverLosesMoney() {
        val t = tx("2026-12-02", -1_000, 1, base = -1_333, splits = listOf(TxSplit(categoryId = 1, amount = 333), TxSplit(categoryId = 2, amount = 333), TxSplit(categoryId = 3, amount = 334)))
        assertEquals(1_333L, analytics(t).spend(december))
    }

    @Test fun subcategoriesRollUp() {
        val a = analytics(tx("2026-12-02", -100, 3), tx("2026-12-02", -50, 2), tx("2026-11-02", -70, 2))
        val row = a.byCategory(december, TimeRanges.monthOf(d("2026-11-05"))).single()
        assertEquals(150L, row.total)
        assertEquals(70L, row.previous)
        assertEquals(100L, a.spendIn(december, listOf(3)))
        assertEquals(150L, a.spendIn(december, listOf(2)))
    }

    @Test fun sankeyBalancesBothSides() {
        for (income in listOf(0L, 100L, 1_000L)) {
            val list = arrayListOf(tx("2026-12-02", -100, 1), tx("2026-12-02", -250, 2))
            if (income > 0) list += tx("2026-12-01", income, 4)
            val s = analytics(*list.toTypedArray()).sankey(december)
            assertEquals(s.total, s.sources.sumOf { it.amount })
            assertEquals(s.total, s.targets.sumOf { it.amount })
        }
    }

    @Test fun taxesAndBillsHaveTheirOwnPlaceInTheFlow() {
        val categories = listOf(Category(1, null, "Food", CategoryKind.EXPENSE), Category(2, null, "Taxes", CategoryKind.EXPENSE), Category(3, 2, "Road", CategoryKind.EXPENSE), Category(4, null, "Salary", CategoryKind.INCOME), Category(5, null, "Taxi", CategoryKind.EXPENSE))
        fun at(amount: Long, category: Long, bill: Long? = null) = tx("2026-12-02", amount, category).copy(recurringId = bill)
        val s = Analytics(listOf(Account(1, "Cash", AccountType.CASH, "IQD")), categories, listOf(at(1_000, 4), at(-100, 1), at(-50, 1, bill = 9), at(-30, 2, bill = 8), at(-20, 3), at(-10, 5))).sankey(december)
        assertEquals(listOf("Taxes" to 50L, "Bills" to 50L, "Food" to 100L, "Taxi" to 10L, "Left over" to 790L), s.targets.map { it.to to it.amount })
        assertEquals(s.total, s.targets.sumOf { it.amount })
    }

    @Test fun merchantsAndDays() {
        val a = analytics(tx("2026-12-01", -100, 1, "Shop"), tx("2026-12-05", -300, 1, "shop "), tx("2026-12-05", -50, 2, "Cafe"))
        val m = a.merchants(december)
        assertEquals(MerchantTotal("shop", 400, 2), m[0])
        assertEquals(200L, m[0].average)
        assertEquals(350L, a.perDay(december)[d("2026-12-05")])
        assertEquals(350L, a.byWeekday(december)[Weekday.SATURDAY])
        assertEquals(450L, a.byTimeOfDay(december, 3 * 3_600_000L)[4])
    }

    @Test fun emptyLedgerIsSafe() {
        val a = analytics()
        assertEquals(0L, a.spend(december))
        assertNull(a.savingsRateBps(december))
        assertEquals(0L, a.averageEssential(today))
        assertEquals(0L, a.sankey(december).total)
        assertTrue(a.months(today, 12).size == 12)
    }
}

class PlannerTest {
    @Test fun budgetCarriesUnusedMoneyForward() {
        val a = analytics(tx("2026-10-10", -60, 1), tx("2026-11-10", -90, 1), tx("2026-12-10", -50, 1))
        val b = Budget(1, "Food", listOf(1), 100, RolloverMode.UNUSED_ONLY, d("2026-10-01"))
        val v = BudgetPlanner.view(b, a, cycle, december, today).status
        assertEquals(50L, v.carriedIn)
        assertEquals(100L, v.remaining)
        assertEquals(0L, BudgetPlanner.view(b.copy(rollover = RolloverMode.NONE), a, cycle, december, today).status.carriedIn)
    }

    @Test fun aPercentageLimitFollowsTheIncome() {
        // Category 4 is the income. October brought 1,000, November 2,000, and December has 500 so far of an expected 1,500.
        val a = analytics(tx("2026-10-01", 1_000, 4), tx("2026-11-01", 2_000, 4), tx("2026-12-01", 500, 4), tx("2026-10-10", -60, 1), tx("2026-11-10", -90, 1), tx("2026-12-10", -50, 1))
        val b = Budget(1, "Food", listOf(1), 999, RolloverMode.NONE, d("2026-10-01"), shareBps = 1_000)
        BudgetPlanner.view(b, a, cycle, december, today, income = 1_500).let { v -> assertEquals(150L, v.budget.limit); assertEquals(100L, v.status.remaining); assertEquals(1_000L, v.budget.shareBps) }
        // An earlier month is measured by what it really brought.
        val november = cycle.periodContaining(d("2026-11-15"))
        assertEquals(200L, BudgetPlanner.view(b, a, cycle, november, november.end, income = a.income(november)).budget.limit)
        // What was left is carried over from the limits those months had: 100 - 60 and 200 - 90.
        assertEquals(150L, BudgetPlanner.view(b.copy(rollover = RolloverMode.UNUSED_ONLY), a, cycle, december, today, income = 1_500).status.carriedIn)
        // Nothing to take a share of: the last known amount stays.
        assertEquals(999L, BudgetPlanner.view(b, a, cycle, december, today).budget.limit)
        assertEquals(1_500L, BudgetPlanner.incomeFor(1_500, a, today))
        assertEquals(a.averageIncome(today), BudgetPlanner.incomeFor(0, a, today))
    }

    @Test fun whatIsOutOfTheOrdinary() {
        val usual = (1..9).map { tx("2026-11-0$it", -100L - it, 1, "Shop") }
        val a = analytics(*(usual + tx("2026-12-02", -900, 1, "Feast") + tx("2026-12-03", -250, 1, "Shop") + tx("2026-12-04", -5_000, 2, "Once")).toTypedArray())
        val l = a.outliers(december)
        assertEquals(listOf("Feast"), l.map { it.payee })
        assertEquals(900L, l[0].amount); assertTrue(l[0].usual in 100..110)
        assertEquals(emptyList(), analytics().outliers(december))
    }

    @Test fun safeToSpendReservesBillsGoalsAndFunds() {
        val a = analytics(tx("2026-12-01", 1_000_000, 4), tx("2026-12-10", -200_000, 1), tx("2026-12-20", -10_000, 2), tx("2026-12-19", -30_000, 2, status = TxStatus.PENDING))
        val rent = RecurringItem(1, "Rent", TxType.EXPENSE, 250_000, 1, recurrence = Recurrence(Frequency.MONTHLY, 1, d("2026-01-25")), nextDate = d("2026-12-25"))
        val goals = listOf(
            Goal(1, "Trip", GoalKind.SAVINGS, 500_000, 0, 100_000),
            Goal(2, "Car service", GoalKind.SINKING_FUND, 120_000, 0, 0, d("2027-12-01")),
            Goal(3, "Done", GoalKind.SAVINGS, 100, 100, 50),
        )
        val s = SafeToSpendPlanner.compute(a, listOf(cash), listOf(rent), goals, december, today)
        assertEquals(1_000_000L, s.input.income)
        assertEquals(280_000L, s.input.upcomingBills)
        assertEquals(100_000L, s.input.goalContributions)
        assertEquals(10_000L, s.input.sinkingFunds)
        assertEquals(210_000L, s.input.spent)
        assertEquals(400_000L, s.total)
        assertEquals(13, s.daysRemaining)
        assertEquals(400_000L / 13, s.dailyAllowance)
    }
}

class PuttingMoneyAsideTest {
    private val box = Account(7, "Savings", AccountType.SAVINGS, "IQD")
    private val trip = Goal(1, "Trip", GoalKind.SAVINGS, 500_000, 0, 100_000)
    private val year = analytics(tx("2026-12-01", 1_000_000, 4), tx("2026-12-10", -200_000, 1))
    private fun safe(goals: List<Goal> = emptyList(), plan: Long = 0, moved: Long = 0, atHand: Long = 800_000 - moved, aside: Map<Long, Long> = emptyMap(), funded: Long = 0) =
        SafeToSpendPlanner.compute(year, listOf(cash, box), emptyList(), goals, december, today, savingsPlan = plan, moved = moved, atHand = atHand, aside = aside, funded = funded).let { it.input.savingsToGo to it.total }

    @Test fun savingLowersWhatIsSafeToSpendOnlyOnce() {
        assertEquals(0L to 800_000L, safe())
        assertEquals(0L to 650_000L, safe(moved = 150_000))
        // The plan is reserved from the start, so fulfilling it changes nothing and going beyond it does.
        assertEquals(100_000L to 700_000L, safe(listOf(trip)))
        assertEquals(40_000L to 700_000L, safe(listOf(trip), moved = 60_000))
        assertEquals(0L to 550_000L, safe(listOf(trip), moved = 250_000))
        assertEquals(200_000L to 500_000L, safe(listOf(trip), plan = 300_000, moved = 100_000))
        // Money given to a goal without moving it is still in the account, so it is taken off there.
        assertEquals(40_000L to 700_000L, safe(listOf(trip.copy(saved = 60_000)), moved = 60_000, atHand = 800_000, aside = mapOf(1L to 60_000L)))
        val fund = Goal(5, "Car service", GoalKind.SINKING_FUND, 500_000, 30_000, 100_000)
        assertEquals(700_000L, safe(listOf(fund)).second); assertEquals(700_000L, safe(listOf(fund), aside = mapOf(5L to 30_000L), funded = 30_000).second)
    }

    /** The balance decides, whichever way the money came in: the same figure for a starting balance, an entry and money from last month. */
    @Test fun moneyIsMoneyHoweverItCameIn() {
        val typed = cash.copy(openingBalance = 500_000, openedOn = d("2026-12-05"))
        fun figures(a: Analytics, atHand: Long) = SafeToSpendPlanner.compute(a, listOf(cash), emptyList(), emptyList(), december, today, atHand = atHand).let { listOf(it.total, it.dailyAllowance, it.input.income, a.income(december), a.lines.sumOf { l -> l.income }, a.incomePerDay(december)[d("2026-12-05")] ?: 0L, a.sankey(december).total) }
        val opened = Analytics(listOf(typed), categories, emptyList()); val written = analytics(tx("2026-12-05", 500_000, 4))
        assertEquals(figures(written, 500_000), figures(opened, 500_000)); assertEquals(500_000L, figures(opened, 500_000)[0]); assertEquals(500_000L, opened.income(december))
        assertEquals("Starting balance", opened.byCategory(december, income = true).single().name)
        // Next month it is no longer income, and the money is still there to spend.
        val january = cycle.next(december)
        assertEquals(0L, opened.income(january)); assertEquals(500_000L, SafeToSpendPlanner.compute(opened, listOf(typed), emptyList(), emptyList(), january, january.start, atHand = 500_000).total)
        // It is not a salary, so no average is built on it, and no day looks like the first of a ledger.
        assertEquals(0L, opened.averageIncome(today)); assertNull(opened.earliest)
        // Savings, what is owed, and accounts left out of the statistics add no income.
        for (x in listOf(typed.copy(savings = true), typed.copy(openingBalance = -5), typed.copy(includeInStats = false), typed.copy(type = AccountType.LOAN), typed.copy(openedOn = null))) assertEquals(0L, Analytics(listOf(x), categories, emptyList()).income(december), "$x")
        // Another currency is converted, and entries around it stay in order.
        assertEquals(1_000_000L, Analytics(listOf(typed), categories, listOf(tx("2026-12-10", -1, 1), tx("2026-12-01", -2, 1))) { _, v -> v * 2 }.income(december))
    }

    @Test fun billsAreCountedUntilTheSalaryAndNotFurther() {
        fun rent(day: String) = RecurringItem(1, "Rent", TxType.EXPENSE, 100, 1, categoryId = 1, recurrence = Recurrence(Frequency.MONTHLY, 1, d(day)), nextDate = d(day))
        fun bills(day: String, salary: String) = SafeToSpendPlanner.compute(year, listOf(cash), listOf(rent(day)), emptyList(), december, today, atHand = 1_000, nextSalary = d(salary)).input.upcomingBills
        assertEquals(100L, bills("2026-12-24", "2026-12-25")); assertEquals(0L, bills("2026-12-25", "2026-12-25")); assertEquals(100L, bills("2026-12-25", "2026-12-26"))
        // On the payday itself what is due that day is paid from this money.
        assertEquals(100L, bills(today.toString(), today.toString()))
        // An income that is scheduled is shown, and never spent before it is there.
        val salary = RecurringItem(2, "Salary", TxType.INCOME, 9_000, 1, categoryId = 4, recurrence = Recurrence(Frequency.MONTHLY, 1, d("2026-12-25")), nextDate = d("2026-12-25"))
        val x = SafeToSpendPlanner.compute(Analytics(listOf(cash), categories, emptyList()), listOf(cash), listOf(salary), emptyList(), december, today, atHand = 1_000)
        assertEquals(9_000L, x.input.income); assertEquals(1_000L, x.total)
    }

    @Test fun onlyTransfersAndLooseGoalsAreMoved() {
        val tx = listOf(
            tx("2026-12-03", -90, null, type = TxType.TRANSFER), tx("2026-12-03", 90, null, type = TxType.TRANSFER, account = 7), tx("2026-12-04", 5, 4, account = 7), tx("2026-12-05", -20, 1, account = 7),
            tx("2026-12-05", 40, null, type = TxType.TRANSFER, account = 7, status = TxStatus.PENDING),
        )
        val goals = listOf(trip, trip.copy(id = 2, accountId = 7))
        val c = listOf(GoalContribution(1, 30, d("2026-12-03")), GoalContribution(2, 90, d("2026-12-03")), GoalContribution(1, -10, d("2026-11-09")))
        assertEquals(mapOf(d("2026-12-03") to 120L, d("2026-11-09") to -10L), SavingsAnalytics.movedPerDay(listOf(cash, box), tx, goals, c))
    }

    @Test fun theSavingsLimitIsFulfilledByMovingMoney() {
        val savings = Category(9, null, "Savings", CategoryKind.EXPENSE, Bucket.SAVINGS, icon = "savings")
        assertEquals(savings, SavingsAnalytics.category(categories + savings)); assertNull(SavingsAnalytics.category(categories))
        assertEquals(9L, SavingsAnalytics.category(listOf(savings.copy(name = "Put away")))?.id)
        val b = Budget(1, "Savings", listOf(9), 100, startDate = d("2026-12-01"))
        val v = BudgetPlanner.view(b, year, cycle, december, today, saved = { 130 }).status
        assertEquals(130L, v.spent); assertEquals(-30L, v.remaining); assertEquals(app.mizan.core.math.BudgetLevel.OK, v.level)
        assertEquals(0L, BudgetPlanner.view(b, year, cycle, december, today, saved = { -5 }).status.spent)
    }
}

class RulesTest {
    private fun draft(payee: String, amount: Long = 1_000, category: Long? = null) =
        EntryDraft(type = TxType.EXPENSE, accountId = 1, amount = amount, date = today, utcMillis = 0, payee = payee, categoryId = category)

    @Test fun briefExampleRule() {
        val r = Rule(1, "Mart", payeeContains = "mart", minAmount = 500, setCategoryId = 1, setTagId = 9, splitCategoryId = 2, splitBps = 5_000)
        val out = RulesEngine.apply(listOf(r), draft("City MART", 1_001))
        assertEquals(1L, out.categoryId)
        assertEquals(listOf(9L), out.tagIds)
        assertEquals(1_001L, out.splits.sumOf { it.amount })
        assertEquals(draft("City Mart", 400), RulesEngine.apply(listOf(r), draft("City Mart", 400)))
    }

    @Test fun priorityAndEmptyRules() {
        val low = Rule(1, "a", payeeContains = "shop", setCategoryId = 1)
        val high = Rule(2, "b", priority = 5, payeeContains = "shop", setCategoryId = 2)
        assertEquals(2L, RulesEngine.apply(listOf(low, high), draft("Shop")).categoryId)
        assertNull(RulesEngine.apply(listOf(Rule(3, "empty", setCategoryId = 1)), draft("Shop")).categoryId)
        assertNull(RulesEngine.apply(listOf(low.copy(enabled = false)), draft("Shop")).categoryId)
    }

    @Test fun correctionsBecomeRulesOnce() {
        val parsed = draft("CRF SUL 0042", category = 2)
        val fixed = parsed.copy(categoryId = 1, payee = "Carrefour")
        val rule = assertNotNull(RulesEngine.learn(emptyList(), parsed, fixed))
        val applied = RulesEngine.apply(listOf(rule), parsed)
        assertEquals(1L, applied.categoryId)
        assertEquals("Carrefour", applied.payee)
        assertNull(RulesEngine.learn(listOf(rule), parsed, fixed))
        assertNull(RulesEngine.learn(emptyList(), parsed, parsed))
        val again = assertNotNull(RulesEngine.learn(listOf(rule.copy(id = 7)), parsed, fixed.copy(categoryId = 3)))
        assertEquals(7L, again.id)
    }
}

class AnomalyTest {
    @Test fun findsDuplicatesPriceRisesAndStalePending() {
        val t = listOf(
            tx("2026-12-18", -5_000, 2, "Cafe"), tx("2026-12-18", -5_000, 2, "Cafe"),
            tx("2026-09-05", -10_000, 2, "Netflix"), tx("2026-10-05", -10_000, 2, "Netflix"), tx("2026-11-05", -10_000, 2, "Netflix"), tx("2026-12-05", -13_000, 2, "Netflix"),
            tx("2026-11-20", 9_000, 4, "Refund", status = TxStatus.PENDING),
        )
        val kinds = AnomalyDetector.scan(Analytics(listOf(cash), categories, t), t, december, cycle, today).map { it.kind }
        assertTrue(Finding.Kind.DUPLICATE in kinds)
        assertTrue(Finding.Kind.PRICE_HIKE in kinds)
        assertTrue(Finding.Kind.STALE_PENDING in kinds)
        assertTrue(Finding.Kind.NEW_SUBSCRIPTION in kinds)
    }

    @Test fun smallStepsThatAddUpAreFound() {
        fun rises(step: Long) = (0..7).map { tx(d("2026-05-05").plusMonths(it).toString(), -(10_000 + step * it), 2, "Phone") }
        fun drift(t: List<Transaction>) = AnomalyDetector.scan(Analytics(listOf(cash), categories, t), t, december, cycle, today).filter { it.kind == Finding.Kind.PRICE_HIKE }
        // 1% a month: the latest charge is close to the usual one, but 7% above the first.
        assertEquals("%1 has crept up from %2 to %3 since %4.", drift(rises(100)).single().message.key)
        assertTrue(drift(rises(0)).isEmpty())
        assertTrue(drift(rises(50)).isEmpty())
    }

    @Test fun weeklyAndYearlyChargesAreFoundToo() {
        fun paid(payee: String, vararg dates: String) = dates.map { tx(it, -9_000, 1, payee) }
        val weekly = paid("Cleaner", "2026-11-24", "2026-12-01", "2026-12-08", "2026-12-15")
        val yearly = paid("Car insurance", "2025-03-02", "2026-03-01")
        val found = AnomalyDetector.detectSubscriptions(weekly + yearly + paid("Gift shop", "2026-02-01", "2026-06-01"), today).associateBy { it.payee }
        assertEquals(setOf("Cleaner", "Car insurance"), found.keys)
        assertEquals(app.mizan.core.math.Frequency.WEEKLY, found.getValue("Cleaner").frequency); assertEquals(d("2026-12-22"), found.getValue("Cleaner").nextExpected)
        assertEquals(d("2027-03-01"), found.getValue("Car insurance").nextExpected)
    }

    @Test fun irregularShoppingIsNotASubscription() {
        val t = listOf(tx("2026-12-01", -100, 1, "Shop"), tx("2026-12-09", -100, 1, "Shop"), tx("2026-12-18", -100, 1, "Shop"))
        assertTrue(AnomalyDetector.detectSubscriptions(t, today).isEmpty())
    }
}

class CopilotTest {
    private val kb = KnowledgeBase.parse(
        "# Help\n\n## csv | Import a CSV file\ntags: csv, import, statement, استيراد\nOpen Settings, then Import.\n\n## sinking | Sinking funds\ntags: annual, irregular\nSave monthly for a yearly bill.\n",
    )
    private val copilot = Copilot(kb)

    private fun context(vararg t: Transaction, debts: List<Debt> = emptyList(), goals: List<Goal> = emptyList(), budgets: List<Budget> = emptyList()): FinanceContext {
        val a = Analytics(listOf(cash), categories, t.toList())
        val balance = t.sumOf { it.amount }
        return FinanceContext(
            today, december, cycle, "IQD", a, t.toList(), listOf(AccountBalance(cash, balance, balance, balance)),
            budgets.map { BudgetPlanner.view(it, a, cycle, december, today) }, goals, debts, emptyList(),
            SafeToSpendPlanner.compute(a, listOf(cash), emptyList(), goals, december, today), categories,
        )
    }

    private val sample = arrayOf(
        tx("2026-11-01", 1_000_000, 4), tx("2026-11-10", -300_000, 1), tx("2026-11-12", -400_000, 2, "Grill"),
        tx("2026-12-01", 1_000_000, 4), tx("2026-12-10", -200_000, 1, "Shop"), tx("2026-12-12", -100_000, 2, "Grill"),
    )

    @Test fun alertsNameNoAmountAndKeepTheirKey() {
        val c = context(*sample, budgets = listOf(Budget(1, "Food", listOf(1), 210_000, startDate = december.start), Budget(2, "Fun", listOf(2), 50_000, startDate = december.start), Budget(3, "Rest", listOf(5), 9_000, startDate = december.start)))
        val hike = Finding(Finding.Kind.PRICE_HIKE, Msg("x", Arg.Text("Netflix"), Arg.Money(5)), listOf(7), 2)
        val found = Nudges.find(c, listOf(app.mizan.core.math.BucketBalance(1, 100, 0, 0, 80)), listOf(hike, Finding(Finding.Kind.SPIKE, Msg("y", Arg.Text("z")), listOf(8))))
        assertEquals(listOf("budget:2:over:2026-12-01", "budget:1:near:2026-12-01", "bucket:1:near:2026-12-01", "PRICE_HIKE:7").toSet(), found.map { it.key }.toSet())
        assertTrue(found.none { n -> (n.title.args + n.body.args).any { it is Arg.Money } })
        assertEquals("tx/7", found.last().destination)
        assertEquals(found.map { it.key }, Nudges.find(c, listOf(app.mizan.core.math.BucketBalance(1, 100, 0, 0, 90)), listOf(hike)).map { it.key })
    }

    @Test fun chartsAreMadeOnRequest() {
        val c = context(*sample)
        fun ask(q: String, before: String? = null) = copilot.answer(copilot.resolve(q, before, c), c)
        fun kind(q: String) = ask(q).chart?.kind
        val food = categories.first { it.id == 1L }.name
        val out = categories.first { it.id == 2L }.name

        val shops = ask("pie chart of my spending by shop this month")
        assertEquals(AnswerChart.Kind.RING, shops.chart!!.kind)
        assertEquals(listOf("Shop" to 200_000L, "Grill" to 100_000L), shops.chart!!.points.map { it.label to it.value })
        assertTrue(shops.made)

        val week = ask("graph my spending by weekday").chart!!
        assertEquals(AnswerChart.Kind.BARS, week.kind)
        assertEquals(7, week.points.size)
        assertEquals(1_000_000L, week.points.sumOf { it.value })

        // Two categories against each other, month by month.
        val two = ask("chart $food vs $out per month").chart!!
        assertEquals(listOf(food, out), two.names)
        assertEquals(listOf(listOf(300_000L, 400_000L), listOf(200_000L, 100_000L)), two.points.map { it.parts })

        val counted = ask("bar chart of the number of purchases by weekday").chart!!
        assertEquals(AnswerChart.Unit.COUNT, counted.unit)
        assertEquals(4L, counted.points.sumOf { it.value })
        assertEquals(AnswerChart.Kind.LINE, kind("line chart of daily spending last month"))
        assertEquals(AnswerChart.Kind.RING, kind("draw a pie of my categories"))
        // Running totals end at the total.
        assertEquals(300_000L, ask("draw cumulative spending by day this month").chart!!.points.last().value)
        assertEquals(700_000L, ask("graph what was left over per month").chart!!.points.last().value)

        // The usual picture still answers the usual question, and money questions stay money questions.
        assertEquals(false, ask("graph my spending").made)
        assertEquals(false, ask("how much can I spend per day").made)
        assertEquals(false, ask("show my cash flow").made)

        // "Per week this year" is about the year, in both languages.
        assertTrue(ask("line chart of spending per week this year").chart!!.points.size > 5)
        assertEquals(7, ask("رسم بياني لمصروفي حسب أيام الأسبوع").chart!!.points.size)
        assertEquals(1_000_000L, ask("رسم بياني لمصروفي حسب أيام الأسبوع").chart!!.points.sumOf { it.value })
        assertEquals(AnswerChart.Kind.RING, ask("رسم دائري لمصروفي حسب المتجر").chart!!.kind)
        assertEquals(AnswerChart.Kind.RING, ask("بشكل دائري", "رسم بياني لمصروفي حسب المتجر").chart!!.kind)
        // The same figures drawn in another way.
        assertEquals(AnswerChart.Kind.RING, ask("as a pie", "chart of my spending by shop").chart!!.kind)
        assertEquals(7, ask("by weekday", "pie chart of my spending by shop").chart!!.points.size)
        // Parts and rest add up to the whole.
        ask("stacked chart of each category by month").chart!!.let { x -> assertEquals(x.points.map { it.value }, x.points.map { it.parts.sum() }) }
    }

    @Test fun whatAMonthCosts() {
        val c = context(*sample, debts = listOf(Debt(1, "Car", 1_000_000, 0, 50_000)))
        val m = MonthCost.of(c)
        assertEquals(c.analytics.averageSpend(c.today), m.bills + m.everyday)
        assertEquals(50_000L, m.debts)
        assertEquals(m.income - m.total, m.left)
        assertTrue(m.coveredBps in 0..10_000)
        assertEquals(0L, MonthCost(0, 0, 0, 0, 0, 500).coveredBps)
        assertEquals(5_000L to 50L, MonthCost(60, 40, 0, 0, 200, 50).let { it.coveredBps to it.missing })
    }

    @Test fun whoPaidAndWhoUsed() {
        val day = today
        val costs = listOf(
            SplitCost(1, 1, "Hotel", 90, 0, listOf(1, 1, 1), date = day), SplitCost(2, 1, "Food", 60, 1, listOf(1, 1, 0), date = day),
            SplitCost(3, 1, "", 30, 2, listOf(1, 0, 0), date = day, settlement = true),
            // Half, a quarter and a quarter.
            SplitCost(4, 1, "Fuel", 100, 0, listOf(5_000, 2_500, 2_500), date = day),
        )
        val s = SplitMath.shares(3, costs)
        assertEquals(listOf(190L, 60L, 0L), s.map { it.paid })
        assertEquals(listOf(110L, 85L, 55L), s.map { it.used })
        assertEquals(s.sumOf { it.paid }, s.sumOf { it.used })
        assertEquals(listOf(2, 1, 0), s.map { it.times })
    }

    @Test fun smallTalkHasALineForEveryRequest() {
        val talk = SmallTalk("# x\n\n## joke\n- one\n- two\n- three\n\n## crisis\n- help\n")
        assertEquals(SmallTalk.Topic.JOKE, talk.topic("Tell me a joke!"))
        assertEquals(SmallTalk.Topic.CRISIS, talk.topic("I want to die lol, joke"))
        assertEquals(SmallTalk.Topic.SEXUAL, talk.topic("send nudes"))
        assertEquals(SmallTalk.Topic.JOKE, talk.topic("قل لي نكتة"))
        assertEquals(null, talk.topic("how much did I spend on groceries"))
        assertEquals(null, talk.topic("what is my balance in Essex"))
        assertEquals(setOf("one", "two", "three"), (0..2).map { talk.line(SmallTalk.Topic.JOKE, it) }.toSet())
    }

    @Test fun moneyMovedToAGoalDoesNotComeBackWithTheRollover() {
        val b = Budget(1, "Food", listOf(1), 500_000, RolloverMode.UNUSED_ONLY, startDate = CalendarDate.parse("2026-11-01"))
        val a = Analytics(listOf(cash), categories, sample.toList())
        fun carried(moves: Map<CalendarDate, Long>) = BudgetPlanner.view(b, a, cycle, december, december.start, moves).status
        // 500 000 less 300 000 spent in November.
        assertEquals(200_000L, carried(emptyMap()).carriedIn)
        assertEquals(50_000L, carried(mapOf(CalendarDate.parse("2026-11-01") to -150_000L)).carriedIn)
        // A move in the running period lowers this period only.
        assertEquals(200_000L to 600_000L, carried(mapOf(december.start to -100_000L)).let { it.carriedIn to it.available })
    }

    @Test fun budgetsThatOverlapAreCountedOnce() {
        val tree = listOf(Category(1, null, "Vehicle", CategoryKind.EXPENSE), Category(2, 1, "Fuel", CategoryKind.EXPENSE), Category(3, null, "Food", CategoryKind.EXPENSE))
        fun view(id: Long, limit: Long, vararg ids: Long) = BudgetPlanner.view(Budget(id, "b$id", ids.toList(), limit, startDate = december.start), Analytics(emptyList(), tree, emptyList()), BudgetCycle.Monthly(1), december, december.start)
        val vehicle = view(1, 500, 1); val fuel = view(2, 200, 2); val food = view(3, 300, 3); val all = view(4, 2_000)
        assertEquals(setOf(1L, 3L), BudgetPlanner.apart(listOf(fuel, vehicle, food), tree).map { it.budget.id }.toSet())
        assertEquals(listOf(4L), BudgetPlanner.apart(listOf(fuel, vehicle, food, all), tree).map { it.budget.id })
        // Two parts of one category do not overlap, and neither does a part on its own.
        assertEquals(setOf(2L, 3L), BudgetPlanner.apart(listOf(fuel, food), tree).map { it.budget.id }.toSet())
        assertEquals(emptyList(), BudgetPlanner.apart(emptyList(), tree))
    }

    @Test fun aBillIsAnnouncedTheDayBefore() {
        fun bill(id: Long, day: String, type: TxType = TxType.EXPENSE, on: Boolean = true) = RecurringItem(id, "Rent $id", type, 5_000, 1, recurrence = Recurrence(Frequency.MONTHLY, 1, CalendarDate.parse(day)), nextDate = CalendarDate.parse(day), active = on)
        val base = context(*sample)
        val day = base.today
        val c = base.copy(recurring = listOf(bill(1, day.plusDays(1).toString()), bill(2, day.toString()), bill(3, day.plusDays(2).toString()), bill(4, day.plusDays(1).toString(), TxType.INCOME), bill(5, day.plusDays(1).toString(), on = false)))
        val due = Nudges.find(c, emptyList(), emptyList()).filter { it.key.startsWith("due:") }
        assertEquals(listOf("%1 is due tomorrow.", "%1 is due today."), due.map { it.body.key })
        assertEquals(listOf("due:1:${day.plusDays(1)}", "due:2:$day"), due.map { it.key })
        assertTrue(due.all { it.destination == "recurring" } && due.none { n -> n.body.args.any { it is Arg.Money } })
    }

    @Test fun intentsInThreeLanguages() {
        assertEquals(Copilot.Intent.SAFE, copilot.classify("How much can I spend today?"))
        for (said in listOf("50 coffee and 120 gas", "9,000 coffee, 25,000 fuel and 3k parking", "50 قهوة و120 بنزين")) assertEquals(Copilot.Intent.ENTRY, copilot.classify(said), said)
        assertEquals(Copilot.Intent.AFFORD, copilot.classify("Can I buy a phone for 300,000?"))
        assertEquals(Copilot.Intent.NET_WORTH, copilot.classify("ما هو صافي الثروة لدي".replace("ما هو ", "")))
        assertEquals(Copilot.Intent.SAFE, copilot.classify("ئەمڕۆ چەند خەرج بکەم؟"))
        assertEquals(Copilot.Intent.SPENDING, copilot.classify("groceries last month", categories))
        assertEquals(Copilot.Intent.HELP, copilot.classify("how do I import a csv"))
    }

    @Test fun answersUseLedgerFigures() {
        val a = copilot.answer("how much did I spend on dining", context(*sample))
        assertEquals(Msg("You spent %1 on %2.", Arg.Money(100_000), Arg.Term("Dining")), a.messages[0])
        val last = copilot.answer("spent on groceries last month", context(*sample))
        assertEquals(Arg.Money(300_000), last.messages[0].args[0])
    }

    @Test fun affordability() {
        val yes = copilot.answer("can i buy this", context(*sample), amount = 100_000)
        assertEquals(listOf(Arg.Money(1_000_000), Arg.Money(900_000)), yes.messages[0].args)
        val no = copilot.answer("can i buy this", context(*sample), amount = 1_200_000)
        assertEquals(Arg.Money(200_000), no.messages[0].args[0])
    }

    @Test fun budgetPlanComesAsAProposal() {
        val a = copilot.answer("create budget", context(*sample))
        val p = a.proposals.single() as ActionProposal.CreateBudgets
        assertTrue(p.limits.getValue(2) <= 300_000)
        assertTrue(copilot.answer("create budget", context()).proposals.isEmpty())
    }

    @Test fun unusedBudgetCanMoveToAGoal() {
        val a = copilot.answer(
            "budget status",
            context(*sample, goals = listOf(Goal(8, "Emergency Fund", GoalKind.EMERGENCY, 1_000_000)), budgets = listOf(Budget(5, "Dining", listOf(2), 400_000, startDate = d("2026-12-01")))),
        )
        val p = a.proposals.single() as ActionProposal.MoveToGoal
        assertEquals(245_000L, p.amount) // projected 155,000 of 400,000
        assertEquals(8L, p.goalId)
    }

    @Test fun trendsHaveAPictureAndAGuess() {
        val months = (1..12).map { m -> tx("2026-%02d-10".format(m), -(100_000L + m * 10_000), 2, "Grill") }.toTypedArray()
        val a = copilot.answer("show dining month by month", context(*months))
        val chart = assertNotNull(a.chart)
        assertEquals(AnswerChart.Kind.BARS, chart.kind)
        assertEquals(listOf(170_000L, 180_000L, 190_000L, 200_000L, 210_000L, 220_000L, 230_000L), chart.points.map { it.value })
        assertTrue(chart.points.last().planned)
        assertEquals(Arg.Money(190_000), a.messages[0].args[0])
        assertEquals(Arg.Money(10_000), a.messages[1].args[0])
        assertEquals(12, copilot.answer("graph of dining in the last 11 months", context(*months)).chart!!.points.size)
    }

    @Test fun shortQuestionsContinueTheLastOne() {
        val c = context(*sample)
        val first = "how much did i spend on dining this month"
        assertEquals(Arg.Money(100_000), copilot.answer(first, c).messages[0].args[0])
        assertEquals(Arg.Money(400_000), copilot.answer("and last month?", c, before = first).messages[0].args[0])
        assertEquals(Arg.Money(200_000), copilot.answer("what about groceries", c, before = first).messages[0].args[0])
        assertEquals(AnswerChart.Kind.BARS, copilot.answer("month by month", c, before = first).chart!!.kind)
        // A full question does not drag the old one along.
        assertEquals(Arg.Money(300_000), copilot.answer("how much did i spend this month", c, before = first).messages[0].args[0])
    }

    @Test fun moreQuestionsAboutTheLedger() {
        val c = context(*sample)
        assertEquals(Arg.Count(1), copilot.answer("how many times did i pay for dining last month", c).messages[0].args[1])
        assertEquals(Arg.Day(d("2026-12-12")), copilot.answer("when did i last pay for dining", c).messages[0].args[0])
        val f = copilot.answer("show my cash flow", c)
        assertEquals(AnswerChart.Kind.FLOW, f.chart!!.kind)
        assertEquals(1_000_000 to 700_000, f.chart!!.points[0].let { it.value.toInt() to it.other.toInt() })
        assertTrue(f.chart!!.points.last().planned)
        assertEquals(Arg.Money(1_200_000), copilot.answer("what if i save 100000 a month", c, 100_000).messages[1].args[0])
        assertEquals("You usually spend %1 a month on %2. Cutting %3 saves %4 a month.", copilot.answer("what if i cut dining by half", c).messages[0].key)
        assertEquals(2, copilot.answer("report of all categories", c).breakdown.size)
        assertEquals("%1 holds %2.", copilot.answer("balance of cash", c).messages[0].key)
        assertEquals("You have not added any coins, shares or gold yet.", copilot.answer("how is my portfolio", c).messages[0].key)
    }

    @Test fun compareUsesEqualDays() {
        val a = copilot.answer("compare with last month", context(*sample))
        assertEquals(Arg.Money(300_000), a.messages[0].args[0])
        assertEquals(Arg.Money(700_000), a.messages[0].args[2])
    }

    /** One realistic question per line, with what it must be understood as. */
    @Test fun assistantUnderstandsEverydayQuestions() {
        val cases = mapOf(
            "how much did I spend today" to Copilot.Intent.SPENDING, "how much can i spend today" to Copilot.Intent.SAFE, "my balance is wrong" to Copilot.Intent.HELP,
            "move data to new phone" to Copilot.Intent.HELP, "does it work without internet" to Copilot.Intent.HELP, "learn budgeting" to Copilot.Intent.BUDGET_STATUS,
            "should i buy tesla stock for 500 dollars" to Copilot.Intent.ADVICE, "paid 18000 for dinner" to Copilot.Intent.ENTRY, "how is my savings goal going" to Copilot.Intent.GOALS,
            "what bills are due this week" to Copilot.Intent.DUE, "who owes me money" to Copilot.Intent.IOU, "biggest expense last month" to Copilot.Intent.BIGGEST,
            "move unused dining to emergency fund" to Copilot.Intent.MOVE, "transfer counted as expense" to Copilot.Intent.HELP, "hello" to Copilot.Intent.HELLO,
            "when is my rent due" to Copilot.Intent.DUE, "how much will I have next year" to Copilot.Intent.FORECAST, "whats my balance" to Copilot.Intent.BALANCE,
            "did i get paid" to Copilot.Intent.INCOME, "how much do I spend every month" to Copilot.Intent.TREND,
            "show me a graph of my groceries" to Copilot.Intent.TREND, "what is my cash flow" to Copilot.Intent.CASH_FLOW, "how is my portfolio" to Copilot.Intent.PORTFOLIO, "what if i save 100000 a month" to Copilot.Intent.WHAT_IF,
            "how many times did i eat out" to Copilot.Intent.COUNT, "when did i last buy fuel" to Copilot.Intent.LAST, "average spending on dining" to Copilot.Intent.AVERAGE, "report of all categories" to Copilot.Intent.REPORT,
            "should i buy bitcoin" to Copilot.Intent.ADVICE, "كم أصرف على الطعام شهرياً" to Copilot.Intent.TREND, "التدفق النقدي" to Copilot.Intent.CASH_FLOW,
        )
        val wrong = cases.filter { (q, intent) -> copilot.classify(q, categories) != intent }.map { "${it.key}: ${copilot.classify(it.key, categories)}, expected ${it.value}" }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test fun assistantDoesNotAnswerWithTheWrongTotal() {
        val unknown = copilot.answer("how much did I spend at zanzibar", context(*sample))
        assertEquals("I found no category or shop called %1 in your entries.", unknown.messages.single().key)
        assertTrue(copilot.answer("weather today", context(*sample)).articles.isEmpty())
        assertTrue(copilot.answer("should i invest my salary", context(*sample)).proposals.isEmpty())
    }

    @Test fun learnedRulesKeepToWholeWordsAndTheirType() {
        val rule = Rule(id = 1, name = "Ali", learned = true, payeeContains = "Ali", type = TxType.EXPENSE, setCategoryId = 7)
        assertFalse(RulesEngine.matches(rule, EntryDraft(type = TxType.EXPENSE, accountId = 1, amount = 100, date = CalendarDate(0), utcMillis = 0, payee = "Khalid Pharmacy")))
        assertTrue(RulesEngine.matches(rule, EntryDraft(type = TxType.EXPENSE, accountId = 1, amount = 100, date = CalendarDate(0), utcMillis = 0, payee = "Ali market")))
        assertFalse(RulesEngine.matches(rule, EntryDraft(type = TxType.INCOME, accountId = 1, amount = 100, date = CalendarDate(0), utcMillis = 0, payee = "Ali")))
    }

    @Test fun helpComesFromTheKnowledgeBase() {
        assertEquals("csv", copilot.answer("how do I import my bank statement", context()).articles.first().id)
        assertEquals("sinking", copilot.answer("explain annual bills", context()).articles.first().id)
        assertTrue(copilot.answer("zzz qqq", context()).articles.isEmpty())
    }

    @Test fun narrativeHasThreeBullets() {
        val n = copilot.monthlyNarrative(context(*sample), december)
        assertEquals(3, n.size)
        assertEquals("Improved: %1 fell by %2.", n[0].key)
        assertEquals(Arg.Money(300_000), n[0].args[1])
    }

    @Test fun everyIntentSurvivesAnEmptyLedger() {
        for (q in listOf(
            "can i buy", "safe to spend", "net worth", "balance", "merchant", "subscription", "create budget", "budget", "debt", "runway",
            "forecast", "savings rate", "income", "compare", "spent", "duplicate", "help",
        )) assertTrue(copilot.answer(q, context()).let { it.messages.isNotEmpty() || it.articles.isNotEmpty() }, q)
        assertEquals(1, copilot.monthlyNarrative(context(), december).size)
    }

    @Test fun debtComparison() {
        val a = copilot.answer("debt", context(debts = listOf(Debt(1, "Card", 100_000, 2_400, 10_000), Debt(2, "Loan", 50_000, 500, 10_000))))
        assertEquals("Snowball clears them in %1 months with %2 interest. Avalanche takes %3 months with %4 interest.", a.messages[1].key)
    }
}

class NumberGuardTest {
    @Test fun inventedFiguresAreRejected() {
        val facts = "You spent 45,500 IQD on Dining. That is 12.5% of all spending."
        assertTrue(NumberGuard.isGrounded("Dining took 45500 IQD, about 12.50% of the total.", facts))
        assertTrue(NumberGuard.isGrounded("سەرفی ٤٥٬٥٠٠ دینار", facts))
        assertFalse(NumberGuard.isGrounded("You could save 20,000 a month.", facts))
    }
}

class StarterTest {
    @Test fun templatesAreConsistent() {
        for (t in StarterTemplate.entries) {
            val names = Starter.setup(t).categories.map { it.name }
            assertEquals(names.size, names.toSet().size)
        }
        assertTrue(Starter.setup(StarterTemplate.BLANK).categories.isEmpty())
        // A name stands for one category only, or a guess would not know where to go.
        val all = Starter.library.map { it.name } + Starter.library.flatMap { c -> c.children.map { it.name } }
        assertEquals(emptyList(), all.groupBy { it }.filter { it.value.size > 1 }.keys.toList())
        assertTrue(Starter.library.first { it.name == "Vehicle" }.children.map { it.name }.containsAll(listOf("Fuel", "Leasing", "Parking", "Car rental", "Car insurance", "Maintenance")))
        assertTrue(all.size > 180, "${all.size}")
        assertEquals(listOf("Parking", "Vehicle", "Transport"), Starter.path("Parking"))
        assertEquals(listOf("Groceries"), Starter.path("Groceries"))
        assertTrue(Starter.setup(StarterTemplate.FREELANCER).extraUsdAccount)
    }
}

class EverydayTest {
    private fun bought(name: String, on: String, price: Long, unit: ShoppingUnit = ShoppingUnit.KG) = ShoppingItem(listId = 1, name = name, unit = unit, price = price, boughtOn = d(on))

    @Test fun pricesAreRememberedPerUnit() {
        val history = listOf(bought("Tomatoes", "2026-12-10", 1_000), bought("tomatoes ", "2026-11-10", 750), bought("Tomatoes", "2026-12-15", 9_000, ShoppingUnit.BOX), ShoppingItem(listId = 1, name = "Tomatoes", unit = ShoppingUnit.KG, price = 5_000))
        val m = assertNotNull(Prices.of("TOMATOES", ShoppingUnit.KG, history))
        assertEquals(PricePoint(d("2026-12-10"), 1_000), m.last)
        assertEquals(750L, m.lowest.price)
        assertEquals(2, m.times)
        assertEquals(2_500L, m.change(1_250))
        assertEquals(0L, m.change(1_000))
        assertNull(Prices.of("Tomatoes", ShoppingUnit.PIECE, history))
    }

    @Test fun netWorthAtAnotherRate() {
        val dollars = Account(9, "Dollars", AccountType.CASH, "USD")
        val b = listOf(AccountBalance(cash, 100_000, 100_000, 100_000), AccountBalance(dollars, 100_00, 100_00, 150_000))
        assertEquals(231_000L, RateView.netWorth(b, "IQD") { app.mizan.core.math.Fx.SCALE * 1_310 })
        assertNull(RateView.netWorth(b, "IQD") { null })
        // An empty account needs no rate.
        assertEquals(100_000L, RateView.netWorth(listOf(b[0], AccountBalance(dollars, 0, 0, 0)), "IQD") { null })
    }

    @Test fun budgetsAreSuggestedFromRealSpending() {
        val a = analytics(tx("2026-12-02", -137_250, 1), tx("2026-12-03", -20_000, 2), tx("2026-12-01", 900_000, 4))
        assertEquals(mapOf(1L to 140_000L, 2L to 20_000L), BudgetIdeas.suggest(a, emptyList(), december, today))
        assertEquals(setOf(2L), BudgetIdeas.suggest(a, listOf(Budget(1, "G", listOf(1), 5, startDate = december.start)), december, today).keys)
        assertTrue(BudgetIdeas.suggest(analytics(), emptyList(), december, today).isEmpty())
        assertEquals(listOf(7L, 100L, 110L, 140_000L), listOf(7L, 100L, 101L, 137_250L).map(BudgetIdeas::neat))
    }

    @Test fun aYearInReview() {
        val t = listOf(tx("2025-03-01", -200, 1), tx("2026-01-05", -100, 1, "Shop"), tx("2026-02-01", 1_000, 4), tx("2026-02-10", -300, 2, "Grill"), tx("2026-12-20", -10, 1))
        val r = YearReview.of(2026, analytics(*t.toTypedArray()), t, today)
        assertEquals(4, r.entries); assertEquals(1_000L, r.income); assertEquals(410L, r.spend); assertEquals(0L, r.saved); assertEquals(0L, r.savedBps)
        assertEquals("Dining", r.topCategory?.name); assertEquals("grill", r.topMerchant?.name?.lowercase())
        assertEquals(d("2026-02-10") to 300L, r.dearestDay)
        // 11 February to 19 December.
        assertEquals(312, r.longestStreak)
        assertEquals(354 - 3, r.quietDays)
        // Records began in March 2025, so that year cannot be compared.
        assertNull(r.spendChangeBps)
        assertEquals(2, r.dearestMonth?.month?.start?.month)
        // An empty year breaks nothing.
        val empty = YearReview.of(2024, analytics(*t.toTypedArray()), t, today)
        assertEquals(0, empty.entries); assertNull(empty.topCategory); assertEquals(0, empty.longestStreak)
    }

    @Test fun arabicIsFoundWithoutItsSmallMarks() {
        assertEquals("اضافه فاتوره", KnowledgeBase.fold("إضافة فاتُورة"))
        assertTrue(Copilot.hits("كيف اضيف فاتورة", "أضيف"))
        assertEquals(KnowledgeBase.tokenize("الإعدادات"), KnowledgeBase.tokenize("اعدادات"))
        assertEquals("add bill", KnowledgeBase.fold("add bill"))
    }

    @Test fun runwayIsComparedWithTheStartOfThePeriod() {
        val t = listOf(tx("2026-12-02", -100, 1), tx("2026-12-03", 500, 4), tx("2026-11-30", -7, 1), tx("2026-12-04", -50, 1, account = 2))
        assertEquals(600L, RunwayView.liquidAt(1_000, t, setOf(1L), december.start, today))
    }
}
