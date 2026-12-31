package app.mizan.core.domain

import app.mizan.core.math.Bucket
import app.mizan.core.math.Frequency
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.MoneyPlan
import app.mizan.core.math.PlanKind
import app.mizan.core.math.Recurrence

/** Something of the app that can be named in a sentence: a page, a card of Home, a theme. */
data class Named(val id: String, val name: String)

/** The cards of Home from top to bottom, and which of them are not there. */
data class HomeState(val order: List<String>, val hidden: Set<String>) { val shown: List<String> get() = order.filter { it !in hidden } }

/** How the app is arranged right now, and everything that could be put there. */
data class AppState(
    val places: List<Named> = emptyList(), val bar: List<String> = BottomTabs.DEFAULT, val cards: List<Named> = emptyList(), val home: HomeState = HomeState(emptyList(), emptySet()), val homeDefault: HomeState = home,
    val themes: List<Named> = emptyList(), val theme: String = "", val plan: String = "",
)

/** A loyalty card as it was said. The app draws the code. */
data class CardIdea(val name: String, val code: String)

/** The names people use for the parts of the app. The names on the screen are known already. */
internal object Catalog {
    val places = mapOf(
        "home" to listOf("home page", "home screen", "الرئيسية"), "transactions" to listOf("transactions", "transaction list", "history", "العمليات"), "budgets" to listOf("budget", "budgets", "limits", "monthly limits", "الميزانيات"), "tools" to listOf("all tools", "الأدوات"),
        "insights" to listOf("insight", "charts", "graphs", "analytics", "statistics", "التحليلات", "الرسوم"), "reports" to listOf("report", "التقارير"), "lists" to listOf("shopping list", "shopping", "bazaar", "التسوق", "البازار"), "savings" to listOf("saving", "الادخار"),
        "family" to listOf("family", "العائلة"), "divide" to listOf("divide", "money divider", "تقسيم المال"), "accounts" to listOf("account list", "wallets", "الحسابات"), "subscriptions" to listOf("subscription", "الاشتراكات"),
        "recurring" to listOf("bills", "recurring bills", "الفواتير"), "commitments" to listOf("installments", "installment", "circles", "savings circles", "gameya", "الأقساط", "الجمعيات"), "debts" to listOf("debt", "loans", "الديون"),
        "goals" to listOf("goals", "savings goals", "الأهداف"), "categories" to listOf("categories", "الفئات"), "whatif" to listOf("what if", "can i buy it", "afford"), "outlook" to listOf("forecast", "التوقعات"), "monthcost" to listOf("month cost", "cost of living"),
        "blueprints" to listOf("blueprints", "budget plans"), "planned" to listOf("wait list", "wait first", "wish list", "cooling off list"), "shortcuts" to listOf("shortcuts", "1 tap shortcuts", "one tap shortcuts", "الاختصارات"), "scenarios" to listOf("scenarios"),
        "cash" to listOf("cash count"), "year" to listOf("year review"), "scan" to listOf("scan receipt", "receipt scanner", "scanner", "scan", "مسح وصل"), "receipts" to listOf("receipts", "warranties", "الوصولات"), "assets" to listOf("investment", "gold", "crypto", "الاستثمارات"),
        "rates" to listOf("rates", "dollar rate", "dollar", "أسعار الصرف"), "outings" to listOf("outings", "outing", "طلعاتي"), "groups" to listOf("group cost", "groups", "المجموعات"), "ious" to listOf("ious", "iou", "shared bills"),
        "claims" to listOf("claims"), "business" to listOf("business"), "cards" to listOf("loyalty cards", "loyalty card", "gift cards", "shop cards", "loyalty", "البطاقات"), "backup" to listOf("backup"), "vault" to listOf("id vault", "vault", "passport", "الهويات"),
        "attachments" to listOf("files", "voice notes"), "undo" to listOf("undo"), "desktop" to listOf("computer view"), "rules" to listOf("rules"), "copilot" to listOf("ask ai", "assistant", "mizan ai", "ai chat", "المساعد"), "settings" to listOf("setting", "الإعدادات"),
    )
    val cards = mapOf(
        "SAFE" to listOf("safe to spend card"), "ACTIONS" to listOf("quick actions", "action buttons"), "LOOKS" to listOf("insights", "reports", "reports and insights"), "PILLS" to listOf("summary grid", "summary", "month summary", "four figures", "remaining"),
        "RECENT" to listOf("recent", "entries", "recent transactions", "transactions", "آخر القيود"), "START" to listOf("getting started", "first steps", "ابدأ"), "ACCOUNTS" to listOf("accounts", "الحسابات"), "BUDGETS" to listOf("budget", "limits"),
        "SPEED" to listOf("speed dial", "one tap shortcuts", "الاختصارات"), "TEMPLATES" to listOf("favorites", "pinned"), "UPCOMING" to listOf("bills", "upcoming bills", "coming up"), "SUBSCRIPTIONS" to listOf("subscription", "الاشتراكات"), "INSTALLMENTS" to listOf("installments", "circles"),
        "GOALS" to listOf("savings goals", "الأهداف"), "WORTH" to listOf("networth"), "RULE" to listOf("50/30/20", "needs and wants"), "HEATMAP" to listOf("heatmap", "heat map", "calendar"), "STREAK" to listOf("streak", "no spend days"), "SHOPPING" to listOf("shopping", "bazaar", "shopping lists"),
        "FAMILY" to listOf("family"), "OUTINGS" to listOf("outings"), "GROUPS" to listOf("groups"), "LOYALTY" to listOf("loyalty cards", "gift cards"), "RATE" to listOf("dollar", "exchange rate", "rates"), "TIP" to listOf("tips"), "CHART" to listOf("chart", "my chart"), "CASH" to listOf("cash count"),
        "CONSCIENCE" to listOf("friendly word"), "DUE" to listOf("due bills"), "CHECKIN" to listOf("weekly check in"), "PLAN" to listOf("savings plan"), "ALERTS" to listOf("alerts"),
    )
    val themes = mapOf("pure_oled_midnight" to listOf("pure amoled", "amoled", "pure oled", "oled", "pure black", "black", "true black", "أسود", "اموليد"), "material_you" to listOf("dynamic", "wallpaper colors"), "aurora_borealis" to listOf("aurora"))
    val colors: List<Triple<String, Int, List<String>>> = listOf(
        "Emerald" to 0x1F8A5F to listOf("emerald", "زمردي"), "Green" to 0x2E9E5B to listOf("green", "أخضر"), "Teal" to 0x0F7F7A to listOf("teal", "فيروزي"), "Turquoise" to 0x1BA39C to listOf("turquoise", "cyan", "تركوازي"), "Mint" to 0x4FBF9A to listOf("mint"),
        "Lime" to 0x7FA82E to listOf("lime"), "Navy" to 0x1E3A6E to listOf("navy", "dark blue", "كحلي"), "Sky blue" to 0x3BA3E0 to listOf("sky blue", "sky", "light blue", "سماوي"), "Blue" to 0x2B6CB0 to listOf("blue", "أزرق"), "Indigo" to 0x4F5BA6 to listOf("indigo"),
        "Lavender" to 0x9A86D8 to listOf("lavender", "lilac"), "Purple" to 0x7A4E9B to listOf("purple", "violet", "بنفسجي"), "Pink" to 0xD0578F to listOf("pink", "وردي"), "Rose" to 0xC4476B to listOf("rose"), "Burgundy" to 0x7E2A3B to listOf("burgundy", "maroon", "wine", "عنابي"),
        "Red" to 0xC0392B to listOf("red", "أحمر"), "Coral" to 0xE0705A to listOf("coral"), "Orange" to 0xD9782D to listOf("orange", "برتقالي"), "Amber" to 0xBF8A1E to listOf("amber"), "Gold" to 0xC9A13B to listOf("gold", "golden", "ذهبي"), "Yellow" to 0xD9B020 to listOf("yellow", "أصفر"),
        "Brown" to 0x8A5A3C to listOf("brown", "بني"), "Gray" to 0x64748B to listOf("gray", "grey", "silver", "رمادي"), "Slate" to 0x4A6FA5 to listOf("slate"), "Black" to 0x1B1F26 to listOf("black", "أسود"),
    ).map { (a, words) -> Triple(a.first, a.second or (0xFF shl 24), words) }

