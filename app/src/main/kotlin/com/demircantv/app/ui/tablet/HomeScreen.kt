package com.demircantv.app.ui.tablet

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.BuildConfig
import com.demircantv.app.R
import com.demircantv.app.data.ImportState
import com.demircantv.app.data.SourceKind
import com.demircantv.app.data.Updater
import com.demircantv.app.data.XtreamInfo
import com.demircantv.app.ui.HomeTab
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.classify.ContentType
import com.demircantv.core.classify.Reason
import com.demircantv.core.library.Library
import com.demircantv.core.epg.Programme
import com.demircantv.core.merge.Channel

private const val FAVORITES = MainViewModel.FAVORITES_GROUP
private const val RECENT = MainViewModel.RECENT_GROUP

/**
 * The live list's chips: all, favourites, the channels watched last (when there are any), the
 * user's own categories (empty ones too), then every group of the list (a merged channel counts in
 * each of its groups).
 */
internal fun liveChips(lib: Library, favorites: Set<String>, custom: List<String> = emptyList(), recent: Int = 0): List<ChipItem> {
    val groups = lib.channels.flatMap { it.groups }.groupingBy { it }.eachCount()
    val listGroups = groups.keys.filterNot { it in custom }
    val short = shortNames(listGroups)
    return listOfNotNull(
        ChipItem(null, "Tümü", lib.channels.size),
        ChipItem(FAVORITES, "Favoriler", lib.channels.count { it.id in favorites }),
        ChipItem(RECENT, "Son izlenenler", recent).takeIf { recent > 0 },
    ) + custom.map { ChipItem(it, it, groups[it] ?: 0) } +
        listGroups.map { name -> ChipItem(name, short[name] ?: name, groups.getValue(name)) }
}

/**
 * The channels watched last, the last first. While "Son izlenenler" is chosen its order holds
 * still, so a channel tapped there does not jump to the top under the finger.
 */
@Composable
internal fun rememberRecent(vm: MainViewModel, lib: Library, group: String?): List<Channel> {
    val ids by vm.recentChannels.collectAsStateWithLifecycle()
    val held = remember(group == RECENT, ids.isEmpty()) { ids }
    val order = if (group == RECENT) held else ids
    return remember(lib, order) { vm.recentChannelsOf(lib, order) }
}

internal fun inLiveGroup(channel: Channel, group: String?, favorites: Set<String>): Boolean = when (group) {
    null -> true
    FAVORITES -> channel.id in favorites
    else -> group in channel.groups
}

/** Screen 20: rail, channel list and the small player. Films, series and settings are tabs. */
@Composable
fun HomeScreen(vm: MainViewModel) {
    // With a remote: the TV's own home (drawer, Canlı TV for the remote).
    if (LocalTvUi.current) {
        com.demircantv.app.ui.tv.TvHome(vm)
        return
    }
    val library by vm.library.collectAsStateWithLifecycle()
    val lib = library ?: Library.EMPTY
    // Each tab keeps its search, group and scroll while another tab is open.
    val tabs = rememberSaveableStateHolder()
    Row(Modifier.fillMaxSize().background(Dtv.Ground).safeDrawingPadding()) {
        val update by vm.updater.state.collectAsStateWithLifecycle()
        HomeRail(vm.tab, updateReady = update is Updater.State.Ready) { vm.tab = it }
        val rest = Modifier.weight(1f)
        tabs.SaveableStateProvider(vm.tab.name) {
            when (vm.tab) {
                HomeTab.LIVE -> LiveTab(vm, lib, rest)
                HomeTab.MOVIES -> MoviesTab(vm, lib, rest)
                HomeTab.SERIES -> SeriesTab(vm, lib, rest)
                HomeTab.GUIDE -> GuideTab(vm, lib, rest)
                HomeTab.SETTINGS -> SettingsScreen(vm, lib, rest)
            }
        }
    }
}

@Composable
private fun HomeRail(tab: HomeTab, updateReady: Boolean, onSelect: (HomeTab) -> Unit) {
    val colors = NavigationRailItemDefaults.colors(
        selectedIconColor = Dtv.Accent,
        selectedTextColor = Dtv.Text,
        indicatorColor = Dtv.AccentSoft,
        unselectedIconColor = Dtv.Muted,
        unselectedTextColor = Dtv.Muted,
    )
    @Composable
    fun item(t: HomeTab, @DrawableRes icon: Int, label: String, dot: Boolean = false) = NavigationRailItem(
        selected = tab == t,
        onClick = { onSelect(t) },
        icon = {
            // A dot on "Ayarlar" while a downloaded update waits to be installed.
            BadgedBox(badge = { if (dot) Badge(containerColor = Dtv.Accent) }) {
                Icon(painterResource(icon), contentDescription = if (dot) "Yeni sürüm hazır" else null)
            }
        },
        label = { Text(label) },
        colors = colors,
    )
    NavigationRail(containerColor = Dtv.Rail, contentColor = Dtv.Muted) {
        Spacer(Modifier.height(8.dp))
        item(HomeTab.LIVE, R.drawable.ic_tv, "Canlı TV")
        item(HomeTab.MOVIES, R.drawable.ic_movie, "Filmler")
        item(HomeTab.SERIES, R.drawable.ic_series, "Diziler")
        item(HomeTab.GUIDE, R.drawable.ic_guide, "Rehber")
        Spacer(Modifier.weight(1f))
        item(HomeTab.SETTINGS, R.drawable.ic_settings, "Ayarlar", dot = updateReady)
        Spacer(Modifier.height(8.dp))
    }
}

