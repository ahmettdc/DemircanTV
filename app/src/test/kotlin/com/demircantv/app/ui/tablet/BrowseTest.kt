package com.demircantv.app.ui.tablet

import com.demircantv.core.util.Search
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseTest {

    @Test
    fun dropsTheStartMostGroupsShare() {
        val names = listOf("Filmler | Aksiyon", "Filmler | Dram", "Filmler | Komedi", "Yerli Filmler")
        assertEquals(
            mapOf("Filmler | Aksiyon" to "Aksiyon", "Filmler | Dram" to "Dram", "Filmler | Komedi" to "Komedi", "Yerli Filmler" to "Yerli Filmler"),
            shortNames(names),
        )
        // Too few share it: names stay whole.
        val mixed = listOf("TR | Ulusal", "Spor", "Haber", "Belgesel")
        assertEquals(mixed.associateWith { it }, shortNames(mixed))
    }

    private data class Item(val name: String, val group: String)

    @Test
    fun aSearchInAGroupAlsoListsTheOtherGroups() {
        val items = listOf(Item("NTV", "Haber"), Item("TRT 1", "Ulusal"), Item("TRT Haber", "Haber"))
        val text = { i: Item -> Search.text(listOf(i.name)) }
        val inHaber = { i: Item -> i.group == "Haber" }

        val all = filterItems(items, "", groupChosen = true, inGroup = inHaber, text = text)
        assertEquals(listOf("NTV", "TRT Haber"), all.inGroup.map { it.name })
        assertEquals(emptyList<Item>(), all.elsewhere)

        val trt = filterItems(items, "trt", groupChosen = true, inGroup = inHaber, text = text)
        assertEquals(listOf("TRT Haber"), trt.inGroup.map { it.name })
        assertEquals(listOf("TRT 1"), trt.elsewhere.map { it.name })

        val everywhere = filterItems(items, "trt", groupChosen = false, inGroup = inHaber, text = text)
        assertEquals(listOf("TRT 1", "TRT Haber"), everywhere.inGroup.map { it.name })
    }
}
