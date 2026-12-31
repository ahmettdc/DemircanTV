package com.demircantv.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.demircantv.core.merge.Source
import com.demircantv.core.util.StreamSniffer
import com.demircantv.core.util.StreamSniffer.Kind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.BufferedSource
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * One ExoPlayer for the whole app. Plays a channel's sources in order: when one fails it moves
 * to the next (FHD → HD → SD); when all fail it reports what each one said.
 *
 * When Media3 cannot read a source, the address is looked at before giving up on it: many lists
 * hide HLS behind addresses without ".m3u8", and some providers send a page instead of video to
 * players they do not know. Those cases are retried as HLS, or once with VLC's identity.
 *
 * Frame rate: Media3 already tells the display the video's frame rate (seamless switches only).
 * The full 50 Hz switch for the TV comes in stage 2 (canvas screen 30).
 */
@OptIn(UnstableApi::class)
class PlayerController(context: Context, private val http: OkHttpClient, private val userAgent: String) {

    data class Failure(val time: String, val source: String, val reason: String)

    data class Ui(
        val title: String = "",
        val isLive: Boolean = true,
        val sourceLabel: String = "",
        val sourceIndex: Int = 0,
        val sourceCount: Int = 0,
        val buffering: Boolean = false,
        val playing: Boolean = false,
        val error: String? = null,
        val failures: List<Failure> = emptyList(),
    ) {
        val active: Boolean get() = sourceCount > 0
    }

    /** How the current source is being tried. hls = null lets Media3 decide from the address. */
    private data class Attempt(val hls: Boolean?, val userAgent: String, val probed: Boolean = false)

    private class Probe(val kind: Kind?, val code: Int?, val reason: String?) {
        val playable: Boolean get() = kind == Kind.HLS || kind == Kind.MPEG_TS
        val refused: Boolean get() = kind == Kind.PAGE || kind == Kind.EMPTY || (code != null && code in 400..499)
    }

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build()

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val probeClient = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
    private var probeJob: Job? = null

    private var sources: List<Source> = emptyList()
    private var index = 0
    private var attempt = Attempt(null, userAgent)
    private val failures = ArrayList<Failure>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    init {
        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    _ui.update { it.copy(buffering = playbackState == Player.STATE_BUFFERING) }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _ui.update { it.copy(playing = isPlaying) }
                }

