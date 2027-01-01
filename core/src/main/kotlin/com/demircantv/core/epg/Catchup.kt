package com.demircantv.core.epg

import com.demircantv.core.util.XtreamUrls
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * How a channel plays what it aired before: the list's catchup attributes (catchup, catchup-days,
 * catchup-source, as IPTV players read them) or an Xtream panel's archive.
 */
data class Catchup(
    val mode: Mode,
    /** How far back the archive goes. */
    val days: Int,
    /** catchup-source: a whole address (default) or what goes after the stream's (append). */
    val template: String? = null,
    /** The server's time zone, for addresses that carry local times (an Xtream panel's). */
    val zone: String? = null,
) {
    enum class Mode { DEFAULT, APPEND, SHIFT, FLUSSONIC, XC }

    /** The archive still holds what started at [start]. */
    fun covers(start: Long, now: Long): Boolean = start < now && now - start <= days * DAY_MS

    /**
     * Addresses for [start, stop) of the stream at [url], best first (an Xtream panel has two
     * forms); empty when the archive does not reach back that far.
     */
    fun urls(url: String, start: Long, stop: Long, now: Long, deviceZone: ZoneId = ZoneId.systemDefault()): List<String> {
        if (!covers(start, now)) return emptyList()
        val end = maxOf(stop, start + MINUTE_MS)
        val tz = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: deviceZone
        val times = Times(start, end, now, tz)
        return when (mode) {
            Mode.DEFAULT -> listOfNotNull(template?.let { if (isWeb(it)) times.fill(it) else url + times.fill(it) })
            Mode.APPEND -> listOfNotNull(template?.let { url + times.fill(it) })
            Mode.SHIFT -> listOf(url + (if ('?' in url) "&" else "?") + "utc=${start / 1000}&lutc=${now / 1000}")
            Mode.FLUSSONIC -> listOfNotNull(flussonic(url, times))
            Mode.XC -> xc(url, times)
        }
    }

    private class Times(val start: Long, val end: Long, val now: Long, val zone: ZoneId) {
        val duration: Long get() = (end - start) / 1000

        private fun seconds(name: String): Long = when (name) {
            "utc", "start" -> start / 1000
            "utcend", "end" -> end / 1000
            "lutc", "now", "timestamp" -> now / 1000
            "duration" -> duration
            else -> (now - start) / 1000 // offset
        }

        /** Fills {utc}, ${start}, {duration:60}, {utc:Y-m-d}, {Y}{m}{d}{H}{M}{S} and the like. */
        fun fill(template: String): String {
            val named = NAMED.replace(template) { m ->
                val name = m.groupValues[1].lowercase()
                val arg = m.groupValues[2]
                when {
                    arg.isEmpty() -> seconds(name).toString()
                    name == "duration" || name == "offset" -> (seconds(name) / (arg.toLongOrNull()?.takeIf { it > 0 } ?: 1)).toString()
                    else -> format(seconds(name) * 1000, arg)
                }
            }
            return PARTS.replace(named) { m -> format(start, m.groupValues[1]) }
        }

        /** Y m d H M S in [zone], zero-padded; anything else as it is. */
        fun format(ms: Long, pattern: String): String {
            val t: ZonedDateTime = Instant.ofEpochMilli(ms).atZone(zone)
            return buildString {
                for (c in pattern) {
                    when (c) {
                        'Y' -> append(t.year)
                        'm' -> append("%02d".format(t.monthValue))
                        'd' -> append("%02d".format(t.dayOfMonth))
                        'H' -> append("%02d".format(t.hour))
                        'M' -> append("%02d".format(t.minute))
                        'S' -> append("%02d".format(t.second))
                        else -> append(c)
                    }
                }
            }
        }
    }

    private fun flussonic(url: String, t: Times): String? {
        val m = FLUSSONIC_URL.matchEntire(url) ?: return null
        val (host, path, list, kind, query) = m.destructured
        return if (kind == "mpegts") "$host/$path/timeshift_abs-${t.start / 1000}.ts$query"
        else "$host/$path/${list.ifEmpty { "index" }}-${t.start / 1000}-${t.duration}.m3u8$query"
    }

    private fun xc(url: String, t: Times): List<String> {
        val p = XtreamUrls.parse(url) ?: return emptyList()
        val minutes = (t.end - t.start + MINUTE_MS - 1) / MINUTE_MS
        val at = t.format(t.start, "Y-m-d:H-M")
        return listOf(
            "${p.base}/timeshift/${p.user}/${p.pass}/$minutes/$at/${p.id}.ts",
            "${p.base}/streaming/timeshift.php?username=${p.user}&password=${p.pass}&stream=${p.id}&start=$at&duration=$minutes",
        )
    }

    companion object {
        private const val DAY_MS = 86_400_000L
        private const val MINUTE_MS = 60_000L
        private const val DEFAULT_DAYS = 3
        /** Set by the app on an Xtream panel's channels: the server's time zone. */
        const val ZONE_ATTRIBUTE = "x-catchup-zone"
        /** The attributes a list's #EXTM3U line may give every channel. */
        val ATTRIBUTES = setOf("catchup", "catchup-type", "catchup-days", "catchup-source", "timeshift", "tvg-rec")

        private val NAMED = Regex("""\$?\{(utc|start|utcend|end|lutc|now|timestamp|duration|offset)(?::([^}]*))?\}""", RegexOption.IGNORE_CASE)
        private val PARTS = Regex("""\{([YmdHMS])\}""")
        private val FLUSSONIC_URL = Regex("""^(https?://[^/]+)/(.*)/([^/]*)(mpegts|\.m3u8)(\?.+=.+)?$""")

        private fun isWeb(s: String) = s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)

        /** From a list entry's attributes; null when the channel has no archive. */
        fun of(attributes: Map<String, String>, url: String): Catchup? {
            val type = (attributes["catchup"] ?: attributes["catchup-type"])?.trim()?.lowercase().orEmpty()
            val days = (attributes["catchup-days"] ?: attributes["timeshift"] ?: attributes["tvg-rec"])?.trim()?.toIntOrNull()
            val template = attributes["catchup-source"]?.trim()?.ifEmpty { null }
            val mode = when (type) {
                "default" -> if (template != null) Mode.DEFAULT else Mode.SHIFT
                "append" -> if (template != null) Mode.APPEND else null
                "shift", "timeshift" -> Mode.SHIFT
                "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> Mode.FLUSSONIC
                "xc" -> Mode.XC
                "" -> when {
                    days == null || days <= 0 -> null
                    template != null -> Mode.DEFAULT
                    XtreamUrls.parse(url) != null -> Mode.XC
                    else -> null
                }
                else -> null
            } ?: return null
            if (days != null && days <= 0) return null
            if (mode == Mode.XC && XtreamUrls.parse(url) == null) return null
            if (mode == Mode.FLUSSONIC && FLUSSONIC_URL.matchEntire(url) == null) return null
            return Catchup(mode, (days ?: DEFAULT_DAYS).coerceIn(1, 30), template, attributes[ZONE_ATTRIBUTE]?.ifBlank { null })
        }
    }
}
