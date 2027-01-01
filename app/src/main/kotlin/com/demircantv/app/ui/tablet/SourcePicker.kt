package com.demircantv.app.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.util.SourceKey

/**
 * Screen 19 (tablet): a channel's merged sources in the order they are tried. Tap one to play it,
 * move one up, or split one off into a channel of its own; the order and the split stay after refreshes.
 */
@Composable
fun SourcePicker(vm: MainViewModel) {
    val id = vm.sourcesFor ?: return
    val library by vm.library.collectAsStateWithLifecycle()
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val order by vm.sourceOrder.collectAsStateWithLifecycle()
    val prefs by vm.playerPrefs.collectAsStateWithLifecycle()
    val channel = library?.channels?.firstOrNull { it.id == id }
    if (channel == null) {
        LaunchedEffect(id) { vm.closeSourcePicker() }
        return
    }
    // The playing channel shows the player's list, with what happened to each source.
    val playing = id == vm.currentChannelId && ui.isLive && ui.sources.isNotEmpty()
    val rows = if (playing) ui.sources else remember(channel, order) { vm.describeSources(channel) }
    val byKey = channel.sources.associateBy { SourceKey.of(it.url) }
    Dialog(onDismissRequest = vm::closeSourcePicker, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Scrolls when it does not fit (landscape, a large font): "Kapat" stays in reach.
        Column(
            Modifier
                .widthIn(max = 760.dp)
                .imePadding()
                .padding(16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Dtv.Panel)
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Kaynaklar", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "${channel.name}: ${rows.size} kaynak, öncelik sırasıyla. Dokun: o kaynakla oynat · ok: önceliği yükselt.",
                color = Dtv.TextSoft,
                fontSize = 15.sp,
            )
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(rows, key = { i, s -> "$i:${s.key}" }) { i, s ->
                    val current = playing && i == ui.sourceIndex
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (current) Dtv.AccentSoft else Dtv.Ground)
                            .then(if (current) Modifier.border(1.dp, Dtv.Accent, RoundedCornerShape(14.dp)) else Modifier)
                            .clickable {
                                if (playing) vm.switchSource(i) else vm.playSource(channel, s.key)
                                vm.closeSourcePicker()
                            }
                            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(if (current) Dtv.Accent else Color(0x14FFFFFF)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${i + 1}", color = if (current) Dtv.OnAccent else Dtv.TextSoft, fontWeight = FontWeight.ExtraBold)
                        }
                        Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(s.label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                                when {
                                    current && ui.error != null -> Text("açılmadı", color = Dtv.AccentText, fontSize = 14.sp)
                                    current && ui.buffering -> CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    current -> Text("● oynuyor", color = Color(0xFF9FD3B0), fontSize = 14.sp)
                                    s.failed -> Text("son denemede açılmadı", color = Dtv.AccentText, fontSize = 14.sp)
                                }
                            }
                            Text(s.name, color = Dtv.TextSoft, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (s.host.isNotEmpty()) Text(s.host, color = Dtv.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { vm.raiseSource(channel, s.key) }, enabled = i > 0) {
                            Icon(painterResource(R.drawable.ic_arrow_up), "Önceliği yükselt", tint = if (i > 0) Dtv.TextSoft else Dtv.Line)
                        }
                        val source = byKey[s.key]
                        if (source != null && rows.size > 1) {
                            TextButton(onClick = { vm.splitSource(channel, source) }) { Text("Ayrı kanal yap", color = Dtv.Muted, fontSize = 14.sp) }
                        }
                    }
                }
            }
            vm.sourceNote?.let { Text(it, color = Color(0xFF9FD3B0), fontSize = 14.sp) }
            SwitchRow(
                "Açılmazsa sıradaki kaynağa otomatik geç",
                "Kapalıyken açılmayan kaynakta durulur; sıradakini sen seçersin. Bütün kanallar için.",
                prefs.autoFailover,
            ) { vm.savePlayerPrefs(prefs.copy(autoFailover = it)) }
            Text(
                "Aynı tvg-id ya da temizlenmiş aynı ad tek kanal olur: “TR: Spor Arena FHD” → Spor Arena. Rakamlar ve “+1” silinmez; Spor Arena 2 ayrı kalır.",
                color = Dtv.Muted,
                fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = vm::closeSourcePicker) { Text("Kapat") }
                if (order[channel.id] != null) TextButton(onClick = { vm.resetSourceOrder(channel) }) { Text("Kalite sırasına dön", color = Dtv.Accent) }
            }
        }
    }
}

/** "FHD · 2/4 kaynak ▾": opens [SourcePicker] when the channel has more than one source. */
@Composable
fun SourceChip(vm: MainViewModel, color: Color, fontSize: Int) {
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    if (ui.sourceCount <= 1) {
        if (ui.sourceLabel.isNotBlank()) Text(ui.sourceLabel, color = color, fontSize = fontSize.sp)
        return
    }
    val mode = if (ui.manual) " · elle" else ""
    // The touch area is 48 dp tall; the chip drawn in it stays small.
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClickLabel = "Kaynakları aç") { vm.openSourcePicker() },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            "${ui.sourceLabel} · ${ui.sourceIndex + 1}/${ui.sourceCount} kaynak$mode  ▾",
            color = color,
            fontSize = fontSize.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x1FFFFFFF))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
