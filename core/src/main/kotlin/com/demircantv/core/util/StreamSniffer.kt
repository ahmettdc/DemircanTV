package com.demircantv.core.util

/**
 * Looks at the first bytes a stream address sends back. Used when the player cannot read a stream,
 * to tell "this is HLS after all" from "the provider sent a page instead of video".
 */
object StreamSniffer {

    enum class Kind { HLS, MPEG_TS, PAGE, EMPTY, UNKNOWN }

    private const val TS_SYNC: Byte = 0x47
    private const val TS_PACKET = 188

    fun sniff(head: ByteArray, contentType: String?): Kind {
        if (head.isEmpty()) return Kind.EMPTY
        val type = contentType?.lowercase().orEmpty()
        val text = head.decodeToString(0, minOf(head.size, 512)).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return when {
            text.startsWith("#EXTM3U") || "mpegurl" in type -> Kind.HLS
            head[0] == TS_SYNC && (head.size <= TS_PACKET || head[TS_PACKET] == TS_SYNC) -> Kind.MPEG_TS
            text.startsWith("<") || text.startsWith("{") || type.startsWith("text/") || "json" in type || "html" in type -> Kind.PAGE
            else -> Kind.UNKNOWN
        }
    }

    private val SCRIPT = Regex("""(?is)<(script|style)\b[^>]*>.*?</\1\s*>""")
    private val TAG = Regex("""<[^>]*>""")
    private val ENTITY = Regex("""&(nbsp|#160);""")
    private val SPACE = Regex("""\s+""")

    /** The readable start of a page the provider sent, with any address or account removed. */
    fun snippet(head: ByteArray, max: Int = 80): String? {
        val text = head.decodeToString()
            .replace(SCRIPT, " ")
            .replace(TAG, " ")
            .replace(ENTITY, " ")
            .replace(SPACE, " ")
            .filter { !it.isISOControl() && it != '\uFFFD' }
            .trim()
        if (text.isEmpty()) return null
        val clean = Redact.text(text)
        return if (clean.length > max) clean.take(max - 1).trimEnd() + "…" else clean
    }
}
