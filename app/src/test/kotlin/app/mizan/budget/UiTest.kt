package app.mizan.budget

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.ThemeMode
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.ChartPalette
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.InfoButton
import app.mizan.budget.ui.MizanTheme
import app.mizan.budget.ui.MonthGrid
import app.mizan.budget.ui.PaceChart
import app.mizan.budget.ui.RingChart
import app.mizan.budget.ui.RingSlice
import app.mizan.budget.ui.SankeyChart
import app.mizan.budget.ui.StackedBars
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.spreadLabels
import app.mizan.core.domain.Flow
import app.mizan.core.domain.Sankey
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.Weekday
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val today = CalendarDate.of(2026, 12, 20)
private val parts = listOf("bars", "money", "chips", "switch", "amount", "month", "sankey", "stacked", "ring", "pace")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h1700dp-xhdpi")
class UiTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun arabicAmountsStayOnOneLine() {
        val lines = HashMap<String, Int>()
        rule.setContent {
            val f = Formatter(Strings("ar", mapOf("K" to "ألف", "M" to "مليون")), AppSettings(language = "ar"))
            MizanTheme(f.settings, f) {
                val m = rememberTextMeasurer()
                for (text in listOf(f.money(-3_500), f.money(1_250_000, signed = true), f.money(12_345, "KWD"), f.compact(400_000), f.compact(1_500_000), f.money(-9_900, "USD"))) lines[text] = m.measure(text, MaterialTheme.typography.titleSmall).lineCount
            }
        }
        rule.waitForIdle()
        assertEquals(emptyMap(), lines.filterValues { it != 1 })
    }

    @Test
    fun labelsKeepTheirDistance() {
        val out = spreadLabels(listOf(50f, 100f, 104f, 108f, 199f), 16f, 200f)
        assertEquals(50f, out[0])
        out.zipWithNext { a, b -> assertEquals(true, b - a >= 15.99f) }
        assertEquals(true, out.last() <= 192f)
        // Too many for the height: they share it evenly instead of running out of it.
        val tight = spreadLabels(List(20) { 0f }, 16f, 100f)
        assertEquals(true, tight.first() >= 0f && tight.last() <= 100f && tight.zipWithNext { a, b -> b - a }.all { it > 4.9f })
    }

    @Test
    fun galleryInLight() {
        assertEquals(0xFFF8F9FA.toInt(), gallery("gallery_light", ThemeMode.LIGHT).getPixel(3, 3))
    }

    @Test
    fun galleryInDark() {
        assertEquals(0xFF0B1119.toInt(), gallery("gallery_dark", ThemeMode.DARK).getPixel(3, 3))
    }

    @Test
    fun galleryInOledBlack() {
        assertEquals(Color.BLACK, gallery("gallery_oled", ThemeMode.OLED).getPixel(3, 3))
    }

    @Test
    fun galleryWithHugeText() {
        gallery("gallery_large_text", ThemeMode.LIGHT, fontScale = 2f)
    }

    @Test
    fun galleryFromRightToLeft() {
        gallery("gallery_rtl", ThemeMode.DARK, direction = LayoutDirection.Rtl, settings = AppSettings(easternDigits = true))
    }

    @Test
    fun touchTargetsAreBigEnough() {
        show { TouchTargets() }
        checkTouchTargets()
    }

    @Test
    fun touchTargetsStayBigEnoughWithHugeText() {
        show(fontScale = 2f) { TouchTargets() }
        checkTouchTargets()
    }

    @Test
    fun amountsAcceptArabicDigitsAndSums() {
        var value: Long? = null
        show { AmountBox(null, { value = it }, "Amount", "IQD") }
        val box = rule.onNode(hasSetTextAction())

        box.performTextInput("١٢٥٠٠")
        rule.runOnIdle { assertEquals(12_500L, value) }
        box.performTextReplacement("100+50")
        rule.runOnIdle { assertEquals(150L, value) }
        box.performTextReplacement("100+")
        rule.runOnIdle { assertNull(value) }
    }

    @Test
    fun amountsKeepTheDecimalsOfTheirCurrency() {
        var value: Long? = null
        show { AmountBox(1_250, { value = it }, "Amount", "USD") }
        rule.onNodeWithText("12.50", substring = true).assertExists()
        rule.onNode(hasSetTextAction()).performTextReplacement("99.95")
        rule.runOnIdle { assertEquals(99_95L, value) }
    }

    @Test
    fun chipsAndSwitchesReportTaps() {
        var chip = 0
        var switched = false
        show {
            Column {
                Chip("Food") { chip++ }
                SwitchRow("Pending", false) { switched = it }
            }
        }
        rule.onNodeWithText("Food").performClick()
        rule.onNodeWithText("Pending").performClick()
        rule.runOnIdle { assertEquals(1, chip); assertTrue(switched) }
    }

    private fun show(
        settings: AppSettings = AppSettings(theme = ThemeMode.LIGHT), fontScale: Float = 1f, direction: LayoutDirection = LayoutDirection.Ltr, content: @Composable () -> Unit,
    ) = rule.setContent {
        MizanTheme(settings, Formatter(Strings.English, settings)) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalLayoutDirection provides direction) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
            }
        }
    }

    /** Somebody who installs the app and touches nothing sees pixels that are switched off. */
    @Test
    fun theFirstLookIsPureBlack() {
        assertEquals(ThemeMode.OLED, AppSettings().theme)
        for (dark in listOf(false, true)) app.mizan.budget.ui.tokensFor(testContext(), AppSettings(), dark, false).let { assertEquals(Color.BLACK, it.background); assertEquals(true, it.amoled); assertEquals("Pure AMOLED", it.name) }
    }

    private fun gallery(name: String, theme: ThemeMode, fontScale: Float = 1f, direction: LayoutDirection = LayoutDirection.Ltr, settings: AppSettings = AppSettings()): Bitmap {
        show(settings.copy(theme = theme), fontScale, direction) { Gallery() }
        for (part in parts) {
            val bounds = rule.onNodeWithTag(part).fetchSemanticsNode().size
            assertTrue(bounds.width > 0 && bounds.height > 0, "$part has no size")
        }
        return rule.saveScreenshot(name)
    }

    private fun checkTouchTargets() {
        assertTouchHeight(rule.onNodeWithText("Food"))
        assertTouchHeight(rule.onNodeWithText("Dining"))
        assertTouchHeight(rule.onNodeWithText("Pending"))
        assertTouchHeight(rule.onNodeWithContentDescription("Show the math"))
    }

    private fun assertTouchHeight(node: SemanticsNodeInteraction) {
        val target = node.fetchSemanticsNode()
        val height = target.touchBoundsInRoot.height / rule.density.density
        assertTrue(height >= 47.5f, "Only $height dp high: ${target.config}")
    }
}

