package com.demircantv.core

import com.demircantv.core.display.FrameRateMatch
import com.demircantv.core.display.ScreenMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FrameRateMatchTest {
    private val uhd60 = ScreenMode(1, 3840, 2160, 60f)
    private val uhd50 = ScreenMode(2, 3840, 2160, 50f)
    private val uhd24 = ScreenMode(3, 3840, 2160, 23.976f)
    private val uhd25 = ScreenMode(4, 3840, 2160, 25f)
    private val fhd50 = ScreenMode(5, 1920, 1080, 50f)
    private val all = listOf(uhd60, uhd50, uhd24, uhd25, fhd50)

    @Test
    fun fitsWholeMultiples() {
        assertTrue(FrameRateMatch.fits(50f, 25f))
        assertTrue(FrameRateMatch.fits(24f, 23.976f))
        assertTrue(FrameRateMatch.fits(60f, 29.97f))
        assertFalse(FrameRateMatch.fits(60f, 25f))
        assertFalse(FrameRateMatch.fits(24f, 25f))
        assertFalse(FrameRateMatch.fits(60f, 0f))
    }

    @Test
    fun picksTheSameResolutionAtFiftyOrMore() {
        assertEquals(uhd50, FrameRateMatch.pick(all, uhd60, 25f)) // 50 over 25: the menus stay smooth
        assertEquals(uhd50, FrameRateMatch.pick(all, uhd60, 50f))
        assertEquals(uhd24, FrameRateMatch.pick(all, uhd60, 23.976f)) // nothing at 47+ fits 24: 24 itself
        assertEquals(uhd60, FrameRateMatch.pick(all, uhd50, 30f))
        // Already a fit, or unknown: stay.
        assertNull(FrameRateMatch.pick(all, uhd60, 60f))
        assertNull(FrameRateMatch.pick(all, uhd60, 0f))
    }

    @Test
    fun thePhilipsTvWithOneModeStays() {
        val only = listOf(uhd60)
        assertNull(FrameRateMatch.pick(only, uhd60, 25f))
        assertEquals("60 Hz · 25 fps: ekran başka mod sunmuyor", FrameRateMatch.describe(only, uhd60, 25f))
        assertEquals("60 Hz · 30 fps: uyuyor", FrameRateMatch.describe(only, uhd60, 30f))
        assertEquals("60 Hz · 25 fps: geçiliyor", FrameRateMatch.describe(all, uhd60, 25f))
        assertEquals("60 Hz", FrameRateMatch.describe(only, uhd60, 0f))
    }
}
