package com.demircantv.app.ui.tv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.ListItem
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.demircantv.app.R
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.tablet.ChannelLogo
import com.demircantv.app.ui.tablet.LiveBadge
import com.demircantv.app.ui.tablet.SearchField
import com.demircantv.app.ui.tablet.VideoSurface
import com.demircantv.app.ui.tablet.filterItems
import com.demircantv.app.ui.tablet.inLiveGroup
import com.demircantv.app.ui.tablet.liveChips
import com.demircantv.app.ui.tablet.rememberNow
import com.demircantv.app.ui.tablet.rememberRecent
import com.demircantv.app.ui.tablet.rememberShown
import com.demircantv.app.ui.tablet.trNumber
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Library
import com.demircantv.core.merge.Channel
import java.text.DateFormat
import java.util.Date

/**
 * Canlı TV with a remote: groups, channels and the picture side by side. OK on a channel plays it
 * here; OK on the one playing opens it full screen. Green adds it to the favourites, red (or a long
 * OK) opens its options; INFO and MENU are the TV's own on this remote.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvLiveScreen(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val look by vm.lookPrefs.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val parental by vm.parental.collectAsStateWithLifecycle()
    val guide by vm.guide.collectAsStateWithLifecycle()
    val hidden = vm.hiddenCategories(parental)
    val custom = cats?.custom.orEmpty().filterNot { it in hidden }
    var query by rememberSaveable { mutableStateOf("") }
    val group = vm.liveGroup?.takeUnless { it in hidden }
    val at = rememberNow()

    val numbers = remember(lib) { lib.channels.withIndex().associate { it.value.id to it.index + 1 } }
    val recent = rememberRecent(vm, lib, group)
    val chips = remember(lib, favorites, custom, recent) { liveChips(lib, favorites, custom, recent.size) }
    val shown = rememberShown(lib, query, group, favorites, recent, typing = query.isNotEmpty()) {
        if (group == MainViewModel.RECENT_GROUP) {
            val ids = recent.mapTo(HashSet()) { it.id }
            filterItems(if (query.isBlank()) recent else lib.channels, query, groupChosen = true, inGroup = { it.id in ids }, text = { it.searchText })
        } else {
            filterItems(lib.channels, query, groupChosen = group != null, inGroup = { ch -> inLiveGroup(ch, group, favorites) }, text = { it.searchText })
        }
    }
    // CH ± and ▲▼ in the player follow what the list shows.
    LaunchedEffect(shown) { vm.setZapOrder(shown.all.map { it.id }) }

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        // Groups.
        LazyColumn(
            Modifier.width(220.dp).fillMaxHeight().focusRestorer(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(chips, key = { it.key ?: "\u0000all" }) { chip ->
                DenseListItem(
                    selected = chip.key == group,
                    onClick = { vm.liveGroup = chip.key },
                    headlineContent = { Text(chip.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = chip.count?.let { n -> { Text(trNumber(n), fontSize = 12.sp) } },
                )
            }
        }

        // Channels.
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchField(query, { query = it }, "Kanal ara", Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f).focusRestorer(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(shown.all, key = { it.id }) { ch ->
                    TvChannelRow(
                        channel = ch,
                        number = if (look.channelNumbers) numbers[ch.id] else null,
                        playing = ch.id == vm.currentChannelId,
                        favorite = ch.id in favorites,
                        locked = parental.active && vm.isLocked(ch),
                        now = guide.now(ch.id, at)?.title,
                        onPlay = { vm.playChannel(ch, fullscreen = vm.isPlaying(ch)) },
                        onFavorite = { vm.toggleFavorite(ch.id) },
                        onOptions = { vm.openChannelOptions(ch.id) },
                    )
                }
                if (shown.isEmpty) {
                    item(key = "\u0000empty") {
                        Text(
                            when {
                                query.isNotBlank() -> "“${query.trim()}” için kanal bulunamadı."
                                group == MainViewModel.FAVORITES_GROUP -> "Henüz favori yok. Bir kanalda Yeşil tuşa bas."
                                group == MainViewModel.RECENT_GROUP -> "Henüz izlenen kanal yok."
                                else -> "Bu grupta kanal yok."
                            },
                            color = Dtv.Muted,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }

        // The picture.
        Preview(vm, lib, at, Modifier.weight(0.9f).fillMaxHeight())
    }
}

@Composable
private fun TvChannelRow(
    channel: Channel,
    number: Int?,
    playing: Boolean,
    favorite: Boolean,
    locked: Boolean,
    now: String?,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
    onOptions: () -> Unit,
) {
    ListItem(
        selected = playing,
        onClick = onPlay,
        onLongClick = onOptions,
        modifier = Modifier.okPress(onClick = onPlay, onHold = onOptions).onPreviewKeyEvent { e ->
            val code = e.nativeKeyEvent.keyCode
            val mine = code == KeyEvent.KEYCODE_PROG_GREEN || code == KeyEvent.KEYCODE_PROG_RED
            if (mine && e.type == KeyEventType.KeyUp) {
                if (code == KeyEvent.KEYCODE_PROG_GREEN) onFavorite() else onOptions()
            }
            mine
        },
        leadingContent = { ChannelLogo(channel.name, channel.logo, size = 40.dp) },
        headlineContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                number?.let { Text(it.toString(), fontWeight = FontWeight.Bold, color = LocalContentColor.current.copy(alpha = 0.6f)) }
                Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            }
        },
        supportingContent = { Text(now ?: channel.group, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (locked) Icon(painterResource(R.drawable.ic_lock), contentDescription = "Kilitli", tint = LocalContentColor.current, modifier = Modifier.size(18.dp))
                if (favorite) Icon(painterResource(R.drawable.ic_star), contentDescription = "Favori", tint = Dtv.Accent, modifier = Modifier.size(18.dp))
            }
        },
    )
}

/** The channel playing, small, with what is on; a hint on the keys. */
@Composable
private fun Preview(vm: MainViewModel, lib: Library, at: Long, modifier: Modifier) {
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val guide by vm.guide.collectAsStateWithLifecycle()
    val channel = vm.currentChannelId?.let { id -> lib.channels.firstOrNull { it.id == id } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (ui.active && ui.isLive && channel != null) {
                VideoSurface(vm.player.player, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { LiveBadge() }
            } else {
                Text("Bir kanal seç, OK'e bas", color = Dtv.Muted)
            }
        }
        if (channel != null) {
            Text(channel.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = DateFormat.getTimeInstance(DateFormat.SHORT)
            guide.now(channel.id, at)?.let { p -> Text("${time.format(Date(p.start))}  ${p.title}", color = Dtv.TextSoft, fontSize = 15.sp, maxLines = 2) }
            guide.next(channel.id, at)?.let { p -> Text("${time.format(Date(p.start))}  ${p.title}", color = Dtv.Muted, fontSize = 14.sp, maxLines = 1) }
        }
        Text(
            "OK: oynat · oynayanda OK: tam ekran\nYeşil: favori · Kırmızı: seçenekler",
            color = Dtv.Muted,
            fontSize = 13.sp,
        )
    }
}
