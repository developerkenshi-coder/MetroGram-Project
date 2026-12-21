package com.metrowin.metrogram.notify

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.LocalData
import com.metrowin.metrogram.telegram.TgLocal
import com.metrowin.metrogram.telegram.TgLocalBook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "Read later": one alarm of the system for each reminder, the notification it makes, and what the wipe of the local data does to both. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgReminderTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val nm: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val local = TgLocal()

    @Before fun start() { TgLocalBook.reset { local } }
    @After fun end() { TgLocalBook.reset() }

    private fun fire(id: Int) = ReminderReceiver().onReceive(context, Intent(context, ReminderReceiver::class.java).setAction(TgReminders.ACTION).putExtra(TgReminders.EXTRA_ID, id))
    private fun shown() = nm.activeNotifications.filter { it.tag == "tgl" }

    @Test
    fun aReminderIsAnAlarmAtItsTimeAndTheNotificationNamesTheChat() {
        val l = local.readLater(7, 55, 2_000_000_000L, "Ada")
        TgReminders.schedule(context, l, now = 1_000_000L)
        assertEquals(2_000_000_000_000L, alarms.nextScheduledAlarm!!.triggerAtTime)
        fire(l.id)
        val n = shown().single().notification
        assertEquals("Ada", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(context.getString(R.string.tg_o_later_notice), n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        // Nothing of the message in it, and nothing of the chat on the lock screen.
        assertEquals(context.getString(R.string.app_name), n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
    }

    @Test
    fun aTimeThatIsPastRingsSoonAndTheChatIsNotNamedWhenNotificationsKeepNamesBack() {
        NotifyPrefs.save(context, NotifyOptions(reveal = Reveal.Never))
        val l = local.readLater(7, 0, 5, "Ada")
        TgReminders.schedule(context, l, now = 1_000_000L)
        assertEquals(1_003_000L, alarms.nextScheduledAlarm!!.triggerAtTime)
        fire(l.id)
        assertEquals(context.getString(R.string.app_name), shown().single().notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test
    fun aReminderThatWasTickedOffOrIsUnknownShowsNothing() {
        val l = local.readLater(7, 0, 5, "Ada")
        local.doneLater(l.id)
        fire(l.id)
        fire(999)
        assertTrue(shown().isEmpty())
    }

    @Test
    fun cancelTakesTheAlarmAndTheNotificationAway() {
        val l = local.readLater(7, 0, 2_000_000_000L, "Ada")
        TgReminders.schedule(context, l, now = 1L)
        fire(l.id)
        TgReminders.cancel(context, l.id)
        assertNull(alarms.nextScheduledAlarm)
        assertTrue(shown().isEmpty())
    }

    @Test
    fun aRestartSetsEveryAlarmAgain() {
        local.readLater(1, 0, 2_000_000_000L, "A")
        local.readLater(2, 0, 2_100_000_000L, "B")
        TgReminders.rearm(context)
        assertEquals(2, alarms.scheduledAlarms.size)
        BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(2, alarms.scheduledAlarms.size)
    }

    @Test
    fun anIntentThatIsNotFromTheSystemDoesNotSetAnythingAgain() {
        local.readLater(1, 0, 2_000_000_000L, "A")
        BootReceiver().onReceive(context, Intent("made.up.by.another.app"))
        assertEquals(0, alarms.scheduledAlarms.size)
        BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    @Test
    fun theWipeOfTheLocalDataRemovesTheNotesTheLabelsAndTheAlarms() {
        local.setNote(1, "private")
        val l = local.readLater(1, 0, 2_000_000_000L, "A")
        TgReminders.schedule(context, l)
        LocalData.wipe(context, logOut = false)
        assertNull(alarms.nextScheduledAlarm)
        assertEquals("", local.note(1))
        assertTrue(local.data.value.later.isEmpty())
        assertNotNull(TgLocalBook.of(context))
    }
}
