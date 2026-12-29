package app.mizan.core.parsing

import app.mizan.core.math.MoneyMath
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies

enum class EntryKind { EXPENSE, INCOME, TRANSFER }

/** What a sentence, bank alert or receipt was understood to say. Nothing is saved until confirmed. */
data class ParsedEntry(
    val kind: EntryKind,
    val amount: Long,
    val currency: String,
    val merchant: String? = null,
    val categoryHint: String? = null,
    val date: CalendarDate? = null,
    val splitWays: Int = 1,
    val accountHint: String? = null,
    /** Where a transfer goes to. */
    val toAccountHint: String? = null,
    val balanceAfter: Long? = null,
)

/** An amount with a currency, as it appears inside running text. */
data class MoneyMention(val amount: Long, val currency: String?, val start: Int, val end: Int)

internal object Lexicon {
    val currencyWords: List<Pair<String, String>> = listOf(
        "iqd" to "IQD", "د.ع" to "IQD", "دينار عراقي" to "IQD", "دیناری عێراقی" to "IQD", "دينار" to "IQD", "دینار" to "IQD", "dinars" to "IQD", "dinar" to "IQD", "دنانير" to "IQD",
        "usd" to "USD", "us$" to "USD", "$" to "USD", "dollars" to "USD", "dollar" to "USD", "دولارات" to "USD", "دولار" to "USD", "دۆلار" to "USD",
        "eur" to "EUR", "€" to "EUR", "euros" to "EUR", "euro" to "EUR", "يورو" to "EUR", "یۆرۆ" to "EUR",
        "gbp" to "GBP", "£" to "GBP", "pounds" to "GBP", "try" to "TRY", "₺" to "TRY", "tl" to "TRY", "liras" to "TRY", "lira" to "TRY", "ليرة" to "TRY", "لیرە" to "TRY",
        "aed" to "AED", "د.إ" to "AED", "درهم" to "AED", "sar" to "SAR", "ر.س" to "SAR", "ريال" to "SAR", "kwd" to "KWD", "د.ك" to "KWD",
        "bhd" to "BHD", "omr" to "OMR", "qar" to "QAR", "jod" to "JOD", "egp" to "EGP", "inr" to "INR", "₹" to "INR", "rs." to "INR",
        "jpy" to "JPY", "¥" to "JPY", "irr" to "IRR", "تومان" to "IRR",
    )

    val thousand = listOf("k", "thousand", "ألف", "الف", "آلاف", "الاف", "هەزار", "هزار", "bin")
    val million = listOf("m", "mn", "million", "مليون", "ملیۆن", "milyon")

