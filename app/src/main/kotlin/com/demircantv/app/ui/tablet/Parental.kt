package com.demircantv.app.ui.tablet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.SettingsSection
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.classify.ContentType
import com.demircantv.core.library.Library
import com.demircantv.core.library.PinCode
import com.demircantv.core.util.Search

/** Asks for the PIN when something locked is opened (or a locked setting changed). */
@Composable
fun PinDialog(vm: MainViewModel) {
    val request = vm.pinRequest ?: return
    var pin by remember(request) { mutableStateOf("") }
    var error by remember(request) { mutableStateOf<String?>(null) }
    val submit: (String) -> Unit = { entered ->
        error = when (vm.submitPin(entered)) {
            MainViewModel.PinResult.OPEN -> null
            MainViewModel.PinResult.WRONG -> "PIN yanlış. Yeniden dene."
            MainViewModel.PinResult.WAIT -> "Çok fazla yanlış deneme. Yarım dakika bekle."
        }
        if (error != null) pin = ""
    }
    AlertDialog(
        onDismissRequest = vm::cancelPin,
        containerColor = Dtv.Panel,
        icon = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null, tint = Dtv.Accent) },
        title = { Text("PIN gir", color = Color.White, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(request.message, color = Dtv.TextSoft, fontSize = 16.sp)
                PinField(pin, "PIN", error != null) {
                    pin = it
                    if (it.isNotEmpty()) error = null
                    if (it.length == PinCode.LENGTH) submit(it)
                }
                error?.let { Text(it, color = Dtv.AccentText, fontSize = 14.sp) }
            }
        },
        confirmButton = { TextButton(onClick = { submit(pin) }, enabled = pin.length == PinCode.LENGTH) { Text("Aç") } },
        dismissButton = { TextButton(onClick = vm::cancelPin) { Text("Vazgeç") } },
    )
}

@Composable
private fun PinField(value: String, label: String, error: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(text.filter { it in '0'..'9' }.take(PinCode.LENGTH)) },
        label = { Text(label) },
        singleLine = true,
        isError = error,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A new PIN, typed twice. */
