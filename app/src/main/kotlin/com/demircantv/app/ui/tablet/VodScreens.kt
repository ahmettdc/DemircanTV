package com.demircantv.app.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.demircantv.app.R
import com.demircantv.app.data.WatchProgress
import com.demircantv.app.ui.ContinueItem
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Library

/** Screen 22 (first step): film grid. Tap plays full screen. The ☆ on a poster makes it a favourite. */
@Composable
fun MoviesTab(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val progress by vm.watchProgress.collectAsStateWithLifecycle()
    val continueAll by vm.continueWatching.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val chips = remember(lib, favorites) { groupChips(lib.movies.map { it.group }, favorites = lib.movies.count { it.id in favorites }) }
    // Favourites change the grid only while "Favoriler" is chosen.
    val favoritesShown = favorites.takeIf { group == FAVORITES }
    val shown = rememberShown(lib, query, group, favoritesShown, typing = query.isNotEmpty()) {
        filterItems(lib.movies, query, groupChosen = group != null, inGroup = { inVodGroup(it.id, it.group, group, favorites) }, text = { it.searchText })
    }
    VodGrid(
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
        empty = when {
            query.isNotBlank() -> "“${query.trim()}” için film bulunamadı."
            lib.movies.isEmpty() -> "Bu listede film yok."
            group == FAVORITES -> "Henüz favori film yok. Bir filmin afişindeki yıldıza dokun."
            else -> "Bu grupta film yok."
        },
        hint = "Sona gelince kendiliğinden ✓ olur. Elle: afişteki ✓'ye dokun ya da afişe basılı tut. Yıldız favorilere ekler.",
        goOn = remember(continueAll) { continueAll.filter { it.movie != null } },
        undo = true,
        modifier = modifier,
    ) { m ->
        var menu by remember { mutableStateOf(false) }
        val watched = progress[m.id]?.finished == true
        val favorite = m.id in favorites
        Box {
            Poster(
                m.title,
                m.year?.toString() ?: m.group,
                m.poster,
                progress[m.id],
                onLongPress = { menu = true },
                longPressLabel = "İzlendi ve favori seçenekleri",
                onWatched = { vm.setWatched(m, !watched) },
                favorite = favorite,
                onFavorite = { vm.toggleFavorite(m.id) },
            ) { vm.playMovie(m) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Dtv.Panel) {
                WatchedMenuItem(watched) {
                    menu = false
                    vm.setWatched(m, !watched)
                }
                FavoriteMenuItem(favorite) {
                    menu = false
                    vm.toggleFavorite(m.id)
                }
            }
        }
    }
}

/** Series grid; tap opens the series (screen 29). The ☆ on a poster, or a long press, makes it a favourite. */
@Composable
fun SeriesTab(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val continueAll by vm.continueWatching.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val chips = remember(lib, favorites) { groupChips(lib.series.map { it.group }, favorites = lib.series.count { it.id in favorites }) }
    // Favourites change the grid only while "Favoriler" is chosen.
    val favoritesShown = favorites.takeIf { group == FAVORITES }
    val shown = rememberShown(lib, query, group, favoritesShown, typing = query.isNotEmpty()) {
        filterItems(lib.series, query, groupChosen = group != null, inGroup = { inVodGroup(it.id, it.group, group, favorites) }, text = { it.searchText })
    }
    VodGrid(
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
        empty = when {
            query.isNotBlank() -> "“${query.trim()}” için dizi bulunamadı."
            lib.series.isEmpty() -> "Bu listede dizi yok."
            group == FAVORITES -> "Henüz favori dizi yok. Bir dizinin afişindeki yıldıza dokun."
            else -> "Bu grupta dizi yok."
        },
        goOn = remember(continueAll) { continueAll.filter { it.series != null } },
        modifier = modifier,
    ) { s ->
        var menu by remember { mutableStateOf(false) }
        val favorite = s.id in favorites
        // Xtream series get their episodes when opened: until then the group says more than "0 bölüm".
        val info = if (s.episodes.isEmpty()) s.group else "${s.seasons.size} sezon · ${s.episodes.size} bölüm"
        Box {
            Poster(
                s.title,
                info,
                s.poster,
                null,
                onLongPress = { menu = true },
                longPressLabel = "Favori seçenekleri",
                favorite = favorite,
                onFavorite = { vm.toggleFavorite(s.id) },
            ) { vm.openSeries(s) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Dtv.Panel) {
                FavoriteMenuItem(favorite) {
                    menu = false
                    vm.toggleFavorite(s.id)
                }
            }
        }
    }
}

