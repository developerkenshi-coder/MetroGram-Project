package com.metrowin.metrogram.telegram

import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** Folders, marks, the archive and its rule: part of [TgStore], in its own file. */

/** Shows the folder [id] (0 for the list of all chats): its first page of chats is asked for. */
fun TgStore.selectFolder(id: Int) {
    synchronized(lock) { folderOpen = id; publish() }
    loadFolder()
}

/** The next page of the open folder; asked again each time the end of the list is on the screen, like the other lists. */
fun TgStore.loadFolder() {
    val id: Int
    val before: Int
    synchronized(lock) {
        id = folderOpen
        if (id == 0 || id in folderDone || folderBusy) return
        folderBusy = true
        before = chats.values.count { position(it, TdApi.ChatListFolder(id)) != null }
    }
    scope.launch {
        val r = call(TdApi.LoadChats(TdApi.ChatListFolder(id), TgStore.PAGE_CHATS))
        synchronized(lock) {
            folderBusy = false
            if (r is TdApi.Error && r.code == 404 || r is TdApi.Ok && chats.values.count { position(it, TdApi.ChatListFolder(id)) != null } == before) folderDone += id
        }
        _loads.value++
    }
}

/** The chats of the folder [id], after asking Telegram for all of them. */
internal suspend fun TgStore.chatsInFolder(id: Int): Set<Long> {
    val list = TdApi.ChatListFolder(id)
    // LoadChats answers Ok until there is no more (then 404).
    for (page in 1..20) if (callTd(TdApi.LoadChats(list, 100)) !is TdApi.Ok) break
    return synchronized(lock) { chats.values.filter { position(it, list) != null }.map { it.id }.toSet() }
}

/** Folders in a new order ([ids] without the list of all chats, which sits at [mainAt]); Telegram sends the new order back as an update. */
fun TgStore.reorderFolders(ids: List<Int>, mainAt: Int) { fire(TdApi.ReorderChatFolders(ids.toIntArray(), mainAt.coerceIn(0, ids.size))) }

/** The archive rule for one chat: a private chat with someone who is not a contact, silenced, in the main list, not pinned, not taken out of the archive by hand, goes to the archive. */
internal fun TgStore.ruleFor(c: TdApi.Chat) {
    if (!local.data.value.archiveRule || c.id in ruled) return
    val user = (c.type as? TdApi.ChatTypePrivate)?.let { users[it.userId] } ?: return
    val n = c.notificationSettings
    val inMain = c.positions?.firstOrNull { it.list is TdApi.ChatListMain && it.order != 0L }
    if (TgArchive.wants(user.isContact, user.type is TdApi.UserTypeRegular, n != null && !n.useDefaultMuteFor && n.muteFor > 0, inMain != null, inMain?.isPinned == true, isSaved(c), c.id in local.data.value.exempt)) {
        ruled += c.id
        scope.launch { call(TdApi.AddChatToList(c.id, TdApi.ChatListArchive())) }
    }
}

/** The rule is looked at again for every chat (the person turned it on). */
fun TgStore.applyArchiveRule() { synchronized(lock) { ruled.clear(); chats.values.toList().forEach(::ruleFor) } }

/** Archives or brings back a chat by hand; bringing back also tells the rule to leave this chat alone. */
fun TgStore.archive(chatId: Long, on: Boolean) {
    local.exempt(chatId, !on)
    synchronized(lock) { if (on) ruled += chatId else ruled -= chatId }
    fire(TdApi.AddChatToList(chatId, if (on) TdApi.ChatListArchive() else TdApi.ChatListMain()))
}

/** Marks a chat read (every message, with the same read receipt as opening it would give) or unread by hand. A person asks for either: nothing here marks by itself. */
fun TgStore.markRead(chatId: Long) {
    val last: Long
    synchronized(lock) { last = chats[chatId]?.lastMessage?.id ?: 0L }
    scope.launch {
        if (last != 0L) fail(call(TdApi.ViewMessages(chatId, longArrayOf(last), null, true)))
        fail(call(TdApi.ToggleChatIsMarkedAsUnread(chatId, false)))
    }
}

/** Marks every chat of the archive as read (the ones that are loaded here), one by one as [markRead] does. */

fun TgStore.markUnread(chatId: Long) { fire(TdApi.ToggleChatIsMarkedAsUnread(chatId, true)) }

/** Pins a chat to the top of the list it is in (the list [archive] or main), or takes it off. */
fun TgStore.pinChat(chatId: Long, on: Boolean, inArchive: Boolean = false) {
    val list = if (inArchive) TdApi.ChatListArchive() else TdApi.ChatListMain()
    if (!on) { fire(TdApi.ToggleChatIsPinned(list, chatId, false)); return }
    if (waiting()) return
    scope.launch {
        // Telegram allows only so many pinned chats: the number is told before the call, in words, instead of its error.
        val max = (call(TdApi.GetOption(if (inArchive) "pinned_archived_chat_count_max" else "pinned_chat_count_max")) as? TdApi.OptionValueInteger)?.value?.toInt() ?: 0
        val pinned = synchronized(lock) { chats.values.count { c -> c.id != chatId && position(c, list)?.isPinned == true } }
        if (max > 0 && pinned >= max) _notice.value = TgError.PinLimit(max) else fail(call(TdApi.ToggleChatIsPinned(list, chatId, true)), "ToggleChatIsPinned")
    }
}

/** Silences a chat for [seconds] (0 to hear it again). */
fun TgStore.mute(chatId: Long, seconds: Int) { synchronized(lock) { chats[chatId]?.notificationSettings }.let { old -> fire(TdApi.SetChatNotificationSettings(chatId, muted(old, seconds))) } }

/** The link of a message (a public name or a private link of a channel or a group), or null when Telegram gives none. */
suspend fun TgStore.messageLink(chatId: Long, messageId: Long, inThread: Boolean = false, seconds: Int = 0): String? =
    (call(TdApi.GetMessageLink(chatId, messageId, seconds, 0, "", false, inThread)).also(::fail) as? TdApi.MessageLink)?.link?.takeIf { it.isNotBlank() }

/** The order of the pinned chats of a list, the first on top. */
fun TgStore.orderPinned(ids: List<Long>, inArchive: Boolean = false) { fire(TdApi.SetPinnedChats(if (inArchive) TdApi.ChatListArchive() else TdApi.ChatListMain(), ids.toLongArray())) }
/** The loaded chats of the archive, read at once; [TgListTools.readList] then asks for all of the list. */
fun TgStore.markArchiveRead() { _archive.value.filter { it.unread > 0 || it.markedUnread }.forEach { markRead(it.id) } }
