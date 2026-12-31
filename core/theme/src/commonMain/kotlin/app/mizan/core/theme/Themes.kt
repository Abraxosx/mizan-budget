package app.mizan.core.theme

/** The looks that come with the app. Whatever a theme does not say is worked out from its page, its card and its accent, and every text is then checked for contrast. */
object Themes {
    const val DARK = "emerald_obsidian"
    const val LIGHT = "alabaster_light"
    const val OLED = "pure_oled_midnight"
    const val DYNAMIC = "material_you"

    private fun c(x: Long): Int = (x or 0xFF000000L).toInt()
    private fun cs(vararg x: Long): List<Int> = x.map(::c)

    private class Money(val income: Long, val expense: Long, val savings: Long, val warning: Long, val transfer: Long)
    private val onDark = Money(0x74CFA0, 0xF2A093, 0x8DBDF0, 0xE6B95C, 0xC6B2F2)
    private val onLight = Money(0x1C7C54, 0xB5483A, 0x2563A8, 0x9A6200, 0x6B4FA3)
    private val chartDark = cs(0x5CC4B6, 0xE39A74, 0x86A8DC, 0xD9B45F, 0xAC9DEB, 0xDB878E, 0x92C4A8, 0xD88BB9)
    private val chartLight = cs(0x2A9D8F, 0xC4683C, 0x4B6FA5, 0xB0892F, 0x7A6BC4, 0xB5545C, 0x5B8A72, 0xAD5389)

    private fun make(
        name: String, group: ThemeGroup, dark: Boolean, page: Long, card: Long, accent: Long, hero: List<Int>, second: Long = accent, raised: Int? = null, text: Long = if (dark) 0xECEFEE else 0x17201D, muted: Long = if (dark) 0xAEB7B4 else 0x55615D,
        line: Long = if (dark) 0xFFFFFF else 0x17201D, lineAlpha: Int = if (dark) 10 else 9, lineWidth: Int = 10, look: CardLook = CardLook.TONAL, nav: Int? = null, action: List<Int>? = null, progress: List<Int>? = null, angle: Int = 135, type: GradientType = GradientType.LINEAR,
        money: Money = if (dark) onDark else onLight, chart: List<Int> = if (dark) chartDark else chartLight, glow: Boolean = false, button: Long = accent, dynamic: Boolean = false,
    ): ThemeTokens {
        val bg = c(page); val surface = c(card); val a = c(accent); val ink = c(text)
        // Mixed with white a dark surface turns gray. With the quiet colour of the theme it stays in its family.
        val up = raised ?: if (dark) Argb.mix(surface, if (line == SLATE) c(SLATE) else c(muted), 0.11) else Argb.mix(surface, ink, 0.05)
        return ThemeTokens(
            id = name.lowercase().replace(' ', '_'), name = name, group = group, dark = dark, background = bg, topBar = bg, navBar = nav ?: if (bg == Argb.BLACK) bg else Argb.mix(bg, surface, if (dark) 1.0 else 0.35),
            card = surface, raised = up, sheet = if (bg == Argb.BLACK) c(0x050607) else if (dark) surface else bg, line = c(line), lineWidth = lineWidth, lineAlpha = lineAlpha,
            primary = a, secondary = c(second), button = c(button), onButton = Contrast.ink(listOf(c(button))), navActive = a, fab = c(button), onFab = Contrast.ink(listOf(c(button))), selected = Argb.mix(surface, a, if (dark) 0.20 else 0.13), focus = a,
            text = ink, muted = c(muted), hint = Argb.mix(c(muted), surface, 0.22), heroInk = Contrast.ink(hero), income = c(money.income), expense = c(money.expense), savings = c(money.savings), warning = c(money.warning), over = c(money.expense), transfer = c(money.transfer),
            chart = chart, track = Argb.mix(surface, ink, if (dark) 0.13 else 0.10), marker = ink, hero = Vivid.rich(Gradient(hero, angle, type)), action = action?.let { Gradient(it, 90) } ?: Vivid.flow(c(button)), progress = progress?.let { Gradient(it, 90) } ?: Vivid.flow(a), look = look, glow = glow, dynamic = dynamic,
        ).readable()
    }

