package com.demircantv.app.ui.tablet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.Screen
import com.demircantv.app.ui.theme.Dtv

/** Touch UI for the tablet (stage 1). The remote-control UI for the TV comes in stage 2. */
@Composable
fun TabletApp(vm: MainViewModel) {
    BackHandler(enabled = vm.canGoBack) { vm.back() }
    Surface(color = Dtv.Ground, modifier = Modifier.fillMaxSize()) {
        when (val screen = vm.screen) {
            Screen.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Dtv.Accent)
            }
            Screen.Onboarding -> OnboardingScreen(vm)
            Screen.Import -> ImportScreen(vm)
            Screen.Home -> HomeScreen(vm)
            Screen.Player -> PlayerScreen(vm)
            is Screen.SeriesDetail -> SeriesScreen(vm, screen.seriesId)
        }
    }
    TestDialog(vm)
    SourcePicker(vm)
    TracksDialog(vm)
}
