package app.mizan.core.data

import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Rule
import app.mizan.core.domain.RulesEngine
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxType
import app.mizan.core.math.MoneyMath
import app.mizan.core.parsing.Fingerprint
import app.mizan.core.parsing.SkippedRow
import app.mizan.core.parsing.StatementResult

data class ImportPlan(val drafts: List<EntryDraft>, val duplicates: Int, val skipped: List<SkippedRow>)

/** Turns statement rows into drafts, leaving out everything that is already in the ledger. */
object ImportPlanner {
    fun fingerprints(statement: StatementResult, accountId: Long): List<String> =
        Fingerprint.forStatement(statement.rows).map { "$accountId:$it" }

    fun plan(
        statement: StatementResult,
        accountId: Long,
        known: Set<String>,
        rules: List<Rule>,
        categories: List<Category>,
        zoneOffsetMillis: Long,
        toBase: (Long) -> Long = { it },
    ): ImportPlan {
        val keys = fingerprints(statement, accountId)
        val byName = categories.filter { !it.archived }.associateBy { it.kind to it.name.trim().lowercase() }
        val drafts = ArrayList<EntryDraft>()
        var duplicates = 0
        statement.rows.forEachIndexed { i, row ->
            if (keys[i] in known) { duplicates++; return@forEachIndexed }
            val income = row.amount > 0
            val kind = if (income) CategoryKind.INCOME else CategoryKind.EXPENSE
            val base = EntryDraft(
                type = if (income) TxType.INCOME else TxType.EXPENSE,
                accountId = accountId,
                amount = MoneyMath.abs(row.amount),
                date = row.date,
                // Statements have no time of day. Local noon keeps the instant on the same day.
                utcMillis = row.date.epochDay * 86_400_000L + 43_200_000L - zoneOffsetMillis,
                categoryId = row.category?.let { byName[kind to it.trim().lowercase()]?.id },
                payee = app.mizan.core.parsing.ShopNames.clean(row.description.trim()).take(120),
                note = row.note?.takeIf { it != row.description }.orEmpty(),
                fingerprint = keys[i],
                source = TxSource.IMPORT,
            )
            // The bank's own category wins when the user has one by that name; a rule may still tidy the name and add a tag.
            val ruled = RulesEngine.apply(rules, base, toBase(base.amount))
            drafts += if (base.categoryId == null) ruled else ruled.copy(categoryId = base.categoryId, splits = emptyList())
        }
        return ImportPlan(drafts, duplicates, statement.skipped)
    }
}
