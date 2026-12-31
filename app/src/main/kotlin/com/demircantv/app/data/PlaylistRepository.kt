package com.demircantv.app.data

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.demircantv.core.library.BuildStep
import com.demircantv.core.library.ImportStats
import com.demircantv.core.library.Library
import com.demircantv.core.library.LibraryBuilder
import com.demircantv.core.m3u.M3uParser
import com.demircantv.core.util.Redact
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    private val mutex = Mutex()
    private val cacheFile: File get() = File(context.filesDir, "playlist.m3u")

    /** Loads the copy saved by the last refresh. False when there is none or it cannot be read. */
    suspend fun loadCached(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!cacheFile.isFile || cacheFile.length() == 0L) return@withLock false
            runCatching { _library.value = buildLibrary(cacheFile, report = false) }.isSuccess
        }
    }

    /** Fetches the list again and rebuilds the library. Progress goes to [importState]. */
    suspend fun refresh(config: PlaylistConfig): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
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
}
