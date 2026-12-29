package app.mizan.budget.platform

import com.google.crypto.tink.subtle.ChaCha20Poly1305
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.ArrayBlockingQueue

/**
 * Shows one page to a browser in the same Wi-Fi for as long as the screen for it is open. There is no way to change anything: it
 * knows two addresses, the page and the figures. The figures are encrypted with a key that is made from the code on the phone,
 * and that code is never sent, so somebody who listens to the Wi-Fi sees nothing.
 */
class DesktopServer(private val page: ByteArray, private val address: InetAddress, private val figures: () -> ByteArray) {
    val code: String = SecureRandom().let { r -> String(CharArray(LENGTH) { LETTERS[r.nextInt(LETTERS.length)] }) }
    private val salt = SecureRandom().let { r -> String(CharArray(16) { LETTERS[r.nextInt(LETTERS.length)] }).toByteArray() }
    private val key by lazy { stretch(code, salt) }
    private val socket = ServerSocket()
    private val hands = ThreadPoolExecutor(1, 4, 5, TimeUnit.SECONDS, ArrayBlockingQueue(16), ThreadPoolExecutor.DiscardPolicy())
    val port: Int get() = socket.localPort
    val url: String get() = "http://${address.hostAddress}:$port"
    /** How often the figures were asked for. */
    @Volatile var asked = 0; private set

    fun start() {
        // The same number each time if it is free, so that a bookmark goes on working.
        runCatching { socket.bind(InetSocketAddress(address, PORT), 8) }.onFailure { socket.bind(InetSocketAddress(address, 0), 8) }
        Thread({ while (!socket.isClosed) { val s = runCatching { socket.accept() }.getOrNull() ?: continue; hands.execute { runCatching { s.use(::answer) } } } }, "desktop").apply { isDaemon = true }.start()
    }

    fun stop() { runCatching { socket.close() }; hands.shutdownNow() }

    private fun answer(s: Socket) {
        s.soTimeout = 5_000
        val head = readHead(s) ?: return
        val (method, path) = head.first().split(' ').let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        val host = head.firstOrNull { it.startsWith("host:", true) }?.substringAfter(':')?.trim()
        when {
            // Another name for this address would let a page from the internet ask in its own name.
            host != "${address.hostAddress}:$port" || method != "GET" -> send(s, 403, "text/plain", ByteArray(0))
            path == "/" -> send(s, 200, "text/html; charset=utf-8", page)
            path == "/data" -> { asked++; send(s, 200, "application/octet-stream", salt + seal(key, figures())) }
            else -> send(s, 404, "text/plain", ByteArray(0))
        }
    }

    private fun readHead(s: Socket): List<String>? {
        val b = StringBuilder(); val i = s.getInputStream()
        while (b.length < 8_192) { val c = i.read(); if (c < 0) return null; b.append(c.toChar()); if (b.endsWith("\r\n\r\n")) return b.lines() }
        return null
    }

    private fun send(s: Socket, status: Int, type: String, body: ByteArray) = s.getOutputStream().run {
        write(("HTTP/1.1 $status ${if (status == 200) "OK" else "No"}\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n" +
            "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'\r\nConnection: close\r\n\r\n").toByteArray())
        write(body); flush()
    }

    companion object {
        private const val PORT = 8_377
        const val LENGTH = 10
        const val ROUNDS = 50_000
        /** Without the letters and figures that look alike. */
        private const val LETTERS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

        fun stretch(code: String, salt: ByteArray): ByteArray { val d = MessageDigest.getInstance("SHA-256"); var k = d.digest(salt + code.toByteArray()); repeat(ROUNDS - 1) { k = d.digest(k) }; return k }
        /** Nonce, text and seal in one piece. */
        fun seal(key: ByteArray, text: ByteArray): ByteArray = ChaCha20Poly1305(key).encrypt(text, ByteArray(0))

        /** The address of this phone in its Wi-Fi or its own hotspot, or null when there is none. */
        fun home(): InetAddress? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint && NAMES.any(it.name::startsWith) }
                .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        }.getOrNull()
        private val NAMES = listOf("wlan", "ap", "swlan", "eth", "softap")
    }
}
