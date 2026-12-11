package com.metrowin.metrogram.notify

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.TelegramScreen
import com.metrowin.metrogram.telegram.TgParams
import com.metrowin.metrogram.telegram.TgShare
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.chatOf
import com.metrowin.metrogram.telegram.messages
import com.metrowin.metrogram.telegram.textMsg
import com.metrowin.metrogram.telegram.userOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A tap on a notification or a shortcut takes the account to the chat (or to the new message page), whenever the account is ready. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class NotifyOpenScreenTest {
    @get:Rule val rule = createComposeRule()

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()

    @After fun end() { scope.cancel(); TgOpen.chat.value = 0; TgOpen.compose.value = false; TgOpen.saved.value = false; TgShare.clear() }

    private fun start(known: Boolean = true) {
        td.answer = {
            when (it) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages(textMsg(5, it.chatId, "the words in the chat"))
                is TdApi.GetMe -> userOf(9, "Me")
                is TdApi.CreatePrivateChat -> chatOf(9, "Saved messages")
                is TdApi.GetContacts -> TdApi.Users(0, LongArray(0))
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td }) } }
        rule.runOnIdle { td.auth(TdApi.AuthorizationStateReady()) }
        rule.waitForIdle()
        if (known) { rule.runOnIdle { td.push(TdApi.UpdateNewChat(chatOf(1, "Ada"))) }; rule.waitForIdle() }
    }

    @Test
    fun aTapOnANotificationOpensItsChat() {
        start()
        rule.runOnIdle { TgOpen.chat.value = 1 }
        rule.waitForIdle()
        rule.onNodeWithText("the words in the chat").assertIsDisplayed()
    }

    @Test
    fun theRequestWaitsForTheChatToBeKnown() {
        start(known = false)
        rule.runOnIdle { TgOpen.chat.value = 1 }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:chats").assertIsDisplayed()
        rule.runOnIdle { td.push(TdApi.UpdateNewChat(chatOf(1, "Ada"))) }
        rule.waitForIdle()
        rule.onNodeWithText("the words in the chat").assertIsDisplayed()
    }

    @Test
    fun theShortcutNewMessageOpensTheContactsPageReadyToChoose() {
        start()
        rule.runOnIdle { TgOpen.compose.value = true }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:new").assertIsDisplayed()
    }

    @Test
    fun somethingSharedFromAnotherAppOpensTheChoiceOfChatAndNothingIsSent() {
        start()
        rule.runOnIdle { TgShare.offer(ApplicationProvider.getApplicationContext(), Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "a link")) }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:share:what").assertIsDisplayed()
        rule.onNodeWithTag("tg:share:chat:1").assertIsDisplayed()
        assertTrue(td.sent.none { it is TdApi.SendMessage })
    }

    @Test
    fun theQuickTileOpensTheChatWithOneself() {
        start()
        rule.runOnIdle { TgOpen.saved.value = true }
        rule.waitForIdle()
        assertTrue(!TgOpen.saved.value)
        assertTrue(td.sent.any { it is TdApi.CreatePrivateChat && it.userId == 9L })
        rule.onNodeWithText("the words in the chat").assertIsDisplayed()
    }
}
