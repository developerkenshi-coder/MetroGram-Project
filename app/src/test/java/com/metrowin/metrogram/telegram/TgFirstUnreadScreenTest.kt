package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertCountEquals
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.TgKey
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

/** A chat with messages that wait opens at the first one not read, not at the last message. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgFirstUnreadScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()

    @After fun end() = scope.cancel()

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }

    private fun openWith(lastRead: Long, unread: Int) {
        val history = (80 downTo 1).map { textMsg(it.toLong(), 5, "m$it", from = 5) }
        td.answer = {
            when (it) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> it.fromMessageId == 0L || m.id < it.fromMessageId }.take(it.limit).toTypedArray())
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td }) } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
        push(TdApi.UpdateNewChat(chatOf(5, "Ada", unread = unread, last = history.first()).apply { lastReadInboxMessageId = lastRead }))
        rule.onNodeWithText("Ada").performClick()
        rule.waitForIdle()
    }

    @Test
    fun theFirstMessageNotReadIsAtTheTopAndTheLastOneIsFarBelow() {
        openWith(lastRead = 10, unread = 70)
        rule.onNodeWithText("m11").assertIsDisplayed()
        rule.onAllNodesWithText("m80").assertCountEquals(0)
        // What is on the screen is read: the first one is told, the last one is not.
        val seen = td.sent.filterIsInstance<TdApi.ViewMessages>().flatMap { it.messageIds.toList() }
        assertTrue(seen.toString(), 11L in seen && 80L !in seen)
    }

    @Test
    fun withNothingWaitingItOpensAtTheLastMessage() {
        openWith(lastRead = 80, unread = 0)
        rule.onNodeWithText("m80").assertIsDisplayed()
    }
}
