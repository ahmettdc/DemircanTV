package com.demircantv.app.ui.tablet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.data.ListTransfer
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv

/** The TV's side: "Tabletten liste al". Listens while it is open; shows the six digits when a tablet connects. */
@Composable
fun ReceiveListsDialog(vm: MainViewModel) {
    if (!vm.receiveOpen) return
    val state by vm.transfer.receive.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        vm.transfer.startReceiving()
        onDispose { vm.transfer.stopReceiving() }
    }
    val close = { vm.receiveOpen = false }
    AlertDialog(
        onDismissRequest = close,
        containerColor = Dtv.Panel,
        title = { Text("Tabletten liste al", color = Color.White, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val s = state) {
                    ListTransfer.Receive.Off -> CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(28.dp))
                    ListTransfer.Receive.NoNetwork -> Text("Ev ağı bulunamadı: TV Wi-Fi'ye ya da kabloya bağlı olmalı.", color = Dtv.AccentText, fontSize = 16.sp)
                    is ListTransfer.Receive.Waiting -> {
                        Text("Tablette DemircanTV'yi aç: Ayarlar › Listeler › TV'ye gönder. Bu TV listede çıkar; çıkmazsa adresi elle yaz:", color = Dtv.TextSoft, fontSize = 16.sp)
                        Text(s.address, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        s.note?.let { Text(it, color = Dtv.AccentText, fontSize = 14.sp) }
                    }
                    is ListTransfer.Receive.Code -> {
                        Text("Tablete bu kodu yaz:", color = Dtv.TextSoft, fontSize = 16.sp)
                        Text(
                            s.code.chunked(3).joinToString(" "),
                            color = Color.White,
                            fontSize = 48.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text("Kod yalnız bu bağlantı için; listeler şifreli gelir.", color = Dtv.Muted, fontSize = 13.sp)
                    }
                    is ListTransfer.Receive.Received -> Text(
                        if (s.names.isEmpty()) "Gelen listeler bu TV'de zaten var." else "Alındı: ${s.names.joinToString()}",
                        color = Color(0xFF9FD3B0),
                        fontSize = 17.sp,
                    )
                    ListTransfer.Receive.Locked -> {
                        Text("Üç kez yanlış kod denendi; dinleme durdu.", color = Dtv.AccentText, fontSize = 16.sp)
                        OutlinedButton(onClick = vm.transfer::startReceiving) { Text("Yeniden başlat") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(if (state is ListTransfer.Receive.Received) "Tamam" else "Kapat") } },
    )
}

/** The tablet's side: "TV'ye gönder". Finds the TVs listening, or takes an address; then the TV's six digits. */
@Composable
fun SendListsDialog(vm: MainViewModel) {
    if (!vm.sendOpen) return
    val state by vm.transfer.send.collectAsStateWithLifecycle()
    val found by vm.transfer.found.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        vm.transfer.startLooking()
        onDispose { vm.transfer.stopSending() }
    }
    var address by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val close = { vm.sendOpen = false }
    AlertDialog(
        onDismissRequest = close,
        containerColor = Dtv.Panel,
        title = { Text("Listeleri TV'ye gönder", color = Color.White, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val s = state) {
                    ListTransfer.Send.Off, ListTransfer.Send.Looking -> {
                        Text("TV'de Ayarlar › Listeler › Tabletten liste al'ı aç. TV burada çıkar:", color = Dtv.TextSoft, fontSize = 15.sp)
                        if (found.isEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text("TV aranıyor…", color = Dtv.Muted, fontSize = 14.sp)
                            }
                        }
                        found.forEach { tv ->
                            Button(
                                onClick = { vm.transfer.sendTo(tv.name, tv.host, tv.port) },
                                colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(tv.name, fontWeight = FontWeight.Bold) }
                        }
                        Text("Çıkmazsa TV'de yazan adresi gir:", color = Dtv.Muted, fontSize = 14.sp)
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            label = { Text("Adres (ör. 192.168.1.20:41234)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val parsed = ListTransfer.parseAddress(address)
                        OutlinedButton(onClick = { parsed?.let { (h, p) -> vm.transfer.sendTo(h, h, p) } }, enabled = parsed != null) { Text("Bu adrese gönder") }
                    }
                    is ListTransfer.Send.Connecting -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("${s.tv} ile bağlantı kuruluyor…", color = Dtv.TextSoft, fontSize = 15.sp)
                    }
                    is ListTransfer.Send.AskCode -> {
                        Text(
                            if (s.attempt == 1) "TV ekranındaki 6 haneli kodu yaz:" else "Kod tutmadı (${s.attempt}/3). TV'deki kodu yeniden yaz:",
                            color = if (s.attempt == 1) Dtv.TextSoft else Dtv.AccentText,
                            fontSize = 15.sp,
                        )
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it.filter(Char::isDigit).take(6) },
                            label = { Text("Kod") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 24.sp, fontFamily = FontFamily.Monospace),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                vm.transfer.submitCode(code)
                                code = ""
                            },
                            enabled = code.length == 6,
                            colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                        ) { Text("Gönder", fontWeight = FontWeight.ExtraBold) }
                    }
                    ListTransfer.Send.Sent -> Text("Listeler TV'ye gönderildi.", color = Color(0xFF9FD3B0), fontSize = 17.sp)
                    is ListTransfer.Send.Failed -> {
                        Text(s.message, color = Dtv.AccentText, fontSize = 15.sp)
                        OutlinedButton(onClick = vm.transfer::startLooking) { Text("Yeniden dene") }
                    }
                }
                Text("Liste dosyaları (cihazdan seçilenler) gönderilmez; adresler ve Xtream hesapları gider, şifreli.", color = Dtv.Muted, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(if (state == ListTransfer.Send.Sent) "Tamam" else "Kapat") } },
    )
}
