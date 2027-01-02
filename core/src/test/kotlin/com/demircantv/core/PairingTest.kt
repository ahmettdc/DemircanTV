package com.demircantv.core

import com.demircantv.core.pair.Pairing
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairingTest {

    private class Tv : Pairing.Listener {
        val codes = LinkedBlockingQueue<String>()
        val payloads = LinkedBlockingQueue<ByteArray>()
        val failures = LinkedBlockingQueue<String>()
        val locked = CountDownLatch(1)
        var refuse: String? = null
        override fun onCode(code: String) { codes.put(code) }
        override fun onPayload(payload: ByteArray): String? { payloads.put(payload); return refuse }
        override fun onFailed(message: String, failures: Int) { this.failures.put(message) }
        override fun onLocked() { locked.countDown() }
    }

    private val loopback: InetAddress = InetAddress.getLoopbackAddress()

    @Test
    fun theRightDigitsSendTheLists() {
        val tv = Tv()
        Pairing.Receiver(tv).use { receiver ->
            val port = receiver.start(loopback)!!
            val lists = """[{"name":"Ev listesi","source":"http://example.invalid/list.m3u"}]""".toByteArray()
            var asked = 0
            val result = Pairing.send("127.0.0.1", port, lists) { attempt ->
                asked = attempt
                tv.codes.poll(5, TimeUnit.SECONDS) // what the TV shows, typed on the tablet
            }
            assertEquals(Pairing.Result.Sent, result)
            assertEquals(1, asked)
            assertEquals(String(lists), String(tv.payloads.poll(5, TimeUnit.SECONDS)!!))
        }
    }

    @Test
    fun aTypoIsAskedAgainAndWrongDigitsSendNothing() {
        val tv = Tv()
        Pairing.Receiver(tv).use { receiver ->
            val port = receiver.start(loopback)!!
            // A typo first, then the right digits.
            var shown: String? = null
            val ok = Pairing.send("127.0.0.1", port, "x".toByteArray()) { attempt ->
                if (shown == null) shown = tv.codes.poll(5, TimeUnit.SECONDS)
                if (attempt == 1) wrong(shown!!) else shown
            }
            assertEquals(Pairing.Result.Sent, ok)
            assertEquals("x", String(tv.payloads.poll(5, TimeUnit.SECONDS)!!))

            // Wrong three times: the tablet gives up and tells the TV nothing it could use.
            var second: String? = null
            val result = Pairing.send("127.0.0.1", port, "secret".toByteArray()) { _ ->
                if (second == null) second = tv.codes.poll(5, TimeUnit.SECONDS) ?: error("no code from the TV")
                wrong(second!!)
            }
            assertEquals(Pairing.Result.WrongCode, result)
            assertNull(tv.payloads.poll(300, TimeUnit.MILLISECONDS))
            assertEquals("Kod eşleşmedi.", tv.failures.poll(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun theTvSaysWhyItRefused() {
        val tv = Tv().apply { refuse = "Liste okunamadı." }
        Pairing.Receiver(tv).use { receiver ->
            val port = receiver.start(loopback)!!
            val result = Pairing.send("127.0.0.1", port, "x".toByteArray()) { tv.codes.poll(5, TimeUnit.SECONDS) }
            assertEquals(Pairing.Result.Failed("Liste okunamadı."), result)
        }
    }

    /** Someone who cannot see the TV guesses the proof: three tries, then the TV stops listening. */
    @Test
    fun threeForgedProofsLockTheTv() {
        val tv = Tv()
        Pairing.Receiver(tv).use { receiver ->
            val port = receiver.start(loopback)!!
            repeat(Pairing.MAX_FAILURES) { forge(port) }
            assertTrue(tv.locked.await(5, TimeUnit.SECONDS))
            assertTrue(runCatching { Socket("127.0.0.1", port).close() }.isFailure)
        }
    }

    @Test
    fun sealedDataCannotBeChanged() {
        val key = ByteArray(32) { it.toByte() }
        val sealed = Pairing.seal(key, 6, "lists".toByteArray())
        assertEquals("lists", String(Pairing.open(key, 6, sealed)))
        sealed[sealed.size - 1] = (sealed[sealed.size - 1].toInt() xor 1).toByte()
        assertFailsWith<IOException> { Pairing.open(key, 6, sealed) }
        assertFailsWith<IOException> { Pairing.open(key, 7, Pairing.seal(key, 6, "x".toByteArray())) }
    }

    @Test
    fun bothSidesGetTheSameSixDigits() {
        val a = Pairing.keyPair()
        val b = Pairing.keyPair()
        val transcript = Pairing.sha256("t".toByteArray())
        val one = Pairing.keys(a, b.public, transcript)
        val two = Pairing.keys(b, a.public, transcript)
        assertEquals(one.code, two.code)
        assertTrue(one.code.matches(Regex("\\d{6}")))
    }

    private fun wrong(code: String) = ((code.toInt() + 1) % 1_000_000).toString().padStart(6, '0')

    /** A client that runs the exchange honestly but sends a made-up proof. */
    private fun forge(port: Int) {
        Socket("127.0.0.1", port).use { s ->
            val input = DataInputStream(s.getInputStream().buffered())
            val out = DataOutputStream(s.getOutputStream().buffered())
            val own = Pairing.keyPair()
            val key = own.public.encoded
            val nonce = Pairing.nonce()
            Pairing.write(out, Pairing.HELLO, byteArrayOf(Pairing.VERSION.toByte()) + Pairing.commitment(key, nonce))
            Pairing.read(input, Pairing.KEY)
            Pairing.write(out, Pairing.REVEAL, java.nio.ByteBuffer.allocate(4).putInt(key.size).array() + key + nonce)
            Pairing.write(out, Pairing.PROOF, ByteArray(32))
            runCatching { Pairing.read(input, Pairing.CONFIRM) }
        }
    }
}
