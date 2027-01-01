package com.demircantv.app.ui.tablet

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demircantv.app.data.Backup
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.util.PasswordBox
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settings › Yedek: every setting to a file, and back. */
@Composable
internal fun BackupSection(vm: MainViewModel) {
    var withLists by rememberSaveable { mutableStateOf(false) }
    var password by rememberSaveable { mutableStateOf("") }
    var again by rememberSaveable { mutableStateOf("") }
    val tooShort = withLists && password.length < PasswordBox.MIN_PASSWORD
    val mismatch = withLists && again.isNotEmpty() && again != password
    val ready = !withLists || (!tooShort && again == password)
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            vm.exportBackup(uri, password.takeIf { withLists })
            password = ""
            again = ""
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.readBackup(uri) }

    Card {
        Text("Yedek al", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Favoriler, kendi kategorilerin, gizlediğin gruplar, kaynak sıraları, kaldığın yerler ve bütün ayarlar tek dosyaya yazılır. " +
                "Uygulamayı silip yeniden kurunca ya da başka bir cihazda geri yükleyebilirsin.",
            color = Dtv.Muted,
            fontSize = 15.sp,
        )
        Divider()
        SwitchRow(
            "Listeleri ve PIN'i de ekle",
            "Liste adresleri giriş bilgisi taşır: bir şifreyle kilitlenir. Dosyadan eklenen listeler yedeğe girmez.",
            withLists,
        ) { withLists = it }
        if (withLists) {
            PasswordField(password, "Yedek şifresi (en az ${PasswordBox.MIN_PASSWORD} karakter)", password.isNotEmpty() && tooShort) { password = it }
            PasswordField(again, "Şifre (tekrar)", mismatch) { again = it }
            if (mismatch) Text("İki şifre aynı değil.", color = Dtv.AccentText, fontSize = 14.sp)
            Text("Şifreyi unutursan listeler geri gelmez; diğer ayarlar yine yüklenir.", color = Dtv.Muted, fontSize = 14.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = outsideClick { create.launch("DemircanTV-yedek-${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())}.json") },
                enabled = ready && !vm.backupBusy,
                colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
            ) { Text("Yedek dosyası oluştur", fontWeight = FontWeight.ExtraBold) }
            if (vm.backupBusy) CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
        }
    }
    Card {
        Text("Geri yükle", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("Bir yedek dosyası seç; neler içerdiğini gösterip sorarız. Bu cihazdaki ayarların yerine geçer.", color = Dtv.Muted, fontSize = 15.sp)
        OutlinedButton(onClick = outsideClick { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Yedek dosyası seç") }
    }
    vm.backupNote?.let { Text(it, color = Dtv.TextSoft, fontSize = 15.sp) }
    vm.restoreCandidate?.let { RestoreDialog(vm, it) }
}

@Composable
private fun PasswordField(value: String, label: String, error: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(64)) },
        label = { Text(label) },
        singleLine = true,
        isError = error,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
    )
}

/** What the file holds, and its password when the lists are in it. */
@Composable
private fun RestoreDialog(vm: MainViewModel, s: Backup.Summary) {
    var password by rememberSaveable { mutableStateOf("") }
    val date = if (s.createdAt > 0) SimpleDateFormat("d MMMM yyyy HH:mm", Locale.forLanguageTag("tr")).format(Date(s.createdAt)) else "tarihi yok"
    AlertDialog(
        onDismissRequest = vm::cancelRestore,
        containerColor = Dtv.Panel,
        title = { Text("Yedek geri yüklensin mi?", color = Color.White, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$date · sürüm ${s.version.ifEmpty { "?" }}", color = Dtv.TextSoft, fontSize = 15.sp)
                Text("${favoritesText(s)} · ${s.categories} kendi kategori · ${s.progress} izleme kaydı", color = Color.White, fontSize = 15.sp)
                Text(
                    if (s.sealed) "${s.lists} liste ve PIN şifreli olarak yedekte. Şifreyi boş bırakırsan bu cihazdaki listeler kalır."
                    else "Yedekte liste ve PIN yok: bu cihazdakiler kalır.",
                    color = Dtv.Muted,
                    fontSize = 14.sp,
                )
                if (s.sealed) PasswordField(password, "Yedek şifresi", vm.restoreError != null) { password = it }
                vm.restoreError?.let { Text(it, color = Dtv.AccentText, fontSize = 14.sp) }
                Text("Favoriler, kategoriler ve ayarlar bu cihazdakilerin yerine geçer.", color = Dtv.Muted, fontSize = 14.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.restoreBackup(password.takeIf { s.sealed && it.isNotEmpty() }) }, enabled = !vm.backupBusy) {
                Text("Geri yükle", color = Dtv.AccentText, fontWeight = FontWeight.ExtraBold)
            }
        },
        dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("Vazgeç", color = Dtv.TextSoft) } },
    )
}

/** "Favoriler: 3 kanal, 2 film, 1 dizi", or "0 favori". */
internal fun favoritesText(s: Backup.Summary): String {
    val channels = s.favorites - s.favoriteMovies - s.favoriteSeries
    val parts = listOfNotNull(
        "$channels kanal".takeIf { channels > 0 },
        "${s.favoriteMovies} film".takeIf { s.favoriteMovies > 0 },
        "${s.favoriteSeries} dizi".takeIf { s.favoriteSeries > 0 },
    )
    return if (parts.isEmpty()) "0 favori" else "Favoriler: " + parts.joinToString(", ")
}
