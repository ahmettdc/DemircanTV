package com.demircantv.app.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.data.ImportState
import com.demircantv.app.data.ImportStep
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import java.util.Locale

/** Screen 26: the list is downloaded, read and split; then the totals. */
@Composable
fun ImportScreen(vm: MainViewModel) {
    val state by vm.importState.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val steps = ImportStep.entries

    val current = when (val s = state) {
        is ImportState.Running -> s.step.ordinal
        is ImportState.Done -> steps.size
        else -> 0
    }
    val downloadShare = (state as? ImportState.Running)
        ?.takeIf { it.step == ImportStep.DOWNLOAD && it.fraction >= 0f }?.fraction ?: 0f
    val progress = ((current + downloadShare) / steps.size).coerceIn(0f, 1f)

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 820.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 40.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(playlist?.name ?: "Liste", color = Dtv.Muted, fontSize = 16.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (state) {
                        is ImportState.Done -> "Liste hazır"
                        is ImportState.Failed -> "Liste yüklenemedi"
                        else -> "Liste yükleniyor"
                    },
                    fontSize = 34.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Text("${(progress * 100).toInt()}%", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Dtv.Accent)
            }
            LinearProgressIndicator(
                progress = { progress },
                color = Dtv.Accent,
                trackColor = Color(0x1AFFFFFF),
                modifier = Modifier.fillMaxWidth(),
            )

            steps.forEachIndexed { i, step ->
                val running = state is ImportState.Running && i == current
                val failed = state is ImportState.Failed && i == current
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (running || failed) Dtv.AccentSoft.copy(alpha = 0.10f) else Color.Transparent)
                        .padding(horizontal = 14.dp),
                ) {
                    when {
                        i < current -> Icon(painterResource(R.drawable.ic_check_circle), null, tint = Dtv.Watched, modifier = Modifier.size(24.dp))
                        running -> CircularProgressIndicator(color = Dtv.Accent, strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
                        else -> Box(Modifier.size(24.dp).border(2.dp, if (failed) Dtv.Live else Color(0x2EFFFFFF), CircleShape))
                    }
                    Text(
                        step.title,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (i <= current) Color.White else Dtv.Muted,
                        modifier = Modifier.weight(1f),
                    )
                    if (running) Text((state as ImportState.Running).detail, color = Dtv.Muted, fontSize = 15.sp)
                }
            }

            when (val s = state) {
                is ImportState.Done -> {
                    val st = s.stats
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Tile(number(st.channels), "canlı kanal", Modifier.weight(1f))
                        Tile(number(st.movies), "film", Modifier.weight(1f))
                        Tile(number(st.series), "dizi", Modifier.weight(1f))
                        Tile(number(st.mergedChannels), "kanal birleşti", Modifier.weight(1f), Dtv.AccentText)
                    }
                    Text("${st.groups} grup · ${st.skippedLines} bozuk satır atlandı", color = Dtv.Muted, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = vm::finishImport,
                            colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                        ) { Text("İzlemeye başla", fontWeight = FontWeight.ExtraBold) }
                        OutlinedButton(onClick = vm::refreshNow) { Text("Yeniden yükle") }
                    }
                }
                is ImportState.Failed -> {
                    Text(
                        s.message,
                        color = Dtv.Text,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x0FFFFFFF))
                            .padding(14.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = vm::refreshNow,
                            colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                        ) { Text("Yeniden dene", fontWeight = FontWeight.ExtraBold) }
                        OutlinedButton(onClick = vm::changePlaylist) { Text("Adresi değiştir") }
                        if (library != null && vm.canKeepLibrary) OutlinedButton(onClick = vm::finishImport) { Text("Eski listeyle devam et") }
                    }
                }
                else -> if (library != null) {
                    if (vm.canKeepLibrary) OutlinedButton(onClick = vm::finishImport) { Text("Arka planda devam et") }
                } else {
                    // The first list: the download stops and the form opens again, to fix the address.
                    OutlinedButton(onClick = vm::cancelImport) { Text("Vazgeç") }
                }
            }
        }
    }
}

@Composable
private fun Tile(value: String, label: String, modifier: Modifier, color: Color = Color.White) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Dtv.Panel)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(value, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = color)
        Text(label, fontSize = 15.sp, color = Dtv.Muted)
    }
}

private fun number(n: Int): String = String.format(Locale.getDefault(), "%,d", n)
