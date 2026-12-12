package com.metrowin.metrogram.notify

import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The page of the notifications: what each control saves and what it starts or stops. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class NotifySettingsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val says = MutableStateFlow<Map<NKind, TdApi.ScopeNotificationSettings>>(emptyMap())
    private val saved get() = NotifyPrefs.load(context)
    private fun jobs() = context.getSystemService(JobScheduler::class.java)

    private fun page() { rule.setContent { NotifyPage(says) }; rule.waitForIdle() }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }

    @Test
    fun theDefaultIsTheSoberOneAndNothingIsStarted() {
        page()
        assertEquals(NotifyOptions(), saved)
        assertNull(jobs().getPendingJob(NotifyControl.JOB_ID))
        assertNull(shadowOf(context as android.app.Application).nextStartedService)
        rule.onAllNodesWithTag("tg:n:battery").assertCountEquals(0)
    }

    @Test
    fun theModesStartAndStopTheirOwnWork() {
        page()
        click("tg:n:mode:Periodic")
        assertEquals(RecvMode.Periodic, saved.mode)
        val job = jobs().getPendingJob(NotifyControl.JOB_ID)
        assertNotNull(job)
        assertEquals(15 * 60 * 1000L, job!!.intervalMillis)
        assertTrue("survives a restart of the phone", job.isPersisted)
        rule.onNodeWithTag("tg:n:battery").assertExists()

        click("tg:n:mode:Realtime")
        assertEquals(RecvMode.Realtime, saved.mode)
        assertNull(jobs().getPendingJob(NotifyControl.JOB_ID))
        assertEquals(NotifyService::class.java.name, shadowOf(context as android.app.Application).nextStartedService.component!!.className)

        click("tg:n:mode:OpenOnly")
        assertEquals(RecvMode.OpenOnly, saved.mode)
        assertNull(jobs().getPendingJob(NotifyControl.JOB_ID))
        assertEquals(NotifyService::class.java.name, shadowOf(context as android.app.Application).nextStoppedService.component!!.className)
        rule.onAllNodesWithTag("tg:n:battery").assertCountEquals(0)
    }

    @Test
    fun theChoiceOfWhatToShowIsSaved() {
        page()
        click("tg:n:reveal:Never")
        assertEquals(Reveal.Never, saved.reveal)
        click("tg:n:reveal:Always")
        assertEquals(Reveal.Always, saved.reveal)
        click("tg:n:names")
        assertTrue(saved.names)
    }

    @Test
    fun soundAndVibrationAreChosenPerKindOfChat() {
        page()
        click("tg:n:sound:Group")
        assertFalse(NKind.Group in saved.sound)
        assertTrue(NKind.Private in saved.sound)
        click("tg:n:vib:Channel")
        assertFalse(NKind.Channel in saved.vibration)
        click("tg:n:sound:Group")
        assertTrue(NKind.Group in saved.sound)
    }

    @Test
    fun silenceForATimeIsSavedAndShownAndCanBeLiftedAgain() {
        page()
        val before = System.currentTimeMillis()
        click("tg:n:mute:8")
        assertTrue(saved.muteUntil >= before + 8 * 3_600_000L)
        rule.onNodeWithTag("tg:n:muted").assertExists()
        click("tg:n:mute:0")
        assertEquals(0L, saved.muteUntil)
        rule.onAllNodesWithTag("tg:n:muted").assertCountEquals(0)
    }

    @Test
    fun whenAndroidHasNotificationsOffThePageSaysSoAndOffersTheWay() {
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        page()
        rule.onNodeWithTag("tg:n:permoff").assertExists()
        rule.onNodeWithTag("tg:n:perm").assertExists()
    }

    @Test
    fun whatTelegramSetForAKindOfChatIsSaidButNotChanged() {
        page()
        rule.onAllNodesWithTag("tg:n:says").assertCountEquals(0)
        says.value = mapOf(NKind.Group to TdApi.ScopeNotificationSettings(3600, 1, true, false, false, 0, false, false, false))
        rule.waitForIdle()
        rule.onNodeWithTag("tg:n:says").assertExists()
        assertEquals(NotifyOptions(), saved)
    }

    @Test
    fun theFirstTimeItExplainsAndAsksOnceAndNotNowIsFinal() {
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        var start by mutableIntStateOf(0)
        rule.setContent { key(start) { NotifyAskDialog() } }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:n:ask").assertExists()
        click("tg:n:ask:no")
        assertTrue(NotifyPrefs.asked(context))
        rule.onAllNodesWithTag("tg:n:ask").assertCountEquals(0)
        // A new start: it does not come back.
        start++
        rule.waitForIdle()
        rule.onAllNodesWithTag("tg:n:ask").assertCountEquals(0)
    }

    @Test
    fun allowAndKeepListeningSetsTheRealTimeModeSoThatMessagesComeWithTheAppClosed() {
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        rule.setContent { NotifyAskDialog() }
        rule.waitForIdle()
        click("tg:n:ask:live")
        assertEquals(RecvMode.Realtime, NotifyPrefs.load(context).mode)
        assertTrue(NotifyPrefs.asked(context))
    }

    @Test
    fun theShortcutsFileNamesTheTargetOfTheNewMessageAction() {
        // The static shortcut sends this action and the activity turns it into the contacts page.
        TgOpen.compose.value = false
        TgOpen.offer(android.content.Intent(NotifyIds.ACTION_NEW))
        assertTrue(TgOpen.compose.value)
        TgOpen.compose.value = false
        TgOpen.offer(android.content.Intent(NotifyIds.ACTION_OPEN).putExtra(NotifyIds.EXTRA_CHAT, 42L))
        assertEquals(42L, TgOpen.chat.value)
        TgOpen.chat.value = 0
        assertEquals(R.string.tg_n_shortcut_new.let { context.getString(it) }, "New message")
    }
}