    /** Keyword to the English starter-category name it points at. */
    /** The narrow ones stand first, because the first hit wins: "car wash" is no groceries even when it is at a market. */
    val categories: List<Pair<String, List<String>>> = listOf(
        "Car wash" to listOf("car wash", "carwash", "غسيل سيارة", "غسل السيارة", "غسيل السيارة"),
        "Oil change" to listOf("oil change", "engine oil", "تبديل دهن", "تغيير زيت", "تبديل الزيت"),
        "Tires" to listOf("tire", "tires", "tyre", "tyres", "puncture", "إطارات", "تايرات", "بنجر"),
        "Car insurance" to listOf("car insurance", "تأمين السيارة"),
        "Car rental" to listOf("rent a car", "car rental", "rental car", "تأجير سيارة", "ايجار سيارة"),
        "Leasing" to listOf("leasing", "car lease"),
        "Traffic fines" to listOf("traffic fine", "speeding ticket", "غرامة مرور", "مخالفة مرورية"),
        "Parking" to listOf("parking", "car park", "garage fee", "موقف", "كراج", "باركنك"),
        "EV charging" to listOf("ev charging", "charging station", "شحن السيارة"),
        "Maintenance" to listOf("car service", "mechanic", "car maintenance", "ميكانيكي", "فيتر", "صيانة السيارة"),
        "Generator" to listOf("generator", "ampere", "amperes", "مولدة", "مولد", "أمبير", "امبير", "مۆلیدە"),
        "Internet" to listOf("internet", "wifi", "wi-fi", "انترنت", "إنترنت", "ئینتەرنێت"),
        "Phone" to listOf("phone bill", "phone credit", "top up", "recharge", "رصيد هاتف", "كارت شحن", "تعبئة رصيد"),
        "Cooking gas" to listOf("gas cylinder", "gas bottle", "قنينة غاز", "غاز الطبخ"),
        "Water" to listOf("water bill", "فاتورة الماء"),
        "Electricity" to listOf("electricity", "power bill", "كهرباء", "کارەبا"),
        "Dentist" to listOf("dentist", "tooth", "teeth", "طبيب أسنان", "أسنان", "اسنان"),
        "Medicine" to listOf("pharmacy", "medicine", "صيدلية", "دواء", "دەرمانخانە"),
        "Haircut and barber" to listOf("haircut", "barber", "hairdresser", "حلاق", "حلاقة"),
        "Video streaming" to listOf("netflix", "shahid", "disney plus", "نتفلكس", "شاهد"),
        "Music streaming" to listOf("spotify", "anghami", "أنغامي"),
        "Clothes" to listOf("clothes", "shirt", "jacket", "ملابس", "قميص"),
        "Shoes" to listOf("shoes", "sneakers", "حذاء", "أحذية"),
        "Food delivery" to listOf("talabat", "toters", "food delivery", "طلبات", "توترز"),
        "Fruit and vegetables" to listOf("vegetables", "vegetable", "خضار", "خضروات", "فواكه"),
        "Bread and bakery" to listOf("bakery", "مخبز", "فرن", "صمون"),
        "Meat and chicken" to listOf("butcher", "قصاب", "لحوم"),
        "Taxi" to listOf("taxi", "تاكسي", "تکسی", "تاکسی"),
        "Ride apps" to listOf("uber", "careem", "كريم", "أوبر"),
        "Diapers and baby care" to listOf("diapers", "diaper", "حفاضات"),
        "Baby milk" to listOf("baby milk", "حليب أطفال"),
        "Private lessons" to listOf("tutor", "private lesson", "مدرس خصوصي", "درس خصوصي"),
        "Zakat" to listOf("zakat", "زكاة"),
        "Flights" to listOf("flight", "flights", "airline", "طيران", "تذكرة طيران"),
        "Hotels" to listOf("hotel", "فندق"),
        "Bank fees" to listOf("bank fee", "bank fees", "عمولة مصرف", "عمولة البنك"),
        "Groceries" to listOf("grocery", "groceries", "supermarket", "market", "بقالة", "سوبرماركت", "سوپەرمارکێت", "کەلوپەلی ماڵ", "خضار"),
        "Dining" to listOf("dinner", "lunch", "breakfast", "restaurant", "pizza", "burger", "food", "عشاء", "غداء", "فطور", "مطعم", "نانی ئێوارە", "نانی نیوەڕۆ", "چێشتخانە", "ڕێستۆران", "نان"),
        "Coffee" to listOf("coffee", "cafe", "café", "tea", "قهوة", "مقهى", "شاي", "قاوە", "کافێ", "چا"),
        "Fuel" to listOf("fuel", "petrol", "gas", "gas station", "gasoline", "benzine", "بنزين", "وقود", "محطة", "بەنزین", "سووتەمەنی"),
        "Transport" to listOf("bus", "transport", "باص", "مواصلات", "پاس"),
        "Rent" to listOf("rent", "إيجار", "ايجار", "کرێ", "کرێی خانوو"),
        "Utilities" to listOf("utilities", "utility bill", "ئاو"),
        "Health" to listOf("doctor", "hospital", "clinic", "طبيب", "مستشفى", "دکتۆر", "نەخۆشخانە"),
        "Shopping" to listOf("shopping", "mall", "amazon", "تسوق", "جل", "پێڵاو", "بازاڕ"),
        "Entertainment" to listOf("cinema", "movie", "game", "سينما", "لعبة", "سینەما", "یاری"),
        "Fitness" to listOf("gym", "fitness", "نادي", "جيم", "هۆڵی وەرزشی"),
        "Education" to listOf("course", "school", "tuition", "book", "مدرسة", "كتاب", "قوتابخانە", "کتێب"),
        "Charity" to listOf("charity", "donation", "zakat", "sadaqa", "صدقة", "زكاة", "تبرع"),
        "Gifts" to listOf("gift", "هدية", "دیاری"),
        "Salary" to listOf("salary", "payroll", "wage", "راتب", "مووچە", "موچە"),
    )

    val incomeWords = listOf("received", "got paid", "earned", "salary", "income", "refund", "sold", "bonus", "استلمت", "راتب", "ربحت", "وەرمگرت", "مووچە", "موچە", "داهات")
    /** Money the user handed over, even when the sentence also says "salary". */
    val paidWords = listOf("paid", "spent", "bought", "دفعت", "اشتريت", "کڕیم")
    val transferWords = listOf("transfer", "transferred", "moved", "تحويل", "حولت", "گواستمەوە", "حەواڵە")

    fun wordAt(text: String, word: String, from: Int = 0): Int {
        var i = text.indexOf(word, from)
        while (i >= 0) {
            val before = text.getOrNull(i - 1)
            val after = text.getOrNull(i + word.length)
            val startsOk = before == null || !before.isLetter() || !word.first().isLetter()
            val endsOk = after == null || !after.isLetter() || !word.last().isLetter()
            if (startsOk && endsOk) return i
            i = text.indexOf(word, i + 1)
        }
        return -1
    }

