package com.metrowin.metrogram.telegram

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The search through all the chats with a made-up TDLib: the one question, the filters, and the walk through the chats of the phone when there is no connection. */
class TgSearchAllTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 11)
    private var global: suspend (TdApi.SearchMessages) -> TdApi.Object = { TdApi.FoundMessages(0, emptyArray(), "") }
    private var perChat: suspend (TdApi.SearchChatMessages) -> TdApi.Object = { TdApi.FoundChatMessages(0, emptyArray(), 0) }
    private val store = TgStore(scope, { f ->
        sent += f
        when (f) {
            is TdApi.SearchMessages -> global(f)
            is TdApi.SearchChatMessages -> perChat(f)
            is TdApi.GetChat -> TdApi.Error(404, "Not Found")
            else -> TdApi.Ok()
        }
    }, { 1_000_000L })

    @After fun end() = scope.cancel()

    private fun chats(vararg c: TdApi.Chat) = c.forEach { store.onUpdate(TdApi.UpdateNewChat(it)) }
    private fun msg(id: Long, chat: Long, text: String, from: Long = chat, date: Int = 1_700_000_000) = textMsg(id, chat, text, from = from, date = date)
    private fun search(f: TgSearchFilter, offset: String = "", offline: Boolean = false, timeout: Long = 6_000, max: Int = 80) = runBlocking { TgSearchAll(store, timeout, 5, max).search(f, offset, offline, today, utc) }

    @Test
    fun nothingIsAskedWithoutWordsOrAKind() {
        assertFalse(TgSearchFilter().ready)
        assertTrue(TgSearchFilter(kind = TgFind.Photo).ready)
        val r = search(TgSearchFilter())
        assertTrue(r.hits.isEmpty()); assertTrue(sent.isEmpty())
    }

    @Test
    fun oneQuestionGoesForAllChatsWithWordsKindAndDate() {
        chats(chatOf(1, "Ada"), chatOf(2, "Work"))
        global = { TdApi.FoundMessages(2, arrayOf(msg(10, 1, "the invoice", date = 1_700_000_100), msg(11, 2, "invoice paid", date = 1_700_000_200)), "next-1") }
        val r = search(TgSearchFilter("  invoice ", TgFind.Document, since = TgSince.Week))
        val q = sent.filterIsInstance<TdApi.SearchMessages>().single()
        assertEquals("invoice", q.query); assertEquals("", q.offset)
        assertTrue(q.chatList is TdApi.ChatListMain); assertTrue(q.filter is TdApi.SearchMessagesFilterDocument)
        assertEquals((today.minusDays(6).atStartOfDay(utc).toEpochSecond()).toInt(), q.minDate); assertEquals(0, q.maxDate)
        // Newest first, each with the name of its chat; the page that follows is asked with the offset TDLib gave.
        assertEquals(listOf(11L, 10L), r.hits.map { it.bubble.id })
        assertEquals(listOf("Work", "Ada"), r.hits.map { it.chat })
        assertEquals("next-1", r.next); assertFalse(r.local)
        search(TgSearchFilter("invoice"), offset = "next-1")
        assertEquals("next-1", (sent.last() as TdApi.SearchMessages).offset)
    }

    @Test
    fun thePersonFiltersOnTheNameOfTheChatAndOnTheWriter() {
        chats(chatOf(1, "Ada Lovelace"), chatOf(2, "Group", type = TdApi.ChatTypeBasicGroup(2)))
        store.knowUser(userOf(5, "Grace", "Hopper"))
        global = { TdApi.FoundMessages(3, arrayOf(msg(10, 1, "hi", from = 1), msg(11, 2, "hello", from = 5), msg(12, 2, "yo", from = 6)), "") }
        assertEquals(listOf(10L), search(TgSearchFilter("h", person = "lovelace")).hits.map { it.bubble.id })
        assertEquals(listOf(11L), search(TgSearchFilter("h", person = "GRACE")).hits.map { it.bubble.id })
        assertEquals(3, search(TgSearchFilter("h")).hits.size)
    }

    @Test
    fun withoutAConnectionTheChatsOfThePhoneAreAskedOneByOneAndNothingGoesToTheWholeSearch() {
        chats(chatOf(1, "Ada", last = msg(1, 1, "a", date = 1_700_000_000)), chatOf(2, "Work", last = msg(2, 2, "a", date = 1_700_000_009)), chatOf(3, "Quiet"))
        perChat = { q -> if (q.chatId == 3L) TdApi.FoundChatMessages(0, emptyArray(), 0) else TdApi.FoundChatMessages(1, arrayOf(msg(q.chatId * 10, q.chatId, "found ${q.chatId}", date = 1_700_000_000 + q.chatId.toInt())), 0) }
        val r = search(TgSearchFilter("found"), offline = true)
        assertTrue(sent.none { it is TdApi.SearchMessages })
        assertEquals(3, sent.filterIsInstance<TdApi.SearchChatMessages>().size)
        assertTrue(r.local); assertEquals("", r.next)
        assertEquals(listOf("Work", "Ada"), r.hits.map { it.chat })
        // A page after the first has nothing: the same walk again would only repeat the hits.
        assertTrue(search(TgSearchFilter("found"), offset = "x", offline = true).hits.isEmpty())
    }

    @Test
    fun theWalkLooksOnlyAtTheMostRecentChatsAndDropsWhatIsOlderThanTheDate() {
        chats(chatOf(1, "New", last = msg(1, 1, "x", date = 1_796_000_000)), chatOf(2, "Old", last = msg(2, 2, "x", date = 1_600_000_000)))
        perChat = { q -> TdApi.FoundChatMessages(1, arrayOf(msg(q.chatId, q.chatId, "x", date = if (q.chatId == 1L) 1_796_000_000 else 1_600_000_000)), 0) }
        val r = search(TgSearchFilter("x", since = TgSince.Month), offline = true, max = 1)
        assertEquals(1, sent.filterIsInstance<TdApi.SearchChatMessages>().size)
        assertEquals(listOf("New"), r.hits.map { it.chat })
    }

    @Test
    fun whenTelegramDoesNotAnswerInTimeThePhoneAnswers() {
        chats(chatOf(1, "Ada"))
        global = { delay(2_000); TdApi.FoundMessages(1, arrayOf(msg(1, 1, "late")), "") }
        perChat = { q -> TdApi.FoundChatMessages(1, arrayOf(msg(5, q.chatId, "from the phone")), 0) }
        val r = runBlocking { TgSearchAll(store, 100, 5, 80).search(TgSearchFilter("p"), "", false, today, utc) }
        assertTrue(r.local); assertEquals(listOf(5L), r.hits.map { it.bubble.id })
    }
}
