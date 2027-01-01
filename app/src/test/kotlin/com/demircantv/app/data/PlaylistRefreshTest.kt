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
import okio.Buffer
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
    /** The big list's address answers with one channel from now on. */
    @Volatile private var shrunk = false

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
                "/stall.m3u" -> MockResponse.Builder().headersDelay(3, TimeUnit.SECONDS).body(list("Geç")).build()
                "/portal.m3u" -> MockResponse.Builder().addHeader("Content-Type", "text/html").body(
                    "<!DOCTYPE html>\n<html><head><title>Giriş yap</title></head><body>\n" +
                        "<a href=\"http://portal.invalid/login\">Giriş</a>\nhttp://portal.invalid/kosullar\n</body></html>",
                ).build()
                "/big.m3u" -> MockResponse.Builder().body(if (shrunk) list("Tek") else list(*Array(12) { "Kanal $it" })).build()
                "/stream.ts" -> MockResponse.Builder().addHeader("Content-Type", "video/mp2t")
                    .body(Buffer().write(ByteArray(188 * 40) { i -> if (i % 188 == 0) 0x47 else 0x11 })).build()
                "/zone.m3u" -> MockResponse.Builder().body(
                    "#EXTM3U catchup=\"xc\" catchup-days=\"2\"\n" +
                        "#EXTINF:-1 tvg-id=\"arsiv\",Arşivli\n${server.url("/ad/sifre/101.ts")}\n" +
                        "#EXTINF:-1 tvg-id=\"arsiv2\",Arşivli İki\n${server.url("/ad/sifre/102.ts")}\n" +
                        "#EXTINF:-1,Başka Sunucu\nhttp://other.invalid/ad/sifre/7.ts\n",
                ).build()
                "/player_api.php" -> if (request.url.queryParameter("password") == "sifre") {
                    MockResponse.Builder().body("""{"user_info":{"auth":1},"server_info":{"timezone":"America/New_York"}}""").build()
                } else {
                    MockResponse.Builder().code(403).build()
                }
                else -> MockResponse.Builder().code(404).build()
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun repo() = PlaylistRepository(ApplicationProvider.getApplicationContext(), OkHttpClient(), "DemircanTV/test")

    private fun config(path: String, id: String = PlaylistConfig.MAIN_ID) = PlaylistConfig("Liste", server.url(path).toString(), SourceKind.URL, true, id)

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

    @Test
    fun aSlowServerIsAFailureNotACancel() = runBlocking {
        val repo = PlaylistRepository(
            ApplicationProvider.getApplicationContext(),
            OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build(),
            "DemircanTV/test",
        )
        assertTrue(repo.refresh(config("/good.m3u")))
        assertFalse(repo.refresh(config("/stall.m3u")))
        assertEquals(ImportState.Failed("Sunucu zamanında yanıt vermedi. Biraz sonra yeniden dene."), repo.importState.value)
        assertEquals(2, repo.library.value!!.channels.size)
    }

    @Test
    fun aPortalPageWithAddressesInItIsNoList() = runBlocking {
        val repo = repo()
        assertTrue(repo.refresh(config("/good.m3u")))
        assertFalse(repo.refresh(config("/portal.m3u")))
        assertEquals(ImportState.Failed("Sağlayıcı liste yerine bir sayfa gönderdi: “Giriş yap”."), repo.importState.value)
        assertEquals(listOf("Kanal A", "Kanal B"), repo.library.value!!.channels.map { it.name })
    }

    @Test
    fun theSameAddressBringingAFractionOfTheListKeepsTheOldOne() = runBlocking {
        val repo = repo()
        assertTrue(repo.refresh(config("/big.m3u")))
        assertEquals(12, repo.library.value!!.channels.size)
        shrunk = true
        assertFalse(repo.refresh(config("/big.m3u")))
        assertEquals(
            ImportState.Failed("Yeni listede yalnızca 1 kayıt var (öncekinde 12). Sağlayıcı eksik bir yanıt göndermiş olabilir; önceki liste korundu."),
            repo.importState.value,
        )
        assertEquals(12, repo.library.value!!.channels.size)
        assertTrue(repo().loadCached(config("/big.m3u")))
        // Another address may well be a small list.
        assertTrue(repo.refresh(config("/other.m3u")))
        assertEquals(1, repo.library.value!!.channels.size)
    }

    @Test
    fun aStreamAddressIsNotDownloadedAsAList() = runBlocking {
        val repo = repo()
        assertFalse(repo.refresh(config("/stream.ts")))
        assertEquals(ImportState.Failed("Bu adres bir liste değil, bir yayın adresi gibi görünüyor."), repo.importState.value)
    }

    @Test
    fun theLibraryIsMarkedWithTheListItBelongsTo() = runBlocking {
        val repo = repo()
        assertTrue(repo.refresh(config("/good.m3u", id = "lowna")))
        assertEquals("lowna", repo.ownedLibrary.value!!.first)
        // The next list failing leaves the first one's library, and says so.
        assertFalse(repo.refresh(config("/page.m3u", id = "lownb")))
        assertEquals("lowna", repo.ownedLibrary.value!!.first)
        assertTrue(repo.refresh(config("/other.m3u", id = "lownb")))
        val (owner, lib) = repo.ownedLibrary.value!!
        assertEquals("lownb", owner)
        assertEquals(listOf("Kanal C"), lib.channels.map { it.name })
        assertTrue(repo.loadCached(config("/good.m3u", id = "lowna")))
        assertEquals("lowna", repo.ownedLibrary.value!!.first)
    }

    @Test
    fun catchupOfAPanelsM3uListUsesThePanelsTimeZone() = runBlocking {
        val repo = repo()
        val config = config("/zone.m3u", id = "lzone")
        assertTrue(repo.refresh(config))
        val byName = repo.library.value!!.channels.associateBy { it.name }
        assertEquals("America/New_York", byName.getValue("Arşivli").sources.single().catchup!!.zone)
        // Only the panel's own addresses are in its local time.
        assertEquals(null, byName.getValue("Başka Sunucu").sources.single().catchup!!.zone)
        // The next start knows it without asking.
        val again = repo()
        assertTrue(again.loadCached(config))
        assertEquals("America/New_York", again.library.value!!.channels.first { it.name == "Arşivli" }.sources.single().catchup!!.zone)
    }
}
