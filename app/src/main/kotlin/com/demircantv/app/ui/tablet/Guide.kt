package com.demircantv.app.ui.tablet

import com.demircantv.app.data.ReminderAlarms
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.data.EpgOrigin
import com.demircantv.app.data.EpgRepository
import com.demircantv.app.ui.HomeTab
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.SettingsSection
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.epg.Guide
import com.demircantv.core.epg.Programme
import com.demircantv.core.library.Library
import com.demircantv.core.merge.Channel
import com.demircantv.core.util.Redact
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

// ---------------------------------------------------------------- shared bits

/** The clock, moving on every [stepMs] (on the step, so every row changes at once). */
@Composable
internal fun rememberNow(stepMs: Long = 30_000): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(stepMs) {
        while (true) {
            delay(stepMs - System.currentTimeMillis() % stepMs)
            now = System.currentTimeMillis()
        }
    }
    return now
}

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val DAY = DateTimeFormatter.ofPattern("d MMMM EEEE", Locale.forLanguageTag("tr"))

internal fun hm(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HM)

internal fun span(p: Programme): String = "${hm(p.start)}–${hm(p.stop)}"

/** "Bugün", "Yarın", "Dün", else the date. */
internal fun dayName(ms: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    return when (ChronoUnit.DAYS.between(LocalDate.now(zone), day)) {
        0L -> "Bugün"
        1L -> "Yarın"
        -1L -> "Dün"
        else -> day.format(DAY)
    }
}

/** A thin bar: how far the programme on air has got. */
@Composable
internal fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x33FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Dtv.Accent))
    }
}

