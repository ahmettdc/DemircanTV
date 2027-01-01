package com.demircantv.app.ui

import com.demircantv.app.data.WatchProgress
import com.demircantv.core.library.Episode
import com.demircantv.core.library.Library
import com.demircantv.core.library.Movie
import com.demircantv.core.library.Series
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueWatchingTest {
    private fun source(n: String) = Source("http://h/$n", Quality.HD, n)
    private val film = Movie("m1", "Kara Şövalye", 2008, "Filmler", null, source("m1"))
    private val done = Movie("m2", "Kış Uykusu", 2014, "Filmler", null, source("m2"))
    private val kg = Series(
        "s1", "Kuzey Güney", "Diziler", null,
        listOf(Episode("e1", 1, 1, "B1", source("e1")), Episode("e2", 1, 2, "B2", source("e2"))),
    )
    private val xtream = Series("s2", "Uzak Dizi", "Diziler", null, emptyList(), xtreamId = "77")
    private val lib = Library.EMPTY.copy(movies = listOf(film, done), series = listOf(kg, xtream))
    private val minute = 60_000L

    @Test
    fun partWayFilmsAndTheNextEpisodeComeLastWatchedFirst() {
        val progress = mapOf(
            "m1" to WatchProgress(30 * minute, 150 * minute, savedAt = 1),
            "m2" to WatchProgress(149 * minute, 150 * minute, savedAt = 2), // watched to the end: not listed
            "e1" to WatchProgress(44 * minute, 45 * minute, savedAt = 3, seriesId = "s1", season = 1, number = 1),
            "x9" to WatchProgress(10 * minute, 40 * minute, savedAt = 4, seriesId = "s2", season = 3, number = 7),
        )
        val items = ContinueWatching.items(lib, progress, emptySet())
        assertEquals(listOf("Uzak Dizi", "Kuzey Güney", "Kara Şövalye"), items.map { it.title })
        // An Xtream series not opened yet: named from what was saved, the episode found on opening.
        assertEquals("S3 B7 · 30 dk kaldı", items[0].subtitle)
        assertNull(items[0].episode)
        assertEquals("x9", items[0].episodeId)
        // A finished episode: the next one, not begun.
        assertEquals("Sıradaki: S1 B2", items[1].subtitle)
        assertEquals("e2", items[1].episode?.id)
        assertNull(items[1].fraction)
        assertEquals("2 sa kaldı", items[2].subtitle)
        assertEquals(0.2f, items[2].fraction!!, 0.001f)
    }

    @Test
    fun aSeriesShowsOnceAndATakenOffRowStaysOffUntilWatchedAgain() {
        val old = WatchProgress(5 * minute, 45 * minute, savedAt = 1) // saved before series ids were kept
        val newer = WatchProgress(20 * minute, 45 * minute, savedAt = 2, seriesId = "s1", season = 1, number = 2)
        val progress = mapOf("e1" to old, "e2" to newer, "m1" to WatchProgress(30 * minute, 150 * minute, savedAt = 3))
        val items = ContinueWatching.items(lib, progress, emptySet())
        assertEquals(listOf("Kara Şövalye", "Kuzey Güney"), items.map { it.title })
        assertEquals("S1 B2 · 25 dk kaldı", items[1].subtitle)

        val gone = ContinueWatching.items(lib, progress, setOf(items[0].key))
        assertEquals(listOf("Kuzey Güney"), gone.map { it.title })
        val again = progress + ("m1" to WatchProgress(31 * minute, 150 * minute, savedAt = 4))
        assertEquals(listOf("Kara Şövalye", "Kuzey Güney"), ContinueWatching.items(lib, again, setOf(items[0].key)).map { it.title })
    }
}
