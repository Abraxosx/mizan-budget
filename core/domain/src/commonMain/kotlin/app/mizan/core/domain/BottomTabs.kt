package app.mizan.core.domain

/**
 * The four places of the bottom bar: two on the left of the +, two on its right, always. Any page or tool can stand in any of them.
 * Kept as routes, so that a place that a later version no longer knows is simply replaced by one of the default.
 */
object BottomTabs {
    const val SIZE = 4
    val DEFAULT = listOf("home", "transactions", "insights", "tools")

    /** Always four different places that exist. [known] are the routes that can stand there. */
    fun read(saved: String, known: Set<String>): List<String> = valid(saved.split(',').map { it.trim() }, known)

    fun valid(wanted: List<String>, known: Set<String>): List<String> {
        val seen = HashSet<String>()
        val slots = List(SIZE) { i -> wanted.getOrNull(i)?.takeIf { it in known && seen.add(it) } }
        val spare = DEFAULT.filter { it !in seen }.iterator()
        // What cannot be used gives its place to the default of that place, if that one is free, else to the next free one.
        return slots.mapIndexed { i, x -> x ?: DEFAULT[i].takeIf { seen.add(it) } ?: generateSequence { if (spare.hasNext()) spare.next() else null }.first { seen.add(it) } }
    }

    fun write(tabs: List<String>): String = if (tabs == DEFAULT) "" else tabs.joinToString(",")

    fun left(tabs: List<String>): List<String> = tabs.take(SIZE / 2)
    fun right(tabs: List<String>): List<String> = tabs.drop(SIZE / 2)

    /** [route] goes to [slot]. When it stands somewhere else already, the two change places. */
    fun put(tabs: List<String>, slot: Int, route: String): List<String> {
        val from = tabs.indexOf(route)
        return tabs.mapIndexed { i, x -> if (i == slot) route else if (i == from) tabs[slot] else x }
    }

    /** Room is made for [routes] without being told where. Home goes last, and the page with all tools right before it. */
    fun add(tabs: List<String>, routes: List<String>): List<String> {
        val new = routes.distinct().filter { it !in tabs }.take(SIZE)
        val out = tabs.toMutableList()
        val gives = tabs.indices.filter { tabs[it] !in routes }.sortedByDescending { i -> when (tabs[i]) { "home" -> -2; "tools" -> -1; else -> i } }.take(new.size).sorted()
        new.zip(gives).forEach { (r, i) -> out[i] = r }
        return out
    }

    /** What is taken away is replaced by the first of the default that is missing. */
    fun remove(tabs: List<String>, routes: List<String>): List<String> {
        val out = tabs.toMutableList()
        tabs.forEachIndexed { i, x -> if (x in routes) (DEFAULT + "budgets" + "reports" + "accounts" + "savings").firstOrNull { it !in out && it !in routes }?.let { out[i] = it } }
        return out
    }
}
