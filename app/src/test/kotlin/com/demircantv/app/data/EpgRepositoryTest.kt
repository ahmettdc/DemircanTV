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
        assertEquals(EpgRepository.State.Done(2, cut = false), repo.state.value)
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
        assertEquals(EpgRepository.State.Done(1, cut = true), repo.state.value)
    }

    @Test
    fun theGuideAddressComesFromTheUserTheListOrThePanel() {
        val plain = PlaylistConfig("Liste", "http://h.invalid/list.m3u", SourceKind.URL, false)
        val withHeader = Library.EMPTY.copy(epgUrl = "http://a.invalid/1.xml, http://b.invalid/2.xml.gz")
        assertEquals(EpgOrigin.LIST to listOf("http://a.invalid/1.xml", "http://b.invalid/2.xml.gz"), EpgRepository.urls(plain, withHeader))
        assertEquals(EpgOrigin.NONE to emptyList<String>(), EpgRepository.urls(plain, Library.EMPTY))
        assertEquals(
            EpgOrigin.CUSTOM to listOf("https://c.invalid/tv.xml"),
            EpgRepository.urls(plain.copy(epgUrl = " https://c.invalid/tv.xml "), withHeader),
        )
        val panel = plain.copy(source = "http://h.invalid:8080/get.php?username=u&password=p&type=m3u_plus")
        assertEquals(EpgOrigin.PANEL to listOf("http://h.invalid:8080/xmltv.php?username=u&password=p"), EpgRepository.urls(panel, Library.EMPTY))
    }
}
