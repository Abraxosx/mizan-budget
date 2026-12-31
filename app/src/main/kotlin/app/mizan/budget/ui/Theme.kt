package app.mizan.budget.ui

import android.os.Build
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mizan.budget.R
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.StyleKey
import app.mizan.budget.data.Styled
import app.mizan.budget.data.ThemeMode
import app.mizan.core.theme.Appearance
import app.mizan.core.theme.Argb
import app.mizan.core.theme.CardLook
import app.mizan.core.theme.Contrast
import app.mizan.core.theme.FigureSize
import app.mizan.core.theme.Gradient
import app.mizan.core.theme.GradientType
import app.mizan.core.theme.HapticLevel
import app.mizan.core.theme.ItemStyle
import app.mizan.core.theme.RowDensity
import app.mizan.core.theme.ThemeCode
import app.mizan.core.theme.ThemeSchedule
import app.mizan.core.theme.ThemeTokens
import app.mizan.core.theme.Themes
import app.mizan.core.theme.themeFor
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Meaning-carrying colours. The rest of the interface stays neutral. */
@Immutable
data class MoneyColors(
    val income: Color, val expense: Color, val warning: Color, val track: Color, val dark: Boolean,
    /** What is put aside and what is left over. Together with the first two they colour the four figures of a month. */
    val savings: Color = Color(0xFF2563A8), val left: Color = Color(0xFF6B4FA3),
    val over: Color = expense, val marker: Color = Color.Unspecified,
)

@Immutable
data class Density(val cardPadding: Dp, val gap: Dp, val rowHeight: Dp)

/** A gradient at any angle. The shader is made once for every size, never while something is being drawn. */
@Immutable
data class AngleBrush(val colors: List<Color>, val angle: Int, val type: GradientType, val stops: List<Float>) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val c = Offset(size.width / 2, size.height / 2)
        return when (type) {
            GradientType.LINEAR -> {
                // 90 degrees go from left to right and 180 down, the way designers count.
                val r = Math.toRadians(angle - 90.0); val x = cos(r).toFloat(); val y = sin(r).toFloat()
                val half = (abs(size.width * x) + abs(size.height * y)) / 2
                LinearGradientShader(Offset(c.x - x * half, c.y - y * half), Offset(c.x + x * half, c.y + y * half), colors, stops)
            }
            GradientType.RADIAL -> RadialGradientShader(Offset(size.width * 0.2f, size.height * 0.1f), hypot(size.width, size.height).coerceAtLeast(1f), colors, stops)
            // Closing the circle with the first colour avoids a hard edge.
            GradientType.SWEEP -> SweepGradientShader(c, colors + colors.first(), stops.map { it * 0.75f } + 1f)
        }
    }
}

/** Right-to-left pages show a gradient mirrored, like everything else on them. */
fun Gradient.brush(rtl: Boolean = false): Brush = AngleBrush(colors.map(::Color), if (rtl) (360 - angle) % 360 else angle, type, stops.map { it / 100f })

/** Something painted, and the colour that can be read on it. */
@Immutable
class Paint(val brush: Brush, val ink: Color, val colors: List<Color>)