    fun categoryFor(text: String): String? {
        val t = text.lowercase()
        return categories.firstOrNull { (_, words) -> words.any { wordAt(t, it) >= 0 } }?.first
    }
}

object MoneyFinder {
    private val number = Regex("""\d[\d,.' ]*\d|\d""")

    fun find(raw: String, defaultCurrency: String): List<MoneyMention> {
        val text = Numerals.clean(raw).lowercase()
        return number.findAll(text).mapNotNull { m ->
            var token = m.value
            // "Paid 500, 3 people" must not read as 5003.
            val gap = Regex("""[,.] | (?!\d{3}(?!\d))""").find(token)
            if (gap != null) token = token.substring(0, gap.range.first)
            token = token.trimEnd(',', '.', ' ')
            val start = m.range.first
            var end = start + token.length
            val tail = text.substring(end)
            val currency = currencyAround(text, start, end)
            var c = currency?.first
            val decimals = Currencies.of(c ?: defaultCurrency).decimals

            val gapLen = tail.length - tail.trimStart().length
            val word = tail.trimStart()
            val factor = when {
                Lexicon.million.any { startsWithWord(word, it) } -> 1_000_000L
                Lexicon.thousand.any { startsWithWord(word, it) } -> 1_000L
                else -> 1L
            }
            val amount: Long? = if (factor == 1L) AmountParser.parse(token, decimals) else {
                // "1.5k" and "2.5 million": the separator is a decimal point here.
                AmountParser.parse(token.replace(',', '.'), 6)?.let { micro ->
                    var unit = 1L
                    repeat(decimals) { unit *= 10 }
                    app.mizan.core.math.MoneyMath.mulDiv(micro, factor * unit, 1_000_000L)
                }
            }
            if (factor > 1) {
                val w = (Lexicon.million + Lexicon.thousand).filter { startsWithWord(word, it) }.maxBy { it.length }
                end += gapLen + w.length
                if (c == null) c = currencyAround(text, start, end)?.first
            }
            amount?.let { MoneyMention(it, c, start, end) }
        }.toList()
    }

    private fun startsWithWord(s: String, w: String) = s.startsWith(w) && s.getOrNull(w.length)?.isLetter() != true

    fun currencyAround(text: String, start: Int, end: Int): Pair<String, Int>? {
        val before = text.substring(maxOf(0, start - 6), start).trimEnd()
        val after = text.substring(end, minOf(text.length, end + 16)).trimStart()
        for ((w, code) in Lexicon.currencyWords) if (startsWithWord(after, w)) return code to w.length
        for ((w, code) in Lexicon.currencyWords) {
            if (before.endsWith(w) && (before.length == w.length || !w.first().isLetter() || !before[before.length - w.length - 1].isLetter())) return code to w.length
        }
        return null
    }
}

/** "Paid 18,000 for dinner with friends, split 3 ways" in English, Arabic and Kurdish. */
object QuickAddParser {
    private val splitWays = listOf(
        Regex("""(?<![\d,.])(\d{1,2})\s*(?:-\s*)?ways?"""),
        Regex("""\b(?:between|among)\s*(\d{1,2})(?![\d,.]*\d)"""),
        Regex("""split\s*(?:it\s*)?(?:by\s*)?(\d{1,2})(?![\d,.]*\d)"""),
        Regex("""÷\s*(\d{1,2})"""),
        Regex("""(?:على|بين)\s*(\d{1,2})(?![\d,.]*\d)\s*(?:أشخاص|اشخاص|أصدقاء)?"""),
        Regex("""(?:بەسەر|لە نێوان)\s*(\d{1,2})"""),
    )
    private val daysAgo = Regex("""(\d{1,2})\s*(?:days? ago|أيام|ايام|ڕۆژ لەمەوبەر)""")
    private val merchantAt = Regex("""(?:\bat|\bfrom|\bto|في|من|لە)\s+([\p{L}\p{N}][\p{L}\p{N}&'\- ]{1,40})""")
    private val merchantFor = Regex("""(?:\bfor|\bon|على|لأجل|بۆ)\s+([\p{L}][\p{L}\p{N}&'\- ]{1,40})""")
    private val stopWords = Regex("""\s+(?:with|split|yesterday|today|for|at|from|on|using|by|via|and|أمس|اليوم|مع|دوێنێ|ئەمڕۆ|لەگەڵ).*$""")

