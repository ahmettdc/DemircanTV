package com.demircantv.core.util

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Readies a subtitle file the user picked: works out its encoding (Turkish .srt files are often
 * Windows-1254, which shows ş ğ ı as garbage when read as UTF-8) and its format, and returns
 * UTF-8 text the player can read.
 */
object SubtitleText {

    enum class Format(val extension: String) { SRT("srt"), VTT("vtt"), SSA("ass"), TTML("ttml") }

    data class Prepared(val text: String, val format: Format, val charset: String)

    class UnsupportedSubtitleException(message: String) : IllegalArgumentException(message)

    const val MAX_BYTES = 10 * 1024 * 1024

    private val SRT_TIME = Regex("""\d{1,2}:\d{2}:\d{2},\d{1,3}\s*-->""")
    private val VTT_TIME = Regex("""(?:\d{1,2}:)?\d{2}:\d{2}\.\d{1,3}\s*-->""")
    private val MICRO_DVD = Regex("""^\{\d+\}\{\d+\}""", RegexOption.MULTILINE)

    /**
     * A subtitle in the stream itself written as Windows-1254 but read as Windows-1252 on the way:
     * "Sað ol", "planladýðým þeyler". These six letters are not Turkish; each stands for the one
     * Windows-1254 has in its place. Returns the index of each changed character, or none.
     */
    fun turkishRepairs(text: CharSequence): List<Pair<Int, Char>> = buildList {
        text.forEachIndexed { i, c -> MOJIBAKE[c]?.let { add(i to it) } }
    }

    fun repairTurkish(text: String): String = text.map { MOJIBAKE[it] ?: it }.joinToString("")

    private val MOJIBAKE = mapOf('ð' to 'ğ', 'Ð' to 'Ğ', 'ý' to 'ı', 'Ý' to 'İ', 'þ' to 'ş', 'Þ' to 'Ş')

    fun prepare(bytes: ByteArray, fileName: String? = null): Prepared {
        if (bytes.size > MAX_BYTES) throw UnsupportedSubtitleException("Altyazı dosyası çok büyük.")
        val (text, charset) = decode(bytes)
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val head = text.trimStart()
        val format = when {
            head.startsWith("WEBVTT") -> Format.VTT
            head.contains("[Script Info]", ignoreCase = true) || ext == "ass" || ext == "ssa" -> Format.SSA
            head.startsWith("<?xml") && head.contains("<tt") || head.startsWith("<tt") -> Format.TTML
            SRT_TIME.containsMatchIn(text) -> Format.SRT
            VTT_TIME.containsMatchIn(text) -> return Prepared("WEBVTT\n\n$text", Format.VTT, charset)
            MICRO_DVD.containsMatchIn(text) -> throw UnsupportedSubtitleException("MicroDVD (.sub) altyazısı desteklenmiyor. Aynı altyazının .srt halini dene.")
            else -> throw UnsupportedSubtitleException("Bu dosya altyazı olarak okunamadı. .srt, .vtt, .ass veya .ttml seç.")
        }
        return Prepared(text, format, charset)
    }

    /** Text and the name of the encoding it was read with. */
    fun decode(bytes: ByteArray): Pair<String, String> {
        fun b(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF)
        val (charset, skip) = when {
            b(0) == 0xEF && b(1) == 0xBB && b(2) == 0xBF -> Charsets.UTF_8 to 3
            b(0) == 0xFF && b(1) == 0xFE -> Charsets.UTF_16LE to 2
            b(0) == 0xFE && b(1) == 0xFF -> Charsets.UTF_16BE to 2
            else -> null to 0
        }
        if (charset != null) return String(bytes, skip, bytes.size - skip, charset).removePrefix("\uFEFF") to charset.name()
        strict(bytes, Charsets.UTF_8)?.let { return it to "UTF-8" }
        val turkish = Charset.forName("windows-1254")
        return String(bytes, turkish) to turkish.name()
    }

    private fun strict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
