package app.mizan.budget.family

import android.util.Base64
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom

/** A small client for RFC 6455: text messages both ways, over a socket that [connect] opens. Reading blocks, so it needs a thread of its own. */
class WebSocket(private val socket: Socket, address: URI) : AutoCloseable {
    private val input: InputStream = BufferedInputStream(socket.getInputStream())
    private val output: OutputStream = socket.getOutputStream()
    private val random = SecureRandom()

    init {
        val key = Base64.encodeToString(ByteArray(16).also(random::nextBytes), Base64.NO_WRAP)
        val path = address.rawPath.ifEmpty { "/" } + (address.rawQuery?.let { "?$it" } ?: "")
        val host = address.host + if (address.port > 0) ":${address.port}" else ""
        output.write("GET $path HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n".toByteArray())
        output.flush()
        val status = line()
        val headers = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val expected = Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key + MAGIC).toByteArray()), Base64.NO_WRAP)
        if (" 101" !in status || headers["sec-websocket-accept"] != expected) throw IOException("no socket: $status")
    }

    private fun line(): String { val b = StringBuilder(); while (true) { val c = byte(); if (c == '\n'.code) return b.toString().trimEnd('\r'); b.append(c.toChar()); if (b.length > 8_192) throw IOException("header too long") } }
    private fun byte(): Int = input.read().also { if (it < 0) throw EOFException() }

    fun send(text: String) = frame(TEXT, text.toByteArray())

    @Synchronized
    private fun frame(kind: Int, data: ByteArray) {
        val head = ArrayList<Byte>()
        head += (0x80 or kind).toByte()
        when {
            data.size < 126 -> head += (0x80 or data.size).toByte()
            data.size < 65_536 -> { head += (0x80 or 126).toByte(); head += (data.size shr 8).toByte(); head += data.size.toByte() }
            else -> { head += (0x80 or 127).toByte(); for (i in 7 downTo 0) head += (data.size.toLong() shr (8 * i)).toByte() }
        }
        val mask = ByteArray(4).also(random::nextBytes)
        output.write(head.toByteArray() + mask + ByteArray(data.size) { (data[it].toInt() xor mask[it % 4].toInt()).toByte() })
        output.flush()
    }

    /** The next message, or null when the other side said goodbye. */
    fun read(): String? {
        val all = java.io.ByteArrayOutputStream()
        while (true) {
            val first = byte(); val second = byte()
            var size = (second and 127).toLong()
            if (size == 126L) size = (byte().toLong() shl 8) or byte().toLong() else if (size == 127L) { size = 0; repeat(8) { size = (size shl 8) or byte().toLong() } }
            if (size > LARGEST - all.size()) throw IOException("message too long")
            val mask = if (second and 128 != 0) ByteArray(4) { byte().toByte() } else null
            val data = ByteArray(size.toInt()); var at = 0
            while (at < data.size) { val n = input.read(data, at, data.size - at); if (n < 0) throw EOFException(); at += n }
            if (mask != null) for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
            when (first and 15) {
                0, TEXT, 2 -> { all.write(data); if (first and 128 != 0) return all.toByteArray().decodeToString() }
                CLOSE -> return null
                PING -> frame(PONG, data)
            }
        }
    }

    override fun close() { runCatching { frame(CLOSE, ByteArray(0)) }; runCatching { socket.close() } }

    private companion object { const val MAGIC = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"; const val TEXT = 1; const val CLOSE = 8; const val PING = 9; const val PONG = 10; const val LARGEST = 4_000_000L }
}
