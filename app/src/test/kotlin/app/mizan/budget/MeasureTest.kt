package app.mizan.budget

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import app.mizan.budget.data.AppSettings
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.MizanTheme
import app.mizan.budget.ui.Strings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class MeasureTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun widths() {
        val lri = "\u2066"; val rli = "\u2067"; val pdi = "\u2069"; val n = "\u00A0"; val w = "\u2060"; val lrm = "\u200E"; val rlm = "\u200F"
        val variants = mapOf(
            "now" to "${lri}−3,500${n}د.ع$pdi", "noIsolate" to "−3,500${n}د.ع", "rli" to "${rli}−3,500${n}د.ع$pdi", "rliLrmMinus" to "$rli$lrm−3,500$lrm${n}د.ع$pdi", "lrm" to "$lrm−3,500${n}د.ع$lrm", "noNbsp" to "${lri}−3,500د.ع$pdi",
            "space" to "${lri}−3,500 د.ع$pdi", "nested" to "${lri}−3,500$n${rli}د.ع$pdi$pdi", "joined" to "${lri}−3,500${n}د$w.$w${"ع"}$pdi", "code" to "${lri}−IQD${n}3,500$pdi", "word" to "${lri}1.5${n}مليون$pdi", "embed" to "\u202A−3,500${n}د.ع\u202C", "lrmBoth" to "$lrm−3,500$lrm$n${rlm}د.ع$rlm$lrm",
        )
        val out = StringBuilder()
        rule.setContent {
            for (rtl in listOf(true, false)) CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MizanTheme(AppSettings(language = "ar"), Formatter(Strings("ar", emptyMap()), AppSettings(language = "ar"))) {
                    val m = rememberTextMeasurer()
                    val base = MaterialTheme.typography.titleSmall
                    val styles = mapOf("inter" to base, "plain" to TextStyle(fontSize = base.fontSize), "interLtr" to base.copy(textDirection = TextDirection.Ltr), "interNoTnum" to base.copy(fontFeatureSettings = null), "interNoSpacing" to base.copy(letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified))
                    for ((sn, st) in styles) for ((vn, v) in variants) {
                        val r = m.measure(v, st, layoutDirection = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr)
                        out.append("rtl=$rtl $sn $vn lines=${r.lineCount} width=${r.size.width} line0=${r.getLineRight(0) - r.getLineLeft(0)}\n")
                    }
                }
            }
        }
        rule.waitForIdle()
        java.io.File("build/screenshots").mkdirs()
        java.io.File("build/screenshots/measure.txt").writeText(out.toString())
    }
}
