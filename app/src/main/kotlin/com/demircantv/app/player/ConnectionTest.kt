package com.demircantv.app.player

import android.os.Build
import com.demircantv.app.BuildConfig
import com.demircantv.app.data.CookieGateInterceptor
import com.demircantv.app.data.MemoryCookieJar
import com.demircantv.core.util.AccessBlock
import com.demircantv.core.util.CookieChallenge
import com.demircantv.core.util.Redact
import com.demircantv.core.util.StreamSniffer
import com.demircantv.core.util.StreamSniffer.Kind
import com.demircantv.core.util.XtreamUrls
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import org.json.JSONObject

/** Many providers only serve players they know; VLC is the one almost all of them accept. */
const val VLC_USER_AGENT = "VLC/3.0.21 LibVLC/3.0.21"

/**
 * A few spaced-out requests from this device that show what the provider does with them: the
 * account's connection count, whether the firewall's cookie page comes, and whether video bytes
 * follow. The report never contains the account name or password, only hosts and sizes, so it can
 * be copied and shared.
 */
class ConnectionTest(private val appAgent: String) {

    private val recorder = Recorder()

    private fun client(jar: CookieJar, gate: Boolean): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .cookieJar(jar)
        .apply { if (gate) addInterceptor(CookieGateInterceptor(jar)) }
        .addNetworkInterceptor(recorder)
        .build()

    // Own clients and cookies, not the app's shared ones: the test starts from a clean state, like a
    // first visit, and leaves the player's cookies alone.
    private val raw = client(CookieJar.NO_COOKIES, gate = false)
    private val jar = MemoryCookieJar()
    private val gated = client(jar, gate = true)

    /** The request on the wire: "Durdur" cancels it, or a read that hangs would go on after the dialog closed. */
    @Volatile private var current: Call? = null

    private fun call(client: OkHttpClient, request: Request): Call = client.newCall(request).also { current = it }

    suspend fun run(url: String, title: String, out: (String) -> Unit) = coroutineScope {
        val stopper = launch {
            try {
                awaitCancellation()
            } finally {
                current?.cancel()
            }
        }
        try {
            test(url, title, out)
        } finally {
            stopper.cancel()
        }
    }

    private suspend fun test(url: String, title: String, out: (String) -> Unit) = withContext(Dispatchers.IO) {
        fun say(line: String) = out(Redact.text(XtreamUrls.mask(line, url)))

        say("DemircanTV ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · ${Build.MODEL}")
        say("Kanal: $title · ${url.toHttpUrlOrNull()?.let { "${it.host}:${it.port}" } ?: "adres okunamadı"}")
        val parts = XtreamUrls.parse(url)
        val vlc = VLC_USER_AGENT

        var server: String? = null
        if (parts != null) {
            say("")
            server = account(parts, "1) Hesap", ::say)
            pause()
        }

        say("")
        say(fetch(raw, url, appAgent, "2) Listedeki adres · çerezsiz · uygulama kimliği"))
        pause()
        say(fetch(gated, url, appAgent, "3) Listedeki adres · çerez kapısı geçilerek · uygulama kimliği"))
        pause()
        say(fetch(gated, url, vlc, "4) Listedeki adres · çerez kapısı geçilerek · VLC kimliği"))

        if (parts != null) {
            pause()
            val hls = "${parts.base}/live/${parts.user}/${parts.pass}/${parts.id}.m3u8"
            say(fetch(gated, hls, vlc, "5) /live .m3u8 · çerez kapısı geçilerek · VLC kimliği"))
            if (server != null && server != parts.base) {
                pause()
                val ts = "$server/live/${parts.user}/${parts.pass}/${parts.id}.ts"
                say(fetch(gated, ts, vlc, "6) Hesabın bildirdiği sunucu, /live .ts · VLC kimliği"))
            }
            pause()
            say("")
            account(parts, "7) Hesap (test sonunda)", ::say)
        }
        say("")
        recorder.blockNotice?.let { say("Sonuç: ${AccessBlock.message(it)}") }
        say("Bitti.")
    }

    /** Spaces requests out, like the player does; also where a closed test stops. */
    private suspend fun pause() = delay(GAP_MS)

