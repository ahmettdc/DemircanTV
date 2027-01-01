package com.demircantv.core.library

import com.demircantv.core.merge.Channel
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Ebeveyn kilidi: categories that ask for the PIN. A channel is locked when any of its categories
 * is (so putting it into an open category as well does not open it); a film or series by its group.
 */
object ParentalLock {
    fun isLocked(channel: Channel, locked: Set<String>): Boolean =
        locked.isNotEmpty() && (channel.group in locked || channel.groups.any { it in locked })

    fun isLocked(movie: Movie, locked: Set<String>): Boolean = movie.group in locked

    fun isLocked(series: Series, locked: Set<String>): Boolean = series.group in locked

    /** The library without what is locked: for "Kilitliler listede görünmesin" (search too). */
    fun hide(library: Library, locked: Set<String>): Library {
        if (locked.isEmpty()) return library
        return library.copy(
            channels = library.channels.filterNot { isLocked(it, locked) },
            movies = library.movies.filterNot { isLocked(it, locked) },
            series = library.series.filterNot { isLocked(it, locked) },
            groups = library.groups.filterNot { it.name in locked },
        )
    }
}

/** A 4-digit PIN, stored only as "salt:SHA-256(salt + PIN)". */
object PinCode {
    const val LENGTH = 4

    fun isValid(pin: String): Boolean = pin.length == LENGTH && pin.all { it in '0'..'9' }

    fun hash(pin: String, salt: String = newSalt()): String = "$salt:${sha256(salt + pin)}"

    fun matches(pin: String, stored: String?): Boolean {
        val salt = stored?.substringBefore(':', "")?.ifEmpty { null } ?: return false
        return MessageDigest.isEqual(hash(pin, salt).toByteArray(), stored.toByteArray())
    }

    private fun newSalt(): String = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
