package com.demircantv.app.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demircantv.app.R
import com.demircantv.app.player.PlayerController
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv

/** Room the mini player takes at the bottom: lists add it as padding so their last rows stay reachable. */
val LocalBottomInset = compositionLocalOf { 0.dp }

internal val MINI_PLAYER_SPACE: Dp = 236.dp

/**
 * Screen 22's mini player: the live channel keeps playing in a corner while films, series or
 * settings are open. Tap the picture for full screen; ✕ stops it.
 */
@Composable
fun BoxScope.MiniPlayer(vm: MainViewModel, ui: PlayerController.Ui) {
    Column(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .safeDrawingPadding()
            .padding(16.dp)
            .width(300.dp)
            .shadow(12.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(Dtv.PanelHigh),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
                .semantics { contentDescription = "Tam ekran: ${ui.title}" }
                .clickable { vm.openFullscreen() },
            contentAlignment = Alignment.Center,
        ) {
            VideoSurface(vm.player.player, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().clickable { vm.openFullscreen() }) // the video view would take the touch
            Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { LiveBadge() }
            when {
                ui.error != null -> Text("Yayın açılamadı", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                ui.buffering -> CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(32.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp)) {
            Text(
                ui.title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // Loading counts as playing, as in the full-screen player: the button pauses then.
            IconButton(onClick = vm.player::togglePause, modifier = Modifier.size(48.dp)) {
                Icon(
                    painterResource(if (ui.showsPause) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (ui.showsPause) "Duraklat" else "Oynat",
                    tint = Color.White,
                )
            }
            IconButton(onClick = vm::stopPlayback, modifier = Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = "Yayını kapat", tint = Dtv.TextSoft)
            }
        }
    }
}
