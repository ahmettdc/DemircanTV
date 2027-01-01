package com.demircantv.core.util

/**
 * Hides user names, passwords and tokens in addresses before they reach a log, an error message
 * or "Kaydı paylaş". Playlist addresses often carry the provider account in plain text.
 */
object Redact {

    private const val MASK = "•••"

    /** http://user:pass@host/… */
    private val USER_INFO = Regex("""(?<=://)[^/@\s]+@""")

    /**
     * ?username=…&password=…&token=…: every parameter whose name speaks of a user, a password
     * (pass, passwd, pwd, pw), a token, a key, an auth or a signature, and the short u= and p=.
     */
    private val QUERY_SECRET = Regex("""(?i)([?&](?:[^=&#\s]*(?:user|pass|pw|token|key|auth|sig)[^=&#\s]*|u|p)=)[^&#\s]*""")

    /** Xtream style: /live/USER/PASS/123.ts, /movie/USER/PASS/9.mkv, /series/…, /timeshift/… */
    private val XTREAM_PATH = Regex("""(?i)(/(?:live|movie|series|timeshift)/)[^/\s?#]+/[^/\s?#]+/""")

    /** Xtream live without /live/: http://host:port/USER/PASS/123 or …/123.ts */
    private val XTREAM_SHORT = Regex("""(://[^/\s]+/)[^/\s?#]+/[^/\s?#]+/(\d+(?:\.\w{1,5})?)(?=$|[?#\s])""")

    private val URL = Regex("""[A-Za-z][A-Za-z0-9+.\-]*://\S+""")

    fun url(url: String): String = url
        .replace(USER_INFO, "$MASK@")
        .replace(QUERY_SECRET, "$1$MASK")
        .replace(XTREAM_PATH, "$1$MASK/$MASK/")
        .replace(XTREAM_SHORT, "$1$MASK/$MASK/$2")

    /** Redacts every address found inside a longer text. */
    fun text(text: String): String = URL.replace(text) { url(it.value) }
}
