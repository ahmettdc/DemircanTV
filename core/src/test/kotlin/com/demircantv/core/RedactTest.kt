package com.demircantv.core

import com.demircantv.core.util.Redact
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RedactTest {

    @Test
    fun everyParameterThatNamesALoginAKeyOrASignatureIsHidden() {
        val url = "http://h.invalid/x.php?Username=ali&PASSWD=s1&pwd=s2&pw=s3&access_token=s4&apikey=s5" +
            "&Auth=s6&signature=s7&userid=s8&u=s9&p=s10&id=5&type=m3u_plus&output=ts"
        val safe = Redact.url(url)
        assertEquals(
            "http://h.invalid/x.php?Username=•••&PASSWD=•••&pwd=•••&pw=•••&access_token=•••&apikey=•••" +
                "&Auth=•••&signature=•••&userid=•••&u=•••&p=•••&id=5&type=m3u_plus&output=ts",
            safe,
        )
        assertFalse(Regex("""\bs\d+\b""").containsMatchIn(safe))
    }

    @Test
    fun theOldCasesStillWork() {
        assertEquals("http://h/get.php?username=•••&password=•••&type=m3u", Redact.url("http://h/get.php?username=ahmet&password=sifre123&type=m3u"))
        assertEquals("http://h/a.m3u8?token=•••#x", Redact.url("http://h/a.m3u8?token=abc#x"))
        assertEquals("hata: http://h/x?key=••• yok", Redact.text("hata: http://h/x?key=k1 yok"))
    }
}
