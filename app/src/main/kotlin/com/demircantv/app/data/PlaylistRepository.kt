package com.demircantv.app.data

import java.util.concurrent.atomic.AtomicInteger
import java.io.InterruptedIOException
import kotlinx.coroutines.runInterruptible
import com.demircantv.core.util.StreamSniffer
import com.demircantv.core.util.SourceKey
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.demircantv.core.library.BuildStep
import com.demircantv.core.library.ImportStats
import com.demircantv.core.library.CategoryEdits
import com.demircantv.core.library.Library
import com.demircantv.core.library.ParentalLock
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
    /** The list as shown: with the user's category edits, without what the parental lock hides (see [hidden]). */
    val library: StateFlow<Library?> = _library.asStateFlow()
    private val _full = MutableStateFlow<Library?>(null)
    /** The list with the category edits and nothing hidden, for Settings. */
    val fullLibrary: StateFlow<Library?> = _full.asStateFlow()
    /** The list as built, before the category edits. */
    @Volatile private var base: Library? = null

    /** Categories made by the user and channels moved by hand: put on every library shown, no rebuild needed. */
    @Volatile var categories: CategoryEdits = CategoryEdits()
        private set

    /** Locked categories left out of [library] while the PIN has not been given. */
    @Volatile var hidden: Set<String> = emptySet()
        private set

    @Synchronized
    private fun publish(lib: Library) {
        base = lib
        val full = lib.copy(channels = categories.apply(lib.channels))
        _full.value = full
        _library.value = ParentalLock.hide(full, hidden)
    }

    @Synchronized
    fun applyHidden(new: Set<String>) {
        if (new == hidden) return
        hidden = new
        base?.let(::publish)
    }

    /** Uses new category edits on the library on screen at once. */
    @Synchronized
    fun applyCategories(new: CategoryEdits) {
        if (new == categories) return
        categories = new
        base?.let(::publish)
    }

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    /** The Xtream account's status from the last refresh in this session; null for M3U lists. */
    private val _account = MutableStateFlow<XtreamInfo?>(null)
    val account: StateFlow<XtreamInfo?> = _account.asStateFlow()

    private val mutex = Mutex()
    private val api = XtreamApi(http, userAgent)
    /** Where a list's saved copy is: the first list where it always was, each added one in a folder of its own. */
    private fun dirOf(config: PlaylistConfig): File =
        if (config.id == PlaylistConfig.MAIN_ID || !PlaylistConfig.isId(config.id)) context.filesDir
        else File(context.filesDir, "lists/${config.id}").apply { mkdirs() }

    private fun cacheFileOf(config: PlaylistConfig) = File(dirOf(config), "playlist.m3u")
    private fun xtreamDirOf(config: PlaylistConfig) = File(dirOf(config), "xtream")
    /** Which list the saved copy belongs to (a hash, no address), so another list's copy is never used. */
    private fun sourceFileOf(config: PlaylistConfig) = File(dirOf(config), "playlist.source")

    /** Removes a deleted list's saved copy (never the one on screen). */
    suspend fun deleteCache(config: PlaylistConfig) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (shown?.id == config.id) return@withLock
            if (dirOf(config) == context.filesDir) {
                cacheFileOf(config).delete()
                xtreamDirOf(config).deleteRecursively()
                sourceFileOf(config).delete()
            } else {
                dirOf(config).deleteRecursively()
            }
        }
    }

    /** Group types and split sources the user chose: every build uses them (see [applyChoices]). */
    @Volatile var choices: LibraryChoices = LibraryChoices()

    /** The list the library on screen was built from, so a changed choice can rebuild it without a download. */
    @Volatile private var shown: PlaylistConfig? = null

    /** Each refresh call gets the next number; only the newest may change the state or the library. */
    private val generation = AtomicInteger()
    @Volatile private var runningGeneration = 0

    private fun fingerprint(config: PlaylistConfig) = SourceKey.of(config.kind.name + "\n" + config.source)

    /** Copies saved before version 0.1.17 have no fingerprint: they are taken as the saved list's. */
    private fun cacheBelongsTo(config: PlaylistConfig): Boolean =
        sourceFileOf(config).let { !it.isFile || it.readText().trim() == fingerprint(config) }

    private fun report(state: ImportState) {
        if (runningGeneration == generation.get()) _importState.value = state
    }

    /** Shows a failure that happened before any refresh could start. */
    fun reportFailure(message: String) {
        generation.incrementAndGet()
        _importState.value = ImportState.Failed(message)
    }

    /** Progress of the running refresh (see [report]). */
    private var progress: ImportState
        get() = _importState.value
        set(value) = report(value)

    /** Loads the copy saved by the last refresh. False when there is none, it is another list's, or it cannot be read. */
    suspend fun loadCached(config: PlaylistConfig): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!cacheBelongsTo(config)) return@withLock false
            if (shown?.id != config.id) _account.value = null // another list's account status
            val xtream = config.xtream
            val xtreamDir = xtreamDirOf(config)
            val cacheFile = cacheFileOf(config)
            if (xtream != null) {
                if (!File(xtreamDir, LIVE_STREAMS).isFile) return@withLock false
                return@withLock runCatching { publish(buildXtreamLibrary(xtream, xtreamDir, report = false)) }
                    .onSuccess { shown = config }.isSuccess
            }
            if (!cacheFile.isFile || cacheFile.length() == 0L) return@withLock false
            runCatching { publish(buildLibrary(cacheFile, report = false)) }.onSuccess { shown = config }.isSuccess
        }
    }

    /**
     * Uses new [choices] and rebuilds the library from the saved copy (no download). Episodes of
     * Xtream series opened in this session stay. Waits for a running refresh, which then used the
     * old choices.
     */
    suspend fun applyChoices(new: LibraryChoices) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (new == choices) return@withLock
            choices = new
            val config = shown ?: return@withLock
            runCatching {
                val xtream = config.xtream
                val built = if (xtream != null) buildXtreamLibrary(xtream, xtreamDirOf(config), report = false) else buildLibrary(cacheFileOf(config), report = false)
                val opened = _full.value?.series?.filter { it.episodes.isNotEmpty() && it.xtreamId != null }?.associateBy { it.id }.orEmpty()
                publish(if (opened.isEmpty()) built else built.copy(series = built.series.map { s -> opened[s.id]?.let { s.copy(episodes = it.episodes) } ?: s }))
            }
        }
    }

    /**
     * Fetches the list again and rebuilds the library. Progress goes to [importState].
     *
     * The saved copy and the library change only once the new list has been read and holds
     * something: a provider that answers with a page, an empty body or broken JSON leaves the
     * last good list in place. A newer call replaces an older one: cancel the older call's job.
     */
    suspend fun refresh(config: PlaylistConfig): Boolean {
        val gen = generation.incrementAndGet()
        _importState.value = ImportState.Running(ImportStep.DOWNLOAD) // at once, not after the older call stops
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                if (gen != generation.get()) return@withLock false
                runningGeneration = gen
                try {
                    // Interruptible, so a cancelled refresh also stops its download.
                    runInterruptible { refreshBlocking(config, gen) }
                } finally {
                    File(context.filesDir, M3U_PART).delete()
                    File(context.filesDir, XTREAM_PART).deleteRecursively()
                }
            }
        }
    }

    private fun refreshBlocking(config: PlaylistConfig, gen: Int): Boolean = try {
        val library = when {
            config.xtream != null -> refreshXtream(config, config.xtream!!, gen)
            config.kind == SourceKind.XTREAM -> throw IOException("Kayıtlı Xtream girişi okunamadı. Listeyi yeniden ekle.")
            else -> refreshM3u(config, gen)
        }
        publish(library)
        shown = config
        _importState.value = ImportState.Done(library.stats)
        true
    } catch (_: Superseded) {
        false
    } catch (e: Exception) {
        if (e is InterruptedIOException || e is InterruptedException || Thread.currentThread().isInterrupted) throw CancellationException("replaced")
        report(ImportState.Failed(describe(e)))
        false
    }

    /** A newer refresh was asked for while this one ran: it must not replace the saved copy. */
    private class Superseded : Exception()

    private fun checkNewest(gen: Int) {
        if (gen != generation.get()) throw Superseded()
    }

    private fun refreshM3u(config: PlaylistConfig, gen: Int): Library {
        val part = File(context.filesDir, M3U_PART)
        val cacheFile = cacheFileOf(config)
        val xtreamDir = xtreamDirOf(config)
        val sourceFile = sourceFileOf(config)
        report(ImportState.Running(ImportStep.DOWNLOAD))
        if (config.isFile) copyFromFile(config.source.toUri(), part) else download(config.source, part)
        val library = buildLibrary(part, report = true)
        if (library.stats.entries == 0) throw IOException(emptyListMessage(part))
        checkNewest(gen)
        if (!part.renameTo(cacheFile)) {
            part.copyTo(cacheFile, overwrite = true)
            part.delete()
        }
        xtreamDir.deleteRecursively() // an old Xtream copy must not come back on the next start
        sourceFile.writeText(fingerprint(config))
        _account.value = null
        return library
    }

    /**
     * Checks the login, then saves the panel's categories, channels, films and series lists (six
     * requests, one after the other). Episodes are fetched when a series is opened.
     */
    private fun refreshXtream(config: PlaylistConfig, account: XtreamAccount, gen: Int): Library {
        val part = File(context.filesDir, XTREAM_PART)
        val cacheFile = cacheFileOf(config)
        val xtreamDir = xtreamDirOf(config)
        val sourceFile = sourceFileOf(config)
        val sameList = xtreamDir.isDirectory && cacheBelongsTo(config)
        report(ImportState.Running(ImportStep.DOWNLOAD, "Hesap doğrulanıyor"))
        val info = api.login(account)
        part.deleteRecursively()
        part.mkdirs()
        XTREAM_FILES.forEachIndexed { i, (file, action, label) ->
            val target = File(part, file)
            val required = file == LIVE_STREAMS || file == LIVE_CATEGORIES
            try {
                api.download(account.action(action), target) { bytes ->
                    report(ImportState.Running(ImportStep.DOWNLOAD, "$label · ${formatSize(bytes)}", (i + 0.5f) / XTREAM_FILES.size))
                }
                if (!XtreamParser.isList(target)) throw IOException("Panel ${label.lowercase()} listesini vermedi.")
            } catch (e: IOException) {
                if (required || e is AccessBlockedException || e is InterruptedIOException) throw e
                // Films or series missing this time: keep the last ones rather than lose them.
                val old = File(xtreamDir, file)
                if (sameList && old.isFile) old.copyTo(target, overwrite = true) else target.writeText("[]")
            }
        }
        File(part, META).writeText("live_extension=${info.liveExtension}\n" + (info.timezone?.let { "timezone=$it\n" } ?: ""))
        val built = buildXtreamLibrary(account, part, report = true)
        if (built.stats.channels + built.stats.movies + built.stats.series == 0) {
            throw IOException("Panel boş liste gönderdi.")
        }
        checkNewest(gen)
        xtreamDir.deleteRecursively()
        if (!part.renameTo(xtreamDir)) {
            part.copyRecursively(xtreamDir, overwrite = true)
            part.deleteRecursively()
        }
        cacheFile.delete() // an old M3U copy must not come back on the next start
        sourceFile.writeText(fingerprint(config))
        _account.value = info
        // Episodes already opened in this session stay.
        val opened = if (sameList && shown?.id == config.id) _full.value?.series?.filter { it.episodes.isNotEmpty() }?.associateBy { it.id }.orEmpty() else emptyMap()
        return if (opened.isEmpty()) built else built.copy(series = built.series.map { s -> opened[s.id]?.let { s.copy(episodes = it.episodes) } ?: s })
    }

    /** Why a downloaded list has nothing in it, from its first bytes. */
    private fun emptyListMessage(file: File): String {
        val head = file.inputStream().use { input -> ByteArray(4096).let { b -> b.copyOf(maxOf(0, input.read(b))) } }
        return when (StreamSniffer.sniff(head, null)) {
            StreamSniffer.Kind.EMPTY -> "Sağlayıcı boş yanıt verdi."
            StreamSniffer.Kind.PAGE -> "Sağlayıcı liste yerine bir sayfa gönderdi" +
                (StreamSniffer.title(head)?.let { ": “$it”" } ?: "") + "."
            else -> "Listede oynatılabilir satır bulunamadı."
        }
    }

    private fun buildXtreamLibrary(account: XtreamAccount, dir: File, report: Boolean): Library {
        if (report) progress = ImportState.Running(ImportStep.READ, "Kanallar, filmler ve diziler")
        val meta = File(dir, META).takeIf { it.isFile }?.readLines().orEmpty()
        fun meta(key: String) = meta.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.trim()?.ifEmpty { null }
        val extension = meta("live_extension") ?: "ts"
        val entries = XtreamParser.live(File(dir, LIVE_STREAMS), XtreamParser.categories(File(dir, LIVE_CATEGORIES)), account, extension, meta("timezone")) +
            XtreamParser.movies(File(dir, VOD_STREAMS), XtreamParser.categories(File(dir, VOD_CATEGORIES)), account)
        val series = XtreamParser.series(File(dir, SERIES), XtreamParser.categories(File(dir, SERIES_CATEGORIES)))
        val playlist = Playlist(entries, epgUrl = account.epgUrl, lineCount = entries.size)
        val choices = choices
        return LibraryBuilder.build(playlist, choices.groupTypes, choices.splitKeys, extraSeries = series) { step ->
            if (report) {
                progress = ImportState.Running(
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
        val current = _full.value?.series?.firstOrNull { it.id == seriesId }
        val remoteId = current?.xtreamId ?: return@withContext Result.failure(IOException("Dizi bulunamadı."))
        try {
            val episodes = XtreamParser.episodes(api.text(account.action("get_series_info", "series_id" to remoteId)), account)
            synchronized(this@PlaylistRepository) {
                base?.let { lib -> publish(lib.copy(series = lib.series.map { if (it.id == seriesId) it.copy(episodes = episodes) else it })) }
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
                    progress = ImportState.Running(ImportStep.DOWNLOAD, formatSize(done), fraction)
                }
            }
            progress = ImportState.Running(ImportStep.DOWNLOAD, formatSize(done), 1f)
        }
    }

    private fun buildLibrary(file: File, report: Boolean): Library {
        if (report) progress = ImportState.Running(ImportStep.READ)
        val playlist = file.bufferedReader().use { reader ->
            M3uParser.parse(reader) { lines ->
                if (report) progress = ImportState.Running(ImportStep.READ, String.format(Locale.getDefault(), "%,d satır", lines))
            }
        }
        val choices = choices
        return LibraryBuilder.build(playlist, choices.groupTypes, choices.splitKeys) { step ->
            if (report) {
                progress = ImportState.Running(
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
        const val M3U_PART = "playlist.m3u.part"
        const val XTREAM_PART = "xtream.part"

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
