package com.demircantv.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demircantv.app.FakeKeyStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ListTransferTest {

    @Test
    fun theTvTakesWhatIsNewAndKeepsItsOwnListInUse() = runBlocking {
        FakeKeyStore.install()
        val settings = SettingsStore(ApplicationProvider.getApplicationContext())
        val tvOwn = PlaylistConfig("TV listesi", "http://tv.invalid/list.m3u", SourceKind.URL, false, id = "ltvown")
        val file = PlaylistConfig("Dosya", "content://x/list.m3u", SourceKind.FILE, false, id = "lfile1")
        try {
            // What a tablet sends: files stay on the tablet.
            settings.savePlaylist(tvOwn)
            settings.savePlaylist(file)
            val sent = JSONObject(settings.listsForTransfer())
            val names = (0 until sent.getJSONArray("lists").length()).map { sent.getJSONArray("lists").getJSONObject(it).getString("name") }
            assertTrue("TV listesi" in names)
            assertFalse("Dosya" in names)

            // What the TV takes: a new one added (its id was taken here, so it gets another), one it has skipped.
            val incoming = """{"v":1,"active":"ltvown","lists":[
                {"id":"ltvown","name":"Tablet listesi","source":"http://tablet.invalid/get.php","kind":"URL","refresh":true},
                {"id":"lsame1","name":"Aynısı","source":"http://tv.invalid/list.m3u","kind":"URL","refresh":true}]}"""
            val activeBefore = settings.playlist.first()?.id
            val added = settings.receiveLists(incoming)
            assertEquals(listOf("Tablet listesi"), added)
            val lists = settings.playlists.first()
            val fromTablet = lists.single { it.name == "Tablet listesi" }
            assertTrue(fromTablet.id != "ltvown")
            assertEquals("http://tablet.invalid/get.php", fromTablet.source)
            assertEquals(1, lists.count { it.source == "http://tv.invalid/list.m3u" })
            assertEquals(activeBefore, settings.playlist.first()?.id) // the TV's own stays in use
            assertEquals(emptyList<String>(), settings.receiveLists(incoming)) // a second time: nothing new
        } finally {
            settings.playlists.first().forEach { settings.deletePlaylist(it.id) }
        }
        assertNull(settings.playlist.first())
    }

    @Test
    fun anAddressTypedByHand() {
        assertEquals("192.168.1.20" to 41234, ListTransfer.parseAddress(" 192.168.1.20:41234 "))
        assertNull(ListTransfer.parseAddress("192.168.1.20"))
        assertNull(ListTransfer.parseAddress("192.168.1.20:99999"))
    }
}
