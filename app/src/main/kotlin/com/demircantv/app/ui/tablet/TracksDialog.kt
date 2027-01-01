package com.demircantv.app.ui.tablet

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.player.PlayerController
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv

/** Audio track, subtitle track, and a subtitle file from the device for films and series. */
@Composable
fun TracksDialog(vm: MainViewModel) {
    if (!vm.tracksOpen) return
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addSubtitle(uri)
    }
    Dialog(onDismissRequest = vm::closeTracks, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .widthIn(max = 620.dp)
                .padding(24.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Dtv.Panel)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Ses ve altyazı", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)

            Heading("Ses")
            if (ui.audio.isEmpty()) {
                Note("Bu yayında ses izi bulunamadı.")
            } else {
                ui.audio.forEach { track -> TrackRow(track) { vm.player.selectAudio(track.id) } }
                if (ui.audio.none { it.supported }) Note("Bu cihaz bu ses biçimlerini çözemiyor.")
            }

            Heading("Altyazı")
            Option("Kapalı", "", selected = ui.subtitlesOff) { vm.player.selectSubtitle(null) }
            ui.subtitles.forEach { track -> TrackRow(track) { vm.player.selectSubtitle(track.id) } }
            if (ui.subtitles.isEmpty()) Note("Dosyanın içinde altyazı yok.")
            if (!ui.isLive && vm.canShiftSubtitle) SubtitleTiming(vm)

            if (!ui.isLive) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = outsideClick { picker.launch(arrayOf("*/*")) },
                        enabled = !vm.subtitleBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                    ) { Text("Cihazdan altyazı ekle", fontWeight = FontWeight.ExtraBold) }
                    if (vm.subtitleBusy) CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
                }
                Note(".srt, .vtt, .ass veya .ttml. Türkçe karakterleri bozuk görünen (Windows-1254) dosyalar düzeltilir.")
                vm.subtitleError?.let { Text(it, color = Dtv.AccentText, fontSize = 15.sp) }

                Heading("Oynatma hızı")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SPEEDS.forEach { s ->
                        val on = kotlin.math.abs(ui.speed - s) < 0.01f
                        Text(
                            speedLabel(s),
                            color = if (on) Dtv.OnAccent else Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(if (on) Dtv.Accent else Dtv.Ground)
                                .selectable(selected = on, role = Role.RadioButton) { vm.player.setSpeed(s) }
                                .padding(horizontal = 18.dp, vertical = 13.dp),
                        )
                    }
                }
            }
            OutlinedButton(onClick = vm::closeTracks) { Text("Kapat") }
        }
    }
}

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

private fun speedLabel(s: Float): String = if (s == 1f) "Normal" else "${s.toString().trimEnd('0').trimEnd('.').replace('.', ',')}×"

/** Moves an added subtitle file that runs ahead of or behind the speech. */
@Composable
private fun SubtitleTiming(vm: MainViewModel) {
    val ms = vm.subtitleOffsetMs
    val shown = when {
        ms == 0L -> "zamanında"
        else -> (if (ms > 0) "+" else "−") + "%.1f sn".format(java.util.Locale.forLanguageTag("tr"), kotlin.math.abs(ms) / 1000.0)
    }
    Heading("Eklenen altyazının zamanı")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = { vm.shiftSubtitle(-SHIFT_STEP_MS) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("−0,5 sn") }
        Text(shown, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 92.dp))
        OutlinedButton(onClick = { vm.shiftSubtitle(SHIFT_STEP_MS) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("+0,5 sn") }
        if (ms != 0L) TextButton(onClick = { vm.shiftSubtitle(null) }) { Text("Sıfırla", color = Dtv.AccentText) }
    }
    Note("Yazı konuşmadan önce çıkıyorsa +, sonra çıkıyorsa − yap.")
}

private const val SHIFT_STEP_MS = 500L

@Composable
private fun Heading(text: String) {
    Text(text, color = Dtv.TextSoft, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Note(text: String) {
    Text(text, color = Dtv.Muted, fontSize = 14.sp)
}

@Composable
private fun TrackRow(track: PlayerController.TrackItem, onClick: () -> Unit) {
    val detail = if (track.supported) track.detail else listOf(track.detail, "desteklenmiyor").filter { it.isNotEmpty() }.joinToString(" · ")
    Option(track.label, detail, track.selected, enabled = track.supported, onClick = onClick)
}

@Composable
private fun Option(label: String, detail: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Dtv.AccentSoft else Dtv.Ground)
            .then(if (selected) Modifier.border(1.dp, Dtv.Accent, RoundedCornerShape(12.dp)) else Modifier)
            // One choice of several: read out as a radio button, chosen or not.
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = null, // the row handles it: one target, one announcement
            enabled = enabled,
            colors = RadioButtonDefaults.colors(selectedColor = Dtv.Accent, unselectedColor = Dtv.Muted),
        )
        Text(
            label,
            color = if (enabled) Color.White else Dtv.Muted,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        if (detail.isNotEmpty()) Text(detail, color = if (enabled) Dtv.TextSoft else Dtv.AccentText, fontSize = 14.sp)
    }
}