    private infix fun <A, B> A.to(b: B) = Pair(this, b)
    private fun plain(s: String) = KnowledgeBase.fold(s.lowercase()).replace(Regex("[-_&]"), " ").replace(Regex("\\s+"), " ")

    /** What [q] names out of [all], in the order in which it was said. A longer name wins over a shorter one inside it. */
    fun find(q: String, all: List<Named>, other: Map<String, List<String>>, shown: (String) -> String): List<Named> {
        val text = plain(q)
        class Hit(val at: IntRange, val x: Named)
        val hits = all.flatMap { x -> (listOf(x.name, shown(x.name)) + other[x.id].orEmpty()).map(::plain).distinct().filter { it.length > 1 }.flatMap { w -> Regex("(?<![\\p{L}\\p{N}])(?:ال)?${Regex.escape(w)}(?![\\p{L}\\p{N}])").findAll(text).map { Hit(it.range, x) } } }
        val kept = ArrayList<Hit>()
        // Among names of the same length the one that is written on the screen goes first; it is the first of its list.
        hits.sortedByDescending { it.at.last - it.at.first }.forEach { h -> if (kept.none { it.at.first <= h.at.last && h.at.first <= it.at.last }) kept += h }
        return kept.sortedBy { it.at.first }.map { it.x }.distinct()
    }

    fun color(q: String): Pair<String, Int>? {
        Regex("#([0-9a-f]{6})\\b").find(q.lowercase())?.let { return Pair("#" + it.groupValues[1].uppercase(), it.groupValues[1].toInt(16) or (0xFF shl 24)) }
        return colors.flatMap { (n, v, words) -> words.map { Triple(it, n, v) } }.sortedByDescending { it.first.length }.firstOrNull { Copilot.hits(q.lowercase(), it.first, true) }?.let { Pair(it.second, it.third) }
    }
}

