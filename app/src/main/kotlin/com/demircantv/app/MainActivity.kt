package com.demircantv.app

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import com.demircantv.app.data.ReminderAlarms
import android.annotation.SuppressLint
import android.content.Intent
import android.app.PictureInPictureParams
import android.graphics.Rect
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.tablet.ReminderBanner
import com.demircantv.app.ui.tablet.TabletApp
import com.demircantv.app.ui.theme.DemircanTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * One APK for tablet and TV. The touch UI is drawn everywhere for now; the remote's keys work in the
 * full-screen player (see [com.demircantv.app.ui.RemoteKeys]). Stage 2 draws a remote-control UI on a TV.
 */
class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private val dueReminders get() = (application as DemircanApp).container.dueReminders

    /** On a TV, Home leaves the app for good: the video does not go on as a small window. */
    private val isTv: Boolean get() = vm.isTvDevice

    /**
     * The remote's keys go first to the screen that listens (the player, the key test); the rest as usual.
     * Activity.dispatchKeyEvent is public platform API; lint flags only androidx.core's own override of it.
     */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = vm.keys.dispatch(event) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val look by vm.lookPrefs.collectAsStateWithLifecycle()
            val scale = (look.uiScale.takeIf { it > 0 } ?: vm.defaultUiScale) / 100f
            val base = LocalDensity.current
            // Ayarlar › Görünüm › Arayüz ölçeği: everything smaller or larger, layouts get the room in dp.
            CompositionLocalProvider(LocalDensity provides Density(base.density * scale, base.fontScale)) {
            DemircanTheme {
                Box(Modifier.fillMaxSize()) {
                    TabletApp(vm)
                    ReminderBanner(vm) // over every screen
                }
            }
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

    /** A reminder's notification opens its channel; reopening the app from Recents does not do it again. */
    private fun openFromIntent(intent: Intent?) {
        if (intent?.action != ReminderAlarms.ACTION_OPEN_CHANNEL) return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            intent.getStringExtra(ReminderAlarms.EXTRA_CHANNEL)?.let { channelId ->
                vm.openChannelFromReminder(
                    channelId,
                    listId = intent.getStringExtra(ReminderAlarms.EXTRA_LIST),
                    channelName = intent.getStringExtra(ReminderAlarms.EXTRA_CHANNEL_NAME),
                )
            }
        }
        setIntent(Intent(intent).setAction(Intent.ACTION_MAIN)) // not again after a restore
    }

    /** Leaving turns playing video into a small window: not on a TV, nor for the app's own file picker or settings screen. */
    private val autoPictureInPicture: Boolean
        get() = !isTv && !vm.outsideOpen && vm.wantsPictureInPicture

    private fun pictureInPictureParams(): PictureInPictureParams =
        PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            // The window shrinks from where the picture is: the full-screen player fills the window.
            .setSourceRectHint(Rect().also { window.decorView.getGlobalVisibleRect(it) }.takeUnless { it.isEmpty })
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(autoPictureInPicture)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()

    private fun updatePictureInPicture() {
        runCatching { setPictureInPictureParams(pictureInPictureParams()) }
    }

    /**
     * The app opens another app's screen for itself (see [com.demircantv.app.ui.tablet.openOutside]): set
     * before it starts, so neither Home's small window nor the lock's closing follows.
     */
    internal fun outsideOpening() {
        vm.outsideOpen = true
        updatePictureInPicture()
    }

    /** Back from that screen, or it could not open. */
    internal fun outsideClosed() {
        if (!vm.outsideOpen) return
        vm.outsideOpen = false
        updatePictureInPicture()
    }

    /** Android 11 has no automatic entry: Home (the user leaving) asks for it here. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && autoPictureInPicture) {
            runCatching { enterPictureInPictureMode(pictureInPictureParams()) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.inPictureInPicture = isInPictureInPictureMode
        // The small window shows no reminder note: the notification tells then.
        dueReminders.onScreen = !isInPictureInPictureMode && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    override fun onStart() {
        super.onStart()
        dueReminders.onScreen = !isInPictureInPictureMode
        vm.onForeground()
        // An update's "install?" question that came while the app was in the background.
        vm.updater.takePendingConfirm()?.let { runCatching { startActivity(it) } }
    }

    override fun onResume() {
        super.onResume()
        outsideClosed()
    }

    /** Also when the small window is closed: that stops the activity. */
    override fun onStop() {
        super.onStop()
        dueReminders.onScreen = false
        vm.onBackground()
    }
}
