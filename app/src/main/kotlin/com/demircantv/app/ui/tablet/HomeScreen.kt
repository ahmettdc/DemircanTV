package com.demircantv.app.ui.tablet

import com.demircantv.app.data.SourceKind
import com.demircantv.app.data.XtreamInfo
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.BuildConfig
import com.demircantv.app.R
import com.demircantv.app.data.ImportState
import com.demircantv.app.ui.HomeTab
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.classify.ContentType
import com.demircantv.core.classify.Reason
import com.demircantv.core.library.Library
import com.demircantv.core.merge.Channel

private const val FAVORITES = "\u0000fav"

/** Screen 20: rail, channel list and the small player. Films, series and settings are tabs. */
@Composable
fun HomeScreen(vm: MainViewModel) {
    val library by vm.library.collectAsStateWithLifecycle()
    val lib = library ?: Library.EMPTY
    // Each tab keeps its search, group and scroll while another tab is open.
    val tabs = rememberSaveableStateHolder()
    Row(Modifier.fillMaxSize().background(Dtv.Ground).safeDrawingPadding()) {
        HomeRail(vm.tab) { vm.tab = it }
        val rest = Modifier.weight(1f)
        tabs.SaveableStateProvider(vm.tab.name) {
            when (vm.tab) {
                HomeTab.LIVE -> LiveTab(vm, lib, rest)
                HomeTab.MOVIES -> MoviesTab(vm, lib, rest)
                HomeTab.SERIES -> SeriesTab(vm, lib, rest)
                HomeTab.SETTINGS -> SettingsTab(vm, lib, rest)
            }
        }
    }
}

@Composable
private fun HomeRail(tab: HomeTab, onSelect: (HomeTab) -> Unit) {
    val colors = NavigationRailItemDefaults.colors(
        selectedIconColor = Dtv.Accent,
        selectedTextColor = Dtv.Text,
        indicatorColor = Dtv.AccentSoft,
        unselectedIconColor = Dtv.Muted,
        unselectedTextColor = Dtv.Muted,
    )
    @Composable
    fun item(t: HomeTab, @DrawableRes icon: Int, label: String) = NavigationRailItem(
        selected = tab == t,
        onClick = { onSelect(t) },
        icon = { Icon(painterResource(icon), contentDescription = null) },
        label = { Text(label) },
        colors = colors,
    )
    NavigationRail(containerColor = Dtv.Rail, contentColor = Dtv.Muted) {
        Spacer(Modifier.height(8.dp))
        item(HomeTab.LIVE, R.drawable.ic_tv, "Canlı TV")
        item(HomeTab.MOVIES, R.drawable.ic_movie, "Filmler")
        item(HomeTab.SERIES, R.drawable.ic_series, "Diziler")
        Spacer(Modifier.weight(1f))
        item(HomeTab.SETTINGS, R.drawable.ic_settings, "Ayarlar")
        Spacer(Modifier.height(8.dp))
    }
}

// ---------------------------------------------------------------- live

