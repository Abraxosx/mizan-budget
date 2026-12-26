package app.mizan.budget

import app.mizan.budget.platform.CrashReports
import app.mizan.budget.security.PinHasher
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class SecurityTest {
    private val pins = PinHasher(seal = { it.reversedArray() })

    @Test
    fun onlyTheRightPinMatches() {
        val stored = pins.hash("4821", iterations = 1_000)
        assertTrue(pins.verify("4821", stored))
        assertFalse(pins.verify("4822", stored))
        assertFalse(pins.verify("", stored))
        assertFalse(stored.contains("4821"))
    }

    @Test
    fun theSamePinIsStoredDifferentlyEachTime() {
        assertNotEquals(pins.hash("4821", iterations = 1_000), pins.hash("4821", iterations = 1_000))
    }

    @Test
    fun aHashIsUselessWithoutTheDeviceKey() {
        val otherPhone = PinHasher(seal = { bytes -> ByteArray(bytes.size) { (bytes[it].toInt() xor 0x5A).toByte() } })
        assertFalse(otherPhone.verify("4821", pins.hash("4821", iterations = 1_000)))
    }

    @Test
    fun aMalformedStoredValueNeverMatches() {
        for (stored in listOf("", "4821", "1000:AAAA", "1000:AAAA:AAAA:AAAA", "x:AAAA:AAAA", "0:AAAA:AAAA", "1000:%%:AAAA", "1000:AAAA:%%")) assertFalse(pins.verify("4821", stored), stored)
    }

    @Test
    fun waitingTimeDoublesUpToAnHour() {
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L), (0..4).map(PinHasher::lockoutMillis))
        assertEquals(listOf(30_000L, 60_000L, 120_000L, 240_000L), (5..8).map(PinHasher::lockoutMillis))
        assertEquals(1_920_000L, PinHasher.lockoutMillis(11))
        assertEquals(3_600_000L, PinHasher.lockoutMillis(12))
        assertEquals(3_600_000L, PinHasher.lockoutMillis(Int.MAX_VALUE))
    }

    @Test
    fun crashReportsLoseEveryMessageButKeepTheCodeLines() {
        val cause = IOException("card 4111 at Corner Shop")
        val error = IllegalStateException("Paid 12000 to Ahmed", cause)
        val clean = CrashReports.scrub(error)

        assertEquals("java.lang.IllegalStateException", clean.message)
        assertEquals(error.stackTrace.toList(), clean.stackTrace.toList())
        val cleanCause = assertNotNull(clean.cause)
        assertEquals("java.io.IOException", cleanCause.message)
        assertEquals(cause.stackTrace.toList(), cleanCause.stackTrace.toList())
        assertNull(cleanCause.cause)
        for (word in listOf("12000", "Ahmed", "4111", "Corner")) assertFalse(clean.stackTraceToString().contains(word), word)
    }
}