@Composable
private fun TouchTargets() {
    Column {
        Chip("Food") {}
        Chip("Dining", selected = true) {}
        SwitchRow("Pending", false) {}
        InfoButton({}, "Show the math")
    }
}

@Composable
private fun Part(tag: String, content: @Composable () -> Unit) = Box(Modifier.testTag(tag)) { content() }

@Composable
private fun Gallery() {
    val month = TimeRanges.monthOf(today)
    val spending = month.dates().filter { it <= today }.associateWith { (it.day * 7_919L) % 60_000 }
    val sankey = Sankey(
        sources = listOf(Flow("Salary", "", 1_500_000, 0), Flow("Other income", "", 250_000, 0)),
        targets = listOf(Flow("", "Rent", 400_000, 0), Flow("", "Groceries", 350_000, 0), Flow("", "Dining", 180_000, 0), Flow("", "Fuel", 90_000, 0), Flow("", "Coffee", 9_000, 0), Flow("", "Gifts", 6_000, 0), Flow("", "Other", 4_000, 0), Flow("", "Saved", 711_000, 0)),
        total = 1_750_000,
    )
    val columns = listOf("Sep", "Oct", "Nov", "Dec").mapIndexed { i, name ->
        BarColumn(name, List(3) { BarSegment(it.toLong(), (i + 2L) * (it + 1) * 40_000, ChartPalette[it]) }, name)
    }.toImmutableList()
    val slices = persistentListOf(
        RingSlice(1, "Groceries", 350_000, ChartPalette[0]), RingSlice(2, "Dining", 180_000, ChartPalette[1]), RingSlice(3, "Fuel", 90_000, ChartPalette[2]),
    )

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Part("money") { BigMoney(1_250_000) }
        Part("bars") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BudgetBar(4_000, 6_500, BudgetLevel.OK)
                BudgetBar(8_200, 6_500, BudgetLevel.WARNING)
                BudgetBar(12_000, 6_500, BudgetLevel.OVER)
            }
        }
        Part("chips") { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Food", selected = true) {}; Chip("Transport") {} } }
        Part("switch") { SwitchRow("Pending", true, "Not cleared yet") {} }
        Part("amount") { AmountBox(12_500, {}, "Amount", "IQD") }
        Part("month") { MonthGrid(month, Weekday.SATURDAY, today, spending) {} }
        Part("sankey") { SankeyChart(sankey, height = 240.dp) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Part("ring") { RingChart(slices, size = 170.dp) { Text("620K") } }
            Part("stacked") { StackedBars(columns, height = 140.dp) }
        }
        Part("pace") { PaceChart(persistentListOf(20_000, 65_000, 70_000, 140_000, 210_000), 31, 900_000) }
    }
}
