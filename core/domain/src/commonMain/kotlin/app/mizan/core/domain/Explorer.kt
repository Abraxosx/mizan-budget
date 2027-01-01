package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.SavingsMonth
import app.mizan.core.math.StatsMath
import app.mizan.core.math.TimeRanges

/** Finished months carried on into the future, with the usual ups and downs as a low and a high line. */
object Projection {
    /** How far from the middle nine out of ten years of ordinary ups and downs would end, in hundredths of the spread. */
    private const val WIDTH = 164L
    const val MONTHS_LOOKED_AT = 12

    private fun root(v: Long): Long {
        if (v <= 0) return 0
        var x = v; var y = x / 2 + 1
        while (y < x) { x = y; y = (x + v / x) / 2 }
        return x
    }

    /** How much single months differ from their average. */
    fun spread(months: List<Long>): Long {
        if (months.size < 2) return 0
        val mean = StatsMath.mean(months)
        val away = months.map { MoneyMath.abs(it - mean) }
        // Squares of large amounts do not fit, so everything is made smaller first.
        val unit = maxOf(1L, away.max() / 1_000_000)
        return root(away.sumOf { (it / unit) * (it / unit) } / (months.size - 1)) * unit
    }

    /**
     * Adds up the usual month [ahead] times, beginning at [start]. Null without a finished month. A single month says nothing
     * about ups and downs, so a fifth of it is taken.
     */
    fun of(finished: List<Long>, ahead: Int, today: CalendarDate, start: Long = 0, floor: Long? = null): List<ChartPoint>? {
        val l = finished.takeLast(MONTHS_LOOKED_AT)
        if (l.isEmpty() || ahead < 1) return null
        val mean = StatsMath.mean(l)
        // Months that were all alike promise nothing: a tenth is the least that life changes.
        val spread = if (l.size < 2) MoneyMath.abs(mean) / 5 else maxOf(spread(l), MoneyMath.abs(mean) / 10)
        val first = today.withDayClamped(1)
        return (0..ahead).map { i ->
            val middle = MoneyMath.add(start, MoneyMath.mulDiv(mean, i.toLong(), 1))
            // Good and bad months partly cancel each other out: the doubt grows with the root of the time.
            val doubt = MoneyMath.mulDiv(MoneyMath.mulDiv(spread, WIDTH, 100), root(i * 10_000L), 100)
            fun kept(v: Long) = if (floor == null) v else maxOf(floor, v)
            ChartPoint(kept(middle), first.plusMonths(i), planned = i > 0, low = kept(middle - doubt), high = kept(middle + doubt))
        }
    }
}

/**
 * Answers that look things up in all of the person's own records (entries, notes, lists, shortcuts, limits, the family, settings)
 * and the pictures that look ahead. Null when a question is not one of these.
 */
internal class Explorer(private val book: Copilot) {
    private fun has(q: String, words: List<String>, whole: Boolean = true) = words.any { Copilot.hits(q, it, whole) }
    private fun open(name: String, route: String) = ActionProposal.Open(Msg("Open %1", Arg.Term(name)), route)

    fun answer(q: String, c: FinanceContext, r: Records): CopilotAnswer? {
        if (EXPLAIN.containsMatchIn(q)) return null
        if (has(q, PACE)) return pace(q, c)
        ahead(q)?.let { return projection(q, it, c) }
        if (has(q, COMPARE) && has(q, TIMES, false) && !has(q, listOf("income", "دخل"))) return book.compare(q, c)
        family(q, c, r)?.let { return it }
        val drawing = ChartMaker.drawing(q) || ChartMaker.divided(q)
        if (drawing) return null
        return limit(q, c) ?: shortcuts(q, c, r) ?: shopping(q, r) ?: settings(q, r) ?: contributions(q, c, r) ?: entries(q, c, r)
    }

