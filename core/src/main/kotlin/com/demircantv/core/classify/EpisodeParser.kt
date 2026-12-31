package com.demircantv.core.classify

data class EpisodeInfo(
    val seriesTitle: String,
    val season: Int,
    val episode: Int,
    /** Text after the episode code, if any ("Kuzey Rüzgârı S02E05 Liman" → "Liman"). */
    val episodeTitle: String?,
)

/**
 * Finds the season and episode in a title.
 * S01E05, S1 E5, S01.E05, S01EP05 · 1x05 · "1. Sezon 5. Bölüm" · "Sezon 1 Bölüm 5".
 */
object EpisodeParser {

    private const val END = """(?![\p{L}\p{N}])"""
    private const val START = """(?<![\p{L}\p{N}])"""

    private val PATTERNS = listOf(
        Regex("""(?iu)${START}S(\d{1,3})\s*[._-]?\s*EP?(\d{1,4})$END"""),
        Regex("""(?iu)$START(\d{1,2})x(\d{2,3})$END"""),
        Regex("""(?iu)$START(\d{1,3})\s*\.?\s*sezon\s*[,.-]?\s*(\d{1,4})\s*\.?\s*b[öo]l[üu]m$END"""),
        Regex("""(?iu)${START}sezon\s*(\d{1,3})\s*[,.-]?\s*b[öo]l[üu]m\s*(\d{1,4})$END"""),
    )

    private const val SEPARATORS = " -|:._–—()[]"

    fun parse(title: String): EpisodeInfo? {
        for (pattern in PATTERNS) {
            val m = pattern.find(title) ?: continue
            val season = m.groupValues[1].toIntOrNull() ?: continue
            val episode = m.groupValues[2].toIntOrNull() ?: continue
            val before = title.substring(0, m.range.first).trim { it in SEPARATORS }
            val after = title.substring(m.range.last + 1).trim { it in SEPARATORS }
            return EpisodeInfo(
                seriesTitle = before.ifEmpty { title.trim() },
                season = season,
                episode = episode,
                episodeTitle = after.ifEmpty { null },
            )
        }
        return null
    }
}
