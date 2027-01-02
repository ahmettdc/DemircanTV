package com.demircantv.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.demircantv.core.classify.GroupOverride
import com.demircantv.core.library.CategoryEdits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

enum class SourceKind { URL, FILE, XTREAM }

/**
 * Where a film or episode was left. For an episode also its series, season and number: an Xtream
 * series' episodes are not known until it is opened, and "İzlemeye devam et" still names it.
 */
data class WatchProgress(
    val positionMs: Long,
    val durationMs: Long,
    val savedAt: Long,
    val seriesId: String? = null,
    val season: Int = 0,
    val number: Int = 0,
) {
    /** Watched to the end, credits included: at most 7% or a minute left (a 2-hour film: 8 minutes). */
    val finished: Boolean
        get() = durationMs > 0 && durationMs - positionMs <= maxOf(durationMs * 7 / 100, 60_000L)

    /** Where to start next time, or 0: from the start when barely begun or already finished. */
    val resumeAtMs: Long
        get() = if (positionMs < 60_000L || finished) 0L else positionMs - 5_000L
}

/**
 * Where the playlist comes from. [source] is an http(s) M3U address, a content:// file, or for an
 * Xtream account its player_api.php address (which carries the login, see [XtreamAccount]).
 */
data class PlaylistConfig(
    val name: String,
    val source: String,
    val kind: SourceKind,
    val refreshOnStart: Boolean,
    /** Which of the saved lists (Settings › Listeler); the first list, from before there were several, is [MAIN_ID]. */
    val id: String = MAIN_ID,
    /** A guide (XMLTV) address the user gave for this list, in place of the one the list names. */
    val epgUrl: String? = null,
) {
    val isFile: Boolean get() = kind == SourceKind.FILE
    val xtream: XtreamAccount? get() = if (kind == SourceKind.XTREAM) XtreamAccount.fromApiUrl(source) else null

    companion object {
        const val MAIN_ID = "main"
        private val ID = Regex("[a-z0-9]{1,24}")

        fun newId(): String = "l" + java.util.UUID.randomUUID().toString().replace("-", "").take(10)

        fun isId(id: String): Boolean = ID.matches(id)
    }
}

private const val MAX_REMINDERS = 50

/** Kept out of the open part of a backup: sealed (lists, PIN) or this device's own. */
internal val NOT_IN_BACKUP = setOf(
    "playlists_enc", "active_playlist",
    "playlist_name", "playlist_source_enc", "playlist_is_file", "playlist_kind", "refresh_on_start",
    "parental_pin", "parental_locked", "parental_hide",
    "update_checked_at", "gestures_seen",
)

/** Settings › Ebeveyn kilidi. */
data class ParentalPrefs(
    /** "salt:hash" of the PIN (see [com.demircantv.core.library.PinCode]); null: no PIN. */
    val pinHash: String? = null,
    /** Categories (the list's groups or the user's own) that ask for the PIN. */
    val locked: Set<String> = emptySet(),
    /** Locked things are not listed at all, nor found by search, until the PIN is given. */
    val hideLocked: Boolean = false,
) {
    val hasPin: Boolean get() = pinHash != null
    /** Something is locked. */
    val active: Boolean get() = pinHash != null && locked.isNotEmpty()
}

/** What the user changed about how the list is read: hidden groups, split sources. */
data class LibraryChoices(
    /** Only [GroupOverride.HIDDEN]: whether a group is live, films or series is the app's guess. */
    val groupTypes: Map<String, GroupOverride> = emptyMap(),
    /** [com.demircantv.core.util.SourceKey]s of sources that are channels of their own. */
    val splitKeys: Set<String> = emptySet(),
)

/** Settings › Oynatıcı. */
data class PlayerPrefs(
    /** Films and episodes start where they were left (with "Baştan başla"). */
    val resume: Boolean = true,
    /** A source that fails or freezes makes way for the channel's next one. */
    val autoFailover: Boolean = true,
    /**
     * The screen follows the video's frame rate: [FRAME_RATE_ALWAYS], [FRAME_RATE_VOD] (films and
     * episodes only: a channel change then never waits for the screen) or [FRAME_RATE_OFF].
     */
    val frameRate: Int = FRAME_RATE_ALWAYS,
    /** 0 quick start, 1 balanced, 2 fewer stalls; takes effect at the next start of the app. */
    val buffer: Int = 0,
    /** Subtitle size: 0 small, 1 normal, 2 large, 3 very large. */
    val subtitleSize: Int = 1,
    /** Behind the subtitle: 0 an outline only, 1 a half-see-through box, 2 a black box. */
    val subtitleBackground: Int = 0,
) {
    val matchFrameRate: Boolean get() = frameRate != FRAME_RATE_OFF

    companion object {
        const val FRAME_RATE_ALWAYS = 0
        const val FRAME_RATE_VOD = 1
        const val FRAME_RATE_OFF = 2
    }
}

