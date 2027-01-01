package com.demircantv.app.ui

import com.demircantv.app.data.WatchProgress
import com.demircantv.core.library.Episode
import com.demircantv.core.library.Library
import com.demircantv.core.library.Movie
import com.demircantv.core.library.Series

/** A row of "İzlemeye devam et": a film or episode left part way, or the episode after a finished one. */
data class ContinueItem(
    /** The film or episode id and when it was saved, for taking the row off ([ContinueWatching.items]). */
    val key: String,
    val title: String,
    val subtitle: String,
    val poster: String?,
    /** How far it got, 0..1; null for the next episode, not begun yet. */
    val fraction: Float?,
    val movie: Movie? = null,
    val series: Series? = null,
    /** Null for an Xtream series whose episodes are not fetched yet; [episodeId] names it. */
    val episode: Episode? = null,
    val episodeId: String? = null,
)

object ContinueWatching {
    const val MAX = 12

    /**
     * The films and episodes to go on with, the last watched first: one row per series (its last
     * episode, or the next one when that was watched to the end). Rows in [dismissed] stay off.
     */
    fun items(lib: Library, progress: Map<String, WatchProgress>, dismissed: Set<String>): List<ContinueItem> {
        val movies = lib.movies.associateBy { it.id }
        val seriesById = lib.series.associateBy { it.id }
        // For places saved before 0.1.24, which have no series id: an M3U list knows every episode.
        val owner by lazy { lib.series.flatMap { s -> s.episodes.map { it.id to s } }.toMap() }
        val seen = HashSet<String>()
        val out = ArrayList<ContinueItem>()
        for ((id, w) in progress.entries.sortedByDescending { it.value.savedAt }) {
            if (out.size >= MAX) break
            val key = "$id\t${w.savedAt}"
            val movie = movies[id]
            if (movie != null) {
                if (w.resumeAtMs > 0 && key !in dismissed) {
                    out += ContinueItem(key, movie.title, left(w), movie.poster, fraction(w), movie = movie)
                }
                continue
            }
            val series = w.seriesId?.let(seriesById::get) ?: owner[id] ?: continue
            if (!seen.add(series.id) || key in dismissed) continue // a series' last episode only
            val i = series.episodes.indexOfFirst { it.id == id }
            val episode = series.episodes.getOrNull(i)
            if (w.resumeAtMs > 0) {
                val label = label(episode?.season ?: w.season, episode?.number ?: w.number)
                out += ContinueItem(key, series.title, "$label · ${left(w)}", series.poster, fraction(w), series = series, episode = episode, episodeId = id)
            } else if (w.finished && i >= 0) {
                val next = series.episodes.getOrNull(i + 1) ?: continue
                if (progress[next.id] != null) continue
                out += ContinueItem(key, series.title, "Sıradaki: ${label(next.season, next.number)}", series.poster, null, series = series, episode = next, episodeId = next.id)
            }
        }
        return out
    }

    private fun fraction(w: WatchProgress): Float? =
        if (w.durationMs > 0) (w.positionMs.toFloat() / w.durationMs).coerceIn(0f, 1f) else null

    private fun label(season: Int, number: Int): String = if (season > 0) "S$season B$number" else "Bölüm $number"

    /** "12 dk kaldı", "1 sa 5 dk kaldı"; without a length, "Kaldığın yerden". */
    private fun left(w: WatchProgress): String {
        if (w.durationMs <= 0) return "Kaldığın yerden"
        val minutes = ((w.durationMs - w.positionMs).coerceAtLeast(0) + 59_999) / 60_000
        val hours = minutes / 60
        return when {
            hours == 0L -> "$minutes dk kaldı"
            minutes % 60 == 0L -> "$hours sa kaldı"
            else -> "$hours sa ${minutes % 60} dk kaldı"
        }
    }
}
