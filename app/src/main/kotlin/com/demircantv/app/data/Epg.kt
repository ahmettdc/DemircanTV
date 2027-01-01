package com.demircantv.app.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.demircantv.core.epg.EpgMatcher
import com.demircantv.core.epg.Guide
import com.demircantv.core.epg.Programme
import com.demircantv.core.library.Library
import com.demircantv.core.merge.Channel
import com.demircantv.core.util.Redact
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Where a list's guide address comes from (Settings › Rehber says it). */
enum class EpgOrigin { CUSTOM, LIST, PANEL, NONE }

/**
 * The guide (EPG) of the list in use: downloaded from XMLTV addresses, matched to the channels,
 * kept for a day back and two days ahead, and saved so the next start shows it at once.
 */
class EpgRepository(private val context: Context, http: OkHttpClient, private val userAgent: String) {

    sealed interface State {
        data object Idle : State
        data class Loading(val programmes: Int) : State
        data class Failed(val message: String) : State
        /** The last download: how many channels got a schedule, and whether the file was cut short. */
        data class Done(val channels: Int, val cut: Boolean) : State
    }

    // A guide streams for a while: a slow server may pause longer than a list would.
    private val http = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()

    private val _guide = MutableStateFlow(Guide.EMPTY)
    /** As downloaded; the time shift is put on later. */
    val guide: StateFlow<Guide> = _guide.asStateFlow()
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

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
            shownSource = cached?.second
            _guide.value = cached?.first ?: Guide.EMPTY
            _state.value = State.Idle
        }
    }

    /** The saved guide is from these addresses and less than [MAX_AGE_MS] old. */
    fun isFresh(listId: String, urls: List<String>, now: Long): Boolean =
        shownList == listId && shownSource == fingerprint(urls) && now - _guide.value.fetchedAt in 0 until MAX_AGE_MS

    /** Downloads the guide for [channels]; on failure the old one stays. */
    suspend fun refresh(listId: String, urls: List<String>, channels: List<Channel>, now: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            _state.value = State.Loading(0)
            val matcher = EpgMatcher(channels)
            val collected = HashMap<String, MutableList<Programme>>()
            var error: Exception? = null
            var seen = 0
            var cut = false
            val job = coroutineContext[Job]
            for (url in urls.take(MAX_URLS)) {
                try {
                    val before = seen
                    fetch(url) { input ->
                        val result = XmltvReader.read(input, matcher, now - KEEP_PAST_MS, now + KEEP_AHEAD_MS, collected) { n ->
                            job?.ensureActive() // a list change or a new refresh stops this one
                            _state.value = State.Loading(before + n)
                        }
                        seen += result.programmes
                        cut = cut || result.cut
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (error == null) error = e
                }
                ensureActive()
            }
            if (collected.isEmpty()) {
                _state.value = State.Failed(
                    when {
                        error != null -> message(error)
                        seen > 0 -> "Rehberdeki kanallar bu listedekilerle eşleşmedi."
                        else -> "Rehber dosyasında yayın akışı yok."
                    },
                )
                return@withContext false
            }
            val guide = Guide.of(collected, now)
            val source = fingerprint(urls)
            runCatching { writeCache(file(listId), guide, source) }
            mutex.withLock {
                if (shownList == listId) {
                    _guide.value = guide
                    shownSource = source
                }
            }
            _state.value = State.Done(guide.channelCount, cut)
            true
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

    private fun message(e: Exception): String = "Rehber indirilemedi: " + when (e) {
        is AccessBlockedException -> e.message
        is UnknownHostException -> "sunucu bulunamadı."
        else -> Redact.text(e.message ?: e.javaClass.simpleName)
    }

    private fun writeCache(target: File, guide: Guide, source: String) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        GZIPOutputStream(part.outputStream().buffered(BUFFER)).bufferedWriter().use { w ->
            w.write("$MAGIC\t${guide.fetchedAt}\t$source\n")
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

    private fun readCache(file: File): Pair<Guide, String>? {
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
            Guide(byChannel, head[1].toLongOrNull() ?: 0) to head[2]
        }
    }

    companion object {
        private const val DIR = "epg"
        private const val MAGIC = "DTVEPG1"
        private const val BUFFER = 64 * 1024
        private const val MAX_URLS = 3
        const val MAX_AGE_MS = 12 * 60 * 60 * 1000L
        const val KEEP_PAST_MS = 24 * 60 * 60 * 1000L
        const val KEEP_AHEAD_MS = 2 * 24 * 60 * 60 * 1000L

        /**
         * The guide addresses for a list: the user's own, else the list's url-tvg (comma-separated
         * addresses allowed), else the Xtream panel's xmltv.php (for a panel's get.php list too).
         */
        fun urls(config: PlaylistConfig, lib: Library?): Pair<EpgOrigin, List<String>> {
            config.epgUrl?.trim()?.takeIf(::isWeb)?.let { return EpgOrigin.CUSTOM to listOf(it) }
            lib?.epgUrl?.split(',', ' ', '\n')?.map { it.trim() }?.filter(::isWeb)?.distinct()?.takeIf { it.isNotEmpty() }
                ?.let { return EpgOrigin.LIST to it }
            val panel = config.xtream
                ?: if (config.kind == SourceKind.URL && config.source.contains("get.php", ignoreCase = true)) XtreamAccount.fromApiUrl(config.source) else null
            return panel?.let { EpgOrigin.PANEL to listOf(it.epgUrl) } ?: (EpgOrigin.NONE to emptyList())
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
