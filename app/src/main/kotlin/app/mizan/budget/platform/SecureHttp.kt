package app.mizan.budget.platform

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * The only way this app talks to the network: HTTPS with TLS 1.3 and nothing older.
 * Android 9 and below have no TLS 1.3, so the optional online features stay off there.
 */
object SecureHttp {
    /** [text] is what the service answered, only used to choose the right sentence. */
    class HttpException(val code: Int, val text: String = "") : IOException("HTTP $code")

    private val factory: SSLSocketFactory by lazy {
        val context = SSLContext.getInstance("TLSv1.3")
        context.init(null, null, null)
        Tls13Only(context.socketFactory)
    }

    fun <T> get(url: String, headers: Map<String, String> = emptyMap(), read: (InputStream) -> T): T = request("GET", url, headers, null, read)

    fun <T> request(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ((OutputStream) -> Unit)? = null, read: (InputStream) -> T): T {
        val connection = open(url, headers)
        try {
            connection.requestMethod = method
            if (body != null) {
                connection.doOutput = true
                connection.setChunkedStreamingMode(0)
                connection.outputStream.use(body)
            }
            val code = connection.responseCode
            if (code !in 200..299) throw HttpException(code, runCatching { connection.errorStream?.use { s -> ByteArray(4_096).let { b -> String(b, 0, maxOf(0, s.read(b))) } } }.getOrNull().orEmpty())
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    fun open(url: String, headers: Map<String, String> = emptyMap()): HttpsURLConnection {
        val connection = URL(url).openConnection() as? HttpsURLConnection ?: throw IOException("Only HTTPS is allowed")
        connection.sslSocketFactory = factory
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        return connection
    }

    /** A bare connection with the same rules, for messages that the server sends by itself. */
    fun socket(host: String, port: Int = 443): Socket {
        val s = factory.createSocket() as SSLSocket
        try {
            s.connect(java.net.InetSocketAddress(host, port), 15_000)
            // Without this Android checks the certificate but not whose it is.
            s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS"; serverNames = listOf(javax.net.ssl.SNIHostName(host)) }
            s.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) throw IOException("wrong host")
            return s
        } catch (e: Exception) { s.close(); throw e }
    }

    private class Tls13Only(private val inner: SSLSocketFactory) : SSLSocketFactory() {
        private fun Socket.strict(): Socket = apply { (this as SSLSocket).enabledProtocols = arrayOf("TLSv1.3") }
        override fun getDefaultCipherSuites(): Array<String> = inner.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = inner.supportedCipherSuites
        override fun createSocket(): Socket = inner.createSocket().strict()
        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket = inner.createSocket(s, host, port, autoClose).strict()
        override fun createSocket(host: String, port: Int): Socket = inner.createSocket(host, port).strict()
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = inner.createSocket(host, port, localHost, localPort).strict()
        override fun createSocket(host: InetAddress, port: Int): Socket = inner.createSocket(host, port).strict()
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = inner.createSocket(address, port, localAddress, localPort).strict()
    }
}
