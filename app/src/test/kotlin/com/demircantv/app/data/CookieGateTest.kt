package com.demircantv.app.data

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class CookieGateTest {

    private val server = MockWebServer()
    private val jar = MemoryCookieJar()
    private val client = OkHttpClient.Builder().cookieJar(jar).addInterceptor(CookieGateInterceptor(jar)).build()

    private val gate = "<html><body onload='resend();'><script> function resend() {" +
        "document.cookie=\"gate-id=4f0a9c21e7b35d68; max-age=1; path=/\"; window.location.reload(); }</script></body></html>"

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun get(path: String) = client.newCall(Request.Builder().url(server.url(path)).build()).execute().use { it.body.string() }

    @Test
    fun passesTheGateAndKeepsTheCookieForSegments() {
        server.enqueue(MockResponse.Builder().body(gate).build())
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/vnd.apple.mpegurl").body("#EXTM3U\n").build())
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "video/mp2t").body("segment").build())

        assertEquals("#EXTM3U\n", get("/live/u/p/1.m3u8"))
        assertEquals("segment", get("/hls/seg1.ts"))

        assertNull(server.takeRequest().headers["Cookie"])
        assertEquals("gate-id=4f0a9c21e7b35d68", server.takeRequest().headers["Cookie"])
        assertEquals("gate-id=4f0a9c21e7b35d68", server.takeRequest().headers["Cookie"])
    }

    @Test
    fun givesUpAfterTwoTriesAndReturnsThePage() {
        repeat(3) { server.enqueue(MockResponse.Builder().body(gate).build()) }
        assertEquals(gate, get("/u/p/1"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun stopsAtTheBlockNotice() {
        val blocking = OkHttpClient.Builder().addNetworkInterceptor(AccessBlockInterceptor()).build()
        server.enqueue(MockResponse.Builder().code(307).addHeader("Location", "http://aidiyet.esb.org.tr/").build())
        val error = runCatching {
            blocking.newCall(Request.Builder().url(server.url("/u/p/1")).build()).execute().close()
        }.exceptionOrNull()
        assertEquals("aidiyet.esb.org.tr", (error as AccessBlockedException).noticeHost)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun leavesOrdinaryAnswersAlone() {
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html").body("<html><title>Hata</title></html>").build())
        assertEquals("<html><title>Hata</title></html>", get("/x"))
        assertEquals(1, server.requestCount)
    }
}
