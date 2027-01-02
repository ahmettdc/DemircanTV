package com.demircantv.app.ui.tablet

import androidx.compose.runtime.mutableFloatStateOf
import com.demircantv.app.data.PlayerPrefs
import com.demircantv.core.display.ScreenMode
import com.demircantv.core.display.FrameRateMatch
import android.view.Display
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.R
import com.demircantv.app.player.PlayerController
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.PlayerKey
import com.demircantv.app.ui.PlayerKeyState
import com.demircantv.app.ui.RemoteKeys
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Episode
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Screen 21: the full-screen player. Its own controls (they hide after a few seconds), and touch:
 * brightness on the left half, volume on the right, a sideways swipe changes channel (films: seeks),
 * two fingers fit or fill, a double tap skips 10 s in films. A lock ignores touches; the drawer
 * lists channels while the stream goes on. Screen 27's error card shows when nothing plays.
 * A remote's keys work too (the table is in [RemoteKeys]).
 */
@Composable
fun PlayerScreen(vm: MainViewModel) {
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val seen by vm.gesturesSeen.collectAsStateWithLifecycle()
    ImmersiveMode()
    val context = LocalContext.current
    val window = LocalView.current.context.findActivity()?.window
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val player = vm.player.player

    var controls by remember { mutableStateOf(true) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var drawer by rememberSaveable { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    var lockNote by remember { mutableIntStateOf(0) }
    /** Bumped by every touch on the controls: they stay a while longer. */
    var poke by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf<Feedback?>(null) }
    /** The ⋮ menu is open: the controls (and the menu with them) stay. */
    var menu by remember { mutableStateOf(false) }

    val tv by vm.tvUi.collectAsStateWithLifecycle()
    // The touch gestures' help means nothing with a remote.
    LaunchedEffect(seen, tv) { if (seen == false && !tv) help = true }
    LaunchedEffect(controls, poke, ui.playing, drawer, help, locked, menu) {
        if (controls && ui.playing && !drawer && !help && !locked && !menu) {
            delay(HIDE_CONTROLS_MS)
            controls = false
        }
    }
    LaunchedEffect(feedback) {
        if (feedback?.holding == false) {
            delay(FEEDBACK_MS)
            feedback = null
        }
    }
    // Brightness set here is for the player only.
    DisposableEffect(window) {
        onDispose {
            window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
        }
    }
    BackHandler(enabled = drawer || locked || help) {
        when {
            help -> help = false
            locked -> lockNote++
            else -> drawer = false
        }
    }

    // The remote's keys: RemoteKeys decides, this does it.
    val keyState by rememberUpdatedState(
        PlayerKeyState(
            live = ui.isLive,
            controlsShown = controls && !locked,
            canSeek = !ui.isLive && ui.seekable && ui.error == null,
            overlay = drawer || help || ui.error != null,
            locked = locked,
        ),
    )
    DisposableEffect(vm) {
        fun act(key: PlayerKey) {
            val now = vm.player.ui.value
            when (key) {
                PlayerKey.ShowControls -> controls = true
                PlayerKey.HideControls -> {
                    controls = false
                    menu = false
                }
                PlayerKey.TogglePause -> vm.player.togglePause()
                PlayerKey.Play -> if (!now.showsPause) vm.player.togglePause()
                PlayerKey.Pause -> if (now.showsPause) vm.player.pause()
                PlayerKey.Stop -> if (now.isLive) {
                    if (now.showsPause) vm.player.pause()
                    controls = true
                } else {
                    vm.back() // the place is kept
                }
                is PlayerKey.Zap -> {
                    vm.zap(key.delta)
                    feedback = if (key.delta > 0) Feedback(R.drawable.ic_skip_next, "Sonraki kanal") else Feedback(R.drawable.ic_skip_previous, "Önceki kanal")
                }
                is PlayerKey.Seek -> {
                    vm.player.seekBy(key.deltaMs)
                    val forward = key.deltaMs > 0
                    feedback = Feedback(R.drawable.ic_replay, "${if (forward) "+" else "−"}${abs(key.deltaMs) / 1000} sn", mirrored = forward)
                }
            }
            poke++
        }
        val stop = vm.keys.listen { event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@listen false
            if (keyState.controlsShown) poke++ // moving between the buttons keeps them up
            val key = RemoteKeys.player(event.keyCode, keyState, event.repeatCount) ?: return@listen false
            act(key)
            true
        }
        onDispose { stop() }
    }

    FrameRateFollow(vm, window, live = ui.isLive)

    // With a remote the open controls start on play/pause: OK pauses, the arrows go on from there.
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(controls, tv, locked) {
        if (controls && tv && !locked) {
            delay(50) // the controls are composed first
            runCatching { playFocus.requestFocus() }
        }
    }

    val gestures = remember(vm, window, audio) {
        object : PlayerGestures {
            var level = 0f
            var seekFrom: Long? = null
            var seekTarget = 0L

            /** Films that can seek, with a picture (not the error card): a jump would otherwise restart or wipe the place. */
            fun canSeek(): Boolean = vm.player.ui.value.let { !it.isLive && it.seekable && it.error == null }

            override fun tap() {
                if (drawer) drawer = false else controls = !controls
            }

            override fun doubleTap(left: Boolean) {
                if (!canSeek()) return
                vm.player.seekBy(if (left) -SKIP_MS else SKIP_MS)
                feedback = Feedback(R.drawable.ic_replay, if (left) "−10 sn" else "+10 sn", mirrored = !left)
            }

            override fun verticalStart(left: Boolean) {
                level = if (left) brightnessOf(window, context) else audio?.let {
                    it.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / it.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                } ?: 0f
            }

            override fun vertical(delta: Float, left: Boolean) {
                level = (level + delta * VERTICAL_GAIN).coerceIn(0f, 1f)
                if (left) {
                    window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) } }
                    feedback = Feedback(R.drawable.ic_brightness, "Parlaklık %${(level * 100).roundToInt()}", level = level, holding = true)
                } else {
                    audio?.let {
                        val max = it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        it.setStreamVolume(AudioManager.STREAM_MUSIC, (level * max).roundToInt(), 0)
                    }
                    feedback = Feedback(R.drawable.ic_volume, "Ses %${(level * 100).roundToInt()}", level = level, holding = true)
                }
            }

            override fun verticalEnd() {
                feedback = feedback?.copy(holding = false)
            }

            override fun horizontal(fraction: Float) {
                val ui = vm.player.ui.value
                if (ui.isLive) {
                    feedback = when {
                        fraction <= -ZAP_FRACTION -> Feedback(R.drawable.ic_skip_next, "Sonraki kanal", holding = true)
                        fraction >= ZAP_FRACTION -> Feedback(R.drawable.ic_skip_previous, "Önceki kanal", holding = true)
                        else -> null
                    }
                } else if (canSeek()) {
                    val from = seekFrom ?: vm.player.position().also { seekFrom = it }
                    seekTarget = (from + (fraction * SEEK_SPAN_MS).toLong()).coerceAtLeast(0L)
                    val delta = seekTarget - from
                    feedback = Feedback(null, "${if (delta < 0) "−" else "+"}${clock(abs(delta))} · ${clock(seekTarget)}", holding = true)
                }
            }

            override fun horizontalEnd(fraction: Float) {
                if (vm.player.ui.value.isLive) {
                    if (abs(fraction) >= ZAP_FRACTION) vm.zap(if (fraction < 0) 1 else -1)
                    feedback = null
                } else {
                    if (seekFrom != null) vm.player.seekTo(seekTarget)
                    seekFrom = null
                    feedback = feedback?.copy(holding = false)
                }
            }

            override fun pinchEnd(zoom: Float) {
                when {
                    zoom > PINCH_IN -> vm.fillVideo = true
                    zoom < PINCH_OUT -> vm.fillVideo = false
                    else -> return
                }
                feedback = Feedback(R.drawable.ic_aspect, if (vm.fillVideo) "Doldur" else "Sığdır")
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VideoSurface(player, Modifier.fillMaxSize(), fill = vm.fillVideo)

        if (locked) {
            LockLayer(lockNote, onTouch = { lockNote++ }, onUnlock = {
                locked = false
                controls = true
            })
        } else {
            Box(Modifier.fillMaxSize().playerGestures(doubleTaps = !ui.isLive && ui.seekable && ui.error == null, gestures))
        }

        // The spinner, when the controls (which have their own) are hidden.
        if (ui.buffering && ui.error == null && (!controls || locked)) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = Dtv.Accent)
                ui.status?.let { Text(it, color = Dtv.TextSoft, fontSize = 14.sp) }
            }
        }

        feedback?.let { FeedbackPill(it, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 88.dp)) }

        if (vm.statsOn && !locked) StatsOverlay(vm, Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(start = 16.dp, top = 84.dp))

        AnimatedVisibility(controls && !locked, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Controls(
                vm = vm,
                ui = ui,
                onPoke = { poke++ },
                onLock = {
                    locked = true
                    drawer = false
                    controls = false
                    lockNote++
                },
                onDrawer = { drawer = true },
                onHelp = { help = true },
                menuOpen = menu,
                onMenu = { menu = it },
                playFocus = playFocus,
            )
        }

        if (ui.ended && ui.error == null) {
            vm.nextEpisode()?.let { (_, next) -> NextEpisodeCard(vm, next, Modifier.align(Alignment.BottomEnd)) }
        }

        ui.resumedFromMs?.let { from ->
            if (ui.error == null) ResumeNote(vm, from, Modifier.align(Alignment.BottomCenter))
        }

        ui.error?.let { message -> ErrorCard(vm, message, ui, Modifier.align(Alignment.Center)) }

        AnimatedVisibility(
            drawer && ui.isLive && !locked,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) { ChannelDrawer(vm, onClose = { drawer = false }) }

        if (help) {
            GestureHelp(live = ui.isLive) {
                help = false
                vm.setGesturesSeen(true)
            }
        }
    }
}

