package com.demircantv.app.ui

import android.view.KeyEvent
import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demircantv.app.ui.tablet.KeyLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RemoteKeysTest {

    private val live = PlayerKeyState(live = true, controlsShown = false, canSeek = false)
    private val film = PlayerKeyState(live = false, controlsShown = false, canSeek = true)

    @Test
    fun okShowsTheControlsThenTheArrowsAndOkBelongToThem() {
        assertEquals(PlayerKey.ShowControls, RemoteKeys.player(KeyEvent.KEYCODE_DPAD_CENTER, film))
        // Some remotes send ENTER for OK; a held OK does not open and close again and again.
        assertEquals(PlayerKey.ShowControls, RemoteKeys.player(KeyEvent.KEYCODE_ENTER, live))
        assertNull(RemoteKeys.player(KeyEvent.KEYCODE_DPAD_CENTER, film, repeat = 3))
        // Open controls: OK presses the button in focus, the arrows move between buttons (no seek, no zap).
        val open = film.copy(controlsShown = true)
        listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP).forEach {
            assertNull(RemoteKeys.player(it, open))
        }
        assertNull(RemoteKeys.player(KeyEvent.KEYCODE_DPAD_UP, live.copy(controlsShown = true)))
        // The media keys and CH ± still work.
        assertEquals(PlayerKey.Seek(60_000), RemoteKeys.player(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, open))
        assertEquals(PlayerKey.Zap(1), RemoteKeys.player(KeyEvent.KEYCODE_CHANNEL_UP, live.copy(controlsShown = true)))
    }

    @Test
    fun backClosesTheControlsFirst() {
        assertEquals(PlayerKey.HideControls, RemoteKeys.player(KeyEvent.KEYCODE_BACK, live.copy(controlsShown = true)))
        assertNull(RemoteKeys.player(KeyEvent.KEYCODE_BACK, live))
    }

    @Test
    fun liveChangesChannelFilmsSeek() {
        assertEquals(PlayerKey.Zap(1), RemoteKeys.player(KeyEvent.KEYCODE_CHANNEL_UP, live))
        assertEquals(PlayerKey.Zap(-1), RemoteKeys.player(KeyEvent.KEYCODE_CHANNEL_DOWN, live))
        assertEquals(PlayerKey.Zap(1), RemoteKeys.player(KeyEvent.KEYCODE_DPAD_UP, live))
        assertEquals(PlayerKey.Zap(-1), RemoteKeys.player(KeyEvent.KEYCODE_DPAD_DOWN, live))
        assertNull(RemoteKeys.player(KeyEvent.KEYCODE_DPAD_LEFT, live))
        assertNull(RemoteKeys.player(KeyEvent.KEYCODE_CHANNEL_UP, film))
        assertNull(RemoteKeys.player(KeyEvent.KEYCODE_DPAD_UP, film))

        assertEquals(PlayerKey.Seek(-10_000), RemoteKeys.player(KeyEvent.KEYCODE_DPAD_LEFT, film))
        assertEquals(PlayerKey.Seek(10_000), RemoteKeys.player(KeyEvent.KEYCODE_DPAD_RIGHT, film))
        assertEquals(PlayerKey.Seek(30_000), RemoteKeys.player(KeyEvent.KEYCODE_DPAD_RIGHT, film, repeat = RemoteKeys.FAST_AFTER))
        assertEquals(PlayerKey.Seek(60_000), RemoteKeys.player(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, film))
        assertEquals(PlayerKey.Seek(-60_000), RemoteKeys.player(KeyEvent.KEYCODE_MEDIA_REWIND, film))
        // A stream that cannot seek (or the error card) keeps the arrows.
        assertNull(RemoteKeys.player(KeyEvent.KEYCODE_DPAD_RIGHT, film.copy(canSeek = false)))
    }

    @Test
    fun mediaKeysWorkEverywhereButUnderTheLock() {
        for (s in listOf(live, film, film.copy(overlay = true))) {
            assertEquals(PlayerKey.Play, RemoteKeys.player(KeyEvent.KEYCODE_MEDIA_PLAY, s))
            assertEquals(PlayerKey.Pause, RemoteKeys.player(KeyEvent.KEYCODE_MEDIA_PAUSE, s))
            assertEquals(PlayerKey.TogglePause, RemoteKeys.player(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, s))
            assertEquals(PlayerKey.Stop, RemoteKeys.player(KeyEvent.KEYCODE_MEDIA_STOP, s))
        }
        assertNull(RemoteKeys.player(KeyEvent.KEYCODE_MEDIA_PLAY, live.copy(locked = true)))
        // The drawer or the error card has the arrows, OK and Back.
        val overlay = live.copy(controlsShown = true, overlay = true)
        listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK).forEach { assertNull(RemoteKeys.player(it, overlay)) }
        assertEquals(PlayerKey.Zap(1), RemoteKeys.player(KeyEvent.KEYCODE_CHANNEL_UP, overlay))
    }

    @Test
    fun theSystemKeepsItsKeys() {
        listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_PROG_RED).forEach {
            assertNull(RemoteKeys.player(it, live.copy(controlsShown = true)))
        }
        assertTrue(RemoteKeys.isSystem(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals("CH +", RemoteKeys.label(KeyEvent.KEYCODE_CHANNEL_UP))
        assertEquals("7", RemoteKeys.label(KeyEvent.KEYCODE_7))
        assertTrue(RemoteKeys.label(KeyEvent.KEYCODE_TV_AUDIO_DESCRIPTION).isNotEmpty()) // Android's own name on a device
    }

    @Test
    fun aTakenPressKeepsItsRelease() {
        val keys = RemoteKeyDispatch()
        var take = true
        val stop = keys.listen { it.action == ACTION_DOWN && take }
        assertTrue(keys.dispatch(KeyEvent(ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        take = false // the screen changed while the key was down: its release is still the screen's
        assertTrue(keys.dispatch(KeyEvent(ACTION_UP, KeyEvent.KEYCODE_BACK)))
        assertFalse(keys.dispatch(KeyEvent(ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(keys.dispatch(KeyEvent(ACTION_UP, KeyEvent.KEYCODE_BACK)))
        stop()
        take = true
        assertFalse(keys.dispatch(KeyEvent(ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
    }

    @Test
    fun theKeyTestLogsPressesAndLetsASecondBackThrough() {
        val log = KeyLog(max = 3)
        fun key(action: Int, code: Int, repeat: Int = 0, scan: Int = 0, at: Long = 10_000L) =
            log.onKey(KeyEvent(0L, 0L, action, code, repeat, 0, 0, scan), now = at)

        assertTrue(key(ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, scan = 353))
        assertTrue(key(ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, repeat = 4, scan = 353))
        assertTrue(key(ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, scan = 353))
        assertEquals(com.demircantv.app.ui.tablet.KeyPress(KeyEvent.KEYCODE_DPAD_CENTER, 353, repeats = 4, held = false), log.presses.single())
        // Volume is seen but stays the system's.
        assertFalse(key(ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP))
        listOf(KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_9).forEach { key(ACTION_DOWN, it); key(ACTION_UP, it) }
        assertEquals(3, log.presses.size)
        assertEquals(KeyEvent.KEYCODE_9, log.presses.first().code)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_9), log.seen.toList())

        assertTrue(key(ACTION_DOWN, KeyEvent.KEYCODE_BACK, at = 20_000L))
        assertFalse(key(ACTION_DOWN, KeyEvent.KEYCODE_BACK, at = 21_000L))
        assertTrue(key(ACTION_DOWN, KeyEvent.KEYCODE_BACK, at = 30_000L))
    }
}
