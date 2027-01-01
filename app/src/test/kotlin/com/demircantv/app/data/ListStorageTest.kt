package com.demircantv.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demircantv.app.FakeKeyStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.security.Security

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ListStorageTest {

    @Test
    fun listsTheKeystoreCannotOpenJustNowAreNotWrittenOver() = runBlocking {
        FakeKeyStore.install()
        val settings = SettingsStore(ApplicationProvider.getApplicationContext())
        val before = settings.playlists.first()
        val kept = PlaylistConfig("Kalan", "http://a.invalid/list.m3u", SourceKind.URL, false, id = "lkeepa")
        val added = PlaylistConfig("Yeni", "http://b.invalid/list.m3u", SourceKind.URL, false, id = "lkeepb")
        try {
            settings.savePlaylist(kept)
            // The keystore does not answer for a moment (as some devices do right after a restart).
            val keystore = Security.getProvider("AndroidKeyStore")
            Security.removeProvider("AndroidKeyStore")
            val failed = try {
                runCatching { settings.savePlaylist(added) }
            } finally {
                Security.addProvider(keystore) // the same one, with the key the lists were sealed with
            }
            assertTrue(failed.isFailure)
            assertEquals("Kayıtlı listeler şu an açılamadı; hiçbir şey değiştirilmedi. Biraz sonra yeniden dene.", failed.exceptionOrNull()?.message)
            val lists = settings.playlists.first()
            assertTrue(lists.any { it.id == kept.id })
            assertFalse(lists.any { it.id == added.id })
            assertEquals(kept.id, settings.playlist.first()?.id)
        } finally {
            settings.deletePlaylist(added.id)
            settings.deletePlaylist(kept.id)
            before.firstOrNull()?.let { settings.setActivePlaylist(it.id) }
        }
    }
}
