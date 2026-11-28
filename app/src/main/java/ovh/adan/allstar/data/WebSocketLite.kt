package ovh.adan.allstar.data

import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket

/**
 * Minimal WebSocket client (RFC 6455), enough to read Allmon3's status stream: text messages in,
 * answers pings, no extensions. Works on every Android version (no OkHttp), and over wss:// it uses
 * the same TLS set-up as the rest of the app (HttpsURLConnection's default socket factory).
 * [run] blocks until the connection closes or fails; [close] ends it from another thread.
 */
class WebSocketLite(private val url: String, private val userAgent: String) {
    @Volatile private var sock: Socket? = null
    private val rnd = SecureRandom()

    fun run(onText: (String) -> Unit) {
        val u = URI(url)
        val tls = u.scheme.equals("wss", true)
        val port = if (u.port > 0) u.port else if (tls) 443 else 80
        val raw = Socket().apply { connect(InetSocketAddress(u.host, port), 5000); soTimeout = 30_000 }
        val s = if (tls) (HttpsURLConnection.getDefaultSSLSocketFactory().createSocket(raw, u.host, port, true) as SSLSocket)
            .also { it.startHandshake() } else raw
        sock = s
        try {
            val out = s.getOutputStream()
            val key = base64(ByteArray(16).also { rnd.nextBytes(it) })
            val path = (u.rawPath.ifEmpty { "/" }) + (u.rawQuery?.let { "?$it" } ?: "")
            out.write(("GET $path HTTP/1.1\r\nHost: ${u.host}${if (u.port > 0) ":${u.port}" else ""}\r\n" +
                "Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\n" +
                "Sec-WebSocket-Version: 13\r\nUser-Agent: $userAgent\r\n\r\n").toByteArray())
            out.flush()
            val inp = DataInputStream(s.getInputStream().buffered())
            val status = readLine(inp)
            if (!status.contains(" 101")) throw IOException("WebSocket: $status")
            while (readLine(inp).isNotEmpty()) { }   // headers
            val msg = java.io.ByteArrayOutputStream()
            while (true) {
                val b0 = inp.readUnsignedByte(); val b1 = inp.readUnsignedByte()
                var len = (b1 and 0x7F).toLong()
                if (len == 126L) len = inp.readUnsignedShort().toLong() else if (len == 127L) len = inp.readLong()
                if (len > 4_000_000) throw IOException("WebSocket: frame too big")
                val mask = if (b1 and 0x80 != 0) ByteArray(4).also { inp.readFully(it) } else null
                val data = ByteArray(len.toInt()).also { inp.readFully(it) }
                mask?.let { m -> for (i in data.indices) data[i] = (data[i].toInt() xor m[i % 4].toInt()).toByte() }
                when (b0 and 0x0F) {
                    0, 1 -> { msg.write(data); if (b0 and 0x80 != 0) { onText(msg.toString("UTF-8")); msg.reset() } }
                    2 -> if (b0 and 0x80 != 0) msg.reset()
                    8 -> { runCatching { send(out, 8, ByteArray(0)) }; return }
                    9 -> send(out, 10, data)
                }
            }
        } finally { close() }
    }

    fun close() { runCatching { sock?.close() }; sock = null }

    /** Client frames must be masked. */
    private fun send(out: OutputStream, opcode: Int, data: ByteArray) = synchronized(this) {
        val m = ByteArray(4).also { rnd.nextBytes(it) }
        val f = java.io.ByteArrayOutputStream()
        f.write(0x80 or opcode)
        if (data.size < 126) f.write(0x80 or data.size) else { f.write(0x80 or 126); f.write(data.size shr 8); f.write(data.size and 0xFF) }
        f.write(m)
        for (i in data.indices) f.write(data[i].toInt() xor m[i % 4].toInt())
        out.write(f.toByteArray()); out.flush()
    }

    private fun base64(b: ByteArray): String {
        val a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder()
        var i = 0
        while (i < b.size) {
            val n = (b[i].toInt() and 0xFF shl 16) or ((if (i + 1 < b.size) b[i + 1].toInt() and 0xFF else 0) shl 8) or
                (if (i + 2 < b.size) b[i + 2].toInt() and 0xFF else 0)
            sb.append(a[n shr 18 and 63]).append(a[n shr 12 and 63])
            sb.append(if (i + 1 < b.size) a[n shr 6 and 63] else '=').append(if (i + 2 < b.size) a[n and 63] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun readLine(inp: DataInputStream): String {
        val sb = StringBuilder()
        while (true) {
            val c = inp.read()
            if (c < 0) throw IOException("WebSocket: closed during handshake")
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) throw IOException("WebSocket: bad handshake")
            sb.append(c.toChar())
        }
    }
}
