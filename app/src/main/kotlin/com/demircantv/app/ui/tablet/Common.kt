package com.demircantv.app.ui.tablet

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import android.text.SpannableStringBuilder
import com.demircantv.core.util.SubtitleText
import coil3.compose.AsyncImage
import com.demircantv.app.ui.theme.Dtv

/**
 * The video. One ExoPlayer is shared; whichever surface is on screen shows it. Controls and the
 * loading spinner are drawn by the screens themselves (the full-screen player has its own).
 *
 * [fill]: the picture fills the surface and is cropped, instead of fitting with black bars.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoSurface(player: Player, modifier: Modifier = Modifier, fill: Boolean = false) {
    val view = LocalView.current
    val look = LocalSubtitleLook.current
    // The subtitles are drawn by a view of our own, fed with the lines repaired (see repairedCue).
    val cueView = remember { arrayOfNulls<SubtitleView>(1) }
    // The screen stays on while something plays or loads, not while paused or showing an error.
    DisposableEffect(player) {
        fun awake() = player.playWhenReady && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                view.keepScreenOn = awake()
            }

            override fun onCues(cueGroup: CueGroup) {
                cueView[0]?.setCues(cueGroup.cues.map(::repairedCue))
            }
        }
        view.keepScreenOn = awake()
        cueView[0]?.setCues(player.currentCues.cues.map(::repairedCue))
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            view.keepScreenOn = false
        }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                setKeepContentOnPlayerReset(true)
                useController = false
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                this.player = player
                // PlayerView's own subtitles stay hidden; ours, over the picture, get the repaired lines.
                val frame = findViewById<android.view.ViewGroup>(androidx.media3.ui.R.id.exo_content_frame)
                if (frame != null && subtitleView != null) {
                    subtitleView?.visibility = android.view.View.GONE
                    val own = SubtitleView(ctx)
                    frame.addView(own, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
                    own.setCues(player.currentCues.cues.map(::repairedCue))
                    cueView[0] = own
                }
            }
        },
        update = {
            it.player = player
            it.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            (cueView[0] ?: it.subtitleView)?.applyLook(look)
        },
        onRelease = {
            it.player = null
            cueView[0] = null
        },
        modifier = modifier,
    )
}

/** A line from the stream with Turkish read through the wrong code page ("Sað ol") set right; styling kept. */
@OptIn(UnstableApi::class)
internal fun repairedCue(cue: Cue): Cue {
    val text = cue.text ?: return cue
    val repairs = SubtitleText.turkishRepairs(text)
    if (repairs.isEmpty()) return cue
    val fixed = SpannableStringBuilder(text)
    repairs.forEach { (i, c) -> fixed.replace(i, i + 1, c.toString()) }
    return cue.buildUpon().setText(fixed).build()
}

/** Settings › Oynatıcı: subtitle size (0–3) and what is behind it (0 outline, 1 half box, 2 black box). */
data class SubtitleLook(val size: Int = 1, val background: Int = 0)

val LocalSubtitleLook = compositionLocalOf { SubtitleLook() }

@OptIn(UnstableApi::class)
private fun SubtitleView.applyLook(look: SubtitleLook) {
    // The size chosen here wins over sizes written into a file; colours and positions stay.
    setApplyEmbeddedFontSizes(false)
    setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * SUBTITLE_SCALES[look.size.coerceIn(0, 3)])
    val box = when (look.background) {
        1 -> 0x99000000.toInt()
        2 -> android.graphics.Color.BLACK
        else -> android.graphics.Color.TRANSPARENT
    }
    val edge = if (look.background == 0) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE
    setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, box, android.graphics.Color.TRANSPARENT, edge, android.graphics.Color.BLACK, null))
}

private val SUBTITLE_SCALES = floatArrayOf(0.8f, 1f, 1.3f, 1.7f)

/** Hides the status and navigation bars while it is on screen (full-screen player). */
@Composable
fun ImmersiveMode() {
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Channel logo, or coloured initials until (or unless) the logo loads. */
@Composable
fun ChannelLogo(name: String, logo: String?, size: Dp = 44.dp) {
    var loaded by remember(logo) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(if (loaded) Color(0xFF233039) else colorFor(name)),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) Text(initials(name), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (logo != null) {
            AsyncImage(
                model = logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                modifier = Modifier.fillMaxSize().padding(4.dp),
            )
        }
    }
}

fun initials(name: String): String {
    // Letters and digits only: "E⚽" came from an emoji in the name.
    val words = name.split(' ', '-', '_', '|', '.').map { w -> w.filter(Char::isLetterOrDigit) }.filter { it.isNotEmpty() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> (words[0].take(1) + words[1].take(1)).uppercase()
    }
}

private val palette = listOf(
    Color(0xFF2E6BE6), Color(0xFFB8412F), Color(0xFF7A4FD1), Color(0xFFD23C4F),
    Color(0xFF178046), Color(0xFF16807A), Color(0xFFB07A12), Color(0xFF5B6B7A),
)

fun colorFor(name: String): Color = palette[(name.hashCode() and 0x7fffffff) % palette.size]

/** Round icon button on top of video. */
@Composable
fun RoundIcon(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color(0x66000000))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = description, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

@Composable
fun LiveBadge() {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Dtv.Live)
            .heightIn(min = 22.dp) // not a fixed height: a larger font size cut "CANLI"
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("CANLI", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** A row of choices, one of them on (segments). 48 dp tall, and says which one is chosen. */
@Composable
fun Segmented(
    labels: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    enabled: List<Boolean> = labels.map { true },
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Dtv.Ground)
            .padding(3.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (on) Color(0xFF2A343C) else Color.Transparent)
                    .semantics { this.selected = on }
                    .clickable(enabled = enabled[i], role = Role.Tab) { onSelect(i) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    color = when {
                        on -> Color.White
                        enabled[i] -> Dtv.TextSoft
                        else -> Color(0xFF6F7C85)
                    },
                )
            }
        }
    }
}
