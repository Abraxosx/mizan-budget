package app.mizan.core.domain

/** What another starting setup would do to the categories. [back] were hidden before and are shown again. */
data class SetupEffect(val added: Int, val back: List<Long>, val hidden: List<Long>, val dollars: Boolean)

object SetupChange {
    /** Never hides a category that is in use, pinned, or made by the person. [used] holds the ids that entries, budgets or bills point to. */
    fun plan(template: StarterTemplate, categories: List<Category>, used: Set<Long>, hide: Boolean, hasDollars: Boolean): SetupEffect {
        val setup = Starter.setup(template)
        val wanted = setup.categories.filter { it.name !in setup.optional }
        val tops = categories.filter { it.parentId == null }
        val inside = categories.filter { it.parentId != null }.groupBy { it.parentId }
        fun mine(c: StarterCategory) = tops.firstOrNull { it.kind == c.kind && it.name.equals(c.name, true) }
        val added = wanted.sumOf { c ->
            val there = mine(c)?.let { m -> inside[m.id].orEmpty().map { it.name.lowercase() }.toSet() }
            if (there == null) 1 + c.children.size else c.children.count { it.name.lowercase() !in there }
        }
        val back = wanted.mapNotNull(::mine).filter { it.archived }.map { it.id }
        val hidden = if (!hide) emptyList() else tops.filter { !it.archived }.flatMap { top ->
            val ready = Starter.library.firstOrNull { it.kind == top.kind && it.name.equals(top.name, true) } ?: return@flatMap emptyList()
            val parts = inside[top.id].orEmpty().filter { !it.archived }
            fun free(c: Category) = c.id !in used && !c.pinned
            val names = ready.children.map { it.name.lowercase() }.toSet()
            val keep = wanted.firstOrNull { it.kind == top.kind && it.name.equals(top.name, true) }
            when {
                // A part that the person added keeps the whole category in sight.
                keep == null && free(top) && parts.all { free(it) && it.name.lowercase() in names } -> listOf(top.id)
                keep != null && keep.children.isNotEmpty() -> emptyList()
                else -> parts.filter { free(it) && it.name.lowercase() in names }.map { it.id }
            }
        }
        return SetupEffect(added, back, hidden, setup.extraUsdAccount && !hasDollars)
    }
}