/** What a theme says beyond the colour scheme of Material. Made once per theme, so nothing here is allocated while scrolling. */
@Immutable
class Style(val tokens: ThemeTokens, val look: Appearance, rtl: Boolean) {
    private val mirrored = rtl
    private fun paint(g: Gradient) = tokens.painted(g, look.gradients).let { (p, ink) -> Paint(p.brush(mirrored), Color(ink), p.colors.map(::Color)) }
    val hero: Paint = paint(tokens.hero)
    val alarm: Paint = paint(Gradient(listOf(Argb.mix(tokens.expense, 0xFFB5483A.toInt(), 0.75), Argb.mix(0xFFB5483A.toInt(), Argb.BLACK, if (tokens.dark) 0.45 else 0.3))))
    val action: Paint? = tokens.action?.takeIf { look.gradients > 0 }?.let(::paint)
    val progress: Brush? = tokens.progress?.takeIf { look.gradients > 0 }?.let { it.toned(it.strength * look.gradients / 100, it.colors[it.colors.size / 2]).brush(rtl) }
    /** The four figures of a month. */
    val boxes: Map<app.mizan.core.theme.MonthBox, Paint> = app.mizan.core.theme.MonthBox.entries.associateWith { b -> tokens.box(b, look.gradients).let { (p, ink) -> Paint(p.brush(mirrored), Color(ink), p.colors.map(::Color)) } }
    /** Behind what is chosen in a row of chips or tabs: the accent, flowing into the second colour of the theme. */
    val chosen: Brush = Gradient(listOf(Argb.mix(tokens.card, tokens.primary, if (tokens.dark) 0.34 else 0.20), Argb.mix(tokens.card, tokens.secondary, if (tokens.dark) 0.20 else 0.12)), 90)
        .let { g -> if (look.gradients > 0) g else g.copy(colors = List(2) { tokens.selected }) }.let { g -> g.copy(colors = Contrast.under(tokens.text, g.colors)) }.brush(rtl)
    val chosenEdge: BorderStroke = BorderStroke(1.dp, Color(tokens.primary).copy(alpha = if (tokens.dark) 0.62f else 0.45f))
    /** On a black page surfaces are almost black as well, and this line tells them apart. */
    val hair: BorderStroke? = if (tokens.amoled) BorderStroke(0.8.dp, Color(Argb.withAlpha(if (tokens.line == Argb.WHITE) tokens.line else Argb.mix(tokens.line, tokens.primary, 0.35), tokens.lineAlpha.coerceIn(16, 30)))) else null
    val chart: List<Color> = tokens.chart.map(::Color)
    val card: CardLook = look.look ?: tokens.look
    val border: BorderStroke? = when (card) {
        CardLook.TONAL, CardLook.TINT -> null
        CardLook.ELEVATED -> null
        CardLook.BORDERED -> BorderStroke((tokens.lineWidth.coerceAtLeast(5) / 10f).dp, Color(Argb.withAlpha(tokens.line, tokens.lineAlpha.coerceAtLeast(8))))
        CardLook.HAIRLINE -> BorderStroke((tokens.lineWidth.coerceIn(3, 10) / 10f).dp, Color(Argb.withAlpha(tokens.line, tokens.lineAlpha.coerceAtLeast(8))))
    }.takeIf { tokens.lineWidth > 0 || look.look != null }
    val elevation: Dp = if (card == CardLook.ELEVATED) 3.dp else 0.dp
    /** A breath of the accent across each card. */
    val tint: Brush? = if (card == CardLook.TINT && look.gradients > 0) Gradient(listOf(Argb.mix(tokens.card, tokens.primary, (if (tokens.dark) 0.14 else 0.10) * look.gradients / 100), tokens.card), 120).brush(rtl) else null
    private val canvas: Brush? = tokens.canvas?.takeIf { look.gradients > 0 }?.let { it.toned(it.strength * look.gradients / 100, tokens.background).brush(rtl) }
    // Pixels that are switched off stay switched off.
    private val glow: Color? = if (tokens.glow && look.glow && !tokens.amoled && look.gradients > 0) Color(Argb.withAlpha(tokens.hero.colors.first(), (if (tokens.dark) 26 else 22) * look.gradients / 100)) else null
    val background: Color = Color(tokens.background)
    val plain: Boolean get() = canvas == null && glow == null

    fun backdrop(): Modifier = if (plain) Modifier else Modifier.drawBehind {
        drawRect(background)
        canvas?.let { drawRect(it) }
        glow?.let { drawRect(Brush.radialGradient(listOf(it, Color.Transparent), Offset(size.width / 2, 0f), size.width * 0.95f), size = Size(size.width, size.width * 0.95f)) }
    }
}

/** The line around a surface that is as dark as the page. Lighter themes need none. */
@Composable
fun Modifier.hairline(shape: androidx.compose.ui.graphics.Shape): Modifier = LocalStyle.current.hair?.let { border(it, shape) } ?: this

val LocalStyle = staticCompositionLocalOf { Style(Themes.of(Themes.LIGHT)!!, Appearance(), false) }
/** The own colours of accounts, categories and so on. */
val LocalItemStyles = staticCompositionLocalOf<Map<StyleKey, ItemStyle>> { emptyMap() }
val LocalMoneyColors = staticCompositionLocalOf { MoneyColors(Color(0xFF1C7C54), Color(0xFFB5483A), Color(0xFFA86A00), Color(0xFFE6EAE8), false) }
val LocalFormatter = staticCompositionLocalOf { Formatter.Preview }
val LocalDensityMode = staticCompositionLocalOf { Density(16.dp, 12.dp, 64.dp) }

