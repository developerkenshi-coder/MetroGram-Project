package com.metrowin.metrogram.notify

import android.os.Bundle
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.TgParams
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.chatOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The tile set to one chat, with a name typed by the person: what goes to the provider of the launcher, and what never does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TileChatTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private val calls = mutableListOf<Pair<String, Bundle?>>()
    private val options = MutableStateFlow(TileOptions())

    init { TileUnread(scope, session, { m, e -> calls += m to e; Bundle().apply { putBoolean("accepted", true) } }, gap = 0, options = options) }

    @After fun end() = scope.cancel()

    private fun chat(id: Long, unread: Int, marked: Boolean = false) = td.push(TdApi.UpdateNewChat(chatOf(id, "Ada $id", unread = unread).also { it.isMarkedAsUnread = marked }))
    private fun count() = calls.last().second!!.getInt("count")

    @Test
    fun withoutAChoiceNothingChangesAndNoNameGoes() {
        td.push(TdApi.UpdateUnreadMessageCount(TdApi.ChatListMain(), 9, 4))
        assertEquals(setOf("count"), calls.single().second!!.keySet())
    }

    @Test
    fun silencedChatsCountOnlyWhenThePersonAsksForIt() {
        td.push(TdApi.UpdateUnreadMessageCount(TdApi.ChatListMain(), 9, 4))
        td.push(TdApi.UpdateUnreadChatCount(TdApi.ChatListMain(), 9, 9, 4, 2, 1))
        assertEquals(5, count())
        options.value = TileOptions(withMuted = true)
        assertEquals(11, count())
        options.value = TileOptions(withMuted = false)
        assertEquals(5, count())
    }

    @Test
    fun aChosenChatGivesItsOwnNumberAndNotTheTotal() {
        chat(5, 7)
        td.push(TdApi.UpdateUnreadMessageCount(TdApi.ChatListMain(), 30, 30))
        options.value = TileOptions(chatId = 5)
        assertEquals(7, count())
        td.push(TdApi.UpdateChatReadInbox(5, 10, 9))
        assertEquals(9, count())
        // Another chat's reading does not touch it.
        val n = calls.size
        td.push(TdApi.UpdateChatReadInbox(6, 10, 1))
        assertEquals(n, calls.size)
    }

    @Test
    fun aChatMarkedAsUnreadCountsOneMoreAndAMutedOneCountsToo() {
        chat(5, 2, marked = false)
        chat(7, 0, marked = true)
        options.value = TileOptions(chatId = 7)
        assertEquals(1, count())
        td.push(TdApi.UpdateChatIsMarkedAsUnread(7, false))
        assertEquals("clear", calls.last().first)
        options.value = TileOptions(chatId = 5)
        assertEquals(2, count())
    }

    @Test
    fun theNameTheyTypedGoesAsTheTitleAndOnlyThat() {
        chat(5, 3)
        options.value = TileOptions(chatId = 5, title = "Mum")
        val e = calls.last().second!!
        assertEquals(setOf("title", "count"), e.keySet())
        assertEquals("Mum", e.getString("title")); assertEquals(3, e.getInt("count"))
        // A change of name alone is sent at once.
        options.value = TileOptions(chatId = 5, title = "Mother")
        assertEquals("Mother", calls.last().second!!.getString("title"))
    }

    @Test
    fun withANameAndNothingUnreadTheNameStaysAndWithoutOneTheTileIsCleared() {
        chat(5, 0)
        options.value = TileOptions(chatId = 5, title = "Mum")
        assertEquals("publish", calls.last().first); assertEquals(0, count())
        options.value = TileOptions(chatId = 5)
        assertEquals("clear", calls.last().first)
    }

    @Test
    fun goingBackToAllChatsShowsTheTotalAgain() {
        td.push(TdApi.UpdateUnreadMessageCount(TdApi.ChatListMain(), 30, 11))
        chat(5, 2)
        options.value = TileOptions(chatId = 5)
        assertEquals(2, count())
        options.value = TileOptions()
        assertEquals(11, count())
        assertFalse(calls.last().second!!.containsKey("title"))
    }

    @Test
    fun aChatThatIsNotKnownYetShowsNothingUntilItArrives() {
        options.value = TileOptions(chatId = 5)
        assertTrue(calls.isEmpty() || calls.last().first == "clear")
        chat(5, 4)
        assertEquals(4, count())
        assertNull(calls.last().second!!.getString("title"))
    }
}
