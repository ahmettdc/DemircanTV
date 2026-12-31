package com.demircantv.app.player

import android.content.Context
import androidx.annotation.OptIn
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TeeDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.demircantv.app.data.AccessBlockedException
import com.demircantv.core.merge.Source
import com.demircantv.core.util.CookieChallenge
import com.demircantv.core.util.StreamSniffer
import com.demircantv.core.util.StreamSniffer.Kind
import com.demircantv.core.util.SourceKey
import com.demircantv.core.util.XtreamUrls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * One ExoPlayer for the whole app. Plays a channel's sources in order: when one fails it moves
 * to the next (FHD → HD → SD); when all fail it reports what each one said.
 *
 * When Media3 cannot read a source, the first bytes it received are looked at (no extra request:
 * providers count connections and some firewalls punish bursts): HLS or DASH behind an address
 * without an extension is retried as such, an HTML redirect is followed, anything else is
 * reported. Attempts are spaced out for the same reason.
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
        /** While loading: how much has arrived, so a long wait is not a mystery. */
        val status: String? = null,
        val error: String? = null,
        val failures: List<Failure> = emptyList(),
        /** The channel's sources in the order they are tried, for choosing one by hand. */
        val sources: List<SourceItem> = emptyList(),
        /** True after the user picked the current source: it is not left for another on failure. */
        val manual: Boolean = false,
    ) {
        val active: Boolean get() = sourceCount > 0
    }

    data class SourceItem(
        /** Quality (4K, FHD …) or "Kaynak 2". */
        val label: String,
        /** The name as the list wrote it, e.g. "TR: TRT 1 FHD". */
        val name: String,
        /** The source's server, without the login. */
        val host: String,
        /** [SourceKey] of the address, to remember a choice about it. */
        val key: String,
        /** Failed since the channel was started (or since the last retry). */
        val failed: Boolean,
    )

    /**
     * How the current source is being tried. format = null lets Media3 decide from the address;
     * url replaces the source's address after an HTML redirect.
     */
    private data class Attempt(
        val format: Kind?,
        val userAgent: String,
        val url: String? = null,
        val probed: Boolean = false,
        /** The channel's other Xtream addresses still to try, and what the earlier ones said. */
        val alternates: List<Pair<String, Kind>> = emptyList(),
        val reasons: List<String> = emptyList(),
    )

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build()

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** The next attempt, waiting out the gap between two attempts. */
    private var probeJob: Job? = null
    private val head = HeadRecorder()

    /** Media3 retries a failed load at once and up to 6 times; space retries out instead. */
    private val loadErrors = object : DefaultLoadErrorHandlingPolicy(3) {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val delay = super.getRetryDelayMsFor(loadErrorInfo)
            return if (delay == C.TIME_UNSET) delay else maxOf(delay, RETRY_GAP_MS)
        }
    }

    private var sources: List<Source> = emptyList()
    private var index = 0
    private var manual = false
    private val failed = HashSet<Int>()
    private var attempt = Attempt(null, userAgent)
    private val failures = ArrayList<Failure>()
    /** Servers the network blocks in this session (see AccessBlock): their sources are not tried. */
    private val blockedHosts = HashSet<String>()

    // What the current attempt received, to explain a live stream that stops or stalls without an error.
    // Written on Media3's loading thread.
    private val loadedBytes = AtomicLong()
    @Volatile private var lastType: String? = null
    private var playingSince = 0L
    private var firstFrame = false
    private var reconnects = 0
    private var watchJob: Job? = null

    private val transfer = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            (source as? HttpDataSource)?.responseHeaders?.entries
                ?.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value?.firstOrNull()?.let { lastType = it }
        }

        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (isNetwork) loadedBytes.addAndGet(bytesTransferred.toLong())
        }

        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    }
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    init {
        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    _ui.update { it.copy(buffering = playbackState == Player.STATE_BUFFERING) }
                    if (playbackState == Player.STATE_ENDED && _ui.value.isLive && sources.isNotEmpty()) liveEnded()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _ui.update { it.copy(playing = isPlaying) }
                    if (isPlaying && playingSince == 0L) playingSince = SystemClock.elapsedRealtime()
                }

                override fun onRenderedFirstFrame() {
                    firstFrame = true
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
        failed.clear()
        manual = false
        _ui.value = Ui(title = title, isLive = live, sourceCount = sources.size, sources = items())
        startSource(0)
    }

    fun retry() {
        if (sources.isEmpty()) return
        failures.clear()
        failed.clear()
        manual = false
        _ui.update { it.copy(error = null, failures = emptyList(), manual = false, sources = items()) }
        startSource(0)
    }

    /**
     * Plays source [i] now, chosen by hand. If it fails the error card says so instead of moving
     * on: the user asked for this one.
     */
    fun switchTo(i: Int) {
        if (i !in sources.indices) return
        val waiting = probeJob?.isActive == true // between two attempts: index is the one that just failed
        if (i == index && !waiting && _ui.value.error == null && (player.isPlaying || _ui.value.buffering)) {
            manual = true // already on it: keep it, just stop moving on
            _ui.update { it.copy(manual = true) }
            return
        }
        manual = true
        failed -= i
        watchJob?.cancel()
        player.stop()
        _ui.update { it.copy(error = null, manual = true, sources = items()) }
        startSource(i)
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
        watchJob?.cancel()
        player.stop()
        player.clearMediaItems()
        sources = emptyList()
        _ui.value = Ui()
    }

    /** The address of the source being tried, for the connection test. */
    fun currentSourceUrl(): String? = sources.getOrNull(index)?.url

    /** Stops loading but keeps the channel, so its connection is free for a test and Retry still works. */
    fun halt() {
        probeJob?.cancel()
        watchJob?.cancel()
        player.stop()
        _ui.update { it.copy(buffering = false, status = null) }
    }

    fun release() {
        scope.cancel()
        player.release()
    }

    private fun startSource(i: Int) {
        probeJob?.cancel()
        reconnects = 0
        index = i
        val source = sources[i]
        val path = source.url.substringBefore('?').lowercase()
        val format = when {
            path.endsWith(".m3u8") -> Kind.HLS
            path.endsWith(".mpd") -> Kind.DASH
            else -> null
        }
        attempt = Attempt(format = format, userAgent = source.userAgent ?: userAgent, alternates = XtreamUrls.alternates(source.url))
        load()
    }

    private fun load() {
        val source = sources[index]
        val http = OkHttpDataSource.Factory(http).setUserAgent(attempt.userAgent).setTransferListener(transfer)
        source.referrer?.let { http.setDefaultRequestProperties(mapOf("Referer" to it)) }
        // Keeps the first bytes of the player's own connection, to explain a failure without asking again.
        val dataSource = DataSource.Factory { TeeDataSource(http.createDataSource(), head) }
        val item = MediaItem.Builder()
            .setUri(attempt.url ?: source.url)
            .apply {
                when (attempt.format) {
                    Kind.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                    Kind.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                    Kind.MPEG_TS -> setMimeType(MimeTypes.VIDEO_MP2T)
                    else -> Unit
                }
            }
            .build()
        val mediaSource = try {
            if (attempt.format == Kind.HLS) {
                HlsMediaSource.Factory(dataSource)
                    .setExtractorFactory(DefaultHlsExtractorFactory(TS_FLAGS, true))
                    .setLoadErrorHandlingPolicy(loadErrors)
                    .createMediaSource(item)
            } else {
                DefaultMediaSourceFactory(dataSource, DefaultExtractorsFactory().setTsExtractorFlags(TS_FLAGS))
                    .setLoadErrorHandlingPolicy(loadErrors)
                    .createMediaSource(item)
            }
        } catch (_: IllegalStateException) {
            // e.g. rtsp:// or Smooth Streaming: Media3 has no player for it in this app.
            giveUp("Bu yayın türü desteklenmiyor")
            return
        }
        loadedBytes.set(0)
        head.reset()
        lastType = null
        playingSince = 0
        firstFrame = false
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
        watch()
        val label = labelOf(index) + (attempt.url?.let { " · " + addressLabel() } ?: "")
        _ui.update { it.copy(sourceIndex = index, sourceLabel = label, error = null, status = null) }
    }

    private fun handleError(error: PlaybackException) {
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        if (sources.isEmpty()) return
        blocked(error)?.let { block ->
            // The network blocks this server: its other addresses and same-server sources are blocked too.
            (attempt.url ?: sources[index].url).toHttpUrlOrNull()?.host?.let { blockedHosts += it }
            attempt = attempt.copy(alternates = emptyList())
            giveUp(block.message ?: "Erişim engeli")
            return
        }
        if (error.errorCode in UNREADABLE && !attempt.probed) diagnose(error) else giveUp(reason(error))
    }

    /**
     * A live stream "ended". Over HTTP that means the provider closed the connection: after a while
     * of watching it is a drop (reconnect); straight away it means this address does not really
     * stream, so say what came and try the next one.
     */
    private fun liveEnded() {
        val played = if (playingSince == 0L) 0L else SystemClock.elapsedRealtime() - playingSince
        if (played > RECONNECT_RESET_MS) reconnects = 0
        if (played >= MIN_REAL_PLAY_MS && reconnects < MAX_RECONNECTS) {
            reconnects++
            later { load() }
            return
        }
        val bytes = loadedBytes.get()
        giveUp(
            when {
                bytes == 0L && played == 0L -> "Yayın boş geldi (${typeText()})"
                !firstFrame -> "Görüntü gelmeden bitti: ${size(bytes)} geldi (${typeText()}) · ${tracksText()}"
                else -> "Yayın ${played / 1000} sn sonra kesildi (${size(bytes)}, ${typeText()})"
            },
        )
    }

    /**
     * Watches the attempt once a second: shows how much has arrived while loading, and gives up on
     * an address that keeps loading for [STALL_MS] (a black screen with a spinner tells nobody anything).
     */
    private fun watch() {
        watchJob?.cancel()
        watchJob = scope.launch {
            var waitingSince = SystemClock.elapsedRealtime()
            while (true) {
                delay(1000)
                val now = SystemClock.elapsedRealtime()
                val waiting = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
                if (!waiting) {
                    waitingSince = now
                    if (_ui.value.status != null) _ui.update { it.copy(status = null) }
                    continue
                }
                val bytes = loadedBytes.get()
                val waited = (now - waitingSince) / 1000
                _ui.update { it.copy(status = "${size(bytes)} geldi · $waited sn") }
                if (now - waitingSince >= STALL_MS) {
                    giveUp(
                        if (bytes == 0L) "${STALL_MS / 1000} sn boyunca hiç veri gelmedi"
                        else "Veri geldi (${size(bytes)}, ${typeText()}) ama oynatılamadı · ${tracksText()}",
                    )
                    return@launch
                }
            }
        }
    }

    private fun size(bytes: Long): String = when {
        bytes < 1024 -> "$bytes bayt"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.forLanguageTag("tr"), "%.1f MB", bytes / 1048576.0)
    }

    private fun typeText(): String = lastType?.substringBefore(';')?.trim()?.ifEmpty { null } ?: "türü yok"

    /** The tracks Media3 found, with codec and whether this device can play them: "avc 1920x1080, mp4a-latm". */
    private fun tracksText(): String {
        val groups = player.currentTracks.groups
        if (groups.isEmpty()) return "ses/görüntü izi bulunamadı"
        return groups.take(5).joinToString(", ") { group ->
            val format = group.getTrackFormat(0)
            val codec = format.sampleMimeType?.substringAfter('/') ?: format.containerMimeType?.substringAfter('/') ?: "?"
            val video = if (group.type == C.TRACK_TYPE_VIDEO && format.width > 0) " ${format.width}x${format.height}" else ""
            codec + video + if (group.isSupported) "" else " (desteklenmiyor)"
        }
    }

    /**
     * Media3 could not read the source: look at the first bytes its own connection received, then
     * retry in the right format, follow an HTML redirect, or give up saying what came.
     */
    private fun diagnose(error: PlaybackException) {
        val tried = attempt
        attempt = tried.copy(probed = true)
        val bytes = head.bytes()
        if (bytes.isEmpty()) {
            giveUp(reason(error))
            return
        }
        val type = lastType
        val kind = StreamSniffer.sniff(bytes, type)
        val redirect = if (kind == Kind.PAGE) StreamSniffer.redirect(bytes) else null
        val target = redirect?.let { (tried.url ?: sources[index].url).toHttpUrlOrNull()?.resolve(it)?.toString() }
        when {
            (kind == Kind.HLS || kind == Kind.DASH) && kind != tried.format -> {
                attempt = attempt.copy(format = kind)
                later { load() }
            }
            target != null -> {
                attempt = attempt.copy(format = null, url = target)
                later { load() }
            }
            else -> giveUp(describe(kind, bytes, type))
        }
    }

    /** This address did not work: try the channel's other Xtream address, or move on to the next source. */
    private fun giveUp(reason: String) {
        val said = attempt.reasons + "${addressLabel()}: $reason"
        val next = attempt.alternates.firstOrNull()
        if (next != null) {
            val source = sources[index]
            attempt = Attempt(
                format = next.second,
                userAgent = source.userAgent ?: userAgent,
                url = next.first,
                alternates = attempt.alternates.drop(1),
                reasons = said,
            )
            later { load() }
        } else {
            fail(if (said.size == 1) reason else said.joinToString(" | "))
        }
    }

    private fun addressLabel(): String {
        val url = attempt.url ?: return "adres"
        return when {
            url.endsWith(".ts") -> "/live .ts"
            url.endsWith(".m3u8") -> "/live .m3u8"
            else -> "yönlendirme"
        }
    }

    private fun fail(reason: String) {
        // A provider's page may repeat the account as plain words: hide it before it is shown.
        val safe = listOfNotNull(sources[index].url, attempt.url).fold(reason) { text, url -> XtreamUrls.mask(text, url) }
        failures += Failure(clock.format(Date()), labelOf(index), safe)
        failed += index
        _ui.update { it.copy(sources = items()) }
        if (manual) {
            _ui.update { it.copy(error = "Seçtiğin kaynak (${labelOf(index)}) açılmadı.", failures = failures.toList(), buffering = false) }
            return
        }
        var next = index + 1
        while (next < sources.size && sources[next].url.toHttpUrlOrNull()?.host in blockedHosts) {
            failures += Failure(clock.format(Date()), labelOf(next), "Aynı sunucu, erişim engeli")
            failed += next
            next++
        }
        if (next < sources.size) {
            val start = next
            later { startSource(start) }
        } else {
            val message = if (sources.size > 1) "${sources.size} kaynağın hiçbiri açılmadı." else "Yayın açılamadı."
            _ui.update { it.copy(error = message, failures = failures.toList(), buffering = false) }
        }
    }

    /**
     * Runs [next] after a short gap, with the player stopped: the provider gets time to count the
     * closed connection as closed, and its firewall does not see a burst of requests.
     */
    private fun later(next: () -> Unit) {
        probeJob?.cancel()
        watchJob?.cancel()
        player.stop() // reports "idle" at once: show the wait after that
        _ui.update { it.copy(buffering = true, status = "Sıradaki deneme ${ATTEMPT_GAP_MS / 1000} sn sonra") }
        probeJob = scope.launch {
            delay(ATTEMPT_GAP_MS)
            next()
        }
    }

    private fun describe(kind: Kind, head: ByteArray, type: String?): String {
        val mime = type?.substringBefore(';')?.trim()?.ifEmpty { null } ?: "türü yok"
        return when (kind) {
            Kind.PAGE -> if (CookieChallenge.looksLike(head)) {
                // The cookie gate could not pass it: show the script so the next fix can be exact.
                "Sağlayıcının tarayıcı kontrolü geçilemedi: ${StreamSniffer.rawStart(head, 240) ?: StreamSniffer.hex(head)}"
            } else {
                val text = StreamSniffer.title(head) ?: StreamSniffer.snippet(head)
                if (text != null) "Yayın yerine sayfa geldi: “$text”"
                else "Yayın yerine sayfa geldi ($mime): ${StreamSniffer.rawStart(head) ?: StreamSniffer.hex(head)}"
            }
            Kind.EMPTY -> "Sağlayıcı boş yanıt verdi"
            Kind.HLS -> "HLS yayını açılamadı"
            Kind.DASH -> "DASH yayını açılamadı"
            Kind.MPEG_TS -> "MPEG-TS yayını açılamadı"
            Kind.UNKNOWN -> "Yayın biçimi okunamadı ($mime · ${StreamSniffer.hex(head)})"
        }
    }

    private fun labelOf(i: Int): String = sources[i].label.ifEmpty { "Kaynak ${i + 1}" }

    private fun items(): List<SourceItem> = sources.mapIndexed { i, s ->
        SourceItem(
            label = labelOf(i),
            name = XtreamUrls.mask(s.originalName, s.url),
            host = s.url.toHttpUrlOrNull()?.host.orEmpty(),
            key = SourceKey.of(s.url),
            failed = i in failed,
        )
    }

    private fun blocked(e: Throwable): AccessBlockedException? {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is AccessBlockedException) return cause
            cause = cause.cause
        }
        return null
    }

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
            in DRM_ERRORS -> "Şifreli yayın (DRM): bu uygulama açamaz"
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> "Bu cihaz yayının biçimini çözemiyor"
            else -> e.errorCodeName
        }
    }

    private companion object {
        const val STALL_MS = 25_000L
        const val ATTEMPT_GAP_MS = 3_000L
        const val RETRY_GAP_MS = 3_000L
        /** Broadcast streams often lack IDR frames and access unit delimiters: without these, Media3 waits forever. */
        const val TS_FLAGS = DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
            DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        const val MIN_REAL_PLAY_MS = 20_000L
        const val RECONNECT_RESET_MS = 120_000L
        const val MAX_RECONNECTS = 5
        val DRM_ERRORS = 6000..6999
        val UNREADABLE = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        )
    }
}
