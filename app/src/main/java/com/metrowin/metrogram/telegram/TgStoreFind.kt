package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** Searches and contacts: part of [TgStore], in its own file. */

internal suspend fun TgStore.chatsOf(ids: LongArray?): List<TgChatRow> {
    val found = ArrayList<TdApi.Chat>()
    for (id in ids?.distinct().orEmpty()) {
        val known = synchronized(lock) { chats[id] }
        val chat = known ?: (call(TdApi.GetChat(id)) as? TdApi.Chat)?.also { remember(it) }
        if (chat != null) found += chat
    }
    return synchronized(lock) { found.map { row(it, TdApi.ChatListMain()) } }
}

/** The chats that match [query]: the ones the phone knows, then the ones Telegram knows (two asks, the first answers at once). */
suspend fun TgStore.searchChats(query: String): List<TgChatRow> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val local = chatsOf((call(TdApi.SearchChats(q, null, 20)) as? TdApi.Chats)?.chatIds)
    val server = chatsOf((call(TdApi.SearchChatsOnServer(q, null, 20)) as? TdApi.Chats)?.chatIds)
    return (local + server).distinctBy { it.id }
}

/** The messages of the open chat that say [query], newest first. */
suspend fun TgStore.searchInChat(query: String): List<TgBubble> {
    val id = synchronized(lock) { openId }
    val q = query.trim()
    if (id == 0L || q.isEmpty()) return emptyList()
    val r = call(TdApi.SearchChatMessages(id, topic(), q, null, 0, 0, 50, null)) as? TdApi.FoundChatMessages ?: return emptyList()
    return synchronized(lock) { r.messages.orEmpty().filterNotNull().map { bubble(it, chats[id]) } }
}

/** The private chat with [userId] (made when it is the first), or null. */
suspend fun TgStore.privateChat(userId: Long): Long? = (call(TdApi.CreatePrivateChat(userId, false)).also(::fail) as? TdApi.Chat)?.also(::remember)?.id

/** The chat of a public name (a user, a bot, a channel), or null: the name may be given with or without the @. */
suspend fun TgStore.publicChat(name: String): Long? {
    val n = name.trim().removePrefix("@")
    if (n.isEmpty()) return null
    return (call(TdApi.SearchPublicChat(n)).also(::fail) as? TdApi.Chat)?.also(::remember)?.id
}
