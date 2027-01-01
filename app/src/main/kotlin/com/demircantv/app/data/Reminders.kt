package com.demircantv.app.data

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.demircantv.app.DemircanApp
import com.demircantv.app.MainActivity
import com.demircantv.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Sets an alarm a little before each reminded programme; the alarm posts a notification. */
class ReminderAlarms(private val context: Context) {

    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    /** The reminders that have an alarm set: Android cannot list alarms, and gone reminders' alarms must go too. */
    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * (Re)sets the alarm of every reminder still to come; setting one again only moves it. The alarms of
     * reminders no longer in [all] (taken off, dropped over the limit, replaced by a restored backup) go.
     */
    fun sync(all: List<Reminder>, now: Long = System.currentTimeMillis()) = synchronized(LOCK) {
        val due = all.filter { it.start > now }
        val keep = due.map { it.key }.toSet()
        (scheduled() - keep).forEach(::cancelKey)
        due.forEach { setAlarm(it, now) }
        prefs.edit { putStringSet(KEY_SCHEDULED, keep) }
    }

    fun schedule(r: Reminder, now: Long = System.currentTimeMillis()) = synchronized(LOCK) {
        setAlarm(r, now)
        prefs.edit { putStringSet(KEY_SCHEDULED, scheduled() + r.key) }
    }

    private fun setAlarm(r: Reminder, now: Long) {
        val at = maxOf(now + 1_000, r.start - LEAD_MS)
        val pending = pendingIntent(r)
        // Exact where allowed (always on the TV's Android 11); otherwise Android may move it by a few minutes.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    fun cancel(r: Reminder) = synchronized(LOCK) {
        cancelKey(r.key)
        prefs.edit { putStringSet(KEY_SCHEDULED, scheduled() - r.key) }
    }

    private fun scheduled(): Set<String> = prefs.getStringSet(KEY_SCHEDULED, null).orEmpty().toSet()

    /** The extras do not tell PendingIntents apart, so the reminder's key alone finds its alarm. */
    private fun cancelKey(key: String) {
        val pending = PendingIntent.getBroadcast(context, key.hashCode(), intentOf(key), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE) ?: return
        alarms.cancel(pending)
        pending.cancel()
    }

    private fun intentOf(key: String): Intent = Intent(context, ReminderReceiver::class.java)
        .setAction(ACTION_REMIND)
        // The address tells reminders apart: PendingIntents with equal intents would be one.
        .setData(Uri.Builder().scheme("demircantv").authority("reminder").appendPath(key).build())

    private fun pendingIntent(r: Reminder): PendingIntent {
        val intent = intentOf(r.key)
            .putExtra(EXTRA_CHANNEL, r.channelId)
            .putExtra(EXTRA_CHANNEL_NAME, r.channelName)
            .putExtra(EXTRA_TITLE, r.title)
            .putExtra(EXTRA_START, r.start)
            .putExtra(EXTRA_STOP, r.stop)
            .putExtra(EXTRA_LIST, r.listId)
        return PendingIntent.getBroadcast(context, r.key.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        private val LOCK = Any()
        private const val PREFS = "reminder_alarms"
        private const val KEY_SCHEDULED = "scheduled"
        /** The notification comes this long before the programme. */
        const val LEAD_MS = 2 * 60_000L
        const val ACTION_REMIND = "com.demircantv.app.REMIND"
        /** Opens the app on a channel (from a reminder's notification). */
        const val ACTION_OPEN_CHANNEL = "com.demircantv.app.OPEN_CHANNEL"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_CHANNEL_NAME = "channel_name"
        const val EXTRA_TITLE = "title"
        const val EXTRA_START = "start"
        const val EXTRA_STOP = "stop"
        /** The list the reminder was set in: a tap on it opens that list first. */
        const val EXTRA_LIST = "list"
        const val NOTIFICATION_CHANNEL = "reminders"
    }
}

/**
 * A reminder that came while the app was on screen: the app shows it itself (with "Aç"), since a TV
 * often shows no pop-up notification. Lives as long as the process; [onScreen] is set by the activity.
 */
class DueReminders {
    private val _current = MutableStateFlow<Reminder?>(null)
    val current: StateFlow<Reminder?> = _current.asStateFlow()

    /** The app is in front and not a small window: a reminder shows in it instead of as a notification. */
    @Volatile var onScreen = false

    /** False when the app is not on screen: then the notification tells. */
    fun offer(r: Reminder): Boolean {
        if (!onScreen) return false
        _current.value = r
        return true
    }

    fun dismiss(r: Reminder? = null) {
        if (r == null) _current.value = null else _current.compareAndSet(r, null)
    }
}

/** "20:30'da başlıyor", "21:00'de başlıyor", "19:45'te başlıyor": the ending follows how the time is read out. */
fun startsAtText(start: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val t = Instant.ofEpochMilli(start).atZone(zone)
    val n = if (t.minute != 0) t.minute else t.hour
    val ending = when {
        n % 10 != 0 -> arrayOf("", "de", "de", "te", "te", "te", "da", "de", "de", "da")[n % 10] // bir iki üç dört beş altı yedi sekiz dokuz
        else -> when (n / 10) { 2, 5 -> "de"; 4 -> "ta"; else -> "da" } // sıfır on yirmi otuz kırk elli
    }
    return String.format(Locale.ROOT, "%02d:%02d'%s başlıyor", t.hour, t.minute, ending)
}

/** The alarm went off: tell the user what starts on which channel; a tap opens it. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderAlarms.ACTION_REMIND) return
        val channelId = intent.getStringExtra(ReminderAlarms.EXTRA_CHANNEL) ?: return
        val channelName = intent.getStringExtra(ReminderAlarms.EXTRA_CHANNEL_NAME).orEmpty()
        val title = intent.getStringExtra(ReminderAlarms.EXTRA_TITLE).orEmpty()
        val start = intent.getLongExtra(ReminderAlarms.EXTRA_START, 0L)
        val listId = intent.getStringExtra(ReminderAlarms.EXTRA_LIST)
        val stop = intent.getLongExtra(ReminderAlarms.EXTRA_STOP, start + 60 * 60_000L)
        // The app in front tells it itself, with no need for the notification permission.
        val due = (context.applicationContext as? DemircanApp)?.container?.dueReminders
        if (due?.offer(Reminder(channelId, channelName, start, stop, title, listId)) == true) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(ReminderAlarms.NOTIFICATION_CHANNEL, "Program hatırlatmaları", NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(
            context,
            "$channelId@$start".hashCode(),
            Intent(context, MainActivity::class.java)
                .setAction(ReminderAlarms.ACTION_OPEN_CHANNEL)
                .putExtra(ReminderAlarms.EXTRA_CHANNEL, channelId)
                .putExtra(ReminderAlarms.EXTRA_CHANNEL_NAME, channelName)
                .putExtra(ReminderAlarms.EXTRA_LIST, listId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, ReminderAlarms.NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText("$channelName · ${startsAtText(start)}")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify("$channelId@$start".hashCode(), notification) }
    }
}

/** Alarms do not outlive a restart (or an update): set them again from the saved reminders. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        Thread {
            try {
                val settings = (context.applicationContext as DemircanApp).container.settings
                val all = runBlocking { withTimeoutOrNull(5_000) { settings.reminders.first() } }.orEmpty()
                ReminderAlarms(context).sync(all)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
