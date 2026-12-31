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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One ExoPlayer for the whole app. Plays a channel's sources in order: when one fails it moves
 * to the next (FHD → HD → SD); when all fail it reports what each one said.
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

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build()

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private var sources: List<Source> = emptyList()
    private var index = 0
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
        index = 0
        failures.clear()
        _ui.value = Ui(title = title, isLive = live, sourceCount = sources.size)
        start()
    }

    fun retry() {
        if (sources.isEmpty()) return
        index = 0
        failures.clear()
        _ui.update { it.copy(error = null, failures = emptyList()) }
        start()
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
        player.stop()
        player.clearMediaItems()
        sources = emptyList()
        _ui.value = Ui()
    }

    fun release() = player.release()

    private fun start() {
        val source = sources[index]
        val dataSource = OkHttpDataSource.Factory(http).setUserAgent(source.userAgent ?: userAgent)
        source.referrer?.let { dataSource.setDefaultRequestProperties(mapOf("Referer" to it)) }
        val item = MediaItem.Builder()
            .setUri(source.url)
            .apply {
                if (source.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                    setMimeType(MimeTypes.APPLICATION_M3U8)
                }
            }
            .build()
        player.setMediaSource(DefaultMediaSourceFactory(dataSource).createMediaSource(item))
        player.prepare()
        player.playWhenReady = true
        _ui.update { it.copy(sourceIndex = index, sourceLabel = labelOf(index), error = null) }
    }

    private fun handleError(error: PlaybackException) {
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        if (sources.isEmpty()) return
        failures += Failure(clock.format(Date()), labelOf(index), reason(error))
        if (index + 1 < sources.size) {
            index++
            start()
        } else {
            val message = if (sources.size > 1) "${sources.size} kaynağın hiçbiri açılmadı." else "Yayın açılamadı."
            _ui.update { it.copy(error = message, failures = failures.toList(), buffering = false) }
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
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            -> "Yayın biçimi okunamadı"
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> "Bu cihaz yayının biçimini çözemiyor"
            else -> e.errorCodeName
        }
    }
}