/** What the tools may ask of the reader of a sentence, and what they hand back. */
internal interface ToolHost {
    val c: FinanceContext
    val r: Records
    fun step(key: String, x: Change, subject: Any? = null)
    fun made(key: String): Change?
    fun problem(m: Msg)
    fun figures(s: String): List<Figure>
    fun category(said: String, kind: CategoryKind? = null): Category?
    fun account(said: String): Account?
    fun goal(said: String): Goal?
    fun spending(): Account?
    fun shown(name: String): String
    /** An amount of the main currency in the currency of [a]. */
    fun inside(a: Account, base: Long): Long
}

/**
 * The typed tools behind "Ask Mizan" for everything that is not a single record: categories in bulk, the bottom bar, Home, themes,
 * colours, plans, circles and so on. Each one only prepares a [Change]; nothing is carried out here.
 */
internal class AssistantTools(private val h: ToolHost) {
    private val c get() = h.c
    private val r get() = h.r
    private fun has(q: String, vararg w: String) = w.any { Copilot.hits(q, it, true) }

    /** True when one of the tools understood the part. [q] is in lower case, [raw] as it was written. */
    fun read(op: Commands.Op, q: String, raw: String): Boolean =
        allCategories(op, q) || bottomBar(op, q) || theme(op, q) || home(op, q) || paint(op, q) || newCategory(op, q, raw) || seeCategory(op, q) || moneyPlan(op, q) || rate(op, q) || count(op, q) || pay(op, q) || newThing(op, q, raw)

    // ---- categories

    private fun allCategories(op: Commands.Op, q: String): Boolean {
        if (op !in setOf(Commands.Op.ADD, Commands.Op.SHOW, Commands.Op.SAVE, Commands.Op.ON, Commands.Op.SET, Commands.Op.RESET)) return false
        val named = Regex("""\b(?:sub)?categor(?:y|ies)\b|(?:ال)?فئات""").containsMatchIn(q)
        val every = Regex("""\b(?:all|every|everything|default|defaults|ready|ready-made|missing|hidden|full|whole|built[- ]in|standard|original)\b|كل|جميع|الجاهزة|المخفية|الافتراضية""").containsMatchIn(q)
        if (!named || !every && op != Commands.Op.RESET || h.figures(q).isNotEmpty()) return false
        val plan = ReadyCategories.all(c.categories)
        if (plan.empty) h.problem(Msg("All ready categories are in your list already.")) else h.step("ready", Change.Ready(plan))
        return true
    }

    /** "Add category Pets under Needs with limit 200,000". */
    private fun newCategory(op: Commands.Op, q: String, raw: String): Boolean {
        if (op != Commands.Op.ADD) return false
        val head = Regex("""^\s*(?:(?:a|an|the|new|my|expense|income|main|sub)\s+)*(?:(?:sub[- ]?)?category|فئة)\s*(?:called|named|:|باسم)?\s*""").find(q) ?: return false
        val limited = Regex("""\s(?:with|and|at|having|،|,|بحد|مع)?\s*(?:a |an |the )?(?:monthly )?(?:limit|budget|cap|حد|ميزانية)\b.*$|\sبحد\s.*$""").find(q, head.range.last)
        val bucket = Regex("""\s(?:under|in|into|to|as|for|تحت|في|ضمن)\s+(?:the |my |a )?(needs?|wants?|savings?|essentials?|الضروريات|ضروريات|الاحتياجات|احتياجات|الرغبات|رغبات|الادخار)\b""").find(q, head.range.last)
        if (limited == null && bucket == null) return false
        val end = listOfNotNull(limited?.range?.first, bucket?.range?.first).min()
        val name = raw.substring(minOf(head.range.last + 1, end), end).trim(' ', ',', '"', '\'', '“', '”').take(60)
        if (name.isEmpty()) return false
        if (c.categories.any { it.name.equals(name, true) && it.parentId == null }) { h.problem(Msg("There is already a category called %1.", Arg.Text(name))); return true }
        val part = limited?.value.orEmpty()
        val share = Regex("""(\d{1,3}(?:[.,]\d{1,2})?)\s*(?:%|٪|percent)""").find(part)?.let(Commands::hundredths)
        val income = c.safe.input.income.takeIf { it > 0 } ?: c.analytics.averageIncome(c.today)
        val limit = if (share != null) MoneyMath.percentOf(income, share) else h.figures(part).firstOrNull()?.amount ?: 0
        val b = when (bucket?.groupValues?.get(1)?.take(4)) { "need", "esse", "الضر", "ضرور", "الاح", "احتي" -> Bucket.NEEDS; "savi", "الاد" -> Bucket.SAVINGS; else -> Bucket.WANTS }
        val new = Category(name = name, kind = if (has(q, "income", "دخل")) CategoryKind.INCOME else CategoryKind.EXPENSE, bucket = b, color = Catalog.colors[c.categories.size % Catalog.colors.size].second, sortOrder = c.categories.size)
        h.step("n$name", Change.NewCategory(new, limit, share.takeIf { income > 0 }), new)
        return true
    }

