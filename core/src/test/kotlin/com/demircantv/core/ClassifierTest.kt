package com.demircantv.core

import com.demircantv.core.classify.ContentClassifier
import com.demircantv.core.classify.ContentType
import com.demircantv.core.classify.EpisodeParser
import com.demircantv.core.classify.GroupOverride
import com.demircantv.core.classify.Reason
import com.demircantv.core.m3u.M3uEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClassifierTest {

    private fun entry(title: String, url: String, group: String? = null, type: String? = null) =
        M3uEntry(title, url, if (type != null) mapOf("tvg-type" to type) else emptyMap(), group)

    @Test
    fun `rules apply in order`() {
        val cases = listOf(
            entry("Gece Treni", "http://h/x/1.ts", type = "movie") to (ContentType.MOVIE to Reason.TAG),
            entry("Gece Treni", "http://h/movie/u/p/1.mkv") to (ContentType.MOVIE to Reason.URL_PATH),
            entry("Kuzey Rüzgârı", "http://h/series/u/p/9.mkv") to (ContentType.SERIES to Reason.URL_PATH),
            entry("Spor Arena", "http://h/live/u/p/20.ts") to (ContentType.LIVE to Reason.URL_PATH),
            entry("Kuzey Rüzgârı S02E05", "http://h/v/9.mkv") to (ContentType.SERIES to Reason.EPISODE_NAME),
            entry("Sinema TV", "http://h/s/sinema.m3u8", group = "Sinema") to (ContentType.LIVE to Reason.EXTENSION),
            entry("Mavi Saat (2025)", "http://h/v/ms.mp4") to (ContentType.MOVIE to Reason.EXTENSION),
        )
        for ((e, expected) in cases) {
            val d = ContentClassifier.ownDecision(e)!!
            assertEquals(expected, d.type to d.reason, e.title)
        }
    }

    @Test
    fun `undecided entries follow an 80 percent group vote, otherwise live`() {
        val group = (1..8).map { entry("Film $it", "http://h/v/$it.mp4", group = "Filmler") } +
            entry("Film uzantısız", "http://h/v/stream?id=9", group = "Filmler")
        val lonely = entry("Bilinmeyen", "http://h/stream?id=1", group = "Karışık")
        val decisions = ContentClassifier.classify(group + lonely)
        assertEquals(ContentType.MOVIE to Reason.GROUP_VOTE, decisions[8]!!.let { it.type to it.reason })
        assertEquals(ContentType.LIVE to Reason.DEFAULT, decisions[9]!!.let { it.type to it.reason })
    }

    @Test
    fun `user choice for a group beats every rule`() {
        val list = listOf(
            entry("Belgesel 1", "http://h/live/u/p/1.ts", group = "Belgesel Dizileri"),
            entry("Radyo 1", "http://h/r/1.mp3", group = "Radyo"),
        )
        val d = ContentClassifier.classify(
            list,
            mapOf("Belgesel Dizileri" to GroupOverride.SERIES, "Radyo" to GroupOverride.HIDDEN),
        )
        assertEquals(ContentType.SERIES to Reason.USER, d[0]!!.let { it.type to it.reason })
        assertNull(d[1])
    }

    @Test
    fun `episode codes in several spellings`() {
        fun p(s: String) = EpisodeParser.parse(s)!!.let { Triple(it.seriesTitle, it.season, it.episode) }
        assertEquals(Triple("Kuzey Rüzgârı", 2, 5), p("Kuzey Rüzgârı S02E05"))
        assertEquals(Triple("Kuzey Rüzgârı", 2, 5), p("Kuzey Rüzgârı - S2 E5"))
        assertEquals(Triple("Kuzey Rüzgârı", 1, 12), p("Kuzey Rüzgârı S01.EP12"))
        assertEquals(Triple("Liman", 3, 7), p("Liman 3x07"))
        assertEquals(Triple("Yalı", 1, 5), p("Yalı 1. Sezon 5. Bölüm"))
        assertEquals(Triple("Yalı", 2, 10), p("Yalı Sezon 2 Bölüm 10"))
        assertEquals("Liman", EpisodeParser.parse("Kuzey Rüzgârı S02E05 Liman")!!.episodeTitle)
    }

    @Test
    fun `things that are not episode codes`() {
        assertNull(EpisodeParser.parse("4x4 Arazi Macerası"))
        assertNull(EpisodeParser.parse("Spor Arena 1920x1080"))
        assertNull(EpisodeParser.parse("Haber 24"))
    }
}
