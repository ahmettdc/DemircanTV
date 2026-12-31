package com.demircantv.core

import com.demircantv.core.m3u.M3uParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class M3uParserTest {

    @Test
    fun `reads header, attributes, title and address`() {
        val list = M3uParser.parse(
            """
            #EXTM3U url-tvg="http://epg.example/guide.xml.gz"
            #EXTINF:-1 tvg-id="spor.tr" tvg-name="Spor Arena" tvg-logo="http://logo/sa.png" group-title="Spor",Spor Arena FHD
            http://example.com/live/sa.ts
            """.trimIndent(),
        )
        assertEquals("http://epg.example/guide.xml.gz", list.epgUrl)
        val e = list.entries.single()
        assertEquals("Spor Arena FHD", e.title)
        assertEquals("http://example.com/live/sa.ts", e.url)
        assertEquals("spor.tr", e.tvgId)
        assertEquals("http://logo/sa.png", e.logo)
        assertEquals("Spor", e.group)
        assertEquals(-1L, e.duration)
    }

    @Test
    fun `comma inside a quoted attribute does not end the attributes`() {
        val e = M3uParser.parse(
            "#EXTM3U\n#EXTINF:-1 tvg-name=\"Haber, Gündem\" group-title=\"Haber\",Haber Merkezi\nhttp://h/1.ts",
        ).entries.single()
        assertEquals("Haber Merkezi", e.title)
        assertEquals("Haber, Gündem", e.tvgName)
    }

    @Test
    fun `handles BOM, CRLF, EXTGRP and VLC options`() {
        val text = "\uFEFF#EXTM3U\r\n" +
            "#EXTINF:0,Film Bir\r\n" +
            "#EXTGRP:Yerli Filmler\r\n" +
            "#EXTVLCOPT:http-user-agent=Oynatici/1.0\r\n" +
            "#EXTVLCOPT:http-referrer=http://ref.example/\r\n" +
            "http://h/movie/1.mp4\r\n"
        val e = M3uParser.parse(text).entries.single()
        assertEquals("Film Bir", e.title)
        assertEquals("Yerli Filmler", e.group)
        assertEquals("Oynatici/1.0", e.userAgent)
        assertEquals("http://ref.example/", e.referrer)
    }

    @Test
    fun `counts broken lines and keeps going`() {
        val list = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1,Adressiz kanal
            #EXTINF:-1,Kanal A
            http://h/a.ts
            bu bir adres değil
            #EXTINF:-1,Kanal B
            http://h/b.ts
            #EXTINF:-1,Sonda kalan
            """.trimIndent(),
        )
        assertEquals(listOf("Kanal A", "Kanal B"), list.entries.map { it.title })
        assertEquals(3, list.skippedLines)
    }

    @Test
    fun `address without EXTINF gets a title from the address`() {
        val e = M3uParser.parse("#EXTM3U\nhttp://h/kanallar/haber24.m3u8?x=1").entries.single()
        assertEquals("haber24", e.title)
        assertNull(e.group)
    }

    @Test
    fun `reports progress while reading`() {
        val lines = buildString {
            append("#EXTM3U\n")
            repeat(6_000) { append("#EXTINF:-1,K$it\nhttp://h/$it.ts\n") }
        }
        val seen = ArrayList<Int>()
        val list = M3uParser.parse(lines.reader()) { seen += it }
        assertEquals(6_000, list.entries.size)
        assertEquals(12_001, seen.last())
        assertEquals(listOf(5_000, 10_000, 12_001), seen)
    }
}
