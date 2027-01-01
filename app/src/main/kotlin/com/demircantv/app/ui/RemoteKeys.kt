package com.demircantv.app.ui

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent

/** The device is a TV: Android's own answer, not the screen's size. */
fun isTelevision(context: Context): Boolean =
    context.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION

/** What a remote's key does in the full-screen player. */
sealed interface PlayerKey {
    data object ShowControls : PlayerKey
    data object HideControls : PlayerKey
    data object TogglePause : PlayerKey
    data object Play : PlayerKey
    data object Pause : PlayerKey
    /** Films: stops where it is (the place is kept) and goes back. Live: pauses. */
    data object Stop : PlayerKey
    data class Zap(val delta: Int) : PlayerKey
    data class Seek(val deltaMs: Long) : PlayerKey
}

/** What the player shows when a key comes. */
data class PlayerKeyState(
    val live: Boolean,
    val controlsShown: Boolean,
    /** A film or episode that can seek, with a picture. */
    val canSeek: Boolean,
    /** The channel drawer, the gesture help or the error card has the arrows, OK and Back for itself. */
    val overlay: Boolean = false,
    /** The screen lock: no key does anything. */
    val locked: Boolean = false,
)

/**
 * The one table of the remote's keys (docs/tv-asamasi.md). Philips 2021–22 remote, Android TV 11;
 * other remotes' PLAY_PAUSE and ENTER count too. Keys the app does not take (Home, volume, mute,
 * power, SOURCES, the app keys) return null and go on to the system.
 */
object RemoteKeys {
    const val SKIP_MS = 10_000L
    /** Held down, ◀▶ skip this much once the key has repeated [FAST_AFTER] times. */
    const val FAST_SKIP_MS = 30_000L
    const val FAST_AFTER = 8
    const val FAR_SKIP_MS = 60_000L

    private val OK = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)

    fun isOk(keyCode: Int) = keyCode in OK

    /** The system's keys: seen by the key test, never kept from the system. */
    fun isSystem(keyCode: Int) = keyCode in setOf(
        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_MUTE, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_WAKEUP,
        KeyEvent.KEYCODE_TV_POWER, KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_APP_SWITCH,
    )

    /** ◀▶ held down skip further. */
    fun skipFor(repeat: Int): Long = if (repeat >= FAST_AFTER) FAST_SKIP_MS else SKIP_MS

    /** The full-screen player's answer to a key press (its down event; [repeat] counts the repeats while held). */
    fun player(keyCode: Int, s: PlayerKeyState, repeat: Int = 0): PlayerKey? {
        if (s.locked) return null
        // Keys that do the same on any screen of the player.
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> return PlayerKey.TogglePause
            KeyEvent.KEYCODE_MEDIA_PLAY -> return PlayerKey.Play
            KeyEvent.KEYCODE_MEDIA_PAUSE -> return PlayerKey.Pause
            KeyEvent.KEYCODE_MEDIA_STOP -> return PlayerKey.Stop
            KeyEvent.KEYCODE_CHANNEL_UP -> return if (s.live) PlayerKey.Zap(1) else null
            KeyEvent.KEYCODE_CHANNEL_DOWN -> return if (s.live) PlayerKey.Zap(-1) else null
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> return if (s.canSeek) PlayerKey.Seek(FAR_SKIP_MS) else null
            KeyEvent.KEYCODE_MEDIA_REWIND -> return if (s.canSeek) PlayerKey.Seek(-FAR_SKIP_MS) else null
        }
        if (s.overlay) return null
        if (keyCode == KeyEvent.KEYCODE_BACK) return if (s.controlsShown) PlayerKey.HideControls else null
        // The controls are open: the arrows go from button to button and OK presses the one in focus
        // (play/pause first), as on any TV.
        if (s.controlsShown) return null
        return when {
            isOk(keyCode) -> if (repeat > 0) null else PlayerKey.ShowControls
            // ▲ is the next channel, as CH+ (the TV's own habit).
            keyCode == KeyEvent.KEYCODE_DPAD_UP -> if (s.live) PlayerKey.Zap(1) else null
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> if (s.live) PlayerKey.Zap(-1) else null
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> if (s.canSeek) PlayerKey.Seek(-skipFor(repeat)) else null
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> if (s.canSeek) PlayerKey.Seek(skipFor(repeat)) else null
            else -> null
        }
    }

    /** A key's name on the Philips remote, where it has one the user would know; otherwise Android's. */
    fun label(keyCode: Int): String = LABELS[keyCode] ?: KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")

    private val LABELS = mapOf(
        KeyEvent.KEYCODE_DPAD_UP to "▲",
        KeyEvent.KEYCODE_DPAD_DOWN to "▼",
        KeyEvent.KEYCODE_DPAD_LEFT to "◀",
        KeyEvent.KEYCODE_DPAD_RIGHT to "▶",
        KeyEvent.KEYCODE_DPAD_CENTER to "OK",
        KeyEvent.KEYCODE_ENTER to "OK (ENTER)",
        KeyEvent.KEYCODE_BACK to "Geri",
        KeyEvent.KEYCODE_CHANNEL_UP to "CH +",
        KeyEvent.KEYCODE_CHANNEL_DOWN to "CH −",
        KeyEvent.KEYCODE_PROG_RED to "Kırmızı",
        KeyEvent.KEYCODE_PROG_GREEN to "Yeşil",
        KeyEvent.KEYCODE_PROG_YELLOW to "Sarı",
        KeyEvent.KEYCODE_PROG_BLUE to "Mavi",
        KeyEvent.KEYCODE_MEDIA_PLAY to "▶ Oynat",
        KeyEvent.KEYCODE_MEDIA_PAUSE to "‖ Duraklat",
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to "▶‖",
        KeyEvent.KEYCODE_MEDIA_STOP to "■ Durdur",
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD to "▶▶",
        KeyEvent.KEYCODE_MEDIA_REWIND to "◀◀",
        KeyEvent.KEYCODE_INFO to "INFO",
        KeyEvent.KEYCODE_GUIDE to "TV GUIDE",
        KeyEvent.KEYCODE_MENU to "MENU",
        KeyEvent.KEYCODE_CAPTIONS to "SUBTITLE",
        KeyEvent.KEYCODE_TV_TELETEXT to "TEXT",
        KeyEvent.KEYCODE_SEARCH to "Arama",
    ) + (0..9).associate { KeyEvent.KEYCODE_0 + it to "$it" }
}

/**
 * Hands the activity's key events to the screen that listens: the last one to [listen] gets them.
 * A press whose down event was taken has its up event taken too, so Back's release never reaches
 * the back handler after the screen already used the press.
 */
class RemoteKeyDispatch {
    private val listeners = ArrayList<(KeyEvent) -> Boolean>()
    private val taken = HashSet<Int>()

    /** Returns the call that stops listening. */
    fun listen(listener: (KeyEvent) -> Boolean): () -> Unit {
        listeners += listener
        return { listeners.remove(listener) }
    }

    /** True when a screen used the event. */
    fun dispatch(event: KeyEvent): Boolean {
        val code = event.keyCode
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                val used = listeners.lastOrNull()?.invoke(event) == true
                if (used) taken += code else if (event.repeatCount == 0) taken -= code
                used
            }
            KeyEvent.ACTION_UP -> {
                listeners.lastOrNull()?.invoke(event)
                taken.remove(code)
            }
            else -> false
        }
    }
}