    fun parse(raw: String, defaultCurrency: String, today: CalendarDate, accountNames: List<String> = emptyList()): ParsedEntry? {
        val text = Numerals.clean(raw).lowercase()
        var ways = 1
        var masked = text
        for (r in splitWays) {
            val m = r.find(masked) ?: continue
            ways = m.groupValues[1].toInt().coerceIn(1, 50)
            masked = masked.replaceRange(m.range, " ".repeat(m.value.length))
            break
        }
        var date: CalendarDate? = null
        daysAgo.find(masked)?.let { m ->
            date = today.plusDays(-m.groupValues[1].toInt())
            masked = masked.replaceRange(m.range, " ".repeat(m.value.length))
        }
        Regex("""\d{4}-\d{2}-\d{2}|\d{1,2}/\d{1,2}/\d{2,4}""").find(masked)?.let { m ->
            DateParser.parse(m.value)?.let { date = it }
            masked = masked.replaceRange(m.range, " ".repeat(m.value.length))
        }
        if (date == null) date = when {
            listOf("yesterday", "أمس", "امس", "دوێنێ").any { Lexicon.wordAt(masked, it) >= 0 } -> today.plusDays(-1)
            else -> today
        }
        val money = MoneyFinder.find(masked, defaultCurrency).filter { it.amount > 0 }
        // An amount with a currency beats a bare number; otherwise the largest wins.
        val best = money.filter { it.currency != null }.maxByOrNull { it.amount } ?: money.maxByOrNull { it.amount } ?: return null

        val rest = masked.removeRange(best.start, best.end)
        val kind = when {
            Lexicon.transferWords.any { Lexicon.wordAt(rest, it) >= 0 } -> EntryKind.TRANSFER
            Lexicon.paidWords.any { Lexicon.wordAt(rest, it) >= 0 } -> EntryKind.EXPENSE
            Lexicon.incomeWords.any { Lexicon.wordAt(rest, it) >= 0 } -> EntryKind.INCOME
            else -> EntryKind.EXPENSE
        }
        val named = accountNames.filter { it.isNotBlank() }.sortedByDescending { it.length }.filter { Lexicon.wordAt(rest, it.lowercase()) >= 0 }
        fun after(vararg words: String) = named.firstOrNull { n -> words.any { Lexicon.wordAt(rest, "$it ${n.lowercase()}") >= 0 } }
        val to = if (kind == EntryKind.TRANSFER) after("to", "into", "إلى", "الى", "بۆ") else null
        val account = if (kind == EntryKind.TRANSFER) after("from", "من", "لە") ?: named.firstOrNull { it != to } else named.firstOrNull()
        fun clean(m: MatchResult?): String? = m?.groupValues?.get(1)?.replace(stopWords, "")?.trim()?.takeIf { it.length > 1 && it != account?.lowercase() }
        val merchant = clean(merchantAt.find(rest)) ?: clean(merchantFor.find(rest)) ?: fallbackLabel(rest)
        return ParsedEntry(
            kind = kind,
            amount = best.amount,
            currency = best.currency ?: defaultCurrency,
            merchant = merchant?.replaceFirstChar { it.uppercase() },
            categoryHint = Lexicon.categoryFor(rest),
            date = date,
            splitWays = ways,
            accountHint = account,
            toAccountHint = to,
        )
    }

    private val between = Regex("""\s*(?:[;\n+]|،|,(?!\d{3}(?!\d))|\b(?:and then|and|then|plus|also)\b|(?:^|\s)(?:ثم|و(?=\s?\d))|(?<=\s)و(?=(?:دفعت|اشتريت)))\s*""")

    /**
     * "50 coffee and 120 gas" as two entries. What is said once for all of them, such as yesterday or an account, counts for each.
     * One entry when only one amount is named, or when the amounts belong together ("split 3 ways", "between 20 and 30").
     */
    fun parseMany(raw: String, defaultCurrency: String, today: CalendarDate, accountNames: List<String> = emptyList()): List<ParsedEntry> {
        val text = Numerals.clean(raw)
        val one = listOfNotNull(parse(text, defaultCurrency, today, accountNames))
        val low = text.lowercase()
        if (splitWays.any { it.containsMatchIn(low) } || Regex("""\b(?:between|from)\s+[\d,.]+\s*k?\s+(?:and|to)\s+\d""").containsMatchIn(low)) return one
        val pieces = ArrayList<String>()
        for (piece in low.split(between)) {
            if (piece.isBlank()) continue
            val priced = MoneyFinder.find(piece, defaultCurrency).any { it.amount > 0 }
            // "Lunch with Ali and Omar 500": words without an amount belong to what stands beside them.
            if (!priced && pieces.isNotEmpty()) pieces[pieces.lastIndex] += " $piece" else if (pieces.isNotEmpty() && MoneyFinder.find(pieces.last(), defaultCurrency).none { it.amount > 0 }) pieces[pieces.lastIndex] += " $piece" else pieces += piece
        }
        if (pieces.size < 2) return one
        val read = pieces.mapNotNull { p -> parse(p, defaultCurrency, today, accountNames)?.let { p to it } }
        if (read.size < 2) return one
        val day = read.map { it.second.date }.firstOrNull { it != null && it != today }
        val account = read.firstNotNullOfOrNull { it.second.accountHint }
        val income = read.first().second.kind == EntryKind.INCOME
        return read.map { (p, e) ->
            val saysToday = listOf("today", "اليوم").any { Lexicon.wordAt(p, it) >= 0 }
            e.copy(date = if (e.date == today && !saysToday && day != null) day else e.date, accountHint = e.accountHint ?: account, kind = if (e.kind == EntryKind.EXPENSE && income && Lexicon.paidWords.none { Lexicon.wordAt(p, it) >= 0 }) EntryKind.INCOME else e.kind)
        }
    }

