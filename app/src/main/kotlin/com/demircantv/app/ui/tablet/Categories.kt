package com.demircantv.app.ui.tablet

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.classify.ContentType
import com.demircantv.core.library.CategoryEdits
import com.demircantv.core.library.GroupInfo
import com.demircantv.core.library.Library
import com.demircantv.core.merge.Channel
import com.demircantv.core.merge.SourceMerger
import com.demircantv.core.util.Search

// ---------------------------------------------------------------- Settings › Kategoriler

/**
 * Screen 17 › Kategoriler: categories of the user's own ("Formula 1" with a channel that stays in
 * "Spor" too), and the list's groups, which can be hidden and, for live ones, get channels or lose them.
 */
@Composable
internal fun CategoriesSection(vm: MainViewModel, lib: Library, back: (() -> Unit)?, modifier: Modifier) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    val edits = cats ?: CategoryEdits()
    var query by rememberSaveable { mutableStateOf("") }
    /** "" while a new category is being named, else the category being renamed. */
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val counts = remember(lib) { lib.channels.flatMap { it.groups }.groupingBy { it }.eachCount() }
    val shown = remember(lib.groups, query) {
        val words = Search.words(query)
        if (words.isEmpty()) lib.groups else lib.groups.filter { Search.matches(words, Search.text(listOf(it.name))) }
    }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 20.dp + LocalBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "\u0000head") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Kategoriler", back)
                Text(
                    "Kendi kategorini aç ve kanal ekle: kanal listedeki grubunda da görünmeye devam eder. " +
                        "Kanala basılı tutup “Kategoriler”den de ekleyebilirsin. Seçimlerin liste yenilense de korunur.",
                    color = Dtv.Muted,
                    fontSize = 15.sp,
                )
            }
        }
        item(key = "\u0000mine") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("Kendi kategorilerin", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                Button(
                    onClick = { naming = "" },
                    colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                ) { Text("Yeni kategori", fontWeight = FontWeight.ExtraBold) }
            }
        }
        if (edits.custom.isEmpty()) {
            item(key = "\u0000mine-empty") {
                Text(
                    "Henüz yok. Örnek: “Formula 1” aç, Spor'daki kanalı ekle; kanal iki yerde de görünür.",
                    color = Dtv.Muted,
                    fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Dtv.Panel).padding(16.dp),
                )
            }
        }
        itemsIndexed(edits.custom, key = { _, name -> "c:$name" }) { i, name ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Dtv.Panel).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_label), null, tint = Dtv.Accent, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${counts[name] ?: 0} kanal", color = Dtv.Muted, fontSize = 14.sp)
                    }
                    IconButton(onClick = { vm.moveCategory(name, -1) }, enabled = i > 0) {
                        Icon(painterResource(R.drawable.ic_arrow_up), "$name yukarı", tint = if (i > 0) Dtv.TextSoft else Dtv.Line)
                    }
                    IconButton(onClick = { vm.moveCategory(name, 1) }, enabled = i < edits.custom.lastIndex) {
                        Icon(painterResource(R.drawable.ic_arrow_down), "$name aşağı", tint = if (i < edits.custom.lastIndex) Dtv.TextSoft else Dtv.Line)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { picking = name }) { Text("Kanallar") }
                    TextButton(onClick = { naming = name }) { Text("Adını değiştir", color = Dtv.TextSoft) }
                    TextButton(onClick = { deleting = name }) { Text("Sil", color = Dtv.AccentText) }
                }
            }
        }
        item(key = "\u0000list") {
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Listedeki gruplar", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    "Gizlenen grup hiçbir yerde çıkmaz. Canlı bir gruba kanal ekleyebilir ya da gruptan kanal çıkarabilirsin.",
                    color = Dtv.Muted,
                    fontSize = 15.sp,
                )
                if (lib.groups.size > 8) SearchField(query, { query = it }, "Grup ara", Modifier.fillMaxWidth())
            }
        }
        items(shown, key = { "g:" + it.name }) { g -> ListGroupRow(vm, g, edits, counts[g.name] ?: 0) { picking = g.name } }
        if (shown.isEmpty()) item(key = "\u0000empty") { EmptyNote(if (lib.groups.isEmpty()) "Listede grup yok." else "Bu adla grup yok.") }
    }

    naming?.let { old ->
        NameDialog(
            title = if (old.isEmpty()) "Yeni kategori" else "Adını değiştir",
            initial = old,
            confirm = if (old.isEmpty()) "Oluştur" else "Kaydet",
            onDismiss = { naming = null },
        ) { name -> if (old.isEmpty()) vm.createCategory(name) else vm.renameCategory(old, name) }
    }
    picking?.let { ChannelPickerDialog(vm, lib, it, own = it in edits.custom) { picking = null } }
    deleting?.let { name ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Dtv.Panel,
            title = { Text("“$name” silinsin mi?", color = Color.White, fontWeight = FontWeight.ExtraBold) },
            text = { Text("Kanallar silinmez; listedeki gruplarında kalır.", color = Dtv.TextSoft) },
            confirmButton = {
                TextButton(onClick = { vm.deleteCategory(name); deleting = null }) { Text("Sil", color = Dtv.AccentText) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun ListGroupRow(vm: MainViewModel, g: GroupInfo, edits: CategoryEdits, channels: Int, onPick: () -> Unit) {
    val hidden = g.type == null
    val (plus, minus) = edits.editsOf(g.name)
    val what = when (g.type) {
        ContentType.LIVE -> "Canlı · $channels kanal"
        ContentType.MOVIE -> "Film · ${g.entryCount}"
        ContentType.SERIES -> "Dizi · ${g.entryCount} bölüm"
        null -> "Gizli · ${g.entryCount} kayıt"
    }
    val hand = buildList {
        if (plus > 0) add("$plus kanal eklendi")
        if (minus > 0) add("$minus kanal çıkarıldı")
    }.joinToString(", ")
    var resetting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Dtv.Panel).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Switch) { vm.setGroupHidden(g.name, !hidden) },
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(g.name, color = if (hidden) Dtv.Muted else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (hand.isEmpty()) what else "$what · elle: $hand", color = if (hand.isEmpty()) Dtv.Muted else Dtv.AccentText, fontSize = 14.sp)
            }
            Switch(
                checked = !hidden,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(checkedTrackColor = Dtv.Accent, checkedThumbColor = Color.White),
            )
        }
        if (g.type == ContentType.LIVE) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onPick) { Text("Kanallar", color = Dtv.TextSoft) }
                if (plus + minus > 0) TextButton(onClick = { resetting = true }) { Text("Listedeki haline dön", color = Dtv.Accent) }
            }
        }
    }
    if (resetting) {
        AlertDialog(
            onDismissRequest = { resetting = false },
            containerColor = Dtv.Panel,
            title = { Text("“${g.name}” listedeki haline dönsün mü?", color = Color.White, fontWeight = FontWeight.ExtraBold) },
            text = { Text("Elle yaptıkların geri alınır ($hand).", color = Dtv.TextSoft) },
            confirmButton = { TextButton(onClick = { vm.resetCategory(g.name); resetting = false }) { Text("Dön") } },
            dismissButton = { TextButton(onClick = { resetting = false }) { Text("Vazgeç") } },
        )
    }
}

