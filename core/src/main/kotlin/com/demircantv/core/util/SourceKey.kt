package com.demircantv.core.util

import java.security.MessageDigest

/**
 * A short, stable name for a source address, so a choice about it ("try this one first") can be
 * stored without storing the address, which often carries the account's login.
 */
object SourceKey {
    fun of(url: String): String =
        MessageDigest.getInstance("SHA-256").digest(url.trim().toByteArray())
            .take(8).joinToString("") { "%02x".format(it) }
}
