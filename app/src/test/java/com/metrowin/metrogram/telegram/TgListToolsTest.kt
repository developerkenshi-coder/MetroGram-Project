package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tools of the list of chats (lot L11): what they ask of Telegram, the unread count of folders, the pin limit and the folder pictures. */
class TgListToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val tools = TgListTools(store)

    @After fun end() = scope.cancel()

    @Test
    fun readListNamesTheRightList() = runBlocking {
        assertTrue(tools.readList(0)); assertTrue(tools.readList(-1)); assertTrue(tools.readList(7))
        val lists = sent.filterIsInstance<TdApi.ReadChatList>().map { it.chatList }
        assertTrue(lists[0] is TdApi.ChatListMain); assertTrue(lists[1] is TdApi.ChatListArchive)
        assertEquals(7, (lists[2] as TdApi.ChatListFolder).chatFolderId)
    }

    @Test
    fun readListAlsoReadsEachChatThatIsStillUnread() = runBlocking {
        answer = { f ->
            when (f) {
                is TdApi.GetChats -> TdApi.Chats(2, longArrayOf(1, 2))
                is TdApi.GetChat -> chatOf(f.chatId, "c", unread = if (f.chatId == 1L) 3 else 0).apply { if (f.chatId == 1L) lastMessage = textMsg(9, 1, "x"); isMarkedAsUnread = f.chatId == 2L }
                else -> TdApi.Ok()
            }
        }
        assertTrue(tools.readList(-1))
        assertEquals(listOf(1L), sent.filterIsInstance<TdApi.ViewMessages>().map { it.chatId })
        assertEquals(listOf(2L), sent.filterIsInstance<TdApi.ToggleChatIsMarkedAsUnread>().map { it.chatId })
    }

    @Test
    fun clearRecentAndRefusals() = runBlocking {
        assertTrue(tools.clearRecent())
        answer = { TdApi.Error(400, "SOMETHING") }
        assertFalse(tools.clearRecent())
    }

    @Test
    fun archiveRulesGoBothWays() = runBlocking {
        answer = { f -> if (f is TdApi.GetArchiveChatListSettings) TdApi.ArchiveChatListSettings(true, false, true) else TdApi.Ok() }
        assertEquals(TgArchiveRules(true, false, true), tools.archiveRules())
        assertTrue(tools.setArchiveRules(TgArchiveRules(false, true, false)))
        val s = sent.filterIsInstance<TdApi.SetArchiveChatListSettings>().single().settings
        assertFalse(s.archiveAndMuteNewChatsFromUnknownUsers); assertTrue(s.keepUnmutedChatsArchived); assertFalse(s.keepChatsFromFoldersArchived)
    }

    @Test
    fun unreadCountsOfFoldersFollowTheUpdates() {
        store.onUpdate(TdApi.UpdateUnreadChatCount(TdApi.ChatListFolder(3), 9, 4, 2, 1, 0))
        store.onUpdate(TdApi.UpdateUnreadChatCount(TdApi.ChatListMain(), 9, 4, 3, 2, 1))
        store.onUpdate(TdApi.UpdateUnreadChatCount(TdApi.ChatListArchive(), 9, 4, 8, 8, 8))
        assertEquals(2, store.folderUnread.value[3]); assertEquals(4, store.folderUnread.value[0])
    }

    @Test
    fun pinLimitIsToldInWordsBeforeTheCall() = runBlocking {
        answer = { f -> if (f is TdApi.GetOption) TdApi.OptionValueInteger(0) else TdApi.Ok() }
        store.pinChat(5, true)
        assertTrue(sent.any { it is TdApi.ToggleChatIsPinned })
        sent.clear()
        answer = { f -> if (f is TdApi.ToggleChatIsPinned) TdApi.Error(400, "PINNED_DIALOGS_TOO_MUCH") else TdApi.Ok() }
        store.pinChat(5, true)
        assertEquals(TgError.PinLimit(0), store.notice.value)
    }

    @Test
    fun folderGlyphKnowsTheIconsOfTelegram() {
        assertEquals("💼", folderGlyph("Work")); assertEquals("", folderGlyph("")); assertEquals("", folderGlyph("Nope"))
    }
}
