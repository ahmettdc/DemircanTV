package com.demircantv.core

import com.demircantv.core.epg.Catchup
import com.demircantv.core.m3u.M3uParser
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatchupTest {

    private val istanbul = ZoneId.of("Europe/Istanbul")
    /** 2027-01-01 20:00 and 21:30 in Türkiye; now is 23:00. */
    private val start = 1_798_822_800_000L
    private val stop = start + 90 * 60_000L
    private val now = start + 3 * 60 * 60_000L

    @Test
    fun anXtreamArchiveHasTwoAddresses() {
        val c = Catchup.of(mapOf("catchup" to "xc", "catchup-days" to "2"), "http://h.invalid:8080/live/u/p/42.m3u8")!!
        assertEquals(Catchup(Catchup.Mode.XC, 2), c)
        assertEquals(
            listOf(
                "http://h.invalid:8080/timeshift/u/p/90/2027-01-01:20-00/42.ts",
                "http://h.invalid:8080/streaming/timeshift.php?username=u&password=p&stream=42&start=2027-01-01:20-00&duration=90",
            ),
            c.urls("http://h.invalid:8080/live/u/p/42.m3u8", start, stop, now, istanbul),
        )
        // The panel's own clock, when it says.
        val utc = c.copy(zone = "UTC").urls("http://h.invalid:8080/live/u/p/42.ts", start, stop, now, istanbul)
        assertTrue(utc.first().contains("/2027-01-01:17-00/"))
        // Older than the archive: nothing.
        assertTrue(c.urls("http://h.invalid:8080/live/u/p/42.ts", start, stop, start + 3 * 86_400_000L, istanbul).isEmpty())
        // Days alone on an Xtream address mean the same.
        assertEquals(Catchup.Mode.XC, Catchup.of(mapOf("tvg-rec" to "3"), "http://h.invalid/u/p/42")?.mode)
    }

    @Test
    fun templatesShiftAndFlussonic() {
        val def = Catchup.of(
            mapOf("catchup" to "default", "catchup-source" to "http://a.invalid/arc/{Y}/{m}/{d}/{H}-{M}.ts?s={utc}&e=\${end}&d={duration:60}&o={offset:1}&t={utc:YmdHMS}"),
            "http://a.invalid/live.ts",
        )!!
        assertEquals(
            listOf("http://a.invalid/arc/2027/01/01/20-00.ts?s=1798822800&e=1798828200&d=90&o=10800&t=20270101200000"),
            def.urls("http://a.invalid/live.ts", start, stop, now, istanbul),
        )
        val append = Catchup.of(mapOf("catchup" to "append", "catchup-source" to "?utc={utc}&lutc={lutc}"), "http://a.invalid/live.m3u8")!!
        assertEquals(listOf("http://a.invalid/live.m3u8?utc=1798822800&lutc=1798833600"), append.urls("http://a.invalid/live.m3u8", start, stop, now, istanbul))
        val shift = Catchup.of(mapOf("catchup" to "shift"), "http://a.invalid/live.m3u8?token=1")!!
        assertEquals(listOf("http://a.invalid/live.m3u8?token=1&utc=1798822800&lutc=1798833600"), shift.urls("http://a.invalid/live.m3u8?token=1", start, stop, now, istanbul))

        val hls = Catchup.of(mapOf("catchup" to "flussonic"), "http://f.invalid/trt1/index.m3u8?token=x")!!
        assertEquals(listOf("http://f.invalid/trt1/index-1798822800-5400.m3u8?token=x"), hls.urls("http://f.invalid/trt1/index.m3u8?token=x", start, stop, now, istanbul))
        val ts = Catchup.of(mapOf("catchup" to "fs"), "http://f.invalid/trt1/mpegts")!!
        assertEquals(listOf("http://f.invalid/trt1/timeshift_abs-1798822800.ts"), ts.urls("http://f.invalid/trt1/mpegts", start, stop, now, istanbul))

        assertNull(Catchup.of(mapOf("catchup" to "xc"), "http://a.invalid/live.ts")) // not an Xtream address
        assertNull(Catchup.of(mapOf("catchup" to "append"), "http://a.invalid/live.ts")) // nothing to append
        assertNull(Catchup.of(mapOf("catchup-days" to "0", "catchup" to "shift"), "http://a.invalid/live.ts"))
        assertNull(Catchup.of(emptyMap(), "http://h.invalid/live/u/p/1.ts"))
    }

    @Test
    fun theListHeaderGivesEveryChannelItsArchive() {
        val list = M3uParser.parse(
            """
            #EXTM3U catchup="shift" catchup-days="5"
            #EXTINF:-1,Birinci
            http://a.invalid/1.m3u8
            #EXTINF:-1 catchup="xc" catchup-days="1",İkinci
            http://h.invalid/live/u/p/2.ts
            """.trimIndent().lineSequence(),
        )
        assertEquals(Catchup(Catchup.Mode.SHIFT, 5), Catchup.of(list.entries[0].attributes, list.entries[0].url))
        assertEquals(Catchup(Catchup.Mode.XC, 1), Catchup.of(list.entries[1].attributes, list.entries[1].url))
    }
}
