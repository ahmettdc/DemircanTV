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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class XtreamTest {

    private val server = MockWebServer()
    private val requests = mutableListOf<String>()
    /** What the panel does wrong on the next refresh. */
    @Volatile private var trouble: String? = null

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.url
                val action = url.queryParameter("action")
                requests += action ?: "login"
                if (url.queryParameter("password") != "pw") {
                    return json("""{"user_info":{"auth":0}}""")
                }
                when {
                    trouble == "page" && action == "get_live_streams" -> return MockResponse.Builder()
                        .addHeader("Content-Type", "text/html").body("<html><title>Bakımdayız</title></html>").build()
                    trouble == "error-object" && action == "get_live_streams" -> return json("""{"user_info":{"auth":1}}""")
                    trouble == "empty" && action in listOf("get_live_streams", "get_vod_streams", "get_series") -> return json("[]")
                    trouble == "no-films" && action == "get_vod_streams" -> return MockResponse.Builder().code(502).build()
                    trouble == "empty-live" && action == "get_live_streams" -> return json("[]")
                    trouble == "slow-films" && action == "get_vod_streams" -> return json("[]").newBuilder().headersDelay(2, TimeUnit.SECONDS).build()
                    trouble == "slow-live" && action == "get_live_streams" -> return json("[]").newBuilder().headersDelay(2, TimeUnit.SECONDS).build()
                    trouble == "slow-episodes" && action == "get_series_info" -> return json(
                        """{"episodes":{"1":[{"id":"9001","episode_num":1,"title":"Geç gelen","season":1}]}}""",
                    ).newBuilder().headersDelay(1, TimeUnit.SECONDS).build()
                }
                return when (action) {
                    null -> json(
                        """{"user_info":{"username":"u","auth":1,"status":"Active","exp_date":"1800000000","is_trial":"0",
                           "active_cons":"0","max_connections":"2","allowed_output_formats":["m3u8","ts"]},
                           "server_info":{"url":"x","port":"80"}}""",
                    )
                    "get_live_categories" -> json("""[{"category_id":"1","category_name":"Ulusal"},{"category_id":"2","category_name":"Haber"}]""")
                    "get_live_streams" -> json(
                        """[{"num":1,"name":"TRT 1 HD","stream_id":101,"stream_icon":"","epg_channel_id":"trt1.tr","category_id":"1"},
                            {"num":2,"name":"TRT 1 FHD","stream_id":102,"category_id":"1"},
                            {"num":3,"name":"Haber Kanalı","stream_id":103,"category_id":"2","tv_archive":0,"extra":{"x":[1,2]}},
                            {"num":4,"name":"","stream_id":104}]""",
                    )
                    "get_vod_categories" -> json("""[{"category_id":"10","category_name":"Yerli Film"}]""")
                    "get_vod_streams" -> json("""[{"name":"Bir Film (2021)","stream_id":201,"container_extension":"mkv","category_id":"10"}]""")
                    "get_series_categories" -> MockResponse.Builder().code(500).build() // a panel without series categories still loads
                    "get_series" -> json("""[{"series_id":301,"name":"Bir Dizi","cover":"http://img.invalid/c.jpg","category_id":"99"}]""")
                    "get_series_info" -> json(
                        """{"info":{"name":"Bir Dizi"},"episodes":{
                             "2":[{"id":"9002","episode_num":1,"title":"Bir Dizi - S02E01 - Dönüş","container_extension":"mp4","season":2}],
                             "1":[{"id":"9001","episode_num":"1","title":"Başlangıç","container_extension":"mkv","season":1},
                                  {"id":"9003","episode_num":2,"title":"","season":1}]}}""",
                    )
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun json(body: String) = MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()

    private fun account(pass: String = "pw") = XtreamAccount(server.url("/").toString().trimEnd('/'), "u", pass)

    private fun repo(readTimeoutMs: Long = 10_000) = PlaylistRepository(
        ApplicationProvider.getApplicationContext(),
        OkHttpClient.Builder().readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS).build(),
        "DemircanTV/test",
    )

    @Test
    fun loadsChannelsFilmsAndSeriesThenEpisodesOnDemand() = runBlocking {
        val repo = repo()
        val config = PlaylistConfig("Panel", account().apiUrl, SourceKind.XTREAM, true)
        assertTrue(repo.refresh(config))

        val lib = repo.library.value!!
        assertEquals(listOf("login", "get_live_categories", "get_live_streams", "get_vod_categories", "get_vod_streams", "get_series_categories", "get_series"), requests)
        assertEquals(2, lib.channels.size) // the two TRT 1 entries become one channel; the nameless one is skipped
        val trt = lib.channels.first { it.sources.size == 2 }
        assertTrue(trt.sources.all { it.url.endsWith(".m3u8") && "/live/u/pw/" in it.url })
        assertEquals("Ulusal", trt.group)

        val film = lib.movies.single()
        assertEquals("Bir Film", film.title)
        assertEquals(2021, film.year)
        assertTrue(film.source.url.endsWith("/movie/u/pw/201.mkv"))

        val series = lib.series.single()
        assertEquals("301", series.xtreamId)
        assertEquals("Diğer", series.group)
        assertTrue(series.episodes.isEmpty())
        assertEquals("Active", repo.account.value!!.status)
        assertEquals(2, repo.account.value!!.maxConnections)

        assertTrue(repo.loadEpisodes(account(), series.id).isSuccess)
        val episodes = repo.library.value!!.series.single().episodes
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1), episodes.map { it.season to it.number })
        assertEquals(listOf("Başlangıç", "Bölüm 2", "Dönüş"), episodes.map { it.title })
        assertTrue(episodes.first().source.url.endsWith("/series/u/pw/9001.mkv"))

        // The next start reads the saved copy without asking the panel.
        val before = requests.size
        val again = repo()
        assertTrue(again.loadCached(config))
        assertEquals(before, requests.size)
        assertEquals(2, again.library.value!!.channels.size)
    }

    @Test
    fun aBadAnswerKeepsTheLastGoodList() = runBlocking {
        val repo = repo()
        val config = PlaylistConfig("Panel", account().apiUrl, SourceKind.XTREAM, true)
        assertTrue(repo.refresh(config))
        assertTrue(repo.loadEpisodes(account(), repo.library.value!!.series.single().id).isSuccess)

        for (kind in listOf("page", "error-object", "empty")) {
            trouble = kind
            assertFalse(kind, repo.refresh(config))
            assertTrue(kind, repo.importState.value is ImportState.Failed)
            assertEquals(kind, 2, repo.library.value!!.channels.size)
            assertEquals(kind, 1, repo.library.value!!.movies.size)
            // The saved copy is the good one too.
            val fresh = repo()
            assertTrue(kind, fresh.loadCached(config))
            assertEquals(kind, 2, fresh.library.value!!.channels.size)
        }

        // Films missing this time: the last ones stay, and so do the episodes already opened.
        trouble = "no-films"
        assertTrue(repo.refresh(config))
        assertEquals(1, repo.library.value!!.movies.size)
        assertEquals(3, repo.library.value!!.series.single().episodes.size)

        // Another list's saved copy is never shown under this one.
        assertFalse(repo().loadCached(PlaylistConfig("Başka", account("other").apiUrl, SourceKind.XTREAM, true)))
    }

    @Test
    fun wrongPasswordSaysSo() = runBlocking {
        val repo = repo()
        assertFalse(repo.refresh(PlaylistConfig("Panel", account("nope").apiUrl, SourceKind.XTREAM, true)))
        assertEquals(ImportState.Failed("Kullanıcı adı veya şifre yanlış."), repo.importState.value)
        assertEquals(listOf("login"), requests)
        assertNull(repo.library.value)
    }

    @Test
    fun readsWhatThePanelAddressLooksLike() {
        val full = XtreamAccount.parseInput("http://panel.example.com:8080/get.php?username=ali&password=x1&type=m3u_plus")!!
        assertEquals(XtreamAccount.Input("http://panel.example.com:8080", "ali", "x1"), full)
        val stream = XtreamAccount.parseInput("http://panel.example.com:8080/live/ali/x1/101.ts")!!
        assertEquals(XtreamAccount.Input("http://panel.example.com:8080", "ali", "x1"), stream)
        assertEquals(XtreamAccount.Input("http://panel.example.com:2095", null, null), XtreamAccount.parseInput("panel.example.com:2095/"))
        assertEquals("https://panel.example.com", XtreamAccount.parseInput("https://panel.example.com/")!!.server)
        assertNull(XtreamAccount.parseInput("bir şey"))
        assertNull(XtreamAccount.parseInput("panel"))

        val account = XtreamAccount("http://panel.example.com:8080", "a b", "p&q")
        assertEquals(account, XtreamAccount.fromApiUrl(account.apiUrl))
        assertEquals("http://panel.example.com:8080/live/a%20b/p&q/7.ts", account.streamUrl("live", "7", "ts"))
    }

    @Test
    fun anEmptyChannelListDoesNotReplaceTheChannels() = runBlocking {
        val repo = repo()
        val config = PlaylistConfig("Panel", account().apiUrl, SourceKind.XTREAM, true)
        assertTrue(repo.refresh(config))
        trouble = "empty-live"
        assertFalse(repo.refresh(config))
        assertEquals(ImportState.Failed("Panel kanal listesini boş gönderdi; önceki liste korundu."), repo.importState.value)
        assertEquals(2, repo.library.value!!.channels.size)
        val fresh = repo()
        assertTrue(fresh.loadCached(config))
        assertEquals(2, fresh.library.value!!.channels.size)
    }

    @Test
    fun slowFilmsKeepTheLastOnesAndSlowChannelsSaySo() = runBlocking {
        val repo = repo(readTimeoutMs = 500)
        val config = PlaylistConfig("Panel", account().apiUrl, SourceKind.XTREAM, true)
        assertTrue(repo.refresh(config))
        trouble = "slow-films"
        assertTrue(repo.refresh(config))
        assertEquals(1, repo.library.value!!.movies.size)
        trouble = "slow-live"
        assertFalse(repo.refresh(config))
        assertEquals(ImportState.Failed("Sunucu zamanında yanıt vermedi. Biraz sonra yeniden dene."), repo.importState.value)
        assertEquals(2, repo.library.value!!.channels.size)
    }

    @Test
    fun episodesThatArriveAfterAListChangeStayOut() = runBlocking {
        val repo = repo()
        val config = PlaylistConfig("Panel", account().apiUrl, SourceKind.XTREAM, true)
        assertTrue(repo.refresh(config))
        val seriesId = repo.library.value!!.series.single().id
        trouble = "slow-episodes"
        val loading = async { repo.loadEpisodes(account(), seriesId) }
        delay(300)
        assertTrue(repo.refresh(config.copy(name = "Panel 2", id = "lother")))
        assertTrue(loading.await().isSuccess)
        assertTrue(repo.library.value!!.series.single().episodes.isEmpty())
    }
}
