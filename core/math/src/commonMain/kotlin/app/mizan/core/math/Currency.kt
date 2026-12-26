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
        // Everything else in ISO 4217 that is in use, by code.
        Currency("AFN", "AFN", 2, "Afghan Afghani"),
        Currency("ALL", "ALL", 2, "Albanian Lek"),
        Currency("AOA", "AOA", 2, "Angolan Kwanza"),
        Currency("AWG", "AWG", 2, "Aruban Florin"),
        Currency("BAM", "BAM", 2, "Bosnia-Herzegovina Convertible Mark"),
        Currency("BBD", "BBD", 2, "Barbadian Dollar"),
        Currency("BIF", "BIF", 0, "Burundian Franc"),
        Currency("BMD", "BMD", 2, "Bermudan Dollar"),
        Currency("BND", "BND", 2, "Brunei Dollar"),
        Currency("BOB", "BOB", 2, "Bolivian Boliviano"),
        Currency("BSD", "BSD", 2, "Bahamian Dollar"),
        Currency("BTN", "BTN", 2, "Bhutanese Ngultrum"),
        Currency("BWP", "BWP", 2, "Botswanan Pula"),
        Currency("BYN", "BYN", 2, "Belarusian Ruble"),
        Currency("BZD", "BZD", 2, "Belize Dollar"),
        Currency("CDF", "CDF", 2, "Congolese Franc"),
        Currency("CRC", "CRC", 2, "Costa Rican Colón"),
        Currency("CUP", "CUP", 2, "Cuban Peso"),
        Currency("CVE", "CVE", 2, "Cape Verdean Escudo"),
        Currency("DJF", "DJF", 0, "Djiboutian Franc"),
        Currency("DOP", "DOP", 2, "Dominican Peso"),
        Currency("ERN", "ERN", 2, "Eritrean Nakfa"),
        Currency("ETB", "ETB", 2, "Ethiopian Birr"),
        Currency("FJD", "FJD", 2, "Fijian Dollar"),
        Currency("FKP", "FKP", 2, "Falkland Islands Pound"),
        Currency("GHS", "GHS", 2, "Ghanaian Cedi"),
        Currency("GIP", "GIP", 2, "Gibraltar Pound"),
        Currency("GMD", "GMD", 2, "Gambian Dalasi"),
        Currency("GNF", "GNF", 0, "Guinean Franc"),
        Currency("GTQ", "GTQ", 2, "Guatemalan Quetzal"),
        Currency("GYD", "GYD", 2, "Guyanaese Dollar"),
        Currency("HNL", "HNL", 2, "Honduran Lempira"),
        Currency("HTG", "HTG", 2, "Haitian Gourde"),
        Currency("ILS", "ILS", 2, "Israeli New Shekel"),
        Currency("ISK", "ISK", 0, "Icelandic Króna"),
        Currency("JMD", "JMD", 2, "Jamaican Dollar"),
        Currency("KGS", "KGS", 2, "Kyrgystani Som"),
        Currency("KHR", "KHR", 2, "Cambodian Riel"),
        Currency("KMF", "KMF", 0, "Comorian Franc"),
        Currency("KPW", "KPW", 2, "North Korean Won"),
        Currency("KYD", "KYD", 2, "Cayman Islands Dollar"),
        Currency("KZT", "KZT", 2, "Kazakhstani Tenge"),
        Currency("LAK", "LAK", 2, "Laotian Kip"),
        Currency("LKR", "LKR", 2, "Sri Lankan Rupee"),
        Currency("LRD", "LRD", 2, "Liberian Dollar"),
        Currency("LSL", "LSL", 2, "Lesotho Loti"),
        Currency("MDL", "MDL", 2, "Moldovan Leu"),
        Currency("MGA", "MGA", 2, "Malagasy Ariary"),
        Currency("MKD", "MKD", 2, "Macedonian Denar"),
        Currency("MMK", "MMK", 2, "Myanmar Kyat"),
        Currency("MNT", "MNT", 2, "Mongolian Tugrik"),
        Currency("MOP", "MOP", 2, "Macanese Pataca"),
        Currency("MRU", "MRU", 2, "Mauritanian Ouguiya"),
        Currency("MUR", "MUR", 2, "Mauritian Rupee"),
        Currency("MVR", "MVR", 2, "Maldivian Rufiyaa"),
        Currency("MWK", "MWK", 2, "Malawian Kwacha"),
        Currency("MZN", "MZN", 2, "Mozambican Metical"),
        Currency("NAD", "NAD", 2, "Namibian Dollar"),
        Currency("NIO", "NIO", 2, "Nicaraguan Córdoba"),
        Currency("NPR", "NPR", 2, "Nepalese Rupee"),
        Currency("PAB", "PAB", 2, "Panamanian Balboa"),
        Currency("PEN", "PEN", 2, "Peruvian Sol"),
        Currency("PGK", "PGK", 2, "Papua New Guinean Kina"),
        Currency("PYG", "PYG", 0, "Paraguayan Guarani"),
        Currency("RSD", "RSD", 2, "Serbian Dinar"),
        Currency("RWF", "RWF", 0, "Rwandan Franc"),
        Currency("SBD", "SBD", 2, "Solomon Islands Dollar"),
        Currency("SCR", "SCR", 2, "Seychellois Rupee"),
        Currency("SDG", "SDG", 2, "Sudanese Pound"),
        Currency("SHP", "SHP", 2, "St. Helena Pound"),
        Currency("SLE", "SLE", 2, "Sierra Leonean Leone"),
        Currency("SOS", "SOS", 2, "Somali Shilling"),
        Currency("SRD", "SRD", 2, "Surinamese Dollar"),
        Currency("SSP", "SSP", 2, "South Sudanese Pound"),
        Currency("STN", "STN", 2, "São Tomé & Príncipe Dobra"),
        Currency("SVC", "SVC", 2, "Salvadoran Colón"),
        Currency("SZL", "SZL", 2, "Swazi Lilangeni"),
        Currency("TJS", "TJS", 2, "Tajikistani Somoni"),
        Currency("TMT", "TMT", 2, "Turkmenistani Manat"),
        Currency("TOP", "TOP", 2, "Tongan Paʻanga"),
        Currency("TTD", "TTD", 2, "Trinidad & Tobago Dollar"),
        Currency("TWD", "TWD", 2, "New Taiwan Dollar"),
        Currency("TZS", "TZS", 2, "Tanzanian Shilling"),
        Currency("UGX", "UGX", 0, "Ugandan Shilling"),
        Currency("UYU", "UYU", 2, "Uruguayan Peso"),
        Currency("UZS", "UZS", 2, "Uzbekistani Som"),
        Currency("VES", "VES", 2, "Venezuelan Bolívar"),
        Currency("VUV", "VUV", 0, "Vanuatu Vatu"),
        Currency("WST", "WST", 2, "Samoan Tala"),
        Currency("XAF", "XAF", 0, "Central African CFA Franc"),
        Currency("XCD", "XCD", 2, "East Caribbean Dollar"),
        Currency("XCG", "XCG", 2, "Caribbean guilder"),
        Currency("XOF", "XOF", 0, "West African CFA Franc"),
        Currency("XPF", "XPF", 0, "CFP Franc"),
        Currency("YER", "YER", 2, "Yemeni Rial"),
        Currency("ZMW", "ZMW", 2, "Zambian Kwacha"),
        Currency("ZWG", "ZWG", 2, "Zimbabwean Gold"),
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
