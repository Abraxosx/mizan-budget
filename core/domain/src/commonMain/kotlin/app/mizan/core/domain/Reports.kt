package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.ReportRange

/** One line of a report: a category, or a part of one when [parent] is set. */
data class ReportRow(val categoryId: Long?, val parent: Long?, val name: String, val color: Int, val cells: List<Long>, val top: Boolean) {
    val total: Long = MoneyMath.sum(cells)
    val average: Long get() = if (cells.isEmpty()) 0 else MoneyMath.mulDiv(total, 1, cells.size.toLong())
}

/** Every category against every month. The sums are taken from the entries, so they always match the other pages. */
data class ReportTable(val columns: List<Period>, val rows: List<ReportRow>, val totals: List<Long>) {
    val total: Long get() = MoneyMath.sum(totals)
    val average: Long get() = if (totals.isEmpty()) 0 else MoneyMath.mulDiv(total, 1, totals.size.toLong())

    companion object {
        fun build(a: Analytics, columns: List<Period>, income: Boolean): ReportTable {
            val perColumn = columns.map { p ->
                a.linesIn(p).filter { it.isIncome == income }.groupBy { it.categoryId }.mapValues { (_, l) -> l.sumOf { if (income) it.income else it.spend } }
            }
            val used = perColumn.flatMap { it.keys }.distinct()
            val tops = used.groupBy { it?.let(a::topLevel) }
            val rows = tops.flatMap { (top, ids) ->
                fun cells(of: List<Long?>) = perColumn.map { c -> of.sumOf { c[it] ?: 0L } }
                val category = a.category(top)
                val head = ReportRow(top, null, category?.name ?: Analytics.UNCATEGORIZED, category?.color ?: 0, cells(ids), true)
                val parts = if (ids.size < 2 && ids.first() == top) emptyList() else ids.map { id -> ReportRow(id, top, if (id == top) "" else a.category(id)?.name.orEmpty(), a.category(id)?.color ?: 0, cells(listOf(id)), false) }.sortedByDescending { it.total }
                listOf(head to parts)
            }.filter { (h, _) -> h.cells.any { it != 0L } }.sortedByDescending { it.first.total }.flatMap { (h, p) -> listOf(h) + p }
            return ReportTable(columns, rows, columns.indices.map { i -> rows.filter { it.top }.sumOf { it.cells[i] } })
        }
    }
}

/** One category in a report over any span: what it cost, its part of everything, and what is inside it. */
data class ReportPart(val categoryId: Long?, val name: String, val color: Int, val amount: Long, val shareOfAll: Long, val shareOfParent: Long, val previous: Long, val count: Int, val parts: List<ReportPart> = emptyList()) {
    /** Against [ReportRange.before]. Null when there was nothing then. */
    val change: Long? get() = MoneyMath.deltaBps(amount, previous)
}

/** The change of each month against the one before, in basis points. The first has nothing to compare with, and a running one is not over yet. */
data class MonthSum(val month: Period, val amount: Long, val change: Long?)

/**
 * Spending or income of any [period], by category, by subcategory and by month. Every figure is a sum of the lines that
 * [records] lists, so whoever adds them up by hand gets the same.
 */
class SpendingReport private constructor(private val a: Analytics, val period: Period, val income: Boolean, val parts: List<ReportPart>, val months: List<MonthSum>, val table: ReportTable) {
    val total: Long = MoneyMath.sum(parts.map { it.amount })
    val average: Long get() = table.average

    /** The entries behind a category, a subcategory, or everything. With [exact] only what is booked on the category itself. */
    fun records(transactions: List<Transaction>, categoryId: Long?, all: Boolean = false, exact: Boolean = false): List<Transaction> {
        val ids = a.linesIn(period).filter { it.isIncome == income && (all || it.categoryId == categoryId || !exact && categoryId != null && a.topLevel(it.categoryId) == categoryId) }.mapTo(HashSet()) { it.transactionId }
        return transactions.filter { it.id in ids }
    }

    companion object {
        fun build(a: Analytics, period: Period, income: Boolean, today: CalendarDate = period.end): SpendingReport {
            val lines = a.linesIn(period).filter { it.isIncome == income }
            // Half a month is not held against a whole one.
            val before = a.linesIn(ReportRange.before(period, today)).filter { it.isIncome == income }
            fun sum(l: List<Line>) = MoneyMath.sum(l.map { if (income) it.income else it.spend })
            val all = sum(lines)
            val old = before.groupBy { it.categoryId }.mapValues { (_, l) -> sum(l) }
            fun count(l: List<Line>) = l.map { it.transactionId }.distinct().size
            fun share(part: Long, whole: Long) = MoneyMath.ratioBps(part, whole) ?: 0
            val parts = lines.groupBy { it.categoryId?.let(a::topLevel) }.map { (top, l) ->
                val c = a.category(top)
                val amount = sum(l)
                val inside = l.groupBy { it.categoryId }
                val subs = if (inside.size < 2 && inside.keys.first() == top) emptyList() else inside.map { (id, x) ->
                    val s = sum(x)
                    ReportPart(id, if (id == top) "" else a.category(id)?.name.orEmpty(), a.category(id)?.color ?: 0, s, share(s, all), share(s, amount), old[id] ?: 0, count(x))
                }.sortedByDescending { it.amount }
                ReportPart(top, c?.name ?: Analytics.UNCATEGORIZED, c?.color ?: 0, amount, share(amount, all), 10_000, MoneyMath.sum(old.filterKeys { it?.let(a::topLevel) == top }.values), count(l), subs)
            }.filter { it.amount != 0L }.sortedByDescending { it.amount }
            // Months from before the first entry would only pull the average down.
            val columns = ReportRange.months(period).let { l -> l.filter { m -> a.earliest?.let { it <= m.end } == true }.ifEmpty { l.takeLast(1) } }
            val table = ReportTable.build(a, columns, income)
            val months = columns.mapIndexed { i, m -> MonthSum(m, table.totals[i], if (i == 0 || m.end > today) null else MoneyMath.deltaBps(table.totals[i], table.totals[i - 1])) }
            return SpendingReport(a, period, income, parts, months, table)
        }
    }
}
