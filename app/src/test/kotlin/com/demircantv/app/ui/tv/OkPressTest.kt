package com.demircantv.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OkPressTest {
    @Test
    fun aShortPressClicksAHeldOneHoldsOnlyWhenLetGo() {
        val p = OkPress()
        p.onDown(0)
        assertEquals(OkPress.Result.CLICK, p.onUp())
        p.onDown(0)
        p.onDown(1)
        p.onDown(2)
        // Nothing yet while it is held: the window opens on the release.
        assertEquals(OkPress.Result.HOLD, p.onUp())
        assertNull(p.onUp())
    }

    @Test
    fun anUpFromAPressThatBeganElsewhereIsNotThisRows() {
        val p = OkPress()
        assertNull(p.onUp())
        p.onDown(3) // repeats of a press that began before the focus came here
        assertNull(p.onUp())
    }
}