private const val FAVORITES = MainViewModel.FAVORITES_GROUP

/** In the chosen chip: all (null), the favourites, or one group of the list. */
internal fun inVodGroup(id: String, itemGroup: String, group: String?, favorites: Set<String>): Boolean = when (group) {
    null -> true
    FAVORITES -> id in favorites
    else -> itemGroup == group
}

/** "Tümü", then "Favoriler" when [favorites] is given (its count, empty too), then every group. */
internal fun groupChips(groups: List<String>, favorites: Int? = null): List<ChipItem> {
    val counts = groups.groupingBy { it }.eachCount()
    val short = shortNames(counts.keys)
    return listOfNotNull(
        ChipItem(null, "Tümü", groups.size),
        favorites?.let { ChipItem(FAVORITES, "Favoriler", it) },
    ) + counts.map { (g, n) -> ChipItem(g, short[g] ?: g, n) }
}

/** "2.345 film", or while a group or a search narrows it, "12 / 2.345 film". */
internal fun countText(total: Int, shown: Int, filtering: Boolean, word: String): String =
    if (filtering) "${trNumber(shown)} / ${trNumber(total)} $word" else "${trNumber(total)} $word"

@Composable
private fun <T> VodGrid(
    vm: MainViewModel,
    title: String,
    count: String,
    query: String,
    onQuery: (String) -> Unit,
    chips: List<ChipItem>,
    group: String?,
    onGroup: (String?) -> Unit,
    shown: Shown<T>,
    key: (T) -> String,
    empty: String,
    modifier: Modifier,
    /** A line on how the grid works, under the chips. */
    hint: String? = null,
    /** "İzlemeye devam et" for this tab, at the top while nothing narrows the grid. */
    goOn: List<ContinueItem> = emptyList(),
    /** Offers "Geri al" after a watched mark given or taken off here. */
    undo: Boolean = false,
    cell: @Composable (T) -> Unit,
) {
    Box(modifier.fillMaxHeight()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                Spacer(Modifier.width(12.dp))
                Text(count, color = Dtv.Muted, fontSize = 15.sp, modifier = Modifier.weight(1f))
                SearchField(query, onQuery, "Ara", Modifier.widthIn(min = 200.dp, max = 360.dp).weight(1f, fill = false))
            }
            ChipRow(chips, group, onGroup)
            hint?.let { Text(it, color = Dtv.Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(bottom = 16.dp + LocalBottomInset.current),
                modifier = Modifier.weight(1f),
            ) {
                if (goOn.isNotEmpty() && group == null && query.isBlank()) {
                    item(key = "\u0000continue", span = { GridItemSpan(maxLineSpan) }) {
                        ContinueRow(vm, goOn, Modifier.padding(bottom = 6.dp), gap = 10.dp, titleSize = 19.sp)
                    }
                }
                items(shown.inGroup, key = key) { cell(it) }
                if (shown.elsewhere.isNotEmpty()) {
                    item(key = "\u0000elsewhere", span = { GridItemSpan(maxLineSpan) }) { ElsewhereHeading(shown.elsewhere.size) }
                    items(shown.elsewhere, key = key) { cell(it) }
                }
                if (shown.isEmpty) item(key = "\u0000empty", span = { GridItemSpan(maxLineSpan) }) { EmptyNote(empty) }
            }
        }
        if (undo) WatchUndoHost(vm, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBottomInset.current))
    }
}

/**
 * [onWatched]: a ✓ in the corner marks it watched or takes the mark off (a long press does too,
 * through [onLongPress]'s menu). [onFavorite]: a ☆ in the other corner adds it to the favourites
 * or takes it off.
 */
