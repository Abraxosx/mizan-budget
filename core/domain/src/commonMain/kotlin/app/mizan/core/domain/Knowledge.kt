package app.mizan.core.domain

import kotlin.math.ln

data class Article(val id: String, val title: String, val tags: List<String>, val body: String)

/**
 * Offline help. Articles come from a bundled Markdown file:
 * `## id | Title`, then `tags: a, b`, then the text.
 */
class KnowledgeBase(val articles: List<Article>) {
    private val docs = articles.map { a -> tokenize(a.title) + tokenize(a.title) + a.tags.flatMap { t -> List(3) { tokenize(t) }.flatten() } + tokenize(a.body) }
    private val averageLength = docs.map { it.size }.average()
    private val frequency: Map<String, Int> = docs.flatMap { it.toSet() }.groupingBy { it }.eachCount()

    /** BM25 ranking. Scores are only used to order help text, never for money. */
    fun search(query: String, limit: Int = 3): List<Article> {
        val terms = tokenize(query).toSet()
        return articles.indices.map { i -> i to score(terms, docs[i]) }
            .filter { it.second > MIN_SCORE }.sortedByDescending { it.second }.take(limit).map { articles[it.first] }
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
        private const val MIN_SCORE = 0.8
        private val stop = setOf(
            "the", "a", "an", "is", "are", "to", "of", "in", "on", "my", "i", "do", "does", "how", "what", "can", "it", "for", "and", "or", "me", "this", "that", "with", "you", "your",
            "من", "في", "على", "هل", "كيف", "ما", "هذا", "لە", "بۆ", "چۆن", "چی", "ئەم", "بە", "و",
        )

        fun tokenize(s: String): List<String> = s.lowercase().split(Regex("""[^\p{L}\p{N}/%]+""")).filter { it.length > 1 && it !in stop }.map(::stem)

        private fun stem(w: String): String = when {
            w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 4 && w.endsWith("es") -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            w.length > 4 && w.startsWith("ال") -> w.drop(2)
            else -> w
        }

        fun parse(markdown: String): KnowledgeBase = KnowledgeBase(
            markdown.split(Regex("""(?m)^## """)).drop(1).map { block ->
                val lines = block.trim().lines()
                val (id, title) = lines[0].split('|', limit = 2).map { it.trim() }
                val tags = lines.getOrNull(1)?.takeIf { it.startsWith("tags:") }?.removePrefix("tags:")?.split(',')?.map { it.trim() }.orEmpty()
                Article(id, title, tags, lines.drop(if (tags.isEmpty()) 1 else 2).joinToString("\n").trim())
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
