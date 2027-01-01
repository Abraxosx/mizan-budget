package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.TimeRanges

/**
 * Builds a chart that is on no page of the app, from a sentence such as "pie chart of my spending by shop this year" or
 * "graph groceries and fuel per month". The words choose what is measured, how it is divided and how it is drawn; the
 * figures come from the same engine as everything else.
 */
internal class ChartMaker(private val book: Copilot) {
    private enum class Measure { SPENDING, INCOME, KEPT, COUNT, AVERAGE }
    private enum class By { CATEGORY, SUBCATEGORY, SHOP, ACCOUNT, BUCKET, HOUR, WEEKDAY, MONTHDAY, DAY, WEEK, MONTH, YEAR; val time: Boolean get() = this >= DAY }
    private enum class Shape { PIE, LINE, LYING, STANDING, BARS }

    private class Row(val label: String, val lines: List<Line>, val color: Int = 0, val period: Period? = null, val name: Arg = Arg.Term(label), val look: ((Look) -> Look)? = null)

    private fun by(q: String): By? = BY.firstOrNull { (_, w) -> w.any { Copilot.hits(q, it) } }?.first
    private fun shape(q: String): Shape? = SHAPES.firstOrNull { (_, w) -> w.any { Copilot.hits(q, it, whole = true) } }?.first
    private fun measure(q: String): Measure = MEASURES.firstOrNull { (_, w) -> w.any { Copilot.hits(q, it) } }?.first ?: Measure.SPENDING

    /** True when a picture is asked for that the usual answers do not give. */
    fun wanted(q: String, c: FinanceContext): Boolean {
        if (OTHERS.any { Copilot.hits(q, it) }) return false
        val drawn = shape(q) != null || DRAW.any { Copilot.hits(q, it, whole = it.length < 5) }
        val divided = by(q)
        // "Graph my spending" is the month by month view, which also looks ahead.
        return drawn && (shape(q) != null || divided != null && divided != By.MONTH || measure(q) !in setOf(Measure.SPENDING, Measure.INCOME) || book.categoriesIn(book.withoutShop(q, c), c.categories).size > 1 || STACK.any { Copilot.hits(q, it) }) ||
            divided != null && !divided.time && SHOW.containsMatchIn(q) && divided !in setOf(By.CATEGORY, By.ACCOUNT)
    }

