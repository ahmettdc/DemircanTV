package com.demircantv.app.data

import android.util.Xml
import com.demircantv.core.epg.EpgMatcher
import com.demircantv.core.epg.Programme
import com.demircantv.core.epg.XmltvTime
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.InputStream

/**
 * Reads an XMLTV guide as it streams in, keeping only the programmes of the library's channels
 * inside [from, to). Guides can be hundreds of megabytes; nothing else is held.
 */
internal object XmltvReader {

    data class Result(val channels: Int, val programmes: Int, val kept: Int, val cut: Boolean)

    /** Longer descriptions are cut: a big guide holds tens of thousands of them. */
    private const val MAX_DESCRIPTION = 250
    /** A programme without an end lasts until the next one; this long if nothing follows. */
    private const val DEFAULT_LENGTH_MS = 30 * 60_000L
    private const val PROGRESS_EVERY = 2_000

    fun read(
        input: InputStream,
        matcher: EpgMatcher,
        from: Long,
        to: Long,
        into: MutableMap<String, MutableList<Programme>>,
        onProgress: (Int) -> Unit = {},
    ): Result {
        val p = Xml.newPullParser()
        // Guides in the wild carry &nbsp; and other HTML entities.
        runCatching { p.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        p.setInput(input, null)
        val channels = ArrayList<Pair<String, List<String>>>()
        var planned = false
        var seen = 0
        var kept = 0
        var cut = false
        var closed = false
        try {
            while (true) {
                val event = p.next()
                if (event == XmlPullParser.END_DOCUMENT) break
                if (event == XmlPullParser.END_TAG && p.name == "tv") closed = true
                if (event != XmlPullParser.START_TAG) continue
                when (p.name) {
                    "channel" -> readChannel(p)?.let {
                        channels += it
                        if (planned) matcher.add(it.first, it.second) // after the first programme: matched on its own
                    }
                    "programme" -> {
                        if (!planned) {
                            matcher.plan(channels)
                            planned = true
                        }
                        if (++seen % PROGRESS_EVERY == 0) onProgress(seen)
                        val targets = p.getAttributeValue(null, "channel")?.let(matcher::targets).orEmpty()
                        val start = XmltvTime.parse(p.getAttributeValue(null, "start"))
                        val stop = XmltvTime.parse(p.getAttributeValue(null, "stop")) ?: start?.plus(DEFAULT_LENGTH_MS)
                        if (targets.isEmpty() || start == null || stop == null || start >= to || stop <= from) {
                            skip(p)
                            continue
                        }
                        val programme = readProgramme(p, start, stop) ?: continue
                        kept++
                        for (t in targets) {
                            into.getOrPut(t.channelId) { ArrayList() } +=
                                if (t.shiftMs == 0L) programme else programme.copy(start = programme.start + t.shiftMs, stop = programme.stop + t.shiftMs)
                        }
                    }
                }
            }
        } catch (e: XmlPullParserException) {
            // A download cut short still holds the hours before the cut.
            if (kept == 0) throw IOException("Rehber dosyası okunamadı.", e)
            cut = true
        }
        if (!planned) matcher.plan(channels)
        // The lenient parser ends a cut file quietly: without its closing tag it was cut.
        return Result(channels.size, seen, kept, cut || !closed)
    }

    private fun readChannel(p: XmlPullParser): Pair<String, List<String>>? {
        val id = p.getAttributeValue(null, "id")
        val names = ArrayList<String>()
        children(p) { if (p.name == "display-name") text(p).takeIf { it.isNotEmpty() }?.let { names += it } else skip(p) }
        return id?.takeIf { it.isNotBlank() }?.let { it to names }
    }

    private fun readProgramme(p: XmlPullParser, start: Long, stop: Long): Programme? {
        var title: String? = null
        var subtitle: String? = null
        var description: String? = null
        var category: String? = null
        children(p) {
            val turkish = p.getAttributeValue(null, "lang")?.startsWith("tr", ignoreCase = true) == true
            when (p.name) {
                "title" -> text(p).takeIf { it.isNotEmpty() }?.let { if (title == null || turkish) title = it }
                "sub-title" -> text(p).takeIf { it.isNotEmpty() }?.let { if (subtitle == null || turkish) subtitle = it }
                "desc" -> text(p).takeIf { it.isNotEmpty() }?.let { if (description == null || turkish) description = it.take(MAX_DESCRIPTION) }
                "category" -> text(p).takeIf { it.isNotEmpty() }?.let { if (category == null || turkish) category = it }
                else -> skip(p)
            }
        }
        return title?.let { Programme(start, stop, it, subtitle, description, category) }
    }

    /** Calls [each] at every child element's start tag; [each] must read or skip that element. */
    private inline fun children(p: XmlPullParser, each: () -> Unit) {
        while (true) {
            when (p.next()) {
                XmlPullParser.START_TAG -> each()
                XmlPullParser.END_TAG, XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /** The text of the element whose start tag was just read, up to its end tag. */
    private fun text(p: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.TEXT -> sb.append(p.text)
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString().replace(SPACES, " ").trim()
    }

    private val SPACES = Regex("\\s+")

    private fun skip(p: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }
}
