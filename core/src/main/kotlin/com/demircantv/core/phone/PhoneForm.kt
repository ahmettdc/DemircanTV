package com.demircantv.core.phone

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/** What the phone sent: the server (or a whole M3U address), the user name and the password. */
data class PhoneLogin(val server: String, val user: String, val pass: String)

/**
 * The Xtream login typed on a phone instead of the TV's on-screen keyboard. The TV shows a QR of
 * [url]; the phone opens a small form served here, on the home network only. The address carries a
 * random one-time key: any other path gets nothing. Nothing is stored or logged; [close] stops it.
 * The form travels unencrypted inside the home network (plain http, as a TV cannot have a certificate).
 */
class PhoneForm(
    private val onLogin: (PhoneLogin) -> Unit,
    /** The key in the address; random unless a test gives one. */
    val key: String = randomKey(),
) : Closeable {
    private var socket: ServerSocket? = null

    /** The address for the QR, or null when the device has no home-network address. */
    var url: String? = null
        private set

    /** Starts listening on [address] (the device's home-network address by default); returns [url]. */
    fun start(address: InetAddress? = lanAddress()): String? {
        if (address == null) return null
        val server = ServerSocket()
        server.bind(InetSocketAddress(address, 0), 8)
        socket = server
        val host = address.hostAddress
        url = "http://$host:${server.localPort}/$key"
        thread(isDaemon = true, name = "phone-form") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { client.use(::serve) }
            }
        }
        return url
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun serve(client: Socket) {
        client.soTimeout = 10_000
        val input = BufferedInputStream(client.getInputStream())
        val request = readRequest(input)
        val (status, page) = respond(request)
        val body = page.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        client.getOutputStream().run {
            write(head.toByteArray(Charsets.US_ASCII))
            write(body)
            flush()
        }
    }

    /** The answer to one request: a status line and a page. */
    internal fun respond(request: Request?): Pair<String, String> {
        if (request == null) return "400 Bad Request" to page("İstek okunamadı.")
        if (request.path.substringBefore('?') != "/$key") return "404 Not Found" to page("Bu adres geçerli değil. TV'deki QR kodunu yeniden okut.")
        return when (request.method) {
            "GET" -> "200 OK" to FORM
            "POST" -> {
                val fields = parseForm(request.body)
                val login = PhoneLogin(fields["server"].orEmpty().trim(), fields["user"].orEmpty().trim(), fields["pass"].orEmpty())
                if (login.server.isEmpty()) {
                    "400 Bad Request" to page("Sunucu adresi boş. Geri dönüp yeniden dene.")
                } else {
                    onLogin(login)
                    "200 OK" to page("Gönderildi ✓ TV'ye bak: bilgiler forma yazıldı. \"Kaydet ve yükle\"ye TV'den bas.")
                }
            }
            else -> "405 Method Not Allowed" to page("Desteklenmiyor.")
        }
    }

    internal data class Request(val method: String, val path: String, val body: String)

    companion object {
        /** A form bigger than this is not a login. */
        private const val MAX_BODY = 8_192

        fun randomKey(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

        /** The device's address on the home network (Wi-Fi or cable): a private IPv4 address. */
        fun lanAddress(): InetAddress? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        }.getOrNull()

        internal fun readRequest(input: InputStream): Request? {
            val line = readLine(input) ?: return null
            val parts = line.split(' ')
            if (parts.size < 2) return null
            var length = 0
            while (true) {
                val header = readLine(input) ?: return null
                if (header.isEmpty()) break
                val name = header.substringBefore(':').trim()
                if (name.equals("Content-Length", ignoreCase = true)) length = header.substringAfter(':').trim().toIntOrNull() ?: return null
            }
            if (length !in 0..MAX_BODY) return null
            val body = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(body, read, length - read)
                if (n < 0) return null
                read += n
            }
            return Request(parts[0], parts[1], String(body, Charsets.UTF_8))
        }

        private fun readLine(input: InputStream): String? {
            val out = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) return if (out.isEmpty()) null else out.toString()
                if (c == '\n'.code) return out.toString().removeSuffix("\r")
                if (out.length > 4_096) return null
                out.append(c.toChar())
            }
        }

        internal fun parseForm(body: String): Map<String, String> = body.split('&').filter { it.isNotEmpty() }.associate { pair ->
            val name = URLDecoder.decode(pair.substringBefore('='), Charsets.UTF_8)
            val value = URLDecoder.decode(pair.substringAfter('=', ""), Charsets.UTF_8)
            name to value
        }

        private fun page(message: String) = shell("<p>$message</p>")

        private fun shell(content: String) = """
            <!DOCTYPE html><html lang="tr"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1"><title>DemircanTV</title>
            <style>body{font-family:system-ui,sans-serif;background:#111418;color:#eee;margin:0;padding:24px;max-width:480px}
            h1{font-size:22px}label{display:block;margin:16px 0 6px;color:#aab}input{width:100%;box-sizing:border-box;padding:14px;
            font-size:17px;border-radius:10px;border:1px solid #333;background:#1c2026;color:#fff}
            button{margin-top:22px;width:100%;padding:15px;font-size:17px;font-weight:700;border:0;border-radius:12px;background:#ff6a3d;color:#111}
            p{line-height:1.5}small{color:#889}</style></head><body><h1>DemircanTV · Xtream girişi</h1>$content</body></html>
        """.trimIndent()

        /** No address in the action: the form posts back to the same secret path. */
        private val FORM = shell(
            """
            <form method="post" autocomplete="off">
            <label for="server">Sunucu adresi (ya da M3U bağlantısının tamamı)</label>
            <input id="server" name="server" inputmode="url" autocapitalize="off" required>
            <label for="user">Kullanıcı adı</label>
            <input id="user" name="user" autocapitalize="off" autocorrect="off">
            <label for="pass">Şifre</label>
            <input id="pass" name="pass" type="password">
            <button type="submit">TV'ye gönder</button>
            </form>
            <p><small>Bilgiler yalnız ev ağında, doğrudan TV'ye gider; TV'de "Kaydet ve yükle"ye basana kadar kaydedilmez.</small></p>
            """.trimIndent(),
        )
    }
}
