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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.demircantv.app.R
import com.demircantv.app.ui.ContinueItem
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.tablet.ChipItem
import com.demircantv.app.ui.tablet.SearchField
import com.demircantv.app.ui.tablet.Shown
import com.demircantv.app.ui.tablet.colorFor
import com.demircantv.app.ui.tablet.countText
import com.demircantv.app.ui.tablet.filterItems
import com.demircantv.app.ui.tablet.groupChips
import com.demircantv.app.ui.tablet.inVodGroup
import com.demircantv.app.ui.tablet.rememberShown
import com.demircantv.app.ui.tablet.trNumber
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Library

/** Filmler with a remote: OK plays, green adds to the favourites, red (or a long OK) opens the choices. */
@Composable
fun TvMoviesScreen(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val progress by vm.watchProgress.collectAsStateWithLifecycle()
    val continueAll by vm.continueWatching.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<String?>(null) }
    val chips = remember(lib, favorites) { groupChips(lib.movies.map { it.group }, favorites = lib.movies.count { it.id in favorites }) }
    val favoritesShown = favorites.takeIf { group == MainViewModel.FAVORITES_GROUP }
    val shown = rememberShown(lib, query, group, favoritesShown, typing = query.isNotEmpty()) {
        filterItems(lib.movies, query, groupChosen = group != null, inGroup = { inVodGroup(it.id, it.group, group, favorites) }, text = { it.searchText })
    }
    TvVodScreen(
        vm = vm,
        title = "Filmler",
        count = countText(lib.movies.size, shown.inGroup.size, filtering = group != null || query.isNotBlank(), "film"),
        query = query,
        onQuery = { query = it },
        chips = chips,
        group = group,
        onGroup = { group = it },
        shown = shown,
        key = { it.id },
        empty = if (group == MainViewModel.FAVORITES_GROUP) "Henüz favori film yok. Bir filmde Yeşil tuşa bas." else "Burada film yok.",
        goOn = remember(continueAll) { continueAll.filter { it.movie != null } },
        modifier = modifier,
    ) { m ->
        val p = progress[m.id]
        TvPoster(
            title = m.title,
            subtitle = m.year?.toString() ?: m.group,
            image = m.poster,
            fraction = p?.takeIf { !it.finished && it.durationMs > 0 }?.let { it.positionMs.toFloat() / it.durationMs },
            watched = p?.finished == true,
            favorite = m.id in favorites,
            onOpen = { vm.playMovie(m) },
            onFavorite = { vm.toggleFavorite(m.id) },
            onChoices = { choices = m.id },
        )
    }
    choices?.let { id ->
        val movie = lib.movies.firstOrNull { it.id == id }
        if (movie == null) {
            choices = null
        } else {
            val watched = progress[id]?.finished == true
            ChoicesDialog(
                title = movie.title,
                items = listOf(
                    (if (watched) "İzlendi işaretini kaldır" else "İzlendi olarak işaretle") to { vm.setWatched(movie, !watched) },
                    (if (id in favorites) "Favorilerden çıkar" else "Favorilere ekle") to { vm.toggleFavorite(id) },
                ),
                onDismiss = { choices = null },
            )
        }
    }
}

/** Diziler with a remote: OK opens the series, green adds it to the favourites. */
@Composable
fun TvSeriesScreen(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val continueAll by vm.continueWatching.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<String?>(null) }
    val chips = remember(lib, favorites) { groupChips(lib.series.map { it.group }, favorites = lib.series.count { it.id in favorites }) }
    val favoritesShown = favorites.takeIf { group == MainViewModel.FAVORITES_GROUP }
    val shown = rememberShown(lib, query, group, favoritesShown, typing = query.isNotEmpty()) {
        filterItems(lib.series, query, groupChosen = group != null, inGroup = { inVodGroup(it.id, it.group, group, favorites) }, text = { it.searchText })
    }
    TvVodScreen(
        vm = vm,
        title = "Diziler",
        count = countText(lib.series.size, shown.inGroup.size, filtering = group != null || query.isNotBlank(), "dizi"),
        query = query,
        onQuery = { query = it },
        chips = chips,
        group = group,
        onGroup = { group = it },
        shown = shown,
        key = { it.id },
        empty = if (group == MainViewModel.FAVORITES_GROUP) "Henüz favori dizi yok. Bir dizide Yeşil tuşa bas." else "Burada dizi yok.",
        goOn = remember(continueAll) { continueAll.filter { it.series != null } },
        modifier = modifier,
    ) { s ->
        TvPoster(
            title = s.title,
            subtitle = if (s.episodes.isEmpty()) s.group else "${s.seasons.size} sezon · ${s.episodes.size} bölüm",
            image = s.poster,
            fraction = null,
            watched = false,
            favorite = s.id in favorites,
            onOpen = { vm.openSeries(s) },
            onFavorite = { vm.toggleFavorite(s.id) },
            onChoices = { choices = s.id },
        )
    }
    choices?.let { id ->
        val series = lib.series.firstOrNull { it.id == id }
        if (series == null) {
            choices = null
        } else {
            ChoicesDialog(
                title = series.title,
                items = listOf((if (id in favorites) "Favorilerden çıkar" else "Favorilere ekle") to { vm.toggleFavorite(id) }),
                onDismiss = { choices = null },
            )
        }
    }
}

