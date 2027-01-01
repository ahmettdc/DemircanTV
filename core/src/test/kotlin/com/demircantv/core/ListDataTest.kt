package com.demircantv.core

import com.demircantv.core.epg.EpgMatcher
import com.demircantv.core.m3u.M3uEntry
import com.demircantv.core.m3u.M3uParser
import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import com.demircantv.core.merge.SourceMerger
import com.demircantv.core.util.PasswordBox
import com.demircantv.core.util.SourceKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Reading lists and guides: what the review found missing. */
class ListDataTest {

    @Test
    fun everyGuideAddressOfTheHeaderIsKeptOnce() {
        val list = M3uParser.parse(
            "#EXTM3U url-tvg=\"http://a.invalid/1.xml, http://b.invalid/2.xml.gz\" x-tvg-url=\"http://b.invalid/2.xml.gz,http://c.invalid/3.xml\"\n" +
                "#EXTINF:-1,Kanal\nhttp://h.invalid/1.ts",
        )
        assertEquals("http://a.invalid/1.xml,http://b.invalid/2.xml.gz,http://c.invalid/3.xml", list.epgUrl)
        assertEquals("http://x.invalid/g.xml", M3uParser.parse("#EXTM3U x-tvg-url=\"http://x.invalid/g.xml\"\n").epgUrl)
        assertNull(M3uParser.parse("#EXTM3U url-tvg=\"\"\n#EXTINF:-1,Kanal\nhttp://h.invalid/1.ts").epgUrl)
    }

    @Test
    fun onlyTheAttributesTheAppReadsAreKeptAndRepeatedValuesAreShared() {
        val list = M3uParser.parse(
            "#EXTM3U catchup=\"shift\"\n" +
                "#EXTINF:-1 tvg-id=\"a\" tvg-chno=\"7\" tvg-country=\"TR\" tvg-logo=\"http://l.invalid/a.png\" group-title=\"Ulusal\" catchup-days=\"3\",A\nhttp://h.invalid/a.ts\n" +
                "#EXTINF:-1 TVG-ID=\"b\" group-title=\"Ulusal\" tvg-type=\"live\",B\nhttp://h.invalid/b.ts",
        )
        val (a, b) = list.entries
        assertEquals(setOf("catchup", "tvg-id", "tvg-logo", "group-title", "catchup-days"), a.attributes.keys)
        assertEquals("b", b.tvgId) // names are still read in any case
        assertEquals("live", b.explicitType)
        assertSame(a.group, b.group) // one copy of the group name
        assertSame(a.attributes.keys.first { it == "group-title" }, b.attributes.keys.first { it == "group-title" })
    }

    @Test
    fun aChannelNamedOnlyWithSymbolsGetsAHashNotItsAddress() {
        val url = "http://h.invalid:8080/ali/sifre/42"
        val channel = SourceMerger.merge(listOf(M3uEntry("***", url))).single()
        assertEquals("ch:u:" + SourceKey.of(url), channel.id)
        assertFalse("sifre" in channel.id)
    }

    @Test
    fun aGuideChannelListedAfterTheProgrammesBeganStillMatchesByName() {
        val channels = listOf(Channel("ch:atv", "ATV", "Ulusal", null, null, listOf(Source("http://h.invalid/1", Quality.HD, "ATV"))))
        val matcher = EpgMatcher(channels)
        matcher.plan(emptyList())
        assertTrue(matcher.targets("x-atv").isEmpty()) // a programme before its <channel>: no name yet
        matcher.add("x-atv", listOf("ATV HD"))
        assertEquals(listOf(EpgMatcher.Target("ch:atv")), matcher.targets("x-atv"))
        // A channel already fed by one guide channel is not given a second one by name.
        matcher.add("y-atv", listOf("ATV"))
        assertTrue(matcher.targets("y-atv").isEmpty())
    }

    @Test
    fun aNewBackupNeedsTenCharactersButOldOnesStillOpen() {
        assertEquals(10, PasswordBox.MIN_PASSWORD)
        val old = PasswordBox.seal("eski", "alti66".toCharArray(), iterations = 2_000) // made when six were enough
        assertEquals("eski", PasswordBox.open(old, "alti66".toCharArray()))
    }
}
