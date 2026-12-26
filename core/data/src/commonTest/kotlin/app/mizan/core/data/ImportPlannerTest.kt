package app.mizan.core.data

import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Rule
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.parsing.Csv
import app.mizan.core.parsing.StatementCsv
import kotlin.test.Test
import kotlin.test.assertEquals

class ImportPlannerTest {
    private val categories = listOf(Category(1, null, "Groceries", CategoryKind.EXPENSE), Category(2, null, "Salary", CategoryKind.INCOME), Category(3, null, "Fuel", CategoryKind.EXPENSE))

    private fun read(csv: String) = Csv.parse(csv).let { StatementCsv.read(it, StatementCsv.guessMapping(it)!!, 0) }

    private val november = "Date,Description,Amount,Category\n2026-11-29,Shop,-100,Groceries\n2026-11-30,Bus,-10,\n2026-11-30,Bus,-10,\n"
    private val overlap = "Date,Description,Amount,Category\n2026-11-30,BUS,-10,\n2026-11-30,Bus,-10,\n2026-12-01,Salary,5000,Salary\n"

    @Test fun overlappingStatementsImportOnce() {
        val first = ImportPlanner.plan(read(november), 7, emptySet(), emptyList(), categories, 0)
        assertEquals(3, first.drafts.size)
        val known = first.drafts.mapNotNull { it.fingerprint }.toSet()
        val second = ImportPlanner.plan(read(overlap), 7, known, emptyList(), categories, 0)
        assertEquals(2, second.duplicates)
        assertEquals(listOf("Salary"), second.drafts.map { it.payee })
        assertEquals(TxType.INCOME, second.drafts[0].type)
        assertEquals(2L, second.drafts[0].categoryId)
        assertEquals(3, ImportPlanner.plan(read(november), 8, known, emptyList(), categories, 0).drafts.size)
    }

    @Test fun rulesFillMissingCategoriesAndDatesStayPut() {
        val rules = listOf(Rule(1, "Bus", payeeContains = "bus", setCategoryId = 3))
        val offset = 3 * 3_600_000L
        val plan = ImportPlanner.plan(read(november), 7, emptySet(), rules, categories, offset)
        assertEquals(listOf(1L, 3L, 3L), plan.drafts.map { it.categoryId })
        plan.drafts.forEach { assertEquals(it.date, CalendarDate.fromUtcMillis(it.utcMillis, offset)) }
    }
}
