package com.demircantv.app.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.data.startsAtText
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import kotlinx.coroutines.delay

/**
 * Over every screen, at the top: a reminder that came while the app was in front (a TV often shows no
 * pop-up notification), and short notes such as a reminded channel that is not in the list.
 */
@Composable
fun ReminderBanner(vm: MainViewModel) {
    if (vm.inPictureInPicture) return
    val due by vm.dueReminder.collectAsStateWithLifecycle()
    val notice = vm.notice
    val reminder = due
    if (reminder == null && notice == null) return
    if (reminder != null) {
        // Nothing to open once the programme is over.
        LaunchedEffect(reminder) {
            delay((reminder.stop - System.currentTimeMillis()).coerceAtLeast(0L))
            vm.dismissDueReminder(reminder)
        }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.TopCenter) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (reminder != null) {
                Note {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(
                            reminder.title.ifEmpty { reminder.channelName },
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("${reminder.channelName} · ${startsAtText(reminder.start)}", color = Dtv.TextSoft, fontSize = 15.sp)
                    }
                    Button(
                        onClick = { vm.openDueReminder(reminder) },
                        colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                    ) { Text("Aç", fontWeight = FontWeight.ExtraBold) }
                    OutlinedButton(onClick = { vm.dismissDueReminder(reminder) }) { Text("Kapat") }
                }
            }
            if (notice != null) {
                Note {
                    Text(notice, color = Dtv.TextSoft, fontSize = 16.sp, modifier = Modifier.weight(1f, fill = false))
                    OutlinedButton(onClick = vm::dismissNotice) { Text("Tamam") }
                }
            }
        }
    }
}

@Composable
private fun Note(content: @Composable RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .widthIn(max = 760.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Dtv.PanelHigh)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        content = content,
    )
}
