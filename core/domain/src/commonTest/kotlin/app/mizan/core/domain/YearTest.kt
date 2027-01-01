package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.DebtInput
import app.mizan.core.math.DebtMath
import app.mizan.core.math.EmergencyFund
import app.mizan.core.math.FiftyThirtyTwenty
import app.mizan.core.math.Frequency
import app.mizan.core.math.Fx
import app.mizan.core.math.LedgerMath
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.PayoffStrategy
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.RolloverMode
import app.mizan.core.math.StatsMath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * One year of an ordinary household in Iraq, checked against figures from tools/year_oracle.py, which
 * works them out from the product brief without using any of this code. Do not edit SCRIPT or EXPECTED
 * by hand: change the oracle and run it with --write.
 */
class YearTest {
    private val year by lazy { Replay(SCRIPT.trim().lines()).also { it.run() } }
    private val expected = EXPECTED.trim().lines().associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun compare(pattern: String, except: String = "nothing") {
        val group = expected.filterKeys { Regex(pattern).containsMatchIn(it) && !Regex(except).containsMatchIn(it) }
        assertTrue(group.isNotEmpty(), "no figure matches $pattern")
        val wrong = group.filter { (k, v) -> year.actual[k] != v }.map { (k, v) -> "$k should be $v, the app says ${year.actual[k]}" }
        assertTrue(wrong.isEmpty(), "${wrong.size} of ${group.size} figures differ:\n" + wrong.joinToString("\n"))
    }

    @Test fun everyFigureIsProduced() = assertEquals(expected.keys, year.actual.keys)

    @Test fun balancesAndNetWorth() = compare("""^@.*\.(date|balance\.\w+|networth|liquid|owed)$""")

    @Test fun safeToSpendAndAllowance() = compare("""^@.*\.safe\.""", except = "^@(april|june|july)")

    /** The two switches are separate: money that is left out of the statistics is still gone. */
    @Test fun spendingLeftOutOfStatisticsStillLowersSafeToSpend() = compare("""^@june\.safe\.""")

    /** A bill in a category that is left out of Safe to spend must not lower it before it is due either. */
    @Test fun billsLeftOutOfSafeToSpendAreNotUpcomingBills() = compare("""^@april\.safe\.""")

    /** The goals line is checked against the real store in YearScenarioTest, because it needs the contributions. */
    @Test fun safeToSpendInTheMonthAGoalFills() = compare("""^@july\.safe\.""", except = """\.(goals|total|allowance)$""")

    @Test fun incomeSpendingAndSavingsRate() = compare("""(^@.*|^#.*|year)\.(income|spend|savingsrate)(\.change)?$""")

    @Test fun needsWantsAndSavings() = compare("""\.bucket\.""")

    @Test fun categoriesAndTheirChange() = compare("""\.category\.""")

    @Test fun merchants() = compare("""\.merchant\.""")

    @Test fun averageAndMedianDayAndStreaks() = compare("""\.(day\.\w+|streak)$""")

    @Test fun runway() = compare("""\.(essential|runway.*)$""")

    /** From 25 April on, "out" depends on money that was moved out earlier; YearScenarioTest checks that through the store. */
    @Test fun budgetsInEveryRolloverMode() = compare("""\.budget\.""", except = OUT_AFTER_MOVE)

    @Test fun debtPlans() = compare("""^debt\.""")

    /** 30,000 a day is about 900,000 a month, also in the second month of use. */
    @Test fun aPartialFirstMonthIsNotAFullMonth() {
        val first = CalendarDate.of(2025, 12, 25)
        val food = Category(1, null, "Food", CategoryKind.EXPENSE, Bucket.NEEDS)
        val account = Account(1, "Cash", AccountType.CASH, "IQD")
        val daily = List(17) { i -> Transaction(i + 1L, TxType.EXPENSE, 1, -30_000, "IQD", first.plusDays(i), 0, categoryId = 1) }
        val essential = Analytics(listOf(account), listOf(food), daily).averageEssential(first.plusDays(16))
        assertTrue(essential in 840_000L..930_000L, "essential spending of 30,000 a day is shown as $essential a month")
    }

    /** Nothing may expire: a leftover from the first month is still there after three years. */
    @Test fun rolloverSurvivesMoreThanTwoYears() {
        val food = Category(1, null, "Food", CategoryKind.EXPENSE, Bucket.NEEDS)
        val account = Account(1, "Cash", AccountType.CASH, "IQD")
        val start = CalendarDate.of(2023, 1, 1)
        // Nothing is spent in the first month and exactly the limit in every later one.
        val monthly = List(36) { i -> Transaction(i + 1L, TxType.EXPENSE, 1, -100_000, "IQD", start.plusMonths(i + 1), 0, categoryId = 1) }
        val a = Analytics(listOf(account), listOf(food), monthly)
        val cycle = BudgetCycle.Monthly(1)
        for (mode in listOf(RolloverMode.UNUSED_ONLY, RolloverMode.FULL)) {
            val budget = Budget(1, "Food", listOf(1), 100_000, mode, start)
            for (months in listOf(12, 24, 36)) {
                val today = start.plusMonths(months)
                assertEquals(100_000, BudgetPlanner.view(budget, a, cycle, cycle.periodContaining(today), today).status.carriedIn, "$mode after $months months")
            }
        }
    }

    private companion object {
        const val OUT_AFTER_MOVE = """^(#2026-04-25|#2026-0[5-9]|#2026-1|@(april|june|july|latesalary|broke|yearend)).*\.budget\.out$"""
    }
}

/** Keeps the books in memory, using the shared modules for every calculation. */
private class Replay(private val script: List<String>) {
    val actual = LinkedHashMap<String, String>()

    private val cycle = BudgetCycle.Monthly(25)
    private val dinar = Currencies.of("IQD")
    private val accounts = LinkedHashMap<String, Account>()
    private val categories = LinkedHashMap<String, Category>()
    private val budgets = LinkedHashMap<String, Budget>()
    private val goals = LinkedHashMap<String, Goal>()
    private val debts = LinkedHashMap<String, Debt>()
    private val bills = LinkedHashMap<String, RecurringItem>()
    private val entries = ArrayList<Transaction>()
    private val named = HashMap<String, Int>()
    private val moved = HashMap<Pair<String, CalendarDate>, Long>()
    private val owed = LinkedHashMap<String, Long>()
    private var rate = Fx.SCALE
    private var today = CalendarDate(0)
    private var nextId = 1L

    fun run() {
        val byDay = script.groupBy { CalendarDate.parse(it.substringBefore('|')) }
        val first = byDay.keys.min()
        val last = byDay.keys.max()
        for (d in Period(first, last).dates()) {
            today = d
            val (setup, events) = byDay[d].orEmpty().map { it.split('|').drop(1) }.partition { it[0] in SETUP && (it[0] != "goal" || it.size > 3) }
            setup.forEach { prepare(it[0], it.drop(1)) }
            postBills()
            events.forEach { apply(it[0], it.drop(1)) }
        }
        var p = cycle.periodContaining(first)
        while (p.start <= last) {
            period(p, p.start > first)
            p = cycle.next(p)
        }
        wholeYear(Period(first, last))
    }

    private fun prepare(op: String, f: List<String>) {
        val id = nextId++
        when (op) {
            "account" -> f[4].split(',').let { on ->
                accounts[f[0]] = Account(id, f[0], AccountType.valueOf(f[1]), f[2], f[3].toLong(), includeInNetWorth = "nw" in on, includeInSafeToSpend = "safe" in on, includeInStats = "stats" in on)
            }
            "category" -> f[4].split(',').let { on ->
                categories[f[0]] = Category(id, categories[f[1]]?.id, f[0], CategoryKind.valueOf(f[2]), Bucket.valueOf(f[3]), includeInStats = "stats" in on, includeInSafeToSpend = "safe" in on)
            }
            "budget" -> budgets[f[0]] = Budget(id, f[0], f[1].split(',').filter { it.isNotEmpty() }.map { categories.getValue(it).id }, f[2].toLong(), RolloverMode.valueOf(f[3]), CalendarDate.parse(f[4]))
            "goal" -> goals[f[0]] = Goal(id, f[0], GoalKind.valueOf(f[1]), f[2].toLong(), f[3].toLong(), f[4].toLong(), CalendarDate.parseOrNull(f[5]))
            "debt" -> debts[f[0]] = Debt(id, f[0], f[1].toLong(), f[2].toLong(), f[3].toLong())
            "bill" -> CalendarDate.parse(f[8]).let { anchor ->
                bills[f[0]] = RecurringItem(id, f[0], TxType.valueOf(f[1]), f[2].toLong(), accounts.getValue(f[3]).id, accounts[f[4]]?.id, categories[f[5]]?.id, Recurrence(Frequency.valueOf(f[6]), f[7].toInt(), anchor), anchor, f[9] == "auto")
            }
        }
    }

    private fun account(id: Long) = accounts.values.first { it.id == id }
    private fun toBase(id: Long, amount: Long): Long = account(id).let { if (it.currency == "IQD") amount else Fx.convert(amount, Currencies.of(it.currency), dinar, rate) }

    private fun add(type: TxType, account: Long, signed: Long, category: Long? = null, payee: String = "", date: CalendarDate = today, pending: Boolean = false, excluded: Boolean = false, splits: List<TxSplit> = emptyList()): Int {
        assertEquals(0, if (splits.isEmpty()) 0 else LedgerMath.remainingToAllocate(MoneyMath.abs(signed), splits.map { it.amount }))
        entries += Transaction(
            nextId++, type, account, signed, account(account).currency, date, date.epochDay * 86_400_000L, category, payee, status = if (pending) TxStatus.PENDING else TxStatus.CLEARED,
            baseAmount = toBase(account, signed), baseCurrency = "IQD", excludeFromStats = excluded, splits = splits,
        )
        return entries.lastIndex
    }

