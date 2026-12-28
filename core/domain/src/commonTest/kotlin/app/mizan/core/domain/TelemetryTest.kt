package app.mizan.core.domain

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Nothing about a person's money or life can get into the log or a report, whatever the rest of the app hands over. */
class TelemetryTest {
    private val out = ArrayList<DiagnosticEntry>()
    private val log = SanitizingTelemetryLogger({ 5 }, { out += it })
    private fun written() = out.joinToString("\n") { "${it.kind.key} ${it.name} ${it.types} ${it.frames} ${it.millis}" }

    /** What must never appear anywhere. */
    private val secrets = listOf("8,000", "8000", "1250000", "Noori Food", "Noori", "نوري", "lunch meal", "with friends", "ali@example.com", "hunter2", "sk_live_51H", "+9647701234567", "Your account 0042 was debited IQD 45,000", "AIzaSyD-9tSrke72PouQMnMX", "4111 1111 1111 1111")

    @Test fun messagesNeverGetIn() {
        for (s in secrets) {
            log.error(ErrorKind.DATABASE, RawError(listOf("java.lang.IllegalStateException: $s", s, "java.io.IOException"), listOf("java.lang.IllegalStateException: $s", "at app.mizan.budget.data.Room.save(Room.kt:12)", s, "\tat $s", "at app.mizan.X.save($s)", "Caused by: java.io.IOException: $s", "at app.mizan.budget.${s.filter { it.isDigit() }}.save(Room.kt:3)")))
            log.screen("transactions?text=$s"); log.screen("tx/$s"); log.screen(s)
        }
        for (s in secrets) assertFalse(s in written(), s)
        assertTrue(out.filter { it.kind == DiagnosticEntry.Kind.ERROR }.all { it.types == listOf("java.io.IOException") && "app.mizan.budget.data.Room.save(Room.kt:12)" in it.frames })
        assertEquals(setOf("transactions", "tx"), out.filter { it.kind == DiagnosticEntry.Kind.SCREEN }.map { it.name }.toSet())
    }

    @Test fun codeLinesStayReadable() {
        assertEquals(
            listOf("app.mizan.budget.ui.HomeScreenKt.Home(HomeScreen.kt:120)", "a.b.c.d(SourceFile:7)", "java.lang.reflect.Method.invoke(Native)", "x.y.z(Native:12)", "app.mizan.budget.X\$Lambda.run(X.kt:4)", "java.lang.Thread.run(Thread.java:1012)", "app.mizan.A.<init>(A.kt:3)"),
            SanitizingTelemetryLogger.frames(listOf("\tat app.mizan.budget.ui.HomeScreenKt.Home(HomeScreen.kt:120)", "a.b.c.d(SourceFile:7)", "at java.lang.reflect.Method.invoke(Native Method)", "at x.y.z(Unknown Source:12)", "at app.mizan.budget.X\$\$Lambda\$14_0x0800.run(X.kt:4)", "at java.base/java.lang.Thread.run(Thread.java:1012)", "at app.mizan.A.<init>(A.kt:3)")),
        )
        assertEquals(listOf("java.lang.NullPointerException", "app.mizan.budget.data.MizanDatabase_Impl\$1"), SanitizingTelemetryLogger.types(listOf("java.lang.NullPointerException", "app.mizan.budget.data.MizanDatabase_Impl\$1", "45000", "java.lang.Foo45000", "نوري")))
    }

    @Test fun eventsAreNamesFromAList() {
        TelemetryEvent.entries.forEach(log::event); log.slow(TelemetryEvent.APP_STARTED, 4_321)
        assertEquals(TelemetryEvent.entries.size + 1, out.size); assertEquals(4_300, out.last().millis); assertEquals("slow_app_started", out.last().name)
        assertTrue((TelemetryEvent.entries.map { it.key } + ErrorKind.entries.map { it.key }).all { Regex("[a-z_]+").matches(it) })
    }

    @Test fun randomTextDoesNotPass() {
        val random = Random(7)
        val signs = "abzAZ019 .,:;$()<>/-_@#\n\tنوريé€"
        repeat(4_000) {
            val s = buildString { repeat(random.nextInt(1, 40)) { append(signs[random.nextInt(signs.length)]) } }
            for (f in SanitizingTelemetryLogger.frames(listOf(s, "at $s"))) assertTrue(Regex("""[A-Za-z0-9_$.<>-]+\([A-Za-z0-9_$.]+(?::\d{1,6})?\)""").matches(f), f)
            for (t in SanitizingTelemetryLogger.types(listOf(s))) assertFalse(Regex("""\d{4}|\s|@""").containsMatchIn(t), t)
            SanitizingTelemetryLogger.screenName(s)?.let { assertTrue(Regex("[a-z]{2,24}").matches(it)) }
        }
        assertEquals("Google Pixel 8a", SanitizingTelemetryLogger.device("Google Pixel 8a\n\u0000"))
        assertNull(SanitizingTelemetryLogger.screenName("Noori"))
    }

    @Test fun theRingForgetsTheOldestStepsFirst() {
        val ring = DiagnosticRing(most = 50)
        ring.write(DiagnosticEntry(0, DiagnosticEntry.Kind.ERROR, "crash", frames = listOf("a.b.c(D.kt:1)")))
        repeat(200) { ring.write(DiagnosticEntry(it + 1L, DiagnosticEntry.Kind.SCREEN, "home")) }
        assertEquals(50, ring.all().size); assertEquals("crash", ring.all().first().name); assertEquals(200L, ring.all().last().at)
        val small = DiagnosticRing(mostBytes = 2_000); repeat(100) { small.write(DiagnosticEntry(0, DiagnosticEntry.Kind.ERROR, "crash", frames = List(10) { "app.mizan.budget.data.Room.save(Room.kt:12)" })) }
        assertTrue(small.all().size in 1..4); assertEquals(listOf("screen:home", "screen:home"), ring.before(10_000, 2))
    }
}