    /** Months to look ahead when a projection is asked for. */
    private fun ahead(q: String): Int? {
        val word = has(q, PROJECT, false)
        val m = Regex("""(\d{1,2}|one|two|three|five|ten|\b(?:an?|next|the))[\s-]+(year|month)s?""").find(q) ?: Regex("""(\d{1,2})\s*(سنوات|سنة|أشهر|شهر)""").find(q)
        val named = m != null && Regex("""\b(?:next|coming|over the|in the|ahead)\b""").containsMatchIn(q)
        if (!word && !(named && ChartMaker.drawing(q) && has(q, SAVED + SPENT + WORTH, false))) return null
        // A plain forecast is about the balance and has its own answer.
        if (has(q, listOf("forecast", "توقع"), false) && !has(q, PROJECT.drop(1), false) && !has(q, SAVED + SPENT + WORTH, false)) return null
        val n = when (val w = m?.groupValues?.get(1)) { null -> return 12; "one", "a", "an", "next", "the" -> 1; "two" -> 2; "three" -> 3; "five" -> 5; "ten" -> 10; else -> w.toInt() }
        return (if (m.groupValues[2] == "year" || m.groupValues[2].startsWith("سن")) n * 12 else n).coerceIn(1, 240)
    }

    private fun projection(q: String, months: Int, c: FinanceContext): CopilotAnswer {
        val a = c.analytics
        val finished = a.months(c.today, Projection.MONTHS_LOOKED_AT + 1).dropLast(1).dropWhile { it.income == 0L && a.spend(it.month) == 0L }
        val time = if (months % 12 == 0) Msg("Looking ahead: %1 years.", Arg.Count(months / 12L)) else Msg("Looking ahead: %1 months.", Arg.Count(months.toLong()))
        if (finished.isEmpty()) return CopilotAnswer(listOf(Msg("I need one finished month of entries to look ahead.")))
        val about = has(q, SPENT, false) && !has(q, SAVED, false)
        val subject = if (about || !has(q, SAVED + WORTH, false)) book.categoriesIn(book.withoutShop(q, c), c.categories).firstOrNull() else null
        val worth = subject == null && has(q, WORTH, false)
        val month = when {
            subject != null -> finished.map { a.spendIn(it.month, listOf(subject.id)) }
            about -> finished.map { a.spend(it.month) }
            worth || !a.savesAnything || has(q, listOf("left over", "kept"), false) -> finished.map { a.kept(it.month) }
            else -> finished.map { a.saved(it.month) }
        }
        val points = Projection.of(month, months, c.today, if (worth) c.netWorth else 0, if (about || subject != null) 0 else null)!!
        val end = points.last()
        val usual = StatsMath.mean(month.takeLast(Projection.MONTHS_LOOKED_AT))
        return CopilotAnswer(
            listOf(
                if (subject != null) Msg("You spend %1 a month on %2 on average.", Arg.Money(usual), Arg.Term(subject.name)) else if (about) Msg("You spend %1 a month on average.", Arg.Money(usual)) else if (usual >= 0) Msg("On average %1 a month is left over.", Arg.Money(usual)) else Msg("On average you spend %1 a month more than you receive.", Arg.Money(-usual)),
                time,
                if (worth) Msg("Expected net worth at the end: %1, between %2 and %3.", Arg.Money(end.value), Arg.Money(end.low), Arg.Money(end.high)) else Msg("Expected in all: %1, between %2 and %3.", Arg.Money(end.value), Arg.Money(end.low), Arg.Money(end.high)),
                Msg("The band follows how much your months have differed so far. It is an estimate, not a promise."),
            ),
            chart = AnswerChart(AnswerChart.Kind.BAND, points), made = true, proposals = listOf(open("Outlook", "outlook")),
            next = listOf("Projection of my savings for 5 years", "Projection of my spending for 1 year", "Projection of my net worth for 5 years").filterNot { it.lowercase() == q.trim() }.take(2),
        )
    }

