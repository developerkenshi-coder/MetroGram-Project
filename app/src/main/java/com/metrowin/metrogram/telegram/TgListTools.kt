package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/**
 * The small tools of the list of chats (lot L11): the chats found before and the people written to most (for the search box), the whole list read at once, and the rules of the
 * account for the archive. It keeps nothing: every call goes to TDLib through [store], and a refusal shows as the notice of the store.
 */
class TgListTools(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)

    /** The chats the person opened from a search before, the newest first (what Telegram keeps for the account). */
    suspend fun recent(limit: Int = 8): List<TgChatRow> =
        store.chatRows((call(TdApi.SearchRecentlyFoundChats("", null, limit)) as? TdApi.Chats)?.chatIds)

    /** The people written to most, as Telegram counts them. */
    suspend fun top(limit: Int = 8): List<TgChatRow> =
        store.chatRows((call(TdApi.GetTopChats(TdApi.TopChatCategoryUsers(), limit)) as? TdApi.Chats)?.chatIds)

    /** A chat opened from the results of a search goes to the recent ones. */
    suspend fun remember(chatId: Long) { call(TdApi.AddRecentlyFoundChat(chatId)) }

    suspend fun forget(chatId: Long) { call(TdApi.RemoveRecentlyFoundChat(chatId)) }

    /** Forgets the chats found before (the list of Telegram for this account; no chat and no message is touched). */
    suspend fun clearRecent(): Boolean = !store.failed(call(TdApi.ClearRecentlyFoundChats()))

    /** Every chat of [folder] (0: the list of all chats; -1: the archive) is marked read, with one call. */
    suspend fun readList(folder: Int): Boolean {
        val list: TdApi.ChatList = when { folder == 0 -> TdApi.ChatListMain(); folder < 0 -> TdApi.ChatListArchive(); else -> TdApi.ChatListFolder(folder) }
        val ok = !store.failed(call(TdApi.ReadChatList(list)))
        // The one call leaves the topics of forums, the chats marked unread by hand and at times others: each chat still unread is read by itself.
        (call(TdApi.GetChats(list, 5_000)) as? TdApi.Chats)?.chatIds?.forEach { read(it) }
        return ok
    }

    private suspend fun read(chatId: Long) {
        val c = call(TdApi.GetChat(chatId)) as? TdApi.Chat ?: return
        if (c.isMarkedAsUnread) call(TdApi.ToggleChatIsMarkedAsUnread(chatId, false))
        if (store.isForum(c)) {
            var at: TdApi.ForumTopics? = null
            do {
                val (rows, next) = store.topicsPage(chatId, "", at)
                store.readTopics(chatId, rows)
                at = next
            } while (at != null)
            store.refreshForum(chatId)
        } else if (c.unreadCount > 0) c.lastMessage?.let { call(TdApi.ViewMessages(chatId, longArrayOf(it.id), TdApi.MessageSourceChatList(), true)) }
        if (c.unreadMentionCount > 0) call(TdApi.ReadAllChatMentions(chatId))
        if (c.unreadReactionCount > 0) call(TdApi.ReadAllChatReactions(chatId))
    }

    /** What the account does with new chats and the archive (see [TgArchiveRules]); null when Telegram does not answer. */
    suspend fun archiveRules(): TgArchiveRules? = (call(TdApi.GetArchiveChatListSettings()).also(store::failed) as? TdApi.ArchiveChatListSettings)?.let {
        TgArchiveRules(it.archiveAndMuteNewChatsFromUnknownUsers, it.keepUnmutedChatsArchived, it.keepChatsFromFoldersArchived)
    }

    suspend fun setArchiveRules(r: TgArchiveRules): Boolean =
        !store.failed(call(TdApi.SetArchiveChatListSettings(TdApi.ArchiveChatListSettings(r.newFromStrangers, r.keepUnmuted, r.keepFolders))))
}

/** The rules of the account for the archive: new chats of people who are not contacts go there silenced; silenced chats, and chats of folders, stay there when new messages come. */
data class TgArchiveRules(val newFromStrangers: Boolean, val keepUnmuted: Boolean, val keepFolders: Boolean)

/** The picture a folder gets in its name: Telegram names the icon, the list shows an emoji for it. */
fun folderGlyph(icon: String): String = when (icon) {
    "Cat" -> "🐱"; "Crown" -> "👑"; "Favorite" -> "⭐"; "Flower" -> "🌸"; "Game" -> "🎮"; "Home" -> "🏠"; "Love" -> "❤"; "Mask" -> "🎭"; "Party" -> "🎉"
    "Sport" -> "⚽"; "Study" -> "🎓"; "Trade" -> "📈"; "Travel" -> "✈"; "Work" -> "💼"; "Bots" -> "🤖"; "Channels" -> "📢"; "Groups" -> "👥"; "Private" -> "👤"
    "Unread" -> "●"; "Unmuted" -> "🔔"
    else -> ""
}
