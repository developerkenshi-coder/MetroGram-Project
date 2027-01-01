package com.metrowin.metrogram.notify

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.LocalData
import com.metrowin.metrogram.telegram.TgBirthday
import com.metrowin.metrogram.telegram.TgBirthdays
import com.metrowin.metrogram.telegram.TgContact
import com.metrowin.metrogram.telegram.TgLocal
import com.metrowin.metrogram.telegram.TgLocalBook
import com.metrowin.metrogram.telegram.TgStore
import com.metrowin.metrogram.telegram.userOf
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The birthdays of the contacts (98): what is read from Telegram, who is next, the daily alarm, the notification and the greeting that is ready but never sent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgBirthdayTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val nm: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val local = TgLocal()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()

    @Before fun start() { TgLocalBook.reset { local } }
    @After fun end() { TgLocalBook.reset(); scope.cancel() }

    private fun shown() = nm.activeNotifications.filter { it.tag == "tgb" }
    private fun ring() = BirthdayReceiver().onReceive(context, Intent(context, BirthdayReceiver::class.java).setAction(TgBirthdayAlarm.ACTION))
    private val today = LocalDate.of(2026, 12, 9)

    @Test
    fun theScanKeepsTheBirthdaysOfTheContactsThatHaveOneAndNothingSentOut() = runBlocking {
        val store = TgStore(scope, { f ->
            sent += f
            when (f) {
                is TdApi.GetContacts -> TdApi.Users(3, longArrayOf(1, 2, 3))
                is TdApi.GetUser -> userOf(f.userId, "P${f.userId}", "Family")
                is TdApi.GetUserFullInfo -> TdApi.UserFullInfo().apply { if (f.userId != 2L) birthdate = TdApi.Birthdate(if (f.userId == 1L) 9 else 31, if (f.userId == 1L) 12 else 2, 0) } // 31 February is no day
                else -> TdApi.Ok()
            }
        }, local = local)
        assertEquals(1, TgBirthdays(store).scan())
        assertEquals(mapOf(1L to TgBirthday(9, 12, 0, "P1 Family")), local.data.value.birthdays)
        assertTrue(sent.none { it is TdApi.SendMessage })
    }

    @Test
    fun theNextBirthdaysAreInOrderWithTheAgeTheyReach() {
        val b = mapOf(
            1L to TgBirthday(9, 12, 1990, "Ada"), 2L to TgBirthday(12, 12, 0, "Bob"), 3L to TgBirthday(10, 12, 2000, "Carl"), 4L to TgBirthday(8, 12, 1970, "Past"),
            5L to TgBirthday(29, 2, 0, "Leap"), 6L to TgBirthday(1, 1, 2001, "NewYear"),
        )
        val next = TgBirthdays.upcoming(b, today, within = 30)
        assertEquals(listOf("Ada", "Carl", "Bob", "NewYear"), next.map { it.name })
        assertEquals(listOf(0, 1, 3, 23), next.map { it.daysLeft })
        assertEquals(listOf(36, 26, null, 26), next.map { it.turning })
        // Today only, for the reminder of the morning.
        assertEquals(listOf("Ada"), TgBirthdays.upcoming(b, today, within = 0).map { it.name })
        // The leap day of a year that has none is looked at as the first of March.
        assertEquals(82, TgBirthdays.upcoming(b, today, within = 100).first { it.name == "Leap" }.daysLeft)
    }

    @Test
    fun theGreetingIsMadeOfTheFirstNameAndIsOnlyText() {
        assertEquals("Happy birthday, Ada! 🎂", TgBirthdays.greeting("Happy birthday, %1\$s! 🎂", "Ada Lovelace"))
        assertEquals("Happy birthday, Ada! 🎂", TgBirthdays.greeting("Happy birthday, %1\$s! 🎂", " Ada "))
    }

    @Test
    fun theAlarmIsTheNextNineInTheMorningAndOnlyWhenTheReminderIsOn() {
        assertEquals(LocalDateTime.of(2026, 12, 9, 9, 0), TgBirthdayAlarm.nextAt(LocalDateTime.of(2026, 12, 9, 7, 30)))
        assertEquals(LocalDateTime.of(2026, 12, 10, 9, 0), TgBirthdayAlarm.nextAt(LocalDateTime.of(2026, 12, 9, 9, 0)))
        assertEquals(LocalDateTime.of(2026, 12, 10, 9, 0), TgBirthdayAlarm.nextAt(LocalDateTime.of(2026, 12, 9, 22, 0)))
        TgBirthdayAlarm.arm(context)
        assertNull(alarms.nextScheduledAlarm) // off by default
        local.setBirthdayRemind(true)
        TgBirthdayAlarm.arm(context, LocalDateTime.of(2026, 12, 9, 7, 30))
        assertNotNull(alarms.nextScheduledAlarm)
        local.setBirthdayRemind(false)
        TgBirthdayAlarm.arm(context)
        assertNull(alarms.nextScheduledAlarm)
    }

    @Test
    fun theMorningNotificationNamesTheContactAndOpensTheChatWithAGreetingAndNothingIsSent() {
        local.setBirthdayRemind(true)
        val other = LocalDate.now().plusDays(3)
        local.setBirthdays(mapOf(7L to TgBirthday(LocalDate.now().dayOfMonth, LocalDate.now().monthValue, 0, "Ada Lovelace"), 8L to TgBirthday(other.dayOfMonth, other.monthValue, 0, "Other")))
        ring()
        val n = shown().single().notification
        assertEquals(context.getString(R.string.tg_bd_notice, "Ada Lovelace"), n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(context.getString(R.string.tg_bd_notice_plain), n.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        // The next morning is set again, by the receiver itself.
        assertNotNull(alarms.nextScheduledAlarm)
        // The touch opens the chat of that person with the greeting asked for.
        val i = shadowOf(n.contentIntent).savedIntent
        assertEquals(7L, i.getLongExtra(NotifyIds.EXTRA_CHAT, 0))
        assertTrue(i.getBooleanExtra(NotifyIds.EXTRA_GREET, false))
        TgOpen.offer(i)
        assertEquals(7L, TgOpen.greet.value)
        assertEquals(7L, TgOpen.chat.value)
        TgOpen.greet.value = 0; TgOpen.chat.value = 0
    }

    @Test
    fun withNotificationsWithoutNamesNoNameIsShown() {
        NotifyPrefs.save(context, NotifyOptions(reveal = Reveal.Never))
        local.setBirthdayRemind(true)
        local.setBirthdays(mapOf(7L to TgBirthday(LocalDate.now().dayOfMonth, LocalDate.now().monthValue, 0, "Ada Lovelace")))
        ring()
        assertEquals(context.getString(R.string.tg_bd_notice_plain), shown().single().notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun nothingShowsWhenTheReminderIsOffOrNobodyHasABirthdayToday() {
        local.setBirthdays(mapOf(7L to TgBirthday(LocalDate.now().dayOfMonth, LocalDate.now().monthValue, 0, "Ada")))
        ring()
        assertTrue(shown().isEmpty()) // off
        local.setBirthdayRemind(true)
        local.setBirthdays(mapOf(7L to TgBirthday(LocalDate.now().plusDays(3).dayOfMonth, LocalDate.now().plusDays(3).monthValue, 0, "Ada")))
        ring()
        assertTrue(shown().isEmpty())
    }

    @Test
    fun theWipeTakesTheDatesTheAlarmAndTheNotificationAway() {
        local.setBirthdayRemind(true)
        local.setBirthdays(mapOf(7L to TgBirthday(LocalDate.now().dayOfMonth, LocalDate.now().monthValue, 0, "Ada")))
        ring()
        assertFalse(shown().isEmpty())
        LocalData.wipe(context, logOut = false)
        assertNull(alarms.nextScheduledAlarm)
        assertTrue(shown().isEmpty())
        assertTrue(local.data.value.birthdays.isEmpty() && !local.data.value.birthdayRemind)
    }

    @Test
    fun aRestartSetsTheAlarmAgain() {
        local.setBirthdayRemind(true)
        BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNotNull(alarms.nextScheduledAlarm)
    }
}