    /** What was spent day by day against an even way to the limit. */
    private fun pace(q: String, c: FinanceContext): CopilotAnswer {
        val p = c.period
        val one = book.categoriesIn(book.withoutShop(q, c), c.categories).firstOrNull()
        val lines = c.analytics.linesIn(p).filter { !it.isIncome && (one == null || it.categoryId == one.id || c.analytics.topLevel(it.categoryId) == one.id) }
        val passed = p.dayIndex(c.today)
        var sum = 0L
        val points = (0 until passed).map { i -> p.start.plusDays(i).let { d -> sum += lines.filter { it.date == d }.sumOf { it.spend }; ChartPoint(sum, day = d, look = Look(Period(d, d), listOfNotNull(one?.id), type = TxType.EXPENSE)) } }
        val own = one?.let { x -> c.budgets.firstOrNull { it.budget.categoryIds.singleOrNull() == x.id }?.status?.available }
        if (one != null && own == null) return CopilotAnswer(listOf(Msg("%1 has no monthly limit.", Arg.Term(one.name)), Msg("You spent %1 on %2.", Arg.Money(sum), Arg.Term(one.name)), book.span(p)), next = listOf("Burn-down pace of this month"))
        // Without a category it is everything that can be spent until the end of the period.
        val target = own ?: maxOf(0L, MoneyMath.add(c.safe.total, c.safe.input.spent))
        if (target <= 0) return CopilotAnswer(listOf(Msg("Nothing recorded for this period yet."), book.span(p)))
        val even = MoneyMath.mulDiv(target, passed.toLong(), p.days.toLong())
        val end = MoneyMath.mulDiv(sum, p.days.toLong(), passed.toLong())
        val messages = arrayListOf(
            Msg("You have used %1 of %2 after %3 of %4 days.", Arg.Money(sum), Arg.Money(target), Arg.Count(passed.toLong()), Arg.Count(p.days.toLong())),
            if (sum > even) Msg("That is %1 more than an even pace.", Arg.Money(sum - even)) else Msg("That is %1 less than an even pace.", Arg.Money(even - sum)),
        )
        messages += if (sum > target) Msg("The limit is already used up.")
        else if (end > target) Msg("At this speed it runs out around %1.", Arg.Day(p.start.plusDays(MoneyMath.mulDiv(target, passed.toLong(), sum).toInt().coerceIn(0, p.days - 1)))) else Msg("At this speed about %1 is left at the end.", Arg.Money(target - end))
        return CopilotAnswer(messages, chart = AnswerChart(AnswerChart.Kind.PACE, points, target = target, days = p.days), made = true, next = listOf("Compare with last month"))
    }

    private fun family(q: String, c: FinanceContext, r: Records): CopilotAnswer? {
        val members = has(q, MEMBERS, false)
        if (!members && !has(q, FAMILY)) return null
        val f = r.family ?: return if (members) CopilotAnswer(listOf(Msg("You have no family space yet.")), proposals = listOf(open("Family", "family"))) else null
        val p = book.rangeOf(q, c)
        val report = FamilyReport(f, p)
        fun name(id: String) = f.members[id]?.name.orEmpty()
        val color = f.members.keys.withIndex().associate { (i, id) -> id to i }
        val money = { v: Long -> Arg.Money(v, f.currency) }
        if (report.expenses == 0L && report.income == 0L) return book.nothing(p)
        val months = has(q, listOf("month", "شهر"), false) && members && !book.rangeSaid(q)
        val chart = when {
            months -> {
                val who = f.active.map { it.id }
                val all = (5 downTo 0).map { TimeRanges.monthOf(c.today.withDayClamped(1).plusMonths(-it)) }.map { m -> m to FamilyReport(f, m).byMember.toMap() }.dropWhile { it.second.isEmpty() }
                AnswerChart(AnswerChart.Kind.BARS, all.map { (m, by) -> ChartPoint(by.values.sum(), m.start, parts = who.map { by[it] ?: 0L }) }, names = who.map(::name), colors = who.map { 0 })
            }
            else -> (if (members || !has(q, listOf("category", "categories", "الفئات", "فئة"), false)) report.byMember.map { (id, v) -> ChartPoint(v, label = name(id)) } else report.byCategory.map { (n, v) -> ChartPoint(v, label = n) }).take(8).let { l -> AnswerChart(if (has(q, listOf("pie", "donut", "ring", "دائري")) && l.size > 1) AnswerChart.Kind.RING else AnswerChart.Kind.RANKED, l) }
        }
        val top = report.byMember.firstOrNull()
        return CopilotAnswer(
            listOfNotNull(
                Msg("Your family spent %1 and received %2.", money(report.expenses), money(report.income)),
                top?.takeIf { report.byMember.size > 1 }?.let { Msg("Highest: %1 with %2.", Arg.Text(name(it.first)), money(it.second)) }, book.span(p),
            ),
            chart = chart.takeIf { it.points.isNotEmpty() }, proposals = listOf(open("Family", "family")), next = listOf("Family spending by member and month", "Family spending by category"),
        )
    }

