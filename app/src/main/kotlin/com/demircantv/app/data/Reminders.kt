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
import com.demircantv.app.DemircanApp
import com.demircantv.app.MainActivity
import com.demircantv.app.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Sets an alarm a little before each reminded programme; the alarm posts a notification. */
class ReminderAlarms(private val context: Context) {

    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    /** (Re)sets the alarm of every reminder still to come. Setting one again only moves it. */
    fun sync(all: List<Reminder>, now: Long = System.currentTimeMillis()) {
        all.filter { it.start > now }.forEach { schedule(it, now) }
    }

    fun schedule(r: Reminder, now: Long = System.currentTimeMillis()) {
        val at = maxOf(now + 1_000, r.start - LEAD_MS)
        val pending = pendingIntent(r)
        // Exact where allowed (always on the TV's Android 11); otherwise Android may move it by a few minutes.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    fun cancel(r: Reminder) {
        alarms.cancel(pendingIntent(r))
    }

    private fun pendingIntent(r: Reminder): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ACTION_REMIND)
            // The address tells reminders apart: PendingIntents with equal intents would be one.
            .setData(Uri.Builder().scheme("demircantv").authority("reminder").appendPath(r.key).build())
            .putExtra(EXTRA_CHANNEL, r.channelId)
            .putExtra(EXTRA_CHANNEL_NAME, r.channelName)
            .putExtra(EXTRA_TITLE, r.title)
            .putExtra(EXTRA_START, r.start)
        return PendingIntent.getBroadcast(context, r.key.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        /** The notification comes this long before the programme. */
        const val LEAD_MS = 2 * 60_000L
        const val ACTION_REMIND = "com.demircantv.app.REMIND"
        /** Opens the app on a channel (from a reminder's notification). */
        const val ACTION_OPEN_CHANNEL = "com.demircantv.app.OPEN_CHANNEL"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_CHANNEL_NAME = "channel_name"
        const val EXTRA_TITLE = "title"
        const val EXTRA_START = "start"
        const val NOTIFICATION_CHANNEL = "reminders"
    }
}

/** The alarm went off: tell the user what starts on which channel; a tap opens it. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderAlarms.ACTION_REMIND) return
        val channelId = intent.getStringExtra(ReminderAlarms.EXTRA_CHANNEL) ?: return
        val channelName = intent.getStringExtra(ReminderAlarms.EXTRA_CHANNEL_NAME).orEmpty()
        val title = intent.getStringExtra(ReminderAlarms.EXTRA_TITLE).orEmpty()
        val start = intent.getLongExtra(ReminderAlarms.EXTRA_START, 0L)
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
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val at = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
        val notification = NotificationCompat.Builder(context, ReminderAlarms.NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText("$channelName · $at'de başlıyor")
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
