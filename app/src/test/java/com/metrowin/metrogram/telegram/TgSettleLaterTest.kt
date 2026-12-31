package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Test

class TgSettleLaterTest {
    @Test
    fun closesWhenTheOtherSideOfItComes() {
        // Message 10 is of the other person, message 20 is mine.
        val store = TgStore(CoroutineScope(Dispatchers.Unconfined), { f -> TdApi.Message().apply { isOutgoing = (f as TdApi.GetMessage).messageId == 20L } })
        store.local.readLater(1, 10, 100, "toAnswer")
        store.local.readLater(1, 20, 200, "waiting")
        fun message(out: Boolean, reply: Long) = TdApi.Message().apply { id = 30; chatId = 1; isOutgoing = out; replyTo = TdApi.MessageReplyToMessage().apply { messageId = reply } }
        fun left() = store.local.data.value.later.map { it.title }
        // The chat is not known as private: only a reply counts.
        store.settleLater(message(true, 0))
        assertEquals(listOf("toAnswer", "waiting"), left())
        store.settleLater(message(true, 10))
        assertEquals(listOf("waiting"), left())
        store.settleLater(message(false, 20))
        assertEquals(emptyList<String>(), left())
    }
}
