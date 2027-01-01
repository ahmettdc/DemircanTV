package com.demircantv.core

import com.demircantv.core.util.PasswordBox
import com.demircantv.core.util.SubtitleShift
import com.demircantv.core.util.SubtitleText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class BackupCryptoTest {
    @Test
    fun aSealedTextOpensOnlyWithItsPassword() {
        val plain = """[{"name":"Ev","source":"http://example.invalid/get.php?username=u&password=p"}]"""
        val sealed = PasswordBox.seal(plain, "gizli123".toCharArray(), iterations = 2_000)
        assertNotEquals(plain, sealed)
        assertEquals(false, sealed.contains("example"))
        assertEquals(plain, PasswordBox.open(sealed, "gizli123".toCharArray()))
        assertNull(PasswordBox.open(sealed, "gizli124".toCharArray()))
        // The same text sealed twice differs (fresh salt and IV).
        assertNotEquals(sealed, PasswordBox.seal(plain, "gizli123".toCharArray(), iterations = 2_000))
        assertFailsWith<IllegalArgumentException> { PasswordBox.open("not sealed", "x".toCharArray()) }
    }

    @Test
    fun subtitlesMoveEitherWayAndStopAtZero() {
        val srt = "1\n00:00:01,500 --> 00:00:03,000\nSaat 00:00:05,000 dedi\n"
        assertEquals("1\n00:00:02,000 --> 00:00:03,500\nSaat 00:00:05,000 dedi\n", SubtitleShift.shift(srt, SubtitleText.Format.SRT, 500))
        assertEquals("1\n00:00:00,000 --> 00:00:01,000\nSaat 00:00:05,000 dedi\n", SubtitleShift.shift(srt, SubtitleText.Format.SRT, -2_000))

        val vtt = "WEBVTT\n\n01:02.250 --> 01:04.000\nMerhaba"
        assertEquals("WEBVTT\n\n00:01:01.250 --> 00:01:03.000\nMerhaba", SubtitleShift.shift(vtt, SubtitleText.Format.VTT, -1_000))

        val ssa = "[Events]\nDialogue: 0,0:00:01.50,0:00:03.00,Default,,0,0,0,,Selam"
        assertEquals("[Events]\nDialogue: 0,0:00:02.00,0:00:03.50,Default,,0,0,0,,Selam", SubtitleShift.shift(ssa, SubtitleText.Format.SSA, 500))
    }
}
