package com.demircantv.app.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.demircantv.app.DemircanApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

/**
 * Screen 18: new versions from the project's GitHub release. CI puts `surum.json` next to the
 * signed APK; the app compares its version code, downloads the APK, checks it (checksum, same
 * package, same signing key, newer version) and installs it with PackageInstaller.
 *
 * On Android 12 and later an app may update itself without a question once the user has let it
 * install apps; Android 11 (the TV) always asks.
 */
class Updater(
    private val context: Context,
    private val http: OkHttpClient,
    private val infoUrl: String,
    private val currentCode: Int,
    /** False in the debug build: its package differs from the released one, so it cannot be updated. */
    val supported: Boolean,
    private val verifier: ApkVerifier = SystemApkVerifier(context),
) {
    data class Release(val versionCode: Int, val versionName: String, val sha256: String?, val size: Long, val apkUrl: String)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val checkedAt: Long) : State
        data class Downloading(val release: Release, val done: Long) : State
        data class Ready(val release: Release, val file: File, val later: Boolean = false) : State
        data class Installing(val release: Release) : State
        data class Failed(val message: String, val release: Release? = null) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val dir: File get() = File(context.cacheDir, "update")

    /** Set by the activity: an install question can only be shown while the app is on screen. */
    @Volatile var foreground = false

    /** The system's "install this update?" screen, when it came while the app was in the background. */
    @Volatile var pendingConfirm: Intent? = null

    val canInstall: Boolean
        get() = context.packageManager.canRequestPackageInstalls()

    /** Looks for a newer version and, if there is one, downloads it. Does nothing while busy. */
    fun checkAndDownload(): Job? {
        if (!supported) return null
        if (job?.isActive == true) return job
        if (_state.value is State.Ready || _state.value is State.Installing) return null
        return scope.launch {
            _state.value = State.Checking
            val result = runCatching { fetchRelease() }
            val release = result.getOrElse {
                _state.value = State.Failed("Sürüm bilgisi alınamadı: ${describe(it)}")
                return@launch
            }
            if (release.versionCode <= currentCode) {
                _state.value = State.UpToDate(System.currentTimeMillis())
                return@launch
            }
            download(release)
        }.also { job = it }
    }

    fun fetchRelease(): Release {
        val text = http.newCall(Request.Builder().url(infoUrl).header("Cache-Control", "no-cache").build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.string()
        }
        val json = JSONObject(text)
        val apk = json.optString("apk", "DemircanTV.apk")
        return Release(
            versionCode = json.getInt("versionCode"),
            versionName = json.getString("versionName"),
            sha256 = json.optString("sha256").lowercase(Locale.ROOT).ifEmpty { null },
            size = json.optLong("size", -1L),
            // The APK sits next to the info file in the same release.
            apkUrl = if (apk.startsWith("https://")) apk else infoUrl.substringBeforeLast('/') + "/" + apk,
        )
    }

    private suspend fun download(release: Release) {
        dir.mkdirs()
        val target = File(dir, "DemircanTV-${release.versionCode}.apk")
        dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
        try {
            _state.value = State.Downloading(release, 0)
            val part = File(dir, target.name + ".part")
            http.newCall(Request.Builder().url(release.apkUrl).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body.byteStream().use { input ->
                    part.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        var shown = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            if (done - shown >= 256 * 1024) {
                                shown = done
                                _state.value = State.Downloading(release, done)
                            }
                        }
                    }
                }
            }
            check(part, release)
            if (!part.renameTo(target)) throw IOException("Dosya kaydedilemedi.")
            _state.value = State.Ready(release, target)
        } catch (e: Exception) {
            File(dir, target.name + ".part").delete()
            _state.value = State.Failed("Sürüm ${release.versionName} indirilemedi: ${describe(e)}", release)
        }
    }

    private fun check(file: File, release: Release) {
        if (release.size > 0 && file.length() != release.size) throw IOException("eksik indi (${file.length()} / ${release.size} bayt)")
        release.sha256?.let { expected ->
            val actual = file.inputStream().use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
            if (actual != expected) throw IOException("dosya bozuk indi (sağlama tutmadı)")
        }
        verifier.verify(file, release.versionCode, currentCode)?.let { throw IOException(it) }
    }

    /** "Sonra": installed once the app is left with nothing playing (see [installIfWaiting]). */
    fun installLater() {
        val s = _state.value
        if (s is State.Ready) _state.value = s.copy(later = true)
    }

    /** Called when the app goes to the background with nothing playing. */
    fun installIfWaiting() {
        val s = _state.value
        if (s is State.Ready && s.later) install()
    }

    /** Hands the downloaded APK to the system. The app is closed while it is replaced. */
    fun install() {
        val s = _state.value as? State.Ready ?: return
        _state.value = State.Installing(s.release)
        scope.launch {
            try {
                val installer = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(s.file.length())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                }
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, s.file.length()).use { out ->
                        s.file.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    val intent = Intent(context, UpdateReceiver::class.java).setPackage(context.packageName)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
                }
            } catch (e: Exception) {
                _state.value = State.Failed("Kurulum başlamadı: ${describe(e)}", s.release)
            }
        }
    }

    /** What the system said about the install (from [UpdateReceiver]). */
    fun onInstallStatus(status: Int, message: String?, confirm: Intent?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (confirm == null) return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (foreground) runCatching { context.startActivity(confirm) }.onFailure { pendingConfirm = confirm }
                else pendingConfirm = confirm
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app is being replaced
            else -> {
                val release = (_state.value as? State.Installing)?.release
                val why = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "kurulum iptal edildi"
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "cihaz kuruluma izin vermedi"
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "yüklü sürümle çakıştı (imza farklı olabilir)"
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "bu cihazla uyumlu değil"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "yer yok"
                    else -> message ?: "bilinmeyen hata ($status)"
                }
                // Back to "ready", so "Şimdi kur" can try again.
                val file = release?.let { File(dir, "DemircanTV-${it.versionCode}.apk") }?.takeIf { it.isFile }
                _state.value = if (release != null && file != null) State.Ready(release, file) else State.Failed("Kurulmadı: $why", release)
                if (release != null && file != null) lastInstallError = "Kurulmadı: $why"
            }
        }
    }

    /** Why the last install did not happen, shown on the ready card. */
    @Volatile var lastInstallError: String? = null

    /** The install question that waited for the app to come back, if any. */
    fun takePendingConfirm(): Intent? = pendingConfirm.also { pendingConfirm = null }

    private fun describe(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "internet yok"
        is java.net.SocketTimeoutException -> "zaman aşımı"
        else -> e.message ?: e.javaClass.simpleName
    }

    suspend fun clear() = withContext(Dispatchers.IO) { dir.deleteRecursively() }
}