@Composable
private fun LiveTab(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }

    val numbers = remember(lib) { lib.channels.withIndex().associate { it.value.id to it.index + 1 } }
    val chips = remember(lib, favorites) {
        // A merged channel counts in every group one of its copies was in.
        val groups = lib.channels.flatMap { it.groups }.groupingBy { it }.eachCount()
        val short = shortNames(groups.keys)
        listOf(
            ChipItem(null, "Tümü", lib.channels.size),
            ChipItem(FAVORITES, "Favoriler", lib.channels.count { it.id in favorites }),
        ) + groups.map { (name, count) -> ChipItem(name, short[name] ?: name, count) }
    }
    val shown = rememberShown(lib, query, group, favorites, typing = query.isNotEmpty()) {
        filterItems(
            lib.channels,
            query,
            groupChosen = group != null,
            inGroup = { ch -> if (group == FAVORITES) ch.id in favorites else group in ch.groups },
            text = { it.searchText },
        )
    }
    // Previous / next channel follow what the list shows.
    LaunchedEffect(shown) { vm.setZapOrder(shown.all.map { it.id }) }

    BoxWithConstraints(modifier.fillMaxHeight()) {
        // Side by side only in landscape: upright, the list would be a narrow strip beside an empty right half.
        val wide = maxWidth >= 900.dp && maxWidth > maxHeight
        val list: @Composable (Modifier) -> Unit = { m ->
            Column(m.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(Modifier.height(4.dp))
                SearchField(query, { query = it }, "Kanal ara", Modifier.fillMaxWidth())
                ChipRow(chips, group, { group = it })
                val row: @Composable (Channel) -> Unit = { ch ->
                    ChannelRow(
                        channel = ch,
                        number = numbers[ch.id] ?: 0,
                        playing = ch.id == vm.currentChannelId,
                        favorite = ch.id in favorites,
                        onPlay = { vm.playChannel(ch) },
                        onFavorite = { vm.toggleFavorite(ch.id) },
                    )
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(shown.inGroup, key = { it.id }) { row(it) }
                    if (shown.elsewhere.isNotEmpty()) {
                        item(key = "\u0000elsewhere") { ElsewhereHeading(shown.elsewhere.size) }
                        items(shown.elsewhere, key = { it.id }) { row(it) }
                    }
                    if (shown.isEmpty) {
                        item(key = "\u0000empty") {
                            EmptyNote(
                                when {
                                    query.isNotBlank() -> "“${query.trim()}” için kanal bulunamadı."
                                    group == FAVORITES -> "Henüz favori yok. Bir kanalın yanındaki yıldıza dokun."
                                    lib.channels.isEmpty() -> "Bu listede canlı kanal yok."
                                    else -> "Bu grupta kanal yok."
                                },
                            )
                        }
                    }
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                list(Modifier.weight(0.46f).fillMaxHeight())
                PlayerPane(vm, favorites, compact = false, Modifier.weight(0.54f).fillMaxHeight().padding(16.dp))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                PlayerPane(vm, favorites, compact = true, Modifier.fillMaxWidth().padding(16.dp))
                list(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ChannelRow(
    channel: Channel,
    number: Int,
    playing: Boolean,
    favorite: Boolean,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (playing) Dtv.AccentSoft else Dtv.Panel)
            .drawBehind { if (playing) drawRect(Dtv.Accent, Offset.Zero, Size(4.dp.toPx(), size.height)) }
            .clickable(onClick = onPlay)
            .padding(start = 12.dp),
    ) {
        Text("$number", color = Dtv.Muted, fontSize = 15.sp, modifier = Modifier.width(36.dp))
        ChannelLogo(channel.name, channel.logo)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(channel.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = if (channel.sources.size > 1) "${channel.group} · ${channel.sources.size} kaynak" else channel.group
            Text(sub, color = Dtv.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onFavorite, modifier = Modifier.size(56.dp)) {
            Icon(
                painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline),
                contentDescription = if (favorite) "Favorilerden çıkar" else "Favorilere ekle",
                tint = if (favorite) Dtv.Accent else Dtv.Muted,
            )
        }
    }
}

@Composable
private fun PlayerPane(vm: MainViewModel, favorites: Set<String>, compact: Boolean, modifier: Modifier) {
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val importState by vm.importState.collectAsStateWithLifecycle()
    val channelId = vm.currentChannelId
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val playing = ui.active && ui.isLive
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // Upright, an empty 16:9 box would push the list half a screen down.
                .then(if (compact && !playing) Modifier.height(120.dp) else Modifier.aspectRatio(16f / 9f))
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (playing) {
                VideoSurface(vm.player.player, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().clickable { vm.openFullscreen() })
                Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) { LiveBadge() }
                if (ui.buffering) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = Dtv.Accent)
                        ui.status?.let { Text(it, color = Dtv.TextSoft, fontSize = 13.sp) }
                    }
                }
                ui.error?.let { message ->
                    Column(
                        Modifier.fillMaxSize().background(Color(0xCC05080A)).clickable { vm.openFullscreen() }.padding(20.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Yayın açılamadı", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        Text(message, color = Dtv.TextSoft, fontSize = 15.sp)
                        Text("Ayrıntı için dokun", color = Dtv.Muted, fontSize = 14.sp)
                    }
                }
            } else {
                Text("Listeden bir kanal seç", color = Dtv.Muted, fontSize = 17.sp)
            }
        }
        if (ui.active && ui.isLive) {
            Text(ui.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SourceChip(vm, Dtv.TextSoft, 15)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = vm::openFullscreen,
                    colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                ) {
                    Icon(painterResource(R.drawable.ic_fullscreen), null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tam ekran", fontWeight = FontWeight.ExtraBold)
                }
                if (channelId != null) {
                    val fav = channelId in favorites
                    OutlinedButton(onClick = { vm.toggleFavorite(channelId) }) {
                        Icon(painterResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_outline), null, tint = Dtv.Accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (fav) "Favorilerde" else "Favori")
                    }
                }
                OutlinedButton(onClick = vm.player::togglePause) {
                    Icon(painterResource(if (ui.playing) R.drawable.ic_pause else R.drawable.ic_play), contentDescription = if (ui.playing) "Duraklat" else "Oynat", modifier = Modifier.size(20.dp))
                }
            }
        }
        when (val s = importState) {
            is ImportState.Running -> Text("Liste yenileniyor: ${s.step.title.lowercase()}", color = Dtv.Muted, fontSize = 14.sp)
            is ImportState.Failed -> Text("Liste yenilenemedi: ${s.message} Son kayıtlı liste kullanılıyor.", color = Dtv.AccentText, fontSize = 14.sp)
            else -> Unit
        }
        if (!compact) {
            Spacer(Modifier.weight(1f, fill = false))
            Text("Dokun: oynat · yıldız: favori · görüntüye dokun: tam ekran", color = Dtv.Muted, fontSize = 14.sp)
        }
    }
}

