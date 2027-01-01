package com.demircantv.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PlaylistRefreshTest {

    private val server = MockWebServer()

    private fun list(vararg names: String) = "#EXTM3U\n" + names.joinToString("") { name ->
        "#EXTINF:-1 group-title=\"Ulusal\",$name\nhttp://stream.invalid/live/${name.hashCode()}.ts\n"
    }

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/good.m3u" -> MockResponse.Builder().body(list("Kanal A", "Kanal B")).build()
                "/other.m3u" -> MockResponse.Builder().body(list("Kanal C")).build()
                "/slow.m3u" -> MockResponse.Builder().headersDelay(1500, TimeUnit.MILLISECONDS).body(list("Yavaş")).build()
                "/page.m3u" -> MockResponse.Builder().addHeader("Content-Type", "text/html")
                    .body("<html><head><title>Bakım çalışması</title></head></html>").build()
                "/empty.m3u" -> MockResponse.Builder().body("").build()
                else -> MockResponse.Builder().code(404).build()
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun repo() = PlaylistRepository(ApplicationProvider.getApplicationContext(), OkHttpClient(), "DemircanTV/test")

    private fun config(path: String) = PlaylistConfig("Liste", server.url(path).toString(), SourceKind.URL, true)

    @Test
    fun aPageOrAnEmptyAnswerDoesNotReplaceTheList() = runBlocking {
        val repo = repo()
        assertTrue(repo.refresh(config("/good.m3u")))
        assertEquals(2, repo.library.value!!.channels.size)

        assertFalse(repo.refresh(config("/page.m3u")))
        assertEquals(ImportState.Failed("Sağlayıcı liste yerine bir sayfa gönderdi: “Bakım çalışması”."), repo.importState.value)
        assertFalse(repo.refresh(config("/empty.m3u")))
        assertEquals(ImportState.Failed("Sağlayıcı boş yanıt verdi."), repo.importState.value)
        assertEquals(2, repo.library.value!!.channels.size)

        // The saved copy is still the good list, and it belongs to the good address only.
        assertTrue(repo().loadCached(config("/good.m3u")))
        assertFalse(repo().loadCached(config("/other.m3u")))
    }

    @Test
    fun theNewestRefreshWins() = runBlocking {
        val repo = repo()
        val slow = async { repo.refresh(config("/slow.m3u")) }
        delay(300)
        assertTrue(repo.refresh(config("/other.m3u")))
        assertFalse(slow.await())
        assertEquals(listOf("Kanal C"), repo.library.value!!.channels.map { it.name })
        assertTrue(repo.importState.value is ImportState.Done)
        assertTrue(repo().loadCached(config("/other.m3u")))
        assertFalse(repo().loadCached(config("/slow.m3u")))
    }
}
