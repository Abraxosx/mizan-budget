package app.mizan.core.math

enum class Bucket { NEEDS, WANTS, SAVINGS }

data class BucketResult(val bucket: Bucket, val targetBps: Long, val target: Long, val actual: Long, val actualBps: Long) {
    /** Positive when there is room left, negative when the bucket is over its share. */
    val gap: Long get() = target - actual
}

object FiftyThirtyTwenty {
    val DEFAULT = mapOf(Bucket.NEEDS to 5_000L, Bucket.WANTS to 3_000L, Bucket.SAVINGS to 2_000L)

    fun evaluate(income: Long, actual: Map<Bucket, Long>, shares: Map<Bucket, Long> = DEFAULT): List<BucketResult> {
        val weights = Bucket.entries.map { shares[it] ?: 0L }
        require(weights.sum() == MoneyMath.BPS) { "shares must add up to 100 %" }
        val targets = MoneyMath.splitByWeights(maxOf(0L, income), weights)
        return Bucket.entries.mapIndexed { i, b ->
            val a = actual[b] ?: 0L
            BucketResult(b, weights[i], targets[i], a, MoneyMath.ratioBps(a, income) ?: 0L)
        }
    }

    /** Scales each category's recent average so that every bucket meets its share of income. */
    fun suggestLimits(
        income: Long,
        categoryAverages: Map<Long, Pair<Bucket, Long>>,
        shares: Map<Bucket, Long> = DEFAULT,
    ): Map<Long, Long> {
        val targets = evaluate(income, emptyMap(), shares).associate { it.bucket to it.target }
        val out = LinkedHashMap<Long, Long>()
        for (b in listOf(Bucket.NEEDS, Bucket.WANTS)) {
            val group = categoryAverages.filterValues { it.first == b && it.second > 0 }
            if (group.isEmpty()) continue
            val ids = group.keys.toList()
            val total = MoneyMath.sum(ids.map { group.getValue(it).second })
            val target = targets.getValue(b)
            // Spending already below the share stays as it is; only overspending is scaled down.
            val limits = if (total <= target) ids.map { group.getValue(it).second }
            else MoneyMath.splitByWeights(target, ids.map { group.getValue(it).second })
            ids.forEachIndexed { i, id -> out[id] = limits[i] }
        }
        return out
    }
}

object ZeroBased {
    /** Zero when every unit of income has a job. Negative means more was assigned than earned. */
    fun unassigned(income: Long, assignments: Iterable<Long>): Long = LedgerMath.remainingToAllocate(income, assignments)
}

object PayYourselfFirst {
    /** Income left to budget after savings are reserved up front. */
    fun spendable(income: Long, savingsBps: Long): Pair<Long, Long> {
        val reserve = MoneyMath.percentOf(maxOf(0L, income), savingsBps)
        return reserve to MoneyMath.sub(income, reserve)
    }
}

data class Runway(val liquid: Long, val monthlyEssential: Long, val centiMonths: Long, val target: Long, val shortfall: Long)

object EmergencyFund {
    /** Uses essential spending only. [centiMonths][Runway.centiMonths] = 350 means 3.5 months. */
    fun runway(liquid: Long, monthlyEssential: Long, targetMonths: Int): Runway {
        val target = MoneyMath.mulDiv(monthlyEssential, targetMonths.toLong(), 1)
        val months = if (monthlyEssential <= 0 || liquid <= 0) 0L else MoneyMath.mulDiv(liquid, 100, monthlyEssential)
        return Runway(liquid, monthlyEssential, months, target, maxOf(0L, target - maxOf(0L, liquid)))
    }
}

object SinkingFunds {
    /** Monthly set-aside, rounded up so the target is reached on time. */
    fun monthly(target: Long, saved: Long, today: CalendarDate, due: CalendarDate): Long {
        val left = target - saved
        if (left <= 0) return 0L
        val months = maxOf(1, (due.year - today.year) * 12 + (due.month - today.month))
        return (left + months - 1) / months
    }
}

object Goals {
    /** Date on which a goal completes at the given monthly pace, or null when it never does. */
    fun eta(target: Long, saved: Long, monthly: Long, today: CalendarDate): CalendarDate? {
        val left = target - saved
        if (left <= 0) return today
        if (monthly <= 0) return null
        val months = (left + monthly - 1) / monthly
        return if (months > 1_200) null else today.plusMonths(months.toInt())
    }
}

data class DebtInput(val id: Long, val name: String, val balance: Long, val aprBps: Long, val minimum: Long)
enum class PayoffStrategy { SNOWBALL, AVALANCHE }

data class PayoffPlan(
    val strategy: PayoffStrategy,
    /** Month number (1 = this month) in which each debt is cleared, in payoff order. */
    val payoffMonths: List<Pair<Long, Int>>,
    val months: Int,
    val totalInterest: Long,
    val totalPaid: Long,
    /** Total owed after each month, starting with today's balance. */
    val balances: List<Long>,
)