    fun make(q: String, c: FinanceContext): CopilotAnswer {
        val a = c.analytics
        val measure = measure(q)
        val income = measure == Measure.INCOME
        val shape = shape(q)
        val subjects = if (income) emptyList() else book.categoriesIn(book.withoutShop(q, c), c.categories)
        val shop = if (subjects.isEmpty()) book.payeeIn(q, c) else null
        val parts = STACK.any { Copilot.hits(q, it) }
        var by = by(q) ?: when {
            shape == Shape.PIE -> if (subjects.size == 1) By.SUBCATEGORY else By.CATEGORY
            parts -> By.MONTH
            else -> By.MONTH
        }
        if (parts && by == By.CATEGORY) by = By.MONTH
        if (by == By.CATEGORY && subjects.size == 1) by = By.SUBCATEGORY
        val range = range(q, by, c)

        fun wantedLine(l: Line): Boolean = (measure == Measure.KEPT || l.isIncome == income) &&
            (subjects.isEmpty() || subjects.any { it.id == l.categoryId || it.id == a.topLevel(l.categoryId) }) && (shop == null || l.payee.trim().lowercase() == shop)
        val lines = a.linesIn(range).filter(::wantedLine)
        if (lines.isEmpty()) return CopilotAnswer(listOf(Msg("Nothing recorded for this period yet."), book.span(range)))

        fun value(l: List<Line>): Long = when (measure) {
            Measure.SPENDING -> l.sumOf { it.spend }
            Measure.INCOME -> l.sumOf { it.income }
            Measure.KEPT -> l.sumOf { if (it.isIncome) it.income else if (a.category(it.categoryId)?.bucket == Bucket.SAVINGS) 0L else -it.spend }
            Measure.COUNT -> l.map { it.transactionId }.distinct().size.toLong()
            Measure.AVERAGE -> l.map { it.transactionId }.distinct().size.let { n -> if (n == 0) 0L else l.sumOf { it.spend } / n }
        }

        val base = Look(range, subjects.map { it.id }, shop, type = if (measure == Measure.KEPT) null else if (income) TxType.INCOME else TxType.EXPENSE)
        val rows = rows(by, range, lines, c)
        val stacked: List<Pair<Category, Set<Long>>> = when {
            measure == Measure.AVERAGE || measure == Measure.KEPT || by == By.CATEGORY || by == By.SUBCATEGORY -> emptyList()
            subjects.size > 1 -> subjects.map { it to setOf(it.id) }
            parts && by != By.SHOP -> a.byCategory(range, income = income).mapNotNull { x -> a.category(x.categoryId) }.take(MOST_PARTS).map { it to setOf(it.id) }
            else -> emptyList()
        }
        fun partsOf(r: Row): List<Long> = stacked.map { (_, ids) -> value(r.lines.filter { it.categoryId in ids || a.topLevel(it.categoryId) in ids }) }
            .let { p -> if (parts && subjects.size < 2) p + maxOf(0L, value(r.lines) - p.sum()) else p }

        var points = rows.map { r -> ChartPoint(value(r.lines), r.period?.start?.takeIf { by == By.MONTH }, r.label, color = r.color, day = r.period?.start?.takeIf { by == By.DAY || by == By.WEEK }, parts = if (stacked.isEmpty()) emptyList() else partsOf(r), look = if (r.period != null) base.copy(period = Period(maxOf(r.period.start, range.start), minOf(r.period.end, range.end))) else r.look?.invoke(base)) }
        if (SUMMED.any { Copilot.hits(q, it) } && by.time) { var sum = 0L; points = points.map { p -> sum += p.value; p.copy(value = sum) } }
        val unit = if (measure == Measure.COUNT) AnswerChart.Unit.COUNT else AnswerChart.Unit.MONEY
        val negative = points.any { it.value < 0 }
        val kind = when {
            stacked.isNotEmpty() -> AnswerChart.Kind.BARS
            shape == Shape.PIE && !negative && !by.time -> AnswerChart.Kind.RING
            shape == Shape.PIE && !negative && points.size <= 8 -> AnswerChart.Kind.RING
            shape == Shape.LINE && points.size > 1 || negative && points.size > 1 || points.size > MOST_BARS -> AnswerChart.Kind.LINE
            shape == Shape.LYING -> AnswerChart.Kind.RANKED
            shape == Shape.STANDING -> AnswerChart.Kind.BARS
            by == By.CATEGORY || by == By.SUBCATEGORY || by == By.SHOP || by == By.ACCOUNT -> AnswerChart.Kind.RANKED
            else -> AnswerChart.Kind.BARS
        }
        val total = value(lines)
        val messages = arrayListOf(
            when (measure) {
                Measure.COUNT -> Msg("%1 purchases in all.", Arg.Count(total))
                Measure.AVERAGE -> Msg("A purchase costs %1 on average.", Arg.Money(total))
                Measure.INCOME -> Msg("You received %1.", Arg.Money(total))
                Measure.KEPT -> if (total >= 0) Msg("Left over in all: %1.", Arg.Money(total)) else Msg("You spent %1 more than you received.", Arg.Money(-total))
                Measure.SPENDING -> if (subjects.size == 1) Msg("You spent %1 on %2.", Arg.Money(total), Arg.Term(subjects[0].name)) else Msg("You spent %1.", Arg.Money(total))
            },
        )
        if (rows.size > 1) rows.indices.maxByOrNull { points[it].value }?.takeIf { points[it].value > 0 && SUMMED.none { w -> Copilot.hits(q, w) } }?.let { i -> messages += Msg("Highest: %1 with %2.", rows[i].name, if (unit == AnswerChart.Unit.COUNT) Arg.Count(points[i].value) else Arg.Money(points[i].value)) }
        messages += book.span(range)
        val names = stacked.map { (x, _) -> x.name } + if (parts && stacked.isNotEmpty() && subjects.size < 2) listOf(Analytics.OTHER) else emptyList()
        return CopilotAnswer(
            messages, chart = AnswerChart(kind, points, unit, names, stacked.map { (x, _) -> x.color } + if (names.size > stacked.size) listOf(0) else emptyList(), keys = stacked.map { (x, _) -> x.id }), made = true,
            next = listOfNotNull(if (kind == AnswerChart.Kind.RING) "As bars" else if (!by.time && !negative) "As a pie" else if (kind == AnswerChart.Kind.LINE) "As bars" else if (stacked.isEmpty()) "As a line" else null, if (by != By.WEEKDAY) "By weekday" else "By month", if (by != By.SHOP && !income) "By shop" else null),
        )
    }

