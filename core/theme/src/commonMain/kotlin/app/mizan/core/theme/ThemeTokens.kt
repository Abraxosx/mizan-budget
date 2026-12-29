package app.mizan.core.theme

enum class GradientType { LINEAR, RADIAL, SWEEP }
enum class CardLook { TONAL, BORDERED, HAIRLINE, TINT, ELEVATED }
enum class ThemeGroup(val title: String) {
    CLASSIC("Classic and dark precision"), GRADIENT("Gradients"), LUXURY("Luxury and editorial"), VIBRANT("Vibrant and expressive"), AMOLED("True AMOLED"), CUSTOM("Your themes")
}

/** Two or three colours that flow into each other. [stops] are percentages, one for every colour, [strength] is how much of it is seen. */
data class Gradient(val colors: List<Int>, val angle: Int = 135, val type: GradientType = GradientType.LINEAR, val stops: List<Int> = even(colors.size), val strength: Int = 100) {
    /** [part] in percent, 0 leaves the first colour alone. [calm] is the colour it fades back to. */
    fun toned(part: Int, calm: Int): Gradient = if (part >= 100) this else copy(colors = colors.map { Argb.mix(calm, it, part.coerceAtLeast(0) / 100.0) })

    companion object { fun even(n: Int): List<Int> = List(n) { if (n < 2) 0 else it * 100 / (n - 1) } }
}

