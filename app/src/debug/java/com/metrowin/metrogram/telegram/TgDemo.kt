package com.metrowin.metrogram.telegram

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import org.drinkless.tdlib.TdApi

/** A made-up Telegram for looking at the screens without an account: only in the debug build, opened with the extra `demo` (see [Telegram]). */
class TgDemo : TdGateway {
    private val queue = Channel<TdApi.Object>(Channel.UNLIMITED)
    override val updates: Flow<TdApi.Object> = queue.receiveAsFlow()
    private val now = (System.currentTimeMillis() / 1000).toInt()

    init { queue.trySend(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateWaitTdlibParameters())) }

    private fun text(id: Long, chat: Long, t: String, out: Boolean, ago: Int, from: Long = chat) = TdApi.Message().apply {
        this.id = id; chatId = chat; isOutgoing = out; date = now - ago; senderId = TdApi.MessageSenderUser(from)
        content = TdApi.MessageText(TdApi.FormattedText(t, emptyArray()), null, null)
    }

    private fun chat(id: Long, title: String, order: Long, last: TdApi.Message?, unread: Int = 0, pinned: Boolean = false, type: TdApi.ChatType = TdApi.ChatTypePrivate(id)) = TdApi.Chat().apply {
        this.id = id; this.title = title; this.type = type; lastMessage = last; unreadCount = unread
        positions = arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), order, pinned, null))
        notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = if (id == 3L) 3600 else 0 }
        permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
    }

    override suspend fun send(function: TdApi.Function<*>): TdApi.Object = when (function) {
        is TdApi.SetTdlibParameters -> { queue.trySend(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady())); TdApi.Ok() }
        is TdApi.GetMe -> TdApi.User().apply { firstName = "Demo"; lastName = "Account" }
        is TdApi.LoadChats -> {
            if (function.chatList is TdApi.ChatListMain) {
                listOf(
                    chat(1, "Ada Lovelace", 60, text(10, 1, "See you at eight, bring the notes", false, 300), unread = 2, pinned = true),
                    chat(2, "Family", 50, text(11, 2, "Mum: dinner is ready", false, 4000), unread = 14, type = TdApi.ChatTypeBasicGroup(2)),
                    chat(3, "Hiking club", 40, text(12, 3, "Sunday at 7?", true, 9000), type = TdApi.ChatTypeSupergroup(3, false)),
                    chat(4, "Daily news", 30, TdApi.Message().apply { id = 13; chatId = 4; date = now - 20000; content = TdApi.MessagePhoto(null, null, TdApi.FormattedText("Sunrise over the lake", emptyArray()), false, false, false) }, unread = 1, type = TdApi.ChatTypeSupergroup(4, true)),
                    chat(5, "Bob Stone", 20, text(14, 5, "ok", false, 90000)),
                ).forEach { queue.trySend(TdApi.UpdateNewChat(it)) }
            }
            TdApi.Error(404, "Not Found")
        }
        is TdApi.GetChatHistory -> if (function.fromMessageId != 0L) TdApi.Messages(0, emptyArray()) else TdApi.Messages(
            5,
            arrayOf(
                text(24, function.chatId, "Sure, I will bring them. Check https://example.org/notes too.", true, 120),
                text(23, function.chatId, "See you at eight, bring the notes", false, 300).apply {
                    replyTo = TdApi.MessageReplyToMessage(function.chatId, 21, null, 0, null, null, 0, TdApi.MessageText(TdApi.FormattedText("What time tomorrow?", emptyArray()), null, null))
                },
                text(22, function.chatId, "Tomorrow, same place as last time.", false, 400),
                text(21, function.chatId, "What time tomorrow?", true, 86500),
                text(20, function.chatId, "Hello!", false, 90000),
            ),
        )
        is TdApi.GetContacts -> TdApi.Users(3, longArrayOf(1, 5, 6))
        is TdApi.GetUser -> TdApi.User().apply { id = function.userId; firstName = listOf("Ada", "Bob", "Carl")[(function.userId % 3).toInt()]; lastName = "Demo"; type = TdApi.UserTypeRegular() }
        else -> TdApi.Ok()
    }

    override fun close() { queue.trySend(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateClosed())) }
}
