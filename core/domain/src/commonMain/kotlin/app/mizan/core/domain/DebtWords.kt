package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Recurrence

/** Days as people say them for something that is still to come. */
object FutureDay {
    private val months = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    private val arabic = listOf("كانون الثاني|يناير", "شباط|فبراير", "آذار|اذار|مارس", "نيسان|ابريل|أبريل", "أيار|ايار|مايو", "حزيران|يونيو", "تموز|يوليو", "آب|اب|أغسطس|اغسطس", "أيلول|ايلول|سبتمبر", "تشرين الأول|تشرين الاول|أكتوبر|اكتوبر", "تشرين الثاني|نوفمبر", "كانون الأول|كانون الاول|ديسمبر")

    /** Null when no day is named. A day of the month that is over is the one of the next month. */
    fun read(text: String, today: CalendarDate): CalendarDate? {
        val q = text.lowercase()
        Regex("""\b(\d{4}-\d{2}-\d{2})\b""").find(q)?.let { return runCatching { CalendarDate.parse(it.groupValues[1]) }.getOrNull() }
        Regex("""\b(\d{1,2})/(\d{1,2})/(\d{4})\b""").find(q)?.let { m -> return runCatching { CalendarDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull() }
        if (Regex("""\btoday\b|اليوم""").containsMatchIn(q)) return today
        if (Regex("""\btomorrow\b|غدا|بكرة|باچر""").containsMatchIn(q)) return today.plusDays(1)
        Regex("""\bin\s+(\d{1,3})\s+(day|week|month)s?\b|بعد\s+(\d{1,3})\s+(يوم|أيام|ايام|أسبوع|اسبوع|أسابيع|شهر|أشهر|اشهر)""").find(q)?.let { m ->
            val n = m.groupValues[1].ifEmpty { m.groupValues[3] }.toInt(); val unit = m.groupValues[2].ifEmpty { m.groupValues[4] }
            return when { unit.startsWith("w") || "سب" in unit -> today.plusDays(7 * n); unit.startsWith("m") || "شهر" in unit -> today.plusMonths(n); else -> today.plusDays(n) }
        }
        val at = months.indexOfFirst { Regex("\\b(?:$it|${it.take(3)})\\b").containsMatchIn(q) }.let { if (it >= 0) it else arabic.indexOfFirst { w -> Regex("(?:$w)").containsMatchIn(q) } }
        if (at >= 0) {
            val word = Regex("\\b(?:${months[at]}|${months[at].take(3)})\\b|${arabic[at]}").find(q)!!.range
            val near = q.substring(maxOf(0, word.first - 8), minOf(q.length, word.last + 7))
            val d = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?(?!\d)""").find(near)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..31 } ?: 1
            return CalendarDate.of(today.year, at + 1, 1).withDayClamped(d).let { if (it < today) CalendarDate.of(today.year + 1, at + 1, 1).withDayClamped(d) else it }
        }
        Regex("""\b(\d{1,2})(?:st|nd|rd|th)\b|\bday\s+(\d{1,2})\b|يوم\s+(\d{1,2})""").find(q)?.let { m ->
            val d = m.groupValues.drop(1).first { it.isNotEmpty() }.toInt().takeIf { it in 1..31 } ?: return null
            return today.withDayClamped(d).takeIf { it >= today } ?: today.withDayClamped(1).plusMonths(1).withDayClamped(d)
        }
        return if (Regex("""\bnext month\b|الشهر القادم|الشهر الجاي""").containsMatchIn(q)) today.plusMonths(1) else null
    }
}

/** A price, what of it is paid each month, and for how long, however the three are said. */
class Terms(val total: Figure?, val monthly: Figure?, val months: Int?) {
    companion object {
        private val EACH = Regex("""^\s*(?:iqd|usd|eur|dollars?|dinars?|euros?|دينار|دولار|\$|€)?\s*(?:monthly|a month|per month|each month|every month|/ ?month|شهري|كل شهر|بالشهر|في الشهر)""")
        private val LONG = Regex("""\b(\d{1,3})\s*(months?|years?|payments?|parts?|times|installments?)\b|(\d{1,3})\s*(شهر|أشهر|اشهر|شهور|سنة|سنوات|سنين|دفعة|دفعات|قسط|أقساط)""")

        /** Without the length, so that "in 6 months" is not taken for the day of the first payment. */
        fun undated(q: String): String = Regex("""(?:\b(?:in|over|for)\s+|لمدة\s+)?(?:${LONG.pattern})""").replace(q, " ")

        /** [q] is in lower case. The length is hidden from [figures], so that "9 months" is never nine dinars. */
        fun read(q: String, figures: (String) -> List<Figure>): Terms {
            val long = LONG.findAll(q).firstOrNull { q.getOrNull(it.range.first - 1) != ',' }
            val n = long?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[3] }.toInt() * if (Regex("year|سن").containsMatchIn(m.value)) 12 else 1 }?.takeIf { it in 1..600 }
            val blank = LONG.replace(q) { " ".repeat(it.value.length) }.let { s -> Regex("""\b\d{1,2}(?:st|nd|rd|th)\b|\d{4}-\d{2}-\d{2}""").replace(s) { " ".repeat(it.value.length) } }
            val l = figures(blank).filter { it.amount > 0 }
            val each = l.firstOrNull { EACH.containsMatchIn(blank.substring(it.end)) }
            return Terms(l.firstOrNull { it !== each }, each, n)
        }
    }
}

/**
 * Loans in plain words: "make me a debt of 900,000 and take 100,000 monthly for 9 months", "I lent Sara 200 dollars until 5 March",
 * "Sara paid me back 50". Read before anything else, so that an order to keep a debt never ends as a question about spending.
 */
object DebtWords {
    private const val NEW = """(?:add|make|create|new|set up|open|record|register|track|start|note|give|put|أضف|اضف|سجل|سجّل|اعمل|سوي|أنشئ|انشئ)"""
    private val ORDER = Regex("""^\s*(?:please\s+|can you\s+|could you\s+|i want(?: you)? to\s+|من فضلك\s+)*$NEW(?:\s+(?:me|us|in|لي))?\s+(?:an?\s+|another\s+|new\s+|my\s+)*(?:([\p{L}]+)\s+)?(debts?|loans?|mortgages?|lending|دينا?ً?|قرضا?ً?|سلفة)(?![\p{L}])""")
    private val TOOK = Regex("""^\s*(?:i\s+)?(?:have\s+)?(?:borrowed|took (?:out )?(?:a |an )?(?:[\p{L}]+ )?(?:loan|debt|mortgage)|got (?:a |an )?(?:[\p{L}]+ )?loan)\b|^\s*(?:اقترضت|استلفت|تداينت|أخذت قرض|اخذت قرض)""")
    private val GAVE = Regex("""^\s*(?:i\s+)?(?:have\s+)?(?:lent|loaned)\b|^\s*i gave .{2,30}\ba loan\b|^\s*(?:أقرضت|اقرضت|سلفت|سلّفت|داينت)""")
    private val OWE = Regex("""^\s*i owe\b|\bowes? me\b""")
    private const val STOP = """(?=\s+(?:for|and|of|at|with|starting|until|till|by|over|monthly|every|each|back|a loan|into|from|to|on|في|لمدة|و|كل|حتى)\b|\s*[,.;]|\s+[\d$€]|\s*$)"""
    private val OTHER = Regex("""(?:\bfrom|\bto|\bwith|\bfor|من|إلى|الى|لـ)\s+(?:my\s+(?=\p{L}))?(\p{L}[\p{L}' ]{1,30}?)$STOP""")
    private val PERSON = Regex("""(?:lent|loaned|gave|أقرضت|اقرضت|سلفت|سلّفت|داينت)\s+(?:my\s+)?(\p{L}[\p{L}' ]{1,30}?)$STOP""")
    private val CALLED = Regex("""\b(?:called|named)\s+["“']?([^"”',.]{1,40}?)["”']?$STOP""")
    private val NOBODY = setOf("me", "now", "today", "tomorrow", "it", "this", "that", "my", "salary", "my salary", "cash", "bank", "month", "a month", "next month", "a", "the", "every", "each", "الشهر")

    private fun question(q: String) = q.trimEnd().let { it.endsWith("?") || it.endsWith("؟") } || Regex("""^\s*(?:how|what|who|does|do|if|when|which|should|كم|هل|شكد|ما)\b""").containsMatchIn(q)

    /** A loan that is taken or given, or null when [text] is about something else. [account] finds an account that is named. */
    fun read(text: String, c: FinanceContext, figures: (String) -> List<Figure>, shown: (String) -> String = { it }, account: (String) -> Account? = { null }): Change? {
        val low = text.trim().lowercase().let { if (it.length == text.trim().length) it else text.trim() }
        if (question(low)) return null
        val order = ORDER.find(low)
        val t = Terms.read(low, figures)
        val owe = OWE.containsMatchIn(low) && (t.monthly != null || t.months != null)
        val lent = GAVE.containsMatchIn(low) || order != null && (order.groupValues[2] == "lending" || Regex("""\b(?:owes? me|i gave|i lent|to me|lent to)\b""").containsMatchIn(low)) || owe && "me" in low.substringAfter("owe").take(4)
        if (order == null && !TOOK.containsMatchIn(low) && !lent && !owe) return null
        if (t.total == null && t.monthly == null) return null
        val own = (t.total ?: t.monthly)!!.own
        fun v(f: Figure?) = f?.let { it.own?.amount ?: it.amount }
        val each = v(t.monthly); val said = v(t.total)
        // "Back in 2 months" is a day, "over 2 months" and "in 2 payments" are parts.
        val dated = each == null && Regex("""\b(?:in|after|within)\s+\d{1,3}\s*(?:months?|years?)\b|بعد\s+\d""").containsMatchIn(low) && !Regex("""\b(?:installments?|payments?|parts?|pay(?:ing)? it)\b""").containsMatchIn(low)
        val n = t.months?.takeIf { !dated }
        // "A debt of 100,000, 100,000 a month for 9 months" is nine parts of it.
        val whole = when { said == null -> if (n != null) MoneyMath.mulDiv(each!!, n.toLong(), 1) else each!!; each != null && n != null && n > 1 && said <= each -> MoneyMath.mulDiv(each, n.toLong(), 1); else -> said }
        val part = each ?: n?.let { (whole + it - 1) / it } ?: 0L
        val raw = text.trim()
        fun name(m: MatchResult?): String? = m?.let { raw.substring(it.groups[1]!!.range).trim() }?.takeIf { it.lowercase() !in NOBODY && account(it.lowercase()).let { a -> a == null || !a.name.equals(it, true) } }
        val person = name(CALLED.find(low)) ?: (if (lent) name(PERSON.find(low)) else null) ?: OTHER.findAll(low).firstNotNullOfOrNull(::name)
        val kind = order?.groupValues?.get(1)?.takeIf { it.isNotEmpty() && it !in setOf("me", "a", "new", "personal", "the", "of") }
        val title = person ?: kind?.let { "$it ${order.groupValues[2].removeSuffix("s")}" } ?: shown(if (lent) "Money lent" else if (order?.groupValues?.get(2)?.startsWith("mortgage") == true) "Mortgage" else "Debt")
        val day = FutureDay.read(if (dated) low else Terms.undated(low), c.today)?.takeIf { it >= c.today } ?: if (part > 0) c.today.plusMonths(1) else null
        // An account counts only when it is named, because then money moves as well.
        val place = Regex("""\b(?:into|in|from|to|out of)\s+(?:my |the )?([\p{L} ]{3,30}?)(?:\s+account)?(?=\s*(?:[,.;]|$)|\s+(?:for|and|with|starting|until)\b)""").findAll(low).firstNotNullOfOrNull { m -> account(m.groupValues[1])?.takeIf { a -> Commands.score(Commands.words(m.groupValues[1]), a.name) >= 100 || m.groupValues[1].trim() in setOf("cash", "bank", "card", "wallet") } }
        val d = Debt(name = title.replaceFirstChar { it.uppercase() }.take(60), balance = whole, aprBps = Regex("""(\d{1,2}(?:[.,]\d{1,2})?)\s*(?:%|percent)""").find(low)?.let(Commands::hundredths) ?: 0, minimum = if (part in 1..whole) part else 0, original = whole, lent = lent, currency = own?.currency.orEmpty(), openedOn = c.today, nextDue = day, dueDay = day?.day ?: 0, payAccountId = place?.id)
        return if (place != null) Change.Loan(d, place.id, place.name) else Change.Row(null, d)
    }

    private val BACK = Regex("""\b(?:paid|payed|pays|gave|given|sent)\s+(?:me\s+|it\s+|the money\s+)?back\b|\b(?:paid|gave|sent)\s+me\b|\breturned\b|\brepaid\b|\bmark(?:ed)?\b.*\b(?:re)?paid\b|\bcollect(?:ed)?\b|رجع|سدد|سدّد|رد لي|ارجع""")
    private val PAYING = Regex("""^\s*(?:i\s+)?(?:pay|paid|repay|repaid|settle|settled|mark|clear|ادفع|دفعت|سددت|سدد)(?![\p{L}])""")

    /** A payment of a loan that is there already, or money that came back. */
    fun repay(text: String, c: FinanceContext, lent: List<Debt>, figures: (String) -> List<Figure>, account: (String) -> Account?, spending: Account?): Change? {
        val q = text.trim().lowercase()
        if (question(q)) return null
        val said = Commands.words(q)
        fun pick(l: List<Debt>) = l.filter { it.balance > 0 }.map { it to Commands.score(said, it.name) }.filter { it.second >= 100 }.maxByOrNull { it.second }?.first
        val back = BACK.containsMatchIn(q); val paying = PAYING.containsMatchIn(q)
        val aboutDebt = Regex("""\b(?:debts?|loans?|mortgage|owed?|off)\b|دين|قرض""").containsMatchIn(q)
        val theirs = if (back) pick(lent) else null
        val mine = if (theirs != null || !paying && !back) null else (if (aboutDebt || back) c.debts.filter { it.balance > 0 && it.accountId == null }.let { l -> pick(l) ?: l.singleOrNull()?.takeIf { aboutDebt } } else pick(c.debts)?.takeIf { figures(q).isEmpty() })
        val x = theirs ?: mine ?: return null
        val f = figures(q).firstOrNull { it.amount > 0 }
        val left = x.own?.balance ?: x.balance
        val amount = when { f == null -> if (back || Regex("""\b(?:all|off|everything|whole|settled?|clear)\b|كل""").containsMatchIn(q)) left else x.own?.let { o -> if (o.minimum in 1 until o.balance) o.minimum else o.balance } ?: x.installment
            x.own == null -> f.amount; f.own?.currency == x.currency -> f.own.amount; else -> MoneyMath.mulDiv(x.own.balance, f.amount, maxOf(1L, x.balance)) }
        val place = Regex("""\b(?:from|into|to|in)\s+(?:my |the )?([\p{L} ]{3,30}?)(?:\s+account)?\s*$""").find(q)?.let { account(it.groupValues[1]) }
        val from = place ?: c.balances.firstOrNull { it.account.id == x.payAccountId }?.account ?: spending ?: return null
        return Change.PayDebt(x.id, x.name, minOf(amount, left), x.currency, x.lent, from.id, from.name)
    }
}

/** Things that should happen by themselves from now on, in plain words. */
object RuleWords {
    private val WHEN = listOf(
        Regex("""^\s*(?:please\s+)?(?:whenever|when|if|every time|each time|any time|anytime)\s+(?:i\s+)?(?:(?:buy|bought|pay|paid|spend|spent|shop|order|eat|get)(?:\s+(?:something|anything|food|money))?(?:\s+(?:at|from|for|in|on|to))?|(?:the\s+|an?\s+)?(?:payee|shop|name|entry|expense|purchase|payment)\s+(?:is|contains|has|says|is from|from|at)|(?:something|it)\s+(?:is|comes)\s+from)\s+(.+?),?\s+(?:then\s+)?(?:always\s+)?(?:put|file|categorize|categorise|sort|mark|book|count|log|move|add|it goes|it should go|it is|that is)(?:\s+(?:it|them|that|this))?\s+(?:as|in|into|under|to)\s+(.+)$"""),
        Regex("""^\s*(?:please\s+)?(?:categorize|categorise|file|sort|classify|count|treat|put)\s+(?:all\s+|every\s+|everything from\s+|anything from\s+|purchases (?:at|from)\s+|expenses (?:at|from)\s+)*(.+?)\s+(?:as|in|into|under)\s+(.+?)\s+(?:from now on|always|automatically|every time|by itself|in the future)$"""),
        Regex("""^\s*(?:(?:add|make|create|set up|new)\s+(?:me\s+)?)?(?:an?\s+|new\s+|automatic\s+|auto\s+)*rule\s*(?:that|to|for|which|:|-)?\s*(?:puts?\s+|sorts?\s+|files?\s+|categorizes?\s+|always\s+)*(.+?)\s*(?:->|→|=>|\b(?:goes to|go to|in|into|under|as|to)\b)\s*(.+)$"""),
        Regex("""^\s*(?:كل ما|كلما|عندما|إذا|اذا)\s+(?:اشتريت|أشتري|اشتري|دفعت|أدفع|ادفع|صرفت)\s+(?:من|في|ل|الى|إلى)?\s*(.+?)\s*(?:،|,)?\s*(?:ضعه|ضعها|صنفه|صنّفه|احسبه|سجله)\s+(?:في|تحت|ضمن|ك)\s+(.+)$"""),
    )
    private const val TURN = """(?:every|each)\s+(day|week|month|year|\d{1,2} months)|(monthly|weekly|yearly|daily)|كل\s+(يوم|أسبوع|اسبوع|شهر|سنة)|(شهريا|شهريًا|أسبوعيا)"""

    fun rule(text: String, category: (String) -> Category?): Rule? {
        val q = text.trim().trimEnd('.', '!').lowercase().let { if (it.length == text.trim().trimEnd('.', '!').length) it else return null }
        for (r in WHEN) {
            val m = r.find(q) ?: continue
            val name = text.trim().substring(m.groups[1]!!.range).trim(' ', ',', '"', '\'', '“', '”').take(60)
            val to = category(m.groupValues[2].removePrefix("the ").removeSuffix(" category").trim()) ?: return null
            if (name.isNotEmpty() && figureless(name)) return Rule(name = name, payeeContains = name, setCategoryId = to.id)
        }
        return null
    }
    private fun figureless(s: String) = s.none(Char::isDigit) || s.any(Char::isLetter)

    /** "Every month on the 5th move 100,000 to savings", "pay 500,000 rent every month". */
    fun repeated(text: String, c: FinanceContext, figures: (String) -> List<Figure>, spending: Account?, account: (String) -> Account?, category: (String) -> Category?, inside: (Account, Long) -> Long): RecurringItem? {
        val q = text.trim().trimEnd('.', '!').lowercase()
        if (q.endsWith("?") || q.endsWith("؟")) return null
        val turn = Regex(TURN).find(q) ?: return null
        val verb = Regex("""\b(move|transfer|put|save|send|deposit|pay|spend|deduct|take|log|record|add)\b|(انقل|حوّل|حول|ضع|ادفع|اخصم|وفر)""").find(q) ?: return null
        val order = Regex("""^\s*(?:please\s+|can you\s+|i want(?: you)? to\s+)*(?:every|each|automatically|auto|كل|move|transfer|put|save|send|deposit|pay|deduct|take|log|record|انقل|حوّل|حول|ادفع|اخصم)(?![\p{L}])""")
        if (!order.containsMatchIn(q) || '%' in q || Regex("""\b(?:goal|limit|budget|loan|debt|subscription|bill|installment)\b""").containsMatchIn(q)) return null
        val blank = Regex("""\b\d{1,2}(?:st|nd|rd|th)\b|\b\d{1,2} months\b""").replace(q) { " ".repeat(it.value.length) }
        val f = figures(blank).firstOrNull { it.amount > 0 } ?: return null
        val (frequency, every) = turn.value.let { w -> when { Regex("day|dail|يوم").containsMatchIn(w) -> Frequency.DAILY to 1; Regex("week|سبوع").containsMatchIn(w) -> Frequency.WEEKLY to 1; Regex("year|سنة").containsMatchIn(w) -> Frequency.YEARLY to 1; else -> Frequency.MONTHLY to (Regex("""\d+""").find(w)?.value?.toInt() ?: 1) } }
        val next = FutureDay.read(q, c.today)?.takeIf { it >= c.today } ?: c.today
        val from = Regex("""\bfrom\s+(?:my |the )?([\p{L} ]{3,30}?)(?=\s+(?:to|into|every|each|on|for)\b|\s*$)""").find(q)?.let { account(it.groupValues[1]) } ?: spending ?: return null
        val to = Regex("""\b(?:to|into|in)\s+(?:my |the )?([\p{L} ]{3,30}?)(?:\s+account)?(?=\s+(?:every|each|on|from|monthly|weekly)\b|\s*,|\s*$)|(?:إلى|الى|في)\s+([\p{L} ]{3,30})""").find(q)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
        val beat = Recurrence(frequency, every, next)
        val moves = verb.value in setOf("move", "transfer", "put", "save", "send", "deposit", "انقل", "حوّل", "حول", "ضع", "وفر")
        val target = to?.let(account)?.takeIf { it.id != from.id } ?: if (moves && Regex("""saving|ادخار""").containsMatchIn(q)) c.balances.map { it.account }.firstOrNull { it.savings && !it.archived && it.id != from.id } else null
        val amount = inside(from, f.amount)
        val foreign = f.own?.takeIf { it.currency != from.currency }
        if (moves) return target?.let { RecurringItem(name = it.name, type = TxType.TRANSFER, amount = amount, accountId = from.id, toAccountId = it.id, recurrence = beat, nextDate = next, autoPost = true, foreign = foreign) }
        val name = q.removeRange(f.start, f.end).replace(Regex(TURN), " ").replace(Regex("""\b(?:please|pay|spend|deduct|take|log|record|add|for|on|the|of|my|from|to|at|iqd|usd|dinars?|dollars?|automatically|auto|and|starting|today|tomorrow|\d{1,2}(?:st|nd|rd|th)?)\b|دينار|دولار|ادفع|اخصم|\$"""), " ").replace(Regex("\\s+"), " ").trim(' ', ',')
            .let { n -> if (from.name.lowercase() in n) n.replace(from.name.lowercase(), " ").trim() else n }
        if (name.isEmpty() || name.length > 40) return null
        val place = category(name)
        return RecurringItem(name = name.replaceFirstChar { it.uppercase() }, type = TxType.EXPENSE, amount = amount, accountId = from.id, categoryId = place?.id, recurrence = beat, nextDate = next, autoPost = Regex("automatic|auto|deduct|take|اخصم").containsMatchIn(q), foreign = foreign)
    }
}
