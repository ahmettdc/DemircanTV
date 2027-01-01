package com.demircantv.app.ui

import java.io.IOException
import java.io.File
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.demircantv.core.util.SubtitleText
import androidx.media3.common.MimeTypes
import android.provider.OpenableColumns
import android.net.Uri
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import com.demircantv.app.data.LibraryChoices
import com.demircantv.app.data.LookPrefs
import com.demircantv.app.data.PlayerPrefs
import com.demircantv.app.data.Updater
import com.demircantv.core.classify.GroupOverride
import androidx.lifecycle.viewModelScope
import com.demircantv.app.DemircanApp
import com.demircantv.app.data.ImportState
import com.demircantv.app.data.PlaylistConfig
import com.demircantv.app.data.SourceKind
import com.demircantv.app.data.WatchProgress
import com.demircantv.app.data.XtreamAccount
import com.demircantv.app.data.XtreamInfo
import com.demircantv.app.player.ConnectionTest
import com.demircantv.app.player.PlayerController
import com.demircantv.core.library.Episode
import com.demircantv.core.library.Library
import com.demircantv.core.library.Movie
import com.demircantv.core.library.Series
import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.Source
import com.demircantv.core.util.SourceKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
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

/** The parts of Settings (screen 17), in the order of its side list. */
enum class SettingsSection(val title: String, val subtitle: String) {
    LISTS("Listeler", "Liste adresi, yenileme"),
    GROUPS("Gruplar", "Canlı, film, dizi türü ve gizleme"),
    PLAYER("Oynatıcı", "Devam, kaynak geçişi, kare hızı"),
    LOOK("Görünüm", "Kanal numaraları, liste yoğunluğu"),
    SYNC("Eşitleme", "TV ile · 2. aşama"),
    ABOUT("Hakkında", "Sürüm ve otomatik güncelleme"),
}

/**
 * [saved] keeps the tab, the open series and the film or episode playing for when Android closes
 * the app in the background and the user comes back to it.
 */
class MainViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {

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
    val choices: StateFlow<LibraryChoices> = settings.choices.stateIn(viewModelScope, SharingStarted.Eagerly, LibraryChoices())
    val playerPrefs: StateFlow<PlayerPrefs> = settings.playerPrefs.stateIn(viewModelScope, SharingStarted.Eagerly, PlayerPrefs())
    val lookPrefs: StateFlow<LookPrefs> = settings.lookPrefs.stateIn(viewModelScope, SharingStarted.Eagerly, LookPrefs())
    val autoUpdate: StateFlow<Boolean> = settings.autoUpdate.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    /** Null until read: the gesture help must not flash up before the stored answer is known. */
    val gesturesSeen: StateFlow<Boolean?> = settings.gesturesSeen.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val updater = container.updater

    var screen by mutableStateOf<Screen>(Screen.Loading)
        private set
    private var tabState by mutableStateOf(saved.get<String>(KEY_TAB)?.let { n -> HomeTab.entries.firstOrNull { it.name == n } } ?: HomeTab.LIVE)
    var tab: HomeTab
        get() = tabState
        set(value) {
            tabState = value
            saved[KEY_TAB] = value.name
        }
    var currentChannelId by mutableStateOf<String?>(null)
        private set

    private var returnTo: Screen = Screen.Home
    private var refreshJob: Job? = null
    /** The list saved before a new one, while the new one has not loaded: "Eski listeyle devam et" goes back to it. */
    private var previousConfig: PlaylistConfig? = null

    /** Film or episode id → where it was left. */
    val watchProgress: StateFlow<Map<String, WatchProgress>> =
        settings.watchProgress.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    /** The film or episode playing, for saving where it was left. */
    private var playingVodId: String? = null

    init {
        viewModelScope.launch {
            // The library is built with the group types chosen in Settings, and rebuilt when they change.
            repo.choices = settings.choices.first()
            settings.choices.collect { repo.applyChoices(it) }
        }
        viewModelScope.launch {
            playerPrefs.collect { prefs ->
                player.autoFailover = prefs.autoFailover
                player.matchFrameRate(prefs.matchFrameRate)
            }
        }
        viewModelScope.launch {
            // At start and then about once a day while the app stays open.
            while (true) {
                if (settings.autoUpdate.first() && System.currentTimeMillis() - settings.updateCheckedAt.first() > UPDATE_EVERY_MS) {
                    checkForUpdate()
                }
                delay(UPDATE_LOOK_MS)
            }
        }
        viewModelScope.launch {
            repo.choices = settings.choices.first()
            val config = settings.playlist.first()
            when {
                config == null -> screen = Screen.Onboarding
                repo.loadCached(config) -> {
                    screen = Screen.Home
                    if (!restoreAfterRestart()) resumeLastChannel()
                    if (config.refreshOnStart) startRefresh(config)
                }
                else -> {
                    screen = Screen.Import
                    startRefresh(config)
                }
            }
        }
    }