/** Interruptible, never bouncy, 180 to 300 ms: every animation in the app uses one of these. */
object Motion {
    /** Somebody asked for a calm screen. */
    @Volatile var reduced: Boolean = false
        internal set
    fun <T> settle(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    fun <T> quick(): AnimationSpec<T> = if (reduced) snap() else tween(180)
    val ENTER: Int get() = if (reduced) 0 else 240
    val EXIT: Int get() = if (reduced) 0 else 180
}

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium), Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold),
)
private val Jakarta = FontFamily(
    Font(R.font.jakarta_regular, FontWeight.Normal), Font(R.font.jakarta_medium, FontWeight.Medium), Font(R.font.jakarta_semibold, FontWeight.SemiBold), Font(R.font.jakarta_bold, FontWeight.Bold),
)
private val DmSans = FontFamily(
    Font(R.font.dmsans_regular, FontWeight.Normal), Font(R.font.dmsans_medium, FontWeight.Medium), Font(R.font.dmsans_semibold, FontWeight.SemiBold), Font(R.font.dmsans_bold, FontWeight.Bold),
)
fun fontOf(name: String): FontFamily = when (name) { "jakarta" -> Jakarta; "dm" -> DmSans; "system" -> FontFamily.Default; else -> Inter }

/** Figures of the same width in every font, so that columns of amounts line up. */
private const val TABULAR = "tnum"

private fun typography(font: FontFamily, figures: FigureSize): Typography {
    val heavy = if (figures == FigureSize.STANDARD) FontWeight.SemiBold else FontWeight.Bold
    val grown = if (figures == FigureSize.EXTRA) 1.18f else 1f
    fun style(size: Int, line: Int, weight: FontWeight, tracking: Float = 0f, scale: Float = 1f) =
        TextStyle(fontFamily = font, fontSize = (size * scale).sp, lineHeight = (line * scale).sp, fontWeight = weight, letterSpacing = tracking.sp, fontFeatureSettings = TABULAR)
    return Typography(
        displayLarge = style(44, 52, heavy, -0.8f, grown), displayMedium = style(38, 46, heavy, -0.6f, grown), displaySmall = style(32, 40, heavy, -0.4f, grown),
        headlineLarge = style(28, 36, heavy, -0.3f), headlineMedium = style(24, 32, heavy, -0.2f), headlineSmall = style(21, 28, heavy),
        titleLarge = style(19, 26, FontWeight.SemiBold), titleMedium = style(16, 23, FontWeight.SemiBold), titleSmall = style(14, 20, FontWeight.SemiBold),
        bodyLarge = style(16, 24, FontWeight.Normal), bodyMedium = style(14, 21, FontWeight.Normal), bodySmall = style(12, 17, FontWeight.Normal),
        labelLarge = style(14, 20, FontWeight.Medium), labelMedium = style(12, 16, FontWeight.Medium), labelSmall = style(11, 15, FontWeight.Medium),
    )
}

/** [r] is the corner of a card. Smaller parts are a little less round, forms a little more. */
private fun shapes(r: Int): Shapes = Shapes(
    extraSmall = RoundedCornerShape((r * 0.4f).dp), small = RoundedCornerShape((r * 0.6f).dp), medium = RoundedCornerShape((r * 0.8f).dp), large = RoundedCornerShape(r.dp), extraLarge = RoundedCornerShape((r * 1.2f).dp),
)

val AccentChoices = listOf(0xFF0F766E, 0xFF2F6F4E, 0xFF2B6CB0, 0xFF4F5BA6, 0xFF7A4E9B, 0xFFA23E63, 0xFFA8562A, 0xFF7A6A1E, 0xFF44546A).map { it.toInt() }

