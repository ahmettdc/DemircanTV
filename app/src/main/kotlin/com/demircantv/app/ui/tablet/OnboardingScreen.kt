package com.demircantv.app.ui.tablet

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv

/** Screen 25: first launch and adding a list. */
@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val existing by vm.playlist.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var mode by rememberSaveable { mutableIntStateOf(if (existing?.isFile == true) 1 else 0) }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "Ev listesi") }
    var url by rememberSaveable { mutableStateOf(existing?.takeIf { !it.isFile }?.source ?: "") }
    var fileUri by rememberSaveable { mutableStateOf(existing?.takeIf { it.isFile }?.source) }
    var fileLabel by rememberSaveable { mutableStateOf<String?>(null) }
    var refreshOnStart by rememberSaveable { mutableStateOf(existing?.refreshOnStart ?: true) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            fileUri = uri.toString()
            fileLabel = displayName(context, uri)
        }
    }

    val trimmed = url.trim()
    val urlOk = (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) && trimmed.length > 10
    val canSave = if (mode == 0) urlOk else fileUri != null

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = maxWidth >= 840.dp
        val brand: @Composable () -> Unit = { Brand() }
        val form: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .then(if (wide) Modifier.width(560.dp) else Modifier.fillMaxWidth())
                    .clip(RoundedCornerShape(20.dp))
                    .background(Dtv.Panel)
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Liste ekle", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                Segmented(
                    labels = listOf("Bağlantı", "Dosyadan", "Xtream · 3. aşama"),
                    selected = mode,
                    enabled = listOf(true, true, false),
                    onSelect = { mode = it },
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Liste adı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mode == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            label = { Text("M3U adresi") },
                            placeholder = { Text("http://…") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = { pasteInto(context)?.let { url = it } }, modifier = Modifier.height(56.dp)) {
                            Text("Yapıştır")
                        }
                    }
                    if (urlOk) Text("✓ Adres geçerli görünüyor", color = Color(0xFF9FD3B0), fontSize = 15.sp)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Dtv.Ground)
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Cihazdaki .m3u veya .m3u8 dosyası", color = Dtv.TextSoft, fontSize = 16.sp)
                        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                            Text(fileLabel ?: if (fileUri != null) "Seçili dosya ✓" else "Dosya seç")
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { refreshOnStart = !refreshOnStart },
                ) {
                    Checkbox(
                        checked = refreshOnStart,
                        onCheckedChange = { refreshOnStart = it },
                        colors = CheckboxDefaults.colors(checkedColor = Dtv.Accent, checkmarkColor = Dtv.OnAccent),
                    )
                    Text("Her açılışta güncelle (düzenlemelerin korunur)", color = Dtv.Text, fontSize = 16.sp)
                }
                Button(
                    onClick = { vm.savePlaylist(name, if (mode == 0) trimmed else fileUri.orEmpty(), mode == 1, refreshOnStart) },
                    enabled = canSave,
                    colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text("Kaydet ve yükle", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        if (wide) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                Box(Modifier.weight(1f)) { brand() }
                form()
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                brand()
                form()
            }
        }
    }
}

@Composable
private fun Brand() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            buildAnnotatedString {
                append("Demircan")
                withStyle(SpanStyle(color = Dtv.Accent)) { append("TV") }
            },
            fontSize = 40.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
        )
        Text("Listeni ekle, hemen izle", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text(
            "M3U bağlantını yapıştır. Canlı kanallar, filmler ve diziler kendiliğinden ayrılır; aynı kanalın kaynakları birleşir.",
            fontSize = 18.sp,
            color = Dtv.TextSoft,
        )
        listOf("Listeyi ekle", "Yüklenir ve ayrılır", "İzlemeye başla").forEachIndexed { i, step ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (i == 0) Dtv.Accent else Color(0x14FFFFFF)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}", color = if (i == 0) Dtv.OnAccent else Dtv.Muted, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(14.dp))
                Text(step, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (i == 0) Color.White else Dtv.Muted)
            }
        }
        Text(
            "Liste adresi bu cihazda şifreli saklanır, hiçbir yere gönderilmez.",
            fontSize = 15.sp,
            color = Dtv.Muted,
        )
    }
}

@Composable
private fun Segmented(labels: List<String>, selected: Int, enabled: List<Boolean>, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Dtv.Ground)
            .padding(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) Color(0xFF2A343C) else Color.Transparent)
                    .clickable(enabled = enabled[i]) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        on -> Color.White
                        enabled[i] -> Dtv.TextSoft
                        else -> Color(0xFF6F7C85)
                    },
                )
            }
        }
    }
}

private fun pasteInto(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return null
    return item.coerceToText(context)?.toString()?.trim()?.ifEmpty { null }
}

private fun displayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
