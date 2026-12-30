package app.mizan.budget

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Drives the app from outside, so effects run on the main thread exactly as they do for a person. */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun aFirstExpenseReachesHomeAndEveryTabOpens() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.startActivity(Intent(context, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))

        // The app keeps its data between runs on the same device.
        val first = assertNotNull(device.wait(Until.findObject(By.res(Pattern.compile("onboarding_next|onboarding_start|add"))), FIRST_START), "The app did not start. ${onScreen()}")
        if (first.resourceName != "add") {
            // One page after the other; a tap on a page that is still moving is simply made again.
            for (i in 1..30) { if (device.wait(Until.hasObject(By.res("onboarding_start")), 400)) break; runCatching { device.findObject(By.res("onboarding_next"))?.click() } }
            press(By.res("onboarding_start"))
            press(By.res("tour_skip"))
            assertTrue(device.wait(Until.gone(By.res("tour_skip")), WAIT), "The short tour stayed open")
        }

        press(By.res("add"))
        for (key in listOf("1", "2", "0", "0", "0")) press(By.res("key_$key"))
        press(By.text("Groceries"))
        press(By.res("quick_save"))
        assertTrue(device.wait(Until.gone(By.res("quick_save")), WAIT), "The form stayed open after saving")

        press(By.res("tab_transactions"))
        assertNotNull(find(By.textContains("12,000")))

        // A salary from Home, then a part of it into savings. The first savings account opens by itself.
        press(By.res("tab_home"))
        hold("menu_salary")
        for (key in listOf("5", "0", "0", "000")) press(By.res("key_$key"))
        press(By.res("quick_save"))
        press(By.res("offer_later"))
        assertTrue(device.wait(Until.gone(By.res("offer_later")), WAIT), "The offer to divide stayed open")
        hold("menu_savings")
        for (key in listOf("7", "0", "000")) press(By.res("key_$key"))
        press(By.res("quick_save"))
        assertTrue(device.wait(Until.gone(By.res("quick_save")), WAIT), "The savings form stayed open")
        // With the accounts on top, the four figures begin a little lower.
        device.findObject(By.res("home_cards"))?.scroll(Direction.DOWN, 0.6f)
        assertNotNull(find(By.res("pill_savings").hasDescendant(By.textContains("70,000"))))
        assertNotNull(find(By.res("pill_remaining").hasDescendant(By.textContains("418,000"))))
        // Each page is known by something that only it shows.
        for ((tab, sign) in listOf("insights" to "view_overview", "tools" to "tools_search", "home" to "home_insights")) {
            // A message sliding in or out can swallow a tap, as it can for a person, who then taps again.
            val opened = (1..3).any { press(By.res("tab_$tab")); device.wait(Until.hasObject(By.res(sign)), WAIT / 3) }
            assertTrue(opened, "$tab did not open. ${onScreen()}")
        }
        device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 1f)
        assertNotNull(device.findObject(By.res("tab_home")))
        // The assistant is one tap away from here, and leads back.
        press(By.res("ask_mizan"))
        assertNotNull(find(By.res("copilot_input")))
        device.pressBack()
        assertNotNull(find(By.res("tab_insights")))
    }

    private fun onScreen(): String {
        val texts = device.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { runCatching { it.text }.getOrNull() }.take(12)
        return "In front: ${device.currentPackageName}, showing $texts"
    }

    /** The screen may redraw between finding a button and clicking it, which makes the found object useless. Then it is looked up again. */
    private fun press(what: BySelector) {
        repeat(4) { try { return find(what).click() } catch (_: StaleObjectException) { } }
        find(what).click()
    }

    /** The other things to add wait behind a long press on the +. */
    private fun hold(choice: String) {
        val opened = (1..3).any { runCatching { find(By.res("add")).click(900) }; device.wait(Until.hasObject(By.res(choice)), WAIT / 4) }
        assertTrue(opened, "$choice is not offered. ${onScreen()}")
        press(By.res(choice))
    }

    private fun find(what: BySelector): UiObject2 = assertNotNull(device.wait(Until.findObject(what), WAIT), "Not on screen: $what. ${onScreen()}")

    private companion object {
        const val WAIT = 20_000L
        /** A freshly started emulator can need a minute for the first launch. */
        const val FIRST_START = 90_000L
    }
}