    /** Hiding keeps every entry, so it needs no question. */
    private fun seeCategory(op: Commands.Op, q: String): Boolean {
        val on = when (op) { Commands.Op.HIDE -> false; Commands.Op.SHOW -> true; else -> return false }
        val asked = Regex("""\bcategor(?:y|ies)\b|فئة|الفئة""").containsMatchIn(q)
        val said = Commands.words(q)
        val all = c.categories.filter { it.archived == on }
        val x = all.map { it to listOf(it.name, h.shown(it.name)).maxOf { n -> Commands.score(said, n) } }.filter { it.second >= 100 }.maxWithOrNull(compareBy<Pair<Category, Int>> { it.second }.thenBy { if (it.first.parentId == null) 1 else 0 })?.first
        if (x == null) { if (!asked) return false; h.problem(Msg("I found no category with that name.")); return true }
        h.step("c${x.id}", Change.Row(x, x.copy(archived = !on)), x)
        return true
    }

    // ---- the bar and Home

    private fun bottomBar(op: Commands.Op, q: String): Boolean {
        val app = r.app ?: return false
        val bar = Regex("""\b(?:bottom[- ]?(?:tool[- ]?)?bar|tool[- ]?bar|tab[- ]?bar|nav(?:igation)?(?:[- ]?bar)?|bottom (?:menu|navigation|tabs?)|dock|(?:the|my) bar)\b|(?:ال)?شريط(?: السفلي)?""").find(q) ?: return false
        val rest = q.removeRange(bar.range)
        val now = made<Change.Bar>("bar")?.after ?: app.bar
        fun put(next: List<String>) { if (next == app.bar) h.problem(Msg("The bottom bar is like that already.")) else h.step("bar", Change.Bar(app.bar, next)) }
        if (op == Commands.Op.RESET || has(rest, "default", "reset", "الافتراضي")) { put(BottomTabs.DEFAULT); return true }
        val named = Catalog.find(rest, app.places, Catalog.places, h::shown).map { it.id }
        if (named.isEmpty()) { h.problem(Msg("Which page or tool should be on the bottom bar? For example: put Reports on the bottom bar.")); return true }
        val slot = ORDINALS.indexOfFirst { w -> w.any { Copilot.hits(rest, it, true) } }.let { if (it == 4) 3 else it }
        when {
            op == Commands.Op.DELETE || op == Commands.Op.HIDE || op == Commands.Op.OFF -> put(BottomTabs.remove(now, named))
            // "Replace Budgets with Reports" and "swap Budgets for Reports".
            named.size == 2 && Regex("""\b(?:with|for|instead)\b|بـ|بدل""").containsMatchIn(rest) && named.count { it in now } == 1 -> { val old = named.first { it in now }; val new = named.first { it !in now }; put(BottomTabs.put(now, now.indexOf(old), new)) }
            slot >= 0 && named.size == 1 -> put(BottomTabs.put(now, slot, named[0]))
            named.size == BottomTabs.SIZE -> put(BottomTabs.valid(named, app.places.map { it.id }.toSet()))
            else -> put(BottomTabs.add(now, named))
        }
        return true
    }

    private fun home(op: Commands.Op, q: String): Boolean {
        val app = r.app ?: return false
        val place = Regex("""\b(?:home ?(?:page|screen)?|dashboard|widgets?|cards? on home)\b|(?:ال)?(?:شاشة |صفحة )?الرئيسية|ودجت|البطاقة""")
        val said = place.containsMatchIn(q)
        val now = made<Change.Home>("home")?.after ?: app.home
        fun put(next: HomeState) { if (next.shown == app.home.shown) h.problem(Msg("Home is like that already.")) else h.step("home", Change.Home(app.home, next, app.cards.associate { it.id to it.name })) }
        if (said && (op == Commands.Op.RESET || op == Commands.Op.SET && has(q, "default", "الافتراضي"))) { put(app.homeDefault); return true }
        val relation = Regex("""\b(above|before|over|on top of|below|under|after|beneath)\b(?! (?:home|the home))|فوق|قبل|تحت|بعد""").find(q)
        val front = if (relation != null) q.substring(0, relation.range.first) else q
        val cards = Catalog.find(front.replace(place, " "), app.cards, Catalog.cards, h::shown).map { it.id }
        val gone = op == Commands.Op.HIDE || op == Commands.Op.DELETE || op == Commands.Op.OFF
        // Without the word Home only the full name of a card counts, and only where it cannot mean anything else.
        val exact = app.cards.any { x -> listOf(x.name, h.shown(x.name)).any { KnowledgeBase.fold(it.lowercase()) == KnowledgeBase.fold(front.trim().removePrefix("the ").removePrefix("my ").trim()) } }
        if (cards.isEmpty()) { if (!said || op !in setOf(Commands.Op.ADD, Commands.Op.MOVE, Commands.Op.HIDE, Commands.Op.SHOW, Commands.Op.KEEP, Commands.Op.SAVE)) return false; h.problem(Msg("Which card of Home do you mean? For example: move Accounts to the top of Home.")); return true }
        // "Show my cash flow" asks for the figures and not for a card.
        if (!said && !(exact && op == Commands.Op.HIDE || op == Commands.Op.MOVE && (relation != null || TOP.containsMatchIn(q)))) return false
        if (gone) { put(now.copy(hidden = now.hidden + cards)); return true }
        if (op !in setOf(Commands.Op.ADD, Commands.Op.MOVE, Commands.Op.SHOW, Commands.Op.KEEP, Commands.Op.SAVE, Commands.Op.SET, Commands.Op.ON)) return false
        val hidden = now.hidden - cards.toSet()
        val rest = now.order.filter { it !in cards }
        val anchor = relation?.let { Catalog.find(q.substring(it.range.last + 1), app.cards, Catalog.cards, h::shown).firstOrNull { x -> x.id !in cards }?.id }
        val order = when {
            anchor != null -> { val at = rest.indexOf(anchor) + if (relation.value in setOf("above", "before", "over", "on top of", "فوق", "قبل")) 0 else 1; rest.take(at) + cards + rest.drop(at) }
            TOP.containsMatchIn(q) -> cards + rest
            BOTTOM.containsMatchIn(q) || cards.any { it in now.hidden } -> rest + cards
            else -> { if (cards.all { it !in now.hidden }) { h.problem(Msg("Where should it go? Say to the top, to the bottom, or above another card.")); return true }; rest + cards }
        }
        put(HomeState(order, hidden))
        return true
    }

