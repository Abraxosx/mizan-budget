package app.mizan.core.domain

import app.mizan.core.math.MoneyMath

object RulesEngine {
    fun matches(rule: Rule, draft: EntryDraft): Boolean =
        rule.enabled &&
            (rule.payeeContains.isBlank() || listOf(draft.payee, draft.note).any { it.contains(rule.payeeContains.trim(), ignoreCase = true) }) &&
            (rule.minAmount == null || draft.amount >= rule.minAmount) &&
            (rule.maxAmount == null || draft.amount <= rule.maxAmount) &&
            (rule.accountId == null || rule.accountId == draft.accountId) &&
            (rule.type == null || rule.type == draft.type) &&
            // A rule with no condition at all would rewrite everything.
            (rule.payeeContains.isNotBlank() || rule.minAmount != null || rule.maxAmount != null || rule.accountId != null || rule.type != null)

    /** The first matching rule wins: highest priority, then hand-written before learned, then newest. */
    fun firstMatch(rules: List<Rule>, draft: EntryDraft): Rule? =
        rules.sortedWith(compareByDescending<Rule> { it.priority }.thenBy { it.learned }.thenByDescending { it.id })
            .firstOrNull { matches(it, draft) }

    fun apply(rules: List<Rule>, draft: EntryDraft): EntryDraft {
        if (draft.type == TxType.TRANSFER) return draft
        val r = firstMatch(rules, draft) ?: return draft
        val category = r.setCategoryId ?: draft.categoryId
        val share = r.splitBps?.takeIf { it in 1 until MoneyMath.BPS }
        val splits = if (r.splitCategoryId != null && share != null && draft.splits.isEmpty() && draft.amount >= 2) {
            val (rest, part) = MoneyMath.splitByWeights(draft.amount, listOf(MoneyMath.BPS - share, share))
            listOf(TxSplit(categoryId = category, amount = rest), TxSplit(categoryId = r.splitCategoryId, amount = part))
        } else draft.splits
        return draft.copy(
            categoryId = category,
            payee = r.setPayee?.ifBlank { null } ?: draft.payee,
            tagIds = if (r.setTagId != null) (draft.tagIds + r.setTagId).distinct() else draft.tagIds,
            splits = splits,
        )
    }

    /**
     * Turns a user's correction into a rule. Returns null when an existing rule already gives the
     * corrected category, or when there is no payee to key on.
     */
    fun learn(rules: List<Rule>, parsed: EntryDraft, corrected: EntryDraft): Rule? {
        val key = parsed.payee.trim()
        val category = corrected.categoryId
        if (key.length < 3 || category == null || corrected.splits.isNotEmpty()) return null
        val payeeChanged = corrected.payee.isNotBlank() && corrected.payee.trim() != key
        if (parsed.categoryId == category && !payeeChanged) return null
        val now = apply(rules, parsed)
        if (now.categoryId == category && (!payeeChanged || now.payee == corrected.payee)) return null
        val previous = rules.firstOrNull { it.learned && it.payeeContains.equals(key, ignoreCase = true) }
        return Rule(
            id = previous?.id ?: 0,
            name = key,
            learned = true,
            payeeContains = key,
            setCategoryId = category,
            setPayee = if (payeeChanged) corrected.payee.trim() else previous?.setPayee,
        )
    }
}
