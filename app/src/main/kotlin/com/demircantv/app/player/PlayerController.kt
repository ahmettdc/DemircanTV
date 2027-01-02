package com.demircantv.app.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import android.os.SystemClock
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleExtractor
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import com.demircantv.app.MainActivity
import com.demircantv.app.data.AccessBlockedException
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.demircantv.core.merge.Source
import com.demircantv.core.merge.SourceOrder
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
import java.util.concurrent.atomic.AtomicInteger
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
class PlayerController(
    context: Context,
    private val http: OkHttpClient,
    private val userAgent: String,
    /** Settings › Oynatıcı › Tampon, read at start: 0 quick start, 1 balanced, 2 fewer stalls. */
    buffer: Int = 0,
) {

    private val appContext = context.applicationContext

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
        val audio: List<TrackItem> = emptyList(),
        val subtitles: List<TrackItem> = emptyList(),
        val subtitlesOff: Boolean = true,
        /** A film or episode that started where it was left: that moment, for "Baştan başla". */
        val resumedFromMs: Long? = null,
        /** A film or episode that played to its end. */
        val ended: Boolean = false,
        /** Films and series: playback speed (1 = normal). */
        val speed: Float = 1f,
        /** Playing or about to (still loading): the play / pause buttons follow this, not [playing]. */
        val playWhenReady: Boolean = false,
        /** False when the film or archive cannot seek: a jump would start it again from its beginning. */
        val seekable: Boolean = true,
    ) {
        val active: Boolean get() = sourceCount > 0

        /** The play / pause button shows "pause": playing, or loading to play. */
        val showsPause: Boolean get() = playWhenReady && error == null && !ended
    }

    /** An audio or subtitle track of what is playing, for the "Ses ve altyazı" dialog. */
    data class TrackItem(
        /** "group:track" in the current tracks; only valid until the tracks change. */
        val id: String,
        val label: String,
        /** Codec and channels, e.g. "E-AC3 · 5.1", or "dosyadan". */
        val detail: String,
        val selected: Boolean,
        val supported: Boolean,
    )

    /** A subtitle file the user added, already converted to UTF-8 (see SubtitleText). */
    data class SideSubtitle(val file: java.io.File, val mimeType: String, val label: String)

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

    /** Counted for "Teknik bilgi" since the current source started. */
    private var droppedFrames = 0

    val player: ExoPlayer = ExoPlayer.Builder(appContext, Renderers(appContext))
        .setLoadControl(loadControl(buffer))
        // Pauses for a call or another app's sound, and when headphones are unplugged or Bluetooth drops,
        // instead of carrying on through the loudspeaker.
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build().apply {
        // Films and series that carry a Turkish dub next to the original start in Turkish.
        trackSelectionParameters = trackSelectionParameters.buildUpon().setPreferredAudioLanguages("tr").build()
    }

    /**
     * Lets Bluetooth and headset buttons, the picture-in-picture window and the system's media
     * controls play and pause. Other apps cannot put their own addresses into the player.
     */
    private val session: MediaSession = MediaSession.Builder(appContext, player)
        .setId("player-${SESSION_IDS.incrementAndGet()}")
        .setSessionActivity(
            PendingIntent.getActivity(
                appContext,
                0,
                Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .setCallback(
            object : MediaSession.Callback {
                override fun onConnectAsync(session: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.ConnectionResult> {
                    val commands = (if (controller.isTrusted) MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS else MediaSession.ConnectionResult.DEFAULT_UNTRUSTED_PLAYER_COMMANDS)
                        .buildUpon()
                        .removeAll(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS)
                        .build()
                    return Futures.immediateFuture(
                        MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).setAvailablePlayerCommands(commands).build(),
                    )
                }
            },
        )
        .build()

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** The next attempt, waiting out the gap between two attempts. */
    private var probeJob: Job? = null
    /** The first bytes of the current load only: a new one each time, so a quick zap never shows the channel before's. */
    private var head = HeadRecorder()
    /** A live stall may last this long: the time Tampon waits for after a stall, plus room for a slow server. */
    private val stallMs = STALL_MS + rebufferMs(buffer)
    /** Stops a film paused for long, so the provider's connection is not held for nothing. */
    private var idleJob: Job? = null
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    /** Set while the error card shows: brings the stream back when the network returns. */
    private var networkWatch: ConnectivityManager.NetworkCallback? = null
    /** Films: where the last cut stopped, to tell a second cut at the same place from progress. */
    private var cutAtMs = -1L

    /** Media3 retries a failed load at once and up to 6 times; space retries out instead. */
    private val loadErrors = object : DefaultLoadErrorHandlingPolicy(3) {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val delay = super.getRetryDelayMsFor(loadErrorInfo)
            return if (delay == C.TIME_UNSET) delay else maxOf(delay, RETRY_GAP_MS)
        }
    }

    private var sources: List<Source> = emptyList()
    private var index = 0
    /** The attempt waiting out the gap (see [later]), kept so leaving the app does not lose it. */
    private var queued: (() -> Unit)? = null
    private var foreground = true
    /** A live stream the user paused: stopped to free its connection, started afresh on play. */
    private var pausedLive = false
    private var resumeOnStart = false
    private var resumeAction: (() -> Unit)? = null
    /** Films and episodes: the last known position and length, so a retry or a return continues there. */
    private var positionMs = 0L
    private var durationMs = C.TIME_UNSET
    private var manual = false

    /** Settings › Oynatıcı: off, a failed source stops at the error card instead of trying the next one. */
    var autoFailover = true

    /** Settings › Oynatıcı: lets the display follow the video's frame rate where that is seamless. */
    fun matchFrameRate(on: Boolean) {
        player.videoChangeFrameRateStrategy =
            if (on) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
    }
    private val failed = HashSet<Int>()
    private val sideSubtitles = ArrayList<SideSubtitle>()
    /** Label of an added subtitle file, to turn on once the player has its track. */
    private var pendingSubtitle: String? = null
    /** Position in the audio list of the track to choose again once a reload has found its tracks. */
    private var pendingAudio: Int? = null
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
        player.addAnalyticsListener(
            object : AnalyticsListener {
                override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                    this@PlayerController.droppedFrames += droppedFrames
                }
            },
        )
        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    _ui.update {
                        it.copy(buffering = playbackState == Player.STATE_BUFFERING, ended = it.ended && playbackState == Player.STATE_ENDED, seekable = seekableNow())
                    }
                    if (playbackState == Player.STATE_ENDED && sources.isNotEmpty() && player.mediaItemCount > 0 && _ui.value.error == null) {
                        if (_ui.value.isLive) liveEnded() else vodEnded()
                    }
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    val seekable = seekableNow()
                    if (seekable != _ui.value.seekable) _ui.update { it.copy(seekable = seekable) }
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    _ui.update { it.copy(playWhenReady = playWhenReady) }
                    if (sources.isEmpty() || _ui.value.error != null) return
                    if (!_ui.value.isLive) {
                        vodPlayWhenReady(playWhenReady)
                        return
                    }
                    if (!playWhenReady) {
                        // A paused live stream would keep the provider's connection open for nothing.
                        if (foreground && player.playbackState != Player.STATE_IDLE) {
                            pausedLive = true
                            player.stop()
                        }
                    } else if (pausedLive) {
                        pausedLive = false
                        // Back to now, not to the moment of the pause.
                        // (A plain TS stream is already at "now" after the reconnect; seeking would connect twice.)
                        if (player.playbackState == Player.STATE_IDLE) load()
                        else if (player.isCurrentMediaItemSeekable) player.seekToDefaultPosition()
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _ui.update { it.copy(playing = isPlaying) }
                    if (isPlaying && playingSince == 0L) playingSince = SystemClock.elapsedRealtime()
                }

                override fun onRenderedFirstFrame() {
                    firstFrame = true
                }

                override fun onTracksChanged(tracks: Tracks) {
                    tracksChanged(tracks)
                }

                override fun onPlayerError(error: PlaybackException) {
                    handleError(error)
                }
            },
        )
    }

    /**
     * [startMs]: for films and episodes, where to begin (a saved position). [first]: a source chosen
     * by hand, kept as [switchTo] keeps one. [delayMs]: how long to wait before connecting (quick
     * zapping: only the channel the user stops on opens a connection; the title shows at once).
     */
    fun play(title: String, sources: List<Source>, live: Boolean, startMs: Long = 0L, first: Int = 0, delayMs: Long = 0L) {
        if (sources.isEmpty()) return
        val start = first.takeIf { it in sources.indices } ?: 0
        this.sources = sources
        positionMs = if (live) 0L else startMs.coerceAtLeast(0L)
        durationMs = C.TIME_UNSET
        cutAtMs = -1L
        resumeOnStart = false
        resumeAction = null
        failures.clear()
        failed.clear()
        manual = start > 0
        droppedFrames = 0
        player.setPlaybackSpeed(1f)
        // "Kapalı" chosen for one film is not carried over to the next one (nor a track of the one before).
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        sideSubtitles.clear()
        pendingSubtitle = null
        pendingAudio = null
        _ui.value = Ui(
            title = title,
            isLive = live,
            sourceCount = sources.size,
            sources = items(),
            manual = manual,
            resumedFromMs = positionMs.takeIf { it > 0 },
            playWhenReady = player.playWhenReady,
        )
        if (delayMs <= 0L) {
            startSource(start)
            return
        }
        // The stream before stops now (its connection closes); the chosen one opens after the pause.
        cancelPending()
        watchJob?.cancel()
        unwatchNetwork()
        player.stop()
        player.clearMediaItems()
        _ui.update { it.copy(buffering = true) }
        val next = { startSource(start) }
        queued = next
        probeJob = scope.launch {
            delay(delayMs)
            queued = null
            next()
        }
    }

    /**
     * Puts the channel's sources in the order of [keys] ([SourceKey]s; others after them). The
     * one playing goes on playing: only the order of what is tried next changes.
     */
    fun reorder(keys: List<String>) {
        if (sources.size < 2) return
        val ordered = SourceOrder.apply(sources, keys)
        if (ordered == sources) return
        val newIndex = sources.indices.associateWith { old -> ordered.indexOf(sources[old]) }
        sources = ordered
        index = newIndex.getValue(index)
        val stillFailed = failed.map { newIndex.getValue(it) }
        failed.clear()
        failed += stillFailed
        _ui.update { it.copy(sourceIndex = index, sourceLabel = labelOf(index), sources = items()) }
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

    /** Play / pause, from the screen, the small player or a remote's key: safe at any moment, even with nothing loaded. */
    fun togglePause() {
        val state = player.playbackState
        when {
            sources.isEmpty() -> Unit // nothing to play (stopped, or not started yet)
            _ui.value.error != null -> retry() // the error card's player was stopped: start over properly
            probeJob?.isActive == true -> Unit // the next attempt starts by itself in a moment
            // Playing, or still loading to play: pause (deciding on isPlaying would "play" again while it loads).
            player.playWhenReady && state != Player.STATE_IDLE && state != Player.STATE_ENDED -> player.pause()
            // Live stopped (paused, halted for the test, left in the background): connect again, at "now".
            _ui.value.isLive && state == Player.STATE_IDLE -> load()
            state == Player.STATE_ENDED -> restartFromBeginning() // a film that played to its end: again from 0:00
            else -> {
                if (!_ui.value.isLive && state == Player.STATE_IDLE) {
                    if (player.mediaItemCount == 0) {
                        load()
                        return
                    }
                    player.prepare()
                }
                player.play()
            }
        }
    }

    /**
     * Where the film or episode is: the player's position, or the last known one while nothing is
     * loaded (between two attempts, on the error card), when the player itself would say 0:00.
     */
    fun position(): Long = if (player.mediaItemCount == 0) positionMs else player.currentPosition

    /** Films and episodes: jumps to [ms], kept inside the video. With nothing loaded, the next attempt starts there. */
    fun seekTo(ms: Long) {
        if (_ui.value.isLive || sources.isEmpty()) return
        val loaded = player.mediaItemCount > 0
        // A stream that cannot seek would start again from its beginning.
        if (loaded && !seekableNow()) return
        val length = player.duration.takeIf { it > 0 } ?: durationMs.takeIf { it > 0 }
        val target = ms.coerceAtLeast(0L).let { if (length != null) it.coerceAtMost(length - 1_000L).coerceAtLeast(0L) else it }
        positionMs = target
        if (loaded) player.seekTo(target)
        _ui.update { it.copy(ended = false) }
    }

    fun seekBy(deltaMs: Long) = seekTo(position() + deltaMs)

    /** Films and episodes: goes back to 0:00 after a resumed start, or after the end. */
    fun restartFromBeginning() {
        positionMs = 0L
        cutAtMs = -1L
        if (player.mediaItemCount > 0) {
            player.seekTo(0L)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
        }
        if (!player.playWhenReady) player.play()
        _ui.update { it.copy(resumedFromMs = null, ended = false) }
    }

    fun dismissResumeNote() {
        _ui.update { it.copy(resumedFromMs = null) }
    }

    /** Position and length of the film or episode playing, for saving where it was left; null for live. */
    fun vodProgress(): Pair<Long, Long>? {
        if (sources.isEmpty() || _ui.value.isLive) return null
        rememberPosition()
        return if (durationMs > 0) positionMs to durationMs else null
    }

    /**
     * The app left the screen. Live: the stream stops, so no sound plays behind the user's back and
     * the provider's connection is free (they count them). Films: stop where they are (the
     * connection is freed too) and go on from there. Either comes back in [onAppStart].
     */
    fun onAppStop() {
        if (!foreground) return
        foreground = false
        if (sources.isEmpty()) return
        val pending = queued
        if (_ui.value.isLive) {
            resumeOnStart = _ui.value.error == null && (player.playWhenReady || pending != null)
            resumeAction = pending
            cancelPending()
            watchJob?.cancel()
            player.stop()
            player.clearMediaItems()
            _ui.update { it.copy(buffering = false, status = null) }
        } else {
            rememberPosition()
            resumeOnStart = _ui.value.error == null && (player.playWhenReady || pending != null)
            if (pending != null) {
                resumeAction = pending
                cancelPending()
            }
            player.pause()
            idleJob?.cancel()
            // The position stays: the player prepares again from the same moment on return.
            if (player.mediaItemCount > 0) player.stop()
            _ui.update { it.copy(buffering = false, status = null) }
        }
    }

    fun onAppStart() {
        if (foreground) return
        foreground = true
        val action = resumeAction
        resumeAction = null
        if (!resumeOnStart || sources.isEmpty()) return
        resumeOnStart = false
        when {
            action != null -> action()
            _ui.value.isLive -> load()
            else -> {
                if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) player.prepare()
                player.play()
            }
        }
    }

    private fun cancelPending() {
        probeJob?.cancel()
        queued = null
    }

    private fun rememberPosition() {
        if (_ui.value.isLive || player.mediaItemCount == 0) return
        if (player.duration > 0) durationMs = player.duration
        val at = player.currentPosition
        if (player.playbackState == Player.STATE_ENDED) {
            // Only a film that got to its end counts as watched: one cut short keeps where it stopped.
            val last = maxOf(positionMs, at)
            positionMs = if (durationMs > 0 && reachedEnd(last, durationMs)) durationMs else last
        } else if (at > 0) {
            positionMs = at
        }
    }

    fun pause() = player.pause()

    fun stop() {
        cancelPending()
        watchJob?.cancel()
        idleJob?.cancel()
        unwatchNetwork()
        player.stop()
        player.clearMediaItems()
        sources = emptyList()
        _ui.value = Ui()
    }

    /** The address of the source being tried, for the connection test. */
    fun currentSourceUrl(): String? = sources.getOrNull(index)?.url

    /** Stops loading but keeps the channel, so its connection is free for a test and Retry still works. */
    fun halt() {
        cancelPending()
        watchJob?.cancel()
        player.stop()
        _ui.update { it.copy(buffering = false, status = null) }
    }

    fun release() {
        scope.cancel()
        unwatchNetwork()
        session.release()
        player.release()
    }

    private fun startSource(i: Int) {
        val source = sources.getOrNull(i) ?: return
        cancelPending()
        reconnects = 0
        droppedFrames = 0
        index = i
        val path = source.url.substringBefore('?').lowercase()
        val format = when {
            path.endsWith(".m3u8") -> Kind.HLS
            path.endsWith(".mpd") -> Kind.DASH
            else -> null
        }
        attempt = Attempt(format = format, userAgent = source.userAgent ?: userAgent, alternates = XtreamUrls.alternates(source.url))
        load()
    }

    private fun load(startMs: Long = C.TIME_UNSET) {
        // Also reached from play / pause after stop(): nothing to load then.
        val source = sources.getOrNull(index) ?: return
        unwatchNetwork()
        idleJob?.cancel()
        // A film that already played continues where it was (a retry, another address, a return to the app).
        val start = if (startMs != C.TIME_UNSET) startMs else if (!_ui.value.isLive && positionMs > 0) positionMs else C.TIME_UNSET
        val http = OkHttpDataSource.Factory(http).setUserAgent(attempt.userAgent).setTransferListener(transfer)
        source.referrer?.let { http.setDefaultRequestProperties(mapOf("Referer" to it)) }
        // Keeps the first bytes of the player's own connection, to explain a failure without asking again.
        val recorder = HeadRecorder()
        val dataSource = DataSource.Factory { TeeDataSource(http.createDataSource(), recorder) }
        val item = MediaItem.Builder()
            .setUri(attempt.url ?: source.url)
            // The title only (the address carries the login): shown by the system's media controls.
            .setMediaMetadata(MediaMetadata.Builder().setTitle(_ui.value.title).build())
            .apply {
                when (attempt.format) {
                    Kind.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                    Kind.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                    Kind.MPEG_TS -> setMimeType(MimeTypes.VIDEO_MP2T)
                    else -> Unit
                }
            }
            .build()
        val main = try {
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
        val mediaSource = if (sideSubtitles.isEmpty()) main else MergingMediaSource(main, *sideSubtitles.map(::subtitleSource).toTypedArray())
        loadedBytes.set(0)
        head = recorder
        lastType = null
        playingSince = 0
        firstFrame = false
        pausedLive = false
        if (_ui.value.ended) _ui.update { it.copy(ended = false) }
        if (start == C.TIME_UNSET) player.setMediaSource(mediaSource) else player.setMediaSource(mediaSource, start)
        player.prepare()
        player.playWhenReady = foreground
        watch()
        val label = labelOf(index) + (attempt.url?.let { " · " + addressLabel() } ?: "")
        _ui.update { it.copy(sourceIndex = index, sourceLabel = label, error = null, status = null, playWhenReady = player.playWhenReady) }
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
     * an address that keeps loading for [stallMs] (a black screen with a spinner tells nobody anything).
     */
    private fun watch() {
        watchJob?.cancel()
        watchJob = scope.launch {
            var waitingSince = SystemClock.elapsedRealtime()
            val live = _ui.value.isLive
            var seenBytes = loadedBytes.get()
            var grewAt = 0L
            while (true) {
                delay(1000)
                val now = SystemClock.elapsedRealtime()
                if (!live && player.isPlaying) rememberPosition()
                val bytes = loadedBytes.get()
                if (bytes > seenBytes) {
                    seenBytes = bytes
                    grewAt = now
                }
                val waiting = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
                // A film that has shown a picture may buffer as long as it needs (a seek in a big file,
                // slow Wi-Fi): only the first start is watched. Live streams are watched all the time.
                if (!waiting || (!live && firstFrame)) {
                    waitingSince = now
                    if (_ui.value.status != null) _ui.update { it.copy(status = null) }
                    continue
                }
                val waited = (now - waitingSince) / 1000
                _ui.update { it.copy(status = "${size(bytes)} geldi · $waited sn") }
                // A live stream that played and is refilling after a gap gets more time while data still arrives.
                val flowing = live && firstFrame && now - grewAt < FLOW_MS
                if (stalled(now - waitingSince, if (live) stallMs else VOD_STALL_MS, flowing)) {
                    giveUp(
                        if (bytes == 0L) "${(now - waitingSince) / 1000} sn boyunca hiç veri gelmedi"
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
    // ------------------------------------------------------------ speed, technical details

    /** Films and series only: live plays at its own pace. */
    fun setSpeed(speed: Float) {
        if (_ui.value.isLive || sources.isEmpty()) return
        val s = speed.coerceIn(0.25f, 3f)
        player.setPlaybackSpeed(s)
        _ui.update { it.copy(speed = s) }
    }

    /** What "Teknik bilgi" shows: the picture, the sound, the connection and the buffer. */
    data class Stats(
        val video: String?,
        val audio: String?,
        val bitrate: String?,
        val connection: String?,
        val bufferSeconds: Long,
        val droppedFrames: Int,
        val source: String?,
    )

    /** The playing video's frames a second, or 0 while unknown (no video yet, or the stream does not say). */
    fun videoFrameRate(): Float = player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f

    fun stats(): Stats {
        val v = player.videoFormat
        val a = player.audioFormat
        val video = v?.let { f ->
            listOfNotNull(
                if (f.width > 0 && f.height > 0) "${f.width}×${f.height}" else null,
                codecName(f.codecs ?: f.sampleMimeType),
                f.frameRate.takeIf { it > 0 }?.let { "%.3g fps".format(Locale.ROOT, it) },
            ).joinToString(" · ").ifEmpty { null }
        }
        val audio = a?.let { f ->
            listOfNotNull(
                codecName(f.codecs ?: f.sampleMimeType),
                f.channelCount.takeIf { it > 0 }?.let { channelsLabel(it) },
                f.sampleRate.takeIf { it > 0 }?.let { "${it / 1000} kHz" },
            ).joinToString(" · ").ifEmpty { null }
        }
        val bitrate = (v?.bitrate ?: Format.NO_VALUE).takeIf { it > 0 }?.let { mbit(it.toLong()) }
        val estimate = DefaultBandwidthMeter.getSingletonInstance(appContext).bitrateEstimate.takeIf { it > 0 }?.let(::mbit)
        val ui = _ui.value
        val source = sources.getOrNull(index)?.let { s ->
            val host = runCatching { s.url.toUri().host }.getOrNull()
            listOfNotNull(ui.sourceLabel.ifEmpty { null }, host).joinToString(" · ").ifEmpty { null }
        }
        return Stats(video, audio, bitrate, estimate, player.totalBufferedDuration / 1000, droppedFrames, source)
    }

    private fun mbit(bps: Long): String = "%.1f Mbit/sn".format(Locale.forLanguageTag("tr"), bps / 1_000_000.0)

    private fun channelsLabel(n: Int): String = when (n) {
        1 -> "mono"
        2 -> "stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "$n kanal"
    }

    private fun codecName(codec: String?): String? {
        val c = codec?.lowercase() ?: return null
        return when {
            c.startsWith("avc") || c.contains("h264") -> "H.264"
            c.startsWith("hev") || c.startsWith("hvc") || c.contains("hevc") || c.contains("h265") -> "H.265"
            c.startsWith("av01") || c.contains("av1") -> "AV1"
            c.startsWith("vp09") || c.contains("vp9") -> "VP9"
            c.contains("mpeg2") || c == "video/mpeg2" -> "MPEG-2"
            c.startsWith("mp4a") || c.contains("aac") -> "AAC"
            c.contains("eac3") || c.startsWith("ec-3") -> "E-AC3"
            c.contains("ac3") || c.startsWith("ac-3") -> "AC3"
            c.contains("dts") -> "DTS"
            c.contains("mpeg") && c.startsWith("audio") -> "MP3"
            c.contains("opus") -> "Opus"
            else -> codec.substringAfter('/')
        }
    }

    // ------------------------------------------------------------ audio and subtitles

    fun selectAudio(id: String) = select(id, C.TRACK_TYPE_AUDIO)

    /** null turns subtitles off. */
    fun selectSubtitle(id: String?) {
        if (id == null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        } else {
            select(id, C.TRACK_TYPE_TEXT)
        }
    }

    /**
     * Adds a subtitle file to the film or episode that is playing and turns it on. The player
     * starts again from the same moment, since Media3 takes side files only when it prepares.
     */
    fun addSubtitle(subtitle: SideSubtitle) {
        if (sources.isEmpty() || _ui.value.isLive) return
        sideSubtitles.removeAll { it.label == subtitle.label }
        sideSubtitles += subtitle
        pendingSubtitle = subtitle.label
        // The reload makes new track groups, so a chosen audio track would fall back to the default.
        pendingAudio = _ui.value.audio.indexOfFirst { it.selected }.takeIf { it >= 0 && _ui.value.audio.size > 1 }
        rememberPosition()
        cancelPending()
        watchJob?.cancel()
        load(positionMs)
    }

    private fun select(id: String, type: Int) {
        val (g, t) = id.split(':').map { it.toIntOrNull() ?: return }
        val group = player.currentTracks.groups.getOrNull(g)?.takeIf { it.type == type } ?: return
        if (t !in 0 until group.length) return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, t))
            .build()
    }

    private fun tracksChanged(tracks: Tracks) {
        val wanted = pendingSubtitle
        if (wanted != null) {
            tracks.groups.forEachIndexed { g, group ->
                if (group.type == C.TRACK_TYPE_TEXT && (0 until group.length).any { group.getTrackFormat(it).label == wanted }) {
                    pendingSubtitle = null
                    val t = (0 until group.length).first { group.getTrackFormat(it).label == wanted }
                    select("$g:$t", C.TRACK_TYPE_TEXT)
                    return // the new selection reports the tracks again
                }
            }
        }
        val audioAt = pendingAudio
        if (audioAt != null && tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }) {
            pendingAudio = null
            var seen = 0
            tracks.groups.forEachIndexed { g, group ->
                if (group.type != C.TRACK_TYPE_AUDIO) return@forEachIndexed
                for (t in 0 until group.length) {
                    if (seen++ == audioAt && !group.isTrackSelected(t)) {
                        select("$g:$t", C.TRACK_TYPE_AUDIO)
                        return // the new selection reports the tracks again
                    }
                }
            }
        }
        val audio = ArrayList<TrackItem>()
        val text = ArrayList<TrackItem>()
        tracks.groups.forEachIndexed { g, group ->
            for (t in 0 until group.length) {
                val format = group.getTrackFormat(t)
                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> audio += TrackItem(
                        id = "$g:$t",
                        label = trackName(format, "Ses ${audio.size + 1}"),
                        detail = listOfNotNull(codecName(format), channels(format.channelCount)).joinToString(" · "),
                        selected = group.isTrackSelected(t),
                        supported = group.isTrackSupported(t),
                    )
                    C.TRACK_TYPE_TEXT -> text += TrackItem(
                        id = "$g:$t",
                        label = trackName(format, "Altyazı ${text.size + 1}"),
                        detail = if (sideSubtitles.any { it.label == format.label }) "dosyadan" else codecName(format).orEmpty(),
                        selected = group.isTrackSelected(t),
                        supported = group.isTrackSupported(t),
                    )
                }
            }
        }
        _ui.update { it.copy(audio = audio, subtitles = text, subtitlesOff = text.none { s -> s.selected }) }
    }

    private fun trackName(format: Format, fallback: String): String {
        val language = format.language?.takeUnless { it == C.LANGUAGE_UNDETERMINED || it.isBlank() }
            ?.let { Locale.forLanguageTag(it).getDisplayLanguage(TURKISH).takeIf { name -> name.isNotBlank() && name != it } }
            ?.replaceFirstChar { it.titlecase(TURKISH) }
        val label = format.label?.trim()?.ifEmpty { null }
        return when {
            label != null && language != null && !label.contains(language, ignoreCase = true) -> "$label ($language)"
            label != null -> label
            language != null -> language
            else -> fallback
        }
    }

    private fun codecName(format: Format): String? = when (val mime = format.sampleMimeType ?: format.codecs) {
        null -> null
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_AC3 -> "AC3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC3"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "DTS"
        MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2 -> "MP3"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_VORBIS -> "Vorbis"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        MimeTypes.APPLICATION_SUBRIP -> "SRT"
        MimeTypes.TEXT_SSA -> "ASS"
        MimeTypes.TEXT_VTT -> "WebVTT"
        MimeTypes.APPLICATION_PGS -> "PGS"
        MimeTypes.APPLICATION_VOBSUB -> "VobSub"
        MimeTypes.APPLICATION_TX3G -> "tx3g"
        MimeTypes.APPLICATION_MEDIA3_CUES -> format.codecs?.let { codecName(format.buildUpon().setSampleMimeType(it).setCodecs(null).build()) }
        else -> mime.substringAfter('/').uppercase()
    }

    private fun channels(count: Int): String? = when (count) {
        Format.NO_VALUE, 0 -> null
        1 -> "mono"
        2 -> "stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "$count kanal"
    }

    /** A side file as its own source, read with the same subtitle parsers Media3 uses for embedded tracks. */
    private fun subtitleSource(subtitle: SideSubtitle): MediaSource {
        val format = Format.Builder()
            .setSampleMimeType(subtitle.mimeType)
            .setLabel(subtitle.label)
            .setId("dosya:${subtitle.label}")
            .build()
        val parsers = DefaultSubtitleParserFactory()
        val extractors = ExtractorsFactory { arrayOf(SubtitleExtractor(parsers.create(format), format)) }
        return ProgressiveMediaSource.Factory(DefaultDataSource.Factory(appContext), extractors)
            .createMediaSource(MediaItem.fromUri(Uri.fromFile(subtitle.file)))
    }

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
            stopForError("Seçtiğin kaynak (${labelOf(index)}) açılmadı.")
            return
        }
        if (!autoFailover && sources.size > 1) {
            stopForError("Kaynak ${labelOf(index)} açılmadı. Başka kaynak için \"Kaynak seç\".")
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
            stopForError(if (sources.size > 1) "${sources.size} kaynağın hiçbiri açılmadı." else "Yayın açılamadı.")
        }
    }

    /** Shows the error card with nothing left running behind it: no connection, no late attempt. */
    private fun stopForError(message: String) {
        rememberPosition()
        cancelPending()
        watchJob?.cancel()
        player.stop()
        player.clearMediaItems()
        _ui.update { it.copy(error = message, failures = failures.toList(), buffering = false, status = null) }
        watchNetwork()
    }

    /**
     * While the error card shows: when the network comes back after it was gone (Wi-Fi back, the
     * modem restarted), try again by itself. A network that was there all along changes nothing.
     */
    private fun watchNetwork() {
        val cm = connectivity ?: return
        if (networkWatch != null) return
        var down = cm.activeNetwork == null
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                scope.launch { down = true }
            }

            override fun onAvailable(network: Network) {
                val self = this
                scope.launch {
                    if (networkWatch !== self || !down) return@launch
                    down = false
                    // In the background it waits for the user: no connection behind their back.
                    if (foreground && _ui.value.error != null && sources.isNotEmpty()) retry()
                }
            }
        }
        networkWatch = callback
        // Called on the system's own thread; the work above goes to the main thread.
        runCatching { cm.registerDefaultNetworkCallback(callback) }.onFailure { networkWatch = null }
    }

    private fun unwatchNetwork() {
        val callback = networkWatch ?: return
        networkWatch = null
        runCatching { connectivity?.unregisterNetworkCallback(callback) }
    }

    /**
     * A film or episode "ended". Over HTTP a dropped connection can look like an end: only one that
     * got near its length counts as watched (and moves on to the next episode); one cut short goes on
     * from where it stopped, and says so if it cannot.
     */
    private fun vodEnded() {
        if (player.duration > 0) durationMs = player.duration
        val last = maxOf(positionMs, player.currentPosition)
        if (durationMs <= 0 || reachedEnd(last, durationMs)) {
            rememberPosition()
            _ui.update { it.copy(ended = true) }
            return
        }
        positionMs = last
        // Cut again at the same place (or too often): the server will not give the rest.
        if (last <= cutAtMs + MIN_VOD_PROGRESS_MS || reconnects >= MAX_RECONNECTS) {
            giveUp("Yayın kesildi: ${timeText(last)} / ${timeText(durationMs)}")
            return
        }
        cutAtMs = last
        reconnects++
        later { load() }
    }

    /**
     * Films: a play that finds the player stopped (after a long pause, the app's return, a headset
     * button) prepares it again from the same moment; a pause that lasts [LONG_PAUSE_MS] stops it,
     * so the provider's connection is not held for nothing.
     */
    private fun vodPlayWhenReady(playWhenReady: Boolean) {
        idleJob?.cancel()
        if (playWhenReady) {
            if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0 && probeJob?.isActive != true) player.prepare()
            return
        }
        idleJob = scope.launch {
            delay(LONG_PAUSE_MS)
            val state = player.playbackState
            if (!player.playWhenReady && player.mediaItemCount > 0 && state != Player.STATE_IDLE && state != Player.STATE_ENDED) {
                rememberPosition()
                player.stop()
            }
        }
    }

    /** False only when the player knows the film cannot seek; while it is still finding out, the last answer stays. */
    private fun seekableNow(): Boolean {
        val timeline = player.currentTimeline
        if (player.mediaItemCount == 0 || timeline.isEmpty) return _ui.value.seekable
        val window = timeline.getWindow(player.currentMediaItemIndex, Timeline.Window())
        return if (window.isPlaceholder) _ui.value.seekable else window.isSeekable
    }

    private fun timeText(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
    }

    /**
     * Runs [next] after a short gap, with the player stopped: the provider gets time to count the
     * closed connection as closed, and its firewall does not see a burst of requests.
     */
    private fun later(next: () -> Unit) {
        rememberPosition()
        cancelPending()
        watchJob?.cancel()
        player.stop() // reports "idle" at once: show the wait after that
        player.clearMediaItems() // the play button must not reopen the address that just failed
        _ui.update { it.copy(buffering = true, status = "Sıradaki deneme ${ATTEMPT_GAP_MS / 1000} sn sonra") }
        queued = next
        probeJob = scope.launch {
            delay(ATTEMPT_GAP_MS)
            queued = null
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

    private fun labelOf(i: Int): String = labelOf(sources, i)

    private fun items(): List<SourceItem> = itemsOf(sources, failed)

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

    companion object {
        private val TURKISH: Locale = Locale.forLanguageTag("tr")
        private val SESSION_IDS = AtomicInteger()
        private const val STALL_MS = 25_000L
        /** New bytes within this time count as data still arriving. */
        private const val FLOW_MS = 4_000L
        /** A paused film is stopped after this long (its place is kept). */
        private const val LONG_PAUSE_MS = 5 * 60_000L
        /** A film cut again within this much of the last cut made no progress. */
        private const val MIN_VOD_PROGRESS_MS = 5_000L
        /** A film's first start from a big file (or from the middle of one) may take longer. */
        private const val VOD_STALL_MS = 45_000L
        private const val ATTEMPT_GAP_MS = 3_000L
        private const val RETRY_GAP_MS = 3_000L
        /** Broadcast streams often lack IDR frames and access unit delimiters: without these, Media3 waits forever. */
        private const val TS_FLAGS = DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
            DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        private const val MIN_REAL_PLAY_MS = 20_000L
        private const val RECONNECT_RESET_MS = 120_000L
        private const val MAX_RECONNECTS = 5
        private val DRM_ERRORS = 6000..6999
        private val UNREADABLE = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        )

        private fun labelOf(sources: List<Source>, i: Int): String = sources[i].label.ifEmpty { "Kaynak ${i + 1}" }

        /**
         * A film that stopped at [lastMs] of [durationMs] got to its end: the last 7 % or minute, the
         * credits (the same rule as "watched" in SettingsStore's WatchProgress).
         */
        internal fun reachedEnd(lastMs: Long, durationMs: Long): Boolean =
            durationMs > 0 && durationMs - lastMs <= maxOf(durationMs * 7 / 100, 60_000L)

        /**
         * A stall of [waitedMs] is given up at [limitMs]; while bytes still arrive ([flowing]) it may
         * last twice as long: a live stream refilling its buffer after a gap is not a dead one.
         */
        internal fun stalled(waitedMs: Long, limitMs: Long, flowing: Boolean): Boolean =
            waitedMs >= limitMs && (!flowing || waitedMs >= 2 * limitMs)

        /** [sources] as the Kaynaklar screen lists them: no login in the name, the server without the address. */
        fun itemsOf(sources: List<Source>, failed: Set<Int> = emptySet()): List<SourceItem> = sources.mapIndexed { i, s ->
            SourceItem(
                label = labelOf(sources, i),
                name = XtreamUrls.mask(s.originalName, s.url),
                host = s.url.toHttpUrlOrNull()?.host.orEmpty(),
                key = SourceKey.of(s.url),
                failed = i in failed,
            )
        }
    }
}

/**
 * How much is loaded before playback starts and after a stall. Quick start is Media3's own;
 * the others wait longer at the start so that a slow server stalls less afterwards. Their memory
 * is capped ([BUFFER_BYTES]): minutes of a high bitrate would not fit an Android TV's memory, and
 * reaching the cap also lets playback start.
 */
@OptIn(UnstableApi::class)
private fun loadControl(level: Int): LoadControl = when (level) {
    1 -> DefaultLoadControl.Builder().setBufferDurationsMs(50_000, 90_000, 5_000, rebufferMs(1).toInt()).setTargetBufferBytes(BUFFER_BYTES).build()
    2 -> DefaultLoadControl.Builder().setBufferDurationsMs(90_000, 180_000, 10_000, rebufferMs(2).toInt()).setTargetBufferBytes(BUFFER_BYTES).build()
    else -> DefaultLoadControl()
}

/** How much a stalled stream loads again before it goes on, per Tampon level. */
@OptIn(UnstableApi::class)
private fun rebufferMs(level: Int): Long = when (level) {
    1 -> 10_000L
    2 -> 20_000L
    else -> DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS.toLong()
}

private const val BUFFER_BYTES = 64 * 1024 * 1024