    // ---- the look

    private fun theme(op: Commands.Op, q: String): Boolean {
        val app = r.app ?: return false
        if (op !in setOf(Commands.Op.SET, Commands.Op.ON, Commands.Op.SHOW, Commands.Op.SAVE, Commands.Op.MOVE)) return false
        val word = Regex("""\b(?:theme|mode|look|appearance|skin|style)\b|(?:ال)?(?:مظهر|سمة|ثيم|وضع)""")
        if (Regex("""\bcolou?r\b|لون""").containsMatchIn(q) && !word.containsMatchIn(q)) return false
        val found = Catalog.find(q.replace(word, " "), app.themes, Catalog.themes, h::shown).firstOrNull()
        val rest = found?.let { x -> Commands.words(q.replace(word, " ")).filter { w -> (listOf(x.name, h.shown(x.name)) + Catalog.themes[x.id].orEmpty()).none { KnowledgeBase.fold(it.lowercase()).split(' ').contains(w) } && w !in setOf("pure", "app", "whole", "full", "use", "now") } }
        if (found == null) {
            // Dark, light and automatic are choices of their own.
            if (!word.containsMatchIn(q) || has(q, "dark", "light", "system", "automatic", "simple", "داكن", "فاتح", "النظام", "بسيط")) return false
            if (!Regex("""\btheme\b|سمة|ثيم""").containsMatchIn(q)) return false
            h.problem(Msg("I found no theme with that name. All of them are under Appearance.")); return true
        }
        if (!word.containsMatchIn(q) && rest!!.isNotEmpty()) return false
        if (found.id == app.theme) h.problem(Msg("%1 is your theme already.", Arg.Term(found.name))) else h.step("theme", Change.Theme(app.themes.firstOrNull { it.id == app.theme }, found))
        return true
    }

    private fun paint(op: Commands.Op, q: String): Boolean {
        if (op !in setOf(Commands.Op.SET, Commands.Op.SAVE, Commands.Op.PAINT)) return false
        if (op != Commands.Op.PAINT && !Regex("""\bcolou?r\b|لون""").containsMatchIn(q)) return false
        val cut = Regex("""\s(?:to|in|as|إلى|الى)\s""").findAll(q).lastOrNull()?.range
        val (name, value) = Catalog.color(if (cut != null) q.substring(cut.last) else q) ?: run { h.problem(Msg("Which color? For example: change the color of Cash to emerald.")); return true }
        val words = Catalog.colors.filter { it.first == name }.flatMap { it.third }
        val target = (if (cut != null) q.substring(0, cut.first) else words.fold(q) { a, w -> a.replace(w, " ") }).replace(Regex("""\bcolou?r\b|لون"""), " ")
        val kind = Regex("""\b(account|wallet|category|goal)\b|حساب|فئة|هدف""").find(target)?.value
        val x: Any? = when (kind) {
            "account", "wallet", "حساب" -> h.account(target); "category", "فئة" -> h.category(target); "goal", "هدف" -> h.goal(target)
            else -> h.account(target)?.takeIf { a -> Commands.score(Commands.words(target), a.name) >= 100 } ?: h.category(target) ?: h.goal(target) ?: h.account(target)
        }
        if (x == null) { h.problem(Msg("I found nothing with that name.")); return true }
        val id = when (x) { is Account -> "a${x.id}"; is Category -> "c${x.id}"; is Goal -> "g${x.id}"; else -> "" }
        h.step("p$id", Change.Paint(x, value, name), x)
        return true
    }

    // ---- plans, prices, counting

    private fun moneyPlan(op: Commands.Op, q: String): Boolean {
        if (op !in setOf(Commands.Op.SET, Commands.Op.ON, Commands.Op.DIVIDE, Commands.Op.SAVE)) return false
        val parts = Regex("""\b(\d{1,3})\s*[/:]\s*(\d{1,3})\s*[/:]\s*(\d{1,3})\b""").find(q)?.groupValues?.drop(1)?.map { it.toLong() * 100 }
        val plan = when {
            parts != null -> if (parts.sum() != MoneyMath.BPS) { h.problem(Msg("The three parts have to add up to 100.")); return true } else if (parts == listOf(5_000L, 3_000L, 2_000L)) MoneyPlan(PlanKind.FIFTY) else MoneyPlan(PlanKind.CUSTOM, parts[0], parts[1], parts[2])
            Regex("""\bpay (?:myself|yourself) first\b""").containsMatchIn(q) -> MoneyPlan.of(PlanKind.PAY_FIRST)
            Regex("""\b(?:zero[- ]based|every dinar a job)\b""").containsMatchIn(q) -> MoneyPlan.of(PlanKind.ZERO)
            else -> return false
        }
        h.step("plan", Change.Plan(MoneyPlan.read(r.app?.plan.orEmpty()), plan))
        return true
    }

