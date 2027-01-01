package com.demircantv.core

import com.demircantv.core.library.LibraryBuilder
import com.demircantv.core.m3u.M3uEntry
import com.demircantv.core.m3u.M3uParser
import com.demircantv.core.merge.ChannelNames
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.SourceMerger
import com.demircantv.core.util.Redact
import com.demircantv.core.util.Search
import com.demircantv.core.util.SourceKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MergeAndLibraryTest {

    @Test
    fun `cleans names but keeps digits and +1`() {
        assertEquals("Spor Arena", ChannelNames.displayName("TR: Spor Arena FHD"))
        assertEquals("Spor Arena", ChannelNames.displayName("|TR| Spor Arena [HD]"))
        assertEquals("Spor Arena", ChannelNames.displayName("Spor Arena ᴴᴰ"))
        assertEquals("Spor Arena 2", ChannelNames.displayName("TR: Spor Arena 2 HD"))
        assertEquals("Haber 24", ChannelNames.displayName("Haber 24 SD"))
        assertEquals("TRT 1", ChannelNames.displayName("TRT 1 HEVC"))
        assertEquals("gundem tv", ChannelNames.key("Gündem TV"))
        assertEquals("aile tv +1", ChannelNames.key("Aile TV +1 HD"))
    }

    @Test
    fun `reads quality from the name`() {
        assertEquals(Quality.FHD, ChannelNames.quality("Spor Arena FHD"))
        assertEquals(Quality.FHD, ChannelNames.quality("Spor Arena 1080p"))
        assertEquals(Quality.HD, ChannelNames.quality("Spor Arena HD"))
        assertEquals(Quality.UHD, ChannelNames.quality("Spor Arena 4K"))
        assertEquals(Quality.SD, ChannelNames.quality("Spor Arena SD"))
        assertEquals(Quality.UNKNOWN, ChannelNames.quality("Spor Arena"))
    }

    @Test
    fun `merges copies of one channel, best quality first`() {
        val channels = SourceMerger.merge(
            listOf(
                M3uEntry("Spor Arena SD", "http://h/sa-sd.ts", group = "Spor"),
                M3uEntry("TR: Spor Arena FHD", "http://h/sa-fhd.ts", group = "Spor"),
                M3uEntry("Spor Arena HD", "http://h/sa-hd.ts", group = "Spor"),
                M3uEntry("Spor Arena 2", "http://h/sa2.ts", group = "Spor"),
                M3uEntry("Aile TV", "http://h/aile.ts", mapOf("tvg-id" to "aile.tr")),
                M3uEntry("Aile TV +1", "http://h/aile1.ts", mapOf("tvg-id" to "aile.tr")),
                M3uEntry("Aile", "http://h/aile-b.ts", mapOf("tvg-id" to "aile.tr")),
            ),
        )
        assertEquals(listOf("Spor Arena", "Spor Arena 2", "Aile TV", "Aile TV +1"), channels.map { it.name })
        assertEquals(listOf("FHD", "HD", "SD"), channels[0].sources.map { it.label })
        assertEquals(2, channels[2].sources.size) // same tvg-id joins "Aile" too
        assertEquals(1, channels[3].sources.size) // +1 stays apart
        assertEquals(channels.size, channels.map { it.id }.toSet().size)
    }

    @Test
    fun `a split source stays a channel of its own`() {
        val channels = SourceMerger.merge(
            listOf(
                M3uEntry("Spor Arena HD", "http://h/a.ts"),
                M3uEntry("Spor Arena SD", "http://h/b.ts"),
            ),
            splitKeys = setOf(SourceKey.of("http://h/b.ts")),
        )
        assertEquals(2, channels.size)
        assertEquals(2, channels.map { it.id }.toSet().size)
        // Its id does not depend on where it sits in the list, and its name tells the two apart.
        val split = channels.single { it.id.startsWith(SourceMerger.SPLIT_PREFIX) }
        assertEquals(SourceMerger.SPLIT_PREFIX + SourceKey.of("http://h/b.ts"), split.id)
        assertEquals("Spor Arena SD", split.name)
        assertEquals("Spor Arena", channels.single { it !== split }.name)
    }

    @Test
    fun `builds live, films and series from one list`() {
        val playlist = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Spor",Spor Arena FHD
            http://h/live/u/p/1.ts
            #EXTINF:-1 group-title="Spor",Spor Arena HD
            http://h/live/u/p/2.ts
            #EXTINF:-1 group-title="Yabancı Filmler" tvg-logo="http://p/gt.jpg",Gece Treni (2024)
            http://h/movie/u/p/10.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Rüzgârı S01E02
            http://h/series/u/p/21.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Rüzgârı S01E01
            http://h/series/u/p/20.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Rüzgârı S02E01 Dönüş
            http://h/series/u/p/30.mkv
            """.trimIndent(),
        )
        val steps = ArrayList<String>()
        val lib = LibraryBuilder.build(playlist) { steps += it.name }
        assertEquals(listOf("CLASSIFY", "MERGE", "SERIES"), steps)
        assertEquals(1, lib.channels.size)
        assertEquals(1, lib.stats.mergedChannels)
        val movie = lib.movies.single()
        assertEquals("Gece Treni" to 2024, movie.title to movie.year)
        assertEquals("http://p/gt.jpg", movie.poster)
        val series = lib.series.single()
        assertEquals("Kuzey Rüzgârı", series.title)
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1), series.episodes.map { it.season to it.number })
        assertEquals("Dönüş", series.episodes.last().title)
        assertEquals(setOf(1, 2), series.seasons.keys)
        assertEquals(3, lib.groups.size)
    }

    @Test
    fun `keeps the same film or series from two groups`() {
        val playlist = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Filmler | Dublaj",Dune (2021)
            http://h/movie/u/p/1.mkv
            #EXTINF:-1 group-title="Filmler | Altyazılı",Dune (2021)
            http://h/movie/u/p/2.mkv
            #EXTINF:-1 group-title="Filmler | Altyazılı",Dune (2021)
            http://h/movie/u/p/2.mkv
            #EXTINF:-1 group-title="Diziler | Dublaj",Kuzey S01E01
            http://h/series/u/p/10.mkv
            #EXTINF:-1 group-title="Diziler | Altyazılı",Kuzey S01E01
            http://h/series/u/p/11.mkv
            #EXTINF:-1 group-title="Diziler | Altyazılı",Kuzey S01E02
            http://h/series/u/p/12.mkv
            """.trimIndent(),
        )
        val lib = LibraryBuilder.build(playlist)
        assertEquals(listOf("Filmler | Dublaj", "Filmler | Altyazılı"), lib.movies.map { it.group }) // the exact copy goes
        assertEquals(2, lib.series.size)
        assertEquals(listOf(1, 2), lib.series.map { it.episodes.size })
    }

    @Test
    fun `keeps countries apart and every group of a merged channel`() {
        val playlist = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Spor",DE: Eurosport 1 HD
            http://h/live/u/p/1.ts
            #EXTINF:-1 group-title="Spor",TR: Eurosport 1 HD
            http://h/live/u/p/2.ts
            #EXTINF:-1 group-title="Ulusal",TR: TRT 1 FHD
            http://h/live/u/p/3.ts
            #EXTINF:-1 group-title="Yedek",TRT 1 4K
            http://h/live/u/p/4.ts
            """.trimIndent(),
        )
        val channels = LibraryBuilder.build(playlist).channels
        assertEquals(listOf("Eurosport 1", "Eurosport 1", "TRT 1"), channels.map { it.name })
        val trt = channels.last()
        assertEquals(listOf("Ulusal", "Yedek"), trt.groups) // a copy without a country joins the one country there is
        assertEquals(2, trt.sources.size)

        fun find(q: String) = channels.filter { Search.matches(Search.words(q), it.searchText) }.map { it.name }
        assertEquals(listOf("TRT 1"), find("trt1"))
        assertEquals(listOf("TRT 1"), find("4k"))
        assertEquals(listOf("TRT 1"), find("1 trt"))
        assertEquals(listOf("Eurosport 1", "Eurosport 1"), find("eurosport"))
        assertEquals(emptyList(), find("eurosport 2"))
    }

    @Test
    fun `finds films by title and year`() {
        val lib = LibraryBuilder.build(
            M3uParser.parse(
                """
                #EXTM3U
                #EXTINF:-1 group-title="Filmler | Bilim Kurgu",Dune (2021)
                http://h/movie/u/p/1.mkv
                #EXTINF:-1 group-title="Filmler | Bilim Kurgu",Dune (1984)
                http://h/movie/u/p/2.mkv
                #EXTINF:-1 group-title="Filmler | Yerli",Şimşek Yolu (2019)
                http://h/movie/u/p/3.mkv
                """.trimIndent(),
            ),
        )
        fun find(q: String) = lib.movies.filter { Search.matches(Search.words(q), it.searchText) }.map { it.year }
        assertEquals(listOf(2021), find("dune 2021"))
        assertEquals(listOf(2021, 1984), find("DUNE"))
        assertEquals(listOf(2019), find("simsek"))
        assertEquals(listOf(2021, 1984), find("bilim kurgu"))
    }

    @Test
    fun `hides account details in addresses`() {
        assertEquals("http://h:8080/live/•••/•••/20.ts", Redact.url("http://h:8080/live/ahmet/sifre123/20.ts"))
        assertEquals("http://h:8080/•••/•••/20", Redact.url("http://h:8080/ahmet/sifre123/20"))
        assertEquals(
            "http://h/get.php?username=•••&password=•••&type=m3u",
            Redact.url("http://h/get.php?username=ahmet&password=sifre123&type=m3u"),
        )
        assertEquals("http://•••@h/list.m3u", Redact.url("http://ahmet:sifre@h/list.m3u"))
        val text = Redact.text("FHD hata: http://h/live/ahmet/sifre/1.ts yanıt yok")
        assertTrue("ahmet" !in text && "sifre" !in text, text)
    }
}
