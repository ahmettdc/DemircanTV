package com.demircantv.app.ui.tablet

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.demircantv.app.data.SourceKind
import com.demircantv.app.data.XtreamAccount
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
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

    val saved = existing?.xtream
    var mode by rememberSaveable {
        mutableIntStateOf(
            when (existing?.kind) {
                SourceKind.FILE -> 1
                SourceKind.XTREAM -> 2
                else -> 0
            },
        )
    }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "Ev listesi") }
    var url by rememberSaveable { mutableStateOf(existing?.takeIf { it.kind == SourceKind.URL }?.source ?: "") }
    var server by rememberSaveable { mutableStateOf(saved?.server ?: "") }
    var user by rememberSaveable { mutableStateOf(saved?.user ?: "") }
    var pass by rememberSaveable { mutableStateOf(saved?.pass ?: "") }
    var showPass by rememberSaveable { mutableStateOf(false) }
    // A whole M3U or stream address pasted into the server field fills in the login too.
    val takeServer: (String) -> Unit = { text ->
        server = text
        XtreamAccount.parseInput(text)?.let { input ->
            if (input.user != null && input.pass != null) {
                server = input.server
                user = input.user
                pass = input.pass
            }
        }
    }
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
    val serverInput = XtreamAccount.parseInput(server)
    val canSave = when (mode) {
        0 -> urlOk
        1 -> fileUri != null
        else -> serverInput != null && user.isNotBlank() && pass.isNotBlank()
    }

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        // Side by side only with room for both: in split screen (about 920 dp) the brand column got crushed.
        val wide = maxWidth >= 1100.dp
        val fullHeight = maxHeight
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
                    labels = listOf("Bağlantı", "Dosyadan", "Xtream"),
                    selected = mode,
                    enabled = listOf(true, true, true),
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
                } else if (mode == 2) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = server,
                            onValueChange = takeServer,
                            label = { Text("Sunucu adresi") },
                            placeholder = { Text("http://sunucu-adresi:8080") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = { pasteInto(context)?.let(takeServer) }, modifier = Modifier.height(56.dp)) {
                            Text("Yapıştır")
                        }
                    }
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it },
                        label = { Text("Kullanıcı adı") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Şifre") },
                        singleLine = true,
                        visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            TextButton(onClick = { showPass = !showPass }) { Text(if (showPass) "Gizle" else "Göster") }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        serverInput?.let { "✓ Sunucu: ${it.server}" }
                            ?: "Sağlayıcının verdiği M3U bağlantısını sunucu alanına yapıştırırsan kullanıcı adı ve şifre kendiliğinden dolar.",
                        color = if (serverInput != null) Color(0xFF9FD3B0) else Dtv.Muted,
                        fontSize = 15.sp,
                    )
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
                    onClick = {
                        when (mode) {
                            0 -> vm.savePlaylist(name, trimmed, SourceKind.URL, refreshOnStart)
                            1 -> vm.savePlaylist(name, fileUri.orEmpty(), SourceKind.FILE, refreshOnStart)
                            else -> serverInput?.let { vm.saveXtream(name, it.server, user, pass, refreshOnStart) }
                        }
                    },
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
                // Scrolls when the keyboard or a short window leaves too little height for the form.
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(min = fullHeight).padding(vertical = 24.dp),
                    verticalArrangement = Arrangement.Center,
                ) { form() }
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
            "M3U bağlantını yapıştır ya da Xtream hesabınla gir. Canlı kanallar, filmler ve diziler ayrılır; aynı kanalın kaynakları birleşir.",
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
            "Liste adresi ve giriş bilgileri bu cihazda şifreli saklanır; yalnızca sağlayıcının sunucusuna gider.",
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
