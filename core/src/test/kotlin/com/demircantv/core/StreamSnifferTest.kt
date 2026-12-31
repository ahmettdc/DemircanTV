package com.demircantv.core

import com.demircantv.core.util.StreamSniffer
import com.demircantv.core.util.StreamSniffer.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StreamSnifferTest {

    private fun ts(packets: Int, skip: Int = 0) =
        ByteArray(188 * packets) { if (it % 188 == 0) 0x47 else 0x11 }.drop(skip).toByteArray()

    @Test
    fun tellsStreamsApart() {
        assertEquals(Kind.HLS, StreamSniffer.sniff("\uFEFF#EXTM3U\n#EXT-X-VERSION:3\n".toByteArray(), "application/octet-stream"))
        assertEquals(Kind.HLS, StreamSniffer.sniff("x".toByteArray(), "application/vnd.apple.mpegurl"))
        assertEquals(Kind.DASH, StreamSniffer.sniff("""<?xml version="1.0"?><MPD xmlns="urn:mpeg:dash:schema:mpd:2011">""".toByteArray(), null))
        assertEquals(Kind.MPEG_TS, StreamSniffer.sniff(ts(3), "video/mp2t"))
        assertEquals(Kind.MPEG_TS, StreamSniffer.sniff(ts(1), null))
        assertEquals(Kind.MPEG_TS, StreamSniffer.sniff(ts(6, skip = 60), null)) // stream joined mid-packet
        assertEquals(Kind.PAGE, StreamSniffer.sniff("<html><body>Forbidden</body></html>".toByteArray(), "text/html"))
        assertEquals(Kind.PAGE, StreamSniffer.sniff("""{"user_info":{"auth":0}}""".toByteArray(), "application/json"))
        assertEquals(Kind.EMPTY, StreamSniffer.sniff(ByteArray(0), "video/mp2t"))
        assertEquals(Kind.UNKNOWN, StreamSniffer.sniff(byteArrayOf(0, 0, 1, 0xBA.toByte()), "application/octet-stream"))
    }

    @Test
    fun pageSnippetIsReadableAndHidesTheAccount() {
        val page = """
            <html><head><title>Erişim engellendi</title><style>body{color:red}</style><script>var a=1;</script></head>
            <body><h1>Access&nbsp;denied</h1><p>User blocked: http://host:8080/live/alice/secret/1.ts</p></body></html>
        """.trimIndent().toByteArray()
        val s = StreamSniffer.snippet(page)!!
        assertEquals(true, s.startsWith("Erişim engellendi Access denied User blocked:"), s)
        assertEquals(false, "alice" in s || "secret" in s, s)
        assertEquals("Erişim engellendi", StreamSniffer.title(page))
        assertNull(StreamSniffer.snippet("<html><body></body></html>".toByteArray()))
        assertEquals("<html><body></body></html>", StreamSniffer.rawStart("<html>\n<body></body></html>".replace("\n", "").toByteArray()))
        assertEquals(80, StreamSniffer.snippet(("x ".repeat(100)).toByteArray())!!.length)
        assertEquals("3C 3F 78 6D", StreamSniffer.hex("<?xml".toByteArray(), 4))
    }

    @Test
    fun findsWherePagesRedirect() {
        assertEquals(
            "http://cdn.example/live/1.ts",
            StreamSniffer.redirect("""<html><head><meta http-equiv="refresh" content="0; url=http://cdn.example/live/1.ts"></head></html>""".toByteArray()),
        )
        assertEquals(
            "/blocked.html",
            StreamSniffer.redirect("""<meta content="0;URL='/blocked.html'" http-equiv="Refresh">""".toByteArray()),
        )
        assertEquals("https://x.example/a", StreamSniffer.redirect("""<script>window.location.href = "https://x.example/a";</script>""".toByteArray()))
        assertEquals("b.html", StreamSniffer.redirect("""<script>location.replace('b.html')</script>""".toByteArray()))
        assertNull(StreamSniffer.redirect("<html><body>hi</body></html>".toByteArray()))
    }
}
