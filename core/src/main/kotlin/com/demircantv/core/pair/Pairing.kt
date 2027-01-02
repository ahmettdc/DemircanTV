package com.demircantv.core.pair

import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/**
 * Sends the lists from the tablet to the TV over the home network (stage 2, step 3).
 *
 * A short authentication string with a commitment (as ZRTP and Bluetooth pairing do), so that
 * nobody in between can learn the six digits from what goes over the wire and guess them at
 * leisure:
 *  1. tablet → TV: a hash of its P-256 public key and a nonce (the commitment);
 *  2. TV → tablet: its public key;
 *  3. tablet → TV: the key and the nonce; the TV checks them against the commitment.
 * Both sides now derive, from the ECDH secret and the whole exchange, the same six digits. The TV
 * shows them, the user types them on the tablet. Someone in between had to choose its own keys
 * before it could know the other side's, so the digits it gets on each side match by chance only
 * (one in a million). The tablet checks the typed digits itself and tells nothing on a mismatch;
 * then it proves it knows them, the TV proves it has the key too, and the lists go over in one
 * AES-GCM frame. Three wrong proofs lock the TV until it is started again.
 */
object Pairing {
    const val SERVICE_TYPE = "_demircantv._tcp"
    const val VERSION = 1
    const val MAX_FAILURES = 3
    private const val MAX_FRAME = 1 shl 20
    private const val CODE_WAIT_MS = 180_000

    internal const val HELLO: Byte = 1
    internal const val KEY: Byte = 2
    internal const val REVEAL: Byte = 3
    internal const val PROOF: Byte = 4
    internal const val CONFIRM: Byte = 5
    internal const val DATA: Byte = 6
    internal const val DONE: Byte = 7
    internal const val FAIL: Byte = 8

    private val random = SecureRandom()

    // ---------------------------------------------------------------- crypto

    internal fun keyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    internal fun publicKey(bytes: ByteArray): PublicKey {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
        if (key !is ECPublicKey || key.params.curve.field.fieldSize != 256) throw IOException("Beklenmeyen anahtar.")
        return key
    }

    internal fun nonce(): ByteArray = ByteArray(32).also(random::nextBytes)

    internal fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run {
        parts.forEach { update(it) }
        digest()
    }

