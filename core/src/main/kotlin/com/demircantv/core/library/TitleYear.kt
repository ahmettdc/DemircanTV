package com.demircantv.core.library

/**
 * A film's year taken off its title: "Dune (2021) [4K]", "Dune - 2021", "Dune 2021" → "Dune", 2021.
 * A number that cannot be a release year stays in the title: "Blade Runner 2049", "1917".
 */
object TitleYear {
    /** Short tags in brackets at the end: "[4K]", "(TR Dublaj)", "[Multi]". */
    private val TRAILING_TAG = Regex("""\s*[\[(][^\[\]()]{1,16}[\])]\s*$""")
    private val IN_BRACKETS = Regex("""[\[(]\s*((?:19|20)\d{2})\s*[\])]""")
    private val AT_END = Regex("""(?:^|[\s\-–—|:.,/])((?:19|20)\d{2})$""")
    private val EDGE = Regex("""^[\s\-–—|:.,/]+|[\s\-–—|:.,/]+$""")

    data class Parsed(val title: String, val year: Int?)

    fun split(raw: String, thisYear: Int = java.time.Year.now().value): Parsed {
        val whole = raw.trim()
        fun plausible(y: Int) = y in 1900..thisYear + 1
        IN_BRACKETS.findAll(whole).lastOrNull { plausible(it.groupValues[1].toInt()) }?.let { m ->
            val title = clean(whole.substring(0, m.range.first))
            if (title.isNotEmpty()) return Parsed(title, m.groupValues[1].toInt())
        }
        var text = whole
        while (true) {
            val tag = TRAILING_TAG.find(text) ?: break
            if (IN_BRACKETS.matches(tag.value.trim())) break
            text = text.substring(0, tag.range.first)
        }
        text = text.trimEnd()
        AT_END.find(text)?.let { m ->
            val year = m.groupValues[1].toInt()
            val title = clean(text.substring(0, m.groups[1]!!.range.first))
            if (plausible(year) && title.isNotEmpty()) return Parsed(title, year)
        }
        return Parsed(whole, null)
    }

    private fun clean(text: String) = text.replace(EDGE, "").trim()
}