// ---------------------------------------------------------------- settings

@Composable
private fun SettingsTab(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val account by vm.account.collectAsStateWithLifecycle()
    Column(
        modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Ayarlar", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Card {
            Text(playlist?.name ?: "Liste yok", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            val st = lib.stats
            Text("${st.channels} kanal · ${st.movies} film · ${st.series} dizi · ${st.mergedChannels} kanal birleşti", color = Dtv.Muted, fontSize = 15.sp)
            playlist?.let {
                when (it.kind) {
                    SourceKind.FILE -> "Cihazdaki dosya"
                    SourceKind.XTREAM -> "Xtream · ${hostOf(it.source)}"
                    SourceKind.URL -> hostOf(it.source)
                }
            }?.let { Text(it, color = Color(0xFF6F7C85), fontSize = 14.sp) }
            account?.let { Text(accountText(it), color = Dtv.TextSoft, fontSize = 14.sp) }
            // The last refresh's outcome: a failed one keeps the saved list, and says why.
            val importState by vm.importState.collectAsStateWithLifecycle()
            when (val s = importState) {
                is ImportState.Running -> Text("Yenileniyor: ${s.step.title.lowercase()}", color = Dtv.Muted, fontSize = 14.sp)
                is ImportState.Failed -> Text("Son yenileme olmadı: ${s.message} Son kayıtlı liste kullanılıyor.", color = Dtv.AccentText, fontSize = 14.sp)
                else -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = vm::refreshNow) {
                    Icon(painterResource(R.drawable.ic_refresh), null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Şimdi yenile")
                }
                OutlinedButton(onClick = vm::changePlaylist) { Text("Listeyi değiştir") }
            }
        }
        Text("Gruplar", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text("Türü uygulama tahmin eder. Elle düzeltme sonraki adımda gelecek.", color = Dtv.Muted, fontSize = 15.sp)
        lib.groups.take(200).forEach { g ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Dtv.Panel).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${g.name} · ${g.entryCount}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Tahmin: ${reasonText(g.reason)}", color = Dtv.Muted, fontSize = 14.sp)
                }
                Text(typeText(g.type), color = Dtv.AccentText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("Hakkında", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Card {
            Text("DemircanTV ${BuildConfig.VERSION_NAME}", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("Otomatik güncelleme (GitHub Releases) 1. aşamanın sonraki adımında gelecek.", color = Dtv.Muted, fontSize = 15.sp)
        }
        Spacer(Modifier.height(LocalBottomInset.current))
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dtv.Panel).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

private fun hostOf(url: String): String = url.substringAfter("://", url).substringBefore('/').substringAfter('@')

private fun typeText(type: ContentType?): String = when (type) {
    ContentType.LIVE -> "Canlı"
    ContentType.MOVIE -> "Film"
    ContentType.SERIES -> "Dizi"
    null -> "Gizli"
}

private fun reasonText(reason: Reason): String = when (reason) {
    Reason.USER -> "senin seçimin"
    Reason.TAG -> "listedeki tür etiketi"
    Reason.URL_PATH -> "adresteki /live/, /movie/ ya da /series/"
    Reason.EPISODE_NAME -> "adlarda S01E01 kalıbı"
    Reason.EXTENSION -> "dosya uzantısı"
    Reason.GROUP_VOTE -> "grubun çoğunluğu"
    Reason.DEFAULT -> "ipucu yok, canlı sayıldı"
}

private fun accountText(info: XtreamInfo): String = buildList {
    add(if (info.trial) "Deneme hesabı" else "Hesap etkin")
    add(
        info.expiry?.let {
            "bitiş " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it * 1000))
        } ?: "süresiz",
    )
    info.maxConnections?.let { add("${info.activeConnections ?: 0}/$it bağlantı") }
}.joinToString(" · ")
