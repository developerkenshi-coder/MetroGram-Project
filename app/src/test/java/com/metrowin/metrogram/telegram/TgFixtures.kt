package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** Made-up chats and messages for the tests of the chats, in the shapes TDLib gives them. */
fun ft(text: String, vararg entities: TdApi.TextEntity) = TdApi.FormattedText(text, entities.toList().toTypedArray())

fun textMsg(id: Long, chat: Long, text: String, outgoing: Boolean = false, date: Int = 1_700_000_000, from: Long = chat, entities: Array<TdApi.TextEntity> = emptyArray()) =
    TdApi.Message().apply {
        this.id = id
        chatId = chat
        isOutgoing = outgoing
        this.date = date
        senderId = TdApi.MessageSenderUser(from)
        content = TdApi.MessageText(TdApi.FormattedText(text, entities), null, null)
    }

fun chatOf(
    id: Long, title: String, order: Long = id, unread: Int = 0, pinned: Boolean = false, type: TdApi.ChatType = TdApi.ChatTypePrivate(id),
    last: TdApi.Message? = null, list: TdApi.ChatList = TdApi.ChatListMain(),
) = TdApi.Chat().apply {
    this.id = id
    this.title = title
    this.type = type
    positions = arrayOf(TdApi.ChatPosition(list, order, pinned, null))
    unreadCount = unread
    lastMessage = last
    notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = true }
    permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
}

fun userOf(id: Long, first: String, last: String = "") = TdApi.User().apply { this.id = id; firstName = first; lastName = last; type = TdApi.UserTypeRegular() }

fun messages(vararg m: TdApi.Message) = TdApi.Messages(m.size, m)
fun chatsOf(vararg ids: Long) = TdApi.Chats(ids.size, ids)
