package com.demircantv.app.data

import android.util.JsonReader
import android.util.JsonToken
import com.demircantv.core.classify.EpisodeParser
import com.demircantv.core.library.Episode
import com.demircantv.core.library.Series
import com.demircantv.core.epg.Catchup
import com.demircantv.core.m3u.M3uEntry
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import com.demircantv.core.util.XtreamUrls
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** An Xtream Codes account: the panel's address and the login. Stored encrypted as [apiUrl]. */
data class XtreamAccount(val server: String, val user: String, val pass: String) {

    private val base: HttpUrl get() = server.toHttpUrl()

    val apiUrl: String
        get() = base.newBuilder().addPathSegment("player_api.php")
            .addQueryParameter("username", user).addQueryParameter("password", pass).build().toString()

    fun action(name: String, vararg extra: Pair<String, String>): String =
        apiUrl.toHttpUrl().newBuilder().addQueryParameter("action", name)
            .apply { extra.forEach { addQueryParameter(it.first, it.second) } }.build().toString()

    /** kind is live, movie or series. */
    fun streamUrl(kind: String, id: String, extension: String): String =
        base.newBuilder().addPathSegment(kind).addPathSegment(user).addPathSegment(pass)
            .addPathSegment("$id.$extension").build().toString()

    val epgUrl: String
        get() = base.newBuilder().addPathSegment("xmltv.php")
            .addQueryParameter("username", user).addQueryParameter("password", pass).build().toString()

    /** What the user typed in the server field, with the login if the address carried one. */
    data class Input(val server: String, val user: String?, val pass: String?)

    companion object {
        fun fromApiUrl(url: String): XtreamAccount? {
            val u = url.toHttpUrlOrNull() ?: return null
            val user = u.queryParameter("username") ?: return null
            val pass = u.queryParameter("password") ?: return null
            return XtreamAccount(serverOf(u), user, pass)
        }

        /**
         * Accepts "host:8080", "http://host:8080/", or a whole get.php / player_api.php / stream
         * address, and keeps only the panel address (plus the login, when the address had it).
         */
        fun parseInput(text: String): Input? {
            val t = text.trim()
            if (t.isEmpty() || t.any { it.isWhitespace() }) return null
            val withScheme = if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "http://$t"
            val u = withScheme.toHttpUrlOrNull() ?: return null
            if (u.host.isBlank() || !u.host.contains('.') && u.host != "localhost") return null
            val path = XtreamUrls.parse(withScheme)
            return Input(
                serverOf(u),
                u.queryParameter("username") ?: path?.user,
                u.queryParameter("password") ?: path?.pass,
            )
        }

        private fun serverOf(u: HttpUrl): String =
            HttpUrl.Builder().scheme(u.scheme).host(u.host).port(u.port).build().toString().trimEnd('/')
    }
}

/** What player_api.php says about the account. */
data class XtreamInfo(
    val status: String,
    /** Seconds since 1970; null when the account does not expire. */
    val expiry: Long?,
    val maxConnections: Int?,
    val activeConnections: Int?,
    val formats: List<String>,
    val trial: Boolean,
    /** The server's time zone (server_info.timezone): archive addresses carry its local time. */
    val timezone: String? = null,
) {
    /** HLS when the account allows it: Media3 plays it more reliably than one long TS connection. */
    val liveExtension: String
        get() = when {
            "m3u8" in formats -> "m3u8"
            "ts" in formats || formats.isEmpty() -> "ts"
            else -> formats.first()
        }
}

class XtreamAuthException(message: String) : IOException(message)

/** Talks to an Xtream Codes panel. Never logs addresses: they carry the login. */
class XtreamApi(private val http: OkHttpClient, private val userAgent: String) {

