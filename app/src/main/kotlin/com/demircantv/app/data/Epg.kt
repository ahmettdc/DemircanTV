package com.demircantv.app.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.demircantv.core.epg.EpgMatcher
import com.demircantv.core.epg.Guide
import com.demircantv.core.epg.Programme
import com.demircantv.core.library.Library
import com.demircantv.core.merge.Channel
import com.demircantv.core.util.Redact
import com.demircantv.core.util.XtreamUrls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Where a list's guide address comes from (Settings › Rehber says it). */
enum class EpgOrigin(val label: String) {
    CUSTOM("Senin eklediğin adres"),
    LIST("Listenin içindeki rehber adresi"),
    PANEL("Sağlayıcının rehberi (xmltv.php)"),
    /** The panel's xmltv.php, found from the account in the channel addresses. */
    FOUND("Kanal adreslerinden bulunan sağlayıcı rehberi (xmltv.php)"),
    NONE("Yok"),
}

/**
 * A list's guide addresses, in steps: the next step is tried only when the ones before brought
 * nothing. The addresses of one step (a list may name several) are read together.
 */
data class EpgPlan(val steps: List<Pair<EpgOrigin, List<String>>>) {
    val urls: List<String> get() = steps.flatMap { it.second }
    val origins: List<EpgOrigin> get() = steps.map { it.first }
    fun isEmpty() = steps.isEmpty()

    companion object {
        val EMPTY = EpgPlan(emptyList())
    }
}

/**
 * The guide (EPG) of the list in use: downloaded from XMLTV addresses, matched to the channels,
 * kept for a day back and two days ahead, and saved so the next start shows it at once.
 */
class EpgRepository(private val context: Context, http: OkHttpClient, private val userAgent: String) {

    sealed interface State {
        data object Idle : State
        data class Loading(val programmes: Int) : State
        data class Failed(val message: String) : State
        /** The last download: how many channels got a schedule, whether the file was cut short, and from where. */
        data class Done(val channels: Int, val cut: Boolean, val origin: EpgOrigin) : State
    }

    // A guide streams for a while: a slow server may pause longer than a list would.
    private val http = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()

    private val _guide = MutableStateFlow(Guide.EMPTY)
    /** As downloaded; the time shift is put on later. */
    val guide: StateFlow<Guide> = _guide.asStateFlow()
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private val _origin = MutableStateFlow(EpgOrigin.NONE)
    /** Where the guide shown came from. */
    val origin: StateFlow<EpgOrigin> = _origin.asStateFlow()

    private val mutex = Mutex()
    /** The list [guide] belongs to, and which addresses it came from. */
    private var shownList: String? = null
    private var shownSource: String? = null

    private val dir: File get() = File(context.filesDir, DIR)
    private fun file(listId: String) = File(dir, "$listId.tsv.gz")

