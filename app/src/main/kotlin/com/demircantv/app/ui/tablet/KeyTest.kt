package com.demircantv.app.ui.tablet

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.RemoteKeys
import com.demircantv.app.ui.theme.Dtv

/** One press of a key: its repeats while held, and whether it was let go. */
internal data class KeyPress(val code: Int, val scanCode: Int, val repeats: Int = 0, val held: Boolean = true)

/**
 * The remote's keys as they come, one row a press. Keeps every key but the system's (volume, Home,
 * power...); Back is kept once, a second Back within [BACK_AGAIN_MS] leaves.
 */
internal class KeyLog(private val max: Int = 6) {
    val presses = mutableStateListOf<KeyPress>()
    /** Every key seen, in the order first pressed. */
    val seen = mutableStateListOf<Int>()
    private var backAt = -BACK_AGAIN_MS

    /** True when the event is kept from the rest of the app. */
    fun onKey(event: KeyEvent, now: Long = SystemClock.uptimeMillis()): Boolean {
        val code = event.keyCode
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                presses.add(0, KeyPress(code, event.scanCode))
                while (presses.size > max) presses.removeAt(presses.lastIndex)
                if (code !in seen) seen += code
            } else {
                update(code) { it.copy(repeats = event.repeatCount) }
            }
            KeyEvent.ACTION_UP -> update(code) { it.copy(held = false) }
        }
        return when {
            RemoteKeys.isSystem(code) -> false
            code != KeyEvent.KEYCODE_BACK -> true
            event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0 -> false
            else -> {
                val again = now - backAt < BACK_AGAIN_MS
                backAt = now
                !again
            }
        }
    }

    private fun update(code: Int, change: (KeyPress) -> KeyPress) {
        val i = presses.indexOfFirst { it.code == code && it.held }
        if (i >= 0) presses[i] = change(presses[i])
    }

    companion object {
        const val BACK_AGAIN_MS = 2_000L
    }
}

/** Ayarlar › Hakkında › Tuş testi: what the TV's remote sends, the screen's modes, a file picker. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeyTestSection(vm: MainViewModel, close: () -> Unit) {
    val log = remember { KeyLog() }
    DisposableEffect(vm) {
        val stop = vm.keys.listen(log::onKey)
        onDispose {
            stop()
            vm.keyTestOpen = false
        }
    }
    BackHandler(onBack = close)
    val forced by vm.forceTvUi.collectAsStateWithLifecycle()
    val display = LocalView.current.display
    val context = LocalContext.current
    val pickers = remember { filePickers(context) }

    SectionTitle("Tuş testi", close)
    BoxWithConstraints {
        // Side by side on the TV's 960 dp: the arrows are the test's, so the page cannot scroll there.
        val wide = maxWidth >= 640.dp
        val keys: @Composable ColumnScope.() -> Unit = {
            Card {
                Text("Her tuşa bir kez bas, sonra ekran görüntüsü al. Çıkış: Geri'ye iki kez bas.", color = Dtv.TextSoft, fontSize = 14.sp)
                if (log.presses.isEmpty()) Text("Henüz tuş yok.", color = Dtv.Muted, fontSize = 14.sp)
                log.presses.forEach { KeyRow(it) }
            }
            Card {
                Text("Basılan tuşlar (${log.seen.size})", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    log.seen.forEach { Chip("${RemoteKeys.label(it)} $it") }
                }
            }
        }
        val device: @Composable ColumnScope.() -> Unit = {
            Card {
                Text("Görüntü modları", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (display == null) {
                    Text("Ekran okunamadı.", color = Dtv.Muted, fontSize = 14.sp)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        displayModes(display).forEach { Chip(it) }
                    }
                }
            }
            Card {
                Text("Dosya seçici", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(if (pickers.isEmpty()) "Yok: liste dosyası bu cihazda seçilemez." else "Var: ${pickers.joinToString()}", color = Dtv.TextSoft, fontSize = 14.sp)
                Text(
                    "TV: ${if (vm.isTvDevice) "evet (Android TV)" else "hayır"} · Kumanda davranışı: ${if (vm.isTvDevice || forced) "açık" else "kapalı"}",
                    color = Dtv.TextSoft,
                    fontSize = 14.sp,
                )
                if (!vm.isTvDevice) {
                    SwitchRow("TV arayüzünü zorla", "Tablette TV'nin kumanda davranışını dene (hareket tanıtımı çıkmaz).", forced) { vm.setForceTvUi(it) }
                }
            }
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp), content = keys)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp), content = device)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                keys()
                device()
            }
        }
    }
}

@Composable
private fun KeyRow(p: KeyPress) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(RemoteKeys.label(p.code), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(110.dp), maxLines = 1)
        Text(
            "key ${p.code} · scan ${p.scanCode} · tekrar ${p.repeats}${if (p.held) " · basılı" else ""}",
            color = Dtv.TextSoft,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

@Composable
private fun Chip(text: String) {
    Text(
        text,
        color = Dtv.TextSoft,
        fontSize = 13.sp,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x14FFFFFF)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** "3840×2160 50 Hz", the mode in use marked, largest and fastest first. */
internal fun displayModes(display: Display): List<String> {
    val current = display.mode.modeId
    return display.supportedModes
        .sortedWith(compareByDescending<Display.Mode> { it.physicalWidth }.thenByDescending { it.physicalHeight }.thenByDescending { it.refreshRate })
        .map { m ->
            val hz = m.refreshRate.let { if (it % 1f == 0f) "${it.toInt()}" else String.format(java.util.Locale.ROOT, "%.3f", it) }
            "${m.physicalWidth}×${m.physicalHeight} $hz Hz${if (m.modeId == current) " ✓" else ""}"
        }
}

/** The apps that could pick a list file (the manifest's <queries> lets them be seen). */
internal fun filePickers(context: Context): List<String> {
    val pm = context.packageManager
    return listOf(
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
        Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
    ).flatMap { intent ->
        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }
    }.distinct()
}
