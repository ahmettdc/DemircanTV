package com.demircantv.app

import com.demircantv.app.data.PlaylistConfig
import com.demircantv.app.data.SourceKind
import com.demircantv.app.data.ParentalPrefs
import com.demircantv.app.ui.SettingsSection
import com.demircantv.app.ui.HomeTab
import com.demircantv.app.ui.Screen
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextReplacement
import com.demircantv.core.library.CategoryEdits
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.SavedStateHandle
import android.content.ActivityNotFoundException
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performSemanticsAction
import com.demircantv.app.ui.tablet.NO_FILE_PICKER
import com.demircantv.app.ui.tablet.openOutside
import com.demircantv.app.ui.tablet.phoneFormAddress
import com.demircantv.core.library.PinCode
import org.robolectric.shadows.ShadowToast
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demircantv.app.ui.MainViewModel
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertFalse
import org.robolectric.Shadows.shadowOf
import android.Manifest
import com.demircantv.core.epg.Programme
import com.demircantv.core.epg.Guide
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Starts the real app on the JVM (Robolectric) at the tablet's size and walks through every screen
 * that needs no network. Catches crashes at start-up and in layout; writes a picture of each screen
 * to app/build/screenshots/ so they can be compared with the design canvas.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-mdpi")
class LaunchTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val vm: MainViewModel get() = ViewModelProvider(compose.activity)[MainViewModel::class.java]

    @Test
    fun firstLaunchAsksForAList() {
        waitFor("Liste ekle")
        compose.onNodeWithText("Kaydet ve yükle").assertIsNotEnabled()
        shot("25-ilk-acilis")

        compose.onNodeWithText("M3U adresi").performTextInput("http://example.invalid/get.php?username=u&password=p")
        compose.onNodeWithText("Kaydet ve yükle").assertIsEnabled()
        compose.onNodeWithText("✓ Adres geçerli görünüyor").assertExists()
    }

    @Test
    fun xtreamTakesTheLoginFromAPastedAddress() {
        waitFor("Liste ekle")
        compose.onNodeWithText("Xtream").performClick()
        compose.onNodeWithText("Kaydet ve yükle").assertIsNotEnabled()
        compose.onNodeWithText("Sunucu adresi").performTextInput("http://panel.example.invalid:8080/get.php?username=u1&password=p1&type=m3u_plus")
        compose.onNodeWithText("✓ Sunucu: http://panel.example.invalid:8080").assertExists()
        compose.onNodeWithText("Kaydet ve yükle").assertIsEnabled()
        shot("25-xtream")
    }

    @Test
    fun everyTabDrawsTheLibrary() {
        waitFor("Liste ekle")
        File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
        val loaded = runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(PlaylistConfig("Test", "http://example.invalid/list.m3u", SourceKind.URL, false)) }
        assertTrue("sample list should load", loaded)
        val lib = vm.library.value!!
        assertEquals(4, lib.channels.size) // the two TRT 1 entries become one channel
        assertEquals(2, lib.movies.size)
        assertEquals(1, lib.series.size)

        compose.runOnUiThread { vm.finishImport() }
        waitFor("Show TV") // not "Listeden bir kanal seç": the settings store outlives a test, so an earlier test's last channel may start
        compose.onNodeWithText("Ulusal · 2 kaynak").assertExists()
        shot("20-canli-tv")

        compose.onNodeWithText("Filmler").performClick()
        waitFor("2 film")
        shot("22-filmler")

        compose.onNodeWithText("Diziler").performClick()
        waitFor("1 dizi")
        shot("diziler")

        compose.onNodeWithText("2 sezon · 3 bölüm").performClick()
        waitFor("2. Sezon")
        shot("29-dizi-detayi")
        compose.onNodeWithText("2. Sezon").performClick()
        waitFor("B1 · Bölüm 1")
        compose.runOnUiThread { vm.back() }

        waitFor("Ayarlar")
        compose.onNodeWithText("Ayarlar").performClick()
        waitFor("Kategoriler")
        shot("17-ayarlar")
        compose.onNodeWithText("Oynatıcı").performClick()
        waitFor("Kaldığın yerden devam")
        shot("17-oynatici-ayarlari")
        compose.onNodeWithText("Hakkında").performClick()
        waitFor("Sürüm ${BuildConfig.VERSION_NAME}")
        waitFor("Bu deneme derlemesi", substring = true) // the test build is a debug build: no update
        shot("18-hakkinda")
    }

    @Test
    fun ownCategoriesAndHiddenGroups() {
        waitFor("Liste ekle")
        loadSample()
        val settings = (compose.activity.application as DemircanApp).container.settings
        fun groupsOf(name: String) = vm.library.value!!.channels.first { it.name == name }.groups
        try {
            // A long press on Show TV (in Ulusal): put it into a new category, "Formula 1".
            channelRow("Show TV").performTouchInput { longClick() }
            waitFor("Kategoriler")
            compose.onNodeWithText("Kategoriler").performClick()
            waitFor("“Show TV” hangi gruplarda görünsün?", substring = true)
            compose.onNodeWithText("Yeni kategori").performTextInput("Formula 1")
            compose.onNodeWithText("Ekle").performClick()
            compose.waitUntil(10_000) { groupsOf("Show TV") == listOf("Ulusal", "Formula 1") }
            shot("20-kategori-sec")
            compose.onNodeWithText("Tamam").performClick()
            compose.onNodeWithText("Kapat").performClick()

            // Its chip lists Show TV only; Ulusal still has it too.
            chip("Formula 1").performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Habertürk") and isChannelRow()).fetchSemanticsNodes().isEmpty() }
            val rows = compose.onAllNodes(isChannelRow()).fetchSemanticsNodes().map { it.config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString("|") }
            assertEquals(rows.toString(), 1, rows.size)
            shot("20-kendi-kategori")

            // Settings › Kategoriler: take TRT 1 out of Ulusal, then undo it.
            compose.onNodeWithText("Ayarlar").performClick()
            compose.onNodeWithText("Kategoriler").performClick()
            waitFor("Kendi kategorilerin")
            waitFor("1 kanal")
            shot("17-kategoriler")
            compose.onAllNodesWithText("Kanallar")[1].performClick() // [0]: Formula 1, [1]: Ulusal
            waitFor("Ulusal · kanallar")
            compose.onNode(hasText("TRT 1") and hasAnyAncestor(isDialog())).performClick()
            compose.waitUntil(10_000) { groupsOf("TRT 1").isEmpty() }
            compose.onNodeWithText("Bitti").performClick()
            waitFor("elle: 1 kanal çıkarıldı", substring = true)
            compose.onNodeWithText("Listedeki haline dön").performClick()
            waitFor("“Ulusal” listedeki haline dönsün mü?") // asked first: it undoes every change by hand
            compose.onNodeWithText("Dön").performClick()
            compose.waitUntil(10_000) { groupsOf("TRT 1") == listOf("Ulusal") }

            // Rename, then delete: the channel stays in its own group.
            compose.onNodeWithText("Adını değiştir").performClick()
            compose.onNode(hasText("Formula 1") and hasAnyAncestor(isDialog()) and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)).performTextReplacement("F1")
            compose.onNodeWithText("Kaydet").performClick()
            compose.waitUntil(10_000) { groupsOf("Show TV") == listOf("Ulusal", "F1") }
            compose.onNodeWithText("Sil").performClick()
            compose.onNode(hasText("Sil") and hasAnyAncestor(isDialog())).performClick()
            compose.waitUntil(10_000) { groupsOf("Show TV") == listOf("Ulusal") && vm.categories.value!!.custom.isEmpty() }

            // Hiding Haber takes its channels away; showing it brings them back.
            compose.onNodeWithText("Haber").performClick()
            compose.waitUntil(10_000) { vm.library.value!!.channels.none { it.name == "NTV" } }
            compose.onNodeWithText("Haber").performClick()
            compose.waitUntil(10_000) { vm.library.value!!.channels.size == 4 }
        } finally {
            // The settings store outlives the test: leave no choice behind for the next one.
            compose.runOnUiThread {
                vm.categories.value?.custom?.forEach(vm::deleteCategory)
                vm.resetCategory("Ulusal")
            }
            offMain {
                settings.setGroupHidden("Haber", false)
                withTimeoutOrNull(5_000) { settings.categories.first { it == CategoryEdits() } }
            }
        }
    }

    @Test
    fun parentalLockAsksForThePinAndCanHide() {
        waitFor("Liste ekle")
        loadSample()
        val settings = (compose.activity.application as DemircanApp).container.settings
        val editable = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)
        try {
            // A PIN, then Haber locked.
            compose.onNodeWithText("Ayarlar").performClick()
            compose.onNodeWithText("Ebeveyn kilidi").performClick()
            waitFor("PIN koy")
            compose.onNodeWithText("PIN koy").performClick()
            compose.onNode(hasText("Yeni PIN") and editable).performTextInput("1234")
            compose.onNode(hasText("Yeni PIN (tekrar)") and editable).performTextInput("1234")
            compose.onNodeWithText("Kaydet").performClick()
            compose.waitUntil(10_000) { vm.parental.value.hasPin }
            waitFor("Kilitli gruplar · 0")
            compose.onNodeWithText("Haber").performClick()
            compose.waitUntil(10_000) { vm.parental.value.locked == setOf("Haber") }
            shot("17-ebeveyn-kilidi")
            compose.onNodeWithText("Şimdi kilitle").performClick()
            waitFor("Değiştirmek için PIN gir.")

            // A Haber channel asks for the PIN: a wrong one does not open it, the right one does.
            compose.onNodeWithText("Canlı TV").performClick()
            waitFor("Kilitli", description = true)
            channelRow("NTV").performClick()
            waitFor("“NTV” kilitli bir grupta.")
            shot("pin-sor")
            val pinField = hasText("PIN") and editable and hasAnyAncestor(isDialog())
            compose.onNode(pinField).performTextInput("0000")
            waitFor("PIN yanlış. Yeniden dene.")
            compose.onNode(pinField).performTextInput("1234")
            compose.waitUntil(10_000) { vm.player.ui.value.title == "NTV" }
            assertTrue(vm.unlocked)

            // Hidden while locked: not listed, not found; locking again stops it playing.
            compose.onNodeWithText("Ayarlar").performClick()
            waitFor("Kilitliler listede görünmesin")
            compose.onNodeWithText("Kilitliler listede görünmesin").performClick()
            compose.waitUntil(10_000) { vm.parental.value.hideLocked }
            compose.onNodeWithText("Şimdi kilitle").performClick()
            compose.waitUntil(10_000) {
                vm.library.value!!.channels.none { it.name == "NTV" } && vm.fullLibrary.value!!.channels.any { it.name == "NTV" }
            }
            assertEquals(null, vm.currentChannelId)
        } finally {
            // The settings store outlives the test: leave no PIN behind for the next one.
            compose.runOnUiThread { vm.removePin(); vm.setHideLocked(false) }
            offMain {
                settings.setPin(null)
                settings.setHideLocked(false)
                withTimeoutOrNull(5_000) { settings.parental.first { it == ParentalPrefs() } }
            }
        }
    }

    @Test
    fun severalListsCanBeSwitchedAndDeleted() {
        FakeKeyStore.install() // the lists are saved encrypted
        waitFor("Liste ekle")
        loadSample()
        val settings = (compose.activity.application as DemircanApp).container.settings
        val second = PlaylistConfig("Yedek liste", "http://b.invalid/list.m3u", SourceKind.URL, false, id = "ltest")
        val secondDir = File(compose.activity.filesDir, "lists/ltest").apply { mkdirs() }
        File(secondDir, "playlist.m3u").writeText(SAMPLE_B)
        fun names() = vm.library.value!!.channels.map { it.name }
        try {
            offMain {
                settings.savePlaylist(PlaylistConfig("Ev listesi", "http://example.invalid/list.m3u", SourceKind.URL, false))
                settings.savePlaylist(second)
                settings.setActivePlaylist(PlaylistConfig.MAIN_ID)
            }
            compose.waitUntil(10_000) { vm.playlists.value.size == 2 && vm.playlist.value?.id == PlaylistConfig.MAIN_ID }

            compose.onNodeWithText("Ayarlar").performClick()
            compose.runOnUiThread { vm.settingsSection = SettingsSection.LISTS }
            waitFor("Yedek liste")
            waitFor("Etkin")
            shot("17-listeler")

            // The other list's saved copy opens at once.
            compose.onNodeWithText("Bu listeye geç").performClick()
            compose.waitUntil(10_000) { vm.playlist.value?.id == "ltest" && names() == listOf("Deneme Kanalı") }

            // Deleting the list in use goes back to the other one and removes its copy.
            compose.onAllNodesWithText("Sil")[0].performClick() // the list in use is first
            waitFor("“Yedek liste” silinsin mi?")
            compose.onNode(hasText("Sil") and hasAnyAncestor(isDialog())).performClick()
            compose.waitUntil(10_000) { vm.playlists.value.size == 1 && vm.playlist.value?.id == PlaylistConfig.MAIN_ID && "Show TV" in names() }
            compose.waitUntil(10_000) { !secondDir.exists() }

            // "+ Liste ekle" opens an empty form for a new list.
            compose.onNodeWithText("+ Liste ekle").performClick()
            waitFor("Kaydet ve yükle")
            compose.onNode(hasText("Liste 2") and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)).assertExists()
            assertEquals(null, vm.editingList)

            // "Düzenle" opens the form with the list in use, not with the new list's fields.
            compose.runOnUiThread { vm.back() }
            waitFor("Düzenle")
            compose.onNodeWithText("Düzenle").performClick()
            waitFor("Listeyi düzenle")
            compose.onNode(hasText("Ev listesi") and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)).assertExists()
            compose.runOnUiThread { vm.back() }
        } finally {
            // The settings store outlives the test: the next test starts with no list.
            offMain {
                settings.playlists.first().forEach { settings.deletePlaylist(it.id) }
                withTimeoutOrNull(5_000) { settings.playlists.first { it.isEmpty() } }
            }
            secondDir.deleteRecursively()
        }
    }

    @Test
    fun theStartScreenOffersLiveFilmsAndSeries() {
        waitFor("Liste ekle")
        loadSample()
        // Back from the tabs goes to the choice a fresh start opens on.
        compose.runOnUiThread { vm.back() }
        waitFor("Ne izleyelim?")
        waitFor("4 kanal")
        shot("00-giris")
        compose.onNodeWithText("Filmler").performClick()
        compose.waitUntil(5_000) { vm.screen == Screen.Home && vm.tab == HomeTab.MOVIES }
        waitFor("2 film")
        compose.runOnUiThread { vm.back() }
        waitFor("Ne izleyelim?")
        compose.onNodeWithText("Diziler").performClick()
        compose.waitUntil(5_000) { vm.screen == Screen.Home && vm.tab == HomeTab.SERIES }
        compose.runOnUiThread { vm.back() }
        waitFor("Ne izleyelim?")
        compose.onNodeWithText("Canlı TV").performClick()
        compose.waitUntil(5_000) { vm.screen == Screen.Home && vm.tab == HomeTab.LIVE }
        waitFor("Show TV")
    }

    @Test
    fun theStartScreenGoesOnWhereYouLeftOff() {
        waitFor("Liste ekle")
        loadSample()
        val settings = (compose.activity.application as DemircanApp).container.settings
        val lib = vm.library.value!!
        val film = lib.movies.first { it.title == "Kara Şövalye" }
        try {
            fun channel(name: String) = lib.channels.first { it.name == name }
            compose.runOnUiThread { vm.playChannel(channel("NTV")) }
            compose.waitUntil(5_000) { vm.recentChannels.value.firstOrNull() == channel("NTV").id }
            compose.runOnUiThread { vm.playChannel(channel("Show TV")) }
            compose.waitUntil(5_000) { vm.recentChannels.value.firstOrNull() == channel("Show TV").id }
            // The channel watched before, one tap away; pressed again, back.
            assertEquals("NTV", vm.previousChannel()?.name)
            waitFor("Son izlenenler")
            compose.runOnUiThread { vm.playPrevious() }
            compose.waitUntil(5_000) { vm.currentChannelId == channel("NTV").id }
            // On a thread of its own, as the other tests do: a write waited for on the main thread can stall the store.
            offMain { settings.saveProgress(film.id, 30 * 60_000L, 150 * 60_000L) }

            compose.runOnUiThread { vm.back() }
            waitFor("İzlemeye devam et")
            waitFor("Son izlenen kanallar")
            waitFor("2 sa kaldı")
            shot("00-giris-devam")

            // Its ✕ asks the same question as a long press.
            compose.onNodeWithContentDescription("“Kara Şövalye” satırdan kaldır").performClick()
            waitFor("“Kara Şövalye” satırdan kaldırılsın mı?")
            compose.onNodeWithText("Vazgeç").performClick()
            // A long press takes the row off; where it was left is kept.
            compose.onNodeWithText("2 sa kaldı").performTouchInput { longClick() }
            waitFor("“Kara Şövalye” satırdan kaldırılsın mı?")
            compose.onNodeWithText("Kaldır").performClick()
            // Other tests may have left films part way: only this one goes.
            compose.waitUntil(5_000) { compose.onAllNodesWithText("2 sa kaldı").fetchSemanticsNodes().isEmpty() }
            assertEquals(30 * 60_000L, vm.watchProgress.value[film.id]?.positionMs)

            // A recent channel plays in the live tab.
            compose.onAllNodes(hasText("Show TV") and hasClickAction())[0].performClick()
            compose.waitUntil(5_000) { vm.screen == Screen.Home && vm.tab == HomeTab.LIVE && vm.currentChannelId == channel("Show TV").id }
        } finally {
            offMain { withTimeoutOrNull(5_000) { settings.saveProgress(film.id, 0, 150 * 60_000L) } }
        }
    }

    @Test
    fun theSleepTimerStopsPlayback() {
        waitFor("Liste ekle")
        loadSample()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        waitFor("Uyku zamanlayıcısı", description = true)
        compose.onNodeWithContentDescription("Uyku zamanlayıcısı").performClick()
        waitFor("Seçtiğin süre dolunca", substring = true)
        shot("21-uyku")
        compose.onNodeWithText("30 dk").performClick()
        waitFor("Uyku · 30 dk")
        assertTrue(vm.sleepAt != null)
        compose.runOnUiThread { vm.sleepNow() }
        compose.waitUntil(5_000) { !vm.player.ui.value.active }
        assertEquals(null, vm.sleepAt)
        assertTrue(compose.onAllNodesWithText("Uyku · ", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun backupAndPlayerChoicesInSettings() {
        waitFor("Liste ekle")
        loadSample()
        compose.onNodeWithText("Ayarlar").performClick()
        compose.onNodeWithText("Yedek").performClick()
        waitFor("Yedek dosyası oluştur")
        compose.onNodeWithText("Yedek dosyası oluştur").assertIsEnabled()
        compose.onNodeWithText("Listeleri ve PIN'i de ekle").performClick()
        waitFor("Şifre (tekrar)")
        compose.onNodeWithText("Yedek dosyası oluştur").assertIsNotEnabled()
        compose.onNodeWithText("Yedek şifresi (en az 10 karakter)").performTextInput("parola1234")
        compose.onNodeWithText("Şifre (tekrar)").performTextInput("parola1235")
        waitFor("İki şifre aynı değil.")
        compose.onNodeWithText("Yedek dosyası oluştur").assertIsNotEnabled()
        shot("17-yedek")

        compose.onNodeWithText("Oynatıcı").performClick()
        waitFor("Altyazı boyutu")
        shot("17-oynatici-ayarlari-2")
    }

    @Test
    fun theGuideShowsWhatIsOnInTheListThePlayerAndItsOwnTab() {
        waitFor("Liste ekle")
        loadSample()
        val epg = (compose.activity.application as DemircanApp).container.epg
        val listId = vm.playlist.value?.id ?: PlaylistConfig.MAIN_ID
        val now = System.currentTimeMillis()
        val half = 30 * 60_000L
        val start = now - now % half
        val byName = vm.library.value!!.channels.associateBy { it.name }
        val morning = Programme(start - 5 * half, start - 2 * half, "Sabah Kuşağı")
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val guide = Guide.of(
            mapOf(
                byName.getValue("TRT 1").id to listOf(
                    morning,
                    Programme(start - 2 * half, start + half, "Ana Haber", description = "Günün önemli gelişmeleri ve hava durumu.", category = "Haber"),
                    Programme(start + half, start + 4 * half, "Kuruluş Osman", subtitle = "152. Bölüm", category = "Dizi"),
                    Programme(start + 4 * half, start + 7 * half, "Gece Sineması"),
                ),
                byName.getValue("Show TV").id to listOf(Programme(start - half, start + 2 * half, "Gündem Özel"), Programme(start + 2 * half, start + 5 * half, "Film: Yol")),
                byName.getValue("NTV").id to listOf(Programme(start - 3 * half, start + half, "NTV Haber"), Programme(start + half, start + 3 * half, "Spor Gündemi")),
            ),
            now,
        )
        runBlocking { epg.showForTest(listId, guide) }
        try {
            waitFor("Ana Haber")
            compose.runOnUiThread { vm.playChannel(byName.getValue("TRT 1")) }
            waitFor("Kuruluş Osman", substring = true)
            shot("20-canli-rehber")

            compose.onNodeWithText("Şimdi").performClick()
            waitFor("Günün önemli gelişmeleri ve hava durumu.")
            shot("20-program")
            compose.onNodeWithText("Kapat").performClick()

            compose.onNodeWithText("Rehber").performClick()
            waitFor("Rehberi olanlar", substring = true)
            waitFor("Spor Gündemi")
            shot("26-rehber")
            compose.onNodeWithText("Kuruluş Osman").performClick()
            waitFor("Kanalı aç")
            compose.onNodeWithText("Hatırlat").performClick()
            waitFor("Hatırlatmayı kaldır")
            shot("26-hatirlat")
            compose.onNodeWithText("Kapat").performClick()
            waitFor("Hatırlatma var", description = true)

            compose.runOnUiThread {
                vm.settingsSection = SettingsSection.GUIDE
                vm.tab = HomeTab.SETTINGS
            }
            waitFor("Saat farkı")
            waitFor("“Kuruluş Osman” hatırlatmasını kaldır", description = true)
            shot("17-rehber")

            // A programme that has ended plays from the channel's archive.
            compose.runOnUiThread { vm.programmeInfo = MainViewModel.ProgrammeInfo(byName.getValue("TRT 1"), morning) }
            waitFor("Geçmişten izle")
            shot("20-gecmis-yayin")
            compose.onNodeWithText("Geçmişten izle").performClick()
            compose.waitUntil(5_000) { vm.player.ui.value.title == "TRT 1 · Sabah Kuşağı" }
            assertFalse(vm.player.ui.value.isLive)
        } finally {
            compose.runOnUiThread { vm.reminders.value.forEach(vm::removeReminder) }
            compose.waitUntil(5_000) { vm.reminders.value.isEmpty() }
            runBlocking { epg.showForTest(listId, Guide.EMPTY) }
            compose.runOnUiThread {
                vm.settingsSection = null
                vm.tab = HomeTab.LIVE
            }
        }
    }

    @Test
    fun theTechnicalDetailsShowOverThePicture() {
        waitFor("Liste ekle")
        loadSample()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }, fullscreen = true) }
        dismissGestureHelp()
        waitFor("Diğer seçenekler", description = true)
        compose.onNodeWithContentDescription("Diğer seçenekler").performClick()
        waitFor("Teknik bilgi")
        compose.onNodeWithText("Teknik bilgi").performClick()
        waitFor("Düşen kare")
        waitFor("Ekran") // the screen's refresh rate, and whether it fits the video
        shot("21-teknik-bilgi")
        compose.runOnUiThread { vm.statsOn = false }
    }

    @Test
    fun largeTextGrowsTheRowsInsteadOfCuttingThem() {
        waitFor("Liste ekle")
        loadSample()
        try {
            RuntimeEnvironment.setFontScale(1.3f)
            compose.activityRule.scenario.recreate()
            waitFor("Show TV")
            compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
            waitFor("CANLI")
            shot("20-buyuk-yazi")
            // A dense row is 52 dp; at 1.3 its two lines need more, and the row takes it.
            val density = compose.activity.resources.displayMetrics.density
            val row = channelRow("Habertürk").fetchSemanticsNode()
            val texts = compose.onAllNodes(hasText("Habertürk") and hasAnyAncestor(isChannelRow()), useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue("row ${row.boundsInRoot.height / density} dp", row.boundsInRoot.height / density >= 64f)
            assertTrue(texts.all { it.boundsInRoot.bottom <= row.boundsInRoot.bottom + 0.5f })
        } finally {
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test
    fun theFullScreenPlayerAnswersTouch() {
        waitFor("Liste ekle")
        loadSample()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }, fullscreen = true) }
        dismissGestureHelp()
        waitFor("Kanallar", description = true)
        shot("21-oynatici")

        // The drawer: channels beside the picture.
        compose.onNodeWithContentDescription("Kanallar").performClick()
        waitFor("Dokun: aç · basılı tut: seçenekler · yayın arkada sürer")
        shot("21-kanallar")
        compose.onNodeWithText("Habertürk").performClick()
        compose.waitForIdle()
        assertEquals("Habertürk", vm.player.ui.value.title)
        compose.onNodeWithContentDescription("Kanalları kapat").performClick()
        compose.waitForIdle()

        // A swipe to the left: next channel (round the list: after Habertürk comes TRT 1).
        compose.onRoot().performTouchInput { swipeLeft(startX = width * 0.9f, endX = width * 0.2f) }
        compose.waitForIdle()
        assertEquals("TRT 1", vm.player.ui.value.title)

        // Up on the left half: brighter.
        compose.onRoot().performTouchInput { swipe(Offset(width * 0.2f, height * 0.85f), Offset(width * 0.2f, height * 0.35f), 400) }
        compose.waitForIdle()
        assertTrue(compose.activity.window.attributes.screenBrightness >= 0.5f)

        // Two fingers apart: the picture fills the screen.
        compose.onRoot().performTouchInput {
            pinch(center - Offset(40f, 0f), center - Offset(260f, 0f), center + Offset(40f, 0f), center + Offset(260f, 0f))
        }
        compose.waitForIdle()
        assertTrue(vm.fillVideo)

        // Locked: swipes do nothing until the note is tapped.
        compose.runOnUiThread { vm.fillVideo = false }
        if (compose.onAllNodesWithContentDescription("Ekranı kilitle").fetchSemanticsNodes().isEmpty()) {
            compose.onRoot().performTouchInput { click(Offset(width * 0.5f, height * 0.7f)) }
        }
        compose.onNodeWithContentDescription("Ekranı kilitle").performClick()
        waitFor("Ekran kilitli · açmak için dokun")
        shot("21-kilit")
        compose.onRoot().performTouchInput { swipeLeft(startX = width * 0.9f, endX = width * 0.2f) }
        compose.waitForIdle()
        assertEquals("TRT 1", vm.player.ui.value.title)
        compose.onNodeWithText("Ekran kilitli · açmak için dokun").performClick()
        waitFor("Geri", description = true)
    }

    @Test
    fun aMergedChannelsSourcesCanBeOrderedAndSplit() {
        waitFor("Liste ekle")
        File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
        runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(PlaylistConfig("Test", "http://example.invalid/list.m3u", SourceKind.URL, false)) }
        compose.runOnUiThread { vm.finishImport() }
        waitFor("Show TV") // not "Listeden bir kanal seç": the settings store outlives a test, so an earlier test's last channel may start
        // That channel may be this one, and a tap on the channel playing does not start it again.
        compose.runOnUiThread { vm.stopPlayback() }

        compose.onNodeWithText("Ulusal · 2 kaynak").performClick()
        waitFor("1/2 kaynak", substring = true)
        val channel = vm.library.value!!.channels.first { it.id == vm.currentChannelId }
        assertEquals(listOf("TR: TRT 1 FHD", "TR: TRT 1 HD"), vm.player.ui.value.sources.map { it.name })

        compose.onNodeWithText("1/2 kaynak", substring = true).performClick()
        waitFor("Kaynaklar")
        shot("19-kaynaklar")

        // Move the HD copy up: it is tried first from now on, the FHD copy goes on playing.
        val hd = vm.player.ui.value.sources[1].key
        compose.onAllNodesWithContentDescription("Önceliği yükselt")[1].performClick()
        compose.waitUntil(5_000) { vm.sourceOrder.value[channel.id]?.firstOrNull() == hd }
        assertEquals(listOf("TR: TRT 1 HD", "TR: TRT 1 FHD"), vm.player.ui.value.sources.map { it.name })
        assertEquals(1, vm.player.ui.value.sourceIndex)

        // Play the HD copy by hand.
        compose.onNodeWithText("TR: TRT 1 HD").performClick()
        compose.waitForIdle()
        assertEquals(0, vm.player.ui.value.sourceIndex)
        assertTrue(vm.player.ui.value.manual)
        assertTrue(compose.onAllNodesWithText("Kaynaklar").fetchSemanticsNodes().isEmpty())

        // Next time the channel starts, the HD copy goes first. (A tap on the channel playing does not start it again.)
        compose.runOnUiThread {
            vm.playChannel(channel)
            assertTrue(vm.player.ui.value.manual)
            vm.stopPlayback()
            vm.playChannel(channel)
        }
        assertEquals(listOf("TR: TRT 1 HD", "TR: TRT 1 FHD"), vm.player.ui.value.sources.map { it.name })
        assertEquals(false, vm.player.ui.value.manual)

        // "Ayrı kanal yap": the HD copy becomes a channel of its own, until it is put back.
        compose.onNodeWithText("1/2 kaynak", substring = true).performClick()
        waitFor("Kaynaklar")
        compose.onAllNodesWithText("Ayrı kanal yap")[0].performClick()
        waitFor("ayrı kanal oldu", substring = true)
        compose.waitUntil(10_000) { vm.library.value!!.channels.any { it.name == "TRT 1 HD" } }
        assertEquals(1, vm.library.value!!.channels.first { it.id == channel.id }.sources.size)
        compose.onNodeWithText("Kapat").performClick()
        val split = vm.library.value!!.channels.first { it.name == "TRT 1 HD" }
        compose.runOnUiThread {
            vm.unsplit(split)
            vm.resetSourceOrder(vm.library.value!!.channels.first { it.id == channel.id })
        }
        compose.waitUntil(10_000) { vm.library.value!!.channels.first { it.id == channel.id }.sources.size == 2 && vm.sourceOrder.value[channel.id] == null }
    }

    @Test
    fun filmsOfferAudioAndSubtitleChoices() {
        waitFor("Liste ekle")
        File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
        runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(PlaylistConfig("Test", "http://example.invalid/list.m3u", SourceKind.URL, false)) }
        compose.runOnUiThread { vm.finishImport() }
        waitFor("Show TV") // not "Listeden bir kanal seç": the settings store outlives a test, so an earlier test's last channel may start
        compose.runOnUiThread { vm.playMovie(vm.library.value!!.movies.first()) }
        dismissGestureHelp()
        compose.onNodeWithContentDescription("Ses ve altyazı").performClick()
        waitFor("Cihazdan altyazı ekle")
        compose.onNodeWithText("Kapalı").assertExists()
        shot("ses-altyazi")
    }

    @Test
    fun leavingTheAppStopsALiveStreamAndBringsItBack() {
        waitFor("Liste ekle")
        loadSample()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        compose.waitForIdle()
        compose.runOnUiThread { assertEquals(1, vm.player.player.mediaItemCount) }

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED) // onStop
        compose.runOnUiThread { assertEquals(0, vm.player.player.mediaItemCount) } // no hidden sound, no held connection

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.runOnUiThread {
            assertEquals(1, vm.player.player.mediaItemCount)
            assertTrue(vm.player.player.playWhenReady)
        }
    }

    @Test
    fun aFilmContinuesWhereItWasLeft() {
        waitFor("Liste ekle")
        loadSample()
        val film = vm.library.value!!.movies.first()
        val settings = (compose.activity.application as DemircanApp).container.settings
        // Off the main thread: the test runs on it, and the store's writes must not wait for it.
        offMain { settings.saveProgress(film.id, positionMs = 25 * 60_000L, durationMs = 100 * 60_000L) }
        compose.waitUntil(5_000) { vm.watchProgress.value.containsKey(film.id) }

        compose.runOnUiThread { vm.playMovie(film) }
        dismissGestureHelp()
        waitFor("Kaldığın yerden: 24:55")
        assertEquals(24 * 60_000L + 55_000L, vm.player.ui.value.resumedFromMs)
        shot("kaldigin-yerden")
        compose.onNodeWithText("Baştan başla").performClick()
        compose.waitForIdle()
        assertEquals(null, vm.player.ui.value.resumedFromMs)
    }

    @Test
    fun seriesCanBeAddedToFavourites() {
        waitFor("Liste ekle")
        loadSample()
        val series = vm.library.value!!.series.first()
        val settings = (compose.activity.application as DemircanApp).container.settings
        suspend fun takeOff() {
            if (series.id in settings.favorites.first()) settings.toggleFavorite(series.id)
        }
        // The settings store outlives a test: start with the series off the favourites.
        offMain { takeOff() }
        compose.waitUntil(5_000) { series.id !in vm.favorites.value }
        try {
            compose.runOnUiThread { vm.tab = HomeTab.SERIES }
            waitFor("1 dizi")
            chip("Favoriler").performClick()
            waitFor("Henüz favori dizi yok. Bir dizinin afişindeki yıldıza dokun.")
            chip("Tümü").performClick()

            // The star on the poster.
            waitFor("Kuzey Güney: favorilere ekle", description = true) // the list is filtered off the main thread
            compose.onNodeWithContentDescription("Kuzey Güney: favorilere ekle").performClick()
            compose.waitUntil(5_000) { series.id in vm.favorites.value }
            waitFor("Kuzey Güney: favorilerden çıkar", description = true)
            chip("Favoriler").performClick()
            waitFor("1 / 1 dizi")
            shot("diziler-favoriler")

            // The series' own page shows it, and takes it off again.
            compose.onNodeWithText("2 sezon · 3 bölüm").performClick()
            waitFor("Favorilerde")
            shot("29-dizi-favori")
            compose.onNodeWithText("Favorilerde").performClick()
            compose.waitUntil(5_000) { series.id !in vm.favorites.value }
            waitFor("Favorilere ekle")
            compose.onNodeWithText("Favorilere ekle").performClick()
            compose.waitUntil(5_000) { series.id in vm.favorites.value }

            // A long press on the poster offers it too.
            compose.runOnUiThread { vm.back() }
            waitFor("1 / 1 dizi")
            compose.onNodeWithText("2 sezon · 3 bölüm").performTouchInput { longClick() }
            waitFor("Favorilerden çıkar")
            compose.onNodeWithText("Favorilerden çıkar").performClick()
            compose.waitUntil(5_000) { series.id !in vm.favorites.value }
            waitFor("Henüz favori dizi yok. Bir dizinin afişindeki yıldıza dokun.")
        } finally {
            offMain { takeOff() }
        }
    }

    @Test
    fun filmsHaveFavouritesOfTheirOwn() {
        waitFor("Liste ekle")
        loadSample()
        val lib = vm.library.value!!
        val film = lib.movies.first { it.title == "Kara Şövalye" }
        val other = lib.movies.first { it.title == "Kış Uykusu" }
        val settings = (compose.activity.application as DemircanApp).container.settings
        val ids = listOf(film.id, other.id, lib.series.first().id)
        suspend fun takeOff() {
            val now = settings.favorites.first()
            ids.filter { it in now }.forEach { settings.toggleFavorite(it) }
        }
        // The settings store outlives a test: start with none of them among the favourites.
        offMain { takeOff() }
        compose.waitUntil(5_000) { ids.none { it in vm.favorites.value } }
        try {
            compose.runOnUiThread { vm.tab = HomeTab.MOVIES }
            waitFor("2 film")
            chip("Favoriler").performClick()
            waitFor("Henüz favori film yok. Bir filmin afişindeki yıldıza dokun.")
            chip("Tümü").performClick()

            // The star on the poster, and the long press next to the watched mark.
            waitFor("Kara Şövalye: favorilere ekle", description = true) // the list is filtered off the main thread
            compose.onNodeWithContentDescription("Kara Şövalye: favorilere ekle").performClick()
            compose.waitUntil(5_000) { film.id in vm.favorites.value }
            compose.onNodeWithText("Kış Uykusu").performTouchInput { longClick() }
            waitFor("Favorilere ekle")
            waitFor("İzlendi olarak işaretle")
            shot("22-film-menusu")
            compose.onNodeWithText("Favorilere ekle").performClick()
            compose.waitUntil(5_000) { other.id in vm.favorites.value }
            chip("Favoriler").performClick()
            waitFor("2 / 2 film")
            shot("22-filmler-favoriler")
            compose.onNodeWithContentDescription("Kış Uykusu: favorilerden çıkar").performClick()
            compose.waitUntil(5_000) { other.id !in vm.favorites.value }
            waitFor("1 / 2 film")

            // Each tab keeps its own favourites: the film is neither among the series nor the channels.
            compose.runOnUiThread { vm.tab = HomeTab.SERIES }
            waitFor("1 dizi")
            chip("Favoriler").performClick()
            waitFor("Henüz favori dizi yok. Bir dizinin afişindeki yıldıza dokun.")
            compose.runOnUiThread { vm.tab = HomeTab.LIVE }
            waitFor("Show TV")
            chip("Favoriler").performClick()
            waitFor("Henüz favori yok. Bir kanalın yanındaki yıldıza dokun.")
        } finally {
            offMain { takeOff() }
        }
    }

    @Test
    fun episodesShowWhatWasWatchedAndWhatComesNext() {
        waitFor("Liste ekle")
        loadSample()
        val series = vm.library.value!!.series.first()
        val (first, second) = series.episodes
        val settings = (compose.activity.application as DemircanApp).container.settings
        offMain {
            settings.saveProgress(first.id, positionMs = 44 * 60_000L, durationMs = 45 * 60_000L)
            settings.saveProgress(second.id, positionMs = 20 * 60_000L, durationMs = 45 * 60_000L)
        }
        compose.waitUntil(5_000) { vm.watchProgress.value.size >= 2 }

        compose.runOnUiThread { vm.openSeries(series) }
        waitFor("İzlendi")
        waitFor("Kaldığın yer: 20 / 45 dk")
        shot("29-izlendi")

        compose.runOnUiThread { vm.playEpisode(series, first) }
        assertEquals(second.id, vm.nextEpisode()?.second?.id)
        compose.runOnUiThread { vm.playNextEpisode() }
        assertEquals(series.id to second.id, vm.currentEpisode)
        assertEquals(19 * 60_000L + 55_000L, vm.player.ui.value.resumedFromMs) // the next one also starts where it was left
    }

    @Test
    fun episodesAndFilmsCanBeMarkedWatchedByHand() {
        waitFor("Liste ekle")
        loadSample()
        val lib = vm.library.value!!
        val series = lib.series.first()
        val (first, second, third) = series.episodes
        val film = lib.movies.first { it.title.startsWith("Kara Şövalye") }
        val settings = (compose.activity.application as DemircanApp).container.settings
        offMain { settings.setWatched((series.episodes.map { it.id } + film.id).map { it to null }, watched = false) }
        fun watched(id: String) = vm.watchProgress.value[id]?.finished == true

        compose.runOnUiThread { vm.openSeries(series) }
        waitFor("2 bölümden 0 izlendi")
        compose.onNodeWithContentDescription("B2: izlendi olarak işaretle").performClick()
        compose.waitUntil(5_000) { watched(second.id) && !watched(first.id) }
        waitFor("2 bölümden 1 izlendi")
        compose.onNodeWithText("Sezonu izlendi olarak işaretle").performClick()
        compose.waitUntil(5_000) { watched(first.id) && watched(second.id) }
        shot("29-elle-izlendi")
        compose.onNodeWithText("Sezonun işaretlerini kaldır").performClick()
        compose.waitUntil(5_000) { vm.watchProgress.value[first.id] == null && vm.watchProgress.value[second.id] == null }

        // Long press: everything up to this episode, earlier seasons included.
        compose.onNodeWithText("2. Sezon").performClick()
        waitFor("1 bölümden 0 izlendi")
        compose.onNodeWithText("B1 · ", substring = true).performTouchInput { longClick() }
        waitFor("Buraya kadar hepsini izlendi olarak işaretle")
        shot("29-izlendi-menusu")
        compose.onNodeWithText("Buraya kadar hepsini izlendi olarak işaretle").performClick()
        compose.waitUntil(5_000) { watched(first.id) && watched(second.id) && watched(third.id) }
        // The last one marked counts as the last watched: the series is not offered again from its start.
        assertTrue(vm.continueWatching.value.none { it.series?.id == series.id && it.episode?.id == first.id })

        // A film: long press on its poster.
        compose.runOnUiThread { vm.back() }
        compose.onNodeWithText("Filmler").performClick()
        compose.onNodeWithText(film.title).performTouchInput { longClick() }
        compose.onNodeWithText("İzlendi olarak işaretle").performClick()
        compose.waitUntil(5_000) { watched(film.id) }
        compose.onNodeWithText(film.title).performTouchInput { longClick() }
        compose.onNodeWithText("İzlendi işaretini kaldır").performClick()
        compose.waitUntil(5_000) { vm.watchProgress.value[film.id] == null }
    }

    @Test
    fun aWatchedMarkCanBeUndoneAndKeepsThePlace() {
        waitFor("Liste ekle")
        loadSample()
        val lib = vm.library.value!!
        val series = lib.series.first()
        val (first, second) = series.episodes
        val film = lib.movies.first { it.title.startsWith("Kış") }
        val settings = (compose.activity.application as DemircanApp).container.settings
        val ids = (series.episodes.map { it.id } + film.id).map { it to null }
        try {
            offMain {
                settings.setWatched(ids, watched = false)
                settings.saveProgress(film.id, 20 * 60_000L, 45 * 60_000L)
            }
            compose.waitUntil(5_000) { vm.watchProgress.value[film.id]?.positionMs == 20 * 60_000L }
            val before = vm.watchProgress.value[film.id]

            // The ✓ on a poster marks the film; "Geri al" puts its place back exactly.
            compose.runOnUiThread { vm.tab = HomeTab.MOVIES }
            waitFor("Sona gelince kendiliğinden ✓ olur", substring = true)
            compose.onNodeWithContentDescription("${film.title}: izlendi olarak işaretle").performClick()
            compose.waitUntil(5_000) { vm.watchProgress.value[film.id]?.finished == true }
            waitFor("İzlendi olarak işaretlendi")
            shot("22-izlendi-geri-al")
            compose.onNodeWithText("Geri al").performClick()
            compose.waitUntil(5_000) { vm.watchProgress.value[film.id] == before }

            // Marked again, then the mark taken off: back where it was, not to nothing.
            compose.onNodeWithContentDescription("${film.title}: izlendi olarak işaretle").performClick()
            compose.waitUntil(5_000) { vm.watchProgress.value[film.id]?.finished == true }
            compose.onNodeWithContentDescription("${film.title}: izlendi işaretini kaldır").performClick()
            compose.waitUntil(5_000) { vm.watchProgress.value[film.id] == before }
            waitFor("İzlendi işareti kaldırıldı")

            // A season at once: "Geri al" takes every mark back.
            compose.runOnUiThread { vm.openSeries(series) }
            waitFor("Sezonu izlendi olarak işaretle")
            compose.onNodeWithText("Sezonu izlendi olarak işaretle").performClick()
            waitFor("2 bölüm izlendi olarak işaretlendi")
            compose.onNodeWithText("Geri al").performClick()
            compose.waitUntil(5_000) { vm.watchProgress.value[first.id] == null && vm.watchProgress.value[second.id] == null }
        } finally {
            offMain { settings.setWatched(ids, watched = false) }
            compose.runOnUiThread { vm.back() }
        }
    }

    @Test
    fun aLiveChannelGoesOnInTheMiniPlayer() {
        waitFor("Liste ekle")
        loadSample()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        compose.onNodeWithText("Filmler").performClick()
        compose.onNodeWithContentDescription("Yayını kapat").assertExists()
        compose.onNodeWithContentDescription("Tam ekran: NTV").assertExists()
        shot("22-mini-oynatici")
        // Settings keeps its switches and buttons clear of the small player.
        compose.runOnUiThread {
            vm.settingsSection = SettingsSection.PLAYER
            vm.tab = HomeTab.SETTINGS
        }
        waitFor("Kaldığın yerden devam")
        shot("17-mini-oynatici")
        compose.runOnUiThread { vm.settingsSection = SettingsSection.PARENTAL }
        waitFor("PIN koy")
        shot("17-ebeveyn-mini")
        compose.runOnUiThread { vm.settingsSection = null }
        compose.onNodeWithContentDescription("Yayını kapat").performClick()
        compose.waitForIdle()
        assertEquals(false, vm.player.ui.value.active)
        assertTrue(compose.onAllNodesWithContentDescription("Yayını kapat").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aSearchAlsoLooksInOtherGroups() {
        waitFor("Liste ekle")
        loadSample()
        chip("Ulusal").performClick()
        // The filtered list is worked out off the main thread: Habertürk (Haber) goes once it is ready.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Habertürk").fetchSemanticsNodes().isEmpty() }
        waitFor("Show TV")
        compose.onNodeWithText("Kanal ara").performTextInput("ntv")
        waitFor("Diğer gruplarda · 1")
        waitFor("NTV")
        shot("20-arama-diger-gruplar")

        compose.onNodeWithContentDescription("Aramayı temizle").performClick()
        compose.onNodeWithText("Kanal ara").performTextInput("yok böyle kanal")
        waitFor("“yok böyle kanal” için kanal bulunamadı.")
        compose.onNodeWithContentDescription("Aramayı temizle").performClick()
        chip("Favoriler").performClick()
        waitFor("Henüz favori yok. Bir kanalın yanındaki yıldıza dokun.")
    }

    @Test
    fun nextChannelStaysInTheChosenGroup() {
        waitFor("Liste ekle")
        loadSample()
        chip("Haber").performClick()
        // The filtered list is worked out off the main thread: wait until it is on screen.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Show TV").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        compose.runOnUiThread { vm.zap(1) }
        assertEquals("Habertürk", vm.player.ui.value.title)
        compose.runOnUiThread { vm.zap(1) }
        assertEquals("NTV", vm.player.ui.value.title) // round the group, not on to the next group
    }

    @Test
    fun theSearchIsStillThereAfterFullScreen() {
        waitFor("Liste ekle")
        loadSample()
        compose.onNodeWithText("Kanal ara").performTextInput("ntv")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Show TV").fetchSemanticsNodes().isEmpty() }
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }, fullscreen = true) }
        waitFor("Sonraki kanal", substring = false, description = true)
        compose.runOnUiThread { vm.back() }
        waitFor("ntv")
        assertTrue(compose.onAllNodesWithText("Show TV").fetchSemanticsNodes().isEmpty())

        // The films tab keeps its own search too.
        compose.onNodeWithText("Filmler").performClick()
        compose.onNodeWithText("Ara").performTextInput("kara")
        compose.onNodeWithText("Canlı TV").performClick()
        compose.onNodeWithText("Filmler").performClick()
        waitFor("kara")
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
    fun uprightTheListGetsTheWidth() {
        waitFor("Liste ekle")
        loadSample()
        shot("20-dikey-bos")
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        compose.waitForIdle()
        shot("20-dikey")
        compose.runOnUiThread { vm.openSeries(vm.library.value!!.series.first()) }
        compose.waitForIdle()
        shot("29-dikey-dizi")
    }

    /**
     * The TV: Android 11 at 1920 × 1080, density 2, so 960 × 540 dp. The start screen's cards sit side by
     * side, and in Canlı TV the channel list stays beside the playing picture instead of going under it.
     */
    @Test
    @Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun onTheTvTheListStaysBesideThePicture() {
        waitFor("Liste ekle")
        loadSample()
        val bottom = 540 * compose.activity.resources.displayMetrics.density
        compose.runOnUiThread { vm.back() }
        waitFor("Ne izleyelim?")
        shot("00-tv-giris")
        val cards = listOf("Canlı TV", "Filmler", "Diziler").map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertTrue("cards side by side on screen: $cards", cards.all { it.top == cards[0].top && it.bottom <= bottom })

        compose.onNodeWithText("Canlı TV").performClick()
        compose.waitUntil(5_000) { vm.screen == Screen.Home && vm.tab == HomeTab.LIVE }
        waitFor("Show TV")
        compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
        waitFor("CANLI")
        shot("20-tv-canli")
        channelRow("Habertürk").assertIsDisplayed()
        val row = channelRow("Habertürk").fetchSemanticsNode().boundsInRoot
        val picture = compose.onNodeWithText("CANLI").fetchSemanticsNode().boundsInRoot
        assertTrue("list $row beside the picture $picture", row.right <= picture.left && row.bottom <= bottom)
        compose.onNodeWithText("Tam ekran").assertIsDisplayed()
    }

    /**
     * The TV's remote in the full-screen player: ▲ and CH − change channel, Back first hides the
     * controls, OK brings them back. Then Ayarlar › Hakkında › Tuş testi shows the keys pressed and
     * leaves on a second Back.
     */
    @Test
    @Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun theRemoteWorksInThePlayerAndTheKeyTest() {
        waitFor("Liste ekle")
        loadSample()
        val byName = vm.library.value!!.channels.associateBy { it.name }
        compose.runOnUiThread { vm.playChannel(byName.getValue("NTV")) }
        waitFor("CANLI")
        compose.onNodeWithText("Tam ekran").performClick()
        compose.waitUntil(5_000) { vm.screen == Screen.Player }
        dismissGestureHelp()
        // The player opens with its controls: Back hides them, the screen stays.
        compose.onNodeWithContentDescription("Kanallar").assertExists()
        press(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Kanallar").fetchSemanticsNodes().isEmpty() }
        assertEquals(Screen.Player, vm.screen)
        val first = vm.currentChannelId
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("▲ changed the channel", vm.currentChannelId != first)
        press(KeyEvent.KEYCODE_CHANNEL_DOWN)
        assertEquals(first, vm.currentChannelId)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor("Kanallar", description = true)
        press(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Kanallar").fetchSemanticsNodes().isEmpty() }
        press(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { vm.screen != Screen.Player }

        compose.runOnUiThread {
            vm.tab = HomeTab.SETTINGS
            vm.settingsSection = SettingsSection.ABOUT
        }
        assertEquals(Screen.Home, vm.screen)
        compose.onNodeWithText("Tuş testini aç").performClick()
        waitFor("Basılan tuşlar (0)")
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        press(KeyEvent.KEYCODE_PROG_RED)
        waitFor("Basılan tuşlar (2)")
        compose.onNodeWithText("Kırmızı 183").assertExists()
        shot("18-tus-testi")
        press(KeyEvent.KEYCODE_BACK)
        assertTrue("one Back stays", vm.keyTestOpen)
        press(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { !vm.keyTestOpen }
        waitFor("Tuş testini aç")
    }

    /** On the TV the Xtream form shows a QR; what the phone sends fills the fields. */
    @Test
    fun onTheTvAPhoneFillsTheXtreamLogin() {
        waitFor("Liste ekle")
        try {
            phoneFormAddress = { java.net.InetAddress.getLoopbackAddress() } // a test machine may have no home network
            compose.runOnUiThread { vm.setForceTvUi(true) }
            compose.waitUntil(5_000) { vm.tvUi.value }
            compose.onNodeWithText("Xtream").performClick()
            waitFor("Telefonla gir")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Hazırlanıyor…").fetchSemanticsNodes().isEmpty() }
            shot("25-xtream-telefon")
            val url = compose.onAllNodesWithText("http://", substring = true).fetchSemanticsNodes()
                .firstNotNullOfOrNull { n -> n.config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString("")?.takeIf { it.startsWith("http://") } }
            assertTrue("address shown", url != null)
            run {
                compose.onNodeWithContentDescription("Telefonla giriş QR kodu").assertExists()
                val body = "server=" + java.net.URLEncoder.encode("http://panel.example.invalid:8080/get.php?username=u1&password=p1", "UTF-8") + "&user=&pass="
                val code = (java.net.URI(url!!).toURL().openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection).run {
                    requestMethod = "POST"
                    doOutput = true
                    outputStream.use { it.write(body.toByteArray()) }
                    responseCode
                }
                assertEquals(200, code)
                compose.waitUntil(5_000) { idleMain(); compose.onAllNodesWithText("✓ Telefondan geldi", substring = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("✓ Sunucu: http://panel.example.invalid:8080").assertExists()
                compose.onNodeWithText("Kaydet ve yükle").assertIsEnabled()
            }
        } finally {
            phoneFormAddress = { com.demircantv.core.phone.PhoneForm.lanAddress() }
            compose.runOnUiThread { vm.setForceTvUi(false) }
            compose.waitUntil(5_000) { !vm.tvUi.value }
        }
    }

    /** The first list, once loaded, opens the start screen, as the app opens with it. */
    @Test
    fun theFirstListOpensTheStartScreen() {
        FakeKeyStore.install() // the lists are saved encrypted
        waitFor("Liste ekle")
        val settings = (compose.activity.application as DemircanApp).container.settings
        val file = File(compose.activity.cacheDir, "ilk.m3u").apply { writeText(SAMPLE) }
        try {
            compose.runOnUiThread { vm.savePlaylist("Ev listesi", android.net.Uri.fromFile(file).toString(), SourceKind.FILE, false) }
            waitFor("İzlemeye başla")
            compose.onNodeWithText("İzlemeye başla").performClick()
            compose.waitUntil(5_000) { vm.screen == Screen.Start }
            waitFor("Ne izleyelim?")
            assertEquals(null, vm.currentChannelId)
        } finally {
            offMain {
                settings.playlists.first().forEach { settings.deletePlaylist(it.id) }
                withTimeoutOrNull(5_000) { settings.playlists.first { it.isEmpty() } }
            }
        }
    }

    /** The TV has no small player: leaving the live picture stops the stream. */
    @Test
    fun onTheTvLeavingLiveStopsTheStream() {
        waitFor("Liste ekle")
        loadSample()
        try {
            compose.runOnUiThread { vm.setForceTvUi(true) }
            compose.waitUntil(5_000) { vm.tvUi.value }
            compose.runOnUiThread { vm.playChannel(vm.library.value!!.channels.first { it.name == "NTV" }) }
            waitFor("CANLI")
            compose.runOnUiThread { vm.tab = HomeTab.MOVIES } // the TV drawer shows only icons while closed
            compose.waitUntil(10_000) { idleMain(); !vm.player.ui.value.active } // the view model's own work on the main queue
            assertTrue(compose.onAllNodesWithContentDescription("Yayını kapat").fetchSemanticsNodes().isEmpty())
        } finally {
            compose.runOnUiThread { vm.setForceTvUi(false) }
            compose.waitUntil(5_000) { !vm.tvUi.value }
        }
    }

    /** Ayarlar › Görünüm › Arayüz ölçeği shrinks everything. */
    @Test
    fun theInterfaceScaleShrinksEverything() {
        waitFor("Liste ekle")
        loadSample()
        val before = compose.onNodeWithText("Canlı TV").fetchSemanticsNode().boundsInRoot.height
        try {
            compose.runOnUiThread { vm.saveLookPrefs(vm.lookPrefs.value.copy(uiScale = 70)) }
            compose.waitUntil(5_000) { vm.lookPrefs.value.uiScale == 70 }
            compose.waitForIdle()
            val after = compose.onNodeWithText("Canlı TV").fetchSemanticsNode().boundsInRoot.height
            assertTrue("70 %: $before → $after", after / before in 0.62f..0.78f)
            compose.runOnUiThread { vm.tab = HomeTab.SETTINGS; vm.settingsSection = SettingsSection.LOOK }
            waitFor("Arayüz ölçeği")
            shot("31-olcek-70")
        } finally {
            compose.runOnUiThread { vm.saveLookPrefs(vm.lookPrefs.value.copy(uiScale = 0)) }
            compose.waitUntil(5_000) { vm.lookPrefs.value.uiScale == 0 }
        }
    }

    /** With a remote the arrows pass over the search box: the keyboard comes only with OK. */
    @Test
    fun onTheTvTheSearchBoxWaitsForOk() {
        waitFor("Liste ekle")
        loadSample()
        try {
            compose.runOnUiThread { vm.setForceTvUi(true) }
            compose.waitUntil(5_000) { vm.tvUi.value }
            val box = compose.onNode(hasText("Kanal ara") and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            box.performSemanticsAction(SemanticsActions.RequestFocus)
            compose.waitForIdle()
            box.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            box.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetText))
            box.performTextInput("Habert")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Show TV").fetchSemanticsNodes().isEmpty() }
            channelRow("Habertürk").assertExists()
            // The keyboard's ✓ ends the typing; then ▶ reaches the clear button.
            val typed = compose.onNode(hasText("Habert") and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
            typed.performImeAction()
            typed.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        } finally {
            compose.runOnUiThread { vm.setForceTvUi(false) }
            compose.waitUntil(5_000) { !vm.tvUi.value }
        }
    }

    /** The TV's own Canlı TV: groups, channels and the picture; OK plays, OK again goes full screen. */
    @Test
    @Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun theTvHasItsOwnLiveScreen() {
        // tv-material rows answer the remote's OK (their click action), not a touch.
        waitFor("Liste ekle")
        loadSample()
        try {
            compose.runOnUiThread { vm.setForceTvUi(true) }
            compose.waitUntil(5_000) { vm.tvUi.value }
            compose.runOnUiThread { vm.tab = HomeTab.LIVE }
            waitFor("Yeşil: favori", substring = true)
            compose.onAllNodesWithText("Haber").onFirst().performSemanticsAction(SemanticsActions.OnClick) // the group, in the column of groups (left)
            compose.waitUntil(5_000) { vm.liveGroup == "Haber" }
            waitFor("Habertürk")
            assertTrue(compose.onAllNodes(hasText("Show TV") and isChannelRow()).fetchSemanticsNodes().isEmpty())
            channelRow("Habertürk").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(5_000) { vm.currentChannelId == vm.library.value!!.channels.first { it.name == "Habertürk" }.id }
            waitFor("CANLI")
            shot("40-tv-canli")
            channelRow("Habertürk").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(5_000) { vm.screen == Screen.Player }
        } finally {
            compose.runOnUiThread { vm.liveGroup = null }
            compose.runOnUiThread { vm.setForceTvUi(false) }
            compose.waitUntil(5_000) { !vm.tvUi.value }
        }
    }

    /** The TV's Filmler and Diziler: posters that answer OK, and red's choices. */
    @Test
    @Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun theTvHasItsOwnFilmsAndSeries() {
        waitFor("Liste ekle")
        loadSample()
        val lib = vm.library.value!!
        val film = lib.movies.first { it.title == "Kara Şövalye" }
        val settings = (compose.activity.application as DemircanApp).container.settings
        try {
            compose.runOnUiThread { vm.setForceTvUi(true) }
            compose.waitUntil(5_000) { vm.tvUi.value }
            compose.runOnUiThread { vm.tab = HomeTab.MOVIES }
            waitFor("2 film")
            shot("41-tv-filmler")
            fun poster(title: String) = compose.onAllNodes(hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)).onFirst()
            // Red or a long OK: the choices.
            poster("Kara Şövalye").performSemanticsAction(SemanticsActions.OnLongClick)
            waitFor("İzlendi olarak işaretle")
            compose.onNodeWithText("İzlendi olarak işaretle").performClick()
            compose.waitUntil(5_000) { vm.watchProgress.value[film.id]?.finished == true }
            // OK plays.
            poster("Kara Şövalye").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(5_000) { vm.screen == Screen.Player }
            compose.runOnUiThread { vm.back() }

            compose.runOnUiThread { vm.tab = HomeTab.SERIES }
            waitFor("1 dizi")
            poster("Kuzey Güney").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(5_000) { vm.screen is Screen.SeriesDetail }
            // The series page: seasons, episodes, and "go on" from the first one not seen.
            waitFor("S1 B1 izle")
            waitFor("B2 · ", substring = true)
            shot("42-tv-dizi")
            compose.onNodeWithText("2. Sezon").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("1 bölümden 0 izlendi", substring = true)
            compose.onNodeWithText("1. Sezon").performSemanticsAction(SemanticsActions.OnClick)
            compose.onAllNodes(hasText("B2 · ", substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)).onFirst()
                .performSemanticsAction(SemanticsActions.OnLongClick)
            waitFor("Buraya kadar hepsini izlendi işaretle")
            compose.onNodeWithText("Buraya kadar hepsini izlendi işaretle").performClick()
            val episodes = lib.series.first { it.title == "Kuzey Güney" }.episodes
            compose.waitUntil(5_000) { episodes.take(2).all { vm.watchProgress.value[it.id]?.finished == true } }
            waitFor("S2 B1 izle")
        } finally {
            offMain { settings.setWatched((listOf(film.id) + lib.series.flatMap { it.episodes }.map { it.id }).map { it to null }, watched = false) }
            compose.runOnUiThread { vm.setForceTvUi(false) }
            compose.waitUntil(5_000) { !vm.tvUi.value }
        }
    }

    /** The TV's Ayarlar: the sections on the left open on the right; their switches still work. */
    @Test
    @Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun theTvHasItsOwnSettings() {
        waitFor("Liste ekle")
        loadSample()
        val before = vm.lookPrefs.value.channelNumbers
        try {
            compose.runOnUiThread { vm.setForceTvUi(true) }
            compose.waitUntil(5_000) { vm.tvUi.value }
            compose.runOnUiThread { vm.tab = HomeTab.SETTINGS }
            waitFor("Listeler")
            compose.onAllNodes(hasText("Görünüm") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).onFirst()
                .performSemanticsAction(SemanticsActions.OnClick)
            waitFor("Arayüz ölçeği")
            shot("43-tv-ayarlar")
            compose.onNodeWithText("Kanal numaraları").performClick()
            compose.waitUntil(5_000) { vm.lookPrefs.value.channelNumbers != before }
            compose.runOnUiThread { vm.settingsSection = SettingsSection.ABOUT }
            waitFor("Tuş testini aç")
        } finally {
            compose.runOnUiThread { vm.saveLookPrefs(vm.lookPrefs.value.copy(channelNumbers = before)) }
            compose.waitUntil(5_000) { vm.lookPrefs.value.channelNumbers == before }
            compose.runOnUiThread { vm.setForceTvUi(false) }
            compose.waitUntil(5_000) { !vm.tvUi.value }
        }
    }

    /** The TV's Rehber: the channel in focus shows its schedule by day; OK on a programme opens its window. */
    @Test
    @Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun theTvHasItsOwnGuide() {
        waitFor("Liste ekle")
        loadSample()
        val epg = (compose.activity.application as DemircanApp).container.epg
        val listId = vm.playlist.value?.id ?: PlaylistConfig.MAIN_ID
        val now = System.currentTimeMillis()
        val half = 30 * 60_000L
        val start = now - now % half
        val byName = vm.library.value!!.channels.associateBy { it.name }
        val guide = Guide.of(
            mapOf(
                byName.getValue("TRT 1").id to listOf(
                    Programme(start - 2 * half, start + half, "Ana Haber", category = "Haber"),
                    Programme(start + half, start + 4 * half, "Kuruluş Osman", subtitle = "152. Bölüm"),
                ),
                byName.getValue("NTV").id to listOf(Programme(start - 3 * half, start + half, "NTV Haber")),
            ),
            now,
        )
        runBlocking { epg.showForTest(listId, guide) }
        try {
            compose.runOnUiThread { vm.setForceTvUi(true) }
            compose.waitUntil(5_000) { vm.tvUi.value }
            compose.runOnUiThread { vm.tab = HomeTab.GUIDE }
            waitFor("Rehberi olanlar")
            waitFor("Kuruluş Osman")
            shot("44-tv-rehber")
            compose.onAllNodes(hasText("Kuruluş Osman") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).onFirst()
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(5_000) { vm.programmeInfo?.programme?.title == "Kuruluş Osman" }
            compose.runOnUiThread { vm.programmeInfo = null }
        } finally {
            runBlocking { epg.showForTest(listId, Guide.EMPTY) }
            compose.runOnUiThread { vm.setForceTvUi(false) }
            compose.waitUntil(5_000) { !vm.tvUi.value }
        }
    }

    /** The TV takes lists from the tablet: the button on its first form, and the tablet's "TV'ye gönder". */
    @Test
    fun listsGoFromTheTabletToTheTv() {
        waitFor("Liste ekle")
        try {
            compose.runOnUiThread { vm.setForceTvUi(true) }
            compose.waitUntil(5_000) { vm.tvUi.value }
            compose.onNodeWithText("Tabletten al").performClick()
            waitFor("Tabletten liste al")
            // The test machine may have no home network: either its address or the note.
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Tablette DemircanTV'yi aç", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText("Ev ağı bulunamadı", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            shot("45-tv-tabletten-al")
            compose.onNodeWithText("Kapat").performClick()
            compose.waitUntil(5_000) { !vm.receiveOpen }
        } finally {
            compose.runOnUiThread { vm.setForceTvUi(false) }
            compose.waitUntil(5_000) { !vm.tvUi.value }
        }
        loadSample()
        compose.runOnUiThread { vm.sendOpen = true }
        waitFor("Listeleri TV'ye gönder")
        waitFor("TV aranıyor…")
        shot("45-tablet-tvye-gonder")
        compose.onNodeWithText("Kapat").performClick()
        compose.waitUntil(5_000) { !vm.sendOpen }
    }

    private fun press(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }

    @Test
    fun lockingAgainStopsAPastProgrammeAndTheAppsOwnPickerKeepsTheLock() {
        waitFor("Liste ekle")
        loadSample()
        val settings = (compose.activity.application as DemircanApp).container.settings
        val byName = vm.library.value!!.channels.associateBy { it.name }
        val now = System.currentTimeMillis()
        val morning = Programme(now - 3 * 60 * 60_000L, now - 2 * 60 * 60_000L, "Sabah Kuşağı")
        try {
            offMain {
                settings.setPin(PinCode.hash("1234"))
                settings.setLocked("Haber", true)
                settings.setLocked("Ulusal", true)
            }
            compose.waitUntil(10_000) { vm.parental.value.locked == setOf("Haber", "Ulusal") }
            compose.runOnUiThread { vm.playChannel(byName.getValue("NTV")) }
            compose.waitUntil(5_000) { vm.pinRequest != null }
            compose.runOnUiThread { assertEquals(MainViewModel.PinResult.OPEN, vm.submitPin("1234")) }
            assertEquals(byName.getValue("NTV").id, vm.currentChannelId)

            // The app's own file picker over it is not leaving the app: the lock stays open, the channel stays.
            compose.runOnUiThread { openOutside(compose.activity, NO_FILE_PICKER) {} }
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            assertTrue(vm.unlocked)
            assertEquals(byName.getValue("NTV").id, vm.currentChannelId)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            assertFalse(vm.outsideOpen)
            // A device with no file picker: a note instead of a crash.
            compose.runOnUiThread { openOutside(compose.activity, NO_FILE_PICKER) { throw ActivityNotFoundException() } }
            assertEquals(NO_FILE_PICKER, ShadowToast.getTextOfLatestToast())
            assertFalse(vm.outsideOpen)

            // A locked channel's past programme stops with "Şimdi kilitle"...
            compose.runOnUiThread { vm.playArchive(byName.getValue("TRT 1"), morning) }
            compose.waitUntil(5_000) { vm.player.ui.value.title.endsWith("Sabah Kuşağı") }
            compose.runOnUiThread { vm.lockNow() }
            assertFalse(vm.player.ui.value.active)
            // ...and when the app is left, so it does not come back without the PIN.
            compose.runOnUiThread { vm.submitPin("1234") }
            compose.runOnUiThread { vm.playArchive(byName.getValue("TRT 1"), morning) }
            compose.waitUntil(5_000) { vm.player.ui.value.active }
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            assertFalse(vm.unlocked)
            assertFalse(vm.player.ui.value.active)
        } finally {
            offMain {
                settings.setPin(null)
                settings.setLocked("Haber", false)
                settings.setLocked("Ulusal", false)
                withTimeoutOrNull(5_000) { settings.parental.first { it == ParentalPrefs() } }
            }
        }
    }

    @Test
    fun aRemindersChannelWaitsForTheLockAndComesBeforeTheStartScreen() {
        FakeKeyStore.install() // the lists are saved encrypted
        waitFor("Liste ekle")
        loadSample()
        val settings = (compose.activity.application as DemircanApp).container.settings
        val byName = vm.library.value!!.channels.associateBy { it.name }
        val stores = listOf(ViewModelStore(), ViewModelStore())
        try {
            offMain {
                settings.savePlaylist(PlaylistConfig("Ev listesi", "http://example.invalid/list.m3u", SourceKind.URL, false))
                settings.setPin(PinCode.hash("1234"))
                settings.setLocked("Haber", true)
            }
            compose.waitUntil(10_000) { vm.parental.value.locked == setOf("Haber") && vm.playlist.value != null }
            // A new start while the process and its list live on (on the TV, Back ends only the activity):
            // the lock is read before the channel opens, so it asks for the PIN.
            var locked: MainViewModel? = null
            compose.runOnUiThread { locked = freshViewModel(stores[0]).also { it.openChannelFromReminder(byName.getValue("NTV").id) } }
            // These view models are not on screen: nothing else runs the main thread's queue for them.
            compose.waitUntil(10_000) { idleMain(); locked!!.pinRequest != null }
            assertEquals(null, locked!!.currentChannelId)
            // Not locked: full screen at once, instead of the start screen.
            var open: MainViewModel? = null
            compose.runOnUiThread { open = freshViewModel(stores[1]).also { it.openChannelFromReminder(byName.getValue("TRT 1").id) } }
            compose.waitUntil(10_000) { idleMain(); open!!.screen == Screen.Player && open!!.currentChannelId == byName.getValue("TRT 1").id }
        } finally {
            compose.runOnUiThread { stores.forEach { it.clear() } }
            offMain {
                settings.setPin(null)
                settings.setLocked("Haber", false)
                settings.playlists.first().forEach { settings.deletePlaylist(it.id) }
                withTimeoutOrNull(5_000) { settings.parental.first { it == ParentalPrefs() } }
                withTimeoutOrNull(5_000) { settings.playlists.first { it.isEmpty() } }
            }
        }
    }

    @Test
    fun theListFormCanBeLeftAndBackFollowsTheLibrary() {
        FakeKeyStore.install() // the lists are saved encrypted
        waitFor("Liste ekle")
        val settings = (compose.activity.application as DemircanApp).container.settings
        val config = PlaylistConfig("Ev listesi", "http://example.invalid/list.m3u", SourceKind.URL, false)
        val back = compose.activity.onBackPressedDispatcher
        try {
            offMain { settings.savePlaylist(config) }
            compose.waitUntil(10_000) { vm.playlist.value != null }
            // A list but no library yet: nothing to go back to.
            compose.waitForIdle()
            assertFalse(vm.canGoBack)
            assertTrue(compose.onAllNodesWithText("Vazgeç").fetchSemanticsNodes().isEmpty())
            // The library comes while the form stays on screen: "Vazgeç" and Back follow it.
            File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
            runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(config) }
            waitFor("Vazgeç")
            compose.runOnUiThread { back.onBackPressed() }
            compose.waitUntil(5_000) { vm.screen == Screen.Home }
            waitFor("Show TV")

            // "Düzenle" stops the channel while the form is open; "Vazgeç" brings it back.
            val ntv = vm.library.value!!.channels.first { it.name == "NTV" }
            compose.runOnUiThread { vm.playChannel(ntv) }
            offMain { withTimeoutOrNull(5_000) { settings.lastChannel.first { it == ntv.id } } }
            compose.runOnUiThread { vm.changePlaylist() }
            compose.waitUntil(5_000) { vm.screen == Screen.Onboarding && !vm.player.ui.value.active }
            waitFor("Vazgeç")
            compose.onNodeWithText("Vazgeç").performClick()
            compose.waitUntil(5_000) { vm.screen == Screen.Home && vm.currentChannelId == ntv.id }

            // Back on the import screen goes on in the background, as its button does.
            compose.runOnUiThread { vm.refreshNow() }
            compose.waitUntil(5_000) { vm.screen == Screen.Import && vm.canGoBack }
            compose.waitForIdle()
            compose.runOnUiThread { back.onBackPressed() }
            compose.waitUntil(5_000) { vm.screen == Screen.Home }
        } finally {
            offMain {
                settings.playlists.first().forEach { settings.deletePlaylist(it.id) }
                withTimeoutOrNull(5_000) { settings.playlists.first { it.isEmpty() } }
            }
        }
    }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    /** A view model of its own, as a new start of the activity would make while the process lives on. */
    private fun freshViewModel(store: ViewModelStore): MainViewModel {
        val app = compose.activity.application
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(app, SavedStateHandle()) as T
        }
        return ViewModelProvider(store, factory)[MainViewModel::class.java]
    }

    /** A channel row in a list (it has options on a long press). */
    private fun isChannelRow() =
        SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and SemanticsMatcher.keyNotDefined(SemanticsProperties.EditableText)

    private fun channelRow(name: String) = compose.onNode(hasText(name) and isChannelRow())

    /** A filter chip (it says whether it is chosen), not a channel row that shows the same group name. */
    private fun chip(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))

    /** The full-screen player shows its gesture help the first time (the settings store outlives a test). */
    private fun dismissGestureHelp() {
        compose.waitUntil(5_000) { vm.gesturesSeen.value != null }
        compose.waitForIdle()
        if (compose.onAllNodesWithText("Anladım").fetchSemanticsNodes().isNotEmpty()) {
            shot("21-hareketler")
            compose.onNodeWithText("Anladım").performClick()
            compose.waitForIdle()
        }
    }

    private fun loadSample() {
        File(compose.activity.filesDir, "playlist.m3u").writeText(SAMPLE)
        runBlocking { (compose.activity.application as DemircanApp).container.playlists.loadCached(PlaylistConfig("Test", "http://example.invalid/list.m3u", SourceKind.URL, false)) }
        compose.runOnUiThread { vm.finishImport() }
        waitFor("Show TV") // not "Listeden bir kanal seç": the settings store outlives a test, so an earlier test's last channel may start
    }

    /**
     * Runs a settings write on a thread of its own while the main thread keeps running. The store
     * runs a write made from the view model on the main thread, so a main thread blocked in a join
     * could stall this write behind that one.
     */
    private fun offMain(block: suspend () -> Unit) {
        val thread = Thread { runBlocking { block() } }.apply { start() }
        compose.waitUntil(15_000) { !thread.isAlive }
    }

    private fun waitFor(text: String, substring: Boolean = false, description: Boolean = false) {
        compose.waitUntil(10_000) {
            val nodes = if (description) compose.onAllNodesWithContentDescription(text) else compose.onAllNodesWithText(text, substring = substring)
            nodes.fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private companion object {
        val SAMPLE_B = """
            #EXTM3U
            #EXTINF:-1 group-title="Deneme",Deneme Kanalı
            http://b.invalid/live/1.ts
        """.trimIndent()

        // Fake hosts only (.invalid never resolves).
        val SAMPLE = """
            #EXTM3U
            #EXTINF:-1 tvg-id="trt1.tr" group-title="Ulusal" catchup="xc" catchup-days="2",TR: TRT 1 FHD
            http://example.invalid/live/u/p/1.ts
            #EXTINF:-1 tvg-id="trt1.tr" group-title="Ulusal",TR: TRT 1 HD
            http://example.invalid/live/u/p/2.ts
            #EXTINF:-1 group-title="Ulusal",Show TV
            http://example.invalid/live/u/p/3.ts
            #EXTINF:-1 group-title="Haber",NTV HD
            http://example.invalid/live/u/p/4.ts
            #EXTINF:-1 group-title="Haber",Habertürk
            http://example.invalid/live/u/p/5.ts
            #EXTINF:-1 group-title="Filmler | Aksiyon",Kara Şövalye (2008)
            http://example.invalid/movie/u/p/10.mp4
            #EXTINF:-1 group-title="Filmler | Dram",Kış Uykusu (2014)
            http://example.invalid/movie/u/p/11.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Güney S01E01
            http://example.invalid/series/u/p/20.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Güney S01E02
            http://example.invalid/series/u/p/21.mkv
            #EXTINF:-1 group-title="Yerli Diziler",Kuzey Güney S02E01
            http://example.invalid/series/u/p/22.mkv
        """.trimIndent()
    }
}