    /** player_api.php: status, connections in use, expiry and the server the panel streams from. */
    private fun account(parts: XtreamUrls.Parts, label: String, say: (String) -> Unit): String? {
        val api = "${parts.base}/player_api.php?username=${enc(parts.user)}&password=${enc(parts.pass)}"
        recorder.take()
        val body = try {
            call(gated, Request.Builder().url(api).header("User-Agent", appAgent).build()).execute().use { r ->
                if (!r.isSuccessful) {
                    say("$label: HTTP ${r.code}")
                    return null
                }
                r.body.source().let { source ->
                    val buffer = Buffer()
                    while (buffer.size < 256 * 1024 && source.read(buffer, 16384) != -1L) {
                        // keep reading
                    }
                    buffer.readUtf8()
                }
            }
        } catch (e: IOException) {
            say("$label: ${failure(e)}")
            return null
        }
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            val head = body.encodeToByteArray().copyOf(minOf(body.length, 4096))
            say("$label: JSON yerine ${what(head, null)}")
            recorder.take().forEach { say("   $it") }
            return null
        }
        recorder.take()
        val user = json.optJSONObject("user_info")
        val info = json.optJSONObject("server_info")
        if (user == null) {
            say("$label: hesap bilgisi yok (giriş reddedildi?)")
            return null
        }
        val expiry = user.optString("exp_date").toLongOrNull()?.let { SimpleDateFormat("dd.MM.yyyy", Locale.ROOT).format(Date(it * 1000)) } ?: "süresiz"
        val formats = user.optJSONArray("allowed_output_formats")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } } ?: "?"
        say(
            "$label: ${user.optString("status", "?")} · bağlantı ${user.optString("active_cons", "?")}/${user.optString("max_connections", "?")} kullanımda" +
                " · bitiş $expiry · deneme: ${if (user.optString("is_trial") == "1") "evet" else "hayır"} · biçimler: $formats",
        )
        if (info == null) return null
        val protocol = info.optString("server_protocol", "http").ifEmpty { "http" }
        val host = info.optString("url").ifEmpty { return null }
        val port = if (protocol == "https") info.optString("https_port") else info.optString("port")
        val server = "$protocol://$host" + (port.takeIf { it.isNotEmpty() && it != "80" && it != "443" }?.let { ":$it" } ?: "")
        val same = server.equals(parts.base, ignoreCase = true)
        say("   Yayın sunucusu: $server · saat dilimi ${info.optString("timezone", "?")} · listedeki sunucuyla ${if (same) "aynı" else "FARKLI"}")
        return server
    }

    /** One request: every exchange on the wire, then what the body was. */
    private fun fetch(client: OkHttpClient, url: String, agent: String, label: String): String {
        recorder.take()
        val started = System.nanoTime()
        val result = try {
            call(client, Request.Builder().url(url).header("User-Agent", agent).build()).execute().use { read(it, started) }
        } catch (e: IOException) {
            "${failure(e)} (${seconds(started)})"
        } catch (e: IllegalArgumentException) {
            "adres geçersiz: ${e.message?.take(40)}"
        }
        val wire = recorder.take()
        return buildString {
            append(label)
            wire.forEach { append("\n   ").append(it) }
            append("\n   → ").append(result)
        }
    }

    /** Reads up to 256 KB or [READ_MS] of the body and says how much came, how fast, and what it is. */
    private fun read(response: Response, started: Long): String {
        if (!response.isSuccessful) return "HTTP ${response.code}"
        val source = response.body.source()
        val buffer = Buffer()
        var firstByte = -1L
        var end = "akış sürüyor"
        val deadline = started + READ_MS * 1_000_000
        while (buffer.size < 256 * 1024) {
            if (System.nanoTime() > deadline) break
            val n = try {
                source.read(buffer, 16384)
            } catch (_: SocketTimeoutException) {
                end = "veri durdu"
                break
            }
            if (n == -1L) {
                end = "bağlantı kapandı"
                break
            }
            if (firstByte < 0) firstByte = (System.nanoTime() - started) / 1_000_000
        }
        val total = buffer.size
        val head = buffer.readByteArray(minOf(total, 4096L))
        val first = if (firstByte < 0) "ilk bayt gelmedi" else "ilk bayt ${firstByte} ms"
        return "${size(total)} geldi (${seconds(started)}) · $first · $end · ${what(head, response.header("Content-Type"))}"
    }

    private fun what(head: ByteArray, type: String?): String = when (StreamSniffer.sniff(head, type)) {
        Kind.HLS -> "HLS listesi: " + hlsSummary(head.decodeToString())
        Kind.DASH -> "DASH"
        Kind.MPEG_TS -> "TS görüntü verisi"
        Kind.PAGE -> if (CookieChallenge.looksLike(head)) {
            val names = CookieChallenge.cookies(head).map { it.first }
            "çerez kapısı sayfası (çerez: ${names.joinToString().ifEmpty { "okunamadı" }})"
        } else {
            "sayfa: “${StreamSniffer.title(head) ?: StreamSniffer.snippet(head) ?: StreamSniffer.rawStart(head) ?: "?"}”"
        }
        Kind.EMPTY -> "boş"
        Kind.UNKNOWN -> "tanınmayan veri (${StreamSniffer.hex(head)})"
    }

    private fun hlsSummary(text: String): String {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val variants = lines.count { it.startsWith("#EXT-X-STREAM-INF") }
        val segments = lines.count { it.startsWith("#EXTINF") }
        val firstUri = lines.firstOrNull { !it.startsWith("#") }
        val where = when {
            firstUri == null -> "adres yok"
            firstUri.startsWith("http") -> "adresler ${firstUri.toHttpUrlOrNull()?.host ?: "?"} üzerinde"
            else -> "göreli adresler (.${firstUri.substringBefore('?').substringAfterLast('.', "?")})"
        }
        return if (variants > 0) "$variants kalite seçeneği, $where" else "$segments parça, $where"
    }

    private fun failure(e: IOException): String = when (e) {
        is SocketTimeoutException -> "yanıt gelmedi (zaman aşımı)"
        else -> "bağlantı hatası: ${e.javaClass.simpleName}" + (e.message?.let { " ${it.take(60)}" } ?: "")
    }

    private fun size(bytes: Long): String = when {
        bytes < 1024 -> "$bytes bayt"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.forLanguageTag("tr"), "%.1f MB", bytes / 1048576.0)
    }

    private fun seconds(started: Long): String =
        String.format(Locale.forLanguageTag("tr"), "%.1f sn", (System.nanoTime() - started) / 1e9)

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** Writes one line per exchange on the wire: code, type, length, redirect, cookies, server, time. */
    private class Recorder : Interceptor {
        private val lines = Collections.synchronizedList(mutableListOf<String>())
        @Volatile var blockNotice: String? = null

        fun take(): List<String> = synchronized(lines) { lines.toList().also { lines.clear() } }

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val started = System.nanoTime()
            val response = chain.proceed(request)
            val type = response.header("Content-Type")?.substringBefore(';')?.trim() ?: "türü yok"
            val length = response.header("Content-Length")?.let { "$it bayt" } ?: "uzunluk yok"
            val target = response.header("Location")?.let { request.url.resolve(it)?.host }
            if (AccessBlock.isNotice(target)) blockNotice = target
            val moved = response.header("Location")?.let { " → ${target ?: "?"}" + if (AccessBlock.isNotice(target)) " (erişim engeli bildirimi)" else "" } ?: ""
            val cookies = response.headers("Set-Cookie").map { it.substringBefore('=') }
                .takeIf { it.isNotEmpty() }?.let { " · çerez yazdı: ${it.joinToString()}" } ?: ""
            val sent = if (request.header("Cookie") != null) " · çerezle istendi" else ""
            val server = response.header("Server")?.let { " · sunucu: ${it.take(30)}" } ?: ""
            lines += "${request.url.host}: HTTP ${response.code} · $type · $length$moved$cookies$sent$server · ${(System.nanoTime() - started) / 1_000_000} ms"
            return response
        }
    }

    private companion object {
        const val GAP_MS = 2_500L
        const val READ_MS = 8_000L
    }
}
