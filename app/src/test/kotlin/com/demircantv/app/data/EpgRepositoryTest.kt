package com.demircantv.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demircantv.core.library.Library
import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class EpgRepositoryTest {

    private val server = MockWebServer()
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** 2027-01-01 20:00 in Türkiye. */
    private val now = 1_798_822_800_000L

    private val channels = listOf(ch("ch:trt1.tr", "TRT 1", "trt1.tr"), ch("ch:atv", "ATV"), ch("ch:show", "Show TV"))

    @Before fun start() {
        File(context.filesDir, "epg").deleteRecursively()
        server.start()
    }

    @After fun stop() = server.close()

    private fun ch(id: String, name: String, tvg: String? = null) =
        Channel(id, name, "Ulusal", null, tvg, listOf(Source("http://h.invalid/$id", Quality.HD, name)))

    private fun repo() = EpgRepository(context, OkHttpClient(), "DemircanTV/test")

    private fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    private val guideXml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
          <channel id="TRT1.tr"><display-name>TRT 1</display-name><icon src="http://h.invalid/trt1.png"/></channel>
          <channel id="atv"><display-name lang="tr">ATV HD</display-name></channel>
          <channel id="other"><display-name>Yabancı</display-name></channel>
          <programme start="20270101190000 +0300" stop="20270101203000 +0300" channel="TRT1.tr">
            <title lang="en">News</title><title lang="tr">Ana Haber</title>
            <desc lang="tr">Günün haberleri &amp; hava durumu.</desc>
            <category lang="tr">Haber</category>
            <rating system="RTÜK"><value>7+</value></rating>
          </programme>
          <programme start="20270101203000 +0300" stop="20270101220000 +0300" channel="TRT1.tr"><title>Dizi</title><sub-title>12. Bölüm</sub-title></programme>
          <programme start="20261225200000 +0300" stop="20261225210000 +0300" channel="TRT1.tr"><title>Eski</title></programme>
          <programme start="20270101200000 +0300" stop="20270101210000 +0300" channel="atv"><title><![CDATA[Maç Önü]]></title></programme>
          <programme start="20270101200000 +0300" stop="20270101210000 +0300" channel="other"><title>Başka</title></programme>
        </tv>
    """.trimIndent()

    @Test
    fun readsAGzippedGuideAndKeepsItForTheNextStart() = runBlocking {
        server.enqueue(MockResponse.Builder().body(Buffer().write(gzip(guideXml))).build())
        val url = server.url("/guide.xml.gz").toString()
        val repo = repo()
        repo.load("t1")
        assertTrue(repo.refresh("t1", listOf(url), channels, now))
        val guide = repo.guide.value
        assertEquals(setOf("ch:trt1.tr", "ch:atv"), guide.byChannel.keys)
        val news = guide.now("ch:trt1.tr", now)!!
        assertEquals("Ana Haber", news.title) // the Turkish title over the English one
        assertEquals("Günün haberleri & hava durumu.", news.description)
        assertEquals("Haber", news.category)
        assertEquals("12. Bölüm", guide.next("ch:trt1.tr", now)?.subtitle)
        assertEquals(2, guide.programmes("ch:trt1.tr").size) // a week old: left out
        assertEquals("Maç Önü", guide.now("ch:atv", now)?.title)
        assertEquals(EpgRepository.State.Done(2, cut = false, EpgOrigin.LIST), repo.state.value)
        assertTrue(repo.isFresh("t1", listOf(url), now + 60_000))

        val again = repo()
        again.load("t1")
        assertEquals(guide.byChannel, again.guide.value.byChannel)
        assertEquals(now, again.guide.value.fetchedAt)
        assertTrue(again.isFresh("t1", listOf(url), now + 60_000))
        assertFalse(again.isFresh("t1", listOf("http://other.invalid/guide.xml"), now))
        assertFalse(again.isFresh("t1", listOf(url), now + EpgRepository.MAX_AGE_MS))
    }

    @Test
    fun aFailedDownloadKeepsTheOldGuideAndSaysWhy() = runBlocking {
        server.enqueue(MockResponse.Builder().body(guideXml).build())
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(MockResponse.Builder().body("""<tv><programme start="20270101200000 +0300" channel="başka"><title>A</title></programme></tv>""").build())
        val url = server.url("/guide.xml").toString()
        val repo = repo()
        repo.load("t2")
        assertTrue(repo.refresh("t2", listOf(url), channels, now))
        val good = repo.guide.value

        assertFalse(repo.refresh("t2", listOf(url), channels, now))
        assertEquals(EpgRepository.State.Failed("Rehber indirilemedi: Sunucu 404 yanıtı verdi."), repo.state.value)
        assertEquals(good, repo.guide.value)

        assertFalse(repo.refresh("t2", listOf(url), channels, now))
        assertEquals(EpgRepository.State.Failed("Rehberdeki kanallar bu listedekilerle eşleşmedi."), repo.state.value)
    }

    @Test
    fun aCutDownloadKeepsTheHoursBeforeTheCut() = runBlocking {
        server.enqueue(MockResponse.Builder().body(guideXml.substringBefore("<programme start=\"20270101200000 +0300\" stop=\"20270101210000 +0300\" channel=\"atv\">") + "<programme start=\"2027").build())
        val repo = repo()
        repo.load("t3")
        assertTrue(repo.refresh("t3", listOf(server.url("/cut.xml").toString()), channels, now))
        assertEquals(EpgRepository.State.Done(1, cut = true, EpgOrigin.LIST), repo.state.value)
    }

    @Test
    fun theGuideAddressComesFromTheUserTheListThePanelOrTheChannelAddresses() {
        val plain = PlaylistConfig("Liste", "http://h.invalid/list.m3u", SourceKind.URL, false)
        val withHeader = Library.EMPTY.copy(epgUrl = "http://a.invalid/1.xml, http://b.invalid/2.xml.gz")
        assertEquals(listOf(EpgOrigin.LIST to listOf("http://a.invalid/1.xml", "http://b.invalid/2.xml.gz")), EpgRepository.plan(plain, withHeader).steps)
        assertTrue(EpgRepository.plan(plain, Library.EMPTY).isEmpty())
        assertEquals(
            listOf(EpgOrigin.CUSTOM, EpgOrigin.LIST),
            EpgRepository.plan(plain.copy(epgUrl = " https://c.invalid/tv.xml "), withHeader).origins,
        )
        assertEquals("https://c.invalid/tv.xml", EpgRepository.plan(plain.copy(epgUrl = " https://c.invalid/tv.xml "), withHeader).urls.first())
        val panel = plain.copy(source = "http://h.invalid:8080/get.php?username=u&password=p&type=m3u_plus")
        assertEquals(listOf(EpgOrigin.PANEL to listOf("http://h.invalid:8080/xmltv.php?username=u&password=p")), EpgRepository.plan(panel, Library.EMPTY).steps)

        // A list from a file, or from an address that is not get.php: the channels' own addresses name the panel.
        val fromPanel = Library.EMPTY.copy(
            channels = listOf(
                Channel("ch:1", "TRT 1", "Ulusal", null, null, listOf(Source("http://p.invalid:8080/live/ad/sifre/1.ts", Quality.HD, "TRT 1"))),
                Channel("ch:2", "ATV", "Ulusal", null, null, listOf(Source("http://p.invalid:8080/ad/sifre/2", Quality.HD, "ATV"))),
            ),
        )
        val file = PlaylistConfig("Dosya", "content://x", SourceKind.FILE, false)
        assertEquals(
            listOf(EpgOrigin.FOUND to listOf("http://p.invalid:8080/xmltv.php?username=ad&password=sifre")),
            EpgRepository.plan(file, fromPanel).steps,
        )
        // The list names a guide on another server and its channel addresses hide the account:
        // the server the channels play from is asked with the login of the list's guide address.
        val hidden = Library.EMPTY.copy(
            epgUrl = "http://guide.invalid:2086/xmltv.php?username=ad&password=sifre",
            channels = listOf(Channel("ch:1", "TRT 1", "Ulusal", null, null, listOf(Source("http://p.invalid:8080/play/abc123", Quality.HD, "TRT 1")))),
        )
        assertEquals(
            listOf(
                EpgOrigin.LIST to listOf("http://guide.invalid:2086/xmltv.php?username=ad&password=sifre"),
                EpgOrigin.FOUND to listOf("http://p.invalid:8080/xmltv.php?username=ad&password=sifre"),
            ),
            EpgRepository.plan(plain, hidden).steps,
        )
        // The same address twice is tried once.
        val samePanel = plain.copy(source = "http://p.invalid:8080/get.php?username=ad&password=sifre")
        assertEquals(listOf(EpgOrigin.PANEL), EpgRepository.plan(samePanel, fromPanel).origins)
    }

    @Test
    fun whenOneSourceFailsTheNextIsTriedAndEachFailureIsNamed() = runBlocking {
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(MockResponse.Builder().body(guideXml).build())
        val bad = server.url("/live/ad/sifre/tv.xml").toString()
        val good = server.url("/xmltv.php").toString()
        val plan = EpgPlan(listOf(EpgOrigin.CUSTOM to listOf(bad), EpgOrigin.FOUND to listOf(good)))
        val repo = repo()
        repo.load("t4")
        assertTrue(repo.refresh("t4", plan, channels, now))
        assertEquals(EpgRepository.State.Done(2, cut = false, EpgOrigin.FOUND), repo.state.value)
        assertEquals(EpgOrigin.FOUND, repo.origin.value)
        assertEquals(EpgOrigin.FOUND, repo().also { it.load("t4") }.origin.value) // remembered with the saved guide

        server.enqueue(MockResponse.Builder().code(403).build())
        server.enqueue(MockResponse.Builder().body("""<tv><programme start="20270101200000 +0300" channel="başka"><title>A</title></programme></tv>""").build())
        assertFalse(repo.refresh("t4", plan, channels, now))
        val message = (repo.state.value as EpgRepository.State.Failed).message
        assertEquals(
            "Rehber alınamadı:\n• Senin eklediğin adres: indirilemedi: Sunucu 403 yanıtı verdi.\n• Kanal adreslerinden bulunan sağlayıcı rehberi (xmltv.php): kanallar bu listedekilerle eşleşmedi.",
            message,
        )
        assertFalse("sifre" in message)
    }

    @Test
    fun aServerThatCannotBeReachedIsNamedPlainly() = runBlocking {
        val closed = MockWebServer().apply { start() }
        val url = closed.url("/xmltv.php?username=ad&password=sifre").toString()
        val port = closed.port
        closed.close()
        val repo = repo()
        repo.load("t5")
        assertFalse(repo.refresh("t5", listOf(url), channels, now))
        val message = (repo.state.value as EpgRepository.State.Failed).message
        assertTrue(message, message.endsWith(":$port sunucusuna bağlanılamadı; sunucu kapalı ya da bu ağdan erişilemiyor."))
        assertFalse("sifre" in message)
    }

    @Test
    fun whenTheListsFirstGuideCannotBeReachedItsNextOneIsRead() = runBlocking {
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(MockResponse.Builder().body(guideXml).build())
        val list = Library.EMPTY.copy(epgUrl = "${server.url("/xmltv.php?username=ad&password=sifre")},${server.url("/yedek.xml")}")
        val plan = EpgRepository.plan(PlaylistConfig("Liste", "http://h.invalid/list.m3u", SourceKind.URL, false), list)
        assertEquals(listOf(EpgOrigin.LIST), plan.origins)
        assertEquals(2, plan.urls.size)
        val repo = repo()
        repo.load("t6")
        assertTrue(repo.refresh("t6", plan, channels, now))
        assertEquals(EpgRepository.State.Done(2, cut = false, EpgOrigin.LIST), repo.state.value)
    }

    @Test
    fun theGuideLoginGoesOnlyToTheServerMostChannelsPlayFrom() {
        val plain = PlaylistConfig("Liste", "http://h.invalid/list.m3u", SourceKind.URL, false)
        fun on(vararg servers: String) = Library.EMPTY.copy(
            epgUrl = "http://guide.invalid:2086/xmltv.php?username=ad&password=sifre",
            channels = servers.mapIndexed { i, host ->
                Channel("ch:$i", "Kanal $i", "Ulusal", null, null, listOf(Source("http://$host/play/abc$i", Quality.HD, "Kanal $i")))
            },
        )
        assertEquals(
            "http://p.invalid:8080/xmltv.php?username=ad&password=sifre",
            EpgRepository.plan(plain, on("p.invalid:8080", "p.invalid:8080", "q.invalid")).steps.single { it.first == EpgOrigin.FOUND }.second.single(),
        )
        // Half and half: neither server clearly is the provider's.
        assertEquals(listOf(EpgOrigin.LIST), EpgRepository.plan(plain, on("p.invalid:8080", "q.invalid")).origins)
    }

    @Test
    fun aChannelListedAfterTheFirstProgrammeStillGetsItsSchedule() = runBlocking {
        server.enqueue(
            MockResponse.Builder().body(
                """
                <tv>
                  <channel id="TRT1.tr"><display-name>TRT 1</display-name></channel>
                  <programme start="20270101190000 +0300" stop="20270101203000 +0300" channel="TRT1.tr"><title>Ana Haber</title></programme>
                  <channel id="x-atv"><display-name>ATV HD</display-name></channel>
                  <programme start="20270101200000 +0300" stop="20270101210000 +0300" channel="x-atv"><title>Maç Önü</title></programme>
                </tv>
                """.trimIndent(),
            ).build(),
        )
        val repo = repo()
        repo.load("t7")
        assertTrue(repo.refresh("t7", listOf(server.url("/late.xml").toString()), channels, now))
        assertEquals("Maç Önü", repo.guide.value.now("ch:atv", now)?.title)
        assertEquals("Ana Haber", repo.guide.value.now("ch:trt1.tr", now)?.title)
    }
}