private const val HIDE_CONTROLS_MS = 4_000L
/** Below this width the top bar keeps only Geri, the title, Kanallar and ⋮. */
private val COMPACT_WIDTH = 600.dp
private const val FEEDBACK_MS = 900L
private const val SKIP_MS = RemoteKeys.SKIP_MS
/** A swipe across the whole height changes brightness or volume by this much (1 = 100 %). */
private const val VERTICAL_GAIN = 1.2f
/** Part of the width a sideways swipe must cover to change channel. */
private const val ZAP_FRACTION = 0.2f
/** A swipe across the whole width seeks this far in a film. */
private const val SEEK_SPAN_MS = 180_000L
private const val PINCH_IN = 1.08f
private const val PINCH_OUT = 0.93f

/** What a gesture changed, shown for a moment near the top: "Ses %60", "+10 sn", "Doldur". */
private data class Feedback(
    @param:DrawableRes val icon: Int?,
    val text: String,
    val level: Float? = null,
    /** True while the finger is still down: it stays. */
    val holding: Boolean = false,
    val mirrored: Boolean = false,
)

@Composable
private fun FeedbackPill(f: Feedback, modifier: Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xCC161D22)).padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        f.icon?.let {
            Icon(
                painterResource(it),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp).graphicsLayer { if (f.mirrored) scaleX = -1f },
            )
        }
        Text(f.text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        f.level?.let { level ->
            Box(Modifier.width(120.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x33FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(level).background(Dtv.Accent))
            }
        }
    }
}

