package com.demircantv.app

import com.demircantv.app.data.PlaylistConfig
import com.demircantv.app.data.SourceKind
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demircantv.app.ui.MainViewModel
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Starts the real app on the JVM (Robolectric) at the tablet's size and walks through every screen
 * that needs no network. Catches crashes at start-up and in layout; writes a picture of each screen
 * to app/build/screenshots/ so they can be compared with the design canvas.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-mdpi")
class LaunchTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val vm: MainViewModel get() = ViewModelProvider(compose.activity)[MainViewModel::class.java]

    @Test
    fun firstLaunchAsksForAList() {
        waitFor("Liste ekle")
        compose.onNodeWithText("Kaydet ve yükle").assertIsNotEnabled()
        shot("25-ilk-acilis")

        compose.onNodeWithText("M3U adresi").performTextInput("http://example.invalid/get.php?username=u&password=p")
        compose.onNodeWithText("Kaydet ve yükle").assertIsEnabled()
        compose.onNodeWithText("✓ Adres geçerli görünüyor").assertExists()
    }

    @Test
    fun xtreamTakesTheLoginFromAPastedAddress() {
        waitFor("Liste ekle")
        compose.onNodeWithText("Xtream").performClick()
        compose.onNodeWithText("Kaydet ve yükle").assertIsNotEnabled()
        compose.onNodeWithText("Sunucu adresi").performTextInput("http://panel.example.invalid:8080/get.php?username=u1&password=p1&type=m3u_plus")
        compose.onNodeWithText("✓ Sunucu: http://panel.example.invalid:8080").assertExists()
        compose.onNodeWithText("Kaydet ve yükle").assertIsEnabled()
        shot("25-xtream")
    }

    @Test
    fun everyTabDrawsTheLibrary() {
        waitFor("Liste ekle")
        File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
        val loaded = runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(PlaylistConfig("Test", "http://example.invalid/list.m3u", SourceKind.URL, false)) }
        assertTrue("sample list should load", loaded)
        val lib = vm.library.value!!
        assertEquals(4, lib.channels.size) // the two TRT 1 entries become one channel
        assertEquals(2, lib.movies.size)
        assertEquals(1, lib.series.size)

        compose.runOnUiThread { vm.finishImport() }
        waitFor("Show TV") // not "Listeden bir kanal seç": the settings store outlives a test, so an earlier test's last channel may start
        compose.onNodeWithText("Ulusal · 2 kaynak").assertExists()
        shot("20-canli-tv")

        compose.onNodeWithText("Filmler").performClick()
        waitFor("2 film")
        shot("22-filmler")

        compose.onNodeWithText("Diziler").performClick()
        waitFor("1 dizi")
        shot("diziler")

        compose.onNodeWithText("2 sezon · 3 bölüm").performClick()
        waitFor("2. Sezon")
        shot("29-dizi-detayi")
        compose.onNodeWithText("2. Sezon").performClick()
        waitFor("B1 · Bölüm 1")
        compose.runOnUiThread { vm.back() }

        waitFor("Ayarlar")
        compose.onNodeWithText("Ayarlar").performClick()
        waitFor("Gruplar")
        shot("28-ayarlar")
    }

    @Test
    fun aMergedChannelsSourceCanBePickedAndPinned() {
        waitFor("Liste ekle")
        File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
        runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(PlaylistConfig("Test", "http://example.invalid/list.m3u", SourceKind.URL, false)) }
        compose.runOnUiThread { vm.finishImport() }
        waitFor("Show TV") // not "Listeden bir kanal seç": the settings store outlives a test, so an earlier test's last channel may start

        compose.onNodeWithText("Ulusal · 2 kaynak").performClick()
        waitFor("1/2 kaynak", substring = true)
        val channel = vm.library.value!!.channels.first { it.id == vm.currentChannelId }
        assertEquals(listOf("TR: TRT 1 FHD", "TR: TRT 1 HD"), vm.player.ui.value.sources.map { it.name })

        compose.onNodeWithText("1/2 kaynak", substring = true).performClick()
        waitFor("Kaynaklar")
        shot("19-kaynaklar")

        // Pin the HD copy, then play it by hand.
        compose.onAllNodesWithText("Önce bunu dene")[1].performClick()
        val hd = vm.player.ui.value.sources[1].key
        compose.waitUntil(5_000) { vm.preferredSources.value[channel.id] == hd }
        compose.onNodeWithText("TR: TRT 1 HD").performClick()
        compose.waitForIdle()
        assertEquals(1, vm.player.ui.value.sourceIndex)
        assertTrue(vm.player.ui.value.manual)
        assertTrue(compose.onAllNodesWithText("Kaynaklar").fetchSemanticsNodes().isEmpty())

        // Next time the channel starts, the pinned copy goes first.
        compose.runOnUiThread { vm.playChannel(channel) }
        assertEquals(listOf("TR: TRT 1 HD", "TR: TRT 1 FHD"), vm.player.ui.value.sources.map { it.name })
        assertEquals(false, vm.player.ui.value.manual)
    }

    @Test
    fun filmsOfferAudioAndSubtitleChoices() {
        waitFor("Liste ekle")
        File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
        runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(PlaylistConfig("Test", "http://example.invalid/list.m3u", SourceKind.URL, false)) }
        compose.runOnUiThread { vm.finishImport() }
        waitFor("Show TV") // not "Listeden bir kanal seç": the settings store outlives a test, so an earlier test's last channel may start
        compose.runOnUiThread { vm.playMovie(vm.library.value!!.movies.first()) }
        compose.onNodeWithContentDescription("Ses ve altyazı").performClick()
        waitFor("Cihazdan altyazı ekle")
        compose.onNodeWithText("Kapalı").assertExists()
        shot("ses-altyazi")
    }

    @Test
    fun leavingTheAppStopsALiveStreamAndBringsItBack() {
        waitFor("Liste ekle")
        loadSample()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        compose.waitForIdle()
        compose.runOnUiThread { assertEquals(1, vm.player.player.mediaItemCount) }

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED) // onStop
        compose.runOnUiThread { assertEquals(0, vm.player.player.mediaItemCount) } // no hidden sound, no held connection

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.runOnUiThread {
            assertEquals(1, vm.player.player.mediaItemCount)
            assertTrue(vm.player.player.playWhenReady)
        }
    }

    @Test
    fun aFilmContinuesWhereItWasLeft() {
        waitFor("Liste ekle")
        loadSample()
        val film = vm.library.value!!.movies.first()
        val settings = (compose.activity.application as DemircanApp).container.settings
        // Off the main thread: the test runs on it, and the store's writes must not wait for it.
        Thread { runBlocking { settings.saveProgress(film.id, positionMs = 25 * 60_000L, durationMs = 100 * 60_000L) } }.apply { start(); join(10_000) }
        compose.waitUntil(5_000) { vm.watchProgress.value.containsKey(film.id) }

        compose.runOnUiThread { vm.playMovie(film) }
        waitFor("Kaldığın yerden: 24:55")
        assertEquals(24 * 60_000L + 55_000L, vm.player.ui.value.resumedFromMs)
        shot("kaldigin-yerden")
        compose.onNodeWithText("Baştan başla").performClick()
        compose.waitForIdle()
        assertEquals(null, vm.player.ui.value.resumedFromMs)
    }

    @Test
    fun episodesShowWhatWasWatchedAndWhatComesNext() {
        waitFor("Liste ekle")
        loadSample()
        val series = vm.library.value!!.series.first()
        val (first, second) = series.episodes
        val settings = (compose.activity.application as DemircanApp).container.settings
        Thread {
            runBlocking {
                settings.saveProgress(first.id, positionMs = 44 * 60_000L, durationMs = 45 * 60_000L)
                settings.saveProgress(second.id, positionMs = 20 * 60_000L, durationMs = 45 * 60_000L)
            }
        }.apply { start(); join(10_000) }
        compose.waitUntil(5_000) { vm.watchProgress.value.size >= 2 }

        compose.runOnUiThread { vm.openSeries(series) }
        waitFor("İzlendi")
        waitFor("Kaldığın yer: 20 / 45 dk")
        shot("29-izlendi")

        compose.runOnUiThread { vm.playEpisode(series, first) }
        assertEquals(second.id, vm.nextEpisode()?.second?.id)
        compose.runOnUiThread { vm.playNextEpisode() }
        assertEquals(series.id to second.id, vm.currentEpisode)
        assertEquals(19 * 60_000L + 55_000L, vm.player.ui.value.resumedFromMs) // the next one also starts where it was left
    }

    @Test
    fun aLiveChannelGoesOnInTheMiniPlayer() {
        waitFor("Liste ekle")
        loadSample()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        compose.onNodeWithText("Filmler").performClick()
        compose.onNodeWithContentDescription("Yayını kapat").assertExists()
        compose.onNodeWithContentDescription("Tam ekran: NTV").assertExists()
        shot("22-mini-oynatici")
        compose.onNodeWithContentDescription("Yayını kapat").performClick()
        compose.waitForIdle()
        assertEquals(false, vm.player.ui.value.active)
        assertTrue(compose.onAllNodesWithContentDescription("Yayını kapat").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aSearchAlsoLooksInOtherGroups() {
        waitFor("Liste ekle")
        loadSample()
        chip("Ulusal").performClick()
        waitFor("Show TV")
        assertTrue(compose.onAllNodesWithText("Habertürk").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Kanal ara").performTextInput("ntv")
        waitFor("Diğer gruplarda · 1")
        waitFor("NTV")
        shot("20-arama-diger-gruplar")

        compose.onNodeWithContentDescription("Aramayı temizle").performClick()
        compose.onNodeWithText("Kanal ara").performTextInput("yok böyle kanal")
        waitFor("“yok böyle kanal” için kanal bulunamadı.")
        compose.onNodeWithContentDescription("Aramayı temizle").performClick()
        chip("Favoriler").performClick()
        waitFor("Henüz favori yok. Bir kanalın yanındaki yıldıza dokun.")
    }

    @Test
    fun nextChannelStaysInTheChosenGroup() {
        waitFor("Liste ekle")
        loadSample()
        chip("Haber").performClick()
        waitFor("Habertürk")
        compose.waitForIdle()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        compose.runOnUiThread { vm.zap(1) }
        assertEquals("Habertürk", vm.player.ui.value.title)
        compose.runOnUiThread { vm.zap(1) }
        assertEquals("NTV", vm.player.ui.value.title) // round the group, not on to the next group
    }

    @Test
    fun theSearchIsStillThereAfterFullScreen() {
        waitFor("Liste ekle")
        loadSample()
        compose.onNodeWithText("Kanal ara").performTextInput("ntv")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Show TV").fetchSemanticsNodes().isEmpty() }
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }, fullscreen = true) }
        waitFor("Sonraki kanal", substring = false, description = true)
        compose.runOnUiThread { vm.back() }
        waitFor("ntv")
        assertTrue(compose.onAllNodesWithText("Show TV").fetchSemanticsNodes().isEmpty())

        // The films tab keeps its own search too.
        compose.onNodeWithText("Filmler").performClick()
        compose.onNodeWithText("Ara").performTextInput("kara")
        compose.onNodeWithText("Canlı TV").performClick()
        compose.onNodeWithText("Filmler").performClick()
        waitFor("kara")
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
    fun uprightTheListGetsTheWidth() {
        waitFor("Liste ekle")
        loadSample()
        shot("20-dikey-bos")
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        compose.waitForIdle()
        shot("20-dikey")
        compose.runOnUiThread { vm.openSeries(vm.library.value!!.series.first()) }
        compose.waitForIdle()
        shot("29-dikey-dizi")
    }

    /** A filter chip (it says whether it is chosen), not a channel row that shows the same group name. */
    private fun chip(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))

    private fun loadSample() {
        File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
        runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(PlaylistConfig("Test", "http://example.invalid/list.m3u", SourceKind.URL, false)) }
        compose.runOnUiThread { vm.finishImport() }
        waitFor("Show TV") // not "Listeden bir kanal seç": the settings store outlives a test, so an earlier test's last channel may start
    }

    private fun waitFor(text: String, substring: Boolean = false, description: Boolean = false) {
        compose.waitUntil(10_000) {
            val nodes = if (description) compose.onAllNodesWithContentDescription(text) else compose.onAllNodesWithText(text, substring = substring)
            nodes.fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private companion object {
        // Fake hosts only (.invalid never resolves).
        val SAMPLE = """
            #EXTM3U
            #EXTINF:-1 tvg-id="trt1.tr" group-title="Ulusal",TR: TRT 1 FHD
            http://example.invalid/live/u/p/1.ts
            #EXTINF:-1 tvg-id="trt1.tr" group-title="Ulusal",TR: TRT 1 HD
            http://example.invalid/live/u/p/2.ts
            #EXTINF:-1 group-title="Ulusal",Show TV
            http://example.invalid/live/u/p/3.ts
            #EXTINF:-1 group-title="Haber",NTV HD
            http://example.invalid/live/u/p/4.ts
            #EXTINF:-1 group-title="Haber",Habertürk
            http://example.invalid/live/u/p/5.ts
            #EXTINF:-1 group-title="Filmler | Aksiyon",Kara Şövalye (2008)
            http://example.invalid/movie/u/p/10.mp4
            #EXTINF:-1 group-title="Filmler | Dram",Kış Uykusu (2014)
            http://example.invalid/movie/u/p/11.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Güney S01E01
            http://example.invalid/series/u/p/20.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Güney S01E02
            http://example.invalid/series/u/p/21.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Güney S02E01
            http://example.invalid/series/u/p/22.mkv
        """.trimIndent()
    }
}