@Composable
private fun SetPinDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    var first by rememberSaveable { mutableStateOf("") }
    var second by rememberSaveable { mutableStateOf("") }
    val mismatch = second.length == PinCode.LENGTH && first != second
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dtv.Panel,
        title = { Text("Yeni PIN", color = Color.White, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("4 rakam. Kilitli bir grubu açarken ve bu ayarları değiştirirken sorulur.", color = Dtv.TextSoft, fontSize = 15.sp)
                PinField(first, "Yeni PIN", false) { first = it }
                PinField(second, "Yeni PIN (tekrar)", mismatch) { second = it }
                if (mismatch) Text("İki PIN aynı değil.", color = Dtv.AccentText, fontSize = 14.sp)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (vm.setPin(first)) onDismiss() },
                enabled = PinCode.isValid(first) && first == second,
            ) { Text("Kaydet") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/**
 * Settings › Ebeveyn kilidi: the PIN, the locked groups, whether they are listed at all. A list of
 * its own (not inside the settings page's scroll): a list can have thousands of groups, and only
 * the rows on screen are drawn.
 */
@Composable
internal fun ParentalSection(vm: MainViewModel, lib: Library, back: (() -> Unit)?, modifier: Modifier) {
    val p by vm.parental.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    var settingPin by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val custom = cats?.custom.orEmpty()
    val sections = remember(lib, custom) {
        listOf(
            "Canlı" to custom + lib.groups.filter { it.type == ContentType.LIVE && it.name !in custom }.map { it.name },
            "Filmler" to lib.groups.filter { it.type == ContentType.MOVIE }.map { it.name },
            "Diziler" to lib.groups.filter { it.type == ContentType.SERIES }.map { it.name },
        )
    }
    val shownSections = remember(sections, query) {
        val words = Search.words(query)
        if (words.isEmpty()) sections else sections.map { (title, names) -> title to names.filter { Search.matches(words, Search.text(listOf(it))) } }
    }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 20.dp + LocalBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "\u0000title") { SectionTitle(SettingsSection.PARENTAL.title, back) }
        item(key = "\u0000pin") {
            Box(Modifier.padding(top = 10.dp)) {
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("PIN", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(
                                if (p.hasPin) "Ayarlandı. Kilitli gruplarda oynatmadan önce sorulur."
                                else "Ayarlanmadı. Önce 4 haneli bir PIN koy, sonra kilitlenecek grupları seç.",
                                color = Dtv.Muted,
                                fontSize = 14.sp,
                            )
                        }
                        Text(if (p.hasPin) "Ayarlandı" else "Ayarlanmadı", color = Dtv.AccentText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!p.hasPin) {
                            Button(onClick = { settingPin = true }, colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent)) {
                                Text("PIN koy", fontWeight = FontWeight.ExtraBold)
                            }
                        } else {
                            OutlinedButton(onClick = { vm.requirePin("PIN'i değiştirmek için şimdikini gir.") { settingPin = true } }) { Text("PIN'i değiştir") }
                            OutlinedButton(onClick = { vm.requirePin("PIN'i kaldırmak için gir.") { confirmRemove = true } }) { Text("PIN'i kaldır") }
                        }
                    }
                }
            }
        }
        if (!p.hasPin) {
            item(key = "\u0000nopin") {
                Text("PIN koymadan kilit çalışmaz: kilitli grup olmaz, hiçbir şey sorulmaz.", color = Dtv.Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
            }
        } else if (vm.needsPin) {
            item(key = "\u0000closed") {
                Box(Modifier.padding(top = 10.dp)) {
                    Card {
                        Text("Kilitli gruplar: ${p.locked.size}", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        if (p.locked.isNotEmpty()) Text(p.locked.sorted().joinToString(" · "), color = Dtv.Muted, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text("Değiştirmek için PIN gir.", color = Dtv.TextSoft, fontSize = 15.sp)
                        OutlinedButton(onClick = { vm.requirePin("Ebeveyn kilidi ayarları için PIN gir.") {} }) {
                            Icon(painterResource(R.drawable.ic_lock), null, modifier = Modifier.size(18.dp))
                            Text("PIN gir", modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        } else {
            item(key = "\u0000open") {
                Box(Modifier.padding(top = 10.dp)) {
                    Card {
                        SwitchRow(
                            "Kilitliler listede görünmesin",
                            "Kilitli kanallar, filmler ve diziler aramada da çıkmaz. PIN girilince görünür.",
                            p.hideLocked,
                        ) { vm.setHideLocked(it) }
                        Divider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "PIN bu oturumda girildi: kilitler açık. Uygulama arka plana geçince kendiliğinden kapanır.",
                                color = Dtv.Muted,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f).padding(end = 10.dp),
                            )
                            OutlinedButton(onClick = vm::lockNow) { Text("Şimdi kilitle") }
                        }
                    }
                }
            }
            lockList(vm, shownSections, custom.toSet(), p.locked, query, total = sections.sumOf { it.second.size }) { query = it }
        }
    }

    if (settingPin) SetPinDialog(vm) { settingPin = false }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            containerColor = Dtv.Panel,
            title = { Text("PIN kaldırılsın mı?", color = Color.White, fontWeight = FontWeight.ExtraBold) },
            text = { Text("Bütün kilitler de kalkar; kilitli gruplar herkese açılır.", color = Dtv.TextSoft) },
            confirmButton = { TextButton(onClick = { vm.removePin(); confirmRemove = false }) { Text("Kaldır") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Vazgeç") } },
        )
    }
}

/** Every group with a tick: live (the user's own categories first), films, series. One row each, drawn as it scrolls in. */
private fun LazyListScope.lockList(
    vm: MainViewModel,
    sections: List<Pair<String, List<String>>>,
    custom: Set<String>,
    locked: Set<String>,
    query: String,
    total: Int,
    onQuery: (String) -> Unit,
) {
    item(key = "\u0000lock-head") {
        Column(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Kilitli gruplar · ${locked.size}", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "İşaretlenen grupta oynatmadan önce PIN sorulur. Kanal başka bir grupta da olsa kilitli kalır.",
                color = Dtv.Muted,
                fontSize = 14.sp,
            )
            if (total > 12) SearchField(query, onQuery, "Grup ara", Modifier.fillMaxWidth())
        }
    }
    sections.forEach { (title, names) ->
        if (names.isEmpty()) return@forEach
        item(key = "\u0000lock:$title") {
            Text(title, color = Dtv.TextSoft, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
        }
        items(names, key = { "$title:$it" }) { name ->
            CheckRow(name in locked, onToggle = { vm.setLocked(name, it) }) {
                Text(name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (name in custom) Text("kendi kategorin", color = Dtv.AccentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
