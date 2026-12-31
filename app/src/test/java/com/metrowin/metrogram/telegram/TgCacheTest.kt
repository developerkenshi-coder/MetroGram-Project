package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/** What the store keeps of bubbles and rows: after any update it says the same as a store that builds everything again. */
class TgCacheTest {
    private val sent = mutableListOf<TdApi.Function<*>>()
    private val store = TgStore(CoroutineScope(Dispatchers.Unconfined), { f -> sent += f; TdApi.Ok() }, { 1_000_000L })

    private fun chat(id: Long, order: Long) = TdApi.Chat().apply {
        this.id = id; title = "chat $id"; type = TdApi.ChatTypePrivate(id)
        positions = arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), order, false, null))
    }

    private fun message(id: Long, text: String, replyTo: Long = 0, out: Boolean = false) = TdApi.Message().apply {
        this.id = id; chatId = 1; isOutgoing = out; senderId = TdApi.MessageSenderUser(1)
        content = TdApi.MessageText(TdApi.FormattedText(text, emptyArray()), null, null)
        if (replyTo != 0L) this.replyTo = TdApi.MessageReplyToMessage().apply { chatId = 1; messageId = replyTo }
    }

    private fun user(name: String) = TdApi.User().apply { id = 1; firstName = name; type = TdApi.UserTypeRegular() }

    private fun same(what: String) {
        val conv = store.conv.value
        val rows = store.main.value
        synchronized(store.lock) { store.publish() }
        assertEquals("conversation after $what", store.conv.value, conv)
        assertEquals("rows after $what", store.main.value, rows)
    }

    @Test
    fun cachedIsWhatAFullBuildSays() {
        store.onUpdate(TdApi.UpdateUser(user("Ada")))
        store.onUpdate(TdApi.UpdateNewChat(chat(1, 2)))
        store.onUpdate(TdApi.UpdateNewChat(chat(2, 1)))
        store.open(1)
        val updates = listOf(
            TdApi.UpdateNewMessage(message(10, "one")),
            TdApi.UpdateNewMessage(message(11, "answer", replyTo = 10)),
            TdApi.UpdateNewMessage(message(12, "mine", out = true)),
            TdApi.UpdateMessageContent(1, 10, TdApi.MessageText(TdApi.FormattedText("edited", emptyArray()), null, null)),
            TdApi.UpdateMessageEdited(1, 10, 5, null),
            TdApi.UpdateMessageInteractionInfo(1, 11, TdApi.MessageInteractionInfo().apply { viewCount = 7 }),
            TdApi.UpdateChatReadOutbox(1, 12),
            TdApi.UpdateChatReadInbox(1, 11, 0),
            TdApi.UpdateUser(user("Grace")),
            TdApi.UpdateChatTitle(2, "renamed"),
            TdApi.UpdateChatPosition(2, TdApi.ChatPosition(TdApi.ChatListMain(), 9, true, null)),
            TdApi.UpdateChatAction(1, null, TdApi.MessageSenderUser(1), TdApi.ChatActionTyping()),
            TdApi.UpdateDeleteMessages(1, longArrayOf(10), true, false),
        )
        updates.forEach { store.onUpdate(it); same(it.javaClass.simpleName) }
    }

    @Test
    fun whatDidNotChangeIsNotBuiltAgain() {
        store.onUpdate(TdApi.UpdateNewChat(chat(1, 2)))
        store.onUpdate(TdApi.UpdateNewChat(chat(2, 1)))
        store.open(1)
        store.onUpdate(TdApi.UpdateNewMessage(message(10, "one")))
        store.onUpdate(TdApi.UpdateNewMessage(message(11, "two")))
        val first = store.conv.value!!.bubbles[0]
        val other = store.main.value[1]
        store.onUpdate(TdApi.UpdateMessageContent(1, 11, TdApi.MessageText(TdApi.FormattedText("2", emptyArray()), null, null)))
        store.onUpdate(TdApi.UpdateChatReadInbox(1, 11, 0))
        assertSame(first, store.conv.value!!.bubbles[0])
        assertSame(other, store.main.value[1])
        store.onUpdate(TdApi.UpdateMessageContent(1, 10, TdApi.MessageText(TdApi.FormattedText("1", emptyArray()), null, null)))
        assertNotSame(first, store.conv.value!!.bubbles[0])
    }

    @Test
    fun aFileThatMovesBuildsItsBubbleAgain() {
        fun file(done: Boolean) = TdApi.File(5, 100, 100, TdApi.LocalFile(if (done) "/x" else "", true, true, false, done, 0, 0, 0), TdApi.RemoteFile("r", "u", false, true, 100))
        store.onUpdate(TdApi.UpdateNewChat(chat(1, 2)))
        store.open(1)
        store.onUpdate(TdApi.UpdateNewMessage(message(10, "").apply { content = TdApi.MessageDocument(TdApi.Document("a.pdf", "application/pdf", null, null, file(false)), TdApi.FormattedText("", emptyArray())) }))
        store.onUpdate(TdApi.UpdateFile(file(true)))
        assertEquals("/x", (store.conv.value!!.bubbles[0].media as TgMedia.Doc).file.path)
    }

    private fun cancelled() = sent.filterIsInstance<TdApi.CancelDownloadFile>().map { it.fileId }

    @Test
    fun whatScrollsAwayStopsOnlyWhenOnlyTheScreenWantedIt() {
        assertEquals(true, store.seen(1, 4))
        assertEquals(true, store.seen(1, 4))
        store.unseen(1)
        assertEquals(emptyList<Int>(), cancelled())
        store.unseen(1)
        assertEquals(listOf(1), cancelled())
        // Asked for by a tap or by the automatic rules, before or while it is on the screen: never stopped.
        store.download(2, 32, manual = true)
        assertEquals(false, store.seen(2, 4))
        assertEquals(true, store.seen(3, 4))
        store.download(3, 1)
        store.unseen(3)
        assertEquals(listOf(1), cancelled())
    }

    @Test
    fun theDraftWaitsForTheChat() {
        store.open(7)
        assertEquals(false, store.conv.value!!.draftKnown)
        store.onUpdate(TdApi.UpdateNewChat(chat(7, 1).apply { draftMessage = TdApi.DraftMessage(null, 0, TdApi.DraftMessageContentText(TdApi.FormattedText("left here", emptyArray()), null), 0, null) }))
        assertEquals(true, store.conv.value!!.draftKnown)
        assertEquals("left here", store.conv.value!!.draft)
    }
}