    private fun move(from: Long, to: Long, amount: Long, arrived: Long) {
        add(TxType.TRANSFER, from, -amount)
        add(TxType.TRANSFER, to, arrived)
    }

    private fun postBills() {
        for ((name, b) in bills.entries.toList()) {
            if (b.nextDate > today) continue
            if (b.type == TxType.TRANSFER) move(b.accountId, b.toAccountId!!, b.amount, b.amount)
            else named["bill $name"] = add(b.type, b.accountId, if (b.type == TxType.INCOME) b.amount else -b.amount, b.categoryId, name, pending = !b.autoPost)
            bills[name] = b.copy(nextDate = b.recurrence.nextOnOrAfter(today.plusDays(1))!!)
        }
    }

    private fun apply(op: String, f: List<String>) {
        fun a(name: String) = accounts.getValue(name).id
        fun c(name: String) = categories[name]?.id
        when (op) {
            "fx" -> rate = Fx.parseRate(f[0])!!
            "spend" -> add(TxType.EXPENSE, a(f[0]), -f[2].toLong(), c(f[1]), f[3], excluded = f.getOrNull(4) == "X")
            "pending" -> named[f[0]] = add(TxType.EXPENSE, a(f[1]), -f[3].toLong(), c(f[2]), f[4], f.getOrNull(5)?.let(CalendarDate::parse) ?: today, pending = true)
            "refund" -> named[f[0]] = add(TxType.INCOME, a(f[1]), f[3].toLong(), c(f[2]), f[4], pending = true)
            "clear" -> named.getValue(f[0]).let { entries[it] = entries[it].copy(status = TxStatus.CLEARED) }
            "share" -> {
                val shares = MoneyMath.splitEvenly(f[3].toLong(), f[4].toInt())
                assertEquals(f[6].toLong(), shares[0], "my share of the dinner")
                add(TxType.EXPENSE, a(f[1]), -f[3].toLong(), c(f[2]), f[5], splits = listOf(TxSplit(categoryId = c(f[2]), amount = shares[0]), TxSplit(categoryId = null, amount = f[3].toLong() - shares[0], excluded = true)))
                owed += listOf("Karwan", "Dana").zip(shares.drop(1))
            }
            "settle" -> {
                assertEquals(f[1].toLong(), owed.remove(f[2]))
                add(TxType.INCOME, a(f[0]), f[1].toLong(), payee = f[2], excluded = true)
            }
            "split" -> add(TxType.EXPENSE, a(f[1]), -f[2].toLong(), payee = f[3], splits = f[4].split(',').map { x -> TxSplit(categoryId = c(x.substringBefore(':')), amount = x.substringAfter(':').toLong()) })
            "transfer" -> {
                val (from, to) = accounts.getValue(f[1]) to accounts.getValue(f[2])
                move(from.id, to.id, f[3].toLong(), f[4].toLongOrNull() ?: Fx.convert(f[3].toLong(), Currencies.of(from.currency), Currencies.of(to.currency), Fx.inverse(rate)))
            }
            "price" -> bills[f[0]] = bills.getValue(f[0]).copy(amount = f[1].toLong())
            "archive" -> accounts[f[0]] = accounts.getValue(f[0]).copy(archived = true)
            "reconcile" -> add(TxType.ADJUSTMENT, a(f[0]), LedgerMath.reconciliationEntry(balance(accounts.getValue(f[0])).current, f[1].toLong())!!, excluded = true)
            "goal" -> goals[f[0]] = goals.getValue(f[0]).let { it.copy(saved = it.saved + f[1].toLong()) }
            "move" -> {
                moved[f[0] to cycle.periodContaining(today).start] = -f[2].toLong()
                goals[f[1]] = goals.getValue(f[1]).let { it.copy(saved = it.saved + f[2].toLong()) }
            }
            "snap" -> snapshot("@${f[0]}")
            else -> error("unknown event $op")
        }
    }

    private fun balance(a: Account): AccountBalance {
        val mine = entries.filter { it.accountId == a.id }
        val current = LedgerMath.balance(a.openingBalance, mine.filter { it.status == TxStatus.CLEARED }.map { it.amount })
        return AccountBalance(a, current, LedgerMath.balance(a.openingBalance, mine.map { it.amount }), toBase(a.id, current))
    }

    private fun analytics() = Analytics(accounts.values.toList(), categories.values.toList(), entries.toList())

    private fun out(key: String, vararg values: Any?) { actual[key] = values.joinToString(",") { it?.toString() ?: "-" } }

    private fun days(k: String, a: Analytics, p: Period) {
        val perDay = a.perDay(p)
        val all = p.dates().map { perDay[it] ?: 0L }
        out("$k.day.mean", StatsMath.mean(all))
        out("$k.day.median", StatsMath.median(all))
        out("$k.day.nospend", p.dates().count { it !in perDay.keys })
    }

    private fun budgets(k: String, a: Analytics, p: Period, day: CalendarDate) {
        for ((name, b) in budgets) if (b.startDate <= p.end) {
            val adjustment = moved[name to p.start] ?: 0L
            val s = BudgetPlanner.view(b, a, cycle, p, day, mapOf(p.start to adjustment)).status
            assertEquals(b.limit + adjustment, s.limit)
            assertEquals(s.available - s.spent, s.remaining)
            out("$k.budget.$name", b.limit, s.carriedIn, adjustment, s.spent, s.remaining)
        }
    }

    private fun snapshot(k: String) {
        val a = analytics()
        val p = cycle.periodContaining(today)
        val soFar = Period(p.start, today)
        val balances = accounts.values.map(::balance)
        val safe = SafeToSpendPlanner.compute(a, accounts.values.toList(), bills.values.toList(), goals.values.toList(), p, today, toBase = ::toBase, atHand = balances.filter { it.account.everyday }.sumOf { it.base })
        val c = FinanceContext(today, p, cycle, "IQD", a, entries.toList(), balances, emptyList(), goals.values.toList(), debts.values.toList(), bills.values.toList(), safe, categories.values.toList(), 6, ::toBase)
        out("$k.date", today)
        for (b in balances) out("$k.balance.${b.account.name}", b.current, b.projected, b.base)
        out("$k.networth", c.netWorth)
        out("$k.liquid", c.liquid)
        if (today >= CalendarDate.of(2026, 4, 1)) {
            val r = EmergencyFund.runway(c.liquid, a.averageEssential(today), c.runwayMonths)
            out("$k.essential", r.monthlyEssential)
            out("$k.runway", r.centiMonths)
            out("$k.runway.target", r.target)
            out("$k.runway.shortfall", r.shortfall)
        }
        out("$k.safe.there", safe.input.atHand)
        out("$k.safe.income", safe.input.income)
        out("$k.safe.bills", safe.input.upcomingBills)
        out("$k.safe.goals", safe.input.goalContributions)
        out("$k.safe.funds", safe.input.sinkingFunds)
        out("$k.safe.spent", safe.input.spent)
        out("$k.safe.today", safe.input.spentToday)
        out("$k.safe.total", safe.total)
        out("$k.safe.days", safe.daysRemaining)
        out("$k.safe.allowance", safe.dailyAllowance)
        out("$k.owed", owed.values.sum())
        out("$k.income", a.income(soFar))
        out("$k.spend", a.spend(soFar))
        days(k, a, soFar)
        val first = a.earliest!!
        out("$k.streak", StatsMath.noSpendStreak(a.perDay(Period(first, today)).keys, today, first))
        budgets(k, a, p, today)
    }

    private fun period(p: Period, compared: Boolean) {
        val a = analytics()
        val k = "#${p.start}"
        val before = cycle.previous(p)
        val income = a.income(p)
        out("$k.income", income)
        out("$k.spend", a.spend(p))
        out("$k.savingsrate", MoneyMath.ratioBps(a.income(p) - a.spend(p) + (a.byBucket(p)[Bucket.SAVINGS] ?: 0L), a.income(p)))
        if (compared) {
            out("$k.income.change", MoneyMath.deltaBps(income, a.income(before)))
            out("$k.spend.change", MoneyMath.deltaBps(a.spend(p), a.spend(before)))
        }
        for (b in FiftyThirtyTwenty.evaluate(income, a.byBucket(p))) out("$k.bucket.${b.bucket}", b.actual, b.actualBps, b.target)
        for (t in a.byCategory(p, before)) out("$k.category.${a.category(t.categoryId)?.name ?: "none"}", t.total, t.previous, MoneyMath.deltaBps(t.total, t.previous))
        a.merchants(p).take(5).forEachIndexed { i, m -> out("$k.merchant.${i + 1}", m.name, m.total, m.visits, m.average) }
        days(k, a, p)
        budgets(k, a, p, p.end)
    }

    private fun wholeYear(p: Period) {
        val a = analytics()
        out("year.income", a.income(p))
        out("year.spend", a.spend(p))
        out("year.savingsrate", MoneyMath.ratioBps(a.income(p) - a.spend(p) + (a.byBucket(p)[Bucket.SAVINGS] ?: 0L), a.income(p)))
        for (t in a.byCategory(p)) out("year.category.${a.category(t.categoryId)?.name ?: "none"}", t.total)
        val extra = 150_000L
        for ((name, strategy) in listOf("snowball" to PayoffStrategy.SNOWBALL, "avalanche" to PayoffStrategy.AVALANCHE)) {
            val plan = DebtMath.plan(debts.values.map { DebtInput(it.id, it.name, it.balance, it.aprBps, it.minimum) }, extra, strategy)!!
            out("debt.$name", plan.months, plan.totalInterest)
            assertEquals(debts.values.sumOf { it.balance } + plan.totalInterest, plan.totalPaid)
            for ((id, month) in plan.payoffMonths) out("debt.$name.${debts.values.first { it.id == id }.name}", month)
        }
        out("debt.extra", extra)
    }

    private companion object {
        val SETUP = setOf("account", "category", "budget", "goal", "debt", "bill")
    }
}