    /**
     * Back after Android closed the app: the film or episode that was playing starts again where it
     * was left, or the series that was open opens. False when there was neither.
     */
    private fun restoreAfterRestart(): Boolean {
        val lib = library.value ?: return false
        saved.get<String>(KEY_EPISODE)?.split('\t')?.takeIf { it.size == 2 }?.let { (seriesId, episodeId) ->
            val series = lib.series.firstOrNull { it.id == seriesId }
            val episode = series?.episodes?.firstOrNull { it.id == episodeId }
            if (series != null && episode != null) {
                playEpisode(series, episode)
                return true
            }
        }
        saved.get<String>(KEY_MOVIE)?.let { id ->
            lib.movies.firstOrNull { it.id == id }?.let {
                playMovie(it)
                return true
            }
        }
        saved.get<String>(KEY_SERIES)?.let { id ->
            lib.series.firstOrNull { it.id == id }?.let {
                openSeries(it)
                return true
            }
        }
        return false
    }

    /** A new refresh replaces the one running: its download stops and it changes nothing. */
    private fun startRefresh(config: PlaylistConfig) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch { repo.refresh(config) }
    }

    // ---------------------------------------------------------------- playlist

    fun saveXtream(name: String, server: String, user: String, pass: String, refreshOnStart: Boolean) {
        val account = XtreamAccount(server, user.trim(), pass.trim())
        savePlaylist(name, account.apiUrl, SourceKind.XTREAM, refreshOnStart)
    }

    fun savePlaylist(name: String, source: String, kind: SourceKind, refreshOnStart: Boolean) {
        val config = PlaylistConfig(name.trim().ifEmpty { "Listem" }, source.trim(), kind, refreshOnStart)
        val old = playlist.value
        if (old != null && (old.source != config.source || old.kind != config.kind)) {
            if (previousConfig == null) previousConfig = old
            // The old list's stream must not keep playing (and holding a connection) under the new list.
            stopPlayback()
        }
        screen = Screen.Import
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            try {
                settings.savePlaylist(config)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                repo.reportFailure("Liste bu cihaza kaydedilemedi. Uygulamayı yeniden başlatıp tekrar dene.")
                return@launch
            }
            if (repo.refresh(config)) previousConfig = null
        }
    }

    fun refreshNow() {
        val config = playlist.value ?: return
        screen = Screen.Import
        if (refreshJob?.isActive == true && repo.importState.value is ImportState.Running) return // already on it
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch { if (repo.refresh(config)) previousConfig = null }
    }

    fun finishImport() {
        val old = previousConfig
        if (old != null && repo.importState.value is ImportState.Failed && library.value != null) {
            // The new list did not load: go on with the old one, under its own name and address.
            previousConfig = null
            viewModelScope.launch { settings.savePlaylist(old) }
        }
        screen = Screen.Home
        if (currentChannelId == null) viewModelScope.launch { resumeLastChannel() }
    }

    fun changePlaylist() {
        stopPlayback() // the form has no player: the stream must not play on unseen
        screen = Screen.Onboarding
    }

    // ---------------------------------------------------------------- playback

    fun playChannel(channel: Channel, fullscreen: Boolean = false) {
        playChannel(channel, preferredSources.value, fullscreen)
    }

    private fun playChannel(channel: Channel, preferred: Map<String, String>, fullscreen: Boolean) {
        saveProgress()
        forgetVod()
        playingVodId = null
        currentEpisode = null
        currentChannelId = channel.id
        // The chosen source goes first; the rest keep the quality order.
        val sources = preferred[channel.id]?.let { key -> channel.sources.sortedBy { if (SourceKey.of(it.url) == key) 0 else 1 } }
            ?: channel.sources
        player.play(channel.name, sources, live = true)
        viewModelScope.launch { settings.setLastChannel(channel.id) }
        if (fullscreen) openPlayer()
    }

    var tracksOpen by mutableStateOf(false)
        private set
    /** Why the last subtitle file could not be added; null when it worked or none was tried. */
    var subtitleError by mutableStateOf<String?>(null)
        private set
    var subtitleBusy by mutableStateOf(false)
        private set

    fun openTracks() {
        subtitleError = null
        tracksOpen = true
    }

    fun closeTracks() {
        tracksOpen = false
    }

    /** Reads a subtitle file the user picked, fixes its encoding and adds it to what is playing. */
    fun addSubtitle(uri: Uri) {
        val app = getApplication<Application>()
        subtitleError = null
        subtitleBusy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = app.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    } ?: uri.lastPathSegment ?: "altyazı"
                    val bytes = resolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            if (out.size() > SubtitleText.MAX_BYTES) break
                        }
                        out.toByteArray()
                    } ?: throw IOException("Dosya açılamadı.")
                    val prepared = SubtitleText.prepare(bytes, name)
                    val dir = File(app.cacheDir, SUBTITLE_DIR).apply { mkdirs() }
                    val file = File(dir, "${System.currentTimeMillis()}.${prepared.format.extension}")
                    file.writeText(prepared.text)
                    val mime = when (prepared.format) {
                        SubtitleText.Format.SRT -> MimeTypes.APPLICATION_SUBRIP
                        SubtitleText.Format.VTT -> MimeTypes.TEXT_VTT
                        SubtitleText.Format.SSA -> MimeTypes.TEXT_SSA
                        SubtitleText.Format.TTML -> MimeTypes.APPLICATION_TTML
                    }
                    PlayerController.SideSubtitle(file, mime, name.substringBeforeLast('.').ifEmpty { name })
                }
            }
            subtitleBusy = false
            result.onSuccess {
                player.addSubtitle(it)
                tracksOpen = false
            }.onFailure { e ->
                subtitleError = when (e) {
                    is SubtitleText.UnsupportedSubtitleException -> e.message
                    is SecurityException -> "Dosyayı okuma izni yok."
                    else -> e.message ?: "Altyazı eklenemedi."
                }
            }
        }
    }

    private fun clearSubtitleFiles() {
        val dir = File(getApplication<Application>().cacheDir, SUBTITLE_DIR)
        viewModelScope.launch(Dispatchers.IO) { dir.deleteRecursively() }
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
        playVod(movie.id, movie.title, movie.source)
        saved[KEY_MOVIE] = movie.id
    }

    fun playEpisode(series: Series, episode: Episode) {
        playVod(episode.id, "${series.title} · S${episode.season} B${episode.number}", episode.source)
        currentEpisode = series.id to episode.id
        saved[KEY_EPISODE] = "${series.id}\t${episode.id}"
    }

    /** The series and episode playing, for "Sonraki bölüm". */
    var currentEpisode by mutableStateOf<Pair<String, String>?>(null)
        private set

    /** The episode after the one playing, in season order; null at the series' end or for films. */
    fun nextEpisode(): Pair<Series, Episode>? {
        val (seriesId, episodeId) = currentEpisode ?: return null
        val series = library.value?.series?.firstOrNull { it.id == seriesId } ?: return null
        val i = series.episodes.indexOfFirst { it.id == episodeId }
        return series.episodes.getOrNull(i + 1)?.takeIf { i >= 0 }?.let { series to it }
    }

    fun playNextEpisode() {
        val (series, episode) = nextEpisode() ?: return
        playEpisode(series, episode)
    }

    private fun playVod(id: String, title: String, source: Source) {
        saveProgress()
        clearSubtitleFiles()
        currentChannelId = null
        currentEpisode = null
        forgetVod()
        playingVodId = id
        val startMs = if (playerPrefs.value.resume) watchProgress.value[id]?.resumeAtMs ?: 0L else 0L
        player.play(title, listOf(source), live = false, startMs = startMs)
        openPlayer()
    }

    /** Saves where the film or episode playing was left. */
    private fun saveProgress() {
        val id = playingVodId ?: return
        val (position, length) = player.vodProgress() ?: return
        viewModelScope.launch { settings.saveProgress(id, position, length) }
    }

    /** Stops whatever plays (the mini player's ✕ too). */
    fun stopPlayback() {
        saveProgress()
        forgetVod()
        playingVodId = null
        currentEpisode = null
        currentChannelId = null
        player.stop()
    }

    fun openFullscreen() {
        if (player.ui.value.active) openPlayer()
    }

    /** Next (+1) or previous (-1) channel in list order. */
    fun zap(delta: Int) {
        val channels = library.value?.channels ?: return
        if (channels.isEmpty()) return
        // In the order the live list shows (its group, favourites or search), when the channel is in it.
        val shown = zapOrder.takeIf { currentChannelId in it }?.let { ids ->
            val byId = channels.associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }
        val order = shown ?: channels
        val i = order.indexOfFirst { it.id == currentChannelId }
        val next = if (i < 0) order.first() else order[(i + delta).mod(order.size)]
        playChannel(next)
    }

    /** The channel ids the live list shows, in order (see [zap]). */
    private var zapOrder: List<String> = emptyList()

    /** The live list's chosen group (null: all, [FAVORITES_GROUP]: favourites), shared with the channel drawer. */
    private var liveGroupState by mutableStateOf(saved.get<String>(KEY_LIVE_GROUP))
    var liveGroup: String?
        get() = liveGroupState
        set(value) {
            liveGroupState = value
            saved[KEY_LIVE_GROUP] = value
        }

    /** A channel picked in the full-screen drawer: it plays there, and next / previous follow the drawer's list. */
    fun playFromDrawer(channel: Channel, group: String?, shown: List<Channel>) {
        liveGroup = group
        zapOrder = shown.map { it.id }
        playChannel(channel, fullscreen = true)
    }

    fun setZapOrder(ids: List<String>) {
        zapOrder = ids
    }

    fun toggleFavorite(channelId: String) {
        viewModelScope.launch { settings.toggleFavorite(channelId) }
    }

    private fun forgetVod() {
        saved.remove<String>(KEY_MOVIE)
        saved.remove<String>(KEY_EPISODE)
    }

    fun openSeries(series: Series) {
        screen = Screen.SeriesDetail(series.id)
        saved[KEY_SERIES] = series.id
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
                if (!player.ui.value.isLive) stopPlayback() // films stop (where they were is kept); live keeps playing in the small player
                screen = returnTo
            }
            is Screen.SeriesDetail -> {
                saved.remove<String>(KEY_SERIES)
                screen = Screen.Home
            }
            Screen.Home -> tab = HomeTab.LIVE
            Screen.Onboarding, Screen.Import -> screen = Screen.Home
            Screen.Loading -> Unit
        }
    }

    /** The app left the screen: live streams stop (no hidden sound, no held connection), films pause. */
    fun onBackground() {
        saveProgress()
        val idle = !player.ui.value.active
        player.onAppStop()
        updater.foreground = false
        // "Sonra" on a downloaded update: leaving the app with nothing playing is the moment.
        if (idle) updater.installIfWaiting()
    }

    fun onForeground() {
        updater.foreground = true
        player.onAppStart()
    }

    // ---------------------------------------------------------------- settings

    var settingsSection by mutableStateOf<SettingsSection?>(null)

    /** Full-screen video: fit (bars) or fill (cropped), switched by pinching. */
    var fillVideo by mutableStateOf(false)

    fun setGroupType(group: String, type: GroupOverride?) {
        viewModelScope.launch { settings.setGroupType(group, type) }
    }

    fun savePlayerPrefs(prefs: PlayerPrefs) {
        viewModelScope.launch { settings.savePlayerPrefs(prefs) }
    }

    fun saveLookPrefs(prefs: LookPrefs) {
        viewModelScope.launch { settings.saveLookPrefs(prefs) }
    }

    fun setRefreshOnStart(on: Boolean) {
        viewModelScope.launch { settings.setRefreshOnStart(on) }
    }

    fun setGesturesSeen(seen: Boolean) {
        viewModelScope.launch { settings.setGesturesSeen(seen) }
    }

    fun setAutoUpdate(on: Boolean) {
        viewModelScope.launch {
            settings.setAutoUpdate(on)
            if (on) checkForUpdate()
        }
    }

    fun checkForUpdate() {
        val job = updater.checkAndDownload() ?: return
        viewModelScope.launch {
            job.join()
            // A failed look (no internet) is tried again within the hour, not after a day.
            val s = updater.state.value
            if (s is Updater.State.UpToDate || s is Updater.State.Ready) settings.setUpdateCheckedAt(System.currentTimeMillis())
        }
    }

    /** "Şimdi kur": the stream stops first, then the app is replaced. */
    fun installUpdate() {
        saveProgress()
        stopPlayback()
        updater.install()
    }

    fun openUpdate() {
        tab = HomeTab.SETTINGS
        settingsSection = SettingsSection.ABOUT
        screen = Screen.Home
    }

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

    // ---------------------------------------------------------------- picture in picture

    /** Set by the activity: the app is a small window over others (screen 23) and shows only the video. */
    var inPictureInPicture by mutableStateOf(false)

    /** Leaving the app turns the video into a small window only while something plays. */
    val wantsPictureInPicture: Boolean
        get() {
            val ui = player.ui.value
            return ui.active && ui.error == null && player.player.playWhenReady
        }

    companion object {
        /** The "Favoriler" chip's key among the group names. */
        const val FAVORITES_GROUP = "\u0000fav"
        private const val UPDATE_EVERY_MS = 20 * 60 * 60 * 1000L
        private const val UPDATE_LOOK_MS = 60 * 60 * 1000L
        private const val SUBTITLE_DIR = "subtitles"
        private const val KEY_TAB = "tab"
        private const val KEY_LIVE_GROUP = "live_group"
        private const val KEY_SERIES = "series"
        private const val KEY_MOVIE = "movie"
        private const val KEY_EPISODE = "episode"
    }
}
