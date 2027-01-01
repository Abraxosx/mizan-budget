package app.mizan.budget.ui

import android.content.Context
import android.text.TextUtils
import android.util.JsonReader
import android.view.View
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import app.mizan.budget.data.AppSettings
import app.mizan.core.domain.Arg
import app.mizan.core.domain.Msg
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Weekday
import app.mizan.core.parsing.DateOrder
import app.mizan.core.parsing.Numerals
import java.util.Locale

/**
 * In-app text. English sentences are the keys, and every further language is one flat JSON file that
 * a future iOS or desktop app can reuse as it is. Right-to-left languages mirror the layout.
 */
@Immutable
class Strings(val language: String, private val table: Map<String, String>) {
    val rtl: Boolean = TextUtils.getLayoutDirectionFromLocale(Locale.forLanguageTag(language)) == View.LAYOUT_DIRECTION_RTL

    fun get(key: String, vararg args: String): String {
        val s = table[key] ?: key
        // One pass, so text the user typed can never be mistaken for another placeholder.
        if (args.isEmpty()) return s
        val fitting = if (language == "en") COUNTED.replace(s) { m -> if (args.getOrNull(m.groupValues[1].toInt() - 1) in ONE) "%" + m.groupValues[1] + " " + (if (m.groupValues[2] == "entries") "entry" else m.groupValues[2].dropLast(1)) else m.value } else s
        return PLACEHOLDER.replace(fitting) { m -> args.getOrNull(m.groupValues[1].toInt() - 1) ?: m.value }
    }

    companion object {
        private val PLACEHOLDER = Regex("%([1-9])")
        /** "1 days" reads wrong, so English drops the plural after a one. */
        private val COUNTED = Regex("%([1-9]) (days|weeks|months|years|hours|seconds|visits|entries|budgets|accounts|debts|times|purchases|shortcuts|goals)\\b")
        private val ONE = setOf("1", "١")
        /** To add a language: put `i18n/<code>.json` in assets and list it here. */
        val LANGUAGES = listOf("en" to "English", "ar" to "العربية")
        /** Three of the ready categories are stored under older, shorter names, so that nobody's categories break. */
        val English = Strings("en", mapOf("Vehicle" to "Car", "Gifts" to "Gifts and occasions", "Charity" to "Charity and Zakat"))

        fun resolve(setting: String): String = setting.ifEmpty {
            Locale.getDefault().language.takeIf { code -> LANGUAGES.any { it.first == code } } ?: "en"
        }

        fun load(context: Context, setting: String): Strings {
            val language = resolve(setting)
            if (language == "en") return English
            val table = HashMap<String, String>()
            JsonReader(context.assets.open("i18n/$language.json").reader(Charsets.UTF_8)).use { r ->
                r.beginObject()
                while (r.hasNext()) table[r.nextName()] = r.nextString()
                r.endObject()
            }
            return Strings(language, table)
        }
    }
}

/** Turns stored values into text the way the user chose in Settings. */
@Immutable
class Formatter(val strings: Strings, val settings: AppSettings) {
    private val s get() = settings
    val baseCurrency: String get() = s.baseCurrency
    val hidden: Boolean get() = s.hideBalances

    fun t(key: String, vararg args: String): String = strings.get(key, *args)

    fun digits(text: String): String = if (s.easternDigits) Numerals.toEastern(text) else text

    /** Digits only, with the chosen separators. */
    fun number(minor: Long, decimals: Int): String {
        val magnitude = MoneyMath.abs(minor)
        var unit = 1L
        repeat(decimals) { unit *= 10 }
        val shown = if (s.hideDecimals && decimals > 0) MoneyMath.mulDiv(magnitude, 1, unit) else magnitude / unit
        val whole = shown.toString().reversed().chunked(3).joinToString(s.thousandSeparator.reversed()).reversed()
        val fraction = if (s.hideDecimals || decimals == 0) "" else s.decimalSeparator + (magnitude % unit).toString().padStart(decimals, '0')
        return digits(whole + fraction)
    }