private const val SCRIPT = """
2025-12-25|account|cash|CASH|IQD|400000|nw,safe,stats
2025-12-25|account|bank|BANK|IQD|1850000|nw,safe,stats
2025-12-25|account|box|SAVINGS|IQD|1000000|nw,safe,stats
2025-12-25|account|usd|SAVINGS|USD|240000|nw,safe,stats
2025-12-25|account|old|BANK|IQD|40000|nw,safe,stats
2025-12-25|account|gold|INVESTMENT|IQD|3000000|nw,safe,stats
2025-12-25|account|car|LOAN|IQD|-6000000|nw,safe,stats
2025-12-25|account|float|EWALLET|IQD|500000|
2025-12-25|category|salary||INCOME|SAVINGS|safe,stats
2025-12-25|category|side||INCOME|SAVINGS|safe,stats
2025-12-25|category|other||INCOME|SAVINGS|safe,stats
2025-12-25|category|groceries||EXPENSE|NEEDS|safe,stats
2025-12-25|category|rent||EXPENSE|NEEDS|safe,stats
2025-12-25|category|utilities||EXPENSE|NEEDS|safe,stats
2025-12-25|category|electricity|utilities|EXPENSE|NEEDS|safe,stats
2025-12-25|category|internet|utilities|EXPENSE|NEEDS|safe,stats
2025-12-25|category|transport||EXPENSE|NEEDS|safe,stats
2025-12-25|category|health||EXPENSE|NEEDS|safe,stats
2025-12-25|category|household||EXPENSE|NEEDS|safe,stats
2025-12-25|category|dining||EXPENSE|WANTS|safe,stats
2025-12-25|category|coffee|dining|EXPENSE|WANTS|safe,stats
2025-12-25|category|shopping||EXPENSE|WANTS|safe,stats
2025-12-25|category|fun||EXPENSE|WANTS|safe,stats
2025-12-25|category|gifts||EXPENSE|WANTS|safe,stats
2025-12-25|category|debt||EXPENSE|SAVINGS|safe,stats
2025-12-25|category|worktrip||EXPENSE|WANTS|stats
2025-12-25|category|parents||EXPENSE|WANTS|safe
2025-12-25|fx|1450
2025-12-25|budget|food|groceries|330000|FULL|2025-12-25
2025-12-25|budget|out|dining|170000|UNUSED_ONLY|2025-12-25
2025-12-25|budget|treats|shopping,fun|90000|NONE|2025-12-25
2025-12-25|budget|home|utilities|75000|NONE|2025-12-25
2025-12-25|budget|rides|transport|95000|FULL|2026-03-10
2025-12-25|budget|all||1650000|NONE|2026-07-25
2025-12-25|goal|reserve|EMERGENCY|9000000|1000000|200000|
2025-12-25|goal|laptop|SAVINGS|900000|0|150000|
2025-12-25|goal|insurance|SINKING_FUND|650000|0|0|2027-01-20
2025-12-25|goal|feast|SINKING_FUND|120000|30000|0|2026-03-20
2025-12-25|debt|family|1400000|400|100000
2025-12-25|debt|car|6000000|1400|250000
2025-12-25|bill|salary|INCOME|2100000|bank||salary|MONTHLY|1|2025-12-25|ask
2025-12-25|bill|side|INCOME|150000|cash||side|MONTHLY|1|2026-01-05|auto
2025-12-25|bill|rent|EXPENSE|550000|bank||rent|MONTHLY|1|2025-12-27|auto
2025-12-25|bill|internet|EXPENSE|45000|bank||internet|MONTHLY|1|2025-12-31|auto
2025-12-25|bill|streaming|EXPENSE|10000|bank||fun|MONTHLY|1|2025-12-28|auto
2025-12-25|bill|cloud|EXPENSE|999|usd||fun|MONTHLY|1|2026-01-15|auto
2025-12-25|bill|cleaner|EXPENSE|15000|cash||household|WEEKLY|2|2026-01-03|auto
2025-12-25|bill|family loan|EXPENSE|100000|bank||debt|MONTHLY|1|2026-01-02|auto
2025-12-25|bill|car payment|TRANSFER|250000|bank|car||MONTHLY|1|2026-01-02|auto
2025-12-25|bill|car tax|EXPENSE|80000|bank||transport|YEARLY|1|2026-02-18|auto
2025-12-25|bill|work licence|EXPENSE|60000|bank||worktrip|YEARLY|1|2026-05-12|auto
2025-12-25|spend|cash|dining|28000|Kebab Corner
2025-12-25|clear|bill salary
2025-12-26|spend|cash|groceries|45500|City Market
2025-12-26|transfer|save|bank|box|200000|200000
2025-12-26|goal|reserve|200000
2025-12-29|spend|cash|groceries|44000|Corner Shop
2025-12-30|spend|cash|coffee|4250|Corner Cafe
2026-01-01|spend|cash|dining|35000|Pizza House
2026-01-02|spend|cash|groceries|49000|Corner Shop
2026-01-04|spend|cash|coffee|2000|Corner Cafe
2026-01-04|spend|cash|transport|37000|Fuel station
2026-01-05|spend|cash|groceries|27500|City Market
2026-01-06|spend|cash|coffee|2250|Corner Cafe
2026-01-06|transfer|atm|bank|cash|600000|600000
2026-01-07|spend|cash|transport|12000|Work taxi|X
2026-01-08|spend|cash|dining|33500|Pizza House
2026-01-08|spend|float|dining|64000|Client lunch
2026-01-09|spend|cash|groceries|46500|City Market
2026-01-09|share|dinner|cash|dining|55000|3|Corner Grill|18334
2026-01-10|snap|january
2026-01-11|spend|cash|coffee|3000|Corner Cafe
2026-01-11|spend|bank|electricity|26000|Power office
2026-01-12|spend|cash|groceries|36250|City Market
2026-01-13|spend|bank|shopping|19000|Family Mall
2026-01-15|spend|cash|dining|14500|Kebab Corner
2026-01-16|spend|cash|groceries|42000|City Market
2026-01-18|spend|cash|coffee|2500|Corner Cafe
2026-01-19|spend|cash|groceries|45500|Corner Shop
2026-01-19|spend|cash|transport|39000|Fuel station
2026-01-20|spend|cash|coffee|2000|Corner Cafe
2026-01-21|settle|cash|18333|Karwan
2026-01-23|spend|cash|groceries|36750|City Market
2026-01-24|goal|insurance|50000
2026-01-25|spend|cash|coffee|2250|Corner Cafe
2026-01-25|fx|1465
2026-01-25|snap|payday
2026-01-26|spend|cash|groceries|37750|Corner Shop
2026-01-26|clear|bill salary
2026-01-26|transfer|save|bank|box|200000|200000
2026-01-26|goal|reserve|200000
2026-01-26|goal|laptop|150000
2026-01-26|transfer|usd-1|bank|usd|293000|19900
2026-01-27|spend|cash|coffee|2250|Corner Cafe
2026-01-29|spend|cash|dining|31000|Pizza House
2026-01-30|spend|cash|groceries|37500|Corner Shop
2026-02-01|spend|cash|coffee|3500|Corner Cafe
2026-02-01|archive|old
2026-02-02|spend|cash|groceries|43000|City Market
2026-02-03|spend|cash|coffee|2000|Corner Cafe
2026-02-04|spend|cash|transport|37000|Fuel station
2026-02-05|spend|cash|dining|16000|Corner Grill
2026-02-06|spend|cash|groceries|47500|Corner Shop
2026-02-06|transfer|atm|bank|cash|600000|600000
2026-02-09|spend|cash|groceries|28250|Corner Shop
2026-02-10|split|shop-1|cash|86250|Hypermarket|groceries:61500,household:18750,gifts:6000
2026-02-11|spend|bank|electricity|30000|Power office
2026-02-12|spend|cash|dining|19000|Corner Grill
2026-02-13|spend|cash|groceries|45000|Corner Shop
2026-02-13|spend|bank|shopping|45000|Family Mall
2026-02-14|spend|bank|gifts|65000|Flower shop
2026-02-16|spend|cash|groceries|42250|City Market
2026-02-17|spend|cash|coffee|4500|Corner Cafe
2026-02-19|spend|cash|transport|36000|Fuel station
2026-02-19|settle|cash|18333|Dana
2026-02-20|spend|cash|groceries|50500|Corner Shop
2026-02-20|goal|feast|90000
2026-02-22|spend|cash|coffee|3750|Corner Cafe
2026-02-23|spend|cash|groceries|50750|City Market
2026-02-24|spend|cash|coffee|3000|Corner Cafe
2026-02-24|goal|insurance|50000
2026-02-25|clear|bill salary
2026-02-26|transfer|save|bank|box|200000|200000
2026-02-26|goal|reserve|200000
2026-02-26|goal|laptop|150000
2026-02-27|spend|cash|groceries|25250|City Market
2026-03-01|spend|cash|coffee|4250|Corner Cafe
2026-03-01|fx|1482.5
2026-03-02|spend|cash|groceries|39500|Corner Shop
2026-03-04|spend|cash|transport|33000|Fuel station
2026-03-06|spend|cash|groceries|33250|Corner Shop
2026-03-06|transfer|atm|bank|cash|600000|600000
2026-03-08|spend|cash|coffee|4000|Corner Cafe
2026-03-09|spend|cash|groceries|49500|City Market
2026-03-09|transfer|usd-2|usd|cash|20000|297500
2026-03-11|spend|bank|electricity|32500|Power office
2026-03-12|spend|cash|dining|13000|Pizza House
2026-03-13|spend|cash|groceries|35000|City Market
2026-03-15|spend|cash|coffee|4000|Corner Cafe
2026-03-16|spend|cash|groceries|33250|City Market
2026-03-18|pending|dentist|bank|health|120000|Dentist
2026-03-19|spend|cash|dining|25500|Kebab Corner
2026-03-19|spend|cash|transport|35000|Fuel station
2026-03-19|spend|cash|gifts|90000|Nawroz gifts
2026-03-20|spend|cash|groceries|27000|Corner Shop
2026-03-22|spend|cash|coffee|3750|Corner Cafe
2026-03-23|spend|cash|groceries|36750|City Market
2026-03-24|spend|cash|coffee|3500|Corner Cafe
2026-03-24|snap|lastday
2026-03-25|clear|bill salary
2026-03-26|spend|cash|dining|12000|Corner Grill
2026-03-26|transfer|save|bank|box|200000|200000
2026-03-26|goal|reserve|200000
2026-03-26|goal|laptop|150000
2026-03-27|spend|cash|groceries|25000|City Market
2026-03-29|spend|cash|coffee|2250|Corner Cafe
2026-03-30|spend|cash|groceries|44500|City Market
2026-03-30|clear|dentist
2026-03-31|spend|cash|coffee|4250|Corner Cafe
2026-04-02|spend|cash|dining|29000|Pizza House
2026-04-03|spend|cash|groceries|46250|Corner Shop
2026-04-04|spend|cash|transport|33000|Fuel station
2026-04-05|spend|cash|coffee|3250|Corner Cafe
2026-04-06|spend|cash|groceries|46250|Corner Shop
2026-04-06|transfer|atm|bank|cash|600000|600000
2026-04-07|spend|cash|coffee|3750|Corner Cafe
2026-04-09|spend|cash|dining|16000|Kebab Corner
2026-04-10|spend|cash|groceries|32000|City Market
2026-04-11|spend|bank|electricity|33500|Power office
2026-04-12|spend|cash|coffee|4250|Corner Cafe
2026-04-13|spend|cash|groceries|47000|Corner Shop
2026-04-13|spend|bank|shopping|41000|Family Mall
2026-04-16|spend|bank|shopping|78000|Online order
2026-04-17|spend|cash|groceries|50000|Corner Shop
2026-04-19|spend|cash|coffee|3500|Corner Cafe
2026-04-19|spend|cash|transport|34000|Fuel station
2026-04-20|spend|cash|groceries|50750|City Market
2026-04-20|refund|refund|bank|other|45000|Online order
2026-04-21|spend|cash|coffee|2750|Corner Cafe
2026-04-23|spend|cash|dining|15000|Pizza House
2026-04-24|spend|cash|groceries|27250|City Market
2026-04-24|goal|insurance|50000
2026-04-24|move|out|reserve|20000
2026-04-25|clear|bill salary
2026-04-26|transfer|save|bank|box|200000|200000
2026-04-26|goal|reserve|200000
2026-04-26|goal|laptop|150000
2026-04-26|fx|1497
2026-04-27|spend|cash|groceries|45500|City Market
2026-04-27|price|streaming|12500
2026-04-28|pending|course|bank|shopping|60000|Online course|2026-05-10
2026-04-30|spend|cash|dining|23500|Corner Grill
2026-04-30|snap|april
2026-05-01|spend|cash|groceries|25750|Corner Shop
2026-05-03|spend|cash|coffee|4500|Corner Cafe
2026-05-04|spend|cash|groceries|34500|City Market
2026-05-04|spend|cash|transport|33000|Fuel station
2026-05-06|transfer|atm|bank|cash|600000|600000
2026-05-06|clear|refund
2026-05-07|spend|cash|dining|26500|Kebab Corner
2026-05-08|spend|cash|groceries|44750|City Market
2026-05-10|spend|cash|coffee|4000|Corner Cafe
2026-05-10|clear|course
2026-05-11|spend|cash|groceries|31500|City Market
2026-05-11|spend|bank|electricity|34500|Power office
2026-05-12|spend|cash|coffee|4250|Corner Cafe
2026-05-13|spend|bank|shopping|60000|Family Mall
2026-05-14|spend|cash|dining|24500|Corner Grill
2026-05-14|reconcile|cash|1728916
2026-05-15|spend|cash|groceries|31250|Corner Shop
2026-05-18|spend|cash|groceries|26250|Corner Shop
2026-05-19|spend|cash|coffee|2000|Corner Cafe
2026-05-19|spend|cash|transport|35000|Fuel station
2026-05-20|price|cloud|1299
2026-05-22|spend|cash|groceries|45500|City Market
2026-05-24|spend|cash|coffee|4500|Corner Cafe
2026-05-24|goal|insurance|50000
2026-05-25|spend|cash|groceries|25500|City Market
2026-05-25|clear|bill salary
2026-05-26|transfer|save|bank|box|200000|200000
2026-05-26|goal|reserve|200000
2026-05-26|goal|laptop|150000
2026-05-28|spend|cash|dining|28500|Corner Grill
2026-05-28|spend|bank|parents|250000|Help for my parents
2026-05-29|spend|cash|groceries|30000|Corner Shop
2026-06-01|spend|cash|groceries|37250|City Market
2026-06-02|spend|cash|coffee|3500|Corner Cafe
2026-06-03|spend|cash|worktrip|110000|Work trip
2026-06-04|spend|cash|transport|34000|Fuel station
2026-06-05|spend|cash|groceries|34750|City Market
2026-06-06|transfer|atm|bank|cash|600000|600000
2026-06-07|spend|cash|coffee|3000|Corner Cafe
2026-06-08|spend|cash|groceries|39750|City Market
2026-06-10|snap|june
2026-06-11|spend|bank|electricity|24000|Power office
2026-06-12|spend|cash|groceries|39750|City Market
2026-06-13|spend|bank|shopping|45000|Family Mall
2026-06-14|spend|cash|coffee|4000|Corner Cafe
2026-06-15|spend|cash|groceries|50250|Corner Shop
2026-06-19|spend|cash|groceries|52000|City Market
2026-06-19|spend|cash|transport|31000|Fuel station
2026-06-21|spend|cash|coffee|2250|Corner Cafe
2026-06-22|spend|cash|groceries|39500|Corner Shop
2026-06-23|spend|cash|coffee|4000|Corner Cafe
2026-06-24|goal|insurance|50000
2026-06-25|spend|cash|dining|33000|Corner Grill
2026-06-25|clear|bill salary
2026-06-26|spend|cash|groceries|25750|City Market
2026-06-26|transfer|save|bank|box|200000|200000
2026-06-26|goal|reserve|200000
2026-06-26|goal|laptop|150000
2026-06-29|spend|cash|groceries|36250|Corner Shop
2026-07-01|fx|1511
2026-07-02|spend|cash|dining|18500|Corner Grill
2026-07-02|transfer|usd-3|bank|usd|604400|
2026-07-03|spend|cash|groceries|44750|Corner Shop
2026-07-04|spend|cash|transport|32000|Fuel station
2026-07-05|spend|cash|coffee|4250|Corner Cafe
2026-07-06|spend|cash|groceries|48250|City Market
2026-07-06|transfer|atm|bank|cash|600000|600000
2026-07-07|spend|cash|coffee|4250|Corner Cafe
2026-07-09|spend|cash|dining|29500|Corner Grill
2026-07-10|spend|cash|groceries|28000|City Market
2026-07-10|snap|july
2026-07-11|spend|bank|electricity|18000|Power office
2026-07-13|spend|cash|groceries|30250|City Market
2026-07-13|spend|bank|shopping|37000|Family Mall
2026-07-16|spend|cash|dining|32000|Corner Grill
2026-07-17|spend|cash|groceries|41000|City Market
2026-07-18|reconcile|gold|3250000
2026-07-19|spend|cash|coffee|2250|Corner Cafe
2026-07-19|spend|cash|transport|32000|Fuel station
2026-07-20|spend|cash|groceries|35000|City Market
2026-07-21|spend|cash|coffee|2250|Corner Cafe
2026-07-23|spend|cash|dining|20000|Pizza House
2026-07-24|spend|cash|groceries|25250|City Market
2026-07-24|goal|insurance|50000
2026-07-25|clear|bill salary
2026-07-26|spend|cash|coffee|2000|Corner Cafe
2026-07-26|transfer|save|bank|box|200000|200000
2026-07-26|goal|reserve|200000
2026-07-27|spend|cash|groceries|34750|City Market
2026-07-28|spend|cash|coffee|4000|Corner Cafe
2026-07-30|spend|cash|dining|23000|Pizza House
2026-07-31|spend|cash|groceries|49750|City Market
2026-08-03|spend|cash|groceries|45750|Corner Shop
2026-08-04|spend|cash|transport|42000|Fuel station
2026-08-05|spend|cash||17250|Bazaar
2026-08-06|spend|cash|dining|31000|Corner Grill
2026-08-06|transfer|atm|bank|cash|600000|600000
2026-08-07|spend|cash|groceries|44000|City Market
2026-08-09|spend|cash|coffee|4500|Corner Cafe
2026-08-09|split|shop-2|usd|4999|Hypermarket|household:2001,shopping:2998
2026-08-10|spend|cash|groceries|28750|Corner Shop
2026-08-11|spend|cash|coffee|4000|Corner Cafe
2026-08-11|spend|bank|electricity|36500|Power office
2026-08-13|spend|bank|shopping|33000|Family Mall
2026-08-14|spend|cash|groceries|51000|City Market
2026-08-16|spend|cash|coffee|3500|Corner Cafe
2026-08-17|spend|cash|groceries|25750|City Market
2026-08-19|spend|cash|transport|32000|Fuel station
2026-08-20|spend|cash|dining|15500|Pizza House
2026-08-20|spend|bank|health|185000|Clinic
2026-08-21|spend|cash|groceries|49500|City Market
2026-08-23|spend|cash|coffee|2000|Corner Cafe
2026-08-24|spend|cash|groceries|42250|City Market
2026-08-24|goal|insurance|50000
2026-08-25|spend|cash|coffee|2000|Corner Cafe
2026-08-25|clear|bill salary
2026-08-26|transfer|save|bank|box|200000|200000
2026-08-26|goal|reserve|200000
2026-08-27|spend|cash|dining|15500|Corner Grill
2026-08-28|spend|cash|groceries|44750|City Market
2026-08-30|spend|cash|coffee|2500|Corner Cafe
2026-08-31|spend|cash|groceries|41500|City Market
2026-09-01|spend|cash|coffee|4500|Corner Cafe
2026-09-01|fx|1503.5
2026-09-03|spend|cash|dining|25500|Kebab Corner
2026-09-04|spend|cash|groceries|29000|City Market
2026-09-04|spend|cash|transport|34000|Fuel station
2026-09-06|spend|cash|coffee|2750|Corner Cafe
2026-09-06|transfer|atm|bank|cash|600000|600000
2026-09-07|spend|cash|groceries|49750|City Market
2026-09-10|spend|cash|dining|17500|Kebab Corner
2026-09-11|spend|cash|groceries|25750|Corner Shop
2026-09-11|spend|bank|electricity|37500|Power office
2026-09-13|spend|bank|shopping|40000|Family Mall
2026-09-14|spend|cash|groceries|33000|City Market
2026-09-15|spend|cash|coffee|2000|Corner Cafe
2026-09-17|spend|cash|dining|27000|Pizza House
2026-09-18|spend|cash|groceries|33250|City Market
2026-09-19|spend|cash|transport|30000|Fuel station
2026-09-21|spend|cash|groceries|43750|City Market
2026-09-24|spend|cash|dining|32500|Kebab Corner
2026-09-24|goal|insurance|50000
2026-09-25|spend|cash|groceries|51000|City Market
2026-09-26|transfer|save|bank|box|200000|200000
2026-09-26|goal|reserve|200000
2026-09-26|snap|latesalary
2026-09-27|spend|cash|coffee|4000|Corner Cafe
2026-09-27|clear|bill salary
2026-09-28|spend|cash|groceries|49000|Corner Shop
2026-09-29|spend|cash|coffee|4500|Corner Cafe
2026-10-02|spend|cash|groceries|45000|City Market
2026-10-04|spend|cash|coffee|2750|Corner Cafe
2026-10-04|spend|cash|transport|38000|Fuel station
2026-10-05|spend|cash|groceries|41250|City Market
2026-10-06|transfer|atm|bank|cash|600000|600000
2026-10-09|spend|cash|groceries|37750|Corner Shop
2026-10-11|spend|bank|electricity|45000|Power office
2026-10-12|spend|cash|groceries|50250|City Market
2026-10-13|spend|cash|coffee|3000|Corner Cafe
2026-10-13|spend|bank|shopping|27000|Family Mall
2026-10-15|spend|cash|dining|26500|Kebab Corner
2026-10-16|spend|cash|groceries|39500|Corner Shop
2026-10-17|spend|bank|shopping|210000|Winter clothes
2026-10-19|spend|cash|groceries|50000|Corner Shop
2026-10-19|spend|cash|transport|37000|Fuel station
2026-10-20|spend|cash|coffee|2500|Corner Cafe
2026-10-22|spend|cash|dining|16500|Pizza House
2026-10-23|spend|cash|groceries|25000|City Market
2026-10-24|goal|insurance|50000
2026-10-25|clear|bill salary
2026-10-26|spend|cash|groceries|51500|Corner Shop
2026-10-26|transfer|save|bank|box|200000|200000
2026-10-26|goal|reserve|200000
2026-10-29|spend|cash|dining|32000|Corner Grill
2026-10-30|spend|cash|groceries|27500|City Market
2026-11-01|spend|cash|coffee|3000|Corner Cafe
2026-11-02|spend|cash|groceries|29250|Corner Shop
2026-11-04|spend|cash|transport|42000|Fuel station
2026-11-05|spend|cash|dining|18500|Kebab Corner
2026-11-05|fx|1522
2026-11-06|spend|cash|groceries|43500|City Market
2026-11-06|transfer|atm|bank|cash|600000|600000
2026-11-08|spend|cash|coffee|3500|Corner Cafe
2026-11-08|spend|bank|transport|1150000|Garage
2026-11-09|spend|cash|groceries|37000|Corner Shop
2026-11-11|spend|bank|electricity|31500|Power office
2026-11-12|snap|broke
2026-11-13|spend|cash|groceries|46000|City Market
2026-11-15|spend|cash|coffee|2500|Corner Cafe
2026-11-16|spend|cash|groceries|48250|City Market
2026-11-17|spend|cash|coffee|3000|Corner Cafe
2026-11-19|spend|cash|dining|30500|Kebab Corner
2026-11-19|spend|cash|transport|40000|Fuel station
2026-11-20|spend|cash|groceries|31000|City Market
2026-11-23|spend|cash|groceries|34250|Corner Shop
2026-11-24|spend|cash|coffee|2500|Corner Cafe
2026-11-24|goal|insurance|50000
2026-11-25|clear|bill salary
2026-11-26|transfer|save|bank|box|200000|200000
2026-11-26|goal|reserve|200000
2026-11-27|spend|cash|groceries|31000|Corner Shop
2026-11-30|spend|cash|groceries|52000|Corner Shop
2026-12-04|spend|cash|groceries|36250|Corner Shop
2026-12-04|spend|cash|transport|30000|Fuel station
2026-12-04|spend|bank|fun|75000|Concert
2026-12-06|transfer|atm|bank|cash|600000|600000
2026-12-07|spend|cash|groceries|25750|City Market
2026-12-08|spend|cash|coffee|2500|Corner Cafe
2026-12-10|spend|cash|dining|15500|Kebab Corner
2026-12-11|spend|cash|groceries|46250|Corner Shop
2026-12-11|spend|bank|electricity|35500|Power office
2026-12-14|spend|cash|groceries|27000|City Market
2026-12-15|spend|cash|coffee|4000|Corner Cafe
2026-12-17|spend|cash|dining|31500|Corner Grill
2026-12-18|spend|cash|groceries|29000|City Market
2026-12-19|spend|cash|transport|33000|Fuel station
2026-12-20|spend|cash|coffee|2250|Corner Cafe
2026-12-21|spend|cash|groceries|37000|City Market
2026-12-22|pending|boots|bank|shopping|35000|Online order
2026-12-23|spend|cash|transport|9000|Work taxi|X
2026-12-24|spend|cash|dining|23000|Pizza House
2026-12-24|snap|yearend
"""

