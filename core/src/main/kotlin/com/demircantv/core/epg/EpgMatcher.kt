package com.demircantv.core.epg

import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.ChannelNames

/**
 * Finds the library's channels an XMLTV channel belongs to: by tvg-id first, then by the cleaned
 * name ("TR: TRT 1 HD", "TRT 1" and "TRT1" are the same). A channel found by its tvg-id is not also given
 * another guide channel by name. A "+1" channel sharing the main channel's tvg-id gets its schedule
 * an hour later.
 */
class EpgMatcher(channels: List<Channel>) {

    /** A channel to give a guide channel's programmes to, moved by [shiftMs]. */
    data class Target(val channelId: String, val shiftMs: Long = 0)

    private val byTvgId = HashMap<String, MutableList<Target>>()
    private val byName = HashMap<String, MutableList<String>>()
    private val matched = HashSet<String>()
    private val resolved = HashMap<String, List<Target>>()

    init {
        for (ch in channels) {
            val plusOne = ChannelNames.isPlusOne(ch.name)
            ch.tvgId?.lowercase()?.let { byTvgId.getOrPut(it) { ArrayList() } += Target(ch.id, if (plusOne) HOUR else 0) }
            val key = nameKey(ch.name)
            if (key.isNotEmpty()) byName.getOrPut(key) { ArrayList() } += ch.id
        }
    }

    /**
     * Matches the guide's channel list at once (the `<channel>` elements), so tvg-id matches win
     * over name matches wherever they are in the file.
     */
    fun plan(channels: List<Pair<String, List<String>>>) {
        val pending = ArrayList<Pair<String, List<String>>>()
        for ((id, names) in channels) {
            val hit = byTvgId[id.lowercase()]
            if (hit != null) {
                resolved[id] = hit
                hit.mapTo(matched) { it.channelId }
            } else {
                pending += id to names
            }
        }
        for ((id, names) in pending) resolved[id] = byNames(names + id)
    }

    /**
     * A `<channel>` element that came after the programmes began (some guides put them anywhere):
     * its names match from now on, unless its id has already found channels.
     */
    fun add(id: String, names: List<String>) {
        if (resolved[id]?.isNotEmpty() == true) return
        val hit = byTvgId[id.lowercase()]
        resolved[id] = hit?.also { h -> h.mapTo(matched) { it.channelId } } ?: byNames(names + id)
    }

    /** The channels a programme's channel attribute points to. */
    fun targets(epgId: String): List<Target> = resolved.getOrPut(epgId) {
        byTvgId[epgId.lowercase()]?.also { hit -> hit.mapTo(matched) { it.channelId } } ?: byNames(listOf(epgId))
    }

    private fun byNames(names: List<String>): List<Target> {
        val ids = names.asSequence().map(::nameKey).filter { it.isNotEmpty() }
            .flatMap { byName[it].orEmpty() }.filterNot { it in matched }.distinct().toList()
        matched += ids
        return ids.map { Target(it) }
    }

    private companion object {
        const val HOUR = 3_600_000L

        /** "TRT1", "trt 1" and "TR: TRT 1 HD" alike. */
        fun nameKey(name: String): String = ChannelNames.key(name).replace(" ", "")
    }
}
