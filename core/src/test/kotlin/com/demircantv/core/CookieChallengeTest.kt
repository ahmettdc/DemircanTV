package com.demircantv.core

import com.demircantv.core.util.CookieChallenge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CookieChallengeTest {

    private fun page(script: String) =
        "<html><body onload='resend();'><script>\nfunction resend() {\n$script\nwindow.location.reload();\n}\n</script></body></html>"
            .encodeToByteArray()

    @Test
    fun readsThePlainCookie() {
        val head = page("""document.cookie="gate-id=4f0a9c21e7b35d68; max-age=1; path=/";""")
        assertTrue(CookieChallenge.looksLike(head))
        assertEquals(listOf("gate-id" to "4f0a9c21e7b35d68"), CookieChallenge.cookies(head))
    }

    @Test
    fun readsJoinedLiteralsAndSeveralCookies() {
        val head = page(
            """document.cookie = 'a' + "=" + '1x2' + "; path=/";
               document.cookie = "b=2; max-age=1";""",
        )
        assertEquals(listOf("a" to "1x2", "b" to "2"), CookieChallenge.cookies(head))
    }

    @Test
    fun skipsComputedValues() {
        val head = page("""document.cookie = "t=" + toHex(slowAES.decrypt(c, 2, a, b)) + "; path=/";""")
        assertTrue(CookieChallenge.looksLike(head))
        assertEquals(emptyList(), CookieChallenge.cookies(head))
    }

    @Test
    fun ignoresOrdinaryPagesAndStreams() {
        assertFalse(CookieChallenge.looksLike("<html><title>Hata</title></html>".encodeToByteArray()))
        assertEquals(emptyList(), CookieChallenge.cookies("#EXTM3U\n#EXT-X-VERSION:3".encodeToByteArray()))
        assertEquals(emptyList(), CookieChallenge.cookies(ByteArray(188) { 0x47 }))
    }
}