    /** The hairline of the dark classics. Their surfaces lean towards it as well, so nothing of them is plain gray. */
    private const val SLATE = 0x9DB7D5L

    private val G = ThemeGroup.GRADIENT; private val X = ThemeGroup.LUXURY; private val V = ThemeGroup.VIBRANT; private val A = ThemeGroup.AMOLED; private val K = ThemeGroup.CLASSIC

    private fun amoled(name: String, card: Long, accent: Long, hero: List<Int>, second: Long = accent, line: Long = accent, lineAlpha: Int = 22, text: Long = 0xF1F3F4, muted: Long = 0xA3A9AC, money: Money = onDark, chart: List<Int> = chartDark, action: List<Int>? = null, progress: List<Int>? = null, angle: Int = 120) =
        make(name, A, true, 0x000000, card, accent, hero, second, raised = Argb.mix(c(card), c(accent), 0.02), text = text, muted = muted, line = line, lineAlpha = lineAlpha, lineWidth = 7, look = CardLook.HAIRLINE, money = money, chart = chart, action = action, progress = progress, angle = angle)

    val all: List<ThemeTokens> = listOf(
        // Classic and dark precision
        make("Emerald Obsidian", K, true, 0x0B1119, 0x151E29, 0x7CC7BE, cs(0x0D5F58, 0x07302D), button = 0x86BDB6, line = SLATE, lineAlpha = 20, lineWidth = 7, look = CardLook.HAIRLINE, muted = 0xA9B6C4, text = 0xEEF3F8),
        make("Pure OLED Midnight", K, true, 0x000000, 0x080B0F, 0x4FD1A5, cs(0x0A4D3C, 0x021C15), look = CardLook.HAIRLINE, line = SLATE, lineWidth = 7, lineAlpha = 22, muted = 0xA6B2BF, text = 0xF2F6FA).copy(name = "Pure AMOLED"),
        make("Alabaster Light", K, false, 0xF8F9FA, 0xFFFFFF, 0x0F6B5F, cs(0x0F766E, 0x0A4B46)),
        make("Slate Carbon", K, true, 0x111924, 0x1B2736, 0x8CCBE8, cs(0x24506B, 0x162C3D), line = SLATE, lineAlpha = 22, lineWidth = 7, look = CardLook.HAIRLINE, muted = 0xABB8C7, chart = cs(0x8CCBE8, 0xE39A74, 0x86A8DC, 0xD9B45F, 0xAC9DEB, 0xDB878E, 0x92C4A8, 0xD88BB9)),
        make("Warm Sand", K, false, 0xF6F0E4, 0xFFFBF2, 0x9A4A2A, cs(0x9E4E2D, 0x5F5B24), second = 0x5F6B2A, text = 0x2B241B, muted = 0x6A5E4D, chart = cs(0x9E4E2D, 0x6F7A33, 0xB0892F, 0x4F6F78, 0x8A5A83, 0xA8443F, 0x5B8A72, 0x7C6A53)),
        make("Monochrome Graphite", K, true, 0x0D1218, 0x171F29, 0xDFE7F0, cs(0x303D4C, 0x121A23), text = 0xF2F6FA, muted = 0xAAB6C4, look = CardLook.HAIRLINE, line = SLATE, lineAlpha = 24, lineWidth = 7, chart = cs(0xEAF1F8, 0xB4C2D1, 0x8595A7, 0xD0DBE6, 0x9DACBD, 0x6F8093, 0xC2CEDB, 0x92A2B4)),

        // Gradients
        make("Aurora Borealis", G, true, 0x0A1020, 0x131B2E, 0x6FE0C6, cs(0x0B8F6B, 0x0C7C9E, 0x5B3FB8), second = 0xA79BFF, action = cs(0x2BD9A6, 0x35C6E8), progress = cs(0x2BD9A6, 0x35C6E8, 0x9A86FF), glow = true),
        make("Velvet Sunset", G, true, 0x1A1119, 0x261A25, 0xFFA98A, cs(0xB43A4B, 0xB85A22, 0x9A7413), second = 0xF2C464, action = cs(0xFF8F7A, 0xFFC05C), progress = cs(0xFF7F6E, 0xFFAE5C, 0xF6D06A), text = 0xF6EDEF, muted = 0xC0AEB8, glow = true),
        make("Emerald Glass", G, true, 0x0B1613, 0x14221E, 0x7EE8BE, cs(0x2C9C75, 0x0F7A62, 0x0A4B50), action = cs(0x8CF0C6, 0x3CC79B), progress = cs(0x8CF0C6, 0x2FAE8A), look = CardLook.TINT),
        make("Cosmic Indigo", G, true, 0x0D0D20, 0x17172F, 0xA5AEFF, cs(0x4A3FD6, 0x2457C5, 0xA02C9C), second = 0xF08CE6, action = cs(0x9FA8FF, 0xD79BFF), progress = cs(0x7C86FF, 0x5AA2FF, 0xE07BDC), glow = true),
        make("Cyber Mint", G, true, 0x091114, 0x131D21, 0x72F0C8, cs(0x1C8F86, 0x118A63, 0x5B8412), second = 0xC4F26A, action = cs(0x5FE9D0, 0xB6F264), progress = cs(0x49D8CF, 0x5BF0B4, 0xC2F25F)),
        make("Rose Quartz Dusk", G, true, 0x1C131A, 0x291D26, 0xF0B3BF, cs(0x9C4B5E, 0xA3603F, 0x86692F), second = 0xF1D3A8, action = cs(0xEDAAB8, 0xF4C9A8), progress = cs(0xE39AAC, 0xF2B896, 0xEFD9A8), text = 0xF5ECEF, muted = 0xBFB0B8),
        make("Solar Horizon", G, false, 0xFFFAF3, 0xFFFFFF, 0xA94A1D, cs(0xF7A35C, 0xEFB73E, 0xF08468), second = 0x9A6200, action = cs(0xFFB26B, 0xF6C453), progress = cs(0xF39A4F, 0xE9B02F, 0xEE7A5E), text = 0x2A2018, muted = 0x6B5B4D, glow = true, button = 0xF2A24E),
        make("Glacier Breeze", G, false, 0xF6FBFF, 0xFFFFFF, 0x1D5FA6, cs(0x8CCBF5, 0x93E3CF, 0xABB2F5), second = 0x4E54B0, action = cs(0x9AD2F7, 0x9FE8D6), progress = cs(0x55AEEB, 0x4CC7AA, 0x8088E8), text = 0x14202C, muted = 0x4F6070, glow = true, button = 0x9AD2F7),

        // Luxury and editorial
        make("Royal Gold and Onyx", X, true, 0x0C1017, 0x161C25, 0xE3C485, cs(0x6B5423, 0x2B2313), text = 0xF3EFE6, muted = 0xB9B1A2, look = CardLook.BORDERED, line = 0xE3C485, lineAlpha = 24, lineWidth = 8, progress = cs(0xB9934A, 0xF0D9A2), chart = cs(0xE3C485, 0xB98A5A, 0x9FB0A0, 0xD9A066, 0x8FA3B8, 0xC98B7A, 0xC9C0A8, 0xA88FB0)),
        make("British Racing Green", X, true, 0x0A2218, 0x113024, 0xE0BE7C, cs(0x1D5B41, 0x0B3626), text = 0xF6EFDD, muted = 0xBCC6B4, second = 0xCFE3C6, line = 0xE0BE7C, lineAlpha = 16),
        make("Nordic Frost", X, false, 0xEEF2F6, 0xFAFCFD, 0x3F5B73, cs(0x5A7890, 0x37506A), text = 0x1B2732, muted = 0x55636F),
        make("Espresso Bronze", X, true, 0x191210, 0x261C18, 0xE2A877, cs(0x7A4524, 0x3B2114), text = 0xF4EAE3, muted = 0xBEAA9D, progress = cs(0xB9753F, 0xEDBB8C), chart = cs(0xE2A877, 0xC97F55, 0xB9A07C, 0xE0C080, 0xA89080, 0xD08A78, 0x9FB08A, 0xC59AA0)),
        make("Platinum Banking", X, false, 0xF1F2F4, 0xFFFFFF, 0x2F3B4A, cs(0x4A5768, 0x1F2835), second = 0x5C6B7E, text = 0x14181E, muted = 0x565E69, look = CardLook.BORDERED, lineAlpha = 12, chart = cs(0x2F3B4A, 0x6C7F96, 0x9A7B3C, 0x4F7F78, 0x8A5F70, 0x56708F, 0x7F8790, 0xA2673F)),

        // Vibrant and expressive
        make("Neon Tokyo", V, true, 0x080A12, 0x13151F, 0x35E0E0, cs(0x0A7E8C, 0x7A2A6E), second = 0xE58BD0, money = Money(0x4FE0C0, 0xF08CC8, 0x8DBDF0, 0xF0C36A, 0xC6B2F2), look = CardLook.BORDERED, line = 0x35E0E0, lineAlpha = 14, chart = cs(0x35E0E0, 0xE58BD0, 0x86A8FF, 0xF0C36A, 0xB79BFF, 0xFF8FA3, 0x7CE8B0, 0xD0A0FF)),
        make("Botanical Sage", V, false, 0xF1F4EE, 0xFBFCF9, 0x43664C, cs(0x5F8468, 0x3C5C46), second = 0x7A6A3E, text = 0x1E2820, muted = 0x566258, chart = cs(0x5F8468, 0xB07B4F, 0x5F7F94, 0xA8923F, 0x86749C, 0xA8615F, 0x7FA07A, 0x9A6A82)),
        make("Lavender Mist", V, false, 0xF6F3FC, 0xFFFFFF, 0x5B3FA0, cs(0x7B5FC4, 0x4A3192), text = 0x241A3A, muted = 0x5F5673, chart = cs(0x7B5FC4, 0xC46A9A, 0x5A7FC0, 0xB0892F, 0x4F9C92, 0xB5545C, 0x9A86D8, 0x6E8A5B)),
        make("Oceanic Deep", V, true, 0x061420, 0x0D2030, 0x5FE3EA, cs(0x0B6E80, 0x083A5C), text = 0xE8F3F7, muted = 0xA3B8C4, progress = cs(0x2FB9C9, 0x7CF0E0)),
        make("Material You", V, true, 0x0E141B, 0x18212B, 0x9CCBD6, cs(0x2B5F6B, 0x17363E), dynamic = true),

        // True AMOLED
        amoled("Phantom Void", 0x060606, 0xD9DEE3, cs(0x2A2D31, 0x0B0C0D), line = 0xFFFFFF, lineAlpha = 14, text = 0xF7F9FB, muted = 0xA8ADB2, progress = cs(0x9AA3AB, 0xEDF1F5), chart = cs(0xE6EBF0, 0xA9B4BE, 0x7F8C98, 0xD0C3A8, 0xA6A9D0, 0xC99AA0, 0x9DBBAA, 0xBFA3BE)),
        amoled("Hyper Emerald Pulse", 0x040B08, 0x00E676, cs(0x00704A, 0x002A1A), progress = cs(0x00A65A, 0x00E676), action = cs(0x00E676, 0x5CF5AC), money = Money(0x00E676, 0xFF8A80, 0x80C8FF, 0xFFD166, 0xC6B2F2)),
        amoled("Infrared Horizon", 0x0B0607, 0xFF6F7D, cs(0xFF3B5C, 0xFF9100), second = 0xFFB057, text = 0xE9E4E2, muted = 0xADA5A3, progress = cs(0xFF3B5C, 0xFF9100), action = cs(0xFF5C70, 0xFF9E2C), angle = 90),
        amoled("Quantum Cobalt", 0x05070C, 0x6FA5FF, cs(0x2979FF, 0x00A3C4), second = 0x00E5FF, line = 0x6FA5FF, progress = cs(0x2979FF, 0x00E5FF), action = cs(0x5C9BFF, 0x00E5FF)),
        amoled("Liquid Titanium Gold", 0x0A0907, 0xE6C17A, cs(0x6A5325, 0x1D170B), line = 0xE6C17A, lineAlpha = 30, text = 0xF5F1E8, muted = 0xB3AB9B, progress = cs(0xA9853F, 0xF2D9A4), action = cs(0xE6C17A, 0xF4DDAE)),
        amoled("Ultraviolet Prism", 0x08060C, 0xC08BF5, cs(0x7A2CBF, 0x00806F), second = 0x00F5D4, text = 0xF6F4F8, progress = cs(0x9D4EDD, 0x00F5D4), action = cs(0xB57BEE, 0x4FEAD2)),
        amoled("Stealth Amber Terminal", 0x080703, 0xFFB300, cs(0x5A3F00, 0x1A1200), text = 0xF2EBDD, muted = 0xB0A68F, money = Money(0x5CFF8F, 0xFF8A70, 0x9CC8E8, 0xFFD54F, 0xD0B8F0), progress = cs(0xB37D00, 0xFFB300), chart = cs(0xFFB300, 0x5CFF8F, 0xE08A3C, 0x9CC8E8, 0xD9C07A, 0xFF8A70, 0x8FBF8A, 0xC9A27A)),
    )