    private fun limit(q: String, c: FinanceContext): CopilotAnswer? {
        if (!has(q, LIMIT)) return null
        val one = book.categoriesIn(book.withoutShop(q, c), c.categories).firstOrNull() ?: return if (c.budgets.isEmpty()) null else book.budgetStatus(c)
        val b = c.budgets.firstOrNull { one.id in it.budget.categoryIds } ?: return CopilotAnswer(listOf(Msg("%1 has no monthly limit.", Arg.Term(one.name))), proposals = listOf(open("Budgets", "budgets")))
        val share = MoneyMath.ratioBps(b.budget.limit, c.safe.input.income)
        return CopilotAnswer(
            listOfNotNull(
                Msg("The limit of %1 is %2 a month.", Arg.Term(one.name), Arg.Money(b.budget.limit)), share?.let { Msg("That is %1 of your income.", Arg.Percent(it)) },
                if (b.status.remaining >= 0) Msg("%1 is left in this period.", Arg.Money(b.status.remaining)) else Msg("It is over by %1.", Arg.Money(-b.status.remaining)),
            ),
            look = Look(c.period, b.budget.categoryIds, type = TxType.EXPENSE), next = listOf("Burn-down pace of this month"),
        )
    }

    private fun shortcuts(q: String, c: FinanceContext, r: Records): CopilotAnswer? {
        if (!has(q, listOf("shortcut", "shortcuts", "presets", "اختصاراتي", "الاختصارات"))) return null
        val go = listOf(open("1-tap shortcuts", "shortcuts"))
        val l = r.shortcuts.filter { !it.dismissed }
        if (l.isEmpty()) return CopilotAnswer(listOf(Msg("You have no shortcuts yet.")), proposals = go)
        return CopilotAnswer(
            listOf(Msg("You have %1 shortcuts.", Arg.Count(l.size.toLong()))) + l.filter { it.note.isNotBlank() }.take(6).map { Msg("%1: %2", Arg.Text(it.name), Arg.Text(it.note)) },
            l.take(10).map { x -> Breakdown(x.name, x.accountId?.let { c.toBase(it, x.amount ?: 0) } ?: x.amount ?: 0) }, proposals = go,
        )
    }

    private fun shopping(q: String, r: Records): CopilotAnswer? {
        if (!has(q, listOf("shopping list", "shopping lists", "bazaar list", "bazaar lists", "bazaar", "grocery list", "need to buy", "have to buy", "قائمة التسوق", "قائمة البازار", "البازار"))) return null
        val go = listOf(open("Shopping lists", "lists"))
        val left = r.items.filter { it.boughtOn == null }
        if (left.isEmpty()) return CopilotAnswer(listOf(Msg("Nothing is left on your shopping lists.")), proposals = go)
        val total = left.sumOf { it.cost ?: 0L }
        val lists = r.lists.filter { l -> left.any { it.listId == l.id } }
        return CopilotAnswer(
            listOfNotNull(Msg("Still to buy: %1 of %2.", Arg.Count(left.count { !it.checked }.toLong()), Arg.Count(left.size.toLong())), if (total > 0) Msg("The prices you entered add up to %1.", Arg.Money(total)) else null) +
                lists.take(5).map { l -> Msg("%1: %2", Arg.Text(l.name), Arg.Text(left.filter { it.listId == l.id }.joinToString(", ") { (if (it.checked) "✓ " else "") + it.name + if (it.note.isBlank()) "" else " (${it.note})" }.take(300))) },
            proposals = go,
        )
    }

