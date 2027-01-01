package com.demircantv.core.merge

import com.demircantv.core.util.SourceKey

/** A channel's sources in the order the user set in Kaynaklar (screen 19). */
object SourceOrder {
    /**
     * Sources named in [keys] ([SourceKey]s) first, in that order; the others after them, in the
     * list's order. Keys of sources the list no longer has are passed over.
     */
    fun apply(sources: List<Source>, keys: List<String>?): List<Source> {
        if (keys.isNullOrEmpty() || sources.size < 2) return sources
        val rank = keys.withIndex().associate { it.value to it.index }
        return sources.withIndex().sortedBy { (i, s) -> rank[SourceKey.of(s.url)] ?: (keys.size + i) }.map { it.value }
    }

    /** [keys] (a channel's sources in order) with [key] one place earlier. */
    fun raise(keys: List<String>, key: String): List<String> {
        val i = keys.indexOf(key)
        if (i <= 0) return keys
        return keys.toMutableList().apply { add(i - 1, removeAt(i)) }
    }
}
