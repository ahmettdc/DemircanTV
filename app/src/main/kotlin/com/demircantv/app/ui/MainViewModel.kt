package com.demircantv.app.ui

import com.demircantv.app.data.ListTransfer
import java.io.IOException
import java.io.File
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.demircantv.core.util.SubtitleShift
import com.demircantv.core.util.SubtitleText
import androidx.media3.common.MimeTypes
import android.provider.OpenableColumns
import android.net.Uri
import androidx.core.content.edit
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import com.demircantv.app.data.LibraryChoices
import com.demircantv.app.data.LookPrefs
import com.demircantv.app.data.PlayerPrefs
import com.demircantv.app.data.Updater
import com.demircantv.core.library.CategoryEdits
import com.demircantv.core.library.ParentalLock
import com.demircantv.core.library.PinCode
import com.demircantv.app.data.ParentalPrefs
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withTimeoutOrNull
import com.demircantv.core.merge.SourceOrder
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import androidx.lifecycle.viewModelScope
import com.demircantv.app.DemircanApp
import com.demircantv.app.BuildConfig
import com.demircantv.app.data.Backup
import com.demircantv.app.data.ImportState
import com.demircantv.app.data.ReminderAlarms
import com.demircantv.app.data.Reminder
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.collectLatest
import com.demircantv.core.epg.Programme
import com.demircantv.core.epg.Guide
import com.demircantv.app.data.EpgOrigin
import com.demircantv.app.data.EpgPlan
import com.demircantv.app.data.EpgRepository
import com.demircantv.app.data.EpgPrefs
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Loading : Screen
    data object Onboarding : Screen
    data object Import : Screen
    /** Canlı TV, Filmler or Diziler: where a fresh start begins. */
    data object Start : Screen
    data object Home : Screen
    data object Player : Screen
    data class SeriesDetail(val seriesId: String) : Screen
}

enum class HomeTab { LIVE, MOVIES, SERIES, GUIDE, SETTINGS }

/** The parts of Settings (screen 17), in the order of its side list. */
enum class SettingsSection(val title: String, val subtitle: String) {
    LISTS("Listeler", "Listeler, yenileme"),
    GROUPS("Kategoriler", "Kendi kategorilerin, gizleme"),
    PLAYER("Oynatıcı", "Devam, tampon, altyazı görünümü"),
    GUIDE("Rehber", "Yayın akışı adresi, saat farkı"),
    PARENTAL("Ebeveyn kilidi", "PIN ile grup kilitle"),
    LOOK("Görünüm", "Kanal numaraları, liste yoğunluğu, ölçek"),
    BACKUP("Yedek", "Ayarları dosyaya kaydet, geri yükle"),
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
    /** The list downloading is the first one added (none on screen before): "İzlemeye başla" opens the start screen. */
    private var firstImport = false

    /** The buffer is chosen when the player is made, so its setting is kept where it can be read at once. */
    private val boot = app.getSharedPreferences(BOOT_PREFS, android.content.Context.MODE_PRIVATE)
    val player = PlayerController(app, container.http, container.userAgent, buffer = boot.getInt(KEY_BUFFER, 0))
    /** The buffer the player was made with: a different choice in Settings waits for the next start. */
    val startedBuffer: Int = boot.getInt(KEY_BUFFER, 0)

    /** The connection test's report while it is open; null when closed. */
    data class TestReport(val lines: List<String>, val running: Boolean)

    private val _test = MutableStateFlow<TestReport?>(null)
    val test: StateFlow<TestReport?> = _test.asStateFlow()
    private var testJob: Job? = null
    /** The test stopped a stream that was playing or loading: it starts again when the test closes. */
    private var haltedForTest = false

    /** Stops the channel (freeing its connection) and tests its current source from this device. */
    fun startTest() {
        val url = player.currentSourceUrl() ?: return
        val title = player.ui.value.title
        haltedForTest = player.ui.value.error == null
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
        if (haltedForTest) {
            haltedForTest = false
            player.retry()
        }
    }

    /** What the lists show: without what the parental lock hides while the PIN has not been given. */
    val library: StateFlow<Library?> = repo.library
    /** Everything, for Settings. */
    val fullLibrary: StateFlow<Library?> = repo.fullLibrary
    val importState: StateFlow<ImportState> = repo.importState
    val account: StateFlow<XtreamInfo?> = repo.account
    /** The list in use. */
    val playlist: StateFlow<PlaylistConfig?> =
        settings.playlist.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** Every saved list (Settings › Listeler). */
    val playlists: StateFlow<List<PlaylistConfig>> =
        settings.playlists.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ---------------------------------------------------------------- guide (EPG)

