package com.demircantv.app.ui.tablet

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.BuildConfig
import com.demircantv.app.R
import com.demircantv.app.data.ImportState
import com.demircantv.app.data.PlaylistConfig
import com.demircantv.app.data.SourceKind
import com.demircantv.app.data.Updater
import com.demircantv.app.data.XtreamInfo
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.SettingsSection
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Library
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Screen 17: the sections on the left, the chosen one on the right (one after the other when narrow). */
@Composable
fun SettingsScreen(vm: MainViewModel, shown: Library, modifier: Modifier) {
    // Everything, with what the parental lock hides from the lists too.
    val full by vm.fullLibrary.collectAsStateWithLifecycle()
    val lib = full ?: shown
    if (vm.keyTestOpen) {
        // The whole page: on the TV the arrows are the test's, so nothing may sit below the fold.
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { KeyTestSection(vm) { vm.keyTestOpen = false } }
        return
    }
    // With a remote: the TV's own list of sections beside the section.
    if (LocalTvUi.current) {
        com.demircantv.app.ui.tv.TvSettings(vm, lib, modifier)
        return
    }
    BoxWithConstraints(modifier.fillMaxHeight()) {
        val wide = maxWidth >= 840.dp
        val section = vm.settingsSection
        if (wide) {
            // The small player sits in the bottom right corner: the section keeps clear of it, so
            // the switches and buttons on the right stay in reach.
            val miniRoom = if (LocalBottomInset.current > 0.dp) MINI_PLAYER_ROOM else 0.dp
            Row(Modifier.fillMaxSize()) {
                SectionList(vm, section ?: SettingsSection.LISTS, Modifier.width(300.dp).fillMaxHeight())
                // A line of text wider than this is hard to read on the 14.6" screen.
                Section(vm, lib, section ?: SettingsSection.LISTS, back = null, Modifier.weight(1f).fillMaxHeight().padding(end = miniRoom).widthIn(max = 960.dp))
            }
        } else if (section == null) {
            SectionList(vm, null, Modifier.fillMaxSize())
        } else {
            BackHandler { vm.settingsSection = null }
            Section(vm, lib, section, back = { vm.settingsSection = null }, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun SectionList(vm: MainViewModel, selected: SettingsSection?, modifier: Modifier) {
    val update by vm.updater.state.collectAsStateWithLifecycle()
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Ayarlar", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp))
        // "Eşitleme" comes with the TV app.
        SettingsSection.entries.filter { it != SettingsSection.SYNC }.forEach { s ->
            val on = s == selected
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (on) Dtv.AccentSoft else Color.Transparent)
                    .semantics { this.selected = on }
                    .clickable(role = Role.Tab) { vm.settingsSection = s }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.title, color = if (on) Color.White else Dtv.TextSoft, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(s.subtitle, color = Dtv.Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (s == SettingsSection.ABOUT && update is Updater.State.Ready) {
                    Text(
                        "Yeni sürüm",
                        color = Dtv.OnAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Dtv.Accent).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(LocalBottomInset.current))
    }
}

@Composable
internal fun Section(vm: MainViewModel, lib: Library, section: SettingsSection, back: (() -> Unit)?, modifier: Modifier) {
    val parental by vm.parental.collectAsStateWithLifecycle()
    if (section == SettingsSection.GROUPS && parental.active && vm.categoriesGuarded) {
        Column(modifier.padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionTitle(section.title, back)
            Card {
                Text("Ebeveyn kilidi açık", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Kategori değiştirmek bir kanalı kilitten çıkarabilir; önce PIN gir.", color = Dtv.Muted, fontSize = 15.sp)
                OutlinedButton(onClick = { vm.requirePin("Kategorileri değiştirmek için PIN gir.") {} }) { Text("PIN gir") }
            }
        }
        return
    }
    if (section == SettingsSection.GROUPS) {
        CategoriesSection(vm, lib, back, modifier)
        return
    }
    if (section == SettingsSection.PARENTAL) {
        ParentalSection(vm, lib, back, modifier)
        return
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionTitle(section.title, back)
        when (section) {
            SettingsSection.LISTS -> ListsSection(vm, lib)
            SettingsSection.PLAYER -> PlayerSection(vm)
            SettingsSection.GUIDE -> GuideSection(vm)
            SettingsSection.LOOK -> LookSection(vm)
            SettingsSection.BACKUP -> BackupSection(vm)
            SettingsSection.ABOUT -> AboutSection(vm)
            // Not listed until there is something to sync; the others have pages of their own.
            SettingsSection.SYNC, SettingsSection.GROUPS, SettingsSection.PARENTAL -> Unit
        }
        Spacer(Modifier.height(LocalBottomInset.current))
    }
}

@Composable
internal fun SectionTitle(title: String, back: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (back != null) {
            Text(
                "‹ Ayarlar",
                color = Dtv.Accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = back).padding(horizontal = 4.dp, vertical = 12.dp),
            )
        }
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
    }
}

// ---------------------------------------------------------------- lists

@Composable
private fun ListsSection(vm: MainViewModel, lib: Library) {
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val lists by vm.playlists.collectAsStateWithLifecycle()
    val account by vm.account.collectAsStateWithLifecycle()
    val importState by vm.importState.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<PlaylistConfig?>(null) }
    // Between the tablet and the TV: the TV takes, the tablet sends.
    Card {
        if (LocalTvUi.current) {
            Text("Tabletten liste al", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("Listeleri tabletten gönder; burada kumandayla yazmak gerekmez. Ev ağında, şifreli.", color = Dtv.Muted, fontSize = 14.sp)
            OutlinedButton(onClick = { vm.receiveOpen = true }) { Text("Tabletten al") }
        } else {
            Text("Listeleri TV'ye gönder", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("TV'de Ayarlar › Listeler › Tabletten liste al'ı aç, sonra buradan gönder. Ev ağında, şifreli.", color = Dtv.Muted, fontSize = 14.sp)
            OutlinedButton(onClick = { vm.sendOpen = true }, enabled = lists.any { !it.isFile }) { Text("TV'ye gönder") }
        }
    }
    // The one in use first, then the others in the order they were added.
    val ordered = lists.sortedByDescending { it.id == playlist?.id }
    ordered.forEach { config ->
        val active = config.id == playlist?.id
        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (config.kind == SourceKind.XTREAM) "XC" else "M3U", color = Dtv.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(config.name, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (active && lists.size > 1) {
                            Text(
                                "Etkin",
                                color = Color(0xFF7FD39A),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0x2E2FA84F)).padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (active) {
                        val st = lib.stats
                        Text(
                            "${trNumber(st.channels)} kanal · ${trNumber(st.movies)} film · ${trNumber(st.series)} dizi · ${trNumber(st.mergedChannels)} kanal birleşti",
                            color = Dtv.Muted,
                            fontSize = 15.sp,
                        )
                    }
                    Text(
                        when (config.kind) {
                            SourceKind.FILE -> "Cihazdaki dosya"
                            SourceKind.XTREAM -> "Xtream · ${hostOf(config.source)}"
                            SourceKind.URL -> hostOf(config.source)
                        },
                        color = Dtv.Muted,
                        fontSize = 14.sp,
                    )
                }
            }
            if (active) {
                account?.let { Text(accountText(it), color = Dtv.TextSoft, fontSize = 14.sp) }
                // The last refresh's outcome: a failed one keeps the saved list, and says why.
                when (val s = importState) {
                    is ImportState.Running -> Text("Yenileniyor: ${s.step.title.lowercase()}", color = Dtv.Muted, fontSize = 14.sp)
                    is ImportState.Failed -> Text("Liste yenilenemedi: ${s.message} Son kayıtlı liste kullanılıyor.", color = Dtv.AccentText, fontSize = 14.sp)
                    else -> Unit
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (active) {
                    OutlinedButton(onClick = vm::refreshNow) {
                        Icon(painterResource(R.drawable.ic_refresh), null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Şimdi yenile")
                    }
                    OutlinedButton(onClick = vm::changePlaylist) { Text("Düzenle") }
                } else {
                    Button(
                        onClick = { vm.switchPlaylist(config.id) },
                        colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                    ) { Text("Bu listeye geç", fontWeight = FontWeight.ExtraBold) }
                }
                if (lists.size > 1) {
                    OutlinedButton(onClick = { deleting = config }) { Text("Sil", color = Dtv.AccentText) }
                }
            }
        }
    }
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Dtv.Panel.copy(alpha = 0.5f))
            .clickable(role = Role.Button, onClick = vm::addPlaylist),
    ) {
        Text("+ Liste ekle", color = Dtv.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
    if (lists.size > 1) {
        Text(
            "Bir anda bir liste kullanılır. Favoriler, kategoriler ve kilitler bütün listelerde geçerli; aynı kanal adı her listede aynı kanaldır.",
            color = Dtv.Muted,
            fontSize = 14.sp,
        )
    }
    playlist?.let { config ->
        Card {
            SwitchRow(
                "Her açılışta güncelle",
                "Etkin liste her açılışta yeniden indirilir. Kategorilerin ve gizlediğin gruplar korunur.",
                config.refreshOnStart,
            ) { vm.setRefreshOnStart(it) }
        }
    }
    deleting?.let { config ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Dtv.Panel,
            title = { Text("“${config.name}” silinsin mi?", color = Color.White, fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (config.id == playlist?.id) "Adresi ve bu cihazdaki kopyası silinir; diğer listeye geçilir."
                    else "Adresi ve bu cihazdaki kopyası silinir.",
                    color = Dtv.TextSoft,
                )
            },
            confirmButton = { TextButton(onClick = { vm.deletePlaylist(config.id); deleting = null }) { Text("Sil") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Vazgeç") } },
        )
    }
    val choices by vm.choices.collectAsStateWithLifecycle()
    var unsplitting by remember { mutableStateOf(false) }
    if (choices.splitKeys.isNotEmpty()) {
        Card {
            Text("Ayrı kanal yapılan kaynaklar: ${choices.splitKeys.size}", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("Kaynaklar ekranında ayırdığın kaynaklar kendi kanallarında duruyor. Tek tek geri katmak için o kanala basılı tut.", color = Dtv.Muted, fontSize = 14.sp)
            OutlinedButton(onClick = { unsplitting = true }) { Text("Hepsini kanallarına geri kat") }
        }
    }
    if (unsplitting) {
        AlertDialog(
            onDismissRequest = { unsplitting = false },
            containerColor = Dtv.Panel,
            title = { Text("Hepsi kanallarına geri katılsın mı?", color = Color.White, fontWeight = FontWeight.ExtraBold) },
            text = { Text("Ayırdığın ${choices.splitKeys.size} kaynak yeniden eski kanalının kaynağı olur; ayrı kanalları listeden kalkar.", color = Dtv.TextSoft) },
            confirmButton = { TextButton(onClick = { vm.unsplitAll(); unsplitting = false }) { Text("Geri kat") } },
            dismissButton = { TextButton(onClick = { unsplitting = false }) { Text("Vazgeç") } },
        )
    }
}

// ---------------------------------------------------------------- player and look

@Composable
private fun PlayerSection(vm: MainViewModel) {
    val prefs by vm.playerPrefs.collectAsStateWithLifecycle()
    Card {
        SwitchRow("Kaldığın yerden devam", "Film ve dizilerde; açılınca \"Baştan başla\" da çıkar.", prefs.resume) {
            vm.savePlayerPrefs(prefs.copy(resume = it))
        }
        Divider()
        SwitchRow(
            "Açılmazsa sıradaki kaynağa geç",
            "Görüntü gelmezse ya da yayın koparsa kanalın diğer kaynağı denenir. Kapalıyken hata kartından kaynağı sen seçersin.",
            prefs.autoFailover,
        ) { vm.savePlayerPrefs(prefs.copy(autoFailover = it)) }
        Divider()
        Text("Kare hızını yayına uydur", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Ekran destekliyorsa 25 ya da 50 fps yayın takılmadan akar; ekran geçerken bir an kararabilir. " +
                "Ekranın sunduğu modlar Hakkında › Tuş testi'nde, o anki durum oynatıcıda ⋮ › Teknik bilgi'de.",
            color = Dtv.Muted,
            fontSize = 14.sp,
        )
        Segmented(listOf("Her zaman", "Film ve dizide", "Kapalı"), prefs.frameRate, Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            vm.savePlayerPrefs(prefs.copy(frameRate = it))
        }
    }
    Card {
        Text("Tampon", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Takılan yayınlarda “Takılmasın”: açılış birkaç saniye uzar, kesinti azalır." +
                if (prefs.buffer != vm.startedBuffer) " Uygulama yeniden açılınca geçerli olur." else "",
            color = Dtv.Muted,
            fontSize = 15.sp,
        )
        Segmented(listOf("Hızlı başlasın", "Dengeli", "Takılmasın"), prefs.buffer, Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            vm.savePlayerPrefs(prefs.copy(buffer = it))
        }
    }
    Card {
        Text("Altyazı boyutu", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Segmented(listOf("Küçük", "Normal", "Büyük", "Çok büyük"), prefs.subtitleSize, Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            vm.savePlayerPrefs(prefs.copy(subtitleSize = it))
        }
        Divider()
        Text("Altyazı arkası", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("Açık renkli sahnelerde kutu daha kolay okunur.", color = Dtv.Muted, fontSize = 15.sp)
        Segmented(listOf("Kenarlık", "Yarı saydam", "Siyah kutu"), prefs.subtitleBackground, Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            vm.savePlayerPrefs(prefs.copy(subtitleBackground = it))
        }
    }
    Card {
        Text("Dokunma hareketleri", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Tam ekranda: solda yukarı / aşağı parlaklık, sağda ses, yana kaydır kanal (filmde sarma), iki parmak sığdır / doldur, çift dokunuş 10 sn.",
            color = Dtv.Muted,
            fontSize = 15.sp,
        )
        OutlinedButton(onClick = { vm.setGesturesSeen(false) }) { Text("Tanıtımı yeniden göster") }
    }
}

@Composable
private fun LookSection(vm: MainViewModel) {
    val look by vm.lookPrefs.collectAsStateWithLifecycle()
    Card {
        SwitchRow(
            "Açılışta seçim ekranı",
            "Uygulama Canlı TV, Filmler ve Diziler seçimiyle açılır. Kapalıyken doğrudan Canlı TV açılır ve son kanal başlar; " +
                "“İzlemeye devam et” Filmler ve Diziler'in başında, son kanallar Canlı TV'de “Son izlenenler”de durur.",
            look.startChooser,
        ) { vm.saveLookPrefs(look.copy(startChooser = it)) }
    }
    Card {
        SwitchRow("Kanal numaraları", "Canlı listede kanalın sırası.", look.channelNumbers) {
            vm.saveLookPrefs(look.copy(channelNumbers = it))
        }
        Divider()
        Text("Liste yoğunluğu", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("Sık: bir ekranda daha çok kanal.", color = Dtv.Muted, fontSize = 14.sp)
        Segmented(listOf("Rahat", "Sık"), if (look.dense) 1 else 0, Modifier.widthIn(max = 360.dp).fillMaxWidth()) {
            vm.saveLookPrefs(look.copy(dense = it == 1))
        }
    }
    Card {
        val scale = look.uiScale.takeIf { it > 0 } ?: vm.defaultUiScale
        Text("Arayüz ölçeği", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Küçültünce ekrana daha çok şey sığar. Bu cihazda varsayılan %${vm.defaultUiScale}.",
            color = Dtv.Muted,
            fontSize = 14.sp,
        )
        Segmented(UI_SCALES.map { "%$it" }, UI_SCALES.indexOf(scale), Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            vm.saveLookPrefs(look.copy(uiScale = UI_SCALES[it]))
        }
    }
}

// ---------------------------------------------------------------- about

/** Screen 18: version and automatic update. */
@Composable
private fun AboutSection(vm: MainViewModel) {
    val state by vm.updater.state.collectAsStateWithLifecycle()
    val auto by vm.autoUpdate.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Read again on coming back from Android's settings, where the install permission is given.
    val life by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val canInstall = remember(life, state) { vm.updater.canInstall }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("DemircanTV", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text("Sürüm ${BuildConfig.VERSION_NAME}", color = Dtv.TextSoft, fontSize = 15.sp)
            }
            Text(
                "Yüklü",
                color = Dtv.Watched,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Dtv.Watched.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
    Card {
        Text("Tuş testi", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("Kumandanın tuşları, ekranın görüntü modları ve dosya seçici: TV'de neyin çalıştığını gösterir.", color = Dtv.Muted, fontSize = 14.sp)
        OutlinedButton(onClick = { vm.keyTestOpen = true }) { Text("Tuş testini aç") }
    }
    if (!vm.updater.supported) {
        Card {
            Text(
                "Bu deneme derlemesi (debug). Otomatik güncelleme yalnız GitHub'daki imzalı sürümde çalışır.",
                color = Dtv.Muted,
                fontSize = 15.sp,
            )
        }
        return
    }
    when (val s = state) {
        is Updater.State.Ready -> UpdateCard(badge = "Yeni sürüm var", title = "Sürüm ${s.release.versionName} hazır") {
            Text("${sizeText(s.file.length())} indirildi · imza doğrulandı", color = Dtv.TextSoft, fontSize = 15.sp)
            vm.updater.lastInstallError?.let { Text(it, color = Dtv.AccentText, fontSize = 14.sp) }
            if (!canInstall) {
                Text(
                    // Only Android 12 and later let an app update itself without a question (see Updater.install).
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        "Kurmak için DemircanTV'ye bir kez \"bilinmeyen uygulamaları yükleme\" izni ver; sonraki güncellemeler sorusuz kurulur."
                    } else {
                        "Kurmak için DemircanTV'ye bir kez \"bilinmeyen uygulamaları yükleme\" izni ver. Bu Android sürümünde her güncelleme kurulmadan önce bir kez onay ister."
                    },
                    color = Dtv.AccentText,
                    fontSize = 14.sp,
                )
                Button(
                    onClick = outsideClick("Bu cihazda bu ayar ekranı yok; izni cihazın Ayarlar bölümünden ver.") {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                ) { Text("İzin ver", fontWeight = FontWeight.ExtraBold) }
            } else {
                Text(
                    when {
                        !s.later -> "Kurulurken DemircanTV kapanır; sonra yeniden aç. Oynayan yayın önce durur."
                        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S -> "Tamam. Uygulamadan çıktığında, bir şey oynamıyorsa kurulacak."
                        // Android 11: the install starts in the background, its question waits for the app to come back.
                        else -> "Tamam. Uygulamadan çıktığında, bir şey oynamıyorsa hazırlanır; geri döndüğünde Android kurmak için onay ister."
                    },
                    color = Dtv.Muted,
                    fontSize = 14.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = vm::installUpdate,
                        colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                    ) { Text("Şimdi kur", fontWeight = FontWeight.ExtraBold) }
                    if (!s.later) OutlinedButton(onClick = vm.updater::installLater) { Text("Sonra") }
                }
            }
        }
        is Updater.State.Installing -> UpdateCard(badge = "Kuruluyor", title = "Sürüm ${s.release.versionName} kuruluyor…") {
            Text("Birkaç saniye içinde DemircanTV kapanacak. Sonra yeniden aç.", color = Dtv.Muted, fontSize = 14.sp)
        }
        is Updater.State.Downloading -> UpdateCard(badge = "İndiriliyor", title = "Sürüm ${s.release.versionName} indiriliyor") {
            val total = s.release.size
            if (total > 0) {
                LinearProgressIndicator(progress = { (s.done.toFloat() / total).coerceIn(0f, 1f) }, color = Dtv.Accent, modifier = Modifier.fillMaxWidth())
                Text("${sizeText(s.done)} / ${sizeText(total)}", color = Dtv.Muted, fontSize = 14.sp)
            } else {
                LinearProgressIndicator(color = Dtv.Accent, modifier = Modifier.fillMaxWidth())
                Text(sizeText(s.done), color = Dtv.Muted, fontSize = 14.sp)
            }
        }
        else -> Card {
            Text(
                when (s) {
                    Updater.State.Checking -> "Yeni sürüm var mı bakılıyor…"
                    is Updater.State.UpToDate -> "Güncel · son bakış ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(s.checkedAt))}"
                    is Updater.State.Failed -> s.message
                    else -> "Yeni sürümler GitHub'dan alınır."
                },
                color = if (s is Updater.State.Failed) Dtv.AccentText else Dtv.TextSoft,
                fontSize = 15.sp,
            )
            OutlinedButton(onClick = vm::checkForUpdate, enabled = s != Updater.State.Checking) {
                Text(if (s is Updater.State.Failed) "Yeniden dene" else "Şimdi bak")
            }
        }
    }
    Card {
        SwitchRow(
            "Otomatik güncelleme",
            "Açılışta ve günde bir kez GitHub'a bakar; yeni sürümü indirip doğrular, kurmadan önce sorar.",
            auto,
        ) { vm.setAutoUpdate(it) }
    }
}

@Composable
private fun UpdateCard(badge: String, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dtv.Panel).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            badge,
            color = Dtv.OnAccent,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Dtv.Accent).padding(horizontal = 8.dp, vertical = 3.dp),
        )
        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
        content()
    }
}

// ---------------------------------------------------------------- pieces

@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().widthIn(max = 860.dp).clip(RoundedCornerShape(16.dp)).background(Dtv.Panel).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
internal fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Dtv.Line))
}

/** A title, a line on what it does, and a switch; the whole row toggles it. */
@Composable
internal fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(vertical = 4.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Dtv.Muted, fontSize = 14.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = null, // the row handles it: one target, one announcement
            colors = SwitchDefaults.colors(checkedTrackColor = Dtv.Accent, checkedThumbColor = Color.White),
        )
    }
}

/** Ayarlar › Görünüm › Arayüz ölçeği, in percent. */
private val UI_SCALES = listOf(100, 90, 85, 80, 70)

/** The small player's width and margin (MiniPlayer.kt), less the section's own margin. */
private val MINI_PLAYER_ROOM = 300.dp

private fun sizeText(bytes: Long): String = String.format(Locale.forLanguageTag("tr"), "%.1f MB", bytes / 1048576.0)

private fun hostOf(url: String): String = url.substringAfter("://", url).substringBefore('/').substringAfter('@')

private fun accountText(info: XtreamInfo): String = buildList {
    add(if (info.trial) "Deneme hesabı" else "Hesap etkin")
    add(
        info.expiry?.let {
            "bitiş " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it * 1000))
        } ?: "süresiz",
    )
    info.maxConnections?.let { add("${info.activeConnections ?: 0}/$it bağlantı") }
}.joinToString(" · ")
