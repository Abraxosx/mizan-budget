package app.mizan.core.domain

/** A category with something hidden in it. [whole] when the category itself is hidden; then nothing inside it is seen either. */
data class HiddenGroup(val parent: Category, val whole: Boolean, val parts: List<Category>)

/** What is hidden, sorted into the categories it belongs to, and how it comes back. */
object HiddenCategories {
    fun groups(categories: List<Category>, kind: CategoryKind): List<HiddenGroup> {
        val inside = categories.filter { it.parentId != null }.groupBy { it.parentId }
        return categories.filter { it.parentId == null && it.kind == kind }.sortedBy { it.sortOrder }.mapNotNull { p ->
            val parts = inside[p.id].orEmpty().filter { p.archived || it.archived }.sortedBy { it.sortOrder }
            if (p.archived || parts.isNotEmpty()) HiddenGroup(p, p.archived, parts) else null
        }
    }

    /** Who is seen afterwards. [chosen] are the subcategories that come back; without a choice all of them do. The category always comes with them. */
    fun restore(g: HiddenGroup, chosen: Set<Long>? = null): Map<Long, Boolean> = buildMap {
        put(g.parent.id, true)
        for (c in g.parts) put(c.id, chosen == null || c.id in chosen)
    }

    /** The way back, for Undo. */
    fun before(g: HiddenGroup): Map<Long, Boolean> = (g.parts + g.parent).associate { it.id to !it.archived }
}
