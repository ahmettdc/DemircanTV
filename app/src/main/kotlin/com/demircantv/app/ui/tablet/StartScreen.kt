package com.demircantv.app.ui.tablet

import androidx.annotation.DrawableRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import coil3.compose.AsyncImage
import com.demircantv.app.ui.ContinueItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.data.Updater
import com.demircantv.app.ui.HomeTab
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit

/** Where a fresh start begins: Canlı TV, Filmler or Diziler. */
@Composable
fun StartScreen(vm: MainViewModel) {
    val library by vm.library.collectAsStateWithLifecycle()
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val update by vm.updater.state.collectAsStateWithLifecycle()
    val stats = library?.stats
    val continueItems by vm.continueWatching.collectAsStateWithLifecycle()
    val recentIds by vm.recentChannels.collectAsStateWithLifecycle()
    val recent = remember(library, recentIds) { library?.let { vm.recentChannelsOf(it, recentIds).take(RECENT_SHOWN) }.orEmpty() }
    val rows = continueItems.isNotEmpty() || recent.isNotEmpty()
    fun count(n: Int?, word: String) = n?.let { "${trNumber(it)} $word" } ?: ""

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = maxWidth > maxHeight && maxWidth >= 720.dp
        // With room and nothing to go on with, the cards sit in the middle of the screen; otherwise the page scrolls.
        // 520 dp: the TV is 540 dp high (960 × 540 dp at 1080p).
        val roomy = wide && maxHeight >= 520.dp && !rows
        // Centred on a screen under 640 dp high (the TV), tall cards would push the rest off it.
        val tall = if (maxHeight >= 640.dp) 300.dp else 220.dp
        Column(
            Modifier.fillMaxSize().then(if (roomy) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildAnnotatedString {
                        append("Demircan")
                        withStyle(SpanStyle(color = Dtv.Accent)) { append("TV") }
                    },
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { vm.chooseStart(HomeTab.SETTINGS) }, modifier = Modifier.size(56.dp)) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Ayarlar", tint = Dtv.TextSoft)
                    }
                    if (update is Updater.State.Ready) {
                        Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(10.dp).clip(CircleShape).background(Dtv.Accent))
                    }
                }
            }
            if (roomy) Spacer(Modifier.weight(1f)) else if (wide) Spacer(Modifier.height(8.dp))
            Text("Ne izleyelim?", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            val cards: List<@Composable (Modifier) -> Unit> = listOf(
                { m -> StartCard(R.drawable.ic_tv, "Canlı TV", count(stats?.channels, "kanal"), m) { vm.chooseStart(HomeTab.LIVE) } },
                { m -> StartCard(R.drawable.ic_movie, "Filmler", count(stats?.movies, "film"), m) { vm.chooseStart(HomeTab.MOVIES) } },
                { m -> StartCard(R.drawable.ic_series, "Diziler", count(stats?.series, "dizi"), m) { vm.chooseStart(HomeTab.SERIES) } },
            )
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    cards.forEach { it(Modifier.weight(1f).heightIn(min = if (roomy) tall else 190.dp)) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(max = 640.dp)) {
                    cards.forEach { it(Modifier.fillMaxWidth().heightIn(min = 120.dp)) }
                }
            }
            if (continueItems.isNotEmpty()) ContinueRow(vm, continueItems)
            if (recent.isNotEmpty()) {
                RowTitle("Son izlenen kanallar")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(recent, key = { it.id }) { ch ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .width(220.dp)
                                .heightIn(min = 64.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Dtv.Panel)
                                .clickable(role = Role.Button) { vm.playFromStart(ch) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            ChannelLogo(ch.name, ch.logo, size = 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(ch.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (roomy) Spacer(Modifier.weight(1.4f))
            playlist?.let {
                Text("Liste: ${it.name}", color = Dtv.Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(LocalBottomInset.current))
        }
    }
}

private const val RECENT_SHOWN = 12

/**
 * "İzlemeye devam et": a card per film or episode. A card leaves the row by a long press or by its
 * ✕, after a question. Also at the top of Filmler and Diziler, for when the app opens straight on Canlı TV.
 */
@Composable
internal fun ContinueRow(vm: MainViewModel, items: List<ContinueItem>, modifier: Modifier = Modifier, gap: Dp = 20.dp, titleSize: TextUnit = 22.sp) {
    var dismissing by remember { mutableStateOf<ContinueItem?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        RowTitle("İzlemeye devam et", titleSize)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(items, key = { it.key }) { item ->
                ContinueCard(item, onOpen = { vm.openContinue(item) }, onRemove = { dismissing = item })
            }
        }
    }
    dismissing?.let { item ->
        AlertDialog(
            onDismissRequest = { dismissing = null },
            containerColor = Dtv.Panel,
            title = { Text("“${item.title}” satırdan kaldırılsın mı?", color = Color.White, fontWeight = FontWeight.ExtraBold) },
            text = { Text("Kaldığın yer saklanır; yeniden izleyince satıra döner.", color = Dtv.TextSoft) },
            confirmButton = {
                TextButton(onClick = { vm.dismissContinue(item); dismissing = null }) { Text("Kaldır", color = Dtv.AccentText) }
            },
            dismissButton = { TextButton(onClick = { dismissing = null }) { Text("Vazgeç", color = Dtv.TextSoft) } },
        )
    }
}

@Composable
private fun RowTitle(text: String, size: TextUnit = 22.sp) {
    Text(text, color = Color.White, fontSize = size, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp))
}

/** A film or episode to go on with: its poster, what is left, a bar for how far it got, and ✕. */
@Composable
private fun ContinueCard(item: ContinueItem, onOpen: () -> Unit, onRemove: () -> Unit) {
    Box(Modifier.width(330.dp).height(132.dp)) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
                .background(Dtv.Panel)
                .combinedClickable(role = Role.Button, onClickLabel = "Devam et", onLongClickLabel = "Satırdan kaldır", onLongClick = onRemove, onClick = onOpen),
        ) {
            Box(
                Modifier.width(88.dp).fillMaxHeight().background(Brush.verticalGradient(listOf(colorFor(item.title), Color(0xFF0B0F12)))),
                contentAlignment = Alignment.BottomStart,
            ) {
                Text(
                    initials(item.title),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    modifier = Modifier.padding(10.dp).clearAndSetSemantics { },
                )
                item.poster?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Room on the right for the ✕.
                Text(item.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 30.dp))
                Text(item.subtitle, color = Dtv.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                item.fraction?.let { f ->
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x33FFFFFF))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Dtv.Accent))
                    }
                } ?: Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = Dtv.Accent, modifier = Modifier.size(18.dp))
                    Text("Başlat", color = Dtv.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        // The same as a long press, for whoever does not know it (and for the TV remote).
        IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).size(48.dp)) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "“${item.title}” satırdan kaldır", tint = Dtv.Muted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun StartCard(@DrawableRes icon: Int, title: String, count: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Dtv.Panel)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(Dtv.AccentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = Dtv.Accent, modifier = Modifier.size(38.dp))
        }
        Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        if (count.isNotEmpty()) Text(count, color = Dtv.TextSoft, fontSize = 17.sp)
    }
}