/** Window brightness, or the system's while the window has none of its own. */
private fun brightnessOf(window: Window?, context: Context): Float {
    val own = window?.attributes?.screenBrightness ?: -1f
    if (own >= 0f) return own
    return runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
}

// ---------------------------------------------------------------- controls

@Composable
private fun Controls(
    vm: MainViewModel,
    ui: PlayerController.Ui,
    onPoke: () -> Unit,
    onLock: () -> Unit,
    onDrawer: () -> Unit,
    onHelp: () -> Unit,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
    playFocus: FocusRequester,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A narrow window (split screen, a phone): the buttons used less go into ⋮, so the bar fits.
        val compact = maxWidth < COMPACT_WIDTH
        val canSeek = !ui.isLive && ui.seekable
        Box(Modifier.fillMaxWidth().height(160.dp).align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))))
        if (!ui.isLive) {
            Box(Modifier.fillMaxWidth().height(160.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().safeDrawingPadding().padding(16.dp),
        ) {
            RoundIcon(R.drawable.ic_back, "Geri") { vm.back() }
            // Title and badge take the middle; the buttons stay at the right edge.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(ui.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    SourceChip(vm, Dtv.TextSoft, 14)
                    if (ui.isLive) NowLine(vm)
                    ui.status?.let { status ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Yükleniyor · $status", color = Dtv.Muted, fontSize = 13.sp, maxLines = 1)
                            Text(
                                "Bağlantı testi",
                                color = Dtv.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { vm.startTest() }
                                    .padding(horizontal = 8.dp, vertical = 14.dp),
                            )
                        }
                    }
                }
                if (ui.isLive) LiveBadge()
                SleepPill(vm)
            }
            // The channel watched before: pressed again, back here (TV remotes' "last channel").
            val recent by vm.recentChannels.collectAsStateWithLifecycle()
            val before = if (ui.isLive) remember(vm.currentChannelId, recent) { vm.previousChannel() } else null
            if (!compact) {
                RoundIcon(R.drawable.ic_subtitles, "Ses ve altyazı") { vm.openTracks() }
                RoundIcon(R.drawable.ic_aspect, if (vm.fillVideo) "Sığdır" else "Doldur") {
                    vm.fillVideo = !vm.fillVideo
                    onPoke()
                }
                if (!LocalTvUi.current) RoundIcon(R.drawable.ic_lock, "Ekranı kilitle", onLock) // touch only
            }
            if (ui.isLive) {
                if (!compact) before?.let { RoundIcon(R.drawable.ic_history, "Önceki izlenen: ${it.name}") { vm.playPrevious(); onPoke() } }
                RoundIcon(R.drawable.ic_list, "Kanallar", onDrawer)
                if (!compact) {
                    RoundIcon(R.drawable.ic_skip_previous, "Önceki kanal") { vm.zap(-1) }
                    RoundIcon(R.drawable.ic_skip_next, "Sonraki kanal") { vm.zap(1) }
                }
            }
            MoreMenu(vm, ui, compact, before?.name, menuOpen, onMenu, onPoke, onHelp, onLock)
        }

        if (ui.error == null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(36.dp),
                modifier = Modifier.align(Alignment.Center),
            ) {
                if (canSeek) SkipButton(forward = false) { vm.player.seekBy(-SKIP_MS); onPoke() }
                Box(
                    modifier = Modifier.size(76.dp).focusRequester(playFocus).clip(CircleShape).background(Color(0x80000000)).clickable {
                        vm.player.togglePause()
                        onPoke()
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    if (ui.buffering) {
                        CircularProgressIndicator(color = Dtv.Accent, modifier = Modifier.size(44.dp))
                    } else {
                        // Loading counts as playing: the button pauses then (see togglePause).
                        val playing = ui.showsPause
                        Icon(
                            painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                            contentDescription = if (playing) "Duraklat" else "Oynat",
                            tint = Color.White,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
                if (canSeek) SkipButton(forward = true) { vm.player.seekBy(SKIP_MS); onPoke() }
            }
            if (!ui.isLive) TimeBar(vm, ui.seekable, onPoke, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** The programme on air, under the channel name. */
@Composable
private fun NowLine(vm: MainViewModel) {
    val guide by vm.guide.collectAsStateWithLifecycle()
    val at = rememberNow()
    val on = vm.currentChannelId?.let { guide.now(it, at) } ?: return
    Text("${on.title} · ${span(on)}", color = Dtv.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * Less used: the sleep timer, technical details, the gesture guide; a film's "watched" mark. In a
 * narrow window ([compact]) also the top bar's other buttons. [open] is kept by the screen, so the
 * controls do not hide (and close it) while it is open.
 */
@Composable
private fun MoreMenu(
    vm: MainViewModel,
    ui: PlayerController.Ui,
    compact: Boolean,
    before: String?,
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    onPoke: () -> Unit,
    onHelp: () -> Unit,
    onLock: () -> Unit,
) {
    // Gone with the controls (locked, an error): not open again when they come back.
    DisposableEffect(Unit) { onDispose { onOpen(false) } }
    val progress by vm.watchProgress.collectAsStateWithLifecycle()
    val tv = LocalTvUi.current // the screen lock is for touch
    Box {
        RoundIcon(R.drawable.ic_more_vert, "Diğer seçenekler") { onOpen(true); onPoke() }
        DropdownMenu(expanded = open, onDismissRequest = { onOpen(false) }, containerColor = Dtv.Panel) {
            @Composable
            fun item(@DrawableRes icon: Int, text: String, action: () -> Unit) = DropdownMenuItem(
                text = { Text(text, color = Color.White, fontSize = 16.sp) },
                leadingIcon = { Icon(painterResource(icon), contentDescription = null, tint = Dtv.TextSoft) },
                onClick = {
                    onOpen(false)
                    action()
                },
                modifier = Modifier.heightIn(min = 52.dp),
            )
            if (compact) {
                if (ui.isLive) {
                    item(R.drawable.ic_skip_previous, "Önceki kanal") { vm.zap(-1) }
                    item(R.drawable.ic_skip_next, "Sonraki kanal") { vm.zap(1) }
                    before?.let { item(R.drawable.ic_history, "Önceki izlenen: $it") { vm.playPrevious() } }
                }
                item(R.drawable.ic_subtitles, "Ses ve altyazı") { vm.openTracks() }
                item(R.drawable.ic_aspect, if (vm.fillVideo) "Sığdır" else "Doldur") { vm.fillVideo = !vm.fillVideo }
                if (!tv) item(R.drawable.ic_lock, "Ekranı kilitle", onLock)
            }
            vm.playingVod?.let { id ->
                val watched = progress[id]?.finished == true
                item(
                    if (watched) R.drawable.ic_check_circle else R.drawable.ic_check_circle_outline,
                    if (watched) "İzlendi işaretini kaldır" else "İzlendi olarak işaretle",
                ) { vm.setPlayingWatched(!watched) }
            }
            item(R.drawable.ic_bedtime, "Uyku zamanlayıcısı") { vm.sleepDialogOpen = true }
            item(R.drawable.ic_info, if (vm.statsOn) "Teknik bilgiyi gizle" else "Teknik bilgi") { vm.statsOn = !vm.statsOn }
            item(R.drawable.ic_help, "Dokunma hareketleri", onHelp)
        }
    }
}

/** Resolution, codecs, bitrate, buffer and the source, refreshed every second; stays while the controls hide. */
/**
 * Settings › Oynatıcı › Kare hızı: while the full-screen player is up, the screen takes the mode
 * whose refresh rate is a multiple of the video's (FrameRateMatch); back to the system's choice on
 * leaving. Media3's own hint is off meanwhile, so the two do not pull different ways. A screen
 * with a single mode (the Philips TV) simply stays.
 */
@Composable
private fun FrameRateFollow(vm: MainViewModel, window: Window?, live: Boolean) {
    val prefs by vm.playerPrefs.collectAsStateWithLifecycle()
    val wanted = when (prefs.frameRate) {
        PlayerPrefs.FRAME_RATE_ALWAYS -> true
        PlayerPrefs.FRAME_RATE_VOD -> !live
        else -> false
    }
    var fps by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            fps = vm.player.videoFrameRate()
            delay(1_000)
        }
    }
    var chosen by remember { mutableIntStateOf(0) }
    LaunchedEffect(fps, wanted, window) {
        val w = window ?: return@LaunchedEffect
        val display = w.decorView.display ?: return@LaunchedEffect
        if (!wanted) {
            chosen = 0
        } else if (fps > 0f) {
            val current = display.mode.toScreenMode()
            // Once switched the mode fits, and stays; a mode that does not fit is replaced, or let go.
            if (!FrameRateMatch.fits(current.refreshRate, fps)) {
                chosen = FrameRateMatch.pick(display.supportedModes.map { it.toScreenMode() }, current, fps)?.id ?: 0
            }
        }
        if (w.attributes.preferredDisplayModeId != chosen) w.attributes = w.attributes.apply { preferredDisplayModeId = chosen }
        vm.player.matchFrameRate(prefs.matchFrameRate && chosen == 0)
    }
    DisposableEffect(window) {
        onDispose {
            window?.let { w -> if (w.attributes.preferredDisplayModeId != 0) w.attributes = w.attributes.apply { preferredDisplayModeId = 0 } }
            vm.player.matchFrameRate(vm.playerPrefs.value.matchFrameRate)
        }
    }
}

private fun Display.Mode.toScreenMode() = ScreenMode(modeId, physicalWidth, physicalHeight, refreshRate)

@Composable
private fun StatsOverlay(vm: MainViewModel, modifier: Modifier) {
    var stats by remember { mutableStateOf(vm.player.stats()) }
    var screen by remember { mutableStateOf<String?>(null) }
    val display = LocalView.current.display
    LaunchedEffect(display) {
        while (true) {
            stats = vm.player.stats()
            screen = display?.let { d -> FrameRateMatch.describe(d.supportedModes.map { it.toScreenMode() }, d.mode.toScreenMode(), vm.player.videoFrameRate()) }
            delay(1_000)
        }
    }
    val rows = listOfNotNull(
        stats.video?.let { "Görüntü" to it },
        stats.audio?.let { "Ses" to it },
        stats.bitrate?.let { "Yayın hızı" to it },
        stats.connection?.let { "Hız tahmini" to it },
        "Tampon" to "${stats.bufferSeconds} sn",
        "Düşen kare" to stats.droppedFrames.toString(),
        screen?.let { "Ekran" to it },
        stats.source?.let { "Kaynak" to it },
    )
    Column(
        modifier = modifier
            .widthIn(max = 420.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xB3000000))
            .clickable(onClickLabel = "Teknik bilgiyi gizle") { vm.statsOn = false }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        rows.forEach { (label, value) ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(label, color = Dtv.Muted, fontSize = 13.sp, modifier = Modifier.width(90.dp))
                Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SkipButton(forward: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(60.dp).clip(CircleShape).background(Color(0x66000000)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_replay),
            contentDescription = if (forward) "10 sn ileri" else "10 sn geri",
            tint = Color.White,
            modifier = Modifier.size(40.dp).graphicsLayer { if (forward) scaleX = -1f },
        )
        Text("10", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Films and episodes: where it is, and a bar to move it ([seekable]: a stream that cannot seek only shows the time). */
@Composable
private fun TimeBar(vm: MainViewModel, seekable: Boolean, onPoke: () -> Unit, modifier: Modifier) {
    val player = vm.player.player
    var position by remember { mutableLongStateOf(vm.player.position()) }
    var duration by remember { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(player) {
        while (true) {
            position = vm.player.position()
            duration = player.duration.coerceAtLeast(0L)
            delay(500)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        val shown = scrub?.toLong() ?: position
        Text(clock(shown), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Slider(
            value = shown.toFloat().coerceIn(0f, duration.coerceAtLeast(1L).toFloat()),
            valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
            enabled = duration > 0 && seekable,
            onValueChange = {
                scrub = it
                onPoke()
            },
            onValueChangeFinished = {
                scrub?.let { vm.player.seekTo(it.toLong()) }
                scrub = null
            },
            colors = SliderDefaults.colors(thumbColor = Dtv.Accent, activeTrackColor = Dtv.Accent, inactiveTrackColor = Color(0x55FFFFFF)),
            modifier = Modifier.weight(1f).semantics { contentDescription = "Film zamanı" },
        )
        Text(if (duration > 0) clock(duration) else "--:--", color = Dtv.TextSoft, fontSize = 15.sp)
    }
}

// ---------------------------------------------------------------- lock, drawer, help

/** Touches do nothing while locked; a touch shows how to unlock. */
@Composable
private fun LockLayer(note: Int, onTouch: () -> Unit, onUnlock: () -> Unit) {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(note) {
        visible = true
        delay(3_000)
        visible = false
    }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onTouch() } }) {
        if (visible) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    .padding(top = 24.dp)
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xE6161D22))
                    .clickable(onClick = onUnlock)
                    .padding(horizontal = 20.dp),
            ) {
                Icon(painterResource(R.drawable.ic_lock), contentDescription = null, tint = Dtv.Accent)
                Text("Ekran kilitli · açmak için dokun", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Live channels beside the picture: tap one to switch; the stream goes on meanwhile. */
@Composable
private fun ChannelDrawer(vm: MainViewModel, onClose: () -> Unit) {
    val library by vm.library.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val lib = library ?: return
    val cats by vm.categories.collectAsStateWithLifecycle()
    val parental by vm.parental.collectAsStateWithLifecycle()
    val hidden = vm.hiddenCategories(parental)
    val custom = cats?.custom.orEmpty().filterNot { it in hidden }
    var group by rememberSaveable { mutableStateOf(vm.liveGroup?.takeUnless { it in hidden }) }
    val recent = rememberRecent(vm, lib, group)
    val chips = remember(lib, favorites, custom, recent) { liveChips(lib, favorites, custom, recent.size) }
    val channels = remember(lib, group, favorites, recent) {
        if (group == MainViewModel.RECENT_GROUP) recent else lib.channels.filter { inLiveGroup(it, group, favorites) }
    }
    val numbers = remember(lib) { lib.channels.withIndex().associate { it.value.id to it.index + 1 } }
    val guide by vm.guide.collectAsStateWithLifecycle()
    val at = rememberNow()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = channels.indexOfFirst { it.id == vm.currentChannelId }.coerceAtLeast(0))
    BoxWithConstraints {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(minOf(400.dp, maxWidth * 0.86f))
                .background(Color(0xFF111820))
                .pointerInput(Unit) { detectTapGestures { } } // touches here stay here
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Kanallar", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${chips.firstOrNull { it.key == group }?.label ?: "Tümü"} · ${channels.size}", color = Dtv.Muted, fontSize = 14.sp)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Kanalları kapat", tint = Color.White)
                }
            }
            ChipRow(chips, group, { group = it })
            LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(channels, key = { it.id }) { ch ->
                    ChannelRow(
                        channel = ch,
                        number = numbers[ch.id],
                        playing = ch.id == vm.currentChannelId,
                        favorite = false,
                        dense = true,
                        onPlay = {
                            // The channel already on: the drawer closes (after an error it also tries again).
                            val same = vm.isPlaying(ch)
                            vm.playFromDrawer(ch, group, channels)
                            if (same) onClose()
                        },
                        onFavorite = null,
                        onLongPress = { vm.openChannelOptions(ch.id) },
                        locked = parental.active && vm.isLocked(ch),
                        now = guide.now(ch.id, at),
                        at = at,
                    )
                }
                if (channels.isEmpty()) {
                    item {
                        EmptyNote(
                            when (group) {
                                MainViewModel.FAVORITES_GROUP -> "Henüz favori yok."
                                MainViewModel.RECENT_GROUP -> "Henüz izlenen kanal yok."
                                else -> "Bu kategoride kanal yok."
                            },
                        )
                    }
                }
            }
            Text("Dokun: aç · basılı tut: seçenekler · yayın arkada sürer", color = Dtv.Muted, fontSize = 13.sp)
        }
    }
}

/** What the fingers do, shown the first time and from the "?" button. */
@Composable
private fun GestureHelp(live: Boolean, onDone: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0xB3000000)).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .padding(24.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Dtv.Panel)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (live) "Dokunma hareketleri · canlı yayın" else "Dokunma hareketleri", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            val rows = listOf(
                Triple(R.drawable.ic_brightness, "Parlaklık", "Sol yarıda yukarı / aşağı kaydır"),
                Triple(R.drawable.ic_volume, "Ses", "Sağ yarıda yukarı / aşağı kaydır"),
                if (live) Triple(R.drawable.ic_skip_next, "Kanal değiştir", "Sağa / sola kaydır")
                else Triple(R.drawable.ic_replay, "Sar", "Sağa / sola kaydır · çift dokunuş 10 sn"),
                Triple(R.drawable.ic_aspect, "Sığdır ↔ Doldur", "İki parmakla aç / kapat"),
                Triple(R.drawable.ic_lock, "Kilit", "Kilit düğmesi: dokunuşlar işlemez"),
                Triple(R.drawable.ic_help, "Kontroller", "Tek dokunuş: göster / gizle"),
            )
            rows.forEach { (icon, what, how) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(painterResource(icon), contentDescription = null, tint = Dtv.Accent, modifier = Modifier.size(26.dp))
                    Column {
                        Text(what, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(how, color = Dtv.Muted, fontSize = 15.sp)
                    }
                }
            }
            if (live) Text("Film ve dizide: çift dokunuş 10 sn ileri / geri · yatay kaydır sar", color = Dtv.Muted, fontSize = 14.sp)
            Button(
                onClick = onDone,
                colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
                modifier = Modifier.align(Alignment.End),
            ) { Text("Anladım", fontWeight = FontWeight.ExtraBold) }
        }
    }
}

