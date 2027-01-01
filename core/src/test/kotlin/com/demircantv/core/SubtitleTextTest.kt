package com.demircantv.core

import com.demircantv.core.util.SubtitleText
import com.demircantv.core.util.SubtitleText.Format
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SubtitleTextTest {
    private val srt = "1\n00:00:01,000 --> 00:00:02,500\nŞişli'de ığdırlı Ömer çağırdı\n"

    @Test
    fun aStreamsMisreadTurkishIsRepaired() {
        assertEquals("Sağ ol dostum.", SubtitleText.repairTurkish("Sað ol dostum."))
        assertEquals("Var ya, bizim için planladığım şeylere inanamayacaksın.", SubtitleText.repairTurkish("Var ya, bizim için planladýðým þeylere inanamayacaksýn."))
        assertEquals("İŞĞ çöü", SubtitleText.repairTurkish("ÝÞÐ çöü"))
        assertEquals(emptyList(), SubtitleText.turkishRepairs("Doğru yazılmış şey"))
        assertEquals(listOf(2 to 'ğ'), SubtitleText.turkishRepairs("Saðlam"))
    }

    @Test
    fun turkishWindowsFileBecomesReadable() {
        val prepared = SubtitleText.prepare(srt.toByteArray(Charset.forName("windows-1254")), "Bolum 3.srt")
        assertEquals(srt, prepared.text)
        assertEquals(Format.SRT, prepared.format)
        assertEquals("windows-1254", prepared.charset)
    }

    @Test
    fun utf8WithOrWithoutBomIsKept() {
        assertEquals(srt, SubtitleText.prepare(srt.toByteArray(), "a.srt").text)
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + srt.toByteArray()
        assertEquals(srt, SubtitleText.prepare(bom).text)
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + srt.toByteArray(Charsets.UTF_16LE)
        assertEquals(srt, SubtitleText.prepare(utf16).text)
    }

    @Test
    fun knowsTheFormats() {
        assertEquals(Format.VTT, SubtitleText.prepare("WEBVTT\n\n00:01.000 --> 00:02.000\nMerhaba\n".toByteArray()).format)
        assertEquals(Format.SSA, SubtitleText.prepare("[Script Info]\nTitle: x\n".toByteArray(), "x.ass").format)
        assertEquals(Format.TTML, SubtitleText.prepare("<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\"></tt>".toByteArray()).format)
        // WebVTT cues without the header still play: the header is added.
        val bare = SubtitleText.prepare("1\n00:00:01.000 --> 00:00:02.000\nMerhaba\n".toByteArray(), "x.vtt")
        assertEquals(Format.VTT, bare.format)
        assertTrue(bare.text.startsWith("WEBVTT\n\n"))
    }

    @Test
    fun saysWhatItCannotRead() {
        val micro = assertFailsWith<SubtitleText.UnsupportedSubtitleException> { SubtitleText.prepare("{10}{50}Merhaba\n".toByteArray(), "x.sub") }
        assertTrue("MicroDVD" in micro.message!!)
        assertFailsWith<SubtitleText.UnsupportedSubtitleException> { SubtitleText.prepare("rastgele bir metin".toByteArray()) }
    }
}