    private val filler = Regex("""\b(?:paid|spent|bought|pay|cost|i|a|the|my|yesterday|today|received|got|for|with|via|iqd|usd|eur)\b|دفعت|اشتريت|دام|کڕیم|أمس|دوێنێ|دينار|دینار|دولار|دۆلار|[$€£,.]""")
    private fun fallbackLabel(rest: String): String? =
        rest.replace(filler, " ").replace(Regex("""\s+"""), " ").trim().take(40).takeIf { it.length > 1 }
}

/** Bank alerts from notifications, SMS or shared text. Returns null for anything non-financial. */
object BankAlertParser {
    private val debit = listOf(
        "purchase", "spent", "debited", "debit", "withdrawn", "withdrawal", "paid", "payment of", "charged", "sent",
        "شراء", "سحب", "خصم", "دفع", "مدين", "تم الشراء", "کڕین", "ڕاکێشان", "بڕدرا", "کەمکرایەوە", "harcama", "çekildi",
    )
    private val credit = listOf(
        "credited", "deposited", "deposit", "received", "salary", "refund", "إيداع", "ايداع", "استلام", "أضيف", "راتب",
        "زیادکرا", "وەرگیرا", "مووچە", "yatırıldı",
    )
    private val transfer = listOf("transfer to your", "own account", "بين حساباتك")
    /** One-time codes, adverts and declined payments must never become transactions. */
    private val ignore = listOf(
        "otp", "one-time", "one time password", "verification code", "do not share", "declined", "failed", "insufficient",
        "رمز التحقق", "رمز", "لا تشارك", "مرفوض", "رفضت", "فشل", "کۆدی", "سەرکەوتوو نەبوو", "offer", "% off", "discount", "خصم يصل", "داشکاندن",
    )
    private val balance = listOf("available balance", "balance", "avl bal", "bal", "الرصيد", "رصيد", "باڵانس", "ماوە", "bakiye")
    private val merchant = listOf(
        Regex("""(?:\bat|@|\bto|لدى|عند|في|لە)\s+([\p{L}\p{N}][\p{L}\p{N}&'*.\- ]{1,40}?)(?=\s+(?:on|using|with|card|ending|ref|بتاريخ|بطاقة|بە)|[.,;\n]|\s*$)"""),
        Regex("""(?:merchant|التاجر|payee)\s*[:\-]\s*([^\n.,;]{2,40})"""),
    )
    private val cardTail = Regex("""(?:card|account|a/c|acct|بطاقة|حساب|کارت)\D{0,20}?(\d{4})(?!\d)""")

