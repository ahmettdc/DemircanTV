package com.demircantv.app.data

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.demircantv.core.library.BuildStep
import com.demircantv.core.library.ImportStats
import com.demircantv.core.library.Library
import com.demircantv.core.library.LibraryBuilder
import com.demircantv.core.m3u.M3uParser
import com.demircantv.core.m3u.Playlist
import com.demircantv.core.util.Redact
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale

enum class ImportStep(val title: String) {
    DOWNLOAD("Liste indiriliyor"),
    READ("Satırlar okunuyor"),
    CLASSIFY("Canlı, film ve dizi ayrılıyor"),
    MERGE("Aynı kanalın kaynakları birleştiriliyor"),
    SERIES("Diziler sezon ve bölümlere ayrılıyor"),
}

sealed interface ImportState {
    data object Idle : ImportState
    data class Running(val step: ImportStep, val detail: String = "", val fraction: Float = -1f) : ImportState
    data class Done(val stats: ImportStats) : ImportState
    data class Failed(val message: String) : ImportState
}

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 * Downloads the playlist, keeps a copy on the device (so the next start is instant and works
 * offline), and turns it into a [Library] with the shared core.
 */
class PlaylistRepository(
    private val context: Context,
    private val http: OkHttpClient,
    private val userAgent: String,
) {
    private val _library = MutableStateFlow<Library?>(null)
    val library: StateFlow<Library?> = _library.asStateFlow()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    /** The Xtream account's status from the last refresh in this session; null for M3U lists. */
    private val _account = MutableStateFlow<XtreamInfo?>(null)
    val account: StateFlow<XtreamInfo?> = _account.asStateFlow()

    private val mutex = Mutex()
    private val api = XtreamApi(http, userAgent)
    private val cacheFile: File get() = File(context.filesDir, "playlist.m3u")
    private val xtreamDir: File get() = File(context.filesDir, "xtream")

    /** Loads the copy saved by the last refresh. False when there is none or it cannot be read. */
    suspend fun loadCached(config: PlaylistConfig): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val xtream = config.xtream
            if (xtream != null) {
                if (!File(xtreamDir, LIVE_STREAMS).isFile) return@withLock false
                return@withLock runCatching { _library.value = buildXtreamLibrary(xtream, xtreamDir, report = false) }.isSuccess
            }
            if (!cacheFile.isFile || cacheFile.length() == 0L) return@withLock false
            runCatching { _library.value = buildLibrary(cacheFile, report = false) }.isSuccess
        }
    }

    /** Fetches the list again and rebuilds the library. Progress goes to [importState]. */
    suspend fun refresh(config: PlaylistConfig): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            config.xtream?.let { return@withLock refreshXtream(it) }
            if (config.kind == SourceKind.XTREAM) {
                _importState.value = ImportState.Failed("Kayıtlı Xtream girişi okunamadı. Listeyi yeniden ekle.")
                return@withLock false
            }
            val part = File(context.filesDir, "playlist.m3u.part")
            try {
                _importState.value = ImportState.Running(ImportStep.DOWNLOAD)
                if (config.isFile) copyFromFile(config.source.toUri(), part) else download(config.source, part)
                if (!part.renameTo(cacheFile)) {
                    part.copyTo(cacheFile, overwrite = true)
                    part.delete()
                }
                val library = buildLibrary(cacheFile, report = true)
                _library.value = library
                _importState.value = ImportState.Done(library.stats)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                part.delete()
                _importState.value = ImportState.Failed(describe(e))
                false
            }
        }
    }

    /**
     * Checks the login, then saves the panel's categories, channels, films and series lists (six
     * requests, one after the other). Episodes are fetched when a series is opened.
     */
    private fun refreshXtream(account: XtreamAccount): Boolean {
        val part = File(context.filesDir, "xtream.part")
        return try {
            _importState.value = ImportState.Running(ImportStep.DOWNLOAD, "Hesap doğrulanıyor")
            val info = api.login(account)
            _account.value = info
            part.deleteRecursively()
            part.mkdirs()
            XTREAM_FILES.forEachIndexed { i, (file, action, label) ->
                val target = File(part, file)
                try {
                    api.download(account.action(action), target) { bytes ->
                        _importState.value = ImportState.Running(ImportStep.DOWNLOAD, "$label · ${formatSize(bytes)}", (i + 0.5f) / XTREAM_FILES.size)
                    }
                } catch (e: IOException) {
                    // Live channels are the point; a panel without films or series still works.
                    if (file == LIVE_STREAMS || file == LIVE_CATEGORIES || e is AccessBlockedException) throw e
                    target.writeText("[]")
                }
            }
            File(part, META).writeText("live_extension=${info.liveExtension}\n")
            xtreamDir.deleteRecursively()
            if (!part.renameTo(xtreamDir)) {
                part.copyRecursively(xtreamDir, overwrite = true)
                part.deleteRecursively()
            }
            cacheFile.delete() // an old M3U copy must not come back on the next start
            val library = buildXtreamLibrary(account, xtreamDir, report = true)
            _library.value = library
            _importState.value = ImportState.Done(library.stats)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            part.deleteRecursively()
            _importState.value = ImportState.Failed(describe(e))
            false
        }
    }

    private fun buildXtreamLibrary(account: XtreamAccount, dir: File, report: Boolean): Library {
        if (report) _importState.value = ImportState.Running(ImportStep.READ, "Kanallar, filmler ve diziler")
        val extension = File(dir, META).takeIf { it.isFile }?.readLines()
            ?.firstOrNull { it.startsWith("live_extension=") }?.substringAfter('=')?.trim()?.ifEmpty { null } ?: "ts"
        val entries = XtreamParser.live(File(dir, LIVE_STREAMS), XtreamParser.categories(File(dir, LIVE_CATEGORIES)), account, extension) +
            XtreamParser.movies(File(dir, VOD_STREAMS), XtreamParser.categories(File(dir, VOD_CATEGORIES)), account)
        val series = XtreamParser.series(File(dir, SERIES), XtreamParser.categories(File(dir, SERIES_CATEGORIES)))
        val playlist = Playlist(entries, epgUrl = account.epgUrl, lineCount = entries.size)
        return LibraryBuilder.build(playlist, extraSeries = series) { step ->
            if (report) {
                _importState.value = ImportState.Running(
                    when (step) {
                        BuildStep.CLASSIFY -> ImportStep.CLASSIFY
                        BuildStep.MERGE -> ImportStep.MERGE
                        BuildStep.SERIES -> ImportStep.SERIES
                    },
                )
            }
        }
    }

    /** Fetches an Xtream series' episodes and puts them into the library. */
    suspend fun loadEpisodes(account: XtreamAccount, seriesId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val current = _library.value?.series?.firstOrNull { it.id == seriesId }
        val remoteId = current?.xtreamId ?: return@withContext Result.failure(IOException("Dizi bulunamadı."))
        try {
            val episodes = XtreamParser.episodes(api.text(account.action("get_series_info", "series_id" to remoteId)), account)
            _library.update { lib ->
                lib?.copy(series = lib.series.map { if (it.id == seriesId) it.copy(episodes = episodes) else it })
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IOException(describe(e)))
        }
    }

    private fun download(url: String, target: File) {
        val request = Request.Builder().url(url.trim()).header("User-Agent", userAgent).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            val body = response.body
            body.byteStream().use { copyWithProgress(it, target, body.contentLength()) }
        }
    }

    private fun copyFromFile(uri: Uri, target: File) {
        val resolver = context.contentResolver
        val size = runCatching { resolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1L
        val input = resolver.openInputStream(uri) ?: throw IOException("Dosya açılamadı.")
        input.use { copyWithProgress(it, target, size) }
    }

    private fun copyWithProgress(input: InputStream, target: File, total: Long) {
        target.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            var reported = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                done += n
                if (done - reported >= 512 * 1024) {
                    reported = done
                    val fraction = if (total > 0) done.toFloat() / total else -1f
                    _importState.value = ImportState.Running(ImportStep.DOWNLOAD, formatSize(done), fraction)
                }
            }
            _importState.value = ImportState.Running(ImportStep.DOWNLOAD, formatSize(done), 1f)
        }
    }

    private fun buildLibrary(file: File, report: Boolean): Library {
        if (report) _importState.value = ImportState.Running(ImportStep.READ)
        val playlist = file.bufferedReader().use { reader ->
            M3uParser.parse(reader) { lines ->
                if (report) _importState.value = ImportState.Running(ImportStep.READ, String.format(Locale.getDefault(), "%,d satır", lines))
            }
        }
        return LibraryBuilder.build(playlist) { step ->
            if (report) {
                _importState.value = ImportState.Running(
                    when (step) {
                        BuildStep.CLASSIFY -> ImportStep.CLASSIFY
                        BuildStep.MERGE -> ImportStep.MERGE
                        BuildStep.SERIES -> ImportStep.SERIES
                    },
                )
            }
        }
    }

    private fun describe(e: Exception): String = Redact.text(
        when (e) {
            is XtreamAuthException -> e.message ?: "Giriş reddedildi."
            is HttpStatusException -> when (e.code) {
                401, 403 -> "Sağlayıcı listeyi vermedi (HTTP ${e.code}). Kullanıcı adı, şifre ya da bağlantı sınırı sorunu olabilir."
                404 -> "Liste bulunamadı (HTTP 404). Adresi kontrol et."
                else -> "Sağlayıcı hata verdi (HTTP ${e.code})."
            }
            is UnknownHostException -> "Sunucu bulunamadı. İnternet bağlantısını ve adresi kontrol et."
            is SocketTimeoutException -> "Sunucu zamanında yanıt vermedi. Biraz sonra yeniden dene."
            is IllegalArgumentException -> "Adres geçerli değil. http:// ya da https:// ile başlamalı."
            is SecurityException -> "Dosyayı okuma izni kalmamış. Dosyayı yeniden seç."
            else -> e.message ?: e.javaClass.simpleName
        },
    )

    private fun formatSize(bytes: Long): String =
        if (bytes >= 1024 * 1024) String.format(Locale.getDefault(), "%.1f MB", bytes / 1048576.0)
        else String.format(Locale.getDefault(), "%d KB", bytes / 1024)

    private companion object {
        const val LIVE_CATEGORIES = "live_categories.json"
        const val LIVE_STREAMS = "live_streams.json"
        const val VOD_CATEGORIES = "vod_categories.json"
        const val VOD_STREAMS = "vod_streams.json"
        const val SERIES_CATEGORIES = "series_categories.json"
        const val SERIES = "series.json"
        const val META = "meta.properties"

        /** File, API action, what the import screen says while it downloads. */
        val XTREAM_FILES = listOf(
            Triple(LIVE_CATEGORIES, "get_live_categories", "Canlı kategoriler"),
            Triple(LIVE_STREAMS, "get_live_streams", "Canlı kanallar"),
            Triple(VOD_CATEGORIES, "get_vod_categories", "Film kategorileri"),
            Triple(VOD_STREAMS, "get_vod_streams", "Filmler"),
            Triple(SERIES_CATEGORIES, "get_series_categories", "Dizi kategorileri"),
            Triple(SERIES, "get_series", "Diziler"),
        )
    }
}
