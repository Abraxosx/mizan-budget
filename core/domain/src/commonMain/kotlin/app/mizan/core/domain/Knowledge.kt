package app.mizan.core.domain

import kotlin.math.ln

/** [open] is the screen the article is about: its route and the name shown on the button. */
data class Article(val id: String, val title: String, val tags: List<String>, val body: String, val open: Pair<String, String>? = null)

/**
 * Offline help. Articles come from a bundled Markdown file:
 * `## id | Title`, then `tags: a, b`, optionally `open: route | Label`, then the text.
 */
class KnowledgeBase(val articles: List<Article>) {
    private val docs = articles.map { a -> tokenize(a.title) + tokenize(a.title) + a.tags.flatMap { t -> List(3) { tokenize(t) }.flatten() } + tokenize(a.body) }
    private val averageLength = docs.map { it.size }.average()
    private val frequency: Map<String, Int> = docs.flatMap { it.toSet() }.groupingBy { it }.eachCount()

    private val headings = articles.map { a -> (tokenize(a.title) + a.tags.flatMap(::tokenize)).toSet() }

    /** Plain words of the titles and tags, for correcting misspelt questions. */
    val vocabulary: Set<String> = articles.flatMap { a -> (a.tags + a.title).flatMap { it.lowercase().split(Regex("[^\\p{L}]+")) } }.filterTo(HashSet()) { it.length > 1 }

    /**
     * BM25 ranking with extra weight for titles and tags. An article needs a hit in one of those: a word that only
     * appears somewhere in the text is not what the article is about. Scores order help text, never money.
     */
    fun search(query: String, limit: Int = 2): List<Article> {
        val q = query.lowercase().trim(' ', '?', '!', '.')
        val terms = tokenize(q).toSet()
        val scored = articles.indices.mapNotNull { i ->
            val phrases = articles[i].tags.count { ' ' in it && Copilot.hits(q, it.lowercase()) }
            val direct = terms.count { it in headings[i] }
            if (phrases == 0 && direct == 0) null
            else i to score(terms, docs[i]) + 1.5 * direct + 4.0 * phrases + if (articles[i].tags.any { fold(it).equals(fold(q), true) }) 3.0 else 0.0
        }.sortedByDescending { it.second }
        val best = scored.firstOrNull()?.second ?: return emptyList()
        return scored.filter { it.second >= best * 0.6 }.take(limit).map { articles[it.first] }
    }

    private fun score(terms: Set<String>, doc: List<String>): Double = terms.sumOf { t ->
        val tf = doc.count { it == t }
        if (tf == 0) 0.0 else {
            val df = frequency[t] ?: 0
            val idf = ln(1 + (articles.size - df + 0.5) / (df + 0.5))
            idf * tf * 2.2 / (tf + 1.2 * (0.25 + 0.75 * doc.size / averageLength))
        }
    }

    companion object {
        private val stop = setOf(
            "the", "a", "an", "is", "are", "to", "of", "in", "on", "my", "i", "do", "does", "how", "what", "can", "it", "for", "and", "or", "me", "this", "that", "with", "you", "your",
            "about", "add", "added", "after", "all", "am", "any", "app", "at", "be", "before", "but", "by", "could", "day", "did", "done", "find", "from", "get", "got", "has", "have", "he", "here",
            "if", "into", "its", "just", "know", "less", "made", "make", "many", "mizan", "month", "more", "much", "need", "new", "no", "not", "now", "off", "one", "only", "out", "please", "she",
            "should", "so", "some", "tell", "than", "them", "then", "there", "they", "thing", "things", "today", "up", "us", "use", "using", "very", "want", "was", "we", "week", "when", "where",
            "which", "who", "whom", "why", "will", "work", "working", "works", "would", "year", "yes",
            "من", "في", "على", "هل", "كيف", "ما", "هذا", "لە", "بۆ", "چۆن", "چی", "ئەم", "بە", "و",
        )

        /** People leave out hamzas and vowel signs when they type, so "اضافة" has to find "إضافة". Other scripts pass unchanged. */
        fun fold(s: String): String = buildString(s.length) {
            for (c in s) when (c) {
                'أ', 'إ', 'آ', 'ٱ' -> append('ا')
                'ى' -> append('ي')
                'ة' -> append('ه')
                'ؤ' -> append('و')
                'ئ' -> append('ي')
                in '\u064B'..'\u0652', '\u0640' -> Unit
                else -> append(c)
            }
        }

        fun tokenize(s: String): List<String> = fold(s.lowercase()).split(Regex("""[^\p{L}\p{N}/%]+""")).filter { it.length > 1 && it !in stop }.map(::stem)

        private fun stem(w: String): String = when {
            w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 4 && w.endsWith("es") -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            // The article and "for the", "in the", "and the" in front of it.
            w.length > 5 && (w.startsWith("بال") || w.startsWith("وال")) -> w.drop(3)
            w.length > 4 && (w.startsWith("ال") || w.startsWith("لل")) -> w.drop(2)
            else -> w
        }

        fun parse(markdown: String): KnowledgeBase = KnowledgeBase(
            markdown.split(Regex("^## ", RegexOption.MULTILINE)).drop(1).map { block ->
                val lines = block.trim().lines()
                val (id, title) = lines[0].split('|', limit = 2).map { it.trim() }
                val rest = lines.drop(1).toMutableList()
                fun field(name: String) = rest.firstOrNull()?.takeIf { it.startsWith("$name:") }?.removePrefix("$name:")?.trim()?.also { rest.removeAt(0) }
                val tags = field("tags")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                val open = field("open")?.split('|')?.map { it.trim() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
                Article(id, title, tags, rest.joinToString("\n").trim(), open)
            },
        )
    }
}

/** Blocks a language model from introducing figures that the math engine did not compute. */
object NumberGuard {
    private val number = Regex("""\d[\d,.]*""")

    private fun numbers(s: String): Set<String> =
        number.findAll(s.map { c ->
            when (c) {
                in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                '\u066C' -> ','
                '\u066B' -> '.'
                else -> c
            }
        }.joinToString("")).map { canonical(it.value) }.toSet()

    private fun canonical(v: String): String {
        val t = v.trimEnd('.', ',').replace(",", "")
        return if ('.' in t) t.trimEnd('0').trimEnd('.') else t
    }

    /** True when every number in [answer] already appears in [facts]. Small list markers are fine. */
    fun isGrounded(answer: String, facts: String): Boolean {
        val allowed = numbers(facts) + setOf("1", "2", "3")
        return numbers(answer).all { it in allowed }
    }
}
