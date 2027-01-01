package com.demircantv.core.m3u

import com.demircantv.core.epg.Catchup
import java.io.Reader

/** One playable line of an M3U list, with what the #EXTINF line said about it. */
data class M3uEntry(
    val title: String,
    val url: String,
    /** Attribute names are lower case: tvg-id, tvg-name, tvg-logo, group-title, tvg-type … */
    val attributes: Map<String, String> = emptyMap(),
    val group: String? = null,
    /** Seconds from #EXTINF; -1 (or null) for live streams. */
    val duration: Long? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
) {
    val tvgId: String? get() = attributes["tvg-id"].clean()
    val tvgName: String? get() = attributes["tvg-name"].clean()
    val logo: String? get() = attributes["tvg-logo"].clean()

    /** tvg-type or type, lower case, when the list says what the entry is. */
    val explicitType: String? get() = (attributes["tvg-type"] ?: attributes["type"]).clean()?.lowercase()
}

data class Playlist(
    val entries: List<M3uEntry>,
    /** url-tvg / x-tvg-url from the #EXTM3U header, for the EPG: comma-separated when there are several. */
    val epgUrl: String? = null,
    val lineCount: Int = 0,
    /** Lines that could not be used: an #EXTINF without an address, or text that is not an address. */
    val skippedLines: Int = 0,
)

/**
 * Reads M3U / M3U8 playlists line by line, so a 60 000-line list never sits in memory as one string.
 *
 * Understands #EXTM3U (url-tvg), #EXTINF (duration, attributes, title), #EXTGRP and the
 * #EXTVLCOPT http-user-agent / http-referrer options. Other # lines are ignored.
 */
object M3uParser {

    fun parse(text: String): Playlist = parse(text.lineSequence())

    fun parse(reader: Reader, onProgress: ((lines: Int) -> Unit)? = null): Playlist =
        reader.buffered().useLines { parse(it, onProgress) }

