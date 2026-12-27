package app.mizan.core.domain

import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period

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
