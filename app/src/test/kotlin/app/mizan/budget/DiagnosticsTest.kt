package app.mizan.budget

import android.app.Application
import app.mizan.budget.platform.CrashReports
import app.mizan.budget.platform.Diagnostics
import app.mizan.core.domain.ErrorKind
import app.mizan.core.domain.SanitizingTelemetryLogger
import app.mizan.core.domain.TelemetryEvent
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The files that are written on a real phone, after errors whose messages are full of private things. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DiagnosticsTest {
    private val folder: File get() = testContext().filesDir
    private val secrets = listOf("45,000", "45000", "Noori", "lunch meal", "ali@example.com", "نوري")
    private fun failure() = IllegalStateException("Noori Food 45,000 IQD", java.io.IOException("note: lunch meal ali@example.com نوري 45000"))

    @Before
    fun start() {
        listOf(Diagnostics.FILE, "diagnostic_pending.json", "diagnostic_seen").forEach { File(folder, it).delete() }
        Diagnostics.open(testContext())
        Diagnostics.allow(false)
        Thread.sleep(300)
    }

    @Test
    fun aCrashLeavesOnlyCodeBehind() {
        Diagnostics.screen("transactions?text=Noori&from=45000")
        Diagnostics.event(TelemetryEvent.ENTRY_SAVED)
        Diagnostics.crash(failure())
        val log = File(folder, Diagnostics.FILE).readText()
        val waiting = File(folder, "diagnostic_pending.json").readText()
        for (s in secrets) { assertFalse(s in log, s); assertFalse(s in waiting, s); assertFalse(s in Diagnostics.text(), s) }
        val e = JSONObject(log).getJSONArray("entries").let { a -> (0 until a.length()).map(a::getJSONObject) }.last { it.getString("kind") == "error" }
        assertEquals("crash", e.getString("name")); assertEquals("java.io.IOException", e.getJSONArray("types").getString(1))
        assertTrue(e.getJSONArray("frames").getString(0).startsWith("app.mizan.budget.DiagnosticsTest.failure(DiagnosticsTest.kt:"))
        val p = JSONArray(waiting).getJSONObject(0)
        assertEquals(setOf("id", "at", "kind", "types", "frames", "steps", "version", "build", "screen", "theme", "online"), p.keys().asSequence().toSet())
        assertEquals(listOf("screen:transactions", "action:quick_add_saved"), p.getJSONArray("steps").let { a -> List(a.length(), a::getString) }.takeLast(2))
    }

    @Test
    fun theSameErrorWaitsOnlyOnce() {
        val t = failure()
        repeat(5) { Diagnostics.error(ErrorKind.CSV, t) }
        assertEquals(1, JSONArray(File(folder, "diagnostic_pending.json").readText()).length())
        // No connection is not worth a report.
        Diagnostics.error(ErrorKind.DRIVE, java.io.IOException(java.net.UnknownHostException("pzv.example")))
        assertEquals(1, JSONArray(File(folder, "diagnostic_pending.json").readText()).length())
        Diagnostics.forget()
        assertFalse(File(folder, "diagnostic_pending.json").exists())
    }

    @Test
    fun crashlyticsWouldSeeNoMessageEither() {
        val t = CrashReports.scrub(failure())
        for (s in secrets) assertFalse(s in t.stackTraceToString(), s)
        assertEquals("java.lang.IllegalStateException", t.message); assertEquals("java.io.IOException", t.cause!!.message)
        assertTrue(SanitizingTelemetryLogger.frames(t.stackTrace.map { it.toString() }).isNotEmpty())
    }
}
