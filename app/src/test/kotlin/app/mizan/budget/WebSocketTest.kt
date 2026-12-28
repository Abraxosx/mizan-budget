package app.mizan.budget

import android.app.Application
import android.util.Base64
import app.mizan.budget.family.WebSocket
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WebSocketTest {
    private fun serve(answer: String? = null, talk: (InputStream, OutputStream) -> Unit): WebSocket {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            server.accept().use { s ->
                val input = s.getInputStream(); val text = StringBuilder()
                while (!text.endsWith("\r\n\r\n")) text.append(input.read().toChar())
                val key = text.lines().first { it.startsWith("Sec-WebSocket-Key: ") }.substringAfter(": ").trim()
                val accept = Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()), Base64.NO_WRAP)
                s.getOutputStream().apply { write((answer ?: "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nsec-websocket-accept: $accept\r\n\r\n").toByteArray()); flush() }
                runCatching { talk(input, s.getOutputStream()) }
            }
        }
        val address = URI("ws://127.0.0.1:${server.localPort}/live?x=1")
        return WebSocket(Socket(address.host, address.port).apply { soTimeout = 10_000 }, address)
    }

    /** A frame of the client, which has to be masked. */
    private fun InputStream.frame(): Pair<Int, String> {
        val kind = read(); var size = read().also { assertTrue(it and 128 != 0, "not masked") } and 127
        if (size == 126) size = (read() shl 8) or read() else if (size == 127) { size = 0; repeat(8) { size = (size shl 8) or read() } }
        val mask = ByteArray(4) { read().toByte() }
        return kind to ByteArray(size) { (read() xor mask[it % 4].toInt()).toByte() }.decodeToString()
    }

    @Test
    fun talksBothWays() {
        val long = "نص طويل ".repeat(9_000)
        val ws = serve { input, out ->
            repeat(3) { val (kind, text) = input.frame(); assertEquals(0x81, kind); val b = text.toByteArray(); out.write(if (b.size < 126) byteArrayOf(0x81.toByte(), b.size.toByte()) else if (b.size < 65_536) byteArrayOf(0x81.toByte(), 126, (b.size shr 8).toByte(), b.size.toByte()) else byteArrayOf(0x81.toByte(), 127, 0, 0, 0, 0, (b.size shr 24).toByte(), (b.size shr 16).toByte(), (b.size shr 8).toByte(), b.size.toByte())); out.write(b) }
            // In two parts with a ping between them, then a goodbye.
            out.write(byteArrayOf(0x01, 3) + "one".toByteArray() + byteArrayOf(0x89.toByte(), 1, 'x'.code.toByte()) + byteArrayOf(0x80.toByte(), 3) + "two".toByteArray()); out.flush()
            assertEquals(0x8A to "x", input.frame())
            out.write(byteArrayOf(0x88.toByte(), 0)); out.flush()
        }
        ws.use { for (text in listOf("hi", "x".repeat(300), long)) { it.send(text); assertEquals(text, it.read()) }; assertEquals("onetwo", it.read()); assertNull(it.read()) }
    }

    @Test
    fun refusesWhatIsNoWebSocket() {
        assertFailsWith<IOException> { serve("HTTP/1.1 403 Forbidden\r\n\r\n") { _, _ -> } }
        assertFailsWith<IOException> { serve("HTTP/1.1 101 Switching Protocols\r\nSec-WebSocket-Accept: wrong\r\n\r\n") { _, _ -> } }
        assertFailsWith<IOException> { serve { _, out -> out.write(byteArrayOf(0x81.toByte(), 127, 0, 0, 0, 1, 0, 0, 0, 0)) }.read() }
    }
}