internal fun scheme(t: ThemeTokens): ColorScheme {
    fun c(x: Int) = Color(x)
    fun ink(x: Int) = c(Contrast.ink(listOf(x)))
    val raisedMore = if (t.amoled) Argb.mix(t.raised, t.primary, 0.05) else if (t.dark) Argb.mix(t.raised, if (t.line == t.text || t.line == 0xFFFFFFFF.toInt()) t.muted else Argb.mix(t.muted, t.line, 0.5), 0.09) else Argb.mix(t.raised, t.text, 0.03)
    val note = if (t.dark) Argb.mix(raisedMore, t.muted, 0.08) else t.text
    val soft = Argb.mix(t.card, t.primary, if (t.dark) 0.28 else 0.16)
    val bad = Argb.mix(t.card, t.expense, if (t.dark) 0.24 else 0.14)
    val base = if (t.dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c(t.primary), onPrimary = ink(t.primary), primaryContainer = c(soft), onPrimaryContainer = c(Contrast.fix(t.text, listOf(soft))),
        secondary = c(t.secondary), onSecondary = ink(t.secondary), secondaryContainer = c(t.selected), onSecondaryContainer = c(t.text), tertiary = c(t.warning), onTertiary = ink(t.warning),
        background = c(t.background), onBackground = c(t.text), surface = c(t.sheet), onSurface = c(t.text), surfaceVariant = c(t.raised), onSurfaceVariant = c(t.muted), surfaceTint = Color.Transparent,
        surfaceBright = c(t.raised), surfaceDim = c(t.background), surfaceContainerLowest = c(if (t.dark) t.background else t.card), surfaceContainerLow = c(t.card),
        surfaceContainer = c(if (t.dark) Argb.mix(t.background, t.raised, if (t.amoled) 1.0 else 0.8) else Argb.mix(t.background, t.text, 0.045)), surfaceContainerHigh = c(t.raised), surfaceContainerHighest = c(raisedMore),
        outline = c(Contrast.fix(t.hint, listOf(t.background, t.card), Contrast.LARGE)), outlineVariant = c(Argb.over(Argb.withAlpha(t.line, t.lineAlpha.coerceIn(12, 40)), t.card)),
        error = c(t.expense), onError = ink(t.expense), errorContainer = c(bad), onErrorContainer = c(Contrast.fix(t.text, listOf(bad))), // The message at the lower edge belongs to the theme as well.
        inverseSurface = c(note), inverseOnSurface = c(Contrast.fix(if (t.dark) t.text else t.background, listOf(note), 7.0)), inversePrimary = c(Contrast.fix(t.primary, listOf(note), 7.0)),
    )
}

internal fun moneyScheme(t: ThemeTokens) = MoneyColors(Color(t.income), Color(t.expense), Color(t.warning), Color(t.track), t.dark, Color(t.savings), Color(t.transfer), Color(t.over), Color(t.marker))

/** The colours of the wallpaper in the places of a theme. Income, spending and warnings keep their own. */
private fun wallpaper(context: android.content.Context, dark: Boolean, black: Boolean): ThemeTokens {
    val base = Themes.of(Themes.DYNAMIC)!!
    if (Build.VERSION.SDK_INT < 31) return if (dark) base else Themes.of(Themes.LIGHT)!!
    val s = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val money = if (dark) base else Themes.of(Themes.LIGHT)!!
    fun a(c: Color) = c.toArgb()
    val page = if (black) Argb.BLACK else a(s.background)
    return money.copy(
        id = base.id, name = base.name, group = base.group, dark = dark, dynamic = true, background = page, topBar = page, navBar = if (black) page else a(s.surfaceContainer), card = a(if (dark) s.surfaceContainer else s.surfaceContainerLowest), raised = a(s.surfaceContainerHigh), sheet = a(s.surfaceContainerLow),
        line = a(s.outline), primary = a(s.primary), secondary = a(s.tertiary), button = a(s.primary), onButton = a(s.onPrimary), navActive = a(s.primary), fab = a(s.primary), onFab = a(s.onPrimary), selected = a(s.secondaryContainer), focus = a(s.primary), text = a(s.onSurface), muted = a(s.onSurfaceVariant), hint = a(s.outline),
        track = a(s.surfaceContainerHighest), marker = a(s.onSurface), hero = Gradient(listOf(a(if (dark) s.primaryContainer else s.primary), a(if (dark) s.tertiaryContainer else s.tertiary))),
    ).readable()
}

/** The minute of the day, which only moves while a theme waits for it. */
@Composable
private fun minuteOfDay(needed: Boolean): Int {
    fun now() = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }
    val m by produceState(now(), needed) { while (needed) { value = now(); kotlinx.coroutines.delay(20_000) } }
    return m
}

/** The theme that is seen right now, by the choice of the person, the phone and the hour. */
@Composable
fun rememberTokens(s: AppSettings): ThemeTokens {
    val system = isSystemInDarkTheme()
    val timed = s.look.timedAt(minuteOfDay(s.theme == ThemeMode.TIMED))
    val context = LocalContext.current
    return remember(s.theme, s.look, s.ownThemes, s.accent, system, timed) { tokensFor(context, s, system, timed) }
}

