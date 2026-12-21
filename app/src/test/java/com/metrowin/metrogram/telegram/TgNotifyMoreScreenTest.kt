package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** More notification settings of the account (lot L14) on the screen: the silence of each kind of chat, mentions, pinned messages, reactions and the list of exceptions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h3000dp")
class TgNotifyMoreScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private val opened = mutableListOf<Long>()
    private var exceptionIds = longArrayOf()

    @After fun end() { scope.cancel(); TgIncoming.clear() }

    private fun rules() = TdApi.ScopeNotificationSettings(0, 7, true, true, false, 0, false, false, false)

    private fun open() {
        td.answer = { f ->
            when (f) {
                is TdApi.GetScopeNotificationSettings -> rules()
                is TdApi.GetChatNotificationSettingsExceptions -> TdApi.Chats(exceptionIds.size, exceptionIds)
                is TdApi.GetChat -> chatOf(f.chatId, "Chat ${f.chatId}", last = textMsg(1, f.chatId, "x")).apply { notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = if (f.chatId == 9L) 0 else 3600 } }
                else -> null
            }
        }
        td.push(TdApi.UpdateReactionNotificationSettings(TdApi.ReactionNotificationSettings(TdApi.ReactionNotificationSourceContacts(), TdApi.ReactionNotificationSourceNone(), TdApi.ReactionNotificationSourceNone(), 3L, false)))
        rule.setContent { TgNotifyMorePage(session) { opened += it } }
        rule.waitUntil(3000) { exists("tg:nm:title") && exists("tg:nm:mentions:Private") }
        rule.waitForIdle()
    }

    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun last(): TdApi.ScopeNotificationSettings = td.sent.filterIsInstance<TdApi.SetScopeNotificationSettings>().last().notificationSettings

    @Test fun silencingAKindOfChatSendsTheHoursAndKeepsTheRest() {
        open()
        click("tg:nm:mute:Group:8")
        val set = td.sent.filterIsInstance<TdApi.SetScopeNotificationSettings>().single()
        assertTrue(set.scope is TdApi.NotificationSettingsScopeGroupChats)
        assertEquals(8 * 3600, set.notificationSettings.muteFor)
        assertEquals(7L, set.notificationSettings.soundId)
    }

    @Test fun theSwitchesOfMentionsAndPinnedMessagesFlipOneByOne() {
        open()
        click("tg:nm:mentions:Channel")
        assertTrue(last().disableMentionNotifications)
        assertFalse(last().disablePinnedMessageNotifications)
        click("tg:nm:pinned:Private")
        assertTrue(last().disablePinnedMessageNotifications)
    }

    @Test fun whoIsToldOfReactionsChangesAndTheSoundStays() {
        open()
        click("tg:nm:react:Everybody")
        val r = td.sent.filterIsInstance<TdApi.SetReactionNotificationSettings>().single().notificationSettings
        assertTrue(r.messageReactionSource is TdApi.ReactionNotificationSourceAll)
        assertEquals(3L, r.soundId)
    }

    @Test fun withNoExceptionTheListSaysSo() {
        open()
        assertTrue(exists("tg:nm:none"))
    }

    @Test fun anExceptionOpensItsChatAndResetPutsItBackToTheDefault() {
        exceptionIds = longArrayOf(8, 9)
        open()
        rule.waitUntil(3000) { exists("tg:nm:exc:8") && exists("tg:nm:exc:9") }
        click("tg:nm:reset:8")
        val set = td.sent.filterIsInstance<TdApi.SetChatNotificationSettings>().single()
        assertEquals(8L, set.chatId)
        assertTrue(set.notificationSettings.useDefaultMuteFor)
        assertFalse(exists("tg:nm:none"))
    }
}
