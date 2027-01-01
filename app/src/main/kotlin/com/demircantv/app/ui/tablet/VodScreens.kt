package com.demircantv.app.ui.tablet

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
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Library

/** Screen 22 (first step): film grid. Tap plays full screen. */
@Composable
fun MoviesTab(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val progress by vm.watchProgress.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val chips = remember(lib) { groupChips(lib.movies.map { it.group }) }
    val shown = rememberShown(lib, query, group, typing = query.isNotEmpty()) {
        filterItems(lib.movies, query, groupChosen = group != null, inGroup = { it.group == group }, text = { it.searchText })
    }
    VodGrid(
        title = "Filmler",
        count = "${lib.movies.size} film",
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
            else -> "Bu grupta film yok."
        },
        modifier = modifier,
    ) { m ->
        Poster(m.title, m.year?.toString() ?: m.group, m.poster, progress[m.id]) { vm.playMovie(m) }
    }
}

/** Series grid; tap opens the series (screen 29). */
@Composable
fun SeriesTab(vm: MainViewModel, lib: Library, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val chips = remember(lib) { groupChips(lib.series.map { it.group }) }
    val shown = rememberShown(lib, query, group, typing = query.isNotEmpty()) {
        filterItems(lib.series, query, groupChosen = group != null, inGroup = { it.group == group }, text = { it.searchText })
    }
    VodGrid(
        title = "Diziler",
        count = "${lib.series.size} dizi",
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
            else -> "Bu grupta dizi yok."
        },
        modifier = modifier,
    ) { s ->
        // Xtream series get their episodes when opened: until then the group says more than "0 bölüm".
        val info = if (s.episodes.isEmpty()) s.group else "${s.seasons.size} sezon · ${s.episodes.size} bölüm"
        Poster(s.title, info, s.poster, null) { vm.openSeries(s) }
    }
}

private fun groupChips(groups: List<String>): List<ChipItem> {
    val counts = groups.groupingBy { it }.eachCount()
    val short = shortNames(counts.keys)
    return listOf(ChipItem(null, "Tümü", groups.size)) + counts.map { (g, n) -> ChipItem(g, short[g] ?: g, n) }
}

@Composable
private fun <T> VodGrid(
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
    cell: @Composable (T) -> Unit,
) {
    Column(modifier.fillMaxHeight().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Spacer(Modifier.width(12.dp))
            Text(count, color = Dtv.Muted, fontSize = 15.sp, modifier = Modifier.weight(1f))
            SearchField(query, onQuery, "Ara", Modifier.widthIn(min = 200.dp, max = 360.dp).weight(1f, fill = false))
        }
        ChipRow(chips, group, onGroup)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 16.dp + LocalBottomInset.current),
            modifier = Modifier.weight(1f),
        ) {
            items(shown.inGroup, key = key) { cell(it) }
            if (shown.elsewhere.isNotEmpty()) {
                item(key = "\u0000elsewhere", span = { GridItemSpan(maxLineSpan) }) { ElsewhereHeading(shown.elsewhere.size) }
                items(shown.elsewhere, key = key) { cell(it) }
            }
            if (shown.isEmpty) item(key = "\u0000empty", span = { GridItemSpan(maxLineSpan) }) { EmptyNote(empty) }
        }
    }
}

@Composable
private fun Poster(title: String, subtitle: String, image: String?, progress: WatchProgress?, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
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
            WatchMarks(progress, Modifier.align(Alignment.TopEnd), Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(6.dp))
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = Dtv.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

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
                    Text("Özet ve oyuncular 3. aşamada TMDB'den gelecek.", color = Dtv.Muted, fontSize = 14.sp)
                }
            }
            Text(
                "‹ Diziler",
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
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = LocalBottomInset.current),
                modifier = Modifier.weight(1f),
            ) {
                items(seasons[season].orEmpty(), key = { it.id }) { ep ->
                    val watch = progress[ep.id]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Dtv.Panel)
                            .clickable { vm.playEpisode(series, ep) }
                            .padding(horizontal = 14.dp),
                    ) {
                        Box(
                            Modifier.size(width = 92.dp, height = 52.dp).clip(RoundedCornerShape(8.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF1B6E8C), Color(0xFF0B0F12)))),
                            contentAlignment = Alignment.BottomStart,
                        ) {
                            Text("B${ep.number}", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, modifier = Modifier.padding(6.dp))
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
                        if (watch?.finished == true) {
                            Icon(painterResource(R.drawable.ic_check_circle), contentDescription = "İzlendi", tint = Dtv.Watched)
                        } else {
                            Icon(painterResource(R.drawable.ic_play), contentDescription = "Oynat", tint = Dtv.Accent)
                        }
                    }
                }
            }
        }
    }
}

private fun minutes(ms: Long): Long = ms / 60_000
