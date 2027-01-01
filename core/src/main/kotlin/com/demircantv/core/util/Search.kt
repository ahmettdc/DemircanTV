package com.demircantv.core.util

import com.demircantv.core.merge.ChannelNames

/**
 * Search that forgives how people type: Turkish letters folded ("şimşek" = "simsek"), any word
 * order, every word must match ("dune 2021"), and spaces optional inside names ("trt1" = "TRT 1").
 * A number matches the start of a word only, so "2" does not find "720p" or "2021".
 */
object Search {

    /** " word word … \u0000wordword…": the folded words, then a space-free copy. */
    fun text(parts: List<String?>): String {
        val words = parts.filterNotNull().joinToString(" ") { ChannelNames.fold(it) }.split(' ').filter { it.isNotEmpty() }
        return " " + words.joinToString(" ") + " \u0000" + words.joinToString("")
    }

    /** The words of a query, folded; empty when there is nothing to search for. */
    fun words(query: String): List<String> = ChannelNames.fold(query).split(' ').filter { it.isNotEmpty() }

    fun matches(words: List<String>, text: String): Boolean = words.all { word ->
        if (word.all(Char::isDigit)) numberAt(word, text) else text.contains(word)
    }

    /** [number] at the start of a word, not followed by another digit. */
    private fun numberAt(number: String, text: String): Boolean {
        val needle = " $number"
        var from = 0
        while (true) {
            val at = text.indexOf(needle, from)
            if (at < 0) return false
            val after = text.getOrNull(at + needle.length)
            if (after == null || !after.isDigit()) return true
            from = at + 1
        }
    }
}
