package com.demircantv.app

import com.demircantv.app.data.ReminderAlarms
import android.content.Intent
import android.app.PictureInPictureParams
import android.graphics.Rect
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.tablet.TabletApp
import com.demircantv.app.ui.theme.DemircanTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
        if (savedInstanceState == null) openFromIntent(intent)
        // Android 12+ turns the video into a small window by itself on Home, while something plays.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.player.ui.map { vm.wantsPictureInPicture }.distinctUntilChanged().collect { updatePictureInPicture() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFromIntent(intent)
    }

    /** A reminder's notification opens its channel. */
    private fun openFromIntent(intent: Intent?) {
        if (intent?.action != ReminderAlarms.ACTION_OPEN_CHANNEL) return
        intent.getStringExtra(ReminderAlarms.EXTRA_CHANNEL)?.let(vm::openChannelFromReminder)
        setIntent(Intent(intent).setAction(Intent.ACTION_MAIN)) // not again after a restore
    }

    private fun pictureInPictureParams(): PictureInPictureParams =
        PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            // The window shrinks from where the picture is: the full-screen player fills the window.
            .setSourceRectHint(Rect().also { window.decorView.getGlobalVisibleRect(it) }.takeUnless { it.isEmpty })
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(vm.wantsPictureInPicture)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()

    private fun updatePictureInPicture() {
        runCatching { setPictureInPictureParams(pictureInPictureParams()) }
    }

    /** Android 11 (the TV) has no automatic entry: Home (the user leaving) asks for it here. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && vm.wantsPictureInPicture) {
            runCatching { enterPictureInPictureMode(pictureInPictureParams()) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.inPictureInPicture = isInPictureInPictureMode
    }

    override fun onStart() {
        super.onStart()
        vm.onForeground()
        // An update's "install?" question that came while the app was in the background.
        vm.updater.takePendingConfirm()?.let { runCatching { startActivity(it) } }
    }

    /** Also when the small window is closed: that stops the activity. */
    override fun onStop() {
        super.onStop()
        vm.onBackground()
    }
}
