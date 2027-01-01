package com.demircantv.core.library

import com.demircantv.core.classify.ContentClassifier
import com.demircantv.core.classify.ContentType
import com.demircantv.core.classify.EpisodeParser
import com.demircantv.core.classify.GroupOverride
import com.demircantv.core.classify.Reason
import com.demircantv.core.merge.ChannelNames
import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.Quality
import com.demircantv.core.merge.Source
import com.demircantv.core.merge.SourceMerger
import com.demircantv.core.m3u.M3uEntry
import com.demircantv.core.m3u.Playlist
import com.demircantv.core.util.Search
import com.demircantv.core.util.SourceKey

data class Movie(
    val id: String,
    val title: String,
    val year: Int?,
    val group: String,
    val poster: String?,
    val source: Source,
) {
    /** Title, year, group and quality, for [Search]. */
    val searchText: String by lazy { Search.text(listOf(title, year?.toString(), group, source.originalName, source.quality.searchWords)) }
}

data class Episode(
    val id: String,
    val season: Int,
    val number: Int,
    val title: String,
    val source: Source,
)

data class Series(
    val id: String,
    val title: String,
    val group: String,
    val poster: String?,
    /** Sorted by season, then episode. Empty until loaded for an Xtream series. */
    val episodes: List<Episode>,
    /** Set for a series from an Xtream account: its episodes are fetched when it is opened. */
    val xtreamId: String? = null,
) {
    val seasons: Map<Int, List<Episode>> get() = episodes.groupBy { it.season }.toSortedMap()

    val searchText: String by lazy { Search.text(listOf(title, group)) }
}

data class GroupInfo(
    val name: String,
    /** null when the user hid the group. */
    val type: ContentType?,
    val entryCount: Int,
    /** The reason most entries of the group got their type. */
    val reason: Reason,
)

data class ImportStats(
    val entries: Int,
    val channels: Int,
    /** Channels that ended up with more than one source. */
    val mergedChannels: Int,
    val movies: Int,
    val series: Int,
    val episodes: Int,
    val groups: Int,
    val skippedLines: Int,
)

data class Library(
    val channels: List<Channel>,
    val movies: List<Movie>,
    val series: List<Series>,
    val groups: List<GroupInfo>,
    val stats: ImportStats,
    val epgUrl: String?,
) {
    companion object {
        val EMPTY = Library(emptyList(), emptyList(), emptyList(), emptyList(), ImportStats(0, 0, 0, 0, 0, 0, 0, 0), null)
    }
}

enum class BuildStep { CLASSIFY, MERGE, SERIES }

/** Turns a parsed playlist into channels, films and series. */
object LibraryBuilder {

    private val YEAR = Regex("""\s*[(\[]?((?:19|20)\d{2})[)\]]?\s*$""")

    fun build(
        playlist: Playlist,
        overrides: Map<String, GroupOverride> = emptyMap(),
        /** Sources split off their channel, by [com.demircantv.core.util.SourceKey]. */
        splitKeys: Set<String> = emptySet(),
        /** Series that come ready made (an Xtream account's list), next to those built from episodes. */
        extraSeries: List<Series> = emptyList(),
        onStep: (BuildStep) -> Unit = {},
    ): Library {
        onStep(BuildStep.CLASSIFY)
        val entries = playlist.entries
        val decisions = ContentClassifier.classify(entries, overrides)

        val live = ArrayList<M3uEntry>()
        val movies = ArrayList<M3uEntry>()
        val episodes = ArrayList<M3uEntry>()
        entries.forEachIndexed { i, e ->
            when (decisions[i]?.type) {
                ContentType.LIVE -> live += e
                ContentType.MOVIE -> movies += e
                ContentType.SERIES -> episodes += e
                null -> Unit // hidden group
            }
        }

        onStep(BuildStep.MERGE)
        val channels = SourceMerger.merge(live, splitKeys)

        onStep(BuildStep.SERIES)
        val series = buildSeries(episodes) + extraSeries
        // Only the very same address is a duplicate: the same film in "Dublaj" and "Altyazılı" stays twice.
        val movieList = movies.map(::toMovie).distinctBy { it.id }

        return Library(
            channels = channels,
            movies = movieList,
            series = series,
            groups = groupInfo(entries, decisions, overrides),
            stats = ImportStats(
                entries = entries.size,
                channels = channels.size,
                mergedChannels = channels.count { it.sources.size > 1 },
                movies = movieList.size,
                series = series.size,
                episodes = series.sumOf { it.episodes.size },
                groups = entries.map(ContentClassifier::groupOf).distinct().size,
                skippedLines = playlist.skippedLines,
            ),
            epgUrl = playlist.epgUrl,
        )
    }

