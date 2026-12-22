package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a conversation starts when messages wait, and what the forums say is unread, with a made-up TDLib. */
class TgUnreadStoreTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })

    @After fun end() = scope.cancel()

    private fun history(n: Int) = (n downTo 1).map { textMsg(it.toLong(), 5, "m$it") }
    private fun serve(all: List<TdApi.Message>) {
        answer = { f -> if (f is TdApi.GetChatHistory) messages(*all.filter { m -> f.fromMessageId == 0L || m.id < f.fromMessageId }.take(f.limit).toTypedArray()) else TdApi.Ok() }
    }

    @Test
    fun theListGoesDownToTheLastMessageThatWasReadAndKnowsIt() {
        serve(history(100))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada", unread = 90).apply { lastReadInboxMessageId = 10 }))
        store.open(5)
        val c = store.conv.value!!
        assertEquals(10L, c.unreadFrom)
        assertTrue("the page of the last read message is in: ${c.bubbles.first().id}", c.bubbles.first().id <= 10)
        // Reading it later does not move the start: it is what was read when the chat opened.
        store.onUpdate(TdApi.UpdateChatReadInbox(5, 100, 0))
        assertEquals(10L, store.conv.value!!.unreadFrom)
    }

    @Test
    fun nothingWaitingAsksOnePageAndHasNoStart() {
        serve(history(100))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada").apply { lastReadInboxMessageId = 100 }))
        store.open(5)
        assertEquals(-1L, store.conv.value!!.unreadFrom)
        assertEquals(1, sent.filterIsInstance<TdApi.GetChatHistory>().size)
    }

    @Test
    fun aTopicStartsAfterWhatItsOwnMarkSaysWasRead() {
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 6; isForum = true; status = TdApi.ChatMemberStatusMember(0) }))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(6, "G6", type = TdApi.ChatTypeSupergroup(6, false))))
        answer = { f ->
            when (f) {
                is TdApi.GetForumTopic -> TdApi.ForumTopic().apply { unreadCount = 4; lastReadInboxMessageId = 7 }
                is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(1, arrayOf(textMsg(9, 6, "in topic")), 0)
                else -> TdApi.Ok()
            }
        }
        store.open(6, TgTopic.Forum(12))
        assertEquals(7L, store.conv.value!!.unreadFrom)
    }

    @Test
    fun aForumShowsWhatItsTopicsHoldUnreadAndTheTopicsPageIsToldOfChanges() {
        var inTopics = 3
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 6; isForum = true; status = TdApi.ChatMemberStatusMember(0) }))
        answer = { f ->
            if (f is TdApi.GetForumTopics) TdApi.ForumTopics(2, arrayOf(
                TdApi.ForumTopic().apply { info = TdApi.ForumTopicInfo().apply { forumTopicId = 1; name = "General" }; unreadCount = inTopics },
                TdApi.ForumTopic().apply { info = TdApi.ForumTopicInfo().apply { forumTopicId = 2; name = "Rules" }; unreadCount = 2 },
            ), 0, 0, 0) else TdApi.Ok()
        }
        // The chat itself says nothing is unread.
        store.onUpdate(TdApi.UpdateNewChat(chatOf(6, "G6", type = TdApi.ChatTypeSupergroup(6, false))))
        assertEquals(5, store.main.value.single().unread)
        val tick = store.topicsTick.value
        inTopics = 0
        store.onUpdate(TdApi.UpdateForumTopic().apply { chatId = 6; forumTopicId = 1 })
        assertEquals(2, store.main.value.single().unread)
        assertTrue(store.topicsTick.value > tick)
    }

    @Test
    fun whatTdlibRepeatsAboutAForumDoesNotAskItsTopicsAgain() {
        var asked = 0
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 6; isForum = true; status = TdApi.ChatMemberStatusMember(0) }))
        answer = { f ->
            if (f is TdApi.GetForumTopics) {
                asked++
                // Asking makes TDLib tell what it already knows: this used to ask again, without end.
                if (asked < 20) store.onUpdate(TdApi.UpdateForumTopic().apply { chatId = 6; forumTopicId = 1 })
                TdApi.ForumTopics(0, emptyArray(), 0, 0, 0)
            } else TdApi.Ok()
        }
        store.onUpdate(TdApi.UpdateNewChat(chatOf(6, "G6", type = TdApi.ChatTypeSupergroup(6, false))))
        repeat(5) { store.onUpdate(TdApi.UpdateForumTopic().apply { chatId = 6; forumTopicId = 1 }) }
        assertTrue("asked $asked times", asked <= 2)
    }

    @Test
    fun inGhostModeNothingIsToldAndTheNumberGoesDownHereOnly() {
        serve(history(13))
        store.ghost = { true }
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada", unread = 3).apply { lastReadInboxMessageId = 10 }))
        store.open(5)
        store.view(listOf(12L, 13L))
        assertTrue(sent.none { it is TdApi.ViewMessages })
        assertEquals(1, store.main.value.single().unread)
        // The same messages seen again are not counted twice.
        store.view(listOf(12L, 13L))
        assertEquals(1, store.main.value.single().unread)
        store.view(listOf(11L))
        assertEquals(0, store.main.value.single().unread)
        // A new message brings the number back by one; a read made elsewhere gives Telegram's own count.
        store.onUpdate(TdApi.UpdateChatReadInbox(5, 10, 4))
        assertEquals(1, store.main.value.single().unread)
        store.onUpdate(TdApi.UpdateChatReadInbox(5, 14, 0))
        assertEquals(0, store.main.value.single().unread)
    }

    @Test
    fun whatGhostModeSawBeforeCountsWhenTheStoreStarts() {
        val local = TgLocal().also { it.update { d -> d.copy(ghostSeen = mapOf(5L to setOf(11L, 12L))) } }
        val again = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L }, local = local)
        again.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada", unread = 3).apply { lastReadInboxMessageId = 10 }))
        assertEquals(1, again.main.value.single().unread)
    }
}