    /** Shows [listId]'s saved guide (nothing when there is none). */
    suspend fun load(listId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (shownList == listId) return@withLock
            val cached = runCatching { readCache(file(listId)) }.getOrNull()
            shownList = listId
            shownSource = cached?.source
            _guide.value = cached?.guide ?: Guide.EMPTY
            _origin.value = cached?.origin ?: EpgOrigin.NONE
            _state.value = State.Idle
        }
    }

    /** The saved guide is from these addresses and less than [MAX_AGE_MS] old. */
    fun isFresh(listId: String, urls: List<String>, now: Long): Boolean =
        shownList == listId && shownSource == fingerprint(urls) && now - _guide.value.fetchedAt in 0 until MAX_AGE_MS

    @VisibleForTesting
    internal suspend fun refresh(listId: String, urls: List<String>, channels: List<Channel>, now: Long): Boolean =
        refresh(listId, EpgPlan(listOf(EpgOrigin.LIST to urls)), channels, now)

    /**
     * Downloads the guide for [channels], step by step until one brings programmes of these
     * channels; on failure the old guide stays and the message says what each step ran into.
     */
    suspend fun refresh(listId: String, plan: EpgPlan, channels: List<Channel>, now: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            _state.value = State.Loading(0)
            val matcher = EpgMatcher(channels)
            val collected = HashMap<String, MutableList<Programme>>()
            var seen = 0
            var cut = false
            var used: EpgOrigin? = null
            val failures = ArrayList<Pair<EpgOrigin, String>>()
            val job = coroutineContext[Job]
            for ((origin, urls) in plan.steps) {
                var error: String? = null
                var stepSeen = 0
                for (url in urls.take(MAX_URLS)) {
                    try {
                        val before = seen
                        fetch(url) { input ->
                            val result = XmltvReader.read(input, matcher, now - KEEP_PAST_MS, now + KEEP_AHEAD_MS, collected) { n ->
                                job?.ensureActive() // a list change or a new refresh stops this one
                                _state.value = State.Loading(before + n)
                            }
                            seen += result.programmes
                            stepSeen += result.programmes
                            cut = cut || result.cut
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (error == null) error = reason(e, url)
                    } catch (_: OutOfMemoryError) {
                        // What this guide brought so far is what filled the memory: let it go.
                        collected.clear()
                        if (error == null) error = TOO_BIG
                    }
                    ensureActive()
                }
                if (collected.isNotEmpty()) {
                    used = origin
                    break
                }
                failures += origin to when {
                    stepSeen > 0 -> NO_MATCH
                    error != null -> "indirilemedi: $error"
                    else -> NO_PROGRAMMES
                }
            }
            if (used == null) {
                _state.value = State.Failed(failureText(failures))
                return@withContext false
            }
            val guide = Guide.of(collected, now)
            val source = fingerprint(plan.urls)
            runCatching { writeCache(file(listId), guide, source, used) }
            mutex.withLock {
                if (shownList == listId) {
                    _guide.value = guide
                    _origin.value = used
                    shownSource = source
                }
            }
            _state.value = State.Done(guide.channelCount, cut, used)
            true
        }

    private fun failureText(failures: List<Pair<EpgOrigin, String>>): String {
        val single = failures.singleOrNull()
        return when {
            failures.isEmpty() -> "Rehber adresi yok."
            single != null -> when (val why = single.second) {
                NO_MATCH -> "Rehberdeki kanallar bu listedekilerle eşleşmedi."
                NO_PROGRAMMES -> "Rehber dosyasında yayın akışı yok."
                else -> "Rehber ${why.replaceFirstChar { it.lowercase() }}"
            }
            else -> "Rehber alınamadı:" + failures.joinToString("") { (origin, why) -> "\n• ${origin.label}: $why." }.replace("..", ".")
        }
    }

    private fun fetch(url: String, read: (InputStream) -> Unit) {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Sunucu ${response.code} yanıtı verdi.")
            val raw = BufferedInputStream(response.body.byteStream(), BUFFER)
            raw.mark(2)
            val gzip = raw.read() == 0x1f && raw.read() == 0x8b
            raw.reset()
            read(if (gzip) GZIPInputStream(raw, BUFFER) else raw)
        }
    }

    /** Forgets a list's saved guide (the list was deleted). */
    fun forget(listId: String) {
        file(listId).delete()
    }

    @VisibleForTesting
    internal suspend fun showForTest(listId: String, guide: Guide) = mutex.withLock {
        shownList = listId
        shownSource = null
        _guide.value = guide
    }

    /** Why [url] could not be read, with no account name or password in it. */
    private fun reason(e: Exception, url: String): String {
        val server = url.toHttpUrlOrNull()?.let { "${it.host}:${it.port}" } ?: "sunucu"
        return when {
            e is AccessBlockedException -> e.message.orEmpty()
            e is UnknownHostException -> "$server bulunamadı."
            e is ConnectException || e is SocketTimeoutException && e.message.orEmpty().startsWith("failed to connect") ->
                "$server sunucusuna bağlanılamadı; sunucu kapalı ya da bu ağdan erişilemiyor."
            e is SocketTimeoutException -> "$server yanıt vermeyi bıraktı."
            else -> XtreamUrls.mask(Redact.text(e.message ?: e.javaClass.simpleName), url)
        }
    }

    private fun writeCache(target: File, guide: Guide, source: String, origin: EpgOrigin) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        GZIPOutputStream(part.outputStream().buffered(BUFFER)).bufferedWriter().use { w ->
            w.write("$MAGIC\t${guide.fetchedAt}\t$source\t${origin.name}\n")
            for ((id, list) in guide.byChannel) {
                for (p in list) {
                    w.write(id)
                    w.write("\t${p.start}\t${p.stop}\t")
                    w.write(escape(p.title))
                    w.write("\t")
                    w.write(escape(p.subtitle.orEmpty()))
                    w.write("\t")
                    w.write(escape(p.description.orEmpty()))
                    w.write("\t")
                    w.write(escape(p.category.orEmpty()))
                    w.write("\n")
                }
            }
        }
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    private class Cached(val guide: Guide, val source: String, val origin: EpgOrigin)

    private fun readCache(file: File): Cached? {
        if (!file.isFile) return null
        return GZIPInputStream(file.inputStream().buffered(BUFFER)).bufferedReader().use { r ->
            val head = r.readLine()?.split('\t') ?: return null
            if (head.size < 3 || head[0] != MAGIC) return null
            val byChannel = HashMap<String, MutableList<Programme>>()
            r.forEachLine { line ->
                val f = line.split('\t')
                if (f.size < 7) return@forEachLine
                val start = f[1].toLongOrNull() ?: return@forEachLine
                val stop = f[2].toLongOrNull() ?: return@forEachLine
                byChannel.getOrPut(f[0]) { ArrayList() } +=
                    Programme(start, stop, unescape(f[3]), unescape(f[4]).ifEmpty { null }, unescape(f[5]).ifEmpty { null }, unescape(f[6]).ifEmpty { null })
            }
            val origin = head.getOrNull(3)?.let { name -> EpgOrigin.entries.firstOrNull { it.name == name } } ?: EpgOrigin.NONE
            Cached(Guide(byChannel, head[1].toLongOrNull() ?: 0), head[2], origin)
        }
    }

    companion object {
        private const val DIR = "epg"
        private const val MAGIC = "DTVEPG1"
        private const val BUFFER = 64 * 1024
        /** Addresses read in one step (a list may name many in url-tvg and x-tvg-url). */
        private const val MAX_URLS = 5
        private const val NO_MATCH = "kanallar bu listedekilerle eşleşmedi"
        private const val NO_PROGRAMMES = "dosyada yayın akışı yok"
        private const val TOO_BIG = "dosya bu cihaz için çok büyük, belleğe sığmadı."
        const val MAX_AGE_MS = 12 * 60 * 60 * 1000L
        const val KEEP_PAST_MS = 24 * 60 * 60 * 1000L
        const val KEEP_AHEAD_MS = 2 * 24 * 60 * 60 * 1000L

        /**
         * The guide addresses for a list, in the order they are tried: the user's own, the list's
         * url-tvg and x-tvg-url (every address they name, each read on its own so one that cannot be
         * reached does not stop the others), the Xtream panel's xmltv.php (for a panel's
         * get.php list too), then the xmltv.php of the account the channel addresses carry.
         */
        fun plan(config: PlaylistConfig, lib: Library?): EpgPlan {
            val steps = ArrayList<Pair<EpgOrigin, List<String>>>()
            fun add(origin: EpgOrigin, urls: List<String>) {
                val fresh = urls.filter { url -> steps.none { url in it.second } }
                if (fresh.isNotEmpty()) steps += origin to fresh
            }
            config.epgUrl?.trim()?.takeIf(::isWeb)?.let { add(EpgOrigin.CUSTOM, listOf(it)) }
            val listUrls = lib?.epgUrl?.split(',', ' ', '\n')?.map { it.trim() }?.filter(::isWeb)?.distinct().orEmpty()
            add(EpgOrigin.LIST, listUrls)
            val panel = config.xtream
                ?: if (config.kind == SourceKind.URL && config.source.contains("get.php", ignoreCase = true)) XtreamAccount.fromApiUrl(config.source) else null
            panel?.let { add(EpgOrigin.PANEL, listOf(it.epgUrl)) }
            lib?.let { foundInAddresses(it, listUrls) }?.let { add(EpgOrigin.FOUND, listOf(it)) }
            return EpgPlan(steps)
        }

        /** The xmltv.php of the panel most channels (or films) play from. */
        private fun foundInAddresses(lib: Library, listUrls: List<String>): String? {
            val urls = lib.channels.asSequence().flatMap { c -> c.sources.asSequence().map { it.url } } +
                lib.movies.asSequence().map { it.source.url }
            XtreamUrls.mainAccount(urls)?.let { a ->
                return runCatching { XtreamAccount(a.base, a.user, a.pass).epgUrl }.getOrNull()
            }
            // The channel addresses hide the account, but the list's own guide address names it:
            // ask the server the channels play from (the list's guide server may be another one).
            // Only a server that carries most of the channels gets that login: in a list mixing
            // several servers it would go to one that may not be the provider's.
            val login = listUrls.firstNotNullOfOrNull { XtreamAccount.fromApiUrl(it) } ?: return null
            val bases = lib.channels.flatMap { c -> c.sources.mapNotNull { s -> baseOf(s.url) } }
            val (base, count) = bases.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
            if (count * 2 <= bases.size) return null
            return runCatching { XtreamAccount(base, login.user, login.pass).epgUrl }.getOrNull()
        }

        /** scheme://host:port of an address. */
        private fun baseOf(url: String): String? = url.toHttpUrlOrNull()?.let {
            HttpUrl.Builder().scheme(it.scheme).host(it.host).port(it.port).build().toString().trimEnd('/')
        }

        private fun isWeb(url: String) = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

        private fun fingerprint(urls: List<String>): String =
            MessageDigest.getInstance("SHA-256").digest(urls.joinToString("\n").toByteArray()).take(8).joinToString("") { "%02x".format(it) }

        private fun escape(text: String): String {
            if (text.none { it == '\\' || it == '\t' || it == '\n' || it == '\r' }) return text
            val sb = StringBuilder(text.length + 8)
            for (c in text) {
                when (c) {
                    '\\' -> sb.append("\\\\")
                    '\t' -> sb.append("\\t")
                    '\n' -> sb.append("\\n")
                    '\r' -> Unit
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun unescape(text: String): String {
            if ('\\' !in text) return text
            val sb = StringBuilder(text.length)
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\\' && i + 1 < text.length) {
                    when (text[i + 1]) {
                        't' -> sb.append('\t')
                        'n' -> sb.append('\n')
                        else -> sb.append(text[i + 1])
                    }
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
    }
}
