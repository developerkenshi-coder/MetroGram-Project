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

/** Writing and sending as the store does it, with a made-up TDLib: styles, quotes, scheduling, link previews, saved messages, suggestions, drafts and the outbox. */
class TgComposeStoreTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private var clock = 1_000_000L
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { clock })

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun chats(vararg c: TdApi.Chat) = c.forEach { store.onUpdate(TdApi.UpdateNewChat(it)) }

    private fun open(chat: TdApi.Chat = chatOf(1, "Ada"), vararg history: TdApi.Message) {
        chats(chat)
        answer = { if (it is TdApi.GetChatHistory) messages(*history) else TdApi.Ok() }
        store.open(chat.id)
    }

    private fun text(): TdApi.InputMessageText = all<TdApi.SendMessage>().last().inputMessageContent as TdApi.InputMessageText

    @Test
    fun theSignsOfTheBoxGoAsStylesAndPlainTextStaysPlain() {
        open()
        store.send("**hi** there")
        val t = text()
        assertEquals("hi there", t.text.text)
        assertEquals(1, t.text.entities.size)
        assertTrue(t.text.entities[0].type is TdApi.TextEntityTypeBold)
        assertNull(all<TdApi.SendMessage>().last().options)
        // Only signs: nothing to send.
        sent.clear()
        store.send("****")
        assertEquals(1, all<TdApi.SendMessage>().size)
        sent.clear()
        store.send("   ")
        assertTrue(all<TdApi.SendMessage>().isEmpty())
    }

    @Test
    fun anEditKeepsTheStylesAndTheCaptionOfAMediaToo() {
        open()
        store.edit(5, "__new__ text")
        val e = all<TdApi.EditMessageText>().single().inputMessageContent as TdApi.InputMessageText
        assertEquals("new text", e.text.text)
        assertTrue(e.text.entities.single().type is TdApi.TextEntityTypeItalic)
    }

    @Test
    fun aReplyCanQuoteAPartAndAnAnswerCanComeFromAnotherChat() {
        open()
        store.send("ok", replyTo = 5, quote = TgQuote("part", 3))
        val r = all<TdApi.SendMessage>().last().replyTo as TdApi.InputMessageReplyToMessage
        assertEquals(5L, r.messageId)
        assertEquals("part", r.quote.text.text)
        assertEquals(3, r.quote.position)
        store.send("hi", external = TgExternal(1, 9, 4, "Bob", TgKind.Text, "x"), quote = TgQuote("y", 0))
        val x = all<TdApi.SendMessage>().last().replyTo as TdApi.InputMessageReplyToExternalMessage
        assertEquals(9L, x.chatId)
        assertEquals(4L, x.messageId)
        assertEquals("y", x.quote.text.text)
        store.send("plain")
        assertNull(all<TdApi.SendMessage>().last().replyTo)
    }

    @Test
    fun aMessageCanWaitForATimeOrForTheOtherSideToBeOnline() {
        open()
        // The clock is at 1000 seconds.
        store.send("later", at = 5000)
        val o = all<TdApi.SendMessage>().last().options
        assertEquals(5000, (o.schedulingState as TdApi.MessageSchedulingStateSendAtDate).sendDate)
        assertFalse(o.disableNotification)
        store.send("quietly later", silent = true, at = 6000)
        assertTrue(all<TdApi.SendMessage>().last().options.disableNotification)
        // Too soon, or too far: not sent at all.
        val before = all<TdApi.SendMessage>().size
        store.send("now-ish", at = 1005)
        store.send("far", at = 1000 + 400 * 86_400L)
        assertEquals(before, all<TdApi.SendMessage>().size)
        store.send("online", whenOnline = true)
        assertTrue(all<TdApi.SendMessage>().last().options.schedulingState is TdApi.MessageSchedulingStateSendWhenOnline)
    }

    @Test
    fun theListOfScheduledMessagesIsOrderedAndEachCanBeMovedSentOrTakenBack() = runBlocking {
        open()
        val a = textMsg(10, 1, "second", outgoing = true).apply { schedulingState = TdApi.MessageSchedulingStateSendAtDate(9000, 0) }
        val b = textMsg(11, 1, "first", outgoing = true).apply { schedulingState = TdApi.MessageSchedulingStateSendAtDate(7000, 0) }
        val c = textMsg(12, 1, "online", outgoing = true).apply { schedulingState = TdApi.MessageSchedulingStateSendWhenOnline() }
        answer = { if (it is TdApi.GetChatScheduledMessages) messages(a, c, b) else TdApi.Ok() }
        val list = store.scheduled()
        assertEquals(listOf("first", "second", "online"), list.map { it.text })
        assertEquals(listOf(7000, 9000, -1), list.map { it.scheduled })
        assertTrue(store.reschedule(10, 8000))
        assertEquals(8000, ((all<TdApi.EditMessageSchedulingState>().last().schedulingState) as TdApi.MessageSchedulingStateSendAtDate).sendDate)
        assertFalse(store.reschedule(10, 1001))
        assertTrue(store.sendScheduledNow(10))
        assertNull(all<TdApi.EditMessageSchedulingState>().last().schedulingState)
        assertTrue(store.cancelScheduled(10))
        assertEquals(listOf(10L), all<TdApi.DeleteMessages>().last().messageIds.toList())
    }

    @Test
    fun aMessageThatWaitsIsNotInTheHistoryAndTheChatSaysSo() {
        open()
        store.onUpdate(TdApi.UpdateNewMessage(textMsg(20, 1, "waiting", outgoing = true).apply { schedulingState = TdApi.MessageSchedulingStateSendAtDate(9000, 0) }))
        assertTrue(store.conv.value!!.bubbles.isEmpty())
        assertFalse(store.conv.value!!.hasScheduled)
        store.onUpdate(TdApi.UpdateChatHasScheduledMessages(1, true))
        assertTrue(store.conv.value!!.hasScheduled)
    }

    @Test
    fun thePreviewOfALinkGoesAsChosen() {
        open()
        fun opts(o: TgLinkOpt): TdApi.LinkPreviewOptions? { store.send("see https://example.org", link = o); return text().linkPreviewOptions }
        assertNull(opts(TgLinkOpt.Normal))
        assertTrue(opts(TgLinkOpt.Off)!!.isDisabled)
        assertTrue(opts(TgLinkOpt.Above)!!.showAboveText)
        assertTrue(opts(TgLinkOpt.Small)!!.forceSmallMedia)
        assertTrue(opts(TgLinkOpt.Large)!!.forceLargeMedia)
    }

    @Test
    fun theSavedMessagesAreTheChatWithOneself() = runBlocking {
        answer = {
            when (it) {
                is TdApi.GetMe -> userOf(7, "Me")
                is TdApi.CreatePrivateChat -> chatOf(it.userId, "Saved Messages", type = TdApi.ChatTypePrivate(it.userId))
                else -> TdApi.Ok()
            }
        }
        store.start()
        chats(chatOf(7, "Saved Messages", type = TdApi.ChatTypePrivate(7)), chatOf(1, "Ada"))
        assertEquals(listOf(true, false), store.main.value.sortedByDescending { it.id }.map { it.saved }.let { listOf(it[0], it[1]) })
        assertEquals(7L, store.saved())
        chats(chatOf(2, "Bob"))
        val before = answer
        answer = { if (it is TdApi.GetChatHistory) messages() else before(it) }
        store.open(2)
        assertTrue(store.saveToSaved(listOf(3, 4)))
        val f = all<TdApi.ForwardMessages>().single()
        assertEquals(7L, f.chatId)
        assertEquals(2L, f.fromChatId)
        assertEquals(listOf(3L, 4L), f.messageIds.toList())
        assertFalse(f.sendCopy)
    }

    @Test
    fun nothingIsSavedFromAChatThatLetsNothingOut() = runBlocking {
        answer = { if (it is TdApi.GetMe) userOf(7, "Me") else if (it is TdApi.CreatePrivateChat) chatOf(7, "Saved") else TdApi.Ok() }
        val locked = chatOf(2, "Locked").apply { hasProtectedContent = true }
        open(locked)
        store.saveToSaved(listOf(3))
        assertTrue(all<TdApi.ForwardMessages>().isEmpty())
    }

    @Test
    fun severalMessagesAreDeletedTogetherAndEveryoneOnlyWhenTelegramAllowsItForAll() = runBlocking {
        open()
        store.delete(listOf(1, 2, 3), true)
        val d = all<TdApi.DeleteMessages>().single()
        assertEquals(listOf(1L, 2L, 3L), d.messageIds.toList())
        assertTrue(d.revoke)
        answer = { if (it is TdApi.GetMessageProperties) TdApi.MessageProperties().apply { canBeDeletedForAllUsers = it.messageId != 2L } else TdApi.Ok() }
        assertTrue(store.canDeleteAll(listOf(1, 3)))
        assertFalse(store.canDeleteAll(listOf(1, 2)))
        assertFalse(store.canDeleteAll(emptyList()))
    }

    @Test
    fun suggestionsComeFromEmojiTagsPeopleAndBots() = runBlocking {
        val group = chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))
        chats(group)
        val ada = userOf(11, "Ada", "L").apply { usernames = TdApi.Usernames(arrayOf("ada"), emptyArray(), "ada", emptyArray(), null) }
        val bob = userOf(12, "Bob")
        answer = {
            when (it) {
                is TdApi.GetChatHistory -> messages()
                is TdApi.SearchChatMembers -> TdApi.ChatMembers(2, arrayOf(TdApi.ChatMember().apply { memberId = TdApi.MessageSenderUser(11) }, TdApi.ChatMember().apply { memberId = TdApi.MessageSenderUser(12) }))
                is TdApi.GetUser -> if (it.userId == 11L) ada else bob
                is TdApi.SearchHashtags -> TdApi.Hashtags(arrayOf("kotlin", "#kodak"))
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply {
                    botCommands = arrayOf(TdApi.BotCommands(99, arrayOf(TdApi.BotCommand("start", "Begin", false), TdApi.BotCommand("help", "Help", false))))
                }
                else -> TdApi.Ok()
            }
        }
        store.knowUser(userOf(99, "Helper").apply { usernames = TdApi.Usernames(arrayOf("helper_bot"), emptyArray(), "helper_bot", emptyArray(), null) })
        store.open(5)
        val people = store.suggest(TgTrigger(TgTrigger.Kind.Mention, "a", 0))
        assertEquals("@ada", people[0].insert)
        // A person with no public name is named by a link Telegram turns into a mention.
        assertEquals("[Bob](tg://user?id=12)", people[1].insert)
        assertEquals(listOf("#kotlin", "#kodak"), store.suggest(TgTrigger(TgTrigger.Kind.Hashtag, "ko", 0)).map { it.insert })
        // In a group a command names its bot.
        val cmds = store.suggest(TgTrigger(TgTrigger.Kind.Command, "st", 0))
        assertEquals(listOf("/start@helper_bot"), cmds.map { it.insert })
        assertTrue(store.suggest(TgTrigger(TgTrigger.Kind.Emoji, "smi", 0)).first().insert.isNotEmpty())
    }

    @Test
    fun aGroupMessageCanBeAnsweredInPrivateOnlyWhereTelegramAllows() = runBlocking {
        val group = chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))
        chats(group)
        var allowed = true
        answer = {
            when (it) {
                is TdApi.GetChatHistory -> messages()
                is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canBeRepliedInAnotherChat = allowed }
                is TdApi.CreatePrivateChat -> chatOf(it.userId, "Bob")
                else -> TdApi.Ok()
            }
        }
        store.open(5)
        val b = TgBubble(9, 1, false, "Bob", TgKind.Text, "hello", emptyList(), null, null, false, TgSend.Sent, senderId = 12)
        assertEquals(12L, store.replyInPrivate(b))
        assertNull(store.takeExternal(99))
        val x = store.takeExternal(12)!!
        assertEquals(5L, x.chatId)
        assertEquals(9L, x.messageId)
        assertNull(store.takeExternal(12))
        allowed = false
        assertNull(store.replyInPrivate(b))
        // No writer that is a person: nothing to answer to.
        allowed = true
        assertNull(store.replyInPrivate(b.copy(senderId = 0)))
    }

    private fun pendingMsg(id: Long, chat: Long, text: String) = textMsg(id, chat, text, outgoing = true, entities = if (text.startsWith("hi")) arrayOf(TdApi.TextEntity(0, 2, TdApi.TextEntityTypeBold())) else emptyArray()).apply { sendingState = TdApi.MessageSendingStatePending(1) }

    @Test
    fun theOutboxHoldsWhatDidNotGoFromEveryChatAndLetsItBeSentAgainChangedOrDropped() = runBlocking {
        chats(chatOf(1, "Ada"), chatOf(2, "Bob"))
        store.onUpdate(TdApi.UpdateNewMessage(pendingMsg(30, 2, "hi bob")))
        assertEquals(1, store.outbox.value.size)
        assertFalse(store.outbox.value[0].failed)
        val failed = pendingMsg(31, 2, "hi bob")
        store.onUpdate(TdApi.UpdateMessageSendFailed(failed, 30, TdApi.Error(500, "PEER_FLOOD")))
        val item = store.outbox.value.single()
        assertTrue(item.failed)
        assertEquals("PEER_FLOOD", item.why)
        assertEquals("Bob", item.title)
        store.retry(item.chatId, item.id)
        assertEquals(listOf(31L), all<TdApi.ResendMessages>().single().messageIds.toList())
        // Changing it: the words go back as the draft of its chat, styles as signs, and the message is dropped.
        assertTrue(store.reopenAsDraft(item))
        val draft = (all<TdApi.SetChatDraftMessage>().last().draftMessage.content as TdApi.DraftMessageContentText).text.text
        assertEquals("**hi** bob", draft)
        assertEquals(2L, all<TdApi.SetChatDraftMessage>().last().chatId)
        assertEquals(listOf(31L), all<TdApi.DeleteMessages>().last().messageIds.toList())
        assertTrue(store.outbox.value.isEmpty())
        // A message that went leaves the outbox.
        store.onUpdate(TdApi.UpdateNewMessage(pendingMsg(40, 1, "ok")))
        assertEquals(1, store.outbox.value.size)
        store.onUpdate(TdApi.UpdateMessageSendSucceeded(textMsg(41, 1, "ok", outgoing = true), 40))
        assertTrue(store.outbox.value.isEmpty())
        // A message scheduled for later is not an unsent message.
        store.onUpdate(TdApi.UpdateNewMessage(pendingMsg(50, 1, "later").apply { schedulingState = TdApi.MessageSchedulingStateSendAtDate(9000, 0) }))
        assertTrue(store.outbox.value.isEmpty())
    }

    @Test
    fun aMessageOtherThanWordsCannotBeReopenedAsADraft() = runBlocking {
        chats(chatOf(1, "Ada"))
        assertFalse(store.reopenAsDraft(TgOutItem(1, "Ada", 5, TgKind.Photo, "", emptyList(), 0, true, null)))
        assertTrue(all<TdApi.SetChatDraftMessage>().isEmpty())
    }

    @Test
    fun draftsOfAllChatsAreListedAndCanBeDiscarded() {
        chats(chatOf(1, "Ada"), chatOf(2, "Bob", list = TdApi.ChatListArchive()), chatOf(3, "Cy"))
        store.onUpdate(TdApi.UpdateChatDraftMessage(1, TdApi.DraftMessage(null, 0, TdApi.DraftMessageContentText(ft("half"), null), 0, null), null))
        store.onUpdate(TdApi.UpdateChatDraftMessage(2, TdApi.DraftMessage(null, 0, TdApi.DraftMessageContentText(ft("in archive"), null), 0, null), null))
        assertEquals(setOf(1L, 2L), store.drafts.value.map { it.id }.toSet())
        store.discardDraft(1)
        val s = all<TdApi.SetChatDraftMessage>().single()
        assertEquals(1L, s.chatId)
        assertNull(s.draftMessage)
        store.onUpdate(TdApi.UpdateChatDraftMessage(1, null, null))
        assertEquals(listOf(2L), store.drafts.value.map { it.id })
    }

    @Test
    fun aPictureBehindASpoilerIsMarkedAndAnAnswerFromAnotherChatDoesNotWaitForEver() {
        val p = photoMsg(5, 1)
        (p.content as TdApi.MessagePhoto).hasSpoiler = true
        open(chatOf(1, "Ada"), p, photoMsg(6, 1))
        val bubbles = store.conv.value!!.bubbles
        assertTrue(bubbles.first { it.id == 5L }.spoiler)
        assertFalse(bubbles.first { it.id == 6L }.spoiler)
        assertNotNull(bubbles.first { it.id == 5L }.media)
    }

    @Test
    fun aPictureOrAVideoGoesBehindASpoilerButAFileDoesNot() {
        val f = java.io.File.createTempFile("spoiler", ".jpg").also { it.deleteOnExit() }
        val photo = TgOutgoing(f, OutKind.Photo, 10, 10, 0).hidden(true).content(TdApi.FormattedText("", emptyArray())) as TdApi.InputMessagePhoto
        assertTrue(photo.hasSpoiler)
        val video = TgOutgoing(f, OutKind.Video, 10, 10, 3).hidden(true).content(TdApi.FormattedText("", emptyArray())) as TdApi.InputMessageVideo
        assertTrue(video.hasSpoiler)
        assertFalse((TgOutgoing(f, OutKind.Photo, 10, 10, 0).hidden(false).content(TdApi.FormattedText("", emptyArray())) as TdApi.InputMessagePhoto).hasSpoiler)
        assertFalse(TgOutgoing(f, OutKind.Doc, 10, 10, 0).hidden(true).spoiler)
    }
}