/** Every colour and measure of a look. Colours are 0xAARRGGBB. */
data class ThemeTokens(
    val id: String, val name: String, val group: ThemeGroup, val dark: Boolean,
    val background: Int, val topBar: Int, val navBar: Int,
    val card: Int, val raised: Int, val sheet: Int,
    /** The width in tenths of a dp, the opacity in percent. */
    val line: Int, val lineWidth: Int, val lineAlpha: Int,
    val primary: Int, val secondary: Int, val button: Int, val onButton: Int, val navActive: Int, val fab: Int, val onFab: Int, val selected: Int, val focus: Int,
    val text: Int, val muted: Int, val hint: Int, val heroInk: Int,
    val income: Int, val expense: Int, val savings: Int, val warning: Int, val over: Int, val transfer: Int,
    val chart: List<Int>, val track: Int, val marker: Int,
    val hero: Gradient,
    val action: Gradient? = null, val progress: Gradient? = null, val canvas: Gradient? = null,
    val look: CardLook = CardLook.TONAL,
    /** 0 leaves it to the general setting. */
    val radius: Int = 0, val padding: Int = 0, val font: String = "",
    val glow: Boolean = false,
    /** Texts on buttons and gradients choose white or black by themselves. */
    val autoInk: Boolean = true,
    val dynamic: Boolean = false,
) {
    /** A screen that switches its pixels off. */
    val amoled: Boolean get() = dark && background == Argb.BLACK

    /** The gradient of the big card as it is painted, with a text colour that can be read on every part of it. */
    fun heroFor(intensity: Int): Pair<Gradient, Int> = painted(hero, intensity)
    fun painted(g: Gradient, intensity: Int): Pair<Gradient, Int> {
        val calm = g.colors[g.colors.size / 2]
        val toned = g.toned(g.strength * intensity / 100, calm)
        if (!autoInk && toned.colors.all { Argb.contrast(heroInk, it) >= Contrast.LARGE }) return toned to heroInk
        val ink = Contrast.ink(toned.colors)
        return toned.copy(colors = Contrast.under(ink, toned.colors)) to ink
    }

    /** The pairs that have to be readable, with the ratio each of them needs. */
    fun pairs(): List<Pairing> = buildList {
        val papers = listOf("page" to background, "card" to card)
        for ((where, paper) in papers) {
            add(Pairing("text", where, text, paper, Contrast.AA)); add(Pairing("muted", where, muted, paper, Contrast.AA)); add(Pairing("hint", where, hint, paper, Contrast.LARGE)); add(Pairing("primary", where, primary, paper, Contrast.AA))
        }
        add(Pairing("text", "raised", text, raised, Contrast.AA)); add(Pairing("muted", "raised", muted, raised, Contrast.AA)); add(Pairing("text", "sheet", text, sheet, Contrast.AA))
        add(Pairing("onButton", "button", onButton, button, Contrast.AA)); add(Pairing("onFab", "fab", onFab, fab, Contrast.LARGE)); add(Pairing("text", "selected", text, selected, Contrast.AA))
        add(Pairing("navActive", "navBar", navActive, navBar, Contrast.LARGE)); add(Pairing("muted", "navBar", muted, navBar, Contrast.AA)); add(Pairing("text", "topBar", text, topBar, Contrast.AA))
        for ((n, c) in listOf("income" to income, "expense" to expense, "savings" to savings, "warning" to warning, "over" to over, "transfer" to transfer)) add(Pairing(n, "card", c, card, Contrast.AA))
    }

    fun hardToRead(): List<Pairing> = pairs().filter { it.ratio < it.needed }

    /** The same look with every text moved just as far as it takes to read it. */
    fun readable(): ThemeTokens {
        val papers = listOf(background, card, raised, sheet, topBar)
        val ink = Contrast.fix(text, papers + selected, Contrast.AA)
        fun money(c: Int) = Contrast.fix(c, listOf(card, background))
        return copy(
            text = ink, muted = Contrast.fix(muted, listOf(background, card, raised, navBar)), hint = Contrast.fix(hint, listOf(background, card), Contrast.LARGE), primary = Contrast.fix(primary, listOf(background, card)),
            secondary = Contrast.fix(secondary, listOf(background, card), Contrast.LARGE), onButton = Contrast.fix(if (autoInk) Contrast.ink(listOf(button)) else onButton, listOf(button)), onFab = Contrast.fix(if (autoInk) Contrast.ink(listOf(fab)) else onFab, listOf(fab)),
            navActive = Contrast.fix(navActive, listOf(navBar), Contrast.LARGE), income = money(income), expense = money(expense), savings = money(savings), warning = money(warning), over = money(over), transfer = money(transfer),
        )
    }

    /** The accent somebody chose before there were themes, or picked for a theme of the app. */
    fun withAccent(c: Int): ThemeTokens = copy(primary = if (dark) Argb.mix(c, Argb.WHITE, 0.45) else c, secondary = if (dark) Argb.mix(c, Argb.WHITE, 0.45) else c, button = if (dark) Argb.mix(c, Argb.WHITE, 0.45) else c, navActive = if (dark) Argb.mix(c, Argb.WHITE, 0.45) else c,
        fab = if (dark) Argb.mix(c, Argb.WHITE, 0.45) else c, focus = c, selected = Argb.mix(card, c, if (dark) 0.28 else 0.12), hero = Gradient(listOf(if (dark) Argb.mix(c, Argb.BLACK, 0.3) else c, Argb.mix(c, Argb.BLACK, if (dark) 0.62 else 0.3)))).readable()
}

data class Pairing(val ink: String, val on: String, val color: Int, val paper: Int, val needed: Double) { val ratio: Double get() = Argb.contrast(color, paper) }

/** Colours of income and expense that somebody prefers, whatever the theme. */
enum class MoneyPreset(val title: String, val up: Int, val down: Int) {
    THEME("As in the theme", 0, 0), GREEN_CORAL("Green and coral", 0xFF1F8A5B.toInt(), 0xFFE0604C.toInt()), TEAL_ORANGE("Teal and orange", 0xFF0E8F8A.toInt(), 0xFFE07B1A.toInt()),
    BLUE_RED("Blue and red", 0xFF1F6FD0.toInt(), 0xFFD6362F.toInt()), MONO("Only plus and minus", 1, 1);

    fun on(t: ThemeTokens): ThemeTokens = when (this) {
        THEME -> t
        MONO -> t.copy(income = t.text, expense = t.text)
        else -> t.copy(income = up, expense = down, over = down).readable()
    }
}
