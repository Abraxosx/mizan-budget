package app.mizan.budget

import android.graphics.Bitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val WAIT = 30_000L

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    // The rule's default dispatcher resumes effects on whatever thread woke them, which the app never does.
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>(effectContext = StandardTestDispatcher())

    @Test
    fun aFirstExpenseReachesHomeAndEveryTabOpens() {
        waitFor(hasTestTag("onboarding_start") or hasTestTag("add"))
        // The app keeps its data between runs on the same device.
        if (exists(hasTestTag("onboarding_start"))) {
            saveScreenshot("onboarding")
            rule.onNodeWithTag("onboarding_start").performClick()
        }

        waitFor(hasTestTag("add"))
        rule.onNodeWithTag("add").performClick()
        waitFor(hasTestTag("quick_save"))
        for (key in listOf("1", "2", "0", "0", "0")) rule.onNodeWithTag("key_$key").performClick()
        rule.onNode(hasText("Groceries") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).performScrollTo().performClick()
        saveScreenshot("quick_add")
        rule.onNodeWithTag("quick_save").performClick()

        rule.waitUntil(WAIT) { !exists(hasTestTag("quick_save")) }
        rule.waitUntil(WAIT) { runCatching { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Recent")) }.isSuccess }
        waitFor(hasText("Groceries") and hasText("12,000", substring = true))
        saveScreenshot("home")

        for (tab in listOf("transactions", "budgets", "insights", "home")) {
            rule.onNodeWithTag("tab_$tab").performClick()
            rule.onNodeWithTag("tab_$tab").assertIsSelected()
            saveScreenshot("tab_$tab")
        }
    }

    private fun exists(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun waitFor(matcher: SemanticsMatcher) = rule.waitUntil(WAIT) { exists(matcher) }

    private fun saveScreenshot(name: String) {
        rule.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val picture = instrumentation.uiAutomation.takeScreenshot() ?: return
        val file = File(instrumentation.targetContext.getExternalFilesDir("screenshots"), "$name.png")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