// ---------------------------------------------------------------- touch

private interface PlayerGestures {
    fun tap()
    fun doubleTap(left: Boolean)
    fun verticalStart(left: Boolean)
    /** [delta]: part of the height moved since the last call, up positive. */
    fun vertical(delta: Float, left: Boolean)
    fun verticalEnd()
    /** [fraction]: part of the width moved since the finger went down, right positive. */
    fun horizontal(fraction: Float)
    fun horizontalEnd(fraction: Float)
    fun pinchEnd(zoom: Float)
}

private enum class Drag { NONE, VERTICAL, HORIZONTAL, PINCH }

/**
 * One handler for every touch on the picture, so a swipe is never also a tap. [doubleTaps]: films
 * wait a moment after a tap for a second one; live reacts to a tap at once.
 */
private fun Modifier.playerGestures(doubleTaps: Boolean, handler: PlayerGestures): Modifier = pointerInput(doubleTaps, handler) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val left = down.position.x < size.width / 2f
        var drag = Drag.NONE
        var total = Offset.Zero
        var zoom = 1f
        val slop = viewConfiguration.touchSlop
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.count { it.pressed }
            if (pressed == 0) break
            if (pressed >= 2 && (drag == Drag.NONE || drag == Drag.PINCH)) {
                drag = Drag.PINCH
                zoom *= event.calculateZoom()
                event.changes.forEach { if (it.positionChanged()) it.consume() }
                continue
            }
            if (drag == Drag.PINCH) continue
            val change = event.changes.firstOrNull { it.id == down.id && it.pressed } ?: continue
            val delta = change.positionChange()
            total += delta
            if (drag == Drag.NONE && total.getDistance() > slop) {
                drag = if (abs(total.y) > abs(total.x)) Drag.VERTICAL else Drag.HORIZONTAL
                if (drag == Drag.VERTICAL) handler.verticalStart(left)
            }
            when (drag) {
                Drag.VERTICAL -> {
                    handler.vertical(-delta.y / size.height, left)
                    change.consume()
                }
                Drag.HORIZONTAL -> {
                    handler.horizontal(total.x / size.width)
                    change.consume()
                }
                else -> Unit
            }
        }
        when (drag) {
            Drag.NONE -> {
                if (!doubleTaps) {
                    handler.tap()
                } else {
                    val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown(requireUnconsumed = false) }
                    if (second == null) {
                        handler.tap()
                    } else {
                        handler.doubleTap(second.position.x < size.width / 2f)
                        waitForUpOrCancellation()
                    }
                }
            }
            Drag.VERTICAL -> handler.verticalEnd()
            Drag.HORIZONTAL -> handler.horizontalEnd(total.x / size.width)
            Drag.PINCH -> handler.pinchEnd(zoom)
        }
    }
}

