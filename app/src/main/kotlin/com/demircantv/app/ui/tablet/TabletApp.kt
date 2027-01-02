package com.demircantv.app.ui.tablet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.demircantv.app.ui.HomeTab
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.Screen
import com.demircantv.app.ui.theme.Dtv

/** Touch UI for the tablet (stage 1). The remote-control UI for the TV comes in stage 2. */
@Composable
fun TabletApp(vm: MainViewModel) {
    val prefs by vm.playerPrefs.collectAsStateWithLifecycle()
    // Every picture (full screen, under the list, small, picture in picture) shows subtitles the same way.
    val tv by vm.tvUi.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalSubtitleLook provides SubtitleLook(prefs.subtitleSize, prefs.subtitleBackground),
        LocalTvUi provides tv,
        // With a remote, whatever is in focus shows a white frame (see FocusRing).
        LocalIndication provides if (tv) FocusRing else LocalIndication.current,
    ) {
        TabletContent(vm)
    }
}

@Composable
private fun TabletContent(vm: MainViewModel) {
    // Each screen keeps its search, filters and scroll while another is open (full screen, a series).
    // Made before the picture-in-picture return, so coming back from the small window keeps them too.
    val saved = rememberSaveableStateHolder()
    if (vm.inPictureInPicture) {
        // The small window over other apps: the picture alone.
        Box(Modifier.fillMaxSize().background(Color.Black)) { VideoSurface(vm.player.player, Modifier.fillMaxSize()) }
        return
    }
    BackHandler(enabled = vm.canGoBack) { vm.back() }
    val ui by vm.player.ui.collectAsStateWithLifecycle()
    val screen = vm.screen
    // A live stream plays on where its own player is not on screen: show it small, with its controls,
    // so nothing plays unseen.
    val offScreen = ui.active && ui.isLive && when (screen) {
        Screen.Home -> vm.tab != HomeTab.LIVE
        is Screen.SeriesDetail, Screen.Import, Screen.Start -> true
        else -> false
    }
    val tv by vm.tvUi.collectAsStateWithLifecycle()
    // The TV has no small player: the view model stops the stream there (see MainViewModel's init).
    // Not over the key test, which needs the whole page.
    val mini = offScreen && !tv && !vm.keyTestOpen
    Surface(color = Dtv.Ground, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomInset provides if (mini) MINI_PLAYER_SPACE else 0.dp) {
                saved.SaveableStateProvider(screen.key) {
                    when (screen) {
                        Screen.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Dtv.Accent)
                        }
                        Screen.Onboarding -> OnboardingScreen(vm)
                        Screen.Import -> ImportScreen(vm)
                        Screen.Start -> StartScreen(vm)
                        Screen.Home -> HomeScreen(vm)
                        Screen.Player -> PlayerScreen(vm)
                        is Screen.SeriesDetail -> if (tv) com.demircantv.app.ui.tv.TvSeriesPage(vm, screen.seriesId) else SeriesScreen(vm, screen.seriesId)
                    }
                }
            }
            if (mini) MiniPlayer(vm, ui)
            SleepWarning(vm)
        }
    }
    TestDialog(vm)
    ChannelOptions(vm)
    SourcePicker(vm)
    TracksDialog(vm)
    SleepDialog(vm)
    ProgrammeDialog(vm)
    ReceiveListsDialog(vm)
    SendListsDialog(vm)
    PinDialog(vm) // last: over whichever dialog asked for it
}

private val Screen.key: String
    get() = when (this) {
        is Screen.SeriesDetail -> "series:$seriesId"
        else -> this::class.simpleName ?: "screen"
    }