/** A programme the user wants to be told about before it starts; [listId] is the list it was set in (null before it was kept). */
data class Reminder(val channelId: String, val channelName: String, val start: Long, val stop: Long, val title: String, val listId: String? = null) {
    val key: String get() = "$channelId@$start"
}

/** Settings › Rehber. */
data class EpgPrefs(
    val enabled: Boolean = true,
    /** Moves every programme time: for a guide whose clock is off. */
    val shiftMinutes: Int = 0,
)

/** Settings › Görünüm. */
data class LookPrefs(
    val channelNumbers: Boolean = true,
    val dense: Boolean = false,
    /** The app opens on a choice of Canlı TV, Filmler and Diziler; off: straight into Canlı TV. */
    val startChooser: Boolean = true,
    /** The whole interface's size in percent; 0: the device's own (85 on a TV, 100 on the tablet). */
    val uiScale: Int = 0,
)

// A settings file that cannot be read starts empty rather than crashing every start.
private val Context.dataStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Small settings kept on this device. The playlist address is stored encrypted ([SecretBox]);
 * the rest (favourites, last channel) is not secret.
 */
class SettingsStore(private val context: Context) {

    private val box = SecretBox("demircantv.playlist")

    /**
     * Every write goes through here. DataStore runs a change in the context of whoever asked for it,
     * so a change asked for from the screen would run on the main thread: here it runs in the background.
     */
    private suspend fun edit(change: suspend (MutablePreferences) -> Unit): Preferences =
        withContext(Dispatchers.IO) { context.dataStore.edit(change) }

    private object Keys {
        val playlistName = stringPreferencesKey("playlist_name")
        val playlistSource = stringPreferencesKey("playlist_source_enc")
        val playlistIsFile = booleanPreferencesKey("playlist_is_file")
        val playlistKind = stringPreferencesKey("playlist_kind")
        val refreshOnStart = booleanPreferencesKey("refresh_on_start")
        /** Favourite channel, film and series ids ("ch:…", "mv:…", "sr:…"). */
        val favorites = stringSetPreferencesKey("favorites")
        val lastChannel = stringPreferencesKey("last_channel")
        /** "channelId<TAB>key,key,…": the order to try the channel's sources in, by SourceKey. No addresses are stored. */
        val sourceOrder = stringSetPreferencesKey("preferred_sources")
        /** The user's own categories, one per line, in order. */
        val customCategories = stringPreferencesKey("custom_categories")
        /** "channelId<TAB>category": put into that category by hand. */
        val categoryAdded = stringSetPreferencesKey("category_added")
        /** "channelId<TAB>group": taken out of that group of the list. */
        val categoryRemoved = stringSetPreferencesKey("category_removed")
        /** "id<TAB>position<TAB>length<TAB>saved at", in milliseconds. */
        val watchProgress = stringSetPreferencesKey("watch_progress")
        val dismissedContinue = stringSetPreferencesKey("continue_dismissed")
        val recentChannels = stringPreferencesKey("recent_channels")
        /** "TYPE<TAB>group name", TYPE a [GroupOverride]. */
        val groupTypes = stringSetPreferencesKey("group_types")
        val splitSources = stringSetPreferencesKey("split_sources")
        val resume = booleanPreferencesKey("resume_vod")
        val autoFailover = booleanPreferencesKey("auto_failover")
        val matchFrameRate = booleanPreferencesKey("match_frame_rate")
        val frameRate = intPreferencesKey("frame_rate")
        val buffer = intPreferencesKey("player_buffer")
        val subtitleSize = intPreferencesKey("subtitle_size")
        val subtitleBackground = intPreferencesKey("subtitle_background")
        val channelNumbers = booleanPreferencesKey("channel_numbers")
        val dense = booleanPreferencesKey("dense_list")
        val startChooser = booleanPreferencesKey("start_chooser")
        val uiScale = intPreferencesKey("ui_scale")
        val epgEnabled = booleanPreferencesKey("epg_enabled")
        val epgShift = intPreferencesKey("epg_shift")
        val reminders = stringSetPreferencesKey("reminders")
        val autoUpdate = booleanPreferencesKey("auto_update")
        val updateCheckedAt = longPreferencesKey("update_checked_at")
        val gesturesSeen = booleanPreferencesKey("gestures_seen")
        val forceTvUi = booleanPreferencesKey("force_tv_ui")
        /** Every saved list as an encrypted JSON array (the addresses carry logins). */
        val playlists = stringPreferencesKey("playlists_enc")
        val activePlaylist = stringPreferencesKey("active_playlist")
        val pinHash = stringPreferencesKey("parental_pin")
        val lockedGroups = stringSetPreferencesKey("parental_locked")
        val hideLocked = booleanPreferencesKey("parental_hide")
    }