    private fun settings(q: String, r: Records): CopilotAnswer? {
        if (r.settings.isEmpty() || !Regex("""\b(?:my settings|current settings|which (?:theme|language)|what (?:theme|language)|is dark mode)\b|إعداداتي""").containsMatchIn(q)) return null
        return CopilotAnswer(r.settings.entries.mapNotNull { (k, v) -> Changes.setting(v)?.let { Msg("%1: %2", Arg.Term(k.title), it) } }, proposals = listOf(open("Settings", "settings")))
    }

    private fun contributions(q: String, c: FinanceContext, r: Records): CopilotAnswer? {
        if (!has(q, listOf("contribution", "contributions", "put into my", "put in my", "paid into my", "المساهمات"))) return null
        val goal = c.goals.firstOrNull { Copilot.hits(q, it.name.lowercase(), true) }
        val l = r.contributions.filter { goal == null || it.goalId == goal.id }.sortedByDescending { it.date }
        if (l.isEmpty()) return CopilotAnswer(listOf(Msg("Nothing was put into a goal yet.")), proposals = listOf(open("Goals", "goals")))
        return CopilotAnswer(
            listOf(Msg("Put into your goals in all: %1.", Arg.Money(l.sumOf { it.amount }))) + l.take(8).map { x ->
                val name = Arg.Text(c.goals.firstOrNull { it.id == x.goalId }?.name.orEmpty())
                if (x.note.isBlank()) Msg("%1: %2 on %3.", name, Arg.Money(x.amount), Arg.Day(x.date)) else Msg("%1: %2 on %3 (%4).", name, Arg.Money(x.amount), Arg.Day(x.date), Arg.Text(x.note))
            },
            proposals = listOf(open("Goals", "goals")),
        )
    }

    /** "Show my expenses at Noori Food last month", "find the notes about friends". */
    private fun entries(q: String, c: FinanceContext, r: Records): CopilotAnswer? {
        val notes = has(q, NOTES)
        if (!notes && !(LIST.containsMatchIn(q) && has(q, ENTRIES))) return null
        val p = if (book.rangeSaid(q)) book.rangeOf(q, c) else Period(c.analytics.earliest ?: c.today, maxOf(c.today, c.transactions.maxOfOrNull { it.date } ?: c.today))
        val words = Regex(""""([^"]+)"|“([^”]+)”|'([^']{2,})'""").find(q)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
            ?: Regex("""\b(?:about|with|mentioning|containing|saying)\s+(?:the\s+)?(?:notes?\s+)?(.+)$|(?:عن|فيها)\s+(.+)$""").find(q)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.trim(' ', '?', '.', '!')?.takeIf { it !in setOf("a note", "notes", "note") }
        // In a question about notes the words are looked for in the notes, otherwise they first name a category or a shop.
        val category = if (notes && words != null) null else book.categoriesIn(book.withoutShop(q, c), c.categories).firstOrNull()
        val payee = if (category == null && !(notes && words != null)) book.findPayee(q, book.payeesOf(c)) else null
        val text = words?.takeIf { category == null && payee == null }
        val income = has(q, listOf("income", "incomes", "salary", "الدخل"))
        val family = category?.let { x -> setOf(x.id) + c.categories.filter { it.parentId == x.id }.map { it.id } }
        fun said(s: String) = text != null && s.contains(text, true)
        val l = c.transactions.filter { t ->
            t.date in p && !(t.type == TxType.TRANSFER && t.amount > 0) && (!income || t.type == TxType.INCOME) && (family == null || t.categoryId in family || t.splits.any { it.categoryId in family }) && (payee == null || t.payee.trim().lowercase() == payee) &&
                (text == null || said(t.payee) || said(t.note) || t.splits.any { said(it.note) }) && (!notes || t.note.isNotBlank() || t.splits.any { it.note.isNotBlank() })
        }
        val more = if (!notes) emptyList() else r.shortcuts.filter { it.note.isNotBlank() && (text == null || said(it.note)) }.map { it.name to it.note } + c.recurring.filter { it.note.isNotBlank() && (text == null || said(it.note)) }.map { it.name to it.note } +
            r.contributions.filter { it.note.isNotBlank() && (text == null || said(it.note)) }.map { x -> c.goals.firstOrNull { it.id == x.goalId }?.name.orEmpty() to x.note }
        if (l.isEmpty() && more.isEmpty()) return CopilotAnswer(listOf(if (notes) Msg("I found no note that fits.") else Msg("I found no entry that fits.")))
        val spent = l.filter { it.type == TxType.EXPENSE }.sumOf { MoneyMath.abs(it.baseAmount) }
        return CopilotAnswer(
            listOfNotNull(if (l.isEmpty()) null else Msg("Entries found: %1.", Arg.Count(l.size.toLong())), if (spent > 0) Msg("Together you spent %1.", Arg.Money(spent)) else null) + more.take(6).map { Msg("%1: %2", Arg.Text(it.first), Arg.Text(it.second)) },
            entries = l.sortedWith(compareByDescending<Transaction> { it.date }.thenByDescending { it.utcMillis }).take(6),
            look = if (l.size > 6) Look(if (book.rangeSaid(q)) p else null, listOfNotNull(category?.id), payee, type = if (income) TxType.INCOME else null, text = text.orEmpty()) else null,
        )
    }

