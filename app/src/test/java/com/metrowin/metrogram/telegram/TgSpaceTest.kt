package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The space by chat, the cleaning of one chat, and the rule of days that keeps the favorite chats. */
class TgSpaceTest {
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(CoroutineScope(Dispatchers.Unconfined), { f -> sent += f; answer(f) })
    private val account = TgAccount(store)

    @Test fun theChatsAreListedBiggestFirstWithoutTheEmptyOnes() = runBlocking {
        answer = {
            TdApi.StorageStatistics(
                600, 6,
                arrayOf(TdApi.StorageStatisticsByChat(1, 100, 2, emptyArray()), TdApi.StorageStatisticsByChat(2, 500, 3, emptyArray()), TdApi.StorageStatisticsByChat(3, 0, 0, emptyArray())),
            )
        }
        assertEquals(listOf(2L, 1L), account.spaceByChat().value!!.map { it.chatId })
        assertEquals(50, (sent.single() as TdApi.GetStorageStatistics).chatLimit)
    }

    @Test fun cleaningOneChatDeletesOnlyItsFiles() = runBlocking {
        assertEquals(null, account.clearChat(7))
        val f = sent.single() as TdApi.OptimizeStorage
        assertEquals(listOf(7L), f.chatIds.toList())
        assertEquals(0L, f.size)
    }

    @Test fun theRuleRunsOnceADayAndKeepsTheFavorites() = runBlocking {
        val box = TgMediaBox()
        val now = 10_000_000L
        assertFalse(TgSpace.runIfDue(account, box, now))
        box.setSpace(30, true)
        box.favorite(5, true)
        assertTrue(TgSpace.runIfDue(account, box, now))
        val f = sent.single() as TdApi.OptimizeStorage
        assertEquals(30 * 86_400, f.ttl)
        assertEquals(listOf(5L), f.excludeChatIds.toList())
        assertFalse(TgSpace.runIfDue(account, box, now + 3600))
        assertTrue(TgSpace.runIfDue(account, box, now + 90_000))
        // Without "keep the favorites" nobody is spared.
        box.setSpace(7, false)
        sent.clear()
        assertTrue(TgSpace.runIfDue(account, box, now + 300_000))
        assertTrue((sent.single() as TdApi.OptimizeStorage).excludeChatIds.isEmpty())
    }

    @Test fun aRefusedCleaningIsNotMarkedAsDone() = runBlocking {
        answer = { err(500, "x") }
        val box = TgMediaBox().also { it.setSpace(7, true) }
        assertFalse(TgSpace.runIfDue(account, box, 10_000_000L))
        assertEquals(0L, box.data.value.spaceRun)
        assertEquals(0, TgSpace.nextDays(90))
        assertEquals(7, TgSpace.nextDays(0))
    }
}