    private fun rows(by: By, p: Period, lines: List<Line>, c: FinanceContext): List<Row> {
        val a = c.analytics
        fun ranked(groups: Map<out Any?, List<Line>>, most: Int, row: (Any?, List<Line>) -> Row): List<Row> {
            val all = groups.map { (k, v) -> row(k, v) }.sortedByDescending { r -> r.lines.sumOf { MoneyMath.abs(it.amount) } }
            return if (all.size <= most) all else all.take(most - 1) + Row(Analytics.OTHER, all.drop(most - 1).flatMap { it.lines })
        }
        fun times(list: List<Period>, make: (Period) -> Row): List<Row> = list.map(make)
        fun category(k: Any?): (Look) -> Look = { if (k == null) it.copy(categories = emptyList(), uncategorized = true) else it.copy(categories = listOf(k as Long)) }
        fun during(x: Period) = lines.filter { it.date in x }
        return when (by) {
            By.CATEGORY -> ranked(lines.groupBy { a.topLevel(it.categoryId) }, MOST_ROWS) { k, v -> a.category(k as Long?).let { Row(it?.name ?: Analytics.UNCATEGORIZED, v, it?.color ?: 0, look = category(k)) } }
            By.SUBCATEGORY -> ranked(lines.groupBy { it.categoryId }, MOST_ROWS) { k, v -> a.category(k as Long?).let { Row(it?.name ?: Analytics.UNCATEGORIZED, v, look = category(k)) } }
            By.SHOP -> ranked(lines.groupBy { it.payee.trim().lowercase() }, MOST_ROWS) { _, v -> v[0].payee.trim().let { n -> if (n.isEmpty()) Row("No name", v) else Row(n, v, name = Arg.Text(n), look = { it.copy(payee = n) }) } }
            By.ACCOUNT -> ranked(lines.groupBy { it.accountId }, MOST_ROWS) { k, v -> c.balances.firstOrNull { it.account.id == k }?.account.let { x -> Row(x?.name.orEmpty(), v, x?.color ?: 0, name = Arg.Text(x?.name.orEmpty()), look = { it.copy(accountId = k as Long?) }) } }
            By.BUCKET -> Bucket.entries.map { b -> Row(b.name.lowercase().replaceFirstChar { it.uppercase() }, lines.filter { (a.category(it.categoryId)?.bucket ?: Bucket.WANTS) == b }, look = { it.copy(bucket = b) }) }
            By.HOUR -> (0 until 8).map { h -> val name = "${(h * 3).toString().padStart(2, '0')}–${(h * 3 + 3).toString().padStart(2, '0')}"; Row((h * 3).toString().padStart(2, '0'), lines.filter { ((it.utcMillis + c.offsetMillis).mod(86_400_000L) / 10_800_000L).toInt() == h }, name = Arg.Text(name), look = { it.copy(hours = h) }) }
            By.WEEKDAY -> (0 until 7).map { i -> TimeRanges.weekOf(c.today, c.firstWeekday).start.plusDays(i).weekday }.map { d -> d.name.lowercase().replaceFirstChar { it.uppercase() }.let { n -> Row(n.take(3), lines.filter { it.date.weekday == d }, name = Arg.Term(n), look = { it.copy(weekday = d) }) } }
            By.MONTHDAY -> (1..31).map { d -> Row("$d", lines.filter { it.date.day == d }) }
            By.DAY -> times(p.dates().map { Period(it, it) }) { Row("${it.start.day}", during(it), period = it, name = Arg.Day(it.start)) }
            By.WEEK -> times(generateSequence(TimeRanges.weekOf(p.start, c.firstWeekday)) { w -> TimeRanges.weekOf(w.end.plusDays(1), c.firstWeekday) }.takeWhile { it.start <= p.end }.toList()) { Row("${it.start.day}", during(it), period = it, name = Arg.Day(it.start)) }
            By.MONTH -> times(generateSequence(TimeRanges.monthOf(p.start)) { m -> TimeRanges.monthOf(m.end.plusDays(1)) }.takeWhile { it.start <= p.end }.toList()) { Row("", during(it), period = it, name = Arg.Month(it.start)) }
            By.YEAR -> times((p.start.year..p.end.year).map { y -> Period(CalendarDate.of(y, 1, 1), CalendarDate.of(y, 12, 31)) }) { Row("${it.start.year}", during(it), period = it) }
        }
    }