// ---------------------------------------------------------------- live

@Composable
private fun LiveTab(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val look by vm.lookPrefs.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val parental by vm.parental.collectAsStateWithLifecycle()
    val hidden = vm.hiddenCategories(parental)
    val custom = cats?.custom.orEmpty().filterNot { it in hidden }
    var query by rememberSaveable { mutableStateOf("") }
    val group = vm.liveGroup?.takeUnless { it in hidden }

    val numbers = remember(lib) { lib.channels.withIndex().associate { it.value.id to it.index + 1 } }
    val recent = rememberRecent(vm, lib, group)
    val chips = remember(lib, favorites, custom, recent) { liveChips(lib, favorites, custom, recent.size) }
    val shown = rememberShown(lib, query, group, favorites, recent, typing = query.isNotEmpty()) {
        if (group == RECENT) {
            // In the order they were watched; a search there looks through the whole list too.
            val ids = recent.mapTo(HashSet()) { it.id }
            filterItems(if (query.isBlank()) recent else lib.channels, query, groupChosen = true, inGroup = { it.id in ids }, text = { it.searchText })
        } else {
            filterItems(
                lib.channels,
                query,
                groupChosen = group != null,
                inGroup = { ch -> inLiveGroup(ch, group, favorites) },
                text = { it.searchText },
            )
        }
    }
    // Previous / next channel follow what the list shows.
    LaunchedEffect(shown) { vm.setZapOrder(shown.all.map { it.id }) }
    val guide by vm.guide.collectAsStateWithLifecycle()
    val at = rememberNow()

    BoxWithConstraints(modifier.fillMaxHeight()) {
        // Side by side only in landscape: upright, the list would be a narrow strip beside an empty right half.
        // 840 dp: on the TV (960 × 540 dp) 880 dp are left beside the rail.
        val wide = maxWidth >= 840.dp && maxWidth > maxHeight
        val previewMax = maxHeight * 0.4f
        val list: @Composable (Modifier) -> Unit = { m ->
            Column(m.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(Modifier.height(4.dp))
                SearchField(query, { query = it }, "Kanal ara", Modifier.fillMaxWidth())
                ChipRow(chips, group, { vm.liveGroup = it })
                val row: @Composable (Channel) -> Unit = { ch ->
                    ChannelRow(
                        channel = ch,
                        number = if (look.channelNumbers) numbers[ch.id] else null,
                        playing = ch.id == vm.currentChannelId,
                        favorite = ch.id in favorites,
                        dense = look.dense,
                        // The channel already on opens full screen instead of starting again.
                        onPlay = { vm.playChannel(ch, fullscreen = vm.isPlaying(ch)) },
                        onFavorite = { vm.toggleFavorite(ch.id) },
                        onLongPress = { vm.openChannelOptions(ch.id) },
                        locked = parental.active && vm.isLocked(ch),
                        now = guide.now(ch.id, at),
                        at = at,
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
                                    group == RECENT -> "Henüz izlenen kanal yok."
                                    lib.channels.isEmpty() -> "Bu listede canlı kanal yok."
                                    group in custom -> "Bu kategoride henüz kanal yok. Bir kanala basılı tut, “Kategoriler”den ekle."
                                    else -> "Bu kategoride kanal yok."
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
                PlayerPane(vm, favorites, compact = false, Modifier.weight(0.54f).fillMaxHeight().padding(16.dp), lib)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                PlayerPane(vm, favorites, compact = true, Modifier.fillMaxWidth().padding(16.dp), previewMaxHeight = previewMax)
                list(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun ChannelRow(
    channel: Channel,
    /** Null when channel numbers are turned off (Settings › Görünüm). */
    number: Int?,
    playing: Boolean,
    favorite: Boolean,
    dense: Boolean,
    onPlay: () -> Unit,
    /** Null: no star (the full-screen channel drawer). */
    onFavorite: (() -> Unit)?,
    /** A long press: the channel's options (categories, sources). */
    onLongPress: (() -> Unit)? = null,
    /** In a category the parental lock closes: playing asks for the PIN. */
    locked: Boolean = false,
    /** What the guide says is on, shown in place of the group. */
    now: Programme? = null,
    at: Long = 0L,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (dense) 52.dp else 64.dp) // grows with a larger font size instead of cutting the name
            .clip(RoundedCornerShape(12.dp))
            .background(if (playing) Dtv.AccentSoft else Dtv.Panel)
            .drawBehind { if (playing) drawRect(Dtv.Accent, Offset.Zero, Size(4.dp.toPx(), size.height)) }
            .combinedClickable(onClick = onPlay, onLongClick = onLongPress, onLongClickLabel = if (onLongPress != null) "Kanal seçenekleri" else null)
            .padding(start = 12.dp, end = if (onFavorite == null) 12.dp else 0.dp),
    ) {
        // Four-digit numbers still fit at a large font size.
        if (number != null) Text("$number", color = Dtv.Muted, fontSize = 15.sp, maxLines = 1, modifier = Modifier.widthIn(min = 36.dp).padding(end = 6.dp))
        ChannelLogo(channel.name, channel.logo, size = if (dense) 36.dp else 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(channel.name, color = Color.White, fontSize = if (dense) 16.sp else 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (now != null) {
                Text(now.title, color = Dtv.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ProgressLine(now.progress(at), Modifier.padding(top = 4.dp, end = 12.dp).fillMaxWidth())
            } else {
                val sub = if (channel.sources.size > 1) "${channel.group} · ${channel.sources.size} kaynak" else channel.group
                Text(sub, color = Dtv.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (locked) Icon(painterResource(R.drawable.ic_lock), contentDescription = "Kilitli", tint = Dtv.Muted, modifier = Modifier.padding(horizontal = 6.dp).size(20.dp))
        if (onFavorite != null) {
            IconButton(onClick = onFavorite, modifier = Modifier.size(56.dp)) {
                Icon(
                    painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline),
                    contentDescription = if (favorite) "Favorilerden çıkar" else "Favorilere ekle",
                    tint = if (favorite) Dtv.Accent else Dtv.Muted,
                )
            }
        }
    }
}

@Composable
private fun PlayerPane(
    vm: MainViewModel,
    favorites: Set<String>,
    compact: Boolean,
    modifier: Modifier,
    lib: Library? = null,
    /** Stacked: the picture's height at most, so a short landscape screen keeps room for the list. */
    previewMaxHeight: Dp = Dp.Unspecified,
) {
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val importState by vm.importState.collectAsStateWithLifecycle()
    val channelId = vm.currentChannelId
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val playing = ui.active && ui.isLive
        Box(
            modifier = Modifier
                // Upright, an empty 16:9 box would push the list half a screen down. Stacked, the picture
                // stays 16:9 but no taller than previewMaxHeight (narrower instead).
                .then(
                    when {
                        compact && !playing -> Modifier.fillMaxWidth().height(120.dp)
                        compact -> Modifier.heightIn(max = previewMaxHeight).aspectRatio(16f / 9f)
                        else -> Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    },
                )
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SourceChip(vm, Dtv.TextSoft, 15)
                SleepPill(vm)
            }
            val all by vm.library.collectAsStateWithLifecycle()
            NowNext(vm, remember(channelId, all) { all?.channels?.firstOrNull { it.id == channelId } })
            val recentIds by vm.recentChannels.collectAsStateWithLifecycle()
            val before = remember(channelId, recentIds, lib) { vm.previousChannel() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Icon(painterResource(if (ui.showsPause) R.drawable.ic_pause else R.drawable.ic_play), contentDescription = if (ui.showsPause) "Duraklat" else "Oynat", modifier = Modifier.size(20.dp))
                }
                before?.let { ch ->
                    // Back to the channel watched before; pressed again, back here.
                    OutlinedButton(onClick = vm::playPrevious, modifier = Modifier.widthIn(max = 260.dp)) {
                        Icon(painterResource(R.drawable.ic_history), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                OutlinedButton(onClick = { vm.sleepDialogOpen = true }) {
                    Icon(painterResource(R.drawable.ic_bedtime), contentDescription = "Uyku zamanlayıcısı", modifier = Modifier.size(20.dp))
                }
            }
        }
        when (val s = importState) {
            is ImportState.Running -> Text("Liste yenileniyor: ${s.step.title.lowercase()}", color = Dtv.Muted, fontSize = 14.sp)
            is ImportState.Failed -> Text("Liste yenilenemedi: ${s.message} Son kayıtlı liste kullanılıyor.", color = Dtv.AccentText, fontSize = 14.sp)
            else -> Unit
        }
        if (!compact) {
            // Side by side, the room under the picture holds the favourites: one tap away.
            val favs = remember(lib, favorites) { lib?.channels?.filter { it.id in favorites }.orEmpty() }
            if (favs.isNotEmpty()) {
                Text("Favoriler", color = Dtv.TextSoft, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(170.dp),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(favs, key = { it.id }) { ch ->
                        val on = ch.id == channelId
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) Dtv.AccentSoft else Dtv.Panel)
                                .clickable { vm.playChannel(ch, fullscreen = vm.isPlaying(ch)) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            ChannelLogo(ch.name, ch.logo, size = 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(ch.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
        // Upright too: a long press is the only way to a channel's categories and sources, so it is said.
        Text("Dokun: oynat · basılı tut: kategori ve kaynaklar · görüntüye dokun: tam ekran", color = Dtv.Muted, fontSize = 14.sp)
    }
}

// ---------------------------------------------------------------- settings


