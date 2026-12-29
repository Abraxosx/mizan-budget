package app.mizan.budget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.mizan.budget.ui.AccentChoices
import app.mizan.budget.ui.PLAIN
import app.mizan.budget.ui.moneyScheme
import app.mizan.budget.ui.scheme
import app.mizan.core.theme.Themes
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
        val plain = PLAIN.flatMap { id -> AccentChoices.map { a -> Themes.of(id)!!.let { it.copy(name = "${it.name} ${a.toUInt().toString(16)}").withAccent(a) } } }
        for (t in Themes.all + plain) {
            val c = scheme(t); val name = t.name
            val money = moneyScheme(t)
            fun need(what: String, least: Double, text: Color, on: List<Color>) = on.forEach { val r = ratio(text, it); if (r < least) bad += "$name $what: ${"%.2f".format(r)}" }
            need("text", 4.5, c.onSurface, listOf(c.background, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh))
            need("hint", 4.5, c.onSurfaceVariant, listOf(c.background, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh))
            need("button", 4.5, c.onPrimary, listOf(c.primary))
            need("link", 4.5, c.primary, listOf(c.background, c.surfaceContainerLow))
            need("chosen", 4.5, c.onPrimaryContainer, listOf(c.primaryContainer))
            need("chosen chip", 4.5, c.onSecondaryContainer, listOf(c.secondaryContainer))
            need("error", 4.5, c.onErrorContainer, listOf(c.errorContainer))
            need("income", 4.5, money.income, listOf(c.surfaceContainerLow))
            need("over", 4.5, money.expense, listOf(c.surfaceContainerLow))
            need("undo", 4.5, c.inversePrimary, listOf(c.inverseSurface))
            need("outline", 3.0, c.outline, listOf(c.background))
            need("warning", 3.0, money.warning, listOf(c.surfaceContainerLow))
        }
        assertTrue(bad.isEmpty(), bad.joinToString("\n"))
    }
}