object DebtMath {
    private const val MAX_MONTHS = 1_200

    fun monthlyInterest(balance: Long, aprBps: Long): Long = MoneyMath.mulDiv(balance, aprBps, 12 * MoneyMath.BPS)

    /** Null when the payments never clear the debts. Minimums freed by a cleared debt roll over. */
    fun plan(debts: List<DebtInput>, extraPerMonth: Long, strategy: PayoffStrategy): PayoffPlan? {
        val active = debts.filter { it.balance > 0 }
        if (active.isEmpty()) return PayoffPlan(strategy, emptyList(), 0, 0, 0, listOf(0))
        val balances = active.associate { it.id to it.balance }.toMutableMap()
        val budget = MoneyMath.add(MoneyMath.sum(active.map { it.minimum }), maxOf(0L, extraPerMonth))
        val payoff = ArrayList<Pair<Long, Int>>()
        val history = arrayListOf(MoneyMath.sum(balances.values))
        var interestTotal = 0L
        var paidTotal = 0L
        var month = 0
        while (balances.values.any { it > 0 }) {
            month++
            if (month > MAX_MONTHS) return null
            for (d in active) {
                val b = balances.getValue(d.id)
                if (b <= 0) continue
                val interest = monthlyInterest(b, d.aprBps)
                balances[d.id] = MoneyMath.add(b, interest)
                interestTotal = MoneyMath.add(interestTotal, interest)
            }
            var cash = budget
            fun pay(id: Long, amount: Long) {
                val p = minOf(amount, balances.getValue(id), cash)
                if (p <= 0) return
                balances[id] = balances.getValue(id) - p
                cash -= p
                paidTotal = MoneyMath.add(paidTotal, p)
            }
            active.forEach { pay(it.id, it.minimum) }
            val order = active.filter { balances.getValue(it.id) > 0 }.sortedWith(
                when (strategy) {
                    PayoffStrategy.SNOWBALL -> compareBy<DebtInput> { balances.getValue(it.id) }.thenByDescending { it.aprBps }
                    PayoffStrategy.AVALANCHE -> compareByDescending<DebtInput> { it.aprBps }.thenBy { balances.getValue(it.id) }
                },
            )
            order.forEach { pay(it.id, cash) }
            active.forEach { d ->
                if (balances.getValue(d.id) <= 0 && payoff.none { it.first == d.id }) payoff += d.id to month
            }
            val owed = MoneyMath.sum(balances.values)
            // A slow plan can still clear the debts once a cheap one frees its payment, so stop only at runaway growth.
            if (owed / 100 > history[0]) return null
            history += owed
        }
        return PayoffPlan(strategy, payoff, month, interestTotal, paidTotal, history)
    }
}

object CreepMath {
    /** How much faster spending grew than income, in basis points. Null without enough history. */
    fun lifestyleCreepBps(monthlyIncome: List<Long>, monthlySpend: List<Long>): Long? {
        if (monthlyIncome.size != monthlySpend.size || monthlyIncome.size < 6) return null
        val half = monthlyIncome.size / 2
        val income = MoneyMath.deltaBps(StatsMath.mean(monthlyIncome.takeLast(half)), StatsMath.mean(monthlyIncome.take(half)))
        val spend = MoneyMath.deltaBps(StatsMath.mean(monthlySpend.takeLast(half)), StatsMath.mean(monthlySpend.take(half)))
        return if (income == null || spend == null) null else spend - income
    }
}

data class ScheduledAmount(val date: CalendarDate, val amount: Long, val label: String)
data class ForecastPoint(val date: CalendarDate, val balance: Long)
data class Forecast(val points: List<ForecastPoint>, val lowest: ForecastPoint, val end: Long) {
    val goesNegative: Boolean get() = lowest.balance < 0
}

object ForecastMath {
    /** Day-by-day balance: scheduled items on their date, everyday spending spread evenly. */
    fun project(
        startBalance: Long,
        today: CalendarDate,
        days: Int,
        scheduled: List<ScheduledAmount>,
        averageDailySpend: Long,
        purchase: Long = 0L,
    ): Forecast {
        val byDate = scheduled.groupBy { it.date }.mapValues { (_, v) -> MoneyMath.sum(v.map { it.amount }) }
        var balance = MoneyMath.sub(startBalance, purchase)
        val points = ArrayList<ForecastPoint>(days + 1)
        points += ForecastPoint(today, balance)
        for (i in 1..days) {
            val d = today.plusDays(i)
            balance = MoneyMath.sub(MoneyMath.add(balance, byDate[d] ?: 0L), averageDailySpend)
            points += ForecastPoint(d, balance)
        }
        return Forecast(points, points.minBy { it.balance }, balance)
    }
}
