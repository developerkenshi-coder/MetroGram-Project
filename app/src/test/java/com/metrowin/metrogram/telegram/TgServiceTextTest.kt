package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** A service message ("Giuseppe is now on Telegram") is a line with words, in the list and in the conversation, not the label "Service message". */
class TgServiceTextTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val store = TgStore(scope, { f -> if (f is TdApi.GetChatHistory) messages(media(5, 1, TdApi.MessageContactRegistered())) else TdApi.Ok() })

    @After fun end() = scope.cancel()

    @Test fun theWelcomeMessageIsAReadableLineInTheConversationAndInTheList() {
        store.serviceText = { code, a -> "$code:" + a.joinToString("|") }
        store.onUpdate(TdApi.UpdateUser(TdApi.User().apply { id = 1; firstName = "Giuseppe" }))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Giuseppe").apply { lastMessage = media(5, 1, TdApi.MessageContactRegistered()) }))
        assertEquals("registered:Giuseppe", store.main.value.single().preview.text)
        assertEquals(TgKind.Service, store.main.value.single().preview.kind)
        store.open(1)
        assertEquals("registered:Giuseppe", store.conv.value!!.bubbles.single().text)
    }

    @Test fun whoJoinedAndWhoWasAddedAreTold() {
        store.serviceText = { code, a -> "$code:" + a.joinToString("|") }
        store.onUpdate(TdApi.UpdateUser(TdApi.User().apply { id = 1; firstName = "Ada" }))
        store.onUpdate(TdApi.UpdateUser(TdApi.User().apply { id = 2; firstName = "Bob" }))
        val joined = media(6, 1, TdApi.MessageChatAddMembers(longArrayOf(1)))
        val added = media(7, 1, TdApi.MessageChatAddMembers(longArrayOf(2)))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "G").apply { lastMessage = joined }))
        assertEquals("joined:Ada", store.main.value.single().preview.text)
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "G").apply { lastMessage = added }))
        assertEquals("added:Ada|Bob", store.main.value.single().preview.text)
    }
}
