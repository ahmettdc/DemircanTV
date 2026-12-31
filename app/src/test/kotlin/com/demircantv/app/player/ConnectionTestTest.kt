package com.demircantv.app.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ConnectionTestTest {

    private val server = MockWebServer()
    private val gate = "<html><body onload='resend();'><script> function resend() {" +
        "document.cookie=\"gate-id=4f0a9c21e7b35d68; max-age=1; path=/\"; window.location.reload(); }</script></body></html>"

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val cookie = request.headers["Cookie"] != null
                return when {
                    path == "/player_api.php" -> MockResponse.Builder().addHeader("Content-Type", "application/json").body(
                        """{"user_info":{"username":"alice99","password":"s3cret","status":"Active","active_cons":"0",
                           "max_connections":"1","exp_date":"1800000000","is_trial":"0","allowed_output_formats":["m3u8","ts"]},
                           "server_info":{"url":"${server.hostName}","port":"${server.port}","server_protocol":"http","timezone":"Europe/Istanbul"}}""",
                    ).build()
                    !cookie -> MockResponse.Builder().body(gate).build()
                    path.endsWith(".m3u8") -> MockResponse.Builder().addHeader("Content-Type", "application/vnd.apple.mpegurl")
                        .body("#EXTM3U\n#EXTINF:10,\nseg1.ts\n").build()
                    else -> MockResponse.Builder().addHeader("Content-Type", "video/mp2t")
                        .body(Buffer().write(ByteArray(188 * 50) { if (it % 188 == 0) 0x47 else 0 })).build()
                }
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    @Test
    fun reportsWhatHappensWithoutTheAccount() = runBlocking {
        val url = server.url("/alice99/s3cret/700").toString()
        val lines = mutableListOf<String>()
        ConnectionTest("DemircanTV/test").run(url, "TRT 1") { lines += it }
        val report = lines.joinToString("\n")
        println(report)

        assertFalse("account name leaked", "alice99" in report)
        assertFalse("password leaked", "s3cret" in report)
        assertTrue("Active · bağlantı 0/1 kullanımda" in report)
        assertTrue("biçimler: m3u8, ts" in report)
        assertTrue("listedeki sunucuyla aynı" in report)
        assertTrue("çerez kapısı sayfası (çerez: gate-id)" in report)
        assertTrue("TS görüntü verisi" in report)
        assertTrue("HLS listesi: 1 parça, göreli adresler (.ts)" in report)
        assertTrue("çerezle istendi" in report)
        assertTrue(report.trimEnd().endsWith("Bitti."))
    }
}
