package com.demircantv.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class SourceKind { URL, FILE, XTREAM }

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
    }

    val playlist: Flow<PlaylistConfig?> = context.dataStore.data.map { p -> p.toPlaylist() }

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

    private fun Preferences.toPlaylist(): PlaylistConfig? {
        val encrypted = this[Keys.playlistSource] ?: return null
        val source = runCatching { box.decrypt(encrypted) }.getOrNull() ?: return null
        return PlaylistConfig(
            name = this[Keys.playlistName] ?: "Listem",
            source = source,
            kind = this[Keys.playlistKind]?.let { k -> SourceKind.entries.firstOrNull { it.name == k } }
                ?: if (this[Keys.playlistIsFile] == true) SourceKind.FILE else SourceKind.URL,
            refreshOnStart = this[Keys.refreshOnStart] ?: true,
        )
    }
}
