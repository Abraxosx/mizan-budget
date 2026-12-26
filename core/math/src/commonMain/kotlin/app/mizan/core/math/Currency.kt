package app.mizan.core.math

/** [decimals] is how many minor-unit digits the app stores for the currency. */
data class Currency(val code: String, val symbol: String, val decimals: Int, val name: String)

object Currencies {
    val all: List<Currency> = listOf(
        Currency("IQD", "د.ع", 0, "Iraqi Dinar"),
        Currency("USD", "$", 2, "US Dollar"),
        Currency("EUR", "€", 2, "Euro"),
        Currency("GBP", "£", 2, "British Pound"),
        Currency("TRY", "₺", 2, "Turkish Lira"),
        Currency("IRR", "﷼", 0, "Iranian Rial"),
        Currency("AED", "د.إ", 2, "UAE Dirham"),
        Currency("SAR", "ر.س", 2, "Saudi Riyal"),
        Currency("KWD", "د.ك", 3, "Kuwaiti Dinar"),
        Currency("BHD", "د.ب", 3, "Bahraini Dinar"),
        Currency("OMR", "ر.ع", 3, "Omani Rial"),
        Currency("QAR", "ر.ق", 2, "Qatari Riyal"),
        Currency("JOD", "د.ا", 3, "Jordanian Dinar"),
        Currency("SYP", "ل.س", 0, "Syrian Pound"),
        Currency("LBP", "ل.ل", 0, "Lebanese Pound"),
        Currency("EGP", "ج.م", 2, "Egyptian Pound"),
        Currency("MAD", "د.م", 2, "Moroccan Dirham"),
        Currency("TND", "د.ت", 3, "Tunisian Dinar"),
        Currency("DZD", "د.ج", 2, "Algerian Dinar"),
        Currency("LYD", "د.ل", 3, "Libyan Dinar"),
        Currency("JPY", "¥", 0, "Japanese Yen"),
        Currency("CNY", "CN¥", 2, "Chinese Yuan"),
        Currency("KRW", "₩", 0, "South Korean Won"),
        Currency("INR", "₹", 2, "Indian Rupee"),
        Currency("PKR", "Rs", 2, "Pakistani Rupee"),
        Currency("BDT", "৳", 2, "Bangladeshi Taka"),
        Currency("CHF", "CHF", 2, "Swiss Franc"),
        Currency("SEK", "kr", 2, "Swedish Krona"),
        Currency("NOK", "kr", 2, "Norwegian Krone"),
        Currency("DKK", "kr", 2, "Danish Krone"),
        Currency("PLN", "zł", 2, "Polish Zloty"),
        Currency("CZK", "Kč", 2, "Czech Koruna"),
        Currency("HUF", "Ft", 2, "Hungarian Forint"),
        Currency("RON", "lei", 2, "Romanian Leu"),
        Currency("RUB", "₽", 2, "Russian Ruble"),
        Currency("UAH", "₴", 2, "Ukrainian Hryvnia"),
        Currency("CAD", "CA$", 2, "Canadian Dollar"),
        Currency("AUD", "A$", 2, "Australian Dollar"),
        Currency("NZD", "NZ$", 2, "New Zealand Dollar"),
        Currency("SGD", "S$", 2, "Singapore Dollar"),
        Currency("HKD", "HK$", 2, "Hong Kong Dollar"),
        Currency("MYR", "RM", 2, "Malaysian Ringgit"),
        Currency("THB", "฿", 2, "Thai Baht"),
        Currency("IDR", "Rp", 0, "Indonesian Rupiah"),
        Currency("VND", "₫", 0, "Vietnamese Dong"),
        Currency("PHP", "₱", 2, "Philippine Peso"),
        Currency("BRL", "R$", 2, "Brazilian Real"),
        Currency("MXN", "MX$", 2, "Mexican Peso"),
        Currency("ARS", "AR$", 2, "Argentine Peso"),
        Currency("CLP", "CL$", 0, "Chilean Peso"),
        Currency("COP", "CO$", 2, "Colombian Peso"),
        Currency("ZAR", "R", 2, "South African Rand"),
        Currency("NGN", "₦", 2, "Nigerian Naira"),
        Currency("KES", "KSh", 2, "Kenyan Shilling"),
        Currency("GEL", "₾", 2, "Georgian Lari"),
        Currency("AMD", "֏", 0, "Armenian Dram"),
        Currency("AZN", "₼", 2, "Azerbaijani Manat"),
        Currency("BTC", "₿", 8, "Bitcoin"),
        Currency("ETH", "Ξ", 8, "Ether"),
        Currency("USDT", "₮", 2, "Tether"),
    )

    private val byCode = all.associateBy { it.code }

    fun find(code: String): Currency? = byCode[code.uppercase()]

    /** Unknown codes behave like a normal 2-decimal currency so imports never fail. */
    fun of(code: String): Currency = find(code) ?: Currency(code.uppercase(), code.uppercase(), 2, code.uppercase())
}

/**
 * Exchange rates are stored as an integer: how many units of the target currency one unit of the
 * source currency buys, times 10^9.
 */
object Fx {
    const val SCALE = 1_000_000_000L

    fun convert(minor: Long, from: Currency, to: Currency, rateNanos: Long): Long {
        require(rateNanos > 0) { "rate must be positive" }
        if (from.code == to.code) return minor
        val shift = to.decimals - from.decimals
        return if (shift >= 0) {
            // Scale after dividing would lose precision, so widen the amount first when it fits.
            val factor = pow10(shift)
            if (minor <= Long.MAX_VALUE / factor && minor >= -(Long.MAX_VALUE / factor)) {
                MoneyMath.mulDiv(minor * factor, rateNanos, SCALE)
            } else {
                MoneyMath.mulDiv(MoneyMath.mulDiv(minor, rateNanos, SCALE), factor, 1)
            }
        } else {
            MoneyMath.mulDiv(minor, rateNanos, SCALE * pow10(-shift))
        }
    }

    fun inverse(rateNanos: Long): Long {
        require(rateNanos > 0) { "rate must be positive" }
        return maxOf(1L, MoneyMath.mulDiv(SCALE, SCALE, rateNanos))
    }

    /** Rate from A to C when both are quoted against the same pivot. */
    fun cross(pivotToFrom: Long, pivotToTarget: Long): Long =
        maxOf(1L, MoneyMath.mulDiv(pivotToTarget, SCALE, pivotToFrom))

    /** Parses a plain decimal string ("1310.5") into nanos without floating point. */
    fun parseRate(text: String): Long? {
        val t = text.trim()
        if (t.isEmpty() || t.count { it == '.' } > 1 || t.any { it != '.' && it !in '0'..'9' }) return null
        val whole = t.substringBefore('.').ifEmpty { "0" }
        val frac = t.substringAfter('.', "").take(9).padEnd(9, '0')
        val w = whole.toLongOrNull() ?: return null
        if (w > Long.MAX_VALUE / SCALE - 1) return null
        val rate = w * SCALE + frac.toLong()
        return rate.takeIf { it > 0 }
    }

    fun formatRate(rateNanos: Long): String {
        val whole = rateNanos / SCALE
        val frac = (rateNanos % SCALE).toString().padStart(9, '0').trimEnd('0')
        return if (frac.isEmpty()) "$whole" else "$whole.$frac"
    }
}
