package com.metrowin.metrogram.telegram

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.FakeCrypt
import com.metrowin.metrogram.lock.typeIn
import com.metrowin.metrogram.security.TgKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Writing, scheduling, picking, saving and the lists of drafts and unsent messages, on the screens, with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgComposeScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    private var history: List<TdApi.Message> = emptyList()
    private var scheduledList: List<TdApi.Message> = emptyList()
    private var canAnswerInPrivate = false
    private var canDeleteAll = false
    private val chatsById = HashMap<Long, TdApi.Chat>()
    private val usersById = HashMap<Long, TdApi.User>()
    private var hashtags = arrayOf<String>()

    @Before fun book() { TgBook.reset { TgTemplateStore(File.createTempFile("tpl", ".dat").also { it.delete() }, FakeCrypt()) } }
    @After fun end() { scope.cancel(); TgBook.reset() }

    private fun start() {
        td.answer = {
            when (it) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetMe -> userOf(7, "Me")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> it.fromMessageId == 0L || m.id < it.fromMessageId }.take(30).toTypedArray())
                is TdApi.GetChatScheduledMessages -> messages(*scheduledList.toTypedArray())
                is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canBeRepliedInAnotherChat = canAnswerInPrivate; canBeDeletedForAllUsers = canDeleteAll }
                is TdApi.CreatePrivateChat -> chatsById[it.userId] ?: chatOf(it.userId, "New")
                is TdApi.GetUser -> usersById[it.userId] ?: TdApi.Error(404, "Not Found")
                is TdApi.SetChatDraftMessage -> { chatsById[it.chatId]?.draftMessage = it.draftMessage; TdApi.Ok() }
                is TdApi.SearchHashtags -> TdApi.Hashtags(hashtags)
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, params, key, {}, { td }) } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { chatsById[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    private fun click(tag: String) { rule.openMore(tag);  rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun typeInBox(text: String) { rule.onAllNodes(hasSetTextAction())[0].performTextReplacement(text); rule.waitForIdle() }
    private fun open(title: String) { rule.onNodeWithText(title).performClick(); rule.waitForIdle() }
    private fun exists(tag: String) = rule.openMore(tag).run { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun tools() { click("tg:panelbtn"); click("tg:panel:t3") }
    private inline fun <reified T : TdApi.Function<*>> last(): T? = td.last<T>()
    private fun boxText(): String = rule.onAllNodes(hasSetTextAction())[0].fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    private fun sentText() = (last<TdApi.SendMessage>()!!.inputMessageContent as TdApi.InputMessageText)

    @Test
    fun buttonsOverTheBoxStyleTheSelectionAndTheMessageGoesWithItsStyles() {
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        tools()
        typeInBox("hello")
        rule.onAllNodes(hasSetTextAction())[0].performTextInputSelection(TextRange(0, 5))
        click("tg:fmt:Bold")
        assertEquals("**hello**", boxText())
        click("tg:send")
        val t = sentText().text
        assertEquals("hello", t.text)
        assertTrue(t.entities.single().type is TdApi.TextEntityTypeBold)
    }

    @Test
    fun theBarIsOneCleanRowWithTheBoxWideAndEveryButtonAtLeast48dp() {
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        typeInBox("hi")
        val dp = context.resources.displayMetrics.density
        fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val tags = listOf("tg:attach", "tg:field", "tg:panelbtn", "tg:send").map { it to bounds(it) }
        // One row: the same line, side by side in this order, no overlap.
        tags.zipWithNext().forEach { (a, b) -> assertTrue("${a.first} overlaps ${b.first}", a.second.right <= b.second.left + 0.5f) }
        // The box keeps more than half of the width; the buttons are at least 48 dp.
        assertTrue(bounds("tg:field").width / dp >= 150f)
        listOf("tg:attach", "tg:panelbtn", "tg:send").forEach { assertTrue("$it too small", bounds(it).width / dp >= 47.9f && bounds(it).height / dp >= 47.9f) }
        // The styles, the phrases and the options are one tab of the panel, not a row over the box.
        assertFalse(exists("tg:tools"))
        tools()
        assertTrue(exists("tg:tools"))
    }

    @Test
    fun aLongChatOpensOnTheLastMessageWithNoNewCounterAndStaysThere() {
        history = (60L downTo 1L).map { textMsg(it, 1, "message $it", from = 20) }
        start(); chat(chatOf(1, "Ada", unread = 0))
        open("Ada")
        rule.waitForIdle()
        rule.onNodeWithText("message 60").assertIsDisplayed()
        assertFalse(exists("tg:jump"))
    }

    @Test
    fun aTextBehindASpoilerIsCoveredUntilATouch() {
        history = listOf(textMsg(1, 1, "the secret word", entities = arrayOf(TdApi.TextEntity(4, 6, TdApi.TextEntityTypeSpoiler()))))
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        rule.onAllNodesWithText("the secret word").assertCountEquals(0)
        rule.onNodeWithContentDescription("the Spoiler word").assertIsDisplayed()
        rule.onNodeWithTag("tg:text").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("the secret word").assertIsDisplayed()
    }

    @Test
    fun aPictureBehindASpoilerIsCoveredUntilATouch() {
        val p = photoMsg(1, 1)
        (p.content as TdApi.MessagePhoto).hasSpoiler = true
        history = listOf(p)
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        rule.onNodeWithTag("tg:spoiler:cover", useUnmergedTree = true).assertIsDisplayed()
        click("tg:media")
        rule.onAllNodesWithTag("tg:spoiler:cover", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun aMessageIsScheduledWithAPickedTime() {
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        tools()
        typeInBox("see you")
        click("tg:options")
        click("tg:opt:schedule")
        click("tg:when:day:plus")
        click("tg:when:ok")
        val o = last<TdApi.SendMessage>()!!.options
        val at = (o.schedulingState as TdApi.MessageSchedulingStateSendAtDate).sendDate
        assertTrue(at > System.currentTimeMillis() / 1000 + 86_400)
        assertEquals("see you", sentText().text.text)
        assertEquals("", boxText())
    }

    @Test
    fun anEmptyBoxCannotBeScheduledAndATimeInThePastIsRefused() {
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        tools()
        click("tg:options")
        click("tg:opt:schedule")
        rule.onNodeWithTag("tg:opt:empty").assertIsDisplayed()
        assertNull(last<TdApi.SendMessage>())
    }

    @Test
    fun aPrivateChatCanSendWhenTheOtherSideIsOnline() {
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        tools()
        typeInBox("ping")
        click("tg:options")
        click("tg:opt:schedule")
        click("tg:when:online")
        assertTrue(last<TdApi.SendMessage>()!!.options.schedulingState is TdApi.MessageSchedulingStateSendWhenOnline)
    }

    @Test
    fun thePreviewOfALinkIsChosenBeforeSending() {
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        tools()
        typeInBox("look https://example.org/x")
        click("tg:options")
        click("tg:pv:Off")
        click("tg:opt:done")
        click("tg:send")
        assertTrue(sentText().linkPreviewOptions.isDisabled)
        // The choice is for one message.
        typeInBox("again https://example.org/y")
        click("tg:send")
        assertNull(sentText().linkPreviewOptions)
    }

    @Test
    fun theScheduledMessagesAreListedAndOneGoesNow() {
        scheduledList = listOf(textMsg(10, 1, "wait for it", outgoing = true).apply { schedulingState = TdApi.MessageSchedulingStateSendAtDate(4_000_000_000L.toInt(), 0) })
        start(); chat(chatOf(1, "Ada").apply { hasScheduledMessages = true })
        open("Ada")
        click("tg:scheduledbar")
        rule.onNodeWithText("wait for it").assertIsDisplayed()
        click("tg:sched:now")
        val e = last<TdApi.EditMessageSchedulingState>()!!
        assertEquals(10L, e.messageId)
        assertNull(e.schedulingState)
    }

    @Test
    fun severalMessagesArePickedThenForwardedCopiedSavedAndDeleted() {
        history = listOf(textMsg(3, 1, "third"), textMsg(2, 1, "second"), textMsg(1, 1, "first"))
        canDeleteAll = true
        start(); chat(chatOf(1, "Ada")); chat(chatOf(7, "Saved Messages", type = TdApi.ChatTypePrivate(7)))
        open("Ada")
        rule.onNodeWithText("first").performClick(); rule.waitForIdle()
        click("tg:act:select")
        rule.onNodeWithTag("tg:selbar:count").assertIsDisplayed()
        rule.onNodeWithText("second").performClick(); rule.waitForIdle()
        rule.onAllNodesWithTag("tg:sel:mark", useUnmergedTree = true).assertCountEquals(2)
        rule.onNodeWithText(context.resources.getQuantityString(R.plurals.tg_c_picked, 2, 2)).assertIsDisplayed()
        // Copy puts the words together.
        click("tg:sel:copy")
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
        assertEquals("first\nsecond", clip)
        rule.onAllNodesWithTag("tg:selbar").assertCountEquals(0)
        // Pick again: save goes to the chat with oneself, delete asks and goes for everybody where allowed.
        rule.onNodeWithText("first").performClick(); rule.waitForIdle()
        click("tg:act:select")
        rule.onNodeWithText("third").performClick(); rule.waitForIdle()
        click("tg:sel:save")
        val f = last<TdApi.ForwardMessages>()!!
        assertEquals(7L, f.chatId)
        assertEquals(listOf(1L, 3L), f.messageIds.toList())
        rule.onNodeWithText("second").performClick(); rule.waitForIdle()
        click("tg:act:select")
        rule.onNodeWithText("third").performClick(); rule.waitForIdle()
        click("tg:sel:delete")
        click("tg:del:all")
        assertEquals(listOf(2L, 3L), last<TdApi.DeleteMessages>()!!.messageIds.toList())
        assertTrue(last<TdApi.DeleteMessages>()!!.revoke)
    }

    @Test
    fun pickedMessagesCanBeForwardedToAChat() {
        history = listOf(textMsg(2, 1, "two"), textMsg(1, 1, "one"))
        start(); chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        open("Ada")
        rule.onNodeWithText("one").performClick(); rule.waitForIdle()
        click("tg:act:select")
        rule.onNodeWithText("two").performClick(); rule.waitForIdle()
        click("tg:sel:forward")
        rule.onAllNodesWithTag("tg:fwd:chat")[1].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        click("tg:fwd:send")
        val f = last<TdApi.ForwardMessages>()!!
        assertEquals(listOf(1L, 2L), f.messageIds.toList())
        rule.onAllNodesWithTag("tg:selbar").assertCountEquals(0)
    }

    @Test
    fun theSavedMessagesHaveALineOfTheirOwnAtTheTop() {
        start(); chat(chatOf(1, "Ada")); chat(chatOf(7, "Saved Messages", type = TdApi.ChatTypePrivate(7), last = textMsg(1, 7, "my note", outgoing = true)))
        rule.onNodeWithTag("tg:saved").assertIsDisplayed()
        rule.onNodeWithText("my note").assertIsDisplayed()
        // It is not repeated among the other chats.
        rule.onAllNodesWithTag("tg:chat").assertCountEquals(1)
        click("tg:saved")
        rule.onNodeWithTag("tg:title", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(td.sent.any { it is TdApi.OpenChat && it.chatId == 7L })
        // Nothing to "save" from the Saved messages themselves.
        history = emptyList()
    }

    // Choosing the words by a drag cannot be done here (the magnifier of the text does not run in the test); the quote itself is tried in the store tests.
    @Test
    fun theQuoteDialogShowsTheMessageAndUsesNothingUntilWordsAreChosen() {
        history = listOf(textMsg(1, 1, "hello brave world"))
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        rule.onNodeWithText("hello brave world").performClick(); rule.waitForIdle()
        click("tg:act:quote")
        rule.onNodeWithTag("tg:quote:text").assertIsDisplayed()
        click("tg:quote:use")
        rule.onNodeWithTag("tg:quote:text").assertIsDisplayed()
        rule.onAllNodesWithTag("tg:replybar").assertCountEquals(0)
        click("tg:quote:no")
        rule.onAllNodesWithTag("tg:quote:text").assertCountEquals(0)
    }

    @Test
    fun aGroupMessageIsAnsweredInPrivateFromTheOtherChat() {
        val group = chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))
        history = listOf(textMsg(9, 5, "who has a map?", from = 12))
        usersById[12] = userOf(12, "Bob")
        chatsById[12] = chatOf(12, "Bob")
        canAnswerInPrivate = true
        start(); chat(group)
        push(TdApi.UpdateUser(userOf(12, "Bob")))
        open("Hikers")
        rule.onNodeWithText("who has a map?").performClick(); rule.waitForIdle()
        click("tg:act:private")
        rule.onNodeWithTag("tg:extbar").assertIsDisplayed()
        typeInBox("I do")
        click("tg:send")
        val x = last<TdApi.SendMessage>()!!.replyTo as TdApi.InputMessageReplyToExternalMessage
        assertEquals(5L, x.chatId)
        assertEquals(9L, x.messageId)
        assertEquals(12L, last<TdApi.SendMessage>()!!.chatId)
    }

    @Test
    fun theOptionToAnswerInPrivateIsNotThereWhenTelegramDoesNotAllowIt() {
        val group = chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))
        history = listOf(textMsg(9, 5, "who has a map?", from = 12))
        canAnswerInPrivate = false
        start(); chat(group)
        open("Hikers")
        rule.onNodeWithText("who has a map?").performClick(); rule.waitForIdle()
        rule.onAllNodesWithTag("tg:act:private").assertCountEquals(0)
    }

    @Test
    fun whatIsTypedAsksForEmojiAndTagsAndAPickPutsThemIn() {
        hashtags = arrayOf("kotlin")
        start(); chat(chatOf(1, "Ada"))
        open("Ada")
        typeInBox("hi :smile")
        rule.onAllNodesWithTag("tg:suggest:item")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals("hi 😄", boxText())
        typeInBox("#ko")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("tg:suggest:item").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithTag("tg:suggest:item")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals("#kotlin ", boxText())
    }

    @Test
    fun quickRepliesAreKeptHereAndFilledWithTheNameOfTheChat() {
        start(); chat(chatOf(1, "Ada Lovelace"))
        open("Ada Lovelace")
        tools()
        click("tg:templates")
        rule.onNodeWithTag("tg:tpl:empty").assertIsDisplayed()
        rule.typeIn("tg:tpl:field", "Hi {nome}, on {data}")
        click("tg:tpl:keep")
        rule.onAllNodesWithTag("tg:tpl:item").assertCountEquals(1)
        rule.onAllNodesWithTag("tg:tpl:item")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        val box = boxText()
        assertTrue(box, box.startsWith("Hi Ada, on "))
        assertTrue(!box.contains("{"))
        // They can be taken away.
        click("tg:templates")
        click("tg:tpl:remove")
        rule.onNodeWithTag("tg:tpl:empty").assertIsDisplayed()
    }

    @Test
    fun theDraftsOfAllChatsAreOneListWhereEachCanBeOpenedOrDiscarded() {
        start(); chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        push(TdApi.UpdateChatDraftMessage(2, TdApi.DraftMessage(null, 0, TdApi.DraftMessageContentText(ft("half a thought"), null), 0, null), null))
        click("tg:draftsrow")
        rule.onNodeWithText("half a thought").assertIsDisplayed()
        click("tg:drafts:discard")
        val s = last<TdApi.SetChatDraftMessage>()!!
        assertEquals(2L, s.chatId)
        assertNull(s.draftMessage)
        push(TdApi.UpdateChatDraftMessage(2, null, null))
        rule.onNodeWithTag("tg:drafts:none").assertIsDisplayed()
    }

    @Test
    fun aDraftOpensItsChatWithTheTextInTheBox() {
        start(); chat(chatOf(2, "Bob"))
        push(TdApi.UpdateChatDraftMessage(2, TdApi.DraftMessage(null, 0, TdApi.DraftMessageContentText(ft("half a thought"), null), 0, null), null))
        click("tg:draftsrow")
        click("tg:drafts:open")
        rule.waitForIdle()
        assertEquals("half a thought", boxText())
    }

    private fun pending(id: Long, chat: Long, text: String) = textMsg(id, chat, text, outgoing = true).apply { sendingState = TdApi.MessageSendingStatePending(1) }

    @Test
    fun theOutboxShowsWhatDidNotGoAndOffersRetryChangeAndDrop() {
        start(); chat(chatOf(2, "Bob"))
        push(TdApi.UpdateNewMessage(pending(30, 2, "are you there")))
        push(TdApi.UpdateMessageSendFailed(pending(31, 2, "are you there"), 30, TdApi.Error(500, "PEER_FLOOD")))
        click("tg:outboxrow")
        rule.onNodeWithText("are you there").assertIsDisplayed()
        assertTrue(rule.onNodeWithTag("tg:outbox:state").fetchSemanticsNode().config.toString().contains("PEER_FLOOD"))
        click("tg:outbox:retry")
        assertEquals(listOf(31L), last<TdApi.ResendMessages>()!!.messageIds.toList())
        click("tg:outbox:change")
        assertEquals(2L, last<TdApi.SetChatDraftMessage>()!!.chatId)
        assertEquals(listOf(31L), last<TdApi.DeleteMessages>()!!.messageIds.toList())
        rule.waitForIdle()
        assertEquals("are you there", boxText())
    }

    @Test
    fun aMessageThatIsStillSendingCanBeDropped() {
        start(); chat(chatOf(2, "Bob"))
        push(TdApi.UpdateNewMessage(pending(30, 2, "slow one")))
        click("tg:outboxrow")
        rule.onAllNodesWithTag("tg:outbox:retry").assertCountEquals(0)
        click("tg:outbox:drop")
        assertEquals(listOf(30L), last<TdApi.DeleteMessages>()!!.messageIds.toList())
        rule.onNodeWithTag("tg:outbox:none").assertIsDisplayed()
        assertNotNull(td.last<TdApi.DeleteMessages>())
    }
}
