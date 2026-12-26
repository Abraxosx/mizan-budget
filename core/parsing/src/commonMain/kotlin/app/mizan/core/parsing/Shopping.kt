package app.mizan.core.parsing

/** One thing to buy, as it was said or typed. [quantity] is in thousandths. */
data class SpokenItem(val name: String, val quantity: Long = 1_000, val unit: String? = null)
data class SpokenShopping(val items: List<SpokenItem>, val list: String?)

/** Understands "Add 2 kg tomatoes and bread to Bazaar list". Prices belong to expenses, not to lists. */
object ShoppingParser {
    private val units = mapOf(
        "kg" to "KG", "kilo" to "KG", "kilos" to "KG", "kilogram" to "KG", "kilograms" to "KG", "g" to "GRAM", "gram" to "GRAM", "grams" to "GRAM", "l" to "LITER", "liter" to "LITER", "liters" to "LITER", "litre" to "LITER", "litres" to "LITER",
        "pack" to "PACK", "packs" to "PACK", "packet" to "PACK", "packets" to "PACK", "box" to "BOX", "boxes" to "BOX", "bunch" to "BUNCH", "bunches" to "BUNCH", "dozen" to "DOZEN", "pcs" to "PIECE", "pc" to "PIECE", "piece" to "PIECE", "pieces" to "PIECE",
    )
    private val words = mapOf("a" to 1_000L, "an" to 1_000L, "one" to 1_000L, "two" to 2_000L, "three" to 3_000L, "four" to 4_000L, "five" to 5_000L, "six" to 6_000L, "seven" to 7_000L, "eight" to 8_000L, "nine" to 9_000L, "ten" to 10_000L, "half" to 500L)
    private val start = Regex("^\\s*(?:please\\s+)?(?:add|put|buy|get|we need|i need|need)\\s+", RegexOption.IGNORE_CASE)
    private val number = Regex("^(\\d+(?:[.,]\\d{1,3})?)\\s*([a-zA-Z]+)?$")

    /** [listNames] are the lists that exist. Null when this is not a request to put something on a list. */
    fun parse(raw: String, listNames: List<String>, force: Boolean = false): SpokenShopping? {
        var text = Numerals.normalize(raw).trim().trimEnd('.', '!')
        val named = target(text, listNames)
        if (!force && named == null) return null
        if (named != null) text = text.substring(0, named.second)
        if (!force && start.find(text) == null) return null
        text = text.replace(start, "")
        // "1,5 kg" keeps its comma; every other comma, line break or "and" separates two items.
        val parts = text.replace(Regex("(\\d),(\\d)"), "$1.$2").split(Regex("\\s*[,;\\n،]\\s*|\\s+and\\s+|\\s+&\\s+", RegexOption.IGNORE_CASE))
        val items = parts.mapNotNull(::item)
        return if (items.isEmpty()) null else SpokenShopping(items, named?.first)
    }

    private fun target(text: String, names: List<String>): Pair<String?, Int>? {
        val m = Regex("\\s+(?:to|on|in|onto)\\s+(?:the\\s+|my\\s+|our\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(text) ?: return null
        val said = m.groupValues[1].trim().lowercase()
        val bare = said.removeSuffix("list").trim()
        val match = names.firstOrNull { n -> n.lowercase().let { it == said || it.removeSuffix("list").trim() == bare } } ?: names.firstOrNull { bare.length > 2 && it.lowercase().contains(bare) }
        if (match != null) return match to m.range.first
        return if (said.endsWith("list")) null to m.range.first else null
    }

    private fun item(part: String): SpokenItem? {
        val tokens = part.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (tokens.isEmpty()) return null
        var quantity: Long? = null
        var unit: String? = null
        val m = number.find(tokens[0])
        val attached = m?.groupValues?.get(2)?.lowercase().orEmpty()
        if (m != null && (attached.isEmpty() || attached in units) && tokens.size > 1) {
            quantity = AmountParser.parse(m.groupValues[1], 3)
            unit = units[attached]
            tokens.removeAt(0)
        } else if (tokens.size > 1 && tokens[0].lowercase() in words) quantity = words[tokens.removeAt(0).lowercase()]
        if (tokens.size > 1 && tokens[0].equals("a", true) && quantity == 500L) tokens.removeAt(0)
        if (unit == null && tokens.size > 1) units[tokens[0].lowercase()]?.let { unit = it; tokens.removeAt(0) }
        if (tokens.size > 1 && tokens[0].equals("of", true)) tokens.removeAt(0)
        val name = tokens.joinToString(" ").trim()
        return if (name.none { it.isLetter() }) null else SpokenItem(name.replaceFirstChar { it.uppercaseChar() }, quantity?.takeIf { it > 0 } ?: 1_000, unit)
    }
}
