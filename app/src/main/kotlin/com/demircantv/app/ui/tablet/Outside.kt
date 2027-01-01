package com.demircantv.app.ui.tablet

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.demircantv.app.MainActivity

/** Said where the device has no screen to pick a file with (some TVs). */
internal const val NO_FILE_PICKER = "Bu cihazda dosya seçici yok."

/**
 * Opens another app's screen for the app's own purpose: a file picker, a system setting, the share sheet.
 * Meanwhile the playing video does not turn into a small window and the parental lock stays as it is
 * (see [com.demircantv.app.ui.MainViewModel.outsideOpen]); a device without such a screen says [missing]
 * instead of closing the app.
 */
fun openOutside(context: Context, missing: String, launch: () -> Unit) {
    val activity = context.mainActivity()
    activity?.outsideOpening()
    try {
        launch()
    } catch (_: ActivityNotFoundException) {
        activity?.outsideClosed()
        Toast.makeText(context, missing, Toast.LENGTH_LONG).show()
    } catch (_: SecurityException) {
        activity?.outsideClosed()
        Toast.makeText(context, missing, Toast.LENGTH_LONG).show()
    }
}

/** [openOutside] as a button's onClick. */
@Composable
fun outsideClick(missing: String = NO_FILE_PICKER, launch: () -> Unit): () -> Unit {
    val context = LocalContext.current
    return { openOutside(context, missing, launch) }
}

private tailrec fun Context.mainActivity(): MainActivity? = when (this) {
    is MainActivity -> this
    is ContextWrapper -> baseContext.mainActivity()
    else -> null
}
