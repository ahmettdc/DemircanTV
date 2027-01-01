package com.demircantv.core

import com.demircantv.core.library.CategoryEdits
import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import com.demircantv.core.merge.SourceOrder
import com.demircantv.core.util.SourceKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CategoriesTest {

    private fun ch(id: String, vararg groups: String) =
        Channel(id, id, groups.first(), null, null, listOf(Source("http://h/$id.ts", Quality.HD, id)), groups.toList())

    private val spor1 = ch("s1", "Spor")
    private val spor2 = ch("s2", "Spor")
    private val haber = ch("h", "Haber")
    private val list = listOf(spor1, spor2, haber)

    @Test
    fun `a channel put into a new category shows in both`() {
        val edits = CategoryEdits().create("Formula 1", taken = listOf("Spor", "Haber"))!!
            .setMember(spor2, "Formula 1", true)
        val out = edits.apply(list)
        assertEquals(listOf("Spor", "Formula 1"), out[1].groups)
        assertEquals(listOf("Spor"), out[0].groups)
        assertEquals("Spor", out[1].group)
    }

    @Test
    fun `a channel can join or leave a group of the list`() {
        var edits = CategoryEdits().setMember(haber, "Spor", true).setMember(spor1, "Spor", false)
        var out = edits.apply(list)
        assertEquals(listOf("Haber", "Spor"), out[2].groups)
        assertEquals(emptyList(), out[0].groups)
        assertEquals("Spor", out[0].group) // its line still says where the list put it
        assertEquals(1 to 1, edits.editsOf("Spor"))

        // Taking it out again, and putting the other back, leaves nothing stored.
        edits = edits.setMember(out[2], "Spor", false).setMember(out[0], "Spor", true)
        assertEquals(CategoryEdits(), edits)
        out = edits.apply(list)
        assertEquals(list, out)
    }

    @Test
    fun `names are cleaned and must be new`() {
        assertNull(CategoryEdits().create("  ", taken = emptyList()))
        assertNull(CategoryEdits().create("spor", taken = listOf("Spor")))
        val edits = CategoryEdits().create("  Formula\t1  ", taken = emptyList())!!
        assertEquals(listOf("Formula 1"), edits.custom)
        assertNull(edits.create("FORMULA 1", taken = emptyList()))
    }

    @Test
    fun `renaming, moving and deleting carry the members along`() {
        var edits = CategoryEdits().create("F1", emptyList())!!.create("Belgesel", emptyList())!!
            .setMember(spor1, "F1", true)
        edits = edits.rename("F1", "Formula 1", taken = listOf("Spor"))!!
        assertEquals(listOf("Formula 1", "Belgesel"), edits.custom)
        assertEquals(setOf("Formula 1"), edits.added["s1"])
        assertNull(edits.rename("Formula 1", "Spor", taken = listOf("Spor")))
        edits = edits.move("Belgesel", -1)
        assertEquals(listOf("Belgesel", "Formula 1"), edits.custom)
        edits = edits.delete("Formula 1")
        assertEquals(listOf("Belgesel"), edits.custom)
        assertEquals(emptyMap(), edits.added)
    }

    @Test
    fun `resetting a group forgets only its hand edits`() {
        val edits = CategoryEdits().create("F1", emptyList())!!
            .setMember(haber, "Spor", true).setMember(spor1, "Spor", false).setMember(spor2, "F1", true)
            .reset("Spor")
        assertEquals(mapOf("s2" to setOf("F1")), edits.added)
        assertEquals(emptyMap(), edits.removed)
    }

    @Test
    fun `sources follow the chosen order and new ones go after`() {
        val a = Source("http://h/a", Quality.FHD, "A")
        val b = Source("http://h/b", Quality.HD, "B")
        val c = Source("http://h/c", Quality.SD, "C")
        val k = { s: Source -> SourceKey.of(s.url) }
        val keys = SourceOrder.raise(listOf(a, b, c).map(k), k(c)) // c above b
        assertEquals(listOf(a, c, b), SourceOrder.apply(listOf(a, b, c), keys))
        assertEquals(listOf(c, a, b), SourceOrder.apply(listOf(a, b, c), SourceOrder.raise(keys, k(c))))
        assertEquals(keys, SourceOrder.raise(keys, k(a))) // the first stays first
        // A key the list no longer has is passed over; a new source goes to the end.
        val d = Source("http://h/d", Quality.FHD, "D")
        assertEquals(listOf(b, a, d), SourceOrder.apply(listOf(a, b, d), listOf(SourceKey.of(b.url), "gone", SourceKey.of(a.url))))
        assertEquals(listOf(a, b), SourceOrder.apply(listOf(a, b), null))
    }
}
