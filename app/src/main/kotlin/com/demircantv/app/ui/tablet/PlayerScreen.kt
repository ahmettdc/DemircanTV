package com.demircantv.app.ui.tablet

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.demircantv.core.library.Episode
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.ui.MainViewModel
import kotlinx.coroutines.delay
import com.demircantv.app.ui.theme.Dtv

/** Screen 21 (first step) with the error card of screen 27. Gestures and PiP come next. */
@Composable
fun PlayerScreen(vm: MainViewModel) {
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    ImmersiveMode()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VideoSurface(vm.player.player, Modifier.fillMaxSize(), controls = true, live = ui.isLive)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().safeDrawingPadding().padding(16.dp),
        ) {
            RoundIcon(R.drawable.ic_back, "Geri") { vm.back() }
            // Title and badge take the middle; the buttons stay at the right edge.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(ui.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    SourceChip(vm, Dtv.TextSoft, 14)
                    ui.status?.let { status ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Yükleniyor · $status", color = Dtv.Muted, fontSize = 13.sp)
                            Text(
                                "Bağlantı testi",
                                color = Dtv.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.startTest() }.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (ui.isLive) LiveBadge()
            }
            RoundIcon(R.drawable.ic_subtitles, "Ses ve altyazı") { vm.openTracks() }
            if (ui.isLive) {
                RoundIcon(R.drawable.ic_skip_previous, "Önceki kanal") { vm.zap(-1) }
                RoundIcon(R.drawable.ic_skip_next, "Sonraki kanal") { vm.zap(1) }
            }
        }

        if (ui.ended && ui.error == null) {
            vm.nextEpisode()?.let { (_, next) -> NextEpisodeCard(vm, next, Modifier.align(Alignment.BottomEnd)) }
        }

        ui.resumedFromMs?.let { from ->
            if (ui.error == null) ResumeNote(vm, from, Modifier.align(Alignment.BottomCenter))
        }

        ui.error?.let { message -> ErrorCard(vm, message, ui, Modifier.align(Alignment.Center)) }
    }
}

/** Screen 16: at an episode's end, the next one starts after a short count unless cancelled. */
@Composable
private fun NextEpisodeCard(vm: MainViewModel, next: Episode, modifier: Modifier) {
    var cancelled by remember(next.id) { mutableStateOf(false) }
    var left by remember(next.id) { mutableIntStateOf(NEXT_EPISODE_SECONDS) }
    LaunchedEffect(next.id, cancelled) {
        if (cancelled) return@LaunchedEffect
        while (left > 0) {
            delay(1_000)
            left--
        }
        vm.playNextEpisode()
    }
    Column(
        modifier = modifier
            .safeDrawingPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 96.dp) // above Media3's own bottom bar
            .widthIn(max = 420.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xF2161D22))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Sonraki bölüm", color = Dtv.Muted, fontSize = 15.sp)
        Text(
            "S${next.season} B${next.number} · ${next.title}",
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = vm::playNextEpisode,
                colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
            ) { Text(if (cancelled) "Oynat" else "Şimdi oynat · $left", fontWeight = FontWeight.ExtraBold) }
            if (!cancelled) OutlinedButton(onClick = { cancelled = true }) { Text("İptal") }
        }
    }
}

private const val NEXT_EPISODE_SECONDS = 10

/** "Kaldığın yerden: 42:10 · Baştan başla", for a few seconds after a film continues where it was left. */
@Composable
private fun ResumeNote(vm: MainViewModel, fromMs: Long, modifier: Modifier) {
    LaunchedEffect(fromMs) {
        delay(8_000)
        vm.player.dismissResumeNote()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .safeDrawingPadding()
            .padding(bottom = 96.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xE6161D22))
            .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Text("Kaldığın yerden: ${clock(fromMs)}", color = Color.White, fontSize = 16.sp)
        TextButton(onClick = vm.player::restartFromBeginning) {
            Text("Baştan başla", color = Dtv.Accent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        }
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun ErrorCard(vm: MainViewModel, message: String, ui: com.demircantv.app.player.PlayerController.Ui, modifier: Modifier) {
    val limit = ui.failures.any { it.reason == "HTTP 403" || it.reason == "HTTP 401" || it.reason == "HTTP 429" }
    Column(
        modifier = modifier
            .widthIn(max = 660.dp)
            .padding(24.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xF7161D22))
            .verticalScroll(rememberScrollState()) // many failed sources make a long card
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Yayın açılamadı", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        Text("${ui.title}: $message", color = Dtv.TextSoft, fontSize = 17.sp)
        if (limit) {
            Text(
                "Sağlayıcının bağlantı sınırı dolmuş olabilir. Aynı anda TV'de de izleniyorsa birini kapat.",
                color = Dtv.TextSoft,
                fontSize = 15.sp,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x0FFFFFFF)).padding(12.dp),
            )
        }
        ui.failures.forEach { f ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(f.time, color = Dtv.Muted, fontSize = 15.sp, fontFamily = FontFamily.Monospace)
                Text(f.source, color = Color.White, fontSize = 15.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(80.dp))
                Text(f.reason, color = Dtv.TextSoft, fontSize = 15.sp, fontFamily = FontFamily.Monospace)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = vm.player::retry,
                colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
            ) { Text(if (ui.sourceCount > 1) "Baştan dene" else "Şimdi yeniden dene", fontWeight = FontWeight.ExtraBold) }
            if (ui.sourceCount > 1) OutlinedButton(onClick = vm::openSourcePicker) { Text("Kaynak seç") }
            if (ui.isLive) OutlinedButton(onClick = { vm.zap(1) }) { Text("Sonraki kanal") }
            OutlinedButton(onClick = vm::back) { Text(if (ui.isLive) "Kanal listesi" else "Geri") }
        }
        OutlinedButton(onClick = vm::startTest) { Text("Bağlantı testi: ne oluyor?") }
    }
}
