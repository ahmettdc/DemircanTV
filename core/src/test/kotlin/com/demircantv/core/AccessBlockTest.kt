package com.demircantv.core

import com.demircantv.core.util.AccessBlock
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccessBlockTest {
    @Test
    fun knowsTheNoticePages() {
        assertTrue(AccessBlock.isNotice("aidiyet.esb.org.tr"))
        assertTrue(AccessBlock.isNotice("ESB.ORG.TR."))
        assertTrue(AccessBlock.isNotice("erisimengeli.btk.gov.tr"))
        assertFalse(AccessBlock.isNotice("notesb.org.tr"))
        assertFalse(AccessBlock.isNotice("cdn.example.com"))
        assertFalse(AccessBlock.isNotice(null))
    }
}
