package app.mizan.budget.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val PACKAGE = "app.mizan.budget"

private fun MacrobenchmarkScope.pastOnboarding() {
    startActivityAndWait()
    if (device.wait(Until.hasObject(By.res("onboarding_next")), 3_000)) {
        for (i in 1..30) { if (device.wait(Until.hasObject(By.res("onboarding_start")), 400)) break; device.findObject(By.res("onboarding_next"))?.click() }
        device.findObject(By.res("onboarding_start"))?.click()
        device.wait(Until.findObject(By.res("tour_skip")), 5_000)?.click()
    }
    device.wait(Until.hasObject(By.res("tab_home")), 5_000)
}

private fun MacrobenchmarkScope.visitTabs() {
    for (tab in listOf("tab_transactions", "tab_budgets", "tab_insights", "tab_tools", "tab_home")) {
        device.findObject(By.res(tab))?.click()
        device.waitForIdle()
        device.findObject(By.scrollable(true))?.apply {
            setGestureMargin(device.displayWidth / 5)
            fling(Direction.DOWN)
        }
        device.waitForIdle()
    }
}

/** `./gradlew :app:generateBaselineProfile` */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(PACKAGE, includeInStartupProfile = true) {
        pastOnboarding()
        visitTabs()
    }
}

/** `./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest` on a 120 Hz phone: P95 should stay under 8.3 ms. */
@RunWith(AndroidJUnit4::class)
class SmoothnessBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test
    fun coldStart() = rule.measureRepeated(
        packageName = PACKAGE, metrics = listOf(StartupTimingMetric()), compilationMode = CompilationMode.Partial(), startupMode = StartupMode.COLD, iterations = 5,
    ) {
        startActivityAndWait()
    }

    @Test
    fun scrollTabs() = rule.measureRepeated(
        packageName = PACKAGE, metrics = listOf(FrameTimingMetric()), compilationMode = CompilationMode.Partial(), startupMode = StartupMode.WARM, iterations = 5,
        setupBlock = { pastOnboarding() },
    ) { visitTabs() }

    /** The gradient card with its rolling figures, and everything below it. */
    @Test
    fun homeHero() = rule.measureRepeated(
        packageName = PACKAGE, metrics = listOf(FrameTimingMetric()), compilationMode = CompilationMode.Partial(), startupMode = StartupMode.WARM, iterations = 5,
        setupBlock = { pastOnboarding() },
    ) {
        repeat(3) { device.findObject(By.scrollable(true))?.apply { setGestureMargin(device.displayWidth / 5); fling(Direction.DOWN); fling(Direction.UP) } }
        device.waitForIdle()
    }

    /** A card is held and carried over the others. */
    @Test
    fun dragCard() = rule.measureRepeated(
        packageName = PACKAGE, metrics = listOf(FrameTimingMetric()), compilationMode = CompilationMode.Partial(), startupMode = StartupMode.WARM, iterations = 5,
        setupBlock = { pastOnboarding() },
    ) {
        val x = device.displayWidth / 2; val y = device.displayHeight * 6 / 10
        device.swipe(arrayOf(android.graphics.Point(x, y), android.graphics.Point(x, y), android.graphics.Point(x, y - 300), android.graphics.Point(x, y + 200)), 90)
        device.waitForIdle()
    }
}
