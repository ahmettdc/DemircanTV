package com.demircantv.app.data

import com.demircantv.core.util.PasswordBox
import org.json.JSONArray
import org.json.JSONObject

/**
 * The backup file: every setting (favourites, categories, hidden groups, source order, where
 * films were left, the player and look choices) in the open, and the lists with their logins and
 * the PIN sealed with a password ([PasswordBox]). Without a password those stay out of the file.
 */
class Backup(private val settings: SettingsStore) {

    /** What a backup file holds, for the question before it is restored. */
    data class Summary(
        val createdAt: Long,
        val version: String,
        /** Every favourite: channels, films and series. */
        val favorites: Int,
        val favoriteMovies: Int,
        val favoriteSeries: Int,
        val categories: Int,
        val progress: Int,
        /** Lists in the sealed part: 0 when there is none. */
        val lists: Int,
        val sealed: Boolean,
    )

    class Parsed internal constructor(val summary: Summary, internal val values: Map<String, Any>, internal val sealed: String?)

    class BadBackupException(message: String) : IllegalArgumentException(message)

    /** The file's text. [password] null leaves the lists and the PIN out. */
    suspend fun write(version: String, password: CharArray?, now: Long = System.currentTimeMillis()): String {
        val values = settings.backupValues()
        val secrets = settings.backupSecrets()
        val root = JSONObject()
            .put("app", APP)
            .put("format", FORMAT)
            .put("version", version)
            .put("created", now)
            .put("settings", JSONArray().apply { values.toSortedMap().forEach { (k, v) -> typed(k, v)?.let(::put) } })
        if (password != null) {
            root.put("lists", secrets.getJSONArray("lists").length())
            root.put("sealed", PasswordBox.seal(secrets.toString(), password))
        }
        return root.toString(2)
    }

    fun parse(text: String): Parsed {
        val root = runCatching { JSONObject(text) }.getOrElse { throw BadBackupException("Bu dosya bir DemircanTV yedeği değil.") }
        if (root.optString("app") != APP) throw BadBackupException("Bu dosya bir DemircanTV yedeği değil.")
        if (root.optInt("format") > FORMAT) throw BadBackupException("Bu yedek daha yeni bir sürümle alınmış. Önce uygulamayı güncelle.")
        val values = LinkedHashMap<String, Any>()
        val array = root.optJSONArray("settings") ?: JSONArray()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val key = o.optString("k").takeIf { it.isNotEmpty() && it !in NOT_IN_BACKUP } ?: continue
            untyped(o)?.let { values[key] = it }
        }
        val sealed = root.optString("sealed").takeIf { it.isNotEmpty() }
        val favorites = (values["favorites"] as? Set<*>).orEmpty().filterIsInstance<String>()
        val summary = Summary(
            createdAt = root.optLong("created"),
            version = root.optString("version"),
            favorites = favorites.size,
            favoriteMovies = favorites.count { it.startsWith(MOVIE_ID) },
            favoriteSeries = favorites.count { it.startsWith(SERIES_ID) },
            categories = (values["custom_categories"] as? String)?.split('\n')?.count { it.isNotBlank() } ?: 0,
            progress = (values["watch_progress"] as? Set<*>)?.size ?: 0,
            lists = if (sealed != null) root.optInt("lists") else 0,
            sealed = sealed != null,
        )
        return Parsed(summary, values, sealed)
    }

    /**
     * Restores [parsed]. [password] opens the sealed part (lists and PIN); null restores the rest
     * and leaves this device's lists and PIN as they are. False: the password is wrong.
     */
    suspend fun restore(parsed: Parsed, password: CharArray?): Boolean {
        val secrets = if (password != null && parsed.sealed != null) {
            val text = PasswordBox.open(parsed.sealed, password) ?: return false
            runCatching { JSONObject(text) }.getOrElse { throw BadBackupException("Yedeğin şifreli bölümü okunamadı.") }
        } else {
            null
        }
        settings.restore(parsed.values, secrets)
        return true
    }

    private fun typed(key: String, value: Any): JSONObject? {
        val o = JSONObject().put("k", key)
        return when (value) {
            is Boolean -> o.put("t", "bool").put("v", value)
            is Int -> o.put("t", "int").put("v", value)
            is Long -> o.put("t", "long").put("v", value)
            is Float -> o.put("t", "float").put("v", value.toDouble())
            is Double -> o.put("t", "double").put("v", value)
            is String -> o.put("t", "string").put("v", value)
            is Set<*> -> o.put("t", "set").put("v", JSONArray(value.filterIsInstance<String>().sorted()))
            else -> null
        }
    }

    private fun untyped(o: JSONObject): Any? = when (o.optString("t")) {
        "bool" -> o.optBoolean("v")
        "int" -> o.optInt("v")
        "long" -> o.optLong("v")
        "float" -> o.optDouble("v").toFloat()
        "double" -> o.optDouble("v")
        "string" -> o.optString("v")
        "set" -> o.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }
        else -> null
    }

    companion object {
        private const val APP = "DemircanTV"
        private const val FORMAT = 1
        /** How film and series ids start (see LibraryBuilder and Xtream); the other favourites are channels. */
        private const val MOVIE_ID = "mv:"
        private const val SERIES_ID = "sr:"
    }
}