    internal companion object {
        val EXPLAIN = Regex("""^(?:how (?:do|does|to|can)|what (?:is|are) (?:a|an)\b|why|where (?:is|are|do|can)|explain|كيف|لماذا|اشرح)""")
        val PACE = listOf("burn down", "burn-down", "burndown", "burn rate", "on pace", "pace", "on track", "وتيرة", "على المسار")
        val PROJECT = listOf("forecast", "projection", "projections", "projected", "project my", "trajectory", "extrapolate", "will i save", "will i have saved", "will i spend", "إسقاط", "مستقبل", "توقعات")
        val SAVED = listOf("saving", "savings", "save", "kept", "left over", "ادخار", "مدخرات", "توفير")
        val SPENT = listOf("spending", "spend", "expense", "cost", "مصروف", "إنفاق", "صرف")
        val WORTH = listOf("net worth", "wealth", "صافي الثروة")
        val COMPARE = listOf("compare", "compared", "comparison", "versus", "vs", "vs.", "against", "قارن", "مقارنة", "مقابل")
        val TIMES = listOf("last month", "last period", "last year", "last week", "previous", "month before", "الماضي", "الماضية", "السابق")
        val MEMBERS = listOf("by member", "per member", "each member", "by family member", "by person", "family member", "who spent", "حسب الفرد", "كل فرد", "من صرف")
        val FAMILY = listOf("family", "household", "العائلة", "عائلتي", "الأسرة")
        val LIMIT = listOf("limit", "limits", "حد", "الحد", "حدودي", "الحدود")
        val NOTES = listOf("note", "notes", "ملاحظات", "الملاحظات", "ملاحظة", "ملاحظاتي")
        val ENTRIES = listOf("transaction", "transactions", "entry", "entries", "expenses", "purchases", "payments", "records", "incomes", "القيود", "العمليات", "مصاريفي", "المصاريف", "مصروفاتي")
        val WORDS: Set<String> = (PACE + PROJECT + SAVED + SPENT + WORTH + COMPARE + TIMES + MEMBERS + FAMILY + LIMIT + NOTES + ENTRIES + listOf("contributions", "shortcuts", "bazaar", "shopping", "grocery", "lists", "settings", "language", "theme")).flatMapTo(HashSet()) { it.split(' ') }
        val LIST = Regex("""^(?:please\s+)?(?:show|list|find|search|give me|display|open|which|what)\b|^(?:أرني|اعرض|ابحث|جد)""")
    }
}
