package com.demircantv.app.data

import com.demircantv.core.util.AccessBlock
import com.demircantv.core.util.CookieChallenge
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** Keeps cookies in memory while the app runs, like a browser tab would. Never written to disk. */
class MemoryCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (cookie in cookies) {
            this.cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            this.cookies += cookie
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return cookies.filter { it.matches(url) }
    }
}

/**
 * Passes the "set a cookie and reload" pages that some providers send instead of video (see
 * [CookieChallenge]): reads the cookie the page's script would write, keeps it in [jar] and asks
 * again, the way a browser's reload would. Covers the stream, its playlists and its segments.
 */
class CookieGateInterceptor(private val jar: CookieJar) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var response = chain.proceed(request)
        repeat(MAX_TRIES) {
            // The page may come from the server a redirect led to: the cookie belongs to that host.
            val from = response.request.url
            val cookies = challengeCookies(response, from) ?: return response
            jar.saveFromResponse(from, cookies)
            response.close()
            response = chain.proceed(request)
        }
        return response
    }

    private fun challengeCookies(response: Response, url: HttpUrl): List<Cookie>? {
        if (!response.isSuccessful) return null
        val type = response.header("Content-Type")?.lowercase()
        if (type != null && "html" !in type && "text/plain" !in type) return null
        if (response.body.contentLength() > MAX_PAGE) return null
        val head = response.peekBody(PEEK).bytes()
        val until = System.currentTimeMillis() + KEEP_MS
        return CookieChallenge.cookies(head).mapNotNull { (name, value) ->
            try {
                Cookie.Builder().name(name).value(value).hostOnlyDomain(url.host).path("/").expiresAt(until).build()
            } catch (_: IllegalArgumentException) {
                null
            }
        }.ifEmpty { null }
    }

    private companion object {
        const val MAX_TRIES = 2
        const val PEEK = 4096L
        const val MAX_PAGE = 64L * 1024
        /** The page asks for a one-second cookie; keeping it a while saves a round trip per segment. */
        const val KEEP_MS = 10 * 60 * 1000L
    }
}

/** The network redirected the request to an access-block notice (see [AccessBlock]). */
class AccessBlockedException(val noticeHost: String) : IOException(AccessBlock.message(noticeHost))

/**
 * Stops at the redirect to an access-block notice instead of following it: the notice server often
 * does not answer players (the request then hangs for seconds and ends in a 504 that explains nothing).
 */
class AccessBlockInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val target = response.header("Location")?.let { request.url.resolve(it)?.host }
        if (response.isRedirect && AccessBlock.isNotice(target)) {
            response.close()
            throw AccessBlockedException(target!!)
        }
        return response
    }
}