    private fun range(q: String, by: By, c: FinanceContext): Period {
        val first = c.analytics.earliest ?: c.today
        // "Per week this year" divides by weeks but asks about the year.
        val time = without(q, BY.flatMap { it.second })
        val said = book.rangeSaid(time)
        val month = TimeRanges.monthOf(c.today)
        val p = when {
            said -> book.rangeOf(time, c).let { r -> if (by == By.MONTH && r.days <= 31) Period(TimeRanges.monthOf(r.start).start, TimeRanges.monthOf(r.end).end) else r }
            by == By.YEAR -> Period(first, c.today)
            by == By.MONTH -> Period(month.start.plusMonths(1 - book.monthsAsked(q, 6)), c.today)
            by == By.WEEK -> Period(TimeRanges.weekOf(c.today, c.firstWeekday).start.plusDays(-11 * 7), c.today)
            by == By.WEEKDAY || by == By.HOUR || by == By.MONTHDAY || by == By.SHOP -> Period(c.today.plusDays(-89), c.today)
            else -> c.period
        }
        // Nothing is drawn for the time before the first entry, and nothing for days that have not come yet.
        val end = if (by.time) minOf(p.end, c.today) else p.end
        val start = if (by.time) maxOf(p.start, if (by == By.MONTH) TimeRanges.monthOf(first).start else first) else p.start
        val whole = if (start <= end) Period(start, end) else Period(end, end)
        return if (by == By.DAY && whole.days > MOST_DAYS) Period(whole.end.plusDays(1 - MOST_DAYS), whole.end) else whole
    }

