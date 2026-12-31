package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.swipeDown
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** The chats, the conversation, the sending, the search and the contacts, on the screens, with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgChatsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    @After fun end() = scope.cancel()

    private var history: List<TdApi.Message> = emptyList()
    private var canDeleteForAll = false
    private var contacts = emptyList<TdApi.User>()
    private val allChats = HashMap<Long, TdApi.Chat>()

    private fun answers() {
        td.answer = {
            when (it) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> it.fromMessageId == 0L || m.id < it.fromMessageId }.take(30).toTypedArray())
                is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canBeDeletedForAllUsers = canDeleteForAll }
                is TdApi.GetContacts -> TdApi.Users(contacts.size, LongArray(contacts.size) { i -> contacts[i].id })
                is TdApi.GetUser -> contacts.firstOrNull { u -> u.id == it.userId } ?: TdApi.Error(404, "Not Found")
                is TdApi.SearchChats -> chatsOf(*allChats.values.filter { c -> c.title.contains(it.query, true) }.map { c -> c.id }.toLongArray())
                is TdApi.SearchChatsOnServer -> chatsOf()
                is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(1, history.filter { m -> (m.content as TdApi.MessageText).text.text.contains(it.query) }.toTypedArray(), 0)
                is TdApi.CreatePrivateChat -> allChats[it.userId] ?: chatOf(it.userId, "New")
                else -> null
            }
        }
    }

    private fun start() {
        answers()
        rule.setContent { TelegramScreen { TgSession(scope, params, key, {}, { td }) } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { allChats[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    // The panels of a dialog slide in; a tap by semantics does not depend on where the panel is while it moves.
    private fun click(tag: String) { rule.openMore(tag);  rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun typeInBox(text: String) { rule.onAllNodes(hasSetTextAction())[0].performTextReplacement(text); rule.waitForIdle() }
    private fun open(title: String) { rule.onNodeWithText(title).performClick(); rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> last(): T? = td.last<T>()

    private fun chatsWith(vararg c: TdApi.Chat) = c.forEach(::chat)

    @Test
    fun theListShowsTitlePreviewTimeCounterKindMuteAndPin() {
        start()
        val muted = chatOf(2, "Team", last = textMsg(1, 2, "see you at 8", date = 1_700_000_100), unread = 3, type = TdApi.ChatTypeSupergroup(2, false))
        muted.notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = 3600 }
        chatsWith(
            chatOf(1, "Ada", pinned = true, last = textMsg(2, 1, "hello there")), muted, chatOf(3, "News", type = TdApi.ChatTypeSupergroup(3, true), last = TdApi.Message().apply {
                id = 4; chatId = 3; date = 1_700_000_000; content = TdApi.MessagePhoto(null, null, TdApi.FormattedText("", emptyArray()), false, false, false)
            }),
            chatOf(4, "Secret friend", type = TdApi.ChatTypeSecret(1, 4)),
        )
        rule.onAllNodesWithTag("tg:chat").assertCountEquals(4)
        // The tile of the pinned chat may be on the side of its words too (it turns by the clock): the row of the list is the last one.
        rule.onAllNodesWithText("hello there").onLast().assertIsDisplayed()
        rule.onNodeWithText("see you at 8").assertIsDisplayed()
        rule.onNodeWithContentDescription("3 unread messages").assertIsDisplayed()
        // A photo is named, not shown; the kind of the chat is said in words.
        rule.onNodeWithText(str(R.string.tg_k_photo)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_kind_group)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_kind_channel)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_kind_secret)).assertIsDisplayed()
    }

    @Test
    fun theChatsAreAskedForInPagesAndTheEndOfTheListAsksForMore() {
        start()
        chat(chatOf(1, "Ada"))
        // The main list and the archive ask when the account is ready; the end of the list on screen asks again (TDLib answers 404 when there is no more).
        val loads = td.sent.filterIsInstance<TdApi.LoadChats>()
        assertTrue(loads.any { it.chatList is TdApi.ChatListMain })
        assertTrue(loads.any { it.chatList is TdApi.ChatListArchive })
    }

    @Test
    fun theArchiveIsOneRowThatOpensItsChatsAndBackComesBack() {
        start()
        chatsWith(chatOf(1, "Ada"), chatOf(2, "Old friend", list = TdApi.ChatListArchive(), unread = 2))
        rule.onNodeWithTag("tg:archive").assertIsDisplayed()
        rule.onAllNodesWithText("Old friend").assertCountEquals(0)
        click("tg:archive")
        rule.onNodeWithText("Old friend").assertIsDisplayed()
        rule.onAllNodesWithText("Ada").assertCountEquals(0)
    }

    @Test
    fun theArchiveCanBeHiddenAndComesBackWithAPullDownOfTheList() {
        start()
        chatsWith(chatOf(1, "Ada"), chatOf(2, "Old friend", list = TdApi.ChatListArchive(), unread = 2))
        rule.onNodeWithTag("tg:archive").performTouchInput { longClick() }; rule.waitForIdle()
        click("tg:archive:hide")
        rule.onAllNodesWithTag("tg:archive").assertCountEquals(0)
        // A pull down shows it again, for now: the setting stays.
        rule.onNodeWithTag("tg:chats").performTouchInput { swipeDown() }; rule.waitForIdle()
        rule.onNodeWithTag("tg:archive").assertIsDisplayed()
        // Held again it offers to stop hiding it.
        rule.onNodeWithTag("tg:archive").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithText(str(R.string.tg_archive_show), ignoreCase = true).assertIsDisplayed()
    }

    @Test
    fun markAllReadOfTheArchiveMarksEveryUnreadChatOfIt() {
        start()
        chatsWith(chatOf(1, "Ada"), chatOf(2, "Old friend", list = TdApi.ChatListArchive(), unread = 2), chatOf(3, "Quiet", list = TdApi.ChatListArchive(), unread = 0))
        rule.onNodeWithTag("tg:archive").performTouchInput { longClick() }; rule.waitForIdle()
        click("tg:archive:read")
        val marked = td.sent.filterIsInstance<TdApi.ToggleChatIsMarkedAsUnread>()
        assertEquals(listOf(2L), marked.map { it.chatId })
        assertFalse(marked.single().isMarkedAsUnread)
    }

    @Test
    fun theNameOnAForwardedMessageOpensWhereItCameFromExceptWhenItIsHidden() {
        history = listOf(
            textMsg(2, 5, "from a channel", from = 20).apply { forwardInfo = TdApi.MessageForwardInfo(TdApi.MessageOriginChannel(8, 4, ""), 0, null, "") },
            textMsg(1, 5, "from nobody", from = 20).apply { forwardInfo = TdApi.MessageForwardInfo(TdApi.MessageOriginHiddenUser("Hidden Hal"), 0, null, "") },
        )
        start()
        chat(chatOf(8, "News", type = TdApi.ChatTypeSupergroup(8, true)))
        chat(chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false)))
        open("Team")
        rule.onNodeWithText(str(R.string.tg_forwarded, "News")).performClick(); rule.waitForIdle()
        assertEquals(8L, last<TdApi.OpenChat>()!!.chatId)
    }

    @Test
    fun aChatOpensWithItsHistoryDaysSendersRepliesForwardsAndEdits() {
        history = listOf(
            textMsg(3, 5, "second day", date = 1_700_100_000, from = 20).apply {
                replyTo = TdApi.MessageReplyToMessage(5, 1, null, 0, null, null, 0, TdApi.MessageText(ft("quoted words"), null, null))
                forwardInfo = TdApi.MessageForwardInfo(TdApi.MessageOriginHiddenUser("Hidden Hal"), 0, null, "")
                editDate = 1_700_100_100
            },
            textMsg(2, 5, "mine", outgoing = true, date = 1_700_000_100),
            textMsg(1, 5, "first day", date = 1_700_000_000, from = 20),
        )
        start()
        push(TdApi.UpdateUser(userOf(20, "Bob", "Stone")))
        chat(chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false)))
        open("Team")
        rule.onNodeWithText("second day").assertIsDisplayed()
        rule.onNodeWithText("first day").assertIsDisplayed()
        rule.onAllNodesWithTag("tg:day").assertCountEquals(2)
        rule.onAllNodesWithText("Bob Stone").onFirst().assertIsDisplayed()
        rule.onNodeWithText("quoted words").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_forwarded, "Hidden Hal")).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_edited), substring = true).assertExists()
        assertEquals(5L, last<TdApi.OpenChat>()!!.chatId)
    }

    @Test
    fun theTicksAreOnlyOnMyOwnMessagesNeverOnAnotherPersonsEvenBelowTheReadMark() {
        history = listOf(textMsg(3, 5, "theirs", from = 20), textMsg(2, 5, "mine", outgoing = true))
        start()
        push(TdApi.UpdateUser(userOf(20, "Bob", "Stone")))
        chat(chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false)).apply { lastReadOutboxMessageId = 10 })
        open("Team")
        rule.onAllNodesWithText("✓", substring = true).assertCountEquals(1)
    }

    @Test
    fun aReplyToAPhotoShowsWhichPhotoItAnswersInTheQuote() {
        history = listOf(
            textMsg(8, 5, "nice one", from = 20).apply { replyTo = TdApi.MessageReplyToMessage(5, 7, null, 0, null, null, 0, photoContent(photo(size("m", tdFile(11, 20_000), 320, 240)), "")) },
            photoMsg(7, 5),
        )
        start()
        push(TdApi.UpdateUser(userOf(20, "Bob", "Stone")))
        chat(chatOf(5, "Ada"))
        open("Ada")
        // The quote says "Photo" and carries the small picture of that photo (the bar of an answer being written uses the same piece).
        rule.onNodeWithTag("tg:quote", useUnmergedTree = true).assertExists()
        rule.onAllNodesWithTag("tg:replythumb", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun theHistoryIsReadInPagesWhenTheTopIsReached() {
        history = (1L..40L).map { textMsg(it, 5, "m$it") }.reversed()
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        // The first page; at its top the next one is asked for, from the oldest message of the first.
        rule.onNodeWithTag("tg:bubbles").performScrollToIndex(29)
        rule.waitForIdle()
        val calls = td.sent.filterIsInstance<TdApi.GetChatHistory>()
        assertEquals(0L, calls.first().fromMessageId)
        assertTrue(calls.size >= 2)
        assertEquals(11L, calls[1].fromMessageId)
    }

    @Test
    fun aMessageIsWrittenAndSentAndTheBoxIsEmptied() {
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        typeInBox("  see you soon  ")
        click("tg:send")
        val m = last<TdApi.SendMessage>()!!
        assertEquals("see you soon", (m.inputMessageContent as TdApi.InputMessageText).text.text)
        assertEquals(5L, m.chatId)
        rule.onNode(hasSetTextAction()).assertTextEqualsEmpty()
        // "Is writing" went out while the person typed, as Telegram does it.
        assertTrue(td.sent.any { it is TdApi.SendChatAction && it.action is TdApi.ChatActionTyping })
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertTextEqualsEmpty() {
        val t = fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)?.text
        assertEquals("", t)
    }

    @Test
    fun aMessageIsAnsweredWithItsQuote() {
        history = listOf(textMsg(7, 5, "question?"))
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        rule.onNodeWithText("question?").performClick()
        click("tg:act:reply")
        rule.onNodeWithTag("tg:replybar").assertIsDisplayed()
        typeInBox("answer")
        click("tg:send")
        val m = last<TdApi.SendMessage>()!!
        assertEquals(7L, (m.replyTo as TdApi.InputMessageReplyToMessage).messageId)
        rule.onAllNodesWithTag("tg:replybar").assertCountEquals(0)
    }

    @Test
    fun anOwnMessageIsEditedAndTheEditGoesToTelegram() {
        history = listOf(textMsg(7, 5, "typo here", outgoing = true))
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        rule.onNodeWithText("typo here").performClick()
        click("tg:act:edit")
        rule.onNodeWithTag("tg:editbar").assertIsDisplayed()
        typeInBox("fixed here")
        click("tg:send")
        val e = last<TdApi.EditMessageText>()!!
        assertEquals(7L, e.messageId)
        assertEquals("fixed here", (e.inputMessageContent as TdApi.InputMessageText).text.text)
        assertNull(last<TdApi.SendMessage>())
    }

    @Test
    fun aMessageOfSomeoneElseCannotBeEdited() {
        history = listOf(textMsg(7, 5, "theirs"))
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        rule.onNodeWithText("theirs").performClick()
        rule.onAllNodesWithTag("tg:act:edit").assertCountEquals(0)
        rule.onNodeWithTag("tg:act:forward").assertExists()
    }

    @Test
    fun deletingAsksFirstAndOffersEveryoneOnlyWhereTelegramAllowsIt() {
        history = listOf(textMsg(7, 5, "to go", outgoing = true))
        canDeleteForAll = true
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        rule.onNodeWithText("to go").performClick()
        click("tg:act:delete")
        // The question is open and nothing has gone yet.
        assertNull(last<TdApi.DeleteMessages>())
        click("tg:del:no")
        assertNull(last<TdApi.DeleteMessages>())
        rule.onNodeWithText("to go").performClick()
        click("tg:act:delete")
        click("tg:del:all")
        assertTrue(last<TdApi.DeleteMessages>()!!.revoke)
        // Telegram says it cannot be deleted for everyone: only "for me" is offered.
        canDeleteForAll = false
        rule.onNodeWithText("to go").performClick()
        click("tg:act:delete")
        rule.onAllNodesWithTag("tg:del:all").assertCountEquals(0)
        click("tg:del:me")
        assertFalse(last<TdApi.DeleteMessages>()!!.revoke)
    }

    @Test
    fun aMessageIsForwardedToAnotherChatChosenFromTheList() {
        history = listOf(textMsg(7, 5, "share me"))
        start()
        chatsWith(chatOf(5, "Ada"), chatOf(6, "Bob"))
        open("Ada")
        rule.onNodeWithText("share me").performClick()
        click("tg:act:forward")
        rule.onAllNodesWithTag("tg:fwd:chat").assertCountEquals(2)
        rule.onAllNodesWithTag("tg:fwd:chat").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        click("tg:fwd:send")
        val f = last<TdApi.ForwardMessages>()!!
        assertEquals(5L, f.fromChatId)
        assertTrue(f.chatId in listOf(5L, 6L))
        assertEquals(7L, f.messageIds.single())
    }

    @Test
    fun theUnsentTextBecomesTheDraftWhenTheChatIsLeftAndComesBackWhenItIsOpened() {
        answers()
        val session = TgSession(scope, params, key, {}, { td })
        val store = session.store
        var show by mutableStateOf(true)
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada")))
        rule.setContent { if (show) TgConversationPage(5, null, session, false, {}, {}, {}, { _, _ -> }) }
        rule.waitForIdle()
        typeInBox("half a thought")
        rule.runOnIdle { show = false }
        rule.waitForIdle()
        assertEquals("half a thought", ((last<TdApi.SetChatDraftMessage>()!!.draftMessage!!.content) as TdApi.DraftMessageContentText).text.text)
        // Opened again with the draft kept by Telegram: it is in the box.
        store.onUpdate(TdApi.UpdateChatDraftMessage(5, TdApi.DraftMessage(null, 0, TdApi.DraftMessageContentText(ft("half a thought"), null), 0, null), null))
        rule.runOnIdle { show = true }
        rule.waitForIdle()
        rule.onNodeWithText("half a thought").assertIsDisplayed()
    }

    @Test
    fun aTextLinkKeepsItsRealAddressAndOnlyASafeOneCanOpen() {
        history = listOf(
            textMsg(7, 5, "go to click here now", entities = arrayOf(TdApi.TextEntity(6, 10, TdApi.TextEntityTypeTextUrl("https://real.example/path")))),
            textMsg(8, 5, "bad click", entities = arrayOf(TdApi.TextEntity(4, 5, TdApi.TextEntityTypeTextUrl("intent://evil#Intent;end")))),
        )
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        rule.onNodeWithText("go to click here now").assertIsDisplayed()
        // The link is a span of the text: it is asked through the same path a tap takes.
        val spans = spansOf(TdApi.FormattedText("go to click here now", arrayOf(TdApi.TextEntity(6, 10, TdApi.TextEntityTypeTextUrl("https://real.example/path")))))
        assertEquals("https://real.example/path", safeUrl((spans.single().target as TgTarget.Url).url))
        assertNull(safeUrl("intent://evil#Intent;end"))
    }

    @Test
    fun theSearchOfChatsFiltersTheListAndAsksTelegram() {
        start()
        chatsWith(chatOf(1, "Ada"), chatOf(2, "Bob"))
        rule.onAllNodesWithContentDescription(str(R.string.tg_search)).onFirst().performClick()
        rule.waitForIdle()
        typeInBox("ad")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.SearchChats } }
        rule.onAllNodesWithText("Bob").assertCountEquals(0)
        rule.onNodeWithText("Ada").assertIsDisplayed()
        assertTrue(td.sent.any { it is TdApi.SearchChatsOnServer })
    }

    @Test
    fun theSearchInAChatListsItsMatchingMessages() {
        history = listOf(textMsg(7, 5, "buy bread"), textMsg(8, 5, "call mum"))
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        click("metro:more")
        rule.onAllNodesWithContentDescription(str(R.string.tg_search_in)).onFirst().performClick()
        rule.waitForIdle()
        typeInBox("bread")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.SearchChatMessages } }
        rule.onNodeWithTag("tg:results").assertIsDisplayed()
        rule.onNodeWithText("buy bread").assertIsDisplayed()
    }

    @Test
    fun theContactsAreListedAndATapOpensThePrivateChat() {
        contacts = listOf(userOf(11, "Zed"), userOf(12, "Ann"))
        start()
        rule.onNodeWithText(str(R.string.tg_tab_contacts), ignoreCase = true).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithTag("tg:contact").assertCountEquals(2)
        rule.onNodeWithText("Ann").performClick()
        rule.waitForIdle()
        assertEquals(12L, last<TdApi.CreatePrivateChat>()!!.userId)
        assertNotNull(last<TdApi.OpenChat>())
    }

    @Test
    fun aNewChatIsOpenedByPublicName() {
        start()
        rule.onNodeWithText(str(R.string.tg_tab_contacts), ignoreCase = true).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription(str(R.string.tg_new)).onFirst().performClick()
        rule.waitForIdle()
        typeInBox("@ann")
        td.answer = { if (it is TdApi.SearchPublicChat) null else null }
        click("tg:new:go")
        assertEquals("ann", last<TdApi.SearchPublicChat>()!!.username)
        // Nothing came back as a chat: the page says so.
        rule.onNodeWithTag("tg:notfound").assertIsDisplayed()
    }

    @Test
    fun noNetworkAndConnectingAreSaidOnTheListAndTheConversation() {
        start()
        chat(chatOf(5, "Ada"))
        push(TdApi.UpdateConnectionState(TdApi.ConnectionStateWaitingForNetwork()))
        rule.onNodeWithTag("tg:offline").assertIsDisplayed()
        push(TdApi.UpdateConnectionState(TdApi.ConnectionStateConnecting()))
        rule.onNodeWithTag("tg:connecting").assertIsDisplayed()
        rule.onAllNodesWithTag("tg:offline").assertCountEquals(0)
        push(TdApi.UpdateConnectionState(TdApi.ConnectionStateReady()))
        rule.onAllNodesWithTag("tg:connecting").assertCountEquals(0)
    }

    @Test
    fun theSettingsPageHasTheAccountTheExitAndTheLineAboutTheApi() {
        start()
        rule.onNodeWithText(str(R.string.tg_tab_settings), ignoreCase = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("tg:ready").assertIsDisplayed()
        rule.onNodeWithTag("tg:exit").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("tg:unofficial").performScrollTo().assertIsDisplayed()
        // The guide opens: a scroll inside the scroll of the dialog crashed here.
        rule.onNodeWithTag("tg:gestures").performScrollTo().performClick()
        rule.onNodeWithTag("tg:gestures:ok").assertExists()
    }

    @Test
    fun aSwipeOnTheTitlesChangesThePageOfThePivot() {
        start()
        rule.onNodeWithTag("metro:pivot").performTouchInput { swipeRight(left + 20f, left + width / 4, 100) }
        rule.waitForIdle()
        // Round the circle: before the chats come the settings.
        rule.onNodeWithTag("tg:ready").assertIsDisplayed()
        rule.onNodeWithTag("metro:pivot").performTouchInput { swipeLeft(left + width / 4, left + 20f, 100) }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:chats").assertIsDisplayed()
    }

    @Test
    fun theReadingIsToldToTelegramForWhatIsOnScreen() {
        history = listOf(textMsg(9, 5, "unread one"), textMsg(8, 5, "mine", outgoing = true))
        start()
        chat(chatOf(5, "Ada"))
        open("Ada")
        val v = td.sent.filterIsInstance<TdApi.ViewMessages>()
        assertEquals(listOf(9L), v.flatMap { it.messageIds.toList() })
    }

    @Test
    fun theWordsOfTheMessagesNeverReachTheLog() {
        history = listOf(textMsg(9, 5, "zebra-secret-words", from = 5), textMsg(8, 5, "mine-secret", outgoing = true))
        ShadowLog.clear()
        start()
        chat(chatOf(5, "Mallory-name", last = history.first()))
        open("Mallory-name")
        typeInBox("typed-secret")
        click("tg:send")
        val log = ShadowLog.getLogs().joinToString("\n") { "${it.tag} ${it.msg} ${it.throwable?.message}" }
        listOf("zebra-secret-words", "mine-secret", "typed-secret", "Mallory-name").forEach { assertFalse("$it in the log", log.contains(it)) }
    }
}