    fun parse(lines: Sequence<String>, onProgress: ((lines: Int) -> Unit)? = null): Playlist {
        val entries = ArrayList<M3uEntry>()
        var epgUrl: String? = null
        /** catchup="…" and the like on the #EXTM3U line: every channel's, unless its own line says. */
        var listCatchup: Map<String, String> = emptyMap()
        var lineCount = 0
        var skipped = 0

        var pending: ExtInf? = null
        /** One copy of each group name and the like: a big list repeats them thousands of times. */
        val pool = HashMap<String, String>()
        var group: String? = null
        var userAgent: String? = null
        var referrer: String? = null

        for (raw in lines) {
            lineCount++
            if (onProgress != null && lineCount % PROGRESS_EVERY == 0) onProgress(lineCount)
            var line = raw.trim()
            if (lineCount == 1) line = line.removePrefix("\uFEFF").trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val attrs = parseAttributes(line.substring(7))
                    listCatchup = listCatchup + attrs.filterKeys { it in Catchup.ATTRIBUTES }
                    // url-tvg and x-tvg-url may each name several guides: every one is kept, once.
                    val guides = listOfNotNull(attrs["url-tvg"], attrs["x-tvg-url"])
                        .flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }
                    if (guides.isNotEmpty()) epgUrl = (epgUrl?.split(',').orEmpty() + guides).distinct().joinToString(",")
                }

                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    if (pending != null) skipped++ // the previous #EXTINF never got an address
                    pending = parseExtInf(line, pool)
                }

                line.startsWith("#EXTGRP:", ignoreCase = true) -> group = line.substring(8).trim().ifEmpty { null }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val option = line.substring(11).trim()
                    val eq = option.indexOf('=')
                    if (eq > 0) {
                        val value = option.substring(eq + 1).trim().ifEmpty { null }
                        when (option.substring(0, eq).trim().lowercase()) {
                            "http-user-agent" -> userAgent = value
                            "http-referrer", "http-referer" -> referrer = value
                        }
                    }
                }

                line.startsWith("#") -> Unit // #KODIPROP, #EXT-X-…, comments

                else -> {
                    if (!looksLikeAddress(line)) {
                        skipped++
                    } else {
                        val info = pending
                        val attrs = (info?.attributes ?: emptyMap()).let { own -> if (listCatchup.isEmpty()) own else listCatchup + own }
                        val title = info?.title.clean() ?: attrs["tvg-name"].clean() ?: titleFromUrl(line)
                        entries += M3uEntry(
                            title = title,
                            url = line,
                            attributes = attrs,
                            group = attrs["group-title"].clean() ?: group,
                            duration = info?.duration,
                            userAgent = userAgent,
                            referrer = referrer,
                        )
                    }
                    pending = null
                    group = null
                    userAgent = null
                    referrer = null
                }
            }
        }
        if (pending != null) skipped++
        onProgress?.invoke(lineCount)
        return Playlist(entries, epgUrl, lineCount, skipped)
    }

    internal data class ExtInf(val duration: Long?, val attributes: Map<String, String>, val title: String)

    internal fun parseExtInf(line: String, pool: MutableMap<String, String>? = null): ExtInf {
        val body = line.substringAfter(':', "")
        val comma = indexOfUnquotedComma(body)
        val head = (if (comma >= 0) body.substring(0, comma) else body).trim()
        val title = if (comma >= 0) body.substring(comma + 1).trim() else ""
        val durationToken = head.takeWhile { !it.isWhitespace() }
        val duration = durationToken.toDoubleOrNull()?.toLong()
        val attrText = if (duration != null) head.substring(durationToken.length) else head
        return ExtInf(duration, parseAttributes(attrText, KEPT, pool), title)
    }

    private val ATTRIBUTE = Regex("""([A-Za-z0-9_:.\-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"']+))""")

    /**
     * The #EXTINF attributes the app reads, each name as one shared string. The rest (tvg-chno,
     * tvg-country, tvg-shift …) is dropped: in a list of 100 000 lines it adds up.
     */
    private val KEPT: Map<String, String> =
        (listOf("tvg-id", "tvg-name", "tvg-logo", "group-title", "tvg-type", "type") + Catchup.ATTRIBUTES).associateWith { it }

    /** Attributes whose values repeat from line to line: kept once in the pool. */
    private val POOLED = setOf("group-title", "tvg-type", "type") + Catchup.ATTRIBUTES

    /** All attributes, or with [keep] only those, named by its shared strings. */
    internal fun parseAttributes(text: String, keep: Map<String, String>? = null, pool: MutableMap<String, String>? = null): Map<String, String> {
        if (text.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (m in ATTRIBUTE.findAll(text)) {
            val name = m.groupValues[1].lowercase()
            val key = if (keep == null) name else keep[name] ?: continue
            val value = (m.groups[2]?.value ?: m.groups[3]?.value ?: m.groups[4]?.value ?: "").trim()
            result.putIfAbsent(key, if (pool != null && key in POOLED) pool.getOrPut(value) { value } else value)
        }
        return result
    }

    /** The comma that ends the attributes: the first one that is not inside quotes. */
    private fun indexOfUnquotedComma(s: String): Int {
        var quote: Char? = null
        for (i in s.indices) {
            val c = s[i]
            if (quote == null) {
                when {
                    c == '"' -> quote = '"'
                    c == '\'' && i > 0 && s[i - 1] == '=' -> quote = '\''
                    c == ',' -> return i
                }
            } else if (c == quote) {
                quote = null
            }
        }
        return -1
    }

    private fun looksLikeAddress(line: String): Boolean = line.contains("://") || line.startsWith("/")

    private fun titleFromUrl(url: String): String =
        url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').ifEmpty { url }

    private const val PROGRESS_EVERY = 5_000
}

private fun String?.clean(): String? = this?.trim()?.ifEmpty { null }