                override fun onPlayerError(error: PlaybackException) {
                    handleError(error)
                }
            },
        )
    }

    fun play(title: String, sources: List<Source>, live: Boolean) {
        if (sources.isEmpty()) return
        this.sources = sources
        failures.clear()
        _ui.value = Ui(title = title, isLive = live, sourceCount = sources.size)
        startSource(0)
    }

    fun retry() {
        if (sources.isEmpty()) return
        failures.clear()
        _ui.update { it.copy(error = null, failures = emptyList()) }
        startSource(0)
    }

    fun togglePause() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun pause() = player.pause()

    fun stop() {
        probeJob?.cancel()
        player.stop()
        player.clearMediaItems()
        sources = emptyList()
        _ui.value = Ui()
    }

    fun release() {
        scope.cancel()
        player.release()
    }

    private fun startSource(i: Int) {
        probeJob?.cancel()
        index = i
        val source = sources[i]
        val m3u8 = source.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
        attempt = Attempt(hls = if (m3u8) true else null, userAgent = source.userAgent ?: userAgent)
        load()
    }

    private fun load() {
        val source = sources[index]
        val dataSource = OkHttpDataSource.Factory(http).setUserAgent(attempt.userAgent)
        source.referrer?.let { dataSource.setDefaultRequestProperties(mapOf("Referer" to it)) }
        val item = MediaItem.Builder()
            .setUri(source.url)
            .apply { if (attempt.hls == true) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        player.setMediaSource(DefaultMediaSourceFactory(dataSource).createMediaSource(item))
        player.prepare()
        player.playWhenReady = true
        val label = labelOf(index) + if (attempt.userAgent == VLC_USER_AGENT) " · VLC kimliği" else ""
        _ui.update { it.copy(sourceIndex = index, sourceLabel = label, error = null) }
    }

    private fun handleError(error: PlaybackException) {
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        if (sources.isEmpty()) return
        if (error.errorCode in UNREADABLE && !attempt.probed) diagnose(error) else fail(reason(error))
    }

    /** Media3 could not read the source: look at what the address sends back, then retry or give up. */
    private fun diagnose(error: PlaybackException) {
        val source = sources[index]
        val tried = attempt
        attempt = tried.copy(probed = true)
        _ui.update { it.copy(buffering = true) }
        probeJob?.cancel()
        probeJob = scope.launch {
            val first = probe(source, tried.userAgent)
            when {
                first.kind == Kind.HLS && tried.hls != true -> {
                    attempt = attempt.copy(hls = true)
                    load()
                }
                // Could not look (network): try HLS blindly once.
                first.kind == null && first.code == null && tried.hls != true -> {
                    attempt = attempt.copy(hls = true)
                    load()
                }
                // A page, an empty answer or a refusal often means the provider does not know this app.
                first.refused && source.userAgent == null && tried.userAgent != VLC_USER_AGENT -> {
                    val second = probe(source, VLC_USER_AGENT)
                    if (second.playable) {
                        attempt = Attempt(hls = second.kind == Kind.HLS, userAgent = VLC_USER_AGENT, probed = true)
                        load()
                    } else {
                        fail("${first.reason ?: reason(error)} · VLC kimliğiyle de açılmadı")
                    }
                }
                else -> fail(first.reason ?: reason(error))
            }
        }
    }

    private fun fail(reason: String) {
        failures += Failure(clock.format(Date()), labelOf(index), reason)
        if (index + 1 < sources.size) {
            startSource(index + 1)
        } else {
            val message = if (sources.size > 1) "${sources.size} kaynağın hiçbiri açılmadı." else "Yayın açılamadı."
            _ui.update { it.copy(error = message, failures = failures.toList(), buffering = false) }
        }
    }

    /** Reads the first few KB of the address. Never logs or shows the address: it carries the account. */
    private suspend fun probe(source: Source, agent: String): Probe = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(source.url)
                .header("User-Agent", agent)
                .apply { source.referrer?.let { header("Referer", it) } }
                .build()
            probeClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use Probe(null, response.code, "HTTP ${response.code}")
                val head = readHead(response.body.source(), PROBE_BYTES)
                val type = response.header("Content-Type")
                val kind = StreamSniffer.sniff(head, type)
                Probe(kind, response.code, describe(kind, head, type))
            }
        } catch (_: IOException) {
            Probe(null, null, null)
        } catch (_: IllegalArgumentException) {
            Probe(null, null, null)
        }
    }

    private fun readHead(source: BufferedSource, max: Long): ByteArray {
        val buffer = Buffer()
        while (buffer.size < max) {
            if (source.read(buffer, max - buffer.size) == -1L) break
        }
        return buffer.readByteArray()
    }

    private fun describe(kind: Kind, head: ByteArray, type: String?): String {
        val mime = type?.substringBefore(';')?.trim()?.ifEmpty { null } ?: "türü yok"
        return when (kind) {
            Kind.PAGE -> StreamSniffer.snippet(head)?.let { "Yayın yerine sayfa geldi: “$it”" } ?: "Yayın yerine sayfa geldi ($mime)"
            Kind.EMPTY -> "Sağlayıcı boş yanıt verdi"
            Kind.HLS -> "HLS yayını açılamadı"
            Kind.MPEG_TS -> "MPEG-TS yayını açılamadı"
            Kind.UNKNOWN -> "Yayın biçimi okunamadı ($mime)"
        }
    }

    private fun labelOf(i: Int): String = sources[i].label.ifEmpty { "Kaynak ${i + 1}" }

    /** A short reason without the address: addresses carry the provider account. */
    private fun reason(e: PlaybackException): String {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is HttpDataSource.InvalidResponseCodeException) return "HTTP ${cause.responseCode}"
            cause = cause.cause
        }
        return when (e.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Zaman aşımı"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "Bağlantı kurulamadı"
            in UNREADABLE -> "Yayın biçimi okunamadı"
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> "Bu cihaz yayının biçimini çözemiyor"
            else -> e.errorCodeName
        }
    }

    private companion object {
        /** Many providers only serve players they know; VLC is the one almost all of them accept. */
        const val VLC_USER_AGENT = "VLC/3.0.21 LibVLC/3.0.21"
        const val PROBE_BYTES = 4096L
        val UNREADABLE = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        )
    }
}
