package com.demircantv.app.player

import android.os.Looper
import androidx.media3.common.C
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The player's own rules, without a stream: the addresses are on .invalid and never answer. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PlayerControllerTest {

    private val controller = PlayerController(ApplicationProvider.getApplicationContext(), OkHttpClient(), "test")

    private fun source(name: String) = Source("http://stream.invalid/$name.ts", Quality.FHD, name)

    @After fun release() = controller.release()

    @Test
    fun playAndPauseWithNothingLoadedDoesNothing() {
        controller.togglePause() // never started
        controller.play("Kanal", listOf(source("a")), live = true)
        controller.stop()
        controller.togglePause() // the TV remote's key after the stream was closed
        assertFalse(controller.ui.value.active)
        assertEquals(0, controller.player.mediaItemCount)
    }

    @Test
    fun aQuickZapConnectsOnlyToTheLastChannel() {
        controller.play("Bir", listOf(source("bir")), live = true, delayMs = 450)
        controller.play("İki", listOf(source("iki")), live = true, delayMs = 450)
        // The name shows at once; nothing connects yet.
        assertEquals("İki", controller.ui.value.title)
        assertEquals(0, controller.player.mediaItemCount)
        controller.togglePause() // waiting to connect: play / pause changes nothing
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals(1, controller.player.mediaItemCount)
        assertEquals("http://stream.invalid/iki.ts", controller.currentSourceUrl())
    }

    @Test
    fun aSourceChosenByHandStartsAtOnceAndIsKept() {
        controller.play("Kanal", listOf(source("fhd"), source("hd")), live = true, first = 1)
        assertEquals("http://stream.invalid/hd.ts", controller.currentSourceUrl())
        assertEquals(1, controller.ui.value.sourceIndex)
        assertTrue(controller.ui.value.manual)
    }

    @Test
    fun aSeekWithNothingLoadedKeepsThePlace() {
        // While a film waits to connect (between two attempts, too) the player itself would say 0:00.
        controller.play("Film", listOf(source("film")), live = false, startMs = 40 * 60_000L, delayMs = 3_000)
        assertEquals(0, controller.player.mediaItemCount)
        controller.seekBy(10_000)
        assertEquals(40 * 60_000L + 10_000L, controller.position())
        controller.seekBy(-20_000)
        assertEquals(40 * 60_000L - 10_000L, controller.position())
    }

    @Test
    fun subtitlesTurnedOffAreOnAgainForTheNextFilm() {
        controller.play("Film 1", listOf(source("film1")), live = false)
        controller.selectSubtitle(null)
        assertTrue(C.TRACK_TYPE_TEXT in controller.player.trackSelectionParameters.disabledTrackTypes)
        controller.play("Film 2", listOf(source("film2")), live = false)
        assertFalse(C.TRACK_TYPE_TEXT in controller.player.trackSelectionParameters.disabledTrackTypes)
        // The Turkish dub is still preferred.
        assertEquals(listOf("tr"), controller.player.trackSelectionParameters.preferredAudioLanguages)
    }

    @Test
    fun onlyAFilmNearItsEndCountsAsWatched() {
        val length = 100 * 60_000L
        assertTrue(PlayerController.reachedEnd(length, length))
        assertTrue(PlayerController.reachedEnd(length - 4 * 60_000L, length)) // the credits
        assertFalse(PlayerController.reachedEnd(42 * 60_000L, length)) // a connection cut in the middle
        assertFalse(PlayerController.reachedEnd(0L, C.TIME_UNSET))
        // A short one: the last minute.
        assertTrue(PlayerController.reachedEnd(9 * 60_000L + 5_000L, 10 * 60_000L))
        assertFalse(PlayerController.reachedEnd(8 * 60_000L, 10 * 60_000L))
    }

    @Test
    fun aLiveStallWithDataStillArrivingGetsMoreTime() {
        val limit = 45_000L
        assertFalse(PlayerController.stalled(30_000L, limit, flowing = false))
        assertTrue(PlayerController.stalled(45_000L, limit, flowing = false))
        // Refilling after a gap: bytes keep coming, so not yet.
        assertFalse(PlayerController.stalled(60_000L, limit, flowing = true))
        // But not for ever.
        assertTrue(PlayerController.stalled(90_000L, limit, flowing = true))
    }
}
