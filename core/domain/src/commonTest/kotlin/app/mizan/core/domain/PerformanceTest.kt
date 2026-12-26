package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Period
import app.mizan.core.math.RangeKind
import app.mizan.core.math.Recurrence
import app.mizan.core.math.RolloverMode
import app.mizan.core.math.StatsMath
import app.mizan.core.math.TimeRanges
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/** A made-up ledger with the same content for the same seed, newest entry first like the database returns it. */
internal class SampleLedger(seed: Int, count: Int, private val days: Int, val today: CalendarDate = CalendarDate.of(2026, 12, 20)) {
    private val random = Random(seed)
    val cycle: BudgetCycle = BudgetCycle.Monthly(25)
    val period: Period = cycle.periodContaining(today)
    val accounts = List(15) { i -> Account(i + 1L, "Account $i", AccountType.entries[i % 5], if (i % 5 == 4) "USD" else "IQD", includeInStats = i != 13, includeInSafeToSpend = i != 12, includeInNetWorth = i != 11) }

    /** 24 main expense categories, 12 subcategories and 4 kinds of income. */
    val categories = List(40) { i ->
        val income = i >= 36
        Category(
            i + 1L, if (i in 24..35) i - 23L else null, "Category $i", if (income) CategoryKind.INCOME else CategoryKind.EXPENSE,
            Bucket.entries[i % 3], includeInStats = i != 23, includeInSafeToSpend = i != 22,
        )
    }
    private val payees = List(800) { i -> (if (i % 7 == 0) " Shop $i " else "Shop $i").let { if (i % 11 == 0) it.uppercase() else it } }
    private var nextId = 1L

    private fun entry(date: CalendarDate, type: TxType, amount: Long, category: Long?, payee: String, splits: List<TxSplit> = emptyList(), account: Long = 1L + random.nextInt(accounts.size)) = Transaction(
        nextId++, type, account, amount, accounts[(account - 1).toInt()].currency, date, date.epochDay * 86_400_000L + random.nextLong(86_400_000L), category, payee,
        status = if (random.nextInt(100) == 0) TxStatus.PENDING else TxStatus.CLEARED, baseAmount = if (account % 5 == 0L) amount * 13 / 10 else amount, splits = splits, excludeFromStats = random.nextInt(200) == 0,
    )

    private fun randomEntry(): Transaction {
        // A few entries are dated ahead, as scheduled ones are.
        val date = today.plusDays(5 - random.nextInt(days))
        val amount = 1L + random.nextLong(200_000)
        val spendingCategory = if (random.nextInt(30) == 0) null else 1L + random.nextInt(37)
        return when (random.nextInt(100)) {
            in 0..3 -> entry(date, TxType.TRANSFER, if (random.nextBoolean()) amount else -amount, null, "")
            4 -> entry(date, TxType.ADJUSTMENT, amount, null, "")
            in 5..9 -> entry(date, TxType.INCOME, amount * 20, 37L + random.nextInt(4), "Employer")
            in 10..12 -> List(1 + random.nextInt(4)) { TxSplit(categoryId = 1L + random.nextInt(36), amount = 1L + random.nextLong(50_000), excluded = random.nextInt(4) == 0) }.let { s ->
                entry(date, TxType.EXPENSE, -s.sumOf { it.amount }, s[0].categoryId, payees.random(random), s)
            }
            else -> entry(date, TxType.EXPENSE, -amount, spendingCategory, if (random.nextInt(10) == 0) "" else payees.random(random))
        }
    }

    private val subscriptions = List(minOf(20, count / 40)) { i ->
        List(minOf(days, 700) / 30) { back -> entry(today.withDayClamped(1).plusMonths(-back).plusDays(i % 19), TxType.EXPENSE, if (back == 0 && i % 3 == 0) -12_000L else -10_000L, 5L, "Service $i") }
    }.flatten()

    val transactions: List<Transaction> = (List(count - subscriptions.size) { randomEntry() } + subscriptions)
        .sortedWith(compareByDescending<Transaction> { it.date }.thenByDescending { it.utcMillis }.thenByDescending { it.id })

    val budgets = List(20) { i ->
        Budget(i + 1L, "Budget $i", if (i == 0) emptyList() else listOf(i.toLong(), i + 1L), 1_000_000L * (i + 1), RolloverMode.entries[i % 3], today.plusDays(-minOf(days, 900)))
    }
    val recurring = List(25) { i ->
        RecurringItem(i + 1L, "Service $i", if (i == 0) TxType.INCOME else TxType.EXPENSE, 10_000L, 1, recurrence = Recurrence(Frequency.MONTHLY, 1, today.plusDays(i - 20)), nextDate = today.plusDays(i - 5))
    }
    val goals = List(6) { i -> Goal(i + 1L, "Goal $i", GoalKind.entries[i % 3], 5_000_000L, 100_000L, 50_000L) }

