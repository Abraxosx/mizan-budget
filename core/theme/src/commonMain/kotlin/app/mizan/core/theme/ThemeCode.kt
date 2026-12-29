package app.mizan.core.theme

/**
 * A theme as one line of JSON that can be sent, kept and read again. It is flat, so this file needs no library. What cannot be
 * read is refused as a whole: half a theme would be worse than none.
 */
object ThemeCode {
    private const val VERSION = 1
    private const val LONGEST = 8_000

    fun write(t: ThemeTokens): String = buildString {
        append("{\"mizan\":").append(VERSION)
        fun s(k: String, v: String) { append(",\"").append(k).append("\":\""); for (c in v) when { c == '"' || c == '\\' -> append('\\').append(c); c < ' ' -> append(' '); else -> append(c) }; append('"') }
        fun n(k: String, v: Int) { append(",\"").append(k).append("\":").append(v) }
        s("name", t.name); n("dark", if (t.dark) 1 else 0)
        for ((k, v) in colors(t)) s(k, Argb.hex(v))
        s("chart", t.chart.joinToString(",") { Argb.hex(it) }); s("hero", gradient(t.hero)); t.action?.let { s("action", gradient(it)) }; t.progress?.let { s("progress", gradient(it)) }; t.canvas?.let { s("canvas", gradient(it)) }
        n("lineWidth", t.lineWidth); n("lineAlpha", t.lineAlpha); s("look", t.look.name); n("radius", t.radius); n("padding", t.padding); s("font", t.font); n("glow", if (t.glow) 1 else 0); n("autoInk", if (t.autoInk) 1 else 0)
        append('}')
    }

    private fun colors(t: ThemeTokens): List<Pair<String, Int>> = ThemeField.entries.map { it.key to it.get(t) }
    private fun gradient(g: Gradient) = listOf(g.type.name, "${g.angle}", "${g.strength}", g.colors.joinToString(",") { Argb.hex(it) }, g.stops.joinToString(",")).joinToString(";")

    fun gradientOf(text: String): Gradient? {
        val p = text.split(';'); if (p.size != 5) return null
        val type = GradientType.entries.firstOrNull { it.name == p[0] } ?: return null
        val angle = p[1].toIntOrNull()?.takeIf { it in 0..360 } ?: return null; val strength = p[2].toIntOrNull()?.takeIf { it in 0..100 } ?: return null
        val colors = p[3].split(',').map { Argb.parse(it) ?: return null }; val stops = p[4].split(',').map { it.toIntOrNull()?.takeIf { x -> x in 0..100 } ?: return null }
        if (colors.size !in 2..3 || stops.size != colors.size || stops != stops.sorted()) return null
        return Gradient(colors, angle, type, stops, strength)
    }

    /** Null when [text] is no theme of this app, or a damaged one. */
    fun read(text: String, id: String): ThemeTokens? {
        val t = text.trim(); if (t.length > LONGEST) return null
        val m = flat(t.substring(t.indexOf('{').takeIf { it >= 0 } ?: return null)) ?: return null
        if (m["mizan"]?.toIntOrNull() != VERSION) return null
        fun number(k: String, r: IntRange): Int? = m[k]?.toIntOrNull()?.takeIf { it in r }
        fun optional(k: String): Pair<Boolean, Gradient?> = m[k]?.let { gradientOf(it).let { g -> (g != null) to g } } ?: (true to null)
        val dark = number("dark", 0..1) ?: return null
        var out = Themes.blank(dark == 1)
        val page = Argb.parse(m[ThemeField.BACKGROUND.key] ?: return null) ?: return null
        for (f in ThemeField.entries - ThemeField.BACKGROUND) out = f.set(out, Argb.parse(m[f.key] ?: return null) ?: return null)
        out = out.copy(background = page)
        val chart = m["chart"]?.split(',')?.map { Argb.parse(it) ?: return null }?.takeIf { it.size in 1..8 } ?: return null
        val hero = m["hero"]?.let(::gradientOf) ?: return null
        val (a, action) = optional("action"); val (p, progress) = optional("progress"); val (c, canvas) = optional("canvas"); if (!a || !p || !c) return null
        return out.copy(
            id = id, name = m["name"].orEmpty().trim().take(40).ifEmpty { return null }, group = ThemeGroup.CUSTOM, chart = chart, hero = hero, action = action, progress = progress, canvas = canvas,
            lineWidth = number("lineWidth", 0..20) ?: return null, lineAlpha = number("lineAlpha", 0..100) ?: return null, look = CardLook.entries.firstOrNull { it.name == m["look"] } ?: return null,
            radius = number("radius", 0..28) ?: return null, padding = number("padding", 0..24) ?: return null, font = m["font"].orEmpty().take(20), glow = number("glow", 0..1) == 1, autoInk = number("autoInk", 0..1) != 0,
        )
    }

    /** Reads {"a":"b","c":1} and nothing more nested than that. */
    internal fun flat(s: String): Map<String, String>? {
        var i = 0; val out = LinkedHashMap<String, String>()
        fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun string(): String? {
            if (i >= s.length || s[i] != '"') return null
            i++; val b = StringBuilder()
            while (i < s.length && s[i] != '"') { if (s[i] == '\\') { i++; if (i >= s.length) return null }; b.append(s[i++]) }
            if (i >= s.length) return null
            i++; return b.toString()
        }
        skip(); if (i >= s.length || s[i++] != '{') return null
        while (true) {
            skip(); val k = string() ?: return null
            skip(); if (i >= s.length || s[i++] != ':') return null
            skip()
            val v = if (i < s.length && s[i] == '"') string() ?: return null else { val from = i; while (i < s.length && (s[i].isDigit() || s[i] == '-')) i++; s.substring(from, i).ifEmpty { return null } }
            out[k] = v; skip()
            when (s.getOrNull(i++)) { ',' -> continue; '}' -> return out; else -> return null }
        }
    }
}