    fun parse(raw: String, defaultCurrency: String, today: CalendarDate): ParsedEntry? {
        val text = Numerals.clean(raw).lowercase()
        if (text.length !in 8..1200) return null
        if (ignore.any { if (it.first().isLetter()) Lexicon.wordAt(text, it) >= 0 else it in text }) return null
        val isDebit = firstOf(text, debit)
        val isCredit = firstOf(text, credit)
        if (isDebit < 0 && isCredit < 0) return null

        val balanceAt = firstOf(text, balance)
        val all = MoneyFinder.find(text, defaultCurrency).filter { it.amount > 0 }
        // Card tails, dates and references are bare numbers, so a currency is required.
        val withCurrency = all.filter { it.currency != null }
        if (withCurrency.isEmpty()) return null
        val main = withCurrency.firstOrNull { balanceAt < 0 || it.start < balanceAt } ?: return null
        val after = if (balanceAt >= 0) withCurrency.firstOrNull { it.start > balanceAt && it.start != main.start } else null

        val kind = when {
            transfer.any { it in text } -> EntryKind.TRANSFER
            isCredit >= 0 && (isDebit < 0 || isCredit < isDebit) -> EntryKind.INCOME
            else -> EntryKind.EXPENSE
        }
        val name = merchant.firstNotNullOfOrNull { r ->
            r.findAll(text).map { it.groupValues[1].trim() }.firstOrNull { n ->
                n.any { it.isLetter() } && Lexicon.currencyWords.none { n.startsWith(it.first + " ") } && !n.startsWith("your")
            }
        }
        val date = Regex("""\d{4}-\d{2}-\d{2}|\d{1,2}[/-]\d{1,2}[/-]\d{2,4}""").find(text)?.let { DateParser.parse(it.value) }
            ?.takeIf { it <= today && it >= today.plusDays(-60) }
        return ParsedEntry(
            kind = kind,
            amount = main.amount,
            currency = main.currency ?: defaultCurrency,
            merchant = name?.split(' ')?.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } },
            categoryHint = Lexicon.categoryFor(text),
            date = date ?: today,
            accountHint = cardTail.find(text)?.groupValues?.get(1),
            balanceAfter = after?.amount,
        )
    }

    private fun firstOf(text: String, words: List<String>): Int =
        words.map { Lexicon.wordAt(text, it) }.filter { it >= 0 }.minOrNull() ?: -1
}

/** [amount] is the price of the whole line, and [quantity] how many it was. */
data class ReceiptLine(val name: String, val amount: Long, val categoryHint: String?, val quantity: Int = 1)

data class ParsedReceipt(
    val merchant: String?,
    val date: CalendarDate?,
    val total: Long?,
    val currency: String,
    val lines: List<ReceiptLine>,
    val subtotal: Long? = null,
    val tax: Long = 0,
    val service: Long = 0,
    val tip: Long = 0,
    /** Delivery, packaging and the like. */
    val fees: Long = 0,
    val discount: Long = 0,
) {
    /** Tax, tips or misread lines: whatever the items do not explain. */
    val unallocated: Long? get() = total?.let { it - lines.sumOf { l -> l.amount } }
    val extras: Long get() = tax + service + tip + fees - discount
    /** What is left when everything that was read is added up. Zero means that nothing was missed; above zero a line is missing. */
    val missing: Long? get() = total?.let { it - lines.sumOf { l -> l.amount } - extras }
}

object ReceiptParser {
    private val totalWords = listOf("grand total", "total due", "amount due", "total", "المجموع", "الإجمالي", "الاجمالي", "کۆی گشتی", "کۆ", "toplam")
    private val notItems = listOf(
        "subtotal", "sub total", "sub-total", "tax", "vat", "change", "cash", "card", "visa", "mastercard", "balance", "discount", "tel", "phone",
        "invoice", "receipt", "table", "الباقي", "نقد", "ضريبة", "خصم", "هاتف", "فاتورة", "کاش", "باج",
    )
    private enum class Extra(val words: List<String>) {
        SUBTOTAL(listOf("subtotal", "sub total", "sub-total", "المجموع الفرعي", "المجموع قبل", "کۆی لاوەکی", "ara toplam")),
        TAX(listOf("tax", "vat", "kdv", "ضريبة", "الضريبة", "ضريبه", "باج")), SERVICE(listOf("service charge", "service", "servis", "خدمة", "الخدمة", "رسم الخدمة", "سيرفيس", "خزمەتگوزاری")),
        TIP(listOf("tip", "tips", "gratuity", "بخشيش", "إكرامية", "اكرامية", "بەخشیش")), FEES(listOf("delivery", "delivery fee", "packaging", "cover charge", "توصيل", "التوصيل", "تغليف", "گەیاندن")),
        DISCOUNT(listOf("discount", "coupon", "promo", "promotion", "voucher", "خصم", "الخصم", "كوبون", "داشکاندن", "indirim")),
    }
    private val percentage = Regex("""(\d{1,2}(?:[.,]\d{1,2})?)\s*[%٪]|[%٪]\s*(\d{1,2}(?:[.,]\d{1,2})?)""")
    private val before = Regex("""^(\d{1,3})\s*[xX×*]\s*(.*\p{L}.*)$"""); private val leading = Regex("""^(\d{1,2})\s+(\p{L}.*)$"""); private val after = Regex("""^(.*\p{L}.*?)\s*[xX×*]\s*(\d{1,3})$""")
    private val column = Regex("""^(.*\p{L}.*?)\s+(\d[\d,.]*)\s*[xX×*@]?\s*(\d[\d,.]*)$""")

