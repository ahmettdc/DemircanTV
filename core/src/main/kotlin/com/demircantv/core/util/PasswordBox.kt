package com.demircantv.core.util

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Seals text with a password, for the backup file: the lists in it carry logins. PBKDF2 turns the
 * password into an AES key; AES-GCM both hides the text and tells a wrong password from a right one.
 *
 * The result is "v1.iterations.salt.iv.ciphertext", each part Base64 (URL-safe, no padding).
 */
object PasswordBox {
    /** For a new backup. [open] asks no length: backups sealed when 6 was enough still open. */
    const val MIN_PASSWORD = 10
    private const val ITERATIONS = 210_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun seal(plain: String, password: CharArray, iterations: Int = ITERATIONS): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return listOf("v1", iterations.toString(), encoder.encodeToString(salt), encoder.encodeToString(iv), encoder.encodeToString(body)).joinToString(".")
    }

    /** The text, or null when the password is wrong. Throws [IllegalArgumentException] for text that was never sealed. */
    fun open(sealed: String, password: CharArray): String? {
        val parts = sealed.trim().split('.')
        require(parts.size == 5 && parts[0] == "v1") { "Tanınmayan şifreli bölüm." }
        val iterations = parts[1].toIntOrNull()?.takeIf { it in 1_000..5_000_000 } ?: throw IllegalArgumentException("Tanınmayan şifreli bölüm.")
        val (salt, iv, body) = parts.drop(2).map { runCatching { decoder.decode(it) }.getOrElse { throw IllegalArgumentException("Tanınmayan şifreli bölüm.") } }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
        return try {
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (_: AEADBadTagException) {
            null
        }
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
