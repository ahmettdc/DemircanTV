package com.demircantv.core.merge

import com.demircantv.core.epg.Catchup
import com.demircantv.core.util.Search
import com.demircantv.core.util.SourceKey
import com.demircantv.core.classify.ContentClassifier
import com.demircantv.core.m3u.M3uEntry

/** One address that can play a channel. A channel tries its sources in order until one works. */
data class Source(
    val url: String,
    val quality: Quality,
    /** The name exactly as the list wrote it, e.g. "TR: Spor Arena FHD". */
    val originalName: String,
    val userAgent: String? = null,
    val referrer: String? = null,
    /** How it plays past programmes; null when it cannot. */
    val catchup: Catchup? = null,
) {
    val label: String get() = quality.label
}

data class Channel(
    /** Stable across refreshes: favourites, last channel and sync use it. */
    val id: String,
    val name: String,
    val group: String,
    val logo: String?,
    val tvgId: String?,
    /** Best first. Never empty. */
    val sources: List<Source>,
    /** Every group a copy of it was in, [group] first: the channel shows under each of them. */
    val groups: List<String> = listOf(group),
) {
    /** Folded name, every copy's name, qualities and groups, for [com.demircantv.core.util.Search]. */
    val searchText: String by lazy {
        Search.text(listOf(name) + sources.map { it.originalName } + sources.map { it.quality.searchWords } + groups)
    }
}

/**
 * Joins the copies of one channel (SD / HD / FHD, backups) into one channel with several sources.
 *
 * Two entries are the same channel when they share a tvg-id (and both are, or both are not, "+1"),
 * or when their cleaned names match. Sources are ordered by quality, then by list order.
 * Addresses the user split off in Kaynaklar (their [com.demircantv.core.util.SourceKey] in splitKeys)
 * stay channels of their own.
 */
object SourceMerger {

    fun merge(entries: List<M3uEntry>, splitKeys: Set<String> = emptySet()): List<Channel> {
        val parent = IntArray(entries.size) { it }
        fun find(i: Int): Int {
            var x = i
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) {
                if (ra < rb) parent[rb] = ra else parent[ra] = rb
            }
        }

        val nameKeys = entries.map { ChannelNames.key(it.title) }
        // "DE: Eurosport 1" and "TR: Eurosport 1" are two channels. A copy without a country joins the
        // country copies only when there is one country for that name.
        val countries = entries.map { ChannelNames.country(it.title) }
        val countriesOf = HashMap<String, MutableSet<String>>()
        entries.indices.forEach { i -> countries[i]?.let { countriesOf.getOrPut(nameKeys[i]) { HashSet() }.add(it) } }
        val matchKeys = entries.indices.map { i ->
            val nk = nameKeys[i]
            val country = countries[i] ?: countriesOf[nk]?.singleOrNull()
            if (nk.isEmpty() || country == null) nk else "$country|$nk"
        }
        val byId = HashMap<String, Int>()
        val byName = HashMap<String, Int>()
        entries.forEachIndexed { i, e ->
            if (splitKeys.isNotEmpty() && SourceKey.of(e.url) in splitKeys) return@forEachIndexed
            idKey(e)?.let { k -> byId[k]?.let { union(i, it) } ?: byId.put(k, i) }
            val mk = matchKeys[i]
            if (mk.isNotEmpty()) byName[mk]?.let { union(i, it) } ?: byName.put(mk, i)
        }

        // Keep the list's order: a channel sits where its first copy was.
        val members = LinkedHashMap<Int, MutableList<Int>>()
        entries.indices.forEach { i -> members.getOrPut(find(i)) { ArrayList() }.add(i) }

        val usedIds = HashSet<String>()
        return members.values.map { idx ->
            val first = entries[idx.first()]
            val sources = idx
                .map { entries[it] }
                .distinctBy { it.url }
                .map { Source(it.url, ChannelNames.quality(it.title), it.title, it.userAgent, it.referrer, Catchup.of(it.attributes, it.url)) }
                .sortedByDescending { it.quality.rank } // stable: list order inside one quality
            val split = splitKeys.isNotEmpty() && idx.size == 1 && SourceKey.of(first.url) in splitKeys
            // A split-off source keeps its own id wherever it sits in the list, and says what it is.
            // A name of symbols only leaves the address: its hash, never the address (it may carry the login).
            val baseId = if (split) "$SPLIT_PREFIX${SourceKey.of(first.url)}" else "ch:" + (idKey(first) ?: nameKeys[idx.first()].ifEmpty { "u:" + SourceKey.of(first.url) })
            var id = baseId
            var n = 2
            while (!usedIds.add(id)) id = "$baseId#${n++}"
            val name = ChannelNames.displayName(first.title)
            Channel(
                id = id,
                name = if (split) "$name ${sources.first().quality.label.ifEmpty { "(ayrı)" }}" else name,
                group = ContentClassifier.groupOf(first),
                logo = idx.firstNotNullOfOrNull { entries[it].logo },
                tvgId = idx.firstNotNullOfOrNull { entries[it].tvgId },
                sources = sources,
                groups = idx.map { ContentClassifier.groupOf(entries[it]) }.distinct(),
            )
        }
    }

    /** Start of the id of a channel made from a split-off source. */
    const val SPLIT_PREFIX = "ch:split:"

    private fun idKey(e: M3uEntry): String? {
        val id = e.tvgId?.lowercase() ?: return null
        return if (ChannelNames.isPlusOne(e.title)) "$id+1" else id
    }
}
