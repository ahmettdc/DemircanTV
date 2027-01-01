package com.demircantv.app

import android.app.Application
import com.demircantv.app.data.AccessBlockInterceptor
import com.demircantv.app.data.CookieGateInterceptor
import com.demircantv.app.data.DueReminders
import com.demircantv.app.data.MemoryCookieJar
import com.demircantv.app.data.EpgRepository
import com.demircantv.app.data.PlaylistRepository
import com.demircantv.app.data.SettingsStore
import com.demircantv.app.data.Updater
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class DemircanApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

/** The app's long-lived objects. Small enough to wire by hand; no DI framework needed. */
class AppContainer(app: Application) {
    val userAgent: String = "DemircanTV/${BuildConfig.VERSION_NAME}"

    private val cookies = MemoryCookieJar()

    val http: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookies)
        .addInterceptor(CookieGateInterceptor(cookies))
        .addNetworkInterceptor(AccessBlockInterceptor())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val settings = SettingsStore(app)
    val playlists = PlaylistRepository(app, http, userAgent)
    val epg = EpgRepository(app, http, userAgent)
    /** A reminder due while the app is on screen (see [DueReminders]). */
    val dueReminders = DueReminders()
    val updater = Updater(
        context = app,
        http = http,
        infoUrl = BuildConfig.UPDATE_INFO_URL,
        currentCode = BuildConfig.VERSION_CODE,
        supported = !BuildConfig.DEBUG,
    )
}
