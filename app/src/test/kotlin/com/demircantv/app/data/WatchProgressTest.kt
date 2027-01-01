package com.demircantv.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchProgressTest {

    private val minute = 60_000L

    @Test
    fun aFilmLeftAtTheCreditsCountsAsWatched() {
        // A 2-hour film: 7% is 8.4 minutes, so 6 minutes of credits left is watched.
        assertTrue(WatchProgress(114 * minute, 120 * minute, savedAt = 1).finished)
        assertFalse(WatchProgress(110 * minute, 120 * minute, savedAt = 1).finished)
        // A short episode: at most a minute left.
        assertTrue(WatchProgress(9 * minute, 10 * minute, savedAt = 1).finished)
        assertFalse(WatchProgress(8 * minute, 10 * minute, savedAt = 1).finished)
        // No length known: never finished.
        assertFalse(WatchProgress(50 * minute, 0, savedAt = 1).finished)
    }

    @Test
    fun aWatchedOneStartsFromTheBeginning() {
        assertEquals(0L, WatchProgress(114 * minute, 120 * minute, savedAt = 1).resumeAtMs)
        assertEquals(20 * minute - 5_000L, WatchProgress(20 * minute, 45 * minute, savedAt = 1).resumeAtMs)
    }
}
