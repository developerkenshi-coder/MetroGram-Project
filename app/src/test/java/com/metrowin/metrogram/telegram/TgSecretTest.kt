package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Secret chats as the store and [TgSecret] do them with a made-up TDLib: state, key text, timer, and that nothing leaves them. */
class TgSecretTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val secret = TgSecret(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun secretChat(state: TdApi.SecretChatState, key: ByteArray? = null) = TdApi.SecretChat(3, 9, state, true, key ?: ByteArray(0), 144)
    private fun chat() = chatOf(20, "Eve", type = TdApi.ChatTypeSecret(3, 9))

    private fun open(state: TdApi.SecretChatState = TdApi.SecretChatStatePending(), key: ByteArray? = null) {
        store.onUpdate(TdApi.UpdateSecretChat(secretChat(state, key)))
        store.onUpdate(TdApi.UpdateNewChat(chat()))
        store.open(20, null)
    }

    @Test
    fun theStateFollowsWhatTdlibSaysAndAClosedChatCannotBeWrittenTo() {
        open()
        assertEquals(TgSecretState.Pending, store.conv.value!!.secret)
        store.onUpdate(TdApi.UpdateSecretChat(secretChat(TdApi.SecretChatStateReady())))
        assertEquals(TgSecretState.Ready, store.conv.value!!.secret)
        assertTrue(store.conv.value!!.canWrite)
        store.onUpdate(TdApi.UpdateSecretChat(secretChat(TdApi.SecretChatStateClosed())))
        assertEquals(TgSecretState.Closed, store.conv.value!!.secret)
        assertFalse(store.conv.value!!.canWrite)
    }

    @Test
    fun aSecretChatLetsNothingOutCopyForwardOrSave() {
        open(TdApi.SecretChatStateReady())
        assertTrue(store.conv.value!!.protectedContent)
        store.forward(listOf(4L), listOf(10L), false)
        assertTrue(all<TdApi.ForwardMessages>().isEmpty())
    }

    @Test
    fun anOrdinaryChatHasNoSecretState() {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada")))
        store.open(5, null)
        assertNull(store.conv.value!!.secret)
        assertFalse(store.conv.value!!.protectedContent)
    }

    @Test
    fun theKeyIsReadableInGroupsOfFourHexDigits() {
        assertEquals("", keyText(null))
        assertEquals("", keyText(ByteArray(0)))
        assertEquals("0aff 1020", keyText(byteArrayOf(0x0a, 0xff.toByte(), 0x10, 0x20)))
        val long = keyText(ByteArray(10) { it.toByte() })
        assertEquals(listOf("0001 0203 0405 0607", "0809"), long.split("\n"))
        open(TdApi.SecretChatStateReady(), byteArrayOf(1, 2, 3, 4))
        assertEquals("0102 0304", secret.key(20))
    }

    @Test
    fun startingOneAsksTelegramAndKeepsTheChat() = runBlocking {
        answer = { f -> if (f is TdApi.CreateNewSecretChat) chat() else TdApi.Ok() }
        assertEquals(20L, secret.start(9))
        assertEquals(9L, all<TdApi.CreateNewSecretChat>().single().userId)
        assertTrue(store.knows(20))
    }

    @Test
    fun aRefusalGivesNoChat() = runBlocking {
        answer = { TdApi.Error(400, "USER_PRIVACY_RESTRICTED") }
        assertNull(secret.start(9))
    }

    @Test
    fun theTimerIsSetOnlyToValuesTheScreenOffersAndShowsInTheConversation() = runBlocking {
        open(TdApi.SecretChatStateReady())
        assertTrue(secret.setTimer(20, 3600))
        assertEquals(3600, all<TdApi.SetChatMessageAutoDeleteTime>().single().messageAutoDeleteTime)
        assertFalse(secret.setTimer(20, 17))
        assertEquals(1, all<TdApi.SetChatMessageAutoDeleteTime>().size)
        store.onUpdate(TdApi.UpdateChatMessageAutoDeleteTime(20, 3600))
        assertEquals(3600, store.conv.value!!.autoDelete)
    }

    @Test
    fun refreshingAsksForTheSecretChatByItsOwnId() = runBlocking {
        answer = { f -> if (f is TdApi.GetSecretChat) secretChat(TdApi.SecretChatStateReady(), byteArrayOf(9, 9)) else TdApi.Ok() }
        store.onUpdate(TdApi.UpdateNewChat(chat()))
        secret.refresh(20)
        assertEquals(3, all<TdApi.GetSecretChat>().single().secretChatId)
        assertEquals(TgSecretState.Ready, secret.state(20))
        assertEquals("0909", secret.key(20))
    }
}
