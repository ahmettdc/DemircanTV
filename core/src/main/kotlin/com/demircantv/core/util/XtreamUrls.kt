package com.demircantv.core.util

import com.demircantv.core.util.StreamSniffer.Kind

/**
 * Xtream Codes panels give live channels in a short form, `http://host:port/user/pass/123`, when the
 * list is asked for without an output type. Many panels only serve video at the full form,
 * `/live/user/pass/123.ts` or `.m3u8`, which is what dedicated IPTV apps use.
 */
object XtreamUrls {

    private val SHORT = Regex("""^(https?://[^/?#]+)/([^/?#]+)/([^/?#]+)/(\d+)(?:\.(?:ts|m3u8))?$""", RegexOption.IGNORE_CASE)
    private val LIVE = Regex("""^(https?://[^/?#]+)/live/([^/?#]+)/([^/?#]+)/(\d+)(?:\.(?:ts|m3u8))?$""", RegexOption.IGNORE_CASE)

    private val ACCOUNT_PATH = Regex("""^https?://[^/?#]+/(?:(?:live|movie|series|timeshift)/)?([^/?#]+)/([^/?#]+)/[^/?#]+$""", RegexOption.IGNORE_CASE)
    private val ACCOUNT_QUERY = Regex("""(?i)[?&](?:username|password|user|pass)=([^&#]+)""")

    /**
     * The account name and password inside an address, so they can be hidden in anything shown on
     * screen (a provider's page may repeat them as plain words, which [Redact] cannot recognise).
     */
    fun secrets(url: String): List<String> {
        val path = ACCOUNT_PATH.matchEntire(url.substringBefore('?'))?.groupValues?.drop(1).orEmpty()
        val query = ACCOUNT_QUERY.findAll(url).map { it.groupValues[1] }.toList()
        return (path + query).filter { it.length >= 3 }.distinct().sortedByDescending { it.length }
    }

    /** Replaces the account name and password of [url] in [text]. */
    fun mask(text: String, url: String): String =
        secrets(url).fold(text) { acc, secret -> acc.replace(secret, "•••") }

    /** A panel account: base is scheme://host[:port]; name and password as the panel knows them. */
    data class Account(val base: String, val user: String, val pass: String)

    private val ANY_STREAM = Regex("""^(https?://[^/?#]+)/(?:(live|movie|series)/)?([^/?#]+)/([^/?#]+)/(\d+)(?:\.[a-z0-9]{2,4})?$""", RegexOption.IGNORE_CASE)
    /** First path parts that are folders of a stream server, not an account name. */
    private val NOT_A_NAME = setOf("live", "movie", "series", "timeshift", "hls", "play", "stream", "streaming", "channel", "channels")

    /** The panel account a channel, film or episode address plays from (…/live/name/password/123.ts and the like). */
    fun account(url: String): Account? {
        val m = ANY_STREAM.matchEntire(url.substringBefore('?')) ?: return null
        val (base, kind, user, pass) = m.destructured
        if (kind.isEmpty() && user.lowercase() in NOT_A_NAME) return null
        return Account(base, decode(user), decode(pass))
    }

    /** The account most of [urls] play from, as in a list a panel wrote; null when none does. */
    fun mainAccount(urls: Sequence<String>): Account? =
        urls.mapNotNull(::account).groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    private fun decode(part: String): String =
        if ('%' !in part) part else runCatching { java.net.URLDecoder.decode(part.replace("+", "%2B"), "UTF-8") }.getOrDefault(part)

    /** A live channel address split up. base is scheme://host[:port]. */
    data class Parts(val base: String, val user: String, val pass: String, val id: String)

    fun parse(url: String): Parts? {
        val m = LIVE.matchEntire(url) ?: SHORT.matchEntire(url)?.takeIf { it.groupValues[2].lowercase() != "live" } ?: return null
        val (base, user, pass, id) = m.destructured
        return Parts(base, user, pass, id)
    }

    /**
     * Other addresses for the same live channel, with their stream type. Empty for anything else.
     * On stock panels the short form and /live/…/id.ts are the same stream, so only HLS is offered
     * for those, and TS for the HLS address.
     */
    fun alternates(url: String): List<Pair<String, Kind>> {
        val p = parse(url) ?: return emptyList()
        val hls = "${p.base}/live/${p.user}/${p.pass}/${p.id}.m3u8"
        return if (url == hls) listOf("${p.base}/live/${p.user}/${p.pass}/${p.id}.ts" to Kind.MPEG_TS)
        else listOf(hls to Kind.HLS)
    }
}
