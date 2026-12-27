package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath

/**
 * The dollar price of the market, as a money changer posts it.
 * [perDollar] is the local currency for one dollar and [others] is dollars for one unit of another currency, both times [Fx.SCALE].
 */
data class StreetRate(val perDollar: Long, val postedAt: Long, /** The market has closed, so no newer price comes today. */ val closed: Boolean, val others: Map<String, Long>, /** The last price of the trading day before, when it is still on the page. */ val dayBefore: Long?)

/** Reads the public web preview of a Telegram channel. Only plain numbers next to a currency are taken from it, never any text. */
object StreetChannel {
    private data class Post(val at: Long, val text: String)

    private val NAME = Regex("[A-Za-z][A-Za-z0-9_]{3,31}")
    private val TEXT = Regex("""<div class="[^"]*tgme_widget_message_text[^"]*"[^>]*>([\s\S]*?)</div>""")
    private val TIME = Regex("""<time[^>]*datetime="([0-9T:+\-Z]{16,30})"""")
    private val STAMP = Regex("""(\d{4}-\d{2}-\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?(?:Z|([+-])(\d{2}):?(\d{2}))?""")
    private const val NUMBER = """(\d[\d.,]*)"""
    /** "100$=168,600", "100 € = 106$/107$" or "1000 k swede =87$". */
    private val PRICE = Regex("""$NUMBER\s*([^\d=:/\n]{1,24}?)\s*[=:]\s*$NUMBER\s*(\$|usd)?(?:\s*[/|]\s*$NUMBER\s*(\$|usd)?)?""", RegexOption.IGNORE_CASE)
    private val CURRENCIES = listOf(
        "USD" to listOf("$", "usd", "dollar", "دولار", "دۆلار"), "EUR" to listOf("€", "eur", "یورۆ", "يورو", "یورو"), "GBP" to listOf("£", "gbp", "pound", "پاوەن", "پاوند", "باون"),
        "SEK" to listOf("swed", "sek", "سويد", "سوید"), "NOK" to listOf("norw", "narw", "nok", "نروي", "نەروی"), "DKK" to listOf("denm", "danm", "dkk"),
        "TRY" to listOf("lira turk", "turk", "try", "تركي", "تورک"), "IRR" to listOf("toman", "تمن", "تومان"), "AED" to listOf("aed", "dirham", "درهم"), "JOD" to listOf("jod", "أردني"),
    )
    /** Weights of gold are quoted the same way and are no currency. */
    private val NOT_MONEY = listOf("gold", "ذهب", "زێڕ", "مثقال", "lira dubai", "ounce", "gram")
    private const val DAY = 86_400_000L

    /** "https://t.me/s/PMCgroup", "t.me/PMCgroup", "@PMCgroup" and "PMCgroup" are the same channel. Null for anything else. */
    fun name(input: String): String? = Numerals.clean(input).trim().removePrefix("https://").removePrefix("http://").removePrefix("www.").removePrefix("t.me/").removePrefix("telegram.me/").removePrefix("s/").removePrefix("@")
        .substringBefore('?').trimEnd('/').substringBefore('/').takeIf { NAME.matches(it) }

    fun url(name: String): String = "https://t.me/s/$name"

    /** [official] is the international price of a dollar. A post that is far away from it is a typing error or something else. */
    fun read(html: String, official: Long? = null): StreetRate? {
        val posts = posts(html)
        var newest: Pair<Post, Long>? = null
        var before: Long? = null
        for (p in posts.asReversed()) {
            val price = dollar(p.text, official) ?: continue
            val top = newest
            if (top == null) newest = p to price
            else if (p.at / DAY < top.first.at / DAY) { before = price; break }
        }
        val (post, price) = newest ?: return null
        // A single wrong digit is caught by the prices around it.
        val near = posts.filter { it.at > post.at - 3 * DAY }.mapNotNull { dollar(it.text, official) }.sorted()
        val middle = near[near.size / 2]
        if (near.size >= 3 && MoneyMath.abs(price - middle) > middle / 10) return null
        val others = HashMap<String, Long>()
        for (p in posts.asReversed()) if (p.at > post.at - 7 * DAY) for ((code, rate) in foreign(p.text)) if (code !in others) others[code] = rate
        val closed = posts.filter { it.at >= post.at }.any { "\uD83D\uDD12" in it.text }
        return StreetRate(price, post.at, closed, others, before)
    }

    private fun posts(html: String): List<Post> = html.split("data-post=\"").drop(1).mapNotNull { part ->
        val text = TEXT.findAll(part).lastOrNull()?.groupValues?.get(1) ?: return@mapNotNull null
        val at = TIME.findAll(part).lastOrNull()?.groupValues?.get(1)?.let(::millis) ?: return@mapNotNull null
        Post(at, Numerals.clean(plain(text)))
    }.sortedBy { it.at }

    /** One dollar in local money, from a line such as "100$=168,600". */
    private fun dollar(text: String, official: Long?): Long? = PRICE.findAll(text).firstNotNullOfOrNull { m ->
        val (count, unit, low, inDollars, high) = m.destructured
        if (currency(unit) != "USD" || inDollars.isNotEmpty()) return@firstNotNullOfOrNull null
        val units = number(count, local = true)?.takeIf { it > 0 } ?: return@firstNotNullOfOrNull null
        val price = middle(number(low, local = true), high.takeIf { it.isNotEmpty() }?.let { number(it, local = true) }) ?: return@firstNotNullOfOrNull null
        val one = ratio(price, units) ?: return@firstNotNullOfOrNull null
        // Some write 168.6 or 1686 for 168,600.
        if (official == null) one.takeIf { it > 0 } else listOf(1L, 100L, 1_000L).firstNotNullOfOrNull { k -> if (one > Long.MAX_VALUE / k) null else (one * k).takeIf { it > official / 2 && it < official / 2 * 5 } }
    }

    /** Other currencies are quoted in dollars. */
    private fun foreign(text: String): List<Pair<String, Long>> = PRICE.findAll(text).mapNotNull { m ->
        val (count, unit, low, inDollars, high) = m.destructured
        val code = currency(unit)?.takeIf { it != "USD" } ?: return@mapNotNull null
        if (inDollars.isEmpty()) return@mapNotNull null
        val units = number(count, local = true)?.takeIf { it > 0 } ?: return@mapNotNull null
        middle(number(low, local = false), high.takeIf { it.isNotEmpty() }?.let { number(it, local = false) })?.let { ratio(it, units) }?.takeIf { it > 0 }?.let { code to it }
    }.toList()

    private fun currency(unit: String): String? = unit.lowercase().let { u -> if (NOT_MONEY.any { it in u }) null else CURRENCIES.firstOrNull { (_, words) -> words.any { it in u } }?.first }

    private fun middle(a: Long?, b: Long?): Long? = if (a == null) null else if (b == null) a else a / 2 + b / 2
    private fun ratio(price: Long, units: Long): Long? = runCatching { MoneyMath.mulDiv(price, Fx.SCALE, units) }.getOrNull()

    /** Thousandths. In [local] money three digits after a dot or comma are thousands, in dollars a dot starts the cents. */
    private fun number(raw: String, local: Boolean): Long? {
        val t = raw.trimEnd('.', ',')
        val at = t.indexOfLast { it == '.' || it == ',' }
        val decimals = if (at < 0) 0 else t.length - at - 1
        val fraction = at >= 0 && !(decimals == 3 && (local || t[at] == ',')) && t.count { it == t[at] } == 1
        val whole = (if (fraction) t.substring(0, at) else t).filter { it in '0'..'9' }
        if (whole.isEmpty() || whole.length > 12) return null
        return whole.toLong() * 1_000 + if (fraction) t.substring(at + 1).filter { it in '0'..'9' }.padEnd(3, '0').take(3).toLong() else 0L
    }

    private fun millis(stamp: String): Long? {
        val g = STAMP.matchEntire(stamp)?.groupValues ?: return null
        val day = CalendarDate.parseOrNull(g[1]) ?: return null
        val offset = if (g[5].isEmpty()) 0 else (g[6].toInt() * 60 + g[7].toInt()) * if (g[5] == "-") -1 else 1
        return day.epochDay * DAY + ((g[2].toInt() * 60 + g[3].toInt() - offset) * 60L + (g[4].toIntOrNull() ?: 0)) * 1_000
    }

    private fun plain(html: String): String = html.replace(Regex("<br[^>]*>"), "\n").replace(Regex("<[^>]*>"), "")
        .replace(Regex("&#(x?)([0-9a-fA-F]{1,6});")) { m -> m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)?.takeIf { it in 32..0xFFFF && it !in 0xD800..0xDFFF }?.toChar()?.toString() ?: " " }
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")
}
