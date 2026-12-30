package app.mizan.core.domain

/** What has to happen so that the list of a person shows exactly the ready categories that are ticked. Nothing is ever deleted. */
data class ReadyPlan(val add: List<StarterCategory>, val show: Set<Long>, val hide: Set<Long>) {
    val empty: Boolean get() = add.isEmpty() && show.isEmpty() && hide.isEmpty()
}

/**
 * The ready categories beside the ones a person really has. What is left out is named as in the first start:
 * "Vehicle" for all of it, "Vehicle/Fuel" for one part.
 */
object ReadyCategories {
    val count: Int get() = Starter.library.size
    val parts: Int get() = Starter.library.sumOf { it.children.size }

    fun key(c: StarterCategory, x: StarterChild): String = c.name + "/" + x.name

    private class Mine(all: List<Category>) {
        private val tops = all.filter { it.parentId == null }
        private val inside = all.filter { it.parentId != null }.groupBy { it.parentId }
        // Two of the same name can exist. The one in sight counts.
        fun top(c: StarterCategory): Category? = tops.filter { it.kind == c.kind && it.name.equals(c.name, true) }.minByOrNull { it.archived }
        fun own(top: Category, c: StarterCategory): List<Long> = inside[top.id].orEmpty().filter { x -> x.archived && c.children.none { it.name.equals(x.name, true) } }.map { it.id }
        fun part(top: Category, x: StarterChild): Category? = inside[top.id].orEmpty().filter { it.name.equals(x.name, true) }.minByOrNull { it.archived }
    }

    /** What is missing or hidden right now. An empty list means that every ready category is in sight. */
    fun left(categories: List<Category>): List<String> {
        val mine = Mine(categories)
        return Starter.library.flatMap { c ->
            val top = mine.top(c)?.takeIf { !it.archived } ?: return@flatMap listOf(c.name)
            c.children.filter { x -> mine.part(top, x)?.archived != false }.map { key(c, it) }
        }
    }

    /** Own categories, renamed ones included, are none of its business and stay as they are. */
    fun plan(categories: List<Category>, left: Collection<String>): ReadyPlan {
        val out = left.toSet()
        val mine = Mine(categories)
        val add = ArrayList<StarterCategory>(); val show = LinkedHashSet<Long>(); val hide = LinkedHashSet<Long>()
        for (c in Starter.library) {
            val top = mine.top(c)
            if (c.name in out) { if (top != null && !top.archived) hide += top.id; continue }
            // What the person made inside it was hidden together with it.
            if (top?.archived == true) { show += top.id; show += mine.own(top, c) }
            val missing = c.children.filter { x ->
                val part = top?.let { mine.part(it, x) }
                val wanted = key(c, x) !in out
                if (part != null) { if (wanted && part.archived) show += part.id else if (!wanted && !part.archived) hide += part.id }
                wanted && part == null
            }
            if (top == null || missing.isNotEmpty()) add += c.copy(children = missing)
        }
        return ReadyPlan(add, show, hide)
    }

    fun all(categories: List<Category>): ReadyPlan = plan(categories, emptyList())
}
