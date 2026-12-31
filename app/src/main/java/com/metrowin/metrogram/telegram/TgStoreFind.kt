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
suspend fun TgStore.searchChats(query: String, onLocal: (List<TgChatRow>) -> Unit = {}): List<TgChatRow> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val local = chatsOf((call(TdApi.SearchChats(q, null, 20)) as? TdApi.Chats)?.chatIds)
    onLocal(local)
    val server = chatsOf((call(TdApi.SearchChatsOnServer(q, null, 20)) as? TdApi.Chats)?.chatIds)
    return (local + server).distinctBy { it.id }
}

/** Whom a message can be sent to by [query]: the chats of the account, the contacts never written to, the public names of Telegram. */
suspend fun TgStore.forwardTargets(query: String): List<TgChatRow> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val mine = searchChats(q)
    val people = (call(TdApi.SearchContacts(q, 20)) as? TdApi.Users)?.userIds?.toList().orEmpty()
        .filter { id -> mine.none { it.id == id } }.mapNotNull { privateChat(it) }
    val public = if (q.removePrefix("@").length < 4) emptyList() else chatsOf((call(TdApi.SearchPublicChats(q.removePrefix("@"), null)) as? TdApi.Chats)?.chatIds)
    return (mine + chatsOf(people.toLongArray()) + public).distinctBy { it.id }
}

/** The messages of the open chat that say [query], newest first. */
suspend fun TgStore.searchInChat(query: String): List<TgBubble> {
    val id = synchronized(lock) { openId }
    val q = query.trim()
    if (id == 0L || q.isEmpty()) return emptyList()
    val r = searchMessagesOf(id, topic(), q, null, 0, 50, null)
    val found = (r as? TdApi.FoundChatMessages)?.messages ?: (r as? TdApi.FoundMessages)?.messages ?: return emptyList()
    return synchronized(lock) { found.filterNotNull().map { bubble(it, chats[id]) } }
}

/** A search by words in one chat. A secret chat lives on the phone only and Telegram wants another question for it (no writer, no topic). */
// shortcut: a secret chat gives one page of 100 hits; page on its nextOffset if someone needs more.
internal suspend fun TgStore.searchMessagesOf(chatId: Long, topic: TdApi.MessageTopic?, query: String, sender: TdApi.MessageSender?, from: Long, limit: Int, filter: TdApi.SearchMessagesFilter?): TdApi.Object =
    if (query.isNotEmpty() && chatOf(chatId)?.type is TdApi.ChatTypeSecret) callTd(TdApi.SearchSecretMessages(chatId, query, "", 100, filter))
    else callTd(TdApi.SearchChatMessages(chatId, topic, query, sender, from, 0, limit, filter))

/** The private chat with [userId] (made when it is the first), or null. */
suspend fun TgStore.privateChat(userId: Long): Long? = (call(TdApi.CreatePrivateChat(userId, false)).also(::fail) as? TdApi.Chat)?.also(::remember)?.id

/** The chat of a public name (a user, a bot, a channel), or null: the name may be given with or without the @. */
suspend fun TgStore.publicChat(name: String): Long? {
    val n = name.trim().removePrefix("@")
    if (n.isEmpty()) return null
    return (call(TdApi.SearchPublicChat(n)).also(::fail) as? TdApi.Chat)?.also(::remember)?.id
}
