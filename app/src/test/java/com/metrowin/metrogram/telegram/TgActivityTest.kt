package com.metrowin.metrogram.telegram

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.Crypt
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The statistics: what is counted and when, what is kept and dropped, the file, and the page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgActivityTest {
    @get:Rule val rule = createComposeRule()
    private val utc = ZoneId.of("UTC")
    private var now = 1_800_000_000_000L
    private val day = 1_800_000_000 / 86_400
    private fun at(dayBack: Int, hour: Int) = ((day - dayBack) * 86_400L + hour * 3_600L + 60).toInt()
    private fun activity(on: Boolean = true, file: File? = null, crypt: Crypt? = null, gap: Long = 0) = TgActivity(file, crypt, { utc }, { now }, gap).also { it.setEnabled(on) }
    private val today get() = LocalDate.ofEpochDay(day.toLong())

    private object Plain : Crypt { override fun encrypt(plain: String) = "x" + plain.reversed(); override fun decrypt(text: String) = text.drop(1).reversed() }

    @Test
    fun nothingIsCountedWhileItIsOff() {
        val a = activity(on = false)
        a.record(1, at(0, 10), false)
        assertTrue(a.data().days.isEmpty() && a.data().chats.isEmpty())
        assertEquals(-1, a.summary(today).peakHour)
    }

    @Test
    fun aMessageAddsToItsDayItsHourAndItsChatAndNeverKeepsAnyText() {
        val a = activity()
        a.record(7, at(0, 9), false); a.record(7, at(0, 9), true); a.record(8, at(1, 22), false)
        val s = a.summary(today)
        assertEquals(2, s.received); assertEquals(1, s.sent)
        assertEquals(2, s.days.last().second); assertEquals(1, s.days[s.days.size - 2].second)
        assertEquals(listOf(7L to 2, 8L to 1), s.topChats)
        assertEquals(2, s.hours[9]); assertEquals(1, s.hours[22]); assertEquals(9, s.peakHour)
        assertFalse(a.data().toJson().contains("text"))
    }

    @Test
    fun updatesOfTdlibCountNewMessagesOnly() {
        val a = activity()
        a.onUpdate(TdApi.UpdateNewMessage(textMsg(1, 5, "secret words", outgoing = true, date = at(0, 3))))
        a.onUpdate(TdApi.UpdateChatTitle(5, "x"))
        assertEquals(1, a.summary(today).sent)
        assertFalse(a.data().toJson().contains("secret"))
    }

    @Test
    fun oldDaysAndTheQuietestChatsAreLetGo() {
        val a = activity()
        a.record(1, at(TgActivity.KEEP_DAYS + 5, 1), false)
        assertTrue("too old to count", a.data().days.isEmpty())
        (1L..TgActivity.MAX_CHATS + 20L).forEach { a.record(it, at(0, 1), false) }
        a.record(5000, at(0, 1), false); a.record(5000, at(0, 1), false)
        assertEquals(TgActivity.MAX_CHATS, a.data().chats.size)
        assertTrue("the busy one stays", 5000L in a.data().chats)
    }

    @Test
    fun theFileIsSealedReadBackAndWiped() {
        val f = File.createTempFile("activity", ".dat").also { it.delete() }
        val a = activity(file = f, crypt = Plain)
        a.record(7, at(0, 9), false)
        a.flush()
        assertTrue(f.exists()); assertFalse(f.readText().contains("\"chats\""))
        val b = TgActivity(f, Plain, { utc }, { now })
        assertTrue(b.enabled); assertEquals(1, b.summary(today).received)
        b.erase()
        assertTrue(b.enabled); assertEquals(0, b.summary(today).received)
        b.wipe()
        assertFalse(f.exists()); assertFalse(b.enabled)
    }

    @Test
    fun theFileIsNotWrittenForEveryMessageButAtMostEveryGap() {
        val f = File.createTempFile("activity", ".dat").also { it.delete() }
        val a = activity(file = f, crypt = Plain, gap = 20_000)
        a.record(1, at(0, 1), false)
        val first = f.readText()
        now += 1_000
        a.record(1, at(0, 1), false)
        assertEquals("not written again so soon", first, f.readText())
        now += 25_000
        a.record(1, at(0, 1), false)
        assertEquals(3, TgActivity(f, Plain, { utc }, { now }).summary(today).received)
    }

    @Test
    fun archivedChatsAreLeftOutWhenAsked() {
        val a = activity()
        a.archived = { it == 2L }
        fun message(chat: Long) = org.drinkless.tdlib.TdApi.UpdateNewMessage(org.drinkless.tdlib.TdApi.Message().also { it.chatId = chat; it.date = at(0, 9) })
        a.onUpdate(message(2))
        a.setSkipArchived(true)
        a.onUpdate(message(1)); a.onUpdate(message(2))
        assertEquals(2, a.summary(today).received)
        assertEquals(listOf(1L to 1), a.summary(today).topChats)
        assertTrue(TgActivityData.fromJson(a.data().toJson()).skipArchived)
    }

    @Test
    fun thePageSaysOffAtFirstThenShowsTotalsDaysChatsAndPeak() {
        android.provider.Settings.System.putString(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver, android.provider.Settings.System.TIME_12_24, "24")
        val a = activity(on = false)
        rule.setContent { TgActivityPage(a, { "Chat $it" }, today) }
        rule.onNodeWithTag("tg:act:off").assertIsDisplayed()
        rule.onNodeWithTag("tg:act:on").performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertTrue(a.enabled)
        rule.onNodeWithTag("tg:act:empty").assertIsDisplayed()
        a.record(7, at(0, 9), false); a.record(7, at(0, 9), true); a.record(8, at(2, 21), false)
        rule.waitForIdle()
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        rule.onNodeWithTag("tg:act:totals").assertTextEquals(ctx.getString(R.string.tg_l10_act_totals, 2, 1))
        rule.onNodeWithTag("tg:act:today").assertTextEquals(ctx.getString(R.string.tg_l10_act_today, 2))
        rule.onNodeWithTag("tg:act:chat:0").assertIsDisplayed()
        rule.onAllNodesWithTag("tg:act:day:13").assertCountEquals(1)
        rule.onNodeWithTag("tg:act:peak").assertTextEquals(ctx.getString(R.string.tg_l10_act_peak, "09:00"))
        rule.onNodeWithTag("tg:act:erase").performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(0, a.summary(today).received)
        rule.onNodeWithTag("tg:act:empty").assertIsDisplayed()
    }
}
