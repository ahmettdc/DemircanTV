package com.demircantv.app.ui.tablet

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.data.Updater
import com.demircantv.app.ui.HomeTab
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.theme.Dtv
import java.text.NumberFormat
import java.util.Locale

/** Where a fresh start begins: Canlı TV, Filmler or Diziler. */
@Composable
fun StartScreen(vm: MainViewModel) {
    val library by vm.library.collectAsStateWithLifecycle()
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val update by vm.updater.state.collectAsStateWithLifecycle()
    val stats = library?.stats
    val number = NumberFormat.getIntegerInstance(Locale.forLanguageTag("tr"))
    fun count(n: Int?, word: String) = n?.let { "${number.format(it)} $word" } ?: ""

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = maxWidth > maxHeight && maxWidth >= 720.dp
        // With room, the cards sit in the middle of the screen; short (split screen), the page scrolls.
        val roomy = wide && maxHeight >= 560.dp
        Column(
            Modifier.fillMaxSize().then(if (roomy) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildAnnotatedString {
                        append("Demircan")
                        withStyle(SpanStyle(color = Dtv.Accent)) { append("TV") }
                    },
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { vm.chooseStart(HomeTab.SETTINGS) }, modifier = Modifier.size(56.dp)) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Ayarlar", tint = Dtv.TextSoft)
                    }
                    if (update is Updater.State.Ready) {
                        Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(10.dp).clip(CircleShape).background(Dtv.Accent))
                    }
                }
            }
            if (roomy) Spacer(Modifier.weight(1f)) else if (wide) Spacer(Modifier.height(8.dp))
            Text("Ne izleyelim?", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            val cards: List<@Composable (Modifier) -> Unit> = listOf(
                { m -> StartCard(R.drawable.ic_tv, "Canlı TV", count(stats?.channels, "kanal"), m) { vm.chooseStart(HomeTab.LIVE) } },
                { m -> StartCard(R.drawable.ic_movie, "Filmler", count(stats?.movies, "film"), m) { vm.chooseStart(HomeTab.MOVIES) } },
                { m -> StartCard(R.drawable.ic_series, "Diziler", count(stats?.series, "dizi"), m) { vm.chooseStart(HomeTab.SERIES) } },
            )
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    cards.forEach { it(Modifier.weight(1f).heightIn(min = if (roomy) 300.dp else 200.dp)) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(max = 640.dp)) {
                    cards.forEach { it(Modifier.fillMaxWidth().heightIn(min = 120.dp)) }
                }
            }
            if (roomy) Spacer(Modifier.weight(1.4f))
            playlist?.let {
                Text("Liste: ${it.name}", color = Dtv.Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun StartCard(@DrawableRes icon: Int, title: String, count: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Dtv.Panel)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(Dtv.AccentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = Dtv.Accent, modifier = Modifier.size(38.dp))
        }
        Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        if (count.isNotEmpty()) Text(count, color = Dtv.TextSoft, fontSize = 17.sp)
    }
}