    /** "2 x Kebab", "Kebab x2", "Kebab 2 12,000": how many it was, and the name without that. */
    private fun counted(name: String, amount: Long, decimals: Int): Pair<String, Int> {
        column.find(name)?.let { m ->
            val (n, a, b) = m.destructured
            for ((many, one) in listOf(a to b, b to a)) { val q = many.toIntOrNull() ?: continue; val price = AmountParser.parse(one.trimEnd('.', ','), decimals) ?: continue; if (q in 1..200 && price * q == amount) return n.trim() to q }
        }
        for (x in listOf(before, leading)) x.find(name)?.let { m -> val q = m.groupValues[1].toInt(); if (q in 1..200 && amount % q == 0L) return m.groupValues[2].trim() to q }
        after.find(name)?.let { m -> val q = m.groupValues[2].toInt(); if (q in 1..200 && amount % q == 0L) return m.groupValues[1].trim() to q }
        return name to 1
    }

    /** Currencies whose smallest note is worth hundreds. */
    private val SMALL_UNITS = setOf("IQD", "IRR", "LBP", "SYP")
    private val trailing = Regex("""^(.*?[\p{L}].*?)\s+(?:[$€£₺]\s*)?(-?\d[\d,.]*)\s*(?:[\p{L}$€£₺.]{1,5})?$""")
    private val items: List<Pair<String, List<String>>> = listOf(
        "Household" to listOf("detergent", "soap", "tissue", "clean", "bleach", "shampoo", "صابون", "مناديل", "منظف", "سابوون", "کلێنکس"),
        "Health" to listOf("vitamin", "panadol", "tablet", "bandage", "دواء", "دەرمان"),
        "Groceries" to listOf("milk", "bread", "rice", "egg", "chicken", "meat", "cheese", "oil", "sugar", "tea", "fruit", "apple", "banana", "tomato", "potato", "water", "juice", "yogurt", "flour",
            "حليب", "خبز", "رز", "بيض", "دجاج", "لحم", "جبن", "زيت", "سكر", "شير", "شیر", "نان", "برنج", "هێلکە", "مریشک", "گۆشت", "پەنیر", "ڕۆن", "شەکر"),
    )