    /** "Set the dollar to 150,000" is the price of a hundred, as everybody says it. */
    private fun rate(op: Commands.Op, q: String): Boolean {
        if (op != Commands.Op.SET || c.currency == "USD") return false
        if (!Regex("""\b(?:dollars?|usd|exchange rate)\b|\$|(?:ال)?دولار|سعر الصرف""").containsMatchIn(q)) return false
        val cut = Regex("""\s(?:to|at|is|=|إلى|الى)\s""").findAll(q).lastOrNull()?.range ?: return false
        val v = h.figures(q.substring(cut.last)).firstOrNull()?.amount ?: return false
        // "1,500" is meant for one dollar.
        val hundred = if (Regex("""\b(?:100|hundred)\b|١٠٠|مئة""").containsMatchIn(q.substring(0, cut.first)) || v >= 20_000) v else v * 100
        h.step("rate", Change.Rate(hundred))
        return true
    }

    /** What was counted by hand, against the balance of that wallet and of no other. */
    private fun count(op: Commands.Op, q: String): Boolean {
        if (op != Commands.Op.COUNT) return false
        val v = h.figures(q).firstOrNull()?.amount ?: return false
        val said = h.figures(q).first().let { q.removeRange(it.start, it.end) }
        val wallets = c.balances.filter { it.account.type == AccountType.CASH && !it.account.archived }
        val b = h.account(said)?.let { a -> c.balances.first { it.account.id == a.id } }?.takeIf { it.account.type == AccountType.CASH || Commands.score(Commands.words(said), it.account.name) >= 100 } ?: wallets.firstOrNull() ?: run { h.problem(Msg("Add an account of the type Cash first.")); return true }
        val real = h.inside(b.account, v)
        if (real == b.current) h.problem(Msg("Matches expected balance")) else h.step("b${b.account.id}", Change.Balance(b.account, b.current, real))
        return true
    }

    private fun pay(op: Commands.Op, q: String): Boolean {
        if (op != Commands.Op.PAY) return false
        val said = Commands.words(q)
        fun <T> pick(l: List<T>, name: (T) -> String): T? = l.map { it to Commands.score(said, name(it)) }.filter { it.second >= 40 }.maxByOrNull { it.second }?.first
        val open = r.installments.filter { it.paid < it.count }
        val turns = r.circles.filter { it.paid < it.members }
        val x: Any = pick(open) { it.name } ?: pick(turns) { it.name } ?: when {
            Regex("""\binstall?ments?\b|قسط""").containsMatchIn(q) -> open.singleOrNull() ?: run { h.problem(Msg(if (open.isEmpty()) "There is no open installment plan." else "Which one? Say its name.")); return true }
            Regex("""\bcircle\b|جمعية""").containsMatchIn(q) -> turns.singleOrNull() ?: run { h.problem(Msg(if (turns.isEmpty()) "There is no open savings circle." else "Which one? Say its name.")); return true }
            else -> return false
        }
        h.step("pay", when (x) { is Installment -> Change.Pay(Change.Pay.INSTALLMENT, x.id, x.name, x.plan.nextAmount ?: 0, x.accountId); is SavingsCircle -> Change.Pay(Change.Pay.CIRCLE, x.id, x.name, x.share, x.accountId); else -> return false })
        return true
    }

    // ---- new records of the other parts of the app

