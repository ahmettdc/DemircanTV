package com.demircantv.core.merge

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
)

/**
 * Joins the copies of one channel (SD / HD / FHD, backups) into one channel with several sources.
 *
 * Two entries are the same channel when they share a tvg-id (and both are, or both are not, "+1"),
 * or when their cleaned names match. Sources are ordered by quality, then by list order.
 * Addresses the user split off in Kaynaklar (splitUrls) stay channels of their own.
 */
object SourceMerger {

    fun merge(entries: List<M3uEntry>, splitUrls: Set<String> = emptySet()): List<Channel> {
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
        val byId = HashMap<String, Int>()
        val byName = HashMap<String, Int>()
        entries.forEachIndexed { i, e ->
            if (e.url in splitUrls) return@forEachIndexed
            idKey(e)?.let { k -> byId[k]?.let { union(i, it) } ?: byId.put(k, i) }
            val nk = nameKeys[i]
            if (nk.isNotEmpty()) byName[nk]?.let { union(i, it) } ?: byName.put(nk, i)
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
                .map { Source(it.url, ChannelNames.quality(it.title), it.title, it.userAgent, it.referrer) }
                .sortedByDescending { it.quality.rank } // stable: list order inside one quality
            val baseId = "ch:" + (idKey(first) ?: nameKeys[idx.first()].ifEmpty { first.url })
            var id = baseId
            var n = 2
            while (!usedIds.add(id)) id = "$baseId#${n++}"
            Channel(
                id = id,
                name = ChannelNames.displayName(first.title),
                group = ContentClassifier.groupOf(first),
                logo = idx.firstNotNullOfOrNull { entries[it].logo },
                tvgId = idx.firstNotNullOfOrNull { entries[it].tvgId },
                sources = sources,
            )
        }
    }

    private fun idKey(e: M3uEntry): String? {
        val id = e.tvgId?.lowercase() ?: return null
        return if (ChannelNames.isPlusOne(e.title)) "$id+1" else id
    }
}
