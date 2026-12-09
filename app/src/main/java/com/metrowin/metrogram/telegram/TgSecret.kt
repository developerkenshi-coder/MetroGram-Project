package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** Where a secret chat is: waiting for the other phone to come online, ready, or closed (by either side). */
enum class TgSecretState { Pending, Ready, Closed }

fun secretStateOf(s: TdApi.SecretChat): TgSecretState = when (s.state) {
    is TdApi.SecretChatStateReady -> TgSecretState.Ready
    is TdApi.SecretChatStateClosed -> TgSecretState.Closed
    else -> TgSecretState.Pending
}

/** The key check as characters a person can read out: hexadecimal in groups of four, four groups to a line. Empty when there is no key yet. */
fun keyText(hash: ByteArray?): String =
    (hash ?: ByteArray(0)).joinToString("") { "%02x".format(it) }.chunked(4).chunked(4).joinToString("\n") { it.joinToString(" ") }

/** The seconds a secret chat can wait before its new messages disappear, in the order the page shows them (0 is "off"). */
val SECRET_TIMERS = listOf(0, 5, 60, 3600, 86400, 604800)

/** The secret chats: making one, reading its state and key, and setting the self-destruct timer. They exist only on this phone, end to end; TDLib does the encryption. */
class TgSecret(private val store: TgStore) {
    /** Makes a secret chat with [userId] and gives its id; null when Telegram refuses (the answer is told by the notice line of the store). */
    suspend fun start(userId: Long): Long? {
        val r = store.callTd(TdApi.CreateNewSecretChat(userId))
        if (store.failed(r)) return null
        return (r as? TdApi.Chat)?.also(store::knowChat)?.id
    }

    /** Asks TDLib for the chat's state and key (it also says them on its own, with an update). */
    suspend fun refresh(chatId: Long) {
        val type = store.chatOf(chatId)?.type as? TdApi.ChatTypeSecret ?: return
        (store.callTd(TdApi.GetSecretChat(type.secretChatId)) as? TdApi.SecretChat)?.let(store::knowSecret)
    }

    fun state(chatId: Long): TgSecretState? = store.chatOf(chatId)?.let(store::secretOf)?.let(::secretStateOf)

    fun key(chatId: Long): String = keyText(store.chatOf(chatId)?.let(store::secretOf)?.keyHash)

    /** Sets the timer; false when Telegram refuses. */
    suspend fun setTimer(chatId: Long, seconds: Int): Boolean = seconds in SECRET_TIMERS && !store.failed(store.callTd(TdApi.SetChatMessageAutoDeleteTime(chatId, seconds)))
}