    private fun newThing(op: Commands.Op, q: String, raw: String): Boolean {
        fun add(x: Any, key: String) { h.step("+$key", Change.Row(null, x), x) }
        fun clean(s: String) = s.replace(Regex("""^\s*(?:for|of|called|named|:|the|my|a|an|new)\s+""", RegexOption.IGNORE_CASE), "").trim(' ', ',', ':', '-', '"', '\'', '“', '”').take(60)
        // "Always put Bolt under Transport" is a rule for everything that is still to come.
        if (op == Commands.Op.ALWAYS || op == Commands.Op.ADD && Regex("""^\s*(?:a |an |new )?(?:automatic )?rule\b|^\s*قاعدة""").containsMatchIn(q)) {
            val m = Regex("""^\s*(?:(?:a|an|new|automatic)\s+)*(?:rule)?\s*(?:that|to|for|:)?\s*(?:always\s+)?(?:put|puts|file|book|sort|categorize|move|ضع|صنف|قاعدة)?\s*(.+?)\s+(?:in|into|under|as|to|goes to|تحت|في)\s+(.+)$""").find(q) ?: return false
            val name = clean(raw.substring(m.groups[1]!!.range))
            val category = h.category(m.groupValues[2]) ?: run { h.problem(Msg("I found no category with that name.")); return true }
            if (name.isEmpty()) return false
            add(Rule(name = name, payeeContains = name, setCategoryId = category.id), "rule$name"); return true
        }
        if (op != Commands.Op.ADD) return false
        val figure = h.figures(q).firstOrNull { it.amount > 0 }
        Regex("""^\s*(?:(?:a|an|new|my)\s+)*(?:loyalty|gift|club|member(?:ship)?|shop|points?)\s*card\b\s*(?:called|named|for|:)?\s*(.+?)\s*(?:number|code|no\.?|#)?\s*([\p{L}\d]*\d[\d -]{3,}\d)\s*$""").find(q)?.let { m -> add(CardIdea(clean(raw.substring(m.groups[1]!!.range)), m.groupValues[2].filter { it.isLetterOrDigit() }), "card"); return true }
        Regex("""\b(?:to|on|in)\s+(?:my |the )?(?:wait(?:ing)?[- ]?(?:first)?[- ]?list|wish ?list|cooling[- ]off list)\b|إلى قائمة الانتظار""").find(q)?.let { m ->
            val f = figure ?: run { h.problem(Msg("Say a name and an amount, such as: add a shortcut Noori Food 7,000 for Food.")); return true }
            val name = clean(raw.substring(0, m.range.first).removeRange(minOf(f.start, m.range.first), minOf(f.end, m.range.first)))
            if (name.isNotEmpty()) { add(PlannedPurchase(name = name, amount = f.amount, createdAt = 0, decideAt = 0), "wait$name"); return true }
        }
        Regex("""^\s*(?:(?:a|an|new|my|shopping|bazaar|grocery)\s+)*list\s+(?:called|named|for|:)?\s*(.+)$""").find(q)?.let { m -> val name = clean(raw.substring(m.groups[1]!!.range)); if (name.isNotEmpty()) { add(ShoppingList(name = name), "list$name"); return true } }
        Regex("""^\s*(?:(?:a|an|new)\s+)*(?:(?:cost|expense|trip|split|shared)\s+)?group\s+(?:called|named|for|:)?\s*(.+?)\s+(?:with|of|between|مع)\s+(.+)$|^\s*مجموعة\s+(.+?)\s+مع\s+(.+)$""").find(q)?.let { m ->
            val (a, b) = listOfNotNull(m.groups[1] ?: m.groups[3], m.groups[2] ?: m.groups[4])
            val people = raw.substring(b.range).split(Regex(""",|\band\b|،|\sو(?=\S)|&""")).map { it.trim(' ', '.') }.filter { it.isNotEmpty() && it.lowercase() !in setOf("me", "myself", "أنا") }
            if (people.isNotEmpty()) { add(SplitGroup(name = clean(raw.substring(a.range)), currency = c.currency, members = listOf(h.shown("Me")) + people), "group"); return true }
        }
        val from = Regex("""\bfrom\s+(.+?)(?:\s+(?:for|in|with|every)\b|$)""").find(q)?.let { h.account(it.groupValues[1]) } ?: h.spending() ?: return false
        Regex("""\b(?:savings? )?circle\b|gam'?e?ya|جمعية|سلفة""").find(q)?.let { word ->
            val members = Regex("""\b(\d{1,3})\s*(?:members?|people|persons?|friends|شخص|أشخاص|اشخاص)\b""").find(q)
            val turn = Regex("""\bturn\s*(?:is|number|no\.?|#)?\s*(\d{1,3})\b|\b(\d{1,3})(?:st|nd|rd|th)\s+turn|دوري\s*(\d{1,3})""").find(q)
            val blank = listOfNotNull(members, turn).fold(q) { s, m -> s.replaceRange(m.range, " ".repeat(m.value.length)) }
            val share = h.figures(blank).firstOrNull { it.amount > 0 }?.amount
            val n = members?.groupValues?.get(1)?.toInt()
            if (share == null || n == null || n !in 2..200) { h.problem(Msg("Say the monthly part and how many people, such as: add a savings circle 100,000 with 10 people, my turn is 4.")); return true }
            val at = turn?.groupValues?.drop(1)?.first { it.isNotEmpty() }?.toInt()?.coerceIn(1, n) ?: n
            val name = Regex("""(?:called|named)\s+(\S.*?)(?=\s+\d|\s+with|$)""").find(q)?.let { clean(raw.substring(it.groups[1]!!.range)) } ?: h.shown("Savings circle")
            add(SavingsCircle(name = name, share = h.inside(from, share), members = n, turn = at, every = Recurrence(Frequency.MONTHLY, 1, c.today.plusMonths(1)), accountId = from.id), "circle${word.range.first}"); return true
        }
        Regex("""\binstall?ments?\b(?: plan)?(?: (?:for|of|called|named))?|بالأقساط|أقساط|تقسيط""").find(q)?.let { word ->
            val t = Terms.read(q, h::figures)
            val n = t.months
            fun v(f: Figure) = f.own?.amount ?: f.amount
            val base = (t.total ?: t.monthly)
            if (n == null || base == null) { h.problem(Msg("Say what it is, the whole price and in how many parts, such as: add an installment iPhone 1,200,000 in 12 months.")); return true }
            // "100,000 a month for 12 months" says the whole price as well.
            val whole = t.total?.let(::v)?.takeIf { w -> t.monthly == null || w > v(t.monthly) } ?: MoneyMath.mulDiv(v(t.monthly ?: base), n.toLong(), 1)
            var name = raw
            val gone = listOfNotNull(t.total?.let { it.start until it.end }, t.monthly?.let { it.start until it.end }, word.range) + Regex("""\b\d{1,3}\s*(?:monthly\s+)?(?:payments?|months?|years?|parts?|installments?|times)\b|\d{1,3}\s*(?:شهر|أشهر|اشهر|سنة|سنوات|دفعة|دفعات|قسط)|\b(?:starting|beginning|from|on|due)\b(?: on)?(?: the)? (?:tomorrow|next month|\d{1,2}(?:st|nd|rd|th)?\b.*|[a-z]{3,9} \d{1,2}.*)$""").findAll(q).map { it.range }
            gone.sortedByDescending { it.first }.fold(Int.MAX_VALUE) { from, x -> if (x.first < name.length) name = name.replaceRange(x.first, minOf(x.last + 1, from, name.length), " "); x.first }
            name = name.replace(Regex("""\b(?:in|over|for|of|an?|the|plan|iqd|usd|dinars?|dollars?|from|my|new|total|with|on|monthly|per|each|every|month|months|take|pay|paying|deduct|and|starting|me)\b|\$|دينار|دولار|على|في|شهريا|لمدة""", RegexOption.IGNORE_CASE), " ").replace(Regex("\\s+"), " ")
            if (clean(name).isEmpty()) name = h.shown("Installment")
            val start = FutureDay.read(Terms.undated(q), c.today)?.takeIf { it > c.today } ?: c.today.plusMonths(1)
            val own = base.own?.takeIf { it.currency != from.currency }?.copy(amount = whole)
            val here = if (base.own == null) h.inside(from, whole) else h.inside(from, MoneyMath.mulDiv(whole, base.amount, maxOf(1L, base.own.amount)))
            add(Installment(name = clean(name), total = here, count = n, paid = 0, every = Recurrence(Frequency.MONTHLY, 1, start), accountId = from.id, foreign = own), "installment"); return true
        }
        // "Add 30,000 dinner to the group Trip": paid by the owner of the phone, shared as always in that group.
        if (figure != null) Regex("""\s(?:to|in|for|into)\s+(?:the |my )?(?:group\s+)?(.+)$""").findAll(q).lastOrNull()?.let { m ->
            val g = r.groups.firstOrNull { !it.archived && Commands.score(Commands.words(m.groupValues[1]), it.name) >= 100 }
            if (g != null && ("group" in q || "costs" in q)) {
                val title = clean(raw.substring(0, m.range.first).let { s -> if (figure.end <= s.length) s.removeRange(figure.start, figure.end) else s }.replace(Regex("""\b(?:cost|expense|iqd|dinars?|an?)\b""", RegexOption.IGNORE_CASE), " ").replace(Regex("\\s+"), " "))
                add(SplitCost(groupId = g.id, title = title.ifEmpty { h.shown("Expense") }, amount = figure.amount, paidBy = 0, shares = g.usual, date = c.today), "cost${figure.amount}$title"); return true
            }
        }
        return false
    }