    private val byId = all.associateBy { it.id }
    fun of(id: String): ThemeTokens? = byId[id]

    /** An empty page to begin an own theme with. */
    fun blank(dark: Boolean, amoled: Boolean = false): ThemeTokens = (if (amoled) byId.getValue(OLED) else byId.getValue(if (dark) DARK else LIGHT)).copy(id = "", name = "", group = ThemeGroup.CUSTOM)
}

/** Works out a theme from the colours of a photo. */
object PhotoPalette {
    /** The strongest different colours among [pixels], the most common first. */
    fun colors(pixels: IntArray, most: Int = 6): List<Int> {
        class Bin { var n = 0.0; var r = 0.0; var g = 0.0; var b = 0.0 }
        val bins = HashMap<Int, Bin>()
        for (p in pixels) {
            if (Argb.alpha(p) < 128) continue
            val key = (Argb.red(p) shr 4 shl 8) or (Argb.green(p) shr 4 shl 4) or (Argb.blue(p) shr 4)
            val (_, s, l) = Argb.hsl(p)
            // Grey walls and blown-out skies fill most photos, but nobody means them.
            val weight = 0.15 + s * (1 - kotlin.math.abs(2 * l - 1))
            bins.getOrPut(key) { Bin() }.let { it.n += weight; it.r += Argb.red(p) * weight; it.g += Argb.green(p) * weight; it.b += Argb.blue(p) * weight }
        }
        val out = ArrayList<Int>()
        for (b in bins.values.sortedByDescending { it.n }) {
            val c = Argb.rgb((b.r / b.n).toInt(), (b.g / b.n).toInt(), (b.b / b.n).toInt())
            if (out.none { far(it, c) < 70 }) out += c
            if (out.size == most) break
        }
        return out
    }

    private fun far(a: Int, b: Int): Int = kotlin.math.abs(Argb.red(a) - Argb.red(b)) + kotlin.math.abs(Argb.green(a) - Argb.green(b)) + kotlin.math.abs(Argb.blue(a) - Argb.blue(b))

    /** [base] in the colours that were found. */
    fun theme(base: ThemeTokens, colors: List<Int>): ThemeTokens {
        if (colors.isEmpty()) return base
        val lively = colors.maxBy { Argb.hsl(it).second * (1 - kotlin.math.abs(2 * Argb.hsl(it).third - 1)) }
        val next = colors.firstOrNull { it != lively } ?: lively
        val t = base.withAccent(lively)
        val tint = if (base.amoled) t.background else Argb.mix(base.background, lively, if (base.dark) 0.05 else 0.04)
        return t.copy(background = tint, topBar = tint, secondary = next, hero = Gradient(listOf(lively, next)), chart = (colors + base.chart).take(8)).readable()
    }
}
