package com.demircantv.core.epg

import java.time.LocalDateTime
import java.time.ZoneOffset

/** XMLTV times: "20270101203000 +0300"; seconds, minutes and the offset may be missing (then UTC). */
object XmltvTime {

    private val FORMAT = Regex("""^(\d{4})(\d{2})(\d{2})(\d{2})?(\d{2})?(\d{2})?\s*(Z|UTC|GMT|[+-]\d{2}:?\d{2})?""", RegexOption.IGNORE_CASE)

    fun parse(text: String?): Long? {
        val m = FORMAT.find(text?.trim() ?: return null) ?: return null
        val g = m.groupValues
        return runCatching {
            val local = LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toIntOr0(), g[5].toIntOr0(), g[6].toIntOr0())
            local.toEpochSecond(offset(g[7])) * 1000
        }.getOrNull()
    }

    private fun String.toIntOr0(): Int = if (isEmpty()) 0 else toInt()

    private fun offset(text: String): ZoneOffset {
        if (text.isEmpty() || text[0].isLetter()) return ZoneOffset.UTC
        val digits = text.substring(1).replace(":", "")
        val sign = if (text[0] == '-') -1 else 1
        return ZoneOffset.ofHoursMinutes(sign * digits.take(2).toInt(), sign * digits.drop(2).toInt())
    }
}
