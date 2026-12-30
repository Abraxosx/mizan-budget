package app.mizan.core.domain

import app.mizan.core.math.MoneyMath

/** What somebody says instead of tapping a button that is already on the screen. */
enum class SpokenOrder { APPLY, UNDO, STOP;
    companion object {
        private val apply = setOf("apply", "apply it", "yes", "yes please", "yes apply", "yes apply it", "do it", "ok", "okay", "confirm", "save it", "go ahead", "sure", "نعم", "اي", "أي", "طبق", "طبقه", "نفذ", "موافق", "اوكي", "تمام", "احفظ", "بەڵێ", "باشە", "جێبەجێی بکە")
        private val undo = setOf("undo", "undo it", "undo that", "take it back", "take that back", "تراجع", "رجعه", "الغيه", "الغي التغيير", "بیگەڕێنەوە")
        private val stop = setOf("stop", "stop talking", "be quiet", "quiet", "enough", "thanks that's all", "that's all", "goodbye", "bye", "توقف", "اسكت", "كافي", "خلص", "مع السلامة", "بەسە", "ڕاوەستە")
        /** Only the whole sentence counts: "yes, and how much is left" is a question. */
        fun of(text: String): SpokenOrder? {
            val t = text.lowercase().replace(Regex("[^\\p{L}\\p{N}' ]"), " ").replace(Regex("\\s+"), " ").trim()
            return when (t) { in stop -> STOP; in undo -> UNDO; in apply -> APPLY; else -> null }
        }
    }
}

/** Makes a written answer pleasant to hear. */
object Spoken {
    private val codes = mapOf(
        "IQD" to ("dinars" to "دينار"), "USD" to ("dollars" to "دولار"), "EUR" to ("euros" to "يورو"), "TRY" to ("lira" to "ليرة"), "GBP" to ("pounds" to "جنيه"), "SAR" to ("riyals" to "ريال"), "AED" to ("dirhams" to "درهم"), "KWD" to ("Kuwaiti dinars" to "دينار كويتي"), "JOD" to ("Jordanian dinars" to "دينار أردني"),
    )

    /** Bullets, arrows and pictures are not read out, currencies get their names, and a long answer is cut after a whole sentence. */
    fun clean(text: String, language: String, limit: Int = 420): String {
        val arabic = language != "en"
        var t = text.replace('\u00A0', ' ').replace('\u202F', ' ')
        for ((code, names) in codes) t = t.replace(Regex("(?<![A-Za-z])$code(?![A-Za-z])"), if (arabic) names.second else names.first)
        t = t.replace("د.ع", "دينار").replace(Regex("\\$\\s?([\\d,.]+)"), "$1 " + if (arabic) "دولار" else "dollars").replace(Regex("€\\s?([\\d,.]+)"), "$1 " + if (arabic) "يورو" else "euros")
        t = t.replace("→", if (arabic) " إلى " else " to ").replace(Regex("[•·|*_#\"“”]"), ", ").replace(Regex("[\\u2066-\\u2069\\u200E\\u200F]"), "")
        t = t.replace(Regex("[\\p{So}\\p{Cs}\\uFE0F]"), "").replace(Regex("\\s*\\n+\\s*"), ". ").replace(Regex("\\.(\\s*\\.)+"), ".").replace(Regex("(,\\s*)+,"), ",").replace(Regex("\\s+([.,!?])"), "$1").replace(Regex("[ \\t]+"), " ").trim(' ', ',')
        if (t.length <= limit) return t
        val end = Regex("[.!?؟](?=\\s)").findAll(t.take(limit)).lastOrNull()?.range?.last ?: t.take(limit).lastIndexOf(' ')
        return t.take(maxOf(1, end + 1)).trim()
    }
}

/** Requests that lead to a page or prepare something there: a shared bill from the last receipt, the documents, the subscriptions. */
object AppTasks {
    private val price = Regex("\\b(?:price|prices|cost|costs|how much (?:is|are|does)|rate|today|now|worth)\\b|سعر|اسعار|أسعار|بكم|كم|اليوم|الان|الآن")
    // "Should I buy gold?" and "my gold" are other questions.
    private val advice = Regex("\\b(?:should|buy|sell|invest|my|i have|afford|spend|spent|save|limit|color|colour|theme)\\b|اشتري|أشتري|ابيع|أبيع|استثمر|عندي|ذهبي")
    private val live: List<Triple<Regex, String, Msg>> = listOf(
        Triple(Regex("\\b(?:gold|silver|karat|carat|mithqal|mesqal)\\b|الذهب|ذهب|الفضة|فضة|مثقال|عيار"), "assets?focus=gold", Msg("Here are today's prices of gold and silver, by karat and by mithqal.")),
        Triple(Regex("\\b(?:dollar|dollars|usd|exchange rate|exchange rates)\\b|الدولار|دولار|سعر الصرف"), "rates", Msg("Here is what the dollar costs today.")),
        Triple(Regex("\\b(?:bitcoin|btc|ethereum|eth|crypto)\\b|بتكوين|بيتكوين"), "assets", Msg("Your coins and their prices are on this page.")),
    )

    /** "How much is gold today?" has a page of its own with the figures of this hour, so it opens. */
    fun live(question: String): CopilotAnswer? {
        val q = KnowledgeBase.fold(question.lowercase())
        if (!price.containsMatchIn(question.lowercase()) && !price.containsMatchIn(q) || advice.containsMatchIn(question.lowercase())) return null
        val (_, route, text) = live.firstOrNull { it.first.containsMatchIn(question.lowercase()) } ?: return null
        return CopilotAnswer(listOf(text), proposals = listOf(ActionProposal.Open(Msg("Open it again"), route)), go = route)
    }

