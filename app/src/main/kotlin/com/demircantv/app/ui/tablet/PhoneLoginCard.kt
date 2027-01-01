package com.demircantv.app.ui.tablet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Handler
import java.net.InetAddress
import android.os.Looper
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.phone.PhoneForm
import com.demircantv.core.phone.PhoneLogin
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect

/**
 * The TV's Xtream form: a QR the phone reads to type the login there (see [PhoneForm]). Lives while
 * it is on screen; what the phone sends goes to [onLogin] on the main thread, into the form's fields.
 */
@Composable
internal fun PhoneLoginCard(onLogin: (PhoneLogin) -> Unit) {
    val latest by rememberUpdatedState(onLogin)
    var url by remember { mutableStateOf<String?>(null) }
    var started by remember { mutableStateOf(false) }
    var received by remember { mutableStateOf(false) }
    val main = remember { Handler(Looper.getMainLooper()) }
    val form = remember {
        PhoneForm(onLogin = { login ->
            main.post {
                received = true
                latest(login)
            }
        })
    }
    LaunchedEffect(form) {
        url = withContext(Dispatchers.IO) { runCatching { form.start(phoneFormAddress()) }.getOrNull() }
        started = true
    }
    DisposableEffect(form) { onDispose { form.close() } }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x0FFFFFFF)).padding(14.dp),
    ) {
        url?.let { Qr(it, Modifier.size(132.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Telefonla gir", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            when {
                received -> Text("✓ Telefondan geldi. Bilgileri kontrol et, sonra \"Kaydet ve yükle\".", color = Color(0xFF9FD3B0), fontSize = 14.sp)
                url != null -> Text("QR kodu telefonun kamerasıyla okut, bilgileri telefondan yaz. Telefon ile TV aynı ağda olmalı.", color = Dtv.TextSoft, fontSize = 14.sp)
                started -> Text("Ev ağı bulunamadı: TV Wi-Fi'ye ya da kabloya bağlı olmalı.", color = Dtv.AccentText, fontSize = 14.sp)
                else -> Text("Hazırlanıyor…", color = Dtv.Muted, fontSize = 14.sp)
            }
            url?.let { Text(it, color = Dtv.Muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace) }
        }
    }
}

/** Where the phone form listens: the home-network address; a test machine may have none, so tests set it. */
internal var phoneFormAddress: () -> InetAddress? = { PhoneForm.lanAddress() }

/** Dark modules on white, with the quiet zone the readers need. */
@Composable
private fun Qr(text: String, modifier: Modifier) {
    val matrix = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
    }
    Canvas(modifier.background(Color.White).semantics { contentDescription = "Telefonla giriş QR kodu" }) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}