/** A name for a category; [onConfirm] answers false when it is empty or already used. */
@Composable
private fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Boolean) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dtv.Panel,
        title = { Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(CategoryEdits.MAX_NAME); error = false },
                    label = { Text("Kategori adı") },
                    placeholder = { Text("Örnek: Formula 1") },
                    singleLine = true,
                    isError = error,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error) Text("Bu ad boş ya da zaten var.", color = Dtv.AccentText, fontSize = 14.sp)
            }
        },
        confirmButton = { TextButton(onClick = { if (onConfirm(text)) onDismiss() else error = true }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/** Every live channel with a tick for [category]: ticking one puts it in, unticking takes it out. */
@Composable
private fun ChannelPickerDialog(vm: MainViewModel, lib: Library, category: String, own: Boolean, onDone: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Members first, as they were when the list opened: a ticked row does not jump away.
    val firstMembers = remember(category) { lib.channels.filter { category in it.groups }.map { it.id }.toSet() }
    val now = remember(lib) { lib.channels.associateBy { it.id } }
    val shown = rememberShown(query, category, typing = query.isNotEmpty()) {
        val hits = filterItems(lib.channels, query, groupChosen = false, inGroup = { true }, text = { it.searchText }).inGroup
        Shown(if (query.isBlank()) hits.sortedByDescending { it.id in firstMembers } else hits, emptyList())
    }
    val count = remember(lib, category) { lib.channels.count { category in it.groups } }
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxHeight(0.92f)
                .padding(16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Dtv.Panel)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("$category · kanallar", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (own) "İşaretlediğin kanallar bu kategoride de görünür; kendi gruplarından çıkmaz."
                else "İşareti kaldırılan kanal bu gruptan çıkar; işaretlenen eklenir. Liste yenilense de kalır.",
                color = Dtv.TextSoft,
                fontSize = 15.sp,
            )
            SearchField(query, { query = it }, "Kanal ara", Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(shown.inGroup, key = { it.id }) { ch ->
                    val current = now[ch.id] ?: ch
                    CheckRow(category in current.groups, onToggle = { vm.setCategory(current, category, it) }) {
                        ChannelLogo(current.name, current.logo, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(current.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(current.groups.joinToString(" · ").ifEmpty { "Grubu yok" }, color = Dtv.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (shown.isEmpty) item(key = "\u0000empty") { EmptyNote(if (query.isBlank()) "Listede canlı kanal yok." else "“${query.trim()}” için kanal bulunamadı.") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$count kanal bu kategoride", color = Dtv.Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Button(
                    onClick = onDone,
                    colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                ) { Text("Bitti", fontWeight = FontWeight.ExtraBold) }
            }
        }
    }
}

/** A row that ticks or unticks as a whole (one target, one announcement). */
@Composable
internal fun CheckRow(checked: Boolean, onToggle: (Boolean) -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) Dtv.AccentSoft else Dtv.PanelHigh)
            .clickable(role = Role.Checkbox) { onToggle(!checked) }
            .padding(start = 4.dp, end = 14.dp),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(checkedColor = Dtv.Accent, checkmarkColor = Dtv.OnAccent, uncheckedColor = Dtv.Muted),
            modifier = Modifier.padding(12.dp),
        )
        content()
    }
}

// ---------------------------------------------------------------- channel options (long press)

/** A channel's options, opened by a long press: favourite, categories, sources, play. */
@Composable
fun ChannelOptions(vm: MainViewModel) {
    val id = vm.optionsFor ?: return
    val library by vm.library.collectAsStateWithLifecycle()
    val lib = library
    val channel = lib?.channels?.firstOrNull { it.id == id }
    if (lib == null || channel == null) {
        // Gone, e.g. a split-off channel put back into its own.
        LaunchedEffect(id) { vm.closeChannelOptions() }
        return
    }
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    var page by rememberSaveable(id) { mutableIntStateOf(0) }
    Dialog(onDismissRequest = vm::closeChannelOptions, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Back on "Kategoriler" goes to the options, not out of the dialog.
        BackHandler(enabled = page != 0) { page = 0 }
        // Scrolls when it does not fit: in landscape with the keyboard open, "Tamam" and "Kapat" stay in reach.
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .imePadding()
                .padding(16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Dtv.Panel)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                ChannelLogo(channel.name, channel.logo, size = 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(channel.name, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(channel.groups.joinToString(" · ").ifEmpty { "Grubu yok" }, color = Dtv.Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (page == 0) {
                val fav = channel.id in favorites
                OptionRow(if (fav) R.drawable.ic_star else R.drawable.ic_star_outline, if (fav) "Favorilerden çıkar" else "Favorilere ekle") {
                    vm.toggleFavorite(channel.id)
                }
                OptionRow(R.drawable.ic_label, "Kategoriler", "Kendi kategorine ekle, başka grupta da göster ya da çıkar") {
                    if (vm.categoriesGuarded) vm.requirePin("Kategorileri değiştirmek için PIN gir.") { page = 1 } else page = 1
                }
                if (channel.sources.size > 1) {
                    OptionRow(R.drawable.ic_layers, "Kaynaklar", "${channel.sources.size} kaynak · sırası, ayrı kanal yapma") {
                        vm.closeChannelOptions()
                        vm.openSources(channel.id)
                    }
                }
                if (channel.id.startsWith(SourceMerger.SPLIT_PREFIX)) {
                    OptionRow(R.drawable.ic_merge, "Kanalına geri kat", "Bu kaynak ayrı kanal yapılmıştı") {
                        vm.unsplit(channel)
                        vm.closeChannelOptions()
                    }
                }
                OptionRow(R.drawable.ic_play, if (channel.id == vm.currentChannelId) "Oynuyor" else "Oynat") {
                    vm.playChannel(channel)
                    vm.closeChannelOptions()
                }
                TextButton(onClick = vm::closeChannelOptions, modifier = Modifier.align(Alignment.End)) { Text("Kapat") }
            } else {
                CategoryChoice(vm, lib, channel) { page = 0 }
            }
        }
    }
}

@Composable
private fun OptionRow(@DrawableRes icon: Int, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(painterResource(icon), null, tint = Dtv.Accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            subtitle?.let { Text(it, color = Dtv.Muted, fontSize = 14.sp) }
        }
    }
}

/** Which categories [channel] shows in: the user's own first, then the list's live groups; and a new one. */
@Composable
private fun CategoryChoice(vm: MainViewModel, lib: Library, channel: Channel, back: () -> Unit) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    val custom = cats?.custom.orEmpty()
    val names = remember(lib, custom) { vm.categoryNames(lib) }
    var query by rememberSaveable { mutableStateOf("") }
    var newName by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val shown = remember(names, query) {
        val words = Search.words(query)
        if (words.isEmpty()) names else names.filter { Search.matches(words, Search.text(listOf(it))) }
    }
    Text("“${channel.name}” hangi gruplarda görünsün? Kendi kategorilerin en üstte.", color = Dtv.TextSoft, fontSize = 15.sp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = newName,
            onValueChange = { newName = it.take(CategoryEdits.MAX_NAME); error = false },
            label = { Text("Yeni kategori") },
            placeholder = { Text("Örnek: Formula 1") },
            singleLine = true,
            isError = error,
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = {
                val clean = CategoryEdits.cleanName(newName)
                if (clean != null && vm.createCategory(clean)) {
                    vm.setCategory(channel, clean, true)
                    newName = ""
                } else {
                    error = true
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
        ) { Text("Ekle", fontWeight = FontWeight.ExtraBold) }
    }
    if (error) Text("Bu ad boş ya da zaten var; varsa aşağıdan işaretle.", color = Dtv.AccentText, fontSize = 14.sp)
    if (names.size > 10) SearchField(query, { query = it }, "Grup ara", Modifier.fillMaxWidth())
    LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(shown, key = { it }) { name ->
            CheckRow(name in channel.groups, onToggle = { vm.setCategory(channel, name, it) }) {
                Text(name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (name in custom) Text("kendi kategorin", color = Dtv.AccentText, fontSize = 13.sp)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = back) { Text("Tamam") }
    }
}