    internal fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        parts.forEach { update(it) }
        doFinal()
    }

    internal fun commitment(publicKey: ByteArray, nonce: ByteArray) = sha256("dtv-commit".toByteArray(), publicKey, nonce)

    /** The keys both sides derive from the ECDH secret and the exchange (HKDF with SHA-256). */
    internal class Keys(secret: ByteArray, transcript: ByteArray) {
        private val prk = hmac(transcript, secret)
        private fun expand(label: String) = hmac(prk, label.toByteArray(), byteArrayOf(1))
        val code: String = ByteBuffer.wrap(expand("dtv-sas")).int.let { (it and 0x7fffffff) % 1_000_000 }.toString().padStart(6, '0')
        val mac = expand("dtv-mac")
        val toTv = expand("dtv-t2v")
        val toTablet = expand("dtv-v2t")
    }

    internal fun keys(own: KeyPair, other: PublicKey, transcript: ByteArray): Keys {
        val secret = KeyAgreement.getInstance("ECDH").run {
            init(own.private)
            doPhase(other, true)
            generateSecret()
        }
        return Keys(secret, transcript)
    }

    internal fun transcript(commit: ByteArray, tvKey: ByteArray, tabletKey: ByteArray, nonce: ByteArray) =
        sha256("dtv-transcript".toByteArray(), commit, tvKey, tabletKey, nonce)

    internal fun seal(key: ByteArray, type: Byte, plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(byteArrayOf(type))
        }
        return iv + cipher.doFinal(plain)
    }

    internal fun open(key: ByteArray, type: Byte, sealed: ByteArray): ByteArray {
        if (sealed.size < 12 + 16) throw IOException("Bozuk veri.")
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12))
                updateAAD(byteArrayOf(type))
                doFinal(sealed, 12, sealed.size - 12)
            }
        } catch (e: Exception) {
            throw IOException("Veri doğrulanamadı.", e)
        }
    }

    // ---------------------------------------------------------------- frames

    internal fun write(out: DataOutputStream, type: Byte, body: ByteArray) {
        out.writeByte(type.toInt())
        out.writeInt(body.size)
        out.write(body)
        out.flush()
    }

    internal fun read(input: DataInputStream, expected: Byte): ByteArray {
        val type = input.readByte()
        val size = input.readInt()
        if (size !in 0..MAX_FRAME) throw IOException("Bozuk veri.")
        val body = ByteArray(size).also(input::readFully)
        if (type == FAIL) throw PairException(String(body, Charsets.UTF_8).ifBlank { "Karşı taraf vazgeçti." })
        if (type != expected) throw IOException("Beklenmeyen veri.")
        return body
    }

    class PairException(message: String) : IOException(message)

    // ---------------------------------------------------------------- the tablet

    sealed interface Result {
        data object Sent : Result
        /** The digits did not match three times (or the user gave up): nothing was sent. */
        data object WrongCode : Result
        data class Failed(val message: String) : Result
    }

    /**
     * Sends [payload] to the TV at [host]:[port]. [askCode] is called (on this thread) once the TV
     * shows its digits, again after a mismatch, with the attempt (1–3); it returns what the user
     * typed, or null to give up. Blocks until done.
     */
    fun send(host: String, port: Int, payload: ByteArray, askCode: (attempt: Int) -> String?): Result = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 8_000)
            socket.soTimeout = CODE_WAIT_MS
            val input = DataInputStream(socket.getInputStream().buffered())
            val out = DataOutputStream(socket.getOutputStream().buffered())
            val own = keyPair()
            val ownKey = own.public.encoded
            val nonce = nonce()
            val commit = commitment(ownKey, nonce)
            write(out, HELLO, byteArrayOf(VERSION.toByte()) + commit)
            val tvKey = read(input, KEY)
            write(out, REVEAL, ByteBuffer.allocate(4).putInt(ownKey.size).array() + ownKey + nonce)
            val keys = keys(own, publicKey(tvKey), transcript(commit, tvKey, ownKey, nonce))
            var matched = false
            for (attempt in 1..MAX_FAILURES) {
                val typed = askCode(attempt)?.filter(Char::isDigit) ?: break
                if (typed == keys.code) {
                    matched = true
                    break
                }
            }
            if (!matched) {
                runCatching { write(out, FAIL, "Kod eşleşmedi.".toByteArray()) }
                return Result.WrongCode
            }
            write(out, PROOF, hmac(keys.mac, "tablet".toByteArray(), keys.code.toByteArray()))
            val confirm = read(input, CONFIRM)
            if (!MessageDigest.isEqual(confirm, hmac(keys.mac, "tv".toByteArray()))) throw IOException("TV doğrulanamadı.")
            write(out, DATA, seal(keys.toTv, DATA, payload))
            val done = String(open(keys.toTablet, DONE, read(input, DONE)), Charsets.UTF_8)
            if (done != "ok") Result.Failed(done) else Result.Sent
        }
    } catch (e: PairException) {
        Result.Failed(e.message ?: "TV vazgeçti.")
    } catch (e: Exception) {
        Result.Failed(
            when (e) {
                is java.net.SocketTimeoutException -> "TV zamanında yanıt vermedi."
                is java.net.ConnectException -> "TV'ye bağlanılamadı. TV'de “Tabletten liste al” açık mı?"
                else -> e.message ?: "Gönderilemedi (${e.javaClass.simpleName})."
            },
        )
    }

    // ---------------------------------------------------------------- the TV

    /** What the TV shows while it waits, and what came. */
    interface Listener {
        /** A tablet connected and the digits are ready: show them. */
        fun onCode(code: String)

        /** The lists came; returns null when they were taken, else why not (sent back to the tablet). */
        fun onPayload(payload: ByteArray): String?

        /** A connection ended without lists (the tablet gave up, a wrong proof, a broken line). */
        fun onFailed(message: String, failures: Int)

        /** Three wrong proofs: it listens no more. */
        fun onLocked()
    }

    /** The TV's side: listens on the home network, one tablet at a time. */
    class Receiver(private val listener: Listener) : Closeable {
        private var server: ServerSocket? = null
        @Volatile private var failures = 0

        /** Starts listening on [address]; returns the port, or null when there is no address. */
        fun start(address: InetAddress?): Int? {
            if (address == null) return null
            val s = ServerSocket()
            s.bind(InetSocketAddress(address, 0), 4)
            server = s
            thread(isDaemon = true, name = "pair-receiver") {
                while (!s.isClosed) {
                    val socket = runCatching { s.accept() }.getOrNull() ?: break
                    runCatching { socket.use(::serve) }.onFailure { e ->
                        listener.onFailed(e.message ?: "Bağlantı koptu.", failures)
                    }
                    if (failures >= MAX_FAILURES) {
                        close()
                        listener.onLocked()
                    }
                }
            }
            return s.localPort
        }

        override fun close() {
            runCatching { server?.close() }
            server = null
        }

        private fun serve(socket: Socket) {
            socket.soTimeout = CODE_WAIT_MS
            val input = DataInputStream(socket.getInputStream().buffered())
            val out = DataOutputStream(socket.getOutputStream().buffered())
            val hello = read(input, HELLO)
            if (hello.size != 33 || hello[0].toInt() != VERSION) {
                write(out, FAIL, "Bu sürüm desteklenmiyor; iki cihazı da güncelle.".toByteArray())
                return
            }
            val commit = hello.copyOfRange(1, 33)
            val own = keyPair()
            val ownKey = own.public.encoded
            write(out, KEY, ownKey)
            val reveal = read(input, REVEAL)
            val size = ByteBuffer.wrap(reveal, 0, 4).int
            if (size !in 1..reveal.size - 4 - 32) throw IOException("Bozuk veri.")
            val tabletKey = reveal.copyOfRange(4, 4 + size)
            val nonce = reveal.copyOfRange(4 + size, reveal.size)
            if (nonce.size != 32 || !MessageDigest.isEqual(commit, commitment(tabletKey, nonce))) throw IOException("Tablet anahtarı tutmadı.")
            val keys = keys(own, publicKey(tabletKey), transcript(commit, ownKey, tabletKey, nonce))
            listener.onCode(keys.code)
            val proof = read(input, PROOF)
            if (!MessageDigest.isEqual(proof, hmac(keys.mac, "tablet".toByteArray(), keys.code.toByteArray()))) {
                failures++
                runCatching { write(out, FAIL, "Kod yanlış.".toByteArray()) }
                throw PairException("Yanlış kod denendi ($failures/$MAX_FAILURES).")
            }
            write(out, CONFIRM, hmac(keys.mac, "tv".toByteArray()))
            val payload = open(keys.toTv, DATA, read(input, DATA))
            val refused = listener.onPayload(payload)
            write(out, DONE, seal(keys.toTablet, DONE, (refused ?: "ok").toByteArray()))
        }
    }
}
