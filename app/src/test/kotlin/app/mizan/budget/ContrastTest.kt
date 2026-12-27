package app.mizan.budget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.mizan.budget.ui.AccentChoices
import app.mizan.budget.ui.moneyScheme
import app.mizan.budget.ui.scheme
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.test.assertTrue

/** Text can be read in every theme and with every accent: 4.5 to 1, and 3 to 1 for signs and large figures (WCAG 2.2). */
class ContrastTest {
    private fun ratio(a: Color, on: Color): Double { val x = a.compositeOver(on).luminance() + 0.05; val y = on.luminance() + 0.05; return (max(x, y) / min(x, y)).toDouble() }

    @Test
    fun everyThemeCanBeRead() {
        val bad = ArrayList<String>()
        for ((name, dark, oled) in listOf(Triple("light", false, false), Triple("dark", true, false), Triple("oled", true, true))) for (accent in AccentChoices) {
            val c = scheme(Color(accent), dark, oled)
            val money = moneyScheme(dark)
            fun need(what: String, least: Double, text: Color, vararg on: Color) = on.forEach { val r = ratio(text, it); if (r < least) bad += "$name ${accent.toUInt().toString(16)} $what: ${"%.2f".format(r)}" }
            need("text", 4.5, c.onSurface, c.background, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh)
            need("hint", 4.5, c.onSurfaceVariant, c.background, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh)
            need("button", 4.5, c.onPrimary, c.primary)
            need("link", 4.5, c.primary, c.background, c.surfaceContainerLow)
            need("chosen", 4.5, c.onPrimaryContainer, c.primaryContainer)
            need("chosen chip", 4.5, c.onSecondaryContainer, c.secondaryContainer)
            need("error", 4.5, c.onErrorContainer, c.errorContainer)
            need("income", 4.5, money.income, c.surfaceContainerLow)
            need("over", 4.5, money.expense, c.surfaceContainerLow)
            need("warning", 3.0, money.warning, c.surfaceContainerLow)
        }
        assertTrue(bad.isEmpty(), bad.joinToString("\n"))
    }
}
