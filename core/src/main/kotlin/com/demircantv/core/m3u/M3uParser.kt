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
    /** url-tvg / x-tvg-url from the #EXTM3U header, for the EPG (3. aşama). */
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
                    if (epgUrl == null) {
                        epgUrl = (attrs["url-tvg"] ?: attrs["x-tvg-url"])
                            ?.split(',')?.firstOrNull()?.trim()?.ifEmpty { null }
                    }
                }

                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    if (pending != null) skipped++ // the previous #EXTINF never got an address
                    pending = parseExtInf(line)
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

    internal fun parseExtInf(line: String): ExtInf {
        val body = line.substringAfter(':', "")
        val comma = indexOfUnquotedComma(body)
        val head = (if (comma >= 0) body.substring(0, comma) else body).trim()
        val title = if (comma >= 0) body.substring(comma + 1).trim() else ""
        val durationToken = head.takeWhile { !it.isWhitespace() }
        val duration = durationToken.toDoubleOrNull()?.toLong()
        val attrText = if (duration != null) head.substring(durationToken.length) else head
        return ExtInf(duration, parseAttributes(attrText), title)
    }

    private val ATTRIBUTE = Regex("""([A-Za-z0-9_:.\-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"']+))""")

    internal fun parseAttributes(text: String): Map<String, String> {
        if (text.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (m in ATTRIBUTE.findAll(text)) {
            val key = m.groupValues[1].lowercase()
            val value = m.groups[2]?.value ?: m.groups[3]?.value ?: m.groups[4]?.value ?: ""
            result.putIfAbsent(key, value.trim())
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