/** Groups on the left; the title, the search and the posters on the right, "İzlemeye devam et" first. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun <T> TvVodScreen(
    vm: MainViewModel,
    title: String,
    count: String,
    query: String,
    onQuery: (String) -> Unit,
    chips: List<ChipItem>,
    group: String?,
    onGroup: (String?) -> Unit,
    shown: Shown<T>,
    key: (T) -> Any,
    empty: String,
    goOn: List<ContinueItem>,
    modifier: Modifier,
    item: @Composable (T) -> Unit,
) {
    var dismiss by remember { mutableStateOf<ContinueItem?>(null) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        LazyColumn(Modifier.width(220.dp).fillMaxHeight().focusRestorer(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(chips, key = { it.key ?: "\u0000all" }) { chip ->
                DenseListItem(
                    selected = chip.key == group,
                    onClick = { onGroup(chip.key) },
                    headlineContent = { Text(chip.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = chip.count?.let { n -> { Text(trNumber(n), fontSize = 12.sp) } },
                )
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text(count, color = Dtv.Muted, fontSize = 15.sp, modifier = Modifier.weight(1f))
                SearchField(query, onQuery, "Ara", Modifier.width(320.dp))
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(130.dp),
                modifier = Modifier.weight(1f).focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 8.dp, bottom = 24.dp, start = 8.dp, end = 8.dp),
            ) {
                if (goOn.isNotEmpty() && group == null && query.isBlank()) {
                    item(key = "\u0000goOn", span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("İzlemeye devam et", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            LazyRow(Modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                items(goOn, key = { it.key }) { c ->
                                    Box(Modifier.width(130.dp)) {
                                        TvPoster(
                                            title = c.title,
                                            subtitle = c.subtitle,
                                            image = c.poster,
                                            fraction = c.fraction,
                                            watched = false,
                                            favorite = false,
                                            onOpen = { vm.openContinue(c) },
                                            onFavorite = null,
                                            onChoices = { dismiss = c },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                items(shown.all, key = key) { item(it) }
                if (shown.isEmpty) {
                    item(key = "\u0000empty", span = { GridItemSpan(maxLineSpan) }) {
                        Text(if (query.isNotBlank()) "“${query.trim()}” için bir şey bulunamadı." else empty, color = Dtv.Muted, modifier = Modifier.padding(24.dp))
                    }
                }
            }
        }
    }
    dismiss?.let { c ->
        ChoicesDialog(
            title = c.title,
            items = listOf("İzlemeye devam et'ten kaldır" to { vm.dismissContinue(c) }),
            onDismiss = { dismiss = null },
        )
    }
}

/** A poster that grows in focus; the title and a line under it. */
@Composable
private fun TvPoster(
    title: String,
    subtitle: String,
    image: String?,
    fraction: Float?,
    watched: Boolean,
    favorite: Boolean,
    onOpen: () -> Unit,
    onFavorite: (() -> Unit)?,
    onChoices: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Card(
            onClick = onOpen,
            onLongClick = onChoices,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).okPress(onClick = onOpen, onHold = onChoices).onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                val green = code == KeyEvent.KEYCODE_PROG_GREEN && onFavorite != null
                val red = code == KeyEvent.KEYCODE_PROG_RED
                if ((green || red) && e.type == KeyEventType.KeyUp) if (green) onFavorite?.invoke() else onChoices()
                green || red
            },
            shape = CardDefaults.shape(RoundedCornerShape(12.dp)),
            scale = CardDefaults.scale(focusedScale = 1.08f),
        ) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(colorFor(title), Color(0xFF10161B))))) {
                Text(
                    title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 3,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                )
                if (image != null) AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Row(Modifier.align(Alignment.TopStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (favorite) Badge(R.drawable.ic_star, "Favori", Dtv.Accent)
                    if (watched) Badge(R.drawable.ic_check_circle, "İzlendi", Dtv.Watched)
                }
                fraction?.let { f ->
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
                        Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().background(Dtv.Accent))
                    }
                }
            }
        }
        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = Dtv.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Badge(icon: Int, label: String, tint: Color) {
    Icon(
        painterResource(icon),
        contentDescription = label,
        tint = tint,
        modifier = Modifier.size(26.dp).clip(CircleShape).background(Color(0xCC0B0F12)).padding(4.dp),
    )
}

/** What red or a long OK offers: a short list of buttons, OK picks one, Back closes. */
@Composable
internal fun ChoicesDialog(title: String, items: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dtv.Panel,
        title = { androidx.compose.material3.Text(title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                items.forEach { (label, action) ->
                    TextButton(onClick = {
                        action()
                        onDismiss()
                    }, modifier = Modifier.fillMaxWidth()) { androidx.compose.material3.Text(label, fontSize = 17.sp) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { androidx.compose.material3.Text("Kapat") } },
    )
}
