package app.mizan.budget

import android.app.Application
import app.mizan.budget.data.AppSettings
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.core.domain.Arg
import app.mizan.core.domain.Msg
import app.mizan.core.math.CalendarDate
import app.mizan.core.parsing.DateOrder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FormatterTest {
    private fun formatter(settings: AppSettings = AppSettings()) = Formatter(Strings.English, settings)

    /** Drops the invisible direction marks and turns the fixed space into a normal one. */
    private fun String.visible() = filter { it != '\u2066' && it != '\u2069' }.replace('\u00A0', ' ')

    @Test
    fun everyCurrencyUsesItsOwnDecimals() {
        val f = formatter()
        assertEquals("IQD 1,250,000", f.money(1_250_000, "IQD").visible())
        assertEquals("$1,234.56", f.money(1_234_56, "USD").visible())
        assertEquals("KWD 1,234.567", f.money(1_234_567, "KWD").visible())
        assertEquals("$0.05", f.money(5, "USD").visible())
        assertEquals("IQD 0", f.money(0).visible())
    }

    @Test
    fun signsAreShownWhenAsked() {
        val f = formatter()
        assertEquals("−$12.00", f.money(-12_00, "USD").visible())
        assertEquals("+$12.00", f.money(12_00, "USD", signed = true).visible())
        assertEquals("$12.00", f.money(12_00, "USD").visible())
        assertEquals("$0.00", f.money(0, "USD", signed = true).visible())
    }

    @Test
    fun amountsKeepTheirDirectionInsideASentence() {
        val text = formatter().money(1_000)
        assertTrue(text.startsWith('\u2066') && text.endsWith('\u2069'))
    }

    @Test
    fun separatorsFollowTheSettings() {
        assertEquals("$1.234.567,89", formatter(AppSettings(thousandSeparator = ".", decimalSeparator = ",")).money(1_234_567_89, "USD").visible())
        assertEquals("$1'234.50", formatter(AppSettings(thousandSeparator = "'")).money(1_234_50, "USD").visible())
        assertEquals("$1,235", formatter(AppSettings(hideDecimals = true)).money(1_234_56, "USD").visible())
    }

    @Test
    fun hiddenBalancesRevealNothing() {
        val f = formatter(AppSettings(hideBalances = true))
        assertEquals("$••••", f.money(-1_234_56, "USD").visible())
        assertEquals("••", f.compact(1_250_000))
        assertFalse(f.styledMoney(98_765).text.contains("98"))
        assertEquals("−$1,234.56", f.money(-1_234_56, "USD", reveal = true).visible())
    }

    @Test
    fun theSymbolCanComeAfterTheNumber() {
        assertEquals("1,234.56 $", formatter(AppSettings(symbolAfter = true)).money(1_234_56, "USD").visible())
    }

    @Test
    fun easternDigitsAreUsedEverywhere() {
        val f = formatter(AppSettings(easternDigits = true))
        assertEquals("$١,٢٣٤.٥٦", f.money(1_234_56, "USD").visible())
        assertEquals("١٢.٥%", f.percent(1_250).visible())
        assertEquals("٢٠/١٢/٢٠٢٦", f.date(CalendarDate.of(2026, 12, 20)).visible())
        assertEquals("١.٣M", f.compact(1_300_000).visible())
    }

    @Test
    fun percentagesDropNeedlessDecimals() {
        val f = formatter()
        assertEquals("12.5%", f.percent(1_250).visible())
        assertEquals("50%", f.percent(5_000).visible())
        assertEquals("125%", f.percent(12_540).visible())
        assertEquals("−2.5%", f.percent(-250).visible())
        assertEquals("+2.5%", f.percent(250, signed = true).visible())
    }

    @Test
    fun compactAmountsUseLetters() {
        val f = formatter()
        assertEquals("9,999", f.compact(9_999).visible())
        assertEquals("12.5K", f.compact(12_500).visible())
        assertEquals("−2M", f.compact(-2_000_000).visible())
        assertEquals("3.4B", f.compact(3_400_000_000).visible())
        assertEquals("15K", f.compact(15_000_00, "USD").visible())
    }

    @Test
    fun datesFollowTheChosenOrder() {
        val day = CalendarDate.of(2026, 3, 9)
        assertEquals("09/03/2026", formatter().date(day).visible())
        assertEquals("03/09/2026", formatter(AppSettings(dateOrder = DateOrder.MDY)).date(day).visible())
        assertEquals("2026-03-09", formatter(AppSettings(dateOrder = DateOrder.YMD)).date(day).visible())
    }

    @Test
    fun placeholdersInUserTextAreLeftAlone() {
        val f = formatter()
        assertEquals("Shop %2 went up to 5", f.t("%1 went up to %2", "Shop %2", "5"))
        assertEquals("B before A", f.t("%2 before %1", "A", "B"))
        assertEquals("Only A and %2", f.t("Only %1 and %2", "A"))
        assertEquals("100%1", f.t("100%1"))
        val message = Msg("%1 was charged %2 times", Arg.Text("Cafe %2"), Arg.Count(3))
        assertEquals("Cafe %2 was charged 3 times", f.message(message))
    }

    @Test
    fun translationsReplaceTheEnglishKeyAndSetTheDirection() {
        val arabic = Strings("ar", mapOf("%1 left" to "بقي %1"))
        assertEquals("بقي 5", arabic.get("%1 left", "5"))
        assertEquals("Not translated", arabic.get("Not translated"))
        assertTrue(arabic.rtl)
        assertFalse(Strings.English.rtl)
    }

    @Test
    fun oneOfSomethingIsSingular() {
        val f = formatter()
        assertEquals("1 day left", f.t("%1 days left", "1"))
        assertEquals("21 days left", f.t("%1 days left", "21"))
        assertEquals("1 visit · $5", f.t("%1 visits · %2", "1", "$5"))
    }

    @Test
    fun typedAmountsAreGroupedAndTheCursorStaysInPlace() {
        val g = app.mizan.budget.ui.Grouping(",")
        fun shown(x: String) = g.filter(androidx.compose.ui.text.AnnotatedString(x))
        for ((typed, seen) in mapOf("" to "", "999" to "999", "1500" to "1,500", "1500000" to "1,500,000", "1234567.25" to "1,234,567.25", "12000+500" to "12000+500", "-5000" to "-5000", "1,500" to "1,500")) {
            val x = shown(typed)
            assertEquals(seen, x.text.text)
            var last = 0
            for (i in 0..typed.length) {
                val at = x.offsetMapping.originalToTransformed(i)
                kotlin.test.assertTrue(at in last..seen.length, "$typed at $i"); last = at
                assertEquals(i, x.offsetMapping.transformedToOriginal(at), "$typed at $i")
            }
            assertEquals(seen.length, last)
        }
    }
}
