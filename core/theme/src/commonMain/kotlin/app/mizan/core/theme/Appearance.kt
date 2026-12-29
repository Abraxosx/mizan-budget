package app.mizan.core.theme

enum class ThemeSchedule { SYSTEM, LIGHT, DARK, OLED, TIMED }
enum class FigureSize { STANDARD, BOLD, EXTRA }
enum class CurrencyStyle { SMALLER, SAME, CODE }
enum class NavStyle { DOCKED, PILL, ICONS }
enum class IconStyle { FILLED, OUTLINED, TWO_TONE }
enum class HapticLevel { OFF, LIGHT, STRONG }
enum class RowDensity { COMFORTABLE, COMPACT, ULTRA }
enum class AppIcon { EMERALD, OLED_GOLD, PHANTOM, AURORA, LIGHT, ROSE }

/** Everything about the look that is not a colour of the theme. Unknown or damaged values fall back one by one, never all together. */
data class Appearance(
    val light: String = Themes.LIGHT, val dark: String = Themes.DARK, val oled: String = Themes.OLED,
    val timed: String = Themes.OLED, val from: Int = 19 * 60, val until: Int = 6 * 60,
    val look: CardLook? = null, val radius: Int = 0, val gradients: Int = 100,
    val font: String = "inter", val figures: FigureSize = FigureSize.STANDARD, val currency: CurrencyStyle = CurrencyStyle.SMALLER,
    val nav: NavStyle = NavStyle.DOCKED, val icons: IconStyle = IconStyle.FILLED,
    val motion: Boolean = true, val rolling: Boolean = true, val haptics: HapticLevel = HapticLevel.LIGHT,
    val density: RowDensity = RowDensity.COMFORTABLE, val glow: Boolean = true, val money: MoneyPreset = MoneyPreset.THEME, val icon: AppIcon = AppIcon.EMERALD,
) {
    fun write(): String = listOf(
        "light" to light, "dark" to dark, "oled" to oled, "timed" to timed, "from" to from, "until" to until, "look" to (look?.name ?: ""), "radius" to radius, "gradients" to gradients, "font" to font, "figures" to figures, "currency" to currency, "nav" to nav,
        "icons" to icons, "motion" to motion, "rolling" to rolling, "haptics" to haptics, "density" to density, "glow" to glow, "money" to money, "icon" to icon,
    ).joinToString(";") { (k, v) -> "$k=$v" }

    /** Whether the timed theme is on at [minute] of the day. The span may cross midnight. */
    fun timedAt(minute: Int): Boolean = if (from == until) false else if (from < until) minute in from until until else minute >= from || minute < until

    companion object {
        val RADII = listOf(8, 16, 20, 28)
        val FONTS = listOf("inter", "jakarta", "dm", "system")

        fun read(text: String): Appearance {
            val d = Appearance(); val m = text.split(';').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            fun number(k: String, r: IntRange, default: Int) = m[k]?.toIntOrNull()?.takeIf { it in r } ?: default
            fun <T : Enum<T>> one(k: String, all: List<T>, default: T) = all.firstOrNull { it.name == m[k] } ?: default
            fun id(k: String, default: String) = m[k]?.takeIf { it.isNotBlank() } ?: default
            fun flag(k: String, default: Boolean) = m[k]?.toBooleanStrictOrNull() ?: default
            return Appearance(
                id("light", d.light), id("dark", d.dark), id("oled", d.oled), id("timed", d.timed), number("from", 0..1439, d.from), number("until", 0..1439, d.until), CardLook.entries.firstOrNull { it.name == m["look"] },
                number("radius", 0..28, d.radius), number("gradients", 0..100, d.gradients), id("font", d.font).takeIf { it in FONTS } ?: d.font, one("figures", FigureSize.entries, d.figures), one("currency", CurrencyStyle.entries, d.currency),
                one("nav", NavStyle.entries, d.nav), one("icons", IconStyle.entries, d.icons), flag("motion", d.motion), flag("rolling", d.rolling), one("haptics", HapticLevel.entries, d.haptics), one("density", RowDensity.entries, d.density),
                flag("glow", d.glow), one("money", MoneyPreset.entries, d.money), one("icon", AppIcon.entries, d.icon),
            )
        }
    }
}

enum class Finish { PLAIN, METAL, TEXTURE }
enum class CardShape { CARD, PILL, ROW }

/** The own colours of one account, category, goal, card or outing. 0 means none. */
data class ItemStyle(val color: Int = 0, val second: Int = 0, val angle: Int = 135, val finish: Finish = Finish.PLAIN, val emblem: String = "", val tail: Boolean = true, val shape: CardShape = CardShape.CARD) {
    val plain: Boolean get() = this == ItemStyle()
    fun write(): String = "color=${if (color == 0) "" else Argb.hex(color)};second=${if (second == 0) "" else Argb.hex(second)};angle=$angle;finish=$finish;emblem=${emblem.filter { it.isLetterOrDigit() || it == '_' }};tail=$tail;shape=$shape"

    companion object {
        fun read(text: String): ItemStyle {
            val m = text.split(';').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            return ItemStyle(
                m["color"]?.let(Argb::parse) ?: 0, m["second"]?.let(Argb::parse) ?: 0, m["angle"]?.toIntOrNull()?.takeIf { it in 0..360 } ?: 135, Finish.entries.firstOrNull { it.name == m["finish"] } ?: Finish.PLAIN,
                m["emblem"].orEmpty().take(40), m["tail"]?.toBooleanStrictOrNull() ?: true, CardShape.entries.firstOrNull { it.name == m["shape"] } ?: CardShape.CARD,
            )
        }
    }
}

/** Which theme is seen. [custom] finds the ones somebody made, which may have been deleted since. */
fun Appearance.themeFor(mode: ThemeSchedule, systemDark: Boolean, minute: Int, custom: (String) -> ThemeTokens?): ThemeTokens {
    fun find(id: String, fallback: String) = Themes.of(id) ?: custom(id) ?: Themes.of(fallback)!!
    return when (mode) {
        ThemeSchedule.LIGHT -> find(light, Themes.LIGHT)
        ThemeSchedule.DARK -> find(dark, Themes.DARK)
        ThemeSchedule.OLED -> find(oled, Themes.OLED)
        ThemeSchedule.SYSTEM -> if (systemDark) find(dark, Themes.DARK) else find(light, Themes.LIGHT)
        ThemeSchedule.TIMED -> if (timedAt(minute)) find(timed, Themes.OLED) else if (systemDark) find(dark, Themes.DARK) else find(light, Themes.LIGHT)
    }
}