/** Under the small player: what is on now and what comes next; a tap opens the details. */
@Composable
internal fun NowNext(vm: MainViewModel, channel: Channel?, modifier: Modifier = Modifier) {
    val guide by vm.guide.collectAsStateWithLifecycle()
    val now = rememberNow()
    channel ?: return
    val on = guide.now(channel.id, now)
    val next = guide.next(channel.id, now)
    val first = on ?: next ?: return
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Dtv.Panel)
            .clickable(onClickLabel = "Program ayrıntısı") { vm.programmeInfo = MainViewModel.ProgrammeInfo(channel, first) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        on?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Şimdi", color = Dtv.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(it.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(span(it), color = Dtv.Muted, fontSize = 14.sp, maxLines = 1)
            }
            ProgressLine(it.progress(now), Modifier.fillMaxWidth())
        }
        next?.let {
            Text("Sonra ${hm(it.start)} · ${it.title}", color = Dtv.TextSoft, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A programme's details, from the guide or the "now" line. */
@Composable
internal fun ProgrammeDialog(vm: MainViewModel) {
    val info = vm.programmeInfo ?: return
    val now = rememberNow()
    val p = info.programme
    val close = { vm.programmeInfo = null }
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val reminded = reminders.any { it.channelId == info.channel.id && it.start == p.start }
    val rewatch = vm.canRewatch(info.channel, p, now)
    val context = LocalContext.current
    var noPermission by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        noPermission = !granted
        vm.toggleReminder(info.channel, p)
    }
    val remind = {
        val needsAsking = !reminded && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsking) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.toggleReminder(info.channel, p)
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = Dtv.Panel,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(p.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("${info.channel.name} · ${dayName(p.start)} ${span(p)}", color = Dtv.TextSoft, fontSize = 15.sp)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    p.isOn(now) -> {
                        ProgressLine(p.progress(now), Modifier.fillMaxWidth())
                        Text("Yayında · ${((p.stop - now) / 60_000).coerceAtLeast(1)} dk kaldı", color = Dtv.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    p.stop <= now -> Text(
                        if (rewatch) "Bu yayın bitti; kanalın arşivinden izleyebilirsin." else "Bu yayın bitti. Bu kanal geçmiş yayınları sunmuyor.",
                        color = Dtv.Muted,
                        fontSize = 14.sp,
                    )
                    else -> Text("${((p.start - now) / 60_000).let { if (it >= 90) "${it / 60} sa ${it % 60} dk" else "$it dk" }} sonra başlıyor", color = Dtv.Muted, fontSize = 14.sp)
                }
                if (reminded) Text("Başlamadan ${ReminderAlarms.LEAD_MS / 60_000} dakika önce bildirim gelecek.", color = Dtv.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (noPermission) Text("Bildirim izni verilmedi: hatırlatma bildirimi görünmez. İzni Android ayarlarından açabilirsin.", color = Dtv.AccentText, fontSize = 14.sp)
                p.subtitle?.let { Text(it, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                p.category?.let { Text(it, color = Dtv.Muted, fontSize = 14.sp) }
                Text(p.description ?: "Açıklama yok.", color = Dtv.TextSoft, fontSize = 15.sp)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (p.start > now) {
                    TextButton(onClick = remind) {
                        Icon(painterResource(R.drawable.ic_bell), contentDescription = null, tint = if (reminded) Dtv.Accent else Dtv.TextSoft, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (reminded) "Hatırlatmayı kaldır" else "Hatırlat", color = Dtv.TextSoft)
                    }
                }
                if (rewatch && p.start < now) {
                    TextButton(onClick = {
                        close()
                        vm.playArchive(info.channel, p)
                    }) { Text(if (p.stop <= now) "Geçmişten izle" else "Baştan izle", color = Dtv.AccentText, fontWeight = FontWeight.ExtraBold) }
                }
                if (p.stop > now) {
                    TextButton(onClick = {
                        close()
                        vm.playChannel(info.channel, fullscreen = true)
                    }) { Text(if (p.isOn(now)) "Canlı izle" else "Kanalı aç", color = Dtv.AccentText, fontWeight = FontWeight.ExtraBold) }
                }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Kapat", color = Dtv.TextSoft) } },
    )
}

// ---------------------------------------------------------------- the guide tab

internal const val WITH_GUIDE = "\u0000epg"
private val CHANNEL_COLUMN = 176.dp
private val ROW_HEIGHT = 64.dp
private val MINUTE = 4.dp
private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS

/** Channels down, time across: a day back, two days ahead. Drag sideways to move in time. */
@Composable
internal fun GuideTab(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val guide by vm.guide.collectAsStateWithLifecycle()
    val prefs by vm.epgPrefs.collectAsStateWithLifecycle()
    val state by vm.epgState.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val parental by vm.parental.collectAsStateWithLifecycle()
    val hidden = vm.hiddenCategories(parental)
    val custom = cats?.custom.orEmpty().filterNot { it in hidden }
    var group by rememberSaveable { mutableStateOf<String?>(WITH_GUIDE) }
    val chips = remember(lib, favorites, custom, guide) {
        listOf(ChipItem(WITH_GUIDE, "Rehberi olanlar", lib.channels.count { guide.has(it.id) })) + liveChips(lib, favorites, custom)
    }
    val channels = remember(lib, group, favorites, guide) {
        if (group == WITH_GUIDE) lib.channels.filter { guide.has(it.id) } else lib.channels.filter { inLiveGroup(it, group, favorites) }
    }
    val now = rememberNow()

    val density = LocalDensity.current
    val pxPerMinute = with(density) { MINUTE.toPx() }
    val origin = remember { System.currentTimeMillis().let { it - it % HOUR_MS } - EpgRepository.KEEP_PAST_MS }
    val end = origin + EpgRepository.KEEP_PAST_MS + EpgRepository.KEEP_AHEAD_MS
    fun x(t: Long): Float = (t - origin) / MINUTE_MS.toFloat() * pxPerMinute
    var scroll by remember { mutableFloatStateOf(x(System.currentTimeMillis() - 30 * MINUTE_MS)) }
    val scope = rememberCoroutineScope()
    var decay by remember { mutableStateOf<Job?>(null) }

    Column(modifier.fillMaxHeight().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val stripPx = constraints.maxWidth - with(density) { CHANNEL_COLUMN.toPx() }
            val maxScroll = (x(end) - stripPx).coerceAtLeast(0f)
            fun moveTo(target: Float) {
                decay?.cancel()
                decay = scope.launch { animate(scroll, target.coerceIn(0f, maxScroll)) { v, _ -> scroll = v } }
            }
            val leftTime by remember { derivedStateOf { origin + (scroll / pxPerMinute).toLong() * MINUTE_MS } }
            val leftHour by remember { derivedStateOf { leftTime / HOUR_MS } }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Rehber", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        Text(remember(leftHour) { dayName(leftHour * HOUR_MS + HOUR_MS / 2) }, color = Dtv.Muted, fontSize = 14.sp)
                    }
                    IconButton(onClick = { moveTo(scroll - 120 * pxPerMinute) }, modifier = Modifier.size(48.dp)) {
                        Icon(painterResource(R.drawable.ic_skip_previous), contentDescription = "2 saat geri", tint = Color.White)
                    }
                    OutlinedButton(onClick = { moveTo(x(System.currentTimeMillis() - 30 * MINUTE_MS)) }) { Text("Şimdi") }
                    IconButton(onClick = { moveTo(scroll + 120 * pxPerMinute) }, modifier = Modifier.size(48.dp)) {
                        Icon(painterResource(R.drawable.ic_skip_next), contentDescription = "2 saat ileri", tint = Color.White)
                    }
                }
                ChipRow(chips, group, { group = it })
                if (guide.isEmpty) {
                    GuideEmpty(vm, prefs.enabled, state)
                    return@Column
                }
                // Only the programmes near what is in view are composed; the window moves every two hours of scrolling.
                val window by remember(stripPx) {
                    derivedStateOf {
                        val left = origin + (scroll / pxPerMinute).toLong() * MINUTE_MS
                        val from = left - left % (2 * HOUR_MS) - 2 * HOUR_MS
                        from to from + (stripPx / pxPerMinute).toLong() * MINUTE_MS + 6 * HOUR_MS
                    }
                }
                val (from, to) = window
                // The hours along the top.
                Row(Modifier.fillMaxWidth().height(28.dp)) {
                    Spacer(Modifier.width(CHANNEL_COLUMN))
                    Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                        var t = from - from % (30 * MINUTE_MS)
                        while (t < to) {
                            val at = t
                            Text(
                                hm(at),
                                color = if (at % HOUR_MS == 0L) Dtv.TextSoft else Dtv.Muted,
                                fontSize = 13.sp,
                                modifier = Modifier.offset { IntOffset((x(at) - scroll).roundToInt() + 6, 0) },
                            )
                            t += 30 * MINUTE_MS
                        }
                    }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .draggable(
                            rememberDraggableState { delta -> scroll = (scroll - delta).coerceIn(0f, maxScroll) },
                            Orientation.Horizontal,
                            onDragStarted = { decay?.cancel() },
                            onDragStopped = { velocity ->
                                decay = scope.launch {
                                    animateDecay(scroll, -velocity, FloatExponentialDecaySpec()) { v, _ -> scroll = v.coerceIn(0f, maxScroll) }
                                }
                            },
                        ),
                ) {
                    val reminders by vm.reminders.collectAsStateWithLifecycle()
                    val reminded = remember(reminders) { reminders.mapTo(HashSet()) { it.key } }
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        // The last rows can scroll clear of the mini player.
                        contentPadding = PaddingValues(bottom = 8.dp + LocalBottomInset.current),
                    ) {
                        items(channels, key = { it.id }) { ch ->
                            GuideRow(vm, ch, guide, from, to, now, reminded, ::x) { scroll }
                        }
                        if (channels.isEmpty()) item { EmptyNote("Bu grupta rehberi olan kanal yok.") }
                    }
                    // Now, as a line down the grid.
                    Box(
                        Modifier
                            .offset { IntOffset((CHANNEL_COLUMN.toPx() + x(now) - scroll).roundToInt(), 0) }
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(Dtv.Accent),
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideRow(
    vm: MainViewModel,
    channel: Channel,
    guide: Guide,
    from: Long,
    to: Long,
    now: Long,
    /** Reminder keys ("channel@start"). */
    reminded: Set<String>,
    x: (Long) -> Float,
    scroll: () -> Float,
) {
    val density = LocalDensity.current
    // How far back this channel's archive reaches, if it has one.
    val archiveDays = channel.sources.maxOfOrNull { it.catchup?.days ?: 0 } ?: 0
    // 64 dp at the usual font size; taller with a larger one, so a title and its hours are not cut
    // (every row the same height, so the grid stays even).
    val rowHeight = with(density) { maxOf(ROW_HEIGHT, 22.dp + 36.sp.toDp()) }
    Row(Modifier.fillMaxWidth().height(rowHeight)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .width(CHANNEL_COLUMN)
                .fillMaxHeight()
                .padding(end = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (channel.id == vm.currentChannelId) Dtv.AccentSoft else Dtv.Rail)
                .clickable(onClickLabel = "${channel.name} izle") { vm.playChannel(channel, fullscreen = true) }
                .padding(horizontal = 8.dp),
        ) {
            ChannelLogo(channel.name, channel.logo, size = 36.dp)
            Spacer(Modifier.width(8.dp))
            Text(channel.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            val programmes = guide.between(channel.id, from, to)
            if (programmes.isEmpty()) {
                Text(
                    if (guide.has(channel.id)) "Bu saatlerde yayın akışı yok" else "Yayın akışı yok",
                    color = Dtv.Muted,
                    fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
                )
            }
            programmes.forEach { p ->
                val left = x(p.start)
                val width = with(density) { (x(p.stop) - left).toDp() }
                val on = p.isOn(now)
                Column(
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .offset { IntOffset((left - scroll()).roundToInt(), 0) }
                        .width((width - 3.dp).coerceAtLeast(2.dp))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (on) Dtv.AccentSoft else if (p.stop <= now) Color(0xFF14181C) else Dtv.Panel)
                        .clickable(role = Role.Button, onClickLabel = "Program ayrıntısı") { vm.programmeInfo = MainViewModel.ProgrammeInfo(channel, p) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    // A programme that began left of the view keeps its title in sight.
                    val inner = Modifier.offset {
                        val hidden = (scroll() - left).coerceIn(0f, (x(p.stop) - left - 80.dp.toPx()).coerceAtLeast(0f))
                        IntOffset(hidden.roundToInt(), 0)
                    }
                    val archived = p.stop <= now && archiveDays > 0 && now - p.start <= archiveDays * 86_400_000L
                    Row(inner, verticalAlignment = Alignment.CenterVertically) {
                        if ("${channel.id}@${p.start}" in reminded) {
                            Icon(painterResource(R.drawable.ic_bell), contentDescription = "Hatırlatma var", tint = Dtv.Accent, modifier = Modifier.padding(end = 4.dp).size(15.dp))
                        }
                        Text(p.title, color = if (p.stop <= now && !archived) Dtv.Muted else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(if (archived) "${span(p)} · arşivde" else span(p), color = Dtv.Muted, fontSize = 13.sp, maxLines = 1, modifier = inner)
                    if (on) ProgressLine(p.progress(now), inner.padding(top = 3.dp).fillMaxWidth())
                }
            }
        }
    }
}

@Composable
internal fun GuideEmpty(vm: MainViewModel, enabled: Boolean, state: EpgRepository.State) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            !enabled -> Text("Yayın akışı kapalı.", color = Dtv.TextSoft, fontSize = 17.sp)
            state is EpgRepository.State.Loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                Text(loadingText(state), color = Dtv.TextSoft, fontSize = 17.sp)
            }
            state is EpgRepository.State.Failed -> Text(state.message, color = Dtv.AccentText, fontSize = 17.sp)
            vm.epgOrigins().isEmpty() -> Text(
                "Bu liste bir rehber adresi vermiyor. Ayarlar › Rehber'e bir XMLTV adresi eklersen yayın akışı burada görünür.",
                color = Dtv.TextSoft,
                fontSize = 17.sp,
            )
            else -> Text("Henüz yayın akışı yok.", color = Dtv.TextSoft, fontSize = 17.sp)
        }
        OutlinedButton(onClick = {
            vm.settingsSection = SettingsSection.GUIDE
            vm.tab = HomeTab.SETTINGS
        }) { Text("Rehber ayarları") }
    }
}

private fun loadingText(state: EpgRepository.State.Loading): String =
    if (state.programmes == 0) "Yayın akışı indiriliyor…" else "Yayın akışı indiriliyor… ${"%,d".format(Locale.forLanguageTag("tr"), state.programmes)} program okundu"

// ---------------------------------------------------------------- Settings › Rehber

@Composable
internal fun GuideSection(vm: MainViewModel) {
    val prefs by vm.epgPrefs.collectAsStateWithLifecycle()
    val state by vm.epgState.collectAsStateWithLifecycle()
    val guide by vm.guide.collectAsStateWithLifecycle()
    val config by vm.playlist.collectAsStateWithLifecycle()
    val full by vm.fullLibrary.collectAsStateWithLifecycle()
    val origins = remember(config, full) { vm.epgOrigins() }
    val used by vm.epgUsedOrigin.collectAsStateWithLifecycle()
    Card {
        SwitchRow(
            "Yayın akışını göster",
            "Kanal listesinde ve oynatıcıda şimdi ve sonra ne olduğu; “Rehber” sekmesinde saat saat.",
            prefs.enabled,
        ) { vm.saveEpgPrefs(prefs.copy(enabled = it)) }
        if (prefs.enabled) {
            Divider()
            when (val s = state) {
                is EpgRepository.State.Loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(20.dp), strokeWidth = 3.dp)
                    Text(loadingText(s), color = Dtv.TextSoft, fontSize = 15.sp)
                }
                is EpgRepository.State.Failed -> Text(s.message + if (!guide.isEmpty) " Önceki yayın akışı kullanılıyor." else "", color = Dtv.AccentText, fontSize = 15.sp)
                else -> Text(
                    if (guide.isEmpty) "Henüz yayın akışı yok."
                    else "${guide.channelCount} kanalın yayın akışı var · ${dayName(guide.fetchedAt).lowercase(Locale.forLanguageTag("tr"))} ${hm(guide.fetchedAt)} güncellendi" +
                        if ((s as? EpgRepository.State.Done)?.cut == true) " (dosya yarıda kesildi)" else "",
                    color = Dtv.TextSoft,
                    fontSize = 15.sp,
                )
            }
            Text(
                when {
                    origins.isEmpty() -> "Bu liste bir rehber adresi vermiyor, kanal adreslerinden de bulunamadı; aşağıya bir adres ekleyebilirsin."
                    !guide.isEmpty && used != EpgOrigin.NONE -> "Kaynak: ${used.label.replaceFirstChar { it.lowercase(Locale.forLanguageTag("tr")) }}." +
                        if (origins.size > 1) " Sırayla denenenler: ${origins.joinToString(" → ") { it.label }}." else ""
                    origins.size == 1 -> "Tek kaynak: ${origins[0].label.replaceFirstChar { it.lowercase(Locale.forLanguageTag("tr")) }}. Kanal adreslerinden başka bir rehber adresi çıkmadı."
                    else -> "Sırayla denenir: ${origins.joinToString(" → ") { it.label }}."
                },
                color = Dtv.Muted,
                fontSize = 14.sp,
            )
            Button(
                onClick = vm::refreshGuide,
                enabled = origins.isNotEmpty() && state !is EpgRepository.State.Loading,
                colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
            ) { Text("Şimdi yenile", fontWeight = FontWeight.ExtraBold) }
        }
    }
    if (!prefs.enabled) return
    Card {
        Text("Rehber adresi", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Başka bir XMLTV kaynağı kullanmak istersen adresini yapıştır (.xml ya da .xml.gz). Adres listeyle birlikte şifreli saklanır.",
            color = Dtv.Muted,
            fontSize = 15.sp,
        )
        config?.epgUrl?.let { own ->
            Text("Kullanılan: ${Redact.url(own)}", color = Dtv.TextSoft, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            OutlinedButton(onClick = { vm.setEpgUrl(null) }) { Text("Listenin kendi adresine dön") }
        }
        var text by rememberSaveable(config?.id) { mutableStateOf("") }
        val ok = text.trim().let { it.startsWith("http://", true) || it.startsWith("https://", true) }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(2048) },
            label = { Text("XMLTV adresi") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = {
            vm.setEpgUrl(text)
            text = ""
        }, enabled = ok) { Text("Bu adresi kullan") }
    }
    Card {
        val reminders by vm.reminders.collectAsStateWithLifecycle()
        Text("Hatırlatmalar", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (reminders.isEmpty()) {
            Text("Henüz hatırlatma yok. Rehberde bir programa dokun, “Hatırlat”ı seç.", color = Dtv.Muted, fontSize = 15.sp)
        }
        reminders.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${r.channelName} · ${dayName(r.start)} ${hm(r.start)}", color = Dtv.Muted, fontSize = 14.sp)
                }
                IconButton(onClick = { vm.removeReminder(r) }, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = "“${r.title}” hatırlatmasını kaldır", tint = Dtv.TextSoft)
                }
            }
        }
    }
    Card {
        Text("Saat farkı", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("Programlar erken ya da geç görünüyorsa yayın akışını kaydır.", color = Dtv.Muted, fontSize = 15.sp)
        val shift = prefs.shiftMinutes
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { vm.saveEpgPrefs(prefs.copy(shiftMinutes = (shift - 30).coerceAtLeast(-MAX_SHIFT))) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("−30 dk") }
            Text(
                when {
                    shift == 0 -> "kaydırma yok"
                    else -> (if (shift > 0) "+" else "−") + listOfNotNull((kotlin.math.abs(shift) / 60).takeIf { it > 0 }?.let { "$it sa" }, (kotlin.math.abs(shift) % 60).takeIf { it > 0 }?.let { "$it dk" }).joinToString(" ")
                },
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            OutlinedButton(onClick = { vm.saveEpgPrefs(prefs.copy(shiftMinutes = (shift + 30).coerceAtMost(MAX_SHIFT))) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("+30 dk") }
            if (shift != 0) TextButton(onClick = { vm.saveEpgPrefs(prefs.copy(shiftMinutes = 0)) }) { Text("Sıfırla", color = Dtv.AccentText) }
        }
    }
}

private const val MAX_SHIFT = 12 * 60
