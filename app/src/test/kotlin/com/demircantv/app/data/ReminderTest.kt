package com.demircantv.app.data

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ReminderTest {

    @Test
    fun theAlarmComesBeforeTheProgrammeAndItsNotificationOpensTheChannel() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val now = System.currentTimeMillis()
        val later = Reminder("ch:trt1.tr", "TRT 1", now + 60 * 60_000L, now + 120 * 60_000L, "Kuruluş Osman")
        val soon = Reminder("ch:ntv", "NTV", now + 60_000L, now + 30 * 60_000L, "Spor Gündemi")
        val gone = Reminder("ch:ntv", "NTV", now - 60_000L, now + 30 * 60_000L, "Başladı")
        val alarms = ReminderAlarms(app)
        alarms.sync(listOf(later, soon, gone), now)

        val shadow = shadowOf(app.getSystemService(AlarmManager::class.java))
        val set = shadow.scheduledAlarms.sortedBy { it.triggerAtMs }
        assertEquals(2, set.size) // not the one that has begun
        assertEquals(now + 1_000, set[0].triggerAtMs) // less than two minutes away: at once
        assertEquals(later.start - ReminderAlarms.LEAD_MS, set[1].triggerAtMs)
        // Setting it again moves it instead of adding a second alarm.
        alarms.schedule(later, now)
        assertEquals(2, shadow.scheduledAlarms.size)

        val fired = shadowOf(set[1].operation).savedIntent
        ReminderReceiver().onReceive(app, fired)
        val notification = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("Kuruluş Osman", notification.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString().startsWith("TRT 1 · "))
        val open = shadowOf(notification.contentIntent).savedIntent
        assertEquals(ReminderAlarms.ACTION_OPEN_CHANNEL, open.action)
        assertEquals("ch:trt1.tr", open.getStringExtra(ReminderAlarms.EXTRA_CHANNEL))

        alarms.cancel(later)
        alarms.cancel(soon)
        assertTrue(shadow.scheduledAlarms.isEmpty())
    }
}