/** Checks that a downloaded APK may replace this app. Returns why not, or null. */
fun interface ApkVerifier {
    fun verify(file: File, versionCode: Int, currentCode: Int): String?
}

/** Same package, newer version, signed with this app's own key. */
class SystemApkVerifier(private val context: Context) : ApkVerifier {
    override fun verify(file: File, versionCode: Int, currentCode: Int): String? {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: return "APK okunamadı"
        if (archive.packageName != context.packageName) return "başka bir uygulamanın APK'sı (${archive.packageName})"
        if (archive.longVersionCode <= currentCode) return "yüklü sürümden yeni değil"
        if (archive.longVersionCode != versionCode.toLong()) return "sürüm numarası tutmuyor"
        val own = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val (theirs, ours) = if (archive.signingInfo == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            // Before Android 13 (so on the TV's Android 11) an APK file's certificates are only read with the
            // older flag. Both sides are read that way, so like is compared with like; still an exact match.
            @Suppress("DEPRECATION")
            val flag = PackageManager.GET_SIGNATURES
            legacySigners(pm.getPackageArchiveInfo(file.path, flag)) to legacySigners(pm.getPackageInfo(context.packageName, flag))
        } else {
            signers(archive) to signers(own)
        }
        if (theirs != ours || ours.isEmpty()) return "imza bu uygulamanınkiyle aynı değil"
        return null
    }

    private fun signers(info: PackageInfo): Set<String> = digests(info.signingInfo?.apkContentsSigners)

    @Suppress("DEPRECATION")
    private fun legacySigners(info: PackageInfo?): Set<String> = digests(info?.signatures)

    private fun digests(signatures: Array<android.content.pm.Signature>?): Set<String> =
        signatures.orEmpty().map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
}

/** Receives PackageInstaller's answer for the update session. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        (context.applicationContext as DemircanApp).container.updater.onInstallStatus(status, message, confirm)
    }
}
