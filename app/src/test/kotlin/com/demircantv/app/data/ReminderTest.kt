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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.ZoneId
import java.time.ZonedDateTime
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

    @Test
    fun goneRemindersLoseTheirAlarmsAndTheTimeReadsAsSpoken() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val now = System.currentTimeMillis()
        val a = Reminder("ch:trt1.tr", "TRT 1", now + 60 * 60_000L, now + 120 * 60_000L, "Kuruluş Osman", listId = "main")
        val b = Reminder("ch:ntv", "NTV", now + 90 * 60_000L, now + 120 * 60_000L, "Spor Gündemi")
        val alarms = ReminderAlarms(app)
        val shadow = shadowOf(app.getSystemService(AlarmManager::class.java))
        alarms.sync(listOf(a, b), now)
        assertEquals(2, shadow.scheduledAlarms.size)
        // Taken off elsewhere (the limit, a restored backup): only the one still there keeps its alarm.
        alarms.sync(listOf(a), now)
        assertEquals(a.start - ReminderAlarms.LEAD_MS, shadow.scheduledAlarms.single().triggerAtMs)
        alarms.sync(emptyList(), now)
        assertTrue(shadow.scheduledAlarms.isEmpty())

        // The list a reminder was set in is kept; one saved without it still reads.
        val settings = SettingsStore(app)
        settings.addReminder(a)
        settings.addReminder(b)
        assertEquals(setOf("main", null), settings.reminders.first().map { it.listId }.toSet())
        settings.removeReminder(a.key)
        settings.removeReminder(b.key)

        val zone = ZoneId.of("Europe/Istanbul")
        fun at(h: Int, m: Int) = startsAtText(ZonedDateTime.of(2027, 1, 1, h, m, 0, 0, zone).toInstant().toEpochMilli(), zone)
        assertEquals("20:30'da başlıyor", at(20, 30))
        assertEquals("21:00'de başlıyor", at(21, 0))
        assertEquals("19:45'te başlıyor", at(19, 45))
        assertEquals("18:40'ta başlıyor", at(18, 40))
    }
}