/** Every single colour somebody can change, with where it is found in the studio. */
enum class ThemeField(val key: String, val title: String, val part: Part, val get: (ThemeTokens) -> Int, val set: (ThemeTokens, Int) -> ThemeTokens) {
    BACKGROUND("bg", "Page", Part.CANVAS, { it.background }, { t, c -> t.withPage(c) }),
    TOP_BAR("top", "Top bar", Part.CANVAS, { it.topBar }, { t, c -> t.copy(topBar = c) }),
    NAV_BAR("nav", "Bottom bar", Part.CANVAS, { it.navBar }, { t, c -> t.copy(navBar = c) }),
    CARD("card", "Cards", Part.CARDS, { it.card }, { t, c -> t.copy(card = c) }),
    RAISED("raised", "Raised parts", Part.CARDS, { it.raised }, { t, c -> t.copy(raised = c) }),
    SHEET("sheet", "Forms from below", Part.CARDS, { it.sheet }, { t, c -> t.copy(sheet = c) }),
    LINE("line", "Lines", Part.CARDS, { it.line }, { t, c -> t.copy(line = c) }),
    PRIMARY("primary", "Main accent", Part.ACCENTS, { it.primary }, { t, c -> t.copy(primary = c) }),
    SECONDARY("second", "Second accent", Part.ACCENTS, { it.secondary }, { t, c -> t.copy(secondary = c) }),
    BUTTON("button", "Buttons", Part.ACCENTS, { it.button }, { t, c -> t.copy(button = c) }),
    ON_BUTTON("onButton", "Text on buttons", Part.ACCENTS, { it.onButton }, { t, c -> t.copy(onButton = c, autoInk = false) }),
    NAV_ACTIVE("navOn", "Open tab", Part.ACCENTS, { it.navActive }, { t, c -> t.copy(navActive = c) }),
    FAB("fab", "Plus button", Part.ACCENTS, { it.fab }, { t, c -> t.copy(fab = c) }),
    ON_FAB("onFab", "Sign on the plus button", Part.ACCENTS, { it.onFab }, { t, c -> t.copy(onFab = c, autoInk = false) }),
    SELECTED("selected", "Chosen chips and switches", Part.ACCENTS, { it.selected }, { t, c -> t.copy(selected = c) }),
    FOCUS("focus", "Outline of the open field", Part.ACCENTS, { it.focus }, { t, c -> t.copy(focus = c) }),
    TEXT("text", "Text", Part.TEXT, { it.text }, { t, c -> t.copy(text = c) }),
    MUTED("muted", "Quiet text", Part.TEXT, { it.muted }, { t, c -> t.copy(muted = c) }),
    HINT("hint", "Hints", Part.TEXT, { it.hint }, { t, c -> t.copy(hint = c) }),
    HERO_INK("heroInk", "Figure on the big card", Part.TEXT, { it.heroInk }, { t, c -> t.copy(heroInk = c, autoInk = false) }),
    INCOME("income", "Income", Part.MONEY, { it.income }, { t, c -> t.copy(income = c) }),
    EXPENSE("expense", "Expense", Part.MONEY, { it.expense }, { t, c -> t.copy(expense = c) }),
    SAVINGS("savings", "Savings", Part.MONEY, { it.savings }, { t, c -> t.copy(savings = c) }),
    WARNING("warning", "Limit nearly used", Part.MONEY, { it.warning }, { t, c -> t.copy(warning = c) }),
    OVER("over", "Limit passed", Part.MONEY, { it.over }, { t, c -> t.copy(over = c) }),
    TRANSFER("transfer", "Transfers", Part.MONEY, { it.transfer }, { t, c -> t.copy(transfer = c) }),
    TRACK("track", "Empty part of bars", Part.CHARTS, { it.track }, { t, c -> t.copy(track = c) }),
    MARKER("marker", "Mark of today", Part.CHARTS, { it.marker }, { t, c -> t.copy(marker = c) });

    enum class Part(val title: String) { CANVAS("Page and bars"), CARDS("Cards and surfaces"), ACCENTS("Accents and buttons"), TEXT("Text"), MONEY("Money colors"), CHARTS("Charts and bars") }
}

/** Steps back and forward while a theme is being made. Moving one slider is one step, not a hundred. */
class ThemeHistory(first: ThemeTokens, private val most: Int = 100) {
    private val back = ArrayDeque<ThemeTokens>(); private val ahead = ArrayDeque<ThemeTokens>()
    private var held: String? = null
    var now: ThemeTokens = first; private set
    val canUndo: Boolean get() = back.isNotEmpty()
    val canRedo: Boolean get() = ahead.isNotEmpty()

    /** Changes with the same [grip] in a row belong together, until [release]. */
    fun change(next: ThemeTokens, grip: String? = null) {
        if (next == now) return
        if (grip == null || grip != held) { back.addLast(now); if (back.size > most) back.removeFirst() }
        held = grip; ahead.clear(); now = next
    }
    fun release() { held = null }
    fun undo() { back.removeLastOrNull()?.let { ahead.addLast(now); now = it }; held = null }
    fun redo() { ahead.removeLastOrNull()?.let { back.addLast(now); now = it }; held = null }
}
