package app.mizan.budget.platform

import app.mizan.core.data.LedgerException
import java.io.IOException
import java.net.URLEncoder
import org.json.JSONException
import org.json.JSONObject

/**
 * Looks a question about the world up in Wikipedia, which is free and needs no key. Only the words of that one question leave the
 * phone, and only for somebody who asked for it. Nothing about their money ever goes along.
 */
class WebAnswers(private val web: Web = Web.SECURE) {
    data class Found(val title: String, val text: String)

    fun look(question: String, language: String): Found? {
        val words = question.trim().trimEnd('?', '؟', '.', '!').replace(ASK, "").trim().take(200)
        if (words.length < 2) return null
        for (l in listOf(language, "en").distinct()) find(words, l)?.let { return it }
        return null
    }

    private fun find(words: String, language: String): Found? {
        require(Regex("[a-z]{2,3}").matches(language))
        val url = "https://$language.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=1&prop=extracts&exintro=1&explaintext=1&exsentences=4&redirects=1&gsrsearch=" + URLEncoder.encode(words, "UTF-8")
        val pages = try { JSONObject(web.load(url, null, emptyMap())).optJSONObject("query")?.optJSONObject("pages") ?: return null } catch (e: IOException) { throw LedgerException("No connection. Check your internet and try again.") } catch (e: JSONException) { return null }
        val page = pages.keys().asSequence().map { pages.getJSONObject(it) }.firstOrNull() ?: return null
        val text = page.optString("extract").replace(Regex("\\s*\\n\\s*"), "\n").trim()
        return if (text.length < 20) null else Found(page.optString("title"), text.take(900))
    }

    private companion object {
        val ASK = Regex("""^(?:(?:please )?(?:tell me(?: about)?|can you tell me|explain)\s+)?(?:(?:who|what|when|where|why|how|which)(?:'s|\s+(?:is|are|was|were|does|did|do))?\s+)?(?:(?:the|an?)\s+)?|^(?:من|ما|متى|أين|اين|لماذا|كيف|كم|هل)\s+(?:هو|هي)?\s*""", RegexOption.IGNORE_CASE)
    }
}
