package com.demircantv.app.data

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
import org.robolectric.annotation.Config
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

    @Test
    fun theDebugBuildDoesNotLook() {
        val updater = Updater(ApplicationProvider.getApplicationContext(), OkHttpClient(), server.url("/son-surum/surum.json").toString(), 20, supported = false)
        assertEquals(null, updater.checkAndDownload())
        assertEquals(0, server.requestCount)
    }
}