    private fun source(e: M3uEntry) = Source(e.url, Quality.UNKNOWN, e.title, e.userAgent, e.referrer)

    private fun toMovie(e: M3uEntry): Movie {
        val m = YEAR.find(e.title)
        val year = m?.groupValues?.get(1)?.toIntOrNull()
        val title = (if (m != null) e.title.substring(0, m.range.first) else e.title).trim().ifEmpty { e.title.trim() }
        return Movie(
            id = "mv:" + SourceKey.of(e.url),
            title = title,
            year = if (title == e.title.trim()) null else year,
            group = ContentClassifier.groupOf(e),
            poster = e.logo,
            source = source(e),
        )
    }

    private fun buildSeries(entries: List<M3uEntry>): List<Series> {
        data class Parsed(val entry: M3uEntry, val title: String, val season: Int, val episode: Int?, val name: String?)

        val parsed = entries.map { e ->
            val info = EpisodeParser.parse(e.title)
            if (info != null) Parsed(e, info.seriesTitle, info.season, info.episode, info.episodeTitle)
            else Parsed(e, e.title.trim(), 1, null, null)
        }
        val bySeries = LinkedHashMap<String, MutableList<Parsed>>()
        // A series dubbed in one group and subtitled in another is two series, not one with lost episodes.
        parsed.forEach { p ->
            val key = ChannelNames.fold(p.title) + "|" + ChannelNames.fold(ContentClassifier.groupOf(p.entry))
            bySeries.getOrPut(key) { ArrayList() }.add(p)
        }

        return bySeries.map { (key, items) ->
            var next = 1
            val episodes = items.map { p ->
                val number = p.episode ?: next
                next = number + 1
                Episode(
                    id = "ep:" + SourceKey.of(p.entry.url),
                    season = p.season,
                    number = number,
                    title = p.name ?: "Bölüm $number",
                    source = source(p.entry),
                )
            }.distinctBy { it.id }.sortedWith(compareBy({ it.season }, { it.number }))
            Series(
                id = "sr:$key",
                title = items.first().title,
                group = ContentClassifier.groupOf(items.first().entry),
                poster = items.firstNotNullOfOrNull { it.entry.logo },
                episodes = episodes,
            )
        }
    }

    private fun groupInfo(
        entries: List<M3uEntry>,
        decisions: List<com.demircantv.core.classify.Decision?>,
        overrides: Map<String, GroupOverride>,
    ): List<GroupInfo> {
        val byGroup = LinkedHashMap<String, MutableList<Int>>()
        entries.forEachIndexed { i, e -> byGroup.getOrPut(ContentClassifier.groupOf(e)) { ArrayList() }.add(i) }
        return byGroup.map { (name, idx) ->
            if (overrides[name] == GroupOverride.HIDDEN) {
                GroupInfo(name, null, idx.size, Reason.USER)
            } else {
                val ds = idx.mapNotNull { decisions[it] }
                val type = ds.groupingBy { it.type }.eachCount().maxByOrNull { it.value }?.key ?: ContentType.LIVE
                val reason = ds.filter { it.type == type }.groupingBy { it.reason }.eachCount().maxByOrNull { it.value }?.key ?: Reason.DEFAULT
                GroupInfo(name, type, idx.size, reason)
            }
        }
    }
}