    private val people = Regex("(\\d{1,2}|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)[- ]*(?:person|people|persons|friends|of us|guests|اشخاص|أشخاص|شخص|نفر|کەس)")
    private val words = listOf("two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
    private val outing = Regex("\\b(?:outing|split (?:the|my|a|this) (?:bill|receipt|dinner|lunch)|shared bill|bill with friends)\\b|طلعة|قس[مّ]+ (?:ال)?فاتورة|فاتورة مشتركة|دابەشکردنی پسوولە")
    private val make = Regex("\\b(?:create|make|start|open|new|add|split|begin)\\b|سوي|اعمل|أنشئ|انشئ|ابدأ|افتح|قس|دروست")
    private val receipt = Regex("\\breceipt\\b|\\bscan(?:ned)?\\b|وصل|فاتورتي|الفاتورة الاخيرة|آخر فاتورة|اخر فاتورة|پسوولە")
    private val open = Regex("^(?:please )?(?:open|show|show me|go to|take me to)(?: me)?(?: my| the)? |^(?:افتح|اعرض|روح الى|اذهب الى) ")
    private val pages = listOf(
        listOf("ids vault", "id vault", "vault", "passport", "documents", "ids", "جواز", "وثائق", "هويات") to ("vault" to "IDs Vault"),
        listOf("loyalty", "gift card", "loyalty cards", "shop cards", "بطاقات") to ("cards" to "Loyalty & gift cards"),
        listOf("receipts", "receipt vault", "warranties", "وصولات") to ("receipts" to "Receipts and warranties"),
        listOf("outings", "my outings", "طلعات") to ("outings" to "My outings"), listOf("group costs", "groups", "مجموعات") to ("groups" to "Group costs"),
        listOf("subscriptions", "اشتراكات") to ("subscriptions" to "Subscriptions"), listOf("installments", "circles", "اقساط", "أقساط") to ("commitments" to "Installments and circles"),
        listOf("payday", "يوم الراتب") to ("payday" to "Payday"), listOf("divide money", "divide my money", "divide my income", "money divider", "تقسيم المال", "قسم المال") to ("divide" to "Divide money"),
    )

    /** The pages a sentence is about. */
    fun about(question: String, places: List<Named>, shown: (String) -> String = { it }): List<Named> = Catalog.find(question, places, Catalog.places, shown)

    /** [places] is every page of the app, so that "open" leads anywhere. */
    fun read(question: String, c: FinanceContext, places: List<Named> = emptyList(), shown: (String) -> String = { it }): CopilotAnswer? {
        val q = question.map { c -> if (c in '٠'..'٩') '0' + (c - '٠') else if (c in '۰'..'۹') '0' + (c - '۰') else c }.joinToString("").lowercase().trim().trimEnd('.', '!', '?', '؟')
        val n = people.find(q)?.groupValues?.get(1)?.let { it.toIntOrNull() ?: (words.indexOf(it) + 2) }?.coerceIn(2, 50)
        if (outing.containsMatchIn(q) && make.containsMatchIn(q) || n != null && make.containsMatchIn(q) && receipt.containsMatchIn(q)) {
            val from = receipt.containsMatchIn(q)
            val route = "outings?people=${n ?: 2}&receipt=${if (from) 1 else 0}"
            return CopilotAnswer(
                listOf(if (from) Msg("I will start a shared bill for %1 people with the lines of your last receipt.", Arg.Count((n ?: 2).toLong())) else Msg("I will start a shared bill for %1 people.", Arg.Count((n ?: 2).toLong()))),
                proposals = listOf(ActionProposal.Open(Msg("Start the shared bill"), route)),
            )
        }
        live(q)?.let { return it }
        open.find(q)?.let { m ->
            val what = q.substring(m.range.last + 1).trim()
            pages.firstOrNull { (names, _) -> what in names || names.any { it.length > 4 && what.startsWith(it) } }?.let { (_, to) -> return CopilotAnswer(listOf(Msg("Here it is.")), proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term(to.second)), to.first)), go = to.first) }
            // Only a page and nothing else: "show my spending by shop" is a question.
            Catalog.find(what, places, Catalog.places, shown).singleOrNull()?.takeIf { x -> (listOf(x.name, shown(x.name)) + Catalog.places[x.id].orEmpty()).any { KnowledgeBase.fold(it.lowercase()).removePrefix("ال") == KnowledgeBase.fold(what).removePrefix("ال").removeSuffix(" page").removeSuffix(" screen") } }
                ?.let { x -> return CopilotAnswer(listOf(Msg("Here it is.")), proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term(x.name)), x.id)), go = x.id) }
        }
        if (Regex("subscription|اشتراك").containsMatchIn(q) && Regex("cost|much|total|year|month|pay|كم|شكد|سنة|شهر").containsMatchIn(q)) {
            val l = c.recurring.filter { it.id > 0 && it.active && it.subscription && it.type == TxType.EXPENSE }.ifEmpty { return null }
            val year = l.associateWith { c.toBase(it.accountId, BillInsight.yearly(it.amount, it.recurrence)) }
            val sum = MoneyMath.sum(year.values.toList())
            return CopilotAnswer(
                listOf(Msg("Your subscriptions cost %1 a month. That is %2 a year.", Arg.Money(sum / 12), Arg.Money(sum))),
                year.entries.sortedByDescending { it.value }.take(8).map { Breakdown(it.key.name, it.value / 12) }, proposals = listOf(ActionProposal.Open(Msg("Open %1", Arg.Term("Subscriptions")), "subscriptions")),
            )
        }
        return null
    }
}
