package com.demircantv.app.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class UpdaterTest {

    private val server = MockWebServer()
    private val apk = ByteArray(300_000) { (it * 31).toByte() }
    private var info = ""

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/son-surum/surum.json" -> MockResponse.Builder().body(info).build()
                "/son-surum/DemircanTV.apk" -> MockResponse.Builder().body(Buffer().write(apk)).build()
                else -> MockResponse.Builder().code(404).build()
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun updater(verifier: ApkVerifier = ApkVerifier { _, _, _ -> null }) = Updater(
        context = ApplicationProvider.getApplicationContext(),
        http = OkHttpClient(),
        infoUrl = server.url("/son-surum/surum.json").toString(),
        currentCode = 20,
        supported = true,
        verifier = verifier,
    )

    private companion object {
        val OWN_KEY = Signature(ByteArray(300) { 1 })
        val OTHER_KEY = Signature(ByteArray(300) { 2 })
        const val WRONG_KEY = "imza bu uygulamanınkiyle aynı değil"
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun json(code: Int, sha: String = sha(apk), size: Int = apk.size) =
        """{"versionCode":$code,"versionName":"0.1.$code","sha256":"$sha","size":$size,"apk":"DemircanTV.apk","commit":"abc1234"}"""

    @Test
    fun aNewerVersionIsDownloadedAndChecked() = runBlocking {
        info = json(25)
        val updater = updater()
        updater.checkAndDownload()!!.join()
        val ready = updater.state.value as Updater.State.Ready
        assertEquals("0.1.25", ready.release.versionName)
        assertEquals(apk.size.toLong(), ready.file.length())
        assertEquals(sha(apk), sha(ready.file.readBytes()))
    }

    @Test
    fun theSameVersionIsUpToDate() = runBlocking {
        info = json(20)
        val updater = updater()
        updater.checkAndDownload()!!.join()
        assertTrue(updater.state.value is Updater.State.UpToDate)
        assertEquals(1, server.requestCount) // no APK download
    }

    @Test
    fun aBrokenDownloadIsNotOffered() = runBlocking {
        info = json(25, sha = "0".repeat(64))
        val updater = updater()
        updater.checkAndDownload()!!.join()
        val failed = updater.state.value as Updater.State.Failed
        assertTrue(failed.message, failed.message.contains("sağlama tutmadı"))
    }

    @Test
    fun anApkSignedByAnotherKeyIsRefused() = runBlocking {
        info = json(25)
        val updater = updater { _, _, _ -> "imza bu uygulamanınkiyle aynı değil" }
        updater.checkAndDownload()!!.join()
        val failed = updater.state.value as Updater.State.Failed
        assertTrue(failed.message, failed.message.contains("imza"))
    }

    /**
     * Android 11 (the TV) gives an APK file's certificates only to the older GET_SIGNATURES: the check
     * reads both sides that way and still wants the app's own key, exactly.
     */
    @Test
    @Config(sdk = [30])
    fun onAndroid11TheApkKeyIsReadTheOlderWay() {
        val (context, file) = signedBy(OWN_KEY, installed = OWN_KEY)
        val verifier = SystemApkVerifier(context)
        assertEquals(null, verifier.verify(file, 25, 20))

        signedBy(OTHER_KEY, installed = OWN_KEY)
        assertEquals(WRONG_KEY, verifier.verify(file, 25, 20))
        signedBy(null, installed = OWN_KEY)
        assertEquals(WRONG_KEY, verifier.verify(file, 25, 20))
        signedBy(OWN_KEY, installed = null)
        assertEquals(WRONG_KEY, verifier.verify(file, 25, 20))
    }

    /** From Android 13 the newer flag reads an APK file: no certificates there is a refusal, with no second try. */
    @Test
    fun withoutCertificatesTheApkIsRefused() {
        val (context, file) = signedBy(OWN_KEY, installed = OWN_KEY)
        assertEquals(WRONG_KEY, SystemApkVerifier(context).verify(file, 25, 20))
    }

    /** An APK file whose signingInfo stays empty (as Android 11 leaves it) and whose older [PackageInfo.signatures] hold [key]. */
    @Suppress("DEPRECATION")
    private fun signedBy(key: Signature?, installed: Signature?): Pair<Context, File> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = shadowOf(context.packageManager)
        pm.getInternalMutablePackageInfo(context.packageName).signatures = installed?.let { arrayOf(it) }
        val file = File(context.cacheDir, "update.apk").apply { writeBytes(apk) }
        pm.setPackageArchiveInfo(
            file.path,
            PackageInfo().apply {
                packageName = context.packageName
                longVersionCode = 25
                signatures = key?.let { arrayOf(it) }
            },
        )
        return context to file
    }

    @Test
    fun theDebugBuildDoesNotLook() {
        val updater = Updater(ApplicationProvider.getApplicationContext(), OkHttpClient(), server.url("/son-surum/surum.json").toString(), 20, supported = false)
        assertEquals(null, updater.checkAndDownload())
        assertEquals(0, server.requestCount)
    }
}
