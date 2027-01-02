package com.demircantv.core.display

import kotlin.math.abs
import kotlin.math.roundToInt

/** One of the screen's modes, as Android's Display.Mode gives it. */
data class ScreenMode(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

/**
 * Which screen mode shows a video of [fps] frames a second without judder: the same resolution,
 * a refresh rate that is a whole multiple of the frame rate (25 → 50, 23.976 → 24, 30 → 60).
 * Among those, the lowest at 47 Hz or more (the menus stay smooth), else the highest there is.
 */
object FrameRateMatch {
    /** 24 against 23.976 is a fit; 25 against 24 is not. */
    private const val TOLERANCE = 0.01f

    fun fits(refreshRate: Float, fps: Float): Boolean {
        if (fps <= 0f || refreshRate <= 0f) return false
        val ratio = refreshRate / fps
        val n = ratio.roundToInt()
        return n >= 1 && abs(ratio - n) <= TOLERANCE * n
    }

    /** The mode to switch to, or null to stay (already a fit, nothing fits, or the rate is unknown). */
    fun pick(modes: List<ScreenMode>, current: ScreenMode, fps: Float): ScreenMode? {
        if (fps <= 0f || fits(current.refreshRate, fps)) return null
        val candidates = modes.filter { it.width == current.width && it.height == current.height && fits(it.refreshRate, fps) }
        val best = candidates.filter { it.refreshRate >= 47f }.minByOrNull { it.refreshRate } ?: candidates.maxByOrNull { it.refreshRate }
        return best?.takeIf { it.id != current.id }
    }

    /** What the player's details say about it: "60 Hz · 25 fps: ekran uymuyor". */
    fun describe(modes: List<ScreenMode>, current: ScreenMode, fps: Float): String {
        val hz = "${current.refreshRate.roundToInt()} Hz"
        if (fps <= 0f) return hz
        val rate = if (abs(fps - fps.roundToInt()) < 0.01f) "${fps.roundToInt()} fps" else "%.3f fps".format(java.util.Locale.ROOT, fps)
        return when {
            fits(current.refreshRate, fps) -> "$hz · $rate: uyuyor"
            pick(modes, current, fps) != null -> "$hz · $rate: geçiliyor"
            else -> "$hz · $rate: ekran başka mod sunmuyor"
        }
    }
}