@Composable
private fun Poster(
    title: String,
    subtitle: String,
    image: String?,
    progress: WatchProgress?,
    onLongPress: (() -> Unit)? = null,
    longPressLabel: String = "İzlendi işareti",
    onWatched: (() -> Unit)? = null,
    favorite: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongPress, onLongClickLabel = if (onLongPress != null) longPressLabel else null)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(colorFor(title), Color(0xFF0B0F12)))),
            contentAlignment = Alignment.BottomStart,
        ) {
            Text(
                title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                // Drawn under the picture in case there is none; the caption below is what is read out.
                modifier = Modifier.padding(10.dp).clearAndSetSemantics { },
            )
            if (image != null) {
                AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (onWatched == null) {
                WatchMarks(progress, Modifier.align(Alignment.TopEnd), Modifier.align(Alignment.BottomStart))
            } else {
                val done = progress?.finished == true
                WatchMarks(progress?.takeUnless { done }, Modifier, Modifier.align(Alignment.BottomStart))
                IconButton(onClick = onWatched, modifier = Modifier.align(Alignment.TopEnd).size(48.dp)) {
                    Icon(
                        painterResource(if (done) R.drawable.ic_check_circle else R.drawable.ic_check_circle_outline),
                        contentDescription = if (done) "$title: izlendi işaretini kaldır" else "$title: izlendi olarak işaretle",
                        tint = if (done) Dtv.Watched else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(30.dp).clip(CircleShape).background(Color(0xCC0B0F12)).padding(2.dp),
                    )
                }
            }
            if (onFavorite != null) {
                IconButton(onClick = onFavorite, modifier = Modifier.align(Alignment.TopStart).size(48.dp)) {
                    Icon(
                        painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline),
                        contentDescription = if (favorite) "$title: favorilerden çıkar" else "$title: favorilere ekle",
                        tint = if (favorite) Dtv.Accent else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(30.dp).clip(CircleShape).background(Color(0xCC0B0F12)).padding(4.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = Dtv.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "İzlendi olarak işaretlendi · Geri al" after a mark given or taken off by hand. */
@Composable
private fun WatchUndoHost(vm: MainViewModel, modifier: Modifier) {
    val host = remember { SnackbarHostState() }
    // Given here a moment ago (or in the player just before coming back), not long ago elsewhere.
    val undo = vm.watchUndo?.takeIf { System.currentTimeMillis() - it.at < UNDO_FRESH_MS }
    if (undo != null) {
        LaunchedEffect(undo) {
            val result = host.showSnackbar(undoText(undo), actionLabel = "Geri al", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) vm.undoWatched(undo) else vm.forgetWatchUndo(undo)
        }
        DisposableEffect(undo) { onDispose { vm.forgetWatchUndo(undo) } }
    }
    SnackbarHost(host, modifier.padding(16.dp)) { data ->
        Snackbar(data, containerColor = Dtv.PanelHigh, contentColor = Color.White, actionColor = Dtv.Accent)
    }
}

private const val UNDO_FRESH_MS = 30_000L

private fun undoText(undo: MainViewModel.WatchUndo): String = when {
    undo.marked && undo.count == 1 -> "İzlendi olarak işaretlendi"
    undo.marked -> "${undo.count} bölüm izlendi olarak işaretlendi"
    undo.count == 1 -> "İzlendi işareti kaldırıldı"
    else -> "${undo.count} bölümün işareti kaldırıldı"
}

/** "İzlendi olarak işaretle" or "İzlendi işaretini kaldır". */
@Composable
private fun WatchedMenuItem(watched: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(if (watched) "İzlendi işaretini kaldır" else "İzlendi olarak işaretle", color = Color.White, fontSize = 16.sp) },
    leadingIcon = {
        Icon(
            painterResource(if (watched) R.drawable.ic_check_circle_outline else R.drawable.ic_check_circle),
            contentDescription = null,
            tint = if (watched) Dtv.TextSoft else Dtv.Watched,
        )
    },
    onClick = onClick,
    modifier = Modifier.heightIn(min = 52.dp),
)

/** "Favorilere ekle" or "Favorilerden çıkar". */
@Composable
private fun FavoriteMenuItem(favorite: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(if (favorite) "Favorilerden çıkar" else "Favorilere ekle", color = Color.White, fontSize = 16.sp) },
    leadingIcon = {
        Icon(
            painterResource(if (favorite) R.drawable.ic_star_outline else R.drawable.ic_star),
            contentDescription = null,
            tint = if (favorite) Dtv.TextSoft else Dtv.Accent,
        )
    },
    onClick = onClick,
    modifier = Modifier.heightIn(min = 52.dp),
)

/** A ✓ for watched (at [modifier]), or a bar for how far it got (at [barAt]). */
@Composable
private fun WatchMarks(progress: WatchProgress?, modifier: Modifier, barAt: Modifier) {
    when {
        progress == null -> Unit
        progress.finished -> Icon(
            painterResource(R.drawable.ic_check_circle),
            contentDescription = "İzlendi",
            tint = Dtv.Watched,
            modifier = modifier.padding(6.dp).size(26.dp).clip(CircleShape).background(Color(0xCC0B0F12)),
        )
        progress.resumeAtMs > 0 -> Box(barAt.fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
            Box(Modifier.fillMaxWidth(progress.fraction).fillMaxHeight().background(Dtv.Accent))
        }
    }
}

private val WatchProgress.fraction: Float
    get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

/** Screen 29 (first step): seasons and episodes. */
@Composable
fun SeriesScreen(vm: MainViewModel, seriesId: String) {
    val library by vm.library.collectAsStateWithLifecycle()
    val progress by vm.watchProgress.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val series = library?.series?.firstOrNull { it.id == seriesId }
    if (series == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Dizi bulunamadı", color = Dtv.Muted) }
        return
    }
    val seasons = series.seasons
    // An Xtream series has no episodes until they arrive; the first season is picked then.
    var picked by rememberSaveable(seriesId) { mutableStateOf<Int?>(null) }
    val season = picked?.takeIf { it in seasons } ?: seasons.keys.firstOrNull() ?: 1
    // Upright the details sit above the episodes, which then get the whole width.
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
        val upright = maxWidth < 900.dp && maxWidth < maxHeight
        val header: @Composable () -> Unit = {
            val poster: @Composable () -> Unit = {
                Box(
                    Modifier.width(if (upright) 110.dp else 150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp))
                        .background(Brush.verticalGradient(listOf(colorFor(series.title), Color(0xFF0B0F12)))),
                ) {
                    if (series.poster != null) {
                        AsyncImage(model = series.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            val info: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(series.title, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (series.episodes.isEmpty()) series.group else "${seasons.size} sezon · ${series.episodes.size} bölüm · ${series.group}",
                        color = Dtv.Muted,
                        fontSize = 15.sp,
                    )
                    val favorite = series.id in favorites
                    OutlinedButton(onClick = { vm.toggleFavorite(series.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(
                            painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline),
                            contentDescription = null,
                            tint = Dtv.Accent,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (favorite) "Favorilerde" else "Favorilere ekle")
                    }
                }
            }
            Text(
                vm.seriesBackLabel,
                color = Dtv.TextSoft,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable { vm.back() }
                    .padding(horizontal = 4.dp, vertical = 12.dp),
            )
            if (upright) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    poster()
                    info()
                }
            } else {
                poster()
                info()
            }
        }
        val layout: @Composable (@Composable ColumnScope.() -> Unit) -> Unit = { episodes ->
            if (upright) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    header()
                    Spacer(Modifier.height(4.dp))
                    episodes()
                }
            } else {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { header() }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { episodes() }
                }
            }
        }
        layout {
            if (series.episodes.isEmpty()) {
                val loading = vm.episodesLoading == seriesId
                Column(
                    Modifier.fillMaxWidth().padding(top = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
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
                return@layout
            }
            ChipRow(
                items = seasons.keys.map { ChipItem(it.toString(), if (it == 0) "Özel" else "$it. Sezon") },
                selected = season.toString(),
                onSelect = { key -> key?.toIntOrNull()?.let { picked = it } },
                words = ChipWords.SEASONS,
            )
            val inSeason = seasons[season].orEmpty()
            val watchedCount = inSeason.count { progress[it.id]?.finished == true }
            val allWatched = inSeason.isNotEmpty() && watchedCount == inSeason.size
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${inSeason.size} bölümden $watchedCount izlendi", color = Dtv.Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.setWatched(series, inSeason, !allWatched) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(
                        painterResource(if (allWatched) R.drawable.ic_check_circle_outline else R.drawable.ic_check_circle),
                        contentDescription = null,
                        tint = if (allWatched) Dtv.TextSoft else Dtv.Watched,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (allWatched) "Sezonun işaretlerini kaldır" else "Sezonu izlendi olarak işaretle", color = Dtv.TextSoft)
                }
            }
            Text("Sona gelince kendiliğinden ✓ olur. Elle: ✓'ye dokun ya da bölüme basılı tut.", color = Dtv.Muted, fontSize = 14.sp)
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = LocalBottomInset.current),
                modifier = Modifier.weight(1f),
            ) {
                items(inSeason, key = { it.id }) { ep ->
                    val watch = progress[ep.id]
                    val watched = watch?.finished == true
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 68.dp) // grows with a larger font size instead of cutting the title
                                .clip(RoundedCornerShape(14.dp))
                                .background(Dtv.Panel)
                                .combinedClickable(onClickLabel = "Oynat", onLongClickLabel = "İzlendi seçenekleri", onLongClick = { menu = true }) { vm.playEpisode(series, ep) }
                                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            Box(
                                Modifier.size(width = 92.dp, height = 52.dp).clip(RoundedCornerShape(8.dp))
                                    .background(Brush.linearGradient(listOf(Color(0xFF1B6E8C), Color(0xFF0B0F12)))),
                                contentAlignment = Alignment.BottomStart,
                            ) {
                                Text("B${ep.number}", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, modifier = Modifier.padding(6.dp))
                                Icon(
                                    painterResource(R.drawable.ic_play),
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.align(Alignment.Center).size(24.dp),
                                )
                                if (watch != null && !watch.finished) WatchMarks(watch, Modifier, Modifier.align(Alignment.BottomStart))
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "B${ep.number} · ${ep.title}",
                                    color = if (watch?.finished == true) Dtv.TextSoft else Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                when {
                                    watch == null -> Unit
                                    watch.finished -> Text("İzlendi", color = Dtv.Watched, fontSize = 14.sp)
                                    watch.resumeAtMs > 0 -> Text(
                                        "Kaldığın yer: ${minutes(watch.positionMs)} / ${minutes(watch.durationMs)} dk",
                                        color = Dtv.Muted,
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                            // One touch marks it watched, or takes the mark off.
                            IconButton(onClick = { vm.setWatched(series, listOf(ep), !watched) }, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    painterResource(if (watched) R.drawable.ic_check_circle else R.drawable.ic_check_circle_outline),
                                    contentDescription = if (watched) "B${ep.number}: izlendi işaretini kaldır" else "B${ep.number}: izlendi olarak işaretle",
                                    tint = if (watched) Dtv.Watched else Dtv.Muted,
                                )
                            }
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Dtv.Panel) {
                            WatchedMenuItem(watched) {
                                menu = false
                                vm.setWatched(series, listOf(ep), !watched)
                            }
                            val upTo = series.episodes.indexOfFirst { it.id == ep.id }
                            if (upTo > 0) {
                                DropdownMenuItem(
                                    text = { Text("Buraya kadar hepsini izlendi olarak işaretle", color = Color.White, fontSize = 16.sp) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = Dtv.Watched) },
                                    onClick = {
                                        menu = false
                                        vm.setWatched(series, series.episodes.take(upTo + 1), true)
                                    },
                                    modifier = Modifier.heightIn(min = 52.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        WatchUndoHost(vm, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBottomInset.current))
    }
}

private fun minutes(ms: Long): Long = ms / 60_000