    /** 1500 as "1,500" and 1686.5 as "1,686.5". */
    fun rate(nanos: Long): String = app.mizan.core.math.Fx.formatRate(nanos).split('.').let { digits(it[0].reversed().chunked(3).joinToString(s.thousandSeparator.reversed()).reversed() + it.getOrNull(1)?.let { x -> s.decimalSeparator + x }.orEmpty()) }

    fun money(minor: Long, currency: String = s.baseCurrency, signed: Boolean = false, reveal: Boolean = false): String {
        val c = Currencies.of(currency)
        val body = if (s.hideBalances && !reveal) "••••" else number(minor, c.decimals)
        val sign = if (s.hideBalances && !reveal) "" else if (minor < 0) "−" else if (signed && minor > 0) "+" else ""
        val symbol = symbol(c)
        // The isolate keeps a mixed-direction symbol from reordering the sentence around it.
        return when {
            // One isolate from right to left, not two nested ones, which Android puts in the wrong order inside a sentence.
            // The mark before the sign keeps the minus on the left of the digits.
            symbol.any(::arabic) -> "$RLI$LRM$sign$body$LRM\u00A0$symbol$PDI"
            s.symbolAfter -> "$LRI$sign$body\u00A0$symbol$PDI"
            symbol.last().isLetter() -> "$LRI$sign$symbol\u00A0$body$PDI"
            else -> "$LRI$sign$symbol$body$PDI"
        }
    }

    /** The figure alone, for tables whose heading names the currency. */
    fun bare(minor: Long, currency: String = s.baseCurrency): String = if (s.hideBalances) "••••" else LRI + (if (minor < 0) "−" else "") + number(minor, Currencies.of(currency).decimals) + PDI

    private fun symbol(c: app.mizan.core.math.Currency): String = if (s.look.currency == app.mizan.core.theme.CurrencyStyle.CODE) c.code else usual(c)

    /** Arabic-script symbols only suit right-to-left text; elsewhere the code is clearer (IQD). */
    private fun usual(c: app.mizan.core.math.Currency): String = if (!c.symbol.any(::arabic)) c.symbol else if (strings.rtl) whole(c.symbol) else c.code

    /** Android breaks a line after the dot in "د.ع", which cut amounts off. Joiners keep the word in one piece. */
    private fun whole(word: String): String = word.replace(".", "\u2060.\u2060")
    private fun arabic(c: Char) = c in '\u0600'..'\u06FF'

    /** The currency symbol is smaller and lighter than the digits. */
    fun styledMoney(minor: Long, currency: String = s.baseCurrency, signed: Boolean = false): AnnotatedString {
        val full = money(minor, currency, signed)
        val symbol = symbol(Currencies.of(currency))
        val at = full.indexOf(symbol)
        return buildAnnotatedString {
            if (at < 0) { append(full); return@buildAnnotatedString }
            append(full.substring(0, at))
            if (s.look.currency == app.mizan.core.theme.CurrencyStyle.SAME) append(symbol) else withStyle(SpanStyle(fontSize = 0.62.em, fontWeight = FontWeight.Medium)) { append(symbol) }
            append(full.substring(at + symbol.length))
        }
    }

    fun compact(minor: Long, currency: String = s.baseCurrency): String {
        if (s.hideBalances) return "••"
        var unit = 1L
        repeat(Currencies.of(currency).decimals) { unit *= 10 }
        val v = MoneyMath.abs(minor) / unit
        val sign = if (minor < 0) "−" else ""
        fun tenth(x: Long, d: Long): String = MoneyMath.mulDiv(x, 10, d).let { if (it % 10 == 0L || it >= 1000) "${it / 10}" else "${it / 10}${s.decimalSeparator}${it % 10}" }
        return digits(LRI + sign + when {
            v >= 1_000_000_000 -> tenth(v, 1_000_000_000) + short("B")
            v >= 1_000_000 -> tenth(v, 1_000_000) + short("M")
            v >= 10_000 -> tenth(v, 1_000) + short("K")
            else -> number(v, 0)
        } + PDI)
    }

    /** "1.5M" in English, "1.5 مليون" in Arabic. */
    private fun short(unit: String): String = t(unit).let { if (it.length > 1) "\u00A0" + RLI + whole(it) + PDI else it }

