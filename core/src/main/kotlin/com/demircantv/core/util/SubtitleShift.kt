package com.demircantv.core.util

/**
 * Moves every cue of a subtitle file by [offsetMs] (positive: later), for a side file that runs
 * ahead of or behind the picture. A cue pushed before the start begins at zero.
 */
object SubtitleShift {
    private val SRT = Regex("""(\d{1,2}):(\d{2}):(\d{2}),(\d{1,3})""")
    private val VTT = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})\.(\d{1,3})""")
    private val SSA = Regex("""^(Dialogue:\s*[^,]*,)(\d+):(\d{2}):(\d{2})\.(\d{2}),(\d+):(\d{2}):(\d{2})\.(\d{2}),""", RegexOption.MULTILINE)

    fun canShift(format: SubtitleText.Format): Boolean = format != SubtitleText.Format.TTML

    fun shift(text: String, format: SubtitleText.Format, offsetMs: Long): String {
        if (offsetMs == 0L) return text
        return when (format) {
            SubtitleText.Format.SRT -> timingLines(text) { line -> SRT.replace(line) { m -> srt(ms(m, 1, 2, 3, 4) + offsetMs) } }
            SubtitleText.Format.VTT -> timingLines(text) { line -> VTT.replace(line) { m -> vtt(ms(m, 1, 2, 3, 4) + offsetMs) } }
            SubtitleText.Format.SSA -> SSA.replace(text) { m ->
                val start = ssaMs(m, 2) + offsetMs
                val end = ssaMs(m, 6) + offsetMs
                "${m.groupValues[1]}${ssa(start)},${ssa(end)},"
            }
            SubtitleText.Format.TTML -> text
        }
    }

    /** Only the "00:00:01,000 --> 00:00:03,000" lines: cue text may hold times of its own. */
    private fun timingLines(text: String, change: (String) -> String): String =
        text.lines().joinToString("\n") { if ("-->" in it) change(it) else it }

    private fun ms(m: MatchResult, h: Int, mi: Int, s: Int, f: Int): Long {
        val hours = m.groupValues[h].toLongOrNull() ?: 0
        val frac = m.groupValues[f].padEnd(3, '0').take(3).toLong()
        return ((hours * 60 + m.groupValues[mi].toLong()) * 60 + m.groupValues[s].toLong()) * 1000 + frac
    }

    private fun ssaMs(m: MatchResult, at: Int): Long {
        val g = m.groupValues
        return ((g[at].toLong() * 60 + g[at + 1].toLong()) * 60 + g[at + 2].toLong()) * 1000 + g[at + 3].toLong() * 10
    }

    private fun parts(total: Long): List<Long> {
        val t = total.coerceAtLeast(0)
        return listOf(t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000)
    }

    private fun srt(total: Long): String = parts(total).let { (h, m, s, f) -> "%02d:%02d:%02d,%03d".format(h, m, s, f) }
    private fun vtt(total: Long): String = parts(total).let { (h, m, s, f) -> "%02d:%02d:%02d.%03d".format(h, m, s, f) }
    private fun ssa(total: Long): String = parts(total).let { (h, m, s, f) -> "%d:%02d:%02d.%02d".format(h, m, s, f / 10) }
}