    companion object {
        private const val MOST_ROWS = 8
        private const val MOST_PARTS = 5
        private const val MOST_BARS = 14
        private const val MOST_DAYS = 92

        private val DRAW = listOf("chart", "graph", "plot", "draw", "diagram", "visuali", "histogram", "curve", "رسم بياني", "ارسم", "مخطط", "بياني")
        private val SHAPES = listOf(
            Shape.PIE to listOf("pie", "donut", "doughnut", "ring chart", "ring", "دائري", "دائرة"),
            Shape.LINE to listOf("line", "line chart", "line graph", "curve", "خطي", "كخط", "منحنى"),
            Shape.LYING to listOf("horizontal", "أفقي", "أفقية"),
            Shape.STANDING to listOf("vertical", "standing bars", "عمودي", "عمودية"),
            Shape.BARS to listOf("bar", "bars", "bar chart", "columns", "histogram", "أعمدة", "اعمدة"),
        )
        private val STACK = listOf("stacked", "categories by month", "categories per month", "each category", "every category", "category by month", "categories over time", "categories by week", "كل فئة")
        private val SUMMED = listOf("cumulative", "running total", "adding up", "تراكمي")
        /** These have pictures of their own. */
        private val OTHERS = listOf("net worth", "cash flow", "cashflow", "income vs", "income and spending", "income against", "income versus", "portfolio", "crypto", "bitcoin", "investment", "forecast", "صافي الثروة", "التدفق النقدي", "استثمار")
        private val SHOW = Regex("""\b(?:show|give|spending|spend|spent|expenses|purchases|make)\b|أرني|اعرض|مصروف""")
        private val BY = listOf(
            By.HOUR to listOf("time of day", "by hour", "per hour", "hours of the day", "وقت اليوم", "ساعات اليوم"),
            By.WEEKDAY to listOf("weekday", "day of the week", "days of the week", "day of week", "which day", "أيام الأسبوع", "يوم من الأسبوع"),
            By.MONTHDAY to listOf("day of the month", "day of month", "days of the month"),
            By.BUCKET to listOf("needs and wants", "needs vs wants", "wants and needs", "needs or wants", "needs/wants", "needs, wants", "50/30/20", "50 30 20", "by bucket", "الحاجات والرغبات"),
            By.SUBCATEGORY to listOf("subcategor", "sub categor", "sub-categor", "الفرعية"),
            By.SHOP to listOf("by shop", "per shop", "each shop", "by store", "per store", "each store", "shops", "stores", "by merchant", "merchants", "by payee", "المتاجر", "المحلات", "حسب المتجر"),
            By.ACCOUNT to listOf("by account", "per account", "each account", "by wallet", "حسب الحساب", "الحسابات"),
            By.WEEK to listOf("by week", "per week", "weekly", "each week", "every week", "week by week", "أسبوعيا", "أسبوعياً", "كل أسبوع"),
            By.YEAR to listOf("by year", "per year", "yearly", "each year", "every year", "year by year", "سنويا", "سنوياً", "كل سنة"),
            By.MONTH to listOf("by month", "per month", "monthly", "each month", "every month", "month by month", "over time", "شهريا", "شهرياً", "كل شهر", "حسب الشهر"),
            By.DAY to listOf("by day", "per day", "daily", "each day", "every day", "day by day", "يوميا", "يومياً", "كل يوم"),
            By.CATEGORY to listOf("categor", "الفئات", "حسب الفئة"),
        )
        private val MEASURES = listOf(
            Measure.COUNT to listOf("how many", "number of", "count of", "how often", "عدد", "كم مرة"),
            Measure.AVERAGE to listOf("average purchase", "average price", "average size", "typical purchase", "متوسط الشراء"),
            Measure.KEPT to listOf("left over", "leftover", "saved", "savings", "i keep", "i kept", "وفرت", "ادخار"),
            Measure.INCOME to listOf("income", "salary", "earn", "earned", "earnings", "دخل", "راتب"),
        )
        private val VIEWS = listOf(AnswerChart.Kind.TABLE to listOf("table", "جدول"), AnswerChart.Kind.GROUPED to listOf("grouped", "side by side"), AnswerChart.Kind.RING to listOf("pie", "donut", "doughnut", "ring", "دائري", "دائرة"), AnswerChart.Kind.LINE to listOf("line", "curve", "خطي", "منحنى"),
            AnswerChart.Kind.RANKED to listOf("horizontal", "as a list", "ranked", "أفقي"), AnswerChart.Kind.BARS to listOf("bar", "bars", "columns", "stacked", "أعمدة", "اعمدة"))
        /** The way of drawing that the words name. */
        fun kind(q: String): AnswerChart.Kind? = VIEWS.firstOrNull { (_, w) -> w.any { Copilot.hits(q, it, whole = true) } }?.first
        private val VIEW = Regex("""^(?:and\s+|now\s+|make it\s+|show it\s+|draw it\s+|show that\s+|change it to\s+)*(?:as\s+|in\s+|by\s+|per\s+|كـ?|حسب\s+|بشكل\s+)?(?:an?\s+)?""")

        private fun without(text: String, words: List<String>) = words.sortedByDescending { it.length }.fold(text) { t, w -> t.replace(Regex("(?<![a-z])" + Regex.escape(w) + "(?![a-z])"), " ") }

        /** True when the words ask for a picture. */
        fun drawing(q: String): Boolean = kind(q) == AnswerChart.Kind.TABLE || DRAW.any { Copilot.hits(q, it, whole = it.length < 5) } || SHAPES.any { (_, w) -> w.any { Copilot.hits(q, it, whole = true) } }

        /** True when the words name a way to divide the figures. */
        fun divided(q: String): Boolean = BY.any { (_, w) -> w.any { Copilot.hits(q, it) } }

        /** Words the spelling correction has to know. */
        val WORDS: Set<String> = (DRAW + SHAPES.flatMap { it.second } + STACK + SUMMED + BY.flatMap { it.second } + MEASURES.flatMap { it.second }).flatMapTo(HashSet()) { it.split(' ') }

        /** "As a pie" or "by weekday" after a chart draws the same thing in another way. Null when it is a new question. */
        fun changed(rest: String, before: String): String? {
            val q = rest.lowercase().trim(' ', '?', '!', '.', '؟')
            if (q.split(' ').size > 6 || VIEW.find(q)?.value.isNullOrEmpty() || DRAW.none { Copilot.hits(before, it) } && SHAPES.none { (_, w) -> w.any { Copilot.hits(before, it, true) } }) return null
            val shape = SHAPES.any { (_, w) -> w.any { Copilot.hits(q, it, true) } }
            val by = BY.any { (_, w) -> w.any { Copilot.hits(q, it) } }
            if (!shape && !by) return null
            var old = before
            if (shape) old = without(old, SHAPES.flatMap { it.second })
            if (by) old = without(old, BY.flatMap { it.second } + STACK + listOf("categories", "category"))
            return "$old $q chart"
        }
    }
}