    fun parse(rawLines: List<String>, defaultCurrency: String, today: CalendarDate): ParsedReceipt {
        val lines = rawLines.map { Numerals.clean(it).trim() }.filter { it.isNotEmpty() }
        val whole = lines.joinToString("\n").lowercase()
        // Only a currency beside a figure counts: "Try our new bakery" is not Turkish lira.
        val currency = MoneyFinder.find(whole, defaultCurrency).mapNotNull { it.currency }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: defaultCurrency
        val decimals = Currencies.of(currency).decimals

        var total: Long? = null
        val found = ArrayList<ReceiptLine>()
        val sums = HashMap<Extra, Long>(); val rates = HashMap<Extra, Long>()
        lines.forEachIndexed { i, line ->
            val low = mended(line.lowercase())
            val extra = Extra.entries.firstOrNull { e -> e.words.any { Lexicon.wordAt(low, it) >= 0 } }
            // "Total incl. tax" is the total, and "Tax no. 12345" is the number of the shop.
            if (extra != null && (extra == Extra.SUBTOTAL || totalWords.none { Lexicon.wordAt(low, it) >= 0 }) && !NUMBERS.containsMatchIn(low)) {
                val bare = percentage.replace(line, " ")
                val sum = lastAmount(bare, decimals) ?: lines.getOrNull(i + 1)?.takeIf { l -> l.none { it.isLetter() } && '%' !in l }?.let { lastAmount(it, decimals) }
                val rate = percentage.find(line)?.let { m -> AmountParser.parse(m.groupValues[1].ifEmpty { m.groupValues[2] }, 2) }
                if (sum != null && (currency !in SMALL_UNITS || sum >= 50)) sums[extra] = maxOf(sums[extra] ?: 0L, sum) else if (rate != null) rates[extra] = rate
                if (sum != null || rate != null || extra == Extra.SUBTOTAL) return@forEachIndexed
            }
            val excluded = notItems.any { Lexicon.wordAt(low, it) >= 0 }
            if (!excluded && totalWords.any { Lexicon.wordAt(low, it) >= 0 }) {
                // OCR often puts the figure on the next line.
                val here = lastAmount(line, decimals) ?: lines.getOrNull(i + 1)?.takeIf { l -> l.none { it.isLetter() } }?.let { lastAmount(it, decimals) }
                if (here != null) total = maxOf(total ?: 0L, here)
                return@forEachIndexed
            }
            if (excluded) return@forEachIndexed
            val m = trailing.find(line) ?: return@forEachIndexed
            if (torn(m.groupValues[2], decimals)) return@forEachIndexed
            val amount = AmountParser.parse(m.groupValues[2], decimals) ?: return@forEachIndexed
            val name = m.groupValues[1].trim().trimEnd(':', '-', '.', 'x').trim()
            // "Baghdad Street 14" is an address. Nothing costs 14 dinars.
            if (currency in SMALL_UNITS && amount < 100) return@forEachIndexed
            if (amount <= 0 || name.length < 2 || DateParser.parse(line) != null) return@forEachIndexed
            val (what, many) = counted(name, amount, decimals)
            found += ReceiptLine(what, amount, categoryOf(what), many)
        }
        // The word for the total could not be read, but one of the figures is exactly what the things above it add up to.
        if (total == null && found.size >= 2) {
            val sum = found.sumOf { it.amount }
            val last = found.last().amount
            if (last * 2 == sum && found.size >= 3) { total = last; found.removeAt(found.lastIndex) }
        }
        val cap = total
        val discount = sums[Extra.DISCOUNT] ?: 0L
        var kept: List<ReceiptLine> = if (cap == null) found else found.filter { it.amount <= cap + discount }
        val food = sums[Extra.SUBTOTAL] ?: kept.sumOf { it.amount }
        for ((e, rate) in rates) if (e !in sums) sums[e] = MoneyMath.percentOf(food, rate)
        fun left(l: List<ReceiptLine>, without: Extra? = null) = (cap ?: 0L) - l.sumOf { it.amount } - Extra.entries.filter { it != Extra.SUBTOTAL && it != without }.sumOf { (if (it == Extra.DISCOUNT) -1 else 1) * (sums[it] ?: 0L) }
        if (cap != null && left(kept) != 0L) {
            // Some print the price of one next to the number. The total tells which it is.
            val each = kept.map { it.copy(amount = it.amount * it.quantity) }
            if (left(each) == 0L) kept = each
            // And some print the tax that is in the prices already.
            else for (e in listOf(Extra.TAX, Extra.SERVICE)) if (sums[e] != null && left(kept, e) == 0L) { sums.remove(e); break }
        }
        return ParsedReceipt(
            merchant = lines.take(4).firstOrNull { l -> l.count { it.isLetter() } >= 3 && lastAmount(l, decimals) == null && notItems.none { Lexicon.wordAt(l.lowercase(), it) >= 0 } },
            date = lines.firstNotNullOfOrNull { l -> DateParser.parse(l)?.takeIf { it <= today && it.year >= 2000 } },
            total = total ?: (kept.sumOf { it.amount } + Extra.entries.filter { it != Extra.SUBTOTAL }.sumOf { (if (it == Extra.DISCOUNT) -1 else 1) * (sums[it] ?: 0L) }).takeIf { it > 0 && kept.isNotEmpty() },
            currency = currency,
            lines = kept,
            subtotal = sums[Extra.SUBTOTAL], tax = sums[Extra.TAX] ?: 0, service = sums[Extra.SERVICE] ?: 0, tip = sums[Extra.TIP] ?: 0, fees = sums[Extra.FEES] ?: 0, discount = sums[Extra.DISCOUNT] ?: 0,
        )
    }

    /** A registration number and not an amount. */
    private val NUMBERS = Regex("""\b(no|nr|id|reg|number|trn)\b|رقم|#""")
    private val known: List<String> = (totalWords + notItems.filter { it[0] !in 'a'..'z' }).filter { it.length >= 5 && ' ' !in it }

    /** Print that is read from a photo has a wrong letter now and then: "T0TAL", "المحموع". Only the words that decide what a line means are mended. */
    private fun mended(line: String): String = words.replace(line) { m ->
        val w = m.value
        if (w.length < 5 || w in known) w else known.firstOrNull { slips(it, w) <= if (it.length >= 7) 2 else 1 } ?: w
    }

    /** How many letters are wrong, missing or too many. */
    private fun slips(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 1) return 9
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1); next[0] = i
            for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return row[b.length]
    }
    private val words = Regex("""[\p{L}0]+""")

    private fun categoryOf(name: String): String? {
        val low = name.lowercase()
        return items.firstOrNull { (_, w) -> w.any { it in low } }?.first ?: Lexicon.categoryFor(low)
    }

    /** "15,5" in a currency without small coins is a 15,500 that lost its last figures. A price that is not there is better than a wrong one. */
    private fun torn(amount: String, decimals: Int): Boolean = decimals == 0 && Regex("""\d{1,3}[,.]\d{1,2}""").matches(amount.trimEnd('.', ','))

    private fun lastAmount(line: String, decimals: Int): Long? =
        Regex("""\d[\d,.]*""").findAll(line).lastOrNull()?.value?.trimEnd('.', ',')?.takeIf { !torn(it, decimals) }?.let { AmountParser.parse(it, decimals) }
}