    fun login(account: XtreamAccount): XtreamInfo {
        val text = text(account.apiUrl)
        val json = try {
            JSONObject(text)
        } catch (_: JSONException) {
            if (text.isBlank() || text.trim() == "[]") throw XtreamAuthException(WRONG_LOGIN)
            throw IOException("Bu adres Xtream panelinin yanıtını vermedi. Sunucu adresini kontrol et.")
        }
        val user = json.optJSONObject("user_info") ?: throw XtreamAuthException(WRONG_LOGIN)
        if (user.optInt("auth", 1) == 0) throw XtreamAuthException(WRONG_LOGIN)
        val status = user.optString("status")
        if (status.isNotEmpty() && !status.equals("Active", ignoreCase = true)) {
            throw XtreamAuthException("Hesap etkin değil (durum: $status).")
        }
        val formats = user.optJSONArray("allowed_output_formats")
            ?.let { a -> (0 until a.length()).map { a.optString(it).lowercase() }.filter { it.isNotEmpty() } }
            .orEmpty()
        return XtreamInfo(
            status = status.ifEmpty { "Active" },
            expiry = user.optString("exp_date").toLongOrNull(),
            maxConnections = user.optString("max_connections").toIntOrNull(),
            activeConnections = user.optString("active_cons").toIntOrNull(),
            formats = formats,
            trial = user.optString("is_trial") == "1",
            timezone = json.optJSONObject("server_info")?.optString("timezone")?.trim()?.takeIf { it.isNotEmpty() && runCatching { java.time.ZoneId.of(it) }.isSuccess },
        )
    }

    /** Saves an API answer to [target]; [onBytes] gets the running total. */
    fun download(url: String, target: File, onBytes: (Long) -> Unit) {
        http.newCall(request(url)).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            response.body.byteStream().use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var reported = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (done - reported >= 256 * 1024) {
                            reported = done
                            onBytes(done)
                        }
                    }
                    onBytes(done)
                }
            }
        }
    }

    fun text(url: String): String = http.newCall(request(url)).execute().use { response ->
        if (!response.isSuccessful) throw HttpStatusException(response.code)
        response.body.string()
    }

    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", userAgent).build()

    private companion object {
        const val WRONG_LOGIN = "Kullanıcı adı veya şifre yanlış."
    }
}

/** Turns the panel's JSON answers into the shared core's entries and series. */
object XtreamParser {

    /**
     * True when the panel's answer is a JSON list. Panels answer an error or an expired session
     * with an object or a page, which must not pass as an empty list.
     */
    fun isList(file: File): Boolean {
        if (!file.isFile) return false
        file.bufferedReader().use { reader ->
            while (true) {
                val c = reader.read()
                if (c < 0) return false
                if (c == 0xFEFF || Character.isWhitespace(c)) continue
                return c == '['.code
            }
        }
    }

    /** True when the saved answer is a JSON list with something in it. */
    fun hasItems(file: File): Boolean {
        if (!file.isFile) return false
        file.bufferedReader().use { reader ->
            var open = false
            while (true) {
                val c = reader.read()
                if (c < 0) return false
                if (c == 0xFEFF || Character.isWhitespace(c)) continue
                if (open) return c != ']'.code
                if (c != '['.code) return false
                open = true
            }
        }
    }

    /** [{category_id, category_name}] → id to name. */
    fun categories(file: File): Map<String, String> {
        val out = HashMap<String, String>()
        objects(file) { o ->
            val id = o["category_id"] ?: return@objects
            out[id] = o["category_name"]?.trim().orEmpty().ifEmpty { "Diğer" }
        }
        return out
    }

    fun live(file: File, categories: Map<String, String>, account: XtreamAccount, extension: String, timezone: String? = null): List<M3uEntry> {
        val out = ArrayList<M3uEntry>()
        objects(file) { o ->
            val id = o["stream_id"] ?: return@objects
            val name = o["name"]?.trim()?.ifEmpty { null } ?: return@objects
            // tv_archive: the panel keeps the channel's past days (its "timeshift").
            val archive = if (o["tv_archive"] == "1") {
                buildMap {
                    put("catchup", "xc")
                    o["tv_archive_duration"]?.toIntOrNull()?.takeIf { it > 0 }?.let { put("catchup-days", it.toString()) }
                    timezone?.let { put(Catchup.ZONE_ATTRIBUTE, it) }
                }
            } else {
                emptyMap()
            }
            out += entry(name, account.streamUrl("live", id, extension), "live", group(o, categories), o["stream_icon"], o["epg_channel_id"], archive)
        }
        return out
    }

