package com.demircantv.core.util

/**
 * Looks at the first bytes a stream address sends back. Used when the player cannot read a stream,
 * to tell "this is HLS or DASH after all" from "the provider sent a page instead of video".
 */
object StreamSniffer {

    enum class Kind { HLS, DASH, MPEG_TS, PAGE, EMPTY, UNKNOWN }

    private const val TS_SYNC: Byte = 0x47
    private const val TS_PACKET = 188

    fun sniff(head: ByteArray, contentType: String?): Kind {
        if (head.isEmpty()) return Kind.EMPTY
        val type = contentType?.lowercase().orEmpty()
        val text = head.decodeToString(0, minOf(head.size, 1024)).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return when {
            text.startsWith("#EXTM3U") || "mpegurl" in type -> Kind.HLS
            "<MPD" in text || "dash+xml" in type -> Kind.DASH
            isTransportStream(head) -> Kind.MPEG_TS
            text.startsWith("<") || text.startsWith("{") || type.startsWith("text/") || "json" in type || "html" in type -> Kind.PAGE
            else -> Kind.UNKNOWN
        }
    }

    /** MPEG-TS: a 0x47 sync byte every 188 bytes, possibly not at the very first byte. */
    private fun isTransportStream(head: ByteArray): Boolean {
        if (head.size <= TS_PACKET) return head[0] == TS_SYNC
        for (start in 0 until TS_PACKET) {
            if (head[start] != TS_SYNC) continue
            var p = start + TS_PACKET
            var seen = 0
            while (p < head.size && head[p] == TS_SYNC && seen < 4) {
                p += TS_PACKET
                seen++
            }
            if (seen > 0 && (p >= head.size || seen == 4)) return true
        }
        return false
    }

    private val SCRIPT = Regex("""(?is)<(script|style)\b[^>]*>.*?</\1\s*>""")
    private val TITLE = Regex("""(?is)<title[^>]*>(.*?)</title>""")
    private val TAG = Regex("""<[^>]*>""")
    private val ENTITY = Regex("""&(nbsp|#160);""")
    private val SPACE = Regex("""\s+""")
    private val META = Regex("""(?is)<meta\b[^>]*>""")
    private val META_URL = Regex("""(?i)url\s*=\s*['"]?([^'">\s;]+)""")
    private val SCRIPT_LOCATION = Regex(
        """(?i)location(?:\.href)?\s*=\s*['"]([^'"]+)['"]|location\.(?:replace|assign)\(\s*['"]([^'"]+)['"]""",
    )

    /** The readable start of a page the provider sent, with any address or account removed. */
    fun snippet(head: ByteArray, max: Int = 80): String? =
        clean(head.decodeToString().replace(SCRIPT, " ").replace(TAG, " "), max)

    /** The page's title, if it has one. */
    fun title(head: ByteArray, max: Int = 80): String? =
        TITLE.find(head.decodeToString())?.groupValues?.get(1)?.let { clean(it.replace(TAG, " "), max) }

    /** The first characters as they are, tags included: for pages with no readable text. */
    fun rawStart(head: ByteArray, max: Int = 60): String? = clean(head.decodeToString(), max)

    /** The first bytes in hex, e.g. "3C 3F 78 6D". */
    fun hex(head: ByteArray, count: Int = 8): String =
        head.take(count).joinToString(" ") { (it.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0') }

    /** Where an HTML page sends the browser (meta refresh or a script), as written in the page. */
    fun redirect(head: ByteArray): String? {
        val text = head.decodeToString()
        META.findAll(text).forEach { tag ->
            if ("refresh" in tag.value.lowercase()) META_URL.find(tag.value)?.let { return it.groupValues[1] }
        }
        return SCRIPT_LOCATION.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
    }

    private fun clean(text: String, max: Int): String? {
        val s = text.replace(ENTITY, " ").replace(SPACE, " ").filter { !it.isISOControl() && it != '\uFFFD' }.trim()
        if (s.isEmpty()) return null
        val safe = Redact.text(s)
        return if (safe.length > max) safe.take(max - 1).trimEnd() + "…" else safe
    }
}
