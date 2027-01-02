package com.demircantv.app.ui.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
import com.demircantv.app.ui.tablet.ChipItem
import com.demircantv.app.ui.tablet.GuideEmpty
import com.demircantv.app.ui.tablet.WITH_GUIDE
import com.demircantv.app.ui.tablet.dayName
import com.demircantv.app.ui.tablet.inLiveGroup
import com.demircantv.app.ui.tablet.liveChips
import com.demircantv.app.ui.tablet.rememberNow
import com.demircantv.app.ui.tablet.span
import com.demircantv.app.ui.tablet.trNumber
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Library
import java.time.Instant
import java.time.ZoneId

/**
 * Rehber with a remote: groups, channels, and the schedule of the channel in focus as a list by
 * day, opened at what is on now. OK on a programme opens its window (reminder, watch from the
 * archive); OK on a channel plays it full screen. A list instead of the tablet's time grid: the
 * arrows then always go one clear way.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvGuideScreen(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val guide by vm.guide.collectAsStateWithLifecycle()
    val prefs by vm.epgPrefs.collectAsStateWithLifecycle()
    val state by vm.epgState.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val parental by vm.parental.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val hidden = vm.hiddenCategories(parental)
    val custom = cats?.custom.orEmpty().filterNot { it in hidden }
    var group by rememberSaveable { mutableStateOf<String?>(WITH_GUIDE) }
    val chips = remember(lib, favorites, custom, guide) {
        listOf(ChipItem(WITH_GUIDE, "Rehberi olanlar", lib.channels.count { guide.has(it.id) })) + liveChips(lib, favorites, custom)
    }
    val channels = remember(lib, group, favorites, guide) {
        if (group == WITH_GUIDE) lib.channels.filter { guide.has(it.id) } else lib.channels.filter { inLiveGroup(it, group, favorites) }
    }
    var focused by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = channels.firstOrNull { it.id == focused } ?: channels.firstOrNull()
    val now = rememberNow()

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        LazyColumn(Modifier.width(200.dp).fillMaxHeight().focusRestorer(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(chips, key = { it.key ?: "\u0000all" }) { chip ->
                DenseListItem(
                    selected = chip.key == group,
                    onClick = { group = chip.key },
                    headlineContent = { Text(chip.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = chip.count?.let { n -> { Text(trNumber(n), fontSize = 12.sp) } },
                )
            }
        }
        if (guide.isEmpty) {
            Box(Modifier.weight(1f)) { GuideEmpty(vm, prefs.enabled, state) }
            return@Row
        }
        // Channels: the one in focus shows its schedule beside it.
        LazyColumn(Modifier.weight(0.9f).fillMaxHeight().focusRestorer(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(channels, key = { it.id }) { ch ->
                ListItem(
                    selected = ch.id == shown?.id,
                    onClick = { vm.playChannel(ch, fullscreen = true) },
                    modifier = Modifier.onFocusChanged { if (it.isFocused) focused = ch.id },
                    leadingContent = { ChannelLogo(ch.name, ch.logo, size = 36.dp) },
                    headlineContent = { Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                    supportingContent = { Text(guide.now(ch.id, now)?.title ?: "Yayın akışı yok", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        // The schedule, by day, opened at now.
        Column(Modifier.weight(1.2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shown == null) {
                Text("Bu grupta kanal yok.", color = Dtv.Muted, modifier = Modifier.padding(24.dp))
                return@Column
            }
            Text(shown.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val programmes = guide.programmes(shown.id)
            if (programmes.isEmpty()) {
                Text("Bu kanalın yayın akışı yok.", color = Dtv.Muted)
                return@Column
            }
            val zone = ZoneId.systemDefault()
            val rows = remember(programmes) {
                buildList<Any> {
                    var day: java.time.LocalDate? = null
                    programmes.forEach { p ->
                        val d = Instant.ofEpochMilli(p.start).atZone(zone).toLocalDate()
                        if (d != day) {
                            day = d
                            add(d)
                        }
                        add(p)
                    }
                }
            }
            val list = rememberLazyListState()
            LaunchedEffect(shown.id, rows) {
                val at = rows.indexOfFirst { it is com.demircantv.core.epg.Programme && it.stop > System.currentTimeMillis() }
                if (at > 0) list.scrollToItem((at - 1).coerceAtLeast(0))
            }
            LazyColumn(state = list, modifier = Modifier.weight(1f).focusRestorer(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(rows, key = { r -> if (r is com.demircantv.core.epg.Programme) "p${r.start}" else "d$r" }) { r ->
                    if (r is java.time.LocalDate) {
                        Text(
                            dayName(r.atStartOfDay(zone).toInstant().toEpochMilli() + 12 * 3_600_000L),
                            color = Dtv.Muted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
                        )
                    } else {
                        val p = r as com.demircantv.core.epg.Programme
                        val onAir = p.start <= now && now < p.stop
                        val reminded = reminders.any { it.channelId == shown.id && it.start == p.start }
                        val archive = vm.canRewatch(shown, p, now)
                        DenseListItem(
                            selected = onAir,
                            onClick = { vm.programmeInfo = MainViewModel.ProgrammeInfo(shown, p) },
                            overlineContent = { Text(span(p) + if (onAir) " · şimdi" else "") },
                            headlineContent = { Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                            supportingContent = listOfNotNull(p.subtitle, p.category).takeIf { it.isNotEmpty() }?.let { s -> { Text(s.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                            trailingContent = if (reminded || archive) ({
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (archive) Text("Arşiv", fontSize = 12.sp)
                                    if (reminded) Icon(painterResource(R.drawable.ic_bell), contentDescription = "Hatırlatma kurulu", tint = LocalContentColor.current, modifier = Modifier.size(18.dp))
                                }
                            }) else null,
                        )
                    }
                }
            }
        }
    }
}
