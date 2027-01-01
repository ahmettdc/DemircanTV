package com.demircantv.core

import com.demircantv.core.phone.PhoneForm
import com.demircantv.core.phone.PhoneLogin
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneFormTest {

    private fun call(url: String, body: String? = null): Pair<Int, String> {
        val c = URI(url).toURL().openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        if (body != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream).bufferedReader().readText()
        return code to text
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    @Test
    fun thePhoneFillsTheLoginThroughTheSecretAddressOnly() {
        val got = LinkedBlockingQueue<PhoneLogin>()
        PhoneForm(onLogin = { got.put(it) }).use { form ->
            val url = form.start(InetAddress.getLoopbackAddress())!!
            assertTrue(url.matches(Regex("http://127\\.0\\.0\\.1:\\d+/[0-9a-f]{32}")), url)

            val (code, page) = call(url)
            assertEquals(200, code)
            assertTrue("name=\"pass\"" in page && "<form method=\"post\"" in page)

            // Another path, or no key: nothing.
            assertEquals(404, call(url.substringBeforeLast('/') + "/").first)
            val wrongLast = if (url.last() == '0') '1' else '0' // one character off, never the same key
            assertEquals(404, call(url.dropLast(1) + wrongLast).first)
            assertEquals(404, call(url.substringBeforeLast('/') + "/0123", "server=x").first)

            assertEquals(400, call(url, "server=&user=u").first)
            val (sent, done) = call(url, "server=${enc("http://panel.example.invalid:8080")}&user=${enc("ali veli")}&pass=${enc("p&ş=1")}")
            assertEquals(200, sent)
            assertTrue("Gönderildi" in done)
            assertEquals(PhoneLogin("http://panel.example.invalid:8080", "ali veli", "p&ş=1"), got.poll(5, TimeUnit.SECONDS))
            assertNull(got.poll())
        }
    }

    @Test
    fun closedItAnswersNoMore() {
        val form = PhoneForm(onLogin = {})
        val url = form.start(InetAddress.getLoopbackAddress())!!
        form.close()
        // The listening socket is let go once the waiting accept returns: give it a moment.
        val deadline = System.currentTimeMillis() + 3_000
        var refused = false
        while (!refused && System.currentTimeMillis() < deadline) {
            refused = runCatching { call(url) }.isFailure
            if (!refused) Thread.sleep(50)
        }
        assertTrue(refused, "still answering after close")
        assertNull(PhoneForm(onLogin = {}).start(null))
    }

    @Test
    fun keysAreRandom() {
        assertTrue(PhoneForm.randomKey() != PhoneForm.randomKey())
        assertEquals(32, PhoneForm.randomKey().length)
    }
}