/** Also used by the widgets, which have no composition of the app around them. */
fun tokensFor(context: android.content.Context, s: AppSettings, systemDark: Boolean, timed: Boolean): ThemeTokens {
    val mode = ThemeSchedule.entries.first { it.name == s.theme.name }
    val t = s.look.themeFor(if (mode == ThemeSchedule.TIMED && !timed) ThemeSchedule.SYSTEM else mode, systemDark, s.look.from) { id -> s.ownThemes[id]?.let { ThemeCode.read(it, id) } }
    val dark = when (mode) { ThemeSchedule.LIGHT -> false; ThemeSchedule.DARK, ThemeSchedule.OLED -> true; ThemeSchedule.SYSTEM -> systemDark; ThemeSchedule.TIMED -> timed || systemDark }
    val shown = if (t.dynamic) wallpaper(context, dark, mode == ThemeSchedule.OLED) else if (s.accent != AppSettings.DEFAULT_ACCENT && t.id in PLAIN) t.withAccent(s.accent) else t
    return s.look.money.on(shown)
}

/** Themes that take over an accent picked in the settings. All others are made of more than one colour. */
val PLAIN = setOf(Themes.LIGHT, Themes.DARK, Themes.OLED)

@Composable
fun MizanTheme(settings: AppSettings, formatter: Formatter, styles: Map<StyleKey, ItemStyle> = emptyMap(), content: @Composable () -> Unit) {
    SideEffect { Motion.reduced = !settings.look.motion }
    CompositionLocalProvider(LocalFormatter provides formatter, LocalItemStyles provides styles, LocalLayoutDirection provides if (formatter.strings.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Look(rememberTokens(settings), settings.look, settings.compact, content)
    }
}

/** Shows [content] in a theme. Previews put one inside another. */
@Composable
fun Look(t: ThemeTokens, a: Appearance, compact: Boolean = false, content: @Composable () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = remember(t) { scheme(t) }
    val money = remember(t) { moneyScheme(t) }
    val style = remember(t, a, rtl) { app.mizan.budget.platform.Diagnostics.look(t.id); Style(t, a, rtl) }
    val type = remember(t.font, a.font, a.figures) { typography(fontOf(t.font.ifEmpty { a.font }), a.figures) }
    val round = if (a.radius > 0) a.radius else if (t.radius > 0) t.radius else 20
    val shapes = remember(round) { shapes(round) }
    val dense = if (a.density != RowDensity.COMFORTABLE) a.density else if (compact) RowDensity.COMPACT else RowDensity.COMFORTABLE
    val density = remember(dense, t.padding) {
        val d = when (dense) { RowDensity.COMFORTABLE -> Density(16.dp, 12.dp, 64.dp); RowDensity.COMPACT -> Density(13.dp, 8.dp, 54.dp); RowDensity.ULTRA -> Density(10.dp, 6.dp, 48.dp) }
        if (t.padding > 0) d.copy(cardPadding = t.padding.dp) else d
    }
    val touch = LocalHapticFeedback.current
    val haptics = remember(touch, a.haptics) { Touch(if (touch is Touch) touch.real else touch, a.haptics) }
    CompositionLocalProvider(LocalMoneyColors provides money, LocalStyle provides style, LocalDensityMode provides density, LocalHapticFeedback provides haptics) {
        MaterialTheme(colorScheme = colors, typography = type, shapes = shapes, content = content)
    }
}

private class Touch(val real: HapticFeedback, private val level: HapticLevel) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = when (level) {
        HapticLevel.OFF -> Unit
        HapticLevel.LIGHT -> real.performHapticFeedback(hapticFeedbackType)
        HapticLevel.STRONG -> real.performHapticFeedback(HapticFeedbackType.LongPress)
    }
}

/** The own colours of one thing, or none. */
@Composable
@ReadOnlyComposable
fun itemStyle(kind: Styled, id: Long?): ItemStyle? = if (id == null) null else LocalItemStyles.current[StyleKey(kind, id)]

/** Translated text for the current language. */
@Composable
@ReadOnlyComposable
fun t(key: String, vararg args: String): String = LocalFormatter.current.t(key, *args)

val moneyColors: MoneyColors @Composable @ReadOnlyComposable get() = LocalMoneyColors.current
val fmt: Formatter @Composable @ReadOnlyComposable get() = LocalFormatter.current
val style: Style @Composable @ReadOnlyComposable get() = LocalStyle.current
