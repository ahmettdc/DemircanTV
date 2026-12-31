package com.demircantv.core

import com.demircantv.core.util.SourceKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class SourceKeyTest {
    @Test
    fun sameAddressSameKeyWithoutTheLogin() {
        val url = "http://panel.example.invalid:8080/live/alice/s3cret/101.ts"
        val key = SourceKey.of(url)
        assertEquals(16, key.length)
        assertEquals(key, SourceKey.of(" $url "))
        assertNotEquals(key, SourceKey.of(url.replace("101", "102")))
        assertFalse("alice" in key || "s3cret" in key)
    }
}