    fun movies(file: File, categories: Map<String, String>, account: XtreamAccount): List<M3uEntry> {
        val out = ArrayList<M3uEntry>()
        objects(file) { o ->
            val id = o["stream_id"] ?: return@objects
            val name = o["name"]?.trim()?.ifEmpty { null } ?: return@objects
            val extension = o["container_extension"]?.trim()?.ifEmpty { null } ?: "mp4"
            out += entry(name, account.streamUrl("movie", id, extension), "movie", group(o, categories), o["stream_icon"], null)
        }
        return out
    }

    fun series(file: File, categories: Map<String, String>): List<Series> {
        val out = ArrayList<Series>()
        objects(file) { o ->
            val id = o["series_id"] ?: return@objects
            val name = o["name"]?.trim()?.ifEmpty { null } ?: return@objects
            out += Series(
                id = "sr:x:$id",
                title = name,
                group = group(o, categories),
                poster = o["cover"]?.trim()?.ifEmpty { null },
                episodes = emptyList(),
                xtreamId = id,
            )
        }
        return out.distinctBy { it.id }
    }

    /**
     * get_series_info → episodes. Panels send "episodes" as {"1": [...], "2": [...]} or as a list
     * of per-season lists.
     */
    fun episodes(text: String, account: XtreamAccount): List<Episode> {
        val json = try {
            JSONObject(text)
        } catch (_: JSONException) {
            throw IOException("Panel bölüm listesini vermedi.")
        }
        val lists = ArrayList<Pair<Int?, JSONArray>>()
        when (val raw = json.opt("episodes")) {
            is JSONObject -> raw.keys().forEach { key -> raw.optJSONArray(key)?.let { lists += key.toIntOrNull() to it } }
            is JSONArray -> for (i in 0 until raw.length()) raw.optJSONArray(i)?.let { lists += null to it }
        }
        val out = ArrayList<Episode>()
        for ((seasonKey, items) in lists) {
            for (i in 0 until items.length()) {
                val e = items.optJSONObject(i) ?: continue
                val id = e.optString("id").ifEmpty { continue }
                val season = e.optString("season").toIntOrNull() ?: seasonKey ?: 1
                val number = e.optString("episode_num").toIntOrNull() ?: (i + 1)
                val rawTitle = e.optString("title").trim()
                val parsed = EpisodeParser.parse(rawTitle)
                val title = when {
                    parsed != null -> parsed.episodeTitle ?: "Bölüm $number"
                    rawTitle.isNotEmpty() -> rawTitle
                    else -> "Bölüm $number"
                }
                val extension = e.optString("container_extension").ifEmpty { "mp4" }
                out += Episode(
                    id = "ep:x:$id",
                    season = season,
                    number = number,
                    title = title,
                    source = Source(account.streamUrl("series", id, extension), Quality.UNKNOWN, rawTitle.ifEmpty { title }),
                )
            }
        }
        return out.distinctBy { it.id }.sortedWith(compareBy({ it.season }, { it.number }))
    }

    private fun entry(name: String, url: String, type: String, group: String, logo: String?, tvgId: String?, extra: Map<String, String> = emptyMap()) = M3uEntry(
        title = name,
        url = url,
        attributes = buildMap {
            putAll(extra)
            put("tvg-name", name)
            put("tvg-type", type)
            put("group-title", group)
            logo?.trim()?.ifEmpty { null }?.let { put("tvg-logo", it) }
            tvgId?.trim()?.ifEmpty { null }?.let { put("tvg-id", it) }
        },
        group = group,
    )

    private fun group(o: Map<String, String>, categories: Map<String, String>): String =
        o["category_id"]?.let { categories[it] } ?: "Diğer"

    /** Streams the objects of a top-level JSON array, each as its plain fields; anything else is skipped. */
    private fun objects(file: File, each: (Map<String, String>) -> Unit) {
        if (!file.isFile || file.length() == 0L) return
        JsonReader(file.bufferedReader()).use { reader ->
            reader.isLenient = true
            if (reader.peek() != JsonToken.BEGIN_ARRAY) return
            reader.beginArray()
            while (reader.hasNext()) {
                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                    reader.skipValue()
                    continue
                }
                val fields = HashMap<String, String>()
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    when (reader.peek()) {
                        JsonToken.STRING, JsonToken.NUMBER -> fields[key] = reader.nextString()
                        JsonToken.BOOLEAN -> fields[key] = reader.nextBoolean().toString()
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                each(fields)
            }
            reader.endArray()
        }
    }
}
