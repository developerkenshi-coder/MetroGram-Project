package com.metrowin.metrogram.telegram

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.ScreenGuard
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

/** Secret chats on the screens: the lock in the list and in the conversation, the banner, the key and the timer, and the way to make one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1600dp")
class TgSecretScreenTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val chats = HashMap<Long, TdApi.Chat>()
    private val users = HashMap<Long, TdApi.User>()
    private var extra: (TdApi.Function<*>) -> TdApi.Object? = { null }

    @After fun end() = scope.cancel()

    private fun start() {
        td.answer = { f ->
            extra(f) ?: when (f) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages(textMsg(1, f.chatId, "see you at ten"))
                is TdApi.GetChat -> chats[f.chatId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetUser -> users[f.userId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetUserFullInfo -> TdApi.UserFullInfo().apply { groupInCommonCount = 0 }
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td }) } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { chats[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    private fun click(tag: String) { rule.openMore(tag);  rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.openMore(tag).run { rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun soon(tag: String) { rule.openMore(tag);  rule.waitUntil(3000) { exists(tag) }; rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()
    private fun secretChat(state: TdApi.SecretChatState = TdApi.SecretChatStateReady(), key: ByteArray = byteArrayOf(1, 2, 3, 4)) = TdApi.SecretChat(3, 9, state, true, key, 144)
    private fun eve() = chatOf(20, "Eve", type = TdApi.ChatTypeSecret(3, 9), last = textMsg(1, 20, "see you at ten"))

    private fun openEve(state: TdApi.SecretChatState = TdApi.SecretChatStateReady()) {
        extra = { f -> if (f is TdApi.GetSecretChat) secretChat(state) else null }
        start()
        push(TdApi.UpdateSecretChat(secretChat(state)))
        chat(eve())
        rule.onNodeWithText("Eve").performClick(); rule.waitForIdle()
    }

    @Test
    fun theListShowsALockOnASecretChatAndNotOnAnother() {
        start()
        push(TdApi.UpdateSecretChat(secretChat()))
        chat(eve()); chat(chatOf(5, "Ada", last = textMsg(2, 5, "hi")))
        assertEquals(1, rule.onAllNodesWithTag("tg:lockicon", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun theConversationHasTheLockTheBannerAndAProtectedWindow() {
        openEve()
        soon("tg:lock")
        rule.onNodeWithTag("tg:secret:state", useUnmergedTree = true).assertExists()
        assertTrue("the window is secure whatever the choice", ScreenGuard.forced.value)
        rule.onNodeWithText(context.getString(R.string.tg_sc_ready)).assertExists()
    }

    @Test
    fun theWindowIsNoLongerForcedOnceTheSecretChatIsLeft() {
        var show by mutableStateOf(true)
        val conv = TgConv(20, "Eve", TgChatKind.Secret, emptyList(), true, false, null, true, "", secret = TgSecretState.Ready)
        val s = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
        rule.setContent { if (show) SecretBanner(conv, s) }
        rule.waitForIdle()
        assertTrue(ScreenGuard.forced.value)
        show = false
        rule.waitForIdle()
        assertFalse(ScreenGuard.forced.value)
    }

    @Test
    fun aWaitingSecretChatSaysSoAndAClosedOneSaysNothingMoreCanBeSent() {
        openEve(TdApi.SecretChatStatePending())
        soon("tg:lock")
        rule.onNodeWithText(context.getString(R.string.tg_sc_pending)).assertExists()
        push(TdApi.UpdateSecretChat(secretChat(TdApi.SecretChatStateClosed())))
        rule.onNodeWithText(context.getString(R.string.tg_sc_closed)).assertExists()
        assertFalse(exists("tg:field"))
    }

    @Test
    fun aMessageOfASecretChatOffersNoCopyNoForwardNoSave() {
        openEve()
        soon("tg:lock")
        rule.onNodeWithText("see you at ten").performClick(); rule.waitForIdle()
        assertTrue(exists("tg:act:reply"))
        assertFalse(exists("tg:act:copy") || exists("tg:act:forward"))
    }

    @Test
    fun theInfoPageShowsTheKeyAndSetsTheTimer() {
        openEve()
        soon("tg:lock")
        click("tg:titlebar")
        soon("tg:secret:key")
        rule.onNodeWithText("0102 0304").assertExists()
        click("tg:secret:set:3600")
        assertEquals(3600, all<TdApi.SetChatMessageAutoDeleteTime>().single().messageAutoDeleteTime)
    }

    @Test
    fun startingASecretChatFromAPersonAsksFirstAndOpensTheNewChat() {
        users[7] = userOf(7, "Ada")
        extra = { f -> if (f is TdApi.CreateNewSecretChat) eve().also { chats[20] = it } else null }
        start()
        chat(chatOf(7, "Ada", last = textMsg(2, 7, "hi")))
        rule.onNodeWithText("Ada").performClick(); rule.waitForIdle()
        click("tg:titlebar")
        soon("tg:info:secret")
        click("tg:info:secret")
        assertTrue("it asks first", all<TdApi.CreateNewSecretChat>().isEmpty())
        click("tg:ask:no")
        assertTrue(all<TdApi.CreateNewSecretChat>().isEmpty())
        click("tg:info:secret"); click("tg:ask:yes")
        assertEquals(7L, all<TdApi.CreateNewSecretChat>().single().userId)
    }

    @Test
    fun theInfoPageOffersASoundForTheChatAndAPrivateNoteForTheContact() {
        users[7] = userOf(7, "Ada")
        extra = { f -> when (f) {
            is TdApi.GetSavedNotificationSounds -> TdApi.NotificationSounds(arrayOf(TdApi.NotificationSound().apply { id = 4; title = "Ping"; duration = 2 }))
            is TdApi.GetUserFullInfo -> TdApi.UserFullInfo().apply { note = TdApi.FormattedText("met at the fair", emptyArray()) }
            else -> null
        } }
        start()
        chat(chatOf(7, "Ada", last = textMsg(2, 7, "hi")))
        rule.onNodeWithText("Ada").performClick(); rule.waitForIdle()
        click("tg:titlebar")
        soon("tg:info:sound")
        click("tg:info:sound")
        soon("tg:sound:item")
        click("tg:sound:item")
        assertEquals(4L, all<TdApi.SetChatNotificationSettings>().last().notificationSettings.soundId)
        click("tg:sound:default")
        assertTrue(all<TdApi.SetChatNotificationSettings>().last().notificationSettings.useDefaultSound)
    }

    @Test
    fun aPrivateNoteForAContactIsReadAndSaved() {
        users[7] = userOf(7, "Ada")
        extra = { f -> if (f is TdApi.GetUserFullInfo) TdApi.UserFullInfo().apply { note = TdApi.FormattedText("met at the fair", emptyArray()) } else null }
        start()
        chat(chatOf(7, "Ada", last = textMsg(2, 7, "hi")))
        rule.onNodeWithText("Ada").performClick(); rule.waitForIdle()
        click("tg:titlebar")
        soon("tg:info:private")
        click("tg:info:private")
        soon("tg:private:note")
        rule.onNodeWithText("met at the fair").assertExists()
        click("tg:private:save")
        assertEquals(7L, all<TdApi.SetUserNote>().single().userId)
        assertEquals("met at the fair", all<TdApi.SetUserNote>().single().note.text)
        soon("tg:private:saved")
    }

    @Test
    fun aSecretChatNeverOffersToStartAnotherOne() {
        openEve()
        soon("tg:lock")
        click("tg:titlebar")
        soon("tg:secret:key")
        assertFalse(exists("tg:info:secret"))
    }
}