    private val epg = container.epg
    val epgPrefs: StateFlow<EpgPrefs> = settings.epgPrefs.stateIn(viewModelScope, SharingStarted.Eagerly, EpgPrefs())
    /** The guide with the time shift put on; empty while it is turned off. */
    val guide: StateFlow<Guide> = combine(epg.guide, epgPrefs) { g, p -> if (p.enabled) g.shifted(p.shiftMinutes * 60_000L) else Guide.EMPTY }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Guide.EMPTY)
    val epgState: StateFlow<EpgRepository.State> = epg.state
    /** Where the guide shown came from. */
    val epgUsedOrigin: StateFlow<EpgOrigin> = epg.origin

    /** The guide addresses worked out last, with the list and library they are for: one reference, so any thread may read it. */
    @Volatile private var planCache: Triple<PlaylistConfig, Library?, EpgPlan>? = null

    /** The list's guide addresses in the order they are tried (worked out once per list and library). */
    private fun epgPlan(config: PlaylistConfig, lib: Library?): EpgPlan {
        planCache?.let { (c, l, plan) -> if (c === config && l === lib) return plan }
        return EpgRepository.plan(config, lib).also { planCache = Triple(config, lib, it) }
    }

    /** The library of [config]; null while the list before it is still shown (a switch is loading). */
    private fun libraryOf(config: PlaylistConfig): Library? = repo.ownedLibrary.value?.takeIf { it.first == config.id }?.second

    private var epgJob: Job? = null
    /** When the guide of a list was last fetched unasked: a failing address is not tried at every change. */
    private val epgTried = HashMap<String, Long>()
    /** Counts up on coming back to the app and every hour, so the guide's age is looked at again. */
    private val epgCheck = MutableStateFlow(0)

    init {
        // The saved guide shows at once; a new one comes when it is half a day old or its address changed.
        viewModelScope.launch {
            combine(playlist, repo.ownedLibrary, epgPrefs, epgCheck) { c, owned, p, _ -> Triple(c, owned, p) }.collectLatest { (config, owned, prefs) ->
                if (config == null || owned == null) return@collectLatest
                epg.load(config.id)
                val (owner, lib) = owned
                if (owner != config.id) {
                    // Another list was chosen and its library is not built yet: the old list's channels
                    // and guide address must not be fetched in its name (nor count as its try).
                    epgJob?.cancel()
                    return@collectLatest
                }
                if (!prefs.enabled) return@collectLatest
                val plan = withContext(Dispatchers.Default) { epgPlan(config, lib) }
                val now = System.currentTimeMillis()
                if (plan.isEmpty() || epg.isFresh(config.id, plan.urls, now)) return@collectLatest
                if (now - (epgTried[config.id] ?: 0L) < EPG_RETRY_MS) return@collectLatest
                epgTried[config.id] = now
                fetchGuide(config, lib.channels, plan)
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(EPG_RETRY_MS)
                recheckGuide()
            }
        }
    }

    /** Looks again whether the guide is old enough for a new one (the app came back to the front). */
    private fun recheckGuide() = epgCheck.update { it + 1 }

    /** Where the list in use can get its guide, in the order tried. */
    fun epgOrigins(): List<EpgOrigin> = playlist.value?.let { epgPlan(it, libraryOf(it)).origins }.orEmpty()

    /** "Şimdi yenile" in Settings › Rehber. */
    fun refreshGuide() {
        val config = playlist.value ?: return
        val lib = libraryOf(config) ?: return
        val plan = epgPlan(config, lib)
        if (!plan.isEmpty()) fetchGuide(config, lib.channels, plan)
    }

    private fun fetchGuide(config: PlaylistConfig, channels: List<Channel>, plan: EpgPlan) {
        epgJob?.cancel()
        epgJob = viewModelScope.launch { epg.refresh(config.id, plan, channels) }
    }

    fun saveEpgPrefs(prefs: EpgPrefs) {
        viewModelScope.launch { settings.saveEpgPrefs(prefs) }
    }

    /** A guide address of the user's own for the list in use; null goes back to the list's. */
    fun setEpgUrl(url: String?) {
        val config = playlist.value ?: return
        epgTried.remove(config.id)
        viewModelScope.launch { listsChange { settings.savePlaylist(config.copy(epgUrl = url?.trim()?.ifEmpty { null })) } }
    }

    /** A programme opened from the guide or the channel's "now" line. */
    data class ProgrammeInfo(val channel: Channel, val programme: Programme)

    var programmeInfo by mutableStateOf<ProgrammeInfo?>(null)

    // ---------------------------------------------------------------- reminders and past programmes

    private val alarms = ReminderAlarms(app)
    /** Reminders still to come, soonest first. */
    val reminders: StateFlow<List<Reminder>> = settings.reminders.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            settings.pruneReminders(System.currentTimeMillis())
            // Alarms go with a restart or an update; a restored backup brings reminders without alarms.
            reminders.collect { alarms.sync(it) }
        }
    }

    fun hasReminder(channel: Channel, p: Programme): Boolean = reminders.value.any { it.channelId == channel.id && it.start == p.start }

    fun toggleReminder(channel: Channel, p: Programme) {
        val r = Reminder(channel.id, channel.name, p.start, p.stop, p.title, playlist.value?.id)
        viewModelScope.launch {
            if (reminders.value.any { it.key == r.key }) {
                alarms.cancel(r)
                settings.removeReminder(r.key)
            } else if (p.start > System.currentTimeMillis()) {
                settings.addReminder(r)
            }
        }
    }

    fun removeReminder(r: Reminder) {
        alarms.cancel(r)
        viewModelScope.launch { settings.removeReminder(r.key) }
    }

    /** Set once the start has read the settings (the parental lock too) and chosen the first screen. */
    private val started = MutableStateFlow(false)
    /** A reminder's channel was asked for before the start was done: it comes instead of the start screen and the last channel. */
    private var reminderFirst = false
    private var reminderJob: Job? = null

    /**
     * A reminder's notification (or its note in the app) was tapped: its channel opens full screen, in the
     * list the reminder was set in. It waits for the start, so the parental lock is known and asks for the PIN.
     */
    fun openChannelFromReminder(channelId: String, listId: String? = null, channelName: String? = null) {
        if (!started.value) reminderFirst = true
        reminderJob?.cancel()
        reminderJob = viewModelScope.launch {
            started.first { it }
            val active = settings.playlist.first() ?: return@launch
            val other = listId?.takeIf { it != active.id }?.let { id -> settings.playlists.first().firstOrNull { it.id == id } }
            if (other != null) {
                // Set in another list: that list opens first (as "Bu listeye geç"), then the channel.
                refreshJob?.cancel()
                refreshJob = viewModelScope.launch { activate(other, keepPrevious = true) { playReminded(channelId, channelName) } }
                return@launch
            }
            // A list still downloading (the first start, or one without a saved copy): its end is waited for.
            withTimeoutOrNull(REMINDER_WAIT_MS) {
                combine(library, importState) { lib, state -> lib != null || state is ImportState.Failed }.first { it }
            }
            playReminded(channelId, channelName)
        }
    }

    /** The reminded channel plays full screen; a locked one asks for the PIN first. */
    private suspend fun playReminded(channelId: String, channelName: String?) {
        val lib = fullLibrary.value ?: return
        val channel = lib.channels.firstOrNull { it.id == channelId }
        if (channel == null) {
            notice = "“${channelName?.ifEmpty { null } ?: "Hatırlatılan kanal"}” bu listede bulunamadı."
            return
        }
        when (screen) {
            Screen.Import -> {
                if (importState.value is ImportState.Failed) keepOldList()
                screen = Screen.Home
            }
            Screen.Start, Screen.Loading, Screen.Onboarding -> screen = Screen.Home
            else -> Unit
        }
        playChannel(channel, fullscreen = true)
    }

    /** A reminder that came while the app was on screen (see [com.demircantv.app.data.DueReminders]). */
    val dueReminder: StateFlow<Reminder?> = container.dueReminders.current

    fun openDueReminder(r: Reminder) {
        container.dueReminders.dismiss(r)
        openChannelFromReminder(r.channelId, r.listId, r.channelName)
    }

    fun dismissDueReminder(r: Reminder) = container.dueReminders.dismiss(r)

    /** A short note over every screen (a reminded channel not found, a list that did not load); null: none. */
    var notice by mutableStateOf<String?>(null)
        private set

    fun dismissNotice() {
        notice = null
    }

    /** The channel can play [p] again from its archive. */
    fun canRewatch(channel: Channel, p: Programme, now: Long = System.currentTimeMillis()): Boolean =
        channel.sources.any { it.catchup?.covers(p.start, now) == true }

    /** The channel whose archive plays or played last (see [playArchive]): locking again must stop it too. */
    private var archiveChannelId: String? = null

    /** Plays [p] from the channel's archive, from its start; seeking works as in a film. */
    fun playArchive(channel: Channel, p: Programme) {
        guard(isLocked(channel), channel.name) {
            val now = System.currentTimeMillis()
            val sources = SourceOrder.apply(channel.sources, sourceOrder.value[channel.id]).flatMap { s ->
                s.catchup?.urls(s.url, p.start, p.stop, now).orEmpty().map { url -> s.copy(url = url, catchup = null) }
            }
            if (sources.isEmpty()) return@guard
            saveProgress()
            clearSubtitleFiles()
            forgetVod()
            playingVodId = null
            playingEpisode = null
            currentEpisode = null
            currentChannelId = null
            archiveChannelId = channel.id
            player.play("${channel.name} · ${p.title}", sources, live = false)
            openPlayer()
        }
    }
    private val _parental = MutableStateFlow(ParentalPrefs())
    /** Set from the settings before the saved list opens, so the last channel cannot start unasked. */
    val parental: StateFlow<ParentalPrefs> = _parental.asStateFlow()

    /** The PIN was given in this session: nothing is locked until the app leaves the screen or "Şimdi kilitle". */
    private val unlockedState = mutableStateOf(false)
    private val unlockedFlow = MutableStateFlow(false)
    var unlocked: Boolean
        get() = unlockedState.value
        private set(value) {
            unlockedState.value = value
            unlockedFlow.value = value
        }

    /** What waits for the PIN; null when no PIN is asked for. */
    data class PinRequest(val message: String, val onSuccess: () -> Unit)

    var pinRequest by mutableStateOf<PinRequest?>(null)
        private set

    val favorites: StateFlow<Set<String>> =
        settings.favorites.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    /** Channel id → its sources' keys in the order the user set (see [SourceKey], [SourceOrder]). */
    val sourceOrder: StateFlow<Map<String, List<String>>> =
        settings.sourceOrder.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    /** The user's categories and hand-moved channels; null until read. Changed here first, then stored. */
    private val edits = MutableStateFlow<CategoryEdits?>(null)
    val categories: StateFlow<CategoryEdits?> = edits.asStateFlow()
    val choices: StateFlow<LibraryChoices> = settings.choices.stateIn(viewModelScope, SharingStarted.Eagerly, LibraryChoices())
    val playerPrefs: StateFlow<PlayerPrefs> = settings.playerPrefs.stateIn(viewModelScope, SharingStarted.Eagerly, PlayerPrefs())
    val lookPrefs: StateFlow<LookPrefs> = settings.lookPrefs.stateIn(viewModelScope, SharingStarted.Eagerly, LookPrefs())
    val autoUpdate: StateFlow<Boolean> = settings.autoUpdate.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    /** The device is a TV (UiModeManager says so). */
    val isTvDevice: Boolean = isTelevision(app)
    /** The interface's size in percent when none was chosen: the TV draws the tablet's screens at about 960 × 540 dp. */
    val defaultUiScale: Int get() = if (isTvDevice) 85 else 100
    val forceTvUi: StateFlow<Boolean> = settings.forceTvUi.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** The remote-control behaviour: on a TV, or forced on a tablet to try it. */
    val tvUi: StateFlow<Boolean> = settings.forceTvUi.map { isTvDevice || it }.stateIn(viewModelScope, SharingStarted.Eagerly, isTvDevice)
    /** The remote's keys, handed over by the activity to whichever screen listens (see [RemoteKeyDispatch]). */
    val keys = RemoteKeyDispatch()

    /** Lists from the tablet to the TV (Ayarlar › Listeler); the dialogs are open while these are true. */
    val transfer = ListTransfer(app, settings, viewModelScope)
    var receiveOpen by mutableStateOf(false)
    var sendOpen by mutableStateOf(false)
    /** Null until read: the gesture help must not flash up before the stored answer is known. */
    val gesturesSeen: StateFlow<Boolean?> = settings.gesturesSeen.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val updater = container.updater

    private var screenState by mutableStateOf<Screen>(Screen.Loading)
    var screen: Screen
        get() = screenState
        private set(value) {
            screenState = value
            stopLiveIfHidden()
        }
    private var tabState by mutableStateOf(saved.get<String>(KEY_TAB)?.let { n -> HomeTab.entries.firstOrNull { it.name == n } } ?: HomeTab.LIVE)
    var tab: HomeTab
        get() = tabState
        set(value) {
            tabState = value
            saved[KEY_TAB] = value.name
            stopLiveIfHidden()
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
    /** The episode playing: its series id, season and number, saved with where it was left. */
    private var playingEpisode: Triple<String, Int, Int>? = null

    /** Channel ids, the last watched first. */
    val recentChannels: StateFlow<List<String>> =
        settings.recentChannels.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val dismissedContinue: StateFlow<Set<String>> =
        settings.dismissedContinue.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    /** "İzlemeye devam et" on the start screen. */
    val continueWatching: StateFlow<List<ContinueItem>> =
        combine(library, watchProgress, dismissedContinue) { lib, progress, dismissed ->
            lib?.let { ContinueWatching.items(it, progress, dismissed) }.orEmpty()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** An episode chosen in "İzlemeye devam et" before its series' episodes were fetched: it starts once they are. */
    private var pendingEpisodeId: String? = null

    init {
        viewModelScope.launch {
            // Category edits go on the library at once, and are stored in the order they were made.
            edits.filterNotNull().collect { repo.applyCategories(it) }
        }
        viewModelScope.launch {
            edits.filterNotNull().drop(1).conflate().collect { settings.saveCategories(it) }
        }
        viewModelScope.launch {
            // The library is built with the group types chosen in Settings, and rebuilt when they change.
            repo.choices = settings.choices.first()
            settings.choices.collect { repo.applyChoices(it) }
        }
        viewModelScope.launch {
            playerPrefs.collect { prefs ->
                player.autoFailover = prefs.autoFailover
                player.matchFrameRate(prefs.matchFrameRate)
                if (boot.getInt(KEY_BUFFER, 0) != prefs.buffer) boot.edit { putInt(KEY_BUFFER, prefs.buffer) }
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
            // Hidden locked categories follow the settings and the PIN given in this session.
            settings.parental.collect { _parental.value = it }
        }
        viewModelScope.launch {
            combine(parental, unlockedFlow) { p, open -> hiddenBy(p, open) }.collect { repo.applyHidden(it) }
        }
        viewModelScope.launch {
            repo.choices = settings.choices.first()
            settings.categories.first().let { repo.applyCategories(it); edits.value = it }
            settings.parental.first().let { _parental.value = it; repo.applyHidden(hiddenBy(it, unlocked)) }
            val config = settings.playlist.first()
            when {
                config == null -> screen = Screen.Onboarding
                repo.loadCached(config) -> {
                    // Back after Android closed the app: where it was. A fresh start: the choice first,
                    // and nothing plays until one is made.
                    val returning = saved.contains(KEY_TAB)
                    screen = Screen.Home
                    // A reminder's channel asked for meanwhile comes instead.
                    if (!reminderFirst && !restoreAfterRestart()) {
                        if (!returning && settings.lookPrefs.first().startChooser) screen = Screen.Start
                        else resumeLastChannel()
                    }
                    if (config.refreshOnStart) startRefresh(config)
                }
                else -> {
                    screen = Screen.Import
                    startRefresh(config)
                }
            }
            reminderFirst = false
            started.value = true
        }
    }

    /**
     * Back after Android closed the app: the film or episode that was playing starts again where it
     * was left, or the series that was open opens. False when there was neither.
     */
    private fun restoreAfterRestart(): Boolean {
        val lib = library.value ?: return false
        saved.get<String>(KEY_EPISODE)?.split('\t')?.takeIf { it.size == 2 }?.let { (seriesId, episodeId) ->
            val series = lib.series.firstOrNull { it.id == seriesId }?.takeUnless(::isLocked)
            val episode = series?.episodes?.firstOrNull { it.id == episodeId }
            if (series != null && episode != null) {
                playEpisode(series, episode)
                return true
            }
            // An Xtream series' episodes are not kept: its series opens, and the episode starts once they are fetched.
            if (series != null && series.xtreamId != null && series.episodes.isEmpty()) {
                pendingEpisodeId = episodeId
                showSeries(series)
                return true
            }
        }
        saved.get<String>(KEY_MOVIE)?.let { id ->
            lib.movies.firstOrNull { it.id == id }?.takeUnless(::isLocked)?.let {
                playMovie(it)
                return true
            }
        }
        saved.get<String>(KEY_SERIES)?.let { id ->
            lib.series.firstOrNull { it.id == id }?.takeUnless(::isLocked)?.let {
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

    /** The list the form (screen 25) changes; null: it adds a new list. */
    var editingList by mutableStateOf<PlaylistConfig?>(null)
        private set

    /** Counts the times the form was opened: each opening starts with fresh fields. */
    var formSession by mutableIntStateOf(0)
        private set

    fun savePlaylist(name: String, source: String, kind: SourceKind, refreshOnStart: Boolean) {
        val id = editingList?.id ?: if (playlists.value.isEmpty()) PlaylistConfig.MAIN_ID else PlaylistConfig.newId()
        val config = PlaylistConfig(name.trim().ifEmpty { "Listem" }, source.trim(), kind, refreshOnStart, id, epgUrl = editingList?.epgUrl)
        val old = playlist.value
        if (old != null && (old.id != config.id || old.source != config.source || old.kind != config.kind)) {
            if (previousConfig == null) previousConfig = old
            // The old list's stream must not keep playing (and holding a connection) under the new list.
            stopPlayback()
            liveGroup = null // another list's groups
        }
        resumeAfterForm = false
        firstImport = library.value == null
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
            downloaded(repo.refresh(config))
        }
    }

    fun refreshNow() {
        val config = playlist.value ?: return
        screen = Screen.Import
        if (refreshJob?.isActive == true && repo.importState.value is ImportState.Running) return // already on it
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch { downloaded(repo.refresh(config)) }
    }

    /**
     * A list's download ended. Done: the list before it is forgotten. Failed after "Arka planda devam et":
     * the app goes on with the list on screen, so that list is the one in use again (as "Eski listeyle devam et").
     */
    private suspend fun downloaded(ok: Boolean): Boolean {
        if (ok) {
            listOnScreen()
        } else if (screen != Screen.Import && repo.importState.value is ImportState.Failed) {
            val failed = playlist.value
            val old = previousConfig
            if (keepOldList() && failed != null && old != null) notice = "“${failed.name}” yüklenemedi; “${old.name}” ile devam ediliyor."
        }
        return ok
    }

    /** Another list is on screen: the one before it is forgotten, and a deleted list's copy can go now. */
    private suspend fun listOnScreen() {
        previousConfig = null
        deletedShown?.let {
            deletedShown = null
            repo.deleteCache(it)
        }
    }

    /** Goes back to the list before the one that did not load; false when there is none to go on with. */
    private suspend fun keepOldList(): Boolean {
        val old = previousConfig ?: return false
        if (library.value == null || deletedShown != null) return false
        previousConfig = null
        listsChange { settings.savePlaylist(old) }
        return true
    }

    /** The deleted list whose library is still on screen while the list after it downloads: it cannot be gone on with. */
    private var deletedShown by mutableStateOf<PlaylistConfig?>(null)

    /** "Arka planda devam et" and "Eski listeyle devam et": there is a list on screen to go on with. */
    val canKeepLibrary: Boolean get() = hasLibrary && deletedShown == null

    /** Whether a list and a library exist, as Compose state: [canGoBack] must change when they come. */
    private var hasList by mutableStateOf(false)
    private var hasLibrary by mutableStateOf(false)
    private var startChooserOn by mutableStateOf(LookPrefs().startChooser)

    init {
        viewModelScope.launch { playlist.collect { hasList = it != null } }
        viewModelScope.launch { library.collect { hasLibrary = it != null } }
        viewModelScope.launch { lookPrefs.collect { startChooserOn = it.startChooser } }
    }

    fun finishImport() {
        val old = previousConfig
        if (old != null && repo.importState.value is ImportState.Failed && library.value != null) {
            // The new list did not load: go on with the old one, under its own name and address.
            previousConfig = null
            viewModelScope.launch { listsChange { settings.savePlaylist(old) } }
        }
        // The first list: the start screen, as the app opens with it.
        val toStart = firstImport && library.value != null && currentChannelId == null && lookPrefs.value.startChooser
        firstImport = false
        if (toStart) {
            screen = Screen.Start
            return
        }
        screen = Screen.Home
        if (currentChannelId == null) resumeLater()
    }

    /** Changes the address or login of the list in use. */
    /** A choice on the start screen: that tab; live starts the last channel, as the app used to at start. */
    fun chooseStart(choice: HomeTab) {
        tab = choice
        screen = Screen.Home
        if (choice == HomeTab.LIVE && currentChannelId == null) resumeLater()
    }

    fun changePlaylist() = openForm(playlist.value)

    /** "+ Liste ekle": a new list next to the others; it becomes the one in use. */
    fun addPlaylist() = openForm(null)

    /** Where "Vazgeç" on the form goes back to: Settings, or the import screen it was opened from. */
    private var formReturn: Screen = Screen.Home
    /** A channel stopped when the form opened: it plays again when the form is left without saving. */
    private var resumeAfterForm = false

    private fun openForm(list: PlaylistConfig?) {
        editingList = list
        formSession++
        formReturn = if (screen == Screen.Import) Screen.Import else Screen.Home
        resumeAfterForm = currentChannelId != null
        stopPlayback() // the form has no player: the stream must not play on unseen
        screen = Screen.Onboarding
    }

    /** "Vazgeç" on the form, or Back: where it was opened from, and the channel stopped for it plays again. */
    fun closeForm() {
        screen = formReturn
        if (resumeAfterForm && currentChannelId == null) resumeLater()
        resumeAfterForm = false
    }

    /** "Vazgeç" while the first list downloads: the download stops and the form opens again with the address, to fix it. */
    fun cancelImport() {
        refreshJob?.cancel()
        refreshJob = null
        editingList = playlist.value
        formSession++
        formReturn = Screen.Import
        resumeAfterForm = false
        screen = Screen.Onboarding
    }

    /** Uses another saved list: its saved copy at once, or a download when it has none. */
    fun switchPlaylist(id: String) {
        val target = playlists.value.firstOrNull { it.id == id } ?: return
        if (playlist.value?.id == id) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch { activate(target, keepPrevious = true) }
    }

    fun deletePlaylist(id: String) {
        val lists = playlists.value
        val gone = lists.firstOrNull { it.id == id } ?: return
        if (lists.size <= 1) return // "Listeyi değiştir" instead: the app needs a list
        val active = playlist.value?.id == id
        if (active) stopPlayback()
        if (previousConfig?.id == id) previousConfig = null
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            // The list goes first: a switch made meanwhile must not leave it behind.
            if (!listsChange { settings.deletePlaylist(id) }) return@launch
            epg.forget(id)
            if (!active) {
                repo.deleteCache(gone)
                return@launch
            }
            // Another list with a saved copy goes on screen at once; only then can the deleted list's copy go.
            val rest = lists.filter { it.id != id }
            val ready = rest.firstOrNull { repo.loadCached(it) }
            if (ready == null) {
                deletedShown = gone // goes once the next list has downloaded (see listOnScreen)
                activate(rest.first(), keepPrevious = false)
            } else {
                activate(ready, keepPrevious = false, loaded = true) {
                    repo.deleteCache(gone)
                    resumeLastChannel()
                }
            }
        }
    }

    /**
     * Makes [target] the list in use: its saved copy at once ([loaded]: already put on screen), or a download.
     * [onReady] runs once it is on screen, instead of starting the last channel.
     */
    private suspend fun activate(target: PlaylistConfig, keepPrevious: Boolean, loaded: Boolean = false, onReady: (suspend () -> Unit)? = null) {
        val old = playlist.value
        stopPlayback()
        liveGroup = null // another list's groups
        previousConfig = if (keepPrevious) previousConfig ?: old else null
        if (old?.id != target.id) listsChange { settings.setActivePlaylist(target.id) } // a deleted list's place may have gone to it already
        if (loaded || repo.loadCached(target)) {
            listOnScreen()
            screen = Screen.Home
            if (onReady != null) onReady() else resumeLastChannel()
            if (target.refreshOnStart) repo.refresh(target)
        } else {
            screen = Screen.Import
            if (downloaded(repo.refresh(target))) onReady?.invoke()
        }
    }

    // ---------------------------------------------------------------- playback

    fun playChannel(channel: Channel, fullscreen: Boolean = false) {
        resumeJob?.cancel()
        // The channel already on is not started again (a new connection, and providers count them);
        // after an error it tries again. A channel locked after it started still asks for the PIN.
        if (isPlaying(channel)) {
            guard(isLocked(channel), channel.name) {
                if (player.ui.value.error != null) player.retry()
                if (fullscreen) openPlayer()
            }
            return
        }
        guard(isLocked(channel), channel.name) { playChannel(channel, sourceOrder.value, fullscreen) }
    }

    /** [channel] is the live channel in the player: playing, loading or on its error card. */
    fun isPlaying(channel: Channel): Boolean = channel.id == currentChannelId && player.ui.value.let { it.active && it.isLive }

    /** [firstKey]: start from this source, chosen by hand. [delayMs]: see [PlayerController.play]. */
    private fun playChannel(channel: Channel, order: Map<String, List<String>>, fullscreen: Boolean, firstKey: String? = null, delayMs: Long = 0L) {
        saveProgress()
        forgetVod()
        playingVodId = null
        currentEpisode = null
        currentChannelId = channel.id
        // The order set in Kaynaklar; without one, the quality order.
        val sources = SourceOrder.apply(channel.sources, order[channel.id])
        val first = firstKey?.let { key -> sources.indexOfFirst { SourceKey.of(it.url) == key } }?.takeIf { it >= 0 } ?: 0
        player.play(channel.name, sources, live = true, first = first, delayMs = delayMs)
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
                    SideFile(prepared.text, prepared.format, name.substringBeforeLast('.').ifEmpty { name })
                }
            }
            subtitleBusy = false
            result.onSuccess {
                sideFile = it
                subtitleOffsetMs = 0
                writeSide(it, 0)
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

    /** The last subtitle file added, as read (before any shift), for "Altyazı zamanlaması". */
    private data class SideFile(val text: String, val format: SubtitleText.Format, val label: String)

    private var sideFile: SideFile? = null
    /** How far the added subtitle file is moved (positive: later). */
    var subtitleOffsetMs by mutableLongStateOf(0L)
        private set
    private var shiftJob: Job? = null

    /** A subtitle file was added whose timing can be moved. */
    val canShiftSubtitle: Boolean get() = sideFile?.let { SubtitleShift.canShift(it.format) } == true

    /** Moves the added subtitle file by [deltaMs]; null puts it back. Taps close together reload once. */
    fun shiftSubtitle(deltaMs: Long?) {
        val side = sideFile ?: return
        subtitleOffsetMs = if (deltaMs == null) 0 else (subtitleOffsetMs + deltaMs).coerceIn(-MAX_SHIFT_MS, MAX_SHIFT_MS)
        shiftJob?.cancel()
        shiftJob = viewModelScope.launch {
            delay(SHIFT_SETTLE_MS)
            writeSide(side, subtitleOffsetMs)
        }
    }

    /** Writes the subtitle file, moved by [offsetMs], and gives it to the player (which starts again where it was). */
    private suspend fun writeSide(side: SideFile, offsetMs: Long) {
        val app = getApplication<Application>()
        val subtitle = withContext(Dispatchers.IO) {
            val dir = File(app.cacheDir, SUBTITLE_DIR).apply { mkdirs() }
            val file = File(dir, "${System.currentTimeMillis()}.${side.format.extension}")
            file.writeText(SubtitleShift.shift(side.text, side.format, offsetMs))
            val mime = when (side.format) {
                SubtitleText.Format.SRT -> MimeTypes.APPLICATION_SUBRIP
                SubtitleText.Format.VTT -> MimeTypes.TEXT_VTT
                SubtitleText.Format.SSA -> MimeTypes.TEXT_SSA
                SubtitleText.Format.TTML -> MimeTypes.APPLICATION_TTML
            }
            PlayerController.SideSubtitle(file, mime, side.label)
        }
        if (sideFile == side) player.addSubtitle(subtitle)
    }

    // ---------------------------------------------------------------- backup

    private val backup = Backup(settings)
    /** What the last backup or restore did, for Settings › Yedek. */
    var backupNote by mutableStateOf<String?>(null)
        private set
    var backupBusy by mutableStateOf(false)
        private set
    /** A backup file read and waiting for "Geri yükle". */
    var restoreCandidate by mutableStateOf<Backup.Summary?>(null)
        private set
    private var restoreParsed: Backup.Parsed? = null
    var restoreError by mutableStateOf<String?>(null)
        private set

    /** Writes the backup file. [password] null leaves the lists and the PIN out of it. */
    fun exportBackup(uri: Uri, password: String?) {
        val app = getApplication<Application>()
        backupBusy = true
        backupNote = null
        viewModelScope.launch {
            val result = runCatching {
                // Turning the password into a key takes a moment on purpose: off the main thread.
                val text = withContext(Dispatchers.Default) { backup.write(BuildConfig.VERSION_NAME, password?.toCharArray()) }
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: throw IOException("Dosya açılamadı.")
                }
            }
            backupBusy = false
            backupNote = result.fold(
                { if (password == null) "Yedek kaydedildi. Listeler ve PIN yedekte yok." else "Yedek kaydedildi, listeler şifreli." },
                { "Yedek kaydedilemedi: ${it.message ?: "bilinmeyen hata"}" },
            )
        }
    }

    /** Reads a backup file and shows what it holds before anything changes. */
    fun readBackup(uri: Uri) {
        val app = getApplication<Application>()
        backupNote = null
        restoreError = null
        viewModelScope.launch {
            val result = runCatching {
                val text = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            if (out.size() > MAX_BACKUP_BYTES) throw Backup.BadBackupException("Dosya bir yedek için fazla büyük.")
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: throw IOException("Dosya açılamadı.")
                }
                backup.parse(text)
            }
            result.onSuccess {
                restoreParsed = it
                restoreCandidate = it.summary
            }.onFailure { e ->
                backupNote = when (e) {
                    is Backup.BadBackupException -> e.message
                    is SecurityException -> "Dosyayı okuma izni yok."
                    else -> "Yedek okunamadı: ${e.message ?: "bilinmeyen hata"}"
                }
            }
        }
    }

    fun cancelRestore() {
        restoreParsed = null
        restoreCandidate = null
        restoreError = null
    }

    /**
     * Puts the backup in place of this device's settings. [password] also brings back the lists
     * and the PIN; a device with a PIN asks for it first.
     */
    fun restoreBackup(password: String?) {
        val parsed = restoreParsed ?: return
        requirePin("Yedeği geri yüklemek için PIN gir.") {
            backupBusy = true
            restoreError = null
            viewModelScope.launch {
                val before = settings.playlist.first()
                val result = runCatching { withContext(Dispatchers.Default) { backup.restore(parsed, password?.toCharArray()) } }
                backupBusy = false
                val ok = result.getOrElse { e ->
                    restoreError = e.message ?: "Yedek geri yüklenemedi."
                    return@launch
                }
                if (!ok) {
                    restoreError = "Şifre yanlış."
                    return@launch
                }
                cancelRestore()
                // Categories live here as well as in the settings; the rest follows the settings by itself.
                settings.categories.first().let { repo.applyCategories(it); edits.value = it }
                backupNote = "Yedek geri yüklendi."
                val now = settings.playlist.first()
                if (now != null && (now.id != before?.id || now.source != before.source || now.kind != before.kind)) activate(now, keepPrevious = false)
            }
        }
    }

    /** "Teknik bilgi" over the full-screen picture. */
    var statsOn by mutableStateOf(false)

    private fun clearSubtitleFiles() {
        sideFile = null
        subtitleOffsetMs = 0
        shiftJob?.cancel()
        val dir = File(getApplication<Application>().cacheDir, SUBTITLE_DIR)
        viewModelScope.launch(Dispatchers.IO) { dir.deleteRecursively() }
    }

    // ---------------------------------------------------------------- sources (screen 19)

    /** The channel whose Kaynaklar screen is open; null when closed. */
    var sourcesFor by mutableStateOf<String?>(null)
        private set

    /** Said on the Kaynaklar screen after a source was split off. */
    var sourceNote by mutableStateOf<String?>(null)
        private set

    /** The playing channel's sources. */
    fun openSourcePicker() {
        if (player.ui.value.sourceCount > 1) openSources(currentChannelId ?: return)
    }

    fun openSources(channelId: String) {
        sourceNote = null
        sourcesFor = channelId
    }

    fun closeSourcePicker() {
        sourcesFor = null
        sourceNote = null
    }

    /** Plays source [i] of the current channel now (see [PlayerController.switchTo]). */
    fun switchSource(i: Int) = player.switchTo(i)

    /** [channel]'s sources in the order they are tried. */
    fun orderedSources(channel: Channel): List<Source> = SourceOrder.apply(channel.sources, sourceOrder.value[channel.id])

    /** Moves source [key] one place up in [channel]'s order, from now on. */
    fun raiseSource(channel: Channel, key: String) {
        val live = player.ui.value
        // The playing channel: the player's list is the order on screen (changed at once, stored a moment later).
        val now = if (channel.id == currentChannelId && live.isLive && live.sources.size == channel.sources.size) live.sources.map { it.key }
        else orderedSources(channel).map { SourceKey.of(it.url) }
        saveOrder(channel, SourceOrder.raise(now, key))
    }

    /** Plays [channel] from source [key] (chosen by hand, see [PlayerController.switchTo]), after the PIN when it is locked. */
    fun playSource(channel: Channel, key: String) {
        guard(isLocked(channel), channel.name) {
            if (isPlaying(channel)) {
                val i = player.ui.value.sources.indexOfFirst { it.key == key }
                if (i >= 0) player.switchTo(i)
            } else {
                // Straight to the chosen source: no connection to the first one on the way.
                playChannel(channel, sourceOrder.value, fullscreen = false, firstKey = key)
            }
        }
    }

    /** What the Kaynaklar screen shows of a channel that is not playing. */
    fun describeSources(channel: Channel): List<PlayerController.SourceItem> = PlayerController.itemsOf(orderedSources(channel))

    /** Back to the quality order. */
    fun resetSourceOrder(channel: Channel) = saveOrder(channel, null)

    private fun saveOrder(channel: Channel, keys: List<String>?) {
        if (channel.id == currentChannelId) player.reorder(keys ?: channel.sources.map { SourceKey.of(it.url) })
        viewModelScope.launch { settings.setSourceOrder(channel.id, keys) }
    }

    /** "Ayrı kanal yap": the source becomes a channel of its own, now and after every refresh. */
    fun splitSource(channel: Channel, source: Source) {
        val key = SourceKey.of(source.url)
        val name = channel.name + (source.quality.label.takeIf { it.isNotEmpty() }?.let { " $it" } ?: " (ayrı)")
        sourceNote = "“$name” ayrı kanal oldu; liste yenilense de ayrı kalır. Geri katmak için o kanala basılı tut."
        viewModelScope.launch { settings.setSplit(key, true) }
    }

    /** A split-off channel goes back into the channel it came from. */
    fun unsplit(channel: Channel) {
        val key = channel.sources.singleOrNull()?.let { SourceKey.of(it.url) } ?: return
        viewModelScope.launch { settings.setSplit(key, false) }
    }

    fun unsplitAll() {
        viewModelScope.launch { settings.clearSplits() }
    }

    // ---------------------------------------------------------------- channel options and categories

    /** The channel whose options are open (long press on a channel); null when closed. */
    var optionsFor by mutableStateOf<String?>(null)
        private set

    fun openChannelOptions(channelId: String) {
        optionsFor = channelId
    }

    fun closeChannelOptions() {
        optionsFor = null
    }

    /** Every category a live channel can be in: the user's first, then the list's live groups. */
    fun categoryNames(lib: Library): List<String> {
        val custom = edits.value?.custom.orEmpty()
        return (custom + lib.channels.flatMap { edits.value?.listGroups(it) ?: it.groups }.distinct()).distinct()
    }

    /** The list's own group names (live, films, series, hidden too): a category of the user's must differ. */
    private fun takenNames(): List<String> = library.value?.groups?.map { it.name }.orEmpty()

    /** Makes a category of the user's own; false when the name is empty or already used. */
    fun createCategory(name: String): Boolean = editCategories { it.create(name, takenNames()) }

    fun renameCategory(old: String, new: String): Boolean {
        val at = edits.value?.custom?.indexOf(old) ?: -1
        val done = editCategories { it.rename(old, new, takenNames()) }
        val renamed = edits.value?.custom?.getOrNull(at)
        if (done && liveGroup == old) liveGroup = renamed
        // A locked category stays locked under its new name.
        if (done && renamed != null && old in parental.value.locked) {
            viewModelScope.launch {
                settings.setLocked(old, false)
                settings.setLocked(renamed, true)
            }
        }
        return done
    }

    fun deleteCategory(name: String) {
        editCategories { it.delete(name) }
        if (liveGroup == name) liveGroup = null
        if (name in parental.value.locked) viewModelScope.launch { settings.setLocked(name, false) }
    }

    fun moveCategory(name: String, delta: Int) {
        editCategories { it.move(name, delta) }
    }

    /** Puts [channel] into [category] or takes it out (a group of the list or one of the user's). */
    fun setCategory(channel: Channel, category: String, member: Boolean) {
        editCategories { it.setMember(channel, category, member) }
    }

    /** Forgets the channels moved into or out of a group of the list by hand. */
    fun resetCategory(group: String) {
        editCategories { it.reset(group) }
    }

    private fun editCategories(change: (CategoryEdits) -> CategoryEdits?): Boolean {
        val now = edits.value ?: return false
        val next = change(now) ?: return false
        edits.value = next
        return true
    }

    fun playMovie(movie: Movie) {
        guard(isLocked(movie), movie.title) {
            playVod(movie.id, movie.title, movie.source)
            saved[KEY_MOVIE] = movie.id
        }
    }

    /** A film marked watched, or its mark taken off, by hand. */
    fun setWatched(movie: Movie, watched: Boolean) {
        markWatched(listOf(movie.id to null), watched)
    }

    /** Episodes (in watching order) marked watched, or their marks taken off, by hand. */
    fun setWatched(series: Series, episodes: List<Episode>, watched: Boolean) {
        markWatched(episodes.map { it.id to Triple(series.id, it.season, it.number) }, watched)
    }

    /** A mark given or taken off by hand, with how things were before it: "Geri al" puts them back. */
    class WatchUndo(val marked: Boolean, val count: Int, val before: Map<String, WatchProgress?>, val after: Map<String, WatchProgress?>) {
        val at: Long = System.currentTimeMillis()
    }

    /** The last mark given or taken off by hand, while its "Geri al" is offered. */
    var watchUndo by mutableStateOf<WatchUndo?>(null)
        private set
    /** Where films and episodes marked watched in this session had got to: taking the mark off goes back there. */
    private val beforeMarked = HashMap<String, WatchProgress>()

    private fun markWatched(items: List<Pair<String, Triple<String, Int, Int>?>>, watched: Boolean) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val before: Map<String, WatchProgress?>
            val after: Map<String, WatchProgress?>
            if (watched) {
                before = settings.setWatched(items, true)
                after = emptyMap()
                before.forEach { (id, w) ->
                    if (w == null) beforeMarked.remove(id) else if (!w.finished) beforeMarked[id] = w
                }
            } else {
                // Marked by mistake a moment ago: back to where it was, not to nothing.
                val back = items.mapNotNull { (id, _) -> beforeMarked.remove(id)?.let { id to it } }.toMap()
                before = settings.restoreProgress(back) + settings.setWatched(items.filter { it.first !in back }, false)
                after = back
            }
            watchUndo = WatchUndo(watched, items.size, before, after)
        }
    }

    /** "Geri al": the films and episodes of [undo] go back exactly as they were. */
    fun undoWatched(undo: WatchUndo) {
        if (watchUndo === undo) watchUndo = null
        viewModelScope.launch {
            settings.restoreProgress(undo.before)
            if (undo.marked) {
                undo.before.forEach { (id, w) -> if (w?.finished != true) beforeMarked.remove(id) }
            } else {
                undo.after.forEach { (id, w) -> if (w != null) beforeMarked[id] = w }
            }
        }
    }

    /** The "Geri al" offer for [undo] went away (timed out, or its screen closed). */
    fun forgetWatchUndo(undo: WatchUndo) {
        if (watchUndo === undo) watchUndo = null
    }

    fun playEpisode(series: Series, episode: Episode) {
        guard(isLocked(series), series.title) { startEpisode(series, episode) }
    }

    private fun startEpisode(series: Series, episode: Episode) {
        playVod(episode.id, "${series.title} · S${episode.season} B${episode.number}", episode.source)
        playingEpisode = Triple(series.id, episode.season, episode.number)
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
        playingEpisode = null
        val startMs = if (playerPrefs.value.resume) watchProgress.value[id]?.resumeAtMs ?: 0L else 0L
        markedWhilePlaying = null
        player.play(title, listOf(source), live = false, startMs = startMs)
        saveProgressEvery(id)
        openPlayer()
    }

    /** Saves where the film or episode playing was left. */
    private fun saveProgress() {
        val id = playingVodId ?: return
        // Marked watched by hand while it plays: the mark stays, not the place it got to.
        if (id == markedWhilePlaying) return
        val (position, length) = player.vodProgress() ?: return
        val episode = playingEpisode
        viewModelScope.launch { settings.saveProgress(id, position, length, episode) }
    }

    private var progressJob: Job? = null
    /** The film or episode marked watched from the player's menu while it plays. */
    private var markedWhilePlaying: String? = null

    /** Saves where film or episode [id] is every [PROGRESS_SAVE_MS] while it plays, not only when it is left. */
    private fun saveProgressEvery(id: String) {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (true) {
                delay(PROGRESS_SAVE_MS)
                if (playingVodId != id) break
                if (player.player.isPlaying) saveProgress()
            }
        }
    }

    /** The film or episode playing (its id), for the player's "İzlendi" menu item; null for live and archive. */
    val playingVod: String? get() = playingVodId

    /** Marks the film or episode playing watched, or takes its mark off, from the player's menu. */
    fun setPlayingWatched(watched: Boolean) {
        val id = playingVodId ?: return
        val lib = library.value ?: return
        val movie = lib.movies.firstOrNull { it.id == id }
        val episode = currentEpisode?.takeIf { it.second == id }?.let { (seriesId, _) ->
            lib.series.firstOrNull { it.id == seriesId }?.let { series -> series.episodes.firstOrNull { it.id == id }?.let { series to it } }
        }
        markedWhilePlaying = if (watched) id else null
        when {
            movie != null -> setWatched(movie, watched)
            episode != null -> setWatched(episode.first, listOf(episode.second), watched)
        }
    }

    /** Stops whatever plays (the mini player's ✕ too). */
    fun stopPlayback() {
        resumeJob?.cancel()
        saveProgress()
        forgetVod()
        playingVodId = null
        playingEpisode = null
        currentEpisode = null
        currentChannelId = null
        progressJob?.cancel()
        player.stop()
        // Nothing left to stop: the sleep timer goes too (no "stops in a minute" over an empty screen).
        if (sleepAt != null) setSleepTimer(null)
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
        // Locked channels are passed over while the PIN has not been given.
        val next = (1..order.size).asSequence()
            .map { step -> if (i < 0) order[(step - 1).mod(order.size)] else order[(i + delta * step).mod(order.size)] }
            .firstOrNull { !isLocked(it) } ?: return
        if (next.id == currentChannelId) return // every other channel is locked
        // The name shows at once; only the channel the user stops on connects (quick presses do not pile up connections).
        playChannel(next, sourceOrder.value, fullscreen = false, delayMs = ZAP_SETTLE_MS)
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

    /**
     * A channel ("ch:…"), a film ("mv:…") or a series ("sr:…"). They are kept in one set, but each
     * tab's "Favoriler" chip shows only its own kind.
     */
    fun toggleFavorite(id: String) {
        viewModelScope.launch { settings.toggleFavorite(id) }
    }

    private fun forgetVod() {
        saved.remove<String>(KEY_MOVIE)
        saved.remove<String>(KEY_EPISODE)
    }

    fun openSeries(series: Series) {
        guard(isLocked(series), series.title) { showSeries(series) }
    }

    /** Where the series screen goes back to: the start screen or a tab (see [seriesBackLabel]). */
    private var seriesReturn by mutableStateOf<Screen>(Screen.Home)

    /** The series screen's way back, named after where it goes. */
    val seriesBackLabel: String
        get() = if (seriesReturn == Screen.Start) "‹ Seçim ekranı" else when (tab) {
            HomeTab.LIVE -> "‹ Canlı TV"
            HomeTab.MOVIES -> "‹ Filmler"
            HomeTab.SERIES -> "‹ Diziler"
            HomeTab.GUIDE -> "‹ Rehber"
            HomeTab.SETTINGS -> "‹ Ayarlar"
        }

    private fun showSeries(series: Series) {
        seriesReturn = if (screen == Screen.Start) Screen.Start else Screen.Home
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
            // Chosen in "İzlemeye devam et": it starts, as long as its series is still the one open.
            val wanted = pendingEpisodeId ?: return@launch
            pendingEpisodeId = null
            if ((screen as? Screen.SeriesDetail)?.seriesId != seriesId) return@launch
            val series = library.value?.series?.firstOrNull { it.id == seriesId } ?: return@launch
            series.episodes.firstOrNull { it.id == wanted }?.let { startEpisode(series, it) }
        }
    }

    // ---------------------------------------------------------------- continue watching, recent channels

    fun openContinue(item: ContinueItem) {
        item.movie?.let { playMovie(it); return }
        val series = item.series ?: return
        val episode = item.episode
        if (episode != null) {
            playEpisode(series, episode)
            return
        }
        guard(isLocked(series), series.title) {
            pendingEpisodeId = item.episodeId
            showSeries(series)
            if (series.xtreamId == null || series.episodes.isNotEmpty()) pendingEpisodeId = null
        }
    }

    /** Takes a row off "İzlemeye devam et"; where it was left is kept. */
    fun dismissContinue(item: ContinueItem) {
        viewModelScope.launch { settings.dismissContinue(item.key) }
    }

    /** The channels watched last that are in this list, the last first. */
    fun recentChannelsOf(lib: Library, ids: List<String>): List<Channel> {
        if (ids.isEmpty()) return emptyList()
        val byId = lib.channels.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    /** The channel watched before the one playing (not a locked one), for "Önceki izlenen". */
    fun previousChannel(): Channel? {
        val channels = library.value?.channels ?: return null
        return recentChannels.value.asSequence()
            .filter { it != currentChannelId }
            .mapNotNull { id -> channels.firstOrNull { it.id == id } }
            .firstOrNull { !isLocked(it) }
    }

    /** Back to the channel watched before: pressed again, back to this one. */
    fun playPrevious() {
        previousChannel()?.let { playChannel(it) }
    }

    /** A channel picked on the start screen: it plays in the live tab. */
    fun playFromStart(channel: Channel) {
        tab = HomeTab.LIVE
        screen = Screen.Home
        playChannel(channel)
    }

    // ---------------------------------------------------------------- sleep timer

    /** When the sleep timer stops playback (System.currentTimeMillis), or null while it is off. */
    var sleepAt by mutableStateOf<Long?>(null)
        private set
    /** The last minute before the sleep timer stops playback: a note offers more time. */
    var sleepWarning by mutableStateOf(false)
        private set
    var sleepDialogOpen by mutableStateOf(false)
    private var sleepJob: Job? = null

    /** Stops playback in [minutes]; null turns the timer off. */
    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        sleepJob = null
        sleepAt = null
        sleepWarning = false
        if (minutes == null || minutes <= 0) return
        val length = minutes * 60_000L
        sleepAt = System.currentTimeMillis() + length
        sleepJob = viewModelScope.launch {
            if (length > SLEEP_WARNING_MS) {
                delay(length - SLEEP_WARNING_MS)
                if (!player.ui.value.active) {
                    // Nothing plays any more: no warning, nothing to stop.
                    setSleepTimer(null)
                    return@launch
                }
                sleepWarning = true
                delay(SLEEP_WARNING_MS)
            } else {
                delay(length)
            }
            sleepNow()
        }
    }

    /** The timer's end: what plays stops (a film keeps where it was), and the screen may turn off. */
    @androidx.annotation.VisibleForTesting
    internal fun sleepNow() {
        sleepJob?.cancel()
        sleepJob = null
        sleepAt = null
        sleepWarning = false
        val wasPlayer = screen == Screen.Player
        stopPlayback()
        if (wasPlayer) screen = returnTo
    }

    // ---------------------------------------------------------------- navigation

    /** Read as Compose state only: the back handler follows it. */
    val canGoBack: Boolean
        get() = when (screen) {
            Screen.Player, is Screen.SeriesDetail -> true
            Screen.Home -> tab != HomeTab.LIVE || startChooserOn
            Screen.Start -> false
            // Without a library there is nothing to go back to (the first list, or its download cancelled).
            Screen.Onboarding -> hasList && hasLibrary
            Screen.Import -> canKeepLibrary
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
                screen = seriesReturn
            }
            // With the start screen, back from any tab goes to it; live goes on in the small player.
            Screen.Home -> if (lookPrefs.value.startChooser) screen = Screen.Start else tab = HomeTab.LIVE
            Screen.Start -> Unit
            Screen.Onboarding -> closeForm()
            Screen.Import -> finishImport()
            Screen.Loading -> Unit
        }
    }

    /**
     * The app's own file picker, settings screen or share sheet is over it (see
     * [com.demircantv.app.ui.tablet.openOutside]): that is not leaving the app, so the video does not turn
     * into a small window and the parental lock stays as it is. Set by the activity.
     */
    var outsideOpen = false
    /** When the app went behind such a screen: back after a long while, the lock closes as on leaving. */
    private var outsideSince = 0L

    /** The app left the screen: live streams stop (no hidden sound, no held connection), films pause. */
    fun onBackground() {
        val own = outsideOpen
        if (own) {
            outsideSince = android.os.SystemClock.elapsedRealtime()
        } else {
            // The lock closes again when the app leaves the screen; anything locked still playing stops.
            unlocked = false
            closeLocked()
            pinRequest = null
        }
        saveProgress()
        val idle = !player.ui.value.active
        player.onAppStop()
        updater.foreground = false
        // "Sonra" on a downloaded update: leaving the app with nothing playing is the moment.
        if (idle && !own) updater.installIfWaiting()
    }

    fun onForeground() {
        if (outsideOpen && outsideSince != 0L && android.os.SystemClock.elapsedRealtime() - outsideSince > OUTSIDE_LOCK_MS) {
            unlocked = false
            closeLocked()
        }
        outsideSince = 0L
        updater.foreground = true
        player.onAppStart()
        recheckGuide()
    }

    // ---------------------------------------------------------------- parental lock

    private fun hiddenBy(p: ParentalPrefs, open: Boolean): Set<String> =
        if (p.active && p.hideLocked && !open) p.locked else emptySet()

    /** Categories not listed at all just now (own categories' chips too). */
    fun hiddenCategories(p: ParentalPrefs): Set<String> = hiddenBy(p, unlocked)

    private val locks: Set<String> get() = parental.value.let { if (it.active && !unlocked) it.locked else emptySet() }

    fun isLocked(channel: Channel): Boolean = ParentalLock.isLocked(channel, locks)
    fun isLocked(movie: Movie): Boolean = ParentalLock.isLocked(movie, locks)
    fun isLocked(series: Series): Boolean = ParentalLock.isLocked(series, locks)

    /** Changing categories could take a channel out of a locked one: it asks for the PIN while locks are on. */
    val categoriesGuarded: Boolean get() = parental.value.active && !unlocked

    /** A PIN is set and has not been given: Settings that change the locks ask for it. */
    val needsPin: Boolean get() = parental.value.hasPin && !unlocked

    private fun guard(locked: Boolean, name: String, action: () -> Unit) {
        if (locked) pinRequest = PinRequest("“$name” kilitli bir grupta.", action) else action()
    }

    /** Asks for the PIN (when one is set and not yet given) with [message], then does [action]. */
    fun requirePin(message: String, action: () -> Unit) {
        if (needsPin) pinRequest = PinRequest(message, action) else action()
    }

    enum class PinResult { OPEN, WRONG, WAIT }

    private var wrongPins = 0
    private var pinBlockedUntil = 0L

    /** After five wrong PINs in a row, none is tried for half a minute. */
    fun submitPin(pin: String): PinResult {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now < pinBlockedUntil) return PinResult.WAIT
        if (!PinCode.matches(pin, parental.value.pinHash)) {
            if (++wrongPins >= MAX_WRONG_PINS) {
                wrongPins = 0
                pinBlockedUntil = now + PIN_WAIT_MS
                return PinResult.WAIT
            }
            return PinResult.WRONG
        }
        wrongPins = 0
        unlocked = true
        val request = pinRequest
        pinRequest = null
        request?.onSuccess?.invoke()
        return PinResult.OPEN
    }

    fun cancelPin() {
        pinRequest = null
    }

    fun lockNow() {
        unlocked = false
        closeLocked()
    }

    /** Locked again: what is playing or open from a locked category stops, or it would go on without the PIN. */
    private fun closeLocked() {
        val lib = fullLibrary.value ?: return
        val channel = currentChannelId?.let { id -> lib.channels.firstOrNull { it.id == id } }
        val movie = playingVodId?.let { id -> lib.movies.firstOrNull { it.id == id } }
        val series = (currentEpisode?.first ?: (screen as? Screen.SeriesDetail)?.seriesId)?.let { id -> lib.series.firstOrNull { it.id == id } }
        // A past programme plays with neither a channel nor a film set (see playArchive).
        val archive = archiveChannelId?.takeIf { currentChannelId == null && playingVodId == null && player.ui.value.active }
            ?.let { id -> lib.channels.firstOrNull { it.id == id } }
        val playingLocked = channel?.let(::isLocked) == true || movie?.let(::isLocked) == true || archive?.let(::isLocked) == true ||
            (currentEpisode != null && series?.let(::isLocked) == true)
        if (playingLocked) stopPlayback()
        val openLocked = series?.let(::isLocked) == true && screen is Screen.SeriesDetail
        if ((playingLocked && screen == Screen.Player) || openLocked) {
            saved.remove<String>(KEY_SERIES)
            screen = Screen.Home
        }
    }

    /** Sets a new PIN (4 digits); false when it is not one. */
    fun setPin(pin: String): Boolean {
        if (!PinCode.isValid(pin)) return false
        unlocked = true
        viewModelScope.launch { settings.setPin(PinCode.hash(pin)) }
        return true
    }

    /** Takes the PIN away, and every lock with it. */
    fun removePin() {
        viewModelScope.launch { settings.setPin(null) }
    }

    fun setLocked(category: String, locked: Boolean) {
        viewModelScope.launch { settings.setLocked(category, locked) }
    }

    fun setHideLocked(hide: Boolean) {
        viewModelScope.launch { settings.setHideLocked(hide) }
    }

    // ---------------------------------------------------------------- settings

    var settingsSection by mutableStateOf<SettingsSection?>(null)

    /** Ayarlar › Hakkında › Tuş testi is open over the section. */
    var keyTestOpen by mutableStateOf(false)

    fun setForceTvUi(on: Boolean) {
        viewModelScope.launch { settings.setForceTvUi(on) }
    }

    /** Full-screen video: fit (bars) or fill (cropped), switched by pinching. */
    var fillVideo by mutableStateOf(false)

    /** Hides a group of the list (live, films or series) everywhere, or shows it again. */
    fun setGroupHidden(group: String, hidden: Boolean) {
        viewModelScope.launch { settings.setGroupHidden(group, hidden) }
    }

    fun savePlayerPrefs(prefs: PlayerPrefs) {
        viewModelScope.launch { settings.savePlayerPrefs(prefs) }
    }

    fun saveLookPrefs(prefs: LookPrefs) {
        viewModelScope.launch { settings.saveLookPrefs(prefs) }
    }

    /**
     * A change to the saved lists. When the keystore cannot open them just now the store writes nothing
     * and throws; the reason shows instead of the app closing.
     */
    private suspend fun listsChange(write: suspend () -> Unit): Boolean = try {
        write()
        true
    } catch (e: IOException) {
        notice = e.message
        false
    }

    fun setRefreshOnStart(on: Boolean) {
        viewModelScope.launch { listsChange { settings.setRefreshOnStart(on) } }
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

    /**
     * The TV has no small player: a live stream whose picture leaves the screen (another tab, a
     * series, the start screen) stops, rather than playing on unseen. Checked on every move.
     */
    private fun stopLiveIfHidden() {
        if (!tvUi.value) return
        val ui = player.ui.value
        if (!ui.active || !ui.isLive) return
        val hidden = when (screen) {
            Screen.Home -> tab != HomeTab.LIVE
            is Screen.SeriesDetail, Screen.Import, Screen.Start -> true
            else -> false
        }
        if (hidden) stopPlayback()
    }

    init {
        // Lists from a tablet on a TV with none yet: the one in use there starts here too.
        transfer.onReceived = {
            viewModelScope.launch {
                val now = settings.playlist.first()
                if (now != null && library.value == null) activate(now, keepPrevious = false)
            }
        }
    }

    override fun onCleared() {
        transfer.stopReceiving()
        transfer.stopSending()
        player.release()
    }

    private fun openPlayer() {
        if (screen != Screen.Player) returnTo = screen
        screen = Screen.Player
    }

    /** The last channel, started in the background; any channel started or stopped meanwhile cancels it. */
    private var resumeJob: Job? = null

    private fun resumeLater() {
        resumeJob?.cancel()
        resumeJob = viewModelScope.launch { resumeLastChannel() }
    }

    private suspend fun resumeLastChannel() {
        val id = settings.lastChannel.first() ?: return
        val channel = library.value?.channels?.firstOrNull { it.id == id }?.takeUnless(::isLocked) ?: return
        val order = settings.sourceOrder.first()
        // Anything chosen while the store was read (a channel, a film) stays: the last channel does not replace it.
        if (currentChannelId != null || player.ui.value.active) return
        playChannel(channel, order, fullscreen = false)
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
        private const val MAX_WRONG_PINS = 5
        /** How long a reminder's channel waits for its list to load. */
        private const val REMINDER_WAIT_MS = 3 * 60_000L
        /** Back from another app's screen after this long, the parental lock closes as on leaving the app. */
        private const val OUTSIDE_LOCK_MS = 10 * 60_000L
        private const val PIN_WAIT_MS = 30_000L
        /** The "Favoriler" chip's key among the group names. */
        const val FAVORITES_GROUP = "\u0000fav"
        /** The live list's "Son izlenenler". */
        const val RECENT_GROUP = "\u0000recent"
        private const val SLEEP_WARNING_MS = 60_000L
        /** Quick next / previous presses: the channel connects once they stop for this long. */
        private const val ZAP_SETTLE_MS = 450L
        /** A film or episode playing saves where it is this often (a crash or power cut loses no more). */
        private const val PROGRESS_SAVE_MS = 30_000L
        private const val MAX_SHIFT_MS = 60_000L
        private const val EPG_RETRY_MS = 60 * 60 * 1000L
        private const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
        private const val SHIFT_SETTLE_MS = 700L
        private const val UPDATE_EVERY_MS = 20 * 60 * 60 * 1000L
        private const val UPDATE_LOOK_MS = 60 * 60 * 1000L
        private const val SUBTITLE_DIR = "subtitles"
        private const val KEY_TAB = "tab"
        private const val BOOT_PREFS = "player_boot"
        private const val KEY_BUFFER = "buffer"
        private const val KEY_LIVE_GROUP = "live_group"
        private const val KEY_SERIES = "series"
        private const val KEY_MOVIE = "movie"
        private const val KEY_EPISODE = "episode"
    }
}
