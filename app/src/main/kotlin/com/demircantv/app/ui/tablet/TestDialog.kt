package com.demircantv.app.ui.tablet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv

/** The connection test's report: live while it runs, then copyable (it holds no account details). */
@Composable
fun TestDialog(vm: MainViewModel) {
    val report by vm.test.collectAsStateWithLifecycle()
    val current = report ?: return
    val context = LocalContext.current
    val scroll = rememberScrollState()
    LaunchedEffect(current.lines.size) { scroll.animateScrollTo(scroll.maxValue) }
    Dialog(onDismissRequest = vm::closeTest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .widthIn(max = 900.dp)
                .padding(24.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF161D22))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Bağlantı testi", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                if (current.running) CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
            }
            Text(
                if (current.running) "Sürüyor: istekler arasında birkaç saniye bekleniyor, bir dakika kadar sürebilir."
                else "Kullanıcı adı ve şifre raporda yok; kopyalayıp paylaşabilirsin.",
                color = Dtv.TextSoft,
                fontSize = 14.sp,
            )
            SelectionContainer(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0B1013))
                    .verticalScroll(scroll)
                    .padding(14.dp),
            ) {
                Text(current.lines.joinToString("\n"), color = Color(0xFFD7DEE2), fontSize = 13.sp, fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("DemircanTV bağlantı testi", current.lines.joinToString("\n")))
                        Toast.makeText(context, "Rapor kopyalandı", Toast.LENGTH_SHORT).show()
                    },
                    enabled = current.lines.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                ) { Text("Kopyala", fontWeight = FontWeight.ExtraBold) }
                OutlinedButton(
                    onClick = outsideClick("Bu cihazda raporu paylaşacak uygulama yok.") {
                        val send = Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "DemircanTV bağlantı testi")
                            .putExtra(Intent.EXTRA_TEXT, current.lines.joinToString("\n"))
                        context.startActivity(Intent.createChooser(send, "Raporu paylaş"))
                    },
                    enabled = current.lines.isNotEmpty() && !current.running,
                ) { Text("Paylaş") }
                OutlinedButton(onClick = vm::closeTest) { Text(if (current.running) "Durdur" else "Kapat") }
            }
        }
    }
}
