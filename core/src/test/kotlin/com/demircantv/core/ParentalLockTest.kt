package com.demircantv.core

import com.demircantv.core.library.ImportStats
import com.demircantv.core.library.Library
import com.demircantv.core.library.Movie
import com.demircantv.core.library.ParentalLock
import com.demircantv.core.library.PinCode
import com.demircantv.core.library.Series
import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ParentalLockTest {

    private fun src(n: String) = Source("http://h/$n", Quality.HD, n)
    private fun ch(id: String, vararg groups: String) = Channel(id, id, groups.first(), null, null, listOf(src(id)), groups.toList())

    private val lib = Library(
        channels = listOf(ch("trt", "Ulusal"), ch("gece", "Spor", "Yetişkin"), ch("haber", "Haber")),
        movies = listOf(Movie("m1", "A", null, "Korku", null, src("m1")), Movie("m2", "B", null, "Aile", null, src("m2"))),
        series = listOf(Series("s1", "C", "Korku Dizileri", null, emptyList())),
        groups = emptyList(),
        stats = ImportStats(0, 0, 0, 0, 0, 0, 0, 0),
        epgUrl = null,
    )

    @Test
    fun `a channel in any locked category is locked`() {
        val locked = setOf("Yetişkin")
        assertTrue(ParentalLock.isLocked(lib.channels[1], locked))
        assertFalse(ParentalLock.isLocked(lib.channels[0], locked))
        assertFalse(ParentalLock.isLocked(lib.channels[1], emptySet()))
    }

    @Test
    fun `hiding takes locked channels, films and series away`() {
        val shown = ParentalLock.hide(lib, setOf("Yetişkin", "Korku", "Korku Dizileri"))
        assertEquals(listOf("trt", "haber"), shown.channels.map { it.id })
        assertEquals(listOf("m2"), shown.movies.map { it.id })
        assertEquals(emptyList(), shown.series)
        assertEquals(lib, ParentalLock.hide(lib, emptySet()))
    }

    @Test
    fun `the pin is stored salted and checked`() {
        assertTrue(PinCode.isValid("0427"))
        assertFalse(PinCode.isValid("12a4"))
        assertFalse(PinCode.isValid("123"))
        val stored = PinCode.hash("0427")
        assertFalse("0427" in stored)
        assertTrue(PinCode.matches("0427", stored))
        assertFalse(PinCode.matches("0428", stored))
        assertFalse(PinCode.matches("0427", null))
        assertNotEquals(stored, PinCode.hash("0427")) // another salt each time
    }
}
