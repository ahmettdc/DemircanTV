package com.demircantv.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

enum class SourceKind { URL, FILE, XTREAM }

/** Where a film or episode was left. */
data class WatchProgress(val positionMs: Long, val durationMs: Long, val savedAt: Long) {
    /** Watched to the end, credits included. */
    val finished: Boolean
        get() = durationMs > 0 && durationMs - positionMs <= maxOf(durationMs / 20, 60_000L)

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
) {
    val isFile: Boolean get() = kind == SourceKind.FILE
    val xtream: XtreamAccount? get() = if (kind == SourceKind.XTREAM) XtreamAccount.fromApiUrl(source) else null
}

private val Context.dataStore by preferencesDataStore(name = "settings")

/**
 * Small settings kept on this device. The playlist address is stored encrypted ([SecretBox]);
 * the rest (favourites, last channel) is not secret.
 */
class SettingsStore(private val context: Context) {

    private val box = SecretBox("demircantv.playlist")

    private object Keys {
        val playlistName = stringPreferencesKey("playlist_name")
        val playlistSource = stringPreferencesKey("playlist_source_enc")
        val playlistIsFile = booleanPreferencesKey("playlist_is_file")
        val playlistKind = stringPreferencesKey("playlist_kind")
        val refreshOnStart = booleanPreferencesKey("refresh_on_start")
        val favorites = stringSetPreferencesKey("favorites")
        val lastChannel = stringPreferencesKey("last_channel")
        /** "channelId<TAB>SourceKey": the source to try first on that channel. No addresses are stored. */
        val preferredSources = stringSetPreferencesKey("preferred_sources")
        /** "id<TAB>position<TAB>length<TAB>saved at", in milliseconds. */
        val watchProgress = stringSetPreferencesKey("watch_progress")
    }

    /** Film or episode id → where it was left. */
    val watchProgress: Flow<Map<String, WatchProgress>> = context.dataStore.data.map { p ->
        p[Keys.watchProgress].orEmpty().mapNotNull(::parseProgress).toMap()
    }

    suspend fun saveProgress(id: String, positionMs: Long, durationMs: Long) {
        context.dataStore.edit { p ->
            val kept = p[Keys.watchProgress].orEmpty().mapNotNull(::parseProgress).filter { it.first != id }
                .sortedByDescending { it.second.savedAt }.take(MAX_PROGRESS - 1)
            val now = WatchProgress(positionMs, durationMs, System.currentTimeMillis())
            p[Keys.watchProgress] = (kept + (id to now)).map { (key, w) -> "$key\t${w.positionMs}\t${w.durationMs}\t${w.savedAt}" }.toSet()
        }
    }

    private fun parseProgress(line: String): Pair<String, WatchProgress>? {
        val parts = line.split('\t')
        if (parts.size != 4) return null
        val (pos, dur, at) = parts.drop(1).map { it.toLongOrNull() ?: return null }
        return parts[0] to WatchProgress(pos, dur, at)
    }

    /** Decrypted only when the playlist's own keys change, and off the main thread. */
    val playlist: Flow<PlaylistConfig?> = context.dataStore.data
        .map { p -> RawPlaylist(p[Keys.playlistName], p[Keys.playlistSource], p[Keys.playlistIsFile], p[Keys.playlistKind], p[Keys.refreshOnStart]) }
        .distinctUntilChanged()
        .map { it.toPlaylist() }
        .flowOn(Dispatchers.Default)

    val favorites: Flow<Set<String>> = context.dataStore.data.map { it[Keys.favorites] ?: emptySet() }

    val lastChannel: Flow<String?> = context.dataStore.data.map { it[Keys.lastChannel] }

    /** Channel id → [com.demircantv.core.util.SourceKey] of the source to try first. */
    val preferredSources: Flow<Map<String, String>> = context.dataStore.data.map { p ->
        p[Keys.preferredSources].orEmpty().mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1)
        }.toMap()
    }

    /** [sourceKey] null forgets the choice, so the quality order applies again. */
    suspend fun setPreferredSource(channelId: String, sourceKey: String?) {
        context.dataStore.edit {
            val kept = it[Keys.preferredSources].orEmpty().filterNot { line -> line.substringBeforeLast('\t') == channelId }
            it[Keys.preferredSources] = if (sourceKey == null) kept.toSet() else (kept + "$channelId\t$sourceKey").toSet()
        }
    }

    suspend fun savePlaylist(config: PlaylistConfig) {
        val encrypted = box.encrypt(config.source)
        context.dataStore.edit {
            it[Keys.playlistName] = config.name
            it[Keys.playlistSource] = encrypted
            it[Keys.playlistIsFile] = config.isFile
            it[Keys.playlistKind] = config.kind.name
            it[Keys.refreshOnStart] = config.refreshOnStart
        }
    }

    suspend fun toggleFavorite(channelId: String) {
        context.dataStore.edit {
            val current = it[Keys.favorites] ?: emptySet()
            it[Keys.favorites] = if (channelId in current) current - channelId else current + channelId
        }
    }

    suspend fun setLastChannel(channelId: String) {
        context.dataStore.edit { it[Keys.lastChannel] = channelId }
    }

    private data class RawPlaylist(val name: String?, val encrypted: String?, val isFile: Boolean?, val kind: String?, val refresh: Boolean?)

    private fun RawPlaylist.toPlaylist(): PlaylistConfig? {
        val source = runCatching { box.decrypt(encrypted ?: return null) }.getOrNull() ?: return null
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
    }
}
