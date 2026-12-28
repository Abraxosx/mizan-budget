package app.mizan.budget.ui

import android.os.Build
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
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
import app.mizan.budget.data.ThemeMode

/** Meaning-carrying colours. The rest of the interface stays neutral. */
@Immutable
data class MoneyColors(
    val income: Color, val expense: Color, val warning: Color, val track: Color, val dark: Boolean,
    /** What is put aside and what is left over. Together with the first two they colour the four figures of a month. */
    val savings: Color = Color(0xFF2563A8), val left: Color = Color(0xFF6B4FA3),
)

@Immutable
data class Density(val cardPadding: Dp, val gap: Dp, val rowHeight: Dp)

val LocalMoneyColors = staticCompositionLocalOf { MoneyColors(Color(0xFF1C7C54), Color(0xFFB5483A), Color(0xFFA86A00), Color(0xFFE6EAE8), false) }
val LocalFormatter = staticCompositionLocalOf { Formatter.Preview }
val LocalDensityMode = staticCompositionLocalOf { Density(16.dp, 12.dp, 64.dp) }

/** Interruptible, never bouncy, 180 to 300 ms: every animation in the app uses one of these. */
object Motion {
    fun <T> settle(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    fun <T> quick(): AnimationSpec<T> = tween(180)
    const val ENTER = 240
    const val EXIT = 180
}

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private const val TABULAR = "tnum"

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Float = 0f) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp, fontFeatureSettings = TABULAR)

private val MizanType = Typography(
    displayLarge = style(44, 52, FontWeight.SemiBold, -0.8f),
    displayMedium = style(38, 46, FontWeight.SemiBold, -0.6f),
    displaySmall = style(32, 40, FontWeight.SemiBold, -0.4f),
    headlineLarge = style(28, 36, FontWeight.SemiBold, -0.3f),
    headlineMedium = style(24, 32, FontWeight.SemiBold, -0.2f),
    headlineSmall = style(21, 28, FontWeight.SemiBold),
    titleLarge = style(19, 26, FontWeight.SemiBold),
    titleMedium = style(16, 23, FontWeight.SemiBold),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 21, FontWeight.Normal),
    bodySmall = style(12, 17, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.Medium),
    labelMedium = style(12, 16, FontWeight.Medium),
    labelSmall = style(11, 15, FontWeight.Medium),
)

private val MizanShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp),
)

val AccentChoices = listOf(0xFF0F766E, 0xFF2F6F4E, 0xFF2B6CB0, 0xFF4F5BA6, 0xFF7A4E9B, 0xFFA23E63, 0xFFA8562A, 0xFF7A6A1E, 0xFF44546A).map { it.toInt() }

internal fun scheme(accent: Color, dark: Boolean, oled: Boolean): ColorScheme {
    val primary = if (dark) lerp(accent, Color.White, 0.48f) else accent
    val onPrimary = if (primary.luminance() > 0.18f) Color(0xFF0C1513) else Color.White
    if (dark) {
        val background = if (oled) Color.Black else Color(0xFF121212)
        val low = if (oled) Color(0xFF0B0B0C) else Color(0xFF1A1B1B)
        val container = if (oled) Color(0xFF111213) else Color(0xFF1F2121)
        val high = if (oled) Color(0xFF191A1B) else Color(0xFF282A2A)
        return darkColorScheme(
            primary = primary, onPrimary = onPrimary, primaryContainer = lerp(container, accent, 0.45f), onPrimaryContainer = lerp(accent, Color.White, 0.82f),
            secondary = primary, onSecondary = onPrimary, secondaryContainer = lerp(container, accent, 0.28f), onSecondaryContainer = Color(0xFFE4EAE8),
            tertiary = Color(0xFFE6B95C), background = background, onBackground = Color(0xFFECEFEE), surface = background, onSurface = Color(0xFFECEFEE),
            surfaceVariant = high, onSurfaceVariant = Color(0xFFAEB7B4), surfaceTint = Color.Transparent,
            surfaceContainerLowest = background, surfaceContainerLow = low, surfaceContainer = container, surfaceContainerHigh = high, surfaceContainerHighest = Color(0xFF323535),
            outline = Color(0xFF6E7875), outlineVariant = Color(0xFF353A39), error = Color(0xFFF2A093), onError = Color(0xFF3B0F09), errorContainer = Color(0xFF4A231E), onErrorContainer = Color(0xFFFBD9D3),
        )
    }
    return lightColorScheme(
        primary = primary, onPrimary = onPrimary, primaryContainer = lerp(Color.White, accent, 0.16f), onPrimaryContainer = lerp(accent, Color.Black, 0.45f),
        secondary = primary, onSecondary = onPrimary, secondaryContainer = lerp(Color.White, accent, 0.12f), onSecondaryContainer = Color(0xFF1B2623),
        tertiary = Color(0xFFA86A00), background = Color(0xFFF5F7F6), onBackground = Color(0xFF17201D), surface = Color(0xFFF5F7F6), onSurface = Color(0xFF17201D),
        surfaceVariant = Color(0xFFE8ECEA), onSurfaceVariant = Color(0xFF55615D), surfaceTint = Color.Transparent,
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFEEF1F0), surfaceContainerHigh = Color(0xFFE8ECEA), surfaceContainerHighest = Color(0xFFE0E5E3),
        outline = Color(0xFF7A8582), outlineVariant = Color(0xFFD6DCDA), error = Color(0xFFB5483A), onError = Color.White, errorContainer = Color(0xFFFBE4E0), onErrorContainer = Color(0xFF5E1B12),
    )
}

internal fun moneyScheme(dark: Boolean) = if (dark) MoneyColors(Color(0xFF74CFA0), Color(0xFFF2A093), Color(0xFFE6B95C), Color(0xFF303433), true, Color(0xFF8DBDF0), Color(0xFFC6B2F2))
else MoneyColors(Color(0xFF1C7C54), Color(0xFFB5483A), Color(0xFFA86A00), Color(0xFFE3E8E6), false)

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.OLED -> true
}

@Composable
fun MizanTheme(settings: AppSettings, formatter: Formatter, content: @Composable () -> Unit) {
    val dark = isDark(settings.theme)
    val oled = settings.theme == ThemeMode.OLED
    val context = LocalContext.current
    val colors = remember(settings.accent, settings.dynamicColor, dark, oled) {
        if (settings.dynamicColor && Build.VERSION.SDK_INT >= 31) {
            val dynamic = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (oled) dynamic.copy(background = Color.Black, surface = Color.Black) else dynamic
        } else scheme(Color(settings.accent), dark, oled)
    }
    val money = remember(dark) {
        moneyScheme(dark)
    }
    val density = remember(settings.compact) { if (settings.compact) Density(13.dp, 8.dp, 54.dp) else Density(16.dp, 12.dp, 64.dp) }
    CompositionLocalProvider(
        LocalMoneyColors provides money,
        LocalFormatter provides formatter,
        LocalDensityMode provides density,
        LocalLayoutDirection provides if (formatter.strings.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        MaterialTheme(colorScheme = colors, typography = MizanType, shapes = MizanShapes, content = content)
    }
}

/** Translated text for the current language. */
@Composable
@ReadOnlyComposable
fun t(key: String, vararg args: String): String = LocalFormatter.current.t(key, *args)

val moneyColors: MoneyColors @Composable @ReadOnlyComposable get() = LocalMoneyColors.current
val fmt: Formatter @Composable @ReadOnlyComposable get() = LocalFormatter.current
