package com.metrowin.metrogram.telegram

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
import org.junit.Test

/** The chats and the open conversation as the store builds them from the updates and the answers of TDLib (a made-up one). */
class TgStoreTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private var clock = 1_000_000L
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { clock })

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun chats(vararg c: TdApi.Chat) = c.forEach { store.onUpdate(TdApi.UpdateNewChat(it)) }
    private fun ids() = store.main.value.map { it.id }

    private fun openWith(vararg history: TdApi.Message, chat: TdApi.Chat = chatOf(1, "Ada")) {
        chats(chat)
        answer = { if (it is TdApi.GetChatHistory) messages(*history) else TdApi.Ok() }
        store.open(chat.id)
    }

    @Test
    fun chatsComeInTheOrderOfTdlibWithThePinnedOnesWhereItPutsThem() {
        chats(chatOf(1, "a", order = 10), chatOf(2, "b", order = 30), chatOf(3, "c", order = 20, pinned = true).apply { positions[0].order = 99 })
        assertEquals(listOf(3L, 2L, 1L), ids())
        assertTrue(store.main.value.first().pinned)
        // A new last message moves the chat up; order 0 takes it out of the list.
        store.onUpdate(TdApi.UpdateChatLastMessage(1, textMsg(5, 1, "new"), arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), 50, false, null))))
        assertEquals(listOf(3L, 1L, 2L), ids())
        store.onUpdate(TdApi.UpdateChatPosition(2, TdApi.ChatPosition(TdApi.ChatListMain(), 0, false, null)))
        assertEquals(listOf(3L, 1L), ids())
    }

    @Test
    fun aRowCarriesTitlePreviewCounterMuteKindAndDraft() {
        val group = chatOf(7, "Team", last = textMsg(1, 7, "see you", date = 1_700_000_100), unread = 3, type = TdApi.ChatTypeSupergroup(7, false))
        group.notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = 3600 }
        chats(group, chatOf(8, "News", type = TdApi.ChatTypeSupergroup(8, true)), chatOf(9, "Sec", type = TdApi.ChatTypeSecret(1, 9)), chatOf(10, "Plain"))
        val rows = store.main.value.associateBy { it.id }
        val r = rows.getValue(7)
        assertEquals("Team", r.title)
        assertEquals("see you", r.preview.text)
        assertEquals(3, r.unread)
        assertTrue(r.muted)
        assertEquals(1_700_000_100, r.date)
        assertEquals(TgChatKind.Group, r.kind)
        assertEquals(TgChatKind.Channel, rows.getValue(8).kind)
        assertEquals(TgChatKind.Secret, rows.getValue(9).kind)
        assertEquals(TgChatKind.Private, rows.getValue(10).kind)
        store.onUpdate(TdApi.UpdateChatDraftMessage(10, TdApi.DraftMessage(null, 0, TdApi.DraftMessageContentText(ft("half"), null), 0, null), null))
        assertEquals("half", store.main.value.first { it.id == 10L }.draft)
        store.onUpdate(TdApi.UpdateChatReadInbox(7, 0, 0))
        assertEquals(0, store.main.value.first { it.id == 7L }.unread)
        store.onUpdate(TdApi.UpdateChatTitle(7, "Crew"))
        assertEquals("Crew", store.main.value.first { it.id == 7L }.title)
    }

    @Test
    fun theArchiveIsAListOfItsOwn() {
        chats(chatOf(1, "in"), chatOf(2, "away", list = TdApi.ChatListArchive()))
        assertEquals(listOf(1L), ids())
        assertEquals(listOf(2L), store.archive.value.map { it.id })
    }

    @Test
    fun pagesOfChatsAreAskedForUntilTelegramSaysThereAreNoMoreOrBringsNone() {
        var calls = 0
        answer = {
            if (it is TdApi.LoadChats && it.chatList is TdApi.ChatListMain) {
                calls++
                if (calls > 3) TdApi.Error(404, "Not Found") else { chats(chatOf(100L + calls, "c$calls")); TdApi.Ok() }
            } else TdApi.Ok()
        }
        repeat(6) { store.loadMore(false) }
        assertEquals(4, calls)
        assertEquals(4, store.loads.value)
        // The archive has its own end: a page without new chats ends it too.
        store.loadMore(true)
        store.loadMore(true)
        assertEquals(1, all<TdApi.LoadChats>().count { it.chatList is TdApi.ChatListArchive })
    }

    /** TDLib's GetChatHistory over a made-up chat of messages 1..[total]: at most [chunk] each time (it may answer less than asked), the message of `from` included as TDLib does. */
    private fun history(total: Int, chunk: Int = 1000, chat: Long = 1) = { f: TdApi.Function<*> ->
        if (f is TdApi.GetChatHistory) {
            val top = if (f.fromMessageId == 0L) total.toLong() else f.fromMessageId
            messages(*(top downTo 1L).take(minOf(f.limit, chunk)).map { textMsg(it, chat, "m$it") }.toTypedArray())
        } else TdApi.Ok()
    }

    private fun openHistory(total: Int, chunk: Int = 1000, answerFirst: ((TdApi.Function<*>) -> TdApi.Object?)? = null) {
        val chat = chatOf(1, "Ada", last = textMsg(total.toLong(), 1, "m$total"))
        chats(chat)
        val h = history(total, chunk)
        answer = { answerFirst?.invoke(it) ?: h(it) }
        store.open(chat.id)
    }

    @Test
    fun theHistoryIsReadInPagesUpwardsUntilItsFirstMessage() {
        openHistory(40)
        assertEquals(1L, all<TdApi.OpenChat>().single().chatId)
        assertEquals(0L, all<TdApi.GetChatHistory>().first().fromMessageId)
        assertEquals((11L..40L).toList(), store.conv.value!!.bubbles.map { it.id })
        assertFalse(store.conv.value!!.atStart)
        // The next page starts at the oldest message; when nothing older comes, twice, it is the start.
        store.loadOlder()
        assertEquals(11L, all<TdApi.GetChatHistory>()[1].fromMessageId)
        assertEquals((1L..40L).toList(), store.conv.value!!.bubbles.map { it.id })
        assertTrue(store.conv.value!!.atStart)
        val n = all<TdApi.GetChatHistory>().size
        store.loadOlder()
        assertEquals(n, all<TdApi.GetChatHistory>().size)
    }

    @Test
    fun aHistoryAnsweredInSmallPiecesIsAskedAgainAndStillOpensOnTheLastMessages() {
        // TDLib gives 1, then 5 messages at a time: the page is filled by asking again, from the oldest one, and the list is the last 30 without a hole.
        var calls = 0
        openHistory(100) { f -> if (f is TdApi.GetChatHistory) { calls++; history(100, chunk = if (calls == 1) 1 else 5)(f) } else null }
        val ids = store.conv.value!!.bubbles.map { it.id }
        assertTrue(ids.size >= 30)
        assertEquals((ids.first()..100L).toList(), ids)
        assertFalse(store.conv.value!!.atStart)
    }

    @Test
    fun anAnswerThatDoesNotReachTheLastMessageIsNotKept() {
        // The first answer holds old messages only (the cache of an earlier visit): the chat does not open there.
        var calls = 0
        openHistory(100) { f -> if (f is TdApi.GetChatHistory && ++calls == 1) messages(textMsg(5, 1, "old"), textMsg(4, 1, "older")) else null }
        assertEquals(100L, store.conv.value!!.bubbles.last().id)
        assertEquals(71L, store.conv.value!!.bubbles.first().id)
    }

    @Test
    fun anEmptyFirstAnswerIsNotTheEndOfTheHistory() {
        var calls = 0
        openHistory(5) { f -> if (f is TdApi.GetChatHistory && ++calls == 1) messages() else null }
        assertEquals((1L..5L).toList(), store.conv.value!!.bubbles.map { it.id })
        // Whole chat read, then nothing older twice: that is the start.
        assertTrue(store.conv.value!!.atStart)
    }

    @Test
    fun aChatWithNoMessageIsTheStartAfterTwoEmptyAnswers() {
        openHistory(0)
        assertTrue(store.conv.value!!.atStart)
        assertEquals(2, all<TdApi.GetChatHistory>().size)
    }

    @Test
    fun newEditedDeletedAndSentMessagesFollowTheUpdates() {
        openWith(textMsg(1, 1, "old"))
        store.onUpdate(TdApi.UpdateNewMessage(textMsg(2, 1, "fresh")))
        store.onUpdate(TdApi.UpdateNewMessage(textMsg(9, 99, "other chat")))
        assertEquals(listOf("old", "fresh"), store.conv.value!!.bubbles.map { it.text })
        store.onUpdate(TdApi.UpdateMessageContent(1, 2, TdApi.MessageText(ft("edited text"), null, null)))
        store.onUpdate(TdApi.UpdateMessageEdited(1, 2, 1_700_000_500, null))
        val b = store.conv.value!!.bubbles.last()
        assertEquals("edited text", b.text)
        assertTrue(b.edited)
        store.onUpdate(TdApi.UpdateDeleteMessages(1, longArrayOf(1), false, true))
        assertEquals(2, store.conv.value!!.bubbles.size)
        store.onUpdate(TdApi.UpdateDeleteMessages(1, longArrayOf(1), true, false))
        assertEquals(listOf(2L), store.conv.value!!.bubbles.map { it.id })
        // Sending: first pending under a local id, then the real one.
        store.onUpdate(TdApi.UpdateNewMessage(textMsg(1000, 1, "mine", outgoing = true).apply { sendingState = TdApi.MessageSendingStatePending(0) }))
        assertEquals(TgSend.Sending, store.conv.value!!.bubbles.last().send)
        store.onUpdate(TdApi.UpdateMessageSendSucceeded(textMsg(3, 1, "mine", outgoing = true), 1000))
        assertEquals(listOf(2L, 3L), store.conv.value!!.bubbles.map { it.id })
        assertEquals(TgSend.Sent, store.conv.value!!.bubbles.last().send)
        store.onUpdate(TdApi.UpdateChatReadOutbox(1, 3))
        assertEquals(TgSend.Read, store.conv.value!!.bubbles.last().send)
        store.onUpdate(TdApi.UpdateNewMessage(textMsg(1001, 1, "bad", outgoing = true).apply { sendingState = TdApi.MessageSendingStatePending(0) }))
        store.onUpdate(TdApi.UpdateMessageSendFailed(textMsg(4, 1, "bad", outgoing = true), 1001, TdApi.Error(400, "x")))
        assertEquals(TgSend.Failed, store.conv.value!!.bubbles.last().send)
    }

    @Test
    fun repliesForwardsAndSendersInGroupsAreShown() {
        val group = chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false))
        store.onUpdate(TdApi.UpdateUser(userOf(20, "Bob", "Stone")))
        val reply = textMsg(2, 5, "yes", from = 20).apply {
            replyTo = TdApi.MessageReplyToMessage(5, 1, null, 0, null, null, 0, TdApi.MessageText(ft("is it ready?"), null, null))
            forwardInfo = TdApi.MessageForwardInfo(TdApi.MessageOriginHiddenUser("Hidden Hal"), 0, null, "")
        }
        openWith(reply, chat = group)
        val b = store.conv.value!!.bubbles.single()
        assertEquals("Bob Stone", b.sender)
        assertEquals("Hidden Hal", b.forwardedFrom)
        assertEquals("is it ready?", b.reply!!.text)
        assertEquals(1L, b.reply!!.id)
    }

    @Test
    fun sendingTrimsAnswersEditsDeletesForwardsAndSetsTheDraft() {
        openWith(textMsg(1, 1, "x"))
        store.send("   ")
        assertTrue(all<TdApi.SendMessage>().isEmpty())
        store.send("  hello  ", replyTo = 1)
        val m = all<TdApi.SendMessage>().single()
        assertEquals(1L, m.chatId)
        assertEquals("hello", (m.inputMessageContent as TdApi.InputMessageText).text.text)
        assertEquals(1L, (m.replyTo as TdApi.InputMessageReplyToMessage).messageId)
        store.send("plain")
        assertNull(all<TdApi.SendMessage>().last().replyTo)
        store.edit(1, "fixed")
        assertEquals("fixed", (all<TdApi.EditMessageText>().single().inputMessageContent as TdApi.InputMessageText).text.text)
        store.delete(1, forAll = false)
        store.delete(1, forAll = true)
        assertEquals(listOf(false, true), all<TdApi.DeleteMessages>().map { it.revoke })
        store.forward(1, 42)
        assertEquals(42L, all<TdApi.ForwardMessages>().single().chatId)
        assertEquals(1L, all<TdApi.ForwardMessages>().single().fromChatId)
        store.saveDraft(1, "unsent")
        assertEquals("unsent", ((all<TdApi.SetChatDraftMessage>().last().draftMessage!!.content) as TdApi.DraftMessageContentText).text.text)
        store.saveDraft(1, "  ")
        assertNull(all<TdApi.SetChatDraftMessage>().last().draftMessage)
    }

    @Test
    fun theDraftOfTheChatIsInTheConversationWhenItOpens() {
        val c = chatOf(1, "Ada").apply { draftMessage = TdApi.DraftMessage(null, 0, TdApi.DraftMessageContentText(ft("left over"), null), 0, null) }
        openWith(chat = c)
        assertEquals("left over", store.conv.value!!.draft)
    }

    @Test
    fun aFailureBecomesANoticeAndAFloodWaitSaysHowLong() {
        openWith()
        answer = { TdApi.Error(429, "Too Many Requests: retry after 12") }
        store.send("hi")
        assertEquals(TgError.FloodWait(12), store.notice.value)
        store.clearNotice()
        assertNull(store.notice.value)
    }

    @Test
    fun isWritingGoesOutAtMostOnceInFiveSeconds() {
        openWith()
        store.typing(); store.typing()
        assertEquals(1, all<TdApi.SendChatAction>().size)
        assertTrue(all<TdApi.SendChatAction>().single().action is TdApi.ChatActionTyping)
        clock += 6000
        store.typing()
        assertEquals(2, all<TdApi.SendChatAction>().size)
    }

    @Test
    fun anIncomingMessageIsWrittenAsWritingAndStopsWhenCancelled() {
        val group = chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false))
        chats(group, chatOf(1, "Ada"))
        store.onUpdate(TdApi.UpdateUser(userOf(20, "Bob")))
        store.onUpdate(TdApi.UpdateChatAction(1, null, TdApi.MessageSenderUser(1), TdApi.ChatActionTyping()))
        assertEquals("", store.main.value.first { it.id == 1L }.typing)
        store.onUpdate(TdApi.UpdateChatAction(5, null, TdApi.MessageSenderUser(20), TdApi.ChatActionTyping()))
        assertEquals("Bob", store.main.value.first { it.id == 5L }.typing)
        store.onUpdate(TdApi.UpdateChatAction(1, null, TdApi.MessageSenderUser(1), TdApi.ChatActionCancel()))
        assertNull(store.main.value.first { it.id == 1L }.typing)
        // It also stops by itself when TDLib says nothing more.
        clock += TgStore.WRITING_MS + 1
        store.onUpdate(TdApi.UpdateChatTitle(5, "Team"))
        assertNull(store.main.value.first { it.id == 5L }.typing)
    }

    @Test
    fun onlyIncomingMessagesNewerThanTheReadOnesAreMarkedReadAndEachOnce() {
        val c = chatOf(1, "Ada").apply { lastReadInboxMessageId = 2 }
        openWith(textMsg(1, 1, "a"), textMsg(2, 1, "b"), textMsg(3, 1, "c"), textMsg(4, 1, "mine", outgoing = true), textMsg(5, 1, "d"), chat = c)
        store.view(listOf(1, 2, 3, 4, 5))
        assertEquals(listOf(3L, 5L), all<TdApi.ViewMessages>().single().messageIds.toList())
        store.view(listOf(3, 5))
        assertEquals(1, all<TdApi.ViewMessages>().size)
        assertFalse(all<TdApi.ViewMessages>().single().forceRead)
    }

    @Test
    fun aReactionOnMyOwnMessageIsSeenWhenItIsOnTheScreenEvenInGhostModeAndAgainWhenAnotherComes() {
        val c = chatOf(1, "Ada").apply { lastReadInboxMessageId = 9 }
        openWith(textMsg(4, 1, "mine", outgoing = true).apply { unreadReactions = arrayOf(TdApi.UnreadReaction()) }, chat = c)
        store.ghost = { true }
        store.view(listOf(4))
        assertEquals(4L, all<TdApi.ViewMessages>().single().messageIds.single())
        store.view(listOf(4))
        assertEquals(1, all<TdApi.ViewMessages>().size)
        // TDLib tells the count is down, then a new reaction comes: it is seen too.
        store.onUpdate(TdApi.UpdateMessageUnreadReactions(1, 4, emptyArray(), 0))
        store.view(listOf(4))
        assertEquals(1, all<TdApi.ViewMessages>().size)
        store.onUpdate(TdApi.UpdateMessageUnreadReactions(1, 4, arrayOf(TdApi.UnreadReaction()), 1))
        store.view(listOf(4))
        assertEquals(2, all<TdApi.ViewMessages>().size)
    }

    @Test
    fun ghostModeReadsNothingAndHearsNothingUntilItIsOff() {
        var ghost = true
        store.ghost = { ghost }
        openWith(textMsg(5, 1, "d"))
        store.view(listOf(5))
        store.heard(1, 5)
        assertTrue(all<TdApi.ViewMessages>().isEmpty())
        assertTrue(all<TdApi.OpenMessageContent>().isEmpty())
        // Off again: what was left is read now (nothing was marked as seen on the way), and a voice message that starts is heard.
        ghost = false
        store.view(listOf(5))
        store.heard(1, 5)
        assertEquals(listOf(5L), all<TdApi.ViewMessages>().single().messageIds.toList())
        assertEquals(5L, all<TdApi.OpenMessageContent>().single().messageId)
    }

    @Test
    fun aMessageThatStillHoldsAMentionIsViewedEvenWhenItIsOlderThanWhatWasRead() {
        val c = chatOf(1, "Ada").apply { lastReadInboxMessageId = 9 }
        openWith(textMsg(3, 1, "old @me").apply { containsUnreadMention = true }, textMsg(4, 1, "old"), chat = c)
        store.view(listOf(3, 4))
        assertEquals(listOf(3L), all<TdApi.ViewMessages>().single().messageIds.toList())
    }

    @Test
    fun aMentionReadElsewhereLowersTheCountAndClearsTheMessage() {
        val c = chatOf(1, "Ada").apply { unreadMentionCount = 2 }
        openWith(textMsg(3, 1, "@me").apply { containsUnreadMention = true }, chat = c)
        assertEquals(2, store.main.value.single().mentions)
        store.onUpdate(TdApi.UpdateMessageMentionRead(1, 3, 1))
        assertEquals(1, store.main.value.single().mentions)
        assertFalse(store.conv.value!!.bubbles.single().mentioned)
        assertEquals(1, store.conv.value!!.mentions)
    }

    @Test
    fun nothingIsReadWhileNoConversationIsOpen() {
        chats(chatOf(1, "Ada"))
        store.view(listOf(3))
        assertTrue(all<TdApi.ViewMessages>().isEmpty())
    }

    @Test
    fun closingEmptiesTheConversationAndTellsTdlib() {
        openWith(textMsg(1, 1, "secret words"))
        store.close()
        assertNull(store.conv.value)
        assertEquals(1L, all<TdApi.CloseChat>().single().chatId)
        store.onUpdate(TdApi.UpdateNewMessage(textMsg(2, 1, "late")))
        assertNull(store.conv.value)
    }

    @Test
    fun aChannelCannotBeWrittenInAndAChatWithoutPermissionNeither() {
        openWith(chat = chatOf(1, "News", type = TdApi.ChatTypeSupergroup(1, true)))
        assertFalse(store.conv.value!!.canWrite)
        store.close()
        openWith(chat = chatOf(2, "Locked").apply { permissions.canSendBasicMessages = false })
        assertFalse(store.conv.value!!.canWrite)
    }

    @Test
    fun theSearchOfChatsJoinsWhatThePhoneKnowsAndWhatTelegramKnows() {
        chats(chatOf(1, "Ada"), chatOf(2, "Adam"))
        answer = {
            when (it) {
                is TdApi.SearchChats -> chatsOf(1)
                is TdApi.SearchChatsOnServer -> chatsOf(1, 2, 3)
                is TdApi.GetChat -> chatOf(3, "Adele")
                else -> TdApi.Ok()
            }
        }
        val found = runBlocking { store.searchChats(" ad ") }
        assertEquals(listOf(1L, 2L, 3L), found.map { it.id })
        assertEquals("ad", all<TdApi.SearchChats>().single().query)
        assertTrue(runBlocking { store.searchChats("  ") }.isEmpty())
    }

    @Test
    fun theSearchInAChatFindsMessagesOfThatChat() {
        openWith()
        answer = { if (it is TdApi.SearchChatMessages) TdApi.FoundChatMessages(1, arrayOf(textMsg(8, 1, "needle here")), 0) else TdApi.Ok() }
        val found = runBlocking { store.searchInChat("needle") }
        assertEquals(listOf("needle here"), found.map { it.text })
        assertEquals(1L, all<TdApi.SearchChatMessages>().single().chatId)
    }

    @Test
    fun contactsAreListedByName() {
        answer = {
            when (it) {
                is TdApi.GetContacts -> TdApi.Users(3, longArrayOf(1, 2, 3))
                is TdApi.GetUser -> userOf(it.userId, listOf("Zed", "Bea", "Ann")[it.userId.toInt() - 1], "X")
                else -> TdApi.Ok()
            }
        }
        runBlocking { store.loadContacts() }
        assertEquals(listOf("Ann X", "Bea X", "Zed X"), store.contacts.value!!.map { it.name })
    }

    @Test
    fun aPrivateChatAndAPublicNameGiveTheChatToOpen() {
        answer = { when (it) { is TdApi.CreatePrivateChat -> chatOf(it.userId, "Bob"); is TdApi.SearchPublicChat -> chatOf(77, it.username); else -> TdApi.Ok() } }
        assertEquals(5L, runBlocking { store.privateChat(5) })
        assertEquals(77L, runBlocking { store.publicChat("@ann") })
        assertEquals("ann", all<TdApi.SearchPublicChat>().single().username)
        assertNotNull(store.main.value.firstOrNull { it.id == 77L })
        answer = { TdApi.Error(400, "USERNAME_NOT_OCCUPIED") }
        assertNull(runBlocking { store.publicChat("nobody") })
        assertEquals(TgError.Rejected(400, "USERNAME_NOT_OCCUPIED"), store.notice.value)
    }
}