private const val EXPECTED = """
@january.date=2026-01-10
@january.balance.cash=713500,713500,713500
@january.balance.bank=2195000,2195000,2195000
@january.balance.box=1200000,1200000,1200000
@january.balance.usd=240000,240000,3480000
@january.balance.old=40000,40000,40000
@january.balance.gold=3000000,3000000,3000000
@january.balance.car=-5750000,-5750000,-5750000
@january.balance.float=436000,436000,436000
@january.networth=4878500
@january.liquid=8064500
@january.safe.there=2948500
@january.safe.income=2250000
@january.safe.bills=29486
@january.safe.goals=350000
@january.safe.funds=99167
@january.safe.spent=1092834
@january.safe.today=0
@january.safe.total=2469847
@january.safe.days=16
@january.safe.allowance=154365
@january.owed=36666
@january.income=2250000
@january.spend=1092834
@january.day.mean=64284
@january.day.median=33500
@january.day.nospend=2
@january.streak=1
@january.budget.food=330000,0,0,212500,117500
@january.budget.out=170000,0,0,123334,46666
@january.budget.treats=90000,0,0,10000,80000
@january.budget.home=75000,0,0,45000,30000
@payday.date=2026-01-25
@payday.balance.cash=493083,493083,493083
@payday.balance.bank=2150000,4250000,2150000
@payday.balance.box=1200000,1200000,1200000
@payday.balance.usd=239001,239001,3501365
@payday.balance.old=40000,40000,40000
@payday.balance.gold=3000000,3000000,3000000
@payday.balance.car=-5750000,-5750000,-5750000
@payday.balance.float=436000,436000,436000
@payday.networth=4634448
@payday.liquid=7820448
@payday.safe.there=2683083
@payday.safe.income=2250000
@payday.safe.bills=829635
@payday.safe.goals=350000
@payday.safe.funds=95000
@payday.safe.spent=2250
@payday.safe.today=2250
@payday.safe.total=1408448
@payday.safe.days=32
@payday.safe.allowance=44014
@payday.owed=18333
@payday.income=0
@payday.spend=2250
@payday.day.mean=2250
@payday.day.median=2250
@payday.day.nospend=0
@payday.streak=0
@payday.budget.food=330000,-43000,0,0,287000
@payday.budget.out=170000,24666,0,2250,192416
@payday.budget.treats=90000,0,0,0,90000
@payday.budget.home=75000,0,0,0,75000
@lastday.date=2026-03-24
@lastday.balance.cash=1126666,1126666,1126666
@lastday.balance.bank=2294500,2174500,2294500
@lastday.balance.box=1600000,1600000,1600000
@lastday.balance.usd=236903,236903,3512087
@lastday.balance.old=40000,40000,40000
@lastday.balance.gold=3000000,3000000,3000000
@lastday.balance.car=-5250000,-5250000,-5250000
@lastday.balance.float=436000,436000,436000
@lastday.networth=6323253
@lastday.liquid=8969253
@lastday.safe.there=3421166
@lastday.safe.income=2250000
@lastday.safe.bills=120000
@lastday.safe.goals=350000
@lastday.safe.funds=55000
@lastday.safe.spent=1277810
@lastday.safe.today=3500
@lastday.safe.total=2896166
@lastday.safe.days=2
@lastday.safe.allowance=1448083
@lastday.owed=0
@lastday.income=2250000
@lastday.spend=1277810
@lastday.day.mean=45636
@lastday.day.median=14000
@lastday.day.nospend=9
@lastday.streak=0
@lastday.budget.food=330000,-157000,0,279500,-106500
@lastday.budget.out=170000,107416,0,58000,219416
@lastday.budget.treats=90000,0,0,24810,65190
@lastday.budget.home=75000,0,0,77500,-2500
@lastday.budget.rides=95000,0,0,68000,27000
@april.date=2026-04-30
@april.balance.cash=1230666,1230666,1230666
@april.balance.bank=3659500,3644500,3659500
@april.balance.box=2000000,2000000,2000000
@april.balance.usd=235904,235904,3531483
@april.balance.old=40000,40000,40000
@april.balance.gold=3000000,3000000,3000000
@april.balance.car=-5000000,-5000000,-5000000
@april.balance.float=436000,436000,436000
@april.networth=8461649
@april.liquid=10857649
@april.essential=1163583
@april.runway=933
@april.runway.target=6981498
@april.runway.shortfall=0
@april.safe.there=4890166
@april.safe.income=2250000
@april.safe.bills=204955
@april.safe.goals=350000
@april.safe.funds=55556
@april.safe.spent=691500
@april.safe.today=68500
@april.safe.total=4279655
@april.safe.days=26
@april.safe.allowance=164602
@april.owed=0
@april.income=2100000
@april.spend=691500
@april.day.mean=115250
@april.day.median=13750
@april.day.nospend=2
@april.streak=0
@april.budget.food=330000,-145500,0,45500,139000
@april.budget.out=170000,273416,0,23500,419916
@april.budget.treats=90000,0,0,12500,77500
@april.budget.home=75000,0,0,45000,30000
@april.budget.rides=95000,55000,0,0,150000
@june.date=2026-06-10
@june.balance.cash=1958166,1958166,1958166
@june.balance.bank=2632500,2632500,2632500
@june.balance.box=2200000,2200000,2200000
@june.balance.usd=234905,234905,3516528
@june.balance.old=40000,40000,40000
@june.balance.gold=3000000,3000000,3000000
@june.balance.car=-4500000,-4500000,-4500000
@june.balance.float=436000,436000,436000
@june.networth=8847194
@june.liquid=10743194
@june.essential=1087417
@june.runway=988
@june.runway.target=6524502
@june.runway.shortfall=0
@june.safe.there=4590666
@june.safe.income=2250000
@june.safe.bills=34446
@june.safe.goals=350000
@june.safe.funds=64286
@june.safe.spent=1208750
@june.safe.today=0
@june.safe.total=4141934
@june.safe.days=16
@june.safe.allowance=258870
@june.owed=0
@june.income=2250000
@june.spend=1068750
@june.day.mean=62868
@june.day.median=34000
@june.day.nospend=4
@june.streak=2
@june.budget.food=330000,-100500,0,167250,62250
@june.budget.out=170000,349666,0,35000,484666
@june.budget.treats=90000,0,0,12500,77500
@june.budget.home=75000,0,0,45000,30000
@june.budget.rides=95000,82000,0,34000,143000
@july.date=2026-07-10
@july.balance.cash=2150916,2150916,2150916
@july.balance.bank=2301600,2301600,2301600
@july.balance.box=2400000,2400000,2400000
@july.balance.usd=273606,273606,4134187
@july.balance.old=40000,40000,40000
@july.balance.gold=3000000,3000000,3000000
@july.balance.car=-4250000,-4250000,-4250000
@july.balance.float=436000,436000,436000
@july.networth=9776703
@july.liquid=11422703
@july.essential=1054083
@july.runway=1084
@july.runway.target=6324498
@july.runway.shortfall=0
@july.safe.there=4452516
@july.safe.income=2250000
@july.safe.bills=34628
@july.safe.goals=350000
@july.safe.funds=66667
@july.safe.spent=1027000
@july.safe.today=28000
@july.safe.total=4001221
@july.safe.days=16
@july.safe.allowance=250076
@july.owed=0
@july.income=2250000
@july.spend=1027000
@july.day.mean=64188
@july.day.median=31250
@july.day.nospend=2
@july.streak=0
@july.budget.food=330000,-119250,0,183000,27750
@july.budget.out=170000,474416,0,89500,554916
@july.budget.treats=90000,0,0,12500,77500
@july.budget.home=75000,0,0,45000,30000
@july.budget.rides=95000,112000,0,32000,175000
@latesalary.date=2026-09-26
@latesalary.balance.cash=2241166,2241166,2241166
@latesalary.balance.bank=2399600,4499600,2399600
@latesalary.balance.box=3000000,3000000,3000000
@latesalary.balance.usd=264710,264710,3979915
@latesalary.balance.old=40000,40000,40000
@latesalary.balance.gold=3250000,3250000,3250000
@latesalary.balance.car=-3750000,-3750000,-3750000
@latesalary.balance.float=436000,436000,436000
@latesalary.networth=11160681
@latesalary.liquid=12056681
@latesalary.essential=1150745
@latesalary.runway=1048
@latesalary.runway.target=6904470
@latesalary.runway.shortfall=0
@latesalary.safe.there=4640766
@latesalary.safe.income=2250000
@latesalary.safe.bills=757030
@latesalary.safe.goals=200000
@latesalary.safe.funds=62500
@latesalary.safe.spent=66000
@latesalary.safe.today=15000
@latesalary.safe.total=3621236
@latesalary.safe.days=30
@latesalary.safe.allowance=120707
@latesalary.owed=0
@latesalary.income=0
@latesalary.spend=66000
@latesalary.day.mean=33000
@latesalary.day.median=33000
@latesalary.day.nospend=0
@latesalary.streak=0
@latesalary.budget.food=330000,-116000,0,51000,163000
@latesalary.budget.out=170000,617166,0,0,787166
@latesalary.budget.treats=90000,0,0,0,90000
@latesalary.budget.home=75000,0,0,0,75000
@latesalary.budget.rides=95000,195000,0,0,290000
@latesalary.budget.all=1650000,0,0,66000,1584000
@broke.date=2026-11-12
@broke.balance.cash=2935916,2935916,2935916
@broke.balance.bank=1821100,1821100,1821100
@broke.balance.box=3200000,3200000,3200000
@broke.balance.usd=263411,263411,4009115
@broke.balance.old=40000,40000,40000
@broke.balance.gold=3250000,3250000,3250000
@broke.balance.car=-3250000,-3250000,-3250000
@broke.balance.float=436000,436000,436000
@broke.networth=12006131
@broke.liquid=12402131
@broke.essential=1164245
@broke.runway=1065
@broke.runway.target=6985470
@broke.runway.shortfall=0
@broke.safe.there=4757016
@broke.safe.income=2250000
@broke.safe.bills=34771
@broke.safe.goals=200000
@broke.safe.funds=100000
@broke.safe.spent=2191750
@broke.safe.today=0
@broke.safe.total=4422245
@broke.safe.days=14
@broke.safe.allowance=315874
@broke.owed=0
@broke.income=2250000
@broke.spend=2191750
@broke.day.mean=115355
@broke.day.median=31500
@broke.day.nospend=4
@broke.streak=1
@broke.budget.food=330000,-174750,0,188750,-33500
@broke.budget.out=170000,727416,0,57000,840416
@broke.budget.treats=90000,0,0,12500,77500
@broke.budget.home=75000,0,0,76500,-1500
@broke.budget.rides=95000,215000,0,1192000,-882000
@broke.budget.all=1650000,0,0,2191750,-541750
@yearend.date=2026-12-24
@yearend.balance.cash=2967916,2967916,2967916
@yearend.balance.bank=2053100,2018100,2053100
@yearend.balance.box=3400000,3400000,3400000
@yearend.balance.usd=260813,260813,3969574
@yearend.balance.old=40000,40000,40000
@yearend.balance.gold=3250000,3250000,3250000
@yearend.balance.car=-3000000,-3000000,-3000000
@yearend.balance.float=436000,436000,436000
@yearend.networth=12680590
@yearend.liquid=12826590
@yearend.essential=1464833
@yearend.runway=876
@yearend.runway.target=8788998
@yearend.runway.shortfall=0
@yearend.safe.there=5021016
@yearend.safe.income=2250000
@yearend.safe.bills=35000
@yearend.safe.goals=200000
@yearend.safe.funds=150000
@yearend.safe.spent=1293771
@yearend.safe.today=23000
@yearend.safe.total=4636016
@yearend.safe.days=2
@yearend.safe.allowance=2318008
@yearend.owed=0
@yearend.income=2250000
@yearend.spend=1293771
@yearend.day.mean=43126
@yearend.day.median=13750
@yearend.day.nospend=12
@yearend.streak=0
@yearend.budget.food=330000,-193000,0,284250,-147250
@yearend.budget.out=170000,801916,0,78750,893166
@yearend.budget.treats=90000,0,0,107271,-17271
@yearend.budget.home=75000,0,0,80500,-5500
@yearend.budget.rides=95000,-922000,0,63000,-890000
@yearend.budget.all=1650000,0,0,1293771,356229
#2025-12-25.income=2250000
#2025-12-25.spend=1388820
#2025-12-25.savingsrate=4272
#2025-12-25.bucket.NEEDS=1100000,4889,1125000
#2025-12-25.bucket.WANTS=188820,839,675000
#2025-12-25.bucket.SAVINGS=100000,444,450000
#2025-12-25.category.debt=100000,0,-
#2025-12-25.category.dining=145334,0,-
#2025-12-25.category.fun=24486,0,-
#2025-12-25.category.groceries=373000,0,-
#2025-12-25.category.household=30000,0,-
#2025-12-25.category.rent=550000,0,-
#2025-12-25.category.shopping=19000,0,-
#2025-12-25.category.transport=76000,0,-
#2025-12-25.category.utilities=71000,0,-
#2025-12-25.merchant.1=rent,550000,1,550000
#2025-12-25.merchant.2=City Market,234500,6,39083
#2025-12-25.merchant.3=Corner Shop,138500,3,46167
#2025-12-25.merchant.4=family loan,100000,1,100000
#2025-12-25.merchant.5=Fuel station,76000,2,38000
#2025-12-25.day.mean=44801
#2025-12-25.day.median=28000
#2025-12-25.day.nospend=6
#2025-12-25.budget.food=330000,0,0,373000,-43000
#2025-12-25.budget.out=170000,0,0,145334,24666
#2025-12-25.budget.treats=90000,0,0,43486,46514
#2025-12-25.budget.home=75000,0,0,71000,4000
#2026-01-25.income=2250000
#2026-01-25.spend=1598635
#2026-01-25.savingsrate=3339
#2026-01-25.income.change=0
#2026-01-25.spend.change=1511
#2026-01-25.bucket.NEEDS=1270750,5648,1125000
#2026-01-25.bucket.WANTS=227885,1013,675000
#2026-01-25.bucket.SAVINGS=100000,444,450000
#2026-01-25.category.debt=100000,100000,0
#2026-01-25.category.dining=87250,145334,-3997
#2026-01-25.category.fun=24635,24486,61
#2026-01-25.category.gifts=71000,0,-
#2026-01-25.category.groceries=444000,373000,1903
#2026-01-25.category.household=48750,30000,6250
#2026-01-25.category.rent=550000,550000,0
#2026-01-25.category.shopping=45000,19000,13684
#2026-01-25.category.transport=153000,76000,10132
#2026-01-25.category.utilities=75000,71000,563
#2026-01-25.merchant.1=rent,550000,1,550000
#2026-01-25.merchant.2=Corner Shop,246500,6,41083
#2026-01-25.merchant.3=City Market,136000,3,45333
#2026-01-25.merchant.4=family loan,100000,1,100000
#2026-01-25.merchant.5=Hypermarket,86250,1,86250
#2026-01-25.day.mean=51569
#2026-01-25.day.median=31000
#2026-01-25.day.nospend=3
#2026-01-25.budget.food=330000,-43000,0,444000,-157000
#2026-01-25.budget.out=170000,24666,0,87250,107416
#2026-01-25.budget.treats=90000,0,0,69635,20365
#2026-01-25.budget.home=75000,0,0,75000,0
#2026-02-25.income=2250000
#2026-02-25.spend=1397810
#2026-02-25.savingsrate=4232
#2026-02-25.income.change=0
#2026-02-25.spend.change=-1256
#2026-02-25.bucket.NEEDS=1125000,5000,1125000
#2026-02-25.bucket.WANTS=172810,768,675000
#2026-02-25.bucket.SAVINGS=100000,444,450000
#2026-02-25.category.debt=100000,100000,0
#2026-02-25.category.dining=58000,87250,-3352
#2026-02-25.category.fun=24810,24635,71
#2026-02-25.category.gifts=90000,71000,2676
#2026-02-25.category.groceries=279500,444000,-3705
#2026-02-25.category.health=120000,0,-
#2026-02-25.category.household=30000,48750,-3846
#2026-02-25.category.rent=550000,550000,0
#2026-02-25.category.transport=68000,153000,-5556
#2026-02-25.category.utilities=77500,75000,333
#2026-02-25.merchant.1=rent,550000,1,550000
#2026-02-25.merchant.2=City Market,179750,5,35950
#2026-02-25.merchant.3=Dentist,120000,1,120000
#2026-02-25.merchant.4=family loan,100000,1,100000
#2026-02-25.merchant.5=Corner Shop,99750,3,33250
#2026-02-25.day.mean=49922
#2026-02-25.day.median=16905
#2026-02-25.day.nospend=8
#2026-02-25.budget.food=330000,-157000,0,279500,-106500
#2026-02-25.budget.out=170000,107416,0,58000,219416
#2026-02-25.budget.treats=90000,0,0,24810,65190
#2026-02-25.budget.home=75000,0,0,77500,-2500
#2026-02-25.budget.rides=95000,0,0,68000,27000
#2026-03-25.income=2295000
#2026-03-25.spend=1434310
#2026-03-25.savingsrate=4186
#2026-03-25.income.change=200
#2026-03-25.spend.change=261
#2026-03-25.bucket.NEEDS=1094500,4769,1147500
#2026-03-25.bucket.WANTS=239810,1045,688500
#2026-03-25.bucket.SAVINGS=100000,436,459000
#2026-03-25.category.debt=100000,100000,0
#2026-03-25.category.dining=96000,58000,6552
#2026-03-25.category.fun=24810,24810,0
#2026-03-25.category.groceries=369000,279500,3202
#2026-03-25.category.household=30000,30000,0
#2026-03-25.category.rent=550000,550000,0
#2026-03-25.category.shopping=119000,0,-
#2026-03-25.category.transport=67000,68000,-147
#2026-03-25.category.utilities=78500,77500,129
#2026-03-25.merchant.1=rent,550000,1,550000
#2026-03-25.merchant.2=Corner Shop,189500,4,47375
#2026-03-25.merchant.3=City Market,179500,5,35900
#2026-03-25.merchant.4=family loan,100000,1,100000
#2026-03-25.merchant.5=Online order,78000,1,78000
#2026-03-25.day.mean=46268
#2026-03-25.day.median=25000
#2026-03-25.day.nospend=6
#2026-03-25.budget.food=330000,-106500,0,369000,-145500
#2026-03-25.budget.out=170000,219416,-20000,96000,273416
#2026-03-25.budget.treats=90000,0,0,143810,-53810
#2026-03-25.budget.home=75000,0,0,78500,-3500
#2026-03-25.budget.rides=95000,27000,0,67000,55000
#2026-04-25.income=2250000
#2026-04-25.spend=1428705
#2026-04-25.savingsrate=4095
#2026-04-25.income.change=-196
#2026-04-25.spend.change=-39
#2026-04-25.bucket.NEEDS=1027500,4567,1125000
#2026-04-25.bucket.WANTS=301205,1339,675000
#2026-04-25.bucket.SAVINGS=100000,444,450000
#2026-04-25.category.debt=100000,100000,0
#2026-04-25.category.dining=93750,96000,-234
#2026-04-25.category.fun=27455,24810,1066
#2026-04-25.category.groceries=285000,369000,-2276
#2026-04-25.category.household=45000,30000,5000
#2026-04-25.category.rent=550000,550000,0
#2026-04-25.category.shopping=120000,119000,84
#2026-04-25.category.transport=68000,67000,149
#2026-04-25.category.utilities=79500,78500,127
#2026-04-25.category.worktrip=60000,0,-
#2026-04-25.merchant.1=rent,550000,1,550000
#2026-04-25.merchant.2=City Market,201750,5,40350
#2026-04-25.merchant.3=family loan,100000,1,100000
#2026-04-25.merchant.4=Corner Shop,83250,3,27750
#2026-04-25.merchant.5=Fuel station,68000,2,34000
#2026-04-25.day.mean=47624
#2026-04-25.day.median=25125
#2026-04-25.day.nospend=8
#2026-04-25.budget.food=330000,-145500,0,285000,-100500
#2026-04-25.budget.out=170000,273416,0,93750,349666
#2026-04-25.budget.treats=90000,0,0,147455,-57455
#2026-04-25.budget.home=75000,0,0,79500,-4500
#2026-04-25.budget.rides=95000,55000,0,68000,82000
#2026-05-25.income=2250000
#2026-05-25.spend=1394946
#2026-05-25.savingsrate=4245
#2026-05-25.income.change=0
#2026-05-25.spend.change=-236
#2026-05-25.bucket.NEEDS=1062750,4723,1125000
#2026-05-25.bucket.WANTS=232196,1032,675000
#2026-05-25.bucket.SAVINGS=100000,444,450000
#2026-05-25.category.debt=100000,100000,0
#2026-05-25.category.dining=45250,93750,-5173
#2026-05-25.category.fun=31946,27455,1636
#2026-05-25.category.groceries=348750,285000,2237
#2026-05-25.category.household=30000,45000,-3333
#2026-05-25.category.rent=550000,550000,0
#2026-05-25.category.shopping=45000,120000,-6250
#2026-05-25.category.transport=65000,68000,-441
#2026-05-25.category.utilities=69000,79500,-1321
#2026-05-25.category.worktrip=110000,60000,8333
#2026-05-25.merchant.1=rent,550000,1,550000
#2026-05-25.merchant.2=City Market,229000,6,38167
#2026-05-25.merchant.3=Corner Shop,119750,3,39917
#2026-05-25.merchant.4=Work trip,110000,1,110000
#2026-05-25.merchant.5=family loan,100000,1,100000
#2026-05-25.day.mean=44998
#2026-05-25.day.median=25500
#2026-05-25.day.nospend=8
#2026-05-25.budget.food=330000,-100500,0,348750,-119250
#2026-05-25.budget.out=170000,349666,0,45250,474416
#2026-05-25.budget.treats=90000,0,0,76946,13054
#2026-05-25.budget.home=75000,0,0,69000,6000
#2026-05-25.budget.rides=95000,82000,0,65000,112000
#2026-06-25.income=2250000
#2026-06-25.spend=1336628
#2026-06-25.savingsrate=4504
#2026-06-25.income.change=0
#2026-06-25.spend.change=-418
#2026-06-25.bucket.NEEDS=1021500,4540,1125000
#2026-06-25.bucket.WANTS=215128,956,675000
#2026-06-25.bucket.SAVINGS=100000,444,450000
#2026-06-25.category.debt=100000,100000,0
#2026-06-25.category.dining=146000,45250,22265
#2026-06-25.category.fun=32128,31946,57
#2026-06-25.category.groceries=314500,348750,-982
#2026-06-25.category.household=30000,30000,0
#2026-06-25.category.rent=550000,550000,0
#2026-06-25.category.shopping=37000,45000,-1778
#2026-06-25.category.transport=64000,65000,-154
#2026-06-25.category.utilities=63000,69000,-870
#2026-06-25.merchant.1=rent,550000,1,550000
#2026-06-25.merchant.2=City Market,233500,7,33357
#2026-06-25.merchant.3=Corner Grill,113000,4,28250
#2026-06-25.merchant.4=family loan,100000,1,100000
#2026-06-25.merchant.5=Corner Shop,81000,2,40500
#2026-06-25.day.mean=44554
#2026-06-25.day.median=26875
#2026-06-25.day.nospend=5
#2026-06-25.budget.food=330000,-119250,0,314500,-103750
#2026-06-25.budget.out=170000,474416,0,146000,498416
#2026-06-25.budget.treats=90000,0,0,69128,20872
#2026-06-25.budget.home=75000,0,0,63000,12000
#2026-06-25.budget.rides=95000,112000,0,64000,143000
#2026-07-25.income=2250000
#2026-07-25.spend=1639413
#2026-07-25.savingsrate=3158
#2026-07-25.income.change=0
#2026-07-25.spend.change=2265
#2026-07-25.bucket.NEEDS=1322235,5877,1125000
#2026-07-25.bucket.WANTS=217178,965,675000
#2026-07-25.bucket.SAVINGS=100000,444,450000
#2026-07-25.category.debt=100000,100000,0
#2026-07-25.category.dining=89500,146000,-3870
#2026-07-25.category.fun=32128,32128,0
#2026-07-25.category.groceries=371500,314500,1812
#2026-07-25.category.health=185000,0,-
#2026-07-25.category.household=60235,30000,10078
#2026-07-25.category.none=17250,0,-
#2026-07-25.category.rent=550000,550000,0
#2026-07-25.category.shopping=78300,37000,11162
#2026-07-25.category.transport=74000,64000,1562
#2026-07-25.category.utilities=81500,63000,2937
#2026-07-25.merchant.1=rent,550000,1,550000
#2026-07-25.merchant.2=City Market,297000,7,42429
#2026-07-25.merchant.3=Clinic,185000,1,185000
#2026-07-25.merchant.4=family loan,100000,1,100000
#2026-07-25.merchant.5=Hypermarket,75535,1,75535
#2026-07-25.day.mean=52884
#2026-07-25.day.median=31000
#2026-07-25.day.nospend=6
#2026-07-25.budget.food=330000,-103750,0,371500,-145250
#2026-07-25.budget.out=170000,498416,0,89500,578916
#2026-07-25.budget.treats=90000,0,0,110428,-20428
#2026-07-25.budget.home=75000,0,0,81500,-6500
#2026-07-25.budget.rides=95000,143000,0,74000,164000
#2026-07-25.budget.all=1650000,0,0,1639413,10587
#2026-08-25.income=2250000
#2026-08-25.spend=1331030
#2026-08-25.savingsrate=4529
#2026-08-25.income.change=0
#2026-08-25.spend.change=-1881
#2026-08-25.bucket.NEEDS=1027250,4566,1125000
#2026-08-25.bucket.WANTS=203780,906,675000
#2026-08-25.bucket.SAVINGS=100000,444,450000
#2026-08-25.category.debt=100000,100000,0
#2026-08-25.category.dining=131750,89500,4721
#2026-08-25.category.fun=32030,32128,-31
#2026-08-25.category.groceries=300750,371500,-1904
#2026-08-25.category.household=30000,60235,-5020
#2026-08-25.category.rent=550000,550000,0
#2026-08-25.category.shopping=40000,78300,-4891
#2026-08-25.category.transport=64000,74000,-1351
#2026-08-25.category.utilities=82500,81500,123
#2026-08-25.merchant.1=rent,550000,1,550000
#2026-08-25.merchant.2=City Market,275000,7,39286
#2026-08-25.merchant.3=family loan,100000,1,100000
#2026-08-25.merchant.4=Kebab Corner,75500,3,25167
#2026-08-25.merchant.5=Fuel station,64000,2,32000
#2026-08-25.day.mean=42936
#2026-08-25.day.median=21530
#2026-08-25.day.nospend=8
#2026-08-25.budget.food=330000,-145250,0,300750,-116000
#2026-08-25.budget.out=170000,578916,0,131750,617166
#2026-08-25.budget.treats=90000,0,0,72030,17970
#2026-08-25.budget.home=75000,0,0,82500,-7500
#2026-08-25.budget.rides=95000,164000,0,64000,195000
#2026-08-25.budget.all=1650000,0,0,1331030,318970
#2026-09-25.income=2250000
#2026-09-25.spend=1577530
#2026-09-25.savingsrate=3433
#2026-09-25.income.change=0
#2026-09-25.spend.change=1852
#2026-09-25.bucket.NEEDS=1148750,5106,1125000
#2026-09-25.bucket.WANTS=328780,1461,675000
#2026-09-25.bucket.SAVINGS=100000,444,450000
#2026-09-25.category.debt=100000,100000,0
#2026-09-25.category.dining=59750,131750,-5465
#2026-09-25.category.fun=32030,32030,0
#2026-09-25.category.groceries=388750,300750,2926
#2026-09-25.category.household=45000,30000,5000
#2026-09-25.category.rent=550000,550000,0
#2026-09-25.category.shopping=237000,40000,49250
#2026-09-25.category.transport=75000,64000,1719
#2026-09-25.category.utilities=90000,82500,909
#2026-09-25.merchant.1=rent,550000,1,550000
#2026-09-25.merchant.2=City Market,212500,5,42500
#2026-09-25.merchant.3=Winter clothes,210000,1,210000
#2026-09-25.merchant.4=Corner Shop,176250,4,44062
#2026-09-25.merchant.5=family loan,100000,1,100000
#2026-09-25.day.mean=52584
#2026-09-25.day.median=27500
#2026-09-25.day.nospend=8
#2026-09-25.budget.food=330000,-116000,0,388750,-174750
#2026-09-25.budget.out=170000,617166,0,59750,727416
#2026-09-25.budget.treats=90000,0,0,269030,-179030
#2026-09-25.budget.home=75000,0,0,90000,-15000
#2026-09-25.budget.rides=95000,195000,0,75000,215000
#2026-09-25.budget.all=1650000,0,0,1577530,72470
#2026-10-25.income=2250000
#2026-10-25.spend=2464521
#2026-10-25.savingsrate=-509
#2026-10-25.income.change=0
#2026-10-25.spend.change=5623
#2026-10-25.bucket.NEEDS=2236750,9941,1125000
#2026-10-25.bucket.WANTS=127771,568,675000
#2026-10-25.bucket.SAVINGS=100000,444,450000
#2026-10-25.category.debt=100000,100000,0
#2026-10-25.category.dining=95500,59750,5983
#2026-10-25.category.fun=32271,32030,75
#2026-10-25.category.groceries=348250,388750,-1042
#2026-10-25.category.household=30000,45000,-3333
#2026-10-25.category.rent=550000,550000,0
#2026-10-25.category.transport=1232000,75000,154267
#2026-10-25.category.utilities=76500,90000,-1500
#2026-10-25.merchant.1=Garage,1150000,1,1150000
#2026-10-25.merchant.2=rent,550000,1,550000
#2026-10-25.merchant.3=City Market,196250,5,39250
#2026-10-25.merchant.4=Corner Shop,152000,4,38000
#2026-10-25.merchant.5=family loan,100000,1,100000
#2026-10-25.day.mean=79501
#2026-10-25.day.median=27500
#2026-10-25.day.nospend=7
#2026-10-25.budget.food=330000,-174750,0,348250,-193000
#2026-10-25.budget.out=170000,727416,0,95500,801916
#2026-10-25.budget.treats=90000,0,0,32271,57729
#2026-10-25.budget.home=75000,0,0,76500,-1500
#2026-10-25.budget.rides=95000,215000,0,1232000,-922000
#2026-10-25.budget.all=1650000,0,0,2464521,-814521
#2026-11-25.income=2250000
#2026-11-25.spend=1293771
#2026-11-25.savingsrate=4694
#2026-11-25.income.change=0
#2026-11-25.spend.change=-4750
#2026-11-25.bucket.NEEDS=1007750,4479,1125000
#2026-11-25.bucket.WANTS=186021,827,675000
#2026-11-25.bucket.SAVINGS=100000,444,450000
#2026-11-25.category.debt=100000,100000,0
#2026-11-25.category.dining=78750,95500,-1754
#2026-11-25.category.fun=107271,32271,23241
#2026-11-25.category.groceries=284250,348250,-1838
#2026-11-25.category.household=30000,30000,0
#2026-11-25.category.rent=550000,550000,0
#2026-11-25.category.transport=63000,1232000,-9489
#2026-11-25.category.utilities=80500,76500,523
#2026-11-25.merchant.1=rent,550000,1,550000
#2026-11-25.merchant.2=Corner Shop,165500,4,41375
#2026-11-25.merchant.3=City Market,118750,4,29688
#2026-11-25.merchant.4=family loan,100000,1,100000
#2026-11-25.merchant.5=Concert,75000,1,75000
#2026-11-25.day.mean=43126
#2026-11-25.day.median=13750
#2026-11-25.day.nospend=12
#2026-11-25.budget.food=330000,-193000,0,284250,-147250
#2026-11-25.budget.out=170000,801916,0,78750,893166
#2026-11-25.budget.treats=90000,0,0,107271,-17271
#2026-11-25.budget.home=75000,0,0,80500,-5500
#2026-11-25.budget.rides=95000,-922000,0,63000,-890000
#2026-11-25.budget.all=1650000,0,0,1293771,356229
year.income=27045000
year.spend=18286119
year.savingsrate=3682
year.category.debt=1200000
year.category.dining=1126834
year.category.fun=426000
year.category.gifts=161000
year.category.groceries=4107250
year.category.health=305000
year.category.household=438985
year.category.none=17250
year.category.rent=6600000
year.category.shopping=740300
year.category.transport=2069000
year.category.utilities=924500
year.category.worktrip=170000
debt.snowball=17,725077
debt.snowball.family=6
debt.snowball.car=17
debt.avalanche=17,668054
debt.avalanche.family=15
debt.avalanche.car=17
debt.extra=150000
"""