    private inline fun <reified T : Change> made(key: String): T? = h.made(key) as? T

    companion object {
        private val ORDINALS = listOf(listOf("first", "far left", "leftmost", "الأول"), listOf("second", "الثاني"), listOf("third", "الثالث"), listOf("fourth", "الرابع"), listOf("last", "far right", "rightmost", "الأخير"))
        private val TOP = Regex("""\b(?:top|first|start|beginning|very top|up)\b|(?:ال)?(?:أعلى|اعلى|أول)""")
        private val BOTTOM = Regex("""\b(?:bottom|last|end|down)\b|(?:ال)?(?:أسفل|اسفل|آخر|نهاية)""")

        /** "Ahmed owes me 20,000 for lunch" and "I owe Sara 5,000". Neither begins with a verb. */
        fun debtOf(text: String, c: FinanceContext, figures: (String) -> List<Figure>): Iou? {
            val low = text.lowercase()
            if (low.trimEnd().endsWith("?") || Regex("""^\s*(?:how|what|who|does|do|if|when|كم|هل)\b""").containsMatchIn(low)) return null
            val m = Regex("""^\s*(?:note that |add that |remember that )?(\p{L}[\p{L}' ]{0,30}?)\s+owes? me\s+(.+)$""").find(low)
            val n = if (m == null) Regex("""^\s*(?:note that |add that |remember that )?i owe\s+(\p{L}[\p{L}']*(?:\s\p{L}[\p{L}']*)?)\s+(.*\d.*)$""").find(low) else null
            val hit = m ?: n ?: return null
            val f = figures(hit.groupValues[2]).firstOrNull { it.amount > 0 } ?: return null
            val name = text.substring(hit.groups[1]!!.range).trim().replaceFirstChar { it.uppercase() }
            val note = Regex("""\bfor\s+(.+)$""").find(hit.groupValues[2])?.let { text.substring(hit.groups[2]!!.range).substring(it.groups[1]!!.range).trim(' ', '.') }.orEmpty()
            return Iou(person = name, amount = if (m != null) f.amount else -f.amount, currency = c.currency, date = c.today, note = note)
        }
    }
}
