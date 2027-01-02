package com.demircantv.app.ui.tv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.demircantv.app.R
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.tablet.colorFor
import com.demircantv.app.ui.theme.Dtv

/**
 * A series with a remote: the poster and the buttons on the left (go on where it was, favourite,
 * the season watched), the seasons and their episodes on the right. OK plays an episode; red or a
 * long OK marks it (or every one up to it) watched. Back goes where it was opened from.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvSeriesPage(vm: MainViewModel, seriesId: String) {
    val library by vm.library.collectAsStateWithLifecycle()
    val progress by vm.watchProgress.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val series = library?.series?.firstOrNull { it.id == seriesId }
    var choices by remember { mutableStateOf<String?>(null) }
    val start = remember { FocusRequester() }
    TvTheme {
        Box(Modifier.fillMaxSize().background(Dtv.Ground).padding(horizontal = TV_SIDE, vertical = TV_TOP)) {
            if (series == null) {
                Text("Dizi bulunamadı", color = Dtv.Muted, modifier = Modifier.align(Alignment.Center))
                return@Box
            }
            val seasons = series.seasons
            var picked by rememberSaveable(seriesId) { mutableStateOf<Int?>(null) }
            val season = picked?.takeIf { it in seasons } ?: seasons.keys.firstOrNull() ?: 1
            // Where to go on: the first episode not finished, in order; all seen, from the start.
            val next = series.episodes.firstOrNull { progress[it.id]?.finished != true }
            val nextWatch = next?.let { progress[it.id] }
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(Modifier.width(260.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.width(150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp))
                            .background(Brush.verticalGradient(listOf(colorFor(series.title), Color(0xFF0B0F12)))),
                    ) {
                        if (series.poster != null) AsyncImage(model = series.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Text(series.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (series.episodes.isEmpty()) series.group else "${seasons.size} sezon · ${series.episodes.size} bölüm",
                        color = Dtv.Muted,
                        fontSize = 14.sp,
                    )
                    if (series.episodes.isNotEmpty()) {
                        val first = next ?: series.episodes.first()
                        Button(onClick = { vm.playEpisode(series, first) }, modifier = Modifier.fillMaxWidth().focusRequester(start)) {
                            Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    next == null -> "Baştan izle"
                                    nextWatch != null && nextWatch.resumeAtMs > 0 -> "S${first.season} B${first.number} devam et"
                                    else -> "S${first.season} B${first.number} izle"
                                },
                                maxLines = 1,
                            )
                        }
                    }
                    val favorite = series.id in favorites
                    OutlinedButton(onClick = { vm.toggleFavorite(series.id) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline), contentDescription = null, tint = Dtv.Accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (favorite) "Favorilerde" else "Favorilere ekle", maxLines = 1)
                    }
                }

                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (series.episodes.isEmpty()) {
                        val loading = vm.episodesLoading == seriesId
                        Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            when {
                                loading -> {
                                    CircularProgressIndicator(color = Dtv.Accent)
                                    Text("Bölümler yükleniyor", color = Dtv.TextSoft, fontSize = 17.sp)
                                }
                                series.xtreamId != null -> {
                                    Text(vm.episodesError ?: "Bu dizide bölüm yok.", color = Dtv.TextSoft, fontSize = 17.sp)
                                    OutlinedButton(onClick = { vm.loadEpisodes(seriesId) }) { Text("Yeniden dene") }
                                }
                                else -> Text("Bu dizide bölüm yok.", color = Dtv.TextSoft, fontSize = 17.sp)
                            }
                        }
                        return@Column
                    }
                    LazyRow(Modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons.keys.toList(), key = { it }) { s ->
                            val label = if (s == 0) "Özel" else "$s. Sezon"
                            // The season shown is filled; the others are outlined.
                            if (s == season) Button(onClick = { picked = s }) { Text(label) } else OutlinedButton(onClick = { picked = s }) { Text(label) }
                        }
                    }
                    val inSeason = seasons[season].orEmpty()
                    val watchedCount = inSeason.count { progress[it.id]?.finished == true }
                    val allWatched = inSeason.isNotEmpty() && watchedCount == inSeason.size
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${inSeason.size} bölümden $watchedCount izlendi · Kırmızı: izlendi seçenekleri", color = Dtv.Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { vm.setWatched(series, inSeason, !allWatched) }) {
                            Text(if (allWatched) "Sezonun işaretlerini kaldır" else "Sezonu izlendi işaretle", fontSize = 13.sp, maxLines = 1)
                        }
                    }
                    LazyColumn(Modifier.weight(1f).focusRestorer(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(inSeason, key = { it.id }) { ep ->
                            val watch = progress[ep.id]
                            val watched = watch?.finished == true
                            ListItem(
                                selected = false,
                                onClick = { vm.playEpisode(series, ep) },
                                onLongClick = { choices = ep.id },
                                modifier = Modifier.okPress(onClick = { vm.playEpisode(series, ep) }, onHold = { choices = ep.id }).onPreviewKeyEvent { e ->
                                    val red = e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_PROG_RED
                                    if (red && e.type == KeyEventType.KeyUp) choices = ep.id
                                    red
                                },
                                leadingContent = {
                                    Box(
                                        Modifier.size(width = 84.dp, height = 48.dp).clip(RoundedCornerShape(8.dp))
                                            .background(Brush.linearGradient(listOf(Color(0xFF1B6E8C), Color(0xFF0B0F12)))),
                                        contentAlignment = Alignment.BottomStart,
                                    ) {
                                        Text("B${ep.number}", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, modifier = Modifier.padding(6.dp))
                                        if (watch != null && !watched && watch.durationMs > 0) {
                                            Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x66000000))) {
                                                Box(Modifier.fillMaxWidth((watch.positionMs.toFloat() / watch.durationMs).coerceIn(0f, 1f)).fillMaxHeight().background(Dtv.Accent))
                                            }
                                        }
                                    }
                                },
                                headlineContent = { Text("B${ep.number} · ${ep.title}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                                supportingContent = when {
                                    watched -> ({ Text("İzlendi") })
                                    watch != null && watch.resumeAtMs > 0 -> ({ Text("Kaldığın yer: ${watch.positionMs / 60_000} / ${watch.durationMs / 60_000} dk") })
                                    else -> null
                                },
                                trailingContent = if (watched) ({ Icon(painterResource(R.drawable.ic_check_circle), contentDescription = "İzlendi", tint = Dtv.Watched) }) else null,
                            )
                        }
                    }
                }
            }
            // With a remote the page starts on "go on".
            LaunchedEffect(seriesId, series.episodes.isNotEmpty()) {
                if (series.episodes.isNotEmpty()) runCatching { start.requestFocus() }
            }
        }
        choices?.let { id ->
            val ep = series?.episodes?.firstOrNull { it.id == id }
            if (series == null || ep == null) {
                choices = null
            } else {
                val watched = progress[id]?.finished == true
                val upTo = series.episodes.indexOfFirst { it.id == id }
                ChoicesDialog(
                    title = "S${ep.season} B${ep.number} · ${ep.title}",
                    items = listOfNotNull(
                        (if (watched) "İzlendi işaretini kaldır" else "İzlendi olarak işaretle") to { vm.setWatched(series, listOf(ep), !watched) },
                        if (upTo > 0) "Buraya kadar hepsini izlendi işaretle" to { vm.setWatched(series, series.episodes.take(upTo + 1), true) } else null,
                    ),
                    onDismiss = { choices = null },
                )
            }
        }
    }
}
