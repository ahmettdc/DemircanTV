package com.demircantv.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.demircantv.app.DemircanApp
import com.demircantv.app.data.ImportState
import com.demircantv.app.data.PlaylistConfig
import com.demircantv.app.data.SourceKind
import com.demircantv.app.data.XtreamAccount
import com.demircantv.app.data.XtreamInfo
import com.demircantv.app.player.ConnectionTest
import com.demircantv.app.player.PlayerController
import com.demircantv.core.library.Episode
import com.demircantv.core.library.Library
import com.demircantv.core.library.Movie
import com.demircantv.core.library.Series
import com.demircantv.core.merge.Channel
import com.demircantv.core.util.SourceKey
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Loading : Screen
    data object Onboarding : Screen
    data object Import : Screen
    data object Home : Screen
    data object Player : Screen
    data class SeriesDetail(val seriesId: String) : Screen
}

enum class HomeTab { LIVE, MOVIES, SERIES, SETTINGS }

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as DemircanApp).container
    private val settings = container.settings
    private val repo = container.playlists

    val player = PlayerController(app, container.http, container.userAgent)

    /** The connection test's report while it is open; null when closed. */
    data class TestReport(val lines: List<String>, val running: Boolean)

    private val _test = MutableStateFlow<TestReport?>(null)
    val test: StateFlow<TestReport?> = _test.asStateFlow()
    private var testJob: Job? = null

    /** Stops the channel (freeing its connection) and tests its current source from this device. */
    fun startTest() {
        val url = player.currentSourceUrl() ?: return
        val title = player.ui.value.title
        player.halt()
        testJob?.cancel()
        _test.value = TestReport(emptyList(), running = true)
        testJob = viewModelScope.launch {
            try {
                ConnectionTest(container.userAgent).run(url, title) { line ->
                    _test.update { it?.copy(lines = it.lines + line) }
                }
            } finally {
                _test.update { it?.copy(running = false) }
            }
        }
    }

    fun closeTest() {
        testJob?.cancel()
        _test.value = null
    }

    val library: StateFlow<Library?> = repo.library
    val importState: StateFlow<ImportState> = repo.importState
    val account: StateFlow<XtreamInfo?> = repo.account
    val playlist: StateFlow<PlaylistConfig?> =
        settings.playlist.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val favorites: StateFlow<Set<String>> =
        settings.favorites.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    /** Channel id → key of the source the user wants tried first (see [SourceKey]). */
    val preferredSources: StateFlow<Map<String, String>> =
        settings.preferredSources.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    var screen by mutableStateOf<Screen>(Screen.Loading)
        private set
    var tab by mutableStateOf(HomeTab.LIVE)
    var currentChannelId by mutableStateOf<String?>(null)
        private set

    private var returnTo: Screen = Screen.Home

    init {
        viewModelScope.launch {
            val config = settings.playlist.first()
            when {
                config == null -> screen = Screen.Onboarding
                repo.loadCached(config) -> {
                    screen = Screen.Home
                    resumeLastChannel()
                    if (config.refreshOnStart) repo.refresh(config)
                }
                else -> {
                    screen = Screen.Import
                    repo.refresh(config)
                }
            }
        }
    }

    // ---------------------------------------------------------------- playlist

    fun saveXtream(name: String, server: String, user: String, pass: String, refreshOnStart: Boolean) {
        val account = XtreamAccount(server, user.trim(), pass.trim())
        savePlaylist(name, account.apiUrl, SourceKind.XTREAM, refreshOnStart)
    }

    fun savePlaylist(name: String, source: String, kind: SourceKind, refreshOnStart: Boolean) {
        val config = PlaylistConfig(name.trim().ifEmpty { "Listem" }, source.trim(), kind, refreshOnStart)
        screen = Screen.Import
        viewModelScope.launch {
            settings.savePlaylist(config)
            repo.refresh(config)
        }
    }

    fun refreshNow() {
        val config = playlist.value ?: return
        screen = Screen.Import
        viewModelScope.launch { repo.refresh(config) }
    }

    fun finishImport() {
        screen = Screen.Home
        if (currentChannelId == null) viewModelScope.launch { resumeLastChannel() }
    }

    fun changePlaylist() {
        screen = Screen.Onboarding
    }

    // ---------------------------------------------------------------- playback

    fun playChannel(channel: Channel, fullscreen: Boolean = false) {
        playChannel(channel, preferredSources.value, fullscreen)
    }

    private fun playChannel(channel: Channel, preferred: Map<String, String>, fullscreen: Boolean) {
        currentChannelId = channel.id
        // The chosen source goes first; the rest keep the quality order.
        val sources = preferred[channel.id]?.let { key -> channel.sources.sortedBy { if (SourceKey.of(it.url) == key) 0 else 1 } }
            ?: channel.sources
        player.play(channel.name, sources, live = true)
        viewModelScope.launch { settings.setLastChannel(channel.id) }
        if (fullscreen) openPlayer()
    }

    var sourcePickerOpen by mutableStateOf(false)
        private set

    fun openSourcePicker() {
        if (player.ui.value.sourceCount > 1) sourcePickerOpen = true
    }

    fun closeSourcePicker() {
        sourcePickerOpen = false
    }

    /** Plays source [i] of the current channel now (see [PlayerController.switchTo]). */
    fun switchSource(i: Int) = player.switchTo(i)

    /** Makes source [key] the first one tried on the current channel, or forgets that if it already is. */
    fun togglePreferredSource(key: String) {
        val channelId = currentChannelId ?: return
        val next = if (preferredSources.value[channelId] == key) null else key
        viewModelScope.launch { settings.setPreferredSource(channelId, next) }
    }

    fun playMovie(movie: Movie) {
        currentChannelId = null
        player.play(movie.title, listOf(movie.source), live = false)
        openPlayer()
    }

    fun playEpisode(series: Series, episode: Episode) {
        currentChannelId = null
        player.play("${series.title} · S${episode.season} B${episode.number}", listOf(episode.source), live = false)
        openPlayer()
    }

    fun openFullscreen() {
        if (player.ui.value.active) openPlayer()
    }

    /** Next (+1) or previous (-1) channel in list order. */
    fun zap(delta: Int) {
        val channels = library.value?.channels ?: return
        if (channels.isEmpty()) return
        val i = channels.indexOfFirst { it.id == currentChannelId }
        val next = if (i < 0) channels.first() else channels[(i + delta).mod(channels.size)]
        playChannel(next)
    }

    fun toggleFavorite(channelId: String) {
        viewModelScope.launch { settings.toggleFavorite(channelId) }
    }

    fun openSeries(series: Series) {
        screen = Screen.SeriesDetail(series.id)
        if (series.xtreamId != null && series.episodes.isEmpty()) loadEpisodes(series.id)
    }

    /** The Xtream series whose episodes are being fetched, and the last fetch's error. */
    var episodesLoading by mutableStateOf<String?>(null)
        private set
    var episodesError by mutableStateOf<String?>(null)
        private set

    fun loadEpisodes(seriesId: String) {
        val account = playlist.value?.xtream ?: return
        episodesError = null
        episodesLoading = seriesId
        viewModelScope.launch {
            val result = repo.loadEpisodes(account, seriesId)
            if (episodesLoading == seriesId) episodesLoading = null
            episodesError = result.exceptionOrNull()?.message
        }
    }

    // ---------------------------------------------------------------- navigation

    val canGoBack: Boolean
        get() = when (screen) {
            Screen.Player, is Screen.SeriesDetail -> true
            Screen.Home -> tab != HomeTab.LIVE
            Screen.Onboarding -> playlist.value != null
            Screen.Import -> library.value != null
            Screen.Loading -> false
        }

    fun back() {
        when (screen) {
            Screen.Player -> {
                if (!player.ui.value.isLive) player.stop() // films stop; live keeps playing in the small player
                screen = returnTo
            }
            is Screen.SeriesDetail -> screen = Screen.Home
            Screen.Home -> tab = HomeTab.LIVE
            Screen.Onboarding, Screen.Import -> screen = Screen.Home
            Screen.Loading -> Unit
        }
    }

    fun onBackground() = player.pause()

    override fun onCleared() {
        player.release()
    }

    private fun openPlayer() {
        if (screen != Screen.Player) returnTo = screen
        screen = Screen.Player
    }

    private suspend fun resumeLastChannel() {
        val id = settings.lastChannel.first() ?: return
        val channel = library.value?.channels?.firstOrNull { it.id == id } ?: return
        playChannel(channel, settings.preferredSources.first(), fullscreen = false)
    }
}
