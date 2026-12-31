package com.demircantv.core.classify

import com.demircantv.core.m3u.M3uEntry

enum class ContentType { LIVE, MOVIE, SERIES }

/** Why an entry got its type; shown in Ayarlar › Gruplar as "Tahmin: …". */
enum class Reason { USER, TAG, URL_PATH, EPISODE_NAME, EXTENSION, GROUP_VOTE, DEFAULT }

/** What the user chose for a whole group in Ayarlar › Gruplar. It survives list refreshes. */
enum class GroupOverride { LIVE, MOVIE, SERIES, HIDDEN }

data class Decision(val type: ContentType, val reason: Reason)

/**
 * Splits a list into live channels, films and series. The first rule that applies decides:
 * 1. the list's own tag (tvg-type / type)
 * 2. the address path: /movie/, /series/, /live/
 * 3. an episode code in the name (S01E05, 1x05, "1. Sezon 5. Bölüm")
 * 4. the file extension: .ts / .m3u8 are never films; .mp4 / .mkv … are
 * 5. the group's vote: if at least 80% of the decided entries in a group agree, the rest follow
 * 6. otherwise live
 * A choice the user made for the group (GroupOverride) beats all of these.
 * The group's name is never used: "Sinema TV" is a live channel.
 */
object ContentClassifier {

    const val NO_GROUP = "Diğer"
    private const val VOTE_SHARE = 0.8

    private val LIVE_EXTENSIONS = setOf("ts", "m3u8", "m3u")
    private val VOD_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "m4v", "wmv", "webm", "flv", "mpg", "mpeg")

    fun groupOf(entry: M3uEntry): String = entry.group ?: NO_GROUP

    /** Rules 1–4: what can be decided from the entry alone, or null. */
    fun ownDecision(entry: M3uEntry): Decision? {
        typeFromTag(entry.explicitType)?.let { return Decision(it, Reason.TAG) }
        typeFromPath(entry.url)?.let { return Decision(it, Reason.URL_PATH) }
        if (EpisodeParser.parse(entry.title) != null) return Decision(ContentType.SERIES, Reason.EPISODE_NAME)
        return when (extension(entry.url)) {
            in LIVE_EXTENSIONS -> Decision(ContentType.LIVE, Reason.EXTENSION)
            in VOD_EXTENSIONS -> Decision(ContentType.MOVIE, Reason.EXTENSION)
            else -> null
        }
    }

    /**
     * Decides every entry. Returns one item per entry, in order; null means the group is hidden.
     */
    fun classify(entries: List<M3uEntry>, overrides: Map<String, GroupOverride> = emptyMap()): List<Decision?> {
        val own = entries.map(::ownDecision)

        // Rule 5: count what the decided entries of each group say.
        val votes = HashMap<String, IntArray>()
        entries.forEachIndexed { i, e ->
            val d = own[i] ?: return@forEachIndexed
            votes.getOrPut(groupOf(e)) { IntArray(ContentType.entries.size) }[d.type.ordinal]++
        }
        val groupVote = votes.mapValues { (_, counts) ->
            val total = counts.sum()
            val best = counts.indices.maxBy { counts[it] }
            if (total > 0 && counts[best] >= total * VOTE_SHARE) ContentType.entries[best] else null
        }

        return entries.mapIndexed { i, e ->
            val group = groupOf(e)
            when (overrides[group]) {
                GroupOverride.HIDDEN -> null
                GroupOverride.LIVE -> Decision(ContentType.LIVE, Reason.USER)
                GroupOverride.MOVIE -> Decision(ContentType.MOVIE, Reason.USER)
                GroupOverride.SERIES -> Decision(ContentType.SERIES, Reason.USER)
                null -> own[i]
                    ?: groupVote[group]?.let { Decision(it, Reason.GROUP_VOTE) }
                    ?: Decision(ContentType.LIVE, Reason.DEFAULT)
            }
        }
    }

    private fun typeFromTag(tag: String?): ContentType? = when (tag) {
        null -> null
        "movie", "movies", "film", "vod" -> ContentType.MOVIE
        "series", "serie", "tvshow", "show", "dizi" -> ContentType.SERIES
        "live", "stream", "channel", "tv" -> ContentType.LIVE
        else -> null
    }

    private fun typeFromPath(url: String): ContentType? {
        val path = url.substringAfter("://", url).substringAfter('/', "").substringBefore('?').lowercase()
        val segments = path.split('/')
        return when {
            "movie" in segments || "movies" in segments -> ContentType.MOVIE
            "series" in segments -> ContentType.SERIES
            "live" in segments -> ContentType.LIVE
            else -> null
        }
    }

    internal fun extension(url: String): String? {
        val last = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val dot = last.lastIndexOf('.')
        return if (dot > 0 && dot < last.length - 1) last.substring(dot + 1).lowercase() else null
    }
}
