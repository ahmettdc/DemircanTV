package com.demircantv.core.util

/**
 * Some providers (or the firewall in front of them) answer a first request with a tiny HTML page
 * instead of video: its script writes a cookie and reloads, for example
 * `<body onload='resend();'><script>function resend(){document.cookie="id=abc; max-age=1; path=/";
 * window.location.reload();}</script>`. Browsers and most IPTV apps pass it without noticing; a
 * player that does not run scripts must read the cookie itself and ask again with it.
 */
object CookieChallenge {

    private val ASSIGNMENT = Regex("""document\s*\.\s*cookie\s*=\s*""")
    private val NAME = Regex("""^[A-Za-z0-9!#$%&'*.^_`|~+-]+$""")

    /** True when the page writes cookies from a script: a challenge, solved or not. */
    fun looksLike(head: ByteArray): Boolean = ASSIGNMENT.containsMatchIn(head.decodeToString())

    /**
     * The cookies the page's script writes, as name to value. Only plain string values (and string
     * literals joined with +) can be read; a value the script computes is skipped.
     */
    fun cookies(head: ByteArray): List<Pair<String, String>> {
        val text = head.decodeToString()
        return ASSIGNMENT.findAll(text).mapNotNull { match ->
            val written = literal(text, match.range.last + 1) ?: return@mapNotNull null
            val pair = written.substringBefore(';').trim()
            val name = pair.substringBefore('=', "").trim()
            val value = pair.substringAfter('=', "").trim()
            if (NAME.matches(name) && value.isNotEmpty() && value.none { it.isWhitespace() || it == ',' || it == '"' || it == '\\' }) {
                name to value
            } else {
                null
            }
        }.distinctBy { it.first }.toList()
    }

    /** Reads `"a" + 'b'` starting at [start]. Null when the expression is not only string literals. */
    private fun literal(text: String, start: Int): String? {
        val out = StringBuilder()
        var i = start
        while (true) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) return null
            val quote = text[i]
            if (quote != '"' && quote != '\'' && quote != '`') return null
            i++
            while (i < text.length && text[i] != quote) {
                if (text[i] == '\\' && i + 1 < text.length) i++
                out.append(text[i])
                i++
            }
            if (i >= text.length) return null
            i++
            while (i < text.length && text[i].isWhitespace()) i++
            if (i < text.length && text[i] == '+') i++ else return out.toString()
        }
    }
}
