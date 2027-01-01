package com.demircantv.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demircantv.app.FakeKeyStore
import com.demircantv.app.ui.tablet.favoritesText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BackupTest {

    @Test
    fun aBackupBringsBackSettingsAndWithItsPasswordTheLists() = runBlocking {
        FakeKeyStore.install()
        val settings = SettingsStore(ApplicationProvider.getApplicationContext())
        val backup = Backup(settings)
        val list = PlaylistConfig("Yedek testi", "http://example.invalid/get.php?username=u&password=p", SourceKind.URL, false, id = "lbackuptest")
        val before = settings.playlists.first()
        try {
            settings.toggleFavorite("yedek-fav")
            settings.savePlaylist(list)
            settings.savePlayerPrefs(PlayerPrefs(subtitleSize = 3))

            val open = backup.write("test", password = null)
            assertFalse("no list in a backup without a password", open.contains("example.invalid"))
            val sealed = backup.write("test", "parola1".toCharArray())
            assertFalse("the lists are sealed", sealed.contains("example.invalid"))

            // Things change after the backup…
            settings.toggleFavorite("yedek-fav")
            settings.deletePlaylist(list.id)
            settings.savePlayerPrefs(PlayerPrefs())

            val parsed = backup.parse(sealed)
            assertTrue(parsed.summary.sealed)
            assertTrue(parsed.summary.lists >= 1)
            assertFalse("a wrong password restores nothing", backup.restore(parsed, "yanlis1".toCharArray()))
            assertFalse("yedek-fav" in settings.favorites.first())

            // …and come back: without the password the lists stay as they are on this device.
            assertTrue(backup.restore(backup.parse(open), null))
            assertTrue("yedek-fav" in settings.favorites.first())
            assertEquals(3, settings.playerPrefs.first().subtitleSize)
            assertFalse(settings.playlists.first().any { it.id == list.id })

            assertTrue(backup.restore(parsed, "parola1".toCharArray()))
            assertEquals(list, settings.playlists.first().first { it.id == list.id })
            assertEquals(list.id, settings.playlist.first()?.id)
        } finally {
            if ("yedek-fav" in settings.favorites.first()) settings.toggleFavorite("yedek-fav")
            settings.deletePlaylist(list.id)
            before.firstOrNull()?.let { settings.setActivePlaylist(it.id) }
            settings.savePlayerPrefs(PlayerPrefs())
        }
    }

    @Test
    fun theSummaryCountsChannelFilmAndSeriesFavouritesApart() {
        val backup = Backup(SettingsStore(ApplicationProvider.getApplicationContext()))
        val favorites = """{"k":"favorites","t":"set","v":["ch:trt1","ch:ntv","mv:abc","sr:x:7","sr:kuzey|yerli"]}"""
        val s = backup.parse("""{"app":"DemircanTV","format":1,"settings":[$favorites]}""").summary
        assertEquals(5, s.favorites)
        assertEquals(1, s.favoriteMovies)
        assertEquals(2, s.favoriteSeries)
        assertEquals("Favoriler: 2 kanal, 1 film, 2 dizi", favoritesText(s))
        assertEquals("0 favori", favoritesText(backup.parse("""{"app":"DemircanTV","format":1}""").summary))
    }

    @Test
    fun aFileThatIsNoBackupIsTurnedAway() {
        val backup = Backup(SettingsStore(ApplicationProvider.getApplicationContext()))
        val e = runCatching { backup.parse("""{"hello":1}""") }.exceptionOrNull()
        assertTrue(e is Backup.BadBackupException)
        val newer = runCatching { backup.parse("""{"app":"DemircanTV","format":99}""") }.exceptionOrNull()
        assertEquals("Bu yedek daha yeni bir sürümle alınmış. Önce uygulamayı güncelle.", newer?.message)
    }
}