    /** The phone knows the names of currencies in its languages. English keeps the built-in names. */
    fun currencyName(c: app.mizan.core.math.Currency): String =
        if (strings.language == "en") c.name else runCatching { java.util.Currency.getInstance(c.code).getDisplayName(Locale.forLanguageTag(strings.language)) }.getOrNull()?.takeIf { it != c.code } ?: c.name

    fun percent(bps: Long, signed: Boolean = false): String {
        val tenths = MoneyMath.mulDiv(MoneyMath.abs(bps), 1, 10)
        val body = if (tenths % 10 == 0L || tenths >= 1_000) "${tenths / 10}" else "${tenths / 10}${s.decimalSeparator}${tenths % 10}"
        val sign = if (bps < 0) "−" else if (signed && bps > 0) "+" else ""
        return digits("$LRI$sign$body%$PDI")
    }

    fun date(d: CalendarDate): String {
        val day = d.day.toString().padStart(2, '0')
        val month = d.month.toString().padStart(2, '0')
        return digits(
            LRI + when (s.dateOrder) {
                DateOrder.DMY -> "$day/$month/${d.year}"
                DateOrder.MDY -> "$month/$day/${d.year}"
                DateOrder.YMD -> d.toString()
            } + PDI,
        )
    }

    /** The time of day on this phone, such as 14:05. */
    fun time(utcMillis: Long, offsetMillis: Long): String = ((utcMillis + offsetMillis).mod(86_400_000L) / 60_000).let { m -> digits(LRI + (m / 60).toString().padStart(2, '0') + ":" + (m % 60).toString().padStart(2, '0') + PDI) }

    /** For the narrow labels under bars. Arabic month names cannot be cut to three letters, so the number stands for them. */
    /** "25 Jan", for a day that is near. */
    fun dayMonth(d: CalendarDate): String = if (strings.language == "en") "${digits("${d.day}")} ${monthShort(d.month)}" else "${digits("${d.day}")} ${monthName(d.month)}"
    fun monthShort(month: Int): String = if (strings.language == "en") MONTHS[month - 1].take(3) else digits("$month")
    fun monthName(month: Int): String = t(MONTHS[month - 1])
    fun month(d: CalendarDate): String = "${monthName(d.month)} ${digits(d.year.toString())}"
    fun dayHeading(d: CalendarDate, today: CalendarDate): String = when (d) {
        today -> t("Today")
        today.plusDays(-1) -> t("Yesterday")
        else -> t(weekdayName(d.weekday)) + " " + digits(d.day.toString()) + " " + monthName(d.month) + if (d.year != today.year) " " + digits(d.year.toString()) else ""
    }

    fun weekdayName(w: Weekday): String = w.name.lowercase().replaceFirstChar { it.uppercase() }
    fun weekdayShort(w: Weekday): String = t(weekdayName(w).take(3))
    fun typeName(type: TxType): String = type.name.lowercase().replaceFirstChar { it.uppercase() }

    fun message(m: Msg): String = strings.get(m.key, *m.args.map(::arg).toTypedArray())

    /** Same sentence with real figures, for the language model. */
    fun plainMessage(m: Msg): String = strings.get(m.key, *m.args.map { if (it is Arg.Money) money(it.minor, it.currency ?: s.baseCurrency, reveal = true) else arg(it) }.toTypedArray())

    /** One figure or name with its real value, for the list of changes. */
    fun plain(a: Arg): String = if (a is Arg.Money) money(a.minor, a.currency ?: s.baseCurrency, reveal = true) else arg(a)

    fun arg(a: Arg): String = when (a) {
        is Arg.Money -> money(a.minor, a.currency ?: s.baseCurrency)
        is Arg.Percent -> percent(a.bps)
        is Arg.Day -> date(a.date)
        is Arg.Month -> month(a.date)
        is Arg.Count -> digits(a.value.toString())
        is Arg.Hundredths -> digits("${a.value / 100}${s.decimalSeparator}${a.value % 100 / 10}")
        is Arg.Text -> a.value
        is Arg.Term -> t(a.key)
    }

    companion object {
        private const val LRI = "\u2066"
        private const val LRM = "\u200E"
        private const val RLI = "\u2067"
        private const val PDI = "\u2069"
        val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        val Preview = Formatter(Strings.English, AppSettings())
    }
}