    val parental: Flow<ParentalPrefs> = context.dataStore.data.map { p ->
        ParentalPrefs(p[Keys.pinHash], p[Keys.lockedGroups].orEmpty(), p[Keys.hideLocked] ?: false)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** [hash] null takes the PIN away, and with it every lock. */
    suspend fun setPin(hash: String?) {
        edit {
            if (hash == null) {
                it.remove(Keys.pinHash)
                it.remove(Keys.lockedGroups)
            } else {
                it[Keys.pinHash] = hash
            }
        }
    }

    suspend fun setLocked(group: String, locked: Boolean) {
        edit {
            val now = it[Keys.lockedGroups].orEmpty()
            it[Keys.lockedGroups] = if (locked) now + group else now - group
        }
    }

    suspend fun setHideLocked(hide: Boolean) {
        edit { it[Keys.hideLocked] = hide }
    }

    val choices: Flow<LibraryChoices> = context.dataStore.data.map { p ->
        LibraryChoices(
            groupTypes = p[Keys.groupTypes].orEmpty().mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@mapNotNull null
                // 0.1.20 could also set a group's type; that choice is no longer offered, nor used.
                if (line.substring(0, tab) != GroupOverride.HIDDEN.name) return@mapNotNull null
                line.substring(tab + 1) to GroupOverride.HIDDEN
            }.toMap(),
            splitKeys = p[Keys.splitSources].orEmpty(),
        )
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Hides a group of the list everywhere, or shows it again. */
    suspend fun setGroupHidden(group: String, hidden: Boolean) {
        edit { p ->
            val kept = p[Keys.groupTypes].orEmpty().filterNot { it.substringAfter('\t') == group }
            p[Keys.groupTypes] = if (hidden) (kept + "${GroupOverride.HIDDEN.name}\t$group").toSet() else kept.toSet()
        }
    }

    /** A split-off source (by SourceKey) is a channel of its own, or goes back to its channel. */
    suspend fun setSplit(key: String, split: Boolean) {
        edit { p ->
            val now = p[Keys.splitSources].orEmpty()
            p[Keys.splitSources] = if (split) now + key else now - key
        }
    }

    suspend fun clearSplits() {
        edit { it.remove(Keys.splitSources) }
    }

    val categories: Flow<CategoryEdits> = context.dataStore.data.map { p ->
        fun pairs(lines: Set<String>?): Map<String, Set<String>> = lines.orEmpty().mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            if (tab <= 0 || tab == line.length - 1) null else line.substring(0, tab) to line.substring(tab + 1)
        }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
        CategoryEdits(
            custom = p[Keys.customCategories].orEmpty().split('\n').filter { it.isNotBlank() },
            added = pairs(p[Keys.categoryAdded]),
            removed = pairs(p[Keys.categoryRemoved]),
        )
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun saveCategories(edits: CategoryEdits) {
        fun lines(map: Map<String, Set<String>>) = map.flatMap { (id, set) -> set.map { "$id\t$it" } }.toSet()
        edit {
            it[Keys.customCategories] = edits.custom.joinToString("\n")
            it[Keys.categoryAdded] = lines(edits.added)
            it[Keys.categoryRemoved] = lines(edits.removed)
        }
    }

    val playerPrefs: Flow<PlayerPrefs> = context.dataStore.data.map { p ->
        PlayerPrefs(
            resume = p[Keys.resume] ?: true,
            autoFailover = p[Keys.autoFailover] ?: true,
            // Before the three choices it was on or off: off stays off.
            frameRate = (p[Keys.frameRate] ?: if (p[Keys.matchFrameRate] == false) PlayerPrefs.FRAME_RATE_OFF else PlayerPrefs.FRAME_RATE_ALWAYS).coerceIn(0, 2),
            buffer = (p[Keys.buffer] ?: 0).coerceIn(0, 2),
            subtitleSize = (p[Keys.subtitleSize] ?: 1).coerceIn(0, 3),
            subtitleBackground = (p[Keys.subtitleBackground] ?: 0).coerceIn(0, 2),
        )
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun savePlayerPrefs(prefs: PlayerPrefs) {
        edit {
            it[Keys.resume] = prefs.resume
            it[Keys.autoFailover] = prefs.autoFailover
            it[Keys.frameRate] = prefs.frameRate
            it[Keys.matchFrameRate] = prefs.matchFrameRate
            it[Keys.buffer] = prefs.buffer
            it[Keys.subtitleSize] = prefs.subtitleSize
            it[Keys.subtitleBackground] = prefs.subtitleBackground
        }
    }

    val lookPrefs: Flow<LookPrefs> = context.dataStore.data.map { p ->
        LookPrefs(channelNumbers = p[Keys.channelNumbers] ?: true, dense = p[Keys.dense] ?: false, startChooser = p[Keys.startChooser] ?: true, uiScale = p[Keys.uiScale] ?: 0)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun saveLookPrefs(prefs: LookPrefs) {
        edit {
            it[Keys.channelNumbers] = prefs.channelNumbers
            it[Keys.dense] = prefs.dense
            it[Keys.startChooser] = prefs.startChooser
            it[Keys.uiScale] = prefs.uiScale
        }
    }

    val epgPrefs: Flow<EpgPrefs> = context.dataStore.data.map { p ->
        EpgPrefs(enabled = p[Keys.epgEnabled] ?: true, shiftMinutes = p[Keys.epgShift] ?: 0)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun saveEpgPrefs(prefs: EpgPrefs) {
        edit {
            it[Keys.epgEnabled] = prefs.enabled
            it[Keys.epgShift] = prefs.shiftMinutes
        }
    }

    /** Reminders, soonest first. */
    val reminders: Flow<List<Reminder>> = context.dataStore.data.map { p ->
        p[Keys.reminders].orEmpty().mapNotNull(::parseReminder).sortedBy { it.start }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun addReminder(r: Reminder) {
        edit { p ->
            val kept = p[Keys.reminders].orEmpty().filterNot { parseReminder(it)?.key == r.key }
            // The list's id last: a line without it (from an earlier version) still reads.
            val line = listOfNotNull(r.channelId, r.start.toString(), r.stop.toString(), r.channelName, r.title, r.listId).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
            p[Keys.reminders] = (kept + line).takeLast(MAX_REMINDERS).toSet()
        }
    }

    suspend fun removeReminder(key: String) {
        edit { p -> p[Keys.reminders] = p[Keys.reminders].orEmpty().filterNot { parseReminder(it)?.key == key }.toSet() }
    }

    /** Drops reminders whose programme has started (and lines that cannot be read). */
    suspend fun pruneReminders(now: Long) {
        edit { p ->
            val all = p[Keys.reminders] ?: return@edit
            val kept = all.filter { line -> parseReminder(line)?.let { it.start > now } == true }.toSet()
            if (kept.size != all.size) p[Keys.reminders] = kept
        }
    }

    private fun parseReminder(line: String): Reminder? {
        val f = line.split('\t')
        if (f.size < 5) return null
        return Reminder(f[0], f[3], f[1].toLongOrNull() ?: return null, f[2].toLongOrNull() ?: return null, f[4], f.getOrNull(5)?.ifEmpty { null })
    }

    val autoUpdate: Flow<Boolean> = context.dataStore.data.map { it[Keys.autoUpdate] ?: true }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Hidden (Ayarlar › Hakkında › Tuş testi): the TV's remote-control behaviour on a tablet, to try it. */
    val forceTvUi: Flow<Boolean> = context.dataStore.data.map { it[Keys.forceTvUi] ?: false }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun setForceTvUi(on: Boolean) {
        edit { it[Keys.forceTvUi] = on }
    }

    suspend fun setAutoUpdate(on: Boolean) {
        edit { it[Keys.autoUpdate] = on }
    }

    val updateCheckedAt: Flow<Long> = context.dataStore.data.map { it[Keys.updateCheckedAt] ?: 0L }

    suspend fun setUpdateCheckedAt(at: Long) {
        edit { it[Keys.updateCheckedAt] = at }
    }

    /** The full-screen player's gesture help was shown once. */
    val gesturesSeen: Flow<Boolean> = context.dataStore.data.map { it[Keys.gesturesSeen] ?: false }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun setGesturesSeen(seen: Boolean) {
        edit { it[Keys.gesturesSeen] = seen }
    }

    /**
     * Film or episode id → where it was left. Like the other settings flows, read off the main thread
     * and passed on only when it changed: every channel change writes the store (the last channel).
     */
    val watchProgress: Flow<Map<String, WatchProgress>> = context.dataStore.data.map { p ->
        p[Keys.watchProgress].orEmpty().mapNotNull(::parseProgress).toMap()
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** [episode]: the series id, season and number when [id] is an episode. */
    suspend fun saveProgress(id: String, positionMs: Long, durationMs: Long, episode: Triple<String, Int, Int>? = null) {
        edit { p ->
            val kept = p[Keys.watchProgress].orEmpty().mapNotNull(::parseProgress).filter { it.first != id }
                .sortedByDescending { it.second.savedAt }.take(MAX_PROGRESS - 1)
            val now = WatchProgress(
                positionMs,
                durationMs,
                System.currentTimeMillis(),
                seriesId = episode?.first,
                season = episode?.second ?: 0,
                number = episode?.third ?: 0,
            )
            p[Keys.watchProgress] = (kept + (id to now)).map { (key, w) -> progressLine(key, w) }.toSet()
        }
    }

    /**
     * Marks films or episodes watched to the end, or ([watched] false) takes their marks and places
     * off. [items]: id → the episode's series id, season and number (null for a film), in watching
     * order: the last one counts as the last watched, so "İzlemeye devam et" offers the one after it.
     * Answers how they were before (null: nothing saved), for [restoreProgress] to put back.
     */
    suspend fun setWatched(items: List<Pair<String, Triple<String, Int, Int>?>>, watched: Boolean): Map<String, WatchProgress?> {
        if (items.isEmpty()) return emptyMap()
        var before: Map<String, WatchProgress?> = emptyMap()
        edit { p ->
            val old = p[Keys.watchProgress].orEmpty().mapNotNull(::parseProgress).toMap()
            before = items.associate { (id, _) -> id to old[id] }
            val ids = items.mapTo(HashSet()) { it.first }
            val kept = old.filterKeys { it !in ids }.toList()
            val now = System.currentTimeMillis()
            val marked = if (!watched) emptyList() else items.mapIndexed { i, (id, episode) ->
                // The length is kept where it is known; a mark alone counts as the whole of it.
                val length = old[id]?.durationMs?.takeIf { it > 0 } ?: MARKED_LENGTH
                id to WatchProgress(length, length, now - (items.size - 1 - i), episode?.first, episode?.second ?: 0, episode?.third ?: 0)
            }
            p[Keys.watchProgress] = (kept + marked).sortedByDescending { it.second.savedAt }.take(MAX_PROGRESS)
                .map { (key, w) -> progressLine(key, w) }.toSet()
        }
        return before
    }

    /**
     * Puts films and episodes back exactly as [entries] has them (their place and when it was saved;
     * null: nothing saved), e.g. [setWatched]'s answer for "Geri al". Answers how they were before this.
     */
    suspend fun restoreProgress(entries: Map<String, WatchProgress?>): Map<String, WatchProgress?> {
        if (entries.isEmpty()) return emptyMap()
        var before: Map<String, WatchProgress?> = emptyMap()
        edit { p ->
            val old = p[Keys.watchProgress].orEmpty().mapNotNull(::parseProgress).toMap()
            before = entries.keys.associateWith { old[it] }
            val kept = old.filterKeys { it !in entries }.toList()
            val back = entries.mapNotNull { (id, w) -> w?.let { id to it } }
            p[Keys.watchProgress] = (kept + back).sortedByDescending { it.second.savedAt }.take(MAX_PROGRESS)
                .map { (key, w) -> progressLine(key, w) }.toSet()
        }
        return before
    }

    private fun progressLine(id: String, w: WatchProgress): String {
        val base = "$id\t${w.positionMs}\t${w.durationMs}\t${w.savedAt}"
        // A series id never holds a tab: it is made by this app or a number from the Xtream server.
        return if (w.seriesId == null || '\t' in w.seriesId) base else "$base\t${w.seriesId}\t${w.season}\t${w.number}"
    }

    private fun parseProgress(line: String): Pair<String, WatchProgress>? {
        val parts = line.split('\t')
        if (parts.size != 4 && parts.size != 7) return null
        val (pos, dur, at) = parts.subList(1, 4).map { it.toLongOrNull() ?: return null }
        if (parts.size == 4) return parts[0] to WatchProgress(pos, dur, at)
        val season = parts[5].toIntOrNull() ?: return null
        val number = parts[6].toIntOrNull() ?: return null
        return parts[0] to WatchProgress(pos, dur, at, parts[4].ifEmpty { null }, season, number)
    }

    /**
     * Rows taken off "İzlemeye devam et", as "id<TAB>savedAt": a row comes back by itself once that
     * film or episode is watched again. Where it was left is kept.
     */
    val dismissedContinue: Flow<Set<String>> = context.dataStore.data.map { it[Keys.dismissedContinue].orEmpty() }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun dismissContinue(key: String) {
        edit { p ->
            val now = p[Keys.dismissedContinue].orEmpty()
            p[Keys.dismissedContinue] = (now.toList().takeLast(MAX_DISMISSED - 1) + key).toSet()
        }
    }

    /** Channel ids, the last watched first. Before 0.1.24 only the last one was kept. */
    val recentChannels: Flow<List<String>> = context.dataStore.data.map { p ->
        p[Keys.recentChannels]?.split('\n')?.filter { it.isNotEmpty() } ?: listOfNotNull(p[Keys.lastChannel])
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Every saved list, and which one is in use. Decrypted only when they change, and off the main thread. */
    private val lists: Flow<Pair<List<PlaylistConfig>, String?>> = context.dataStore.data
        .map { p -> RawLists(p[Keys.playlists], p[Keys.activePlaylist], legacy(p)) }
        .distinctUntilChanged()
        .map { raw -> raw.decode() to raw.active }
        .flowOn(Dispatchers.Default)

    val playlists: Flow<List<PlaylistConfig>> = lists.map { it.first }.distinctUntilChanged()

    /** The list in use. */
    val playlist: Flow<PlaylistConfig?> = lists.map { (all, active) -> all.firstOrNull { it.id == active } ?: all.firstOrNull() }
        .distinctUntilChanged()

    val favorites: Flow<Set<String>> = context.dataStore.data.map { it[Keys.favorites] ?: emptySet() }.distinctUntilChanged().flowOn(Dispatchers.Default)

    val lastChannel: Flow<String?> = context.dataStore.data.map { it[Keys.lastChannel] }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /**
     * Channel id → [com.demircantv.core.util.SourceKey]s in the order to try them (see
     * [com.demircantv.core.merge.SourceOrder]). Before 0.1.21 only the first was stored.
     */
    val sourceOrder: Flow<Map<String, List<String>>> = context.dataStore.data.map { p ->
        p[Keys.sourceOrder].orEmpty().mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1).split(',').filter { it.isNotEmpty() }
        }.toMap()
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** [keys] null forgets the order, so the quality order applies again. */
    suspend fun setSourceOrder(channelId: String, keys: List<String>?) {
        edit {
            val kept = it[Keys.sourceOrder].orEmpty().filterNot { line -> line.substringBeforeLast('\t') == channelId }
            it[Keys.sourceOrder] = if (keys.isNullOrEmpty()) kept.toSet() else (kept + "$channelId\t${keys.joinToString(",")}").toSet()
        }
    }

    /** Adds [config] or replaces the list with its id, and makes it the one in use. */
    suspend fun savePlaylist(config: PlaylistConfig) = editLists { all, _ ->
        val i = all.indexOfFirst { it.id == config.id }
        (if (i < 0) all + config else all.toMutableList().apply { set(i, config) }) to config.id
    }

    suspend fun setActivePlaylist(id: String) = editLists { all, _ -> all to id }

    suspend fun deletePlaylist(id: String) = editLists { all, active -> all.filterNot { it.id == id } to active.takeIf { it != id } }

    /** "Her açılışta güncelle" of the list in use. */
    suspend fun setRefreshOnStart(on: Boolean) = editLists { all, active ->
        all.map { if (it.id == active) it.copy(refreshOnStart = on) else it } to active
    }

    /** [change] gets the lists and the id of the one in use, and gives them back changed. */
    private suspend fun editLists(change: (List<PlaylistConfig>, String?) -> Pair<List<PlaylistConfig>, String?>) {
        edit { p ->
            val raw = RawLists(p[Keys.playlists], p[Keys.activePlaylist], legacy(p))
            val before = raw.decodeForChange() // throws rather than write over lists it cannot open
            val current = raw.active?.takeIf { id -> before.any { it.id == id } } ?: before.firstOrNull()?.id
            val (all, active) = change(before, current)
            if (all.isEmpty()) p.remove(Keys.playlists) else p[Keys.playlists] = box.encrypt(encode(all))
            val keep = active?.takeIf { id -> all.any { it.id == id } } ?: all.firstOrNull()?.id
            if (keep != null) p[Keys.activePlaylist] = keep else p.remove(Keys.activePlaylist)
            // The single list of versions before 0.1.22 now lives in the array.
            listOf(Keys.playlistName, Keys.playlistSource, Keys.playlistKind).forEach { p.remove(it) }
            p.remove(Keys.playlistIsFile)
            p.remove(Keys.refreshOnStart)
        }
    }

    // ---------------------------------------------------------------- backup

    /**
     * Every setting for a backup file, by key name. Not in it: the lists, the PIN and its locks
     * (those go in the file's sealed part, see [backupSecrets]), nor what belongs to this device.
     */
    suspend fun backupValues(): Map<String, Any> =
        context.dataStore.data.first().asMap().mapKeys { it.key.name }.filterKeys { it !in NOT_IN_BACKUP }

    /**
     * The sealed part of a backup: the lists and which one is in use, the PIN and its locks. Lists
     * from a file stay behind: the file is on this device only.
     */
    suspend fun backupSecrets(): JSONObject {
        val p = context.dataStore.data.first()
        val raw = RawLists(p[Keys.playlists], p[Keys.activePlaylist], legacy(p))
        val lists = raw.decode().filterNot { it.isFile }
        return JSONObject()
            .put("lists", JSONArray(encode(lists)))
            .put("active", raw.active?.takeIf { id -> lists.any { it.id == id } } ?: JSONObject.NULL)
            .put("pin", p[Keys.pinHash] ?: JSONObject.NULL)
            .put("locked", JSONArray(p[Keys.lockedGroups].orEmpty().toList()))
            .put("hide", p[Keys.hideLocked] ?: false)
    }

    /**
     * Puts a backup's settings in place of this device's. The lists, the PIN and its locks change
     * only with [secrets] (the file's sealed part, opened with its password): its lists are added,
     * replacing lists with the same id.
     */
    /** The lists to send to the TV (Ayarlar › Listeler › TV'ye gönder): every one but files, which stay on this device. */
    suspend fun listsForTransfer(): String {
        val raw = lists.first()
        val all = raw.first.filterNot { it.isFile }
        return JSONObject()
            .put("v", 1)
            .put("lists", JSONArray(encode(all)))
            .put("active", raw.second?.takeIf { id -> all.any { it.id == id } } ?: JSONObject.NULL)
            .toString()
    }

    /**
     * Takes the lists a tablet sent: each one not here yet (by its address) is added, under an id of
     * its own when that id is taken. The list in use stays; with none, the sender's becomes it.
     * Returns the names added.
     */
    suspend fun receiveLists(json: String): List<String> {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: throw java.io.IOException("Gelen liste okunamadı.")
        val incoming = listsFromJson(o.optJSONArray("lists")?.toString() ?: "[]").filterNot { it.isFile }
        val wantedActive = o.optString("active").takeIf { !o.isNull("active") }
        val added = ArrayList<String>()
        edit { p ->
            val raw = RawLists(p[Keys.playlists], p[Keys.activePlaylist], legacy(p))
            val before = raw.decodeForChange() // throws rather than write over lists it cannot open
            val all = before.toMutableList()
            var newActive: String? = null
            incoming.forEach { c ->
                if (all.any { it.source == c.source && it.kind == c.kind }) return@forEach
                val id = if (all.any { it.id == c.id }) PlaylistConfig.newId() else c.id
                all += c.copy(id = id)
                added += c.name
                if (c.id == wantedActive) newActive = id
            }
            if (added.isEmpty()) return@edit
            p[Keys.playlists] = box.encrypt(encode(all))
            p[Keys.activePlaylist] = raw.active?.takeIf { id -> all.any { it.id == id } } ?: newActive ?: all.first().id
            listOf(Keys.playlistName, Keys.playlistSource, Keys.playlistKind).forEach { p.remove(it) }
            p.remove(Keys.playlistIsFile)
            p.remove(Keys.refreshOnStart)
        }
        return added
    }

    suspend fun restore(values: Map<String, Any>, secrets: JSONObject?) {
        edit { p ->
            p.asMap().keys.filter { it.name !in NOT_IN_BACKUP }.forEach { p.remove(it) }
            values.forEach { (name, value) ->
                if (name in NOT_IN_BACKUP) return@forEach
                @Suppress("UNCHECKED_CAST")
                when (value) {
                    is Boolean -> p[booleanPreferencesKey(name)] = value
                    is Int -> p[intPreferencesKey(name)] = value
                    is Long -> p[longPreferencesKey(name)] = value
                    is Float -> p[floatPreferencesKey(name)] = value
                    is Double -> p[doublePreferencesKey(name)] = value
                    is String -> p[stringPreferencesKey(name)] = value
                    is Set<*> -> p[stringSetPreferencesKey(name)] = value.filterIsInstance<String>().toSet()
                }
            }
            if (secrets == null) return@edit
            val pin = secrets.optString("pin").takeIf { secrets.has("pin") && !secrets.isNull("pin") && it.contains(':') }
            if (pin != null) p[Keys.pinHash] = pin else p.remove(Keys.pinHash)
            val locked = secrets.optJSONArray("locked")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } }.orEmpty()
            if (pin != null && locked.isNotEmpty()) p[Keys.lockedGroups] = locked.toSet() else p.remove(Keys.lockedGroups)
            p[Keys.hideLocked] = pin != null && secrets.optBoolean("hide", false)

            val raw = RawLists(p[Keys.playlists], p[Keys.activePlaylist], legacy(p))
            val incoming = listsFromJson(secrets.optJSONArray("lists")?.toString() ?: "[]").filterNot { it.isFile }
            if (incoming.isEmpty()) return@edit
            val before = raw.decodeForChange() // throws rather than write over lists it cannot open
            val all = before.filterNot { b -> incoming.any { it.id == b.id } } + incoming
            p[Keys.playlists] = box.encrypt(encode(all))
            val wanted = secrets.optString("active").takeIf { id -> !secrets.isNull("active") && all.any { it.id == id } }
            p[Keys.activePlaylist] = wanted ?: raw.active?.takeIf { id -> all.any { it.id == id } } ?: all.first().id
            listOf(Keys.playlistName, Keys.playlistSource, Keys.playlistKind).forEach { p.remove(it) }
            p.remove(Keys.playlistIsFile)
            p.remove(Keys.refreshOnStart)
        }
    }

    /** Adds a channel, a film or a series to the favourites, or takes it off. */
    suspend fun toggleFavorite(id: String) {
        edit {
            val current = it[Keys.favorites] ?: emptySet()
            it[Keys.favorites] = if (id in current) current - id else current + id
        }
    }

    suspend fun setLastChannel(channelId: String) {
        edit { p ->
            val before = p[Keys.recentChannels]?.split('\n')?.filter { it.isNotEmpty() } ?: listOfNotNull(p[Keys.lastChannel])
            p[Keys.lastChannel] = channelId
            // Ids are made by the app from names and addresses; a line break would split one in two.
            if ('\n' !in channelId) {
                p[Keys.recentChannels] = (listOf(channelId) + before.filter { it != channelId }).take(MAX_RECENT).joinToString("\n")
            }
        }
    }

    private fun legacy(p: androidx.datastore.preferences.core.Preferences) =
        RawPlaylist(p[Keys.playlistName], p[Keys.playlistSource], p[Keys.playlistIsFile], p[Keys.playlistKind], p[Keys.refreshOnStart])

    private data class RawLists(val encrypted: String?, val active: String?, val legacy: RawPlaylist)

    /** The saved lists, to show them: none when they cannot be opened. */
    private fun RawLists.decode(): List<PlaylistConfig> = runCatching { decodeForChange() }.getOrDefault(emptyList())

    /**
     * The saved lists, for a change that writes them back. Throws when they are there but the
     * keystore cannot open them just now: writing then would put fewer lists (or none) in their
     * place for good. Lists that can never be opened again count as none, so the app can go on.
     */
    private fun RawLists.decodeForChange(): List<PlaylistConfig> {
        val sealed = encrypted ?: return listOfNotNull(legacy.toPlaylist())
        return listsFromJson(openSealed(sealed) ?: return emptyList())
    }

    /** The text the box sealed; null when it can never be opened, an exception when not just now. */
    private fun openSealed(sealed: String): String? = try {
        box.decrypt(sealed)
    } catch (_: javax.crypto.AEADBadTagException) {
        null // sealed with a key that is gone (the settings came back from a backup onto another device)
    } catch (_: IllegalArgumentException) {
        null // not something the box wrote
    } catch (e: Exception) {
        throw java.io.IOException("Kayıtlı listeler şu an açılamadı; hiçbir şey değiştirilmedi. Biraz sonra yeniden dene.", e)
    }

    private fun listsFromJson(json: String): List<PlaylistConfig> {
        return runCatching {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                val o = array.getJSONObject(i)
                val id = o.optString("id").takeIf(PlaylistConfig::isId) ?: return@mapNotNull null
                PlaylistConfig(
                    name = o.optString("name").ifEmpty { "Listem" },
                    source = o.optString("source").ifEmpty { return@mapNotNull null },
                    kind = SourceKind.entries.firstOrNull { it.name == o.optString("kind") } ?: SourceKind.URL,
                    refreshOnStart = o.optBoolean("refresh", true),
                    id = id,
                    epgUrl = o.optString("epg").ifBlank { null },
                )
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private fun encode(all: List<PlaylistConfig>): String = JSONArray().apply {
        all.forEach { c ->
            put(JSONObject().put("id", c.id).put("name", c.name).put("source", c.source).put("kind", c.kind.name).put("refresh", c.refreshOnStart).put("epg", c.epgUrl))
        }
    }.toString()

    private data class RawPlaylist(val name: String?, val encrypted: String?, val isFile: Boolean?, val kind: String?, val refresh: Boolean?)

    private fun RawPlaylist.toPlaylist(): PlaylistConfig? {
        val source = openSealed(encrypted ?: return null) ?: return null
        return PlaylistConfig(
            name = name ?: "Listem",
            source = source,
            kind = kind?.let { k -> SourceKind.entries.firstOrNull { it.name == k } }
                ?: if (isFile == true) SourceKind.FILE else SourceKind.URL,
            refreshOnStart = refresh ?: true,
        )
    }

    private companion object {
        const val MAX_PROGRESS = 500
        /** The length of a film or episode marked watched by hand before it was ever played. */
        private const val MARKED_LENGTH = 1L
        const val MAX_DISMISSED = 100
        const val MAX_RECENT = 20
    }
}
