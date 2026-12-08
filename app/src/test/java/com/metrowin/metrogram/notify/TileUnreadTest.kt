package com.metrowin.metrogram.notify

import android.os.Bundle
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.TgParams
import com.metrowin.metrogram.telegram.TgSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What goes to the provider for tiles of the launcher: the number only, when it changes, and nothing when the launcher is not there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TileUnreadTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private val calls = mutableListOf<Pair<String, Bundle?>>()
    private var answer: () -> Bundle? = { Bundle().apply { putBoolean("accepted", true) } }

    init { TileUnread(scope, session, { m, e -> calls += m to e; answer() }, gap = 0) }

    @After fun end() = scope.cancel()

    private fun messages(unread: Int, unmuted: Int, list: TdApi.ChatList = TdApi.ChatListMain()) = td.push(TdApi.UpdateUnreadMessageCount(list, unread, unmuted))
    private fun marked(unmuted: Int, list: TdApi.ChatList = TdApi.ChatListMain()) = td.push(TdApi.UpdateUnreadChatCount(list, 9, 9, 9, unmuted, unmuted))

    @Test
    fun theUnmutedMessagesGoAsANumberAndNothingElse() {
        messages(7, 3)
        val (method, extras) = calls.single()
        assertEquals("publish", method)
        assertEquals(setOf("count"), extras!!.keySet())
        assertEquals(3, extras.getInt("count"))
    }

    @Test
    fun theChatsMarkedAsUnreadAreAddedLikeInTheBadgeOfTelegram() {
        messages(7, 3)
        marked(2)
        assertEquals(5, calls.last().second!!.getInt("count"))
    }

    @Test
    fun theArchiveDoesNotCount() {
        messages(50, 50, TdApi.ChatListArchive())
        marked(4, TdApi.ChatListArchive())
        assertTrue(calls.isEmpty())
    }

    @Test
    fun theSameNumberIsNotSentTwice() {
        messages(4, 4)
        messages(5, 4)
        assertEquals(1, calls.size)
    }

    @Test
    fun zeroClearsTheTile() {
        messages(4, 4)
        messages(0, 0)
        assertEquals("clear", calls.last().first)
        assertNull(calls.last().second)
    }

    @Test
    fun theNumberIsCappedWhereTheLauncherCaps() {
        messages(200_000, 200_000)
        assertEquals(99_999, calls.single().second!!.getInt("count"))
    }

    @Test
    fun logOutClearsTheTileAtOnce() {
        messages(4, 4)
        td.auth(TdApi.AuthorizationStateLoggingOut())
        assertEquals("clear", calls.last().first)
    }

    @Test
    fun noLauncherNoPermissionOrARefusalIsNoError() {
        answer = { throw IllegalArgumentException("Unknown URI") }
        messages(1, 1)
        answer = { throw SecurityException("permission") }
        messages(2, 2)
        answer = { Bundle().apply { putBoolean("accepted", false); putString("reason", "turned off by the user") } }
        messages(3, 3)
        assertEquals(3, calls.size)
        // The collector is still alive: the next change goes out.
        answer = { Bundle().apply { putBoolean("accepted", true) } }
        messages(4, 4)
        assertEquals(4, calls.size)
    }

    @Test
    fun theContractWithTheLauncherIsTheOneOfItsDocument() {
        assertEquals("com.metrowin.launcher.tiles", TileUnread.AUTHORITY)
        assertEquals(listOf("publish", "clear", "count", "accepted", "reason"), listOf(TileUnread.METHOD_PUBLISH, TileUnread.METHOD_CLEAR, TileUnread.KEY_COUNT, TileUnread.KEY_ACCEPTED, TileUnread.KEY_REASON))
    }
}