    fun context(a: Analytics, order: List<Transaction> = transactions) = FinanceContext(
        today, period, cycle, "IQD", a, order, accounts.map { AccountBalance(it, 1_000_000L, 1_000_000L, 1_000_000L) },
        budgets.map { BudgetPlanner.view(it, a, cycle, period, today) }, goals, emptyList(), recurring,
        SafeToSpendPlanner.compute(a, accounts, recurring, goals, period, today), categories,
    )
}

/** Ten years of history. The limits only catch a bad algorithm; a slow machine stays far below them. */
class PerformanceTest {
    private val ledger = SampleLedger(seed = 42, count = 50_000, days = 3_650)
    private val copilot = Copilot(KnowledgeBase(emptyList()))

    private val slow = ArrayList<String>()

    private fun <T> check(name: String, limit: Duration, work: () -> T): T {
        val first: T
        val cold = measureTime { first = work() }
        // The best of a few runs is the one least disturbed by whatever else the machine is doing.
        val best = List(5) { measureTime { work() } }.min()
        println("${name.padEnd(34)} first ${cold.inWholeMicroseconds.toString().padStart(8)} us   best ${best.inWholeMicroseconds.toString().padStart(8)} us")
        if (best > limit) slow += "$name took $best, the limit is $limit"
        return first
    }

    /** The same calls as the Insights screen makes for one range. */
    private fun report(a: Analytics, period: Period, previous: Period): Int {
        val today = ledger.today
        val perDay = a.perDay(period)
        val elapsed = period.dates().filter { it <= today }.map { perDay[it] ?: 0L }
        return listOf(
            a.income(period), a.spend(period), a.income(previous), a.spend(previous), a.savingsRateBps(period), a.savingsRateBps(previous),
            a.byCategory(period, previous), a.merchants(period), StatsMath.cumulative(perDay, period, today), a.byWeekday(period),
            a.byTimeOfDay(period, 10_800_000L), a.byBucket(period), a.sankey(period), StatsMath.mean(elapsed), StatsMath.median(elapsed),
        ).hashCode()
    }

    @Test
    fun tenYearsOfHistoryStayFast() {
        val today = ledger.today
        val a = check("build analytics", 500.milliseconds) { Analytics(ledger.accounts, ledger.categories, ledger.transactions) }
        val c = check("budgets and safe to spend", 200.milliseconds) { ledger.context(a) }
        check("spend in one period x100", 50.milliseconds) { repeat(100) { a.spend(ledger.period) } }
        check("calendar month", 10.milliseconds) { a.perDay(ledger.period).size + a.incomePerDay(ledger.period).size }
        check("report for a month", 50.milliseconds) { report(a, ledger.period, ledger.cycle.previous(ledger.period)) }
        check("report for a year", 300.milliseconds) { TimeRanges.resolve(RangeKind.YEAR, today, ledger.cycle).let { report(a, it, TimeRanges.previous(RangeKind.YEAR, it, ledger.cycle)) } }
        check("report for all time", 1_000.milliseconds) { TimeRanges.resolve(RangeKind.ALL, today, ledger.cycle, earliest = a.earliest).let { report(a, it, TimeRanges.previous(RangeKind.ALL, it, ledger.cycle)) } }
        check("twelve months", 50.milliseconds) { a.months(today, 12) }
        check("find subscriptions", 300.milliseconds) { AnomalyDetector.detectSubscriptions(ledger.transactions, today) }
        check("look for anomalies", 400.milliseconds) { AnomalyDetector.scan(a, ledger.transactions, ledger.period, ledger.cycle, today, ledger.recurring) }
        check("monthly narrative", 50.milliseconds) { copilot.monthlyNarrative(c, ledger.cycle.previous(ledger.period)) }
        check("plan budgets", 50.milliseconds) { copilot.budgetPlan(c) }
        check("forecast", 50.milliseconds) { c.forecast(90) }
        check("streak", 10.milliseconds) { StatsMath.noSpendStreak(a.perDay(Period(minOf(a.earliest!!, today), today)).keys, today, a.earliest!!) }
        assertTrue(slow.isEmpty(), slow.joinToString("\n"))
    }
}
