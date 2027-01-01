package com.demircantv.app.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demircantv.app.R
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import kotlinx.coroutines.delay

private val CHOICES = listOf(15, 30, 45, 60, 90, 120)

/** Whole minutes until [at], counted up (59 s left is "1 dk"); read again every few seconds. */
@Composable
internal fun rememberMinutesLeft(at: Long?): Long? {
    if (at == null) return null
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(at) {
        while (true) {
            now = System.currentTimeMillis()
            delay(5_000)
        }
    }
    return ((at - now).coerceAtLeast(0) + 59_999) / 60_000
}

/** "Uyku · 23 dk" beside the title while the sleep timer runs; a tap opens its choices. */
@Composable
internal fun SleepPill(vm: MainViewModel) {
    val left = rememberMinutesLeft(vm.sleepAt) ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x99000000))
            .clickable(role = Role.Button) { vm.sleepDialogOpen = true }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null, tint = Dtv.Accent, modifier = Modifier.size(16.dp))
        Text("Uyku · $left dk", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/** The sleep timer's choices: playback stops after the time chosen. */
@Composable
fun SleepDialog(vm: MainViewModel) {
    if (!vm.sleepDialogOpen) return
    val left = rememberMinutesLeft(vm.sleepAt)
    fun choose(minutes: Int?) {
        vm.setSleepTimer(minutes)
        vm.sleepDialogOpen = false
    }
    AlertDialog(
        onDismissRequest = { vm.sleepDialogOpen = false },
        containerColor = Dtv.Panel,
        icon = { Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null, tint = Dtv.Accent) },
        title = { Text("Uyku zamanlayıcısı", color = Color.White, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    if (left != null) "Yayın $left dakika sonra duracak. Yeni bir süre seçebilir ya da kapatabilirsin."
                    else "Seçtiğin süre dolunca yayın durur, ekran kendiliğinden kapanabilir. Film kaldığın yerde kalır.",
                    color = Dtv.TextSoft,
                    fontSize = 15.sp,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CHOICES.forEach { minutes ->
                        OutlinedButton(onClick = { choose(minutes) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (minutes % 60 == 0) "${minutes / 60} sa" else "$minutes dk", fontSize = 16.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (left != null) {
                TextButton(onClick = { choose(null) }) { Text("Zamanlayıcıyı kapat", color = Dtv.AccentText) }
            }
        },
        dismissButton = {
            TextButton(onClick = { vm.sleepDialogOpen = false }) { Text("Vazgeç", color = Dtv.TextSoft) }
        },
    )
}

/** The timer's last minute, over every screen: more time, or off. */
@Composable
fun SleepWarning(vm: MainViewModel) {
    if (!vm.sleepWarning) return
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Dtv.Panel)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null, tint = Dtv.Accent)
                Text("Yayın 1 dakika içinde duracak", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { vm.setSleepTimer(15) },
                    colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                ) { Text("15 dk uzat", fontWeight = FontWeight.ExtraBold) }
                OutlinedButton(onClick = { vm.setSleepTimer(null) }) { Text("Zamanlayıcıyı kapat") }
            }
        }
    }
}
