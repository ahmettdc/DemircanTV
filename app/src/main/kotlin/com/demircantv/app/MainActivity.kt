package com.demircantv.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.tablet.TabletApp
import com.demircantv.app.ui.theme.DemircanTheme

/**
 * One APK for tablet and TV. Stage 1 draws the touch UI everywhere.
 * Stage 2 will check UiModeManager (UI_MODE_TYPE_TELEVISION) here and draw the remote-control UI instead.
 */
class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DemircanTheme {
                TabletApp(vm)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onForeground()
    }

    override fun onStop() {
        super.onStop()
        vm.onBackground()
    }
}
