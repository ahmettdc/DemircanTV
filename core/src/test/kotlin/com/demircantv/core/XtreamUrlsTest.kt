package com.demircantv.core

import com.demircantv.core.util.StreamSniffer.Kind
import com.demircantv.core.util.XtreamUrls
import kotlin.test.Test
import kotlin.test.assertEquals

class XtreamUrlsTest {

    @Test
    fun shortAndTsFormsGetHls() {
        assertEquals(
            listOf("http://host.example:8080/live/u/p/333.m3u8" to Kind.HLS),
            XtreamUrls.alternates("http://host.example:8080/u/p/333"),
        )
        assertEquals(
            listOf("http://h:80/live/u/p/7.m3u8" to Kind.HLS),
            XtreamUrls.alternates("http://h:80/live/u/p/7.ts"),
        )
        assertEquals(
            listOf("http://h/live/u/p/7.ts" to Kind.MPEG_TS),
            XtreamUrls.alternates("http://h/live/u/p/7.m3u8"),
        )
    }

    @Test
    fun splitsTheAddress() {
        assertEquals(XtreamUrls.Parts("http://h.example:8080", "u", "p", "333"), XtreamUrls.parse("http://h.example:8080/u/p/333"))
        assertEquals(XtreamUrls.Parts("https://h", "u", "p", "7"), XtreamUrls.parse("https://h/live/u/p/7.ts"))
    }

    @Test
    fun hidesTheAccountInText() {
        val url = "http://h.example:8080/alice99/s3cret/333042"
        assertEquals(listOf("alice99", "s3cret"), XtreamUrls.secrets(url))
        assertEquals("Hoş geldin •••, şifre ••• geçersiz", XtreamUrls.mask("Hoş geldin alice99, şifre s3cret geçersiz", url))
        assertEquals(listOf("alice99", "s3cret"), XtreamUrls.secrets("http://h/get.php?username=alice99&password=s3cret&type=m3u"))
        assertEquals(listOf("alice99", "s3cret"), XtreamUrls.secrets("http://h/movie/alice99/s3cret/5.mkv"))
    }

    @Test
    fun leavesOtherAddressesAlone() {
        assertEquals(emptyList(), XtreamUrls.alternates("http://h/movie/u/p/7.mkv"))
        assertEquals(emptyList(), XtreamUrls.alternates("http://h/hls/channel/index.m3u8"))
        assertEquals(emptyList(), XtreamUrls.alternates("http://h/u/p/7?token=1"))
    }

    @Test
    fun findsThePanelAccountOfAListFromItsAddresses() {
        assertEquals(XtreamUrls.Account("http://h.invalid:8080", "u", "p"), XtreamUrls.account("http://h.invalid:8080/live/u/p/42.ts"))
        assertEquals(XtreamUrls.Account("http://h.invalid:8080", "u", "p"), XtreamUrls.account("http://h.invalid:8080/u/p/42"))
        assertEquals(XtreamUrls.Account("https://h.invalid", "a b", "p@ss"), XtreamUrls.account("https://h.invalid/movie/a%20b/p%40ss/7.mkv"))
        assertEquals(null, XtreamUrls.account("http://cdn.invalid/hls/trt1/1234.ts"))
        assertEquals(null, XtreamUrls.account("http://cdn.invalid/trt1/index.m3u8"))
        val main = XtreamUrls.mainAccount(
            sequenceOf(
                "http://h.invalid/live/u/p/1.ts",
                "http://cdn.invalid/trt1/index.m3u8",
                "http://h.invalid/live/u/p/2.ts",
                "http://other.invalid/live/x/y/3.ts",
            ),
        )
        assertEquals(XtreamUrls.Account("http://h.invalid", "u", "p"), main)
        assertEquals(null, XtreamUrls.mainAccount(sequenceOf("http://cdn.invalid/trt1/index.m3u8")))
    }
}
