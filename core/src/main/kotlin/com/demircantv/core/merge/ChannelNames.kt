package com.demircantv.core.merge

/** Picture quality read from a channel's name. Higher rank plays first. */
enum class Quality(val label: String, val rank: Int, val searchWords: String) {
    UHD("4K", 40, "4k uhd 2160p"),
    FHD("FHD", 30, "fhd 1080p full hd"),
    HD("HD", 20, "hd 720p"),
    UNKNOWN("", 15, ""),
    SD("SD", 10, "sd"),
}

/**
 * Cleans channel names so the copies of one channel can be matched:
 * "TR: Spor Arena FHD", "|TR| Spor Arena HD" and "Spor Arena SD" are all "spor arena".
 *
 * Never removed: digits that belong to the name ("Haber 24", "Spor Arena 2") and "+1"
 * (the timeshifted channel is a different channel).
 */
object ChannelNames {

    /** "TR:", "TR |", "|TR|", "[TR]", "(TR)" at the start. Upper-case codes only, so "TRT 1" stays. */
    private val COUNTRY_PREFIX = Regex("""^\s*(?:[\[(|]\s*[A-Z]{2,3}\s*[\])|]|[A-Z]{2,3}\s*[:|])\s*""")

    private val QUALITY_WORDS = listOf(
        "ULTRA HD", "FULL HD", "FULLHD", "UHD", "FHD", "HD", "SD", "HQ", "LQ", "4K", "8K",
        "2160P", "1080P", "1080I", "720P", "576P", "480P",
        "HEVC", "H265", "H.265", "H264", "H.264", "50FPS", "60FPS",
        "BACKUP", "YEDEK", "RAW",
    )
    private val QUALITY_TOKEN = Regex(
        """(?i)(?<![\p{L}\p{N}])[\[(]?(?:${QUALITY_WORDS.joinToString("|") { Regex.escape(it) }})[\])]?(?![\p{L}\p{N}])""",
    )
    /** Superscript marks some Turkish lists use: ᴴᴰ, ᶠᴴᴰ, ᵁᴴᴰ, ˢᴰ. */
    private val SUPERSCRIPT = Regex("""[ᴬ-ᵡᶠᴴᴰᵁˢ⁴ᵏᴷ]+""")
    private val PLUS_ONE = Regex("""\+\s*1(?![\p{N}])""")
    private val SPACES = Regex("""\s+""")
    private const val EDGE = " -|:._–—/"

    private fun words(vararg w: String) =
        Regex("""(?i)(?<![\p{L}\p{N}])(?:${w.joinToString("|") { Regex.escape(it) }})(?![\p{L}\p{N}])""")

    private val UHD_WORDS = words("4K", "UHD", "ULTRA HD", "2160P")
    private val FHD_WORDS = words("FHD", "FULL HD", "FULLHD", "1080P", "1080I")
    private val HD_WORDS = words("HD", "720P")
    private val SD_WORDS = words("SD", "576P", "480P")

    fun quality(name: String): Quality = when {
        UHD_WORDS.containsMatchIn(name) || name.contains("ᵁᴴᴰ") -> Quality.UHD
        FHD_WORDS.containsMatchIn(name) || name.contains("ᶠᴴᴰ") -> Quality.FHD
        HD_WORDS.containsMatchIn(name) || name.contains("ᴴᴰ") -> Quality.HD
        SD_WORDS.containsMatchIn(name) || name.contains("ˢᴰ") -> Quality.SD
        else -> Quality.UNKNOWN
    }

    fun isPlusOne(name: String): Boolean = PLUS_ONE.containsMatchIn(name)

    /** The country code of a prefix like "TR:" or "|DE|", upper-case; null when there is none. */
    fun country(name: String): String? =
        COUNTRY_PREFIX.find(name)?.value?.filter { it in 'A'..'Z' }?.ifEmpty { null }

    /** The name to show: country prefix and quality words removed, original letters kept. */
    fun displayName(name: String): String {
        val cleaned = name
            .replace(COUNTRY_PREFIX, "")
            .replace(SUPERSCRIPT, " ")
            .replace(QUALITY_TOKEN, " ")
            .replace(SPACES, " ")
            .trim { it in EDGE }
            .trim()
        return cleaned.ifEmpty { name.trim() }
    }

    /** The matching key: display name folded to plain lower-case letters ("Gündem TV" → "gundem tv"). */
    fun key(name: String): String = fold(displayName(name))

    fun fold(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                'İ', 'I', 'ı', 'i', 'î', 'Î', 'ì', 'í' -> sb.append('i')
                'Ş', 'ş' -> sb.append('s')
                'Ğ', 'ğ' -> sb.append('g')
                'Ç', 'ç' -> sb.append('c')
                'Ö', 'ö', 'ò', 'ó' -> sb.append('o')
                'Ü', 'ü', 'û', 'Û', 'ù', 'ú' -> sb.append('u')
                'Â', 'â', 'à', 'á', 'ä', 'Ä' -> sb.append('a')
                'é', 'è', 'ê', 'ë', 'É' -> sb.append('e')
                '+' -> sb.append('+')
                else -> when {
                    ch.isLetterOrDigit() -> sb.append(ch.lowercaseChar())
                    else -> sb.append(' ')
                }
            }
        }
        return sb.toString().replace(SPACES, " ").trim()
    }
}
