package com.metrowin.metrogram.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TgChatKind
import com.metrowin.metrogram.telegram.TgChatRow
import com.metrowin.metrogram.telegram.TgLocal
import com.metrowin.metrogram.telegram.previewOf
import java.time.LocalDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The page of focus and alerts, the summary of the morning and the battery rule, with what each control saves and what it starts or stops. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class CalmScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = context as android.app.Application
    private val local = TgLocal()
    private val saved get() = CalmPrefs.load(context)
    private fun jobs() = context.getSystemService(JobScheduler::class.java)
    private val nm get() = context.getSystemService(NotificationManager::class.java)

    @Before fun clean() {
        CalmPrefs.save(context, CalmOptions()); CalmPrefs.setLastMode(context, null); NotifyPrefs.save(context, NotifyOptions())
        jobs().cancelAll(); nm.cancelAll(); CarVoice.reset()
        context.getSystemService(AlarmManager::class.java).cancel(android.app.PendingIntent.getBroadcast(context, 0, Intent(), android.app.PendingIntent.FLAG_IMMUTABLE))
    }

    private fun page(names: (Long) -> String = { "" }) { rule.setContent { CalmPage(local, names) }; rule.waitForIdle() }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun type(tag: String, text: String) { rule.onAllNodes(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).onFirst().performTextReplacement(text); rule.waitForIdle() }
    private fun battery(level: Int, plugged: Boolean = false) = context.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, level).putExtra(BatteryManager.EXTRA_SCALE, 100).putExtra(BatteryManager.EXTRA_PLUGGED, if (plugged) 1 else 0))

    @Test
    fun everythingIsOffByDefaultAndTheControlsOfAFeatureShowOnlyWhenItIsOn() {
        page()
        assertEquals(CalmOptions(), saved)
        assertFalse(exists("tg:c:from")); assertFalse(exists("tg:c:scount")); assertFalse(exists("tg:c:mat")); assertFalse(exists("tg:c:voiceheadset")); assertFalse(exists("tg:c:bhigh"))
        rule.onNodeWithTag("tg:c:vip:none").assertIsDisplayed()
        assertNull("nothing is scheduled", jobs().getPendingJob(BatteryAuto.JOB_ID))
    }

    @Test
    fun theFocusHoursAreChosenByDayAndByHalfHours() {
        page()
        click("tg:c:focus")
        assertTrue(saved.focus)
        click("tg:c:day:6"); click("tg:c:day:7")
        assertEquals(CalmRules.ALL_DAYS and (1 shl 5).inv() and (1 shl 6).inv(), saved.days)
        assertEquals(22 * 60, saved.from)
        click("tg:c:from:more")
        assertEquals(22 * 60 + 30, saved.from)
        click("tg:c:to:less"); click("tg:c:to:less")
        assertEquals(6 * 60, saved.to)
        // The hours wrap around midnight in both directions.
        repeat(3) { click("tg:c:from:more") }
        assertEquals(0, saved.from)
        click("tg:c:from:less")
        assertEquals(23 * 60 + 30, saved.from)
    }

    @Test
    fun theVipChatsAreListedByNameAndTakenOffWithATouch() {
        local.setVip(7, true); local.setVip(8, true)
        page { if (it == 7L) "Ada" else "" }
        rule.onNodeWithTag("tg:c:vip:7").assertIsDisplayed()
        click("tg:c:vip:7")
        assertEquals(setOf(8L), local.data.value.vips)
        assertFalse(exists("tg:c:vip:7"))
    }

    @Test
    fun theCalendarAsksItsPermissionOnlyAtTheTouchAndStaysOffWithoutIt() {
        page()
        rule.onNodeWithTag("tg:c:cal:denied").assertIsDisplayed()
        click("tg:c:cal")
        assertFalse("not turned on without the permission", saved.calendar)
        assertNotNull("the question of the system was started", shadowOf(app).nextStartedActivity)
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        click("tg:c:cal")
        assertTrue(saved.calendar)
        assertFalse(exists("tg:c:cal:denied"))
        click("tg:c:cal")
        assertFalse(saved.calendar)
    }

    @Test
    fun wordsAreAddedKeptSealedAndRemoved() {
        page()
        type("tg:c:kw:field", "  Deadline ")
        click("tg:c:kw:add")
        assertEquals(listOf("deadline"), local.data.value.keywords)
        assertTrue("the words are not in the plain preferences", context.getSharedPreferences("tgcalm", Context.MODE_PRIVATE).all.values.none { it.toString().contains("deadline") })
        rule.onNodeWithTag("tg:c:kw:rm:deadline").assertIsDisplayed()
        click("tg:c:kw:rm:deadline")
        assertTrue(local.data.value.keywords.isEmpty())
    }

    @Test
    fun theQuietForABusyChatHasStepsThatStayInRange() {
        page()
        click("tg:c:smart")
        assertTrue(saved.smart)
        repeat(30) { click("tg:c:scount:less") }
        assertEquals(5, saved.smartCount)
        click("tg:c:scount:more")
        assertEquals(10, saved.smartCount)
        click("tg:c:swindow:more"); click("tg:c:squiet:less")
        assertEquals(6, saved.smartWindow)
        assertEquals(45, saved.smartQuiet)
    }

    @Test
    fun theMorningSummaryArmsAndDisarmsItsAlarm() {
        val am = shadowOf(context.getSystemService(AlarmManager::class.java))
        page()
        assertNull(am.nextScheduledAlarm)
        click("tg:c:morning")
        assertTrue(saved.morning)
        val at = am.nextScheduledAlarm
        assertNotNull(at)
        assertEquals(MorningAlarm.ACTION, shadowOf(at!!.operation).savedIntent.action)
        click("tg:c:mat:more")
        assertEquals(8 * 60 + 30, saved.morningAt)
        click("tg:c:morning")
        assertFalse(saved.morning)
        assertNull("the alarm is gone", am.nextScheduledAlarm)
    }

    @Test
    fun readingAloudIsOffUntilTurnedOnAndTurningItOffStopsAReading() {
        var stopped = 0
        CarVoice.make = { VoiceFlow(object : Speaker { override fun speak(text: String, onDone: () -> Unit) {}; override fun stop() { stopped++ } }, object : AnswerKeys { override fun arm(onYes: () -> Unit, onNo: () -> Unit) {}; override fun release() {} }) }
        CarVoice.offer(context, "words", "announce")
        page()
        click("tg:c:voice")
        assertTrue(saved.voice)
        assertTrue(saved.voiceHeadset)
        click("tg:c:voiceheadset")
        assertFalse(saved.voiceHeadset)
        val before = stopped
        click("tg:c:voice")
        assertFalse(saved.voice)
        assertTrue("an offer that waited is dropped", stopped > before)
        CarVoice.reset(); CarVoice.make = { VoiceFlow(SystemSpeaker(it), HeadsetKeys(it)) }
    }

    @Test
    fun theBatteryRuleStartsItsJobKeepsTheThresholdsApartAndStopsWithIt() {
        page()
        click("tg:c:bat")
        assertTrue(saved.batteryAuto)
        val job = jobs().getPendingJob(BatteryAuto.JOB_ID)
        assertNotNull(job)
        assertEquals(15 * 60 * 1000L, job!!.intervalMillis)
        repeat(20) { click("tg:c:bhigh:less") }
        assertEquals("the high level stays 5 above the low one", saved.batteryLow + 5, saved.batteryHigh)
        repeat(20) { click("tg:c:blow:more") }
        assertTrue(saved.batteryLow <= saved.batteryHigh - 5)
        click("tg:c:bat")
        assertNull(jobs().getPendingJob(BatteryAuto.JOB_ID))
        assertNull(CalmPrefs.lastMode(context))
    }

    @Test
    fun theModeThatRunsFollowsTheLevelAndNeverStartsAServiceUnlessChosen() {
        val o = NotifyOptions(mode = RecvMode.Realtime)
        NotifyPrefs.save(context, o)
        CalmPrefs.save(context, CalmOptions(batteryAuto = true))
        battery(15)
        NotifyControl.apply(context, o)
        assertNull("only when open: no job", jobs().getPendingJob(NotifyControl.JOB_ID))
        assertNull(shadowOf(app).nextStartedService)
        assertEquals(RecvMode.OpenOnly, CalmPrefs.lastMode(context))
        battery(30)
        NotifyControl.apply(context, o)
        assertNotNull("every 15 minutes", jobs().getPendingJob(NotifyControl.JOB_ID))
        battery(90)
        NotifyControl.apply(context, o)
        assertNull(jobs().getPendingJob(NotifyControl.JOB_ID))
        assertEquals(NotifyService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        // A person who chose the periodic mode never gets the service, however full the battery is.
        val p = NotifyOptions(mode = RecvMode.Periodic)
        CalmPrefs.setLastMode(context, null)
        battery(100)
        NotifyControl.apply(context, p)
        assertNotNull(jobs().getPendingJob(NotifyControl.JOB_ID))
        assertNull(shadowOf(app).nextStartedService)
        // On a charger the choice runs even at 3 percent.
        battery(3, plugged = true)
        assertEquals(RecvMode.Periodic, BatteryAuto.effective(context, p))
    }

    @Test
    fun withTheRuleOffTheChosenModeRunsWhateverTheLevel() {
        battery(2)
        assertEquals(RecvMode.Realtime, BatteryAuto.effective(context, NotifyOptions(mode = RecvMode.Realtime)))
    }

    @Test
    fun theNotificationPageHasTheDoorAndSaysWhichModeRunsNow() {
        var opened = 0
        CalmPrefs.save(context, CalmOptions(batteryAuto = true))
        NotifyPrefs.save(context, NotifyOptions(mode = RecvMode.Realtime))
        battery(10)
        rule.setContent { NotifyPage(MutableStateFlow(emptyMap()), onCalm = { opened++ }) }
        rule.waitForIdle()
        click("tg:n:calm")
        assertEquals(1, opened)
        rule.onNodeWithTag("tg:n:effective").assertIsDisplayed()
    }

    @Test
    fun theDoorIsNotThereWhereThePageHasNoRoute() {
        rule.setContent { NotifyPage(MutableStateFlow(emptyMap())) }
        rule.waitForIdle()
        rule.onAllNodesWithTag("tg:n:calm").assertCountEquals(0)
    }

    // ---- the summary of the morning

    private fun row(id: Long, title: String, unread: Int, muted: Boolean = false, marked: Boolean = false, saved: Boolean = false, request: Long = 0) =
        TgChatRow(id, title, TgChatKind.Private, previewOf(null), 0, unread, muted, false, null, null, saved = saved, markedUnread = marked, request = request)

    private fun summaryText(n: Notification) = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT).mapNotNull { n.extras.getCharSequence(it)?.toString() }.joinToString("|") +
        "|" + (n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("|") ?: "") + "|" + (n.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TEXT) ?: "")

    @Test
    fun onlyTheChatsThatCountAreCounted() {
        val rows = MorningAlarm.rowsOf(
            listOf(row(1, "Ada", 3), row(2, "Muted", 9, muted = true), row(3, "Saved", 4, saved = true), row(4, "Stranger", 2, request = 99), row(5, "Mark", 0, marked = true), row(6, "None", 0)),
        )
        assertEquals(listOf(CalmRules.Unread("Ada", 3), CalmRules.Unread("Mark", 1)), rows)
    }

    @Test
    fun theSummaryHasNumbersPerChatAndNeverAWordOfAMessage() {
        MorningAlarm.show(context, listOf(CalmRules.Unread("Ada", 3), CalmRules.Unread("Team", 9)))
        val n = nm.activeNotifications.single { it.tag == "tgm" }.notification
        val text = summaryText(n)
        assertTrue(text, text.contains(context.getString(R.string.tg_l9_morning_text, 12, 2)))
        assertTrue(text, text.contains("Team · 9"))
        assertTrue(text, text.contains("Ada · 3"))
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        val pub = n.publicVersion!!
        assertFalse("the lock screen has the total only", (pub.extras.getCharSequence(Notification.EXTRA_TITLE).toString() + pub.extras.getCharSequence(Notification.EXTRA_TEXT)).contains("Ada"))
    }

    @Test
    fun withoutNamesAllowedTheSummaryHasOnlyTheTotalsAndNothingUnreadMakesNoNotification() {
        NotifyPrefs.save(context, NotifyOptions(reveal = Reveal.Never))
        MorningAlarm.show(context, listOf(CalmRules.Unread("Ada", 3)))
        val text = summaryText(nm.activeNotifications.single { it.tag == "tgm" }.notification)
        assertFalse(text, text.contains("Ada"))
        assertTrue(text, text.contains(context.getString(R.string.tg_l9_morning_text, 3, 1)))
        MorningAlarm.show(context, emptyList())
        assertTrue("an empty morning takes the old one away", nm.activeNotifications.none { it.tag == "tgm" })
    }

    @Test
    fun theAlarmIsForTheNextChosenHourAndTheReceiverSetsTheNextOne() {
        CalmPrefs.save(context, CalmOptions(morning = true, morningAt = 7 * 60 + 30))
        MorningAlarm.arm(context, LocalDateTime.of(2026, 12, 7, 8, 0))
        val am = shadowOf(context.getSystemService(AlarmManager::class.java))
        val first = am.nextScheduledAlarm!!
        MorningAlarm.arm(context, LocalDateTime.of(2026, 12, 7, 7, 0))
        // Same alarm replaced: the later arming (07:00) is for 07:30 the same day, 
        assertTrue(am.nextScheduledAlarm!!.triggerAtTime < first.triggerAtTime)
        MorningAlarm.cancel(context)
        CalmPrefs.save(context, CalmOptions())
        MorningAlarm.arm(context)
        assertNull(am.nextScheduledAlarm)
    }
}