/** Screen 16: at an episode's end, the next one starts after a short count unless cancelled. */
@Composable
private fun NextEpisodeCard(vm: MainViewModel, next: Episode, modifier: Modifier) {
    var cancelled by remember(next.id) { mutableStateOf(false) }
    var left by remember(next.id) { mutableIntStateOf(NEXT_EPISODE_SECONDS) }
    LaunchedEffect(next.id, cancelled) {
        if (cancelled) return@LaunchedEffect
        while (left > 0) {
            delay(1_000)
            left--
        }
        vm.playNextEpisode()
    }
    Column(
        modifier = modifier
            .safeDrawingPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 96.dp) // above Media3's own bottom bar
            .widthIn(max = 420.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xF2161D22))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Sonraki bölüm", color = Dtv.Muted, fontSize = 15.sp)
        Text(
            "S${next.season} B${next.number} · ${next.title}",
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = vm::playNextEpisode,
                colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
            ) { Text(if (cancelled) "Oynat" else "Şimdi oynat · $left", fontWeight = FontWeight.ExtraBold) }
            if (!cancelled) OutlinedButton(onClick = { cancelled = true }) { Text("İptal") }
        }
    }
}

private const val NEXT_EPISODE_SECONDS = 10

/** "Kaldığın yerden: 42:10 · Baştan başla", for a few seconds after a film continues where it was left. */
@Composable
private fun ResumeNote(vm: MainViewModel, fromMs: Long, modifier: Modifier) {
    LaunchedEffect(fromMs) {
        delay(8_000)
        vm.player.dismissResumeNote()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .safeDrawingPadding()
            .padding(bottom = 96.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xE6161D22))
            .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Text("Kaldığın yerden: ${clock(fromMs)}", color = Color.White, fontSize = 16.sp)
        TextButton(onClick = vm.player::restartFromBeginning) {
            Text("Baştan başla", color = Dtv.Accent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        }
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun ErrorCard(vm: MainViewModel, message: String, ui: com.demircantv.app.player.PlayerController.Ui, modifier: Modifier) {
    val limit = ui.failures.any { it.reason == "HTTP 403" || it.reason == "HTTP 401" || it.reason == "HTTP 429" }
    Column(
        modifier = modifier
            .widthIn(max = 660.dp)
            .padding(24.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xF7161D22))
            .verticalScroll(rememberScrollState()) // many failed sources make a long card
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Yayın açılamadı", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        Text("${ui.title}: $message", color = Dtv.TextSoft, fontSize = 17.sp)
        if (limit) {
            Text(
                "Sağlayıcının bağlantı sınırı dolmuş olabilir. Aynı anda TV'de de izleniyorsa birini kapat.",
                color = Dtv.TextSoft,
                fontSize = 15.sp,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x0FFFFFFF)).padding(12.dp),
            )
        }
        ui.failures.forEach { f ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(f.time, color = Dtv.Muted, fontSize = 15.sp, fontFamily = FontFamily.Monospace)
                Text(f.source, color = Color.White, fontSize = 15.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(80.dp))
                Text(f.reason, color = Dtv.TextSoft, fontSize = 15.sp, fontFamily = FontFamily.Monospace)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = vm.player::retry,
                colors = ButtonDefaults.buttonColors(containerColor = Dtv.Accent, contentColor = Dtv.OnAccent),
            ) { Text(if (ui.sourceCount > 1) "Baştan dene" else "Şimdi yeniden dene", fontWeight = FontWeight.ExtraBold) }
            if (ui.sourceCount > 1) OutlinedButton(onClick = vm::openSourcePicker) { Text("Kaynak seç") }
            if (ui.isLive) OutlinedButton(onClick = { vm.zap(1) }) { Text("Sonraki kanal") }
            OutlinedButton(onClick = vm::back) { Text(if (ui.isLive) "Kanal listesi" else "Geri") }
        }
        OutlinedButton(onClick = vm::startTest) { Text("Bağlantı testi: ne oluyor?") }
    }
}
