package com.demircantv.core

import com.demircantv.core.epg.EpgMatcher
import com.demircantv.core.epg.Guide
import com.demircantv.core.epg.Programme
import com.demircantv.core.epg.XmltvTime
import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpgTest {

    @Test
    fun readsXmltvTimes() {
        assertEquals(1_798_822_800_000L, XmltvTime.parse("20270101200000 +0300")) // 17:00 UTC
        assertEquals(1_798_822_800_000L, XmltvTime.parse("20270101170000"))
        assertEquals(1_798_822_800_000L, XmltvTime.parse("202701011700 Z"))
        assertEquals(1_798_822_800_000L, XmltvTime.parse("20270101123000-04:30"))
        assertNull(XmltvTime.parse("yarın"))
        assertNull(XmltvTime.parse(null))
    }

    @Test
    fun findsWhatIsOnAndWhatComesNext() {
        val a = Programme(1_000, 2_000, "Haberler")
        val b = Programme(2_000, 3_000, "Maç")
        val c = Programme(3_500, 4_000, "Film")
        val guide = Guide.of(mapOf("x" to listOf(c, b, a, Programme(2_000, 2_500, "Tekrar"), Programme(5_000, 5_000, "Boş"))))
        assertEquals(listOf(a, b, c), guide.programmes("x"))
        assertEquals(a, guide.now("x", 1_500))
        assertEquals(b, guide.next("x", 1_500))
        assertNull(guide.now("x", 3_200)) // a gap
        assertEquals(c, guide.next("x", 3_200))
        assertEquals(listOf(a, b), guide.between("x", 1_999, 3_500))
        assertEquals(Programme(4_600, 5_100, "Film"), guide.shifted(1_100).now("x", 4_700))
        assertNull(guide.now("y", 1_500))

        val trimmed = Guide.of(mapOf("x" to listOf(Programme(0, 3_000, "Uzun"), Programme(2_000, 4_000, "Sonraki"))))
        assertEquals(2_000, trimmed.programmes("x").first().stop)
    }

    @Test
    fun matchesByTvgIdBeforeName() {
        fun ch(id: String, name: String, tvg: String? = null) =
            Channel(id, name, "Ulusal", null, tvg, listOf(Source("http://h/$id", Quality.HD, name)))
        val matcher = EpgMatcher(
            listOf(
                ch("ch:trt1.tr", "TRT 1", "TRT1.tr"),
                ch("ch:trt1.tr+1", "TRT 1 +1", "trt1.tr"),
                ch("ch:atv", "ATV"),
                ch("ch:show", "Show TV", "show.tr"),
            ),
        )
        matcher.plan(
            listOf("trt1.tr" to listOf("TRT 1"), "atv.tr" to listOf("TR: ATV HD"), "showtv" to listOf("Show TV"), "show.tr" to listOf("Show")),
        )
        assertEquals(
            listOf(EpgMatcher.Target("ch:trt1.tr"), EpgMatcher.Target("ch:trt1.tr+1", 3_600_000)),
            matcher.targets("trt1.tr"),
        )
        assertEquals(listOf(EpgMatcher.Target("ch:atv")), matcher.targets("atv.tr"))
        // Show TV keeps its own tvg-id's schedule (listed later in the file), not the name match.
        assertEquals(listOf(EpgMatcher.Target("ch:show")), matcher.targets("show.tr"))
        assertTrue(matcher.targets("showtv").isEmpty())
        assertTrue(matcher.targets("bilinmeyen").isEmpty())
        assertEquals(listOf(EpgMatcher.Target("ch:kanal")), EpgMatcher(listOf(ch("ch:kanal", "Kanal D"))).targets("KANALD"))
    }
}
