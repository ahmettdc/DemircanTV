package com.demircantv.app.ui.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.demircantv.app.ui.RemoteKeys

/**
 * One OK press on a TV row or poster: short, a click; held down, the hold, which comes when the key
 * is let go, not while it is still down, so the release does not land on the window it opened
 * (and close it). An up whose down was not seen here (the press began in a window that just
 * closed) is not this row's.
 */
internal class OkPress {
    enum class Result { CLICK, HOLD }

    private var down = false
    private var held = false

    /** Down events (with their repeat count) and up events; returns what the press did, once, on the up. */
    fun onDown(repeat: Int) {
        if (repeat == 0) {
            down = true
            held = false
        } else if (down) {
            held = true
        }
    }

    fun onUp(): Result? {
        if (!down) return null
        down = false
        return if (held) Result.HOLD else Result.CLICK
    }
}

/** OK on a TV row or poster (see [OkPress]). The row's own long-press timer never sees the key. */
@Composable
internal fun Modifier.okPress(onClick: () -> Unit, onHold: () -> Unit): Modifier {
    val press = remember { OkPress() }
    return onPreviewKeyEvent { e ->
        if (!RemoteKeys.isOk(e.nativeKeyEvent.keyCode)) return@onPreviewKeyEvent false
        when (e.type) {
            KeyEventType.KeyDown -> {
                press.onDown(e.nativeKeyEvent.repeatCount)
                true
            }
            KeyEventType.KeyUp -> when (press.onUp()) {
                OkPress.Result.CLICK -> true.also { onClick() }
                OkPress.Result.HOLD -> true.also { onHold() }
                null -> false
            }
            else -> false
        }
    }
}
