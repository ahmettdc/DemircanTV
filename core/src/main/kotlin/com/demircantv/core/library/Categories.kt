package com.demircantv.core.library

import com.demircantv.core.merge.Channel

/**
 * The user's own changes to the live categories (Settings › Kategoriler): categories they made,
 * and channels they put into or took out of a category by hand. Kept by category name and channel
 * id, so they survive refreshes. "Formula 1" with one channel from "Spor": the channel shows in both.
 */
data class CategoryEdits(
    /** Categories the user made, in the order their chips show (after "Favoriler"). */
    val custom: List<String> = emptyList(),
    /** Channel id → categories it was put into by hand (the user's or one of the list's groups). */
    val added: Map<String, Set<String>> = emptyMap(),
    /** Channel id → groups of the list it was taken out of. */
    val removed: Map<String, Set<String>> = emptyMap(),
) {
    /** The channels with their categories as the user wants them. */
    fun apply(channels: List<Channel>): List<Channel> {
        if (added.isEmpty() && removed.isEmpty()) return channels
        val rank = custom.withIndex().associate { it.value to it.index }
        return channels.map { ch ->
            val plus = added[ch.id].orEmpty()
            val minus = removed[ch.id].orEmpty()
            if (plus.isEmpty() && minus.isEmpty()) return@map ch
            val groups = (ch.groups.filterNot { it in minus } + plus.sortedBy { rank[it] ?: Int.MAX_VALUE }).distinct()
            // With no category left the channel is still under "Tümü"; its line keeps the list's group.
            ch.copy(group = groups.firstOrNull() ?: ch.group, groups = groups)
        }
    }

    /** The groups the list itself gave [channel] (one with these edits applied). */
    fun listGroups(channel: Channel): List<String> =
        (channel.groups.filterNot { it in added[channel.id].orEmpty() } + removed[channel.id].orEmpty()).distinct()

    /** Puts [channel] (with these edits applied) into [category], or takes it out. */
    fun setMember(channel: Channel, category: String, member: Boolean): CategoryEdits {
        val fromList = category in listGroups(channel)
        val plus = added[channel.id].orEmpty() - category
        val minus = removed[channel.id].orEmpty() - category
        return copy(
            added = added.with(channel.id, if (member && !fromList) plus + category else plus),
            removed = removed.with(channel.id, if (!member && fromList) minus + category else minus),
        )
    }

    /** Adds a category of the user's own at the end; null when the name is empty or taken. */
    fun create(name: String, taken: Collection<String>): CategoryEdits? {
        val clean = cleanName(name) ?: return null
        if (clean.isTaken(taken + custom)) return null
        return copy(custom = custom + clean)
    }

    fun rename(old: String, new: String, taken: Collection<String>): CategoryEdits? {
        val clean = cleanName(new) ?: return null
        if (old !in custom) return null
        if (clean != old && clean.isTaken(taken + custom.filter { it != old })) return null
        return copy(
            custom = custom.map { if (it == old) clean else it },
            added = added.mapValues { (_, set) -> if (old in set) set - old + clean else set },
        )
    }

    fun delete(name: String): CategoryEdits = copy(
        custom = custom - name,
        added = added.mapValues { it.value - name }.filterValues { it.isNotEmpty() },
    )

    fun move(name: String, delta: Int): CategoryEdits {
        val i = custom.indexOf(name)
        val j = i + delta
        if (i < 0 || j !in custom.indices) return this
        return copy(custom = custom.toMutableList().apply { add(j, removeAt(i)) })
    }

    /** Channels put into and taken out of a group of the list by hand. */
    fun editsOf(group: String): Pair<Int, Int> =
        added.values.count { group in it } to removed.values.count { group in it }

    /** Forgets the hand edits of a group of the list: it shows what the list says again. */
    fun reset(group: String): CategoryEdits = copy(
        added = added.mapValues { it.value - group }.filterValues { it.isNotEmpty() },
        removed = removed.mapValues { it.value - group }.filterValues { it.isNotEmpty() },
    )

    companion object {
        const val MAX_NAME = 40

        /** Trimmed, one line, at most [MAX_NAME] characters; null when nothing is left. */
        fun cleanName(name: String): String? =
            name.replace(Regex("""[\t\r\n]+"""), " ").replace(Regex("""\s{2,}"""), " ").trim().take(MAX_NAME).trim().ifEmpty { null }

        private fun String.isTaken(names: Collection<String>) = names.any { it.equals(this, ignoreCase = true) }

        private fun Map<String, Set<String>>.with(key: String, value: Set<String>): Map<String, Set<String>> =
            if (value.isEmpty()) this - key else this + (key to value)
    }
}
